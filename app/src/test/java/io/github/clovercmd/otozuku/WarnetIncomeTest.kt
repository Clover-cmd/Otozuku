package io.github.clovercmd.otozuku

import io.github.clovercmd.otozuku.warnetku.CashBookLogic
import io.github.clovercmd.otozuku.warnetku.CashPeriod
import io.github.clovercmd.otozuku.warnetku.WarnetState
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
}
