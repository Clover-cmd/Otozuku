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
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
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
    var Graphite by mutableStateOf(Color(0xFF0C0F12))
    var GraphiteDeep by mutableStateOf(Color(0xFF07090C))
    var Surface by mutableStateOf(Color(0xB31C232B))
    var SurfaceVariant by mutableStateOf(Color(0xD926303A))
    var DialogSurface by mutableStateOf(Color(0xF21D242D))
    var GlassBorder by mutableStateOf(Color(0x59FFFFFF))
    var GlassHighlight by mutableStateOf(Color(0x2EFFFFFF))
    var Lime by mutableStateOf(Color(0xFF8DFF2F))
    var Cyan by mutableStateOf(Color(0xFF00CFFF))
    var Amber by mutableStateOf(Color(0xFFFFB020))
    var Coral by mutableStateOf(Color(0xFFFF5A5F))
    var OnDark by mutableStateOf(Color(0xFFF2F5F7))
    var Muted by mutableStateOf(Color(0xFFB4C0CC))

    fun apply(theme: String, dark: Boolean) {
        val palette = when (theme.lowercase()) {
            "mocha" -> Triple(0xFF17110E, 0xFFD8A47F, 0xFFF0C9A6)
            "sakura" -> Triple(0xFF1B1118, 0xFFFF8FBC, 0xFFFFC2D9)
            "lavender" -> Triple(0xFF14121F, 0xFFB7A6FF, 0xFF8FE3FF)
            "zamrud" -> Triple(0xFF071713, 0xFF35E0A1, 0xFFB7F36D)
            "ocean" -> Triple(0xFF07131D, 0xFF38BDF8, 0xFF2DD4BF)
            "sunset" -> Triple(0xFF1D1014, 0xFFFF8A5B, 0xFFFFC65C)
            "mono" -> Triple(0xFF101010, 0xFFF5F5F5, 0xFFBDBDBD)
            else -> Triple(0xFF0C0F12, 0xFF8DFF2F, 0xFF00CFFF)
        }
        if (dark) {
            Graphite = Color(palette.first); GraphiteDeep = Color(0xFF050708)
            Surface = Color(0xB31C232B); SurfaceVariant = Color(0xD926303A)
            DialogSurface = Color(0xF21D242D); GlassBorder = Color(0x59FFFFFF)
            GlassHighlight = Color(0x2EFFFFFF); OnDark = Color(0xFFF2F5F7); Muted = Color(0xFFB4C0CC)
        } else {
            Graphite = Color(0xFFF3F6F4); GraphiteDeep = Color(0xFFE5ECE8)
            Surface = Color(0xCFFFFFFF); SurfaceVariant = Color(0xE6FFFFFF)
            DialogSurface = Color(0xFAFFFFFF); GlassBorder = Color(0x33000000)
            GlassHighlight = Color(0x66FFFFFF); OnDark = Color(0xFF17211C); Muted = Color(0xFF52635A)
        }
        Lime = Color(palette.second); Cyan = Color(palette.third)
    }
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
fun OtozukuTheme(theme: String = "Graphite", dark: Boolean = true, content: @Composable () -> Unit) {
    Brand.apply(theme, dark)
    val context = LocalContext.current
    val colors = when {
        theme.equals("Dynamic", true) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> OtozukuColors.copy(primary = Brand.Lime, secondary = Brand.Cyan, background = Brand.Graphite,
            surface = Brand.Surface, surfaceVariant = Brand.SurfaceVariant, onSurface = Brand.OnDark,
            onBackground = Brand.OnDark, onSurfaceVariant = Brand.Muted)
        else -> lightColorScheme(primary = Brand.Lime, secondary = Brand.Cyan, background = Brand.Graphite,
            surface = Brand.Surface, surfaceVariant = Brand.SurfaceVariant, onSurface = Brand.OnDark,
            onBackground = Brand.OnDark, onSurfaceVariant = Brand.Muted)
    }
    MaterialTheme(
        colorScheme = colors,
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
                listOf(Brand.SurfaceVariant, Brand.Graphite, Brand.GraphiteDeep)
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
