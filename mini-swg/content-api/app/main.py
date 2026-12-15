#!/usr/bin/env python3
"""
Content Analysis API - FastAPI service for phishing/content analysis
"""
import asyncio
import hashlib
import json
import re
import time
from contextlib import asynccontextmanager
from datetime import datetime
from typing import Dict, List, Optional, Any
from pydantic import BaseModel, HttpUrl
import os

import httpx
from fastapi import FastAPI, HTTPException, BackgroundTasks
from fastapi.middleware.cors import CORSMiddleware
try:
    import redis.asyncio as redis
except Exception:
    redis = None
try:
    from prometheus_client import Counter, Histogram, Gauge, generate_latest
except Exception:
    class _Noop:
        def labels(self, *a, **k): return self
        def inc(self, *a, **k): return None
        def observe(self, *a, **k): return None
        def set(self, *a, **k): return None
    def Counter(*a, **k): return _Noop()
    def Histogram(*a, **k): return _Noop()
    def Gauge(*a, **k): return _Noop()
    def generate_latest(): return b''
from starlette.responses import Response

# Metrics
REQUEST_COUNT = Counter('content_api_requests_total', 'Total requests', ['endpoint', 'status'])
REQUEST_LATENCY = Histogram('content_api_request_duration_seconds', 'Request latency', ['endpoint'])
REPUTATION_SCORE = Gauge('content_api_reputation_score', 'Reputation score', ['domain'])
CACHE_HITS = Counter('content_api_cache_hits_total', 'Cache hits', ['type'])
CACHE_MISSES = Counter('content_api_cache_misses_total', 'Cache misses', ['type'])

# Global clients
redis_client: Optional[Any] = None
http_client: Optional[httpx.AsyncClient] = None
opa_url = "http://opa:8181"

# Brand keywords
BRAND_KEYWORDS = {
    "paypal", "amazon", "microsoft", "apple", "google", "facebook",
    "instagram", "whatsapp", "netflix", "spotify", "github", "gitlab",
    "bitbucket", "atlassian", "slack", "discord", "telegram", "signal",
    "protonmail", "outlook", "office365", "azure", "aws", "cloudflare",
    "binance", "coinbase", "kraken", "metamask", "wallet", "bank",
    "chase", "wellsfargo", "bankofamerica", "citi", "hsbc", "santander"
}

SUSPICIOUS_JS_PATTERNS = [
    r"eval\s*\(", r"atob\s*\(", r"btoa\s*\(", r"document\.write\s*\(",
    r"innerHTML\s*=", r"location\.href\s*=", r"window\.open\s*\(",
    r"navigator\.sendBeacon", r"crypto\.subtle", r"WebAssembly",
    r"Function\s*\(", r"setTimeout\s*\(\s*['\"]", r"setInterval\s*\(\s*['\"]",
    r"document\.createElement\s*\(\s*['\"]script", r"\.src\s*=\s*['\"]",
    r"fetch\s*\(", r"XMLHttpRequest", r"postMessage\s*\(",
]

PHISHING_PATTERNS = [
    r"<input[^>]*type=['\"]password['\"]",
    r"<form[^>]*action=['\"][^'\"]*(login|signin|auth|verify)",
    r"credential", r"password.*reset", r"verify.*account",
    r"security.*alert", r"suspended.*account", r"unusual.*activity",
    r"confirm.*identity",
]

DLP_PATTERNS = {
    "credit_card": r"\b(?:\d[ -]*?){13,16}\b",
    "ssn": r"\b\d{3}-\d{2}-\d{4}\b",
    "api_key": r"(?i)(api[_-]?key|secret[_-]?key|access[_-]?token)['\"]?\s*[:=]\s*['\"]?[a-zA-Z0-9_-]{20,}",
    "aws_key": r"AKIA[0-9A-Z]{16}",
    "github_token": r"gh[pousr]_[a-zA-Z0-9]{36,}",
    "private_key": r"-----BEGIN (RSA|EC|DSA|OPENSSH) PRIVATE KEY-----",
    "jwt": r"eyJ[a-zA-Z0-9_-]+\.eyJ[a-zA-Z0-9_-]+\.[a-zA-Z0-9_-]+",
}

# Compiled patterns
COMPILED_JS = [re.compile(p, re.IGNORECASE) for p in SUSPICIOUS_JS_PATTERNS]
COMPILED_PHISH = [re.compile(p, re.IGNORECASE) for p in PHISHING_PATTERNS]
COMPILED_DLP = {k: re.compile(v) for k, v in DLP_PATTERNS.items()}

# Pydantic models
class AnalyzeRequest(BaseModel):
    url: HttpUrl
    html: Optional[str] = None
    headers: Optional[Dict[str, str]] = None
    force_refresh: bool = False

class AnalyzeResponse(BaseModel):
    domain: str
    url: str
    score: float
    risk_level: str
    factors: List[Dict[str, Any]]
    details: Dict[str, Any]
    timestamp: str
    cached: bool

class BatchAnalyzeRequest(BaseModel):
    urls: List[HttpUrl]

class HealthResponse(BaseModel):
    status: str
    redis: bool
    opa: bool
    cache_size: int
    uptime_seconds: float

# Startup/shutdown
@asynccontextmanager
async def lifespan(app: FastAPI):
    global redis_client, http_client
    
    # Initialize Redis
    try:
        redis_client = redis.from_url(os.getenv('REDIS_URL','redis://127.0.0.1:6379'), decode_responses=True)
        await redis_client.ping()
        print("Redis connected")
    except Exception as e:
        print(f"Redis unavailable: {e}")
        redis_client = None
    
    # Initialize HTTP client
    http_client = httpx.AsyncClient(
        timeout=httpx.Timeout(10.0),
        limits=httpx.Limits(max_connections=50, max_keepalive_connections=10),
        follow_redirects=True,
    )
    
    yield
    
    # Cleanup
    if http_client:
        await http_client.aclose()
    if redis_client:
        await redis_client.close()

app = FastAPI(
    title="Content Analysis API",
    version="1.0.0",
    description="Phishing and content analysis for Mini-SWG",
    lifespan=lifespan,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# Start time for uptime
START_TIME = time.time()

# =============================================================================
# HELPER FUNCTIONS
# =============================================================================

def extract_domain(url: str) -> str:
    """Extract domain from URL"""
    from urllib.parse import urlparse
    parsed = urlparse(url)
    domain = parsed.netloc.lower()
    if domain.startswith("www."):
        domain = domain[4:]
    return domain

def calculate_entropy(data: str) -> float:
    """Calculate Shannon entropy"""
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

def get_legitimate_domains(brands: List[str]) -> set:
    """Get legitimate domains for brands"""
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

# =============================================================================
# ANALYSIS FUNCTIONS
# =============================================================================

async def fetch_html(url: str) -> Optional[str]:
    """Fetch HTML content from URL"""
    if not http_client:
        return None
    try:
        resp = await http_client.get(url, headers={
            "User-Agent": "Mozilla/5.0 (compatible; Mini-SWG/1.0)"
        })
        if resp.status_code == 200:
            content_type = resp.headers.get("content-type", "")
            if "text/html" in content_type:
                return resp.text
    except Exception as e:
        print(f"Fetch error for {url}: {e}")
    return None

async def get_whois_info(domain: str) -> Dict[str, Any]:
    """Get WHOIS/RDAP info for domain"""
    cache_key = f"whois:{domain}"
    
    # Check cache
    if redis_client:
        cached = await redis_client.get(cache_key)
        if cached:
            CACHE_HITS.labels(type="whois").inc()
            return json.loads(cached)
        CACHE_MISSES.labels(type="whois").inc()
    
    # Fetch from RDAP
    info = {}
    try:
        if http_client:
            resp = await http_client.get(f"https://rdap.org/domain/{domain}", headers={
                "Accept": "application/rdap+json"
            })
            if resp.status_code == 200:
                rdap = resp.json()
                info = parse_rdap(rdap)
    except Exception as e:
        print(f"RDAP error for {domain}: {e}")
    
    # Cache for 24 hours
    if redis_client and info:
        await redis_client.setex(cache_key, 86400, json.dumps(info))
    
    return info

def parse_rdap(rdap: dict) -> dict:
    """Parse RDAP response"""
    info = {
        "creation_date": None,
        "expiry_date": None,
        "registrar": None,
        "privacy_protected": False,
        "name_servers": [],
    }
    
    for event in rdap.get("events", []):
        if event.get("eventAction") == "registration":
            info["creation_date"] = event.get("eventDate")
        elif event.get("eventAction") == "expiration":
            info["expiry_date"] = event.get("eventDate")
    
    for entity in rdap.get("entities", []):
        for role in entity.get("roles", []):
            if role == "registrar":
                vcard = entity.get("vcardArray", [])
                if len(vcard) > 1:
                    for item in vcard[1]:
                        if isinstance(item, list) and item[0] in ("fn", "org"):
                            info["registrar"] = str(item[3])
    
    for ns in rdap.get("nameservers", []):
        info["name_servers"].append(ns.get("ldhName", ""))
    
    # Check for privacy protection
    privacy_keywords = ["privacy", "proxy", "whoisguard", "domainsbyproxy", "contactprivacy"]
    for ns in info["name_servers"]:
        if any(kw in ns.lower() for kw in privacy_keywords):
            info["privacy_protected"] = True
            break
    
    return info

async def analyze_ssl(domain: str) -> Dict[str, Any]:
    """Analyze SSL certificate for domain"""
    cache_key = f"ssl:{domain}"
    
    if redis_client:
        cached = await redis_client.get(cache_key)
        if cached:
            CACHE_HITS.labels(type="ssl").inc()
            return json.loads(cached)
        CACHE_MISSES.labels(type="ssl").inc()
    
    info = {"valid": False}
    try:
        import ssl
        import socket
        from datetime import datetime
        
        # Use default context: verifies certificates against system trust store.
        # Certificate validation is enforced (no CERT_NONE / check_hostname=False).
        ctx = ssl.create_default_context()
        
        with socket.create_connection((domain, 443), timeout=5) as sock:
            with ctx.wrap_socket(sock, server_hostname=domain) as ssock:
                cert = ssock.getpeercert()
                
                info = {
                    "valid": True,
                    "subject": dict(x[0] for x in cert.get("subject", [])),
                    "issuer": dict(x[0] for x in cert.get("issuer", [])),
                    "not_before": cert.get("notBefore"),
                    "not_after": cert.get("notAfter"),
                    "sans": [x[1] for x in cert.get("subjectAltName", [])],
                    "version": cert.get("version"),
                }
                
                # Check expiry
                not_after = datetime.strptime(cert["notAfter"], "%b %d %H:%M:%S %Y %Z")
                info["days_until_expiry"] = (not_after - datetime.utcnow()).days
                
                # Check Let's Encrypt
                issuer = info["issuer"].get("organizationName", "")
                info["is_lets_encrypt"] = "Let's Encrypt" in issuer or "letsencrypt" in issuer.lower()
                
    except Exception as e:
        info["error"] = str(e)
    
    # Cache for 1 hour
    if redis_client:
        await redis_client.setex(cache_key, 3600, json.dumps(info, default=str))
    
    return info

async def check_dns(domain: str) -> Dict[str, Any]:
    """Check DNS records"""
    cache_key = f"dns:{domain}"
    
    if redis_client:
        cached = await redis_client.get(cache_key)
        if cached:
            CACHE_HITS.labels(type="dns").inc()
            return json.loads(cached)
        CACHE_MISSES.labels(type="dns").inc()
    
    import dns.resolver
    import dns.exception
    
    info = {
        "has_a": False,
        "has_aaaa": False,
        "has_mx": False,
        "has_spf": False,
        "has_dmarc": False,
        "has_dkim": False,
        "ns_count": 0,
        "cname_chain": [],
    }
    
    try:
        resolver = dns.resolver.Resolver()
        resolver.timeout = 5
        resolver.lifetime = 5
        
        # A record
        try:
            resolver.resolve(domain, "A")
            info["has_a"] = True
        except dns.exception.DNSException:
            pass
        
        # AAAA
        try:
            resolver.resolve(domain, "AAAA")
            info["has_aaaa"] = True
        except dns.exception.DNSException:
            pass
        
        # MX
        try:
            resolver.resolve(domain, "MX")
            info["has_mx"] = True
        except dns.exception.DNSException:
            pass
        
        # TXT (SPF, DMARC, DKIM)
        try:
            txt_records = resolver.resolve(domain, "TXT")
            for rdata in txt_records:
                txt = str(rdata).strip('"')
                if txt.startswith("v=spf1"):
                    info["has_spf"] = True
                elif txt.startswith("v=DMARC1"):
                    info["has_dmarc"] = True
                elif "v=DKIM1" in txt or "k=rsa" in txt:
                    info["has_dkim"] = True
        except dns.exception.DNSException:
            pass
        
        # NS
        try:
            ns_records = resolver.resolve(domain, "NS")
            info["ns_count"] = len(ns_records)
        except dns.exception.DNSException:
            pass
        
        # CNAME chain
        try:
            current = domain
            visited = set()
            for _ in range(10):
                if current in visited:
                    break
                visited.add(current)
                try:
                    cname = resolver.resolve(current, "CNAME")
                    target = str(cname[0].target).rstrip(".")
                    info["cname_chain"].append(target)
                    current = target
                except dns.exception.DNSException:
                    break
        except Exception:
            pass
            
    except Exception as e:
        info["error"] = str(e)
    
    if redis_client:
        await redis_client.setex(cache_key, 3600, json.dumps(info))
    
    return info

def analyze_content(html: str, domain: str) -> Dict[str, Any]:
    """Analyze HTML content for phishing indicators"""
    results = {
        "brand_keywords": [],
        "suspicious_js": [],
        "phishing_indicators": [],
        "has_login_form": False,
        "has_password_field": False,
        "dlp_violations": [],
        "entropy": calculate_entropy(html),
        "script_count": 0,
        "iframe_count": 0,
    }
    
    if not html:
        return results
    
    html_lower = html.lower()
    
    # Brand keywords
    for brand in BRAND_KEYWORDS:
        if brand in html_lower:
            results["brand_keywords"].append(brand)
    
    # Suspicious JS
    for pattern in COMPILED_JS:
        if pattern.search(html):
            results["suspicious_js"].append(pattern.pattern)
    
    # Phishing indicators
    for pattern in COMPILED_PHISH:
        if pattern.search(html):
            results["phishing_indicators"].append(pattern.pattern)
    
    # Login form detection
    if re.search(r"<input[^>]*type=['\"]password['\"]", html, re.IGNORECASE):
        results["has_password_field"] = True
    if re.search(r"<form[^>]*action=['\"][^'\"]*(login|signin|auth)", html, re.IGNORECASE):
        results["has_login_form"] = True
    
    # Script/iframe counts
    results["script_count"] = len(re.findall(r"<script[^>]*>", html, re.IGNORECASE))
    results["iframe_count"] = len(re.findall(r"<iframe[^>]*>", html, re.IGNORECASE))
    
    # DLP
    for pattern_name, pattern in COMPILED_DLP.items():
        matches = pattern.findall(html)
        if matches:
            results["dlp_violations"].append({
                "type": pattern_name,
                "count": len(matches),
            })
    
    return results

def calculate_reputation_score(domain: str, whois: dict, ssl: dict, dns: dict, content: dict) -> Dict[str, Any]:
    """Calculate reputation score (0-100, higher = more suspicious)"""
    factors = []
    total_weight = 0
    weighted_sum = 0
    
    # Factor 1: Domain Age (weight: 20)
    age_score = 50
    age_desc = "Unknown age"
    if whois.get("creation_date"):
        try:
            from datetime import datetime
            created = datetime.fromisoformat(whois["creation_date"].replace("Z", "+00:00"))
            age_days = (datetime.utcnow() - created.replace(tzinfo=None)).days
            if age_days < 1:
                age_score = 100
            elif age_days < 7:
                age_score = 80
            elif age_days < 30:
                age_score = 60
            elif age_days < 90:
                age_score = 30
            elif age_days < 365:
                age_score = 15
            else:
                age_score = 5
            age_desc = f"Domain age: {age_days} days"
        except:
            age_score = 70
            age_desc = "Could not parse creation date"
    else:
        age_score = 70
        age_desc = "No WHOIS creation date"
    
    factors.append({"name": "domain_age", "weight": 20, "value": age_score, "description": age_desc})
    weighted_sum += age_score * 20
    total_weight += 20
    
    # Factor 2: SSL Certificate (weight: 15)
    ssl_score = 80
    ssl_desc = "No valid SSL"
    if ssl.get("valid"):
        if ssl.get("is_lets_encrypt"):
            ssl_score = 10
            ssl_desc = "Let's Encrypt certificate"
        else:
            ssl_score = 5
            ssl_desc = "Valid commercial certificate"
        
        days = ssl.get("days_until_expiry", 0)
        if days < 0:
            ssl_score = 80
            ssl_desc = "Certificate expired"
        elif days < 14:
            ssl_score = 50
            ssl_desc = "Certificate expiring soon"
    else:
        ssl_score = 80
        ssl_desc = "No valid SSL certificate"
    
    factors.append({"name": "ssl_certificate", "weight": 15, "value": ssl_score, "description": ssl_desc})
    weighted_sum += ssl_score * 15
    total_weight += 15
    
    # Factor 3: DNS Configuration (weight: 15)
    dns_score = 0
    dns_descs = []
    if not dns.get("has_mx"):
        dns_score += 20
        dns_descs.append("no MX record")
    if not dns.get("has_spf"):
        dns_score += 15
        dns_descs.append("no SPF")
    if not dns.get("has_dmarc"):
        dns_score += 15
        dns_descs.append("no DMARC")
    if dns.get("ns_count", 0) < 2:
        dns_score += 15
        dns_descs.append("single nameserver")
    if len(dns.get("cname_chain", [])) > 0:
        dns_score -= 10
        dns_descs.append("hosted on cloud")
    
    dns_score = max(0, min(dns_score, 100))
    factors.append({"name": "dns_configuration", "weight": 15, "value": dns_score, "description": "; ".join(dns_descs) or "DNS normal"})
    weighted_sum += dns_score * 15
    total_weight += 15
    
    # Factor 4: Content Analysis (weight: 20)
    content_score = 0
    content_descs = []
    
    if content.get("has_login_form") and content.get("has_password_field"):
        content_score += 40
        content_descs.append("login form detected")
    
    brands = content.get("brand_keywords", [])
    if brands:
        content_score += len(brands) * 15
        content_descs.append(f"brand keywords: {', '.join(brands)}")
        
        # Brand in content but not domain
        domain_lower = domain.lower()
        legitimate = get_legitimate_domains(brands)
        for brand in brands:
            if not any(brand in d for d in legitimate):
                content_score += 25
                content_descs.append(f"brand '{brand}' in content but not in domain")
    
    if content.get("iframe_count", 0) > 3:
        content_score += 20
        content_descs.append("excessive iframes")
    
    suspicious_js = content.get("suspicious_js", [])
    if suspicious_js:
        content_score += len(suspicious_js) * 10
        content_descs.append(f"suspicious JS patterns: {len(suspicious_js)}")
    
    content_score = min(content_score, 100)
    factors.append({"name": "content_analysis", "weight": 20, "value": content_score, "description": "; ".join(content_descs) or "Content normal"})
    weighted_sum += content_score * 20
    total_weight += 20
    
    # Factor 5: WHOIS Privacy (weight: 10)
    if whois.get("privacy_protected"):
        factors.append({"name": "whois_privacy", "weight": 10, "value": 30, "description": "WHOIS privacy protection enabled"})
        weighted_sum += 30 * 10
        total_weight += 10
    
    # Calculate final score
    score = weighted_sum / total_weight if total_weight > 0 else 50
    
    # Risk level
    if score >= 80:
        risk_level = "critical"
    elif score >= 60:
        risk_level = "high"
    elif score >= 40:
        risk_level = "medium"
    elif score >= 20:
        risk_level = "low"
    else:
        risk_level = "clean"
    
    return {
        "score": round(score, 1),
        "risk_level": risk_level,
        "factors": factors,
    }

# =============================================================================
# API ENDPOINTS
# =============================================================================

@app.get("/health", response_model=HealthResponse)
async def health():
    """Health check"""
    redis_ok = False
    if redis_client:
        try:
            await redis_client.ping()
            redis_ok = True
        except:
            pass
    
    opa_ok = False
    if http_client:
        try:
            resp = await http_client.get(f"{opa_url}/health", timeout=2)
            opa_ok = resp.status_code == 200
        except:
            pass
    
    cache_size = 0
    if redis_client:
        try:
            info = await redis_client.info("memory")
            cache_size = info.get("used_memory", 0)
        except:
            pass
    
    return HealthResponse(
        status="healthy" if redis_ok else "degraded",
        redis=redis_ok,
        opa=opa_ok,
        cache_size=cache_size,
        uptime_seconds=time.time() - START_TIME,
    )

@app.get("/metrics")
async def metrics():
    """Prometheus metrics"""
    return Response(content=generate_latest(), media_type="text/plain")

@app.post("/analyze", response_model=AnalyzeResponse)
async def analyze(request: AnalyzeRequest, background_tasks: BackgroundTasks):
    """Analyze a URL for phishing/content threats"""
    REQUEST_COUNT.labels(endpoint="analyze", status="started").inc()
    start = time.time()
    
    url = str(request.url)
    domain = extract_domain(url)
    
    # Check cache
    cache_key = f"analyze:{domain}"
    if not request.force_refresh and redis_client:
        cached = await redis_client.get(cache_key)
        if cached:
            CACHE_HITS.labels(type="analyze").inc()
            data = json.loads(cached)
            data["cached"] = True
            REQUEST_COUNT.labels(endpoint="analyze", status="cached").inc()
            REQUEST_LATENCY.labels(endpoint="analyze").observe(time.time() - start)
            REPUTATION_SCORE.labels(domain=domain).set(data["score"])
            return AnalyzeResponse(**data)
    
    CACHE_MISSES.labels(type="analyze").inc()
    
    # Run analyses in parallel
    html = request.html
    if not html:
        html = await fetch_html(url)
    
    whois_task = asyncio.create_task(get_whois_info(domain))
    ssl_task = asyncio.create_task(analyze_ssl(domain))
    dns_task = asyncio.create_task(check_dns(domain))
    
    whois = await whois_task
    ssl = await ssl_task
    dns = await dns_task
    
    content = analyze_content(html, domain) if html else {}
    
    # Calculate reputation
    reputation = calculate_reputation_score(domain, whois, ssl, dns, content)
    
    # Build response
    response_data = {
        "domain": domain,
        "url": url,
        "score": reputation["score"],
        "risk_level": reputation["risk_level"],
        "factors": reputation["factors"],
        "details": {
            "domain_age_days": whois.get("creation_date"),
            "ssl_certificate": ssl,
            "dns_records": dns,
            "content_analysis": content,
            "whois_info": whois,
        },
        "timestamp": datetime.utcnow().isoformat() + "Z",
        "cached": False,
    }
    
    # Cache for 4 hours
    if redis_client:
        await redis_client.setex(cache_key, 14400, json.dumps(response_data, default=str))
    
    # Update metrics
    REQUEST_COUNT.labels(endpoint="analyze", status="completed").inc()
    REQUEST_LATENCY.labels(endpoint="analyze").observe(time.time() - start)
    REPUTATION_SCORE.labels(domain=domain).set(reputation["score"])
    
    return AnalyzeResponse(**response_data)

@app.post("/analyze/batch")
async def analyze_batch(request: BatchAnalyzeRequest):
    """Analyze multiple URLs"""
    results = []
    for url in request.urls:
        try:
            result = await analyze(AnalyzeRequest(url=url))
            results.append(result)
        except Exception as e:
            results.append({"url": str(url), "error": str(e)})
    return {"results": results}

@app.get("/cache/stats")
async def cache_stats():
    """Get cache statistics"""
    if not redis_client:
        return {"error": "Redis not available"}
    
    try:
        info = await redis_client.info("memory")
        keyspace = await redis_client.info("keyspace")
        return {
            "used_memory": info.get("used_memory_human"),
            "used_memory_peak": info.get("used_memory_peak_human"),
            "keyspace": keyspace,
            "connected_clients": info.get("connected_clients"),
        }
    except Exception as e:
        return {"error": str(e)}

@app.post("/cache/clear")
async def clear_cache():
    """Clear analysis cache"""
    if not redis_client:
        return {"error": "Redis not available"}
    
    try:
        keys = await redis_client.keys("analyze:*")
        if keys:
            await redis_client.delete(*keys)
        return {"cleared": len(keys)}
    except Exception as e:
        return {"error": str(e)}

# =============================================================================
# MAIN
# =============================================================================

if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="0.0.0.0", port=8000)







