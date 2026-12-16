package com.soniq.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object C {
    val Black = Color(0xFF000000)
    val Graphite = Color(0xFF111115)
    val Surface = Color(0xFF1A1A21)
    val SurfaceHi = Color(0xFF24242D)
    val Purple = Color(0xFF9B5CFF)
    val Cyan = Color(0xFF2FE0E0)
    val Text = Color(0xFFEDEDF4)
    val Muted = Color(0xFF8C8C9A)
    val Good = Color(0xFF3DDC97)
    val Warn = Color(0xFFFFB454)
    val Bad = Color(0xFFFF5C7A)
    val Hairline = Color(0x22FFFFFF)
}

private val scheme = darkColorScheme(
    primary = C.Purple, onPrimary = Color.White,
    secondary = C.Cyan, onSecondary = Color.Black,
    background = C.Black, onBackground = C.Text,
    surface = C.Graphite, onSurface = C.Text,
    surfaceVariant = C.Surface, onSurfaceVariant = C.Muted,
    outline = C.Hairline,
)

private val type = Typography(
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraLight, fontSize = 34.sp, letterSpacing = 6.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Light, fontSize = 26.sp, letterSpacing = 1.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 16.sp, letterSpacing = 0.4.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 13.sp, letterSpacing = 1.2.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, letterSpacing = 0.2.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 1.sp),
)

@Composable
fun SoniqTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
