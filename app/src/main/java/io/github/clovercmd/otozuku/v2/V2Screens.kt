package io.github.clovercmd.otozuku.v2

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.clovercmd.otozuku.data.LogEntity
import io.github.clovercmd.otozuku.shizuku.ShizukuManager
import io.github.clovercmd.otozuku.shizuku.ShizukuState
import io.github.clovercmd.otozuku.ui.Brand
import io.github.clovercmd.otozuku.ui.GlassCard
import io.github.clovercmd.otozuku.ultimate.PluginCodec
import io.github.clovercmd.otozuku.ultimate.PluginStore
import io.github.clovercmd.otozuku.ultimate.RepositoryCodec
import io.github.clovercmd.otozuku.ultimate.RepositoryPlugin
import io.github.clovercmd.otozuku.ultimate.UltimatePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private fun openShizuku(context: android.content.Context) {
    val intent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
    if (intent != null) context.startActivity(intent)
    else Toast.makeText(context, "Shizuku belum terpasang", Toast.LENGTH_LONG).show()
}

private fun openDeveloperOptions(context: android.content.Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
fun V2OnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shizuku by ShizukuManager.state.collectAsState()
    val adb by AdbWirelessManager.state.collectAsState()
    var pairingStatus by remember { mutableStateOf<V2PairingStatus>(V2PairingStatus.Idle) }
    LaunchedEffect(shizuku, adb.connected) {
        if (shizuku == ShizukuState.ACTIVE_ADB || shizuku == ShizukuState.ACTIVE_ROOT || adb.connected) {
            pairingStatus = V2PairingStatus.Verified
        }
    }
    DisposableEffect(Unit) {
        AdbWirelessManager.startDiscovery(context)
        onDispose { AdbWirelessManager.stopDiscovery(context) }
    }
    val notificationGranted = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    V2OnboardingWizard(
        deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}",
        androidLabel = "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}",
        compatChecks = listOf(
            V2CompatCheck("android", "Android 11+", "API ${Build.VERSION.SDK_INT}",
                if (Build.VERSION.SDK_INT >= 30) V2CheckStatus.OK else V2CheckStatus.BLOCKED),
            V2CompatCheck("shizuku", "Shizuku", shizuku.label,
                if (ShizukuManager.isActive()) V2CheckStatus.OK else V2CheckStatus.WARNING),
            V2CompatCheck("wireless", "Wireless Debugging",
                if (adb.wirelessDebuggingEnabled) "Aktif" else "Belum aktif",
                if (adb.wirelessDebuggingEnabled) V2CheckStatus.OK else V2CheckStatus.WARNING),
            V2CompatCheck("mdns", "Endpoint mDNS",
                listOfNotNull(adb.pairingEndpoint, adb.connectEndpoint)
                    .joinToString { "${it.kind} ${it.host}:${it.port}" }
                    .ifBlank { "Belum ditemukan; IP/port manual tetap bisa dipakai" },
                if (adb.pairingEndpoint != null || adb.connectEndpoint != null)
                    V2CheckStatus.OK else V2CheckStatus.UNKNOWN),
        ),
        permissions = listOf(
            V2PermissionItem("notifications", "Notifikasi",
                "Untuk kode pairing ADB dan hasil otomasi.", notificationGranted, required = false),
            V2PermissionItem("usage", "Akses penggunaan",
                "Opsional untuk trigger aplikasi dan statistik aplikasi.",
                runCatching {
                    val appOps = context.getSystemService(android.app.AppOpsManager::class.java)
                    appOps.checkOpNoThrow(
                        android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                        android.os.Process.myUid(), context.packageName,
                    ) == android.app.AppOpsManager.MODE_ALLOWED
                }.getOrDefault(false), required = false),
        ),
        pairingStatus = pairingStatus,
        onRequestPermission = { id ->
            when (id) {
                "notifications" -> Toast.makeText(context,
                    "Izinkan notifikasi dari dialog sistem atau Pengaturan aplikasi.",
                    Toast.LENGTH_LONG).show()
                "usage" -> runCatching {
                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
            }
        },
        onSubmitPairing = { method, code, host, port ->
            pairingStatus = V2PairingStatus.Checking
            scope.launch {
                when (method) {
                    V2AccessMethod.SHIZUKU -> {
                        ShizukuManager.refresh(context)
                        if (ShizukuManager.isActive()) pairingStatus = V2PairingStatus.Verified
                        else {
                            ShizukuManager.requestPermission()
                            pairingStatus = V2PairingStatus.Failed(
                                "Shizuku belum aktif. Buka Shizuku, mulai layanan, lalu beri izin.")
                        }
                    }
                    V2AccessMethod.ADB_WIRELESS -> {
                        val endpoint = adb.pairingEndpoint
                        val pairHost = host.ifBlank { endpoint?.host.orEmpty() }
                        val pairPort = port.toIntOrNull() ?: endpoint?.port ?: 0
                        if (pairHost.isBlank() || pairPort == 0) {
                            pairingStatus = V2PairingStatus.Failed(
                                "Endpoint pairing belum ditemukan. Isi IP dan port pairing.")
                        } else {
                            AdbWirelessManager.pair(context, pairHost, pairPort, code)
                                .onSuccess {
                                    val connect = AdbWirelessManager.state.value.connectEndpoint
                                    if (connect != null) {
                                        AdbWirelessManager.connect(context, connect.host, connect.port)
                                            .onSuccess { pairingStatus = V2PairingStatus.Verified }
                                            .onFailure {
                                                pairingStatus = V2PairingStatus.Failed(
                                                    "Pairing berhasil, koneksi gagal: ${it.message}")
                                            }
                                    } else {
                                        pairingStatus = V2PairingStatus.Failed(
                                            "Pairing berhasil. Masukkan port koneksi utama di Pusat Akses.")
                                    }
                                }
                                .onFailure {
                                    pairingStatus = V2PairingStatus.Failed(it.message ?: "Pairing gagal")
                                }
                        }
                    }
                    V2AccessMethod.EXPLORE_ONLY -> pairingStatus = V2PairingStatus.Verified
                }
            }
        },
        onOpenShizuku = { openShizuku(context) },
        onOpenDeveloperOptions = { openDeveloperOptions(context) },
        onFinish = { result ->
            UltimatePrefs.setAccessMethod(context, result.method.name)
            UltimatePrefs.setOnboardingDone(context, true)
            onDone()
        },
        onSkip = {
            UltimatePrefs.setOnboardingDone(context, true)
            onDone()
        },
    )
}

@Composable
fun AccessCenterTab(logs: List<LogEntity>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shizuku by ShizukuManager.state.collectAsState()
    val adb by AdbWirelessManager.state.collectAsState()
    var host by remember { mutableStateOf("") }
    var pairingPort by remember { mutableStateOf("") }
    var connectPort by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var logQuery by remember { mutableStateOf("") }
    val root = remember { RootPresenceDetector.detect() }

    DisposableEffect(Unit) {
        AdbWirelessManager.refresh(context)
        AdbWirelessManager.startDiscovery(context)
        onDispose { AdbWirelessManager.stopDiscovery(context) }
    }
    LaunchedEffect(adb.pairingEndpoint, adb.connectEndpoint) {
        adb.pairingEndpoint?.let {
            if (host.isBlank()) host = it.host
            if (pairingPort.isBlank()) pairingPort = it.port.toString()
        }
        adb.connectEndpoint?.let {
            if (host.isBlank()) host = it.host
            if (connectPort.isBlank()) connectPort = it.port.toString()
        }
    }
    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Pusat Akses", style = MaterialTheme.typography.titleLarge)
            Text("Shizuku, ADB nirkabel mandiri, diagnosis, dan audit log.",
                color = Brand.Muted)
        }
        item {
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Shizuku", style = MaterialTheme.typography.titleMedium)
                    Text(shizuku.label, color = if (ShizukuManager.isActive()) Brand.Lime else Brand.Amber,
                        fontWeight = FontWeight.Bold)
                    Text("UID shell biasanya 2000; mode root UID 0 bila Shizuku dijalankan sebagai root.",
                        color = Brand.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { openShizuku(context) }) { Text("Buka Shizuku") }
                        OutlinedButton(onClick = { ShizukuManager.requestPermission() }) {
                            Text("Minta izin")
                        }
                        TextButton(onClick = { ShizukuManager.refresh(context) }) { Text("Diagnosis") }
                    }
                }
            }
        }
        item {
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("ADB nirkabel mandiri", style = MaterialTheme.typography.titleMedium)
                    Text(adb.message, color = if (adb.connected) Brand.Lime else Brand.Muted)
                    Text(
                        "Wireless Debugging: ${if (adb.wirelessDebuggingEnabled) "aktif" else "belum aktif"} · " +
                            "Pairing tersimpan: ${if (adb.paired) "ya" else "belum"} · " +
                            "UID: ${adb.uid ?: "-"} · Uptime: ${adb.uptimeMs / 1000} detik",
                        color = Brand.Muted,
                    )
                    Text("IP lokal: ${AdbWirelessManager.localIpv4Addresses().joinToString().ifBlank { "-" }}",
                        color = Brand.Muted)
                    adb.pairingEndpoint?.let { Text("mDNS pairing ${it.host}:${it.port}", color = Brand.Cyan) }
                    adb.connectEndpoint?.let { Text("mDNS koneksi ${it.host}:${it.port}", color = Brand.Cyan) }
                    OutlinedTextField(host, { host = it }, label = { Text("IP perangkat") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(pairingPort, { pairingPort = it.filter(Char::isDigit) },
                            label = { Text("Port pairing") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(connectPort, { connectPort = it.filter(Char::isDigit) },
                            label = { Text("Port koneksi") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) },
                        label = { Text("Kode pairing 6 digit") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !adb.busy, onClick = {
                            scope.launch {
                                AdbWirelessManager.pair(context, host,
                                    pairingPort.toIntOrNull() ?: 0, code)
                                    .onSuccess { toast("Pairing berhasil") }
                                    .onFailure { toast(it.message ?: "Pairing gagal") }
                            }
                        }) { Text("Pasangkan") }
                        Button(enabled = !adb.busy, onClick = {
                            scope.launch {
                                AdbWirelessManager.connect(context, host,
                                    connectPort.toIntOrNull() ?: 0)
                                    .onSuccess { toast(it) }
                                    .onFailure { toast(it.message ?: "Koneksi gagal") }
                            }
                        }) { Text("Hubungkan") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { openDeveloperOptions(context) }) {
                            Text("Opsi Pengembang")
                        }
                        OutlinedButton(onClick = {
                            AdbWirelessManager.showPairingCodeNotification(context)
                            toast("Notifikasi kode pairing ditampilkan")
                        }) { Text("Kode via notifikasi") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { AdbWirelessManager.disconnect() }) { Text("Putuskan") }
                        TextButton(onClick = {
                            scope.launch {
                                AdbWirelessManager.connect(context, host,
                                    connectPort.toIntOrNull() ?: 0)
                            }
                        }) { Text("Mulai ulang koneksi") }
                        TextButton(onClick = { AdbWirelessManager.resetIdentity(context) }) {
                            Text("Hapus identitas", color = Brand.Coral)
                        }
                    }
                    Text("Pairing memakai Kadb (Apache-2.0), SPAKE2 dan TLS. Identitas host disimpan privat di aplikasi.",
                        color = Brand.Muted)
                }
            }
        }
        item {
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Root opsional", style = MaterialTheme.typography.titleMedium)
                    Text(root.note, color = Brand.Muted)
                    if (root.paths.isNotEmpty()) Text(root.paths.joinToString(), color = Brand.Amber)
                }
            }
        }
        item {
            OutlinedTextField(logQuery, { logQuery = it },
                label = { Text("Cari audit/activity log") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
        val visibleLogs = logs.filter {
            logQuery.isBlank() || it.sourceName.contains(logQuery, true) ||
                it.actionLabel.contains(logQuery, true) || it.message.contains(logQuery, true)
        }.take(60)
        items(visibleLogs, key = { it.id }) { log ->
            GlassCard {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("${log.sourceName} · ${log.actionLabel}", fontWeight = FontWeight.SemiBold)
                    Text(log.message, color = if (log.success) Brand.Muted else Brand.Coral)
                }
            }
        }
    }
}

private data class BundledLibraryEntry(
    val item: V2LibraryItem,
    val bundledId: String? = null,
    val repository: RepositoryPlugin? = null,
)

@Composable
fun LibraryTabV2() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf("Katalog") }
    var entries by remember { mutableStateOf<List<BundledLibraryEntry>>(emptyList()) }
    var loadState by remember { mutableStateOf(V2LoadState.LOADING) }
    var error by remember { mutableStateOf<String?>(null) }
    var favorites by remember {
        mutableStateOf(context.getSharedPreferences("otozuku_library", 0)
            .getStringSet("favorites", emptySet()).orEmpty())
    }
    var selected by remember { mutableStateOf<BundledLibraryEntry?>(null) }
    var installing by remember { mutableStateOf<String?>(null) }
    var supabaseUrl by remember {
        mutableStateOf(context.getSharedPreferences("otozuku_supabase", 0)
            .getString("url", "").orEmpty())
    }
    var supabaseAnon by remember {
        mutableStateOf(context.getSharedPreferences("otozuku_supabase", 0)
            .getString("anon", "").orEmpty())
    }
    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    fun load() {
        loadState = V2LoadState.LOADING
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val installed = PluginStore.list(context).map { it.manifest.id }.toSet()
                    val bundled = PluginStore.bundledPluginIds(context).mapNotNull { id ->
                        runCatching {
                            val manifest = PluginCodec.parseManifest(
                                context.assets.open("plugins/$id/manifest.json")
                                    .bufferedReader().readText())
                            BundledLibraryEntry(
                                V2LibraryItem(
                                    id = manifest.id, title = manifest.name,
                                    author = manifest.author, description = manifest.description,
                                    kind = V2LibraryKind.PLUGIN, version = manifest.version,
                                    installed = manifest.id in installed,
                                    favorite = manifest.id in favorites,
                                    tags = listOf(manifest.category) + manifest.features,
                                    verifiedAuthor = true,
                                ), bundledId = id)
                        }.getOrNull()
                    }
                    val themes = listOf("Graphite", "Mocha", "Sakura", "Lavender", "Zamrud",
                        "Ocean", "Sunset", "Mono", "Dynamic").map { name ->
                        BundledLibraryEntry(V2LibraryItem(
                            id = "theme-${name.lowercase()}", title = "Tema $name",
                            author = "Otozuku", description = "Tema Liquid Glass original $name.",
                            kind = V2LibraryKind.THEME, version = "2.0.0",
                            installed = UltimatePrefs.theme(context) == name,
                            favorite = "theme-${name.lowercase()}" in favorites,
                            tags = listOf("Liquid Glass", name), verifiedAuthor = true,
                        ))
                    }
                    val presets = listOf("Gaming", "Harian", "Hemat Daya", "Streaming",
                        "Kamera", "Belajar", "Tidur").map { name ->
                        BundledLibraryEntry(V2LibraryItem(
                            id = "preset-${name.lowercase().replace(' ', '-')}",
                            title = "Profil $name", author = "Otozuku",
                            description = "Preset Labs $name dengan preview dan rollback.",
                            kind = V2LibraryKind.PRESET, version = "2.0.0",
                            favorite = "preset-${name.lowercase().replace(' ', '-')}" in favorites,
                            tags = listOf("Labs", name), verifiedAuthor = true,
                        ))
                    }
                    bundled + themes + presets
                }
            }.onSuccess {
                entries = it; loadState = V2LoadState.CONTENT; error = null
            }.onFailure {
                loadState = V2LoadState.ERROR; error = it.message
            }
        }
    }
    LaunchedEffect(Unit) { load() }

    fun install(entry: BundledLibraryEntry) {
        installing = entry.item.id
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    when {
                        entry.bundledId != null -> PluginStore.installBundled(context, entry.bundledId)
                        entry.item.kind == V2LibraryKind.THEME ->
                            UltimatePrefs.setTheme(context, entry.item.title.removePrefix("Tema "))
                        entry.repository != null -> {
                            val bytes = downloadBytes(entry.repository.downloadUrl)
                            require(PluginCodec.sha256(bytes) == entry.repository.sha256) {
                                "SHA-256 plugin tidak cocok"
                            }
                            PluginStore.install(context, bytes)
                        }
                        else -> error("Preset diterapkan dari tab Labs agar preview diff terlihat.")
                    }
                }
            }.onSuccess {
                toast("${entry.item.title} siap dipakai")
                load()
            }.onFailure { toast(it.message ?: "Instalasi gagal") }
            installing = null
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Katalog", "Developer", "Supabase").forEach { name ->
                FilterChip(selected = section == name, onClick = { section = name },
                    label = { Text(name) })
            }
            TextButton(onClick = {
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val json = downloadBytes(
                                "https://raw.githubusercontent.com/Clover-cmd/Otozuku/main/library/index.json")
                                .decodeToString()
                            RepositoryCodec.parse(json)
                        }
                    }.onSuccess { index ->
                        val remote = index.plugins.map { plugin ->
                            BundledLibraryEntry(V2LibraryItem(
                                id = plugin.id, title = plugin.name, author = plugin.author,
                                description = plugin.description, kind = V2LibraryKind.PLUGIN,
                                version = plugin.version, favorite = plugin.id in favorites,
                                tags = listOf("Repository resmi"), verifiedAuthor = true,
                            ), repository = plugin)
                        }
                        entries = (entries.filter { it.repository == null } + remote)
                            .distinctBy { it.item.id }
                        toast("Library resmi dimuat: ${remote.size} plugin")
                    }.onFailure { toast("Library resmi belum tersedia: ${it.message}") }
                }
            }) { Text("Muat resmi") }
        }
        when (section) {
            "Katalog" -> {
                if (selected != null) {
                    val entry = selected!!
                    V2LibraryDetail(
                        item = entry.item,
                        permissionsSummary = entry.item.tags,
                        changelog = listOf(entry.item.version to "Rilis Otozuku v2"),
                        installBusy = installing == entry.item.id,
                        installConfirmed = entry.item.installed,
                        onBack = { selected = null },
                        onToggleFavorite = { favorite ->
                            favorites = if (favorite) favorites + entry.item.id else favorites - entry.item.id
                            context.getSharedPreferences("otozuku_library", 0).edit()
                                .putStringSet("favorites", favorites).apply()
                            load()
                        },
                        onInstall = { install(entry) },
                    )
                } else {
                    V2LibraryCatalog(
                        items = entries.map { it.item.copy(favorite = it.item.id in favorites) },
                        onOpenItem = { item -> selected = entries.firstOrNull { it.item.id == item.id } },
                        onToggleFavorite = { item, favorite ->
                            favorites = if (favorite) favorites + item.id else favorites - item.id
                            context.getSharedPreferences("otozuku_library", 0).edit()
                                .putStringSet("favorites", favorites).apply()
                        },
                        onInstall = { item ->
                            entries.firstOrNull { it.item.id == item.id }?.let(::install)
                        },
                        loadState = loadState,
                        errorMessage = error,
                        onRetry = { load() },
                    )
                }
            }
            "Developer" -> LazyColumn(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { item { V2DeveloperConsole(
                state = V2DevConsoleState(
                    backend = if (supabaseUrl.startsWith("https://") && supabaseAnon.isNotBlank())
                        V2DevBackend.SUPABASE_READY else V2DevBackend.LOCAL,
                    accountLabel = "Fikri · mode lokal",
                    publishedCount = PluginStore.bundledPluginIds(context).size,
                    submissions = PluginStore.bundledPluginIds(context).map { id ->
                        V2Submission(id, id, V2LibraryKind.PLUGIN, "2.0.0",
                            V2SubmissionStatus.PUBLISHED, note = "Bawaan APK")
                    },
                ),
                onConnectSupabase = { section = "Supabase" },
                onDisconnectSupabase = { toast("Supabase belum terhubung live.") },
                onNewUpload = { section = "Supabase" },
                onOpenSubmission = { toast("Plugin bawaan dapat diekspor dari Plugin Manager.") },
            ) } }
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text("Developer Console & Supabase", style = MaterialTheme.typography.titleLarge)
                    Text("Klien siap dikonfigurasi. Backend live memerlukan project Supabase Fikri, schema SQL, RLS, dan storage policy dari docs/SUPABASE_SETUP.md.",
                        color = Brand.Muted)
                }
                item {
                    GlassCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(supabaseUrl, { supabaseUrl = it },
                                label = { Text("Project URL") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(supabaseAnon, { supabaseAnon = it },
                                label = { Text("Anon / publishable key") },
                                modifier = Modifier.fillMaxWidth())
                            Text("Jangan masukkan service-role key atau password database.",
                                color = Brand.Amber)
                            Button(onClick = {
                                require(supabaseUrl.startsWith("https://")) { "URL harus HTTPS" }
                                context.getSharedPreferences("otozuku_supabase", 0).edit()
                                    .putString("url", supabaseUrl.trim())
                                    .putString("anon", supabaseAnon.trim()).apply()
                                toast("Konfigurasi Supabase disimpan. Jalankan schema lalu uji login.")
                            }) { Text("Simpan konfigurasi") }
                        }
                    }
                }
                item {
                    V2UploadMetadataForm(
                        initial = V2UploadForm(),
                        backend = if (supabaseUrl.isNotBlank()) V2DevBackend.SUPABASE_READY
                        else V2DevBackend.LOCAL,
                        onPickPackage = {
                            toast("Pilih ZIP dari Plugin Manager atau Plugin Studio.")
                        },
                        onSubmit = { form ->
                            context.getSharedPreferences("otozuku_developer", 0).edit()
                                .putString("draft_title", form.title)
                                .putString("draft_version", form.version)
                                .putString("draft_description", form.description).apply()
                            toast("Draf metadata developer disimpan lokal.")
                        },
                    )
                }
            }
        }
    }
}

private fun downloadBytes(url: String): ByteArray {
    require(url.startsWith("https://")) { "URL harus HTTPS" }
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 15_000
    connection.readTimeout = 30_000
    connection.instanceFollowRedirects = true
    return connection.inputStream.use { input ->
        val bytes = input.readBytes()
        require(bytes.size <= 20 * 1024 * 1024) { "Unduhan melebihi 20 MB" }
        bytes
    }
}

@Composable
fun ThemeSettingsV2(onChanged: () -> Unit) {
    val context = LocalContext.current
    var choice by remember {
        mutableStateOf(
            V2ThemeChoice(
                themeId = runCatching {
                    V2ThemeId.valueOf(UltimatePrefs.theme(context).uppercase())
                }.getOrDefault(V2ThemeId.GRAPHITE),
                darkMode = if (UltimatePrefs.darkTheme(context)) V2DarkMode.DARK else V2DarkMode.LIGHT,
                blurDp = UltimatePrefs.blur(context) * 40f,
                cornerDp = UltimatePrefs.corner(context),
                sideNavigation = UltimatePrefs.sideNavigation(context),
                sideNavWidthDp = UltimatePrefs.sideTrigger(context) + 66f,
            )
        )
    }
    V2ThemeStudio(
        choice = choice,
        dynamicAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
        onChoiceChange = { next ->
            choice = next
            UltimatePrefs.setTheme(context, next.themeId.label)
            UltimatePrefs.setDarkTheme(context, next.darkMode != V2DarkMode.LIGHT)
            UltimatePrefs.setBlur(context, next.blurDp / 40f)
            UltimatePrefs.setCorner(context, next.cornerDp)
            UltimatePrefs.setSideNavigation(context, next.sideNavigation)
            UltimatePrefs.setSideTrigger(context, next.sideNavWidthDp - 66f)
            UltimatePrefs.setBannerPreset(context, next.bannerPreset.name)
            onChanged()
        },
        onReset = {
            choice = V2ThemeChoice()
            UltimatePrefs.setTheme(context, "Graphite")
            UltimatePrefs.setDarkTheme(context, true)
            onChanged()
        },
    )
}
