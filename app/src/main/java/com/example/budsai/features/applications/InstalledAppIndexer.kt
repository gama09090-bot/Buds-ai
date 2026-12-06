package com.example.budsai.features.applications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import java.net.URLEncoder
import com.example.budsai.core.command.FuzzyPhoneticMatcher
import com.example.budsai.features.media.ActionOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class IndexedAppEntry(
    val label: String,
    val packageName: String,
    val normalizedLabel: String,
    val normalizedTokens: List<String>,
    val aliases: Set<String>
) {
    fun toInstalledAppInfo(): InstalledAppInfo = InstalledAppInfo(
        label = label,
        packageName = packageName,
        normalizedLabel = normalizedLabel
    )
}

data class RankedAppMatch(
    val entry: IndexedAppEntry,
    val confidence: Float,
    val matchedBy: String = ""
) {
    val appInfo: InstalledAppInfo get() = entry.toInstalledAppInfo()
}

data class AppDeepLinkSpec(
    val appLabel: String,
    val targetPackage: String?,
    val query: String,
    val uriString: String,
    val action: String = Intent.ACTION_VIEW
)

/**
 * Ultra-low-latency in-memory Universal App Recognizer & Indexer.
 *
 * - Pre-caches all launchable installed apps (`PackageManager.queryIntentActivities`) with
 *   normalized tokens and Hinglish/short aliases ("wa", "insta", "yt", "np", "gallery", "files", "settings").
 * - Auto-refreshes whenever apps are installed, updated, or uninstalled (`ACTION_PACKAGE_ADDED`/`REMOVED`).
 * - Ranks fuzzy matches (Levenshtein >= 0.65) across top 5 `SpeechRecognizer` candidates with
 *   calibrated confidence scores so matches < 0.85 automatically trigger the Pre-Action Confirmation Gate.
 * - Resolves deep-link intents when a query is attached (e.g., "Chrome mein weather search karo",
 *   "Maps mein Jaipur dikhao").
 */
class InstalledAppIndexer(context: Context) {

    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _cachedApps = MutableStateFlow<List<IndexedAppEntry>>(emptyList())
    val cachedApps: StateFlow<List<IndexedAppEntry>> = _cachedApps.asStateFlow()

    private var receiverRegistered = false

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_PACKAGE_ADDED ||
                action == Intent.ACTION_PACKAGE_REMOVED ||
                action == Intent.ACTION_PACKAGE_REPLACED
            ) {
                refreshAsync()
            }
        }
    }

    fun startMonitoring() {
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
            runCatching {
                ContextCompat.registerReceiver(
                    appContext,
                    packageChangeReceiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED
                )
                receiverRegistered = true
            }
        }
        refreshAsync()
    }

    fun stopMonitoring() {
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(packageChangeReceiver) }
            receiverRegistered = false
        }
        scope.cancel()
    }

    fun refreshAsync() {
        scope.launch {
            refreshNow()
        }
    }

    fun refreshNow(): List<IndexedAppEntry> {
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(mainIntent, 0)
            }
        }.getOrDefault(emptyList())

        val indexed = resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == appContext.packageName) return@mapNotNull null
            val label = info.loadLabel(packageManager).toString().trim()
            if (label.isEmpty()) return@mapNotNull null
            buildEntry(label = label, packageName = pkg)
        }
            .distinctBy { it.packageName }
            .sortedBy { it.normalizedLabel }

        _cachedApps.value = indexed
        return indexed
    }

    fun getSnapshotOrRefresh(): List<IndexedAppEntry> {
        val current = _cachedApps.value
        return if (current.isNotEmpty()) current else refreshNow()
    }

    fun findTopMatches(
        candidates: List<String>,
        limit: Int = 3
    ): List<RankedAppMatch> = rankMatchesAcrossCandidates(
        candidates = candidates,
        indexedApps = getSnapshotOrRefresh(),
        limit = limit
    )

    fun launchDeepLink(spec: AppDeepLinkSpec): ActionOutcome {
        val uri = Uri.parse(spec.uriString)
        val primaryIntent = Intent(spec.action, uri).apply {
            if (!spec.targetPackage.isNullOrBlank()) {
                setPackage(spec.targetPackage)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launchedPrimary = runCatching {
            appContext.startActivity(primaryIntent)
            true
        }.getOrDefault(false)

        if (launchedPrimary) {
            return ActionOutcome(true, "Opening \"${spec.query}\" in ${spec.appLabel}.")
        }

        // Fallback without strict package pinning
        val fallbackLaunched = runCatching {
            appContext.startActivity(Intent(spec.action, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)

        return if (fallbackLaunched) {
            ActionOutcome(true, "Opened \"${spec.query}\" via system handler.")
        } else {
            ActionOutcome(false, "Could not open \"${spec.query}\" in ${spec.appLabel}.")
        }
    }

    companion object {
        const val MIN_FUZZY_SCORE = 0.65f
        const val HIGH_CONFIDENCE_THRESHOLD = 0.85f

        /**
         * Built-in Hinglish + short-code aliases mapped to package patterns / canonical labels.
         */
        val PACKAGE_TO_ALIASES: Map<String, Set<String>> = mapOf(
            "com.whatsapp" to setOf("wa", "whatsapp", "whats app", "watsapp", "व्हाट्सएप", "वाट्सएप"),
            "com.whatsapp.w4b" to setOf("wa business", "whatsapp business", "w4b"),
            "com.instagram.android" to setOf("insta", "ig", "instagram", "इंस्टाग्राम"),
            "com.google.android.youtube" to setOf("yt", "youtube", "utube", "you tube", "यूट्यूब"),
            "org.schabi.newpipe" to setOf("np", "newpipe", "new pipe", "न्यूपाइप"),
            "org.schabi.newpipe.debug" to setOf("np", "newpipe"),
            "com.android.chrome" to setOf("chrome", "browser", "google chrome", "क्रोम"),
            "com.google.android.apps.maps" to setOf("maps", "google maps", "map", "navigation", "मैप्स"),
            "com.google.android.apps.photos" to setOf("gallery", "photos", "google photos", "गैलरी", "फोटो"),
            "com.sec.android.gallery3d" to setOf("gallery", "photos", "गैलरी"),
            "com.miui.gallery" to setOf("gallery", "photos", "गैलरी"),
            "com.coloros.gallery3d" to setOf("gallery", "photos", "गैलरी"),
            "com.google.android.apps.nbu.files" to setOf("files", "file manager", "my files", "फाइल मैनेजर"),
            "com.sec.android.app.myfiles" to setOf("files", "file manager", "my files", "फाइल मैनेजर"),
            "com.mi.android.globalFileexplorer" to setOf("files", "file manager", "फाइल मैनेजर"),
            "com.android.settings" to setOf("settings", "setting", "सेटिंग्स", "सेटिंग"),
            "com.spotify.music" to setOf("spotify", "spoty", "स्पॉटिफाई"),
            "org.telegram.messenger" to setOf("tg", "telegram", "टेलीग्राम"),
            "com.google.android.gm" to setOf("gmail", "mail", "email", "जीमेल"),
            "com.google.android.apps.docs" to setOf("drive", "google drive", "ड्राइव"),
            "com.android.vending" to setOf("play store", "playstore", "store", "प्ले स्टोर"),
            "com.google.android.dialer" to setOf("phone", "dialer", "call", "फोन"),
            "com.google.android.apps.messaging" to setOf("messages", "sms", "msg", "मैसेज")
        )

        private val LABEL_KEYWORD_ALIASES: Map<String, Set<String>> = mapOf(
            "gallery" to setOf("gallery", "photos", "photo", "गैलरी"),
            "photos" to setOf("gallery", "photos", "photo", "गैलरी"),
            "files" to setOf("files", "file manager", "storage", "फाइल मैनेजर"),
            "file manager" to setOf("files", "file manager", "फाइल मैनेजर"),
            "settings" to setOf("settings", "setting", "सेटिंग्स"),
            "camera" to setOf("camera", "cam", "कैमरा"),
            "calculator" to setOf("calc", "calculator", "कैलकुलेटर"),
            "clock" to setOf("clock", "alarm", "timer", "घड़ी"),
            "notes" to setOf("notes", "note", "keep", "नोट्स"),
            "contacts" to setOf("contacts", "contact", "कॉन्टैक्ट्स")
        )

        fun buildEntry(label: String, packageName: String): IndexedAppEntry {
            val norm = label.trim().lowercase()
            val tokens = norm.split(Regex("[\\s._-]+")).filter { it.isNotBlank() }
            val aliases = mutableSetOf<String>()
            aliases += norm
            PACKAGE_TO_ALIASES[packageName]?.let { aliases.addAll(it) }
            LABEL_KEYWORD_ALIASES.forEach { (keyword, extra) ->
                if (norm.contains(keyword)) aliases.addAll(extra)
            }
            val pkgTail = packageName.lowercase().substringAfterLast('.')
            if (pkgTail.length >= 3) aliases += pkgTail
            return IndexedAppEntry(
                label = label.trim(),
                packageName = packageName,
                normalizedLabel = norm,
                normalizedTokens = tokens,
                aliases = aliases
            )
        }

        /**
         * Scores installed apps across up to 5 SpeechRecognizer candidates using exact alias lookup,
         * prefix/substring containment, and bounded Levenshtein fuzzy similarity (>= 0.65).
         */
        fun rankMatchesAcrossCandidates(
            candidates: List<String>,
            indexedApps: List<IndexedAppEntry>,
            limit: Int = 3
        ): List<RankedAppMatch> {
            val cleanedCandidates = candidates
                .take(5)
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .distinct()
            if (cleanedCandidates.isEmpty() || indexedApps.isEmpty()) return emptyList()

            val bestByPackage = LinkedHashMap<String, RankedAppMatch>()

            cleanedCandidates.forEachIndexed { candIdx, rawCand ->
                val rewritten = FuzzyPhoneticMatcher.applyPhoneticAndFuzzyRewrite(rawCand).ifBlank { rawCand }
                val queries = listOf(rawCand, rewritten).distinct()
                val candRankPenalty = candIdx * 0.015f

                for (entry in indexedApps) {
                    var bestScoreForApp = 0f
                    var bestReason = ""

                    for (q in queries) {
                        val (score, reason) = scoreAppAgainstQuery(entry, q)
                        val adjusted = (score - candRankPenalty).coerceIn(0f, 1f)
                        if (adjusted > bestScoreForApp) {
                            bestScoreForApp = adjusted
                            bestReason = reason
                        }
                    }

                    if (bestScoreForApp >= MIN_FUZZY_SCORE) {
                        val prev = bestByPackage[entry.packageName]
                        if (prev == null || bestScoreForApp > prev.confidence) {
                            bestByPackage[entry.packageName] = RankedAppMatch(
                                entry = entry,
                                confidence = bestScoreForApp,
                                matchedBy = bestReason
                            )
                        }
                    }
                }
            }

            return bestByPackage.values
                .sortedByDescending { it.confidence }
                .take(limit)
        }

        private fun scoreAppAgainstQuery(entry: IndexedAppEntry, query: String): Pair<Float, String> {
            if (query.isBlank()) return 0f to ""
            if (entry.normalizedLabel == query) return 1.0f to "exact"
            if (query in entry.aliases) return 0.96f to "alias"
            if (entry.normalizedLabel.startsWith(query) && query.length >= 2) return 0.91f to "prefix"
            if (entry.aliases.any { it.startsWith(query) && query.length >= 3 }) return 0.88f to "alias_prefix"
            if (query.length >= 3 && entry.normalizedLabel.contains(query)) return 0.85f to "contains"

            val fullSim = FuzzyPhoneticMatcher.similarity(query, entry.normalizedLabel)
            val bestAliasSim = entry.aliases.maxOfOrNull { alias ->
                if (alias.length < 3) 0f else FuzzyPhoneticMatcher.similarity(query, alias)
            } ?: 0f

            val queryTokens = query.split(Regex("\\s+")).filter { it.length >= 2 }
            val tokenSim = if (queryTokens.isNotEmpty() && entry.normalizedTokens.isNotEmpty()) {
                queryTokens.map { qt ->
                    entry.normalizedTokens.maxOf { lt -> FuzzyPhoneticMatcher.similarity(qt, lt) }
                }.average().toFloat() * 0.93f
            } else {
                0f
            }

            val best = maxOf(fullSim, bestAliasSim * 0.96f, tokenSim)
            return best to "fuzzy"
        }

        /**
         * Resolves deep-link intents for app-scoped search commands such as:
         * - "Chrome mein weather search karo" -> Google search in Chrome
         * - "Maps mein Jaipur dikhao" -> geo:0,0?q=Jaipur in Google Maps
         * - "Play Store mein Telegram search karo" -> market://search?q=Telegram
         * - "Spotify mein Arijit Singh chalao" -> spotify:search:...
         */
        fun resolveDeepLinkSpec(
            appQuery: String,
            searchQuery: String,
            installedApps: List<IndexedAppEntry>
        ): AppDeepLinkSpec? {
            val cleanApp = appQuery.trim().lowercase()
            val cleanQuery = searchQuery.trim()
            if (cleanApp.isEmpty() || cleanQuery.isEmpty()) return null
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8").replace("+", "%20")

            return when {
                cleanApp in setOf("chrome", "browser", "google chrome", "क्रोम") -> {
                    val chromePkg = installedApps.firstOrNull { it.packageName == "com.android.chrome" }?.packageName
                    AppDeepLinkSpec(
                        appLabel = "Chrome",
                        targetPackage = chromePkg,
                        query = cleanQuery,
                        uriString = "https://www.google.com/search?q=$encoded"
                    )
                }

                cleanApp in setOf("maps", "google maps", "map", "मैप्स") -> {
                    val mapsPkg = installedApps.firstOrNull {
                        it.packageName == "com.google.android.apps.maps"
                    }?.packageName
                    AppDeepLinkSpec(
                        appLabel = "Google Maps",
                        targetPackage = mapsPkg,
                        query = cleanQuery,
                        uriString = "geo:0,0?q=$encoded"
                    )
                }

                cleanApp in setOf("play store", "playstore", "store", "प्ले स्टोर") -> {
                    val storePkg = installedApps.firstOrNull { it.packageName == "com.android.vending" }?.packageName
                    AppDeepLinkSpec(
                        appLabel = "Play Store",
                        targetPackage = storePkg,
                        query = cleanQuery,
                        uriString = "https://play.google.com/store/search?q=$encoded&c=apps"
                    )
                }

                cleanApp in setOf("spotify", "स्पॉटिफाई") -> {
                    val spotifyPkg = installedApps.firstOrNull { it.packageName == "com.spotify.music" }?.packageName
                    AppDeepLinkSpec(
                        appLabel = "Spotify",
                        targetPackage = spotifyPkg,
                        query = cleanQuery,
                        uriString = "https://open.spotify.com/search/$encoded"
                    )
                }

                cleanApp in setOf("youtube", "yt", "utube", "यूट्यूब") -> {
                    val ytPkg = installedApps.firstOrNull { it.packageName == "com.google.android.youtube" }?.packageName
                    AppDeepLinkSpec(
                        appLabel = "YouTube",
                        targetPackage = ytPkg,
                        query = cleanQuery,
                        uriString = "https://www.youtube.com/results?search_query=$encoded"
                    )
                }

                else -> {
                    // Generic fallback: if the app is installed, open Google search with the app name or launch it
                    val matched = rankMatchesAcrossCandidates(listOf(cleanApp), installedApps, limit = 1).firstOrNull()
                    if (matched != null) {
                        val combinedEncoded = URLEncoder.encode("${matched.entry.label} $cleanQuery", "UTF-8").replace("+", "%20")
                        AppDeepLinkSpec(
                            appLabel = matched.entry.label,
                            targetPackage = matched.entry.packageName,
                            query = cleanQuery,
                            uriString = "https://www.google.com/search?q=$combinedEncoded"
                        )
                    } else {
                        null
                    }
                }
            }
        }
    }
}
