package io.github.clovercmd.otozuku.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.clovercmd.otozuku.apps.AppActions
import io.github.clovercmd.otozuku.apps.AppEntry
import io.github.clovercmd.otozuku.apps.AppFilter
import io.github.clovercmd.otozuku.apps.AppQuery
import io.github.clovercmd.otozuku.apps.AppRepository
import io.github.clovercmd.otozuku.apps.AppSort
import io.github.clovercmd.otozuku.apps.AppStatus
import io.github.clovercmd.otozuku.apps.DebloatPreset
import io.github.clovercmd.otozuku.apps.DebloatRisk
import io.github.clovercmd.otozuku.apps.PresetCodec
import io.github.clovercmd.otozuku.apps.PresetItem
import io.github.clovercmd.otozuku.apps.RestoreCodec
import io.github.clovercmd.otozuku.data.ActionType
import io.github.clovercmd.otozuku.data.OtozukuDb
import io.github.clovercmd.otozuku.data.RestorePointEntity
import io.github.clovercmd.otozuku.shizuku.ShizukuState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PendingBatch(
    val targets: List<AppEntry>,
    val actionType: ActionType,
    val sourceLabel: String,
    val createRestorePoint: Boolean,
)

private fun riskColor(risk: DebloatRisk): Color = when (risk) {
    DebloatRisk.AMAN -> Brand.Lime
    DebloatRisk.HATI_HATI -> Brand.Amber
    DebloatRisk.DILINDUNGI -> Brand.Coral
    DebloatRisk.TIDAK_DIKENAL -> Brand.Muted
}

private fun formatSize(bytes: Long?): String {
    if (bytes == null) return "ukuran tidak tersedia"
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB")
    var value = bytes.toDouble() / 1024
    var unit = units[0]
    for (next in units.drop(1)) {
        if (value < 1024) break
        value /= 1024
        unit = next
    }
    return String.format(Locale.US, "%.1f %s", value, unit)
}

private fun impactText(actionType: ActionType, count: Int): String = when (actionType) {
    ActionType.FREEZE_APP ->
        "Membekukan $count aplikasi: aplikasi tidak bisa dibuka dan tidak berjalan " +
            "di latar. Bisa dibatalkan kapan saja dengan Aktifkan, dan restore point " +
            "dibuat otomatis untuk batch debloat."
    ActionType.UNFREEZE_APP -> "Mengaktifkan kembali $count aplikasi."
    ActionType.FORCE_STOP ->
        "Memaksa $count aplikasi berhenti sekarang. Aplikasi bisa dibuka lagi seperti biasa."
    ActionType.CLEAR_CACHE ->
        "Menghapus cache $count aplikasi. Data dan akun tidak hilang, tetapi aplikasi " +
            "mungkin memuat ulang sebagian konten. Di Android lama aksi ini bisa gagal " +
            "dan kegagalannya dicatat apa adanya."
    ActionType.CLEAR_DATA ->
        "Menghapus SEMUA data $count aplikasi, termasuk akun dan pengaturan di dalamnya. " +
            "Ini TIDAK bisa dibatalkan."
    ActionType.UNINSTALL_USER ->
        "Meng-uninstall $count aplikasi untuk user ini saja. Untuk aplikasi sistem, " +
            "file APK tetap ada di partisi sistem sehingga bisa dipulihkan dengan " +
            "install-existing; data aplikasi hilang. Restore point dibuat otomatis."
    ActionType.RESTORE_APP ->
        "Memulihkan $count aplikasi yang ter-uninstall untuk user ini (install-existing)."
    else -> "Menjalankan ${actionType.label} pada $count aplikasi."
}

@Composable
fun AppsTab(shizukuState: ShizukuState) {
    val context = LocalContext.current
    val db = remember { OtozukuDb.get(context) }
    val scope = rememberCoroutineScope()
    val restorePoints by db.restorePoints().observeAll()
        .collectAsState(initial = emptyList())

    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(AppFilter.SEMUA) }
    var sort by remember { mutableStateOf(AppSort.NAMA) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var detail by remember { mutableStateOf<AppEntry?>(null) }
    var pending by remember { mutableStateOf<PendingBatch?>(null) }
    var debloatPreview by remember { mutableStateOf(false) }
    var debloatAction by remember { mutableStateOf(ActionType.FREEZE_APP) }
    var importedPreset by remember { mutableStateOf<DebloatPreset?>(null) }
    var importAction by remember { mutableStateOf(ActionType.FREEZE_APP) }
    var pendingRestore by remember { mutableStateOf<RestorePointEntity?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    val iconCache = remember { mutableStateMapOf<String, ImageBitmap?>() }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    fun load() {
        loading = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { AppRepository.loadApps(context) } }
                .onSuccess { loaded ->
                    apps = loaded
                    loadError = null
                    selected = selected.intersect(loaded.map { it.packageName }.toSet())
                }
                .onFailure { loadError = it.message ?: "Gagal memuat daftar aplikasi." }
            loading = false
        }
    }

    fun execute(batch: PendingBatch) {
        busy = true
        scope.launch {
            val result = runCatching {
                AppActions.executeBatch(
                    context, batch.targets, batch.actionType,
                    batch.sourceLabel, batch.createRestorePoint,
                )
            }
            busy = false
            result.onSuccess { batchResult ->
                val ok = batchResult.outcomes.count { it.success }
                val skippedNote = if (batchResult.skippedProtected.isNotEmpty()) {
                    " ${batchResult.skippedProtected.size} aplikasi dilindungi dilewati."
                } else ""
                toast(
                    "${batch.actionType.label}: $ok/${batchResult.outcomes.size} berhasil." +
                        skippedNote + " Detail di Jejak."
                )
                selected = emptySet()
                load()
            }.onFailure { toast("Aksi gagal: ${it.message}") }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val content = pendingExport
        if (uri != null && content != null) {
            scope.launch {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray())
                    } ?: error("Tidak bisa membuka file tujuan")
                }.onSuccess { withContext(Dispatchers.Main) { toast("Preset debloat diekspor.") } }
                    .onFailure {
                        withContext(Dispatchers.Main) { toast("Ekspor gagal: ${it.message}") }
                    }
            }
        }
        pendingExport = null
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.readText() ?: error("File kosong")
                    PresetCodec.decode(text)
                }.onSuccess { preset ->
                    withContext(Dispatchers.Main) {
                        importAction = preset.action
                        importedPreset = preset
                    }
                }.onFailure {
                    withContext(Dispatchers.Main) { toast("Impor preset gagal: ${it.message}") }
                }
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    val visible = remember(apps, query, filter, sort) {
        AppQuery.apply(apps, query, filter, sort)
    }
    val selectedApps = remember(apps, selected) {
        apps.filter { it.packageName in selected }
    }
    val shizukuActive = shizukuState == ShizukuState.ACTIVE_ADB ||
        shizukuState == ShizukuState.ACTIVE_ROOT

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Aplikasi", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "App Manager dan Debloat Aman. Aplikasi dilindungi tidak bisa " +
                            "masuk batch debloat.",
                        color = Brand.Muted
                    )
                }
                IconButton(onClick = { load() }, enabled = !loading && !busy) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Muat ulang")
                }
            }
        }
        if (!shizukuActive) {
            item {
                GlassCard {
                    Row(
                        Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = Brand.Amber)
                        Text(
                            "  Shizuku belum aktif (${shizukuState.label}). Daftar tetap " +
                                "bisa dilihat; aksi bekukan/uninstall butuh Shizuku berjalan.",
                            color = Brand.Muted
                        )
                    }
                }
            }
        }
        item {
            GlassCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Debloat Aman", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Preset konservatif hanya memilih aplikasi sistem berlabel Aman. " +
                            "Pratinjau selalu ditampilkan dan restore point dibuat otomatis " +
                            "sebelum eksekusi.",
                        color = Brand.Muted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                selected = apps.filter {
                                    it.system && it.risk == DebloatRisk.AMAN &&
                                        it.status == AppStatus.ENABLED
                                }.map { it.packageName }.toSet()
                                toast("${selected.size} aplikasi Aman dipilih.")
                            },
                            enabled = !loading && !busy,
                        ) { Text("Preset konservatif") }
                        Button(
                            onClick = { debloatPreview = true },
                            enabled = selectedApps.isNotEmpty() && !busy,
                        ) { Text("Pratinjau debloat") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val source = selectedApps.ifEmpty {
                                    apps.filter { it.system && it.risk == DebloatRisk.AMAN }
                                }
                                if (source.isEmpty()) {
                                    toast("Tidak ada aplikasi untuk diekspor.")
                                } else {
                                    pendingExport = PresetCodec.encode(
                                        DebloatPreset(
                                            name = "Preset debloat Otozuku",
                                            action = ActionType.FREEZE_APP,
                                            items = source
                                                .filter { !it.protected }
                                                .map {
                                                    PresetItem(
                                                        it.packageName, it.risk, it.label
                                                    )
                                                },
                                        )
                                    )
                                    exportLauncher.launch("otozuku-debloat-preset.json")
                                }
                            },
                            enabled = !loading && !busy,
                        ) { Text("Ekspor preset") }
                        OutlinedButton(
                            onClick = {
                                importLauncher.launch(
                                    arrayOf("application/json", "text/plain")
                                )
                            },
                            enabled = !busy,
                        ) { Text("Impor preset") }
                    }
                }
            }
        }
        if (restorePoints.isNotEmpty()) {
            item {
                Text("Restore point", style = MaterialTheme.typography.titleMedium)
            }
            items(restorePoints, key = { "rp-${it.id}" }) { point ->
                val pointItems = remember(point.itemsEncoded) {
                    RestoreCodec.decode(point.itemsEncoded)
                }
                val time = remember(point.createdAt) {
                    SimpleDateFormat("dd MMM yyyy HH:mm", Locale("id", "ID"))
                        .format(Date(point.createdAt))
                }
                GlassCard {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(point.label, fontWeight = FontWeight.SemiBold)
                        Text(
                            "$time · ${pointItems.count { it.success }}/${pointItems.size} " +
                                "berhasil diubah" +
                                if (point.restored) " · sudah dipulihkan" else "",
                            color = Brand.Muted,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            pointItems.take(6).joinToString(", ") { it.label } +
                                if (pointItems.size > 6) ", dan ${pointItems.size - 6} lainnya" else "",
                            color = Brand.Muted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { pendingRestore = point },
                                enabled = !busy && !point.restored &&
                                    RestoreCodec.restoreActions(pointItems).isNotEmpty(),
                            ) { Text("Pulihkan") }
                            TextButton(
                                onClick = { scope.launch { db.restorePoints().delete(point.id) } },
                                enabled = !busy,
                            ) { Text("Hapus", color = Brand.Coral) }
                        }
                    }
                }
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Cari nama atau package") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppFilter.entries.forEach { option ->
                    FilterChip(
                        selected = filter == option,
                        onClick = { filter = option },
                        label = { Text(option.label) },
                        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                            containerColor = Brand.Surface,
                            labelColor = Brand.Muted,
                            selectedContainerColor = Brand.Lime.copy(alpha = 0.28f),
                            selectedLabelColor = Brand.OnDark,
                        ),
                        border = androidx.compose.material3.FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = filter == option,
                            borderColor = Brand.GlassBorder,
                            selectedBorderColor = Brand.Lime.copy(alpha = 0.65f),
                        ),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${visible.size} aplikasi · ${selected.size} dipilih",
                    color = Brand.Muted,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    TextButton(onClick = { sortMenuOpen = true }) {
                        Text("Urut: ${sort.label}")
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false }
                    ) {
                        AppSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                onClick = {
                                    sort = option
                                    sortMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }
        }
        if (selectedApps.isNotEmpty()) {
            item {
                GlassCard(strong = true) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "${selectedApps.size} aplikasi dipilih",
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    pending = PendingBatch(
                                        selectedApps, ActionType.FREEZE_APP,
                                        "Bekukan batch", createRestorePoint = true,
                                    )
                                },
                                enabled = !busy,
                            ) { Text("Bekukan") }
                            OutlinedButton(
                                onClick = {
                                    pending = PendingBatch(
                                        selectedApps, ActionType.UNFREEZE_APP,
                                        "Aktifkan batch", createRestorePoint = false,
                                    )
                                },
                                enabled = !busy,
                            ) { Text("Aktifkan") }
                            OutlinedButton(
                                onClick = {
                                    pending = PendingBatch(
                                        selectedApps, ActionType.FORCE_STOP,
                                        "Paksa berhenti batch", createRestorePoint = false,
                                    )
                                },
                                enabled = !busy,
                            ) { Text("Paksa berhenti") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    pending = PendingBatch(
                                        selectedApps, ActionType.CLEAR_CACHE,
                                        "Hapus cache batch", createRestorePoint = false,
                                    )
                                },
                                enabled = !busy,
                            ) { Text("Hapus cache") }
                            OutlinedButton(
                                onClick = {
                                    pending = PendingBatch(
                                        selectedApps, ActionType.UNINSTALL_USER,
                                        "Uninstall batch", createRestorePoint = true,
                                    )
                                },
                                enabled = !busy,
                            ) { Text("Uninstall") }
                            TextButton(
                                onClick = { selected = emptySet() },
                                enabled = !busy,
                            ) { Text("Bersihkan pilihan") }
                        }
                    }
                }
            }
        }
        when {
            loading -> item {
                Row(
                    Modifier.fillMaxWidth().padding(24.dp),
                    horizontalArrangement = Arrangement.Center
                ) { CircularProgressIndicator(color = Brand.Lime) }
            }
            loadError != null -> item {
                Text("Gagal memuat: $loadError", color = Brand.Coral)
            }
            visible.isEmpty() -> item {
                Text("Tidak ada aplikasi yang cocok dengan pencarian/filter.", color = Brand.Muted)
            }
            else -> items(visible, key = { it.packageName }) { app ->
                AppRow(
                    app = app,
                    checked = app.packageName in selected,
                    iconCache = iconCache,
                    onCheckedChange = { checked ->
                        selected = if (checked) {
                            selected + app.packageName
                        } else {
                            selected - app.packageName
                        }
                    },
                    onClick = { detail = app },
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    detail?.let { app ->
        AppDetailDialog(
            app = app,
            busy = busy,
            onDismiss = { detail = null },
            onAction = { actionType ->
                detail = null
                pending = PendingBatch(
                    targets = listOf(app),
                    actionType = actionType,
                    sourceLabel = "${actionType.label}: ${app.label}",
                    createRestorePoint = actionType == ActionType.FREEZE_APP ||
                        actionType == ActionType.UNINSTALL_USER,
                )
            },
        )
    }

    pending?.let { batch ->
        val protectedCount = batch.targets.count { it.protected }
        AlertDialog(
            onDismissRequest = { if (!busy) pending = null },
            title = { Text(batch.actionType.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(impactText(batch.actionType, batch.targets.size))
                    if (protectedCount > 0) {
                        Text(
                            "$protectedCount aplikasi dilindungi akan dilewati.",
                            color = Brand.Coral
                        )
                    }
                    Text(
                        batch.targets.take(8).joinToString("\n") {
                            "• ${it.label} (${it.risk.label})"
                        } + if (batch.targets.size > 8) {
                            "\n• dan ${batch.targets.size - 8} lainnya"
                        } else "",
                        color = Brand.Muted,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toRun = batch
                        pending = null
                        execute(toRun)
                    },
                    enabled = !busy,
                ) { Text("Jalankan") }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }, enabled = !busy) { Text("Batal") }
            }
        )
    }

    if (debloatPreview) {
        val targets = selectedApps.filter { !it.protected }
        val skipped = selectedApps.filter { it.protected }
        AlertDialog(
            onDismissRequest = { if (!busy) debloatPreview = false },
            title = { Text("Pratinjau debloat") },
            text = {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "Restore point dibuat otomatis sebelum eksekusi. " +
                            "Label risiko adalah panduan konservatif, bukan jaminan."
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = debloatAction == ActionType.FREEZE_APP,
                            onClick = { debloatAction = ActionType.FREEZE_APP }
                        )
                        Text("Bekukan (paling aman, mudah dibatalkan)")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = debloatAction == ActionType.UNINSTALL_USER,
                            onClick = { debloatAction = ActionType.UNINSTALL_USER }
                        )
                        Text("Uninstall untuk user ini")
                    }
                    Text(impactText(debloatAction, targets.size), color = Brand.Muted)
                    targets.forEach { app ->
                        Text(
                            "• ${app.label} — ${app.risk.label}",
                            color = riskColor(app.risk)
                        )
                    }
                    if (skipped.isNotEmpty()) {
                        Text(
                            "Dilewati karena dilindungi: " +
                                skipped.joinToString(", ") { it.label },
                            color = Brand.Coral
                        )
                    }
                    if (targets.isEmpty()) {
                        Text("Tidak ada aplikasi yang bisa di-debloat dari pilihan ini.", color = Brand.Coral)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        debloatPreview = false
                        execute(
                            PendingBatch(
                                targets, debloatAction, "Debloat Aman",
                                createRestorePoint = true,
                            )
                        )
                    },
                    enabled = !busy && targets.isNotEmpty(),
                ) { Text("Eksekusi debloat") }
            },
            dismissButton = {
                TextButton(onClick = { debloatPreview = false }, enabled = !busy) {
                    Text("Batal")
                }
            }
        )
    }

    importedPreset?.let { preset ->
        val byPackage = apps.associateBy { it.packageName }
        val matched = preset.items.mapNotNull { byPackage[it.packageName] }
        val missing = preset.items.filter { it.packageName !in byPackage }
        val targets = matched.filter { !it.protected }
        val skipped = matched.filter { it.protected }
        AlertDialog(
            onDismissRequest = { if (!busy) importedPreset = null },
            title = { Text("Impor preset: ${preset.name}") },
            text = {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "Impor tidak langsung mengeksekusi apa pun. Periksa daftar ini; " +
                            "label risiko di file tidak dipercaya begitu saja dan dihitung " +
                            "ulang dari kondisi perangkat."
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = importAction == ActionType.FREEZE_APP,
                            onClick = { importAction = ActionType.FREEZE_APP }
                        )
                        Text("Bekukan")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = importAction == ActionType.UNINSTALL_USER,
                            onClick = { importAction = ActionType.UNINSTALL_USER }
                        )
                        Text("Uninstall untuk user ini")
                    }
                    targets.forEach { app ->
                        Text("• ${app.label} — ${app.risk.label}", color = riskColor(app.risk))
                    }
                    if (skipped.isNotEmpty()) {
                        Text(
                            "Dilewati karena dilindungi: " +
                                skipped.joinToString(", ") { it.label },
                            color = Brand.Coral
                        )
                    }
                    if (missing.isNotEmpty()) {
                        Text(
                            "Tidak ditemukan di perangkat: " +
                                missing.joinToString(", ") { it.packageName },
                            color = Brand.Muted
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        importedPreset = null
                        execute(
                            PendingBatch(
                                targets, importAction,
                                "Debloat preset: ${preset.name}",
                                createRestorePoint = true,
                            )
                        )
                    },
                    enabled = !busy && targets.isNotEmpty(),
                ) { Text("Eksekusi preset") }
            },
            dismissButton = {
                TextButton(onClick = { importedPreset = null }, enabled = !busy) {
                    Text("Batal")
                }
            }
        )
    }

    pendingRestore?.let { point ->
        AlertDialog(
            onDismissRequest = { if (!busy) pendingRestore = null },
            title = { Text("Pulihkan restore point?") },
            text = {
                Text(
                    "Aplikasi yang dibekukan akan diaktifkan kembali dan yang " +
                        "ter-uninstall untuk user ini akan dipulihkan (install-existing). " +
                        "Data yang sudah terhapus tidak kembali."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRestore = null
                        busy = true
                        scope.launch {
                            val outcomes = runCatching {
                                AppActions.restorePoint(context, point)
                            }.getOrDefault(emptyList())
                            busy = false
                            toast(
                                "Pemulihan: ${outcomes.count { it.success }}/" +
                                    "${outcomes.size} berhasil. Detail di Jejak."
                            )
                            load()
                        }
                    },
                    enabled = !busy,
                ) { Text("Pulihkan") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }, enabled = !busy) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun AppRow(
    app: AppEntry,
    checked: Boolean,
    iconCache: MutableMap<String, ImageBitmap?>,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(
        initialValue = iconCache[app.packageName],
        key1 = app.packageName,
    ) {
        if (app.packageName !in iconCache) {
            val loaded = withContext(Dispatchers.IO) {
                AppRepository.loadIcon(context, app.packageName)
            }
            iconCache[app.packageName] = loaded
            value = loaded
        }
    }
    GlassCard(elevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().clickable { onClick() }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = checked, onCheckedChange = onCheckedChange)
            if (icon != null) {
                Image(
                    bitmap = icon!!,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp)
                )
            } else {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = Brand.Muted
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(app.label, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    app.packageName,
                    color = Brand.Muted,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
                Text(
                    "${if (app.system) "Sistem" else "Pengguna"} · ${app.status.label} · " +
                        formatSize(app.totalSize.takeIf { it > 0 }),
                    color = Brand.Muted,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Text(
                app.risk.label,
                color = riskColor(app.risk),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun AppDetailDialog(
    app: AppEntry,
    busy: Boolean,
    onDismiss: () -> Unit,
    onAction: (ActionType) -> Unit,
) {
    val context = LocalContext.current
    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(app.label) },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(app.packageName, color = Brand.Cyan)
                Text("Versi ${app.versionName} (${app.versionCode})")
                Text(
                    "${if (app.system) "Aplikasi sistem" else "Aplikasi pengguna"} · " +
                        app.status.label
                )
                Text(
                    "APK ${formatSize(app.apkSize)} · Data ${formatSize(app.dataSize)} · " +
                        "Cache ${formatSize(app.cacheSize)}",
                    color = Brand.Muted,
                )
                if (app.dataSize == null) {
                    Text(
                        "Ukuran data/cache butuh izin Akses Penggunaan; tanpa itu " +
                            "Android tidak membagikannya ke Otozuku.",
                        color = Brand.Muted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Text(
                    "Target SDK ${app.targetSdk} · Min SDK ${app.minSdk}" +
                        (app.installer?.let { " · Pemasang: $it" } ?: ""),
                    color = Brand.Muted,
                )
                Text(
                    "Risiko debloat: ${app.risk.label}",
                    color = riskColor(app.risk),
                    fontWeight = FontWeight.Bold,
                )
                Text(app.riskReason, color = Brand.Muted)
                if (app.permissions.isNotEmpty()) {
                    Text(
                        "Izin (${app.permissions.size}): " +
                            app.permissions.take(12).joinToString(", ") {
                                it.substringAfterLast('.')
                            } + if (app.permissions.size > 12) {
                            ", dan ${app.permissions.size - 12} lainnya"
                        } else "",
                        color = Brand.Muted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val intent = context.packageManager
                                .getLaunchIntentForPackage(app.packageName)
                            if (intent != null) context.startActivity(intent)
                            else toast("Aplikasi tidak bisa dibuka (mungkin nonaktif).")
                        },
                        enabled = !busy,
                    ) { Text("Buka") }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:${app.packageName}")
                                    )
                                )
                            }.onFailure { toast("Info aplikasi tidak tersedia.") }
                        },
                        enabled = !busy,
                    ) { Text("Info aplikasi") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (app.status == AppStatus.UNINSTALLED_USER) {
                        Button(
                            onClick = { onAction(ActionType.RESTORE_APP) },
                            enabled = !busy,
                        ) { Text("Pulihkan") }
                    } else if (app.status == AppStatus.DISABLED ||
                        app.status == AppStatus.SUSPENDED
                    ) {
                        Button(
                            onClick = { onAction(ActionType.UNFREEZE_APP) },
                            enabled = !busy,
                        ) { Text("Aktifkan") }
                    } else {
                        OutlinedButton(
                            onClick = { onAction(ActionType.FREEZE_APP) },
                            enabled = !busy && !app.protected,
                        ) { Text("Bekukan") }
                    }
                    OutlinedButton(
                        onClick = { onAction(ActionType.FORCE_STOP) },
                        enabled = !busy,
                    ) { Text("Paksa berhenti") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onAction(ActionType.CLEAR_CACHE) },
                        enabled = !busy,
                    ) { Text("Hapus cache") }
                    OutlinedButton(
                        onClick = { onAction(ActionType.CLEAR_DATA) },
                        enabled = !busy && !app.protected,
                    ) { Text("Hapus data") }
                }
                if (app.status != AppStatus.UNINSTALLED_USER) {
                    OutlinedButton(
                        onClick = { onAction(ActionType.UNINSTALL_USER) },
                        enabled = !busy && !app.protected,
                    ) { Text("Uninstall untuk user ini", color = Brand.Coral) }
                }
                if (app.protected) {
                    Text(
                        "Aplikasi ini dilindungi: bekukan, hapus data, dan uninstall " +
                            "diblokir Otozuku.",
                        color = Brand.Coral,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup") }
        }
    )
}
