package com.example.budsai.core.permissions

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import com.example.budsai.services.BudsAiNotificationListenerService

enum class MicrophonePermissionAction {
    START_VOICE_COMMAND,
    ENABLE_HEY_GAMMA_WAKE_WORD,
    GRANT_ONLY
}

enum class MicrophoneRationaleDecision {
    PROCEED_DIRECTLY,
    SHOW_RATIONALE_BEFORE_REQUEST,
    SHOW_PERMANENTLY_DENIED_SETTINGS
}

data class PermissionSnapshot(
    val recordAudioGranted: Boolean,
    val bluetoothConnectGranted: Boolean,
    val postNotificationsGranted: Boolean,
    val notificationAccessEnabled: Boolean,
    val voiceKeyboardEnabled: Boolean,
    val voiceKeyboardSelected: Boolean,
    val isDefaultAssistant: Boolean,
    val batteryOptimizationExempt: Boolean = false,
    val mediaAudioReady: Boolean = true
) {
    val coreVoiceReady: Boolean get() = recordAudioGranted
    val grantedCoreCount: Int
        get() = listOf(
            recordAudioGranted,
            bluetoothConnectGranted,
            postNotificationsGranted
        ).count { it }

    val wizardCompletedCount: Int
        get() = listOf(
            recordAudioGranted,
            postNotificationsGranted,
            notificationAccessEnabled,
            bluetoothConnectGranted,
            mediaAudioReady,
            batteryOptimizationExempt,
            isDefaultAssistant
        ).count { it }

    val wizardTotalCount: Int get() = 7
}

class PermissionManager(private val context: Context) {

    fun inspect(): PermissionSnapshot {
        val recordAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val btConnect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val postNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return PermissionSnapshot(
            recordAudioGranted = recordAudio,
            bluetoothConnectGranted = btConnect,
            postNotificationsGranted = postNotifications,
            notificationAccessEnabled = isNotificationListenerEnabled(),
            voiceKeyboardEnabled = isBudsAiKeyboardEnabled(),
            voiceKeyboardSelected = isBudsAiKeyboardSelected(),
            isDefaultAssistant = isDefaultAssistantRoleHeld(),
            batteryOptimizationExempt = isBatteryOptimizationExempt(),
            mediaAudioReady = isMediaAudioRoutingReady()
        )
    }

    fun isBatteryOptimizationExempt(): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        return runCatching {
            powerManager.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(false)
    }

    fun isMediaAudioRoutingReady(): Boolean {
        val hasModifyAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.MODIFY_AUDIO_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        return hasModifyAudio && audioManager != null
    }

    fun runtimePermissionsForFeature(feature: String): Array<String> {
        val perms = mutableListOf<String>()
        when (feature) {
            "voice" -> {
                perms += Manifest.permission.RECORD_AUDIO
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    perms += Manifest.permission.POST_NOTIFICATIONS
                }
            }
            "bluetooth" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    perms += Manifest.permission.BLUETOOTH_CONNECT
                    perms += Manifest.permission.BLUETOOTH_SCAN
                }
            }
            "notifications" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    perms += Manifest.permission.POST_NOTIFICATIONS
                }
            }
            "all_core" -> {
                perms += Manifest.permission.RECORD_AUDIO
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    perms += Manifest.permission.BLUETOOTH_CONNECT
                    perms += Manifest.permission.BLUETOOTH_SCAN
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    perms += Manifest.permission.POST_NOTIFICATIONS
                }
            }
        }
        return perms.toTypedArray()
    }

    fun isNotificationListenerEnabled(): Boolean {
        val expected = ComponentName(context, BudsAiNotificationListenerService::class.java)
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            ?: return false
        return flat.split(':').any { token ->
            val cn = ComponentName.unflattenFromString(token)
            cn != null && cn.packageName == expected.packageName && cn.className == expected.className
        }
    }

    fun isBudsAiKeyboardEnabled(): Boolean {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return false
        return runCatching {
            imm.enabledInputMethodList.any { it.packageName == context.packageName }
        }.getOrDefault(false)
    }

    fun isBudsAiKeyboardSelected(): Boolean {
        val defaultIme = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        ) ?: return false
        return defaultIme.startsWith(context.packageName)
    }

    fun isDefaultAssistantRoleHeld(): Boolean {
        val serviceActive = runCatching {
            android.service.voice.VoiceInteractionService.isActiveService(
                context,
                ComponentName(context, com.example.budsai.services.BudsAiVoiceInteractionService::class.java)
            )
        }.getOrDefault(false)
        if (serviceActive) return true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                return runCatching {
                    roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                }.getOrDefault(false)
            }
        }
        val assistant = Settings.Secure.getString(context.contentResolver, "assistant") ?: return false
        return assistant.contains(context.packageName)
    }

    fun createNotificationAccessIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun createInputMethodSettingsIntent(): Intent =
        Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun createAssistantSettingsIntent(): Intent =
        Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Returns an official Android 10+ [RoleManager.ROLE_ASSISTANT] picker Intent when available,
     * falling back cleanly to [Settings.ACTION_VOICE_INPUT_SETTINGS] on older or OEM-restricted ROMs.
     */
    fun createRequestAssistantRoleIntent(): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                val roleIntent = runCatching {
                    roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
                }.getOrNull()
                if (roleIntent != null) return roleIntent
            }
        }
        return createAssistantSettingsIntent()
    }

    fun createAppSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun createAppNotificationSettingsIntent(): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun createSoundAndAudioSettingsIntent(): Intent =
        Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun showKeyboardPicker(): Boolean {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return false
        return runCatching {
            imm.showInputMethodPicker()
            true
        }.getOrDefault(false)
    }

    fun hasMicrophoneHardware(): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)

    companion object {
        /**
         * Determines whether to proceed directly to the foreground microphone service,
         * display the in-app microphone rationale before launching the OS permission dialog,
         * or direct the user to Android App Settings after permanent denial.
         */
        fun evaluateMicrophonePermissionFlow(
            recordAudioGranted: Boolean,
            hasAskedPreviously: Boolean,
            shouldShowSystemRationale: Boolean
        ): MicrophoneRationaleDecision {
            if (recordAudioGranted) {
                return MicrophoneRationaleDecision.PROCEED_DIRECTLY
            }
            if (hasAskedPreviously && !shouldShowSystemRationale) {
                return MicrophoneRationaleDecision.SHOW_PERMANENTLY_DENIED_SETTINGS
            }
            return MicrophoneRationaleDecision.SHOW_RATIONALE_BEFORE_REQUEST
        }
    }
}
