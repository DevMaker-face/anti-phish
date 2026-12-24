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
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Native Kotlin reputation engine combining local heuristics, DoH DNS verification,
 * RDAP/WHOIS age analysis, TLS X.509 certificate inspection, and HTML content heuristics.
 */
object ReputationEngine {

    val suspiciousTlds = listOf(
        ".xyz", ".top", ".loan", ".click", ".country", ".stream", ".gdn",
        ".mom", ".xin", ".kim", ".cf", ".tk", ".ml", ".ga", ".gq", ".work", ".party",
        ".racing", ".science", ".accountant", ".download", ".faith", ".trade",
        ".date", ".bid", ".win", ".review", ".men", ".cricket", ".fit", ".zip", ".mov", ".icu", ".buzz"
    )

    val brandKeywords = listOf(
        "paypal", "amazon", "microsoft", "apple", "google", "facebook",
        "instagram", "whatsapp", "netflix", "spotify", "github", "gitlab",
        "bitbucket", "atlassian", "discord", "telegram", "protonmail",
        "outlook", "office365", "azure", "binance", "coinbase", "kraken",
        "metamask", "chase", "wellsfargo", "bankofamerica", "citibank", "hsbc",
        "santander", "bbva", "caixabank", "mercadopago", "correos", "dhl", "fedex"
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

    private val suspiciousJsPatterns = listOf(
        "eval(atob(" to Regex("""eval\s*\(\s*atob\s*\(""", RegexOption.IGNORE_CASE),
        "eval(packed)" to Regex("""eval\s*\(\s*function\s*\(\s*p\s*,\s*a\s*,\s*c\s*,\s*k""", RegexOption.IGNORE_CASE),
        "fromCharCode-chain" to Regex("""String\.fromCharCode\s*\((?:\s*\d+\s*,){5,}""", RegexOption.IGNORE_CASE),
        "unescape(%u)" to Regex("""unescape\s*\(\s*['"]%[0-9a-f]{2,}""", RegexOption.IGNORE_CASE),
        "hidden-iframe" to Regex("""<iframe[^>]*(?:width\s*=\s*['"]?[01]['"]?|display\s*:\s*none|visibility\s*:\s*hidden)""", RegexOption.IGNORE_CASE)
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
    private val headingRegex = Regex("""<h[12][^>]*>([^<]{2,120})</h[12]>""", RegexOption.IGNORE_CASE)
    private val scriptTagRegex = Regex("""<script[^>]*>""", RegexOption.IGNORE_CASE)
    private val iframeTagRegex = Regex("""<iframe[^>]*>""", RegexOption.IGNORE_CASE)

    fun extractDomain(rawInput: String): String {
        var input = rawInput.trim().lowercase()
        input = input.removePrefix("https://").removePrefix("http://").removePrefix("www.")
        val atIdx = input.indexOf('@')
        val slashBeforeAt = input.indexOf('/')
        if (atIdx != -1 && (slashBeforeAt == -1 || atIdx < slashBeforeAt)) {
            input = input.substring(atIdx + 1)
        }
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

    fun decodeObfuscatedIp(host: String): String? {
        val clean = host.trim().lowercase().removePrefix("www.").trimEnd('.')
        if (clean.isEmpty()) return null
        val dwordVal: Long? = when {
            clean.startsWith("0x") -> clean.drop(2).toLongOrNull(16)
            clean.all { it.isDigit() } -> clean.toLongOrNull(10)
            else -> null
        }
        if (dwordVal != null && dwordVal in 1L..4294967295L) {
            val a = (dwordVal shr 24) and 0xFF
            val b = (dwordVal shr 16) and 0xFF
            val c = (dwordVal shr 8) and 0xFF
            val d = dwordVal and 0xFF
            return "$a.$b.$c.$d"
        }
        return null
    }

    fun analyzeDomainLocalOnly(rawInput: String, whitelist: List<String> = emptyList()): Double {
        val domain = extractDomain(rawInput)
        if (domain.isBlank()) return 0.0
        if (TrustedDomains.isTrustedPlatform(domain, whitelist)) return 0.0

        var score = 0.0
        if (isIpAddress(domain)) score += 50.0
        val obfuscatedIp = decodeObfuscatedIp(domain)
        if (obfuscatedIp != null) score += 65.0
        if (domain.contains("xn--")) score += 45.0
        if (suspiciousTlds.any { domain.endsWith(it) }) score += 35.0
        val labels = domain.split('.').filter { it.isNotEmpty() }
        if (labels.size > 5) score += 20.0
        if (domain.count { it == '-' } >= 3) score += 15.0

        val domainTokens = domain.split('.', '-').filter { it.isNotEmpty() }.toSet()
        for (brand in brandKeywords) {
            val matched = brand in domainTokens || (brand.length >= 6 && domain.contains(brand))
            if (matched && !TrustedDomains.isLegitimateBrandDomain(brand, domain)) {
                score += 35.0
                break
            }
        }
        val mainLabel = labels.firstOrNull().orEmpty()
        if (mainLabel.length >= 14 && shannonEntropy(mainLabel) > 3.95) score += 20.0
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

    fun checkHeuristics(
        domain: String,
        url: String = "",
        maxDepth: Int = 5,
        entropyThreshold: Double = 3.95,
        whitelist: List<String> = emptyList()
    ): List<String> {
        if (TrustedDomains.isTrustedPlatform(domain, whitelist)) return emptyList()

        val hits = mutableListOf<String>()
        val decodedIp = decodeObfuscatedIp(domain)
        if (decodedIp != null) {
            hits.add("Host con IP ofuscada (hex/decimal decodificada a $decodedIp)")
        }
        if (domain.contains("xn--")) {
            hits.add("Punycode/IDN homograph indicator (xn--)")
        }
        suspiciousTlds.firstOrNull { domain.endsWith(it) }?.let { tld ->
            hits.add("Suspicious TLD detected: $tld")
        }

        // Dangerous executable / installer extensions in URL path (Android APK trojans / Windows droppers)
        if (url.isNotBlank()) {
            val path = url.substringBefore("?").lowercase()
            val riskyExts = listOf(".apk", ".xapk", ".apks", ".dex", ".exe", ".scr", ".msi", ".bat", ".cmd", ".iso", ".zip")
            val matchedExt = riskyExts.firstOrNull { path.endsWith(it) }
            if (matchedExt != null) {
                hits.add("Descarga directa de archivo potencialmente peligroso ($matchedExt)")
            }
            if (url.startsWith("http://", ignoreCase = true) &&
                Regex("""/(?:login|signin|sign-in|auth|verify|password|checkout|wallet|pago)""").containsMatchIn(url)
            ) {
                hits.add("Conexión HTTP sin cifrar solicitando autenticación o pagos")
            }
        }

        // Abuse of free tunnel proxies with brand/credential lures
        val tunnelProviders = listOf("ngrok-free.app", "ngrok.io", "duckdns.org", "pages.dev", "workers.dev", "trycloudflare.com", "serveo.net", "loca.lt")
        val matchedTunnel = tunnelProviders.firstOrNull { domain.endsWith(it) }
        if (matchedTunnel != null) {
            val prefix = domain.removeSuffix(matchedTunnel).trimEnd('.')
            val brandOrLure = brandKeywords.any { prefix.contains(it) } ||
                listOf("login", "verify", "secure", "auth", "pago", "banco", "soporte", "wallet").any { prefix.contains(it) }
            if (brandOrLure) {
                hits.add("Túnel/proxy gratuito ($matchedTunnel) con señuelo de marca o credenciales: $prefix")
            }
        }

        // Spanish / Latin-American banking & government lures
        val esLures = listOf("bizum", "dgt", "hacienda", "aeat", "correos", "sepa", "seguridadsocial", "seguridad-social")
        val foundEsLure = esLures.firstOrNull { domain.contains(it) }
        if (foundEsLure != null && !TrustedDomains.isLegitimateBrandDomain(foundEsLure, domain)) {
            hits.add("Señuelo de entidad pública o bancaria ($foundEsLure) en dominio no verificado")
        }

        val labels = domain.split('.').filter { it.isNotEmpty() }
        val registrableDomain = TrustedDomains.extractRegistrableDomain(domain)
        val regLabelCount = registrableDomain.split('.').size
        if (labels.size > regLabelCount) {
            val subdomain = labels.dropLast(regLabelCount).joinToString(".")
            val subTokens = subdomain.split('.', '-').filter { it.isNotEmpty() }.toSet()
            for (brand in brandKeywords) {
                val brandInSub = brand in subTokens || (brand.length >= 6 && subdomain.contains(brand))
                if (brandInSub && !TrustedDomains.isLegitimateBrandDomain(brand, domain) && !registrableDomain.contains(brand)) {
                    hits.add("Brand keyword '$brand' in subdomain (main: $registrableDomain)")
                }
            }
        }
        if (labels.size > maxDepth) {
            hits.add("Excessive subdomain depth (${labels.size} > $maxDepth)")
        }
        // Check entropy only on host/subdomain labels >= 14 chars (ignores TLD and normal words)
        val contentLabels = if (labels.size > TrustedDomains.getPublicSuffixLabelCount(domain)) {
            labels.dropLast(TrustedDomains.getPublicSuffixLabelCount(domain))
        } else labels
        val maxEntropy = contentLabels.filter { it.length >= 14 }.maxOfOrNull { shannonEntropy(it) } ?: 0.0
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
        val isWhitelisted = TrustedDomains.isTrustedPlatform(domain, whitelist)

        val officialTestTrigger = if (isWhitelisted) null else SecurityPocTestSites.matchOfficialTestTrigger(url)
        val blocklistSource = when {
            isWhitelisted -> null
            officialTestTrigger != null -> "Sitio oficial de prueba de seguridad (${officialTestTrigger.label})"
            else -> findBlocklistMatch(domain, blocklistMap)
        }
        val heuristicHits = checkHeuristics(domain, url = url, whitelist = whitelist)
            .let { hits ->
                if (officialTestTrigger != null) hits + officialTestTrigger.label else hits
            }
        val entropy = domain.split('.').maxOfOrNull { shannonEntropy(it) } ?: 0.0

        var dnsInfo: DnsInfo? = null
        var whoisInfo: WhoisInfo? = null
        var sslInfo: SslInfo? = null
        var contentInfo: ContentInfo? = null
        var usedNetwork = false

        if (performNetworkChecks && isValidDomain(domain)) {
            val apexDomain = TrustedDomains.extractRegistrableDomain(domain)
            coroutineScope {
                val dnsDef = async { runCatching { queryDnsOverHttps(domain, apexDomain) }.getOrNull() }
                val whoisDef = async { runCatching { queryRdap(apexDomain) }.getOrNull() }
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
            contentInfo = contentInfo,
            isTrustedWhitelist = isWhitelisted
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
        if (TrustedDomains.isTrustedPlatform(domain)) return null
        blocklistMap[domain]?.let { return it }
        val labels = domain.split('.')
        for (i in 1 until labels.size - 1) {
            val parent = labels.subList(i, labels.size).joinToString(".")
            if (TrustedDomains.isWildcardProtectedParent(parent)) continue
            blocklistMap[parent]?.let { return it }
        }
        return null
    }

    private fun queryDnsOverHttps(hostDomain: String, apexDomain: String): DnsInfo {
        val aResp = dohQuery(hostDomain, "A")
        val aaaaResp = dohQuery(hostDomain, "AAAA")
        val mxResp = dohQuery(apexDomain, "MX")
        val txtResp = dohQuery(apexDomain, "TXT")
        val nsResp = dohQuery(apexDomain, "NS")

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

        if (!hasDmarc) {
            val dmarcResp = dohQuery("_dmarc.$apexDomain", "TXT")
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

    private fun inspectHttpsAndContent(urlString: String, domain: String): Pair<SslInfo?, ContentInfo?> {
        val httpsUrl = if (urlString.startsWith("https://")) urlString else "https://$domain"
        val conn = (URL(httpsUrl).openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        }

        return try {
            // Query responseCode first so the TLS handshake completes and serverCertificates
            // remain accessible even when a bank/WAF responds HTTP 403/401/429.
            val statusCode = conn.responseCode
            val cert = runCatching { conn.serverCertificates.firstOrNull() as? X509Certificate }.getOrNull()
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
                null
            }

            val contentType = conn.contentType ?: ""
            val contentInfo = if (statusCode in 200..299 && contentType.contains("text/html", ignoreCase = true)) {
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
        } catch (e: SSLException) {
            SslInfo(valid = false, error = e.message ?: "TLS handshake failed") to null
        } catch (e: CertificateException) {
            SslInfo(valid = false, error = e.message ?: "Invalid TLS certificate") to null
        } catch (_: Exception) {
            // Timeouts, captive portals, or non-TLS socket resets should not falsely mark SSL invalid
            null to null
        } finally {
            conn.disconnect()
        }
    }

    fun analyzeHtmlContent(html: String): ContentInfo {
        val title = titleRegex.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val headings = headingRegex.findAll(html).map { it.groupValues[1].trim() }.take(5).joinToString(" ")
        val identitySurface = "$title $headings".trim()

        // Match brands ONLY in page title/headings using whole-word boundaries so footer
        // social badges or "Sign in with Google" OAuth links never trigger false impersonation.
        val foundBrands = if (identitySurface.isNotBlank()) {
            brandKeywords.filter { TrustedDomains.containsWholeBrand(identitySurface, it) }
        } else {
            emptyList()
        }
        val foundJs = suspiciousJsPatterns.filter { it.second.containsMatchIn(html) }.map { it.first }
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
            factors.add(ReputationFactor("whitelist", 50.0, 0.0, "Trusted or user-whitelisted domain"))
            return 0.0 to factors
        }

        // 2. Domain Age (weight 20 — only scored when RDAP provides age; missing RDAP on ccTLDs is neutral)
        if (whoisInfo?.domainAgeDays != null) {
            val age = whoisInfo.domainAgeDays
            val s = when {
                age < 1 -> 95.0
                age < 7 -> 75.0
                age < 30 -> 50.0
                age < 90 -> 25.0
                age < 365 -> 10.0
                else -> 5.0
            }
            factors.add(ReputationFactor("domain_age", 20.0, s, "Domain age: $age days"))
            weightedSum += s * 20.0
            totalWeight += 20.0
        }

        // 3. SSL Certificate (weight 15)
        if (sslInfo != null) {
            val (s, desc) = if (sslInfo.valid) {
                var base = if (sslInfo.isLetsEncrypt) 5.0 else 5.0
                var label = if (sslInfo.isLetsEncrypt) "Valid Let's Encrypt certificate" else "Valid commercial certificate"
                if (sslInfo.daysUntilExpiry < 14) {
                    base = 45.0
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
                80.0 to (sslInfo.error ?: "Invalid SSL/TLS certificate")
            }
            factors.add(ReputationFactor("ssl_certificate", 15.0, s, desc))
            weightedSum += s * 15.0
            totalWeight += 15.0
        }

        // 4. DNS Configuration (weight 15 — calibrated so web-only sites without email aren't over-penalized)
        if (dnsInfo != null) {
            var s = 0.0
            val descs = mutableListOf<String>()
            if (!dnsInfo.hasMX) { s += 8.0; descs.add("no MX") }
            if (!dnsInfo.hasSPF) { s += 8.0; descs.add("no SPF") }
            if (!dnsInfo.hasDMARC) { s += 8.0; descs.add("no DMARC") }
            if (dnsInfo.nameservers.size == 1) { s += 10.0; descs.add("single NS") }
            if (dnsInfo.fastFlux) { s += 60.0; descs.add("fast flux") }
            if (dnsInfo.isCnameToCloud) { s -= 8.0; descs.add("cloud: ${dnsInfo.cloudProvider}") }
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
            val hasAuthInputs = contentInfo.hasLoginForm && contentInfo.hasPasswordField
            if (hasAuthInputs) {
                s += 15.0
                descs.add("login form")
            }
            if (contentInfo.brandKeywords.isNotEmpty()) {
                val mismatchedBrands = contentInfo.brandKeywords.filter { brand ->
                    !TrustedDomains.isLegitimateBrandDomain(brand, domain)
                }
                if (mismatchedBrands.isNotEmpty()) {
                    val penalty = if (hasAuthInputs || contentInfo.hasPasswordField) 60.0 else 35.0
                    s += penalty
                    descs.add("title/heading brand mismatch: ${mismatchedBrands.take(3).joinToString(", ")}")
                }
            }
            if (contentInfo.iframeCount > 6) {
                s += 15.0
                descs.add("many iframes (${contentInfo.iframeCount})")
            }
            if (contentInfo.suspiciousPatterns.isNotEmpty()) {
                s += contentInfo.suspiciousPatterns.size * 25.0
                descs.add("obfuscated/hidden JS: ${contentInfo.suspiciousPatterns.joinToString(", ")}")
            }
            s = min(s, 100.0)
            val desc = descs.joinToString("; ").ifBlank { "Content normal" }
            factors.add(ReputationFactor("content_analysis", 20.0, s, desc))
            weightedSum += s * 20.0
            totalWeight += 20.0
        }

        // 6. WHOIS Privacy (weight 5 — GDPR makes WHOIS privacy standard on legitimate domains)
        if (whoisInfo?.privacyProtected == true) {
            factors.add(ReputationFactor("whois_privacy", 5.0, 15.0, "WHOIS privacy protection enabled"))
            weightedSum += 15.0 * 5.0
            totalWeight += 5.0
        }

        // 7. Common Registrar (weight 5)
        val registrar = whoisInfo?.registrar
        if (!registrar.isNullOrBlank()) {
            val reg = registrar.lowercase()
            if (disposableRegistrars.any { reg.contains(it) }) {
                factors.add(ReputationFactor("registrar", 5.0, 10.0, "Common retail registrar ($registrar)"))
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

