package com.example.data.engine

import com.example.data.model.EmailAnalysisResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * On-device Email Spoofing & Authentication Analyzer.
 * Checks From / Display-Name / Reply-To / Return-Path mismatches,
 * dangerous attachment extensions, urgency/lure phrases, and live DoH TXT
 * records for SPF, DMARC, DKIM selector, and BIMI.
 */
object EmailSpoofingAnalyzer {

    private val emailRegex = Regex("""[a-zA-Z0-9._%+\-]+@[a-zA-Z0-9.\-]+\.[a-zA-Z]{2,}""")
    private val urlRegex = Regex("""https?://[^\s<>"')]+""", RegexOption.IGNORE_CASE)

    private val riskyExtensions = listOf(
        ".iso", ".img", ".lnk", ".xlsm", ".xltm", ".docm", ".dotm",
        ".pptm", ".exe", ".scr", ".bat", ".cmd", ".ps1", ".vbs",
        ".js", ".jar", ".apk", ".zip", ".rar", ".7z", ".html", ".htm"
    )

    private val urgencyKeywords = listOf(
        "urgente", "urgent", "inmediatamente", "immediately",
        "cuenta suspendida", "account suspended", "verifique su cuenta", "verify your account",
        "último aviso", "final warning", "bloqueada", "blocked",
        "restablecer contraseña", "reset password", "factura vencida", "overdue invoice",
        "pago rechazado", "payment failed", "transferencia", "wire transfer",
        "acción requerida", "action required", "confirme su identidad", "confirm identity"
    )

    private val protectedBrands = mapOf(
        "paypal" to listOf("paypal.com"),
        "microsoft" to listOf("microsoft.com", "office.com", "outlook.com", "live.com"),
        "apple" to listOf("apple.com", "icloud.com"),
        "google" to listOf("google.com", "gmail.com", "youtube.com"),
        "amazon" to listOf("amazon.com", "amazon.es", "amazon.com.mx"),
        "netflix" to listOf("netflix.com"),
        "santander" to listOf("santander.com", "bancosantander.es"),
        "bbva" to listOf("bbva.com", "bbva.es", "bbva.mx"),
        "caixabank" to listOf("caixabank.es", "caixabank.com"),
        "correos" to listOf("correos.es"),
        "dhl" to listOf("dhl.com"),
        "fedex" to listOf("fedex.com"),
        "ups" to listOf("ups.com"),
        "agencia tributaria" to listOf("agenciatributaria.es", "aeat.es"),
        "hacienda" to listOf("agenciatributaria.es", "gob.es", "sat.gob.mx"),
        "irs" to listOf("irs.gov"),
        "banamex" to listOf("banamex.com", "citibanamex.com"),
        "banorte" to listOf("banorte.com"),
        "mercado pago" to listOf("mercadopago.com", "mercadopago.com.mx", "mercadopago.com.ar")
    )

    suspend fun analyze(
        rawHeadersOrText: String,
        fromOverride: String = "",
        bodyText: String = "",
        attachmentNames: String = "",
        performNetworkChecks: Boolean = true,
        mailtoOnly: Boolean = false
    ): EmailAnalysisResult = withContext(Dispatchers.IO) {
        val combined = listOf(rawHeadersOrText, bodyText).joinToString("\n")
        val headers = parseHeaders(rawHeadersOrText)

        val rawFrom = fromOverride.ifBlank { headers["from"].orEmpty() }
        val rawReplyTo = headers["reply-to"].orEmpty()
        val rawReturnPath = headers["return-path"].orEmpty()
        val dkimSigHeader = headers["dkim-signature"].orEmpty()
        val authResults = headers["authentication-results"].orEmpty().lowercase()

        // Only fall back to extracting an email from rawHeadersOrText (not arbitrary body mentions)
        val fromAddress = extractFirstEmail(rawFrom).ifBlank { extractFirstEmail(rawHeadersOrText) }
        val displayName = extractDisplayName(rawFrom)
        val replyToAddress = extractFirstEmail(rawReplyTo)
        val returnPathAddress = extractFirstEmail(rawReturnPath)

        val fromDomain = fromAddress.substringAfter("@", "").lowercase()
        val replyToDomain = replyToAddress.substringAfter("@", "").lowercase()
        val returnPathDomain = returnPathAddress.substringAfter("@", "").lowercase()

        val findings = mutableListOf<String>()
        var score = 0

        // 1. Header mismatches
        var headerMismatch = false
        if (fromDomain.isNotBlank() && replyToDomain.isNotBlank() && !sameRootDomain(fromDomain, replyToDomain)) {
            headerMismatch = true
            score += 30
            findings.add("Reply-To ($replyToDomain) no coincide con el dominio From ($fromDomain)")
        }
        if (fromDomain.isNotBlank() && returnPathDomain.isNotBlank() && !sameRootDomain(fromDomain, returnPathDomain)) {
            // Legitimate ESPs (SendGrid, Mailchimp, SES) use a separate bounce domain in Return-Path.
            // Keep informational / minor weight so newsletters aren't flagged unless paired with other anomalies.
            score += 8
            findings.add("Return-Path ($returnPathDomain) difiere del dominio From ($fromDomain)")
        }

        // 2. Display name / brand spoofing (whole-word boundaries prevent "startups"->"ups" or "first"->"irs")
        var spoofedBrand: String? = null
        val displayLower = displayName.lowercase()
        for ((brand, legitimateDomains) in protectedBrands) {
            if (displayLower.isNotBlank() && TrustedDomains.containsWholeBrand(displayLower, brand)) {
                val matchesLegit = fromDomain.isNotBlank() && (
                    TrustedDomains.isLegitimateBrandDomain(brand, fromDomain) ||
                        legitimateDomains.any { fromDomain == it || fromDomain.endsWith(".$it") }
                    )
                if (!matchesLegit && fromDomain.isNotBlank()) {
                    spoofedBrand = brand
                    score += 38
                    findings.add("Posible suplantación de marca: el nombre visible menciona '$brand' pero el dominio es '$fromDomain'")
                    break
                }
            }
        }

        // 3. Authentication-Results header parsing (if raw headers pasted)
        if (authResults.isNotBlank()) {
            if (authResults.contains("spf=fail") || authResults.contains("spf=softfail")) {
                score += 25
                findings.add("Authentication-Results reporta fallo SPF")
            }
            if (authResults.contains("dkim=fail")) {
                score += 25
                findings.add("Authentication-Results reporta firma DKIM inválida")
            }
            if (authResults.contains("dmarc=fail")) {
                score += 30
                findings.add("Authentication-Results reporta fallo DMARC")
            }
        }

        // 4. DKIM selector extraction from DKIM-Signature header
        val dkimHeaderPresent = dkimSigHeader.isNotBlank()
        val dkimSelectorHint = Regex("""\bs=([a-zA-Z0-9._\-]+)""").find(dkimSigHeader)?.groupValues?.get(1).orEmpty()
        if (!dkimHeaderPresent && rawHeadersOrText.contains("From:", ignoreCase = true)) {
            score += 10
            findings.add("No se encontró cabecera DKIM-Signature en los encabezados pegados")
        }

        // 5. Live DoH DNS checks for SPF, DMARC, DKIM, BIMI
        var spfStatus = "unknown"
        var spfRecord = ""
        var dmarcStatus = "unknown"
        var dmarcRecord = ""
        var bimiStatus = "unknown"
        var usedNetwork = false

        if (performNetworkChecks && fromDomain.contains(".")) {
            usedNetwork = true
            val txtRecords = queryDohTxt(fromDomain)
            val spf = txtRecords.firstOrNull { it.lowercase().startsWith("v=spf1") }
            if (spf != null) {
                spfRecord = spf
                spfStatus = when {
                    spf.contains("-all") -> "pass"
                    spf.contains("~all") -> "softfail"
                    spf.contains("+all") -> "permfail"
                    else -> "pass"
                }
                if (spf.contains("+all")) {
                    score += 25
                    findings.add("Registro SPF inseguro (+all permite enviar desde cualquier servidor)")
                } else if (spf.contains("?all")) {
                    score += 8
                    findings.add("Registro SPF neutral (?all)")
                }
            } else {
                spfStatus = "missing"
                if (!mailtoOnly) {
                    score += 10
                    findings.add("El dominio $fromDomain no publica registro SPF (v=spf1)")
                }
            }

            val dmarcRecords = queryDohTxt("_dmarc.$fromDomain")
            val dmarc = dmarcRecords.firstOrNull { it.lowercase().startsWith("v=dmarc1") }
            if (dmarc != null) {
                dmarcRecord = dmarc
                val policy = Regex("""\bp=([a-zA-Z]+)""", RegexOption.IGNORE_CASE)
                    .find(dmarc)?.groupValues?.get(1)?.lowercase() ?: "none"
                dmarcStatus = policy
                if (policy == "none" && !mailtoOnly) {
                    score += 5
                    findings.add("Política DMARC en modo monitoreo (p=none): no bloquea suplantación")
                }
            } else {
                dmarcStatus = "missing"
                if (!mailtoOnly) {
                    score += 10
                    findings.add("El dominio $fromDomain no publica registro DMARC (_dmarc)")
                }
            }

            val bimiRecords = queryDohTxt("default._bimi.$fromDomain")
            bimiStatus = if (bimiRecords.any { it.lowercase().startsWith("v=bimi1") }) {
                "present"
            } else {
                "missing"
            }

            if (dkimSelectorHint.isNotBlank()) {
                val dkimDns = queryDohTxt("$dkimSelectorHint._domainkey.$fromDomain")
                if (dkimDns.none { it.contains("v=DKIM1", ignoreCase = true) || it.contains("p=", ignoreCase = true) }) {
                    score += 20
                    findings.add("Selector DKIM '$dkimSelectorHint' no encontrado en DNS")
                }
            }
        }

        // 6. Risky attachments
        val allAttachmentsText = listOf(attachmentNames, headers["content-disposition"].orEmpty()).joinToString(" ")
        val foundAttachments = riskyExtensions.filter { ext ->
            Regex("""[^\s"'<>]+${Regex.escape(ext)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(allAttachmentsText)
        }
        if (foundAttachments.isNotEmpty()) {
            score += 30
            findings.add("Extensiones de adjunto de alto riesgo: ${foundAttachments.joinToString(", ")}")
        }

        // 7. Urgency / phishing cues
        val lowerCombined = combined.lowercase()
        val urgencyHits = urgencyKeywords.filter { lowerCombined.contains(it) }.distinct()
        if (urgencyHits.isNotEmpty()) {
            score += (urgencyHits.size * 6).coerceAtMost(24)
            findings.add("Lenguaje de urgencia o coerción detectado (${urgencyHits.take(4).joinToString(", ")})")
        }

        // 8. Embedded URLs + heuristic check (covers subdomain punycode, obfuscated IP, HTTP login, risky downloads)
        val urls = urlRegex.findAll(combined).map { it.value.trimEnd('.', ',', ';', ')') }.distinct().take(10).toList()
        var suspiciousUrlCount = 0
        for (url in urls) {
            val host = ReputationEngine.extractDomain(url)
            val hits = ReputationEngine.checkHeuristics(host, url = url)
            val localScore = ReputationEngine.analyzeDomainLocalOnly(url)
            if (host.contains("xn--") || ReputationEngine.isIpAddress(host) || hits.isNotEmpty() || localScore >= 40.0) {
                suspiciousUrlCount++
            }
        }
        if (suspiciousUrlCount > 0) {
            score += (suspiciousUrlCount * 22).coerceAtMost(44)
            findings.add("$suspiciousUrlCount enlace(s) sospechoso(s) en el cuerpo (punycode, IP, descarga o señuelo de marca)")
        }

        // 9. DLP check inside body
        val dlpHits = DlpScanner.scan(combined)
        if (dlpHits.isNotEmpty()) {
            score += 15
            findings.add("Se detectaron datos sensibles (${dlpHits.joinToString { it.name }})")
        }

        val finalScore = score.coerceIn(0, 100)
        val riskLevel = when {
            finalScore >= 75 -> "critical"
            finalScore >= 55 -> "high"
            finalScore >= 30 -> "medium"
            finalScore >= 12 -> "low"
            else -> "clean"
        }
        val verdict = when (riskLevel) {
            "critical" -> "Alta probabilidad de Email Spoofing / Phishing"
            "high" -> "Correo sospechoso: no abras enlaces ni adjuntos"
            "medium" -> "Precaución: revisa manualmente el remitente"
            "low" -> "Riesgo bajo con observaciones menores"
            else -> "Sin señales evidentes de suplantación"
        }

        EmailAnalysisResult(
            fromAddress = fromAddress.ifBlank { "No detectado" },
            displayName = displayName,
            replyToAddress = replyToAddress,
            returnPathAddress = returnPathAddress,
            senderDomain = fromDomain,
            spfStatus = spfStatus,
            spfRecord = spfRecord,
            dmarcStatus = dmarcStatus,
            dmarcRecord = dmarcRecord,
            dkimHeaderPresent = dkimHeaderPresent,
            dkimSelectorHint = dkimSelectorHint,
            bimiStatus = bimiStatus,
            headerMismatch = headerMismatch,
            spoofedBrand = spoofedBrand,
            suspiciousAttachments = foundAttachments,
            urgencyHits = urgencyHits,
            extractedUrls = urls,
            riskScore = finalScore,
            riskLevel = riskLevel,
            verdict = verdict,
            findings = findings,
            usedNetwork = usedNetwork
        )
    }

    private fun parseHeaders(raw: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        var currentKey: String? = null
        raw.lines().forEach { line ->
            if (line.isBlank()) return@forEach
            if ((line.startsWith(" ") || line.startsWith("\t")) && currentKey != null) {
                result[currentKey!!] = (result[currentKey].orEmpty() + " " + line.trim()).trim()
            } else if (line.contains(":")) {
                val idx = line.indexOf(":")
                val key = line.substring(0, idx).trim().lowercase()
                val value = line.substring(idx + 1).trim()
                if (key.length in 2..40 && !key.contains(" ")) {
                    currentKey = key
                    result[key] = value
                }
            }
        }
        return result
    }

    private fun extractFirstEmail(text: String): String {
        return emailRegex.find(text)?.value.orEmpty()
    }

    private fun extractDisplayName(rawFrom: String): String {
        if (!rawFrom.contains("<")) return ""
        return rawFrom.substringBefore("<").trim().trim('"', '\'')
    }

    private fun sameRootDomain(d1: String, d2: String): Boolean {
        val r1 = rootDomain(d1)
        val r2 = rootDomain(d2)
        return r1.isNotBlank() && r1 == r2
    }

    private fun rootDomain(domain: String): String {
        return TrustedDomains.extractRegistrableDomain(domain)
    }

    private fun queryDohTxt(name: String): List<String> {
        return try {
            val encoded = URLEncoder.encode(name, "UTF-8")
            val conn = (URL("https://cloudflare-dns.com/dns-query?name=$encoded&type=TXT").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/dns-json")
                connectTimeout = 4500
                readTimeout = 4500
            }
            try {
                if (conn.responseCode != 200) return emptyList()
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val answers = json.optJSONArray("Answer") ?: return emptyList()
                (0 until answers.length()).mapNotNull { i ->
                    val ans = answers.optJSONObject(i) ?: return@mapNotNull null
                    if (ans.optInt("type") == 16) {
                        ans.optString("data").replace("\" \"", "").trim('"')
                    } else null
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
