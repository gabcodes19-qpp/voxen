package app.voxen.audio

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

object AudioIO {

    // ------------------------------------------------------------------
    // WAV I/O (16-bit PCM)
    // ------------------------------------------------------------------

    fun writeWav(file: File, samples: FloatArray, sampleRate: Int) {
        val dataLen = samples.size * 2
        val out = ByteArray(44 + dataLen)
        fun le32(off: Int, v: Int) { out[off] = (v and 0xFF).toByte(); out[off+1] = ((v shr 8) and 0xFF).toByte(); out[off+2] = ((v shr 16) and 0xFF).toByte(); out[off+3] = ((v shr 24) and 0xFF).toByte() }
        fun le16(off: Int, v: Int) { out[off] = (v and 0xFF).toByte(); out[off+1] = ((v shr 8) and 0xFF).toByte() }
        "RIFF".getBytes(out, 0); le32(4, 36 + dataLen); "WAVE".getBytes(out, 8)
        "fmt ".getBytes(out, 12); le32(16, 16); le16(20, 1); le16(22, 1)
        le32(24, sampleRate); le32(28, sampleRate * 2); le16(32, 2); le16(34, 16)
        "data".getBytes(out, 36); le32(40, dataLen)
        for (i in samples.indices) {
            var v = (samples[i] * 32767f).toInt().coerceIn(-32768, 32767)
            out[44 + i * 2] = (v and 0xFF).toByte()
            out[44 + i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        Files.write(file.toPath(), out)
    }

    private fun String.getBytes(out: ByteArray, off: Int) {
        for (i in indices) out[off + i] = this[i].code.toByte()
    }

    /** Reads a PCM WAV (16-bit). Returns samples as floats in [-1, 1] and the sample rate. */
    fun readWav(file: File): Pair<FloatArray, Int> {
        val bytes = Files.readAllBytes(file.toPath())
        var pos = 12 // skip RIFF + size + WAVE
        var sampleRate = 16000
        var channels = 1
        var bits = 16
        var dataStart = -1
        var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = le32(bytes, pos + 4)
            when (id) {
                "fmt " -> {
                    channels = le16(bytes, pos + 10)
                    sampleRate = le32(bytes, pos + 12)
                    bits = le16(bytes, pos + 22)
                }
                "data" -> { dataStart = pos + 8; dataLen = size; }
            }
            pos += 8 + size + (size % 2)
        }
        require(dataStart >= 0 && bits == 16) { "Unsupported WAV file" }
        val frames = dataLen / 2 / channels
        val out = FloatArray(frames)
        for (i in 0 until frames) {
            var acc = 0
            for (c in 0 until channels) {
                val off = dataStart + (i * channels + c) * 2
                acc += le16(bytes, off)
            }
            out[i] = (acc.toFloat() / channels) / 32768f
        }
        return out to sampleRate
    }

    private fun le32(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off+1].toInt() and 0xFF) shl 8) or
            ((b[off+2].toInt() and 0xFF) shl 16) or ((b[off+3].toInt() and 0xFF) shl 24)

    private fun le16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off+1].toInt() and 0xFF) shl 8)

    // ------------------------------------------------------------------
    // Resampling — windowed-sinc, good enough for speech
    // ------------------------------------------------------------------

    fun resample(input: FloatArray, fromRate: Int, toRate: Int): FloatArray {
        if (input.isEmpty() || fromRate == toRate) return input.copyOf()
        val ratio = toRate.toDouble() / fromRate
        val outLen = maxOf(1, kotlin.math.ceil(input.size * ratio).toInt())
        val out = FloatArray(outLen)
        val fc = (0.5 * kotlin.math.min(1.0, toRate.toDouble() / fromRate)) * 0.95
        val taps = 24
        for (i in 0 until outLen) {
            val t = i / ratio
            val i0 = floor(t).toInt()
            var acc = 0.0
            var wsum = 0.0
            for (k in -taps until taps + 1) {
                val idx = i0 + k
                if (idx < 0 || idx >= input.size) continue
                val x = t - idx
                if (kotlin.math.abs(x) < 1e-8) { acc += input[idx]; wsum += 1.0; continue }
                val sinc = sin(2 * PI * fc * x) / (PI * x)
                val w = 0.5 * (1 + cos(PI * x / taps))
                val hw = sinc * w
                acc += input[idx] * hw
                wsum += hw
            }
            out[i] = if (wsum != 0.0) (acc / wsum).toFloat() else 0f
        }
        return out
    }

    fun normalizePeak(samples: FloatArray, target: Float = 0.95f) {
        var peak = 0f
        for (s in samples) { val a = kotlin.math.abs(s); if (a > peak) peak = a }
        if (peak > 1e-4f && peak != target) {
            val g = target / peak
            for (i in samples.indices) samples[i] *= g
        }
        // Guard against NaN/Inf from the networks.
        for (i in samples.indices) if (!samples[i].isFinite()) samples[i] = 0f
    }

    // ------------------------------------------------------------------
    // Media decoding (mp3, m4a, ogg, wav...) → mono float at targetRate
    // ------------------------------------------------------------------

    fun decodeToMono(context: Context, uri: Uri, targetRate: Int): FloatArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        var trackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) { trackIndex = i; format = f; break }
        }
        require(trackIndex >= 0) { "No audio track found" }
        extractor.selectTrack(trackIndex)
        val srcFormat = format!!
        val mime = srcFormat.getString(MediaFormat.KEY_MIME)!!
        var sampleRate = srcFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = srcFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(srcFormat, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        val chunks = ArrayList<ShortArray>()
        var totalFrames = 0L
        var sawEos = false
        while (true) {
            if (!sawEos) {
                val inIdx = codec.dequeueInputBuffer(10_000)
                if (inIdx >= 0) {
                    val buf = codec.getInputBuffer(inIdx)!!
                    val n = extractor.readSampleData(buf, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        sawEos = true
                    } else {
                        codec.queueInputBuffer(inIdx, 0, n, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val outIdx = codec.dequeueOutputBuffer(info, 10_000)
            when {
                outIdx >= 0 -> {
                    val buf = codec.getOutputBuffer(outIdx)!!
                    buf.order(ByteOrder.LITTLE_ENDIAN)
                    val shorts = ShortArray(info.size / 2)
                    buf.asShortBuffer().get(shorts)
                    chunks.add(shorts)
                    totalFrames += shorts.size / channels
                    codec.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f = codec.outputFormat
                    sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
        }
        codec.stop(); codec.release(); extractor.release()

        // Deinterleave to mono.
        val mono = FloatArray(totalFrames.toInt())
        var frame = 0
        for (chunk in chunks) {
            val framesInChunk = chunk.size / channels
            for (f in 0 until framesInChunk) {
                var acc = 0
                for (c in 0 until channels) acc += chunk[f * channels + c].toInt()
                if (frame < mono.size) mono[frame] = (acc / channels) / 32768f
                frame++
            }
        }
        return resample(mono, sampleRate, targetRate)
    }

    // ------------------------------------------------------------------
    // Playback / export / share
    // ------------------------------------------------------------------

    fun playFile(context: Context, file: File): MediaPlayer? = try {
        MediaPlayer().apply {
            setDataSource(file.absolutePath)
            prepare()
            start()
        }
    } catch (e: Exception) { null }

    /** Copies a WAV into Music/Voxen via MediaStore. Returns the content URI. */
    fun saveToMusic(context: Context, file: File, displayName: String): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Voxen")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().copyTo(out) }
            val done = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            return null
        }
    }

    fun shareUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".files", file)

    /** Holds the current preview players so screens can stop them when switching. */
    object Preview {
        private var current: MediaPlayer? = null
        @Synchronized fun stop() { current?.let { runCatching { it.stop(); it.release() } }; current = null }
        @Synchronized fun toggle(context: Context, file: File, onDone: () -> Unit = {}): Boolean {
            if (current != null) { stop(); return false }
            val p = playFile(context, file) ?: return false
            current = p
            p.setOnCompletionListener { stop(); onDone() }
            return true
        }
    }
}
