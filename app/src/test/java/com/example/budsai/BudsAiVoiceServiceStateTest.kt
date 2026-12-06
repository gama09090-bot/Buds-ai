package com.example.budsai

import com.example.budsai.core.permissions.MicrophoneRationaleDecision
import com.example.budsai.core.permissions.PermissionManager
import com.example.budsai.services.MicrophoneRecordingState
import com.example.budsai.services.MicrophoneServiceSnapshot
import com.example.budsai.services.MicrophoneStateMachine
import com.example.budsai.services.MicrophoneTransitionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsAiVoiceServiceStateTest {

    @Test
    fun fullWakeWordToCommandAndReturnLifecycle_transitionsCleanlyWithoutRepromotion() {
        val initial = MicrophoneServiceSnapshot()

        // 1. Start wake-word listening -> must promote foreground service once
        val startWake = MicrophoneStateMachine.reduce(
            initial,
            MicrophoneTransitionEvent.StartWakeWord("Hey Gamma"),
            nowMs = 1000L
        )
        assertTrue(startWake.accepted)
        assertEquals(MicrophoneRecordingState.WAKE_WORD_LISTENING, startWake.snapshot.state)
        assertTrue(startWake.shouldPromoteForeground)
        assertFalse(startWake.shouldUpdateNotification)
        assertTrue(startWake.snapshot.isForegroundPromoted)

        // 2. Wake word detected -> release wake mic & update notification in-place (no FGS restart!)
        val wakeHit = MicrophoneStateMachine.reduce(
            startWake.snapshot,
            MicrophoneTransitionEvent.WakeWordDetected("Hey Gamma", hasTrailingCommand = false),
            nowMs = 2000L
        )
        assertTrue(wakeHit.accepted)
        assertEquals(MicrophoneRecordingState.TRANSITIONING_TO_COMMAND, wakeHit.snapshot.state)
        assertTrue(wakeHit.shouldReleaseWakeMic)
        assertTrue(wakeHit.shouldStartCommandMic)
        assertFalse(wakeHit.shouldPromoteForeground)
        assertTrue(wakeHit.shouldUpdateNotification)

        // 3. Begin voice command capture -> stays in existing foreground service
        val capture = MicrophoneStateMachine.reduce(
            wakeHit.snapshot,
            MicrophoneTransitionEvent.BeginCommandCapture(returnToWakeWord = true, wakePhrase = "Hey Gamma"),
            nowMs = 2200L
        )
        assertTrue(capture.accepted)
        assertEquals(MicrophoneRecordingState.CAPTURING_COMMAND, capture.snapshot.state)
        assertFalse(capture.shouldPromoteForeground)
        assertTrue(capture.shouldUpdateNotification)

        // 4. Command captured -> processing response
        val processing = MicrophoneStateMachine.reduce(
            capture.snapshot,
            MicrophoneTransitionEvent.CommandCaptured,
            nowMs = 4000L
        )
        assertTrue(processing.accepted)
        assertEquals(MicrophoneRecordingState.PROCESSING_RESPONSE, processing.snapshot.state)
        assertTrue(processing.shouldUpdateNotification)

        // 5. Return to wake-word listening
        val resumed = MicrophoneStateMachine.reduce(
            processing.snapshot,
            MicrophoneTransitionEvent.ResumeWakeWord("Hey Gamma"),
            nowMs = 5000L
        )
        assertTrue(resumed.accepted)
        assertEquals(MicrophoneRecordingState.WAKE_WORD_LISTENING, resumed.snapshot.state)
        assertFalse(resumed.shouldPromoteForeground)
        assertTrue(resumed.shouldUpdateNotification)
    }

    @Test
    fun wakeWordWithInlineCommand_skipsExtraCommandCaptureStep() {
        val wakeState = MicrophoneStateMachine.reduce(
            MicrophoneServiceSnapshot(),
            MicrophoneTransitionEvent.StartWakeWord("Hey Gamma")
        ).snapshot

        val inline = MicrophoneStateMachine.reduce(
            wakeState,
            MicrophoneTransitionEvent.WakeWordDetected("Hey Gamma", hasTrailingCommand = true)
        )
        assertTrue(inline.accepted)
        assertEquals(MicrophoneRecordingState.PROCESSING_RESPONSE, inline.snapshot.state)
        assertTrue(inline.shouldReleaseWakeMic)
        assertFalse(inline.shouldStartCommandMic)
    }

    @Test
    fun commandWatchdogTimeout_resumesWakeWordWhenEnabledOrStopsWhenManual() {
        val wakeCapture = MicrophoneStateMachine.reduce(
            MicrophoneServiceSnapshot(),
            MicrophoneTransitionEvent.BeginCommandCapture(returnToWakeWord = true, wakePhrase = "Hey Gamma")
        ).snapshot

        val resumedAfterTimeout = MicrophoneStateMachine.reduce(
            wakeCapture,
            MicrophoneTransitionEvent.CommandCaptureTimedOut
        )
        assertEquals(MicrophoneRecordingState.WAKE_WORD_LISTENING, resumedAfterTimeout.snapshot.state)
        assertFalse(resumedAfterTimeout.shouldStopService)

        val manualCapture = MicrophoneStateMachine.reduce(
            MicrophoneServiceSnapshot(),
            MicrophoneTransitionEvent.BeginCommandCapture(returnToWakeWord = false, wakePhrase = "Hey Gamma")
        ).snapshot

        val stoppedAfterTimeout = MicrophoneStateMachine.reduce(
            manualCapture,
            MicrophoneTransitionEvent.CommandCaptureTimedOut
        )
        assertEquals(MicrophoneRecordingState.IDLE, stoppedAfterTimeout.snapshot.state)
        assertTrue(stoppedAfterTimeout.shouldStopService)
        assertFalse(stoppedAfterTimeout.snapshot.isForegroundPromoted)
    }

    @Test
    fun constraintErrorAndStopAll_releaseMicAndShutdownService() {
        val active = MicrophoneStateMachine.reduce(
            MicrophoneServiceSnapshot(),
            MicrophoneTransitionEvent.StartWakeWord("Hey Gamma")
        ).snapshot

        val error = MicrophoneStateMachine.reduce(
            active,
            MicrophoneTransitionEvent.ReportConstraintError("Android 14+ requires RECORD_AUDIO permission")
        )
        assertEquals(MicrophoneRecordingState.ERROR, error.snapshot.state)
        assertNotNull(error.snapshot.lastError)
        assertTrue(error.shouldStopService)
        assertTrue(error.shouldReleaseWakeMic)
        assertFalse(error.snapshot.isForegroundPromoted)

        val stopped = MicrophoneStateMachine.reduce(active, MicrophoneTransitionEvent.StopAll)
        assertEquals(MicrophoneRecordingState.IDLE, stopped.snapshot.state)
        assertTrue(stopped.shouldStopService)
        assertTrue(stopped.shouldReleaseWakeMic)
    }

    @Test
    fun invalidTransitionFromIdleToProcessing_isRejected() {
        val invalid = MicrophoneStateMachine.reduce(
            MicrophoneServiceSnapshot(),
            MicrophoneTransitionEvent.CommandCaptured
        )
        assertFalse(invalid.accepted)
        assertEquals(MicrophoneRecordingState.IDLE, invalid.snapshot.state)
    }

    @Test
    fun microphonePermissionRationaleFlow_enforcesPreServiceExplanation() {
        assertEquals(
            MicrophoneRationaleDecision.PROCEED_DIRECTLY,
            PermissionManager.evaluateMicrophonePermissionFlow(
                recordAudioGranted = true,
                hasAskedPreviously = false,
                shouldShowSystemRationale = false
            )
        )
        assertEquals(
            MicrophoneRationaleDecision.SHOW_RATIONALE_BEFORE_REQUEST,
            PermissionManager.evaluateMicrophonePermissionFlow(
                recordAudioGranted = false,
                hasAskedPreviously = false,
                shouldShowSystemRationale = false
            )
        )
        assertEquals(
            MicrophoneRationaleDecision.SHOW_RATIONALE_BEFORE_REQUEST,
            PermissionManager.evaluateMicrophonePermissionFlow(
                recordAudioGranted = false,
                hasAskedPreviously = true,
                shouldShowSystemRationale = true
            )
        )
        assertEquals(
            MicrophoneRationaleDecision.SHOW_PERMANENTLY_DENIED_SETTINGS,
            PermissionManager.evaluateMicrophonePermissionFlow(
                recordAudioGranted = false,
                hasAskedPreviously = true,
                shouldShowSystemRationale = false
            )
        )
    }
}
