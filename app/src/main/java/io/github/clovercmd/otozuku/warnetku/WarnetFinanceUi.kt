package io.github.clovercmd.otozuku.warnetku

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.clovercmd.otozuku.ui.Brand
import io.github.clovercmd.otozuku.ui.GlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun mbps(value: Double): String =
    if (value <= 0) "belum terukur" else String.format("%.1f Mbps", value)

/** 6: Laporan keuangan lengkap dengan grafik dan ekspor CSV/PDF. */
@Composable
fun FinanceSection(state: WarnetState, ops: WarnetOpsState, now: Long) {
    val context = LocalContext.current
    var period by remember { mutableStateOf(FinancePeriod.HARIAN) }
    val buckets = remember(state, period, now / 60_000) {
        WarnetFinanceLogic.buckets(state, period, now)
    }
    val maxRevenue = buckets.maxOfOrNull { it.revenue }?.coerceAtLeast(1) ?: 1
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(WarnetFinanceLogic.reportCsv(state, ops, System.currentTimeMillis()))
                }
            }.onSuccess {
                Toast.makeText(context, "Laporan CSV disimpan (bisa dibuka di Excel)", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Gagal menyimpan CSV", Toast.LENGTH_SHORT).show()
            }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Laporan keuangan", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Dari transaksi lokal/manual WarnetKu. Data Smart Billing live hanya masuk bila koneksi dan skema terverifikasi di PC kasir.",
                color = Brand.Muted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FinancePeriod.entries.forEach { option ->
                    FilterChip(
                        selected = period == option, onClick = { period = option },
                        label = {
                            Text(when (option) {
                                FinancePeriod.HARIAN -> "Harian"
                                FinancePeriod.MINGGUAN -> "Mingguan"
                                FinancePeriod.BULANAN -> "Bulanan"
                            })
                        },
                    )
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Grafik pendapatan · total ${WarnetKuLogic.rupiah(buckets.sumOf { it.revenue })}",
                        fontWeight = FontWeight.Bold,
                    )
                    buckets.forEach { bucket ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(bucket.label, Modifier.width(96.dp), color = Brand.Muted)
                            Box(
                                Modifier.weight(1f).height(18.dp)
                                    .background(Brand.Muted.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(bucket.revenue.toFloat() / maxRevenue)
                                        .height(18.dp)
                                        .background(Brand.Lime, RoundedCornerShape(6.dp))
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(WarnetKuLogic.rupiah(bucket.revenue))
                        }
                    }
                }
            }
        }
        item {
            RankCard("PC terlaris", WarnetFinanceLogic.pcRanks(state), "sesi")
        }
        item {
            val busy = WarnetFinanceLogic.busyHours(state)
            val maxBusy = busy.maxOrNull()?.coerceAtLeast(1) ?: 1
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Jam ramai", fontWeight = FontWeight.Bold)
                    (0..23).filter { busy[it] > 0 }.forEach { hour ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${hour.toString().padStart(2, '0')}.00", Modifier.width(64.dp), color = Brand.Muted)
                            Box(
                                Modifier.weight(1f).height(14.dp)
                                    .background(Brand.Muted.copy(alpha = 0.18f), RoundedCornerShape(5.dp))
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(busy[hour].toFloat() / maxBusy)
                                        .height(14.dp)
                                        .background(Brand.Amber, RoundedCornerShape(5.dp))
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text("${busy[hour]}x")
                        }
                    }
                    if (busy.all { it == 0 }) Text("Belum ada data sesi/transaksi.", color = Brand.Muted)
                }
            }
        }
        item { RankCard("Voucher terlaris", WarnetFinanceLogic.voucherRanks(state), "terjual") }
        item {
            RankCard(
                "Operator terbaik (pendapatan selama shift)",
                WarnetFinanceLogic.operatorRanks(state, ops, now), "shift",
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { csvLauncher.launch("laporan-warnet-jemi.csv") },
                    modifier = Modifier.weight(1f),
                ) { Text("Ekspor CSV / Excel") }
                OutlinedButton(
                    onClick = {
                        printReceipt(
                            context,
                            WarnetFinanceLogic.reportText(state, ops, System.currentTimeMillis()),
                        )
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Cetak / PDF") }
            }
            Text(
                "CSV bisa dibuka di Excel/Google Sheets. Cetak memakai dialog print Android, bisa disimpan sebagai PDF.",
                color = Brand.Muted,
            )
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun RankCard(title: String, ranks: List<FinanceRank>, unit: String) {
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            if (ranks.isEmpty()) Text("Belum ada data.", color = Brand.Muted)
            ranks.take(10).forEachIndexed { index, rank ->
                Row {
                    Text("${index + 1}. ${rank.label}", Modifier.weight(1f))
                    Text("${rank.count} $unit · ${WarnetKuLogic.rupiah(rank.revenue)}", color = Brand.Muted)
                }
            }
        }
    }
}

/** 8: Pantau internet warnet dari Bridge PC kasir. */
@Composable
fun InternetSection() {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf<SmartBillingSnapshot?>(null) }
    var history by remember { mutableStateOf(InternetStore.load(context)) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val connection = SmartBillingStore.load(context)
        if (connection == null) {
            error = "Belum pairing dengan Bridge. Sambungkan dulu di tab Smart Billing."
            return@LaunchedEffect
        }
        while (true) {
            runCatching {
                withContext(Dispatchers.IO) { SmartBillingClient.snapshot(connection) }
            }.onSuccess { next ->
                snapshot = next
                error = ""
                next.internet?.let { internet ->
                    if (InternetStore.record(context, internet)) {
                        history = InternetStore.load(context)
                    }
                }
            }.onFailure { error = SmartBillingLogic.friendlyError(it) }
            kotlinx.coroutines.delay(30_000)
        }
    }
    val internet = snapshot?.internet
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Internet warnet", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Diukur Bridge dari PC kasir tiap menit; speed test kecil tiap 10 menit. HP menerima hasilnya dan memberi notifikasi bila putus/lemot.",
                color = Brand.Muted,
            )
            if (error.isNotBlank()) Text(error, color = Brand.Amber)
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (internet == null) {
                        Text("Belum ada data internet dari Bridge.", fontWeight = FontWeight.Bold)
                        Text(
                            "Pastikan Bridge v2.3.0 berjalan di PC kasir dan HP sudah pairing. Bridge lama belum mengirim data internet.",
                            color = Brand.Muted,
                        )
                    } else {
                        Text(
                            "Status: ${internet.label}",
                            color = when (internet.status) {
                                "online" -> Brand.Lime
                                "slow" -> Brand.Amber
                                "offline" -> Brand.Coral
                                else -> Brand.Muted
                            },
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (internet.detail.isNotBlank()) Text(internet.detail)
                        Text("Ping: " + if (internet.pingMs > 0)
                            String.format("%.0f ms (jitter %.0f ms)", internet.pingMs, internet.jitterMs)
                        else "tidak terjangkau")
                        Text("Download: ${mbps(internet.downloadMbps)}")
                        Text("Upload: ${mbps(internet.uploadMbps)}")
                        Text("DNS: ${if (internet.dnsOk) "normal" else "bermasalah/belum dicek"}")
                        if (internet.checkedAt.isNotBlank()) {
                            Text("Terakhir dicek: ${internet.checkedAt}", color = Brand.Muted)
                        }
                        if (internet.method.isNotBlank()) {
                            Text(internet.method, color = Brand.Muted)
                        }
                        Text(
                            "Sumber: ${snapshot?.source ?: "-"} · Bridge ${snapshot?.bridgeVersion ?: "-"}",
                            color = Brand.Muted,
                        )
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Riwayat pengukuran", fontWeight = FontWeight.Bold)
                    val rows = (internet?.history?.takeIf { it.isNotEmpty() } ?: history)
                        .asReversed().take(20)
                    if (rows.isEmpty()) Text("Belum ada riwayat di HP ini.", color = Brand.Muted)
                    rows.forEach { probe ->
                        Row {
                            Text(probe.at.replace("T", " ").take(16), Modifier.weight(1f), color = Brand.Muted)
                            Text(
                                "${probe.status} · " +
                                    (if (probe.pingMs > 0) String.format("%.0f ms", probe.pingMs) else "-") +
                                    " · " + mbps(probe.downloadMbps)
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** 10: Asisten operator, ringkasan pagi dan saran promo. */
@Composable
fun AssistantSection(
    state: WarnetState,
    ops: WarnetOpsState,
    now: Long,
    onOps: (WarnetOpsState) -> Unit,
) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf<SmartBillingSnapshot?>(null) }
    LaunchedEffect(Unit) {
        val connection = SmartBillingStore.load(context) ?: return@LaunchedEffect
        runCatching {
            withContext(Dispatchers.IO) { SmartBillingClient.snapshot(connection) }
        }.onSuccess { snapshot = it }
    }
    val summary = remember(state, ops, snapshot, now / 60_000) {
        AssistantLogic.summary(state, ops, snapshot, snapshot?.internet, now)
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Asisten operator", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Ringkasan pagi otomatis dari data WarnetKu dan Bridge.", color = Brand.Muted)
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    summary.lines.forEach { line -> Text("• $line") }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Saran promo hari ini", fontWeight = FontWeight.Bold, color = Brand.Lime)
                    Text(summary.promoSuggestion)
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Notifikasi ringkasan pagi", fontWeight = FontWeight.Bold)
                            Text(
                                "Dikirim sekitar jam ${ops.settings.assistantHour.toString().padStart(2, '0')}.00 setiap hari.",
                                color = Brand.Muted,
                            )
                        }
                        Switch(
                            checked = ops.settings.assistantEnabled,
                            onCheckedChange = { enabled ->
                                val next = ops.copy(
                                    settings = ops.settings.copy(assistantEnabled = enabled)
                                )
                                onOps(next)
                                AssistantLogic.scheduleMorning(context, next)
                            },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(6, 7, 8).forEach { hour ->
                            FilterChip(
                                selected = ops.settings.assistantHour == hour,
                                onClick = {
                                    val next = ops.copy(
                                        settings = ops.settings.copy(assistantHour = hour)
                                    )
                                    onOps(next)
                                    AssistantLogic.scheduleMorning(context, next)
                                },
                                label = { Text("${hour.toString().padStart(2, '0')}.00") },
                            )
                        }
                    }
                    Button(onClick = {
                        WarnetOpsNotifications.show(
                            context, "Asisten operator Warnet Jemi",
                            summary.lines.firstOrNull().orEmpty() + " " + summary.promoSuggestion,
                            991004,
                        )
                        Toast.makeText(context, "Ringkasan dikirim sebagai notifikasi", Toast.LENGTH_SHORT).show()
                    }) { Text("Kirim ringkasan sekarang") }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
