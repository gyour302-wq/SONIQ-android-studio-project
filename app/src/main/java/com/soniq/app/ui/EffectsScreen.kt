package com.soniq.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.soniq.app.SoniqRuntime
import com.soniq.app.audio.P
import com.soniq.app.audio.Settings

private class Sl(val id: Int, val label: String, val min: Float, val max: Float, val fmt: (Float) -> String)
private class Fx(val title: String, val enable: Int, val everywhere: Boolean, val note: String?, val sliders: List<Sl>)

private val pct = { v: Float -> "${(v * 100).toInt()}%" }
private val db = { v: Float -> "%+.1f dB".format(v) }

private val EFFECTS = listOf(
    Fx("8D Audio", P.E8D_ENABLE, false, "Needs custom DSP on the audio samples.", listOf(
        Sl(P.E8D_INTENSITY, "Intensity", 0f, 1f, pct),
        Sl(P.E8D_PERIOD, "Rotation period", 2f, 30f, { "%.0f s".format(it) }))),
    Fx("3D Surround", P.SURR3D_ENABLE, true, "Other apps: only through the device's own Virtualizer, if it has one.", listOf(
        Sl(P.SURR3D_AMOUNT, "Amount", 0f, 1f, pct))),
    Fx("Virtual Surround", P.VSURR_ENABLE, true, "Other apps: only through the device's own Virtualizer, if it has one.", listOf(
        Sl(P.VSURR_AMOUNT, "Amount", 0f, 1f, pct))),
    Fx("Echo", P.ECHO_ENABLE, false, "Needs custom DSP on the audio samples.", listOf(
        Sl(P.ECHO_DELAY, "Delay", 50f, 1000f, { "%.0f ms".format(it) }),
        Sl(P.ECHO_FEEDBACK, "Feedback", 0f, 0.9f, pct),
        Sl(P.ECHO_MIX, "Mix", 0f, 1f, pct))),
    Fx("Reverb", P.REVERB_ENABLE, false, "Android's reverb cannot be attached to another app's audio.", listOf(
        Sl(P.REVERB_ROOM, "Room size", 0f, 1f, pct),
        Sl(P.REVERB_DAMP, "Damping", 0f, 1f, pct),
        Sl(P.REVERB_MIX, "Mix", 0f, 1f, pct))),
    Fx("Bass Boost", P.BASS_ENABLE, true, null, listOf(
        Sl(P.BASS_DB, "Boost", 0f, 15f, { "+%.1f dB".format(it) }),
        Sl(P.BASS_FREQ, "Corner frequency (SONIQ player)", 40f, 200f, { "%.0f Hz".format(it) }))),
    Fx("Treble Enhancement", P.TREBLE_ENABLE, true, null, listOf(
        Sl(P.TREBLE_DB, "Boost", 0f, 12f, { "+%.1f dB".format(it) }))),
    Fx("Stereo Widening", P.WIDEN_ENABLE, false, "No Android platform equivalent for other apps.", listOf(
        Sl(P.WIDEN_AMOUNT, "Width", 0f, 2f, { "%.0f%%".format(it * 100) }))),
    Fx("Vocal Enhancement", P.VOCAL_ENABLE, true, "In other apps this is approximated with equalizer bands.", listOf(
        Sl(P.VOCAL_AMOUNT, "Amount", 0f, 1f, pct))),
    Fx("Dynamic Compression", P.COMP_ENABLE, true, "In other apps via Dynamics Processing, if the device supports it.", listOf(
        Sl(P.COMP_THRESH, "Threshold", -60f, 0f, { "%.0f dB".format(it) }),
        Sl(P.COMP_RATIO, "Ratio", 1f, 20f, { "%.1f : 1".format(it) }),
        Sl(P.COMP_ATTACK, "Attack", 1f, 100f, { "%.0f ms".format(it) }),
        Sl(P.COMP_RELEASE, "Release", 20f, 1000f, { "%.0f ms".format(it) }),
        Sl(P.COMP_MAKEUP, "Make-up gain", 0f, 24f, { "+%.0f dB".format(it) }))),
    Fx("Loudness Enhancement", P.LOUD_ENABLE, true, "Gain into a soft-knee limiter. In other apps via Loudness Enhancer / limiter.", listOf(
        Sl(P.LOUD_GAIN, "Gain", 0f, 12f, { "+%.1f dB".format(it) }))),
)

@Composable
fun EffectsScreen() {
    val s by SoniqRuntime.settings.collectAsState()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Effects Studio", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp))
        Text(
            "Every effect below is real DSP. Chips show where it can actually run: your music in SONIQ's player, and/or other apps via Android platform effects.",
            style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(bottom = 12.dp)
        )
        EFFECTS.forEach { fx ->
            EffectCard(
                title = fx.title,
                scope = if (fx.everywhere) "SONIQ player + compatible apps" else "SONIQ player only",
                scopeColor = if (fx.everywhere) C.Cyan else C.Purple,
                enabled = s.on(fx.enable), onToggle = { SoniqRuntime.set(fx.enable, if (it) 1f else 0f) }
            ) {
                fx.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(bottom = 4.dp)) }
                fx.sliders.forEach { sl ->
                    NeonSlider(sl.label, s[sl.id], sl.min..sl.max, sl.fmt, { SoniqRuntime.set(sl.id, it) }, enabled = s.on(fx.enable))
                }
            }
        }
        Button(
            onClick = { SoniqRuntime.applySettings(Settings().with(P.MASTER, s[P.MASTER]).with(P.OUTPUT_GAIN_DB, s[P.OUTPUT_GAIN_DB]), null) },
            colors = ButtonDefaults.buttonColors(containerColor = C.SurfaceHi), modifier = Modifier.fillMaxWidth()
        ) { Text("Reset all effects") }
        Spacer(Modifier.height(24.dp))
    }
}
