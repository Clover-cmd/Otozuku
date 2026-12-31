package io.github.clovercmd.otozuku

import io.github.clovercmd.otozuku.warnetku.CashBookLogic
import io.github.clovercmd.otozuku.warnetku.CashPeriod
import io.github.clovercmd.otozuku.warnetku.WarnetState
import io.github.clovercmd.otozuku.warnetku.WarnetKuLogic
import io.github.clovercmd.otozuku.warnetku.WarnetTransaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class WarnetIncomeTest {
    private val now: Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 31, 12, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val day = 86_400_000L

    private fun state() = WarnetState(
        transactions = listOf(
            WarnetTransaction(
                "t1", now, "Kasir", 8000, "Tunai", "A", customer = "Andi",
                items = CashBookLogic.encodeItems(listOf("PC 2 jam" to 5000, "Minuman" to 3000)),
            ),
            WarnetTransaction(
                "t2", now, "Kasir", 2000, "QRIS", "B",
                items = CashBookLogic.encodeItems(listOf("Voucher 4 jam" to 2000)),
            ),
            WarnetTransaction("t3", now - day, "Billing PC", 5000, "Tunai", "kemarin"),
            WarnetTransaction("t4", now, "Kasir", -9999, "Tunai", "bukan pemasukan"),
        ),
    )

    @Test
    fun incomeOnlyTotals() {
        val s = state()
        assertEquals(10_000, CashBookLogic.totalToday(s, now))
        assertEquals(5_000, CashBookLogic.totalYesterday(s, now))
        assertEquals(100, CashBookLogic.vsYesterdayPercent(s, now))
        assertEquals(15_000, CashBookLogic.total(s, CashPeriod.MINGGU_INI, now))
        assertEquals(15_000, CashBookLogic.total(s, CashPeriod.BULAN_INI, now))
    }

    @Test
    fun sourcesRanksHistory() {
        val s = state()
        val sources = CashBookLogic.bySource(s, CashPeriod.HARI_INI, now).toMap()
        assertEquals(5000, sources["PC"])
        assertEquals(3000, sources["Makanan/minuman"])
        assertEquals(2000, sources["Voucher Wi-Fi"])
        val ranks = CashBookLogic.productRanks(s, CashPeriod.HARI_INI, now)
        assertTrue(ranks.any { it.name == "PC 2 jam" && it.revenue == 5000 })
        assertEquals(1, CashBookLogic.history(s, "andi", CashPeriod.HARI_INI, now).size)
        assertEquals(2, CashBookLogic.history(s, "", CashPeriod.HARI_INI, now).size)
    }

    @Test
    fun cashierCheckoutSyncsDashboardIncomeHistorySourcesAndRanks() {
        val before = state()
        val checkout = WarnetTransaction(
            "checkout", now, "Kasir", 7000, "Tunai", "PC 1 jam, Minuman",
            customer = "Budi",
            items = CashBookLogic.encodeItems(listOf("PC 1 jam" to 3000, "Minuman" to 4000)),
        )
        val after = before.copy(transactions = listOf(checkout) + before.transactions)
        // Dashboard, tab Pemasukan, dan notifikasi membaca total yang sama.
        assertEquals(CashBookLogic.totalToday(after, now), WarnetKuLogic.revenueToday(after, now))
        assertEquals(17_000, CashBookLogic.totalToday(after, now))
        assertEquals(3, CashBookLogic.countToday(after, now))
        assertEquals(8000, CashBookLogic.bySource(after, CashPeriod.HARI_INI, now).toMap()["PC"])
        assertTrue(CashBookLogic.productRanks(after, CashPeriod.HARI_INI, now).any { it.name == "PC 1 jam" })
        assertEquals(1, CashBookLogic.history(after, "budi", CashPeriod.HARI_INI, now).size)
    }

    @Test
    fun legacyExtendTransactionCountsAsPcSource() {
        val s = WarnetState(transactions = listOf(
            WarnetTransaction("x", now, "Tambah waktu", 3000, "Tunai", "PC 3 · +60 menit"),
        ))
        assertEquals(3000, CashBookLogic.bySource(s, CashPeriod.HARI_INI, now).toMap()["PC"])
    }
}
