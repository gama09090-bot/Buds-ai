package com.example.budsai.core.verification

import com.example.budsai.core.ai.HybridAiBrainEngine
import com.example.budsai.core.command.NaturalLanguageCommandEngine
import com.example.budsai.data.preferences.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Headless 3-Stage Command Intelligence & Verification Service Component.
 *
 * Designed to live inside Application/Service scope (`HeadlessAgentRuntime` / `BudsAiVoiceService`)
 * with zero UI or `Activity` dependencies:
 * - **Stage 1**: [SpellCorrectorAndIntentCompleter] — local vocabulary-aware ASR repair & incomplete-utterance completion.
 * - **Stage 2**: [CapabilityScopeValidator] — live permission, internet, Accessibility, Shizuku, fallback & safety validation.
 * - **Stage 3**: [IntentConfirmationGate] — bilingual voice verification (`"Kya aap yeh kahna chahte hain?"`) & `<250ms` decision parsing.
 */
class CommandVerificationPipeline(
    val vocabularyIndex: DeviceVocabularyIndex = DeviceVocabularyIndex(),
    private val commandEngine: NaturalLanguageCommandEngine = NaturalLanguageCommandEngine()
) {
    private val _sessionState = MutableStateFlow(VerificationSessionState())
    val sessionState: StateFlow<VerificationSessionState> = _sessionState.asStateFlow()

    suspend fun evaluateCandidates(
        candidates: List<String>,
        screenContext: ActiveScreenContext,
        readiness: DeviceReadinessSnapshot,
        settings: UserSettings,
        screenTextForOptionalAi: String = ""
    ): PipelineEvaluationResult = evaluate(
        candidates = candidates,
        vocab = vocabularyIndex.getSnapshot(),
        screenContext = screenContext,
        readiness = readiness,
        settings = settings,
        commandEngine = commandEngine,
        screenTextForOptionalAi = screenTextForOptionalAi
    )

    fun beginSession(evaluation: PipelineEvaluationResult) {
        _sessionState.value = VerificationSessionState(
            isAwaitingApproval = true,
            completedIntent = evaluation.completedIntent,
            scopeResult = evaluation.scopeResult,
            spokenPrompt = evaluation.spokenPrompt,
            remainingSeconds = VerificationSessionState.DEFAULT_TIMEOUT_SECONDS,
            isAwaitingRetryVoice = false
        )
    }

    fun updateRemainingSeconds(seconds: Int) {
        if (_sessionState.value.isAwaitingApproval) {
            _sessionState.value = _sessionState.value.copy(remainingSeconds = seconds.coerceAtLeast(0))
        }
    }

    fun markAwaitingRetryVoice() {
        _sessionState.value = VerificationSessionState(isAwaitingRetryVoice = true)
    }

    fun clearSession() {
        _sessionState.value = VerificationSessionState()
    }

    fun classifyActiveDecision(candidates: List<String>): VerificationGateDecision {
        val current = _sessionState.value
        if (!current.isAwaitingApproval) return VerificationGateDecision.UNRECOGNIZED
        val hasAmbiguous = current.completedIntent?.ambiguousAlternative != null
        return IntentConfirmationGate.classifyDecision(candidates, hasAmbiguousOptions = hasAmbiguous)
    }

    companion object {
        fun evaluateSync(
            candidates: List<String>,
            vocab: DeviceVocabularySnapshot,
            screenContext: ActiveScreenContext,
            readiness: DeviceReadinessSnapshot,
            settings: UserSettings,
            commandEngine: NaturalLanguageCommandEngine = NaturalLanguageCommandEngine()
        ): PipelineEvaluationResult {
            val completed = SpellCorrectorAndIntentCompleter.processCandidates(
                candidates = candidates,
                vocab = vocab,
                screenContext = screenContext,
                commandEngine = commandEngine
            )
            val scope = CapabilityScopeValidator.validate(
                completed = completed,
                vocab = vocab,
                readiness = readiness
            )
            val prompt = IntentConfirmationGate.buildConfirmationPrompt(
                completed = completed,
                scope = scope,
                languageMode = settings.voiceLanguage
            )
            val bypass = IntentConfirmationGate.shouldBypassGate(completed, scope, settings)
            return PipelineEvaluationResult(
                completedIntent = completed,
                scopeResult = scope,
                spokenPrompt = prompt,
                shouldBypassGate = bypass
            )
        }

        suspend fun evaluate(
            candidates: List<String>,
            vocab: DeviceVocabularySnapshot,
            screenContext: ActiveScreenContext,
            readiness: DeviceReadinessSnapshot,
            settings: UserSettings,
            commandEngine: NaturalLanguageCommandEngine = NaturalLanguageCommandEngine(),
            screenTextForOptionalAi: String = ""
        ): PipelineEvaluationResult = withContext(Dispatchers.Default) {
            var completed = SpellCorrectorAndIntentCompleter.processCandidates(
                candidates = candidates,
                vocab = vocab,
                screenContext = screenContext,
                commandEngine = commandEngine
            )

            // Optional opt-in Hybrid AI completion ONLY when enabled by user & offline confidence < 0.50
            if (completed.confidence < HybridAiBrainEngine.LOW_CONFIDENCE_THRESHOLD &&
                completed.intentKind != VerifiedIntentKind.OUT_OF_SCOPE_CANDIDATE
            ) {
                val eligibility = HybridAiBrainEngine.evaluateEligibility(
                    hybridBrainEnabled = settings.hybridAiBrainEnabled,
                    userApiKey = settings.hybridAiUserApiKey,
                    localCommandConfidence = completed.confidence,
                    question = completed.correctedTranscript,
                    screenContext = screenTextForOptionalAi,
                    activePackage = screenContext.activePackageName
                )
                if (eligibility.allowed) {
                    val aiGuess = HybridAiBrainEngine.askRedactedScreenQuestion(
                        userApiKey = settings.hybridAiUserApiKey,
                        sanitizedQuestion = "Rewrite this broken voice command into a short clear Hinglish/English Android action command (only 1 short line): ${eligibility.sanitizedQuestion}",
                        sanitizedScreenContext = eligibility.sanitizedScreenContext
                    ).getOrNull()?.trim().orEmpty()
                    if (aiGuess.isNotBlank() && aiGuess.length <= 120) {
                        completed = SpellCorrectorAndIntentCompleter.processCandidates(
                            candidates = listOf(aiGuess),
                            vocab = vocab,
                            screenContext = screenContext,
                            commandEngine = commandEngine
                        ).copy(
                            rawHeardText = completed.rawHeardText,
                            wasAutoCompleted = true,
                            confidence = 0.72f
                        )
                    }
                }
            }

            // Always pass through Stage 2 Scope Validator & Stage 3 Confirmation Gate
            val scope = CapabilityScopeValidator.validate(
                completed = completed,
                vocab = vocab,
                readiness = readiness
            )
            val prompt = IntentConfirmationGate.buildConfirmationPrompt(
                completed = completed,
                scope = scope,
                languageMode = settings.voiceLanguage
            )
            val bypass = IntentConfirmationGate.shouldBypassGate(completed, scope, settings)
            PipelineEvaluationResult(
                completedIntent = completed,
                scopeResult = scope,
                spokenPrompt = prompt,
                shouldBypassGate = bypass
            )
        }
    }
}
