package com.example.budsai.core.system

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DevicePowerState(
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val isPowerSaveMode: Boolean = false,
    val isIgnoringBatteryOptimizations: Boolean = false,
    val thermalStatus: Int = 0,
    val isThermalThrottled: Boolean = false,
    val isLowBattery: Boolean = false
) {
    val shouldAutoThrottleVad: Boolean
        get() = isLowBattery || isPowerSaveMode || isThermalThrottled

    val healthSummary: String
        get() = when {
            isThermalThrottled -> "Device warm — auto-switched acoustic trigger to ultra-low-power 8 kHz mode."
            isLowBattery -> "Battery low ($batteryPercent%) — auto-engaged 8 kHz Battery Saver listening."
            isPowerSaveMode -> "Android Battery Saver active — using ultra-low-power 8 kHz acoustic trigger."
            else -> "Battery $batteryPercent%${if (isCharging) " (Charging)" else ""} • Normal temperature"
        }
}

/**
 * Monitors real battery level, Android Power Save mode, thermal status (API 29+),
 * and Unrestricted Battery exemption (`PowerManager.isIgnoringBatteryOptimizations`).
 */
class DevicePowerMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager

    private val _state = MutableStateFlow(DevicePowerState())
    val state: StateFlow<DevicePowerState> = _state.asStateFlow()

    private var monitoring = false

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refresh(intent)
        }
    }

    fun startMonitoring() {
        if (!monitoring) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            runCatching {
                ContextCompat.registerReceiver(
                    appContext,
                    powerReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                monitoring = true
            }
        }
        refresh()
    }

    fun stopMonitoring() {
        if (!monitoring) return
        runCatching { appContext.unregisterReceiver(powerReceiver) }
        monitoring = false
    }

    fun refresh(batteryIntent: Intent? = null): DevicePowerState {
        val sticky = batteryIntent ?: runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val pct = if (level >= 0) ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100) else _state.value.batteryPercent
        val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val powerSave = runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false)
        val unrestricted = isIgnoringBatteryOptimizations()
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { powerManager?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE }
                .getOrDefault(0)
        } else {
            0
        }

        val updated = evaluateHealth(
            batteryPercent = pct,
            isCharging = charging,
            isPowerSaveMode = powerSave,
            isIgnoringBatteryOptimizations = unrestricted,
            thermalStatus = thermal
        )
        _state.value = updated
        return updated
    }

    fun isIgnoringBatteryOptimizations(): Boolean {
        return runCatching {
            powerManager?.isIgnoringBatteryOptimizations(appContext.packageName) == true
        }.getOrDefault(false)
    }

    /**
     * Creates an Intent requesting "Unrestricted Battery" for BUDS AI with automatic fallback
     * to the Battery Optimization Settings list or App Details screen if blocked by OEM.
     */
    @SuppressLint("BatteryLife")
    fun createUnrestrictedBatteryIntent(): Intent {
        val directRequest = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${appContext.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        if (directRequest.resolveActivity(appContext.packageManager) != null) {
            return directRequest
        }

        val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (listIntent.resolveActivity(appContext.packageManager) != null) {
            return listIntent
        }

        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", appContext.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    companion object {
        const val LOW_BATTERY_THRESHOLD_PERCENT = 15
        const val THERMAL_MODERATE_LEVEL = 2 // PowerManager.THERMAL_STATUS_MODERATE

        /**
         * Pure deterministic power/thermal evaluator for unit tests & runtime monitoring.
         */
        fun evaluateHealth(
            batteryPercent: Int,
            isCharging: Boolean,
            isPowerSaveMode: Boolean,
            isIgnoringBatteryOptimizations: Boolean,
            thermalStatus: Int
        ): DevicePowerState {
            val clampedPct = batteryPercent.coerceIn(0, 100)
            val lowBattery = !isCharging && clampedPct <= LOW_BATTERY_THRESHOLD_PERCENT
            val thermalThrottled = thermalStatus >= THERMAL_MODERATE_LEVEL
            return DevicePowerState(
                batteryPercent = clampedPct,
                isCharging = isCharging,
                isPowerSaveMode = isPowerSaveMode,
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                thermalStatus = thermalStatus,
                isThermalThrottled = thermalThrottled,
                isLowBattery = lowBattery
            )
        }
    }
}
