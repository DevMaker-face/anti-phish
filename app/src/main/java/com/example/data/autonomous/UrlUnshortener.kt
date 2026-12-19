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
    val finalDomain: String
)

/**
 * Safely cleans tracking query parameters and resolves shortened URLs (e.g., bit.ly, t.co)
 * using manual HTTP redirect hops (no cookies, no JS execution, no auto-follow, max 5 hops).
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

    private const val MAX_HOPS = 5
    private const val TIMEOUT_MS = 3500

    fun isShortenerUrl(url: String): Boolean {
        val domain = ReputationEngine.extractDomain(url)
        return shorteners.any { domain == it || domain.endsWith(".$it") }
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
        val shortened = isShortenerUrl(normalized)
        val chain = mutableListOf(normalized)
        var current = normalized

        if (shortened) {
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

        UrlInspectionPrep(
            originalUrl = normalized,
            resolvedUrl = current,
            cleanedUrl = finalUrl,
            wasShortened = shortened && chain.size > 1,
            redirectChain = chain,
            removedTrackersCount = removedCount,
            finalDomain = ReputationEngine.extractDomain(finalUrl)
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
