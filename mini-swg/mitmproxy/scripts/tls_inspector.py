#!/usr/bin/env python3
"""
TLS Inspector - Analyzes TLS connections for anomalies
"""
import re
from mitmproxy import ctx, http, tls
from mitmproxy.cert import CertStore

class TLSInspector:
    def __init__(self):
        self.pinning_exceptions = set()
        self.load_exceptions()
        
    def load_exceptions(self):
        """Load certificate pinning exceptions from config"""
        # In production, load from config file
        self.pinning_exceptions = {
            # Microsoft
            "login.microsoftonline.com",
            "graph.microsoft.com",
            # Google
            "accounts.google.com",
            "oauth2.googleapis.com",
            # Financial
            "www.chase.com",
            "www.bankofamerica.com",
            # Updates
            "windowsupdate.microsoft.com",
        }
        ctx.log.info(f"Loaded {len(self.pinning_exceptions)} pinning exceptions")

    def should_bypass(self, hostname: str) -> bool:
        """Check if hostname should bypass TLS inspection"""
        hostname = hostname.lower()
        for exc in self.pinning_exceptions:
            if exc.startswith("*."):
                domain = exc[2:]
                if hostname == domain or hostname.endswith("." + domain):
                    return True
            elif hostname == exc:
                return True
        return False

    def tls_clienthello(self, data: tls.ClientHelloData):
        """Inspect ClientHello for anomalies"""
        ctx.log.info(f"TLS ClientHello: {data.context.server.address}")
        
        # Check for weak cipher suites
        weak_ciphers = {
            0x0000, 0x0001, 0x0002, 0x0003, 0x0004, 0x0005,  # Null/export
            0xC001, 0xC002, 0xC003, 0xC004, 0xC005,  # Anonymous
        }
        for cipher in data.client_hello.cipher_suites:
            if cipher in weak_ciphers:
                ctx.log.warn(f"Weak cipher suite offered: {hex(cipher)}")
        
        # Check TLS version
        if data.client_hello.version < 0x0303:  # TLS 1.2
            ctx.log.warn(f"Old TLS version: {hex(data.client_hello.version)}")

    def tls_established_client(self, data: tls.TlsData):
        """Called when TLS connection is established (client side)"""
        conn = data.context.server
        if not conn:
            return
            
        # Get certificate info
        cert = conn.peercert
        if cert:
            self.analyze_certificate(conn.address[0], cert)

    def analyze_certificate(self, hostname: str, cert):
        """Analyze certificate for anomalies"""
        try:
            # Check expiration
            from datetime import datetime
            not_after = cert.not_after
            days_until_expiry = (not_after - datetime.utcnow()).days
            
            if days_until_expiry < 0:
                ctx.log.error(f"EXPIRED cert for {hostname}: {days_until_expiry} days ago")
            elif days_until_expiry < 14:
                ctx.log.warn(f"Cert expiring soon for {hostname}: {days_until_expiry} days")
            
            # Check key size
            key_size = cert.public_key_size()
            if key_size and key_size < 2048:
                ctx.log.warn(f"Weak key size for {hostname}: {key_size} bits")
            
            # Check signature algorithm
            sig_algo = cert.signature_algorithm_oid
            weak_algos = ["1.2.840.113549.1.1.5", "1.2.840.10040.4.3"]  # SHA1, DSA
            if sig_algo in weak_algos:
                ctx.log.warn(f"Weak signature algorithm for {hostname}: {sig_algo}")
            
            # Check SANs
            sans = cert.subject_alt_names
            if sans:
                ctx.log.debug(f"SANs for {hostname}: {sans}")
                # Check for wildcard overuse
                wildcard_count = sum(1 for san in sans if san.startswith("*."))
                if wildcard_count > 3:
                    ctx.log.warn(f"Many wildcard SANs for {hostname}: {wildcard_count}")
                    
        except Exception as e:
            ctx.log.error(f"Certificate analysis error for {hostname}: {e}")

    def request(self, flow: http.HTTPFlow):
        """Process HTTP request after TLS"""
        if not flow.client_conn.tls_established:
            return
            
        hostname = flow.request.pretty_host
        
        # Add TLS info to request headers for downstream processing
        if flow.client_conn.peercert:
            cert = flow.client_conn.peercert
            flow.request.headers["X-SSL-Cert-Subject"] = cert.subject
            flow.request.headers["X-SSL-Cert-Issuer"] = cert.issuer
            flow.request.headers["X-SSL-Cert-SANs"] = ",".join(cert.subject_alt_names or [])
            flow.request.headers["X-SSL-Cert-NotAfter"] = cert.not_after.isoformat() if cert.not_after else ""
            flow.request.headers["X-SSL-Cert-KeySize"] = str(cert.public_key_size() or 0)
            flow.request.headers["X-SSL-Cert-SigAlgo"] = cert.signature_algorithm_oid or ""
            
            # Check if cert matches hostname (SAN validation)
            san_match = self.verify_hostname(hostname, cert)
            flow.request.headers["X-SSL-SAN-Match"] = "true" if san_match else "false"
            
            # Detect self-signed
            is_self_signed = cert.issuer == cert.subject
            flow.request.headers["X-SSL-SelfSigned"] = "true" if is_self_signed else "false"

    def verify_hostname(self, hostname: str, cert) -> bool:
        """Verify hostname matches certificate SANs"""
        sans = cert.subject_alt_names or []
        hostname = hostname.lower()
        
        for san in sans:
            san = san.lower()
            if san == hostname:
                return True
            if san.startswith("*."):
                domain = san[2:]
                if hostname == domain or hostname.endswith("." + domain):
                    return True
        return False

    def response(self, flow: http.HTTPFlow):
        """Process HTTP response"""
        # Add security headers if missing
        if flow.response:
            headers = flow.response.headers
            
            # HSTS
            if "strict-transport-security" not in headers:
                headers["Strict-Transport-Security"] = "max-age=31536000; includeSubDomains; preload"
            
            # X-Frame-Options
            if "x-frame-options" not in headers:
                headers["X-Frame-Options"] = "DENY"
            
            # X-Content-Type-Options
            if "x-content-type-options" not in headers:
                headers["X-Content-Type-Options"] = "nosniff"
            
            # Referrer-Policy
            if "referrer-policy" not in headers:
                headers["Referrer-Policy"] = "strict-origin-when-cross-origin"

addons = [TLSInspector()]
