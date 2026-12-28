package io.github.clovercmd.otozuku.ultimate

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import io.github.clovercmd.otozuku.BuildConfig
import io.github.clovercmd.otozuku.apps.MiniJson
import io.github.clovercmd.otozuku.data.LogEntity
import io.github.clovercmd.otozuku.data.OtozukuDb
import io.github.clovercmd.otozuku.engine.AutomationEngine
import io.github.clovercmd.otozuku.shizuku.ShizukuManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object UltimatePrefs {
    private fun prefs(context: Context) =
        context.getSharedPreferences("otozuku_ultimate", Context.MODE_PRIVATE)

    fun mode(context: Context): UserMode = runCatching {
        UserMode.valueOf(prefs(context).getString("mode", UserMode.LANJUTAN.name)!!)
    }.getOrDefault(UserMode.LANJUTAN)

    fun setMode(context: Context, mode: UserMode) =
        prefs(context).edit().putString("mode", mode.name).apply()

    fun accent(context: Context): String =
        prefs(context).getString("accent", "Lime") ?: "Lime"

    fun setAccent(context: Context, value: String) =
        prefs(context).edit().putString("accent", value).apply()

    fun sideNavigation(context: Context): Boolean =
        prefs(context).getBoolean("side_navigation", false)

    fun setSideNavigation(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("side_navigation", value).apply()

    fun compact(context: Context): Boolean = prefs(context).getBoolean("compact", false)
    fun setCompact(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("compact", value).apply()

    fun language(context: Context): String =
        prefs(context).getString("language", "id") ?: "id"

    fun setLanguage(context: Context, value: String) =
        prefs(context).edit().putString("language", value).apply()

    fun bannerUri(context: Context): String? = prefs(context).getString("banner_uri", null)
    fun setBannerUri(context: Context, value: String?) =
        prefs(context).edit().putString("banner_uri", value).apply()

    fun repositories(context: Context): List<String> =
        prefs(context).getStringSet("repositories", emptySet())?.sorted().orEmpty()

    fun addRepository(context: Context, url: String) {
        val next = repositories(context).toMutableSet().apply { add(url.trim()) }
        prefs(context).edit().putStringSet("repositories", next).apply()
    }

    fun removeRepository(context: Context, url: String) {
        val next = repositories(context).toMutableSet().apply { remove(url) }
        prefs(context).edit().putStringSet("repositories", next).apply()
    }

    fun scripts(context: Context): Map<String, String> {
        val raw = prefs(context).getString("scripts", "{}") ?: "{}"
        val parsed = runCatching { MiniJson.parse(raw) as? Map<*, *> }.getOrNull()
            ?: return emptyMap()
        return parsed.entries.mapNotNull { (key, value) ->
            val name = key as? String ?: return@mapNotNull null
            val command = value as? String ?: return@mapNotNull null
            name to command
        }.toMap()
    }

    fun saveScript(context: Context, name: String, command: String) {
        val next = scripts(context).toMutableMap().apply { put(name.trim(), command) }
        val json = next.entries.joinToString(",", "{", "}") {
            "${UltimateJson.quote(it.key)}:${UltimateJson.quote(it.value)}"
        }
        prefs(context).edit().putString("scripts", json).apply()
    }

    fun deleteScript(context: Context, name: String) {
        val next = scripts(context).toMutableMap().apply { remove(name) }
        val json = next.entries.joinToString(",", "{", "}") {
            "${UltimateJson.quote(it.key)}:${UltimateJson.quote(it.value)}"
        }
        prefs(context).edit().putString("scripts", json).apply()
    }

    fun export(context: Context): String {
        val scriptsJson = scripts(context).entries.joinToString(",", "{", "}") {
            "${UltimateJson.quote(it.key)}:${UltimateJson.quote(it.value)}"
        }
        val repos = repositories(context).joinToString(",", "[", "]") {
            UltimateJson.quote(it)
        }
        return """
            {
              "app": "Otozuku",
              "kind": "ultimate-settings",
              "version": 1,
              "mode": ${UltimateJson.quote(mode(context).name)},
              "accent": ${UltimateJson.quote(accent(context))},
              "sideNavigation": ${sideNavigation(context)},
              "compact": ${compact(context)},
              "language": ${UltimateJson.quote(language(context))},
              "repositories": $repos,
              "scripts": $scriptsJson
            }
        """.trimIndent()
    }

    fun import(context: Context, json: String) {
        val root = MiniJson.parse(json) as? Map<*, *>
            ?: throw IllegalArgumentException("Backup Ultimate bukan objek JSON.")
        require(root["app"] == "Otozuku" && root["kind"] == "ultimate-settings") {
            "File ini bukan backup Ultimate Otozuku."
        }
        require((root["version"] as? Number)?.toInt() == 1) {
            "Versi backup Ultimate tidak didukung."
        }
        (root["mode"] as? String)?.let {
            runCatching { UserMode.valueOf(it) }.getOrNull()?.let { mode ->
                setMode(context, mode)
            }
        }
        (root["accent"] as? String)?.take(40)?.let { setAccent(context, it) }
        (root["sideNavigation"] as? Boolean)?.let { setSideNavigation(context, it) }
        (root["compact"] as? Boolean)?.let { setCompact(context, it) }
        (root["language"] as? String)?.take(8)?.let { setLanguage(context, it) }
        val repos = (root["repositories"] as? List<*>).orEmpty()
            .mapNotNull { it as? String }
            .filter { it.startsWith("https://") }
            .take(50)
        prefs(context).edit().putStringSet("repositories", repos.toSet()).apply()
        val importedScripts = (root["scripts"] as? Map<*, *>).orEmpty().entries
            .mapNotNull { (key, value) ->
                val name = (key as? String)?.trim().orEmpty()
                val command = (value as? String)?.take(4_000).orEmpty()
                if (name.isEmpty() || name.length > 80 || command.isEmpty()) null
                else name to command
            }.take(100).toMap()
        val scriptsJson = importedScripts.entries.joinToString(",", "{", "}") {
            "${UltimateJson.quote(it.key)}:${UltimateJson.quote(it.value)}"
        }
        prefs(context).edit().putString("scripts", scriptsJson).apply()
    }
}

data class InstalledPlugin(
    val manifest: PluginManifest,
    val directory: File,
    val sha256: String,
    val enabled: Boolean,
    val granted: Set<PluginPermission>,
    val order: Int,
)

object PluginStore {
    private fun root(context: Context): File =
        File(context.filesDir, "plugins").apply { mkdirs() }

    private fun prefs(context: Context) =
        context.getSharedPreferences("otozuku_plugins", Context.MODE_PRIVATE)

    fun list(context: Context): List<InstalledPlugin> {
        val prefs = prefs(context)
        return root(context).listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { dir ->
                val manifestFile = File(dir, "manifest.json")
                if (!manifestFile.isFile) return@mapNotNull null
                val manifest = runCatching {
                    PluginCodec.parseManifest(manifestFile.readText())
                }.getOrNull() ?: return@mapNotNull null
                val granted = prefs.getStringSet("grant_${manifest.id}", emptySet())
                    .orEmpty().mapNotNull {
                        runCatching { PluginPermission.valueOf(it) }.getOrNull()
                    }.toSet().intersect(manifest.permissions)
                InstalledPlugin(
                    manifest = manifest,
                    directory = dir,
                    sha256 = prefs.getString("sha_${manifest.id}", "") ?: "",
                    enabled = prefs.getBoolean("enabled_${manifest.id}", true),
                    granted = granted,
                    order = prefs.getInt("order_${manifest.id}", 0),
                )
            }
            ?.sortedWith(compareBy<InstalledPlugin> { it.order }.thenBy { it.manifest.name })
            .orEmpty()
    }

    fun install(context: Context, bytes: ByteArray): InstalledPlugin {
        val inspected = PluginCodec.inspectZip(bytes)
        require(inspected.manifest.minOtozukuVersionCode <= BuildConfig.VERSION_CODE) {
            "Plugin membutuhkan Otozuku versionCode ${inspected.manifest.minOtozukuVersionCode}."
        }
        val existing = list(context).firstOrNull { it.manifest.id == inspected.manifest.id }
        if (existing != null) {
            require(inspected.manifest.versionCode >= existing.manifest.versionCode) {
                "Versi plugin lebih lama dari yang terpasang."
            }
        }
        val target = File(root(context), inspected.manifest.id)
        val staging = File(root(context), ".staging-${inspected.manifest.id}")
        staging.deleteRecursively()
        staging.mkdirs()
        try {
            inspected.entries.forEach { (name, data) ->
                val file = File(staging, name)
                require(file.canonicalPath.startsWith(staging.canonicalPath + File.separator)) {
                    "Path plugin keluar dari folder instalasi."
                }
                file.parentFile?.mkdirs()
                file.writeBytes(data)
            }
            val backup = File(root(context), ".backup-${inspected.manifest.id}")
            backup.deleteRecursively()
            if (target.exists()) {
                require(target.renameTo(backup)) { "Gagal menyiapkan update plugin." }
            }
            if (!staging.renameTo(target)) {
                if (backup.exists()) backup.renameTo(target)
                error("Gagal memasang plugin.")
            }
            backup.deleteRecursively()
        } finally {
            staging.deleteRecursively()
        }
        prefs(context).edit()
            .putString("sha_${inspected.manifest.id}", inspected.sha256)
            .putBoolean("enabled_${inspected.manifest.id}", existing?.enabled ?: true)
            .putInt("order_${inspected.manifest.id}", existing?.order ?: list(context).size)
            .apply()
        return list(context).first { it.manifest.id == inspected.manifest.id }
    }

    fun setEnabled(context: Context, id: String, enabled: Boolean) =
        prefs(context).edit().putBoolean("enabled_$id", enabled).apply()

    fun setGranted(
        context: Context,
        plugin: InstalledPlugin,
        permission: PluginPermission,
        granted: Boolean,
    ) {
        val next = plugin.granted.toMutableSet().apply {
            if (granted) add(permission) else remove(permission)
        }
        prefs(context).edit()
            .putStringSet("grant_${plugin.manifest.id}", next.map { it.name }.toSet())
            .apply()
    }

    fun move(context: Context, id: String, delta: Int) {
        val plugins = list(context).toMutableList()
        val index = plugins.indexOfFirst { it.manifest.id == id }
        if (index < 0) return
        val target = (index + delta).coerceIn(0, plugins.lastIndex)
        val item = plugins.removeAt(index)
        plugins.add(target, item)
        val editor = prefs(context).edit()
        plugins.forEachIndexed { order, plugin ->
            editor.putInt("order_${plugin.manifest.id}", order)
        }
        editor.apply()
    }

    fun delete(context: Context, plugin: InstalledPlugin) {
        plugin.directory.deleteRecursively()
        prefs(context).edit()
            .remove("sha_${plugin.manifest.id}")
            .remove("enabled_${plugin.manifest.id}")
            .remove("grant_${plugin.manifest.id}")
            .remove("order_${plugin.manifest.id}")
            .apply()
    }

    fun samplePluginZip(): ByteArray {
        val manifest = """
            {
              "schema": 1,
              "id": "hello-otozuku",
              "name": "Hello Otozuku",
              "version": "1.0.0",
              "versionCode": 1,
              "author": "Fikri",
              "description": "Plugin contoh resmi untuk mempelajari format Otozuku.",
              "minOtozukuVersionCode": 4,
              "permissions": ["NOTIFICATIONS", "FILES"],
              "actions": [
                {
                  "id": "hello",
                  "title": "Kirim sapaan",
                  "description": "Menampilkan notifikasi contoh.",
                  "type": "NOTIFY",
                  "value": "Halo dari plugin Hello Otozuku.",
                  "permissions": ["NOTIFICATIONS"]
                }
              ],
              "webUi": "web/index.html"
            }
        """.trimIndent()
        val html = """
            <!doctype html><html lang="id"><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <body style="font-family:sans-serif;background:#111417;color:#f4f7f2;padding:24px">
            <h1>Hello Otozuku</h1><p>Web UI plugin berjalan terisolasi.</p>
            <button onclick="Otozuku.notify('Halo dari Web UI plugin')">
              Kirim notifikasi
            </button></body></html>
        """.trimIndent()
        val output = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(output).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
            zip.write(manifest.toByteArray())
            zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry("web/index.html"))
            zip.write(html.toByteArray())
            zip.closeEntry()
        }
        return output.toByteArray()
    }

    suspend fun runAction(
        context: Context,
        plugin: InstalledPlugin,
        action: PluginAction,
    ): Pair<Boolean, String> {
        PluginCodec.canRun(plugin.manifest, action, plugin.granted, plugin.enabled)?.let {
            return false to it
        }
        val result = when (action.type) {
            PluginActionType.NOTIFY -> {
                AutomationEngine.notify(context, action.value)
                true to "Notifikasi plugin ditampilkan."
            }
            PluginActionType.OPEN_APP -> {
                val intent = context.packageManager.getLaunchIntentForPackage(action.value)
                if (intent == null) false to "Aplikasi ${action.value} tidak ditemukan."
                else runCatching {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    true to "Membuka ${action.value}."
                }.getOrElse { false to (it.message ?: "Gagal membuka aplikasi.") }
            }
            PluginActionType.SHELL, PluginActionType.SETTINGS -> {
                TerminalSafety.blockedReason(action.value)?.let { return false to it }
                val shell = ShizukuManager.execute(context, action.value)
                shell.success to shell.output.ifBlank {
                    if (shell.success) "Aksi plugin berhasil."
                    else "Aksi plugin gagal (exit ${shell.exitCode})."
                }
            }
        }
        OtozukuDb.get(context).logs().insert(
            LogEntity(
                sourceName = "Plugin ${plugin.manifest.name}",
                triggerLabel = "Plugin",
                actionLabel = action.title,
                success = result.first,
                message = result.second,
            )
        )
        return result
    }
}

data class DeviceSnapshot(
    val model: String,
    val android: String,
    val api: Int,
    val architecture: String,
    val kernel: String,
    val batteryPercent: Int?,
    val temperatureCelsius: Double?,
    val ramTotal: Long,
    val ramAvailable: Long,
    val storageTotal: Long,
    val storageAvailable: Long,
    val network: String,
    val selinux: String,
    val uid: String,
)

object Diagnostics {
    fun snapshot(context: Context): DeviceSnapshot {
        val battery = context.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val activity = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also { activity.getMemoryInfo(it) }
        val stat = StatFs(Environment.getDataDirectory().path)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val network = when {
            caps == null -> "Tidak terhubung"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Seluler"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Terhubung"
        }
        return DeviceSnapshot(
            model = "${Build.MANUFACTURER} ${Build.MODEL}",
            android = Build.VERSION.RELEASE ?: "?",
            api = Build.VERSION.SDK_INT,
            architecture = Build.SUPPORTED_ABIS.firstOrNull() ?: "?",
            kernel = System.getProperty("os.version") ?: "?",
            batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else null,
            temperatureCelsius = if (temp >= 0) temp / 10.0 else null,
            ramTotal = memory.totalMem,
            ramAvailable = memory.availMem,
            storageTotal = stat.totalBytes,
            storageAvailable = stat.availableBytes,
            network = network,
            selinux = runCatching {
                File("/sys/fs/selinux/enforce").readText().trim()
                    .let { if (it == "1") "Enforcing" else "Permissive" }
            }.getOrDefault("Tidak dapat dibaca"),
            uid = android.os.Process.myUid().toString(),
        )
    }

    suspend fun shellIdentity(context: Context): String {
        if (!ShizukuManager.isActive()) return "Shizuku belum aktif"
        val result = ShizukuManager.execute(context, "id; getenforce")
        return result.output.ifBlank { "Tidak tersedia" }
    }

    fun benchmark(context: Context): String {
        val start = System.nanoTime()
        val file = File(context.cacheDir, "otozuku-benchmark.bin")
        val data = ByteArray(1024 * 1024) { (it % 251).toByte() }
        repeat(8) { file.appendBytes(data) }
        val writeMs = (System.nanoTime() - start) / 1_000_000
        val readStart = System.nanoTime()
        val read = file.readBytes().size
        val readMs = (System.nanoTime() - readStart) / 1_000_000
        file.delete()
        val memory = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
        return "Storage tulis 8 MB: ${writeMs} ms\n" +
            "Storage baca ${read / 1024 / 1024} MB: ${readMs} ms\n" +
            "Heap aplikasi terpakai: ${memory / 1024 / 1024} MB\n" +
            "Catatan: hasil dipengaruhi cache dan kondisi perangkat."
    }
}

object UpdateChecker {
    data class Result(val latestTag: String, val url: String, val updateAvailable: Boolean)

    suspend fun check(): Result = withContext(Dispatchers.IO) {
        val connection = URL(
            "https://api.github.com/repos/Clover-cmd/Otozuku/releases/latest"
        ).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "Otozuku/${BuildConfig.VERSION_NAME}")
        try {
            require(connection.responseCode in 200..299) {
                "GitHub menjawab HTTP ${connection.responseCode}."
            }
            val text = connection.inputStream.bufferedReader().readText()
            val root = MiniJson.parse(text) as? Map<*, *>
                ?: error("Respons GitHub tidak valid.")
            val tag = root["tag_name"] as? String ?: error("Tag rilis tidak ditemukan.")
            val url = root["html_url"] as? String
                ?: "https://github.com/Clover-cmd/Otozuku/releases"
            Result(tag, url, tag.removePrefix("v") != BuildConfig.VERSION_NAME)
        } finally {
            connection.disconnect()
        }
    }

    suspend fun fetchText(url: String, maxBytes: Int = 2 * 1024 * 1024): String =
        withContext(Dispatchers.IO) {
            require(url.startsWith("https://")) { "URL harus HTTPS." }
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", "Otozuku/${BuildConfig.VERSION_NAME}")
            try {
                require(connection.responseCode in 200..299) {
                    "Server menjawab HTTP ${connection.responseCode}."
                }
                val bytes = connection.inputStream.readBytes()
                require(bytes.size <= maxBytes) { "Respons melebihi batas ukuran." }
                bytes.decodeToString()
            } finally {
                connection.disconnect()
            }
        }

    suspend fun fetchBytes(url: String, maxBytes: Int = PluginCodec.MAX_ZIP_BYTES): ByteArray =
        withContext(Dispatchers.IO) {
            require(url.startsWith("https://")) { "URL harus HTTPS." }
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "Otozuku/${BuildConfig.VERSION_NAME}")
            try {
                require(connection.responseCode in 200..299) {
                    "Server menjawab HTTP ${connection.responseCode}."
                }
                val bytes = connection.inputStream.readBytes()
                require(bytes.size <= maxBytes) { "File melebihi batas ukuran." }
                bytes
            } finally {
                connection.disconnect()
            }
        }
}
