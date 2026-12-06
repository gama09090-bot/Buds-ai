package com.example.budsai

import com.example.budsai.core.audio.SoftVoiceAudioProcessor
import com.example.budsai.core.audio.SoftVoicePreset
import com.example.budsai.core.command.CommandCategory
import com.example.budsai.core.command.CompoundCommandPlanner
import com.example.budsai.core.command.ConfirmationDecision
import com.example.budsai.core.command.NaturalLanguageCommandEngine
import com.example.budsai.core.command.PreActionConfirmationEngine
import com.example.budsai.core.system.DeviceSettingsController
import com.example.budsai.core.system.ShizukuCommandWhitelist
import com.example.budsai.data.preferences.UserSettings
import com.example.budsai.features.applications.InstalledAppIndexer
import com.example.budsai.features.automation.UiNodeMatcher
import com.example.budsai.features.automation.UiNodeSnapshot
import com.example.budsai.features.files.IndexedLocalFile
import com.example.budsai.features.files.LocalFileCategory
import com.example.budsai.features.files.LocalSmartFileIndexer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class UltraLowLatencyUniversalAgentTest {

    private val engine = NaturalLanguageCommandEngine()
    private val callerPkg = "com.aistudio.budsai.kzxqpm"

    // --- 1. Soft-Voice Digital Pre-Amp, Adaptive Noise-Floor VAD & 400ms Pre-Roll Buffer ---

    @Test
    fun softVoicePreAmpBoostsQuietWhispersAndSoftClipsLoudPeaks() {
        val quietSample = 0.04f
        val boostedQuiet = SoftVoiceAudioProcessor.applySoftClipGain(quietSample, gain = 3.0f)
        assertEquals(0.12f, boostedQuiet, 0.005f)

        val loudSample = 0.85f
        val softClippedLoud = SoftVoiceAudioProcessor.applySoftClipGain(loudSample, gain = 3.5f)
        assertTrue("Loud peaks must remain strictly bounded inside [-0.98, 0.98]", abs(softClippedLoud) <= 0.981f)
        assertTrue("Loud peaks must retain positive polarity", softClippedLoud > 0.90f)
    }

    @Test
    fun adaptiveNoiseFloorVadDetectsQuietSpeechInWhisperModeAndBluetoothProfile() {
        val processor = SoftVoiceAudioProcessor(sampleRateHz = 8_000)
        // 1. Feed 20 quiet ambient silence frames so EMA settles around low background floor
        val silenceFrame = ShortArray(320) { i -> ((i % 3) - 1).toShort() }
        repeat(20) {
            val res = processor.processFrame(
                samples = silenceFrame,
                readCount = silenceFrame.size,
                softVoiceBoostEnabled = true,
                configuredGain = 3.0f,
                preset = SoftVoicePreset.WHISPER,
                sensitivity = 0.72f,
                isBluetoothMicActive = true
            )
            assertFalse("Silence must not false-trigger VAD", res.isSpeechActive)
        }

        // 2. Feed a low-volume 1000 Hz speech-band sine wave (~2.2% of full scale, simulating a whisper)
        val whisperFrame = ShortArray(320) { i ->
            (sin(2.0 * PI * 1000.0 * i / 8_000.0) * 720.0).toInt().toShort()
        }
        val whisperAnalysis = processor.processFrame(
            samples = whisperFrame,
            readCount = whisperFrame.size,
            softVoiceBoostEnabled = true,
            configuredGain = 3.0f,
            preset = SoftVoicePreset.WHISPER,
            sensitivity = 0.72f,
            isBluetoothMicActive = true
        )
        assertTrue("Whisper speech-band signal should trigger adaptive VAD", whisperAnalysis.isSpeechActive)
        assertTrue("Bluetooth profile should boost effective gain", whisperAnalysis.appliedGain > 3.0f)
        assertTrue("SNR should exceed whisper margin", whisperAnalysis.snrDb > 6.0f)
    }

    @Test
    fun circularPreRollBufferRetainsChronological400msSamples() {
        val processor = SoftVoiceAudioProcessor(sampleRateHz = 8_000)
        // 400ms at 8 kHz = 3200 samples
        assertEquals(3_200, processor.preRollCapacitySamples())

        // Write 4000 samples (wraps around circular buffer)
        val block = ShortArray(1_000) { idx -> (idx + 1).toShort() }
        repeat(4) {
            processor.processFrame(
                samples = block,
                readCount = block.size,
                softVoiceBoostEnabled = false,
                configuredGain = 1.0f,
                preset = SoftVoicePreset.NORMAL,
                sensitivity = 0.65f,
                isBluetoothMicActive = false
            )
        }
        val snapshot = processor.snapshotPreRollPcm()
        assertEquals(3_200, snapshot.size)
        // Last written sample should correspond to the tail of block (sample value 1000)
        assertTrue("Snapshot tail should match newest PCM samples", snapshot.last() > 900)
    }

    // --- 2. Ultra-Low-Latency Instant Partial Confirmation & Instant Commands ---

    @Test
    fun partialConfirmationAndInstantSafeCommandsTriggerImmediately() {
        assertEquals(ConfirmationDecision.APPROVE, PreActionConfirmationEngine.classifyConfirmationUtterance(listOf("haan")))
        assertEquals(ConfirmationDecision.APPROVE, PreActionConfirmationEngine.classifyConfirmationUtterance(listOf("yes")))
        assertEquals(ConfirmationDecision.NEXT, PreActionConfirmationEngine.classifyConfirmationUtterance(listOf("agla")))
        assertEquals(ConfirmationDecision.CANCEL, PreActionConfirmationEngine.classifyConfirmationUtterance(listOf("nahi")))

        assertEquals(CommandCategory.TORCH_ON, CompoundCommandPlanner.detectInstantPartialCommand(listOf("torch jalao"))?.category)
        assertEquals(CommandCategory.UI_BACK, CompoundCommandPlanner.detectInstantPartialCommand(listOf("back jao"))?.category)
        assertEquals(CommandCategory.UI_HOME, CompoundCommandPlanner.detectInstantPartialCommand(listOf("home jao"))?.category)
        assertEquals(CommandCategory.UI_SCROLL_DOWN, CompoundCommandPlanner.detectInstantPartialCommand(listOf("neeche scroll karo"))?.category)
        assertEquals(CommandCategory.VOLUME_MUTE, CompoundCommandPlanner.detectInstantPartialCommand(listOf("mute karo"))?.category)
        // Must not short-circuit an unfinished compound phrase
        assertNull(CompoundCommandPlanner.detectInstantPartialCommand(listOf("torch jalao aur")))
    }

    // --- 3. Multi-Step Compound Command Planner & Safety Confirmation Policy ---

    @Test
    fun compoundCommandPlannerSplitsUpToThreeStepsWithoutBreakingSongTitles() {
        val twoSteps = CompoundCommandPlanner.splitCompoundCommand("Brightness 30% karo aur Wi-Fi on karo")
        assertEquals(2, twoSteps.size)
        assertEquals("Brightness 30% karo", twoSteps[0])
        assertEquals("Wi-Fi on karo", twoSteps[1])

        val fourStepsCapped = CompoundCommandPlanner.splitCompoundCommand(
            "Torch jalao aur Wi-Fi on karo phir brightness 50 karo then mute karo"
        )
        assertEquals(3, fourStepsCapped.size)

        // Must NOT split single-intent song titles containing "and"
        val songPhrase = CompoundCommandPlanner.splitCompoundCommand("Tom and Jerry song YouTube par chalao")
        assertEquals(1, songPhrase.size)
    }

    @Test
    fun mandatoryConfirmationGateEnforcedForSendSensitiveSettingsAndLowConfidenceApps() {
        // Quick Execute Safe Controls MUST default to OFF
        assertFalse(UserSettings().quickExecuteSafeControls)

        // Always confirm Send, Mobile Data, and DND even if alwaysAskBeforeOpening = false
        assertTrue(CompoundCommandPlanner.requiresConfirmation(CommandCategory.WHATSAPP_GUIDED_SEND, 1.0f, alwaysAskBeforeOpening = false))
        assertTrue(CompoundCommandPlanner.requiresConfirmation(CommandCategory.MOBILE_DATA_TOGGLE, 1.0f, alwaysAskBeforeOpening = false))
        assertTrue(CompoundCommandPlanner.requiresConfirmation(CommandCategory.DND_TOGGLE, 1.0f, alwaysAskBeforeOpening = false))

        // Low-confidence (<85%) app match MUST confirm even if alwaysAskBeforeOpening = false
        assertTrue(CompoundCommandPlanner.requiresConfirmation(CommandCategory.APP_OPEN, 0.78f, alwaysAskBeforeOpening = false))
        // High-confidence (>=85%) app match skips confirmation only when alwaysAskBeforeOpening = false
        assertFalse(CompoundCommandPlanner.requiresConfirmation(CommandCategory.APP_OPEN, 0.96f, alwaysAskBeforeOpening = false))
        assertTrue(CompoundCommandPlanner.requiresConfirmation(CommandCategory.APP_OPEN, 0.96f, alwaysAskBeforeOpening = true))
    }

    // --- 4. Universal App Recognizer & Deep-Link Intents ---

    @Test
    fun universalAppIndexerMatchesAliasesFuzzyTyposAndDeepLinks() {
        val sampleApps = listOf(
            InstalledAppIndexer.buildEntry("WhatsApp", "com.whatsapp"),
            InstalledAppIndexer.buildEntry("Instagram", "com.instagram.android"),
            InstalledAppIndexer.buildEntry("YouTube", "com.google.android.youtube"),
            InstalledAppIndexer.buildEntry("NewPipe", "org.schabi.newpipe"),
            InstalledAppIndexer.buildEntry("Chrome", "com.android.chrome"),
            InstalledAppIndexer.buildEntry("Maps", "com.google.android.apps.maps")
        )

        val waMatch = InstalledAppIndexer.rankMatchesAcrossCandidates(listOf("wa"), sampleApps).firstOrNull()
        assertEquals("com.whatsapp", waMatch?.entry?.packageName)

        val instaMatch = InstalledAppIndexer.rankMatchesAcrossCandidates(listOf("insta"), sampleApps).firstOrNull()
        assertEquals("com.instagram.android", instaMatch?.entry?.packageName)

        val npMatch = InstalledAppIndexer.rankMatchesAcrossCandidates(listOf("np"), sampleApps).firstOrNull()
        assertEquals("org.schabi.newpipe", npMatch?.entry?.packageName)

        val fuzzyMatch = InstalledAppIndexer.rankMatchesAcrossCandidates(
            listOf("watsap", "what's app"),
            sampleApps
        ).firstOrNull()
        assertEquals("com.whatsapp", fuzzyMatch?.entry?.packageName)

        val chromeSpec = InstalledAppIndexer.resolveDeepLinkSpec("chrome", "weather Jaipur", sampleApps)
        assertNotNull(chromeSpec)
        assertEquals("com.android.chrome", chromeSpec?.targetPackage)
        assertTrue(chromeSpec!!.uriString.contains("weather%20Jaipur"))

        val mapsSpec = InstalledAppIndexer.resolveDeepLinkSpec("maps", "Jaipur", sampleApps)
        assertNotNull(mapsSpec)
        assertEquals("geo:0,0?q=Jaipur", mapsSpec?.uriString)
    }

    // --- 5. Unified Local Songs & Multi-Type File Recognition ---

    @Test
    fun unifiedLocalFileIndexerRanksAudioVideoApkZipAndPdfAccurately() {
        val now = 1_750_000_000_000L
        val files = listOf(
            IndexedLocalFile("content://1", "Kesariya_Full_Song.mp3", "kesariya_full_song.mp3", "mp3", "Music", 4_200_000, now, LocalFileCategory.AUDIO, "MediaStore"),
            IndexedLocalFile("content://2", "Zoology_Notes_Ch1.pdf", "zoology_notes_ch1.pdf", "pdf", "Downloads", 1_500_000, now, LocalFileCategory.PDF, "SAF"),
            IndexedLocalFile("content://3", "NewPipe_v0.27.apk", "newpipe_v0.27.apk", "apk", "Downloads", 12_000_000, now, LocalFileCategory.APK, "MediaStore"),
            IndexedLocalFile("content://4", "Trip_Video_Goa.mp4", "trip_video_goa.mp4", "mp4", "Movies", 45_000_000, now, LocalFileCategory.VIDEO, "MediaStore"),
            IndexedLocalFile("content://5", "College_Backup.zip", "college_backup.zip", "zip", "Downloads", 8_000_000, now, LocalFileCategory.ARCHIVE, "MediaStore")
        )

        val songMatch = LocalSmartFileIndexer.rankMatches("kesariya", files, fileTypeHint = "AUDIO").firstOrNull()
        assertEquals("Kesariya_Full_Song.mp3", songMatch?.file?.displayName)

        val apkMatch = LocalSmartFileIndexer.rankMatches("newpipe", files, fileTypeHint = "APK").firstOrNull()
        assertEquals("NewPipe_v0.27.apk", apkMatch?.file?.displayName)

        val videoMatch = LocalSmartFileIndexer.rankMatches("goa", files, fileTypeHint = "VIDEO").firstOrNull()
        assertEquals("Trip_Video_Goa.mp4", videoMatch?.file?.displayName)

        val parsedLocalSong = engine.parse("Phone mein Kesariya bajao")
        assertEquals(CommandCategory.LOCAL_SONG_PLAY, parsedLocalSong.category)
        assertTrue(parsedLocalSong.target.contains("kesariya"))
    }

    // --- 6. In-App Accessibility Node Fuzzy Matcher & Screen Summarizer ---

    @Test
    fun accessibilityNodeMatcherFindsClickTargetsEditableFieldsSendButtonAndSummarizesScreen() {
        val nodes = listOf(
            UiNodeSnapshot(id = 1, text = "Search chats", hintText = "Search", className = "android.widget.EditText", isEditable = true, isVisibleToUser = true),
            UiNodeSnapshot(id = 2, text = "Subscribe", isClickable = true, isVisibleToUser = true),
            UiNodeSnapshot(id = 3, contentDescription = "Send", viewIdResourceName = "com.whatsapp:id/send", isClickable = true, isVisibleToUser = true),
            UiNodeSnapshot(id = 4, text = "Rahul Sharma", isVisibleToUser = true),
            UiNodeSnapshot(id = 5, text = "Meeting at 5 PM", isVisibleToUser = true)
        )

        val clickMatch = UiNodeMatcher.findBestClickableMatch("subcribe", nodes)
        assertEquals(2, clickMatch?.node?.id)

        val editNode = UiNodeMatcher.findBestEditableNode(nodes, preferSearchField = true)
        assertEquals(1, editNode?.id)

        val sendNode = UiNodeMatcher.findSendButtonNode(nodes)
        assertEquals(3, sendNode?.id)

        val summary = UiNodeMatcher.summarizeScreenNodes(nodes)
        assertTrue(summary.contains("Rahul Sharma"))
        assertTrue(summary.contains("Meeting at 5 PM"))
    }

    // --- 7. System Settings Parsing & Whitelisted Shizuku Settings Commands ---

    @Test
    fun deviceSettingsCommandsAndShizukuWhitelistEnforceStrictSafety() {
        assertEquals(CommandCategory.TORCH_ON, engine.parse("Torch jalao").category)
        assertEquals(CommandCategory.TORCH_OFF, engine.parse("Torch band karo").category)
        assertEquals("70", engine.parse("Volume 70% karo").target)
        assertEquals(CommandCategory.BRIGHTNESS_SET, engine.parse("Brightness 40% karo").category)
        assertEquals(CommandCategory.WIFI_TOGGLE, engine.parse("Wi-Fi on karo").category)
        assertEquals(CommandCategory.MOBILE_DATA_TOGGLE, engine.parse("Mobile data band karo").category)
        assertEquals(CommandCategory.DARK_MODE_TOGGLE, engine.parse("Dark mode on karo").category)
        assertEquals(CommandCategory.DND_TOGGLE, engine.parse("Do not disturb on karo").category)
        assertEquals(CommandCategory.AUTO_ROTATE_TOGGLE, engine.parse("Auto rotate off karo").category)
        assertEquals(CommandCategory.OPEN_SETTINGS_PAGE, engine.parse("Battery settings kholo").category)
        assertEquals(CommandCategory.WHATSAPP_GUIDED_SEND, engine.parse("WhatsApp mein Rahul ko Hi bhejo").category)
        assertEquals(CommandCategory.UI_CLICK, engine.parse("Subscribe par click karo").category)
        assertEquals(CommandCategory.UI_READ_SCREEN, engine.parse("Screen par kya likha hai").category)
        assertEquals(CommandCategory.APP_DEEP_LINK_SEARCH, engine.parse("Chrome mein weather search karo").category)

        assertEquals(127, DeviceSettingsController.percentToBrightnessByte(50))

        // Whitelisted Shizuku hardware/settings commands pass
        assertTrue(ShizukuCommandWhitelist.isCommandAllowed(listOf("svc", "wifi", "enable"), callerPkg))
        assertTrue(ShizukuCommandWhitelist.isCommandAllowed(listOf("svc", "data", "disable"), callerPkg))
        assertTrue(ShizukuCommandWhitelist.isCommandAllowed(listOf("svc", "bluetooth", "enable"), callerPkg))
        assertTrue(ShizukuCommandWhitelist.isCommandAllowed(listOf("settings", "put", "system", "screen_brightness", "128"), callerPkg))
        assertTrue(ShizukuCommandWhitelist.isCommandAllowed(listOf("settings", "put", "system", "accelerometer_rotation", "1"), callerPkg))
        assertTrue(ShizukuCommandWhitelist.isCommandAllowed(listOf("cmd", "uimode", "night", "yes"), callerPkg))

        // Out-of-bounds / arbitrary / injection commands MUST be rejected
        assertFalse(ShizukuCommandWhitelist.isCommandAllowed(listOf("settings", "put", "system", "screen_brightness", "999"), callerPkg))
        assertFalse(ShizukuCommandWhitelist.isCommandAllowed(listOf("svc", "wifi", "enable; rm -rf /"), callerPkg))
        assertFalse(ShizukuCommandWhitelist.isCommandAllowed(listOf("sh", "-c", "svc wifi enable"), callerPkg))
        assertFalse(ShizukuCommandWhitelist.isCommandAllowed(listOf("settings", "put", "secure", "enabled_accessibility_services", "evil"), callerPkg))
    }
}
