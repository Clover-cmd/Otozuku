package io.github.clovercmd.otozuku.v2

import android.content.Context
import io.github.clovercmd.otozuku.apps.MiniJson
import io.github.clovercmd.otozuku.data.ActionType
import io.github.clovercmd.otozuku.data.ConditionType
import io.github.clovercmd.otozuku.data.OtoAction
import io.github.clovercmd.otozuku.data.Risk
import io.github.clovercmd.otozuku.data.RoutineEntity
import io.github.clovercmd.otozuku.data.TriggerType
import io.github.clovercmd.otozuku.data.Validation
import io.github.clovercmd.otozuku.engine.DeviceState
import io.github.clovercmd.otozuku.shizuku.ShizukuManager
import io.github.clovercmd.otozuku.ultimate.TerminalSafety
import io.github.clovercmd.otozuku.ultimate.UltimateJson
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Otozuku v2 automation core: rich action/trigger descriptors for the
 * editor UI, variables with defaults and unresolved-variable reporting,
 * a dry-run simulator that predicts effects without executing anything,
 * and a profile-schedule model with next-run computation.
 *
 * The simulator never touches the device. Real execution stays in the
 * existing AutomationEngine, which re-validates every action anyway.
 */

// ---------------------------------------------------------------------------
// Descriptors
// ---------------------------------------------------------------------------

data class ActionDescriptor(
    val type: ActionType,
    val label: String,
    val description: String,
    val category: String,
    val risk: Risk,
    val needsValue: Boolean,
    val valueHint: String,
    val exampleValue: String,
    /** True when the action cannot work without active Shizuku. */
    val requiresShizuku: Boolean,
    /** True when the engine records an automatic undo for this action. */
    val reversible: Boolean,
)

data class TriggerDescriptor(
    val type: TriggerType,
    val label: String,
    val description: String,
    val needsValue: Boolean,
    val valueHint: String,
    val exampleValue: String,
)

object AutomationDescriptors {

    private data class Extra(
        val description: String,
        val category: String,
        val example: String,
        val requiresShizuku: Boolean,
        val reversible: Boolean,
    )

    private val extras: Map<ActionType, Extra> = mapOf(
        ActionType.FREEZE_APP to Extra(
            "Menonaktifkan aplikasi untuk user ini (pm disable-user).",
            "Aplikasi", "com.example.app", true, true,
        ),
        ActionType.UNFREEZE_APP to Extra(
            "Mengaktifkan kembali aplikasi yang dibekukan (pm enable).",
            "Aplikasi", "com.example.app", true, true,
        ),
        ActionType.FORCE_STOP to Extra(
            "Menghentikan paksa proses aplikasi (am force-stop).",
            "Aplikasi", "com.example.app", true, false,
        ),
        ActionType.CLEAR_CACHE to Extra(
            "Menghapus cache aplikasi tanpa menyentuh datanya.",
            "Aplikasi", "com.example.app", true, false,
        ),
        ActionType.CLEAR_DATA to Extra(
            "Menghapus seluruh data aplikasi. Tidak dapat dibatalkan.",
            "Aplikasi", "com.example.app", true, false,
        ),
        ActionType.UNINSTALL_USER to Extra(
            "Meng-uninstall aplikasi untuk user ini; APK sistem tetap ada " +
                "dan dapat dipulihkan.",
            "Aplikasi", "com.example.app", true, true,
        ),
        ActionType.RESTORE_APP to Extra(
            "Memasang kembali aplikasi untuk user ini (install-existing).",
            "Aplikasi", "com.example.app", true, false,
        ),
        ActionType.OPEN_APP to Extra(
            "Membuka aplikasi. Tidak butuh Shizuku.",
            "Aplikasi", "com.android.settings", false, false,
        ),
        ActionType.REFRESH_RATE to Extra(
            "Mengatur peak/min refresh rate layar (Hz).",
            "Tampilan", "120", true, true,
        ),
        ActionType.BATTERY_SAVER to Extra(
            "Menyalakan/mematikan mode hemat baterai (low_power).",
            "Baterai", "on", true, true,
        ),
        ActionType.PRIVATE_DNS to Extra(
            "Mengatur Private DNS (DNS over TLS) ke hostname atau off.",
            "Jaringan", "dns.google", true, true,
        ),
        ActionType.NOTIFY to Extra(
            "Menampilkan notifikasi Otozuku. Tidak butuh Shizuku.",
            "Sistem", "Waktunya istirahat", false, false,
        ),
        ActionType.RUN_PROFILE to Extra(
            "Menjalankan profil tersimpan lain (maksimal bersarang 2 tingkat).",
            "Otomasi", "Gaming", false, false,
        ),
        ActionType.RUN_PLUGIN to Extra(
            "Menjalankan aksi plugin terpasang (pluginId/actionId). Izin " +
                "plugin tetap diperiksa saat berjalan.",
            "Plugin", "hello-otozuku/hello", false, false,
        ),
        ActionType.APPLY_LABS_PROFILE to Extra(
            "Menerapkan profil tweak Labs dengan rollback bila gagal.",
            "Labs", "Gaming", true, false,
        ),
        ActionType.APPLY_TWEAK to Extra(
            "Menerapkan satu tweak Labs (tweakId=nilai).",
            "Labs", "window_animation=0.5", true, true,
        ),
        ActionType.RUN_SCRIPT to Extra(
            "Menjalankan script shell tersimpan. Variabel {battery} dll. " +
                "diperluas sebelum berjalan.",
            "Ahli", "nama-script", true, false,
        ),
        ActionType.SHELL to Extra(
            "Perintah shell bebas lewat Shizuku. Perintah berbahaya diblokir " +
                "TerminalSafety.",
            "Ahli", "id; getenforce", true, false,
        ),
    )

    val actions: List<ActionDescriptor> = ActionType.entries.map { type ->
        val extra = extras.getValue(type)
        ActionDescriptor(
            type = type,
            label = type.label,
            description = extra.description,
            category = extra.category,
            risk = type.risk,
            needsValue = type.needsValue,
            valueHint = type.valueHint,
            exampleValue = extra.example,
            requiresShizuku = extra.requiresShizuku,
            reversible = extra.reversible,
        )
    }

    fun forType(type: ActionType): ActionDescriptor = actions.first { it.type == type }

    fun byCategory(): Map<String, List<ActionDescriptor>> =
        actions.groupBy { it.category }

    val triggers: List<TriggerDescriptor> = TriggerType.entries.map { type ->
        TriggerDescriptor(
            type = type,
            label = type.label,
            description = triggerDescription(type),
            needsValue = type.needsValue,
            valueHint = type.valueHint,
            exampleValue = when (type) {
                TriggerType.TIME -> "22:30"
                TriggerType.BATTERY_BELOW -> "20"
                TriggerType.BATTERY_ABOVE -> "80"
                TriggerType.APP_OPENED -> "com.example.app"
                else -> ""
            },
        )
    }

    fun forTrigger(type: TriggerType): TriggerDescriptor =
        triggers.first { it.type == type }

    private fun triggerDescription(type: TriggerType): String = when (type) {
        TriggerType.MANUAL -> "Hanya berjalan saat ditekan manual."
        TriggerType.TIME -> "Berjalan setiap hari pada jam tertentu."
        TriggerType.BATTERY_BELOW -> "Berjalan sekali saat baterai turun melewati ambang."
        TriggerType.BATTERY_ABOVE -> "Berjalan sekali saat baterai naik melewati ambang."
        TriggerType.CHARGER_ON -> "Berjalan saat charger terhubung."
        TriggerType.CHARGER_OFF -> "Berjalan saat charger terputus."
        TriggerType.SCREEN_ON -> "Berjalan saat layar menyala."
        TriggerType.SCREEN_OFF -> "Berjalan saat layar mati."
        TriggerType.WIFI_ON -> "Berjalan saat Wi-Fi terhubung."
        TriggerType.WIFI_OFF -> "Berjalan saat Wi-Fi terputus."
        TriggerType.APP_OPENED ->
            "Berjalan saat aplikasi tertentu dibuka (butuh akses usage stats)."
        TriggerType.BOOT -> "Berjalan setelah perangkat selesai booting."
        TriggerType.BLUETOOTH_ON -> "Berjalan saat Bluetooth menyala."
        TriggerType.BLUETOOTH_OFF -> "Berjalan saat Bluetooth mati."
    }
}

// ---------------------------------------------------------------------------
// Variables
// ---------------------------------------------------------------------------

data class VariableDefinition(
    val name: String,
    val description: String,
    val example: String,
)

data class ExpandResult(
    val text: String,
    val unresolved: List<String>,
    val usedDefaults: List<String>,
)

object AutomationVariablesV2 {

    val builtins: List<VariableDefinition> = listOf(
        VariableDefinition("battery", "Persentase baterai saat ini", "73"),
        VariableDefinition("charging", "true bila sedang mengisi daya", "false"),
        VariableDefinition("wifi", "true bila Wi-Fi terhubung", "true"),
        VariableDefinition("screen", "true bila layar menyala", "true"),
        VariableDefinition("shizuku", "true bila Shizuku aktif", "true"),
        VariableDefinition("time", "Jam sekarang (HH:mm)", "21:45"),
        VariableDefinition("date", "Tanggal sekarang (yyyy-MM-dd)", "2026-12-28"),
        VariableDefinition("timestamp", "Epoch millis sekarang", "1767000000000"),
        VariableDefinition("device", "Model perangkat", "Pixel 8"),
        VariableDefinition("android", "Versi Android", "15"),
    )

    private val variableRegex = Regex("\\{([A-Za-z][A-Za-z0-9_]*)(?::([^}]*))?\\}")
    private val nameRegex = Regex("^[A-Za-z][A-Za-z0-9_]*$")

    fun isValidVariableName(name: String): Boolean = nameRegex.matches(name)

    /** Variable names referenced by a template, in first-use order. */
    fun extractVariables(template: String): List<String> =
        variableRegex.findAll(template).map { it.groupValues[1] }.distinct().toList()

    /**
     * Expands `{name}` and `{name:default}` placeholders. Unknown variables
     * without a default are left untouched and reported in
     * [ExpandResult.unresolved] instead of silently becoming empty strings.
     */
    fun expand(template: String, values: Map<String, String>): ExpandResult {
        val unresolved = mutableListOf<String>()
        val usedDefaults = mutableListOf<String>()
        val text = variableRegex.replace(template) { match ->
            val name = match.groupValues[1]
            val default = match.groupValues[2].takeIf { match.value.contains(':') }
            when {
                name in values -> values.getValue(name)
                default != null -> {
                    usedDefaults += name
                    default
                }
                else -> {
                    unresolved += name
                    match.value
                }
            }
        }
        return ExpandResult(text, unresolved.distinct(), usedDefaults.distinct())
    }

    /** Live built-in values from the device. */
    fun builtinValues(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
    ): Map<String, String> {
        val instant = Instant.ofEpochMilli(nowMs)
        val zone = ZoneId.systemDefault()
        return mapOf(
            "battery" to (DeviceState.batteryLevel(context)?.toString() ?: ""),
            "charging" to DeviceState.isCharging(context).toString(),
            "wifi" to DeviceState.isWifiConnected(context).toString(),
            "screen" to DeviceState.isScreenOn(context).toString(),
            "shizuku" to ShizukuManager.isActive().toString(),
            "time" to DateTimeFormatter.ofPattern("HH:mm").withZone(zone).format(instant),
            "date" to DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(zone).format(instant),
            "timestamp" to nowMs.toString(),
            "device" to (android.os.Build.MODEL ?: ""),
            "android" to (android.os.Build.VERSION.RELEASE ?: ""),
        )
    }
}

// ---------------------------------------------------------------------------
// Dry-run simulation
// ---------------------------------------------------------------------------

data class SimulationStep(
    val index: Int,
    val action: OtoAction,
    val expandedValue: String,
    val valid: Boolean,
    val error: String?,
    val requiresShizuku: Boolean,
    val shizukuReady: Boolean,
    val risk: Risk,
    val predictedEffect: String,
    val reversible: Boolean,
    val undoPreview: List<OtoAction>,
    val unresolvedVariables: List<String>,
)

data class SimulationReport(
    val steps: List<SimulationStep>,
    val conditionMet: Boolean?,
    val warnings: List<String>,
) {
    val overallRisk: Risk
        get() = steps.maxByOrNull { it.risk.ordinal }?.risk ?: Risk.AMAN
    val hasErrors: Boolean get() = steps.any { !it.valid }
    val needsShizuku: Boolean get() = steps.any { it.requiresShizuku }
    val shizukuBlocked: Boolean
        get() = steps.any { it.requiresShizuku && !it.shizukuReady }

    /** True when a real run would at least start (condition + validity). */
    val canRun: Boolean
        get() = !hasErrors && conditionMet != false && steps.isNotEmpty()

    fun summary(): String = buildString {
        append("${steps.size} aksi, risiko tertinggi ${overallRisk.label}.")
        if (hasErrors) append(" ${steps.count { !it.valid }} aksi tidak valid.")
        if (shizukuBlocked) append(" Shizuku belum aktif untuk aksi yang membutuhkannya.")
        if (conditionMet == false) append(" Kondisi saat ini tidak terpenuhi.")
        if (canRun && !shizukuBlocked) append(" Simulasi bersih; siap dijalankan.")
    }
}

object AutomationSimulator {

    /**
     * Pure dry-run: expands variables, validates each action exactly like
     * the engine does, applies TerminalSafety to shell/script values, and
     * predicts effects + undo. Executes nothing.
     */
    fun simulate(
        actions: List<OtoAction>,
        variables: Map<String, String> = emptyMap(),
        shizukuActive: Boolean,
        conditionMet: Boolean? = null,
    ): SimulationReport {
        val warnings = mutableListOf<String>()
        if (actions.isEmpty()) warnings += "Rutinitas/profil tidak memiliki aksi."
        if (conditionMet == false) {
            warnings += "Kondisi tidak terpenuhi saat ini; rutinitas akan dilewati."
        }
        val steps = actions.mapIndexed { index, action ->
            val expanded = AutomationVariablesV2.expand(action.value, variables)
            val expandedAction = action.copy(value = expanded.text)
            val descriptor = AutomationDescriptors.forType(action.type)
            var error = Validation.validateAction(expandedAction)
            if (error == null &&
                (action.type == ActionType.SHELL || action.type == ActionType.RUN_SCRIPT)
            ) {
                // RUN_SCRIPT expands its stored command at run time; here we
                // can only safety-check the literal value, which is the
                // script name, so only SHELL gets the full check.
                if (action.type == ActionType.SHELL) {
                    error = TerminalSafety.blockedReason(expanded.text)
                }
            }
            if (expanded.unresolved.isNotEmpty()) {
                warnings += "Aksi ${index + 1}: variabel belum terisi: " +
                    expanded.unresolved.joinToString { "{$it}" }
            }
            SimulationStep(
                index = index,
                action = action,
                expandedValue = expanded.text,
                valid = error == null,
                error = error,
                requiresShizuku = descriptor.requiresShizuku,
                shizukuReady = shizukuActive,
                risk = descriptor.risk,
                predictedEffect = predictedEffect(expandedAction),
                reversible = descriptor.reversible,
                undoPreview = undoPreview(expandedAction),
                unresolvedVariables = expanded.unresolved,
            )
        }
        if (steps.any { it.requiresShizuku } && !shizukuActive) {
            warnings += "Sebagian aksi butuh Shizuku yang saat ini belum aktif."
        }
        if (steps.any { it.risk == Risk.AHLI }) {
            warnings += "Ada aksi risiko ahli; periksa nilai shell/script sebelum menjalankan."
        }
        val irreversible = steps.filter { it.valid && !it.reversible }
        if (irreversible.isNotEmpty()) {
            warnings += "${irreversible.size} aksi tidak punya undo otomatis."
        }
        return SimulationReport(steps, conditionMet, warnings.distinct())
    }

    fun simulateRoutine(
        context: Context,
        routine: RoutineEntity,
        extraVariables: Map<String, String> = emptyMap(),
    ): SimulationReport {
        ShizukuManager.refresh(context)
        return simulate(
            actions = routine.actions(),
            variables = AutomationVariablesV2.builtinValues(context) + extraVariables,
            shizukuActive = ShizukuManager.isActive(),
            conditionMet = DeviceState.conditionMet(context, routine.condition()),
        )
    }

    /** Human-readable predicted effect. Pure. */
    fun predictedEffect(action: OtoAction): String {
        val v = action.value.trim()
        return when (action.type) {
            ActionType.FREEZE_APP -> "Membekukan $v (pm disable-user --user 0)."
            ActionType.UNFREEZE_APP -> "Mengaktifkan kembali $v (pm enable)."
            ActionType.FORCE_STOP -> "Menghentikan paksa $v."
            ActionType.CLEAR_CACHE -> "Menghapus cache $v."
            ActionType.CLEAR_DATA -> "Menghapus seluruh data $v (permanen)."
            ActionType.UNINSTALL_USER ->
                "Meng-uninstall $v untuk user ini (dapat dipulihkan)."
            ActionType.RESTORE_APP -> "Memasang kembali $v (install-existing)."
            ActionType.OPEN_APP -> "Membuka aplikasi $v."
            ActionType.REFRESH_RATE -> "Mengatur refresh rate ke $v Hz."
            ActionType.BATTERY_SAVER ->
                if (v.lowercase() == "on") "Menyalakan hemat baterai."
                else "Mematikan hemat baterai."
            ActionType.PRIVATE_DNS ->
                if (v.lowercase() == "off") "Mematikan Private DNS."
                else "Private DNS diarahkan ke $v."
            ActionType.NOTIFY -> "Menampilkan notifikasi: \"$v\""
            ActionType.RUN_PROFILE -> "Menjalankan profil \"$v\"."
            ActionType.RUN_PLUGIN -> "Menjalankan aksi plugin $v (izin diperiksa ulang)."
            ActionType.APPLY_LABS_PROFILE -> "Menerapkan profil Labs \"$v\" dengan rollback."
            ActionType.APPLY_TWEAK -> "Menerapkan tweak Labs $v."
            ActionType.RUN_SCRIPT -> "Menjalankan script tersimpan \"$v\" lewat shell."
            ActionType.SHELL -> "Menjalankan shell: $v"
        }
    }

    /** Undo the engine would record, mirroring Engine.executeShellAction. */
    fun undoPreview(action: OtoAction): List<OtoAction> {
        val v = action.value.trim()
        return when (action.type) {
            ActionType.FREEZE_APP -> listOf(OtoAction(ActionType.UNFREEZE_APP, v))
            ActionType.UNFREEZE_APP -> listOf(OtoAction(ActionType.FREEZE_APP, v))
            ActionType.UNINSTALL_USER -> listOf(OtoAction(ActionType.RESTORE_APP, v))
            ActionType.REFRESH_RATE -> listOf(OtoAction(ActionType.REFRESH_RATE, "60"))
            ActionType.BATTERY_SAVER -> listOf(
                OtoAction(
                    ActionType.BATTERY_SAVER,
                    if (v.lowercase() == "on") "off" else "on",
                )
            )
            ActionType.PRIVATE_DNS ->
                if (v.lowercase() == "off") emptyList()
                else listOf(OtoAction(ActionType.PRIVATE_DNS, "off"))
            ActionType.APPLY_TWEAK -> emptyList() // reset command resolved at run time
            else -> emptyList()
        }
    }
}

// ---------------------------------------------------------------------------
// Profile schedules
// ---------------------------------------------------------------------------

enum class ScheduleKind(val label: String) {
    DAILY("Setiap hari"),
    WEEKDAYS("Hari kerja (Sen-Jum)"),
    WEEKENDS("Akhir pekan (Sab-Min)"),
    CUSTOM_DAYS("Hari tertentu"),
    INTERVAL("Setiap interval"),
}

/**
 * When a profile should run. This is the model + next-run math only;
 * wiring it to AlarmManager/WorkManager is an integration step (the
 * existing TimeTriggerReceiver covers routine TIME triggers). The UI must
 * not present a schedule as active until that wiring exists.
 */
data class ProfileSchedule(
    val id: String,
    val profileName: String,
    val kind: ScheduleKind = ScheduleKind.DAILY,
    /** "HH:mm" for time-based kinds. */
    val timeHHmm: String = "22:30",
    /** ISO day numbers 1=Monday .. 7=Sunday, for CUSTOM_DAYS. */
    val daysOfWeek: Set<Int> = emptySet(),
    /** For INTERVAL kind. */
    val intervalMinutes: Int? = null,
    /** Anchor for INTERVAL kind (epoch millis of a known run). */
    val anchorMs: Long? = null,
    val condition: ConditionType = ConditionType.NONE,
    val enabled: Boolean = true,
) {
    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (id.isBlank()) errors += "ID jadwal kosong."
        if (profileName.isBlank()) errors += "Nama profil kosong."
        when (kind) {
            ScheduleKind.INTERVAL -> {
                val interval = intervalMinutes
                if (interval == null || interval !in 15..(7 * 24 * 60)) {
                    errors += "Interval harus 15 menit sampai 7 hari."
                }
            }
            ScheduleKind.CUSTOM_DAYS -> {
                if (!Validation.isValidTime(timeHHmm)) errors += "Jam harus format HH:mm."
                if (daysOfWeek.isEmpty() || daysOfWeek.any { it !in 1..7 }) {
                    errors += "Pilih minimal satu hari (1=Senin .. 7=Minggu)."
                }
            }
            else -> if (!Validation.isValidTime(timeHHmm)) {
                errors += "Jam harus format HH:mm."
            }
        }
        return errors
    }

    val isValid: Boolean get() = validate().isEmpty()

    /** Days this schedule fires on (ISO 1..7); empty for INTERVAL. */
    fun activeDays(): Set<Int> = when (kind) {
        ScheduleKind.DAILY -> (1..7).toSet()
        ScheduleKind.WEEKDAYS -> (1..5).toSet()
        ScheduleKind.WEEKENDS -> setOf(6, 7)
        ScheduleKind.CUSTOM_DAYS -> daysOfWeek.filter { it in 1..7 }.toSet()
        ScheduleKind.INTERVAL -> emptySet()
    }

    /**
     * Next run strictly after [nowMs], or null when disabled/invalid.
     * Pure; [zone] is injectable for tests.
     */
    fun nextRunAfter(
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (!enabled || !isValid) return null
        if (kind == ScheduleKind.INTERVAL) {
            val intervalMs = intervalMinutes!!.toLong() * 60_000L
            val anchor = anchorMs ?: nowMs
            if (nowMs < anchor) return anchor
            val elapsed = nowMs - anchor
            val steps = elapsed / intervalMs + 1
            return anchor + steps * intervalMs
        }
        val time = LocalTime.parse(timeHHmm)
        val days = activeDays()
        if (days.isEmpty()) return null
        var date: LocalDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        repeat(8) {
            if (date.dayOfWeek.value in days) {
                val candidate = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
                if (candidate > nowMs) return candidate
            }
            date = date.plusDays(1)
        }
        return null
    }

    fun describe(): String {
        val base = when (kind) {
            ScheduleKind.DAILY -> "Setiap hari pukul $timeHHmm"
            ScheduleKind.WEEKDAYS -> "Senin-Jumat pukul $timeHHmm"
            ScheduleKind.WEEKENDS -> "Sabtu-Minggu pukul $timeHHmm"
            ScheduleKind.CUSTOM_DAYS ->
                activeDays().sorted().joinToString(", ") { dayName(it) } +
                    " pukul $timeHHmm"
            ScheduleKind.INTERVAL -> "Setiap ${intervalMinutes ?: "-"} menit"
        }
        val conditionText = if (condition == ConditionType.NONE) {
            ""
        } else {
            " (syarat: ${condition.label})"
        }
        val enabledText = if (enabled) "" else " [nonaktif]"
        return "$profileName: $base$conditionText$enabledText"
    }

    companion object {
        fun dayName(isoDay: Int): String = when (isoDay) {
            1 -> "Senin"; 2 -> "Selasa"; 3 -> "Rabu"; 4 -> "Kamis"
            5 -> "Jumat"; 6 -> "Sabtu"; 7 -> "Minggu"
            else -> "Hari $isoDay"
        }

        fun isoDayOf(day: DayOfWeek): Int = day.value
    }
}

object ProfileScheduleCodec {

    fun encode(schedules: List<ProfileSchedule>): String {
        val items = schedules.joinToString(",\n") { s ->
            val days = s.daysOfWeek.sorted().joinToString(",", "[", "]")
            "{\"id\":${UltimateJson.quote(s.id)}," +
                "\"profileName\":${UltimateJson.quote(s.profileName)}," +
                "\"kind\":${UltimateJson.quote(s.kind.name)}," +
                "\"timeHHmm\":${UltimateJson.quote(s.timeHHmm)}," +
                "\"daysOfWeek\":$days," +
                "\"intervalMinutes\":${s.intervalMinutes?.toString() ?: "null"}," +
                "\"anchorMs\":${s.anchorMs?.toString() ?: "null"}," +
                "\"condition\":${UltimateJson.quote(s.condition.name)}," +
                "\"enabled\":${s.enabled}}"
        }
        return "{\"app\":\"Otozuku\",\"kind\":\"profile-schedules\",\"version\":1," +
            "\"schedules\":[\n$items\n]}"
    }

    fun decode(json: String): List<ProfileSchedule> {
        val root = runCatching { MiniJson.parse(json) as? Map<*, *> }.getOrNull()
            ?: throw IllegalArgumentException("Jadwal profil bukan objek JSON.")
        require(root["app"] == "Otozuku" && root["kind"] == "profile-schedules") {
            "File ini bukan jadwal profil Otozuku."
        }
        require((root["version"] as? Number)?.toInt() == 1) {
            "Versi jadwal profil tidak didukung."
        }
        val raw = root["schedules"] as? List<*>
            ?: throw IllegalArgumentException("Jadwal profil tidak memiliki daftar schedules.")
        require(raw.size <= 100) { "Terlalu banyak jadwal profil." }
        return raw.map { item ->
            val obj = item as? Map<*, *>
                ?: throw IllegalArgumentException("Item jadwal profil tidak valid.")
            fun str(key: String): String = (obj[key] as? String)?.trim().orEmpty()
            val schedule = ProfileSchedule(
                id = str("id"),
                profileName = str("profileName"),
                kind = runCatching { ScheduleKind.valueOf(str("kind")) }
                    .getOrDefault(ScheduleKind.DAILY),
                timeHHmm = str("timeHHmm").ifBlank { "22:30" },
                daysOfWeek = (obj["daysOfWeek"] as? List<*>).orEmpty()
                    .mapNotNull { (it as? Number)?.toInt() }.toSet(),
                intervalMinutes = (obj["intervalMinutes"] as? Number)?.toInt(),
                anchorMs = (obj["anchorMs"] as? Number)?.toLong(),
                condition = runCatching { ConditionType.valueOf(str("condition")) }
                    .getOrDefault(ConditionType.NONE),
                enabled = obj["enabled"] as? Boolean ?: true,
            )
            val errors = schedule.validate()
            require(errors.isEmpty()) {
                "Jadwal ${schedule.id} tidak valid: ${errors.joinToString("; ")}"
            }
            schedule
        }
    }
}

object ProfileScheduleStore {
    private const val PREFS = "otozuku_v2_profile_schedules"
    private const val KEY = "schedules_json"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): List<ProfileSchedule> {
        val raw = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching { ProfileScheduleCodec.decode(raw) }.getOrDefault(emptyList())
    }

    fun save(context: Context, schedules: List<ProfileSchedule>) {
        schedules.forEach { schedule ->
            val errors = schedule.validate()
            require(errors.isEmpty()) {
                "Jadwal ${schedule.id} tidak valid: ${errors.joinToString("; ")}"
            }
        }
        prefs(context).edit()
            .putString(KEY, ProfileScheduleCodec.encode(schedules))
            .apply()
    }

    fun upsert(context: Context, schedule: ProfileSchedule): List<ProfileSchedule> {
        val next = load(context).filter { it.id != schedule.id } + schedule
        save(context, next)
        return next
    }

    fun delete(context: Context, id: String): List<ProfileSchedule> {
        val next = load(context).filter { it.id != id }
        save(context, next)
        return next
    }

    /** Soonest enabled schedule after [nowMs], for a "next run" UI line. */
    fun nextUpcoming(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<ProfileSchedule, Long>? =
        load(context)
            .mapNotNull { schedule -> schedule.nextRunAfter(nowMs)?.let { schedule to it } }
            .minByOrNull { it.second }
}
