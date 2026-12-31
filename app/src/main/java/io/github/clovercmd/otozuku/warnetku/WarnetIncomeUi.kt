package io.github.clovercmd.otozuku.warnetku

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.clovercmd.otozuku.ui.Brand
import io.github.clovercmd.otozuku.ui.GlassCard
import java.text.SimpleDateFormat
import java.util.Locale

/** Tab Pemasukan: total hari ini, rincian sumber, terlaris, history. Pemasukan saja. */
@Composable
fun IncomeSection(state: WarnetState, now: Long) {
    var period by remember { mutableStateOf(CashPeriod.HARI_INI) }
    var query by remember { mutableStateOf("") }
    val today = CashBookLogic.totalToday(state, now)
    val week = CashBookLogic.total(state, CashPeriod.MINGGU_INI, now)
    val month = CashBookLogic.total(state, CashPeriod.BULAN_INI, now)
    val yesterday = CashBookLogic.totalYesterday(state, now)
    val percent = CashBookLogic.vsYesterdayPercent(state, now)
    val sources = CashBookLogic.bySource(state, period, now)
    val ranks = CashBookLogic.productRanks(state, period, now)
    val history = CashBookLogic.history(state, query, period, now)
    val fmt = remember { SimpleDateFormat("dd MMM HH:mm", Locale("id", "ID")) }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Pemasukan", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Dari transaksi lokal/manual WarnetKu. Smart Billing live hanya masuk bila terverifikasi di PC kasir.",
                color = Brand.Muted,
            )
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Pemasukan hari ini", color = Brand.Muted)
                    Text(
                        WarnetKuLogic.rupiah(today),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold, color = Brand.Lime,
                    )
                    Text(
                        when {
                            percent == null -> "Kemarin ${WarnetKuLogic.rupiah(yesterday)}"
                            percent >= 0 -> "Naik $percent% dari kemarin (${WarnetKuLogic.rupiah(yesterday)})"
                            else -> "Turun ${-percent}% dari kemarin (${WarnetKuLogic.rupiah(yesterday)})"
                        },
                        color = if ((percent ?: 0) >= 0) Brand.Lime else Brand.Coral,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column {
                            Text("7 hari terakhir", color = Brand.Muted)
                            Text(WarnetKuLogic.rupiah(week), fontWeight = FontWeight.Bold)
                        }
                        Column {
                            Text("Bulan ini", color = Brand.Muted)
                            Text(WarnetKuLogic.rupiah(month), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CashPeriod.entries.forEach { option ->
                    FilterChip(
                        selected = period == option, onClick = { period = option },
                        label = { Text(option.label) },
                    )
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Rincian sumber · ${period.label}", fontWeight = FontWeight.Bold)
                    if (sources.isEmpty()) Text("Belum ada pemasukan pada periode ini.", color = Brand.Muted)
                    sources.forEach { (source, amount) ->
                        Row {
                            Text(source, Modifier.weight(1f))
                            Text(WarnetKuLogic.rupiah(amount), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Produk terlaris · ${period.label}", fontWeight = FontWeight.Bold)
                    if (ranks.isEmpty()) Text("Belum ada data.", color = Brand.Muted)
                    ranks.take(10).forEachIndexed { index, rank ->
                        Row {
                            Text("${index + 1}. ${rank.name}", Modifier.weight(1f))
                            Text("${rank.count}x · ${WarnetKuLogic.rupiah(rank.revenue)}", color = Brand.Muted)
                        }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("History transaksi", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    label = { Text("Cari pelanggan, produk, no struk, nominal") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                if (history.isEmpty()) Text("Tidak ada transaksi yang cocok.", color = Brand.Muted)
            }
        }
        items(history.take(100)) { tx ->
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CashBookLogic.displayItems(tx).forEach { (name, price) ->
                        Row {
                            Text(name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Text(WarnetKuLogic.rupiah(price), color = Brand.Lime, fontWeight = FontWeight.Bold)
                        }
                    }
                    Row {
                        Text("Total", Modifier.weight(1f), color = Brand.Muted)
                        Text(WarnetKuLogic.rupiah(tx.amount), color = Brand.Lime, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "${fmt.format(tx.at)} · ${tx.method} · ${CashBookLogic.receiptNo(tx)}" +
                            (if (tx.customer.isNotBlank()) " · ${tx.customer}" else "") +
                            (if (tx.operator.isNotBlank()) " · ${tx.operator}" else ""),
                        color = Brand.Muted,
                    )
                    if (tx.note.isNotBlank()) Text(tx.note, color = Brand.Muted)
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/**
 * Ilustrasi uang generik prosedural untuk saran pecahan kembalian.
 * Bukan salinan desain uang asli: warna pembeda + nominal besar yang terbaca.
 */
@Composable
fun MoneyArt(denomination: Int, count: Int) {
    val (bg, fg) = when (denomination) {
        100_000 -> Color(0xFFC0392B) to Color.White
        50_000 -> Color(0xFF2471A3) to Color.White
        20_000 -> Color(0xFF229954) to Color.White
        10_000 -> Color(0xFF7D3C98) to Color.White
        5_000 -> Color(0xFFCA6F1E) to Color.White
        2_000 -> Color(0xFF707B7C) to Color.White
        1_000 -> Color(0xFF1E8449) to Color.White
        500 -> Color(0xFFB7950B) to Color.White
        200 -> Color(0xFFAAB7B8) to Color(0xFF212F3C)
        else -> Color(0xFFD5D8DC) to Color(0xFF212F3C)
    }
    val label = when {
        denomination >= 1_000 -> "${denomination / 1_000}rb"
        else -> denomination.toString()
    }
    Box {
        if (denomination >= 1_000) {
            Box(
                Modifier.width(92.dp).height(46.dp)
                    .clip(RoundedCornerShape(6.dp)).background(bg)
                    .border(1.dp, fg.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .padding(6.dp),
            ) {
                Box(
                    Modifier.size(22.dp).align(Alignment.CenterEnd)
                        .clip(CircleShape).background(fg.copy(alpha = 0.22f)),
                )
                Column(Modifier.align(Alignment.CenterStart)) {
                    Text(label, color = fg, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("RUPIAH", color = fg.copy(alpha = 0.85f), fontSize = 8.sp)
                }
            }
        } else {
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(bg)
                    .border(1.dp, fg.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = fg, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
        if (count > 1) {
            Box(
                Modifier.align(Alignment.TopEnd)
                    .clip(CircleShape).background(Brand.Lime).padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text("x$count", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}
