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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.soniq.app.SoniqRuntime
import com.soniq.app.audio.P
import com.soniq.app.service.SoniqService
import com.soniq.app.service.SystemWideService

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val s by SoniqRuntime.settings.collectAsState()
    val svc by SoniqRuntime.serviceRunning.collectAsState()
    val wideRunning by SystemWideService.running.collectAsState()
    val wideState by SystemWideService.state.collectAsState()
    val sources by SystemWideService.sources.collectAsState()
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
    val exempt = pm.isIgnoringBatteryOptimizations(ctx.packageName)
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var showDumpSetup by remember { mutableStateOf(false) }
    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK && result.data != null) {
            SystemWideService.start(ctx, result.resultCode, result.data!!)
        }
    }
    val requestProjection = {
        val manager = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }
    val recordAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) requestProjection()
    }
    val dumpGranted = androidx.core.content.ContextCompat.checkSelfPermission(ctx, "android.permission.DUMP") ==
        android.content.pm.PackageManager.PERMISSION_GRANTED

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp))

        SectionTitle("System-wide mode")
        GlassCard {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Process audio from other apps", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (wideRunning) "Running with Android audio-capture consent" else "Off",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (wideRunning) C.Good else C.Muted
                    )
                }
                Switch(
                    checked = wideRunning,
                    onCheckedChange = { enabled ->
                        if (!enabled) {
                            SystemWideService.stop(ctx)
                        } else if (!dumpGranted) {
                            showDumpSetup = true
                        } else if (androidx.core.content.ContextCompat.checkSelfPermission(
                                ctx, Manifest.permission.RECORD_AUDIO
                            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            requestProjection()
                        }
                    }
                )
            }
            Text(
                "SONIQ captures only audio that Android allows, processes it with the current DSP settings, and attempts to mute only sessions that produced captured audio. Protected or silent sessions are left audible and are not replayed.",
                style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 8.dp)
            )
            Text(wideState, style = MaterialTheme.typography.bodyMedium, color = C.Cyan, modifier = Modifier.padding(top = 8.dp))
            sources.forEach { (name, status) ->
                Text("$name: $status", style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 6.dp))
            }
            if (showDumpSetup || !dumpGranted) {
                Text(
                    "إعداد مطلوب قبل التشغيل:\n١) فعّل تصحيح USB على الهاتف، وصّله بهذا الكمبيوتر ووافق على رسالة السماح.\n٢) نفّذ الأمر التالي من الكمبيوتر:\n",
                    style = MaterialTheme.typography.bodyMedium, color = C.Warn, modifier = Modifier.padding(top = 12.dp)
                )
                Text(
                    "adb shell pm grant com.soniq.app android.permission.DUMP",
                    style = MaterialTheme.typography.bodySmall, color = C.Cyan
                )
                Text(
                    "أغلق SONIQ وافتحه ثم فعّل الوضع ووافق على نافذة Android لمشاركة الصوت. إذن DUMP مطلوب لقراءة معرفات جلسات التشغيل. التطبيقات التي تمنع الالتقاط ستظل مسموعة كما هي، بلا معالجة أو كتم.",
                    style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 6.dp)
                )
                OutlinedButton(
                    onClick = {
                        val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(
                            android.content.ClipData.newPlainText(
                                "SONIQ DUMP grant",
                                "adb shell pm grant com.soniq.app android.permission.DUMP"
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) { Text("نسخ أمر ADB") }
            }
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
                "SONIQ is an ordinary Android app without root. System-wide mode uses Android's user-approved playback capture; it is not a universal audio hook.\n\n" +
                    "- In SONIQ's own player: every effect is real DSP on the audio samples.\n" +
                    "- Other apps: only Android platform effects (equalizer, bass boost, virtualizer, loudness, dynamics), and only when that app shares its audio session. MIUI and the app decide whether this works.\n" +
                    "- System-wide mode can run SONIQ's DSP only for audio Android exposes to AudioPlaybackCapture. Apps that block capture stay audible and unprocessed. DUMP plus a session mute effect is required to suppress the original; Android/MIUI may reject or ignore that effect, so duplicate-free playback must be verified on your device.\n\n" +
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
