package com.javier.finanzas.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

val Up = Color(0xFF12A070)
val Down = Color(0xFFE5484D)
val Warn = Color(0xFFE08A00)
val Info = Color(0xFF2F7DE1)
val Muted = Color(0xFF7A8783)

val Petrol = Color(0xFF0B3C49)
val Teal = Color(0xFF0F8B78)
val Mint = Color(0xFF5BE3B5)
val Coral = Color(0xFFFF7A59)
val Sun = Color(0xFFFFB627)
val Sky = Color(0xFF3E9BF7)
val Grape = Color(0xFF8A63D2)
val Rose = Color(0xFFE85D9E)

/** Colores para repartos (sectores, posiciones...). Los vecinos se distinguen bien entre sí. */
val Palette = listOf(
    Color(0xFF0F8B78), Coral, Sky, Sun, Grape, Color(0xFF6CC24A), Rose, Color(0xFF1C5D99),
    Color(0xFFB08968), Color(0xFF35C2C9), Color(0xFFA23E48), Color(0xFF9AA5A1),
)

val HeroBrush = Brush.linearGradient(listOf(Petrol, Color(0xFF0C6470), Teal))
val HeroDownBrush = Brush.linearGradient(listOf(Petrol, Color(0xFF3A4660), Color(0xFF8C4A5A)))

private val Dark = darkColorScheme(
    primary = Mint, onPrimary = Color(0xFF00382A), primaryContainer = Color(0xFF12483F), onPrimaryContainer = Color(0xFFC9F7E6),
    secondary = Sky, secondaryContainer = Color(0xFF17443F), onSecondaryContainer = Color(0xFFC9F7E6),
    background = Color(0xFF0A1517), onBackground = Color(0xFFE6EEEC), surface = Color(0xFF0A1517), onSurface = Color(0xFFE6EEEC),
    surfaceVariant = Color(0xFF22322F), onSurfaceVariant = Color(0xFFA6B5B1),
    surfaceContainerLowest = Color(0xFF0A1517), surfaceContainerLow = Color(0xFF101E20), surfaceContainer = Color(0xFF101E20),
    surfaceContainerHigh = Color(0xFF142527), surfaceContainerHighest = Color(0xFF1B2F31),
    outline = Color(0xFF3B4D4A), outlineVariant = Color(0xFF22322F),
)

private val Light = lightColorScheme(
    primary = Color(0xFF0C7566), onPrimary = Color.White, primaryContainer = Color(0xFFCDEFE4), onPrimaryContainer = Color(0xFF06372F),
    secondary = Color(0xFF1C5D99), secondaryContainer = Color(0xFFCDEFE4), onSecondaryContainer = Color(0xFF06372F),
    background = Color(0xFFF2F5F3), onBackground = Color(0xFF14211F), surface = Color(0xFFF2F5F3), onSurface = Color(0xFF14211F),
    surfaceVariant = Color(0xFFE3EAE7), onSurfaceVariant = Color(0xFF566460),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE9EFEC),
    outline = Color(0xFFBECAC6), outlineVariant = Color(0xFFDDE5E2),
)

private val Type = Typography().let { t ->
    fun TextStyle.tight(w: FontWeight) = copy(fontWeight = w, letterSpacing = (-0.02).em)
    t.copy(
        displaySmall = t.displaySmall.tight(FontWeight.Bold).copy(fontSize = 38.sp, fontFeatureSettings = "tnum"),
        headlineMedium = t.headlineMedium.tight(FontWeight.Bold).copy(fontFeatureSettings = "tnum"),
        headlineSmall = t.headlineSmall.tight(FontWeight.Bold),
        titleLarge = t.titleLarge.tight(FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    )
}

@Composable
fun FinanzasTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = Type,
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp)),
        content = content,
    )
}
