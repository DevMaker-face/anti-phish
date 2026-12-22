package com.example

import com.example.data.repository.MiniSwgNetworkClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreatFeedParserTest {

    @Test
    fun defaultFeedsReplaceBrokenLegacyEndpointsAndAddAntiScamSources() {
        val byName = MiniSwgNetworkClient.defaultFeeds.associateBy { it.name }

        val phishingDb = byName["phishing_database"]
        assertNotNull(phishingDb)
        assertEquals("https://phish.co.za/latest/phishing-domains-ACTIVE.txt", phishingDb?.url)
        assertFalse(phishingDb?.url.orEmpty().contains("mitchellkrogza"))
        assertTrue(MiniSwgNetworkClient.fallbackUrls["phishing_database"].orEmpty().isNotEmpty())

        val urlhaus = byName["urlhaus_public"]
        assertNotNull(urlhaus)
        assertEquals(
            "https://malware-filter.gitlab.io/malware-filter/urlhaus-filter-domains-online.txt",
            urlhaus?.url
        )
        assertFalse(urlhaus?.url.orEmpty().contains("urlhaus.abuse.ch/downloads/text_online"))
        assertTrue(MiniSwgNetworkClient.fallbackUrls["urlhaus_public"].orEmpty().isNotEmpty())

        val requiredNewFeeds = listOf(
            "cert_pl",
            "hagezi_tif",
            "hagezi_fake",
            "blocklist_scam",
            "blocklist_fraud",
            "blocklist_phishing",
            "blocklist_ransomware",
            "spam404"
        )
        requiredNewFeeds.forEach { name ->
            assertNotNull("Expected feed $name to exist", byName[name])
        }
    }

    @Test
    fun parseFeedLineHandlesCommentsHostsUrlsAdblockAndProtectedDomains() {
        // Comments & headers
        assertNull(MiniSwgNetworkClient.parseFeedLine("# comment line", false))
        assertNull(MiniSwgNetworkClient.parseFeedLine("! Title: URLhaus Online", false))
        assertNull(MiniSwgNetworkClient.parseFeedLine("[Adblock Plus 2.0]", false))
        assertNull(MiniSwgNetworkClient.parseFeedLine("   ", false))

        // Hosts syntax & localhost boilerplate
        assertNull(MiniSwgNetworkClient.parseFeedLine("0.0.0.0 localhost", false))
        assertNull(MiniSwgNetworkClient.parseFeedLine("127.0.0.1 localhost.localdomain", false))
        assertEquals("estafa-bancaria-x.xyz", MiniSwgNetworkClient.parseFeedLine("0.0.0.0 estafa-bancaria-x.xyz", false))
        assertEquals("scam-shop-test.top", MiniSwgNetworkClient.parseFeedLine("127.0.0.1 scam-shop-test.top # note", false))

        // Plain domain, URL & AdBlock domain syntax
        assertEquals("phish-login-demo.click", MiniSwgNetworkClient.parseFeedLine("phish-login-demo.click", false))
        assertEquals("bad-dropper.icu", MiniSwgNetworkClient.parseFeedLine("https://bad-dropper.icu/payload.exe", true))
        assertEquals("fake-invoice.top", MiniSwgNetworkClient.parseFeedLine("||fake-invoice.top^", false))
        assertNull(MiniSwgNetworkClient.parseFeedLine("||*.example.xyz^", false))

        // Protect major trusted platforms from blocklist poisoning
        assertNull(MiniSwgNetworkClient.parseFeedLine("google.com", false))
        assertNull(MiniSwgNetworkClient.parseFeedLine("0.0.0.0 paypal.com", false))

        // Exclude raw IPs from URL/domain-only feeds
        assertNull(MiniSwgNetworkClient.parseFeedLine("http://198.51.100.25/malware.bin", true))
        assertEquals("198.51.100.25", MiniSwgNetworkClient.parseFeedLine("198.51.100.25", false))
    }
}
