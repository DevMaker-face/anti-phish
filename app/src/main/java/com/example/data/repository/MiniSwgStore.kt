package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppSettings
import com.example.data.model.DnsConfig
import com.example.data.model.ThreatEvent
import com.example.data.model.ThreatFeed
import com.example.data.model.TlsConfig
import com.example.data.model.ZeroDayCve
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.miniSwgDataStore: DataStore<Preferences> by preferencesDataStore(name = "mini_swg_prefs")

class MiniSwgStore(private val context: Context) {

    private object Keys {
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val DNS_ENABLED = booleanPreferencesKey("dns_enabled")
        val DNS_UPSTREAM = stringPreferencesKey("dns_upstream")
        val DNS_THRESHOLD = intPreferencesKey("dns_block_threshold")
        val DNS_WHITELIST = stringPreferencesKey("dns_whitelist")
        val TLS_STRICT_CHECK = booleanPreferencesKey("tls_strict_check")
        val TLS_PINNING = stringPreferencesKey("tls_pinning")
        val THREATS_JSON = stringPreferencesKey("threats_json")
        val TOTAL_SCANS = intPreferencesKey("total_queries")
        val BLOCKED_COUNT = intPreferencesKey("blocked_count")
        val THREATS_COUNT = intPreferencesKey("threats_count")
        val FEEDS_JSON = stringPreferencesKey("feeds_json")
        val BLOCKLIST_COUNT = intPreferencesKey("blocklist_count")
        val ZERO_DAYS_JSON = stringPreferencesKey("zero_days_json")
    }

    val settingsFlow: Flow<AppSettings> = context.miniSwgDataStore.data.map { prefs ->
        val defaultDns = DnsConfig()
        val defaultTls = TlsConfig()
        AppSettings(
            darkMode = prefs[Keys.DARK_MODE] ?: false,
            dns = DnsConfig(
                enabled = prefs[Keys.DNS_ENABLED] ?: defaultDns.enabled,
                upstreamDns = prefs[Keys.DNS_UPSTREAM]?.split("\n")?.map { it.trim() }?.filter { it.isNotEmpty() }
                    ?: defaultDns.upstreamDns,
                blockThreshold = prefs[Keys.DNS_THRESHOLD] ?: defaultDns.blockThreshold,
                whitelist = prefs[Keys.DNS_WHITELIST]?.split("\n")?.map { it.trim() }?.filter { it.isNotEmpty() }
                    ?: defaultDns.whitelist
            ),
            tls = TlsConfig(
                strictCertCheck = prefs[Keys.TLS_STRICT_CHECK] ?: defaultTls.strictCertCheck,
                pinningExceptions = prefs[Keys.TLS_PINNING]?.split("\n")?.map { it.trim() }?.filter { it.isNotEmpty() }
                    ?: defaultTls.pinningExceptions
            )
        )
    }

    suspend fun saveSettings(settings: AppSettings) {
        context.miniSwgDataStore.edit { prefs ->
            prefs[Keys.DARK_MODE] = settings.darkMode
            prefs[Keys.DNS_ENABLED] = settings.dns.enabled
            prefs[Keys.DNS_UPSTREAM] = settings.dns.upstreamDns.joinToString("\n")
            prefs[Keys.DNS_THRESHOLD] = settings.dns.blockThreshold
            prefs[Keys.DNS_WHITELIST] = settings.dns.whitelist.joinToString("\n")
            prefs[Keys.TLS_STRICT_CHECK] = settings.tls.strictCertCheck
            prefs[Keys.TLS_PINNING] = settings.tls.pinningExceptions.joinToString("\n")
        }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.miniSwgDataStore.edit { it[Keys.DARK_MODE] = enabled }
    }

    suspend fun loadThreats(): List<ThreatEvent> {
        val raw = context.miniSwgDataStore.data.first()[Keys.THREATS_JSON].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val targetVal = obj.optString("target").ifBlank { obj.optString("domain") }
                ThreatEvent(
                    id = obj.optString("id"),
                    timestampMillis = obj.optLong("timestampMillis"),
                    target = targetVal,
                    threatType = obj.optString("threatType"),
                    severity = obj.optString("severity"),
                    action = obj.optString("action"),
                    score = obj.optDouble("score", 0.0),
                    source = obj.optString("source").ifBlank { obj.optString("sourceIp", "Local Engine") },
                    reason = obj.optString("reason")
                )
            }
        }.getOrDefault(emptyList())
    }

    suspend fun saveThreats(events: List<ThreatEvent>) {
        val arr = JSONArray()
        events.take(200).forEach { ev ->
            arr.put(JSONObject().apply {
                put("id", ev.id)
                put("timestampMillis", ev.timestampMillis)
                put("target", ev.target)
                put("threatType", ev.threatType)
                put("severity", ev.severity)
                put("action", ev.action)
                put("score", ev.score)
                put("source", ev.source)
                put("reason", ev.reason)
            })
        }
        context.miniSwgDataStore.edit { it[Keys.THREATS_JSON] = arr.toString() }
    }

    suspend fun loadCounters(): Triple<Int, Int, Int> {
        val prefs = context.miniSwgDataStore.data.first()
        return Triple(
            prefs[Keys.TOTAL_SCANS] ?: 0,
            prefs[Keys.BLOCKED_COUNT] ?: 0,
            prefs[Keys.THREATS_COUNT] ?: 0
        )
    }

    suspend fun saveCounters(total: Int, blocked: Int, threats: Int) {
        context.miniSwgDataStore.edit { prefs ->
            prefs[Keys.TOTAL_SCANS] = total
            prefs[Keys.BLOCKED_COUNT] = blocked
            prefs[Keys.THREATS_COUNT] = threats
        }
    }

    suspend fun saveFeedsMeta(feeds: List<ThreatFeed>, blocklistCount: Int) {
        val arr = JSONArray()
        feeds.forEach { f ->
            arr.put(JSONObject().apply {
                put("name", f.name)
                put("lastSyncMillis", f.lastSyncMillis ?: -1L)
                put("entryCount", f.entryCount)
                put("status", f.status)
                put("errorMessage", f.errorMessage.orEmpty())
            })
        }
        context.miniSwgDataStore.edit {
            it[Keys.FEEDS_JSON] = arr.toString()
            it[Keys.BLOCKLIST_COUNT] = blocklistCount
        }
    }

    suspend fun loadFeedsMeta(defaults: List<ThreatFeed>): Pair<List<ThreatFeed>, Int> {
        val prefs = context.miniSwgDataStore.data.first()
        val raw = prefs[Keys.FEEDS_JSON].orEmpty()
        val count = prefs[Keys.BLOCKLIST_COUNT] ?: 0
        if (raw.isBlank()) return defaults to count
        return runCatching {
            val arr = JSONArray(raw)
            val metaByName = (0 until arr.length()).associate { idx ->
                val obj = arr.getJSONObject(idx)
                obj.getString("name") to obj
            }
            val merged = defaults.map { feed ->
                val meta = metaByName[feed.name] ?: return@map feed
                val ts = meta.optLong("lastSyncMillis", -1L).takeIf { it > 0L }
                feed.copy(
                    lastSyncMillis = ts,
                    entryCount = meta.optInt("entryCount", 0),
                    status = meta.optString("status", "idle"),
                    errorMessage = meta.optString("errorMessage").takeIf { it.isNotBlank() }
                )
            }
            merged to count
        }.getOrDefault(defaults to count)
    }

    suspend fun saveZeroDays(cves: List<ZeroDayCve>) {
        val arr = JSONArray()
        cves.take(150).forEach { c ->
            arr.put(JSONObject().apply {
                put("cveId", c.cveId)
                put("vendorProject", c.vendorProject)
                put("product", c.product)
                put("vulnerabilityName", c.vulnerabilityName)
                put("dateAdded", c.dateAdded)
                put("shortDescription", c.shortDescription)
                put("requiredAction", c.requiredAction)
                put("dueDate", c.dueDate)
                put("knownRansomware", c.knownRansomwareCampaignUse)
                put("cwes", JSONArray(c.cwes))
            })
        }
        context.miniSwgDataStore.edit { it[Keys.ZERO_DAYS_JSON] = arr.toString() }
    }

    suspend fun loadZeroDays(): List<ZeroDayCve> {
        val raw = context.miniSwgDataStore.data.first()[Keys.ZERO_DAYS_JSON].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val o = arr.optJSONObject(idx) ?: return@mapNotNull null
                val cwesArr = o.optJSONArray("cwes")
                val cwes = if (cwesArr != null) {
                    (0 until cwesArr.length()).mapNotNull { cwesArr.optString(it).takeIf { s -> s.isNotBlank() } }
                } else emptyList()
                ZeroDayCve(
                    cveId = o.optString("cveId"),
                    vendorProject = o.optString("vendorProject"),
                    product = o.optString("product"),
                    vulnerabilityName = o.optString("vulnerabilityName"),
                    dateAdded = o.optString("dateAdded"),
                    shortDescription = o.optString("shortDescription"),
                    requiredAction = o.optString("requiredAction"),
                    dueDate = o.optString("dueDate"),
                    knownRansomwareCampaignUse = o.optBoolean("knownRansomware", false),
                    cwes = cwes
                )
            }
        }.getOrDefault(emptyList())
    }
}
