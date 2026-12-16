package com.soniq.app.audio

/** Parameter ids. MUST match app/src/main/cpp/dsp/params.h. */
object P {
    const val MASTER = 0
    const val OUTPUT_GAIN_DB = 1
    const val EQ_ENABLE = 2
    const val EQ_BAND0 = 3            // 10 bands: 3..12
    const val BASS_ENABLE = 13
    const val BASS_DB = 14
    const val BASS_FREQ = 15
    const val TREBLE_ENABLE = 16
    const val TREBLE_DB = 17
    const val VOCAL_ENABLE = 18
    const val VOCAL_AMOUNT = 19
    const val COMP_ENABLE = 20
    const val COMP_THRESH = 21
    const val COMP_RATIO = 22
    const val COMP_ATTACK = 23
    const val COMP_RELEASE = 24
    const val COMP_MAKEUP = 25
    const val WIDEN_ENABLE = 26
    const val WIDEN_AMOUNT = 27
    const val SURR3D_ENABLE = 28
    const val SURR3D_AMOUNT = 29
    const val VSURR_ENABLE = 30
    const val VSURR_AMOUNT = 31
    const val E8D_ENABLE = 32
    const val E8D_INTENSITY = 33
    const val E8D_PERIOD = 34
    const val ECHO_ENABLE = 35
    const val ECHO_DELAY = 36
    const val ECHO_FEEDBACK = 37
    const val ECHO_MIX = 38
    const val REVERB_ENABLE = 39
    const val REVERB_ROOM = 40
    const val REVERB_DAMP = 41
    const val REVERB_MIX = 42
    const val LOUD_ENABLE = 43
    const val LOUD_GAIN = 44
    const val COUNT = 45

    const val EQ_BANDS = 10
    val EQ_FREQS = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    fun eqBand(i: Int) = EQ_BAND0 + i
}

/** Immutable snapshot of every DSP parameter. */
class Settings(val v: FloatArray = defaults()) {
    operator fun get(id: Int) = v[id]
    fun on(id: Int) = v[id] > 0.5f
    fun with(id: Int, value: Float) = Settings(v.copyOf().also { it[id] = value })
    fun withAll(pairs: List<Pair<Int, Float>>) = Settings(v.copyOf().also { a -> pairs.forEach { a[it.first] = it.second } })

    companion object {
        fun defaults() = FloatArray(P.COUNT).also {
            it[P.MASTER] = 0f              // SONIQ starts OFF until the user enables it
            it[P.BASS_FREQ] = 100f
            it[P.COMP_THRESH] = -18f
            it[P.COMP_RATIO] = 3f
            it[P.COMP_ATTACK] = 10f
            it[P.COMP_RELEASE] = 200f
            it[P.WIDEN_AMOUNT] = 1f
            it[P.E8D_PERIOD] = 8f
            it[P.ECHO_DELAY] = 350f
            it[P.ECHO_FEEDBACK] = 0.35f
            it[P.ECHO_MIX] = 0.3f
            it[P.REVERB_ROOM] = 0.6f
            it[P.REVERB_DAMP] = 0.4f
            it[P.REVERB_MIX] = 0.25f
        }
    }
}
