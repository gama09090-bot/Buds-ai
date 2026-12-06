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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SettingsBluetooth
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SpeakerPhone
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.budsai.core.bluetooth.AudioOutputRoute
import com.example.budsai.core.bluetooth.BluetoothAudioState
import com.example.budsai.core.bluetooth.EarbudBondStatus
import com.example.budsai.core.bluetooth.EarbudDeviceInfo
import com.example.budsai.core.bluetooth.EarbudsBluetoothState
import com.example.budsai.ui.components.GlassSurfaceCard
import com.example.budsai.ui.components.LimitationBanner
import com.example.budsai.ui.components.StatusPill
import com.example.ui.theme.AmberNotice
import com.example.ui.theme.EmeraldPulse

@Composable
fun BluetoothScreen(
    earbudsState: EarbudsBluetoothState,
    audioState: BluetoothAudioState,
    onNavigateBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleDiscovery: () -> Unit,
    onRequestPermissions: () -> Unit,
    onPairDevice: (String) -> Unit,
    onOpenBluetoothSettings: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val permissionsReady = earbudsState.hasConnectPermission && earbudsState.hasScanPermission

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("bluetooth_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Top Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("bluetooth_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to dashboard"
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Column {
                        Text(
                            text = "Bluetooth & Earbuds",
                            style = MaterialTheme.typography.headlineSmall,
                            color = cs.onBackground
                        )
                        Text(
                            text = "Live BluetoothAdapter discovery & audio routing",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("bluetooth_refresh_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Bluetooth state")
                }
            }
        }

        // Adapter Status & Active Audio Routing Hero Card
        item {
            GlassSurfaceCard(highlightAccent = audioState.isConnected || earbudsState.isDiscovering) {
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
                            imageVector = when {
                                !earbudsState.isBluetoothEnabled -> Icons.Rounded.BluetoothDisabled
                                earbudsState.isDiscovering -> Icons.AutoMirrored.Rounded.BluetoothSearching
                                audioState.isConnected -> Icons.Rounded.BluetoothAudio
                                else -> Icons.Rounded.Bluetooth
                            },
                            contentDescription = "Bluetooth connection status",
                            tint = when {
                                !earbudsState.isBluetoothEnabled -> AmberNotice
                                audioState.isConnected -> EmeraldPulse
                                else -> cs.primary
                            },
                            modifier = Modifier.size(30.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            val activeTitle = earbudsState.connectedEarbuds.firstOrNull()?.name
                                ?: if (audioState.isConnected) audioState.connectedDeviceName else "No Earbuds Connected"
                            Text(
                                text = activeTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface
                            )
                            Text(
                                text = earbudsState.lastError ?: earbudsState.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (earbudsState.lastError != null) cs.error else cs.onSurfaceVariant
                            )
                        }
                    }

                    val badgeLabel = when {
                        !earbudsState.isBluetoothSupported -> "Unsupported"
                        !earbudsState.isBluetoothEnabled -> "BT Off"
                        !permissionsReady -> "Needs Perm"
                        audioState.isConnected -> "Connected"
                        else -> "Ready"
                    }
                    val badgeTint = when {
                        !earbudsState.isBluetoothSupported || !earbudsState.isBluetoothEnabled || !permissionsReady -> AmberNotice
                        audioState.isConnected -> EmeraldPulse
                        else -> cs.primary
                    }
                    StatusPill(
                        label = badgeLabel,
                        icon = Icons.Rounded.Bluetooth,
                        tint = badgeTint
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Real Audio Output & Mic Input Telemetry
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusPill(
                        label = "Out: ${audioState.activeOutputRoute.label}",
                        icon = when (audioState.activeOutputRoute) {
                            AudioOutputRoute.BLUETOOTH_EARBUDS -> Icons.Rounded.BluetoothAudio
                            AudioOutputRoute.WIRED_HEADSET -> Icons.Rounded.Headphones
                            AudioOutputRoute.PHONE_SPEAKER -> Icons.Rounded.SpeakerPhone
                        },
                        tint = if (audioState.isConnected) EmeraldPulse else cs.onSurfaceVariant
                    )
                    StatusPill(
                        label = "Mic: ${audioState.activeInputLabel}",
                        icon = Icons.Rounded.Mic,
                        tint = if (audioState.earbudsMicExposed) cs.primary else cs.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (!permissionsReady) {
                    Button(
                        onClick = onRequestPermissions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bt_screen_grant_permissions"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Grant Bluetooth Scan & Connect Permissions")
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onToggleDiscovery,
                        enabled = earbudsState.isBluetoothSupported,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bt_screen_scan_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (earbudsState.isDiscovering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = cs.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Stop Scan")
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.BluetoothSearching,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan Nearby Earbuds")
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenBluetoothSettings,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bt_screen_settings_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SettingsBluetooth,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("BT Settings")
                    }
                }
            }
        }

        // Nearby Discoverable Earbuds & Devices Section
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Nearby Discoverable Devices (${earbudsState.discoveredDevices.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onBackground
                )
                if (earbudsState.isDiscovering) {
                    Text(
                        text = "12s scan active",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.primary
                    )
                }
            }
        }

        if (earbudsState.discoveredDevices.isEmpty()) {
            item {
                GlassSurfaceCard {
                    Text(
                        text = if (earbudsState.isDiscovering) {
                            "Listening for nearby Bluetooth devices... Put your earbuds case in pairing mode so Android's BluetoothAdapter can detect them."
                        } else {
                            "No nearby devices discovered yet. Put your earbuds into pairing mode and tap \"Scan Nearby Earbuds\"."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        } else {
            items(earbudsState.discoveredDevices, key = { "disc_${it.address}" }) { device ->
                DiscoveredEarbudRowCard(
                    device = device,
                    onPair = { onPairDevice(device.address) }
                )
            }
        }

        // Paired Earbuds & Audio Devices Section
        item {
            Text(
                text = "Paired Bluetooth Devices (${earbudsState.pairedEarbuds.size})",
                style = MaterialTheme.typography.titleMedium,
                color = cs.onBackground
            )
        }

        if (earbudsState.pairedEarbuds.isEmpty()) {
            item {
                GlassSurfaceCard {
                    Text(
                        text = if (permissionsReady) {
                            "No paired Bluetooth earbuds found on this device yet."
                        } else {
                            "Grant Nearby Devices (Bluetooth) permission to display paired earbuds."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        } else {
            items(earbudsState.pairedEarbuds, key = { "paired_${it.address}" }) { device ->
                PairedEarbudRowCard(
                    device = device,
                    onOpenBluetoothSettings = onOpenBluetoothSettings
                )
            }
        }

        // Honest Android Bluetooth Capability Note
        item {
            LimitationBanner(
                text = "Android routes active A2DP audio and headset microphone connections automatically when earbuds connect. If your earbuds disconnect, BUDS AI falls back cleanly to the phone microphone and speaker. Custom earbud touch-gesture remapping varies by OEM hardware and is not assumed."
            )
        }
    }
}

@Composable
private fun DiscoveredEarbudRowCard(
    device: EarbudDeviceInfo,
    onPair: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    GlassSurfaceCard(highlightAccent = device.isLikelyAudioDevice) {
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
                    imageVector = if (device.isLikelyAudioDevice) Icons.Rounded.Headphones else Icons.Rounded.Bluetooth,
                    contentDescription = null,
                    tint = if (device.isLikelyAudioDevice) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = device.address,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = cs.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (device.isLikelyAudioDevice) "Audio / Earbuds" else "Bluetooth Device",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (device.isLikelyAudioDevice) EmeraldPulse else cs.onSurfaceVariant
                        )
                        device.rssi?.let { rssi ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.SignalCellularAlt,
                                    contentDescription = "Signal strength",
                                    tint = if (rssi >= -65) EmeraldPulse else AmberNotice,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = "$rssi dBm",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = onPair,
                modifier = Modifier.testTag("bt_screen_pair_${device.address}"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    when (device.bondStatus) {
                        EarbudBondStatus.BONDED -> "Paired"
                        EarbudBondStatus.BONDING -> "Pairing..."
                        EarbudBondStatus.NONE -> "Pair"
                    }
                )
            }
        }
    }
}

@Composable
private fun PairedEarbudRowCard(
    device: EarbudDeviceInfo,
    onOpenBluetoothSettings: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    GlassSurfaceCard(highlightAccent = device.isConnected) {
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
                    imageVector = if (device.isConnected) Icons.Rounded.BluetoothAudio else Icons.Rounded.Headphones,
                    contentDescription = null,
                    tint = if (device.isConnected) EmeraldPulse else cs.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (device.isLikelyAudioDevice) "Audio / Earbuds • ${device.address}" else device.address,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (device.isConnected) {
                StatusPill(
                    label = "Connected",
                    icon = Icons.Rounded.CheckCircle,
                    tint = EmeraldPulse
                )
            } else {
                OutlinedButton(
                    onClick = onOpenBluetoothSettings,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Connect")
                }
            }
        }
    }
}
