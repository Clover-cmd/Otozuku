package io.github.clovercmd.otozuku.data

enum class TriggerType(val label: String, val needsValue: Boolean, val valueHint: String) {
    MANUAL("Manual / tombol", false, ""),
    TIME("Jam tertentu", true, "HH:mm, contoh 22:30"),
    BATTERY_BELOW("Baterai turun ke (%)", true, "1-99"),
    BATTERY_ABOVE("Baterai naik ke (%)", true, "1-100"),
    CHARGER_ON("Charger terhubung", false, ""),
    CHARGER_OFF("Charger terputus", false, ""),
    SCREEN_ON("Layar menyala", false, ""),
    SCREEN_OFF("Layar mati", false, ""),
    WIFI_ON("Wi-Fi terhubung", false, ""),
    WIFI_OFF("Wi-Fi terputus", false, ""),
    APP_OPENED("Aplikasi dibuka", true, "package aplikasi"),
    BOOT("Perangkat selesai booting", false, ""),
    BLUETOOTH_ON("Bluetooth menyala", false, ""),
    BLUETOOTH_OFF("Bluetooth mati", false, ""),
}

enum class ConditionType(val label: String) {
    NONE("Selalu"),
    NOT_CHARGING("Tidak sedang mengisi daya"),
    CHARGING("Sedang mengisi daya"),
    SCREEN_ON("Layar menyala"),
    SCREEN_OFF("Layar mati"),
    WIFI_ON("Wi-Fi terhubung"),
    WIFI_OFF("Wi-Fi tidak terhubung"),
}

enum class Risk(val label: String) { AMAN("Aman"), HATI_HATI("Hati-hati"), AHLI("Ahli") }

enum class ActionType(val label: String, val risk: Risk, val needsValue: Boolean, val valueHint: String) {
    FREEZE_APP("Bekukan aplikasi", Risk.HATI_HATI, true, "package aplikasi"),
    UNFREEZE_APP("Aktifkan kembali aplikasi", Risk.AMAN, true, "package aplikasi"),
    FORCE_STOP("Paksa berhenti aplikasi", Risk.HATI_HATI, true, "package aplikasi"),
    REFRESH_RATE("Ubah refresh rate (Hz)", Risk.HATI_HATI, true, "30-165"),
    BATTERY_SAVER("Hemat baterai (on/off)", Risk.AMAN, true, "on atau off"),
    PRIVATE_DNS("Private DNS (hostname/off)", Risk.HATI_HATI, true, "contoh dns.google atau off"),
    OPEN_APP("Buka aplikasi", Risk.AMAN, true, "package aplikasi"),
    CLEAR_CACHE("Hapus cache aplikasi", Risk.AMAN, true, "package aplikasi"),
    CLEAR_DATA("Hapus data aplikasi", Risk.HATI_HATI, true, "package aplikasi"),
    UNINSTALL_USER("Uninstall aplikasi untuk user ini", Risk.HATI_HATI, true, "package aplikasi"),
    RESTORE_APP("Pulihkan aplikasi (install-existing)", Risk.AMAN, true, "package aplikasi"),
    NOTIFY("Tampilkan notifikasi", Risk.AMAN, true, "isi notifikasi"),
    RUN_PROFILE("Jalankan profil", Risk.AMAN, true, "nama profil"),
    SHELL("Shell command (mode ahli)", Risk.AHLI, true, "perintah shell"),
    RUN_PLUGIN("Jalankan aksi plugin", Risk.HATI_HATI, true, "pluginId/actionId"),
    APPLY_LABS_PROFILE("Terapkan profil Labs", Risk.HATI_HATI, true, "Gaming/Harian/Hemat Daya/Streaming/Belajar/Tidur"),
    APPLY_TWEAK("Terapkan tweak Labs", Risk.HATI_HATI, true, "tweakId=nilai"),
    RUN_SCRIPT("Jalankan script tersimpan", Risk.AHLI, true, "nama script"),
}

data class OtoAction(val type: ActionType, val value: String = "") {
    fun describe(): String =
        if (value.isBlank()) type.label else "${type.label}: $value"
}

/** Delimited codec: one action per line, `TYPE|escapedValue`. Pure Kotlin, unit-testable. */
object ActionCodec {
    fun encode(actions: List<OtoAction>): String =
        actions.joinToString("\n") { "${it.type.name}|${escape(it.value)}" }

    fun decode(raw: String): List<OtoAction> {
        if (raw.isBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val idx = line.indexOf('|')
            if (idx <= 0) return@mapNotNull null
            val type = runCatching { ActionType.valueOf(line.substring(0, idx)) }.getOrNull()
                ?: return@mapNotNull null
            OtoAction(type, unescape(line.substring(idx + 1)))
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
                    else -> { out.append(c); out.append(s[i + 1]) }
                }
                i += 2
            } else {
                out.append(c); i++
            }
        }
        return out.toString()
    }
}

object Validation {
    private val packageRegex = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
    private val hostnameRegex =
        Regex("^(?=.{1,253}$)([a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)(\\.[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)+$")
    private val timeRegex = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

    /** Packages that must never be frozen: freezing them can break the device or Shizuku itself. */
    val protectedPackages: Set<String> = setOf(
        "android", "com.android.systemui", "com.android.settings",
        "com.android.phone", "com.android.server.telecom",
        "moe.shizuku.privileged.api", "io.github.clovercmd.otozuku",
        "com.google.android.gms", "com.google.android.gsf",
        "com.android.packageinstaller", "com.google.android.packageinstaller",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.bluetooth", "com.android.nfc", "com.android.shell",
        "com.android.keychain", "com.android.certinstaller",
        "com.android.vpndialogs", "com.android.externalstorage",
        "com.android.documentsui", "com.android.managedprovisioning",
        "com.android.providers.settings", "com.android.providers.media",
        "com.android.providers.media.module", "com.android.providers.downloads",
        "com.android.providers.telephony", "com.android.providers.contacts",
        "com.android.providers.calendar", "com.android.inputdevices",
        "com.android.wifi.resources", "com.android.tethering",
        "com.google.android.webview", "com.android.webview",
    )

    /** Prefixes whose packages are treated as critical system components. */
    val protectedPrefixes: List<String> = listOf(
        "com.android.providers.", "com.android.server.",
        "com.qualcomm.", "com.mediatek.", "vendor.",
    )

    fun isValidPackage(value: String): Boolean = packageRegex.matches(value.trim())
    fun isProtected(value: String): Boolean {
        val v = value.trim()
        return v in protectedPackages || protectedPrefixes.any { v.startsWith(it) }
    }
    fun isValidHostname(value: String): Boolean = hostnameRegex.matches(value.trim())
    fun isValidTime(value: String): Boolean = timeRegex.matches(value.trim())

    /** Returns an error message in Indonesian, or null when valid. */
    fun validateAction(action: OtoAction): String? {
        val v = action.value.trim()
        return when (action.type) {
            ActionType.FREEZE_APP, ActionType.UNFREEZE_APP,
            ActionType.FORCE_STOP, ActionType.OPEN_APP,
            ActionType.CLEAR_CACHE, ActionType.CLEAR_DATA,
            ActionType.UNINSTALL_USER, ActionType.RESTORE_APP -> when {
                !isValidPackage(v) -> "Package aplikasi tidak valid: $v"
                action.type in setOf(
                    ActionType.FREEZE_APP, ActionType.CLEAR_DATA,
                    ActionType.UNINSTALL_USER,
                ) && isProtected(v) ->
                    "Aplikasi sistem penting dilindungi dan tidak boleh diubah dengan cara ini: $v"
                else -> null
            }
            ActionType.REFRESH_RATE -> {
                val hz = v.toIntOrNull()
                if (hz == null || hz !in 30..165) "Refresh rate harus angka 30-165 Hz" else null
            }
            ActionType.BATTERY_SAVER ->
                if (v.lowercase() !in setOf("on", "off")) "Isi on atau off" else null
            ActionType.PRIVATE_DNS ->
                if (v.lowercase() != "off" && !isValidHostname(v))
                    "Hostname Private DNS tidak valid" else null
            ActionType.NOTIFY -> if (v.isEmpty()) "Isi notifikasi kosong" else null
            ActionType.RUN_PROFILE -> if (v.isEmpty()) "Nama profil kosong" else null
            ActionType.SHELL -> if (v.isEmpty()) "Perintah shell kosong" else null
            ActionType.RUN_PLUGIN -> {
                val parts = v.split("/")
                if (parts.size != 2 || parts.any { it.isBlank() })
                    "Format plugin harus pluginId/actionId" else null
            }
            ActionType.APPLY_LABS_PROFILE ->
                if (v.isEmpty()) "Nama profil Labs kosong" else null
            ActionType.APPLY_TWEAK ->
                if (!v.contains("=") || v.substringBefore("=").isBlank() ||
                    v.substringAfter("=").isBlank()) "Format tweak harus tweakId=nilai" else null
            ActionType.RUN_SCRIPT ->
                if (v.isEmpty()) "Nama script kosong" else null
        }
    }

    fun validateTrigger(type: TriggerType, value: String): String? {
        val v = value.trim()
        return when (type) {
            TriggerType.TIME -> if (!isValidTime(v)) "Format jam harus HH:mm" else null
            TriggerType.BATTERY_BELOW, TriggerType.BATTERY_ABOVE -> {
                val n = v.toIntOrNull()
                if (n == null || n !in 1..100) "Persentase baterai harus 1-100" else null
            }
            TriggerType.APP_OPENED ->
                if (!isValidPackage(v)) "Package aplikasi tidak valid" else null
            else -> null
        }
    }
}

/** Edge detection so battery triggers fire once when crossing the threshold. */
object BatteryEdge {
    fun crossedBelow(previous: Int?, current: Int, threshold: Int): Boolean =
        previous != null && previous > threshold && current <= threshold

    fun crossedAbove(previous: Int?, current: Int, threshold: Int): Boolean =
        previous != null && previous < threshold && current >= threshold
}
