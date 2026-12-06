package com.example.budsai.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.budsai.core.bluetooth.BluetoothAudioManager
import com.example.budsai.data.preferences.VoiceLanguageMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

data class TtsState(
    val isReady: Boolean = false,
    val isSpeaking: Boolean = false,
    val hasHindiVoice: Boolean = false,
    val hasEnglishVoice: Boolean = false,
    val availableVoices: List<String> = emptyList(),
    val activeVoiceName: String = "",
    val statusNote: String = "Initializing speech synthesizer..."
)

class SmartAudioAndTtsEngine(
    context: Context,
    private val bluetoothAudioManager: BluetoothAudioManager
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var tts: TextToSpeech? = null
    private var currentFocusRequest: AudioFocusRequest? = null
    private var onUtteranceCompleted: (() -> Unit)? = null
    private var speechRate: Float = 1.08f
    private var volumeLevel: Float = 0.9f

    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state.asStateFlow()

    init {
        initializeTts()
    }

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
                        val callback = onUtteranceCompleted
                        onUtteranceCompleted = null
                        callback?.invoke()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _state.value = _state.value.copy(isSpeaking = false)
                        abandonAudioFocus()
                        val callback = onUtteranceCompleted
                        onUtteranceCompleted = null
                        callback?.invoke()
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _state.value = _state.value.copy(isSpeaking = false)
                        abandonAudioFocus()
                        val callback = onUtteranceCompleted
                        onUtteranceCompleted = null
                        callback?.invoke()
                    }
                })

                val voices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
                val hindiSupported = engine.isLanguageAvailable(Locale("hi", "IN")) >= TextToSpeech.LANG_AVAILABLE
                val englishSupported = engine.isLanguageAvailable(Locale("en", "IN")) >= TextToSpeech.LANG_AVAILABLE ||
                    engine.isLanguageAvailable(Locale.US) >= TextToSpeech.LANG_AVAILABLE

                val filteredNames = voices
                    .filter { it.locale.language in setOf("hi", "en") }
                    .sortedBy { it.name }
                    .take(18)
                    .map { it.name }

                val note = when {
                    hindiSupported && englishSupported -> "Hindi & English TTS ready"
                    englishSupported -> "English TTS ready (install Hindi voice pack in Android TTS settings for Devanagari)"
                    hindiSupported -> "Hindi TTS ready"
                    else -> "System TTS initialized with default locale"
                }

                _state.value = TtsState(
                    isReady = true,
                    isSpeaking = false,
                    hasHindiVoice = hindiSupported,
                    hasEnglishVoice = englishSupported,
                    availableVoices = filteredNames,
                    activeVoiceName = engine.voice?.name ?: "",
                    statusNote = note
                )
            } else {
                _state.value = _state.value.copy(
                    isReady = false,
                    statusNote = "Text-to-Speech unavailable on this device"
                )
            }
        }
    }

    fun configure(rate: Float, volume: Float, preferredVoiceName: String) {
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
                _state.value = _state.value.copy(activeVoiceName = match.name)
            }
        }
    }

    fun speak(
        text: String,
        languageMode: VoiceLanguageMode = VoiceLanguageMode.HINGLISH,
        flushQueue: Boolean = true,
        onDone: (() -> Unit)? = null
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            onDone?.invoke()
            return
        }
        val engine = tts
        if (engine == null || !_state.value.isReady) {
            onDone?.invoke()
            return
        }

        requestTransientAudioFocus()
        applyLocaleForText(engine, clean, languageMode)
        engine.setSpeechRate(speechRate)

        onUtteranceCompleted = onDone
        val utteranceId = UUID.randomUUID().toString()
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volumeLevel)
        }
        val queueMode = if (flushQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        engine.speak(clean, queueMode, params, utteranceId)
    }

    fun stopSpeaking() {
        onUtteranceCompleted = null
        runCatching { tts?.stop() }
        _state.value = _state.value.copy(isSpeaking = false)
        abandonAudioFocus()
    }

    /**
     * Routes microphone input to connected Bluetooth earbuds if available & enabled,
     * falling back cleanly to the phone microphone when unavailable.
     */
    fun prepareInputRouting(preferBluetoothMic: Boolean): Boolean {
        val pref = if (preferBluetoothMic) {
            com.example.budsai.data.preferences.MicrophoneSourcePreference.AUTO_EARBUDS
        } else {
            com.example.budsai.data.preferences.MicrophoneSourcePreference.PHONE_ONLY
        }
        return prepareInputRouting(pref)
    }

    fun prepareInputRouting(preference: com.example.budsai.data.preferences.MicrophoneSourcePreference): Boolean {
        return bluetoothAudioManager.activatePreferredMicRouting(preference)
    }

    fun releaseInputRouting() {
        bluetoothAudioManager.releaseBluetoothMicRouting()
    }

    private fun applyLocaleForText(engine: TextToSpeech, text: String, mode: VoiceLanguageMode) {
        val containsDevanagari = text.any { it in '\u0900'..'\u097F' }
        val targetLocale = when {
            containsDevanagari || mode == VoiceLanguageMode.HINDI -> Locale("hi", "IN")
            mode == VoiceLanguageMode.HINGLISH -> Locale("en", "IN")
            else -> Locale.US
        }
        val availability = engine.isLanguageAvailable(targetLocale)
        if (availability >= TextToSpeech.LANG_AVAILABLE) {
            engine.language = targetLocale
        } else {
            engine.language = Locale.US
        }
    }

    private fun requestTransientAudioFocus() {
        abandonAudioFocus()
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
        runCatching { audioManager.requestAudioFocus(request) }
    }

    private fun abandonAudioFocus() {
        currentFocusRequest?.let { req ->
            runCatching { audioManager.abandonAudioFocusRequest(req) }
        }
        currentFocusRequest = null
    }

    fun shutdown() {
        stopSpeaking()
        releaseInputRouting()
        runCatching { tts?.shutdown() }
        tts = null
    }
}
