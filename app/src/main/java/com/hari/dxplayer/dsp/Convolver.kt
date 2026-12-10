package com.hari.dxplayer.dsp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** A true-stereo impulse response: paths are L→L, L→R, R→L, R→R. */
class ImpulseResponse(val sampleRate: Int, val paths: Array<FloatArray>) {

    /** The same response at another sample rate (windowed-sinc, level preserved). */
    fun at(rate: Int): ImpulseResponse {
        if (rate == sampleRate) return this
        val step = sampleRate.toDouble() / rate
        val cutoff = min(1.0, rate.toDouble() / sampleRate)
        val half = 32
        val out = Array(4) { p ->
            val src = paths[p]
            FloatArray((src.size / step).toInt()) { n ->
                val t = n * step
                val first = maxOf(0, t.toInt() - half + 1)
                val last = min(src.size - 1, t.toInt() + half)
                var sum = 0.0
                for (k in first..last) {
                    val d = t - k
                    val x = PI * d * cutoff
                    val sinc = if (d == 0.0) 1.0 else sin(x) / x
                    sum += src[k] * sinc * cutoff * (0.5 + 0.5 * cos(PI * d / half))
                }
                (sum * step).toFloat()
            }
        }
        return ImpulseResponse(rate, out)
    }

    companion object {
        /** Reads a 4-channel WAV (32-bit float or 16-bit PCM). Throws with a readable reason. */
        fun parseWav(bytes: ByteArray): ImpulseResponse {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(bytes.size > 44 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") { "Not a WAV file" }
            var pos = 12
            var format = 0
            var channels = 0
            var rate = 0
            var bits = 0
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4)
                val size = b.getInt(pos + 4)
                val body = pos + 8
                require(size >= 0 && size <= bytes.size - body) { "The WAV file is cut off" }
                if (id == "fmt ") {
                    format = b.getShort(body).toInt() and 0xFFFF
                    channels = b.getShort(body + 2).toInt()
                    rate = b.getInt(body + 4)
                    bits = b.getShort(body + 14).toInt()
                    if (format == 0xFFFE) format = b.getShort(body + 24).toInt() and 0xFFFF
                } else if (id == "data") {
                    require(channels == 4) { "Needs a 4-channel file, this one has $channels" }
                    val float = format == 3 && bits == 32
                    require(float || (format == 1 && bits == 16)) { "Needs 32-bit float or 16-bit PCM" }
                    val frames = size / (channels * bits / 8)
                    require(frames in 1..262144 && rate in 8000..384000) { "Unexpected length or sample rate" }
                    val paths = Array(4) { FloatArray(frames) }
                    var at = body
                    for (n in 0 until frames) for (c in 0 until 4) {
                        paths[c][n] = if (float) b.getFloat(at) else b.getShort(at) / 32768f
                        at += bits / 8
                    }
                    return ImpulseResponse(rate, paths)
                }
                pos = body + size + (size and 1)
            }
            throw IllegalArgumentException("No audio in the WAV file")
        }
    }
}

/**
 * Uniformly partitioned overlap-save FFT convolution. Feed one stereo frame at
 * a time; the output runs [BLOCK] samples behind the input.
 */
class TrueStereoConvolver(ir: ImpulseResponse) {
    private val parts = (ir.paths[0].size + BLOCK - 1) / BLOCK
    private val cosT = DoubleArray(N / 2) { cos(-2 * PI * it / N) }
    private val sinT = DoubleArray(N / 2) { sin(-2 * PI * it / N) }

    // Filter spectra [path][partition], and the history of input spectra [channel][partition].
    private val hRe = Array(4) { Array(parts) { DoubleArray(N) } }
    private val hIm = Array(4) { Array(parts) { DoubleArray(N) } }
    private val xRe = Array(2) { Array(parts) { DoubleArray(N) } }
    private val xIm = Array(2) { Array(parts) { DoubleArray(N) } }
    private val input = Array(2) { DoubleArray(N) }
    private val output = Array(2) { DoubleArray(BLOCK) }
    private val yRe = DoubleArray(N)
    private val yIm = DoubleArray(N)
    private var fill = 0
    private var head = 0

    var left = 0.0
        private set
    var right = 0.0
        private set

    init {
        for (p in 0 until 4) for (k in 0 until parts) {
            val src = ir.paths[p]
            for (n in 0 until min(BLOCK, src.size - k * BLOCK)) hRe[p][k][n] = src[k * BLOCK + n].toDouble()
            fft(hRe[p][k], hIm[p][k], false)
        }
    }

    fun process(l: Double, r: Double) {
        left = output[0][fill]
        right = output[1][fill]
        input[0][BLOCK + fill] = l
        input[1][BLOCK + fill] = r
        if (++fill == BLOCK) {
            block()
            fill = 0
        }
    }

    private fun block() {
        head = (head + parts - 1) % parts
        for (c in 0 until 2) {
            input[c].copyInto(xRe[c][head])
            xIm[c][head].fill(0.0)
            fft(xRe[c][head], xIm[c][head], false)
            input[c].copyInto(input[c], 0, BLOCK, N)
        }
        for (ear in 0 until 2) {
            yRe.fill(0.0)
            yIm.fill(0.0)
            for (c in 0 until 2) {
                val path = c * 2 + ear
                for (k in 0 until parts) {
                    val j = (head + k) % parts
                    val ar = xRe[c][j]
                    val ai = xIm[c][j]
                    val br = hRe[path][k]
                    val bi = hIm[path][k]
                    for (i in 0..BLOCK) {
                        yRe[i] += ar[i] * br[i] - ai[i] * bi[i]
                        yIm[i] += ar[i] * bi[i] + ai[i] * br[i]
                    }
                }
            }
            // Real audio: the upper half of the spectrum mirrors the lower half.
            for (i in 1 until BLOCK) {
                yRe[N - i] = yRe[i]
                yIm[N - i] = -yIm[i]
            }
            fft(yRe, yIm, true)
            yRe.copyInto(output[ear], 0, BLOCK, N)
        }
    }

    fun reset() {
        for (c in 0 until 2) {
            input[c].fill(0.0)
            output[c].fill(0.0)
            xRe[c].forEach { it.fill(0.0) }
            xIm[c].forEach { it.fill(0.0) }
        }
        fill = 0
        head = 0
    }

    private fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        var j = 0
        for (i in 1 until N) {
            var bit = N shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= N) {
            val stride = N / len
            for (start in 0 until N step len) {
                for (k in 0 until len / 2) {
                    val wr = cosT[k * stride]
                    val wi = if (inverse) -sinT[k * stride] else sinT[k * stride]
                    val a = start + k
                    val b = a + len / 2
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                }
            }
            len = len shl 1
        }
        if (inverse) for (i in 0 until N) {
            re[i] /= N.toDouble()
            im[i] /= N.toDouble()
        }
    }

    companion object {
        const val BLOCK = 1024
        private const val N = BLOCK * 2
    }
}
