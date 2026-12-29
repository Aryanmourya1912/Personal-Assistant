package com.yourapp.assistant.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

data class CommandLogEntry(
    val timestamp: String,
    val transcript: String,
    val resultMessage: String,
    val success: Boolean,
    val similarityScore: Float? = null
)

data class AssistantUiState(
    val isServiceRunning: Boolean = false,
    val statusText: String = "Assistant stopped",
    val logs: List<CommandLogEntry> = emptyList()
)

object AssistantStateStore {
    private val _state = MutableStateFlow(AssistantUiState())
    val state: StateFlow<AssistantUiState> = _state.asStateFlow()

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    fun setServiceRunning(running: Boolean, status: String) {
        _state.update { it.copy(isServiceRunning = running, statusText = status) }
    }

    fun setStatus(status: String) {
        _state.update { it.copy(statusText = status) }
    }

    fun addLog(
        transcript: String,
        resultMessage: String,
        success: Boolean,
        similarityScore: Float? = null
    ) {
        val entry = CommandLogEntry(
            timestamp = timeFormat.format(Date()),
            transcript = transcript,
            resultMessage = resultMessage,
            success = success,
            similarityScore = similarityScore
        )
        _state.update { current ->
            current.copy(logs = (listOf(entry) + current.logs).take(30))
        }
    }
}

class CommandRecognizer(private val context: Context) {

    /**
     * Captures a single spoken command after the wake-word mic has been released.
     * Returns the top recognized transcript, or null on silence/error.
     */
    suspend fun listenOnce(): String? = withContext(Dispatchers.Main) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return@withContext null

        suspendCancellableCoroutine { cont ->
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            }

            fun finish(result: String?) {
                recognizer.destroy()
                if (cont.isActive) cont.resume(result)
            }

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    AssistantStateStore.setStatus("Voice verified — listening for command...")
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    AssistantStateStore.setStatus("Processing command...")
                }

                override fun onError(error: Int) {
                    finish(null)
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    finish(matches?.firstOrNull())
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            cont.invokeOnCancellation {
                recognizer.cancel()
                recognizer.destroy()
            }

            recognizer.startListening(intent)
        }
    }
}
