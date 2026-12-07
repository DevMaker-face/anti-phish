# Mini-SWG: Personal Secure Web Gateway

A lightweight, self-hosted Secure Web Gateway (SWG) implementing enterprise-grade anti-phishing protection for personal use. Runs on a laptop, Raspberry Pi, or small VPS.

## 🎯 What It Does

| Layer | Protection | Technology |
|-------|------------|------------|
| **DNS** | Blocks malicious domains via threat feeds + heuristics | CoreDNS + custom Go proxy |
| **TLS** | Full MITM inspection with certificate validation | mitmproxy + custom CA |
| **Content** | Phishing detection, brand impersonation, DLP | FastAPI + ML/Regex |
| **Policy** | Context-aware allow/deny/isolate/challenge | OPA (Rego) |
| **Intel** | Auto-updating threat feeds (PhishTank, URLhaus, etc.) | Go sync service |
| **Observability** | Metrics, logs, dashboards, alerts | Prometheus + Grafana + Loki |

## 🏗️ Architecture

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                           YOUR DEVICE                                       │
│                                                                             │
│  ┌──────────────┐  ┌──────────────┐  ┌──────────────┐  ┌──────────────┐   │
│  │   Browser    │  │   Apps/CLI   │  │   System     │  │   Email      │   │
│  │   (HTTP)     │  │   (DNS)      │  │   Updates    │  │   Client     │   │
│  └──────┬───────┘  └──────┬───────┘  └──────┬───────┘  └──────┬───────┘   │
│         │                 │                 │                 │           │
│         ▼                 ▼                 ▼                 ▼           │
│  ┌─────────────────────────────────────────────────────────────────────┐   │
│  │                    MINI-SWG STACK                                   │   │
│  │                                                                     │   │
│  │  ┌──────────┐  ┌──────────┐  ┌──────────┐  ┌──────────┐          │   │
│  │  │  DNS     │  │  TLS     │  │  Content │  │  Policy  │          │   │
│  │  │  Proxy   │──│  Proxy   │──│  API     │──│  Engine  │          │   │
│  │  │(5353)    │  │(8080)    │  │(8000)    │  │(OPA)     │          │   │
│  │  └────┬─────┘  └────┬─────┘  └────┬─────┘  └────┬─────┘          │   │
│  │       │             │             │             │                 │   │
│  │       └─────────────┼─────────────┼─────────────┘                 │   │
│  │                     ▼             ▼                               │   │
│  │            ┌────────────────────────┐                             │   │
│  │            │   Threat Intelligence  │                             │   │
│  │            │   (Auto-updated feeds) │                             │   │
│  │            └────────────────────────┘                             │   │
│  │                     │                                             │   │
│  │                     ▼                                             │   │
│  │            ┌────────────────────────┐                             │   │
│  │            │   Redis Cache + Data   │                             │   │
│  │            └────────────────────────┘                             │   │
│  └─────────────────────────────────────────────────────────────────────┘   │
│                                    │                                        │
│         ┌──────────────────────────┼──────────────────────────┐           │
│         ▼                          ▼                          ▼           │
│  ┌───────────────┐         ┌───────────────┐         ┌───────────────┐  │
│  │  Prometheus   │         │   Grafana     │         │    Loki       │  │
│  │  (Metrics)    │         │  (Dashboards) │         │  (Logs)       │  │
│  └───────────────┘         └───────────────┘         └───────────────┘  │
└─────────────────────────────────────────────────────────────────────────────┘
```

## 🚀 Quick Start

### Prerequisites
- Docker 20.10+
- Docker Compose 2.0+
- 2GB+ RAM, 2+ CPU cores
- Linux/macOS/Windows (WSL2)

### One-Line Install
```bash
git clone https://github.com/yourusername/anti-phish.git
cd anti-phish/mini-swg
./scripts/setup.sh
```

### What Gets Installed
```
mini-swg/
├── docker-compose.yml          # Full stack orchestration
├── .env                        # Environment config (edit me!)
├── scripts/
│   ├── setup.sh               # One-line installer
│   └── stop.sh                # Stop/restart/clean
├── policies/                   # OPA Rego policies
├── mitmproxy/                  # TLS proxy config + scripts
├── content-api/                # FastAPI analysis service
├── threat-sync/                # Threat feed synchronizer
├── coredns/                    # DNS server config
├── prometheus/                 # Metrics + alerting rules
├── grafana/                    # Dashboards + provisioning
├── loki/                       # Log aggregation
├── promtail/                   # Log shipper
└── alertmanager/               # Alert routing
```

## ⚙️ Configuration

### 1. Environment Variables (`.env`)
```bash
# SMTP for email alerts
SMTP_PASSWORD=your-app-password

# External API keys (optional but recommended)
VIRUSTOTAL_API_KEY=your-key
ABUSE_CH_API_KEY=your-key

# Grafana admin password
GF_SECURITY_ADMIN_PASSWORD=your-secure-password
```

### 2. OPA Policies (`policies/`)
- `phishing.rego` - Main anti-phishing decisions
- `network.rego` - Egress control (ZTNA-style)
- `device.rego` - Device posture assessment

### 3. Threat Feeds (`threat-sync/config.yaml`)
```yaml
feeds:
  - name: "phishtank"
    url: "https://data.phishtank.com/data/online-valid.csv"
    enabled: true
  - name: "urlhaus"
    url: "https://urlhaus.abuse.ch/downloads/csv_online/"
    enabled: true
  # Add custom feeds...
```

### 4. Certificate Pinning Exceptions (`mitmproxy/config.yaml`)
```yaml
pinning_exceptions:
  - "login.microsoftonline.com"
  - "accounts.google.com"
  - "*.bankofamerica.com"
  # Add your banking/financial domains
```

## 🔧 Usage

### Start/Stop
```bash
./scripts/stop.sh stop      # Stop stack
./scripts/stop.sh restart   # Restart stack
./scripts/stop.sh clean     # Full cleanup (removes data)
./scripts/stop.sh logs      # Follow all logs
./scripts/stop.sh logs mitmproxy  # Follow specific service
```

### Configure Your System

#### Option A: System Proxy (All Traffic)
```bash
# Linux (GNOME/KDE)
gsettings set org.gnome.system.proxy mode 'manual'
gsettings set org.gnome.system.proxy.http host 'localhost'
gsettings set org.gnome.system.proxy.http port 8080
gsettings set org.gnome.system.proxy.https host 'localhost'
gsettings set org.gnome.system.proxy.https port 8080

# macOS
networksetup -setwebproxy "Wi-Fi" localhost 8080
networksetup -setsecurewebproxy "Wi-Fi" localhost 8080

# Windows (PowerShell Admin)
Set-ItemProperty -Path "HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings" -Name ProxyServer -Value "localhost:8080"
Set-ItemProperty -Path "HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings" -Name ProxyEnable -Value 1
```

#### Option B: Browser Only (Recommended for Testing)
- Firefox: Settings → Network Settings → Manual proxy: localhost:8080
- Chrome/Edge: System proxy settings (same as OS)
- Proxy SwitchyOmega extension for per-site rules

#### Option C: DNS Only (Lightweight)
```bash
# Set DNS to localhost:5353
# Linux: resolvectl dns "" 127.0.0.1
# macOS: networksetup -setdnsservers "Wi-Fi" 127.0.0.1
# Windows: netsh interface ipv4 set dns "Wi-Fi" static 127.0.0.1
```

### Trust the CA Certificate
**Required for TLS inspection to work without browser warnings.**

```bash
# Linux (system-wide)
sudo cp mitmproxy/ca/mitmproxy-ca.pem /usr/local/share/ca-certificates/mini-swg-ca.crt
sudo update-ca-certificates

# Linux (Firefox only - uses own store)
# Firefox → Settings → Certificates → Authorities → Import mitmproxy-ca.pem

# macOS
sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain mitmproxy/ca/mitmproxy-ca.pem

# Windows (PowerShell Admin)
Import-Certificate -FilePath mitmproxy\ca\mitmproxy-ca.pem -CertStoreLocation Cert:\LocalMachine\Root

# Android
# Settings → Security → Encryption & credentials → Install a certificate → CA certificate
```

## 📊 Dashboards

Access Grafana at **http://localhost:3000** (admin / miniswg123)

Pre-built dashboards:
- **Mini-SWG Overview** - Service health, request rates, policy decisions
- **DNS Proxy** - Query volume, block rates, upstream latency
- **TLS Proxy** - Connection counts, TLS versions, cert validation
- **Content Analysis** - Risk distributions, brand impersonation, DLP
- **Threat Intel** - Feed sync status, indicator counts, new indicators
- **System** - Container resources, Redis, Loki logs

## 🔍 Policy Decisions

The OPA engine returns one of:

| Action | Meaning | When |
|--------|---------|------|
| `allow` | Permit connection | Known good, low risk, healthy device |
| `warn` | Allow but log/notify | Medium risk, privacy-protected WHOIS |
| `challenge` | Require step-up auth | Sensitive resource, weak MFA |
| `isolate` | Redirect to RBI | Suspicious, new domain, unhealthy device |
| `deny` | Block completely | Blocklist match, critical risk, invalid TLS |

### Example Decision Flow
```
User visits paypal-security.xyz
    │
    ▼
DNS Proxy: Not in blocklist
    │
    ▼
TLS Proxy: Intercepts HTTPS
    │
    ▼
Content API: Analyzes page
    │  - Domain age: 2 days
    │  - Brand "paypal" in content but not domain
    │  - Login form detected
    │  - Suspicious JS patterns
    │
    ▼
OPA Policy: Scores 78 (High risk)
    │
    ▼
Decision: ISOLATE → Redirect to safe viewer
```

## 📈 Threat Intelligence

### Built-in Feeds (Auto-updated hourly)
| Feed | Type | Update | Indicators |
|------|------|--------|------------|
| PhishTank | Verified phishing | 6h | ~50k domains |
| OpenPhish | Real-time phishing | 6h | ~20k URLs |
| URLhaus | Malware URLs | 1h | ~100k URLs |
| Abuse.ch Feodo | Botnet C2 IPs | 1h | ~5k IPs |
| Abuse.ch SSLBL | Malicious SSL IPs | 1h | ~3k IPs |
| AlienVault OTX | IP reputation | 6h | ~100k IPs |

### Adding Custom Feeds
```yaml
# threat-sync/config.yaml
feeds:
  - name: "my-private-feed"
    url: "https://internal.example.com/feed.json"
    format: "json"
    indicator_field: "ioc_value"
    type_field: "ioc_type"
    headers:
      Authorization: "Bearer ${MY_API_KEY}"
    enabled: true
    tags: ["internal", "custom"]
```

## 🛡️ DLP Rules

Built-in patterns detected in HTTP traffic:

| Rule | Pattern | Severity | Action |
|------|---------|----------|--------|
| Credit Cards | Luhn-validated | Critical | Block |
| AWS Keys | AKIA... | Critical | Block |
| GitHub Tokens | gh[pousr]_... | Critical | Block |
| Private Keys | -----BEGIN ... KEY----- | Critical | Block |
| JWT Tokens | eyJ... | High | Warn |
| SSN | XXX-XX-XXXX | High | Block |
| Internal IPs | 10.x, 172.16-31.x, 192.168.x | Low | Log |

## 📝 Logging & Forensics

### Structured Logs (Loki)
```bash
# Query examples in Grafana/Loki
{job="mitmproxy"} |= "BLOCKED"
{job="dns-proxy"} |= "NXDOMAIN"
{job="content-api"} | json | risk_level="critical"
```

### Export for Analysis
```bash
# Export blocked domains
curl -s "http://localhost:9090/api/v1/query?query=dns_proxy_blocked_total" | jq .

# Export HAR from mitmproxy
# UI: http://localhost:8081 → Flows → Export HAR
```

## 🔒 Hardening Checklist

- [ ] Change default Grafana password (`.env`)
- [ ] Configure SMTP for alerts
- [ ] Add API keys for VirusTotal, Abuse.ch
- [ ] Review certificate pinning exceptions
- [ ] Enable `content_check` for high-risk categories only
- [ ] Set up log rotation for Loki
- [ ] Backup Redis data periodically
- [ ] Monitor disk space (logs + metrics)
- [ ] Test disaster recovery (restore from backup)

## 🧪 Testing

```bash
# Test DNS blocking
dig @localhost -p 5353 test.xyz          # Should be NXDOMAIN
dig @localhost -p 5353 google.com        # Should resolve

# Test TLS proxy
curl -x localhost:8080 http://httpbin.org/get
curl -x localhost:8080 https://httpbin.org/get

# Test content analysis
curl -X POST http://localhost:8000/analyze \
  -H "Content-Type: application/json" \
  -d '{"url": "http://example.com"}'

# Test OPA policy
curl -X POST http://localhost:8181/v1/data/antiphish/decision \
  -H "Content-Type: application/json" \
  -d '{"input": {"dns": {"domain": "test.xyz", "blocked": true}, "reputation": {"score": 80}}}'
```

## 📦 Deployment Options

### Raspberry Pi 4 (4GB+)
```bash
# ARM64 images built automatically
docker-compose up -d
# Expect ~500MB RAM, 1-2 CPU cores used
```

### VPS (DigitalOcean, Linode, Hetzner)
```bash
# 2GB RAM, 1 vCPU minimum
# Expose only necessary ports (3000, 9090 behind auth)
# Use Tailscale for secure admin access
```

### Laptop (Development)
```bash
# Run subset for testing
docker-compose up -d redis opa coredns dns-proxy content-api threat-sync
```

## 🤝 Extending

### Custom OPA Policy
```rego
# policies/custom.rego
package antiphish

deny_reasons[reason] {
    input.dns.domain endswith ".mycompany.internal"
    not input.identity.groups contains "employees"
    reason := "Internal domain access restricted to employees"
}
```

### Custom Content Analysis
```python
# content-api/app/custom_analyzer.py
class CustomAnalyzer:
    async def analyze(self, html: str, domain: str) -> dict:
        # Your ML model, YARA rules, etc.
        return {"custom_score": 0.95, "labels": ["phishing", "brand-abuse"]}
```

### Custom Threat Feed
```go
// threat-sync/custom_feed.go
func (s *Syncer) parseCustomFeed(data []byte) []ThreatIndicator {
    // Parse your proprietary format
}
```

## 🐛 Troubleshooting

### Common Issues

| Issue | Solution |
|-------|----------|
| `mitmproxy` cert errors | Re-import CA, check pinning exceptions |
| High CPU | Disable `content_check` in `config.yaml`, reduce log level |
| DNS not resolving | Check `coredns` logs, verify upstream DNS |
| OPA decisions slow | Increase OPA memory, check policy complexity |
| Redis OOM | Reduce cache TTL, increase `maxmemory` |
| Grafana no data | Verify Prometheus targets up, check scrape config |

### Debug Commands
```bash
# Service logs
docker-compose logs -f mitmproxy --tail 100

# Check OPA policies
curl http://localhost:8181/v1/policies

# Redis keys
docker-compose exec redis redis-cli KEYS "threat:*"

# Test DNS proxy
dig @localhost -p 5353 example.com +short

# Prometheus targets
curl http://localhost:9090/api/v1/targets
```

## 📄 License

MIT License - See LICENSE file.

## 🙏 Acknowledgments

- [OPA](https://www.openpolicyagent.org/) - Policy engine
- [mitmproxy](https://mitmproxy.org/) - TLS proxy
- [CoreDNS](https://coredns.io/) - DNS server
- [PhishTank](https://www.phishtank.com/), [URLhaus](https://urlhaus.abuse.ch/), [Abuse.ch](https://abuse.ch/) - Threat feeds
- [Prometheus](https://prometheus.io/), [Grafana](https://grafana.com/), [Loki](https://grafana.com/oss/loki/) - Observability

---

**Built for personal privacy and security. Not a replacement for enterprise SWG.**
