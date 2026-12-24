package com.example.data.engine

import com.example.data.model.ScamCategory
import com.example.data.model.SmsAnalysisResult
import java.security.MessageDigest

/**
 * Zero-permission on-device SMS / Smishing analyzer (Google Play compliant — no READ_SMS).
 * Inspects pasted SMS text & sender ID for URL shorteners, malicious domains against local
 * threat blocklist, OTP/MFA theft lures, urgency phrases, alphanumeric sender spoofing,
 * and computes a SHA-256 hash of the body for privacy-preserving community reporting.
 */
object SmishingAnalyzer {

    private val urlRegex = Regex(
        """(https?://[^\s<>"')]+|\b[a-zA-Z0-9\-]+(?:\.[a-zA-Z0-9\-]+)*\.(?:xyz|top|tk|ml|ga|cf|gq|click|link|shop|info|live|online|site|club|vip|cc|ws|pw|icu|buzz|loan|work|rest|mov|zip|es|com|net|org|co|me|ly|gl|gd|gy|to|at|id)/[^\s<>"')]+)""",
        RegexOption.IGNORE_CASE
    )

    private val shorteners = setOf(
        "bit.ly", "tinyurl.com", "t.co", "cutt.ly", "is.gd", "rb.gy", "goo.gl",
        "shorturl.at", "s.id", "ow.ly", "buff.ly", "rebrand.ly", "tiny.cc",
        "lnkd.in", "shrtco.de", "cli.re", "soo.gd", "v.gd", "x.co", "u.to",
        "adf.ly", "bl.ink", "qr.ae"
    )

    private val otpCodeRegex = Regex("""\b\d{4,8}\b""")

    private val otpKeywords = listOf(
        "codigo", "código", "otp", "token", "clave temporal", "pin",
        "verification code", "security code", "one-time", "2fa", "mfa",
        "no compartas", "do not share", "confirmar acceso", "iniciar sesión",
        "autorizar", "authorize", "verificación"
    )

    private val urgencyKeywords = listOf(
        "urgente", "urgent", "inmediato", "immediately", "último aviso", "final notice",
        "suspendida", "suspended", "bloqueada", "blocked", "desactivada",
        "multa", "fine", "embargo", "penalización", "24 horas", "24h", "hoy mismo",
        "evita cargos", "avoid fees", "reclama", "claim now", "ganaste", "you won",
        "entrega fallida", "failed delivery", "paquete retenido", "customs", "aduanas",
        "peaje", "toll", "adeudo", "cargo no reconocido", "unrecognized charge"
    )

    private val categorySignals = mapOf(
        ScamCategory.PACKAGE_DELIVERY to listOf("paquete", "envío", "entrega", "correos", "dhl", "fedex", "ups", "parcel", "delivery", "aduana", "customs"),
        ScamCategory.FINANCIAL_BANKING to listOf("banco", "bank", "bbva", "santander", "caixabank", "tarjeta", "card", "cuenta", "account", "cargo", "transferencia", "peaje", "toll"),
        ScamCategory.GOVERNMENT_IMPOSTOR to listOf("hacienda", "aeat", "sat", "irs", "multa", "dgt", "seguridad social", "gobierno", "tax", "refund", "reembolso"),
        ScamCategory.OTP_THEFT to listOf("código", "codigo", "otp", "token", "2fa", "mfa", "verification code", "security code", "no compartas"),
        ScamCategory.SWEEPSTAKES_PRIZE to listOf("ganaste", "premio", "sorteo", "won", "prize", "lottery", "gift card", "tarjeta regalo"),
        ScamCategory.LOAN_DEBT_RELIEF to listOf("préstamo", "credito", "crédito", "loan", "debt", "deuda", "aprobado", "approved"),
        ScamCategory.TECH_SUPPORT to listOf("virus", "infectado", "apple id", "microsoft", "soporte", "tech support", "almacenamiento lleno"),
        ScamCategory.HEALTHCARE_INSURANCE to listOf("seguro", "insurance", "médico", "receta", "health", "medicare")
    )

    fun analyze(
        senderRaw: String,
        messageBody: String,
        blocklistMap: Map<String, String> = emptyMap(),
        whitelist: List<String> = emptyList()
    ): SmsAnalysisResult {
        val sender = senderRaw.trim()
        val body = messageBody.trim()
        val lower = body.lowercase()
        val findings = mutableListOf<String>()
        var score = 0

        // 1. Sender classification & homoglyph spoofing hints
        val senderType = classifySender(sender)
        val senderSpoofHints = mutableListOf<String>()
        if (senderType == "alphanumeric" && !sender.contains(" ")) {
            val hasZeroOrOneSubstitute = Regex("""^[A-Za-z0-9\-_]{3,15}$""").matches(sender) &&
                Regex("""[A-Za-z][01][A-Za-z]""").containsMatchIn(sender)
            if (hasZeroOrOneSubstitute) {
                senderSpoofHints.add("El remitente '$sender' mezcla letras y dígitos (posible homóglifo ej. 0 por O)")
                score += 22
            }
        }
        findings.addAll(senderSpoofHints)

        // 2. URL extraction & inspection
        val extractedUrls = urlRegex.findAll(body)
            .map { it.value.trimEnd('.', ',', ';', ')', ']') }
            .distinct()
            .take(10)
            .toList()

        val shortenedUrls = mutableListOf<String>()
        val flaggedDomains = mutableListOf<String>()
        val untrustedUrls = mutableListOf<String>()

        for (rawUrl in extractedUrls) {
            val normalized = if (rawUrl.startsWith("http", ignoreCase = true)) rawUrl else "https://$rawUrl"
            val domain = ReputationEngine.extractDomain(normalized)
            val isTrusted = TrustedDomains.isTrustedPlatform(domain, whitelist)
            if (!isTrusted) {
                untrustedUrls.add(rawUrl)
            }
            if (shorteners.any { domain == it || domain.endsWith(".$it") }) {
                shortenedUrls.add(rawUrl)
                score += 18
                continue
            }
            if (isTrusted) continue

            val blockSource = findBlocklistMatchIncludingParents(domain, blocklistMap)
            if (blockSource != null) {
                flaggedDomains.add("$domain ($blockSource)")
                score += 50
            } else {
                val quick = ReputationEngine.analyzeDomainLocalOnly(normalized, whitelist)
                val urlHits = ReputationEngine.checkHeuristics(domain, url = normalized, whitelist = whitelist)
                if (quick >= 45.0 || urlHits.isNotEmpty()) {
                    flaggedDomains.add(domain)
                    score += if (quick >= 45.0) 35 else 25
                }
            }
        }

        if (shortenedUrls.isNotEmpty()) {
            findings.add("Incluye enlace(s) acortado(s) que ocultan el destino real: ${shortenedUrls.joinToString(", ")}")
        }
        if (flaggedDomains.isNotEmpty()) {
            findings.add("Dominio(s) sospechoso(s) o en blocklist: ${flaggedDomains.joinToString(", ")}")
        }

        // 3. Urgency cues (computed before OTP/callback correlation)
        val urgencyHits = urgencyKeywords.filter { lower.contains(it) }.distinct()
        if (urgencyHits.isNotEmpty()) {
            score += (urgencyHits.size * 8).coerceAtMost(32)
            findings.add("Señuelo de urgencia/amenaza: ${urgencyHits.take(4).joinToString(", ")}")
        }

        // 4. OTP / Verification code lure detection (exclude years 1990..2099 and order IDs #1234)
        val hasOtpKeyword = otpKeywords.any { lower.contains(it) }
        val rawCodes = if (hasOtpKeyword) {
            otpCodeRegex.findAll(body)
                .filter { match ->
                    val start = match.range.first
                    val prevChar = if (start > 0) body[start - 1] else ' '
                    val num = match.value.toIntOrNull()
                    val isLikelyYear = match.value.length == 4 && num != null && num in 1990..2099
                    val isOrderRef = prevChar == '#' || prevChar == '$' || prevChar == '€'
                    !isLikelyYear && !isOrderRef
                }
                .map { it.value }
                .distinct()
                .take(4)
                .toList()
        } else emptyList()
        val otpDetected = hasOtpKeyword && rawCodes.isNotEmpty()
        if (otpDetected) {
            if (untrustedUrls.isNotEmpty()) {
                score += 32
                findings.add("Alerta AiTM/OTP: combina código de verificación con enlace externo")
            } else if (extractedUrls.isEmpty()) {
                score += 10
                findings.add("Contiene código temporal/OTP: nunca lo compartas por llamada o SMS")
            }
        }

        // 5. Category inference
        val bestCategory = categorySignals.entries
            .map { (cat, kws) -> cat to kws.count { lower.contains(it) } }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first ?: ScamCategory.OTHER

        // 6. Request for callback number or money transfer (only escalate with urgency/untrusted URL or explicit transfer)
        val hasDirectTransferCue = lower.contains("llama al") || lower.contains("call us") || lower.contains("bizum")
        val hasWhatsappLure = lower.contains("whatsapp") && (urgencyHits.isNotEmpty() || untrustedUrls.isNotEmpty())
        if (hasDirectTransferCue || hasWhatsappLure) {
            score += 15
            findings.add("Induce a llamar o responder por un canal secundario (callback/WhatsApp/Bizum)")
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
            "critical" -> "Alta probabilidad de Smishing / Fraude SMS"
            "high" -> "SMS sospechoso: no pulses el enlace ni compartas códigos"
            "medium" -> "Precaución: verifica por el canal oficial del servicio"
            "low" -> "Riesgo bajo con avisos informativos"
            else -> "Sin señales evidentes de smishing"
        }

        return SmsAnalysisResult(
            sender = sender.ifBlank { "Desconocido" },
            senderType = senderType,
            messageHashSha256 = sha256Hex(body),
            extractedUrls = extractedUrls,
            shortenedUrls = shortenedUrls,
            flaggedDomains = flaggedDomains,
            otpDetected = otpDetected,
            detectedCodes = rawCodes,
            scamCategory = bestCategory,
            urgencyHits = urgencyHits,
            senderSpoofHints = senderSpoofHints,
            riskScore = finalScore,
            riskLevel = riskLevel,
            verdict = verdict,
            findings = findings
        )
    }

    fun normalizeToE164(raw: String, defaultCountryPrefix: String = "+34"): String {
        val cleaned = raw.trim().replace(Regex("[\\s\\-().]"), "")
        if (cleaned.isEmpty()) return ""
        return when {
            cleaned.startsWith("+") -> cleaned
            cleaned.startsWith("00") -> "+" + cleaned.drop(2)
            cleaned.all { it.isDigit() } && cleaned.length >= 11 -> "+$cleaned"
            cleaned.all { it.isDigit() } && cleaned.length in 7..10 -> defaultCountryPrefix + cleaned
            else -> cleaned
        }
    }

    fun isValidE164(phone: String): Boolean {
        return Regex("""^\+[1-9][0-9]{6,14}$""").matches(phone)
    }

    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun classifySender(sender: String): String {
        if (sender.isBlank()) return "unknown"
        val compact = sender.replace(Regex("[\\s\\-().]"), "")
        return when {
            compact.startsWith("+") && compact.drop(1).all { it.isDigit() } -> "e164"
            compact.all { it.isDigit() } && compact.length in 3..6 -> "shortcode"
            compact.all { it.isDigit() } && compact.length >= 7 -> "e164"
            compact.any { it.isLetter() } -> "alphanumeric"
            else -> "unknown"
        }
    }

    private fun findBlocklistMatchIncludingParents(domain: String, blocklistMap: Map<String, String>): String? {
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
}
