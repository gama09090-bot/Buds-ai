package com.example.budsai.features.media

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.view.KeyEvent
import com.example.budsai.services.BudsAiNotificationListenerService
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class ActiveMediaInfo(
    val hasActiveSession: Boolean,
    val appPackage: String = "",
    val title: String = "",
    val artist: String = "",
    val isPlaying: Boolean = false
)

data class ActionOutcome(
    val success: Boolean,
    val message: String,
    val limitationNote: String? = null
)

class MediaAndSearchEngine(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mediaSessionManager =
        appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager

    fun inspectActiveMedia(notificationAccessGranted: Boolean): ActiveMediaInfo {
        if (!notificationAccessGranted || mediaSessionManager == null) {
            return ActiveMediaInfo(hasActiveSession = false)
        }
        val controller = findPrimaryController() ?: return ActiveMediaInfo(hasActiveSession = false)
        val meta = controller.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        val isPlaying = controller.playbackState?.state == PlaybackState.STATE_PLAYING
        return ActiveMediaInfo(
            hasActiveSession = true,
            appPackage = controller.packageName,
            title = title,
            artist = artist,
            isPlaying = isPlaying
        )
    }

    fun play(notificationAccessGranted: Boolean): ActionOutcome {
        val controller = if (notificationAccessGranted) findPrimaryController() else null
        return if (controller != null) {
            controller.transportControls.play()
            val label = controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ActionOutcome(true, if (!label.isNullOrBlank()) "Playing $label." else "Resuming active media playback.")
        } else {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            ActionOutcome(
                success = true,
                message = "Sent media play command to active audio player.",
                limitationNote = if (!notificationAccessGranted) "Enable Notification Access for richer media session detection." else null
            )
        }
    }

    fun pause(notificationAccessGranted: Boolean): ActionOutcome {
        val controller = if (notificationAccessGranted) findPrimaryController() else null
        return if (controller != null) {
            controller.transportControls.pause()
            ActionOutcome(true, "Media paused.")
        } else {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
            ActionOutcome(true, "Sent media pause command.")
        }
    }

    fun next(notificationAccessGranted: Boolean): ActionOutcome {
        val controller = if (notificationAccessGranted) findPrimaryController() else null
        return if (controller != null) {
            controller.transportControls.skipToNext()
            ActionOutcome(true, "Skipping to next track.")
        } else {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            ActionOutcome(true, "Sent next track command.")
        }
    }

    fun previous(notificationAccessGranted: Boolean): ActionOutcome {
        val controller = if (notificationAccessGranted) findPrimaryController() else null
        return if (controller != null) {
            controller.transportControls.skipToPrevious()
            ActionOutcome(true, "Returning to previous track.")
        } else {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            ActionOutcome(true, "Sent previous track command.")
        }
    }

    fun volumeUp(): ActionOutcome {
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            AudioManager.ADJUST_RAISE,
            AudioManager.FLAG_SHOW_UI
        )
        val pct = currentVolumePercent()
        return ActionOutcome(true, "Media volume increased to $pct percent.")
    }

    fun volumeDown(): ActionOutcome {
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI
        )
        val pct = currentVolumePercent()
        return ActionOutcome(true, "Media volume lowered to $pct percent.")
    }

    fun currentVolumePercent(): Int {
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return ((current.toFloat() / max.toFloat()) * 100f).toInt().coerceIn(0, 100)
    }

    fun searchYouTube(query: String): ActionOutcome {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return openUrl("https://www.youtube.com", "Opening YouTube.")
        }
        val encoded = URLEncoder.encode(clean, StandardCharsets.UTF_8.name())
        val ytAppIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra("query", clean)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (ytAppIntent.resolveActivity(appContext.packageManager) != null) {
            return runCatching {
                appContext.startActivity(ytAppIntent)
                ActionOutcome(true, "Searching YouTube for \"$clean\".")
            }.getOrElse {
                openUrl("https://www.youtube.com/results?search_query=$encoded", "Searching YouTube in browser for \"$clean\".")
            }
        }
        return openUrl("https://www.youtube.com/results?search_query=$encoded", "Searching YouTube in browser for \"$clean\".")
    }

    fun searchGoogle(query: String): ActionOutcome {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return ActionOutcome(false, "Please specify what you want to search on Google.")
        }
        val encoded = URLEncoder.encode(clean, StandardCharsets.UTF_8.name())
        val webSearchIntent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(SearchManager.QUERY, clean)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (webSearchIntent.resolveActivity(appContext.packageManager) != null) {
            val launched = runCatching { appContext.startActivity(webSearchIntent) }.isSuccess
            if (launched) {
                return ActionOutcome(
                    success = true,
                    message = "Opening Google search results for \"$clean\".",
                    limitationNote = "Web results open in your browser; BUDS AI does not scrape third-party web pages."
                )
            }
        }
        return openUrl(
            url = "https://www.google.com/search?q=$encoded",
            successMsg = "Opening browser search for \"$clean\"."
        )
    }

    fun openUrl(url: String, successMsg: String): ActionOutcome {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(intent)
            ActionOutcome(true, successMsg)
        }.getOrElse {
            ActionOutcome(false, "No browser app found to open the link.")
        }
    }

    private fun findPrimaryController(): MediaController? {
        return runCatching {
            val component = ComponentName(appContext, BudsAiNotificationListenerService::class.java)
            val sessions = mediaSessionManager?.getActiveSessions(component).orEmpty()
            sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: sessions.firstOrNull()
        }.getOrNull()
    }

    private fun dispatchMediaKey(keyCode: Int) {
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }
}
