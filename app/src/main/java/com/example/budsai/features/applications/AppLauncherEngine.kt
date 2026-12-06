package com.example.budsai.features.applications

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import com.example.budsai.features.media.ActionOutcome

data class InstalledAppInfo(
    val label: String,
    val packageName: String,
    val normalizedLabel: String
)

sealed interface AppMatchResult {
    data class ExactMatch(val app: InstalledAppInfo) : AppMatchResult
    data class Ambiguous(val candidates: List<InstalledAppInfo>) : AppMatchResult
    data class NotFound(val query: String) : AppMatchResult
}

class AppLauncherEngine(context: Context) {
    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager

    private val knownPackageHints = mapOf(
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "youtube" to listOf("com.google.android.youtube"),
        "instagram" to listOf("com.instagram.android"),
        "chrome" to listOf("com.android.chrome"),
        "spotify" to listOf("com.spotify.music"),
        "telegram" to listOf("org.telegram.messenger"),
        "gmail" to listOf("com.google.android.gm"),
        "maps" to listOf("com.google.android.apps.maps"),
        "messages" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging")
    )

    fun discoverLaunchableApps(): List<InstalledAppInfo> {
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(mainIntent, 0)
        }
        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == appContext.packageName) return@mapNotNull null
                val label = info.loadLabel(packageManager)?.toString()?.trim().orEmpty()
                if (label.isEmpty()) return@mapNotNull null
                InstalledAppInfo(
                    label = label,
                    packageName = pkg,
                    normalizedLabel = label.lowercase()
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.normalizedLabel }
    }

    fun findMatch(query: String, installedApps: List<InstalledAppInfo> = discoverLaunchableApps()): AppMatchResult {
        return matchQuery(query, installedApps)
    }

    companion object {
        private val companionPackageHints = mapOf(
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "youtube" to listOf("com.google.android.youtube"),
            "instagram" to listOf("com.instagram.android"),
            "chrome" to listOf("com.android.chrome"),
            "spotify" to listOf("com.spotify.music"),
            "telegram" to listOf("org.telegram.messenger"),
            "gmail" to listOf("com.google.android.gm"),
            "maps" to listOf("com.google.android.apps.maps"),
            "messages" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging")
        )

        fun matchQuery(query: String, installedApps: List<InstalledAppInfo>): AppMatchResult {
            val clean = query.trim().lowercase()
            if (clean.isEmpty()) return AppMatchResult.NotFound(query)

            installedApps.firstOrNull { it.normalizedLabel == clean }?.let {
                return AppMatchResult.ExactMatch(it)
            }

            companionPackageHints[clean]?.forEach { hintPkg ->
                installedApps.firstOrNull { it.packageName == hintPkg }?.let {
                    return AppMatchResult.ExactMatch(it)
                }
            }

            val startsWith = installedApps.filter { it.normalizedLabel.startsWith(clean) }
            if (startsWith.size == 1) return AppMatchResult.ExactMatch(startsWith.first())
            if (startsWith.size > 1) return AppMatchResult.Ambiguous(startsWith.take(4))

            val contains = installedApps.filter {
                it.normalizedLabel.contains(clean) || it.packageName.lowercase().contains(clean)
            }
            return when {
                contains.size == 1 -> AppMatchResult.ExactMatch(contains.first())
                contains.size > 1 -> AppMatchResult.Ambiguous(contains.take(4))
                else -> AppMatchResult.NotFound(query)
            }
        }
    }

    fun launchByQuery(query: String): Pair<ActionOutcome, InstalledAppInfo?> {
        val clean = query.trim().lowercase()

        // Reliable Android system intent shortcuts for Settings and Camera
        if (clean == "settings" || clean == "setting" || clean == "सेटिंग्स") {
            return runCatching {
                appContext.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                ActionOutcome(true, "Opening Android Settings.") to InstalledAppInfo("Settings", "com.android.settings", "settings")
            }.getOrElse {
                ActionOutcome(false, "Unable to open Settings on this device.") to null
            }
        }

        if (clean == "camera" || clean == "कैमरा") {
            val match = findMatch("camera")
            if (match is AppMatchResult.ExactMatch) {
                return launchPackage(match.app) to match.app
            }
            return runCatching {
                appContext.startActivity(
                    Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                ActionOutcome(true, "Opening Camera.") to InstalledAppInfo("Camera", "android.camera", "camera")
            }.getOrElse {
                ActionOutcome(false, "No camera app available to launch.") to null
            }
        }

        return when (val result = findMatch(query)) {
            is AppMatchResult.ExactMatch -> launchPackage(result.app) to result.app
            is AppMatchResult.Ambiguous -> {
                val names = result.candidates.joinToString(", ") { it.label }
                ActionOutcome(
                    success = false,
                    message = "Multiple matching apps found: $names. Please say the exact app name."
                ) to null
            }
            is AppMatchResult.NotFound -> {
                ActionOutcome(
                    success = false,
                    message = "\"$query\" is not installed or does not expose a launchable screen."
                ) to null
            }
        }
    }

    fun launchPackage(app: InstalledAppInfo): ActionOutcome {
        val launchIntent = packageManager.getLaunchIntentForPackage(app.packageName)
            ?: return ActionOutcome(false, "${app.label} cannot be launched directly by Android.")
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            appContext.startActivity(launchIntent)
            ActionOutcome(true, "Opening ${app.label}.")
        }.getOrElse {
            ActionOutcome(false, "Failed to launch ${app.label}: ${it.localizedMessage ?: "Permission blocked"}")
        }
    }
}
