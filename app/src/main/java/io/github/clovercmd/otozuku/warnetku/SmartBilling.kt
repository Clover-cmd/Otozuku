package io.github.clovercmd.otozuku.warnetku

import android.content.Context
import java.net.URLDecoder
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

data class SmartBillingPairing(
    val host: String,
    val hosts: List<String> = listOf(host),
    val port: Int,
    val code: String,
    val bridgeId: String,
    val bridgeName: String,
    val relayUrl: String = "",
    val relayKey: String = "",
)

data class SmartBillingConnection(
    val host: String,
    val port: Int,
    val bridgeId: String,
    val bridgeName: String,
    val token: String,
    val lastSyncAt: Long = 0L,
    val relayUrl: String = "",
    val relayKey: String = "",
)

data class SmartBillingPc(
    val id: String,
    val name: String,
    val ip: String = "",
    val status: String = "unknown",
    val packageName: String = "",
    val startedAt: String = "",
    val endsAt: String = "",
    val remainingSeconds: Long = 0L,
    val amount: Long = 0L,
)

data class SmartBillingHealth(
    val pcId: String,
    val name: String,
    val online: Boolean,
    val temperatureC: Double = -1.0,
    val ramPercent: Int = -1,
    val storageFreeGb: Double = -1.0,
    val deviceNote: String = "",
    val uptimeHours: Double = -1.0,
    val lastSeen: String = "",
)

data class SmartBillingSnapshot(
    val bridgeVersion: String,
    val bridgeId: String,
    val bridgeName: String,
    val source: String,
    val smartBillingFound: Boolean,
    val databaseStatus: String,
    val schemaRecognized: Boolean,
    val diagnostic: String,
    val pcs: List<SmartBillingPc>,
    val activeSessions: Int,
    val transactionsToday: Int,
    val revenueToday: Long,
    val timestamp: String,
    val readOnly: Boolean,
    val transport: String = "LAN",
    val commandsEnabled: Boolean = false,
    val health: List<SmartBillingHealth> = emptyList(),
    val internet: InternetStatus? = null,
) {
    val isSimulation: Boolean get() = source == "simulation"
    val isLive: Boolean get() = source == "smart_billing"
}

object SmartBillingLogic {
    fun parseQr(raw: String): SmartBillingPairing? {
        val value = raw.trim()
        val prefix = "warnetku://pair?"
        if (!value.startsWith(prefix)) return null
        val params = value.removePrefix(prefix).split("&").mapNotNull { part ->
            val pieces = part.split("=", limit = 2)
            if (pieces.size != 2) null else {
                URLDecoder.decode(pieces[0], "UTF-8") to
                    URLDecoder.decode(pieces[1], "UTF-8")
            }
        }.toMap()
        val hosts = (params["hosts"].orEmpty().split(",") + params["host"].orEmpty())
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val host = hosts.firstOrNull().orEmpty()
        val code = params["code"]?.trim().orEmpty()
        val port = params["port"]?.toIntOrNull() ?: 8765
        if (host.isBlank() || code.length != 6 || !code.all(Char::isDigit) || port !in 1..65535) {
            return null
        }
        return SmartBillingPairing(
            host = host,
            hosts = hosts,
            port = port,
            code = code,
            bridgeId = params["bridge"].orEmpty(),
            bridgeName = params["name"].orEmpty().ifBlank { "WarnetKu Bridge" },
            relayUrl = params["relay"].orEmpty(),
            relayKey = params["relayKey"].orEmpty(),
        )
    }

    fun parseSnapshot(json: String, transport: String = "LAN"): SmartBillingSnapshot {
        val root = JSONObject(json)
        val pcArray = root.optJSONArray("pcs")
        val pcs = buildList {
            if (pcArray != null) {
                for (i in 0 until pcArray.length()) {
                    val pc = pcArray.optJSONObject(i) ?: continue
                    add(
                        SmartBillingPc(
                            id = pc.optString("id", (i + 1).toString()),
                            name = pc.optString("name", "PC ${i + 1}"),
                            ip = pc.optString("ip"),
                            status = pc.optString("status", "unknown"),
                            packageName = pc.optString("packageName"),
                            startedAt = pc.optString("startedAt"),
                            endsAt = pc.optString("endsAt"),
                            remainingSeconds = pc.optLong("remainingSeconds"),
                            amount = pc.optLong("amount"),
                        )
                    )
                }
            }
        }
        return SmartBillingSnapshot(
            bridgeVersion = root.optString("bridgeVersion"),
            bridgeId = root.optString("bridgeId"),
            bridgeName = root.optString("bridgeName", "WarnetKu Bridge"),
            source = root.optString("source", "diagnostic"),
            smartBillingFound = root.optBoolean("smartBillingFound"),
            databaseStatus = root.optString("databaseStatus"),
            schemaRecognized = root.optBoolean("schemaRecognized"),
            diagnostic = root.optString("diagnostic"),
            pcs = pcs,
            activeSessions = root.optInt("activeSessions", pcs.count { it.status == "active" }),
            transactionsToday = root.optInt("transactionsToday"),
            revenueToday = root.optLong("revenueToday"),
            timestamp = root.optString("timestamp"),
            readOnly = root.optBoolean("readOnly", true),
            transport = transport,
            commandsEnabled = root.optBoolean("commandsEnabled"),
            health = root.optJSONArray("health")?.let { array ->
                List(array.length()) { i ->
                    val h = array.optJSONObject(i) ?: JSONObject()
                    SmartBillingHealth(
                        pcId = h.optString("pcId"), name = h.optString("name"),
                        online = h.optBoolean("online"),
                        temperatureC = h.optDouble("temperatureC", -1.0),
                        ramPercent = h.optInt("ramPercent", -1),
                        storageFreeGb = h.optDouble("storageFreeGb", -1.0),
                        deviceNote = h.optString("deviceNote"),
                        uptimeHours = h.optDouble("uptimeHours", -1.0),
                        lastSeen = h.optString("lastSeen"),
                    )
                }
            }.orEmpty(),
            internet = root.optJSONObject("internet")?.let { net ->
                InternetStatus(
                    status = net.optString("status", "unknown"),
                    pingMs = net.optDouble("pingMs"),
                    jitterMs = net.optDouble("jitterMs"),
                    dnsOk = net.optBoolean("dnsOk"),
                    downloadMbps = net.optDouble("downloadMbps"),
                    uploadMbps = net.optDouble("uploadMbps"),
                    checkedAt = net.optString("checkedAt"),
                    detail = net.optString("detail"),
                    method = net.optString("method"),
                    history = net.optJSONArray("history")?.let { array ->
                        List(array.length()) { i ->
                            val h = array.optJSONObject(i) ?: JSONObject()
                            InternetProbe(
                                h.optString("at"), h.optString("status"),
                                h.optDouble("pingMs"), h.optDouble("downloadMbps"),
                                h.optDouble("uploadMbps"),
                            )
                        }
                    }.orEmpty(),
                )
            },
        )
    }

    fun friendlyError(error: Throwable): String {
        val message = error.message.orEmpty()
        val lower = message.lowercase()
        return when {
            "kode pairing" in lower ->
                "QR terbaca dan bridge terjangkau, tetapi kode pairing salah/kedaluwarsa. Klik Berhenti lalu Mulai di bridge, kemudian scan QR terbaru."
            "403" in message || "jaringan lokal" in lower ->
                "Bridge menolak HP ini karena beda subnet/jaringan. Sambungkan HP ke Wi-Fi/LAN operator yang sama dengan PC counter, bukan Wi-Fi pelanggan terisolasi."
            "401" in message || "token" in lower ->
                "Token ditolak. Pairing ulang dengan QR terbaru dari bridge."
            "503" in message || "belum dimulai" in lower ->
                "Bridge ditemukan, tetapi belum dimulai. Klik Mulai di PC counter, lalu scan lagi."
            "timeout" in lower || "timed out" in lower ->
                "Bridge tidak merespons di semua alamat QR. Periksa HP dan PC counter satu Wi-Fi/LAN, lalu klik Izin Windows Firewall di bridge dan scan lagi."
            "refused" in lower ->
                "Koneksi ditolak. Pastikan WarnetKu Bridge berjalan, tombol Mulai sudah diklik, dan izin Windows Firewall diberikan."
            "unreachable" in lower || "no route" in lower || "failed to connect" in lower ->
                "PC counter tidak terjangkau. HP kemungkinan memakai Wi-Fi pelanggan yang terpisah dari jaringan counter; pindah ke LAN operator yang sama."
            else -> message.ifBlank { "Koneksi Smart Billing gagal." }
        }
    }

    fun notificationKey(pc: SmartBillingPc): String =
        "${pc.id}|${pc.endsAt}|${pc.status}"
}

object SmartBillingStore {
    private const val PREFS = "otozuku_smart_billing"
    private const val KEY = "connection_json"
    private const val KEY_ALIAS = "otozuku_smart_billing_token"

    fun load(context: Context): SmartBillingConnection? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            SmartBillingConnection(
                host = json.getString("host"),
                port = json.optInt("port", 8765),
                bridgeId = json.optString("bridgeId"),
                bridgeName = json.optString("bridgeName", "WarnetKu Bridge"),
                token = decrypt(json.getString("token")),
                lastSyncAt = json.optLong("lastSyncAt"),
                relayUrl = json.optString("relayUrl"),
                relayKey = json.optString("relayKey"),
            )
        }.getOrNull()
    }

    fun save(context: Context, connection: SmartBillingConnection) {
        val json = JSONObject()
            .put("host", connection.host)
            .put("port", connection.port)
            .put("bridgeId", connection.bridgeId)
            .put("bridgeName", connection.bridgeName)
            .put("token", encrypt(connection.token))
            .put("lastSyncAt", connection.lastSyncAt)
            .put("relayUrl", connection.relayUrl)
            .put("relayKey", connection.relayKey)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, json.toString()).apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    private fun encrypt(plain: String): String {
        // AndroidKeyStore keys cannot be exported, so encrypt directly with the
        // KeyStore key instead of converting it to SecretKeySpec.
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                android.security.keystore.KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generator.generateKey()
        }
        val key = (keyStore.getEntry(KEY_ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val parts = encoded.split(":", limit = 2)
        require(parts.size == 2) { "token tersimpan rusak" }
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = (keyStore.getEntry(KEY_ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, key,
            GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)),
        )
        return String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }
}

object SmartBillingClient {
    fun testConnection(host: String, port: Int): String {
        val response = request("http://$host:$port/api/health")
        val json = JSONObject(response)
        return if (json.optBoolean("running")) {
            "Bridge terjangkau di $host:$port dan sudah dimulai. Masukkan kode pairing lalu sambungkan."
        } else {
            "Bridge terjangkau di $host:$port, tetapi belum dimulai. Klik Mulai di PC counter."
        }
    }

    fun pair(pairing: SmartBillingPairing, deviceName: String): SmartBillingConnection {
        val body = JSONObject()
            .put("code", pairing.code)
            .put("deviceName", deviceName)
            .toString()
        var lastError: Throwable? = null
        // Scan-to-connect: try every address embedded in the QR automatically.
        for (host in pairing.hosts.ifEmpty { listOf(pairing.host) }) {
            try {
                val response = request(
                    "http://$host:${pairing.port}/api/pair",
                    method = "POST",
                    body = body,
                )
                val json = JSONObject(response)
                return SmartBillingConnection(
                    host = host,
                    port = pairing.port,
                    bridgeId = json.optString("bridgeId", pairing.bridgeId),
                    bridgeName = json.optString("bridgeName", pairing.bridgeName),
                    token = json.getString("token"),
                    lastSyncAt = System.currentTimeMillis(),
                    relayUrl = json.optString("relayUrl").ifBlank { pairing.relayUrl },
                    relayKey = json.optString("relayKey").ifBlank { pairing.relayKey },
                )
            } catch (error: Throwable) {
                lastError = error
                val msg = error.message.orEmpty().lowercase()
                // Bridge was reached: code/running errors will not be fixed by
                // trying another address of the same bridge.
                if ("kode pairing" in msg || "belum dimulai" in msg || "429" in msg) throw error
            }
        }
        throw lastError ?: IllegalStateException("Bridge tidak terjangkau di semua alamat QR.")
    }

    fun snapshot(connection: SmartBillingConnection): SmartBillingSnapshot {
        return try {
            val response = request(
                "http://${connection.host}:${connection.port}/api/snapshot",
                token = connection.token,
            )
            SmartBillingLogic.parseSnapshot(response, transport = "LAN")
        } catch (lanError: Throwable) {
            if (connection.relayUrl.isBlank() || connection.relayKey.isBlank()) throw lanError
            relaySnapshot(connection)
        }
    }

    fun relaySnapshot(connection: SmartBillingConnection): SmartBillingSnapshot {
        val body = JSONObject()
            .put("p_bridge_id", connection.bridgeId)
            .put("p_token", connection.token)
            .toString()
        val response = request(
            connection.relayUrl.trimEnd('/') + "/rest/v1/rpc/warnetku_relay_fetch",
            method = "POST",
            body = body,
            relayKey = connection.relayKey,
        )
        val root = JSONObject(response)
        val snapshot = root.optJSONObject("snapshot")
            ?: error("Bridge offline: relay belum menerima snapshot dari PC counter.")
        return SmartBillingLogic.parseSnapshot(snapshot.toString(), transport = "internet/relay")
    }

    /**
     * Perintah kontrol PC. Bridge menolak (423) bila koneksi/skema live belum
     * terverifikasi; mode simulasi menerapkan ke data simulasi saja.
     */
    fun command(
        connection: SmartBillingConnection,
        command: PcCommand,
        pcName: String,
        minutes: Int = 0,
        targetPc: String = "",
        customer: String = "",
    ): String {
        val body = JSONObject()
            .put("command", command.name.lowercase())
            .put("pc", pcName).put("minutes", minutes)
            .put("targetPc", targetPc).put("customer", customer)
            .toString()
        val response = request(
            "http://${connection.host}:${connection.port}/api/command",
            method = "POST", body = body, token = connection.token,
        )
        return JSONObject(response).optString("message", "Perintah diterima Bridge.")
    }

    fun discover(expectedBridgeId: String): Pair<String, Int>? {
        DatagramSocket().use { socket ->
            socket.broadcast = true
            socket.soTimeout = 1800
            val payload = "WARNETKU_DISCOVER_V1".toByteArray()
            val packet = DatagramPacket(
                payload, payload.size,
                InetAddress.getByName("255.255.255.255"), 8766,
            )
            socket.send(packet)
            val deadline = System.currentTimeMillis() + 1800
            while (System.currentTimeMillis() < deadline) {
                val buffer = ByteArray(1024)
                val response = DatagramPacket(buffer, buffer.size)
                runCatching { socket.receive(response) }.getOrElse { return null }
                val json = runCatching {
                    JSONObject(String(response.data, 0, response.length, Charsets.UTF_8))
                }.getOrNull() ?: continue
                if (json.optString("type") != "warnetku-bridge") continue
                if (expectedBridgeId.isNotBlank() &&
                    json.optString("bridgeId") != expectedBridgeId
                ) continue
                return json.optString("host", response.address.hostAddress) to
                    json.optInt("port", 8765)
            }
        }
        return null
    }

    private fun request(
        url: String,
        method: String = "GET",
        body: String? = null,
        token: String? = null,
        relayKey: String? = null,
    ): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 3500
        connection.readTimeout = 5000
        connection.setRequestProperty("Accept", "application/json")
        if (!token.isNullOrBlank()) {
            connection.setRequestProperty("Authorization", "Bearer $token")
        }
        if (!relayKey.isNullOrBlank()) {
            connection.setRequestProperty("apikey", relayKey)
            connection.setRequestProperty("Authorization", "Bearer $relayKey")
        }
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.use {
            BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
        }.orEmpty()
        connection.disconnect()
        if (code !in 200..299) {
            val detail = runCatching { JSONObject(text).optString("error") }.getOrNull()
            error("HTTP $code ${detail.orEmpty()}".trim())
        }
        return text
    }
}
