package com.yourapp.assistant.voice

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class VoiceFeedbackManager(context: Context) {

    companion object {
        private const val TAG = "VoiceFeedbackManager"
    }

    private var tts: TextToSpeech? = null
    @Volatile
    private var isReady: Boolean = false

    private val pendingUtterances = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val langResult = engine.setLanguage(Locale.getDefault())
                if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                    langResult == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    engine.setLanguage(Locale.US)
                }

                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                engine.setSpeechRate(1.08f)
                engine.setPitch(1.0f)

                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) {
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        Log.w(TAG, "TTS error ($errorCode) for utterance $utteranceId")
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }
                })

                isReady = true
                Log.i(TAG, "TextToSpeech initialized")
            } else {
                Log.e(TAG, "TextToSpeech initialization failed with status $status")
            }
        }
    }

    /**
     * Fire-and-forget spoken feedback.
     */
    fun speak(text: String) {
        if (!isReady || text.isBlank()) return
        val utteranceId = UUID.randomUUID().toString()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    /**
     * Speaks the text and suspends until playback finishes (or timeoutMs elapses),
     * preventing AudioRecord or SpeechRecognizer from picking up the assistant's own voice.
     */
    suspend fun speakAndWait(text: String, timeoutMs: Long = 4500L) {
        if (!isReady || text.isBlank()) return

        val utteranceId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<Unit>()
        pendingUtterances[utteranceId] = deferred

        val queued = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (queued != TextToSpeech.SUCCESS) {
            pendingUtterances.remove(utteranceId)
            return
        }

        withTimeoutOrNull(timeoutMs) {
            deferred.await()
        }
        pendingUtterances.remove(utteranceId)
    }

    fun shutdown() {
        isReady = false
        pendingUtterances.values.forEach { it.complete(Unit) }
        pendingUtterances.clear()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
