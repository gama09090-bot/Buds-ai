package com.example.budsai.services

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import com.example.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Official Android System Default Digital Assistant service (`VoiceInteractionService`).
 *
 * When the user selects BUDS AI as the system Default Digital Assistant:
 * 1. Android binds this service cleanly across lock-screen and system assistant gestures.
 * 2. BUDS AI gains stronger assistant invocation eligibility and can launch active voice
 *    listening directly when invoked via power-button / corner-swipe / headset assist key.
 */
class BudsAiVoiceInteractionService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        _isAssistantServiceReady.value = true
    }

    override fun onShutdown() {
        _isAssistantServiceReady.value = false
        super.onShutdown()
    }

    companion object {
        private val _isAssistantServiceReady = MutableStateFlow(false)
        val isAssistantServiceReady: StateFlow<Boolean> = _isAssistantServiceReady.asStateFlow()
    }
}

class BudsAiVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        return BudsAiVoiceInteractionSession(this)
    }
}

class BudsAiVoiceInteractionSession(context: Context) : VoiceInteractionSession(context) {

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        // Launch BUDS AI into active command listening and close the thin overlay session cleanly.
        val assistIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_ASSIST
            putExtra(BudsAiWidgetProvider.EXTRA_AUTO_LISTEN, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { context.startActivity(assistIntent) }
        hide()
    }
}
