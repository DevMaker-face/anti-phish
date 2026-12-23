package com.example.data.autonomous

import android.net.Uri
import com.example.data.engine.ReputationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class UrlInspectionPrep(
    val originalUrl: String,
    val resolvedUrl: String,
    val cleanedUrl: String,
    val wasShortened: Boolean,
    val redirectChain: List<String>,
    val removedTrackersCount: Int,
    val finalDomain: String,
    val extractedOpenRedirectUrl: String? = null,
    val decodedObfuscatedIp: String? = null
)

/**
 * Safely cleans tracking query parameters and resolves shortened URLs (e.g., bit.ly, t.co)
 * using manual HTTP redirect hops (no cookies, no JS execution, no auto-follow, max 5 hops).
 * Also performs proactive inspection of embedded open redirects and obfuscated numeric/hex IP hosts.
 */
object UrlUnshortener {

    private val shorteners = setOf(
        "bit.ly", "tinyurl.com", "t.co", "cutt.ly", "is.gd", "rb.gy", "goo.gl",
        "shorturl.at", "s.id", "ow.ly", "buff.ly", "rebrand.ly", "tiny.cc",
        "lnkd.in", "shrtco.de", "cli.re", "soo.gd", "v.gd", "x.co", "u.to",
        "adf.ly", "bl.ink", "qr.ae"
    )

    private val trackerParams = setOf(
        "fbclid", "gclid", "dclid", "msclkid", "twclid", "yclid",
        "mc_cid", "mc_eid", "igshid", "igsh", "si", "ref_src", "ref_url",
        "_hsenc", "_hsmi", "oly_enc_id", "oly_anon_id", "vero_id", "wickedid"
    )

    private val redirectParamNames = setOf(
        "redirect", "redirect_uri", "redirect_url", "url", "link", "target",
        "dest", "destination", "next", "goto", "continue", "return", "returnto",
        "return_url", "to", "r", "u", "out", "q", "ref", "target_url"
    )

    private const val MAX_HOPS = 5
    private const val TIMEOUT_MS = 3500

    fun isShortenerUrl(url: String): Boolean {
        val domain = ReputationEngine.extractDomain(url)
        return shorteners.any { domain == it || domain.endsWith(".$it") }
    }

    /**
     * Decodes obfuscated IP addresses used by threat actors to evade blocklists:
     * - Dword / Decimal integer (e.g. 2130706433 -> 127.0.0.1)
     * - Hexadecimal integer (e.g. 0x7f000001 -> 127.0.0.1)
     * - Hexadecimal dotted (e.g. 0x7f.0.0.1 -> 127.0.0.1)
     * - Octal dotted (e.g. 0177.0.0.1 -> 127.0.0.1)
     */
    fun decodeObfuscatedIpHost(rawHost: String): String? {
        val host = rawHost.trim().lowercase().removePrefix("www.").trimEnd('.')
        if (host.isEmpty()) return null

        // 1. Single 32-bit unsigned dword (decimal or hex)
        val dwordVal: Long? = when {
            host.startsWith("0x") -> host.drop(2).toLongOrNull(16)
            host.all { it.isDigit() } -> host.toLongOrNull(10)
            else -> null
        }
        if (dwordVal != null && dwordVal in 1L..4294967295L) {
            val a = (dwordVal shr 24) and 0xFF
            val b = (dwordVal shr 16) and 0xFF
            val c = (dwordVal shr 8) and 0xFF
            val d = dwordVal and 0xFF
            return "$a.$b.$c.$d"
        }

        // 2. Dotted notation with hex or octal parts (e.g. 0x7f.0.0.1 or 0177.0.0.1)
        if (host.contains('.')) {
            val parts = host.split('.')
            if (parts.size == 4) {
                val decodedParts = parts.mapNotNull { part ->
                    when {
                        part.startsWith("0x") -> part.drop(2).toIntOrNull(16)
                        part.length > 1 && part.startsWith("0") && part.all { it in '0'..'7' } -> part.toIntOrNull(8)
                        part.all { it.isDigit() } -> part.toIntOrNull(10)
                        else -> null
                    }?.takeIf { it in 0..255 }
                }
                if (decodedParts.size == 4 && (parts.any { it.startsWith("0x") || (it.length > 1 && it.startsWith("0")) })) {
                    return decodedParts.joinToString(".")
                }
            }
        }
        return null
    }

    /**
     * Extracts an embedded redirect URL from query parameters (open redirect exploitation).
     * Prevents attackers from disguising phishing attacks behind trusted domains
     * (e.g. https://google.com/url?q=https://phishing.xyz).
     * Uses pure string parsing so it operates efficiently on both Android runtime and JVM unit tests.
     */
    fun extractEmbeddedRedirectUrl(rawUrl: String): String? {
        val query = rawUrl.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        val outerDomain = ReputationEngine.extractDomain(rawUrl)
        val pairs = query.split('&')
        for (pair in pairs) {
            val eq = pair.indexOf('=')
            if (eq != -1) {
                val key = pair.substring(0, eq).trim().lowercase()
                if (key in redirectParamNames) {
                    var rawVal = pair.substring(eq + 1).trim()
                    if (rawVal.contains("%")) {
                        rawVal = runCatching { java.net.URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
                    }
                    if (rawVal.startsWith("http://", ignoreCase = true) ||
                        rawVal.startsWith("https://", ignoreCase = true)
                    ) {
                        val innerDomain = ReputationEngine.extractDomain(rawVal)
                        if (innerDomain.isNotBlank() && innerDomain != outerDomain) {
                            return rawVal
                        }
                    }
                }
            }
        }
        return null
    }

    fun stripTrackers(rawUrl: String): Pair<String, Int> {
        return runCatching {
            val uri = Uri.parse(rawUrl)
            val paramNames = uri.queryParameterNames
            if (paramNames.isEmpty()) return@runCatching rawUrl to 0
            val builder = uri.buildUpon().clearQuery()
            var removed = 0
            for (name in paramNames) {
                val lower = name.lowercase()
                if (lower.startsWith("utm_") || lower in trackerParams) {
                    removed++
                    continue
                }
                for (value in uri.getQueryParameters(name)) {
                    builder.appendQueryParameter(name, value)
                }
            }
            val cleaned = builder.build().toString()
            cleaned to removed
        }.getOrDefault(rawUrl to 0)
    }

    suspend fun inspectAndExpand(
        rawUrl: String,
        stripTrackersEnabled: Boolean = true
    ): UrlInspectionPrep = withContext(Dispatchers.IO) {
        val normalized = ReputationEngine.normalizeUrl(rawUrl)
        val initialDomain = ReputationEngine.extractDomain(normalized)
        val decodedIp = decodeObfuscatedIpHost(initialDomain)

        // 1. Proactively extract open redirect targets embedded in query parameters
        val embeddedRedirect = extractEmbeddedRedirectUrl(normalized)
        val startUrl = embeddedRedirect ?: normalized

        val shortened = isShortenerUrl(startUrl)
        val chain = mutableListOf(normalized)
        if (embeddedRedirect != null && embeddedRedirect != normalized) {
            chain.add(embeddedRedirect)
        }
        var current = startUrl

        if (shortened || isShortenerUrl(current)) {
            var hops = 0
            while (hops < MAX_HOPS) {
                val next = resolveSingleHop(current) ?: break
                if (next == current || chain.contains(next)) break
                chain.add(next)
                current = next
                hops++
                if (!isShortenerUrl(current)) break
            }
        }

        val (finalUrl, removedCount) = if (stripTrackersEnabled) {
            stripTrackers(current)
        } else {
            current to 0
        }

        val finalDomain = ReputationEngine.extractDomain(finalUrl)

        UrlInspectionPrep(
            originalUrl = normalized,
            resolvedUrl = current,
            cleanedUrl = finalUrl,
            wasShortened = (shortened || embeddedRedirect != null) && chain.size > 1,
            redirectChain = chain,
            removedTrackersCount = removedCount,
            finalDomain = finalDomain,
            extractedOpenRedirectUrl = embeddedRedirect,
            decodedObfuscatedIp = decodedIp
        )
    }

    private fun resolveSingleHop(urlString: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlString)
            if (url.protocol != "http" && url.protocol != "https") return null
            conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "HEAD"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                useCaches = false
                setRequestProperty("User-Agent", "Mini-SWG-LinkGuard/1.0")
            }
            var code = conn.responseCode
            // Some shorteners reject HEAD with 403/405 — retry with minimal GET without reading body
            if (code == HttpURLConnection.HTTP_BAD_METHOD || code == HttpURLConnection.HTTP_FORBIDDEN) {
                conn.disconnect()
                conn = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    useCaches = false
                    setRequestProperty("User-Agent", "Mini-SWG-LinkGuard/1.0")
                }
                code = conn.responseCode
            }
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")?.trim() ?: return null
                if (location.startsWith("http://", true) || location.startsWith("https://", true)) {
                    location
                } else {
                    URL(url, location).toString()
                }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
