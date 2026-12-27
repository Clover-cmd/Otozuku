package io.github.clovercmd.otozuku

import io.github.clovercmd.otozuku.data.ActionCodec
import io.github.clovercmd.otozuku.data.ActionType
import io.github.clovercmd.otozuku.data.BatteryEdge
import io.github.clovercmd.otozuku.data.OtoAction
import io.github.clovercmd.otozuku.data.TriggerType
import io.github.clovercmd.otozuku.data.Validation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    @Test
    fun actionCodecRoundTripsSpecialCharacters() {
        val actions = listOf(
            OtoAction(ActionType.NOTIFY, "Halo | dunia\nbaris kedua \\ selesai"),
            OtoAction(ActionType.SHELL, "settings put global low_power 1"),
            OtoAction(ActionType.BATTERY_SAVER, "on"),
        )
        assertEquals(actions, ActionCodec.decode(ActionCodec.encode(actions)))
    }

    @Test
    fun actionCodecIgnoresUnknownLines() {
        val decoded = ActionCodec.decode("UNKNOWN_TYPE|x\nNOTIFY|halo\nrusak")
        assertEquals(listOf(OtoAction(ActionType.NOTIFY, "halo")), decoded)
    }

    @Test
    fun protectedPackagesCannotBeFrozen() {
        assertNotNull(
            Validation.validateAction(
                OtoAction(ActionType.FREEZE_APP, "com.android.systemui")
            )
        )
        assertNotNull(
            Validation.validateAction(
                OtoAction(ActionType.FREEZE_APP, "moe.shizuku.privileged.api")
            )
        )
        assertNull(
            Validation.validateAction(
                OtoAction(ActionType.FREEZE_APP, "com.example.app")
            )
        )
    }

    @Test
    fun validationRejectsBadValues() {
        assertNotNull(Validation.validateAction(OtoAction(ActionType.REFRESH_RATE, "999")))
        assertNotNull(Validation.validateAction(OtoAction(ActionType.REFRESH_RATE, "cepat")))
        assertNull(Validation.validateAction(OtoAction(ActionType.REFRESH_RATE, "120")))
        assertNotNull(Validation.validateAction(OtoAction(ActionType.PRIVATE_DNS, "bukan host!")))
        assertNull(Validation.validateAction(OtoAction(ActionType.PRIVATE_DNS, "dns.google")))
        assertNull(Validation.validateAction(OtoAction(ActionType.PRIVATE_DNS, "off")))
        assertNotNull(Validation.validateAction(OtoAction(ActionType.FREEZE_APP, "bukanpackage")))
    }

    @Test
    fun triggerValidation() {
        assertNull(Validation.validateTrigger(TriggerType.TIME, "22:30"))
        assertNotNull(Validation.validateTrigger(TriggerType.TIME, "25:99"))
        assertNull(Validation.validateTrigger(TriggerType.BATTERY_BELOW, "20"))
        assertNotNull(Validation.validateTrigger(TriggerType.BATTERY_BELOW, "0"))
        assertNotNull(Validation.validateTrigger(TriggerType.APP_OPENED, "satu"))
        assertNull(Validation.validateTrigger(TriggerType.MANUAL, ""))
    }

    @Test
    fun batteryEdgeFiresOnceOnCrossing() {
        assertTrue(BatteryEdge.crossedBelow(21, 20, 20))
        assertFalse(BatteryEdge.crossedBelow(20, 19, 20))
        assertFalse(BatteryEdge.crossedBelow(null, 10, 20))
        assertTrue(BatteryEdge.crossedAbove(79, 80, 80))
        assertFalse(BatteryEdge.crossedAbove(80, 81, 80))
    }
}
