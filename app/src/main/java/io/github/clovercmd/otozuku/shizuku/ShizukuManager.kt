package io.github.clovercmd.otozuku.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import androidx.annotation.Keep
import io.github.clovercmd.otozuku.BuildConfig
import io.github.clovercmd.otozuku.IShizukuShell
import io.github.clovercmd.otozuku.v2.AdbWirelessManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume

enum class ShizukuState(val label: String) {
    NOT_INSTALLED("Shizuku belum terpasang"),
    NOT_RUNNING("Shizuku belum berjalan"),
    NOT_GRANTED("Izin Shizuku belum diberikan"),
    ACTIVE_ADB("Aktif (mode ADB/shell)"),
    ACTIVE_ROOT("Aktif (mode root)"),
}

/**
 * Runs inside the privileged Shizuku process (shell UID 2000 or root UID 0).
 * Loaded by class name via app_process, so it must stay @Keep and public.
 */
@Keep
class ShellUserService : IShizukuShell.Stub {
    @Keep constructor() : super()
    @Keep constructor(@Suppress("UNUSED_PARAMETER") context: Context) : super()

    override fun execute(command: String): String {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val output = process.inputStream.bufferedReader().readText()
            val error = process.errorStream.bufferedReader().readText()
            val exit = process.waitFor()
            val combined = (output + error).trim()
            "$exit\n$combined"
        } catch (e: Exception) {
            "-1\n${e.message ?: e.javaClass.simpleName}"
        }
    }

    override fun destroy() {
        System.exit(0)
    }
}

data class ShellResult(val exitCode: Int, val output: String) {
    val success: Boolean get() = exitCode == 0
}

object ShizukuManager {
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 1001

    private val _state = MutableStateFlow(ShizukuState.NOT_RUNNING)
    val state: StateFlow<ShizukuState> = _state

    private var listenersRegistered = false

    fun init(context: Context) {
        if (!listenersRegistered) {
            listenersRegistered = true
            Shizuku.addBinderReceivedListener { refresh(context) }
            Shizuku.addBinderDeadListener { refresh(context) }
            Shizuku.addRequestPermissionResultListener { _, _ -> refresh(context) }
        }
        refresh(context)
    }

    fun refresh(context: Context) {
        _state.value = try {
            val installed = runCatching {
                context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            }.isSuccess
            when {
                !installed -> ShizukuState.NOT_INSTALLED
                !Shizuku.pingBinder() -> ShizukuState.NOT_RUNNING
                Shizuku.isPreV11() -> ShizukuState.NOT_RUNNING
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ->
                    ShizukuState.NOT_GRANTED
                Shizuku.getUid() == 0 -> ShizukuState.ACTIVE_ROOT
                else -> ShizukuState.ACTIVE_ADB
            }
        } catch (e: Exception) {
            ShizukuState.NOT_RUNNING
        }
    }

    fun requestPermission() {
        runCatching {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(REQUEST_CODE)
            }
        }
    }

    fun isActive(): Boolean =
        _state.value == ShizukuState.ACTIVE_ADB || _state.value == ShizukuState.ACTIVE_ROOT ||
            AdbWirelessManager.isConnected()

    /**
     * Executes one shell command through a short-lived UserService.
     * Returns a failed ShellResult instead of throwing when Shizuku is
     * unavailable, so automation logs stay honest.
     */
    suspend fun execute(context: Context, command: String): ShellResult {
        refresh(context)
        if (_state.value != ShizukuState.ACTIVE_ADB && _state.value != ShizukuState.ACTIVE_ROOT) {
            if (AdbWirelessManager.isConnected()) return AdbWirelessManager.execute(command)
            return ShellResult(-1, "Akses shell tidak aktif: ${_state.value.label}; ADB nirkabel juga belum terhubung")
        }
        val service = bindUserService() ?: return ShellResult(
            -1, "Gagal menghubungi layanan Shizuku. Coba mulai ulang Shizuku."
        )
        return try {
            withContext(Dispatchers.IO) {
                val raw = service.execute(command)
                val nl = raw.indexOf('\n')
                if (nl < 0) ShellResult(raw.toIntOrNull() ?: -1, "")
                else ShellResult(raw.substring(0, nl).toIntOrNull() ?: -1, raw.substring(nl + 1))
            }
        } catch (e: Exception) {
            ShellResult(-1, e.message ?: "Eksekusi shell gagal")
        } finally {
            unbindUserService()
        }
    }

    private var connection: ServiceConnection? = null
    private var args: Shizuku.UserServiceArgs? = null

    private suspend fun bindUserService(): IShizukuShell? {
        val userServiceArgs = Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, ShellUserService::class.java.name)
        ).daemon(false)
            .processNameSuffix("shell")
            .tag("otozuku_shell")
            .version(BuildConfig.VERSION_CODE)
        args = userServiceArgs
        return withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine { cont ->
                val conn = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        if (binder != null && binder.pingBinder()) {
                            if (cont.isActive) cont.resume(IShizukuShell.Stub.asInterface(binder))
                        } else if (cont.isActive) cont.resume(null)
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {}
                }
                connection = conn
                runCatching { Shizuku.bindUserService(userServiceArgs, conn) }
                    .onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    private fun unbindUserService() {
        val a = args ?: return
        val c = connection ?: return
        runCatching { Shizuku.unbindUserService(a, c, true) }
        connection = null
    }
}
