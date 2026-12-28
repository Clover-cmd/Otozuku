package io.github.clovercmd.otozuku

import io.github.clovercmd.otozuku.warnetku.WarnetKuLogic
import io.github.clovercmd.otozuku.warnetku.WarnetSession
import io.github.clovercmd.otozuku.warnetku.WarnetSettings
import io.github.clovercmd.otozuku.warnetku.WarnetState
import io.github.clovercmd.otozuku.warnetku.WarnetTransaction
import io.github.clovercmd.otozuku.warnetku.WarnetUnitKind
import io.github.clovercmd.otozuku.warnetku.WarnetVoucher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class WarnetKuTest {

    /** Epoch millis for a local date/time, so "today"/hour logic is timezone-safe in tests. */
    private fun localMillis(
        year: Int, month: Int, day: Int, hour: Int, minute: Int = 0
    ): Long = Calendar.getInstance().apply {
        clear()
        set(year, month - 1, day, hour, minute, 0)
    }.timeInMillis

    private fun session(
        id: String = "s1",
        startedAt: Long = 1_000_000L,
        plannedMinutes: Int = 60,
        status: String = "active"
    ) = WarnetSession(
        id = id,
        kind = WarnetUnitKind.PC,
        unitId = "pc-1",
        unitName = "PC 1",
        customer = "Budi",
        startedAt = startedAt,
        plannedMinutes = plannedMinutes,
        price = 3000,
        status = status
    )

    // ---- Preset harga persis ----

    @Test
    fun defaultSettingsMatchExactPresets() {
        val settings = WarnetSettings()
        assertEquals(7, settings.pcCount)
        assertEquals(3000, settings.pcPrice1Hour)
        assertEquals(5000, settings.pcPrice2Hours)
        assertEquals(3000, settings.phonePrice1Hour)
        assertEquals(5000, settings.phonePrice2Hours)
        assertEquals(2000, settings.voucherPrice4Hours)
        assertEquals(5000, settings.voucherPrice1Day)
        assertEquals(10000, settings.voucherPrice3Days)
        assertEquals(18000, settings.voucherPrice7Days)
    }

    @Test
    fun defaultStateHasSevenPcsOnePhoneAndNoData() {
        val state = WarnetKuLogic.defaultState()
        assertEquals(WarnetSettings(), state.settings)
        assertEquals(listOf("HP 1"), state.phoneUnits)
        assertTrue(state.sessions.isEmpty())
        assertTrue(state.vouchers.isEmpty())
        assertTrue(state.transactions.isEmpty())
        assertEquals(7, WarnetKuLogic.pcNames(state.settings).size)
    }

    @Test
    fun pcNamesAreNumberedFromOne() {
        assertEquals(
            listOf("PC 1", "PC 2", "PC 3", "PC 4", "PC 5", "PC 6", "PC 7"),
            WarnetKuLogic.pcNames(WarnetSettings())
        )
        assertEquals(
            listOf("PC 1", "PC 2", "PC 3"),
            WarnetKuLogic.pcNames(WarnetSettings(pcCount = 3))
        )
        assertEquals(listOf("PC 1"), WarnetKuLogic.pcNames(WarnetSettings(pcCount = 1)))
    }

    // ---- Harga rental PC / HP ----

    @Test
    fun rentalPricePcOneAndTwoHours() {
        val settings = WarnetSettings()
        assertEquals(3000, WarnetKuLogic.rentalPrice(WarnetUnitKind.PC, 60, settings))
        assertEquals(5000, WarnetKuLogic.rentalPrice(WarnetUnitKind.PC, 120, settings))
    }

    @Test
    fun rentalPricePhoneOneAndTwoHours() {
        val settings = WarnetSettings()
        assertEquals(3000, WarnetKuLogic.rentalPrice(WarnetUnitKind.PHONE, 60, settings))
        assertEquals(5000, WarnetKuLogic.rentalPrice(WarnetUnitKind.PHONE, 120, settings))
    }

    @Test
    fun rentalPriceUsesConfiguredSettingsPerKind() {
        val settings = WarnetSettings(
            pcPrice1Hour = 4000, pcPrice2Hours = 7000,
            phonePrice1Hour = 2500, phonePrice2Hours = 4500
        )
        assertEquals(4000, WarnetKuLogic.rentalPrice(WarnetUnitKind.PC, 60, settings))
        assertEquals(7000, WarnetKuLogic.rentalPrice(WarnetUnitKind.PC, 120, settings))
        assertEquals(2500, WarnetKuLogic.rentalPrice(WarnetUnitKind.PHONE, 60, settings))
        assertEquals(4500, WarnetKuLogic.rentalPrice(WarnetUnitKind.PHONE, 120, settings))
    }

    // ---- Voucher ----

    @Test
    fun voucherPresetsMatchExactDurationsAndPrices() {
        assertEquals(
            listOf(240 to 2000, 1440 to 5000, 4320 to 10000, 10080 to 18000),
            WarnetKuLogic.voucherPresets(WarnetSettings())
        )
    }

    @Test
    fun voucherPresetsUseConfiguredPrices() {
        val settings = WarnetSettings(
            voucherPrice4Hours = 2500, voucherPrice1Day = 6000,
            voucherPrice3Days = 12000, voucherPrice7Days = 20000
        )
        assertEquals(
            listOf(240 to 2500, 1440 to 6000, 4320 to 12000, 10080 to 20000),
            WarnetKuLogic.voucherPresets(settings)
        )
    }

    @Test
    fun voucherStockCountsOnlyStockStatus() {
        val state = WarnetState(
            vouchers = listOf(
                WarnetVoucher("v1", "AAAA", 240, 2000, status = "stock"),
                WarnetVoucher("v2", "BBBB", 240, 2000, status = "stock"),
                WarnetVoucher("v3", "CCCC", 1440, 5000, status = "stock"),
                WarnetVoucher("v4", "DDDD", 1440, 5000, status = "sold"),
                WarnetVoucher("v5", "EEEE", 10080, 18000, status = "used")
            )
        )
        assertEquals(3, WarnetKuLogic.voucherStock(state))
        assertEquals(2, WarnetKuLogic.voucherStock(state, 240))
        assertEquals(1, WarnetKuLogic.voucherStock(state, 1440))
        assertEquals(0, WarnetKuLogic.voucherStock(state, 10080))
        assertEquals(0, WarnetKuLogic.voucherStock(WarnetKuLogic.defaultState()))
    }

    // ---- Timer sesi ----

    @Test
    fun remainingMsCountsDownFromPlannedMinutes() {
        val startedAt = localMillis(2026, 12, 28, 19, 0)
        val s = session(startedAt = startedAt, plannedMinutes = 60)
        assertEquals(60L * 60_000L, WarnetKuLogic.remainingMs(s, startedAt))
        assertEquals(30L * 60_000L, WarnetKuLogic.remainingMs(s, startedAt + 30L * 60_000L))
        assertEquals(0L, WarnetKuLogic.remainingMs(s, startedAt + 60L * 60_000L))
        assertTrue(WarnetKuLogic.remainingMs(s, startedAt + 61L * 60_000L) <= 0L)

        val twoHours = session(startedAt = startedAt, plannedMinutes = 120)
        assertEquals(90L * 60_000L, WarnetKuLogic.remainingMs(twoHours, startedAt + 30L * 60_000L))
    }

    @Test
    fun isExpiredOnlyAtOrAfterPlannedEnd() {
        val startedAt = localMillis(2026, 12, 28, 19, 0)
        val s = session(startedAt = startedAt, plannedMinutes = 60)
        assertFalse(WarnetKuLogic.isExpired(s, startedAt))
        assertFalse(WarnetKuLogic.isExpired(s, startedAt + 59L * 60_000L))
        assertTrue(WarnetKuLogic.isExpired(s, startedAt + 60L * 60_000L))
        assertTrue(WarnetKuLogic.isExpired(s, startedAt + 120L * 60_000L))
    }

    // ---- Kasir / pendapatan hari ini ----

    @Test
    fun revenueTodaySumsOnlyTodaysIncome() {
        val now = localMillis(2026, 12, 28, 20, 0)
        val state = WarnetState(
            transactions = listOf(
                WarnetTransaction("t1", localMillis(2026, 12, 28, 10, 0), "rental", 3000, "tunai", "PC 1"),
                WarnetTransaction("t2", localMillis(2026, 12, 28, 19, 30), "voucher", 5000, "qris", "Voucher 1 hari"),
                WarnetTransaction("t3", localMillis(2026, 12, 27, 19, 30), "rental", 5000, "tunai", "Kemarin"),
                WarnetTransaction("t4", localMillis(2026, 12, 29, 9, 0), "rental", 3000, "tunai", "Besok"),
                WarnetTransaction("t5", localMillis(2026, 12, 28, 12, 0), "expense", -2000, "tunai", "Beli kabel")
            )
        )
        assertEquals(8000, WarnetKuLogic.revenueToday(state, now))
        assertEquals(0, WarnetKuLogic.revenueToday(WarnetKuLogic.defaultState(), now))
    }

    @Test
    fun revenueTodayUsesLocalDayBoundaries() {
        val now = localMillis(2026, 12, 28, 0, 5)
        val state = WarnetState(
            transactions = listOf(
                WarnetTransaction("t1", localMillis(2026, 12, 28, 0, 1), "rental", 3000, "tunai", "Lewat tengah malam"),
                WarnetTransaction("t2", localMillis(2026, 12, 27, 23, 59), "rental", 3000, "tunai", "Sebelum tengah malam")
            )
        )
        assertEquals(3000, WarnetKuLogic.revenueToday(state, now))
    }

    // ---- Impor voucher CSV ----

    @Test
    fun parseVoucherCsvSkipsHeaderBlankLinesAndDuplicates() {
        val csv = """
            code,durationMinutes,price
            ABCD-1234,240,2000
            EFGH-5678,1440,5000

            ABCD-1234,240,2000
            IJKL-9012,10080,18000
        """.trimIndent()
        val vouchers = WarnetKuLogic.parseVoucherCsv(csv, WarnetSettings())
        assertEquals(listOf("ABCD-1234", "EFGH-5678", "IJKL-9012"), vouchers.map { it.code })
        assertEquals(listOf(240, 1440, 10080), vouchers.map { it.durationMinutes })
        assertEquals(listOf(2000, 5000, 18000), vouchers.map { it.price })
        assertTrue(vouchers.all { it.status == "stock" })
    }

    @Test
    fun parseVoucherCsvAcceptsCodeOnlyAndCodeWithDuration() {
        val csv = "MNOP-3456\nQRST-7890,4320\n"
        val vouchers = WarnetKuLogic.parseVoucherCsv(csv, WarnetSettings())
        assertEquals(listOf("MNOP-3456", "QRST-7890"), vouchers.map { it.code })
        assertEquals(4320, vouchers[1].durationMinutes)
        assertTrue(vouchers.all { it.status == "stock" })
    }

    @Test
    fun parseVoucherCsvEmptyInputGivesEmptyList() {
        assertTrue(WarnetKuLogic.parseVoucherCsv("", WarnetSettings()).isEmpty())
        assertTrue(WarnetKuLogic.parseVoucherCsv("\n\n", WarnetSettings()).isEmpty())
        assertTrue(WarnetKuLogic.parseVoucherCsv("code,durationMinutes,price", WarnetSettings()).isEmpty())
    }

    // ---- Backup JSON: export/import roundtrip ----

    @Test
    fun exportImportRoundtripPreservesFullState() {
        val startedAt = localMillis(2026, 12, 28, 19, 0)
        val state = WarnetState(
            settings = WarnetSettings(
                pcCount = 7, pcPrice1Hour = 3000, pcPrice2Hours = 5000,
                phonePrice1Hour = 3000, phonePrice2Hours = 5000,
                voucherPrice4Hours = 2000, voucherPrice1Day = 5000,
                voucherPrice3Days = 10000, voucherPrice7Days = 18000
            ),
            phoneUnits = listOf("HP 1", "HP 2"),
            sessions = listOf(
                WarnetSession(
                    id = "s1", kind = WarnetUnitKind.PC, unitId = "pc-1", unitName = "PC 1",
                    customer = "Budi", startedAt = startedAt, plannedMinutes = 120, price = 5000,
                    status = "active", endedAt = 0, paymentMethod = "tunai",
                    paidAmount = 5000, total = 5000, notified = true
                ),
                WarnetSession(
                    id = "s2", kind = WarnetUnitKind.PHONE, unitId = "hp-1", unitName = "HP 1",
                    customer = "Sari", startedAt = startedAt, plannedMinutes = 60, price = 3000,
                    status = "done", endedAt = startedAt + 60L * 60_000L, paymentMethod = "qris",
                    paidAmount = 3000, total = 3000, notified = false
                )
            ),
            vouchers = listOf(
                WarnetVoucher(
                    id = "v1", code = "ABCD-1234", durationMinutes = 1440, price = 5000,
                    status = "sold", customer = "Budi", paymentMethod = "tunai",
                    soldAt = startedAt, usedAt = 0, expiresAt = startedAt + 1440L * 60_000L
                ),
                WarnetVoucher(id = "v2", code = "EFGH-5678", durationMinutes = 240, price = 2000)
            ),
            transactions = listOf(
                WarnetTransaction(
                    id = "t1", at = startedAt, category = "rental", amount = 5000,
                    method = "tunai", note = "PC 1 - Budi", refId = "s1"
                ),
                WarnetTransaction(
                    id = "t2", at = startedAt, category = "voucher", amount = 5000,
                    method = "tunai", note = "Voucher ABCD-1234", refId = "v1"
                )
            )
        )
        val json = WarnetKuLogic.exportJson(state)
        assertTrue(json.isNotBlank())
        assertEquals(state, WarnetKuLogic.importJson(json))
    }

    @Test
    fun exportImportRoundtripDefaultState() {
        val state = WarnetKuLogic.defaultState()
        assertEquals(state, WarnetKuLogic.importJson(WarnetKuLogic.exportJson(state)))
    }

    // ---- Impor legacy WarnetKu (state lama: pcs/packages/sessions/transactions/settings) ----

    @Test
    fun importLegacyWarnetKuState() {
        val pcs = (1..7).joinToString(",") { i ->
            """{"id":"pc-$i","name":"PC $i","spec":"","monitor":"","keyboard":"","mouse":""" +
                """"headset":"","status":"kosong","note":"","repairs":[],"col":$i,"row":1}"""
        }
        val legacy = """
            {
              "version": 1,
              "settings": {
                "name": "WarnetKu", "address": "", "openHour": "08:00", "closeHour": "23:00",
                "ratePerHour": 3000, "taxPercent": 0, "serviceFee": 0, "theme": "gelap"
              },
              "pcs": [$pcs],
              "packages": [
                {"id":"pkg-1","name":"1 Jam","minutes":60,"price":3000,"kind":"reguler"},
                {"id":"pkg-2","name":"2 Jam","minutes":120,"price":5000,"kind":"reguler"}
              ],
              "members": [],
              "sessions": [
                {
                  "id": "ses-1", "pcId": "pc-1", "memberId": null, "customerName": "Budi",
                  "startedAt": "2026-12-28T12:00:00.000Z", "endedAt": null,
                  "pausedAt": null, "pausedTotalMs": 0,
                  "packageId": "pkg-2", "plannedMinutes": 120,
                  "status": "aktif", "items": [], "discount": 0,
                  "paymentMethod": "tunai", "paidAmount": 5000, "total": 5000
                }
              ],
              "products": [], "stockMoves": [],
              "transactions": [
                {
                  "id": "trx-1", "date": "2026-12-28T12:00:00.000Z", "type": "masuk",
                  "category": "billing", "amount": 5000, "note": "PC 1 - Budi", "method": "tunai"
                },
                {
                  "id": "trx-2", "date": "2026-12-28T13:00:00.000Z", "type": "keluar",
                  "category": "operasional", "amount": 2000, "note": "Beli kabel", "method": "tunai"
                }
              ],
              "bookings": [], "queue": [], "operators": [], "shifts": [],
              "activities": [], "currentOperatorId": ""
            }
        """.trimIndent()

        val state = WarnetKuLogic.importJson(legacy)
        assertEquals(7, state.settings.pcCount)
        assertEquals(1, state.sessions.size)
        assertEquals("Budi", state.sessions[0].customer)
        assertEquals(120, state.sessions[0].plannedMinutes)
        assertTrue(state.sessions[0].startedAt > 0L)
        assertEquals(2, state.transactions.size)
        assertTrue(state.transactions.any { it.amount == 5000 })
    }

    // ---- Jam ramai ----

    @Test
    fun busyHourIsMostCommonLocalHour() {
        val state = WarnetState(
            sessions = listOf(
                session("s1", startedAt = localMillis(2026, 12, 27, 19, 0)),
                session("s2", startedAt = localMillis(2026, 12, 28, 19, 30)),
                session("s3", startedAt = localMillis(2026, 12, 28, 10, 0))
            ),
            transactions = listOf(
                WarnetTransaction("t1", localMillis(2026, 12, 28, 19, 45), "rental", 3000, "tunai", "PC 2"),
                WarnetTransaction("t2", localMillis(2026, 12, 28, 10, 15), "rental", 3000, "tunai", "PC 3")
            )
        )
        assertEquals(19, WarnetKuLogic.busyHour(state))
    }

    @Test
    fun busyHourIsNullWithoutData() {
        assertNull(WarnetKuLogic.busyHour(WarnetKuLogic.defaultState()))
        assertNull(WarnetKuLogic.busyHour(WarnetState()))
    }

    // ---- Struk ----

    @Test
    fun receiptContainsTitleLinesMethodAndRupiahTotal() {
        val receipt = WarnetKuLogic.receipt(
            title = "WarnetKu",
            lines = listOf("PC 1 - Budi", "2 jam"),
            total = 5000,
            method = "tunai"
        )
        assertTrue(receipt.contains("WarnetKu"))
        assertTrue(receipt.contains("PC 1 - Budi"))
        assertTrue(receipt.contains("2 jam"))
        assertTrue(receipt.contains("tunai", ignoreCase = true))
        assertTrue(receipt.contains("Rp"))
        assertTrue(receipt.contains("5.000"))
    }

    @Test
    fun receiptFormatsLargeTotalsWithThousandSeparators() {
        val receipt = WarnetKuLogic.receipt(
            title = "WarnetKu",
            lines = listOf("Voucher 7 hari"),
            total = 18000,
            method = "qris"
        )
        assertTrue(receipt.contains("Rp"))
        assertTrue(receipt.contains("18.000"))
    }
}
