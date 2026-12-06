package com.example.budsai.features.media

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.PowerManager
import com.example.budsai.core.bluetooth.BluetoothAudioManager
import com.example.budsai.core.system.ShizukuCommandRunner
import com.example.budsai.data.preferences.PreferredVideoPlayer
import com.example.budsai.features.applications.AppLauncherEngine
import com.example.budsai.features.applications.InstalledAppInfo
import com.example.budsai.features.files.IndexedLocalFile

data class VideoPlayerRouteDecision(
    val targetPackage: String?,
    val playerLabel: String,
    val useSystemChooser: Boolean,
    val shouldWakeScreenIfLocked: Boolean
)

/**
 * Post-confirmation playback & universal app-launch executor.
 *
 * Enforces the critical Bluetooth SCO -> A2DP 350ms stereo handoff BEFORE launching media,
 * supports Background Activity Launch (BAL) bypass via Shizuku `am start --user 0` for
 * NewPipe / YouTube / any installed device app, and falls back gracefully when Shizuku is offline.
 */
class SmartPlaybackExecutor(
    context: Context,
    private val bluetoothAudioManager: BluetoothAudioManager,
    private val shizukuCommandRunner: ShizukuCommandRunner,
    private val appLauncherEngine: AppLauncherEngine
) {
    private val appContext = context.applicationContext
    private var localMediaPlayer: MediaPlayer? = null

    fun stopLocalSongPlayback() {
        runCatching {
            localMediaPlayer?.stop()
            localMediaPlayer?.release()
        }
        localMediaPlayer = null
    }

    fun findInstalledNewPipePackage(): String? {
        return NEWPIPE_PACKAGES.firstOrNull { isPackageInstalled(it) }
    }

    fun isYouTubeInstalled(): Boolean = isPackageInstalled(YOUTUBE_PACKAGE)

    fun isScreenInteractive(): Boolean {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return runCatching { pm.isInteractive }.getOrDefault(true)
    }

    suspend fun executeConfirmedVideoPlayback(
        video: YouTubeVideoCandidate,
        preferredPlayer: PreferredVideoPlayer,
        keepNewPipeAlive: Boolean,
        wakeScreenForOfficialYouTube: Boolean,
        onStopMicAndVad: () -> Unit
    ): ActionOutcome {
        // Step 1: Stop SpeechRecognizer + pause PCM VAD, then cleanly switch Bluetooth SCO -> A2DP (350ms)
        val screenOff = !isScreenInteractive()
        val decision = resolveVideoPlayerRoute(
            preferredPlayer = preferredPlayer,
            installedNewPipePackage = findInstalledNewPipePackage(),
            isYouTubeInstalled = isYouTubeInstalled(),
            wakeScreenForOfficialYouTube = wakeScreenForOfficialYouTube,
            isScreenOff = screenOff
        )

        return executeOrderedPlaybackPipeline(
            stopMicAndVad = onStopMicAndVad,
            handoffScoToA2dp = { bluetoothAudioManager.prepareCleanA2dpPlaybackHandoff(A2DP_SETTLE_DELAY_MS) },
            launchAction = {
                val shizukuConnected = shizukuCommandRunner.state.value.isConnected
                if (shizukuConnected && !decision.useSystemChooser) {
                    if (keepNewPipeAlive && decision.targetPackage in NEWPIPE_PACKAGES) {
                        shizukuCommandRunner.whitelistNewPipeFromDoze(decision.targetPackage!!)
                    }
                    val shizukuRes = shizukuCommandRunner.launchVideoUrlViaShizuku(
                        videoUrl = video.watchUrl,
                        targetPackage = decision.targetPackage,
                        wakeScreenFirst = decision.shouldWakeScreenIfLocked
                    )
                    if (shizukuRes.success) {
                        val tip = if (decision.targetPackage == YOUTUBE_PACKAGE && screenOff && !wakeScreenForOfficialYouTube) {
                            "Note: Official free YouTube pauses audio when locked; NewPipe supports pure screen-off playback."
                        } else null
                        return@executeOrderedPlaybackPipeline ActionOutcome(
                            success = true,
                            message = "Playing \"${video.title}\" in ${decision.playerLabel}.",
                            limitationNote = tip
                        )
                    }
                }

                // Graceful standard Android fallback (works with Shizuku uninstalled/offline)
                launchVideoViaStandardIntent(video, decision, screenOff)
            }
        )
    }

    suspend fun executeConfirmedAppLaunch(
        app: InstalledAppInfo,
        onStopMicAndVad: () -> Unit
    ): ActionOutcome {
        onStopMicAndVad()
        bluetoothAudioManager.releaseBluetoothMicRouting()

        val screenOff = !isScreenInteractive()
        if (shizukuCommandRunner.state.value.isConnected && screenOff) {
            val launchIntent = appContext.packageManager.getLaunchIntentForPackage(app.packageName)
            val component = launchIntent?.component?.flattenToShortString()
            val shizukuRes = shizukuCommandRunner.launchAppViaShizuku(app.packageName, component)
            if (shizukuRes.success) {
                return ActionOutcome(true, "Opening ${app.label} via Shizuku.")
            }
        }
        return appLauncherEngine.launchPackage(app)
    }

    suspend fun executeConfirmedLocalSongPlayback(
        song: IndexedLocalFile,
        onStopMicAndVad: () -> Unit
    ): ActionOutcome {
        return executeOrderedPlaybackPipeline(
            stopMicAndVad = onStopMicAndVad,
            handoffScoToA2dp = { bluetoothAudioManager.prepareCleanA2dpPlaybackHandoff(A2DP_SETTLE_DELAY_MS) },
            launchAction = {
                // 1. Try default system music player via ACTION_VIEW audio/*
                val audioIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(song.uriString), "audio/*")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val externalOk = runCatching {
                    appContext.startActivity(audioIntent)
                    true
                }.getOrDefault(false)
                if (externalOk) {
                    return@executeOrderedPlaybackPipeline ActionOutcome(
                        success = true,
                        message = "Playing local song \"${song.displayName}\" (${song.parentFolder})."
                    )
                }

                // 2. Built-in lightweight MediaPlayer fallback (zero extra RAM libraries)
                stopLocalSongPlayback()
                val internalOk = runCatching {
                    val mp = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        setDataSource(appContext, Uri.parse(song.uriString))
                        setOnCompletionListener { stopLocalSongPlayback() }
                        prepare()
                        start()
                    }
                    localMediaPlayer = mp
                    true
                }.getOrDefault(false)

                if (internalOk) {
                    ActionOutcome(true, "Playing \"${song.displayName}\" in BUDS AI local player.")
                } else {
                    ActionOutcome(false, "Could not play local audio file \"${song.displayName}\".")
                }
            }
        )
    }

    private fun launchVideoViaStandardIntent(
        video: YouTubeVideoCandidate,
        decision: VideoPlayerRouteDecision,
        screenOff: Boolean
    ): ActionOutcome {
        val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(video.watchUrl)).apply {
            if (!decision.useSystemChooser && !decision.targetPackage.isNullOrBlank()) {
                setPackage(decision.targetPackage)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val finalIntent = if (decision.useSystemChooser) {
            Intent.createChooser(viewIntent, "Play with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            viewIntent
        }

        val launched = runCatching {
            appContext.startActivity(finalIntent)
            true
        }.getOrElse {
            runCatching {
                appContext.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(video.watchUrl))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }.getOrDefault(false)
        }

        val note = if (screenOff) {
            "Android 12–16 may restrict background launches while the screen is off. Connect Shizuku + NewPipe for screen-off playback."
        } else {
            null
        }

        return if (launched) {
            ActionOutcome(
                success = true,
                message = "Playing \"${video.title}\" in ${decision.playerLabel}.",
                limitationNote = note
            )
        } else {
            ActionOutcome(
                success = false,
                message = "Could not open a video player for \"${video.title}\".",
                limitationNote = note
            )
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean = runCatching {
        appContext.packageManager.getPackageInfo(pkg, 0)
        true
    }.getOrDefault(false)

    companion object {
        const val A2DP_SETTLE_DELAY_MS = 250L
        const val YOUTUBE_PACKAGE = "com.google.android.youtube"
        val NEWPIPE_PACKAGES = listOf("org.schabi.newpipe", "org.schabi.newpipe.debug")

        /**
         * Pure, testable ordering pipeline guaranteeing mic/VAD stop -> Bluetooth SCO-to-A2DP
         * release & settle -> media player launch, in that strict sequence.
         */
        suspend fun <T> executeOrderedPlaybackPipeline(
            stopMicAndVad: () -> Unit,
            handoffScoToA2dp: suspend () -> Unit,
            launchAction: suspend () -> T
        ): T {
            stopMicAndVad()
            handoffScoToA2dp()
            return launchAction()
        }

        /**
         * Pure player routing resolver supporting NewPipe priority, Official YouTube, and System Chooser.
         */
        fun resolveVideoPlayerRoute(
            preferredPlayer: PreferredVideoPlayer,
            installedNewPipePackage: String?,
            isYouTubeInstalled: Boolean,
            wakeScreenForOfficialYouTube: Boolean,
            isScreenOff: Boolean
        ): VideoPlayerRouteDecision {
            return when (preferredPlayer) {
                PreferredVideoPlayer.AUTO_NEWPIPE_FIRST -> {
                    when {
                        !installedNewPipePackage.isNullOrBlank() -> VideoPlayerRouteDecision(
                            targetPackage = installedNewPipePackage,
                            playerLabel = "NewPipe",
                            useSystemChooser = false,
                            shouldWakeScreenIfLocked = false
                        )
                        isYouTubeInstalled -> VideoPlayerRouteDecision(
                            targetPackage = YOUTUBE_PACKAGE,
                            playerLabel = "YouTube",
                            useSystemChooser = false,
                            shouldWakeScreenIfLocked = wakeScreenForOfficialYouTube && isScreenOff
                        )
                        else -> VideoPlayerRouteDecision(
                            targetPackage = null,
                            playerLabel = "Video Player",
                            useSystemChooser = false,
                            shouldWakeScreenIfLocked = false
                        )
                    }
                }

                PreferredVideoPlayer.NEWPIPE -> {
                    if (!installedNewPipePackage.isNullOrBlank()) {
                        VideoPlayerRouteDecision(
                            targetPackage = installedNewPipePackage,
                            playerLabel = "NewPipe",
                            useSystemChooser = false,
                            shouldWakeScreenIfLocked = false
                        )
                    } else if (isYouTubeInstalled) {
                        VideoPlayerRouteDecision(
                            targetPackage = YOUTUBE_PACKAGE,
                            playerLabel = "YouTube (NewPipe not installed)",
                            useSystemChooser = false,
                            shouldWakeScreenIfLocked = wakeScreenForOfficialYouTube && isScreenOff
                        )
                    } else {
                        VideoPlayerRouteDecision(
                            targetPackage = null,
                            playerLabel = "Browser",
                            useSystemChooser = false,
                            shouldWakeScreenIfLocked = false
                        )
                    }
                }

                PreferredVideoPlayer.YOUTUBE -> {
                    if (isYouTubeInstalled) {
                        VideoPlayerRouteDecision(
                            targetPackage = YOUTUBE_PACKAGE,
                            playerLabel = "YouTube",
                            useSystemChooser = false,
                            shouldWakeScreenIfLocked = wakeScreenForOfficialYouTube && isScreenOff
                        )
                    } else {
                        VideoPlayerRouteDecision(
                            targetPackage = null,
                            playerLabel = "Browser",
                            useSystemChooser = false,
                            shouldWakeScreenIfLocked = false
                        )
                    }
                }

                PreferredVideoPlayer.SYSTEM_CHOOSER -> VideoPlayerRouteDecision(
                    targetPackage = null,
                    playerLabel = "System Chooser",
                    useSystemChooser = true,
                    shouldWakeScreenIfLocked = false
                )
            }
        }
    }
}
