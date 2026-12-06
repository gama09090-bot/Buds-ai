package com.example.budsai.services

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import com.example.budsai.features.automation.UiActionExecutor
import com.example.budsai.features.media.ActionOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AccessibilityAgentState(
    val isConnected: Boolean = false,
    val activePackageName: String = "",
    val lastActionSummary: String = "Opt-in OFF — enable in Android Accessibility Settings to control inside apps."
)

/**
 * 100% opt-in In-App UI Automation Agent (`AccessibilityService`).
 * Stays inactive until explicitly enabled by the user in Android Accessibility Settings.
 * Cleans up its static instance reference cleanly on unbind/destroy to prevent memory leaks.
 */
class BudsAccessibilityAgentService : AccessibilityService() {

    private var actionExecutor: UiActionExecutor? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        actionExecutor = UiActionExecutor(this)
        activeService = this
        _agentState.value = _agentState.value.copy(
            isConnected = true,
            lastActionSummary = "In-App Accessibility Agent active — tap, type, scroll & read screen ready."
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        if (pkg != _agentState.value.activePackageName) {
            _agentState.value = _agentState.value.copy(activePackageName = pkg)
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        clearInstance()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clearInstance()
        super.onDestroy()
    }

    private fun clearInstance() {
        if (activeService === this) {
            activeService = null
        }
        actionExecutor = null
        _agentState.value = _agentState.value.copy(
            isConnected = false,
            lastActionSummary = "In-App Accessibility Agent disabled."
        )
    }

    companion object {
        @Volatile
        private var activeService: BudsAccessibilityAgentService? = null

        private val _agentState = MutableStateFlow(AccessibilityAgentState())
        val agentState: StateFlow<AccessibilityAgentState> = _agentState.asStateFlow()

        fun isConnected(): Boolean = activeService != null

        fun executeAction(block: (UiActionExecutor) -> ActionOutcome): ActionOutcome {
            val svc = activeService
            val exec = svc?.actionExecutor
            if (svc == null || exec == null) {
                return ActionOutcome(
                    success = false,
                    message = "In-App Accessibility Agent is OFF. Enable 'BUDS AI In-App Voice Agent' in Control Center to click, type, or scroll inside apps."
                )
            }
            val outcome = runCatching { block(exec) }.getOrElse {
                ActionOutcome(false, "In-app action interrupted: ${it.localizedMessage ?: "Window unavailable"}")
            }
            _agentState.value = _agentState.value.copy(lastActionSummary = outcome.message)
            return outcome
        }

        fun openAccessibilitySettings(context: Context): Boolean = runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
