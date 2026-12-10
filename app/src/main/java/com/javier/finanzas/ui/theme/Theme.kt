package com.javier.finanzas.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Up = Color(0xFF2EBD85)
val Down = Color(0xFFF6465D)
val Warn = Color(0xFFF5A524)
val Info = Color(0xFF4C8DFF)
val Muted = Color(0xFF8B95A5)
val Palette = listOf(
    Color(0xFF4C8DFF), Color(0xFF2EBD85), Color(0xFFF5A524), Color(0xFFB46CFF),
    Color(0xFF22C3E6), Color(0xFFF6465D), Color(0xFFE7E36B), Color(0xFF8D99AE),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF4FD1A1),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF13513F),
    secondary = Color(0xFF8AB4F8),
    background = Color(0xFF0F1115),
    surface = Color(0xFF0F1115),
    surfaceVariant = Color(0xFF1C2027),
    surfaceContainer = Color(0xFF171A20),
    surfaceContainerHigh = Color(0xFF1E222A),
    onSurface = Color(0xFFE6E9EF),
    onSurfaceVariant = Color(0xFFA3ACB9),
    outline = Color(0xFF3A404A),
)

private val Light = lightColorScheme(
    primary = Color(0xFF1B7A5A),
    secondary = Color(0xFF3363C9),
    background = Color(0xFFF7F8FA),
    surface = Color(0xFFF7F8FA),
    surfaceVariant = Color(0xFFE9ECF1),
)

@Composable
fun FinanzasTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
