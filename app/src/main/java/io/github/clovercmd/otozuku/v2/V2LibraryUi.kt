package io.github.clovercmd.otozuku.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Otozuku v2 Library: catalog of plugins / presets / themes, detail,
 * favorites, a developer console (local-first, Supabase-ready states), and
 * an upload-metadata form.
 *
 * UI models are deliberately local to this file so the parent can map core
 * entities onto them without coupling. Every action is a callback; nothing
 * here pretends an upload, login, or sync succeeded.
 */

enum class V2LibraryKind(val label: String) {
    PLUGIN("Plugin"), PRESET("Preset"), THEME("Tema")
}

data class V2LibraryItem(
    val id: String,
    val title: String,
    val author: String,
    val description: String,
    val kind: V2LibraryKind,
    val version: String,
    val downloadsLabel: String = "",
    val rating: Float = 0f,
    val favorite: Boolean = false,
    val installed: Boolean = false,
    val updateAvailable: Boolean = false,
    val bannerPreset: V2BannerPreset = V2BannerPreset.GRAPHITE_LIME,
    val tags: List<String> = emptyList(),
    val updatedLabel: String = "",
    val sizeLabel: String = "",
    val verifiedAuthor: Boolean = false,
)

enum class V2LibrarySort(val label: String) {
    POPULAR("Populer"), RATING("Rating"), NEWEST("Terbaru"), NAME("Nama")
}

// ---------------------------------------------------------------------------
// Catalog
// ---------------------------------------------------------------------------

/**
 * Full-height catalog. Search/filter/sort state is internal (seeded by the
 * initial params); item actions report through callbacks. Give it a bounded
 * height — it owns a LazyColumn.
 */
@Composable
fun V2LibraryCatalog(
    items: List<V2LibraryItem>,
    onOpenItem: (V2LibraryItem) -> Unit,
    onToggleFavorite: (V2LibraryItem, Boolean) -> Unit,
    onInstall: (V2LibraryItem) -> Unit,
    modifier: Modifier = Modifier,
    loadState: V2LoadState = V2LoadState.CONTENT,
    errorMessage: String? = null,
    onRetry: (() -> Unit)? = null,
    initialKind: V2LibraryKind? = null,
    header: (@Composable () -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    var kindId by remember { mutableStateOf(initialKind?.name ?: "ALL") }
    var favoritesOnly by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(V2LibrarySort.POPULAR) }

    val visible = remember(items, query, kindId, favoritesOnly, sort) {
        items
            .filter { kindId == "ALL" || it.kind.name == kindId }
            .filter { !favoritesOnly || it.favorite }
            .filter {
                query.isBlank() ||
                    it.title.contains(query, ignoreCase = true) ||
                    it.author.contains(query, ignoreCase = true) ||
                    it.description.contains(query, ignoreCase = true) ||
                    it.tags.any { tag -> tag.contains(query, ignoreCase = true) }
            }
            .let { filtered ->
                when (sort) {
                    V2LibrarySort.POPULAR -> filtered // parent order = popularity
                    V2LibrarySort.RATING -> filtered.sortedByDescending { it.rating }
                    V2LibrarySort.NEWEST -> filtered.sortedByDescending { it.updatedLabel }
                    V2LibrarySort.NAME -> filtered.sortedBy { it.title.lowercase() }
                }
            }
    }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (header != null) item { header() }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                V2SectionHeader(
                    "Library",
                    eyebrow = "Plugin · Preset · Tema",
                    subtitle = "Karya komunitas dan bawaan Otozuku, satu katalog.",
                )
                V2SearchField(query, { query = it }, placeholder = "Cari nama, pembuat, atau tag…")
                V2FilterChips(
                    options = listOf("ALL" to "Semua") +
                        V2LibraryKind.entries.map { it.name to it.label } +
                        listOf("FAV" to "Favorit"),
                    selectedId = if (favoritesOnly) "FAV" else kindId,
                    onSelect = { id ->
                        if (id == "FAV") {
                            favoritesOnly = true
                        } else {
                            favoritesOnly = false
                            kindId = id
                        }
                    },
                )
                V2FilterChips(
                    options = V2LibrarySort.entries.map { it.name to it.label },
                    selectedId = sort.name,
                    onSelect = { sort = V2LibrarySort.valueOf(it) },
                )
            }
        }
        when {
            loadState == V2LoadState.LOADING -> item { V2LoadingState(label = "Memuat katalog…") }
            loadState == V2LoadState.ERROR -> item {
                V2ErrorState("Katalog gagal dimuat", message = errorMessage, onRetry = onRetry)
            }
            visible.isEmpty() -> item {
                V2EmptyState(
                    if (favoritesOnly) "Belum ada favorit" else "Tidak ada hasil",
                    message = if (favoritesOnly)
                        "Ketuk ikon hati pada item untuk menyimpannya di sini."
                    else "Coba kata kunci atau filter lain.",
                    actionLabel = "Bersihkan filter",
                    onAction = { query = ""; kindId = "ALL"; favoritesOnly = false },
                )
            }
            else -> {
                item {
                    Text(
                        "${visible.size} item",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                    )
                }
                items(visible.chunked(2), key = { row -> row.joinToString("|") { it.id } }) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { item ->
                            Box(Modifier.weight(1f)) {
                                V2LibraryItemCard(
                                    item = item,
                                    onOpen = { onOpenItem(item) },
                                    onToggleFavorite = { onToggleFavorite(item, !item.favorite) },
                                    onInstall = { onInstall(item) },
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
fun V2LibraryItemCard(
    item: V2LibraryItem,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    V2GlassCard(modifier = modifier.fillMaxWidth(), onClick = onOpen,
        contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                V2BannerCard(
                    title = item.title,
                    preset = item.bannerPreset,
                    size = V2BannerSize.HALF,
                    badge = item.kind.label,
                )
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .size(36.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.35f)),
                ) {
                    Icon(
                        if (item.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = if (item.favorite) "Hapus dari favorit"
                        else "Tambah ke favorit",
                        tint = if (item.favorite) Color(0xFFFF5A7A) else Color.White,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Text(item.title, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.author, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                if (item.verifiedAuthor) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Pembuat terverifikasi",
                        Modifier.size(15.dp), tint = MaterialTheme.colorScheme.secondary)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (item.rating > 0f) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Star, contentDescription = null,
                            Modifier.size(15.dp), tint = MaterialTheme.colorScheme.tertiary)
                        Text(" ${"%.1f".format(item.rating)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold)
                    }
                }
                if (item.downloadsLabel.isNotBlank()) {
                    Text(item.downloadsLabel, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("v${item.version}", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when {
                item.updateAvailable -> V2StatusPill("Update tersedia", V2Tone.WARNING)
                item.installed -> V2StatusPill("Terpasang", V2Tone.SUCCESS)
                else -> OutlinedButton(onClick = onInstall, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(when (item.kind) {
                        V2LibraryKind.PLUGIN -> "Pasang"
                        V2LibraryKind.PRESET -> "Terapkan"
                        V2LibraryKind.THEME -> "Pakai tema"
                    })
                }
            }
        }
    }
}

/** Horizontal favorites strip for dashboards / profile pages. */
@Composable
fun V2FavoritesStrip(
    favorites: List<V2LibraryItem>,
    onOpenItem: (V2LibraryItem) -> Unit,
    onToggleFavorite: (V2LibraryItem, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onSeeAll: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        V2SectionHeader(
            "Favorit",
            subtitle = if (favorites.isEmpty()) null else "${favorites.size} item tersimpan",
            actionLabel = if (onSeeAll != null && favorites.isNotEmpty()) "Lihat semua" else null,
            onAction = onSeeAll,
        )
        if (favorites.isEmpty()) {
            V2EmptyState(
                "Belum ada favorit",
                message = "Item yang kamu tandai hati akan berkumpul di sini.",
            )
        } else {
            favorites.take(4).chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { item ->
                        Box(Modifier.weight(1f)) {
                            V2LibraryItemCard(
                                item = item,
                                onOpen = { onOpenItem(item) },
                                onToggleFavorite = { onToggleFavorite(item, false) },
                                onInstall = { onOpenItem(item) },
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Detail
// ---------------------------------------------------------------------------

@Composable
fun V2LibraryDetail(
    item: V2LibraryItem,
    onBack: () -> Unit,
    onToggleFavorite: (Boolean) -> Unit,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier,
    changelog: List<Pair<String, String>> = emptyList(),
    permissionsSummary: List<String> = emptyList(),
    installBusy: Boolean = false,
    installConfirmed: Boolean = false,
    onShare: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = "Kembali")
            }
            Text(item.kind.label, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (onShare != null) {
                IconButton(onClick = onShare) {
                    Icon(Icons.Filled.Share, contentDescription = "Bagikan")
                }
            }
            IconButton(onClick = { onToggleFavorite(!item.favorite) }) {
                Icon(
                    if (item.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (item.favorite) "Hapus dari favorit"
                    else "Tambah ke favorit",
                    tint = if (item.favorite) Color(0xFFFF5A7A)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        V2BannerCard(
            title = item.title,
            subtitle = "oleh ${item.author}",
            preset = item.bannerPreset,
            badge = "v${item.version}",
            footerLabel = listOf(item.downloadsLabel, item.sizeLabel, item.updatedLabel)
                .filter { it.isNotBlank() }.joinToString(" · ")
                .ifBlank { null },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (item.rating > 0f) {
                V2StatusPill("Rating ${"%.1f".format(item.rating)}", V2Tone.WARNING)
            }
            if (item.verifiedAuthor) V2StatusPill("Pembuat terverifikasi", V2Tone.INFO)
            if (item.installed) V2StatusPill("Terpasang", V2Tone.SUCCESS)
            if (item.updateAvailable) V2StatusPill("Update tersedia", V2Tone.WARNING)
        }
        if (item.tags.isNotEmpty()) {
            V2MultiFilterChips(
                options = item.tags.map { it to it },
                selectedIds = emptySet(),
                onToggle = {},
            )
        }
        V2SectionHeader("Tentang")
        Text(item.description, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (permissionsSummary.isNotEmpty()) {
            V2SectionHeader("Izin yang diminta",
                subtitle = "Semua izin bersifat opt-in dan bisa dicabut kapan saja.")
            V2GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    permissionsSummary.forEach { permission ->
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Filled.Check, contentDescription = null,
                                Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(permission, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        if (changelog.isNotEmpty()) {
            V2SectionHeader("Riwayat versi")
            changelog.forEach { (version, notes) ->
                V2GlassCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("v$version", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold)
                        Text(notes, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        V2SwipeToConfirm(
            label = when {
                item.updateAvailable -> "Geser untuk update"
                item.installed -> "Sudah terpasang"
                item.kind == V2LibraryKind.THEME -> "Geser untuk memakai tema"
                item.kind == V2LibraryKind.PRESET -> "Geser untuk menerapkan"
                else -> "Geser untuk memasang"
            },
            confirmedLabel = "Terpasang",
            busy = installBusy,
            confirmed = installConfirmed || (item.installed && !item.updateAvailable),
            onConfirm = onInstall,
        )
        Spacer(Modifier.height(8.dp))
    }
}

// ---------------------------------------------------------------------------
// Developer console (local-first, Supabase-ready)
// ---------------------------------------------------------------------------

enum class V2DevBackend(val label: String) {
    LOCAL("Lokal"),
    SUPABASE_READY("Supabase siap dikonfigurasi"),
    SUPABASE_CONNECTED("Supabase terhubung"),
}

enum class V2SubmissionStatus(val label: String, val tone: V2Tone) {
    DRAFT("Draf", V2Tone.NEUTRAL),
    PENDING_REVIEW("Menunggu tinjauan", V2Tone.WARNING),
    PUBLISHED("Terbit", V2Tone.SUCCESS),
    REJECTED("Ditolak", V2Tone.ERROR),
}

data class V2Submission(
    val id: String,
    val title: String,
    val kind: V2LibraryKind,
    val version: String,
    val status: V2SubmissionStatus,
    val downloadsLabel: String = "",
    val note: String = "",
)

data class V2DevConsoleState(
    val backend: V2DevBackend = V2DevBackend.LOCAL,
    val accountLabel: String = "",
    val totalDownloadsLabel: String = "0",
    val publishedCount: Int = 0,
    val averageRating: Float = 0f,
    val submissions: List<V2Submission> = emptyList(),
    val syncing: Boolean = false,
    val statusMessage: String = "",
)

@Composable
fun V2DeveloperConsole(
    state: V2DevConsoleState,
    onConnectSupabase: () -> Unit,
    onDisconnectSupabase: () -> Unit,
    onNewUpload: () -> Unit,
    onOpenSubmission: (V2Submission) -> Unit,
    modifier: Modifier = Modifier,
    onSyncNow: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        V2SectionHeader(
            "Developer Console",
            eyebrow = "Terbitkan karya",
            subtitle = "Mulai lokal, sambungkan Supabase saat siap rilis publik.",
        )
        V2BannerCard(
            title = when (state.backend) {
                V2DevBackend.LOCAL -> "Mode lokal"
                V2DevBackend.SUPABASE_READY -> "Supabase siap dikonfigurasi"
                V2DevBackend.SUPABASE_CONNECTED -> "Supabase terhubung"
            },
            subtitle = when (state.backend) {
                V2DevBackend.LOCAL ->
                    "Draf dan paket tersimpan di perangkat. Belum ada yang terbit ke publik."
                V2DevBackend.SUPABASE_READY ->
                    "Skema dan klien sudah siap. Masukkan Project URL dan anon key untuk mengaktifkan katalog online."
                V2DevBackend.SUPABASE_CONNECTED ->
                    state.accountLabel.ifBlank { "Katalog online aktif untuk akunmu." }
            },
            preset = V2BannerPreset.PLUM_NOIR,
            badge = state.backend.label,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            V2MetricCard(
                title = "Unduhan", value = state.totalDownloadsLabel,
                modifier = Modifier.weight(1f),
            )
            V2MetricCard(
                title = "Terbit", value = state.publishedCount.toString(),
                subtitle = if (state.averageRating > 0f)
                    "Rating rata-rata ${"%.1f".format(state.averageRating)}" else null,
                modifier = Modifier.weight(1f),
            )
        }
        if (state.statusMessage.isNotBlank()) {
            V2GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Filled.Info, contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(10.dp))
                    Text(state.statusMessage, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onNewUpload, modifier = Modifier.weight(1f).height(50.dp)) {
                Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Unggah baru", fontWeight = FontWeight.Bold)
            }
            when (state.backend) {
                V2DevBackend.SUPABASE_CONNECTED -> OutlinedButton(
                    onClick = onDisconnectSupabase, modifier = Modifier.height(50.dp),
                ) { Text("Putuskan") }
                else -> OutlinedButton(
                    onClick = onConnectSupabase, modifier = Modifier.height(50.dp),
                ) { Text("Hubungkan Supabase") }
            }
        }
        if (onSyncNow != null && state.backend == V2DevBackend.SUPABASE_CONNECTED) {
            OutlinedButton(
                onClick = onSyncNow, enabled = !state.syncing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.syncing) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Menyinkronkan…")
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sinkronkan sekarang")
                }
            }
        }
        V2SectionHeader("Karyamu", subtitle = "${state.submissions.size} kiriman")
        if (state.submissions.isEmpty()) {
            V2EmptyState(
                "Belum ada kiriman",
                message = "Unggah plugin, preset, atau tema pertamamu. Draf lokal aman sebelum terbit.",
                actionLabel = "Buat unggahan",
                onAction = onNewUpload,
            )
        }
        state.submissions.forEach { submission ->
            V2GlassCard(
                Modifier.fillMaxWidth(),
                onClick = { onOpenSubmission(submission) },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(submission.title, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(
                            "${submission.kind.label} · v${submission.version}" +
                                if (submission.downloadsLabel.isNotBlank())
                                    " · ${submission.downloadsLabel}" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (submission.note.isNotBlank()) {
                            Text(submission.note, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    V2StatusPill(submission.status.label, submission.status.tone)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ---------------------------------------------------------------------------
// Upload metadata form
// ---------------------------------------------------------------------------

data class V2UploadForm(
    val title: String = "",
    val kind: V2LibraryKind = V2LibraryKind.PLUGIN,
    val version: String = "1.0.0",
    val description: String = "",
    val tagsText: String = "",
    val bannerPreset: V2BannerPreset = V2BannerPreset.GRAPHITE_LIME,
    val publicListing: Boolean = false,
    val packageLabel: String = "",
) {
    val tags: List<String>
        get() = tagsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** Human-readable validation problems; empty means ready to submit. */
    fun problems(): List<String> = buildList {
        if (title.trim().length < 3) add("Judul minimal 3 karakter.")
        if (!Regex("""^\d+\.\d+\.\d+$""").matches(version.trim()))
            add("Versi harus format semver, contoh 1.0.0.")
        if (description.trim().length < 20)
            add("Deskripsi minimal 20 karakter agar pengguna paham manfaatnya.")
        if (packageLabel.isBlank()) add("Pilih berkas paket terlebih dahulu.")
        if (tags.size > 8) add("Maksimal 8 tag.")
    }
}

@Composable
fun V2UploadMetadataForm(
    initial: V2UploadForm,
    onSubmit: (V2UploadForm) -> Unit,
    onPickPackage: () -> Unit,
    modifier: Modifier = Modifier,
    submitting: Boolean = false,
    backend: V2DevBackend = V2DevBackend.LOCAL,
    onCancel: (() -> Unit)? = null,
) {
    var form by remember(initial) { mutableStateOf(initial) }
    var attempted by remember { mutableStateOf(false) }
    val problems = form.problems()

    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        V2SectionHeader(
            "Unggah ke Library",
            eyebrow = backend.label,
            subtitle = when (backend) {
                V2DevBackend.LOCAL ->
                    "Disimpan sebagai draf lokal. Tidak terbit ke publik sampai Supabase terhubung."
                V2DevBackend.SUPABASE_READY ->
                    "Supabase belum terhubung; kiriman akan antre sebagai draf lokal."
                V2DevBackend.SUPABASE_CONNECTED ->
                    "Kiriman masuk antrean tinjauan sebelum tampil publik."
            },
        )
        V2BannerCard(
            title = form.title.ifBlank { "Judul karyamu" },
            subtitle = form.description.ifBlank { "Deskripsi singkat akan tampil di sini." },
            preset = form.bannerPreset,
            badge = form.kind.label,
            footerLabel = "v${form.version.ifBlank { "—" }}",
        )
        V2FilterChips(
            options = V2LibraryKind.entries.map { it.name to it.label },
            selectedId = form.kind.name,
            onSelect = { form = form.copy(kind = V2LibraryKind.valueOf(it)) },
        )
        OutlinedTextField(
            value = form.title,
            onValueChange = { form = form.copy(title = it.take(60)) },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Judul") }, shape = RoundedCornerShape(16.dp),
            isError = attempted && form.title.trim().length < 3,
        )
        OutlinedTextField(
            value = form.version,
            onValueChange = { form = form.copy(version = it.trim().take(16)) },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Versi (semver)") }, placeholder = { Text("1.0.0") },
            shape = RoundedCornerShape(16.dp),
        )
        OutlinedTextField(
            value = form.description,
            onValueChange = { form = form.copy(description = it.take(600)) },
            modifier = Modifier.fillMaxWidth(), minLines = 3,
            label = { Text("Deskripsi") },
            supportingText = { Text("${form.description.length}/600 karakter") },
            shape = RoundedCornerShape(16.dp),
        )
        OutlinedTextField(
            value = form.tagsText,
            onValueChange = { form = form.copy(tagsText = it.take(120)) },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Tag (pisahkan koma)") },
            placeholder = { Text("otomasi, baterai, gaming") },
            shape = RoundedCornerShape(16.dp),
        )
        V2SectionHeader("Banner", subtitle = "Preset gradien untuk kartu katalog.")
        V2BannerPreset.entries.chunked(3).forEach { rowPresets ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowPresets.forEach { preset ->
                    Box(
                        Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(16.dp))
                            .background(preset.brush())
                            .border(
                                if (preset == form.bannerPreset) 2.dp else 1.dp,
                                if (preset == form.bannerPreset)
                                    MaterialTheme.colorScheme.primary
                                else Color.White.copy(alpha = 0.25f),
                                RoundedCornerShape(16.dp),
                            )
                            .clickable { form = form.copy(bannerPreset = preset) }
                            .padding(10.dp),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        Text(preset.label, style = MaterialTheme.typography.labelMedium,
                            color = Color.White, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(3 - rowPresets.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        V2GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Berkas paket", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text(
                        form.packageLabel.ifBlank { "Belum dipilih" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = onPickPackage) { Text("Pilih berkas") }
            }
        }
        V2GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Tampilkan publik", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text(
                        if (backend == V2DevBackend.SUPABASE_CONNECTED)
                            "Setelah lolos tinjauan, item tampil di katalog semua pengguna."
                        else "Butuh Supabase terhubung; untuk sekarang tetap draf lokal.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = form.publicListing,
                    onCheckedChange = { form = form.copy(publicListing = it) },
                )
            }
        }
        if (attempted && problems.isNotEmpty()) {
            V2ErrorState(
                "Periksa lagi formulirnya",
                message = problems.joinToString("\n") { "• $it" },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onCancel != null) {
                TextButton(onClick = onCancel, modifier = Modifier.height(52.dp)) {
                    Text("Batal")
                }
            }
            Button(
                onClick = {
                    attempted = true
                    if (problems.isEmpty()) onSubmit(form)
                },
                enabled = !submitting,
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                if (submitting) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Mengirim…", fontWeight = FontWeight.Bold)
                } else {
                    Text(
                        if (backend == V2DevBackend.SUPABASE_CONNECTED && form.publicListing)
                            "Kirim untuk ditinjau" else "Simpan draf",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
