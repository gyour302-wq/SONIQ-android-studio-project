package com.soniq.app.diag

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.os.Build
import com.soniq.app.SoniqRuntime
import com.soniq.app.audio.PlatformEffects
import com.soniq.app.audio.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

enum class DStatus { PASS, FAIL, UNTESTED, INFO }

data class DiagItem(val group: String, val title: String, val status: DStatus, val detail: String)

data class TargetApp(val label: String, val pkg: String)

/**
 * Compatibility diagnostics. Rules: PASS only when something was actually measured or the platform
 * explicitly confirmed it; UNTESTED when a precondition is missing (device not connected, app not playing,
 * consent not given); FAIL carries the reason.
 */
object Diagnostics {
    const val G_DEVICE = "Device and output route"
    const val G_DSP = "SONIQ DSP engine (measured on this device)"
    const val G_OWN = "Effects on SONIQ's own playback"
    const val G_PLATFORM = "Native device audio effects (API acceptance)"
    const val G_CAPTURE = "Capturing other apps and returning processed audio (needs consent)"
    const val G_APPS = "Other apps"
    val groups = listOf(G_DEVICE, G_DSP, G_OWN, G_PLATFORM, G_CAPTURE, G_APPS)

    val apps = listOf(
        TargetApp("Spotify", "com.spotify.music"),
        TargetApp("Anghami", "com.anghami"),
        TargetApp("YouTube", "com.google.android.youtube"),
        TargetApp("YouTube Music", "com.google.android.apps.youtube.music"),
    )

    val items = MutableStateFlow<List<DiagItem>>(emptyList())
    val running = MutableStateFlow(false)

    fun put(item: DiagItem) {
        items.value = items.value.filterNot { it.group == item.group && it.title == item.title } + item
    }

    fun clear(group: String) { items.value = items.value.filterNot { it.group == group } }

    // -------------------------------------------------------------- helpers
    fun db(x: Double) = 20.0 * log10(maxOf(x, 1e-9))
    fun rmsDb(buf: ShortArray, n: Int): Double {
        if (n <= 0) return -120.0
        var s = 0.0
        for (i in 0 until n) { val v = buf[i] / 32768.0; s += v * v }
        return db(sqrt(s / n))
    }

    fun toneShorts(freq: Double, amp: Double, rate: Int, seconds: Double): ShortArray {
        val n = (rate * seconds).toInt()
        val out = ShortArray(2 * n)
        for (i in 0 until n) {
            val v = (amp * sin(2 * Math.PI * freq * i / rate) * 32767).toInt().toShort()
            out[2 * i] = v; out[2 * i + 1] = v
        }
        return out
    }

    // -------------------------------------------------------------- local tests
    suspend fun runLocal(ctx: Context) {
        running.value = true
        try {
            deviceAndRoute(ctx)
            dspSelfTest()
            ownPlayback()
            platformProbe(ctx)
            appsStatus(ctx)
        } finally { running.value = false }
    }

    private fun deviceAndRoute(ctx: Context) {
        clear(G_DEVICE)
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        put(DiagItem(G_DEVICE, "Device", DStatus.INFO,
            "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS.firstOrNull()}"))
        put(DiagItem(G_DEVICE, "Native output format", DStatus.INFO,
            "sample rate ${am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)} Hz, frames per buffer ${am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)}"))
        SoniqRuntime.refreshOutputs()
        val outs = SoniqRuntime.outputs.value
        put(DiagItem(G_DEVICE, "Active outputs", DStatus.INFO, outs.joinToString("; ") { "${it.type} ${it.name}".trim() }.ifBlank { "none" }))

        val wired = outs.firstOrNull { it.wired || it.usb }
        val bt = outs.firstOrNull { it.bluetooth && !it.type.contains("SCO") }
        put(
            if (wired == null) DiagItem(G_DEVICE, "Wired headphones", DStatus.UNTESTED, "No wired headphones connected. Plug them in and run again.")
            else DiagItem(G_DEVICE, "Wired headphones", DStatus.INFO, "Detected: ${wired.type}. Use 'Test tone' in the next section while connected and confirm by ear; SONIQ does not auto-confirm audible output.")
        )
        put(
            if (bt == null) DiagItem(G_DEVICE, "Bluetooth headphones", DStatus.UNTESTED, "No Bluetooth audio device connected. Connect one and run again.")
            else DiagItem(G_DEVICE, "Bluetooth headphones", DStatus.INFO, "Detected: ${bt.name.ifBlank { bt.type }}. Latency is higher over Bluetooth; effects run before the Bluetooth encoder so they apply to SONIQ's own playback.")
        )
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        put(DiagItem(G_DEVICE, "Battery optimisation", DStatus.INFO,
            if (pm.isIgnoringBatteryOptimizations(ctx.packageName)) "SONIQ is exempt from battery optimisation (good)."
            else "SONIQ is subject to battery optimisation. On MIUI also enable Autostart and set Battery saver to 'No restrictions' (Settings screen has shortcuts)."))
    }

    private suspend fun dspSelfTest() {
        clear(G_DSP)
        val rate = 48000
        val txt = withContext(Dispatchers.Default) { SoniqRuntime.engine.selfTest(rate) }
        txt.lines().filter { it.isNotBlank() }.forEach { line ->
            val p = line.split("\t")
            if (p.size >= 3) put(DiagItem(G_DSP, p[1], if (p[0] == "PASS") DStatus.PASS else DStatus.FAIL, p[2]))
        }
    }

    /** Plays a 1 kHz tone through SONIQ's player and checks the engine's output meters and playhead. */
    private suspend fun ownPlayback() {
        clear(G_OWN)
        val player = SoniqRuntime.player
        val engine = SoniqRuntime.engine
        try {
            val tone = toneShorts(1000.0, 0.25, 48000, 2.0)
            withContext(Dispatchers.Main) { player.loadPcm("SONIQ test tone", tone, tone.size / 2, 48000, true) }
            val buf = FloatArray(20)
            var peak = 0f
            val t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < 1500) { engine.meters(buf); peak = maxOf(peak, buf[0], buf[1]); delay(50) }
            val pos = engine.position()
            val info = engine.info()
            val ok = pos > 0.8 && peak > 0.05f
            put(DiagItem(G_OWN, "Oboe stream + DSP chain output", if (ok) DStatus.PASS else DStatus.FAIL,
                "playhead advanced to %.2f s; engine output peak %.1f dBFS (expected about -12 dBFS). Whether sound is audible on the speaker/headphones must be confirmed by ear.".format(pos, db(peak.toDouble()))))
            put(DiagItem(G_OWN, "Stream details", DStatus.INFO, info.replace("\n", ", ")))
            val sid = engine.sessionId()
            put(DiagItem(G_OWN, "Audio session of SONIQ's stream", DStatus.INFO, "session id $sid (platform effects can also be attached to it)"))
        } catch (t: Throwable) {
            put(DiagItem(G_OWN, "Oboe stream + DSP chain output", DStatus.FAIL, "${t.javaClass.simpleName}: ${t.message}"))
        } finally { player.stop() }
        put(DiagItem(G_OWN, "Per-effect output on own playback", DStatus.INFO,
            "8D, 3D surround, echo, reverb, bass, treble, vocal, widening, EQ, compression and loudness are each verified by a measurement in the DSP section above (same code as live playback)."))
    }

    private data class EffectProbe(
        val enabledReadback: Boolean? = null,
        val parameterReadback: String = "No parameter write was attempted.",
        val parametersApplied: Boolean = false,
    )

    private fun <T : AudioEffect> probeEffect(
        group: String,
        name: String,
        sessionId: Int,
        create: () -> T,
        probe: (T) -> EffectProbe,
    ) {
        var effect: T? = null
        try {
            val created = create()
            effect = created
            put(DiagItem(group, "$name - EFFECT_CREATED", DStatus.INFO, "Android accepted effect construction."))
            put(DiagItem(group, "$name - SESSION_ATTACHED", DStatus.UNTESTED,
                "Session id $sessionId was passed to the constructor; Android exposes no attachment readback."))
            val result = probe(created)
            put(DiagItem(group, "$name - EFFECT_ENABLED",
                if (result.enabledReadback == null) DStatus.UNTESTED else DStatus.INFO,
                result.enabledReadback?.let { "enabled readback=$it" } ?: "Enable state was not changed or read in this probe."))
            put(DiagItem(group, "$name - PARAMETERS_APPLIED",
                if (result.parametersApplied) DStatus.INFO else DStatus.UNTESTED,
                result.parameterReadback))
        } catch (e: Exception) {
            val detail = "${e.javaClass.simpleName}: ${e.message.orEmpty()}"
            if (effect == null) {
                put(DiagItem(group, "$name - EFFECT_CREATED", DStatus.FAIL, detail))
                put(DiagItem(group, "$name - SESSION_ATTACHED", DStatus.UNTESTED, "Effect creation failed before attachment could be assessed."))
                put(DiagItem(group, "$name - EFFECT_ENABLED", DStatus.UNTESTED, "Effect creation failed before enable could be assessed."))
                put(DiagItem(group, "$name - PARAMETERS_APPLIED", DStatus.UNTESTED, "Effect creation failed before parameter application."))
            } else {
                put(DiagItem(group, "$name - EFFECT_ENABLED / PARAMETERS_APPLIED", DStatus.FAIL, detail))
            }
        } finally {
            try {
                effect?.release()
                if (effect != null) put(DiagItem(group, "$name - RESOURCE_RELEASED", DStatus.INFO, "Probe effect released."))
            } catch (e: Exception) {
                put(DiagItem(group, "$name - RESOURCE_RELEASED", DStatus.FAIL, "${e.javaClass.simpleName}: ${e.message.orEmpty()}"))
            }
        }
    }

    private fun platformProbe(ctx: Context) {
        clear(G_PLATFORM)
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val sid = am.generateAudioSessionId()
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(8192).setSessionId(sid).build()
        } catch (t: Throwable) { null }
        val id = track?.audioSessionId ?: sid

        put(DiagItem(G_PLATFORM, "API_AVAILABLE", DStatus.INFO,
            "AudioEffect APIs are present for Android API ${Build.VERSION.SDK_INT}; effect implementations and supported controls vary by device."))
        put(DiagItem(G_PLATFORM, "Effects installed on this device", DStatus.INFO,
            PlatformEffects.listInstalledEffects().joinToString("; ").ifBlank { "none reported" }))
        probeEffect(G_PLATFORM, "Equalizer", id, { Equalizer(0, id) }) { e ->
            e.enabled = true
            val band = 0.toShort()
            val current = e.getBandLevel(band)
            e.setBandLevel(band, current)
            EffectProbe(e.enabled, "${e.numberOfBands} bands; range ${e.bandLevelRange[0]}..${e.bandLevelRange[1]} mB; band 0 readback=${e.getBandLevel(band)} mB", true)
        }
        probeEffect(G_PLATFORM, "Bass Boost", id, { BassBoost(0, id) }) { b ->
            val supported = b.strengthSupported
            if (!supported) throw IllegalStateException("strength not supported")
            b.setStrength(600)
            EffectProbe(parameterReadback = "strength supported=$supported, readback=${b.roundedStrength}", parametersApplied = true)
        }
        probeEffect(G_PLATFORM, "Virtualizer", id, { Virtualizer(0, id) }) { v ->
            val supported = v.strengthSupported
            if (!supported) throw IllegalStateException("strength not supported")
            v.setStrength(600)
            EffectProbe(parameterReadback = "strength supported=$supported, readback=${v.roundedStrength}", parametersApplied = true)
        }
        probeEffect(G_PLATFORM, "Loudness Enhancer", id, { LoudnessEnhancer(id) }) { l ->
            l.setTargetGain(600)
            EffectProbe(parameterReadback = "target gain readback=${l.targetGain} mB", parametersApplied = true)
        }
        if (Build.VERSION.SDK_INT >= 28) probeEffect(G_PLATFORM, "Dynamics Processing", id, { DynamicsProcessing(id) }) { d ->
            d.enabled = true
            EffectProbe(d.enabled, "Dynamics Processing enabled readback=${d.enabled}; parameter DSP output not measured.")
        } else put(DiagItem(G_PLATFORM, "Dynamics Processing - API_AVAILABLE", DStatus.UNTESTED, "Requires Android 9+"))
        probeEffect(G_PLATFORM, "Preset Reverb (output mix only)", 0, { PresetReverb(0, 0) }) {
            EffectProbe(parameterReadback = "Session 0 object created; no audio output measurement.")
        }
        put(DiagItem(G_PLATFORM, "Global session 0", DStatus.INFO, SoniqRuntime.platform.probeGlobalSession() +
            ". Deprecated since Android 9; 'accepted' does not mean audible - most ROMs ignore it."))
        put(DiagItem(G_PLATFORM, "AUDIO_CHANGE_VERIFIED", DStatus.UNTESTED,
            "No controlled loopback comparison was performed. API creation and parameter readback do not prove an audio change."))
        put(DiagItem(G_PLATFORM, "DEVICE_VERIFIED", DStatus.UNTESTED,
            "This probe does not verify audible results on this physical output route."))
        track?.release()
    }

    private fun appsStatus(ctx: Context) {
        clear(G_APPS)
        val seen = SoniqRuntime.platform.seenPackages.value
        apps.forEach { a ->
            val installed = try { ctx.packageManager.getPackageInfo(a.pkg, 0); true } catch (e: PackageManager.NameNotFoundException) { false }
            val title = "${a.label} - effect session"
            put(
                when {
                    !installed -> DiagItem(G_APPS, title, DStatus.UNTESTED, "${a.label} is not installed on this device.")
                    a.pkg in seen -> DiagItem(G_APPS, title, DStatus.INFO, "${a.label} announced its audio session. This only confirms Android exposed a session; effect attachment and audible processing are not verified. Custom 8D/echo/reverb are not available on another app's samples.")
                    else -> DiagItem(G_APPS, title, DStatus.UNTESTED, "${a.label} has not announced an audio session. Turn SONIQ on, start playback in ${a.label}, then run again. If it never announces, platform effects cannot reach it.")
                }
            )
            ensureCapturePlaceholder(a)
        }
        put(DiagItem(G_APPS, "Why not 8D on Spotify?", DStatus.INFO,
            "Android lets normal apps attach only the platform effects to another app's session, and only if that app shares the session. 8D/echo/reverb/3D need custom DSP on the audio samples, which only SONIQ's own player (or a capture-and-replay path, see diagnostics) can provide."))
    }

    private fun ensureCapturePlaceholder(a: TargetApp) {
        val exists = items.value.any { it.group == G_CAPTURE && it.title == "${a.label} - playback capture" }
        if (!exists) put(DiagItem(G_CAPTURE, "${a.label} - playback capture", DStatus.UNTESTED,
            "Start playing ${a.label} (and only it), run the capture session, then press its Test button."))
    }
}
