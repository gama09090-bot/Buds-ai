package com.example.budsai.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.budsai.core.command.PendingConfirmationTarget
import com.example.budsai.core.command.PreActionConfirmationUiState
import com.example.budsai.features.files.LocalSmartFileIndexer
import com.example.budsai.features.media.YouTubeSmartSearchEngine
import com.example.ui.theme.AmberNotice
import com.example.ui.theme.EmeraldPulse

/**
 * Interactive Pre-Action Permission & Confirmation Gate Card shown simultaneously with
 * bilingual TTS and notification actions before opening YouTube, NewPipe, local PDFs, or apps.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PreActionConfirmationCard(
    confirmation: PreActionConfirmationUiState?,
    onApprove: () -> Unit,
    onNextMatch: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = confirmation != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val state = confirmation ?: return@AnimatedVisibility
        val cs = MaterialTheme.colorScheme
        val target = state.target
        val progress = (state.remainingSeconds.toFloat() / state.totalSeconds.coerceAtLeast(1).toFloat())
            .coerceIn(0f, 1f)

        GlassSurfaceCard(
            highlightAccent = true,
            modifier = Modifier.testTag("pre_action_confirmation_card")
        ) {
            // Header + Counter + Live Half-Duplex Status Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    val headerIcon = when (target) {
                        is PendingConfirmationTarget.YouTubeVideo,
                        is PendingConfirmationTarget.YouTubeFallbackSearch -> Icons.Rounded.SmartDisplay
                        is PendingConfirmationTarget.LocalFile -> Icons.Rounded.PictureAsPdf
                        is PendingConfirmationTarget.LocalSong -> Icons.Rounded.LibraryMusic
                        is PendingConfirmationTarget.AppLaunch -> Icons.Rounded.Apps
                        is PendingConfirmationTarget.AppDeepLink -> Icons.Rounded.Search
                        is PendingConfirmationTarget.GuidedMessageSend -> Icons.AutoMirrored.Rounded.Send
                        is PendingConfirmationTarget.SensitiveSettingChange -> Icons.Rounded.SettingsSuggest
                    }
                    Icon(
                        imageVector = headerIcon,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when (target) {
                            is PendingConfirmationTarget.YouTubeVideo ->
                                "Best YouTube Match (${target.activeIndex + 1}/${target.totalCandidates})"
                            is PendingConfirmationTarget.YouTubeFallbackSearch ->
                                "Confirm YouTube Search"
                            is PendingConfirmationTarget.LocalFile ->
                                "Best Local File (${target.activeIndex + 1}/${target.totalCandidates})"
                            is PendingConfirmationTarget.LocalSong ->
                                "Local Song (${target.activeIndex + 1}/${target.totalCandidates})"
                            is PendingConfirmationTarget.AppLaunch ->
                                "Confirm App Launch (${target.activeIndex + 1}/${target.totalCandidates})"
                            is PendingConfirmationTarget.AppDeepLink ->
                                "Confirm ${target.spec.appLabel} Search"
                            is PendingConfirmationTarget.GuidedMessageSend ->
                                "Confirm Message Send"
                            is PendingConfirmationTarget.SensitiveSettingChange ->
                                "Confirm Sensitive Setting"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                StatusPill(
                    label = when {
                        state.isSpeakingPrompt -> "Speaking..."
                        state.isListeningForConfirmation -> "Say Haan (${state.remainingSeconds}s)"
                        else -> "${state.remainingSeconds}s left"
                    },
                    icon = if (state.isSpeakingPrompt) Icons.Rounded.GraphicEq else Icons.Rounded.Hearing,
                    tint = if (state.isListeningForConfirmation) EmeraldPulse else cs.primary
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Candidate Details
            when (target) {
                is PendingConfirmationTarget.YouTubeVideo -> {
                    val video = target.activeCandidate
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(
                            label = video.channelName,
                            icon = Icons.Rounded.SmartDisplay,
                            tint = cs.secondary
                        )
                        if (video.viewCount > 0L) {
                            StatusPill(
                                label = "${YouTubeSmartSearchEngine.formatViewCount(video.viewCount)} views",
                                icon = Icons.Rounded.Visibility,
                                tint = EmeraldPulse
                            )
                        }
                        if (video.durationText.isNotBlank()) {
                            StatusPill(
                                label = video.durationText,
                                icon = Icons.Rounded.PlayArrow,
                                tint = cs.onSurfaceVariant
                            )
                        }
                    }
                }

                is PendingConfirmationTarget.YouTubeFallbackSearch -> {
                    Text(
                        text = "Open YouTube search for \"${target.query}\"",
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Live ranking unavailable or offline — confirm to launch YouTube search directly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }

                is PendingConfirmationTarget.LocalFile -> {
                    val match = target.activeMatch
                    val file = match.file
                    val pct = match.matchPercent.coerceIn(60, 100)
                    Text(
                        text = file.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(
                            label = "$pct% Match",
                            icon = Icons.Rounded.CheckCircle,
                            tint = EmeraldPulse
                        )
                        StatusPill(
                            label = file.parentFolder,
                            icon = Icons.Rounded.FolderOpen,
                            tint = cs.primary
                        )
                        if (file.sizeBytes > 0L) {
                            StatusPill(
                                label = LocalSmartFileIndexer.formatFileSize(file.sizeBytes),
                                icon = Icons.Rounded.PictureAsPdf,
                                tint = cs.onSurfaceVariant
                            )
                        }
                    }
                }

                is PendingConfirmationTarget.AppLaunch -> {
                    val app = target.activeApp
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = app.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                is PendingConfirmationTarget.LocalSong -> {
                    val match = target.activeSong
                    val song = match.file
                    Text(
                        text = song.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(
                            label = "${match.matchPercent}% Match",
                            icon = Icons.Rounded.CheckCircle,
                            tint = EmeraldPulse
                        )
                        StatusPill(
                            label = song.parentFolder,
                            icon = Icons.Rounded.FolderOpen,
                            tint = cs.primary
                        )
                        if (song.sizeBytes > 0L) {
                            StatusPill(
                                label = LocalSmartFileIndexer.formatFileSize(song.sizeBytes),
                                icon = Icons.Rounded.LibraryMusic,
                                tint = cs.onSurfaceVariant
                            )
                        }
                    }
                }

                is PendingConfirmationTarget.AppDeepLink -> {
                    Text(
                        text = "${target.spec.appLabel}: \"${target.spec.query}\"",
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Confirm to open ${target.spec.appLabel} directly with your query.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }

                is PendingConfirmationTarget.GuidedMessageSend -> {
                    Text(
                        text = "To ${target.contactName} (${target.appName})",
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "\"${target.messageBody}\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.primary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                is PendingConfirmationTarget.SensitiveSettingChange -> {
                    Text(
                        text = target.settingLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Sensitive device control — confirm before applying.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberNotice
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 8-second Countdown Progress Indicator
            LinearProgressIndicator(
                progress = { if (state.isSpeakingPrompt) 1f else progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .testTag("confirmation_countdown_progress"),
                color = if (state.remainingSeconds <= 3 && !state.isSpeakingPrompt) AmberNotice else EmeraldPulse,
                trackColor = cs.surfaceVariant
            )

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Voice: \"Haan / Play / Open\" • \"Next / Agla\" • \"Nahi / Cancel\"",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Primary Action Row (>= 48dp accessible touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val primaryLabel = when (target) {
                    is PendingConfirmationTarget.YouTubeVideo,
                    is PendingConfirmationTarget.YouTubeFallbackSearch,
                    is PendingConfirmationTarget.LocalSong -> "Play"
                    is PendingConfirmationTarget.LocalFile,
                    is PendingConfirmationTarget.AppLaunch,
                    is PendingConfirmationTarget.AppDeepLink -> "Open"
                    is PendingConfirmationTarget.GuidedMessageSend -> "Send"
                    is PendingConfirmationTarget.SensitiveSettingChange -> "Confirm"
                }
                Button(
                    onClick = onApprove,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("confirmation_approve_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = if (primaryLabel == "Play") Icons.Rounded.PlayArrow else Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(primaryLabel, maxLines = 1)
                }

                if (target.totalCandidates > 1) {
                    val nextNum = ((target.activeIndex + 1) % target.totalCandidates) + 1
                    OutlinedButton(
                        onClick = onNextMatch,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("confirmation_next_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Next ($nextNum/${target.totalCandidates})", maxLines = 1)
                    }
                }

                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("confirmation_cancel_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel action",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * Shown on Dashboard when a requested local PDF/Document is not found in the current SAF/MediaStore index,
 * guiding the user to grant a Study Folder (SAF) or re-index in one tap.
 */
@Composable
fun SmartStorageAccessBanner(
    missingQuery: String?,
    indexedFilesCount: Int,
    onGrantStudyFolder: () -> Unit,
    onReindexNow: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(visible = !missingQuery.isNullOrBlank(), modifier = modifier) {
        val query = missingQuery ?: return@AnimatedVisibility
        val cs = MaterialTheme.colorScheme

        GlassSurfaceCard(modifier = Modifier.testTag("smart_storage_access_banner")) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = null,
                        tint = AmberNotice,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "\"$query\" Not Found Locally",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface
                        )
                        Text(
                            text = "$indexedFilesCount files indexed. Grant your Downloads or Study folder (SAF) so BUDS AI can find your PDFs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Hide")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onGrantStudyFolder,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("banner_grant_study_folder_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Grant Study Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onReindexNow,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("banner_reindex_files_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Re-Index")
                }
            }
        }
    }
}
