package io.github.clovercmd.otozuku.v2

import android.content.Context
import io.github.clovercmd.otozuku.apps.MiniJson
import io.github.clovercmd.otozuku.ultimate.UltimateJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Base64

/**
 * Otozuku v2 library + Supabase client.
 *
 * Two layers:
 * 1. Local library state that always works offline: catalog cache,
 *    favorites, and download history ([LibraryLocalStore]).
 * 2. A Supabase REST/Auth client ([SupabaseClient]) that is ready to use
 *    once the user/project provides a Project URL + anon (publishable) key.
 *    Until then every call returns an honest "belum dikonfigurasi" error
 *    instead of pretending to talk to a server.
 *
 * Security rules:
 * - Only the anon/publishable key belongs in the app. A `service_role` key
 *   is detected (JWT `role` claim) and rejected; it must never ship in a
 *   client because it bypasses Row Level Security.
 * - Access/refresh tokens are kept in private SharedPreferences. That is
 *   app-sandbox storage, not encrypted storage; see [SupabaseSessionStore].
 * - Authorization still depends on the project's RLS policies. This client
 *   sends the user's JWT for writes; the server decides what is allowed.
 */

// ---------------------------------------------------------------------------
// Models
// ---------------------------------------------------------------------------

enum class LibrarySource(val label: String) {
    REPOSITORY("Repository JSON"),
    SUPABASE("Supabase"),
    LOCAL("Lokal"),
}

data class LibraryPlugin(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val downloadUrl: String,
    val sha256: String,
    val permissions: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val downloads: Long = 0,
    val rating: Double? = null,
    val updatedAtMs: Long? = null,
    val source: LibrarySource = LibrarySource.SUPABASE,
    val ownerId: String? = null,
)

data class LibraryPost(
    val id: String,
    val authorId: String?,
    val authorName: String,
    val title: String,
    val body: String,
    val pluginId: String? = null,
    val createdAtMs: Long? = null,
    val likes: Long = 0,
)

data class UserProfile(
    val id: String,
    val username: String,
    val displayName: String,
    val bio: String = "",
    val avatarUrl: String? = null,
)

data class DownloadRecord(
    val pluginId: String,
    val name: String,
    val version: String,
    val atMs: Long,
    val success: Boolean,
    val bytes: Long = 0,
    val sha256: String = "",
    val message: String = "",
)

enum class LibrarySort(val label: String) {
    POPULAR("Paling banyak diunduh"),
    NEWEST("Terbaru"),
    NAME("Nama"),
    RATING("Rating"),
}

object LibraryQuery {
    fun search(
        plugins: List<LibraryPlugin>,
        query: String = "",
        tag: String? = null,
        sort: LibrarySort = LibrarySort.POPULAR,
        favoritesOnly: Set<String>? = null,
    ): List<LibraryPlugin> {
        val q = query.trim().lowercase()
        val filtered = plugins.filter { plugin ->
            (favoritesOnly == null || plugin.id in favoritesOnly) &&
                (tag.isNullOrBlank() || plugin.tags.any { it.equals(tag, ignoreCase = true) }) &&
                (q.isEmpty() ||
                    plugin.name.lowercase().contains(q) ||
                    plugin.author.lowercase().contains(q) ||
                    plugin.description.lowercase().contains(q) ||
                    plugin.id.lowercase().contains(q) ||
                    plugin.tags.any { it.lowercase().contains(q) })
        }
        return when (sort) {
            LibrarySort.POPULAR -> filtered.sortedByDescending { it.downloads }
            LibrarySort.NEWEST -> filtered.sortedByDescending { it.updatedAtMs ?: 0L }
            LibrarySort.NAME -> filtered.sortedBy { it.name.lowercase() }
            LibrarySort.RATING -> filtered.sortedByDescending { it.rating ?: -1.0 }
        }
    }

    /**
     * Merges catalogs (e.g. repository JSON + Supabase) de-duplicated by id.
     * On conflict the entry with the newer [LibraryPlugin.updatedAtMs] wins;
     * ties keep the primary catalog's entry.
     */
    fun mergeCatalogs(
        primary: List<LibraryPlugin>,
        secondary: List<LibraryPlugin>,
    ): List<LibraryPlugin> {
        val byId = linkedMapOf<String, LibraryPlugin>()
        for (plugin in secondary) byId[plugin.id] = plugin
        for (plugin in primary) {
            val existing = byId[plugin.id]
            byId[plugin.id] = when {
                existing == null -> plugin
                (plugin.updatedAtMs ?: 0L) >= (existing.updatedAtMs ?: 0L) -> plugin
                else -> existing
            }
        }
        return byId.values.toList()
    }

    fun allTags(plugins: List<LibraryPlugin>): List<String> =
        plugins.flatMap { it.tags }.map { it.trim() }
            .filter { it.isNotEmpty() }.distinct().sorted()
}

// ---------------------------------------------------------------------------
// Local library store (cache / favorites / download history)
// ---------------------------------------------------------------------------

/**
 * File-backed local library state. Construct with a directory so it is
 * unit-testable; use [forContext] in the app.
 */
class LibraryLocalStore(private val dir: File) {

    private val cacheFile get() = File(dir, "catalog-cache.json")
    private val favoritesFile get() = File(dir, "favorites.json")
    private val downloadsFile get() = File(dir, "downloads.jsonl")

    data class CachedCatalog(val plugins: List<LibraryPlugin>, val cachedAtMs: Long) {
        fun isStale(nowMs: Long, ttlMs: Long = DEFAULT_TTL_MS): Boolean =
            nowMs - cachedAtMs > ttlMs

        companion object {
            const val DEFAULT_TTL_MS = 6L * 60 * 60 * 1000
        }
    }

    @Synchronized
    fun saveCatalog(plugins: List<LibraryPlugin>, nowMs: Long = System.currentTimeMillis()) {
        dir.mkdirs()
        val items = plugins.joinToString(",\n") { SupabaseCodec.pluginToJson(it) }
        cacheFile.writeText("{\"cachedAtMs\":$nowMs,\"plugins\":[\n$items\n]}\n")
    }

    @Synchronized
    fun loadCatalog(): CachedCatalog? {
        if (!cacheFile.isFile) return null
        val root = runCatching { MiniJson.parse(cacheFile.readText()) as? Map<*, *> }
            .getOrNull() ?: return null
        val cachedAt = (root["cachedAtMs"] as? Number)?.toLong() ?: return null
        val raw = root["plugins"] as? List<*> ?: return null
        val plugins = raw.mapNotNull { SupabaseCodec.pluginFromMap(it as? Map<*, *>) }
        return CachedCatalog(plugins, cachedAt)
    }

    @Synchronized
    fun clearCatalog() {
        runCatching { cacheFile.delete() }
    }

    @Synchronized
    fun favorites(): Set<String> {
        if (!favoritesFile.isFile) return emptySet()
        val parsed = runCatching { MiniJson.parse(favoritesFile.readText()) as? List<*> }
            .getOrNull() ?: return emptySet()
        return parsed.mapNotNull { it as? String }.filter { it.isNotBlank() }.toSet()
    }

    @Synchronized
    fun isFavorite(pluginId: String): Boolean = pluginId in favorites()

    /** Returns the new favorite state. */
    @Synchronized
    fun toggleFavorite(pluginId: String): Boolean {
        val next = favorites().toMutableSet()
        val nowFavorite = if (pluginId in next) {
            next.remove(pluginId); false
        } else {
            next.add(pluginId); true
        }
        dir.mkdirs()
        favoritesFile.writeText(
            next.sorted().joinToString(",", "[", "]") { UltimateJson.quote(it) }
        )
        return nowFavorite
    }

    @Synchronized
    fun recordDownload(record: DownloadRecord) {
        dir.mkdirs()
        downloadsFile.appendText(SupabaseCodec.downloadToJson(record) + "\n")
        pruneDownloads()
    }

    @Synchronized
    fun downloadHistory(limit: Int = 100): List<DownloadRecord> {
        if (!downloadsFile.isFile) return emptyList()
        return runCatching {
            downloadsFile.readLines()
                .mapNotNull { SupabaseCodec.downloadFromJson(it) }
                .sortedByDescending { it.atMs }
                .take(limit.coerceAtLeast(0))
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun clearDownloadHistory() {
        runCatching { downloadsFile.delete() }
    }

    private fun pruneDownloads() {
        if (!downloadsFile.isFile || downloadsFile.length() < 256 * 1024) return
        val kept = downloadHistory(MAX_DOWNLOAD_RECORDS)
            .sortedBy { it.atMs }
        downloadsFile.writeText(
            kept.joinToString("\n", postfix = if (kept.isEmpty()) "" else "\n") {
                SupabaseCodec.downloadToJson(it)
            }
        )
    }

    companion object {
        const val MAX_DOWNLOAD_RECORDS = 500

        fun forContext(context: Context): LibraryLocalStore =
            LibraryLocalStore(File(File(context.filesDir, "v2"), "library"))
    }
}

// ---------------------------------------------------------------------------
// Supabase configuration & session
// ---------------------------------------------------------------------------

data class SupabaseConfig(
    val projectUrl: String = "",
    val anonKey: String = "",
) {
    val normalizedUrl: String get() = projectUrl.trim().trimEnd('/')

    val isConfigured: Boolean get() = validationError() == null

    /** Null when usable; otherwise an honest, user-facing reason. */
    fun validationError(): String? {
        val url = normalizedUrl
        if (url.isEmpty() || anonKey.isBlank()) {
            return "Supabase belum dikonfigurasi. Isi Project URL dan anon/publishable " +
                "key proyek Supabase untuk mengaktifkan akun dan katalog online."
        }
        if (!url.startsWith("https://")) {
            return "Project URL Supabase harus HTTPS."
        }
        val host = runCatching { URL(url).host }.getOrNull().orEmpty()
        if (host.isEmpty() || !host.contains('.')) {
            return "Project URL Supabase tidak valid."
        }
        if (decodeJwtRole(anonKey.trim()) == "service_role") {
            return "Key yang dimasukkan adalah service_role key. Key itu melewati " +
                "Row Level Security dan tidak boleh disimpan di aplikasi. " +
                "Gunakan anon/publishable key."
        }
        return null
    }

    companion object {
        /**
         * Reads the `role` claim from a Supabase JWT key without verifying
         * the signature (verification is the server's job). Returns null for
         * non-JWT keys such as newer `sb_publishable_...` keys.
         */
        fun decodeJwtRole(key: String): String? {
            val parts = key.trim().split('.')
            if (parts.size != 3) return null
            val payload = runCatching {
                val padded = parts[1].padEnd((parts[1].length + 3) / 4 * 4, '=')
                String(Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
            }.getOrNull() ?: return null
            val root = runCatching { MiniJson.parse(payload) as? Map<*, *> }.getOrNull()
                ?: return null
            return root["role"] as? String
        }

        fun isValidEmail(email: String): Boolean {
            val value = email.trim()
            return value.length in 3..254 &&
                Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(value)
        }

        /** Returns an error message, or null when the password is acceptable. */
        fun passwordError(password: String): String? = when {
            password.length < 8 -> "Kata sandi minimal 8 karakter."
            password.length > 128 -> "Kata sandi terlalu panjang (maksimal 128)."
            else -> null
        }
    }
}

object SupabaseConfigStore {
    private const val PREFS = "otozuku_v2_supabase"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): SupabaseConfig = SupabaseConfig(
        projectUrl = prefs(context).getString("project_url", "") ?: "",
        anonKey = prefs(context).getString("anon_key", "") ?: "",
    )

    /** Rejects invalid config (including service_role keys) before saving. */
    fun save(context: Context, config: SupabaseConfig): String? {
        config.validationError()?.let { return it }
        prefs(context).edit()
            .putString("project_url", config.normalizedUrl)
            .putString("anon_key", config.anonKey.trim())
            .apply()
        return null
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}

data class SupabaseSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val userId: String?,
    val email: String?,
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis(), skewMs: Long = 30_000): Boolean =
        nowMs + skewMs >= expiresAtMs
}

/**
 * Persists the session in private SharedPreferences (app sandbox). This is
 * not encrypted storage; a future hardening step can move it behind the
 * Android Keystore. Tokens are never written to the audit log.
 */
object SupabaseSessionStore {
    private const val PREFS = "otozuku_v2_supabase_session"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(context: Context, session: SupabaseSession) {
        prefs(context).edit()
            .putString("access_token", session.accessToken)
            .putString("refresh_token", session.refreshToken)
            .putLong("expires_at", session.expiresAtMs)
            .putString("user_id", session.userId)
            .putString("email", session.email)
            .apply()
    }

    fun load(context: Context): SupabaseSession? {
        val p = prefs(context)
        val access = p.getString("access_token", null)?.takeIf { it.isNotBlank() }
            ?: return null
        val refresh = p.getString("refresh_token", null)?.takeIf { it.isNotBlank() }
            ?: return null
        return SupabaseSession(
            accessToken = access,
            refreshToken = refresh,
            expiresAtMs = p.getLong("expires_at", 0L),
            userId = p.getString("user_id", null),
            email = p.getString("email", null),
        )
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}

// ---------------------------------------------------------------------------
// Result type & JSON codec (pure, unit-tested)
// ---------------------------------------------------------------------------

sealed interface SupabaseResult<out T> {
    data class Ok<T>(val value: T) : SupabaseResult<T>
    data class Err(val message: String, val httpCode: Int? = null) : SupabaseResult<Nothing>

    fun getOrNull(): T? = (this as? Ok)?.value
    fun errorOrNull(): String? = (this as? Err)?.message
}

object SupabaseCodec {

    fun authBody(email: String, password: String): String =
        "{\"email\":${UltimateJson.quote(email.trim())}," +
            "\"password\":${UltimateJson.quote(password)}}"

    fun refreshBody(refreshToken: String): String =
        "{\"refresh_token\":${UltimateJson.quote(refreshToken)}}"

    /** Parses a GoTrue token response. Null when it is not a session. */
    fun parseSession(json: String, nowMs: Long = System.currentTimeMillis()): SupabaseSession? {
        val root = runCatching { MiniJson.parse(json) as? Map<*, *> }.getOrNull()
            ?: return null
        val access = (root["access_token"] as? String)?.takeIf { it.isNotBlank() }
            ?: return null
        val refresh = (root["refresh_token"] as? String)?.takeIf { it.isNotBlank() }
            ?: return null
        val expiresInSec = (root["expires_in"] as? Number)?.toLong() ?: 3600L
        val expiresAtSec = (root["expires_at"] as? Number)?.toLong()
        val user = root["user"] as? Map<*, *>
        return SupabaseSession(
            accessToken = access,
            refreshToken = refresh,
            expiresAtMs = expiresAtSec?.times(1000) ?: (nowMs + expiresInSec * 1000),
            userId = user?.get("id") as? String,
            email = user?.get("email") as? String,
        )
    }

    fun parsePlugins(json: String): List<LibraryPlugin> {
        val raw = runCatching { MiniJson.parse(json) as? List<*> }.getOrNull()
            ?: return emptyList()
        return raw.mapNotNull { pluginFromMap(it as? Map<*, *>) }
    }

    fun pluginFromMap(obj: Map<*, *>?): LibraryPlugin? {
        if (obj == null) return null
        fun str(key: String): String = (obj[key] as? String)?.trim().orEmpty()
        val id = str("id").ifBlank { str("slug") }
        val name = str("name")
        if (id.isBlank() || name.isBlank()) return null
        val source = runCatching {
            LibrarySource.valueOf(str("source").uppercase())
        }.getOrDefault(LibrarySource.SUPABASE)
        return LibraryPlugin(
            id = id,
            name = name,
            version = str("version").ifBlank { "1.0.0" },
            author = str("author").ifBlank { str("author_name") },
            description = str("description"),
            downloadUrl = str("download_url").ifBlank { str("downloadUrl") },
            sha256 = str("sha256").lowercase(),
            permissions = stringList(obj["permissions"]),
            tags = stringList(obj["tags"]),
            downloads = (obj["downloads"] as? Number)?.toLong() ?: 0L,
            rating = (obj["rating"] as? Number)?.toDouble(),
            updatedAtMs = parseTimestamp(obj["updated_at"]) ?: parseTimestamp(obj["updatedAtMs"]),
            source = source,
            ownerId = str("owner_id").ifBlank { null },
        )
    }

    fun pluginToJson(plugin: LibraryPlugin): String {
        val permissions = plugin.permissions.joinToString(",", "[", "]") {
            UltimateJson.quote(it)
        }
        val tags = plugin.tags.joinToString(",", "[", "]") { UltimateJson.quote(it) }
        val rating = plugin.rating?.toString() ?: "null"
        val updated = plugin.updatedAtMs?.toString() ?: "null"
        val owner = plugin.ownerId?.let { UltimateJson.quote(it) } ?: "null"
        return "{" +
            "\"id\":${UltimateJson.quote(plugin.id)}," +
            "\"name\":${UltimateJson.quote(plugin.name)}," +
            "\"version\":${UltimateJson.quote(plugin.version)}," +
            "\"author\":${UltimateJson.quote(plugin.author)}," +
            "\"description\":${UltimateJson.quote(plugin.description)}," +
            "\"download_url\":${UltimateJson.quote(plugin.downloadUrl)}," +
            "\"sha256\":${UltimateJson.quote(plugin.sha256)}," +
            "\"permissions\":$permissions,\"tags\":$tags," +
            "\"downloads\":${plugin.downloads},\"rating\":$rating," +
            "\"updatedAtMs\":$updated,\"source\":${UltimateJson.quote(plugin.source.name)}," +
            "\"owner_id\":$owner}"
    }

    /** Body for creating/updating a plugin row (server owns id/downloads). */
    fun pluginUpsertBody(plugin: LibraryPlugin, ownerId: String?): String {
        val permissions = plugin.permissions.joinToString(",", "[", "]") {
            UltimateJson.quote(it)
        }
        val tags = plugin.tags.joinToString(",", "[", "]") { UltimateJson.quote(it) }
        val owner = ownerId?.let { ",\"owner_id\":${UltimateJson.quote(it)}" } ?: ""
        return "{" +
            "\"slug\":${UltimateJson.quote(plugin.id)}," +
            "\"name\":${UltimateJson.quote(plugin.name)}," +
            "\"version\":${UltimateJson.quote(plugin.version)}," +
            "\"author\":${UltimateJson.quote(plugin.author)}," +
            "\"description\":${UltimateJson.quote(plugin.description)}," +
            "\"download_url\":${UltimateJson.quote(plugin.downloadUrl)}," +
            "\"sha256\":${UltimateJson.quote(plugin.sha256)}," +
            "\"permissions\":$permissions,\"tags\":$tags$owner}"
    }

    fun parsePosts(json: String): List<LibraryPost> {
        val raw = runCatching { MiniJson.parse(json) as? List<*> }.getOrNull()
            ?: return emptyList()
        return raw.mapNotNull { postFromMap(it as? Map<*, *>) }
    }

    fun postFromMap(obj: Map<*, *>?): LibraryPost? {
        if (obj == null) return null
        fun str(key: String): String = (obj[key] as? String)?.trim().orEmpty()
        val id = str("id")
        val title = str("title")
        if (id.isBlank() || title.isBlank()) return null
        return LibraryPost(
            id = id,
            authorId = str("author_id").ifBlank { null },
            authorName = str("author_name").ifBlank { "Pengguna" },
            title = title,
            body = str("body"),
            pluginId = str("plugin_id").ifBlank { null },
            createdAtMs = parseTimestamp(obj["created_at"]),
            likes = (obj["likes"] as? Number)?.toLong() ?: 0L,
        )
    }

    fun postBody(post: LibraryPost): String {
        val plugin = post.pluginId?.let { ",\"plugin_id\":${UltimateJson.quote(it)}" } ?: ""
        val author = post.authorId?.let { ",\"author_id\":${UltimateJson.quote(it)}" } ?: ""
        return "{\"title\":${UltimateJson.quote(post.title)}," +
            "\"body\":${UltimateJson.quote(post.body)}," +
            "\"author_name\":${UltimateJson.quote(post.authorName)}$plugin$author}"
    }

    fun parseProfile(json: String): UserProfile? {
        val parsed = runCatching { MiniJson.parse(json) }.getOrNull()
        val obj = when (parsed) {
            is List<*> -> parsed.firstOrNull() as? Map<*, *>
            is Map<*, *> -> parsed
            else -> null
        } ?: return null
        fun str(key: String): String = (obj[key] as? String)?.trim().orEmpty()
        val id = str("id")
        if (id.isBlank()) return null
        return UserProfile(
            id = id,
            username = str("username"),
            displayName = str("display_name").ifBlank { str("username") },
            bio = str("bio"),
            avatarUrl = str("avatar_url").ifBlank { null },
        )
    }

    fun profileBody(profile: UserProfile): String {
        val avatar = profile.avatarUrl?.let {
            ",\"avatar_url\":${UltimateJson.quote(it)}"
        } ?: ""
        return "{\"id\":${UltimateJson.quote(profile.id)}," +
            "\"username\":${UltimateJson.quote(profile.username)}," +
            "\"display_name\":${UltimateJson.quote(profile.displayName)}," +
            "\"bio\":${UltimateJson.quote(profile.bio)}$avatar}"
    }

    fun downloadToJson(record: DownloadRecord): String =
        "{\"pluginId\":${UltimateJson.quote(record.pluginId)}," +
            "\"name\":${UltimateJson.quote(record.name)}," +
            "\"version\":${UltimateJson.quote(record.version)}," +
            "\"atMs\":${record.atMs},\"success\":${record.success}," +
            "\"bytes\":${record.bytes},\"sha256\":${UltimateJson.quote(record.sha256)}," +
            "\"message\":${UltimateJson.quote(record.message)}}"

    fun downloadFromJson(line: String): DownloadRecord? {
        val root = runCatching { MiniJson.parse(line.trim()) as? Map<*, *> }.getOrNull()
            ?: return null
        val pluginId = (root["pluginId"] as? String)?.takeIf { it.isNotBlank() }
            ?: return null
        return DownloadRecord(
            pluginId = pluginId,
            name = (root["name"] as? String).orEmpty(),
            version = (root["version"] as? String).orEmpty(),
            atMs = (root["atMs"] as? Number)?.toLong() ?: 0L,
            success = root["success"] as? Boolean ?: false,
            bytes = (root["bytes"] as? Number)?.toLong() ?: 0L,
            sha256 = (root["sha256"] as? String).orEmpty(),
            message = (root["message"] as? String).orEmpty(),
        )
    }

    /** Validates plugin metadata before upload. Null = acceptable. */
    fun pluginMetadataError(plugin: LibraryPlugin): String? = when {
        plugin.id.isBlank() || plugin.id.length > 64 -> "ID/slug plugin tidak valid."
        plugin.name.isBlank() || plugin.name.length > 100 -> "Nama plugin tidak valid."
        !plugin.downloadUrl.startsWith("https://") -> "download_url harus HTTPS."
        !Regex("^[a-f0-9]{64}$").matches(plugin.sha256.lowercase()) ->
            "SHA-256 plugin harus 64 karakter heksadesimal."
        plugin.description.length > 2_000 -> "Deskripsi plugin terlalu panjang."
        else -> null
    }

    private fun stringList(raw: Any?): List<String> = when (raw) {
        is List<*> -> raw.mapNotNull { (it as? String)?.trim() }.filter { it.isNotEmpty() }
        is String -> raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        else -> emptyList()
    }

    /**
     * Accepts epoch millis (number) or an ISO-8601 timestamp string as
     * returned by PostgREST (`2026-12-28T05:00:00.123456+00:00`).
     */
    fun parseTimestamp(raw: Any?): Long? = when (raw) {
        is Number -> raw.toLong()
        is String -> runCatching {
            java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli()
        }.getOrElse {
            runCatching {
                java.time.Instant.parse(raw).toEpochMilli()
            }.getOrNull()
        }
        else -> null
    }
}

// ---------------------------------------------------------------------------
// Supabase REST/Auth client
// ---------------------------------------------------------------------------

/**
 * Minimal Supabase client over [HttpURLConnection] (no new dependencies).
 *
 * Expected schema (created by the project owner, guarded by RLS):
 * - `profiles(id uuid pk, username text, display_name text, bio text, avatar_url text)`
 * - `plugins(id uuid pk, slug text unique, owner_id uuid, name, version,
 *    author, description, download_url, sha256, permissions jsonb,
 *    tags jsonb, downloads bigint, rating numeric, updated_at timestamptz)`
 * - `posts(id uuid pk, author_id uuid, author_name, title, body,
 *    plugin_id text, likes bigint, created_at timestamptz)`
 *
 * If the tables/RLS are not set up yet, the server error is surfaced
 * verbatim instead of being hidden.
 */
class SupabaseClient(
    private val config: SupabaseConfig,
    private var session: SupabaseSession? = null,
) {
    val isConfigured: Boolean get() = config.isConfigured
    val currentSession: SupabaseSession? get() = session
    val isLoggedIn: Boolean get() = session != null && !session!!.isExpired()

    fun setSession(value: SupabaseSession?) {
        session = value
    }

    // -- Auth ---------------------------------------------------------------

    suspend fun signUp(email: String, password: String): SupabaseResult<SupabaseSession?> {
        validateCredentials(email, password)?.let { return SupabaseResult.Err(it) }
        val response = request(
            method = "POST",
            path = "/auth/v1/signup",
            body = SupabaseCodec.authBody(email, password),
            useSessionToken = false,
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> {
                // With email confirmation enabled the response has no session
                // yet; that is a success the UI must explain, not an error.
                val parsed = SupabaseCodec.parseSession(response.value)
                if (parsed != null) session = parsed
                SupabaseResult.Ok(parsed)
            }
        }
    }

    suspend fun signIn(email: String, password: String): SupabaseResult<SupabaseSession> {
        validateCredentials(email, password)?.let { return SupabaseResult.Err(it) }
        val response = request(
            method = "POST",
            path = "/auth/v1/token?grant_type=password",
            body = SupabaseCodec.authBody(email, password),
            useSessionToken = false,
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> {
                val parsed = SupabaseCodec.parseSession(response.value)
                    ?: return SupabaseResult.Err("Respons login Supabase tidak berisi sesi.")
                session = parsed
                SupabaseResult.Ok(parsed)
            }
        }
    }

    suspend fun refreshSession(): SupabaseResult<SupabaseSession> {
        val current = session
            ?: return SupabaseResult.Err("Belum login. Masuk dulu untuk melanjutkan.")
        val response = request(
            method = "POST",
            path = "/auth/v1/token?grant_type=refresh_token",
            body = SupabaseCodec.refreshBody(current.refreshToken),
            useSessionToken = false,
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> {
                val parsed = SupabaseCodec.parseSession(response.value)
                    ?: return SupabaseResult.Err("Respons refresh sesi tidak valid.")
                session = parsed
                SupabaseResult.Ok(parsed)
            }
        }
    }

    suspend fun signOut(): SupabaseResult<Unit> {
        val response = request("POST", "/auth/v1/logout", body = "{}")
        session = null
        return when (response) {
            is SupabaseResult.Err ->
                // Local sign-out still happened; report the server failure.
                SupabaseResult.Err("Sesi lokal dihapus, tetapi server menjawab: ${response.message}")
            is SupabaseResult.Ok -> SupabaseResult.Ok(Unit)
        }
    }

    // -- Profiles -------------------------------------------------------------

    suspend fun getProfile(userId: String): SupabaseResult<UserProfile?> {
        val response = request(
            "GET",
            "/rest/v1/profiles?id=eq.${encode(userId)}&select=*",
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> SupabaseResult.Ok(SupabaseCodec.parseProfile(response.value))
        }
    }

    suspend fun upsertProfile(profile: UserProfile): SupabaseResult<UserProfile> {
        requireLogin()?.let { return SupabaseResult.Err(it) }
        if (profile.username.isBlank() || profile.username.length > 40) {
            return SupabaseResult.Err("Username harus 1-40 karakter.")
        }
        val response = request(
            method = "POST",
            path = "/rest/v1/profiles?on_conflict=id",
            body = SupabaseCodec.profileBody(profile),
            prefer = "resolution=merge-duplicates,return=representation",
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> SupabaseCodec.parseProfile(response.value)
                ?.let { SupabaseResult.Ok(it) }
                ?: SupabaseResult.Err("Profil tersimpan tetapi respons tidak dapat dibaca.")
        }
    }

    // -- Plugins --------------------------------------------------------------

    suspend fun listPlugins(
        query: String = "",
        limit: Int = 50,
        offset: Int = 0,
    ): SupabaseResult<List<LibraryPlugin>> {
        val safeLimit = limit.coerceIn(1, 200)
        val safeOffset = offset.coerceAtLeast(0)
        val search = if (query.isBlank()) {
            ""
        } else {
            "&or=(name.ilike.*${encode(query.trim())}*," +
                "description.ilike.*${encode(query.trim())}*)"
        }
        val response = request(
            "GET",
            "/rest/v1/plugins?select=*&order=downloads.desc" +
                "&limit=$safeLimit&offset=$safeOffset$search",
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> SupabaseResult.Ok(SupabaseCodec.parsePlugins(response.value))
        }
    }

    suspend fun getPlugin(slugOrId: String): SupabaseResult<LibraryPlugin?> {
        val value = encode(slugOrId)
        val response = request(
            "GET",
            "/rest/v1/plugins?or=(slug.eq.$value,id.eq.$value)&select=*&limit=1",
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok ->
                SupabaseResult.Ok(SupabaseCodec.parsePlugins(response.value).firstOrNull())
        }
    }

    /**
     * Uploads plugin *metadata* (the ZIP itself stays at [LibraryPlugin.downloadUrl],
     * e.g. a GitHub Release, and is verified by SHA-256 on install).
     */
    suspend fun uploadPluginMetadata(plugin: LibraryPlugin): SupabaseResult<LibraryPlugin> {
        requireLogin()?.let { return SupabaseResult.Err(it) }
        SupabaseCodec.pluginMetadataError(plugin)?.let { return SupabaseResult.Err(it) }
        val response = request(
            method = "POST",
            path = "/rest/v1/plugins?on_conflict=slug",
            body = SupabaseCodec.pluginUpsertBody(plugin, session?.userId),
            prefer = "resolution=merge-duplicates,return=representation",
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> SupabaseCodec.parsePlugins(response.value).firstOrNull()
                ?.let { SupabaseResult.Ok(it) }
                ?: SupabaseResult.Err("Metadata terkirim tetapi respons tidak dapat dibaca.")
        }
    }

    suspend fun updatePlugin(plugin: LibraryPlugin): SupabaseResult<LibraryPlugin> =
        uploadPluginMetadata(plugin)

    suspend fun deletePlugin(slug: String): SupabaseResult<Unit> {
        requireLogin()?.let { return SupabaseResult.Err(it) }
        val response = request(
            "DELETE",
            "/rest/v1/plugins?slug=eq.${encode(slug)}",
            prefer = "return=minimal",
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> SupabaseResult.Ok(Unit)
        }
    }

    // -- Posts ------------------------------------------------------------------

    suspend fun listPosts(limit: Int = 50, offset: Int = 0): SupabaseResult<List<LibraryPost>> {
        val response = request(
            "GET",
            "/rest/v1/posts?select=*&order=created_at.desc" +
                "&limit=${limit.coerceIn(1, 200)}&offset=${offset.coerceAtLeast(0)}",
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> SupabaseResult.Ok(SupabaseCodec.parsePosts(response.value))
        }
    }

    suspend fun createPost(post: LibraryPost): SupabaseResult<LibraryPost> {
        requireLogin()?.let { return SupabaseResult.Err(it) }
        validatePost(post)?.let { return SupabaseResult.Err(it) }
        val toSend = post.copy(authorId = post.authorId ?: session?.userId)
        val response = request(
            method = "POST",
            path = "/rest/v1/posts",
            body = SupabaseCodec.postBody(toSend),
            prefer = "return=representation",
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> SupabaseCodec.parsePosts(response.value).firstOrNull()
                ?.let { SupabaseResult.Ok(it) }
                ?: SupabaseResult.Err("Postingan terkirim tetapi respons tidak dapat dibaca.")
        }
    }

    suspend fun updatePost(post: LibraryPost): SupabaseResult<LibraryPost> {
        requireLogin()?.let { return SupabaseResult.Err(it) }
        validatePost(post)?.let { return SupabaseResult.Err(it) }
        val response = request(
            method = "PATCH",
            path = "/rest/v1/posts?id=eq.${encode(post.id)}",
            body = SupabaseCodec.postBody(post),
            prefer = "return=representation",
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> SupabaseCodec.parsePosts(response.value).firstOrNull()
                ?.let { SupabaseResult.Ok(it) }
                ?: SupabaseResult.Err(
                    "Postingan tidak ditemukan atau RLS menolak perubahan ini."
                )
        }
    }

    suspend fun deletePost(id: String): SupabaseResult<Unit> {
        requireLogin()?.let { return SupabaseResult.Err(it) }
        val response = request(
            "DELETE",
            "/rest/v1/posts?id=eq.${encode(id)}",
            prefer = "return=minimal",
        )
        return when (response) {
            is SupabaseResult.Err -> response
            is SupabaseResult.Ok -> SupabaseResult.Ok(Unit)
        }
    }

    // -- Internals --------------------------------------------------------------

    private fun validateCredentials(email: String, password: String): String? = when {
        !SupabaseConfig.isValidEmail(email) -> "Format email tidak valid."
        else -> SupabaseConfig.passwordError(password)
    }

    private fun validatePost(post: LibraryPost): String? = when {
        post.title.isBlank() || post.title.length > 160 ->
            "Judul postingan harus 1-160 karakter."
        post.body.isBlank() || post.body.length > 10_000 ->
            "Isi postingan harus 1-10000 karakter."
        else -> null
    }

    private fun requireLogin(): String? = when {
        session == null -> "Fitur ini butuh login Supabase."
        session!!.isExpired() -> "Sesi Supabase kedaluwarsa. Login atau refresh sesi dulu."
        else -> null
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private suspend fun request(
        method: String,
        path: String,
        body: String? = null,
        prefer: String? = null,
        useSessionToken: Boolean = true,
    ): SupabaseResult<String> {
        config.validationError()?.let { return SupabaseResult.Err(it) }
        return withContext(Dispatchers.IO) {
            val connection = try {
                URL(config.normalizedUrl + path).openConnection() as HttpURLConnection
            } catch (e: Exception) {
                return@withContext SupabaseResult.Err(
                    "URL Supabase tidak dapat dibuka: ${e.message ?: e.javaClass.simpleName}"
                )
            }
            try {
                connection.requestMethod = method
                connection.connectTimeout = 10_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("apikey", config.anonKey.trim())
                val bearer = if (useSessionToken) {
                    session?.accessToken ?: config.anonKey.trim()
                } else {
                    config.anonKey.trim()
                }
                connection.setRequestProperty("Authorization", "Bearer $bearer")
                connection.setRequestProperty("Accept", "application/json")
                if (prefer != null) connection.setRequestProperty("Prefer", prefer)
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                val text = stream?.bufferedReader()?.readText().orEmpty()
                if (code in 200..299) {
                    SupabaseResult.Ok(text)
                } else {
                    SupabaseResult.Err(serverErrorMessage(code, text), code)
                }
            } catch (e: Exception) {
                SupabaseResult.Err(
                    "Gagal menghubungi Supabase: ${e.message ?: e.javaClass.simpleName}"
                )
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun serverErrorMessage(code: Int, body: String): String {
        val parsed = runCatching { MiniJson.parse(body) as? Map<*, *> }.getOrNull()
        val detail = listOf("msg", "message", "error_description", "error", "hint", "details")
            .firstNotNullOfOrNull { key -> (parsed?.get(key) as? String)?.takeIf { it.isNotBlank() } }
        val base = when (code) {
            400 -> "Permintaan ditolak Supabase (400)"
            401 -> "Tidak terautentikasi (401). Periksa anon key / sesi login."
            403 -> "Ditolak Row Level Security (403)"
            404 -> "Endpoint/tabel tidak ditemukan (404). Periksa skema Supabase."
            409 -> "Konflik data (409), mungkin slug/username sudah dipakai."
            422 -> "Data tidak valid menurut Supabase (422)"
            in 500..599 -> "Server Supabase bermasalah ($code)"
            else -> "Supabase menjawab HTTP $code"
        }
        return if (detail != null) "$base: $detail" else base
    }
}
