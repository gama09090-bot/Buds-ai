package com.example.budsai.services

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.budsai.BudsAiApplication
import com.example.budsai.core.language.LanguageManager
import com.example.budsai.core.language.LanguageManagerState
import com.example.budsai.core.language.LanguageRecognitionResult
import com.example.budsai.data.preferences.VoiceLanguageMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Built-in BUDS AI Voice Typing Keyboard (official Android [InputMethodService]).
 * Uses the shared [LanguageManager] to dictate English, Hindi, and Hinglish directly into any
 * Android text field with live composing preview, spoken punctuation formatting, real audio
 * level indication, Bluetooth mic preference, and optional TTS read-back through earbuds.
 */
class BudsAiInputMethodService : InputMethodService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateObserverJob: Job? = null

    private var ownFallbackLanguageManager: LanguageManager? = null
    private var currentLanguage: VoiceLanguageMode = VoiceLanguageMode.HINGLISH
    private var lastCommittedLength: Int = 0
    private var lastCommittedText: String = ""
    private var dictationActiveForIme: Boolean = false

    private var statusTextView: TextView? = null
    private var micButtonView: Button? = null
    private var langButtonView: Button? = null
    private var rmsProgressBar: ProgressBar? = null

    private fun resolveLanguageManager(): LanguageManager {
        val app = application as? BudsAiApplication
        if (app != null) return app.languageManager
        return ownFallbackLanguageManager ?: LanguageManager(this).also {
            ownFallbackLanguageManager = it
        }
    }

    override fun onCreate() {
        super.onCreate()
        serviceScope.launch {
            val app = application as? BudsAiApplication ?: return@launch
            val savedLang = runCatching { app.repository.currentSettings().voiceLanguage }.getOrNull()
            if (savedLang != null) {
                currentLanguage = savedLang
                langButtonView?.text = currentLanguage.displayName
                refreshMicButton(isListening = false)
            }
        }
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        val localeTag = newSubtype?.languageTag?.ifBlank { newSubtype.locale } ?: newSubtype?.locale
        if (!localeTag.isNullOrBlank()) {
            currentLanguage = mapSubtypeLocaleToLanguage(localeTag)
            resolveLanguageManager().setActiveLanguage(currentLanguage)
            langButtonView?.text = currentLanguage.displayName
            refreshMicButton(isListening = dictationActiveForIme)
            updateStatus("Voice language: ${currentLanguage.displayName} (${currentLanguage.nativeLabel})")
        }
    }

    override fun onCreateInputView(): View {
        val dp = { v: Int ->
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                v.toFloat(),
                resources.displayMetrics
            ).toInt()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#080C16"))
            setPadding(dp(12), dp(10), dp(12), dp(14))
        }

        // Top bar: Brand + Language Switch + Read-Back + Keyboard Switcher + Hide
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }

        val brandLabel = TextView(this).apply {
            text = "BUDS AI VOICE"
            setTextColor(Color.parseColor("#00E5FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val langBtn = createPillButton(currentLanguage.displayName, "#162138", "#E6F4FF", dp).apply {
            contentDescription = "Switch dictation language"
            setOnClickListener {
                currentLanguage = when (currentLanguage) {
                    VoiceLanguageMode.HINGLISH -> VoiceLanguageMode.HINDI
                    VoiceLanguageMode.HINDI -> VoiceLanguageMode.ENGLISH
                    VoiceLanguageMode.ENGLISH -> VoiceLanguageMode.HINGLISH
                }
                resolveLanguageManager().setActiveLanguage(currentLanguage)
                text = currentLanguage.displayName
                refreshMicButton(isListening = dictationActiveForIme)
                updateStatus("Dictation language: ${currentLanguage.displayName} (${currentLanguage.nativeLabel})")
            }
        }
        langButtonView = langBtn

        val readBackBtn = createPillButton("Read", "#162138", "#00E5FF", dp).apply {
            contentDescription = "Read back dictated text aloud"
            setOnClickListener { readBackCurrentField() }
        }

        val switchImeBtn = createPillButton("Switch", "#162138", "#9EC5E8", dp).apply {
            contentDescription = "Switch keyboard"
            setOnClickListener {
                val switched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { switchToNextInputMethod(false) }.getOrDefault(false)
                } else {
                    false
                }
                if (!switched) {
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.showInputMethodPicker()
                }
            }
        }

        val hideBtn = createPillButton("Hide", "#162138", "#9EC5E8", dp).apply {
            contentDescription = "Hide keyboard"
            setOnClickListener { requestHideSelf(0) }
        }

        topRow.addView(brandLabel)
        topRow.addView(langBtn)
        topRow.addView(readBackBtn)
        topRow.addView(switchImeBtn)
        topRow.addView(hideBtn)

        // Live status strip
        val statusTv = TextView(this).apply {
            text = "Tap Speak to dictate in ${currentLanguage.displayName}"
            setTextColor(Color.parseColor("#B8CBE0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(6))
        }
        statusTextView = statusTv

        // Real microphone audio activity bar (driven strictly by LanguageManager RMS)
        val rmsBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = ColorStateList.valueOf(Color.parseColor("#00E5FF"))
            progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#182238"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(4)
            ).apply { bottomMargin = dp(8) }
        }
        rmsProgressBar = rmsBar

        // Primary Voice Dictation Button
        val micBtn = Button(this).apply {
            text = "TAP TO SPEAK (${currentLanguage.displayName})"
            contentDescription = "Start or stop voice dictation"
            setTextColor(Color.parseColor("#04101B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            isAllCaps = false
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#00E5FF"), Color.parseColor("#5B7CFF"))
            ).apply { cornerRadius = dp(22).toFloat() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(52)
            ).apply { bottomMargin = dp(10) }
            setOnClickListener { toggleVoiceDictation() }
        }
        micButtonView = micBtn

        // Punctuation & Undo quick row (supports Hindi Purn Viram '।' + English punctuation)
        val punctRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        listOf(".", ",", "?", "!", "।").forEach { symbol ->
            val key = createKeyButton(symbol, "#131C30", "#E8F1FC", 1f, dp).apply {
                setOnClickListener {
                    currentInputConnection?.finishComposingText()
                    currentInputConnection?.commitText(symbol, 1)
                }
            }
            punctRow.addView(key)
        }
        val undoBtn = createKeyButton("Undo", "#1E1A30", "#C5B4FF", 1.25f, dp).apply {
            contentDescription = "Undo last dictated phrase"
            setOnClickListener { undoLastDictation() }
        }
        punctRow.addView(undoBtn)

        // Essential editing row: Delete | Space | Enter / Send
        val editRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val deleteBtn = createKeyButton("⌫ Delete", "#261728", "#FFB3C1", 1.1f, dp).apply {
            contentDescription = "Delete character"
            setOnClickListener {
                currentInputConnection?.finishComposingText()
                currentInputConnection?.deleteSurroundingText(1, 0)
            }
        }
        val spaceBtn = createKeyButton("Space", "#162138", "#FFFFFF", 2.0f, dp).apply {
            contentDescription = "Insert space"
            setOnClickListener {
                currentInputConnection?.finishComposingText()
                currentInputConnection?.commitText(" ", 1)
            }
        }
        val enterBtn = createKeyButton("↵ Enter", "#153243", "#00E5FF", 1.1f, dp).apply {
            contentDescription = "Enter or send"
            setOnClickListener { performEnterOrAction() }
        }
        editRow.addView(deleteBtn)
        editRow.addView(spaceBtn)
        editRow.addView(enterBtn)

        root.addView(topRow)
        root.addView(statusTv)
        root.addView(rmsBar)
        root.addView(micBtn)
        root.addView(punctRow)
        root.addView(editRow)

        observeLanguageManagerState()
        return root
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        stopVoiceDictation()
    }

    override fun onDestroy() {
        stopVoiceDictation()
        stateObserverJob?.cancel()
        ownFallbackLanguageManager?.shutdown()
        ownFallbackLanguageManager = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeLanguageManagerState() {
        stateObserverJob?.cancel()
        val manager = resolveLanguageManager()
        stateObserverJob = serviceScope.launch {
            manager.state.collectLatest { state ->
                if (!dictationActiveForIme && !state.isListening) return@collectLatest
                renderLanguageState(state)
            }
        }
    }

    private fun renderLanguageState(state: LanguageManagerState) {
        rmsProgressBar?.progress = if (state.isListening) {
            (state.rmsNormalized.coerceIn(0f, 1f) * 100f).roundToInt()
        } else {
            0
        }

        if (state.isListening) {
            refreshMicButton(isListening = true)
            if (state.partialTranscript.isNotBlank()) {
                currentInputConnection?.setComposingText(state.partialTranscript, 1)
                updateStatus("Hearing (${state.detectedInputLanguage.displayName}): ${state.partialTranscript}")
            } else {
                updateStatus(state.statusMessage)
            }
        } else if (dictationActiveForIme) {
            dictationActiveForIme = false
            refreshMicButton(isListening = false)
            releaseBluetoothMicRouting()
            if (state.lastError != null) {
                currentInputConnection?.finishComposingText()
                updateStatus(state.lastError)
            }
        }
    }

    private fun toggleVoiceDictation() {
        val manager = resolveLanguageManager()
        if (dictationActiveForIme || manager.state.value.isListening) {
            stopVoiceDictation()
            updateStatus("Voice dictation paused")
            return
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMic) {
            updateStatus("Microphone permission required — opening BUDS AI Permissions")
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("open_route", "permissions")
            }
            runCatching { startActivity(intent) }
            return
        }

        serviceScope.launch {
            val app = application as? BudsAiApplication
            val settings = runCatching { app?.repository?.currentSettings() }.getOrNull()
            val offlineOnly = settings?.features?.offlineModeOnly ?: false
            if (settings?.features?.bluetoothEngine == true && settings.preferBluetoothMic) {
                app?.audioTtsEngine?.prepareInputRouting(true)
            }

            dictationActiveForIme = true
            refreshMicButton(isListening = true)
            updateStatus("Listening (${currentLanguage.displayName})...")

            manager.startListening(
                languageMode = currentLanguage,
                preferOffline = offlineOnly,
                onResultOverride = { result -> commitDictationResult(result) }
            )
        }
    }

    private fun commitDictationResult(result: LanguageRecognitionResult) {
        dictationActiveForIme = false
        refreshMicButton(isListening = false)
        rmsProgressBar?.progress = 0
        releaseBluetoothMicRouting()

        val formatted = formatDictatedText(result.normalizedTranscript, result.detectedPattern)
        if (formatted.isBlank()) {
            currentInputConnection?.finishComposingText()
            updateStatus("No speech detected")
            return
        }

        val textToCommit = if (formatted.endsWith("\n")) formatted else "$formatted "
        currentInputConnection?.commitText(textToCommit, 1)
        lastCommittedText = textToCommit
        lastCommittedLength = textToCommit.length
        updateStatus("Inserted (${result.detectedPattern.displayName}): \"$formatted\"")
    }

    private fun undoLastDictation() {
        val ic = currentInputConnection ?: return
        ic.finishComposingText()
        if (lastCommittedLength > 0) {
            ic.deleteSurroundingText(lastCommittedLength, 0)
            updateStatus("Undid last dictated phrase")
            lastCommittedLength = 0
            lastCommittedText = ""
        } else {
            updateStatus("Nothing to undo")
        }
    }

    private fun readBackCurrentField() {
        val ic = currentInputConnection
        val before = ic?.getTextBeforeCursor(200, 0)?.toString().orEmpty()
        val after = ic?.getTextAfterCursor(100, 0)?.toString().orEmpty()
        val sample = (before + after).trim().ifBlank { lastCommittedText.trim() }
        if (sample.isBlank()) {
            updateStatus("Type or dictate text first to read back")
            return
        }
        val manager = resolveLanguageManager()
        val detected = LanguageManager.detectLanguagePattern(sample)
        updateStatus("Reading back (${detected.displayName})...")
        manager.speak(text = sample, languageMode = detected, flushQueue = true)
    }

    private fun performEnterOrAction() {
        val ic = currentInputConnection ?: return
        ic.finishComposingText()
        val editorInfo = currentInputEditorInfo
        val imeAction = editorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        if (imeAction != EditorInfo.IME_ACTION_NONE &&
            imeAction != EditorInfo.IME_ACTION_UNSPECIFIED &&
            (editorInfo.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0
        ) {
            ic.performEditorAction(imeAction)
        } else {
            ic.commitText("\n", 1)
        }
    }

    private fun stopVoiceDictation() {
        dictationActiveForIme = false
        currentInputConnection?.finishComposingText()
        resolveLanguageManager().stopListening()
        releaseBluetoothMicRouting()
        rmsProgressBar?.progress = 0
        refreshMicButton(isListening = false)
    }

    private fun releaseBluetoothMicRouting() {
        val app = application as? BudsAiApplication
        app?.audioTtsEngine?.releaseInputRouting()
    }

    private fun updateStatus(msg: String) {
        statusTextView?.text = msg
    }

    private fun refreshMicButton(isListening: Boolean) {
        micButtonView?.text = if (isListening) {
            "LISTENING... TAP TO STOP"
        } else {
            "TAP TO SPEAK (${currentLanguage.displayName})"
        }
    }

    private fun createPillButton(label: String, bgHex: String, textHex: String, dp: (Int) -> Int): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor(textHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            minHeight = dp(36)
            minimumHeight = dp(36)
            minWidth = dp(48)
            minimumWidth = dp(48)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(14).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(36)
            ).apply { marginStart = dp(6) }
        }
    }

    private fun createKeyButton(
        label: String,
        bgHex: String,
        textHex: String,
        weight: Float,
        dp: (Int) -> Int
    ): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor(textHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(46), weight).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            }
        }
    }

    companion object {
        fun mapSubtypeLocaleToLanguage(localeTag: String): VoiceLanguageMode {
            val normalized = localeTag.lowercase().replace('_', '-')
            return when {
                normalized.startsWith("hi") -> VoiceLanguageMode.HINDI
                normalized == "en-in" -> VoiceLanguageMode.HINGLISH
                else -> VoiceLanguageMode.ENGLISH
            }
        }

        /**
         * Formats dictated speech for direct text-field insertion, converting spoken punctuation
         * commands in English, Hindi, and Hinglish into clean punctuation symbols.
         */
        fun formatDictatedText(rawText: String, languageMode: VoiceLanguageMode): String {
            val trimmed = rawText.trim()
            if (trimmed.isEmpty()) return ""

            val sentenceEnd = if (languageMode == VoiceLanguageMode.HINDI) "।" else "."

            var formatted = trimmed
                .replace(Regex("\\b(new line|next line)\\b", RegexOption.IGNORE_CASE), "\n")
                .replace("नई लाइन", "\n")
                .replace(Regex("\\b(question mark)\\b", RegexOption.IGNORE_CASE), "?")
                .replace("प्रश्नवाचक चिन्ह", "?")
                .replace(Regex("\\b(exclamation mark|exclamation point)\\b", RegexOption.IGNORE_CASE), "!")
                .replace(Regex("\\b(full stop|period)\\b", RegexOption.IGNORE_CASE), sentenceEnd)
                .replace("पूर्ण विराम", "।")
                .replace(Regex("\\bcomma\\b", RegexOption.IGNORE_CASE), ",")
                .replace("कॉमा", ",")

            // Remove spaces directly before punctuation marks and tidy horizontal whitespace
            formatted = formatted
                .replace(Regex("[ \\t]+([.,?!।])"), "$1")
                .replace(Regex("[ \\t]*\\n[ \\t]*"), "\n")
                .replace(Regex("[ \\t]{2,}"), " ")
                .trim()

            return formatted
        }
    }
}
