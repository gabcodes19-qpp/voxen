package app.voxen.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import app.voxen.data.ModelManager
import java.io.File
import java.nio.FloatBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.min
import kotlinx.coroutines.ensureActive

/** Voice conversion engines, both fully offline via ONNX Runtime. */
enum class EngineId(
    val id: String,
    val label: String,
    val sampleRate: Int,
    val description: String,
) {
    KNN_VC("knnvc", "kNN-VC", 16000, "True zero-shot cloning. Strongest voice match; slower."),
    OPENVOICE("openvoice", "OpenVoice", 22050, "Tone-color transfer. Faster; keeps the original rhythm."),
}

enum class Quality(val suffix: String, val label: String) {
    INT8("_int8", "Balanced (recommended)"),
    FP32("", "High quality (FP32)"),
}

interface VoxenEngine {
    val engine: EngineId

    /**
     * Converts [source] (mono float at [EngineId.sampleRate]) to sound like
     * [reference] (same rate). Reports progress 0..1.
     */
    suspend fun convert(
        source: FloatArray,
        reference: FloatArray,
        k: Int,
        onProgress: (Float) -> Unit,
    ): FloatArray
}

// ---------------------------------------------------------------------------
// kNN-VC — WavLM layer-6 features + k-nearest-neighbour matching + HiFi-GAN
// Port of TigreGotico/voiceclonnx engines/knnvc.py (Apache-2.0), which follows
// bshall/knn-vc (MIT).
// ---------------------------------------------------------------------------

class KnnVcEngine(private val context: Context, private val quality: Quality) : VoxenEngine {

    override val engine = EngineId.KNN_VC

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var wavlm: OrtSession? = null
    private var hifigan: OrtSession? = null

    private fun session(model: String): OrtSession {
        val path: File = ModelManager.file(context, engine, quality, model)
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setInterOpNumThreads(1)
        }
        return env.createSession(path.absolutePath, opts)
    }

    @Synchronized
    private fun ensureSessions() {
        if (wavlm == null) wavlm = session("wavlm_layer6${quality.suffix}.onnx")
        if (hifigan == null) hifigan = session("hifigan_knnvc${quality.suffix}.onnx")
    }

    fun close() {
        wavlm?.close(); wavlm = null
        hifigan?.close(); hifigan = null
    }

    /** WavLM features for a chunk: returns (frames, flat features frames*1024). */
    private fun encode(audio: FloatArray): Pair<Int, FloatArray> {
        val s = wavlm ?: error("WavLM session not loaded")
        val input = FloatArray(audio.size) { audio[it] }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1L, audio.size.toLong())).use { t ->
            s.run(mapOf("input_values" to t)).use { results ->
                val out = results.firstOrNull()?.value as? OnnxTensor ?: error("WavLM returned no output")
                val shape = out.info.shape // (1, frames, 1024)
                val frames = shape[1].toInt()
                val buf = out.floatBuffer
                val flat = FloatArray(frames * 1024)
                buf.get(flat)
                return frames to flat
            }
        }
    }

    /** k-nearest-neighbour matching: each source frame ← mean of k nearest reference frames (L2). */
    private fun knnMatch(src: FloatArray, srcFrames: Int, ref: FloatArray, refFrames: Int, k: Int): FloatArray {
        val dim = 1024
        val out = FloatArray(srcFrames * dim)
        val kEff = min(k, refFrames)
        val refSq = FloatArray(refFrames)
        for (r in 0 until refFrames) {
            var s = 0f
            val base = r * dim
            for (d in 0 until dim) { val v = ref[base + d]; s += v * v }
            refSq[r] = s
        }
        val bestDist = FloatArray(kEff)
        val bestIdx = IntArray(kEff)
        for (f in 0 until srcFrames) {
            val base = f * dim
            var srcSq = 0f
            for (d in 0 until dim) { val v = src[base + d]; srcSq += v * v }
            var count = 0
            for (r in 0 until refFrames) {
                var dot = 0f
                val rb = r * dim
                for (d in 0 until dim) dot += src[base + d] * ref[rb + d]
                val dist = srcSq + refSq[r] - 2f * dot
                if (count < kEff) {
                    // insertion into sorted (ascending) list
                    var pos = count
                    while (pos > 0 && bestDist[pos - 1] > dist) {
                        bestDist[pos] = bestDist[pos - 1]; bestIdx[pos] = bestIdx[pos - 1]; pos--
                    }
                    bestDist[pos] = dist; bestIdx[pos] = r
                    count++
                } else if (dist < bestDist[kEff - 1]) {
                    var pos = kEff - 1
                    while (pos > 0 && bestDist[pos - 1] > dist) {
                        bestDist[pos] = bestDist[pos - 1]; bestIdx[pos] = bestIdx[pos - 1]; pos--
                    }
                    bestDist[pos] = dist; bestIdx[pos] = r
                }
            }
            val ob = f * dim
            java.util.Arrays.fill(out, ob, ob + dim, 0f)
            for (i in 0 until kEff) {
                val rb = bestIdx[i] * dim
                for (d in 0 until dim) out[ob + d] += ref[rb + d] / kEff
            }
        }
        return out
    }

    override suspend fun convert(
        source: FloatArray,
        reference: FloatArray,
        k: Int,
        onProgress: (Float) -> Unit,
    ): FloatArray {
        ensureSessions()
        coroutineContext.ensureActive()

        // Reference voice bank (a 10 s profile is ~500 frames) in one pass.
        val (_, refFeats) = encode(reference)

        // Source features in 20 s windows (WavLM attention is O(n²) — chunk it).
        val window = 16000 * 20
        val overlap = 1600 // 0.1 s → drop the last 5 frames of each non-final window
        val matchedWindows = ArrayList<Pair<Int, FloatArray>>() // frames to flat features
        var totalFrames = 0
        var start = 0
        while (start < source.size) {
            coroutineContext.ensureActive()
            val end = min(source.size, start + window)
            val (frames, feats) = encode(source.copyOfRange(start, end))
            val keep = if (end >= source.size) frames else maxOf(0, frames - overlap / 320 - 1)
            if (keep > 0) {
                matchedWindows.add(keep to feats)
                totalFrames += keep
            }
            start = end
            onProgress(0.65f * start / source.size)
        }

        // Match each window against the voice bank.
        val matched = FloatArray(totalFrames * 1024)
        var written = 0
        for ((frames, feats) in matchedWindows) {
            coroutineContext.ensureActive()
            val m = knnMatch(feats, frames, refFeats, refFeats.size / 1024, k)
            System.arraycopy(m, 0, matched, written * 1024, frames * 1024)
            written += frames
            onProgress(0.65f + 0.15f * written / totalFrames)
        }

        // Vocoding in ~800-frame chunks with a small waveform crossfade.
        return vocode(matched, written, onProgress)
    }

    private fun vocode(matched: FloatArray, frames: Int, onProgress: (Float) -> Unit): FloatArray {
        val s = hifigan ?: error("HiFi-GAN session not loaded")
        val chunkFrames = 800
        val overlapFrames = 8
        val pieces = ArrayList<FloatArray>()
        var chunkStart = 0
        while (chunkStart < frames) {
            val n = min(chunkFrames, frames - chunkStart)
            val input = FloatArray(1024 * n)
            for (ch in 0 until 1024) {
                val cb = ch * n
                for (j in 0 until n) input[cb + j] = matched[(chunkStart + j) * 1024 + ch]
            }
            OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1L, 1024L, n.toLong())).use { t ->
                s.run(mapOf("features" to t)).use { results ->
                    val out = results.firstOrNull()?.value as? OnnxTensor ?: error("HiFi-GAN returned no output")
                    val shape = out.info.shape // (1, 1, samples)
                    val len = shape[2].toInt()
                    val wav = FloatArray(len)
                    out.floatBuffer.get(wav)
                    pieces.add(wav)
                }
            }
            chunkStart += n - if (chunkStart + n < frames) overlapFrames else 0
            onProgress(0.8f + 0.2f * chunkStart / frames)
        }
        return crossfade(pieces, overlapFrames)
    }

    private fun crossfade(pieces: List<FloatArray>, overlapFrames: Int): FloatArray {
        if (pieces.isEmpty()) return FloatArray(0)
        if (pieces.size == 1) return pieces[0]
        // Infer samples-per-frame from the first two pieces.
        val spf = ((pieces[0].size.toFloat()) / 800f).toInt().coerceAtLeast(1)
        val ov = (overlapFrames * spf).coerceAtMost(pieces[0].size / 2)
        var total = pieces[0].size
        for (i in 1 until pieces.size) total += pieces[i].size - ov
        val out = FloatArray(total)
        var pos = 0
        pieces.forEachIndexed { i, piece ->
            if (i == 0) {
                System.arraycopy(piece, 0, out, 0, piece.size)
                pos = piece.size
            } else {
                val copy = piece.size - ov
                for (j in 0 until ov) {
                    val w = j.toFloat() / ov
                    out[pos - ov + j] = out[pos - ov + j] * (1 - w) + piece[j] * w
                }
                System.arraycopy(piece, ov, out, pos, copy)
                pos += copy
            }
        }
        return out
    }
}

// ---------------------------------------------------------------------------
// OpenVoice v2 — tone-color transfer: reference encoder + VITS converter
// Port of TigreGotico/voiceclonnx engines/openvoice.py (Apache-2.0), following
// myshell-ai/OpenVoice (MIT).
// ---------------------------------------------------------------------------

class OpenVoiceEngine(private val context: Context, private val quality: Quality) : VoxenEngine {

    override val engine = EngineId.OPENVOICE

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var refEnc: OrtSession? = null
    private var converter: OrtSession? = null

    @Synchronized
    private fun ensureSessions() {
        if (refEnc == null) refEnc = session("tone_ref_encoder${quality.suffix}.onnx")
        if (converter == null) converter = session("tone_converter${quality.suffix}.onnx")
    }

    fun close() {
        refEnc?.close(); refEnc = null
        converter?.close(); converter = null
    }

    private fun session(model: String): OrtSession {
        val path: File = ModelManager.file(context, engine, quality, model)
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setInterOpNumThreads(1)
        }
        return env.createSession(path.absolutePath, opts)
    }

    /** 256-dim tone-color embedding: (1, 256) flat. */
    private fun toneEmbedding(spec: OpenVoiceSpec.Spec): FloatArray {
        val s = refEnc ?: error("Reference encoder not loaded")
        OnnxTensor.createTensor(env, FloatBuffer.wrap(spec.flatTx513), longArrayOf(1L, spec.frames.toLong(), 513L)).use { t ->
            s.run(mapOf("spec" to t)).use { results ->
                val out = results.firstOrNull()?.value as? OnnxTensor ?: error("Reference encoder returned no output")
                val shape = out.info.shape // (1, 256)
                val flat = FloatArray(shape[1].toInt())
                out.floatBuffer.get(flat)
                return flat
            }
        }
    }

    private fun convertChunk(spec: OpenVoiceSpec.Spec, frames: Int, srcG: FloatArray, tgtG: FloatArray): FloatArray {
        val s = converter ?: error("Converter not loaded")
        val specInput = FloatArray(513 * frames)
        // spec.byBin is (513, totalFrames) — take the first `frames` frames.
        for (b in 0 until 513) {
            System.arraycopy(spec.byBin, b * spec.frames, specInput, b * frames, frames)
        }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(specInput), longArrayOf(1L, 513L, frames.toLong())).use { tSpec ->
            OnnxTensor.createTensor(env, java.nio.LongBuffer.wrap(longArrayOf(frames.toLong())), longArrayOf(1L)).use { tLen ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(srcG), longArrayOf(1L, 256L, 1L)).use { tSrc ->
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(tgtG), longArrayOf(1L, 256L, 1L)).use { tTgt ->
                        s.run(mapOf(
                            "spec" to tSpec,
                            "spec_lengths" to tLen,
                            "src_g" to tSrc,
                            "tgt_g" to tTgt,
                        )).use { results ->
                            val out = results.firstOrNull()?.value as? OnnxTensor ?: error("Converter returned no output")
                            val shape = out.info.shape // (1, 1, samples)
                            val len = shape[2].toInt()
                            val wav = FloatArray(len)
                            out.floatBuffer.get(wav)
                            return wav
                        }
                    }
                }
            }
        }
    }

    override suspend fun convert(
        source: FloatArray,
        reference: FloatArray,
        k: Int,
        onProgress: (Float) -> Unit,
    ): FloatArray {
        ensureSessions()
        coroutineContext.ensureActive()

        // Tone colors: reference once; source per chunk (stable, but cheap to recompute).
        val refSpec = OpenVoiceSpec.compute(reference)
        val tgtG = toneEmbedding(refSpec)

        // Process the source in ~10 s chunks to bound decoder memory.
        val chunkSamples = EngineId.OPENVOICE.sampleRate * 10
        val crossfadeSamples = 5512 // ~0.25 s
        val pieces = ArrayList<FloatArray>()
        var start = 0
        var done = 0
        val total = if (source.size <= chunkSamples) 1 else (source.size + chunkSamples - 1) / chunkSamples
        while (start < source.size) {
            coroutineContext.ensureActive()
            val end = min(source.size, start + chunkSamples)
            val spec = OpenVoiceSpec.compute(source.copyOfRange(start, end))
            val srcG = toneEmbedding(spec)
            pieces.add(convertChunk(spec, spec.frames, srcG, tgtG))
            done++
            onProgress(done.toFloat() / total)
            start = end
        }
        // Waveform crossfade between chunks.
        if (pieces.size == 1) return pieces[0]
        var total2 = pieces[0].size
        for (i in 1 until pieces.size) total2 += pieces[i].size - crossfadeSamples
        val out = FloatArray(total2)
        var pos = 0
        pieces.forEachIndexed { i, piece ->
            if (i == 0) {
                System.arraycopy(piece, 0, out, 0, piece.size)
                pos = piece.size
            } else {
                val ov = crossfadeSamples.coerceAtMost(piece.size / 2)
                val copy = piece.size - ov
                for (j in 0 until ov) {
                    val w = j.toFloat() / ov
                    out[pos - ov + j] = out[pos - ov + j] * (1 - w) + piece[j] * w
                }
                System.arraycopy(piece, ov, out, pos, copy)
                pos += copy
            }
        }
        return out
    }
}
