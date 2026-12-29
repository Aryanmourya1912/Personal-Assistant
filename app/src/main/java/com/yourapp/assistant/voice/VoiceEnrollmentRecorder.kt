package com.yourapp.assistant.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object VoiceEnrollmentRecorder {

    @SuppressLint("MissingPermission")
    suspend fun recordSample(durationMs: Int = 2500, sampleRate: Int = 16000): FloatArray =
        withContext(Dispatchers.IO) {
            val totalSamples = (sampleRate * durationMs) / 1000
            val shortData = ShortArray(totalSamples)
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, totalSamples * 2)
            )

            recorder.startRecording()
            var offset = 0
            while (offset < totalSamples) {
                val read = recorder.read(shortData, offset, totalSamples - offset)
                if (read > 0) offset += read else break
            }
            recorder.stop()
            recorder.release()

            FloatArray(totalSamples) { i -> shortData[i] / 32768.0f }
        }
}
