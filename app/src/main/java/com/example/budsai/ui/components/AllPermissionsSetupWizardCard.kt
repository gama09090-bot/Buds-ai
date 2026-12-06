package com.example.budsai.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Assistant
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.budsai.core.permissions.PermissionSnapshot
import com.example.budsai.core.system.ShizukuAutoUnlockReport
import com.example.budsai.core.system.ShizukuState
import com.example.budsai.core.system.ShizukuStatus
import com.example.budsai.services.AssistantIntegrationState
import com.example.ui.theme.AmberNotice
import com.example.ui.theme.EmeraldPulse

/**
 * Unified All-Permissions & Default Assistant (ROLE_ASSISTANT) Setup Wizard with optional
 * one-tap Shizuku Auto-Permission & Background Unlocker (`pm grant` / `appops` / `deviceidle`).
 *
 * Covers all 7 resilience pillars:
 * 1. Microphone (`RECORD_AUDIO`)
 * 2. Notifications (`POST_NOTIFICATIONS`)
 * 3. Notification Listener (`NotificationListenerService`)
 * 4. Bluetooth (`BLUETOOTH_CONNECT` / `BLUETOOTH_SCAN`)
 * 5. Media & Audio Routing (`MODIFY_AUDIO_SETTINGS` + system audio routing)
 * 6. Unrestricted Battery (`isIgnoringBatteryOptimizations`)
 * 7. Default Digital Assistant (`RoleManager.ROLE_ASSISTANT` / `VoiceInteractionService`)
 */
@Composable
fun AllPermissionsSetupWizardCard(
    permissions: PermissionSnapshot,
    shizukuState: ShizukuState,
    shizukuUnlockReport: ShizukuAutoUnlockReport?,
    assistantState: AssistantIntegrationState,
    onRequestCorePermissions: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onOpenMediaAudioSettings: () -> Unit,
    onRequestBatteryOptimizationExempt: () -> Unit,
    onRequestDefaultAssistantRole: () -> Unit,
    onLaunchAssistantOverlay: () -> Unit,
    onAuthorizeShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onRunShizukuAutoUnlock: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val assistantReady = permissions.isDefaultAssistant || assistantState.isServiceBound
    val completedCount = listOf(
        permissions.recordAudioGranted,
        permissions.postNotificationsGranted,
        permissions.notificationAccessEnabled,
        permissions.bluetoothConnectGranted,
        permissions.mediaAudioReady,
        permissions.batteryOptimizationExempt,
        assistantReady
    ).count { it }
    val totalCount = permissions.wizardTotalCount
    val progress by animateFloatAsState(
        targetValue = (completedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f),
        label = "wizard_readiness_progress"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("all_permissions_setup_wizard"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Overview & Progress Header Card
        GlassSurfaceCard(highlightAccent = completedCount == totalCount) {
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
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = if (completedCount == totalCount) EmeraldPulse else cs.primary,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "All-Permissions Setup Wizard",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface
                        )
                        Text(
                            text = "$completedCount of $totalCount pillars ready for hands-free voice & lock-screen assist",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(
                    label = "$completedCount/$totalCount",
                    icon = if (completedCount == totalCount) Icons.Rounded.CheckCircle else Icons.Rounded.VerifiedUser,
                    tint = if (completedCount == totalCount) EmeraldPulse else cs.primary
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .testTag("wizard_progress_bar"),
                color = if (completedCount == totalCount) EmeraldPulse else cs.primary,
                trackColor = cs.surfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onRequestCorePermissions,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("request_all_core_perms_btn"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Grant Runtime")
                }
                OutlinedButton(
                    onClick = onOpenAppSettings,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("wizard_open_app_settings_btn"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("App Settings")
                }
            }
        }

        // Optional Shizuku Auto-Permission & Background Unlocker Card
        GlassSurfaceCard(highlightAccent = shizukuState.isAuthorized) {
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
                        imageVector = Icons.Rounded.AutoFixHigh,
                        contentDescription = null,
                        tint = if (shizukuState.isAuthorized) EmeraldPulse else cs.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Shizuku Auto-Permission & BG Unlocker",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface
                        )
                        Text(
                            text = "Optional zero-root automation: runs pm grant, AppOps background allow, Doze whitelist & Notification Listener for BUDS AI.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(
                    label = shizukuState.status.label,
                    icon = Icons.Rounded.AdminPanelSettings,
                    tint = when (shizukuState.status) {
                        ShizukuStatus.AUTHORIZED -> EmeraldPulse
                        ShizukuStatus.PERMISSION_REQUIRED -> cs.primary
                        ShizukuStatus.SERVICE_STOPPED -> AmberNotice
                        ShizukuStatus.NOT_INSTALLED -> cs.onSurfaceVariant
                    }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            when (shizukuState.status) {
                ShizukuStatus.AUTHORIZED -> {
                    Button(
                        onClick = onRunShizukuAutoUnlock,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("wizard_shizuku_auto_unlock_btn"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Auto-Unlock Permissions & Background")
                    }
                }

                ShizukuStatus.PERMISSION_REQUIRED -> {
                    Button(
                        onClick = onAuthorizeShizuku,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("wizard_shizuku_authorize_btn"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Authorize Shizuku")
                    }
                }

                ShizukuStatus.SERVICE_STOPPED, ShizukuStatus.NOT_INSTALLED -> {
                    OutlinedButton(
                        onClick = onOpenShizukuApp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("wizard_shizuku_setup_btn"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(if (shizukuState.isInstalled) "Start Shizuku Service" else "Get Shizuku (Optional)")
                    }
                }
            }

            if (shizukuUnlockReport != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = cs.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wizard_shizuku_report_box")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = shizukuUnlockReport.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurface
                        )
                        shizukuUnlockReport.stepResults.forEach { (label, ok) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                    contentDescription = if (ok) "Succeeded" else "Needs manual setup",
                                    tint = if (ok) EmeraldPulse else AmberNotice,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            } else if (!shizukuState.lastActionMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = shizukuState.lastActionMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary
                )
            }
        }

        // Guided 7-Pillar Checklist Card
        GlassSurfaceCard {
            Text(
                text = "Guided Permission & System Checklist",
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface
            )
            Spacer(modifier = Modifier.height(10.dp))

            WizardChecklistRow(
                stepNumber = 1,
                icon = Icons.Rounded.Mic,
                title = "Microphone (RECORD_AUDIO)",
                subtitle = "Required for voice commands, Hey Gamma wake detection, and Voice Keyboard.",
                granted = permissions.recordAudioGranted,
                actionLabel = "Grant Mic",
                actionTag = "wizard_step_mic_btn",
                onAction = onRequestMicPermission
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = cs.outlineVariant.copy(alpha = 0.45f)
            )

            WizardChecklistRow(
                stepNumber = 2,
                icon = Icons.Rounded.NotificationsNone,
                title = "Notifications (POST_NOTIFICATIONS)",
                subtitle = "Keeps the Foreground Listening notification visible with quick Pause/Stop controls.",
                granted = permissions.postNotificationsGranted,
                actionLabel = "Allow",
                actionTag = "wizard_step_notifications_btn",
                onAction = onRequestNotificationsPermission
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = cs.outlineVariant.copy(alpha = 0.45f)
            )

            WizardChecklistRow(
                stepNumber = 3,
                icon = Icons.Rounded.NotificationsActive,
                title = "Notification Listener Access",
                subtitle = "Reads incoming WhatsApp/SMS alerts aloud and enables official RemoteInput replies.",
                granted = permissions.notificationAccessEnabled,
                actionLabel = "Enable",
                actionTag = "wizard_step_notif_listener_btn",
                onAction = onOpenNotificationListenerSettings
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = cs.outlineVariant.copy(alpha = 0.45f)
            )

            WizardChecklistRow(
                stepNumber = 4,
                icon = Icons.Rounded.Bluetooth,
                title = "Bluetooth & Earbuds (BLUETOOTH_CONNECT)",
                subtitle = "Detects connected earbuds and routes hands-free audio cleanly on Android 12+.",
                granted = permissions.bluetoothConnectGranted,
                actionLabel = "Grant BT",
                actionTag = "wizard_step_bluetooth_btn",
                onAction = onRequestBluetoothPermission
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = cs.outlineVariant.copy(alpha = 0.45f)
            )

            WizardChecklistRow(
                stepNumber = 5,
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                title = "Media & Audio Routing",
                subtitle = "AudioManager & MODIFY_AUDIO_SETTINGS routing for TTS, music control & earbuds mic.",
                granted = permissions.mediaAudioReady,
                actionLabel = "Audio Settings",
                alwaysShowAction = true,
                actionTag = "wizard_step_media_audio_btn",
                onAction = onOpenMediaAudioSettings
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = cs.outlineVariant.copy(alpha = 0.45f)
            )

            WizardChecklistRow(
                stepNumber = 6,
                icon = Icons.Rounded.BatteryChargingFull,
                title = "Unrestricted Battery (Doze Exempt)",
                subtitle = "Prevents Android Doze and OEM savers from stopping Hey Gamma in standby.",
                granted = permissions.batteryOptimizationExempt,
                actionLabel = "Exempt",
                actionTag = "wizard_step_battery_btn",
                onAction = onRequestBatteryOptimizationExempt
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = cs.outlineVariant.copy(alpha = 0.45f)
            )

            WizardChecklistRow(
                stepNumber = 7,
                icon = Icons.Rounded.Assistant,
                title = "Default Digital Assistant (ROLE_ASSISTANT)",
                subtitle = if (assistantReady) {
                    "Active — floating assistant overlay & lock-screen safe commands enabled."
                } else {
                    "Unlocks power-button/corner-swipe overlay, lock-screen voice commands & boot resilience."
                },
                granted = assistantReady,
                actionLabel = if (assistantReady) "Settings" else "Set Default",
                alwaysShowAction = true,
                actionTag = "wizard_step_assistant_role_btn",
                onAction = onRequestDefaultAssistantRole
            )

            if (assistantState.isServiceBound) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onLaunchAssistantOverlay,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("wizard_test_assistant_overlay_btn"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Assistant,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Test System Assistant Overlay")
                }
            }
        }
    }
}

@Composable
private fun WizardChecklistRow(
    stepNumber: Int,
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    actionTag: String,
    alwaysShowAction: Boolean = false,
    onAction: () -> Unit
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
                imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                contentDescription = if (granted) "$title granted" else "$title action required",
                tint = if (granted) EmeraldPulse else AmberNotice,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "$stepNumber. $title",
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
        Spacer(modifier = Modifier.width(10.dp))
        if (!granted || alwaysShowAction) {
            OutlinedButton(
                onClick = onAction,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag(actionTag),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (granted) actionLabel else actionLabel)
            }
        } else {
            Text(
                text = "Ready",
                style = MaterialTheme.typography.labelMedium,
                color = EmeraldPulse
            )
        }
    }
}
