package com.example.budsai.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.budsai.BudsAiApplication
import com.example.budsai.core.ai.BudsAiGeminiEngine
import com.example.budsai.core.ai.DocumentAnalysisResult
import com.example.budsai.core.ai.DocumentQaTurn
import com.example.budsai.core.ai.LoadedDocumentPayload
import com.example.budsai.core.ai.MediaSearchAttachment
import com.example.budsai.core.ai.OfficeDocumentExtractor
import com.example.budsai.core.ai.SmartSearchCandidate
import com.example.budsai.core.ai.SmartSearchMatch
import com.example.budsai.data.database.CommandHistoryEntity
import com.example.budsai.data.database.CustomAliasEntity
import com.example.budsai.data.database.NotificationRecordEntity
import com.example.budsai.data.database.PdfDocumentEntity
import com.example.budsai.data.preferences.VoiceLanguageMode
import com.example.budsai.features.applications.InstalledAppInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "AiStudioViewModel"
private const val MAX_IMAGE_DIMENSION = 1280

sealed interface SmartSearchUiState {
    data object Idle : SmartSearchUiState
    data object Loading : SmartSearchUiState
    data class Success(
        val querySummary: String,
        val matches: List<SmartSearchMatch>,
        val modelUsed: String
    ) : SmartSearchUiState
    data class Error(val message: String) : SmartSearchUiState
}

sealed interface DocAnalysisUiState {
    data object Idle : DocAnalysisUiState
    data object Loading : DocAnalysisUiState
    data class Success(
        val analysis: DocumentAnalysisResult,
        val modelUsed: String
    ) : DocAnalysisUiState
    data class Error(val message: String) : DocAnalysisUiState
}

sealed interface DocQaUiState {
    data object Idle : DocQaUiState
    data object Loading : DocQaUiState
    data class Streaming(val partialAnswer: String) : DocQaUiState
    data class Error(val message: String) : DocQaUiState
}

data class CustomNoteItem(
    val id: String,
    val title: String,
    val body: String
)

/**
 * MVVM ViewModel driving **Smart Search & Match** and **Analyze Docs & Files** via
 * Firebase AI Logic (`Firebase.ai`) and App Check — requiring zero API keys or secret keys.
 */
class BudsAiAiStudioViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as BudsAiApplication
    private val geminiEngine = BudsAiGeminiEngine()

    private val _searchUiState = MutableStateFlow<SmartSearchUiState>(SmartSearchUiState.Idle)
    val searchUiState: StateFlow<SmartSearchUiState> = _searchUiState.asStateFlow()

    private val _searchAttachment = MutableStateFlow<MediaSearchAttachment?>(null)
    val searchAttachment: StateFlow<MediaSearchAttachment?> = _searchAttachment.asStateFlow()

    private val _customNotes = MutableStateFlow<List<CustomNoteItem>>(emptyList())
    val customNotes: StateFlow<List<CustomNoteItem>> = _customNotes.asStateFlow()

    private val _loadedDocument = MutableStateFlow<LoadedDocumentPayload?>(null)
    val loadedDocument: StateFlow<LoadedDocumentPayload?> = _loadedDocument.asStateFlow()

    private val _docAnalysisUiState = MutableStateFlow<DocAnalysisUiState>(DocAnalysisUiState.Idle)
    val docAnalysisUiState: StateFlow<DocAnalysisUiState> = _docAnalysisUiState.asStateFlow()

    private val _docQaUiState = MutableStateFlow<DocQaUiState>(DocQaUiState.Idle)
    val docQaUiState: StateFlow<DocQaUiState> = _docQaUiState.asStateFlow()

    private val _qaHistory = MutableStateFlow<List<DocumentQaTurn>>(emptyList())
    val qaHistory: StateFlow<List<DocumentQaTurn>> = _qaHistory.asStateFlow()

    fun addCustomNote(title: String, body: String) {
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        if (cleanTitle.isEmpty() && cleanBody.isEmpty()) return
        val note = CustomNoteItem(
            id = "note_${System.currentTimeMillis()}",
            title = cleanTitle.ifEmpty { cleanBody.take(36) },
            body = cleanBody.ifEmpty { cleanTitle }
        )
        _customNotes.value = listOf(note) + _customNotes.value
    }

    fun removeCustomNote(id: String) {
        _customNotes.value = _customNotes.value.filterNot { it.id == id }
    }

    fun attachImageForSearch(uri: Uri) {
        viewModelScope.launch {
            try {
                val attachment = withContext(Dispatchers.IO) {
                    val fileName = resolveDisplayName(uri) ?: "Attached Image"
                    val mime = app.contentResolver.getType(uri) ?: "image/jpeg"
                    val bitmap = decodeScaledBitmap(uri)
                        ?: throw IllegalStateException("Could not decode the selected image.")
                    MediaSearchAttachment(
                        displayName = fileName,
                        mimeType = mime,
                        bitmap = bitmap
                    )
                }
                _searchAttachment.value = attachment
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load image for smart search", e)
                _searchUiState.value = SmartSearchUiState.Error(
                    e.localizedMessage ?: "Failed to load selected image."
                )
            }
        }
    }

    fun attachAudioForSearch(uri: Uri) {
        viewModelScope.launch {
            try {
                val attachment = withContext(Dispatchers.IO) {
                    val fileName = resolveDisplayName(uri) ?: "Audio Clip"
                    val mime = app.contentResolver.getType(uri) ?: "audio/mpeg"
                    val bytes = readBytesLimited(uri)
                    MediaSearchAttachment(
                        displayName = fileName,
                        mimeType = mime,
                        audioBytes = bytes
                    )
                }
                _searchAttachment.value = attachment
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load audio for smart search", e)
                _searchUiState.value = SmartSearchUiState.Error(
                    e.localizedMessage ?: "Failed to load selected audio clip."
                )
            }
        }
    }

    fun clearSearchAttachment() {
        _searchAttachment.value = null
    }

    fun runSmartSearch(
        query: String,
        installedApps: List<InstalledAppInfo>,
        pdfDocuments: List<PdfDocumentEntity>,
        recentCommands: List<CommandHistoryEntity>,
        recentNotifications: List<NotificationRecordEntity>,
        customAliases: List<CustomAliasEntity>
    ) {
        val cleanQuery = query.trim()
        val attachment = _searchAttachment.value
        if (cleanQuery.isEmpty() && attachment == null) {
            _searchUiState.value = SmartSearchUiState.Error(
                "Enter a search phrase or attach an image/audio clip to run Smart Search & Match."
            )
            return
        }

        val candidates = buildCandidateCorpus(
            installedApps = installedApps,
            pdfDocuments = pdfDocuments,
            recentCommands = recentCommands,
            recentNotifications = recentNotifications,
            customAliases = customAliases,
            notes = _customNotes.value
        )

        if (candidates.isEmpty()) {
            _searchUiState.value = SmartSearchUiState.Error(
                "No searchable apps, documents, notifications, or notes found yet. Add a note or index a PDF first."
            )
            return
        }

        viewModelScope.launch {
            _searchUiState.value = SmartSearchUiState.Loading
            try {
                val (result, modelUsed) = geminiEngine.runSmartSearch(
                    queryText = cleanQuery,
                    candidates = candidates,
                    attachment = attachment
                )
                _searchUiState.value = SmartSearchUiState.Success(
                    querySummary = result.querySummary,
                    matches = result.matches,
                    modelUsed = modelUsed
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Smart search timed out after fallback attempt", e)
                _searchUiState.value = SmartSearchUiState.Error(
                    "Smart search timed out. Check your internet connection and try again."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Smart search failed", e)
                _searchUiState.value = SmartSearchUiState.Error(
                    e.localizedMessage ?: "Smart search failed. Please try again."
                )
            }
        }
    }

    fun loadAndAnalyzeDocument(uri: Uri, languageMode: VoiceLanguageMode) {
        viewModelScope.launch {
            _docAnalysisUiState.value = DocAnalysisUiState.Loading
            _docQaUiState.value = DocQaUiState.Idle
            _qaHistory.value = emptyList()
            try {
                val payload = withContext(Dispatchers.IO) {
                    val fileName = resolveDisplayName(uri) ?: "Uploaded Document"
                    val mime = app.contentResolver.getType(uri)
                    val format = OfficeDocumentExtractor.detectFormat(fileName, mime)
                        ?: throw IllegalArgumentException(
                            "Unsupported file format ($fileName). Upload PDF (.pdf), Word (.docx), Excel (.xlsx), PowerPoint (.pptx), or text files."
                        )
                    val bytes = readBytesLimited(uri)
                    val extractedText = if (format.sendsRawInlinePdf) {
                        ""
                    } else {
                        val text = OfficeDocumentExtractor.extractText(format, bytes)
                        if (text.isBlank()) {
                            throw IllegalStateException("No readable text content found inside $fileName.")
                        }
                        text
                    }
                    LoadedDocumentPayload(
                        displayName = fileName,
                        format = format,
                        mimeType = mime ?: format.standardMimeType,
                        sizeBytes = bytes.size.toLong(),
                        rawBytes = if (format.sendsRawInlinePdf) bytes else null,
                        extractedText = extractedText
                    )
                }
                _loadedDocument.value = payload

                val languageHint = when (languageMode) {
                    VoiceLanguageMode.HINDI -> "Hindi (Devanagari)"
                    VoiceLanguageMode.HINGLISH -> "clear English or Hinglish matching the document"
                    VoiceLanguageMode.ENGLISH -> "clear English"
                }

                val (analysis, modelUsed) = geminiEngine.analyzeDocument(
                    payload = payload,
                    languageHint = languageHint
                )
                _docAnalysisUiState.value = DocAnalysisUiState.Success(
                    analysis = analysis,
                    modelUsed = modelUsed
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Document analysis timed out after fallback attempt", e)
                _docAnalysisUiState.value = DocAnalysisUiState.Error(
                    "Document analysis timed out. Try a smaller file or tap Retry."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Document analysis failed", e)
                _docAnalysisUiState.value = DocAnalysisUiState.Error(
                    e.localizedMessage ?: "Failed to analyze document."
                )
            }
        }
    }

    fun retryDocumentAnalysis(languageMode: VoiceLanguageMode) {
        val payload = _loadedDocument.value ?: return
        viewModelScope.launch {
            _docAnalysisUiState.value = DocAnalysisUiState.Loading
            try {
                val languageHint = when (languageMode) {
                    VoiceLanguageMode.HINDI -> "Hindi (Devanagari)"
                    VoiceLanguageMode.HINGLISH -> "clear English or Hinglish matching the document"
                    VoiceLanguageMode.ENGLISH -> "clear English"
                }
                val (analysis, modelUsed) = geminiEngine.analyzeDocument(
                    payload = payload,
                    languageHint = languageHint
                )
                _docAnalysisUiState.value = DocAnalysisUiState.Success(
                    analysis = analysis,
                    modelUsed = modelUsed
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Retry document analysis timed out", e)
                _docAnalysisUiState.value = DocAnalysisUiState.Error(
                    "Document analysis timed out. Please try again."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Retry document analysis failed", e)
                _docAnalysisUiState.value = DocAnalysisUiState.Error(
                    e.localizedMessage ?: "Failed to analyze document."
                )
            }
        }
    }

    fun askDocumentQuestion(question: String) {
        val cleanQuestion = question.trim()
        val payload = _loadedDocument.value
        if (payload == null) {
            _docQaUiState.value = DocQaUiState.Error("Upload a document first to ask questions.")
            return
        }
        if (cleanQuestion.isEmpty()) return

        viewModelScope.launch {
            _docQaUiState.value = DocQaUiState.Loading
            try {
                val (answer, modelUsed) = geminiEngine.streamDocumentQuestion(
                    payload = payload,
                    question = cleanQuestion,
                    priorTurns = _qaHistory.value,
                    onStreamingText = { partial ->
                        _docQaUiState.value = DocQaUiState.Streaming(partial)
                    }
                )
                _qaHistory.value = _qaHistory.value + DocumentQaTurn(
                    question = cleanQuestion,
                    answer = answer,
                    modelUsed = modelUsed
                )
                _docQaUiState.value = DocQaUiState.Idle
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Document Q&A timed out after fallback attempt", e)
                _docQaUiState.value = DocQaUiState.Error(
                    "Question timed out. Please try again."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Document Q&A failed", e)
                _docQaUiState.value = DocQaUiState.Error(
                    e.localizedMessage ?: "Failed to answer question."
                )
            }
        }
    }

    fun clearLoadedDocument() {
        _loadedDocument.value = null
        _docAnalysisUiState.value = DocAnalysisUiState.Idle
        _docQaUiState.value = DocQaUiState.Idle
        _qaHistory.value = emptyList()
    }

    fun speakThroughEarbuds(text: String, languageMode: VoiceLanguageMode) {
        if (text.isBlank()) return
        app.languageManager.speak(text = text, languageMode = languageMode)
    }

    private fun buildCandidateCorpus(
        installedApps: List<InstalledAppInfo>,
        pdfDocuments: List<PdfDocumentEntity>,
        recentCommands: List<CommandHistoryEntity>,
        recentNotifications: List<NotificationRecordEntity>,
        customAliases: List<CustomAliasEntity>,
        notes: List<CustomNoteItem>
    ): List<SmartSearchCandidate> = buildList {
        notes.take(12).forEach { note ->
            add(
                SmartSearchCandidate(
                    id = note.id,
                    title = note.title,
                    category = "NOTE",
                    snippet = note.body.take(180),
                    actionTarget = note.body
                )
            )
        }
        pdfDocuments.take(15).forEach { doc ->
            add(
                SmartSearchCandidate(
                    id = "pdf_${doc.uriString.hashCode()}",
                    title = doc.fileName,
                    category = "DOCUMENT",
                    snippet = "Indexed PDF document (${doc.pageCount} pages, folder: ${doc.folderName})",
                    actionTarget = doc.uriString
                )
            )
        }
        installedApps.take(20).forEach { installed ->
            add(
                SmartSearchCandidate(
                    id = "app_${installed.packageName}",
                    title = installed.label,
                    category = "APP",
                    snippet = "Installed Android app (${installed.packageName})",
                    actionTarget = installed.packageName
                )
            )
        }
        recentNotifications.take(8).forEach { notif ->
            add(
                SmartSearchCandidate(
                    id = "notif_${notif.id}",
                    title = "${notif.sender} (${notif.appName})",
                    category = "NOTIFICATION",
                    snippet = notif.messageText.take(140),
                    actionTarget = "${notif.appName} from ${notif.sender}: ${notif.messageText}"
                )
            )
        }
        customAliases.take(6).forEach { alias ->
            add(
                SmartSearchCandidate(
                    id = "alias_${alias.id}",
                    title = alias.spokenAlias,
                    category = "ALIAS",
                    snippet = "Voice shortcut -> ${alias.targetCommand}",
                    actionTarget = alias.targetCommand
                )
            )
        }
        recentCommands.take(6).forEach { cmd ->
            add(
                SmartSearchCandidate(
                    id = "cmd_${cmd.id}",
                    title = cmd.rawTranscript,
                    category = "COMMAND",
                    snippet = "${cmd.commandCategory}: ${cmd.assistantResponse.take(100)}",
                    actionTarget = cmd.rawTranscript
                )
            )
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    private fun readBytesLimited(uri: Uri): ByteArray {
        val stream = app.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to read the selected file.")
        return stream.use { input ->
            val bytes = input.readBytes()
            if (bytes.isEmpty()) {
                throw IllegalStateException("The selected file is empty.")
            }
            if (bytes.size.toLong() > OfficeDocumentExtractor.MAX_INLINE_FILE_BYTES) {
                throw IllegalArgumentException(
                    "File size (${OfficeDocumentExtractor.formatFileSize(bytes.size.toLong())}) exceeds the 18 MB inline analysis limit."
                )
            }
            bytes
        }
    }

    private fun decodeScaledBitmap(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        app.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > MAX_IMAGE_DIMENSION ||
            bounds.outHeight / sampleSize > MAX_IMAGE_DIMENSION
        ) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return app.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        }
    }
}
