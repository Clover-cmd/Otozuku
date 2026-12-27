package io.github.clovercmd.otozuku.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Graphite Circuit brand palette. */
object Brand {
    val Graphite = Color(0xFF111417)
    val Surface = Color(0xFF1A1F24)
    val SurfaceVariant = Color(0xFF242B32)
    val Lime = Color(0xFF8DFF2F)
    val Cyan = Color(0xFF00CFFF)
    val Amber = Color(0xFFFFB020)
    val Coral = Color(0xFFFF5A5F)
    val OnDark = Color(0xFFE8ECEF)
    val Muted = Color(0xFF9AA6B2)
}

private val OtozukuColors = darkColorScheme(
    primary = Brand.Lime,
    onPrimary = Color(0xFF14240A),
    secondary = Brand.Cyan,
    onSecondary = Color(0xFF04222E),
    tertiary = Brand.Amber,
    error = Brand.Coral,
    background = Brand.Graphite,
    onBackground = Brand.OnDark,
    surface = Brand.Surface,
    onSurface = Brand.OnDark,
    surfaceVariant = Brand.SurfaceVariant,
    onSurfaceVariant = Brand.Muted,
    outline = Color(0xFF39424C),
)

private val OtozukuTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 22.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp
    ),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 12.sp
    ),
)

@Composable
fun OtozukuTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OtozukuColors,
        typography = OtozukuTypography,
        content = content
    )
}
