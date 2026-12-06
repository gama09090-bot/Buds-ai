package com.example.budsai.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.budsai.data.database.PdfDocumentEntity
import com.example.budsai.ui.components.GlassSurfaceCard
import com.example.budsai.ui.components.LimitationBanner
import com.example.budsai.viewmodel.PdfReaderUiState
import com.example.budsai.viewmodel.PdfSortOrder

@Composable
fun PdfReaderScreen(
    uiState: PdfReaderUiState,
    docsByName: List<PdfDocumentEntity>,
    docsByDate: List<PdfDocumentEntity>,
    recentDocs: List<PdfDocumentEntity>,
    speechSpeed: Float,
    onPickFolder: () -> Unit,
    onPickSinglePdf: () -> Unit,
    onSpeakFileList: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSortChange: (PdfSortOrder) -> Unit,
    onOpenPdf: (PdfDocumentEntity) -> Unit,
    onClosePdf: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onReadAloud: () -> Unit,
    onPauseReading: () -> Unit,
    onStopReading: () -> Unit,
    onSpeedChange: (Float) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val active = uiState.activePage

    if (active != null) {
        // Built-in PDF Viewer & Smart Reader View
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("pdf_viewer_screen"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClosePdf, modifier = Modifier.testTag("pdf_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to PDF library")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = active.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Page ${active.pageIndex + 1} of ${active.totalPages} • 100% Local Offline",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.primary
                        )
                    }
                }
            }

            if (active.errorMessage != null) {
                item { LimitationBanner(text = active.errorMessage) }
            }

            if (active.isScannedImagePage) {
                item {
                    LimitationBanner(
                        text = "Scanned / Image-only PDF page detected — no embedded text layer is present. BUDS AI renders this page visually and never uploads your documents to external servers."
                    )
                }
            }

            // Audio Reading Controls Card
            item {
                GlassSurfaceCard(highlightAccent = uiState.isReadingAloud) {
                    Text(
                        text = uiState.statusBanner,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onPrevPage,
                            enabled = active.pageIndex > 0 && !uiState.isLoadingPage,
                            modifier = Modifier.testTag("pdf_prev_page")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = "Previous page")
                        }
                        Button(
                            onClick = { if (uiState.isReadingAloud) onPauseReading() else onReadAloud() },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pdf_read_toggle")
                        ) {
                            Icon(
                                imageVector = if (uiState.isReadingAloud) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (uiState.isReadingAloud) "Pause" else "Read Aloud")
                        }
                        OutlinedButton(
                            onClick = onStopReading,
                            modifier = Modifier.testTag("pdf_stop_reading")
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop reading")
                        }
                        OutlinedButton(
                            onClick = onNextPage,
                            enabled = active.pageIndex + 1 < active.totalPages && !uiState.isLoadingPage,
                            modifier = Modifier.testTag("pdf_next_page")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = "Next page")
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Reading Speed", style = MaterialTheme.typography.labelLarge)
                        Text("${"%.2f".format(speechSpeed)}x", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                    }
                    Slider(
                        value = speechSpeed,
                        onValueChange = onSpeedChange,
                        valueRange = 0.6f..2.0f
                    )
                }
            }

            // Rendered Page Preview
            item {
                GlassSurfaceCard {
                    if (uiState.isLoadingPage) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    } else if (active.renderedBitmap != null) {
                        val imageBitmap = remember(active.renderedBitmap) {
                            active.renderedBitmap.asImageBitmap()
                        }
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = "Rendered PDF page ${active.pageIndex + 1}",
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(
                                    (active.renderedBitmap.width.toFloat() / active.renderedBitmap.height.toFloat())
                                        .coerceIn(0.55f, 1.6f)
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White),
                            contentScale = ContentScale.Fit
                        )
                    }
                }
            }

            // Extracted Local Text Preview
            if (active.extractedText.isNotBlank()) {
                item {
                    GlassSurfaceCard {
                        Text(
                            text = "Extracted Embedded Text (Local)",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.primary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = active.extractedText.take(2500),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface
                        )
                    }
                }
            }
        }
        return
    }

    // Built-in PDF Library Browser View
    val baseList = if (uiState.sortOrder == PdfSortOrder.NAME) docsByName else docsByDate
    val filtered = remember(baseList, uiState.searchQuery) {
        val q = uiState.searchQuery.trim().lowercase()
        if (q.isEmpty()) baseList
        else baseList.filter { it.fileName.lowercase().contains(q) || it.folderName.lowercase().contains(q) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("pdf_browser_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Built-in PDF Smart Reader",
                    style = MaterialTheme.typography.headlineMedium,
                    color = cs.onBackground
                )
                Text(
                    text = "Uses Android Storage Access Framework — 100% offline, zero cloud uploads.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPickFolder,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("select_pdf_folder_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Select Folder")
                }
                OutlinedButton(
                    onClick = onPickSinglePdf,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_single_pdf_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open PDF")
                }
            }
        }

        item {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pdf_search_input"),
                shape = RoundedCornerShape(18.dp),
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                placeholder = { Text("Search PDF by filename...") }
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = uiState.sortOrder == PdfSortOrder.NAME,
                        onClick = { onSortChange(PdfSortOrder.NAME) },
                        label = { Text("Sort: Name") }
                    )
                    FilterChip(
                        selected = uiState.sortOrder == PdfSortOrder.DATE,
                        onClick = { onSortChange(PdfSortOrder.DATE) },
                        label = { Text("Sort: Date") }
                    )
                }
                OutlinedButton(
                    onClick = onSpeakFileList,
                    modifier = Modifier.testTag("speak_pdf_list_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Read Names")
                }
            }
        }

        if (recentDocs.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Recent Documents", style = MaterialTheme.typography.titleSmall, color = cs.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(recentDocs, key = { "recent_${it.uriString}" }) { doc ->
                            FilterChip(
                                selected = false,
                                onClick = { onOpenPdf(doc) },
                                label = { Text(doc.fileName.removeSuffix(".pdf"), maxLines = 1) }
                            )
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                GlassSurfaceCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureAsPdf,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No PDFs Indexed Yet",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Tap Select Folder to index your study or office PDFs, or Open PDF to read a single document offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.uriString }) { doc ->
                GlassSurfaceCard(
                    modifier = Modifier.clickable { onOpenPdf(doc) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureAsPdf,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = doc.fileName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val kb = (doc.sizeBytes / 1024L).coerceAtLeast(1L)
                            val progress = if (doc.pageCount > 0) " • Page ${doc.lastReadPage + 1}/${doc.pageCount}" else ""
                            Text(
                                text = "${doc.folderName} • ${kb} KB$progress",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
