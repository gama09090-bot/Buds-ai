package com.example.budsai

import com.example.budsai.core.command.CommandCategory
import com.example.budsai.data.database.CustomAliasEntity
import com.example.budsai.data.preferences.VoiceLanguageMode
import com.example.budsai.features.applications.InstalledAppInfo
import com.example.budsai.services.AppLaunchResolution
import com.example.budsai.services.CommandProcessingService
import com.example.budsai.services.SystemShortcutTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsAiCommandProcessingServiceTest {

    private val sampleInstalledApps = listOf(
        InstalledAppInfo("WhatsApp", "com.whatsapp", "whatsapp"),
        InstalledAppInfo("WhatsApp Business", "com.whatsapp.w4b", "whatsapp business"),
        InstalledAppInfo("YouTube", "com.google.android.youtube", "youtube"),
        InstalledAppInfo("YouTube Music", "com.google.android.apps.youtube.music", "youtube music"),
        InstalledAppInfo("Spotify", "com.spotify.music", "spotify"),
        InstalledAppInfo("Google Chrome", "com.android.chrome", "google chrome"),
        InstalledAppInfo("Google Maps", "com.google.android.apps.maps", "google maps"),
        InstalledAppInfo("Telegram", "org.telegram.messenger", "telegram")
    )

    @Test
    fun mapsEnglishOpenWhatsAppToWhatsAppPackage() {
        val resolution = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "Open WhatsApp",
            installedApps = sampleInstalledApps
        )
        assertTrue(resolution is AppLaunchResolution.LaunchApp)
        val launch = resolution as AppLaunchResolution.LaunchApp
        assertEquals("com.whatsapp", launch.app.packageName)
        assertEquals("WhatsApp", launch.app.label)
        assertEquals(CommandCategory.APP_OPEN, launch.parsedCommand.category)
    }

    @Test
    fun mapsWakeWordPrefixedAndSpacedWhatsAppCommand() {
        val resolution = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "Hey Gamma, open Whats App",
            installedApps = sampleInstalledApps
        )
        assertTrue(resolution is AppLaunchResolution.LaunchApp)
        assertEquals("com.whatsapp", (resolution as AppLaunchResolution.LaunchApp).app.packageName)
    }

    @Test
    fun mapsHinglishAndHindiWhatsAppCommands() {
        val hinglish = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "WhatsApp kholo",
            installedApps = sampleInstalledApps
        )
        assertTrue(hinglish is AppLaunchResolution.LaunchApp)
        assertEquals("com.whatsapp", (hinglish as AppLaunchResolution.LaunchApp).app.packageName)

        val hindi = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "व्हाट्सएप खोलो",
            installedApps = sampleInstalledApps
        )
        assertTrue(hindi is AppLaunchResolution.LaunchApp)
        assertEquals("com.whatsapp", (hindi as AppLaunchResolution.LaunchApp).app.packageName)
    }

    @Test
    fun distinguishesMultiWordAppsLikeWhatsAppBusinessAndYouTubeMusic() {
        val waBusiness = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "Open WhatsApp Business",
            installedApps = sampleInstalledApps
        )
        assertTrue(waBusiness is AppLaunchResolution.LaunchApp)
        assertEquals("com.whatsapp.w4b", (waBusiness as AppLaunchResolution.LaunchApp).app.packageName)

        val ytMusic = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "Open YouTube Music",
            installedApps = sampleInstalledApps
        )
        assertTrue(ytMusic is AppLaunchResolution.LaunchApp)
        assertEquals("com.google.android.apps.youtube.music", (ytMusic as AppLaunchResolution.LaunchApp).app.packageName)
    }

    @Test
    fun resolvesKnownPackageHintWhenOnlyWhatsAppBusinessIsInstalled() {
        val onlyBusiness = sampleInstalledApps.filterNot { it.packageName == "com.whatsapp" }
        val resolution = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "Open WhatsApp",
            installedApps = onlyBusiness
        )
        assertTrue(resolution is AppLaunchResolution.LaunchApp)
        assertEquals("com.whatsapp.w4b", (resolution as AppLaunchResolution.LaunchApp).app.packageName)
    }

    @Test
    fun mapsCustomAliasToInstalledAppLaunch() {
        val aliases = listOf(
            CustomAliasEntity(
                id = 1L,
                spokenAlias = "family chat",
                normalizedAlias = "family chat",
                targetCommand = "Open WhatsApp"
            )
        )
        val resolution = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "Hey Gamma, family chat",
            installedApps = sampleInstalledApps,
            customAliases = aliases
        )
        assertTrue(resolution is AppLaunchResolution.LaunchApp)
        assertEquals("com.whatsapp", (resolution as AppLaunchResolution.LaunchApp).app.packageName)
    }

    @Test
    fun mapsSystemShortcutsForSettingsAndCamera() {
        val settings = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "Open Settings",
            installedApps = sampleInstalledApps
        )
        assertTrue(settings is AppLaunchResolution.LaunchSystemShortcut)
        assertEquals(
            SystemShortcutTarget.SETTINGS,
            (settings as AppLaunchResolution.LaunchSystemShortcut).shortcut
        )

        val camera = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "Camera kholo",
            installedApps = sampleInstalledApps
        )
        assertTrue(camera is AppLaunchResolution.LaunchSystemShortcut)
        assertEquals(
            SystemShortcutTarget.CAMERA,
            (camera as AppLaunchResolution.LaunchSystemShortcut).shortcut
        )
    }

    @Test
    fun detectsAmbiguousAndMissingAppsCleanly() {
        val ambiguous = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "Open Google",
            installedApps = sampleInstalledApps
        )
        assertTrue(ambiguous is AppLaunchResolution.AmbiguousApps)
        assertEquals(2, (ambiguous as AppLaunchResolution.AmbiguousApps).candidates.size)

        val missing = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "Open Notion",
            installedApps = sampleInstalledApps
        )
        assertTrue(missing is AppLaunchResolution.AppNotInstalled)
        assertEquals("notion", (missing as AppLaunchResolution.AppNotInstalled).query)
    }

    @Test
    fun identifiesNonAppLaunchCommandsWithoutFalseLaunching() {
        val timeQuery = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "What time is it?",
            installedApps = sampleInstalledApps
        )
        assertTrue(timeQuery is AppLaunchResolution.NotAnAppLaunchIntent)
        assertEquals(
            CommandCategory.TELL_TIME,
            (timeQuery as AppLaunchResolution.NotAnAppLaunchIntent).parsedCommand.category
        )
    }

    @Test
    fun formatsMultilingualEarbudsFeedbackForAppLaunch() {
        val resolution = CommandProcessingService.resolveSpokenAppLaunchIntent(
            spokenText = "Open WhatsApp",
            installedApps = sampleInstalledApps
        )
        assertEquals(
            "Opening WhatsApp.",
            CommandProcessingService.formatSpokenResponse(resolution, VoiceLanguageMode.ENGLISH)
        )
        assertEquals(
            "WhatsApp khol raha hoon.",
            CommandProcessingService.formatSpokenResponse(resolution, VoiceLanguageMode.HINGLISH)
        )
        assertEquals(
            "WhatsApp खोल रहा हूँ।",
            CommandProcessingService.formatSpokenResponse(resolution, VoiceLanguageMode.HINDI)
        )
    }
}
