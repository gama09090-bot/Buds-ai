package com.example.budsai.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.budsai.core.ai.DocumentQaTurn
import com.example.budsai.core.ai.LoadedDocumentPayload
import com.example.budsai.core.ai.MediaSearchAttachment
import com.example.budsai.core.ai.OfficeDocumentExtractor
import com.example.budsai.core.ai.SmartSearchMatch
import com.example.budsai.ui.components.GlassSurfaceCard
import com.example.budsai.viewmodel.CustomNoteItem
import com.example.budsai.viewmodel.DocAnalysisUiState
import com.example.budsai.viewmodel.DocQaUiState
import com.example.budsai.viewmodel.SmartSearchUiState
import com.example.ui.theme.AmberNotice
import com.example.ui.theme.EmeraldPulse
import kotlin.math.roundToInt

enum class AiStudioTab(val label: String) {
    SMART_SEARCH("Smart Search & Match"),
    ANALYZE_DOCS("Analyze Docs & Files")
}

@Composable
fun AiStudioScreen(
    selectedTab: AiStudioTab,
    onSelectTab: (AiStudioTab) -> Unit,
    onNavigateBack: () -> Unit,
    searchUiState: SmartSearchUiState,
    searchAttachment: MediaSearchAttachment?,
    customNotes: List<CustomNoteItem>,
    corpusCount: Int,
    onRunSmartSearch: (String) -> Unit,
    onPickSearchImage: () -> Unit,
    onPickSearchAudio: () -> Unit,
    onClearSearchAttachment: () -> Unit,
    onAddCustomNote: (String, String) -> Unit,
    onRemoveCustomNote: (String) -> Unit,
    onActOnSearchMatch: (SmartSearchMatch) -> Unit,
    loadedDocument: LoadedDocumentPayload?,
    docAnalysisUiState: DocAnalysisUiState,
    docQaUiState: DocQaUiState,
    qaHistory: List<DocumentQaTurn>,
    onPickDocument: () -> Unit,
    onRetryDocAnalysis: () -> Unit,
    onClearDocument: () -> Unit,
    onAskDocQuestion: (String) -> Unit,
    onSpeakAloud: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showNoteComposer by rememberSaveable { mutableStateOf(false) }
    var noteTitle by rememberSaveable { mutableStateOf("") }
    var noteBody by rememberSaveable { mutableStateOf("") }
    var qaQuestion by rememberSaveable { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("ai_studio_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header with back button + zero-API-key badge
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("ai_studio_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back"
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI Intelligence Lab",
                        style = MaterialTheme.typography.headlineSmall,
                        color = cs.onBackground
                    )
                    Text(
                        text = "Powered by Firebase AI Logic • Zero API Key Required",
                        style = MaterialTheme.typography.labelMedium,
                        color = EmeraldPulse
                    )
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = cs.primaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "App Check",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onPrimaryContainer
                        )
                    }
                }
            }
        }

        // Feature Switcher Chips
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AiStudioTab.entries.forEach { tab ->
                    val isSelected = selectedTab == tab
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectTab(tab) },
                        label = {
                            Text(
                                text = tab.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (tab == AiStudioTab.SMART_SEARCH) {
                                    Icons.Rounded.Hub
                                } else {
                                    Icons.Rounded.Description
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_tab_${tab.name.lowercase()}")
                    )
                }
            }
        }

        when (selectedTab) {
            AiStudioTab.SMART_SEARCH -> {
                item {
                    GlassSurfaceCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Semantic & Multimodal Search",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = cs.onSurface
                                )
                                Text(
                                    text = "Matches $corpusCount workspace items (apps, PDFs, notifications, commands & notes) by meaning, image, or audio.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("smart_search_input"),
                            placeholder = {
                                Text("Try: 'music sunna hai', 'chat with family', 'study notes'")
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = { onRunSmartSearch(searchQuery) }
                            ),
                            trailingIcon = {
                                IconButton(
                                    onClick = { onRunSmartSearch(searchQuery) },
                                    modifier = Modifier.testTag("smart_search_submit")
                                ) {
                                    Icon(Icons.Rounded.Search, contentDescription = "Run Smart Search")
                                }
                            }
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onPickSearchImage,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("smart_search_pick_image"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Image", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onPickSearchAudio,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("smart_search_pick_audio"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Audio", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { showNoteComposer = !showNoteComposer },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("smart_search_toggle_note"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Note", maxLines = 1)
                            }
                        }

                        if (searchAttachment != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = cs.secondaryContainer.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (searchAttachment.bitmap != null) {
                                        Image(
                                            bitmap = searchAttachment.bitmap.asImageBitmap(),
                                            contentDescription = "Attached search image",
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(10.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.AudioFile,
                                            contentDescription = null,
                                            tint = cs.onSecondaryContainer,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = searchAttachment.displayName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = cs.onSecondaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = searchAttachment.mimeType,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onSecondaryContainer.copy(alpha = 0.8f)
                                        )
                                    }
                                    IconButton(onClick = onClearSearchAttachment) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Remove attachment",
                                            tint = cs.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Button(
                            onClick = { onRunSmartSearch(searchQuery) },
                            enabled = searchUiState !is SmartSearchUiState.Loading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("smart_search_run_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.Hub, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (searchUiState is SmartSearchUiState.Loading) {
                                    "Matching Semantics..."
                                } else {
                                    "Smart Search & Match"
                                }
                            )
                        }

                        AnimatedVisibility(visible = showNoteComposer) {
                            Column(
                                modifier = Modifier.padding(top = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HorizontalDivider()
                                Text(
                                    text = "Add Searchable Note to Corpus",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = cs.onSurface
                                )
                                OutlinedTextField(
                                    value = noteTitle,
                                    onValueChange = { noteTitle = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Note Title") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = noteBody,
                                    onValueChange = { noteBody = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Details (e.g., meeting summary, invoice reminder)") },
                                    minLines = 2,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                Button(
                                    onClick = {
                                        onAddCustomNote(noteTitle, noteBody)
                                        noteTitle = ""
                                        noteBody = ""
                                        showNoteComposer = false
                                    },
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Text("Save Note")
                                }
                            }
                        }
                    }
                }

                if (customNotes.isNotEmpty()) {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(customNotes, key = { it.id }) { note ->
                                AssistChip(
                                    onClick = { onRemoveCustomNote(note.id) },
                                    label = { Text("${note.title} ✕", maxLines = 1) }
                                )
                            }
                        }
                    }
                }

                // Quick semantic search suggestions
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val suggestions = listOf(
                            "Messaging & chatting apps",
                            "Gaana sunna hai",
                            "My study PDFs",
                            "Recent notifications"
                        )
                        items(suggestions) { sample ->
                            AssistChip(
                                onClick = {
                                    searchQuery = sample
                                    onRunSmartSearch(sample)
                                },
                                label = { Text(sample) }
                            )
                        }
                    }
                }

                // Smart Search Results State
                when (searchUiState) {
                    SmartSearchUiState.Idle -> {
                        item {
                            GlassSurfaceCard {
                                Text(
                                    text = "Enter a natural-language query in English, Hindi, or Hinglish—or attach an image or audio clip—to semantically rank your apps, PDFs, notifications, and notes.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }

                    SmartSearchUiState.Loading -> {
                        item {
                            GlassSurfaceCard {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                                    Column {
                                        Text(
                                            text = "Computing semantic matches...",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = cs.onSurface
                                        )
                                        Text(
                                            text = "Ranking corpus via Firebase AI Logic",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is SmartSearchUiState.Error -> {
                        item {
                            AiErrorBanner(
                                message = searchUiState.message,
                                onRetry = { onRunSmartSearch(searchQuery) }
                            )
                        }
                    }

                    is SmartSearchUiState.Success -> {
                        item {
                            GlassSurfaceCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${searchUiState.matches.size} Semantic Matches",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = cs.onSurface
                                        )
                                        Text(
                                            text = searchUiState.querySummary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant
                                        )
                                        Text(
                                            text = "Model: ${searchUiState.modelUsed}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.primary
                                        )
                                    }
                                    if (searchUiState.matches.isNotEmpty()) {
                                        IconButton(
                                            onClick = {
                                                val spoken = buildString {
                                                    append(searchUiState.querySummary)
                                                    append(" Top matches: ")
                                                    append(
                                                        searchUiState.matches.take(3).joinToString(", ") {
                                                            "${it.title} (${(it.similarityScore * 100).roundToInt()} percent match)"
                                                        }
                                                    )
                                                }
                                                onSpeakAloud(spoken)
                                            },
                                            modifier = Modifier.testTag("smart_search_speak_results")
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                                contentDescription = "Read matches aloud to earbuds"
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (searchUiState.matches.isEmpty()) {
                            item {
                                GlassSurfaceCard {
                                    Text(
                                        text = "No strong semantic matches found for that query. Try phrasing it differently or adding notes/PDFs to your workspace.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            items(searchUiState.matches, key = { it.itemId }) { match ->
                                SmartMatchCard(
                                    match = match,
                                    onAct = { onActOnSearchMatch(match) }
                                )
                            }
                        }
                    }
                }
            }

            AiStudioTab.ANALYZE_DOCS -> {
                item {
                    GlassSurfaceCard {
                        Text(
                            text = "Analyze Docs & Files",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Upload PDF (.pdf), Word (.docx), Excel (.xlsx), or PowerPoint (.pptx) files to summarize key points, extract structured data, and ask grounded questions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Button(
                            onClick = onPickDocument,
                            enabled = docAnalysisUiState !is DocAnalysisUiState.Loading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("doc_upload_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (loadedDocument == null) {
                                    "Upload PDF, DOCX, XLSX, or PPTX"
                                } else {
                                    "Upload Another File"
                                }
                            )
                        }

                        if (loadedDocument != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = cs.secondaryContainer.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = cs.onSecondaryContainer
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = loadedDocument.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = cs.onSecondaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${loadedDocument.format.displayName} • ${OfficeDocumentExtractor.formatFileSize(loadedDocument.sizeBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onSecondaryContainer.copy(alpha = 0.8f)
                                        )
                                    }
                                    IconButton(
                                        onClick = onClearDocument,
                                        modifier = Modifier.testTag("doc_clear_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear uploaded document",
                                            tint = cs.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                when (docAnalysisUiState) {
                    DocAnalysisUiState.Idle -> {
                        item {
                            GlassSurfaceCard {
                                Text(
                                    text = "Supported formats: PDF (.pdf), Word (.docx), Excel (.xlsx), PowerPoint (.pptx), and plain text/CSV up to 18 MB. Files are selected securely via Android's built-in document picker with zero storage permissions.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }

                    DocAnalysisUiState.Loading -> {
                        item {
                            GlassSurfaceCard {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                                    Column {
                                        Text(
                                            text = "Analyzing document with Gemini...",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = cs.onSurface
                                        )
                                        Text(
                                            text = "Summarizing key points & extracting structured data",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is DocAnalysisUiState.Error -> {
                        item {
                            AiErrorBanner(
                                message = docAnalysisUiState.message,
                                onRetry = if (loadedDocument != null) onRetryDocAnalysis else onPickDocument
                            )
                        }
                    }

                    is DocAnalysisUiState.Success -> {
                        val analysis = docAnalysisUiState.analysis
                        // Summary Card + Earbuds Read Aloud
                        item {
                            GlassSurfaceCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = analysis.documentTitle,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = cs.onSurface
                                        )
                                        Text(
                                            text = "Analyzed by ${docAnalysisUiState.modelUsed}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.primary
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val spoken = buildString {
                                                append("Summary of ${analysis.documentTitle}. ")
                                                append(analysis.summary)
                                                if (analysis.keyPoints.isNotEmpty()) {
                                                    append(" Key points: ")
                                                    append(analysis.keyPoints.take(4).joinToString(". "))
                                                }
                                            }
                                            onSpeakAloud(spoken)
                                        },
                                        modifier = Modifier.testTag("doc_speak_summary_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                            contentDescription = "Read summary aloud through earbuds"
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = analysis.summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurface
                                )
                            }
                        }

                        // Key Points Card
                        if (analysis.keyPoints.isNotEmpty()) {
                            item {
                                GlassSurfaceCard {
                                    Text(
                                        text = "Key Points",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.primary
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    analysis.keyPoints.forEach { point ->
                                        Row(
                                            modifier = Modifier.padding(vertical = 3.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text("•", color = cs.primary, fontWeight = FontWeight.Bold)
                                            Text(
                                                text = point,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = cs.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Extracted Structured Data Card
                        if (analysis.extractedFields.isNotEmpty()) {
                            item {
                                GlassSurfaceCard {
                                    Text(
                                        text = "Extracted Structured Data",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.primary
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    analysis.extractedFields.forEachIndexed { idx, field ->
                                        if (idx > 0) {
                                            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = field.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = cs.onSurfaceVariant,
                                                modifier = Modifier.weight(0.42f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = field.value,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = cs.onSurface,
                                                modifier = Modifier.weight(0.58f)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Action Items
                        if (analysis.actionItems.isNotEmpty()) {
                            item {
                                GlassSurfaceCard {
                                    Text(
                                        text = "Action Items",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = EmeraldPulse
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    analysis.actionItems.forEach { action ->
                                        Text(
                                            text = "✓ $action",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = cs.onSurface,
                                            modifier = Modifier.padding(vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Grounded Q&A Box
                        item {
                            GlassSurfaceCard {
                                Text(
                                    text = "Ask Questions About This File",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface
                                )
                                Spacer(modifier = Modifier.height(8.dp))

                                if (analysis.suggestedQuestions.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(analysis.suggestedQuestions) { suggestion ->
                                            AssistChip(
                                                onClick = {
                                                    qaQuestion = ""
                                                    onAskDocQuestion(suggestion)
                                                },
                                                label = { Text(suggestion, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                }

                                OutlinedTextField(
                                    value = qaQuestion,
                                    onValueChange = { qaQuestion = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("doc_qa_input"),
                                    placeholder = { Text("Ask anything grounded in this file...") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    keyboardActions = KeyboardActions(
                                        onSend = {
                                            if (qaQuestion.isNotBlank()) {
                                                onAskDocQuestion(qaQuestion)
                                                qaQuestion = ""
                                            }
                                        }
                                    ),
                                    trailingIcon = {
                                        IconButton(
                                            onClick = {
                                                if (qaQuestion.isNotBlank()) {
                                                    onAskDocQuestion(qaQuestion)
                                                    qaQuestion = ""
                                                }
                                            },
                                            enabled = docQaUiState !is DocQaUiState.Loading && docQaUiState !is DocQaUiState.Streaming,
                                            modifier = Modifier.testTag("doc_qa_send_button")
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send question")
                                        }
                                    }
                                )

                                when (docQaUiState) {
                                    DocQaUiState.Idle -> Unit
                                    DocQaUiState.Loading -> {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    }
                                    is DocQaUiState.Streaming -> {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Text(
                                            text = docQaUiState.partialAnswer,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = cs.onSurface
                                        )
                                    }
                                    is DocQaUiState.Error -> {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Text(
                                            text = docQaUiState.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.error
                                        )
                                    }
                                }
                            }
                        }

                        // Prior Grounded Q&A Turns
                        items(qaHistory.reversed()) { turn ->
                            GlassSurfaceCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Q: ${turn.question}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { onSpeakAloud(turn.answer) }) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                            contentDescription = "Read answer aloud"
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = turn.answer,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartMatchCard(
    match: SmartSearchMatch,
    onAct: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val pct = (match.similarityScore * 100).roundToInt().coerceIn(0, 100)
    val badgeColor = when {
        pct >= 75 -> EmeraldPulse
        pct >= 50 -> cs.primary
        else -> AmberNotice
    }

    GlassSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = match.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = match.category,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(badgeColor.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "$pct% match",
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = match.matchReason,
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = onAct,
            modifier = Modifier.testTag("smart_match_act_${match.itemId}"),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(match.suggestedAction.ifBlank { "Open" })
        }
    }
}

@Composable
private fun AiErrorBanner(
    message: String,
    onRetry: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    GlassSurfaceCard {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = cs.error
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "AI Request Error",
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.error
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onRetry,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Retry")
                }
            }
        }
    }
}
