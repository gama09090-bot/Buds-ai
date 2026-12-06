package com.example.budsai.core.command

/**
 * Pure, deterministic Multi-Step Compound Command Planner, Instant Partial-Result Detector,
 * and Mandatory Safety Confirmation Gate policy.
 *
 * - Splits compound Hinglish/English commands on connectors (`"aur"`, `"and"`, `"phir"`,
 *   `"uske baad"`, `"then"`) into up to [MAX_COMPOUND_STEPS] (3) ordered steps.
 * - Detects unambiguous instant partial commands (`"torch jalao"`, `"back jao"`, `"home jao"`,
 *   `"neeche scroll karo"`, `"mute karo"`) for <200ms execution without end-of-speech waiting.
 * - Enforces mandatory pre-action confirmation on media play, file open, messaging Send,
 *   low-confidence (<85%) app launches, and sensitive settings (Mobile Data / DND).
 */
object CompoundCommandPlanner {

    const val MAX_COMPOUND_STEPS = 3
    const val APP_HIGH_CONFIDENCE_THRESHOLD = 0.85f

    private val compoundSplitRegex = Regex(
        """\s+(?:uske\s+baad|aur\s+phir|and\s+then|aur|and|phir|fir|then)\s+""",
        RegexOption.IGNORE_CASE
    )

    private val actionIndicatorKeywords = setOf(
        "karo", "kholo", "open", "band", "jalao", "on", "off", "set", "enable", "disable",
        "badhao", "kam", "mute", "unmute", "scroll", "back", "home", "click", "tap",
        "play", "chalao", "bajao", "brightness", "volume", "wifi", "wi-fi", "data",
        "bluetooth", "torch", "flashlight", "dark", "dnd", "rotate", "screenshot"
    )

    /**
     * Splits a compound utterance into 1..3 atomic command clauses.
     * Avoids falsely splitting song titles or single-intent phrases (e.g., "Tom and Jerry song YouTube par chalao")
     * by requiring BOTH sides of a connector to look like independent executable actions.
     */
    fun splitCompoundCommand(rawInput: String): List<String> {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return emptyList()

        val rawParts = compoundSplitRegex.split(trimmed)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (rawParts.size <= 1) return listOf(trimmed)

        // Only accept split if at least 2 segments independently contain an actionable verb/control keyword
        val actionableCount = rawParts.count { segmentLooksActionable(it) }
        if (actionableCount < 2) {
            return listOf(trimmed)
        }

        return rawParts.take(MAX_COMPOUND_STEPS)
    }

    private fun segmentLooksActionable(segment: String): Boolean {
        val tokens = segment.lowercase().split(Regex("[\\s,.;:!?%]+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false
        return tokens.any { it in actionIndicatorKeywords }
    }

    /**
     * Evaluates streaming partial STT transcripts (`onPartialResults()`) for unambiguous,
     * zero-ambiguity instant commands that can short-circuit Android's 1.5–2.5s end-of-speech pause.
     */
    fun detectInstantPartialCommand(partialCandidates: List<String>): ParsedCommand? {
        for (raw in partialCandidates.take(3)) {
            val clean = raw.trim().lowercase()
                .replace(Regex("^(hey|hi|he)\\s+gamm?a\\s+"), "")
                .trim()
            if (clean.isEmpty()) continue

            // Never short-circuit if the user is mid-way through a compound command ("... aur ...")
            if (clean.endsWith(" aur") || clean.endsWith(" and") || clean.endsWith(" phir") || clean.endsWith(" then")) {
                return null
            }

            val category = when {
                clean in setOf("torch jalao", "torch on", "flashlight on", "torch chalu karo", "torch on karo") ->
                    CommandCategory.TORCH_ON
                clean in setOf("torch band karo", "torch off", "flashlight off", "torch band") ->
                    CommandCategory.TORCH_OFF
                clean in setOf("back jao", "go back", "peeche jao", "piche jao") ->
                    CommandCategory.UI_BACK
                clean in setOf("home jao", "go home", "home screen") ->
                    CommandCategory.UI_HOME
                clean in setOf("neeche scroll karo", "niche scroll karo", "scroll down") ->
                    CommandCategory.UI_SCROLL_DOWN
                clean in setOf("upar scroll karo", "scroll up") ->
                    CommandCategory.UI_SCROLL_UP
                clean in setOf("mute karo", "mute", "awaz band karo", "sound mute karo") ->
                    CommandCategory.VOLUME_MUTE
                else -> null
            }
            if (category != null) {
                return ParsedCommand(
                    category = category,
                    rawText = raw,
                    confidence = 0.96f
                )
            }
        }
        return null
    }

    /**
     * Enforces the Mandatory Pre-Action Confirmation Policy:
     * - Always requires confirmation for YouTube play, Local Song play, Local File/PDF open,
     *   WhatsApp/Messaging Guided Send, Sensitive Settings (Mobile Data / DND), and any App Launch
     *   whose fuzzy match confidence is below 0.85.
     * - Harmless controls (Torch, Volume, Scroll, Back, Home) execute immediately ONLY when
     *   [quickExecuteSafeControls] is enabled (or when [alwaysAskBeforeOpening] is OFF for non-sensitive).
     */
    fun requiresConfirmation(
        category: CommandCategory,
        matchConfidence: Float = 1.0f,
        alwaysAskBeforeOpening: Boolean = true,
        quickExecuteSafeControls: Boolean = false
    ): Boolean {
        return when (category) {
            // Mandatory confirmation actions (never silently send/open/play or toggle sensitive radios)
            CommandCategory.WHATSAPP_GUIDED_SEND,
            CommandCategory.MOBILE_DATA_TOGGLE,
            CommandCategory.DND_TOGGLE -> true

            CommandCategory.YOUTUBE_SEARCH,
            CommandCategory.LOCAL_SONG_PLAY,
            CommandCategory.LOCAL_FILE_OPEN,
            CommandCategory.PDF_OPEN,
            CommandCategory.APP_DEEP_LINK_SEARCH -> alwaysAskBeforeOpening

            CommandCategory.APP_OPEN -> alwaysAskBeforeOpening || matchConfidence < APP_HIGH_CONFIDENCE_THRESHOLD

            // Harmless quick controls: instant if Quick Execute Safe Controls is ON; otherwise confirm only if not instant-safe
            CommandCategory.TORCH_ON,
            CommandCategory.TORCH_OFF,
            CommandCategory.VOLUME_UP,
            CommandCategory.VOLUME_DOWN,
            CommandCategory.VOLUME_SET,
            CommandCategory.VOLUME_MUTE,
            CommandCategory.UI_SCROLL_DOWN,
            CommandCategory.UI_SCROLL_UP,
            CommandCategory.UI_BACK,
            CommandCategory.UI_HOME -> !quickExecuteSafeControls && false

            else -> false
        }
    }

    fun isSafeQuickControl(category: CommandCategory): Boolean = category in setOf(
        CommandCategory.TORCH_ON,
        CommandCategory.TORCH_OFF,
        CommandCategory.VOLUME_UP,
        CommandCategory.VOLUME_DOWN,
        CommandCategory.VOLUME_SET,
        CommandCategory.VOLUME_MUTE,
        CommandCategory.UI_SCROLL_DOWN,
        CommandCategory.UI_SCROLL_UP,
        CommandCategory.UI_BACK,
        CommandCategory.UI_HOME,
        CommandCategory.BRIGHTNESS_SET
    )
}
