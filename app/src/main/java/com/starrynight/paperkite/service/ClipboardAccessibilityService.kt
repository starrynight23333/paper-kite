package com.starrynight.paperkite.service

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.notification.NotificationHelper
import com.starrynight.paperkite.util.AppLogger
import kotlinx.coroutines.*

/**
 * Accessibility-based clipboard capture.
 *
 * Unlike [ClipboardMonitorService] which reads the system clipboard
 * (blocked on Android 10+ in the background), this service reads selected
 * text directly from the UI accessibility tree when the user performs a
 * copy action — bypassing the clipboard entirely.
 *
 * Android 10+ background clipboard restriction: the system returns empty
 * when any app other than the focused IME reads [ClipboardManager.primaryClip].
 * Accessibility is the only non-root workaround.
 *
 * The service watches for text selection events. When a "Copy" / "Cut"
 * action is detected (via the action bar that appears on text selection),
 * it reads the selected text from the source node and persists it.
 */
class ClipboardAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var lastSaved: String = ""
    private val TAG = "ClipAccess"

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> {
                handleTextSelection(event)
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                handleWindowChange(event)
            }
        }
    }

    // ── Text selection — track what the user has selected ──────────────────

    /** Most recently selected text, tracked across events for the copy-bar detection */
    private var pendingSelection: String = ""

    private fun handleTextSelection(event: AccessibilityEvent) {
        val source = event.source ?: return
        try {
            val text = extractSelectedText(source)
            if (text.isNotBlank() && text.length >= 1) {
                pendingSelection = text
            }
        } finally {
            source.recycle()
        }
    }

    // ── Window change — detect the copy/cut action bar ─────────────────────

    /**
     * When the user selects text, a small action bar appears with
     * "Copy"/"Cut"/"Select All" etc. This bar is a tiny window whose
     * appearance triggers TYPE_WINDOW_STATE_CHANGED.
     *
     * We walk the accessibility tree of this window looking for a
     * "Copy" or "Cut" node. If found, the user just tapped copy —
     * save [pendingSelection] immediately.
     */
    private fun handleWindowChange(event: AccessibilityEvent) {
        val source = event.source ?: return
        try {
            if (detectCopyAction(source) && pendingSelection.isNotBlank()) {
                save(pendingSelection)
            }
        } finally {
            source.recycle()
        }
    }

    /**
     * Recursively search the node tree for copy/cut indicators.
     * Covers Chinese (复制/剪切), English, and content-description matches.
     */
    private fun detectCopyAction(node: AccessibilityNodeInfo): Boolean {
        val text = node.text?.toString() ?: ""
        val desc = node.contentDescription?.toString() ?: ""
        val cls = node.className?.toString() ?: ""

        if (text == "复制" || text == "剪切" ||
            desc == "复制" || desc == "剪切" ||
            text.equals("Copy", ignoreCase = true) ||
            text.equals("Cut", ignoreCase = true) ||
            desc.equals("Copy", ignoreCase = true) ||
            desc.equals("Cut", ignoreCase = true) ||
            cls.contains("ActionMenuItem", ignoreCase = true) && (text == "复制" || text.equals("Copy", ignoreCase = true))
        ) {
            return true
        }

        for (i in 0 until minOf(node.childCount, 30)) {
            val child = node.getChild(i) ?: continue
            if (detectCopyAction(child)) {
                child.recycle()
                return true
            }
            child.recycle()
        }
        return false
    }

    // ── Text extraction ───────────────────────────────────────────────────

    /**
     * Walk the node tree collecting visible text.
     * Prefer nodes that report [isTextSelectable] or have non-empty [text].
     */
    private fun extractSelectedText(node: AccessibilityNodeInfo): String {
        val sb = StringBuilder()

        fun walk(n: AccessibilityNodeInfo) {
            val text = n.text?.toString()
            if (!text.isNullOrBlank()) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(text)
            }
            val childCount = minOf(n.childCount, 50)
            for (i in 0 until childCount) {
                val child = n.getChild(i) ?: continue
                walk(child)
                child.recycle()
            }
        }

        walk(node)
        return sb.toString().trim()
    }

    // ── Persist ───────────────────────────────────────────────────────────

    private fun save(text: String) {
        if (text == lastSaved) return

        scope.launch {
            try {
                val app = PaperKiteApp.instance
                val repo = app.clipRepository

                val existing = repo.findByContent(text)
                if (existing != null) {
                    repo.bumpRecordTime(existing.id)
                } else {
                    repo.insertRecord(text)
                }
                lastSaved = text
                pendingSelection = ""
                ClipboardMonitorService.updateLastCaptureTime()

                // Enforce limit
                val limit = app.preferences.recordLimit
                if (limit > 0) repo.enforceLimit(limit)

                // Update notification if user wants it
                if (app.preferences.showNotification) {
                    NotificationHelper.updateNotification(
                        this@ClipboardAccessibilityService, text
                    )
                }

                Log.d(TAG, "Saved via accessibility: ${text.take(60)}...")
            } catch (e: Exception) {
                AppLogger.e("AccSvc", "保存失败", e)
                Log.e(TAG, "Save failed", e)
            }
        }
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "Accessibility service connected")
        // Update preference so the rest of the app knows
        PaperKiteApp.instance.preferences.accessibilityEnabled = true
    }

    override fun onDestroy() {
        scope.cancel()
        PaperKiteApp.instance.preferences.accessibilityEnabled = false
        super.onDestroy()
    }

    override fun onInterrupt() {}
}
