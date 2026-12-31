package io.github.clovercmd.otozuku.warnetku

import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.clovercmd.otozuku.ui.Brand
import io.github.clovercmd.otozuku.ui.GlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.util.UUID

private fun statusColor(status: String): Color = when (status) {
    "free" -> Brand.Lime
    "active" -> Brand.Coral
    "ending" -> Brand.Amber
    else -> Brand.Muted
}

private fun statusLabel(status: String): String = when (status) {
    "free" -> "Kosong"
    "active" -> "Dipakai"
    "ending" -> "Hampir habis"
    "offline" -> "Offline"
    else -> "Tidak diketahui"
}

fun printReceipt(context: android.content.Context, text: String) {
    val manager = context.getSystemService(PrintManager::class.java) ?: return
    val adapter = object : PrintDocumentAdapter() {
        override fun onLayout(
            old: PrintAttributes?, new: PrintAttributes?,
            cancellation: android.os.CancellationSignal?,
            callback: LayoutResultCallback, extras: android.os.Bundle?,
        ) {
            callback.onLayoutFinished(
                PrintDocumentInfo.Builder("struk-warnetku.pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(1).build(), true,
            )
        }

        override fun onWrite(
            pages: Array<out PageRange>, destination: android.os.ParcelFileDescriptor,
            cancellation: android.os.CancellationSignal, callback: WriteResultCallback,
        ) {
            val document = PdfDocument()
            val page = document.startPage(
                PdfDocument.PageInfo.Builder(300, 600, 1).create()
            )
            val paint = Paint().apply { textSize = 12f }
            var y = 32f
            text.lines().forEach { line ->
                page.canvas.drawText(line.take(48), 16f, y, paint); y += 18f
            }
            document.finishPage(page)
            FileOutputStream(destination.fileDescriptor).use { document.writeTo(it) }
            document.close()
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        }
    }
    manager.print("Struk WarnetKu", adapter, null)
}

@Composable
fun ReceiptActions(text: String, onClose: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Struk") },
        text = { Text(text) },
        confirmButton = {
            Button(onClick = {
                runCatching {
                    context.startActivity(
                        WarnetOpsLogic.whatsappIntent("", text)
                    )
                }.onFailure {
                    Toast.makeText(context, "WhatsApp tidak tersedia", Toast.LENGTH_SHORT).show()
                }
            }) { Text("WhatsApp") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { printReceipt(context, text) }) { Text("Cetak") }
                TextButton(onClick = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(intent, "Bagikan struk"))
                }) { Text("Bagikan") }
                TextButton(onClick = onClose) { Text("Tutup") }
            }
        },
    )
}

/** 1+3: Peta PC langsung dan kontrol PC dengan gerbang keamanan. */
@Composable
fun PcMapSection(
    state: WarnetState,
    now: Long,
    onUpdate: (WarnetState) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<SmartBillingSnapshot?>(null) }
    var statusText by remember { mutableStateOf("Memuat status Bridge...") }
    var selected by remember { mutableStateOf<PcMapCell?>(null) }

    fun refresh() {
        val connection = SmartBillingStore.load(context)
        if (connection == null) {
            snapshot = null
            statusText = "Belum terhubung ke Bridge. Peta memakai data manual lokal WarnetKu."
            return
        }
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { SmartBillingClient.snapshot(connection) } }
                .onSuccess {
                    snapshot = it
                    statusText = when {
                        it.isSimulation -> "Terhubung ke Bridge mode SIMULASI. Data bukan Smart Billing nyata."
                        it.isLive -> "Terhubung live Smart Billing lewat ${it.transport}."
                        else -> "Bridge terhubung, database belum terbaca: ${it.diagnostic}"
                    }
                }
                .onFailure {
                    snapshot = null
                    statusText = "Bridge tidak terjangkau. Peta memakai data manual lokal. " +
                        SmartBillingLogic.friendlyError(it)
                }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    val cells = WarnetOpsLogic.pcMap(state, snapshot, now)
    val gate = WarnetOpsLogic.commandGate(snapshot)
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Peta PC Warnet Jemi", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(statusText, color = Brand.Muted)
            Text(WarnetOpsLogic.commandGateReason(snapshot), color = Brand.Amber)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { refresh() }) { Text("Muat ulang status") }
        }
        items(cells.chunked(2)) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { cell ->
                    GlassCard(Modifier.weight(1f).clickable { selected = cell }) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    Modifier.size(14.dp)
                                        .background(statusColor(cell.status), CircleShape)
                                )
                                Text(cell.name, fontWeight = FontWeight.Bold)
                            }
                            Text(statusLabel(cell.status), color = statusColor(cell.status), fontWeight = FontWeight.Bold)
                            if (cell.customer.isNotBlank()) Text(cell.customer, color = Brand.Muted)
                            if (cell.packageName.isNotBlank()) Text("Paket ${cell.packageName}", color = Brand.Muted)
                            if (cell.status == "active" || cell.status == "ending") {
                                Text(
                                    "Sisa ${cell.remainingSeconds / 60} menit",
                                    color = Brand.Lime, fontWeight = FontWeight.Bold,
                                )
                                Text("Bayar ${WarnetKuLogic.rupiah(cell.amount.toInt())}", color = Brand.Muted)
                            }
                            Text("Sumber: ${cell.source}", style = MaterialTheme.typography.labelSmall, color = Brand.Muted)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    selected?.let { cell ->
        PcControlDialog(
            cell = cell, gate = gate, state = state,
            onDismiss = { selected = null },
            onManual = { next -> onUpdate(next); selected = null },
            onBridgeCommand = { command, minutes, target ->
                val connection = SmartBillingStore.load(context)
                if (connection == null) {
                    Toast.makeText(context, "Bridge belum terhubung", Toast.LENGTH_SHORT).show()
                } else {
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                SmartBillingClient.command(
                                    connection, command, cell.name, minutes, target,
                                )
                            }
                        }.onSuccess {
                            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
                            refresh()
                        }.onFailure {
                            Toast.makeText(
                                context, SmartBillingLogic.friendlyError(it), Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                }
                selected = null
            },
        )
    }
}

@Composable
private fun PcControlDialog(
    cell: PcMapCell,
    gate: String,
    state: WarnetState,
    onDismiss: () -> Unit,
    onManual: (WarnetState) -> Unit,
    onBridgeCommand: (PcCommand, Int, String) -> Unit,
) {
    var customer by remember { mutableStateOf(cell.customer) }
    var minutes by remember { mutableStateOf(60) }
    var target by remember { mutableStateOf("PC 1") }
    val session = state.sessions.firstOrNull {
        it.status == "active" && it.kind == WarnetUnitKind.PC && it.unitName == cell.name
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kontrol ${cell.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    when (gate) {
                        "manual" -> "Mode manual lokal"
                        "simulasi" -> "Mode simulasi Bridge"
                        "live" -> "Mode live terverifikasi"
                        else -> "Kontrol live terkunci"
                    },
                    color = if (gate == "locked") Brand.Coral else Brand.Lime,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedTextField(
                    value = customer, onValueChange = { customer = it },
                    label = { Text("Nama pelanggan") }, singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(60, 120).forEach { option ->
                        FilterChip(
                            selected = minutes == option, onClick = { minutes = option },
                            label = { Text("${option / 60} jam") },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WarnetKuLogic.pcNames(state.settings).filter { it != cell.name }
                        .take(3).forEach { pc ->
                            FilterChip(
                                selected = target == pc, onClick = { target = pc },
                                label = { Text("ke $pc") },
                            )
                        }
                }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = gate != "locked" && cell.status == "free",
                        onClick = {
                            if (gate == "manual") {
                                val price = WarnetKuLogic.rentalPrice(
                                    WarnetUnitKind.PC, minutes, state.settings,
                                )
                                val started = WarnetSession(
                                    id = UUID.randomUUID().toString(),
                                    kind = WarnetUnitKind.PC, unitId = cell.name,
                                    unitName = cell.name,
                                    customer = customer.ifBlank { "Pelanggan" },
                                    startedAt = System.currentTimeMillis(),
                                    plannedMinutes = minutes, price = price,
                                    paymentMethod = "Tunai", paidAmount = price, total = price,
                                )
                                onManual(state.copy(
                                    sessions = listOf(started) + state.sessions,
                                    transactions = listOf(
                                        WarnetTransaction(
                                            UUID.randomUUID().toString(), started.startedAt,
                                            "Billing PC", price, "Tunai",
                                            "${cell.name} · ${started.customer} · $minutes menit",
                                            started.id, customer = started.customer,
                                            items = CashBookLogic.encodeItems(listOf("PC ${minutes / 60} jam" to price)),
                                        )
                                    ) + state.transactions,
                                ))
                            } else onBridgeCommand(PcCommand.START, minutes, "")
                        },
                    ) { Text("Mulai") }
                    OutlinedButton(
                        enabled = gate != "locked" && cell.status != "free",
                        onClick = {
                            if (gate == "manual" && session != null) {
                                val extra = WarnetKuLogic.rentalPrice(
                                    WarnetUnitKind.PC, minutes, state.settings,
                                )
                                val updated = session.copy(
                                    plannedMinutes = session.plannedMinutes + minutes,
                                    price = session.price + extra,
                                    total = session.total + extra,
                                    paidAmount = session.paidAmount + extra,
                                    notified = false,
                                )
                                onManual(state.copy(
                                    sessions = state.sessions.map {
                                        if (it.id == updated.id) updated else it
                                    },
                                    transactions = listOf(
                                        WarnetTransaction(
                                            UUID.randomUUID().toString(),
                                            System.currentTimeMillis(), "Tambah waktu", extra,
                                            "Tunai", "${cell.name} · +$minutes menit", session.id,
                                            customer = session.customer,
                                            items = CashBookLogic.encodeItems(listOf("PC ${minutes / 60} jam" to extra)),
                                        )
                                    ) + state.transactions,
                                ))
                            } else onBridgeCommand(PcCommand.EXTEND, minutes, "")
                        },
                    ) { Text("Tambah") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = gate != "locked" && cell.status != "free",
                        onClick = {
                            if (gate == "manual" && session != null) {
                                val done = session.copy(
                                    status = "done", endedAt = System.currentTimeMillis(),
                                )
                                onManual(state.copy(sessions = state.sessions.map {
                                    if (it.id == done.id) done else it
                                }))
                            } else onBridgeCommand(PcCommand.STOP, 0, "")
                        },
                    ) { Text("Stop") }
                    OutlinedButton(
                        enabled = gate != "locked" && cell.status != "free",
                        onClick = {
                            if (gate == "manual" && session != null) {
                                val moved = session.copy(unitId = target, unitName = target)
                                onManual(state.copy(sessions = state.sessions.map {
                                    if (it.id == moved.id) moved else it
                                }))
                            } else onBridgeCommand(PcCommand.MOVE, 0, target)
                        },
                    ) { Text("Pindah") }
                    OutlinedButton(
                        enabled = gate != "locked",
                        onClick = {
                            if (gate == "manual") onDismiss()
                            else onBridgeCommand(PcCommand.LOCK, 0, "")
                        },
                    ) { Text("Kunci") }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
    )
}

/** 5+6: Kasir satu layar dan peringatan stok voucher. */
@Composable
fun CashierSection(
    state: WarnetState,
    ops: WarnetOpsState,
    onUpdate: (WarnetState) -> Unit,
) {
    val context = LocalContext.current
    var customer by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("Tunai") }
    var cart by remember { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }
    var receipt by remember { mutableStateOf<String?>(null) }
    var customName by remember { mutableStateOf("") }
    var customPrice by remember { mutableStateOf("") }
    var paidText by remember { mutableStateOf("") }
    val total = cart.sumOf { it.second }
    val paid = paidText.toIntOrNull() ?: 0
    val change = ChangeLogic.change(total, paid)
    val catalog = buildList {
        add("PC 1 jam" to state.settings.pcPrice1Hour)
        add("PC 2 jam" to state.settings.pcPrice2Hours)
        add("Sewa HP 1 jam" to state.settings.phonePrice1Hour)
        add("Sewa HP 2 jam" to state.settings.phonePrice2Hours)
        WarnetKuLogic.voucherPresets(state.settings).forEach { (duration, price) ->
            add("Voucher ${WarnetKuLogic.voucherLabel(duration)}" to price)
        }
        add("Makanan" to 10_000); add("Minuman" to 5_000); add("Print per lembar" to 1_000)
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Kasir satu layar", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("PC, sewa HP, voucher, makanan, minuman, dan print dalam satu transaksi.", color = Brand.Muted)
            Text(
                "Pemasukan hari ini ${WarnetKuLogic.rupiah(CashBookLogic.totalToday(state, System.currentTimeMillis()))} · tersinkron ke Dashboard & Pemasukan",
                color = Brand.Lime, fontWeight = FontWeight.Bold,
            )
            val low = WarnetOpsLogic.lowStockVouchers(state, ops.settings.lowStockThreshold)
            if (low.isNotEmpty()) {
                Text(
                    "Stok voucher hampir habis: " + low.joinToString {
                        "${WarnetKuLogic.voucherLabel(it.first)} sisa ${it.second}"
                    },
                    color = Brand.Amber, fontWeight = FontWeight.Bold,
                )
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customer, onValueChange = { customer = it },
                        label = { Text("Pelanggan") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = phone, onValueChange = { phone = it },
                        label = { Text("Nomor WhatsApp (opsional)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    catalog.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (name, price) ->
                                OutlinedButton(
                                    onClick = { cart = cart + (name to price) },
                                    modifier = Modifier.weight(1f),
                                ) { Text("$name\n${WarnetKuLogic.rupiah(price)}") }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customName, onValueChange = { customName = it },
                            label = { Text("Item lain") }, singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = customPrice,
                            onValueChange = { customPrice = it.filter(Char::isDigit) },
                            label = { Text("Harga") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = {
                            val price = customPrice.toIntOrNull() ?: 0
                            val cleanName = CashBookLogic.normalizeItemName(customName)
                            if (cleanName.isNotBlank() && price > 0) {
                                cart = cart + (cleanName to price)
                                customName = ""; customPrice = ""
                            }
                        }) { Text("Tambah") }
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Keranjang", fontWeight = FontWeight.Bold)
                    if (cart.isEmpty()) Text("Belum ada item.", color = Brand.Muted)
                    cart.forEachIndexed { index, (name, price) ->
                        Row {
                            Text(name, Modifier.weight(1f))
                            Text(WarnetKuLogic.rupiah(price))
                            TextButton(onClick = {
                                cart = cart.filterIndexed { i, _ -> i != index }
                            }) { Text("Hapus") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Tunai", "QRIS", "Manual").forEach { option ->
                            FilterChip(
                                selected = method == option, onClick = { method = option },
                                label = { Text(option) },
                            )
                        }
                    }
                    Text(
                        "Total ${WarnetKuLogic.rupiah(total)}",
                        color = Brand.Lime, fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    // Kalkulator kembalian
                    OutlinedTextField(
                        value = paidText,
                        onValueChange = { paidText = it.filter(Char::isDigit) },
                        label = { Text("Uang diterima (kosong = pas)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChangeLogic.quickAmounts(total).take(3).forEach { amount ->
                            FilterChip(
                                selected = paid == amount,
                                onClick = { paidText = amount.toString() },
                                label = { Text(WarnetKuLogic.rupiah(amount)) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChangeLogic.quickAmounts(total).drop(3).forEach { amount ->
                            FilterChip(
                                selected = paid == amount,
                                onClick = { paidText = amount.toString() },
                                label = { Text(WarnetKuLogic.rupiah(amount)) },
                            )
                        }
                        TextButton(onClick = { paidText = "" }) { Text("Pas") }
                    }
                    if (paidText.isNotBlank()) {
                        if (change < 0) {
                            Text(
                                "Kurang ${WarnetKuLogic.rupiah(-change)}",
                                color = Brand.Coral, fontWeight = FontWeight.Bold,
                            )
                        } else {
                            Text(
                                "Kembalian ${WarnetKuLogic.rupiah(change)}",
                                color = Brand.Lime, fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.displaySmall,
                            )
                            if (change > 0) {
                                Text("Saran pecahan kembalian:", color = Brand.Muted)
                                ChangeLogic.breakdown(change).chunked(3).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        row.forEach { (denom, count) -> MoneyArt(denom, count) }
                                    }
                                }
                            }
                        }
                    }
                    Button(
                        enabled = cart.isNotEmpty() &&
                            (method != "Tunai" || paidText.isBlank() || change >= 0),
                        onClick = {
                            var next = state
                            val notes = mutableListOf<String>()
                            cart.forEach { (name, price) ->
                                if (name.startsWith("Voucher")) {
                                    val duration = WarnetKuLogic.voucherPresets(state.settings)
                                        .firstOrNull {
                                            name.contains(WarnetKuLogic.voucherLabel(it.first))
                                        }?.first
                                    val voucher = next.vouchers.firstOrNull {
                                        it.status == "stock" && it.durationMinutes == duration
                                    }
                                    if (voucher != null) {
                                        val soldAt = System.currentTimeMillis()
                                        val sold = voucher.copy(
                                            status = "sold", customer = customer,
                                            paymentMethod = method, soldAt = soldAt,
                                            expiresAt = soldAt + voucher.durationMinutes * 60_000L,
                                        )
                                        next = next.copy(vouchers = next.vouchers.map {
                                            if (it.id == sold.id) sold else it
                                        })
                                        notes += "$name · kode ${sold.code}"
                                    } else {
                                        notes += "$name · STOK KOSONG, kode belum diberikan"
                                    }
                                } else notes += name
                            }
                            val transaction = WarnetTransaction(
                                UUID.randomUUID().toString(), System.currentTimeMillis(),
                                "Kasir", total, method,
                                notes.joinToString(", ") + " · " + customer.ifBlank { "Pelanggan" },
                                customer = customer.ifBlank { "Pelanggan" },
                                operator = ops.shifts.firstOrNull { it.endedAt == 0L }?.operator.orEmpty(),
                                items = CashBookLogic.encodeItems(cart),
                            )
                            next = next.copy(transactions = listOf(transaction) + next.transactions)
                            onUpdate(next)
                            receipt = WarnetKuLogic.receipt(
                                "Kasir Warnet Jemi",
                                notes.mapIndexed { i, note ->
                                    "$note · ${WarnetKuLogic.rupiah(cart[i].second)}"
                                } + "Pelanggan: ${customer.ifBlank { "Pelanggan" }}" +
                                    if (paidText.isNotBlank()) listOf(
                                        "Diterima: ${WarnetKuLogic.rupiah(paid)}",
                                        "Kembalian: ${WarnetKuLogic.rupiah(change.coerceAtLeast(0))}",
                                    ) else emptyList(),
                                total, method,
                            )
                            if (phone.isNotBlank()) {
                                runCatching {
                                    context.startActivity(
                                        WarnetOpsLogic.whatsappIntent(phone, receipt.orEmpty())
                                    )
                                }
                            }
                            cart = emptyList(); paidText = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Bayar dan buat struk") }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    receipt?.let { ReceiptActions(it) { receipt = null } }
}

/** 4: Antrean dan booking PC favorit. */
@Composable
fun BookingSection(
    state: WarnetState,
    ops: WarnetOpsState,
    onOps: (WarnetOpsState) -> Unit,
) {
    val context = LocalContext.current
    var customer by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var favorite by remember { mutableStateOf("PC 1") }
    val freePcs = WarnetKuLogic.pcNames(state.settings).filter { name ->
        state.sessions.none {
            it.status == "active" && it.kind == WarnetUnitKind.PC && it.unitName == name
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Antrean dan booking PC", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("PC kosong sekarang: ${freePcs.joinToString().ifBlank { "tidak ada" }}", color = Brand.Lime)
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customer, onValueChange = { customer = it },
                        label = { Text("Nama pelanggan") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = phone, onValueChange = { phone = it },
                        label = { Text("Nomor WhatsApp") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WarnetKuLogic.pcNames(state.settings).take(4).forEach { pc ->
                            FilterChip(
                                selected = favorite == pc, onClick = { favorite = pc },
                                label = { Text(pc) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WarnetKuLogic.pcNames(state.settings).drop(4).forEach { pc ->
                            FilterChip(
                                selected = favorite == pc, onClick = { favorite = pc },
                                label = { Text(pc) },
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (customer.isBlank()) return@Button
                            val booking = WarnetBooking(
                                customer = customer, phone = phone, favoritePc = favorite,
                            )
                            onOps(ops.copy(bookings = ops.bookings + booking))
                            if (favorite in freePcs) {
                                WarnetOpsNotifications.show(
                                    context, "$favorite kosong",
                                    "$customer bisa langsung memakai $favorite.",
                                    booking.id.hashCode(),
                                )
                            }
                            customer = ""; phone = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Masuk antrean") }
                }
            }
        }
        items(WarnetOpsLogic.waitingBookings(ops), key = { it.id }) { booking ->
            val ready = booking.favoritePc in freePcs
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${booking.customer} · favorit ${booking.favoritePc}", fontWeight = FontWeight.Bold)
                    Text(
                        if (ready) "${booking.favoritePc} kosong, siap dipanggil"
                        else "Menunggu ${booking.favoritePc} kosong",
                        color = if (ready) Brand.Lime else Brand.Amber,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val message = "Halo ${booking.customer}, ${booking.favoritePc} " +
                                "di Warnet Jemi sudah kosong. Silakan datang, kami tunggu ya."
                            runCatching {
                                context.startActivity(
                                    WarnetOpsLogic.whatsappIntent(booking.phone, message)
                                )
                            }.onFailure {
                                Toast.makeText(context, "WhatsApp tidak tersedia", Toast.LENGTH_SHORT).show()
                            }
                            onOps(ops.copy(bookings = ops.bookings.map {
                                if (it.id == booking.id) it.copy(status = "called") else it
                            }))
                        }) { Text("Panggil WhatsApp") }
                        OutlinedButton(onClick = {
                            onOps(ops.copy(bookings = ops.bookings.map {
                                if (it.id == booking.id) it.copy(status = "done") else it
                            }))
                        }) { Text("Selesai") }
                        TextButton(onClick = {
                            onOps(ops.copy(bookings = ops.bookings.map {
                                if (it.id == booking.id) it.copy(status = "cancelled") else it
                            }))
                        }) { Text("Batal") }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** 7: Laporan shift operator. */
@Composable
fun ShiftSection(
    state: WarnetState,
    ops: WarnetOpsState,
    onOps: (WarnetOpsState) -> Unit,
) {
    var operator by remember { mutableStateOf("") }
    var opening by remember { mutableStateOf("0") }
    var counted by remember { mutableStateOf("") }
    val active = ops.shifts.firstOrNull { it.active }
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Shift operator", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Login operator, uang awal, rekap transaksi, dan serah terima kas.", color = Brand.Muted)
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (active == null) {
                        OutlinedTextField(
                            value = operator, onValueChange = { operator = it },
                            label = { Text("Nama operator") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = opening,
                            onValueChange = { opening = it.filter(Char::isDigit) },
                            label = { Text("Uang awal kas") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                if (operator.isBlank()) return@Button
                                onOps(ops.copy(shifts = listOf(
                                    WarnetShift(
                                        operator = operator,
                                        openingCash = opening.toIntOrNull() ?: 0,
                                    )
                                ) + ops.shifts))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Mulai shift") }
                    } else {
                        val now = System.currentTimeMillis()
                        Text("Operator aktif: ${active.operator}", fontWeight = FontWeight.Bold, color = Brand.Lime)
                        Text("Uang awal ${WarnetKuLogic.rupiah(active.openingCash)}", color = Brand.Muted)
                        Text(
                            "Pendapatan shift ${WarnetKuLogic.rupiah(WarnetOpsLogic.shiftRevenue(state, active, now))}",
                            color = Brand.Muted,
                        )
                        Text(
                            "Kas tunai seharusnya ${WarnetKuLogic.rupiah(WarnetOpsLogic.shiftExpectedCash(state, active, now))}",
                            fontWeight = FontWeight.Bold,
                        )
                        OutlinedTextField(
                            value = counted,
                            onValueChange = { counted = it.filter(Char::isDigit) },
                            label = { Text("Uang kas terhitung saat serah terima") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                val closed = active.copy(
                                    endedAt = System.currentTimeMillis(),
                                    countedCash = counted.toIntOrNull() ?: 0,
                                )
                                onOps(ops.copy(shifts = ops.shifts.map {
                                    if (it.id == closed.id) closed else it
                                }))
                                counted = ""
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Tutup shift dan serah terima") }
                    }
                }
            }
        }
        item { Text("Riwayat shift", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(ops.shifts.filter { !it.active }, key = { it.id }) { shift ->
            val diff = WarnetOpsLogic.shiftDifference(state, shift)
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(shift.operator, fontWeight = FontWeight.Bold)
                    Text(
                        "Pendapatan ${WarnetKuLogic.rupiah(WarnetOpsLogic.shiftRevenue(state, shift, shift.endedAt))} · " +
                            "kas terhitung ${WarnetKuLogic.rupiah(shift.countedCash)}",
                        color = Brand.Muted,
                    )
                    Text(
                        when {
                            diff == 0 -> "Selisih kas: pas"
                            diff > 0 -> "Selisih kas: lebih ${WarnetKuLogic.rupiah(diff)}"
                            else -> "Selisih kas: kurang ${WarnetKuLogic.rupiah(-diff)}"
                        },
                        color = if (diff == 0) Brand.Lime else Brand.Coral,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** 8: Kesehatan PC dari Bridge, jujur bila belum terhubung. */
@Composable
fun HealthSection(
    state: WarnetState,
    ops: WarnetOpsState,
    onOps: (WarnetOpsState) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<SmartBillingSnapshot?>(null) }
    var statusText by remember { mutableStateOf("Memuat kesehatan dari Bridge...") }
    LaunchedEffect(Unit) {
        val connection = SmartBillingStore.load(context)
        if (connection == null) {
            statusText = "Bridge belum terhubung. Suhu/RAM/storage PC belum dapat dibaca; " +
                "catatan perangkat manual tetap bisa dipakai."
        } else {
            runCatching { withContext(Dispatchers.IO) { SmartBillingClient.snapshot(connection) } }
                .onSuccess {
                    snapshot = it
                    statusText = if (it.isSimulation) {
                        "Data kesehatan SIMULASI dari Bridge."
                    } else if (it.health.isEmpty()) {
                        "Bridge terhubung, tetapi belum mengirim data kesehatan per PC."
                    } else "Data kesehatan dari Bridge lewat ${it.transport}."
                }
                .onFailure {
                    statusText = "Bridge tidak terjangkau: " + SmartBillingLogic.friendlyError(it)
                }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Kesehatan PC", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(statusText, color = Brand.Muted)
        }
        items(WarnetKuLogic.pcNames(state.settings)) { name ->
            val health = snapshot?.health?.firstOrNull { it.name == name }
            val cell = WarnetOpsLogic.pcMap(state, snapshot, System.currentTimeMillis())
                .firstOrNull { it.name == name }
            var issue by remember(name, ops.deviceIssues[name]) {
                mutableStateOf(ops.deviceIssues[name].orEmpty())
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "$name · ${if (health?.online == true || cell?.status != "offline") "online/terpantau" else "offline"}",
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        buildString {
                            append("Suhu ")
                            append(if (health != null && health.temperatureC >= 0) "${health.temperatureC}°C" else "belum terbaca")
                            append(" · RAM ")
                            append(if (health != null && health.ramPercent >= 0) "${health.ramPercent}%" else "belum terbaca")
                            append(" · Storage bebas ")
                            append(
                                if (health != null && health.storageFreeGb >= 0)
                                    "${health.storageFreeGb} GB" else "belum terbaca"
                            )
                            append(" · Uptime ")
                            append(
                                if (health != null && health.uptimeHours >= 0)
                                    "${health.uptimeHours} jam" else "belum terbaca"
                            )
                        },
                        color = Brand.Muted,
                    )
                    if (!health?.deviceNote.isNullOrBlank()) {
                        Text(health!!.deviceNote, color = Brand.Amber)
                    }
                    OutlinedTextField(
                        value = issue, onValueChange = { issue = it },
                        label = { Text("Catatan mouse/keyboard/perangkat") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = {
                        onOps(ops.copy(deviceIssues = ops.deviceIssues + (name to issue)))
                    }) { Text("Simpan catatan") }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** 9: Mode pelanggan lewat kode QR per PC. */
@Composable
fun CustomerSection(
    state: WarnetState,
    ops: WarnetOpsState,
    now: Long,
    onOps: (WarnetOpsState) -> Unit,
) {
    val context = LocalContext.current
    var code by remember { mutableStateOf("") }
    var pcName by remember { mutableStateOf<String?>(null) }
    var food by remember { mutableStateOf("") }
    val session = pcName?.let { name ->
        state.sessions.firstOrNull {
            it.status == "active" && it.kind == WarnetUnitKind.PC && it.unitName == name
        }
    }
    fun request(kind: String, detail: String) {
        val name = pcName ?: return
        val req = CustomerRequest(pcName = name, kind = kind, detail = detail)
        onOps(ops.copy(requests = listOf(req) + ops.requests))
        WarnetOpsNotifications.show(
            context, "Permintaan dari $name",
            when (kind) {
                "tambah" -> "Pelanggan minta tambah waktu"
                "makanan" -> "Pesan makanan/minuman: $detail"
                else -> "Pelanggan memanggil operator"
            },
            req.id.hashCode(),
        )
        Toast.makeText(context, "Permintaan terkirim ke operator", Toast.LENGTH_SHORT).show()
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Mode pelanggan", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Pelanggan memindai QR di meja atau memasukkan kode PC. Kode contoh PC 1: " +
                    WarnetOpsLogic.customerCode("PC 1"),
                color = Brand.Muted,
            )
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = code, onValueChange = { code = it },
                        label = { Text("Kode QR / nama PC") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            pcName = WarnetOpsLogic.parseCustomerCode(code)
                            if (pcName == null) {
                                Toast.makeText(context, "Kode tidak dikenal", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Lihat sisa waktu") }
                    pcName?.let { name ->
                        Text(name, fontWeight = FontWeight.Bold, color = Brand.Lime)
                        Text(
                            if (session == null) "PC ini sedang kosong atau belum dimulai operator."
                            else "Sisa ${WarnetKuLogic.remainingMs(session, now) / 60_000} menit · " +
                                "paket ${session.plannedMinutes} menit · " +
                                WarnetKuLogic.rupiah(session.total),
                            color = Brand.Muted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { request("tambah", "tambah waktu") }) {
                                Text("Minta tambah")
                            }
                            OutlinedButton(onClick = { request("panggil", "") }) {
                                Text("Panggil operator")
                            }
                        }
                        OutlinedTextField(
                            value = food, onValueChange = { food = it },
                            label = { Text("Pesan makanan/minuman") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(onClick = {
                            if (food.isNotBlank()) {
                                request("makanan", food); food = ""
                            }
                        }) { Text("Kirim pesanan") }
                    }
                }
            }
        }
        item {
            Text("Permintaan masuk (operator)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        items(ops.requests.filter { it.status == "open" }, key = { it.id }) { req ->
            GlassCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("${req.pcName} · ${req.kind}", fontWeight = FontWeight.Bold)
                        if (req.detail.isNotBlank()) Text(req.detail, color = Brand.Muted)
                    }
                    Button(onClick = {
                        onOps(ops.copy(requests = ops.requests.map {
                            if (it.id == req.id) it.copy(status = "done") else it
                        }))
                    }) { Text("Selesai") }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** 2+6: Pengaturan notifikasi pintar, quiet hours, ambang stok. */
@Composable
fun OpsSettingsCard(
    ops: WarnetOpsState,
    onOps: (WarnetOpsState) -> Unit,
) {
    val s = ops.settings
    fun update(next: OpsSettings) = onOps(ops.copy(settings = next))
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Notifikasi pintar dan stok", fontWeight = FontWeight.Bold)
            Row {
                Text("Sisa 10 menit", Modifier.weight(1f))
                Switch(s.notify10, { update(s.copy(notify10 = it)) })
            }
            Row {
                Text("Sisa 5 menit", Modifier.weight(1f))
                Switch(s.notify5, { update(s.copy(notify5 = it)) })
            }
            Row {
                Text("Billing habis", Modifier.weight(1f))
                Switch(s.notifyEnd, { update(s.copy(notifyEnd = it)) })
            }
            Row {
                Text("Pelanggan tambah waktu", Modifier.weight(1f))
                Switch(s.notifyExtend, { update(s.copy(notifyExtend = it)) })
            }
            Row {
                Text("Jam tenang (quiet hours)", Modifier.weight(1f))
                Switch(s.quietEnabled, { update(s.copy(quietEnabled = it)) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = s.quietStartHour.toString(),
                    onValueChange = {
                        update(s.copy(quietStartHour = (it.toIntOrNull() ?: 23).coerceIn(0, 23)))
                    },
                    label = { Text("Mulai jam") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = s.quietEndHour.toString(),
                    onValueChange = {
                        update(s.copy(quietEndHour = (it.toIntOrNull() ?: 6).coerceIn(0, 23)))
                    },
                    label = { Text("Selesai jam") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = s.lowStockThreshold.toString(),
                onValueChange = {
                    update(s.copy(lowStockThreshold = (it.toIntOrNull() ?: 5).coerceIn(0, 500)))
                },
                label = { Text("Peringatan stok voucher bila sisa <= ") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
