package app.voxen.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/** Records a fixed-length voice sample at 16 kHz mono. */
object Recorder {

    const val RATE = 16000

    /** Raised with a user-readable message when the microphone misbehaves. */
    class RecordingException(message: String) : Exception(message)

    /**
     * Records [seconds] of audio, reporting (level 0..1, milliseconds recorded)
     * as it goes. Fails fast — with a clear message — if the mic can't open,
     * stops responding, or the coroutine is cancelled.
     */
    @SuppressLint("MissingPermission") // callers check RECORD_AUDIO first
    suspend fun record(
        seconds: Int,
        onLevel: (Float, Int) -> Unit = { _, _ -> },
    ): FloatArray {
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) {
            throw RecordingException("Microphone unavailable on this device")
        }
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, RATE),
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw RecordingException("Couldn't open the microphone. Check that Voxen has mic permission, then try again.")
        }
        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            record.release()
            throw RecordingException("Couldn't start recording — another app may be using the microphone.")
        }
        try {
            val target = RATE * seconds
            val collected = ArrayList<FloatArray>()
            var total = 0
            var badReads = 0
            val buf = ShortArray(2048)
            while (total < target) {
                coroutineContext.ensureActive()
                val n = record.read(buf, 0, buf.size)
                if (n <= 0) {
                    // A few failed reads can happen while the device switches
                    // audio paths; anything more means something is wrong.
                    if (++badReads > 30) {
                        throw RecordingException("The microphone stopped responding. Try again.")
                    }
                    continue
                }
                badReads = 0
                val floats = FloatArray(n)
                var energy = 0.0
                for (i in 0 until n) {
                    val v = buf[i] / 32768f
                    floats[i] = v
                    energy += v.toDouble() * v
                }
                collected.add(floats)
                total += n
                onLevel((sqrt(energy / n) * 4f).toFloat().coerceIn(0f, 1f), total * 1000 / RATE)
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
}
