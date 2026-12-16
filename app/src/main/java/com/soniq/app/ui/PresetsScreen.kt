package com.soniq.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.soniq.app.SoniqRuntime
import com.soniq.app.audio.Preset
import com.soniq.app.audio.Presets

@Composable
fun PresetsScreen() {
    val s by SoniqRuntime.settings.collectAsState()
    val active by SoniqRuntime.presetName.collectAsState()
    val custom by SoniqRuntime.customPresets.collectAsState()
    var dialog by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Presets", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp))
        Text("A preset sets every effect parameter. Your master switch and output gain are kept.", style = MaterialTheme.typography.bodySmall, color = C.Muted)

        Button(
            onClick = { name = ""; dialog = true }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.Purple)
        ) { Text("Save current settings as preset") }

        if (custom.isNotEmpty()) {
            SectionTitle("My presets")
            custom.forEach { p -> PresetRow(p, active == p.name, onApply = { SoniqRuntime.applySettings(p.applyTo(s), p.name) }, onDelete = { SoniqRuntime.deleteCustomPreset(p.name) }) }
        }
        SectionTitle("Factory presets")
        Presets.builtIn.forEach { p -> PresetRow(p, active == p.name, onApply = { SoniqRuntime.applySettings(p.applyTo(s), p.name) }, onDelete = null) }
        Spacer(Modifier.height(24.dp))
    }

    if (dialog) {
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text("Name your preset") },
            text = { OutlinedTextField(name, { name = it.take(32) }, singleLine = true, label = { Text("Preset name") }) },
            confirmButton = {
                TextButton(onClick = { if (name.isNotBlank()) { SoniqRuntime.saveCustomPreset(name.trim()); dialog = false } }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { dialog = false }) { Text("Cancel") } },
            containerColor = C.Surface
        )
    }
}

@Composable
private fun PresetRow(p: Preset, selected: Boolean, onApply: () -> Unit, onDelete: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(18.dp))
            .background(if (selected) C.SurfaceHi else C.Surface)
            .border(1.dp, if (selected) C.Cyan else C.Hairline, RoundedCornerShape(18.dp))
            .clickable(onClick = onApply).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium, color = if (selected) C.Cyan else C.Text)
            Text(p.description, style = MaterialTheme.typography.bodySmall, color = C.Muted)
        }
        if (selected) Chip("ACTIVE", C.Cyan)
        if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = C.Bad) }
    }
}
