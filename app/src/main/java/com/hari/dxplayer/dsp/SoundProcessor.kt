package com.hari.dxplayer.dsp

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.tanh

/**
 * Applies the per-IEM PEQ and the sound modes to 16-bit PCM before it reaches
 * the DX270's DAC. With "Direct" on, audio passes through untouched.
 */
@OptIn(UnstableApi::class)
class SoundProcessor : BaseAudioProcessor() {
    private companion object {
        const val MAX_LIVE_RATE = 96000
    }

    private var fs = 44100.0
    private var channels = 2
    private var builtVersion = -1
    private var chain: Array<Biquad> = emptyArray()
    private var preGain = 1.0
    private var widthFactor = 1.0
    private var tubeK = 0.0
    private var tubeBias = 0.0
    private var tubeNorm = 1.0
    private var convolver: TrueStereoConvolver? = null
    private var convolverSource: ImpulseResponse? = null
    private var convolverRate = 0
    private var spectral: SpectralProcessor? = null
    private var smoothing: Array<Biquad> = emptyArray()
    private var dsd = false
    private val shaped = DoubleArray(2)
    private var seed = 0x2545F491
    /** Frames still inside the spectral processor when the track ends. */
    private var tail = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            // Anything other than 16-bit PCM plays untouched instead of failing.
            return AudioProcessor.AudioFormat.NOT_SET
        }
        fs = inputAudioFormat.sampleRate.toDouble()
        channels = inputAudioFormat.channelCount
        builtVersion = -1
        spectral = null
        return inputAudioFormat
    }

    private fun rebuild() {
        val s = SoundSettings
        val list = mutableListOf<Biquad>()
        var boostDb = 0.0
        var presetPreamp = 0.0

        val p = s.preset
        if (s.eqOn && p != null) {
            presetPreamp = p.preampDb
            p.filters.forEach { list += Biquad(it.type, fs, it.fc, it.gainDb, it.q) }
        }
        if (s.rumble > 0) {
            val g = s.rumble * 1.0 // up to +10 dB
            list += Biquad("HP", fs, 16.0, 0.0, 0.71)          // protects the drivers below 16 Hz
            list += Biquad("LSC", fs, 60.0, g, 0.8)
            boostDb += g
        }
        if (s.resonance > 0) {
            val g = s.resonance * 0.8 // up to +8 dB, deep resonant bump
            list += Biquad("PK", fs, 48.0, g, 1.4)
            boostDb = maxOf(boostDb, g) + g * 0.3
        }
        if (s.turntable > 0) {
            list += Biquad("PK", fs, 320.0, s.turntable * 0.35, 0.8) // warmth
            list += Biquad("HSC", fs, 6500.0, -s.turntable * 0.6, 0.7) // softer sibilance
            boostDb += s.turntable * 0.1
        }
        // Tube sound: the style's tone shape, glow (saturation) and stereo width.
        val style = TubeStyles.get(s.tube)
        var styleBoost = 0.0
        for (f in style.filters) {
            list += Biquad(f.type, fs, f.fc, f.gainDb, f.q)
            if (f.gainDb > 0) styleBoost += f.gainDb
        }
        boostDb += styleBoost * 0.7
        tubeK = style.drive
        tubeBias = style.bias
        if (tubeK > 0) {
            val t = tanh(tubeBias)
            tubeNorm = 1.0 / (tubeK * (1 - t * t))
        }
        widthFactor = (0.5 + s.width * 0.1) * style.widthMul

        // Leave headroom for the boosts so loud passages do not clip.
        preGain = 10.0.pow((presetPreamp - min(boostDb, 14.0)) / 20.0)
        chain.forEach { it.reset() }
        chain = list.toTypedArray()
        builtVersion = s.version
        dsd = s.dsd
        smoothing.forEach { it.reset() }
        smoothing = if (dsd) arrayOf(Biquad("HSC", fs, 11000.0, -1.5, 0.7)) else emptyArray()
        updateSpectral()
    }

    private fun updateSpectral() {
        val s = SoundSettings
        // Above 96 kHz the DX270 cannot run this in real time and the audio drops out.
        if (fs > MAX_LIVE_RATE || (s.hiss == 0 && s.restore == 0 && !s.mixing)) {
            spectral = null
            return
        }
        val sp = spectral ?: SpectralProcessor(fs.toInt()).also { spectral = it }
        sp.hiss = s.hiss
        sp.restore = s.restore
        sp.vocals = s.mixGain(s.vocals)
        sp.drums = s.mixGain(s.drums)
        sp.bass = s.mixGain(s.bass)
        sp.other = s.mixGain(s.instruments)
    }

    /** Builds the convolver for this track's sample rate, or drops it when surround is off. */
    private fun updateConvolver() {
        val ir = SoundSettings.impulse.takeIf { SoundSettings.surround && channels >= 2 }
        val rate = fs.toInt()
        if (ir === convolverSource && rate == convolverRate) return
        convolver = ir?.let { TrueStereoConvolver(it.at(rate)) }
        convolverSource = ir
        convolverRate = rate
    }

    private fun saturate(x: Double): Double =
        (tanh(tubeK * x + tubeBias) - tanh(tubeBias)) * tubeNorm

    private fun limit(x: Double): Double {
        val ax = abs(x)
        return if (ax <= 0.9) x else sign(x) * (0.9 + 0.1 * tanh((ax - 0.9) / 0.1))
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val out = replaceOutputBuffer(remaining)
        val s = SoundSettings
        if (s.direct) {
            out.put(input)
            out.flip()
            tail = 0
            return
        }
        if (builtVersion != s.version) {
            rebuild()
            updateConvolver()
        }
        val frameBytes = 2 * channels
        val frames = remaining / frameBytes
        val stereo = channels >= 2
        val sp = spectral
        for (i in 0 until frames) {
            var l = input.getShort() / 32768.0
            var r = if (stereo) input.getShort() / 32768.0 else l
            for (c in 2 until channels) input.getShort()
            if (sp != null) {
                sp.process(l, r)
                l = sp.left
                r = sp.right
            }
            write(out, l, r)
        }
        tail = sp?.latency ?: 0
        input.position(input.limit())
        out.flip()
    }

    /** Surround or EQ and modes, then the final smoothing, for one frame. */
    private fun write(out: ByteBuffer, inL: Double, inR: Double) {
        var l = inL
        var r = inR
        val stereo = channels >= 2
        val conv = convolver
        if (conv != null) {
            // The response already carries its own tone and headroom.
            conv.process(l, r)
            l = conv.left
            r = conv.right
        } else {
            l *= preGain
            r *= preGain
            for (bq in chain) {
                l = bq.process(l, 0)
                r = bq.process(r, 1)
            }
            if (stereo && abs(widthFactor - 1.0) > 0.01) {
                val mid = (l + r) * 0.5
                val side = (l - r) * 0.5 * widthFactor
                l = mid + side
                r = mid - side
            }
            if (tubeK > 0) {
                l = saturate(l)
                r = saturate(r)
            }
        }
        if (dsd) {
            for (bq in smoothing) {
                l = bq.process(l, 0)
                r = bq.process(r, 1)
            }
            // A trace of even-order warmth.
            l += 0.02 * (l * l - 0.1 * abs(l))
            r += 0.02 * (r * r - 0.1 * abs(r))
        }
        out.putShort(quantise(limit(l), 0))
        if (stereo) out.putShort(quantise(limit(r), 1))
        for (c in 2 until channels) out.putShort(0)
    }

    /** To 16 bits. In DSD style the rounding noise is dithered and pushed up and out of the way. */
    private fun quantise(x: Double, channel: Int): Short {
        var v = x * 32767.0
        if (!dsd) return v.toInt().toShort()
        v -= shaped[channel]
        val q = Math.round(v + random() - random()).coerceIn(-32768L, 32767L)
        shaped[channel] = (q - v).coerceIn(-2.0, 2.0)
        return q.toInt().toShort()
    }

    private fun random(): Double {
        seed = seed xor (seed shl 13)
        seed = seed xor (seed ushr 17)
        seed = seed xor (seed shl 5)
        return (seed ushr 8) / 16777216.0
    }

    /** Plays out the last fraction of a second held by the spectral processor. */
    override fun getOutput(): ByteBuffer {
        val sp = spectral
        if (tail > 0 && sp != null && super.isEnded()) {
            val out = replaceOutputBuffer(tail * 2 * channels)
            repeat(tail) {
                sp.process(0.0, 0.0)
                write(out, sp.left, sp.right)
            }
            out.flip()
            tail = 0
        }
        return super.getOutput()
    }

    override fun isEnded(): Boolean = super.isEnded() && (tail == 0 || spectral == null)

    override fun onFlush() {
        chain.forEach { it.reset() }
        smoothing.forEach { it.reset() }
        convolver?.reset()
        spectral?.reset()
        shaped.fill(0.0)
        tail = 0
    }
}
