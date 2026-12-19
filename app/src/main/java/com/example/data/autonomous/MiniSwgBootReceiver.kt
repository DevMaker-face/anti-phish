package com.example.data.autonomous

import android.app.ForegroundServiceStartNotAllowedException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Restores periodic threat-feed syncing and attempts safe DNS VPN resumption
 * after device reboot, fastboot, app update, or watchdog trigger. Gracefully handles Android 15/16 background
 * foreground-service restrictions by prompting a one-tap notification if Always-On VPN
 * is not enabled in system settings.
 */
class MiniSwgBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        Log.i(TAG, "MiniSwgBootReceiver triggered by action: $action")

        // Always reschedule the 6-hour background phishing/malware feed updater
        ThreatFeedSyncJobService.schedulePeriodicSync(context)

        val settings = AutonomousThreatCache.loadSettings(context)
        val isDesired = AutonomousThreatCache.isDnsVpnDesired(context)
        val shouldStart = if (action == ACTION_WATCHDOG_HEAL) {
            isDesired
        } else {
            settings.autoStartOnBoot && isDesired
        }

        if (!shouldStart || MiniSwgDnsVpnService.isRunning) {
            return
        }

        // Only attempt start if VPN consent was already granted by the user
        if (VpnService.prepare(context) != null) return

        try {
            val startIntent = Intent(context, MiniSwgDnsVpnService::class.java).apply {
                this.action = MiniSwgDnsVpnService.ACTION_START
            }
            ContextCompat.startForegroundService(context, startIntent)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start foreground DNS VPN from receiver: ${e.message}")
            val isBgBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            if (isBgBlocked || e is IllegalStateException) {
                ThreatNotificationHelper.notifyThreat(
                    context = context,
                    title = "Reactivar protección autónoma",
                    body = "Toca para reactivar el Filtro DNS Local o habilita 'VPN siempre activa' en Ajustes para protección continua sin interrupciones.",
                    uniqueKey = 8801
                )
            }
        }
    }

    companion object {
        private const val TAG = "MiniSwgBootReceiver"
        const val ACTION_WATCHDOG_HEAL = "com.example.miniswg.WATCHDOG_HEAL"
    }
}
