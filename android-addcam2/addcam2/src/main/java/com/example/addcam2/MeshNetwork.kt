package com.example.addcam2

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.Serializable

/**
 * 3 Tryby Sieciowe HUBA do wyboru na ekranie startowym:
 * A) Dostępne Wi-Fi (Router domowy / firmowy)
 * B) Wi-Fi z HUBA (Hotspot z telefonu - teren, las, plener)
 * C) Sieć Komórkowa (GSM / LTE z karty SIM)
 */
enum class HubNetworkMode {
    LOCAL_WIFI,    // Opcja A: Standardowa sieć Wi-Fi z routera
    HUB_HOTSPOT,   // Opcja B: Telefon HUB rozgłasza sieć jako router
    CELLULAR_SIM   // Opcja C: Połączenie przez transmisję danych GSM/LTE
}

/**
 * Węzeł w topologii łańcucha Wi-Fi Mesh Relay (do 12 telefonów).
 */
data class MeshNodeInfo(
    val nodeId: Int,                     // 1 = HUB, 2..12 = Kamery
    val deviceName: String,
    val ipAddress: String,
    val parentHopNodeId: Int = 1,        // ID węzła, przez który ten telefon przesyła strumień
    val hopLevel: Int = 1,               // 1 = bezpośrednio do HUBA, 2 = 1 przeskok, 3 = 2 przeskoki...
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val fps: Int = 0,
    val signalStrengthDbm: Int = -50,
    val lastSeenMs: Long = System.currentTimeMillis(),
    val hasFrontCam: Boolean = true,
    val hasBackCam: Boolean = true
) : Serializable {
    val isDirectToHub: Boolean get() = hopLevel == 1
    val hopDisplay: String get() = if (hopLevel == 1) tr("Direct to HUB", "Direkt zum HUB", "Bezpośrednio do HUBA") else tr("Via Camera $parentHopNodeId (Hop $hopLevel)", "Über Kamera $parentHopNodeId (Hop $hopLevel)", "Przez Kamerę $parentHopNodeId (Skok $hopLevel)")
}

/**
 * Zarządca topologii sieciowej Mesh i Hotspotu dla AddCam2 (Android 12–17).
 */
class MeshNetworkManager(private val context: Context) {

    companion object {
        private const val TAG = "MeshNetwork"
        const val MESH_BROADCAST_PORT = 59202
        const val VIDEO_BASE_PORT = 59200
        const val AUDIO_BASE_PORT = 59201
        const val CONTROL_BASE_PORT = 59203
        const val WEB_STUDIO_PORT = 8888
    }

    private var localHotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null

    /**
     * Uruchamia programowy Local-Only Hotspot na telefonie HUB (Android 8.0–17).
     * Na Android 13+ wymaga NEARBY_WIFI_DEVICES lub ACCESS_FINE_LOCATION.
     */
    fun startHubHotspot(
        onStarted: (ssid: String, password: String) -> Unit,
        onFailed: (reason: String) -> Unit
    ) {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wifiManager == null) {
            onFailed(tr("Wi-Fi Manager unavailable", "Wi-Fi-Manager nicht verfügbar", "Wi-Fi Manager niedostępny"))
            return
        }

        val hasNearbyWifi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        val hasFineLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        if (!hasNearbyWifi && !hasFineLoc) {
            onFailed(tr("Missing Nearby Devices or Location permission for Hotspot — enable Hotspot manually in Settings", "Fehlende Berechtigung für Geräte in der Nähe oder Standort — Hotspot manuell aktivieren", "Brak uprawnienia 'Urządzenia w pobliżu' lub Lokalizacji dla Hotspotu — włącz Hotspot ręcznie w Ustawieniach"))
            return
        }

        if (localHotspotReservation != null) {
            extractHotspotCredentials(localHotspotReservation)?.let { (s, p) ->
                onStarted(s, p)
                return
            }
        }

        try {
            wifiManager.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation?) {
                    super.onStarted(reservation)
                    localHotspotReservation = reservation
                    val (ssid, pass) = extractHotspotCredentials(reservation)
                        ?: ("AddCam2_Hotspot" to tr("(check in Settings)", "(in Einstellungen prüfen)", "(sprawdź w Ustawieniach)"))
                    Log.i(TAG, "HUB Hotspot wystartował: SSID=$ssid")
                    onStarted(ssid, pass)
                }

                override fun onStopped() {
                    super.onStopped()
                    Log.i(TAG, "HUB Hotspot zatrzymany")
                    localHotspotReservation = null
                }

                override fun onFailed(reason: Int) {
                    super.onFailed(reason)
                    Log.e(TAG, "HUB Hotspot nie powiódł się, kod: $reason")
                    val msg = when (reason) {
                        ERROR_INCOMPATIBLE_MODE -> tr("System hotspot or tethering is already active — use its Wi-Fi name", "System-Hotspot oder Tethering ist bereits aktiv — dessen WLAN-Namen nutzen", "Hotspot systemowy lub tethering jest już aktywny — użyj jego nazwy Wi-Fi")
                        ERROR_NO_CHANNEL -> tr("No free Wi-Fi channel", "Kein freier WLAN-Kanal", "Brak wolnego kanału Wi-Fi")
                        ERROR_TETHERING_DISALLOWED -> "Hotspot zablokowany przez system / operatora"
                        else -> tr("Enable Personal Hotspot in phone Settings (code $reason)", "Persönlichen Hotspot in den Einstellungen aktivieren (Code $reason)", "Włącz 'Hotspot osobisty' w Ustawieniach telefonu (kod $reason)")
                    }
                    onFailed(msg)
                }
            }, Handler(Looper.getMainLooper()))
        } catch (se: SecurityException) {
            Log.e(TAG, "SecurityException startLocalOnlyHotspot: ${se.message}")
            onFailed(tr("No Local Hotspot permission — enable Personal Hotspot in Settings", "Keine Berechtigung für lokalen Hotspot — in Einstellungen aktivieren", "Brak zgody na Local Hotspot — włącz 'Hotspot osobisty' w Ustawieniach"))
        } catch (e: Exception) {
            Log.e(TAG, "Wyjątek startLocalOnlyHotspot: ${e.message}")
            onFailed(tr("Enable standard Personal Hotspot in phone Settings", "Standard-Hotspot in den Einstellungen aktivieren", "Włącz standardowy 'Hotspot osobisty' w Ustawieniach telefonu"))
        }
    }

    @Suppress("DEPRECATION")
    private fun extractHotspotCredentials(reservation: WifiManager.LocalOnlyHotspotReservation?): Pair<String, String>? {
        if (reservation == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val softAp = reservation.softApConfiguration
            val rawSsid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                softAp.wifiSsid?.toString()?.removeSurrounding("\"")
            } else {
                softAp.ssid
            }
            val ssid = rawSsid?.takeIf { it.isNotBlank() } ?: "AddCam2_Studio"
            val pass = softAp.passphrase?.takeIf { it.isNotBlank() } ?: ""
            ssid to pass
        } else {
            val config = reservation.wifiConfiguration
            val ssid = config?.SSID?.removeSurrounding("\"") ?: "AddCam2_Studio"
            val pass = config?.preSharedKey?.removeSurrounding("\"") ?: ""
            ssid to pass
        }
    }

    /**
     * Zatrzymuje programowy Hotspot.
     */
    fun stopHubHotspot() {
        try {
            localHotspotReservation?.close()
            localHotspotReservation = null
        } catch (_: Exception) {}
    }
}
