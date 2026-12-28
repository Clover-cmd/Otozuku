package io.github.clovercmd.otozuku.engine

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import io.github.clovercmd.otozuku.R
import io.github.clovercmd.otozuku.data.ActionType
import io.github.clovercmd.otozuku.data.ConditionType
import io.github.clovercmd.otozuku.data.LogEntity
import io.github.clovercmd.otozuku.data.OtoAction
import io.github.clovercmd.otozuku.data.OtozukuDb
import io.github.clovercmd.otozuku.data.RoutineEntity
import io.github.clovercmd.otozuku.data.Validation
import io.github.clovercmd.otozuku.data.ActionCodec
import io.github.clovercmd.otozuku.shizuku.ShizukuManager
import io.github.clovercmd.otozuku.ultimate.AutomationVariables
import io.github.clovercmd.otozuku.ultimate.LabsCatalog
import io.github.clovercmd.otozuku.ultimate.PluginStore
import io.github.clovercmd.otozuku.ultimate.TerminalSafety
import io.github.clovercmd.otozuku.ultimate.UltimatePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

data class ActionOutcome(
    val action: OtoAction,
    val success: Boolean,
    val message: String,
    val undo: List<OtoAction> = emptyList(),
)

object DeviceState {
    fun isCharging(context: Context): Boolean {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    fun batteryLevel(context: Context): Int? {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level >= 0 && scale > 0) level * 100 / scale else null
    }

    fun isScreenOn(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    fun isWifiConnected(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun conditionMet(context: Context, condition: ConditionType): Boolean = when (condition) {
        ConditionType.NONE -> true
        ConditionType.NOT_CHARGING -> !isCharging(context)
        ConditionType.CHARGING -> isCharging(context)
        ConditionType.SCREEN_ON -> isScreenOn(context)
        ConditionType.SCREEN_OFF -> !isScreenOn(context)
        ConditionType.WIFI_ON -> isWifiConnected(context)
        ConditionType.WIFI_OFF -> !isWifiConnected(context)
    }
}

/**
 * Executes actions, writes an audit log entry per action, and records
 * inverse actions so reversible changes can be restored from "Jejak".
 */
object AutomationEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun runRoutineAsync(context: Context, routine: RoutineEntity, triggerLabel: String) {
        scope.launch { runRoutine(context.applicationContext, routine, triggerLabel) }
    }

    suspend fun runRoutine(context: Context, routine: RoutineEntity, triggerLabel: String): List<ActionOutcome> {
        val db = OtozukuDb.get(context)
        if (!DeviceState.conditionMet(context, routine.condition())) {
            db.logs().insert(LogEntity(
                sourceName = routine.name, triggerLabel = triggerLabel,
                actionLabel = "Kondisi tidak terpenuhi", success = false,
                message = "Dilewati: kondisi \"${routine.condition().label}\" tidak terpenuhi.",
            ))
            db.routines().markRun(routine.id, System.currentTimeMillis(), "Kondisi tidak terpenuhi")
            return emptyList()
        }
        val outcomes = executeActions(context, routine.actions(), routine.name, triggerLabel, depth = 0)
        val ok = outcomes.count { it.success }
        db.routines().markRun(
            routine.id, System.currentTimeMillis(),
            if (outcomes.isEmpty()) "Tidak ada aksi" else "$ok/${outcomes.size} aksi berhasil"
        )
        return outcomes
    }

    suspend fun runProfileByName(context: Context, name: String, triggerLabel: String): List<ActionOutcome> {
        val profile = OtozukuDb.get(context).profiles().byName(name)
            ?: return listOf(ActionOutcome(
                OtoAction(ActionType.RUN_PROFILE, name), false, "Profil \"$name\" tidak ditemukan."
            ))
        return executeActions(context, profile.actions(), "Profil ${profile.name}", triggerLabel, depth = 1)
    }

    suspend fun executeActions(
        context: Context,
        actions: List<OtoAction>,
        sourceName: String,
        triggerLabel: String,
        depth: Int,
    ): List<ActionOutcome> {
        val db = OtozukuDb.get(context)
        val outcomes = mutableListOf<ActionOutcome>()
        for (action in actions) {
            val outcome = executeOne(context, action, depth)
            outcomes += outcome
            db.logs().insert(LogEntity(
                sourceName = sourceName,
                triggerLabel = triggerLabel,
                actionLabel = action.describe(),
                success = outcome.success,
                message = outcome.message,
                undoEncoded = ActionCodec.encode(outcome.undo),
            ))
        }
        return outcomes
    }

    private suspend fun executeOne(context: Context, action: OtoAction, depth: Int): ActionOutcome {
        Validation.validateAction(action)?.let {
            return ActionOutcome(action, false, it)
        }
        val v = action.value.trim()
        return when (action.type) {
            ActionType.OPEN_APP -> {
                val intent = context.packageManager.getLaunchIntentForPackage(v)
                if (intent == null) ActionOutcome(action, false, "Aplikasi $v tidak ditemukan.")
                else {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }
                        .fold(
                            { ActionOutcome(action, true, "Membuka $v.") },
                            { ActionOutcome(action, false, it.message ?: "Gagal membuka aplikasi.") }
                        )
                }
            }
            ActionType.NOTIFY -> {
                notify(context, v)
                ActionOutcome(action, true, "Notifikasi ditampilkan.")
            }
            ActionType.RUN_PLUGIN -> {
                val parts = v.split("/", limit = 2)
                val plugin = PluginStore.list(context)
                    .firstOrNull { it.manifest.id == parts.getOrNull(0) }
                val pluginAction = plugin?.manifest?.actions
                    ?.firstOrNull { it.id == parts.getOrNull(1) }
                if (plugin == null || pluginAction == null) {
                    ActionOutcome(action, false, "Plugin atau aksi tidak ditemukan: $v")
                } else {
                    val result = PluginStore.runAction(context, plugin, pluginAction)
                    ActionOutcome(action, result.first, result.second)
                }
            }
            ActionType.APPLY_LABS_PROFILE -> {
                val commands = LabsCatalog.profileCommands(v)
                if (commands.isEmpty()) {
                    ActionOutcome(action, false, "Profil Labs tidak dikenal: $v")
                } else {
                    val applied = mutableListOf<io.github.clovercmd.otozuku.ultimate.TweakDefinition>()
                    var failure: String? = null
                    for ((tweak, option) in commands) {
                        val result = ShizukuManager.execute(context, option.command)
                        if (result.success) applied += tweak
                        else {
                            failure = "${tweak.title}: ${result.output.ifBlank { "gagal" }}"
                            break
                        }
                    }
                    if (failure == null) {
                        ActionOutcome(action, true, "Profil Labs $v diterapkan (${applied.size} tweak).")
                    } else {
                        LabsCatalog.rollbackCommands(applied).forEach {
                            ShizukuManager.execute(context, it)
                        }
                        ActionOutcome(action, false, "Profil Labs gagal dan di-rollback: $failure")
                    }
                }
            }
            ActionType.APPLY_TWEAK -> {
                val tweakId = v.substringBefore("=")
                val value = v.substringAfter("=")
                val tweak = LabsCatalog.byId(tweakId)
                val option = tweak?.options?.firstOrNull { it.value == value }
                if (tweak == null || option == null) {
                    ActionOutcome(action, false, "Tweak atau nilai tidak dikenal: $v")
                } else {
                    val result = ShizukuManager.execute(context, option.command)
                    ActionOutcome(
                        action, result.success,
                        result.output.ifBlank {
                            if (result.success) "${tweak.title} diterapkan."
                            else "${tweak.title} gagal (exit ${result.exitCode})."
                        },
                        if (result.success) listOf(
                            OtoAction(ActionType.SHELL, tweak.resetCommand)
                        ) else emptyList(),
                    )
                }
            }
            ActionType.RUN_SCRIPT -> {
                val command = UltimatePrefs.scripts(context)[v]
                if (command == null) {
                    ActionOutcome(action, false, "Script tersimpan tidak ditemukan: $v")
                } else {
                    val expanded = AutomationVariables.expand(
                        command,
                        mapOf(
                            "battery" to (DeviceState.batteryLevel(context)?.toString() ?: ""),
                            "charging" to DeviceState.isCharging(context).toString(),
                            "wifi" to DeviceState.isWifiConnected(context).toString(),
                            "time" to System.currentTimeMillis().toString(),
                        )
                    )
                    TerminalSafety.blockedReason(expanded)?.let {
                        return ActionOutcome(action, false, it)
                    }
                    val result = ShizukuManager.execute(context, expanded)
                    ActionOutcome(
                        action, result.success,
                        result.output.ifBlank {
                            if (result.success) "Script $v berhasil."
                            else "Script $v gagal (exit ${result.exitCode})."
                        }
                    )
                }
            }
            ActionType.RUN_PROFILE -> {
                if (depth >= 2) ActionOutcome(action, false, "Profil bersarang terlalu dalam.")
                else {
                    val inner = runProfileByName(context, v, "Profil")
                    val ok = inner.count { it.success }
                    ActionOutcome(
                        action, inner.isNotEmpty() && ok == inner.size,
                        "Profil \"$v\": $ok/${inner.size} aksi berhasil."
                    )
                }
            }
            else -> executeShellAction(context, action, v)
        }
    }

    private suspend fun executeShellAction(context: Context, action: OtoAction, v: String): ActionOutcome {
        val (command, undo) = when (action.type) {
            ActionType.FREEZE_APP ->
                "pm disable-user --user 0 $v" to listOf(OtoAction(ActionType.UNFREEZE_APP, v))
            ActionType.UNFREEZE_APP ->
                "pm enable $v" to listOf(OtoAction(ActionType.FREEZE_APP, v))
            ActionType.FORCE_STOP -> "am force-stop $v" to emptyList()
            ActionType.CLEAR_CACHE ->
                "pm clear --cache-only --user 0 $v" to emptyList()
            ActionType.CLEAR_DATA -> "pm clear --user 0 $v" to emptyList()
            ActionType.UNINSTALL_USER ->
                "pm uninstall --user 0 $v" to listOf(OtoAction(ActionType.RESTORE_APP, v))
            ActionType.RESTORE_APP ->
                "cmd package install-existing --user 0 $v" to emptyList()
            ActionType.REFRESH_RATE ->
                ("settings put system peak_refresh_rate $v; " +
                    "settings put system min_refresh_rate $v") to
                    listOf(OtoAction(ActionType.REFRESH_RATE, "60"))
            ActionType.BATTERY_SAVER -> {
                val on = v.lowercase() == "on"
                "settings put global low_power ${if (on) 1 else 0}" to
                    listOf(OtoAction(ActionType.BATTERY_SAVER, if (on) "off" else "on"))
            }
            ActionType.PRIVATE_DNS -> {
                if (v.lowercase() == "off") {
                    "settings put global private_dns_mode off" to emptyList()
                } else {
                    ("settings put global private_dns_mode hostname; " +
                        "settings put global private_dns_specifier $v") to
                        listOf(OtoAction(ActionType.PRIVATE_DNS, "off"))
                }
            }
            ActionType.SHELL -> v to emptyList()
            else -> return ActionOutcome(action, false, "Aksi tidak dikenal.")
        }
        val result = ShizukuManager.execute(context, command)
        // PackageManager shell commands often exit 0 while printing
        // "Failure [...]" or an exception, so inspect the output too.
        val packageAction = action.type in setOf(
            ActionType.FREEZE_APP, ActionType.UNFREEZE_APP, ActionType.CLEAR_CACHE,
            ActionType.CLEAR_DATA, ActionType.UNINSTALL_USER, ActionType.RESTORE_APP,
        )
        val outputFailed = packageAction && (
            result.output.contains("Failure", ignoreCase = true) ||
                result.output.contains("Exception", ignoreCase = true) ||
                result.output.contains("Error:", ignoreCase = true) ||
                result.output.contains("Unknown option", ignoreCase = true)
            )
        val success = result.success && !outputFailed
        val message = when {
            success -> result.output.ifBlank { "Berhasil." }
            result.output.isNotBlank() -> result.output
            else -> "Perintah gagal (exit ${result.exitCode}). Perangkat/OEM mungkin membatasi aksi ini."
        }
        return ActionOutcome(action, success, message, if (success) undo else emptyList())
    }

    fun notify(context: Context, text: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "otozuku_actions"
        if (manager.getNotificationChannel(channelId) == null) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Aksi Otozuku", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Otozuku")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification) }
    }
}
