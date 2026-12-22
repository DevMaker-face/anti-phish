package com.example.data.engine

import com.example.data.model.ContentInfo
import com.example.data.model.PolicyDecision
import com.example.data.model.SslInfo
import com.example.data.model.WhoisInfo
import kotlin.math.roundToInt

/**
 * Kotlin port of mini-swg/policies/phishing.rego and network.rego.
 * Evaluates allow / warn / challenge / isolate / deny decisions in exact priority order.
 */
object OpaPolicyEngine {

    private val verifiedServices = setOf(
        "login.microsoftonline.com",
        "graph.microsoft.com",
        "accounts.google.com",
        "github.com",
        "api.github.com",
        "login.salesforce.com",
        "okta.com",
        "auth0.com"
    )

    private val allowedCategories = setOf(
        "microsoft-365",
        "google-workspace",
        "github",
        "cloudflare",
        "aws",
        "azure",
        "internal"
    )

    private val isolateCategories = setOf(
        "newly-registered",
        "uncategorized",
        "parked",
        "dynamic-dns"
    )

    fun evaluate(
        domain: String,
        reputationScore: Double,
        riskLevel: String,
        blocklistSource: String?,
        sslInfo: SslInfo?,
        whoisInfo: WhoisInfo?,
        contentInfo: ContentInfo?,
        deviceHealthy: Boolean = true,
        mfaStrong: Boolean = true,
        networkTrusted: Boolean = true,
        category: String = "",
        isTrustedWhitelist: Boolean = false
    ): PolicyDecision {
        val isVerified = isTrustedWhitelist || verifiedServices.contains(domain.lowercase()) || TrustedDomains.isTrustedPlatform(domain)
        val isAllowedCat = allowedCategories.contains(category.lowercase())
        val isAlwaysIsolate = isolateCategories.contains(category.lowercase())
        val ageDays = whoisInfo?.domainAgeDays

        if (!blocklistSource.isNullOrBlank()) {
            return PolicyDecision(
                action = "deny",
                reason = "DNS blocklist match: $domain (source: $blocklistSource)",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }

        if (sslInfo != null && sslInfo.error == null && !sslInfo.valid) {
            return PolicyDecision(
                action = "deny",
                reason = "Invalid TLS certificate during inspection",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }

        if (isVerified) {
            return PolicyDecision(
                action = "allow",
                reason = "Verified trusted platform: $domain",
                isVerifiedService = true,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = false
            )
        }

        val hasBrandMismatch = contentInfo?.brandKeywords?.any { brand ->
            !TrustedDomains.isLegitimateBrandDomain(brand, domain)
        } == true

        // 1. DENY RULES
        if (reputationScore >= 80.0) {
            return PolicyDecision(
                action = "deny",
                reason = "Critical reputation score: ${reputationScore.roundToInt()} (risk: $riskLevel)",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (reputationScore >= 70.0 && !deviceHealthy) {
            return PolicyDecision(
                action = "deny",
                reason = "High reputation score: ${reputationScore.roundToInt()} on unhealthy device",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (contentInfo != null && (contentInfo.hasLoginForm || contentInfo.hasPasswordField) && reputationScore >= 60.0) {
            return PolicyDecision(
                action = "deny",
                reason = "Login form on high-risk domain",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (contentInfo != null && hasBrandMismatch && (contentInfo.hasLoginForm || contentInfo.hasPasswordField) && ageDays != null && ageDays < 30) {
            return PolicyDecision(
                action = "deny",
                reason = "Brand impersonation with credential input on newly registered domain",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (contentInfo != null && contentInfo.suspiciousPatterns.size >= 3 && reputationScore >= 50.0) {
            return PolicyDecision(
                action = "deny",
                reason = "Multiple obfuscated JavaScript patterns detected",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }

        // 2. ISOLATE RULES
        if (reputationScore in 50.0..79.99) {
            return PolicyDecision(
                action = "isolate",
                reason = "Medium-high reputation score: ${reputationScore.roundToInt()} - isolating",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (reputationScore in 40.0..49.99 && !deviceHealthy) {
            return PolicyDecision(
                action = "isolate",
                reason = "Medium reputation on unhealthy device: ${reputationScore.roundToInt()}",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (ageDays != null && ageDays < 7 && (reputationScore >= 35.0 || contentInfo?.hasPasswordField == true)) {
            return PolicyDecision(
                action = "isolate",
                reason = "Very newly registered domain (< 7 days) with risk indicators",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (contentInfo != null && contentInfo.hasLoginForm && reputationScore >= 40.0) {
            return PolicyDecision(
                action = "isolate",
                reason = "Login form on suspicious domain",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }

        // 3. CHALLENGE RULES
        if (reputationScore in 30.0..39.99 && !mfaStrong) {
            return PolicyDecision(
                action = "challenge",
                reason = "Medium reputation with weak MFA - require step-up auth",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (!networkTrusted && reputationScore >= 25.0) {
            return PolicyDecision(
                action = "challenge",
                reason = "Untrusted network with suspicious domain",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }

        // 4. WARN RULES
        if (reputationScore in 25.0..49.99) {
            return PolicyDecision(
                action = "warn",
                reason = "Low-medium reputation score: ${reputationScore.roundToInt()}",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (ageDays != null && ageDays < 7) {
            return PolicyDecision(
                action = "warn",
                reason = "Very newly registered domain (< 7 days)",
                isVerifiedService = false,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }

        // 5. DEFAULT ALLOW
        return PolicyDecision(
            action = "allow",
            reason = "default-allow",
            isVerifiedService = false,
            isAllowedCategory = isAllowedCat,
            isAlwaysIsolate = isAlwaysIsolate
        )
    }
}
