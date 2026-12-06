package com.example.budsai.core.command

enum class CommandCategory {
    APP_OPEN,
    APP_CLOSE,
    APP_SEARCH,
    MEDIA_PLAY,
    MEDIA_PAUSE,
    MEDIA_NEXT,
    MEDIA_PREVIOUS,
    MEDIA_INFO,
    VOLUME_UP,
    VOLUME_DOWN,
    GOOGLE_SEARCH,
    YOUTUBE_SEARCH,
    MESSAGE_READ,
    MESSAGE_REPLY,
    VOICE_TYPING,
    PDF_LIST,
    PDF_OPEN,
    PDF_READ,
    PDF_NEXT_PAGE,
    PDF_PREV_PAGE,
    PDF_PAUSE,
    PDF_RESUME,
    PDF_STOP,
    LOCAL_FILE_OPEN,
    REPLAY_LAST_MEDIA,
    REPLAY_LAST_FILE,
    BLUETOOTH_STATUS,
    TELL_TIME,
    TELL_DATE,
    BATTERY_STATUS,
    DIAL_CALL,
    STOP_LISTENING,
    WAKE_ASSISTANT,
    HELP,
    UNKNOWN_COMMAND
}

enum class SmartIntentAction {
    YOUTUBE_SMART_PLAY,
    LOCAL_FILE_OPEN,
    APP_LAUNCH,
    REPLAY_LAST_MEDIA,
    REPLAY_LAST_FILE,
    SYSTEM_COMMAND
}

data class SmartIntentExtraction(
    val actionIntent: SmartIntentAction,
    val coreQuery: String,
    val fileTypeHint: String = "",
    val qualityModifiers: List<String> = emptyList(),
    val parsedCommand: ParsedCommand
)

data class ParsedCommand(
    val category: CommandCategory,
    val rawText: String,
    val target: String = "",
    val secondaryPayload: String = "",
    val confidence: Float = 1.0f,
    val requiresConfirmation: Boolean = false,
    val matchedAlias: String? = null,
    val qualityModifiers: List<String> = emptyList(),
    val fileTypeHint: String = ""
)

sealed interface PendingDialogState {
    data object Idle : PendingDialogState

    data class AwaitingMessageRecipient(
        val initialText: String
    ) : PendingDialogState

    data class AwaitingMessageBody(
        val recipient: String
    ) : PendingDialogState

    data class AwaitingMessageConfirmation(
        val recipient: String,
        val messageBody: String,
        val notificationKey: String? = null
    ) : PendingDialogState

    data class AwaitingCommandConfirmation(
        val command: ParsedCommand,
        val prompt: String
    ) : PendingDialogState
}

data class DialogTurnResult(
    val nextState: PendingDialogState,
    val spokenPrompt: String,
    val readyToExecute: ParsedCommand? = null,
    val confirmedMessageSend: Triple<String, String, String?>? = null // recipient, body, optional notificationKey
)
