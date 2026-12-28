package io.github.clovercmd.otozuku.v2

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Otozuku v2 reusable Liquid Glass primitives.
 *
 * Everything here is callback/data driven and theme-agnostic: colors come
 * from [MaterialTheme] so the same components work in light and dark, and
 * under every palette from V2ThemeStudio. No emoji, no extended icons.
 */

// ---------------------------------------------------------------------------
// Banner presets (shared by dashboard, library, plugin gallery, theme studio)
// ---------------------------------------------------------------------------

/** Original gradient banner presets. Pure color, no bundled artwork. */
enum class V2BannerPreset(val label: String, val colors: List<Color>) {
    GRAPHITE_LIME("Graphite Lime", listOf(Color(0xFF141A20), Color(0xFF2A3A1E), Color(0xFF8DFF2F))),
    DEEP_OCEAN("Deep Ocean", listOf(Color(0xFF041E2E), Color(0xFF075985), Color(0xFF00CFFF))),
    SAKURA_DUSK("Sakura Dusk", listOf(Color(0xFF2B1220), Color(0xFF9D3B63), Color(0xFFFFB7C9))),
    LAVENDER_FOG("Lavender Fog", listOf(Color(0xFF1B1830), Color(0xFF5B4B9E), Color(0xFFC4B5FD))),
    EMERALD_MIST("Emerald Mist", listOf(Color(0xFF06231B), Color(0xFF0E6B4F), Color(0xFF34D399))),
    SUNSET_EMBER("Sunset Ember", listOf(Color(0xFF2B1206), Color(0xFFB34724), Color(0xFFFFB020))),
    MOCHA_CREAM("Mocha Cream", listOf(Color(0xFF211711), Color(0xFF6F4E37), Color(0xFFD9B48F))),
    MONO_STEEL("Mono Steel", listOf(Color(0xFF101214), Color(0xFF3A4048), Color(0xFFC9D1D9))),
    AURORA("Aurora", listOf(Color(0xFF071826), Color(0xFF0E7490), Color(0xFF8DFF2F))),
    PLUM_NOIR("Plum Noir", listOf(Color(0xFF1D0F24), Color(0xFF6D28A8), Color(0xFFF0ABFC))),
    ;

    fun brush(): Brush = Brush.linearGradient(colors)
}

/** Glass surface used across v2: translucent fill, hairline border, top sheen. */
@Composable
fun V2GlassCard(
    modifier: Modifier = Modifier,
    cornerDp: Int = 24,
    strong: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(cornerDp.dp)
    val scheme = MaterialTheme.colorScheme
    Card(
        modifier = modifier.then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (strong) scheme.surfaceVariant.copy(alpha = 0.88f)
            else scheme.surface.copy(alpha = 0.72f)
        ),
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(scheme.onSurface.copy(alpha = 0.28f), scheme.onSurface.copy(alpha = 0.06f))
            )
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Box {
            Box(
                Modifier.matchParentSize().clip(shape).background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                        startY = 0f, endY = 160f,
                    )
                )
            )
            Box(Modifier.padding(contentPadding)) { content() }
        }
    }
}

// ---------------------------------------------------------------------------
// Section header / status pill
// ---------------------------------------------------------------------------

@Composable
fun V2SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (eyebrow != null) {
                Text(
                    eyebrow.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(2.dp))
            }
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel)
                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, Modifier.size(18.dp))
            }
        }
    }
}

enum class V2Tone { SUCCESS, WARNING, ERROR, INFO, NEUTRAL }

@Composable
fun V2StatusPill(text: String, tone: V2Tone = V2Tone.NEUTRAL, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val color = when (tone) {
        V2Tone.SUCCESS -> Color(0xFF2FBF71)
        V2Tone.WARNING -> scheme.tertiary
        V2Tone.ERROR -> scheme.error
        V2Tone.INFO -> scheme.secondary
        V2Tone.NEUTRAL -> scheme.onSurfaceVariant
    }
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
    }
}

// ---------------------------------------------------------------------------
// Mini line chart (Canvas) + metric card
// ---------------------------------------------------------------------------

/**
 * Smooth sparkline with gradient fill and end dot. [values] may be empty or
 * flat; the chart degrades to a baseline instead of crashing.
 */
@Composable
fun V2MiniLineChart(
    values: List<Float>,
    modifier: Modifier = Modifier,
    lineColor: Color = MaterialTheme.colorScheme.primary,
    showGrid: Boolean = true,
    showDots: Boolean = false,
) {
    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    Canvas(modifier.fillMaxWidth().height(56.dp)) {
        if (showGrid) {
            for (i in 0..2) {
                val y = size.height * i / 2f
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
        }
        if (values.size < 2) {
            val y = size.height * 0.6f
            drawLine(lineColor.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y), 3f, StrokeCap.Round)
            return@Canvas
        }
        val min = values.min()
        val max = values.max()
        val range = (max - min).takeIf { it > 0f } ?: 1f
        val padY = size.height * 0.12f
        val points = values.mapIndexed { index, value ->
            Offset(
                x = size.width * index / (values.size - 1),
                y = padY + (size.height - padY * 2) * (1f - (value - min) / range),
            )
        }
        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1 until points.size) {
                val prev = points[i - 1]
                val cur = points[i]
                val midX = (prev.x + cur.x) / 2f
                cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
            }
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(
            fill,
            Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.32f), Color.Transparent))
        )
        drawPath(line, lineColor, style = Stroke(width = 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (showDots) points.forEach { drawCircle(lineColor, radius = 3.5f, center = it) }
        drawCircle(Color.White, radius = 5f, center = points.last())
        drawCircle(lineColor, radius = 3.5f, center = points.last())
    }
}

@Composable
fun V2MetricCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    deltaLabel: String? = null,
    deltaPositive: Boolean = true,
    icon: ImageVector? = null,
    sparkline: List<Float> = emptyList(),
    tone: V2Tone = V2Tone.NEUTRAL,
    onClick: (() -> Unit)? = null,
) {
    V2GlassCard(modifier = modifier, onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, contentDescription = null, Modifier.size(19.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    title.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (deltaLabel != null) {
                    V2StatusPill(deltaLabel, if (deltaPositive) V2Tone.SUCCESS else V2Tone.ERROR)
                }
            }
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (sparkline.isNotEmpty()) V2MiniLineChart(sparkline)
            if (tone != V2Tone.NEUTRAL && deltaLabel == null) {
                V2StatusPill(
                    when (tone) {
                        V2Tone.SUCCESS -> "Normal"; V2Tone.WARNING -> "Perlu perhatian"
                        V2Tone.ERROR -> "Bermasalah"; V2Tone.INFO -> "Info"; V2Tone.NEUTRAL -> ""
                    },
                    tone,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Search + filter chips
// ---------------------------------------------------------------------------

@Composable
fun V2SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Cari…",
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(18.dp),
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Close, contentDescription = "Hapus pencarian")
                }
            }
        } else null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    )
}

/** Single-select chip row. [options] are (id, label) pairs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun V2FilterChips(
    options: List<Pair<String, String>>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (id, label) ->
            FilterChip(
                selected = id == selectedId,
                onClick = { onSelect(id) },
                label = { Text(label) },
                leadingIcon = if (id == selectedId) {
                    { Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(16.dp)) }
                } else null,
            )
        }
    }
}

/** Multi-select chip row for tag/category filtering. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun V2MultiFilterChips(
    options: List<Pair<String, String>>,
    selectedIds: Set<String>,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (id, label) ->
            FilterChip(
                selected = id in selectedIds,
                onClick = { onToggle(id) },
                label = { Text(label) },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Empty / error / loading states
// ---------------------------------------------------------------------------

enum class V2LoadState { LOADING, EMPTY, ERROR, CONTENT }

@Composable
fun V2EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    V2GlassCard(modifier = modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.size(52.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (message != null) {
                Text(message, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (actionLabel != null && onAction != null) Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun V2ErrorState(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    retryLabel: String = "Coba lagi",
    onRetry: (() -> Unit)? = null,
) {
    V2GlassCard(modifier = modifier.fillMaxWidth(), strong = true) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.size(52.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (message != null) {
                Text(message, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onRetry != null) {
                OutlinedButton(onClick = onRetry) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp)); Text(retryLabel)
                }
            }
        }
    }
}

@Composable
fun V2LoadingState(
    modifier: Modifier = Modifier,
    label: String = "Memuat…",
    skeletonRows: Int = 3,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
            Text(label, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        repeat(skeletonRows.coerceIn(0, 8)) { index ->
            Box(
                Modifier.fillMaxWidth(if (index % 2 == 0) 1f else 0.72f).height(54.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            )
        }
    }
}

/** Convenience wrapper: renders the right state, or [content] when ready. */
@Composable
fun V2StateView(
    state: V2LoadState,
    modifier: Modifier = Modifier,
    emptyTitle: String = "Belum ada data",
    emptyMessage: String? = null,
    errorTitle: String = "Gagal memuat",
    errorMessage: String? = null,
    onRetry: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    when (state) {
        V2LoadState.LOADING -> V2LoadingState(modifier)
        V2LoadState.EMPTY -> V2EmptyState(emptyTitle, modifier, emptyMessage)
        V2LoadState.ERROR -> V2ErrorState(errorTitle, modifier, errorMessage, onRetry = onRetry)
        V2LoadState.CONTENT -> Box(modifier) { content() }
    }
}

// ---------------------------------------------------------------------------
// Swipe to confirm (install / update / destructive actions)
// ---------------------------------------------------------------------------

/**
 * Drag the thumb past ~82% to confirm. Fires [onConfirm] exactly once per
 * completed swipe; the parent owns the real work and reports progress via
 * [busy]/[confirmed] — this control never fakes success on its own.
 */
@Composable
fun V2SwipeToConfirm(
    label: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    confirmedLabel: String = "Selesai",
    busyLabel: String = "Memproses…",
    busy: Boolean = false,
    confirmed: Boolean = false,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = if (destructive) scheme.error else scheme.primary
    val onAccent = if (destructive) scheme.onError else scheme.onPrimary
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val shownFraction by animateFloatAsState(
        targetValue = when {
            confirmed || busy -> 1f
            dragging -> dragFraction
            else -> 0f
        },
        label = "swipeFraction",
    )
    val interactive = enabled && !busy && !confirmed
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(RoundedCornerShape(50))
            .background(scheme.surfaceVariant.copy(alpha = 0.85f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(50))
            .alpha(if (enabled) 1f else 0.45f)
    ) {
        val density = LocalDensity.current
        val trackWidthPx = with(density) { maxWidth.toPx() }
        val thumbPx = with(density) { 52.dp.toPx() }
        val maxTravel = (trackWidthPx - thumbPx - with(density) { 8.dp.toPx() }).coerceAtLeast(1f)

        // Progress fill behind the thumb.
        Box(
            Modifier.fillMaxHeight()
                .fillMaxWidth(shownFraction.coerceIn(0f, 1f))
                .clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.55f), accent)))
        )
        Text(
            when {
                confirmed -> confirmedLabel
                busy -> busyLabel
                else -> label
            },
            modifier = Modifier.align(Alignment.Center).padding(start = 56.dp, end = 16.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (shownFraction > 0.55f) onAccent else scheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .offset { IntOffset((4.dp.toPx() + maxTravel * shownFraction).roundToInt(), 0) }
                .size(52.dp)
                .clip(CircleShape)
                .background(accent)
                .then(
                    if (interactive) Modifier.pointerInput(maxTravel) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = {
                                dragging = false
                                if (dragFraction >= 0.82f) onConfirm()
                                dragFraction = 0f
                            },
                            onDragCancel = { dragging = false; dragFraction = 0f },
                        ) { change, dragAmount ->
                            change.consume()
                            dragFraction = (dragFraction + dragAmount / maxTravel).coerceIn(0f, 1f)
                        }
                    } else Modifier
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                busy -> CircularProgressIndicator(Modifier.size(22.dp), color = onAccent, strokeWidth = 3.dp)
                confirmed -> Icon(Icons.Filled.Check, contentDescription = null, tint = onAccent)
                else -> Icon(Icons.Filled.KeyboardArrowRight, contentDescription = label, tint = onAccent)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Banner card (full / half) with gradient preset + decorative glass orbs
// ---------------------------------------------------------------------------

enum class V2BannerSize { FULL, HALF }

@Composable
fun V2BannerCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    preset: V2BannerPreset = V2BannerPreset.GRAPHITE_LIME,
    size: V2BannerSize = V2BannerSize.FULL,
    badge: String? = null,
    footerLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(if (size == V2BannerSize.FULL) 28.dp else 22.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(if (size == V2BannerSize.FULL) 168.dp else 128.dp)
            .clip(shape)
            .background(preset.brush())
            .border(1.dp, Color.White.copy(alpha = 0.35f), shape)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent)),
                radius = this.size.minDimension * 0.85f,
                center = Offset(this.size.width * 0.92f, this.size.height * 0.05f),
            )
            drawCircle(
                Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent)),
                radius = this.size.minDimension * 0.95f,
                center = Offset(this.size.width * 0.02f, this.size.height * 1.05f),
            )
            // Fine diagonal sheen lines, kept subtle.
            for (i in 0..4) {
                val x = this.size.width * (0.55f + i * 0.11f)
                drawLine(
                    Color.White.copy(alpha = 0.10f),
                    Offset(x, this.size.height), Offset(x + this.size.height * 0.55f, 0f),
                    strokeWidth = 2f,
                )
            }
        }
        Column(
            Modifier.fillMaxSize().padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = if (size == V2BannerSize.FULL) MaterialTheme.typography.titleLarge
                        else MaterialTheme.typography.titleMedium,
                        color = Color.White, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            subtitle, style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.88f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (badge != null) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.32f))
                            .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(badge, style = MaterialTheme.typography.labelMedium,
                            color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (footerLabel != null) {
                Text(footerLabel, style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.92f), fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Dashboard card reorder controls
// ---------------------------------------------------------------------------

data class V2DashboardCardItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val visible: Boolean = true,
    val pinned: Boolean = false,
)

/**
 * Reorder/visibility editor for dashboard cards. Order lives in the parent;
 * this list only reports intent: move by delta (-1/+1), toggle, pin, reset.
 */
@Composable
fun V2DashboardReorderList(
    items: List<V2DashboardCardItem>,
    onMove: (id: String, delta: Int) -> Unit,
    onToggleVisible: (id: String, visible: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onTogglePinned: ((id: String, pinned: Boolean) -> Unit)? = null,
    onReset: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onReset != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onReset) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp)); Text("Atur ulang urutan")
                }
            }
        }
        if (items.isEmpty()) {
            V2EmptyState("Tidak ada kartu", message = "Kartu dashboard akan muncul di sini.")
        }
        items.forEachIndexed { index, item ->
            V2GlassCard(
                modifier = Modifier.fillMaxWidth().alpha(if (item.visible) 1f else 0.55f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Menu, contentDescription = "Urutan ${index + 1}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        if (item.subtitle != null) {
                            Text(item.subtitle, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (item.pinned) V2StatusPill("Disematkan", V2Tone.INFO)
                    }
                    IconButton(
                        onClick = { onMove(item.id, -1) }, enabled = index > 0,
                    ) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Naikkan ${item.title}") }
                    IconButton(
                        onClick = { onMove(item.id, 1) }, enabled = index < items.lastIndex,
                    ) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Turunkan ${item.title}") }
                    if (onTogglePinned != null) {
                        TextButton(onClick = { onTogglePinned(item.id, !item.pinned) }) {
                            Text(if (item.pinned) "Lepas" else "Semat")
                        }
                    }
                    Switch(
                        checked = item.visible,
                        onCheckedChange = { onToggleVisible(item.id, it) },
                    )
                }
            }
        }
        Text(
            "Kartu yang dimatikan tetap tersimpan dan bisa ditampilkan lagi kapan saja.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Thin labeled progress row (storage, battery, quota, sync). */
@Composable
fun V2ProgressRow(
    label: String,
    fraction: Float,
    modifier: Modifier = Modifier,
    valueLabel: String? = null,
    tone: V2Tone = V2Tone.INFO,
) {
    val color = when (tone) {
        V2Tone.SUCCESS -> Color(0xFF2FBF71)
        V2Tone.WARNING -> MaterialTheme.colorScheme.tertiary
        V2Tone.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (valueLabel != null) {
                Text(valueLabel, style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold, color = color)
            }
        }
        LinearProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
            color = color,
            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        )
    }
}
