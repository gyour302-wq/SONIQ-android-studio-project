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
 * effect implementation decides whether anything audible happens. API stages are reported
 * separately from session, signal and device verification in the Compatibility screen.
 */
class PlatformEffects {
    enum class Stage {
        API_AVAILABLE,
        EFFECT_CREATED,
        EFFECT_ENABLED,
        SESSION_ATTACHED,
        PARAMETERS_APPLIED,
        AUDIO_CHANGE_VERIFIED,
        DEVICE_VERIFIED,
        RESOURCE_RELEASED,
        PROCESSING_DISABLED,
    }
    enum class Status { ACCEPTED, FAILED, UNSUPPORTED, NOT_TESTED }
    data class Report(val effect: String, val stage: Stage, val status: Status, val detail: String)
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
            listOfNotNull<AudioEffect>(dp, eq, bass, virt, loud).forEach { effect ->
                try {
                    effect.release()
                    reports += Report(effect.javaClass.simpleName, Stage.RESOURCE_RELEASED, Status.ACCEPTED, "Released")
                } catch (e: Exception) {
                    reports += Report(effect.javaClass.simpleName, Stage.RESOURCE_RELEASED, Status.FAILED,
                        "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
                }
            }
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
        entries.remove(sessionId)?.let(::dispose)
        val e = Entry(sessionId, pkg)
        entries[sessionId] = e
        if (!masterOn) {
            reportDisabled(e)
        } else if (globalMix != null) {
            e.reports += Report("Global output effect", Stage.SESSION_ATTACHED, Status.NOT_TESTED,
                "Per-app effects skipped to avoid duplicate processing. Global output audio change is not verified.")
        } else {
            if (!activate(e, s, true)) reportInactive(e)
        }
        publish()
    }

    @Synchronized
    fun onClose(sessionId: Int, pkg: String) {
        addLog("CLOSE session=$sessionId pkg=$pkg")
        entries.remove(sessionId)?.let(::dispose)
        publish()
    }

    @Synchronized
    fun applyAll(s: Settings, masterOn: Boolean) {
        if (!masterOn) {
            globalMix?.let(::dispose)
            globalMix = null
            globalAttempted = false
            entries.values.forEach { entry ->
                dispose(entry)
                val releaseFailures = entry.reports.filter {
                    it.stage == Stage.RESOURCE_RELEASED && it.status == Status.FAILED
                }
                entry.reports.clear()
                entry.reports.addAll(releaseFailures)
                reportDisabled(entry)
            }
            addLog("SONIQ is OFF; all platform effect instances released")
            publish()
            return
        }

        if (masterOn) ensureGlobalMix(s)
        globalMix?.let { global ->
            if (!apply(global, s, true)) {
                dispose(global)
                globalMix = null
                addLog("Global output effect failed while applying settings; ${failureSummary(global)}; falling back to app sessions")
            }
        }
        entries.values.forEach { entry ->
            if (globalMix != null) {
                dispose(entry)
                entry.reports.removeAll { it.stage != Stage.RESOURCE_RELEASED || it.status != Status.FAILED }
                entry.reports += Report("Global output effect", Stage.SESSION_ATTACHED, Status.NOT_TESTED,
                    "Per-app effects skipped to avoid duplicate processing. Global output audio change is not verified.")
            } else {
                if (entry.hasEffects) {
                    if (!apply(entry, s, true)) {
                        dispose(entry)
                        if (!activate(entry, s, true)) reportInactive(entry)
                    }
                } else if (!activate(entry, s, true)) {
                    reportInactive(entry)
                }
            }
        }
        publish()
    }

    @Synchronized
    fun onOutputChanged(s: Settings, masterOn: Boolean) {
        addLog("Output route changed; releasing effects and retrying available paths")
        val openSessions = entries.values.map { it.sessionId to it.pkg }
        entries.values.forEach(::dispose)
        entries.clear()
        globalMix?.let(::dispose)
        globalMix = null
        globalAttempted = false
        if (!masterOn) {
            openSessions.forEach { (sessionId, pkg) ->
                val entry = Entry(sessionId, pkg)
                reportDisabled(entry)
                entries[sessionId] = entry
            }
            publish()
            return
        }
        ensureGlobalMix(s)
        openSessions.forEach { (sessionId, pkg) ->
            val entry = Entry(sessionId, pkg)
            entries[sessionId] = entry
            if (globalMix != null) {
                entry.reports += Report("Global output effect", Stage.SESSION_ATTACHED, Status.NOT_TESTED,
                    "Output mix API accepted effect creation; route-specific audible processing is unverified.")
            } else if (!activate(entry, s, true)) {
                reportInactive(entry)
            }
        }
        publish()
    }

    @Synchronized
    fun releaseAll() {
        entries.values.forEach(::dispose)
        entries.clear()
        globalMix?.let(::dispose)
        globalMix = null
        globalAttempted = false
        publish()
    }

    private fun ensureGlobalMix(s: Settings) {
        if (globalAttempted || globalMix != null) return
        globalAttempted = true
        val candidate = Entry(0, "Android output mix")
        if (!activate(candidate, s, true)) {
            dispose(candidate)
            addLog("Global output effect did not accept settings; ${failureSummary(candidate)}; using announced app sessions")
            return
        }
        globalMix = candidate
        addLog("Global output effect API accepted; audio change remains unverified")
    }

    private fun publish() {
        val current = entries.values.map { SessionView(it.sessionId, it.pkg, it.reports.toList()) }
        val global = globalMix?.let { SessionView(it.sessionId, it.pkg, it.reports.toList()) }
        sessions.value = listOfNotNull(global) + current
    }

    private fun dispose(e: Entry) {
        e.release()
        e.reports.filter { it.stage == Stage.RESOURCE_RELEASED && it.status == Status.FAILED }
            .forEach { addLog("Failed to release ${it.effect}: ${it.detail}") }
    }

    private fun failureSummary(e: Entry): String =
        e.reports.filter { it.status == Status.FAILED }
            .joinToString("; ") { "${it.effect}/${it.stage}: ${it.detail}" }
            .ifBlank { "platform rejected the effect without an error detail" }

    // ---------------------------------------------------------------- creation
    private fun create(e: Entry, legacyOnly: Boolean = false) {
        e.reports += Report("Android AudioEffect API", Stage.API_AVAILABLE, Status.ACCEPTED,
            "AudioEffect APIs are available on API ${Build.VERSION.SDK_INT}; device effect implementations remain OEM-dependent.")
        if (!legacyOnly && Build.VERSION.SDK_INT >= 28) createDp(e)
        else if (!legacyOnly) e.reports += Report("Dynamics Processing", Stage.API_AVAILABLE, Status.UNSUPPORTED, "Requires Android 9+")
        attempt(e, "Equalizer (fallback)") { if (e.dp == null) Equalizer(0, e.sessionId).also { e.eq = it } else null }
        attempt(e, "Bass Boost") { BassBoost(0, e.sessionId).also { if (!it.strengthSupported) { it.release(); throw IllegalStateException("strength not supported by this device") } }.also { e.bass = it } }
        attempt(e, "Virtualizer") { Virtualizer(0, e.sessionId).also { if (!it.strengthSupported) { it.release(); throw IllegalStateException("strength not supported by this device") } }.also { e.virt = it } }
        attempt(e, "Loudness Enhancer (fallback)") { if (e.dp == null) LoudnessEnhancer(e.sessionId).also { e.loud = it } else null }
        e.reports += Report("Reverb / Echo / 8D", Stage.API_AVAILABLE, Status.UNSUPPORTED,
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
            e.reports += Report("Dynamics Processing (EQ, compressor, limiter, gain)", Stage.EFFECT_CREATED, Status.ACCEPTED,
                "Object created for requested session ${e.sessionId}; attachment and audible effect have no API readback.")
        } catch (t: Exception) {
            e.reports += Report("Dynamics Processing (EQ, compressor, limiter, gain)", Stage.EFFECT_CREATED,
                Status.FAILED, "${t.javaClass.simpleName}: ${t.message.orEmpty()}")
        }
    }

    private fun attempt(e: Entry, name: String, block: () -> Any?) {
        try {
            val r = block()
            if (r != null) e.reports += Report(name, Stage.EFFECT_CREATED, Status.ACCEPTED,
                "Object created for requested session ${e.sessionId}; attachment and audible effect have no API readback.")
        } catch (t: Exception) {
            e.reports += Report(name, Stage.EFFECT_CREATED, Status.FAILED, "${t.javaClass.simpleName}: ${t.message.orEmpty()}")
        }
    }

    private fun activate(e: Entry, s: Settings, masterOn: Boolean): Boolean {
        val result = activateFirstSupported(
            candidates = listOf<() -> Entry?>(
                { create(e); if (e.hasEffects) e else null },
                { create(e, legacyOnly = true); if (e.hasEffects) e else null },
            ),
            configure = { apply(it, s, masterOn) },
            release = { dispose(it) },
        )
        result.failures.forEach { failure ->
            val stage = when (failure.stage) {
                "CREATE" -> Stage.EFFECT_CREATED
                "RELEASE" -> Stage.RESOURCE_RELEASED
                else -> Stage.PARAMETERS_APPLIED
            }
            e.reports += Report("Audio path ${failure.candidate + 1}", stage, Status.FAILED, failure.detail)
        }
        if (!result.active) {
            addLog("Audio session ${e.sessionId} has no usable effect path: ${failureSummary(e)}")
            return false
        }

        e.reports += Report("Audio session ${e.sessionId}", Stage.SESSION_ATTACHED, Status.NOT_TESTED,
            "Android accepted effect construction with this session id; the framework exposes no attachment readback.")
        e.reports += Report("Audio change", Stage.AUDIO_CHANGE_VERIFIED, Status.NOT_TESTED,
            "No loopback or controlled input/output comparison was performed.")
        e.reports += Report("Device compatibility", Stage.DEVICE_VERIFIED, Status.NOT_TESTED,
            "No physical-device verification was performed.")
        return true
    }

    private fun reportInactive(e: Entry) {
        e.reports += Report("Processing path", Stage.PARAMETERS_APPLIED, Status.FAILED,
            "No supported effect path accepted the current settings. Original app audio is not muted or intercepted.")
    }

    private fun reportDisabled(e: Entry) {
        e.reports += Report("Processing path", Stage.PROCESSING_DISABLED, Status.NOT_TESTED,
            "SONIQ is OFF. No system effects are active; original app audio is unchanged.")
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

    private fun apply(e: Entry, s: Settings, masterOn: Boolean): Boolean {
        val on = masterOn
        e.reports.removeAll { it.stage == Stage.EFFECT_ENABLED || it.stage == Stage.PARAMETERS_APPLIED }
        try {
            e.bass?.let {
                val strength = (s[P.BASS_DB] / 15f * 1000f).toInt().coerceIn(0, 1000).toShort()
                it.setStrength(strength)
                if (it.roundedStrength != strength) throw IllegalStateException("Bass Boost strength readback mismatch")
                it.enabled = on && s.on(P.BASS_ENABLE)
                val enabled = on && s.on(P.BASS_ENABLE)
                if (it.enabled != enabled) throw IllegalStateException("Bass Boost enable readback mismatch")
                reportApplied(e, "Bass Boost", enabled)
            }
            e.virt?.let {
                val amt = max(if (s.on(P.SURR3D_ENABLE)) s[P.SURR3D_AMOUNT] else 0f, if (s.on(P.VSURR_ENABLE)) s[P.VSURR_AMOUNT] else 0f)
                val strength = (amt * 1000f).toInt().coerceIn(0, 1000).toShort()
                it.setStrength(strength)
                if (it.roundedStrength != strength) throw IllegalStateException("Virtualizer strength readback mismatch")
                it.enabled = on && amt > 0f
                if (it.enabled != (on && amt > 0f)) throw IllegalStateException("Virtualizer enable readback mismatch")
                reportApplied(e, "Virtualizer", on && amt > 0f)
            }
            e.loud?.let {
                val gain = if (s.on(P.LOUD_ENABLE)) (s[P.LOUD_GAIN] * 100f).toInt() else 0
                it.setTargetGain(gain)
                if (it.targetGain != gain.toFloat()) throw IllegalStateException("Loudness Enhancer gain readback mismatch")
                it.enabled = on && s.on(P.LOUD_ENABLE)
                if (it.enabled != (on && s.on(P.LOUD_ENABLE))) throw IllegalStateException("Loudness Enhancer enable readback mismatch")
                reportApplied(e, "Loudness Enhancer", on && s.on(P.LOUD_ENABLE))
            }
            e.eq?.let {
                applyLegacyEq(it, combined(s, e.bass == null), on)
                if (it.enabled != on) throw IllegalStateException("Equalizer enable readback mismatch")
                reportApplied(e, "Equalizer", on)
            }
            if (Build.VERSION.SDK_INT >= 28) e.dp?.let {
                applyDp(it, s, combined(s, e.bass == null), on)
                if (it.enabled != on) throw IllegalStateException("Dynamics Processing enable readback mismatch")
                reportApplied(e, "Dynamics Processing", on)
            }
            return true
        } catch (t: Exception) {
            e.reports.add(Report("Apply settings", Stage.PARAMETERS_APPLIED, Status.FAILED,
                "${t.javaClass.simpleName}: ${t.message.orEmpty()}"))
            return false
        }
    }

    private fun reportApplied(e: Entry, effect: String, enabled: Boolean) {
        e.reports += Report(effect, Stage.EFFECT_ENABLED, Status.ACCEPTED, "enabled readback=$enabled")
        e.reports += Report(effect, Stage.PARAMETERS_APPLIED, Status.ACCEPTED,
            "Parameter setters completed; audible output remains unverified.")
    }

    private fun applyLegacyEq(eq: Equalizer, curve: FloatArray, on: Boolean) {
        val range = eq.bandLevelRange
        for (b in 0 until eq.numberOfBands) {
            val hz = eq.getCenterFreq(b.toShort()) / 1000f
            val db = interpolate(curve, hz)
            val level = (db * 100f).toInt().coerceIn(range[0].toInt(), range[1].toInt()).toShort()
            eq.setBandLevel(b.toShort(), level)
            if (eq.getBandLevel(b.toShort()) != level) throw IllegalStateException("Equalizer band $b readback mismatch")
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
            sb.append("EFFECT_CREATED: Equalizer(session 0), bands=${eq.numberOfBands}; ")
            eq.enabled = true
            sb.append("EFFECT_ENABLED readback=${eq.enabled}; SESSION_ATTACHED is not independently observable; PARAMETERS_APPLIED not tested; AUDIO_CHANGE_VERIFIED and DEVICE_VERIFIED not tested")
            eq.release()
        } catch (t: Throwable) { sb.append("FAILED: Equalizer(session 0): ${t.javaClass.simpleName}: ${t.message}") }
        return sb.toString()
    }

    companion object {
        fun listInstalledEffects(): List<String> =
            AudioEffect.queryEffects()?.map { "${it.name} (${it.implementor})" }?.sorted() ?: emptyList()
    }
}

internal fun clampF(v: Float, lo: Float, hi: Float) = min(hi, max(lo, v))
