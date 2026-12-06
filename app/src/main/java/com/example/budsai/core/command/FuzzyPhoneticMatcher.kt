package com.example.budsai.core.command

import kotlin.math.max
import kotlin.math.min

/**
 * Pure, zero-external-download fuzzy + phonetic matcher for BUDS AI voice recognition.
 *
 * Designed specifically for Indian English, Hindi (Romanized/Hinglish), and Bluetooth earbuds
 * microphone noise where Android's SpeechRecognizer frequently produces near-miss transcripts
 * (e.g. "what's up kholo", "volum badho", "battry statas", "u tube par song chalao").
 */
object FuzzyPhoneticMatcher {

    /**
     * Multi-word phonetic mishearing aliases normalized BEFORE token-level fuzzy correction.
     */
    private val MULTI_WORD_PHONETIC_ALIASES: List<Pair<String, String>> = listOf(
        "what's up" to "whatsapp",
        "what s up" to "whatsapp",
        "whats up" to "whatsapp",
        "what sup" to "whatsapp",
        "watts app" to "whatsapp",
        "whats app" to "whatsapp",
        "u tube" to "youtube",
        "you tube" to "youtube",
        "insta gram" to "instagram",
        "spot if i" to "spotify",
        "spoti fy" to "spotify",
        "tele gram" to "telegram",
        "g mail" to "gmail",
        "gee mail" to "gmail",
        "pe de ef" to "pdf",
        "p d f" to "pdf",
        "ear buds" to "earbuds",
        "air buds" to "earbuds",
        "blue tooth" to "bluetooth",
        "hey grammar" to "hey gamma",
        "hay gamma" to "hey gamma",
        "he gama" to "hey gamma",
        "hey gama" to "hey gamma",
        "hi gama" to "hi gamma",
        "sound up" to "volume up",
        "sound down" to "volume down",
        "voice up" to "volume up",
        "voice down" to "volume down",
        "aawaz badhao" to "awaz badhao",
        "aawaz kam" to "awaz kam",
        "next tract" to "next track",
        "previous tract" to "previous track",
        "play paws" to "pause music",
        "stop playing" to "pause music",
        "today's date" to "todays date",
        "today s date" to "todays date",
        "today is date" to "todays date",
        "zoo logy" to "zoology",
        "ju logy" to "zoology",
        "zu logy" to "zoology",
        "tama tama" to "tamma tamma",
        "tamma tama" to "tamma tamma",
        "tama tamma" to "tamma tamma",
        "new pipe" to "newpipe",
        "nu pipe" to "newpipe",
        "fail manager" to "file manager",
        "fyle manager" to "file manager",
        "khol do" to "kholo",
        "chala do" to "chalao",
        "chala de" to "chalao",
        "chalaye" to "chalao",
        "chalaiye" to "chalao",
        "phir se" to "dobara",
        "fir se" to "dobara"
    )

    /**
     * Single-token Hinglish / English phonetic alias map for frequent SpeechRecognizer errors.
     */
    private val TOKEN_PHONETIC_ALIASES: Map<String, String> = mapOf(
        // Popular apps
        "watsapp" to "whatsapp",
        "watsup" to "whatsapp",
        "whatsap" to "whatsapp",
        "vatsap" to "whatsapp",
        "vatsapp" to "whatsapp",
        "whatspp" to "whatsapp",
        "utube" to "youtube",
        "yutube" to "youtube",
        "youtub" to "youtube",
        "yotube" to "youtube",
        "instgram" to "instagram",
        "istagram" to "instagram",
        "instagrm" to "instagram",
        "spotyfy" to "spotify",
        "spotifi" to "spotify",
        "chrom" to "chrome",
        "crome" to "chrome",
        "krome" to "chrome",
        "teligram" to "telegram",
        "telegrame" to "telegram",
        "jeemail" to "gmail",
        "camra" to "camera",
        "cemera" to "camera",
        "kamra" to "camera",
        "setings" to "settings",
        "satings" to "settings",
        "seting" to "settings",
        "kalkulator" to "calculator",
        "calclator" to "calculator",
        "pidief" to "pdf",
        "pdif" to "pdf",

        // Hinglish & English command verbs / keywords
        "kolo" to "kholo",
        "khol" to "kholo",
        "khulo" to "kholo",
        "kholna" to "kholo",
        "khoolo" to "kholo",
        "opan" to "open",
        "opun" to "open",
        "opne" to "open",
        "laanch" to "launch",
        "chalo" to "chalao",
        "chala" to "chalao",
        "chalaw" to "chalao",
        "badao" to "badhao",
        "badha" to "badhao",
        "badho" to "badhao",
        "bardhao" to "badhao",
        "baraao" to "badhao",
        "kum" to "kam",
        "kom" to "kam",
        "avaz" to "awaz",
        "avaaz" to "awaz",
        "aawaz" to "awaz",
        "aawaaz" to "awaz",
        "volum" to "volume",
        "volyume" to "volume",
        "volumne" to "volume",
        "volme" to "volume",
        "agala" to "agla",
        "ugla" to "agla",
        "aglo" to "agla",
        "pichala" to "pichla",
        "pechla" to "pichla",
        "ganaa" to "gana",
        "gaanaa" to "gana",
        "ganna" to "gana",
        "paws" to "pause",
        "pauz" to "pause",
        "poze" to "pause",
        "necks" to "next",
        "nekst" to "next",
        "batry" to "battery",
        "batery" to "battery",
        "battry" to "battery",
        "battri" to "battery",
        "bettery" to "battery",
        "blutooth" to "bluetooth",
        "blututh" to "bluetooth",
        "bluetoth" to "bluetooth",
        "blootooth" to "bluetooth",
        "earbud" to "earbuds",
        "airbuds" to "earbuds",
        "tareekh" to "tarikh",
        "tareek" to "tarikh",
        "tarik" to "tarikh",
        "samaye" to "samay",
        "samai" to "samay",
        "tyme" to "time",
        "mesage" to "message",
        "massege" to "message",
        "masage" to "message",
        "mesages" to "messages",
        "notifikashan" to "notification",
        "notificashun" to "notification",
        "notfication" to "notification",
        "pado" to "padho",
        "parho" to "padho",
        "bheju" to "bhejo",
        "bejo" to "bhejo",
        "vejo" to "bhejo",
        "dhoond" to "dhoondo",
        "dhundo" to "dhoondo",
        "dhundho" to "dhoondo",
        "sarch" to "search",
        "serch" to "search",
        "daial" to "dial",
        "koll" to "call",
        "statas" to "status",
        "stetus" to "status",
        "musick" to "music",
        "myuzik" to "music",
        "muzic" to "music",
        "zologi" to "zoology",
        "joology" to "zoology",
        "zology" to "zoology",
        "fysics" to "physics",
        "physiscs" to "physics",
        "kemistry" to "chemistry",
        "cemistry" to "chemistry",
        "biologi" to "biology",
        "botny" to "botany",
        "chalaye" to "chalao",
        "chalaiye" to "chalao",
        "bajaao" to "chalao",
        "bajao" to "chalao"
    )

    /**
     * Core command vocabulary used for safe, bounded Levenshtein fuzzy token correction.
     * Kept focused on unambiguous command words (length >= 5) so proper nouns / contacts aren't mangled.
     */
    private val FUZZY_COMMAND_VOCABULARY: List<String> = listOf(
        "whatsapp", "youtube", "instagram", "spotify", "chrome", "telegram", "camera",
        "settings", "calculator", "contacts", "gallery", "photos", "messages", "gmail",
        "volume", "battery", "bluetooth", "earbuds", "notification", "notifications",
        "message", "keyboard", "typing", "status", "search", "google", "music",
        "pause", "resume", "previous", "increase", "decrease", "launch", "close",
        "kholo", "chalao", "badhao", "padho", "bhejo", "dhoondo", "tarikh", "samay",
        "pichla", "listening", "assistant", "zoology", "physics", "chemistry",
        "biology", "botany", "notes", "document", "manager", "newpipe", "chapter", "official"
    )

    /**
     * High-value canonical command templates for whole-phrase Levenshtein fallback
     * when rule parsing still yields [CommandCategory.UNKNOWN_COMMAND].
     */
    private val CANONICAL_PHRASE_TEMPLATES: List<Pair<String, String>> = listOf(
        "what time is it" to "what time is it",
        "samay kya hua hai" to "samay kya",
        "what is the date" to "what is the date",
        "aaj kya tarikh hai" to "aaj kya tarikh",
        "battery status" to "battery status",
        "battery kitni hai" to "battery kitni",
        "bluetooth status" to "bluetooth status",
        "volume up" to "volume up",
        "volume down" to "volume down",
        "volume badhao" to "volume badhao",
        "volume kam karo" to "volume kam",
        "awaz badhao" to "awaz badhao",
        "awaz kam karo" to "awaz kam",
        "next song" to "next song",
        "agla gana chalao" to "agla gana",
        "previous song" to "previous song",
        "pichla gana chalao" to "pichla gana",
        "pause music" to "pause music",
        "play music" to "play music",
        "gana roko" to "gana roko",
        "gana chalao" to "gana chalao",
        "read messages" to "read messages",
        "message padho" to "message padho",
        "notification padho" to "notification padho",
        "send message" to "send message",
        "message bhejo" to "message bhejo",
        "open whatsapp" to "open whatsapp",
        "whatsapp kholo" to "whatsapp kholo",
        "open youtube" to "open youtube",
        "youtube kholo" to "youtube kholo",
        "open instagram" to "open instagram",
        "open spotify" to "open spotify",
        "open chrome" to "open chrome",
        "open settings" to "open settings",
        "open camera" to "open camera",
        "stop listening" to "stop listening",
        "listening band karo" to "listening band karo",
        "meri pdf files ke naam batao" to "pdf list",
        "next page" to "next page",
        "previous page" to "previous page",
        "voice keyboard" to "voice keyboard"
    )

    /**
     * Iterative two-row Levenshtein edit distance (zero 2D matrix allocations).
     */
    fun levenshteinDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)

        for (i in 1..a.length) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(prev[j] + 1, curr[j - 1] + 1),
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }

    /**
     * Normalized Levenshtein similarity in `[0f, 1f]` where `1f` is an exact match.
     */
    fun similarity(a: String, b: String): Float {
        if (a.isEmpty() && b.isEmpty()) return 1f
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1f
        val dist = levenshteinDistance(a, b)
        return (1f - (dist.toFloat() / maxLen.toFloat())).coerceIn(0f, 1f)
    }

    /**
     * Applies strictly unambiguous multi-word phonetic fixes (e.g., "u tube" -> "youtube",
     * "what s up" -> "whatsapp", "blue tooth" -> "bluetooth") safely before rule matching.
     */
    fun applySafeMultiWordAliases(normalizedInput: String): String {
        if (normalizedInput.isBlank()) return ""
        var text = " ${normalizedInput.trim()} "
        for ((pattern, replacement) in MULTI_WORD_PHONETIC_ALIASES) {
            if (text.contains(" $pattern ")) {
                text = text.replace(" $pattern ", " $replacement ")
            }
        }
        return text.trim()
    }

    /**
     * Applies built-in Hinglish/English phonetic aliases and safe token-level Levenshtein
     * spelling correction without touching Devanagari scripts, numbers, or short words.
     */
    fun applyPhoneticAndFuzzyRewrite(normalizedInput: String): String {
        if (normalizedInput.isBlank()) return ""
        val afterMultiWord = applySafeMultiWordAliases(normalizedInput)

        // 2. Token-level exact phonetic map + bounded Levenshtein correction
        val tokens = afterMultiWord.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val rewritten = tokens.map { token ->
            rewriteSingleToken(token)
        }
        return rewritten.joinToString(" ")
    }

    private fun rewriteSingleToken(token: String): String {
        // Direct phonetic alias hit
        TOKEN_PHONETIC_ALIASES[token]?.let { return it }

        // Never fuzzy-rewrite Devanagari, numeric values, or very short words (<= 4 chars)
        if (token.length < 5 || token.any { !it.isLetter() || it.code > 127 }) {
            return token
        }
        // Already a known canonical vocabulary word
        if (token in FUZZY_COMMAND_VOCABULARY) {
            return token
        }

        val maxAllowedDistance = if (token.length <= 6) 1 else 2
        var bestWord = token
        var bestScore = 0f

        for (vocab in FUZZY_COMMAND_VOCABULARY) {
            if (kotlin.math.abs(vocab.length - token.length) > maxAllowedDistance) continue
            val dist = levenshteinDistance(token, vocab)
            if (dist <= maxAllowedDistance) {
                val sim = 1f - (dist.toFloat() / max(token.length, vocab.length).toFloat())
                if (sim >= 0.74f && sim > bestScore) {
                    bestScore = sim
                    bestWord = vocab
                }
            }
        }
        return bestWord
    }

    /**
     * Whole-phrase Levenshtein fallback returning the closest canonical command phrase + similarity
     * when similarity >= [minSimilarity] (default `0.74f`), or `null` if no close command exists.
     */
    fun matchCanonicalPhrase(
        normalizedInput: String,
        minSimilarity: Float = 0.74f
    ): Pair<String, Float>? {
        val clean = normalizedInput.trim()
        if (clean.length < 4) return null

        var bestReplacement: String? = null
        var bestSim = 0f

        for ((template, canonicalCommand) in CANONICAL_PHRASE_TEMPLATES) {
            val sim = similarity(clean, template)
            if (sim >= minSimilarity && sim > bestSim) {
                bestSim = sim
                bestReplacement = canonicalCommand
            }
        }
        return bestReplacement?.let { it to bestSim }
    }

    private val FILLER_PHRASES: List<String> = listOf(
        "mere phone mein", "mere phone me", "my phone", "phone mein", "phone me",
        "mere file manager mein", "mere file manager me", "file manager mein", "file manager me",
        "internal storage mein", "internal storage me", "downloads mein", "downloads me",
        "youtube par", "youtube pe", "on youtube", "youtube mein", "youtube me",
        "search karke", "dhoond ke", "dhoond kar", "dhundh ke", "find and",
        "open karo", "open kar do", "khol do", "khol de", "kholo", "kholiye",
        "play karo", "play kar do", "chalao", "chalaye", "chalaiye", "chala do",
        "nikalo", "dikhao", "show me", "please", "zara", "jara"
    )

    private val SINGLE_QUALITY_MODIFIERS: Set<String> = setOf(
        "official", "remix", "8d", "latest", "notes", "lyrics", "audio",
        "live", "acoustic", "lofi", "lo-fi", "karaoke", "shorts", "reaction", "unplugged"
    )

    private val CHAPTER_OR_UNIT_REGEX = Regex("""\b(chapter|unit|part|lecture|class)\s+(\d+)\b""")

    /**
     * Strips conversational Hindi/Hinglish/English filler phrases and extracts both the clean
     * core query and any quality/study modifiers (e.g. "official", "remix", "8d", "notes", "chapter 1").
     */
    fun stripConversationalFillersAndExtractModifiers(
        normalizedInput: String,
        extraStopTokens: List<String> = emptyList()
    ): Pair<String, List<String>> {
        if (normalizedInput.isBlank()) return "" to emptyList()
        val modifiers = linkedSetOf<String>()

        CHAPTER_OR_UNIT_REGEX.findAll(normalizedInput).forEach { match ->
            modifiers += "${match.groupValues[1]} ${match.groupValues[2]}"
        }
        if (normalizedInput.contains("full song")) modifiers += "full song"
        if (normalizedInput.contains("official video")) modifiers += "official"

        var working = " ${normalizedInput.trim()} "
        for (phrase in FILLER_PHRASES.sortedByDescending { it.length }) {
            working = working.replace(" $phrase ", " ")
        }
        for (extra in extraStopTokens.sortedByDescending { it.length }) {
            working = working.replace(" $extra ", " ")
        }

        val cleanedTokens = working
            .replace(Regex("\\s+"), " ")
            .trim()
            .split(" ")
            .filter { it.isNotBlank() }

        cleanedTokens.forEach { tok ->
            if (tok in SINGLE_QUALITY_MODIFIERS) {
                modifiers += tok
            }
        }

        val coreQuery = cleanedTokens.joinToString(" ").trim()
        return coreQuery to modifiers.toList()
    }
}
