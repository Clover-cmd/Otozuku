package io.github.clovercmd.otozuku.v2

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import io.github.clovercmd.otozuku.shizuku.ShellResult
import io.github.clovercmd.otozuku.shizuku.ShizukuManager
import io.github.clovercmd.otozuku.shizuku.ShizukuState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Otozuku v2 access layer: onboarding state, Shizuku diagnosis, Wireless
 * Debugging detection + mDNS discovery, read-only root detection, and the
 * transport abstraction the UI can sit on.
 *
 * Honest limits (no fake buttons):
 * - Shizuku runs privileged shell commands through the existing
 *   [ShizukuManager].
 * - Wireless ADB endpoints are *discovered* here (mDNS) and the pairing
 *   code can be collected through a notification. The ADB TLS pairing /
 *   connect protocol itself lives in [AdbWirelessManager] (Kadb-backed);
 *   [WirelessAdbTransport] delegates to it and only executes after a real
 *   TLS connection is active, failing loudly otherwise.
 * - Root is only *detected* read-only. Otozuku never executes `su` here.
 */

// ---------------------------------------------------------------------------
// Access methods & capabilities
// ---------------------------------------------------------------------------

enum class AccessCapability(val label: String) {
    SHELL("Shell istimewa"),
    APP_MANAGE("Kelola aplikasi lain"),
    SETTINGS_WRITE("Tulis pengaturan sistem"),
    INPUT("Injeksi input"),
    SCREEN_CAPTURE("Tangkap layar"),
    PRIVILEGED_FILES("File di luar sandbox"),
}

enum class AccessMethod(
    val label: String,
    val description: String,
    val capabilities: Set<AccessCapability>,
    /** True only when this build can really execute privileged commands. */
    val canExecuteShell: Boolean,
) {
    NONE(
        "Belum dipilih",
        "Pilih cara akses untuk membuka alat istimewa.",
        emptySet(),
        false,
    ),
    LIMITED(
        "Mode terbatas",
        "Tanpa akses istimewa. Hanya info perangkat, katalog, dan alat " +
            "yang tidak butuh shell.",
        emptySet(),
        false,
    ),
    SHIZUKU_ADB(
        "Shizuku (ADB/shell)",
        "Shizuku berjalan sebagai shell (UID 2000). Cara utama Otozuku.",
        setOf(
            AccessCapability.SHELL, AccessCapability.APP_MANAGE,
            AccessCapability.SETTINGS_WRITE, AccessCapability.INPUT,
            AccessCapability.SCREEN_CAPTURE,
        ),
        true,
    ),
    SHIZUKU_ROOT(
        "Shizuku (root)",
        "Shizuku berjalan sebagai root (UID 0). Paling lengkap.",
        AccessCapability.entries.toSet(),
        true,
    ),
    WIRELESS_ADB(
        "Wireless Debugging (ADB Wi-Fi)",
        "Pairing dan koneksi ADB TLS langsung dari perangkat ini " +
            "(tanpa PC), lalu shell sebagai UID 2000.",
        setOf(
            AccessCapability.SHELL, AccessCapability.APP_MANAGE,
            AccessCapability.SETTINGS_WRITE, AccessCapability.INPUT,
            AccessCapability.SCREEN_CAPTURE,
        ),
        true,
    ),
    ROOT(
        "Root terdeteksi",
        "Indikasi root ditemukan (deteksi baca-saja). Otozuku tidak " +
            "menjalankan su; gunakan Shizuku mode root untuk eksekusi.",
        AccessCapability.entries.toSet(),
        false,
    ),
}

// ---------------------------------------------------------------------------
// Onboarding state
// ---------------------------------------------------------------------------

enum class OnboardingStep(val label: String, val hint: String) {
    WELCOME("Selamat datang", "Kenali kemampuan dan batas Otozuku."),
    CHOOSE_METHOD("Pilih cara akses", "Shizuku, Wireless Debugging, root, atau terbatas."),
    INSTALL_SHIZUKU("Pasang Shizuku", "Shizuku adalah jembatan akses istimewa utama."),
    START_SHIZUKU("Jalankan Shizuku", "Mulai Shizuku lewat Wireless Debugging atau root."),
    GRANT_PERMISSION("Berikan izin", "Setujui permintaan izin Shizuku untuk Otozuku."),
    VERIFY_ACCESS("Verifikasi akses", "Periksa UID shell dan jalankan perintah uji aman."),
    DONE("Selesai", "Akses siap dipakai."),
}

data class OnboardingState(
    val method: AccessMethod = AccessMethod.NONE,
    val completedSteps: Set<OnboardingStep> = emptySet(),
    val skipped: Boolean = false,
    val completedAtMs: Long? = null,
    val version: Int = CURRENT_VERSION,
) {
    val isComplete: Boolean
        get() = skipped || OnboardingStep.DONE in completedSteps

    /** 0..100, based on the steps relevant to the chosen method. */
    fun progressPercent(): Int {
        val relevant = relevantSteps(method)
        if (relevant.isEmpty()) return 0
        val done = relevant.count { it in completedSteps }
        return (done * 100 / relevant.size).coerceIn(0, 100)
    }

    fun nextStep(): OnboardingStep? =
        relevantSteps(method).firstOrNull { it !in completedSteps }

    fun withStep(step: OnboardingStep, nowMs: Long = System.currentTimeMillis()): OnboardingState {
        val next = completedSteps + step
        return copy(
            completedSteps = next,
            completedAtMs = if (step == OnboardingStep.DONE) nowMs else completedAtMs,
        )
    }

    companion object {
        const val CURRENT_VERSION = 2

        fun relevantSteps(method: AccessMethod): List<OnboardingStep> = when (method) {
            AccessMethod.NONE -> listOf(OnboardingStep.WELCOME, OnboardingStep.CHOOSE_METHOD)
            AccessMethod.LIMITED -> listOf(
                OnboardingStep.WELCOME, OnboardingStep.CHOOSE_METHOD, OnboardingStep.DONE,
            )
            AccessMethod.SHIZUKU_ADB, AccessMethod.SHIZUKU_ROOT -> OnboardingStep.entries
            AccessMethod.WIRELESS_ADB, AccessMethod.ROOT -> listOf(
                OnboardingStep.WELCOME, OnboardingStep.CHOOSE_METHOD,
                OnboardingStep.VERIFY_ACCESS, OnboardingStep.DONE,
            )
        }
    }
}

object OnboardingStore {
    private const val PREFS = "otozuku_v2_onboarding"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): OnboardingState {
        val p = prefs(context)
        val method = runCatching {
            AccessMethod.valueOf(p.getString("method", AccessMethod.NONE.name)!!)
        }.getOrDefault(AccessMethod.NONE)
        val steps = p.getStringSet("steps", emptySet()).orEmpty().mapNotNull {
            runCatching { OnboardingStep.valueOf(it) }.getOrNull()
        }.toSet()
        val completedAt = p.getLong("completed_at", -1L).takeIf { it >= 0 }
        return OnboardingState(
            method = method,
            completedSteps = steps,
            skipped = p.getBoolean("skipped", false),
            completedAtMs = completedAt,
            version = p.getInt("version", OnboardingState.CURRENT_VERSION),
        )
    }

    fun save(context: Context, state: OnboardingState) {
        prefs(context).edit()
            .putString("method", state.method.name)
            .putStringSet("steps", state.completedSteps.map { it.name }.toSet())
            .putBoolean("skipped", state.skipped)
            .putLong("completed_at", state.completedAtMs ?: -1L)
            .putInt("version", state.version)
            .apply()
    }

    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /**
     * Suggests the next onboarding step from live diagnosis, so the UI does
     * not ask the user to redo steps that are already satisfied.
     */
    fun suggestedStep(
        state: OnboardingState,
        diagnosis: ShizukuDiagnosis,
    ): OnboardingStep? {
        if (state.isComplete) return null
        if (state.method == AccessMethod.NONE) {
            return if (OnboardingStep.WELCOME in state.completedSteps) {
                OnboardingStep.CHOOSE_METHOD
            } else {
                OnboardingStep.WELCOME
            }
        }
        if (state.method != AccessMethod.SHIZUKU_ADB &&
            state.method != AccessMethod.SHIZUKU_ROOT
        ) {
            return state.nextStep()
        }
        return when (diagnosis.state) {
            ShizukuState.NOT_INSTALLED -> OnboardingStep.INSTALL_SHIZUKU
            ShizukuState.NOT_RUNNING -> OnboardingStep.START_SHIZUKU
            ShizukuState.NOT_GRANTED -> OnboardingStep.GRANT_PERMISSION
            ShizukuState.ACTIVE_ADB, ShizukuState.ACTIVE_ROOT ->
                if (OnboardingStep.VERIFY_ACCESS in state.completedSteps) {
                    OnboardingStep.DONE
                } else {
                    OnboardingStep.VERIFY_ACCESS
                }
        }
    }
}

// ---------------------------------------------------------------------------
// Shizuku diagnosis
// ---------------------------------------------------------------------------

enum class DiagnosisSeverity { INFO, WARNING, BLOCKER }

data class DiagnosisIssue(
    val code: String,
    val severity: DiagnosisSeverity,
    val title: String,
    val detail: String,
    val fixHint: String,
)

data class ShizukuDiagnosis(
    val state: ShizukuState,
    val installed: Boolean,
    val versionName: String?,
    val binderAlive: Boolean,
    val permissionGranted: Boolean,
    val uid: Int?,
    val preV11: Boolean,
    val issues: List<DiagnosisIssue>,
    val nextAction: String,
) {
    val isActive: Boolean
        get() = state == ShizukuState.ACTIVE_ADB || state == ShizukuState.ACTIVE_ROOT

    val suggestedMethod: AccessMethod
        get() = when (state) {
            ShizukuState.ACTIVE_ROOT -> AccessMethod.SHIZUKU_ROOT
            ShizukuState.ACTIVE_ADB -> AccessMethod.SHIZUKU_ADB
            else -> AccessMethod.NONE
        }
}

object ShizukuDiagnoser {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    fun diagnose(context: Context): ShizukuDiagnosis {
        ShizukuManager.refresh(context)
        val state = ShizukuManager.state.value
        val versionName = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0).versionName
        }.getOrNull()
        val installed = versionName != null || state != ShizukuState.NOT_INSTALLED
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val preV11 = binderAlive && runCatching { Shizuku.isPreV11() }.getOrDefault(false)
        val granted = binderAlive && !preV11 && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val uid = if (binderAlive && granted) {
            runCatching { Shizuku.getUid() }.getOrNull()
        } else {
            null
        }
        val issues = evaluate(installed, binderAlive, granted, uid, preV11)
        return ShizukuDiagnosis(
            state = state,
            installed = installed,
            versionName = versionName,
            binderAlive = binderAlive,
            permissionGranted = granted,
            uid = uid,
            preV11 = preV11,
            issues = issues,
            nextAction = nextActionFor(state),
        )
    }

    /** Pure evaluation so the diagnosis logic is unit-testable. */
    fun evaluate(
        installed: Boolean,
        binderAlive: Boolean,
        permissionGranted: Boolean,
        uid: Int?,
        preV11: Boolean,
    ): List<DiagnosisIssue> {
        val issues = mutableListOf<DiagnosisIssue>()
        if (!installed) {
            issues += DiagnosisIssue(
                code = "shizuku_not_installed",
                severity = DiagnosisSeverity.BLOCKER,
                title = "Shizuku belum terpasang",
                detail = "Paket $SHIZUKU_PACKAGE tidak ditemukan.",
                fixHint = "Pasang Shizuku dari Play Store / GitHub resmi RikkaApps.",
            )
            return issues
        }
        if (!binderAlive) {
            issues += DiagnosisIssue(
                code = "shizuku_not_running",
                severity = DiagnosisSeverity.BLOCKER,
                title = "Shizuku belum berjalan",
                detail = "Binder Shizuku tidak merespons. Setelah reboot, Shizuku " +
                    "mode ADB harus dijalankan ulang.",
                fixHint = "Buka Shizuku lalu mulai lewat Wireless Debugging atau root.",
            )
            return issues
        }
        if (preV11) {
            issues += DiagnosisIssue(
                code = "shizuku_pre_v11",
                severity = DiagnosisSeverity.BLOCKER,
                title = "Versi Shizuku terlalu lama",
                detail = "Shizuku yang berjalan adalah versi sebelum v11 dan " +
                    "tidak mendukung API izin modern.",
                fixHint = "Perbarui Shizuku ke versi terbaru lalu jalankan ulang.",
            )
            return issues
        }
        if (!permissionGranted) {
            issues += DiagnosisIssue(
                code = "shizuku_not_granted",
                severity = DiagnosisSeverity.WARNING,
                title = "Izin Shizuku belum diberikan",
                detail = "Shizuku berjalan, tetapi Otozuku belum diizinkan memakainya.",
                fixHint = "Tekan Minta izin, atau aktifkan Otozuku di daftar " +
                    "aplikasi yang diizinkan di dalam Shizuku.",
            )
            return issues
        }
        when (uid) {
            0 -> issues += DiagnosisIssue(
                code = "shizuku_root",
                severity = DiagnosisSeverity.INFO,
                title = "Shizuku aktif sebagai root",
                detail = "UID 0: akses paling lengkap, gunakan dengan hati-hati.",
                fixHint = "Tidak ada tindakan yang diperlukan.",
            )
            2000 -> issues += DiagnosisIssue(
                code = "shizuku_shell",
                severity = DiagnosisSeverity.INFO,
                title = "Shizuku aktif sebagai shell",
                detail = "UID 2000 (ADB/shell): cukup untuk sebagian besar alat. " +
                    "Sebagian file dan pengaturan OEM tetap terbatas.",
                fixHint = "Tidak ada tindakan yang diperlukan.",
            )
            null -> issues += DiagnosisIssue(
                code = "shizuku_uid_unknown",
                severity = DiagnosisSeverity.WARNING,
                title = "UID Shizuku tidak terbaca",
                detail = "Izin diberikan tetapi UID proses Shizuku tidak dapat dibaca.",
                fixHint = "Jalankan ulang Shizuku lalu periksa lagi.",
            )
            else -> issues += DiagnosisIssue(
                code = "shizuku_uid_unusual",
                severity = DiagnosisSeverity.WARNING,
                title = "UID Shizuku tidak biasa ($uid)",
                detail = "UID selain 0/2000 dapat berarti Shizuku berjalan " +
                    "dengan cara tidak standar.",
                fixHint = "Pastikan Shizuku resmi dan dijalankan ulang bila alat gagal.",
            )
        }
        return issues
    }

    fun nextActionFor(state: ShizukuState): String = when (state) {
        ShizukuState.NOT_INSTALLED -> "Pasang Shizuku terlebih dahulu."
        ShizukuState.NOT_RUNNING -> "Jalankan Shizuku (Wireless Debugging / root)."
        ShizukuState.NOT_GRANTED -> "Berikan izin Shizuku untuk Otozuku."
        ShizukuState.ACTIVE_ADB -> "Siap. Shizuku aktif mode ADB/shell."
        ShizukuState.ACTIVE_ROOT -> "Siap. Shizuku aktif mode root."
    }
}

// ---------------------------------------------------------------------------
// Wireless Debugging detection (Settings.Global)
// ---------------------------------------------------------------------------

data class WirelessDebugStatus(
    /** Wireless debugging only exists on Android 11+ (API 30+). */
    val supported: Boolean,
    val developerOptionsEnabled: Boolean?,
    val adbEnabled: Boolean?,
    val wifiAdbEnabled: Boolean?,
) {
    val readyForPairing: Boolean
        get() = supported && wifiAdbEnabled == true

    fun summary(): String = when {
        !supported -> "Wireless Debugging butuh Android 11 atau lebih baru."
        wifiAdbEnabled == true -> "Wireless Debugging aktif. Endpoint dapat dicari via mDNS."
        developerOptionsEnabled != true ->
            "Opsi pengembang belum aktif. Aktifkan dulu, lalu nyalakan Wireless Debugging."
        else -> "Wireless Debugging belum aktif di Opsi pengembang."
    }
}

object WirelessDebugDetector {
    // Settings.Global keys. There is no public constant for adb_wifi_enabled.
    const val KEY_ADB_ENABLED = "adb_enabled"
    const val KEY_ADB_WIFI_ENABLED = "adb_wifi_enabled"
    const val KEY_DEV_SETTINGS_ENABLED = "development_settings_enabled"

    fun status(context: Context): WirelessDebugStatus {
        val resolver = context.contentResolver
        fun read(key: String): Int? = try {
            Settings.Global.getInt(resolver, key)
        } catch (e: Settings.SettingNotFoundException) {
            null
        } catch (e: SecurityException) {
            null
        }
        return interpret(
            sdkInt = Build.VERSION.SDK_INT,
            adbEnabled = read(KEY_ADB_ENABLED),
            wifiAdbEnabled = read(KEY_ADB_WIFI_ENABLED),
            developerOptionsEnabled = read(KEY_DEV_SETTINGS_ENABLED),
        )
    }

    /** Pure interpretation of raw Settings.Global values (null = not set). */
    fun interpret(
        sdkInt: Int,
        adbEnabled: Int?,
        wifiAdbEnabled: Int?,
        developerOptionsEnabled: Int?,
    ): WirelessDebugStatus = WirelessDebugStatus(
        supported = sdkInt >= Build.VERSION_CODES.R,
        developerOptionsEnabled = developerOptionsEnabled?.let { it != 0 },
        adbEnabled = adbEnabled?.let { it != 0 },
        wifiAdbEnabled = wifiAdbEnabled?.let { it != 0 },
    )
}

// ---------------------------------------------------------------------------
// mDNS discovery of ADB TLS endpoints
// ---------------------------------------------------------------------------

enum class AdbServiceKind(val serviceType: String, val label: String) {
    PAIRING("_adb-tls-pairing._tcp", "Pairing Wireless Debugging"),
    CONNECT("_adb-tls-connect._tcp", "Koneksi Wireless Debugging"),
    ;

    companion object {
        fun fromServiceType(type: String): AdbServiceKind? {
            val normalized = type.trim().trimEnd('.').lowercase()
            return entries.firstOrNull {
                normalized == it.serviceType || normalized == "${it.serviceType}."
            }
        }
    }
}

data class AdbEndpoint(
    val kind: AdbServiceKind,
    val serviceName: String,
    val host: String?,
    val port: Int,
    val addresses: List<String> = emptyList(),
    val txt: Map<String, String> = emptyMap(),
) {
    val displayAddress: String
        get() = if (host != null && port > 0) "$host:$port" else serviceName

    /** Stable identity for de-duplication in the UI list. */
    val key: String get() = "${kind.name}|$serviceName|${host ?: ""}|$port"

    companion object {
        /** Pure constructor, also used by tests. */
        fun of(
            kind: AdbServiceKind,
            serviceName: String,
            host: String?,
            port: Int,
            addresses: List<String> = emptyList(),
            txt: Map<String, String> = emptyMap(),
        ): AdbEndpoint = AdbEndpoint(
            kind = kind,
            serviceName = serviceName.trim(),
            host = host?.trim()?.takeIf { it.isNotEmpty() },
            port = port,
            addresses = addresses.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            txt = txt,
        )
    }
}

sealed interface MdnsEvent {
    data class Started(val kind: AdbServiceKind) : MdnsEvent
    data class Found(val endpoint: AdbEndpoint) : MdnsEvent
    data class Lost(val kind: AdbServiceKind, val serviceName: String) : MdnsEvent
    data class Failed(val kind: AdbServiceKind, val errorCode: Int, val message: String) : MdnsEvent
    data object Stopped : MdnsEvent
}

/**
 * Discovers `_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp` services via
 * [NsdManager]. Discovery only: resolving an endpoint does not pair or
 * connect (see the file-level note about the ADB TLS protocol).
 *
 * Notes for integration:
 * - A Wi-Fi multicast lock improves reliability on many OEMs. Acquiring it
 *   needs `CHANGE_WIFI_MULTICAST_STATE`; if that permission is not declared
 *   the lock is skipped and discovery continues without it.
 * - On Android 14+, mDNS discovery may also need `NEARBY_WIFI_DEVICES`
 *   granted at runtime depending on target SDK / OEM. Failures are reported
 *   as [MdnsEvent.Failed] instead of being hidden.
 * - Call [stop] when the screen closes.
 */
class AdbMdnsDiscovery(context: Context) {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val running = AtomicBoolean(false)
    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val resolveQueue = ConcurrentLinkedQueue<Pair<AdbServiceKind, NsdServiceInfo>>()
    private val resolving = AtomicBoolean(false)
    private var multicastLock: WifiManager.MulticastLock? = null
    @Volatile private var callback: ((MdnsEvent) -> Unit)? = null

    val isRunning: Boolean get() = running.get()

    fun start(onEvent: (MdnsEvent) -> Unit) {
        if (!running.compareAndSet(false, true)) return
        callback = onEvent
        val manager = nsd
        if (manager == null) {
            running.set(false)
            onEvent(MdnsEvent.Failed(AdbServiceKind.CONNECT, -1, "NsdManager tidak tersedia."))
            return
        }
        acquireMulticastLock()
        AdbServiceKind.entries.forEach { kind ->
            val listener = discoveryListener(kind)
            listeners += listener
            runCatching {
                manager.discoverServices(kind.serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure { error ->
                onEvent(
                    MdnsEvent.Failed(
                        kind, -1,
                        error.message ?: "Gagal memulai pencarian mDNS ${kind.serviceType}.",
                    )
                )
            }
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        val manager = nsd
        listeners.forEach { listener ->
            runCatching { manager?.stopServiceDiscovery(listener) }
        }
        listeners.clear()
        resolveQueue.clear()
        resolving.set(false)
        releaseMulticastLock()
        callback?.invoke(MdnsEvent.Stopped)
        callback = null
    }

    /** One-shot discovery for a bounded time; always stops afterwards. */
    suspend fun discoverOnce(timeoutMs: Long = 8_000): List<AdbEndpoint> {
        val found = linkedMapOf<String, AdbEndpoint>()
        val done = CompletableDeferred<Unit>()
        start { event ->
            if (event is MdnsEvent.Found) {
                synchronized(found) { found[event.endpoint.key] = event.endpoint }
            }
        }
        try {
            withTimeoutOrNull(timeoutMs.coerceIn(500, 60_000)) { done.await() }
        } finally {
            stop()
        }
        return synchronized(found) { found.values.toList() }
    }

    private fun discoveryListener(kind: AdbServiceKind): NsdManager.DiscoveryListener =
        object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                callback?.invoke(MdnsEvent.Started(kind))
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                callback?.invoke(
                    MdnsEvent.Failed(kind, errorCode, "Pencarian mDNS gagal dimulai ($errorCode).")
                )
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                // Android historically allowed only one resolve at a time.
                resolveQueue.add(kind to serviceInfo)
                drainResolveQueue()
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                callback?.invoke(MdnsEvent.Lost(kind, serviceInfo.serviceName ?: ""))
            }
        }

    private fun drainResolveQueue() {
        if (!resolving.compareAndSet(false, true)) return
        val next = resolveQueue.poll()
        if (next == null) {
            resolving.set(false)
            return
        }
        val (kind, info) = next
        val manager = nsd
        if (manager == null || !running.get()) {
            resolving.set(false)
            return
        }
        @Suppress("DEPRECATION")
        runCatching {
            manager.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    callback?.invoke(
                        MdnsEvent.Failed(
                            kind, errorCode,
                            "Gagal me-resolve ${serviceInfo.serviceName} ($errorCode).",
                        )
                    )
                    resolving.set(false)
                    drainResolveQueue()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    callback?.invoke(MdnsEvent.Found(endpointFrom(kind, serviceInfo)))
                    resolving.set(false)
                    drainResolveQueue()
                }
            })
        }.onFailure { error ->
            callback?.invoke(
                MdnsEvent.Failed(kind, -1, error.message ?: "Resolve mDNS gagal.")
            )
            resolving.set(false)
            drainResolveQueue()
        }
    }

    private fun endpointFrom(kind: AdbServiceKind, info: NsdServiceInfo): AdbEndpoint {
        val addresses: List<String> = if (Build.VERSION.SDK_INT >= 34) {
            runCatching { info.hostAddresses.mapNotNull { it.hostAddress } }
                .getOrDefault(emptyList())
        } else {
            @Suppress("DEPRECATION")
            listOfNotNull(info.host?.hostAddress)
        }
        val txt = runCatching {
            info.attributes.orEmpty().mapValues { (_, value) ->
                value?.decodeToString().orEmpty()
            }
        }.getOrDefault(emptyMap())
        return AdbEndpoint.of(
            kind = kind,
            serviceName = info.serviceName ?: "",
            host = addresses.firstOrNull(),
            port = info.port,
            addresses = addresses,
            txt = txt,
        )
    }

    private fun acquireMulticastLock() {
        runCatching {
            val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifi?.createMulticastLock("otozuku_adb_mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        // Missing CHANGE_WIFI_MULTICAST_STATE: continue without the lock.
    }

    private fun releaseMulticastLock() {
        runCatching {
            multicastLock?.takeIf { it.isHeld }?.release()
        }
        multicastLock = null
    }
}

// ---------------------------------------------------------------------------
// Pairing-code notification helper
// ---------------------------------------------------------------------------

/**
 * Collects the 6-digit Wireless Debugging pairing code through a notification
 * with a RemoteInput reply action. This is the standard trick used because
 * the pairing dialog lives in Settings: the user can type the code from the
 * notification shade without leaving that screen.
 *
 * The caller must supply a [PendingIntent] (typically a broadcast to a
 * receiver the UI/integration layer declares) that receives the reply; use
 * [extractCode] in that receiver. This helper does not pair by itself.
 */
object PairingNotificationHelper {
    const val CHANNEL_ID = "otozuku_pairing"
    const val NOTIFICATION_ID = 4202
    const val REMOTE_INPUT_KEY = "otozuku_pairing_code"

    private val codeRegex = Regex("^\\d{6}$")

    fun isValidPairingCode(code: String): Boolean = codeRegex.matches(code.trim())

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Pairing Wireless Debugging",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Memasukkan kode pairing ADB nirkabel."
                }
            )
        }
    }

    /**
     * Shows the pairing prompt. Returns false (and shows nothing) when the
     * POST_NOTIFICATIONS permission is not granted on Android 13+.
     */
    fun showPairingPrompt(
        context: Context,
        endpointLabel: String,
        replyPendingIntent: PendingIntent?,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        ensureChannel(context)
        val remoteInput = RemoteInput.Builder(REMOTE_INPUT_KEY)
            .setLabel("Kode pairing 6 digit")
            .build()
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Pairing Wireless Debugging")
            .setContentText(
                "Buka Wireless Debugging > Pair device with pairing code, " +
                    "lalu masukkan kodenya di sini. Endpoint: $endpointLabel"
            )
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Di Opsi pengembang > Wireless Debugging > " +
                        "\"Pair device with pairing code\" akan muncul kode 6 digit. " +
                        "Balas notifikasi ini dengan kode tersebut untuk endpoint " +
                        "$endpointLabel. Kode hanya dipakai untuk pairing lokal."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(false)
            .setOngoing(true)
        if (replyPendingIntent != null) {
            val action = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_send,
                "Masukkan kode",
                replyPendingIntent,
            ).addRemoteInput(remoteInput).build()
            builder.addAction(action)
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        return runCatching {
            manager.notify(NOTIFICATION_ID, builder.build())
            true
        }.getOrDefault(false)
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        manager.cancel(NOTIFICATION_ID)
    }

    /** Reads the pairing code from a RemoteInput reply intent, if valid. */
    fun extractCode(intent: Intent): String? {
        val results = RemoteInput.getResultsFromIntent(intent) ?: return null
        val raw = results.getCharSequence(REMOTE_INPUT_KEY)?.toString()?.trim()
            ?: return null
        return raw.takeIf { isValidPairingCode(it) }
    }

    /** Intents the UI can try, most specific first, to open dev settings. */
    fun developerSettingsIntents(): List<Intent> = listOf(
        Intent("android.settings.WIFI_ADB_SETTINGS"),
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    ).map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
}

// ---------------------------------------------------------------------------
// Read-only root detection
// ---------------------------------------------------------------------------

enum class RootConfidence(val label: String) {
    NONE("Tidak ada indikasi root"),
    POSSIBLE("Mungkin root"),
    LIKELY("Sangat mungkin root"),
}

data class RootSignal(
    val name: String,
    val present: Boolean,
    val strong: Boolean,
    val detail: String,
)

data class RootReport(
    val confidence: RootConfidence,
    val signals: List<RootSignal>,
) {
    val likelyRooted: Boolean get() = confidence == RootConfidence.LIKELY
    val presentSignals: List<RootSignal> get() = signals.filter { it.present }

    fun summary(): String = when (confidence) {
        RootConfidence.NONE ->
            "Tidak ditemukan indikasi root (deteksi baca-saja, bukan jaminan)."
        RootConfidence.POSSIBLE ->
            "Ada indikasi lemah root: " +
                presentSignals.joinToString { it.name } + "."
        RootConfidence.LIKELY ->
            "Root sangat mungkin aktif: " +
                presentSignals.joinToString { it.name } +
                ". Gunakan Shizuku mode root untuk eksekusi; Otozuku tidak menjalankan su."
    }
}

/**
 * Read-only root heuristics: known `su` paths, root-manager packages, build
 * tags, and `/data/adb`. Never executes anything and never requests root.
 * Modern root (Magisk/KernelSU/APatch with denylist/hiding) can hide all of
 * these, so a negative result is not proof of an unrooted device.
 */
object RootDetector {
    private val suPaths = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
        "/data/local/xbin/su", "/data/local/bin/su", "/system/sd/xbin/su",
        "/system/bin/failsafe/su", "/data/local/su", "/magisk/.core/bin/su",
    )

    private val rootManagerPackages = listOf(
        "com.topjohnwu.magisk",
        "io.github.vvb2060.magisk",
        "me.weishu.kernelsu",
        "me.bmax.apatch",
        "eu.chainfire.supersu",
        "com.koushikdutta.superuser",
        "com.noshufou.android.su",
    )

    fun detect(context: Context): RootReport {
        val signals = mutableListOf<RootSignal>()

        val foundSu = suPaths.filter { path -> runCatching { File(path).exists() }.getOrDefault(false) }
        signals += RootSignal(
            name = "Binary su",
            present = foundSu.isNotEmpty(),
            strong = true,
            detail = if (foundSu.isEmpty()) "Tidak ada su di path umum."
            else "Ditemukan: ${foundSu.joinToString()}",
        )

        val foundManagers = rootManagerPackages.filter { pkg ->
            runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(pkg, 0)
            }.isSuccess
        }
        signals += RootSignal(
            name = "Aplikasi manajer root",
            present = foundManagers.isNotEmpty(),
            strong = true,
            detail = if (foundManagers.isEmpty()) "Magisk/KernelSU/APatch tidak terdeteksi."
            else "Terpasang: ${foundManagers.joinToString()}",
        )

        val tags = Build.TAGS.orEmpty()
        signals += RootSignal(
            name = "Build test-keys",
            present = tags.contains("test-keys"),
            strong = false,
            detail = "Build.TAGS=$tags",
        )

        val dataAdb = runCatching { File("/data/adb").exists() }.getOrDefault(false)
        signals += RootSignal(
            name = "/data/adb",
            present = dataAdb,
            strong = false,
            detail = if (dataAdb) "/data/adb terlihat (biasanya dipakai Magisk)."
            else "/data/adb tidak terlihat dari sandbox aplikasi.",
        )

        return RootReport(confidenceFrom(signals), signals)
    }

    /** Pure confidence rule, unit-tested. */
    fun confidenceFrom(signals: List<RootSignal>): RootConfidence {
        val present = signals.filter { it.present }
        val strong = present.count { it.strong }
        return when {
            strong >= 1 && present.size >= 2 -> RootConfidence.LIKELY
            strong >= 2 -> RootConfidence.LIKELY
            present.isNotEmpty() -> RootConfidence.POSSIBLE
            else -> RootConfidence.NONE
        }
    }
}

// ---------------------------------------------------------------------------
// Transport abstraction
// ---------------------------------------------------------------------------

interface PrivilegedTransport {
    val method: AccessMethod
    val isReady: Boolean
    fun capabilityNote(): String
    suspend fun execute(command: String): ShellResult
}

class ShizukuTransport(private val context: Context) : PrivilegedTransport {
    override val method: AccessMethod
        get() = when (ShizukuManager.state.value) {
            ShizukuState.ACTIVE_ROOT -> AccessMethod.SHIZUKU_ROOT
            else -> AccessMethod.SHIZUKU_ADB
        }

    override val isReady: Boolean get() = ShizukuManager.isActive()

    override fun capabilityNote(): String =
        if (isReady) "Shizuku aktif (${ShizukuManager.state.value.label})."
        else "Shizuku belum aktif: ${ShizukuManager.state.value.label}."

    override suspend fun execute(command: String): ShellResult =
        ShizukuManager.execute(context, command)
}

/**
 * Wireless ADB transport backed by Kadb through [AdbWirelessManager].
 * Pairing/connect are performed in Pusat Akses; this transport executes only
 * after a real TLS connection is active.
 */
class WirelessAdbTransport(val endpoint: AdbEndpoint?) : PrivilegedTransport {
    override val method: AccessMethod = AccessMethod.WIRELESS_ADB
    override val isReady: Boolean get() = AdbWirelessManager.isConnected()

    override fun capabilityNote(): String =
        if (isReady) AdbWirelessManager.state.value.message
        else "ADB nirkabel belum terhubung. Selesaikan pairing dan koneksi di Pusat Akses."

    override suspend fun execute(command: String): ShellResult =
        AdbWirelessManager.execute(command)

    companion object {
        const val LIMITATION =
            "ADB nirkabel memerlukan pairing dan koneksi TLS aktif dari Pusat Akses."
    }
}

/** Detection-only root transport; never executes `su`. */
class RootTransport(val report: RootReport?) : PrivilegedTransport {
    override val method: AccessMethod = AccessMethod.ROOT
    override val isReady: Boolean = false

    override fun capabilityNote(): String = LIMITATION

    override suspend fun execute(command: String): ShellResult =
        ShellResult(-1, LIMITATION)

    companion object {
        const val LIMITATION =
            "Otozuku hanya mendeteksi root secara baca-saja dan tidak menjalankan " +
                "su. Untuk eksekusi istimewa di perangkat root, jalankan Shizuku " +
                "dalam mode root."
    }
}

class LimitedTransport : PrivilegedTransport {
    override val method: AccessMethod = AccessMethod.LIMITED
    override val isReady: Boolean = false

    override fun capabilityNote(): String =
        "Mode terbatas: tidak ada akses shell istimewa."

    override suspend fun execute(command: String): ShellResult = ShellResult(
        -1,
        "Mode terbatas tidak dapat menjalankan perintah istimewa. " +
            "Aktifkan Shizuku untuk membuka alat ini.",
    )
}

object TransportFactory {
    fun forMethod(
        context: Context,
        method: AccessMethod,
        endpoint: AdbEndpoint? = null,
        rootReport: RootReport? = null,
    ): PrivilegedTransport = when (method) {
        AccessMethod.SHIZUKU_ADB, AccessMethod.SHIZUKU_ROOT -> ShizukuTransport(context)
        AccessMethod.WIRELESS_ADB -> WirelessAdbTransport(endpoint)
        AccessMethod.ROOT -> RootTransport(rootReport)
        AccessMethod.LIMITED, AccessMethod.NONE -> LimitedTransport()
    }

    /** Best method the UI should preselect, from live signals. Pure. */
    fun bestAvailable(
        diagnosis: ShizukuDiagnosis,
        wireless: WirelessDebugStatus,
        root: RootReport,
    ): AccessMethod = when {
        diagnosis.state == ShizukuState.ACTIVE_ROOT -> AccessMethod.SHIZUKU_ROOT
        diagnosis.state == ShizukuState.ACTIVE_ADB -> AccessMethod.SHIZUKU_ADB
        diagnosis.installed -> AccessMethod.SHIZUKU_ADB
        root.likelyRooted -> AccessMethod.ROOT
        wireless.readyForPairing -> AccessMethod.WIRELESS_ADB
        else -> AccessMethod.LIMITED
    }
}
