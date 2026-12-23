package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "AetherAccessibility"
private const val MAX_NODES = 160
private const val MAX_TEXT_LENGTH = 120

data class ScreenElement(
    val text: String,
    val contentDescription: String,
    val viewId: String,
    val className: String,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val bounds: Rect
)

data class ScreenSnapshot(
    val packageName: String,
    val elements: List<ScreenElement>,
    val summaryText: String,
    val timestamp: Long = System.currentTimeMillis()
)

class AetherAccessibilityService : AccessibilityService() {

    companion object {
        private val _instance = MutableStateFlow<AetherAccessibilityService?>(null)
        val instance: StateFlow<AetherAccessibilityService?> = _instance.asStateFlow()

        private val _activePackage = MutableStateFlow<String?>(null)
        val activePackage: StateFlow<String?> = _activePackage.asStateFlow()

        fun isConnected(): Boolean = _instance.value != null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        _instance.value = this
        _activePackage.value = rootInActiveWindow?.packageName?.toString()
        Log.i(TAG, "Aether AccessibilityService connected.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (!pkg.isNullOrBlank()) {
            _activePackage.value = pkg
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "Aether AccessibilityService interrupted.")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (_instance.value === this) {
            _instance.value = null
        }
        Log.i(TAG, "Aether AccessibilityService destroyed.")
    }

    fun readScreenSnapshot(): ScreenSnapshot? {
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        val elements = mutableListOf<ScreenElement>()

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || elements.size >= MAX_NODES || depth > 22) return
            if (node.isVisibleToUser) {
                val text = node.text?.toString()?.trim()?.take(MAX_TEXT_LENGTH).orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.take(MAX_TEXT_LENGTH).orEmpty()
                val viewId = node.viewIdResourceName?.substringAfterLast("/")?.orEmpty().orEmpty()
                val cls = node.className?.toString()?.substringAfterLast(".").orEmpty()
                val isInteresting = text.isNotEmpty() || desc.isNotEmpty() ||
                    node.isEditable || node.isClickable || node.isScrollable

                if (isInteresting && (text.isNotEmpty() || desc.isNotEmpty() || node.isEditable || node.isScrollable)) {
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    elements.add(
                        ScreenElement(
                            text = text,
                            contentDescription = desc,
                            viewId = viewId,
                            className = cls,
                            isClickable = node.isClickable,
                            isEditable = node.isEditable,
                            isScrollable = node.isScrollable,
                            bounds = rect
                        )
                    )
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                traverse(child, depth + 1)
            }
        }

        traverse(root, 0)

        val summary = buildString {
            appendLine("Foreground package: ${pkg.ifBlank { "unknown" }}")
            appendLine("Visible interactive/text elements (${elements.size}):")
            elements.take(80).forEachIndexed { idx, el ->
                val tags = buildList {
                    if (el.isEditable) add("INPUT")
                    if (el.isClickable) add("BTN")
                    if (el.isScrollable) add("SCROLL")
                }.joinToString(",")
                val label = when {
                    el.text.isNotBlank() && el.contentDescription.isNotBlank() && el.text != el.contentDescription ->
                        "${el.text} (${el.contentDescription})"
                    el.text.isNotBlank() -> el.text
                    el.contentDescription.isNotBlank() -> el.contentDescription
                    el.viewId.isNotBlank() -> "[id:${el.viewId}]"
                    else -> "[${el.className}]"
                }
                appendLine("${idx + 1}. ${if (tags.isNotEmpty()) "[$tags] " else ""}$label")
            }
        }.trim()

        return ScreenSnapshot(
            packageName = pkg,
            elements = elements,
            summaryText = summary
        )
    }

    fun tapByText(target: String, occurrenceIndex: Int = 0): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return false to "No active window available to inspect."
        val query = target.trim().lowercase()
        if (query.isEmpty()) return false to "Target text cannot be empty."

        val exactMatches = mutableListOf<AccessibilityNodeInfo>()
        val partialMatches = mutableListOf<AccessibilityNodeInfo>()

        fun search(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 24) return
            if (node.isVisibleToUser) {
                val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                val id = node.viewIdResourceName?.substringAfterLast("/")?.lowercase().orEmpty()

                if (text == query || desc == query) {
                    exactMatches.add(node)
                } else if (text.contains(query) || desc.contains(query) || id.contains(query)) {
                    partialMatches.add(node)
                }
            }
            for (i in 0 until node.childCount) {
                search(node.getChild(i), depth + 1)
            }
        }

        search(root, 0)
        val candidates = if (exactMatches.isNotEmpty()) exactMatches else partialMatches
        if (candidates.isEmpty()) {
            return false to "Could not find any visible element matching '$target'."
        }
        val selected = candidates.getOrNull(occurrenceIndex.coerceAtLeast(0)) ?: candidates.first()

        // Try clicking the node or walking up to its clickable parent.
        var cursor: AccessibilityNodeInfo? = selected
        while (cursor != null) {
            if (cursor.isClickable) {
                val clicked = cursor.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (clicked) {
                    val label = selected.text?.toString()
                        ?: selected.contentDescription?.toString()
                        ?: target
                    return true to "Tapped '$label'."
                }
            }
            cursor = cursor.parent
        }

        // Fallback: dispatch tap gesture at element center if API >= 24.
        val rect = Rect()
        selected.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            val path = Path().apply { moveTo(rect.exactCenterX(), rect.exactCenterY()) }
            val stroke = GestureDescription.StrokeDescription(path, 0, 80)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val dispatched = dispatchGesture(gesture, null, null)
            if (dispatched) {
                return true to "Dispatched tap gesture on '$target' at (${rect.centerX()}, ${rect.centerY()})."
            }
        }

        return false to "Found '$target', but the control refused click and gesture actions."
    }

    fun enterText(text: String, targetHint: String? = null, submit: Boolean = false): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return false to "No active window available."
        val editableNodes = mutableListOf<AccessibilityNodeInfo>()

        fun findEditable(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 24) return
            if (node.isVisibleToUser && (node.isEditable || node.className?.contains("EditText") == true)) {
                editableNodes.add(node)
            }
            for (i in 0 until node.childCount) {
                findEditable(node.getChild(i), depth + 1)
            }
        }

        findEditable(root, 0)
        if (editableNodes.isEmpty()) {
            return false to "No visible text input field found on the current screen."
        }

        val chosen = if (!targetHint.isNullOrBlank()) {
            val hint = targetHint.trim().lowercase()
            editableNodes.firstOrNull { node ->
                node.hintText?.toString()?.lowercase()?.contains(hint) == true ||
                    node.text?.toString()?.lowercase()?.contains(hint) == true ||
                    node.contentDescription?.toString()?.lowercase()?.contains(hint) == true ||
                    node.viewIdResourceName?.lowercase()?.contains(hint) == true
            } ?: editableNodes.firstOrNull { it.isFocused } ?: editableNodes.first()
        } else {
            editableNodes.firstOrNull { it.isFocused } ?: editableNodes.first()
        }

        chosen.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val setOk = chosen.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!setOk) {
            return false to "Found an input field, but could not enter text."
        }

        if (submit && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val actionEnter = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER
            chosen.performAction(actionEnter.id)
        }
        return true to "Entered text '$text' into input field${if (submit) " and submitted" else ""}."
    }

    fun scroll(direction: String): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return false to "No active window available."
        val scrollForward = direction.lowercase() !in listOf("up", "top", "back", "backward", "left")
        val action = if (scrollForward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }

        val scrollables = mutableListOf<AccessibilityNodeInfo>()
        fun findScrollable(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 24) return
            if (node.isVisibleToUser && node.isScrollable) {
                scrollables.add(node)
            }
            for (i in 0 until node.childCount) {
                findScrollable(node.getChild(i), depth + 1)
            }
        }
        findScrollable(root, 0)

        for (node in scrollables) {
            if (node.performAction(action)) {
                return true to "Scrolled ${if (scrollForward) "down/forward" else "up/backward"}."
            }
        }

        // Gesture fallback
        val metrics = resources.displayMetrics
        val cx = metrics.widthPixels * 0.5f
        val startY = if (scrollForward) metrics.heightPixels * 0.72f else metrics.heightPixels * 0.30f
        val endY = if (scrollForward) metrics.heightPixels * 0.28f else metrics.heightPixels * 0.75f
        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 260))
            .build()
        val ok = dispatchGesture(gesture, null, null)
        return if (ok) {
            true to "Performed scroll ${if (scrollForward) "down" else "up"} gesture."
        } else {
            false to "No scrollable area responded."
        }
    }

    fun performGlobal(actionName: String): Pair<Boolean, String> {
        val action = when (actionName.lowercase()) {
            "home" -> GLOBAL_ACTION_HOME
            "back" -> GLOBAL_ACTION_BACK
            "recents", "overview" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
            "lock", "lock_screen" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    GLOBAL_ACTION_LOCK_SCREEN
                } else {
                    return false to "Locking the screen requires Android 9 (API 28) or higher."
                }
            }
            else -> return false to "Unsupported global action: $actionName"
        }
        val ok = performGlobalAction(action)
        return if (ok) {
            true to "Executed system action '$actionName'."
        } else {
            false to "System declined action '$actionName'."
        }
    }
}
