package antiphish.network

# Network-level policies for ZTNA-style access control

default egress = {"action": "deny", "reason": "default-deny-all"}

# Allow rules for verified services
egress = {"action": "allow", "reason": reason} {
    reason := allow_reasons[_]
}

# Isolate rules for suspicious destinations
egress = {"action": "isolate", "reason": reason} {
    reason := isolate_reasons[_]
}

# Challenge rules for conditional access
egress = {"action": "challenge", "reason": reason} {
    reason := challenge_reasons[_]
}

# =============================================================================
# ALLOW RULES
# =============================================================================

allow_reasons[reason] {
    # Verified SaaS services
    verified_saas[input.destination.fqdn]
    reason := sprintf("Verified SaaS: %s", [input.destination.fqdn])
}

allow_reasons[reason] {
    # Internal resources
    input.destination.internal == true
    device_healthy
    strong_identity
    reason := "Internal resource access"
}

allow_reasons[reason] {
    # Approved categories with healthy device
    approved_categories[input.destination.category]
    device_healthy
    reason := sprintf("Approved category: %s", [input.destination.category])
}

allow_reasons[reason] {
    # Explicit allowlist
    allowlist[input.destination.fqdn]
    reason := "Explicit allowlist"
}

# =============================================================================
# ISOLATE RULES
# =============================================================================

isolate_reasons[reason] {
    # Uncategorized/new destinations
    isolate_categories[input.destination.category]
    reason := sprintf("Isolate category: %s", [input.destination.category])
}

isolate_reasons[reason] {
    # Suspicious reputation but not critical
    input.reputation.score >= 40
    input.reputation.score < 70
    reason := sprintf("Suspicious reputation: %.0f", [input.reputation.score])
}

isolate_reasons[reason] {
    # Unhealthy device accessing external
    not device_healthy
    input.destination.internal == false
    reason := "Unhealthy device accessing external resource"
}

# =============================================================================
# CHALLENGE RULES
# =============================================================================

challenge_reasons[reason] {
    # Weak MFA for sensitive resources
    sensitive_categories[input.destination.category]
    input.identity.mfa != "phishing-resistant"
    reason := "Sensitive resource requires phishing-resistant MFA"
}

challenge_reasons[reason] {
    # Untrusted network
    not input.network.trusted
    input.destination.internal == false
    reason := "Access from untrusted network"
}

# =============================================================================
# DATA DEFINITIONS
# =============================================================================

verified_saas = {
    "login.microsoftonline.com": true,
    "graph.microsoft.com": true,
    "accounts.google.com": true,
    "oauth2.googleapis.com": true,
    "github.com": true,
    "api.github.com": true,
    "login.salesforce.com": true,
    "*.okta.com": true,
    "*.auth0.com": true,
    "*.pingidentity.com": true,
}

approved_categories = {
    "productivity",
    "collaboration",
    "development",
    "cloud-management",
    "monitoring",
}

isolate_categories = {
    "uncategorized",
    "newly-registered",
    "parked",
    "dynamic-dns",
    "proxy-anonymizer",
    "suspicious",
}

sensitive_categories = {
    "financial",
    "healthcare",
    "government",
    "identity-provider",
    "admin-console",
}

allowlist = {
    "localhost": true,
    "127.0.0.1": true,
    "::1": true,
    # Add your internal domains here
    # "internal.company.com": true,
}

# =============================================================================
# HELPERS
# =============================================================================

device_healthy {
    input.device.posture == "healthy"
    input.device.managed == true
    input.device.encrypted == true
}

strong_identity {
    input.identity.mfa == "phishing-resistant"
    input.identity.user != ""
}
