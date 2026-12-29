package com.yourapp.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.yourapp.assistant.brain.CommandExecutor
import com.yourapp.assistant.control.AssistantAccessibilityService
import com.yourapp.assistant.ui.EnrollmentScreen
import com.yourapp.assistant.ui.HomeScreen
import com.yourapp.assistant.ui.theme.VoiceAssistantTheme
import com.yourapp.assistant.voice.VoiceprintManager
import com.yourapp.assistant.voice.WakeWordForegroundService

class MainActivity : ComponentActivity() {

    private lateinit var voiceprintManager: VoiceprintManager
    private lateinit var commandExecutor: CommandExecutor

    private var hasPermissions by mutableStateOf(false)
    private var isAccessibilityEnabled by mutableStateOf(false)
    private var isVoiceEnrolled by mutableStateOf(false)
    private var showEnrollmentScreen by mutableStateOf(false)

    private val requiredPermissions: Array<String>
        get() = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.ANSWER_PHONE_CALLS)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.READ_CONTACTS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        voiceprintManager = VoiceprintManager(this)
        commandExecutor = CommandExecutor(this)
        refreshStatus()

        setContent {
            VoiceAssistantTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                ) {
                    if (showEnrollmentScreen) {
                        EnrollmentScreen(
                            voiceprintManager = voiceprintManager,
                            onBack = {
                                showEnrollmentScreen = false
                                refreshStatus()
                            }
                        )
                    } else {
                        HomeScreen(
                            hasPermissions = hasPermissions,
                            isAccessibilityEnabled = isAccessibilityEnabled,
                            isVoiceEnrolled = isVoiceEnrolled,
                            commandExecutor = commandExecutor,
                            onRequestPermissions = {
                                permissionLauncher.launch(requiredPermissions)
                            },
                            onOpenAccessibilitySettings = {
                                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            },
                            onOpenEnrollment = {
                                showEnrollmentScreen = true
                            },
                            onToggleService = { start ->
                                val serviceIntent = Intent(this@MainActivity, WakeWordForegroundService::class.java)
                                if (start) {
                                    ContextCompat.startForegroundService(this@MainActivity, serviceIntent)
                                } else {
                                    stopService(serviceIntent)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onDestroy() {
        voiceprintManager.release()
        super.onDestroy()
    }

    private fun refreshStatus() {
        hasPermissions = requiredPermissions.all { perm ->
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        }
        isAccessibilityEnabled = AssistantAccessibilityService.instance != null
        isVoiceEnrolled = voiceprintManager.isEnrolled()
    }
}
