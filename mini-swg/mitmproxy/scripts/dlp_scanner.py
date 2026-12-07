#!/usr/bin/env python3
"""
DLP Scanner - Data Loss Prevention for sensitive data
"""
import re
import json
from mitmproxy import ctx, http

class DLPScanner:
    def __init__(self):
        # Define DLP rules
        self.rules = {
            "pci": {
                "name": "Credit Card Numbers",
                "pattern": r"\b(?:\d[ -]*?){13,16}\b",
                "validator": self.luhn_check,
                "severity": "critical",
                "action": "block",
            },
            "pii_ssn": {
                "name": "Social Security Numbers",
                "pattern": r"\b\d{3}-\d{2}-\d{4}\b",
                "severity": "high",
                "action": "block",
            },
            "pii_dob": {
                "name": "Date of Birth",
                "pattern": r"\b(0[1-9]|1[0-2])[-/](0[1-9]|[12]\d|3[01])[-/](19|20)\d{2}\b",
                "severity": "medium",
                "action": "warn",
            },
            "cred_aws": {
                "name": "AWS Access Keys",
                "pattern": r"AKIA[0-9A-Z]{16}",
                "severity": "critical",
                "action": "block",
            },
            "cred_aws_secret": {
                "name": "AWS Secret Keys",
                "pattern": r"[A-Za-z0-9/+=]{40}",
                "severity": "critical",
                "action": "block",
            },
            "cred_github": {
                "name": "GitHub Tokens",
                "pattern": r"gh[pousr]_[a-zA-Z0-9]{36,}",
                "severity": "critical",
                "action": "block",
            },
            "cred_gitlab": {
                "name": "GitLab Tokens",
                "pattern": r"glpat-[a-zA-Z0-9_-]{20,}",
                "severity": "critical",
                "action": "block",
            },
            "cred_slack": {
                "name": "Slack Tokens",
                "pattern": r"xox[baprs]-[a-zA-Z0-9-]{10,}",
                "severity": "high",
                "action": "block",
            },
            "cred_generic": {
                "name": "Generic API Keys",
                "pattern": r"(?i)(api[_-]?key|secret[_-]?key|access[_-]?token|auth[_-]?token)['\"]?\s*[:=]\s*['\"]?[a-zA-Z0-9_-]{20,}",
                "severity": "high",
                "action": "warn",
            },
            "cred_private_key": {
                "name": "Private Keys",
                "pattern": r"-----BEGIN (RSA|EC|DSA|OPENSSH|PGP) PRIVATE KEY-----",
                "severity": "critical",
                "action": "block",
            },
            "cred_jwt": {
                "name": "JWT Tokens",
                "pattern": r"eyJ[a-zA-Z0-9_-]+\.eyJ[a-zA-Z0-9_-]+\.[a-zA-Z0-9_-]+",
                "severity": "high",
                "action": "warn",
            },
            "crypto_btc": {
                "name": "Bitcoin Addresses",
                "pattern": r"\b[13][a-km-zA-HJ-NP-Z1-9]{25,34}\b",
                "severity": "medium",
                "action": "warn",
            },
            "crypto_eth": {
                "name": "Ethereum Addresses",
                "pattern": r"\b0x[a-fA-F0-9]{40}\b",
                "severity": "medium",
                "action": "warn",
            },
            "internal_ip": {
                "name": "Internal IP Addresses",
                "pattern": r"\b(10\.\d{1,3}\.\d{1,3}\.\d{1,3}|172\.(1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3})\b",
                "severity": "low",
                "action": "log",
            },
            "internal_host": {
                "name": "Internal Hostnames",
                "pattern": r"\b[a-z0-9-]+\.(internal|corp|local|lan|intra)\b",
                "severity": "low",
                "action": "log",
            },
        }
        
        self.compiled = {k: re.compile(v["pattern"]) for k, v in self.rules.items()}

    def luhn_check(self, number: str) -> bool:
        """Validate credit card with Luhn algorithm"""
        digits = [int(d) for d in number if d.isdigit()]
        if len(digits) < 13 or len(digits) > 19:
            return False
        checksum = 0
        for i, d in enumerate(reversed(digits)):
            if i % 2 == 1:
                d *= 2
                if d > 9:
                    d -= 9
            checksum += d
        return checksum % 10 == 0

    def scan(self, content: str, context: str = "") -> list:
        """Scan content for DLP violations"""
        violations = []
        for rule_id, rule in self.rules.items():
            pattern = self.compiled[rule_id]
            matches = pattern.findall(content)
            if matches:
                # Apply validator if present
                if "validator" in rule:
                    matches = [m for m in matches if rule["validator"](m)]
                
                if matches:
                    violations.append({
                        "rule_id": rule_id,
                        "name": rule["name"],
                        "severity": rule["severity"],
                        "action": rule["action"],
                        "count": len(matches),
                        "context": context,
                        "sample": matches[0][:100] if matches else "",
                    })
        return violations

    def request(self, flow: http.HTTPFlow):
        """Scan request body"""
        if not flow.request.content:
            return
            
        content = flow.request.content.decode('utf-8', errors='ignore')
        violations = self.scan(content, f"request to {flow.request.pretty_host}")
        
        if violations:
            self.handle_violations(flow, violations, "request")

    def response(self, flow: http.HTTPFlow):
        """Scan response body"""
        if not flow.response or not flow.response.content:
            return
            
        content_type = flow.response.headers.get("content-type", "")
        if not any(ct in content_type for ct in ["text/", "application/json", "application/xml", "application/javascript"]):
            return
            
        content = flow.response.content.decode('utf-8', errors='ignore')
        violations = self.scan(content, f"response from {flow.request.pretty_host}")
        
        if violations:
            self.handle_violations(flow, violations, "response")

    def handle_violations(self, flow: http.HTTPFlow, violations: list, direction: str):
        """Handle DLP violations based on severity/action"""
        critical = [v for v in violations if v["severity"] == "critical"]
        high = [v for v in violations if v["severity"] == "high"]
        
        # Add to headers
        flow.request.headers["X-DLP-Violations"] = json.dumps(violations)
        if flow.response:
            flow.response.headers["X-DLP-Violations"] = json.dumps(violations)
        
        # Log
        for v in violations:
            ctx.log.warn(f"DLP {v['severity'].upper()}: {v['name']} in {direction} ({v['context']})")
        
        # Take action based on most severe violation
        if critical:
            # Block and alert
            ctx.log.error(f"CRITICAL DLP VIOLATION - Blocking: {critical[0]['name']}")
            if direction == "request":
                flow.response = http.Response.make(
                    403,
                    b"Blocked by DLP: Sensitive data detected",
                    {"Content-Type": "text/plain"}
                )
            elif direction == "response":
                # Sanitize response
                flow.response.content = b"[REDACTED: Sensitive data removed]"
                flow.response.headers["Content-Length"] = str(len(flow.response.content))
        
        elif high:
            # Warn and log
            ctx.log.warn(f"HIGH DLP VIOLATION - Warning: {high[0]['name']}")

addons = [DLPScanner()]
