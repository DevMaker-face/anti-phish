package com.example.data.autonomous

import com.example.data.engine.SmishingAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class PublicSpamSyncResult(
    val numbers: Map<String, CachedFraudNumber>,
    val ftcCount: Int,
    val aiBlocklistCount: Int,
    val okSources: Int
)

/**
 * Fetches optional, zero-API-key public spam & robocall phone number blocklists:
 * 1) FTC Do Not Call Top 5,000 aggregated complaint CSV (usacallerlookup/ftc-robocall-dataset)
 * 2) AI-Number-Blocklist E.164 robocaller list (Shalom-Karr/AI-Number-Blocklist)
 *
 * Strictly optional and stored separately from the user's Firestore community reports.
 */
object PublicSpamPhoneFeedClient {

    private const val FTC_TOP_5000_CSV_URL =
        "https://raw.githubusercontent.com/usacallerlookup/ftc-robocall-dataset/main/data/ftc-complaints-top-5000.csv"
    private const val AI_ROBOCALL_TXT_URL =
        "https://raw.githubusercontent.com/Shalom-Karr/AI-Number-Blocklist/main/blacklist.txt"

    private const val MAX_FTC_ENTRIES = 5_000
    private const val MAX_AI_ENTRIES = 6_000
    private const val TIMEOUT_MS = 12_000

    suspend fun fetchAllPublicFeeds(): PublicSpamSyncResult = withContext(Dispatchers.IO) {
        coroutineScope {
            val ftcDeferred = async { fetchFtcTop5000() }
            val aiDeferred = async { fetchAiBlocklist() }

            val ftc = ftcDeferred.await()
            val ai = aiDeferred.await()

            val merged = LinkedHashMap<String, CachedFraudNumber>()
            // Merge AI blocklist first, then FTC so rich complaint counts/categories take precedence
            merged.putAll(ai)
            merged.putAll(ftc)

            val okSources = (if (ftc.isNotEmpty()) 1 else 0) + (if (ai.isNotEmpty()) 1 else 0)
            PublicSpamSyncResult(
                numbers = merged,
                ftcCount = ftc.size,
                aiBlocklistCount = ai.size,
                okSources = okSources
            )
        }
    }

    private fun fetchFtcTop5000(): Map<String, CachedFraudNumber> {
        val result = LinkedHashMap<String, CachedFraudNumber>()
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(FTC_TOP_5000_CSV_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", "Mini-SWG-Android/1.0")
            }
            if (conn.responseCode !in 200..299) return emptyMap()
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                val headerLine = reader.readLine() ?: return emptyMap()
                val headers = parseCsvLine(headerLine).map { it.trim().lowercase() }
                val phoneIdx = headers.indexOfFirst { it == "phone" || it.contains("number") }.takeIf { it >= 0 } ?: 0
                val complaintsIdx = headers.indexOfFirst { it.contains("complaint") }
                val robocallPctIdx = headers.indexOfFirst { it.contains("robocall_pct") }
                val subjectIdx = headers.indexOfFirst { it.contains("subject") || it.contains("category") }

                var line: String?
                while (reader.readLine().also { line = it } != null && result.size < MAX_FTC_ENTRIES) {
                    val raw = line?.trim().orEmpty()
                    if (raw.isEmpty()) continue
                    val cols = parseCsvLine(raw)
                    if (cols.size <= phoneIdx) continue
                    val digits = cols[phoneIdx].filter { it.isDigit() }
                    if (digits.length < 10) continue
                    val e164 = if (digits.length == 10) "+1$digits" else "+$digits"
                    val normalized = SmishingAnalyzer.normalizeToE164(e164)
                    if (!SmishingAnalyzer.isValidE164(normalized)) continue

                    val complaints = complaintsIdx.takeIf { it in cols.indices }
                        ?.let { cols[it].trim().toLongOrNull() } ?: 1L
                    val subject = subjectIdx.takeIf { it in cols.indices }
                        ?.let { cols[it].trim() }.orEmpty()
                    val roboPct = robocallPctIdx.takeIf { it in cols.indices }
                        ?.let { cols[it].trim() }.orEmpty()

                    val reason = buildString {
                        append("Lista pública FTC DNC")
                        if (subject.isNotBlank()) append(" · $subject")
                        if (roboPct.isNotBlank()) append(" ($roboPct% robocall)")
                    }.take(120)

                    result[normalized] = CachedFraudNumber(
                        phoneNumber = normalized,
                        categoryLabel = "Spam / Robocall (FTC)",
                        reason = reason,
                        reportCount = complaints.coerceAtLeast(1L)
                    )
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchAiBlocklist(): Map<String, CachedFraudNumber> {
        val result = LinkedHashMap<String, CachedFraudNumber>()
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(AI_ROBOCALL_TXT_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", "Mini-SWG-Android/1.0")
            }
            if (conn.responseCode !in 200..299) return emptyMap()
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null && result.size < MAX_AI_ENTRIES) {
                    val raw = line?.substringBefore("#")?.trim().orEmpty()
                    if (raw.isEmpty()) continue
                    val normalized = SmishingAnalyzer.normalizeToE164(raw)
                    if (!SmishingAnalyzer.isValidE164(normalized)) continue
                    result[normalized] = CachedFraudNumber(
                        phoneNumber = normalized,
                        categoryLabel = "Robocall IA (Pública)",
                        reason = "Lista comunitaria AI-Number-Blocklist (no API key)",
                        reportCount = 1L
                    )
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseCsvLine(line: String): List<String> {
        val fields = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == ',' && !inQuotes -> {
                    fields.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(c)
            }
            i++
        }
        fields.add(sb.toString())
        return fields
    }
}
