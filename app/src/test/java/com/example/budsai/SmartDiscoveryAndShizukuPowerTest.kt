package com.example.budsai

import com.example.budsai.core.command.CommandCategory
import com.example.budsai.core.command.ConfirmationDecision
import com.example.budsai.core.command.NaturalLanguageCommandEngine
import com.example.budsai.core.command.PendingConfirmationTarget
import com.example.budsai.core.command.PreActionConfirmationEngine
import com.example.budsai.core.system.ShizukuCommandRunner
import com.example.budsai.core.system.ShizukuCommandWhitelist
import com.example.budsai.core.system.ShizukuConnectionState
import com.example.budsai.data.preferences.PreferredVideoPlayer
import com.example.budsai.data.preferences.VoiceLanguageMode
import com.example.budsai.features.applications.AppLauncherEngine
import com.example.budsai.features.applications.InstalledAppInfo
import com.example.budsai.features.files.IndexedLocalFile
import com.example.budsai.features.files.LocalFileCategory
import com.example.budsai.features.files.LocalSmartFileIndexer
import com.example.budsai.features.media.SmartPlaybackExecutor
import com.example.budsai.features.media.YouTubeSmartSearchEngine
import com.example.budsai.features.media.YouTubeVideoCandidate
import com.example.budsai.services.MicrophoneRecordingState
import com.example.budsai.services.MicrophoneServiceSnapshot
import com.example.budsai.services.MicrophoneStateMachine
import com.example.budsai.services.MicrophoneTransitionEvent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartDiscoveryAndShizukuPowerTest {

    private val commandEngine = NaturalLanguageCommandEngine()

    // -------------------------------------------------------------------------
    // 1. Smart Hinglish Intent Extraction & Conversational Filler Stripping
    // -------------------------------------------------------------------------

    @Test
    fun parseYouTubeHinglishWithPhoneticTyposAndFillers() {
        val parsed = commandEngine.parseBestCandidate(
            candidates = listOf(
                "Tama Tama song utube par chalaye",
                "Tamma Tamma official song youtube par chalao"
            )
        )
        assertEquals(CommandCategory.YOUTUBE_SEARCH, parsed.category)
        assertTrue(
            "Expected tamma tamma in target, got '${parsed.target}'",
            parsed.target.contains("tamma", ignoreCase = true)
        )
        assertFalse(
            "Filler 'youtube par' should be stripped from '${parsed.target}'",
            parsed.target.contains("youtube", ignoreCase = true)
        )
    }

    @Test
    fun parseLocalFileHinglishZoologyPdfWithFillers() {
        val parsed = commandEngine.parseBestCandidate(
            candidates = listOf(
                "mere file manager me zoo logy pdf open karo"
            )
        )
        assertTrue(
            "Expected LOCAL_FILE_OPEN or PDF_OPEN, got ${parsed.category}",
            parsed.category == CommandCategory.LOCAL_FILE_OPEN || parsed.category == CommandCategory.PDF_OPEN
        )
        assertTrue(
            "Expected phonetic alias 'zoology' in target, got '${parsed.target}'",
            parsed.target.contains("zoology", ignoreCase = true)
        )
        assertFalse(
            "Filler 'file manager' should be stripped from '${parsed.target}'",
            parsed.target.contains("file manager", ignoreCase = true)
        )
    }

    @Test
    fun parseSessionQuickReplayCommands() {
        val replayFile = commandEngine.parse("Wahi PDF dobara kholo")
        assertEquals(CommandCategory.REPLAY_LAST_FILE, replayFile.category)

        val replaySong = commandEngine.parse("Last song phir se chalao")
        assertEquals(CommandCategory.REPLAY_LAST_MEDIA, replaySong.category)
    }

    // -------------------------------------------------------------------------
    // 2. Universal Any-App Fuzzy Matching
    // -------------------------------------------------------------------------

    @Test
    fun rankTopMatchesFindsArbitraryInstalledDeviceAppsWithTypos() {
        val installed = listOf(
            InstalledAppInfo("Calculator", "com.google.android.calculator", "calculator"),
            InstalledAppInfo("Physics Wallah", "xyz.penpencil.physicswala", "physics wallah"),
            InstalledAppInfo("Spotify", "com.spotify.music", "spotify"),
            InstalledAppInfo("NewPipe", "org.schabi.newpipe", "newpipe")
        )

        val typoMatches = AppLauncherEngine.rankTopMatches("calculater", installed, limit = 3)
        assertEquals("com.google.android.calculator", typoMatches.firstOrNull()?.packageName)

        val newPipeMatches = AppLauncherEngine.rankTopMatches("new pipe", installed, limit = 3)
        assertEquals("org.schabi.newpipe", newPipeMatches.firstOrNull()?.packageName)

        val pwMatches = AppLauncherEngine.rankTopMatches("physics wala", installed, limit = 3)
        assertEquals("xyz.penpencil.physicswala", pwMatches.firstOrNull()?.packageName)
    }

    // -------------------------------------------------------------------------
    // 3. YouTube View Count Parser & Best-View Ranking Algorithm
    // -------------------------------------------------------------------------

    @Test
    fun parseYouTubeViewCountsAcrossInternationalAndIndianFormats() {
        assertEquals(420_000_000L, YouTubeSmartSearchEngine.parseViewCount("420M views"))
        assertEquals(1_200_000_000L, YouTubeSmartSearchEngine.parseViewCount("1.2B views"))
        assertEquals(85_000L, YouTubeSmartSearchEngine.parseViewCount("85K views"))
        assertEquals(4_200_000L, YouTubeSmartSearchEngine.parseViewCount("42 lakh views"))
        assertEquals(420_123_456L, YouTubeSmartSearchEngine.parseViewCount("420,123,456 views"))
        assertEquals("420M", YouTubeSmartSearchEngine.formatViewCount(420_000_000L))
    }

    @Test
    fun scoreAndRankCandidatesPrefersHighViewOfficialSongOverCoversReactionsAndShorts() {
        val official = YouTubeVideoCandidate(
            videoId = "official1234",
            title = "Tamma Tamma Again - Full Song | Official Music Video",
            channelName = "T-Series",
            viewCount = 420_000_000L,
            formattedViews = "420M",
            durationText = "3:22",
            durationSeconds = 202,
            isShort = false,
            isOfficialChannel = true
        )
        val lowCover = YouTubeVideoCandidate(
            videoId = "cover1234567",
            title = "Tamma Tamma Song Acoustic Cover",
            channelName = "Bedroom Studio",
            viewCount = 50_000L,
            formattedViews = "50K",
            durationText = "3:10",
            durationSeconds = 190,
            isShort = false,
            isOfficialChannel = false
        )
        val reaction = YouTubeVideoCandidate(
            videoId = "react1234567",
            title = "Tamma Tamma Song Reaction Video!",
            channelName = "React Guys",
            viewCount = 1_200_000L,
            formattedViews = "1.2M",
            durationText = "8:45",
            durationSeconds = 525,
            isShort = false,
            isOfficialChannel = false
        )
        val shortClip = YouTubeVideoCandidate(
            videoId = "short1234567",
            title = "Tamma Tamma Dance #shorts",
            channelName = "Dance Clips",
            viewCount = 15_000_000L,
            formattedViews = "15M",
            durationText = "0:35",
            durationSeconds = 35,
            isShort = true,
            isOfficialChannel = false
        )

        val ranked = YouTubeSmartSearchEngine.scoreAndRankCandidates(
            candidates = listOf(lowCover, reaction, shortClip, official),
            query = "tamma tamma song",
            qualityModifiers = listOf("official"),
            limit = 3
        )

        assertEquals(3, ranked.size)
        assertEquals("official1234", ranked.first().videoId)
        assertTrue(ranked.first().rankScore > ranked[1].rankScore)
    }

    // -------------------------------------------------------------------------
    // 4. Local Fuzzy PDF & Document Matcher
    // -------------------------------------------------------------------------

    @Test
    fun localFuzzyMatcherRanksZoologyPdfsWithTypoResilienceAndPdfPriority() {
        val files = listOf(
            IndexedLocalFile(
                uriString = "content://doc/1",
                displayName = "BSc_Zoology_Notes_2026.pdf",
                normalizedName = "bsc_zoology_notes_2026.pdf",
                extension = "pdf",
                parentFolder = "Downloads",
                sizeBytes = 2_400_000L,
                lastModifiedMs = 2_000_000L,
                category = LocalFileCategory.PDF,
                source = "SAF"
            ),
            IndexedLocalFile(
                uriString = "content://doc/2",
                displayName = "Unit3_Zoology_Final.pdf",
                normalizedName = "unit3_zoology_final.pdf",
                extension = "pdf",
                parentFolder = "Study Notes",
                sizeBytes = 1_500_000L,
                lastModifiedMs = 1_500_000L,
                category = LocalFileCategory.PDF,
                source = "SAF"
            ),
            IndexedLocalFile(
                uriString = "content://doc/3",
                displayName = "Zoolgy_Ch1.pdf",
                normalizedName = "zoolgy_ch1.pdf",
                extension = "pdf",
                parentFolder = "WhatsApp Documents",
                sizeBytes = 900_000L,
                lastModifiedMs = 1_000_000L,
                category = LocalFileCategory.PDF,
                source = "SAF"
            ),
            IndexedLocalFile(
                uriString = "content://doc/4",
                displayName = "Physics_Optics_2025.pdf",
                normalizedName = "physics_optics_2025.pdf",
                extension = "pdf",
                parentFolder = "Downloads",
                sizeBytes = 1_100_000L,
                lastModifiedMs = 3_000_000L,
                category = LocalFileCategory.PDF,
                source = "SAF"
            )
        )

        val matches = LocalSmartFileIndexer.rankMatches(
            query = "zoology",
            files = files,
            fileTypeHint = "PDF",
            qualityModifiers = listOf("notes"),
            limit = 3
        )

        assertEquals(3, matches.size)
        assertEquals("BSc_Zoology_Notes_2026.pdf", matches[0].file.displayName)
        assertTrue(matches.any { it.file.displayName == "Unit3_Zoology_Final.pdf" })
        assertTrue(matches.any { it.file.displayName == "Zoolgy_Ch1.pdf" })
        assertFalse(matches.any { it.file.displayName == "Physics_Optics_2025.pdf" })
    }

    // -------------------------------------------------------------------------
    // 5. Mandatory Pre-Action Confirmation Classifier & State Machine
    // -------------------------------------------------------------------------

    @Test
    fun classifyConfirmationUtterancesAcrossHinglishHindiAndEnglish() {
        assertEquals(
            ConfirmationDecision.APPROVE,
            PreActionConfirmationEngine.classifyConfirmationUtterance(listOf("Haan play karo"))
        )
        assertEquals(
            ConfirmationDecision.APPROVE,
            PreActionConfirmationEngine.classifyConfirmationUtterance(listOf("Yes open"))
        )
        assertEquals(
            ConfirmationDecision.NEXT,
            PreActionConfirmationEngine.classifyConfirmationUtterance(listOf("Agla dikhao"))
        )
        assertEquals(
            ConfirmationDecision.NEXT,
            PreActionConfirmationEngine.classifyConfirmationUtterance(listOf("Doosra"))
        )
        assertEquals(
            ConfirmationDecision.CANCEL,
            PreActionConfirmationEngine.classifyConfirmationUtterance(listOf("Nahi mat kholo"))
        )
        assertEquals(
            ConfirmationDecision.CANCEL,
            PreActionConfirmationEngine.classifyConfirmationUtterance(listOf("Cancel"))
        )

        val prompt = PreActionConfirmationEngine.buildConfirmationPrompt(
            target = PendingConfirmationTarget.YouTubeFallbackSearch("Tamma Tamma"),
            language = VoiceLanguageMode.HINGLISH
        )
        assertTrue(prompt.contains("Tamma Tamma"))
    }

    @Test
    fun microphoneStateMachineHandlesAwaitingConfirmationApproveNextAndTimeout() {
        val initial = MicrophoneServiceSnapshot(
            state = MicrophoneRecordingState.PROCESSING_RESPONSE,
            wakePhrase = "Hey Gamma",
            returnToWakeWordAfterCommand = true,
            isForegroundPromoted = true
        )

        val entered = MicrophoneStateMachine.reduce(
            initial,
            MicrophoneTransitionEvent.EnterConfirmation("Tamma Tamma (420M views)")
        )
        assertTrue(entered.accepted)
        assertEquals(MicrophoneRecordingState.AWAITING_CONFIRMATION, entered.snapshot.state)
        assertTrue(entered.shouldReleaseWakeMic)

        val nextCand = MicrophoneStateMachine.reduce(
            entered.snapshot,
            MicrophoneTransitionEvent.ConfirmationNextCandidate("Candidate #2")
        )
        assertTrue(nextCand.accepted)
        assertEquals(MicrophoneRecordingState.AWAITING_CONFIRMATION, nextCand.snapshot.state)

        val approved = MicrophoneStateMachine.reduce(
            nextCand.snapshot,
            MicrophoneTransitionEvent.ConfirmationApproved
        )
        assertTrue(approved.accepted)
        assertEquals(MicrophoneRecordingState.PROCESSING_RESPONSE, approved.snapshot.state)

        val timedOut = MicrophoneStateMachine.reduce(
            entered.snapshot,
            MicrophoneTransitionEvent.ConfirmationTimedOut
        )
        assertTrue(timedOut.accepted)
        assertEquals(MicrophoneRecordingState.WAKE_WORD_LISTENING, timedOut.snapshot.state)
    }

    // -------------------------------------------------------------------------
    // 6. Shizuku Connection State Machine & Strict Command Whitelist Security
    // -------------------------------------------------------------------------

    @Test
    fun shizukuConnectionStateAndStrictWhitelistEnforceSecurityBoundaries() {
        assertEquals(
            ShizukuConnectionState.NOT_INSTALLED,
            ShizukuCommandRunner.computeConnectionState(isInstalled = false, isBinderAlive = false, isPermissionGranted = false)
        )
        assertEquals(
            ShizukuConnectionState.SERVICE_NOT_RUNNING,
            ShizukuCommandRunner.computeConnectionState(isInstalled = true, isBinderAlive = false, isPermissionGranted = false)
        )
        assertEquals(
            ShizukuConnectionState.PERMISSION_REQUIRED,
            ShizukuCommandRunner.computeConnectionState(isInstalled = true, isBinderAlive = true, isPermissionGranted = false)
        )
        assertEquals(
            ShizukuConnectionState.CONNECTED,
            ShizukuCommandRunner.computeConnectionState(isInstalled = true, isBinderAlive = true, isPermissionGranted = true)
        )

        val selfPkg = "com.aistudio.budsai.kzxqpm"

        // Allowed whitelisted commands
        assertTrue(
            ShizukuCommandWhitelist.isCommandAllowed(
                listOf("pm", "grant", selfPkg, "android.permission.RECORD_AUDIO"),
                selfPkg
            )
        )
        assertTrue(
            ShizukuCommandWhitelist.isCommandAllowed(
                listOf("appops", "set", selfPkg, "RUN_ANY_IN_BACKGROUND", "allow"),
                selfPkg
            )
        )
        assertTrue(
            ShizukuCommandWhitelist.isCommandAllowed(
                listOf("dumpsys", "deviceidle", "whitelist", "+org.schabi.newpipe"),
                selfPkg
            )
        )
        assertTrue(
            ShizukuCommandWhitelist.isCommandAllowed(
                listOf(
                    "am", "start", "--user", "0",
                    "-a", "android.intent.action.VIEW",
                    "-d", "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                    "-p", "org.schabi.newpipe"
                ),
                selfPkg
            )
        )
        assertTrue(
            ShizukuCommandWhitelist.isCommandAllowed(
                listOf("input", "keyevent", "KEYCODE_WAKEUP"),
                selfPkg
            )
        )

        // Strictly blocked dangerous / foreign / shell-injection commands
        assertFalse(ShizukuCommandWhitelist.isCommandAllowed(listOf("rm", "-rf", "/sdcard"), selfPkg))
        assertFalse(ShizukuCommandWhitelist.isCommandAllowed(listOf("sh", "-c", "id"), selfPkg))
        assertFalse(
            ShizukuCommandWhitelist.isCommandAllowed(
                listOf("pm", "grant", "com.other.evilapp", "android.permission.RECORD_AUDIO"),
                selfPkg
            )
        )
        assertFalse(
            ShizukuCommandWhitelist.isCommandAllowed(
                listOf("pm", "grant", "$selfPkg;reboot", "android.permission.RECORD_AUDIO"),
                selfPkg
            )
        )
        assertFalse(
            ShizukuCommandWhitelist.isCommandAllowed(
                listOf(
                    "am", "start", "--user", "0",
                    "-a", "android.intent.action.VIEW",
                    "-d", "https://evil.example.com/phish",
                    "-p", "org.schabi.newpipe"
                ),
                selfPkg
            )
        )
    }

    // -------------------------------------------------------------------------
    // 7. Strict Bluetooth SCO -> A2DP Handoff Order & Video Player Routing
    // -------------------------------------------------------------------------

    @Test
    fun orderedPlaybackPipelineStopsMicThenHandsOffA2dpThenLaunches() = runBlocking {
        val steps = mutableListOf<String>()
        val result = SmartPlaybackExecutor.executeOrderedPlaybackPipeline(
            stopMicAndVad = { steps += "STOP_MIC_VAD" },
            handoffScoToA2dp = { steps += "SCO_TO_A2DP_350MS" },
            launchAction = {
                steps += "LAUNCH_PLAYER"
                "OK"
            }
        )
        assertEquals("OK", result)
        assertEquals(listOf("STOP_MIC_VAD", "SCO_TO_A2DP_350MS", "LAUNCH_PLAYER"), steps)
    }

    @Test
    fun videoPlayerRoutePrefersNewPipeAndHandlesOfficialYouTubeWakePolicy() {
        val autoNewPipe = SmartPlaybackExecutor.resolveVideoPlayerRoute(
            preferredPlayer = PreferredVideoPlayer.AUTO_NEWPIPE_FIRST,
            installedNewPipePackage = "org.schabi.newpipe",
            isYouTubeInstalled = true,
            wakeScreenForOfficialYouTube = true,
            isScreenOff = true
        )
        assertEquals("org.schabi.newpipe", autoNewPipe.targetPackage)
        assertFalse("NewPipe should NOT wake screen", autoNewPipe.shouldWakeScreenIfLocked)

        val fallbackYouTubeWake = SmartPlaybackExecutor.resolveVideoPlayerRoute(
            preferredPlayer = PreferredVideoPlayer.AUTO_NEWPIPE_FIRST,
            installedNewPipePackage = null,
            isYouTubeInstalled = true,
            wakeScreenForOfficialYouTube = true,
            isScreenOff = true
        )
        assertEquals(SmartPlaybackExecutor.YOUTUBE_PACKAGE, fallbackYouTubeWake.targetPackage)
        assertTrue(fallbackYouTubeWake.shouldWakeScreenIfLocked)

        val chooser = SmartPlaybackExecutor.resolveVideoPlayerRoute(
            preferredPlayer = PreferredVideoPlayer.SYSTEM_CHOOSER,
            installedNewPipePackage = "org.schabi.newpipe",
            isYouTubeInstalled = true,
            wakeScreenForOfficialYouTube = false,
            isScreenOff = false
        )
        assertTrue(chooser.useSystemChooser)
    }
}
