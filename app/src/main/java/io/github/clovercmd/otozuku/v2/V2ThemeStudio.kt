package io.github.clovercmd.otozuku.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Otozuku v2 Theme Studio: nine original palettes, light/dark/system,
 * glass blur / corner / side-nav tuning, and banner preset picking.
 *
 * The parent persists [V2ThemeChoice] and applies it with [v2ColorScheme]
 * (pass the platform dynamic scheme for [V2ThemeId.DYNAMIC] on Android 12+).
 */

enum class V2ThemeId(val label: String, val tagline: String) {
    GRAPHITE("Graphite", "Grafit dalam dengan lime elektrik — identitas asli Otozuku."),
    MOCHA("Mocha", "Cokelat hangat dan krem, tenang untuk sesi panjang."),
    SAKURA("Sakura", "Merah muda lembut di atas plum gelap."),
    LAVENDER("Lavender", "Ungu berkabut dengan aksen perak."),
    ZAMRUD("Zamrud", "Hijau zamrud pekat, segar dan tegas."),
    OCEAN("Ocean", "Biru samudra dengan cyan terang."),
    SUNSET("Sunset", "Oranye senja dan amber menyala."),
    MONO("Mono", "Monokrom baja, tanpa distraksi warna."),
    DYNAMIC("Dynamic", "Mengikuti warna wallpaper perangkat (Android 12+)."),
}

enum class V2DarkMode(val label: String) {
    SYSTEM("Sistem"), LIGHT("Terang"), DARK("Gelap")
}

data class V2ThemeChoice(
    val themeId: V2ThemeId = V2ThemeId.GRAPHITE,
    val darkMode: V2DarkMode = V2DarkMode.DARK,
    /** Glass blur radius in dp, 0..40. Parent applies it to the backdrop. */
    val blurDp: Float = 24f,
    /** Card corner radius in dp, 8..36. */
    val cornerDp: Float = 24f,
    /** Glass surface opacity, 0.35..1. */
    val glassOpacity: Float = 0.78f,
    val sideNavigation: Boolean = false,
    /** Side navigation rail width in dp, 64..120. */
    val sideNavWidthDp: Float = 84f,
    val bannerPreset: V2BannerPreset = V2BannerPreset.GRAPHITE_LIME,
) {
    fun coerced(): V2ThemeChoice = copy(
        blurDp = blurDp.coerceIn(0f, 40f),
        cornerDp = cornerDp.coerceIn(8f, 36f),
        glassOpacity = glassOpacity.coerceIn(0.35f, 1f),
        sideNavWidthDp = sideNavWidthDp.coerceIn(64f, 120f),
    )
}

/** Seed colors for one palette; full schemes are derived below. */
data class V2Palette(
    val id: V2ThemeId,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val darkBackground: Color,
    val lightBackground: Color,
    val banner: V2BannerPreset,
)

val V2Palettes: List<V2Palette> = listOf(
    V2Palette(V2ThemeId.GRAPHITE, Color(0xFF8DFF2F), Color(0xFF00CFFF), Color(0xFFFFB020),
        Color(0xFF0C0F12), Color(0xFFF3F6F0), V2BannerPreset.GRAPHITE_LIME),
    V2Palette(V2ThemeId.MOCHA, Color(0xFFD9A05B), Color(0xFFB08968), Color(0xFFE6CCB2),
        Color(0xFF1D140E), Color(0xFFFAF3EA), V2BannerPreset.MOCHA_CREAM),
    V2Palette(V2ThemeId.SAKURA, Color(0xFFFF8FAB), Color(0xFFFFC2D4), Color(0xFFC77DFF),
        Color(0xFF21121B), Color(0xFFFFF2F6), V2BannerPreset.SAKURA_DUSK),
    V2Palette(V2ThemeId.LAVENDER, Color(0xFFB8A9F9), Color(0xFF8EC5FC), Color(0xFFF0ABFC),
        Color(0xFF17142A), Color(0xFFF4F2FF), V2BannerPreset.LAVENDER_FOG),
    V2Palette(V2ThemeId.ZAMRUD, Color(0xFF2FE6A7), Color(0xFF34D399), Color(0xFFFACC15),
        Color(0xFF062018), Color(0xFFEDFAF4), V2BannerPreset.EMERALD_MIST),
    V2Palette(V2ThemeId.OCEAN, Color(0xFF38BDF8), Color(0xFF22D3EE), Color(0xFF818CF8),
        Color(0xFF061826), Color(0xFFEFF7FF), V2BannerPreset.DEEP_OCEAN),
    V2Palette(V2ThemeId.SUNSET, Color(0xFFFF8A3D), Color(0xFFFF5A5F), Color(0xFFFFD166),
        Color(0xFF221106), Color(0xFFFFF4E8), V2BannerPreset.SUNSET_EMBER),
    V2Palette(V2ThemeId.MONO, Color(0xFFE5E7EB), Color(0xFF9CA3AF), Color(0xFFFFFFFF),
        Color(0xFF0E0F11), Color(0xFFF5F5F5), V2BannerPreset.MONO_STEEL),
    // Dynamic falls back to Graphite seeds until the parent injects the
    // platform scheme; the preview says so instead of pretending.
    V2Palette(V2ThemeId.DYNAMIC, Color(0xFF8DFF2F), Color(0xFF00CFFF), Color(0xFFFFB020),
        Color(0xFF0C0F12), Color(0xFFF3F6F0), V2BannerPreset.AURORA),
)

fun v2Palette(id: V2ThemeId): V2Palette = V2Palettes.first { it.id == id }

/**
 * Build the Material3 scheme for a choice. For [V2ThemeId.DYNAMIC], pass
 * [dynamicScheme] (e.g. dynamicDarkColorScheme(context)) when available;
 * otherwise the Graphite fallback is returned and the UI labels it as such.
 */
fun v2ColorScheme(
    choice: V2ThemeChoice,
    systemDark: Boolean,
    dynamicScheme: ColorScheme? = null,
): ColorScheme {
    val dark = when (choice.darkMode) {
        V2DarkMode.SYSTEM -> systemDark
        V2DarkMode.LIGHT -> false
        V2DarkMode.DARK -> true
    }
    if (choice.themeId == V2ThemeId.DYNAMIC && dynamicScheme != null) return dynamicScheme
    val palette = v2Palette(choice.themeId)
    val opacity = choice.coerced().glassOpacity
    return if (dark) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = Color(0xFF101408),
            primaryContainer = palette.primary.copy(alpha = 0.28f),
            onPrimaryContainer = Color.White,
            secondary = palette.secondary,
            onSecondary = Color(0xFF06121A),
            secondaryContainer = palette.secondary.copy(alpha = 0.28f),
            onSecondaryContainer = Color.White,
            tertiary = palette.tertiary,
            background = palette.darkBackground,
            onBackground = Color(0xFFF2F5F7),
            surface = Color(0xFF1C232B).copy(alpha = opacity),
            onSurface = Color(0xFFF2F5F7),
            surfaceVariant = Color(0xFF28313C).copy(alpha = (opacity + 0.12f).coerceAtMost(1f)),
            onSurfaceVariant = Color(0xFFB4C0CC),
            outline = Color.White.copy(alpha = 0.35f),
            outlineVariant = Color.White.copy(alpha = 0.16f),
        )
    } else {
        lightColorScheme(
            primary = palette.primary.copy(alpha = 1f),
            onPrimary = Color.White,
            primaryContainer = palette.primary.copy(alpha = 0.22f),
            onPrimaryContainer = Color(0xFF1A1D21),
            secondary = palette.secondary,
            onSecondary = Color.White,
            secondaryContainer = palette.secondary.copy(alpha = 0.22f),
            onSecondaryContainer = Color(0xFF1A1D21),
            tertiary = palette.tertiary,
            background = palette.lightBackground,
            onBackground = Color(0xFF171B20),
            surface = Color.White.copy(alpha = opacity),
            onSurface = Color(0xFF171B20),
            surfaceVariant = Color(0xFFE8ECEF).copy(alpha = (opacity + 0.12f).coerceAtMost(1f)),
            onSurfaceVariant = Color(0xFF4A5560),
            outline = Color.Black.copy(alpha = 0.28f),
            outlineVariant = Color.Black.copy(alpha = 0.12f),
        )
    }
}

@Composable
fun V2ThemeStudio(
    choice: V2ThemeChoice,
    onChoiceChange: (V2ThemeChoice) -> Unit,
    modifier: Modifier = Modifier,
    dynamicAvailable: Boolean = false,
    onReset: (() -> Unit)? = null,
) {
    val current = choice.coerced()
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        V2SectionHeader(
            "Theme Studio",
            eyebrow = "Liquid Glass",
            subtitle = "Sembilan tema original. Perubahan langsung terlihat di pratinjau.",
            actionLabel = if (onReset != null) "Atur ulang" else null,
            onAction = onReset,
        )

        V2ThemePreview(current, dynamicAvailable)

        V2SectionHeader("Mode tampilan", subtitle = "Sistem mengikuti pengaturan perangkat.")
        V2FilterChips(
            options = V2DarkMode.entries.map { it.name to it.label },
            selectedId = current.darkMode.name,
            onSelect = { id ->
                onChoiceChange(current.copy(darkMode = V2DarkMode.valueOf(id)))
            },
        )

        V2SectionHeader("Tema warna")
        // 3-column palette grid built from rows (safe inside any scroll parent).
        V2Palettes.chunked(3).forEach { rowPalettes ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowPalettes.forEach { palette ->
                    V2PaletteSwatch(
                        palette = palette,
                        selected = palette.id == current.themeId,
                        darkPreview = current.darkMode != V2DarkMode.LIGHT,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onChoiceChange(
                                current.copy(themeId = palette.id, bannerPreset = palette.banner)
                            )
                        },
                    )
                }
                repeat(3 - rowPalettes.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        val selectedPalette = v2Palette(current.themeId)
        Text(
            "${selectedPalette.id.label} — ${selectedPalette.id.tagline}" +
                if (current.themeId == V2ThemeId.DYNAMIC && !dynamicAvailable)
                    " Perangkat ini belum menyediakan warna dinamis, jadi pratinjau memakai Graphite."
                else "",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        V2SectionHeader("Kaca & bentuk")
        V2GlassCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                V2SliderRow(
                    label = "Blur kaca",
                    valueLabel = "${current.blurDp.toInt()} dp",
                    value = current.blurDp, range = 0f..40f,
                    onValueChange = { onChoiceChange(current.copy(blurDp = it)) },
                )
                V2SliderRow(
                    label = "Sudut kartu",
                    valueLabel = "${current.cornerDp.toInt()} dp",
                    value = current.cornerDp, range = 8f..36f,
                    onValueChange = { onChoiceChange(current.copy(cornerDp = it)) },
                )
                V2SliderRow(
                    label = "Opasitas kaca",
                    valueLabel = "${(current.glassOpacity * 100).toInt()}%",
                    value = current.glassOpacity, range = 0.35f..1f,
                    onValueChange = { onChoiceChange(current.copy(glassOpacity = it)) },
                )
            }
        }

        V2SectionHeader("Navigasi samping",
            subtitle = "Rail vertikal untuk layar lebar dan mode satu tangan.")
        V2GlassCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Aktifkan navigasi samping",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        Text("Menggantikan bilah bawah dengan rail di sisi kiri.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = current.sideNavigation,
                        onCheckedChange = { onChoiceChange(current.copy(sideNavigation = it)) },
                    )
                }
                V2SliderRow(
                    label = "Lebar rail",
                    valueLabel = "${current.sideNavWidthDp.toInt()} dp",
                    value = current.sideNavWidthDp, range = 64f..120f,
                    enabled = current.sideNavigation,
                    onValueChange = { onChoiceChange(current.copy(sideNavWidthDp = it)) },
                )
            }
        }

        V2SectionHeader("Banner dashboard", subtitle = "Preset gradien untuk kartu banner utama.")
        V2BannerPreset.entries.chunked(2).forEach { rowPresets ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowPresets.forEach { preset ->
                    Box(Modifier.weight(1f)) {
                        V2BannerCard(
                            title = preset.label,
                            preset = preset,
                            size = V2BannerSize.HALF,
                            badge = if (preset == current.bannerPreset) "Dipakai" else null,
                            onClick = { onChoiceChange(current.copy(bannerPreset = preset)) },
                        )
                        if (preset == current.bannerPreset) {
                            Box(
                                Modifier.align(Alignment.BottomEnd).padding(10.dp)
                                    .size(26.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = "Preset terpilih",
                                    Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                }
                if (rowPresets.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun V2PaletteSwatch(
    palette: V2Palette,
    selected: Boolean,
    darkPreview: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.clip(shape)
            .background(
                if (darkPreview) palette.darkBackground else palette.lightBackground
            )
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) palette.primary
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                shape,
            )
            .clickable { onClick() }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(palette.primary, palette.secondary, palette.tertiary).forEach { color ->
                Box(Modifier.size(18.dp).clip(CircleShape).background(color)
                    .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape))
            }
            Spacer(Modifier.weight(1f))
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = "Tema terpilih",
                    Modifier.size(18.dp), tint = palette.primary)
            }
        }
        Text(
            palette.id.label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (darkPreview) Color(0xFFF2F5F7) else Color(0xFF171B20),
        )
        Box(
            Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(listOf(palette.primary, palette.secondary)))
        )
    }
}

/** Live mini phone preview rendered with the candidate palette only. */
@Composable
fun V2ThemePreview(choice: V2ThemeChoice, dynamicAvailable: Boolean = false) {
    val current = choice.coerced()
    val palette = v2Palette(current.themeId)
    val dark = current.darkMode != V2DarkMode.LIGHT
    val background = if (dark) palette.darkBackground else palette.lightBackground
    val onBackground = if (dark) Color(0xFFF2F5F7) else Color(0xFF171B20)
    val muted = if (dark) Color(0xFFB4C0CC) else Color(0xFF4A5560)
    val cardColor = (if (dark) Color(0xFF1C232B) else Color.White)
        .copy(alpha = current.glassOpacity)
    val corner = RoundedCornerShape(current.cornerDp.dp)

    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        background,
                        palette.primary.copy(alpha = if (dark) 0.16f else 0.20f),
                        background,
                    )
                )
            )
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
                RoundedCornerShape(30.dp))
            .padding(16.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (current.sideNavigation) {
                Column(
                    Modifier.width(current.sideNavWidthDp.dp).clip(corner)
                        .background(cardColor)
                        .border(1.dp, Color.White.copy(alpha = 0.22f), corner)
                        .padding(vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    listOf(Icons.Filled.Home, Icons.Filled.Star, Icons.Filled.List, Icons.Filled.Settings)
                        .forEachIndexed { index, icon ->
                            Box(
                                Modifier.size(40.dp).clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (index == 0) palette.primary.copy(alpha = 0.22f)
                                        else Color.Transparent
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(icon, contentDescription = null,
                                    tint = if (index == 0) palette.primary else muted)
                            }
                        }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Otozuku", style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, color = onBackground)
                        Text(
                            "${palette.id.label} · ${current.darkMode.label}" +
                                if (current.themeId == V2ThemeId.DYNAMIC && !dynamicAvailable)
                                    " · fallback Graphite" else "",
                            style = MaterialTheme.typography.bodyMedium, color = muted,
                        )
                    }
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(Color(0xFF2FBF71).copy(alpha = 0.20f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("Shizuku aktif", style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF2FBF71), fontWeight = FontWeight.Bold)
                    }
                }
                V2BannerCard(
                    title = "Dashboard",
                    subtitle = "Banner ${current.bannerPreset.label}",
                    preset = current.bannerPreset,
                    size = V2BannerSize.HALF,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("Otomasi" to "12 aktif", "Plugin" to "8 terpasang").forEach { (title, value) ->
                        Column(
                            Modifier.weight(1f).clip(corner).background(cardColor)
                                .border(1.dp, Color.White.copy(alpha = 0.22f), corner)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(title.uppercase(), style = MaterialTheme.typography.labelMedium,
                                color = muted, fontWeight = FontWeight.Bold)
                            Text(value, style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold, color = onBackground)
                            Box(
                                Modifier.fillMaxWidth().height(5.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Brush.horizontalGradient(
                                        listOf(palette.primary, palette.secondary)))
                            )
                        }
                    }
                }
                Text(
                    "Blur ${current.blurDp.toInt()} dp · sudut ${current.cornerDp.toInt()} dp · " +
                        "kaca ${(current.glassOpacity * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium, color = muted,
                )
            }
        }
    }
}

@Composable
fun V2SliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueLabel, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            enabled = enabled,
        )
    }
}
