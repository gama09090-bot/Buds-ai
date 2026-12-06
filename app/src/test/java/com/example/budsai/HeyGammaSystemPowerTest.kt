package com.example.budsai

import android.speech.SpeechRecognizer
import com.example.budsai.core.bluetooth.BluetoothAudioManager
import com.example.budsai.core.command.CommandCategory
import com.example.budsai.core.command.NaturalLanguageCommandEngine
import com.example.budsai.core.system.DevicePowerMonitor
import com.example.budsai.core.system.ShizukuSystemBridge
import com.example.budsai.core.voice.HeyGammaWakeWordEngine
import com.example.budsai.core.voice.WakeRecognitionErrorAction
import com.example.budsai.core.voice.WakeWordMatcher
import com.example.budsai.data.preferences.MicrophoneSourcePreference
import com.example.budsai.data.preferences.WakeWordSettings
import com.example.budsai.services.BootRecoveryAction
import com.example.budsai.services.BootRecoveryPolicy
import com.example.budsai.services.BudsAiVoiceService
import com.example.budsai.services.MicrophoneRecordingState
import com.example.budsai.services.MicrophoneServiceSnapshot
import com.example.budsai.services.MicrophoneStateMachine
import com.example.budsai.services.MicrophoneTransitionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class HeyGammaSystemPowerTest {

    private val commandEngine = NaturalLanguageCommandEngine()

    @Test
    fun wakeWordVariants_andBareGammaOffByDefault_pass10Iterations() {
        repeat(10) {
            // Default accepted variants
            assertTrue(WakeWordMatcher.evaluate("Hey Gamma").matched)
            assertTrue(WakeWordMatcher.evaluate("Hi Gamma").matched)
            assertTrue(WakeWordMatcher.evaluate("He Gamma").matched)
            assertTrue(WakeWordMatcher.evaluate("हे गामा").matched)

            // Single-sentence wake + command extraction
            val inline = WakeWordMatcher.evaluate("Hi Gamma battery kitni hai")
            assertTrue(inline.matched)
            assertEquals("battery kitni hai", inline.trailingCommand)

            // Bare "Gamma" MUST be rejected by default
            assertFalse(WakeWordMatcher.evaluate("Gamma", allowBareGamma = false).matched)
            // Bare "Gamma" accepted ONLY when explicitly enabled
            assertTrue(WakeWordMatcher.evaluate("Gamma", allowBareGamma = true).matched)
            assertTrue(WakeWordMatcher.evaluate("गामा", allowBareGamma = true).matched)

            // False-trigger rejection
            assertFalse(WakeWordMatcher.evaluate("Hey Mama").matched)
            assertFalse(WakeWordMatcher.evaluate("Hey Camera").matched)
            assertFalse(WakeWordMatcher.evaluate("Hey Drama").matched)
            assertFalse(WakeWordMatcher.evaluate("Gamma Ray").matched)
        }
    }

    @Test
    fun duplicateWakeCooldownGuard_blocksRapidDuplicateTriggers_10Iterations() {
        repeat(10) { cycle ->
            val base = 100_000L + (cycle * 10_000L)
            assertTrue(WakeWordMatcher.isDuplicateWakeTrigger(base + 300L, base, cooldownMs = 1_800L))
            assertTrue(WakeWordMatcher.isDuplicateWakeTrigger(base + 1_799L, base, cooldownMs = 1_800L))
            assertFalse(WakeWordMatcher.isDuplicateWakeTrigger(base + 1_800L, base, cooldownMs = 1_800L))
            assertFalse(WakeWordMatcher.isDuplicateWakeTrigger(base, lastTriggerAtMs = 0L))
        }
    }

    @Test
    fun lightweight8kHzAnd16kHzPcmVad_detectsSpeechAndIgnoresSilence_10Iterations() {
        repeat(10) {
            // Profile selection & Battery Saver auto-downshift to 8 kHz
            val standard = WakeWordMatcher.selectVadProfile(16_000, 0.65f, forceUltraLowPower = false)
            assertEquals(16_000, standard.sampleRateHz)
            assertEquals(512, standard.frameSamples)

            val throttled = WakeWordMatcher.selectVadProfile(16_000, 0.65f, forceUltraLowPower = true)
            assertEquals(8_000, throttled.sampleRateHz)
            assertEquals(256, throttled.frameSamples)

            // Synthetic 8 kHz 500Hz voice-band sine wave (256 samples = 32ms)
            val speech8k = ShortArray(256) { i ->
                (sin(2.0 * PI * 500.0 * i / 8000.0) * 10_000.0).toInt().toShort()
            }
            val rmsSpeech = WakeWordMatcher.computeNormalizedRms(speech8k, speech8k.size)
            val zcrSpeech = WakeWordMatcher.computeZeroCrossingRate(speech8k, speech8k.size)
            assertTrue(WakeWordMatcher.isVoiceActivity(rmsSpeech, zcrSpeech, 0.65f, 8_000))

            // Silence frame must NOT trigger VAD
            val silence8k = ShortArray(256) { 0 }
            val rmsSilence = WakeWordMatcher.computeNormalizedRms(silence8k, silence8k.size)
            val zcrSilence = WakeWordMatcher.computeZeroCrossingRate(silence8k, silence8k.size)
            assertFalse(WakeWordMatcher.isVoiceActivity(rmsSilence, zcrSilence, 0.65f, 8_000))
        }
    }

    @Test
    fun microphoneStateMachine_pauseResumeStopAndErrorRecovery_10Iterations() {
        repeat(10) {
            var snap = MicrophoneServiceSnapshot()

            // Start wake mode
            val d1 = MicrophoneStateMachine.reduce(snap, MicrophoneTransitionEvent.StartWakeWord("Hey Gamma"))
            assertTrue(d1.accepted)
            assertEquals(MicrophoneRecordingState.WAKE_WORD_LISTENING, d1.snapshot.state)
            snap = d1.snapshot

            // Pause listening
            val d2 = MicrophoneStateMachine.reduce(snap, MicrophoneTransitionEvent.PauseListening)
            assertTrue(d2.accepted)
            assertTrue(d2.shouldReleaseWakeMic)
            assertEquals(MicrophoneRecordingState.PAUSED, d2.snapshot.state)
            snap = d2.snapshot

            // Resume listening
            val d3 = MicrophoneStateMachine.reduce(snap, MicrophoneTransitionEvent.ResumeWakeWord("Hey Gamma"))
            assertTrue(d3.accepted)
            assertEquals(MicrophoneRecordingState.WAKE_WORD_LISTENING, d3.snapshot.state)
            snap = d3.snapshot

            // Wake detected -> command handoff -> timeout returns to wake mode
            val d4 = MicrophoneStateMachine.reduce(snap, MicrophoneTransitionEvent.WakeWordDetected("Hey Gamma", false))
            assertEquals(MicrophoneRecordingState.TRANSITIONING_TO_COMMAND, d4.snapshot.state)
            val d5 = MicrophoneStateMachine.reduce(d4.snapshot, MicrophoneTransitionEvent.CommandCaptureTimedOut)
            assertEquals(MicrophoneRecordingState.WAKE_WORD_LISTENING, d5.snapshot.state)

            // Instant stop releases everything
            val d6 = MicrophoneStateMachine.reduce(d5.snapshot, MicrophoneTransitionEvent.StopAll)
            assertTrue(d6.shouldStopService)
            assertTrue(d6.shouldReleaseWakeMic)
            assertEquals(MicrophoneRecordingState.IDLE, d6.snapshot.state)
        }
    }

    @Test
    fun bluetoothMicRouting_respectsManualPreferenceAndFallback_10Iterations() {
        repeat(10) {
            assertTrue(
                BluetoothAudioManager.shouldRouteToBluetoothMic(
                    MicrophoneSourcePreference.AUTO_EARBUDS,
                    earbudsConnected = true,
                    earbudsMicExposed = true
                )
            )
            // Disconnected earbuds fall back cleanly to Phone Mic
            assertFalse(
                BluetoothAudioManager.shouldRouteToBluetoothMic(
                    MicrophoneSourcePreference.AUTO_EARBUDS,
                    earbudsConnected = false,
                    earbudsMicExposed = false
                )
            )
            // Manual Phone Mic overrides connected earbuds
            assertFalse(
                BluetoothAudioManager.shouldRouteToBluetoothMic(
                    MicrophoneSourcePreference.PHONE_ONLY,
                    earbudsConnected = true,
                    earbudsMicExposed = true
                )
            )
            // Manual Earbuds Mic attempts routing when earbuds connected
            assertTrue(
                BluetoothAudioManager.shouldRouteToBluetoothMic(
                    MicrophoneSourcePreference.EARBUDS_ONLY,
                    earbudsConnected = true,
                    earbudsMicExposed = false
                )
            )
        }
    }

    @Test
    fun bootRecoveryPolicy_handlesAndroid12To16Safely_10Iterations() {
        repeat(10) {
            // Disabled toggle => do nothing
            assertEquals(
                BootRecoveryAction.DO_NOTHING,
                BootRecoveryPolicy.decide(35, autoStartOnBootEnabled = false, wakeWordEnabled = true, recordAudioGranted = true, isDefaultAssistantActive = true, isShizukuAuthorized = false)
            )
            // Android 13 (API 33) => direct wake start allowed
            assertEquals(
                BootRecoveryAction.START_WAKE_SERVICE_DIRECTLY,
                BootRecoveryPolicy.decide(33, autoStartOnBootEnabled = true, wakeWordEnabled = true, recordAudioGranted = true, isDefaultAssistantActive = false, isShizukuAuthorized = false)
            )
            // Android 14-16 (API 34-36) WITHOUT Default Assistant => safe 1-tap notification fallback
            assertEquals(
                BootRecoveryAction.POST_ONE_TAP_RESUME_NOTIFICATION,
                BootRecoveryPolicy.decide(35, autoStartOnBootEnabled = true, wakeWordEnabled = true, recordAudioGranted = true, isDefaultAssistantActive = false, isShizukuAuthorized = false)
            )
            // Android 14-16 (API 34-36) WITH Default Assistant => direct wake start eligible
            assertEquals(
                BootRecoveryAction.START_WAKE_SERVICE_DIRECTLY,
                BootRecoveryPolicy.decide(36, autoStartOnBootEnabled = true, wakeWordEnabled = true, recordAudioGranted = true, isDefaultAssistantActive = true, isShizukuAuthorized = false)
            )
        }
    }

    @Test
    fun shizukuSafetyDenylist_blocksSystemPackagesAndAllowsUserApps_10Iterations() {
        val selfPkg = "com.aistudio.budsai.kzxqpm"
        repeat(10) {
            assertFalse(ShizukuSystemBridge.isSafePackageToStop(selfPkg, selfPkg))
            assertFalse(ShizukuSystemBridge.isSafePackageToStop("com.android.systemui", selfPkg))
            assertFalse(ShizukuSystemBridge.isSafePackageToStop("com.android.phone", selfPkg))
            assertFalse(ShizukuSystemBridge.isSafePackageToStop("moe.shizuku.privileged.api", selfPkg))
            assertFalse(ShizukuSystemBridge.isSafePackageToStop("com.google.android.gms", selfPkg))

            assertTrue(ShizukuSystemBridge.isSafePackageToStop("com.instagram.android", selfPkg))
            assertTrue(ShizukuSystemBridge.isSafePackageToStop("com.google.android.youtube", selfPkg))
            assertTrue(ShizukuSystemBridge.isSafePackageToStop("com.whatsapp", selfPkg))
        }
    }

    @Test
    fun devicePowerHealthAndPrivacyDefaults_verified_10Iterations() {
        repeat(10) {
            val defaults = WakeWordSettings()
            assertFalse(defaults.saveVoiceHistory)
            assertFalse(defaults.allowBareGamma)
            assertFalse(defaults.allowNetworkSpeechFallback)
            assertEquals(8_000, defaults.vadSampleRateHz)

            val lowBat = DevicePowerMonitor.evaluateHealth(12, isCharging = false, isPowerSaveMode = false, isIgnoringBatteryOptimizations = true, thermalStatus = 0)
            assertTrue(lowBat.isLowBattery)
            assertTrue(lowBat.shouldAutoThrottleVad)

            val chargingLow = DevicePowerMonitor.evaluateHealth(12, isCharging = true, isPowerSaveMode = false, isIgnoringBatteryOptimizations = true, thermalStatus = 0)
            assertFalse(chargingLow.isLowBattery)
            assertFalse(chargingLow.shouldAutoThrottleVad)

            val hot = DevicePowerMonitor.evaluateHealth(80, isCharging = false, isPowerSaveMode = false, isIgnoringBatteryOptimizations = true, thermalStatus = 3)
            assertTrue(hot.isThermalThrottled)
            assertTrue(hot.shouldAutoThrottleVad)

            assertEquals(1_000L, HeyGammaWakeWordEngine.computeBackoffDelayMs(1))
            assertEquals(2_000L, HeyGammaWakeWordEngine.computeBackoffDelayMs(2))
            assertEquals(12_000L, HeyGammaWakeWordEngine.computeBackoffDelayMs(5))
        }
    }

    @Test
    fun extendedVoiceCommands_dateBatteryCallCloseApp_10Iterations() {
        repeat(10) {
            assertEquals(CommandCategory.TELL_DATE, commandEngine.parse("Hey Gamma aaj kya tarikh hai").category)
            assertEquals(CommandCategory.TELL_DATE, commandEngine.parse("What is the date").category)

            assertEquals(CommandCategory.BATTERY_STATUS, commandEngine.parse("Hi Gamma battery kitni hai").category)
            assertEquals(CommandCategory.BATTERY_STATUS, commandEngine.parse("Check battery status").category)

            val callCmd = commandEngine.parse("Hey Gamma call 9876543210")
            assertEquals(CommandCategory.DIAL_CALL, callCmd.category)
            assertEquals("9876543210", callCmd.target)

            val closeCmd = commandEngine.parse("Hey Gamma close Instagram")
            assertEquals(CommandCategory.APP_CLOSE, closeCmd.category)
            assertEquals("Instagram", closeCmd.target)

            val ytCmd = commandEngine.parse("हे गामा YouTube pe lo-fi music chalao")
            assertEquals(CommandCategory.YOUTUBE_SEARCH, ytCmd.category)
            assertEquals("lo-fi music", ytCmd.target)
        }
    }

    @Test
    fun screenOffWakeLockPolicy_holdsOnlyWhenActivelyListening_10Iterations() {
        repeat(10) {
            assertTrue(BudsAiVoiceService.shouldHoldWakeLock(MicrophoneRecordingState.WAKE_WORD_LISTENING))
            assertTrue(BudsAiVoiceService.shouldHoldWakeLock(MicrophoneRecordingState.TRANSITIONING_TO_COMMAND))
            assertTrue(BudsAiVoiceService.shouldHoldWakeLock(MicrophoneRecordingState.CAPTURING_COMMAND))

            assertFalse(BudsAiVoiceService.shouldHoldWakeLock(MicrophoneRecordingState.PAUSED))
            assertFalse(BudsAiVoiceService.shouldHoldWakeLock(MicrophoneRecordingState.IDLE))
            assertFalse(BudsAiVoiceService.shouldHoldWakeLock(MicrophoneRecordingState.PROCESSING_RESPONSE))
            assertFalse(BudsAiVoiceService.shouldHoldWakeLock(MicrophoneRecordingState.ERROR))
        }
    }

    @Test
    fun recognitionErrorRecovery_permissionRevocationAndInternetDisconnect_10Iterations() {
        repeat(10) {
            // Runtime RECORD_AUDIO revocation stops engine safely
            assertEquals(
                WakeRecognitionErrorAction.REVOKE_PERMISSION,
                HeyGammaWakeWordEngine.classifyRecognitionError(
                    errorCode = SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                    hasOnDevice = true,
                    hasInternet = true
                )
            )
            // Internet disconnect while relying on opt-in network speech enters clean offline wait
            assertEquals(
                WakeRecognitionErrorAction.OFFLINE_WAIT,
                HeyGammaWakeWordEngine.classifyRecognitionError(
                    errorCode = SpeechRecognizer.ERROR_NETWORK,
                    hasOnDevice = false,
                    hasInternet = false
                )
            )
            assertEquals(
                WakeRecognitionErrorAction.OFFLINE_WAIT,
                HeyGammaWakeWordEngine.classifyRecognitionError(
                    errorCode = SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                    hasOnDevice = false,
                    hasInternet = false
                )
            )
            // Recognizer busy / audio contention triggers bounded backoff retry
            assertEquals(
                WakeRecognitionErrorAction.BACKOFF_RETRY,
                HeyGammaWakeWordEngine.classifyRecognitionError(
                    errorCode = SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    hasOnDevice = true,
                    hasInternet = true
                )
            )
            assertEquals(
                WakeRecognitionErrorAction.BACKOFF_RETRY,
                HeyGammaWakeWordEngine.classifyRecognitionError(
                    errorCode = SpeechRecognizer.ERROR_AUDIO,
                    hasOnDevice = true,
                    hasInternet = true
                )
            )
            // Benign silence/no-match returns immediately to VAD standby without error spam
            assertEquals(
                WakeRecognitionErrorAction.SILENT_RETRY,
                HeyGammaWakeWordEngine.classifyRecognitionError(
                    errorCode = SpeechRecognizer.ERROR_NO_MATCH,
                    hasOnDevice = true,
                    hasInternet = false
                )
            )
            assertEquals(
                WakeRecognitionErrorAction.SILENT_RETRY,
                HeyGammaWakeWordEngine.classifyRecognitionError(
                    errorCode = SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                    hasOnDevice = true,
                    hasInternet = false
                )
            )
        }
    }
}
