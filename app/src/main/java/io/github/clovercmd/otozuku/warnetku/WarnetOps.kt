package io.github.clovercmd.otozuku.warnetku

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import io.github.clovercmd.otozuku.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Calendar
import java.util.UUID

// ---- Fitur warnet 1-9: model operasi (antrean, kasir, shift, pelanggan) ----

data class WarnetBooking(
    val id: String = UUID.randomUUID().toString(),
    val customer: String,
    val phone: String = "",
    val favoritePc: String = "PC 1",
    val createdAt: Long = System.currentTimeMillis(),
    val status: String = "waiting", // waiting, called, done, cancelled
)

data class WarnetShift(
    val id: String = UUID.randomUUID().toString(),
    val operator: String,
    val startedAt: Long = System.currentTimeMillis(),
    val openingCash: Int = 0,
    val endedAt: Long = 0,
    val countedCash: Int = 0,
    val note: String = "",
) {
    val active: Boolean get() = endedAt == 0L
}

data class CustomerRequest(
    val id: String = UUID.randomUUID().toString(),
    val pcName: String,
    val kind: String, // tambah, makanan, panggil
    val detail: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val status: String = "open", // open, done
)

data class OpsSettings(
    val notify10: Boolean = true,
    val notify5: Boolean = true,
    val notifyEnd: Boolean = true,
    val notifyExtend: Boolean = true,
    val quietEnabled: Boolean = false,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 6,
    val lowStockThreshold: Int = 5,
    val assistantEnabled: Boolean = true,
    val assistantHour: Int = 7,
)

data class WarnetOpsState(
    val bookings: List<WarnetBooking> = emptyList(),
    val shifts: List<WarnetShift> = emptyList(),
    val requests: List<CustomerRequest> = emptyList(),
    val settings: OpsSettings = OpsSettings(),
    val deviceIssues: Map<String, String> = emptyMap(),
)

data class PcMapCell(
    val name: String,
    val status: String, // free, active, ending, offline, unknown
    val customer: String = "",
    val packageName: String = "",
    val remainingSeconds: Long = 0,
    val amount: Long = 0,
    val source: String = "manual",
)

enum class PcCommand { START, EXTEND, STOP, MOVE, LOCK }

object WarnetOpsLogic {
    /** Peta 7 PC: snapshot Bridge bila ada, selain itu sesi manual lokal. */
    fun pcMap(
        state: WarnetState,
        snapshot: SmartBillingSnapshot?,
        now: Long,
    ): List<PcMapCell> {
        if (snapshot != null && snapshot.pcs.isNotEmpty()) {
            return snapshot.pcs.map { pc ->
                val ending = pc.status == "active" && pc.remainingSeconds in 1..600
                PcMapCell(
                    name = pc.name,
                    status = when {
                        ending -> "ending"
                        pc.status == "active" -> "active"
                        pc.status == "free" -> "free"
                        else -> pc.status
                    },
                    packageName = pc.packageName,
                    remainingSeconds = pc.remainingSeconds,
                    amount = pc.amount,
                    source = if (snapshot.isSimulation) "simulasi" else "smart_billing",
                )
            }
        }
        return WarnetKuLogic.pcNames(state.settings).map { name ->
            val session = state.sessions.firstOrNull {
                it.status == "active" && it.kind == WarnetUnitKind.PC && it.unitName == name
            }
            if (session == null) {
                PcMapCell(name = name, status = "free")
            } else {
                val remaining = WarnetKuLogic.remainingMs(session, now) / 1000
                PcMapCell(
                    name = name,
                    status = if (remaining in 1..600 || remaining <= 0) "ending" else "active",
                    customer = session.customer,
                    packageName = "${session.plannedMinutes} menit",
                    remainingSeconds = remaining.coerceAtLeast(0),
                    amount = session.total.toLong(),
                )
            }
        }
    }

    /**
     * Gerbang keamanan perintah tulis.
     * - manual: diterapkan ke data lokal WarnetKu.
     * - simulasi: dikirim ke Bridge mode simulasi.
     * - live: hanya bila snapshot live + skema dikenali + Bridge menyatakan
     *   commandsEnabled (verifikasi di PC kasir). Selain itu terkunci.
     */
    fun commandGate(snapshot: SmartBillingSnapshot?): String = when {
        snapshot == null -> "manual"
        snapshot.isSimulation -> "simulasi"
        snapshot.isLive && snapshot.schemaRecognized && snapshot.commandsEnabled -> "live"
        else -> "locked"
    }

    fun commandGateReason(snapshot: SmartBillingSnapshot?): String = when (commandGate(snapshot)) {
        "manual" -> "Mode manual lokal: perintah mengubah data WarnetKu di HP, bukan Smart Billing."
        "simulasi" -> "Mode simulasi Bridge: perintah hanya mengubah data simulasi."
        "live" -> "Koneksi dan skema Smart Billing terverifikasi; perintah live aktif."
        else -> "Kontrol live terkunci: database/skema Smart Billing belum terverifikasi di PC kasir."
    }

    fun lowStockVouchers(state: WarnetState, threshold: Int): List<Pair<Int, Int>> {
        // Hanya durasi yang pernah diisi stoknya. Durasi yang belum pernah
        // diinput bukan "hampir habis" — memperingatkannya tiap transaksi
        // cuma jadi notifikasi berisik (terlihat di pemakaian kasir nyata
        // 2027-01-01: lima transaksi PC, lima peringatan stok 0 yang sama).
        val everStocked = state.vouchers.map { it.durationMinutes }.toSet()
        return WarnetKuLogic.voucherPresets(state.settings)
            .filter { (duration, _) -> duration in everStocked }
            .map { (duration, _) ->
                duration to WarnetKuLogic.voucherStock(state, duration)
            }.filter { it.second <= threshold }
    }

    fun shiftRevenue(state: WarnetState, shift: WarnetShift, until: Long): Int =
        state.transactions
            .filter { it.at >= shift.startedAt && it.at <= until && it.amount > 0 }
            .sumOf { it.amount }

    fun shiftExpectedCash(state: WarnetState, shift: WarnetShift, until: Long): Int {
        val cashIn = state.transactions
            .filter {
                it.at >= shift.startedAt && it.at <= until &&
                    it.method.equals("Tunai", true)
            }.sumOf { it.amount }
        return shift.openingCash + cashIn
    }

    fun shiftDifference(state: WarnetState, shift: WarnetShift): Int =
        shift.countedCash - shiftExpectedCash(
            state, shift, if (shift.endedAt > 0) shift.endedAt else System.currentTimeMillis()
        )

    fun waitingBookings(ops: WarnetOpsState): List<WarnetBooking> =
        ops.bookings.filter { it.status == "waiting" || it.status == "called" }
            .sortedBy { it.createdAt }

    fun isQuietHour(settings: OpsSettings, now: Long): Boolean {
        if (!settings.quietEnabled) return false
        val hour = Calendar.getInstance().apply { timeInMillis = now }
            .get(Calendar.HOUR_OF_DAY)
        val start = settings.quietStartHour.coerceIn(0, 23)
        val end = settings.quietEndHour.coerceIn(0, 23)
        return if (start <= end) hour in start until end else hour >= start || hour < end
    }

    /** Ambang notifikasi yang sudah terlewati untuk sesi aktif. */
    fun dueThresholds(
        session: WarnetSession, now: Long, settings: OpsSettings,
    ): List<String> {
        if (session.status != "active") return emptyList()
        val remainingMin = WarnetKuLogic.remainingMs(session, now) / 60_000.0
        return buildList {
            if (settings.notify10 && remainingMin <= 10 && remainingMin > 5) add("10")
            if (settings.notify5 && remainingMin <= 5 && remainingMin > 0) add("5")
            if (settings.notifyEnd && remainingMin <= 0) add("end")
        }
    }

    fun whatsappIntent(phone: String, message: String): Intent {
        val digits = phone.filter { it.isDigit() }
        val normalized = when {
            digits.startsWith("0") -> "62" + digits.drop(1)
            digits.startsWith("62") -> digits
            else -> digits
        }
        val url = if (normalized.isBlank()) {
            "https://wa.me/?text=" + URLEncoder.encode(message, "UTF-8")
        } else {
            "https://wa.me/$normalized?text=" + URLEncoder.encode(message, "UTF-8")
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse(url))
    }

    fun customerCode(pcName: String): String =
        "warnetku://customer?pc=" + URLEncoder.encode(pcName, "UTF-8")

    fun parseCustomerCode(raw: String): String? {
        val value = raw.trim()
        if (value.startsWith("PC ", true)) return value.uppercase()
        val prefix = "warnetku://customer?pc="
        if (!value.startsWith(prefix)) return null
        return runCatching {
            java.net.URLDecoder.decode(value.removePrefix(prefix), "UTF-8")
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun exportJson(ops: WarnetOpsState): String {
        val bookings = JSONArray()
        ops.bookings.forEach { b ->
            bookings.put(JSONObject().put("id", b.id).put("customer", b.customer)
                .put("phone", b.phone).put("favoritePc", b.favoritePc)
                .put("createdAt", b.createdAt).put("status", b.status))
        }
        val shifts = JSONArray()
        ops.shifts.forEach { s ->
            shifts.put(JSONObject().put("id", s.id).put("operator", s.operator)
                .put("startedAt", s.startedAt).put("openingCash", s.openingCash)
                .put("endedAt", s.endedAt).put("countedCash", s.countedCash)
                .put("note", s.note))
        }
        val requests = JSONArray()
        ops.requests.forEach { r ->
            requests.put(JSONObject().put("id", r.id).put("pcName", r.pcName)
                .put("kind", r.kind).put("detail", r.detail)
                .put("createdAt", r.createdAt).put("status", r.status))
        }
        val issues = JSONObject()
        ops.deviceIssues.forEach { (k, v) -> issues.put(k, v) }
        return JSONObject()
            .put("bookings", bookings).put("shifts", shifts)
            .put("requests", requests).put("deviceIssues", issues)
            .put("settings", JSONObject()
                .put("notify10", ops.settings.notify10)
                .put("notify5", ops.settings.notify5)
                .put("notifyEnd", ops.settings.notifyEnd)
                .put("notifyExtend", ops.settings.notifyExtend)
                .put("quietEnabled", ops.settings.quietEnabled)
                .put("quietStartHour", ops.settings.quietStartHour)
                .put("quietEndHour", ops.settings.quietEndHour)
                .put("lowStockThreshold", ops.settings.lowStockThreshold)
                .put("assistantEnabled", ops.settings.assistantEnabled)
                .put("assistantHour", ops.settings.assistantHour))
            .toString()
    }

    fun importJson(json: String): WarnetOpsState {
        val root = JSONObject(json)
        val bookings = root.optJSONArray("bookings")?.let { a ->
            List(a.length()) { i ->
                val b = a.optJSONObject(i) ?: JSONObject()
                WarnetBooking(
                    id = b.optString("id", UUID.randomUUID().toString()),
                    customer = b.optString("customer"), phone = b.optString("phone"),
                    favoritePc = b.optString("favoritePc", "PC 1"),
                    createdAt = b.optLong("createdAt"), status = b.optString("status", "waiting"),
                )
            }
        }.orEmpty()
        val shifts = root.optJSONArray("shifts")?.let { a ->
            List(a.length()) { i ->
                val s = a.optJSONObject(i) ?: JSONObject()
                WarnetShift(
                    id = s.optString("id", UUID.randomUUID().toString()),
                    operator = s.optString("operator"), startedAt = s.optLong("startedAt"),
                    openingCash = s.optInt("openingCash"), endedAt = s.optLong("endedAt"),
                    countedCash = s.optInt("countedCash"), note = s.optString("note"),
                )
            }
        }.orEmpty()
        val requests = root.optJSONArray("requests")?.let { a ->
            List(a.length()) { i ->
                val r = a.optJSONObject(i) ?: JSONObject()
                CustomerRequest(
                    id = r.optString("id", UUID.randomUUID().toString()),
                    pcName = r.optString("pcName"), kind = r.optString("kind"),
                    detail = r.optString("detail"), createdAt = r.optLong("createdAt"),
                    status = r.optString("status", "open"),
                )
            }
        }.orEmpty()
        val issuesJson = root.optJSONObject("deviceIssues")
        val issues = buildMap {
            issuesJson?.keys()?.forEach { key -> put(key, issuesJson.optString(key)) }
        }
        val s = root.optJSONObject("settings") ?: JSONObject()
        return WarnetOpsState(
            bookings, shifts, requests,
            OpsSettings(
                notify10 = s.optBoolean("notify10", true),
                notify5 = s.optBoolean("notify5", true),
                notifyEnd = s.optBoolean("notifyEnd", true),
                notifyExtend = s.optBoolean("notifyExtend", true),
                quietEnabled = s.optBoolean("quietEnabled"),
                quietStartHour = s.optInt("quietStartHour", 23),
                quietEndHour = s.optInt("quietEndHour", 6),
                lowStockThreshold = s.optInt("lowStockThreshold", 5),
                assistantEnabled = s.optBoolean("assistantEnabled", true),
                assistantHour = s.optInt("assistantHour", 7),
            ),
            issues,
        )
    }
}

object WarnetOpsStore {
    private const val PREFS = "otozuku_warnetku_ops"
    private const val KEY = "ops_json"

    fun load(context: Context): WarnetOpsState {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return WarnetOpsState()
        return runCatching { WarnetOpsLogic.importJson(raw) }
            .getOrDefault(WarnetOpsState())
    }

    fun save(context: Context, ops: WarnetOpsState) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, WarnetOpsLogic.exportJson(ops)).apply()
    }
}

object WarnetOpsNotifications {
    private const val CHANNEL = "warnetku_ops"

    fun scheduleThresholds(context: Context, state: WarnetState, ops: WarnetOpsState) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        state.sessions.filter { it.status == "active" }.forEach { session ->
            val end = session.startedAt + session.plannedMinutes * 60_000L
            val points = buildList {
                if (ops.settings.notify10) add("10" to end - 10 * 60_000L)
                if (ops.settings.notify5) add("5" to end - 5 * 60_000L)
                if (ops.settings.notifyEnd) add("end" to end)
            }
            points.forEach { (kind, at) ->
                if (at <= System.currentTimeMillis()) return@forEach
                val intent = Intent(context, WarnetOpsReceiver::class.java)
                    .putExtra("session_id", session.id).putExtra("kind", kind)
                val pending = PendingIntent.getBroadcast(
                    context, (session.id + kind).hashCode(), intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                runCatching {
                    if (Build.VERSION.SDK_INT >= 31 && alarm.canScheduleExactAlarms()) {
                        alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                    } else {
                        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                    }
                }
            }
        }
    }

    fun show(context: Context, title: String, text: String, id: Int) {
        val ops = WarnetOpsStore.load(context)
        if (WarnetOpsLogic.isQuietHour(ops.settings, System.currentTimeMillis())) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Operasi WarnetKu", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "Billing, antrean, stok voucher, permintaan pelanggan" }
            )
        }
        val open = Intent(context, MainActivity::class.java)
            .putExtra("open_tab", "warnetku")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context, id, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            manager.notify(
                id,
                NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(title).setContentText(text)
                    .setContentIntent(pending).setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH).build()
            )
        }
    }
}

class WarnetOpsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("session_id") ?: return
        val kind = intent.getStringExtra("kind") ?: "end"
        val session = WarnetKuStore.load(context).sessions
            .firstOrNull { it.id == id && it.status == "active" } ?: return
        val (title, text) = when (kind) {
            "10" -> "Billing ${session.unitName} sisa 10 menit" to
                "${session.customer} · tawarkan tambah waktu"
            "5" -> "Billing ${session.unitName} sisa 5 menit" to
                "${session.customer} · siap-siap selesai"
            else -> "Billing ${session.unitName} habis" to
                "${session.customer} · ${WarnetKuLogic.rupiah(session.total)}"
        }
        WarnetOpsNotifications.show(context, title, text, (id + kind).hashCode())
    }
}
