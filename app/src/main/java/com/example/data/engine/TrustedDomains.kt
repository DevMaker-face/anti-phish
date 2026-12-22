package com.example.data.engine

/**
 * Centralized allowlist, shared-hosting registry, and public-suffix helpers used across
 * all Mini-SWG engines (DNS sinkhole, feed ingestion, URL reputation, click guard,
 * email spoofing, and notification scanning) to eliminate false positives.
 */
object TrustedDomains {

    /**
     * Multi-part ccTLDs / public suffixes so registrable-domain extraction doesn't mistake
     * "com.mx" or "co.uk" for the main domain of "accounts.google.com.mx".
     */
    private val multiLevelPublicSuffixes = setOf(
        "com.mx", "gob.mx", "org.mx", "edu.mx", "net.mx",
        "com.ar", "gob.ar", "org.ar", "edu.ar",
        "com.co", "gov.co", "org.co", "edu.co",
        "com.br", "gov.br", "org.br", "edu.br",
        "com.pe", "gob.pe", "org.pe", "edu.pe",
        "com.cl", "gob.cl", "com.ec", "gob.ec",
        "com.uy", "gub.uy", "com.ve", "com.bo", "com.py",
        "com.do", "com.gt", "com.pa", "com.sv", "com.hn", "com.ni", "com.cr",
        "com.es", "gob.es", "org.es", "edu.es",
        "co.uk", "org.uk", "gov.uk", "ac.uk", "net.uk",
        "co.jp", "ne.jp", "or.jp", "ac.jp", "go.jp",
        "com.au", "net.au", "org.au", "edu.au", "gov.au",
        "co.nz", "org.nz", "co.in", "org.in", "gov.in",
        "co.za", "com.tw", "com.hk", "com.sg", "com.tr", "com.pl"
    )

    /**
     * Shared platforms, CDNs, cloud storage, URL shorteners, and multi-tenant hosts.
     * URL-level threat feeds (OpenPhish / URLhaus) frequently contain URLs hosted on these
     * services; converting them to bare domain-level blocks poisons the entire platform.
     */
    val sharedHostingDomains = setOf(
        "drive.google.com", "docs.google.com", "sites.google.com", "forms.gle",
        "storage.googleapis.com", "firebasestorage.googleapis.com",
        "github.com", "raw.githubusercontent.com", "gist.github.com", "github.io",
        "gitlab.com", "gitlab.io", "bitbucket.org",
        "discord.com", "discordapp.com", "cdn.discordapp.com", "media.discordapp.net",
        "s3.amazonaws.com", "amazonaws.com", "cloudfront.net",
        "azurewebsites.net", "blob.core.windows.net",
        "dropbox.com", "dl.dropboxusercontent.com", "onedrive.live.com", "1drv.ms",
        "sharepoint.com", "box.com", "mega.nz", "mediafire.com", "wetransfer.com",
        "bit.ly", "tinyurl.com", "t.co", "cutt.ly", "is.gd", "rb.gy", "goo.gl",
        "ow.ly", "rebrand.ly", "tiny.cc", "lnkd.in", "shorturl.at", "amzn.to", "youtu.be",
        "firebaseapp.com", "web.app", "netlify.app", "vercel.app", "pages.dev",
        "workers.dev", "herokuapp.com", "onrender.com", "railway.app", "fly.dev",
        "blogspot.com", "wordpress.com", "wixsite.com", "weebly.com",
        "notion.site", "canva.com", "trello.com", "slack.com", "linktr.ee"
    )

    /**
     * High-trust first-party platforms, banks, carriers, and security vendors.
     * Subdomains of these apexes inherit trust (e.g., accounts.google.com, mail.yahoo.com).
     * Multi-tenant PaaS suffixes (netlify.app, github.io, firebaseapp.com, etc.) are
     * intentionally NOT in this set so tenant subdomains like evil-login.netlify.app
     * can still be evaluated independently if explicitly listed.
     */
    val trustedPlatformDomains = setOf(
        "google.com", "googleapis.com", "googleusercontent.com", "gstatic.com", "gmail.com",
        "google.es", "google.com.mx", "google.com.ar", "google.com.co", "google.cl",
        "google.com.pe", "google.co.uk", "google.de", "google.fr", "google.it", "google.pt",
        "google.com.br", "google.ca", "android.com", "withgoogle.com",
        "youtube.com", "youtu.be", "ytimg.com", "googlevideo.com",
        "microsoft.com", "microsoftonline.com", "msftauth.net", "msauth.net",
        "office.com", "office365.com", "outlook.com", "live.com", "live.net",
        "azure.com", "windows.com", "windowsupdate.com", "bing.com", "msn.com", "skype.com",
        "apple.com", "icloud.com", "itunes.com", "mzstatic.com", "aaplimg.com",
        "amazon.com", "amazon.es", "amazon.com.mx", "amazon.com.br", "amazon.com.ar",
        "amazon.com.co", "amazon.cl", "amazon.co.uk", "amazon.de", "amazon.fr", "amazon.it",
        "amazon.ca", "amazon.co.jp", "amzn.to", "amzn.com", "media-amazon.com",
        "github.com", "githubusercontent.com", "githubassets.com", "gitlab.com", "bitbucket.org",
        "cloudflare.com", "cloudflare.net", "cloudflare-dns.com", "quad9.net", "dns.google",
        "fastly.net", "akamai.net", "akamaiedge.net", "akadns.net",
        "facebook.com", "fb.com", "meta.com", "instagram.com", "whatsapp.com", "whatsapp.net",
        "linkedin.com", "licdn.com", "x.com", "twitter.com", "twimg.com", "tiktok.com",
        "discord.com", "discordapp.com", "telegram.org", "t.me", "signal.org",
        "netflix.com", "nflxvideo.net", "nflximg.net", "spotify.com", "scdn.co",
        "paypal.com", "paypalobjects.com", "paypal.es", "paypal.com.mx", "stripe.com",
        "dropbox.com", "dropboxusercontent.com", "1drv.ms", "zoom.us", "slack.com",
        "adobe.com", "atlassian.com", "salesforce.com", "okta.com", "auth0.com",
        "wikipedia.org", "wikimedia.org", "reddit.com", "redd.it",
        "mercadolibre.com", "mercadolibre.com.mx", "mercadolibre.com.ar", "mercadolibre.cl",
        "mercadolibre.com.co", "mercadolibre.com.pe", "mercadolivre.com.br",
        "mercadopago.com", "mercadopago.com.mx", "mercadopago.com.ar",
        "mercadopago.cl", "mercadopago.com.co", "mercadopago.com.pe", "mercadopago.com.br",
        "bbva.com", "bbva.es", "bbva.mx", "bbva.pe", "bbva.com.co", "bbva.com.ar",
        "santander.com", "bancosantander.es", "santander.com.mx", "santander.cl",
        "santander.com.ar", "santander.com.br", "santander.co.uk",
        "caixabank.es", "caixabank.com", "openbank.es", "bankinter.com", "sabadell.com",
        "bancsabadell.com", "ing.es", "ing.com", "banamex.com", "citibanamex.com",
        "banorte.com", "hsbc.com", "chase.com", "bankofamerica.com", "wellsfargo.com",
        "citi.com", "citibank.com",
        "correos.es", "correos.com", "dhl.com", "dhl.es", "fedex.com", "ups.com",
        "agenciatributaria.es", "agenciatributaria.gob.es", "aeat.es", "sat.gob.mx", "irs.gov",
        "cisa.gov", "nist.gov", "gob.es", "gob.mx", "gov.uk", "usa.gov",
        "inse-eirl.com"
    )

    val legitimateBrandDomains: Map<String, Set<String>> = mapOf(
        "paypal" to setOf("paypal.com", "paypalobjects.com", "paypal.es", "paypal.com.mx", "paypal.co.uk"),
        "amazon" to setOf(
            "amazon.com", "amazon.es", "amazon.com.mx", "amazon.com.br", "amazon.com.ar",
            "amazon.com.co", "amazon.cl", "amazon.co.uk", "amazon.de", "amazon.fr",
            "amazon.it", "amazon.ca", "amazon.co.jp", "amazonaws.com", "amzn.to", "amzn.com"
        ),
        "microsoft" to setOf("microsoft.com", "microsoftonline.com", "office.com", "office365.com", "azure.com", "live.com", "outlook.com"),
        "apple" to setOf("apple.com", "icloud.com", "itunes.com", "mzstatic.com"),
        "google" to setOf("google.com", "googleapis.com", "googleusercontent.com", "gmail.com", "youtube.com", "gstatic.com", "google.es", "google.com.mx"),
        "facebook" to setOf("facebook.com", "fb.com", "meta.com", "instagram.com", "whatsapp.com"),
        "instagram" to setOf("instagram.com", "facebook.com", "meta.com"),
        "whatsapp" to setOf("whatsapp.com", "whatsapp.net", "whatsapp.biz"),
        "github" to setOf("github.com", "github.io", "githubusercontent.com", "githubassets.com"),
        "gitlab" to setOf("gitlab.com", "gitlab.io"),
        "bitbucket" to setOf("bitbucket.org", "atlassian.com"),
        "atlassian" to setOf("atlassian.com", "atlassian.net", "jira.com", "trello.com"),
        "slack" to setOf("slack.com", "slack-edge.com"),
        "discord" to setOf("discord.com", "discordapp.com", "discord.gg"),
        "telegram" to setOf("telegram.org", "t.me", "telegram.me"),
        "signal" to setOf("signal.org", "whispersystems.org"),
        "protonmail" to setOf("proton.me", "protonmail.com"),
        "outlook" to setOf("outlook.com", "live.com", "microsoft.com", "office.com"),
        "office365" to setOf("office365.com", "office.com", "microsoft.com", "microsoftonline.com"),
        "azure" to setOf("azure.com", "microsoft.com"),
        "aws" to setOf("aws.amazon.com", "amazonaws.com", "amazon.com"),
        "cloudflare" to setOf("cloudflare.com", "cloudflare.net", "cloudflare-dns.com"),
        "netflix" to setOf("netflix.com", "nflxvideo.net", "nflximg.net"),
        "spotify" to setOf("spotify.com", "scdn.co"),
        "binance" to setOf("binance.com", "binance.us"),
        "coinbase" to setOf("coinbase.com"),
        "kraken" to setOf("kraken.com"),
        "metamask" to setOf("metamask.io"),
        "santander" to setOf("santander.com", "bancosantander.es", "santander.com.mx", "santander.cl", "santander.com.ar", "santander.com.br", "santander.co.uk"),
        "bbva" to setOf("bbva.com", "bbva.es", "bbva.mx", "bbva.pe", "bbva.com.co", "bbva.com.ar"),
        "caixabank" to setOf("caixabank.es", "caixabank.com"),
        "correos" to setOf("correos.es", "correos.com"),
        "dhl" to setOf("dhl.com", "dhl.es", "dhl.de"),
        "fedex" to setOf("fedex.com"),
        "ups" to setOf("ups.com"),
        "chase" to setOf("chase.com", "jpmorganchase.com"),
        "wellsfargo" to setOf("wellsfargo.com"),
        "bankofamerica" to setOf("bankofamerica.com"),
        "citi" to setOf("citi.com", "citibank.com", "citibanamex.com"),
        "hsbc" to setOf("hsbc.com", "hsbc.es", "hsbc.com.mx", "hsbc.co.uk"),
        "mercadopago" to setOf("mercadopago.com", "mercadopago.com.mx", "mercadopago.com.ar", "mercadopago.cl", "mercadopago.com.co", "mercadopago.com.pe", "mercadopago.com.br"),
        "mercado pago" to setOf("mercadopago.com", "mercadopago.com.mx", "mercadopago.com.ar", "mercadopago.cl", "mercadopago.com.co", "mercadopago.com.pe", "mercadopago.com.br"),
        "agencia tributaria" to setOf("agenciatributaria.es", "agenciatributaria.gob.es", "aeat.es"),
        "hacienda" to setOf("agenciatributaria.es", "agenciatributaria.gob.es", "gob.es", "sat.gob.mx"),
        "irs" to setOf("irs.gov"),
        "banamex" to setOf("banamex.com", "citibanamex.com"),
        "banorte" to setOf("banorte.com")
    )

    private val countryBrandRegex = Regex(
        """^(?:[a-z0-9-]+\.)*(?:google|amazon|paypal|microsoft|santander|bbva|mercadopago|mercadolibre|dhl)\.(?:com?\.[a-z]{2}|[a-z]{2})$"""
    )

    fun extractRegistrableDomain(domainRaw: String): String {
        val clean = domainRaw.trim().lowercase().trimEnd('.')
        val labels = clean.split('.').filter { it.isNotEmpty() }
        if (labels.size <= 2) return clean
        val lastTwo = "${labels[labels.size - 2]}.${labels[labels.size - 1]}"
        return if (lastTwo in multiLevelPublicSuffixes && labels.size >= 3) {
            labels.takeLast(3).joinToString(".")
        } else {
            lastTwo
        }
    }

    fun getPublicSuffixLabelCount(domain: String): Int {
        val labels = domain.trim().lowercase().trimEnd('.').split('.').filter { it.isNotEmpty() }
        if (labels.size <= 2) return 1
        val lastTwo = "${labels[labels.size - 2]}.${labels[labels.size - 1]}"
        return if (lastTwo in multiLevelPublicSuffixes) 2 else 1
    }

    fun isTrustedPlatform(domainRaw: String, userWhitelist: List<String> = emptyList()): Boolean {
        val domain = domainRaw.trim().lowercase().trimEnd('.')
        if (domain.isBlank()) return false
        if (userWhitelist.any { wl ->
                val clean = wl.trim().lowercase().trimEnd('.')
                clean.isNotEmpty() && (domain == clean || domain.endsWith(".$clean"))
            }
        ) return true
        if (trustedPlatformDomains.any { domain == it || domain.endsWith(".$it") }) return true
        if (!domain.contains("xn--") && countryBrandRegex.matches(domain)) return true
        return false
    }

    /**
     * Returns true if [domainRaw] must never be inserted as a bare domain-level blocklist entry
     * (either a trusted first-party platform or an exact shared hosting/shortener host).
     */
    fun isProtectedFromDomainBlocklist(domainRaw: String): Boolean {
        val domain = domainRaw.trim().lowercase().trimEnd('.')
        if (domain.isBlank()) return true
        if (isTrustedPlatform(domain)) return true
        if (domain in sharedHostingDomains) return true
        return false
    }

    /**
     * Prevents parent-domain wildcard matching from turning a tenant subdomain block
     * (e.g. evil.netlify.app) or URL feed poisoning into a platform-wide DNS block.
     */
    fun isWildcardProtectedParent(parentDomainRaw: String): Boolean {
        val parent = parentDomainRaw.trim().lowercase().trimEnd('.')
        return parent in sharedHostingDomains || isTrustedPlatform(parent)
    }

    /**
     * Word-boundary / token match so short brands like "ups" or "irs" never match
     * normal words like "startups", "groups", "first", or "repairs".
     */
    fun containsWholeBrand(text: String, brand: String): Boolean {
        if (text.isBlank() || brand.isBlank()) return false
        val pattern = Regex("""(?<![a-z0-9])${Regex.escape(brand)}(?![a-z0-9])""", RegexOption.IGNORE_CASE)
        return pattern.containsMatchIn(text)
    }

    fun isLegitimateBrandDomain(brand: String, domainRaw: String): Boolean {
        val domain = domainRaw.trim().lowercase().trimEnd('.')
        if (isTrustedPlatform(domain)) return true
        val legitSet = legitimateBrandDomains[brand.lowercase()] ?: return false
        return legitSet.any { domain == it || domain.endsWith(".$it") }
    }
}
