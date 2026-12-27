package io.github.clovercmd.otozuku

import io.github.clovercmd.otozuku.apps.AppEntry
import io.github.clovercmd.otozuku.apps.AppFilter
import io.github.clovercmd.otozuku.apps.AppQuery
import io.github.clovercmd.otozuku.apps.AppSort
import io.github.clovercmd.otozuku.apps.AppStatus
import io.github.clovercmd.otozuku.apps.DebloatPreset
import io.github.clovercmd.otozuku.apps.DebloatRisk
import io.github.clovercmd.otozuku.apps.PresetCodec
import io.github.clovercmd.otozuku.apps.PresetItem
import io.github.clovercmd.otozuku.apps.RestoreCodec
import io.github.clovercmd.otozuku.apps.RestoreItem
import io.github.clovercmd.otozuku.apps.RiskClassifier
import io.github.clovercmd.otozuku.data.ActionType
import io.github.clovercmd.otozuku.data.OtoAction
import io.github.clovercmd.otozuku.data.Validation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AppManagerTest {

    private fun app(
        pkg: String,
        label: String = pkg,
        system: Boolean = true,
        status: AppStatus = AppStatus.ENABLED,
        size: Long = 0,
        updated: Long = 0,
        risk: DebloatRisk = DebloatRisk.TIDAK_DIKENAL,
    ) = AppEntry(
        packageName = pkg, label = label, versionName = "1.0", versionCode = 1,
        system = system, status = status, apkSize = size, dataSize = null,
        cacheSize = null, installer = null, firstInstallTime = 0,
        lastUpdateTime = updated, targetSdk = 35, minSdk = 30,
        permissions = emptyList(), risk = risk, riskReason = "",
    )

    @Test
    fun classifierProtectsCriticalAndDefaultRoleHolders() {
        assertEquals(
            DebloatRisk.DILINDUNGI,
            RiskClassifier.classify("com.android.systemui", true, emptyMap()).first
        )
        assertEquals(
            DebloatRisk.DILINDUNGI,
            RiskClassifier.classify("com.android.providers.media.module", true, emptyMap()).first
        )
        assertEquals(
            DebloatRisk.DILINDUNGI,
            RiskClassifier.classify(
                "com.example.launcher", false,
                mapOf("com.example.launcher" to "launcher")
            ).first
        )
        assertEquals(
            DebloatRisk.DILINDUNGI,
            RiskClassifier.classify("io.github.clovercmd.otozuku", false, emptyMap()).first
        )
    }

    @Test
    fun classifierIsConservative() {
        assertEquals(
            DebloatRisk.AMAN,
            RiskClassifier.classify("com.netflix.mediaclient", true, emptyMap()).first
        )
        assertEquals(
            DebloatRisk.AMAN,
            RiskClassifier.classify("com.example.myapp", false, emptyMap()).first
        )
        assertEquals(
            DebloatRisk.HATI_HATI,
            RiskClassifier.classify("com.samsung.android.dialer", true, emptyMap()).first
        )
        assertEquals(
            DebloatRisk.HATI_HATI,
            RiskClassifier.classify("com.google.android.youtube", true, emptyMap()).first
        )
        assertEquals(
            DebloatRisk.TIDAK_DIKENAL,
            RiskClassifier.classify("com.vendor.mysteryservice", true, emptyMap()).first
        )
    }

    @Test
    fun filterSearchAndSort() {
        val apps = listOf(
            app("com.b.app", "Beta", system = false, size = 300, updated = 10),
            app("com.a.app", "Alpha", system = true, size = 100, updated = 30),
            app(
                "com.c.app", "Gamma", system = true, size = 200, updated = 20,
                status = AppStatus.DISABLED, risk = DebloatRisk.AMAN
            ),
            app(
                "com.d.app", "Delta", system = true,
                status = AppStatus.UNINSTALLED_USER
            ),
        )
        assertEquals(
            listOf("Alpha", "Beta", "Delta", "Gamma"),
            AppQuery.apply(apps, "", AppFilter.SEMUA, AppSort.NAMA).map { it.label }
        )
        assertEquals(
            listOf("Beta"),
            AppQuery.apply(apps, "", AppFilter.PENGGUNA, AppSort.NAMA).map { it.label }
        )
        assertEquals(
            listOf("Gamma"),
            AppQuery.apply(apps, "", AppFilter.NONAKTIF, AppSort.NAMA).map { it.label }
        )
        assertEquals(
            listOf("Delta"),
            AppQuery.apply(apps, "", AppFilter.TER_UNINSTALL, AppSort.NAMA).map { it.label }
        )
        assertEquals(
            listOf("Gamma"),
            AppQuery.apply(apps, "", AppFilter.AMAN, AppSort.NAMA).map { it.label }
        )
        assertEquals(
            listOf("Beta", "Gamma", "Alpha", "Delta"),
            AppQuery.apply(apps, "", AppFilter.SEMUA, AppSort.UKURAN).map { it.label }
        )
        assertEquals(
            listOf("Alpha", "Gamma", "Beta", "Delta"),
            AppQuery.apply(apps, "", AppFilter.SEMUA, AppSort.TERBARU).map { it.label }
        )
        assertEquals(
            listOf("Beta"),
            AppQuery.apply(apps, "com.b", AppFilter.SEMUA, AppSort.NAMA).map { it.label }
        )
    }

    @Test
    fun presetCodecRoundTrips() {
        val preset = DebloatPreset(
            name = "Preset \"uji\"",
            action = ActionType.UNINSTALL_USER,
            items = listOf(
                PresetItem("com.netflix.mediaclient", DebloatRisk.AMAN, "Netflix"),
                PresetItem("com.samsung.android.game.gamehome", DebloatRisk.HATI_HATI),
            ),
        )
        assertEquals(preset, PresetCodec.decode(PresetCodec.encode(preset)))
    }

    @Test
    fun presetValidationRejectsDangerousOrBrokenFiles() {
        fun presetJson(items: String, action: String = "FREEZE_APP") = """
            {"app":"Otozuku","kind":"debloat-preset","version":1,
             "name":"Uji","action":"$action","items":[$items]}
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            PresetCodec.decode("bukan json")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PresetCodec.decode("""{"app":"Lain","kind":"debloat-preset"}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PresetCodec.decode(presetJson("""{"package":"com.android.systemui","risk":"AMAN"}"""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PresetCodec.decode(presetJson("""{"package":"bukanpackage","risk":"AMAN"}"""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PresetCodec.decode(
                presetJson(
                    """{"package":"com.example.app","risk":"AMAN"},
                       {"package":"com.example.app","risk":"AMAN"}"""
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            PresetCodec.decode(
                presetJson("""{"package":"com.example.app","risk":"AMAN"}""", "SHELL")
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            PresetCodec.decode(presetJson(""))
        }
    }

    @Test
    fun restoreCodecAndPlanOnlyUndoReversibleSuccesses() {
        val items = listOf(
            RestoreItem(
                "com.a.app", "Alpha | uji", AppStatus.ENABLED,
                ActionType.FREEZE_APP, success = true
            ),
            RestoreItem(
                "com.b.app", "Beta", AppStatus.ENABLED,
                ActionType.UNINSTALL_USER, success = true
            ),
            RestoreItem(
                "com.c.app", "Gamma", AppStatus.ENABLED,
                ActionType.UNINSTALL_USER, success = false
            ),
            RestoreItem(
                "com.d.app", "Delta", AppStatus.ENABLED,
                ActionType.CLEAR_DATA, success = true
            ),
        )
        assertEquals(items, RestoreCodec.decode(RestoreCodec.encode(items)))
        assertEquals(
            listOf(
                OtoAction(ActionType.UNFREEZE_APP, "com.a.app"),
                OtoAction(ActionType.RESTORE_APP, "com.b.app"),
            ),
            RestoreCodec.restoreActions(items)
        )
        assertTrue(RestoreCodec.decode("").isEmpty())
    }

    @Test
    fun newPackageActionsValidateProtection() {
        assertNotNull(
            Validation.validateAction(
                OtoAction(ActionType.UNINSTALL_USER, "com.android.settings")
            )
        )
        assertNotNull(
            Validation.validateAction(
                OtoAction(ActionType.CLEAR_DATA, "com.google.android.gms")
            )
        )
        assertNull(
            Validation.validateAction(
                OtoAction(ActionType.UNINSTALL_USER, "com.netflix.mediaclient")
            )
        )
        assertNull(
            Validation.validateAction(
                OtoAction(ActionType.CLEAR_CACHE, "com.android.settings")
            )
        )
        assertNull(
            Validation.validateAction(
                OtoAction(ActionType.RESTORE_APP, "com.netflix.mediaclient")
            )
        )
    }
}
