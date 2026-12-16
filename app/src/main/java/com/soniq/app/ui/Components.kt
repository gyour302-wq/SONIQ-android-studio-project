package com.soniq.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.soniq.app.diag.DStatus
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin

@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(C.Surface, C.Graphite)))
            .border(1.dp, C.Hairline, RoundedCornerShape(22.dp))
            .padding(16.dp),
        content = content
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.titleSmall, color = C.Muted, modifier = modifier.padding(top = 18.dp, bottom = 8.dp))
}

@Composable
fun Chip(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = color,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

fun statusColor(s: DStatus) = when (s) {
    DStatus.PASS -> C.Good
    DStatus.FAIL -> C.Bad
    DStatus.UNTESTED -> C.Warn
    DStatus.INFO -> C.Muted
}

@Composable
fun neonSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White, checkedTrackColor = C.Purple,
    uncheckedThumbColor = C.Muted, uncheckedTrackColor = C.SurfaceHi, uncheckedBorderColor = C.Hairline,
)

@Composable
fun NeonSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, format: (Float) -> String,
    onChange: (Float) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = if (enabled) C.Text else C.Muted)
            Text(format(value), style = MaterialTheme.typography.bodyMedium, color = if (enabled) C.Cyan else C.Muted)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range, enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = C.Cyan, activeTrackColor = C.Purple, inactiveTrackColor = C.SurfaceHi,
                disabledThumbColor = C.Muted, disabledActiveTrackColor = C.SurfaceHi,
            )
        )
    }
}

/** Effect card with header switch. [scope] tells the truth about where the effect can run. */
@Composable
fun EffectCard(
    title: String, scope: String, scopeColor: Color, enabled: Boolean, onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit,
) {
    GlassCard(modifier.padding(bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Chip(scope, scopeColor, Modifier.padding(top = 6.dp))
            }
            Switch(checked = enabled, onCheckedChange = onToggle, colors = neonSwitchColors())
        }
        Column(Modifier.padding(top = 8.dp), content = content)
    }
}

@Composable
fun PowerOrb(on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ring by animateColorAsState(if (on) C.Cyan else C.Muted.copy(alpha = 0.5f), label = "ring")
    val glow by animateColorAsState(if (on) C.Purple.copy(alpha = 0.55f) else Color.Transparent, label = "glow")
    Box(
        modifier
            .size(150.dp)
            .drawBehind {
                drawCircle(Brush.radialGradient(listOf(glow, Color.Transparent), radius = size.minDimension * 0.75f))
            }
            .clip(CircleShape)
            .background(Brush.radialGradient(listOf(C.SurfaceHi, C.Graphite)))
            .border(2.dp, ring, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Filled.PowerSettingsNew, contentDescription = if (on) "Turn SONIQ off" else "Turn SONIQ on", tint = ring, modifier = Modifier.size(64.dp))
    }
}

/** Flowing wave driven by the real output level of the DSP engine. A silent output draws a flat line. */
@Composable
fun WaveBackdrop(level: Float, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "wave")
    val phase by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart), label = "p")
    Canvas(modifier.fillMaxWidth().height(90.dp)) {
        val amp = (level.coerceIn(0f, 1f)) * size.height * 0.45f
        val mid = size.height / 2
        listOf(Pair(C.Purple, 0f), Pair(C.Cyan, 1.4f), Pair(Color(0xFF7C7CFF), 2.8f)).forEachIndexed { k, (col, off) ->
            val path = Path()
            val steps = 80
            for (i in 0..steps) {
                val x = size.width * i / steps
                val env = sin(PI * i / steps).toFloat()
                val y = mid + sin(phase * (1 + k * 0.35f) + i * 0.16f + off).toFloat() * amp * env * (1f - k * 0.25f)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, col.copy(alpha = 0.85f - k * 0.2f), style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** 16-band spectrum from the engine's band-pass analyzer (real output signal). */
@Composable
fun Spectrum(bands: FloatArray, modifier: Modifier = Modifier, height: Int = 110) {
    val smooth = remember { FloatArray(16) }
    for (i in 0 until 16) {
        val db = 20f * log10(maxOf(bands.getOrElse(i + 4) { 0f }, 1e-6f))
        val target = ((db + 60f) / 60f).coerceIn(0f, 1f)
        smooth[i] = if (target > smooth[i]) target else smooth[i] * 0.88f + target * 0.12f
    }
    val snapshot = smooth.copyOf()
    Canvas(modifier.fillMaxWidth().height(height.dp)) {
        val n = 16
        val gap = 6.dp.toPx()
        val bw = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val h = maxOf(3.dp.toPx(), snapshot[i] * size.height)
            drawRoundRect(
                Brush.verticalGradient(listOf(C.Cyan, C.Purple), startY = size.height - h, endY = size.height),
                topLeft = Offset(i * (bw + gap), size.height - h), size = Size(bw, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(bw / 2, bw / 2)
            )
        }
    }
}

/** Vertical drag slider for the equalizer. */
@Composable
fun VSlider(value: Float, min: Float, max: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val cb = rememberUpdatedState(onChange)
    fun snap(v: Float) = (Math.round(v * 2f) / 2f).coerceIn(min, max)
    Canvas(
        modifier
            .pointerInput(enabled) {
                if (enabled) detectVerticalDragGestures { change, _ ->
                    val y = change.position.y.coerceIn(0f, size.height.toFloat())
                    cb.value(snap(max - y / size.height * (max - min)))
                }
            }
            .pointerInput(enabled) {
                if (enabled) detectTapGestures { o ->
                    cb.value(snap(max - o.y.coerceIn(0f, size.height.toFloat()) / size.height * (max - min)))
                }
            }
    ) {
        val cx = size.width / 2
        val zeroY = size.height * (max / (max - min))
        val vy = size.height * ((max - value) / (max - min))
        drawLine(C.SurfaceHi, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
        drawLine(Brush.verticalGradient(listOf(C.Cyan, C.Purple)), Offset(cx, zeroY), Offset(cx, vy), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round, alpha = if (enabled) 1f else 0.35f)
        drawLine(C.Muted, Offset(cx - 12.dp.toPx(), zeroY), Offset(cx + 12.dp.toPx(), zeroY), strokeWidth = 1.dp.toPx())
        drawCircle(if (enabled) Color.White else C.Muted, 9.dp.toPx(), Offset(cx, vy))
        drawCircle(if (enabled) C.Cyan else C.SurfaceHi, 5.dp.toPx(), Offset(cx, vy))
    }
}
