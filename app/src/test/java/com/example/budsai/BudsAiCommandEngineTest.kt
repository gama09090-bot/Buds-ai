package com.example.budsai

import com.example.budsai.core.command.CommandCategory
import com.example.budsai.core.command.DialogStateMachine
import com.example.budsai.core.command.NaturalLanguageCommandEngine
import com.example.budsai.core.command.PendingDialogState
import com.example.budsai.core.security.PrivacyGuard
import com.example.budsai.core.voice.VoiceRecognitionEngine
import com.example.budsai.data.database.CustomAliasEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Comprehensive unit test suite validating 35+ Hindi, English, and Hinglish commands,
 * multi-turn confirmation flows, custom aliases, speech error mapping, and privacy guards.
 */
class BudsAiCommandEngineTest {

    private val engine = NaturalLanguageCommandEngine()
    private val dialog = DialogStateMachine()

    @Test
    fun `test 35 Hindi English and Hinglish command variations`() {
        val cases = listOf(
            "WhatsApp kholo" to (CommandCategory.APP_OPEN to "WhatsApp"),
            "YouTube open karo" to (CommandCategory.APP_OPEN to "YouTube"),
            "Instagram open karo" to (CommandCategory.APP_OPEN to "Instagram"),
            "Camera kholo" to (CommandCategory.APP_OPEN to "Camera"),
            "Settings kholo" to (CommandCategory.APP_OPEN to "Settings"),
            "व्हाट्सएप खोलो" to (CommandCategory.APP_OPEN to "WhatsApp"),
            "सेटिंग्स खोलो" to (CommandCategory.APP_OPEN to "Settings"),
            "PDF Reader open karo" to (CommandCategory.APP_OPEN to "BUDS AI PDF"),
            "Launch Spotify" to (CommandCategory.APP_OPEN to "Spotify"),
            "Chrome kholo" to (CommandCategory.APP_OPEN to "Chrome"),
            "Find app Telegram" to (CommandCategory.APP_SEARCH to "telegram"),
            "Agla song chalao" to (CommandCategory.MEDIA_NEXT to ""),
            "Next track" to (CommandCategory.MEDIA_NEXT to ""),
            "अगला गाना" to (CommandCategory.MEDIA_NEXT to ""),
            "Pichla gana chalao" to (CommandCategory.MEDIA_PREVIOUS to ""),
            "Previous song" to (CommandCategory.MEDIA_PREVIOUS to ""),
            "Pause music" to (CommandCategory.MEDIA_PAUSE to ""),
            "Gaana roko" to (CommandCategory.MEDIA_PAUSE to ""),
            "Play music" to (CommandCategory.MEDIA_PLAY to ""),
            "Gaana chalao" to (CommandCategory.MEDIA_PLAY to ""),
            "Now playing" to (CommandCategory.MEDIA_INFO to ""),
            "Volume kam karo" to (CommandCategory.VOLUME_DOWN to ""),
            "आवाज कम करो" to (CommandCategory.VOLUME_DOWN to ""),
            "Volume badhao" to (CommandCategory.VOLUME_UP to ""),
            "Increase volume" to (CommandCategory.VOLUME_UP to ""),
            "Google par Rajasthan history search karo" to (CommandCategory.GOOGLE_SEARCH to "rajasthan history"),
            "India population search karo" to (CommandCategory.GOOGLE_SEARCH to "india population"),
            "Latest technology news kholo" to (CommandCategory.GOOGLE_SEARCH to "latest technology news"),
            "YouTube par Kotlin tutorial search karo" to (CommandCategory.YOUTUBE_SEARCH to "kotlin tutorial"),
            "Papa ka message padho" to (CommandCategory.MESSAGE_READ to "papa"),
            "Read notifications" to (CommandCategory.MESSAGE_READ to ""),
            "Message bhejo" to (CommandCategory.MESSAGE_REPLY to ""),
            "Voice keyboard kholo" to (CommandCategory.VOICE_TYPING to ""),
            "Meri PDF files ke naam batao" to (CommandCategory.PDF_LIST to ""),
            "Constitution PDF kholo" to (CommandCategory.PDF_OPEN to "constitution"),
            "Constitution PDF padho" to (CommandCategory.PDF_READ to "constitution"),
            "Agla page padho" to (CommandCategory.PDF_NEXT_PAGE to ""),
            "Pichla page padho" to (CommandCategory.PDF_PREV_PAGE to ""),
            "PDF reading band karo" to (CommandCategory.PDF_STOP to ""),
            "Bluetooth status" to (CommandCategory.BLUETOOTH_STATUS to ""),
            "Help" to (CommandCategory.HELP to "")
        )

        for ((utterance, expected) in cases) {
            val parsed = engine.parse(utterance)
            assertEquals("Category mismatch for '$utterance'", expected.first, parsed.category)
            if (expected.second.isNotEmpty()) {
                assertEquals(
                    "Target mismatch for '$utterance'",
                    expected.second.lowercase(),
                    parsed.target.lowercase()
                )
            }
        }
    }

    @Test
    fun `empty and unrecognized utterances return UNKNOWN_COMMAND safely`() {
        assertEquals(CommandCategory.UNKNOWN_COMMAND, engine.parse("").category)
        assertEquals(CommandCategory.UNKNOWN_COMMAND, engine.parse("   ").category)
        assertEquals(CommandCategory.UNKNOWN_COMMAND, engine.parse("random gibberish xyz 123").category)
    }

    @Test
    fun `custom user aliases map cleanly to underlying commands`() {
        val aliases = listOf(
            CustomAliasEntity(
                id = 1,
                spokenAlias = "Study mode",
                normalizedAlias = "study mode",
                targetCommand = "Meri PDF files ke naam batao"
            )
        )
        val parsed = engine.parse("Study mode", customAliases = aliases)
        assertEquals(CommandCategory.PDF_LIST, parsed.category)
        assertEquals("Study mode", parsed.matchedAlias)
    }

    @Test
    fun `multi-turn Hindi message composition requires explicit confirmation before sending`() {
        // Turn 1: User says "Message bhejo"
        val parsed = engine.parse("Message bhejo")
        val turn1 = dialog.processTurn(PendingDialogState.Idle, "Message bhejo", parsed)
        assertTrue(turn1.nextState is PendingDialogState.AwaitingMessageRecipient)
        assertNull(turn1.confirmedMessageSend)
        assertTrue(turn1.spokenPrompt.contains("Kisko", ignoreCase = true))

        // Turn 2: User says "Papa ko"
        val turn2 = dialog.processTurn(turn1.nextState, "Papa ko")
        assertTrue(turn2.nextState is PendingDialogState.AwaitingMessageBody)
        assertEquals("Papa", (turn2.nextState as PendingDialogState.AwaitingMessageBody).recipient)
        assertNull(turn2.confirmedMessageSend)

        // Turn 3: User speaks body "Main ghar pahunch gaya hoon"
        val turn3 = dialog.processTurn(turn2.nextState, "Main ghar pahunch gaya hoon")
        assertTrue(turn3.nextState is PendingDialogState.AwaitingMessageConfirmation)
        assertNull(turn3.confirmedMessageSend)

        // Turn 4: User confirms "Haan"
        val turn4 = dialog.processTurn(turn3.nextState, "Haan")
        assertEquals(PendingDialogState.Idle, turn4.nextState)
        assertNotNull(turn4.confirmedMessageSend)
        assertEquals("Papa", turn4.confirmedMessageSend?.first)
        assertEquals("Main ghar pahunch gaya hoon", turn4.confirmedMessageSend?.second)
    }

    @Test
    fun `cancelling message confirmation aborts without sending`() {
        val awaiting = PendingDialogState.AwaitingMessageConfirmation("Papa", "Reached home")
        val result = dialog.processTurn(awaiting, "Nahi")
        assertEquals(PendingDialogState.Idle, result.nextState)
        assertNull(result.confirmedMessageSend)
    }

    @Test
    fun `speech error codes map to clear human-readable diagnostics`() {
        assertTrue(VoiceRecognitionEngine.mapSpeechError(android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT).contains("timeout", ignoreCase = true))
        assertTrue(VoiceRecognitionEngine.mapSpeechError(android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS).contains("permission", ignoreCase = true))
        assertTrue(VoiceRecognitionEngine.mapSpeechError(android.speech.SpeechRecognizer.ERROR_NETWORK).contains("Network", ignoreCase = true))
    }

    @Test
    fun `privacy posture verifies zero Accessibility Root Cloud or Ads`() {
        val posture = PrivacyGuard.securityPosture()
        assertFalse(posture.accessibilityUsed)
        assertFalse(posture.rootRequired)
        assertFalse(posture.cloudUploadUsed)
        assertFalse(posture.adSdkPresent)
        assertEquals("Hidden while Privacy Mode is active", PrivacyGuard.maskIfPrivate("Secret", privacyMode = true))
        assertEquals("Visible", PrivacyGuard.maskIfPrivate("Visible", privacyMode = false))
    }
}
