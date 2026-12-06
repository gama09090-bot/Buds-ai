package com.example.budsai.features.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.example.budsai.features.media.ActionOutcome

/**
 * Strict, safe in-app UI automation executor operating only when the user has explicitly
 * enabled [com.example.budsai.services.BudsAccessibilityAgentService] in Android Accessibility Settings.
 *
 * Supports:
 * 1. Smart Click by Text/Label (fuzzy match -> nearest clickable parent -> ACTION_CLICK + tap fallback)
 * 2. Smart Type & Search (editable node -> ACTION_SET_TEXT -> optional Search/IME action)
 * 3. Smart Scrolling & Global Navigation (scroll down/up, back, home, recents, notifications, screenshot)
 * 4. Screen Context Reader (deduplicated visible text summary for TTS)
 * 5. Post-confirmation Send button tap (NEVER auto-clicks Send without explicit confirmation)
 */
class UiActionExecutor(
    private val service: AccessibilityService
) {
    private data class IndexedTreeNode(
        val snapshot: UiNodeSnapshot,
        val node: AccessibilityNodeInfo
    )

    fun clickByText(targetLabel: String): ActionOutcome {
        val root = service.rootInActiveWindow
            ?: return ActionOutcome(false, "No active app window available to tap \"$targetLabel\".")

        val indexed = collectTreeSnapshots(root)
        val match = UiNodeMatcher.findBestClickableMatch(targetLabel, indexed.map { it.snapshot })
            ?: return ActionOutcome(false, "Could not find \"$targetLabel\" on the current screen.")

        val targetInfo = indexed.firstOrNull { it.snapshot.id == match.node.id }?.node
            ?: return ActionOutcome(false, "Screen changed before tapping \"${match.matchedText}\".")

        val clickableTarget = findNearestClickableAncestor(targetInfo)
        val clicked = clickableTarget?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        if (clicked) {
            return ActionOutcome(true, "Tapped \"${match.matchedText}\".")
        }

        // Coordinate gesture tap fallback for custom Canvas / Compose / WebView elements
        val x = match.node.centerX
        val y = match.node.centerY
        if (x > 0f && y > 0f && dispatchTapGesture(x, y)) {
            return ActionOutcome(true, "Tapped \"${match.matchedText}\".")
        }

        return ActionOutcome(false, "Found \"${match.matchedText}\" but Android blocked clicking it.")
    }

    fun typeText(textToType: String, submitSearch: Boolean = false): ActionOutcome {
        val clean = textToType.trim()
        if (clean.isEmpty()) return ActionOutcome(false, "Nothing to type.")

        val root = service.rootInActiveWindow
            ?: return ActionOutcome(false, "No active app window available for typing.")

        val indexed = collectTreeSnapshots(root)
        val editableSnap = UiNodeMatcher.findBestEditableNode(
            nodes = indexed.map { it.snapshot },
            preferSearchField = submitSearch
        ) ?: return ActionOutcome(false, "No editable text or search box found on this screen.")

        val editableNode = indexed.firstOrNull { it.snapshot.id == editableSnap.id }?.node
            ?: return ActionOutcome(false, "Text field is no longer available.")

        editableNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        editableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, clean)
        }
        val setOk = editableNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!setOk) {
            return ActionOutcome(false, "Could not enter text into the active input box.")
        }

        if (submitSearch) {
            var submitted = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                submitted = editableNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }
            if (!submitted) {
                val searchBtn = UiNodeMatcher.findBestClickableMatch("search", indexed.map { it.snapshot })
                if (searchBtn != null) {
                    indexed.firstOrNull { it.snapshot.id == searchBtn.node.id }?.node
                        ?.let { findNearestClickableAncestor(it)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                }
            }
        }

        return ActionOutcome(
            success = true,
            message = if (submitSearch) "Typed \"$clean\" and triggered search." else "Typed \"$clean\"."
        )
    }

    fun scrollDown(): ActionOutcome {
        val metrics = service.resources.displayMetrics
        val cx = metrics.widthPixels * 0.5f
        val startY = metrics.heightPixels * 0.72f
        val endY = metrics.heightPixels * 0.28f
        val ok = dispatchSwipeGesture(cx, startY, cx, endY, durationMs = 260L)
        return if (ok) ActionOutcome(true, "Scrolled down.") else ActionOutcome(false, "Could not scroll down.")
    }

    fun scrollUp(): ActionOutcome {
        val metrics = service.resources.displayMetrics
        val cx = metrics.widthPixels * 0.5f
        val startY = metrics.heightPixels * 0.30f
        val endY = metrics.heightPixels * 0.74f
        val ok = dispatchSwipeGesture(cx, startY, cx, endY, durationMs = 260L)
        return if (ok) ActionOutcome(true, "Scrolled up.") else ActionOutcome(false, "Could not scroll up.")
    }

    fun performBack(): ActionOutcome {
        val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        return if (ok) ActionOutcome(true, "Went back.") else ActionOutcome(false, "Back action unavailable.")
    }

    fun performHome(): ActionOutcome {
        val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        return if (ok) ActionOutcome(true, "Returned to Home screen.") else ActionOutcome(false, "Home action unavailable.")
    }

    fun openRecents(): ActionOutcome {
        val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
        return if (ok) ActionOutcome(true, "Opened recent apps.") else ActionOutcome(false, "Recents unavailable.")
    }

    fun openNotifications(): ActionOutcome {
        val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
        return if (ok) ActionOutcome(true, "Opened notification panel.") else ActionOutcome(false, "Notification shade unavailable.")
    }

    fun takeScreenshot(): ActionOutcome {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            if (ok) ActionOutcome(true, "Screenshot captured.") else ActionOutcome(false, "Could not capture screenshot.")
        } else {
            ActionOutcome(false, "Screenshot via Accessibility requires Android 9+.")
        }
    }

    fun readScreenSummary(): ActionOutcome {
        val root = service.rootInActiveWindow
            ?: return ActionOutcome(false, "No readable app screen is currently open.")
        val indexed = collectTreeSnapshots(root)
        val summary = UiNodeMatcher.summarizeScreenNodes(indexed.map { it.snapshot })
        return if (summary.isNotEmpty()) {
            ActionOutcome(true, summary)
        } else {
            ActionOutcome(false, "No visible readable text found on this screen.")
        }
    }

    /**
     * Clicks the Send button in an open messaging app STRICTLY after explicit user confirmation.
     */
    fun clickSendButtonAfterConfirmation(): ActionOutcome {
        val root = service.rootInActiveWindow
            ?: return ActionOutcome(false, "Messaging window is not active right now.")
        val indexed = collectTreeSnapshots(root)
        val sendSnap = UiNodeMatcher.findSendButtonNode(indexed.map { it.snapshot })
            ?: return ActionOutcome(false, "Send button not visible on screen. Please tap Send manually.")
        val targetNode = indexed.firstOrNull { it.snapshot.id == sendSnap.id }?.node
            ?: return ActionOutcome(false, "Send button changed before clicking.")

        val clicked = findNearestClickableAncestor(targetNode)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        if (clicked) {
            return ActionOutcome(true, "Message sent after your confirmation.")
        }
        if (sendSnap.centerX > 0f && sendSnap.centerY > 0f && dispatchTapGesture(sendSnap.centerX, sendSnap.centerY)) {
            return ActionOutcome(true, "Message sent after your confirmation.")
        }
        return ActionOutcome(false, "Could not click Send button automatically.")
    }

    private fun collectTreeSnapshots(root: AccessibilityNodeInfo): List<IndexedTreeNode> {
        val result = ArrayList<IndexedTreeNode>(64)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val bounds = Rect()
        var nextId = 1

        while (queue.isNotEmpty() && result.size < MAX_TRAVERSAL_NODES) {
            val current = queue.removeFirst()
            current.getBoundsInScreen(bounds)
            val snap = UiNodeSnapshot(
                id = nextId++,
                text = current.text?.toString().orEmpty(),
                contentDescription = current.contentDescription?.toString().orEmpty(),
                hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    current.hintText?.toString().orEmpty()
                } else {
                    ""
                },
                className = current.className?.toString().orEmpty(),
                viewIdResourceName = current.viewIdResourceName.orEmpty(),
                isClickable = current.isClickable,
                isEditable = current.isEditable,
                isFocused = current.isFocused,
                isVisibleToUser = current.isVisibleToUser,
                centerX = bounds.exactCenterX(),
                centerY = bounds.exactCenterY()
            )
            result += IndexedTreeNode(snap, current)

            val childCount = current.childCount
            for (i in 0 until childCount) {
                current.getChild(i)?.let { queue.addLast(it) }
            }
        }
        return result
    }

    private fun findNearestClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cursor: AccessibilityNodeInfo? = node
        var depth = 0
        while (cursor != null && depth < 6) {
            if (cursor.isClickable) return cursor
            cursor = cursor.parent
            depth++
        }
        return node
    }

    private fun dispatchTapGesture(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return runCatching { service.dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    private fun dispatchSwipeGesture(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(120L, 600L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return runCatching { service.dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    companion object {
        private const val MAX_TRAVERSAL_NODES = 180
    }
}
