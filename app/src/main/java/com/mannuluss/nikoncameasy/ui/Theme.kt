package com.mannuluss.nikoncameasy.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale

private val NikonYellow = Color(0xFFFFD000)

private val FallbackDark = darkColorScheme(
    primary = NikonYellow,
    onPrimary = Color(0xFF3B2F00),
    primaryContainer = Color(0xFF574500),
    onPrimaryContainer = Color(0xFFFFE27A),
    secondary = Color(0xFFD6C68B),
    onSecondary = Color(0xFF383000),
    secondaryContainer = Color(0xFF4F4616),
    onSecondaryContainer = Color(0xFFF3E2A4),
    tertiary = Color(0xFFFFB84D),
    onTertiary = Color(0xFF442B00),
    background = Color(0xFF16140C),
    surface = Color(0xFF16140C),
    surfaceVariant = Color(0xFF4A4739),
    onSurface = Color(0xFFE9E2D0),
    onSurfaceVariant = Color(0xFFCDC6B4),
)

private val FallbackLight = lightColorScheme(
    primary = Color(0xFF745B00),
    onPrimary = Color.White,
    primaryContainer = NikonYellow,
    onPrimaryContainer = Color(0xFF241A00),
    secondary = Color(0xFF6A5F3F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF3E3BA),
    onSecondaryContainer = Color(0xFF231B04),
    tertiary = Color(0xFF8B5000),
    onTertiary = Color.White,
    background = Color(0xFFFFFBFF),
    surface = Color(0xFFFFFBFF),
    surfaceVariant = Color(0xFFEBE2CF),
    onSurface = Color(0xFF1E1B13),
    onSurfaceVariant = Color(0xFF4C4639),
)

private val NikonShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
)

@Composable
fun NikonTheme(content: @Composable () -> Unit) {
    // Own yellow/black identity instead of the wallpaper-based dynamic colors.
    val scheme = if (isSystemInDarkTheme()) FallbackDark else FallbackLight
    MaterialTheme(colorScheme = scheme, shapes = NikonShapes, content = content)
}

val SuccessGreen = Color(0xFF2E9E5B)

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
