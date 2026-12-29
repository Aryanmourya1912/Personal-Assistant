package com.yourapp.assistant.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.yourapp.assistant.brain.CommandExecutor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class WakeWordForegroundService : Service() {

    companion object {
        private const val TAG = "WakeWordService"
        private const val CHANNEL_ID = "assistant_wake_word_channel"
        private const val NOTIFICATION_ID = 1001
        private const val SAMPLE_RATE = 16000
        private const val VERIFICATION_WINDOW_SAMPLES = (SAMPLE_RATE * 16) / 10 // 1.6 seconds
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var listeningJob: Job? = null

    private lateinit var voiceprintManager: VoiceprintManager
    private lateinit var voiceFeedbackManager: VoiceFeedbackManager
    private lateinit var commandRecognizer: CommandRecognizer
    private lateinit var commandExecutor: CommandExecutor
    private lateinit var keywordSpotter: KeywordSpotter
    private var kwsStream: OnlineStream? = null
    private var audioRecord: AudioRecord? = null

    private val ringBuffer = FloatArray(VERIFICATION_WINDOW_SAMPLES)
    private var ringWritePos = 0

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        voiceprintManager = VoiceprintManager(this)
        voiceFeedbackManager = VoiceFeedbackManager(this)
        commandRecognizer = CommandRecognizer(this)
        commandExecutor = CommandExecutor(this)
        initKeywordSpotter()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification("Listening for your voice...")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        AssistantStateStore.setServiceRunning(true, "Listening for wake word...")
        startListeningLoop()
        return START_STICKY
    }

        private fun initKeywordSpotter() {
        val config = KeywordSpotterConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = "kws/encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                    decoder = "kws/decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
                    joiner = "kws/joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
                ),
                tokens = "kws/tokens.txt",
                numThreads = 2,
                provider = "cpu"
            ),
            keywordsFile = "kws/keywords.txt",
            keywordsScore = 2.5f,
            keywordsThreshold = 0.08f
        )
        keywordSpotter = KeywordSpotter(assets, config)
        kwsStream = keywordSpotter.createStream()
    }

    private fun startListeningLoop() {
        if (listeningJob?.isActive == true) return

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "RECORD_AUDIO permission missing. Stopping service.")
            stopSelf()
            return
        }

        val minBufSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val chunkSize = 800 // 50ms chunks
        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBufSize, chunkSize * 4)
        )

        audioRecord?.startRecording()

        listeningJob = serviceScope.launch {
            val shortBuffer = ShortArray(chunkSize)
            val floatBuffer = FloatArray(chunkSize)

            while (isActive) {
                val readCount = audioRecord?.read(shortBuffer, 0, chunkSize) ?: break
                if (readCount <= 0) continue

                for (i in 0 until readCount) {
                    val raw = shortBuffer[i] / 32768.0f
                    // Boost quiet mic input for reliable wake-word detection
                    val boosted = (raw * 2.0f).coerceIn(-1.0f, 1.0f)
                    floatBuffer[i] = boosted
                    ringBuffer[ringWritePos] = raw
                    ringWritePos = (ringWritePos + 1) % ringBuffer.size
                }

                val stream = kwsStream ?: continue
                stream.acceptWaveform(floatBuffer.copyOf(readCount), SAMPLE_RATE)

                while (keywordSpotter.isReady(stream)) {
                    keywordSpotter.decode(stream)
                }

                val detectedKeyword = keywordSpotter.getResult(stream).keyword
                if (detectedKeyword.isNotEmpty()) {
                    keywordSpotter.reset(stream)
                    handleWakeWordDetected(detectedKeyword)
                }
            }
        }
    }


    private suspend fun handleWakeWordDetected(keyword: String) {
        if (!voiceprintManager.isEnrolled()) {
            AssistantStateStore.setStatus("Wake word heard, but no voiceprint enrolled.")
            return
        }

        val recentAudio = getOrderedRingBufferSnapshot()
        val verification = voiceprintManager.verifySpeaker(
            recentAudio,
            threshold = VoiceprintManager.DEFAULT_THRESHOLD
        )

        // Release mic immediately
        audioRecord?.stop()
        delay(50)

        try {
            if (!verification.isVerified) {
                AssistantStateStore.addLog(
                    transcript = "Wake word ($keyword)",
                    resultMessage = "Blocked unauthorized voice",
                    success = false,
                    similarityScore = verification.similarityScore
                )
                voiceFeedbackManager.speakAndWait("Voice not recognized.", timeoutMs = 2000L)
                return
            }

            // Instant 90ms chime instead of slow TTS "Yes?"
            voiceFeedbackManager.playReadyBeep()
            delay(80)

            val transcript = commandRecognizer.listenOnce()
            if (!transcript.isNullOrBlank()) {
                val result = commandExecutor.handleTranscript(transcript)
                AssistantStateStore.addLog(
                    transcript = transcript,
                    resultMessage = result.message,
                    success = result.success,
                    similarityScore = verification.similarityScore
                )
                if (!result.message.startsWith("Calling ")) {
                    voiceFeedbackManager.speakAndWait(result.message)
                }
            } else {
                AssistantStateStore.addLog(
                    transcript = "(No speech detected)",
                    resultMessage = "Timed out waiting for command",
                    success = false,
                    similarityScore = verification.similarityScore
                )
            }
        } finally {
            ringBuffer.fill(0f)
            ringWritePos = 0
            kwsStream?.let { keywordSpotter.reset(it) }
            audioRecord?.startRecording()
            AssistantStateStore.setStatus("Listening for wake word...")
        }
    }

    private fun getOrderedRingBufferSnapshot(): FloatArray {
        val ordered = FloatArray(ringBuffer.size)
        val firstPartLen = ringBuffer.size - ringWritePos
        System.arraycopy(ringBuffer, ringWritePos, ordered, 0, firstPartLen)
        System.arraycopy(ringBuffer, 0, ordered, firstPartLen, ringWritePos)
        return ordered
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Voice Assistant Listener",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the wake-word and voiceprint verifier active"
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(statusText: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Personal Assistant Active")
            .setContentText(statusText)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        AssistantStateStore.setServiceRunning(false, "Assistant stopped")
        listeningJob?.cancel()
        serviceScope.cancel()
        audioRecord?.stop()
        audioRecord?.release()
        kwsStream?.release()
        if (::keywordSpotter.isInitialized) keywordSpotter.release()
        if (::voiceprintManager.isInitialized) voiceprintManager.release()
        if (::voiceFeedbackManager.isInitialized) voiceFeedbackManager.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
