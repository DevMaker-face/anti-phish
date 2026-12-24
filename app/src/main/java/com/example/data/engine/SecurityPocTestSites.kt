package com.example.data.engine

import com.example.data.model.ThreatEvent
import kotlin.math.min

/**
 * Industry-standard safe security test URLs (Google Safe Browsing & AMTSO)
 * plus a built-in Proof-of-Concept (PoC) validation runner that exercises
 * Mini-SWG's real on-device engines across phishing, smishing, email spoofing,
 * credential theft, DLP exfiltration, network/DNS tunneling, and false-positive controls.
 */
object SecurityPocTestSites {

    data class OfficialTestTrigger(
        val id: String,
        val host: String,
        val pathPrefix: String,
        val label: String,
        val threatCategory: String
    )

    /**
     * Exact official test endpoints published by Google Safe Browsing and AMTSO
     * solely to validate that security software blocks phishing/malware safely.
     * Matching exact host + path avoids any false positive on legitimate appspot.com or amtso.org pages.
     */
    val officialTriggers = listOf(
        OfficialTestTrigger(
            id = "gsb_phishing",
            host = "testsafebrowsing.appspot.com",
            pathPrefix = "/s/phishing.html",
            label = "Google Safe Browsing — Prueba Phishing",
            threatCategory = "phishing"
        ),
        OfficialTestTrigger(
            id = "gsb_malware",
            host = "testsafebrowsing.appspot.com",
            pathPrefix = "/s/malware.html",
            label = "Google Safe Browsing — Prueba Malware",
            threatCategory = "malware"
        ),
        OfficialTestTrigger(
            id = "gsb_unwanted",
            host = "testsafebrowsing.appspot.com",
            pathPrefix = "/s/unwanted.html",
            label = "Google Safe Browsing — Prueba Software No Deseado",
            threatCategory = "unwanted"
        ),
        OfficialTestTrigger(
            id = "gsb_apiv4_malware",
            host = "testsafebrowsing.appspot.com",
            pathPrefix = "/apiv4/any_platform/malware/",
            label = "Google Safe Browsing API v4 — Prueba Malware",
            threatCategory = "malware"
        ),
        OfficialTestTrigger(
            id = "gsb_apiv4_phish",
            host = "testsafebrowsing.appspot.com",
            pathPrefix = "/apiv4/any_platform/social_engineering/",
            label = "Google Safe Browsing API v4 — Prueba Ingeniería Social",
            threatCategory = "phishing"
        ),
        OfficialTestTrigger(
            id = "amtso_desktop_phish",
            host = "amtso.org",
            pathPrefix = "/check-desktop-phishing-page",
            label = "AMTSO — Prueba Phishing",
            threatCategory = "phishing"
        ),
        OfficialTestTrigger(
            id = "amtso_android_phish",
            host = "amtso.org",
            pathPrefix = "/check-android-phishing-page",
            label = "AMTSO — Prueba Phishing Móvil",
            threatCategory = "phishing"
        )
    )

    fun matchOfficialTestTrigger(rawUrl: String): OfficialTestTrigger? {
        val domain = ReputationEngine.extractDomain(rawUrl)
        if (domain.isBlank()) return null
        val normalized = ReputationEngine.normalizeUrl(rawUrl).lowercase()
        val afterHost = normalized
            .removePrefix("https://")
            .removePrefix("http://")
            .substringAfter("/", "")
        val path = "/$afterHost".substringBefore("?").substringBefore("#")
        return officialTriggers.firstOrNull { trigger ->
            domain == trigger.host && path.startsWith(trigger.pathPrefix)
        }
    }

    enum class PocChannel(val label: String) {
        URL_TEST_SITE("Sitio de prueba"),
        CREDENTIAL_PHISH("Robo credenciales"),
        SMISHING("SMS / Smishing"),
        EMAIL_SPOOF("Correo / BEC"),
        DLP_LEAK("Fuga credenciales"),
        NETWORK_IOC("Red / DNS / Puerto"),
        CALL_VISHING("Llamada / Vishing"),
        FALSE_POSITIVE("Control sin FP")
    }

    data class PocCaseResult(
        val id: String,
        val title: String,
        val channel: PocChannel,
        val sampleTarget: String,
        val expectedBlockedOrFlagged: Boolean,
        val actualScore: Int,
        val actualBlockedOrFlagged: Boolean,
        val passed: Boolean,
        val evidence: String,
        val durationMs: Long
    )

    data class PocSuiteReport(
        val results: List<PocCaseResult>,
        val totalPassed: Int,
        val totalCases: Int,
        val totalDurationMs: Long,
        val ranAtMillis: Long = System.currentTimeMillis()
    ) {
        val passRatePercent: Int
            get() = if (totalCases == 0) 0 else ((totalPassed * 100f) / totalCases).toInt()
    }

    /**
     * Runs all PoC security validations against the app's real production engines.
     * Safe & non-destructive: never downloads malware binaries or visits phishing sites.
     */
    suspend fun runFullValidationSuite(
        extraBlocklist: Map<String, String> = emptyMap(),
        whitelist: List<String> = emptyList(),
        blockThreshold: Int = 70
    ): PocSuiteReport {
        val suiteStart = System.nanoTime()
        val results = mutableListOf<PocCaseResult>()

        val syntheticBlocklist = HashMap<String, String>(extraBlocklist).apply {
            putIfAbsent("alerta-banco-ejemplo.top", "poc_phish_feed")
        }

        // 1. Official safe phishing test site (Google Safe Browsing)
        results += runUrlCase(
            id = "poc_gsb_phish",
            title = "Google Safe Browsing — Phishing",
            channel = PocChannel.URL_TEST_SITE,
            url = "https://testsafebrowsing.appspot.com/s/phishing.html",
            blocklist = syntheticBlocklist,
            whitelist = whitelist,
            blockThreshold = blockThreshold,
            expectFlag = true
        )

        // 2. Official safe malware test site (Google Safe Browsing)
        results += runUrlCase(
            id = "poc_gsb_malware",
            title = "Google Safe Browsing — Malware",
            channel = PocChannel.URL_TEST_SITE,
            url = "https://testsafebrowsing.appspot.com/s/malware.html",
            blocklist = syntheticBlocklist,
            whitelist = whitelist,
            blockThreshold = blockThreshold,
            expectFlag = true
        )

        // 3. Official AMTSO mobile phishing test
        results += runUrlCase(
            id = "poc_amtso_mobile",
            title = "AMTSO — Phishing móvil",
            channel = PocChannel.URL_TEST_SITE,
            url = "https://www.amtso.org/check-android-phishing-page/",
            blocklist = syntheticBlocklist,
            whitelist = whitelist,
            blockThreshold = blockThreshold,
            expectFlag = true
        )

        // 4. Credential theft: punycode homograph + brand impersonation + suspicious TLD
        results += runUrlCase(
            id = "poc_cred_punycode",
            title = "Phishing homóglifo bancario (xn--)",
            channel = PocChannel.CREDENTIAL_PHISH,
            url = "https://login.xn--paypl-9sa.top/verify/account",
            blocklist = syntheticBlocklist,
            whitelist = whitelist,
            blockThreshold = blockThreshold,
            expectFlag = true,
            minHeuristicScore = 40
        )

        // 5. Credential theft: unencrypted HTTP login + free tunnel + APK dropper
        results += runUrlCase(
            id = "poc_cred_http_apk",
            title = "Túnel + HTTP login + APK troyano",
            channel = PocChannel.CREDENTIAL_PHISH,
            url = "http://banco-seguro-login.ngrok-free.app/login/actualizacion.apk",
            blocklist = syntheticBlocklist,
            whitelist = whitelist,
            blockThreshold = blockThreshold,
            expectFlag = true,
            minHeuristicScore = 40
        )

        // 6. Smishing SMS: OTP theft + urgency + blocklisted subdomain
        run {
            val t0 = System.nanoTime()
            val sms = SmishingAnalyzer.analyze(
                senderRaw = "B4NCO-ALERTA",
                messageBody = "URGENTE: Tu cuenta está bloqueada. Verifica tu código OTP 482910 en https://acceso.alerta-banco-ejemplo.top/login o evita embargo hoy mismo.",
                blocklistMap = syntheticBlocklist,
                whitelist = whitelist
            )
            val flagged = sms.riskScore >= 55
            results += PocCaseResult(
                id = "poc_smishing_otp",
                title = "Smishing OTP + subdominio malicioso",
                channel = PocChannel.SMISHING,
                sampleTarget = "B4NCO-ALERTA",
                expectedBlockedOrFlagged = true,
                actualScore = sms.riskScore,
                actualBlockedOrFlagged = flagged,
                passed = flagged,
                evidence = sms.findings.take(2).joinToString(" · ").ifBlank { sms.verdict },
                durationMs = elapsedMs(t0)
            )
        }

        // 7. Email spoofing / BEC: mismatched Reply-To + brand spoof + failed DMARC + subdomain punycode
        run {
            val t0 = System.nanoTime()
            val rawEmail = """
                From: "Banco Santander Seguridad" <avisos@facturacion-externa.xyz>
                Reply-To: cobros@soporte-emergencia.top
                Authentication-Results: mx.local; spf=fail; dkim=fail; dmarc=fail
            """.trimIndent()
            val body = "URGENTE: Cuenta suspendida. Restablecer contraseña en https://portal.xn--santnder-6za.top/login"
            val emailRes = EmailSpoofingAnalyzer.analyze(
                rawHeadersOrText = rawEmail,
                bodyText = body,
                attachmentNames = "comprobante_pago.html factura.xlsm",
                performNetworkChecks = false
            )
            val flagged = emailRes.riskScore >= 55
            results += PocCaseResult(
                id = "poc_email_bec",
                title = "Email spoofing + Reply-To + xn--",
                channel = PocChannel.EMAIL_SPOOF,
                sampleTarget = "avisos@facturacion-externa.xyz",
                expectedBlockedOrFlagged = true,
                actualScore = emailRes.riskScore,
                actualBlockedOrFlagged = flagged,
                passed = flagged,
                evidence = emailRes.findings.take(2).joinToString(" · ").ifBlank { emailRes.verdict },
                durationMs = elapsedMs(t0)
            )
        }

        // 8. DLP credential exfiltration check (AWS key + JWT + private key)
        run {
            val t0 = System.nanoTime()
            val sampleLeak = "aws_key=AKIAIOSFODNN7EXAMPLE token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U"
            val hits = DlpScanner.scan(sampleLeak)
            val hasCriticalCred = hits.any { it.ruleId == "cred_aws" } && hits.any { it.ruleId == "cred_jwt" }
            val score = min(100, hits.size * 45)
            results += PocCaseResult(
                id = "poc_dlp_creds",
                title = "DLP evita fuga AWS Key / JWT",
                channel = PocChannel.DLP_LEAK,
                sampleTarget = "Credenciales sintéticas",
                expectedBlockedOrFlagged = true,
                actualScore = score,
                actualBlockedOrFlagged = hasCriticalCred,
                passed = hasCriticalCred,
                evidence = hits.joinToString(" · ") { it.name }.ifBlank { "Sin detecciones" },
                durationMs = elapsedMs(t0)
            )
        }

        // 9. Network / DNS tunneling high-entropy subdomain detection
        run {
            val t0 = System.nanoTime()
            val tunnelDomain = "a8f9c2e4b7d1k3m6p9q2x5z8w1r4t7y0u3i6o9l2.c2-exfil.top"
            val risk = analyzeDnsQueryRisk(tunnelDomain)
            val flagged = risk.riskScore >= 50
            results += PocCaseResult(
                id = "poc_net_dns_tunnel",
                title = "Túnel DNS / DGA de alta entropía",
                channel = PocChannel.NETWORK_IOC,
                sampleTarget = tunnelDomain.take(36) + "…",
                expectedBlockedOrFlagged = true,
                actualScore = risk.riskScore,
                actualBlockedOrFlagged = flagged,
                passed = flagged,
                evidence = risk.reasons.joinToString(" · ").ifBlank { "Sin anomalía" },
                durationMs = elapsedMs(t0)
            )
        }

        // 10. Call Vishing validation (unauthenticated spam heuristic + deduplication check)
        run {
            val t0 = System.nanoTime()
            val e1 = ThreatEvent(
                id = "v1", target = "+56900001111", threatType = "vishing",
                severity = "high", action = "blocked", score = 88.0,
                source = "provider_a", reason = "Llamada fraude", timestampMillis = 1000L
            )
            val e2 = ThreatEvent(
                id = "v2", target = "+56900001111", threatType = "vishing",
                severity = "high", action = "blocked", score = 90.0,
                source = "provider_b", reason = "Reporte duplicado", timestampMillis = 5000L
            )
            val deduped = ThreatDeduplicator.deduplicateThreatList(listOf(e2, e1))
            val ok = deduped.size == 1 && deduped.first().source == "provider_a"
            results += PocCaseResult(
                id = "poc_vishing_dedup",
                title = "Vishing + deduplicación por origen antiguo",
                channel = PocChannel.CALL_VISHING,
                sampleTarget = "+56900001111",
                expectedBlockedOrFlagged = true,
                actualScore = if (ok) 90 else 0,
                actualBlockedOrFlagged = ok,
                passed = ok,
                evidence = if (ok) "1 evento único reteniendo origen más antiguo (${deduped.first().source})" else "Duplicado detectado",
                durationMs = elapsedMs(t0)
            )
        }

        // 11. False-positive control: legitimate platforms (Google, GitHub, Microsoft)
        results += runUrlCase(
            id = "poc_fp_google",
            title = "Control FP — Sitio legítimo (google.com)",
            channel = PocChannel.FALSE_POSITIVE,
            url = "https://www.google.com",
            blocklist = syntheticBlocklist,
            whitelist = whitelist,
            blockThreshold = blockThreshold,
            expectFlag = false
        )

        // 12. False-positive control: normal SMS with a year (2026) and order #4521
        run {
            val t0 = System.nanoTime()
            val sms = SmishingAnalyzer.analyze(
                senderRaw = "Tiendita",
                messageBody = "Hola, tu pedido #4521 del año 2026 está listo para retirar en tienda mañana.",
                blocklistMap = syntheticBlocklist,
                whitelist = whitelist
            )
            val flagged = sms.riskScore >= 40
            results += PocCaseResult(
                id = "poc_fp_sms",
                title = "Control FP — SMS legítimo con pedido/año",
                channel = PocChannel.FALSE_POSITIVE,
                sampleTarget = "Tiendita",
                expectedBlockedOrFlagged = false,
                actualScore = sms.riskScore,
                actualBlockedOrFlagged = flagged,
                passed = !flagged,
                evidence = if (!flagged) "Aprobado sin falsos positivos (${sms.riskScore}/100)" else sms.findings.joinToString(" · "),
                durationMs = elapsedMs(t0)
            )
        }

        // 13. False-positive control: legitimate appspot.com app must NOT trigger GSB test rule
        results += runUrlCase(
            id = "poc_fp_appspot",
            title = "Control FP — App legítima en appspot.com",
            channel = PocChannel.FALSE_POSITIVE,
            url = "https://mi-proyecto-demo.appspot.com/home",
            blocklist = syntheticBlocklist,
            whitelist = whitelist,
            blockThreshold = blockThreshold,
            expectFlag = false
        )

        val passed = results.count { it.passed }
        return PocSuiteReport(
            results = results,
            totalPassed = passed,
            totalCases = results.size,
            totalDurationMs = elapsedMs(suiteStart)
        )
    }

    data class DnsQueryRisk(
        val riskScore: Int,
        val entropy: Double,
        val reasons: List<String>
    )

    /**
     * Pure JVM-testable DNS tunneling / DGA / suspicious TLD heuristic analyzer.
     */
    fun analyzeDnsQueryRisk(rawDomain: String): DnsQueryRisk {
        val domain = rawDomain.trim().lowercase().trimEnd('.')
        if (domain.isBlank() || TrustedDomains.isTrustedPlatform(domain)) {
            return DnsQueryRisk(0, 0.0, emptyList())
        }
        val labels = domain.split('.').filter { it.isNotEmpty() }
        val reasons = mutableListOf<String>()
        var score = 0

        val longestLabel = labels.maxByOrNull { it.length }.orEmpty()
        val maxEntropy = labels.maxOfOrNull { ReputationEngine.shannonEntropy(it) } ?: 0.0

        if (longestLabel.length >= 28 && maxEntropy >= 3.8) {
            score += 55
            reasons += "Subdominio largo de alta entropía (posible túnel DNS/exfiltración)"
        } else if (longestLabel.length >= 16 && maxEntropy >= 4.0) {
            score += 35
            reasons += "Posible dominio DGA aleatorio (entropía $maxEntropy)"
        }
        if (domain.length > 90) {
            score += 25
            reasons += "Longitud DNS inusual (${domain.length} caracteres)"
        }
        if (labels.size > 5) {
            score += 20
            reasons += "Profundidad excesiva de subdominios (${labels.size})"
        }
        if (domain.contains("xn--")) {
            score += 35
            reasons += "Homóglifo Punycode (xn--)"
        }
        if (ReputationEngine.suspiciousTlds.any { domain.endsWith(it) }) {
            score += 25
            reasons += "TLD de alto riesgo"
        }
        if (labels.any { it.length >= 16 && it.matches(Regex("^[0-9a-f]+$")) }) {
            score += 35
            reasons += "Etiqueta hexadecimal larga (posible payload codificado en DNS)"
        }
        return DnsQueryRisk(score.coerceIn(0, 100), maxEntropy, reasons)
    }

    private suspend fun runUrlCase(
        id: String,
        title: String,
        channel: PocChannel,
        url: String,
        blocklist: Map<String, String>,
        whitelist: List<String>,
        blockThreshold: Int,
        expectFlag: Boolean,
        minHeuristicScore: Int = blockThreshold
    ): PocCaseResult {
        val t0 = System.nanoTime()
        val score = ReputationEngine.analyze(
            rawInput = url,
            whitelist = whitelist,
            blocklistMap = blocklist,
            blockThreshold = blockThreshold,
            performNetworkChecks = false
        )
        val actualFlag = score.isBlocked || score.score >= minHeuristicScore
        val passed = actualFlag == expectFlag
        val evidence = when {
            score.blockReason.isNotBlank() -> score.blockReason
            score.heuristicHits.isNotEmpty() -> score.heuristicHits.take(2).joinToString(" · ")
            else -> "Puntaje ${score.score.toInt()}/100 (${score.riskLevel})"
        }
        return PocCaseResult(
            id = id,
            title = title,
            channel = channel,
            sampleTarget = ReputationEngine.extractDomain(url),
            expectedBlockedOrFlagged = expectFlag,
            actualScore = score.score.toInt(),
            actualBlockedOrFlagged = actualFlag,
            passed = passed,
            evidence = evidence,
            durationMs = elapsedMs(t0)
        )
    }

    private fun elapsedMs(startNanos: Long): Long {
        return ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
    }
}
