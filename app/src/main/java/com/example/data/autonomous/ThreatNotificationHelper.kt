package com.example.data.autonomous

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.R

/**
 * Local high-priority security alert helper (replaces external webhook/bot API keys).
 * Never exposes raw SMS text or OTP codes inside notifications.
 */
object ThreatNotificationHelper {

    const val CHANNEL_ID = "miniswg_threats_channel"
    const val QUICK_REPORT_CHANNEL_ID = "miniswg_quick_report_channel"
    const val OTA_CHANNEL_ID = "miniswg_ota_updates_channel"
    const val EXTRA_OPEN_DESTINATION = "extra_open_destination"
    const val EXTRA_REPORT_PHONE = "extra_report_phone"
    const val EXTRA_REPORT_STIR = "extra_report_stir"

    private const val NOTIFICATION_ID_BASE = 4100
    private const val QUICK_REPORT_ID_BASE = 6200
    private const val OTA_NOTIFICATION_ID = 7101

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.notification_channel_desc)
                    enableVibration(true)
                }
                manager.createNotificationChannel(channel)
            }
            if (manager.getNotificationChannel(QUICK_REPORT_CHANNEL_ID) == null) {
                val quickChannel = NotificationChannel(
                    QUICK_REPORT_CHANNEL_ID,
                    "Reporte rápido de llamadas",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Permite reportar en 1 toque un número que acaba de llamar sin usar READ_CALL_LOG."
                    enableVibration(false)
                }
                manager.createNotificationChannel(quickChannel)
            }
            if (manager.getNotificationChannel(OTA_CHANNEL_ID) == null) {
                val otaChannel = NotificationChannel(
                    OTA_CHANNEL_ID,
                    context.getString(R.string.ota_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = context.getString(R.string.ota_channel_desc)
                    enableVibration(false)
                }
                manager.createNotificationChannel(otaChannel)
            }
        }
    }

    fun notifyThreat(
        context: Context,
        title: String,
        body: String,
        uniqueKey: Int
    ) {
        ensureChannel(context)
        if (!AutonomousThreatCache.areNotificationsAllowed(context)) return

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_DESTINATION, "threats")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            uniqueKey,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val notificationId = NOTIFICATION_ID_BASE + (uniqueKey.and(0x0FFF))
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    fun notifyQuickReportCall(
        context: Context,
        phoneE164: String,
        stirStatus: String
    ) {
        ensureChannel(context)
        if (!AutonomousThreatCache.areNotificationsAllowed(context)) return

        val reportIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_DESTINATION, "fraud_numbers")
            putExtra(EXTRA_REPORT_PHONE, phoneE164)
            putExtra(EXTRA_REPORT_STIR, stirStatus)
        }
        val requestCode = QUICK_REPORT_ID_BASE + (phoneE164.hashCode().and(0x03FF))
        val pendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            reportIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, QUICK_REPORT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentTitle("Llamada de $phoneE164")
            .setContentText("¿Era spam o estafa? Pulsa para reportar en 1 toque.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setTimeoutAfter(15L * 60L * 1000L) // Auto-dismiss after 15 minutes
            .setContentIntent(pendingIntent)
            .addAction(android.R.drawable.ic_menu_report_image, "Reportar fraude", pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(requestCode, notification)
        }
    }

    fun notifyOtaUpdate(
        context: Context,
        release: OtaReleaseInfo
    ) {
        ensureChannel(context)
        if (!AutonomousThreatCache.areNotificationsAllowed(context)) return

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_DESTINATION, "ota_update")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            OTA_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = context.getString(R.string.ota_notif_title, release.formattedVersion)
        val body = context.getString(
            R.string.ota_notif_body,
            release.source.displayName,
            com.example.BuildConfig.VERSION_NAME,
            release.formattedVersion
        )

        val notification = NotificationCompat.Builder(context, OTA_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(OTA_NOTIFICATION_ID, notification)
        }
    }
}
