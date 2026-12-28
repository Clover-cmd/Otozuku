@file:OptIn(androidx.camera.core.ExperimentalGetImage::class)

package io.github.clovercmd.otozuku.warnetku

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import io.github.clovercmd.otozuku.ui.Brand
import io.github.clovercmd.otozuku.ui.GlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

@Composable
fun SmartBillingSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var connection by remember { mutableStateOf(SmartBillingStore.load(context)) }
    var snapshot by remember { mutableStateOf<SmartBillingSnapshot?>(null) }
    var status by remember {
        mutableStateOf(
            if (connection == null) "Belum terhubung"
            else "Terhubung ke ${connection?.bridgeName}, menyinkronkan..."
        )
    }
    var busy by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var manualHost by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("8765") }
    var manualCode by remember { mutableStateOf("") }
    val notified = remember { mutableSetOf<String>() }

    fun refresh(showError: Boolean = true) {
        val current = connection ?: return
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { SmartBillingClient.snapshot(current) }
            }
            result.onSuccess { next ->
                snapshot = next
                val updated = current.copy(lastSyncAt = System.currentTimeMillis())
                connection = updated
                SmartBillingStore.save(context, updated)
                status = when {
                    next.isSimulation -> "Terhubung ${next.transport} · mode simulasi"
                    next.isLive && next.schemaRecognized ->
                        "Terhubung ${next.transport} · Smart Billing live read-only"
                    next.isLive ->
                        "Terhubung ${next.transport} · database ditemukan, skema perlu diverifikasi"
                    else -> "Terhubung ${next.transport} · database belum terbaca"
                }
                next.pcs.filter { it.status == "active" }.forEach { pc ->
                    val key = SmartBillingLogic.notificationKey(pc)
                    if (pc.remainingSeconds in 1..300 && notified.add("soon:$key")) {
                        SmartBillingNotifications.show(
                            context, pc,
                            "${pc.name} hampir selesai",
                            "Sisa ${formatRemaining(pc.remainingSeconds * 1000)} · ${pc.packageName}",
                        )
                    }
                    if (pc.remainingSeconds <= 0 && pc.endsAt.isNotBlank() &&
                        notified.add("done:$key")
                    ) {
                        SmartBillingNotifications.show(
                            context, pc,
                            "${pc.name} selesai",
                            "Billing Smart Billing sudah habis.",
                        )
                    }
                }
            }.onFailure { firstError ->
                // IP counter may have changed; rediscover the paired bridge on LAN.
                val discovered = withContext(Dispatchers.IO) {
                    runCatching { SmartBillingClient.discover(current.bridgeId) }.getOrNull()
                }
                if (discovered != null &&
                    (discovered.first != current.host || discovered.second != current.port)
                ) {
                    val moved = current.copy(host = discovered.first, port = discovered.second)
                    connection = moved
                    SmartBillingStore.save(context, moved)
                    status = "Bridge ditemukan lagi di ${moved.host}:${moved.port}, menyambung ulang..."
                    refresh(showError)
                } else if (showError) {
                    status = SmartBillingLogic.friendlyError(firstError)
                }
            }
        }
    }

    fun pair(pairing: SmartBillingPairing) {
        if (busy) return
        busy = true
        status = "Menyambungkan ke ${pairing.bridgeName}..."
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    SmartBillingClient.pair(pairing, Build.MODEL ?: "HP Operator")
                }
            }.onSuccess { paired ->
                connection = paired
                SmartBillingStore.save(context, paired)
                scanning = false
                Toast.makeText(context, "Smart Billing terhubung", Toast.LENGTH_SHORT).show()
                refresh()
            }.onFailure {
                status = SmartBillingLogic.friendlyError(it)
            }
            busy = false
        }
    }

    LaunchedEffect(connection?.bridgeId, connection?.host, connection?.port) {
        if (connection != null) {
            while (true) {
                refresh(showError = snapshot == null)
                delay(3_000)
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "Sambungkan Smart Billing",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "Jalankan WarnetKuBridge.exe di PC counter, klik Mulai, lalu scan QR. " +
                    "Koneksi ini read-only: Otozuku membaca status PC, tidak mengubah billing.",
                color = Brand.Muted,
            )
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(status, color = Brand.Lime, fontWeight = FontWeight.Bold)
                    connection?.let {
                        Text(
                            "${it.bridgeName} · ${it.host}:${it.port}" +
                                if (it.lastSyncAt > 0) " · sinkron terakhir ${formatDateTime(it.lastSyncAt)}" else "",
                            color = Brand.Muted,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { scanning = true }, enabled = !busy) {
                            Text(if (connection == null) "Scan QR" else "Pairing ulang")
                        }
                        if (connection != null) {
                            OutlinedButton(onClick = { refresh() }, enabled = !busy) {
                                Text("Sinkronkan")
                            }
                            TextButton(onClick = {
                                connection = null
                                snapshot = null
                                SmartBillingStore.clear(context)
                                status = "Belum terhubung"
                            }) { Text("Lupakan") }
                        }
                    }
                    Text("Atau masukkan manual", fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = manualHost,
                        onValueChange = { manualHost = it.trim() },
                        label = { Text("IP PC counter, contoh 192.168.1.10") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = manualPort,
                        onValueChange = { manualPort = it.filter(Char::isDigit).take(5) },
                        label = { Text("Port bridge") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = {
                            val parsed = parseManualHost(manualHost, manualPort)
                            if (parsed == null) {
                                status = "Isi IP PC counter yang benar, contoh 22.22.22.252 atau 192.168.1.10."
                            } else {
                                busy = true
                                status = "Menguji koneksi ke ${parsed.first}:${parsed.second}..."
                                scope.launch {
                                    status = runCatching {
                                        withContext(Dispatchers.IO) {
                                            SmartBillingClient.testConnection(parsed.first, parsed.second)
                                        }
                                    }.getOrElse { SmartBillingLogic.friendlyError(it) }
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Tes koneksi") }
                    OutlinedTextField(
                        value = manualCode,
                        onValueChange = { manualCode = it.filter(Char::isDigit).take(6) },
                        label = { Text("Kode pairing 6 digit") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = {
                            val parsed = parseManualHost(manualHost, manualPort)
                            if (parsed == null || manualCode.length != 6) {
                                status = "Isi IP PC counter dan kode pairing 6 digit dari bridge."
                            } else {
                                pair(
                                    SmartBillingPairing(
                                        host = parsed.first,
                                        hosts = listOf(parsed.first),
                                        port = parsed.second,
                                        code = manualCode,
                                        bridgeId = "",
                                        bridgeName = "WarnetKu Bridge",
                                    )
                                )
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Sambungkan manual") }
                }
            }
        }

        snapshot?.let { snap ->
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            when {
                                snap.isSimulation -> "Data simulasi bridge"
                                snap.isLive -> "Data Smart Billing live"
                                else -> "Diagnostik bridge"
                            },
                            fontWeight = FontWeight.Bold,
                            color = if (snap.isSimulation) Brand.Amber else Brand.Lime,
                        )
                        Text(
                            "${snap.databaseStatus} · bridge v${snap.bridgeVersion} · read-only",
                            color = Brand.Muted,
                        )
                        if (snap.diagnostic.isNotBlank()) Text(snap.diagnostic, color = Brand.Muted)
                        Text(
                            "PC aktif ${snap.activeSessions}/${snap.pcs.size} · " +
                                "transaksi hari ini ${snap.transactionsToday} · " +
                                "pendapatan Smart Billing ${WarnetKuLogic.rupiah(snap.revenueToday.toInt())}",
                            color = Brand.Lime,
                        )
                        Text(
                            "Pendapatan ini terpisah dari transaksi manual WarnetKu agar tidak dobel.",
                            color = Brand.Muted,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            items(snap.pcs.chunked(2)) { rowPcs ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rowPcs.forEach { pc ->
                        GlassCard(Modifier.weight(1f)) {
                            Column(
                                Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(pc.name, fontWeight = FontWeight.Bold)
                                Text(
                                    when (pc.status) {
                                        "active" -> "Terpakai"
                                        "free" -> "Kosong"
                                        "offline" -> "Offline"
                                        else -> "Status belum diketahui"
                                    },
                                    color = when (pc.status) {
                                        "active" -> Brand.Amber
                                        "free" -> Brand.Lime
                                        else -> Brand.Muted
                                    },
                                )
                                if (pc.ip.isNotBlank()) Text(pc.ip, color = Brand.Muted)
                                if (pc.packageName.isNotBlank()) Text(pc.packageName, color = Brand.Muted)
                                if (pc.status == "active") {
                                    Text(
                                        "Sisa ${formatRemaining(pc.remainingSeconds * 1000)}",
                                        color = if (pc.remainingSeconds <= 300) Brand.Coral else Brand.Lime,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (pc.amount > 0) {
                                        Text(WarnetKuLogic.rupiah(pc.amount.toInt()), color = Brand.Muted)
                                    }
                                }
                            }
                        }
                    }
                    if (rowPcs.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        } ?: item {
            Text(
                "Setelah terhubung, PC 1–7 dari Smart Billing tampil di sini. " +
                    "Sewa HP dan voucher Wi-Fi tetap dikelola manual di tab WarnetKu.",
                color = Brand.Muted,
            )
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (scanning) {
        QrScannerDialog(
            onDismiss = { scanning = false },
            onScanned = { raw ->
                val pairing = SmartBillingLogic.parseQr(raw)
                if (pairing == null) {
                    status = "QR terbaca, tetapi bukan QR pairing WarnetKu Bridge. Arahkan ke QR di layar bridge PC counter."
                    scanning = false
                } else {
                    status = "QR terbaca. Mencoba ${pairing.hosts.size} alamat bridge otomatis..."
                    pair(pairing)
                }
            },
        )
    }
}

@android.annotation.SuppressLint("UnsafeOptInUsageError")
@Composable
private fun QrScannerDialog(onDismiss: () -> Unit, onScanned: (String) -> Unit) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }
    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Scan QR WarnetKu Bridge") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Arahkan kamera ke QR di PC counter.", color = Brand.Muted)
                if (hasPermission) {
                    QrCameraPreview(onScanned)
                } else {
                    Text("Izin kamera diperlukan untuk scan QR, atau gunakan input manual.")
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text("Izinkan kamera")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@androidx.camera.core.ExperimentalGetImage
@Composable
private fun QrCameraPreview(onScanned: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    var delivered by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }
    AndroidView(
        factory = { ctx ->
            PreviewView(ctx).also { previewView ->
                val providerFuture = ProcessCameraProvider.getInstance(ctx)
                providerFuture.addListener({
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val scanner = BarcodeScanning.getClient()
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(executor) { imageProxy ->
                        processQrImage(imageProxy, scanner) { raw ->
                            if (!delivered) {
                                delivered = true
                                previewView.post { onScanned(raw) }
                            }
                        }
                    }
                    runCatching {
                        provider.unbindAll()
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis,
                        )
                    }
                }, ContextCompat.getMainExecutor(ctx))
            }
        },
        modifier = Modifier.fillMaxWidth().height(340.dp),
    )
}

@androidx.camera.core.ExperimentalGetImage
private fun processQrImage(
    imageProxy: ImageProxy,
    scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    onScanned: (String) -> Unit,
) {
    val mediaImage = imageProxy.image
    if (mediaImage == null) {
        imageProxy.close()
        return
    }
    val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
    scanner.process(image)
        .addOnSuccessListener { barcodes ->
            barcodes.firstOrNull { it.format == Barcode.FORMAT_QR_CODE }
                ?.rawValue
                ?.let(onScanned)
        }
        .addOnCompleteListener { imageProxy.close() }
}

private fun parseManualHost(rawHost: String, rawPort: String): Pair<String, Int>? {
    var host = rawHost.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
    var port = rawPort.toIntOrNull() ?: 8765
    if (":" in host) {
        val pieces = host.split(":", limit = 2)
        host = pieces[0].trim()
        port = pieces[1].trim().toIntOrNull() ?: return null
    }
    if (host.isBlank() || host.any { it.isWhitespace() } || port !in 1..65535) return null
    return host to port
}

object SmartBillingNotifications {
    private const val CHANNEL = "warnetku_smart_billing"

    fun show(context: Context, pc: SmartBillingPc, title: String, body: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Smart Billing WarnetKu", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        manager.notify(7000 + pc.id.hashCode().mod(1000), notification)
    }
}
