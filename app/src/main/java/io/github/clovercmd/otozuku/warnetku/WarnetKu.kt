package io.github.clovercmd.otozuku.warnetku

import android.annotation.SuppressLint

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import io.github.clovercmd.otozuku.MainActivity
import io.github.clovercmd.otozuku.data.LogEntity
import io.github.clovercmd.otozuku.data.OtozukuDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.Calendar
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max

enum class WarnetUnitKind { PC, PHONE }

data class WarnetSettings(
    val pcCount: Int = 7,
    val pcPrice1Hour: Int = 3_000,
    val pcPrice2Hours: Int = 5_000,
    val phonePrice1Hour: Int = 3_000,
    val phonePrice2Hours: Int = 5_000,
    val voucherPrice4Hours: Int = 2_000,
    val voucherPrice1Day: Int = 5_000,
    val voucherPrice3Days: Int = 10_000,
    val voucherPrice7Days: Int = 18_000,
)

data class WarnetSession(
    val id: String,
    val kind: WarnetUnitKind,
    val unitId: String,
    val unitName: String,
    val customer: String,
    val startedAt: Long,
    val plannedMinutes: Int,
    val price: Int,
    val status: String = "active",
    val endedAt: Long = 0,
    val paymentMethod: String = "",
    val paidAmount: Int = 0,
    val total: Int = 0,
    val notified: Boolean = false,
)

data class WarnetVoucher(
    val id: String,
    val code: String,
    val durationMinutes: Int,
    val price: Int,
    val status: String = "stock",
    val customer: String = "",
    val paymentMethod: String = "",
    val soldAt: Long = 0,
    val usedAt: Long = 0,
    val expiresAt: Long = 0,
)

data class WarnetTransaction(
    val id: String,
    val at: Long,
    val category: String,
    val amount: Int,
    val method: String,
    val note: String,
    val refId: String = "",
    val customer: String = "",
    val operator: String = "",
    /** Item terstruktur "nama|harga;nama|harga" untuk history dan produk terlaris. */
    val items: String = "",
)

data class WarnetState(
    val settings: WarnetSettings = WarnetSettings(),
    val phoneUnits: List<String> = listOf("HP 1"),
    val sessions: List<WarnetSession> = emptyList(),
    val vouchers: List<WarnetVoucher> = emptyList(),
    val transactions: List<WarnetTransaction> = emptyList(),
)

object WarnetKuLogic {
    fun defaultState(): WarnetState = WarnetState()

    fun pcNames(settings: WarnetSettings): List<String> =
        (1..settings.pcCount.coerceIn(1, 100)).map { "PC $it" }

    fun rentalPrice(kind: WarnetUnitKind, minutes: Int, settings: WarnetSettings): Int {
        val safeMinutes = minutes.coerceAtLeast(1)
        val oneHour = if (kind == WarnetUnitKind.PC) settings.pcPrice1Hour else settings.phonePrice1Hour
        val twoHours = if (kind == WarnetUnitKind.PC) settings.pcPrice2Hours else settings.phonePrice2Hours
        return when {
            safeMinutes <= 60 -> oneHour
            safeMinutes <= 120 -> twoHours
            else -> {
                val extraHours = ceil((safeMinutes - 120) / 60.0).toInt()
                twoHours + extraHours * oneHour
            }
        }
    }

    fun voucherPresets(settings: WarnetSettings): List<Pair<Int, Int>> = listOf(
        240 to settings.voucherPrice4Hours,
        1_440 to settings.voucherPrice1Day,
        4_320 to settings.voucherPrice3Days,
        10_080 to settings.voucherPrice7Days,
    )

    fun voucherLabel(durationMinutes: Int): String = when (durationMinutes) {
        240 -> "4 jam"
        1_440 -> "1 hari"
        4_320 -> "3 hari"
        10_080 -> "1 minggu"
        else -> if (durationMinutes % 1_440 == 0) "${durationMinutes / 1_440} hari"
        else if (durationMinutes % 60 == 0) "${durationMinutes / 60} jam"
        else "$durationMinutes menit"
    }

    fun remainingMs(session: WarnetSession, now: Long): Long =
        session.startedAt + session.plannedMinutes * 60_000L - now

    fun isExpired(session: WarnetSession, now: Long): Boolean =
        session.status == "active" && remainingMs(session, now) <= 0

    /** Satu-satunya perhitungan pemasukan hari ini, dipakai Kasir/Dashboard/Pemasukan/widget/tile. */
    fun revenueToday(state: WarnetState, now: Long): Int = CashBookLogic.totalToday(state, now)

    fun voucherStock(state: WarnetState, durationMinutes: Int? = null): Int =
        state.vouchers.count {
            it.status == "stock" && (durationMinutes == null || it.durationMinutes == durationMinutes)
        }

    fun parseVoucherCsv(csv: String, settings: WarnetSettings): List<WarnetVoucher> {
        val presets = voucherPresets(settings).toMap()
        val seen = mutableSetOf<String>()
        return csv.lineSequence().mapNotNull { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@mapNotNull null
            val parts = line.split(',', ';', '\t').map { it.trim().trim('"') }
            val code = parts.firstOrNull().orEmpty()
            if (code.isEmpty() || code.equals("code", true) || code.equals("kode", true)) {
                return@mapNotNull null
            }
            if (!seen.add(code.lowercase())) return@mapNotNull null
            val duration = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 525_600) ?: 240
            val price = parts.getOrNull(2)?.filter { it.isDigit() }?.toIntOrNull()
                ?: presets[duration] ?: settings.voucherPrice4Hours
            WarnetVoucher(
                id = UUID.randomUUID().toString(),
                code = code.take(80),
                durationMinutes = duration,
                price = price.coerceAtLeast(0),
            )
        }.toList()
    }

    fun busyHour(state: WarnetState): Int? {
        val times = state.sessions.map { it.startedAt } + state.transactions.map { it.at }
        if (times.isEmpty()) return null
        return times.groupingBy {
            Calendar.getInstance().apply { timeInMillis = it }.get(Calendar.HOUR_OF_DAY)
        }.eachCount().maxByOrNull { it.value }?.key
    }

    fun rupiah(amount: Int): String {
        val sign = if (amount < 0) "-" else ""
        val digits = kotlin.math.abs(amount).toString()
        val grouped = digits.reversed().chunked(3).joinToString(".").reversed()
        return "${sign}Rp$grouped"
    }

    fun receipt(title: String, lines: List<String>, total: Int, method: String): String =
        buildString {
            appendLine("WarnetKu di Otozuku")
            appendLine(title)
            appendLine("------------------------------")
            lines.forEach { appendLine(it) }
            appendLine("------------------------------")
            appendLine("Total: ${rupiah(total)}")
            if (method.isNotBlank()) appendLine("Pembayaran: $method")
            append("Terima kasih.")
        }

    fun exportJson(state: WarnetState): String {
        val settings = JSONObject()
            .put("pcCount", state.settings.pcCount)
            .put("pcPrice1Hour", state.settings.pcPrice1Hour)
            .put("pcPrice2Hours", state.settings.pcPrice2Hours)
            .put("phonePrice1Hour", state.settings.phonePrice1Hour)
            .put("phonePrice2Hours", state.settings.phonePrice2Hours)
            .put("voucherPrice4Hours", state.settings.voucherPrice4Hours)
            .put("voucherPrice1Day", state.settings.voucherPrice1Day)
            .put("voucherPrice3Days", state.settings.voucherPrice3Days)
            .put("voucherPrice7Days", state.settings.voucherPrice7Days)
        val sessions = JSONArray()
        state.sessions.forEach { s ->
            sessions.put(JSONObject()
                .put("id", s.id).put("kind", s.kind.name).put("unitId", s.unitId)
                .put("unitName", s.unitName).put("customer", s.customer)
                .put("startedAt", s.startedAt).put("plannedMinutes", s.plannedMinutes)
                .put("price", s.price).put("status", s.status).put("endedAt", s.endedAt)
                .put("paymentMethod", s.paymentMethod).put("paidAmount", s.paidAmount)
                .put("total", s.total).put("notified", s.notified))
        }
        val vouchers = JSONArray()
        state.vouchers.forEach { v ->
            vouchers.put(JSONObject()
                .put("id", v.id).put("code", v.code)
                .put("durationMinutes", v.durationMinutes).put("price", v.price)
                .put("status", v.status).put("customer", v.customer)
                .put("paymentMethod", v.paymentMethod).put("soldAt", v.soldAt)
                .put("usedAt", v.usedAt).put("expiresAt", v.expiresAt))
        }
        val transactions = JSONArray()
        state.transactions.forEach { t ->
            transactions.put(JSONObject()
                .put("id", t.id).put("at", t.at).put("category", t.category)
                .put("amount", t.amount).put("method", t.method)
                .put("note", t.note).put("refId", t.refId)
                .put("customer", t.customer).put("operator", t.operator)
                .put("items", t.items))
        }
        return JSONObject()
            .put("app", "Otozuku")
            .put("kind", "warnetku")
            .put("version", 1)
            .put("settings", settings)
            .put("phoneUnits", JSONArray(state.phoneUnits))
            .put("sessions", sessions)
            .put("vouchers", vouchers)
            .put("transactions", transactions)
            .toString(2)
    }

    fun importJson(json: String): WarnetState {
        val root = JSONObject(json)
        if (root.has("pcs") || root.has("packages")) return importLegacy(root)
        val settingsJson = root.optJSONObject("settings") ?: JSONObject()
        val settings = WarnetSettings(
            pcCount = settingsJson.optInt("pcCount", 7).coerceIn(1, 100),
            pcPrice1Hour = settingsJson.optInt("pcPrice1Hour", 3_000).coerceAtLeast(0),
            pcPrice2Hours = settingsJson.optInt("pcPrice2Hours", 5_000).coerceAtLeast(0),
            phonePrice1Hour = settingsJson.optInt("phonePrice1Hour", 3_000).coerceAtLeast(0),
            phonePrice2Hours = settingsJson.optInt("phonePrice2Hours", 5_000).coerceAtLeast(0),
            voucherPrice4Hours = settingsJson.optInt("voucherPrice4Hours", 2_000).coerceAtLeast(0),
            voucherPrice1Day = settingsJson.optInt("voucherPrice1Day", 5_000).coerceAtLeast(0),
            voucherPrice3Days = settingsJson.optInt("voucherPrice3Days", 10_000).coerceAtLeast(0),
            voucherPrice7Days = settingsJson.optInt("voucherPrice7Days", 18_000).coerceAtLeast(0),
        )
        val phoneUnits = root.optJSONArray("phoneUnits")?.let { array ->
            List(array.length()) { array.optString(it) }.filter { it.isNotBlank() }.take(100)
        }?.ifEmpty { listOf("HP 1") } ?: listOf("HP 1")
        val sessions = root.optJSONArray("sessions")?.let { array ->
            List(array.length()) { index ->
                val s = array.optJSONObject(index) ?: JSONObject()
                WarnetSession(
                    id = s.optString("id", UUID.randomUUID().toString()),
                    kind = runCatching { WarnetUnitKind.valueOf(s.optString("kind", "PC")) }
                        .getOrDefault(WarnetUnitKind.PC),
                    unitId = s.optString("unitId"),
                    unitName = s.optString("unitName", "PC"),
                    customer = s.optString("customer"),
                    startedAt = s.optLong("startedAt"),
                    plannedMinutes = s.optInt("plannedMinutes", 60).coerceAtLeast(1),
                    price = s.optInt("price"),
                    status = s.optString("status", "done"),
                    endedAt = s.optLong("endedAt"),
                    paymentMethod = s.optString("paymentMethod"),
                    paidAmount = s.optInt("paidAmount"),
                    total = s.optInt("total"),
                    notified = s.optBoolean("notified"),
                )
            }
        }.orEmpty()
        val vouchers = root.optJSONArray("vouchers")?.let { array ->
            List(array.length()) { index ->
                val v = array.optJSONObject(index) ?: JSONObject()
                WarnetVoucher(
                    id = v.optString("id", UUID.randomUUID().toString()),
                    code = v.optString("code"),
                    durationMinutes = v.optInt("durationMinutes", 240).coerceAtLeast(1),
                    price = v.optInt("price"),
                    status = v.optString("status", "stock"),
                    customer = v.optString("customer"),
                    paymentMethod = v.optString("paymentMethod"),
                    soldAt = v.optLong("soldAt"),
                    usedAt = v.optLong("usedAt"),
                    expiresAt = v.optLong("expiresAt"),
                )
            }.filter { it.code.isNotBlank() }
        }.orEmpty()
        val transactions = root.optJSONArray("transactions")?.let { array ->
            List(array.length()) { index ->
                val t = array.optJSONObject(index) ?: JSONObject()
                WarnetTransaction(
                    id = t.optString("id", UUID.randomUUID().toString()),
                    at = t.optLong("at"),
                    category = t.optString("category", "Lainnya"),
                    amount = t.optInt("amount"),
                    method = t.optString("method"),
                    note = t.optString("note"),
                    refId = t.optString("refId"),
                    customer = t.optString("customer"),
                    operator = t.optString("operator"),
                    items = t.optString("items"),
                )
            }
        }.orEmpty()
        return WarnetState(settings, phoneUnits, sessions, vouchers, transactions)
    }

    private fun parseTime(value: String): Long =
        runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0)

    private fun importLegacy(root: JSONObject): WarnetState {
        val pcs = root.optJSONArray("pcs")
        val pcNamesById = mutableMapOf<String, String>()
        if (pcs != null) {
            for (i in 0 until pcs.length()) {
                val pc = pcs.optJSONObject(i) ?: continue
                pcNamesById[pc.optString("id")] = pc.optString("name", "PC ${i + 1}")
            }
        }
        var settings = WarnetSettings(pcCount = max(1, pcs?.length() ?: 7))
        val packages = root.optJSONArray("packages")
        if (packages != null) {
            for (i in 0 until packages.length()) {
                val pkg = packages.optJSONObject(i) ?: continue
                when (pkg.optInt("minutes")) {
                    60 -> settings = settings.copy(pcPrice1Hour = pkg.optInt("price", settings.pcPrice1Hour))
                    120 -> settings = settings.copy(pcPrice2Hours = pkg.optInt("price", settings.pcPrice2Hours))
                }
            }
        }
        val sessions = root.optJSONArray("sessions")?.let { array ->
            List(array.length()) { index ->
                val s = array.optJSONObject(index) ?: JSONObject()
                val active = s.optString("status") in setOf("aktif", "jeda")
                WarnetSession(
                    id = s.optString("id", UUID.randomUUID().toString()),
                    kind = WarnetUnitKind.PC,
                    unitId = s.optString("pcId"),
                    unitName = pcNamesById[s.optString("pcId")] ?: "PC",
                    customer = s.optString("customerName"),
                    startedAt = parseTime(s.optString("startedAt")),
                    plannedMinutes = s.optInt("plannedMinutes", 60).coerceAtLeast(1),
                    price = s.optInt("total"),
                    status = if (active) "active" else "done",
                    endedAt = parseTime(s.optString("endedAt")),
                    paymentMethod = s.optString("paymentMethod"),
                    paidAmount = s.optInt("paidAmount"),
                    total = s.optInt("total"),
                    notified = !active,
                )
            }
        }.orEmpty()
        val transactions = root.optJSONArray("transactions")?.let { array ->
            List(array.length()) { index ->
                val t = array.optJSONObject(index) ?: JSONObject()
                val amount = t.optInt("amount")
                WarnetTransaction(
                    id = t.optString("id", UUID.randomUUID().toString()),
                    at = parseTime(t.optString("date")),
                    category = t.optString("category", "WarnetKu lama"),
                    amount = if (t.optString("type") == "keluar") -kotlin.math.abs(amount) else amount,
                    method = t.optString("method"),
                    note = t.optString("note"),
                )
            }
        }.orEmpty()
        return WarnetState(settings, listOf("HP 1"), sessions, emptyList(), transactions)
    }
}

object WarnetKuStore {
    private const val PREFS = "otozuku_warnetku"
    private const val KEY = "state_json"

    /**
     * Sumber data tunggal WarnetKu di proses aplikasi. Setiap save() langsung
     * memancarkan state baru, jadi Kasir, Dashboard, Pemasukan, history, dan
     * kartu ringkasan di Beranda berubah tanpa restart/pindah tab.
     */
    private val _state = MutableStateFlow<WarnetState?>(null)
    val state: StateFlow<WarnetState?> = _state

    fun load(context: Context): WarnetState {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        val loaded = if (raw == null) WarnetKuLogic.defaultState()
            else runCatching { WarnetKuLogic.importJson(raw) }
                .getOrDefault(WarnetKuLogic.defaultState())
        _state.value = loaded
        return loaded
    }

    fun save(context: Context, state: WarnetState) {
        _state.value = state
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, WarnetKuLogic.exportJson(state)).apply()
        WarnetKuNotifications.scheduleAll(context, state)
    }

    fun export(context: Context): String = WarnetKuLogic.exportJson(load(context))

    fun import(context: Context, json: String): WarnetState {
        val state = WarnetKuLogic.importJson(json)
        save(context, state)
        return state
    }
}

object WarnetKuNotifications {
    private const val CHANNEL = "warnetku_billing"

    fun scheduleAll(context: Context, state: WarnetState) {
        state.sessions.filter { it.status == "active" && !it.notified }
            .forEach { schedule(context, it) }
    }

    fun schedule(context: Context, session: WarnetSession) {
        val end = session.startedAt + session.plannedMinutes * 60_000L
        if (end <= System.currentTimeMillis()) return
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, WarnetKuBillingReceiver::class.java)
            .putExtra("session_id", session.id)
        val pending = PendingIntent.getBroadcast(
            context, session.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= 31 && alarm.canScheduleExactAlarms()) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pending)
            } else {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pending)
            }
        }
    }

    fun cancel(context: Context, sessionId: String) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, WarnetKuBillingReceiver::class.java)
            .putExtra("session_id", sessionId)
        val pending = PendingIntent.getBroadcast(
            context, sessionId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarm.cancel(pending)
    }

    fun showFinished(context: Context, session: WarnetSession) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Billing WarnetKu", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "Notifikasi billing PC dan sewa HP selesai" }
            )
        }
        val openIntent = Intent(context, MainActivity::class.java)
            .putExtra("open_tab", "warnetku")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context, session.id.hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Billing ${session.unitName} selesai")
            .setContentText(
                "${session.customer.ifBlank { "Pelanggan" }} · ${session.plannedMinutes} menit · " +
                    WarnetKuLogic.rupiah(session.price)
            )
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { manager.notify(session.id.hashCode(), notification) }
    }
}

class WarnetKuBillingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("session_id") ?: return
        val state = WarnetKuStore.load(context)
        val session = state.sessions.firstOrNull { it.id == id && it.status == "active" } ?: return
        WarnetKuNotifications.showFinished(context, session)
        val next = state.copy(
            sessions = state.sessions.map { if (it.id == id) it.copy(notified = true) else it }
        )
        context.getSharedPreferences("otozuku_warnetku", Context.MODE_PRIVATE).edit()
            .putString("state_json", WarnetKuLogic.exportJson(next)).apply()
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                OtozukuDb.get(context).logs().insert(
                    LogEntity(
                        sourceName = "WarnetKu",
                        triggerLabel = "Billing selesai",
                        actionLabel = "Notifikasi ${session.unitName}",
                        success = true,
                        message = "${session.customer} · ${session.plannedMinutes} menit · " +
                            WarnetKuLogic.rupiah(session.price),
                    )
                )
            }
            pending.finish()
        }
    }
}

class WarnetKuTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val warnetState = WarnetKuStore.load(this)
        val activePc = warnetState.sessions.count { it.status == "active" && it.kind == WarnetUnitKind.PC }
        val activePhone = warnetState.sessions.count { it.status == "active" && it.kind == WarnetUnitKind.PHONE }
        qsTile?.apply {
            label = "WarnetKu"
            subtitle = "$activePc PC · $activePhone HP · ${WarnetKuLogic.rupiah(WarnetKuLogic.revenueToday(warnetState, System.currentTimeMillis()))}"
            state = if (activePc + activePhone > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java)
            .putExtra("open_tab", "warnetku")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this, 78, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
        } else {
            @Suppress("DEPRECATION") startActivityAndCollapse(intent)
        }
    }
}
