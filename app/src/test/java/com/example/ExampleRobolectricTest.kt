package com.example

import com.example.budsai.data.database.PdfDocumentEntity
import com.example.budsai.features.applications.AppLauncherEngine
import com.example.budsai.features.applications.AppMatchResult
import com.example.budsai.features.applications.InstalledAppInfo
import com.example.budsai.features.notifications.LiveNotificationItem
import com.example.budsai.features.notifications.NotificationBridge
import com.example.budsai.features.pdf.PdfSmartReaderEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic JVM integration tests verifying App Launcher matching,
 * PDF filename indexing/matching, and live NotificationBridge operations
 * without requiring network downloads at test time.
 */
class ExampleRobolectricTest {

    @Test
    fun `app launcher engine handles exact ambiguous and missing apps`() {
        val apps = listOf(
            InstalledAppInfo("WhatsApp", "com.whatsapp", "whatsapp"),
            InstalledAppInfo("YouTube", "com.google.android.youtube", "youtube"),
            InstalledAppInfo("YouTube Music", "com.google.android.apps.youtube.music", "youtube music"),
            InstalledAppInfo("Chrome", "com.android.chrome", "chrome")
        )

        val exact = AppLauncherEngine.matchQuery("WhatsApp", apps)
        assertTrue(exact is AppMatchResult.ExactMatch)
        assertEquals("com.whatsapp", (exact as AppMatchResult.ExactMatch).app.packageName)

        val ambiguous = AppLauncherEngine.matchQuery("you", apps)
        assertTrue(ambiguous is AppMatchResult.Ambiguous)
        assertEquals(2, (ambiguous as AppMatchResult.Ambiguous).candidates.size)

        val missing = AppLauncherEngine.matchQuery("NonExistentAppXYZ", apps)
        assertTrue(missing is AppMatchResult.NotFound)
    }

    @Test
    fun `pdf smart reader matches filenames accurately in Hinglish and English`() {
        val docs = listOf(
            PdfDocumentEntity("content://doc/1", "Constitution_of_India.pdf", "constitution_of_india", "Docs", 51200, 1000L),
            PdfDocumentEntity("content://doc/2", "Physics Notes Chapter 1.pdf", "physics notes chapter 1", "Study", 20480, 2000L)
        )

        val match1 = PdfSmartReaderEngine.matchPdf("Constitution", docs)
        assertNotNull(match1)
        assertEquals("Constitution_of_India.pdf", match1?.fileName)

        val match2 = PdfSmartReaderEngine.matchPdf("physics", docs)
        assertEquals("Physics Notes Chapter 1.pdf", match2?.fileName)

        assertNull(PdfSmartReaderEngine.matchPdf("chemistry", docs))
    }

    @Test
    fun `notification bridge indexes searches and removes live notifications cleanly`() {
        NotificationBridge.clearLiveCache()
        val item = LiveNotificationItem(
            key = "0|com.whatsapp|101|papa",
            packageName = "com.whatsapp",
            appName = "WhatsApp",
            sender = "Papa",
            messageText = "Ghar kab aa rahe ho?",
            timestamp = 123456L,
            isGroup = false,
            replyAction = null,
            remoteInput = null
        )
        NotificationBridge.upsert(item)
        assertEquals(1, NotificationBridge.liveNotifications.value.size)
        assertEquals("Papa", NotificationBridge.findBySenderOrKey("papa")?.sender)

        NotificationBridge.remove(item.key)
        assertTrue(NotificationBridge.liveNotifications.value.isEmpty())
    }
}
