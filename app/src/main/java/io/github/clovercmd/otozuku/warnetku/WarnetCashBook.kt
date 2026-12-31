package io.github.clovercmd.otozuku.warnetku

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

// ---- v2.4.0: pemasukan saja (tanpa pengeluaran) ----
// Total hari ini, rincian sumber, produk terlaris, history transaksi,
// minggu/bulan ini, perbandingan kemarin. Semua dari transaksi lokal/manual.

enum class CashPeriod(val label: String) {
    HARI_INI("Hari ini"), MINGGU_INI("7 hari"), BULAN_INI("Bulan ini"), SEMUA("Semua"),
}

data class ProductRank(val name: String, val count: Int, val revenue: Int)

object CashBookLogic {

    /** Nama item aman disimpan terstruktur dan tampil sama di kasir/struk/dashboard. */
    fun normalizeItemName(name: String): String =
        name.trim().replace(Regex("[|;\\r\\n]+"), " ").replace(Regex("\\s+"), " ")

    fun encodeItems(cart: List<Pair<String, Int>>): String =
        cart.mapNotNull { (name, price) ->
            val clean = normalizeItemName(name)
            if (clean.isBlank() || price <= 0) null else clean + "|" + price
        }.joinToString(";")

    fun decodeItems(items: String): List<Pair<String, Int>> =
        items.split(";").mapNotNull { part ->
            val cut = part.lastIndexOf('|')
            if (cut <= 0) return@mapNotNull null
            val price = part.substring(cut + 1).trim().toIntOrNull() ?: return@mapNotNull null
            val name = normalizeItemName(part.substring(0, cut))
            if (name.isBlank() || price <= 0) null else name to price
        }

    /**
     * Item yang ditampilkan di Dashboard/Pemasukan/Riwayat: nama + harga tiap item.
     * Transaksi lama tanpa item terstruktur jatuh ke kategori + totalnya,
     * supaya tidak ada pemasukan yang tampil hanya sebagai angka tanpa nama.
     */
    fun displayItems(tx: WarnetTransaction): List<Pair<String, Int>> {
        val items = decodeItems(tx.items)
        if (items.isNotEmpty()) return items
        if (tx.amount <= 0) return emptyList()
        val name = tx.category.ifBlank { "Lainnya" }
        return listOf(name to tx.amount)
    }

    /** Transaksi pemasukan hari ini, terbaru dulu, untuk Dashboard. */
    fun recentToday(state: WarnetState, now: Long, limit: Int = 10): List<WarnetTransaction> =
        range(CashPeriod.HARI_INI, now).let { (from, until) -> incomeIn(state, from, until) }
            .sortedByDescending { it.at }.take(limit)

    private fun startOfDay(now: Long): Long = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun range(period: CashPeriod, now: Long): Pair<Long, Long> {
        val day = 86_400_000L
        val today = startOfDay(now)
        return when (period) {
            CashPeriod.HARI_INI -> today to today + day
            CashPeriod.MINGGU_INI -> today - 6 * day to today + day
            CashPeriod.BULAN_INI -> {
                val cal = Calendar.getInstance().apply {
                    timeInMillis = now
                    set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }
                val start = cal.timeInMillis
                cal.add(Calendar.MONTH, 1)
                start to cal.timeInMillis
            }
            CashPeriod.SEMUA -> 0L to Long.MAX_VALUE
        }
    }

    private fun incomeIn(state: WarnetState, from: Long, until: Long) =
        state.transactions.filter { it.amount > 0 && it.at in from until until }

    fun total(state: WarnetState, period: CashPeriod, now: Long): Int =
        range(period, now).let { (from, until) -> incomeIn(state, from, until).sumOf { it.amount } }

    fun totalToday(state: WarnetState, now: Long): Int = total(state, CashPeriod.HARI_INI, now)

    fun countToday(state: WarnetState, now: Long): Int =
        range(CashPeriod.HARI_INI, now).let { (from, until) -> incomeIn(state, from, until).size }

    fun totalYesterday(state: WarnetState, now: Long): Int {
        val today = startOfDay(now)
        return incomeIn(state, today - 86_400_000L, today).sumOf { it.amount }
    }

    /** Selisih persen hari ini vs kemarin; null bila kemarin nol. */
    fun vsYesterdayPercent(state: WarnetState, now: Long): Int? {
        val yesterday = totalYesterday(state, now)
        if (yesterday <= 0) return null
        return ((totalToday(state, now) - yesterday) * 100) / yesterday
    }

    private fun sourceOfItem(name: String): String = when {
        name.startsWith("PC") -> "PC"
        name.startsWith("Sewa HP") -> "Sewa HP"
        name.startsWith("Voucher") -> "Voucher Wi-Fi"
        name.startsWith("Makanan") || name.startsWith("Minuman") -> "Makanan/minuman"
        name.startsWith("Print") -> "Print"
        // Item lain/custom tampil dengan namanya sendiri di rincian sumber,
        // bukan hilang jadi "Lainnya".
        else -> name
    }

    private fun sourceOfCategory(category: String, note: String = ""): String = when {
        category.contains("PC", true) || note.startsWith("PC ") -> "PC"
        category.contains("HP", true) || note.startsWith("HP ") -> "Sewa HP"
        category.contains("Voucher", true) -> "Voucher Wi-Fi"
        category.contains("Makanan", true) || category.contains("Minuman", true) -> "Makanan/minuman"
        category.contains("Print", true) -> "Print"
        else -> category.ifBlank { "Lainnya" }
    }

    /** Rincian sumber pemasukan pada periode, terbesar dulu. */
    fun bySource(state: WarnetState, period: CashPeriod, now: Long): List<Pair<String, Int>> {
        val totals = mutableMapOf<String, Int>()
        range(period, now).let { (from, until) -> incomeIn(state, from, until) }.forEach { tx ->
            val items = decodeItems(tx.items)
            if (items.isEmpty()) {
                val source = sourceOfCategory(tx.category, tx.note)
                totals[source] = (totals[source] ?: 0) + tx.amount
            } else {
                items.forEach { (name, price) ->
                    val source = sourceOfItem(name)
                    totals[source] = (totals[source] ?: 0) + price
                }
            }
        }
        return totals.entries.map { it.key to it.value }.sortedByDescending { it.second }
    }

    /** Produk terlaris dari item kasir; transaksi lama dihitung per kategori. */
    fun productRanks(state: WarnetState, period: CashPeriod, now: Long): List<ProductRank> {
        val counts = mutableMapOf<String, Int>()
        val revenue = mutableMapOf<String, Int>()
        range(period, now).let { (from, until) -> incomeIn(state, from, until) }.forEach { tx ->
            val items = decodeItems(tx.items)
            if (items.isEmpty()) {
                val name = tx.category.ifBlank { "Lainnya" }
                counts[name] = (counts[name] ?: 0) + 1
                revenue[name] = (revenue[name] ?: 0) + tx.amount
            } else {
                items.forEach { (name, price) ->
                    counts[name] = (counts[name] ?: 0) + 1
                    revenue[name] = (revenue[name] ?: 0) + price
                }
            }
        }
        return counts.keys.map { ProductRank(it, counts[it] ?: 0, revenue[it] ?: 0) }
            .sortedWith(compareByDescending<ProductRank> { it.count }.thenByDescending { it.revenue })
    }

    fun receiptNo(tx: WarnetTransaction): String {
        val fmt = SimpleDateFormat("yyMMddHHmm", Locale("id", "ID"))
        return "WJ-" + fmt.format(tx.at) + "-" + tx.id.take(4).uppercase()
    }

    /** History transaksi pemasukan, bisa dicari dan difilter periode. */
    fun history(
        state: WarnetState,
        query: String,
        period: CashPeriod,
        now: Long,
    ): List<WarnetTransaction> {
        val q = query.trim().lowercase()
        return range(period, now).let { (from, until) -> incomeIn(state, from, until) }
            .filter { tx ->
                q.isEmpty() || listOf(
                    tx.category, tx.note, tx.customer, tx.operator, tx.method,
                    receiptNo(tx),
                    decodeItems(tx.items).joinToString(" ") { "${it.first} ${it.second}" },
                    tx.amount.toString(),
                ).any { it.lowercase().contains(q) }
            }
            .sortedByDescending { it.at }
    }
}
