package com.example.budsai.core.verification

import com.example.budsai.data.preferences.UserSettings
import com.example.budsai.data.preferences.VoiceLanguageMode

enum class VerificationGateDecision {
    APPROVE,
    APPROVE_OPTION_1,
    APPROVE_OPTION_2,
    REJECT_RETRY,
    CANCEL,
    UNRECOGNIZED
}

data class VerificationSessionState(
    val isAwaitingApproval: Boolean = false,
    val completedIntent: CompletedCommandIntent? = null,
    val scopeResult: ScopeCheckResult? = null,
    val spokenPrompt: String = "",
    val remainingSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    val isAwaitingRetryVoice: Boolean = false
) {
    companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 8
    }
}

data class PipelineEvaluationResult(
    val completedIntent: CompletedCommandIntent,
    val scopeResult: ScopeCheckResult,
    val spokenPrompt: String,
    val shouldBypassGate: Boolean
)

/**
 * **Stage 3: Bilingual "Kya Aap Yeh Kahna Chahte Hain?" Confirmation Gate**.
 *
 * - Ultra-fast (<1ms) `classifyDecision` safe for `SpeechRecognizer.onPartialResults()` (<250ms).
 * - Supports Hinglish, Hindi Devanagari, and English approval/rejection/cancel/2-option commands.
 */
object IntentConfirmationGate {

    private val CANCEL_PHRASES = setOf(
        "cancel", "ruko", "band karo", "stop", "rehne do", "rahne do", "chhodo", "chodo",
        "mat karo", "abort", "exit", "dismiss",
        "कैंसल", "रुको", "बंद करो", "रहने दो", "छोड़ो", "मत करो"
    )

    private val REJECT_RETRY_PHRASES = setOf(
        "nahi", "nahin", "na", "no", "nope", "galat", "wrong",
        "yeh nahi", "ye nahi", "woh nahi", "dobara", "dubara", "change karo", "badlo", "retry",
        "नहीं", "ना", "गलत", "यह नहीं", "दोबारा", "बदलो"
    )

    private val APPROVE_PHRASES = setOf(
        "ok", "okay", "o k", "haan", "ha", "han", "haan ji", "ji haan", "ji",
        "yes", "yep", "yeah", "sahi", "sahi hai", "theek", "theek hai", "thik", "thik hai",
        "bilkul", "chalao", "chala do", "open karo", "kholo", "kar do", "kardo", "proceed", "confirm", "done",
        "ओके", "हाँ", "हां", "जी", "जी हाँ", "सही है", "ठीक है", "बिल्कुल", "चलाओ", "कर दो"
    )

    private val OPTION_1_PHRASES = setOf(
        "1", "one", "ek", "option 1", "option one", "option ek", "number 1", "number one",
        "pehla", "pahla", "pehli", "first", "पहला", "ऑप्शन 1", "एक"
    )

    private val OPTION_2_PHRASES = setOf(
        "2", "two", "do", "option 2", "option two", "option do", "number 2", "number two",
        "doosra", "dusra", "doosri", "second", "दूसरा", "ऑप्शन 2", "दो"
    )

    fun classifyDecision(
        candidates: List<String>,
        hasAmbiguousOptions: Boolean = false
    ): VerificationGateDecision {
        for (raw in candidates) {
            val clean = raw.lowercase()
                .replace(Regex("[.,!?।]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (clean.isEmpty()) continue

            if (matchesAnyPhrase(clean, CANCEL_PHRASES)) {
                return VerificationGateDecision.CANCEL
            }
            if (matchesAnyPhrase(clean, REJECT_RETRY_PHRASES)) {
                return VerificationGateDecision.REJECT_RETRY
            }
            if (hasAmbiguousOptions) {
                if (matchesAnyPhrase(clean, OPTION_1_PHRASES)) {
                    return VerificationGateDecision.APPROVE_OPTION_1
                }
                if (matchesAnyPhrase(clean, OPTION_2_PHRASES)) {
                    return VerificationGateDecision.APPROVE_OPTION_2
                }
            }
            if (matchesAnyPhrase(clean, APPROVE_PHRASES)) {
                return VerificationGateDecision.APPROVE
            }
        }
        return VerificationGateDecision.UNRECOGNIZED
    }

    fun buildConfirmationPrompt(
        completed: CompletedCommandIntent,
        scope: ScopeCheckResult,
        languageMode: VoiceLanguageMode
    ): String {
        if (scope.isBlockedOrOutOfScope || scope.status == ScopeStatus.IN_SCOPE_NEEDS_SETUP) {
            return scope.reasonMessage
        }

        val alt = completed.ambiguousAlternative
        if (alt != null && scope.status == ScopeStatus.IN_SCOPE_READY) {
            return when (languageMode) {
                VoiceLanguageMode.HINDI ->
                    "क्या आपका मतलब ऑप्शन 1: '${alt.option1Label}' है, या ऑप्शन 2: '${alt.option2Label}'? ऑप्शन 1, 2, या कैंसल बोलें।"
                VoiceLanguageMode.ENGLISH ->
                    "Did you mean Option 1: '${alt.option1Label}', or Option 2: '${alt.option2Label}'? Say Option 1, 2, or Cancel."
                VoiceLanguageMode.HINGLISH ->
                    "Aapka matlab Option 1: '${alt.option1Label}' hai, ya Option 2: '${alt.option2Label}'? Option 1, 2, ya Cancel bolein."
            }
        }

        if (scope.status == ScopeStatus.IN_SCOPE_WITH_FALLBACK) {
            return when (languageMode) {
                VoiceLanguageMode.HINDI -> "${scope.effectiveHumanRestatement} ओके या हाँ बोलें।"
                VoiceLanguageMode.ENGLISH -> "${scope.effectiveHumanRestatement} Say OK or Yes to continue."
                VoiceLanguageMode.HINGLISH -> "${scope.effectiveHumanRestatement} OK ya Haan bolein."
            }
        }

        return when (languageMode) {
            VoiceLanguageMode.HINDI ->
                "क्या आप यह कहना चाहते हैं: ${scope.effectiveHumanRestatement}? ओके या हाँ बोलें।"
            VoiceLanguageMode.ENGLISH ->
                "Did you mean: ${scope.effectiveHumanRestatement}? Say OK or Yes."
            VoiceLanguageMode.HINGLISH ->
                "Kya aap yeh kahna chahte hain: ${scope.effectiveHumanRestatement}? OK ya Haan bolein."
        }
    }

    fun buildRetryPrompt(languageMode: VoiceLanguageMode): String = when (languageMode) {
        VoiceLanguageMode.HINDI -> "ठीक है, दोबारा बोलें क्या करना है?"
        VoiceLanguageMode.ENGLISH -> "Okay, please say again what you would like to do."
        VoiceLanguageMode.HINGLISH -> "Theek hai, dobara bolein kya karna hai?"
    }

    /**
     * Determines whether Stage 3 confirmation prompt can be skipped based on user settings.
     * NEVER bypasses `OUT_OF_SCOPE`, `SAFETY_BLOCKED`, or `IN_SCOPE_NEEDS_SETUP`.
     */
    fun shouldBypassGate(
        completed: CompletedCommandIntent,
        scope: ScopeCheckResult,
        settings: UserSettings
    ): Boolean {
        if (scope.isBlockedOrOutOfScope || scope.status == ScopeStatus.IN_SCOPE_NEEDS_SETUP) {
            return false
        }
        if (!settings.smartVerifyEnabled) {
            return true
        }
        if (settings.skipVerifyForInstantMedia &&
            completed.intentKind == VerifiedIntentKind.MEDIA_CONTROL &&
            scope.status == ScopeStatus.IN_SCOPE_READY
        ) {
            return true
        }
        return false
    }

    private fun matchesAnyPhrase(clean: String, phrases: Set<String>): Boolean {
        if (clean in phrases) return true
        val tokens = clean.split(" ")
        if (tokens.size <= 3) {
            for (phrase in phrases) {
                if (phrase.contains(" ")) {
                    if (clean.contains(phrase)) return true
                } else if (phrase in tokens) {
                    return true
                }
            }
        }
        return false
    }
}

