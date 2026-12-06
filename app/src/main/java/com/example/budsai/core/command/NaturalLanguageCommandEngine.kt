package com.example.budsai.core.command

import com.example.budsai.data.database.CustomAliasEntity

/**
 * 100% offline-first, deterministic rule-based Natural Language Command Engine
 * supporting Hindi (Devanagari & Romanized), English, Hinglish, and user-defined custom aliases.
 */
class NaturalLanguageCommandEngine {

    private val appAliases: Map<String, String> = mapOf(
        "whatsapp" to "WhatsApp",
        "whats app" to "WhatsApp",
        "व्हाट्सएप" to "WhatsApp",
        "वाट्सएप" to "WhatsApp",
        "youtube" to "YouTube",
        "you tube" to "YouTube",
        "यूट्यूब" to "YouTube",
        "chrome" to "Chrome",
        "क्रोम" to "Chrome",
        "browser" to "Chrome",
        "instagram" to "Instagram",
        "इंस्टाग्राम" to "Instagram",
        "insta" to "Instagram",
        "camera" to "Camera",
        "कैमरा" to "Camera",
        "settings" to "Settings",
        "setting" to "Settings",
        "सेटिंग्स" to "Settings",
        "सेटिंग" to "Settings",
        "spotify" to "Spotify",
        "स्पॉटिफाई" to "Spotify",
        "maps" to "Maps",
        "google maps" to "Maps",
        "मैप्स" to "Maps",
        "gmail" to "Gmail",
        "जीमेल" to "Gmail",
        "telegram" to "Telegram",
        "टेलीग्राम" to "Telegram",
        "calculator" to "Calculator",
        "कैलकुलेटर" to "Calculator",
        "clock" to "Clock",
        "घड़ी" to "Clock",
        "contacts" to "Contacts",
        "gallery" to "Photos",
        "photos" to "Photos",
        "messages" to "Messages",
        "sms" to "Messages",
        "phone" to "Phone",
        "dialer" to "Phone",
        "pdf reader" to "BUDS AI PDF",
        "pdf" to "BUDS AI PDF"
    )

    fun parse(
        input: String,
        customAliases: List<CustomAliasEntity> = emptyList(),
        speechConfidence: Float = 1.0f,
        wakePhrase: String = "Hey Gamma"
    ): ParsedCommand {
        val normalizedOriginal = FuzzyPhoneticMatcher.applySafeMultiWordAliases(normalizeInput(input))
        val direct = parseNormalizedInternal(
            raw = input.trim(),
            normalizedInput = normalizedOriginal,
            customAliases = customAliases,
            speechConfidence = speechConfidence,
            wakePhrase = wakePhrase
        )
        if (direct.category != CommandCategory.UNKNOWN_COMMAND) {
            return direct
        }

        // Pass 2: Apply built-in Hinglish/English phonetic aliases + bounded Levenshtein token rewrite
        val rewritten = FuzzyPhoneticMatcher.applyPhoneticAndFuzzyRewrite(normalizedOriginal)
        if (rewritten.isNotEmpty() && rewritten != normalizedOriginal) {
            val fuzzyTokenResult = parseNormalizedInternal(
                raw = input.trim(),
                normalizedInput = rewritten,
                customAliases = customAliases,
                speechConfidence = (speechConfidence * 0.94f).coerceIn(0.3f, 1.0f),
                wakePhrase = wakePhrase
            )
            if (fuzzyTokenResult.category != CommandCategory.UNKNOWN_COMMAND) {
                return fuzzyTokenResult
            }
        }

        // Pass 3: Whole-phrase Levenshtein fallback against canonical commands
        val strippedForPhrase = stripLeadingWakePhrase(
            rewritten.ifEmpty { normalizedOriginal },
            normalizeInput(wakePhrase)
        )
        FuzzyPhoneticMatcher.matchCanonicalPhrase(strippedForPhrase)?.let { (canonical, sim) ->
            val phraseMatch = parseNormalizedInternal(
                raw = input.trim(),
                normalizedInput = canonical,
                customAliases = customAliases,
                speechConfidence = (speechConfidence * sim).coerceIn(0.45f, 0.95f),
                wakePhrase = wakePhrase
            )
            if (phraseMatch.category != CommandCategory.UNKNOWN_COMMAND) {
                return phraseMatch
            }
        }

        return direct
    }

    /**
     * Evaluates up to the top 5 `SpeechRecognizer.RESULTS_RECOGNITION` candidates using exact rules,
     * Hinglish/English phonetic aliases, and Levenshtein fuzzy matching, picking the highest-value
     * executable command instead of blindly trusting only candidate #1.
     */
    fun parseBestCandidate(
        candidates: List<String>,
        confidenceScores: FloatArray? = null,
        customAliases: List<CustomAliasEntity> = emptyList(),
        wakePhrase: String = "Hey Gamma"
    ): ParsedCommand {
        val topFive = candidates
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(5)

        if (topFive.isEmpty()) {
            return ParsedCommand(CommandCategory.UNKNOWN_COMMAND, "", confidence = 0f)
        }

        var bestParsed: ParsedCommand? = null
        var bestScore = -1f

        topFive.forEachIndexed { index, candidate ->
            val rawSpeechScore = confidenceScores
                ?.getOrNull(index)
                ?.takeIf { it in 0f..1f }
                ?: (0.90f - index * 0.05f).coerceAtLeast(0.65f)

            val parsed = parse(
                input = candidate,
                customAliases = customAliases,
                speechConfidence = rawSpeechScore,
                wakePhrase = wakePhrase
            )

            // Strongly prefer any matched real command over UNKNOWN_COMMAND, with subtle rank tie-breaker
            val rankBonus = (5 - index) * 0.015f
            val intentBonus = when (parsed.category) {
                CommandCategory.UNKNOWN_COMMAND -> 0f
                CommandCategory.WAKE_ASSISTANT -> 0.45f
                else -> 1.0f
            }
            val totalScore = intentBonus + parsed.confidence + rankBonus

            if (totalScore > bestScore) {
                bestScore = totalScore
                bestParsed = parsed
            }
        }

        return bestParsed ?: ParsedCommand(CommandCategory.UNKNOWN_COMMAND, topFive.first(), confidence = 0.2f)
    }

    /**
     * High-level Smart Hinglish Intent & Query Extraction Brain inspecting up to top 5
     * SpeechRecognizer candidates, stripping conversational filler phrases, and returning the
     * canonical [SmartIntentAction], clean core query, file-type hint, and quality modifiers.
     */
    fun extractSmartIntent(
        candidates: List<String>,
        confidenceScores: FloatArray? = null,
        customAliases: List<CustomAliasEntity> = emptyList(),
        wakePhrase: String = "Hey Gamma"
    ): SmartIntentExtraction {
        val parsed = parseBestCandidate(candidates, confidenceScores, customAliases, wakePhrase)
        val action = when (parsed.category) {
            CommandCategory.YOUTUBE_SEARCH -> SmartIntentAction.YOUTUBE_SMART_PLAY
            CommandCategory.LOCAL_FILE_OPEN, CommandCategory.PDF_OPEN -> SmartIntentAction.LOCAL_FILE_OPEN
            CommandCategory.APP_OPEN -> SmartIntentAction.APP_LAUNCH
            CommandCategory.REPLAY_LAST_MEDIA -> SmartIntentAction.REPLAY_LAST_MEDIA
            CommandCategory.REPLAY_LAST_FILE -> SmartIntentAction.REPLAY_LAST_FILE
            else -> SmartIntentAction.SYSTEM_COMMAND
        }
        return SmartIntentExtraction(
            actionIntent = action,
            coreQuery = parsed.target,
            fileTypeHint = parsed.fileTypeHint,
            qualityModifiers = parsed.qualityModifiers,
            parsedCommand = parsed
        )
    }

    private fun parseNormalizedInternal(
        raw: String,
        normalizedInput: String,
        customAliases: List<CustomAliasEntity>,
        speechConfidence: Float,
        wakePhrase: String
    ): ParsedCommand {
        if (raw.isEmpty() || normalizedInput.isEmpty()) {
            return ParsedCommand(CommandCategory.UNKNOWN_COMMAND, raw, confidence = 0f)
        }

        val normalizedWake = normalizeInput(wakePhrase)
        val normalized = stripLeadingWakePhrase(normalizedInput, normalizedWake)

        if (normalized.isEmpty()) {
            return ParsedCommand(
                category = CommandCategory.WAKE_ASSISTANT,
                rawText = raw,
                confidence = confidenceScore(0.98f, speechConfidence)
            )
        }

        // 0. Stop listening / Turn off wake word commands
        if (matchesAny(
                normalized,
                listOf(
                    "turn off listening", "stop listening", "disable wake word", "hey gamma off",
                    "listening band karo", "sunna band karo", "mic band karo", "wake word off"
                )
            )
        ) {
            return ParsedCommand(
                category = CommandCategory.STOP_LISTENING,
                rawText = raw,
                confidence = confidenceScore(0.97f, speechConfidence)
            )
        }

        // 0b. Call the voice assistant directly
        if (matchesAny(
                normalized,
                listOf("call the voice assistant", "wake up assistant", "assistant chalu karo", "voice assistant")
            )
        ) {
            return ParsedCommand(
                category = CommandCategory.WAKE_ASSISTANT,
                rawText = raw,
                confidence = confidenceScore(0.94f, speechConfidence)
            )
        }

        // 0c. Current time queries ("what time is it?", "samay kya hua hai?", "kitne baje hain")
        if (matchesAny(
                normalized,
                listOf(
                    "what time is it", "whats the time", "what is the time", "tell me the time",
                    "time kya", "samay kya", "kitne baje", "समय क्या", "टाइम क्या", "current time"
                )
            )
        ) {
            return ParsedCommand(
                category = CommandCategory.TELL_TIME,
                rawText = raw,
                confidence = confidenceScore(0.96f, speechConfidence)
            )
        }

        // 0d. Today's date queries ("what is today's date", "aaj kya tarikh hai", "आज कौन सी तारीख है")
        if (matchesAny(
                normalized,
                listOf(
                    "what is the date", "whats the date", "todays date", "today date", "tell me the date",
                    "aaj kya tarikh", "aaj ki tarikh", "tarikh kya", "date kya", "aaj ka din",
                    "तारीख क्या", "आज की तारीख", "आज कौन सा दिन"
                )
            )
        ) {
            return ParsedCommand(
                category = CommandCategory.TELL_DATE,
                rawText = raw,
                confidence = confidenceScore(0.96f, speechConfidence)
            )
        }

        // 0e. Battery status queries ("battery status", "battery kitni hai", "बैटरी कितनी है")
        if (matchesAny(
                normalized,
                listOf(
                    "battery status", "battery level", "battery percentage", "check battery",
                    "battery kitni", "battery kitna", "phone battery", "बैटरी कितनी", "बैटरी स्टेटस"
                )
            )
        ) {
            return ParsedCommand(
                category = CommandCategory.BATTERY_STATUS,
                rawText = raw,
                confidence = confidenceScore(0.96f, speechConfidence)
            )
        }

        // 0f. Voice Call / Dialer command ("call 9876543210", "dial 12345", "mom ko call karo")
        parseDialCallCommand(normalized, raw, speechConfidence)?.let { return it }

        // 1. Check user custom aliases first
        val matchedCustom = customAliases.firstOrNull { alias ->
            normalized == alias.normalizedAlias || normalized.contains(alias.normalizedAlias)
        }
        if (matchedCustom != null) {
            val resolved = parse(
                input = matchedCustom.targetCommand,
                customAliases = emptyList(),
                speechConfidence = speechConfidence
            )
            return resolved.copy(rawText = raw, matchedAlias = matchedCustom.spokenAlias)
        }

        // 2. Help commands
        if (matchesAny(normalized, listOf("help", "madad", "मदद", "commands batao", "kya kar sakte ho", "what can you do"))) {
            return ParsedCommand(CommandCategory.HELP, raw, confidence = confidenceScore(0.95f, speechConfidence))
        }

        // 3. Bluetooth status
        if (matchesAny(
                normalized,
                listOf(
                    "bluetooth status", "earbuds status", "bluetooth check", "earbuds connected",
                    "ब्लूटूथ स्टेटस", "ईयरबड्स कनेक्ट", "bluetooth batao", "headset status", "audio device"
                )
            )
        ) {
            return ParsedCommand(CommandCategory.BLUETOOTH_STATUS, raw, confidence = confidenceScore(0.95f, speechConfidence))
        }

        // 4. Voice typing keyboard commands
        if (matchesAny(
                normalized,
                listOf(
                    "voice typing", "voice keyboard", "keyboard kholo", "type karo", "bol kar likho",
                    "वॉइस टाइपिंग", "कीबोर्ड खोलो", "open keyboard"
                )
            )
        ) {
            return ParsedCommand(CommandCategory.VOICE_TYPING, raw, confidence = confidenceScore(0.92f, speechConfidence))
        }

        // 4b. Session quick replay / reopen ("Wahi PDF dobara kholo", "Last song phir se chalao")
        parseReplayCommand(normalized, raw, speechConfidence)?.let { return it }

        // 4c. In-App UI Automation Agent commands (Click, Type, Scroll, Back, Home, Recents, Notifications, Screenshot, Read Screen, Guided WhatsApp Send)
        parseAccessibilityAgentCommand(normalized, raw, speechConfidence)?.let { return it }

        // 4d. Hardware & System Settings Controller commands (Torch, Brightness, Volume %, Mute, Wi-Fi, Mobile Data, Bluetooth ON/OFF, Dark Mode, DND, Auto-Rotate, Specific Settings Pages)
        parseDeviceSettingsCommand(normalized, raw, speechConfidence)?.let { return it }

        // 5. PDF Smart Reader, Local Song & Local File Manager commands (ordered before generic APP_OPEN)
        parsePdfCommand(normalized, raw, speechConfidence)?.let { return it }
        parseLocalSongCommand(normalized, raw, speechConfidence)?.let { return it }
        parseLocalFileCommand(normalized, raw, speechConfidence)?.let { return it }

        // 6. Volume controls
        if (matchesAny(
                normalized,
                listOf(
                    "volume up", "volume badhao", "awaz badhao", "awaaz badhao", "sound badhao",
                    "volume increase", "increase volume", "आवाज बढ़ाओ", "वॉल्यूम बढ़ाओ", "volume jyada karo", "volume tezi"
                )
            )
        ) {
            return ParsedCommand(CommandCategory.VOLUME_UP, raw, confidence = confidenceScore(0.96f, speechConfidence))
        }
        if (matchesAny(
                normalized,
                listOf(
                    "volume down", "volume kam", "awaz kam", "awaaz kam", "sound kam",
                    "volume decrease", "decrease volume", "lower volume", "आवाज कम", "वॉल्यूम कम"
                )
            )
        ) {
            return ParsedCommand(CommandCategory.VOLUME_DOWN, raw, confidence = confidenceScore(0.96f, speechConfidence))
        }

        // 7. YouTube video/song search (before generic media play so "YouTube pe lo-fi music chalao" routes to YouTube)
        parseYouTubeCommand(normalized, raw, speechConfidence)?.let { return it }

        // 7b. App-scoped Deep-Link search ("Chrome mein weather search karo", "Maps mein Jaipur dikhao")
        parseAppDeepLinkCommand(normalized, raw, speechConfidence)?.let { return it }

        // 8. Media controls
        parseMediaCommand(normalized, raw, speechConfidence)?.let { return it }

        // 9. Message reading & replying
        parseMessageCommand(normalized, raw, speechConfidence)?.let { return it }

        // 10. Google / Web search
        parseSearchCommand(normalized, raw, speechConfidence)?.let { return it }

        // 11. App search ("apps mein WhatsApp dhoondo", "find app spotify")
        if (matchesAny(normalized, listOf("find app", "search app", "app dhoondo", "app search"))) {
            val query = stripTokens(normalized, listOf("find app", "search app", "app dhoondo", "app search", "karo"))
            return ParsedCommand(
                category = CommandCategory.APP_SEARCH,
                rawText = raw,
                target = query,
                confidence = confidenceScore(0.88f, speechConfidence)
            )
        }

        // 12. Close supported application ("close whatsapp", "youtube band karo", "instagram close karo")
        parseAppCloseCommand(normalized, raw, speechConfidence)?.let { return it }

        // 13. Open installed application ("WhatsApp kholo", "YouTube open karo", "Settings kholo", "Camera chalu karo")
        parseAppOpenCommand(normalized, raw, speechConfidence)?.let { return it }

        return ParsedCommand(
            category = CommandCategory.UNKNOWN_COMMAND,
            rawText = raw,
            target = normalized,
            confidence = confidenceScore(0.25f, speechConfidence)
        )
    }

    private fun parsePdfCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        if (matchesAny(
                normalized,
                listOf(
                    "pdf reading band", "pdf band karo", "stop pdf", "stop reading pdf",
                    "reading band karo", "padhna band karo", "पीडीएफ बंद करो"
                )
            )
        ) {
            return ParsedCommand(CommandCategory.PDF_STOP, raw, confidence = confidenceScore(0.95f, speechConfidence))
        }

        if (matchesAny(
                normalized,
                listOf("pdf pause", "pause pdf", "reading pause", "padhna roko", "pause reading")
            )
        ) {
            return ParsedCommand(CommandCategory.PDF_PAUSE, raw, confidence = confidenceScore(0.93f, speechConfidence))
        }

        if (matchesAny(
                normalized,
                listOf("pdf resume", "resume pdf", "aage padho", "continue reading", "resume reading")
            )
        ) {
            return ParsedCommand(CommandCategory.PDF_RESUME, raw, confidence = confidenceScore(0.93f, speechConfidence))
        }

        if (matchesAny(
                normalized,
                listOf("agla page", "next page", "अगला पेज", "agle page", "next pdf page")
            )
        ) {
            return ParsedCommand(CommandCategory.PDF_NEXT_PAGE, raw, confidence = confidenceScore(0.95f, speechConfidence))
        }

        if (matchesAny(
                normalized,
                listOf("pichla page", "previous page", "पिछला पेज", "pichle page", "prev page")
            )
        ) {
            return ParsedCommand(CommandCategory.PDF_PREV_PAGE, raw, confidence = confidenceScore(0.95f, speechConfidence))
        }

        if (matchesAny(
                normalized,
                listOf(
                    "pdf files ke naam", "pdf list", "meri pdf", "list pdf", "show pdf",
                    "pdf dikhao", "pdf ke naam batao", "पीडीएफ फाइल", "पीडीएफ के नाम"
                )
            )
        ) {
            return ParsedCommand(CommandCategory.PDF_LIST, raw, confidence = confidenceScore(0.96f, speechConfidence))
        }

        if (normalized.contains("pdf reader") && matchesAny(normalized, listOf("kholo", "open", "launch", "start", "खोलो", "ओपन"))) {
            return ParsedCommand(
                category = CommandCategory.APP_OPEN,
                rawText = raw,
                target = "BUDS AI PDF",
                confidence = confidenceScore(0.95f, speechConfidence)
            )
        }

        if (normalized.contains("pdf") || normalized.contains("पीडीएफ")) {
            val isRead = matchesAny(normalized, listOf("padho", "sunao", "पढ़ो", "सुनाओ")) ||
                Regex("""\bread\b""").containsMatchIn(normalized)
            val isOpen = matchesAny(normalized, listOf("kholo", "open", "chalu", "खोलो", "ओपन", "dikhao"))
            val (coreQuery, modifiers) = FuzzyPhoneticMatcher.stripConversationalFillersAndExtractModifiers(
                normalizedInput = normalized,
                extraStopTokens = listOf(
                    "pdf", "पीडीएफ", "reader", "file", "files", "karo", "padho",
                    "read", "sunao", "meri", "mera", "mere", "my", "खोलो", "पढ़ो", "करो", "the", "mein", "me"
                )
            )
            val hasFileManagerHint = matchesAny(
                normalized,
                listOf("file manager", "downloads", "documents", "phone me", "phone mein", "storage")
            )
            if (isRead) {
                return ParsedCommand(
                    category = CommandCategory.PDF_READ,
                    rawText = raw,
                    target = coreQuery,
                    confidence = confidenceScore(0.92f, speechConfidence),
                    qualityModifiers = modifiers,
                    fileTypeHint = "PDF"
                )
            }
            if (hasFileManagerHint && coreQuery.isNotEmpty()) {
                return ParsedCommand(
                    category = CommandCategory.LOCAL_FILE_OPEN,
                    rawText = raw,
                    target = coreQuery,
                    confidence = confidenceScore(0.94f, speechConfidence),
                    qualityModifiers = modifiers,
                    fileTypeHint = "PDF"
                )
            }
            if (isOpen || coreQuery.isNotEmpty()) {
                return ParsedCommand(
                    category = CommandCategory.PDF_OPEN,
                    rawText = raw,
                    target = coreQuery,
                    confidence = confidenceScore(0.91f, speechConfidence),
                    qualityModifiers = modifiers,
                    fileTypeHint = "PDF"
                )
            }
        }
        return null
    }

    private fun parseReplayCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        val hasReplayWord = matchesAny(
            normalized,
            listOf("dobara", "reopen", "replay", "again", "phir se", "fir se", "wahi", "same")
        )
        if (!hasReplayWord) return null

        if (matchesAny(normalized, listOf("pdf", "file", "notes", "document", "doc", "पीडीएफ"))) {
            return ParsedCommand(
                category = CommandCategory.REPLAY_LAST_FILE,
                rawText = raw,
                confidence = confidenceScore(0.95f, speechConfidence),
                fileTypeHint = if (normalized.contains("pdf")) "PDF" else ""
            )
        }
        if (matchesAny(normalized, listOf("song", "gana", "gaana", "video", "youtube", "music", "track", "गाना"))) {
            return ParsedCommand(
                category = CommandCategory.REPLAY_LAST_MEDIA,
                rawText = raw,
                confidence = confidenceScore(0.95f, speechConfidence)
            )
        }
        return null
    }

    private fun parseLocalSongCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        if (normalized.contains("youtube") || normalized.contains("यूट्यूब") || normalized.contains("newpipe")) {
            return null
        }
        val hasLocalScope = matchesAny(
            normalized,
            listOf("phone mein", "phone me", "local song", "local music", "offline song", "mere phone", "storage mein", "storage me")
        )
        val hasPlayVerb = matchesAny(
            normalized,
            listOf("bajao", "bajaao", "chalao", "chalaye", "play", "sunao")
        )
        if (!hasLocalScope || !hasPlayVerb) return null

        val (coreQuery, modifiers) = FuzzyPhoneticMatcher.stripConversationalFillersAndExtractModifiers(
            normalizedInput = normalized,
            extraStopTokens = listOf(
                "phone", "local", "offline", "storage", "song", "gana", "gaana", "music", "mp3", "audio",
                "bajao", "bajaao", "chalao", "play", "sunao", "mein", "me", "mere", "mera", "meri", "karo"
            )
        )
        if (coreQuery.isEmpty()) return null

        return ParsedCommand(
            category = CommandCategory.LOCAL_SONG_PLAY,
            rawText = raw,
            target = coreQuery,
            confidence = confidenceScore(0.94f, speechConfidence),
            qualityModifiers = modifiers,
            fileTypeHint = "AUDIO"
        )
    }

    private fun parseLocalFileCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        val fileTypeHint = when {
            normalized.contains("pdf") || normalized.contains("पीडीएफ") -> "PDF"
            matchesAny(normalized, listOf("notes", "document", "docx", "doc ", "txt", "assignment", "chapter", "syllabus")) -> "DOC"
            matchesAny(normalized, listOf("mp3", "audio file", "recording")) -> "AUDIO"
            matchesAny(normalized, listOf("mp4", "video file", "mkv", "local video")) -> "VIDEO"
            matchesAny(normalized, listOf("photo", "image", "jpg", "png", "picture", "pic ")) -> "IMAGE"
            matchesAny(normalized, listOf("apk", "installer")) -> "APK"
            matchesAny(normalized, listOf("zip", "rar", "archive")) -> "ARCHIVE"
            matchesAny(normalized, listOf("file manager", "file ", "files ")) -> "ANY"
            else -> ""
        }
        if (fileTypeHint.isEmpty()) return null

        val hasAction = matchesAny(
            normalized,
            listOf("kholo", "open", "dikhao", "show", "find", "dhoondo", "search", "chalao", "play", "खोलो", "ओपन")
        )
        if (!hasAction) return null

        val (coreQuery, modifiers) = FuzzyPhoneticMatcher.stripConversationalFillersAndExtractModifiers(
            normalizedInput = normalized,
            extraStopTokens = listOf(
                "file", "files", "document", "doc", "docx", "txt", "mp3", "mp4", "audio", "video",
                "photo", "image", "jpg", "png", "picture", "pic", "apk", "zip", "rar", "archive",
                "meri", "mera", "mere", "my", "local",
                "karo", "find", "dhoondo", "search", "play", "the", "mein", "me", "ka", "ki", "ke"
            )
        )
        if (coreQuery.isEmpty()) return null

        return ParsedCommand(
            category = CommandCategory.LOCAL_FILE_OPEN,
            rawText = raw,
            target = coreQuery,
            confidence = confidenceScore(0.92f, speechConfidence),
            qualityModifiers = modifiers,
            fileTypeHint = fileTypeHint
        )
    }

    private fun parseAccessibilityAgentCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        // 1. Guided WhatsApp send ("WhatsApp mein Rahul ko Hello bhejo")
        val waPattern = Regex(
            """^(?:whatsapp|wa|whats app)\s+(?:mein|me|par|pe|in)\s+([a-zA-Z0-9\u0900-\u097F ]+?)\s+(?:ko|to)\s+(.+?)\s+(?:bhejo|send|send karo|message bhejo)$"""
        )
        waPattern.find(normalized)?.let { m ->
            val contact = m.groupValues[1].trim()
            val body = m.groupValues[2].trim()
            if (contact.isNotEmpty() && body.isNotEmpty()) {
                return ParsedCommand(
                    category = CommandCategory.WHATSAPP_GUIDED_SEND,
                    rawText = raw,
                    target = contact,
                    secondaryPayload = body,
                    confidence = confidenceScore(0.95f, speechConfidence),
                    requiresConfirmation = true
                )
            }
        }

        // 2. Global navigation & scroll
        if (matchesAny(normalized, listOf("neeche scroll", "niche scroll", "scroll down", "नीचे स्क्रॉल"))) {
            return ParsedCommand(CommandCategory.UI_SCROLL_DOWN, raw, confidence = confidenceScore(0.96f, speechConfidence))
        }
        if (matchesAny(normalized, listOf("upar scroll", "scroll up", "ऊपर स्क्रॉल"))) {
            return ParsedCommand(CommandCategory.UI_SCROLL_UP, raw, confidence = confidenceScore(0.96f, speechConfidence))
        }
        if (matchesAny(normalized, listOf("back jao", "go back", "peeche jao", "piche jao", "पीछे जाओ"))) {
            return ParsedCommand(CommandCategory.UI_BACK, raw, confidence = confidenceScore(0.96f, speechConfidence))
        }
        if (matchesAny(normalized, listOf("home jao", "go home", "home screen", "होम जाओ"))) {
            return ParsedCommand(CommandCategory.UI_HOME, raw, confidence = confidenceScore(0.96f, speechConfidence))
        }
        if (matchesAny(normalized, listOf("recent apps", "recents kholo", "recent kholo", "रीसेंट ऐप्स"))) {
            return ParsedCommand(CommandCategory.UI_RECENTS, raw, confidence = confidenceScore(0.95f, speechConfidence))
        }
        if (matchesAny(normalized, listOf("notification panel", "notification shade", "notifications niche"))) {
            return ParsedCommand(CommandCategory.UI_NOTIFICATIONS, raw, confidence = confidenceScore(0.95f, speechConfidence))
        }
        if (matchesAny(normalized, listOf("screenshot lo", "take screenshot", "screen shot lo", "स्क्रीनशॉट लो"))) {
            return ParsedCommand(CommandCategory.UI_SCREENSHOT, raw, confidence = confidenceScore(0.96f, speechConfidence))
        }
        if (matchesAny(
                normalized,
                listOf("screen par kya likha hai", "screen padho", "read screen", "screen read karo", "स्क्रीन पढ़ो")
            )
        ) {
            return ParsedCommand(CommandCategory.UI_READ_SCREEN, raw, confidence = confidenceScore(0.95f, speechConfidence))
        }

        // 3. Smart Click by Text/Label ("<label> par click karo", "tap <label>", "click <label>")
        val clickSuffix = Regex("""^(.+?)\s+(?:par|pe|ko|button)?\s*(?:click karo|click|tap karo|dabao)$""")
        clickSuffix.find(normalized)?.let { m ->
            val label = m.groupValues[1].trim()
            if (label.isNotEmpty() && label != "par" && label != "pe") {
                return ParsedCommand(
                    category = CommandCategory.UI_CLICK,
                    rawText = raw,
                    target = label,
                    confidence = confidenceScore(0.94f, speechConfidence)
                )
            }
        }
        val clickPrefix = Regex("""^(?:tap|click)\s+(?:on\s+)?(.+)$""")
        clickPrefix.find(normalized)?.let { m ->
            val label = m.groupValues[1].trim()
            if (label.isNotEmpty()) {
                return ParsedCommand(
                    category = CommandCategory.UI_CLICK,
                    rawText = raw,
                    target = label,
                    confidence = confidenceScore(0.94f, speechConfidence)
                )
            }
        }

        // 4. Smart Type & Search ("Search mein <query> likho", "Type <text>")
        val searchTypePattern = Regex("""^(?:search\s+(?:mein|me|box\s+mein|box\s+me)\s+)(.+?)\s+(?:likho|type karo|likh do)$""")
        searchTypePattern.find(normalized)?.let { m ->
            val text = m.groupValues[1].trim()
            if (text.isNotEmpty()) {
                return ParsedCommand(
                    category = CommandCategory.UI_TYPE,
                    rawText = raw,
                    target = text,
                    secondaryPayload = "SUBMIT_SEARCH",
                    confidence = confidenceScore(0.94f, speechConfidence)
                )
            }
        }
        val typePrefix = Regex("""^(?:type|likho)\s+(.+)$""")
        typePrefix.find(normalized)?.let { m ->
            val text = m.groupValues[1].trim()
            if (text.isNotEmpty() && !text.equals("karo", ignoreCase = true)) {
                return ParsedCommand(
                    category = CommandCategory.UI_TYPE,
                    rawText = raw,
                    target = text,
                    confidence = confidenceScore(0.93f, speechConfidence)
                )
            }
        }

        return null
    }

    private fun parseDeviceSettingsCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        // 1. Torch / Flashlight
        if (matchesAny(normalized, listOf("torch", "flashlight", "flash light", "टॉर्च"))) {
            val turnOff = matchesAny(normalized, listOf("band", "off", "bujhao", "बंद"))
            return ParsedCommand(
                category = if (turnOff) CommandCategory.TORCH_OFF else CommandCategory.TORCH_ON,
                rawText = raw,
                confidence = confidenceScore(0.97f, speechConfidence)
            )
        }

        // 2. Mute / Unmute
        if (matchesAny(normalized, listOf("unmute", "mute hatao", "mute off"))) {
            return ParsedCommand(
                category = CommandCategory.VOLUME_MUTE,
                rawText = raw,
                target = "OFF",
                confidence = confidenceScore(0.96f, speechConfidence)
            )
        }
        if (matchesAny(normalized, listOf("mute karo", "sound mute", "awaz band karo", "awaaz band karo")) || normalized == "mute") {
            return ParsedCommand(
                category = CommandCategory.VOLUME_MUTE,
                rawText = raw,
                target = "ON",
                confidence = confidenceScore(0.96f, speechConfidence)
            )
        }

        // 3. Exact Volume Percentage ("volume 70% karo", "volume 50 set karo")
        if (normalized.contains("volume") || normalized.contains("awaz") || normalized.contains("awaaz")) {
            val pctMatch = Regex("""(\d{1,3})\s*(?:%|percent|pratishat)?""").find(normalized)
            if (pctMatch != null) {
                val pct = pctMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 100)
                if (pct != null) {
                    return ParsedCommand(
                        category = CommandCategory.VOLUME_SET,
                        rawText = raw,
                        target = pct.toString(),
                        confidence = confidenceScore(0.96f, speechConfidence)
                    )
                }
            }
        }

        // 4. Brightness ("brightness full karo", "brightness kam karo", "brightness 40% karo")
        if (normalized.contains("brightness") || normalized.contains("रोशनी") || normalized.contains("ब्राइटनेस")) {
            val pct = when {
                matchesAny(normalized, listOf("full", "max", "maximum", "100", "jyada", "badhao")) -> 100
                matchesAny(normalized, listOf("half", "medium", "aadha", "50")) -> 50
                matchesAny(normalized, listOf("low", "min", "kam", "minimum")) -> 20
                else -> Regex("""(\d{1,3})""").find(normalized)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(5, 100)
            }
            if (pct != null) {
                return ParsedCommand(
                    category = CommandCategory.BRIGHTNESS_SET,
                    rawText = raw,
                    target = pct.toString(),
                    confidence = confidenceScore(0.96f, speechConfidence)
                )
            }
        }

        // 5. Wi-Fi ON/OFF
        if (matchesAny(normalized, listOf("wifi", "wi-fi", "wi fi", "वाईफाई")) &&
            matchesAny(normalized, listOf("on", "off", "enable", "disable", "chalu", "band", "चालू", "बंद"))
        ) {
            val enable = !matchesAny(normalized, listOf("off", "disable", "band", "बंद"))
            return ParsedCommand(
                category = CommandCategory.WIFI_TOGGLE,
                rawText = raw,
                target = if (enable) "ON" else "OFF",
                confidence = confidenceScore(0.96f, speechConfidence)
            )
        }

        // 6. Mobile Data ON/OFF
        if (matchesAny(normalized, listOf("mobile data", "internet data", "cellular data", "data on", "data off", "data band", "data chalu")) &&
            matchesAny(normalized, listOf("on", "off", "enable", "disable", "chalu", "band", "चालू", "बंद"))
        ) {
            val enable = !matchesAny(normalized, listOf("off", "disable", "band", "बंद"))
            return ParsedCommand(
                category = CommandCategory.MOBILE_DATA_TOGGLE,
                rawText = raw,
                target = if (enable) "ON" else "OFF",
                confidence = confidenceScore(0.96f, speechConfidence),
                requiresConfirmation = true
            )
        }

        // 7. Bluetooth ON/OFF (after bluetooth status)
        if ((normalized.contains("bluetooth") || normalized.contains("ब्लूटूथ")) &&
            matchesAny(normalized, listOf("on", "off", "enable", "disable", "chalu", "band", "चालू", "बंद"))
        ) {
            val enable = !matchesAny(normalized, listOf("off", "disable", "band", "बंद"))
            return ParsedCommand(
                category = CommandCategory.BLUETOOTH_TOGGLE,
                rawText = raw,
                target = if (enable) "ON" else "OFF",
                confidence = confidenceScore(0.95f, speechConfidence)
            )
        }

        // 8. Dark Mode ON/OFF
        if (matchesAny(normalized, listOf("dark mode", "night mode", "light mode", "डार्क मोड"))) {
            val enableDark = if (normalized.contains("light mode")) {
                false
            } else {
                !matchesAny(normalized, listOf("off", "disable", "band", "hatao"))
            }
            return ParsedCommand(
                category = CommandCategory.DARK_MODE_TOGGLE,
                rawText = raw,
                target = if (enableDark) "ON" else "OFF",
                confidence = confidenceScore(0.95f, speechConfidence)
            )
        }

        // 9. Do Not Disturb ON/OFF
        if (matchesAny(normalized, listOf("do not disturb", "dnd", "disturb mode"))) {
            val enable = !matchesAny(normalized, listOf("off", "disable", "band", "hatao"))
            return ParsedCommand(
                category = CommandCategory.DND_TOGGLE,
                rawText = raw,
                target = if (enable) "ON" else "OFF",
                confidence = confidenceScore(0.95f, speechConfidence),
                requiresConfirmation = true
            )
        }

        // 10. Auto-Rotate ON/OFF
        if (matchesAny(normalized, listOf("auto rotate", "auto-rotate", "screen rotate", "rotation"))) {
            val enable = !matchesAny(normalized, listOf("off", "disable", "band", "lock"))
            return ParsedCommand(
                category = CommandCategory.AUTO_ROTATE_TOGGLE,
                rawText = raw,
                target = if (enable) "ON" else "OFF",
                confidence = confidenceScore(0.95f, speechConfidence)
            )
        }

        // 11. Open specific Android settings page ("Battery settings kholo", "App permissions kholo", "Storage dikhao")
        val specificPagePattern = Regex(
            """^(battery|storage|wifi|wi-fi|bluetooth|display|sound|accessibility|app permissions|permissions|notification|assistant|location)\s*(?:settings|setting)?\s*(?:kholo|open|dikhao|show|karo)?$"""
        )
        specificPagePattern.find(normalized)?.let { m ->
            val page = m.groupValues[1].trim()
            if (matchesAny(normalized, listOf("settings", "setting", "kholo", "open", "dikhao", "show", "permissions"))) {
                return ParsedCommand(
                    category = CommandCategory.OPEN_SETTINGS_PAGE,
                    rawText = raw,
                    target = page,
                    confidence = confidenceScore(0.94f, speechConfidence)
                )
            }
        }

        return null
    }

    private fun parseAppDeepLinkCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        val deepPattern = Regex(
            """^(chrome|google chrome|maps|google maps|play store|playstore|spotify)\s+(?:mein|me|par|pe|in|on)\s+(.+?)\s+(?:search karo|search|dikhao|show|kholo|open|chalao|play|find|dhoondo)$"""
        )
        deepPattern.find(normalized)?.let { m ->
            val app = m.groupValues[1].trim()
            val query = m.groupValues[2].trim()
            if (app.isNotEmpty() && query.isNotEmpty()) {
                return ParsedCommand(
                    category = CommandCategory.APP_DEEP_LINK_SEARCH,
                    rawText = raw,
                    target = app,
                    secondaryPayload = query,
                    confidence = confidenceScore(0.94f, speechConfidence)
                )
            }
        }
        return null
    }

    private fun parseMediaCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        if (matchesAny(
                normalized,
                listOf(
                    "next song", "next track", "agla gana", "agla gaana", "agla song",
                    "अगला गाना", "skip song", "next music", "change song", "gaana badlo", "gana badlo"
                )
            )
        ) {
            return ParsedCommand(CommandCategory.MEDIA_NEXT, raw, confidence = confidenceScore(0.95f, speechConfidence))
        }

        if (matchesAny(
                normalized,
                listOf(
                    "previous song", "previous track", "pichla gana", "pichla gaana", "pichla song",
                    "पिछला गाना", "last song", "prev song"
                )
            )
        ) {
            return ParsedCommand(CommandCategory.MEDIA_PREVIOUS, raw, confidence = confidenceScore(0.95f, speechConfidence))
        }

        if (matchesAny(
                normalized,
                listOf(
                    "pause music", "pause song", "music band", "gana band", "gaana band",
                    "gana roko", "gaana roko", "music roko", "गाना रोको", "म्यूजिक बंद",
                    "pause video", "video roko", "stop music", "pause"
                )
            )
        ) {
            return ParsedCommand(CommandCategory.MEDIA_PAUSE, raw, confidence = confidenceScore(0.93f, speechConfidence))
        }

        if (matchesAny(
                normalized,
                listOf("kaun sa gana", "which song", "now playing", "current song", "current media")
            )
        ) {
            return ParsedCommand(CommandCategory.MEDIA_INFO, raw, confidence = confidenceScore(0.92f, speechConfidence))
        }

        if (matchesAny(
                normalized,
                listOf(
                    "play music", "play song", "resume music", "music chalao", "gana chalao",
                    "gaana chalao", "गाना चलाओ", "म्यूजिक चलाओ", "resume video", "play video"
                )
            ) || (Regex("""\bplay\b""").containsMatchIn(normalized) && !normalized.contains("youtube"))
        ) {
            return ParsedCommand(CommandCategory.MEDIA_PLAY, raw, confidence = confidenceScore(0.90f, speechConfidence))
        }

        return null
    }

    private fun parseMessageCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        val isReplyOrSend = matchesAny(
            normalized,
            listOf(
                "message bhejo", "msg bhejo", "send message", "reply karo", "reply bhejo",
                "reply to", "message send", "मैसेज भेजो", "रिप्लाई करो", "reply"
            )
        )
        if (isReplyOrSend) {
            val recipient = extractRecipientFromReply(normalized)
            val body = extractBodyFromReply(normalized)
            return ParsedCommand(
                category = CommandCategory.MESSAGE_REPLY,
                rawText = raw,
                target = recipient,
                secondaryPayload = body,
                confidence = confidenceScore(0.93f, speechConfidence),
                requiresConfirmation = true
            )
        }

        val isRead = matchesAny(
            normalized,
            listOf(
                "message padho", "messages padho", "msg padho", "read message", "read messages",
                "notification padho", "notifications padho", "read notification", "read notifications",
                "मैसेज पढ़ो", "नोटिफिकेशन पढ़ो", "naya message", "new messages"
            )
        ) || ((normalized.contains("message") || normalized.contains("मैसेज") ||
            normalized.contains("notification") || normalized.contains("नोटिफिकेशन")) &&
            matchesAny(normalized, listOf("padho", "read", "sunao", "batao", "पढ़ो")))

        if (isRead) {
            val senderFilter = extractSenderFilter(normalized)
            return ParsedCommand(
                category = CommandCategory.MESSAGE_READ,
                rawText = raw,
                target = senderFilter,
                confidence = confidenceScore(0.94f, speechConfidence)
            )
        }

        return null
    }

    private fun parseYouTubeCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        if ((normalized.contains("youtube") || normalized.contains("यूट्यूब") || normalized.contains("newpipe")) &&
            matchesAny(
                normalized,
                listOf("search", "chalao", "chalaye", "play", "video", "dekho", "sunao", "song", "gana", "gaana", "सर्च", "चलाओ")
            )
        ) {
            val (query, modifiers) = FuzzyPhoneticMatcher.stripConversationalFillersAndExtractModifiers(
                normalizedInput = normalized,
                extraStopTokens = listOf(
                    "youtube", "यूट्यूब", "newpipe", "par", "pe", "on", "mein", "me", "search", "karo",
                    "play", "dekho", "sunao", "सर्च", "करो", "चलाओ", "पर"
                )
            )
            if (query.isNotEmpty()) {
                return ParsedCommand(
                    category = CommandCategory.YOUTUBE_SEARCH,
                    rawText = raw,
                    target = query,
                    confidence = confidenceScore(0.94f, speechConfidence),
                    qualityModifiers = modifiers
                )
            }
        }
        return null
    }

    private fun parseSearchCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        val hasSearchVerb = matchesAny(
            normalized,
            listOf("search karo", "search ", "google par", "google pe", "chrome par", "chrome pe", "सर्च करो", "गूगल पर", "news kholo")
        )
        if (hasSearchVerb) {
            val query = stripTokens(
                normalized,
                listOf(
                    "google", "गूगल", "chrome", "क्रोम", "browser", "par", "pe", "on", "mein", "me",
                    "search", "सर्च", "karo", "करो", "kholo", "खोलो", "for", "about", "please"
                )
            )
            if (query.isNotEmpty()) {
                return ParsedCommand(
                    category = CommandCategory.GOOGLE_SEARCH,
                    rawText = raw,
                    target = query,
                    confidence = confidenceScore(0.93f, speechConfidence)
                )
            }
            if (normalized.contains("chrome")) {
                return ParsedCommand(
                    category = CommandCategory.APP_OPEN,
                    rawText = raw,
                    target = "Chrome",
                    confidence = confidenceScore(0.88f, speechConfidence)
                )
            }
        }
        return null
    }

    private fun parseAppOpenCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        val openVerbs = listOf("kholo", "open", "launch", "start", "chalu karo", "खोलो", "ओपन", "चालू करो")
        val hasOpenVerb = matchesAny(normalized, openVerbs)
        if (!hasOpenVerb) return null

        val cleaned = stripTokens(
            normalized,
            listOf("kholo", "open", "launch", "start", "chalu", "karo", "app", "application", "please", "खोलो", "ओपन", "करो", "चालू", "the")
        )
        if (cleaned.isEmpty()) return null

        val mapped = resolveAppAlias(cleaned)
        return ParsedCommand(
            category = CommandCategory.APP_OPEN,
            rawText = raw,
            target = mapped,
            confidence = confidenceScore(0.92f, speechConfidence)
        )
    }

    private fun parseAppCloseCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        val closeVerbs = listOf("close ", "band karo", "बंद करो", "exit ", "kill ")
        if (!matchesAny(normalized, closeVerbs)) return null
        if (normalized.contains("listening") || normalized.contains("mic") || normalized.contains("music") ||
            normalized.contains("song") || normalized.contains("gana") || normalized.contains("gaana") ||
            normalized.contains("pdf") || normalized.contains("reading")
        ) {
            return null
        }

        val cleaned = stripTokens(
            normalized,
            listOf("close", "band", "karo", "exit", "kill", "app", "application", "please", "बंद", "करो", "the")
        )
        if (cleaned.isEmpty()) return null
        val mapped = resolveAppAlias(cleaned)
        return ParsedCommand(
            category = CommandCategory.APP_CLOSE,
            rawText = raw,
            target = mapped,
            confidence = confidenceScore(0.90f, speechConfidence)
        )
    }

    private fun resolveAppAlias(cleaned: String): String {
        appAliases[cleaned]?.let { return it }
        appAliases.entries.firstOrNull { cleaned.contains(it.key) }?.let { return it.value }
        val rewritten = FuzzyPhoneticMatcher.applyPhoneticAndFuzzyRewrite(cleaned)
        appAliases[rewritten]?.let { return it }
        appAliases.entries.firstOrNull { rewritten.contains(it.key) }?.let { return it.value }
        return rewritten.ifBlank { cleaned }
    }

    private fun parseDialCallCommand(normalized: String, raw: String, speechConfidence: Float): ParsedCommand? {
        if (normalized.contains("voice assistant")) return null
        val hasCallVerb = matchesAny(
            normalized,
            listOf("call ", "dial ", "phone karo", "call karo", "call lagao", "कॉल करो", "फोन करो")
        )
        if (!hasCallVerb) return null

        val cleaned = stripTokens(
            normalized,
            listOf("call", "dial", "phone", "karo", "lagao", "ko", "to", "number", "कॉल", "फोन", "करो", "को", "please")
        )
        return ParsedCommand(
            category = CommandCategory.DIAL_CALL,
            rawText = raw,
            target = cleaned,
            confidence = confidenceScore(0.92f, speechConfidence)
        )
    }

    private fun extractSenderFilter(normalized: String): String {
        val kaPattern = Regex("""^([a-zA-Z\u0900-\u097F0-9 ]+?)\s+(ka|ki|ke|'s|का|की)\s+(message|msg|messages|मैसेज)""")
        kaPattern.find(normalized)?.let { match ->
            return match.groupValues[1].trim()
        }
        val fromPattern = Regex("""(?:from|by)\s+([a-zA-Z\u0900-\u097F0-9 ]+)""")
        fromPattern.find(normalized)?.let { match ->
            return match.groupValues[1].trim()
        }
        return ""
    }

    private fun extractRecipientFromReply(normalized: String): String {
        val koPattern = Regex("""([a-zA-Z\u0900-\u097F0-9]+)\s+(ko|को)\s+(message|msg|reply|मैसेज)""")
        koPattern.find(normalized)?.let { return it.groupValues[1].trim() }

        val toPattern = Regex("""(?:reply to|message to|send message to)\s+([a-zA-Z\u0900-\u097F0-9]+)""")
        toPattern.find(normalized)?.let { return it.groupValues[1].trim() }
        return ""
    }

    private fun extractBodyFromReply(normalized: String): String {
        val sayPattern = Regex("""(?:saying|likho|bhejo ki|that)\s+(.+)$""")
        sayPattern.find(normalized)?.let { return it.groupValues[1].trim() }
        return ""
    }

    private fun stripLeadingWakePhrase(normalized: String, normalizedWake: String): String {
        val prefixes = listOf(
            normalizedWake,
            "hey gamma",
            "hi gamma",
            "he gamma",
            "hey gama",
            "hi gama",
            "ok gamma",
            "हे गामा",
            "हाय गामा"
        )
            .filter { it.isNotBlank() }
            .distinct()
        for (prefix in prefixes) {
            if (normalized == prefix) return ""
            if (normalized.startsWith("$prefix ")) {
                return normalized.removePrefix(prefix).trim()
            }
        }
        return normalized
    }

    private fun normalizeInput(text: String): String {
        return text
            .lowercase()
            .replace(Regex("[.,!?।\"']"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun matchesAny(text: String, phrases: List<String>): Boolean =
        phrases.any { phrase -> text.contains(phrase) }

    private fun stripTokens(text: String, tokens: List<String>): String {
        var result = " $text "
        for (token in tokens.sortedByDescending { it.length }) {
            result = result.replace(" $token ", " ")
        }
        return result.replace(Regex("\\s+"), " ").trim()
    }

    private fun confidenceScore(ruleWeight: Float, speechConfidence: Float): Float {
        val clampedSpeech = if (speechConfidence <= 0f) 0.85f else speechConfidence.coerceIn(0.3f, 1.0f)
        return ((ruleWeight * 0.65f) + (clampedSpeech * 0.35f)).coerceIn(0f, 1f)
    }
}
