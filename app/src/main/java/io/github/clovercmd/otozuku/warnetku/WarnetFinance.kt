package io.github.clovercmd.otozuku.warnetku

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

// ---- Laporan keuangan, kalkulator kembalian, asisten operator, internet ----

data class FinanceBucket(val label: String, val revenue: Int, val transactions: Int)
data class FinanceRank(val label: String, val count: Int, val revenue: Int)

enum class FinancePeriod { HARIAN, MINGGUAN, BULANAN }

object WarnetFinanceLogic {

    private fun startOfDay(at: Long): Long = Calendar.getInstance().apply {
        timeInMillis = at
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun revenueBetween(state: WarnetState, from: Long, until: Long): Int =
        state.transactions.filter { it.at in from until until && it.amount > 0 }
            .sumOf { it.amount }

    /** Grafik pendapatan: 7 hari, 8 minggu, atau 6 bulan terakhir. */
    fun buckets(state: WarnetState, period: FinancePeriod, now: Long): List<FinanceBucket> {
        val day = 86_400_000L
        val fmt = SimpleDateFormat(
            when (period) {
                FinancePeriod.HARIAN -> "EEE dd/MM"
                FinancePeriod.MINGGUAN -> "'Mg' dd/MM"
                FinancePeriod.BULANAN -> "MMM yyyy"
            }, Locale("id", "ID")
        )
        val spans: List<Pair<Long, Long>> = when (period) {
            FinancePeriod.HARIAN -> (6 downTo 0).map { back ->
                val start = startOfDay(now - back * day); start to start + day
            }
            FinancePeriod.MINGGUAN -> (7 downTo 0).map { back ->
                val start = startOfDay(now - back * 7 * day); start to start + 7 * day
            }
            FinancePeriod.BULANAN -> (5 downTo 0).map { back ->
                val cal = Calendar.getInstance().apply {
                    timeInMillis = now
                    set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    add(Calendar.MONTH, -back)
                }
                val start = cal.timeInMillis
                cal.add(Calendar.MONTH, 1)
                start to cal.timeInMillis
            }
        }
        return spans.map { (from, until) ->
            val tx = state.transactions.filter { it.at in from until until && it.amount > 0 }
            FinanceBucket(fmt.format(from), tx.sumOf { it.amount }, tx.size)
        }
    }

    fun categoryRanks(state: WarnetState, from: Long, until: Long): List<FinanceRank> =
        state.transactions.filter { it.at in from until until && it.amount > 0 }
            .groupBy { it.category.ifBlank { "Lainnya" } }
            .map { (label, tx) -> FinanceRank(label, tx.size, tx.sumOf { it.amount }) }
            .sortedByDescending { it.revenue }

    /** PC terlaris dari sesi tercatat (manual/lokal). */
    fun pcRanks(state: WarnetState): List<FinanceRank> =
        state.sessions.filter { it.kind == WarnetUnitKind.PC }
            .groupBy { it.unitName }
            .map { (label, sessions) ->
                FinanceRank(label, sessions.size, sessions.sumOf { maxOf(it.total, it.price) })
            }.sortedWith(compareByDescending<FinanceRank> { it.count }.thenByDescending { it.revenue })

    /** Histogram jam ramai 0-23 dari sesi + transaksi. */
    fun busyHours(state: WarnetState): List<Int> {
        val hours = IntArray(24)
        (state.sessions.map { it.startedAt } + state.transactions.map { it.at })
            .filter { it > 0 }
            .forEach {
                val hour = Calendar.getInstance().apply { timeInMillis = it }
                    .get(Calendar.HOUR_OF_DAY)
                hours[hour]++
            }
        return hours.toList()
    }

    fun voucherRanks(state: WarnetState): List<FinanceRank> =
        state.vouchers.filter { it.soldAt > 0 }
            .groupBy { it.durationMinutes }
            .map { (duration, sold) ->
                FinanceRank(
                    "Voucher ${WarnetKuLogic.voucherLabel(duration)}",
                    sold.size, sold.sumOf { it.price },
                )
            }.sortedByDescending { it.count }

    /**
     * Operator terbaik: pendapatan selama jendela shift masing-masing.
     * Atribusi berbasis waktu transaksi, bukan cap operator per transaksi.
     */
    fun operatorRanks(state: WarnetState, ops: WarnetOpsState, now: Long): List<FinanceRank> =
        ops.shifts.groupBy { it.operator.ifBlank { "Operator" } }
            .map { (label, shifts) ->
                val revenue = shifts.sumOf { shift ->
                    WarnetOpsLogic.shiftRevenue(
                        state, shift, if (shift.endedAt > 0) shift.endedAt else now
                    )
                }
                FinanceRank(label, shifts.size, revenue)
            }.sortedByDescending { it.revenue }

    fun reportCsv(state: WarnetState, ops: WarnetOpsState, now: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale("id", "ID"))
        fun esc(value: String) = "\"" + value.replace("\"", "\"\"") + "\""
        return buildString {
            appendLine("Laporan Keuangan Warnet Jemi (WarnetKu di Otozuku)")
            appendLine("Dibuat,${esc(fmt.format(now))}")
            appendLine("Catatan,Data transaksi lokal/manual WarnetKu; Smart Billing live hanya bila terverifikasi")
            appendLine()
            appendLine("Pendapatan harian 7 hari")
            appendLine("Periode,Pendapatan,Transaksi")
            buckets(state, FinancePeriod.HARIAN, now).forEach {
                appendLine("${esc(it.label)},${it.revenue},${it.transactions}")
            }
            appendLine()
            appendLine("Pendapatan mingguan 8 minggu")
            appendLine("Periode,Pendapatan,Transaksi")
            buckets(state, FinancePeriod.MINGGUAN, now).forEach {
                appendLine("${esc(it.label)},${it.revenue},${it.transactions}")
            }
            appendLine()
            appendLine("Pendapatan bulanan 6 bulan")
            appendLine("Periode,Pendapatan,Transaksi")
            buckets(state, FinancePeriod.BULANAN, now).forEach {
                appendLine("${esc(it.label)},${it.revenue},${it.transactions}")
            }
            appendLine()
            appendLine("PC terlaris")
            appendLine("PC,Sesi,Pendapatan")
            pcRanks(state).forEach { appendLine("${esc(it.label)},${it.count},${it.revenue}") }
            appendLine()
            appendLine("Voucher terlaris")
            appendLine("Voucher,Terjual,Pendapatan")
            voucherRanks(state).forEach {
                appendLine("${esc(it.label)},${it.count},${it.revenue}")
            }
            appendLine()
            appendLine("Operator (pendapatan selama shift)")
            appendLine("Operator,Shift,Pendapatan")
            operatorRanks(state, ops, now).forEach {
                appendLine("${esc(it.label)},${it.count},${it.revenue}")
            }
            appendLine()
            appendLine("Jam ramai (jumlah sesi+transaksi per jam)")
            appendLine("Jam,Jumlah")
            busyHours(state).forEachIndexed { hour, count -> appendLine("$hour,$count") }
            appendLine()
            appendLine("Semua transaksi")
            appendLine("Waktu,Kategori,Jumlah,Metode,Catatan")
            state.transactions.sortedByDescending { it.at }.forEach {
                appendLine(
                    "${esc(fmt.format(it.at))},${esc(it.category)},${it.amount}," +
                        "${esc(it.method)},${esc(it.note)}"
                )
            }
        }
    }

    fun reportText(state: WarnetState, ops: WarnetOpsState, now: Long): String {
        val fmt = SimpleDateFormat("EEEE, dd MMMM yyyy HH:mm", Locale("id", "ID"))
        val today = revenueBetween(state, startOfDay(now), startOfDay(now) + 86_400_000L)
        val week = buckets(state, FinancePeriod.HARIAN, now).sumOf { it.revenue }
        val month = buckets(state, FinancePeriod.BULANAN, now).lastOrNull()?.revenue ?: 0
        return buildString {
            appendLine("LAPORAN KEUANGAN WARNET JEMI")
            appendLine(fmt.format(now))
            appendLine("Data lokal/manual WarnetKu")
            appendLine("--------------------------------")
            appendLine("Hari ini : ${WarnetKuLogic.rupiah(today)}")
            appendLine("7 hari   : ${WarnetKuLogic.rupiah(week)}")
            appendLine("Bulan ini: ${WarnetKuLogic.rupiah(month)}")
            appendLine()
            appendLine("Harian 7 hari:")
            buckets(state, FinancePeriod.HARIAN, now).forEach {
                appendLine("${it.label}  ${WarnetKuLogic.rupiah(it.revenue)}  (${it.transactions} trx)")
            }
            appendLine()
            appendLine("PC terlaris:")
            pcRanks(state).take(7).forEach {
                appendLine("${it.label}  ${it.count} sesi  ${WarnetKuLogic.rupiah(it.revenue)}")
            }
            appendLine()
            appendLine("Voucher terlaris:")
            voucherRanks(state).forEach {
                appendLine("${it.label}  ${it.count} terjual  ${WarnetKuLogic.rupiah(it.revenue)}")
            }
            appendLine()
            appendLine("Operator terbaik (selama shift):")
            operatorRanks(state, ops, now).forEach {
                appendLine("${it.label}  ${it.count} shift  ${WarnetKuLogic.rupiah(it.revenue)}")
            }
            val busy = busyHours(state)
            val peak = busy.indices.maxByOrNull { busy[it] }
            if (peak != null && busy[peak] > 0) {
                appendLine()
                appendLine("Jam teramai tercatat: ${peak.toString().padStart(2, '0')}.00")
            }
        }
    }
}

// ---- Kalkulator kembalian ----

object ChangeLogic {
    val denominations = listOf(
        100_000, 50_000, 20_000, 10_000, 5_000, 2_000, 1_000, 500, 200, 100,
    )

    fun change(total: Int, paid: Int): Int = paid - total

    /** Saran pecahan kembalian, greedy dari pecahan terbesar. */
    fun breakdown(amount: Int): List<Pair<Int, Int>> {
        var rest = amount
        return denominations.mapNotNull { denom ->
            val count = if (rest >= denom) rest / denom else 0
            if (count > 0) {
                rest -= count * denom
                denom to count
            } else null
        }
    }

    /** Tombol nominal cepat: pas, lalu pembulatan ke atas yang masuk akal. */
    fun quickAmounts(total: Int): List<Int> {
        if (total <= 0) return listOf(5_000, 10_000, 20_000, 50_000, 100_000)
        val rounds = listOf(1_000, 2_000, 5_000, 10_000, 20_000, 50_000, 100_000)
            .map { step -> ((total + step - 1) / step) * step }
        return (listOf(total) + rounds + listOf(50_000, 100_000))
            .filter { it >= total }.distinct().sorted().take(6)
    }
}

// ---- Pantau internet (data dari Bridge) ----

data class InternetProbe(
    val at: String,
    val status: String,
    val pingMs: Double = 0.0,
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
)

data class InternetStatus(
    val status: String = "unknown",
    val pingMs: Double = 0.0,
    val jitterMs: Double = 0.0,
    val dnsOk: Boolean = false,
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val checkedAt: String = "",
    val detail: String = "",
    val method: String = "",
    val history: List<InternetProbe> = emptyList(),
) {
    val label: String get() = when (status) {
        "online" -> "Online"
        "slow" -> "Lemot"
        "offline" -> "Putus"
        else -> "Belum diukur"
    }
}

object InternetStore {
    private const val PREFS = "otozuku_warnetku_internet"
    private const val KEY = "history_json"
    private const val MAX = 50

    fun load(context: Context): List<InternetProbe> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                val o = array.optJSONObject(i) ?: JSONObject()
                InternetProbe(
                    o.optString("at"), o.optString("status"),
                    o.optDouble("pingMs"), o.optDouble("downloadMbps"),
                    o.optDouble("uploadMbps"),
                )
            }
        }.getOrDefault(emptyList())
    }

    /** Simpan probe baru dari snapshot Bridge; beri tahu bila status berubah buruk. */
    fun record(context: Context, internet: InternetStatus): Boolean {
        if (internet.checkedAt.isBlank()) return false
        val history = load(context)
        if (history.lastOrNull()?.at == internet.checkedAt) return false
        val previous = history.lastOrNull()?.status
        val next = (history + InternetProbe(
            internet.checkedAt, internet.status, internet.pingMs,
            internet.downloadMbps, internet.uploadMbps,
        )).takeLast(MAX)
        val array = JSONArray()
        next.forEach {
            array.put(JSONObject().put("at", it.at).put("status", it.status)
                .put("pingMs", it.pingMs).put("downloadMbps", it.downloadMbps)
                .put("uploadMbps", it.uploadMbps))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, array.toString()).apply()
        val worsened = previous != null && previous != internet.status &&
            internet.status in setOf("offline", "slow")
        if (worsened) {
            WarnetOpsNotifications.show(
                context,
                if (internet.status == "offline") "Internet warnet putus" else "Internet warnet lemot",
                internet.detail.ifBlank { "Cek koneksi PC kasir." },
                991002,
            )
        }
        return true
    }
}

// ---- Asisten operator ----

data class AssistantSummary(
    val lines: List<String>,
    val promoSuggestion: String,
)

object AssistantLogic {
    fun summary(
        state: WarnetState,
        ops: WarnetOpsState,
        snapshot: SmartBillingSnapshot?,
        internet: InternetStatus?,
        now: Long,
    ): AssistantSummary {
        val day = 86_400_000L
        val todayStart = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val yesterday = WarnetFinanceLogic.revenueBetween(state, todayStart - day, todayStart)
        val today = WarnetFinanceLogic.revenueBetween(state, todayStart, todayStart + day)
        val lines = mutableListOf<String>()
        lines += "Pendapatan kemarin ${WarnetKuLogic.rupiah(yesterday)}, hari ini sejauh ini ${WarnetKuLogic.rupiah(today)} (data lokal/manual)."

        val problems = mutableListOf<String>()
        ops.deviceIssues.filterValues { it.isNotBlank() }
            .forEach { (pc, issue) -> problems += "$pc: $issue" }
        snapshot?.health?.filter { !it.online }?.forEach { problems += "${it.name} offline" }
        snapshot?.pcs?.filter { it.status == "offline" }
            ?.forEach { problems += "${it.name} offline" }
        val ending = WarnetOpsLogic.pcMap(state, snapshot, now)
            .filter { it.status == "ending" }.map { it.name }
        if (ending.isNotEmpty()) problems += "Billing hampir habis: ${ending.joinToString()}"
        lines += if (problems.isEmpty()) "Tidak ada PC bermasalah tercatat."
        else "PC perlu perhatian: ${problems.distinct().joinToString("; ")}."

        val low = WarnetOpsLogic.lowStockVouchers(state, ops.settings.lowStockThreshold)
        lines += if (low.isEmpty()) "Stok voucher aman di atas ${ops.settings.lowStockThreshold} per durasi."
        else "Stok voucher menipis: " + low.joinToString {
            "${WarnetKuLogic.voucherLabel(it.first)} sisa ${it.second}"
        } + ". Siapkan kode baru."

        // Jam ramai hari ini: pola jam yang sama pada hari yang sama pekan lalu,
        // fallback histogram keseluruhan.
        val weekday = Calendar.getInstance().apply { timeInMillis = now }
            .get(Calendar.DAY_OF_WEEK)
        val sameDay = (state.sessions.map { it.startedAt } + state.transactions.map { it.at })
            .filter { it > 0 && Calendar.getInstance().apply { timeInMillis = it }
                .get(Calendar.DAY_OF_WEEK) == weekday }
        val source = if (sameDay.size >= 5) sameDay
        else state.sessions.map { it.startedAt } + state.transactions.map { it.at }
        val hours = IntArray(24)
        source.filter { it > 0 }.forEach {
            hours[Calendar.getInstance().apply { timeInMillis = it }
                .get(Calendar.HOUR_OF_DAY)]++
        }
        val peak = hours.indices.maxByOrNull { hours[it] }
        val quiet = (8..22).minByOrNull { hours[it] }
        if (peak != null && hours[peak] > 0) {
            lines += "Perkiraan jam ramai hari ini sekitar ${peak.toString().padStart(2, '0')}.00" +
                if (sameDay.size >= 5) " (pola hari yang sama)." else " (pola keseluruhan, data masih sedikit)."
        } else {
            lines += "Data jam ramai belum cukup; catat transaksi beberapa hari agar perkiraan akurat."
        }

        internet?.let {
            lines += "Internet warnet: ${it.label}" +
                if (it.checkedAt.isNotBlank()) " (terakhir dicek Bridge ${it.checkedAt})." else "."
        } ?: run { lines += "Internet belum terpantau; sambungkan Bridge di PC kasir." }

        val activePc = WarnetOpsLogic.pcMap(state, snapshot, now)
            .count { it.status == "active" || it.status == "ending" }
        val promo = when {
            quiet != null && hours[quiet] == 0 ->
                "Jam ${quiet.toString().padStart(2, '0')}.00 cenderung kosong: coba promo bonus 15 menit untuk paket 2 jam di jam itu."
            activePc <= 2 ->
                "Baru $activePc dari ${state.settings.pcCount} PC terpakai: tawarkan paket 2 jam ${WarnetKuLogic.rupiah(state.settings.pcPrice2Hours)} ke pelanggan yang baru datang."
            low.isNotEmpty() ->
                "Dorong voucher ${WarnetKuLogic.voucherLabel(low.first().first)} sebelum stok habis, sekalian siapkan kode pengganti."
            else ->
                "Warnet cukup ramai; jaga antrean dan tawarkan tambah waktu sebelum billing habis."
        }
        return AssistantSummary(lines, promo)
    }

    fun scheduleMorning(context: Context, ops: WarnetOpsState) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, AssistantReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context, 991003, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (!ops.settings.assistantEnabled) {
            alarm.cancel(pending)
            return
        }
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, ops.settings.assistantHour.coerceIn(0, 23))
            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        runCatching {
            if (Build.VERSION.SDK_INT >= 31 && alarm.canScheduleExactAlarms()) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
            } else {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
            }
        }
    }
}

class AssistantReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val state = WarnetKuStore.load(context)
        val ops = WarnetOpsStore.load(context)
        val summary = AssistantLogic.summary(state, ops, null, null, System.currentTimeMillis())
        WarnetOpsNotifications.show(
            context, "Asisten operator Warnet Jemi",
            summary.lines.firstOrNull().orEmpty() + " " + summary.promoSuggestion,
            991004,
        )
        AssistantLogic.scheduleMorning(context, ops)
    }
}
