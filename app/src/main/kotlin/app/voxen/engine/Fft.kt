package app.voxen.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** In-place iterative radix-2 complex FFT. Length must be a power of two. */
object Fft {

    fun transform(re: FloatArray, im: FloatArray) {
        val n = re.size
        // Bit-reversal permutation.
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cwr = 1f
                var cwi = 0f
                val half = len shr 1
                for (k in 0 until half) {
                    val a = i + k
                    val b = a + half
                    val vr = re[b] * cwr - im[b] * cwi
                    val vi = re[b] * cwi + im[b] * cwr
                    re[b] = re[a] - vr
                    im[b] = im[a] - vi
                    re[a] += vr
                    im[a] += vi
                    val nwr = cwr * wr - cwi * wi
                    cwi = cwr * wi + cwi * wr
                    cwr = nwr
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/**
 * Linear magnitude spectrogram for OpenVoice v2, matching the voiceclonnx
 * reference preprocessing (upstream `spectrogram_torch`):
 * reflect-pad by (n_fft - hop) / 2 = 384, Hann window (np.hanning), hop 256,
 * magnitude = sqrt(Re² + Im² + 1e-6), 513 bins.
 */
object OpenVoiceSpec {

    const val N_FFT = 1024
    const val HOP = 256
    const val BINS = N_FFT / 2 + 1 // 513
    private val PAD = (N_FFT - HOP) / 2 // 384
    private val WINDOW = FloatArray(N_FFT) { (0.5 - 0.5 * cos(2.0 * PI * it / (N_FFT - 1))).toFloat() }

    class Spec(val byBin: FloatArray, val byFrame: FloatArray, val frames: Int) {
        /** Layout (1, 513, T): index = bin * T + frame — for the converter. */
        val flat513xT: FloatArray get() = byBin
        /** Layout (1, T, 513): index = frame * 513 + bin — for the reference encoder. */
        val flatTx513: FloatArray get() = byFrame
    }

    fun compute(audio: FloatArray): Spec {
        // Reflect padding (numpy 'reflect': mirror without repeating the edge).
        val padded = FloatArray(audio.size + 2 * PAD)
        for (i in audio.indices) padded[PAD + i] = audio[i]
        for (i in 0 until PAD) {
            val li = PAD - 1 - i
            val ri = PAD + audio.size + i
            val lSrc = (PAD + 1 + i).coerceAtMost(audio.size - 1)
            val rSrc = (audio.size - 2 - i).coerceAtLeast(0)
            if (li >= 0 && lSrc >= 0) padded[li] = audio[lSrc]
            if (ri < padded.size && rSrc >= 0) padded[ri] = audio[rSrc]
        }

        val nFrames = if (padded.size >= N_FFT) 1 + (padded.size - N_FFT) / HOP else 1
        val byBin = FloatArray(BINS * nFrames)
        val byFrame = FloatArray(nFrames * BINS)
        val re = FloatArray(N_FFT)
        val im = FloatArray(N_FFT)
        for (f in 0 until nFrames) {
            val off = f * HOP
            for (i in 0 until N_FFT) {
                re[i] = padded[off + i] * WINDOW[i]
                im[i] = 0f
            }
            Fft.transform(re, im)
            val binBase = f * BINS
            for (b in 0 until BINS) {
                val mag = sqrt(re[b] * re[b] + im[b] * im[b] + 1e-6f)
                byBin[b * nFrames + f] = mag
                byFrame[f * BINS + b] = mag
            }
        }
        return Spec(byBin, byFrame, nFrames)
    }
}
