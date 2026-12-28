package io.github.clovercmd.otozuku.v2

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import io.github.clovercmd.otozuku.apps.AppEntry
import io.github.clovercmd.otozuku.apps.AppStatus
import io.github.clovercmd.otozuku.apps.MiniJson
import io.github.clovercmd.otozuku.data.ActionType
import io.github.clovercmd.otozuku.data.Risk
import io.github.clovercmd.otozuku.data.Validation
import io.github.clovercmd.otozuku.shizuku.ShizukuManager
import io.github.clovercmd.otozuku.ultimate.AppOpsCatalog
import io.github.clovercmd.otozuku.ultimate.UltimateJson
import kotlinx.coroutines.delay
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.TimeZone

/**
 * Otozuku v2 device insights: a detailed snapshot, a time-series metric
 * sampler, health recommendations, per-app detail extras (components,
 * permissions, AppOps), and a batch-action planner that previews exactly
 * what App Manager will allow/block before anything runs.
 *
 * Everything here is read-only. Actions still execute through the existing
 * AutomationEngine/AppActions paths with their logging and restore points.
 */

// ---------------------------------------------------------------------------
// Detailed snapshot
// ---------------------------------------------------------------------------

data class DetailedDeviceSnapshot(
    val manufacturer: String,
    val model: String,
    val device: String,
    val product: String,
    val androidVersion: String,
    val sdkInt: Int,
    val securityPatch: String?,
    val buildId: String,
    val fingerprint: String,
    val abis: List<String>,
    val kernel: String,
    val batteryPercent: Int?,
    val batteryStatus: String,
    val charging: Boolean,
    val temperatureCelsius: Double?,
    val voltageMillivolts: Int?,
    val batteryHealth: String,
    val ramTotalBytes: Long,
    val ramAvailableBytes: Long,
    val storageTotalBytes: Long,
    val storageAvailableBytes: Long,
    val uptimeMs: Long,
    val networkType: String,
    val displayWidthPx: Int,
    val displayHeightPx: Int,
    val displayDensityDpi: Int,
    val displayRefreshRateHz: Float?,
    val locale: String,
    val timeZoneId: String,
    val selinux: String,
    val uid: Int,
    val shizukuLabel: String,
) {
    val ramUsedPercent: Int?
        get() = percentUsed(ramTotalBytes, ramAvailableBytes)
    val storageUsedPercent: Int?
        get() = percentUsed(storageTotalBytes, storageAvailableBytes)

    fun toReportText(): String = buildString {
        appendLine("Perangkat: $manufacturer $model ($device)")
        appendLine("Android: $androidVersion (API $sdkInt), patch ${securityPatch ?: "-"}")
        appendLine("Build: $buildId")
        appendLine("ABI: ${abis.joinToString()}")
        appendLine("Kernel: $kernel")
        appendLine(
            "Baterai: ${batteryPercent?.let { "$it%" } ?: "-"} $batteryStatus" +
                (temperatureCelsius?.let { ", ${"%.1f".format(it)}°C" } ?: "") +
                (voltageMillivolts?.let { ", $it mV" } ?: "") +
                ", kesehatan $batteryHealth"
        )
        appendLine(
            "RAM: ${formatBytes(ramTotalBytes - ramAvailableBytes)} / " +
                "${formatBytes(ramTotalBytes)} (${ramUsedPercent ?: "-"}%)"
        )
        appendLine(
            "Penyimpanan: ${formatBytes(storageTotalBytes - storageAvailableBytes)} / " +
                "${formatBytes(storageTotalBytes)} (${storageUsedPercent ?: "-"}%)"
        )
        appendLine("Uptime: ${formatDuration(uptimeMs)}")
        appendLine("Jaringan: $networkType")
        appendLine(
            "Layar: ${displayWidthPx}x$displayHeightPx @${displayDensityDpi}dpi" +
                (displayRefreshRateHz?.let { ", ${"%.0f".format(it)} Hz" } ?: "")
        )
        appendLine("Locale/zona waktu: $locale / $timeZoneId")
        appendLine("SELinux: $selinux, UID aplikasi: $uid")
        appendLine("Shizuku: $shizukuLabel")
    }

    companion object {
        fun percentUsed(total: Long, available: Long): Int? {
            if (total <= 0) return null
            val used = (total - available).coerceIn(0, total)
            return (used * 100 / total).toInt()
        }

        fun formatBytes(bytes: Long): String = when {
            bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
            bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
            bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
            else -> "$bytes B"
        }

        fun formatDuration(ms: Long): String {
            val totalMinutes = ms / 60_000
            val days = totalMinutes / (24 * 60)
            val hours = (totalMinutes % (24 * 60)) / 60
            val minutes = totalMinutes % 60
            return when {
                days > 0 -> "${days} hari ${hours} jam"
                hours > 0 -> "${hours} jam ${minutes} menit"
                else -> "$minutes menit"
            }
        }
    }
}

object DeviceInsightsCollector {

    fun snapshot(context: Context): DetailedDeviceSnapshot {
        val battery = context.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val statusCode = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val tempTenths = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val voltage = battery?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        val healthCode = battery?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1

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
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Terhubung"
        }

        val metrics = context.resources.displayMetrics
        val refreshRate = runCatching {
            if (Build.VERSION.SDK_INT >= 30) context.display?.refreshRate else null
        }.getOrNull()

        ShizukuManager.refresh(context)
        return DetailedDeviceSnapshot(
            manufacturer = Build.MANUFACTURER ?: "?",
            model = Build.MODEL ?: "?",
            device = Build.DEVICE ?: "?",
            product = Build.PRODUCT ?: "?",
            androidVersion = Build.VERSION.RELEASE ?: "?",
            sdkInt = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            buildId = Build.DISPLAY ?: Build.ID ?: "?",
            fingerprint = Build.FINGERPRINT ?: "?",
            abis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
            kernel = System.getProperty("os.version") ?: "?",
            batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else null,
            batteryStatus = batteryStatusLabel(statusCode),
            charging = statusCode == BatteryManager.BATTERY_STATUS_CHARGING ||
                statusCode == BatteryManager.BATTERY_STATUS_FULL,
            temperatureCelsius = if (tempTenths >= 0) tempTenths / 10.0 else null,
            voltageMillivolts = voltage.takeIf { it > 0 },
            batteryHealth = batteryHealthLabel(healthCode),
            ramTotalBytes = memory.totalMem,
            ramAvailableBytes = memory.availMem,
            storageTotalBytes = stat.totalBytes,
            storageAvailableBytes = stat.availableBytes,
            uptimeMs = SystemClock.elapsedRealtime(),
            networkType = network,
            displayWidthPx = metrics.widthPixels,
            displayHeightPx = metrics.heightPixels,
            displayDensityDpi = metrics.densityDpi,
            displayRefreshRateHz = refreshRate,
            locale = Locale.getDefault().toLanguageTag(),
            timeZoneId = TimeZone.getDefault().id,
            selinux = runCatching {
                File("/sys/fs/selinux/enforce").readText().trim()
                    .let { if (it == "1") "Enforcing" else "Permissive" }
            }.getOrDefault("Tidak dapat dibaca"),
            uid = android.os.Process.myUid(),
            shizukuLabel = ShizukuManager.state.value.label,
        )
    }

    fun batteryStatusLabel(code: Int): String = when (code) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "mengisi daya"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "memakai baterai"
        BatteryManager.BATTERY_STATUS_FULL -> "penuh"
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "tidak mengisi daya"
        else -> "status tidak diketahui"
    }

    fun batteryHealthLabel(code: Int): String = when (code) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "baik"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "terlalu panas"
        BatteryManager.BATTERY_HEALTH_DEAD -> "rusak"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "tegangan berlebih"
        BatteryManager.BATTERY_HEALTH_COLD -> "terlalu dingin"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "gagal (tidak spesifik)"
        else -> "tidak diketahui"
    }
}

// ---------------------------------------------------------------------------
// Time-series metrics
// ---------------------------------------------------------------------------

data class MetricSample(
    val atMs: Long,
    val batteryPercent: Int?,
    val temperatureCelsius: Double?,
    val ramUsedPercent: Int?,
    val storageUsedPercent: Int?,
    val charging: Boolean,
) {
    fun toJsonLine(): String =
        "{\"atMs\":$atMs,\"battery\":${batteryPercent ?: "null"}," +
            "\"temp\":${temperatureCelsius ?: "null"}," +
            "\"ram\":${ramUsedPercent ?: "null"}," +
            "\"storage\":${storageUsedPercent ?: "null"}," +
            "\"charging\":$charging}"

    companion object {
        fun parse(line: String): MetricSample? {
            val root = runCatching { MiniJson.parse(line.trim()) as? Map<*, *> }.getOrNull()
                ?: return null
            val atMs = (root["atMs"] as? Number)?.toLong() ?: return null
            return MetricSample(
                atMs = atMs,
                batteryPercent = (root["battery"] as? Number)?.toInt(),
                temperatureCelsius = (root["temp"] as? Number)?.toDouble(),
                ramUsedPercent = (root["ram"] as? Number)?.toInt(),
                storageUsedPercent = (root["storage"] as? Number)?.toInt(),
                charging = root["charging"] as? Boolean ?: false,
            )
        }
    }
}

/** Bounded in-memory time series with simple trend statistics. Pure. */
class MetricSeries(private val capacity: Int = DEFAULT_CAPACITY) {
    private val samples = ArrayDeque<MetricSample>()

    @Synchronized
    fun add(sample: MetricSample) {
        samples.addLast(sample)
        while (samples.size > capacity.coerceAtLeast(1)) samples.removeFirst()
    }

    @Synchronized
    fun addAll(values: Collection<MetricSample>) = values.forEach { add(it) }

    @Synchronized
    fun samples(): List<MetricSample> = samples.toList()

    @Synchronized
    fun latest(): MetricSample? = samples.lastOrNull()

    @Synchronized
    fun clear() = samples.clear()

    val size: Int @Synchronized get() = samples.size

    /**
     * Average battery drain in percent/hour over non-charging samples.
     * Null when there is not enough span/data to say anything honest.
     */
    fun batteryDrainPerHour(): Double? {
        val usable = samples().filter { !it.charging && it.batteryPercent != null }
        if (usable.size < 2) return null
        val first = usable.first()
        val last = usable.last()
        val hours = (last.atMs - first.atMs) / 3_600_000.0
        if (hours < 0.05) return null // under ~3 minutes: too noisy
        val drop = (first.batteryPercent!! - last.batteryPercent!!).toDouble()
        return drop / hours
    }

    fun temperatureStats(): Triple<Double, Double, Double>? {
        val temps = samples().mapNotNull { it.temperatureCelsius }
        if (temps.isEmpty()) return null
        return Triple(temps.min(), temps.average(), temps.max())
    }

    fun ramUsedAverage(): Double? {
        val values = samples().mapNotNull { it.ramUsedPercent }
        return if (values.isEmpty()) null else values.average()
    }

    companion object {
        /** ~24h at one sample per 5 minutes. */
        const val DEFAULT_CAPACITY = 288
    }
}

object MetricSampler {
    fun sampleNow(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
    ): MetricSample {
        val snapshot = DeviceInsightsCollector.snapshot(context)
        return MetricSample(
            atMs = nowMs,
            batteryPercent = snapshot.batteryPercent,
            temperatureCelsius = snapshot.temperatureCelsius,
            ramUsedPercent = snapshot.ramUsedPercent,
            storageUsedPercent = snapshot.storageUsedPercent,
            charging = snapshot.charging,
        )
    }

    /**
     * Collects [count] samples spaced [intervalMs] apart. The caller owns
     * the coroutine scope; cancelling it stops sampling. For long-running
     * background sampling the UI should schedule WorkManager instead.
     */
    suspend fun collect(
        context: Context,
        count: Int,
        intervalMs: Long,
        onSample: (MetricSample) -> Unit = {},
    ): List<MetricSample> {
        val result = mutableListOf<MetricSample>()
        repeat(count.coerceIn(1, 10_000)) { index ->
            if (index > 0) delay(intervalMs.coerceIn(100, 3_600_000))
            val sample = sampleNow(context)
            result += sample
            onSample(sample)
        }
        return result
    }
}

class MetricSeriesStore(private val file: File) {

    @Synchronized
    fun append(sample: MetricSample) {
        file.parentFile?.mkdirs()
        file.appendText(sample.toJsonLine() + "\n")
        prune()
    }

    @Synchronized
    fun load(limit: Int = MetricSeries.DEFAULT_CAPACITY): List<MetricSample> {
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines().mapNotNull { MetricSample.parse(it) }
                .sortedBy { it.atMs }
                .takeLast(limit.coerceAtLeast(0))
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun clear() {
        runCatching { file.delete() }
    }

    private fun prune() {
        if (!file.isFile || file.length() < 512 * 1024) return
        val kept = load(MetricSeries.DEFAULT_CAPACITY)
        file.writeText(
            kept.joinToString("\n", postfix = if (kept.isEmpty()) "" else "\n") {
                it.toJsonLine()
            }
        )
    }

    companion object {
        fun forContext(context: Context): MetricSeriesStore =
            MetricSeriesStore(File(File(context.filesDir, "v2"), "metrics.jsonl"))
    }
}

// ---------------------------------------------------------------------------
// Health recommendations
// ---------------------------------------------------------------------------

enum class RecommendationPriority(val label: String) {
    INFO("Info"),
    SUGGESTED("Disarankan"),
    IMPORTANT("Penting"),
    URGENT("Segera"),
}

data class HealthRecommendation(
    val id: String,
    val priority: RecommendationPriority,
    val title: String,
    val detail: String,
    val actionHint: String,
)

object HealthAdvisor {

    /** Pure rule set over the latest values (+ optional drain trend). */
    fun recommend(
        batteryPercent: Int?,
        temperatureCelsius: Double?,
        ramUsedPercent: Int?,
        storageUsedPercent: Int?,
        charging: Boolean,
        shizukuActive: Boolean,
        batteryDrainPerHour: Double? = null,
    ): List<HealthRecommendation> {
        val result = mutableListOf<HealthRecommendation>()

        if (!shizukuActive) {
            result += HealthRecommendation(
                id = "shizuku_inactive",
                priority = RecommendationPriority.SUGGESTED,
                title = "Shizuku belum aktif",
                detail = "Alat istimewa (bekukan aplikasi, tweak, terminal) " +
                    "tidak dapat berjalan.",
                actionHint = "Jalankan Shizuku lalu berikan izin untuk Otozuku.",
            )
        }
        temperatureCelsius?.let { temp ->
            when {
                temp >= 45 -> result += HealthRecommendation(
                    id = "temp_critical",
                    priority = RecommendationPriority.URGENT,
                    title = "Suhu baterai tinggi (${"%.0f".format(temp)}°C)",
                    detail = "Suhu di atas 45°C mempercepat degradasi baterai " +
                        "dan dapat memicu throttling.",
                    actionHint = "Hentikan aplikasi berat/charging cepat, " +
                        "lepaskan casing, dan biarkan perangkat dingin.",
                )
                temp >= 40 -> result += HealthRecommendation(
                    id = "temp_warm",
                    priority = RecommendationPriority.IMPORTANT,
                    title = "Perangkat hangat (${"%.0f".format(temp)}°C)",
                    detail = "Suhu mulai tinggi untuk pemakaian normal.",
                    actionHint = "Periksa aplikasi latar dan kurangi kecerahan/refresh rate.",
                )
                else -> Unit
            }
        }
        batteryPercent?.let { battery ->
            if (battery < 15 && !charging) {
                result += HealthRecommendation(
                    id = "battery_low",
                    priority = RecommendationPriority.IMPORTANT,
                    title = "Baterai rendah ($battery%)",
                    detail = "Di bawah 15% perangkat dapat membatasi performa.",
                    actionHint = "Isi daya atau aktifkan profil Hemat Daya di Labs.",
                )
            }
        }
        batteryDrainPerHour?.let { drain ->
            if (drain >= 15.0) {
                result += HealthRecommendation(
                    id = "battery_drain",
                    priority = RecommendationPriority.IMPORTANT,
                    title = "Baterai boros (${"%.0f".format(drain)}%/jam)",
                    detail = "Laju penurunan dari sampel terakhir tergolong tinggi.",
                    actionHint = "Periksa aplikasi latar, bekukan yang tidak dipakai, " +
                        "atau turunkan refresh rate.",
                )
            }
        }
        ramUsedPercent?.let { ram ->
            when {
                ram > 92 -> result += HealthRecommendation(
                    id = "ram_critical",
                    priority = RecommendationPriority.IMPORTANT,
                    title = "RAM sangat penuh ($ram%)",
                    detail = "Android akan sering menutup aplikasi latar (reload).",
                    actionHint = "Tutup/bekukan aplikasi berat yang tidak dipakai.",
                )
                ram > 85 -> result += HealthRecommendation(
                    id = "ram_high",
                    priority = RecommendationPriority.SUGGESTED,
                    title = "RAM cukup penuh ($ram%)",
                    detail = "Masih wajar di Android modern, tetapi reload mulai terasa.",
                    actionHint = "Pertimbangkan membekukan aplikasi jarang dipakai.",
                )
                else -> Unit
            }
        }
        storageUsedPercent?.let { storage ->
            when {
                storage > 95 -> result += HealthRecommendation(
                    id = "storage_critical",
                    priority = RecommendationPriority.URGENT,
                    title = "Penyimpanan hampir habis ($storage%)",
                    detail = "Update sistem dan aplikasi dapat gagal; performa turun.",
                    actionHint = "Hapus cache aplikasi besar dan file unduhan lama.",
                )
                storage > 88 -> result += HealthRecommendation(
                    id = "storage_high",
                    priority = RecommendationPriority.IMPORTANT,
                    title = "Penyimpanan mulai penuh ($storage%)",
                    detail = "Sisakan ruang untuk cache dan update.",
                    actionHint = "Urutkan aplikasi berdasarkan ukuran di App Manager.",
                )
                storage > 80 -> result += HealthRecommendation(
                    id = "storage_watch",
                    priority = RecommendationPriority.SUGGESTED,
                    title = "Penyimpanan terpakai $storage%",
                    detail = "Belum kritis, tetapi layak dibersihkan berkala.",
                    actionHint = "Hapus cache aplikasi yang jarang dibuka.",
                )
                else -> Unit
            }
        }
        if (result.isEmpty()) {
            result += HealthRecommendation(
                id = "all_good",
                priority = RecommendationPriority.INFO,
                title = "Tidak ada masalah besar terdeteksi",
                detail = "Dari data yang tersedia, baterai, suhu, RAM, dan " +
                    "penyimpanan berada di rentang wajar.",
                actionHint = "Tidak ada tindakan yang diperlukan.",
            )
        }
        return result.sortedByDescending { it.priority.ordinal }
    }

    fun recommend(
        snapshot: DetailedDeviceSnapshot,
        series: MetricSeries? = null,
    ): List<HealthRecommendation> = recommend(
        batteryPercent = snapshot.batteryPercent,
        temperatureCelsius = snapshot.temperatureCelsius,
        ramUsedPercent = snapshot.ramUsedPercent,
        storageUsedPercent = snapshot.storageUsedPercent,
        charging = snapshot.charging,
        shizukuActive = ShizukuManager.isActive(),
        batteryDrainPerHour = series?.batteryDrainPerHour(),
    )
}

// ---------------------------------------------------------------------------
// App detail extras, permissions, AppOps
// ---------------------------------------------------------------------------

enum class ComponentKind(val label: String) {
    ACTIVITY("Activity"),
    SERVICE("Service"),
    RECEIVER("Receiver"),
    PROVIDER("Provider"),
}

data class AppComponentInfo(
    val name: String,
    val exported: Boolean,
    val enabled: Boolean,
    val permission: String? = null,
)

data class PermissionState(
    val name: String,
    val granted: Boolean,
    val dangerous: Boolean,
) {
    val shortName: String get() = name.substringAfterLast('.')
}

data class AppDetailExtras(
    val packageName: String,
    val uid: Int,
    val dataDir: String?,
    val sourceDir: String?,
    val splitApkDirs: List<String>,
    val nativeLibraryDir: String?,
    val processName: String?,
    val taskAffinity: String?,
    val launchable: Boolean,
    val debuggable: Boolean,
    val testOnly: Boolean,
    val allowBackup: Boolean,
    val usesCleartextTraffic: Boolean,
    val permissions: List<PermissionState>,
    val components: Map<ComponentKind, List<AppComponentInfo>>,
    val signingCertificateSha256: List<String>,
    val installerPackage: String?,
    val originatingPackage: String?,
) {
    val exportedComponents: List<AppComponentInfo>
        get() = components.values.flatten().filter { it.exported }
    val grantedDangerousPermissions: List<PermissionState>
        get() = permissions.filter { it.granted && it.dangerous }
}

object PermissionInsights {
    /** Pure classification from PackageInfo requested-permission arrays. */
    fun classify(
        requested: List<String>,
        grantedFlags: List<Int>?,
    ): List<PermissionState> {
        val dangerous = AppOpsCatalog.dangerousPermissions(requested).toSet()
        return requested.mapIndexed { index, name ->
            val granted = grantedFlags?.getOrNull(index)
                ?.let { it and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }
                ?: false
            PermissionState(name, granted, name in dangerous)
        }.sortedWith(
            compareByDescending<PermissionState> { it.dangerous && it.granted }
                .thenBy { it.name }
        )
    }

    fun summarize(permissions: List<PermissionState>): String {
        val granted = permissions.count { it.granted }
        val dangerousGranted = permissions.count { it.granted && it.dangerous }
        return "$granted/${permissions.size} izin diberikan, " +
            "$dangerousGranted izin sensitif aktif."
    }
}

object AppDetailCollector {

    /** Blocking; call from Dispatchers.IO. Null when the package is unknown. */
    fun collect(context: Context, packageName: String): AppDetailExtras? {
        if (!Validation.isValidPackage(packageName)) return null
        val pm = context.packageManager
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES or
            PackageManager.MATCH_UNINSTALLED_PACKAGES
        @Suppress("DEPRECATION")
        val info = runCatching { pm.getPackageInfo(packageName, flags) }.getOrNull()
            ?: return null
        val appInfo = info.applicationInfo ?: return null

        fun components(
            kind: ComponentKind,
        ): List<AppComponentInfo> = when (kind) {
            ComponentKind.ACTIVITY -> info.activities.orEmpty().map {
                AppComponentInfo(it.name, it.exported, it.enabled, it.permission)
            }
            ComponentKind.SERVICE -> info.services.orEmpty().map {
                AppComponentInfo(it.name, it.exported, it.enabled, it.permission)
            }
            ComponentKind.RECEIVER -> info.receivers.orEmpty().map {
                AppComponentInfo(it.name, it.exported, it.enabled, it.permission)
            }
            ComponentKind.PROVIDER -> info.providers.orEmpty().map {
                AppComponentInfo(
                    it.name, it.exported, it.enabled,
                    it.readPermission ?: it.writePermission,
                )
            }
        }

        val signatures = runCatching {
            info.signingInfo?.apkContentsSigners.orEmpty().map { signature ->
                MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                    .joinToString(":") { "%02X".format(it) }
            }
        }.getOrDefault(emptyList())

        val installSource = runCatching { pm.getInstallSourceInfo(packageName) }.getOrNull()

        return AppDetailExtras(
            packageName = packageName,
            uid = appInfo.uid,
            dataDir = appInfo.dataDir,
            sourceDir = appInfo.sourceDir,
            splitApkDirs = appInfo.splitSourceDirs?.toList().orEmpty(),
            nativeLibraryDir = appInfo.nativeLibraryDir,
            processName = appInfo.processName,
            taskAffinity = appInfo.taskAffinity,
            launchable = pm.getLaunchIntentForPackage(packageName) != null,
            debuggable = appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            testOnly = appInfo.flags and ApplicationInfo.FLAG_TEST_ONLY != 0,
            allowBackup = appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0,
            usesCleartextTraffic =
                appInfo.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC != 0,
            permissions = PermissionInsights.classify(
                requested = info.requestedPermissions?.toList().orEmpty(),
                grantedFlags = info.requestedPermissionsFlags?.toList(),
            ),
            components = ComponentKind.entries.associateWith { components(it) },
            signingCertificateSha256 = signatures,
            installerPackage = installSource?.installingPackageName,
            originatingPackage = installSource?.originatingPackageName,
        )
    }
}

data class AppOpState(
    val operation: String,
    val mode: String,
    val uidMode: Boolean = false,
    val detail: String = "",
)

object AppOpsParser {
    private val lineRegex = Regex("^\\s*(Uid mode:\\s*)?([A-Z][A-Z0-9_]+):\\s*(\\w+)(.*)$")

    /**
     * Parses `appops get <package>` output, e.g.
     * ```
     * CAMERA: ignore; time=+2h ago
     * Uid mode: RUN_IN_BACKGROUND: ignore
     * ```
     * Pure and tolerant of unknown lines.
     */
    fun parse(output: String): List<AppOpState> =
        output.lineSequence().mapNotNull { line ->
            val match = lineRegex.matchEntire(line) ?: return@mapNotNull null
            AppOpState(
                operation = match.groupValues[2],
                mode = match.groupValues[3].lowercase(),
                uidMode = match.groupValues[1].isNotBlank(),
                detail = match.groupValues[4].trim().removePrefix(";").trim(),
            )
        }.toList()

    /** Reads AppOps through Shizuku; honest error when Shizuku is inactive. */
    suspend fun fetch(context: Context, packageName: String): Result<List<AppOpState>> {
        if (!Validation.isValidPackage(packageName)) {
            return Result.failure(IllegalArgumentException("Package tidak valid."))
        }
        if (!ShizukuManager.isActive()) {
            return Result.failure(
                IllegalStateException(
                    "AppOps butuh Shizuku aktif (${ShizukuManager.state.value.label})."
                )
            )
        }
        val result = ShizukuManager.execute(context, "appops get $packageName")
        return if (result.success || result.output.isNotBlank()) {
            Result.success(parse(result.output))
        } else {
            Result.failure(
                IllegalStateException(
                    result.output.ifBlank { "appops get gagal (exit ${result.exitCode})." }
                )
            )
        }
    }

    /** Command to change one AppOp (validated by [AppOpsCatalog]). */
    fun setCommand(packageName: String, operation: String, mode: String): String =
        AppOpsCatalog.command(packageName, operation, mode)
}

// ---------------------------------------------------------------------------
// Batch action planner
// ---------------------------------------------------------------------------

data class BatchPlanItem(
    val app: AppEntry,
    val action: ActionType,
    val allowed: Boolean,
    val reason: String,
    val risk: Risk,
    val reversible: Boolean,
)

data class BatchPlan(
    val action: ActionType,
    val items: List<BatchPlanItem>,
) {
    val allowedItems: List<BatchPlanItem> get() = items.filter { it.allowed }
    val blockedItems: List<BatchPlanItem> get() = items.filter { !it.allowed }
    val requiresConfirmation: Boolean
        get() = allowedItems.any { it.risk != Risk.AMAN }
    val createsRestorePoint: Boolean
        get() = allowedItems.isNotEmpty() &&
            action in setOf(ActionType.FREEZE_APP, ActionType.UNINSTALL_USER)
    val irreversibleCount: Int get() = allowedItems.count { !it.reversible }

    fun summary(): String = buildString {
        append("${action.label}: ${allowedItems.size} dapat dijalankan")
        if (blockedItems.isNotEmpty()) append(", ${blockedItems.size} diblokir/dilewati")
        append(".")
        if (createsRestorePoint) append(" Restore point dibuat otomatis.")
        if (irreversibleCount > 0) {
            append(" $irreversibleCount aksi tidak dapat dibatalkan otomatis.")
        }
    }
}

/**
 * Previews a batch exactly the way AppActions will treat it: protected and
 * default-role packages are blocked for freeze/uninstall/clear-data, and
 * no-op state transitions are skipped with a reason. Pure.
 */
object BatchActionPlanner {

    private val guardedActions = setOf(
        ActionType.FREEZE_APP, ActionType.UNINSTALL_USER, ActionType.CLEAR_DATA,
    )

    fun isReversible(action: ActionType): Boolean = when (action) {
        ActionType.FREEZE_APP, ActionType.UNFREEZE_APP,
        ActionType.UNINSTALL_USER, ActionType.RESTORE_APP -> true
        else -> false
    }

    fun plan(
        apps: List<AppEntry>,
        action: ActionType,
        dynamicProtected: Map<String, String> = emptyMap(),
    ): BatchPlan {
        val items = apps.map { app ->
            val blocker = blockerFor(app, action, dynamicProtected)
            BatchPlanItem(
                app = app,
                action = action,
                allowed = blocker == null,
                reason = blocker ?: allowedReason(app, action),
                risk = action.risk,
                reversible = isReversible(action),
            )
        }
        return BatchPlan(action, items)
    }

    private fun blockerFor(
        app: AppEntry,
        action: ActionType,
        dynamicProtected: Map<String, String>,
    ): String? {
        if (action in guardedActions) {
            if (app.protected) {
                return "Dilindungi: ${app.riskReason}"
            }
            dynamicProtected[app.packageName]?.let { role ->
                return "Sedang menjadi $role bawaan; diblokir untuk keamanan."
            }
            if (Validation.isProtected(app.packageName)) {
                return "Komponen sistem kritis; diblokir Otozuku."
            }
        }
        return when (action) {
            ActionType.FREEZE_APP -> when (app.status) {
                AppStatus.DISABLED, AppStatus.SUSPENDED ->
                    "Sudah nonaktif; tidak perlu dibekukan lagi."
                AppStatus.UNINSTALLED_USER ->
                    "Sudah ter-uninstall untuk user ini."
                AppStatus.ENABLED -> null
            }
            ActionType.UNFREEZE_APP ->
                if (app.status == AppStatus.ENABLED) "Sudah aktif." else null
            ActionType.UNINSTALL_USER ->
                if (app.status == AppStatus.UNINSTALLED_USER) {
                    "Sudah ter-uninstall untuk user ini."
                } else {
                    null
                }
            ActionType.RESTORE_APP ->
                if (app.status != AppStatus.UNINSTALLED_USER) {
                    "Aplikasi masih terpasang untuk user ini."
                } else {
                    null
                }
            ActionType.FORCE_STOP, ActionType.CLEAR_CACHE, ActionType.CLEAR_DATA ->
                if (app.status == AppStatus.UNINSTALLED_USER) {
                    "Aplikasi tidak terpasang untuk user ini."
                } else {
                    null
                }
            else -> "Aksi ${action.label} bukan aksi batch App Manager."
        }
    }

    private fun allowedReason(app: AppEntry, action: ActionType): String = when (action) {
        ActionType.FREEZE_APP ->
            "Akan dibekukan (pm disable-user). Dapat diaktifkan kembali."
        ActionType.UNFREEZE_APP -> "Akan diaktifkan kembali (pm enable)."
        ActionType.UNINSTALL_USER ->
            "Akan di-uninstall untuk user ini; dapat dipulihkan dari restore point."
        ActionType.RESTORE_APP -> "Akan dipasang kembali (install-existing)."
        ActionType.FORCE_STOP -> "Proses aplikasi akan dihentikan paksa."
        ActionType.CLEAR_CACHE ->
            "Cache (${DetailedDeviceSnapshot.formatBytes(app.cacheSize ?: 0)}) akan dihapus."
        ActionType.CLEAR_DATA ->
            "Seluruh data aplikasi akan dihapus permanen."
        else -> "Siap dijalankan."
    }

    /** JSON preview for sharing/logging a plan before execution. */
    fun planToJson(plan: BatchPlan): String {
        val items = plan.items.joinToString(",\n") { item ->
            "{\"package\":${UltimateJson.quote(item.app.packageName)}," +
                "\"label\":${UltimateJson.quote(item.app.label)}," +
                "\"allowed\":${item.allowed}," +
                "\"reason\":${UltimateJson.quote(item.reason)}," +
                "\"reversible\":${item.reversible}}"
        }
        return "{\"action\":${UltimateJson.quote(plan.action.name)}," +
            "\"summary\":${UltimateJson.quote(plan.summary())}," +
            "\"items\":[\n$items\n]}"
    }
}
