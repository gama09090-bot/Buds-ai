package com.example.budsai.core.command

/**
 * Contextual multi-turn Dialog State Machine for follow-up questions and explicit user confirmations.
 * Example:
 *  User: "Message bhejo" -> Assistant: "Kisko message bhejna hai?"
 *  User: "Papa ko" -> Assistant: "Kya message bhejna hai?"
 *  User: "Main ghar pahunch gaya hoon" -> Assistant: "Papa ko yah message bhej du...?"
 *  User: "Haan" -> Confirmed!
 */
class DialogStateMachine {

    private val affirmativeWords = setOf(
        "haan", "han", "ha", "yes", "yeah", "yep", "ok", "okay", "confirm",
        "bhej do", "bhejo", "send", "kar do", "हां", "हाँ", "ठीक है", "भेज दो", "yes send"
    )

    private val negativeWords = setOf(
        "nahi", "nahin", "no", "cancel", "ruko", "mat bhejo", "stop", "rehne do",
        "नहीं", "कैंसल", "मत भेजो", "रुक जाओ"
    )

    fun processTurn(
        currentState: PendingDialogState,
        userUtterance: String,
        parsedIfIdle: ParsedCommand? = null,
        requireConfirmation: Boolean = true
    ): DialogTurnResult {
        val clean = userUtterance.trim()
        val lower = clean.lowercase().replace(Regex("[.,!?।]"), "").trim()

        if (currentState != PendingDialogState.Idle && isNegative(lower)) {
            return DialogTurnResult(
                nextState = PendingDialogState.Idle,
                spokenPrompt = "Theek hai, action cancel kar diya gaya hai."
            )
        }

        return when (currentState) {
            PendingDialogState.Idle -> {
                val cmd = parsedIfIdle ?: return DialogTurnResult(
                    nextState = PendingDialogState.Idle,
                    spokenPrompt = "Command samajh nahi aaya."
                )

                if (cmd.category == CommandCategory.MESSAGE_REPLY) {
                    return when {
                        cmd.target.isBlank() -> DialogTurnResult(
                            nextState = PendingDialogState.AwaitingMessageRecipient(cmd.rawText),
                            spokenPrompt = "Kisko message bhejna hai?"
                        )
                        cmd.secondaryPayload.isBlank() -> DialogTurnResult(
                            nextState = PendingDialogState.AwaitingMessageBody(cmd.target),
                            spokenPrompt = "${cmd.target} ko kya message bhejna hai?"
                        )
                        else -> DialogTurnResult(
                            nextState = PendingDialogState.AwaitingMessageConfirmation(
                                recipient = cmd.target,
                                messageBody = cmd.secondaryPayload
                            ),
                            spokenPrompt = "${cmd.target} ko yah message bhej du: \"${cmd.secondaryPayload}\"? Haan ya Nahi bolein."
                        )
                    }
                }

                if (requireConfirmation && cmd.confidence < 0.70f && cmd.category != CommandCategory.UNKNOWN_COMMAND) {
                    val prompt = "Kya main \"${cmd.rawText}\" execute karu? Haan ya Nahi bolein."
                    return DialogTurnResult(
                        nextState = PendingDialogState.AwaitingCommandConfirmation(cmd, prompt),
                        spokenPrompt = prompt
                    )
                }

                DialogTurnResult(
                    nextState = PendingDialogState.Idle,
                    spokenPrompt = "",
                    readyToExecute = cmd
                )
            }

            is PendingDialogState.AwaitingMessageRecipient -> {
                val recipient = clean
                    .replace(Regex("\\s+(ko|को)$", RegexOption.IGNORE_CASE), "")
                    .trim()
                if (recipient.isBlank()) {
                    DialogTurnResult(
                        nextState = currentState,
                        spokenPrompt = "Kripya recipient ka naam bolein, ya Cancel bolein."
                    )
                } else {
                    DialogTurnResult(
                        nextState = PendingDialogState.AwaitingMessageBody(recipient),
                        spokenPrompt = "$recipient ko kya message bhejna hai?"
                    )
                }
            }

            is PendingDialogState.AwaitingMessageBody -> {
                if (clean.isBlank()) {
                    DialogTurnResult(
                        nextState = currentState,
                        spokenPrompt = "Kripya message bolein jo bhejna hai."
                    )
                } else {
                    DialogTurnResult(
                        nextState = PendingDialogState.AwaitingMessageConfirmation(
                            recipient = currentState.recipient,
                            messageBody = clean
                        ),
                        spokenPrompt = "${currentState.recipient} ko yah message bhej du: \"$clean\"? Haan ya Nahi bolein."
                    )
                }
            }

            is PendingDialogState.AwaitingMessageConfirmation -> {
                if (isAffirmative(lower)) {
                    DialogTurnResult(
                        nextState = PendingDialogState.Idle,
                        spokenPrompt = "Message bhejne ki koshish ki ja rahi hai.",
                        confirmedMessageSend = Triple(
                            currentState.recipient,
                            currentState.messageBody,
                            currentState.notificationKey
                        )
                    )
                } else {
                    DialogTurnResult(
                        nextState = currentState,
                        spokenPrompt = "Bhejne ke liye Haan bolein, ya rokne ke liye Nahi bolein."
                    )
                }
            }

            is PendingDialogState.AwaitingCommandConfirmation -> {
                if (isAffirmative(lower)) {
                    DialogTurnResult(
                        nextState = PendingDialogState.Idle,
                        spokenPrompt = "",
                        readyToExecute = currentState.command
                    )
                } else {
                    DialogTurnResult(
                        nextState = PendingDialogState.Idle,
                        spokenPrompt = "Command cancel kar diya gaya hai."
                    )
                }
            }
        }
    }

    private fun isAffirmative(lower: String): Boolean =
        affirmativeWords.any { lower == it || lower.startsWith("$it ") }

    private fun isNegative(lower: String): Boolean =
        negativeWords.any { lower == it || lower.startsWith("$it ") }
}
