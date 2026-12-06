package com.example.budsai.core.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "BudsAiGeminiEngine"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class MediaSearchAttachment(
    val displayName: String,
    val mimeType: String,
    val bitmap: Bitmap? = null,
    val audioBytes: ByteArray? = null
)

data class DocumentQaTurn(
    val question: String,
    val answer: String,
    val modelUsed: String
)

/**
 * Firebase AI Logic client powering **Smart Search & Match** and **Analyze Docs & Files**
 * with zero client-side API keys or secret keys (authenticated via Firebase App Check).
 *
 * Uses `gemini-4-hydrogen` (`ThinkingLevel.LOW`) as primary model with automatic split-timeout
 * failover (`25s` primary -> `35s` fallback) to `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`).
 */
class BudsAiGeminiEngine {

    private val smartSearchSchema = Schema.obj(
        properties = mapOf(
            "querySummary" to Schema.string(
                description = "One-sentence summary of what the user's text/image/audio query is seeking."
            ),
            "matches" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "itemId" to Schema.string(description = "Exact ID of the matched candidate item."),
                        "title" to Schema.string(description = "Display title of the matched item."),
                        "category" to Schema.string(description = "Category label such as APP, DOCUMENT, NOTIFICATION, COMMAND, ALIAS, or NOTE."),
                        "similarityScore" to Schema.double(description = "Semantic similarity score between 0.0 and 1.0."),
                        "matchReason" to Schema.string(description = "Concise explanation of why this item matches the query or attached media."),
                        "suggestedAction" to Schema.string(description = "Short action label such as Open App, Open Document, Read Aloud, or Run Command.")
                    )
                ),
                description = "Top semantically matched items ranked from highest to lowest similarityScore (up to 8 matches)."
            )
        )
    )

    private val documentAnalysisSchema = Schema.obj(
        properties = mapOf(
            "documentTitle" to Schema.string(description = "Concise title inferred from the uploaded document."),
            "summary" to Schema.string(description = "Clear executive summary grounded strictly in the uploaded file."),
            "keyPoints" to Schema.array(
                items = Schema.string(),
                description = "4 to 8 key bullet points grounded in the file."
            ),
            "extractedFields" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "label" to Schema.string(description = "Structured field name (e.g., Author, Date, Total Amount, Topic, Metrics, Deadline)."),
                        "value" to Schema.string(description = "Exact value extracted from the document.")
                    )
                ),
                description = "Structured key-value facts, metrics, dates, entities, or tabular highlights extracted from the file."
            ),
            "actionItems" to Schema.array(
                items = Schema.string(),
                description = "Concrete next steps, tasks, or recommendations grounded in the document."
            ),
            "suggestedQuestions" to Schema.array(
                items = Schema.string(),
                description = "3 helpful follow-up questions the user can ask about this document."
            )
        ),
        optionalProperties = listOf("actionItems")
    )

    private fun smartSearchConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = smartSearchSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun docAnalysisConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = documentAnalysisSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun qaConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primarySearchModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = smartSearchConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackSearchModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = smartSearchConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryDocAnalysisModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = docAnalysisConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackDocAnalysisModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = docAnalysisConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryDocQaModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = qaConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackDocQaModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = qaConfig(ThinkingLevel.MINIMAL)
        )
    }

    /**
     * Runs multimodal semantic search & similarity matching across [candidates] using an optional
     * text query and/or attached image or audio clip.
     */
    suspend fun runSmartSearch(
        queryText: String,
        candidates: List<SmartSearchCandidate>,
        attachment: MediaSearchAttachment? = null
    ): Pair<SmartSearchResult, String> {
        val corpusText = candidates.take(60).joinToString("\n") { item ->
            "- id=${item.id} | category=${item.category} | title=${item.title} | details=${item.snippet}"
        }

        val promptContent = content {
            text(
                buildString {
                    appendLine("You are BUDS AI's semantic and multimodal search & similarity matching engine.")
                    appendLine("Rank the candidate items below by semantic similarity (0.00 to 1.00) to the user's query and any attached image/audio.")
                    appendLine("Understand intent across English, Hindi, and Hinglish (e.g., 'gaana sunna hai' matches Spotify/YouTube Music, 'chatting app' matches WhatsApp/Telegram).")
                    appendLine("Only return itemIds that exist in the candidate list. Return up to 8 strongest matches with similarityScore >= 0.25.")
                    appendLine()
                    appendLine("User query: ${queryText.ifBlank { "Match items semantically related to the attached media." }}")
                    appendLine()
                    appendLine("Candidate corpus:")
                    appendLine(corpusText)
                }
            )
            attachment?.bitmap?.let { bmp ->
                image(bmp)
            }
            attachment?.audioBytes?.let { audio ->
                inlineData(audio, attachment.mimeType)
            }
        }

        val (jsonString, modelUsed) = runWithFallback(
            primary = primarySearchModel,
            fallback = fallbackSearchModel
        ) { model ->
            collectStreamText(model, promptContent)
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI search returned an empty response.")
        }
        return OfficeDocumentExtractor.parseSmartSearchJson(jsonString, candidates) to modelUsed
    }

    /**
     * Analyzes an uploaded PDF (`.pdf`), Word (`.docx`), Excel (`.xlsx`), PowerPoint (`.pptx`),
     * or text file and returns a structured summary, key points, extracted fields, and action items.
     */
    suspend fun analyzeDocument(
        payload: LoadedDocumentPayload,
        languageHint: String = "English or match the user's language"
    ): Pair<DocumentAnalysisResult, String> {
        val promptContent = buildDocumentContent(
            payload = payload,
            instruction = buildString {
                appendLine("Analyze this uploaded ${payload.format.displayName} (${payload.displayName}).")
                appendLine("Respond in $languageHint. Ground every fact strictly in the document content — never invent figures or claims not present in the file.")
                appendLine("Produce a clear summary, 4-8 key points, structured extracted key-value fields (dates, names, totals, metrics, sections), concrete action items if applicable, and 3 useful follow-up questions.")
            }
        )

        val (jsonString, modelUsed) = runWithFallback(
            primary = primaryDocAnalysisModel,
            fallback = fallbackDocAnalysisModel
        ) { model ->
            collectStreamText(model, promptContent)
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Document analysis returned an empty response.")
        }
        return OfficeDocumentExtractor.parseDocumentAnalysisJson(jsonString, payload.displayName) to modelUsed
    }

    /**
     * Streams a grounded answer to [question] about the uploaded [payload], invoking [onDelta]
     * as text tokens arrive.
     */
    suspend fun streamDocumentQuestion(
        payload: LoadedDocumentPayload,
        question: String,
        priorTurns: List<DocumentQaTurn>,
        onStreamingText: (String) -> Unit
    ): Pair<String, String> {
        val conversationContext = if (priorTurns.isEmpty()) {
            ""
        } else {
            priorTurns.takeLast(4).joinToString("\n") { turn ->
                "Previous Q: ${turn.question}\nPrevious A: ${turn.answer}"
            }
        }

        val promptContent = buildDocumentContent(
            payload = payload,
            instruction = buildString {
                appendLine("Answer the user's question strictly grounded in the uploaded file (${payload.displayName}).")
                appendLine("If the file does not contain the answer, clearly state that it is not mentioned in the document.")
                appendLine("Keep the response concise, well-structured, and easy to listen to on earbuds if read aloud.")
                if (conversationContext.isNotBlank()) {
                    appendLine()
                    appendLine("Recent conversation context:")
                    appendLine(conversationContext)
                }
                appendLine()
                appendLine("User question: $question")
            }
        )

        val (answerText, modelUsed) = runWithFallback(
            primary = primaryDocQaModel,
            fallback = fallbackDocQaModel
        ) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onStreamingText(accumulated.toString())
                }
            }
            accumulated.toString().trim()
        }

        if (answerText.isBlank()) {
            throw IllegalStateException("Model returned an empty answer.")
        }
        return answerText to modelUsed
    }

    private fun buildDocumentContent(
        payload: LoadedDocumentPayload,
        instruction: String
    ): Content = content {
        text(instruction)
        if (payload.format.sendsRawInlinePdf && payload.rawBytes != null) {
            inlineData(payload.rawBytes, payload.mimeType)
        } else {
            text(
                buildString {
                    appendLine()
                    appendLine("--- Extracted Content of ${payload.displayName} (${payload.format.displayName}) ---")
                    appendLine(payload.extractedText)
                }
            )
        }
    }

    private suspend fun collectStreamText(
        model: GenerativeModel,
        prompt: Content
    ): String {
        val buffer = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            buffer.append(chunk.text.orEmpty())
        }
        return buffer.toString().trim()
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): Pair<T, String> {
        try {
            val result = withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
            return result to PRIMARY_MODEL_NAME
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model $PRIMARY_MODEL_NAME timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model $PRIMARY_MODEL_NAME hit transient error; falling back", e)
        }
        val fallbackResult = withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
        return fallbackResult to FALLBACK_MODEL_NAME
    }
}
