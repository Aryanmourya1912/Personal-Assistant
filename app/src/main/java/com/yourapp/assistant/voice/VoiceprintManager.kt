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
        val stream = extractor.createStream()
        stream.acceptWaveform(samples, sampleRate)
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
        threshold: Float = 0.65f
    ): VerificationResult {
        val target = ownerEmbedding ?: return VerificationResult(false, 0f)
        val candidate = extractEmbedding(samples, sampleRate)
            ?: return VerificationResult(false, 0f)

        val score = cosineSimilarity(target, candidate)
        return VerificationResult(isVerified = score >= threshold, similarityScore = score)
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
