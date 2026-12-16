package com.soniq.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.soniq.app.SoniqRuntime
import com.soniq.app.audio.P

@Composable
fun EqualizerScreen() {
    val s by SoniqRuntime.settings.collectAsState()
    val meters by SoniqRuntime.player.meters.collectAsState()
    val on = s.on(P.EQ_ENABLE)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Equalizer", style = MaterialTheme.typography.headlineMedium)
                Text("10-band parametric peaking filters, Q 1.41, +/-12 dB", style = MaterialTheme.typography.bodySmall, color = C.Muted)
            }
            Switch(checked = on, onCheckedChange = { SoniqRuntime.set(P.EQ_ENABLE, if (it) 1f else 0f) }, colors = neonSwitchColors())
        }
        GlassCard(Modifier.padding(top = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(250.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                for (i in 0 until P.EQ_BANDS) {
                    Column(Modifier.weight(1f).height(250.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("%+.0f".format(s[P.eqBand(i)]), style = MaterialTheme.typography.labelSmall, color = if (on) C.Cyan else C.Muted)
                        VSlider(
                            s[P.eqBand(i)], -12f, 12f, { SoniqRuntime.set(P.eqBand(i), it) },
                            Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), enabled = on
                        )
                        val f = P.EQ_FREQS[i]
                        Text(if (f >= 1000) "${f / 1000}k" else "$f", style = MaterialTheme.typography.labelSmall, color = C.Muted)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { for (i in 0 until P.EQ_BANDS) SoniqRuntime.set(P.eqBand(i), 0f) },
                colors = ButtonDefaults.buttonColors(containerColor = C.SurfaceHi), modifier = Modifier.weight(1f)
            ) { Text("Flat") }
        }
        SectionTitle("Output spectrum")
        GlassCard {
            Spectrum(meters, height = 120)
        }
        Text(
            "Other apps: the same curve is sent to Android's Dynamics Processing pre-EQ (10 bands) when an app shares its audio session, " +
                "or to the device Equalizer (usually 5 bands, interpolated). Whether your phone honours it is shown on the Compatibility screen.",
            style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 12.dp, bottom = 24.dp)
        )
    }
}
