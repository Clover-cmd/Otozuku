package io.github.clovercmd.otozuku

import io.github.clovercmd.otozuku.apps.MiniJson
import io.github.clovercmd.otozuku.ultimate.PluginCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Validates the bundled v2 catalogs, plugins, and artwork from the source
 * tree. Paths are resolved by walking up from the test working directory
 * (repo root or app/ module dir) so the test does not depend on where
 * Gradle was invoked from.
 */
class V2AssetsTest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile &&
                File(dir, "app/src/main/assets/otozuku/themes.json").isFile
            ) return dir
            dir = dir.parentFile
        }
        fail("Repo root with v2 assets not found from ${System.getProperty("user.dir")}")
        error("unreachable")
    }

    private val root: File by lazy { repoRoot() }
    private fun asset(path: String) = File(root, "app/src/main/assets/$path")

    @Suppress("UNCHECKED_CAST")
    private fun jsonObject(file: File): Map<String, Any?> {
        assertTrue("Missing file: ${file.path}", file.isFile)
        val parsed = MiniJson.parse(file.readText())
        assertTrue("Not a JSON object: ${file.path}", parsed is Map<*, *>)
        return parsed as Map<String, Any?>
    }

    @Suppress("UNCHECKED_CAST")
    private fun listOfObjects(value: Any?, what: String): List<Map<String, Any?>> {
        assertTrue("$what must be an array", value is List<*>)
        return (value as List<*>).map {
            assertTrue("$what items must be objects", it is Map<*, *>)
            it as Map<String, Any?>
        }
    }

    private fun strings(value: Any?): List<String> =
        (value as? List<*>)?.filterIsInstance<String>().orEmpty()

    @Test
    fun themesCatalogHasNineUniqueThemesWithPreviews() {
        val catalog = jsonObject(asset("otozuku/themes.json"))
        val themes = listOfObjects(catalog["themes"], "themes")
        assertEquals(9, themes.size)
        assertEquals(9, themes.map { it["id"] }.toSet().size)
        val hex = Regex("^#[0-9A-Fa-f]{6}$")
        themes.forEach { theme ->
            val colors = theme["colors"] as Map<*, *>
            listOf("background", "surface", "primary", "textPrimary").forEach { key ->
                assertTrue("theme ${theme["id"]} color $key", hex.matches(colors[key].toString()))
            }
            assertTrue("banner for ${theme["id"]}",
                asset(theme["bannerAsset"].toString()).length() > 10_000)
            assertTrue("preview for ${theme["id"]}",
                asset(theme["previewAsset"].toString()).length() > 5_000)
        }
    }

    @Test
    fun bannersMetadataMatchesFilesOnDisk() {
        val catalog = jsonObject(asset("otozuku/banners.json"))
        val banners = listOfObjects(catalog["banners"], "banners")
        assertTrue("at least 8 banners/wallpapers", banners.size >= 8)
        banners.forEach { banner ->
            val file = asset(banner["asset"].toString())
            assertTrue("missing ${file.path}", file.isFile)
            assertEquals("size of ${banner["id"]}",
                (banner["bytes"] as Number).toLong(), file.length())
            assertTrue("reasonable size ${banner["id"]}",
                file.length() in 10_000L..1_500_000L)
            val header = file.inputStream().use { it.readNBytes(12) }
            assertEquals("WebP RIFF header ${banner["id"]}",
                "RIFF", header.copyOfRange(0, 4).decodeToString())
            assertEquals("WebP marker ${banner["id"]}",
                "WEBP", header.copyOfRange(8, 12).decodeToString())
        }
    }

    @Test
    fun tweakPresetsReferenceKnownDefinitions() {
        val catalog = jsonObject(asset("otozuku/tweak-presets.json"))
        val definitions = listOfObjects(catalog["definitions"], "definitions")
        val presets = listOfObjects(catalog["presets"], "presets")
        assertTrue("rich tweak definitions", definitions.size >= 30)
        assertTrue("rich presets", presets.size >= 12)
        val byId = definitions.associateBy { it["id"].toString() }
        assertEquals(definitions.size, byId.size)
        definitions.forEach { tweak ->
            assertTrue("read command ${tweak["id"]}",
                tweak["readCommand"].toString().isNotBlank())
            assertTrue("reset command ${tweak["id"]}",
                tweak["resetCommand"].toString().isNotBlank())
            assertTrue("options ${tweak["id"]}",
                listOfObjects(tweak["options"], "options").isNotEmpty())
        }
        presets.forEach { preset ->
            val steps = listOfObjects(preset["steps"], "steps")
            assertTrue("preset ${preset["id"]} has steps", steps.isNotEmpty())
            steps.forEach { step ->
                val tweak = byId[step["tweakId"].toString()]
                assertTrue("preset ${preset["id"]} unknown tweak ${step["tweakId"]}",
                    tweak != null)
                val values = listOfObjects(tweak!!["options"], "options")
                    .map { it["value"].toString() }
                assertTrue("preset ${preset["id"]} value ${step["value"]}",
                    step["value"].toString() in values)
            }
        }
    }

    @Test
    fun debloatDatabaseIsRichUniqueAndProtectsCore() {
        val catalog = jsonObject(asset("otozuku/debloat-database.json"))
        val entries = listOfObjects(catalog["entries"], "entries")
        assertTrue("rich debloat database", entries.size >= 80)
        val packages = entries.map { it["package"].toString() }
        assertEquals(packages.size, packages.toSet().size)
        val packageRegex = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
        entries.forEach { entry ->
            assertTrue("package ${entry["package"]}",
                packageRegex.matches(entry["package"].toString()))
            assertTrue("risk ${entry["package"]}",
                entry["risk"] in listOf("AMAN", "HATI_HATI", "DILINDUNGI"))
            if (entry["risk"] == "DILINDUNGI") {
                assertEquals("protected must be KEEP: ${entry["package"]}",
                    "KEEP", entry["recommendedAction"])
            }
        }
        val byPackage = entries.associateBy { it["package"].toString() }
        assertEquals("DILINDUNGI", byPackage["com.android.systemui"]?.get("risk"))
        assertEquals("DILINDUNGI", byPackage["com.google.android.gms"]?.get("risk"))
    }

    @Test
    fun scriptLibraryIsReadOnlyAndSafe() {
        val catalog = jsonObject(asset("otozuku/scripts.json"))
        val scripts = listOfObjects(catalog["scripts"], "scripts")
        assertTrue("rich script library", scripts.size >= 20)
        val blocked = listOf("rm -rf", "mkfs", "dd ", "setenforce 0", "pm uninstall",
            "pm clear", "settings put", "svc ", "reboot")
        scripts.forEach { script ->
            assertEquals("script ${script["id"]} readOnly", true, script["readOnly"])
            val command = script["command"].toString().lowercase()
            blocked.forEach { pattern ->
                assertTrue("script ${script["id"]} must not contain '$pattern'",
                    !command.contains(pattern))
            }
        }
    }

    @Test
    fun helpCatalogsHaveParityBetweenIndonesianAndEnglish() {
        val id = jsonObject(asset("otozuku/help-id.json"))
        val en = jsonObject(asset("otozuku/help-en.json"))
        val idArticles = listOfObjects(id["articles"], "articles")
        val enArticles = listOfObjects(en["articles"], "articles")
        assertTrue("rich help", idArticles.size >= 20)
        assertEquals(idArticles.map { it["id"] }, enArticles.map { it["id"] })
        (idArticles + enArticles).forEach { article ->
            assertTrue("help title ${article["id"]}",
                article["title"].toString().isNotBlank())
            assertTrue("help body ${article["id"]}",
                strings(article["body"]).isNotEmpty())
        }
    }

    @Test
    fun bundledPluginsMatchExistingManifestFormat() {
        val expected = listOf(
            "battery-guardian", "dns-switcher", "refresh-lab", "app-freezer",
            "logcat-lens", "network-pulse", "theme-studio", "automation-recipes",
        )
        expected.forEach { id ->
            val dir = asset("plugins/$id")
            assertTrue("plugin dir $id", dir.isDirectory)
            val manifestFile = File(dir, "manifest.json")
            // Reuse the production parser: schema, permissions, action rules.
            val manifest = PluginCodec.parseManifest(manifestFile.readText())
            assertEquals(id, manifest.id)
            assertEquals("Fikri", manifest.author)
            assertEquals("web/index.html", manifest.webUi)
            assertTrue("plugin $id actions", manifest.actions.isNotEmpty())
            manifest.actions.forEach { action ->
                assertTrue("plugin $id action ${action.id} safe",
                    !action.value.contains("rm -rf") && !action.value.contains("setenforce"))
            }
            listOf("icon.svg", "banner.svg", "README.md", "web/index.html").forEach { name ->
                val file = File(dir, name)
                assertTrue("plugin $id missing $name", file.length() > 200)
            }
            val html = File(dir, "web/index.html").readText()
            assertTrue("plugin $id web ui offline", !html.contains("src=\"http") &&
                !html.contains("href=\"http"))
            assertTrue("plugin $id credit", html.contains("@gtfelaina"))
            assertTrue("plugin $id icon svg",
                File(dir, "icon.svg").readText().contains("<svg"))
        }
    }

    @Test
    fun libraryIndexAndSupabaseDocsAreHonest() {
        val library = jsonObject(asset("otozuku/library-index.json"))
        val plugins = listOfObjects(library["plugins"], "plugins")
        assertEquals(8, plugins.size)
        plugins.forEach { plugin ->
            assertTrue("library plugin ${plugin["id"]} manifest exists",
                asset(plugin["manifestAsset"].toString()).isFile)
        }
        val schema = File(root, "docs/supabase/schema.sql").readText()
        listOf("profiles", "plugins", "posts", "ratings", "comments", "releases")
            .forEach { table ->
                assertTrue("schema table $table",
                    schema.contains("create table if not exists public.$table"))
                assertTrue("schema RLS $table",
                    schema.contains("alter table public.$table enable row level security"))
            }
        assertTrue("storage buckets", schema.contains("insert into storage.buckets"))
        val setup = File(root, "docs/SUPABASE_SETUP.md").readText()
        assertTrue("setup must not claim live", setup.contains("BELUM LIVE"))
        val gap = File(root, "docs/GAP_MATRIX.md").readText()
        assertTrue("gap matrix credit", gap.contains("@gtfelaina"))
        assertTrue("gap matrix honest status", gap.contains("Belum live"))
    }
}
