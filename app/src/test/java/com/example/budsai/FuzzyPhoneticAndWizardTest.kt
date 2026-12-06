package com.example.budsai

import com.example.budsai.core.command.CommandCategory
import com.example.budsai.core.command.FuzzyPhoneticMatcher
import com.example.budsai.core.command.NaturalLanguageCommandEngine
import com.example.budsai.core.permissions.PermissionSnapshot
import com.example.budsai.core.system.ShizukuSystemBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyPhoneticAndWizardTest {

    private val engine = NaturalLanguageCommandEngine()

    @Test
    fun levenshteinDistanceAndSimilarityAreAccurate() {
        assertEquals(0, FuzzyPhoneticMatcher.levenshteinDistance("battery", "battery"))
        assertEquals(1, FuzzyPhoneticMatcher.levenshteinDistance("battry", "battery"))
        assertEquals(1, FuzzyPhoneticMatcher.levenshteinDistance("volum", "volume"))
        assertTrue(FuzzyPhoneticMatcher.similarity("battery status", "battry statas") > 0.80f)
    }

    @Test
    fun phoneticAliasAndFuzzyRewriteFixesHinglishMishearings() {
        val whatsappCmd = engine.parse("what's up kholo")
        assertEquals(CommandCategory.APP_OPEN, whatsappCmd.category)
        assertTrue(whatsappCmd.target.contains("whatsapp", ignoreCase = true))

        val volUp = engine.parse("volum badho")
        assertEquals(CommandCategory.VOLUME_UP, volUp.category)

        val battery = engine.parse("battry statas")
        assertEquals(CommandCategory.BATTERY_STATUS, battery.category)

        val youtube = engine.parse("u tube pe lo-fi music chalao")
        assertEquals(CommandCategory.YOUTUBE_SEARCH, youtube.category)
        assertTrue(youtube.target.contains("lo-fi", ignoreCase = true))

        val nextSong = engine.parse("necks song")
        assertEquals(CommandCategory.MEDIA_NEXT, nextSong.category)
    }

    @Test
    fun parseBestCandidateSelectsAccurateCommandFromTopFiveNBest() {
        val timeFromThirdCandidate = engine.parseBestCandidate(
            candidates = listOf(
                "um watch",
                "water thyme",
                "what time is it",
                "what's tight",
                "watch timer"
            ),
            confidenceScores = floatArrayOf(0.88f, 0.72f, 0.79f, 0.65f, 0.50f)
        )
        assertEquals(CommandCategory.TELL_TIME, timeFromThirdCandidate.category)

        val youtubeFromFourthCandidate = engine.parseBestCandidate(
            candidates = listOf(
                "some random noise",
                "to play",
                "you to kesariya",
                "youtube par kesariya chalao",
                "u tube"
            ),
            confidenceScores = floatArrayOf(0.60f, 0.55f, 0.50f, 0.74f, 0.40f)
        )
        assertEquals(CommandCategory.YOUTUBE_SEARCH, youtubeFromFourthCandidate.category)
        assertTrue(youtubeFromFourthCandidate.target.contains("kesariya", ignoreCase = true))
    }

    @Test
    fun shizukuAutoUnlockPlanRespectsApiLevelsAndSelfScope() {
        val pkg = "com.aistudio.budsai.kzxqpm"
        val listener = "$pkg/com.example.budsai.services.BudsAiNotificationListenerService"

        val api29Plan = ShizukuSystemBridge.buildAutoUnlockPlan(pkg, listener, sdkInt = 29)
        assertTrue(api29Plan.any { it.serviceName == "package" && it.args.contains("android.permission.RECORD_AUDIO") })
        assertTrue(api29Plan.none { it.args.contains("android.permission.BLUETOOTH_CONNECT") })
        assertTrue(api29Plan.none { it.args.contains("android.permission.POST_NOTIFICATIONS") })
        assertTrue(api29Plan.any { it.serviceName == "appops" && it.args.contains("RUN_ANY_IN_BACKGROUND") })
        assertTrue(api29Plan.any { it.serviceName == "deviceidle" && it.args.contains("+$pkg") })
        assertTrue(api29Plan.any { it.serviceName == "notification" && it.args.contains(listener) })

        val api36Plan = ShizukuSystemBridge.buildAutoUnlockPlan(pkg, listener, sdkInt = 36)
        assertTrue(api36Plan.any { it.args.contains("android.permission.POST_NOTIFICATIONS") })
        assertTrue(api36Plan.any { it.args.contains("android.permission.BLUETOOTH_CONNECT") })
        assertTrue(api36Plan.any { it.args.contains("android.permission.BLUETOOTH_SCAN") })
        assertTrue(api36Plan.all { step -> step.args.any { it.contains(pkg) } })

        assertTrue(ShizukuSystemBridge.buildAutoUnlockPlan("   ", listener, sdkInt = 36).isEmpty())
    }

    @Test
    fun permissionSnapshotWizardProgressCountsAllSevenPillars() {
        val partial = PermissionSnapshot(
            recordAudioGranted = true,
            bluetoothConnectGranted = true,
            postNotificationsGranted = true,
            notificationAccessEnabled = false,
            voiceKeyboardEnabled = false,
            voiceKeyboardSelected = false,
            isDefaultAssistant = false,
            batteryOptimizationExempt = false,
            mediaAudioReady = true
        )
        assertEquals(7, partial.wizardTotalCount)
        assertEquals(4, partial.wizardCompletedCount)

        val full = partial.copy(
            notificationAccessEnabled = true,
            batteryOptimizationExempt = true,
            isDefaultAssistant = true
        )
        assertEquals(7, full.wizardCompletedCount)
    }
}
