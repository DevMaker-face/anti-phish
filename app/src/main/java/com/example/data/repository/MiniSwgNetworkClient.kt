package com.example.data.repository

import com.example.data.engine.ReputationEngine
import com.example.data.engine.TrustedDomains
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
 * - OpenPhish, Phishing Army, Phishing.Database (phish.co.za), CERT Polska (phishing & banking scams)
 * - URLhaus active online mirror (malware-filter), HaGeZi TIF & Fake/Scam, The Block List Project (scam/fraud/phishing/ransomware), Spam404
 * - Feodo Tracker, SSLBL, Blocklist.de (botnets, C2, attacking IPs)
 *
 * No API keys or user registration are required anywhere in the threat intelligence layer.
 */
object MiniSwgNetworkClient {

    const val CISA_KEV_URL =
        "https://www.cisa.gov/sites/default/files/feeds/known_exploited_vulnerabilities.json"

    private const val MAX_ENTRIES_PER_FEED = 2_500
    private val HOST_PLACEHOLDERS = setOf(
        "localhost",
        "localhost.localdomain",
        "local",
        "broadcasthost",
        "ip6-localhost",
        "ip6-loopback",
        "0.0.0.0",
        "127.0.0.1",
        "::1"
    )
    private val URL_OR_DOMAIN_ONLY_FEEDS = setOf(
        "openphish",
        "urlhaus_public"
    )

    val fallbackUrls: Map<String, List<String>> = mapOf(
        "phishing_database" to listOf(
            "https://raw.githubusercontent.com/Phishing-Database/Phishing.Database/master/phishing-domains-ACTIVE.txt"
        ),
        "urlhaus_public" to listOf(
            "https://curbengh.github.io/malware-filter/urlhaus-filter-domains-online.txt",
            "https://urlhaus-filter.pages.dev/urlhaus-filter-domains-online.txt",
            "https://malware-filter.pages.dev/urlhaus-filter-domains-online.txt"
        ),
        "cert_pl" to listOf(
            "https://hole.cert.pl/domains/v2/domains_hosts.txt"
        ),
        "hagezi_tif" to listOf(
            "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/domains/tif.mini.txt"
        ),
        "hagezi_fake" to listOf(
            "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/domains/fake.txt"
        )
    )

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
            url = "https://phish.co.za/latest/phishing-domains-ACTIVE.txt",
            format = "txt",
            refreshLabel = "12h",
            tags = listOf("phishing", "comunidad")
        ),
        ThreatFeed(
            name = "urlhaus_public",
            url = "https://malware-filter.gitlab.io/malware-filter/urlhaus-filter-domains-online.txt",
            format = "txt",
            refreshLabel = "1h",
            tags = listOf("malware", "urls")
        ),
        ThreatFeed(
            name = "cert_pl",
            url = "https://hole.cert.pl/domains/v2/domains.txt",
            format = "txt",
            refreshLabel = "6h",
            tags = listOf("phishing", "estafas", "oficial")
        ),
        ThreatFeed(
            name = "hagezi_tif",
            url = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/tif.mini.txt",
            format = "txt",
            refreshLabel = "12h",
            tags = listOf("malware", "phishing", "c2")
        ),
        ThreatFeed(
            name = "hagezi_fake",
            url = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/fake.txt",
            format = "txt",
            refreshLabel = "12h",
            tags = listOf("estafas", "tiendas-falsas")
        ),
        ThreatFeed(
            name = "blocklist_scam",
            url = "https://blocklistproject.github.io/Lists/scam.txt",
            format = "txt",
            refreshLabel = "12h",
            tags = listOf("estafas", "dominios")
        ),
        ThreatFeed(
            name = "blocklist_fraud",
            url = "https://blocklistproject.github.io/Lists/fraud.txt",
            format = "txt",
            refreshLabel = "12h",
            tags = listOf("fraude", "dominios")
        ),
        ThreatFeed(
            name = "blocklist_phishing",
            url = "https://blocklistproject.github.io/Lists/phishing.txt",
            format = "txt",
            refreshLabel = "12h",
            tags = listOf("phishing", "dominios")
        ),
        ThreatFeed(
            name = "blocklist_ransomware",
            url = "https://blocklistproject.github.io/Lists/ransomware.txt",
            format = "txt",
            refreshLabel = "12h",
            tags = listOf("ransomware", "malware")
        ),
        ThreatFeed(
            name = "spam404",
            url = "https://raw.githubusercontent.com/Spam404/lists/master/main-blacklist.txt",
            format = "txt",
            refreshLabel = "24h",
            tags = listOf("estafas", "phishing", "comunidad")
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

    internal fun parseFeedLine(rawLine: String, isUrlOnlyFeed: Boolean): String? {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#") || line.startsWith("!") || line.startsWith("[")) {
            return null
        }
        val noComment = line.substringBefore("#").substringBefore(" !").trim()
        if (noComment.isEmpty()) return null

        // Handle AdBlock/uBlock basic domain rules ("||bad.com^") without regex/wildcard exceptions
        val adblockNormalized = if (noComment.startsWith("||") && !noComment.startsWith("@@")) {
            val inner = noComment.removePrefix("||").substringBefore("^").substringBefore("$").trim()
            if (inner.contains("*")) return null else inner
        } else {
            noComment
        }

        // Handle hosts-file syntax ("0.0.0.0 bad.com" or "127.0.0.1 bad.com")
        val tokens = adblockNormalized.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val candidate = when {
            tokens.size >= 2 && (tokens[0] == "0.0.0.0" || tokens[0] == "127.0.0.1" || tokens[0] == "::1") -> tokens[1]
            else -> tokens.firstOrNull().orEmpty()
        }.trim().trimEnd('.')

        if (candidate.isEmpty() || candidate.lowercase() in HOST_PLACEHOLDERS) return null

        val domain = ReputationEngine.extractDomain(candidate)
        if (domain.isBlank() || domain in HOST_PLACEHOLDERS) return null
        if (TrustedDomains.isProtectedFromDomainBlocklist(domain)) return null
        // Never turn IP URLs or shared hosting/shortener paths from URL feeds into whole-domain blocks
        if (isUrlOnlyFeed && ReputationEngine.isIpAddress(domain)) return null
        return if (ReputationEngine.isValidDomain(domain) || ReputationEngine.isIpAddress(domain)) {
            domain
        } else {
            null
        }
    }

    suspend fun fetchCisaKev(limit: Int = 120): Result<List<ZeroDayCve>> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(CISA_KEV_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mini-SWG-Android/1.2")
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

        val candidateUrls = buildList {
            add(feed.url)
            fallbackUrls[feed.name]?.forEach { alt ->
                if (alt != feed.url) add(alt)
            }
        }
        val isUrlOnlyFeed = feed.name in URL_OR_DOMAIN_ONLY_FEEDS
        var lastError: String? = null

        for (candidateUrl in candidateUrls) {
            val result = fetchPlainFeedFromUrl(candidateUrl, feed.name, isUrlOnlyFeed)
            result.fold(
                onSuccess = { indicators ->
                    if (indicators.isNotEmpty()) {
                        return@withContext feed.copy(
                            url = candidateUrl,
                            lastSyncMillis = System.currentTimeMillis(),
                            entryCount = indicators.size,
                            status = "ok",
                            errorMessage = null
                        ) to indicators
                    } else {
                        lastError = "Respuesta vacía"
                    }
                },
                onFailure = { err ->
                    lastError = err.message ?: "Error de conexión"
                }
            )
        }

        feed.copy(
            status = "error",
            errorMessage = lastError ?: "Temporalmente no disponible"
        ) to emptyMap()
    }

    private fun fetchPlainFeedFromUrl(
        urlStr: String,
        feedName: String,
        isUrlOnlyFeed: Boolean
    ): Result<Map<String, String>> = runCatching {
        val indicators = LinkedHashMap<String, String>()
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mini-SWG-ThreatSync/1.2 (INSE EIRL; Android)")
            setRequestProperty("Accept", "text/plain, */*")
            connectTimeout = 8000
            readTimeout = 14000
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("Temporalmente no disponible (HTTP $code)")
            }
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                var lineCount = 0
                while (lineCount < MAX_ENTRIES_PER_FEED) {
                    val rawLine = reader.readLine() ?: break
                    val domain = parseFeedLine(rawLine, isUrlOnlyFeed) ?: continue
                    if (domain !in indicators) {
                        indicators[domain] = feedName
                        lineCount++
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        indicators
    }
}
