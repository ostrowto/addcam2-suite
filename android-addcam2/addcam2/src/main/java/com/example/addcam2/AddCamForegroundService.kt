package com.example.addcam2

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Usługa pierwszego planu (Foreground Service) zapewniająca ciągłość pracy
 * kamery, mikrofonu, audio i serwera HTTP w tle oraz przy wygaszonym ekranie
 * na Androidzie 12–17 (w tym wymogi Android 14+ FGS types i Android 17 Background Audio Hardening).
 */
class AddCamForegroundService : Service() {

    companion object {
        private const val TAG = "AddCamFGS"
        private const val CHANNEL_ID = "addcam2_live_service"
        private const val NOTIFICATION_ID = 2001
        private const val EXTRA_STATUS_TEXT = "extra_status_text"

        fun start(context: Context, statusText: String) {
            try {
                val intent = Intent(context, AddCamForegroundService::class.java).apply {
                    putExtra(EXTRA_STATUS_TEXT, statusText)
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Nie udało się uruchomić ForegroundService: ${e.message}")
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, AddCamForegroundService::class.java))
            } catch (_: Exception) {}
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT)
            ?: tr("AddCam 2 is running in background", "AddCam 2 läuft im Hintergrund", "AddCam 2 działa aktywnie w tle")

        createNotificationChannel()
        val notification = buildNotification(statusText)

        val fgsType = computeSafeForegroundServiceType()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Fallback FGS typu mediaPlayback: ${e.message}")
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            } catch (inner: Exception) {
                Log.e(TAG, "Krytyczny błąd startForeground: ${inner.message}")
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun computeSafeForegroundServiceType(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0

        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        val hasCamPerm = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val hasCamHw = packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasCamPerm && hasCamHw) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }

        val hasMicPerm = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val hasMicHw = packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasMicPerm && hasMicHw) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        return types
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                tr("AddCam 2 – Live Monitoring", "AddCam 2 – Live-Überwachung", "AddCam 2 – Monitoring na żywo"),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = tr("Keeps camera, A/V stream and TV server active with screen off", "Hält Kamera, A/V-Stream und TV-Server bei ausgeschaltetem Bildschirm aktiv", "Utrzymuje kamerę, strumień audio/wideo oraz serwer TV przy wygaszonym ekranie")
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(this, 0, openIntent, pendingFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AddCam 2 Studio")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
