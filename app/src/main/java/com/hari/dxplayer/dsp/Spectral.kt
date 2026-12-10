package com.hari.dxplayer.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Hiss removal, high-frequency restore and the instrument mix, working live on
 * short overlapping slices of the spectrum. This is signal processing, not a
 * trained model: the instrument mix estimates what is percussion (sudden,
 * wide-band), vocals (steady and centred), bass (low) and everything else.
 *
 * Output is delayed by [latency] samples.
 */
class SpectralProcessor(private val sampleRate: Int) {
    private val n = if (sampleRate > 50000) 4096 else 2048
    private val hop = n / 4
    private val bins = n / 2 + 1
    val latency = n

    /** 0 off, 1..3 */
    var hiss = 0
    /** 0 off, 1..3 */
    var restore = 0
    /** Linear gains for the instrument mix; 1 = unchanged. */
    var vocals = 1.0
    var drums = 1.0
    var bass = 1.0
    var other = 1.0

    var left = 0.0
        private set
    var right = 0.0
        private set

    private val window = DoubleArray(n) { sqrt(0.5 - 0.5 * cos(2 * PI * it / n)) }
    private val cosT = DoubleArray(n / 2) { cos(-2 * PI * it / n) }
    private val sinT = DoubleArray(n / 2) { sin(-2 * PI * it / n) }
    private val reversed = IntArray(n).also { r ->
        val bitsN = Integer.numberOfTrailingZeros(n)
        for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bitsN)
    }

    private val inL = DoubleArray(n)
    private val inR = DoubleArray(n)
    private val olaL = DoubleArray(n)
    private val olaR = DoubleArray(n)
    private val re = DoubleArray(n)
    private val im = DoubleArray(n)
    private var fill = 0

    // Spectrum of the current slice, per channel.
    private val lr = DoubleArray(bins)
    private val li = DoubleArray(bins)
    private val rr = DoubleArray(bins)
    private val ri = DoubleArray(bins)

    // Hiss: smoothed power and the quietest it has been over the last ~2 seconds.
    private val smooth = DoubleArray(bins)
    private val blockMin = Array(BLOCKS) { DoubleArray(bins) { Double.MAX_VALUE } }
    private val noise = DoubleArray(bins)
    private val hissGain = DoubleArray(bins) { 1.0 }
    private val framesPerBlock = max(1, (sampleRate * 0.25 / hop).toInt())
    private var blockFrame = 0
    private var block = 0
    /** The loudest a bin can be and still be called hiss (about -45 dBFS white noise). */
    private val hissCeiling = n * 3.2e-5

    // Restore: how often each bin has had anything in it, used to find where a lossy file stops.
    private val heard = IntArray(bins)
    private var cutoff = 0
    private var cutoffFrame = 0
    private var level = 0.0

    // Instrument mix: the last few magnitude slices, to tell steady from sudden.
    private val history = Array(TIME) { DoubleArray(bins) }
    private var historyAt = 0
    private val mag = DoubleArray(bins)
    private val sorted = DoubleArray(max(TIME, FREQ))

    /** Frequency (Hz) above which the current track has nothing, or 0 if it is full range. */
    val cutoffHz: Double get() = cutoff.toDouble() * sampleRate / n

    fun process(l: Double, r: Double) {
        left = olaL[fill]
        right = olaR[fill]
        inL[n - hop + fill] = l
        inR[n - hop + fill] = r
        if (++fill == hop) {
            frame()
            fill = 0
        }
    }

    fun reset() {
        inL.fill(0.0); inR.fill(0.0); olaL.fill(0.0); olaR.fill(0.0)
        smooth.fill(0.0); noise.fill(0.0); hissGain.fill(1.0)
        blockMin.forEach { it.fill(Double.MAX_VALUE) }
        heard.fill(0)
        history.forEach { it.fill(0.0) }
        fill = 0; blockFrame = 0; block = 0; historyAt = 0; cutoff = 0; cutoffFrame = 0; level = 0.0
    }

    private fun frame() {
        for (i in 0 until n) {
            re[i] = inL[i] * window[i]
            im[i] = inR[i] * window[i]
        }
        inL.copyInto(inL, 0, hop, n)
        inR.copyInto(inR, 0, hop, n)
        fft(false)
        // One complex transform carried both channels; separate them again.
        for (k in 0 until bins) {
            val m = (n - k) % n
            lr[k] = 0.5 * (re[k] + re[m])
            li[k] = 0.5 * (im[k] - im[m])
            rr[k] = 0.5 * (im[k] + im[m])
            ri[k] = 0.5 * (re[m] - re[k])
        }
        if (restore > 0) findCutoff()
        if (hiss > 0) removeHiss()
        if (vocals != 1.0 || drums != 1.0 || bass != 1.0 || other != 1.0) mix()
        if (restore > 0) restoreHighs()
        for (k in 0 until bins) {
            val m = (n - k) % n
            re[k] = lr[k] - ri[k]
            im[k] = li[k] + rr[k]
            if (m != k) {
                re[m] = lr[k] + ri[k]
                im[m] = rr[k] - li[k]
            }
        }
        fft(true)
        olaL.copyInto(olaL, 0, hop, n)
        olaR.copyInto(olaR, 0, hop, n)
        olaL.fill(0.0, n - hop, n)
        olaR.fill(0.0, n - hop, n)
        for (i in 0 until n) {
            // Overlapping sine windows add up to 2.
            olaL[i] += re[i] * window[i] * 0.5
            olaR[i] += im[i] * window[i] * 0.5
        }
    }

    private fun hz(k: Int) = k.toDouble() * sampleRate / n

    private fun ramp(f: Double, from: Double, to: Double) = ((f - from) / (to - from)).coerceIn(0.0, 1.0)

    private fun removeHiss() {
        var energy = 0.0
        for (k in 0 until bins) energy += lr[k] * lr[k] + li[k] * li[k] + rr[k] * rr[k] + ri[k] * ri[k]
        val silent = energy < 1e-9 // digital silence would teach it that the noise is zero
        val floor = when (hiss) { 1 -> 0.5; 2 -> 0.3; else -> 0.16 }
        val strength = 1.5 + hiss * 0.5
        for (k in 0 until bins) {
            val p = lr[k] * lr[k] + li[k] * li[k] + rr[k] * rr[k] + ri[k] * ri[k]
            smooth[k] = 0.8 * smooth[k] + 0.2 * p
            if (!silent && smooth[k] < blockMin[block][k]) blockMin[block][k] = smooth[k]
            var least = Double.MAX_VALUE
            for (b in 0 until BLOCKS) least = min(least, blockMin[b][k])
            noise[k] = if (least == Double.MAX_VALUE) 0.0 else min(least * 1.8, hissCeiling)
            val wanted = if (smooth[k] <= 0.0) 1.0 else max(floor, 1.0 - strength * noise[k] / smooth[k])
            // Open quickly for music, close gently so the removal itself is not heard.
            hissGain[k] = if (wanted > hissGain[k]) wanted else 0.6 * hissGain[k] + 0.4 * wanted
            val weight = ramp(hz(k), 1200.0, 3000.0)
            val g = 1.0 - weight * (1.0 - hissGain[k])
            lr[k] *= g; li[k] *= g; rr[k] *= g; ri[k] *= g
        }
        if (++blockFrame == framesPerBlock) {
            blockFrame = 0
            block = (block + 1) % BLOCKS
            blockMin[block].fill(Double.MAX_VALUE)
        }
    }

    private fun findCutoff() {
        var energy = 0.0
        for (k in 0 until bins) {
            val p = lr[k] * lr[k] + li[k] * li[k] + rr[k] * rr[k] + ri[k] * ri[k]
            energy += p
            if (p > n * 6e-8) heard[k]++
        }
        if (energy < 1e-3) return // quiet passages say nothing about the format
        if (++cutoffFrame < framesPerBlock * 4) return
        // A single click reaches every frequency, so ask for a quarter of the slices.
        var top = bins - 1
        while (top > 0 && heard[top] < cutoffFrame / 4) top--
        heard.fill(0)
        cutoffFrame = 0
        // Only treat it as cut off if it stops between 5 and 19.5 kHz.
        val f = hz(top)
        cutoff = if (f > 5000.0 && f < 19500.0) top else 0
    }

    private fun restoreHighs() {
        var energy = 0.0
        for (k in 0 until bins) energy += lr[k] * lr[k] + li[k] * li[k]
        val attack = energy > 1.8 * level && energy > 1e-3
        level = 0.9 * level + 0.1 * energy
        // A little extra snap on sudden sounds, which lossy encoding smears.
        if (attack) {
            val lift = 10.0.pow(restore / 20.0)
            for (k in 0 until bins) {
                val g = 1.0 + (lift - 1.0) * ramp(hz(k), 2000.0, 5000.0)
                lr[k] *= g; li[k] *= g; rr[k] *= g; ri[k] *= g
            }
        }
        val edge = cutoff
        if (edge < 64) return
        // Copy the top quarter of what is there upwards, fading with frequency.
        // Moving by a multiple of 4 bins keeps the phase right from slice to slice.
        val span = (edge / 4) / 4 * 4
        val amount = when (restore) { 1 -> 0.25; 2 -> 0.4; else -> 0.6 }
        for (k in edge + 1 until bins - 1) {
            if (hz(k) > 20000.0) break
            val src = k - ((k - edge - 1) / span + 1) * span
            if (src < 1) break
            val ratio = edge.toDouble() / k
            val g = amount * ratio * ratio
            lr[k] += g * lr[src]; li[k] += g * li[src]
            rr[k] += g * rr[src]; ri[k] += g * ri[src]
        }
    }

    private fun median(count: Int): Double {
        for (i in 1 until count) {
            val v = sorted[i]
            var j = i - 1
            while (j >= 0 && sorted[j] > v) {
                sorted[j + 1] = sorted[j]
                j--
            }
            sorted[j + 1] = v
        }
        return sorted[count / 2]
    }

    private fun mix() {
        val now = history[historyAt]
        for (k in 0 until bins) {
            val mr = lr[k] + rr[k]
            val mi = li[k] + ri[k]
            now[k] = 0.5 * sqrt(mr * mr + mi * mi)
            mag[k] = now[k]
        }
        historyAt = (historyAt + 1) % TIME
        for (k in 0 until bins) {
            // Steady sounds stay put over time; drum hits spread across frequencies.
            for (t in 0 until TIME) sorted[t] = history[t][k]
            val steady = median(TIME)
            var c = 0
            for (j in max(0, k - FREQ / 2)..min(bins - 1, k + FREQ / 2)) sorted[c++] = mag[j]
            val wide = median(c)
            val total = steady * steady + wide * wide
            val percussive = if (total <= 0.0) 0.0 else wide * wide / total

            val f = hz(k)
            val low = 1.0 - ramp(f, 150.0, 260.0)
            val pl = lr[k] * lr[k] + li[k] * li[k]
            val pr = rr[k] * rr[k] + ri[k] * ri[k]
            // 1 when both ears carry the same thing, as a lead vocal usually does.
            val same = if (pl + pr <= 0.0) 0.0 else max(0.0, 2.0 * (lr[k] * rr[k] + li[k] * ri[k]) / (pl + pr))
            val s2 = same * same
            val voice = s2 * s2 * s2 * ramp(f, 150.0, 300.0) * (1.0 - ramp(f, 7000.0, 9000.0))

            val tonal = low * bass + (1.0 - low) * (voice * vocals + (1.0 - voice) * other)
            val g = percussive * drums + (1.0 - percussive) * tonal
            lr[k] *= g; li[k] *= g; rr[k] *= g; ri[k] *= g
        }
    }

    private fun fft(inverse: Boolean) {
        for (i in 0 until n) {
            val j = reversed[i]
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val stride = n / len
            val half = len / 2
            var start = 0
            while (start < n) {
                var a = start
                var t = 0
                while (a < start + half) {
                    val b = a + half
                    val wr = cosT[t]
                    val wi = if (inverse) -sinT[t] else sinT[t]
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                    a++
                    t += stride
                }
                start += len
            }
            len = len shl 1
        }
        if (inverse) for (i in 0 until n) {
            re[i] /= n.toDouble()
            im[i] /= n.toDouble()
        }
    }

    private companion object {
        const val BLOCKS = 8
        const val TIME = 9
        const val FREQ = 17
    }
}
