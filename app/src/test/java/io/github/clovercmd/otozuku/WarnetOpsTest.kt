package io.github.clovercmd.otozuku

import io.github.clovercmd.otozuku.warnetku.OpsSettings
import io.github.clovercmd.otozuku.warnetku.SmartBillingPc
import io.github.clovercmd.otozuku.warnetku.SmartBillingSnapshot
import io.github.clovercmd.otozuku.warnetku.WarnetBooking
import io.github.clovercmd.otozuku.warnetku.WarnetKuLogic
import io.github.clovercmd.otozuku.warnetku.WarnetOpsLogic
import io.github.clovercmd.otozuku.warnetku.WarnetOpsState
import io.github.clovercmd.otozuku.warnetku.WarnetSession
import io.github.clovercmd.otozuku.warnetku.WarnetShift
import io.github.clovercmd.otozuku.warnetku.WarnetState
import io.github.clovercmd.otozuku.warnetku.WarnetTransaction
import io.github.clovercmd.otozuku.warnetku.WarnetUnitKind
import io.github.clovercmd.otozuku.warnetku.WarnetVoucher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class WarnetOpsTest {
    private fun snapshot(
        source: String, schema: Boolean = false, commands: Boolean = false,
    ) = SmartBillingSnapshot(
        bridgeVersion = "2.2.0", bridgeId = "b", bridgeName = "Bridge",
        source = source, smartBillingFound = source == "smart_billing",
        databaseStatus = "", schemaRecognized = schema, diagnostic = "",
        pcs = (1..7).map {
            SmartBillingPc(
                id = "$it", name = "PC $it",
                status = if (it == 1) "active" else "free",
                packageName = if (it == 1) "1 jam" else "",
                remainingSeconds = if (it == 1) 300 else 0,
                amount = if (it == 1) 3000 else 0,
            )
        },
        activeSessions = 1, transactionsToday = 1, revenueToday = 3000,
        timestamp = "", readOnly = !commands, commandsEnabled = commands,
    )

    @Test
    fun pcMapFromSnapshotMarksEnding() {
        val cells = WarnetOpsLogic.pcMap(WarnetState(), snapshot("simulation"), 0)
        assertEquals(7, cells.size)
        assertEquals("ending", cells[0].status)
        assertEquals("free", cells[1].status)
        assertEquals("simulasi", cells[0].source)
    }

    @Test
    fun commandGateLocksUnverifiedLive() {
        assertEquals("manual", WarnetOpsLogic.commandGate(null))
        assertEquals("simulasi", WarnetOpsLogic.commandGate(snapshot("simulation")))
        assertEquals("locked", WarnetOpsLogic.commandGate(snapshot("smart_billing")))
        assertEquals(
            "locked",
            WarnetOpsLogic.commandGate(snapshot("smart_billing", schema = true)),
        )
        assertEquals(
            "live",
            WarnetOpsLogic.commandGate(
                snapshot("smart_billing", schema = true, commands = true)
            ),
        )
    }

    @Test
    fun lowStockUsesPresetsAndThreshold() {
        val state = WarnetState(
            vouchers = listOf(
                WarnetVoucher("1", "A", 240, 2000),
                WarnetVoucher("2", "B", 240, 2000),
            )
        )
        val low = WarnetOpsLogic.lowStockVouchers(state, 5)
        assertTrue(low.contains(240 to 2))
        // Durasi yang belum pernah diisi stoknya tidak diperingatkan.
        assertTrue(low.none { it.first == 1440 })
    }

    @Test
    fun lowStockSilentWhenVouchersNeverStocked() {
        // Kasir PC saja, voucher belum pernah diinput: tidak ada peringatan.
        assertTrue(WarnetOpsLogic.lowStockVouchers(WarnetState(), 5).isEmpty())
    }

    @Test
    fun shiftRecapAndDifference() {
        val start = 1_000_000L
        val state = WarnetState(
            transactions = listOf(
                WarnetTransaction("t1", start + 1000, "Kasir", 10_000, "Tunai", ""),
                WarnetTransaction("t2", start + 2000, "Kasir", 5_000, "QRIS", ""),
                WarnetTransaction("t3", start - 5000, "Kasir", 99_000, "Tunai", ""),
            )
        )
        val shift = WarnetShift(
            operator = "Fikri", startedAt = start, openingCash = 20_000,
            endedAt = start + 10_000, countedCash = 29_000,
        )
        assertEquals(15_000, WarnetOpsLogic.shiftRevenue(state, shift, shift.endedAt))
        assertEquals(30_000, WarnetOpsLogic.shiftExpectedCash(state, shift, shift.endedAt))
        assertEquals(-1_000, WarnetOpsLogic.shiftDifference(state, shift))
    }

    @Test
    fun quietHoursWrapMidnight() {
        val settings = OpsSettings(quietEnabled = true, quietStartHour = 23, quietEndHour = 6)
        fun at(hour: Int) = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
        }.timeInMillis
        assertTrue(WarnetOpsLogic.isQuietHour(settings, at(23)))
        assertTrue(WarnetOpsLogic.isQuietHour(settings, at(2)))
        assertFalse(WarnetOpsLogic.isQuietHour(settings, at(12)))
    }

    @Test
    fun dueThresholds() {
        val now = 10_000_000L
        val session = WarnetSession(
            id = "s", kind = WarnetUnitKind.PC, unitId = "PC 1", unitName = "PC 1",
            customer = "Budi", startedAt = now - 56 * 60_000L,
            plannedMinutes = 60, price = 3000,
        )
        assertEquals(
            listOf("5"),
            WarnetOpsLogic.dueThresholds(session, now, OpsSettings()),
        )
    }

    @Test
    fun bookingQueueOrderAndCustomerCode() {
        val ops = WarnetOpsState(
            bookings = listOf(
                WarnetBooking(id = "2", customer = "B", createdAt = 200),
                WarnetBooking(id = "1", customer = "A", createdAt = 100),
                WarnetBooking(id = "3", customer = "C", createdAt = 50, status = "done"),
            )
        )
        assertEquals(
            listOf("A", "B"),
            WarnetOpsLogic.waitingBookings(ops).map { it.customer },
        )
        assertEquals(
            "PC 7",
            WarnetOpsLogic.parseCustomerCode(WarnetOpsLogic.customerCode("PC 7")),
        )
    }

    @Test
    fun opsJsonRoundTrip() {
        val ops = WarnetOpsState(
            bookings = listOf(WarnetBooking(customer = "A", favoritePc = "PC 7")),
            shifts = listOf(WarnetShift(operator = "Fikri", openingCash = 50_000)),
            deviceIssues = mapOf("PC 2" to "mouse rusak"),
        )
        val restored = WarnetOpsLogic.importJson(WarnetOpsLogic.exportJson(ops))
        assertEquals("PC 7", restored.bookings[0].favoritePc)
        assertEquals(50_000, restored.shifts[0].openingCash)
        assertEquals("mouse rusak", restored.deviceIssues["PC 2"])
        assertEquals(7, WarnetKuLogic.pcNames(WarnetState().settings).size)
    }
}
