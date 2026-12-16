package com.soniq.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.soniq.app.SoniqRuntime
import com.soniq.app.diag.CaptureService
import com.soniq.app.diag.DStatus
import com.soniq.app.diag.DiagItem
import com.soniq.app.diag.Diagnostics
import kotlinx.coroutines.launch

@Composable
fun CompatScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by Diagnostics.items.collectAsState()
    val running by Diagnostics.running.collectAsState()
    val capActive by CaptureService.running.collectAsState()
    val sessions by SoniqRuntime.platform.sessions.collectAsState()
    val events by SoniqRuntime.platform.log.collectAsState()

    val capLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == Activity.RESULT_OK && data != null) CaptureService.start(ctx, r.resultCode, data)
        else Diagnostics.put(DiagItem(Diagnostics.G_CAPTURE, "Screen-capture consent", DStatus.UNTESTED, "Consent was not given, so capture tests did not run."))
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val mgr = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            capLauncher.launch(mgr.createScreenCaptureIntent())
        } else Diagnostics.put(DiagItem(Diagnostics.G_CAPTURE, "Microphone permission", DStatus.FAIL, "RECORD_AUDIO was denied. Android requires it for playback capture."))
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Device Compatibility", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp))
        Text(
            "Nothing here is assumed. Green means a measurement or an explicit platform confirmation. Amber means it was not tested and why. Red shows the reason.",
            style = MaterialTheme.typography.bodySmall, color = C.Muted
        )

        Column(Modifier.padding(top = 12.dp)) {
            Button(
                onClick = { scope.launch { Diagnostics.runLocal(ctx) } }, enabled = !running, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = C.Purple)
            ) { Text(if (running) "Running tests..." else "Run local tests") }
            if (running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp), color = C.Cyan, trackColor = C.SurfaceHi)
            Text(
                "Local tests play a short 1 kHz tone through SONIQ (turn the volume down first) and run the DSP measurements.",
                style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 4.dp)
            )
            if (!capActive) {
                OutlinedButton(
                    onClick = {
                        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            val mgr = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            capLauncher.launch(mgr.createScreenCaptureIntent())
                        } else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                ) { Text("Start capture tests (needs your consent)") }
            } else {
                Text("Capture session active. Play music in ONE app, then press its test button.", style = MaterialTheme.typography.bodyMedium, color = C.Cyan, modifier = Modifier.padding(top = 8.dp))
                Diagnostics.apps.forEach { a ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(a.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                        TextButton(onClick = { CaptureService.testApp(ctx, a.pkg) }) { Text("Test capture") }
                    }
                }
                OutlinedButton(onClick = { CaptureService.stop(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("End capture session") }
            }
        }

        val pass = items.count { it.status == DStatus.PASS }
        val fail = items.count { it.status == DStatus.FAIL }
        val untested = items.count { it.status == DStatus.UNTESTED }
        if (items.isNotEmpty()) {
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("$pass passed", C.Good); Chip("$fail failed", C.Bad); Chip("$untested untested", C.Warn)
            }
        } else {
            Text("No tests have been run yet, so every feature is currently UNTESTED.", style = MaterialTheme.typography.bodyMedium, color = C.Warn, modifier = Modifier.padding(top = 14.dp))
        }

        Diagnostics.groups.forEach { g ->
            val rows = items.filter { it.group == g }
            if (rows.isNotEmpty()) {
                SectionTitle(g)
                rows.forEach { DiagRow(it) }
            }
        }

        SectionTitle("Audio sessions announced by other apps")
        GlassCard {
            if (sessions.isEmpty()) Text("None yet. Turn SONIQ on, then start playback in another app.", style = MaterialTheme.typography.bodyMedium, color = C.Muted)
            sessions.forEach { sv ->
                Text("${sv.pkg}  (session ${sv.sessionId})", style = MaterialTheme.typography.titleMedium)
                sv.reports.forEach { r ->
                    val col = when (r.status) {
                        com.soniq.app.audio.PlatformEffects.Status.ACCEPTED -> C.Warn
                        com.soniq.app.audio.PlatformEffects.Status.FAILED -> C.Bad
                        com.soniq.app.audio.PlatformEffects.Status.UNSUPPORTED -> C.Muted
                        com.soniq.app.audio.PlatformEffects.Status.NOT_TESTED -> C.Warn
                    }
                    val statusLabel = when (r.status) {
                        com.soniq.app.audio.PlatformEffects.Status.ACCEPTED -> "API ACCEPTED"
                        com.soniq.app.audio.PlatformEffects.Status.FAILED -> "FAILED"
                        com.soniq.app.audio.PlatformEffects.Status.UNSUPPORTED -> "UNSUPPORTED"
                        com.soniq.app.audio.PlatformEffects.Status.NOT_TESTED -> "NOT TESTED"
                    }
                    Text("${r.stage.name}: $statusLabel: ${r.effect} - ${r.detail}", style = MaterialTheme.typography.bodySmall, color = col, modifier = Modifier.padding(start = 8.dp, top = 2.dp))
                }
                Spacer(Modifier.height(8.dp))
            }
            if (events.isNotEmpty()) {
                Text("Broadcast log", style = MaterialTheme.typography.titleSmall, color = C.Muted, modifier = Modifier.padding(top = 6.dp))
                events.take(8).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = C.Muted) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun DiagRow(it: DiagItem) {
    GlassCard(Modifier.padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(it.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
            Chip(it.status.name, statusColor(it.status))
        }
        Text(it.detail, style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 6.dp))
    }
}
