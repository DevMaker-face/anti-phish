package com.example

import com.example.data.autonomous.UrlUnshortener
import com.example.data.engine.ReputationEngine
import com.example.data.engine.SmishingAnalyzer
import com.example.data.engine.ThreatDeduplicator
import com.example.data.model.ThreatEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreatDeduplicationAndEfficiencyTest {

    @Test
    fun targetNormalizationHandlesUrlsDomainsPhonesAndCves() {
        // Domains and URLs
        assertEquals(
            "fake-paypal-verify.xyz",
            ThreatDeduplicator.normalizeTargetKey("https://fake-paypal-verify.xyz/login?token=abc")
        )
        assertEquals(
            "fake-paypal-verify.xyz",
            ThreatDeduplicator.normalizeTargetKey("http://www.fake-paypal-verify.xyz:8080/checkout")
        )
        assertEquals(
            "fake-paypal-verify.xyz",
            ThreatDeduplicator.normalizeTargetKey("fake-paypal-verify.xyz")
        )

        // Phones in various international/local formats
        assertEquals(
            "+34612345678",
            ThreatDeduplicator.normalizeTargetKey("+34 612 34 56 78", "vishing_call")
        )
        assertEquals(
            "+34612345678",
            ThreatDeduplicator.normalizeTargetKey("0034612345678", "smishing_sms")
        )
        assertEquals(
            "+34612345678",
            ThreatDeduplicator.normalizeTargetKey("612345678", "tel_click")
        )

        // CVE vulnerability keys
        assertEquals(
            "CVE-2024-38077",
            ThreatDeduplicator.normalizeTargetKey("cve-2024-38077")
        )
        assertEquals(
            "CVE-2024-38077",
            ThreatDeduplicator.normalizeTargetKey("CVE-2024-38077")
        )
    }

    @Test
    fun mergeTwoEventsStrictlyPreservesOldestTimestampAndEarliestProvider() {
        val eventFromProviderA = ThreatEvent(
            id = "event-a",
            timestampMillis = 1000L,
            target = "phishing-bank.top",
            threatType = "blocklist:cert_pl",
            severity = "high",
            action = "warned",
            score = 75.0,
            source = "CERT Polska",
            reason = "Aparición inicial en feed CERT PL"
        )

        val eventFromProviderB = ThreatEvent(
            id = "event-b",
            timestampMillis = 2000L,
            target = "https://phishing-bank.top/login",
            threatType = "blocklist:hagezi_tif",
            severity = "critical",
            action = "blocked",
            score = 95.0,
            source = "HaGeZi TIF Mini",
            reason = "Bloqueado por feed HaGeZi"
        )

        val merged = ThreatDeduplicator.mergeTwoEvents(eventFromProviderA, eventFromProviderB)

        // Must keep oldest timestamp (1000L, NOT 2000L)
        assertEquals(1000L, merged.timestampMillis)
        // Must keep earliest announcing provider (CERT Polska)
        assertEquals("CERT Polska", merged.source)
        // Must elevate to highest severity (critical)
        assertEquals("critical", merged.severity)
        // Must escalate to strictest action (blocked)
        assertEquals("blocked", merged.action)
        // Must retain max threat score (95.0)
        assertEquals(95.0, merged.score, 0.001)

        // Reverse test: incoming is older than existing
        val eventEarlier = ThreatEvent(
            id = "event-earlier",
            timestampMillis = 500L,
            target = "phishing-bank.top",
            threatType = "blocklist:urlhaus",
            severity = "medium",
            action = "warned",
            score = 60.0,
            source = "URLhaus",
            reason = "Reporte histórico previo"
        )
        val mergedEarlier = ThreatDeduplicator.mergeTwoEvents(merged, eventEarlier)
        assertEquals(500L, mergedEarlier.timestampMillis)
        assertEquals("URLhaus", mergedEarlier.source)
        assertEquals("critical", mergedEarlier.severity)
        assertEquals("blocked", mergedEarlier.action)
    }

    @Test
    fun mergeSingleEventDeduplicatesInPlaceWithoutDuplicateEntries() {
        val initialList = listOf(
            ThreatEvent(
                id = "id-1",
                timestampMillis = 1000L,
                target = "scam-delivery.click",
                threatType = "link_guard",
                severity = "medium",
                action = "warned",
                score = 50.0,
                source = "Escudo de Clics",
                reason = "Alerta inicial"
            )
        )

        val duplicateIncoming = ThreatEvent(
            id = "id-2",
            timestampMillis = 3000L,
            target = "https://scam-delivery.click/paquete",
            threatType = "blocklist:cert_pl",
            severity = "high",
            action = "blocked",
            score = 85.0,
            source = "CERT Polska",
            reason = "Confirmado por CERT Polska"
        )

        val (updatedList, isNewUniqueThreat) = ThreatDeduplicator.mergeSingleEvent(initialList, duplicateIncoming)

        // Must not be flagged as a new unique threat
        assertFalse(isNewUniqueThreat)
        // List length must remain exactly 1
        assertEquals(1, updatedList.size)
        // Preserves oldest discovery timestamp
        assertEquals(1000L, updatedList[0].timestampMillis)
        // Earliest source preserved
        assertEquals("Escudo de Clics", updatedList[0].source)
        // Strictest action and higher score elevated
        assertEquals("blocked", updatedList[0].action)
        assertEquals(85.0, updatedList[0].score, 0.001)
    }

    @Test
    fun deduplicateThreatListMergesBatchesCorrectly() {
        val rawBatch = listOf(
            ThreatEvent("1", 2000L, "bad.xyz", "blocklist", "high", "blocked", 80.0, "Provider B", ""),
            ThreatEvent("2", 1000L, "https://bad.xyz/test", "blocklist", "medium", "warned", 60.0, "Provider A", ""),
            ThreatEvent("3", 1500L, "+34 600 000 000", "vishing", "high", "blocked", 70.0, "Community", ""),
            ThreatEvent("4", 1200L, "+34600000000", "vishing", "critical", "blocked", 90.0, "FTC", ""),
            ThreatEvent("5", 3000L, "safe.com", "scan", "clean", "allowed", 0.0, "Local", "")
        )

        val deduplicated = ThreatDeduplicator.deduplicateThreatList(rawBatch)
        // 5 raw entries must be reduced to 3 unique targets (bad.xyz, +34600000000, safe.com)
        assertEquals(3, deduplicated.size)

        val badXyz = deduplicated.firstOrNull { it.target.contains("bad.xyz") }
        assertNotNull(badXyz)
        assertEquals(1000L, badXyz?.timestampMillis)
        assertEquals("Provider A", badXyz?.source)
        assertEquals("high", badXyz?.severity)
        assertEquals("blocked", badXyz?.action)
        assertEquals(80.0, badXyz?.score ?: 0.0, 0.001)

        val phone = deduplicated.firstOrNull { it.target.contains("600000000") }
        assertNotNull(phone)
        assertEquals(1200L, phone?.timestampMillis)
        assertEquals("FTC", phone?.source)
        assertEquals("critical", phone?.severity)
    }

    @Test
    fun proactiveOpenRedirectExtractionUnwrapsEmbeddedTargets() {
        val googleRedirect = "https://www.google.com/url?q=https%3A%2F%2Fphishing-scam-site.xyz%2Flogin&sa=D"
        val extracted = UrlUnshortener.extractEmbeddedRedirectUrl(googleRedirect)
        assertEquals("https://phishing-scam-site.xyz/login", extracted)

        val customRedirect = "https://safe-portal.com/auth/login?redirect=https://banco-falso.top/sepa"
        val extractedCustom = UrlUnshortener.extractEmbeddedRedirectUrl(customRedirect)
        assertEquals("https://banco-falso.top/sepa", extractedCustom)

        // Internal query params pointing to the same domain should NOT be flagged as external redirects
        val sameDomain = "https://bank.com/search?q=https://bank.com/help"
        val extractedSame = UrlUnshortener.extractEmbeddedRedirectUrl(sameDomain)
        assertEquals(null, extractedSame)
    }

    @Test
    fun proactiveObfuscatedIpDecodingUnmasksDecimalAndHexHosts() {
        // Decimal dword IP: 2130706433 -> 127.0.0.1
        assertEquals("127.0.0.1", UrlUnshortener.decodeObfuscatedIpHost("2130706433"))
        assertEquals("127.0.0.1", ReputationEngine.decodeObfuscatedIp("2130706433"))

        // Hex single dword: 0x7f000001 -> 127.0.0.1
        assertEquals("127.0.0.1", UrlUnshortener.decodeObfuscatedIpHost("0x7f000001"))
        assertEquals("127.0.0.1", ReputationEngine.decodeObfuscatedIp("0x7f000001"))

        // Dotted hex parts: 0x7f.0.0.1
        assertEquals("127.0.0.1", UrlUnshortener.decodeObfuscatedIpHost("0x7f.0.0.1"))

        // Normal domain should return null (not an obfuscated IP)
        assertEquals(null, UrlUnshortener.decodeObfuscatedIpHost("google.com"))
        assertEquals(null, ReputationEngine.decodeObfuscatedIp("google.com"))
    }

    @Test
    fun proactiveHeuristicsCatchDangerousPayloadsAndEntitySpoofing() {
        // Dangerous Android APK dropper payload in URL path
        val apkHits = ReputationEngine.checkHeuristics("update-system.xyz", "https://update-system.xyz/bank_update.apk")
        assertTrue(apkHits.any { it.contains(".apk") })

        // Spanish tax/banking lure on untrusted domain
        val haciendaHits = ReputationEngine.checkHeuristics("hacienda-devolucion-2024.top")
        assertTrue(haciendaHits.any { it.contains("hacienda") })

        // Tunnel proxy abuse with credential lure
        val ngrokHits = ReputationEngine.checkHeuristics("bbva-seguridad.ngrok-free.app")
        assertTrue(ngrokHits.any { it.contains("ngrok") })
    }

    @Test
    fun multiProviderDeduplicationStrictlyRetainsOldestRegardlessOfArrivalOrder() {
        val provA = ThreatEvent(
            id = "event-a",
            timestampMillis = 1000L,
            target = "phishing-banco.xyz",
            threatType = "blocklist:cert_pl",
            severity = "high",
            action = "warned",
            score = 70.0,
            source = "Proveedor A (CERT Polska)",
            reason = "Detección temprana"
        )

        val provB = ThreatEvent(
            id = "event-b",
            timestampMillis = 2000L,
            target = "https://phishing-banco.xyz/login.php",
            threatType = "blocklist:urlhaus",
            severity = "critical",
            action = "blocked",
            score = 90.0,
            source = "Proveedor B (URLhaus)",
            reason = "Detección posterior"
        )

        // Case 1: Provider A arrives first, then Provider B arrives
        val (list1, isNew1) = ThreatDeduplicator.mergeSingleEvent(listOf(provA), provB)
        assertFalse("Second provider must not create a duplicate", isNew1)
        assertEquals(1, list1.size)
        assertEquals(1000L, list1[0].timestampMillis)
        assertEquals("Proveedor A (CERT Polska)", list1[0].source)
        assertEquals("critical", list1[0].severity)
        assertEquals("blocked", list1[0].action)
        assertEquals(90.0, list1[0].score, 0.001)

        // Case 2: Provider B arrives first, then Provider A (older) arrives
        val (list2, isNew2) = ThreatDeduplicator.mergeSingleEvent(listOf(provB), provA)
        assertFalse("Older provider must merge into existing entry without duplicating", isNew2)
        assertEquals(1, list2.size)
        // Must update timestamp to the older one (1000L)
        assertEquals(1000L, list2[0].timestampMillis)
        // Must attribute to the earliest source (Proveedor A)
        assertEquals("Proveedor A (CERT Polska)", list2[0].source)
        assertEquals("critical", list2[0].severity)
        assertEquals("blocked", list2[0].action)
        assertEquals(90.0, list2[0].score, 0.001)
    }
}
