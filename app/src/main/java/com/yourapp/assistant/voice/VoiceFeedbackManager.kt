package com.yourapp.assistant.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class VoiceFeedbackManager(context: Context) {

    companion object {
        private const val TAG = "VoiceFeedbackManager"

        // Known Google Android TTS male voice IDs (offline local preferred first)
        private val PREFERRED_MALE_VOICES = listOf(
            "en-in-x-end-local",
            "en-in-x-ene-local",
            "en-us-x-iom-local",
            "en-us-x-iol-local",
            "en-us-x-tpd-local",
            "en-gb-x-gbd-local",
            "en-gb-x-gbb-local",
            "en-gb-x-rjs-local",
            "en-au-x-aub-local",
            "en-au-x-aud-local",
            "en-in-x-end-network",
            "en-in-x-ene-network"
        )
    }

    private var tts: TextToSpeech? = null
    private var toneGenerator: ToneGenerator? = null

    @Volatile
    private var isReady: Boolean = false

    private val pendingUtterances = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    init {
        toneGenerator = try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
        } catch (e: Exception) {
            null
        }

        tts = TextToSpeech(context.applicationContext, { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val langResult = engine.setLanguage(Locale.getDefault())
                if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                    langResult == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    engine.setLanguage(Locale.US)
                }

                val selectedMale = selectMaleVoice(engine)
                if (selectedMale != null) {
                    engine.voice = selectedMale
                    engine.setPitch(0.95f)
                    Log.i(TAG, "Selected male TTS voice: ${selectedMale.name}")
                } else {
                    // Fallback if only default voice is installed
                    engine.setPitch(0.82f)
                    Log.w(TAG, "No named male voice found; using lowered pitch fallback")
                }

                engine.setSpeechRate(1.22f)
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )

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
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }
                })

                isReady = true
            } else {
                Log.e(TAG, "TextToSpeech init failed ($status)")
            }
        }, "com.google.android.tts")
    }

    private fun selectMaleVoice(engine: TextToSpeech): Voice? {
        val available = engine.voices ?: return null
        val byName = available.associateBy { it.name.lowercase() }

        // 1. Try verified Google TTS male voice IDs in priority order
        for (preferred in PREFERRED_MALE_VOICES) {
            byName[preferred]?.let { return it }
        }

        // 2. Fallback: any English voice explicitly tagged as male (not female)
        return available.firstOrNull { v ->
            val n = v.name.lowercase()
            v.locale.language == "en" && n.contains("male") && !n.contains("female") && !v.isNetworkConnectionRequired
        } ?: available.firstOrNull { v ->
            val n = v.name.lowercase()
            v.locale.language == "en" && n.contains("male") && !n.contains("female")
        }
    }

    /**
     * Instant 90ms audio chime so command listening starts immediately with zero TTS lag.
     */
    fun playReadyBeep() {
        toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 90)
    }

    fun speak(text: String) {
        if (!isReady || text.isBlank()) return
        val utteranceId = UUID.randomUUID().toString()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    suspend fun speakAndWait(text: String, timeoutMs: Long = 3500L) {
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
        toneGenerator?.release()
        toneGenerator = null
    }
}
