package com.yourapp.assistant.voice

import android.content.Context
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.sqrt

data class VerificationResult(
    val isVerified: Boolean,
    val similarityScore: Float
)

class VoiceprintManager(private val context: Context) {

    companion object {
        const val DEFAULT_THRESHOLD = 0.48f
    }

    private val voiceprintFile = File(context.filesDir, "owner_voiceprint.bin")
    private var ownerEmbedding: FloatArray? = null

    private val extractor: SpeakerEmbeddingExtractor by lazy {
        val config = SpeakerEmbeddingExtractorConfig(
            model = "speaker/wespeaker_en_voxceleb_resnet34_LM.onnx",
            numThreads = 2,
            debug = false,
            provider = "cpu"
        )
        SpeakerEmbeddingExtractor(context.assets, config)
    }

    init {
        ownerEmbedding = loadVoiceprint()
    }

    fun isEnrolled(): Boolean = ownerEmbedding != null

    fun extractEmbedding(samples: FloatArray, sampleRate: Int = 16000): FloatArray? {
        val voiced = trimSilence(samples, sampleRate)
        val stream = extractor.createStream()
        stream.acceptWaveform(voiced, sampleRate)
        stream.inputFinished()

        if (!extractor.isReady(stream)) {
            stream.release()
            return null
        }

        val embedding = extractor.compute(stream)
        stream.release()
        return l2Normalize(embedding)
    }

    fun enrollOwner(audioClips: List<FloatArray>, sampleRate: Int = 16000): Boolean {
        val embeddings = audioClips.mapNotNull { extractEmbedding(it, sampleRate) }
        if (embeddings.isEmpty()) return false

        val dim = embeddings.first().size
        val averaged = FloatArray(dim)

        for (emb in embeddings) {
            for (i in 0 until dim) {
                averaged[i] += emb[i]
            }
        }
        for (i in 0 until dim) {
            averaged[i] /= embeddings.size
        }

        val normalized = l2Normalize(averaged)
        ownerEmbedding = normalized
        saveVoiceprint(normalized)
        return true
    }

    fun verifySpeaker(
        samples: FloatArray,
        sampleRate: Int = 16000,
        threshold: Float = DEFAULT_THRESHOLD
    ): VerificationResult {
        val target = ownerEmbedding ?: return VerificationResult(false, 0f)
        val candidate = extractEmbedding(samples, sampleRate)
            ?: return VerificationResult(false, 0f)

        val score = cosineSimilarity(target, candidate)
        return VerificationResult(isVerified = score >= threshold, similarityScore = score)
    }

    /**
     * Strips leading/trailing room silence so short wake words aren't diluted by empty audio.
     */
    private fun trimSilence(samples: FloatArray, sampleRate: Int): FloatArray {
        val frameSize = sampleRate / 50 // 20ms frames (320 samples)
        if (samples.size < frameSize * 5) return samples

        val frameCount = samples.size / frameSize
        val rmsValues = FloatArray(frameCount)
        var maxRms = 0f

        for (f in 0 until frameCount) {
            val start = f * frameSize
            var sumSq = 0f
            for (i in start until start + frameSize) {
                val s = samples[i]
                sumSq += s * s
            }
            val rms = sqrt(sumSq / frameSize)
            rmsValues[f] = rms
            if (rms > maxRms) maxRms = rms
        }

        // Dynamic speech threshold (12% of peak energy, floor 0.012f)
        val energyCutoff = maxOf(0.012f, maxRms * 0.12f)
        var firstVoiced = -1
        var lastVoiced = -1

        for (f in 0 until frameCount) {
            if (rmsValues[f] >= energyCutoff) {
                if (firstVoiced == -1) firstVoiced = f
                lastVoiced = f
            }
        }

        if (firstVoiced == -1 || lastVoiced <= firstVoiced) return samples

        // Keep 100ms padding on both sides for natural consonant edges
        val padFrames = 5
        val startSample = maxOf(0, (firstVoiced - padFrames) * frameSize)
        val endSample = minOf(samples.size, (lastVoiced + padFrames + 1) * frameSize)

        // Ensure at least 0.35s of audio remains for WeSpeaker
        return if (endSample - startSample >= (sampleRate * 35) / 100) {
            samples.copyOfRange(startSample, endSample)
        } else {
            samples
        }
    }

    private fun l2Normalize(vector: FloatArray): FloatArray {
        var sumSq = 0f
        for (v in vector) sumSq += v * v
        val norm = sqrt(sumSq).coerceAtLeast(1e-12f)
        return FloatArray(vector.size) { i -> vector[i] / norm }
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var dot = 0f
        for (i in a.indices) dot += a[i] * b[i]
        return dot
    }

    private fun saveVoiceprint(embedding: FloatArray) {
        DataOutputStream(voiceprintFile.outputStream().buffered()).use { out ->
            out.writeInt(embedding.size)
            for (v in embedding) out.writeFloat(v)
        }
    }

    private fun loadVoiceprint(): FloatArray? {
        if (!voiceprintFile.exists()) return null
        return try {
            DataInputStream(voiceprintFile.inputStream().buffered()).use { input ->
                val size = input.readInt()
                FloatArray(size) { input.readFloat() }
            }
        } catch (e: Exception) {
            null
        }
    }

    fun release() {
        extractor.release()
    }
}
