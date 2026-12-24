package com.example

import com.example.data.ai.AiActionType
import com.example.data.ai.AiThreatJsonParser
import com.example.data.autonomous.NetworkSecurityTelemetryCollector
import com.example.data.engine.EmailSpoofingAnalyzer
import com.example.data.engine.ReputationEngine
import com.example.data.engine.SecurityPocTestSites
import com.example.data.engine.SmishingAnalyzer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityPocValidationTest {

    @Test
    fun fullPocValidationSuite_passesAll13Vectors() = runBlocking {
        val report = SecurityPocTestSites.runFullValidationSuite()
        val failures = report.results.filterNot { it.passed }
            .joinToString("\n") { "${it.id}: expected=${it.expectedBlockedOrFlagged}, actual=${it.actualBlockedOrFlagged} (score=${it.actualScore}) evidence=${it.evidence}" }
        assertTrue("Expected all PoC vectors to pass, failures:\n$failures", failures.isEmpty())
        assertEquals(13, report.totalCases)
        assertEquals(13, report.totalPassed)
        assertEquals(100, report.passRatePercent)
    }

    @Test
    fun officialTestTriggers_matchExactPathsOnly() {
        assertTrue(SecurityPocTestSites.matchOfficialTestTrigger("https://testsafebrowsing.appspot.com/s/phishing.html") != null)
        assertTrue(SecurityPocTestSites.matchOfficialTestTrigger("https://testsafebrowsing.appspot.com/s/malware.html") != null)
        assertTrue(SecurityPocTestSites.matchOfficialTestTrigger("https://www.amtso.org/check-android-phishing-page/") != null)
        assertTrue(SecurityPocTestSites.matchOfficialTestTrigger("https://www.amtso.org/check-desktop-phishing-page/") != null)

        // Legitimate appspot.com & amtso.org pages must NOT trigger
        assertTrue(SecurityPocTestSites.matchOfficialTestTrigger("https://mi-app.appspot.com/index.html") == null)
        assertTrue(SecurityPocTestSites.matchOfficialTestTrigger("https://www.amtso.org/about/") == null)
    }

    @Test
    fun emailSpoofing_detectsSubdomainPunycodeBugFix() = runBlocking {
        val res = EmailSpoofingAnalyzer.analyze(
            rawHeadersOrText = "From: <soporte@correo-ejemplo.com>",
            bodyText = "Revisa tu factura en https://portal.xn--bnco-qna.top/login",
            performNetworkChecks = false
        )
        assertTrue("Subdomain punycode URL in email must be flagged", res.findings.any { it.contains("enlace", ignoreCase = true) })
        assertTrue("Risk score should increase significantly, got ${res.riskScore}", res.riskScore >= 22)
    }

    @Test
    fun smishingAnalyzer_matchesParentDomainInBlocklist() {
        val blocklist = mapOf("phish-banco.example" to "urlhaus_public")
        val sms = SmishingAnalyzer.analyze(
            senderRaw = "+56912345678",
            messageBody = "Verifica tu acceso en https://login.phish-banco.example/auth",
            blocklistMap = blocklist
        )
        assertTrue("Parent domain match should flag subdomain", sms.flaggedDomains.isNotEmpty())
        assertTrue("Score should be >= 50, got ${sms.riskScore}", sms.riskScore >= 50)
    }

    @Test
    fun reputationEngine_flagsObfuscatedIpAndHttpCredentialDropper() {
        val hits = ReputationEngine.checkHeuristics(
            domain = "0x7f000001",
            url = "http://banco-login.ngrok-free.app/login/seguridad.apk"
        )
        assertTrue(hits.any { it.contains("IP ofuscada", ignoreCase = true) })
        assertTrue(hits.any { it.contains(".apk", ignoreCase = true) })
        assertTrue(hits.any { it.contains("HTTP sin cifrar", ignoreCase = true) })
    }

    @Test
    fun dnsTunnelingAnalyzer_detectsHighEntropyAndAllowsNormalDomains() {
        val tunnel = SecurityPocTestSites.analyzeDnsQueryRisk(
            "4a7f9c2e1b8d3f6a0c5e2b9d7a4f1c8e.exfil.top"
        )
        assertTrue("Tunnel/DGA should score >= 50, got ${tunnel.riskScore}", tunnel.riskScore >= 50)
        assertTrue(tunnel.reasons.isNotEmpty())

        val safe = SecurityPocTestSites.analyzeDnsQueryRisk("www.google.com")
        assertEquals(0, safe.riskScore)
        assertTrue(safe.reasons.isEmpty())
    }

    @Test
    fun procNetParser_detectsListeningAndSuspiciousRemotePorts() {
        val sampleProc = """
              sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode
               0: 00000000:15B3 00000000:0000 0A 00000000:00000000 00:00000000 00000000 2000 0 1234
               1: 0A00020F:9C40 01020304:115C 01 00000000:00000000 00:00000000 10050 0 5678
               2: 0100007F:8000 0100007F:1F90 01 00000000:00000000 00:00000000 10050 0 9012
        """.trimIndent()
        val parsed = NetworkSecurityTelemetryCollector.parseProcNetEndpoints(sampleProc)
        assertFalse(parsed.restrictedByOs)
        assertEquals(3, parsed.totalSockets)
        assertEquals(1, parsed.externalEstablishedCount) // loopback excluded
        assertTrue("Port 5555 (0x15B3) listening should be recorded", 5555 in parsed.listeningLocalPorts)
        assertTrue("Port 4444 (0x115C) remote should be flagged", 4444 in parsed.suspiciousRemotePorts)
    }

    @Test
    fun parseCompromiseAudit_parsesAxesFindingsAndActions() {
        val json = """
            {
              "compromiseScore": 72,
              "compromiseLevel": "HIGH",
              "headline": "Proxy HTTP activo y consultas DNS sospechosas",
              "networkVerdict": "Se detectaron señales compatibles con intercepción local.",
              "exposureAxes": [
                {"key": "dns", "label": "DNS", "score": 68},
                {"key": "ports", "label": "Puertos", "score": 55},
                {"key": "proxy", "label": "Proxy", "score": 90},
                {"key": "tunnel", "label": "Túnel/C2", "score": 60},
                {"key": "comms", "label": "Comms", "score": 30}
              ],
              "findings": [
                {
                  "category": "PROXY",
                  "severity": "HIGH",
                  "title": "Proxy MITM configurado",
                  "evidence": "127.0.0.1:8888",
                  "mitigation": "Desactivar proxy en la red Wi-Fi"
                }
              ],
              "recommendedActions": [
                {
                  "type": "TOGGLE_TLS_STRICT",
                  "title": "Activar TLS estricto",
                  "description": "Bloquea certificados autofirmados",
                  "impactLabel": "ALTO",
                  "enableValue": true
                }
              ]
            }
        """.trimIndent()
        val audit = AiThreatJsonParser.parseCompromiseAudit(json, "gemini-4-hydrogen")
        assertEquals(72, audit.compromiseScore)
        assertEquals("HIGH", audit.compromiseLevel)
        assertEquals(5, audit.exposureAxes.size)
        assertEquals(1, audit.findings.size)
        assertEquals("PROXY", audit.findings[0].category)
        assertEquals(1, audit.recommendedActions.size)
        assertEquals(AiActionType.TOGGLE_TLS_STRICT, audit.recommendedActions[0].type)
    }
}
