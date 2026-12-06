package com.example.budsai.services

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.budsai.core.permissions.PermissionManager
import com.example.budsai.core.system.ShizukuSystemBridge
import com.example.budsai.data.preferences.BudsAiPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class BootRecoveryAction {
    DO_NOTHING,
    START_WAKE_SERVICE_DIRECTLY,
    POST_ONE_TAP_RESUME_NOTIFICATION
}

/**
 * Pure, testable Android 12-16 boot recovery policy.
 *
 * On Android 14+ (API 34+), `BOOT_COMPLETED` receivers are blocked from starting
 * `foregroundServiceType="microphone"` directly unless the app holds an OS exemption
 * such as active Default Digital Assistant (`VoiceInteractionService`). Falling back to
 * a one-tap resume notification ensures zero crashes (`ForegroundServiceStartNotAllowedException`).
 */
object BootRecoveryPolicy {
    fun decide(
        sdkInt: Int,
        autoStartOnBootEnabled: Boolean,
        wakeWordEnabled: Boolean,
        recordAudioGranted: Boolean,
        isDefaultAssistantActive: Boolean,
        isShizukuAuthorized: Boolean
    ): BootRecoveryAction {
        if (!autoStartOnBootEnabled || !wakeWordEnabled || !recordAudioGranted) {
            return BootRecoveryAction.DO_NOTHING
        }
        if (sdkInt < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return BootRecoveryAction.START_WAKE_SERVICE_DIRECTLY
        }
        // Android 14+ (API 34+): direct microphone FGS from boot only when holding Default Assistant exemption
        return if (isDefaultAssistantActive) {
            BootRecoveryAction.START_WAKE_SERVICE_DIRECTLY
        } else {
            // Even with Shizuku installed, Shizuku daemon stops across reboot until re-started;
            // posting a clean one-tap notification guarantees reliable zero-crash reactivation.
            if (isShizukuAuthorized) {
                BootRecoveryAction.START_WAKE_SERVICE_DIRECTLY
            } else {
                BootRecoveryAction.POST_ONE_TAP_RESUME_NOTIFICATION
            }
        }
    }
}

class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = BudsAiPreferences(appContext)
                val settings = prefs.settingsFlow.first()
                val hasMic = ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                val permManager = PermissionManager(appContext)
                val isDefaultAssistant = permManager.isDefaultAssistantRoleHeld() ||
                    BudsAiVoiceInteractionService.isAssistantServiceReady.value
                val shizukuAuthorized = runCatching {
                    ShizukuSystemBridge(appContext).refreshStatus().isAuthorized
                }.getOrDefault(false)

                when (
                    BootRecoveryPolicy.decide(
                        sdkInt = Build.VERSION.SDK_INT,
                        autoStartOnBootEnabled = settings.wakeWord.autoStartOnBootEnabled,
                        wakeWordEnabled = settings.wakeWord.enabled,
                        recordAudioGranted = hasMic,
                        isDefaultAssistantActive = isDefaultAssistant,
                        isShizukuAuthorized = shizukuAuthorized
                    )
                ) {
                    BootRecoveryAction.DO_NOTHING -> Unit
                    BootRecoveryAction.START_WAKE_SERVICE_DIRECTLY -> {
                        val started = BudsAiVoiceService.startWakeWordMode(
                            context = appContext,
                            wakePhrase = settings.wakeWord.wakePhrase
                        )
                        if (!started) {
                            postOneTapResumeNotification(appContext)
                        }
                    }
                    BootRecoveryAction.POST_ONE_TAP_RESUME_NOTIFICATION -> {
                        postOneTapResumeNotification(appContext)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun postOneTapResumeNotification(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            BOOT_CHANNEL_ID,
            context.getString(R.string.boot_resume_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.boot_resume_channel_desc)
        }
        manager.createNotificationChannel(channel)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            putExtra("open_route", "wake_word")
            putExtra(EXTRA_RESUME_HEY_GAMMA, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(
            context,
            4099,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, BOOT_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(context.getString(R.string.boot_resume_title))
            .setContentText(context.getString(R.string.boot_resume_body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching { manager.notify(BOOT_NOTIFICATION_ID, notification) }
    }

    companion object {
        const val BOOT_CHANNEL_ID = "buds_ai_boot_resume"
        const val BOOT_NOTIFICATION_ID = 4092
        const val EXTRA_RESUME_HEY_GAMMA = "extra_resume_hey_gamma"
    }
}
