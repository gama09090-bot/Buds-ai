package com.example.budsai.core.system

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Parcel
import android.os.ParcelFileDescriptor
import com.example.budsai.services.BudsAiNotificationListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.io.FileDescriptor

enum class ShizukuStatus(val label: String) {
    NOT_INSTALLED("Not Installed"),
    SERVICE_STOPPED("Service Stopped"),
    PERMISSION_REQUIRED("Permission Needed"),
    AUTHORIZED("Authorized")
}

data class ShizukuState(
    val status: ShizukuStatus = ShizukuStatus.NOT_INSTALLED,
    val isInstalled: Boolean = false,
    val isBinderAlive: Boolean = false,
    val isAuthorized: Boolean = false,
    val apiVersion: Int = 0,
    val detail: String = "Optional — install Shizuku for non-root background & app-close controls.",
    val lastActionMessage: String? = null
)

data class ShizukuCommandOutcome(
    val success: Boolean,
    val message: String,
    val usedShizuku: Boolean
)

data class ShizukuUnlockStep(
    val label: String,
    val serviceName: String,
    val args: List<String>
)

data class ShizukuAutoUnlockReport(
    val succeededCount: Int,
    val totalAttempted: Int,
    val summary: String,
    val stepResults: List<Pair<String, Boolean>>,
    val usedShizuku: Boolean
)

/**
 * Optional, zero-root Shizuku power-user bridge using official Shizuku 13.x SDK
 * ([Shizuku], [ShizukuBinderWrapper], and [SystemServiceHelper]).
 *
 * Gracefully degrades to standard Android flows whenever Shizuku is not installed,
 * not started, or not explicitly authorized by the user.
 */
class ShizukuSystemBridge(context: Context) {

    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(ShizukuState())
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    private var listenersRegistered = false

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        refreshStatus()
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                refreshStatus(
                    actionNote = if (granted) {
                        "Shizuku permission granted — power-user controls unlocked."
                    } else {
                        "Shizuku permission denied — standard Android fallbacks remain active."
                    }
                )
            }
        }

    fun startMonitoring() {
        if (!listenersRegistered) {
            runCatching {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionResultListener)
                listenersRegistered = true
            }
        }
        refreshStatus()
    }

    fun stopMonitoring() {
        if (!listenersRegistered) return
        runCatching {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        }
        listenersRegistered = false
    }

    fun refreshStatus(actionNote: String? = _state.value.lastActionMessage): ShizukuState {
        val installed = isShizukuAppInstalled()
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val version = if (binderAlive) runCatching { Shizuku.getVersion() }.getOrDefault(0) else 0
        val authorized = binderAlive && runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        val status = when {
            authorized -> ShizukuStatus.AUTHORIZED
            binderAlive -> ShizukuStatus.PERMISSION_REQUIRED
            installed -> ShizukuStatus.SERVICE_STOPPED
            else -> ShizukuStatus.NOT_INSTALLED
        }

        val detail = when (status) {
            ShizukuStatus.AUTHORIZED ->
                "Shizuku v$version connected — non-root AppOps relief, safe app-close, and boot helpers active."
            ShizukuStatus.PERMISSION_REQUIRED ->
                "Shizuku service is running. Tap Authorize to allow BUDS AI system power controls."
            ShizukuStatus.SERVICE_STOPPED ->
                "Shizuku is installed but not running. Start it via Wireless Debugging inside the Shizuku app."
            ShizukuStatus.NOT_INSTALLED ->
                "Optional — install Shizuku (no root needed) for background restriction relief & direct app-close."
        }

        val snapshot = ShizukuState(
            status = status,
            isInstalled = installed,
            isBinderAlive = binderAlive,
            isAuthorized = authorized,
            apiVersion = version,
            detail = detail,
            lastActionMessage = actionNote
        )
        _state.value = snapshot
        return snapshot
    }

    fun requestPermission(): Boolean {
        val current = refreshStatus()
        if (!current.isBinderAlive) return false
        if (current.isAuthorized) return true
        return runCatching {
            if (Shizuku.isPreV11()) {
                false
            } else {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
                true
            }
        }.getOrDefault(false)
    }

    fun createOpenShizukuIntent(): Intent {
        val launch = appContext.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
        if (launch != null) {
            return launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://shizuku.rikka.app/")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * Grants BUDS AI unrestricted background execution via AppOps + DeviceIdle whitelist
     * when Shizuku is running and explicitly authorized.
     */
    fun applyBackgroundUnrestrictedAppOps(): ShizukuCommandOutcome {
        val current = refreshStatus()
        if (!current.isAuthorized) {
            return ShizukuCommandOutcome(
                success = false,
                message = "Shizuku is not authorized yet. Using standard Android Unrestricted Battery flow instead.",
                usedShizuku = false
            )
        }
        val pkg = appContext.packageName
        val appOpsOk = runShellCommandViaService(
            serviceName = "appops",
            args = arrayOf("set", pkg, "RUN_ANY_IN_BACKGROUND", "allow")
        )
        val idleOk = runShellCommandViaService(
            serviceName = "deviceidle",
            args = arrayOf("whitelist", "+$pkg")
        )
        val ok = appOpsOk || idleOk
        val msg = if (ok) {
            "Shizuku applied RUN_ANY_IN_BACKGROUND & Doze whitelist for BUDS AI."
        } else {
            "Shizuku binder could not execute AppOps on this ROM; use Android Battery Settings instead."
        }
        refreshStatus(actionNote = msg)
        return ShizukuCommandOutcome(success = ok, message = msg, usedShizuku = true)
    }

    /**
     * Optional Shizuku Auto-Permission & Background Unlocker.
     *
     * Executes `pm grant` (runtime mic, Bluetooth, notification permissions), `appops`
     * (unrestricted background & foreground service ops), `deviceidle` Doze whitelist, and
     * `notification allow_listener` strictly scoped to BUDS AI's own package via Shizuku binder.
     * Gracefully degrades with clear guidance when Shizuku is unavailable or not yet authorized.
     */
    fun runAutoPermissionAndBackgroundUnlock(): ShizukuAutoUnlockReport {
        val current = refreshStatus()
        if (!current.isAuthorized) {
            val guidance = when (current.status) {
                ShizukuStatus.PERMISSION_REQUIRED ->
                    "Shizuku is running — tap Authorize Shizuku first, or use the manual Setup Wizard buttons below."
                ShizukuStatus.SERVICE_STOPPED ->
                    "Start Shizuku via Wireless Debugging first, or grant permissions manually in the Setup Wizard below."
                else ->
                    "Shizuku is optional and not installed — use the standard Android Setup Wizard buttons below."
            }
            refreshStatus(actionNote = guidance)
            return ShizukuAutoUnlockReport(
                succeededCount = 0,
                totalAttempted = 0,
                summary = guidance,
                stepResults = emptyList(),
                usedShizuku = false
            )
        }

        val pkg = appContext.packageName
        val listenerComponent = "$pkg/${BudsAiNotificationListenerService::class.java.name}"
        val plan = buildAutoUnlockPlan(
            packageName = pkg,
            notificationListenerComponent = listenerComponent,
            sdkInt = Build.VERSION.SDK_INT
        )

        val stepResults = plan.map { step ->
            val ok = runShellCommandViaService(
                serviceName = step.serviceName,
                args = step.args.toTypedArray()
            )
            step.label to ok
        }
        val succeeded = stepResults.count { it.second }
        val total = stepResults.size
        val summary = when {
            succeeded == total && total > 0 ->
                "Shizuku Auto-Unlock completed ($succeeded/$total): runtime permissions, Notification Listener, AppOps & Doze exemption applied."
            succeeded > 0 ->
                "Shizuku Auto-Unlock applied $succeeded/$total steps. Complete any remaining item in the Setup Wizard below."
            else ->
                "This ROM restricted Shizuku shell binder calls — please complete permissions using the standard Android buttons below."
        }
        refreshStatus(actionNote = summary)
        return ShizukuAutoUnlockReport(
            succeededCount = succeeded,
            totalAttempted = total,
            summary = summary,
            stepResults = stepResults,
            usedShizuku = true
        )
    }

    /**
     * Safely force-stops a user-requested third-party application via Shizuku's ActivityManager
     * shell binder when explicitly permitted. Protected system/critical packages are always blocked.
     */
    fun forceStopUserApp(packageName: String, displayLabel: String): ShizukuCommandOutcome {
        val cleanPkg = packageName.trim()
        if (!isSafePackageToStop(cleanPkg, appContext.packageName)) {
            return ShizukuCommandOutcome(
                success = false,
                message = "Blocked stopping protected system or core package ($displayLabel) for safety.",
                usedShizuku = false
            )
        }
        val current = refreshStatus()
        if (!current.isAuthorized) {
            return ShizukuCommandOutcome(
                success = false,
                message = "Shizuku not authorized — returning to Home screen instead of force-stopping $displayLabel.",
                usedShizuku = false
            )
        }

        val stopped = runShellCommandViaService(
            serviceName = "activity",
            args = arrayOf("force-stop", cleanPkg)
        )
        val msg = if (stopped) {
            "Closed $displayLabel safely via Shizuku."
        } else {
            "Could not force-stop $displayLabel via Shizuku; returned to Home screen."
        }
        refreshStatus(actionNote = msg)
        return ShizukuCommandOutcome(success = stopped, message = msg, usedShizuku = true)
    }

    /**
     * Places a direct call via Shizuku's ActivityManager shell command when authorized;
     * otherwise callers fall back cleanly to zero-permission `Intent.ACTION_DIAL`.
     */
    fun placeDirectCallIfAuthorized(sanitizedPhoneNumber: String): ShizukuCommandOutcome {
        val cleanNumber = sanitizedPhoneNumber.filter { it.isDigit() || it == '+' }
        if (cleanNumber.length < 3) {
            return ShizukuCommandOutcome(false, "Invalid phone number.", usedShizuku = false)
        }
        val current = refreshStatus()
        if (!current.isAuthorized) {
            return ShizukuCommandOutcome(
                success = false,
                message = "Shizuku not authorized — opening pre-filled Phone Dialer safely.",
                usedShizuku = false
            )
        }
        val ok = runShellCommandViaService(
            serviceName = "activity",
            args = arrayOf("start", "-a", "android.intent.action.CALL", "-d", "tel:$cleanNumber")
        )
        val msg = if (ok) {
            "Placing call to $cleanNumber via Shizuku."
        } else {
            "Opening pre-filled dialer for $cleanNumber."
        }
        refreshStatus(actionNote = msg)
        return ShizukuCommandOutcome(success = ok, message = msg, usedShizuku = true)
    }

    private fun isShizukuAppInstalled(): Boolean {
        return runCatching {
            appContext.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }

    /**
     * Dispatches an AOSP `SHELL_COMMAND_TRANSACTION` (`_CMD`) through [ShizukuBinderWrapper]
     * on a standard system service binder (`activity`, `appops`, `deviceidle`).
     */
    private fun runShellCommandViaService(serviceName: String, args: Array<String>): Boolean {
        return runCatching {
            val rawBinder = SystemServiceHelper.getSystemService(serviceName) ?: return false
            val wrapped = ShizukuBinderWrapper(rawBinder)
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            val devNull = ParcelFileDescriptor.open(
                java.io.File("/dev/null"),
                ParcelFileDescriptor.MODE_READ_WRITE
            )
            try {
                val fd: FileDescriptor = devNull.fileDescriptor
                data.writeFileDescriptor(fd) // in
                data.writeFileDescriptor(fd) // out
                data.writeFileDescriptor(fd) // err
                data.writeStringArray(args)
                data.writeStrongBinder(null) // ShellCallback
                data.writeInt(0) // ResultReceiver null marker
                wrapped.transact(SHELL_COMMAND_TRANSACTION, data, reply, 0)
                reply.readException()
                true
            } finally {
                runCatching { devNull.close() }
                data.recycle()
                reply.recycle()
            }
        }.getOrDefault(false)
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val SHIZUKU_PERMISSION_REQUEST_CODE = 9417

        /** Standard AOSP `IBinder.SHELL_COMMAND_TRANSACTION` (`('_'<<24)|('C'<<16)|('M'<<8)|'D'`). */
        private const val SHELL_COMMAND_TRANSACTION =
            ('_'.code shl 24) or ('C'.code shl 16) or ('M'.code shl 8) or 'D'.code

        private val PROTECTED_PREFIXES = listOf(
            "android",
            "com.android.systemui",
            "com.android.phone",
            "com.android.settings",
            "com.android.providers.",
            "com.android.launcher",
            "com.google.android.apps.nexuslauncher",
            "com.sec.android.app.launcher",
            "com.miui.home",
            "com.oppo.launcher",
            "com.bbk.launcher",
            "com.google.android.gms",
            "com.google.android.gsf",
            "moe.shizuku.privileged.api"
        )

        /**
         * Pure safety guard ensuring BUDS AI never attempts to force-stop itself, Shizuku,
         * Android SystemUI, Telephony, Settings, or home launchers.
         */
        fun isSafePackageToStop(packageName: String, selfPackageName: String): Boolean {
            val clean = packageName.trim().lowercase()
            if (clean.isBlank() || !clean.contains('.')) return false
            if (clean == selfPackageName.lowercase()) return false
            return PROTECTED_PREFIXES.none { prefix ->
                clean == prefix || clean.startsWith("$prefix.")
            }
        }

        /**
         * Builds the deterministic, strictly self-scoped Shizuku auto-permission & background
         * unlock plan for BUDS AI (`pm grant`, `appops`, `deviceidle`, and `notification`).
         */
        fun buildAutoUnlockPlan(
            packageName: String,
            notificationListenerComponent: String,
            sdkInt: Int
        ): List<ShizukuUnlockStep> {
            val cleanPkg = packageName.trim()
            if (cleanPkg.isBlank()) return emptyList()

            val steps = mutableListOf<ShizukuUnlockStep>()
            steps += ShizukuUnlockStep(
                label = "Grant Microphone (RECORD_AUDIO)",
                serviceName = "package",
                args = listOf("grant", cleanPkg, Manifest.permission.RECORD_AUDIO)
            )
            if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
                steps += ShizukuUnlockStep(
                    label = "Grant Notifications (POST_NOTIFICATIONS)",
                    serviceName = "package",
                    args = listOf("grant", cleanPkg, Manifest.permission.POST_NOTIFICATIONS)
                )
            }
            if (sdkInt >= Build.VERSION_CODES.S) {
                steps += ShizukuUnlockStep(
                    label = "Grant Bluetooth Connect",
                    serviceName = "package",
                    args = listOf("grant", cleanPkg, Manifest.permission.BLUETOOTH_CONNECT)
                )
                steps += ShizukuUnlockStep(
                    label = "Grant Bluetooth Scan",
                    serviceName = "package",
                    args = listOf("grant", cleanPkg, Manifest.permission.BLUETOOTH_SCAN)
                )
            }
            steps += ShizukuUnlockStep(
                label = "AppOps: RUN_ANY_IN_BACKGROUND",
                serviceName = "appops",
                args = listOf("set", cleanPkg, "RUN_ANY_IN_BACKGROUND", "allow")
            )
            steps += ShizukuUnlockStep(
                label = "AppOps: RUN_IN_BACKGROUND",
                serviceName = "appops",
                args = listOf("set", cleanPkg, "RUN_IN_BACKGROUND", "allow")
            )
            steps += ShizukuUnlockStep(
                label = "AppOps: START_FOREGROUND",
                serviceName = "appops",
                args = listOf("set", cleanPkg, "START_FOREGROUND", "allow")
            )
            steps += ShizukuUnlockStep(
                label = "Doze Battery Whitelist",
                serviceName = "deviceidle",
                args = listOf("whitelist", "+$cleanPkg")
            )
            if (notificationListenerComponent.isNotBlank()) {
                steps += ShizukuUnlockStep(
                    label = "Allow Notification Listener",
                    serviceName = "notification",
                    args = listOf("allow_listener", notificationListenerComponent)
                )
            }
            return steps
        }
    }
}
