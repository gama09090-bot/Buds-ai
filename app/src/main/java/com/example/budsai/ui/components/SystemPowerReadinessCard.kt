package com.example.budsai.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Assistant
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.budsai.core.permissions.PermissionSnapshot
import com.example.budsai.core.system.DevicePowerState
import com.example.budsai.core.system.ShizukuState
import com.example.budsai.core.system.ShizukuStatus
import com.example.budsai.data.preferences.WakeWordSettings
import com.example.budsai.services.AssistantIntegrationState
import com.example.ui.theme.AmberNotice
import com.example.ui.theme.EmeraldPulse

/**
 * Always-Ready System Power & Persistence Hub inside Hey Gamma Control Center:
 * - System Default Digital Assistant (`VoiceInteractionService`)
 * - Unrestricted Battery Exemption (`PowerManager.isIgnoringBatteryOptimizations`)
 * - Auto-Start on Boot (`RECEIVE_BOOT_COMPLETED` with Android 14-16 safe fallback)
 * - Optional Zero-Root Shizuku API Power Bridge
 */
@Composable
fun SystemPowerReadinessCard(
    permissions: PermissionSnapshot,
    powerState: DevicePowerState,
    shizukuState: ShizukuState,
    wakeSettings: WakeWordSettings,
    assistantState: AssistantIntegrationState = AssistantIntegrationState(),
    onSetDefaultAssistant: () -> Unit,
    onLaunchAssistantOverlay: () -> Unit = {},
    onAllowUnrestrictedBattery: () -> Unit,
    onToggleAutoStartOnBoot: (Boolean) -> Unit,
    onAuthorizeShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onApplyShizukuBackgroundRelief: () -> Unit,
    onRunShizukuAutoUnlock: () -> Unit = onApplyShizukuBackgroundRelief,
    onToggleShizukuAppClose: (Boolean) -> Unit,
    onToggleShizukuDirectCall: (Boolean) -> Unit
) {
    val cs = MaterialTheme.colorScheme

    GlassSurfaceCard(highlightAccent = permissions.isDefaultAssistant && powerState.isIgnoringBatteryOptimizations) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Bolt, contentDescription = null, tint = cs.primary)
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = "System Power & Always-Ready Setup",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface
                )
                Text(
                    text = "Lock-screen assistant, unrestricted battery, boot recovery & Shizuku",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 1. System Default Digital Assistant (VoiceInteractionService)
        val assistantActive = permissions.isDefaultAssistant || assistantState.isServiceBound
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Rounded.Assistant,
                    contentDescription = null,
                    tint = if (assistantActive) EmeraldPulse else cs.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "System Default Assistant",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface
                    )
                    Text(
                        text = if (assistantActive) {
                            "VoiceInteractionService bound — floating assistant overlay & lock-screen safe commands (Time, Battery, Media, Volume) ready."
                        } else {
                            "Set BUDS AI as Default Digital Assistant for power-button/gesture overlay & lock-screen voice commands."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    if (assistantState.invocationCount > 0) {
                        Spacer(modifier = Modifier.height(3.dp))
                        val appCtx = assistantState.activeAssistAppLabel?.let { " • Over $it" } ?: ""
                        Text(
                            text = "Last assist: ${assistantState.lastInvocationSource}$appCtx (${assistantState.invocationCount}×)",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.primary
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(
                label = when {
                    assistantState.isServiceBound -> "Bound"
                    permissions.isDefaultAssistant -> "Active"
                    else -> "Not Set"
                },
                icon = Icons.Rounded.Assistant,
                tint = if (assistantActive) EmeraldPulse else AmberNotice
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onSetDefaultAssistant,
                modifier = Modifier
                    .weight(1f)
                    .testTag("system_set_default_assistant_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (assistantActive) "Assistant Settings" else "Set BUDS AI as Default Assistant")
            }
            if (assistantState.isServiceBound) {
                Button(
                    onClick = onLaunchAssistantOverlay,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("system_test_assistant_overlay_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Test Overlay")
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
        Spacer(modifier = Modifier.height(12.dp))

        // 2. Battery Optimization Exempt ("Unrestricted Battery")
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Rounded.BatteryChargingFull,
                    contentDescription = null,
                    tint = if (powerState.isIgnoringBatteryOptimizations) EmeraldPulse else AmberNotice,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Unrestricted Battery",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface
                    )
                    Text(
                        text = if (powerState.isIgnoringBatteryOptimizations) {
                            "Exempt from Android Doze — OS will not kill Hey Gamma in the background."
                        } else {
                            "Allow Unrestricted Battery so Android Doze & OEM savers don't stop Hey Gamma."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(
                label = if (powerState.isIgnoringBatteryOptimizations) "Unrestricted" else "Optimized",
                icon = Icons.Rounded.BatteryChargingFull,
                tint = if (powerState.isIgnoringBatteryOptimizations) EmeraldPulse else AmberNotice
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = onAllowUnrestrictedBattery,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("system_unrestricted_battery_button"),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                if (powerState.isIgnoringBatteryOptimizations) {
                    "Check Battery Optimization Settings"
                } else {
                    "Allow Unrestricted Battery"
                }
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
        Spacer(modifier = Modifier.height(12.dp))

        // 3. Auto-Start on Boot (RECEIVE_BOOT_COMPLETED)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = null,
                    tint = if (wakeSettings.autoStartOnBootEnabled) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Auto-Start on Boot",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface
                    )
                    Text(
                        text = "Re-arms Hey Gamma after phone reboot (direct start when Default Assistant is active; safe 1-tap notification fallback on Android 14–16).",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = wakeSettings.autoStartOnBootEnabled,
                onCheckedChange = onToggleAutoStartOnBoot,
                modifier = Modifier.testTag("system_auto_start_boot_switch")
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
        Spacer(modifier = Modifier.height(12.dp))

        // 4. Shizuku Non-Root API Integration (Optional Power-User Bridge)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Rounded.AdminPanelSettings,
                    contentDescription = null,
                    tint = if (shizukuState.isAuthorized) EmeraldPulse else cs.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Shizuku Power Bridge (No Root)",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface
                    )
                    Text(
                        text = shizukuState.detail,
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

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (shizukuState.status) {
                ShizukuStatus.PERMISSION_REQUIRED -> {
                    Button(
                        onClick = onAuthorizeShizuku,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("shizuku_authorize_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Authorize Shizuku")
                    }
                }
                ShizukuStatus.AUTHORIZED -> {
                    Button(
                        onClick = onRunShizukuAutoUnlock,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("shizuku_auto_unlock_all_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Auto-Unlock All")
                    }
                    OutlinedButton(
                        onClick = onApplyShizukuBackgroundRelief,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("shizuku_bg_relief_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("BG AppOps Only")
                    }
                }
                ShizukuStatus.SERVICE_STOPPED, ShizukuStatus.NOT_INSTALLED -> {
                    OutlinedButton(
                        onClick = onOpenShizukuApp,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("shizuku_open_setup_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (shizukuState.isInstalled) "Start Shizuku App" else "Get Shizuku (Optional)")
                    }
                }
            }
        }

        shizukuState.lastActionMessage?.let { note ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = note,
                style = MaterialTheme.typography.labelSmall,
                color = cs.primary
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.CloseFullscreen, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text("Shizuku Voice App Close", style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                    Text(
                        "Allows \"Close <App>\" to stop non-system apps via Shizuku (falls back to Home screen otherwise).",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
            Switch(
                checked = wakeSettings.shizukuAppCloseEnabled,
                onCheckedChange = onToggleShizukuAppClose,
                enabled = shizukuState.isAuthorized,
                modifier = Modifier.testTag("shizuku_app_close_switch")
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.Call, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text("Shizuku Direct Voice Call", style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                    Text(
                        "Places numeric calls directly when authorized (uses safe Phone Dialer fallback otherwise).",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
            Switch(
                checked = wakeSettings.shizukuDirectCallEnabled,
                onCheckedChange = onToggleShizukuDirectCall,
                enabled = shizukuState.isAuthorized,
                modifier = Modifier.testTag("shizuku_direct_call_switch")
            )
        }
    }
}
