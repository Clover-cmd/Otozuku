package io.github.clovercmd.otozuku.ultimate

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.clovercmd.otozuku.BuildConfig
import io.github.clovercmd.otozuku.apps.AppEntry
import io.github.clovercmd.otozuku.apps.AppRepository
import io.github.clovercmd.otozuku.data.LogEntity
import io.github.clovercmd.otozuku.data.OtozukuDb
import io.github.clovercmd.otozuku.data.Risk
import io.github.clovercmd.otozuku.data.Validation
import io.github.clovercmd.otozuku.engine.AutomationEngine
import io.github.clovercmd.otozuku.shizuku.ShizukuManager
import io.github.clovercmd.otozuku.shizuku.ShizukuState
import io.github.clovercmd.otozuku.ui.Brand
import io.github.clovercmd.otozuku.ui.GlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return String.format(Locale.US, "%.1f %s", value, units[index])
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
private fun RiskText(risk: Risk) {
    Text(
        "Risiko: ${risk.label}",
        color = when (risk) {
            Risk.AMAN -> Brand.Lime
            Risk.HATI_HATI -> Brand.Amber
            Risk.AHLI -> Brand.Coral
        },
        style = MaterialTheme.typography.labelMedium,
    )
}

@Composable
fun UltimateDashboard(
    shizukuState: ShizukuState,
    logs: List<LogEntity>,
    onOpenLabs: () -> Unit,
    onOpenPlugins: () -> Unit,
    onOpenTools: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf(Diagnostics.snapshot(context)) }
    var shellIdentity by remember { mutableStateOf("Memeriksa identitas shell...") }
    var mode by remember { mutableStateOf(UltimatePrefs.mode(context)) }
    var updateText by remember { mutableStateOf<String?>(null) }
    var updateUrl by remember { mutableStateOf<String?>(null) }
    var pendingProfile by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(shizukuState) {
        snapshot = Diagnostics.snapshot(context)
        shellIdentity = Diagnostics.shellIdentity(context)
    }

    val ramUsed = if (snapshot.ramTotal > 0) {
        ((snapshot.ramTotal - snapshot.ramAvailable) * 100 / snapshot.ramTotal).toInt()
    } else null
    val storageUsed = if (snapshot.storageTotal > 0) {
        ((snapshot.storageTotal - snapshot.storageAvailable) * 100 /
            snapshot.storageTotal).toInt()
    } else null
    val health = HealthScore.calculate(
        snapshot.batteryPercent, ramUsed, storageUsed, snapshot.temperatureCelsius,
        shizukuState == ShizukuState.ACTIVE_ADB || shizukuState == ShizukuState.ACTIVE_ROOT,
    )

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        UltimatePrefs.bannerUri(context)?.let { uriText ->
            val bitmap = remember(uriText) {
                runCatching {
                    context.contentResolver.openInputStream(Uri.parse(uriText))?.use {
                        BitmapFactory.decodeStream(it)
                    }
                }.getOrNull()
            }
            bitmap?.let {
                Image(
                    it.asImageBitmap(), contentDescription = "Banner perangkat",
                    modifier = Modifier.fillMaxWidth().height(150.dp),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        GlassCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Otozuku Ultimate", style = MaterialTheme.typography.headlineSmall,
                            color = Brand.Lime, fontWeight = FontWeight.Bold)
                        Text("Pusat kendali Android non-root", color = Brand.Muted)
                    }
                    Text("${health.first}/100", style = MaterialTheme.typography.headlineMedium,
                        color = if (health.first >= 80) Brand.Lime else Brand.Amber)
                }
                health.second.forEach { Text("• $it", color = Brand.Muted) }
                Text("Mode pengguna", fontWeight = FontWeight.SemiBold)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    UserMode.entries.forEach { item ->
                        FilterChip(
                            selected = mode == item,
                            onClick = {
                                mode = item
                                UltimatePrefs.setMode(context, item)
                            },
                            label = { Text(item.label) },
                        )
                    }
                }
                Text(mode.description, color = Brand.Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpenLabs) { Text("Labs") }
                    OutlinedButton(onClick = onOpenPlugins) { Text("Plugin") }
                    OutlinedButton(onClick = onOpenTools) { Text("Alat") }
                }
            }
        }
        GlassCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                SectionTitle("Perangkat")
                Text(snapshot.model, fontWeight = FontWeight.SemiBold)
                Text(
                    "Android ${snapshot.android} · API ${snapshot.api} · ${snapshot.architecture}",
                    color = Brand.Muted,
                )
                Text("Kernel ${snapshot.kernel}", color = Brand.Muted)
                Text("SELinux ${snapshot.selinux} · UID aplikasi ${snapshot.uid}", color = Brand.Muted)
                Text("Shell: $shellIdentity", color = Brand.Cyan)
                Text(
                    "RAM ${formatBytes(snapshot.ramTotal - snapshot.ramAvailable)} / " +
                        "${formatBytes(snapshot.ramTotal)} · Storage bebas " +
                        formatBytes(snapshot.storageAvailable),
                    color = Brand.Muted,
                )
                Text(
                    "Baterai ${snapshot.batteryPercent ?: "?"}% · " +
                        "${snapshot.temperatureCelsius ?: "?"}°C · ${snapshot.network}",
                    color = Brand.Muted,
                )
                OutlinedButton(onClick = {
                    snapshot = Diagnostics.snapshot(context)
                    scope.launch { shellIdentity = Diagnostics.shellIdentity(context) }
                }) { Text("Perbarui diagnostik") }
            }
        }
        GlassCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Profil cepat Labs")
                Text(
                    "Preview perubahan ditampilkan sebelum diterapkan. Reset mengembalikan " +
                        "tweak profil ke nilai reset Otozuku.",
                    color = Brand.Muted,
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LabsCatalog.profiles.keys.forEach { profile ->
                        OutlinedButton(onClick = { pendingProfile = profile }) {
                            Text(profile)
                        }
                    }
                }
            }
        }
        GlassCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Pembaruan")
                Text("Versi terpasang ${BuildConfig.VERSION_NAME}", color = Brand.Muted)
                updateText?.let { Text(it, color = Brand.Cyan) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                runCatching { UpdateChecker.check() }
                                    .onSuccess {
                                        updateUrl = it.url
                                        updateText = if (it.updateAvailable) {
                                            "Versi baru tersedia: ${it.latestTag}"
                                        } else "Sudah versi terbaru: ${it.latestTag}"
                                    }
                                    .onFailure {
                                        updateText = "Gagal memeriksa: ${it.message}"
                                    }
                                busy = false
                            }
                        },
                    ) { Text("Periksa GitHub Releases") }
                    updateUrl?.let { url ->
                        OutlinedButton(onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }) { Text("Buka") }
                    }
                }
            }
        }
        if (logs.isNotEmpty()) {
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    SectionTitle("Audit terakhir")
                    logs.take(5).forEach { log ->
                        Text(
                            "${if (log.success) "OK" else "GAGAL"} · ${log.sourceName} · ${log.actionLabel}",
                            color = if (log.success) Brand.Lime else Brand.Coral,
                        )
                    }
                }
            }
        }
    }

    pendingProfile?.let { profile ->
        val commands = LabsCatalog.profileCommands(profile)
        AlertDialog(
            onDismissRequest = { pendingProfile = null },
            title = { Text("Terapkan profil $profile?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    commands.forEach { (tweak, option) ->
                        Text("• ${tweak.title}: ${option.label}")
                        RiskText(tweak.risk)
                    }
                    Text(
                        "Jika satu tweak gagal, tweak sebelumnya dalam profil ini di-rollback.",
                        color = Brand.Muted,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val applied = mutableListOf<TweakDefinition>()
                            var failure: String? = null
                            for ((tweak, option) in commands) {
                                val result = ShizukuManager.execute(context, option.command)
                                if (result.success) applied += tweak
                                else {
                                    failure = "${tweak.title}: ${result.output}"
                                    break
                                }
                            }
                            if (failure != null) {
                                LabsCatalog.rollbackCommands(applied).forEach {
                                    ShizukuManager.execute(context, it)
                                }
                            }
                            OtozukuDb.get(context).logs().insert(
                                LogEntity(
                                    sourceName = "Profil Labs $profile",
                                    triggerLabel = "Manual",
                                    actionLabel = "Terapkan profil",
                                    success = failure == null,
                                    message = failure ?: "${applied.size} tweak diterapkan.",
                                )
                            )
                            withContext(Dispatchers.Main) {
                                Toast.makeText(
                                    context,
                                    failure ?: "Profil $profile diterapkan.",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                            busy = false
                            pendingProfile = null
                        }
                    },
                ) { Text("Terapkan") }
            },
            dismissButton = {
                TextButton(onClick = { pendingProfile = null }) { Text("Batal") }
            },
        )
    }
}

@Composable
fun LabsTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Semua") }
    var currentValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var pending by remember { mutableStateOf<Pair<TweakDefinition, TweakOption?>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val categories = listOf("Semua") + LabsCatalog.tweaks.map { it.category }.distinct()
    val filtered = LabsCatalog.tweaks.filter {
        (category == "Semua" || it.category == category) &&
            (query.isBlank() || it.title.contains(query, true) ||
                it.description.contains(query, true) || it.category.contains(query, true))
    }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("Labs")
                Text(
                    "Tweak nyata melalui Shizuku. Nilai saat ini dibaca dari perangkat; " +
                        "OEM dapat menolak sebagian perintah dan error ditampilkan apa adanya.",
                    color = Brand.Muted,
                )
                OutlinedTextField(
                    query, { query = it }, label = { Text("Cari tweak") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    categories.forEach {
                        FilterChip(
                            selected = category == it,
                            onClick = { category = it },
                            label = { Text(it) },
                        )
                    }
                }
            }
        }
        items(filtered, key = { it.id }) { tweak ->
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tweak.title, fontWeight = FontWeight.SemiBold)
                            Text(tweak.category, color = Brand.Cyan,
                                style = MaterialTheme.typography.labelMedium)
                        }
                        RiskText(tweak.risk)
                    }
                    Text(tweak.description, color = Brand.Muted)
                    if (tweak.note.isNotBlank()) Text(tweak.note, color = Brand.Amber)
                    currentValues[tweak.id]?.let {
                        Text("Nilai saat ini: $it", color = Brand.Cyan)
                    }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        tweak.readCommand?.let { readCommand ->
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        val result = ShizukuManager.execute(context, readCommand)
                                        currentValues = currentValues + (
                                            tweak.id to result.output.ifBlank {
                                                "Tidak tersedia (exit ${result.exitCode})"
                                            }
                                        )
                                        busy = false
                                    }
                                },
                            ) { Text("Baca nilai") }
                        }
                        tweak.options.forEach { option ->
                            Button(
                                enabled = !busy,
                                onClick = { pending = tweak to option },
                            ) { Text(option.label) }
                        }
                        OutlinedButton(
                            enabled = !busy,
                            onClick = { pending = tweak to null },
                        ) { Text("Reset") }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    pending?.let { (tweak, option) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (option == null) "Reset ${tweak.title}?" else "Terapkan ${tweak.title}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tweak.description)
                    RiskText(tweak.risk)
                    Text(
                        "Perintah: ${option?.command ?: tweak.resetCommand}",
                        fontFamily = FontFamily.Monospace,
                        color = Brand.Muted,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val command = option?.command ?: tweak.resetCommand
                            val result = ShizukuManager.execute(context, command)
                            OtozukuDb.get(context).logs().insert(
                                LogEntity(
                                    sourceName = "Labs",
                                    triggerLabel = "Manual",
                                    actionLabel = "${tweak.title}: ${option?.label ?: "Reset"}",
                                    success = result.success,
                                    message = result.output.ifBlank {
                                        if (result.success) "Berhasil." else "Gagal exit ${result.exitCode}."
                                    },
                                )
                            )
                            withContext(Dispatchers.Main) {
                                toast(
                                    if (result.success) "${tweak.title} berhasil."
                                    else "${tweak.title} gagal: ${result.output}"
                                )
                            }
                            busy = false
                            pending = null
                        }
                    },
                ) { Text("Jalankan") }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text("Batal") }
            },
        )
    }
}

private class PluginWebBridge(
    private val context: android.content.Context,
    private val plugin: InstalledPlugin,
) {
    @JavascriptInterface
    fun notify(message: String) {
        if (plugin.enabled && PluginPermission.NOTIFICATIONS in plugin.granted) {
            AutomationEngine.notify(context, message.take(500))
        }
    }

    @JavascriptInterface
    fun pluginInfo(): String =
        "${plugin.manifest.id}|${plugin.manifest.name}|${plugin.manifest.version}"
}

@Composable
fun PluginTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var plugins by remember { mutableStateOf(PluginStore.list(context)) }
    var pendingPackage by remember { mutableStateOf<PluginPackage?>(null) }
    var pendingBytes by remember { mutableStateOf<ByteArray?>(null) }
    var installLog by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingAction by remember { mutableStateOf<Pair<InstalledPlugin, PluginAction>?>(null) }
    var webPlugin by remember { mutableStateOf<InstalledPlugin?>(null) }
    var repositoryUrl by remember { mutableStateOf("") }
    var repositories by remember { mutableStateOf(UltimatePrefs.repositories(context)) }
    var catalog by remember { mutableStateOf<List<RepositoryPlugin>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    fun refresh() { plugins = PluginStore.list(context) }

    val installLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                runCatching {
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.readBytes()
                            ?: error("File plugin kosong")
                    }
                    require(bytes.size <= PluginCodec.MAX_ZIP_BYTES) {
                        "Plugin melebihi batas 20 MB."
                    }
                    bytes to PluginCodec.inspectZip(bytes)
                }.onSuccess { (bytes, inspected) ->
                    pendingBytes = bytes
                    pendingPackage = inspected
                    installLog = listOf(
                        "ZIP dibaca: ${inspected.entries.size} file",
                        "Manifest valid: ${inspected.manifest.id} ${inspected.manifest.version}",
                        "SHA-256: ${inspected.sha256}",
                        "Menunggu konfirmasi pengguna.",
                    )
                }.onFailure {
                    installLog = listOf("Gagal memeriksa plugin: ${it.message}")
                    withContext(Dispatchers.Main) { toast("Plugin tidak valid: ${it.message}") }
                }
                busy = false
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("Plugin Manager")
                Text(
                    "Plugin ZIP original Otozuku dengan manifest, izin granular, hash, " +
                        "Action, dan Web UI terisolasi. Izin default ditolak.",
                    color = Brand.Muted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy,
                        onClick = {
                            installLauncher.launch(
                                arrayOf("application/zip", "application/octet-stream")
                            )
                        },
                    ) { Text("Pasang ZIP") }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            val bytes = PluginStore.samplePluginZip()
                            pendingBytes = bytes
                            pendingPackage = PluginCodec.inspectZip(bytes)
                            installLog = listOf("Plugin contoh siap dipasang.")
                        },
                    ) { Text("Plugin contoh") }
                }
                if (installLog.isNotEmpty()) {
                    GlassCard {
                        Column(Modifier.padding(14.dp)) {
                            Text("Log instalasi", fontWeight = FontWeight.SemiBold)
                            installLog.forEach {
                                Text(it, color = Brand.Muted, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
            }
        }
        if (plugins.isEmpty()) {
            item {
                Text(
                    "Belum ada plugin. Pasang ZIP atau coba plugin contoh.",
                    color = Brand.Muted,
                )
            }
        }
        items(plugins, key = { it.manifest.id }) { plugin ->
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(plugin.manifest.name, fontWeight = FontWeight.Bold)
                            Text(
                                "${plugin.manifest.id} · v${plugin.manifest.version} · " +
                                    plugin.manifest.author,
                                color = Brand.Muted,
                            )
                        }
                        Switch(
                            checked = plugin.enabled,
                            onCheckedChange = {
                                PluginStore.setEnabled(context, plugin.manifest.id, it)
                                refresh()
                            },
                        )
                    }
                    Text(plugin.manifest.description, color = Brand.Muted)
                    RiskText(plugin.manifest.risk)
                    if (plugin.sha256.isNotBlank()) {
                        Text("SHA-256 ${plugin.sha256.take(16)}...", color = Brand.Muted)
                    }
                    if (plugin.manifest.permissions.isNotEmpty()) {
                        Text("Izin plugin", fontWeight = FontWeight.SemiBold)
                        plugin.manifest.permissions.forEach { permission ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(permission.label)
                                    RiskText(permission.risk)
                                }
                                Switch(
                                    checked = permission in plugin.granted,
                                    onCheckedChange = {
                                        PluginStore.setGranted(
                                            context, plugin, permission, it
                                        )
                                        refresh()
                                    },
                                )
                            }
                        }
                    }
                    if (plugin.manifest.actions.isNotEmpty()) {
                        Text("Action", fontWeight = FontWeight.SemiBold)
                        plugin.manifest.actions.forEach { action ->
                            OutlinedButton(
                                enabled = !busy && plugin.enabled,
                                onClick = { pendingAction = plugin to action },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(action.title) }
                        }
                    }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (plugin.manifest.webUi != null) {
                            Button(onClick = { webPlugin = plugin }) { Text("Web UI") }
                        }
                        OutlinedButton(onClick = {
                            PluginStore.move(context, plugin.manifest.id, -1)
                            refresh()
                        }) { Text("Naik") }
                        OutlinedButton(onClick = {
                            PluginStore.move(context, plugin.manifest.id, 1)
                            refresh()
                        }) { Text("Turun") }
                        OutlinedButton(onClick = {
                            installLauncher.launch(
                                arrayOf("application/zip", "application/octet-stream")
                            )
                        }) { Text("Update ZIP") }
                        OutlinedButton(onClick = {
                            PluginStore.delete(context, plugin)
                            refresh()
                            toast("Plugin ${plugin.manifest.name} dihapus.")
                        }) { Text("Hapus") }
                    }
                }
            }
        }
        item {
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("Library repository")
                    Text(
                        "Tambahkan URL indeks JSON publik HTTPS. Plugin katalog hanya " +
                            "dipasang setelah hash SHA-256 cocok dan kamu mengonfirmasi preview. " +
                            "Akun developer/marketplace Supabase adalah fase berikutnya.",
                        color = Brand.Muted,
                    )
                    OutlinedTextField(
                        repositoryUrl, { repositoryUrl = it },
                        label = { Text("URL indeks repository") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                    Button(
                        enabled = !busy && repositoryUrl.startsWith("https://"),
                        onClick = {
                            UltimatePrefs.addRepository(context, repositoryUrl)
                            repositories = UltimatePrefs.repositories(context)
                            repositoryUrl = ""
                        },
                    ) { Text("Tambah repository") }
                    repositories.forEach { repo ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(repo, Modifier.weight(1f), color = Brand.Cyan)
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        runCatching {
                                            RepositoryCodec.parse(UpdateChecker.fetchText(repo))
                                        }.onSuccess {
                                            catalog = it.plugins
                                            withContext(Dispatchers.Main) {
                                                toast("Repository ${it.name}: ${it.plugins.size} plugin.")
                                            }
                                        }.onFailure {
                                            withContext(Dispatchers.Main) {
                                                toast("Repository gagal: ${it.message}")
                                            }
                                        }
                                        busy = false
                                    }
                                },
                            ) { Text("Muat") }
                            TextButton(onClick = {
                                UltimatePrefs.removeRepository(context, repo)
                                repositories = UltimatePrefs.repositories(context)
                            }) { Text("Hapus") }
                        }
                    }
                    catalog.forEach { item ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${item.name} v${item.version}", fontWeight = FontWeight.SemiBold)
                            Text("${item.author} · ${item.description}", color = Brand.Muted)
                            Text(
                                "Izin: " + item.permissions.joinToString { it.label }
                                    .ifBlank { "tidak ada" },
                                color = Brand.Amber,
                            )
                            Button(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        runCatching {
                                            val bytes = UpdateChecker.fetchBytes(item.downloadUrl)
                                            require(PluginCodec.sha256(bytes) == item.sha256) {
                                                "SHA-256 plugin katalog tidak cocok."
                                            }
                                            bytes to PluginCodec.inspectZip(bytes)
                                        }.onSuccess { (bytes, inspected) ->
                                            pendingBytes = bytes
                                            pendingPackage = inspected
                                            installLog = listOf(
                                                "Plugin katalog diunduh.",
                                                "SHA-256 cocok.",
                                                "Menunggu konfirmasi instalasi.",
                                            )
                                        }.onFailure {
                                            withContext(Dispatchers.Main) {
                                                toast("Unduh plugin gagal: ${it.message}")
                                            }
                                        }
                                        busy = false
                                    }
                                },
                            ) { Text("Preview & pasang") }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    pendingPackage?.let { inspected ->
        AlertDialog(
            onDismissRequest = {
                pendingPackage = null
                pendingBytes = null
            },
            title = { Text("Pasang ${inspected.manifest.name}?") },
            text = {
                Column(
                    Modifier.heightIn(max = 520.dp)
                        .verticalScrollCompat(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("${inspected.manifest.id} · v${inspected.manifest.version}")
                    Text("Penulis: ${inspected.manifest.author}")
                    Text(inspected.manifest.description, color = Brand.Muted)
                    RiskText(inspected.manifest.risk)
                    Text("SHA-256: ${inspected.sha256}", fontFamily = FontFamily.Monospace)
                    Text("Izin yang diminta", fontWeight = FontWeight.SemiBold)
                    if (inspected.manifest.permissions.isEmpty()) Text("Tidak ada")
                    inspected.manifest.permissions.forEach {
                        Text("• ${it.label} (${it.risk.label})")
                    }
                    Text("Action", fontWeight = FontWeight.SemiBold)
                    inspected.manifest.actions.forEach {
                        Text("• ${it.title}: ${it.value}", fontFamily = FontFamily.Monospace)
                    }
                    Text(
                        "Izin tidak otomatis diberikan. Aktifkan satu per satu setelah instalasi.",
                        color = Brand.Amber,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        val bytes = pendingBytes ?: return@Button
                        busy = true
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) { PluginStore.install(context, bytes) }
                            }.onSuccess {
                                installLog = installLog + "Plugin berhasil dipasang."
                                refresh()
                                withContext(Dispatchers.Main) {
                                    toast("Plugin ${it.manifest.name} terpasang.")
                                }
                            }.onFailure {
                                installLog = installLog + "Instalasi gagal: ${it.message}"
                                withContext(Dispatchers.Main) {
                                    toast("Instalasi gagal: ${it.message}")
                                }
                            }
                            busy = false
                            pendingPackage = null
                            pendingBytes = null
                        }
                    },
                ) { Text("Pasang") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingPackage = null
                    pendingBytes = null
                }) { Text("Batal") }
            },
        )
    }

    pendingAction?.let { (plugin, action) ->
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text(action.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(action.description.ifBlank { "Aksi plugin ${plugin.manifest.name}." })
                    Text("Tipe: ${action.type.name}")
                    Text(action.value, fontFamily = FontFamily.Monospace, color = Brand.Muted)
                    Text(
                        "Izin: " + action.permissions.joinToString { it.label }
                            .ifBlank { "tidak ada" },
                        color = Brand.Amber,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val result = PluginStore.runAction(context, plugin, action)
                            withContext(Dispatchers.Main) { toast(result.second) }
                            busy = false
                            pendingAction = null
                        }
                    },
                ) { Text("Jalankan") }
            },
            dismissButton = {
                TextButton(onClick = { pendingAction = null }) { Text("Batal") }
            },
        )
    }

    webPlugin?.let { plugin ->
        val webUi = plugin.manifest.webUi
        AlertDialog(
            onDismissRequest = { webPlugin = null },
            title = { Text(plugin.manifest.name) },
            text = {
                if (webUi == null) {
                    Text("Plugin tidak memiliki Web UI.")
                } else {
                    val html = remember(plugin.manifest.id, plugin.sha256) {
                        runCatching { File(plugin.directory, webUi).readText() }
                            .getOrDefault("<p>Web UI tidak dapat dibaca.</p>")
                    }
                    AndroidView(
                        modifier = Modifier.fillMaxWidth().height(480.dp),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.domStorageEnabled = false
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean = true
                                }
                                addJavascriptInterface(
                                    PluginWebBridge(context, plugin), "Otozuku"
                                )
                                loadDataWithBaseURL(
                                    "https://plugin.otozuku.local/",
                                    html, "text/html", "UTF-8", null,
                                )
                            }
                        },
                    )
                }
            },
            confirmButton = {
                Button(onClick = { webPlugin = null }) { Text("Tutup") }
            },
        )
    }
}

@Composable
private fun Modifier.verticalScrollCompat(): Modifier =
    this.verticalScroll(rememberScrollState())

@Composable
fun ToolsTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var section by remember { mutableStateOf("Diagnostik") }
    var output by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var command by remember { mutableStateOf("") }
    var terminalHistory by remember { mutableStateOf<List<String>>(emptyList()) }
    var scriptName by remember { mutableStateOf("") }
    var scripts by remember { mutableStateOf(UltimatePrefs.scripts(context)) }
    var logQuery by remember { mutableStateOf("") }
    var appQuery by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var selectedApp by remember { mutableStateOf<AppEntry?>(null) }
    var pendingShell by remember { mutableStateOf<Pair<String, String>?>(null) }
    var fileRoot by remember { mutableStateOf(context.filesDir) }
    var currentDir by remember { mutableStateOf(context.filesDir) }
    var editingFile by remember { mutableStateOf<File?>(null) }
    var editingText by remember { mutableStateOf("") }
    var pendingExtract by remember { mutableStateOf<AppEntry?>(null) }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    fun runShell(label: String, shellCommand: String, confirm: Boolean = true) {
        TerminalSafety.blockedReason(shellCommand)?.let {
            output = it
            toast(it)
            return
        }
        if (confirm && TerminalSafety.classify(shellCommand) != Risk.AMAN) {
            pendingShell = label to shellCommand
            return
        }
        busy = true
        scope.launch {
            val result = ShizukuManager.execute(context, shellCommand)
            output = "$ $shellCommand\nexit ${result.exitCode}\n${result.output}"
            terminalHistory = (listOf(shellCommand) + terminalHistory).distinct().take(30)
            OtozukuDb.get(context).logs().insert(
                LogEntity(
                    sourceName = label,
                    triggerLabel = "Alat",
                    actionLabel = shellCommand.take(200),
                    success = result.success,
                    message = result.output.take(2_000),
                )
            )
            busy = false
        }
    }

    val extractLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val app = pendingExtract
        if (uri != null && app != null) {
            busy = true
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val info = context.packageManager.getApplicationInfo(app.packageName, 0)
                        val paths = listOfNotNull(info.sourceDir) +
                            (info.splitSourceDirs?.toList().orEmpty())
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            ZipOutputStream(out).use { zip ->
                                paths.forEach { path ->
                                    val file = File(path)
                                    zip.putNextEntry(ZipEntry(file.name))
                                    file.inputStream().use { it.copyTo(zip) }
                                    zip.closeEntry()
                                }
                            }
                        } ?: error("Tidak bisa membuka file tujuan")
                    }
                }.onSuccess {
                    withContext(Dispatchers.Main) { toast("APK ${app.label} diekstrak.") }
                }.onFailure {
                    withContext(Dispatchers.Main) { toast("Ekstrak gagal: ${it.message}") }
                }
                busy = false
                pendingExtract = null
            }
        }
    }

    LaunchedEffect(section) {
        if (section == "Keamanan Aplikasi" && apps.isEmpty()) {
            busy = true
            apps = withContext(Dispatchers.IO) {
                runCatching { AppRepository.loadApps(context) }.getOrDefault(emptyList())
            }
            busy = false
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("Alat Ultimate")
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "Diagnostik", "Terminal", "Script", "Logcat",
                        "Keamanan Aplikasi", "File", "Benchmark",
                    ).forEach {
                        FilterChip(
                            selected = section == it,
                            onClick = { section = it },
                            label = { Text(it) },
                        )
                    }
                }
            }
        }

        when (section) {
            "Diagnostik" -> item {
                val snapshot = Diagnostics.snapshot(context)
                GlassCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle("Diagnostik perangkat")
                        Text("${snapshot.model} · Android ${snapshot.android} · API ${snapshot.api}")
                        Text(
                            "RAM bebas ${formatBytes(snapshot.ramAvailable)} / " +
                                formatBytes(snapshot.ramTotal),
                            color = Brand.Muted,
                        )
                        Text(
                            "Storage bebas ${formatBytes(snapshot.storageAvailable)} / " +
                                formatBytes(snapshot.storageTotal),
                            color = Brand.Muted,
                        )
                        Text(
                            "Baterai ${snapshot.batteryPercent ?: "?"}% · " +
                                "${snapshot.temperatureCelsius ?: "?"}°C · ${snapshot.network}",
                            color = Brand.Muted,
                        )
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(enabled = !busy, onClick = {
                                runShell("Diagnostik", "dumpsys battery; dumpsys cpuinfo | head -50; cat /proc/meminfo | head -12", false)
                            }) { Text("CPU/RAM/Baterai") }
                            OutlinedButton(enabled = !busy, onClick = {
                                runShell("Diagnostik", "cmd thermalservice get-status; dumpsys thermalservice | head -80", false)
                            }) { Text("Thermal") }
                            OutlinedButton(enabled = !busy, onClick = {
                                runShell("Diagnostik", "ip addr; ip route; dumpsys connectivity | head -80", false)
                            }) { Text("Jaringan") }
                            OutlinedButton(enabled = !busy, onClick = {
                                runShell("Diagnostik", "top -n 1 -b | head -40", false)
                            }) { Text("Proses") }
                            OutlinedButton(enabled = !busy, onClick = {
                                runShell(
                                    "Screenshot",
                                    "mkdir -p /sdcard/Pictures/Otozuku && " +
                                        "screencap -p /sdcard/Pictures/Otozuku/otozuku-\$(date +%s).png && " +
                                        "echo Screenshot tersimpan di Pictures/Otozuku"
                                )
                            }) { Text("Screenshot") }
                            OutlinedButton(enabled = !busy, onClick = {
                                runShell(
                                    "Screen record",
                                    "mkdir -p /sdcard/Movies/Otozuku && " +
                                        "nohup screenrecord --time-limit 15 " +
                                        "/sdcard/Movies/Otozuku/otozuku-\$(date +%s).mp4 >/dev/null 2>&1 & " +
                                        "echo Rekaman 15 detik dimulai"
                                )
                            }) { Text("Rekam 15 detik") }
                        }
                        if (UltimatePrefs.mode(context) == UserMode.DEVELOPER) {
                            Text("Input Developer", fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(enabled = !busy, onClick = {
                                    runShell("Input", "input tap 500 1000")
                                }) { Text("Tap tengah") }
                                OutlinedButton(enabled = !busy, onClick = {
                                    runShell("Input", "input swipe 500 1400 500 500 300")
                                }) { Text("Swipe atas") }
                                OutlinedButton(enabled = !busy, onClick = {
                                    runShell("Input", "input keyevent 4")
                                }) { Text("Back") }
                            }
                        }
                    }
                }
            }
            "Terminal" -> item {
                GlassCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Terminal Shizuku")
                        Text(
                            "Perintah berjalan sebagai shell/root Shizuku. Perintah berbahaya " +
                                "meminta konfirmasi; perintah destruktif tertentu diblokir.",
                            color = Brand.Muted,
                        )
                        OutlinedTextField(
                            command, { command = it },
                            label = { Text("Perintah shell") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        RiskText(TerminalSafety.classify(command))
                        Button(
                            enabled = !busy && command.isNotBlank(),
                            onClick = { runShell("Terminal", command) },
                        ) { Text("Jalankan") }
                        Text("Command palette", fontWeight = FontWeight.SemiBold)
                        TerminalSafety.palette.forEach { (label, paletteCommand) ->
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    command = paletteCommand
                                    runShell("Terminal", paletteCommand, false)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(label) }
                        }
                        if (terminalHistory.isNotEmpty()) {
                            Text("Riwayat sesi", fontWeight = FontWeight.SemiBold)
                            terminalHistory.forEach { history ->
                                Text(
                                    history,
                                    Modifier.clickable { command = history }.padding(vertical = 4.dp),
                                    color = Brand.Cyan,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        }
                    }
                }
            }
            "Script" -> item {
                GlassCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Script manager")
                        Text(
                            "Variabel tersedia: {battery}, {charging}, {wifi}, {time}. " +
                                "Script dapat dijalankan dari otomasi dengan aksi RUN_SCRIPT.",
                            color = Brand.Muted,
                        )
                        OutlinedTextField(
                            scriptName, { scriptName = it },
                            label = { Text("Nama script") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        OutlinedTextField(
                            command, { command = it },
                            label = { Text("Isi script shell") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            enabled = scriptName.isNotBlank() && command.isNotBlank(),
                            onClick = {
                                UltimatePrefs.saveScript(context, scriptName, command)
                                scripts = UltimatePrefs.scripts(context)
                                toast("Script $scriptName disimpan.")
                            },
                        ) { Text("Simpan script") }
                        scripts.forEach { (name, scriptCommand) ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(name, fontWeight = FontWeight.SemiBold)
                                Text(scriptCommand, color = Brand.Muted,
                                    fontFamily = FontFamily.Monospace)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(enabled = !busy, onClick = {
                                        val expanded = AutomationVariables.expand(
                                            scriptCommand,
                                            mapOf(
                                                "battery" to
                                                    (Diagnostics.snapshot(context).batteryPercent
                                                        ?.toString() ?: ""),
                                                "time" to System.currentTimeMillis().toString(),
                                            ),
                                        )
                                        runShell("Script $name", expanded)
                                    }) { Text("Jalankan") }
                                    TextButton(onClick = {
                                        UltimatePrefs.deleteScript(context, name)
                                        scripts = UltimatePrefs.scripts(context)
                                    }) { Text("Hapus") }
                                }
                            }
                        }
                    }
                }
            }
            "Logcat" -> item {
                GlassCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Logcat")
                        OutlinedTextField(
                            logQuery, { logQuery = it },
                            label = { Text("Filter teks/tag") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy, onClick = {
                                val filter = logQuery.trim()
                                val shellCommand = if (filter.isEmpty()) {
                                    "logcat -d -t 300"
                                } else {
                                    "logcat -d -t 1000 | grep -i -- " +
                                        "'${filter.replace("'", "")}' | tail -300"
                                }
                                runShell("Logcat", shellCommand, false)
                            }) { Text("Baca log") }
                            OutlinedButton(enabled = !busy, onClick = {
                                runShell("Logcat", "logcat -d -t 300 *:E", false)
                            }) { Text("Error saja") }
                            OutlinedButton(enabled = !busy, onClick = {
                                runShell("Logcat", "logcat -c && echo Logcat dibersihkan")
                            }) { Text("Bersihkan") }
                        }
                    }
                }
            }
            "Keamanan Aplikasi" -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Permission, AppOps, dan analisis")
                        Text(
                            "Pilih aplikasi untuk mengatur izin runtime, AppOps, baterai/latar, " +
                                "notifikasi, dan ekstrak APK/split APK.",
                            color = Brand.Muted,
                        )
                        OutlinedTextField(
                            appQuery, { appQuery = it },
                            label = { Text("Cari aplikasi/package") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        if (busy) Text("Memuat aplikasi...", color = Brand.Muted)
                        val largest = apps.sortedByDescending { it.totalSize }.take(5)
                        val cacheHeavy = apps.sortedByDescending { it.cacheSize ?: 0 }.take(5)
                        if (apps.isNotEmpty()) {
                            GlassCard {
                                Column(Modifier.padding(14.dp)) {
                                    Text("Analisis cepat", fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "Terbesar: " + largest.joinToString {
                                            "${it.label} ${formatBytes(it.totalSize)}"
                                        },
                                        color = Brand.Muted,
                                    )
                                    Text(
                                        "Cache terbesar: " + cacheHeavy.joinToString {
                                            "${it.label} ${formatBytes(it.cacheSize ?: 0)}"
                                        },
                                        color = Brand.Muted,
                                    )
                                    Text(
                                        "Rekomendasi hanya analisis; tidak ada penghapusan otomatis.",
                                        color = Brand.Amber,
                                    )
                                }
                            }
                        }
                    }
                }
                val filteredApps = apps.filter {
                    appQuery.isBlank() || it.label.contains(appQuery, true) ||
                        it.packageName.contains(appQuery, true)
                }.take(80)
                items(filteredApps, key = { it.packageName }) { app ->
                    GlassCard(
                        modifier = Modifier.clickable { selectedApp = app }
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(app.label, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${app.packageName} · ${formatBytes(app.totalSize)} · ${app.status.label}",
                                color = Brand.Muted,
                            )
                            val dangerous = AppOpsCatalog.dangerousPermissions(app.permissions)
                            if (dangerous.isNotEmpty()) {
                                Text(
                                    "Izin sensitif: ${dangerous.size}",
                                    color = Brand.Amber,
                                )
                            }
                        }
                    }
                }
            }
            "File" -> item {
                val roots = listOf(
                    "Data Otozuku" to context.filesDir,
                    "Download" to File(
                        android.os.Environment.getExternalStoragePublicDirectory(
                            android.os.Environment.DIRECTORY_DOWNLOADS
                        ).path
                    ),
                    "Documents" to File(
                        android.os.Environment.getExternalStoragePublicDirectory(
                            android.os.Environment.DIRECTORY_DOCUMENTS
                        ).path
                    ),
                )
                GlassCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("File browser")
                        Text(
                            "Hanya folder yang dapat diakses aplikasi. Folder publik dapat " +
                                "membutuhkan izin penyimpanan dari Android.",
                            color = Brand.Muted,
                        )
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            roots.forEach { (label, root) ->
                                FilterChip(
                                    selected = fileRoot == root,
                                    onClick = {
                                        fileRoot = root
                                        currentDir = root
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }
                        Text(currentDir.absolutePath, color = Brand.Cyan)
                        if (currentDir != fileRoot) {
                            OutlinedButton(onClick = {
                                currentDir = currentDir.parentFile ?: fileRoot
                            }) { Text("Naik satu folder") }
                        }
                        val children = remember(currentDir) {
                            currentDir.listFiles()?.sortedWith(
                                compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }
                            ).orEmpty()
                        }
                        if (children.isEmpty()) {
                            Text("Folder kosong atau tidak dapat dibaca.", color = Brand.Muted)
                        }
                        children.take(200).forEach { file ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (file.isDirectory) currentDir = file
                                    else if (file.length() <= 512 * 1024) {
                                        editingFile = file
                                        editingText = runCatching { file.readText() }
                                            .getOrDefault("")
                                    } else {
                                        toast("File terlalu besar untuk editor teks.")
                                    }
                                }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (file.isDirectory) "Folder" else "File",
                                    color = Brand.Cyan,
                                    modifier = Modifier.padding(end = 10.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(file.name)
                                    if (!file.isDirectory) {
                                        Text(formatBytes(file.length()), color = Brand.Muted)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            "Benchmark" -> item {
                GlassCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Benchmark jujur")
                        Text(
                            "Mengukur storage lokal dan heap aplikasi. Ini bukan benchmark GPU/FPS; " +
                                "FPS overlay dan kontrol thermal OEM tidak dijanjikan.",
                            color = Brand.Muted,
                        )
                        Button(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                output = withContext(Dispatchers.IO) {
                                    Diagnostics.benchmark(context)
                                }
                                busy = false
                            }
                        }) { Text("Jalankan benchmark") }
                        OutlinedButton(enabled = !busy, onClick = {
                            runShell(
                                "Benchmark jaringan",
                                "ping -c 4 1.1.1.1; ip route",
                                false,
                            )
                        }) { Text("Ping jaringan") }
                    }
                }
            }
        }

        if (output.isNotBlank()) {
            item {
                GlassCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Output", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(output))
                                toast("Output disalin.")
                            }) { Text("Salin") }
                            TextButton(onClick = { output = "" }) { Text("Bersihkan") }
                        }
                        Text(
                            output,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    selectedApp?.let { app ->
        AlertDialog(
            onDismissRequest = { selectedApp = null },
            title = { Text(app.label) },
            text = {
                Column(
                    Modifier.heightIn(max = 560.dp).verticalScrollCompat(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(app.packageName, color = Brand.Cyan)
                    Text(
                        "Versi ${app.versionName} (${app.versionCode}) · target SDK ${app.targetSdk} · " +
                            "min SDK ${app.minSdk}",
                        color = Brand.Muted,
                    )
                    Text(
                        "APK ${formatBytes(app.apkSize ?: 0)} · data ${formatBytes(app.dataSize ?: 0)} · " +
                            "cache ${formatBytes(app.cacheSize ?: 0)}",
                        color = Brand.Muted,
                    )
                    Text("Installer: ${app.installer ?: "tidak diketahui"}", color = Brand.Muted)
                    Text("Risiko debloat: ${app.risk.label}. ${app.riskReason}", color = Brand.Amber)
                    val dangerous = AppOpsCatalog.dangerousPermissions(app.permissions)
                    Text("Izin sensitif (${dangerous.size})", fontWeight = FontWeight.SemiBold)
                    dangerous.forEach { permission ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(permission, Modifier.weight(1f), color = Brand.Muted)
                            TextButton(enabled = !busy, onClick = {
                                runShell(
                                    "Permission ${app.label}",
                                    AppOpsCatalog.permissionCommand(app.packageName, permission, true),
                                )
                            }) { Text("Grant") }
                            TextButton(enabled = !busy, onClick = {
                                runShell(
                                    "Permission ${app.label}",
                                    AppOpsCatalog.permissionCommand(app.packageName, permission, false),
                                )
                            }) { Text("Revoke") }
                        }
                    }
                    Text("AppOps", fontWeight = FontWeight.SemiBold)
                    AppOpsCatalog.operations.forEach { (operation, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, Modifier.weight(1f))
                            listOf("allow", "ignore", "deny", "default").forEach { mode ->
                                TextButton(enabled = !busy, onClick = {
                                    runShell(
                                        "AppOps ${app.label}",
                                        AppOpsCatalog.command(app.packageName, operation, mode),
                                    )
                                }) { Text(mode) }
                            }
                        }
                    }
                    Text("Baterai dan latar", fontWeight = FontWeight.SemiBold)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(enabled = !busy, onClick = {
                            runShell(
                                "Baterai ${app.label}",
                                "cmd appops set --uid ${app.packageName} RUN_ANY_IN_BACKGROUND ignore; " +
                                    "am set-standby-bucket ${app.packageName} restricted",
                            )
                        }) { Text("Batasi latar") }
                        OutlinedButton(enabled = !busy, onClick = {
                            runShell(
                                "Baterai ${app.label}",
                                "cmd appops set --uid ${app.packageName} RUN_ANY_IN_BACKGROUND allow; " +
                                    "am set-standby-bucket ${app.packageName} active",
                            )
                        }) { Text("Izinkan latar") }
                        OutlinedButton(enabled = !busy, onClick = {
                            runShell(
                                "Notifikasi ${app.label}",
                                "cmd appops set --uid ${app.packageName} POST_NOTIFICATION ignore",
                            )
                        }) { Text("Matikan notifikasi") }
                        OutlinedButton(enabled = !busy, onClick = {
                            runShell(
                                "Notifikasi ${app.label}",
                                "cmd appops set --uid ${app.packageName} POST_NOTIFICATION allow",
                            )
                        }) { Text("Nyalakan notifikasi") }
                    }
                    Button(
                        enabled = !busy,
                        onClick = {
                            pendingExtract = app
                            extractLauncher.launch("${app.packageName}-apk.zip")
                        },
                    ) { Text("Ekstrak APK + split") }
                }
            },
            confirmButton = {
                Button(onClick = { selectedApp = null }) { Text("Tutup") }
            },
        )
    }

    editingFile?.let { file ->
        AlertDialog(
            onDismissRequest = { editingFile = null },
            title = { Text(file.name) },
            text = {
                OutlinedTextField(
                    editingText, { editingText = it },
                    modifier = Modifier.fillMaxWidth().height(420.dp),
                    label = { Text("Isi file teks") },
                )
            },
            confirmButton = {
                Button(onClick = {
                    runCatching { file.writeText(editingText) }
                        .onSuccess { toast("File disimpan.") }
                        .onFailure { toast("Simpan gagal: ${it.message}") }
                    editingFile = null
                }) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { editingFile = null }) { Text("Batal") }
            },
        )
    }

    pendingShell?.let { (label, shellCommand) ->
        AlertDialog(
            onDismissRequest = { pendingShell = null },
            title = { Text("Jalankan perintah berisiko?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(label, fontWeight = FontWeight.SemiBold)
                    RiskText(TerminalSafety.classify(shellCommand))
                    Text(shellCommand, fontFamily = FontFamily.Monospace, color = Brand.Muted)
                }
            },
            confirmButton = {
                Button(onClick = {
                    pendingShell = null
                    runShell(label, shellCommand, confirm = false)
                }) { Text("Jalankan") }
            },
            dismissButton = {
                TextButton(onClick = { pendingShell = null }) { Text("Batal") }
            },
        )
    }
}

@Composable
fun UltimateSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(UltimatePrefs.mode(context)) }
    var accent by remember { mutableStateOf(UltimatePrefs.accent(context)) }
    var sideNavigation by remember { mutableStateOf(UltimatePrefs.sideNavigation(context)) }
    var compact by remember { mutableStateOf(UltimatePrefs.compact(context)) }
    var language by remember { mutableStateOf(UltimatePrefs.language(context)) }
    var bannerUri by remember { mutableStateOf(UltimatePrefs.bannerUri(context)) }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    val bannerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            bannerUri = uri.toString()
            UltimatePrefs.setBannerUri(context, uri.toString())
            toast("Banner perangkat diperbarui.")
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(UltimatePrefs.export(context).toByteArray())
                    } ?: error("Tidak bisa membuka file tujuan")
                }.onSuccess {
                    withContext(Dispatchers.Main) { toast("Backup Ultimate diekspor.") }
                }.onFailure {
                    withContext(Dispatchers.Main) { toast("Ekspor gagal: ${it.message}") }
                }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.readText() ?: error("File kosong")
                    UltimatePrefs.import(context, text)
                }.onSuccess {
                    mode = UltimatePrefs.mode(context)
                    accent = UltimatePrefs.accent(context)
                    sideNavigation = UltimatePrefs.sideNavigation(context)
                    compact = UltimatePrefs.compact(context)
                    language = UltimatePrefs.language(context)
                    withContext(Dispatchers.Main) { toast("Backup Ultimate diimpor.") }
                }.onFailure {
                    withContext(Dispatchers.Main) { toast("Impor gagal: ${it.message}") }
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GlassCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("Personalisasi Ultimate")
                Text("Mode pengguna", fontWeight = FontWeight.SemiBold)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    UserMode.entries.forEach { item ->
                        FilterChip(
                            selected = mode == item,
                            onClick = {
                                mode = item
                                UltimatePrefs.setMode(context, item)
                            },
                            label = { Text(item.label) },
                        )
                    }
                }
                Text("Aksen Liquid Glass", fontWeight = FontWeight.SemiBold)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("Lime", "Cyan", "Violet", "Amber", "Coral").forEach { item ->
                        FilterChip(
                            selected = accent == item,
                            onClick = {
                                accent = item
                                UltimatePrefs.setAccent(context, item)
                            },
                            label = { Text(item) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Navigasi samping", fontWeight = FontWeight.SemiBold)
                        Text("Menggunakan rail samping pada layar lebar.", color = Brand.Muted)
                    }
                    Switch(sideNavigation, {
                        sideNavigation = it
                        UltimatePrefs.setSideNavigation(context, it)
                    })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Kepadatan ringkas", fontWeight = FontWeight.SemiBold)
                        Text("Preferensi kepadatan untuk dashboard dan daftar.", color = Brand.Muted)
                    }
                    Switch(compact, {
                        compact = it
                        UltimatePrefs.setCompact(context, it)
                    })
                }
                Text("Bahasa antarmuka utama", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = language == "id",
                        onClick = {
                            language = "id"
                            UltimatePrefs.setLanguage(context, "id")
                        },
                        label = { Text("Indonesia") },
                    )
                    FilterChip(
                        selected = language == "en",
                        onClick = {
                            language = "en"
                            UltimatePrefs.setLanguage(context, "en")
                        },
                        label = { Text("English") },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        bannerLauncher.launch(arrayOf("image/*"))
                    }) { Text("Pilih banner") }
                    if (bannerUri != null) {
                        TextButton(onClick = {
                            bannerUri = null
                            UltimatePrefs.setBannerUri(context, null)
                        }) { Text("Hapus banner") }
                    }
                }
                Text(
                    "Quick Settings tile Otozuku tersedia dari panel edit QS Android " +
                        "untuk membuka aplikasi dan profil cepat.",
                    color = Brand.Muted,
                )
            }
        }
        GlassCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Backup Ultimate")
                Text(
                    "Mencakup mode, aksen, navigasi, bahasa, repository plugin, dan script. " +
                        "Plugin terpasang tetap berada di folder data aplikasi.",
                    color = Brand.Muted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { exportLauncher.launch("otozuku-ultimate-backup.json") }) {
                        Text("Ekspor")
                    }
                    OutlinedButton(onClick = {
                        importLauncher.launch(arrayOf("application/json", "text/plain"))
                    }) { Text("Impor") }
                }
            }
        }
        GlassCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionTitle("Batas yang jujur")
                Text(
                    "Otozuku tidak menjanjikan root, firewall penuh, kontrol GPU/thermal OEM, " +
                        "FPS overlay, atau tweak yang tidak tersedia melalui Shizuku/shell. " +
                        "Library akun developer dan marketplace Supabase adalah fase berikutnya; " +
                        "repository JSON publik sudah dapat dipakai sekarang.",
                    color = Brand.Muted,
                )
            }
        }
    }
}
