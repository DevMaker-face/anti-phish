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
        category: String = ""
    ): PolicyDecision {
        val isVerified = verifiedServices.contains(domain.lowercase())
        val isAllowedCat = allowedCategories.contains(category.lowercase())
        val isAlwaysIsolate = isolateCategories.contains(category.lowercase())
        val ageDays = whoisInfo?.domainAgeDays

        // 1. DENY RULES
        if (!blocklistSource.isNullOrBlank()) {
            return PolicyDecision(
                action = "deny",
                reason = "DNS blocklist match: $domain (source: $blocklistSource)",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (reputationScore >= 80.0) {
            return PolicyDecision(
                action = "deny",
                reason = "Critical reputation score: ${reputationScore.roundToInt()} (risk: $riskLevel)",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (reputationScore >= 70.0 && !deviceHealthy) {
            return PolicyDecision(
                action = "deny",
                reason = "High reputation score: ${reputationScore.roundToInt()} on unhealthy device",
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
        if (contentInfo != null && contentInfo.hasLoginForm && reputationScore >= 60.0) {
            return PolicyDecision(
                action = "deny",
                reason = "Login form on high-risk domain",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (contentInfo != null && contentInfo.brandKeywords.isNotEmpty() && ageDays != null && ageDays < 30) {
            return PolicyDecision(
                action = "deny",
                reason = "Brand impersonation on newly registered domain",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (contentInfo != null && contentInfo.suspiciousPatterns.size >= 3) {
            return PolicyDecision(
                action = "deny",
                reason = "Multiple suspicious JavaScript patterns detected",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }

        // 2. ISOLATE RULES
        if (reputationScore in 50.0..69.99) {
            return PolicyDecision(
                action = "isolate",
                reason = "Medium-high reputation score: ${reputationScore.roundToInt()} - isolating",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (reputationScore in 40.0..49.99 && !deviceHealthy) {
            return PolicyDecision(
                action = "isolate",
                reason = "Medium reputation on unhealthy device: ${reputationScore.roundToInt()}",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (ageDays != null && ageDays < 7) {
            return PolicyDecision(
                action = "isolate",
                reason = "Very newly registered domain (< 7 days)",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (contentInfo != null && contentInfo.hasLoginForm && reputationScore >= 30.0) {
            return PolicyDecision(
                action = "isolate",
                reason = "Login form on suspicious domain",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }

        // 3. CHALLENGE RULES
        if (reputationScore in 30.0..39.99 && !mfaStrong) {
            return PolicyDecision(
                action = "challenge",
                reason = "Medium reputation with weak MFA - require step-up auth",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (!networkTrusted && reputationScore >= 20.0) {
            return PolicyDecision(
                action = "challenge",
                reason = "Untrusted network with suspicious domain",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }

        // 4. WARN RULES
        if (reputationScore in 20.0..29.99) {
            return PolicyDecision(
                action = "warn",
                reason = "Low-medium reputation score: ${reputationScore.roundToInt()}",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (whoisInfo?.privacyProtected == true && ageDays != null && ageDays < 90) {
            return PolicyDecision(
                action = "warn",
                reason = "WHOIS privacy protection on young domain",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }
        if (sslInfo?.valid == true && sslInfo.isLetsEncrypt && ageDays != null && ageDays < 30) {
            return PolicyDecision(
                action = "warn",
                reason = "Let's Encrypt cert on young domain",
                isVerifiedService = isVerified,
                isAllowedCategory = isAllowedCat,
                isAlwaysIsolate = isAlwaysIsolate
            )
        }

        // 5. DEFAULT ALLOW
        val reason = if (isVerified) "Verified service: $domain" else "default-allow"
        return PolicyDecision(
            action = "allow",
            reason = reason,
            isVerifiedService = isVerified,
            isAllowedCategory = isAllowedCat,
            isAlwaysIsolate = isAlwaysIsolate
        )
    }
}
