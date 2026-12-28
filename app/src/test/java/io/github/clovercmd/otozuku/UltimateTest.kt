package io.github.clovercmd.otozuku

import io.github.clovercmd.otozuku.data.Risk
import io.github.clovercmd.otozuku.ultimate.AppOpsCatalog
import io.github.clovercmd.otozuku.ultimate.AutomationVariables
import io.github.clovercmd.otozuku.ultimate.HealthScore
import io.github.clovercmd.otozuku.ultimate.LabsCatalog
import io.github.clovercmd.otozuku.ultimate.PluginAction
import io.github.clovercmd.otozuku.ultimate.PluginActionType
import io.github.clovercmd.otozuku.ultimate.PluginCodec
import io.github.clovercmd.otozuku.ultimate.PluginManifest
import io.github.clovercmd.otozuku.ultimate.PluginPermission
import io.github.clovercmd.otozuku.ultimate.RepositoryCodec
import io.github.clovercmd.otozuku.ultimate.TerminalSafety
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class UltimateTest {
    private fun zip(entries: Map<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private val manifestJson = """
        {
          "schema": 1,
          "id": "hello-otozuku",
          "name": "Hello Otozuku",
          "version": "1.0.0",
          "versionCode": 1,
          "author": "Fikri",
          "description": "Contoh",
          "permissions": ["NOTIFICATIONS", "FILES"],
          "actions": [{
            "id": "hello", "title": "Hello", "type": "NOTIFY",
            "value": "Halo", "permissions": ["NOTIFICATIONS"]
          }],
          "webUi": "web/index.html"
        }
    """.trimIndent()

    @Test
    fun pluginManifestAndZipAreValidated() {
        val inspected = PluginCodec.inspectZip(
            zip(mapOf("manifest.json" to manifestJson, "web/index.html" to "<h1>Hi</h1>"))
        )
        assertEquals("hello-otozuku", inspected.manifest.id)
        assertEquals(64, inspected.sha256.length)
        assertEquals(Risk.HATI_HATI, inspected.manifest.risk)
    }

    @Test
    fun pluginZipTraversalIsRejected() {
        val error = runCatching {
            PluginCodec.inspectZip(
                zip(mapOf("manifest.json" to manifestJson, "../evil.txt" to "x"))
            )
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error!!.message!!.contains("tidak aman"))
    }

    @Test
    fun pluginActionRequiresGrantedPermission() {
        val manifest = PluginManifest(
            id = "test-plugin", name = "Test", version = "1.0.0",
            author = "Fikri", description = "Test",
            permissions = setOf(PluginPermission.SHELL),
            actions = listOf(
                PluginAction(
                    "run", "Run", type = PluginActionType.SHELL, value = "id",
                    permissions = setOf(PluginPermission.SHELL),
                )
            ),
        )
        assertNotNull(
            PluginCodec.canRun(manifest, manifest.actions.first(), emptySet(), true)
        )
        assertNull(
            PluginCodec.canRun(
                manifest, manifest.actions.first(), setOf(PluginPermission.SHELL), true
            )
        )
        assertNotNull(
            PluginCodec.canRun(
                manifest, manifest.actions.first(), setOf(PluginPermission.SHELL), false
            )
        )
    }

    @Test
    fun repositoryIndexRequiresHttpsAndHash() {
        val index = RepositoryCodec.parse(
            """
            {
              "schema": 1, "name": "Repo",
              "plugins": [{
                "id": "hello-otozuku", "name": "Hello", "version": "1.0.0",
                "author": "Fikri", "description": "Contoh",
                "downloadUrl": "https://example.com/hello.zip",
                "sha256": "${"a".repeat(64)}",
                "permissions": ["NOTIFICATIONS"]
              }]
            }
            """.trimIndent()
        )
        assertEquals(1, index.plugins.size)
        assertTrue(
            runCatching {
                RepositoryCodec.parse(
                    """{"schema":1,"name":"Bad","plugins":[{"id":"x","name":"X",
                    "version":"1","author":"A","description":"D",
                    "downloadUrl":"http://example.com/x.zip",
                    "sha256":"${"a".repeat(64)}","permissions":[]}]}"""
                )
            }.isFailure
        )
    }

    @Test
    fun labsProfilesResolveAndRollbackReverses() {
        val commands = LabsCatalog.profileCommands("Gaming")
        assertTrue(commands.isNotEmpty())
        assertTrue(commands.all { it.second.command.isNotBlank() })
        val rollback = LabsCatalog.rollbackCommands(commands.map { it.first })
        assertEquals(commands.size, rollback.size)
        assertEquals(commands.last().first.resetCommand, rollback.first())
    }

    @Test
    fun terminalSafetyBlocksDestructiveCommands() {
        assertNotNull(TerminalSafety.blockedReason("rm -rf /"))
        assertEquals(Risk.HATI_HATI, TerminalSafety.classify("pm clear com.example.app"))
        assertEquals(Risk.AMAN, TerminalSafety.classify("id"))
    }

    @Test
    fun appOpsCommandsAreValidated() {
        assertEquals(
            "appops set --uid com.example.app CAMERA ignore",
            AppOpsCatalog.command("com.example.app", "CAMERA", "ignore"),
        )
        assertTrue(
            runCatching {
                AppOpsCatalog.command("bad;rm", "CAMERA", "ignore")
            }.isFailure
        )
        assertEquals(
            listOf("android.permission.CAMERA"),
            AppOpsCatalog.dangerousPermissions(
                listOf("android.permission.CAMERA", "android.permission.INTERNET")
            ),
        )
    }

    @Test
    fun automationVariablesAndHealthScoreWork() {
        assertEquals(
            "Baterai 20%",
            AutomationVariables.expand("Baterai {battery}%", mapOf("battery" to "20")),
        )
        val healthy = HealthScore.calculate(90, 50, 50, 32.0, true)
        val unhealthy = HealthScore.calculate(10, 95, 95, 47.0, false)
        assertTrue(healthy.first > unhealthy.first)
        assertTrue(unhealthy.second.size >= 4)
    }
}
