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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import com.example.budsai.core.permissions.PermissionSnapshot
import com.example.budsai.core.system.ShizukuConnectionState
import com.example.budsai.core.system.ShizukuPowerState
import com.example.budsai.data.preferences.PreferredVideoPlayer
import com.example.budsai.data.preferences.UserSettings
import com.example.ui.theme.AmberNotice
import com.example.ui.theme.EmeraldPulse

/**
 * Clean Material 3 Shizuku Power Mode card inside the Hey Gamma Control Center.
 * Uses official Shizuku.bindUserService (zero reflection, strictly whitelisted commands) and stays
 * 100% optional when Shizuku is not installed or not running.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShizukuPowerModeCard(
    powerState: ShizukuPowerState,
    permissions: PermissionSnapshot,
    settings: UserSettings,
    isNewPipeInstalled: Boolean,
    onAuthorizeShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onUnblockAllViaShizuku: () -> Unit,
    onSelectVideoPlayer: (PreferredVideoPlayer) -> Unit,
    onToggleKeepNewPipeAlive: (Boolean) -> Unit,
    onToggleFullPdfStorage: (Boolean) -> Unit,
    onToggleAutoAllowNotificationListener: (Boolean) -> Unit,
    onToggleWakeScreenForOfficialYouTube: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val isConnected = powerState.connectionState == ShizukuConnectionState.CONNECTED

    GlassSurfaceCard(
        highlightAccent = isConnected,
        modifier = modifier.testTag("shizuku_power_mode_card")
    ) {
        // Title & Reactive Connection Badge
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
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = if (isConnected) EmeraldPulse else cs.primary,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Shizuku Power Mode (Optional)",
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface
                    )
                    Text(
                        text = powerState.statusDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(
                label = when (powerState.connectionState) {
                    ShizukuConnectionState.CONNECTED -> "Connected"
                    ShizukuConnectionState.PERMISSION_REQUIRED -> "Authorize"
                    ShizukuConnectionState.SERVICE_NOT_RUNNING -> "Stopped"
                    ShizukuConnectionState.NOT_INSTALLED -> "Optional"
                },
                icon = if (isConnected) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                tint = when (powerState.connectionState) {
                    ShizukuConnectionState.CONNECTED -> EmeraldPulse
                    ShizukuConnectionState.PERMISSION_REQUIRED -> cs.primary
                    else -> AmberNotice
                }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Live Green Checkmark Chips for Permissions & Background Readiness
        val caps = powerState.capabilities
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val micOk = permissions.recordAudioGranted || caps.micGranted
            val notifOk = permissions.postNotificationsGranted || caps.notificationsGranted
            val dozeOk = permissions.batteryOptimizationExempt || caps.dozeExempt
            val bgLaunchOk = isConnected || caps.backgroundLaunchReady
            val pdfOk = caps.pdfStorageUnlocked || settings.studyFolderUris.isNotEmpty()

            StatusPill(
                label = "Mic",
                icon = Icons.Rounded.Mic,
                tint = if (micOk) EmeraldPulse else AmberNotice
            )
            StatusPill(
                label = "Notifications",
                icon = Icons.Rounded.NotificationsActive,
                tint = if (notifOk) EmeraldPulse else AmberNotice
            )
            StatusPill(
                label = "Doze Exempt",
                icon = Icons.Rounded.BatteryChargingFull,
                tint = if (dozeOk) EmeraldPulse else AmberNotice
            )
            StatusPill(
                label = "BG Launch",
                icon = Icons.Rounded.RocketLaunch,
                tint = if (bgLaunchOk) EmeraldPulse else cs.onSurfaceVariant
            )
            StatusPill(
                label = "PDF Storage",
                icon = Icons.Rounded.FolderShared,
                tint = if (pdfOk) EmeraldPulse else cs.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Primary Connection / One-Tap Unblock Action Button
        when (powerState.connectionState) {
            ShizukuConnectionState.CONNECTED -> {
                Button(
                    onClick = onUnblockAllViaShizuku,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("shizuku_unblock_all_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Unblock All Permissions & Background")
                }
            }

            ShizukuConnectionState.PERMISSION_REQUIRED -> {
                Button(
                    onClick = onAuthorizeShizuku,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("shizuku_power_authorize_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Authorize Shizuku Power Mode")
                }
            }

            ShizukuConnectionState.SERVICE_NOT_RUNNING,
            ShizukuConnectionState.NOT_INSTALLED -> {
                OutlinedButton(
                    onClick = onOpenShizukuApp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("shizuku_power_open_app_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (powerState.connectionState == ShizukuConnectionState.SERVICE_NOT_RUNNING) {
                            "Start Shizuku Service"
                        } else {
                            "Install / Learn About Shizuku (Optional)"
                        }
                    )
                }
            }
        }

        powerState.lastActionSummary?.takeIf { it.isNotBlank() }?.let { summary ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = summary,
                style = MaterialTheme.typography.labelSmall,
                color = if (isConnected) EmeraldPulse else AmberNotice
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Preferred Background Video Player Segmented Selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Preferred Background Player",
                style = MaterialTheme.typography.titleSmall,
                color = cs.onSurface
            )
            Text(
                text = if (isNewPipeInstalled) "NewPipe Ready" else "YouTube Ready",
                style = MaterialTheme.typography.labelSmall,
                color = if (isNewPipeInstalled) EmeraldPulse else cs.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PreferredVideoPlayer.entries.forEach { player ->
                FilterChip(
                    selected = settings.preferredVideoPlayer == player,
                    onClick = { onSelectVideoPlayer(player) },
                    label = { Text(player.label) },
                    modifier = Modifier.testTag("video_player_chip_${player.name.lowercase()}")
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Tip: In NewPipe → Settings → Video & Audio → Preferred 'open' action → choose 'Background player' for pure screen-off playback.",
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Shizuku Power Toggles
        PowerToggleRow(
            icon = Icons.Rounded.PlayCircle,
            title = "Keep NewPipe Alive in Background",
            subtitle = "Whitelists NewPipe from Doze so screen-off music does not get killed.",
            checked = settings.keepNewPipeAlive,
            testTag = "shizuku_toggle_keep_newpipe",
            onCheckedChange = onToggleKeepNewPipeAlive
        )
        Spacer(modifier = Modifier.height(8.dp))
        PowerToggleRow(
            icon = Icons.Rounded.FolderShared,
            title = "Full PDF Storage via Shizuku",
            subtitle = "Optional: Grants MANAGE_EXTERNAL_STORAGE via Shizuku to scan Downloads & WhatsApp PDFs directly.",
            checked = settings.shizukuFullPdfStorage,
            testTag = "shizuku_toggle_full_pdf_storage",
            onCheckedChange = onToggleFullPdfStorage
        )
        Spacer(modifier = Modifier.height(8.dp))
        PowerToggleRow(
            icon = Icons.Rounded.NotificationsActive,
            title = "Auto-Allow Notification Reader",
            subtitle = "Includes BUDS AI Notification Listener in the one-tap Shizuku unblock pass.",
            checked = settings.shizukuAutoAllowNotificationListener,
            testTag = "shizuku_toggle_auto_notif_listener",
            onCheckedChange = onToggleAutoAllowNotificationListener
        )
        Spacer(modifier = Modifier.height(8.dp))
        PowerToggleRow(
            icon = Icons.Rounded.ScreenLockPortrait,
            title = "Wake Screen for Official YouTube (OFF by default)",
            subtitle = "Free official YouTube pauses playback if screen stays locked. Leave OFF if using NewPipe or YouTube Premium.",
            checked = settings.wakeScreenForOfficialYouTube,
            testTag = "shizuku_toggle_wake_screen_youtube",
            onCheckedChange = onToggleWakeScreenForOfficialYouTube
        )
    }
}

@Composable
private fun PowerToggleRow(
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
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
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
