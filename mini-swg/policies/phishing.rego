package antiphish

# =============================================================================
# Anti-Phish Policy Engine - OPA Rego Policies
# =============================================================================
# Input structure expected:
# {
#   "dns": {"blocked": bool, "source": string, "domain": string},
#   "reputation": {"score": number, "risk_level": string, "factors": [...], "details": {...}},
#   "tls": {"inspected": bool, "cert_valid": bool, "pinned": bool, "san_match": bool},
#   "content": {"analyzed": bool, "login_form": bool, "brand_keywords": [], "suspicious_patterns": []},
#   "device": {"posture": string, "managed": bool, "encrypted": bool, "tpms": bool},
#   "identity": {"user": string, "mfa": string, "groups": []},
#   "network": {"trusted": bool, "location": string},
#   "context": {"timestamp": string, "request_id": string}
# }
# =============================================================================

# Default decision
default decision = {"action": "allow", "reason": "default-allow"}

# Decision rules - evaluated in order (first match wins)
decision = {"action": "deny", "reason": reason} {
    reason := deny_reasons[_]
}

decision = {"action": "isolate", "reason": reason} {
    reason := isolate_reasons[_]
}

decision = {"action": "challenge", "reason": reason} {
    reason := challenge_reasons[_]
}

decision = {"action": "warn", "reason": reason} {
    reason := warn_reasons[_]
}

# =============================================================================
# DENY RULES (Block completely)
# =============================================================================

deny_reasons[reason] {
    input.dns.blocked == true
    reason := sprintf("DNS blocklist match: %s (source: %s)", [input.dns.domain, input.dns.source])
}

deny_reasons[reason] {
    input.reputation.score >= 80
    reason := sprintf("Critical reputation score: %.0f (risk: %s)", [input.reputation.score, input.reputation.risk_level])
}

deny_reasons[reason] {
    input.reputation.score >= 70
    input.device.posture != "healthy"
    reason := sprintf("High reputation score: %.0f on unhealthy device", [input.reputation.score])
}

deny_reasons[reason] {
    input.tls.inspected == true
    input.tls.cert_valid == false
    reason := "Invalid TLS certificate during inspection"
}

deny_reasons[reason] {
    input.content.analyzed == true
    input.content.login_form == true
    input.reputation.score >= 60
    reason := "Login form on high-risk domain"
}

deny_reasons[reason] {
    input.content.analyzed == true
    count(input.content.brand_keywords) > 0
    input.reputation.details.domain_age_days < 30
    reason := "Brand impersonation on newly registered domain"
}

deny_reasons[reason] {
    input.content.analyzed == true
    count(input.content.suspicious_patterns) >= 3
    reason := "Multiple suspicious JavaScript patterns detected"
}

# =============================================================================
# ISOLATE RULES (Remote Browser Isolation)
# =============================================================================

isolate_reasons[reason] {
    input.reputation.score >= 50
    input.reputation.score < 70
    reason := sprintf("Medium-high reputation score: %.0f - isolating", [input.reputation.score])
}

isolate_reasons[reason] {
    input.reputation.score >= 40
    input.reputation.score < 50
    input.device.posture != "healthy"
    reason := sprintf("Medium reputation on unhealthy device: %.0f", [input.reputation.score])
}

isolate_reasons[reason] {
    input.dns.blocked == false
    input.reputation.details.domain_age_days < 7
    reason := "Very newly registered domain (< 7 days)"
}

isolate_reasons[reason] {
    input.content.analyzed == true
    input.content.login_form == true
    input.reputation.score >= 30
    reason := "Login form on suspicious domain"
}

isolate_reasons[reason] {
    input.tls.inspected == true
    input.tls.pinned == true
    input.tls.san_match == false
    reason := "Certificate pinning mismatch"
}

# =============================================================================
# CHALLENGE RULES (Require additional auth)
# =============================================================================

challenge_reasons[reason] {
    input.reputation.score >= 30
    input.reputation.score < 40
    input.identity.mfa != "phishing-resistant"
    reason := "Medium reputation with weak MFA - require step-up auth"
}

challenge_reasons[reason] {
    input.network.trusted == false
    input.reputation.score >= 20
    reason := "Untrusted network with suspicious domain"
}

# =============================================================================
# WARN RULES (Log and allow with notification)
# =============================================================================

warn_reasons[reason] {
    input.reputation.score >= 20
    input.reputation.score < 30
    reason := sprintf("Low-medium reputation score: %.0f", [input.reputation.score])
}

warn_reasons[reason] {
    input.reputation.details.whois_info.privacy_protected == true
    input.reputation.details.domain_age_days < 90
    reason := "WHOIS privacy protection on young domain"
}

warn_reasons[reason] {
    input.tls.inspected == true
    input.tls.cert_valid == true
    input.reputation.details.ssl_certificate.is_lets_encrypt == true
    input.reputation.details.domain_age_days < 30
    reason := "Let's Encrypt cert on young domain"
}

# =============================================================================
# HELPER FUNCTIONS
# =============================================================================

# Check if domain is in allowed categories
is_allowed_category {
    input.reputation.details.category in allowed_categories
}

allowed_categories = {
    "microsoft-365",
    "google-workspace",
    "github",
    "cloudflare",
    "aws",
    "azure",
    "internal"
}

# Check if domain is in always-isolate categories
is_always_isolate {
    input.reputation.details.category in isolate_categories
}

isolate_categories = {
    "newly-registered",
    "uncategorized",
    "parked",
    "dynamic-dns"
}

# Check if destination is verified service
is_verified_service {
    verified_services[input.dns.domain]
}

verified_services = {
    "login.microsoftonline.com": true,
    "graph.microsoft.com": true,
    "accounts.google.com": true,
    "github.com": true,
    "api.github.com": true,
    "login.salesforce.com": true,
    "okta.com": true,
    "auth0.com": true,
}

# Device posture evaluation
device_healthy {
    input.device.posture == "healthy"
    input.device.managed == true
    input.device.encrypted == true
}

# Identity strength evaluation
strong_identity {
    input.identity.mfa == "phishing-resistant"
    input.identity.user != ""
}

# Network trust evaluation
trusted_network {
    input.network.trusted == true
}

# =============================================================================
# EXPORT: Decision with metadata
# =============================================================================

decision_with_meta = {
    "action": decision.action,
    "reason": decision.reason,
    "metadata": {
        "timestamp": input.context.timestamp,
        "request_id": input.context.request_id,
        "domain": input.dns.domain,
        "reputation_score": input.reputation.score,
        "risk_level": input.reputation.risk_level,
        "device_healthy": device_healthy,
        "strong_identity": strong_identity,
        "trusted_network": trusted_network,
        "is_verified": is_verified_service,
        "allowed_category": is_allowed_category,
        "always_isolate": is_always_isolate,
    }
}
