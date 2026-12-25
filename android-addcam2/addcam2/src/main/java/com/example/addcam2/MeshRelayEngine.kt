package com.example.addcam2

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Stan łączności danego telefonu w łańcuchu Mesh (1..9).
 */
data class ChainNodeStatus(
    val roleLabel: String = "Szukanie...",
    val canReachHubDirect: Boolean = false,
    val isRelayingViaPeer: Boolean = false,
    val hopLevel: Int = 0, // 0 = brak trasy, 1 = bezpośrednio do HUBA, 2..9 = przez przekaźnik
    val parentLabel: String = "",
    val hubPingMs: Int = -1,
    val wifiRssiDbm: Int = -99,
    val txFps: Int = 0,
    val forwardingCount: Int = 0,
    val p2pRelaySsid: String = "",
    val p2pRelayPass: String = "",
    val warningMessage: String? = null
)

/**
 * Silnik Wieloskokowego Przekazywania Mesh (Multi-Hop Relay do 9+ kamer: A <-> B <-> C ... <-> I).
 *
 * Jak działa:
 * 1. Każdy telefon rozgłasza beacon ADDCAM_BEACON_V2 z informacją czy widzi HUBA, z jakim skokiem (hopLevel),
 *    jakim opóźnieniem (ping) i czy wystawia lokalną grupę Wi-Fi Direct (P2P GO).
 * 2. Jeśli telefon widzi HUBA bezpośrednio -> raportuje hopLevel = 1 (bezpośredni strumień + przyjmuje
 *    strumienie od kamer położonych dalej na porcie RELAY = 59204).
 * 3. Jeśli telefon straci bezpośredni zasięg do HUBA (np. 90m / 180m dalej), automatycznie szuka
 *    najbliższego telefonu-kamery ze statusem canReachHub == true i najniższym hopLevel, po czym
 *    przekazuje swoje klatki JPEG i telemetrię przez jego port 59204 w górę łańcucha aż do HUBA!
 */
class MeshRelayEngine(
    private val context: Context,
    private val scope: CoroutineScope,
    private val isHub: Boolean,
    private val localIpProvider: () -> String,
    private val deviceNameProvider: () -> String,
    private val fpsProvider: () -> Int,
    private val batteryProvider: () -> Pair<Int, Boolean>,
    private val latestJpegProvider: () -> ByteArray?,
    private val rssiProvider: () -> Int,
    private val onPeerTableUpdated: (List<MeshNodeInfo>) -> Unit,
    private val onChainStatusChanged: ((ChainNodeStatus) -> Unit)? = null,
    private val onRelayedFrameReceived: ((camKey: String, camName: String, hopLevel: Int, routeChain: String, battery: Int, charging: Boolean, fps: Int, jpeg: ByteArray) -> Unit)? = null
) {
    companion object {
        private const val TAG = "MeshRelayEngine"
        const val PORT_MESH_RELAY = 59204
        const val MAX_CHAIN_HOPS = 9

        // Ramka tunelowa na porcie 59204
        const val PKT_FRAME: Byte = 0x10
        const val PKT_TELEMETRY: Byte = 0x11
    }

    private val peerMap = ConcurrentHashMap<String, MeshNodeInfo>()
    private val upstreamSendLock = Any()
    private val upstreamOutRef = AtomicReference<DataOutputStream?>(null)
    private val relayServerRef = AtomicReference<ServerSocket?>(null)
    private val udpSocketRef = AtomicReference<DatagramSocket?>(null)

    private var relayJob: Job? = null
    private var beaconRxJob: Job? = null
    private var beaconTxJob: Job? = null
    private var upstreamClientJob: Job? = null
    private var p2pManager: WifiP2pManager? = null
    private var p2pChannel: WifiP2pManager.Channel? = null

    @Volatile private var hubIpKnown: String = ""
    @Volatile private var currentHopLevel: Int = if (isHub) 0 else 0
    @Volatile private var currentParentIp: String = ""
    @Volatile private var currentHubPingMs: Int = -1
    @Volatile private var forwardingClientsCount: Int = 0
    @Volatile private var p2pSsid: String = ""
    @Volatile private var p2pPass: String = ""
    @Volatile private var isRunning = false

    fun setKnownHubIp(ip: String) {
        if (ip.isNotBlank() && ip != "127.0.0.1" && ip != "Wyszukiwanie...") {
            hubIpKnown = ip.trim()
        }
    }

    fun getCurrentHopLevel(): Int = currentHopLevel
    fun getParentIp(): String = currentParentIp

    fun start() {
        if (isRunning) return
        isRunning = true

        // 1. Serwer przekaźnika TCP 59204 (działa na HUBIE oraz na każdej Kamerze-Przekaźniku!)
        relayJob = scope.launch(Dispatchers.IO) {
            var server: ServerSocket? = null
            try {
                server = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(PORT_MESH_RELAY))
                }
                relayServerRef.set(server)
                while (isActive && isRunning) {
                    val client = server.accept()
                    client.tcpNoDelay = true
                    launch { handleDownstreamRelayClient(client) }
                }
            } catch (e: Exception) {
                if (isRunning) Log.w(TAG, "Serwer relay 59204: ${e.message}")
            } finally {
                try { server?.close() } catch (_: Exception) {}
                relayServerRef.compareAndSet(server, null)
            }
        }

        // 2. Odbiorca Beaconów v2 (UDP 59202) — buduje mapę widocznych urządzeń w łańcuchu
        beaconRxJob = scope.launch(Dispatchers.IO) {
            var dSock: DatagramSocket? = null
            try {
                dSock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(MeshNetworkManager.MESH_BROADCAST_PORT))
                }
                udpSocketRef.set(dSock)
                val buf = ByteArray(2048)
                val packet = DatagramPacket(buf, buf.size)
                while (isActive && isRunning) {
                    dSock.receive(packet)
                    val msg = String(packet.data, 0, packet.length, StandardCharsets.UTF_8).trim()
                    val myIp = localIpProvider()
                    if (msg.startsWith("ADDCAM_BEACON_V2:")) {
                        parseBeaconV2(msg.substringAfter("ADDCAM_BEACON_V2:"), myIp)
                    } else if (msg.startsWith("ADDCAM_BEACON:")) {
                        val ip = msg.substringAfter("ADDCAM_BEACON:").trim()
                        if (ip.isNotBlank() && ip != myIp) {
                            val existing = peerMap[ip]
                            peerMap[ip] = (existing ?: MeshNodeInfo(
                                nodeId = peerMap.size + 2,
                                deviceName = "Kamera $ip",
                                ipAddress = ip
                            )).copy(lastSeenMs = System.currentTimeMillis())
                            notifyPeerUpdate()
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { dSock?.close() } catch (_: Exception) {}
                udpSocketRef.compareAndSet(dSock, null)
            }
        }

        // 3. Nadawca Beaconów v2 (UDP 59202) + monitoring Ping/RSSI i automatyczny wybór rodzica Relay
        beaconTxJob = scope.launch(Dispatchers.IO) {
            val txSock = DatagramSocket().apply { broadcast = true }
            try {
                while (isActive && isRunning) {
                    val myIp = localIpProvider()
                    val rssi = rssiProvider()
                    val (bat, chg) = batteryProvider()
                    val fps = fpsProvider()

                    // Prune starych węzłów > 12s
                    val now = System.currentTimeMillis()
                    val removed = peerMap.entries.removeIf { now - it.value.lastSeenMs > 12_000L }
                    if (removed) notifyPeerUpdate()

                    if (!isHub && myIp != "Wyszukiwanie..." && myIp != "127.0.0.1") {
                        // Sprawdź bezpośredni ping do HUBA (port 59204 lub 8888)
                        val knownHub = hubIpKnown.ifBlank { AddCamPrefs.getPairedHubIp(context) }
                        val directPing = if (knownHub.isNotBlank()) measureTcpPing(knownHub, PORT_MESH_RELAY, 900) else -1

                        if (directPing >= 0) {
                            currentHubPingMs = directPing
                            currentHopLevel = 1
                            currentParentIp = knownHub
                            disconnectUpstreamRelay()
                        } else {
                            // Szukaj najlepszego przekaźnika w peerMap (najniższy hopLevel >= 1 i < MAX_CHAIN_HOPS)
                            val bestRelay = peerMap.values
                                .filter { it.ipAddress != myIp && it.hopLevel in 1 until MAX_CHAIN_HOPS }
                                .minByOrNull { it.hopLevel }

                            if (bestRelay != null) {
                                currentHopLevel = (bestRelay.hopLevel + 1).coerceAtMost(MAX_CHAIN_HOPS)
                                currentParentIp = bestRelay.ipAddress
                                currentHubPingMs = measureTcpPing(bestRelay.ipAddress, PORT_MESH_RELAY, 900)
                                ensureUpstreamRelayConnected(bestRelay.ipAddress)
                            } else {
                                currentHopLevel = 0
                                currentParentIp = ""
                                currentHubPingMs = -1
                                disconnectUpstreamRelay()
                            }
                        }

                        val warn = when {
                            currentHopLevel == 0 && knownHub.isNotBlank() ->
                                tr("⚠️ No Wi-Fi path to HUB or relays — move closer or place a relay phone!", "⚠️ Kein WLAN-Pfad zum HUB oder Relays — näher gehen oder Relay-Telefon platzieren!", "⚠️ Brak ścieżki Wi-Fi do HUBA i przekaźników — cofnij się o kilka metrów lub postaw telefon pośredni!")
                            rssi <= -78 ->
                                tr("⚠️ Weak Wi-Fi signal ($rssi dBm) — good spot to place another relay phone!", "⚠️ Schwaches WLAN-Signal ($rssi dBm) — guter Ort für ein weiteres Relay-Telefon!", "⚠️ Słaby sygnał Wi-Fi ($rssi dBm) — dobry punkt na postawienie kolejnego telefonu w łańcuchu!")
                            else -> null
                        }

                        onChainStatusChanged?.invoke(
                            ChainNodeStatus(
                                roleLabel = when (currentHopLevel) {
                                    1 -> tr("Direct to HUB (Hop 1)", "Direkt zum HUB (Hop 1)", "Bezpośrednio do HUBA (Skok 1)")
                                    in 2..MAX_CHAIN_HOPS -> tr("Mesh chain via $currentParentIp (Hop $currentHopLevel)", "Mesh-Kette über $currentParentIp (Hop $currentHopLevel)", "Łańcuch Mesh przez $currentParentIp (Skok $currentHopLevel)")
                                    else -> "Szukanie trasy do HUBA..."
                                },
                                canReachHubDirect = currentHopLevel == 1,
                                isRelayingViaPeer = currentHopLevel > 1,
                                hopLevel = currentHopLevel,
                                parentLabel = currentParentIp,
                                hubPingMs = currentHubPingMs,
                                wifiRssiDbm = rssi,
                                txFps = fps,
                                forwardingCount = forwardingClientsCount,
                                p2pRelaySsid = p2pSsid,
                                p2pRelayPass = p2pPass,
                                warningMessage = warn
                            )
                        )
                    } else if (isHub && myIp != "127.0.0.1") {
                        hubIpKnown = myIp
                    }

                    // Rozgłoś bogaty Beacon v2
                    if (myIp != "Wyszukiwanie..." && myIp != "127.0.0.1") {
                        val json = JSONObject().apply {
                            put("ip", myIp)
                            put("device", deviceNameProvider())
                            put("isHub", isHub)
                            put("hop", if (isHub) 0 else currentHopLevel)
                            put("parentIp", currentParentIp)
                            put("hubIp", if (isHub) myIp else hubIpKnown)
                            put("battery", bat)
                            put("charging", chg)
                            put("fps", fps)
                            put("rssi", rssi)
                            if (p2pSsid.isNotBlank()) {
                                put("p2pSsid", p2pSsid)
                                put("p2pPass", p2pPass)
                            }
                        }.toString()
                        val bytes = ("ADDCAM_BEACON_V2:$json").toByteArray(StandardCharsets.UTF_8)
                        try {
                            txSock.send(
                                DatagramPacket(
                                    bytes,
                                    bytes.size,
                                    InetAddress.getByName("255.255.255.255"),
                                    MeshNetworkManager.MESH_BROADCAST_PORT
                                )
                            )
                        } catch (_: Exception) {}
                    }
                    delay(1500)
                }
            } finally {
                try { txSock.close() } catch (_: Exception) {}
            }
        }
    }

    fun stop() {
        isRunning = false
        relayJob?.cancel()
        beaconRxJob?.cancel()
        beaconTxJob?.cancel()
        disconnectUpstreamRelay()
        stopP2pRelayGroup()
        try { relayServerRef.getAndSet(null)?.close() } catch (_: Exception) {}
        try { udpSocketRef.getAndSet(null)?.close() } catch (_: Exception) {}
        peerMap.clear()
    }

    /**
     * Uruchamia opcjonalną grupę Wi-Fi Direct (P2P Group Owner) na telefonie-przekaźniku,
     * aby dalsze telefony mogły podłączyć się bezpośrednio do niego na urządzeniach obsługujących STA+P2P.
     */
    @SuppressLint("MissingPermission")
    fun startP2pRelayGroup(onResult: (ok: Boolean, info: String) -> Unit) {
        val hasPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
        if (!hasPerm) {
            onResult(false, tr("Missing Wi-Fi / Nearby Devices permissions", "Fehlende WLAN- / Geräteberechtigungen", "Brak uprawnień Wi-Fi / Urządzenia w pobliżu"))
            return
        }
        try {
            val mgr = context.applicationContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
            if (mgr == null) {
                onResult(false, tr("Wi-Fi Direct not supported", "Wi-Fi Direct nicht unterstützt", "Wi-Fi Direct nieobsługiwane"))
                return
            }
            val ch = mgr.initialize(context, Looper.getMainLooper(), null)
            p2pManager = mgr
            p2pChannel = ch
            mgr.removeGroup(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { createP2pGroupInternal(mgr, ch, onResult) }
                override fun onFailure(reason: Int) { createP2pGroupInternal(mgr, ch, onResult) }
            })
        } catch (e: Exception) {
            onResult(false, tr("P2P error: ${e.message}", "P2P-Fehler: ${e.message}", "Błąd P2P: ${e.message}"))
        }
    }

    @SuppressLint("MissingPermission")
    private fun createP2pGroupInternal(
        mgr: WifiP2pManager,
        ch: WifiP2pManager.Channel,
        onResult: (Boolean, String) -> Unit
    ) {
        val listener = object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                mgr.requestGroupInfo(ch) { group ->
                    p2pSsid = group?.networkName ?: "DIRECT-AddCam2"
                    p2pPass = group?.passphrase ?: ""
                    onResult(true, tr("P2P Relay active: $p2pSsid", "P2P-Relay aktiv: $p2pSsid", "Przekaźnik P2P aktywny: $p2pSsid"))
                }
            }

            override fun onFailure(reason: Int) {
                onResult(false, tr("Failed to create P2P group (code $reason)", "P2P-Gruppe konnte nicht erstellt werden (Code $reason)", "Nie udało się utworzyć grupy P2P (kod $reason)"))
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cfg = WifiP2pConfig.Builder()
                .setNetworkName("DIRECT-AC-${deviceNameProvider().take(6).replace(" ", "")}")
                .setPassphrase("AddCam2Relay!")
                .build()
            mgr.createGroup(ch, cfg, listener)
        } else {
            mgr.createGroup(ch, listener)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopP2pRelayGroup() {
        try {
            val mgr = p2pManager
            val ch = p2pChannel
            if (mgr != null && ch != null) {
                mgr.removeGroup(ch, null)
            }
        } catch (_: Exception) {}
        p2pSsid = ""
        p2pPass = ""
    }

    private fun parseBeaconV2(rawJson: String, myIp: String) {
        try {
            val json = JSONObject(rawJson)
            val ip = json.optString("ip", "")
            if (ip.isBlank() || ip == myIp) return
            val nodeIsHub = json.optBoolean("isHub", false)
            val advertisedHub = json.optString("hubIp", "")
            if (nodeIsHub) {
                setKnownHubIp(ip)
            } else if (advertisedHub.isNotBlank()) {
                setKnownHubIp(advertisedHub)
            }

            val hop = json.optInt("hop", if (nodeIsHub) 0 else 1)
            val info = MeshNodeInfo(
                nodeId = if (nodeIsHub) 1 else (peerMap[ip]?.nodeId ?: (peerMap.size + 2)),
                deviceName = json.optString("device", "Kamera"),
                ipAddress = ip,
                parentHopNodeId = 1,
                hopLevel = hop,
                batteryPercent = json.optInt("battery", 100),
                isCharging = json.optBoolean("charging", false),
                fps = json.optInt("fps", 0),
                signalStrengthDbm = json.optInt("rssi", -60),
                lastSeenMs = System.currentTimeMillis()
            )
            peerMap[ip] = info
            notifyPeerUpdate()
        } catch (_: Exception) {}
    }

    private fun notifyPeerUpdate() {
        onPeerTableUpdated(peerMap.values.sortedWith(compareBy({ it.hopLevel }, { it.ipAddress })))
    }

    private fun measureTcpPing(ip: String, port: Int, timeoutMs: Int): Int {
        var s: Socket? = null
        return try {
            val t0 = System.currentTimeMillis()
            s = Socket()
            s.connect(InetSocketAddress(ip, port), timeoutMs)
            (System.currentTimeMillis() - t0).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            -1
        } finally {
            try { s?.close() } catch (_: Exception) {}
        }
    }

    private fun ensureUpstreamRelayConnected(parentIp: String) {
        if (upstreamClientJob?.isActive == true && currentParentIp == parentIp) return
        disconnectUpstreamRelay()
        upstreamClientJob = scope.launch(Dispatchers.IO) {
            var sock: Socket? = null
            try {
                sock = Socket()
                sock.connect(InetSocketAddress(parentIp, PORT_MESH_RELAY), 3000)
                sock.tcpNoDelay = true
                val out = DataOutputStream(sock.getOutputStream())
                upstreamOutRef.set(out)

                while (isActive && isRunning && currentHopLevel > 1) {
                    val jpeg = latestJpegProvider()
                    if (jpeg != null && jpeg.isNotEmpty()) {
                        val (bat, chg) = batteryProvider()
                        val meta = JSONObject().apply {
                            put("camKey", localIpProvider())
                            put("device", deviceNameProvider())
                            put("hop", currentHopLevel)
                            put("chain", "${deviceNameProvider()} -> $parentIp")
                            put("battery", bat)
                            put("charging", chg)
                            put("fps", fpsProvider())
                        }
                        sendRelayPacket(out, PKT_FRAME, meta, jpeg)
                    }
                    delay(85) // ~12 FPS w trybie wieloskokowym dla oszczędności pasma
                }
            } catch (_: Exception) {
            } finally {
                upstreamOutRef.set(null)
                try { sock?.close() } catch (_: Exception) {}
            }
        }
    }

    private fun disconnectUpstreamRelay() {
        upstreamClientJob?.cancel()
        upstreamClientJob = null
        upstreamOutRef.set(null)
    }

    private fun sendRelayPacket(out: DataOutputStream, type: Byte, meta: JSONObject, payload: ByteArray) {
        val metaBytes = meta.toString().toByteArray(StandardCharsets.UTF_8)
        synchronized(upstreamSendLock) {
            out.writeByte(type.toInt())
            out.writeInt(metaBytes.size)
            out.write(metaBytes)
            out.writeInt(payload.size)
            out.write(payload)
            out.flush()
        }
    }

    private suspend fun handleDownstreamRelayClient(client: Socket) {
        forwardingClientsCount++
        try {
            val dis = DataInputStream(BufferedInputStream(client.getInputStream(), 128 * 1024))
            while (isRunning) {
                val type = dis.readByte()
                val metaLen = dis.readInt()
                if (metaLen <= 0 || metaLen > 16_384) break
                val metaBytes = ByteArray(metaLen)
                dis.readFully(metaBytes)
                val payloadLen = dis.readInt()
                if (payloadLen < 0 || payloadLen > 2 * 1024 * 1024) break
                val payload = ByteArray(payloadLen)
                if (payloadLen > 0) dis.readFully(payload)

                val meta = JSONObject(String(metaBytes, StandardCharsets.UTF_8))
                val camKey = meta.optString("camKey", client.inetAddress.hostAddress ?: "relay")
                val camName = meta.optString("device", "Kamera $camKey")
                val hop = meta.optInt("hop", 2).coerceIn(1, MAX_CHAIN_HOPS)
                val oldChain = meta.optString("chain", camName)
                val newChain = "$oldChain -> ${deviceNameProvider()}"
                meta.put("hop", (hop + if (isHub) 0 else 1).coerceAtMost(MAX_CHAIN_HOPS))
                meta.put("chain", newChain)

                if (isHub) {
                    if (type == PKT_FRAME && payload.isNotEmpty()) {
                        onRelayedFrameReceived?.invoke(
                            camKey,
                            camName,
                            hop,
                            newChain,
                            meta.optInt("battery", 100),
                            meta.optBoolean("charging", false),
                            meta.optInt("fps", 12),
                            payload
                        )
                    }
                } else {
                    // Jesteśmy przekaźnikiem B..H -> podaj dalej w górę do rodzica lub HUBA!
                    val upOut = upstreamOutRef.get()
                    if (upOut != null) {
                        sendRelayPacket(upOut, type, meta, payload)
                    } else if (currentHopLevel == 1 && hubIpKnown.isNotBlank()) {
                        // Przekaż bezpośrednio na port 59204 HUBA
                        forwardSingleHopToHub(hubIpKnown, type, meta, payload)
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            forwardingClientsCount = (forwardingClientsCount - 1).coerceAtLeast(0)
            try { client.close() } catch (_: Exception) {}
        }
    }

    private val hubForwardSocketRef = AtomicReference<DataOutputStream?>(null)
    private val hubForwardLock = Any()

    private fun forwardSingleHopToHub(hubIp: String, type: Byte, meta: JSONObject, payload: ByteArray) {
        synchronized(hubForwardLock) {
            try {
                var dos = hubForwardSocketRef.get()
                if (dos == null) {
                    val sock = Socket()
                    sock.connect(InetSocketAddress(hubIp, PORT_MESH_RELAY), 2500)
                    sock.tcpNoDelay = true
                    dos = DataOutputStream(sock.getOutputStream())
                    hubForwardSocketRef.set(dos)
                }
                val metaBytes = meta.toString().toByteArray(StandardCharsets.UTF_8)
                dos.writeByte(type.toInt())
                dos.writeInt(metaBytes.size)
                dos.write(metaBytes)
                dos.writeInt(payload.size)
                dos.write(payload)
                dos.flush()
            } catch (_: Exception) {
                hubForwardSocketRef.set(null)
            }
        }
    }
}
