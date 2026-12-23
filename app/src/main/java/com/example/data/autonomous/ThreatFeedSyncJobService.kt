package com.example.data.autonomous

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import com.example.data.repository.MiniSwgNetworkClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Battery-friendly periodic background updater using Android's native JobScheduler
 * (zero extra libraries, zero API keys, zero boot permission needed).
 * Keeps the local offline phishing/malware cache fresh every 6 hours so
 * SafeLinkGuard and Filtro DNS Local stay protected even if the user never opens the app.
 * Acts as an unkillable OS watchdog to resurrect shields if unexpected termination occurs.
 */
class ThreatFeedSyncJobService : JobService() {

    private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Limits concurrent network downloads to 3 streams to save battery, radio wake-lock, and RAM
    private val concurrencyThrottle = Semaphore(3)

    override fun onStartJob(params: JobParameters?): Boolean {
        // Autonomous watchdog: ensure DNS VPN shield is resurrected if desired but dropped
        if (AutonomousThreatCache.isDnsVpnDesired(applicationContext) &&
            !MiniSwgDnsVpnService.isRunning &&
            VpnService.prepare(applicationContext) == null
        ) {
            runCatching {
                val startIntent = Intent(applicationContext, MiniSwgDnsVpnService::class.java).apply {
                    action = MiniSwgDnsVpnService.ACTION_START
                }
                ContextCompat.startForegroundService(applicationContext, startIntent)
            }
        }
        jobScope.launch {
            var shouldRetry = false
            runCatching {
                val merged = LinkedHashMap<String, String>()
                // Keep existing entries if a single feed is temporarily down
                merged.putAll(AutonomousThreatCache.getBlocklistSnapshot(applicationContext))

                val feedsToSync = MiniSwgNetworkClient.defaultFeeds
                    .filter { it.enabled && it.format != "json" }

                val results = coroutineScope {
                    feedsToSync.map { feed ->
                        async {
                            concurrencyThrottle.withPermit {
                                runCatching { MiniSwgNetworkClient.syncFeed(feed) }.getOrNull()
                            }
                        }
                    }.awaitAll()
                }
                var updatedAny = false
                results.forEach { res ->
                    val map = res?.second
                    if (!map.isNullOrEmpty()) {
                        for ((domain, source) in map) {
                            // Preserve oldest provider announcement (putIfAbsent)
                            if (!merged.containsKey(domain)) {
                                merged[domain] = source
                            }
                        }
                        updatedAny = true
                    }
                }
                if (updatedAny) {
                    AutonomousThreatCache.saveBlocklistDomains(applicationContext, merged)
                } else {
                    shouldRetry = true
                }

                val settings = AutonomousThreatCache.loadSettings(applicationContext)
                if (settings.enablePublicSpamPhoneFeeds) {
                    val spamResult = runCatching { PublicSpamPhoneFeedClient.fetchAllPublicFeeds() }.getOrNull()
                    if (spamResult != null && spamResult.numbers.isNotEmpty()) {
                        AutonomousThreatCache.savePublicSpamNumbers(applicationContext, spamResult.numbers)
                    }
                }

                if (settings.autoCheckOtaUpdates) {
                    val otaResult = runCatching {
                        OtaUpdateManager.checkBothSources(
                            githubRepo = settings.otaGithubRepo,
                            driveUrl = settings.otaDriveUrl
                        )
                    }.getOrNull()
                    val newer = otaResult?.availableUpdate
                    if (newer != null) {
                        AutonomousThreatCache.saveCachedOtaRelease(applicationContext, newer)
                        if (AutonomousThreatCache.getLastNotifiedOtaKey(applicationContext) != newer.uniqueVersionKey) {
                            AutonomousThreatCache.setLastNotifiedOtaKey(applicationContext, newer.uniqueVersionKey)
                            ThreatNotificationHelper.notifyOtaUpdate(applicationContext, newer)
                        }
                    } else if (otaResult != null && (otaResult.checkedGitHub || otaResult.checkedDrive) && otaResult.errorMessage == null) {
                        AutonomousThreatCache.saveCachedOtaRelease(applicationContext, null)
                    }
                }
            }.onFailure {
                shouldRetry = true
            }
            jobFinished(params, shouldRetry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        return true
    }

    override fun onDestroy() {
        jobScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_ID = 7401
        private const val SYNC_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours

        fun schedulePeriodicSync(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val component = ComponentName(context, ThreatFeedSyncJobService::class.java)
            val info = JobInfo.Builder(JOB_ID, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(SYNC_INTERVAL_MS)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(info) }
        }
    }
}
