package com.example.budsai

import com.example.budsai.core.command.CommandCategory
import com.example.budsai.core.command.NaturalLanguageCommandEngine
import com.example.budsai.core.command.ParsedCommand
import com.example.budsai.services.AssistantSessionRoute
import com.example.budsai.services.LockScreenCommandPolicy
import com.example.budsai.services.LockScreenSafetyTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceInteractionPolicyTest {

    private val engine = NaturalLanguageCommandEngine()

    @Test
    fun lockScreenSafeCommands_executeDirectlyInSession_withoutUnlock() {
        val safeCommands = listOf(
            "What time is it",
            "Aaj kya tarikh hai",
            "Check battery status",
            "Pause music",
            "Next song",
            "Volume down",
            "Bluetooth status"
        )
        safeCommands.forEach { spoken ->
            val parsed = engine.parse(spoken)
            val decision = LockScreenCommandPolicy.evaluate(parsed, isDeviceLocked = true)
            assertEquals("Expected safe tier for '$spoken'", LockScreenSafetyTier.SAFE_ON_LOCK_SCREEN, decision.safetyTier)
            assertEquals("Expected direct execution for '$spoken'", AssistantSessionRoute.EXECUTE_IN_SESSION, decision.route)
        }
    }

    @Test
    fun sensitiveCommands_onLockScreen_requireUnlockBeforeExecution() {
        val privateCategories = listOf(
            CommandCategory.APP_OPEN,
            CommandCategory.APP_CLOSE,
            CommandCategory.MESSAGE_READ,
            CommandCategory.MESSAGE_REPLY,
            CommandCategory.PDF_READ,
            CommandCategory.PDF_LIST,
            CommandCategory.DIAL_CALL,
            CommandCategory.GOOGLE_SEARCH,
            CommandCategory.YOUTUBE_SEARCH
        )
        privateCategories.forEach { category ->
            val parsed = ParsedCommand(category = category, rawText = "test $category")
            val decision = LockScreenCommandPolicy.evaluate(parsed, isDeviceLocked = true)
            assertEquals(LockScreenSafetyTier.REQUIRES_DEVICE_UNLOCK, decision.safetyTier)
            assertEquals(AssistantSessionRoute.REQUIRE_UNLOCK_AND_HANDOFF, decision.route)
        }
    }

    @Test
    fun unlockedDevice_executesDirectActionsInSession_andHandsOffRichUiFlows() {
        // Unlocked direct actions execute cleanly in the floating overlay
        val openWhatsApp = engine.parse("Open WhatsApp")
        assertEquals(
            AssistantSessionRoute.EXECUTE_IN_SESSION,
            LockScreenCommandPolicy.evaluate(openWhatsApp, isDeviceLocked = false).route
        )

        val ytSearch = engine.parse("YouTube pe lo-fi music chalao")
        assertEquals(
            AssistantSessionRoute.EXECUTE_IN_SESSION,
            LockScreenCommandPolicy.evaluate(ytSearch, isDeviceLocked = false).route
        )

        // Rich multi-turn / PDF / Notification commands hand off to MainActivity
        val readPdf = ParsedCommand(CommandCategory.PDF_READ, "Read my PDF")
        assertEquals(
            AssistantSessionRoute.HANDOFF_TO_FULL_APP,
            LockScreenCommandPolicy.evaluate(readPdf, isDeviceLocked = false).route
        )

        val readMsg = ParsedCommand(CommandCategory.MESSAGE_READ, "Papa ka message padho")
        assertEquals(
            AssistantSessionRoute.HANDOFF_TO_FULL_APP,
            LockScreenCommandPolicy.evaluate(readMsg, isDeviceLocked = false).route
        )
    }

    @Test
    fun describeShowFlags_formatsLockScreenAndGestureLabelsClearly() {
        val lockAssist = LockScreenCommandPolicy.describeShowFlags(showFlags = 1, isKeyguardLocked = true)
        assertTrue(lockAssist.contains("Lock Screen"))

        val unlockedVoice = LockScreenCommandPolicy.describeShowFlags(showFlags = 2, isKeyguardLocked = false)
        assertTrue(unlockedVoice.contains("Voice Assist"))
    }
}
