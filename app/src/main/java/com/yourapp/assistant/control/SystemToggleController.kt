package com.yourapp.assistant.control

import android.content.Context
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.yourapp.assistant.brain.SystemSetting
import com.yourapp.assistant.brain.ToggleState
import kotlinx.coroutines.delay

class SystemToggleController(
    @Suppress("UNUSED_PARAMETER") private val context: Context
) {
    companion object {
        private const val TAG = "SystemToggleController"
    }

    suspend fun setSetting(setting: SystemSetting, desiredState: ToggleState): Boolean {
        val service = AssistantAccessibilityService.instance ?: return false

        service.openQuickSettings()
        delay(650)

        val tile = service.findNodeByTextOrDesc(setting.quickSettingsLabels)
        if (tile == null) {
            Log.w(TAG, "Quick Settings tile not found for ${setting.name}")
            service.dismissNotificationShade()
            return false
        }

        val currentState = inferTileState(tile)
        val shouldClick = when (desiredState) {
            ToggleState.TOGGLE -> true
            ToggleState.ON -> currentState != true
            ToggleState.OFF -> currentState != false
        }

        val result = if (shouldClick) {
            service.clickNode(tile)
        } else {
            Log.d(TAG, "${setting.name} is already in state $desiredState")
            true
        }

        delay(350)
        service.dismissNotificationShade()
        return result
    }

    /**
     * Reads tile state from accessibility properties (works across AOSP and realme UI 7.0).
     * Returns true if ON, false if OFF, or null if indeterminate.
     */
    private fun inferTileState(node: AccessibilityNodeInfo): Boolean? {
        var current: AccessibilityNodeInfo? = node
        repeat(3) {
            val candidate = current ?: return@repeat
            if (candidate.isCheckable) return candidate.isChecked

            val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                candidate.stateDescription?.toString()?.lowercase().orEmpty()
            } else {
                ""
            }
            val desc = candidate.contentDescription?.toString()?.lowercase().orEmpty()
            val combined = "$stateDesc $desc"

            if (Regex("""\b(on|active|connected|enabled)\b""").containsMatchIn(combined)) {
                return true
            }
            if (Regex("""\b(off|inactive|disconnected|disabled)\b""").containsMatchIn(combined)) {
                return false
            }
            current = candidate.parent
        }
        return null
    }
}
