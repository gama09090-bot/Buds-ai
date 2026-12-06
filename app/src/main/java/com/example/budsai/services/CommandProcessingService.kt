package com.example.budsai.services

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.provider.MediaStore
import android.provider.Settings
import com.example.budsai.BudsAiApplication
import com.example.budsai.core.command.CommandCategory
import com.example.budsai.core.command.NaturalLanguageCommandEngine
import com.example.budsai.core.command.ParsedCommand
import com.example.budsai.core.language.LanguageManager
import com.example.budsai.data.database.CustomAliasEntity
import com.example.budsai.data.preferences.VoiceLanguageMode
import com.example.budsai.features.applications.AppLauncherEngine
import com.example.budsai.features.applications.AppMatchResult
import com.example.budsai.features.applications.InstalledAppInfo
import com.example.budsai.features.media.ActionOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class SystemShortcutTarget {
    SETTINGS,
    CAMERA,
    BUDS_AI_PDF
}

sealed interface AppLaunchResolution {
    data class LaunchApp(
        val app: InstalledAppInfo,
        val parsedCommand: ParsedCommand,
        val spokenQuery: String
    ) : AppLaunchResolution

    data class LaunchSystemShortcut(
        val shortcut: SystemShortcutTarget,
        val displayName: String,
        val parsedCommand: ParsedCommand
    ) : AppLaunchResolution

    data class AmbiguousApps(
        val candidates: List<InstalledAppInfo>,
        val parsedCommand: ParsedCommand,
        val spokenQuery: String
    ) : AppLaunchResolution

    data class AppNotInstalled(
        val query: String,
        val parsedCommand: ParsedCommand
    ) : AppLaunchResolution

    data class NotAnAppLaunchIntent(
        val parsedCommand: ParsedCommand
    ) : AppLaunchResolution
}

data class CommandProcessingSnapshot(
    val rawSpokenText: String = "",
    val normalizedText: String = "",
    val detectedLanguage: VoiceLanguageMode = VoiceLanguageMode.ENGLISH,
    val parsedCategory: CommandCategory = CommandCategory.UNKNOWN_COMMAND,
    val resolution: AppLaunchResolution? = null,
    val launchedApp: InstalledAppInfo? = null,
    val succeeded: Boolean = false,
    val spokenFeedback: String = "",
    val limitationNote: String? = null,
    val earbudsConnected: Boolean = false,
    val processedAtMs: Long = 0L
)

/**
 * Android Service that maps spoken user intents (e.g., "Open WhatsApp", "Hey Gamma, open WhatsApp",
 * "WhatsApp kholo", "यूट्यूब खोलो") to launching installed applications via Android's [PackageManager].
 *
 * Designed for hands-free earbud workflows:
 * - Queries Play-compliant launchable applications using `PackageManager.queryIntentActivities`
 *   (`ACTION_MAIN` / `CATEGORY_LAUNCHER` declared in `<queries>`).
 * - Resolves exact, alias, Hindi/Hinglish, and package-hint matches (such as WhatsApp -> `com.whatsapp`).
 * - Launches the target app via `PackageManager.getLaunchIntentForPackage` with `FLAG_ACTIVITY_NEW_TASK`.
 * - Speaks multilingual confirmation or honest error feedback through connected earbuds via [LanguageManager].
 */
class CommandProcessingService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): CommandProcessingService = this@CommandProcessingService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action != ACTION_PROCESS_SPOKEN_COMMAND) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val spokenText = intent.getStringExtra(EXTRA_SPOKEN_TEXT).orEmpty()
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)
        val languageName = intent.getStringExtra(EXTRA_LANGUAGE_MODE)
        val explicitLanguage = languageName?.let { name ->
            runCatching { VoiceLanguageMode.valueOf(name) }.getOrNull()
        }
        val speakFeedback = intent.getBooleanExtra(EXTRA_SPEAK_FEEDBACK, true)
        val recordHistory = intent.getBooleanExtra(EXTRA_RECORD_HISTORY, true)

        serviceScope.launch {
            try {
                val snapshot = processSpokenCommand(
                    spokenText = spokenText,
                    preferredLanguage = explicitLanguage,
                    speakFeedback = speakFeedback,
                    recordHistory = recordHistory
                )
                requestId?.let { id ->
                    pendingRequests.remove(id)?.complete(snapshot)
                }
            } finally {
                stopSelf(startId)
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    /**
     * Bound or internal entry point to parse a spoken user intent and launch the matching installed
     * Android application via [PackageManager].
     */
    suspend fun processSpokenCommand(
        spokenText: String,
        preferredLanguage: VoiceLanguageMode? = null,
        speakFeedback: Boolean = true,
        recordHistory: Boolean = true
    ): CommandProcessingSnapshot {
        return executeSpokenAppLaunch(
            context = applicationContext,
            spokenText = spokenText,
            preferredLanguage = preferredLanguage,
            speakFeedback = speakFeedback,
            recordHistory = recordHistory
        )
    }

    /**
     * Queries Android's [PackageManager] for all Play-compliant launchable apps.
     */
    fun discoverLaunchableApps(): List<InstalledAppInfo> {
        return queryLaunchableApps(packageManager, packageName)
    }

    companion object {
        const val ACTION_PROCESS_SPOKEN_COMMAND = "com.example.budsai.action.PROCESS_SPOKEN_COMMAND"
        const val EXTRA_SPOKEN_TEXT = "extra_spoken_text"
        const val EXTRA_LANGUAGE_MODE = "extra_language_mode"
        const val EXTRA_SPEAK_FEEDBACK = "extra_speak_feedback"
        const val EXTRA_RECORD_HISTORY = "extra_record_history"
        private const val EXTRA_REQUEST_ID = "extra_request_id"

        private const val SERVICE_AWAIT_TIMEOUT_MS = 2_500L

        private val OPEN_ACTION_VERBS = listOf(
            "kholo", "open", "launch", "start", "chalu", "karo",
            "app", "application", "please", "the",
            "खोलो", "ओपन", "करो", "चालू"
        )

        val KNOWN_PACKAGE_HINTS: Map<String, List<String>> = mapOf(
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "whatsapp business" to listOf("com.whatsapp.w4b"),
            "youtube" to listOf("com.google.android.youtube"),
            "youtube music" to listOf("com.google.android.apps.youtube.music"),
            "instagram" to listOf("com.instagram.android"),
            "chrome" to listOf("com.android.chrome"),
            "spotify" to listOf("com.spotify.music"),
            "telegram" to listOf("org.telegram.messenger", "org.thunderdog.challegram"),
            "gmail" to listOf("com.google.android.gm"),
            "maps" to listOf("com.google.android.apps.maps"),
            "google maps" to listOf("com.google.android.apps.maps"),
            "messages" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging"),
            "photos" to listOf("com.google.android.apps.photos"),
            "clock" to listOf("com.google.android.deskclock", "com.sec.android.app.clockpackage"),
            "calculator" to listOf("com.google.android.calculator", "com.sec.android.app.popupcalculator")
        )

        private val _lastSnapshot = MutableStateFlow(CommandProcessingSnapshot())
        val lastSnapshot: StateFlow<CommandProcessingSnapshot> = _lastSnapshot.asStateFlow()

        private val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<CommandProcessingSnapshot>>()

        /**
         * Starts [CommandProcessingService] to process a spoken voice command (e.g., "Open WhatsApp")
         * and announce the outcome through connected earbuds.
         */
        fun dispatchSpokenCommand(
            context: Context,
            spokenText: String,
            languageMode: VoiceLanguageMode? = null,
            speakFeedback: Boolean = true,
            recordHistory: Boolean = true
        ): Boolean {
            val intent = Intent(context, CommandProcessingService::class.java).apply {
                action = ACTION_PROCESS_SPOKEN_COMMAND
                putExtra(EXTRA_SPOKEN_TEXT, spokenText)
                if (languageMode != null) {
                    putExtra(EXTRA_LANGUAGE_MODE, languageMode.name)
                }
                putExtra(EXTRA_SPEAK_FEEDBACK, speakFeedback)
                putExtra(EXTRA_RECORD_HISTORY, recordHistory)
            }
            return runCatching {
                context.startService(intent) != null
            }.getOrDefault(false)
        }

        /**
         * Dispatches a spoken command through [CommandProcessingService] and awaits its structured
         * [CommandProcessingSnapshot]. Falls back safely to direct execution if Android background
         * service restrictions prevent `startService`.
         */
        suspend fun dispatchAndAwait(
            context: Context,
            spokenText: String,
            languageMode: VoiceLanguageMode? = null,
            speakFeedback: Boolean = false,
            recordHistory: Boolean = false
        ): CommandProcessingSnapshot {
            val requestId = UUID.randomUUID().toString()
            val deferred = CompletableDeferred<CommandProcessingSnapshot>()
            pendingRequests[requestId] = deferred

            val intent = Intent(context, CommandProcessingService::class.java).apply {
                action = ACTION_PROCESS_SPOKEN_COMMAND
                putExtra(EXTRA_REQUEST_ID, requestId)
                putExtra(EXTRA_SPOKEN_TEXT, spokenText)
                if (languageMode != null) {
                    putExtra(EXTRA_LANGUAGE_MODE, languageMode.name)
                }
                putExtra(EXTRA_SPEAK_FEEDBACK, speakFeedback)
                putExtra(EXTRA_RECORD_HISTORY, recordHistory)
            }

            val started = runCatching {
                context.startService(intent) != null
            }.getOrDefault(false)

            if (started) {
                val result = withTimeoutOrNull(SERVICE_AWAIT_TIMEOUT_MS) {
                    deferred.await()
                }
                pendingRequests.remove(requestId)
                if (result != null) return result
            } else {
                pendingRequests.remove(requestId)
            }

            return executeSpokenAppLaunch(
                context = context.applicationContext,
                spokenText = spokenText,
                preferredLanguage = languageMode,
                speakFeedback = speakFeedback,
                recordHistory = recordHistory
            )
        }

        /**
         * Queries installed launchable applications via Android's [PackageManager] using
         * `ACTION_MAIN` + `CATEGORY_LAUNCHER` (Play-compliant with manifest `<queries>`).
         */
        fun queryLaunchableApps(
            packageManager: PackageManager,
            selfPackageName: String
        ): List<InstalledAppInfo> {
            val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    mainIntent,
                    PackageManager.ResolveInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(mainIntent, 0)
            }
            return resolved
                .mapNotNull { info ->
                    val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == selfPackageName) return@mapNotNull null
                    val label = info.loadLabel(packageManager).toString().trim()
                    if (label.isEmpty()) return@mapNotNull null
                    InstalledAppInfo(
                        label = label,
                        packageName = pkg,
                        normalizedLabel = label.lowercase(Locale.ROOT)
                    )
                }
                .distinctBy { it.packageName }
                .sortedBy { it.normalizedLabel }
        }

        /**
         * Pure, deterministic intent-to-app resolver testable on the JVM without Android framework mocks.
         */
        fun resolveSpokenAppLaunchIntent(
            spokenText: String,
            installedApps: List<InstalledAppInfo>,
            customAliases: List<CustomAliasEntity> = emptyList(),
            wakePhrase: String = "Hey Gamma",
            commandEngine: NaturalLanguageCommandEngine = NaturalLanguageCommandEngine()
        ): AppLaunchResolution {
            val normalized = LanguageManager.normalizeInputTranscript(spokenText)
            val parsed = commandEngine.parse(
                input = normalized,
                customAliases = customAliases,
                wakePhrase = wakePhrase
            )
            if (parsed.category != CommandCategory.APP_OPEN) {
                return AppLaunchResolution.NotAnAppLaunchIntent(parsed)
            }

            val targetClean = parsed.target.trim()
            val targetLower = targetClean.lowercase(Locale.ROOT)

            if (targetClean.equals("BUDS AI PDF", ignoreCase = true)) {
                return AppLaunchResolution.LaunchSystemShortcut(
                    shortcut = SystemShortcutTarget.BUDS_AI_PDF,
                    displayName = "BUDS AI PDF Reader",
                    parsedCommand = parsed
                )
            }

            // Preserve multi-word app names like "WhatsApp Business" or "YouTube Music" if installed
            val rawCandidatePhrase = extractRawAppPhrase(normalized, wakePhrase)
            if (rawCandidatePhrase.isNotEmpty() && rawCandidatePhrase != targetLower) {
                val exactRawMatch = installedApps.firstOrNull {
                    it.normalizedLabel == rawCandidatePhrase
                }
                if (exactRawMatch != null) {
                    return AppLaunchResolution.LaunchApp(
                        app = exactRawMatch,
                        parsedCommand = parsed,
                        spokenQuery = rawCandidatePhrase
                    )
                }
                KNOWN_PACKAGE_HINTS[rawCandidatePhrase]?.forEach { hintPkg ->
                    installedApps.firstOrNull { it.packageName == hintPkg }?.let { hinted ->
                        return AppLaunchResolution.LaunchApp(
                            app = hinted,
                            parsedCommand = parsed,
                            spokenQuery = rawCandidatePhrase
                        )
                    }
                }
            }

            // System shortcuts for Settings & Camera
            if (targetLower in setOf("settings", "setting", "सेटिंग्स", "सेटिंग")) {
                return AppLaunchResolution.LaunchSystemShortcut(
                    shortcut = SystemShortcutTarget.SETTINGS,
                    displayName = "Settings",
                    parsedCommand = parsed
                )
            }
            if (targetLower in setOf("camera", "कैमरा")) {
                val cameraApp = AppLauncherEngine.matchQuery("camera", installedApps)
                if (cameraApp is AppMatchResult.ExactMatch) {
                    return AppLaunchResolution.LaunchApp(
                        app = cameraApp.app,
                        parsedCommand = parsed,
                        spokenQuery = targetClean
                    )
                }
                return AppLaunchResolution.LaunchSystemShortcut(
                    shortcut = SystemShortcutTarget.CAMERA,
                    displayName = "Camera",
                    parsedCommand = parsed
                )
            }

            // Standard exact, package-hint, prefix, and contains resolution
            val match = matchWithPackageHints(targetClean, installedApps)
            return when (match) {
                is AppMatchResult.ExactMatch -> AppLaunchResolution.LaunchApp(
                    app = match.app,
                    parsedCommand = parsed,
                    spokenQuery = targetClean
                )
                is AppMatchResult.Ambiguous -> AppLaunchResolution.AmbiguousApps(
                    candidates = match.candidates,
                    parsedCommand = parsed,
                    spokenQuery = targetClean
                )
                is AppMatchResult.NotFound -> AppLaunchResolution.AppNotInstalled(
                    query = targetClean.ifEmpty { normalized },
                    parsedCommand = parsed
                )
            }
        }

        /**
         * Formats natural earbuds voice feedback in English, Hinglish, or Hindi.
         */
        fun formatSpokenResponse(
            resolution: AppLaunchResolution,
            languageMode: VoiceLanguageMode,
            launchSucceeded: Boolean = true,
            failureReason: String? = null
        ): String {
            if (!launchSucceeded && !failureReason.isNullOrBlank()) {
                return failureReason
            }
            return when (resolution) {
                is AppLaunchResolution.LaunchApp -> when (languageMode) {
                    VoiceLanguageMode.HINDI -> "${resolution.app.label} खोल रहा हूँ।"
                    VoiceLanguageMode.HINGLISH -> "${resolution.app.label} khol raha hoon."
                    VoiceLanguageMode.ENGLISH -> "Opening ${resolution.app.label}."
                }
                is AppLaunchResolution.LaunchSystemShortcut -> when (languageMode) {
                    VoiceLanguageMode.HINDI -> "${resolution.displayName} खोल रहा हूँ।"
                    VoiceLanguageMode.HINGLISH -> "${resolution.displayName} khol raha hoon."
                    VoiceLanguageMode.ENGLISH -> "Opening ${resolution.displayName}."
                }
                is AppLaunchResolution.AmbiguousApps -> {
                    val names = resolution.candidates.joinToString(", ") { it.label }
                    when (languageMode) {
                        VoiceLanguageMode.HINDI -> "एक से ज़्यादा ऐप मिले: $names। कृपया पूरा नाम बोलें।"
                        VoiceLanguageMode.HINGLISH -> "Kai matching apps mile: $names. Kripya exact naam bolein."
                        VoiceLanguageMode.ENGLISH -> "Multiple matching apps found: $names. Please say the exact app name."
                    }
                }
                is AppLaunchResolution.AppNotInstalled -> when (languageMode) {
                    VoiceLanguageMode.HINDI -> "${resolution.query} इस फोन में इंस्टॉल नहीं है।"
                    VoiceLanguageMode.HINGLISH -> "${resolution.query} is phone mein install nahi hai."
                    VoiceLanguageMode.ENGLISH -> "\"${resolution.query}\" is not installed on this device."
                }
                is AppLaunchResolution.NotAnAppLaunchIntent -> when (languageMode) {
                    VoiceLanguageMode.HINDI -> "यह ऐप खोलने का कमांड नहीं है।"
                    VoiceLanguageMode.HINGLISH -> "Yeh app open karne ka command nahi hai."
                    VoiceLanguageMode.ENGLISH -> "That spoken command is not an app launch request."
                }
            }
        }

        private suspend fun executeSpokenAppLaunch(
            context: Context,
            spokenText: String,
            preferredLanguage: VoiceLanguageMode?,
            speakFeedback: Boolean,
            recordHistory: Boolean
        ): CommandProcessingSnapshot {
            val budsApp = context.applicationContext as? BudsAiApplication
            val settings = budsApp?.repository?.currentSettings()
            val aliases = budsApp?.repository?.getAliasesSnapshot().orEmpty()
            val wakePhrase = settings?.wakeWord?.wakePhrase ?: "Hey Gamma"
            val commandEngine = budsApp?.commandEngine ?: NaturalLanguageCommandEngine()

            val normalized = LanguageManager.normalizeInputTranscript(spokenText)
            val detectedLanguage = preferredLanguage ?: LanguageManager.detectLanguagePattern(normalized)
            val earbudsConnected = budsApp?.bluetoothAudioManager?.refreshState()?.isConnected == true

            val installedApps = queryLaunchableApps(context.packageManager, context.packageName)
            val resolution = resolveSpokenAppLaunchIntent(
                spokenText = normalized,
                installedApps = installedApps,
                customAliases = aliases,
                wakePhrase = wakePhrase,
                commandEngine = commandEngine
            )

            var launchedApp: InstalledAppInfo? = null
            var outcome: ActionOutcome = ActionOutcome(false, "")

            when (resolution) {
                is AppLaunchResolution.LaunchApp -> {
                    outcome = launchPackageWithPackageManager(context, resolution.app)
                    if (outcome.success) {
                        launchedApp = resolution.app
                    }
                }

                is AppLaunchResolution.LaunchSystemShortcut -> {
                    when (resolution.shortcut) {
                        SystemShortcutTarget.SETTINGS -> {
                            outcome = launchSystemIntent(
                                context = context,
                                intent = Intent(Settings.ACTION_SETTINGS),
                                label = "Settings"
                            )
                            if (outcome.success) {
                                launchedApp = InstalledAppInfo("Settings", "com.android.settings", "settings")
                            }
                        }
                        SystemShortcutTarget.CAMERA -> {
                            outcome = launchSystemIntent(
                                context = context,
                                intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                                label = "Camera"
                            )
                            if (outcome.success) {
                                launchedApp = InstalledAppInfo("Camera", "android.camera", "camera")
                            }
                        }
                        SystemShortcutTarget.BUDS_AI_PDF -> {
                            outcome = ActionOutcome(true, "Opening built-in BUDS AI PDF Reader.")
                        }
                    }
                }

                is AppLaunchResolution.AppNotInstalled -> {
                    // Direct PackageManager.getLaunchIntentForPackage fallback for known package hints
                    val directMatch = resolveDirectKnownPackage(context.packageManager, resolution.query)
                    if (directMatch != null) {
                        outcome = launchPackageWithPackageManager(context, directMatch)
                        if (outcome.success) {
                            launchedApp = directMatch
                        }
                    } else {
                        outcome = ActionOutcome(
                            success = false,
                            message = formatSpokenResponse(resolution, detectedLanguage, launchSucceeded = false)
                        )
                    }
                }

                is AppLaunchResolution.AmbiguousApps,
                is AppLaunchResolution.NotAnAppLaunchIntent -> {
                    outcome = ActionOutcome(
                        success = false,
                        message = formatSpokenResponse(resolution, detectedLanguage, launchSucceeded = false)
                    )
                }
            }

            val effectiveResolution = if (resolution is AppLaunchResolution.AppNotInstalled && launchedApp != null) {
                AppLaunchResolution.LaunchApp(
                    app = launchedApp,
                    parsedCommand = resolution.parsedCommand,
                    spokenQuery = resolution.query
                )
            } else {
                resolution
            }

            val spokenResponse = if (outcome.success) {
                formatSpokenResponse(effectiveResolution, detectedLanguage, launchSucceeded = true)
            } else {
                formatSpokenResponse(
                    effectiveResolution,
                    detectedLanguage,
                    launchSucceeded = false,
                    failureReason = outcome.message.takeIf { it.isNotBlank() }
                )
            }

            if (launchedApp != null && outcome.success) {
                budsApp?.repository?.recordAppLaunch(launchedApp.packageName, launchedApp.label)
            }

            val parsedCategory = when (effectiveResolution) {
                is AppLaunchResolution.LaunchApp -> effectiveResolution.parsedCommand.category
                is AppLaunchResolution.LaunchSystemShortcut -> effectiveResolution.parsedCommand.category
                is AppLaunchResolution.AmbiguousApps -> effectiveResolution.parsedCommand.category
                is AppLaunchResolution.AppNotInstalled -> effectiveResolution.parsedCommand.category
                is AppLaunchResolution.NotAnAppLaunchIntent -> effectiveResolution.parsedCommand.category
            }

            if (recordHistory) {
                budsApp?.repository?.recordCommand(
                    rawTranscript = spokenText,
                    category = parsedCategory.name,
                    response = spokenResponse,
                    languageTag = detectedLanguage.localeTag,
                    confidence = 0.94f,
                    succeeded = outcome.success
                )
            }

            val snapshot = CommandProcessingSnapshot(
                rawSpokenText = spokenText,
                normalizedText = normalized,
                detectedLanguage = detectedLanguage,
                parsedCategory = parsedCategory,
                resolution = effectiveResolution,
                launchedApp = launchedApp,
                succeeded = outcome.success,
                spokenFeedback = spokenResponse,
                limitationNote = outcome.limitationNote,
                earbudsConnected = earbudsConnected,
                processedAtMs = System.currentTimeMillis()
            )
            _lastSnapshot.value = snapshot

            if (speakFeedback && spokenResponse.isNotBlank()) {
                budsApp?.languageManager?.speak(
                    text = spokenResponse,
                    languageMode = detectedLanguage
                )
            }

            return snapshot
        }

        private fun launchPackageWithPackageManager(
            context: Context,
            app: InstalledAppInfo
        ): ActionOutcome {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(app.packageName)
                ?: return ActionOutcome(
                    success = false,
                    message = "${app.label} cannot be launched directly by Android."
                )
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(launchIntent)
                ActionOutcome(true, "Opening ${app.label}.")
            }.getOrElse { error ->
                ActionOutcome(
                    success = false,
                    message = "Could not open ${app.label}.",
                    limitationNote = error.localizedMessage
                        ?: "Android restricted launching an external app from the background."
                )
            }
        }

        private fun launchSystemIntent(
            context: Context,
            intent: Intent,
            label: String
        ): ActionOutcome {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(intent)
                ActionOutcome(true, "Opening $label.")
            }.getOrElse { error ->
                ActionOutcome(
                    success = false,
                    message = "Unable to open $label on this device.",
                    limitationNote = error.localizedMessage
                )
            }
        }

        private fun resolveDirectKnownPackage(
            packageManager: PackageManager,
            query: String
        ): InstalledAppInfo? {
            val clean = query.trim().lowercase(Locale.ROOT)
            val candidates = KNOWN_PACKAGE_HINTS[clean].orEmpty()
            for (pkg in candidates) {
                val launchIntent = runCatching {
                    packageManager.getLaunchIntentForPackage(pkg)
                }.getOrNull()
                if (launchIntent != null) {
                    val resolvedLabel = runCatching {
                        val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                        } else {
                            @Suppress("DEPRECATION")
                            packageManager.getApplicationInfo(pkg, 0)
                        }
                        packageManager.getApplicationLabel(appInfo).toString().trim()
                    }.getOrNull().takeUnless { it.isNullOrBlank() } ?: query
                    return InstalledAppInfo(
                        label = resolvedLabel,
                        packageName = pkg,
                        normalizedLabel = resolvedLabel.lowercase(Locale.ROOT)
                    )
                }
            }
            return null
        }

        private fun matchWithPackageHints(
            query: String,
            installedApps: List<InstalledAppInfo>
        ): AppMatchResult {
            val clean = query.trim().lowercase(Locale.ROOT)
            if (clean.isEmpty()) return AppMatchResult.NotFound(query)

            installedApps.firstOrNull { it.normalizedLabel == clean }?.let {
                return AppMatchResult.ExactMatch(it)
            }

            KNOWN_PACKAGE_HINTS[clean]?.forEach { hintPkg ->
                installedApps.firstOrNull { it.packageName == hintPkg }?.let {
                    return AppMatchResult.ExactMatch(it)
                }
            }

            return AppLauncherEngine.matchQuery(query, installedApps)
        }

        private fun extractRawAppPhrase(normalized: String, wakePhrase: String): String {
            var working = normalized
                .lowercase(Locale.ROOT)
                .replace(Regex("[.,!?।\"']"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

            val prefixes = listOf(wakePhrase.lowercase(Locale.ROOT), "hey gamma", "hey gama", "ok gamma", "he gamma")
                .filter { it.isNotBlank() }
                .distinct()
            for (prefix in prefixes) {
                if (working.startsWith("$prefix ")) {
                    working = working.removePrefix(prefix).trim()
                    break
                }
            }

            var padded = " $working "
            for (verb in OPEN_ACTION_VERBS.sortedByDescending { it.length }) {
                padded = padded.replace(" $verb ", " ")
            }
            return padded.replace(Regex("\\s+"), " ").trim()
        }
    }
}
