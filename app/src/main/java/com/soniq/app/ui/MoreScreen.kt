package com.soniq.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun MoreScreen(onOpen: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("More", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
        listOf(
            Triple("studio", "Audio Studio", "Import, speed, pitch, trim, export, and Demucs AI stem separation"),
            Triple("compat", "Device Compatibility", "Measured tests for your phone, other apps and headphones"),
            Triple("settings", "Settings", "Output gain, background service, battery and Xiaomi options"),
        ).forEach { (route, title, sub) ->
            GlassCard(Modifier.padding(bottom = 12.dp).clickable { onOpen(route) }) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
