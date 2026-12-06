package com.example.budsai.core.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.media.audiofx.AutomaticGainControl
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.example.budsai.core.audio.MicAudioSourceOption
import com.example.budsai.core.audio.SoftVoiceAudioProcessor
import com.example.budsai.core.bluetooth.BluetoothAudioManager
import com.example.budsai.core.command.FuzzyPhoneticMatcher
import com.example.budsai.data.preferences.VoiceLanguageMode
import com.example.budsai.data.preferences.WakeWordSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

enum class WakeEngineCapability {
    OFFLINE_ENGINE_READY,
    NETWORK_OPT_IN_READY,
    ON_DEVICE_PACK_MISSING,
    PERMISSION_MISSING
}

enum class WakeEnginePhase {
    OFF,
    ARMED_VAD_IDLE,
    SPEECH_ACTIVITY_VERIFYING,
    WAKE_DETECTED,
    PAUSED_FOR_COMMAND,
    PAUSED_BY_USER,
    UNAVAILABLE
}

enum class WakeRecognitionErrorAction {
    SILENT_RETRY,
    BACKOFF_RETRY,
    OFFLINE_WAIT,
    REVOKE_PERMISSION
}

data class WakeWordEngineState(
    val capability: WakeEngineCapability = WakeEngineCapability.PERMISSION_MISSING,
    val phase: WakeEnginePhase = WakeEnginePhase.OFF,
    val isMonitoring: Boolean = false,
    val isPausedByUser: Boolean = false,
    val activeVadSampleRateHz: Int = WakeWordMatcher.SAMPLE_RATE_ULTRA_LOW_POWER_HZ,
    val usingNetworkFallback: Boolean = false,
    val liveMicRms: Float = 0f,
    val ambientNoiseFloor: Float = 0.006f,
    val liveSnrDb: Float = 0f,
    val agcAttached: Boolean = false,
    val bluetoothSensitivityProfileActive: Boolean = false,
    val speechFramesDetected: Int = 0,
    val consecutiveErrorCount: Int = 0,
    val lastDetectedAtMs: Long = 0L,
    val lastHeardSnippet: String = "",
    val statusDetail: String = "Hey Gamma wake word is OFF.",
    val limitationMessage: String? = null
)

/**
 * Lightweight, zero-external-model Wake Word Engine ("Hey Gamma" / "Hi Gamma" / "He Gamma" / "हे गामा").
 *
 * Architecture:
 * 1. Ultra-low-power 8 kHz (256-sample = 32ms) or 16 kHz (512-sample = 32ms) local PCM energy + ZCR
 *    Voice Activity Detector (`AudioRecord`) keeps CPU/RAM minimal and preserves A2DP music during silence.
 * 2. Single-listener atomic guard guarantees VAD and native `SpeechRecognizer` never open the mic together.
 * 3. On real speech bursts, briefly activates preferred Bluetooth earbud routing (if configured) and
 *    verifies the phrase with beep-suppressed Android native `SpeechRecognizer` (on-device first on API 31+,
 *    optional user-enabled network fallback, exponential retry backoff on transient errors).
 * 4. Plays a light confirmation tone + optional haptic vibration on match and supports single-sentence
 *    wake + command capture as well as Pause / Resume / instant Stop.
 */
class HeyGammaWakeWordEngine(
    context: Context,
    private val bluetoothAudioManager: BluetoothAudioManager? = null,
    private val onPermissionRevoked: (() -> Unit)? = null,
    private val onWakeDetected: (trailingCommand: String) -> Unit
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var vadJob: Job? = null
    private var activeSettings: WakeWordSettings = WakeWordSettings()
    private var activeLanguage: VoiceLanguageMode = VoiceLanguageMode.HINGLISH
    private var forceUltraLowPower: Boolean = false

    private var localRecognizer: SpeechRecognizer? = null
    private val softVoiceProcessor = SoftVoiceAudioProcessor()
    private val micExclusiveLock = AtomicBoolean(false)
    @Volatile private var verifyingPhrase = false
    @Volatile private var pausedForCommand = false
    @Volatile private var pausedByUser = false
    @Volatile private var beepMutedByEngine = false
    private var lastTriggerAtMs = 0L
    private var consecutiveErrors = 0

    private val _state = MutableStateFlow(WakeWordEngineState())
    val state: StateFlow<WakeWordEngineState> = _state.asStateFlow()

    init {
        inspectCapability()
    }

    fun inspectCapability(allowNetworkFallback: Boolean = activeSettings.allowNetworkSpeechFallback): WakeEngineCapability {
        val hasMic = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMic) {
            _state.value = _state.value.copy(
                capability = WakeEngineCapability.PERMISSION_MISSING,
                usingNetworkFallback = false,
                limitationMessage = "Grant RECORD_AUDIO permission to enable Hey Gamma wake-word listening."
            )
            return WakeEngineCapability.PERMISSION_MISSING
        }

        val hasOnDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)
        } else {
            false
        }

        val hasStandardRecognizer = runCatching {
            SpeechRecognizer.isRecognitionAvailable(appContext)
        }.getOrDefault(false)

        val capability = when {
            hasOnDevice -> WakeEngineCapability.OFFLINE_ENGINE_READY
            allowNetworkFallback && hasStandardRecognizer -> WakeEngineCapability.NETWORK_OPT_IN_READY
            else -> WakeEngineCapability.ON_DEVICE_PACK_MISSING
        }

        val limitation = when (capability) {
            WakeEngineCapability.OFFLINE_ENGINE_READY -> null
            WakeEngineCapability.NETWORK_OPT_IN_READY ->
                "On-device offline speech pack not found; using your opt-in Android SpeechRecognizer fallback only when local PCM voice energy is detected."
            WakeEngineCapability.ON_DEVICE_PACK_MISSING ->
                "Android's On-Device Offline Speech Pack was not detected. Enable 'Allow Network Speech Fallback' below (opt-in) or use Default Assistant / Quick Settings Tile / Mic Orb."
            WakeEngineCapability.PERMISSION_MISSING ->
                "Grant RECORD_AUDIO permission to enable Hey Gamma wake-word listening."
        }

        _state.value = _state.value.copy(
            capability = capability,
            usingNetworkFallback = capability == WakeEngineCapability.NETWORK_OPT_IN_READY,
            limitationMessage = limitation
        )
        return capability
    }

    fun updateSettings(
        settings: WakeWordSettings,
        languageMode: VoiceLanguageMode = activeLanguage,
        devicePowerThrottled: Boolean = forceUltraLowPower
    ) {
        val sampleRateChanged = settings.vadSampleRateHz != activeSettings.vadSampleRateHz ||
            settings.micAudioSource != activeSettings.micAudioSource ||
            devicePowerThrottled != forceUltraLowPower
        activeSettings = settings
        activeLanguage = languageMode
        forceUltraLowPower = devicePowerThrottled

        val profile = WakeWordMatcher.selectVadProfile(
            preferredSampleRateHz = settings.vadSampleRateHz,
            sensitivity = settings.sensitivity,
            forceUltraLowPower = settings.batterySavingMode || forceUltraLowPower
        )
        _state.value = _state.value.copy(activeVadSampleRateHz = profile.sampleRateHz)

        if (!settings.enabled && _state.value.isMonitoring) {
            stopMonitoring()
            return
        }
        if (sampleRateChanged && _state.value.isMonitoring && !pausedForCommand && !pausedByUser) {
            launchVadLoop()
        }
    }

    fun startMonitoring(
        settings: WakeWordSettings,
        languageMode: VoiceLanguageMode = activeLanguage,
        devicePowerThrottled: Boolean = forceUltraLowPower
    ): Boolean {
        activeSettings = settings
        activeLanguage = languageMode
        forceUltraLowPower = devicePowerThrottled
        pausedForCommand = false
        pausedByUser = false
        consecutiveErrors = 0

        val capability = inspectCapability(settings.allowNetworkSpeechFallback)

        if (capability == WakeEngineCapability.PERMISSION_MISSING) {
            _state.value = _state.value.copy(
                phase = WakeEnginePhase.OFF,
                isMonitoring = false,
                isPausedByUser = false,
                statusDetail = "Microphone permission required for Hey Gamma."
            )
            return false
        }

        if (capability == WakeEngineCapability.ON_DEVICE_PACK_MISSING) {
            _state.value = _state.value.copy(
                phase = WakeEnginePhase.UNAVAILABLE,
                isMonitoring = false,
                isPausedByUser = false,
                statusDetail = "Offline speech pack missing — enable opt-in network fallback or download offline speech."
            )
            return false
        }

        val profile = WakeWordMatcher.selectVadProfile(
            preferredSampleRateHz = settings.vadSampleRateHz,
            sensitivity = settings.sensitivity,
            forceUltraLowPower = settings.batterySavingMode || forceUltraLowPower
        )

        if (vadJob?.isActive == true) {
            _state.value = _state.value.copy(
                phase = WakeEnginePhase.ARMED_VAD_IDLE,
                isMonitoring = true,
                isPausedByUser = false,
                activeVadSampleRateHz = profile.sampleRateHz
            )
            return true
        }

        _state.value = _state.value.copy(
            phase = WakeEnginePhase.ARMED_VAD_IDLE,
            isMonitoring = true,
            isPausedByUser = false,
            activeVadSampleRateHz = profile.sampleRateHz,
            statusDetail = "Armed (${profile.sampleRateHz / 1000} kHz PCM VAD) for \"${settings.wakePhrase}\"..."
        )
        launchVadLoop()
        return true
    }

    fun pauseByUser() {
        pausedByUser = true
        verifyingPhrase = false
        stopVadLoopOnly()
        releaseLocalRecognizer()
        restoreBeepMuteIfNeeded()
        bluetoothAudioManager?.releaseBluetoothMicRouting()
        _state.value = _state.value.copy(
            phase = WakeEnginePhase.PAUSED_BY_USER,
            isMonitoring = false,
            isPausedByUser = true,
            liveMicRms = 0f,
            statusDetail = "Hey Gamma paused — microphone released. Tap Resume anytime."
        )
    }

    fun resumeByUser(): Boolean {
        if (!activeSettings.enabled) return false
        pausedByUser = false
        return startMonitoring(activeSettings, activeLanguage, forceUltraLowPower)
    }

    fun pauseForActiveCommand() {
        pausedForCommand = true
        verifyingPhrase = false
        stopVadLoopOnly()
        releaseLocalRecognizer()
        restoreBeepMuteIfNeeded()
        _state.value = _state.value.copy(
            phase = WakeEnginePhase.PAUSED_FOR_COMMAND,
            liveMicRms = 0f,
            statusDetail = "Wake-word paused while capturing your command..."
        )
    }

    fun resumeAfterCommand() {
        if (!activeSettings.enabled || pausedByUser) {
            if (!activeSettings.enabled) stopMonitoring()
            return
        }
        pausedForCommand = false
        startMonitoring(activeSettings, activeLanguage, forceUltraLowPower)
    }

    fun stopMonitoring() {
        pausedForCommand = false
        pausedByUser = false
        verifyingPhrase = false
        stopVadLoopOnly()
        releaseLocalRecognizer()
        restoreBeepMuteIfNeeded()
        bluetoothAudioManager?.releaseBluetoothMicRouting()
        micExclusiveLock.set(false)
        _state.value = _state.value.copy(
            phase = WakeEnginePhase.OFF,
            isMonitoring = false,
            isPausedByUser = false,
            liveMicRms = 0f,
            consecutiveErrorCount = 0,
            statusDetail = "Hey Gamma wake word stopped. Microphone released."
        )
    }

    fun playActivationFeedback() {
        if (activeSettings.soundChimeEnabled) {
            runCatching {
                val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 68)
                tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 130)
                mainHandler.postDelayed({ runCatching { tone.release() } }, 230L)
            }
        }
        if (activeSettings.vibrationEnabled) {
            vibrateBriefly()
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateBriefly() {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mgr = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                mgr?.defaultVibrator
            } else {
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(75L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    vibrator.vibrate(75L)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun launchVadLoop() {
        stopVadLoopOnly()
        vadJob = scope.launch {
            while (isActive && activeSettings.enabled && !pausedForCommand && !pausedByUser) {
                if (!hasRecordAudioPermission()) {
                    handlePermissionRevoked("Microphone permission was revoked — Hey Gamma stopped safely.")
                    break
                }
                if (verifyingPhrase) {
                    delay(120L)
                    continue
                }

                // Single-listener microphone exclusivity check
                if (!micExclusiveLock.compareAndSet(false, true)) {
                    delay(160L)
                    continue
                }

                val profile = WakeWordMatcher.selectVadProfile(
                    preferredSampleRateHz = activeSettings.vadSampleRateHz,
                    sensitivity = activeSettings.sensitivity,
                    forceUltraLowPower = activeSettings.batterySavingMode || forceUltraLowPower
                )
                val sampleRate = profile.sampleRateHz
                val frameSize = profile.frameSamples
                val minBuffer = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(frameSize * 4)

                _state.value = _state.value.copy(activeVadSampleRateHz = sampleRate)

                val buffer = ShortArray(frameSize)
                var consecutiveVoiceFrames = 0
                var shouldVerify = false
                softVoiceProcessor.reset(sampleRate)

                val preferredSource = resolveAudioSourceInt(activeSettings.micAudioSource)
                val recorder = createAudioRecordWithFallback(preferredSource, sampleRate, minBuffer)

                if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                    runCatching { recorder?.release() }
                    micExclusiveLock.set(false)
                    consecutiveErrors++
                    val retryDelay = computeBackoffDelayMs(consecutiveErrors)
                    _state.value = _state.value.copy(
                        phase = WakeEnginePhase.UNAVAILABLE,
                        liveMicRms = 0f,
                        agcAttached = false,
                        consecutiveErrorCount = consecutiveErrors,
                        statusDetail = "Microphone busy — retrying in ${retryDelay / 1000}s..."
                    )
                    delay(retryDelay)
                    continue
                }

                // Attach hardware AutomaticGainControl whenever available to lift soft whispers cleanly
                val agc: AutomaticGainControl? = if (runCatching { AutomaticGainControl.isAvailable() }.getOrDefault(false)) {
                    runCatching {
                        AutomaticGainControl.create(recorder.audioSessionId)?.apply {
                            enabled = activeSettings.softVoiceBoostEnabled
                        }
                    }.getOrNull()
                } else {
                    null
                }

                try {
                    consecutiveErrors = 0
                    recorder.startRecording()
                    val btMicActive = bluetoothAudioManager?.state?.value?.let { it.isConnected && it.earbudsMicExposed } == true
                    _state.value = _state.value.copy(
                        phase = WakeEnginePhase.ARMED_VAD_IDLE,
                        isMonitoring = true,
                        agcAttached = agc?.enabled == true,
                        bluetoothSensitivityProfileActive = btMicActive,
                        consecutiveErrorCount = 0,
                        statusDetail = "Armed (${sampleRate / 1000} kHz Adaptive VAD • ${activeSettings.softVoicePreset.label}) for \"${activeSettings.wakePhrase}\"..."
                    )
                    while (isActive && activeSettings.enabled && !pausedForCommand && !pausedByUser && !verifyingPhrase) {
                        val read = recorder.read(buffer, 0, buffer.size)
                        if (read > 0) {
                            val btActiveNow = bluetoothAudioManager?.state?.value?.let {
                                it.isScoActive || (it.isConnected && it.earbudsMicExposed)
                            } == true
                            val analysis = softVoiceProcessor.processFrame(
                                samples = buffer,
                                readCount = read,
                                softVoiceBoostEnabled = activeSettings.softVoiceBoostEnabled,
                                configuredGain = activeSettings.softVoiceGain,
                                preset = activeSettings.softVoicePreset,
                                sensitivity = activeSettings.sensitivity,
                                isBluetoothMicActive = btActiveNow
                            )
                            _state.value = _state.value.copy(
                                liveMicRms = analysis.normalizedRms,
                                ambientNoiseFloor = analysis.noiseFloorRms,
                                liveSnrDb = analysis.snrDb,
                                bluetoothSensitivityProfileActive = btActiveNow
                            )

                            if (analysis.isSpeechActive) {
                                consecutiveVoiceFrames++
                            } else {
                                consecutiveVoiceFrames = (consecutiveVoiceFrames - 1).coerceAtLeast(0)
                            }

                            val requiredFrames = when {
                                activeSettings.softVoicePreset == com.example.budsai.core.audio.SoftVoicePreset.WHISPER &&
                                    activeSettings.softVoiceBoostEnabled -> 2
                                activeSettings.batterySavingMode || forceUltraLowPower -> 3
                                else -> 2
                            }
                            val now = System.currentTimeMillis()
                            val cooldownMs = if (activeSettings.batterySavingMode || forceUltraLowPower) 1600L else 1000L

                            if (consecutiveVoiceFrames >= requiredFrames &&
                                !WakeWordMatcher.isDuplicateWakeTrigger(now, lastTriggerAtMs, cooldownMs)
                            ) {
                                _state.value = _state.value.copy(
                                    speechFramesDetected = _state.value.speechFramesDetected + 1
                                )
                                shouldVerify = true
                                verifyingPhrase = true
                                break
                            }
                        } else if (read < 0) {
                            break
                        }
                        if (activeSettings.batterySavingMode || forceUltraLowPower) {
                            delay(16L)
                        }
                    }
                } finally {
                    runCatching { agc?.release() }
                    runCatching { recorder.stop() }
                    runCatching { recorder.release() }
                    micExclusiveLock.set(false)
                }

                if (shouldVerify && isActive && activeSettings.enabled && !pausedForCommand && !pausedByUser) {
                    triggerSingleSpeechVerification()
                    val waitStart = System.currentTimeMillis()
                    while (verifyingPhrase && isActive && (System.currentTimeMillis() - waitStart) < 4600L) {
                        delay(100L)
                    }
                    if (verifyingPhrase) {
                        verifyingPhrase = false
                        releaseLocalRecognizer()
                        restoreBeepMuteIfNeeded()
                        bluetoothAudioManager?.releaseBluetoothMicRouting()
                    }
                }
            }
        }
    }

    private fun triggerSingleSpeechVerification() {
        mainHandler.post {
            if (!hasRecordAudioPermission()) {
                verifyingPhrase = false
                handlePermissionRevoked("Microphone permission was revoked — Hey Gamma stopped safely.")
                return@post
            }

            val hasOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)
            val allowNet = activeSettings.allowNetworkSpeechFallback &&
                runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)

            if (!hasOnDevice && !allowNet) {
                verifyingPhrase = false
                return@post
            }

            if (!hasOnDevice && allowNet && !hasActiveInternet()) {
                verifyingPhrase = false
                _state.value = _state.value.copy(
                    phase = WakeEnginePhase.ARMED_VAD_IDLE,
                    liveMicRms = 0f,
                    statusDetail = "Offline — waiting for internet (opt-in network speech fallback) or offline pack."
                )
                return@post
            }

            releaseLocalRecognizer()
            bluetoothAudioManager?.activatePreferredMicRouting(activeSettings.micSourcePreference)
            suppressRecognitionBeep()

            _state.value = _state.value.copy(
                phase = WakeEnginePhase.SPEECH_ACTIVITY_VERIFYING,
                statusDetail = "Voice detected — verifying \"${activeSettings.wakePhrase}\"..."
            )

            val recognizer = runCatching {
                if (hasOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(appContext)
                }
            }.getOrNull()

            if (recognizer == null) {
                restoreBeepMuteIfNeeded()
                bluetoothAudioManager?.releaseBluetoothMicRouting()
                verifyingPhrase = false
                return@post
            }

            localRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) {
                    val norm = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                    _state.value = _state.value.copy(liveMicRms = norm)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit

                override fun onError(error: Int) {
                    releaseLocalRecognizer()
                    restoreBeepMuteIfNeeded()
                    bluetoothAudioManager?.releaseBluetoothMicRouting()
                    verifyingPhrase = false

                    val action = classifyRecognitionError(
                        errorCode = error,
                        hasOnDevice = hasOnDevice,
                        hasInternet = hasActiveInternet()
                    )
                    when (action) {
                        WakeRecognitionErrorAction.REVOKE_PERMISSION -> {
                            handlePermissionRevoked("Microphone permission was revoked by Android — Hey Gamma stopped.")
                        }
                        WakeRecognitionErrorAction.OFFLINE_WAIT -> {
                            consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(5)
                            if (!pausedForCommand && !pausedByUser && activeSettings.enabled) {
                                _state.value = _state.value.copy(
                                    phase = WakeEnginePhase.ARMED_VAD_IDLE,
                                    liveMicRms = 0f,
                                    consecutiveErrorCount = consecutiveErrors,
                                    statusDetail = "Internet disconnected — wake standby ready when connection returns."
                                )
                            }
                        }
                        WakeRecognitionErrorAction.BACKOFF_RETRY -> {
                            consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(5)
                            if (!pausedForCommand && !pausedByUser && activeSettings.enabled) {
                                _state.value = _state.value.copy(
                                    phase = WakeEnginePhase.ARMED_VAD_IDLE,
                                    liveMicRms = 0f,
                                    consecutiveErrorCount = consecutiveErrors,
                                    statusDetail = "Speech service busy — retrying automatically (${_state.value.activeVadSampleRateHz / 1000} kHz VAD)."
                                )
                            }
                        }
                        WakeRecognitionErrorAction.SILENT_RETRY -> {
                            consecutiveErrors = 0
                            if (!pausedForCommand && !pausedByUser && activeSettings.enabled) {
                                _state.value = _state.value.copy(
                                    phase = WakeEnginePhase.ARMED_VAD_IDLE,
                                    liveMicRms = 0f,
                                    consecutiveErrorCount = 0,
                                    statusDetail = "Armed (${_state.value.activeVadSampleRateHz / 1000} kHz PCM VAD) for \"${activeSettings.wakePhrase}\"..."
                                )
                            }
                        }
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val candidates = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        ?.distinct()
                        ?.take(5)
                        .orEmpty()
                    if (candidates.isNotEmpty()) {
                        evaluateCandidates(candidates, isFinal = false)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val candidates = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        ?.distinct()
                        ?.take(5)
                        .orEmpty()
                    evaluateCandidates(candidates, isFinal = true)
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLanguage.localeTag)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, hasOnDevice || !activeSettings.allowNetworkSpeechFallback)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                    VoiceRecognitionEngine.COMPLETE_SILENCE_MS
                )
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                    VoiceRecognitionEngine.POSSIBLY_COMPLETE_SILENCE_MS
                )
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                    VoiceRecognitionEngine.MIN_SPEECH_LENGTH_MS
                )
            }

            runCatching {
                recognizer.startListening(intent)
            }.onFailure {
                releaseLocalRecognizer()
                restoreBeepMuteIfNeeded()
                bluetoothAudioManager?.releaseBluetoothMicRouting()
                verifyingPhrase = false
            }
        }
    }

    private fun evaluateCandidates(candidates: List<String>, isFinal: Boolean) {
        val now = System.currentTimeMillis()
        if (WakeWordMatcher.isDuplicateWakeTrigger(now, lastTriggerAtMs, cooldownMs = 1_800L)) {
            if (isFinal) {
                releaseLocalRecognizer()
                restoreBeepMuteIfNeeded()
                bluetoothAudioManager?.releaseBluetoothMicRouting()
                verifyingPhrase = false
            }
            return
        }

        var matchedCandidate: String? = null
        var matchedResult: WakeMatchResult? = null
        for (rawCandidate in candidates) {
            val direct = WakeWordMatcher.evaluate(
                transcript = rawCandidate,
                wakePhrase = activeSettings.wakePhrase,
                sensitivity = activeSettings.sensitivity,
                allowBareGamma = activeSettings.allowBareGamma
            )
            if (direct.matched) {
                matchedCandidate = rawCandidate
                matchedResult = direct
                break
            }
            val rewritten = FuzzyPhoneticMatcher.applyPhoneticAndFuzzyRewrite(rawCandidate.lowercase())
            if (rewritten != rawCandidate.lowercase()) {
                val fuzzy = WakeWordMatcher.evaluate(
                    transcript = rewritten,
                    wakePhrase = activeSettings.wakePhrase,
                    sensitivity = activeSettings.sensitivity,
                    allowBareGamma = activeSettings.allowBareGamma
                )
                if (fuzzy.matched) {
                    matchedCandidate = rawCandidate
                    matchedResult = fuzzy
                    break
                }
            }
        }

        if (matchedResult != null && matchedCandidate != null) {
            lastTriggerAtMs = now
            pausedForCommand = true
            verifyingPhrase = false
            stopVadLoopOnly()
            releaseLocalRecognizer()
            restoreBeepMuteIfNeeded()
            _state.value = _state.value.copy(
                phase = WakeEnginePhase.WAKE_DETECTED,
                lastDetectedAtMs = lastTriggerAtMs,
                lastHeardSnippet = matchedCandidate,
                statusDetail = "\"${activeSettings.wakePhrase}\" detected!"
            )
            playActivationFeedback()
            onWakeDetected(matchedResult.trailingCommand)
            return
        }

        if (isFinal) {
            releaseLocalRecognizer()
            restoreBeepMuteIfNeeded()
            bluetoothAudioManager?.releaseBluetoothMicRouting()
            verifyingPhrase = false
            if (!pausedForCommand && !pausedByUser && activeSettings.enabled) {
                _state.value = _state.value.copy(
                    phase = WakeEnginePhase.ARMED_VAD_IDLE,
                    lastHeardSnippet = candidates.firstOrNull().orEmpty(),
                    liveMicRms = 0f,
                    statusDetail = "Armed (${_state.value.activeVadSampleRateHz / 1000} kHz PCM VAD) for \"${activeSettings.wakePhrase}\"..."
                )
            }
        }
    }

    /**
     * Suppresses Android's default speech-recognizer start/stop beep safely during verification
     * and always restores streams immediately on release.
     */
    private fun suppressRecognitionBeep() {
        if (beepMutedByEngine) return
        runCatching {
            audioManager.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0)
            audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0)
            beepMutedByEngine = true
        }
    }

    private fun restoreBeepMuteIfNeeded() {
        if (!beepMutedByEngine) return
        beepMutedByEngine = false
        runCatching {
            audioManager.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0)
            audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0)
        }
    }

    private fun stopVadLoopOnly() {
        vadJob?.cancel()
        vadJob = null
    }

    private fun releaseLocalRecognizer() {
        mainHandler.post {
            runCatching {
                localRecognizer?.cancel()
                localRecognizer?.destroy()
            }
            localRecognizer = null
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasActiveInternet(): Boolean = runCatching {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    private fun handlePermissionRevoked(reason: String) {
        pausedForCommand = false
        pausedByUser = false
        verifyingPhrase = false
        stopVadLoopOnly()
        releaseLocalRecognizer()
        restoreBeepMuteIfNeeded()
        bluetoothAudioManager?.releaseBluetoothMicRouting()
        micExclusiveLock.set(false)
        _state.value = _state.value.copy(
            capability = WakeEngineCapability.PERMISSION_MISSING,
            phase = WakeEnginePhase.OFF,
            isMonitoring = false,
            isPausedByUser = false,
            liveMicRms = 0f,
            statusDetail = reason,
            limitationMessage = "Grant RECORD_AUDIO permission to resume Hey Gamma wake-word listening."
        )
        mainHandler.post { onPermissionRevoked?.invoke() }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecordWithFallback(
        preferredSource: Int,
        sampleRate: Int,
        minBuffer: Int
    ): AudioRecord? {
        val candidateSources = listOf(
            preferredSource,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        ).distinct()
        for (src in candidateSources) {
            val rec = runCatching {
                AudioRecord(
                    src,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuffer
                )
            }.getOrNull()
            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                return rec
            }
            runCatching { rec?.release() }
        }
        return null
    }

    private fun resolveAudioSourceInt(option: MicAudioSourceOption): Int = when (option) {
        MicAudioSourceOption.VOICE_RECOGNITION -> MediaRecorder.AudioSource.VOICE_RECOGNITION
        MicAudioSourceOption.UNPROCESSED -> MediaRecorder.AudioSource.UNPROCESSED
        MicAudioSourceOption.MIC -> MediaRecorder.AudioSource.MIC
    }

    fun destroy() {
        stopMonitoring()
    }

    companion object {
        fun computeBackoffDelayMs(consecutiveErrors: Int): Long {
            val clamped = consecutiveErrors.coerceIn(1, 5)
            return (1_000L shl (clamped - 1)).coerceAtMost(12_000L)
        }

        /**
         * Pure classifier for Android SpeechRecognizer error codes so runtime permission revocation,
         * internet disconnection, recognizer-busy collisions, and benign silence are handled cleanly.
         */
        fun classifyRecognitionError(
            errorCode: Int,
            hasOnDevice: Boolean,
            hasInternet: Boolean
        ): WakeRecognitionErrorAction = when (errorCode) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                WakeRecognitionErrorAction.REVOKE_PERMISSION

            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                if (!hasOnDevice && !hasInternet) {
                    WakeRecognitionErrorAction.OFFLINE_WAIT
                } else {
                    WakeRecognitionErrorAction.BACKOFF_RETRY
                }

            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
                WakeRecognitionErrorAction.BACKOFF_RETRY

            else -> WakeRecognitionErrorAction.SILENT_RETRY
        }
    }
}
