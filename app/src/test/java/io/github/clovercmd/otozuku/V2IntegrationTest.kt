package io.github.clovercmd.otozuku

import io.github.clovercmd.otozuku.ultimate.LabsCatalog
import io.github.clovercmd.otozuku.ultimate.PluginCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V2IntegrationTest {
    @Test fun labsHasDeepCategoriesAndProfiles() {
        val categories = LabsCatalog.tweaks.map { it.category }.toSet()
        assertTrue(categories.containsAll(setOf(
            "Refresh", "Thermal", "DNS", "Performa", "Rendering", "Sentuh",
            "Database", "Shell", "Baterai", "Jaringan", "Audio", "Tampilan",
            "Notifikasi", "Keamanan",
        )))
        assertTrue(LabsCatalog.tweaks.size >= 35)
        assertTrue(LabsCatalog.profiles.keys.containsAll(setOf(
            "Gaming", "Harian", "Hemat Daya", "Streaming", "Kamera", "Belajar", "Tidur",
        )))
        LabsCatalog.profiles.keys.forEach { profile ->
            assertTrue(profile, LabsCatalog.profileCommands(profile).isNotEmpty())
        }
    }

    @Test fun manifestV2MetadataParses() {
        val manifest = PluginCodec.parseManifest("""
            {
              "schema":1,"id":"battery-guardian","name":"Battery Guardian",
              "version":"2.0.0","versionCode":2,"author":"Fikri",
              "description":"Plugin baterai","category":"Baterai",
              "features":["Snapshot","Rekomendasi"],"icon":"icon.svg",
              "banner":"banner.svg","changelog":"Baru",
              "homepage":"https://github.com/Clover-cmd/Otozuku",
              "permissions":["NOTIFICATIONS","FILES"],
              "actions":[{"id":"snapshot","title":"Snapshot","type":"NOTIFY",
                "value":"Baterai diperiksa","permissions":["NOTIFICATIONS"]}],
              "webUi":"web/index.html"
            }
        """.trimIndent())
        assertEquals("Baterai", manifest.category)
        assertEquals(listOf("Snapshot", "Rekomendasi"), manifest.features)
        assertEquals("banner.svg", manifest.banner)
    }
}
