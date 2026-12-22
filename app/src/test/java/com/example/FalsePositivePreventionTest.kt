package com.example

import com.example.data.autonomous.AutonomousThreatCache
import com.example.data.engine.EmailSpoofingAnalyzer
import com.example.data.engine.OpaPolicyEngine
import com.example.data.engine.ReputationEngine
import com.example.data.engine.SmishingAnalyzer
import com.example.data.engine.TrustedDomains
import com.example.data.model.ContentInfo
import com.example.data.model.SslInfo
import com.example.data.model.WhoisInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FalsePositivePreventionTest {

    @Test
    fun trusted_and_shared_hosts_are_never_poisoned_or_wildcard_blocked() {
        assertTrue(TrustedDomains.isProtectedFromDomainBlocklist("drive.google.com"))
        assertTrue(TrustedDomains.isProtectedFromDomainBlocklist("github.com"))
        assertTrue(TrustedDomains.isProtectedFromDomainBlocklist("cdn.discordapp.com"))
        assertTrue(TrustedDomains.isProtectedFromDomainBlocklist("s3.amazonaws.com"))
        assertTrue(TrustedDomains.isProtectedFromDomainBlocklist("netlify.app"))
        assertTrue(TrustedDomains.isWildcardProtectedParent("firebaseapp.com"))
        // Tenant subdomain on a shared host can still be evaluated independently
        assertFalse(TrustedDomains.isProtectedFromDomainBlocklist("evil-paypal-login.netlify.app"))
    }

    @Test
    fun multilevel_cctld_domains_do_not_trigger_brand_or_entropy_false_positives() {
        assertEquals("google.com.mx", TrustedDomains.extractRegistrableDomain("accounts.google.com.mx"))
        assertEquals("amazon.co.uk", TrustedDomains.extractRegistrableDomain("smile.amazon.co.uk"))
        assertNull(AutonomousThreatCache.checkZeroDayPhishingDomain("accounts.google.com.mx"))
        assertNull(AutonomousThreatCache.checkZeroDayPhishingDomain("www.openbank.es"))
        assertNull(AutonomousThreatCache.checkZeroDayPhishingDomain("laws.com"))
        assertEquals(emptyList<String>(), ReputationEngine.checkHeuristics("accounts.google.com.mx"))
        assertEquals(emptyList<String>(), ReputationEngine.checkHeuristics("laws.com"))
        assertEquals(emptyList<String>(), ReputationEngine.checkHeuristics("administracion.empresa.es"))
    }

    @Test
    fun legitimate_zero_day_phishing_still_triggers() {
        assertNotNull(AutonomousThreatCache.checkZeroDayPhishingDomain("paypal-secure-verify.xyz"))
        assertNotNull(AutonomousThreatCache.checkZeroDayPhishingDomain("bbva.login-seguridad.evil.co.uk"))
        assertNotNull(AutonomousThreatCache.checkZeroDayPhishingDomain("xn--paypal-secure-0qa.com"))
        assertTrue(ReputationEngine.analyzeDomainLocalOnly("https://xn--paypa-9qa.com") >= 45.0)
    }

    @Test
    fun modern_react_website_html_with_oauth_badges_is_not_denied() {
        val modernHtml = """
            <html>
              <head><title>Mi Tienda Local - Inicio</title></head>
              <body>
                <h1>Bienvenido a Mi Tienda</h1>
                <script>
                  const data = btoa("hello");
                  navigator.sendBeacon("/metrics", data);
                  if (false) { window.open("https://example.com"); }
                </script>
                <footer>
                  <a href="https://facebook.com/mitienda">Facebook</a>
                  <a href="https://instagram.com/mitienda">Instagram</a>
                  <button>Sign in with Google</button>
                  <button>Pay with PayPal</button>
                </footer>
              </body>
            </html>
        """.trimIndent()

        val content = ReputationEngine.analyzeHtmlContent(modernHtml)
        assertTrue("Footer social badges should not pollute brandKeywords", content.brandKeywords.isEmpty())
        assertTrue("Benign browser APIs should not be flagged as suspicious JS", content.suspiciousPatterns.isEmpty())

        val policy = OpaPolicyEngine.evaluate(
            domain = "mitiendalocal.es",
            reputationScore = 12.0,
            riskLevel = "clean",
            blocklistSource = null,
            sslInfo = SslInfo(valid = true, daysUntilExpiry = 60, isLetsEncrypt = true),
            whoisInfo = WhoisInfo(domainAgeDays = 20),
            contentInfo = content
        )
        assertEquals("allow", policy.action)
    }

    @Test
    fun actual_phishing_title_impersonation_still_triggers_high_risk() {
        val phishHtml = """
            <html>
              <head><title>PayPal Security Verification</title></head>
              <body>
                <h1>PayPal Account Locked</h1>
                <form action="/verify"><input type="password" name="pw"/></form>
                <script>eval(atob("YWxlcnQoMSk="));</script>
              </body>
            </html>
        """.trimIndent()

        val content = ReputationEngine.analyzeHtmlContent(phishHtml)
        assertTrue(content.brandKeywords.contains("paypal"))
        assertTrue(content.suspiciousPatterns.contains("eval(atob("))

        val policy = OpaPolicyEngine.evaluate(
            domain = "paypal-verificacion-segura.xyz",
            reputationScore = 72.0,
            riskLevel = "high",
            blocklistSource = null,
            sslInfo = SslInfo(valid = true, daysUntilExpiry = 80),
            whoisInfo = WhoisInfo(domainAgeDays = 3),
            contentInfo = content
        )
        assertEquals("deny", policy.action)
    }

    @Test
    fun smishing_analyzer_ignores_years_order_ids_and_normal_chats() {
        val cleanChat = SmishingAnalyzer.analyze(
            senderRaw = "Juan",
            messageBody = "Hola, te paso el documento de 2026 en https://drive.google.com/file/d/abc y nos vemos por WhatsApp"
        )
        assertTrue("Expected low/clean score for normal chat, got ${cleanChat.riskScore}", cleanChat.riskScore < 20)

        val cleanOrder = SmishingAnalyzer.analyze(
            senderRaw = "Amazon",
            messageBody = "Tu codigo de pedido #202612 está confirmado en https://amazon.es/orders"
        )
        assertTrue("Expected clean score for trusted order SMS, got ${cleanOrder.riskScore}", cleanOrder.riskScore < 20)

        val realSmish = SmishingAnalyzer.analyze(
            senderRaw = "C0rreos",
            messageBody = "URGENTE: Su paquete retenido en aduanas requiere pago hoy mismo. Codigo 482910 en http://correos-pago.xyz/verify"
        )
        assertTrue("Expected critical/high score for real smishing, got ${realSmish.riskScore}", realSmish.riskScore >= 75)
    }

    @Test
    fun email_spoofing_ignores_substrings_like_startups_and_esp_newsletters() = runBlocking {
        val newsletter = EmailSpoofingAnalyzer.analyze(
            rawHeadersOrText = """
                From: "Startups Weekly" <news@startupsweekly.com>
                Return-Path: <bounce@sendgrid.net>
                Authentication-Results: spf=pass dkim=pass dmarc=pass
            """.trimIndent(),
            bodyText = "Action required: read our 2026 report on First Repairs and cloud groups.",
            performNetworkChecks = false
        )
        assertNull("Should not spoof 'ups' from 'Startups'", newsletter.spoofedBrand)
        assertFalse(newsletter.headerMismatch)
        assertTrue("Expected clean/low score for newsletter, got ${newsletter.riskScore}", newsletter.riskScore < 25)

        val realSpoof = EmailSpoofingAnalyzer.analyze(
            rawHeadersOrText = """
                From: "PayPal Soporte" <alert@paypa1-verify.xyz>
                Reply-To: <steal@evil-collector.com>
                Authentication-Results: spf=fail dmarc=fail
            """.trimIndent(),
            bodyText = "Urgente: su cuenta suspendida, verifique su identidad ahora.",
            attachmentNames = "factura.html",
            performNetworkChecks = false
        )
        assertEquals("paypal", realSpoof.spoofedBrand)
        assertTrue(realSpoof.headerMismatch)
        assertTrue("Expected critical score for spoofed email, got ${realSpoof.riskScore}", realSpoof.riskScore >= 75)
    }

    @Test
    fun whitelisted_domains_in_reputation_engine_never_block() = runBlocking {
        val result = ReputationEngine.analyze(
            rawInput = "https://github.com/myorg/repo",
            whitelist = emptyList(),
            blocklistMap = mapOf("github.com" to "openphish"),
            performNetworkChecks = false
        )
        assertFalse(result.isBlocked)
        assertTrue(result.score <= 5.0)
        assertEquals("allow", result.policyDecision?.action)
    }
}
