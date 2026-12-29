package com.yourapp.assistant.brain

import android.content.Context
import android.util.Log
import com.yourapp.assistant.control.AppAutomationController
import com.yourapp.assistant.control.AssistantAccessibilityService
import com.yourapp.assistant.control.CallController
import com.yourapp.assistant.control.SystemToggleController

data class ExecutionResult(
    val success: Boolean,
    val message: String
)

class CommandExecutor(private val context: Context) {

    companion object {
        private const val TAG = "CommandExecutor"
    }

    private val toggleController = SystemToggleController(context)
    private val callController = CallController(context)
    private val appController = AppAutomationController(context)

    suspend fun handleTranscript(transcript: String): ExecutionResult {
        val action = CommandParser.parse(transcript)
        Log.d(TAG, "Transcript: '$transcript' -> Action: $action")
        return execute(action)
    }

    suspend fun execute(action: CommandAction): ExecutionResult {
        return when (action) {
            is CommandAction.ToggleSetting -> {
                if (AssistantAccessibilityService.instance == null) {
                    return accessibilityMissingResult()
                }
                val ok = toggleController.setSetting(action.setting, action.state)
                if (ok) {
                    ExecutionResult(true, "Updated ${action.setting.name.lowercase().replace('_', ' ')} (${action.state})")
                } else {
                    ExecutionResult(false, "Could not find Quick Settings tile for ${action.setting.name}")
                }
            }

            is CommandAction.OpenApp -> {
                val ok = appController.openAppByName(action.appName)
                if (ok) {
                    ExecutionResult(true, "Opened ${action.appName}")
                } else {
                    ExecutionResult(false, "App '${action.appName}' not found on device")
                }
            }

            is CommandAction.SearchInApp -> {
                if (AssistantAccessibilityService.instance == null) {
                    return accessibilityMissingResult()
                }
                val ok = appController.searchInApp(action.appName, action.query)
                if (ok) {
                    ExecutionResult(true, "Searched '${action.query}' in ${action.appName}")
                } else {
                    ExecutionResult(false, "Failed to search in ${action.appName}")
                }
            }

            is CommandAction.SendMessage -> {
                if (AssistantAccessibilityService.instance == null) {
                    return accessibilityMissingResult()
                }
                val ok = appController.sendMessage(action.app, action.recipient, action.message)
                if (ok) {
                    ExecutionResult(true, "Sent message to ${action.recipient} on ${action.app.displayName}")
                } else {
                    ExecutionResult(false, "Could not complete sending message on ${action.app.displayName}")
                }
            }

            is CommandAction.MakeCall -> {
                callController.makeCall(action.target)
            }

            is CommandAction.EndCall -> {
                callController.endCall()
            }

            is CommandAction.Unknown -> {
                ExecutionResult(false, "Didn't understand: \"${action.rawTranscript}\"")
            }
        }
    }

    private fun accessibilityMissingResult() = ExecutionResult(
        success = false,
        message = "Enable VoiceAssistant in Settings > Accessibility to use this command."
    )
}
