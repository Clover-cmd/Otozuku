package io.github.clovercmd.otozuku.v2

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import com.flyfishxu.kadb.cert.OkioFilePrivateKeyStore
import io.github.clovercmd.otozuku.R
import io.github.clovercmd.otozuku.shizuku.ShellResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

enum class AdbWirelessEndpointKind { PAIRING, CONNECT }
data class AdbWirelessEndpoint(val kind: AdbWirelessEndpointKind, val host: String, val port: Int, val serviceName: String)
data class AdbWirelessState(
    val wirelessDebuggingEnabled: Boolean = false,
    val pairingEndpoint: AdbWirelessEndpoint? = null,
    val connectEndpoint: AdbWirelessEndpoint? = null,
    val paired: Boolean = false,
    val connected: Boolean = false,
    val uid: Int? = null,
    val connectedSince: Long? = null,
    val busy: Boolean = false,
    val message: String = "ADB nirkabel belum terhubung",
) {
    val uptimeMs: Long get() = connectedSince?.let { System.currentTimeMillis() - it } ?: 0L
}

/**
 * Real Android 11+ wireless ADB transport backed by Kadb (Apache-2.0).
 * Pairing uses SPAKE2/TLS through the library; the private host identity is
 * kept in app-private storage and is never exported by Otozuku.
 */
object AdbWirelessManager {
    private const val PREFS = "otozuku_adb_wireless"
    private const val CHANNEL = "otozuku_pairing"
    const val ACTION_PAIRING_CODE = "io.github.clovercmd.otozuku.PAIRING_CODE"
    const val EXTRA_CODE = "pairing_code"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AdbWirelessState())
    val state: StateFlow<AdbWirelessState> = _state
    private var client: Kadb? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var configuredIdentity = false

    fun refresh(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _state.value = _state.value.copy(
            wirelessDebuggingEnabled = isWirelessDebuggingEnabled(context),
            paired = prefs.getBoolean("paired", false),
        )
    }

    fun isWirelessDebuggingEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1
    }.getOrDefault(false)

    fun localIpv4Addresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .distinct()
    }.getOrDefault(emptyList())

    private fun configureIdentity(context: Context) {
        if (configuredIdentity) return
        val key = File(context.filesDir, "adb_host_identity.pem")
        KadbCert.configure(store = OkioFilePrivateKeyStore(key.toOkioPath()))
        KadbCert.ensureReady()
        configuredIdentity = true
    }

    fun startDiscovery(context: Context) {
        refresh(context)
        if (discovery != null) return
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        multicastLock = wifi?.createMulticastLock("otozuku-adb-mdns")?.apply {
            setReferenceCounted(false); acquire()
        }
        val nsd = context.getSystemService(NsdManager::class.java) ?: return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                _state.value = _state.value.copy(message = "Mencari endpoint Wireless Debugging…")
            }
            override fun onServiceFound(service: NsdServiceInfo) {
                val kind = when {
                    service.serviceType.contains("adb-tls-pairing") -> AdbWirelessEndpointKind.PAIRING
                    service.serviceType.contains("adb-tls-connect") -> AdbWirelessEndpointKind.CONNECT
                    else -> return
                }
                @Suppress("DEPRECATION")
                nsd.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress ?: return
                        val endpoint = AdbWirelessEndpoint(kind, host, info.port, info.serviceName)
                        _state.value = if (kind == AdbWirelessEndpointKind.PAIRING) {
                            _state.value.copy(pairingEndpoint = endpoint, message = "Endpoint pairing ditemukan: $host:${info.port}")
                        } else {
                            _state.value.copy(connectEndpoint = endpoint, message = "Endpoint koneksi ditemukan: $host:${info.port}")
                        }
                    }
                })
            }
            override fun onServiceLost(service: NsdServiceInfo) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _state.value = _state.value.copy(message = "mDNS gagal dimulai (kode $errorCode). Masukkan IP dan port manual.")
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        discovery = listener
        runCatching { nsd.discoverServices("_adb-tls-pairing._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }
        runCatching { nsd.discoverServices("_adb-tls-connect._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    fun stopDiscovery(context: Context) {
        val listener = discovery ?: return
        runCatching { context.getSystemService(NsdManager::class.java)?.stopServiceDiscovery(listener) }
        discovery = null
        runCatching { multicastLock?.release() }
        multicastLock = null
    }

    suspend fun pair(context: Context, host: String, port: Int, code: String): Result<String> = withContext(Dispatchers.IO) {
        if (!code.matches(Regex("\\d{6}"))) return@withContext Result.failure(IllegalArgumentException("Kode pairing harus 6 digit"))
        _state.value = _state.value.copy(busy = true, message = "Memasangkan dengan $host:$port…")
        runCatching {
            configureIdentity(context)
            Kadb.pair(host.trim(), port, code)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("paired", true).putString("last_host", host.trim()).apply()
            _state.value = _state.value.copy(
                busy = false, paired = true,
                pairingEndpoint = AdbWirelessEndpoint(AdbWirelessEndpointKind.PAIRING, host.trim(), port, "manual"),
                message = "Pairing berhasil. Sekarang hubungkan ke port Wireless Debugging utama.",
            )
            "Pairing berhasil"
        }.onFailure {
            _state.value = _state.value.copy(busy = false, message = "Pairing gagal: ${it.message ?: it.javaClass.simpleName}")
        }
    }

    suspend fun connect(context: Context, host: String, port: Int): Result<String> = withContext(Dispatchers.IO) {
        _state.value = _state.value.copy(busy = true, message = "Menghubungkan ke $host:$port…")
        runCatching {
            configureIdentity(context)
            disconnectInternal()
            val connected = Kadb.create(host.trim(), port)
            client = connected
            val response = connected.shell("id -u; getenforce 2>/dev/null || true")
            val uid = response.output.lineSequence().firstOrNull()?.trim()?.toIntOrNull()
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("last_host", host.trim()).putInt("last_port", port).apply()
            _state.value = _state.value.copy(
                busy = false, connected = true, uid = uid, connectedSince = System.currentTimeMillis(),
                connectEndpoint = AdbWirelessEndpoint(AdbWirelessEndpointKind.CONNECT, host.trim(), port, "manual"),
                message = "ADB nirkabel aktif${uid?.let { " · UID $it" } ?: ""}",
            )
            _state.value.message
        }.onFailure {
            disconnectInternal()
            _state.value = _state.value.copy(busy = false, connected = false, uid = null, connectedSince = null,
                message = "Koneksi gagal: ${it.message ?: it.javaClass.simpleName}")
        }
    }

    fun disconnect() {
        disconnectInternal()
        _state.value = _state.value.copy(connected = false, uid = null, connectedSince = null, message = "ADB nirkabel diputus")
    }

    private fun disconnectInternal() {
        runCatching { client?.close() }
        client = null
    }

    fun isConnected(): Boolean = _state.value.connected && client != null

    suspend fun execute(command: String): ShellResult = withContext(Dispatchers.IO) {
        val active = client ?: return@withContext ShellResult(-1, "ADB nirkabel belum terhubung")
        runCatching {
            val response = active.shell(command)
            ShellResult(response.exitCode, response.output.trim())
        }.getOrElse {
            _state.value = _state.value.copy(connected = false, uid = null, connectedSince = null,
                message = "Koneksi ADB terputus: ${it.message ?: it.javaClass.simpleName}")
            ShellResult(-1, it.message ?: "Eksekusi ADB gagal")
        }
    }

    fun showPairingCodeNotification(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Pairing ADB Otozuku", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Memasukkan kode pairing Wireless Debugging"
                }
            )
        }
        val remoteInput = RemoteInput.Builder(EXTRA_CODE).setLabel("Kode pairing 6 digit").build()
        val intent = Intent(context, PairingCodeReceiver::class.java).setAction(ACTION_PAIRING_CODE)
        val pending = PendingIntent.getBroadcast(
            context, 42, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val action = NotificationCompat.Action.Builder(R.drawable.ic_launcher_foreground, "Pasangkan", pending)
            .addRemoteInput(remoteInput).build()
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Pairing ADB Otozuku")
            .setContentText("Masukkan kode 6 digit dari Wireless Debugging")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addAction(action)
            .build()
        runCatching { manager.notify(4201, notification) }
    }

    internal fun pairFromNotification(context: Context, code: String) {
        val endpoint = _state.value.pairingEndpoint
        if (endpoint == null) {
            _state.value = _state.value.copy(message = "Kode diterima, tetapi endpoint pairing belum ditemukan. Buka Otozuku dan mulai pencarian mDNS.")
            return
        }
        scope.launch { pair(context, endpoint.host, endpoint.port, code) }
    }

    fun resetIdentity(context: Context) {
        disconnect()
        runCatching { KadbCert.clear() }
        configuredIdentity = false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        _state.value = AdbWirelessState(wirelessDebuggingEnabled = isWirelessDebuggingEnabled(context),
            message = "Identitas ADB dihapus. Pairing ulang diperlukan.")
    }
}

class PairingCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(AdbWirelessManager.EXTRA_CODE)?.toString()?.filter { it.isDigit() }.orEmpty()
        if (code.length == 6) AdbWirelessManager.pairFromNotification(context, code)
    }
}

object RootPresenceDetector {
    data class Result(val suPresent: Boolean, val paths: List<String>, val note: String)
    fun detect(): Result {
        val paths = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/data/adb/magisk", "/data/adb/ksu", "/data/adb/ap")
            .filter { File(it).exists() }
        return Result(paths.isNotEmpty(), paths,
            if (paths.isEmpty()) "Root tidak terdeteksi. Otozuku tidak mengklaim mode root."
            else "Indikator root ditemukan, tetapi Otozuku tidak menjalankan su tanpa persetujuan eksplisit.")
    }
}
