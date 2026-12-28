package io.github.clovercmd.otozuku.v2

import android.content.Context
import io.github.clovercmd.otozuku.apps.MiniJson
import io.github.clovercmd.otozuku.data.Risk
import io.github.clovercmd.otozuku.data.Validation
import io.github.clovercmd.otozuku.ultimate.PluginAction
import io.github.clovercmd.otozuku.ultimate.PluginActionType
import io.github.clovercmd.otozuku.ultimate.PluginCodec
import io.github.clovercmd.otozuku.ultimate.PluginManifest
import io.github.clovercmd.otozuku.ultimate.PluginPermission
import io.github.clovercmd.otozuku.ultimate.UltimateJson
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Otozuku v2 Plugin Studio core: template generation, validation beyond the
 * install-time checks in [PluginCodec], deterministic ZIP packaging, update
 * diffing with re-consent detection, rollback backups, and local developer
 * projects on disk.
 *
 * Everything produced here still goes through [PluginCodec.inspectZip] when
 * installed, so Studio can never smuggle a package past the installer rules.
 */

// ---------------------------------------------------------------------------
// Templates & drafts
// ---------------------------------------------------------------------------

enum class PluginTemplateKind(
    val label: String,
    val description: String,
    val permissions: Set<PluginPermission>,
) {
    NOTIFY(
        "Notifikasi",
        "Plugin paling aman: satu aksi notifikasi.",
        setOf(PluginPermission.NOTIFICATIONS),
    ),
    WEB_UI(
        "Web UI",
        "Halaman HTML terisolasi dengan jembatan Otozuku.notify.",
        setOf(PluginPermission.NOTIFICATIONS, PluginPermission.FILES),
    ),
    APP_LAUNCHER(
        "Pembuka aplikasi",
        "Membuka aplikasi lain dari aksi plugin.",
        setOf(PluginPermission.APPS),
    ),
    SETTINGS_TWEAK(
        "Tweak pengaturan",
        "Mengubah pengaturan sistem lewat shell (butuh Shizuku).",
        setOf(PluginPermission.SETTINGS, PluginPermission.SHELL),
    ),
    SHELL_TOOL(
        "Alat shell (ahli)",
        "Menjalankan perintah shell lewat Shizuku. Risiko tertinggi.",
        setOf(PluginPermission.SHELL),
    ),
}

data class PluginProjectDraft(
    val id: String,
    val name: String,
    val version: String = "1.0.0",
    val versionCode: Int = 1,
    val author: String,
    val description: String,
    val minOtozukuVersionCode: Int = 4,
    val permissions: Set<PluginPermission> = emptySet(),
    val actions: List<PluginAction> = emptyList(),
    val webUi: String? = null,
    val updateUrl: String? = null,
) {
    fun toManifest(): PluginManifest = PluginManifest(
        schema = 1,
        id = id.trim(),
        name = name.trim(),
        version = version.trim(),
        versionCode = versionCode,
        author = author.trim(),
        description = description.trim(),
        minOtozukuVersionCode = minOtozukuVersionCode,
        permissions = permissions,
        actions = actions,
        webUi = webUi,
        updateUrl = updateUrl,
    )

    companion object {
        fun fromManifest(manifest: PluginManifest): PluginProjectDraft = PluginProjectDraft(
            id = manifest.id,
            name = manifest.name,
            version = manifest.version,
            versionCode = manifest.versionCode,
            author = manifest.author,
            description = manifest.description,
            minOtozukuVersionCode = manifest.minOtozukuVersionCode,
            permissions = manifest.permissions,
            actions = manifest.actions,
            webUi = manifest.webUi,
            updateUrl = manifest.updateUrl,
        )
    }
}

object PluginTemplateGenerator {

    fun draft(
        kind: PluginTemplateKind,
        id: String,
        name: String,
        author: String,
    ): PluginProjectDraft {
        val cleanId = slugify(id).ifBlank { "plugin-baru" }
        val cleanName = name.trim().ifBlank { "Plugin Baru" }
        val cleanAuthor = author.trim().ifBlank { "Pengembang" }
        val action = when (kind) {
            PluginTemplateKind.NOTIFY, PluginTemplateKind.WEB_UI -> PluginAction(
                id = "sapa",
                title = "Kirim sapaan",
                description = "Menampilkan notifikasi dari $cleanName.",
                type = PluginActionType.NOTIFY,
                value = "Halo dari $cleanName.",
                permissions = setOf(PluginPermission.NOTIFICATIONS),
            )
            PluginTemplateKind.APP_LAUNCHER -> PluginAction(
                id = "buka-pengaturan",
                title = "Buka Pengaturan",
                description = "Membuka aplikasi Pengaturan Android.",
                type = PluginActionType.OPEN_APP,
                value = "com.android.settings",
                permissions = setOf(PluginPermission.APPS),
            )
            PluginTemplateKind.SETTINGS_TWEAK -> PluginAction(
                id = "animasi-cepat",
                title = "Animasi 0.5x",
                description = "Mempercepat animasi jendela. Butuh Shizuku aktif.",
                type = PluginActionType.SETTINGS,
                value = "settings put global window_animation_scale 0.5",
                permissions = setOf(PluginPermission.SETTINGS),
            )
            PluginTemplateKind.SHELL_TOOL -> PluginAction(
                id = "identitas-shell",
                title = "Periksa identitas shell",
                description = "Menjalankan id; getenforce lewat Shizuku.",
                type = PluginActionType.SHELL,
                value = "id; getenforce",
                permissions = setOf(PluginPermission.SHELL),
            )
        }
        return PluginProjectDraft(
            id = cleanId,
            name = cleanName,
            author = cleanAuthor,
            description = "Plugin $cleanName dibuat dengan Plugin Studio Otozuku.",
            permissions = kind.permissions,
            actions = listOf(action),
            webUi = if (kind == PluginTemplateKind.WEB_UI) "web/index.html" else null,
        )
    }

    /** Lowercase slug that satisfies the plugin id rules. */
    fun slugify(raw: String): String {
        val slug = raw.trim().lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-', '_')
            .take(64)
        return when {
            slug.isEmpty() -> ""
            slug.first().isDigit() -> "p-$slug".take(64)
            else -> slug
        }
    }

    fun manifestJson(draft: PluginProjectDraft): String {
        val permissions = draft.permissions.sortedBy { it.name }
            .joinToString(", ") { UltimateJson.quote(it.name) }
        val actions = draft.actions.joinToString(",\n") { action ->
            val actionPermissions = action.permissions.sortedBy { it.name }
                .joinToString(", ") { UltimateJson.quote(it.name) }
            "    {\n" +
                "      \"id\": ${UltimateJson.quote(action.id)},\n" +
                "      \"title\": ${UltimateJson.quote(action.title)},\n" +
                "      \"description\": ${UltimateJson.quote(action.description)},\n" +
                "      \"type\": ${UltimateJson.quote(action.type.name)},\n" +
                "      \"value\": ${UltimateJson.quote(action.value)},\n" +
                "      \"permissions\": [$actionPermissions]\n" +
                "    }"
        }
        val webUi = draft.webUi?.let { ",\n  \"webUi\": ${UltimateJson.quote(it)}" } ?: ""
        val updateUrl = draft.updateUrl?.let {
            ",\n  \"updateUrl\": ${UltimateJson.quote(it)}"
        } ?: ""
        return "{\n" +
            "  \"schema\": 1,\n" +
            "  \"id\": ${UltimateJson.quote(draft.id.trim())},\n" +
            "  \"name\": ${UltimateJson.quote(draft.name.trim())},\n" +
            "  \"version\": ${UltimateJson.quote(draft.version.trim())},\n" +
            "  \"versionCode\": ${draft.versionCode},\n" +
            "  \"author\": ${UltimateJson.quote(draft.author.trim())},\n" +
            "  \"description\": ${UltimateJson.quote(draft.description.trim())},\n" +
            "  \"minOtozukuVersionCode\": ${draft.minOtozukuVersionCode},\n" +
            "  \"permissions\": [$permissions],\n" +
            "  \"actions\": [\n$actions\n  ]$webUi$updateUrl\n" +
            "}\n"
    }

    /** Full starter file set for a draft (manifest + README + optional Web UI). */
    fun files(draft: PluginProjectDraft): Map<String, String> {
        val files = linkedMapOf(
            "manifest.json" to manifestJson(draft),
            "README.md" to readme(draft),
        )
        draft.webUi?.let { path -> files[path] = webUiHtml(draft) }
        return files
    }

    fun readme(draft: PluginProjectDraft): String = buildString {
        appendLine("# ${draft.name}")
        appendLine()
        appendLine(draft.description)
        appendLine()
        appendLine("- ID: `${draft.id}`")
        appendLine("- Versi: ${draft.version} (${draft.versionCode})")
        appendLine("- Penulis: ${draft.author}")
        appendLine(
            "- Izin: " + draft.permissions.joinToString { it.name }.ifBlank { "(tidak ada)" }
        )
        appendLine()
        appendLine("## Aksi")
        draft.actions.forEach { action ->
            appendLine("- **${action.title}** (`${action.id}`, ${action.type.name})")
        }
        appendLine()
        appendLine("Dibuat dengan Plugin Studio Otozuku. Pasang ZIP plugin ini dari")
        appendLine("menu Plugin; izin diberikan satu per satu dan dapat dicabut kapan saja.")
    }

    fun webUiHtml(draft: PluginProjectDraft): String = """
        <!doctype html>
        <html lang="id">
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <title>${escapeHtml(draft.name)}</title>
        <body style="font-family:sans-serif;background:#111417;color:#f4f7f2;padding:24px">
          <h1>${escapeHtml(draft.name)}</h1>
          <p>${escapeHtml(draft.description)}</p>
          <button onclick="Otozuku.notify('Halo dari ${escapeHtml(draft.name)}')">
            Kirim notifikasi
          </button>
          <p style="opacity:.7">Web UI plugin berjalan terisolasi. Jembatan yang
          tersedia hanya yang diizinkan manifest dan persetujuan pengguna.</p>
        </body>
        </html>
    """.trimIndent() + "\n"

    private fun escapeHtml(value: String): String = value
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")
}

// ---------------------------------------------------------------------------
// Validation
// ---------------------------------------------------------------------------

enum class ValidationSeverity { ERROR, WARNING, INFO }

data class ValidationIssue(
    val severity: ValidationSeverity,
    val field: String,
    val message: String,
)

data class PluginValidationReport(val issues: List<ValidationIssue>) {
    val errors: List<ValidationIssue>
        get() = issues.filter { it.severity == ValidationSeverity.ERROR }
    val warnings: List<ValidationIssue>
        get() = issues.filter { it.severity == ValidationSeverity.WARNING }
    val isValid: Boolean get() = errors.isEmpty()

    fun summary(): String = when {
        errors.isNotEmpty() -> "${errors.size} error, ${warnings.size} peringatan."
        warnings.isNotEmpty() -> "Valid dengan ${warnings.size} peringatan."
        else -> "Valid, tidak ada masalah."
    }
}

object PluginStudioValidator {
    private val idRegex = Regex("^[a-z][a-z0-9_-]{1,63}$")
    private val versionRegex = Regex("^[0-9]+(\\.[0-9]+){0,3}([.-][A-Za-z0-9.-]+)?$")

    /**
     * Studio-level validation: everything the installer checks, plus
     * authoring guidance (unused permissions, missing README-level info,
     * risky combinations) as warnings instead of hard failures.
     */
    fun validate(draft: PluginProjectDraft): PluginValidationReport {
        val issues = mutableListOf<ValidationIssue>()
        fun error(field: String, message: String) {
            issues += ValidationIssue(ValidationSeverity.ERROR, field, message)
        }
        fun warn(field: String, message: String) {
            issues += ValidationIssue(ValidationSeverity.WARNING, field, message)
        }

        if (!idRegex.matches(draft.id.trim())) {
            error("id", "ID harus 2-64 karakter: huruf kecil awal, lalu huruf/angka/-/_ .")
        }
        if (draft.name.isBlank() || draft.name.length > 100) {
            error("name", "Nama plugin harus 1-100 karakter.")
        }
        if (!versionRegex.matches(draft.version.trim())) {
            error("version", "Versi harus seperti 1.0.0.")
        }
        if (draft.versionCode !in 1..1_000_000) {
            error("versionCode", "versionCode harus 1-1000000 dan naik setiap rilis.")
        }
        if (draft.author.isBlank() || draft.author.length > 100) {
            error("author", "Penulis harus 1-100 karakter.")
        }
        if (draft.description.isBlank()) {
            warn("description", "Deskripsi kosong; pengguna sulit menilai plugin ini.")
        } else if (draft.description.length > 1_000) {
            error("description", "Deskripsi maksimal 1000 karakter.")
        }
        if (draft.minOtozukuVersionCode !in 1..1_000_000) {
            error("minOtozukuVersionCode", "minOtozukuVersionCode tidak valid.")
        }
        draft.updateUrl?.let { url ->
            if (!url.startsWith("https://")) error("updateUrl", "updateUrl harus HTTPS.")
        }
        draft.webUi?.let { webUi ->
            if (!PluginCodec.isSafeEntry(webUi) || !webUi.endsWith(".html", true)) {
                error("webUi", "webUi harus path HTML relatif yang aman.")
            }
            if (PluginPermission.FILES !in draft.permissions) {
                error("permissions", "Plugin Web UI harus mendeklarasikan izin FILES.")
            }
        }

        if (draft.actions.isEmpty() && draft.webUi == null) {
            warn("actions", "Plugin tidak punya aksi maupun Web UI; tidak ada yang bisa dijalankan.")
        }
        if (draft.actions.size > 64) error("actions", "Maksimal 64 aksi per plugin.")
        val seenIds = mutableSetOf<String>()
        for (action in draft.actions) {
            if (!idRegex.matches(action.id)) {
                error("actions", "ID aksi tidak valid: ${action.id}")
            }
            if (!seenIds.add(action.id)) {
                error("actions", "ID aksi duplikat: ${action.id}")
            }
            if (action.title.isBlank() || action.title.length > 100) {
                error("actions", "Judul aksi ${action.id} harus 1-100 karakter.")
            }
            if (action.value.isBlank() || action.value.length > 4_000) {
                error("actions", "Nilai aksi ${action.id} harus 1-4000 karakter.")
            }
            val undeclared = action.permissions - draft.permissions
            if (undeclared.isNotEmpty()) {
                error(
                    "permissions",
                    "Aksi ${action.id} memakai izin yang tidak dideklarasikan: " +
                        undeclared.joinToString { it.name },
                )
            }
            when (action.type) {
                PluginActionType.SHELL -> {
                    if (PluginPermission.SHELL !in action.permissions) {
                        error("permissions", "Aksi shell ${action.id} harus mendeklarasikan SHELL.")
                    }
                    warn(
                        "actions",
                        "Aksi shell ${action.id} berisiko ahli; pengguna harus menyetujui " +
                            "izin SHELL secara eksplisit.",
                    )
                }
                PluginActionType.NOTIFY ->
                    if (PluginPermission.NOTIFICATIONS !in action.permissions) {
                        error("permissions", "Aksi notifikasi ${action.id} butuh izin NOTIFICATIONS.")
                    }
                PluginActionType.OPEN_APP -> {
                    if (!Validation.isValidPackage(action.value.trim())) {
                        error("actions", "Package aksi ${action.id} tidak valid: ${action.value}")
                    }
                    if (PluginPermission.APPS !in action.permissions) {
                        error("permissions", "Aksi buka aplikasi ${action.id} butuh izin APPS.")
                    }
                }
                PluginActionType.SETTINGS ->
                    if (PluginPermission.SETTINGS !in action.permissions) {
                        error("permissions", "Aksi pengaturan ${action.id} butuh izin SETTINGS.")
                    }
            }
        }

        val usedPermissions = draft.actions.flatMap { it.permissions }.toSet() +
            if (draft.webUi != null) setOf(PluginPermission.FILES) else emptySet()
        val unused = draft.permissions - usedPermissions
        if (unused.isNotEmpty()) {
            warn(
                "permissions",
                "Izin dideklarasikan tetapi tidak dipakai aksi mana pun: " +
                    unused.joinToString { it.name } +
                    ". Hapus agar pengguna tidak curiga.",
            )
        }
        if (PluginPermission.SHELL in draft.permissions &&
            draft.actions.none { it.type == PluginActionType.SHELL }
        ) {
            warn("permissions", "Izin SHELL dideklarasikan tanpa aksi shell.")
        }
        return PluginValidationReport(issues)
    }

    /** Validates an existing ZIP the way the installer would, plus warnings. */
    fun validateZip(bytes: ByteArray): PluginValidationReport {
        val inspected = try {
            PluginCodec.inspectZip(bytes)
        } catch (e: IllegalArgumentException) {
            return PluginValidationReport(
                listOf(
                    ValidationIssue(
                        ValidationSeverity.ERROR, "zip",
                        e.message ?: "ZIP plugin tidak valid.",
                    )
                )
            )
        }
        val issues = validate(PluginProjectDraft.fromManifest(inspected.manifest))
            .issues.toMutableList()
        if ("README.md" !in inspected.entries) {
            issues += ValidationIssue(
                ValidationSeverity.WARNING, "zip",
                "Tidak ada README.md; tambahkan penjelasan untuk pengguna.",
            )
        }
        val unknownTopLevel = inspected.entries.keys
            .map { it.substringBefore('/') }.distinct()
            .filter { it !in setOf("manifest.json", "README.md", "web", "assets", "docs") }
        if (unknownTopLevel.isNotEmpty()) {
            issues += ValidationIssue(
                ValidationSeverity.INFO, "zip",
                "Folder/file tambahan: ${unknownTopLevel.joinToString()}. " +
                    "Pastikan memang diperlukan.",
            )
        }
        return PluginValidationReport(issues)
    }
}

// ---------------------------------------------------------------------------
// Packaging
// ---------------------------------------------------------------------------

data class PackResult(
    val bytes: ByteArray,
    val sha256: String,
    val entryCount: Int,
    val totalBytes: Long,
) {
    override fun equals(other: Any?): Boolean =
        other is PackResult && sha256 == other.sha256 && entryCount == other.entryCount

    override fun hashCode(): Int = sha256.hashCode()
}

object PluginPackager {
    /** Fixed ZIP timestamp (1980-01-01) so identical input packs identically. */
    const val FIXED_ENTRY_TIME_MS = 315_532_800_000L

    fun pack(
        draft: PluginProjectDraft,
        extraFiles: Map<String, ByteArray> = emptyMap(),
    ): ByteArray = packWithReport(draft, extraFiles).bytes

    fun packWithReport(
        draft: PluginProjectDraft,
        extraFiles: Map<String, ByteArray> = emptyMap(),
    ): PackResult {
        val report = PluginStudioValidator.validate(draft)
        require(report.isValid) {
            "Draft plugin tidak valid: " +
                report.errors.joinToString("; ") { it.message }
        }
        val entries = linkedMapOf<String, ByteArray>()
        PluginTemplateGenerator.files(draft).forEach { (name, text) ->
            entries[name] = text.toByteArray(Charsets.UTF_8)
        }
        for ((name, data) in extraFiles) {
            val normalized = name.replace('\\', '/')
            require(PluginCodec.isSafeEntry(normalized)) {
                "Path file tambahan tidak aman: $name"
            }
            require(normalized != "manifest.json") {
                "manifest.json dibuat dari draft dan tidak boleh ditimpa file tambahan."
            }
            require(normalized !in entries) { "File duplikat: $normalized" }
            entries[normalized] = data
        }
        return zipEntries(entries)
    }

    /** Packs a project directory (manifest.json must exist at its root). */
    fun packProjectDir(dir: File): PackResult {
        require(dir.isDirectory) { "Folder proyek tidak ditemukan: ${dir.path}" }
        val entries = linkedMapOf<String, ByteArray>()
        var total = 0L
        dir.walkTopDown()
            .filter { it.isFile }
            .sortedBy { it.relativeTo(dir).path }
            .forEach { file ->
                val name = file.relativeTo(dir).path.replace(File.separatorChar, '/')
                if (name.startsWith(".") || name.contains("/.")) return@forEach
                require(PluginCodec.isSafeEntry(name)) { "Path tidak aman: $name" }
                val data = file.readBytes()
                total += data.size
                require(total <= PluginCodec.MAX_UNCOMPRESSED_BYTES) {
                    "Proyek melebihi batas ukuran plugin."
                }
                entries[name] = data
            }
        require("manifest.json" in entries) {
            "manifest.json tidak ditemukan di akar folder proyek."
        }
        // Round-trip through the installer validator before returning.
        val result = zipEntries(entries)
        PluginCodec.inspectZip(result.bytes)
        return result
    }

    private fun zipEntries(entries: Map<String, ByteArray>): PackResult {
        require(entries.size <= PluginCodec.MAX_ENTRIES) { "Terlalu banyak file plugin." }
        val output = ByteArrayOutputStream()
        var total = 0L
        ZipOutputStream(output).use { zip ->
            for ((name, data) in entries.toSortedMap()) {
                total += data.size
                require(total <= PluginCodec.MAX_UNCOMPRESSED_BYTES) {
                    "Isi plugin melebihi batas 40 MB."
                }
                val entry = ZipEntry(name).apply { time = FIXED_ENTRY_TIME_MS }
                zip.putNextEntry(entry)
                zip.write(data)
                zip.closeEntry()
            }
        }
        val bytes = output.toByteArray()
        require(bytes.size <= PluginCodec.MAX_ZIP_BYTES) { "ZIP plugin melebihi batas 20 MB." }
        // The packaged result must pass the exact installer checks.
        PluginCodec.inspectZip(bytes)
        return PackResult(bytes, PluginCodec.sha256(bytes), entries.size, total)
    }
}

// ---------------------------------------------------------------------------
// Update diff & rollback
// ---------------------------------------------------------------------------

data class PluginVersionInfo(
    val id: String,
    val version: String,
    val versionCode: Int,
    val sha256: String,
    val permissions: Set<PluginPermission>,
    val actionIds: Set<String>,
    val risk: Risk,
) {
    companion object {
        fun fromManifest(manifest: PluginManifest, sha256: String = ""): PluginVersionInfo =
            PluginVersionInfo(
                id = manifest.id,
                version = manifest.version,
                versionCode = manifest.versionCode,
                sha256 = sha256,
                permissions = manifest.permissions,
                actionIds = manifest.actions.map { it.id }.toSet(),
                risk = manifest.risk,
            )
    }
}

enum class VersionDirection { UPGRADE, DOWNGRADE, SAME_VERSION, DIFFERENT_PLUGIN }

data class PluginUpdateDiff(
    val from: PluginVersionInfo,
    val to: PluginVersionInfo,
    val direction: VersionDirection,
    val addedPermissions: Set<PluginPermission>,
    val removedPermissions: Set<PluginPermission>,
    val addedActions: Set<String>,
    val removedActions: Set<String>,
) {
    /** New permissions must be re-approved; old grants must not carry over silently. */
    val requiresReconsent: Boolean get() = addedPermissions.isNotEmpty()

    fun summaryLines(): List<String> {
        val lines = mutableListOf<String>()
        lines += when (direction) {
            VersionDirection.UPGRADE ->
                "Update ${from.version} (${from.versionCode}) → ${to.version} (${to.versionCode})."
            VersionDirection.DOWNGRADE ->
                "Downgrade ${from.version} (${from.versionCode}) → ${to.version} (${to.versionCode})."
            VersionDirection.SAME_VERSION ->
                "Versi sama (${to.version}); isi paket ${if (from.sha256 == to.sha256) "identik" else "berbeda"}."
            VersionDirection.DIFFERENT_PLUGIN ->
                "Plugin berbeda (${from.id} → ${to.id}); ini bukan update."
        }
        if (addedPermissions.isNotEmpty()) {
            lines += "Izin baru (butuh persetujuan ulang): " +
                addedPermissions.joinToString { it.label }
        }
        if (removedPermissions.isNotEmpty()) {
            lines += "Izin dihapus: " + removedPermissions.joinToString { it.label }
        }
        if (addedActions.isNotEmpty()) lines += "Aksi baru: ${addedActions.sorted().joinToString()}"
        if (removedActions.isNotEmpty()) {
            lines += "Aksi dihapus: ${removedActions.sorted().joinToString()}"
        }
        if (to.risk != from.risk) lines += "Risiko berubah: ${from.risk.label} → ${to.risk.label}."
        return lines
    }
}

data class RollbackMetadata(
    val pluginId: String,
    val fromVersion: String,
    val fromVersionCode: Int,
    val toVersion: String,
    val toVersionCode: Int,
    val backupSha256: String,
    val createdAtMs: Long,
    val note: String = "",
) {
    fun toJson(): String =
        "{\"pluginId\":${UltimateJson.quote(pluginId)}," +
            "\"fromVersion\":${UltimateJson.quote(fromVersion)}," +
            "\"fromVersionCode\":$fromVersionCode," +
            "\"toVersion\":${UltimateJson.quote(toVersion)}," +
            "\"toVersionCode\":$toVersionCode," +
            "\"backupSha256\":${UltimateJson.quote(backupSha256)}," +
            "\"createdAtMs\":$createdAtMs," +
            "\"note\":${UltimateJson.quote(note)}}"

    companion object {
        fun parse(json: String): RollbackMetadata? {
            val root = runCatching { MiniJson.parse(json) as? Map<*, *> }.getOrNull()
                ?: return null
            val pluginId = (root["pluginId"] as? String)?.takeIf { it.isNotBlank() }
                ?: return null
            return RollbackMetadata(
                pluginId = pluginId,
                fromVersion = (root["fromVersion"] as? String).orEmpty(),
                fromVersionCode = (root["fromVersionCode"] as? Number)?.toInt() ?: 0,
                toVersion = (root["toVersion"] as? String).orEmpty(),
                toVersionCode = (root["toVersionCode"] as? Number)?.toInt() ?: 0,
                backupSha256 = (root["backupSha256"] as? String).orEmpty(),
                createdAtMs = (root["createdAtMs"] as? Number)?.toLong() ?: 0L,
                note = (root["note"] as? String).orEmpty(),
            )
        }
    }
}

object PluginUpdatePlanner {

    fun diff(from: PluginVersionInfo, to: PluginVersionInfo): PluginUpdateDiff {
        val direction = when {
            from.id != to.id -> VersionDirection.DIFFERENT_PLUGIN
            to.versionCode > from.versionCode -> VersionDirection.UPGRADE
            to.versionCode < from.versionCode -> VersionDirection.DOWNGRADE
            else -> VersionDirection.SAME_VERSION
        }
        return PluginUpdateDiff(
            from = from,
            to = to,
            direction = direction,
            addedPermissions = to.permissions - from.permissions,
            removedPermissions = from.permissions - to.permissions,
            addedActions = to.actionIds - from.actionIds,
            removedActions = from.actionIds - to.actionIds,
        )
    }

    /** Null when installing [to] over [from] is acceptable. */
    fun installBlocker(
        from: PluginVersionInfo?,
        to: PluginVersionInfo,
        allowDowngrade: Boolean = false,
    ): String? {
        if (from == null) return null
        val diff = diff(from, to)
        return when (diff.direction) {
            VersionDirection.DIFFERENT_PLUGIN ->
                "Paket ini plugin berbeda (${to.id}), bukan update ${from.id}."
            VersionDirection.DOWNGRADE -> if (allowDowngrade) null else
                "Versi ${to.version} lebih lama dari terpasang ${from.version}. " +
                    "Downgrade hanya lewat rollback eksplisit."
            VersionDirection.SAME_VERSION ->
                if (from.sha256.isNotEmpty() && to.sha256.isNotEmpty() &&
                    from.sha256 != to.sha256
                ) {
                    "Versi sama tetapi isi paket berbeda (SHA-256 tidak cocok). " +
                        "Naikkan versionCode untuk rilis baru."
                } else {
                    null
                }
            VersionDirection.UPGRADE -> null
        }
    }

    /**
     * Permissions that stay granted after an update: previously granted ∩
     * still declared. Newly added permissions always start ungranted.
     */
    fun grantsAfterUpdate(
        previouslyGranted: Set<PluginPermission>,
        newManifest: PluginManifest,
    ): Set<PluginPermission> = previouslyGranted.intersect(newManifest.permissions)
}

/**
 * Stores previous plugin ZIPs so an update can be rolled back. Backups are
 * verified against their recorded SHA-256 before being handed back.
 */
class PluginBackupStore(private val root: File) {

    @Synchronized
    fun saveBackup(
        current: PluginVersionInfo,
        currentZipBytes: ByteArray,
        updatingTo: PluginVersionInfo,
        nowMs: Long = System.currentTimeMillis(),
        note: String = "",
    ): RollbackMetadata {
        require(current.id == updatingTo.id) { "Backup hanya untuk plugin yang sama." }
        PluginCodec.inspectZip(currentZipBytes) // never store an invalid backup
        val dir = pluginDir(current.id).apply { mkdirs() }
        val metadata = RollbackMetadata(
            pluginId = current.id,
            fromVersion = current.version,
            fromVersionCode = current.versionCode,
            toVersion = updatingTo.version,
            toVersionCode = updatingTo.versionCode,
            backupSha256 = PluginCodec.sha256(currentZipBytes),
            createdAtMs = nowMs,
            note = note,
        )
        File(dir, backupFileName(metadata)).writeBytes(currentZipBytes)
        File(dir, backupFileName(metadata) + ".json").writeText(metadata.toJson())
        prune(current.id)
        return metadata
    }

    @Synchronized
    fun listBackups(pluginId: String): List<RollbackMetadata> {
        val dir = pluginDir(pluginId)
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles { file -> file.name.endsWith(".zip.json") }
            .orEmpty()
            .mapNotNull { RollbackMetadata.parse(runCatching { it.readText() }.getOrDefault("")) }
            .sortedByDescending { it.createdAtMs }
    }

    /** Returns verified backup bytes, or null if missing/corrupt. */
    @Synchronized
    fun readBackup(metadata: RollbackMetadata): ByteArray? {
        val file = File(pluginDir(metadata.pluginId), backupFileName(metadata))
        if (!file.isFile) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (PluginCodec.sha256(bytes) != metadata.backupSha256) return null
        return bytes
    }

    @Synchronized
    fun deleteBackups(pluginId: String) {
        pluginDir(pluginId).deleteRecursively()
    }

    private fun prune(pluginId: String) {
        val backups = listBackups(pluginId)
        backups.drop(MAX_BACKUPS_PER_PLUGIN).forEach { metadata ->
            val dir = pluginDir(pluginId)
            File(dir, backupFileName(metadata)).delete()
            File(dir, backupFileName(metadata) + ".json").delete()
        }
    }

    private fun pluginDir(pluginId: String): File {
        val safe = PluginTemplateGenerator.slugify(pluginId)
        require(safe.isNotBlank()) { "ID plugin tidak valid." }
        return File(root, safe)
    }

    private fun backupFileName(metadata: RollbackMetadata): String =
        "${metadata.pluginId}-${metadata.fromVersionCode}-${metadata.createdAtMs}.zip"

    companion object {
        const val MAX_BACKUPS_PER_PLUGIN = 3

        fun forContext(context: Context): PluginBackupStore =
            PluginBackupStore(File(File(context.filesDir, "v2"), "plugin-backups"))
    }
}

// ---------------------------------------------------------------------------
// Local developer projects
// ---------------------------------------------------------------------------

data class LocalPluginProject(
    val draft: PluginProjectDraft,
    val directory: File,
    val updatedAtMs: Long,
)

/**
 * Developer projects stored as plain files (manifest.json + README + web/)
 * so they can be inspected, zipped, or shared without a database.
 */
class PluginProjectStore(private val root: File) {

    @Synchronized
    fun create(draft: PluginProjectDraft): LocalPluginProject {
        val report = PluginStudioValidator.validate(draft)
        require(report.isValid) {
            "Draft tidak valid: " + report.errors.joinToString("; ") { it.message }
        }
        val dir = projectDir(draft.id)
        require(!dir.exists()) { "Proyek ${draft.id} sudah ada." }
        writeProject(dir, draft)
        return LocalPluginProject(draft, dir, dir.lastModified())
    }

    @Synchronized
    fun save(draft: PluginProjectDraft): LocalPluginProject {
        val report = PluginStudioValidator.validate(draft)
        require(report.isValid) {
            "Draft tidak valid: " + report.errors.joinToString("; ") { it.message }
        }
        val dir = projectDir(draft.id)
        writeProject(dir, draft)
        return LocalPluginProject(draft, dir, System.currentTimeMillis())
    }

    @Synchronized
    fun list(): List<LocalPluginProject> {
        if (!root.isDirectory) return emptyList()
        return root.listFiles { file -> file.isDirectory }
            .orEmpty()
            .mapNotNull { dir -> load(dir.name) }
            .sortedByDescending { it.updatedAtMs }
    }

    @Synchronized
    fun load(id: String): LocalPluginProject? {
        val dir = projectDir(id)
        val manifestFile = File(dir, "manifest.json")
        if (!manifestFile.isFile) return null
        val manifest = runCatching {
            PluginCodec.parseManifest(manifestFile.readText())
        }.getOrNull() ?: return null
        return LocalPluginProject(
            draft = PluginProjectDraft.fromManifest(manifest),
            directory = dir,
            updatedAtMs = manifestFile.lastModified(),
        )
    }

    @Synchronized
    fun delete(id: String): Boolean = projectDir(id).deleteRecursively()

    @Synchronized
    fun exportZip(id: String): PackResult {
        val project = load(id) ?: error("Proyek $id tidak ditemukan.")
        return PluginPackager.packProjectDir(project.directory)
    }

    private fun writeProject(dir: File, draft: PluginProjectDraft) {
        dir.mkdirs()
        PluginTemplateGenerator.files(draft).forEach { (name, text) ->
            val file = File(dir, name)
            require(file.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
                "Path proyek keluar dari folder: $name"
            }
            file.parentFile?.mkdirs()
            file.writeText(text)
        }
    }

    private fun projectDir(id: String): File {
        val safe = PluginTemplateGenerator.slugify(id)
        require(safe.isNotBlank() && safe == id.trim().lowercase()) {
            "ID proyek tidak valid: $id"
        }
        return File(root, safe)
    }

    companion object {
        fun forContext(context: Context): PluginProjectStore =
            PluginProjectStore(File(File(context.filesDir, "v2"), "plugin-projects"))
    }
}
