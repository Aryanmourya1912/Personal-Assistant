package com.yourapp.assistant.control

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.yourapp.assistant.brain.SystemSetting
import com.yourapp.assistant.brain.ToggleState
import kotlinx.coroutines.delay

class SystemToggleController(
    private val context: Context
) {
    companion object {
        private const val TAG = "SystemToggleController"
    }

    suspend fun setSetting(setting: SystemSetting, desiredState: ToggleState): Boolean {
        val service = AssistantAccessibilityService.instance ?: return false

        // 1. Check real system state first so we skip opening Quick Settings if already set
        val knownState = readSystemState(setting)
        if (knownState != null && desiredState != ToggleState.TOGGLE) {
            val wantOn = desiredState == ToggleState.ON
            if (knownState == wantOn) {
                Log.d(TAG, "${setting.name} is already $desiredState")
                return true
            }
        }

        // 2. Open Control Center / Quick Settings and poll rapidly for the tile
        service.openQuickSettings()
        val labels = expandedLabelsFor(setting)
        var tile: AccessibilityNodeInfo? = null
        repeat(10) {
            delay(100)
            tile = service.findNodeByTextOrDesc(labels)
            if (tile != null) return@repeat
        }

        val targetTile = tile
        if (targetTile == null) {
            Log.w(TAG, "Quick Settings tile not found for ${setting.name}")
            service.dismissNotificationShade()
            return false
        }

        // 3. Fallback state check from accessibility tree if Settings.Global didn't cover it
        if (knownState == null && desiredState != ToggleState.TOGGLE) {
            val tileState = inferTileState(targetTile)
            val wantOn = desiredState == ToggleState.ON
            if (tileState == wantOn) {
                service.dismissNotificationShade()
                return true
            }
        }

        // 4. Tap the tile (uses left-side gesture tap on wide 2x1 pill tiles like Bluetooth/Wi-Fi)
        val clicked = service.tapNodeOrBounds(targetTile, preferLeftSide = true)
        delay(250)
        service.dismissNotificationShade()
        return clicked
    }

    private fun readSystemState(setting: SystemSetting): Boolean? {
        val cr = context.contentResolver
        return try {
            when (setting) {
                SystemSetting.MOBILE_DATA -> Settings.Global.getInt(cr, "mobile_data", -1).let {
                    if (it == -1) null else it == 1
                }
                SystemSetting.BLUETOOTH -> Settings.Global.getInt(cr, Settings.Global.BLUETOOTH_ON, -1).let {
                    if (it == -1) null else it == 1
                }
                SystemSetting.WIFI -> Settings.Global.getInt(cr, Settings.Global.WIFI_ON, -1).let {
                    if (it == -1) null else it != 0
                }
                SystemSetting.AIRPLANE_MODE -> Settings.Global.getInt(cr, Settings.Global.AIRPLANE_MODE_ON, -1).let {
                    if (it == -1) null else it == 1
                }
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun expandedLabelsFor(setting: SystemSetting): List<String> = when (setting) {
        SystemSetting.MOBILE_DATA -> listOf(
            "Mobile data", "Cellular data", "Data", "5G", "4G", "SIM 1", "SIM 2"
        )
        SystemSetting.BLUETOOTH -> listOf("Bluetooth")
        SystemSetting.WIFI -> listOf("Wi-Fi", "WiFi", "WLAN", "Internet")
        else -> setting.quickSettingsLabels
    }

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

            if (Regex("""\b(on|active|connected|enabled)\b""").containsMatchIn(combined)) return true
            if (Regex("""\b(off|inactive|disconnected|disabled)\b""").containsMatchIn(combined)) return false
            current = candidate.parent
        }
        return null
    }
}
