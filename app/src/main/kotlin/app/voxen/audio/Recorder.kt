package app.voxen.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/** Records a fixed-length voice sample at 16 kHz mono. */
object Recorder {

    const val RATE = 16000

    /**
     * Records [seconds] of audio, reporting (level 0..1, milliseconds recorded)
     * as it goes. Throws if the coroutine is cancelled.
     */
    @SuppressLint("MissingPermission") // callers check RECORD_AUDIO first
    suspend fun record(
        seconds: Int,
        onLevel: (Float, Int) -> Unit = { _, _ -> },
    ): FloatArray {
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val bufSize = maxOf(minBuf, RATE) // 1 second buffer
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize,
        )
        record.startRecording()
        try {
            val target = RATE * seconds
            val collected = ArrayList<FloatArray>()
            var total = 0
            val buf = ShortArray(2048)
            while (total < target) {
                val n = record.read(buf, 0, buf.size)
                if (n <= 0) continue
                val floats = FloatArray(n)
                var energy = 0.0
                for (i in 0 until n) {
                    val v = buf[i] / 32768f
                    floats[i] = v
                    energy += v.toDouble() * v
                }
                collected.add(floats)
                total += n
                onLevel((sqrt(energy / n)).toFloat().coerceIn(0f, 1f), total * 1000 / RATE)
                coroutineContext.ensureActiveCompat()
            }
            val out = FloatArray(target)
            var idx = 0
            for (c in collected) {
                for (v in c) { if (idx < out.size) out[idx++] = v }
            }
            return out
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }

    private fun kotlin.coroutines.CoroutineContext.ensureActiveCompat() {
        val job = this[kotlinx.coroutines.Job]
        if (job != null && !job.isActive) throw kotlinx.coroutines.CancellationException("Recording cancelled")
    }
}
