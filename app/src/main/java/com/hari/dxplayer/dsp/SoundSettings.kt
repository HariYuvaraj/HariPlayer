package com.hari.dxplayer.dsp

import android.content.Context
import java.io.File

/**
 * Shared sound settings. The UI changes these; the audio processor picks up a
 * change on the next buffer by comparing [version].
 */
object SoundSettings {
    @Volatile var version = 0
        private set

    /** Bypass every effect (no EQ, no modes). */
    @Volatile var direct = false
    @Volatile var eqOn = true
    @Volatile var preset: PeqPreset? = null

    /** 0..10 sliders */
    @Volatile var rumble = 0          // sub-bass 20-60 Hz lift
    @Volatile var resonance = 0       // vinyl tone-arm style deep bass resonance
    @Volatile var turntable = 0       // warm mids, softer sibilance
    @Volatile var width = 5           // 5 = original stereo, lower = narrower, higher = wider

    /** 0 off, 1 warm triode, 2 classic pentode, 3 modern tube */
    @Volatile var tube = 0

    /** Surround from an imported impulse response. Replaces EQ and sound modes while on. */
    @Volatile var surround = false
    @Volatile var impulse: ImpulseResponse? = null

    /** Live processing: hiss removal and restore 0..3, DSD-style smoothing, instrument mix 0..10 (5 = as recorded). */
    @Volatile var hiss = 0
    @Volatile var restore = 0
    @Volatile var dsd = false
    @Volatile var vocals = 5
    @Volatile var drums = 5
    @Volatile var bass = 5
    @Volatile var instruments = 5

    /** Slider position to gain: 0 mutes, 5 is unchanged, 10 is +6 dB. */
    fun mixGain(v: Int): Double = if (v <= 5) v / 5.0 else 1.0 + (v - 5) / 5.0

    val mixing: Boolean get() = vocals != 5 || drums != 5 || bass != 5 || instruments != 5

    fun surroundFile(ctx: Context) = File(ctx.filesDir, "surround.wav")

    /** Checks the file is usable before keeping a copy of it. Throws with a readable reason. */
    fun importSurround(ctx: Context, bytes: ByteArray) {
        val ir = ImpulseResponse.parseWav(bytes)
        surroundFile(ctx).writeBytes(bytes)
        impulse = ir
    }

    fun changed() {
        version++
    }

    private const val PREFS = "sound"

    fun save(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("direct", direct)
            .putBoolean("eqOn", eqOn)
            .putString("preset", preset?.name)
            .putInt("rumble", rumble)
            .putInt("resonance", resonance)
            .putInt("turntable", turntable)
            .putInt("width", width)
            .putInt("tube", tube)
            .putBoolean("surround", surround)
            .putInt("hiss", hiss)
            .putInt("restore", restore)
            .putBoolean("dsd", dsd)
            .putInt("vocals", vocals)
            .putInt("drums", drums)
            .putInt("bass", bass)
            .putInt("instruments", instruments)
            .apply()
    }

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        direct = p.getBoolean("direct", false)
        eqOn = p.getBoolean("eqOn", true)
        rumble = p.getInt("rumble", 0)
        resonance = p.getInt("resonance", 0)
        turntable = p.getInt("turntable", 0)
        width = p.getInt("width", 5)
        tube = p.getInt("tube", 0)
        hiss = p.getInt("hiss", 0)
        restore = p.getInt("restore", 0)
        dsd = p.getBoolean("dsd", false)
        vocals = p.getInt("vocals", 5)
        drums = p.getInt("drums", 5)
        bass = p.getInt("bass", 5)
        instruments = p.getInt("instruments", 5)
        val name = p.getString("preset", null)
        preset = PresetStore.all(ctx).firstOrNull { it.name == name }
        impulse = runCatching { ImpulseResponse.parseWav(surroundFile(ctx).readBytes()) }.getOrNull()
        surround = p.getBoolean("surround", false) && impulse != null
        changed()
    }
}
