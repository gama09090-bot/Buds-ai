package com.example.budsai.services

import com.example.budsai.core.command.CommandCategory
import com.example.budsai.core.command.ParsedCommand

/**
 * Security classification for commands invoked through Android's system [VoiceInteractionSession].
 */
enum class LockScreenSafetyTier {
    /** Safe to execute immediately over a locked screen without exposing private user data. */
    SAFE_ON_LOCK_SCREEN,

    /** Touches personal apps, messages, calls, documents, or browser — requires unlocking first. */
    REQUIRES_DEVICE_UNLOCK
}

/**
 * Execution route chosen by [LockScreenCommandPolicy] for a command spoken into the System Assistant overlay.
 */
enum class AssistantSessionRoute {
    /** Execute immediately inside [BudsAiVoiceInteractionSession] and speak confirmation aloud. */
    EXECUTE_IN_SESSION,

    /** Device is locked and command is sensitive — prompt user to unlock and hand off once unlocked. */
    REQUIRE_UNLOCK_AND_HANDOFF,

    /** Device is unlocked, but command uses multi-turn / PDF / notification UI in [com.example.MainActivity]. */
    HANDOFF_TO_FULL_APP
}

data class LockScreenExecutionDecision(
    val safetyTier: LockScreenSafetyTier,
    val route: AssistantSessionRoute,
    val reason: String
)

data class AssistantIntegrationState(
    val isServiceBound: Boolean = false,
    val isSessionShowing: Boolean = false,
    val supportsKeyguardAssist: Boolean = true,
    val lastInvocationSource: String = "Not invoked yet",
    val wasKeyguardLocked: Boolean = false,
    val activeAssistAppLabel: String? = null,
    val lastTranscript: String = "",
    val lastReply: String = "",
    val invocationCount: Int = 0
)

/**
 * Pure, deterministic policy governing how BUDS AI handles voice commands inside Android's
 * system [android.service.voice.VoiceInteractionSession] on both locked and unlocked screens.
 */
object LockScreenCommandPolicy {

    private val lockScreenSafeCategories: Set<CommandCategory> = setOf(
        CommandCategory.TELL_TIME,
        CommandCategory.TELL_DATE,
        CommandCategory.BATTERY_STATUS,
        CommandCategory.MEDIA_PLAY,
        CommandCategory.MEDIA_PAUSE,
        CommandCategory.MEDIA_NEXT,
        CommandCategory.MEDIA_PREVIOUS,
        CommandCategory.MEDIA_INFO,
        CommandCategory.VOLUME_UP,
        CommandCategory.VOLUME_DOWN,
        CommandCategory.BLUETOOTH_STATUS,
        CommandCategory.STOP_LISTENING,
        CommandCategory.WAKE_ASSISTANT,
        CommandCategory.HELP
    )

    private val unlockedInSessionCategories: Set<CommandCategory> = lockScreenSafeCategories + setOf(
        CommandCategory.APP_OPEN,
        CommandCategory.APP_CLOSE,
        CommandCategory.YOUTUBE_SEARCH,
        CommandCategory.GOOGLE_SEARCH,
        CommandCategory.DIAL_CALL
    )

    fun safetyTierOf(category: CommandCategory): LockScreenSafetyTier =
        if (category in lockScreenSafeCategories) {
            LockScreenSafetyTier.SAFE_ON_LOCK_SCREEN
        } else {
            LockScreenSafetyTier.REQUIRES_DEVICE_UNLOCK
        }

    fun evaluate(
        command: ParsedCommand,
        isDeviceLocked: Boolean
    ): LockScreenExecutionDecision {
        val tier = safetyTierOf(command.category)
        if (isDeviceLocked) {
            return if (tier == LockScreenSafetyTier.SAFE_ON_LOCK_SCREEN) {
                LockScreenExecutionDecision(
                    safetyTier = tier,
                    route = AssistantSessionRoute.EXECUTE_IN_SESSION,
                    reason = "Safe to execute directly on the lock screen."
                )
            } else {
                LockScreenExecutionDecision(
                    safetyTier = tier,
                    route = AssistantSessionRoute.REQUIRE_UNLOCK_AND_HANDOFF,
                    reason = "Unlock your device to protect personal apps, calls, messages, and files."
                )
            }
        }

        return if (command.category in unlockedInSessionCategories) {
            LockScreenExecutionDecision(
                safetyTier = tier,
                route = AssistantSessionRoute.EXECUTE_IN_SESSION,
                reason = "Executed directly through the BUDS AI System Assistant overlay."
            )
        } else {
            LockScreenExecutionDecision(
                safetyTier = tier,
                route = AssistantSessionRoute.HANDOFF_TO_FULL_APP,
                reason = "Opening BUDS AI for interactive PDF, notification, or custom assistant handling."
            )
        }
    }

    /**
     * Maps Android [android.service.voice.VoiceInteractionSession] `showFlags` to a readable label.
     */
    fun describeShowFlags(showFlags: Int, isKeyguardLocked: Boolean): String {
        val lockSuffix = if (isKeyguardLocked) " (Lock Screen)" else ""
        return when {
            (showFlags and 1) != 0 -> "Assist Gesture / Power Key$lockSuffix"
            (showFlags and 2) != 0 -> "Voice Assist Trigger$lockSuffix"
            (showFlags and 4) != 0 -> "Screen Context Assist$lockSuffix"
            else -> "System Assistant$lockSuffix"
        }
    }
}
