package com.soniq.app.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.soniq.app.SoniqRuntime
import com.soniq.app.audio.P
import com.soniq.app.service.SoniqService

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val s by SoniqRuntime.settings.collectAsState()
    val svc by SoniqRuntime.serviceRunning.collectAsState()
    val sessions by SoniqRuntime.platform.sessions.collectAsState()
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
    val exempt = pm.isIgnoringBatteryOptimizations(ctx.packageName)
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp))

        SectionTitle("Effects for other apps")
        GlassCard {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Android audio effects", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (s.on(P.MASTER)) "SONIQ is enabled" else "SONIQ is OFF; system effects are released",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (s.on(P.MASTER)) C.Good else C.Warn
                    )
                }
                Switch(
                    checked = s.on(P.MASTER),
                    onCheckedChange = { enabled ->
                        SoniqRuntime.setMaster(enabled)
                    }
                )
            }
            Text(
                "No downloaded songs, ADB, or capture prompt needed. Turn SONIQ on, then play music in another app. SONIQ automatically attaches Android's EQ, bass, dynamics and virtualizer effects when that app announces its audio session.",
                style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                when {
                    !s.on(P.MASTER) -> "SONIQ is OFF. Turn it on to attempt platform effects. System-wide audio changes are never assumed from API object creation."
                    sessions.any { it.sessionId == 0 } ->
                        "An effect instance was accepted on Android's output mix. Audio processing is NOT verified; use a controlled signal comparison."
                    sessions.isEmpty() -> "No compatible app session is attached right now. Start playback in another app."
                    else -> "Attached app sessions: ${sessions.joinToString { it.pkg }}"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (sessions.isNotEmpty()) C.Warn else C.Muted,
                modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                "SONIQ tries Android's global output effect when enabled, which may affect all device audio and may be ignored by MIUI. If unavailable, it uses app sessions that are announced. Custom 8D, echo and reverb remain in SONIQ's own player only.",
                style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 6.dp)
            )
            }

        SectionTitle("Output")
        GlassCard {
            NeonSlider("Output gain", s[P.OUTPUT_GAIN_DB], -24f..6f, { "%+.1f dB".format(it) }, { SoniqRuntime.set(P.OUTPUT_GAIN_DB, it) })
            Text("A soft-knee limiter always protects the output stage of SONIQ's player from clipping.", style = MaterialTheme.typography.bodySmall, color = C.Muted)
        }

        SectionTitle("Background operation")
        GlassCard {
            Row {
                Column(Modifier.weight(1f)) {
                    Text("Foreground service", style = MaterialTheme.typography.titleMedium)
                    Text(if (svc) "Running (notification with quick actions)" else "Stopped", style = MaterialTheme.typography.bodySmall, color = if (svc) C.Good else C.Muted)
                }
                Button(
                    onClick = { if (svc) SoniqService.stop(ctx) else SoniqService.start(ctx) },
                    colors = ButtonDefaults.buttonColors(containerColor = C.SurfaceHi)
                ) { Text(if (svc) "Stop" else "Start") }
            }
            Spacer(Modifier.height(12.dp))
            Text("Battery optimisation: ${if (exempt) "SONIQ is exempt" else "SONIQ may be stopped in the background"}", style = MaterialTheme.typography.bodyMedium, color = if (exempt) C.Good else C.Warn)
            OutlinedButton(
                onClick = {
                    try {
                        ctx.startActivity(Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
                    } catch (e: Exception) {
                        ctx.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            ) { Text("Disable battery optimisation") }
            OutlinedButton(
                onClick = { openMiuiAutostart(ctx) },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            ) { Text("Xiaomi: open Autostart settings") }
            Text(
                "On Xiaomi/MIUI also set SONIQ's battery saver to 'No restrictions' and lock the app in the recent-apps screen, otherwise MIUI may kill the service.",
                style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 6.dp)
            )
            if (Build.VERSION.SDK_INT >= 33) {
                OutlinedButton(
                    onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) { Text("Allow notifications") }
            }
        }

        SectionTitle("What SONIQ can and cannot do")
        GlassCard {
            Text(
                "SONIQ is an ordinary Android app without root. Android's audio-effect session contract is the no-capture way to affect other apps.\n\n" +
                    "- In SONIQ's own player: every effect is real DSP on the audio samples.\n" +
                    "- Other apps: only Android platform effects (equalizer, bass boost, virtualizer, loudness, dynamics), and only when that app shares its audio session. MIUI and the app decide whether this works.\n" +
                    "- Custom 8D, echo and reverb need SONIQ to receive and process audio samples. Android does not provide a normal app with a universal no-root audio hook, so these effects apply only to SONIQ's own player.\n\n" +
                    "The Compatibility screen measures supported behaviors; enabling a service does not prove a device effect is audible.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        SectionTitle("About")
        Text("SONIQ 0.1.0-alpha. Features marked UNTESTED have not been run on a device.", style = MaterialTheme.typography.bodySmall, color = C.Muted)
        Spacer(Modifier.height(24.dp))
    }
}

private fun openMiuiAutostart(ctx: Context) {
    val tries = listOf(
        Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
        Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
        Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")),
    )
    for (i in tries) {
        try { ctx.startActivity(i); return } catch (_: Exception) { }
    }
}
