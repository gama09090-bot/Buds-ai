package com.example.budsai.ui.components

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
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.budsai.core.audio.MicAudioSourceOption
import com.example.budsai.core.audio.SoftVoicePreset
import com.example.budsai.core.system.ShizukuPowerState
import com.example.budsai.core.voice.SpeechRecognitionState
import com.example.budsai.core.voice.WakeWordEngineState
import com.example.budsai.data.preferences.UserSettings
import com.example.budsai.services.AccessibilityAgentState
import com.example.ui.theme.AmberNotice
import com.example.ui.theme.EmeraldPulse
import java.util.Locale

/**
 * Clean Material 3 Agent Capabilities Hub & Soft-Voice / Whisper Boost Card for the Control Center.
 * Displays live capability status chips, live Last Response Latency (ms) pill, Whisper Boost
 * gain slider (1.0x–3.5x), mic audio source selector, opt-in Accessibility Agent enable flow,
 * and Quick Execute Safe Controls toggle (OFF by default).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentCapabilitiesHubCard(
    userSettings: UserSettings,
    speechState: SpeechRecognitionState,
    wakeState: WakeWordEngineState,
    accessibilityState: AccessibilityAgentState,
    shizukuPowerState: ShizukuPowerState,
    indexedAppsCount: Int,
    indexedFilesCount: Int,
    lastResponseLatencyMs: Long,
    onToggleSoftVoiceBoost: (Boolean) -> Unit,
    onSelectSoftVoicePreset: (SoftVoicePreset) -> Unit,
    onSoftVoiceGainChange: (Float) -> Unit,
    onSelectMicAudioSource: (MicAudioSourceOption) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRefreshAppIndex: () -> Unit,
    onToggleQuickExecuteSafeControls: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val wakeCfg = userSettings.wakeWord

    GlassSurfaceCard(
        highlightAccent = wakeCfg.softVoiceBoostEnabled || accessibilityState.isConnected,
        modifier = modifier.testTag("agent_capabilities_hub_card")
    ) {
        // Header + Subtle Live Response Latency Pill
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
                    imageVector = Icons.Rounded.Speed,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Agent Capabilities Hub",
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface
                    )
                    Text(
                        text = "Ultra-Low Latency • Soft-Voice VAD • Universal Agent",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            val latencyText = if (lastResponseLatencyMs > 0L) {
                "${lastResponseLatencyMs} ms"
            } else {
                "Instant Ready"
            }
            val latencyTint = when {
                lastResponseLatencyMs in 1L..250L -> EmeraldPulse
                lastResponseLatencyMs in 251L..650L -> cs.primary
                lastResponseLatencyMs > 650L -> AmberNotice
                else -> EmeraldPulse
            }
            StatusPill(
                label = latencyText,
                icon = Icons.Rounded.Bolt,
                tint = latencyTint,
                modifier = Modifier.testTag("response_latency_pill")
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 6 Live Capability Status Chips
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatusPill(
                label = if (speechState.isPreWarmed) "Low-Latency Audio" else "Audio Warming",
                icon = Icons.Rounded.GraphicEq,
                tint = if (speechState.isPreWarmed) EmeraldPulse else cs.primary
            )
            StatusPill(
                label = if (wakeCfg.softVoiceBoostEnabled) {
                    "Soft-Voice ${String.format(Locale.US, "%.1fx", wakeCfg.softVoiceGain)}"
                } else {
                    "Soft-Voice Off"
                },
                icon = Icons.Rounded.Hearing,
                tint = if (wakeCfg.softVoiceBoostEnabled) EmeraldPulse else cs.onSurfaceVariant
            )
            StatusPill(
                label = "App Indexer ($indexedAppsCount)",
                icon = Icons.Rounded.Apps,
                tint = if (indexedAppsCount > 0) EmeraldPulse else AmberNotice
            )
            StatusPill(
                label = if (accessibilityState.isConnected) "In-App Agent ON" else "In-App Agent OFF",
                icon = Icons.Rounded.AccessibilityNew,
                tint = if (accessibilityState.isConnected) EmeraldPulse else AmberNotice
            )
            StatusPill(
                label = if (shizukuPowerState.isConnected) "Settings (Shizuku)" else "Settings (Standard)",
                icon = Icons.Rounded.SettingsSuggest,
                tint = if (shizukuPowerState.isConnected) EmeraldPulse else cs.primary
            )
            StatusPill(
                label = "Files & Songs ($indexedFilesCount)",
                icon = Icons.Rounded.FolderOpen,
                tint = if (indexedFilesCount > 0) EmeraldPulse else cs.primary
            )
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
        Spacer(modifier = Modifier.height(12.dp))

        // Soft-Voice / Whisper Boost Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Soft-Voice / Whisper Boost",
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface
                )
                Text(
                    text = if (wakeState.bluetoothSensitivityProfileActive) {
                        "Hardware AGC + tanh pre-amp • Bluetooth Earbuds boost active"
                    } else {
                        "Hardware AGC + adaptive noise-floor VAD (${String.format(Locale.US, "%.1f", wakeState.liveSnrDb)} dB SNR)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = wakeCfg.softVoiceBoostEnabled,
                onCheckedChange = onToggleSoftVoiceBoost,
                modifier = Modifier.testTag("soft_voice_boost_switch")
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Preset Chips: Normal / Sensitive / Whisper
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SoftVoicePreset.entries.forEach { preset ->
                FilterChip(
                    selected = wakeCfg.softVoicePreset == preset,
                    onClick = { onSelectSoftVoicePreset(preset) },
                    label = { Text(preset.label) },
                    modifier = Modifier.testTag("soft_voice_preset_${preset.name.lowercase()}")
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Digital Pre-Amp Gain Slider (1.0x - 3.5x)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Software Pre-Amp Gain (soft-clipped)",
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant
            )
            Text(
                text = String.format(Locale.US, "%.1fx", wakeCfg.softVoiceGain),
                style = MaterialTheme.typography.labelLarge,
                color = cs.primary
            )
        }
        Slider(
            value = wakeCfg.softVoiceGain,
            onValueChange = onSoftVoiceGainChange,
            valueRange = 1.0f..3.5f,
            enabled = wakeCfg.softVoiceBoostEnabled,
            modifier = Modifier.testTag("soft_voice_gain_slider")
        )

        // Optional Mic Audio Source Selector
        Text(
            text = "Mic Capture Source (OEM Noise-Gate Control)",
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MicAudioSourceOption.entries.forEach { option ->
                FilterChip(
                    selected = wakeCfg.micAudioSource == option,
                    onClick = { onSelectMicAudioSource(option) },
                    label = {
                        Text(
                            when (option) {
                                MicAudioSourceOption.VOICE_RECOGNITION -> "Voice Rec"
                                MicAudioSourceOption.UNPROCESSED -> "Unprocessed"
                                MicAudioSourceOption.MIC -> "Standard Mic"
                            }
                        )
                    },
                    modifier = Modifier.testTag("mic_audio_source_${option.name.lowercase()}")
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
        Spacer(modifier = Modifier.height(12.dp))

        // Opt-in In-App Accessibility Agent Row + One-Tap Setup Button
        Text(
            text = "In-App Accessibility Voice Agent (Opt-In)",
            style = MaterialTheme.typography.titleSmall,
            color = cs.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (accessibilityState.isConnected) {
                "Active — say \"<label> par click karo\", \"Search mein <query> likho\", \"Neeche scroll karo\", \"Screen padho\", or \"WhatsApp mein Rahul ko Hi bhejo\"."
            } else {
                "Optional: enable 'BUDS AI In-App Voice Agent' in Android Accessibility Settings to tap buttons, type into search boxes, scroll, and read screens inside any app. Message Send always requires voice confirmation."
            },
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onOpenAccessibilitySettings,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("enable_accessibility_agent_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.AccessibilityNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (accessibilityState.isConnected) "Agent Settings" else "Enable In-App Agent")
            }
            OutlinedButton(
                onClick = onRefreshAppIndex,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("refresh_app_index_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Re-Index")
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Quick Execute Safe Controls Toggle (OFF by default)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Quick Execute Safe Controls",
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface
                )
                Text(
                    text = "Instant <200ms partial-speech execution for harmless Torch, Volume, Scroll, Back & Home. Send/Play/Open/Data always ask first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = userSettings.quickExecuteSafeControls,
                onCheckedChange = onToggleQuickExecuteSafeControls,
                modifier = Modifier.testTag("quick_execute_safe_controls_switch")
            )
        }
    }
}
