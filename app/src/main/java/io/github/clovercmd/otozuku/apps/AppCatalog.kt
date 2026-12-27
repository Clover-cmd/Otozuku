package io.github.clovercmd.otozuku.apps

import io.github.clovercmd.otozuku.data.ActionType
import io.github.clovercmd.otozuku.data.OtoAction
import io.github.clovercmd.otozuku.data.Validation

enum class AppStatus(val label: String) {
    ENABLED("Aktif"),
    DISABLED("Nonaktif / dibekukan"),
    SUSPENDED("Ditangguhkan"),
    UNINSTALLED_USER("Ter-uninstall untuk user ini"),
}

enum class DebloatRisk(val label: String) {
    AMAN("Aman"),
    HATI_HATI("Hati-hati"),
    DILINDUNGI("Berbahaya / dilindungi"),
    TIDAK_DIKENAL("Tidak dikenal"),
}

data class AppEntry(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val system: Boolean,
    val status: AppStatus,
    val apkSize: Long?,
    val dataSize: Long?,
    val cacheSize: Long?,
    val installer: String?,
    val firstInstallTime: Long,
    val lastUpdateTime: Long,
    val targetSdk: Int,
    val minSdk: Int,
    val permissions: List<String>,
    val risk: DebloatRisk,
    val riskReason: String,
) {
    val totalSize: Long get() = (apkSize ?: 0) + (dataSize ?: 0) + (cacheSize ?: 0)
    val protected: Boolean get() = risk == DebloatRisk.DILINDUNGI
}

enum class AppFilter(val label: String) {
    SEMUA("Semua"),
    PENGGUNA("Pengguna"),
    SISTEM("Sistem"),
    NONAKTIF("Nonaktif"),
    TER_UNINSTALL("Ter-uninstall"),
    AMAN("Debloat aman"),
}

enum class AppSort(val label: String) {
    NAMA("Nama"),
    UKURAN("Ukuran terbesar"),
    TERBARU("Terbaru diperbarui"),
}

/** Pure filter/search/sort so it can be unit tested without Android. */
object AppQuery {
    fun apply(
        apps: List<AppEntry>,
        query: String,
        filter: AppFilter,
        sort: AppSort,
    ): List<AppEntry> {
        val q = query.trim().lowercase()
        val filtered = apps.filter { app ->
            val matchesFilter = when (filter) {
                AppFilter.SEMUA -> true
                AppFilter.PENGGUNA -> !app.system
                AppFilter.SISTEM -> app.system
                AppFilter.NONAKTIF ->
                    app.status == AppStatus.DISABLED || app.status == AppStatus.SUSPENDED
                AppFilter.TER_UNINSTALL -> app.status == AppStatus.UNINSTALLED_USER
                AppFilter.AMAN -> app.risk == DebloatRisk.AMAN && app.system
            }
            val matchesQuery = q.isEmpty() ||
                app.label.lowercase().contains(q) ||
                app.packageName.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
        return when (sort) {
            AppSort.NAMA -> filtered.sortedBy { it.label.lowercase() }
            AppSort.UKURAN -> filtered.sortedByDescending { it.totalSize }
            AppSort.TERBARU -> filtered.sortedByDescending { it.lastUpdateTime }
        }
    }
}

/**
 * Conservative debloat risk classification.
 *
 * "Aman" is only assigned to user apps and a small curated list of
 * optional consumer/preload apps whose removal loses only that app.
 * OEM/Google service apps are "Hati-hati", critical components and
 * current default-role holders are "Dilindungi", and everything else
 * is honestly "Tidak dikenal" instead of being guessed safe.
 */
object RiskClassifier {

    /** Optional consumer/preload apps: removing loses only the app itself. */
    private val curatedSafe: Set<String> = setOf(
        "com.facebook.katana", "com.facebook.orca", "com.facebook.services",
        "com.facebook.system", "com.facebook.appmanager",
        "com.instagram.android", "com.twitter.android", "com.zhiliaoapp.musically",
        "com.netflix.mediaclient", "com.spotify.music", "com.amazon.mShop.android.shopping",
        "com.amazon.avod.thirdpartyclient", "com.booking", "com.tripadvisor.tripadvisor",
        "com.microsoft.office.word", "com.microsoft.office.excel",
        "com.microsoft.office.powerpoint", "com.microsoft.office.outlook",
        "com.microsoft.skydrive", "com.skype.raider", "com.linkedin.android",
        "com.samsung.android.game.gamehome", "com.samsung.android.game.gametools",
        "com.samsung.android.app.spage", "com.samsung.android.bixby.agent",
        "com.samsung.android.bixby.service", "com.samsung.android.visionintelligence",
        "com.miui.player", "com.miui.videoplayer", "com.miui.gallery",
        "com.miui.notes", "com.miui.compass", "com.miui.fm",
        "com.google.android.apps.tachyon", "com.google.android.videos",
        "com.google.android.music", "com.google.android.apps.magazines",
        "com.google.android.apps.books", "com.google.android.apps.podcasts",
        "com.king.candycrushsaga", "com.ea.game.pvz2_row",
    )

    private val safePatterns: List<String> = listOf(
        ".stub", "preload", ".demo", "demo.", "partnerbookmarks",
    )

    /** OEM / vendor / Google service families: removal may break features. */
    private val cautionPrefixes: List<String> = listOf(
        "com.samsung.", "com.sec.", "com.miui.", "com.xiaomi.", "com.coloros.",
        "com.oplus.", "com.oppo.", "com.vivo.", "com.huawei.", "com.honor.",
        "com.motorola.", "com.sonyericsson.", "com.sonymobile.", "com.lge.",
        "com.asus.", "com.oneplus.", "com.realme.", "com.transsion.",
        "com.google.android.", "com.android.",
    )

    /**
     * @param dynamicProtected package -> role label for current default
     *   launcher/keyboard/dialer/SMS/browser holders.
     */
    fun classify(
        packageName: String,
        system: Boolean,
        dynamicProtected: Map<String, String>,
    ): Pair<DebloatRisk, String> {
        dynamicProtected[packageName]?.let { role ->
            return DebloatRisk.DILINDUNGI to
                "Sedang menjadi $role bawaan. Menghapusnya dapat membuat perangkat sulit digunakan."
        }
        if (Validation.isProtected(packageName)) {
            return DebloatRisk.DILINDUNGI to
                "Komponen sistem kritis. Otozuku memblokir pembekuan/uninstall package ini."
        }
        if (packageName in curatedSafe) {
            return DebloatRisk.AMAN to
                "Aplikasi konsumen/preload opsional dari daftar kurasi konservatif. " +
                    "Menghapusnya hanya menghilangkan aplikasi ini."
        }
        if (safePatterns.any { packageName.contains(it) }) {
            return DebloatRisk.AMAN to
                "Terlihat seperti stub/preload/demo. Menghapusnya umumnya hanya " +
                    "menghilangkan pintasan atau aplikasi contoh tersebut."
        }
        if (!system) {
            return DebloatRisk.AMAN to
                "Aplikasi yang dipasang pengguna. Menghapusnya hanya menghilangkan " +
                    "aplikasi ini beserta datanya."
        }
        if (cautionPrefixes.any { packageName.startsWith(it) }) {
            return DebloatRisk.HATI_HATI to
                "Aplikasi layanan OEM/Google. Menghapusnya bisa menghilangkan fitur " +
                    "atau memicu error pada aplikasi lain."
        }
        return DebloatRisk.TIDAK_DIKENAL to
            "Aplikasi sistem yang tidak ada di daftar kurasi. Otozuku tidak bisa " +
            "memastikan aman; bekukan dulu dan amati sebelum uninstall."
    }
}

/** One package inside a debloat preset. */
data class PresetItem(
    val packageName: String,
    val risk: DebloatRisk,
    val note: String = "",
)

data class DebloatPreset(
    val name: String,
    val action: ActionType,
    val items: List<PresetItem>,
)

/**
 * JSON codec for debloat presets with strict validation.
 * Hand-rolled (no org.json) so validation is unit-testable on the JVM.
 * Importing never executes anything; execution needs a separate preview.
 */
object PresetCodec {
    const val MAX_ITEMS = 500

    fun encode(preset: DebloatPreset): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"app\": \"Otozuku\",\n")
        sb.append("  \"kind\": \"debloat-preset\",\n")
        sb.append("  \"version\": 1,\n")
        sb.append("  \"name\": ${quote(preset.name)},\n")
        sb.append("  \"action\": ${quote(preset.action.name)},\n")
        sb.append("  \"items\": [\n")
        preset.items.forEachIndexed { index, item ->
            sb.append("    {\"package\": ${quote(item.packageName)}, ")
            sb.append("\"risk\": ${quote(item.risk.name)}, ")
            sb.append("\"note\": ${quote(item.note)}}")
            if (index < preset.items.lastIndex) sb.append(",")
            sb.append("\n")
        }
        sb.append("  ]\n}\n")
        return sb.toString()
    }

    /** Throws IllegalArgumentException with an Indonesian message. */
    fun decode(json: String): DebloatPreset {
        val root = MiniJson.parse(json) as? Map<*, *>
            ?: throw IllegalArgumentException("File preset bukan objek JSON.")
        if (root["app"] != "Otozuku" || root["kind"] != "debloat-preset") {
            throw IllegalArgumentException("File ini bukan preset debloat Otozuku.")
        }
        val version = (root["version"] as? Number)?.toInt()
        if (version != 1) throw IllegalArgumentException("Versi preset tidak didukung: $version")
        val name = (root["name"] as? String)?.trim().orEmpty()
        if (name.isEmpty() || name.length > 80) {
            throw IllegalArgumentException("Nama preset kosong atau terlalu panjang.")
        }
        val action = runCatching { ActionType.valueOf(root["action"] as? String ?: "") }
            .getOrNull()
        if (action != ActionType.FREEZE_APP && action != ActionType.UNINSTALL_USER) {
            throw IllegalArgumentException("Aksi preset harus FREEZE_APP atau UNINSTALL_USER.")
        }
        val rawItems = root["items"] as? List<*>
            ?: throw IllegalArgumentException("Preset tidak memiliki daftar items.")
        if (rawItems.isEmpty()) throw IllegalArgumentException("Preset kosong.")
        if (rawItems.size > MAX_ITEMS) {
            throw IllegalArgumentException("Preset melebihi batas $MAX_ITEMS aplikasi.")
        }
        val seen = mutableSetOf<String>()
        val items = rawItems.map { raw ->
            val obj = raw as? Map<*, *>
                ?: throw IllegalArgumentException("Item preset tidak valid.")
            val pkg = (obj["package"] as? String)?.trim().orEmpty()
            if (!Validation.isValidPackage(pkg)) {
                throw IllegalArgumentException("Package tidak valid di preset: $pkg")
            }
            if (!seen.add(pkg)) {
                throw IllegalArgumentException("Package duplikat di preset: $pkg")
            }
            if (Validation.isProtected(pkg)) {
                throw IllegalArgumentException(
                    "Preset berisi aplikasi sistem kritis yang dilindungi: $pkg"
                )
            }
            val risk = runCatching { DebloatRisk.valueOf(obj["risk"] as? String ?: "") }
                .getOrNull() ?: DebloatRisk.TIDAK_DIKENAL
            if (risk == DebloatRisk.DILINDUNGI) {
                throw IllegalArgumentException("Preset berisi item berlabel dilindungi: $pkg")
            }
            val note = (obj["note"] as? String)?.take(200).orEmpty()
            PresetItem(pkg, risk, note)
        }
        return DebloatPreset(name, action, items)
    }

    private fun quote(value: String): String {
        val sb = StringBuilder("\"")
        for (c in value) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        return sb.append('"').toString()
    }
}

/** Minimal strict JSON parser: objects, arrays, strings, numbers, booleans, null. */
internal object MiniJson {
    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.value()
        parser.skipWhitespace()
        if (!parser.atEnd()) throw IllegalArgumentException("JSON memiliki sisa data tidak valid.")
        return value
    }

    private class Parser(private val text: String) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        fun value(): Any? {
            skipWhitespace()
            if (atEnd()) fail()
            return when (text[pos]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun fail(): Nothing =
            throw IllegalArgumentException("JSON tidak valid di posisi $pos.")

        private fun expect(c: Char) {
            skipWhitespace()
            if (atEnd() || text[pos] != c) fail()
            pos++
        }

        private fun obj(): Map<String, Any?> {
            expect('{')
            val map = mutableMapOf<String, Any?>()
            skipWhitespace()
            if (!atEnd() && text[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                if (atEnd() || text[pos] != '"') fail()
                val key = string()
                expect(':')
                map[key] = value()
                skipWhitespace()
                if (atEnd()) fail()
                when (text[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> fail()
                }
            }
        }

        private fun array(): List<Any?> {
            expect('[')
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (!atEnd() && text[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list += value()
                skipWhitespace()
                if (atEnd()) fail()
                when (text[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> fail()
                }
            }
        }

        private fun string(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) fail()
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) fail()
                        when (val esc = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) fail()
                                val hex = text.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16) ?: fail()
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> fail()
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!text.startsWith(word, pos)) fail()
            pos += word.length
            return value
        }

        private fun number(): Number {
            val start = pos
            if (!atEnd() && text[pos] == '-') pos++
            while (!atEnd() && (text[pos].isDigit() || text[pos] in ".eE+-")) pos++
            if (start == pos) fail()
            val raw = text.substring(start, pos)
            return raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: fail()
        }
    }
}

/** Snapshot of one package taken before a debloat/batch action. */
data class RestoreItem(
    val packageName: String,
    val label: String,
    val previousStatus: AppStatus,
    val actionTaken: ActionType,
    val success: Boolean,
)

/** Delimited codec + restore planning. Pure Kotlin, unit-testable. */
object RestoreCodec {
    fun encode(items: List<RestoreItem>): String = items.joinToString("\n") { item ->
        listOf(
            item.packageName,
            item.previousStatus.name,
            item.actionTaken.name,
            if (item.success) "1" else "0",
            escape(item.label),
        ).joinToString("|")
    }

    fun decode(raw: String): List<RestoreItem> {
        if (raw.isBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val parts = line.split("|", limit = 5)
            if (parts.size < 5) return@mapNotNull null
            val status = runCatching { AppStatus.valueOf(parts[1]) }.getOrNull()
                ?: return@mapNotNull null
            val action = runCatching { ActionType.valueOf(parts[2]) }.getOrNull()
                ?: return@mapNotNull null
            RestoreItem(
                packageName = parts[0],
                label = unescape(parts[4]),
                previousStatus = status,
                actionTaken = action,
                success = parts[3] == "1",
            )
        }
    }

    /**
     * Actions that undo a restore point. Only successful freeze/uninstall
     * entries are reversible; data/cache deletion is never faked as undoable.
     */
    fun restoreActions(items: List<RestoreItem>): List<OtoAction> =
        items.filter { it.success }.mapNotNull { item ->
            when (item.actionTaken) {
                ActionType.FREEZE_APP -> OtoAction(ActionType.UNFREEZE_APP, item.packageName)
                ActionType.UNINSTALL_USER -> OtoAction(ActionType.RESTORE_APP, item.packageName)
                else -> null
            }
        }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace("\n", "\\n").replace("|", "\\p")

    private fun unescape(s: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    'n' -> out.append('\n')
                    'p' -> out.append('|')
                    '\\' -> out.append('\\')
                    else -> {
                        out.append(c)
                        out.append(s[i + 1])
                    }
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}
