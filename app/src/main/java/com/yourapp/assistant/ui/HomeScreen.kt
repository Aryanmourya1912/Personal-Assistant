package com.yourapp.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yourapp.assistant.brain.CommandExecutor
import com.yourapp.assistant.ui.theme.CardSurface
import com.yourapp.assistant.ui.theme.CardSurfaceAlt
import com.yourapp.assistant.ui.theme.NeonCyan
import com.yourapp.assistant.ui.theme.NeonEmerald
import com.yourapp.assistant.ui.theme.NeonRose
import com.yourapp.assistant.ui.theme.ObsidianBg
import com.yourapp.assistant.ui.theme.TextSecondary
import com.yourapp.assistant.voice.AssistantStateStore
import com.yourapp.assistant.voice.CommandLogEntry
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    hasPermissions: Boolean,
    isAccessibilityEnabled: Boolean,
    isVoiceEnrolled: Boolean,
    commandExecutor: CommandExecutor,
    onRequestPermissions: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenEnrollment: () -> Unit,
    onToggleService: (Boolean) -> Unit
) {
    val uiState by AssistantStateStore.state.collectAsState()
    val scope = rememberCoroutineScope()
    var testCommand by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Voice Assistant",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )

        // 1. Live Listener Control Card
        Card(
            colors = CardDefaults.cardColors(containerColor = CardSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (uiState.isServiceRunning) NeonEmerald else NeonRose)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (uiState.isServiceRunning) "Active" else "Standby",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = uiState.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                Switch(
                    checked = uiState.isServiceRunning,
                    enabled = hasPermissions && isVoiceEnrolled,
                    onCheckedChange = onToggleService,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianBg,
                        checkedTrackColor = NeonCyan
                    )
                )
            }
        }

        // 2. Setup Checklist Card
        Card(
            colors = CardDefaults.cardColors(containerColor = CardSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SetupRow(
                    title = "Mic, Calls & Contacts",
                    ready = hasPermissions,
                    actionLabel = "Grant",
                    onAction = onRequestPermissions
                )
                SetupRow(
                    title = "Accessibility Control",
                    ready = isAccessibilityEnabled,
                    actionLabel = "Enable",
                    onAction = onOpenAccessibilitySettings
                )
                SetupRow(
                    title = "Owner Voiceprint",
                    ready = isVoiceEnrolled,
                    actionLabel = if (isVoiceEnrolled) "Retrain" else "Enroll",
                    alwaysShowAction = true,
                    onAction = onOpenEnrollment
                )
            }
        }

        // 3. Quick Command Tester (works even before ONNX models are added)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = testCommand,
                onValueChange = { testCommand = it },
                placeholder = { Text("Test: \"turn on bluetooth\"") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    val cmd = testCommand.trim()
                    if (cmd.isNotEmpty()) {
                        testCommand = ""
                        scope.launch {
                            val res = commandExecutor.handleTranscript(cmd)
                            AssistantStateStore.addLog(cmd, res.message, res.success)
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan)
            ) {
                Text("Run", fontWeight = FontWeight.Bold)
            }
        }

        // 4. Activity Log
        Text(
            text = "Recent Commands",
            style = MaterialTheme.typography.titleSmall,
            color = TextSecondary
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (uiState.logs.isEmpty()) {
                item {
                    Text(
                        text = "No commands executed yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            } else {
                items(uiState.logs) { entry ->
                    LogItemCard(entry)
                }
            }
        }
    }
}

@Composable
private fun SetupRow(
    title: String,
    ready: Boolean,
    actionLabel: String,
    alwaysShowAction: Boolean = false,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (ready) NeonEmerald else NeonRose)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White
            )
        }

        if (!ready || alwaysShowAction) {
            OutlinedButton(onClick = onAction) {
                Text(actionLabel)
            }
        } else {
            Text(
                text = "Ready",
                style = MaterialTheme.typography.labelMedium,
                color = NeonEmerald
            )
        }
    }
}

@Composable
private fun LogItemCard(entry: CommandLogEntry) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurfaceAlt),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "\"${entry.transcript}\"",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Text(
                    text = entry.timestamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            val scoreSuffix = entry.similarityScore?.let { " • score %.2f".format(it) }.orEmpty()
            Text(
                text = "${entry.resultMessage}$scoreSuffix",
                style = MaterialTheme.typography.bodySmall,
                color = if (entry.success) NeonEmerald else NeonRose
            )
        }
    }
}
