package com.example.budsai.core.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager as SystemBluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class EarbudBondStatus {
    NONE,
    BONDING,
    BONDED
}

data class EarbudDeviceInfo(
    val address: String,
    val name: String,
    val bondStatus: EarbudBondStatus,
    val isConnected: Boolean,
    val isLikelyAudioDevice: Boolean,
    val rssi: Int? = null
)

data class EarbudsBluetoothState(
    val isBluetoothSupported: Boolean = true,
    val isBluetoothEnabled: Boolean = false,
    val hasConnectPermission: Boolean = false,
    val hasScanPermission: Boolean = false,
    val isDiscovering: Boolean = false,
    val connectedEarbuds: List<EarbudDeviceInfo> = emptyList(),
    val pairedEarbuds: List<EarbudDeviceInfo> = emptyList(),
    val discoveredDevices: List<EarbudDeviceInfo> = emptyList(),
    val statusMessage: String = "Ready to inspect Bluetooth earbuds",
    val lastError: String? = null
)

/**
 * Manages Bluetooth earbuds discovery, pairing, and A2DP/Headset profile connection tracking
 * directly through the device's [BluetoothAdapter] using official Android APIs.
 */
class BluetoothManager(context: Context) {

    private val appContext = context.applicationContext
    private val systemBluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? SystemBluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = systemBluetoothManager?.adapter
    private val mainHandler = Handler(Looper.getMainLooper())

    private var a2dpProxy: BluetoothA2dp? = null
    private var headsetProxy: BluetoothHeadset? = null
    private var isRegistered = false
    private var autoStopRunnable: Runnable? = null

    private val discoveredMap = LinkedHashMap<String, EarbudDeviceInfo>()

    private val _state = MutableStateFlow(EarbudsBluetoothState())
    val state: StateFlow<EarbudsBluetoothState> = _state.asStateFlow()

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            when (profile) {
                BluetoothProfile.A2DP -> a2dpProxy = proxy as? BluetoothA2dp
                BluetoothProfile.HEADSET -> headsetProxy = proxy as? BluetoothHeadset
            }
            refresh()
        }

        override fun onServiceDisconnected(profile: Int) {
            when (profile) {
                BluetoothProfile.A2DP -> a2dpProxy = null
                BluetoothProfile.HEADSET -> headsetProxy = null
            }
            refresh()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED,
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothDevice.ACTION_ACL_CONNECTED,
                BluetoothDevice.ACTION_ACL_DISCONNECTED,
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    refresh()
                }

                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    _state.value = _state.value.copy(
                        isDiscovering = true,
                        lastError = null,
                        statusMessage = "Scanning for nearby Bluetooth earbuds..."
                    )
                }

                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    cancelAutoStopTimer()
                    val count = discoveredMap.size
                    _state.value = _state.value.copy(
                        isDiscovering = false,
                        statusMessage = if (count > 0) {
                            "Found $count nearby Bluetooth device(s)."
                        } else {
                            "Scan finished — put your earbuds in pairing mode to discover them."
                        }
                    )
                }

                BluetoothDevice.ACTION_FOUND -> {
                    if (!hasConnectPermission()) return
                    val device = extractBluetoothDevice(intent) ?: return
                    val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
                        .takeIf { it != Short.MIN_VALUE }
                        ?.toInt()
                    val info = toDeviceInfo(device, connectedAddresses = currentConnectedAddresses(), rssi = rssi)
                    if (info != null) {
                        discoveredMap[info.address] = info
                        emitDiscoveredSnapshot()
                    }
                }
            }
        }
    }

    fun start() {
        val adapter = bluetoothAdapter
        if (!isRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            }
            runCatching {
                ContextCompat.registerReceiver(
                    appContext,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED
                )
                isRegistered = true
            }
        }

        if (adapter != null && hasConnectPermission()) {
            runCatching {
                if (a2dpProxy == null) adapter.getProfileProxy(appContext, profileListener, BluetoothProfile.A2DP)
                if (headsetProxy == null) adapter.getProfileProxy(appContext, profileListener, BluetoothProfile.HEADSET)
            }
        }
        refresh()
    }

    fun stop() {
        stopDiscovery()
        if (isRegistered) {
            runCatching { appContext.unregisterReceiver(receiver) }
            isRegistered = false
        }
        val adapter = bluetoothAdapter
        if (adapter != null) {
            a2dpProxy?.let { runCatching { adapter.closeProfileProxy(BluetoothProfile.A2DP, it) } }
            headsetProxy?.let { runCatching { adapter.closeProfileProxy(BluetoothProfile.HEADSET, it) } }
        }
        a2dpProxy = null
        headsetProxy = null
    }

    @SuppressLint("MissingPermission")
    fun refresh(): EarbudsBluetoothState {
        val adapter = bluetoothAdapter
        val supported = adapter != null
        val enabled = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
        val connectPerm = hasConnectPermission()
        val scanPerm = hasScanPermission()

        if (!supported) {
            return updateAndReturn(
                EarbudsBluetoothState(
                    isBluetoothSupported = false,
                    isBluetoothEnabled = false,
                    hasConnectPermission = connectPerm,
                    hasScanPermission = scanPerm,
                    statusMessage = "Bluetooth adapter is not available on this device."
                )
            )
        }

        if (!enabled) {
            discoveredMap.clear()
            return updateAndReturn(
                EarbudsBluetoothState(
                    isBluetoothSupported = true,
                    isBluetoothEnabled = false,
                    hasConnectPermission = connectPerm,
                    hasScanPermission = scanPerm,
                    statusMessage = "Bluetooth is turned off. Enable Bluetooth to discover or connect earbuds."
                )
            )
        }

        if (!connectPerm) {
            return updateAndReturn(
                EarbudsBluetoothState(
                    isBluetoothSupported = true,
                    isBluetoothEnabled = true,
                    hasConnectPermission = false,
                    hasScanPermission = scanPerm,
                    statusMessage = "Grant Nearby Devices (Bluetooth) permission to list paired earbuds and scan."
                )
            )
        }

        val connectedDevices = collectConnectedDevices()
        val connectedAddresses = connectedDevices.map { it.address }.toSet()

        val pairedDevices = runCatching {
            adapter.bondedDevices
                .orEmpty()
                .mapNotNull { device -> toDeviceInfo(device, connectedAddresses) }
                .sortedWith(
                    compareByDescending<EarbudDeviceInfo> { it.isConnected }
                        .thenByDescending { it.isLikelyAudioDevice }
                        .thenBy { it.name.lowercase() }
                )
        }.getOrDefault(emptyList())

        val connectedSorted = connectedDevices.sortedBy { it.name.lowercase() }
        val isDiscovering = runCatching { adapter.isDiscovering }.getOrDefault(false)

        val message = when {
            isDiscovering -> "Scanning for nearby Bluetooth earbuds..."
            connectedSorted.isNotEmpty() -> "Connected: ${connectedSorted.joinToString(", ") { it.name }}"
            pairedDevices.isNotEmpty() -> "${pairedDevices.size} paired Bluetooth device(s) available."
            else -> "No paired earbuds yet — tap Scan to discover earbuds in pairing mode."
        }

        return updateAndReturn(
            _state.value.copy(
                isBluetoothSupported = true,
                isBluetoothEnabled = true,
                hasConnectPermission = true,
                hasScanPermission = scanPerm,
                isDiscovering = isDiscovering,
                connectedEarbuds = connectedSorted,
                pairedEarbuds = pairedDevices,
                discoveredDevices = sortDiscovered(discoveredMap.values.toList()),
                statusMessage = message,
                lastError = null
            )
        )
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Boolean {
        val adapter = bluetoothAdapter
        if (adapter == null) {
            _state.value = _state.value.copy(lastError = "No Bluetooth hardware available.")
            return false
        }
        if (!adapter.isEnabled) {
            _state.value = _state.value.copy(
                isBluetoothEnabled = false,
                lastError = "Turn on Bluetooth first before scanning for earbuds."
            )
            return false
        }
        if (!hasScanPermission() || !hasConnectPermission()) {
            _state.value = _state.value.copy(
                hasScanPermission = hasScanPermission(),
                hasConnectPermission = hasConnectPermission(),
                lastError = "Bluetooth Scan & Connect permissions are required to discover earbuds."
            )
            return false
        }

        if (!isRegistered) start()
        discoveredMap.clear()

        runCatching {
            if (adapter.isDiscovering) adapter.cancelDiscovery()
        }

        val started = runCatching { adapter.startDiscovery() }.getOrDefault(false)
        if (started) {
            _state.value = _state.value.copy(
                isDiscovering = true,
                discoveredDevices = emptyList(),
                lastError = null,
                statusMessage = "Scanning for nearby Bluetooth earbuds (12s window)..."
            )
            scheduleAutoStopTimer()
        } else {
            _state.value = _state.value.copy(
                isDiscovering = false,
                lastError = "Could not start Bluetooth discovery. Ensure Bluetooth is on and retry."
            )
        }
        return started
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        cancelAutoStopTimer()
        val adapter = bluetoothAdapter ?: return
        if (hasScanPermission()) {
            runCatching {
                if (adapter.isDiscovering) adapter.cancelDiscovery()
            }
        }
        _state.value = _state.value.copy(isDiscovering = false)
    }

    /**
     * Initiates standard Android Bluetooth bonding (pairing) with a discovered device address.
     * For already-paired earbuds, Android reserves programmatic A2DP profile switching for system UI,
     * so callers can direct the user to system Bluetooth settings for one-tap audio reconnect.
     */
    @SuppressLint("MissingPermission")
    fun pairDevice(address: String): Pair<Boolean, String> {
        val adapter = bluetoothAdapter
            ?: return false to "Bluetooth adapter unavailable."
        if (!hasConnectPermission()) {
            return false to "Grant Bluetooth Connect permission first."
        }
        stopDiscovery()
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull()
            ?: return false to "Invalid Bluetooth device address."

        return when (device.bondState) {
            BluetoothDevice.BOND_BONDED -> {
                true to "${device.name ?: address} is already paired. Tap Connect in Android Bluetooth settings if not active."
            }
            BluetoothDevice.BOND_BONDING -> {
                true to "Pairing already in progress with ${device.name ?: address}."
            }
            else -> {
                val started = runCatching { device.createBond() }.getOrDefault(false)
                if (started) {
                    _state.value = _state.value.copy(
                        statusMessage = "Pairing requested for ${device.name ?: address}..."
                    )
                    true to "Confirm the Android pairing prompt for ${device.name ?: address}."
                } else {
                    false to "Could not initiate pairing with ${device.name ?: address}."
                }
            }
        }
    }

    fun createBluetoothSettingsIntent(): Intent =
        Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    private fun collectConnectedDevices(): List<EarbudDeviceInfo> {
        if (!hasConnectPermission()) return emptyList()
        val combined = LinkedHashMap<String, EarbudDeviceInfo>()
        val proxies = listOfNotNull(a2dpProxy, headsetProxy)
        for (proxy in proxies) {
            val devices = runCatching { proxy.connectedDevices }.getOrDefault(emptyList())
            for (device in devices) {
                toDeviceInfo(device, connectedAddresses = setOf(device.address))?.let {
                    combined[it.address] = it
                }
            }
        }
        return combined.values.toList()
    }

    private fun currentConnectedAddresses(): Set<String> =
        collectConnectedDevices().map { it.address }.toSet()

    @SuppressLint("MissingPermission")
    private fun toDeviceInfo(
        device: BluetoothDevice,
        connectedAddresses: Set<String>,
        rssi: Int? = null
    ): EarbudDeviceInfo? {
        val address = device.address ?: return null
        val name = runCatching { device.name }.getOrNull()?.trim().takeIf { !it.isNullOrBlank() }
            ?: "Unknown Bluetooth Device"
        val majorClass = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull() ?: -1
        val deviceClass = runCatching { device.bluetoothClass?.deviceClass }.getOrNull() ?: -1
        val bondStatus = when (runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE)) {
            BluetoothDevice.BOND_BONDED -> EarbudBondStatus.BONDED
            BluetoothDevice.BOND_BONDING -> EarbudBondStatus.BONDING
            else -> EarbudBondStatus.NONE
        }
        return EarbudDeviceInfo(
            address = address,
            name = name,
            bondStatus = bondStatus,
            isConnected = address in connectedAddresses,
            isLikelyAudioDevice = isAudioDeviceClass(majorClass, deviceClass, name),
            rssi = rssi
        )
    }

    private fun emitDiscoveredSnapshot() {
        _state.value = _state.value.copy(
            discoveredDevices = sortDiscovered(discoveredMap.values.toList())
        )
    }

    private fun scheduleAutoStopTimer() {
        cancelAutoStopTimer()
        val runnable = Runnable { stopDiscovery() }
        autoStopRunnable = runnable
        mainHandler.postDelayed(runnable, DISCOVERY_TIMEOUT_MS)
    }

    private fun cancelAutoStopTimer() {
        autoStopRunnable?.let { mainHandler.removeCallbacks(it) }
        autoStopRunnable = null
    }

    private fun updateAndReturn(next: EarbudsBluetoothState): EarbudsBluetoothState {
        _state.value = next
        return next
    }

    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    companion object {
        private const val DISCOVERY_TIMEOUT_MS = 12_000L

        private val AUDIO_NAME_HINTS = listOf(
            "buds", "pods", "airpods", "earbud", "headset", "headphone",
            "tws", "audio", "boat", "oneplus", "realme", "sony", "jbl",
            "bose", "sennheiser", "nothing", "beats", "anker", "soundcore"
        )

        fun isAudioDeviceClass(majorClass: Int, deviceClass: Int, deviceName: String): Boolean {
            if (majorClass == BluetoothClass.Device.Major.AUDIO_VIDEO) return true
            if (deviceClass == BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET ||
                deviceClass == BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES ||
                deviceClass == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE ||
                deviceClass == BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO
            ) {
                return true
            }
            val lower = deviceName.lowercase()
            return AUDIO_NAME_HINTS.any { lower.contains(it) }
        }

        fun sortDiscovered(devices: List<EarbudDeviceInfo>): List<EarbudDeviceInfo> {
            return devices
                .distinctBy { it.address }
                .sortedWith(
                    compareByDescending<EarbudDeviceInfo> { it.isLikelyAudioDevice }
                        .thenByDescending { it.rssi ?: Int.MIN_VALUE }
                        .thenBy { it.name.lowercase() }
                )
        }
    }
}
