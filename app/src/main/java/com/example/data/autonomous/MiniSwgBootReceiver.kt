package com.example.data.autonomous

import android.app.ForegroundServiceStartNotAllowedException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Restores periodic threat-feed syncing and attempts safe DNS VPN resumption
 * after device reboot or app update. Gracefully handles Android 15/16 background
 * foreground-service restrictions by prompting a one-tap notification if Always-On VPN
 * is not enabled in system settings.
 */
class MiniSwgBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        // Always reschedule the 6-hour background phishing/malware feed updater
        ThreatFeedSyncJobService.schedulePeriodicSync(context)

        val settings = AutonomousThreatCache.loadSettings(context)
        if (!settings.autoStartOnBoot || !AutonomousThreatCache.isDnsVpnDesired(context)) {
            return
        }
        if (MiniSwgDnsVpnService.isRunning) return

        // Only attempt start if VPN consent was already granted by the user
        if (VpnService.prepare(context) != null) return

        try {
            val startIntent = Intent(context, MiniSwgDnsVpnService::class.java).apply {
                this.action = MiniSwgDnsVpnService.ACTION_START
            }
            ContextCompat.startForegroundService(context, startIntent)
        } catch (e: Exception) {
            val isBgBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            if (isBgBlocked || e is IllegalStateException) {
                ThreatNotificationHelper.notifyThreat(
                    context = context,
                    title = "Activar Filtro DNS tras reinicio",
                    body = "Toca para reanudar el Filtro DNS Local o activa 'VPN siempre activa' en Ajustes → Escudos.",
                    uniqueKey = 8801
                )
            }
        }
    }
}
