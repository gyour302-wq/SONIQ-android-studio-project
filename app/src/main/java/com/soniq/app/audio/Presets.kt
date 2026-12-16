package com.soniq.app.audio

class Preset(val name: String, val description: String, val values: FloatArray, val builtIn: Boolean = true) {
    /** Values to push into the engine; the master switch and output gain belong to the user, not the preset. */
    fun applyTo(s: Settings): Settings {
        val a = values.copyOf()
        a[P.MASTER] = s[P.MASTER]
        a[P.OUTPUT_GAIN_DB] = s[P.OUTPUT_GAIN_DB]
        return Settings(a)
    }
}

private class B {
    val a = Settings.defaults().also { it[P.MASTER] = 1f }
    fun set(id: Int, v: Float) { a[id] = v }
    fun on(vararg ids: Int) { ids.forEach { a[it] = 1f } }
    fun eq(vararg g: Float) {
        a[P.EQ_ENABLE] = 1f
        for (i in 0 until P.EQ_BANDS) a[P.eqBand(i)] = g[i]
    }
}

private fun preset(name: String, desc: String, f: B.() -> Unit): Preset {
    val b = B(); b.f(); return Preset(name, desc, b.a)
}

object Presets {
    val builtIn: List<Preset> = listOf(
        preset("8D Experience", "Orbiting 8D rotation with light room ambience") {
            on(P.E8D_ENABLE, P.REVERB_ENABLE, P.WIDEN_ENABLE)
            set(P.E8D_INTENSITY, 0.85f); set(P.E8D_PERIOD, 8f)
            set(P.REVERB_ROOM, 0.55f); set(P.REVERB_MIX, 0.18f); set(P.WIDEN_AMOUNT, 1.25f)
            eq(2f, 1.5f, 0f, 0f, 0f, 0f, 0.5f, 1f, 1.5f, 1f)
        },
        preset("Deep Bass", "Heavy low end with controlled dynamics") {
            on(P.BASS_ENABLE, P.COMP_ENABLE, P.LOUD_ENABLE)
            set(P.BASS_DB, 12f); set(P.BASS_FREQ, 90f)
            set(P.COMP_THRESH, -20f); set(P.COMP_RATIO, 3f); set(P.COMP_MAKEUP, 2f); set(P.LOUD_GAIN, 3f)
            eq(5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        },
        preset("Crystal Clear", "Open highs and forward presence") {
            on(P.TREBLE_ENABLE, P.VOCAL_ENABLE)
            set(P.TREBLE_DB, 5f); set(P.VOCAL_AMOUNT, 0.4f)
            eq(-2f, -1f, 0f, 0f, 0f, 1f, 2f, 3f, 3f, 2f)
        },
        preset("Cinema Surround", "Wide, enveloping soundstage") {
            on(P.VSURR_ENABLE, P.SURR3D_ENABLE, P.WIDEN_ENABLE, P.BASS_ENABLE, P.REVERB_ENABLE, P.COMP_ENABLE, P.LOUD_ENABLE)
            set(P.VSURR_AMOUNT, 0.8f); set(P.SURR3D_AMOUNT, 0.4f); set(P.WIDEN_AMOUNT, 1.4f)
            set(P.BASS_DB, 6f); set(P.REVERB_ROOM, 0.4f); set(P.REVERB_MIX, 0.12f)
            set(P.COMP_THRESH, -22f); set(P.COMP_RATIO, 2.5f); set(P.COMP_MAKEUP, 2f); set(P.LOUD_GAIN, 2f)
        },
        preset("Studio Sound", "Neutral with gentle glue compression") {
            on(P.COMP_ENABLE)
            set(P.COMP_THRESH, -14f); set(P.COMP_RATIO, 2f); set(P.COMP_ATTACK, 20f); set(P.COMP_RELEASE, 250f)
            eq(0f, 0f, 0f, 0f, 0f, 0f, 0.5f, 1f, 0.5f, 0f)
        },
        preset("Vocal Focus", "Brings vocals forward") {
            on(P.VOCAL_ENABLE, P.COMP_ENABLE)
            set(P.VOCAL_AMOUNT, 1f); set(P.COMP_RATIO, 3f)
            eq(-3f, -2f, -1f, 0f, 1f, 2f, 3f, 2f, 1f, 0f)
        },
        preset("Concert Hall", "Large reverberant space") {
            on(P.REVERB_ENABLE, P.SURR3D_ENABLE, P.WIDEN_ENABLE)
            set(P.REVERB_ROOM, 0.85f); set(P.REVERB_DAMP, 0.3f); set(P.REVERB_MIX, 0.35f)
            set(P.SURR3D_AMOUNT, 0.3f); set(P.WIDEN_AMOUNT, 1.2f)
            eq(1f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f)
        },
        preset("Dreamy Echo", "Soft repeats and shimmering tails") {
            on(P.ECHO_ENABLE, P.REVERB_ENABLE, P.TREBLE_ENABLE, P.WIDEN_ENABLE)
            set(P.ECHO_DELAY, 420f); set(P.ECHO_FEEDBACK, 0.5f); set(P.ECHO_MIX, 0.35f)
            set(P.REVERB_ROOM, 0.7f); set(P.REVERB_MIX, 0.3f); set(P.TREBLE_DB, 2f); set(P.WIDEN_AMOUNT, 1.3f)
        },
        preset("Night Listening", "Low-volume friendly: compressed dynamics, softer extremes") {
            on(P.COMP_ENABLE, P.BASS_ENABLE)
            set(P.COMP_THRESH, -30f); set(P.COMP_RATIO, 6f); set(P.COMP_ATTACK, 5f); set(P.COMP_RELEASE, 300f)
            set(P.COMP_MAKEUP, 8f); set(P.BASS_DB, 3f)
            eq(-3f, -2f, 0f, 0f, 0f, 0f, 0f, 0f, -2f, -3f)
        },
        preset("Ultra Stereo", "Maximum width and air") {
            on(P.WIDEN_ENABLE, P.SURR3D_ENABLE, P.VSURR_ENABLE, P.TREBLE_ENABLE)
            set(P.WIDEN_AMOUNT, 1.9f); set(P.SURR3D_AMOUNT, 0.5f); set(P.VSURR_AMOUNT, 0.5f); set(P.TREBLE_DB, 3f)
            eq(1f, 0f, 0f, 0f, 0f, 0f, 1f, 2f, 2f, 2f)
        },
    )
}
