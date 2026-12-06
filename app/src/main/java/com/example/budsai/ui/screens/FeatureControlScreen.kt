package com.example.budsai.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quickreply
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.budsai.data.preferences.UserSettings
import com.example.budsai.features.media.ActiveMediaInfo
import com.example.budsai.ui.components.GlassSurfaceCard

private data class FeatureControlItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val checked: Boolean
)

@Composable
fun FeatureControlScreen(
    settings: UserSettings,
    activeMediaInfo: ActiveMediaInfo,
    onToggleFeature: (String, Boolean) -> Unit,
    onMediaAction: (String) -> Unit,
    onNavigateTo: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val f = settings.features

    val items = listOf(
        FeatureControlItem("voice", "Voice Recognition", "Hindi, English & Hinglish SpeechRecognizer", Icons.Rounded.Mic, f.voiceRecognition),
        FeatureControlItem("bluetooth", "Bluetooth Audio Engine", "Monitor earbuds, headphones & wired routing", Icons.Rounded.Bluetooth, f.bluetoothEngine),
        FeatureControlItem("notifications", "Notification Reader", "Capture & speak allowed app notifications", Icons.Rounded.Notifications, f.notificationReader),
        FeatureControlItem("reply", "Message Reply Engine", "Confirmed RemoteInput & SMS composer replies", Icons.Rounded.Quickreply, f.messageReply),
        FeatureControlItem("keyboard", "Built-in Voice Keyboard", "Hindi/English/Hinglish IME voice dictation", Icons.Rounded.Keyboard, f.voiceKeyboard),
        FeatureControlItem("music", "Music Controller", "Active MediaSession play, pause, skip & volume", Icons.Rounded.MusicNote, f.musicControl),
        FeatureControlItem("video", "Video Controller", "YouTube video search & active playback control", Icons.Rounded.SmartDisplay, f.videoControl),
        FeatureControlItem("search", "Google Search Assistant", "UTF-8 browser search intents (no paid API)", Icons.Rounded.Search, f.googleSearch),
        FeatureControlItem("pdf", "Built-in PDF Smart Reader", "Local SAF browser, renderer & text reader", Icons.Rounded.PictureAsPdf, f.pdfReader),
        FeatureControlItem("offline", "Offline Mode Only", "Prefer on-device STT & block browser search launches", Icons.Rounded.CloudOff, f.offlineModeOnly),
        FeatureControlItem("privacy", "Privacy Mode", "Pause command logs & hide notification reading", Icons.Rounded.Lock, f.privacyMode)
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("feature_control_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Feature Control Center",
                    style = MaterialTheme.typography.headlineMedium,
                    color = cs.onBackground
                )
                Text(
                    text = "Disabled modules stop active listeners and save RAM & battery.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }

        // Dedicated Control Centers: Hey Gamma Wake Word & Bluetooth Manager
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onNavigateTo("wake_word") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("controls_open_wake_word"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Hearing, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Hey Gamma")
                }
                OutlinedButton(
                    onClick = { onNavigateTo("bluetooth") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("controls_open_bluetooth"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Bluetooth")
                }
            }
        }

        // Live Media Control Remote Deck
        item {
            GlassSurfaceCard(highlightAccent = activeMediaInfo.isPlaying) {
                Text(
                    text = "Media & Volume Deck",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (activeMediaInfo.hasActiveSession && activeMediaInfo.title.isNotBlank()) {
                        "${activeMediaInfo.title}${if (activeMediaInfo.artist.isNotBlank()) " — ${activeMediaInfo.artist}" else ""}"
                    } else {
                        "Controls active media players via MediaSession / media keys"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = { onMediaAction("Volume kam karo") },
                        modifier = Modifier.testTag("media_vol_down")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeDown, contentDescription = "Volume down")
                    }
                    FilledTonalIconButton(
                        onClick = { onMediaAction("Previous song") },
                        modifier = Modifier.testTag("media_prev")
                    ) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous track")
                    }
                    FilledTonalIconButton(
                        onClick = { onMediaAction("Play music") },
                        modifier = Modifier.testTag("media_play")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play media")
                    }
                    FilledTonalIconButton(
                        onClick = { onMediaAction("Pause music") },
                        modifier = Modifier.testTag("media_pause")
                    ) {
                        Icon(Icons.Rounded.Pause, contentDescription = "Pause media")
                    }
                    FilledTonalIconButton(
                        onClick = { onMediaAction("Agla song chalao") },
                        modifier = Modifier.testTag("media_next")
                    ) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next track")
                    }
                    FilledTonalIconButton(
                        onClick = { onMediaAction("Volume badhao") },
                        modifier = Modifier.testTag("media_vol_up")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Volume up")
                    }
                }
            }
        }

        items(items, key = { it.key }) { item ->
            GlassSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = if (item.checked) cs.primary else cs.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface
                            )
                            Text(
                                text = item.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = item.checked,
                        onCheckedChange = { onToggleFeature(item.key, it) },
                        modifier = Modifier.testTag("toggle_feature_${item.key}")
                    )
                }
            }
        }
    }
}
