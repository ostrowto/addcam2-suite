package com.example.addcam2

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.ParcelUuid
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

val ADDCAM_PAIR_CHAR_UUID: UUID = UUID.fromString("0000addd-0000-1000-8000-00805f9b34fb")
val ADDCAM_ACK_CHAR_UUID: UUID = UUID.fromString("0000adde-0000-1000-8000-00805f9b34fb")

/**
 * Informacja o telefonie sparowanym przez Bluetooth GATT w aucie / terenie.
 */
data class BlePairedPeer(
    val address: String,
    val deviceName: String,
    val ipAddress: String,
    val rssi: Int,
    val lastSeenMs: Long = System.currentTimeMillis()
)

/**
 * Stan automatycznego parowania BLE po stronie Kamery / Odbiornika.
 */
data class BlePairingState(
    val bleAvailable: Boolean = false,
    val scanning: Boolean = false,
    val hubFound: Boolean = false,
    val paired: Boolean = false,
    val hubIp: String = "",
    val ssid: String = "",
    val passphrase: String = "",
    val pin: String = "",
    val relayUrl: String = "",
    val relayRoom: String = "",
    val rssi: Int = 0,
    val statusText: String = "Oczekiwanie na skan Bluetooth..."
)

/**
 * Narzędzia kryptograficzne AddCam 2:
 * - Uwierzytelnianie HMAC-SHA256 z PIN-em klastra (ochrona przed obcymi w sieci Wi-Fi)
 * - Opcjonalne szyfrowanie klatek AES-128-GCM
 */
object ClusterCrypto {
    private val frameMagic = byteArrayOf('E'.code.toByte(), 'N'.code.toByte(), 'C'.code.toByte(), '1'.code.toByte())

    fun deriveAesKey(pin: String): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        val full = md.digest("AddCam2Cluster:$pin".toByteArray(StandardCharsets.UTF_8))
        return full.copyOf(16) // AES-128
    }

    fun computeAuthToken(pin: String, contextTag: String = "ADDCAM2_AUTH"): String {
        return try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(pin.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
            val bytes = mac.doFinal(contextTag.toByteArray(StandardCharsets.UTF_8))
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (_: Exception) {
            ""
        }
    }

    fun verifyAuthToken(pin: String, token: String, contextTag: String = "ADDCAM2_AUTH"): Boolean {
        val expected = computeAuthToken(pin, contextTag)
        return expected.isNotEmpty() && MessageDigest.isEqual(
            expected.toByteArray(StandardCharsets.UTF_8),
            token.toByteArray(StandardCharsets.UTF_8)
        )
    }

    fun maybeEncryptFrame(rawJpeg: ByteArray, pin: String, encryptEnabled: Boolean): ByteArray {
        if (!encryptEnabled) return rawJpeg
        return try {
            val iv = ByteArray(12)
            SecureRandom().nextBytes(iv)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(deriveAesKey(pin), "AES"), GCMParameterSpec(128, iv))
            val encrypted = cipher.doFinal(rawJpeg)
            ByteArray(frameMagic.size + iv.size + encrypted.size).also { out ->
                System.arraycopy(frameMagic, 0, out, 0, frameMagic.size)
                System.arraycopy(iv, 0, out, frameMagic.size, iv.size)
                System.arraycopy(encrypted, 0, out, frameMagic.size + iv.size, encrypted.size)
            }
        } catch (_: Exception) {
            rawJpeg
        }
    }

    fun maybeDecryptFrame(payload: ByteArray, pin: String): ByteArray {
        if (payload.size <= frameMagic.size + 12) return payload
        if (payload[0] != frameMagic[0] || payload[1] != frameMagic[1] ||
            payload[2] != frameMagic[2] || payload[3] != frameMagic[3]
        ) {
            return payload
        }
        return try {
            val iv = payload.copyOfRange(4, 16)
            val cipherBytes = payload.copyOfRange(16, payload.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(deriveAesKey(pin), "AES"), GCMParameterSpec(128, iv))
            cipher.doFinal(cipherBytes)
        } catch (_: Exception) {
            payload
        }
    }

    fun buildPairingUri(
        hubIp: String,
        pin: String,
        ssid: String = "",
        pass: String = "",
        relayUrl: String = "",
        room: String = ""
    ): String {
        return JSONObject().apply {
            put("v", 2)
            put("hubIp", hubIp)
            put("pin", pin)
            if (ssid.isNotBlank()) put("ssid", ssid)
            if (pass.isNotBlank()) put("pass", pass)
            if (relayUrl.isNotBlank()) put("relay", relayUrl)
            if (room.isNotBlank()) put("room", room)
        }.toString()
    }
}

/**
 * Serwer Bluetooth GATT działający na telefonie HUB.
 * Gdy włączasz telefony w samochodzie, HUB automatycznie rozgłasza się przez BLE
 * i przekazuje kamerom dane Wi-Fi / Hotspotu, PIN klastra oraz adres IP — bez żadnego klikania.
 */
class HubBleGattServer(
    private val context: Context,
    private val payloadProvider: () -> String,
    private val onPeerAck: (BlePairedPeer) -> Unit
) {
    companion object {
        private const val TAG = "HubBleGatt"
    }

    private var gattServer: BluetoothGattServer? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var advertiseCallback: AdvertiseCallback? = null
    private val peers = ConcurrentHashMap<String, BlePairedPeer>()
    private var started = false

    private fun hasBleAdvertisePermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED

    private fun hasBleConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (started) return true
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return false
        val btAdapter = btManager.adapter ?: return false
        if (!btAdapter.isEnabled) return false
        if (!hasBleConnectPermission() || !hasBleAdvertisePermission()) return false

        return try {
            val serverCallback = object : BluetoothGattServerCallback() {
                override fun onCharacteristicReadRequest(
                    device: BluetoothDevice,
                    requestId: Int,
                    offset: Int,
                    characteristic: BluetoothGattCharacteristic
                ) {
                    if (!hasBleConnectPermission()) return
                    if (characteristic.uuid == ADDCAM_PAIR_CHAR_UUID) {
                        val bytes = payloadProvider().toByteArray(StandardCharsets.UTF_8)
                        val slice = if (offset >= bytes.size) ByteArray(0) else bytes.copyOfRange(offset, bytes.size)
                        gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
                    } else {
                        gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, 0, null)
                    }
                }

                override fun onCharacteristicWriteRequest(
                    device: BluetoothDevice,
                    requestId: Int,
                    characteristic: BluetoothGattCharacteristic,
                    preparedWrite: Boolean,
                    responseNeeded: Boolean,
                    offset: Int,
                    value: ByteArray?
                ) {
                    if (!hasBleConnectPermission()) return
                    if (characteristic.uuid == ADDCAM_ACK_CHAR_UUID && value != null) {
                        try {
                            val text = String(value, StandardCharsets.UTF_8)
                            val json = JSONObject(text)
                            val peer = BlePairedPeer(
                                address = device.address,
                                deviceName = json.optString("device", device.name ?: "Kamera"),
                                ipAddress = json.optString("ip", ""),
                                rssi = json.optInt("rssi", -50)
                            )
                            peers[device.address] = peer
                            onPeerAck(peer)
                        } catch (_: Exception) {}
                        if (responseNeeded) {
                            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
                        }
                    } else if (responseNeeded) {
                        gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, 0, null)
                    }
                }
            }

            gattServer = btManager.openGattServer(context, serverCallback)?.apply {
                val service = BluetoothGattService(ADDCAM_SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
                val pairChar = BluetoothGattCharacteristic(
                    ADDCAM_PAIR_CHAR_UUID,
                    BluetoothGattCharacteristic.PROPERTY_READ,
                    BluetoothGattCharacteristic.PERMISSION_READ
                )
                val ackChar = BluetoothGattCharacteristic(
                    ADDCAM_ACK_CHAR_UUID,
                    BluetoothGattCharacteristic.PROPERTY_WRITE,
                    BluetoothGattCharacteristic.PERMISSION_WRITE
                )
                service.addCharacteristic(pairChar)
                service.addCharacteristic(ackChar)
                addService(service)
            }

            advertiser = btAdapter.bluetoothLeAdvertiser
            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(true)
                .build()
            val data = AdvertiseData.Builder()
                .addServiceUuid(ParcelUuid(ADDCAM_SERVICE_UUID))
                .setIncludeDeviceName(false)
                .build()
            val cb = object : AdvertiseCallback() {
                override fun onStartFailure(errorCode: Int) {
                    Log.w(TAG, "BLE Advertise failure: $errorCode")
                }
            }
            advertiseCallback = cb
            advertiser?.startAdvertising(settings, data, cb)
            started = true
            true
        } catch (e: Exception) {
            Log.w(TAG, "Nie udało się uruchomić HubBleGattServer: ${e.message}")
            stop()
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        started = false
        try {
            if (hasBleAdvertisePermission()) {
                advertiseCallback?.let { advertiser?.stopAdvertising(it) }
            }
        } catch (_: Exception) {}
        try {
            if (hasBleConnectPermission()) {
                gattServer?.close()
            }
        } catch (_: Exception) {}
        gattServer = null
        advertiser = null
        advertiseCallback = null
    }
}

/**
 * Automatyczny klient parowania BLE GATT na telefonach-kamerach i odbiornikach.
 * Automatycznie wykrywa HUBA (lub telefon w klastrze), pobiera PIN, IP i dane Wi-Fi
 * i wysyła potwierdzenie powrotne do HUBA bez klikania.
 */
class NodeBleAutoPairer(
    private val context: Context,
    private val localIpProvider: () -> String,
    private val onStateChanged: (BlePairingState) -> Unit,
    private val onPairedConfig: (hubIp: String, pin: String, ssid: String, pass: String, relayUrl: String, room: String) -> Unit
) {
    companion object {
        private const val TAG = "NodeBleAutoPairer"
    }

    private var scanner: BluetoothLeScanner? = null
    private var scanCallback: ScanCallback? = null
    private var activeGatt: BluetoothGatt? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var isRunning = false
    private var lastAttemptedAddr: String? = null
    private var lastAttemptMs = 0L
    private var state = BlePairingState()

    private fun hasScanPerm(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED

    private fun hasConnectPerm(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun updateState(transform: (BlePairingState) -> BlePairingState) {
        state = transform(state)
        onStateChanged(state)
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (isRunning) return
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = btManager?.adapter
        if (adapter == null || !adapter.isEnabled || !hasScanPerm() || !hasConnectPerm()) {
            updateState {
                it.copy(
                    bleAvailable = false,
                    scanning = false,
                    statusText = tr("Bluetooth disabled or missing BLE permissions", "Bluetooth deaktiviert oder fehlende BLE-Berechtigungen", "Bluetooth wyłączony lub brak uprawnień BLE")
                )
            }
            return
        }

        scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            updateState { it.copy(bleAvailable = false, statusText = tr("BLE scanner unavailable", "BLE-Scanner nicht verfügbar", "Skaner BLE niedostępny")) }
            return
        }

        isRunning = true
        updateState {
            it.copy(
                bleAvailable = true,
                scanning = true,
                statusText = "🔍 Szukam HUBA przez Bluetooth..."
            )
        }

        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(ADDCAM_SERVICE_UUID))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult?) {
                if (!isRunning || result == null) return
                if (!result.isConnectable) return
                val dev = result.device ?: return
                val now = System.currentTimeMillis()
                if (state.paired && (now - lastAttemptMs < 15_000L)) return
                if (dev.address == lastAttemptedAddr && (now - lastAttemptMs < 4_000L)) return

                lastAttemptedAddr = dev.address
                lastAttemptMs = now
                updateState {
                    it.copy(
                        hubFound = true,
                        rssi = result.rssi,
                        statusText = "🔵 Wykryto HUB BLE (${result.rssi} dBm) • Pobieram dane..."
                    )
                }
                connectToHubGatt(dev, result.rssi)
            }
        }
        scanCallback = cb
        try {
            scanner?.startScan(listOf(filter), settings, cb)
        } catch (e: Exception) {
            Log.w(TAG, "Błąd startScan: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectToHubGatt(device: BluetoothDevice, rssi: Int) {
        if (!hasConnectPerm()) return
        try {
            activeGatt?.close()
            activeGatt = device.connectGatt(context, false, object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (!hasConnectPerm()) return
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        gatt.requestMtu(512)
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        gatt.close()
                    }
                }

                override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                    if (!hasConnectPerm()) return
                    gatt.discoverServices()
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    if (!hasConnectPerm() || status != BluetoothGatt.GATT_SUCCESS) return
                    val svc = gatt.getService(ADDCAM_SERVICE_UUID) ?: return
                    val char = svc.getCharacteristic(ADDCAM_PAIR_CHAR_UUID) ?: return
                    gatt.readCharacteristic(char)
                }

                @Suppress("DEPRECATION")
                override fun onCharacteristicRead(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    status: Int
                ) {
                    if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == ADDCAM_PAIR_CHAR_UUID) {
                        val raw = characteristic.value ?: return
                        handlePairPayload(gatt, String(raw, StandardCharsets.UTF_8), rssi)
                    }
                }

                override fun onCharacteristicRead(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray,
                    status: Int
                ) {
                    if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == ADDCAM_PAIR_CHAR_UUID) {
                        handlePairPayload(gatt, String(value, StandardCharsets.UTF_8), rssi)
                    }
                }
            }, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Exception) {
            Log.w(TAG, "connectGatt error: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun handlePairPayload(gatt: BluetoothGatt, jsonText: String, rssi: Int) {
        try {
            val json = JSONObject(jsonText)
            val hubIp = json.optString("hubIp", "")
            val pin = json.optString("pin", "")
            val ssid = json.optString("ssid", "")
            val pass = json.optString("pass", "")
            val relayUrl = json.optString("relay", "")
            val room = json.optString("room", "")
            val autoPair = json.optBoolean("autoPair", true)

            if (autoPair && pin.isNotBlank()) {
                AddCamPrefs.setClusterPin(context, pin)
            }
            if (hubIp.isNotBlank()) {
                AddCamPrefs.setPairedHubIp(context, hubIp)
            }
            if (relayUrl.isNotBlank()) {
                AddCamPrefs.setRelayUrl(context, relayUrl)
            }
            if (room.isNotBlank()) {
                AddCamPrefs.setRelayRoom(context, room)
            }

            updateState {
                it.copy(
                    hubFound = true,
                    paired = true,
                    hubIp = hubIp,
                    ssid = ssid,
                    passphrase = pass,
                    pin = pin,
                    relayUrl = relayUrl,
                    relayRoom = room,
                    rssi = rssi,
                    statusText = "✅ Sparowano BLE z HUB (${hubIp.ifBlank { "Auto" }}, $rssi dBm)"
                )
            }

            onPairedConfig(hubIp, pin, ssid, pass, relayUrl, room)

            // Dodaj sugestię Wi-Fi dla Hotspotu HUBA (Android 10+)
            if (ssid.isNotBlank()) {
                suggestWifiCredentials(ssid, pass)
            }

            // Odeślij potwierdzenie (ACK) do HUBA przez GATT
            val svc = gatt.getService(ADDCAM_SERVICE_UUID)
            val ackChar = svc?.getCharacteristic(ADDCAM_ACK_CHAR_UUID)
            if (ackChar != null && hasConnectPerm()) {
                val ackJson = JSONObject().apply {
                    put("device", Build.MODEL)
                    put("ip", localIpProvider())
                    put("rssi", rssi)
                }.toString().toByteArray(StandardCharsets.UTF_8)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeCharacteristic(ackChar, ackJson, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                } else {
                    ackChar.value = ackJson
                    gatt.writeCharacteristic(ackChar)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Błąd parsowania danych BLE: ${e.message}")
        }
    }

    /**
     * Rejestruje sugestię Wi-Fi (Android 10+) dla Hotspotu HUBA.
     */
    private fun suggestWifiCredentials(ssid: String, pass: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val builder = WifiNetworkSuggestion.Builder().setSsid(ssid)
            if (pass.isNotBlank()) {
                builder.setWpa2Passphrase(pass)
            }
            wifiMgr.addNetworkSuggestions(listOf(builder.build()))
        } catch (_: Exception) {}
    }

    /**
     * Jednym dotknięciem łączy systemowo telefon z Hotspotem HUBA (Android 10+).
     */
    fun requestJoinHotspot(ssid: String, pass: String, onBound: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || ssid.isBlank()) {
            onBound(false)
            return
        }
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm == null) {
                onBound(false)
                return
            }
            val specBuilder = WifiNetworkSpecifier.Builder().setSsid(ssid)
            if (pass.isNotBlank()) {
                specBuilder.setWpa2Passphrase(pass)
            }
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(specBuilder.build())
                .build()

            networkCallback?.let {
                try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {}
            }
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    try { cm.bindProcessToNetwork(network) } catch (_: Exception) {}
                    onBound(true)
                }

                override fun onUnavailable() {
                    onBound(false)
                }
            }
            networkCallback = cb
            cm.requestNetwork(req, cb)
        } catch (_: Exception) {
            onBound(false)
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        isRunning = false
        try {
            if (hasScanPerm()) {
                scanCallback?.let { scanner?.stopScan(it) }
            }
        } catch (_: Exception) {}
        try {
            if (hasConnectPerm()) {
                activeGatt?.close()
            }
        } catch (_: Exception) {}
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            networkCallback?.let { cm?.unregisterNetworkCallback(it) }
            cm?.bindProcessToNetwork(null)
        } catch (_: Exception) {}
        scanCallback = null
        activeGatt = null
        networkCallback = null
    }
}
