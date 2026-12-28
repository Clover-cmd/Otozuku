package io.github.clovercmd.otozuku.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.bluetooth.BluetoothAdapter
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.clovercmd.otozuku.MainActivity
import io.github.clovercmd.otozuku.R
import io.github.clovercmd.otozuku.data.BatteryEdge
import io.github.clovercmd.otozuku.data.OtozukuDb
import io.github.clovercmd.otozuku.data.TriggerType
import io.github.clovercmd.otozuku.engine.AutomationEngine
import io.github.clovercmd.otozuku.engine.DeviceState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Lightweight foreground service that listens for automation triggers.
 * It only polls usage stats when an APP_OPENED routine is enabled.
 */
class AutomationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var receiver: BroadcastReceiver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var appWatchJob: Job? = null
    private var lastBatteryLevel: Int? = null
    private var lastForegroundApp: String? = null
    private var wifiWasConnected: Boolean? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIF_ID, buildNotification())
        registerReceivers()
        registerNetworkCallback()
        lastBatteryLevel = DeviceState.batteryLevel(this)
        wifiWasConnected = DeviceState.isWifiConnected(this)
        scope.launch { scheduleTimeTriggers(this@AutomationService) }
        startAppWatcher()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        scope.launch { scheduleTimeTriggers(this@AutomationService) }
        startAppWatcher()
        return START_STICKY
    }

    override fun onDestroy() {
        receiver?.let { runCatching { unregisterReceiver(it) } }
        networkCallback?.let {
            runCatching {
                (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager)
                    .unregisterNetworkCallback(it)
            }
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Otomasi Otozuku", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val pending = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Otozuku aktif")
            .setContentText("Menunggu pemicu rangkaian otomasi.")
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }

    private fun registerReceivers() {
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_POWER_CONNECTED -> fire(TriggerType.CHARGER_ON)
                    Intent.ACTION_POWER_DISCONNECTED -> fire(TriggerType.CHARGER_OFF)
                    Intent.ACTION_SCREEN_ON -> fire(TriggerType.SCREEN_ON)
                    Intent.ACTION_SCREEN_OFF -> fire(TriggerType.SCREEN_OFF)
                    Intent.ACTION_BATTERY_CHANGED -> onBatteryChanged()
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                            BluetoothAdapter.STATE_ON -> fire(TriggerType.BLUETOOTH_ON)
                            BluetoothAdapter.STATE_OFF -> fire(TriggerType.BLUETOOTH_OFF)
                        }
                    }
                }
            }
        }
        receiver = r
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(this, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = cm.getNetworkCapabilities(network)
                if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                    wifiWasConnected != true
                ) {
                    wifiWasConnected = true
                    fire(TriggerType.WIFI_ON)
                }
            }

            override fun onLost(network: Network) {
                scope.launch {
                    delay(1_500)
                    if (!DeviceState.isWifiConnected(this@AutomationService) &&
                        wifiWasConnected == true
                    ) {
                        wifiWasConnected = false
                        fire(TriggerType.WIFI_OFF)
                    }
                }
            }
        }
        networkCallback = callback
        runCatching {
            cm.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                callback
            )
        }
    }

    private fun onBatteryChanged() {
        val current = DeviceState.batteryLevel(this) ?: return
        val previous = lastBatteryLevel
        lastBatteryLevel = current
        if (previous == null || previous == current) return
        scope.launch {
            val routines = OtozukuDb.get(this@AutomationService).routines().enabled()
            for (routine in routines) {
                val threshold = routine.triggerValue.toIntOrNull() ?: continue
                val fire = when (routine.trigger()) {
                    TriggerType.BATTERY_BELOW -> BatteryEdge.crossedBelow(previous, current, threshold)
                    TriggerType.BATTERY_ABOVE -> BatteryEdge.crossedAbove(previous, current, threshold)
                    else -> false
                }
                if (fire) {
                    AutomationEngine.runRoutine(
                        this@AutomationService, routine,
                        "${routine.trigger().label} $threshold% (sekarang $current%)"
                    )
                }
            }
        }
    }

    private fun fire(type: TriggerType) {
        scope.launch {
            val routines = OtozukuDb.get(this@AutomationService).routines().enabled()
                .filter { it.trigger() == type }
            for (routine in routines) {
                AutomationEngine.runRoutine(this@AutomationService, routine, type.label)
            }
        }
    }

    /**
     * APP_OPENED needs Usage Access permission. Without it the trigger
     * simply never fires; the editor explains how to grant it.
     */
    private fun startAppWatcher() {
        if (appWatchJob?.isActive == true) return
        appWatchJob = scope.launch {
            while (isActive) {
                val routines = OtozukuDb.get(this@AutomationService).routines().enabled()
                    .filter { it.trigger() == TriggerType.APP_OPENED }
                if (routines.isEmpty()) {
                    delay(30_000)
                    continue
                }
                val foreground = foregroundPackage()
                if (foreground != null && foreground != lastForegroundApp) {
                    lastForegroundApp = foreground
                    for (routine in routines.filter { it.triggerValue.trim() == foreground }) {
                        AutomationEngine.runRoutine(
                            this@AutomationService, routine, "Aplikasi dibuka: $foreground"
                        )
                    }
                }
                delay(4_000)
            }
        }
    }

    private fun foregroundPackage(): String? {
        val usm = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, end - 60_000, end)
        }.getOrNull() ?: return null
        return stats.filter { it.lastTimeUsed > 0 }
            .maxByOrNull { it.lastTimeUsed }?.packageName
    }

    companion object {
        private const val CHANNEL_ID = "otozuku_service"
        private const val NOTIF_ID = 42

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context, Intent(context, AutomationService::class.java)
                )
            }
        }

        /** (Re)schedules exact-ish alarms for TIME routines. */
        suspend fun scheduleTimeTriggers(context: Context) {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val routines = OtozukuDb.get(context).routines().enabled()
                .filter { it.trigger() == TriggerType.TIME }
            for (routine in routines) {
                val parts = routine.triggerValue.split(":")
                val hour = parts.getOrNull(0)?.toIntOrNull() ?: continue
                val minute = parts.getOrNull(1)?.toIntOrNull() ?: continue
                val next = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, hour)
                    set(Calendar.MINUTE, minute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                    if (timeInMillis <= System.currentTimeMillis()) {
                        add(Calendar.DAY_OF_YEAR, 1)
                    }
                }
                val intent = Intent(context, TimeTriggerReceiver::class.java)
                    .putExtra(TimeTriggerReceiver.EXTRA_ROUTINE_ID, routine.id)
                val pending = PendingIntent.getBroadcast(
                    context, routine.id.toInt(), intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                runCatching {
                    if (android.os.Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()) {
                        alarm.setExactAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP, next.timeInMillis, pending
                        )
                    } else {
                        alarm.setAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP, next.timeInMillis, pending
                        )
                    }
                }
            }
        }
    }
}

class TimeTriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ROUTINE_ID, -1)
        if (id < 0) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val routine = OtozukuDb.get(context).routines().byId(id)
                if (routine != null && routine.enabled) {
                    AutomationEngine.runRoutine(
                        context, routine, "Jam ${routine.triggerValue}"
                    )
                }
                AutomationService.scheduleTimeTriggers(context)
            } finally {
                pending.finish()
            }
        }
    }

    companion object { const val EXTRA_ROUTINE_ID = "routine_id" }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AutomationService.start(context)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val pending = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    // Shizuku usually needs a manual restart after reboot on
                    // non-root devices; actions will log an honest failure
                    // until it is running again.
                    val routines = OtozukuDb.get(context).routines().enabled()
                        .filter { it.trigger() == TriggerType.BOOT }
                    for (routine in routines) {
                        AutomationEngine.runRoutine(context, routine, TriggerType.BOOT.label)
                    }
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
