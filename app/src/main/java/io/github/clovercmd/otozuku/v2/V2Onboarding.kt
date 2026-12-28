package io.github.clovercmd.otozuku.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * Otozuku v2 first-run wizard: welcome -> compatibility -> permissions ->
 * access method (Shizuku vs ADB wireless) -> summary.
 *
 * Honesty contract: this UI never claims pairing/permission success by
 * itself. The parent performs the real work and reports the outcome through
 * [V2PairingStatus] / granted flags; "verified" only renders when the
 * parent passes it in.
 */

enum class V2AccessMethod(val label: String, val tagline: String) {
    SHIZUKU("Shizuku", "Direkomendasikan. Sekali aktif, Otozuku bisa bekerja tanpa root."),
    ADB_WIRELESS("ADB Wireless", "Tanpa aplikasi tambahan. Perlu pairing ulang setelah reboot."),
    EXPLORE_ONLY("Jelajah dulu", "Lihat-lihat tanpa akses sistem. Fitur lanjutan terkunci."),
}

enum class V2CheckStatus { OK, WARNING, BLOCKED, UNKNOWN }

data class V2CompatCheck(
    val id: String,
    val label: String,
    val detail: String,
    val status: V2CheckStatus,
)

data class V2PermissionItem(
    val id: String,
    val title: String,
    val description: String,
    val granted: Boolean,
    val required: Boolean = false,
)

/** Real pairing outcome, owned and verified by the parent. */
sealed interface V2PairingStatus {
    data object Idle : V2PairingStatus
    data object Checking : V2PairingStatus
    data class Failed(val message: String) : V2PairingStatus
    /** Only the parent may set this, after an actual successful handshake. */
    data object Verified : V2PairingStatus
}

data class V2OnboardingResult(
    val method: V2AccessMethod,
    val pairingCode: String,
    val host: String,
    val port: String,
    val skippedPermissions: List<String>,
)

private enum class Step(val title: String) {
    WELCOME("Selamat datang"),
    COMPATIBILITY("Kompatibilitas"),
    PERMISSIONS("Izin"),
    METHOD("Metode akses"),
    SUMMARY("Ringkasan"),
}

@Composable
fun V2OnboardingWizard(
    deviceLabel: String,
    androidLabel: String,
    compatChecks: List<V2CompatCheck>,
    permissions: List<V2PermissionItem>,
    pairingStatus: V2PairingStatus,
    onRequestPermission: (id: String) -> Unit,
    onSubmitPairing: (method: V2AccessMethod, code: String, host: String, port: String) -> Unit,
    onOpenShizuku: () -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onFinish: (V2OnboardingResult) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    initialMethod: V2AccessMethod = V2AccessMethod.SHIZUKU,
) {
    var stepIndex by remember { mutableIntStateOf(0) }
    var method by remember { mutableStateOf(initialMethod) }
    var pairingCode by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    val steps = Step.entries
    val step = steps[stepIndex]
    val blocked = compatChecks.any { it.status == V2CheckStatus.BLOCKED }
    val missingRequired = permissions.filter { it.required && !it.granted }
    val pairingReady = when (method) {
        V2AccessMethod.SHIZUKU -> pairingStatus is V2PairingStatus.Verified
        V2AccessMethod.ADB_WIRELESS -> pairingStatus is V2PairingStatus.Verified
        V2AccessMethod.EXPLORE_ONLY -> true
    }

    Column(modifier.fillMaxSize().padding(20.dp)) {
        // Header: brand + progress + skip
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Otozuku", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Langkah ${stepIndex + 1} dari ${steps.size} · ${step.title}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onSkip) { Text("Lewati") }
        }
        Spacer(Modifier.height(14.dp))
        LinearProgressIndicator(
            progress = { (stepIndex + 1f) / steps.size },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            steps.forEachIndexed { index, item ->
                val active = index == stepIndex
                val done = index < stepIndex
                Row(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(
                            when {
                                active -> MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                                done -> Color(0xFF2FBF71).copy(alpha = 0.18f)
                                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
                            }
                        )
                        .clickable(enabled = index < stepIndex) { stepIndex = index }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (done) Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(13.dp))
                    Text(
                        item.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (step) {
                Step.WELCOME -> WelcomeStep()
                Step.COMPATIBILITY -> CompatibilityStep(deviceLabel, androidLabel, compatChecks)
                Step.PERMISSIONS -> PermissionsStep(permissions, onRequestPermission)
                Step.METHOD -> MethodStep(
                    method = method,
                    onMethodChange = { method = it },
                    pairingCode = pairingCode,
                    onPairingCodeChange = { pairingCode = it.filter(Char::isDigit).take(6) },
                    host = host, onHostChange = { host = it.trim() },
                    port = port, onPortChange = { port = it.filter(Char::isDigit).take(5) },
                    pairingStatus = pairingStatus,
                    onSubmitPairing = { onSubmitPairing(method, pairingCode, host, port) },
                    onOpenShizuku = onOpenShizuku,
                    onOpenDeveloperOptions = onOpenDeveloperOptions,
                )
                Step.SUMMARY -> SummaryStep(
                    method = method,
                    pairingStatus = pairingStatus,
                    permissions = permissions,
                    blocked = blocked,
                )
            }
            Spacer(Modifier.height(4.dp))
        }

        // Footer navigation with honest gating.
        val canContinue = when (step) {
            Step.COMPATIBILITY -> !blocked
            else -> true
        }
        if (step == Step.COMPATIBILITY && blocked) {
            Text(
                "Ada pemeriksaan yang terblokir. Selesaikan dulu, atau pilih Jelajah dulu di langkah metode akses.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(8.dp))
        }
        if (step == Step.PERMISSIONS && missingRequired.isNotEmpty()) {
            Text(
                "Izin wajib belum diberikan: ${missingRequired.joinToString { it.title }}. " +
                    "Kamu tetap bisa lanjut, tapi fitur terkait akan nonaktif.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.tertiary,
            )
            Spacer(Modifier.height(8.dp))
        }
        if (step == Step.METHOD && !pairingReady && method != V2AccessMethod.EXPLORE_ONLY) {
            Text(
                "Belum terverifikasi. Kamu bisa lanjut dan menyelesaikan pairing nanti dari Pengaturan.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (stepIndex > 0) {
                OutlinedButton(onClick = { stepIndex-- }) {
                    Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = null)
                    Text("Kembali")
                }
            }
            Button(
                onClick = {
                    if (stepIndex < steps.lastIndex) stepIndex++
                    else onFinish(
                        V2OnboardingResult(
                            method = method,
                            pairingCode = pairingCode,
                            host = host,
                            port = port,
                            skippedPermissions = permissions.filter { !it.granted }.map { it.id },
                        )
                    )
                },
                enabled = canContinue || step == Step.COMPATIBILITY,
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                Text(
                    when {
                        step == Step.SUMMARY -> "Mulai pakai Otozuku"
                        step == Step.COMPATIBILITY && blocked -> "Lanjut terbatas"
                        else -> "Lanjut"
                    },
                    fontWeight = FontWeight.Bold,
                )
                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
}

@Composable
private fun WelcomeStep() {
    V2BannerCard(
        title = "Android bergerak sendiri, lewat Shizuku.",
        subtitle = "Otomasi, plugin, tweak, dan alat sistem dalam satu permukaan Liquid Glass — tanpa root.",
        preset = V2BannerPreset.GRAPHITE_LIME,
        badge = "v2",
        footerLabel = "Open source · Original",
    )
    listOf(
        Triple("Otomasi terjadwal", "Rutinitas dan profil berjalan sendiri berdasarkan waktu, aplikasi, dan kondisi perangkat.", Icons.Filled.PlayArrow),
        Triple("Plugin dengan izin granular", "Setiap plugin meminta izin satu per satu. Default-nya selalu ditolak sampai kamu setujui.", Icons.Filled.Lock),
        Triple("Tweak yang bisa dibatalkan", "Setiap perubahan Labs punya pratinjau dan rollback, jadi eksperimen tetap aman.", Icons.Filled.Settings),
    ).forEach { (title, body, icon) ->
        V2GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(13.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(3.dp))
                    Text(body, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun CompatibilityStep(
    deviceLabel: String,
    androidLabel: String,
    checks: List<V2CompatCheck>,
) {
    V2SectionHeader(
        "Perangkatmu",
        eyebrow = "Kompatibilitas",
        subtitle = "$deviceLabel · $androidLabel",
    )
    if (checks.isEmpty()) {
        V2EmptyState(
            "Belum ada hasil pemeriksaan",
            message = "Parent belum mengirim data kompatibilitas perangkat ini.",
        )
    }
    checks.forEach { check ->
        val (tone, label, icon) = when (check.status) {
            V2CheckStatus.OK -> Triple(V2Tone.SUCCESS, "Siap", Icons.Filled.CheckCircle)
            V2CheckStatus.WARNING -> Triple(V2Tone.WARNING, "Perhatian", Icons.Filled.Warning)
            V2CheckStatus.BLOCKED -> Triple(V2Tone.ERROR, "Terblokir", Icons.Filled.Warning)
            V2CheckStatus.UNKNOWN -> Triple(V2Tone.NEUTRAL, "Belum dicek", Icons.Filled.Info)
        }
        V2GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(icon, contentDescription = null,
                    tint = when (tone) {
                        V2Tone.SUCCESS -> Color(0xFF2FBF71)
                        V2Tone.WARNING -> MaterialTheme.colorScheme.tertiary
                        V2Tone.ERROR -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    })
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(check.label, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text(check.detail, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                V2StatusPill(label, tone)
            }
        }
    }
}

@Composable
private fun PermissionsStep(
    permissions: List<V2PermissionItem>,
    onRequestPermission: (String) -> Unit,
) {
    V2SectionHeader(
        "Izin yang dibutuhkan",
        eyebrow = "Transparan sejak awal",
        subtitle = "Tidak ada izin yang diminta diam-diam. Status di bawah ini berasal dari sistem.",
    )
    if (permissions.isEmpty()) {
        V2EmptyState("Tidak ada izin tambahan", message = "Otozuku bisa berjalan tanpa izin ekstra di perangkat ini.")
    }
    permissions.forEach { item ->
        V2GlassCard(Modifier.fillMaxWidth(), strong = item.required && !item.granted) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        if (item.required) V2StatusPill("Wajib", V2Tone.WARNING)
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(item.description, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                if (item.granted) {
                    V2StatusPill("Diberikan", V2Tone.SUCCESS)
                } else {
                    OutlinedButton(onClick = { onRequestPermission(item.id) }) { Text("Berikan") }
                }
            }
        }
    }
}

@Composable
private fun MethodStep(
    method: V2AccessMethod,
    onMethodChange: (V2AccessMethod) -> Unit,
    pairingCode: String,
    onPairingCodeChange: (String) -> Unit,
    host: String,
    onHostChange: (String) -> Unit,
    port: String,
    onPortChange: (String) -> Unit,
    pairingStatus: V2PairingStatus,
    onSubmitPairing: () -> Unit,
    onOpenShizuku: () -> Unit,
    onOpenDeveloperOptions: () -> Unit,
) {
    V2SectionHeader(
        "Pilih metode akses",
        eyebrow = "Tanpa root",
        subtitle = "Keduanya memakai jalur resmi Android. Kamu bisa ganti metode kapan saja.",
    )
    V2AccessMethod.entries.forEach { candidate ->
        val selected = candidate == method
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                .background(
                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    else MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
                )
                .border(
                    if (selected) 2.dp else 1.dp,
                    if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                    RoundedCornerShape(22.dp),
                )
                .clickable { onMethodChange(candidate) }
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.size(22.dp).clip(CircleShape)
                        .border(2.dp,
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Box(
                        Modifier.size(11.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(candidate.label, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold)
                        if (candidate == V2AccessMethod.SHIZUKU) {
                            V2StatusPill("Direkomendasikan", V2Tone.SUCCESS)
                        }
                    }
                    Text(candidate.tagline, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    when (method) {
        V2AccessMethod.SHIZUKU -> {
            V2GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Panduan Shizuku", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    GuideLine(1, "Pasang dan buka aplikasi Shizuku, lalu aktifkan layanannya (via wireless debugging atau komputer).")
                    GuideLine(2, "Kembali ke Otozuku dan ketuk tombol di bawah untuk meminta izin Shizuku.")
                    GuideLine(3, "Setujui permintaan izin di dialog Shizuku. Status hanya berubah setelah Shizuku benar-benar menjawab.")
                    OutlinedButton(onClick = onOpenShizuku, modifier = Modifier.fillMaxWidth()) {
                        Text("Buka / minta izin Shizuku")
                    }
                    PairingStatusView(pairingStatus, "Shizuku")
                }
            }
        }
        V2AccessMethod.ADB_WIRELESS -> {
            V2GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Panduan ADB Wireless", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    GuideLine(1, "Aktifkan Opsi pengembang, lalu nyalakan Debugging nirkabel (perangkat dan jaringan yang sama).")
                    GuideLine(2, "Ketuk \"Pasangkan perangkat dengan kode pairing\" dan catat alamat IP, port, serta kode 6 digit.")
                    GuideLine(3, "Masukkan ketiganya di bawah. Kode hanya berlaku sesaat — jangan bagikan ke siapa pun.")
                    OutlinedButton(onClick = onOpenDeveloperOptions, modifier = Modifier.fillMaxWidth()) {
                        Text("Buka Opsi pengembang")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = host, onValueChange = onHostChange,
                            modifier = Modifier.weight(1.6f), singleLine = true,
                            label = { Text("Alamat IP") }, placeholder = { Text("192.168.1.10") },
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        )
                        OutlinedTextField(
                            value = port, onValueChange = onPortChange,
                            modifier = Modifier.weight(1f), singleLine = true,
                            label = { Text("Port pairing") }, placeholder = { Text("37123") },
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                    OutlinedTextField(
                        value = pairingCode, onValueChange = onPairingCodeChange,
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Kode pairing 6 digit") },
                        placeholder = { Text("000000") },
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        supportingText = {
                            Text("Kode dikirim hanya ke perangkatmu untuk proses pairing.")
                        },
                    )
                    Button(
                        onClick = onSubmitPairing,
                        enabled = pairingCode.length == 6 && host.isNotBlank() && port.isNotBlank() &&
                            pairingStatus !is V2PairingStatus.Checking,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        if (pairingStatus is V2PairingStatus.Checking) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 3.dp)
                            Spacer(Modifier.width(10.dp))
                        }
                        Text("Pairing sekarang", fontWeight = FontWeight.Bold)
                    }
                    PairingStatusView(pairingStatus, "ADB Wireless")
                }
            }
        }
        V2AccessMethod.EXPLORE_ONLY -> {
            V2EmptyState(
                "Mode jelajah",
                message = "Kamu bisa melihat katalog, tema, dan dokumentasi. " +
                    "Otomasi dan tweak sistem tetap terkunci sampai metode akses diaktifkan.",
            )
        }
    }
}

@Composable
private fun GuideLine(number: Int, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(24.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Text("$number", style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PairingStatusView(status: V2PairingStatus, methodLabel: String) {
    when (status) {
        V2PairingStatus.Idle -> V2StatusPill("Belum terhubung ke $methodLabel", V2Tone.NEUTRAL)
        V2PairingStatus.Checking -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 3.dp)
            Text("Menghubungi $methodLabel…", style = MaterialTheme.typography.bodyMedium)
        }
        is V2PairingStatus.Failed -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            V2StatusPill("Pairing gagal", V2Tone.ERROR)
            Text(status.message, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error)
        }
        V2PairingStatus.Verified -> V2StatusPill("Terverifikasi oleh $methodLabel", V2Tone.SUCCESS)
    }
}

@Composable
private fun SummaryStep(
    method: V2AccessMethod,
    pairingStatus: V2PairingStatus,
    permissions: List<V2PermissionItem>,
    blocked: Boolean,
) {
    V2SectionHeader("Siap mulai", eyebrow = "Ringkasan",
        subtitle = "Periksa sekali lagi sebelum masuk. Semua ini bisa diubah di Pengaturan.")
    V2GlassCard(Modifier.fillMaxWidth(), strong = true) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SummaryRow("Metode akses", method.label)
            SummaryRow(
                "Status koneksi",
                when (pairingStatus) {
                    V2PairingStatus.Verified -> "Terverifikasi"
                    V2PairingStatus.Checking -> "Sedang memeriksa"
                    is V2PairingStatus.Failed -> "Gagal — bisa dicoba lagi nanti"
                    V2PairingStatus.Idle ->
                        if (method == V2AccessMethod.EXPLORE_ONLY) "Mode jelajah"
                        else "Belum terhubung — selesaikan dari Pengaturan"
                },
            )
            SummaryRow(
                "Izin diberikan",
                "${permissions.count { it.granted }} dari ${permissions.size}",
            )
            if (blocked) {
                Text(
                    "Sebagian fitur mungkin tidak tersedia karena pemeriksaan kompatibilitas terblokir.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
    }
    V2BannerCard(
        title = "Selamat datang di Otozuku v2",
        subtitle = "Dashboard, Labs, plugin, dan Theme Studio menunggumu.",
        preset = V2BannerPreset.AURORA,
        size = V2BannerSize.HALF,
    )
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    }
}
