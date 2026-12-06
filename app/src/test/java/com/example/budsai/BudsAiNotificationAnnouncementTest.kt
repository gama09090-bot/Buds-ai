package com.example.budsai

import com.example.budsai.core.language.LanguageManager
import com.example.budsai.data.preferences.VoiceLanguageMode
import com.example.budsai.services.BudsAiNotificationListenerService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsAiNotificationAnnouncementTest {

    @Test
    fun shouldAnnounceToEarbuds_requiresConnectedEarbudsAndRespectsPrivacy() {
        assertTrue(
            BudsAiNotificationListenerService.shouldAnnounceToEarbuds(
                notificationReaderEnabled = true,
                privacyModeEnabled = false,
                autoReadEnabled = true,
                earbudsConnected = true,
                isOngoingNotification = false,
                isDuplicateBurst = false,
                messageText = "Reach home safely"
            )
        )

        // Phone speaker only (earbuds disconnected) must NOT auto-announce private notifications
        assertFalse(
            BudsAiNotificationListenerService.shouldAnnounceToEarbuds(
                notificationReaderEnabled = true,
                privacyModeEnabled = false,
                autoReadEnabled = true,
                earbudsConnected = false,
                isOngoingNotification = false,
                isDuplicateBurst = false,
                messageText = "OTP is 123456"
            )
        )

        // Privacy mode blocks announcement
        assertFalse(
            BudsAiNotificationListenerService.shouldAnnounceToEarbuds(
                notificationReaderEnabled = true,
                privacyModeEnabled = true,
                autoReadEnabled = true,
                earbudsConnected = true,
                isOngoingNotification = false,
                isDuplicateBurst = false,
                messageText = "Hello"
            )
        )

        // Ongoing and duplicate notifications are skipped
        assertFalse(
            BudsAiNotificationListenerService.shouldAnnounceToEarbuds(
                notificationReaderEnabled = true,
                privacyModeEnabled = false,
                autoReadEnabled = true,
                earbudsConnected = true,
                isOngoingNotification = true,
                isDuplicateBurst = false,
                messageText = "Downloading file..."
            )
        )
        assertFalse(
            BudsAiNotificationListenerService.shouldAnnounceToEarbuds(
                notificationReaderEnabled = true,
                privacyModeEnabled = false,
                autoReadEnabled = true,
                earbudsConnected = true,
                isOngoingNotification = false,
                isDuplicateBurst = true,
                messageText = "Hello"
            )
        )
    }

    @Test
    fun formatAnnouncement_adaptsToEnglishHindiAndHinglishAndCleansUrls() {
        val en = BudsAiNotificationListenerService.formatAnnouncement(
            appName = "WhatsApp",
            sender = "Aarav",
            messageText = "Check https://example.com/map right now",
            languageMode = VoiceLanguageMode.ENGLISH
        )
        assertEquals("WhatsApp message from Aarav: Check a link right now", en)

        val hinglish = BudsAiNotificationListenerService.formatAnnouncement(
            appName = "WhatsApp",
            sender = "Papa",
            messageText = "Ghar jaldi aa jana",
            languageMode = VoiceLanguageMode.HINGLISH
        )
        assertEquals("WhatsApp par Papa ka message hai: Ghar jaldi aa jana", hinglish)

        val hindiBody = "शाम को मिलते हैं"
        val detected = LanguageManager.detectLanguagePattern(hindiBody)
        val resolvedLang = BudsAiNotificationListenerService.resolveAnnouncementLanguage(
            userPreference = VoiceLanguageMode.ENGLISH,
            detectedMessageLanguage = detected
        )
        assertEquals(VoiceLanguageMode.HINDI, resolvedLang)
        val hi = BudsAiNotificationListenerService.formatAnnouncement(
            appName = "Messages",
            sender = "माँ",
            messageText = hindiBody,
            languageMode = resolvedLang
        )
        assertTrue(hi.contains("का मैसेज है"))
        assertTrue(hi.contains(hindiBody))
    }

    @Test
    fun formatAnnouncement_capsVeryLongNotificationBody() {
        val longText = "a".repeat(300)
        val formatted = BudsAiNotificationListenerService.formatAnnouncement(
            appName = "Mail",
            sender = "Team",
            messageText = longText,
            languageMode = VoiceLanguageMode.ENGLISH
        )
        assertTrue(formatted.endsWith("..."))
        assertTrue(formatted.length < 260)
    }
}
