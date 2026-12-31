package io.github.clovercmd.otozuku

import io.github.clovercmd.otozuku.warnetku.AssistantLogic
import io.github.clovercmd.otozuku.warnetku.ChangeLogic
import io.github.clovercmd.otozuku.warnetku.FinancePeriod
import io.github.clovercmd.otozuku.warnetku.WarnetFinanceLogic
import io.github.clovercmd.otozuku.warnetku.WarnetOpsState
import io.github.clovercmd.otozuku.warnetku.WarnetSession
import io.github.clovercmd.otozuku.warnetku.WarnetShift
import io.github.clovercmd.otozuku.warnetku.WarnetState
import io.github.clovercmd.otozuku.warnetku.WarnetTransaction
import io.github.clovercmd.otozuku.warnetku.WarnetUnitKind
import io.github.clovercmd.otozuku.warnetku.WarnetVoucher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class WarnetFinanceTest {
    private val now: Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 31, 12, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val day = 86_400_000L

    private fun state() = WarnetState(
        sessions = listOf(
            WarnetSession("s1", WarnetUnitKind.PC, "pc1", "PC 1", "A", now - day, 60, 3000, "done", now - day + 3600000, "Tunai", 3000, 3000),
            WarnetSession("s2", WarnetUnitKind.PC, "pc1", "PC 1", "B", now - 2 * day, 120, 5000, "done", now, "Tunai", 5000, 5000),
            WarnetSession("s3", WarnetUnitKind.PC, "pc2", "PC 2", "C", now - day, 60, 3000, "done", now, "Tunai", 3000, 3000),
        ),
        vouchers = listOf(
            WarnetVoucher("v1", "AAA", 240, 2000, "sold", "A", "Tunai", now - day),
            WarnetVoucher("v2", "BBB", 240, 2000, "sold", "B", "Tunai", now - day),
            WarnetVoucher("v3", "CCC", 1440, 5000, "sold", "C", "QRIS", now - day),
        ),
        transactions = listOf(
            WarnetTransaction("t1", now - day, "Kasir", 13000, "Tunai", "kemarin"),
            WarnetTransaction("t2", now, "Kasir", 5000, "QRIS", "hari ini"),
            WarnetTransaction("t3", now - 40 * day, "Kasir", 20000, "Tunai", "bulan lalu"),
        ),
    )

    @Test
    fun bucketsAndRanks() {
        val daily = WarnetFinanceLogic.buckets(state(), FinancePeriod.HARIAN, now)
        assertEquals(7, daily.size)
        assertEquals(5000, daily.last().revenue)
        assertEquals(13000, daily[daily.size - 2].revenue)
        assertEquals(8, WarnetFinanceLogic.buckets(state(), FinancePeriod.MINGGUAN, now).size)
        val monthly = WarnetFinanceLogic.buckets(state(), FinancePeriod.BULANAN, now)
        assertEquals(6, monthly.size)
        assertEquals(18000, monthly.last().revenue)
        assertEquals("PC 1", WarnetFinanceLogic.pcRanks(state()).first().label)
        assertEquals(2, WarnetFinanceLogic.pcRanks(state()).first().count)
        assertEquals("Voucher 4 jam", WarnetFinanceLogic.voucherRanks(state()).first().label)
        assertTrue(WarnetFinanceLogic.busyHours(state()).sum() >= 6)
    }

    @Test
    fun operatorRanksAndCsv() {
        val ops = WarnetOpsState(shifts = listOf(
            WarnetShift("sh1", "Fikri", now - day - 3600000, 0, now - day + 3600000),
            WarnetShift("sh2", "Budi", now - 3600000, 0, now + 3600000),
        ))
        val ranks = WarnetFinanceLogic.operatorRanks(state(), ops, now)
        assertEquals("Fikri", ranks.first().label)
        assertEquals(13000, ranks.first().revenue)
        val csv = WarnetFinanceLogic.reportCsv(state(), ops, now)
        assertTrue(csv.contains("PC terlaris"))
        assertTrue(csv.contains("Semua transaksi"))
        assertTrue(WarnetFinanceLogic.reportText(state(), ops, now).contains("LAPORAN KEUANGAN"))
    }

    @Test
    fun changeCalculator() {
        assertEquals(7000, ChangeLogic.change(13000, 20000))
        assertEquals(listOf(5000 to 1, 2000 to 1), ChangeLogic.breakdown(7000))
        assertEquals(listOf(50000 to 1, 20000 to 1, 5000 to 1, 2000 to 1, 1000 to 1, 500 to 1, 200 to 2, 100 to 1),
            ChangeLogic.breakdown(78900))
        assertTrue(ChangeLogic.breakdown(0).isEmpty())
        val quick = ChangeLogic.quickAmounts(13000)
        assertEquals(13000, quick.first())
        assertTrue(quick.contains(20000))
        assertTrue(quick.all { it >= 13000 })
    }

    @Test
    fun assistantSummary() {
        val ops = WarnetOpsState(deviceIssues = mapOf("PC 3" to "mouse rusak"))
        val summary = AssistantLogic.summary(state(), ops, null, null, now)
        assertTrue(summary.lines.any { it.contains("kemarin") && it.contains("Rp13.000") })
        assertTrue(summary.lines.any { it.contains("PC 3") })
        assertTrue(summary.lines.any { it.contains("voucher", ignoreCase = true) })
        assertTrue(summary.promoSuggestion.isNotBlank())
    }
}
