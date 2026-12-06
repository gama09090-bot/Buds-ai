package com.example.budsai.core.command

import com.example.budsai.data.preferences.VoiceLanguageMode
import com.example.budsai.features.applications.AppDeepLinkSpec
import com.example.budsai.features.applications.InstalledAppInfo
import com.example.budsai.features.files.RankedLocalFileMatch
import com.example.budsai.features.media.YouTubeSmartSearchEngine
import com.example.budsai.features.media.YouTubeVideoCandidate

enum class ConfirmationDecision {
    APPROVE,
    NEXT,
    CANCEL,
    UNRECOGNIZED
}

sealed interface PendingConfirmationTarget {
    val totalCandidates: Int
    val activeIndex: Int

    data class YouTubeVideo(
        val candidates: List<YouTubeVideoCandidate>,
        override val activeIndex: Int = 0,
        val fallbackSearchQuery: String
    ) : PendingConfirmationTarget {
        override val totalCandidates: Int get() = candidates.size
        val activeCandidate: YouTubeVideoCandidate get() = candidates[activeIndex.coerceIn(0, candidates.lastIndex)]
    }

    data class YouTubeFallbackSearch(
        val query: String
    ) : PendingConfirmationTarget {
        override val totalCandidates: Int get() = 1
        override val activeIndex: Int get() = 0
    }

    data class LocalFile(
        val candidates: List<RankedLocalFileMatch>,
        override val activeIndex: Int = 0,
        val query: String
    ) : PendingConfirmationTarget {
        override val totalCandidates: Int get() = candidates.size
        val activeMatch: RankedLocalFileMatch get() = candidates[activeIndex.coerceIn(0, candidates.lastIndex)]
    }

    data class AppLaunch(
        val candidates: List<InstalledAppInfo>,
        override val activeIndex: Int = 0,
        val spokenQuery: String
    ) : PendingConfirmationTarget {
        override val totalCandidates: Int get() = candidates.size
        val activeApp: InstalledAppInfo get() = candidates[activeIndex.coerceIn(0, candidates.lastIndex)]
    }

    data class LocalSong(
        val candidates: List<RankedLocalFileMatch>,
        override val activeIndex: Int = 0,
        val query: String
    ) : PendingConfirmationTarget {
        override val totalCandidates: Int get() = candidates.size
        val activeSong: RankedLocalFileMatch get() = candidates[activeIndex.coerceIn(0, candidates.lastIndex)]
    }

    data class AppDeepLink(
        val spec: AppDeepLinkSpec
    ) : PendingConfirmationTarget {
        override val totalCandidates: Int get() = 1
        override val activeIndex: Int get() = 0
    }

    data class GuidedMessageSend(
        val appName: String,
        val contactName: String,
        val messageBody: String
    ) : PendingConfirmationTarget {
        override val totalCandidates: Int get() = 1
        override val activeIndex: Int get() = 0
    }

    data class SensitiveSettingChange(
        val settingLabel: String,
        val command: ParsedCommand
    ) : PendingConfirmationTarget {
        override val totalCandidates: Int get() = 1
        override val activeIndex: Int get() = 0
    }
}

data class PreActionConfirmationUiState(
    val target: PendingConfirmationTarget,
    val promptText: String,
    val notificationSummary: String,
    val remainingSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    val totalSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    val isSpeakingPrompt: Boolean = true,
    val isListeningForConfirmation: Boolean = false
) {
    companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 8
    }
}

/**
 * Pure, deterministic classifier and bilingual prompt builder for the Mandatory Pre-Action
 * Permission & Confirmation Gate. Runs 100% locally with zero network or external AI models.
 */
object PreActionConfirmationEngine {

    private val approveTokens = setOf(
        "haan", "ha", "han", "yes", "yeah", "yep", "ok", "okay", "sure", "go",
        "chalao", "chala", "chalaye", "play", "kholo", "khol", "open", "start",
        "theek", "thik", "bilkul", "confirm", "approved", "done", "kar",
        "हाँ", "हां", "खोलो", "चलाओ", "ठीक", "जी"
    )

    private val approvePhrases = listOf(
        "play karo", "open karo", "chala do", "khol do", "kar do",
        "theek hai", "thik hai", "haan chalao", "haan kholo", "yes play",
        "yes open", "go ahead", "ok play", "ok open", "जी हां", "चला दो", "खोल दो"
    )

    private val nextTokens = setOf(
        "next", "agla", "agle", "doosra", "dusra", "second", "other", "another",
        "wrong", "skip", "change", "badlo", "aur",
        "अगला", "दूसरा", "गलत"
    )

    private val nextPhrases = listOf(
        "next match", "agla dikhao", "dusra dikhao", "doosra dikhao", "aur dikhao",
        "ye nahi", "yeh nahi", "wrong one", "not this", "dusra wala", "doosra wala",
        "दूसरा दिखाओ", "अगला दिखाओ"
    )

    private val cancelTokens = setOf(
        "nahi", "nahin", "no", "nope", "cancel", "ruko", "stop", "band", "mat",
        "abort", "rehne", "chodo", "chhodo", "dismiss", "close",
        "नहीं", "रुको", "बंद", "रद्द"
    )

    private val cancelPhrases = listOf(
        "band karo", "mat kholo", "mat chalao", "rehne do", "cancel karo",
        "stop it", "don't open", "dont open", "do not open", "don't play",
        "dont play", "no thanks", "नहीं चाहिए", "मत खोलो", "मत चलाओ"
    )

    /**
     * Inspects up to top-5 SpeechRecognizer candidates and classifies the user's hands-free
     * confirmation intent with fuzzy Levenshtein resilience for short Hinglish/English words.
     */
    fun classifyConfirmationUtterance(candidates: List<String>): ConfirmationDecision {
        val cleanedCandidates = candidates
            .take(5)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }

        if (cleanedCandidates.isEmpty()) return ConfirmationDecision.UNRECOGNIZED

        // Pass 1: Exact phrase priority (check Next & Cancel before generic Approve so "mat kholo" -> CANCEL)
        for (raw in cleanedCandidates) {
            if (nextPhrases.any { raw.contains(it) }) return ConfirmationDecision.NEXT
            if (cancelPhrases.any { raw.contains(it) }) return ConfirmationDecision.CANCEL
            if (approvePhrases.any { raw.contains(it) }) return ConfirmationDecision.APPROVE
        }

        // Pass 2: Token & fuzzy token matching across top candidates
        for (raw in cleanedCandidates) {
            val tokens = raw.split(Regex("[\\s,.;:!?]+")).filter { it.isNotBlank() }
            if (tokens.any { it in nextTokens || fuzzyMatchInSet(it, nextTokens) }) {
                return ConfirmationDecision.NEXT
            }
            if (tokens.any { it in cancelTokens || fuzzyMatchInSet(it, cancelTokens) }) {
                return ConfirmationDecision.CANCEL
            }
            if (tokens.any { it in approveTokens || fuzzyMatchInSet(it, approveTokens) }) {
                return ConfirmationDecision.APPROVE
            }
        }

        return ConfirmationDecision.UNRECOGNIZED
    }

    private fun fuzzyMatchInSet(token: String, dictionary: Set<String>): Boolean {
        if (token.length < 3) return false
        return dictionary.any { word ->
            word.length >= 4 && FuzzyPhoneticMatcher.levenshteinDistance(token, word) <= 1
        }
    }

    fun buildConfirmationPrompt(
        target: PendingConfirmationTarget,
        language: VoiceLanguageMode
    ): String {
        val isEnglishOnly = language == VoiceLanguageMode.ENGLISH
        return when (target) {
            is PendingConfirmationTarget.YouTubeVideo -> {
                val video = target.activeCandidate
                val cleanTitle = video.title.take(72)
                val viewsLabel = YouTubeSmartSearchEngine.formatViewCount(video.viewCount)
                val viewsClause = if (video.viewCount > 0L) {
                    if (isEnglishOnly) " with $viewsLabel views" else ", $viewsLabel views ke saath"
                } else {
                    ""
                }
                val channelClause = if (video.channelName.isNotBlank() && video.channelName != "YouTube") {
                    if (isEnglishOnly) " by ${video.channelName}" else " (${video.channelName})"
                } else {
                    ""
                }
                val nextHint = if (target.totalCandidates > 1) {
                    if (isEnglishOnly) " Say Yes to play, Next for another match, or Cancel."
                    else " Kya main ise play karoon? Haan, Next, ya Cancel boliye."
                } else {
                    if (isEnglishOnly) " Should I play it? Say Yes or Cancel."
                    else " Kya main ise play karoon? Haan ya Cancel boliye."
                }
                if (isEnglishOnly) {
                    "I found $cleanTitle$channelClause$viewsClause.$nextHint"
                } else {
                    "Mujhe $cleanTitle$channelClause mila$viewsClause.$nextHint"
                }
            }

            is PendingConfirmationTarget.YouTubeFallbackSearch -> {
                if (isEnglishOnly) {
                    "Top video ranking is unavailable right now. Should I open YouTube search for ${target.query}? Say Yes or Cancel."
                } else {
                    "Video list fetch nahi ho paayi. Kya main YouTube search mein ${target.query} khol doon? Haan ya Cancel boliye."
                }
            }

            is PendingConfirmationTarget.LocalFile -> {
                val match = target.activeMatch
                val file = match.file
                val pct = match.matchPercent.coerceIn(60, 100)
                val nextHint = if (target.totalCandidates > 1) {
                    if (isEnglishOnly) " Say Open, Next for another file, or Cancel."
                    else " Kya main ise open karoon? Haan, Next, ya Cancel boliye."
                } else {
                    if (isEnglishOnly) " Should I open it? Say Yes or Cancel."
                    else " Kya main ise open karoon? Haan ya Cancel boliye."
                }
                if (isEnglishOnly) {
                    "I found ${file.displayName} in ${file.parentFolder}, $pct percent match.$nextHint"
                } else {
                    "Mujhe ${file.parentFolder} mein ${file.displayName} file mili hai.$nextHint"
                }
            }

            is PendingConfirmationTarget.AppLaunch -> {
                val app = target.activeApp
                val nextHint = if (target.totalCandidates > 1) {
                    if (isEnglishOnly) " Say Open, Next for another app, or Cancel."
                    else " Kya main ise open karoon? Haan, Next, ya Cancel boliye."
                } else {
                    if (isEnglishOnly) " Should I open ${app.label}? Say Yes or Cancel."
                    else " Kya main ${app.label} open karoon? Haan ya Cancel boliye."
                }
                if (isEnglishOnly) {
                    "I found ${app.label} on your device.$nextHint"
                } else {
                    "Aapke phone mein ${app.label} app mila hai.$nextHint"
                }
            }

            is PendingConfirmationTarget.LocalSong -> {
                val song = target.activeSong.file
                val nextHint = if (target.totalCandidates > 1) {
                    if (isEnglishOnly) " Say Play, Next, or Cancel."
                    else " Kya main yeh song play karoon? Haan, Next, ya Cancel boliye."
                } else {
                    if (isEnglishOnly) " Should I play it? Say Yes or Cancel."
                    else " Kya main yeh song play karoon? Haan ya Cancel boliye."
                }
                if (isEnglishOnly) {
                    "Found local song ${song.displayName} in ${song.parentFolder}.$nextHint"
                } else {
                    "Phone mein ${song.displayName} mila hai.$nextHint"
                }
            }

            is PendingConfirmationTarget.AppDeepLink -> {
                if (isEnglishOnly) {
                    "Open ${target.spec.appLabel} and search for ${target.spec.query}? Say Yes or Cancel."
                } else {
                    "Kya main ${target.spec.appLabel} mein ${target.spec.query} khol doon? Haan ya Cancel boliye."
                }
            }

            is PendingConfirmationTarget.GuidedMessageSend -> {
                if (isEnglishOnly) {
                    "Should I send '${target.messageBody}' to ${target.contactName} on ${target.appName}? Say Yes to send or Cancel."
                } else {
                    "Kya main ${target.contactName} ko '${target.messageBody}' send karoon? Haan ya Cancel boliye."
                }
            }

            is PendingConfirmationTarget.SensitiveSettingChange -> {
                if (isEnglishOnly) {
                    "Confirm ${target.settingLabel}? Say Yes or Cancel."
                } else {
                    "Kya main ${target.settingLabel} kar doon? Haan ya Cancel boliye."
                }
            }
        }
    }

    fun buildNotificationSummary(target: PendingConfirmationTarget): String = when (target) {
        is PendingConfirmationTarget.YouTubeVideo -> {
            val v = target.activeCandidate
            val views = YouTubeSmartSearchEngine.formatViewCount(v.viewCount)
            "(${target.activeIndex + 1}/${target.totalCandidates}) ${v.title} • $views views"
        }
        is PendingConfirmationTarget.YouTubeFallbackSearch ->
            "Open YouTube search for \"${target.query}\"?"
        is PendingConfirmationTarget.LocalFile -> {
            val m = target.activeMatch
            val pct = m.matchPercent.coerceIn(60, 100)
            "(${target.activeIndex + 1}/${target.totalCandidates}) ${m.file.displayName} • $pct% match (${m.file.parentFolder})"
        }
        is PendingConfirmationTarget.AppLaunch -> {
            val a = target.activeApp
            "(${target.activeIndex + 1}/${target.totalCandidates}) Open ${a.label}?"
        }
        is PendingConfirmationTarget.LocalSong -> {
            val s = target.activeSong
            "(${target.activeIndex + 1}/${target.totalCandidates}) Play ${s.file.displayName} (${s.file.parentFolder})"
        }
        is PendingConfirmationTarget.AppDeepLink ->
            "Search \"${target.spec.query}\" in ${target.spec.appLabel}?"
        is PendingConfirmationTarget.GuidedMessageSend ->
            "Send '${target.messageBody}' to ${target.contactName}?"
        is PendingConfirmationTarget.SensitiveSettingChange ->
            "Confirm: ${target.settingLabel}?"
    }
}
