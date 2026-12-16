package com.soniq.app.ui

import android.net.Uri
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.soniq.app.SoniqRuntime
import com.soniq.app.studio.StudioModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen() {
    val ctx = LocalContext.current
    val src by StudioModel.source.collectAsState()
    val busy by StudioModel.busy.collectAsState()
    val msg by StudioModel.message.collectAsState()
    val tempo by StudioModel.tempo.collectAsState()
    val pitch by StudioModel.pitch.collectAsState()
    val trim by StudioModel.trim.collectAsState()
    val fx by StudioModel.applyEffects.collectAsState()
    val stems by StudioModel.stems.collectAsState()
    val prog by StudioModel.separationProgress.collectAsState()

    var model by remember { mutableStateOf<Uri?>(null) }
    var side by remember { mutableStateOf<Uri?>(null) }
    var pendingStem by remember { mutableStateOf<ShortArray?>(null) }

    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> StudioModel.importFile(ctx, u) } }
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { model = it }
    val pickSide = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { side = it }
    val exportMain = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { it?.let { u -> StudioModel.export(ctx, u) } }
    val exportStem = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { u ->
        val p = pendingStem
        if (u != null && p != null) StudioModel.exportPcm(ctx, u, p, 44100)
        pendingStem = null
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Audio Studio", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp))
        Text("Import a file, shape it, separate stems, export WAV. Works offline, not on Spotify or Anghami.", style = MaterialTheme.typography.bodySmall, color = C.Muted)

        SectionTitle("1  Import")
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(src?.title ?: "No file imported", style = MaterialTheme.typography.titleMedium)
                    src?.let { Text("%s, %d Hz".format(fmt(it.seconds), it.rate), style = MaterialTheme.typography.bodySmall, color = C.Muted) }
                }
                Button(onClick = { pickAudio.launch(arrayOf("audio/*")) }, enabled = busy == null, colors = ButtonDefaults.buttonColors(containerColor = C.Purple)) { Text("Import") }
            }
            busy?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = C.Warn, modifier = Modifier.padding(top = 8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp), color = C.Cyan, trackColor = C.SurfaceHi)
            }
            msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 8.dp)) }
        }

        val s = src
        if (s != null) {
            SectionTitle("2  Edit and export")
            GlassCard {
                NeonSlider("Playback speed (pitch kept)", tempo, 0.5f..2f, { "x%.2f".format(it) }, { StudioModel.tempo.value = it })
                NeonSlider("Pitch", pitch, -12f..12f, { "%+.1f st".format(it) }, { StudioModel.pitch.value = it })
                Text("Trim: ${fmt(trim.start * s.seconds)} to ${fmt(trim.endInclusive * s.seconds)}", style = MaterialTheme.typography.bodyMedium)
                RangeSlider(
                    value = trim, onValueChange = { StudioModel.trim.value = it }, valueRange = 0f..1f,
                    colors = SliderDefaults.colors(thumbColor = C.Cyan, activeTrackColor = C.Purple, inactiveTrackColor = C.SurfaceHi)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Apply SONIQ effects (current settings)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = fx, onCheckedChange = { StudioModel.applyEffects.value = it }, colors = neonSwitchColors())
                }
                Text(
                    "Result length: ${fmt((trim.endInclusive - trim.start) * s.seconds / tempo)}",
                    style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 4.dp)
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { StudioModel.preview() }, enabled = busy == null, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = C.Purple)) { Text("Preview") }
                    OutlinedButton(onClick = { SoniqRuntime.player.stop() }, modifier = Modifier.weight(1f)) { Text("Stop") }
                    Button(onClick = { exportMain.launch(safeName(s.title) + "_soniq.wav") }, enabled = busy == null, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = C.SurfaceHi)) { Text("Export WAV") }
                }
                Text("Export format: 16-bit WAV. Tempo and pitch use WSOLA time-stretching.", style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 6.dp))
            }

            SectionTitle("3  AI stem separation (Demucs)")
            GlassCard {
                Chip("UNTESTED ON DEVICE", C.Warn)
                Text(
                    "Runs a Demucs model you provide through ONNX Runtime, on the trimmed range above. Slow on a Snapdragon 720G (minutes per song) and memory hungry. " +
                        "Use tools/export_demucs_onnx.py to create the model and its .json file. Hybrid models (htdemucs) are not supported.",
                    style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(vertical = 8.dp)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(model?.lastPathSegment ?: "No model selected", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { pickModel.launch(arrayOf("*/*")) }) { Text("Model .onnx") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(side?.lastPathSegment ?: "Default stems: drums, bass, other, vocals", style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.weight(1f))
                    TextButton(onClick = { pickSide.launch(arrayOf("*/*")) }) { Text("Stems .json") }
                }
                val p = prog
                if (p != null) {
                    LinearProgressIndicator(progress = { p }, Modifier.fillMaxWidth().padding(vertical = 8.dp), color = C.Cyan, trackColor = C.SurfaceHi)
                    Text("%d%%".format((p * 100).toInt()), style = MaterialTheme.typography.bodySmall, color = C.Cyan)
                    TextButton(onClick = { StudioModel.cancelSeparation() }) { Text("Cancel", color = C.Bad) }
                } else {
                    Button(
                        onClick = { StudioModel.separate(ctx, model!!, side) }, enabled = model != null && busy == null,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp), colors = ButtonDefaults.buttonColors(containerColor = C.Purple)
                    ) { Text("Separate") }
                }
            }

            if (stems.isNotEmpty()) {
                SectionTitle("Results")
                val inst = remember(stems) { StudioModel.instrumental() }
                val rows = buildList<Triple<String, ShortArray, String>> {
                    inst?.let { add(Triple("Instrumental (all but vocals)", it, "instrumental")) }
                    stems.forEach { add(Triple(it.name.replaceFirstChar { c -> c.uppercase() }, it.pcm, it.name)) }
                }
                rows.forEach { (label, pcm, tag) ->
                    GlassCard(Modifier.padding(bottom = 8.dp)) {
                        Text(label, style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { StudioModel.previewPcm("${s.title} - $label", pcm) }) { Text("Play") }
                            TextButton(onClick = { StudioModel.useAsSource("${s.title} - $label", pcm) }) { Text("Edit") }
                            TextButton(onClick = { pendingStem = pcm; exportStem.launch(safeName(s.title) + "_" + tag + ".wav") }) { Text("Export WAV") }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun safeName(s: String) = s.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifBlank { "audio" }.take(60)
