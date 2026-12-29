package com.yourapp.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yourapp.assistant.ui.theme.CardSurface
import com.yourapp.assistant.ui.theme.NeonCyan
import com.yourapp.assistant.ui.theme.NeonEmerald
import com.yourapp.assistant.ui.theme.NeonRose
import com.yourapp.assistant.ui.theme.NeonViolet
import com.yourapp.assistant.ui.theme.ObsidianBg
import com.yourapp.assistant.ui.theme.TextSecondary
import com.yourapp.assistant.voice.VoiceEnrollmentRecorder
import com.yourapp.assistant.voice.VoiceprintManager
import kotlinx.coroutines.launch

@Composable
fun EnrollmentScreen(
    voiceprintManager: VoiceprintManager,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val samples = remember { mutableStateListOf<FloatArray>() }
    var isRecording by remember { mutableStateOf(false) }
    var statusMessage by remember {
        mutableStateOf("Record 3 samples saying your wake word + a short phrase.")
    }
    var testResultText by remember { mutableStateOf<String?>(null) }
    var isEnrolled by remember { mutableStateOf(voiceprintManager.isEnrolled()) }

    val prompts = listOf(
        "Sample 1: \"Hey Nova, turn on Bluetooth\"",
        "Sample 2: \"Hey Nova, open WhatsApp\"",
        "Sample 3: \"Hey Nova, call Mom\""
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Voiceprint Setup",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            OutlinedButton(onClick = onBack) {
                Text("Done")
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = CardSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (samples.size < 3) prompts[samples.size] else "All 3 samples captured!",
                    style = MaterialTheme.typography.titleMedium,
                    color = NeonCyan,
                    fontWeight = FontWeight.SemiBold
                )

                LinearProgressIndicator(
                    progress = { samples.size / 3f },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = NeonCyan,
                    trackColor = Color(0xFF263044)
                )

                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                Button(
                    enabled = !isRecording && samples.size < 3,
                    onClick = {
                        scope.launch {
                            isRecording = true
                            statusMessage = "Recording (2.5s)... Speak clearly now."
                            val clip = VoiceEnrollmentRecorder.recordSample(durationMs = 2500)
                            samples.add(clip)
                            isRecording = false

                            if (samples.size == 3) {
                                val saved = voiceprintManager.enrollOwner(samples.toList())
                                isEnrolled = saved
                                statusMessage = if (saved) {
                                    "Voiceprint saved locally! Only your voice will unlock commands."
                                } else {
                                    "Enrollment failed. Reset and try again in a quiet room."
                                }
                            } else {
                                statusMessage = "Sample ${samples.size}/3 captured. Tap again for the next sample."
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan)
                ) {
                    Text(
                        text = when {
                            isRecording -> "Listening..."
                            samples.size < 3 -> "Record Sample ${samples.size + 1} of 3"
                            else -> "Enrolled"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }

                if (samples.isNotEmpty()) {
                    OutlinedButton(
                        enabled = !isRecording,
                        onClick = {
                            samples.clear()
                            testResultText = null
                            statusMessage = "Cleared. Record 3 fresh samples."
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Reset Samples")
                    }
                }
            }
        }

        if (isEnrolled) {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Verify Accuracy",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Test with your own voice, then have someone else try to trigger it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    Button(
                        enabled = !isRecording,
                        onClick = {
                            scope.launch {
                                isRecording = true
                                testResultText = "Listening (2.0s)..."
                                val clip = VoiceEnrollmentRecorder.recordSample(durationMs = 2000)
                                val res = voiceprintManager.verifySpeaker(clip, threshold = VoiceprintManager.DEFAULT_THRESHOLD)
                                val pct = "%.2f".format(res.similarityScore)
                                testResultText = if (res.isVerified) {
                                    "MATCHED (score: $pct)"
                                } else {
                                    "REJECTED (score: $pct)"
                                }
                                isRecording = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonViolet)
                    ) {
                        Text("Test Speaker Verification", color = Color.White)
                    }

                    testResultText?.let { result ->
                        val matched = result.startsWith("MATCHED")
                        Text(
                            text = result,
                            color = if (matched) NeonEmerald else NeonRose,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))
    }
}
