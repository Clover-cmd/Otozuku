package io.github.clovercmd.otozuku

import io.github.clovercmd.otozuku.warnetku.SmartBillingLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
class SmartBillingTest {
    @Test
    fun parsesBridgeQr() {
        val pairing = SmartBillingLogic.parseQr(
            "warnetku://pair?v=1&host=192.168.1.10&port=8765&code=482913&bridge=abc&name=PC+Counter"
        )
        assertNotNull(pairing)
        assertEquals("192.168.1.10", pairing!!.host)
        assertEquals("482913", pairing.code)
        assertEquals("abc", pairing.bridgeId)
    }

    @Test
    fun parsesMultiHostQrForScanToConnect() {
        val pairing = SmartBillingLogic.parseQr(
            "warnetku://pair?v=2&host=22.22.22.252&hosts=22.22.22.252%2C192.168.1.10%2C10.0.0.5&port=8765&code=482913&bridge=abc&name=PC+Counter"
        )
        assertNotNull(pairing)
        assertEquals(listOf("22.22.22.252", "192.168.1.10", "10.0.0.5"), pairing!!.hosts)
    }

    @Test
    fun rejectsInvalidQr() {
        assertNull(SmartBillingLogic.parseQr("https://example.com"))
        assertNull(SmartBillingLogic.parseQr("warnetku://pair?host=192.168.1.10&code=12"))
    }

    @Test
    fun parsesLiveSnapshotSeparatelyFromManualData() {
        val snapshot = SmartBillingLogic.parseSnapshot(
            """
            {
              "bridgeVersion":"2.1.0","bridgeId":"abc","bridgeName":"Counter",
              "source":"smart_billing","smartBillingFound":true,
              "databaseStatus":"Terhubung read-only","schemaRecognized":true,
              "pcs":[{"id":"1","name":"PC 1","status":"active","packageName":"1 jam","remainingSeconds":900,"amount":3000}],
              "activeSessions":1,"transactionsToday":4,"revenueToday":17000,
              "timestamp":"2026-12-28T14:00:00+07:00","readOnly":true
            }
            """.trimIndent()
        )
        assertTrue(snapshot.isLive)
        assertFalse(snapshot.isSimulation)
        assertEquals(1, snapshot.activeSessions)
        assertEquals(17000L, snapshot.revenueToday)
        assertEquals("PC 1", snapshot.pcs.single().name)
    }

    @Test
    fun simulationIsExplicitlyLabeled() {
        val snapshot = SmartBillingLogic.parseSnapshot(
            """{"source":"simulation","pcs":[],"readOnly":true}"""
        )
        assertTrue(snapshot.isSimulation)
        assertFalse(snapshot.isLive)
    }

    @Test
    fun friendlyErrorsExplainRecovery() {
        assertTrue(
            SmartBillingLogic.friendlyError(Exception("HTTP 401 token ditolak"))
                .contains("Pairing ulang")
        )
        assertTrue(
            SmartBillingLogic.friendlyError(Exception("connect timed out"))
                .contains("Wi-Fi/LAN")
        )
        assertTrue(
            SmartBillingLogic.friendlyError(Exception("HTTP 401 kode pairing salah atau kedaluwarsa"))
                .contains("scan QR terbaru")
        )
        assertTrue(
            SmartBillingLogic.friendlyError(Exception("HTTP 403 hanya jaringan lokal"))
                .contains("beda subnet")
        )
    }
}
