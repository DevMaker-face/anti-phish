package com.example.data.engine

import com.example.data.model.ContentInfo
import com.example.data.model.DnsInfo
import com.example.data.model.ReputationFactor
import com.example.data.model.ReputationScore
import com.example.data.model.SslInfo
import com.example.data.model.WhoisInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Native Kotlin port of local-dns-proxy/internal/reputation/engine.go,
 * local-dns-proxy/cmd/main.go heuristics, and mini-swg/content-api/app/main.py.
 * Enforces standard system TLS certificate validation on all HTTPS connections.
 */
object ReputationEngine {

    val suspiciousTlds = listOf(
        ".xyz", ".top", ".loan", ".click", ".country", ".stream", ".gdn",
        ".mom", ".xin", ".kim", ".cf", ".tk", ".ml", ".ga", ".work", ".party",
        ".racing", ".science", ".accountant", ".download", ".faith", ".trade",
        ".date", ".bid", ".win", ".review", ".men", ".cricket", ".fit"
    )

    val brandKeywords = listOf(
        "paypal", "amazon", "microsoft", "apple", "google", "facebook",
        "instagram", "whatsapp", "netflix", "spotify", "github", "gitlab",
        "bitbucket", "atlassian", "slack", "discord", "telegram", "signal",
        "protonmail", "outlook", "office365", "azure", "aws", "cloudflare",
        "digitalocean", "linode", "vultr", "hetzner", "ovh", "scaleway",
        "binance", "coinbase", "kraken", "metamask", "wallet", "bank",
        "chase", "wellsfargo", "bankofamerica", "citi", "hsbc", "santander"
    )

    private val cloudProviders = mapOf(
        "cloudfront.net" to "AWS CloudFront",
        "amazonaws.com" to "AWS",
        "azure.com" to "Azure",
        "cloudflare.net" to "Cloudflare",
        "fastly.net" to "Fastly",
        "akamaiedge.net" to "Akamai",
        "googleusercontent.com" to "Google Cloud",
        "netlify.app" to "Netlify",
        "vercel-dns.com" to "Vercel",
        "github.io" to "GitHub Pages",
        "gitlab.io" to "GitLab Pages",
        "herokuapp.com" to "Heroku",
        "firebaseapp.com" to "Firebase"
    )

    private val legitimateDomains = mapOf(
        "paypal" to setOf("paypal.com", "paypalobjects.com"),
        "amazon" to setOf("amazon.com", "amazonaws.com", "amzn.com"),
        "microsoft" to setOf("microsoft.com", "office.com", "office365.com", "azure.com", "live.com", "outlook.com"),
        "apple" to setOf("apple.com", "icloud.com", "itunes.com"),
        "google" to setOf("google.com", "googleapis.com", "gmail.com", "youtube.com", "gstatic.com"),
        "facebook" to setOf("facebook.com", "fb.com", "instagram.com", "whatsapp.com"),
        "github" to setOf("github.com", "github.io", "githubassets.com"),
        "gitlab" to setOf("gitlab.com"),
        "netflix" to setOf("netflix.com", "nflxvideo.net"),
        "spotify" to setOf("spotify.com", "scdn.co")
    )

    private val suspiciousJsPatterns = listOf(
        "eval(" to Regex("""eval\s*\(""", RegexOption.IGNORE_CASE),
        "atob(" to Regex("""atob\s*\(""", RegexOption.IGNORE_CASE),
        "btoa(" to Regex("""btoa\s*\(""", RegexOption.IGNORE_CASE),
        "document.write(" to Regex("""document\.write\s*\(""", RegexOption.IGNORE_CASE),
        "innerHTML=" to Regex("""innerHTML\s*=""", RegexOption.IGNORE_CASE),
        "location.href=" to Regex("""location\.href\s*=""", RegexOption.IGNORE_CASE),
        "window.open(" to Regex("""window\.open\s*\(""", RegexOption.IGNORE_CASE),
        "navigator.sendBeacon" to Regex("""navigator\.sendBeacon""", RegexOption.IGNORE_CASE),
        "crypto.subtle" to Regex("""crypto\.subtle""", RegexOption.IGNORE_CASE),
        "WebAssembly" to Regex("""WebAssembly""", RegexOption.IGNORE_CASE)
    )

    private val privacyKeywords = listOf(
        "privacy", "proxy", "whoisguard", "domainsbyproxy", "contactprivacy", "private"
    )

    private val disposableRegistrars = listOf(
        "namecheap", "godaddy", "porkbun", "dynadot", "name.silo"
    )

    private val labelRegex = Regex("""^[a-z0-9-]+$""")
    private val passwordFieldRegex = Regex("""<input[^>]*type=['"]password['"]""", RegexOption.IGNORE_CASE)
    private val loginFormRegex = Regex("""<form[^>]*action=['"][^'"]*(login|signin|auth|verify)""", RegexOption.IGNORE_CASE)
    private val titleRegex = Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)
    private val scriptTagRegex = Regex("""<script[^>]*>""", RegexOption.IGNORE_CASE)
    private val iframeTagRegex = Regex("""<iframe[^>]*>""", RegexOption.IGNORE_CASE)

    fun extractDomain(rawInput: String): String {
        var input = rawInput.trim().lowercase()
        input = input.removePrefix("https://").removePrefix("http://").removePrefix("www.")
        val slashIdx = input.indexOf('/')
        if (slashIdx != -1) input = input.substring(0, slashIdx)
        val queryIdx = input.indexOf('?')
        if (queryIdx != -1) input = input.substring(0, queryIdx)
        val colonIdx = input.indexOf(':')
        if (colonIdx != -1) input = input.substring(0, colonIdx)
        return input.trimEnd('.')
    }

    fun normalizeUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun isValidDomain(domain: String): Boolean {
        if (domain.isEmpty() || domain.length > 253) return false
        val labels = domain.split('.')
        if (labels.size < 2) return false
        for (label in labels) {
            if (label.isEmpty() || label.length > 63) return false
            if (!labelRegex.matches(label)) return false
            if (label.startsWith("-") || label.endsWith("-")) return false
        }
        return true
    }

    fun isIpAddress(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.toIntOrNull()?.let { it in 0..255 } == true
        }
    }

    fun analyzeDomainLocalOnly(rawInput: String): Double {
        val domain = extractDomain(rawInput)
        if (domain.isBlank()) return 0.0
        var score = 0.0
        if (isIpAddress(domain)) score += 50.0
        if (domain.contains("xn--")) score += 45.0
        if (suspiciousTlds.any { domain.endsWith(it) }) score += 35.0
        val labels = domain.split('.')
        if (labels.size > 4) score += 20.0
        if (domain.count { it == '-' } >= 2) score += 15.0
        for (brand in brandKeywords) {
            if (domain.contains(brand)) {
                val legit = legitimateDomains[brand]
                if (legit == null || legit.none { domain == it || domain.endsWith(".$it") }) {
                    score += 35.0
                    break
                }
            }
        }
        val mainLabel = labels.firstOrNull().orEmpty()
        if (mainLabel.length >= 10 && shannonEntropy(mainLabel) > 3.5) score += 20.0
        return min(score, 100.0)
    }

    fun shannonEntropy(data: String): Double {
        if (data.isEmpty()) return 0.0
        val freq = HashMap<Char, Int>()
        for (c in data) freq[c] = (freq[c] ?: 0) + 1
        var entropy = 0.0
        val len = data.length.toDouble()
        for (count in freq.values) {
            val p = count / len
            entropy -= p * log2(p)
        }
        return round(entropy * 100.0) / 100.0
    }

    fun checkHeuristics(domain: String, maxDepth: Int = 5, entropyThreshold: Double = 3.5): List<String> {
        val hits = mutableListOf<String>()
        if (domain.contains("xn--")) {
            hits.add("Punycode/IDN homograph indicator (xn--)")
        }
        suspiciousTlds.firstOrNull { domain.endsWith(it) }?.let { tld ->
            hits.add("Suspicious TLD detected: $tld")
        }
        val labels = domain.split('.')
        if (labels.size >= 3) {
            val subdomain = labels.dropLast(2).joinToString(".")
            val mainDomain = labels.takeLast(2).joinToString(".")
            val tld = labels.last()
            for (brand in brandKeywords) {
                if (subdomain.contains(brand)) {
                    val expectedBrandDomain = "$brand.$tld"
                    if (mainDomain != expectedBrandDomain && !mainDomain.endsWith(".$expectedBrandDomain")) {
                        hits.add("Brand keyword '$brand' in subdomain (main: $mainDomain)")
                    }
                }
            }
        }
        if (labels.size > maxDepth) {
            hits.add("Excessive subdomain depth (${labels.size} > $maxDepth)")
        }
        val maxEntropy = labels.maxOfOrNull { shannonEntropy(it) } ?: 0.0
        if (maxEntropy > entropyThreshold) {
            hits.add("High label Shannon entropy ($maxEntropy > $entropyThreshold)")
        }
        return hits
    }

    suspend fun analyze(
        rawInput: String,
        whitelist: List<String>,
        blocklistMap: Map<String, String>,
        blockThreshold: Int = 70,
        performNetworkChecks: Boolean = true
    ): ReputationScore = withContext(Dispatchers.IO) {
        val domain = extractDomain(rawInput)
        val url = normalizeUrl(rawInput)
        val isWhitelisted = whitelist.any { wl ->
            val clean = wl.trim().lowercase()
            clean.isNotEmpty() && (domain == clean || domain.endsWith(".$clean"))
        }

        val blocklistSource = findBlocklistMatch(domain, blocklistMap)
        val heuristicHits = checkHeuristics(domain)
        val entropy = domain.split('.').maxOfOrNull { shannonEntropy(it) } ?: 0.0

        var dnsInfo: DnsInfo? = null
        var whoisInfo: WhoisInfo? = null
        var sslInfo: SslInfo? = null
        var contentInfo: ContentInfo? = null
        var usedNetwork = false

        if (performNetworkChecks && isValidDomain(domain)) {
            coroutineScope {
                val dnsDef = async { runCatching { queryDnsOverHttps(domain) }.getOrNull() }
                val whoisDef = async { runCatching { queryRdap(domain) }.getOrNull() }
                val sslAndContentDef = async { runCatching { inspectHttpsAndContent(url, domain) }.getOrNull() }

                dnsInfo = dnsDef.await()
                whoisInfo = whoisDef.await()
                val pair = sslAndContentDef.await()
                if (pair != null) {
                    sslInfo = pair.first
                    contentInfo = pair.second
                }
                usedNetwork = (dnsInfo != null || whoisInfo != null || sslInfo != null)
            }
        }

        val (computedScore, factors) = calculateScore(
            domain = domain,
            heuristicHits = heuristicHits,
            blocklistSource = blocklistSource,
            whoisInfo = whoisInfo,
            sslInfo = sslInfo,
            dnsInfo = dnsInfo,
            contentInfo = contentInfo,
            usedNetwork = usedNetwork,
            isWhitelisted = isWhitelisted
        )

        val finalScore = when {
            isWhitelisted && blocklistSource == null -> min(computedScore, 5.0)
            blocklistSource != null -> max(computedScore, 95.0)
            else -> computedScore
        }

        val riskLevel = scoreToRiskLevel(finalScore)
        val policy = OpaPolicyEngine.evaluate(
            domain = domain,
            reputationScore = finalScore,
            riskLevel = riskLevel,
            blocklistSource = blocklistSource,
            sslInfo = sslInfo,
            whoisInfo = whoisInfo,
            contentInfo = contentInfo
        )

        val isBlocked = !isWhitelisted && (blocklistSource != null || finalScore >= blockThreshold || policy.action == "deny")
        val blockReason = when {
            isWhitelisted && blocklistSource == null -> ""
            blocklistSource != null -> "Blocklist match: $blocklistSource"
            isBlocked -> factors.filter { it.value >= 50.0 }
                .joinToString("; ") { "${it.name} (${it.description})" }
                .ifBlank { policy.reason }
            else -> ""
        }

        ReputationScore(
            domain = domain,
            url = url,
            score = round(finalScore * 10.0) / 10.0,
            riskLevel = riskLevel,
            factors = factors,
            heuristicHits = heuristicHits,
            sslInfo = sslInfo,
            dnsInfo = dnsInfo,
            whoisInfo = whoisInfo,
            contentInfo = contentInfo,
            policyDecision = policy,
            isBlocked = isBlocked,
            isWhitelisted = isWhitelisted,
            blocklistSource = blocklistSource,
            blockReason = blockReason,
            analyzedAtMillis = System.currentTimeMillis(),
            usedNetwork = usedNetwork,
            entropy = entropy
        )
    }

    private fun findBlocklistMatch(domain: String, blocklistMap: Map<String, String>): String? {
        blocklistMap[domain]?.let { return it }
        val labels = domain.split('.')
        for (i in 1 until labels.size - 1) {
            val parent = labels.subList(i, labels.size).joinToString(".")
            blocklistMap[parent]?.let { return it }
        }
        return null
    }

    private fun queryDnsOverHttps(domain: String): DnsInfo {
        val aResp = dohQuery(domain, "A")
        val aaaaResp = dohQuery(domain, "AAAA")
        val mxResp = dohQuery(domain, "MX")
        val txtResp = dohQuery(domain, "TXT")
        val nsResp = dohQuery(domain, "NS")

        val aAnswers = aResp?.optJSONArray("Answer")
        val hasA = aAnswers != null && aAnswers.length() > 0
        val ttl = if (hasA) aAnswers.optJSONObject(0)?.optLong("TTL") ?: 0L else 0L

        val cnameChain = mutableListOf<String>()
        if (aAnswers != null) {
            for (i in 0 until aAnswers.length()) {
                val ans = aAnswers.optJSONObject(i) ?: continue
                if (ans.optInt("type") == 5) { // CNAME
                    cnameChain.add(ans.optString("data").trimEnd('.'))
                }
            }
        }
        var cloudProvider = ""
        for (c in cnameChain) {
            for ((suffix, name) in cloudProviders) {
                if (c.endsWith(suffix, ignoreCase = true)) {
                    cloudProvider = name
                    break
                }
            }
            if (cloudProvider.isNotEmpty()) break
        }

        val hasAAAA = (aaaaResp?.optJSONArray("Answer")?.length() ?: 0) > 0
        val hasMX = (mxResp?.optJSONArray("Answer")?.length() ?: 0) > 0

        var hasSpf = false
        var hasDmarc = false
        var hasDkim = false
        val txtAnswers = txtResp?.optJSONArray("Answer")
        val hasTxt = txtAnswers != null && txtAnswers.length() > 0
        if (txtAnswers != null) {
            for (i in 0 until txtAnswers.length()) {
                val data = txtAnswers.optJSONObject(i)?.optString("data")?.trim('"') ?: ""
                if (data.startsWith("v=spf1", ignoreCase = true)) hasSpf = true
                if (data.startsWith("v=DMARC1", ignoreCase = true)) hasDmarc = true
                if (data.contains("v=DKIM1", ignoreCase = true) || data.contains("k=rsa", ignoreCase = true)) {
                    hasDkim = true
                }
            }
        }

        // Also check _dmarc.<domain> TXT if missing at apex
        if (!hasDmarc) {
            val dmarcResp = dohQuery("_dmarc.$domain", "TXT")
            val dmarcAnswers = dmarcResp?.optJSONArray("Answer")
            if (dmarcAnswers != null) {
                for (i in 0 until dmarcAnswers.length()) {
                    val data = dmarcAnswers.optJSONObject(i)?.optString("data")?.trim('"') ?: ""
                    if (data.startsWith("v=DMARC1", ignoreCase = true)) hasDmarc = true
                }
            }
        }

        val nameservers = mutableListOf<String>()
        val nsAnswers = nsResp?.optJSONArray("Answer")
        if (nsAnswers != null) {
            for (i in 0 until nsAnswers.length()) {
                val ns = nsAnswers.optJSONObject(i)?.optString("data")?.trimEnd('.') ?: continue
                if (ns.isNotEmpty()) nameservers.add(ns)
            }
        }

        val fastFlux = hasA && ttl in 1..299 && nameservers.size > 4

        return DnsInfo(
            hasA = hasA,
            hasAAAA = hasAAAA,
            hasMX = hasMX,
            hasTXT = hasTxt,
            hasSPF = hasSpf,
            hasDMARC = hasDmarc,
            hasDKIM = hasDkim,
            nameservers = nameservers,
            cnameChain = cnameChain,
            isCnameToCloud = cloudProvider.isNotEmpty(),
            cloudProvider = cloudProvider,
            ttl = ttl,
            fastFlux = fastFlux
        )
    }

    private fun dohQuery(name: String, type: String): JSONObject? {
        val encoded = URLEncoder.encode(name, "UTF-8")
        val conn = (URL("https://cloudflare-dns.com/dns-query?name=$encoded&type=$type").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/dns-json")
            connectTimeout = 4000
            readTimeout = 4000
        }
        return try {
            if (conn.responseCode == 200) {
                JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun queryRdap(domain: String): WhoisInfo? {
        val conn = (URL("https://rdap.org/domain/$domain").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/rdap+json")
            connectTimeout = 5000
            readTimeout = 5000
        }
        return try {
            if (conn.responseCode != 200) return null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })

            var creationDate: String? = null
            var expiryDate: String? = null
            var ageDays: Int? = null
            val events = json.optJSONArray("events")
            if (events != null) {
                for (i in 0 until events.length()) {
                    val ev = events.optJSONObject(i) ?: continue
                    val action = ev.optString("eventAction")
                    val date = ev.optString("eventDate")
                    if (action == "registration" && date.isNotBlank()) {
                        creationDate = date
                        runCatching {
                            val instant = Instant.parse(date)
                            ageDays = ChronoUnit.DAYS.between(instant, Instant.now()).toInt().coerceAtLeast(0)
                        }
                    } else if (action == "expiration" && date.isNotBlank()) {
                        expiryDate = date
                    }
                }
            }

            var registrar = ""
            var registrantOrg = ""
            val entities = json.optJSONArray("entities")
            if (entities != null) {
                for (i in 0 until entities.length()) {
                    val ent = entities.optJSONObject(i) ?: continue
                    val roles = ent.optJSONArray("roles") ?: continue
                    val roleList = (0 until roles.length()).map { roles.optString(it) }
                    val vcardArray = ent.optJSONArray("vcardArray")?.optJSONArray(1)
                    if (vcardArray != null) {
                        for (j in 0 until vcardArray.length()) {
                            val item = vcardArray.optJSONArray(j) ?: continue
                            val key = item.optString(0)
                            val value = item.optString(3)
                            if (roleList.contains("registrar") && (key == "fn" || key == "org") && value.isNotBlank()) {
                                registrar = value
                            }
                            if (roleList.contains("registrant") && key == "org" && value.isNotBlank()) {
                                registrantOrg = value
                            }
                        }
                    }
                }
            }

            val nsList = mutableListOf<String>()
            val nameservers = json.optJSONArray("nameservers")
            if (nameservers != null) {
                for (i in 0 until nameservers.length()) {
                    val ns = nameservers.optJSONObject(i)?.optString("ldhName") ?: continue
                    if (ns.isNotBlank()) nsList.add(ns)
                }
            }

            val privacy = nsList.any { ns -> privacyKeywords.any { ns.contains(it, ignoreCase = true) } } ||
                privacyKeywords.any { registrar.contains(it, ignoreCase = true) }

            WhoisInfo(
                registrar = registrar,
                creationDateIso = creationDate,
                expiryDateIso = expiryDate,
                domainAgeDays = ageDays,
                registrantOrg = registrantOrg,
                privacyProtected = privacy,
                nameServers = nsList
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun inspectHttpsAndContent(urlString: String, domain: String): Pair<SslInfo, ContentInfo?> {
        val httpsUrl = if (urlString.startsWith("https://")) urlString else "https://$domain"
        val conn = (URL(httpsUrl).openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; Mini-SWG/1.0)")
        }

        return try {
            conn.connect()
            val cert = conn.serverCertificates.firstOrNull() as? X509Certificate
            val sslInfo = if (cert != null) {
                val daysLeft = TimeUnit.MILLISECONDS.toDays(cert.notAfter.time - System.currentTimeMillis()).toInt()
                val issuer = cert.issuerX500Principal.name
                val subject = cert.subjectX500Principal.name
                val isLetsEncrypt = issuer.contains("let's encrypt", ignoreCase = true) ||
                    issuer.contains("letsencrypt", ignoreCase = true)
                val isSelfSigned = issuer == subject
                val keySize = when (val pk = cert.publicKey) {
                    is RSAPublicKey -> pk.modulus.bitLength()
                    is ECPublicKey -> pk.params.order.bitLength()
                    else -> 0
                }
                val sans = cert.subjectAlternativeNames
                    ?.mapNotNull { it.getOrNull(1)?.toString() }
                    ?: emptyList()
                SslInfo(
                    valid = daysLeft >= 0 && !isSelfSigned,
                    issuer = issuer,
                    subject = subject,
                    daysUntilExpiry = daysLeft,
                    isSelfSigned = isSelfSigned,
                    isLetsEncrypt = isLetsEncrypt,
                    sans = sans,
                    keySize = keySize,
                    signatureAlgorithm = cert.sigAlgName
                )
            } else {
                SslInfo(valid = false, error = "No X.509 certificate returned")
            }

            val contentType = conn.contentType ?: ""
            val contentInfo = if (contentType.contains("text/html", ignoreCase = true)) {
                val html = BufferedReader(InputStreamReader(conn.inputStream)).use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(8192)
                    var total = 0
                    while (total < 262_144) {
                        val read = reader.read(buf)
                        if (read <= 0) break
                        sb.append(buf, 0, read)
                        total += read
                    }
                    sb.toString()
                }
                analyzeHtmlContent(html)
            } else {
                null
            }
            sslInfo to contentInfo
        } catch (e: Exception) {
            SslInfo(valid = false, error = e.message ?: "TLS connection failed") to null
        } finally {
            conn.disconnect()
        }
    }

    fun analyzeHtmlContent(html: String): ContentInfo {
        val lower = html.lowercase()
        val foundBrands = brandKeywords.filter { lower.contains(it) }
        val foundJs = suspiciousJsPatterns.filter { it.second.containsMatchIn(html) }.map { it.first }
        val title = titleRegex.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val dlp = DlpScanner.scan(html)
        return ContentInfo(
            hasLoginForm = loginFormRegex.containsMatchIn(html),
            hasPasswordField = passwordFieldRegex.containsMatchIn(html),
            brandKeywords = foundBrands,
            pageTitle = title,
            scriptCount = scriptTagRegex.findAll(html).count(),
            iframeCount = iframeTagRegex.findAll(html).count(),
            suspiciousPatterns = foundJs,
            entropy = shannonEntropy(html.take(4096)),
            dlpViolations = dlp
        )
    }

    private fun calculateScore(
        domain: String,
        heuristicHits: List<String>,
        blocklistSource: String?,
        whoisInfo: WhoisInfo?,
        sslInfo: SslInfo?,
        dnsInfo: DnsInfo?,
        contentInfo: ContentInfo?,
        usedNetwork: Boolean,
        isWhitelisted: Boolean
    ): Pair<Double, List<ReputationFactor>> {
        val factors = mutableListOf<ReputationFactor>()
        var weightedSum = 0.0
        var totalWeight = 0.0

        // 0. Blocklist indicator
        if (!blocklistSource.isNullOrBlank()) {
            factors.add(ReputationFactor("blocklist", 40.0, 100.0, "Matched threat feed: $blocklistSource"))
            weightedSum += 100.0 * 40.0
            totalWeight += 40.0
        }

        // 1. Heuristics (always available, even offline)
        val heuristicScore = if (heuristicHits.isEmpty()) {
            0.0
        } else {
            min(100.0, heuristicHits.size * 32.0 + if (heuristicHits.any { it.contains("Brand") || it.contains("Punycode") }) 25.0 else 0.0)
        }
        if (heuristicHits.isNotEmpty() || !usedNetwork) {
            val hDesc = if (heuristicHits.isEmpty()) "No local phishing heuristics triggered" else heuristicHits.joinToString("; ")
            val w = if (usedNetwork) 20.0 else 100.0
            factors.add(ReputationFactor("heuristics", w, heuristicScore, hDesc))
            weightedSum += heuristicScore * w
            totalWeight += w
        }

        if (isWhitelisted) {
            factors.add(ReputationFactor("whitelist", 50.0, 0.0, "Domain is on local whitelist"))
            return 0.0 to factors
        }

        // 2. Domain Age (weight 20)
        if (whoisInfo?.domainAgeDays != null) {
            val age = whoisInfo.domainAgeDays
            val s = when {
                age < 1 -> 100.0
                age < 7 -> 80.0
                age < 30 -> 60.0
                age < 90 -> 30.0
                age < 365 -> 15.0
                else -> 5.0
            }
            factors.add(ReputationFactor("domain_age", 20.0, s, "Domain age: $age days"))
            weightedSum += s * 20.0
            totalWeight += 20.0
        } else if (usedNetwork) {
            factors.add(ReputationFactor("domain_age", 15.0, 70.0, "WHOIS/RDAP unavailable"))
            weightedSum += 70.0 * 15.0
            totalWeight += 15.0
        }

        // 3. SSL Certificate (weight 15)
        if (sslInfo != null) {
            val (s, desc) = if (sslInfo.valid) {
                var base = if (sslInfo.isLetsEncrypt) 10.0 else 5.0
                var label = if (sslInfo.isLetsEncrypt) "Let's Encrypt" else "Valid commercial certificate"
                if (sslInfo.daysUntilExpiry < 14) {
                    base = 50.0
                    label = "Expiring soon (${sslInfo.daysUntilExpiry}d)"
                }
                if (sslInfo.keySize in 1..2047) {
                    base += 20.0
                    label += " (weak key)"
                }
                min(base, 100.0) to label
            } else if (sslInfo.isSelfSigned) {
                90.0 to "Self-signed certificate"
            } else if (sslInfo.daysUntilExpiry < 0 && sslInfo.issuer.isNotEmpty()) {
                80.0 to "Certificate expired"
            } else {
                80.0 to (sslInfo.error ?: "No valid SSL")
            }
            factors.add(ReputationFactor("ssl_certificate", 15.0, s, desc))
            weightedSum += s * 15.0
            totalWeight += 15.0
        }

        // 4. DNS Configuration (weight 15)
        if (dnsInfo != null) {
            var s = 0.0
            val descs = mutableListOf<String>()
            if (!dnsInfo.hasMX) { s += 20.0; descs.add("no MX") }
            if (!dnsInfo.hasSPF) { s += 15.0; descs.add("no SPF") }
            if (!dnsInfo.hasDMARC) { s += 15.0; descs.add("no DMARC") }
            if (dnsInfo.nameservers.size < 2) { s += 15.0; descs.add("single NS") }
            if (dnsInfo.fastFlux) { s += 50.0; descs.add("fast flux") }
            if (dnsInfo.isCnameToCloud) { s -= 10.0; descs.add("cloud: ${dnsInfo.cloudProvider}") }
            s = max(0.0, min(s, 100.0))
            val desc = descs.joinToString("; ").ifBlank { "DNS normal" }
            factors.add(ReputationFactor("dns_configuration", 15.0, s, desc))
            weightedSum += s * 15.0
            totalWeight += 15.0
        }

        // 5. Content Analysis (weight 20)
        if (contentInfo != null) {
            var s = 0.0
            val descs = mutableListOf<String>()
            if (contentInfo.hasLoginForm && contentInfo.hasPasswordField) {
                s += 40.0
                descs.add("login form")
            }
            if (contentInfo.brandKeywords.isNotEmpty()) {
                s += contentInfo.brandKeywords.size * 15.0
                descs.add("brands: ${contentInfo.brandKeywords.take(4).joinToString(", ")}")
                val domLower = domain.lowercase()
                for (brand in contentInfo.brandKeywords) {
                    val legit = legitimateDomains[brand] ?: emptySet()
                    if (!domLower.contains(brand) && legit.none { domLower == it || domLower.endsWith(".$it") }) {
                        s += 25.0
                        descs.add("brand '$brand' mismatch")
                    }
                }
            }
            if (contentInfo.iframeCount > 3) {
                s += 20.0
                descs.add("excessive iframes (${contentInfo.iframeCount})")
            }
            if (contentInfo.suspiciousPatterns.isNotEmpty()) {
                s += contentInfo.suspiciousPatterns.size * 10.0
                descs.add("suspicious JS: ${contentInfo.suspiciousPatterns.size}")
            }
            s = min(s, 100.0)
            val desc = descs.joinToString("; ").ifBlank { "Content normal" }
            factors.add(ReputationFactor("content_analysis", 20.0, s, desc))
            weightedSum += s * 20.0
            totalWeight += 20.0
        }

        // 6. WHOIS Privacy (weight 10)
        if (whoisInfo?.privacyProtected == true) {
            factors.add(ReputationFactor("whois_privacy", 10.0, 30.0, "WHOIS privacy protection enabled"))
            weightedSum += 30.0 * 10.0
            totalWeight += 10.0
        }

        // 7. Disposable Registrar (weight 5)
        if (!whoisInfo?.registrar.isNullOrBlank()) {
            val reg = whoisInfo!!.registrar.lowercase()
            if (disposableRegistrars.any { reg.contains(it) }) {
                factors.add(ReputationFactor("registrar", 5.0, 10.0, "Common disposable registrar (${whoisInfo.registrar})"))
                weightedSum += 10.0 * 5.0
                totalWeight += 5.0
            }
        }

        val score = if (totalWeight > 0.0) weightedSum / totalWeight else 0.0
        return score to factors
    }

    fun scoreToRiskLevel(score: Double): String = when {
        score >= 80.0 -> "critical"
        score >= 60.0 -> "high"
        score >= 40.0 -> "medium"
        score >= 20.0 -> "low"
        else -> "clean"
    }
}
