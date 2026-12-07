#!/usr/bin/env python3
"""
Content Filter - Analyzes HTTP content for phishing/malware indicators
"""
import re
import json
import hashlib
from mitmproxy import ctx, http
from urllib.parse import urlparse

class ContentFilter:
    def __init__(self):
        # Brand keywords for impersonation detection
        self.brand_keywords = {
            "paypal", "amazon", "microsoft", "apple", "google", "facebook",
            "instagram", "whatsapp", "netflix", "spotify", "github", "gitlab",
            "bitbucket", "atlassian", "slack", "discord", "telegram", "signal",
            "protonmail", "outlook", "office365", "azure", "aws", "cloudflare",
            "binance", "coinbase", "kraken", "metamask", "wallet", "bank",
            "chase", "wellsfargo", "bankofamerica", "citi", "hsbc", "santander"
        }
        
        # Suspicious JavaScript patterns
        self.suspicious_js_patterns = [
            r"eval\s*\(",
            r"atob\s*\(",
            r"btoa\s*\(",
            r"document\.write\s*\(",
            r"innerHTML\s*=",
            r"location\.href\s*=",
            r"window\.open\s*\(",
            r"navigator\.sendBeacon",
            r"crypto\.subtle",
            r"WebAssembly",
            r"Function\s*\(",
            r"setTimeout\s*\(\s*['\"]",
            r"setInterval\s*\(\s*['\"]",
            r"document\.createElement\s*\(\s*['\"]script",
            r"\.src\s*=\s*['\"]",
            r"fetch\s*\(",
            r"XMLHttpRequest",
            r"postMessage\s*\(",
        ]
        
        # Phishing indicators in HTML
        self.phishing_patterns = [
            r"<input[^>]*type=['\"]password['\"]",
            r"<form[^>]*action=['\"][^'\"]*(login|signin|auth|verify)",
            r"credential",
            r"password.*reset",
            r"verify.*account",
            r"security.*alert",
            r"suspended.*account",
            r"unusual.*activity",
            r"confirm.*identity",
        ]
        
        # DLP patterns
        self.dlp_patterns = {
            "credit_card": r"\b(?:\d[ -]*?){13,16}\b",
            "ssn": r"\b\d{3}-\d{2}-\d{4}\b",
            "api_key": r"(?i)(api[_-]?key|secret[_-]?key|access[_-]?token)['\"]?\s*[:=]\s*['\"]?[a-zA-Z0-9_-]{20,}",
            "aws_key": r"AKIA[0-9A-Z]{16}",
            "github_token": r"gh[pousr]_[a-zA-Z0-9]{36,}",
            "private_key": r"-----BEGIN (RSA|EC|DSA|OPENSSH) PRIVATE KEY-----",
            "jwt": r"eyJ[a-zA-Z0-9_-]+\.eyJ[a-zA-Z0-9_-]+\.[a-zA-Z0-9_-]+",
        }
        
        self.compiled_js = [re.compile(p, re.IGNORECASE) for p in self.suspicious_js_patterns]
        self.compiled_phish = [re.compile(p, re.IGNORECASE) for p in self.phishing_patterns]
        self.compiled_dlp = {k: re.compile(v) for k, v in self.dlp_patterns.items()}

    def request(self, flow: http.HTTPFlow):
        """Analyze request content"""
        self.analyze_request(flow)

    def response(self, flow: http.HTTPFlow):
        """Analyze response content"""
        self.analyze_response(flow)

    def analyze_request(self, flow: http.HTTPFlow):
        """Analyze request for data exfiltration"""
        if not flow.request.content:
            return
            
        content = flow.request.content.decode('utf-8', errors='ignore')
        url = flow.request.pretty_url
        hostname = flow.request.pretty_host
        
        # Check for DLP violations
        dlp_violations = self.check_dlp(content)
        if dlp_violations:
            ctx.log.warn(f"DLP violation in request to {hostname}: {dlp_violations}")
            flow.request.headers["X-DLP-Violations"] = json.dumps(dlp_violations)
        
        # Check for credential submission to suspicious domains
        if self.has_credentials(content):
            rep_score = flow.request.headers.get("X-Reputation-Score", "0")
            if float(rep_score) > 40:
                ctx.log.error(f"Credentials submitted to suspicious domain: {hostname} (score: {rep_score})")
                flow.request.headers["X-Credential-Warning"] = "true"

    def analyze_response(self, flow: http.HTTPFlow):
        """Analyze response for phishing/malware"""
        if not flow.response or not flow.response.content:
            return
            
        content_type = flow.response.headers.get("content-type", "")
        if not any(ct in content_type for ct in ["text/html", "application/javascript", "application/json", "text/xml"]):
            return
            
        content = flow.response.content.decode('utf-8', errors='ignore')
        hostname = flow.request.pretty_host
        url = flow.request.pretty_url
        
        results = {
            "hostname": hostname,
            "url": url,
            "brand_keywords": [],
            "suspicious_js": [],
            "phishing_indicators": [],
            "has_login_form": False,
            "has_password_field": False,
            "dlp_violations": [],
            "entropy": 0,
        }
        
        # Check for brand keywords
        found_brands = []
        content_lower = content.lower()
        for brand in self.brand_keywords:
            if brand in content_lower:
                found_brands.append(brand)
        results["brand_keywords"] = found_brands
        
        # Check for suspicious JS patterns
        suspicious_js = []
        for pattern in self.compiled_js:
            if pattern.search(content):
                suspicious_js.append(pattern.pattern)
        results["suspicious_js"] = suspicious_js
        
        # Check for phishing indicators
        phishing_indicators = []
        for pattern in self.compiled_phish:
            if pattern.search(content):
                phishing_indicators.append(pattern.pattern)
        results["phishing_indicators"] = phishing_indicators
        
        # Check for login form
        if re.search(r"<input[^>]*type=['\"]password['\"]", content, re.IGNORECASE):
            results["has_password_field"] = True
        if re.search(r"<form[^>]*action=['\"][^'\"]*(login|signin|auth)", content, re.IGNORECASE):
            results["has_login_form"] = True
        
        # Check DLP
        dlp_violations = self.check_dlp(content)
        results["dlp_violations"] = dlp_violations
        
        # Calculate entropy (for obfuscation detection)
        results["entropy"] = self.calculate_entropy(content)
        
        # Add results to headers for downstream
        flow.response.headers["X-Content-Analysis"] = json.dumps(results)
        
        # Log significant findings
        if found_brands and hostname not in self.get_legitimate_domains(found_brands):
            ctx.log.warn(f"Brand impersonation: {found_brands} on {hostname}")
        
        if results["has_login_form"] and len(found_brands) > 0:
            ctx.log.warn(f"Login form with brand keywords on {hostname}: {found_brands}")
        
        if len(suspicious_js) >= 3:
            ctx.log.warn(f"Multiple suspicious JS patterns on {hostname}: {len(suspicious_js)}")
        
        if dlp_violations:
            ctx.log.warn(f"DLP violations in response from {hostname}: {dlp_violations}")

    def check_dlp(self, content: str) -> list:
        """Check content for DLP patterns"""
        violations = []
        for pattern_name, pattern in self.compiled_dlp.items():
            matches = pattern.findall(content)
            if matches:
                violations.append({
                    "type": pattern_name,
                    "count": len(matches),
                    "sample": matches[0][:50] if matches else ""
                })
        return violations

    def has_credentials(self, content: str) -> bool:
        """Check if content contains credentials"""
        cred_patterns = [
            r"password\s*[=:]\s*['\"]?[^'\"]+",
            r"username\s*[=:]\s*['\"]?[^'\"]+",
            r"email\s*[=:]\s*['\"]?[^'\"]+",
            r"login\s*[=:]\s*['\"]?[^'\"]+",
        ]
        for pattern in cred_patterns:
            if re.search(pattern, content, re.IGNORECASE):
                return True
        return False

    def get_legitimate_domains(self, brands: list) -> set:
        """Get legitimate domains for given brands"""
        legitimate = {
            "paypal": {"paypal.com", "paypalobjects.com"},
            "amazon": {"amazon.com", "amazonaws.com", "amzn.com"},
            "microsoft": {"microsoft.com", "office.com", "office365.com", "azure.com", "live.com", "outlook.com"},
            "apple": {"apple.com", "icloud.com", "itunes.com"},
            "google": {"google.com", "googleapis.com", "gmail.com", "youtube.com", "gstatic.com"},
            "facebook": {"facebook.com", "fb.com", "instagram.com", "whatsapp.com"},
            "github": {"github.com", "github.io", "githubassets.com"},
            "gitlab": {"gitlab.com"},
            "netflix": {"netflix.com", "nflxvideo.net"},
            "spotify": {"spotify.com", "scdn.co"},
        }
        
        domains = set()
        for brand in brands:
            domains.update(legitimate.get(brand, set()))
        return domains

    def calculate_entropy(self, data: str) -> float:
        """Calculate Shannon entropy of string"""
        if not data:
            return 0.0
        import math
        freq = {}
        for c in data:
            freq[c] = freq.get(c, 0) + 1
        entropy = 0.0
        length = len(data)
        for count in freq.values():
            p = count / length
            entropy -= p * math.log2(p)
        return round(entropy, 2)

addons = [ContentFilter()]
