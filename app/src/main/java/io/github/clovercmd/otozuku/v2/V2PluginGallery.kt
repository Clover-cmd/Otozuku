package io.github.clovercmd.otozuku.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Otozuku v2 Plugin Gallery: banner cards (full featured + half grid),
 * search/filter/sort, and a detail surface with Action / Web UI / update /
 * uninstall / granular permissions / log sections.
 *
 * Install and update go through swipe-to-confirm; the parent performs the
 * real install and reports busy/confirmed back. Permissions are default-deny
 * in copy and in behavior: every toggle is a callback, nothing self-grants.
 */

enum class V2PermissionRisk(val label: String, val tone: V2Tone) {
    LOW("Risiko rendah", V2Tone.SUCCESS),
    MEDIUM("Risiko sedang", V2Tone.WARNING),
    HIGH("Risiko tinggi", V2Tone.ERROR),
}

data class V2PluginPermissionUi(
    val id: String,
    val name: String,
    val description: String,
    val granted: Boolean = false,
    val risk: V2PermissionRisk = V2PermissionRisk.LOW,
)

data class V2PluginActionUi(
    val id: String,
    val title: String,
    val description: String = "",
    val requiresPermission: String? = null,
)

data class V2PluginUiItem(
    val id: String,
    val name: String,
    val author: String,
    val description: String,
    val version: String,
    val latestVersion: String = version,
    val installed: Boolean = false,
    val enabled: Boolean = true,
    val favorite: Boolean = false,
    val featured: Boolean = false,
    val bannerPreset: V2BannerPreset = V2BannerPreset.DEEP_OCEAN,
    val downloadsLabel: String = "",
    val rating: Float = 0f,
    val sizeLabel: String = "",
    val updatedLabel: String = "",
    val category: String = "Umum",
    val verifiedAuthor: Boolean = false,
    val permissions: List<V2PluginPermissionUi> = emptyList(),
    val actions: List<V2PluginActionUi> = emptyList(),
    val hasWebUi: Boolean = false,
    val logs: List<String> = emptyList(),
) {
    val updateAvailable: Boolean
        get() = installed && latestVersion != version
}

enum class V2PluginFilter(val label: String) {
    ALL("Semua"), INSTALLED("Terpasang"), UPDATES("Ada update"), FAVORITES("Favorit")
}

enum class V2PluginSort(val label: String) {
    POPULAR("Populer"), RATING("Rating"), NEWEST("Terbaru"), NAME("Nama")
}

// ---------------------------------------------------------------------------
// Gallery
// ---------------------------------------------------------------------------

/**
 * Full-height gallery (owns a LazyColumn). [busyPluginId] shows progress on
 * that card's swipe control while the parent installs/updates it.
 */
@Composable
fun V2PluginGallery(
    plugins: List<V2PluginUiItem>,
    onOpenPlugin: (V2PluginUiItem) -> Unit,
    onInstall: (V2PluginUiItem) -> Unit,
    onUpdate: (V2PluginUiItem) -> Unit,
    onToggleFavorite: (V2PluginUiItem, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    loadState: V2LoadState = V2LoadState.CONTENT,
    errorMessage: String? = null,
    onRetry: (() -> Unit)? = null,
    busyPluginId: String? = null,
    header: (@Composable () -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(V2PluginFilter.ALL) }
    var sort by remember { mutableStateOf(V2PluginSort.POPULAR) }
    var category by remember { mutableStateOf("ALL") }

    val categories = remember(plugins) {
        listOf("ALL" to "Semua kategori") +
            plugins.map { it.category }.distinct().sorted().map { it to it }
    }
    val visible = remember(plugins, query, filter, sort, category) {
        plugins
            .filter {
                when (filter) {
                    V2PluginFilter.ALL -> true
                    V2PluginFilter.INSTALLED -> it.installed
                    V2PluginFilter.UPDATES -> it.updateAvailable
                    V2PluginFilter.FAVORITES -> it.favorite
                }
            }
            .filter { category == "ALL" || it.category == category }
            .filter {
                query.isBlank() ||
                    it.name.contains(query, ignoreCase = true) ||
                    it.author.contains(query, ignoreCase = true) ||
                    it.description.contains(query, ignoreCase = true) ||
                    it.category.contains(query, ignoreCase = true)
            }
            .let { filtered ->
                when (sort) {
                    V2PluginSort.POPULAR -> filtered
                    V2PluginSort.RATING -> filtered.sortedByDescending { it.rating }
                    V2PluginSort.NEWEST -> filtered.sortedByDescending { it.updatedLabel }
                    V2PluginSort.NAME -> filtered.sortedBy { it.name.lowercase() }
                }
            }
    }
    val featured = visible.firstOrNull { it.featured }
    val rest = visible.filter { it.id != featured?.id }
    val updateCount = plugins.count { it.updateAvailable }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (header != null) item { header() }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                V2SectionHeader(
                    "Plugin Gallery",
                    eyebrow = "Perluas Otozuku",
                    subtitle = if (updateCount > 0)
                        "$updateCount plugin punya update menunggu."
                    else "Izin granular, default ditolak, bisa dicabut kapan saja.",
                )
                V2SearchField(query, { query = it }, placeholder = "Cari plugin, pembuat, kategori…")
                V2FilterChips(
                    options = V2PluginFilter.entries.map { it.name to it.label },
                    selectedId = filter.name,
                    onSelect = { filter = V2PluginFilter.valueOf(it) },
                )
                if (categories.size > 2) {
                    V2FilterChips(
                        options = categories,
                        selectedId = category,
                        onSelect = { category = it },
                    )
                }
                V2FilterChips(
                    options = V2PluginSort.entries.map { it.name to it.label },
                    selectedId = sort.name,
                    onSelect = { sort = V2PluginSort.valueOf(it) },
                )
            }
        }
        when {
            loadState == V2LoadState.LOADING -> item { V2LoadingState(label = "Memuat galeri…") }
            loadState == V2LoadState.ERROR -> item {
                V2ErrorState("Galeri gagal dimuat", message = errorMessage, onRetry = onRetry)
            }
            visible.isEmpty() -> item {
                V2EmptyState(
                    when (filter) {
                        V2PluginFilter.INSTALLED -> "Belum ada plugin terpasang"
                        V2PluginFilter.UPDATES -> "Semua plugin mutakhir"
                        V2PluginFilter.FAVORITES -> "Belum ada favorit"
                        V2PluginFilter.ALL -> "Tidak ada hasil"
                    },
                    message = "Coba ubah pencarian atau filter.",
                    actionLabel = "Bersihkan filter",
                    onAction = {
                        query = ""; filter = V2PluginFilter.ALL; category = "ALL"
                    },
                )
            }
            else -> {
                if (featured != null) {
                    item(key = "featured-${featured.id}") {
                        V2PluginBannerCard(
                            plugin = featured,
                            size = V2BannerSize.FULL,
                            busy = busyPluginId == featured.id,
                            onOpen = { onOpenPlugin(featured) },
                            onInstall = { onInstall(featured) },
                            onUpdate = { onUpdate(featured) },
                            onToggleFavorite = {
                                onToggleFavorite(featured, !featured.favorite)
                            },
                        )
                    }
                }
                items(rest.chunked(2), key = { row -> row.joinToString("|") { it.id } }) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { plugin ->
                            Box(Modifier.weight(1f)) {
                                V2PluginBannerCard(
                                    plugin = plugin,
                                    size = V2BannerSize.HALF,
                                    busy = busyPluginId == plugin.id,
                                    onOpen = { onOpenPlugin(plugin) },
                                    onInstall = { onInstall(plugin) },
                                    onUpdate = { onUpdate(plugin) },
                                    onToggleFavorite = {
                                        onToggleFavorite(plugin, !plugin.favorite)
                                    },
                                )
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
fun V2PluginBannerCard(
    plugin: V2PluginUiItem,
    onOpen: () -> Unit,
    onInstall: () -> Unit,
    onUpdate: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    size: V2BannerSize = V2BannerSize.HALF,
    busy: Boolean = false,
) {
    V2GlassCard(modifier = modifier.fillMaxWidth(), onClick = onOpen,
        contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Box {
                V2BannerCard(
                    title = plugin.name,
                    subtitle = if (size == V2BannerSize.FULL) plugin.description else null,
                    preset = plugin.bannerPreset,
                    size = size,
                    badge = when {
                        plugin.updateAvailable -> "Update v${plugin.latestVersion}"
                        plugin.installed -> "Terpasang"
                        plugin.featured -> "Unggulan"
                        else -> plugin.category
                    },
                    footerLabel = if (size == V2BannerSize.FULL)
                        listOf(plugin.downloadsLabel, plugin.sizeLabel)
                            .filter { it.isNotBlank() }.joinToString(" · ")
                            .ifBlank { null }
                    else null,
                )
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .size(36.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.35f)),
                ) {
                    Icon(
                        if (plugin.favorite) Icons.Filled.Favorite
                        else Icons.Filled.FavoriteBorder,
                        contentDescription = if (plugin.favorite) "Hapus dari favorit"
                        else "Tambah ke favorit",
                        tint = if (plugin.favorite) Color(0xFFFF5A7A) else Color.White,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            if (size == V2BannerSize.HALF) {
                Text(plugin.name, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(plugin.author, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                if (plugin.verifiedAuthor) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Pembuat terverifikasi",
                        Modifier.size(15.dp), tint = MaterialTheme.colorScheme.secondary)
                }
                Spacer(Modifier.weight(1f))
                if (plugin.rating > 0f) {
                    Icon(Icons.Filled.Star, contentDescription = null,
                        Modifier.size(15.dp), tint = MaterialTheme.colorScheme.tertiary)
                    Text(" ${"%.1f".format(plugin.rating)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold)
                }
            }
            Text(
                "v${plugin.version}" +
                    if (plugin.downloadsLabel.isNotBlank()) " · ${plugin.downloadsLabel}" else "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when {
                plugin.updateAvailable -> V2SwipeToConfirm(
                    label = "Geser untuk update",
                    busy = busy,
                    onConfirm = onUpdate,
                )
                plugin.installed -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    V2StatusPill(
                        if (plugin.enabled) "Aktif" else "Nonaktif",
                        if (plugin.enabled) V2Tone.SUCCESS else V2Tone.NEUTRAL,
                    )
                    Text(
                        "${plugin.permissions.count { it.granted }}/${plugin.permissions.size} izin",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> V2SwipeToConfirm(
                    label = "Geser untuk pasang",
                    busy = busy,
                    onConfirm = onInstall,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Detail
// ---------------------------------------------------------------------------

private enum class PluginTab(val label: String) {
    OVERVIEW("Ringkasan"), ACTIONS("Aksi"), WEB_UI("Web UI"),
    PERMISSIONS("Izin"), LOGS("Log")
}

@Composable
fun V2PluginDetail(
    plugin: V2PluginUiItem,
    onBack: () -> Unit,
    onInstall: () -> Unit,
    onUpdate: () -> Unit,
    onUninstall: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleFavorite: (Boolean) -> Unit,
    onTogglePermission: (permissionId: String, granted: Boolean) -> Unit,
    onRunAction: (actionId: String) -> Unit,
    onOpenWebUi: () -> Unit,
    modifier: Modifier = Modifier,
    installBusy: Boolean = false,
    uninstallBusy: Boolean = false,
    actionBusyId: String? = null,
    onClearLogs: (() -> Unit)? = null,
) {
    var tab by remember(plugin.id) { mutableStateOf(PluginTab.OVERVIEW) }
    var confirmUninstall by remember(plugin.id) { mutableStateOf(false) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = "Kembali")
            }
            Text(plugin.category, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { onToggleFavorite(!plugin.favorite) }) {
                Icon(
                    if (plugin.favorite) Icons.Filled.Favorite
                    else Icons.Filled.FavoriteBorder,
                    contentDescription = if (plugin.favorite) "Hapus dari favorit"
                    else "Tambah ke favorit",
                    tint = if (plugin.favorite) Color(0xFFFF5A7A)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        V2BannerCard(
            title = plugin.name,
            subtitle = "oleh ${plugin.author}",
            preset = plugin.bannerPreset,
            badge = "v${plugin.version}",
            footerLabel = listOf(plugin.downloadsLabel, plugin.sizeLabel, plugin.updatedLabel)
                .filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (plugin.rating > 0f) {
                V2StatusPill("Rating ${"%.1f".format(plugin.rating)}", V2Tone.WARNING)
            }
            if (plugin.verifiedAuthor) V2StatusPill("Pembuat terverifikasi", V2Tone.INFO)
            when {
                plugin.updateAvailable ->
                    V2StatusPill("Update v${plugin.latestVersion}", V2Tone.WARNING)
                plugin.installed && plugin.enabled -> V2StatusPill("Aktif", V2Tone.SUCCESS)
                plugin.installed -> V2StatusPill("Nonaktif", V2Tone.NEUTRAL)
                else -> V2StatusPill("Belum terpasang", V2Tone.NEUTRAL)
            }
        }

        // Primary install/update swipe, always visible above the tabs.
        when {
            plugin.updateAvailable -> V2SwipeToConfirm(
                label = "Geser untuk update ke v${plugin.latestVersion}",
                busy = installBusy,
                onConfirm = onUpdate,
            )
            !plugin.installed -> V2SwipeToConfirm(
                label = "Geser untuk memasang",
                busy = installBusy,
                onConfirm = onInstall,
            )
            else -> V2GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Plugin aktif", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        Text(
                            "Nonaktifkan untuk menghentikan semua aksi dan Web UI plugin ini.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = plugin.enabled, onCheckedChange = onToggleEnabled)
                }
            }
        }

        V2FilterChips(
            options = PluginTab.entries.map { it.name to it.label },
            selectedId = tab.name,
            onSelect = { tab = PluginTab.valueOf(it) },
        )

        when (tab) {
            PluginTab.OVERVIEW -> {
                V2SectionHeader("Tentang")
                Text(plugin.description, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                V2GlassCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        DetailRow("Versi terpasang",
                            if (plugin.installed) "v${plugin.version}" else "—")
                        DetailRow("Versi terbaru", "v${plugin.latestVersion}")
                        DetailRow("Ukuran", plugin.sizeLabel.ifBlank { "—" })
                        DetailRow("Diperbarui", plugin.updatedLabel.ifBlank { "—" })
                        DetailRow("Izin diberikan",
                            "${plugin.permissions.count { it.granted }} dari ${plugin.permissions.size}")
                        DetailRow("Web UI", if (plugin.hasWebUi) "Tersedia" else "Tidak ada")
                    }
                }
            }
            PluginTab.ACTIONS -> {
                V2SectionHeader("Aksi plugin",
                    subtitle = "Aksi berjalan hanya dengan izin yang sudah kamu berikan.")
                if (!plugin.installed) {
                    V2EmptyState("Pasang dulu",
                        message = "Aksi tersedia setelah plugin terpasang.")
                } else if (plugin.actions.isEmpty()) {
                    V2EmptyState("Tidak ada aksi",
                        message = "Plugin ini tidak mendaftarkan aksi yang bisa dijalankan manual.")
                } else {
                    plugin.actions.forEach { action ->
                        val missingPermission = action.requiresPermission != null &&
                            plugin.permissions.none {
                                it.id == action.requiresPermission && it.granted
                            }
                        V2GlassCard(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(action.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold)
                                    if (action.description.isNotBlank()) {
                                        Text(action.description,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (missingPermission) {
                                        Spacer(Modifier.height(4.dp))
                                        V2StatusPill(
                                            "Butuh izin: ${action.requiresPermission}",
                                            V2Tone.WARNING,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Button(
                                    onClick = { onRunAction(action.id) },
                                    enabled = plugin.enabled && !missingPermission &&
                                        actionBusyId == null,
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null,
                                        Modifier.size(17.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(if (actionBusyId == action.id) "Berjalan…" else "Jalankan")
                                }
                            }
                        }
                    }
                }
            }
            PluginTab.WEB_UI -> {
                V2SectionHeader("Web UI",
                    subtitle = "Antarmuka web lokal milik plugin, dibuka di dalam Otozuku.")
                when {
                    !plugin.hasWebUi -> V2EmptyState(
                        "Tidak ada Web UI",
                        message = "Plugin ini hanya menyediakan aksi, tanpa halaman web.",
                    )
                    !plugin.installed -> V2EmptyState(
                        "Pasang dulu",
                        message = "Web UI tersedia setelah plugin terpasang.",
                    )
                    else -> V2GlassCard(Modifier.fillMaxWidth(), strong = true) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(Icons.Filled.Settings, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "Web UI berjalan terisolasi dan hanya bisa memakai " +
                                        "izin yang sudah kamu berikan ke plugin ini.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Button(
                                onClick = onOpenWebUi,
                                enabled = plugin.enabled,
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) {
                                Text("Buka Web UI", fontWeight = FontWeight.Bold)
                            }
                            if (!plugin.enabled) {
                                Text("Aktifkan plugin dulu untuk membuka Web UI.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }
                }
            }
            PluginTab.PERMISSIONS -> {
                V2SectionHeader("Izin granular",
                    subtitle = "Default-nya ditolak. Berikan hanya yang benar-benar dibutuhkan.")
                if (plugin.permissions.isEmpty()) {
                    V2EmptyState("Tidak meminta izin",
                        message = "Plugin ini berjalan tanpa izin khusus.")
                }
                plugin.permissions.forEach { permission ->
                    V2GlassCard(
                        Modifier.fillMaxWidth(),
                        strong = permission.risk == V2PermissionRisk.HIGH && permission.granted,
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                if (permission.risk == V2PermissionRisk.HIGH)
                                    Icons.Filled.Warning else Icons.Filled.Lock,
                                contentDescription = null,
                                tint = when (permission.risk) {
                                    V2PermissionRisk.HIGH -> MaterialTheme.colorScheme.error
                                    V2PermissionRisk.MEDIUM -> MaterialTheme.colorScheme.tertiary
                                    V2PermissionRisk.LOW -> MaterialTheme.colorScheme.primary
                                },
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(permission.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold)
                                Text(permission.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(6.dp))
                                V2StatusPill(permission.risk.label, permission.risk.tone)
                            }
                            Switch(
                                checked = permission.granted,
                                onCheckedChange = {
                                    onTogglePermission(permission.id, it)
                                },
                            )
                        }
                    }
                }
            }
            PluginTab.LOGS -> {
                V2SectionHeader(
                    "Log plugin",
                    subtitle = "Keluaran terakhir dari plugin ini.",
                    actionLabel = if (onClearLogs != null && plugin.logs.isNotEmpty())
                        "Bersihkan" else null,
                    onAction = onClearLogs,
                )
                if (plugin.logs.isEmpty()) {
                    V2EmptyState("Log kosong",
                        message = "Belum ada aktivitas tercatat dari plugin ini.")
                } else {
                    V2GlassCard(Modifier.fillMaxWidth(), strong = true) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            plugin.logs.forEach { line ->
                                Text(
                                    line,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (plugin.installed) {
            Spacer(Modifier.height(4.dp))
            if (!confirmUninstall) {
                OutlinedButton(
                    onClick = { confirmUninstall = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Hapus plugin", color = MaterialTheme.colorScheme.error)
                }
            } else {
                V2GlassCard(Modifier.fillMaxWidth(), strong = true) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Filled.Warning, contentDescription = null,
                                tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "Menghapus ${plugin.name} juga mencabut semua izinnya. " +
                                    "Data plugin mungkin ikut terhapus.",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        V2SwipeToConfirm(
                            label = "Geser untuk menghapus",
                            busy = uninstallBusy,
                            destructive = true,
                            onConfirm = onUninstall,
                        )
                        OutlinedButton(
                            onClick = { confirmUninstall = false },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Batalkan") }
                    }
                }
            }
        }
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.Info, contentDescription = null, Modifier.size(17.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "Paket plugin diverifikasi tanda tangan dan checksum-nya sebelum dipasang. " +
                    "Plugin tidak pernah mendapat izin yang tidak kamu berikan.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    }
}

/** Compact update banner for dashboards when plugin updates are waiting. */
@Composable
fun V2PluginUpdateBanner(
    updateCount: Int,
    onOpenUpdates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (updateCount <= 0) return
    V2BannerCard(
        title = "$updateCount update plugin tersedia",
        subtitle = "Perbarui untuk perbaikan dan fitur terbaru.",
        preset = V2BannerPreset.SUNSET_EMBER,
        size = V2BannerSize.HALF,
        badge = "Update",
        footerLabel = "Ketuk untuk melihat",
        modifier = modifier,
        onClick = onOpenUpdates,
    )
}

@Composable
fun V2PluginRefreshRow(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    lastUpdatedLabel: String = "",
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            lastUpdatedLabel.ifBlank { "Katalog plugin" },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = onRefresh, enabled = !refreshing) {
            Icon(Icons.Filled.Refresh, contentDescription = null, Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (refreshing) "Memuat…" else "Muat ulang")
        }
    }
}
