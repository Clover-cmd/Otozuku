package io.github.clovercmd.otozuku.ultimate

import io.github.clovercmd.otozuku.apps.MiniJson
import io.github.clovercmd.otozuku.data.Risk
import io.github.clovercmd.otozuku.data.Validation
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

enum class UserMode(val label: String, val description: String) {
    PEMULA("Pemula", "Hanya aksi aman dan penjelasan sederhana."),
    LANJUTAN("Lanjutan", "Tweak dan App Manager dengan konfirmasi risiko."),
    DEVELOPER("Developer", "Terminal, logcat, input, dan plugin shell."),
    GAMING("Gaming", "Profil performa dan diagnostik yang mudah dijangkau."),
}

enum class PluginPermission(val label: String, val risk: Risk) {
    SHELL("Menjalankan shell melalui Shizuku", Risk.AHLI),
    APPS("Mengelola aplikasi", Risk.HATI_HATI),
    FILES("Mengakses file plugin", Risk.HATI_HATI),
    NETWORK("Mengakses jaringan", Risk.HATI_HATI),
    NOTIFICATIONS("Menampilkan notifikasi", Risk.AMAN),
    SETTINGS("Mengubah pengaturan sistem", Risk.HATI_HATI),
    AUTOMATION("Dipakai dari otomasi", Risk.HATI_HATI),
}

enum class PluginActionType { SHELL, NOTIFY, OPEN_APP, SETTINGS }

data class PluginAction(
    val id: String,
    val title: String,
    val description: String = "",
    val type: PluginActionType,
    val value: String,
    val permissions: Set<PluginPermission> = emptySet(),
)

data class PluginManifest(
    val schema: Int = 1,
    val id: String,
    val name: String,
    val version: String,
    val versionCode: Int = 1,
    val author: String,
    val description: String,
    val minOtozukuVersionCode: Int = 1,
    val permissions: Set<PluginPermission> = emptySet(),
    val actions: List<PluginAction> = emptyList(),
    val webUi: String? = null,
    val updateUrl: String? = null,
    val category: String = "Utilitas",
    val features: List<String> = emptyList(),
    val icon: String? = null,
    val banner: String? = null,
    val changelog: String = "",
    val homepage: String? = null,
    val signature: String? = null,
) {
    val risk: Risk get() = when {
        PluginPermission.SHELL in permissions -> Risk.AHLI
        permissions.any { it.risk == Risk.HATI_HATI } -> Risk.HATI_HATI
        else -> Risk.AMAN
    }
}

data class PluginPackage(
    val manifest: PluginManifest,
    val sha256: String,
    val entries: Map<String, ByteArray>,
    val totalBytes: Long,
)

object PluginCodec {
    const val MAX_ZIP_BYTES = 20 * 1024 * 1024
    const val MAX_UNCOMPRESSED_BYTES = 40L * 1024 * 1024
    const val MAX_ENTRIES = 512
    private val idRegex = Regex("^[a-z][a-z0-9_-]{1,63}$")
    private val versionRegex = Regex("^[0-9]+(\\.[0-9]+){0,3}([.-][A-Za-z0-9.-]+)?$")

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    fun inspectZip(bytes: ByteArray): PluginPackage {
        require(bytes.isNotEmpty()) { "File plugin kosong." }
        require(bytes.size <= MAX_ZIP_BYTES) { "Plugin melebihi batas 20 MB." }
        val entries = linkedMapOf<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                require(entries.size < MAX_ENTRIES) { "Plugin memiliki terlalu banyak file." }
                require(isSafeEntry(name)) { "Path file plugin tidak aman: $name" }
                require(name !in entries) { "File duplikat di plugin: $name" }
                if (!entry.isDirectory) {
                    val data = zip.readBytes()
                    total += data.size
                    require(total <= MAX_UNCOMPRESSED_BYTES) {
                        "Isi plugin melebihi batas 40 MB setelah dibuka."
                    }
                    entries[name] = data
                }
                zip.closeEntry()
            }
        }
        val manifestBytes = entries["manifest.json"]
            ?: throw IllegalArgumentException("manifest.json tidak ditemukan di akar ZIP plugin.")
        require(manifestBytes.size <= 256 * 1024) { "manifest.json terlalu besar." }
        val manifest = parseManifest(manifestBytes.decodeToString())
        manifest.webUi?.let { webUi ->
            require(webUi in entries) { "File Web UI tidak ditemukan: $webUi" }
            require(entries.getValue(webUi).size <= 2 * 1024 * 1024) {
                "File Web UI melebihi batas 2 MB."
            }
        }
        return PluginPackage(manifest, sha256(bytes), entries, total)
    }

    fun isSafeEntry(name: String): Boolean {
        if (name.isBlank() || name.startsWith("/") || name.contains(":")) return false
        val parts = name.split('/').filter { it.isNotEmpty() }
        return parts.isNotEmpty() && parts.none { it == "." || it == ".." } &&
            !name.contains('\u0000')
    }

    fun parseManifest(json: String): PluginManifest {
        val root = MiniJson.parse(json) as? Map<*, *>
            ?: throw IllegalArgumentException("Manifest plugin bukan objek JSON.")
        fun str(key: String, max: Int, required: Boolean = true): String {
            val value = (root[key] as? String)?.trim().orEmpty()
            require(!required || value.isNotEmpty()) { "Manifest kekurangan field $key." }
            require(value.length <= max) { "Field manifest $key terlalu panjang." }
            return value
        }
        val schema = (root["schema"] as? Number)?.toInt() ?: 1
        require(schema == 1) { "Schema plugin tidak didukung: $schema" }
        val id = str("id", 64)
        require(idRegex.matches(id)) { "ID plugin harus huruf kecil, angka, - atau _." }
        val version = str("version", 32)
        require(versionRegex.matches(version)) { "Versi plugin tidak valid: $version" }
        val versionCode = (root["versionCode"] as? Number)?.toInt() ?: 1
        require(versionCode in 1..1_000_000) { "versionCode plugin tidak valid." }
        val minVersion = (root["minOtozukuVersionCode"] as? Number)?.toInt() ?: 1
        require(minVersion in 1..1_000_000) { "minOtozukuVersionCode tidak valid." }
        val permissions = parsePermissions(root["permissions"])
        val rawActions = root["actions"] as? List<*> ?: emptyList<Any>()
        require(rawActions.size <= 64) { "Plugin memiliki terlalu banyak aksi." }
        val actionIds = mutableSetOf<String>()
        val actions = rawActions.map { raw ->
            val obj = raw as? Map<*, *>
                ?: throw IllegalArgumentException("Aksi plugin tidak valid.")
            fun actionStr(key: String, max: Int): String {
                val value = (obj[key] as? String)?.trim().orEmpty()
                require(value.isNotEmpty()) { "Aksi plugin kekurangan field $key." }
                require(value.length <= max) { "Field aksi $key terlalu panjang." }
                return value
            }
            val actionId = actionStr("id", 64)
            require(idRegex.matches(actionId)) { "ID aksi plugin tidak valid: $actionId" }
            require(actionIds.add(actionId)) { "ID aksi plugin duplikat: $actionId" }
            val type = runCatching {
                PluginActionType.valueOf(actionStr("type", 32).uppercase())
            }.getOrNull() ?: throw IllegalArgumentException("Tipe aksi plugin tidak dikenal.")
            val value = actionStr("value", 4_000)
            val actionPermissions = parsePermissions(obj["permissions"])
            require(actionPermissions.all { it in permissions }) {
                "Aksi $actionId meminta izin yang tidak dideklarasikan manifest."
            }
            when (type) {
                PluginActionType.SHELL -> require(PluginPermission.SHELL in actionPermissions) {
                    "Aksi shell harus mendeklarasikan izin SHELL."
                }
                PluginActionType.NOTIFY -> require(
                    PluginPermission.NOTIFICATIONS in actionPermissions
                ) { "Aksi notifikasi harus mendeklarasikan izin NOTIFICATIONS." }
                PluginActionType.OPEN_APP -> {
                    require(Validation.isValidPackage(value)) { "Package aksi plugin tidak valid." }
                    require(PluginPermission.APPS in actionPermissions) {
                        "Aksi membuka aplikasi harus mendeklarasikan izin APPS."
                    }
                }
                PluginActionType.SETTINGS -> require(
                    PluginPermission.SETTINGS in actionPermissions
                ) { "Aksi pengaturan harus mendeklarasikan izin SETTINGS." }
            }
            PluginAction(
                id = actionId,
                title = actionStr("title", 100),
                description = (obj["description"] as? String)?.trim()?.take(500).orEmpty(),
                type = type,
                value = value,
                permissions = actionPermissions,
            )
        }
        val webUi = str("webUi", 200, required = false).ifBlank { null }
        if (webUi != null) {
            require(isSafeEntry(webUi) && webUi.endsWith(".html", true)) {
                "webUi harus file HTML relatif yang aman."
            }
            require(PluginPermission.FILES in permissions) {
                "Plugin Web UI harus mendeklarasikan izin FILES."
            }
        }
        val updateUrl = str("updateUrl", 500, required = false).ifBlank { null }
        val category = str("category", 60, required = false).ifBlank { "Utilitas" }
        val features = ((root["features"] as? List<*>) ?: emptyList<Any>())
            .mapNotNull { (it as? String)?.trim()?.take(120) }.filter { it.isNotEmpty() }.take(32)
        val icon = str("icon", 200, required = false).ifBlank { null }
        val banner = str("banner", 200, required = false).ifBlank { null }
        listOf(icon, banner).filterNotNull().forEach { require(isSafeEntry(it)) { "Aset plugin tidak aman: $it" } }
        val changelog = str("changelog", 2000, required = false)
        val homepage = str("homepage", 500, required = false).ifBlank { null }
        if (homepage != null) require(homepage.startsWith("https://")) { "homepage plugin harus HTTPS." }
        val signature = str("signature", 4096, required = false).ifBlank { null }
        if (updateUrl != null) require(updateUrl.startsWith("https://")) {
            "updateUrl plugin harus HTTPS."
        }
        return PluginManifest(
            schema = schema,
            id = id,
            name = str("name", 100),
            version = version,
            versionCode = versionCode,
            author = str("author", 100),
            description = str("description", 1_000),
            minOtozukuVersionCode = minVersion,
            permissions = permissions,
            actions = actions,
            webUi = webUi,
            updateUrl = updateUrl,
            category = category,
            features = features,
            icon = icon,
            banner = banner,
            changelog = changelog,
            homepage = homepage,
            signature = signature,
        )
    }

    private fun parsePermissions(raw: Any?): Set<PluginPermission> {
        val list = raw as? List<*> ?: return emptySet()
        require(list.size <= PluginPermission.entries.size) { "Terlalu banyak izin plugin." }
        return list.map { item ->
            val name = (item as? String)?.trim()?.uppercase().orEmpty()
            runCatching { PluginPermission.valueOf(name) }.getOrNull()
                ?: throw IllegalArgumentException("Izin plugin tidak dikenal: $name")
        }.toSet()
    }

    fun canRun(
        manifest: PluginManifest,
        action: PluginAction,
        granted: Set<PluginPermission>,
        enabled: Boolean,
    ): String? = when {
        !enabled -> "Plugin sedang dinonaktifkan."
        !granted.containsAll(action.permissions) ->
            "Izin belum diberikan: " +
                (action.permissions - granted).joinToString { it.label }
        else -> null
    }
}

data class RepositoryPlugin(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val downloadUrl: String,
    val sha256: String,
    val permissions: Set<PluginPermission>,
)

data class PluginRepositoryIndex(
    val name: String,
    val plugins: List<RepositoryPlugin>,
)

object RepositoryCodec {
    fun parse(json: String): PluginRepositoryIndex {
        val root = MiniJson.parse(json) as? Map<*, *>
            ?: throw IllegalArgumentException("Indeks repository bukan objek JSON.")
        val schema = (root["schema"] as? Number)?.toInt() ?: 1
        require(schema == 1) { "Schema repository tidak didukung: $schema" }
        val name = (root["name"] as? String)?.trim().orEmpty()
        require(name.isNotEmpty() && name.length <= 100) { "Nama repository tidak valid." }
        val rawPlugins = root["plugins"] as? List<*>
            ?: throw IllegalArgumentException("Repository tidak memiliki daftar plugins.")
        require(rawPlugins.size <= 500) { "Repository memiliki terlalu banyak plugin." }
        val seen = mutableSetOf<String>()
        val plugins = rawPlugins.map { raw ->
            val obj = raw as? Map<*, *>
                ?: throw IllegalArgumentException("Item repository tidak valid.")
            fun str(key: String, max: Int): String {
                val value = (obj[key] as? String)?.trim().orEmpty()
                require(value.isNotEmpty() && value.length <= max) {
                    "Field repository $key tidak valid."
                }
                return value
            }
            val id = str("id", 64)
            require(seen.add(id)) { "ID plugin duplikat di repository: $id" }
            val downloadUrl = str("downloadUrl", 1_000)
            require(downloadUrl.startsWith("https://")) { "downloadUrl harus HTTPS." }
            val hash = str("sha256", 64).lowercase()
            require(Regex("^[a-f0-9]{64}$").matches(hash)) { "SHA-256 repository tidak valid." }
            val permissions = (obj["permissions"] as? List<*>).orEmpty().map {
                runCatching { PluginPermission.valueOf((it as? String).orEmpty().uppercase()) }
                    .getOrNull() ?: throw IllegalArgumentException("Izin repository tidak dikenal.")
            }.toSet()
            RepositoryPlugin(
                id, str("name", 100), str("version", 32), str("author", 100),
                str("description", 1_000), downloadUrl, hash, permissions,
            )
        }
        return PluginRepositoryIndex(name, plugins)
    }
}

data class TweakOption(val label: String, val value: String, val command: String)

data class TweakDefinition(
    val id: String,
    val category: String,
    val title: String,
    val description: String,
    val risk: Risk,
    val readCommand: String?,
    val options: List<TweakOption>,
    val resetCommand: String,
    val note: String = "",
)

object LabsCatalog {
    private fun setting(
        id: String, category: String, title: String, description: String,
        namespace: String, key: String, values: List<Pair<String, String>>,
        risk: Risk = Risk.HATI_HATI, resetValue: String? = null,
    ) = TweakDefinition(
        id, category, title, description, risk,
        "settings get $namespace $key",
        values.map { (label, value) ->
            TweakOption(label, value, "settings put $namespace $key $value")
        },
        if (resetValue == null) "settings delete $namespace $key"
        else "settings put $namespace $key $resetValue",
    )

    val tweaks: List<TweakDefinition> = listOf(
        TweakDefinition(
            "refresh_rate", "Refresh", "Refresh rate",
            "Mengatur target refresh rate layar. Panel dan OEM dapat membatasinya.",
            Risk.HATI_HATI, "settings get system peak_refresh_rate",
            listOf(60, 90, 120, 144, 165).map {
                TweakOption("$it Hz", it.toString(),
                    "settings put system peak_refresh_rate $it; settings put system min_refresh_rate $it")
            },
            "settings delete system peak_refresh_rate; settings delete system min_refresh_rate",
        ),
        setting("window_animation", "Rendering", "Animasi jendela",
            "Skala animasi transisi jendela.", "global", "window_animation_scale",
            listOf("Mati" to "0", "0.5x" to "0.5", "Normal" to "1", "1.5x" to "1.5"),
            Risk.AMAN, "1"),
        setting("transition_animation", "Rendering", "Animasi transisi",
            "Skala animasi perpindahan layar.", "global", "transition_animation_scale",
            listOf("Mati" to "0", "0.5x" to "0.5", "Normal" to "1", "1.5x" to "1.5"),
            Risk.AMAN, "1"),
        setting("animator_duration", "Rendering", "Durasi animator",
            "Skala animasi di dalam aplikasi.", "global", "animator_duration_scale",
            listOf("Mati" to "0", "0.5x" to "0.5", "Normal" to "1", "1.5x" to "1.5"),
            Risk.AMAN, "1"),
        TweakDefinition(
            "private_dns", "DNS", "Private DNS",
            "DNS terenkripsi. Hostname harus mendukung DNS over TLS.",
            Risk.HATI_HATI, "settings get global private_dns_mode; settings get global private_dns_specifier",
            listOf(
                TweakOption("Mati", "off", "settings put global private_dns_mode off"),
                TweakOption("Otomatis", "opportunistic",
                    "settings put global private_dns_mode opportunistic"),
                TweakOption("Google", "dns.google",
                    "settings put global private_dns_mode hostname; settings put global private_dns_specifier dns.google"),
                TweakOption("Cloudflare", "one.one.one.one",
                    "settings put global private_dns_mode hostname; settings put global private_dns_specifier one.one.one.one"),
                TweakOption("Quad9", "dns.quad9.net",
                    "settings put global private_dns_mode hostname; settings put global private_dns_specifier dns.quad9.net"),
            ),
            "settings put global private_dns_mode opportunistic",
        ),
        setting("captive_portal", "Jaringan", "Captive portal",
            "Pemeriksaan koneksi internet Android.", "global", "captive_portal_mode",
            listOf("Aktif" to "1", "Nonaktif" to "0"), Risk.HATI_HATI, "1"),
        TweakDefinition(
            "wifi", "Jaringan", "Wi-Fi", "Menyalakan atau mematikan Wi-Fi melalui shell.",
            Risk.HATI_HATI, "cmd wifi status",
            listOf(
                TweakOption("Nyala", "on", "cmd wifi set-wifi-enabled enabled"),
                TweakOption("Mati", "off", "cmd wifi set-wifi-enabled disabled"),
            ),
            "cmd wifi set-wifi-enabled enabled",
            "Sebagian OEM membatasi perintah ini untuk shell.",
        ),
        TweakDefinition(
            "bluetooth", "Jaringan", "Bluetooth", "Menyalakan atau mematikan Bluetooth.",
            Risk.HATI_HATI, "settings get global bluetooth_on",
            listOf(
                TweakOption("Nyala", "on", "cmd bluetooth enable"),
                TweakOption("Mati", "off", "cmd bluetooth disable"),
            ),
            "cmd bluetooth enable",
            "Perintah bluetooth tidak tersedia di semua versi Android/OEM.",
        ),
        TweakDefinition(
            "mobile_data", "Jaringan", "Data seluler", "Mengatur data seluler melalui svc.",
            Risk.HATI_HATI, "settings get global mobile_data",
            listOf(
                TweakOption("Nyala", "on", "svc data enable"),
                TweakOption("Mati", "off", "svc data disable"),
            ),
            "svc data enable",
        ),
        setting("battery_saver", "Baterai", "Hemat baterai",
            "Mode low power Android.", "global", "low_power",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.AMAN, "0"),
        setting("stay_awake", "Baterai", "Layar tetap menyala saat charging",
            "Mengatur stay-on-while-plugged-in.", "global", "stay_on_while_plugged_in",
            listOf("Mati" to "0", "AC" to "1", "USB" to "2", "Semua" to "7"),
            Risk.HATI_HATI, "0"),
        setting("screen_timeout", "Tampilan", "Timeout layar",
            "Waktu sebelum layar mati.", "system", "screen_off_timeout",
            listOf("30 detik" to "30000", "1 menit" to "60000", "2 menit" to "120000",
                "5 menit" to "300000", "10 menit" to "600000"),
            Risk.AMAN, "60000"),
        setting("brightness_mode", "Tampilan", "Kecerahan otomatis",
            "Mode kecerahan layar.", "system", "screen_brightness_mode",
            listOf("Otomatis" to "1", "Manual" to "0"), Risk.AMAN, "1"),
        setting("haptic", "Sentuh", "Getaran sentuh",
            "Umpan balik getaran saat menyentuh UI.", "system", "haptic_feedback_enabled",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.AMAN, "1"),
        setting("touch_sounds", "Audio", "Suara sentuh",
            "Suara klik saat menyentuh UI.", "system", "sound_effects_enabled",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.AMAN, "1"),
        setting("dtmf_tone", "Audio", "Nada tombol telepon",
            "Nada DTMF pada dial pad.", "system", "dtmf_tone",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.AMAN, "1"),
        setting("lock_sound", "Audio", "Suara kunci layar",
            "Suara saat mengunci dan membuka layar.", "system", "lockscreen_sounds_enabled",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.AMAN, "1"),
        setting("adb_enabled", "Database", "USB debugging",
            "Status ADB. Mematikan dapat memutus Shizuku mode ADB.",
            "global", "adb_enabled",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.AHLI, "1"),
        setting("development_settings", "Database", "Opsi pengembang",
            "Status menu Opsi Pengembang.", "global", "development_settings_enabled",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.HATI_HATI, "1"),
        TweakDefinition(
            "thermal_status", "Thermal", "Status thermal",
            "Membaca status thermal Android. Otozuku tidak memaksa batas thermal OEM.",
            Risk.AMAN, "cmd thermalservice get-status",
            listOf(TweakOption("Baca status", "read", "cmd thermalservice get-status")),
            "true", "Kontrol thermal langsung tidak didukung aman melalui shell biasa.",
        ),
        TweakDefinition(
            "performance_snapshot", "Performa", "Snapshot performa",
            "Membaca CPU, memori, dan proses teratas dari shell.",
            Risk.AMAN, "uptime; cat /proc/meminfo | head -5",
            listOf(TweakOption("Baca snapshot", "read",
                "uptime; dumpsys cpuinfo | head -40; cat /proc/meminfo | head -8")),
            "true",
        ),
        TweakDefinition(
            "shell_identity", "Shell", "Identitas shell",
            "Memeriksa UID dan konteks proses Shizuku.",
            Risk.AMAN, "id; getenforce",
            listOf(TweakOption("Periksa", "read", "id; getenforce; uname -a")),
            "true",
        ),
        setting("density", "Tampilan", "Kepadatan layar (DPI)",
            "Mengubah density tampilan. Nilai terlalu ekstrem dapat membuat UI sulit dipakai.",
            "secure", "display_density_forced",
            listOf("Kecil 320" to "320", "Standar 400" to "400", "Besar 480" to "480"),
            Risk.HATI_HATI),
        TweakDefinition("resolution", "Tampilan", "Resolusi layar",
            "Override ukuran layar melalui wm. Reset mengembalikan resolusi fisik.",
            Risk.HATI_HATI, "wm size",
            listOf(
                TweakOption("720p", "720x1280", "wm size 720x1280"),
                TweakOption("1080p", "1080x1920", "wm size 1080x1920"),
                TweakOption("Reset fisik", "reset", "wm size reset"),
            ), "wm size reset", "Sebagian OEM membatasi override resolusi."),
        setting("font_scale", "Tampilan", "Skala font", "Ukuran font sistem.",
            "system", "font_scale",
            listOf("Kecil" to "0.85", "Normal" to "1.0", "Besar" to "1.15", "Sangat besar" to "1.3"),
            Risk.AMAN, "1.0"),
        setting("night_display", "Tampilan", "Mode malam", "Night display Android bila didukung.",
            "secure", "night_display_activated",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.AMAN, "0"),
        setting("show_touches", "Sentuh", "Tampilkan sentuhan", "Indikator visual titik sentuh.",
            "system", "show_touches", listOf("Nyala" to "1", "Mati" to "0"), Risk.AMAN, "0"),
        setting("pointer_location", "Sentuh", "Lokasi pointer", "Overlay koordinat sentuh untuk diagnostik.",
            "system", "pointer_location", listOf("Nyala" to "1", "Mati" to "0"), Risk.HATI_HATI, "0"),
        setting("long_press_timeout", "Sentuh", "Timeout tekan lama", "Durasi sebelum tekan lama dikenali.",
            "secure", "long_press_timeout",
            listOf("Cepat 300ms" to "300", "Normal 500ms" to "500", "Lambat 800ms" to "800"),
            Risk.AMAN, "500"),
        setting("heads_up_notifications", "Notifikasi", "Notifikasi melayang", "Heads-up notification.",
            "global", "heads_up_notifications_enabled",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.AMAN, "1"),
        setting("zen_mode", "Notifikasi", "Mode Jangan Ganggu", "Zen mode Android.",
            "global", "zen_mode",
            listOf("Mati" to "0", "Prioritas" to "1", "Total" to "2", "Alarm saja" to "3"),
            Risk.HATI_HATI, "0"),
        setting("notification_badges", "Notifikasi", "Badge notifikasi", "Badge pada ikon aplikasi.",
            "secure", "notification_badging",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.AMAN, "1"),
        setting("install_unknown", "Keamanan", "Instal aplikasi tidak dikenal global",
            "Status legacy install_non_market_apps. Android modern mengatur per aplikasi.",
            "secure", "install_non_market_apps",
            listOf("Izinkan" to "1", "Blokir" to "0"), Risk.AHLI, "0"),
        setting("location_mode", "Keamanan", "Mode lokasi", "Mode lokasi sistem legacy.",
            "secure", "location_mode",
            listOf("Mati" to "0", "Hemat baterai" to "2", "Akurasi tinggi" to "3"),
            Risk.HATI_HATI, "3"),
        setting("wifi_scan_always", "Jaringan", "Pindai Wi-Fi selalu", "Pemindaian Wi-Fi untuk lokasi.",
            "global", "wifi_scan_always_enabled",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.HATI_HATI, "1"),
        setting("ble_scan_always", "Jaringan", "Pindai Bluetooth selalu", "Pemindaian BLE untuk lokasi.",
            "global", "ble_scan_always_enabled",
            listOf("Nyala" to "1", "Mati" to "0"), Risk.HATI_HATI, "1"),
        setting("data_roaming", "Jaringan", "Roaming data", "Data seluler saat roaming.",
            "global", "data_roaming", listOf("Nyala" to "1", "Mati" to "0"), Risk.HATI_HATI, "0"),
        setting("airplane_mode", "Jaringan", "Mode pesawat", "Memutus radio nirkabel.",
            "global", "airplane_mode_on", listOf("Nyala" to "1", "Mati" to "0"), Risk.HATI_HATI, "0"),
        TweakDefinition("doze", "Baterai", "Doze / Device Idle",
            "Memaksa atau keluar dari idle untuk pengujian. Android dapat menolak.",
            Risk.HATI_HATI, "dumpsys deviceidle get deep",
            listOf(
                TweakOption("Masuk deep idle", "force-idle", "dumpsys deviceidle force-idle"),
                TweakOption("Keluar idle", "unforce", "dumpsys deviceidle unforce"),
                TweakOption("Aktifkan kembali", "enable", "dumpsys deviceidle enable"),
            ), "dumpsys deviceidle unforce; dumpsys deviceidle enable"),
        TweakDefinition("gpu_rendering", "Rendering", "Debug GPU rendering",
            "Properti debug rendering. Sebagian memerlukan restart aplikasi/proses.",
            Risk.HATI_HATI, "getprop debug.hwui.profile",
            listOf(
                TweakOption("Profil visual", "visual_bars", "setprop debug.hwui.profile visual_bars"),
                TweakOption("Mati", "false", "setprop debug.hwui.profile false"),
            ), "setprop debug.hwui.profile false"),
        TweakDefinition("database_maintenance", "Database", "Pemeliharaan database Otozuku",
            "VACUUM dan ANALYZE hanya database milik Otozuku, bukan data aplikasi lain.",
            Risk.AMAN, "ls -lh /data/data/io.github.clovercmd.otozuku/databases 2>/dev/null || true",
            listOf(TweakOption("Baca ukuran", "read", "du -ah /data/data/io.github.clovercmd.otozuku/databases 2>/dev/null || true")),
            "true", "VACUUM dijalankan dari Alat agar memakai koneksi Room yang aman."),
        TweakDefinition("thermal_snapshot", "Thermal", "Snapshot thermal lengkap",
            "Membaca thermal service dan zona suhu yang dapat diakses shell.",
            Risk.AMAN, "cmd thermalservice get-status",
            listOf(TweakOption("Baca lengkap", "read", "cmd thermalservice get-status; dumpsys thermalservice | head -80")),
            "true"),
        TweakDefinition("performance_boost_hint", "Performa", "Prioritas proses foreground",
            "Membaca top app dan oom score. Tidak memaksa governor CPU OEM.",
            Risk.AMAN, "dumpsys activity top | head -40",
            listOf(TweakOption("Baca top app", "read", "dumpsys activity top | head -60; cat /proc/loadavg")),
            "true"),
    )

    fun byId(id: String): TweakDefinition? = tweaks.firstOrNull { it.id == id }

    val profiles: Map<String, Map<String, String>> = mapOf(
        "Gaming" to mapOf(
            "refresh_rate" to "120", "window_animation" to "0.5",
            "transition_animation" to "0.5", "animator_duration" to "0.5",
            "battery_saver" to "0", "screen_timeout" to "300000",
        ),
        "Harian" to mapOf(
            "refresh_rate" to "90", "window_animation" to "1",
            "transition_animation" to "1", "animator_duration" to "1",
            "battery_saver" to "0", "screen_timeout" to "60000",
        ),
        "Hemat Daya" to mapOf(
            "refresh_rate" to "60", "window_animation" to "0.5",
            "transition_animation" to "0.5", "animator_duration" to "0.5",
            "battery_saver" to "1", "screen_timeout" to "30000",
            "haptic" to "0", "touch_sounds" to "0",
        ),
        "Streaming" to mapOf(
            "refresh_rate" to "60", "battery_saver" to "0",
            "screen_timeout" to "600000", "stay_awake" to "7",
        ),
        "Belajar" to mapOf(
            "refresh_rate" to "60", "battery_saver" to "1",
            "screen_timeout" to "120000", "touch_sounds" to "0",
        ),
        "Kamera" to mapOf(
            "refresh_rate" to "60", "battery_saver" to "0",
            "screen_timeout" to "300000", "stay_awake" to "7",
            "heads_up_notifications" to "0",
        ),
        "Tidur" to mapOf(
            "refresh_rate" to "60", "battery_saver" to "1",
            "screen_timeout" to "30000", "haptic" to "0",
            "touch_sounds" to "0", "lock_sound" to "0",
        ),
    )

    fun profileCommands(profile: String): List<Pair<TweakDefinition, TweakOption>> =
        profiles[profile].orEmpty().mapNotNull { (tweakId, value) ->
            val tweak = byId(tweakId) ?: return@mapNotNull null
            val option = tweak.options.firstOrNull { it.value == value }
                ?: return@mapNotNull null
            tweak to option
        }

    fun rollbackCommands(applied: List<TweakDefinition>): List<String> =
        applied.asReversed().map { it.resetCommand }
}

object TerminalSafety {
    private val blocked = listOf(
        Regex("""\brm\s+(-[a-z]*r[a-z]*f|-[a-z]*f[a-z]*r)\s+/(?:\s|$)"""),
        Regex("""\bmkfs\b"""), Regex("""\bdd\s+.*\bof=/dev/"""),
        Regex("""\bchmod\s+-R\s+777\s+/"""), Regex("""\bsetenforce\s+0\b"""),
        Regex("""\breboot\s+(bootloader|recovery)\b"""),
    )
    private val cautionWords = listOf(
        "pm uninstall", "pm clear", "settings put", "svc ", "cmd package",
        "am force-stop", "input ", "screencap", "screenrecord", "logcat -c",
    )

    fun classify(command: String): Risk {
        val normalized = command.trim().lowercase()
        if (blocked.any { it.containsMatchIn(normalized) }) return Risk.AHLI
        if (cautionWords.any { normalized.contains(it) }) return Risk.HATI_HATI
        return Risk.AMAN
    }

    fun blockedReason(command: String): String? {
        val normalized = command.trim().lowercase()
        return if (blocked.any { it.containsMatchIn(normalized) }) {
            "Perintah ini diblokir karena dapat merusak sistem atau memutus akses pemulihan."
        } else null
    }

    val palette: List<Pair<String, String>> = listOf(
        "Identitas shell" to "id; getenforce",
        "Info perangkat" to "getprop ro.product.model; getprop ro.build.version.release; uname -a",
        "Baterai" to "dumpsys battery",
        "Memori" to "cat /proc/meminfo | head -12",
        "Penyimpanan" to "df -h /data /sdcard",
        "Proses teratas" to "top -n 1 -b | head -30",
        "Jaringan" to "ip addr; ip route",
        "Thermal" to "cmd thermalservice get-status",
        "Log error terakhir" to "logcat -d -t 200 *:E",
        "Daftar aplikasi nonaktif" to "pm list packages -d",
    )
}

object AppOpsCatalog {
    val operations: List<Pair<String, String>> = listOf(
        "RUN_IN_BACKGROUND" to "Berjalan di latar",
        "RUN_ANY_IN_BACKGROUND" to "Semua aktivitas latar",
        "START_FOREGROUND" to "Mulai foreground service",
        "POST_NOTIFICATION" to "Notifikasi",
        "CAMERA" to "Kamera",
        "RECORD_AUDIO" to "Mikrofon",
        "FINE_LOCATION" to "Lokasi presisi",
        "COARSE_LOCATION" to "Lokasi perkiraan",
        "READ_EXTERNAL_STORAGE" to "Baca penyimpanan",
        "WRITE_EXTERNAL_STORAGE" to "Tulis penyimpanan",
        "SYSTEM_ALERT_WINDOW" to "Tampil di atas aplikasi lain",
        "REQUEST_INSTALL_PACKAGES" to "Pasang aplikasi lain",
        "SCHEDULE_EXACT_ALARM" to "Alarm tepat waktu",
        "USE_FULL_SCREEN_INTENT" to "Intent layar penuh",
    )

    fun command(packageName: String, operation: String, mode: String): String {
        require(Validation.isValidPackage(packageName)) { "Package tidak valid." }
        require(operations.any { it.first == operation }) { "AppOps tidak dikenal." }
        require(mode in setOf("allow", "ignore", "deny", "default")) { "Mode AppOps tidak valid." }
        return "appops set --uid $packageName $operation $mode"
    }

    fun permissionCommand(packageName: String, permission: String, grant: Boolean): String {
        require(Validation.isValidPackage(packageName)) { "Package tidak valid." }
        require(Regex("^[a-zA-Z][a-zA-Z0-9_.]+$").matches(permission)) {
            "Nama izin tidak valid."
        }
        return "pm ${if (grant) "grant" else "revoke"} $packageName $permission"
    }

    fun dangerousPermissions(permissions: List<String>): List<String> {
        val dangerous = setOf(
            "android.permission.CAMERA", "android.permission.RECORD_AUDIO",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.READ_CONTACTS", "android.permission.READ_SMS",
            "android.permission.SEND_SMS", "android.permission.CALL_PHONE",
            "android.permission.READ_CALL_LOG", "android.permission.BODY_SENSORS",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.QUERY_ALL_PACKAGES",
        )
        return permissions.filter { it in dangerous }
    }
}

object AutomationVariables {
    fun expand(template: String, values: Map<String, String>): String =
        values.entries.fold(template) { text, (key, value) ->
            text.replace("{$key}", value)
        }
}

object HealthScore {
    fun calculate(
        batteryPercent: Int?,
        ramUsedPercent: Int?,
        storageUsedPercent: Int?,
        temperatureCelsius: Double?,
        shizukuActive: Boolean,
    ): Pair<Int, List<String>> {
        var score = 100
        val notes = mutableListOf<String>()
        if (!shizukuActive) {
            score -= 15
            notes += "Shizuku belum aktif, sebagian alat tidak dapat berjalan."
        }
        batteryPercent?.let {
            if (it < 20) { score -= 12; notes += "Baterai rendah ($it%)." }
            else if (it < 40) { score -= 5; notes += "Baterai mulai rendah ($it%)." }
        }
        ramUsedPercent?.let {
            if (it > 90) { score -= 15; notes += "RAM sangat penuh ($it%)." }
            else if (it > 80) { score -= 8; notes += "RAM cukup penuh ($it%)." }
        }
        storageUsedPercent?.let {
            if (it > 92) { score -= 18; notes += "Penyimpanan hampir penuh ($it%)." }
            else if (it > 82) { score -= 9; notes += "Penyimpanan mulai penuh ($it%)." }
        }
        temperatureCelsius?.let {
            if (it >= 45) { score -= 15; notes += "Suhu baterai tinggi (${it}°C)." }
            else if (it >= 40) { score -= 7; notes += "Perangkat terasa hangat (${it}°C)." }
        }
        if (notes.isEmpty()) notes += "Tidak ada masalah besar yang terdeteksi dari data tersedia."
        return score.coerceIn(0, 100) to notes
    }
}

object UltimateJson {
    fun quote(value: String): String = buildString {
        append('"')
        for (c in value) when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
        }
        append('"')
    }
}
