package com.example.data.engine

import com.example.data.model.DlpViolation

/**
 * Kotlin port of mini-swg/mitmproxy/scripts/dlp_scanner.py
 * Scans text/HTML payloads for credit cards (Luhn-validated), PII, credentials,
 * crypto addresses, and internal hostnames/IPs.
 */
object DlpScanner {

    private data class DlpRule(
        val id: String,
        val name: String,
        val regex: Regex,
        val severity: String,
        val action: String,
        val validator: ((String) -> Boolean)? = null
    )

    private val rules = listOf(
        DlpRule(
            id = "pci",
            name = "Credit Card Numbers",
            regex = Regex("""\b(?:\d[ -]*?){13,16}\b"""),
            severity = "critical",
            action = "block",
            validator = ::luhnCheck
        ),
        DlpRule(
            id = "pii_ssn",
            name = "Social Security Numbers",
            regex = Regex("""\b\d{3}-\d{2}-\d{4}\b"""),
            severity = "high",
            action = "block"
        ),
        DlpRule(
            id = "pii_dob",
            name = "Date of Birth",
            regex = Regex("""\b(0[1-9]|1[0-2])[-/](0[1-9]|[12]\d|3[01])[-/](19|20)\d{2}\b"""),
            severity = "medium",
            action = "warn"
        ),
        DlpRule(
            id = "cred_aws",
            name = "AWS Access Keys",
            regex = Regex("""AKIA[0-9A-Z]{16}"""),
            severity = "critical",
            action = "block"
        ),
        DlpRule(
            id = "cred_github",
            name = "GitHub Tokens",
            regex = Regex("""gh[pousr]_[a-zA-Z0-9]{36,}"""),
            severity = "critical",
            action = "block"
        ),
        DlpRule(
            id = "cred_gitlab",
            name = "GitLab Tokens",
            regex = Regex("""glpat-[a-zA-Z0-9_-]{20,}"""),
            severity = "critical",
            action = "block"
        ),
        DlpRule(
            id = "cred_slack",
            name = "Slack Tokens",
            regex = Regex("""xox[baprs]-[a-zA-Z0-9-]{10,}"""),
            severity = "high",
            action = "block"
        ),
        DlpRule(
            id = "cred_generic",
            name = "Generic API Keys",
            regex = Regex("""(?i)(api[_-]?key|secret[_-]?key|access[_-]?token|auth[_-]?token)['"]?\s*[:=]\s*['"]?[a-zA-Z0-9_-]{20,}"""),
            severity = "high",
            action = "warn"
        ),
        DlpRule(
            id = "cred_private_key",
            name = "Private Keys",
            regex = Regex("""-----BEGIN (RSA|EC|DSA|OPENSSH|PGP) PRIVATE KEY-----"""),
            severity = "critical",
            action = "block"
        ),
        DlpRule(
            id = "cred_jwt",
            name = "JWT Tokens",
            regex = Regex("""eyJ[a-zA-Z0-9_-]+\.eyJ[a-zA-Z0-9_-]+\.[a-zA-Z0-9_-]+"""),
            severity = "high",
            action = "warn"
        ),
        DlpRule(
            id = "crypto_btc",
            name = "Bitcoin Addresses",
            regex = Regex("""\b[13][a-km-zA-HJ-NP-Z1-9]{25,34}\b"""),
            severity = "medium",
            action = "warn"
        ),
        DlpRule(
            id = "crypto_eth",
            name = "Ethereum Addresses",
            regex = Regex("""\b0x[a-fA-F0-9]{40}\b"""),
            severity = "medium",
            action = "warn"
        ),
        DlpRule(
            id = "internal_ip",
            name = "Internal IP Addresses",
            regex = Regex("""\b(10\.\d{1,3}\.\d{1,3}\.\d{1,3}|172\.(1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3})\b"""),
            severity = "low",
            action = "log"
        ),
        DlpRule(
            id = "internal_host",
            name = "Internal Hostnames",
            regex = Regex("""\b[a-z0-9-]+\.(internal|corp|local|lan|intra)\b""", RegexOption.IGNORE_CASE),
            severity = "low",
            action = "log"
        )
    )

    fun luhnCheck(number: String): Boolean {
        val digits = number.filter { it.isDigit() }.map { it.digitToInt() }
        if (digits.size !in 13..19) return false
        var checksum = 0
        digits.asReversed().forEachIndexed { index, digit ->
            var d = digit
            if (index % 2 == 1) {
                d *= 2
                if (d > 9) d -= 9
            }
            checksum += d
        }
        return checksum % 10 == 0
    }

    fun scan(content: String): List<DlpViolation> {
        if (content.isBlank()) return emptyList()
        val violations = mutableListOf<DlpViolation>()
        for (rule in rules) {
            val rawMatches = rule.regex.findAll(content).map { it.value }.toList()
            val validMatches = if (rule.validator != null) {
                rawMatches.filter { rule.validator.invoke(it) }
            } else {
                rawMatches
            }
            if (validMatches.isNotEmpty()) {
                val sample = maskSample(rule.id, validMatches.first().take(60))
                violations.add(
                    DlpViolation(
                        ruleId = rule.id,
                        name = rule.name,
                        severity = rule.severity,
                        action = rule.action,
                        count = validMatches.size,
                        sample = sample
                    )
                )
            }
        }
        return violations
    }

    private fun maskSample(ruleId: String, value: String): String {
        return when (ruleId) {
            "pci", "pii_ssn", "cred_aws", "cred_github", "cred_gitlab", "cred_slack", "cred_jwt" -> {
                if (value.length > 8) "${value.take(4)}••••${value.takeLast(4)}" else "••••"
            }
            else -> value
        }
    }
}
