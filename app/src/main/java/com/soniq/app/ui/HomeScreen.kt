package com.soniq.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soniq.app.SoniqRuntime
import com.soniq.app.audio.P
import com.soniq.app.audio.Presets
import com.soniq.app.audio.Route
import androidx.compose.runtime.collectAsState

@Composable
fun HomeScreen() {
    val s by SoniqRuntime.settings.collectAsState()
    val preset by SoniqRuntime.presetName.collectAsState()
    val outs by SoniqRuntime.outputs.collectAsState()
    val sessions by SoniqRuntime.platform.sessions.collectAsState()
    val svc by SoniqRuntime.serviceRunning.collectAsState()
    val meters by SoniqRuntime.player.meters.collectAsState()
    val pl by SoniqRuntime.player.state.collectAsState()
    val on = s.on(P.MASTER)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) SoniqRuntime.player.load(uri)
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("SONIQ", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 8.dp))
        Text("Audio enhancement engine", style = MaterialTheme.typography.bodySmall, color = C.Muted)

        Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PowerOrb(on, { SoniqRuntime.setMaster(!on) })
            Text(if (on) "ON" else "OFF", style = MaterialTheme.typography.headlineMedium, color = if (on) C.Cyan else C.Muted, modifier = Modifier.padding(top = 12.dp))
            Text("Current mode: ${preset ?: "Custom"}", style = MaterialTheme.typography.bodyMedium, color = C.Text)
            Text(Route.summary(outs), style = MaterialTheme.typography.bodySmall, color = C.Muted)
        }

        GlassCard {
            WaveBackdrop(level = maxOf(meters[0], meters[1]))
            Spectrum(meters, Modifier.padding(top = 8.dp))
            Text("Live output of SONIQ's own player. It shows nothing for other apps' audio.", style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 8.dp))
        }

        SectionTitle("Quick controls")
        GlassCard {
            NeonSlider("8D intensity", s[P.E8D_INTENSITY], 0f..1f, { "${(it * 100).toInt()}%" }, {
                SoniqRuntime.set(P.E8D_INTENSITY, it); SoniqRuntime.set(P.E8D_ENABLE, if (it > 0.01f) 1f else 0f)
            })
            NeonSlider("Bass", s[P.BASS_DB], 0f..15f, { "+%.0f dB".format(it) }, {
                SoniqRuntime.set(P.BASS_DB, it); SoniqRuntime.set(P.BASS_ENABLE, if (it > 0.05f) 1f else 0f)
            })
            NeonSlider("Reverb", s[P.REVERB_MIX], 0f..1f, { "${(it * 100).toInt()}%" }, {
                SoniqRuntime.set(P.REVERB_MIX, it); SoniqRuntime.set(P.REVERB_ENABLE, if (it > 0.01f) 1f else 0f)
            })
            Text("8D and reverb run in SONIQ's player only. EQ, bass and selected spatial effects can attach to other apps when Android exposes their audio session.", style = MaterialTheme.typography.bodySmall, color = C.Muted)
        }

        SectionTitle("Quick presets")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Presets.builtIn) { p ->
                val sel = preset == p.name
                Text(
                    p.name, style = MaterialTheme.typography.titleSmall, color = if (sel) C.Black else C.Text,
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(if (sel) C.Cyan else C.Surface)
                        .border(1.dp, if (sel) C.Cyan else C.Hairline, RoundedCornerShape(50))
                        .clickable { SoniqRuntime.applySettings(p.applyTo(s), p.name) }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }

        SectionTitle("Your music")
        GlassCard {
            Text(if (pl.title.isBlank()) "No file loaded" else pl.title, style = MaterialTheme.typography.titleMedium)
            if (pl.loading) Text("Decoding...", style = MaterialTheme.typography.bodySmall, color = C.Warn)
            pl.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = C.Bad) }
            var drag by remember { mutableStateOf<Float?>(null) }
            val dur = pl.duration.toFloat().coerceAtLeast(0.1f)
            Slider(
                value = drag ?: pl.position.toFloat().coerceIn(0f, dur), onValueChange = { drag = it },
                onValueChangeFinished = { drag?.let { SoniqRuntime.player.seek(it.toDouble()) }; drag = null },
                valueRange = 0f..dur, enabled = pl.loaded || pl.duration > 1.0,
                colors = SliderDefaults.colors(thumbColor = C.Cyan, activeTrackColor = C.Purple, inactiveTrackColor = C.SurfaceHi)
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${fmt(pl.position)} / ${fmt(pl.duration)}", style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.weight(1f))
                IconButton(onClick = { SoniqRuntime.player.toggle() }, enabled = pl.loaded || pl.duration > 0.5) {
                    Icon(if (pl.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = if (pl.playing) "Pause" else "Play", tint = C.Cyan)
                }
                Button(onClick = { picker.launch(arrayOf("audio/*")) }, colors = ButtonDefaults.buttonColors(containerColor = C.Purple)) { Text("Open audio") }
            }
            Text(
                if (on) "Effects are applied to this player." else "SONIQ is OFF: this player outputs the original audio.",
                style = MaterialTheme.typography.bodySmall, color = C.Muted
            )
        }

        SectionTitle("Status")
        GlassCard {
            StatusRow("Foreground service", if (svc) "Running" else "Stopped", if (svc) C.Good else C.Muted)
            StatusRow("SONIQ player", if (pl.playing) "Playing through DSP" else "Idle", if (pl.playing) C.Good else C.Muted)
            StatusRow(
                "Other apps", when {
                    !on -> "SONIQ is OFF — system effects are released"
                    sessions.any { it.sessionId == 0 } -> "Output-mix API accepted; audio unverified"
                    sessions.isEmpty() -> "No app has shared an audio session"
                    sessions.any { view -> view.reports.any { it.stage == com.soniq.app.audio.PlatformEffects.Stage.PARAMETERS_APPLIED && it.status == com.soniq.app.audio.PlatformEffects.Status.ACCEPTED } } ->
                        "Platform parameters accepted; audio unverified"
                    else -> "Sessions observed; no active effect path"
                },
                C.Warn
            )
            Text(
                "SONIQ can attach Android platform effects to other apps that expose their audio session. Custom DSP effects remain in SONIQ's player. See Settings and Compatibility for status.",
                style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 6.dp)
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun StatusRow(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = C.Muted)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = color, textAlign = TextAlign.End, modifier = Modifier.padding(start = 16.dp))
    }
}

fun fmt(sec: Double): String {
    val t = sec.toInt().coerceAtLeast(0)
    return "%d:%02d".format(t / 60, t % 60)
}
