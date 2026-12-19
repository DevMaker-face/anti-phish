package com.example.data.repository

import com.example.data.engine.ReputationEngine
import com.example.data.model.ThreatFeed
import com.example.data.model.ZeroDayCve
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches live 100% public, zero-API-key threat intelligence directly on-device:
 * - CISA Known Exploited Vulnerabilities (KEV) JSON catalog (zero-days & CVEs)
 * - OpenPhish, Phishing Army, Phishing.Database (phishing domains & URLs)
 * - URLhaus public text feed, Feodo Tracker, SSLBL, Blocklist.de (malware, botnets, attacking IPs)
 *
 * No API keys or user registration are required anywhere in the threat intelligence layer.
 */
object MiniSwgNetworkClient {

    const val CISA_KEV_URL =
        "https://www.cisa.gov/sites/default/files/feeds/known_exploited_vulnerabilities.json"

    val defaultFeeds: List<ThreatFeed> = listOf(
        ThreatFeed(
            name = "cisa_kev",
            url = CISA_KEV_URL,
            format = "json",
            refreshLabel = "12h",
            tags = listOf("zero-day", "cve", "ransomware")
        ),
        ThreatFeed(
            name = "openphish",
            url = "https://openphish.com/feed.txt",
            format = "txt",
            refreshLabel = "6h",
            tags = listOf("phishing", "tiempo-real")
        ),
        ThreatFeed(
            name = "phishing_army",
            url = "https://phishing.army/download/phishing_army_blocklist.txt",
            format = "txt",
            refreshLabel = "6h",
            tags = listOf("phishing", "dominios")
        ),
        ThreatFeed(
            name = "phishing_database",
            url = "https://raw.githubusercontent.com/mitchellkrogza/Phishing.Database/master/phishing-domains-ACTIVE.txt",
            format = "txt",
            refreshLabel = "12h",
            tags = listOf("phishing", "comunidad")
        ),
        ThreatFeed(
            name = "urlhaus_public",
            url = "https://urlhaus.abuse.ch/downloads/text_online/",
            format = "txt",
            refreshLabel = "1h",
            tags = listOf("malware", "urls")
        ),
        ThreatFeed(
            name = "feodo_tracker",
            url = "https://feodotracker.abuse.ch/downloads/ipblocklist.txt",
            format = "txt",
            refreshLabel = "1h",
            tags = listOf("botnet", "c2", "ip")
        ),
        ThreatFeed(
            name = "sslbl",
            url = "https://sslbl.abuse.ch/blacklist/sslipblacklist.txt",
            format = "txt",
            refreshLabel = "1h",
            tags = listOf("ssl", "malware", "ip")
        ),
        ThreatFeed(
            name = "blocklist_de",
            url = "https://lists.blocklist.de/lists/all.txt",
            format = "txt",
            refreshLabel = "6h",
            tags = listOf("ataques", "abuso", "ip")
        )
    )

    suspend fun fetchCisaKev(limit: Int = 120): Result<List<ZeroDayCve>> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(CISA_KEV_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mini-SWG-Android/1.1")
                setRequestProperty("Accept", "application/json")
                connectTimeout = 9000
                readTimeout = 14000
            }
            try {
                if (conn.responseCode !in 200..299) {
                    error("CISA KEV respondió HTTP ${conn.responseCode}")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                val vulns = root.optJSONArray("vulnerabilities") ?: error("Formato CISA KEV inválido")
                val list = mutableListOf<ZeroDayCve>()
                for (i in 0 until vulns.length()) {
                    val v = vulns.optJSONObject(i) ?: continue
                    val cwesArr = v.optJSONArray("cwes")
                    val cwes = if (cwesArr != null) {
                        (0 until cwesArr.length()).mapNotNull { cwesArr.optString(it).takeIf { s -> s.isNotBlank() } }
                    } else emptyList()
                    list.add(
                        ZeroDayCve(
                            cveId = v.optString("cveID"),
                            vendorProject = v.optString("vendorProject"),
                            product = v.optString("product"),
                            vulnerabilityName = v.optString("vulnerabilityName"),
                            dateAdded = v.optString("dateAdded"),
                            shortDescription = v.optString("shortDescription"),
                            requiredAction = v.optString("requiredAction"),
                            dueDate = v.optString("dueDate"),
                            knownRansomwareCampaignUse = v.optString("knownRansomwareCampaignUse")
                                .equals("Known", ignoreCase = true),
                            cwes = cwes
                        )
                    )
                }
                list.sortedByDescending { it.dateAdded }.take(limit)
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun syncFeed(feed: ThreatFeed): Pair<ThreatFeed, Map<String, String>> = withContext(Dispatchers.IO) {
        if (feed.name == "cisa_kev") {
            val res = fetchCisaKev(120)
            return@withContext res.fold(
                onSuccess = { list ->
                    feed.copy(
                        lastSyncMillis = System.currentTimeMillis(),
                        entryCount = list.size,
                        status = "ok",
                        errorMessage = null
                    ) to emptyMap()
                },
                onFailure = { err ->
                    feed.copy(
                        status = "error",
                        errorMessage = err.message ?: "Error consultando CISA KEV"
                    ) to emptyMap()
                }
            )
        }

        val indicators = mutableMapOf<String, String>()
        try {
            val conn = (URL(feed.url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mini-SWG-ThreatSync/1.1")
                connectTimeout = 8000
                readTimeout = 12000
            }
            try {
                val code = conn.responseCode
                if (code != 200) {
                    return@withContext feed.copy(
                        status = "error",
                        errorMessage = "Temporalmente no disponible (HTTP $code)"
                    ) to emptyMap()
                }
                BufferedReader(InputStreamReader(conn.inputStream)).use { reader ->
                    var lineCount = 0
                    while (lineCount < 5000) {
                        val rawLine = reader.readLine() ?: break
                        val line = rawLine.trim()
                        if (line.isEmpty() || line.startsWith("#")) continue
                        val candidate = line.substringBefore("#").substringBefore(" ").trim()
                        if (candidate.isEmpty()) continue
                        val domain = ReputationEngine.extractDomain(candidate)
                        if (ReputationEngine.isValidDomain(domain) || ReputationEngine.isIpAddress(domain)) {
                            indicators[domain] = feed.name
                            lineCount++
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            feed.copy(
                lastSyncMillis = System.currentTimeMillis(),
                entryCount = indicators.size,
                status = "ok",
                errorMessage = null
            ) to indicators
        } catch (e: Exception) {
            feed.copy(
                status = "error",
                errorMessage = e.message ?: "Error de conexión"
            ) to emptyMap()
        }
    }
}
