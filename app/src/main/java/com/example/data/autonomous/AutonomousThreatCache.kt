package com.example.data.autonomous

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.data.engine.SmishingAnalyzer
import com.example.data.engine.ThreatDeduplicator
import com.example.data.engine.TrustedDomains
import com.example.data.model.FraudNumberReport
import com.example.data.model.ScamCategory
import com.example.data.model.ThreatEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter

data class AutonomousSettings(
    val autoScanNotifications: Boolean = true,
    val autoScanSms: Boolean = true,
    val autoScanEmail: Boolean = true,
    val autoBlockFraudCalls: Boolean = true,
    val autoSilenceUnverifiedCalls: Boolean = false,
    val autoOpenSafeLinks: Boolean = true,
    val stripUrlTrackers: Boolean = true,
    val useQuad9Dns: Boolean = true,
    val dnsHeuristicBlocking: Boolean = true,
    val autoStartOnBoot: Boolean = true,
    val preferredBrowserPackage: String = "",
    val enablePublicSpamPhoneFeeds: Boolean = false,
    val postCallReportNotification: Boolean = true,
    val appLanguageTag: String = "",
    val minAlertScore: Int = 50,
    val autoBlockThreshold: Int = 75,
    val autoCheckOtaUpdates: Boolean = true,
    val otaGithubRepo: String = "",
    val otaDriveUrl: String = ""
)

data class InstalledBrowser(
    val packageName: String,
    val label: String
)

data class RecentScreenedCall(
    val phoneNumber: String,
    val timestampMillis: Long,
    val stirStatus: String, // AUTHENTICATED, NOT_AUTHENTICATED, UNSUPPORTED
    val outcome: String // allowed, blocked, warned, silenced
)

data class CachedFraudNumber(
    val phoneNumber: String,
    val categoryLabel: String,
    val reason: String,
    val reportCount: Long
)

data class ShieldStatus(
    val notificationAccessEnabled: Boolean = false,
    val callScreeningEnabled: Boolean = false,
    val browserLinkGuardEnabled: Boolean = false,
    val dnsVpnActive: Boolean = false,
    val notificationsPermissionGranted: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val cachedDomainsCount: Int = 0,
    val cachedFraudNumbersCount: Int = 0,
    val publicSpamNumbersCount: Int = 0,
    val publicSpamLastSyncMillis: Long = 0L,
    val recentCallsCount: Int = 0,
    val autonomousDetectionsCount: Int = 0,
    val dnsBlockedCount: Int = 0
)

/**
 * Fast, thread-safe on-disk threat cache backed by SharedPreferences.
 * Enables background OS services (CallScreeningService & NotificationListenerService)
 * to inspect incoming calls, SMS, emails, and links in milliseconds even offline.
 */
object AutonomousThreatCache {

    private const val PREFS_NAME = "miniswg_autonomous_cache"
    private const val KEY_SETTINGS = "auto_settings_json"
    private const val KEY_BLOCKLIST = "blocklist_domains_json"
    private const val KEY_FRAUD_NUMBERS = "fraud_numbers_json"
    private const val KEY_PUBLIC_SPAM_NUMBERS = "public_spam_numbers_json"
    private const val KEY_PUBLIC_SPAM_SYNC_MS = "public_spam_last_sync_ms"
    private const val KEY_RECENT_CALLS = "recent_screened_calls_json"
    private const val KEY_PENDING_EVENTS = "pending_events_json"
    private const val KEY_RECENT_HASHES = "recent_notif_hashes_json"
    private const val KEY_TOTAL_DETECTIONS = "total_auto_detections"
    private const val KEY_DNS_BLOCKED_COUNT = "dns_blocked_count"
    private const val KEY_DARK_MODE_MIRROR = "dark_mode_mirror"
    private const val KEY_DNS_VPN_DESIRED = "dns_vpn_desired"
    private const val KEY_USER_WHITELIST = "user_whitelist_domains_json"
    private const val KEY_TRUSTED_PHONES = "user_trusted_phones_json"
    private const val KEY_OTA_LAST_NOTIFIED_KEY = "ota_last_notified_key"
    private const val KEY_OTA_CACHED_RELEASE = "ota_cached_release_json"

    private const val BLOCKLIST_FILE_NAME = "threat_domains.tsv"
    private const val MAX_CACHED_DOMAINS = 25_000
    private const val MAX_PUBLIC_SPAM_NUMBERS = 10_000
    private const val MAX_RECENT_CALLS = 30
    private const val MAX_PENDING_EVENTS = 100
    private const val MAX_RECENT_HASHES = 60

    const val PREFERRED_BROWSER_ASK = "__ASK__"

    @Volatile
    private var domainMemoryCache: Map<String, String>? = null

    @Volatile
    private var fraudMemoryCache: Map<String, CachedFraudNumber>? = null

    @Volatile
    private var publicSpamMemoryCache: Map<String, CachedFraudNumber>? = null

    @Volatile
    private var userWhitelistMemoryCache: Set<String>? = null

    @Volatile
    private var trustedPhonesMemoryCache: Set<String>? = null

    private val lock = Any()

    private fun appContext(context: Context): Context = context.applicationContext ?: context

    private fun prefs(context: Context) =
        appContext(context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getBlocklistFile(context: Context): File {
        return appContext(context).filesDir.resolve(BLOCKLIST_FILE_NAME)
    }

    fun loadSettings(context: Context): AutonomousSettings {
        val raw = prefs(context).getString(KEY_SETTINGS, null) ?: return AutonomousSettings()
        return runCatching {
            val j = JSONObject(raw)
            AutonomousSettings(
                autoScanNotifications = j.optBoolean("autoScanNotifications", true),
                autoScanSms = j.optBoolean("autoScanSms", true),
                autoScanEmail = j.optBoolean("autoScanEmail", true),
                autoBlockFraudCalls = j.optBoolean("autoBlockFraudCalls", true),
                autoSilenceUnverifiedCalls = j.optBoolean("autoSilenceUnverifiedCalls", false),
                autoOpenSafeLinks = j.optBoolean("autoOpenSafeLinks", true),
                stripUrlTrackers = j.optBoolean("stripUrlTrackers", true),
                useQuad9Dns = j.optBoolean("useQuad9Dns", true),
                dnsHeuristicBlocking = j.optBoolean("dnsHeuristicBlocking", true),
                autoStartOnBoot = j.optBoolean("autoStartOnBoot", true),
                preferredBrowserPackage = j.optString("preferredBrowserPackage", ""),
                enablePublicSpamPhoneFeeds = j.optBoolean("enablePublicSpamPhoneFeeds", false),
                postCallReportNotification = j.optBoolean("postCallReportNotification", true),
                appLanguageTag = j.optString("appLanguageTag", ""),
                minAlertScore = j.optInt("minAlertScore", 50).coerceIn(20, 95),
                autoBlockThreshold = j.optInt("autoBlockThreshold", 75).coerceIn(40, 100),
                autoCheckOtaUpdates = j.optBoolean("autoCheckOtaUpdates", true),
                otaGithubRepo = j.optString("otaGithubRepo", ""),
                otaDriveUrl = j.optString("otaDriveUrl", "")
            )
        }.getOrDefault(AutonomousSettings())
    }

    fun saveSettings(context: Context, settings: AutonomousSettings) {
        val j = JSONObject().apply {
            put("autoScanNotifications", settings.autoScanNotifications)
            put("autoScanSms", settings.autoScanSms)
            put("autoScanEmail", settings.autoScanEmail)
            put("autoBlockFraudCalls", settings.autoBlockFraudCalls)
            put("autoSilenceUnverifiedCalls", settings.autoSilenceUnverifiedCalls)
            put("autoOpenSafeLinks", settings.autoOpenSafeLinks)
            put("stripUrlTrackers", settings.stripUrlTrackers)
            put("useQuad9Dns", settings.useQuad9Dns)
            put("dnsHeuristicBlocking", settings.dnsHeuristicBlocking)
            put("autoStartOnBoot", settings.autoStartOnBoot)
            put("preferredBrowserPackage", settings.preferredBrowserPackage)
            put("enablePublicSpamPhoneFeeds", settings.enablePublicSpamPhoneFeeds)
            put("postCallReportNotification", settings.postCallReportNotification)
            put("appLanguageTag", settings.appLanguageTag)
            put("minAlertScore", settings.minAlertScore.coerceIn(20, 95))
            put("autoBlockThreshold", settings.autoBlockThreshold.coerceIn(40, 100))
            put("autoCheckOtaUpdates", settings.autoCheckOtaUpdates)
            put("otaGithubRepo", settings.otaGithubRepo.trim())
            put("otaDriveUrl", settings.otaDriveUrl.trim())
        }
        prefs(context).edit().putString(KEY_SETTINGS, j.toString()).apply()
    }

    fun getLastNotifiedOtaKey(context: Context): String {
        return prefs(context).getString(KEY_OTA_LAST_NOTIFIED_KEY, "").orEmpty()
    }

    fun setLastNotifiedOtaKey(context: Context, versionKey: String) {
        prefs(context).edit().putString(KEY_OTA_LAST_NOTIFIED_KEY, versionKey).apply()
    }

    fun saveCachedOtaRelease(context: Context, release: OtaReleaseInfo?) {
        if (release == null) {
            prefs(context).edit().remove(KEY_OTA_CACHED_RELEASE).apply()
            return
        }
        val j = JSONObject().apply {
            put("source", release.source.name)
            put("versionCode", release.versionCode)
            put("versionName", release.versionName)
            put("changelog", release.changelog)
            put("downloadUrl", release.downloadUrl)
            put("releasePageUrl", release.releasePageUrl)
            put("sha256", release.sha256)
            put("publishedAt", release.publishedAt)
            put("fileSizeBytes", release.fileSizeBytes)
        }
        prefs(context).edit().putString(KEY_OTA_CACHED_RELEASE, j.toString()).apply()
    }

    fun getCachedOtaRelease(context: Context): OtaReleaseInfo? {
        val raw = prefs(context).getString(KEY_OTA_CACHED_RELEASE, null) ?: return null
        return runCatching {
            val j = JSONObject(raw)
            val src = runCatching { OtaSourceType.valueOf(j.optString("source")) }
                .getOrDefault(OtaSourceType.GITHUB)
            OtaReleaseInfo(
                source = src,
                versionCode = j.optInt("versionCode", 0),
                versionName = j.optString("versionName", ""),
                changelog = j.optString("changelog", ""),
                downloadUrl = j.optString("downloadUrl", ""),
                releasePageUrl = j.optString("releasePageUrl", ""),
                sha256 = j.optString("sha256", ""),
                publishedAt = j.optString("publishedAt", ""),
                fileSizeBytes = j.optLong("fileSizeBytes", 0L)
            )
        }.getOrNull()
    }

    fun getAppLanguageTag(context: Context): String {
        val raw = prefs(context).getString(KEY_SETTINGS, null) ?: return ""
        return runCatching { JSONObject(raw).optString("appLanguageTag", "") }.getOrDefault("")
    }

    fun saveAppLanguageTagSync(context: Context, tag: String) {
        val p = prefs(context)
        val raw = p.getString(KEY_SETTINGS, null)
        val j = if (raw != null) {
            runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
        } else {
            JSONObject()
        }
        j.put("appLanguageTag", tag)
        p.edit().putString(KEY_SETTINGS, j.toString()).commit()
    }

    fun setDnsVpnDesired(context: Context, desired: Boolean) {
        prefs(context).edit().putBoolean(KEY_DNS_VPN_DESIRED, desired).apply()
    }

    fun isDnsVpnDesired(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_DNS_VPN_DESIRED, false)
    }

    fun setDarkModeMirror(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DARK_MODE_MIRROR, enabled).apply()
    }

    fun isDarkModeMirrored(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_DARK_MODE_MIRROR, false)
    }

    fun incrementDnsBlocked(context: Context) {
        val p = prefs(context)
        p.edit().putInt(KEY_DNS_BLOCKED_COUNT, p.getInt(KEY_DNS_BLOCKED_COUNT, 0) + 1).apply()
    }

    /**
     * Conservative zero-day phishing domain check suitable for DNS blocking (minimizes false positives).
     * Blocks only clear combinations: IDN punycode brand spoofing, high-risk TLDs impersonating
     * major brands, or hyphenated/subdomain spoofing with credential lures on untrusted apexes.
     */
    fun checkZeroDayPhishingDomain(domainRaw: String): String? {
        val domain = domainRaw.trim().lowercase().trimEnd('.')
        if (domain.isBlank() || !domain.contains('.')) return null
        if (TrustedDomains.isTrustedPlatform(domain)) return null

        val monitoredBrands = listOf(
            "paypal", "google", "youtube", "microsoft", "apple",
            "amazon", "netflix", "whatsapp", "bbva", "santander",
            "correos", "mercadopago"
        )
        val highRiskTlds = setOf(
            ".xyz", ".top", ".tk", ".ml", ".ga", ".cf", ".gq", ".click", ".zip", ".mov", ".icu", ".buzz", ".loan"
        )
        val lureWords = listOf("login", "signin", "verify", "secure", "account", "wallet", "update", "soporte", "seguridad", "banco", "pago")

        val isPunycode = domain.contains("xn--")
        val hasRiskyTld = highRiskTlds.any { domain.endsWith(it) }
        val registrableDomain = TrustedDomains.extractRegistrableDomain(domain)
        val domainTokens = domain.split('.', '-').filter { it.isNotEmpty() }.toSet()

        for (brand in monitoredBrands) {
            val brandMentioned = brand in domainTokens || (brand.length >= 6 && domain.contains(brand))
            if (!brandMentioned) continue
            if (TrustedDomains.isLegitimateBrandDomain(brand, domain)) return null
            if (isPunycode) return "Suplantación punycode de $brand"
            if (hasRiskyTld) return "TLD de alto riesgo suplantando $brand"
            val brandNotInRegistrable = !registrableDomain.contains(brand)
            if ((domain.contains('-') || brandNotInRegistrable) && lureWords.any { lure -> lure in domainTokens || domain.contains(lure) }) {
                return "Posible phishing de $brand"
            }
        }
        return null
    }

    fun syncUserWhitelist(context: Context, domains: List<String>) {
        val cleaned = domains.map {
            it.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.")
                .substringBefore("/").trimEnd('.')
        }.filter { it.isNotBlank() }.toSet()
        synchronized(lock) {
            userWhitelistMemoryCache = cleaned
        }
        val arr = JSONArray()
        cleaned.forEach { arr.put(it) }
        prefs(context).edit().putString(KEY_USER_WHITELIST, arr.toString()).apply()
    }

    fun addTrustedDomain(context: Context, domainRaw: String): String {
        val clean = domainRaw.trim().lowercase()
            .removePrefix("https://").removePrefix("http://").removePrefix("www.")
            .substringBefore("/").substringBefore(":").trimEnd('.')
        if (clean.isBlank()) return ""
        val current = getUserWhitelist(context).toMutableSet()
        current.add(clean)
        syncUserWhitelist(context, current.toList())
        // Also purge from cached blocklist if previously present
        val map = getBlocklistSnapshot(context)
        if (clean in map) {
            val pruned = map.filterKeys { it != clean }
            synchronized(lock) { domainMemoryCache = pruned }
            runCatching {
                val file = getBlocklistFile(context)
                val tmp = appContext(context).filesDir.resolve("$BLOCKLIST_FILE_NAME.tmp")
                BufferedWriter(OutputStreamWriter(FileOutputStream(tmp), Charsets.UTF_8)).use { writer ->
                    for ((d, s) in pruned) {
                        writer.write(d)
                        writer.write('\t'.code)
                        writer.write(s)
                        writer.newLine()
                    }
                }
                if (tmp.exists()) tmp.renameTo(file)
            }
        }
        return clean
    }

    fun addBlockedDomain(context: Context, domainRaw: String, source: String = "Defensa IA"): String {
        val clean = domainRaw.trim().lowercase()
            .removePrefix("https://").removePrefix("http://").removePrefix("www.")
            .substringBefore("/").substringBefore(":").trimEnd('.')
        if (clean.isBlank() || !clean.contains('.')) return ""
        // Remove from user whitelist if explicitly blocked by user action
        val currentWhitelist = getUserWhitelist(context)
        if (clean in currentWhitelist) {
            syncUserWhitelist(context, currentWhitelist.filterNot { it == clean })
        }
        // Preserve earliest discovery source if already present
        saveBlocklistDomains(context, mapOf(clean to source))
        return clean
    }

    fun getUserWhitelist(context: Context): List<String> {
        userWhitelistMemoryCache?.let { return it.toList() }
        synchronized(lock) {
            userWhitelistMemoryCache?.let { return it.toList() }
            val raw = prefs(context).getString(KEY_USER_WHITELIST, null) ?: return emptyList()
            val set = LinkedHashSet<String>()
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim().lowercase()
                    if (item.isNotBlank()) set.add(item)
                }
            }
            userWhitelistMemoryCache = set
            return set.toList()
        }
    }

    fun getCombinedWhitelist(context: Context): List<String> {
        return getUserWhitelist(context)
    }

    fun isDomainTrusted(context: Context, domainRaw: String): Boolean {
        val domain = domainRaw.trim().lowercase().removePrefix("www.").trimEnd('.')
        if (domain.isBlank()) return false
        return TrustedDomains.isTrustedPlatform(domain, getUserWhitelist(context))
    }

    fun addTrustedPhone(context: Context, rawPhone: String): String {
        val e164 = SmishingAnalyzer.normalizeToE164(rawPhone)
        val key = e164.ifBlank { rawPhone.trim() }
        if (key.isBlank()) return ""
        val updated = (getTrustedPhonesSnapshot(context) + key).toSet()
        synchronized(lock) {
            trustedPhonesMemoryCache = updated
        }
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        prefs(context).edit().putString(KEY_TRUSTED_PHONES, arr.toString()).apply()
        return key
    }

    fun getTrustedPhonesSnapshot(context: Context): Set<String> {
        trustedPhonesMemoryCache?.let { return it }
        synchronized(lock) {
            trustedPhonesMemoryCache?.let { return it }
            val raw = prefs(context).getString(KEY_TRUSTED_PHONES, null) ?: return emptySet()
            val set = LinkedHashSet<String>()
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    if (item.isNotBlank()) set.add(item)
                }
            }
            trustedPhonesMemoryCache = set
            return set
        }
    }

    fun isPhoneTrusted(context: Context, rawPhone: String): Boolean {
        val trusted = getTrustedPhonesSnapshot(context)
        if (trusted.isEmpty()) return false
        val e164 = SmishingAnalyzer.normalizeToE164(rawPhone)
        return rawPhone.trim() in trusted || (e164.isNotBlank() && e164 in trusted)
    }

    fun saveBlocklistDomains(context: Context, map: Map<String, String>) {
        if (map.isEmpty()) return
        // Merge with existing snapshot: prioritize earliest discovery source (putIfAbsent)
        val existing = getBlocklistSnapshot(context)
        val merged = LinkedHashMap<String, String>(maxOf(existing.size + map.size, 64))
        merged.putAll(existing)
        for ((domain, source) in map) {
            val clean = domain.trim().lowercase().trimEnd('.')
            if (clean.isEmpty() || TrustedDomains.isProtectedFromDomainBlocklist(clean)) continue
            if (!merged.containsKey(clean)) {
                merged[clean] = source
            }
        }

        val capped = LinkedHashMap<String, String>(MAX_CACHED_DOMAINS)
        var count = 0
        for ((domain, source) in merged) {
            capped[domain] = source
            count++
            if (count >= MAX_CACHED_DOMAINS) break
        }

        synchronized(lock) {
            domainMemoryCache = capped
        }

        // Stream to flat TSV file with atomic rename to avoid SharedPreferences XML memory bloat
        writeBlocklistFile(context, capped)
        // Recover memory: purge large legacy XML key from SharedPreferences if previously set
        prefs(context).edit().remove(KEY_BLOCKLIST).apply()
    }

    private fun writeBlocklistFile(context: Context, entries: Map<String, String>) {
        runCatching {
            val ctx = appContext(context)
            val file = getBlocklistFile(ctx)
            val tmp = ctx.filesDir.resolve("$BLOCKLIST_FILE_NAME.tmp")
            BufferedWriter(OutputStreamWriter(FileOutputStream(tmp), Charsets.UTF_8)).use { writer ->
                for ((d, s) in entries) {
                    writer.write(d)
                    writer.write('\t'.code)
                    writer.write(s)
                    writer.newLine()
                }
            }
            if (tmp.exists()) {
                tmp.renameTo(file)
            }
        }
    }

    fun getBlocklistSnapshot(context: Context): Map<String, String> {
        domainMemoryCache?.let { return it }
        synchronized(lock) {
            domainMemoryCache?.let { return it }
            val file = getBlocklistFile(context)
            val map = HashMap<String, String>()

            if (file.exists() && file.length() > 0) {
                runCatching {
                    BufferedReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8)).use { reader ->
                        var line = reader.readLine()
                        while (line != null) {
                            val trimmed = line.trim()
                            if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                                val tabIdx = trimmed.indexOf('\t')
                                if (tabIdx != -1) {
                                    val d = trimmed.substring(0, tabIdx).trim().lowercase().trimEnd('.')
                                    val s = trimmed.substring(tabIdx + 1).trim()
                                    if (d.isNotEmpty() && !TrustedDomains.isProtectedFromDomainBlocklist(d)) {
                                        map[d] = if (s.isNotEmpty()) s else "feed"
                                    }
                                } else {
                                    val d = trimmed.lowercase().trimEnd('.')
                                    if (d.isNotEmpty() && !TrustedDomains.isProtectedFromDomainBlocklist(d)) {
                                        map[d] = "feed"
                                    }
                                }
                            }
                            line = reader.readLine()
                        }
                    }
                }
            } else {
                // One-time backward-compatible migration from legacy SharedPreferences (no recursion!)
                val raw = prefs(context).getString(KEY_BLOCKLIST, null)
                if (!raw.isNullOrBlank()) {
                    runCatching {
                        val j = JSONObject(raw)
                        val keys = j.keys()
                        while (keys.hasNext()) {
                            val k = keys.next().trim().lowercase().trimEnd('.')
                            if (k.isNotEmpty() && !TrustedDomains.isProtectedFromDomainBlocklist(k)) {
                                map[k] = j.optString(k, "feed")
                            }
                        }
                    }
                    if (map.isNotEmpty()) {
                        val capped = LinkedHashMap<String, String>()
                        var count = 0
                        for ((d, s) in map) {
                            capped[d] = s
                            count++
                            if (count >= MAX_CACHED_DOMAINS) break
                        }
                        domainMemoryCache = capped
                        writeBlocklistFile(context, capped)
                        prefs(context).edit().remove(KEY_BLOCKLIST).apply()
                        return capped
                    }
                }
            }
            domainMemoryCache = map
            return map
        }
    }

    fun findBlockedDomainSource(context: Context, domainRaw: String): String? {
        val domain = domainRaw.trim().lowercase().trimEnd('.')
        if (domain.isBlank()) return null
        if (isDomainTrusted(context, domain)) return null
        val map = getBlocklistSnapshot(context)
        if (map.isEmpty()) return null
        map[domain]?.let { return it }
        val labels = domain.split('.')
        for (i in 1 until labels.size - 1) {
            val parent = labels.subList(i, labels.size).joinToString(".")
            if (TrustedDomains.isWildcardProtectedParent(parent)) continue
            map[parent]?.let { return it }
        }
        return null
    }

    fun saveFraudNumbers(context: Context, reports: List<FraudNumberReport>) {
        val map = LinkedHashMap<String, CachedFraudNumber>()
        val arr = JSONArray()
        for (r in reports) {
            val e164 = SmishingAnalyzer.normalizeToE164(r.phoneNumber)
            if (e164.isBlank()) continue
            val catLabel = enumValues<ScamCategory>()
                .firstOrNull { it.name == r.scamCategory }?.label ?: "Fraude reportado"
            val entry = CachedFraudNumber(
                phoneNumber = e164,
                categoryLabel = catLabel,
                reason = r.reason.take(120),
                reportCount = r.reportCount
            )
            val existing = map[e164]
            if (existing == null || entry.reportCount > existing.reportCount) {
                map[e164] = entry
            }
        }
        for (entry in map.values) {
            arr.put(JSONObject().apply {
                put("p", entry.phoneNumber)
                put("c", entry.categoryLabel)
                put("r", entry.reason)
                put("n", entry.reportCount)
            })
        }
        synchronized(lock) {
            fraudMemoryCache = map
        }
        prefs(context).edit().putString(KEY_FRAUD_NUMBERS, arr.toString()).apply()
    }

    fun getFraudNumbersSnapshot(context: Context): Map<String, CachedFraudNumber> {
        fraudMemoryCache?.let { return it }
        synchronized(lock) {
            fraudMemoryCache?.let { return it }
            val raw = prefs(context).getString(KEY_FRAUD_NUMBERS, null) ?: return emptyMap()
            val map = HashMap<String, CachedFraudNumber>()
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val phone = o.optString("p")
                    if (phone.isBlank()) continue
                    map[phone] = CachedFraudNumber(
                        phoneNumber = phone,
                        categoryLabel = o.optString("c", "Fraude reportado"),
                        reason = o.optString("r", ""),
                        reportCount = o.optLong("n", 1L)
                    )
                }
            }
            fraudMemoryCache = map
            return map
        }
    }

    fun savePublicSpamNumbers(context: Context, numbers: Map<String, CachedFraudNumber>) {
        if (numbers.isEmpty()) return
        val capped = LinkedHashMap<String, CachedFraudNumber>()
        val arr = JSONArray()
        var count = 0
        for ((e164, entry) in numbers) {
            if (e164.isBlank()) continue
            capped[e164] = entry
            arr.put(JSONObject().apply {
                put("p", entry.phoneNumber)
                put("c", entry.categoryLabel)
                put("r", entry.reason)
                put("n", entry.reportCount)
            })
            count++
            if (count >= MAX_PUBLIC_SPAM_NUMBERS) break
        }
        synchronized(lock) {
            publicSpamMemoryCache = capped
        }
        prefs(context).edit()
            .putString(KEY_PUBLIC_SPAM_NUMBERS, arr.toString())
            .putLong(KEY_PUBLIC_SPAM_SYNC_MS, System.currentTimeMillis())
            .apply()
    }

    fun getPublicSpamNumbersSnapshot(context: Context): Map<String, CachedFraudNumber> {
        publicSpamMemoryCache?.let { return it }
        synchronized(lock) {
            publicSpamMemoryCache?.let { return it }
            val raw = prefs(context).getString(KEY_PUBLIC_SPAM_NUMBERS, null) ?: return emptyMap()
            val map = HashMap<String, CachedFraudNumber>()
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val phone = o.optString("p")
                    if (phone.isBlank()) continue
                    map[phone] = CachedFraudNumber(
                        phoneNumber = phone,
                        categoryLabel = o.optString("c", "Spam público"),
                        reason = o.optString("r", ""),
                        reportCount = o.optLong("n", 1L)
                    )
                }
            }
            publicSpamMemoryCache = map
            return map
        }
    }

    fun clearPublicSpamNumbers(context: Context) {
        synchronized(lock) {
            publicSpamMemoryCache = emptyMap()
        }
        prefs(context).edit()
            .remove(KEY_PUBLIC_SPAM_NUMBERS)
            .remove(KEY_PUBLIC_SPAM_SYNC_MS)
            .apply()
    }

    fun recordRecentScreenedCall(context: Context, call: RecentScreenedCall) {
        if (call.phoneNumber.isBlank()) return
        synchronized(lock) {
            val p = prefs(context)
            val existing = getRecentScreenedCalls(context)
                .filterNot {
                    it.phoneNumber == call.phoneNumber &&
                        kotlin.math.abs(it.timestampMillis - call.timestampMillis) < 10_000L
                }
            val updated = (listOf(call) + existing).take(MAX_RECENT_CALLS)
            val arr = JSONArray()
            updated.forEach { c ->
                arr.put(JSONObject().apply {
                    put("p", c.phoneNumber)
                    put("t", c.timestampMillis)
                    put("s", c.stirStatus)
                    put("o", c.outcome)
                })
            }
            p.edit().putString(KEY_RECENT_CALLS, arr.toString()).apply()
        }
    }

    fun getRecentScreenedCalls(context: Context): List<RecentScreenedCall> {
        val raw = prefs(context).getString(KEY_RECENT_CALLS, null) ?: return emptyList()
        val list = mutableListOf<RecentScreenedCall>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val phone = o.optString("p")
                if (phone.isBlank()) continue
                list.add(
                    RecentScreenedCall(
                        phoneNumber = phone,
                        timestampMillis = o.optLong("t", 0L),
                        stirStatus = o.optString("s", "UNSUPPORTED"),
                        outcome = o.optString("o", "allowed")
                    )
                )
            }
        }
        return list
    }

    fun clearRecentScreenedCalls(context: Context) {
        prefs(context).edit().remove(KEY_RECENT_CALLS).apply()
    }

    fun findFraudNumber(context: Context, rawPhone: String): CachedFraudNumber? {
        if (isPhoneTrusted(context, rawPhone)) return null
        val e164 = SmishingAnalyzer.normalizeToE164(rawPhone)
        if (e164.isBlank()) return null
        val communityMatch = lookupPhoneInMap(getFraudNumbersSnapshot(context), e164, rawPhone)
        if (communityMatch != null) return communityMatch
        // Optional public spam/robocall feeds (FTC DNC Top 5,000 + AI-Number-Blocklist)
        if (loadSettings(context).enablePublicSpamPhoneFeeds) {
            return lookupPhoneInMap(getPublicSpamNumbersSnapshot(context), e164, rawPhone)
        }
        return null
    }

    private fun lookupPhoneInMap(
        map: Map<String, CachedFraudNumber>,
        e164: String,
        rawPhone: String
    ): CachedFraudNumber? {
        if (map.isEmpty()) return null
        map[e164]?.let { return it }
        val trimmed = rawPhone.trim()
        // Only apply local 9-digit suffix matching when caller has no explicit international prefix,
        // preventing cross-country false positives (e.g. Spain +34 vs US +1 numbers).
        if (!trimmed.startsWith("+") && !trimmed.startsWith("00")) {
            val digits = trimmed.filter { it.isDigit() }
            if (digits.length >= 9) {
                val tail = digits.takeLast(9)
                return map.values.firstOrNull { it.phoneNumber.filter { c -> c.isDigit() }.endsWith(tail) }
            }
        }
        return null
    }

    fun markHashIfNew(context: Context, hash: String): Boolean {
        synchronized(lock) {
            val p = prefs(context)
            val arr = runCatching { JSONArray(p.getString(KEY_RECENT_HASHES, "[]")) }
                .getOrDefault(JSONArray())
            val list = ArrayList<String>(arr.length() + 1)
            for (i in 0 until arr.length()) {
                val item = arr.optString(i)
                if (item == hash) return false
                if (item.isNotBlank()) list.add(item)
            }
            list.add(hash)
            val trimmed = list.takeLast(MAX_RECENT_HASHES)
            val out = JSONArray()
            trimmed.forEach { out.put(it) }
            p.edit().putString(KEY_RECENT_HASHES, out.toString()).apply()
            return true
        }
    }

    fun enqueueEvent(context: Context, event: ThreatEvent) {
        synchronized(lock) {
            val p = prefs(context)
            val raw = p.getString(KEY_PENDING_EVENTS, null)
            val existingEvents = mutableListOf<ThreatEvent>()
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        existingEvents.add(
                            ThreatEvent(
                                id = o.optString("id"),
                                timestampMillis = o.optLong("ts", System.currentTimeMillis()),
                                target = o.optString("target"),
                                threatType = o.optString("type"),
                                severity = o.optString("severity", "medium"),
                                action = o.optString("action", "warned"),
                                score = o.optDouble("score", 0.0),
                                source = o.optString("source", "Protección Autónoma"),
                                reason = o.optString("reason", "")
                            )
                        )
                    }
                }
            }

            // Deduplicate event using oldest-precedence rule: prevents duplicate threats from inflating detections
            val (updatedList, isNewUniqueThreat) = ThreatDeduplicator.mergeSingleEvent(existingEvents, event)
            val capped = updatedList.take(MAX_PENDING_EVENTS)
            val outArr = JSONArray()
            for (ev in capped) {
                outArr.put(JSONObject().apply {
                    put("id", ev.id)
                    put("ts", ev.timestampMillis)
                    put("target", ev.target)
                    put("type", ev.threatType)
                    put("severity", ev.severity)
                    put("action", ev.action)
                    put("score", ev.score)
                    put("source", ev.source)
                    put("reason", ev.reason)
                })
            }

            val editor = p.edit().putString(KEY_PENDING_EVENTS, outArr.toString())
            if (isNewUniqueThreat) {
                val totalDetections = p.getInt(KEY_TOTAL_DETECTIONS, 0) + 1
                editor.putInt(KEY_TOTAL_DETECTIONS, totalDetections)
            }
            editor.apply()
        }
    }

    fun drainPendingEvents(context: Context): List<ThreatEvent> {
        synchronized(lock) {
            val p = prefs(context)
            val raw = p.getString(KEY_PENDING_EVENTS, null) ?: return emptyList()
            val list = mutableListOf<ThreatEvent>()
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    list.add(
                        ThreatEvent(
                            id = o.optString("id"),
                            timestampMillis = o.optLong("ts", System.currentTimeMillis()),
                            target = o.optString("target"),
                            threatType = o.optString("type"),
                            severity = o.optString("severity", "medium"),
                            action = o.optString("action", "warned"),
                            score = o.optDouble("score", 0.0),
                            source = o.optString("source", "Protección Autónoma"),
                            reason = o.optString("reason", "")
                        )
                    )
                }
            }
            if (list.isNotEmpty()) {
                p.edit().remove(KEY_PENDING_EVENTS).apply()
            }
            return ThreatDeduplicator.deduplicateThreatList(list)
        }
    }

    fun getShieldStatus(context: Context): ShieldStatus {
        val p = prefs(context)
        return ShieldStatus(
            notificationAccessEnabled = isNotificationAccessEnabled(context),
            callScreeningEnabled = isCallScreeningRoleHeld(context),
            browserLinkGuardEnabled = isBrowserRoleHeld(context),
            dnsVpnActive = MiniSwgDnsVpnService.isRunning,
            notificationsPermissionGranted = areNotificationsAllowed(context),
            batteryUnrestricted = isIgnoringBatteryOptimizations(context),
            cachedDomainsCount = getBlocklistSnapshot(context).size,
            cachedFraudNumbersCount = getFraudNumbersSnapshot(context).size,
            publicSpamNumbersCount = getPublicSpamNumbersSnapshot(context).size,
            publicSpamLastSyncMillis = p.getLong(KEY_PUBLIC_SPAM_SYNC_MS, 0L),
            recentCallsCount = getRecentScreenedCalls(context).size,
            autonomousDetectionsCount = p.getInt(KEY_TOTAL_DETECTIONS, 0),
            dnsBlockedCount = p.getInt(KEY_DNS_BLOCKED_COUNT, 0)
        )
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(android.os.PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun createVpnSettingsIntent(): Intent {
        return Intent(Settings.ACTION_VPN_SETTINGS)
    }

    fun createBatteryOptimizationSettingsIntent(): Intent {
        return Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }

    fun createAutostartSettingsIntent(context: Context): Intent {
        val oemIntents = listOf(
            // Xiaomi / MIUI / HyperOS
            Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
            Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.powercenter.PowerSettings")),
            // Huawei / Honor
            Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")),
            Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")),
            // Samsung
            Intent().setComponent(ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity")),
            Intent().setComponent(ComponentName("com.samsung.android.sm", "com.samsung.android.sm.ui.battery.BatteryActivity")),
            // Oppo / Realme / ColorOS
            Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")),
            // Vivo / iQOO
            Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")),
            Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"))
        )

        for (intent in oemIntents) {
            if (context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null) {
                intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                return intent
            }
        }

        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
    }

    fun isBrowserRoleHeld(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java) ?: return false
            roleManager.isRoleAvailable(RoleManager.ROLE_BROWSER) &&
                roleManager.isRoleHeld(RoleManager.ROLE_BROWSER)
        } else {
            val probe = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"))
            val resolved = context.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
            resolved?.activityInfo?.packageName == context.packageName
        }
    }

    fun createBrowserRoleRequestIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                return roleManager.createRequestRoleIntent(RoleManager.ROLE_BROWSER)
            }
        }
        return Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
    }

    /**
     * Dynamically discovers all installed browsers (including OEM browsers such as Mi Browser,
     * Samsung Internet, Huawei Browser, etc.) using the narrow https ACTION_VIEW <queries> entry
     * in AndroidManifest.xml — zero QUERY_ALL_PACKAGES permission required.
     */
    fun queryInstalledBrowsers(context: Context): List<InstalledBrowser> {
        val pm = context.packageManager
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        val matches = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                probe,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(probe, PackageManager.MATCH_ALL)
        }
        val seen = LinkedHashMap<String, InstalledBrowser>()
        for (info in matches) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || pkg in seen) continue
            val label = runCatching { info.loadLabel(pm).toString().trim() }
                .getOrNull()
                ?.takeIf { it.isNotBlank() } ?: pkg
            seen[pkg] = InstalledBrowser(packageName = pkg, label = label)
        }
        return seen.values.sortedBy { it.label.lowercase() }
    }

    fun getPreferredBrowserLabel(context: Context, preferredPkg: String): String {
        return when (preferredPkg) {
            PREFERRED_BROWSER_ASK -> "Preguntar siempre"
            "" -> "Automático"
            else -> queryInstalledBrowsers(context)
                .firstOrNull { it.packageName == preferredPkg }
                ?.label ?: "Automático"
        }
    }

    fun isNotificationAccessEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val expected = ComponentName(context, MiniSwgNotificationListener::class.java).flattenToString()
        val expectedShort = ComponentName(context, MiniSwgNotificationListener::class.java).flattenToShortString()
        return flat.split(':').any { it == expected || it == expectedShort }
    }

    fun isCallScreeningRoleHeld(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val roleManager = context.getSystemService(RoleManager::class.java) ?: return false
        return roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
            roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
    }

    fun areNotificationsAllowed(context: Context): Boolean {
        val permOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return permOk && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun createCallScreeningRequestIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val roleManager = context.getSystemService(RoleManager::class.java) ?: return null
        if (!roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) return null
        return roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
    }

    fun createNotificationAccessIntent(): Intent {
        return Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }

    fun createAppNotificationSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    }
}
