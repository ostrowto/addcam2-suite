package com.example.addcam2

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.security.SecureRandom

/**
 * Trwałe ustawienia klastra AddCam 2 (PIN bezpieczeństwa, auto-parowanie w aucie,
 * detekcja ruchu, znak wodny, Internet Relay dla Opcji C oraz auto-start po restarcie).
 */
object AddCamPrefs {
    private const val PREFS_NAME = "addcam2_cluster_prefs"

    private const val KEY_CLUSTER_PIN = "cluster_pin"
    private const val KEY_PIN_REQUIRED = "pin_required"
    private const val KEY_AUTO_PAIR_BLE = "auto_pair_ble"
    private const val KEY_ENCRYPT_FRAMES = "encrypt_frames"
    private const val KEY_WATERMARK_ENABLED = "watermark_enabled"
    private const val KEY_MOTION_ENABLED = "motion_enabled"
    private const val KEY_MOTION_SENSITIVITY = "motion_sensitivity"
    private const val KEY_MOTION_SOUND = "motion_sound"
    private const val KEY_MOTION_ONLY_REC = "motion_only_rec"
    private const val KEY_RELAY_URL = "relay_url"
    private const val KEY_RELAY_ROOM = "relay_room"
    private const val KEY_AUTO_BOOT_MODE = "auto_boot_mode"
    private const val KEY_AUTO_BOOT_NET = "auto_boot_net"
    private const val KEY_PAIRED_HUB_IP = "paired_hub_ip"
    private const val KEY_APP_LANG = "app_lang"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAppLang(context: Context): AppLang =
        AppLang.fromCode(prefs(context).getString(KEY_APP_LANG, null))

    fun setAppLang(context: Context, lang: AppLang) {
        prefs(context).edit { putString(KEY_APP_LANG, lang.code) }
    }

    fun getClusterPin(context: Context): String {
        val p = prefs(context)
        var pin = p.getString(KEY_CLUSTER_PIN, null)
        if (pin.isNullOrBlank() || pin.length != 6) {
            val rnd = SecureRandom().nextInt(900000) + 100000
            pin = rnd.toString()
            p.edit { putString(KEY_CLUSTER_PIN, pin) }
        }
        return pin
    }

    fun setClusterPin(context: Context, pin: String) {
        val clean = pin.filter { it.isDigit() }.take(6).padStart(6, '0')
        prefs(context).edit { putString(KEY_CLUSTER_PIN, clean) }
    }

    fun isPinRequired(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PIN_REQUIRED, true)

    fun setPinRequired(context: Context, required: Boolean) {
        prefs(context).edit { putBoolean(KEY_PIN_REQUIRED, required) }
    }

    fun isAutoPairBleEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_PAIR_BLE, true)

    fun setAutoPairBleEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_AUTO_PAIR_BLE, enabled) }
    }

    fun isEncryptFramesEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENCRYPT_FRAMES, false)

    fun setEncryptFramesEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_ENCRYPT_FRAMES, enabled) }
    }

    fun isWatermarkEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WATERMARK_ENABLED, true)

    fun setWatermarkEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_WATERMARK_ENABLED, enabled) }
    }

    fun isMotionEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MOTION_ENABLED, true)

    fun setMotionEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_MOTION_ENABLED, enabled) }
    }

    fun getMotionSensitivity(context: Context): Int =
        prefs(context).getInt(KEY_MOTION_SENSITIVITY, 6).coerceIn(1, 10)

    fun setMotionSensitivity(context: Context, sens: Int) {
        prefs(context).edit { putInt(KEY_MOTION_SENSITIVITY, sens.coerceIn(1, 10)) }
    }

    fun isMotionSoundEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MOTION_SOUND, true)

    fun setMotionSoundEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_MOTION_SOUND, enabled) }
    }

    fun isMotionOnlyRecording(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MOTION_ONLY_REC, false)

    fun setMotionOnlyRecording(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_MOTION_ONLY_REC, enabled) }
    }

    fun getRelayUrl(context: Context): String =
        prefs(context).getString(KEY_RELAY_URL, "") ?: ""

    fun setRelayUrl(context: Context, url: String) {
        prefs(context).edit { putString(KEY_RELAY_URL, url.trim()) }
    }

    fun getRelayRoom(context: Context): String {
        val saved = prefs(context).getString(KEY_RELAY_ROOM, null)
        return if (!saved.isNullOrBlank()) saved else "AC2-${getClusterPin(context)}"
    }

    fun setRelayRoom(context: Context, room: String) {
        prefs(context).edit { putString(KEY_RELAY_ROOM, room.trim()) }
    }

    fun getAutoBootMode(context: Context): String =
        prefs(context).getString(KEY_AUTO_BOOT_MODE, "NONE") ?: "NONE"

    fun setAutoBootMode(context: Context, mode: String) {
        prefs(context).edit { putString(KEY_AUTO_BOOT_MODE, mode) }
    }

    fun getAutoBootNetMode(context: Context): String =
        prefs(context).getString(KEY_AUTO_BOOT_NET, HubNetworkMode.LOCAL_WIFI.name)
            ?: HubNetworkMode.LOCAL_WIFI.name

    fun setAutoBootNetMode(context: Context, netMode: String) {
        prefs(context).edit { putString(KEY_AUTO_BOOT_NET, netMode) }
    }

    fun getPairedHubIp(context: Context): String =
        prefs(context).getString(KEY_PAIRED_HUB_IP, "") ?: ""

    fun setPairedHubIp(context: Context, ip: String) {
        prefs(context).edit { putString(KEY_PAIRED_HUB_IP, ip.trim()) }
    }
}
