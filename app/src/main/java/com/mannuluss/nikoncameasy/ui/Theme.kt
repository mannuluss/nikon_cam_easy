package com.mannuluss.nikoncameasy.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale

private val Scheme = darkColorScheme(
    primary = Pal.Sun,
    onPrimary = Pal.Ink,
    primaryContainer = Pal.Sun,
    onPrimaryContainer = Pal.Ink,
    secondary = Pal.Sun,
    onSecondary = Pal.Ink,
    secondaryContainer = Pal.Card,
    onSecondaryContainer = Color.White,
    tertiary = Pal.SunSoft,
    onTertiary = Pal.Ink,
    background = Pal.Bg,
    onBackground = Color.White,
    surface = Pal.Bg,
    onSurface = Color.White,
    surfaceVariant = Pal.Card,
    onSurfaceVariant = Pal.Muted,
    surfaceContainerLowest = Pal.Bg,
    surfaceContainerLow = Pal.Sheet,
    surfaceContainer = Pal.Sheet,
    surfaceContainerHigh = Pal.Sheet,
    surfaceContainerHighest = Pal.Card,
    outline = Pal.CardLine,
    outlineVariant = Color(0xFF2B4B6D),
)

private val NikonShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
)

@Composable
fun NikonTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, shapes = NikonShapes) {
        // Screens draw on a plain Box, so the default text color must be set here.
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}

val SuccessGreen = Color(0xFF5BD68C)

fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / 1073741824.0)
    b >= 1L shl 20 -> "%.1f MB".format(b / 1048576.0)
    b >= 1L shl 10 -> "%.0f KB".format(b / 1024.0)
    else -> "$b B"
}

/** 2431 -> "2.431" */
fun formatCount(n: Int): String = NumberFormat.getIntegerInstance(Locale("es", "CO")).format(n)

/** PTP date "20261220T153012" -> "20 dic 2026, 15:30"; falls back to the raw string. */
fun formatPtpDate(s: String): String {
    if (s.length < 15 || s[8] != 'T') return s
    return try {
        val y = s.substring(0, 4)
        val m = s.substring(4, 6).toInt()
        val d = s.substring(6, 8).toInt()
        val months = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
        "$d ${months[m - 1]} $y, ${s.substring(9, 11)}:${s.substring(11, 13)}"
    } catch (e: Exception) {
        s
    }
}
