package io.github.clovercmd.otozuku.ui

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Graphite Circuit palette with Liquid Glass surfaces.
 *
 * Glass surfaces are translucent graphite layers over a deep gradient
 * with lime/cyan ambient glows. Alpha stays high enough that text
 * contrast remains strong on every device; blur is applied to the
 * ambient glow layer on Android 12+ and gracefully skipped below it.
 */
object Brand {
    val Graphite = Color(0xFF0C0F12)
    val GraphiteDeep = Color(0xFF07090C)
    /** Translucent glass fill for cards. */
    val Surface = Color(0xB31C232B)
    /** Stronger glass fill for navigation, selection bars, dropdowns. */
    val SurfaceVariant = Color(0xD926303A)
    /** Near-opaque glass for dialogs so text never sinks. */
    val DialogSurface = Color(0xF21D242D)
    val GlassBorder = Color(0x59FFFFFF)
    val GlassHighlight = Color(0x2EFFFFFF)
    val Lime = Color(0xFF8DFF2F)
    val Cyan = Color(0xFF00CFFF)
    val Amber = Color(0xFFFFB020)
    val Coral = Color(0xFFFF5A5F)
    val OnDark = Color(0xFFF2F5F7)
    val Muted = Color(0xFFB4C0CC)
}

private val OtozukuColors = darkColorScheme(
    primary = Brand.Lime,
    onPrimary = Color(0xFF14240A),
    primaryContainer = Color(0x66405E14),
    onPrimaryContainer = Color(0xFFE4FFC4),
    secondary = Brand.Cyan,
    onSecondary = Color(0xFF04222E),
    secondaryContainer = Color(0x66004A5E),
    onSecondaryContainer = Color(0xFFC8F2FF),
    tertiary = Brand.Amber,
    error = Brand.Coral,
    background = Brand.Graphite,
    onBackground = Brand.OnDark,
    surface = Brand.Surface,
    onSurface = Brand.OnDark,
    surfaceVariant = Brand.SurfaceVariant,
    onSurfaceVariant = Brand.Muted,
    surfaceContainerLowest = Color(0x9914181E),
    surfaceContainerLow = Color(0xB31A212A),
    surfaceContainer = Color(0xCC1E262F),
    surfaceContainerHigh = Brand.DialogSurface,
    surfaceContainerHighest = Color(0xF527313C),
    outline = Color(0x66FFFFFF),
    outlineVariant = Color(0x33FFFFFF),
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

private val OtozukuShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun OtozukuTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OtozukuColors,
        typography = OtozukuTypography,
        shapes = OtozukuShapes,
        content = content
    )
}

/**
 * Liquid Glass backdrop: deep graphite gradient with soft lime/cyan
 * ambient glows. The glow layer is blurred on Android 12+ (RenderEffect)
 * so translucent cards above it read as frosted glass; older devices
 * keep the same gradient glows without blur.
 */
@Composable
fun LiquidGlassBackground(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                listOf(Color(0xFF141A20), Brand.Graphite, Brand.GraphiteDeep)
            )
        )
    ) {
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    renderEffect = BlurEffect(90f, 90f, TileMode.Clamp)
                }
            }
        ) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Brand.Lime.copy(alpha = 0.20f), Color.Transparent),
                    center = Offset(size.width * 0.12f, size.height * 0.06f),
                    radius = size.width * 0.85f,
                ),
                radius = size.width * 0.85f,
                center = Offset(size.width * 0.12f, size.height * 0.06f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Brand.Cyan.copy(alpha = 0.18f), Color.Transparent),
                    center = Offset(size.width * 0.95f, size.height * 0.38f),
                    radius = size.width * 0.9f,
                ),
                radius = size.width * 0.9f,
                center = Offset(size.width * 0.95f, size.height * 0.38f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Brand.Cyan.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(size.width * 0.25f, size.height * 0.92f),
                    radius = size.width * 0.8f,
                ),
                radius = size.width * 0.8f,
                center = Offset(size.width * 0.25f, size.height * 0.92f),
            )
        }
        content()
    }
}

/**
 * Liquid Glass card: translucent fill, thin bright glass border that
 * fades downward, specular highlight along the top edge, soft shadow.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    strong: Boolean = false,
    elevation: Dp = 6.dp,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Card(
        modifier = modifier,
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (strong) Brand.SurfaceVariant else Brand.Surface
        ),
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.38f), Color.White.copy(alpha = 0.07f))
            )
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation),
    ) {
        Box {
            Box(
                Modifier.matchParentSize().clip(shape).background(
                    Brush.verticalGradient(
                        listOf(Brand.GlassHighlight, Color.Transparent),
                        startY = 0f,
                        endY = 140f,
                    )
                )
            )
            content()
        }
    }
}
