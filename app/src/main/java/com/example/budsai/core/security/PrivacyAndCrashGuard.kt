package com.example.budsai.core.security

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SecurityPostureSummary(
    val accessibilityUsed: Boolean = false,
    val rootRequired: Boolean = false,
    val cloudUploadUsed: Boolean = false,
    val adSdkPresent: Boolean = false,
    val storageModel: String = "Local-only Room + DataStore + Storage Access Framework"
)

object PrivacyGuard {
    fun securityPosture(): SecurityPostureSummary = SecurityPostureSummary()

    fun maskIfPrivate(text: String, privacyMode: Boolean): String {
        if (!privacyMode) return text
        return if (text.isBlank()) "" else "Hidden while Privacy Mode is active"
    }

    fun sanitizeLogInput(input: String): String {
        return input.replace(Regex("[\\r\\n\\t]+"), " ").take(120)
    }
}

object CrashGuard {
    private const val TAG = "BudsAiCrashGuard"
    private const val CRASH_FILE = "last_crash_report.txt"

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val report = buildString {
                    appendLine("Timestamp: $timestamp")
                    appendLine("Thread: ${thread.name}")
                    appendLine("Error: ${throwable.javaClass.simpleName}: ${throwable.message}")
                    appendLine(throwable.stackTraceToString().take(2500))
                }
                File(appContext.filesDir, CRASH_FILE).writeText(report)
                Log.e(TAG, "Captured uncaught exception locally", throwable)
            } catch (_: Throwable) {
                // Never crash inside crash handler
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun readLastCrashReport(context: Context): String? {
        val file = File(context.applicationContext.filesDir, CRASH_FILE)
        return if (file.exists()) file.readText().takeIf { it.isNotBlank() } else null
    }

    fun clearLastCrashReport(context: Context) {
        val file = File(context.applicationContext.filesDir, CRASH_FILE)
        if (file.exists()) file.delete()
    }
}
