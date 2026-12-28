package io.github.clovercmd.otozuku.v2

import io.github.clovercmd.otozuku.apps.AppEntry
import io.github.clovercmd.otozuku.apps.AppStatus
import io.github.clovercmd.otozuku.apps.DebloatRisk
import io.github.clovercmd.otozuku.data.ActionType
import io.github.clovercmd.otozuku.data.ConditionType
import io.github.clovercmd.otozuku.data.OtoAction
import io.github.clovercmd.otozuku.data.Risk
import io.github.clovercmd.otozuku.data.TriggerType
import io.github.clovercmd.otozuku.shizuku.ShizukuState
import io.github.clovercmd.otozuku.ultimate.PluginCodec
import io.github.clovercmd.otozuku.ultimate.PluginManifest
import io.github.clovercmd.otozuku.ultimate.PluginPermission
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Base64

class V2CoreTest {

    private fun tempDir(): File = Files.createTempDirectory("otozuku-v2-test").toFile()

    // -- AccessTransport -----------------------------------------------------

    @Test
    fun onboardingProgressAndNextStep() {
        val fresh = OnboardingState()
        assertEquals(0, fresh.progressPercent())
        assertEquals(OnboardingStep.WELCOME, fresh.nextStep())
        assertFalse(fresh.isComplete)

        val shizuku = OnboardingState(
            method = AccessMethod.SHIZUKU_ADB,
            completedSteps = setOf(
                OnboardingStep.WELCOME, OnboardingStep.CHOOSE_METHOD,
                OnboardingStep.INSTALL_SHIZUKU,
            ),
        )
        assertEquals(OnboardingStep.START_SHIZUKU, shizuku.nextStep())
        assertTrue(shizuku.progressPercent() in 1..99)

        val done = shizuku.withStep(OnboardingStep.DONE, nowMs = 123L)
        assertTrue(done.isComplete)
        assertEquals(123L, done.completedAtMs)

        val limited = OnboardingState(method = AccessMethod.LIMITED)
        assertEquals(
            listOf(
                OnboardingStep.WELCOME, OnboardingStep.CHOOSE_METHOD,
                OnboardingStep.DONE,
            ),
            OnboardingState.relevantSteps(AccessMethod.LIMITED),
        )
        assertEquals(OnboardingStep.WELCOME, limited.nextStep())
    }

    @Test
    fun suggestedStepFollowsDiagnosis() {
        fun diagnosis(state: ShizukuState) = ShizukuDiagnosis(
            state = state, installed = state != ShizukuState.NOT_INSTALLED,
            versionName = null, binderAlive = false, permissionGranted = false,
            uid = null, preV11 = false, issues = emptyList(), nextAction = "",
        )
        val state = OnboardingState(
            method = AccessMethod.SHIZUKU_ADB,
            completedSteps = setOf(OnboardingStep.WELCOME, OnboardingStep.CHOOSE_METHOD),
        )
        assertEquals(
            OnboardingStep.INSTALL_SHIZUKU,
            OnboardingStore.suggestedStep(state, diagnosis(ShizukuState.NOT_INSTALLED)),
        )
        assertEquals(
            OnboardingStep.START_SHIZUKU,
            OnboardingStore.suggestedStep(state, diagnosis(ShizukuState.NOT_RUNNING)),
        )
        assertEquals(
            OnboardingStep.GRANT_PERMISSION,
            OnboardingStore.suggestedStep(state, diagnosis(ShizukuState.NOT_GRANTED)),
        )
        assertEquals(
            OnboardingStep.VERIFY_ACCESS,
            OnboardingStore.suggestedStep(state, diagnosis(ShizukuState.ACTIVE_ADB)),
        )
    }

    @Test
    fun shizukuDiagnosisEvaluation() {
        assertEquals(
            "shizuku_not_installed",
            ShizukuDiagnoser.evaluate(false, false, false, null, false).single().code,
        )
        assertEquals(
            DiagnosisSeverity.BLOCKER,
            ShizukuDiagnoser.evaluate(true, false, false, null, false).single().severity,
        )
        assertEquals(
            "shizuku_not_granted",
            ShizukuDiagnoser.evaluate(true, true, false, null, false).single().code,
        )
        assertEquals(
            "shizuku_shell",
            ShizukuDiagnoser.evaluate(true, true, true, 2000, false).single().code,
        )
        assertEquals(
            "shizuku_root",
            ShizukuDiagnoser.evaluate(true, true, true, 0, false).single().code,
        )
        assertEquals(
            "shizuku_uid_unusual",
            ShizukuDiagnoser.evaluate(true, true, true, 1000, false).single().code,
        )
    }

    @Test
    fun wirelessDebugInterpretation() {
        val ready = WirelessDebugDetector.interpret(35, adbEnabled = 1, wifiAdbEnabled = 1, developerOptionsEnabled = 1)
        assertTrue(ready.supported)
        assertTrue(ready.readyForPairing)

        val off = WirelessDebugDetector.interpret(35, 1, 0, 1)
        assertFalse(off.readyForPairing)
        assertTrue(off.summary().contains("belum aktif"))

        val unknown = WirelessDebugDetector.interpret(35, null, null, null)
        assertNull(unknown.wifiAdbEnabled)
        assertFalse(unknown.readyForPairing)

        val old = WirelessDebugDetector.interpret(29, 1, 1, 1)
        assertFalse(old.supported)
        assertFalse(old.readyForPairing)
    }

    @Test
    fun adbServiceKindAndEndpoint() {
        assertEquals(
            AdbServiceKind.PAIRING,
            AdbServiceKind.fromServiceType("_adb-tls-pairing._tcp."),
        )
        assertEquals(
            AdbServiceKind.CONNECT,
            AdbServiceKind.fromServiceType("_adb-tls-connect._tcp"),
        )
        assertNull(AdbServiceKind.fromServiceType("_http._tcp"))
        val endpoint = AdbEndpoint.of(
            AdbServiceKind.CONNECT, "adb-XYZ", "192.168.1.5", 37123,
            addresses = listOf("192.168.1.5", "192.168.1.5", " "),
        )
        assertEquals("192.168.1.5:37123", endpoint.displayAddress)
        assertEquals(listOf("192.168.1.5"), endpoint.addresses)
    }

    @Test
    fun pairingCodeValidation() {
        assertTrue(PairingNotificationHelper.isValidPairingCode("123456"))
        assertTrue(PairingNotificationHelper.isValidPairingCode(" 123456 "))
        assertFalse(PairingNotificationHelper.isValidPairingCode("12345"))
        assertFalse(PairingNotificationHelper.isValidPairingCode("12345a"))
        assertFalse(PairingNotificationHelper.isValidPairingCode(""))
    }

    @Test
    fun rootConfidenceRules() {
        fun signal(name: String, present: Boolean, strong: Boolean) =
            RootSignal(name, present, strong, "")
        assertEquals(
            RootConfidence.NONE,
            RootDetector.confidenceFrom(listOf(signal("su", false, true))),
        )
        assertEquals(
            RootConfidence.POSSIBLE,
            RootDetector.confidenceFrom(listOf(signal("test-keys", true, false))),
        )
        assertEquals(
            RootConfidence.POSSIBLE,
            RootDetector.confidenceFrom(listOf(signal("su", true, true))),
        )
        assertEquals(
            RootConfidence.LIKELY,
            RootDetector.confidenceFrom(
                listOf(signal("su", true, true), signal("magisk", true, true))
            ),
        )
        assertEquals(
            RootConfidence.LIKELY,
            RootDetector.confidenceFrom(
                listOf(signal("su", true, true), signal("test-keys", true, false))
            ),
        )
    }

    @Test
    fun disconnectedTransportsFailHonestly() = runBlocking {
        // Wireless ADB is Kadb-backed via AdbWirelessManager; without an
        // active TLS connection it must fail loudly, never fake success.
        val wireless = WirelessAdbTransport(null)
        assertFalse(wireless.isReady)
        assertTrue(wireless.method.canExecuteShell)
        val result = wireless.execute("id")
        assertFalse(result.success)
        assertTrue(result.output.contains("belum terhubung"))

        val root = RootTransport(null)
        assertFalse(root.execute("id").success)
        assertTrue(root.capabilityNote().contains("tidak menjalankan su"))

        val limited = LimitedTransport()
        assertFalse(limited.execute("pm list packages").success)
    }

    @Test
    fun bestAvailableMethod() {
        fun diagnosis(state: ShizukuState, installed: Boolean) = ShizukuDiagnosis(
            state, installed, null, false, false, null, false, emptyList(), "",
        )
        val wirelessOff = WirelessDebugStatus(true, true, true, false)
        val wirelessOn = WirelessDebugStatus(true, true, true, true)
        val noRoot = RootReport(RootConfidence.NONE, emptyList())
        val root = RootReport(RootConfidence.LIKELY, emptyList())

        assertEquals(
            AccessMethod.SHIZUKU_ROOT,
            TransportFactory.bestAvailable(
                diagnosis(ShizukuState.ACTIVE_ROOT, true), wirelessOff, noRoot,
            ),
        )
        assertEquals(
            AccessMethod.SHIZUKU_ADB,
            TransportFactory.bestAvailable(
                diagnosis(ShizukuState.NOT_RUNNING, true), wirelessOn, root,
            ),
        )
        assertEquals(
            AccessMethod.ROOT,
            TransportFactory.bestAvailable(
                diagnosis(ShizukuState.NOT_INSTALLED, false), wirelessOn, root,
            ),
        )
        assertEquals(
            AccessMethod.WIRELESS_ADB,
            TransportFactory.bestAvailable(
                diagnosis(ShizukuState.NOT_INSTALLED, false), wirelessOn, noRoot,
            ),
        )
        assertEquals(
            AccessMethod.LIMITED,
            TransportFactory.bestAvailable(
                diagnosis(ShizukuState.NOT_INSTALLED, false), wirelessOff, noRoot,
            ),
        )
    }

    // -- AuditLog --------------------------------------------------------------

    @Test
    fun auditEntryJsonRoundTrip() {
        val entry = AuditEntry(
            id = "1-1", timestampMs = 1000, category = AuditCategory.PLUGIN,
            severity = AuditSeverity.SUCCESS, source = "Plugin \"X\"",
            action = "install", success = true,
            message = "Terpasang\nbaris kedua",
            metadata = mapOf("plugin" to "hello", "sha" to "abc"),
        )
        val parsed = AuditEntry.parse(entry.toJsonLine())
        assertEquals(entry, parsed)
        assertNull(AuditEntry.parse(""))
        assertNull(AuditEntry.parse("bukan json"))
        assertNull(AuditEntry.parse("{\"id\":\"x\"}"))
    }

    @Test
    fun auditRedaction() {
        val redacted = AuditRedactor.redact(
            "Authorization: Bearer abcdefghijklmnopqrstuvwxyz password=hunter2 " +
                "token: xyz123456789"
        )
        assertFalse(redacted.contains("hunter2"))
        assertFalse(redacted.contains("abcdefghijklmnopqrstuvwxyz"))
        assertTrue(redacted.contains("***"))

        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoic2VydmljZV9yb2xlIn0.signaturepart123"
        assertFalse(AuditRedactor.redact("key=$jwt").contains(jwt))

        // SHA-256 hashes stay readable for integrity auditing.
        val sha = "a".repeat(64)
        assertTrue(AuditRedactor.redact("sha256=$sha").contains(sha))

        val entry = AuditRedactor.redactEntry(
            AuditEntry(
                "1", 1, AuditCategory.SECURITY, AuditSeverity.INFO, "s", "a",
                null, "ok", mapOf("access_token" to "rahasia", "plugin" to "hello"),
            )
        )
        assertEquals("***", entry.metadata["access_token"])
        assertEquals("hello", entry.metadata["plugin"])
    }

    @Test
    fun auditFilterSearchExport() {
        val entries = listOf(
            AuditEntry("1", 100, AuditCategory.APP, AuditSeverity.SUCCESS, "App", "freeze", true, "Bekukan com.a"),
            AuditEntry("2", 200, AuditCategory.PLUGIN, AuditSeverity.ERROR, "Plugin", "install", false, "SHA tidak cocok"),
            AuditEntry("3", 300, AuditCategory.APP, AuditSeverity.ERROR, "App", "freeze", false, "Gagal bekukan"),
        )
        assertEquals(
            listOf("3", "2"),
            AuditQuery.filter(entries, AuditFilter(onlyFailures = true)).map { it.id },
        )
        assertEquals(
            listOf("3", "1"),
            AuditQuery.search(entries, "bekukan").map { it.id },
        )
        assertEquals(
            listOf("2"),
            AuditQuery.filter(
                entries,
                AuditFilter(categories = setOf(AuditCategory.PLUGIN)),
            ).map { it.id },
        )
        assertEquals(
            listOf("2"),
            AuditQuery.filter(entries, AuditFilter(fromMs = 150, toMs = 250)).map { it.id },
        )
        val summary = AuditQuery.summarize(entries)
        assertEquals(3, summary.total)
        assertEquals(2, summary.failures)
        assertEquals(2, summary.byCategory[AuditCategory.APP])

        val json = AuditQuery.exportJson(entries)
        assertTrue(json.startsWith("[\n"))
        assertTrue(json.contains("\"id\":\"1\""))
        val csv = AuditQuery.exportCsv(entries)
        assertTrue(csv.startsWith("timestamp_ms,category"))
        assertEquals(4, csv.trim().lines().size)
    }

    @Test
    fun auditStorePersistsPrunesAndClears() {
        val dir = tempDir()
        val store = AuditLogStore(File(dir, "audit.jsonl"), maxEntries = 3, maxBytes = 10_000_000)
        repeat(5) { i ->
            store.log(
                AuditCategory.GENERAL, "test", "aksi-$i", true, "pesan $i",
                nowMs = 1000L + i,
            )
        }
        // Pruning only kicks in past the byte threshold for counting, so force
        // a small maxBytes store to verify the cap path.
        val small = AuditLogStore(File(dir, "small.jsonl"), maxEntries = 2, maxBytes = 10)
        repeat(4) { i ->
            small.log(AuditCategory.GENERAL, "test", "a$i", true, "m$i", nowMs = 2000L + i)
        }
        assertEquals(2, small.readAll().size)
        assertEquals("a3", small.readAll().last().action)

        assertEquals(5, store.readAll().size)
        assertEquals("aksi-4", store.recent(1).single().action)
        assertTrue(store.exportJson().contains("aksi-0"))
        store.clear()
        assertTrue(store.readAll().isEmpty())
        dir.deleteRecursively()
    }

    // -- LibrarySupabase ---------------------------------------------------------

    @Test
    fun supabaseConfigValidation() {
        assertFalse(SupabaseConfig().isConfigured)
        assertTrue(
            SupabaseConfig().validationError()!!.contains("belum dikonfigurasi")
        )
        assertFalse(
            SupabaseConfig("http://abc.supabase.co", "anon").isConfigured
        )
        assertTrue(
            SupabaseConfig("https://abc.supabase.co/", "sb_publishable_xyz").isConfigured
        )
        assertEquals(
            "https://abc.supabase.co",
            SupabaseConfig("https://abc.supabase.co/", "k").normalizedUrl,
        )

        fun jwt(role: String): String {
            fun enc(s: String) = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(s.toByteArray())
            return "${enc("{\"alg\":\"HS256\"}")}.${enc("{\"role\":\"$role\"}")}.sig"
        }
        assertEquals("anon", SupabaseConfig.decodeJwtRole(jwt("anon")))
        assertEquals("service_role", SupabaseConfig.decodeJwtRole(jwt("service_role")))
        assertNull(SupabaseConfig.decodeJwtRole("sb_publishable_xyz"))
        val serviceKey = SupabaseConfig("https://abc.supabase.co", jwt("service_role"))
        assertFalse(serviceKey.isConfigured)
        assertTrue(serviceKey.validationError()!!.contains("service_role"))

        assertTrue(SupabaseConfig.isValidEmail("fikri@example.com"))
        assertFalse(SupabaseConfig.isValidEmail("bukan-email"))
        assertNotNull(SupabaseConfig.passwordError("pendek"))
        assertNull(SupabaseConfig.passwordError("cukup-panjang"))
    }

    @Test
    fun supabaseSessionParsing() {
        val json = """
            {"access_token":"aaa","refresh_token":"bbb","expires_in":3600,
             "user":{"id":"user-1","email":"fikri@example.com"}}
        """.trimIndent()
        val session = SupabaseCodec.parseSession(json, nowMs = 1_000_000)
        assertNotNull(session)
        assertEquals("user-1", session!!.userId)
        assertEquals(1_000_000 + 3_600_000, session.expiresAtMs)
        assertFalse(session.isExpired(nowMs = 1_000_000))
        assertTrue(session.isExpired(nowMs = session.expiresAtMs))
        assertNull(SupabaseCodec.parseSession("{\"user\":{}}"))
        assertNull(SupabaseCodec.parseSession("bukan json"))
    }

    @Test
    fun supabaseCodecPluginsPostsProfiles() {
        val pluginsJson = """
            [{"id":"uuid-1","slug":"hello","name":"Hello","version":"1.0.0",
              "author":"Fikri","description":"Contoh",
              "download_url":"https://example.com/hello.zip",
              "sha256":"${"a".repeat(64)}","permissions":["NOTIFICATIONS"],
              "tags":["contoh"],"downloads":42,"rating":4.5,
              "updated_at":"2026-12-28T05:00:00+00:00","owner_id":"user-1"}]
        """.trimIndent()
        val plugins = SupabaseCodec.parsePlugins(pluginsJson)
        assertEquals(1, plugins.size)
        assertEquals("uuid-1", plugins[0].id)
        assertEquals(42L, plugins[0].downloads)
        assertNotNull(plugins[0].updatedAtMs)
        assertNull(SupabaseCodec.pluginMetadataError(plugins[0]))

        val bad = plugins[0].copy(downloadUrl = "http://example.com/x.zip")
        assertNotNull(SupabaseCodec.pluginMetadataError(bad))
        val badSha = plugins[0].copy(sha256 = "xyz")
        assertNotNull(SupabaseCodec.pluginMetadataError(badSha))

        val posts = SupabaseCodec.parsePosts(
            """[{"id":"p1","author_id":"u1","author_name":"Fikri","title":"Halo",
                "body":"Isi","plugin_id":"hello","likes":3,
                "created_at":"2026-12-28T05:00:00.123456+00:00"}]"""
        )
        assertEquals("Halo", posts.single().title)
        assertNotNull(posts.single().createdAtMs)

        val profile = SupabaseCodec.parseProfile(
            """[{"id":"u1","username":"fikri","display_name":"Fikri","bio":"halo"}]"""
        )
        assertEquals("fikri", profile!!.username)
        assertTrue(SupabaseCodec.profileBody(profile).contains("\"username\":\"fikri\""))
    }

    @Test
    fun unconfiguredSupabaseClientFailsHonestly() = runBlocking {
        val client = SupabaseClient(SupabaseConfig())
        assertFalse(client.isConfigured)
        val list = client.listPlugins()
        assertTrue(list is SupabaseResult.Err)
        assertTrue(list.errorOrNull()!!.contains("belum dikonfigurasi"))
        val login = client.signIn("fikri@example.com", "cukup-panjang")
        assertTrue(login is SupabaseResult.Err)
        val post = client.createPost(
            LibraryPost("x", null, "Fikri", "Judul", "Isi")
        )
        assertTrue(post is SupabaseResult.Err)
    }

    @Test
    fun libraryQuerySearchMerge() {
        fun plugin(id: String, downloads: Long, updated: Long, tags: List<String> = emptyList()) =
            LibraryPlugin(
                id, "Plugin $id", "1.0.0", "Fikri", "Deskripsi $id",
                "https://example.com/$id.zip", "a".repeat(64),
                tags = tags, downloads = downloads, updatedAtMs = updated,
            )
        val catalog = listOf(
            plugin("a", 10, 100, listOf("gaming")),
            plugin("b", 50, 200, listOf("dns")),
            plugin("c", 30, 300, listOf("gaming")),
        )
        assertEquals(
            listOf("b", "c", "a"),
            LibraryQuery.search(catalog).map { it.id },
        )
        assertEquals(
            listOf("c", "a"),
            LibraryQuery.search(catalog, tag = "gaming", sort = LibrarySort.NEWEST)
                .map { it.id },
        )
        assertEquals(
            listOf("b"),
            LibraryQuery.search(catalog, query = "dns").map { it.id },
        )
        assertEquals(
            listOf("a"),
            LibraryQuery.search(catalog, favoritesOnly = setOf("a")).map { it.id },
        )
        val merged = LibraryQuery.mergeCatalogs(
            primary = listOf(plugin("a", 10, 500)),
            secondary = listOf(plugin("a", 99, 100), plugin("d", 1, 1)),
        )
        assertEquals(2, merged.size)
        assertEquals(500L, merged.first { it.id == "a" }.updatedAtMs)
        assertEquals(listOf("dns", "gaming"), LibraryQuery.allTags(catalog))
    }

    @Test
    fun libraryLocalStoreRoundTrip() {
        val dir = tempDir()
        val store = LibraryLocalStore(dir)
        val plugin = LibraryPlugin(
            "hello", "Hello", "1.0.0", "Fikri", "Contoh",
            "https://example.com/hello.zip", "b".repeat(64),
            permissions = listOf("NOTIFICATIONS"), tags = listOf("contoh"),
            downloads = 7, updatedAtMs = 1234,
        )
        store.saveCatalog(listOf(plugin), nowMs = 10_000)
        val cached = store.loadCatalog()
        assertNotNull(cached)
        assertEquals("hello", cached!!.plugins.single().id)
        assertEquals(10_000L, cached.cachedAtMs)
        assertFalse(cached.isStale(nowMs = 11_000))
        assertTrue(cached.isStale(nowMs = 10_000 + LibraryLocalStore.CachedCatalog.DEFAULT_TTL_MS + 1))

        assertFalse(store.isFavorite("hello"))
        assertTrue(store.toggleFavorite("hello"))
        assertTrue(store.isFavorite("hello"))
        assertFalse(store.toggleFavorite("hello"))

        store.recordDownload(
            DownloadRecord("hello", "Hello", "1.0.0", 100, true, 1234, "b".repeat(64))
        )
        store.recordDownload(
            DownloadRecord("lain", "Lain", "2.0.0", 200, false, 0, "", "gagal")
        )
        val history = store.downloadHistory()
        assertEquals(2, history.size)
        assertEquals("lain", history[0].pluginId)
        store.clearDownloadHistory()
        assertTrue(store.downloadHistory().isEmpty())
        dir.deleteRecursively()
    }

    // -- PluginStudio -------------------------------------------------------------

    @Test
    fun templateDraftsValidateAndPackDeterministically() {
        for (kind in PluginTemplateKind.entries) {
            val draft = PluginTemplateGenerator.draft(kind, "Plugin Saya!", "Plugin Saya", "Fikri")
            assertEquals("plugin-saya", draft.id)
            val report = PluginStudioValidator.validate(draft)
            assertTrue("$kind: ${report.issues}", report.isValid)
            val first = PluginPackager.packWithReport(draft)
            val second = PluginPackager.packWithReport(draft)
            assertEquals(first.sha256, second.sha256)
            assertTrue(first.bytes.contentEquals(second.bytes))
            val inspected = PluginCodec.inspectZip(first.bytes)
            assertEquals(draft.id, inspected.manifest.id)
            assertTrue("README.md" in inspected.entries)
            if (kind == PluginTemplateKind.WEB_UI) {
                assertTrue("web/index.html" in inspected.entries)
            }
        }
        assertEquals("p-123abc", PluginTemplateGenerator.slugify("123abc"))
        assertEquals("", PluginTemplateGenerator.slugify("!!!"))
    }

    @Test
    fun studioValidatorCatchesProblems() {
        val draft = PluginProjectDraft(
            id = "BAD ID",
            name = "",
            version = "bukan-versi",
            versionCode = 0,
            author = "Fikri",
            description = "",
            permissions = setOf(PluginPermission.SHELL, PluginPermission.NETWORK),
            actions = listOf(
                io.github.clovercmd.otozuku.ultimate.PluginAction(
                    id = "x", title = "X", type =
                    io.github.clovercmd.otozuku.ultimate.PluginActionType.NOTIFY,
                    value = "halo", permissions = setOf(PluginPermission.NOTIFICATIONS),
                )
            ),
            updateUrl = "http://example.com/update.json",
        )
        val report = PluginStudioValidator.validate(draft)
        assertFalse(report.isValid)
        val messages = report.issues.joinToString { it.message }
        assertTrue(messages.contains("ID harus"))
        assertTrue(messages.contains("updateUrl harus HTTPS"))
        assertTrue(messages.contains("tidak dideklarasikan"))
        assertTrue(report.warnings.any { it.message.contains("tidak dipakai") })

        val zipReport = PluginStudioValidator.validateZip(byteArrayOf(1, 2, 3))
        assertFalse(zipReport.isValid)
    }

    @Test
    fun updateDiffReconsentAndBlockers() {
        fun info(
            versionCode: Int,
            permissions: Set<PluginPermission>,
            sha: String = "a".repeat(64),
        ) = PluginVersionInfo(
            id = "hello", version = "1.$versionCode.0", versionCode = versionCode,
            sha256 = sha, permissions = permissions,
            actionIds = setOf("sapa"), risk = Risk.AMAN,
        )
        val old = info(1, setOf(PluginPermission.NOTIFICATIONS))
        val newer = info(
            2,
            setOf(PluginPermission.NOTIFICATIONS, PluginPermission.SHELL),
        )
        val diff = PluginUpdatePlanner.diff(old, newer)
        assertEquals(VersionDirection.UPGRADE, diff.direction)
        assertTrue(diff.requiresReconsent)
        assertEquals(setOf(PluginPermission.SHELL), diff.addedPermissions)
        assertTrue(diff.summaryLines().any { it.contains("persetujuan ulang") })
        assertNull(PluginUpdatePlanner.installBlocker(old, newer))

        assertNotNull(PluginUpdatePlanner.installBlocker(newer, old))
        assertNull(PluginUpdatePlanner.installBlocker(newer, old, allowDowngrade = true))

        val sameDifferentContent = info(
            1, setOf(PluginPermission.NOTIFICATIONS), sha = "b".repeat(64),
        )
        assertNotNull(PluginUpdatePlanner.installBlocker(old, sameDifferentContent))

        val manifest = PluginManifest(
            id = "hello", name = "Hello", version = "1.2.0", versionCode = 2,
            author = "Fikri", description = "x",
            permissions = setOf(PluginPermission.NOTIFICATIONS, PluginPermission.SHELL),
        )
        val grants = PluginUpdatePlanner.grantsAfterUpdate(
            setOf(PluginPermission.NOTIFICATIONS, PluginPermission.APPS), manifest,
        )
        assertEquals(setOf(PluginPermission.NOTIFICATIONS), grants)
    }

    @Test
    fun backupAndProjectStores() {
        val dir = tempDir()
        val draft = PluginTemplateGenerator.draft(
            PluginTemplateKind.NOTIFY, "hello-studio", "Hello Studio", "Fikri",
        )
        val zip = PluginPackager.pack(draft)
        val current = PluginVersionInfo.fromManifest(
            draft.toManifest(), PluginCodec.sha256(zip),
        )
        val updating = current.copy(version = "1.1.0", versionCode = 2)
        val backups = PluginBackupStore(File(dir, "backups"))
        val metadata = backups.saveBackup(current, zip, updating, nowMs = 5000)
        assertEquals(1, backups.listBackups("hello-studio").size)
        val restored = backups.readBackup(metadata)
        assertNotNull(restored)
        assertTrue(zip.contentEquals(restored!!))
        assertEquals(metadata, RollbackMetadata.parse(metadata.toJson()))

        val projects = PluginProjectStore(File(dir, "projects"))
        val created = projects.create(draft)
        assertTrue(File(created.directory, "manifest.json").isFile)
        assertEquals(1, projects.list().size)
        assertEquals("hello-studio", projects.load("hello-studio")!!.draft.id)
        val exported = projects.exportZip("hello-studio")
        assertEquals("hello-studio", PluginCodec.inspectZip(exported.bytes).manifest.id)
        assertTrue(projects.delete("hello-studio"))
        assertTrue(projects.list().isEmpty())
        dir.deleteRecursively()
    }

    // -- DeviceInsights -----------------------------------------------------------

    @Test
    fun metricSeriesTrends() {
        val series = MetricSeries(capacity = 3)
        series.add(MetricSample(0, 90, 35.0, 50, 40, false))
        series.add(MetricSample(1_800_000, 85, 37.0, 60, 40, false))
        series.add(MetricSample(3_600_000, 80, 39.0, 70, 41, false))
        series.add(MetricSample(5_400_000, 75, 38.0, 65, 41, false))
        assertEquals(3, series.size) // capacity enforced
        val drain = series.batteryDrainPerHour()
        assertNotNull(drain)
        assertEquals(10.0, drain!!, 0.01)
        val temps = series.temperatureStats()
        assertNotNull(temps)
        assertEquals(39.0, temps!!.third, 0.01)

        val tooShort = MetricSeries()
        tooShort.add(MetricSample(0, 90, null, null, null, false))
        tooShort.add(MetricSample(60_000, 89, null, null, null, false))
        assertNull(tooShort.batteryDrainPerHour())

        val sample = MetricSample(123, 55, 36.5, 70, 80, true)
        assertEquals(sample, MetricSample.parse(sample.toJsonLine()))
    }

    @Test
    fun healthRecommendations() {
        val calm = HealthAdvisor.recommend(80, 33.0, 50, 40, false, true)
        assertEquals("all_good", calm.single().id)

        val hot = HealthAdvisor.recommend(10, 47.0, 95, 97, false, false, 20.0)
        val ids = hot.map { it.id }
        assertTrue("temp_critical" in ids)
        assertTrue("storage_critical" in ids)
        assertTrue("battery_low" in ids)
        assertTrue("battery_drain" in ids)
        assertTrue("shizuku_inactive" in ids)
        assertEquals(RecommendationPriority.URGENT, hot.first().priority)
    }

    @Test
    fun appOpsAndPermissionParsing() {
        val output = """
            CAMERA: ignore; time=+2h ago
            RECORD_AUDIO: allow
            Uid mode: RUN_IN_BACKGROUND: ignore
            baris tidak dikenal
            POST_NOTIFICATION: default
        """.trimIndent()
        val ops = AppOpsParser.parse(output)
        assertEquals(4, ops.size)
        assertEquals("ignore", ops.first { it.operation == "CAMERA" }.mode)
        assertTrue(ops.first { it.operation == "RUN_IN_BACKGROUND" }.uidMode)

        val permissions = PermissionInsights.classify(
            requested = listOf(
                "android.permission.CAMERA",
                "android.permission.INTERNET",
                "android.permission.RECORD_AUDIO",
            ),
            grantedFlags = listOf(2, 2, 0), // REQUESTED_PERMISSION_GRANTED = 2
        )
        assertTrue(permissions.first { it.shortName == "CAMERA" }.dangerous)
        assertTrue(permissions.first { it.shortName == "CAMERA" }.granted)
        assertFalse(permissions.first { it.shortName == "RECORD_AUDIO" }.granted)
        assertTrue(PermissionInsights.summarize(permissions).contains("2/3"))
    }

    @Test
    fun batchPlannerBlocksProtectedAndNoOps() {
        fun app(
            pkg: String,
            status: AppStatus,
            risk: DebloatRisk = DebloatRisk.AMAN,
            system: Boolean = false,
        ) = AppEntry(
            packageName = pkg, label = pkg, versionName = "1.0", versionCode = 1,
            system = system, status = status, apkSize = 100, dataSize = 10,
            cacheSize = 5, installer = null, firstInstallTime = 0,
            lastUpdateTime = 0, targetSdk = 35, minSdk = 30,
            permissions = emptyList(), risk = risk, riskReason = "alasan",
        )
        val apps = listOf(
            app("com.example.normal", AppStatus.ENABLED),
            app("com.example.off", AppStatus.DISABLED),
            app("com.android.systemui", AppStatus.ENABLED, DebloatRisk.DILINDUNGI, true),
            app("com.example.launcher", AppStatus.ENABLED),
        )
        val plan = BatchActionPlanner.plan(
            apps, ActionType.FREEZE_APP,
            dynamicProtected = mapOf("com.example.launcher" to "launcher"),
        )
        assertEquals(1, plan.allowedItems.size)
        assertEquals(3, plan.blockedItems.size)
        assertTrue(plan.createsRestorePoint)
        assertTrue(plan.requiresConfirmation)
        assertTrue(plan.summary().contains("Restore point"))
        assertTrue(
            plan.blockedItems.any { it.reason.contains("launcher bawaan") }
        )

        val clearData = BatchActionPlanner.plan(
            apps, ActionType.CLEAR_DATA,
            dynamicProtected = mapOf("com.example.launcher" to "launcher"),
        )
        assertEquals(2, clearData.irreversibleCount)
        assertFalse(clearData.createsRestorePoint)
        assertTrue(BatchActionPlanner.planToJson(plan).contains("com.example.normal"))
    }

    @Test
    fun snapshotFormattingHelpers() {
        assertEquals(50, DetailedDeviceSnapshot.percentUsed(100, 50))
        assertNull(DetailedDeviceSnapshot.percentUsed(0, 0))
        assertTrue(DetailedDeviceSnapshot.formatBytes(2L shl 30).contains("GB"))
        assertEquals("1 jam 30 menit", DetailedDeviceSnapshot.formatDuration(5_400_000))
    }

    // -- AutomationV2 ---------------------------------------------------------------

    @Test
    fun descriptorsCoverEveryActionAndTrigger() {
        assertEquals(ActionType.entries.size, AutomationDescriptors.actions.size)
        assertEquals(TriggerType.entries.size, AutomationDescriptors.triggers.size)
        assertFalse(AutomationDescriptors.forType(ActionType.NOTIFY).requiresShizuku)
        assertTrue(AutomationDescriptors.forType(ActionType.FREEZE_APP).requiresShizuku)
        assertTrue(AutomationDescriptors.forType(ActionType.FREEZE_APP).reversible)
        assertFalse(AutomationDescriptors.forType(ActionType.CLEAR_DATA).reversible)
        assertTrue(AutomationDescriptors.byCategory().isNotEmpty())
    }

    @Test
    fun variableExpansion() {
        val result = AutomationVariablesV2.expand(
            "Baterai {battery}% jam {time} kota {kota:Jakarta} {tidak_ada}",
            mapOf("battery" to "73", "time" to "21:45"),
        )
        assertEquals("Baterai 73% jam 21:45 kota Jakarta {tidak_ada}", result.text)
        assertEquals(listOf("tidak_ada"), result.unresolved)
        assertEquals(listOf("kota"), result.usedDefaults)
        assertEquals(
            listOf("battery", "time", "kota", "tidak_ada"),
            AutomationVariablesV2.extractVariables(
                "{battery} {time} {battery} {kota:Jakarta} {tidak_ada}"
            ),
        )
        assertTrue(AutomationVariablesV2.isValidVariableName("battery_1"))
        assertFalse(AutomationVariablesV2.isValidVariableName("1battery"))
    }

    @Test
    fun simulationPredictsWithoutExecuting() {
        val report = AutomationSimulator.simulate(
            actions = listOf(
                OtoAction(ActionType.FREEZE_APP, "com.example.app"),
                OtoAction(ActionType.NOTIFY, "Baterai {battery}%"),
                OtoAction(ActionType.FREEZE_APP, "com.android.systemui"),
                OtoAction(ActionType.SHELL, "rm -rf /"),
            ),
            variables = mapOf("battery" to "73"),
            shizukuActive = false,
            conditionMet = true,
        )
        assertEquals(4, report.steps.size)
        assertTrue(report.steps[0].valid)
        assertEquals("Baterai 73%", report.steps[1].expandedValue)
        assertFalse(report.steps[2].valid) // protected package
        assertFalse(report.steps[3].valid) // blocked shell command
        assertTrue(report.hasErrors)
        assertFalse(report.canRun)
        assertTrue(report.shizukuBlocked)
        assertEquals(Risk.AHLI, report.overallRisk)
        assertEquals(
            listOf(OtoAction(ActionType.UNFREEZE_APP, "com.example.app")),
            report.steps[0].undoPreview,
        )
        assertTrue(report.summary().contains("tidak valid"))

        val clean = AutomationSimulator.simulate(
            actions = listOf(OtoAction(ActionType.NOTIFY, "halo")),
            shizukuActive = false,
            conditionMet = true,
        )
        assertTrue(clean.canRun)
        assertFalse(clean.shizukuBlocked)
    }

    @Test
    fun profileScheduleNextRun() {
        val zone = ZoneId.of("Asia/Jakarta")
        // 2026-12-28 is a Monday.
        val mondayNoon = ZonedDateTime.of(2026, 12, 28, 12, 0, 0, 0, zone)
            .toInstant().toEpochMilli()
        val daily = ProfileSchedule("s1", "Tidur", ScheduleKind.DAILY, "22:30")
        val nextDaily = daily.nextRunAfter(mondayNoon, zone)
        assertEquals(
            ZonedDateTime.of(2026, 12, 28, 22, 30, 0, 0, zone)
                .toInstant().toEpochMilli(),
            nextDaily,
        )
        // After today's run, next is tomorrow.
        val afterRun = ZonedDateTime.of(2026, 12, 28, 23, 0, 0, 0, zone)
            .toInstant().toEpochMilli()
        assertEquals(
            ZonedDateTime.of(2026, 12, 29, 22, 30, 0, 0, zone)
                .toInstant().toEpochMilli(),
            daily.nextRunAfter(afterRun, zone),
        )
        // Weekdays: Friday evening -> Monday.
        val fridayEvening = ZonedDateTime.of(2027, 1, 1, 23, 0, 0, 0, zone)
            .toInstant().toEpochMilli() // 2027-01-01 is a Friday
        val weekdays = ProfileSchedule("s2", "Kerja", ScheduleKind.WEEKDAYS, "07:00")
        assertEquals(
            ZonedDateTime.of(2027, 1, 4, 7, 0, 0, 0, zone)
                .toInstant().toEpochMilli(),
            weekdays.nextRunAfter(fridayEvening, zone),
        )
        val interval = ProfileSchedule(
            "s3", "Gaming", ScheduleKind.INTERVAL,
            intervalMinutes = 60, anchorMs = mondayNoon,
        )
        assertEquals(mondayNoon + 3_600_000, interval.nextRunAfter(mondayNoon, zone))
        assertNull(daily.copy(enabled = false).nextRunAfter(mondayNoon, zone))
        assertFalse(ProfileSchedule("s4", "", ScheduleKind.DAILY, "25:99").isValid)
        assertTrue(daily.describe().contains("Setiap hari"))
    }

    @Test
    fun profileScheduleCodecRoundTrip() {
        val schedules = listOf(
            ProfileSchedule(
                "a", "Tidur", ScheduleKind.CUSTOM_DAYS, "22:30",
                daysOfWeek = setOf(1, 3, 5), condition = ConditionType.SCREEN_OFF,
            ),
            ProfileSchedule(
                "b", "Gaming", ScheduleKind.INTERVAL,
                intervalMinutes = 120, anchorMs = 999, enabled = false,
            ),
        )
        val decoded = ProfileScheduleCodec.decode(ProfileScheduleCodec.encode(schedules))
        assertEquals(schedules, decoded)
        val error = runCatching { ProfileScheduleCodec.decode("{}") }.exceptionOrNull()
        assertNotNull(error)
    }
}
