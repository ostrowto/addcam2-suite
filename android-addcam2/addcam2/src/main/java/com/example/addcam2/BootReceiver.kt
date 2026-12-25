package com.example.addcam2

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * Odbiornik auto-startu po restarcie urządzenia (BOOT_COMPLETED).
 * Przywraca usługę Foreground Service oraz (jeśli system pozwala, np. TV Box lub wyłączone ograniczenia)
 * otwiera wybraną rolę (Nadajnik lub Host Studio).
 */
class BootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AddCamBoot"
        private const val CHANNEL_ID = "addcam2_boot_channel"
        private const val NOTIF_ID = 2009
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val bootMode = AddCamPrefs.getAutoBootMode(context)
        if (bootMode == "NONE") return

        Log.i(TAG, "Auto-start po rozruchu w trybie: $bootMode")
        val statusText = when (bootMode) {
            "HOST" -> tr("Auto-start: HOST Studio ready", "Auto-Start: HOST-Studio bereit", "Auto-start: Studio HOST gotowe")
            "TRANSMITTER" -> tr("Auto-start: Camera Transmitter ready", "Auto-Start: Kamera-Sender bereit", "Auto-start: Kamera Nadajnik gotowa")
            else -> tr("AddCam 2 ready", "AddCam 2 bereit", "AddCam 2 gotowy")
        }

        AddCamForegroundService.start(context, statusText)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("AUTO_BOOT_MODE", bootMode)
            putExtra("AUTO_BOOT_NET", AddCamPrefs.getAutoBootNetMode(context))
        }

        // Na TV Boxach / Androidzie 12–13 lub z uprawnieniem można uruchomić Activity;
        // na Androidzie 14–17 bez wyjątku systemowego bezpiecznie pokazujemy powiadomienie z akcją 1-klik.
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                context.startActivity(launchIntent)
            }
        } catch (e: Exception) {
            Log.w(TAG, "System zablokował start Activity w tle po starcie: ${e.message}")
        }

        showBootReadyNotification(context, launchIntent, statusText)
    }

    private fun showBootReadyNotification(context: Context, launchIntent: Intent, text: String) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "AddCam 2 Auto-Start",
                    NotificationManager.IMPORTANCE_HIGH
                )
                nm.createNotificationChannel(ch)
            }
            val pi = PendingIntent.getActivity(
                context,
                101,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(tr("AddCam 2 Studio started", "AddCam 2 Studio gestartet", "AddCam 2 Studio uruchomione"))
                .setContentText(tr("$text — tap to open preview", "$text — tippen, um Vorschau zu öffnen", "$text — dotknij, aby otworzyć podgląd"))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            nm.notify(NOTIF_ID, notif)
        } catch (_: Exception) {}
    }
}
