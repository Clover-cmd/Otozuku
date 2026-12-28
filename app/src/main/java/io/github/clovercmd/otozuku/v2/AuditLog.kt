package io.github.clovercmd.otozuku.v2

import android.content.Context
import io.github.clovercmd.otozuku.apps.MiniJson
import io.github.clovercmd.otozuku.ultimate.UltimateJson
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Otozuku v2 audit / activity log: append-only JSONL on disk with
 * filter/search/export/clear. Complements the Room `logs` table (which is
 * capped at the 200 most recent rows for the Jejak screen) with a durable,
 * exportable trail for access changes, plugin installs, batch actions,
 * library downloads, and security-relevant events.
 *
 * Secrets are redacted before anything touches disk (see [AuditRedactor]).
 */

enum class AuditCategory(val label: String) {
    ACCESS("Akses"),
    APP("Aplikasi"),
    PLUGIN("Plugin"),
    AUTOMATION("Otomasi"),
    LABS("Labs"),
    LIBRARY("Pustaka"),
    SYSTEM("Sistem"),
    SECURITY("Keamanan"),
    GENERAL("Umum"),
}

enum class AuditSeverity(val label: String) {
    INFO("Info"),
    SUCCESS("Berhasil"),
    WARNING("Peringatan"),
    ERROR("Gagal"),
}

data class AuditEntry(
    val id: String,
    val timestampMs: Long,
    val category: AuditCategory,
    val severity: AuditSeverity,
    val source: String,
    val action: String,
    /** Null when the event has no success/failure outcome. */
    val success: Boolean?,
    val message: String,
    val metadata: Map<String, String> = emptyMap(),
) {
    fun toJsonLine(): String {
        val meta = metadata.entries.joinToString(",", "{", "}") {
            "${UltimateJson.quote(it.key)}:${UltimateJson.quote(it.value)}"
        }
        val successJson = success?.toString() ?: "null"
        return "{" +
            "\"id\":${UltimateJson.quote(id)}," +
            "\"ts\":$timestampMs," +
            "\"category\":${UltimateJson.quote(category.name)}," +
            "\"severity\":${UltimateJson.quote(severity.name)}," +
            "\"source\":${UltimateJson.quote(source)}," +
            "\"action\":${UltimateJson.quote(action)}," +
            "\"success\":$successJson," +
            "\"message\":${UltimateJson.quote(message)}," +
            "\"metadata\":$meta" +
            "}"
    }

    companion object {
        /** Parses one JSONL line; returns null for blank/corrupt lines. */
        fun parse(line: String): AuditEntry? {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return null
            val root = runCatching { MiniJson.parse(trimmed) as? Map<*, *> }.getOrNull()
                ?: return null
            val id = (root["id"] as? String)?.takeIf { it.isNotEmpty() } ?: return null
            val ts = (root["ts"] as? Number)?.toLong() ?: return null
            val category = runCatching {
                AuditCategory.valueOf((root["category"] as? String).orEmpty())
            }.getOrDefault(AuditCategory.GENERAL)
            val severity = runCatching {
                AuditSeverity.valueOf((root["severity"] as? String).orEmpty())
            }.getOrDefault(AuditSeverity.INFO)
            val metadata = (root["metadata"] as? Map<*, *>).orEmpty().entries
                .mapNotNull { (k, v) ->
                    val key = k as? String ?: return@mapNotNull null
                    val value = v as? String ?: return@mapNotNull null
                    key to value
                }.toMap()
            return AuditEntry(
                id = id,
                timestampMs = ts,
                category = category,
                severity = severity,
                source = (root["source"] as? String).orEmpty(),
                action = (root["action"] as? String).orEmpty(),
                success = root["success"] as? Boolean,
                message = (root["message"] as? String).orEmpty(),
                metadata = metadata,
            )
        }
    }
}

/**
 * Best-effort secret redaction for audit text. Audit entries must never
 * persist tokens, passwords, pairing codes, or Authorization headers even
 * if a caller passes them in a message or metadata value.
 */
object AuditRedactor {
    const val MAX_FIELD_CHARS = 2_000

    private val patterns: List<Pair<Regex, String>> = listOf(
        // Authorization: Bearer xxx / Bearer xxx
        Regex("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]{8,}") to "$1***",
        // key=value style secrets
        Regex(
            "(?i)\\b(password|passwd|token|access_token|refresh_token|api[_-]?key|" +
                "anon[_-]?key|service[_-]?role|secret|pairing[_-]?code|otp|pin)" +
                "(\\s*[:=]\\s*)\\S+"
        ) to "$1$2***",
        // JWT-looking strings (three base64url segments)
        Regex("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\b") to "***jwt***",
        // Long hex secrets (but keep 64-char SHA-256 hashes readable: they are
        // integrity data, not secrets, and useful in audit trails).
        Regex("\\b[0-9a-fA-F]{65,}\\b") to "***hex***",
    )

    fun redact(text: String): String {
        var out = text
        for ((regex, replacement) in patterns) {
            out = regex.replace(out, replacement)
        }
        return if (out.length > MAX_FIELD_CHARS) {
            out.take(MAX_FIELD_CHARS) + "…[dipotong]"
        } else {
            out
        }
    }

    fun redactEntry(entry: AuditEntry): AuditEntry = entry.copy(
        source = redact(entry.source),
        action = redact(entry.action),
        message = redact(entry.message),
        metadata = entry.metadata.mapValues { (key, value) ->
            if (isSensitiveKey(key)) "***" else redact(value)
        },
    )

    fun isSensitiveKey(key: String): Boolean {
        val k = key.lowercase()
        return listOf(
            "password", "token", "secret", "api_key", "apikey", "anon_key",
            "service_role", "pairing", "otp", "authorization", "cookie",
        ).any { k.contains(it) }
    }
}

data class AuditFilter(
    val categories: Set<AuditCategory> = emptySet(),
    val severities: Set<AuditSeverity> = emptySet(),
    val query: String = "",
    val fromMs: Long? = null,
    val toMs: Long? = null,
    val onlyFailures: Boolean = false,
) {
    fun matches(entry: AuditEntry): Boolean {
        if (categories.isNotEmpty() && entry.category !in categories) return false
        if (severities.isNotEmpty() && entry.severity !in severities) return false
        if (onlyFailures && entry.success != false) return false
        if (fromMs != null && entry.timestampMs < fromMs) return false
        if (toMs != null && entry.timestampMs > toMs) return false
        val q = query.trim().lowercase()
        if (q.isNotEmpty()) {
            val haystack = buildString {
                append(entry.source).append(' ')
                append(entry.action).append(' ')
                append(entry.message).append(' ')
                append(entry.category.label).append(' ')
                entry.metadata.forEach { (k, v) -> append(k).append(' ').append(v).append(' ') }
            }.lowercase()
            if (!haystack.contains(q)) return false
        }
        return true
    }
}

data class AuditSummary(
    val total: Int,
    val failures: Int,
    val successes: Int,
    val byCategory: Map<AuditCategory, Int>,
    val bySeverity: Map<AuditSeverity, Int>,
    val firstAtMs: Long?,
    val lastAtMs: Long?,
)

object AuditQuery {
    /** Newest first. */
    fun filter(entries: List<AuditEntry>, filter: AuditFilter): List<AuditEntry> =
        entries.filter { filter.matches(it) }.sortedByDescending { it.timestampMs }

    fun search(entries: List<AuditEntry>, query: String): List<AuditEntry> =
        filter(entries, AuditFilter(query = query))

    fun summarize(entries: List<AuditEntry>): AuditSummary = AuditSummary(
        total = entries.size,
        failures = entries.count { it.success == false },
        successes = entries.count { it.success == true },
        byCategory = entries.groupingBy { it.category }.eachCount(),
        bySeverity = entries.groupingBy { it.severity }.eachCount(),
        firstAtMs = entries.minOfOrNull { it.timestampMs },
        lastAtMs = entries.maxOfOrNull { it.timestampMs },
    )

    fun exportJson(entries: List<AuditEntry>): String =
        entries.sortedBy { it.timestampMs }
            .joinToString(",\n", "[\n", "\n]\n") { it.toJsonLine() }

    fun exportCsv(entries: List<AuditEntry>): String {
        val sb = StringBuilder()
        sb.append("timestamp_ms,category,severity,source,action,success,message\n")
        entries.sortedBy { it.timestampMs }.forEach { e ->
            sb.append(e.timestampMs).append(',')
            sb.append(csv(e.category.name)).append(',')
            sb.append(csv(e.severity.name)).append(',')
            sb.append(csv(e.source)).append(',')
            sb.append(csv(e.action)).append(',')
            sb.append(e.success?.toString() ?: "").append(',')
            sb.append(csv(e.message)).append('\n')
        }
        return sb.toString()
    }

    private fun csv(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
}

/**
 * File-backed JSONL store. All operations are synchronized; call from a
 * background dispatcher. The file is pruned to [maxEntries]/[maxBytes] by
 * dropping the oldest entries.
 */
class AuditLogStore(
    private val file: File,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {
    private val counter = AtomicLong(0)

    @Synchronized
    fun append(entry: AuditEntry): AuditEntry {
        val safe = AuditRedactor.redactEntry(entry)
        file.parentFile?.mkdirs()
        file.appendText(safe.toJsonLine() + "\n")
        pruneIfNeeded()
        return safe
    }

    /** Convenience logger that stamps id/time and derives severity. */
    @Synchronized
    fun log(
        category: AuditCategory,
        source: String,
        action: String,
        success: Boolean?,
        message: String,
        severity: AuditSeverity = when (success) {
            true -> AuditSeverity.SUCCESS
            false -> AuditSeverity.ERROR
            null -> AuditSeverity.INFO
        },
        metadata: Map<String, String> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
    ): AuditEntry = append(
        AuditEntry(
            id = newId(nowMs),
            timestampMs = nowMs,
            category = category,
            severity = severity,
            source = source,
            action = action,
            success = success,
            message = message,
            metadata = metadata,
        )
    )

    @Synchronized
    fun readAll(): List<AuditEntry> {
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines().mapNotNull { AuditEntry.parse(it) }
        }.getOrDefault(emptyList())
    }

    fun query(filter: AuditFilter): List<AuditEntry> = AuditQuery.filter(readAll(), filter)

    fun recent(limit: Int = 100): List<AuditEntry> =
        readAll().sortedByDescending { it.timestampMs }.take(limit.coerceAtLeast(0))

    fun summary(): AuditSummary = AuditQuery.summarize(readAll())

    fun exportJson(filter: AuditFilter = AuditFilter()): String =
        AuditQuery.exportJson(query(filter))

    fun exportCsv(filter: AuditFilter = AuditFilter()): String =
        AuditQuery.exportCsv(query(filter))

    @Synchronized
    fun clear() {
        runCatching { if (file.exists()) file.delete() }
    }

    @Synchronized
    fun sizeBytes(): Long = if (file.isFile) file.length() else 0L

    private fun newId(nowMs: Long): String =
        "$nowMs-${counter.incrementAndGet()}"

    @Synchronized
    private fun pruneIfNeeded() {
        val overBytes = file.isFile && file.length() > maxBytes
        if (!overBytes) {
            // Cheap path: only count lines when the file is large enough
            // that the entry cap could plausibly be exceeded.
            if (!file.isFile || file.length() < MIN_BYTES_FOR_COUNT) return
        }
        val entries = readAll()
        if (entries.size <= maxEntries && !overBytes) return
        val kept = entries.sortedBy { it.timestampMs }.takeLast(maxEntries)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(kept.joinToString("\n", postfix = if (kept.isEmpty()) "" else "\n") {
            it.toJsonLine()
        })
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 5_000
        const val DEFAULT_MAX_BYTES = 2L * 1024 * 1024
        private const val MIN_BYTES_FOR_COUNT = 256L * 1024

        fun forContext(context: Context): AuditLogStore =
            AuditLogStore(File(File(context.filesDir, "v2"), "audit.jsonl"))
    }
}
