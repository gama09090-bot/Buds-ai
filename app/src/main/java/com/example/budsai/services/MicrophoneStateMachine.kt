package com.example.budsai.services

/**
 * Explicit microphone recording lifecycle states managed by [BudsAiVoiceService].
 */
enum class MicrophoneRecordingState {
    IDLE,
    WAKE_WORD_LISTENING,
    PAUSED,
    TRANSITIONING_TO_COMMAND,
    CAPTURING_COMMAND,
    PROCESSING_RESPONSE,
    AWAITING_CONFIRMATION,
    ERROR
}

/**
 * Immutable snapshot exposed via StateFlow so ViewModel and UI reflect the real foreground
 * microphone service state and any Android 14+ foreground service restriction.
 */
data class MicrophoneServiceSnapshot(
    val state: MicrophoneRecordingState = MicrophoneRecordingState.IDLE,
    val wakePhrase: String = "Hey Gamma",
    val returnToWakeWordAfterCommand: Boolean = false,
    val isForegroundPromoted: Boolean = false,
    val statusMessage: String = "Microphone service is idle.",
    val lastError: String? = null,
    val updatedAtMs: Long = 0L
)

/**
 * Events driving legal transitions of the microphone foreground service.
 */
sealed interface MicrophoneTransitionEvent {
    data class StartWakeWord(val wakePhrase: String) : MicrophoneTransitionEvent
    data class WakeWordDetected(
        val wakePhrase: String,
        val hasTrailingCommand: Boolean = false
    ) : MicrophoneTransitionEvent
    data class BeginCommandCapture(
        val returnToWakeWord: Boolean,
        val wakePhrase: String
    ) : MicrophoneTransitionEvent
    data object CommandCaptured : MicrophoneTransitionEvent
    data class EnterConfirmation(val promptSummary: String) : MicrophoneTransitionEvent
    data object ConfirmationApproved : MicrophoneTransitionEvent
    data class ConfirmationNextCandidate(val promptSummary: String) : MicrophoneTransitionEvent
    data object ConfirmationCancelled : MicrophoneTransitionEvent
    data object ConfirmationTimedOut : MicrophoneTransitionEvent
    data class ResumeWakeWord(val wakePhrase: String) : MicrophoneTransitionEvent
    data object PauseListening : MicrophoneTransitionEvent
    data object CommandCaptureTimedOut : MicrophoneTransitionEvent
    data object StopAll : MicrophoneTransitionEvent
    data class ReportConstraintError(val reason: String) : MicrophoneTransitionEvent
}

/**
 * Side-effect instructions produced deterministically by [MicrophoneStateMachine.reduce].
 */
data class MicrophoneTransitionDecision(
    val snapshot: MicrophoneServiceSnapshot,
    val accepted: Boolean = true,
    val shouldPromoteForeground: Boolean = false,
    val shouldUpdateNotification: Boolean = false,
    val shouldStopService: Boolean = false,
    val shouldReleaseWakeMic: Boolean = false,
    val shouldStartCommandMic: Boolean = false
)

/**
 * Pure, deterministic state machine governing safe transitions between wake-word listening
 * and active voice command capture without hardware microphone contention or invalid states.
 */
object MicrophoneStateMachine {

    fun reduce(
        current: MicrophoneServiceSnapshot,
        event: MicrophoneTransitionEvent,
        nowMs: Long = System.currentTimeMillis()
    ): MicrophoneTransitionDecision {
        return when (event) {
            is MicrophoneTransitionEvent.StartWakeWord -> {
                val phrase = event.wakePhrase.trim().ifBlank { "Hey Gamma" }
                val next = current.copy(
                    state = MicrophoneRecordingState.WAKE_WORD_LISTENING,
                    wakePhrase = phrase,
                    returnToWakeWordAfterCommand = true,
                    isForegroundPromoted = true,
                    statusMessage = "Listening locally for \"$phrase\"...",
                    lastError = null,
                    updatedAtMs = nowMs
                )
                MicrophoneTransitionDecision(
                    snapshot = next,
                    shouldPromoteForeground = !current.isForegroundPromoted,
                    shouldUpdateNotification = current.isForegroundPromoted
                )
            }

            is MicrophoneTransitionEvent.WakeWordDetected -> {
                if (current.state != MicrophoneRecordingState.WAKE_WORD_LISTENING &&
                    current.state != MicrophoneRecordingState.IDLE
                ) {
                    return MicrophoneTransitionDecision(snapshot = current, accepted = false)
                }
                val phrase = event.wakePhrase.trim().ifBlank { current.wakePhrase }
                val nextState = if (event.hasTrailingCommand) {
                    MicrophoneRecordingState.PROCESSING_RESPONSE
                } else {
                    MicrophoneRecordingState.TRANSITIONING_TO_COMMAND
                }
                val message = if (event.hasTrailingCommand) {
                    "\"$phrase\" detected — processing inline command..."
                } else {
                    "\"$phrase\" detected — handing microphone to command capture..."
                }
                val next = current.copy(
                    state = nextState,
                    wakePhrase = phrase,
                    returnToWakeWordAfterCommand = true,
                    isForegroundPromoted = true,
                    statusMessage = message,
                    lastError = null,
                    updatedAtMs = nowMs
                )
                MicrophoneTransitionDecision(
                    snapshot = next,
                    shouldPromoteForeground = !current.isForegroundPromoted,
                    shouldUpdateNotification = current.isForegroundPromoted,
                    shouldReleaseWakeMic = true,
                    shouldStartCommandMic = !event.hasTrailingCommand
                )
            }

            is MicrophoneTransitionEvent.BeginCommandCapture -> {
                val phrase = event.wakePhrase.trim().ifBlank { current.wakePhrase }
                val next = current.copy(
                    state = MicrophoneRecordingState.CAPTURING_COMMAND,
                    wakePhrase = phrase,
                    returnToWakeWordAfterCommand = event.returnToWakeWord,
                    isForegroundPromoted = true,
                    statusMessage = "Capturing your voice command...",
                    lastError = null,
                    updatedAtMs = nowMs
                )
                MicrophoneTransitionDecision(
                    snapshot = next,
                    shouldPromoteForeground = !current.isForegroundPromoted,
                    shouldUpdateNotification = current.isForegroundPromoted,
                    shouldReleaseWakeMic = current.state == MicrophoneRecordingState.WAKE_WORD_LISTENING,
                    shouldStartCommandMic = true
                )
            }

            MicrophoneTransitionEvent.CommandCaptured -> {
                if (current.state != MicrophoneRecordingState.CAPTURING_COMMAND &&
                    current.state != MicrophoneRecordingState.TRANSITIONING_TO_COMMAND
                ) {
                    return MicrophoneTransitionDecision(snapshot = current, accepted = false)
                }
                val next = current.copy(
                    state = MicrophoneRecordingState.PROCESSING_RESPONSE,
                    statusMessage = "Processing command and preparing spoken response...",
                    lastError = null,
                    updatedAtMs = nowMs
                )
                MicrophoneTransitionDecision(
                    snapshot = next,
                    shouldUpdateNotification = current.isForegroundPromoted
                )
            }

            is MicrophoneTransitionEvent.EnterConfirmation -> {
                val summary = event.promptSummary.trim().ifBlank { "Confirm action before opening" }
                val next = current.copy(
                    state = MicrophoneRecordingState.AWAITING_CONFIRMATION,
                    statusMessage = summary,
                    lastError = null,
                    updatedAtMs = nowMs
                )
                MicrophoneTransitionDecision(
                    snapshot = next,
                    shouldUpdateNotification = current.isForegroundPromoted,
                    shouldReleaseWakeMic = true
                )
            }

            is MicrophoneTransitionEvent.ConfirmationNextCandidate -> {
                if (current.state != MicrophoneRecordingState.AWAITING_CONFIRMATION) {
                    return MicrophoneTransitionDecision(snapshot = current, accepted = false)
                }
                val summary = event.promptSummary.trim().ifBlank { "Showing next match for confirmation" }
                val next = current.copy(
                    state = MicrophoneRecordingState.AWAITING_CONFIRMATION,
                    statusMessage = summary,
                    lastError = null,
                    updatedAtMs = nowMs
                )
                MicrophoneTransitionDecision(
                    snapshot = next,
                    shouldUpdateNotification = current.isForegroundPromoted
                )
            }

            MicrophoneTransitionEvent.ConfirmationApproved -> {
                if (current.state != MicrophoneRecordingState.AWAITING_CONFIRMATION) {
                    return MicrophoneTransitionDecision(snapshot = current, accepted = false)
                }
                val next = current.copy(
                    state = MicrophoneRecordingState.PROCESSING_RESPONSE,
                    statusMessage = "Confirmed — executing action...",
                    lastError = null,
                    updatedAtMs = nowMs
                )
                MicrophoneTransitionDecision(
                    snapshot = next,
                    shouldUpdateNotification = current.isForegroundPromoted
                )
            }

            MicrophoneTransitionEvent.ConfirmationCancelled,
            MicrophoneTransitionEvent.ConfirmationTimedOut -> {
                if (current.state != MicrophoneRecordingState.AWAITING_CONFIRMATION) {
                    return MicrophoneTransitionDecision(snapshot = current, accepted = false)
                }
                val reason = if (event == MicrophoneTransitionEvent.ConfirmationTimedOut) {
                    "Confirmation timed out"
                } else {
                    "Action cancelled"
                }
                if (current.returnToWakeWordAfterCommand) {
                    val next = current.copy(
                        state = MicrophoneRecordingState.WAKE_WORD_LISTENING,
                        statusMessage = "$reason — resumed listening for \"${current.wakePhrase}\".",
                        lastError = null,
                        updatedAtMs = nowMs
                    )
                    MicrophoneTransitionDecision(
                        snapshot = next,
                        shouldUpdateNotification = current.isForegroundPromoted
                    )
                } else {
                    val next = current.copy(
                        state = MicrophoneRecordingState.IDLE,
                        isForegroundPromoted = false,
                        statusMessage = "$reason. Microphone released.",
                        lastError = null,
                        updatedAtMs = nowMs
                    )
                    MicrophoneTransitionDecision(
                        snapshot = next,
                        shouldStopService = current.isForegroundPromoted
                    )
                }
            }

            is MicrophoneTransitionEvent.ResumeWakeWord -> {
                val phrase = event.wakePhrase.trim().ifBlank { current.wakePhrase }
                val next = current.copy(
                    state = MicrophoneRecordingState.WAKE_WORD_LISTENING,
                    wakePhrase = phrase,
                    returnToWakeWordAfterCommand = true,
                    isForegroundPromoted = true,
                    statusMessage = "Returned to local wake-word listening for \"$phrase\".",
                    lastError = null,
                    updatedAtMs = nowMs
                )
                MicrophoneTransitionDecision(
                    snapshot = next,
                    shouldPromoteForeground = !current.isForegroundPromoted,
                    shouldUpdateNotification = current.isForegroundPromoted
                )
            }

            MicrophoneTransitionEvent.PauseListening -> {
                if (current.state == MicrophoneRecordingState.IDLE ||
                    current.state == MicrophoneRecordingState.ERROR
                ) {
                    return MicrophoneTransitionDecision(snapshot = current, accepted = false)
                }
                val next = current.copy(
                    state = MicrophoneRecordingState.PAUSED,
                    statusMessage = "Listening paused — microphone released. Tap Resume anytime.",
                    lastError = null,
                    updatedAtMs = nowMs
                )
                MicrophoneTransitionDecision(
                    snapshot = next,
                    shouldUpdateNotification = current.isForegroundPromoted,
                    shouldReleaseWakeMic = true
                )
            }

            MicrophoneTransitionEvent.CommandCaptureTimedOut -> {
                if (current.state != MicrophoneRecordingState.CAPTURING_COMMAND &&
                    current.state != MicrophoneRecordingState.TRANSITIONING_TO_COMMAND
                ) {
                    return MicrophoneTransitionDecision(snapshot = current, accepted = false)
                }
                if (current.returnToWakeWordAfterCommand) {
                    val next = current.copy(
                        state = MicrophoneRecordingState.WAKE_WORD_LISTENING,
                        statusMessage = "No command heard — resumed listening for \"${current.wakePhrase}\".",
                        lastError = null,
                        updatedAtMs = nowMs
                    )
                    MicrophoneTransitionDecision(
                        snapshot = next,
                        shouldUpdateNotification = current.isForegroundPromoted
                    )
                } else {
                    val next = current.copy(
                        state = MicrophoneRecordingState.IDLE,
                        isForegroundPromoted = false,
                        statusMessage = "Command capture timed out. Microphone released.",
                        lastError = null,
                        updatedAtMs = nowMs
                    )
                    MicrophoneTransitionDecision(
                        snapshot = next,
                        shouldStopService = true
                    )
                }
            }

            MicrophoneTransitionEvent.StopAll -> {
                val next = current.copy(
                    state = MicrophoneRecordingState.IDLE,
                    returnToWakeWordAfterCommand = false,
                    isForegroundPromoted = false,
                    statusMessage = "Listening stopped. Microphone released.",
                    lastError = null,
                    updatedAtMs = nowMs
                )
                MicrophoneTransitionDecision(
                    snapshot = next,
                    shouldStopService = true,
                    shouldReleaseWakeMic = true
                )
            }

            is MicrophoneTransitionEvent.ReportConstraintError -> {
                val next = current.copy(
                    state = MicrophoneRecordingState.ERROR,
                    returnToWakeWordAfterCommand = false,
                    isForegroundPromoted = false,
                    statusMessage = event.reason,
                    lastError = event.reason,
                    updatedAtMs = nowMs
                )
                MicrophoneTransitionDecision(
                    snapshot = next,
                    shouldStopService = true,
                    shouldReleaseWakeMic = true
                )
            }
        }
    }
}
