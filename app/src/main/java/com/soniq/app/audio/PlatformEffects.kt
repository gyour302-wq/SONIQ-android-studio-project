package com.soniq.app.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Applies Android platform AudioEffects to audio sessions that other apps announce
 * (ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION). This is the only legitimate no-root route to
 * other apps' audio. It works only for apps that announce their session, and the device's
 * effect implementation decides whether anything audible happens. "ATTACHED" therefore means
 * "the API accepted it", not "you will hear it" - see the Compatibility screen for measurements.
 */
class PlatformEffects {
    enum class Status { ATTACHED, FAILED, UNSUPPORTED }
    data class Report(val effect: String, val status: Status, val detail: String)
    data class SessionView(val sessionId: Int, val pkg: String, val reports: List<Report>)

    private class Entry(val sessionId: Int, val pkg: String) {
        val reports = mutableListOf<Report>()
        var dp: DynamicsProcessing? = null
        var eq: Equalizer? = null
        var bass: BassBoost? = null
        var virt: Virtualizer? = null
        var loud: LoudnessEnhancer? = null
        val hasEffects: Boolean get() = dp != null || eq != null || bass != null || virt != null || loud != null
        fun release() {
            listOfNotNull<AudioEffect>(dp, eq, bass, virt, loud).forEach { try { it.release() } catch (_: Throwable) {} }
            dp = null; eq = null; bass = null; virt = null; loud = null
        }
    }

    private val entries = LinkedHashMap<Int, Entry>()
    private var globalMix: Entry? = null
    private var globalAttempted = false
    val sessions = MutableStateFlow<List<SessionView>>(emptyList())
    val log = MutableStateFlow<List<String>>(emptyList())
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private fun addLog(s: String) { log.value = (listOf("${timeFmt.format(Date())}  $s") + log.value).take(60) }

    /** Names of packages from which an OPEN broadcast has been seen since process start. */
    val seenPackages = MutableStateFlow<Set<String>>(emptySet())

    @Synchronized
    fun onOpen(sessionId: Int, pkg: String, s: Settings, masterOn: Boolean) {
        addLog("OPEN session=$sessionId pkg=$pkg")
        seenPackages.value = seenPackages.value + pkg
        if (sessionId <= 0) return
        if (masterOn) ensureGlobalMix(s)
        entries.remove(sessionId)?.release()
        val e = Entry(sessionId, pkg)
        entries[sessionId] = e
        if (globalMix != null) {
            e.reports += Report("Global output effect", Status.ATTACHED,
                "Per-app effect skipped to avoid applying effects twice; audible operation still depends on the device.")
        } else {
            create(e)
            apply(e, s, masterOn)
        }
        publish()
    }

    @Synchronized
    fun onClose(sessionId: Int, pkg: String) {
        addLog("CLOSE session=$sessionId pkg=$pkg")
        entries.remove(sessionId)?.release()
        publish()
    }

    @Synchronized
    fun applyAll(s: Settings, masterOn: Boolean) {
        if (masterOn) ensureGlobalMix(s)
        globalMix?.let { apply(it, s, masterOn) }
        entries.values.forEach { entry ->
            if (globalMix != null) {
                entry.release()
                entry.reports.clear()
                entry.reports += Report("Global output effect", Status.ATTACHED,
                    "Per-app effect skipped to avoid applying effects twice; audible operation still depends on the device.")
            } else {
                if (!entry.hasEffects) {
                    entry.reports.clear()
                    create(entry)
                }
                apply(entry, s, masterOn)
            }
        }
        publish()
    }

    @Synchronized
    fun releaseAll() {
        entries.values.forEach { it.release() }
        entries.clear()
        globalMix?.release()
        globalMix = null
        globalAttempted = false
        publish()
    }

    private fun ensureGlobalMix(s: Settings) {
        if (globalAttempted || globalMix != null) return
        globalAttempted = true
        val candidate = Entry(0, "Android output mix")
        create(candidate)
        if (!candidate.hasEffects) {
            candidate.release()
            addLog("Global output effects unavailable; using announced app sessions")
            return
        }
        globalMix = candidate
        apply(candidate, s, true)
        addLog("Global output effect attached; audible operation is device-dependent")
    }

    private fun publish() {
        val current = entries.values.map { SessionView(it.sessionId, it.pkg, it.reports.toList()) }
        val global = globalMix?.let { SessionView(it.sessionId, it.pkg, it.reports.toList()) }
        sessions.value = listOfNotNull(global) + current
    }

    // ---------------------------------------------------------------- creation
    private fun create(e: Entry) {
        if (Build.VERSION.SDK_INT >= 28) createDp(e)
        else e.reports += Report("Dynamics Processing", Status.UNSUPPORTED, "Needs Android 9+")
        attempt(e, "Equalizer (fallback)") { if (e.dp == null) Equalizer(0, e.sessionId).also { e.eq = it } else null }
        attempt(e, "Bass Boost") { BassBoost(0, e.sessionId).also { if (!it.strengthSupported) { it.release(); throw IllegalStateException("strength not supported by this device") } }.also { e.bass = it } }
        attempt(e, "Virtualizer") { Virtualizer(0, e.sessionId).also { if (!it.strengthSupported) { it.release(); throw IllegalStateException("strength not supported by this device") } }.also { e.virt = it } }
        attempt(e, "Loudness Enhancer (fallback)") { if (e.dp == null) LoudnessEnhancer(e.sessionId).also { e.loud = it } else null }
        e.reports += Report("Reverb / Echo / 8D", Status.UNSUPPORTED,
            "Not available for other apps - Android reverb is an output-mix effect and 8D/echo need custom DSP. Runs in SONIQ's own player only.")
    }

    @RequiresApi(28)
    private fun createDp(e: Entry) {
        try {
            val cfg = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                true, P.EQ_BANDS, true, 1, false, 0, true
            ).build()
            e.dp = DynamicsProcessing(0, e.sessionId, cfg)
            e.reports += Report("Dynamics Processing (EQ, compressor, limiter, gain)", Status.ATTACHED, "created")
        } catch (t: Throwable) {
            e.reports += Report("Dynamics Processing (EQ, compressor, limiter, gain)", Status.FAILED, t.message ?: t.javaClass.simpleName)
        }
    }

    private fun attempt(e: Entry, name: String, block: () -> Any?) {
        try {
            val r = block()
            if (r != null || name.contains("fallback").not()) e.reports += Report(name, Status.ATTACHED, "created")
        } catch (t: Throwable) {
            e.reports += Report(name, Status.FAILED, t.message ?: t.javaClass.simpleName)
        }
    }

    // ---------------------------------------------------------------- parameter mapping
    /** Combined per-band gain (dB) of EQ + treble shelf + vocal presence (+ bass shelf when BassBoost is missing). */
    private fun combined(s: Settings, foldBass: Boolean): FloatArray {
        val g = FloatArray(P.EQ_BANDS)
        if (s.on(P.EQ_ENABLE)) for (i in g.indices) g[i] += s[P.eqBand(i)]
        if (s.on(P.TREBLE_ENABLE)) {
            val w = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0.1f, 0.4f, 1f, 1f)
            for (i in g.indices) g[i] += s[P.TREBLE_DB] * w[i]
        }
        if (s.on(P.VOCAL_ENABLE)) {
            val w = floatArrayOf(0f, 0f, 0f, 0f, 0.1f, 0.35f, 0.8f, 0.8f, 0.4f, 0.3f)
            for (i in g.indices) g[i] += 6f * s[P.VOCAL_AMOUNT] * w[i]
        }
        if (foldBass && s.on(P.BASS_ENABLE)) {
            val w = floatArrayOf(1f, 1f, 0.9f, 0.5f, 0.15f, 0f, 0f, 0f, 0f, 0f)
            for (i in g.indices) g[i] += s[P.BASS_DB] * w[i]
        }
        for (i in g.indices) g[i] = g[i].coerceIn(-15f, 15f)
        return g
    }

    private fun apply(e: Entry, s: Settings, masterOn: Boolean) {
        val on = masterOn
        try {
            e.bass?.let {
                it.setStrength((s[P.BASS_DB] / 15f * 1000f).toInt().coerceIn(0, 1000).toShort())
                it.enabled = on && s.on(P.BASS_ENABLE)
            }
            e.virt?.let {
                val amt = max(if (s.on(P.SURR3D_ENABLE)) s[P.SURR3D_AMOUNT] else 0f, if (s.on(P.VSURR_ENABLE)) s[P.VSURR_AMOUNT] else 0f)
                it.setStrength((amt * 1000f).toInt().coerceIn(0, 1000).toShort())
                it.enabled = on && amt > 0f
            }
            e.loud?.let {
                it.setTargetGain(if (s.on(P.LOUD_ENABLE)) (s[P.LOUD_GAIN] * 100f).toInt() else 0)
                it.enabled = on && s.on(P.LOUD_ENABLE)
            }
            e.eq?.let { applyLegacyEq(it, combined(s, e.bass == null), on) }
            if (Build.VERSION.SDK_INT >= 28) e.dp?.let { applyDp(it, s, combined(s, e.bass == null), on) }
        } catch (t: Throwable) {
            e.reports.add(Report("Apply settings", Status.FAILED, t.message ?: t.javaClass.simpleName))
        }
    }

    private fun applyLegacyEq(eq: Equalizer, curve: FloatArray, on: Boolean) {
        val range = eq.bandLevelRange
        for (b in 0 until eq.numberOfBands) {
            val hz = eq.getCenterFreq(b.toShort()) / 1000f
            val db = interpolate(curve, hz)
            eq.setBandLevel(b.toShort(), (db * 100f).toInt().coerceIn(range[0].toInt(), range[1].toInt()).toShort())
        }
        eq.enabled = on
    }

    private fun interpolate(curve: FloatArray, hz: Float): Float {
        val f = P.EQ_FREQS
        if (hz <= f[0]) return curve[0]
        if (hz >= f[f.size - 1]) return curve[curve.size - 1]
        for (i in 0 until f.size - 1) if (hz <= f[i + 1]) {
            val t = (ln(hz) - ln(f[i].toFloat())) / (ln(f[i + 1].toFloat()) - ln(f[i].toFloat()))
            return curve[i] + t * (curve[i + 1] - curve[i])
        }
        return 0f
    }

    @RequiresApi(28)
    private fun applyDp(dp: DynamicsProcessing, s: Settings, curve: FloatArray, on: Boolean) {
        val eq = DynamicsProcessing.Eq(true, true, P.EQ_BANDS)
        for (i in 0 until P.EQ_BANDS) {
            val band = eq.getBand(i)
            band.isEnabled = true
            band.cutoffFrequency = if (i < P.EQ_BANDS - 1) sqrt(P.EQ_FREQS[i].toFloat() * P.EQ_FREQS[i + 1]) else 20000f
            band.gain = curve[i]
        }
        dp.setPreEqAllChannelsTo(eq)

        val mbc = DynamicsProcessing.Mbc(true, true, 1)
        mbc.getBand(0).apply {
            isEnabled = s.on(P.COMP_ENABLE)
            cutoffFrequency = 20000f
            attackTime = s[P.COMP_ATTACK]
            releaseTime = s[P.COMP_RELEASE]
            ratio = s[P.COMP_RATIO]
            threshold = s[P.COMP_THRESH]
            kneeWidth = 6f
            noiseGateThreshold = -90f
            expanderRatio = 1f
            preGain = 0f
            postGain = if (s.on(P.COMP_ENABLE)) s[P.COMP_MAKEUP] else 0f
        }
        dp.setMbcAllChannelsTo(mbc)

        dp.setInputGainAllChannelsTo(if (s.on(P.LOUD_ENABLE)) s[P.LOUD_GAIN] else 0f)
        val lim = DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -1f, s[P.OUTPUT_GAIN_DB].coerceAtMost(0f))
        dp.setLimiterAllChannelsTo(lim)
        dp.enabled = on
    }

    // ---------------------------------------------------------------- diagnostics helpers
    /**
     * Tries to attach effects to the deprecated "global" session 0. Returns what the platform reported.
     * Most modern ROMs (including MIUI) ignore or reject this; acceptance does not prove audible effect.
     */
    fun probeGlobalSession(): String {
        val sb = StringBuilder()
        try {
            val eq = Equalizer(1000, 0)
            sb.append("Equalizer(session 0): created, bands=${eq.numberOfBands}; ")
            eq.enabled = true
            sb.append("setEnabled -> ${eq.enabled}; audible effect still needs listening test")
            eq.release()
        } catch (t: Throwable) { sb.append("Equalizer(session 0): ${t.javaClass.simpleName}: ${t.message}") }
        return sb.toString()
    }

    companion object {
        fun listInstalledEffects(): List<String> =
            AudioEffect.queryEffects()?.map { "${it.name} (${it.implementor})" }?.sorted() ?: emptyList()
    }
}

internal fun clampF(v: Float, lo: Float, hi: Float) = min(hi, max(lo, v))
