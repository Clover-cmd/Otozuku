package io.github.clovercmd.otozuku.warnetku

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.clovercmd.otozuku.ui.Brand
import io.github.clovercmd.otozuku.ui.GlassCard
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun WarnetKuSummaryCard(onOpen: () -> Unit) {
    val context = LocalContext.current
    remember { WarnetKuStore.load(context) }
    val state = WarnetKuStore.state.collectAsState().value ?: WarnetKuLogic.defaultState()
    val activePc = state.sessions.count { it.status == "active" && it.kind == WarnetUnitKind.PC }
    val activePhone = state.sessions.count { it.status == "active" && it.kind == WarnetUnitKind.PHONE }
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("WarnetKu", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "$activePc/${state.settings.pcCount} PC aktif · $activePhone HP aktif · " +
                    "stok voucher ${WarnetKuLogic.voucherStock(state)}",
                color = Brand.Muted,
            )
            Text(
                "Pemasukan hari ini ${WarnetKuLogic.rupiah(CashBookLogic.totalToday(state, System.currentTimeMillis()))}",
                color = Brand.Lime, fontWeight = FontWeight.Bold,
            )
            // Item transaksi terakhir ikut tampil, bukan hanya totalnya.
            CashBookLogic.recentToday(state, System.currentTimeMillis(), limit = 1)
                .firstOrNull()?.let { tx ->
                    Text(
                        "Terakhir: " + CashBookLogic.displayItems(tx).joinToString(" · ") {
                            "${it.first} ${WarnetKuLogic.rupiah(it.second)}"
                        },
                        color = Brand.Muted,
                    )
                }
            Button(onClick = onOpen) { Text("Buka WarnetKu") }
        }
    }
}

private data class RentalDraft(val kind: WarnetUnitKind, val unitName: String)
private data class ExtendDraft(val session: WarnetSession)
private data class FinishDraft(val session: WarnetSession)
private data class SellDraft(val voucher: WarnetVoucher)

@Composable
fun WarnetKuTab() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    remember { WarnetKuStore.load(context) }
    val state = WarnetKuStore.state.collectAsState().value ?: WarnetKuLogic.defaultState()
    var ops by remember { mutableStateOf(WarnetOpsStore.load(context)) }
    var section by remember { mutableStateOf("Dashboard") }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var rentalDraft by remember { mutableStateOf<RentalDraft?>(null) }
    var extendDraft by remember { mutableStateOf<ExtendDraft?>(null) }
    var finishDraft by remember { mutableStateOf<FinishDraft?>(null) }
    var sellDraft by remember { mutableStateOf<SellDraft?>(null) }
    var receipt by remember { mutableStateOf<String?>(null) }

    fun update(next: WarnetState) {
        val previous = WarnetKuStore.state.value ?: state
        val previousIds = previous.transactions.map { it.id }.toSet()
        val added = next.transactions.filter { it.id !in previousIds && it.amount > 0 }
        // Simpan dulu ke sumber tunggal: Dashboard/Pemasukan/history langsung ikut berubah.
        WarnetKuStore.save(context, next)
        if (added.size == 1) {
            val tx = added.first()
            WarnetOpsNotifications.show(
                context, "Pemasukan ${WarnetKuLogic.rupiah(tx.amount)}",
                CashBookLogic.displayItems(tx).joinToString(" · ") {
                    "${it.first} ${WarnetKuLogic.rupiah(it.second)}"
                } + " · ${tx.method} · total hari ini " +
                    WarnetKuLogic.rupiah(CashBookLogic.totalToday(next, System.currentTimeMillis())),
                991005,
            )
        }
        WarnetOpsNotifications.scheduleThresholds(context, next, ops)
        val low = WarnetOpsLogic.lowStockVouchers(next, ops.settings.lowStockThreshold)
        val previousLow = WarnetOpsLogic.lowStockVouchers(previous, ops.settings.lowStockThreshold)
        // Ingatkan sekali saat stok baru menipis/berubah, bukan diulang
        // pada setiap transaksi kasir berikutnya.
        if (low.isNotEmpty() && low != previousLow) {
            WarnetOpsNotifications.show(
                context, "Stok voucher hampir habis",
                low.joinToString { "${WarnetKuLogic.voucherLabel(it.first)} sisa ${it.second}" },
                991001,
            )
        }
    }

    fun updateOps(next: WarnetOpsState) {
        ops = next
        WarnetOpsStore.save(context, next)
        WarnetOpsNotifications.scheduleThresholds(context, state, next)
        AssistantLogic.scheduleMorning(context, next)
    }

    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(WarnetKuLogic.exportJson(state))
                }
            }.onSuccess {
                Toast.makeText(context, "Backup WarnetKu disimpan", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Gagal menyimpan backup", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                    ?: error("File kosong")
                WarnetKuLogic.importJson(text)
            }.onSuccess { imported ->
                update(imported)
                Toast.makeText(context, "Data WarnetKu diimpor", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Impor gagal: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "Dashboard", "Asisten", "Peta PC", "Kasir", "Pemasukan", "Laporan", "Internet", "Antrean", "Shift",
                "Kesehatan", "Pelanggan", "Smart Billing", "PC", "HP",
                "Voucher", "Riwayat", "Atur",
            ).forEach { item ->
                FilterChip(
                    selected = section == item,
                    onClick = { section = item },
                    label = { Text(item) },
                )
            }
        }
        when (section) {
            "Dashboard" -> WarnetDashboard(state, now)
            "Asisten" -> AssistantSection(state, ops, now) { updateOps(it) }
            "Laporan" -> FinanceSection(state, ops, now)
            "Internet" -> InternetSection()
            "Peta PC" -> PcMapSection(state, now) { update(it) }
            "Kasir" -> CashierSection(state, ops) { update(it) }
            "Pemasukan" -> IncomeSection(state, now)
            "Antrean" -> BookingSection(state, ops) { updateOps(it) }
            "Shift" -> ShiftSection(state, ops) { updateOps(it) }
            "Kesehatan" -> HealthSection(state, ops) { updateOps(it) }
            "Pelanggan" -> CustomerSection(state, ops, now) { updateOps(it) }
            "Smart Billing" -> SmartBillingSection()
            "PC" -> RentalSection(
                state = state, now = now, kind = WarnetUnitKind.PC,
                units = WarnetKuLogic.pcNames(state.settings),
                onStart = { rentalDraft = RentalDraft(WarnetUnitKind.PC, it) },
                onExtend = { extendDraft = ExtendDraft(it) },
                onFinish = { finishDraft = FinishDraft(it) },
            )
            "HP" -> RentalSection(
                state = state, now = now, kind = WarnetUnitKind.PHONE,
                units = state.phoneUnits,
                onStart = { rentalDraft = RentalDraft(WarnetUnitKind.PHONE, it) },
                onExtend = { extendDraft = ExtendDraft(it) },
                onFinish = { finishDraft = FinishDraft(it) },
                onAddUnit = {
                    val nextName = "HP ${state.phoneUnits.size + 1}"
                    update(state.copy(phoneUnits = state.phoneUnits + nextName))
                },
                onRemoveUnit = { unit ->
                    if (state.phoneUnits.size > 1 &&
                        state.sessions.none { it.status == "active" && it.unitName == unit }
                    ) {
                        update(state.copy(phoneUnits = state.phoneUnits - unit))
                    }
                },
            )
            "Voucher" -> VoucherSection(
                state = state, now = now,
                onUpdate = { update(it) },
                onSell = { sellDraft = SellDraft(it) },
            )
            "Riwayat" -> HistorySection(state)
            else -> SettingsSection(
                state = state, ops = ops, onOps = { updateOps(it) },
                onUpdate = { update(it) },
                onExportFile = { exportLauncher.launch("warnetku-backup.json") },
                onImportFile = { importLauncher.launch(arrayOf("application/json", "text/plain")) },
                onCopyBackup = {
                    clipboard.setText(AnnotatedString(WarnetKuLogic.exportJson(state)))
                    Toast.makeText(context, "Backup disalin", Toast.LENGTH_SHORT).show()
                },
            )
        }
    }

    rentalDraft?.let { draft ->
        RentalDialog(
            title = "Mulai ${draft.unitName}",
            settings = state.settings,
            kind = draft.kind,
            onDismiss = { rentalDraft = null },
            onConfirm = { customer, minutes, method, paid ->
                val price = WarnetKuLogic.rentalPrice(draft.kind, minutes, state.settings)
                val session = WarnetSession(
                    id = UUID.randomUUID().toString(),
                    kind = draft.kind,
                    unitId = draft.unitName,
                    unitName = draft.unitName,
                    customer = customer,
                    startedAt = System.currentTimeMillis(),
                    plannedMinutes = minutes,
                    price = price,
                    paymentMethod = method,
                    paidAmount = paid,
                    total = price,
                )
                val transaction = if (paid > 0) listOf(
                    WarnetTransaction(
                        id = UUID.randomUUID().toString(), at = session.startedAt,
                        category = if (draft.kind == WarnetUnitKind.PC) "Billing PC" else "Sewa HP",
                        amount = paid, method = method,
                        note = "${draft.unitName} · $customer · $minutes menit",
                        refId = session.id, customer = customer,
                        operator = ops.shifts.firstOrNull { it.endedAt == 0L }?.operator.orEmpty(),
                        items = CashBookLogic.encodeItems(listOf(
                            (if (draft.kind == WarnetUnitKind.PC) "PC ${minutes / 60} jam" else "Sewa HP ${minutes / 60} jam") to paid,
                        )),
                    )
                ) else emptyList()
                update(state.copy(
                    sessions = listOf(session) + state.sessions,
                    transactions = transaction + state.transactions,
                ))
                receipt = WarnetKuLogic.receipt(
                    if (draft.kind == WarnetUnitKind.PC) "Billing PC" else "Sewa HP",
                    listOf(
                        "Unit: ${draft.unitName}", "Pelanggan: $customer",
                        "Durasi: $minutes menit", "Dibayar: ${WarnetKuLogic.rupiah(paid)}",
                    ),
                    price, method,
                )
                rentalDraft = null
            },
        )
    }

    extendDraft?.let { draft ->
        RentalDialog(
            title = "Tambah waktu ${draft.session.unitName}",
            settings = state.settings,
            kind = draft.session.kind,
            initialCustomer = draft.session.customer,
            customerEditable = false,
            onDismiss = { extendDraft = null },
            onConfirm = { _, minutes, method, paid ->
                val extraPrice = WarnetKuLogic.rentalPrice(draft.session.kind, minutes, state.settings)
                val updated = draft.session.copy(
                    plannedMinutes = draft.session.plannedMinutes + minutes,
                    price = draft.session.price + extraPrice,
                    total = draft.session.total + extraPrice,
                    paidAmount = draft.session.paidAmount + paid,
                    paymentMethod = method,
                    notified = false,
                )
                val transaction = if (paid > 0) listOf(
                    WarnetTransaction(
                        id = UUID.randomUUID().toString(), at = System.currentTimeMillis(),
                        category = "Tambah waktu", amount = paid, method = method,
                        note = "${draft.session.unitName} · +$minutes menit",
                        refId = draft.session.id, customer = draft.session.customer,
                        operator = ops.shifts.firstOrNull { it.endedAt == 0L }?.operator.orEmpty(),
                        items = CashBookLogic.encodeItems(listOf(
                            (if (draft.session.kind == WarnetUnitKind.PC) "PC ${minutes / 60} jam" else "Sewa HP ${minutes / 60} jam") to paid,
                        )),
                    )
                ) else emptyList()
                update(state.copy(
                    sessions = state.sessions.map { if (it.id == updated.id) updated else it },
                    transactions = transaction + state.transactions,
                ))
                if (ops.settings.notifyExtend) {
                    WarnetOpsNotifications.show(
                        context, "Tambah waktu ${draft.session.unitName}",
                        "${draft.session.customer} +$minutes menit",
                        draft.session.id.hashCode(),
                    )
                }
                extendDraft = null
            },
        )
    }

    finishDraft?.let { draft ->
        var method by remember(draft.session.id) {
            mutableStateOf(draft.session.paymentMethod.ifBlank { "Tunai" })
        }
        val remaining = (draft.session.total - draft.session.paidAmount).coerceAtLeast(0)
        var paidText by remember(draft.session.id) { mutableStateOf(remaining.toString()) }
        AlertDialog(
            onDismissRequest = { finishDraft = null },
            title = { Text("Selesaikan ${draft.session.unitName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Pelanggan: ${draft.session.customer}")
                    Text("Total: ${WarnetKuLogic.rupiah(draft.session.total)}")
                    Text("Sudah dibayar: ${WarnetKuLogic.rupiah(draft.session.paidAmount)}")
                    Text("Sisa: ${WarnetKuLogic.rupiah(remaining)}", color = Brand.Lime)
                    PaymentChips(method) { method = it }
                    OutlinedTextField(
                        value = paidText, onValueChange = { paidText = it.filter(Char::isDigit) },
                        label = { Text("Bayar sekarang") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val paidNow = paidText.toIntOrNull() ?: 0
                    val finished = draft.session.copy(
                        status = "done", endedAt = System.currentTimeMillis(),
                        paymentMethod = method,
                        paidAmount = draft.session.paidAmount + paidNow,
                    )
                    WarnetKuNotifications.cancel(context, draft.session.id)
                    val transaction = if (paidNow > 0) listOf(
                        WarnetTransaction(
                            id = UUID.randomUUID().toString(), at = finished.endedAt,
                            category = "Pelunasan billing", amount = paidNow, method = method,
                            note = "${draft.session.unitName} · ${draft.session.customer}",
                            refId = draft.session.id, customer = draft.session.customer,
                            operator = ops.shifts.firstOrNull { it.endedAt == 0L }?.operator.orEmpty(),
                            items = CashBookLogic.encodeItems(listOf(
                                (if (draft.session.kind == WarnetUnitKind.PC) "PC pelunasan" else "Sewa HP pelunasan") to paidNow,
                            )),
                        )
                    ) else emptyList()
                    update(state.copy(
                        sessions = state.sessions.map { if (it.id == finished.id) finished else it },
                        transactions = transaction + state.transactions,
                    ))
                    receipt = WarnetKuLogic.receipt(
                        "Billing selesai",
                        listOf(
                            "Unit: ${draft.session.unitName}",
                            "Pelanggan: ${draft.session.customer}",
                            "Durasi paket: ${draft.session.plannedMinutes} menit",
                            "Total dibayar: ${WarnetKuLogic.rupiah(finished.paidAmount)}",
                        ),
                        draft.session.total, method,
                    )
                    finishDraft = null
                }) { Text("Selesai") }
            },
            dismissButton = { TextButton(onClick = { finishDraft = null }) { Text("Batal") } },
        )
    }

    sellDraft?.let { draft ->
        var customer by remember(draft.voucher.id) { mutableStateOf("") }
        var method by remember(draft.voucher.id) { mutableStateOf("Tunai") }
        var paidText by remember(draft.voucher.id) { mutableStateOf(draft.voucher.price.toString()) }
        AlertDialog(
            onDismissRequest = { sellDraft = null },
            title = { Text("Jual voucher ${WarnetKuLogic.voucherLabel(draft.voucher.durationMinutes)}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Kode: ${draft.voucher.code}", fontWeight = FontWeight.Bold, color = Brand.Lime)
                    Text("Harga: ${WarnetKuLogic.rupiah(draft.voucher.price)}")
                    OutlinedTextField(
                        value = customer, onValueChange = { customer = it },
                        label = { Text("Pelanggan") }, singleLine = true,
                    )
                    PaymentChips(method) { method = it }
                    OutlinedTextField(
                        value = paidText, onValueChange = { paidText = it.filter(Char::isDigit) },
                        label = { Text("Dibayar") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val soldAt = System.currentTimeMillis()
                    val paid = paidText.toIntOrNull() ?: draft.voucher.price
                    val sold = draft.voucher.copy(
                        status = "sold", customer = customer, paymentMethod = method,
                        soldAt = soldAt,
                        expiresAt = soldAt + draft.voucher.durationMinutes * 60_000L,
                    )
                    val transaction = WarnetTransaction(
                        id = UUID.randomUUID().toString(), at = soldAt,
                        category = "Voucher Wi-Fi", amount = paid, method = method,
                        note = "${sold.code} · ${WarnetKuLogic.voucherLabel(sold.durationMinutes)} · $customer",
                        refId = sold.id, customer = customer.ifBlank { "Pelanggan" },
                        operator = ops.shifts.firstOrNull { it.endedAt == 0L }?.operator.orEmpty(),
                        items = CashBookLogic.encodeItems(listOf(
                            "Voucher ${WarnetKuLogic.voucherLabel(sold.durationMinutes)}" to paid,
                        )),
                    )
                    update(state.copy(
                        vouchers = state.vouchers.map { if (it.id == sold.id) sold else it },
                        transactions = listOf(transaction) + state.transactions,
                    ))
                    receipt = WarnetKuLogic.receipt(
                        "Voucher Wi-Fi ${WarnetKuLogic.voucherLabel(sold.durationMinutes)}",
                        listOf(
                            "Kode: ${sold.code}", "Pelanggan: $customer",
                            "Berlaku sampai: ${formatDateTime(sold.expiresAt)}",
                        ),
                        sold.price, method,
                    )
                    sellDraft = null
                }) { Text("Jual") }
            },
            dismissButton = { TextButton(onClick = { sellDraft = null }) { Text("Batal") } },
        )
    }

    receipt?.let { text ->
        AlertDialog(
            onDismissRequest = { receipt = null },
            title = { Text("Struk") },
            text = { Text(text) },
            confirmButton = {
                Button(onClick = {
                    clipboard.setText(AnnotatedString(text))
                    Toast.makeText(context, "Struk disalin", Toast.LENGTH_SHORT).show()
                }) { Text("Salin") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        context.startActivity(Intent.createChooser(intent, "Bagikan struk"))
                    }) { Text("Bagikan") }
                    TextButton(onClick = { receipt = null }) { Text("Tutup") }
                }
            },
        )
    }
}

@Composable
private fun PaymentChips(selected: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Tunai", "QRIS", "Manual").forEach { method ->
            FilterChip(
                selected = selected == method,
                onClick = { onSelect(method) },
                label = { Text(method) },
            )
        }
    }
}

@Composable
private fun RentalDialog(
    title: String,
    settings: WarnetSettings,
    kind: WarnetUnitKind,
    initialCustomer: String = "",
    customerEditable: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (customer: String, minutes: Int, method: String, paid: Int) -> Unit,
) {
    var customer by remember { mutableStateOf(initialCustomer) }
    var minutes by remember { mutableStateOf(60) }
    var method by remember { mutableStateOf("Tunai") }
    val price = WarnetKuLogic.rentalPrice(kind, minutes, settings)
    var paidText by remember(minutes) { mutableStateOf(price.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = customer, onValueChange = { customer = it },
                    label = { Text("Nama pelanggan") }, singleLine = true,
                    enabled = customerEditable,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(60, 120).forEach { option ->
                        FilterChip(
                            selected = minutes == option,
                            onClick = { minutes = option },
                            label = {
                                Text(
                                    "${option / 60} jam · " +
                                        WarnetKuLogic.rupiah(
                                            WarnetKuLogic.rentalPrice(kind, option, settings)
                                        )
                                )
                            },
                        )
                    }
                }
                PaymentChips(method) { method = it }
                OutlinedTextField(
                    value = paidText, onValueChange = { paidText = it.filter(Char::isDigit) },
                    label = { Text("Dibayar") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                Text("Total ${WarnetKuLogic.rupiah(price)}", color = Brand.Lime, fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        customer.ifBlank { "Pelanggan" }, minutes, method,
                        paidText.toIntOrNull() ?: price,
                    )
                }
            ) { Text("Mulai") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@Composable
private fun WarnetDashboard(state: WarnetState, now: Long) {
    val activePc = state.sessions.count { it.status == "active" && it.kind == WarnetUnitKind.PC }
    val activePhone = state.sessions.count { it.status == "active" && it.kind == WarnetUnitKind.PHONE }
    val soldToday = state.vouchers.count {
        it.soldAt > 0 && sameDay(it.soldAt, now)
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("WarnetKu di Otozuku", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "7 PC, sewa HP, dan voucher Wi-Fi dalam satu modul native. Data manual tersimpan lokal. Smart Billing dapat dibaca live read-only lewat WarnetKu Bridge.",
                color = Brand.Muted,
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricCard(
                    "Pemasukan hari ini",
                    WarnetKuLogic.rupiah(CashBookLogic.totalToday(state, now)),
                    Modifier.weight(1f),
                )
                MetricCard("Transaksi", CashBookLogic.countToday(state, now).toString(), Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricCard("PC aktif", "$activePc/${state.settings.pcCount}", Modifier.weight(1f))
                MetricCard("HP aktif", "$activePhone/${state.phoneUnits.size}", Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricCard("Voucher terjual hari ini", soldToday.toString(), Modifier.weight(1f))
                MetricCard("Stok voucher", WarnetKuLogic.voucherStock(state).toString(), Modifier.weight(1f))
            }
        }
        item {
            Text(
                "Item terjual hari ini",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            )
            Text(
                "Dari kasir: nama item dan harga tiap item, termasuk item lain/custom.",
                color = Brand.Muted,
            )
        }
        val recent = CashBookLogic.recentToday(state, now)
        if (recent.isEmpty()) {
            item { Text("Belum ada transaksi kasir hari ini.", color = Brand.Muted) }
        } else {
            items(recent, key = { it.id }) { tx ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        CashBookLogic.displayItems(tx).forEach { (name, price) ->
                            Row {
                                Text(name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                                Text(WarnetKuLogic.rupiah(price), color = Brand.Lime, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(
                            "Total ${WarnetKuLogic.rupiah(tx.amount)} · ${tx.method}" +
                                (if (tx.customer.isNotBlank()) " · ${tx.customer}" else "") +
                                " · ${formatDateTime(tx.at)}",
                            color = Brand.Muted,
                        )
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Harga preset", fontWeight = FontWeight.Bold)
                    Text(
                        "PC 1 jam ${WarnetKuLogic.rupiah(state.settings.pcPrice1Hour)} · " +
                            "2 jam ${WarnetKuLogic.rupiah(state.settings.pcPrice2Hours)}",
                        color = Brand.Muted,
                    )
                    Text(
                        "HP 1 jam ${WarnetKuLogic.rupiah(state.settings.phonePrice1Hour)} · " +
                            "2 jam ${WarnetKuLogic.rupiah(state.settings.phonePrice2Hours)}",
                        color = Brand.Muted,
                    )
                    Text(
                        "Voucher 4 jam ${WarnetKuLogic.rupiah(state.settings.voucherPrice4Hours)} · " +
                            "1 hari ${WarnetKuLogic.rupiah(state.settings.voucherPrice1Day)} · " +
                            "3 hari ${WarnetKuLogic.rupiah(state.settings.voucherPrice3Days)} · " +
                            "1 minggu ${WarnetKuLogic.rupiah(state.settings.voucherPrice7Days)}",
                        color = Brand.Muted,
                    )
                    val busy = WarnetKuLogic.busyHour(state)
                    Text(
                        if (busy == null) "Jam ramai: belum ada data"
                        else "Jam ramai sederhana: ${busy.toString().padStart(2, '0')}.00",
                        color = Brand.Lime,
                    )
                }
            }
        }
        item { Text("Sesi aktif", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        val active = state.sessions.filter { it.status == "active" }
        if (active.isEmpty()) {
            item { Text("Belum ada PC atau HP yang dipakai.", color = Brand.Muted) }
        } else {
            items(active, key = { it.id }) { session ->
                SessionCard(session, now, onExtend = null, onFinish = null)
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    GlassCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = Brand.Lime, fontWeight = FontWeight.Bold)
            Text(label, color = Brand.Muted)
        }
    }
}

@Composable
private fun RentalSection(
    state: WarnetState,
    now: Long,
    kind: WarnetUnitKind,
    units: List<String>,
    onStart: (String) -> Unit,
    onExtend: (WarnetSession) -> Unit,
    onFinish: (WarnetSession) -> Unit,
    onAddUnit: (() -> Unit)? = null,
    onRemoveUnit: ((String) -> Unit)? = null,
) {
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                if (kind == WarnetUnitKind.PC) "Billing PC" else "Sewa HP",
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            )
            Text(
                "1 jam ${WarnetKuLogic.rupiah(WarnetKuLogic.rentalPrice(kind, 60, state.settings))} · " +
                    "2 jam ${WarnetKuLogic.rupiah(WarnetKuLogic.rentalPrice(kind, 120, state.settings))}",
                color = Brand.Muted,
            )
            if (onAddUnit != null) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = onAddUnit) { Text("Tambah unit HP") }
            }
        }
        items(units.chunked(2)) { rowUnits ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rowUnits.forEach { unit ->
                    val session = state.sessions.firstOrNull {
                        it.status == "active" && it.kind == kind && it.unitName == unit
                    }
                    GlassCard(Modifier.weight(1f)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(unit, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            if (session == null) {
                                Text("Kosong", color = Brand.Lime)
                                Button(onClick = { onStart(unit) }) { Text("Mulai") }
                                if (onRemoveUnit != null && units.size > 1) {
                                    TextButton(onClick = { onRemoveUnit(unit) }) { Text("Hapus unit") }
                                }
                            } else {
                                Text("Terpakai · ${session.customer}", color = Brand.Amber)
                                Text(
                                    "Sisa ${formatRemaining(WarnetKuLogic.remainingMs(session, now))}",
                                    color = if (WarnetKuLogic.isExpired(session, now)) Brand.Coral else Brand.Lime,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    "${session.plannedMinutes} menit · ${WarnetKuLogic.rupiah(session.price)} · ${session.paymentMethod}",
                                    color = Brand.Muted,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { onExtend(session) }) { Text("+ Waktu") }
                                    Button(onClick = { onFinish(session) }) { Text("Selesai") }
                                }
                            }
                        }
                    }
                }
                if (rowUnits.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SessionCard(
    session: WarnetSession,
    now: Long,
    onExtend: ((WarnetSession) -> Unit)?,
    onFinish: ((WarnetSession) -> Unit)?,
) {
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("${session.unitName} · ${session.customer}", fontWeight = FontWeight.Bold)
            Text(
                "Sisa ${formatRemaining(WarnetKuLogic.remainingMs(session, now))} · " +
                    "${session.plannedMinutes} menit · ${WarnetKuLogic.rupiah(session.price)}",
                color = Brand.Muted,
            )
            if (onExtend != null && onFinish != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onExtend(session) }) { Text("Tambah waktu") }
                    Button(onClick = { onFinish(session) }) { Text("Selesai") }
                }
            }
        }
    }
}

@Composable
private fun VoucherSection(
    state: WarnetState,
    now: Long,
    onUpdate: (WarnetState) -> Unit,
    onSell: (WarnetVoucher) -> Unit,
) {
    val context = LocalContext.current
    var code by remember { mutableStateOf("") }
    var selectedDuration by remember { mutableStateOf(240) }
    var csv by remember { mutableStateOf("") }
    var generateCount by remember { mutableStateOf("10") }
    val presets = WarnetKuLogic.voucherPresets(state.settings)
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Kasir voucher Wi-Fi", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "4 jam ${WarnetKuLogic.rupiah(state.settings.voucherPrice4Hours)} · " +
                    "1 hari ${WarnetKuLogic.rupiah(state.settings.voucherPrice1Day)} · " +
                    "3 hari ${WarnetKuLogic.rupiah(state.settings.voucherPrice3Days)} · " +
                    "1 minggu ${WarnetKuLogic.rupiah(state.settings.voucherPrice7Days)}",
                color = Brand.Muted,
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricCard("Stok", WarnetKuLogic.voucherStock(state).toString(), Modifier.weight(1f))
                MetricCard(
                    "Terjual",
                    state.vouchers.count { it.status == "sold" || it.status == "used" }.toString(),
                    Modifier.weight(1f),
                )
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Tambah stok", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        presets.forEach { (duration, price) ->
                            FilterChip(
                                selected = selectedDuration == duration,
                                onClick = { selectedDuration = duration },
                                label = { Text("${WarnetKuLogic.voucherLabel(duration)} ${WarnetKuLogic.rupiah(price)}") },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = code, onValueChange = { code = it },
                        label = { Text("Kode voucher manual") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            val clean = code.trim()
                            if (clean.isBlank()) return@Button
                            if (state.vouchers.any { it.code.equals(clean, true) }) {
                                Toast.makeText(context, "Kode sudah ada", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            val price = presets.first { it.first == selectedDuration }.second
                            onUpdate(state.copy(vouchers = listOf(
                                WarnetVoucher(UUID.randomUUID().toString(), clean, selectedDuration, price)
                            ) + state.vouchers))
                            code = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Tambah kode") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = generateCount,
                            onValueChange = { generateCount = it.filter(Char::isDigit) },
                            label = { Text("Jumlah generate") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true, modifier = Modifier.weight(1f),
                        )
                        Button(onClick = {
                            val count = (generateCount.toIntOrNull() ?: 0).coerceIn(1, 500)
                            val price = presets.first { it.first == selectedDuration }.second
                            val existing = state.vouchers.map { it.code.lowercase() }.toSet()
                            val generated = mutableListOf<WarnetVoucher>()
                            while (generated.size < count) {
                                val candidate = "WK-" + UUID.randomUUID().toString()
                                    .replace("-", "").take(8).uppercase()
                                if (candidate.lowercase() !in existing &&
                                    generated.none { it.code == candidate }
                                ) {
                                    generated += WarnetVoucher(
                                        UUID.randomUUID().toString(), candidate,
                                        selectedDuration, price,
                                    )
                                }
                            }
                            onUpdate(state.copy(vouchers = generated + state.vouchers))
                        }) { Text("Generate") }
                    }
                    OutlinedTextField(
                        value = csv, onValueChange = { csv = it },
                        label = { Text("Impor CSV: kode,durasiMenit,harga") },
                        modifier = Modifier.fillMaxWidth(), minLines = 3,
                    )
                    OutlinedButton(
                        onClick = {
                            val imported = WarnetKuLogic.parseVoucherCsv(csv, state.settings)
                                .filter { candidate ->
                                    state.vouchers.none { it.code.equals(candidate.code, true) }
                                }
                            onUpdate(state.copy(vouchers = imported + state.vouchers))
                            Toast.makeText(
                                context, "${imported.size} voucher diimpor", Toast.LENGTH_SHORT
                            ).show()
                            csv = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Impor CSV") }
                }
            }
        }
        item { Text("Stok tersedia", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        val stock = state.vouchers.filter { it.status == "stock" }
        if (stock.isEmpty()) {
            item { Text("Stok kosong. Tambah manual, generate, atau impor CSV.", color = Brand.Muted) }
        } else {
            items(stock, key = { it.id }) { voucher ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(voucher.code, fontWeight = FontWeight.Bold, color = Brand.Lime)
                            Text(
                                "${WarnetKuLogic.voucherLabel(voucher.durationMinutes)} · ${WarnetKuLogic.rupiah(voucher.price)}",
                                color = Brand.Muted,
                            )
                        }
                        Button(onClick = { onSell(voucher) }) { Text("Jual") }
                        TextButton(onClick = {
                            onUpdate(state.copy(vouchers = state.vouchers - voucher))
                        }) { Text("Hapus") }
                    }
                }
            }
        }
        item { Text("Terjual / terpakai", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        val sold = state.vouchers.filter { it.status != "stock" }
        if (sold.isEmpty()) {
            item { Text("Belum ada voucher terjual.", color = Brand.Muted) }
        } else {
            items(sold, key = { it.id }) { voucher ->
                val expired = voucher.expiresAt in 1 until now
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            "${voucher.code} · ${if (voucher.status == "used") "Terpakai" else "Terjual"}",
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "${WarnetKuLogic.voucherLabel(voucher.durationMinutes)} · ${voucher.customer} · ${voucher.paymentMethod}",
                            color = Brand.Muted,
                        )
                        Text(
                            if (expired) "Masa berlaku habis ${formatDateTime(voucher.expiresAt)}"
                            else "Berlaku sampai ${formatDateTime(voucher.expiresAt)}",
                            color = if (expired) Brand.Coral else Brand.Lime,
                        )
                        if (voucher.status == "sold") {
                            OutlinedButton(onClick = {
                                val used = voucher.copy(
                                    status = "used", usedAt = System.currentTimeMillis()
                                )
                                onUpdate(state.copy(
                                    vouchers = state.vouchers.map {
                                        if (it.id == used.id) used else it
                                    }
                                ))
                            }) { Text("Tandai terpakai") }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun HistorySection(state: WarnetState) {
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Riwayat WarnetKu", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Pemasukan hari ini ${WarnetKuLogic.rupiah(CashBookLogic.totalToday(state, System.currentTimeMillis()))}",
                color = Brand.Lime,
            )
        }
        item { Text("Transaksi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        if (state.transactions.isEmpty()) {
            item { Text("Belum ada transaksi.", color = Brand.Muted) }
        } else {
            items(state.transactions.take(100), key = { it.id }) { transaction ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        CashBookLogic.displayItems(transaction).forEach { (name, price) ->
                            Row {
                                Text(name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                                Text(WarnetKuLogic.rupiah(price), color = Brand.Lime, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(
                            "Total ${WarnetKuLogic.rupiah(transaction.amount)} · ${transaction.category}",
                            color = Brand.Muted,
                        )
                        if (transaction.note.isNotBlank()) Text(transaction.note, color = Brand.Muted)
                        Text(
                            "${formatDateTime(transaction.at)} · ${transaction.method}",
                            color = Brand.Muted, style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
        item { Text("Sesi selesai", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        val done = state.sessions.filter { it.status == "done" }
        if (done.isEmpty()) {
            item { Text("Belum ada sesi selesai.", color = Brand.Muted) }
        } else {
            items(done.take(100), key = { it.id }) { session ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${session.unitName} · ${session.customer}", fontWeight = FontWeight.Bold)
                        Text(
                            "${session.plannedMinutes} menit · total ${WarnetKuLogic.rupiah(session.total)} · " +
                                "dibayar ${WarnetKuLogic.rupiah(session.paidAmount)} · ${session.paymentMethod}",
                            color = Brand.Muted,
                        )
                        Text(formatDateTime(session.endedAt), color = Brand.Muted)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SettingsSection(
    state: WarnetState,
    ops: WarnetOpsState,
    onOps: (WarnetOpsState) -> Unit,
    onUpdate: (WarnetState) -> Unit,
    onExportFile: () -> Unit,
    onImportFile: () -> Unit,
    onCopyBackup: () -> Unit,
) {
    val context = LocalContext.current
    var pcCount by remember(state.settings.pcCount) { mutableStateOf(state.settings.pcCount.toString()) }
    var pc1 by remember(state.settings.pcPrice1Hour) { mutableStateOf(state.settings.pcPrice1Hour.toString()) }
    var pc2 by remember(state.settings.pcPrice2Hours) { mutableStateOf(state.settings.pcPrice2Hours.toString()) }
    var phone1 by remember(state.settings.phonePrice1Hour) { mutableStateOf(state.settings.phonePrice1Hour.toString()) }
    var phone2 by remember(state.settings.phonePrice2Hours) { mutableStateOf(state.settings.phonePrice2Hours.toString()) }
    var voucher4 by remember(state.settings.voucherPrice4Hours) { mutableStateOf(state.settings.voucherPrice4Hours.toString()) }
    var voucher1 by remember(state.settings.voucherPrice1Day) { mutableStateOf(state.settings.voucherPrice1Day.toString()) }
    var voucher3 by remember(state.settings.voucherPrice3Days) { mutableStateOf(state.settings.voucherPrice3Days.toString()) }
    var voucher7 by remember(state.settings.voucherPrice7Days) { mutableStateOf(state.settings.voucherPrice7Days.toString()) }
    var importText by remember { mutableStateOf("") }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Pengaturan WarnetKu", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Preset awal: 7 PC, PC/HP 1 jam Rp3.000 dan 2 jam Rp5.000, voucher 4 jam Rp2.000, 1 hari Rp5.000, 3 hari Rp10.000, 1 minggu Rp18.000.",
                color = Brand.Muted,
            )
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField("Jumlah PC", pcCount) { pcCount = it }
                    NumberField("PC 1 jam", pc1) { pc1 = it }
                    NumberField("PC 2 jam", pc2) { pc2 = it }
                    NumberField("Sewa HP 1 jam", phone1) { phone1 = it }
                    NumberField("Sewa HP 2 jam", phone2) { phone2 = it }
                    NumberField("Voucher 4 jam", voucher4) { voucher4 = it }
                    NumberField("Voucher 1 hari", voucher1) { voucher1 = it }
                    NumberField("Voucher 3 hari", voucher3) { voucher3 = it }
                    NumberField("Voucher 1 minggu", voucher7) { voucher7 = it }
                    Button(
                        onClick = {
                            onUpdate(state.copy(settings = WarnetSettings(
                                pcCount = (pcCount.toIntOrNull() ?: 7).coerceIn(1, 100),
                                pcPrice1Hour = pc1.toIntOrNull() ?: 3_000,
                                pcPrice2Hours = pc2.toIntOrNull() ?: 5_000,
                                phonePrice1Hour = phone1.toIntOrNull() ?: 3_000,
                                phonePrice2Hours = phone2.toIntOrNull() ?: 5_000,
                                voucherPrice4Hours = voucher4.toIntOrNull() ?: 2_000,
                                voucherPrice1Day = voucher1.toIntOrNull() ?: 5_000,
                                voucherPrice3Days = voucher3.toIntOrNull() ?: 10_000,
                                voucherPrice7Days = voucher7.toIntOrNull() ?: 18_000,
                            )))
                            Toast.makeText(context, "Pengaturan WarnetKu disimpan", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Simpan harga dan jumlah PC") }
                    OutlinedButton(
                        onClick = { onUpdate(state.copy(settings = WarnetSettings())) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Reset preset Fikri") }
                }
            }
        }
        item { OpsSettingsCard(ops, onOps) }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Backup dan impor", fontWeight = FontWeight.Bold)
                    Text(
                        "Backup JSON WarnetKu juga ikut backup Ultimate Otozuku. Impor mendukung format modul ini dan format WarnetKu lama (pcs/packages/sessions/transactions). Sinkronisasi live belum terhubung.",
                        color = Brand.Muted,
                    )
                    Button(onClick = onExportFile, modifier = Modifier.fillMaxWidth()) {
                        Text("Ekspor backup JSON")
                    }
                    OutlinedButton(onClick = onCopyBackup, modifier = Modifier.fillMaxWidth()) {
                        Text("Salin backup JSON")
                    }
                    OutlinedButton(onClick = onImportFile, modifier = Modifier.fillMaxWidth()) {
                        Text("Impor file JSON")
                    }
                    OutlinedTextField(
                        value = importText, onValueChange = { importText = it },
                        label = { Text("Tempel JSON backup / WarnetKu lama") },
                        modifier = Modifier.fillMaxWidth(), minLines = 4,
                    )
                    Button(
                        onClick = {
                            runCatching { WarnetKuLogic.importJson(importText) }
                                .onSuccess {
                                    onUpdate(it)
                                    importText = ""
                                    Toast.makeText(context, "Data WarnetKu diimpor", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure {
                                    Toast.makeText(context, "Impor gagal: ${it.message}", Toast.LENGTH_LONG).show()
                                }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Impor dari teks") }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit)) },
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun sameDay(a: Long, b: Long): Boolean {
    val format = SimpleDateFormat("yyyyMMdd", Locale.US)
    return format.format(Date(a)) == format.format(Date(b))
}

internal fun formatDateTime(ms: Long): String =
    if (ms <= 0) "-" else SimpleDateFormat("dd MMM yyyy HH.mm", Locale("id", "ID")).format(Date(ms))

internal fun formatRemaining(ms: Long): String {
    val overtime = ms < 0
    val totalSeconds = kotlin.math.abs(ms) / 1_000
    val hours = totalSeconds / 3_600
    val minutes = (totalSeconds % 3_600) / 60
    val seconds = totalSeconds % 60
    val text = if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
    return if (overtime) "lewat $text" else text
}
