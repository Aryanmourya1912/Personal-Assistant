package com.yourapp.assistant.control

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AssistantAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "AssistantAccessibility"

        @Volatile
        var instance: AssistantAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "Accessibility service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Active queries are driven on-demand by the controllers.
    }

    override fun onInterrupt() {
        Log.w(TAG, "Accessibility service interrupted")
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun openQuickSettings(): Boolean =
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    fun dismissNotificationShade(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        } else {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    /**
     * Collects root nodes from all interactive windows (needed for Quick Settings & overlays)
     * plus the active app window.
     */
    fun getAllRootNodes(): List<AccessibilityNodeInfo> {
        val roots = mutableListOf<AccessibilityNodeInfo>()
        windows?.forEach { window ->
            window.root?.let { roots.add(it) }
        }
        rootInActiveWindow?.let { active ->
            if (roots.none { it == active }) roots.add(active)
        }
        return roots
    }

    fun findNodeByViewId(viewId: String): AccessibilityNodeInfo? {
        for (root in getAllRootNodes()) {
            val matches = root.findAccessibilityNodeInfosByViewId(viewId)
            if (!matches.isNullOrEmpty()) return matches.first()
        }
        return null
    }

    fun findNode(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        for (root in getAllRootNodes()) {
            val found = dfsFind(root, predicate)
            if (found != null) return found
        }
        return null
    }

    fun findAllNodes(predicate: (AccessibilityNodeInfo) -> Boolean): List<AccessibilityNodeInfo> {
        val results = mutableListOf<AccessibilityNodeInfo>()
        for (root in getAllRootNodes()) {
            dfsCollect(root, predicate, results)
        }
        return results
    }

    fun findNodeByTextOrDesc(
        labels: List<String>,
        exactMatch: Boolean = false
    ): AccessibilityNodeInfo? {
        val normalizedLabels = labels.map { it.lowercase() }
        return findNode { node ->
            val text = node.text?.toString()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            normalizedLabels.any { target ->
                if (exactMatch) {
                    text == target || desc == target
                } else {
                    text.contains(target) || desc.contains(target)
                }
            }
        }
    }

    fun findEditableNode(): AccessibilityNodeInfo? {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable) return focused

        return findNode { node ->
            node.isEditable || node.className?.toString()?.contains("EditText") == true
        }
    }

    fun clickNode(node: AccessibilityNodeInfo?): Boolean {
        var current = node
        while (current != null) {
            if (current.isClickable) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
        }
        return false
    }

    fun setText(node: AccessibilityNodeInfo?, text: String): Boolean {
        val target = node ?: return false
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun submitImeAction(node: AccessibilityNodeInfo?): Boolean {
        val target = node ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        } else {
            false
        }
    }

    private fun dfsFind(
        node: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (predicate(node)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val match = dfsFind(child, predicate)
            if (match != null) return match
        }
        return null
    }

    private fun dfsCollect(
        node: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean,
        out: MutableList<AccessibilityNodeInfo>
    ) {
        if (predicate(node)) out.add(node)
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            dfsCollect(child, predicate, out)
        }
    }
}
