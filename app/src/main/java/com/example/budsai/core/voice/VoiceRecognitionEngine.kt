package com.example.budsai.core.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.example.budsai.data.preferences.VoiceLanguageMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SpeechRecognitionMode {
    ON_DEVICE,
    ONLINE_FALLBACK,
    UNAVAILABLE
}

data class SpeechRecognitionState(
    val isListening: Boolean = false,
    val isReadyForSpeech: Boolean = false,
    val partialTranscript: String = "",
    val finalTranscript: String = "",
    val topCandidates: List<String> = emptyList(),
    val confidence: Float = 0f,
    val rmsNormalized: Float = 0f,
    val activeLanguage: VoiceLanguageMode = VoiceLanguageMode.HINGLISH,
    val recognitionMode: SpeechRecognitionMode = SpeechRecognitionMode.UNAVAILABLE,
    val isOnDeviceSupported: Boolean = false,
    val isNetworkAvailable: Boolean = false,
    val isPreWarmed: Boolean = false,
    val lastRecognitionLatencyMs: Long = 0L,
    val statusMessage: String = "Tap mic to speak in Hindi, English, or Hinglish",
    val lastError: String? = null
)

/**
 * Ultra-low-latency SpeechRecognizer wrapper:
 * - Pre-warms and keeps a reusable [SpeechRecognizer] (preferring on-device API 31+) ready in memory
 *   to avoid cold-start binder overhead.
 * - Evaluates `onPartialResults()` in real time via [onPartialCandidates] so confirmation replies
 *   ("haan", "yes", "no", "next") and unambiguous instant commands execute in <200ms without
 *   waiting for Android's end-of-speech silence timeout.
 * - Uses snappy silence endpointing (650ms complete / 450ms possibly-complete / 250ms minimum).
 */
class VoiceRecognitionEngine(
    private val context: Context,
    private val onPartialCandidates: ((candidates: List<String>, language: VoiceLanguageMode) -> Boolean)? = null,
    private val onFinalResult: (
        candidates: List<String>,
        confidenceScores: FloatArray?,
        language: VoiceLanguageMode
    ) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var recognizerIsOnDevice: Boolean = false
    private var timeoutRunnable: Runnable? = null
    private var sessionStartedAtMs: Long = 0L
    private var speechEndedAtMs: Long = 0L
    private var partialShortCircuited: Boolean = false

    private val _state = MutableStateFlow(SpeechRecognitionState())
    val state: StateFlow<SpeechRecognitionState> = _state.asStateFlow()

    init {
        refreshCapabilities(offlineOnly = false)
        preWarm(offlineOnly = false)
    }

    /**
     * Pre-warms the Android SpeechRecognizer instance on the Main thread so first voice capture
     * starts immediately with zero binder cold-start delay.
     */
    fun preWarm(offlineOnly: Boolean = false) {
        mainHandler.post {
            val mode = refreshCapabilities(offlineOnly)
            if (mode == SpeechRecognitionMode.UNAVAILABLE) return@post
            val wantOnDevice = (mode == SpeechRecognitionMode.ON_DEVICE)
            if (speechRecognizer != null && recognizerIsOnDevice == wantOnDevice) {
                _state.value = _state.value.copy(isPreWarmed = true)
                return@post
            }
            releaseRecognizerInternal()
            val created = createRecognizerForMode(wantOnDevice)
            if (created != null) {
                speechRecognizer = created
                recognizerIsOnDevice = wantOnDevice
                _state.value = _state.value.copy(isPreWarmed = true)
            }
        }
    }

    fun refreshCapabilities(offlineOnly: Boolean): SpeechRecognitionMode {
        val isOnDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)
        } else {
            false
        }
        val isStandardAvailable = runCatching {
            SpeechRecognizer.isRecognitionAvailable(appContext)
        }.getOrDefault(false)
        val hasNetwork = hasActiveInternet()

        val mode = when {
            offlineOnly && isOnDevice -> SpeechRecognitionMode.ON_DEVICE
            offlineOnly && !isOnDevice -> SpeechRecognitionMode.UNAVAILABLE
            // Prefer low-latency on-device recognizer whenever available on API 31+
            isOnDevice -> SpeechRecognitionMode.ON_DEVICE
            isStandardAvailable && hasNetwork -> SpeechRecognitionMode.ONLINE_FALLBACK
            isStandardAvailable -> SpeechRecognitionMode.ONLINE_FALLBACK
            else -> SpeechRecognitionMode.UNAVAILABLE
        }

        val status = when (mode) {
            SpeechRecognitionMode.ON_DEVICE ->
                "On-device low-latency speech engine ready"
            SpeechRecognitionMode.ONLINE_FALLBACK ->
                if (hasNetwork) "Ready (Android Speech Recognition online)"
                else "No offline speech pack detected — connect internet or type command below"
            SpeechRecognitionMode.UNAVAILABLE ->
                if (offlineOnly) "Offline-only mode active, but Android on-device STT is unavailable on this phone. Use text input or disable Offline-only mode."
                else "No Android Speech Recognition service installed on this device. Text command input remains fully available offline."
        }

        _state.value = _state.value.copy(
            isOnDeviceSupported = isOnDevice,
            isNetworkAvailable = hasNetwork,
            recognitionMode = mode,
            statusMessage = status
        )
        return mode
    }

    fun startListening(language: VoiceLanguageMode, offlineOnly: Boolean) {
        mainHandler.post {
            if (ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.RECORD_AUDIO
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                _state.value = _state.value.copy(
                    isListening = false,
                    lastError = "Microphone permission is required to listen.",
                    statusMessage = "Grant Microphone permission in Permissions to use voice input."
                )
                return@post
            }

            val mode = refreshCapabilities(offlineOnly)
            if (mode == SpeechRecognitionMode.UNAVAILABLE) {
                _state.value = _state.value.copy(
                    isListening = false,
                    lastError = _state.value.statusMessage
                )
                return@post
            }

            if (offlineOnly && !_state.value.isOnDeviceSupported) {
                _state.value = _state.value.copy(
                    isListening = false,
                    lastError = "On-device offline speech recognition is not provided by Android on this device.",
                    statusMessage = "Offline STT unavailable — type command or turn off Offline-only mode."
                )
                return@post
            }

            if (!offlineOnly && !_state.value.isOnDeviceSupported && !_state.value.isNetworkAvailable) {
                _state.value = _state.value.copy(
                    isListening = false,
                    lastError = "Internet unavailable and no on-device speech engine detected.",
                    statusMessage = "Connect internet for speech recognition, or type commands offline."
                )
                return@post
            }

            val wantOnDevice = (mode == SpeechRecognitionMode.ON_DEVICE)
            val recognizer = if (speechRecognizer != null && recognizerIsOnDevice == wantOnDevice) {
                runCatching { speechRecognizer?.cancel() }
                speechRecognizer
            } else {
                releaseRecognizerInternal()
                createRecognizerForMode(wantOnDevice)?.also {
                    speechRecognizer = it
                    recognizerIsOnDevice = wantOnDevice
                }
            }

            if (recognizer == null) {
                _state.value = _state.value.copy(
                    isListening = false,
                    lastError = "Could not initialize speech engine."
                )
                return@post
            }

            partialShortCircuited = false
            sessionStartedAtMs = SystemClock.elapsedRealtime()
            speechEndedAtMs = 0L

            recognizer.setRecognitionListener(createListener(language))

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.localeTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.localeTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, COMPLETE_SILENCE_MS)
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                    POSSIBLY_COMPLETE_SILENCE_MS
                )
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, MIN_SPEECH_LENGTH_MS)
                if (offlineOnly || mode == SpeechRecognitionMode.ON_DEVICE) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
            }

            _state.value = _state.value.copy(
                isListening = true,
                isReadyForSpeech = false,
                isPreWarmed = true,
                partialTranscript = "",
                activeLanguage = language,
                lastError = null,
                rmsNormalized = 0.08f,
                statusMessage = "Listening (${language.displayName})..."
            )

            scheduleSafetyTimeout()
            runCatching {
                recognizer.startListening(intent)
            }.onFailure { err ->
                cancelTimeout()
                releaseRecognizerInternal()
                _state.value = _state.value.copy(
                    isListening = false,
                    rmsNormalized = 0f,
                    lastError = "Unable to start microphone: ${err.localizedMessage ?: "Unavailable"}",
                    statusMessage = "Microphone unavailable"
                )
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            cancelTimeout()
            partialShortCircuited = false
            runCatching { speechRecognizer?.cancel() }
            _state.value = _state.value.copy(
                isListening = false,
                isReadyForSpeech = false,
                rmsNormalized = 0f,
                statusMessage = "Microphone stopped"
            )
        }
    }

    fun destroy() {
        mainHandler.post {
            cancelTimeout()
            releaseRecognizerInternal()
            _state.value = _state.value.copy(isPreWarmed = false)
        }
    }

    private fun createRecognizerForMode(wantOnDevice: Boolean): SpeechRecognizer? = runCatching {
        if (wantOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
        } else {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        }
    }.getOrNull()

    private fun scheduleSafetyTimeout() {
        cancelTimeout()
        val runnable = Runnable {
            if (_state.value.isListening) {
                runCatching { speechRecognizer?.cancel() }
                _state.value = _state.value.copy(
                    isListening = false,
                    isReadyForSpeech = false,
                    rmsNormalized = 0f,
                    lastError = "Listening timed out. Tap the mic and speak clearly.",
                    statusMessage = "Speech timeout"
                )
            }
        }
        timeoutRunnable = runnable
        mainHandler.postDelayed(runnable, 10_000L)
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

    private fun hasActiveInternet(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun createListener(language: VoiceLanguageMode): RecognitionListener {
        return object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _state.value = _state.value.copy(
                    isReadyForSpeech = true,
                    statusMessage = "Speak now (${language.displayName})..."
                )
            }

            override fun onBeginningOfSpeech() {
                _state.value = _state.value.copy(statusMessage = "Hearing voice...")
            }

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1.0f)
                _state.value = _state.value.copy(rmsNormalized = normalized)
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                speechEndedAtMs = SystemClock.elapsedRealtime()
                _state.value = _state.value.copy(
                    statusMessage = "Processing command...",
                    rmsNormalized = 0.12f
                )
            }

            override fun onError(error: Int) {
                if (partialShortCircuited) return
                cancelTimeout()
                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) {
                    releaseRecognizerInternal()
                }
                val message = mapSpeechError(error)
                _state.value = _state.value.copy(
                    isListening = false,
                    isReadyForSpeech = false,
                    rmsNormalized = 0f,
                    lastError = message,
                    statusMessage = message
                )
            }

            override fun onResults(results: Bundle?) {
                if (partialShortCircuited) return
                cancelTimeout()
                val now = SystemClock.elapsedRealtime()
                val latencyMs = if (speechEndedAtMs > 0L) {
                    (now - speechEndedAtMs).coerceAtLeast(1L)
                } else {
                    (now - sessionStartedAtMs).coerceIn(1L, 5_000L)
                }
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.distinct()
                    ?.take(5)
                    .orEmpty()
                val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                val transcript = matches.firstOrNull().orEmpty()
                val confidence = scores?.firstOrNull()?.takeIf { it in 0f..1f } ?: if (transcript.isNotEmpty()) 0.85f else 0f

                if (matches.isEmpty()) {
                    _state.value = _state.value.copy(
                        isListening = false,
                        isReadyForSpeech = false,
                        rmsNormalized = 0f,
                        topCandidates = emptyList(),
                        lastError = "No speech detected. Try again closer to your earbuds mic.",
                        statusMessage = "Empty speech result"
                    )
                    return
                }

                _state.value = _state.value.copy(
                    isListening = false,
                    isReadyForSpeech = false,
                    rmsNormalized = 0f,
                    partialTranscript = transcript,
                    finalTranscript = transcript,
                    topCandidates = matches,
                    confidence = confidence,
                    lastRecognitionLatencyMs = latencyMs,
                    lastError = null,
                    statusMessage = "Recognized (${matches.size} candidates • ${latencyMs}ms)"
                )
                onFinalResult(matches, scores, language)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (partialShortCircuited) return
                val partials = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.distinct()
                    ?.take(5)
                    .orEmpty()
                val topPartial = partials.firstOrNull().orEmpty()
                if (topPartial.isEmpty()) return

                _state.value = _state.value.copy(partialTranscript = topPartial)

                // Ultra-low-latency streaming evaluation: short-circuit immediately if matched!
                val consumed = onPartialCandidates?.invoke(partials, language) == true
                if (consumed) {
                    partialShortCircuited = true
                    cancelTimeout()
                    val instantLatency = (SystemClock.elapsedRealtime() - sessionStartedAtMs)
                        .coerceIn(25L, 950L)
                    runCatching { speechRecognizer?.cancel() }
                    _state.value = _state.value.copy(
                        isListening = false,
                        isReadyForSpeech = false,
                        rmsNormalized = 0f,
                        finalTranscript = topPartial,
                        topCandidates = partials,
                        confidence = 0.92f,
                        lastRecognitionLatencyMs = instantLatency,
                        lastError = null,
                        statusMessage = "Instant partial match (${instantLatency}ms)"
                    )
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }
    }

    companion object {
        const val COMPLETE_SILENCE_MS = 650L
        const val POSSIBLY_COMPLETE_SILENCE_MS = 450L
        const val MIN_SPEECH_LENGTH_MS = 250L

        fun mapSpeechError(errorCode: Int): String = when (errorCode) {
            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error — check if another app is using the microphone."
            SpeechRecognizer.ERROR_CLIENT -> "Speech recognizer reset — please tap the mic again."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied."
            SpeechRecognizer.ERROR_NETWORK -> "Network error during online speech recognition."
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout — check your internet connection."
            SpeechRecognizer.ERROR_NO_MATCH -> "Could not match your command. Speak clearly or try again."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy — wait a moment and retry."
            SpeechRecognizer.ERROR_SERVER -> "Speech recognition service unavailable right now."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard before timeout."
            else -> "Speech recognition interrupted (code $errorCode)."
        }
    }
}
