package com.example.budsai.core.bluetooth

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.budsai.data.preferences.MicrophoneSourcePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AudioOutputRoute(val label: String) {
    BLUETOOTH_EARBUDS("Bluetooth Earbuds / Headset"),
    WIRED_HEADSET("Wired Headset"),
    PHONE_SPEAKER("Phone Speaker")
}

data class BluetoothAudioState(
    val isBluetoothSupported: Boolean = true,
    val isBluetoothEnabled: Boolean = false,
    val hasBluetoothPermission: Boolean = false,
    val isConnected: Boolean = false,
    val isScoActive: Boolean = false,
    val connectedDeviceName: String = "No Bluetooth device",
    val activeOutputRoute: AudioOutputRoute = AudioOutputRoute.PHONE_SPEAKER,
    val earbudsMicExposed: Boolean = false,
    val activeInputLabel: String = "Phone Microphone",
    val pairedAudioDevices: List<String> = emptyList(),
    val statusDetail: String = "Checking audio route..."
)

class BluetoothAudioManager(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val _state = MutableStateFlow(BluetoothAudioState())
    val state: StateFlow<BluetoothAudioState> = _state.asStateFlow()

    private var isMonitoring = false
    private var scoRequested = false
    private var wasConnected = false

    @Volatile
    var onConnectionChanged: ((connected: Boolean, deviceName: String) -> Unit)? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val previous = wasConnected
            val updated = refreshState()
            if (updated.isConnected != previous) {
                wasConnected = updated.isConnected
                if (!updated.isConnected && scoRequested) {
                    releaseBluetoothMicRouting()
                }
                onConnectionChanged?.invoke(updated.isConnected, updated.connectedDeviceName)
            }
        }
    }

    fun startMonitoring() {
        if (isMonitoring) {
            refreshState()
            return
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(AudioManager.ACTION_HEADSET_PLUG)
            addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isMonitoring = true
        }
        val initial = refreshState()
        wasConnected = initial.isConnected
    }

    fun stopMonitoring() {
        if (!isMonitoring) return
        releaseBluetoothMicRouting()
        runCatching { appContext.unregisterReceiver(receiver) }
        isMonitoring = false
    }

    fun refreshState(): BluetoothAudioState {
        val btSupported = bluetoothAdapter != null
        val btEnabled = runCatching { bluetoothAdapter?.isEnabled == true }.getOrDefault(false)
        val hasPermission = hasBluetoothConnectPermission()

        val outputDevices = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }.getOrDefault(emptyList())

        val inputDevices = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).toList()
        }.getOrDefault(emptyList())

        val btOutput = outputDevices.firstOrNull { isBluetoothAudioType(it.type) }
        val wiredOutput = outputDevices.firstOrNull { isWiredHeadsetType(it.type) }
        val btInput = inputDevices.firstOrNull { isBluetoothMicType(it.type) }
        val wiredInput = inputDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }

        val activeRoute = when {
            btOutput != null -> AudioOutputRoute.BLUETOOTH_EARBUDS
            wiredOutput != null -> AudioOutputRoute.WIRED_HEADSET
            else -> AudioOutputRoute.PHONE_SPEAKER
        }

        val pairedNames = collectBondedAudioDeviceNames(hasPermission)
        val connectedName = resolveConnectedName(btOutput, hasPermission, btEnabled)
        val isBtConnected = btOutput != null || (btEnabled && hasActiveProfileConnection(hasPermission))

        @Suppress("DEPRECATION")
        val scoLive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val comm = audioManager.communicationDevice
                comm != null && isBluetoothMicType(comm.type)
            }.getOrDefault(false)
        } else {
            runCatching { audioManager.isBluetoothScoOn }.getOrDefault(false)
        }

        val inputLabel = when {
            btInput != null -> {
                val micName = btInput.productName?.toString()?.takeIf { it.isNotBlank() }
                micName?.let { "$it (Earbuds Mic)" } ?: "Bluetooth Earbuds Mic"
            }
            wiredInput != null -> "Wired Headset Mic"
            else -> "Phone Microphone (Fallback)"
        }

        val detail = when {
            !btSupported -> "Bluetooth hardware unavailable — using ${activeRoute.label}."
            !btEnabled -> "Bluetooth is off — audio plays through ${activeRoute.label}."
            isBtConnected && btInput != null -> "Connected to $connectedName (Earbuds audio & mic ready)."
            isBtConnected -> "Connected to $connectedName (Output via earbuds; phone mic fallback active)."
            !hasPermission -> "Bluetooth on — grant Nearby Devices permission to inspect paired earbuds."
            activeRoute == AudioOutputRoute.WIRED_HEADSET -> "Wired headset connected — no Bluetooth earbuds active."
            else -> "No Bluetooth earbuds connected — using Phone Speaker & Mic."
        }

        val updated = BluetoothAudioState(
            isBluetoothSupported = btSupported,
            isBluetoothEnabled = btEnabled,
            hasBluetoothPermission = hasPermission,
            isConnected = isBtConnected,
            isScoActive = scoLive,
            connectedDeviceName = if (isBtConnected) connectedName else "No Bluetooth device",
            activeOutputRoute = activeRoute,
            earbudsMicExposed = btInput != null,
            activeInputLabel = inputLabel,
            pairedAudioDevices = pairedNames,
            statusDetail = detail
        )
        _state.value = updated
        return updated
    }

    /**
     * Routes microphone capture to connected Bluetooth earbuds using Android 12+
     * [AudioManager.setCommunicationDevice] with clean [AudioManager.startBluetoothSco] fallback
     * on older APIs, respecting manual [MicrophoneSourcePreference].
     *
     * Returns true if Bluetooth earbud mic routing was activated, false if using Phone Microphone.
     */
    @Suppress("DEPRECATION")
    fun activatePreferredMicRouting(preference: MicrophoneSourcePreference): Boolean {
        val current = refreshState()
        val shouldUseBt = shouldRouteToBluetoothMic(
            preference = preference,
            earbudsConnected = current.isConnected,
            earbudsMicExposed = current.earbudsMicExposed
        )
        if (!shouldUseBt) {
            releaseBluetoothMicRouting()
            return false
        }

        var activated = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val btComm = getPreferredBluetoothCommunicationDevice()
            if (btComm != null) {
                activated = runCatching { audioManager.setCommunicationDevice(btComm) }.getOrDefault(false)
            }
        }
        if (!activated && runCatching { audioManager.isBluetoothScoAvailableOffCall }.getOrDefault(false)) {
            activated = runCatching {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                audioManager.startBluetoothSco()
                audioManager.isBluetoothScoOn = true
                true
            }.getOrDefault(false)
        }
        scoRequested = activated
        refreshState()
        return activated
    }

    /**
     * Releases Bluetooth SCO / communication routing cleanly so A2DP hi-fi music playback resumes
     * with minimal interruption when idle or paused.
     */
    @Suppress("DEPRECATION")
    fun releaseBluetoothMicRouting() {
        scoRequested = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager.clearCommunicationDevice() }
        }
        runCatching {
            if (audioManager.isBluetoothScoOn) {
                audioManager.isBluetoothScoOn = false
                audioManager.stopBluetoothSco()
            }
            if (audioManager.mode == AudioManager.MODE_IN_COMMUNICATION) {
                audioManager.mode = AudioManager.MODE_NORMAL
            }
        }
        refreshState()
    }

    /**
     * Releases Bluetooth SCO / HFP communication routing, restores [AudioManager.MODE_NORMAL],
     * and awaits [AudioManager.OnCommunicationDeviceChangedListener] on Android 12+ (with a tight
     * 250ms max fallback) so earbuds switch back to hi-fi A2DP stereo as fast as the HAL allows.
     */
    suspend fun prepareCleanA2dpPlaybackHandoff(maxWaitMs: Long = 250L) {
        val wasScoLive = _state.value.isScoActive || scoRequested
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && wasScoLive) {
            val settled = kotlinx.coroutines.CompletableDeferred<Unit>()
            val listener = AudioManager.OnCommunicationDeviceChangedListener { device ->
                if (device == null || !isBluetoothMicType(device.type)) {
                    settled.complete(Unit)
                }
            }
            val registered = runCatching {
                audioManager.addOnCommunicationDeviceChangedListener(appContext.mainExecutor, listener)
                true
            }.getOrDefault(false)

            releaseBluetoothMicRouting()

            try {
                if (registered) {
                    val commNow = runCatching { audioManager.communicationDevice }.getOrNull()
                    if (commNow == null || !isBluetoothMicType(commNow.type)) {
                        // Already cleared synchronously; give minimal 45ms DSP settle
                        kotlinx.coroutines.delay(45L)
                    } else {
                        kotlinx.coroutines.withTimeoutOrNull(maxWaitMs.coerceIn(60L, 350L)) {
                            settled.await()
                        }
                    }
                } else if (maxWaitMs > 0L) {
                    kotlinx.coroutines.delay(maxWaitMs.coerceAtMost(250L))
                }
            } finally {
                if (registered) {
                    runCatching { audioManager.removeOnCommunicationDeviceChangedListener(listener) }
                }
            }
            return
        }

        releaseBluetoothMicRouting()
        if (wasScoLive && maxWaitMs > 0L) {
            kotlinx.coroutines.delay(maxWaitMs.coerceAtMost(250L))
        }
    }

    fun getPreferredBluetoothCommunicationDevice(): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return runCatching {
            audioManager.availableCommunicationDevices.firstOrNull { isBluetoothMicType(it.type) }
        }.getOrNull()
    }

    private fun resolveConnectedName(
        btOutput: AudioDeviceInfo?,
        hasPermission: Boolean,
        btEnabled: Boolean
    ): String {
        val productName = btOutput?.productName?.toString()?.trim()
        if (!productName.isNullOrBlank() && !productName.equals(Build.MODEL, ignoreCase = true)) {
            return productName
        }
        val adapter = bluetoothAdapter
        if (hasPermission && btEnabled && adapter != null) {
            try {
                val bonded = adapter.bondedDevices.orEmpty()
                val candidate = bonded.firstOrNull { device ->
                    !device.name.isNullOrBlank()
                }
                if (candidate != null) {
                    return candidate.name ?: "Bluetooth Audio Device"
                }
            } catch (_: SecurityException) {
                return if (btOutput != null) "Bluetooth Audio Device" else "No Bluetooth device"
            }
        }
        return if (btOutput != null) "Bluetooth Audio Device" else "No Bluetooth device"
    }

    private fun collectBondedAudioDeviceNames(hasPermission: Boolean): List<String> {
        val adapter = bluetoothAdapter ?: return emptyList()
        if (!hasPermission) return emptyList()
        return try {
            adapter.bondedDevices
                ?.mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }
                ?.distinct()
                ?.sorted()
                ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    private fun hasActiveProfileConnection(hasPermission: Boolean): Boolean {
        val adapter = bluetoothAdapter ?: return false
        if (!hasPermission) return false
        return try {
            adapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothAdapter.STATE_CONNECTED ||
                adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothAdapter.STATE_CONNECTED
        } catch (_: SecurityException) {
            false
        }
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun isBluetoothAudioType(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                return true
            }
        }
        return false
    }

    private fun isBluetoothMicType(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET) {
            return true
        }
        return false
    }

    private fun isWiredHeadsetType(type: Int): Boolean =
        type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET

    companion object {
        /**
         * Pure deterministic microphone route selector for runtime & unit tests.
         */
        fun shouldRouteToBluetoothMic(
            preference: MicrophoneSourcePreference,
            earbudsConnected: Boolean,
            earbudsMicExposed: Boolean
        ): Boolean = when (preference) {
            MicrophoneSourcePreference.PHONE_ONLY -> false
            MicrophoneSourcePreference.EARBUDS_ONLY -> earbudsConnected || earbudsMicExposed
            MicrophoneSourcePreference.AUTO_EARBUDS -> earbudsConnected && earbudsMicExposed
        }
    }
}
