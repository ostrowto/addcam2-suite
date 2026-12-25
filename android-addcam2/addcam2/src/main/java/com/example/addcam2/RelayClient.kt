package com.example.addcam2

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.net.ssl.SSLSocketFactory

/**
 * Klient Internetowego Przekaźnika (WebSocket RFC 6455 ws:// lub wss://)
 * dla Opcji C (Sieć Komórkowa GSM / LTE / 5G przez Internet i CGNAT operatora).
 *
 * Format ramki binarnej w tunelu Relay:
 * [1 bajt typ: 0x01 = JPEG, 0x02 = TELEMETRIA JSON, 0x03 = KOMENDA JSON]
 * [1 bajt długości nazwy źródła N]
 * [N bajtów UTF-8 ID/IP kamery]
 * [reszta = ładunek (JPEG lub JSON)]
 */
class RelayBridgeClient(
    private val scope: CoroutineScope,
    private val relayUrlProvider: () -> String,
    private val roomProvider: () -> String,
    private val pinProvider: () -> String,
    private val role: String, // "hub" lub "cam"
    private val camKey: String,
    private val onStatusChanged: (connected: Boolean, info: String) -> Unit,
    private val onRemoteFrame: ((camKey: String, jpegBytes: ByteArray) -> Unit)? = null,
    private val onRemoteTelemetry: ((camKey: String, json: JSONObject) -> Unit)? = null,
    private val onRemoteCommand: ((cmd: String) -> Unit)? = null
) {
    companion object {
        private const val TAG = "RelayBridge"
        const val TYPE_JPEG: Byte = 0x01
        const val TYPE_TELEMETRY: Byte = 0x02
        const val TYPE_COMMAND: Byte = 0x03
    }

    private var job: Job? = null
    @Volatile private var activeSocket: Socket? = null
    @Volatile private var activeOut: OutputStream? = null
    @Volatile private var isConnected = false
    private val writeLock = Any()

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val rawUrl = relayUrlProvider().trim()
                if (rawUrl.isBlank()) {
                    onStatusChanged(false, "Brak adresu serwera Relay (lokalny tryb SIM/Hotspot)")
                    delay(4000)
                    continue
                }
                try {
                    connectOnce(rawUrl)
                } catch (e: Exception) {
                    Log.w(TAG, "Relay rozłączony: ${e.message}")
                } finally {
                    isConnected = false
                    activeOut = null
                    try { activeSocket?.close() } catch (_: Exception) {}
                    activeSocket = null
                    onStatusChanged(false, tr("Reconnecting to Relay...", "Verbindung zum Relay wird wiederhergestellt...", "Ponowne łączenie z Relay..."))
                }
                delay(3000)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        isConnected = false
        activeOut = null
        try { activeSocket?.close() } catch (_: Exception) {}
        activeSocket = null
    }

    fun sendFrame(jpegBytes: ByteArray) {
        if (!isConnected) return
        sendBinaryEnvelope(TYPE_JPEG, camKey, jpegBytes)
    }

    fun sendTelemetry(json: JSONObject) {
        if (!isConnected) return
        sendBinaryEnvelope(TYPE_TELEMETRY, camKey, json.toString().toByteArray(StandardCharsets.UTF_8))
    }

    fun sendCommand(targetCamKey: String, cmd: String) {
        if (!isConnected) return
        val obj = JSONObject().apply {
            put("target", targetCamKey)
            put("cmd", cmd)
        }
        sendBinaryEnvelope(TYPE_COMMAND, targetCamKey, obj.toString().toByteArray(StandardCharsets.UTF_8))
    }

    private fun sendBinaryEnvelope(type: Byte, sourceKey: String, payload: ByteArray) {
        val out = activeOut ?: return
        val keyBytes = sourceKey.toByteArray(StandardCharsets.UTF_8).take(120).toByteArray()
        val envelope = ByteArray(2 + keyBytes.size + payload.size)
        envelope[0] = type
        envelope[1] = keyBytes.size.toByte()
        System.arraycopy(keyBytes, 0, envelope, 2, keyBytes.size)
        System.arraycopy(payload, 0, envelope, 2 + keyBytes.size, payload.size)

        synchronized(writeLock) {
            try {
                writeWebSocketFrame(out, 0x82, envelope) // 0x82 = FIN + Binary Frame
            } catch (_: Exception) {
                isConnected = false
            }
        }
    }

    private suspend fun connectOnce(rawUrl: String) {
        val normalized = if (rawUrl.startsWith("ws://") || rawUrl.startsWith("wss://")) rawUrl else "wss://$rawUrl"
        val uri = URI(normalized)
        val isTls = uri.scheme.equals("wss", ignoreCase = true)
        val host = uri.host ?: throw IllegalArgumentException("Niepoprawny host Relay")
        val port = if (uri.port > 0) uri.port else if (isTls) 443 else 80
        val basePath = uri.rawPath.takeIf { !it.isNullOrBlank() } ?: "/"
        val room = roomProvider()
        val token = ClusterCrypto.computeAuthToken(pinProvider(), "RELAY:$room")
        val fullPath = "$basePath?role=$role&room=$room&cam=$camKey&token=${java.net.URLEncoder.encode(token, "UTF-8")}"

        onStatusChanged(false, tr("Connecting to Internet Relay ($host)...", "Verbindung zum Internet-Relay ($host)...", "Łączenie z Internet Relay ($host)..."))
        val sock: Socket = if (isTls) {
            SSLSocketFactory.getDefault().createSocket(host, port).apply {
                soTimeout = 15_000
                tcpNoDelay = true
            }
        } else {
            Socket().apply {
                connect(InetSocketAddress(host, port), 5_000)
                soTimeout = 15_000
                tcpNoDelay = true
            }
        }
        activeSocket = sock

        val keyRaw = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val wsKey = Base64.encodeToString(keyRaw, Base64.NO_WRAP)

        val out = sock.getOutputStream()
        val req = buildString {
            append("GET $fullPath HTTP/1.1\r\n")
            append("Host: $host:$port\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Key: $wsKey\r\n")
            append("Sec-WebSocket-Version: 13\r\n\r\n")
        }
        out.write(req.toByteArray(StandardCharsets.UTF_8))
        out.flush()

        val bis = BufferedInputStream(sock.getInputStream(), 64 * 1024)
        val statusLine = readHttpLine(bis)
        if (!statusLine.contains("101")) {
            throw IllegalStateException(tr("Relay rejected connection: $statusLine", "Relay hat Verbindung abgelehnt: $statusLine", "Relay odrzucił połączenie: $statusLine"))
        }
        while (true) {
            val h = readHttpLine(bis)
            if (h.isEmpty()) break
        }

        activeOut = out
        isConnected = true
        onStatusChanged(true, tr("🌍 Internet Relay connected ($room)", "🌍 Internet-Relay verbunden ($room)", "🌍 Internet Relay połączony ($room)"))

        val dis = DataInputStream(bis)
        while (isConnected) {
            val b0 = dis.readUnsignedByte()
            val b1 = dis.readUnsignedByte()
            val opcode = b0 and 0x0F
            val masked = (b1 and 0x80) != 0
            var len = (b1 and 0x7F).toLong()
            if (len == 126L) {
                len = dis.readUnsignedShort().toLong()
            } else if (len == 127L) {
                len = dis.readLong()
            }
            if (len < 0 || len > 4 * 1024 * 1024) break
            val maskKey = if (masked) ByteArray(4).also { dis.readFully(it) } else null
            val payload = ByteArray(len.toInt())
            dis.readFully(payload)
            if (maskKey != null) {
                for (i in payload.indices) {
                    payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
                }
            }
            when (opcode) {
                0x08 -> break // Close
                0x09 -> synchronized(writeLock) { writeWebSocketFrame(out, 0x8A, payload) } // Ping -> Pong
                0x02, 0x01 -> handleEnvelope(payload)
            }
        }
    }

    private fun handleEnvelope(data: ByteArray) {
        if (data.size < 3) return
        val type = data[0]
        val keyLen = data[1].toInt() and 0xFF
        if (2 + keyLen > data.size) return
        val sourceKey = String(data, 2, keyLen, StandardCharsets.UTF_8)
        val body = data.copyOfRange(2 + keyLen, data.size)
        when (type) {
            TYPE_JPEG -> onRemoteFrame?.invoke(sourceKey, body)
            TYPE_TELEMETRY -> {
                try {
                    onRemoteTelemetry?.invoke(sourceKey, JSONObject(String(body, StandardCharsets.UTF_8)))
                } catch (_: Exception) {}
            }
            TYPE_COMMAND -> {
                try {
                    val obj = JSONObject(String(body, StandardCharsets.UTF_8))
                    if (obj.optString("target") == camKey || obj.optString("target") == "*") {
                        onRemoteCommand?.invoke(obj.optString("cmd"))
                    }
                } catch (_: Exception) {}
            }
        }
    }

    private fun readHttpLine(input: InputStream): String {
        val baos = ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c == -1 || c == '\n'.code) break
            if (c != '\r'.code) baos.write(c)
        }
        return String(baos.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun writeWebSocketFrame(out: OutputStream, headerByte: Int, payload: ByteArray) {
        out.write(headerByte)
        val len = payload.size
        when {
            len <= 125 -> out.write(0x80 or len)
            len <= 65535 -> {
                out.write(0x80 or 126)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x80 or 127)
                for (shift in 56 downTo 0 step 8) {
                    out.write(((len.toLong() shr shift) and 0xFF).toInt())
                }
            }
        }
        val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
        out.write(mask)
        val maskedPayload = ByteArray(len)
        for (i in 0 until len) {
            maskedPayload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
        }
        out.write(maskedPayload)
        out.flush()
    }
}
