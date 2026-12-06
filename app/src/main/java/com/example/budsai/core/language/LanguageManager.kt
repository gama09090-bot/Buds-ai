package com.example.budsai.core.language

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import com.example.budsai.data.preferences.VoiceLanguageMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

/**
 * Result emitted when the LanguageManager's SpeechRecognizer finishes capturing an utterance.
 */
data class LanguageRecognitionResult(
    val rawTranscript: String,
    val normalizedTranscript: String,
    val confidence: Float,
    val requestedMode: VoiceLanguageMode,
    val detectedPattern: VoiceLanguageMode
)

/**
 * Recognizer locale parameters tailored for English, Hindi, or Hinglish code-switching.
 */
data class RecognizerLocaleConfig(
    val primaryLocaleTag: String,
    val preferenceLocaleTag: String,
    val secondaryHints: List<String>
)

/**
 * Reactive UI/service state exposed by [LanguageManager].
 */
data class LanguageManagerState(
    val activeLanguage: VoiceLanguageMode = VoiceLanguageMode.HINGLISH,
    val detectedInputLanguage: VoiceLanguageMode = VoiceLanguageMode.HINGLISH,
    val ttsReady: Boolean = false,
    val isSpeaking: Boolean = false,
    val hasHindiTts: Boolean = false,
    val hasEnglishTts: Boolean = false,
    val availableTtsVoices: List<String> = emptyList(),
    val activeTtsVoiceName: String = "",
    val isListening: Boolean = false,
    val isReadyForSpeech: Boolean = false,
    val isOnDeviceSttSupported: Boolean = false,
    val partialTranscript: String = "",
    val finalTranscript: String = "",
    val confidence: Float = 0f,
    val rmsNormalized: Float = 0f,
    val statusMessage: String = "Initializing English, Hindi & Hinglish engines...",
    val lastError: String? = null
)

/**
 * Unified Language Manager that initializes and coordinates Android's Text-to-Speech (TTS) engine
 * and Speech Recognition listener for English, Hindi, and Hinglish input patterns.
 */
class LanguageManager(
    context: Context,
    private val onSpeechResult: ((LanguageRecognitionResult) -> Unit)? = null
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var timeoutRunnable: Runnable? = null
    private var currentFocusRequest: AudioFocusRequest? = null
    private var onUtteranceCompleted: (() -> Unit)? = null

    private var speechRate: Float = 1.0f
    private var volumeLevel: Float = 0.9f

    private val _state = MutableStateFlow(LanguageManagerState())
    val state: StateFlow<LanguageManagerState> = _state.asStateFlow()

    init {
        initializeTts()
        refreshSpeechCapabilities()
    }

    /**
     * Initializes Android's Text-to-Speech engine and checks Hindi (`hi-IN`) and English (`en-IN`/`en-US`)
     * voice pack availability.
     */
    private fun initializeTts() {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _state.value = _state.value.copy(isSpeaking = true)
                    }

                    override fun onDone(utteranceId: String?) {
                        _state.value = _state.value.copy(isSpeaking = false)
                        abandonAudioFocus()
                        val done = onUtteranceCompleted
                        onUtteranceCompleted = null
                        done?.invoke()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _state.value = _state.value.copy(isSpeaking = false)
                        abandonAudioFocus()
                        onUtteranceCompleted = null
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _state.value = _state.value.copy(isSpeaking = false)
                        abandonAudioFocus()
                        onUtteranceCompleted = null
                    }
                })

                val hiLocale = Locale.forLanguageTag("hi-IN")
                val enInLocale = Locale.forLanguageTag("en-IN")
                val hasHindi = engine.isLanguageAvailable(hiLocale) >= TextToSpeech.LANG_AVAILABLE
                val hasEnglish = engine.isLanguageAvailable(enInLocale) >= TextToSpeech.LANG_AVAILABLE ||
                    engine.isLanguageAvailable(Locale.US) >= TextToSpeech.LANG_AVAILABLE

                val voices = runCatching { engine.voices?.toList().orEmpty() }
                    .getOrDefault(emptyList())
                    .filter { it.locale.language in setOf("hi", "en") }
                    .sortedBy { it.name }
                    .take(20)
                    .map { it.name }

                val summary = when {
                    hasHindi && hasEnglish -> "English, Hindi & Hinglish TTS ready"
                    hasEnglish -> "English & Hinglish TTS ready (install Hindi voice pack for Devanagari)"
                    hasHindi -> "Hindi TTS ready"
                    else -> "System TTS ready with default locale"
                }

                _state.value = _state.value.copy(
                    ttsReady = true,
                    hasHindiTts = hasHindi,
                    hasEnglishTts = hasEnglish,
                    availableTtsVoices = voices,
                    activeTtsVoiceName = engine.voice?.name.orEmpty(),
                    statusMessage = summary
                )
            } else {
                _state.value = _state.value.copy(
                    ttsReady = false,
                    statusMessage = "Text-to-Speech unavailable on this device",
                    lastError = "TTS initialization failed (status $status)"
                )
            }
        }
    }

    fun setActiveLanguage(language: VoiceLanguageMode) {
        _state.value = _state.value.copy(activeLanguage = language)
    }

    fun configureTts(rate: Float = 1.0f, volume: Float = 0.9f, preferredVoiceName: String = "") {
        speechRate = rate.coerceIn(0.6f, 2.0f)
        volumeLevel = volume.coerceIn(0.1f, 1.0f)
        val engine = tts ?: return
        engine.setSpeechRate(speechRate)
        if (preferredVoiceName.isNotBlank()) {
            val match: Voice? = runCatching {
                engine.voices?.firstOrNull { it.name == preferredVoiceName }
            }.getOrNull()
            if (match != null) {
                engine.voice = match
                _state.value = _state.value.copy(activeTtsVoiceName = match.name)
            }
        }
    }

    /**
     * Speaks [text] using automatic script/pattern-aware locale selection across English, Hindi,
     * and Hinglish, ducking background music via transient audio focus.
     */
    fun speak(
        text: String,
        languageMode: VoiceLanguageMode = _state.value.activeLanguage,
        flushQueue: Boolean = true,
        onDone: (() -> Unit)? = null
    ) {
        val clean = text.trim()
        val engine = tts
        if (clean.isEmpty() || engine == null || !_state.value.ttsReady) {
            onDone?.invoke()
            return
        }

        requestTransientAudioFocus()
        val desiredTag = selectTtsLocaleTag(clean, languageMode)
        val desiredLocale = Locale.forLanguageTag(desiredTag)
        val resolvedLocale = when {
            engine.isLanguageAvailable(desiredLocale) >= TextToSpeech.LANG_AVAILABLE -> desiredLocale
            engine.isLanguageAvailable(Locale.forLanguageTag("en-IN")) >= TextToSpeech.LANG_AVAILABLE ->
                Locale.forLanguageTag("en-IN")
            else -> Locale.US
        }
        engine.language = resolvedLocale
        engine.setSpeechRate(speechRate)

        onUtteranceCompleted = onDone
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volumeLevel)
        }
        val queueMode = if (flushQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        engine.speak(clean, queueMode, params, UUID.randomUUID().toString())
    }

    fun stopSpeaking() {
        onUtteranceCompleted = null
        runCatching { tts?.stop() }
        _state.value = _state.value.copy(isSpeaking = false)
        abandonAudioFocus()
    }

    fun refreshSpeechCapabilities(): Boolean {
        val onDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)
        } else {
            false
        }
        val standard = runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)
        _state.value = _state.value.copy(isOnDeviceSttSupported = onDevice)
        return onDevice || standard
    }

    /**
     * Starts Android [SpeechRecognizer] configured for English, Hindi, or Hinglish input patterns.
     */
    fun startListening(
        languageMode: VoiceLanguageMode = _state.value.activeLanguage,
        preferOffline: Boolean = false,
        onResultOverride: ((LanguageRecognitionResult) -> Unit)? = null
    ) {
        mainHandler.post {
            if (ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.RECORD_AUDIO
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                _state.value = _state.value.copy(
                    isListening = false,
                    lastError = "RECORD_AUDIO permission is required before listening.",
                    statusMessage = "Microphone permission missing"
                )
                return@post
            }

            val onDeviceAvailable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)
            } else {
                false
            }
            val standardAvailable = runCatching {
                SpeechRecognizer.isRecognitionAvailable(appContext)
            }.getOrDefault(false)

            if (!onDeviceAvailable && !standardAvailable) {
                _state.value = _state.value.copy(
                    isListening = false,
                    lastError = "No Speech Recognition service is available on this device.",
                    statusMessage = "Speech recognition unavailable"
                )
                return@post
            }

            if (preferOffline && !onDeviceAvailable) {
                _state.value = _state.value.copy(
                    isListening = false,
                    lastError = "On-device offline speech pack is not installed on this device.",
                    statusMessage = "Offline speech pack unavailable"
                )
                return@post
            }

            releaseRecognizerInternal()

            val useOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                onDeviceAvailable && (preferOffline || !hasInternetConnection())

            val recognizer = try {
                if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(appContext)
                }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    isListening = false,
                    lastError = "Failed to initialize SpeechRecognizer: ${e.localizedMessage ?: "unknown"}"
                )
                return@post
            }

            speechRecognizer = recognizer
            recognizer.setRecognitionListener(
                createRecognitionListener(languageMode, onResultOverride ?: onSpeechResult)
            )

            val localeConfig = buildRecognizerLocaleConfig(languageMode)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeConfig.primaryLocaleTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeConfig.preferenceLocaleTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200L)
                if (localeConfig.secondaryHints.isNotEmpty()) {
                    putExtra(
                        "android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES",
                        localeConfig.secondaryHints.toTypedArray()
                    )
                }
                if (useOnDevice || preferOffline) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
            }

            _state.value = _state.value.copy(
                activeLanguage = languageMode,
                isListening = true,
                isReadyForSpeech = false,
                partialTranscript = "",
                rmsNormalized = 0f,
                lastError = null,
                statusMessage = "Listening (${languageMode.displayName})..."
            )

            scheduleListeningTimeout()
            runCatching {
                recognizer.startListening(intent)
            }.onFailure { err ->
                cancelTimeout()
                releaseRecognizerInternal()
                _state.value = _state.value.copy(
                    isListening = false,
                    rmsNormalized = 0f,
                    lastError = "Unable to start speech recognition: ${err.localizedMessage ?: "error"}",
                    statusMessage = "Speech recognition failed"
                )
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            cancelTimeout()
            runCatching { speechRecognizer?.stopListening() }
            releaseRecognizerInternal()
            _state.value = _state.value.copy(
                isListening = false,
                isReadyForSpeech = false,
                rmsNormalized = 0f,
                statusMessage = "Stopped listening"
            )
        }
    }

    fun shutdown() {
        stopSpeaking()
        stopListening()
        runCatching { tts?.shutdown() }
        tts = null
    }

    private fun createRecognitionListener(
        requestedMode: VoiceLanguageMode,
        callback: ((LanguageRecognitionResult) -> Unit)?
    ): RecognitionListener {
        return object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _state.value = _state.value.copy(
                    isReadyForSpeech = true,
                    statusMessage = "Speak now (${requestedMode.displayName})..."
                )
            }

            override fun onBeginningOfSpeech() {
                _state.value = _state.value.copy(statusMessage = "Hearing voice...")
            }

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _state.value = _state.value.copy(rmsNormalized = normalized)
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                _state.value = _state.value.copy(
                    statusMessage = "Processing speech...",
                    rmsNormalized = 0f
                )
            }

            override fun onError(error: Int) {
                cancelTimeout()
                releaseRecognizerInternal()
                val message = mapSpeechError(error)
                _state.value = _state.value.copy(
                    isListening = false,
                    isReadyForSpeech = false,
                    rmsNormalized = 0f,
                    lastError = message,
                    statusMessage = message
                )
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotEmpty()) {
                    _state.value = _state.value.copy(
                        partialTranscript = partial,
                        detectedInputLanguage = detectLanguagePattern(partial)
                    )
                }
            }

            override fun onResults(results: Bundle?) {
                cancelTimeout()
                val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                val raw = candidates.firstOrNull()?.trim().orEmpty()
                val confidence = scores?.firstOrNull()?.takeIf { it in 0f..1f } ?: if (raw.isNotEmpty()) 0.85f else 0f

                releaseRecognizerInternal()

                if (raw.isBlank()) {
                    _state.value = _state.value.copy(
                        isListening = false,
                        isReadyForSpeech = false,
                        rmsNormalized = 0f,
                        lastError = "No speech recognized.",
                        statusMessage = "No speech heard"
                    )
                    return
                }

                val normalized = normalizeInputTranscript(raw)
                val detected = detectLanguagePattern(normalized)

                _state.value = _state.value.copy(
                    isListening = false,
                    isReadyForSpeech = false,
                    rmsNormalized = 0f,
                    partialTranscript = raw,
                    finalTranscript = normalized,
                    confidence = confidence,
                    detectedInputLanguage = detected,
                    lastError = null,
                    statusMessage = "Recognized ${detected.displayName} (${(confidence * 100).toInt()}%)"
                )

                callback?.invoke(
                    LanguageRecognitionResult(
                        rawTranscript = raw,
                        normalizedTranscript = normalized,
                        confidence = confidence,
                        requestedMode = requestedMode,
                        detectedPattern = detected
                    )
                )
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }
    }

    private fun scheduleListeningTimeout() {
        cancelTimeout()
        val runnable = Runnable {
            if (_state.value.isListening) {
                releaseRecognizerInternal()
                _state.value = _state.value.copy(
                    isListening = false,
                    isReadyForSpeech = false,
                    rmsNormalized = 0f,
                    lastError = "Speech recognition timed out.",
                    statusMessage = "Listening timed out"
                )
            }
        }
        timeoutRunnable = runnable
        mainHandler.postDelayed(runnable, LISTENING_TIMEOUT_MS)
    }

    private fun cancelTimeout() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
    }

    private fun releaseRecognizerInternal() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun hasInternetConnection(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun requestTransientAudioFocus() {
        abandonAudioFocus()
        val am = audioManager ?: return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    runCatching { tts?.stop() }
                    _state.value = _state.value.copy(isSpeaking = false)
                }
            }
            .build()
        currentFocusRequest = request
        runCatching { am.requestAudioFocus(request) }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        currentFocusRequest?.let { req ->
            runCatching { am.abandonAudioFocusRequest(req) }
        }
        currentFocusRequest = null
    }

    companion object {
        private const val LISTENING_TIMEOUT_MS = 12_000L

        private val HINGLISH_MARKERS = setOf(
            "kholo", "chalao", "karo", "band", "batao", "padho", "bhejo", "sunao", "roko",
            "badhao", "kam", "agla", "pichla", "gana", "gaana", "awaz", "awaaz", "abhi",
            "kitne", "baje", "kya", "hai", "hain", "meri", "mera", "mere", "naam", "ka",
            "ki", "ke", "ko", "par", "mein", "haan", "nahi", "namaste", "chalu", "dhoondo",
            "likho", "dekho", "jyada", "tezi"
        )

        /**
         * Classifies spoken/typed input as [VoiceLanguageMode.HINDI] (Devanagari script),
         * [VoiceLanguageMode.HINGLISH] (Romanized Hindi / Hindi-English code-switching),
         * or [VoiceLanguageMode.ENGLISH].
         */
        fun detectLanguagePattern(text: String): VoiceLanguageMode {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return VoiceLanguageMode.ENGLISH

            if (trimmed.any { it in '\u0900'..'\u097F' }) {
                return VoiceLanguageMode.HINDI
            }

            val tokens = trimmed
                .lowercase(Locale.ROOT)
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }

            if (tokens.any { it in HINGLISH_MARKERS }) {
                return VoiceLanguageMode.HINGLISH
            }
            return VoiceLanguageMode.ENGLISH
        }

        /**
         * Selects the optimal BCP-47 TTS locale tag for speaking [text] in [mode].
         */
        fun selectTtsLocaleTag(text: String, mode: VoiceLanguageMode): String {
            if (text.any { it in '\u0900'..'\u097F' } || mode == VoiceLanguageMode.HINDI) {
                return "hi-IN"
            }
            return when (mode) {
                VoiceLanguageMode.HINGLISH -> "en-IN"
                VoiceLanguageMode.ENGLISH -> "en-US"
                VoiceLanguageMode.HINDI -> "hi-IN"
            }
        }

        /**
         * Builds SpeechRecognizer locale configuration for English, Hindi, and Hinglish modes.
         */
        fun buildRecognizerLocaleConfig(mode: VoiceLanguageMode): RecognizerLocaleConfig = when (mode) {
            VoiceLanguageMode.HINDI -> RecognizerLocaleConfig(
                primaryLocaleTag = "hi-IN",
                preferenceLocaleTag = "hi-IN",
                secondaryHints = listOf("en-IN")
            )
            VoiceLanguageMode.HINGLISH -> RecognizerLocaleConfig(
                primaryLocaleTag = "en-IN",
                preferenceLocaleTag = "en-IN",
                secondaryHints = listOf("hi-IN", "en-US")
            )
            VoiceLanguageMode.ENGLISH -> RecognizerLocaleConfig(
                primaryLocaleTag = "en-US",
                preferenceLocaleTag = "en-US",
                secondaryHints = listOf("en-IN")
            )
        }

        /**
         * Normalizes raw STT transcripts across English, Hindi, and Hinglish patterns
         * (e.g., unifying common spacing variations for popular app names and punctuation).
         */
        fun normalizeInputTranscript(raw: String): String {
            return raw
                .trim()
                .replace("।", " ")
                .replace(Regex("\\s+"), " ")
                .replace(Regex("\\bwhats\\s+app\\b", RegexOption.IGNORE_CASE), "WhatsApp")
                .replace(Regex("\\byou\\s+tube\\b", RegexOption.IGNORE_CASE), "YouTube")
                .trim()
        }

        fun mapSpeechError(errorCode: Int): String = when (errorCode) {
            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error — check if another app holds the microphone."
            SpeechRecognizer.ERROR_CLIENT -> "Speech recognizer reset — tap listen again."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied."
            SpeechRecognizer.ERROR_NETWORK -> "Network error during speech recognition."
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network timeout."
            SpeechRecognizer.ERROR_NO_MATCH -> "Could not recognize speech. Speak clearly and try again."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer busy — please wait a moment."
            SpeechRecognizer.ERROR_SERVER -> "Speech recognition service temporarily unavailable."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected before timeout."
            else -> "Speech recognition error (code $errorCode)."
        }
    }
}
