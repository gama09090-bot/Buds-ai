package com.example.budsai.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.budsai.core.audio.MicAudioSourceOption
import com.example.budsai.core.audio.SoftVoicePreset
import com.example.budsai.core.bluetooth.BluetoothAudioState
import com.example.budsai.core.permissions.PermissionSnapshot
import com.example.budsai.core.system.DevicePowerState
import com.example.budsai.core.system.ShizukuPowerState
import com.example.budsai.core.system.ShizukuState
import com.example.budsai.core.voice.SpeechRecognitionState
import com.example.budsai.core.voice.WakeEngineCapability
import com.example.budsai.core.voice.WakeEnginePhase
import com.example.budsai.core.voice.WakeWordEngineState
import com.example.budsai.core.voice.WakeWordMatcher
import com.example.budsai.data.preferences.MicrophoneSourcePreference
import com.example.budsai.data.preferences.PreferredVideoPlayer
import com.example.budsai.data.preferences.UserSettings
import com.example.budsai.data.preferences.VoiceLanguageMode
import com.example.budsai.data.preferences.WakeWordSettings
import com.example.budsai.services.AccessibilityAgentState
import com.example.budsai.services.AssistantIntegrationState
import com.example.budsai.services.MicrophoneRecordingState
import com.example.budsai.services.MicrophoneServiceSnapshot
import com.example.budsai.ui.components.AgentCapabilitiesHubCard
import com.example.budsai.ui.components.GlassSurfaceCard
import com.example.budsai.ui.components.LimitationBanner
import com.example.budsai.ui.components.ShizukuPowerModeCard
import com.example.budsai.ui.components.StatusPill
import com.example.budsai.ui.components.SystemPowerReadinessCard
import com.example.ui.theme.AmberNotice
import com.example.ui.theme.EmeraldPulse
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WakeWordControlScreen(
    wakeSettings: WakeWordSettings,
    selectedLanguage: VoiceLanguageMode,
    wakeState: WakeWordEngineState,
    micServiceState: MicrophoneServiceSnapshot,
    permissions: PermissionSnapshot,
    bluetoothState: BluetoothAudioState,
    powerState: DevicePowerState,
    shizukuState: ShizukuState,
    assistantIntegrationState: AssistantIntegrationState = AssistantIntegrationState(),
    onNavigateBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onPauseListening: () -> Unit,
    onResumeListening: () -> Unit,
    onStopListeningNow: () -> Unit,
    onSaveWakePhrase: (String) -> Unit,
    onToggleBareGamma: (Boolean) -> Unit,
    onSensitivityChange: (Float) -> Unit,
    onSelectVadSampleRate: (Int) -> Unit,
    onSelectMicSource: (MicrophoneSourcePreference) -> Unit,
    onToggleAutoEnableOnBtConnect: (Boolean) -> Unit,
    onToggleVoiceConfirmation: (Boolean) -> Unit,
    onToggleSoundChime: (Boolean) -> Unit,
    onToggleVibration: (Boolean) -> Unit,
    onSelectLanguage: (VoiceLanguageMode) -> Unit,
    onToggleListeningIndicator: (Boolean) -> Unit,
    onToggleBatterySaving: (Boolean) -> Unit,
    onToggleAllowNetworkFallback: (Boolean) -> Unit,
    onToggleSaveVoiceHistory: (Boolean) -> Unit,
    onSetDefaultAssistant: () -> Unit,
    onLaunchAssistantOverlay: () -> Unit = {},
    onAllowUnrestrictedBattery: () -> Unit,
    onToggleAutoStartOnBoot: (Boolean) -> Unit,
    onAuthorizeShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onApplyShizukuBackgroundRelief: () -> Unit,
    onRunShizukuAutoUnlock: () -> Unit = onApplyShizukuBackgroundRelief,
    onToggleShizukuAppClose: (Boolean) -> Unit,
    onToggleShizukuDirectCall: (Boolean) -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    userSettings: UserSettings = UserSettings(),
    shizukuPowerState: ShizukuPowerState = ShizukuPowerState(),
    isNewPipeInstalled: Boolean = false,
    onUnblockAllViaShizukuPower: () -> Unit = onRunShizukuAutoUnlock,
    onSelectPreferredVideoPlayer: (PreferredVideoPlayer) -> Unit = {},
    onToggleKeepNewPipeAlive: (Boolean) -> Unit = {},
    onToggleShizukuFullPdfStorage: (Boolean) -> Unit = {},
    onToggleShizukuAutoAllowNotifListener: (Boolean) -> Unit = {},
    onToggleWakeScreenOfficialYouTube: (Boolean) -> Unit = {},
    speechState: SpeechRecognitionState = SpeechRecognitionState(),
    accessibilityAgentState: AccessibilityAgentState = AccessibilityAgentState(),
    indexedAppsCount: Int = 0,
    indexedFilesCount: Int = 0,
    lastResponseLatencyMs: Long = 0L,
    onToggleSoftVoiceBoost: (Boolean) -> Unit = {},
    onSelectSoftVoicePreset: (SoftVoicePreset) -> Unit = {},
    onSoftVoiceGainChange: (Float) -> Unit = {},
    onSelectMicAudioSource: (MicAudioSourceOption) -> Unit = {},
    onOpenAccessibilitySettings: () -> Unit = {},
    onRefreshAppIndex: () -> Unit = {},
    onToggleQuickExecuteSafeControls: (Boolean) -> Unit = {}
) {
    val cs = MaterialTheme.colorScheme
    var phraseInput by rememberSaveable(wakeSettings.wakePhrase) { mutableStateOf(wakeSettings.wakePhrase) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("wake_word_control_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("wake_word_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to dashboard"
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column {
                    Text(
                        text = "Hey Gamma Control Center",
                        style = MaterialTheme.typography.headlineSmall,
                        color = cs.onBackground
                    )
                    Text(
                        text = "8 kHz / 16 kHz PCM VAD • Bluetooth Buds • System Power",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        }

        // 1. Live Status Hero Card (Master ON/OFF, Pause/Resume/Stop, Real PCM Energy Meter)
        item {
            GlassSurfaceCard(highlightAccent = wakeState.isMonitoring || wakeSettings.enabled) {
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
                            imageVector = if (wakeState.isMonitoring) Icons.Rounded.Hearing else Icons.Rounded.MicOff,
                            contentDescription = null,
                            tint = if (wakeState.isMonitoring) EmeraldPulse else cs.onSurfaceVariant,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Enable \"${wakeSettings.wakePhrase}\"",
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface
                            )
                            Text(
                                text = wakeState.statusDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = wakeSettings.enabled,
                        onCheckedChange = { wantEnable ->
                            if (wantEnable && !permissions.recordAudioGranted) {
                                onRequestMicPermission()
                            } else {
                                onToggleEnabled(wantEnable)
                            }
                        },
                        modifier = Modifier.testTag("wake_word_master_switch")
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val phaseLabel = when (wakeState.phase) {
                        WakeEnginePhase.OFF -> "Idle / Off"
                        WakeEnginePhase.ARMED_VAD_IDLE -> "${wakeState.activeVadSampleRateHz / 1000} kHz VAD Armed"
                        WakeEnginePhase.SPEECH_ACTIVITY_VERIFYING -> "Verifying Phrase..."
                        WakeEnginePhase.WAKE_DETECTED -> "Wake Detected!"
                        WakeEnginePhase.PAUSED_FOR_COMMAND -> "Capturing Command"
                        WakeEnginePhase.PAUSED_BY_USER -> "Paused"
                        WakeEnginePhase.UNAVAILABLE -> "Speech Pack Needed"
                    }
                    StatusPill(
                        label = phaseLabel,
                        icon = Icons.Rounded.GraphicEq,
                        tint = when (wakeState.phase) {
                            WakeEnginePhase.ARMED_VAD_IDLE,
                            WakeEnginePhase.WAKE_DETECTED -> EmeraldPulse
                            WakeEnginePhase.SPEECH_ACTIVITY_VERIFYING,
                            WakeEnginePhase.PAUSED_FOR_COMMAND -> cs.primary
                            WakeEnginePhase.PAUSED_BY_USER,
                            WakeEnginePhase.UNAVAILABLE -> AmberNotice
                            WakeEnginePhase.OFF -> cs.onSurfaceVariant
                        }
                    )
                    StatusPill(
                        label = when (wakeState.capability) {
                            WakeEngineCapability.OFFLINE_ENGINE_READY -> "Offline Ready"
                            WakeEngineCapability.NETWORK_OPT_IN_READY -> "Online Opt-In"
                            WakeEngineCapability.ON_DEVICE_PACK_MISSING -> "Offline Missing"
                            WakeEngineCapability.PERMISSION_MISSING -> "Mic Needed"
                        },
                        icon = Icons.Rounded.CloudOff,
                        tint = when (wakeState.capability) {
                            WakeEngineCapability.OFFLINE_ENGINE_READY -> EmeraldPulse
                            WakeEngineCapability.NETWORK_OPT_IN_READY -> cs.primary
                            else -> AmberNotice
                        }
                    )
                    StatusPill(
                        label = if (bluetoothState.earbudsMicExposed) "Earbuds Mic" else "Phone Mic",
                        icon = Icons.Rounded.BluetoothAudio,
                        tint = if (bluetoothState.earbudsMicExposed) cs.primary else cs.onSurfaceVariant
                    )
                }

                if (wakeState.isMonitoring && wakeSettings.showListeningIndicator) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Live PCM Acoustic Energy (${wakeState.activeVadSampleRateHz / 1000} kHz)",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant
                        )
                        Text(
                            text = "${(wakeState.liveMicRms * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.primary
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { wakeState.liveMicRms.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .testTag("wake_live_rms_meter"),
                        color = if (wakeState.liveMicRms > 0.25f) EmeraldPulse else cs.primary,
                        trackColor = cs.surfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                val fgsLabel = when (micServiceState.state) {
                    MicrophoneRecordingState.IDLE -> "Foreground Service: Idle"
                    MicrophoneRecordingState.WAKE_WORD_LISTENING -> "Foreground Service: Active"
                    MicrophoneRecordingState.PAUSED -> "Foreground Service: Paused"
                    MicrophoneRecordingState.TRANSITIONING_TO_COMMAND -> "Foreground Service: Handoff"
                    MicrophoneRecordingState.CAPTURING_COMMAND -> "Foreground Service: Capturing"
                    MicrophoneRecordingState.PROCESSING_RESPONSE -> "Foreground Service: Responding"
                    MicrophoneRecordingState.AWAITING_CONFIRMATION -> "Foreground Service: Confirming Action"
                    MicrophoneRecordingState.ERROR -> "Foreground Service: Restricted"
                }
                Text(
                    text = "$fgsLabel • ${micServiceState.statusMessage}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (micServiceState.state == MicrophoneRecordingState.ERROR) cs.error else cs.onSurfaceVariant,
                    modifier = Modifier.testTag("wake_fgs_status_text")
                )

                // Pause / Resume + Instant Stop Controls
                if (wakeState.isMonitoring || wakeSettings.enabled || micServiceState.isForegroundPromoted) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = if (wakeState.isPausedByUser) onResumeListening else onPauseListening,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("wake_pause_resume_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = if (wakeState.isPausedByUser) Icons.Rounded.PlayCircle else Icons.Rounded.PauseCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (wakeState.isPausedByUser) "Resume" else "Pause")
                        }

                        Button(
                            onClick = onStopListeningNow,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = cs.error,
                                contentColor = cs.onError
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("wake_permanent_stop_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.StopCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop Mic")
                        }
                    }
                }

                micServiceState.lastError?.let { fgsErr ->
                    Spacer(modifier = Modifier.height(10.dp))
                    LimitationBanner(text = fgsErr)
                }

                wakeState.limitationMessage?.let { note ->
                    Spacer(modifier = Modifier.height(10.dp))
                    LimitationBanner(text = note)
                }
            }
        }

        // 1B. Ultra-Low Latency, Soft-Voice / Whisper Boost & Universal Agent Hub
        item {
            AgentCapabilitiesHubCard(
                userSettings = userSettings,
                speechState = speechState,
                wakeState = wakeState,
                accessibilityState = accessibilityAgentState,
                shizukuPowerState = shizukuPowerState,
                indexedAppsCount = indexedAppsCount,
                indexedFilesCount = indexedFilesCount,
                lastResponseLatencyMs = lastResponseLatencyMs,
                onToggleSoftVoiceBoost = onToggleSoftVoiceBoost,
                onSelectSoftVoicePreset = onSelectSoftVoicePreset,
                onSoftVoiceGainChange = onSoftVoiceGainChange,
                onSelectMicAudioSource = onSelectMicAudioSource,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onRefreshAppIndex = onRefreshAppIndex,
                onToggleQuickExecuteSafeControls = onToggleQuickExecuteSafeControls
            )
        }

        // 2. System Power & Always-Ready Hub (Default Assistant, Battery Exempt, Boot Auto-Start, Shizuku)
        item {
            SystemPowerReadinessCard(
                permissions = permissions,
                powerState = powerState,
                shizukuState = shizukuState,
                wakeSettings = wakeSettings,
                assistantState = assistantIntegrationState,
                onSetDefaultAssistant = onSetDefaultAssistant,
                onLaunchAssistantOverlay = onLaunchAssistantOverlay,
                onAllowUnrestrictedBattery = onAllowUnrestrictedBattery,
                onToggleAutoStartOnBoot = onToggleAutoStartOnBoot,
                onAuthorizeShizuku = onAuthorizeShizuku,
                onOpenShizukuApp = onOpenShizukuApp,
                onApplyShizukuBackgroundRelief = onApplyShizukuBackgroundRelief,
                onRunShizukuAutoUnlock = onRunShizukuAutoUnlock,
                onToggleShizukuAppClose = onToggleShizukuAppClose,
                onToggleShizukuDirectCall = onToggleShizukuDirectCall
            )
        }

        // 2B. Shizuku Power Mode & Background Player Card (Official AIDL UserService, 100% Optional)
        item {
            ShizukuPowerModeCard(
                powerState = shizukuPowerState,
                permissions = permissions,
                settings = userSettings,
                isNewPipeInstalled = isNewPipeInstalled,
                onAuthorizeShizuku = onAuthorizeShizuku,
                onOpenShizukuApp = onOpenShizukuApp,
                onUnblockAllViaShizuku = onUnblockAllViaShizukuPower,
                onSelectVideoPlayer = onSelectPreferredVideoPlayer,
                onToggleKeepNewPipeAlive = onToggleKeepNewPipeAlive,
                onToggleFullPdfStorage = onToggleShizukuFullPdfStorage,
                onToggleAutoAllowNotificationListener = onToggleShizukuAutoAllowNotifListener,
                onToggleWakeScreenForOfficialYouTube = onToggleWakeScreenOfficialYouTube
            )
        }

        // 3. Acoustic Trigger (8kHz/16kHz PCM VAD) & Wake-Word Selection Card
        item {
            GlassSurfaceCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = cs.primary)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Wake Word & Acoustic VAD Trigger",
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Recognizes Hey Gamma, Hi Gamma, He Gamma & हे गामा by default without .onnx/.ppn models.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))

                // Quick phrase presets
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Hey Gamma", "Hi Gamma", "He Gamma", "हे गामा").forEach { preset ->
                        FilterChip(
                            selected = wakeSettings.wakePhrase.equals(preset, ignoreCase = true),
                            onClick = {
                                phraseInput = preset
                                onSaveWakePhrase(preset)
                            },
                            label = { Text(preset) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = phraseInput,
                        onValueChange = { phraseInput = it },
                        singleLine = true,
                        label = { Text("Custom wake phrase") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wake_phrase_input"),
                        shape = RoundedCornerShape(14.dp)
                    )
                    Button(
                        onClick = { onSaveWakePhrase(phraseInput) },
                        enabled = phraseInput.trim().length >= 3,
                        modifier = Modifier.testTag("wake_phrase_save_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Save")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                WakeToggleRow(
                    icon = Icons.Rounded.Hearing,
                    title = "Allow Bare \"Gamma\" (OFF by default)",
                    subtitle = "Triggers on single-word \"Gamma\" / \"गामा\" — keep OFF in noisy rooms to avoid false triggers.",
                    checked = wakeSettings.allowBareGamma,
                    testTag = "wake_toggle_bare_gamma",
                    onCheckedChange = onToggleBareGamma
                )

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Lightweight PCM Acoustic Trigger Sample Rate",
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = wakeSettings.vadSampleRateHz == WakeWordMatcher.SAMPLE_RATE_ULTRA_LOW_POWER_HZ,
                        onClick = { onSelectVadSampleRate(WakeWordMatcher.SAMPLE_RATE_ULTRA_LOW_POWER_HZ) },
                        label = { Text("8 kHz Ultra-Low Power") },
                        modifier = Modifier.testTag("vad_rate_8khz_chip")
                    )
                    FilterChip(
                        selected = wakeSettings.vadSampleRateHz == WakeWordMatcher.SAMPLE_RATE_STANDARD_HZ,
                        onClick = { onSelectVadSampleRate(WakeWordMatcher.SAMPLE_RATE_STANDARD_HZ) },
                        label = { Text("16 kHz High Clarity") },
                        modifier = Modifier.testTag("vad_rate_16khz_chip")
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = cs.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Wake & VAD Sensitivity", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                    }
                    Text(
                        text = "${(wakeSettings.sensitivity * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.primary
                    )
                }
                Slider(
                    value = wakeSettings.sensitivity,
                    onValueChange = onSensitivityChange,
                    valueRange = 0.30f..0.95f,
                    modifier = Modifier.testTag("wake_sensitivity_slider")
                )
            }
        }

        // 4. Bluetooth Earbuds & Microphone Selector Card
        item {
            GlassSurfaceCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.BluetoothAudio, contentDescription = null, tint = cs.primary)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Bluetooth Earbuds & Microphone",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface
                        )
                        Text(
                            text = bluetoothState.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MicrophoneSourcePreference.entries.forEach { source ->
                        FilterChip(
                            selected = wakeSettings.micSourcePreference == source,
                            onClick = { onSelectMicSource(source) },
                            label = { Text(source.label) },
                            modifier = Modifier.testTag("mic_source_${source.name.lowercase()}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                WakeToggleRow(
                    icon = Icons.Rounded.BluetoothAudio,
                    title = "Auto-Enable on Earbuds Connect",
                    subtitle = "Automatically arms Hey Gamma when your paired Bluetooth earbuds connect.",
                    checked = wakeSettings.autoEnableOnBluetoothConnect,
                    testTag = "wake_toggle_bt_auto_enable",
                    onCheckedChange = onToggleAutoEnableOnBtConnect
                )
            }
        }

        // 5. Activation Feedback & Language Selection Card
        item {
            GlassSurfaceCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Language, contentDescription = null, tint = cs.primary)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Feedback & Recognition Language",
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VoiceLanguageMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedLanguage == mode,
                            onClick = { onSelectLanguage(mode) },
                            label = { Text(mode.displayName) },
                            modifier = Modifier.testTag("wake_lang_${mode.name.lowercase()}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                WakeToggleRow(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    title = "Light Confirmation Tone",
                    subtitle = "Play a brief chime when Hey Gamma triggers.",
                    checked = wakeSettings.soundChimeEnabled,
                    testTag = "wake_toggle_chime",
                    onCheckedChange = onToggleSoundChime
                )
                Spacer(modifier = Modifier.height(10.dp))
                WakeToggleRow(
                    icon = Icons.Rounded.Vibration,
                    title = "Haptic Vibration",
                    subtitle = "Short vibration pulse on wake-word detection.",
                    checked = wakeSettings.vibrationEnabled,
                    testTag = "wake_toggle_vibration",
                    onCheckedChange = onToggleVibration
                )
                Spacer(modifier = Modifier.height(10.dp))
                WakeToggleRow(
                    icon = Icons.Rounded.RecordVoiceOver,
                    title = "Voice Confirmation",
                    subtitle = "Speak \"Yes, I'm listening.\" before capturing follow-up commands.",
                    checked = wakeSettings.voiceConfirmationEnabled,
                    testTag = "wake_toggle_voice_confirm",
                    onCheckedChange = onToggleVoiceConfirmation
                )
                Spacer(modifier = Modifier.height(10.dp))
                WakeToggleRow(
                    icon = Icons.Rounded.Visibility,
                    title = "Live Acoustic Energy Bar",
                    subtitle = "Display live PCM microphone energy inside the Control Center.",
                    checked = wakeSettings.showListeningIndicator,
                    testTag = "wake_toggle_indicator",
                    onCheckedChange = onToggleListeningIndicator
                )
            }
        }

        // 6. Battery, Thermal & Privacy Controls Card
        item {
            GlassSurfaceCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PrivacyTip, contentDescription = null, tint = EmeraldPulse)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Power, Thermal & Privacy Controls",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface
                        )
                        Text(
                            text = powerState.healthSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (powerState.shouldAutoThrottleVad) AmberNotice else cs.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                WakeToggleRow(
                    icon = Icons.Rounded.BatterySaver,
                    title = "Battery & Thermal Saver",
                    subtitle = "Locks VAD to ultra-low-power 8 kHz with longer idle spacing when battery <= 15% or device warms.",
                    checked = wakeSettings.batterySavingMode,
                    testTag = "wake_toggle_battery_saving",
                    onCheckedChange = onToggleBatterySaving
                )
                Spacer(modifier = Modifier.height(10.dp))
                WakeToggleRow(
                    icon = Icons.Rounded.CloudOff,
                    title = "Allow Network Speech Fallback (Opt-In)",
                    subtitle = "Uses Android's online SpeechRecognizer only if an offline speech pack is missing on your phone.",
                    checked = wakeSettings.allowNetworkSpeechFallback,
                    testTag = "wake_toggle_network_fallback",
                    onCheckedChange = onToggleAllowNetworkFallback
                )
                Spacer(modifier = Modifier.height(10.dp))
                WakeToggleRow(
                    icon = Icons.Rounded.History,
                    title = "Save Voice History (OFF by default)",
                    subtitle = "Keep OFF so spoken voice commands are never stored in local history.",
                    checked = wakeSettings.saveVoiceHistory,
                    testTag = "wake_toggle_save_history",
                    onCheckedChange = onToggleSaveVoiceHistory
                )
            }
        }

        // 7. Microphone Permission Card
        item {
            GlassSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = if (permissions.recordAudioGranted) EmeraldPulse else AmberNotice
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("Microphone Permission", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                            Text(
                                text = if (permissions.recordAudioGranted) {
                                    "Granted — ready for local PCM VAD & voice commands."
                                } else {
                                    "Required before BUDS AI can access your microphone."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                    StatusPill(
                        label = if (permissions.recordAudioGranted) "Granted" else "Missing",
                        icon = Icons.Rounded.Mic,
                        tint = if (permissions.recordAudioGranted) EmeraldPulse else AmberNotice
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!permissions.recordAudioGranted) {
                        Button(
                            onClick = onRequestMicPermission,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("wake_grant_mic_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Grant Microphone")
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenAppSettings,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wake_open_app_settings"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Android App Settings")
                    }
                }
            }
        }
    }
}

@Composable
private fun WakeToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val cs = MaterialTheme.colorScheme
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
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) cs.primary else cs.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
