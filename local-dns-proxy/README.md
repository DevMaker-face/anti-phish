# Anti-Phish DNS Proxy (Local Device Protection)

A standalone DNS proxy that runs on your laptop/desktop/mobile to block phishing domains locally. Works anywhere - coffee shops, hotels, airports, no home network required.

## Features

- **Zero-dependency protection**: Runs locally on your device
- **Threat intelligence feeds**: PhishTank, OpenPhish, URLhaus, Abuse.ch (auto-updated every 6h)
- **Heuristic detection**: Punycode, brand impersonation, suspicious TLDs, entropy analysis
- **Reputation Engine**: Infers legitimacy of UNKNOWN domains using multiple signals:
  - Domain age (WHOIS/RDAP)
  - SSL certificate analysis
  - DNS configuration (MX, SPF, DMARC, DKIM, nameservers)
  - Content analysis (login forms, brand keywords, suspicious JS)
  - WHOIS privacy protection detection
- **Cross-platform**: Linux, macOS, Windows (ARM64/AMD64)
- **System integration**: Auto-configures system DNS, installs as service
- **Privacy-first**: No logging to external servers, all processing local
- **Lightweight**: ~5MB binary, ~10MB RAM

## Quick Install

### Linux/macOS (one-liner)
```bash
curl -fsSL https://raw.githubusercontent.com/yourusername/anti-phish/main/local-dns-proxy/scripts/install.sh | bash
```

### Windows (PowerShell as Admin)
```powershell
irm https://raw.githubusercontent.com/yourusername/anti-phish/main/local-dns-proxy/scripts/install.ps1 | iex
```

### Manual Install
```bash
# Download binary for your platform
# Linux AMD64:
curl -fsSL https://github.com/yourusername/anti-phish/releases/latest/download/antiphish-dns_linux_amd64 -o /usr/local/bin/antiphish-dns
chmod +x /usr/local/bin/antiphish-dns

# Run once to test
antiphish-dns -test

# Install as service
sudo antiphish-dns -install
```

## How It Works

```
Your App/Browser
       │
       ▼
┌──────────────────┐
│  System DNS      │  ◄── Configured to 127.0.0.1:5353
│  (resolv.conf,   │
│   NetworkManager,│
│   systemd-resolved)         │
└────────┬─────────┘
         │ DNS Query
         ▼
┌──────────────────────────────────────────┐
│  antiphish-dns (local proxy)             │
│  1. Check whitelist                      │
│  2. Check threat intel blocklists        │
│  3. Run fast heuristics                  │
│  4. Reputation Engine (unknown domains)  │
│     • Domain age (WHOIS)                 │
│     • SSL certificate                    │
│     • DNS configuration                  │
│     • Page content analysis              │
└────────┬─────────────────────────────────┘
         │
    ┌────┴────┐
    │         │
 Allow     Block
    │         │
    ▼         ▼
 Upstream  NXDOMAIN
 (1.1.1.1) (blocked)
```

## Reputation Engine (Legitimacy Inference)

The reputation engine scores **unknown domains** (not in blocklists) from 0-100:

| Score | Risk Level | Action |
|-------|------------|--------|
| 0-20 | Clean | Allow |
| 20-40 | Low | Allow |
| 40-60 | Medium | Warn (log) |
| 60-80 | High | Block* |
| 80-100 | Critical | Block |

*Configurable via `block_threshold` (default 70)

### Scoring Factors (weighted)

| Factor | Weight | What it checks |
|--------|--------|----------------|
| **Domain Age** | 20% | WHOIS creation date: <1d=100, <7d=80, <30d=60, <90d=30, <1y=15, >1y=5 |
| **SSL Certificate** | 15% | Self-signed=90, expired=80, expiring soon=50, Let's Encrypt=10, valid commercial=5, weak key=+20, no CT logs=+10 |
| **DNS Configuration** | 15% | No MX=20, no SPF=15, no DMARC=15, single NS=15, fast flux=50, cloud hosting=-10 |
| **Content Analysis** | 20% | Login form=40, brand keywords=15 each, excessive iframes=20, suspicious JS=10 each, brand in content not domain=25 |
| **WHOIS Privacy** | 10% | Privacy protection=30 |
| **Registrar** | 5% | Common disposable domain registrars=10 |

### Example: New phishing domain `paypal-security-update.xyz`

1. **Blocklist**: Not yet listed (too new)
2. **Heuristics**: `.xyz` TLD + "paypal" in subdomain → **BLOCKED**
3. **If heuristics missed it**: Reputation engine analyzes:
   - Domain age: 2 days → **80 points** (weight 20% = 16)
   - SSL: Let's Encrypt, valid → **10 points** (weight 15% = 1.5)
   - DNS: No MX, no SPF, no DMARC, single NS → **50 points** (weight 15% = 7.5)
   - Content: Login form + "paypal" brand + suspicious JS → **85 points** (weight 20% = 17)
   - WHOIS: Privacy protected → **30 points** (weight 10% = 3)
   - **Total: ~45/100** → Medium risk (warn)
   
   If content check confirms phishing: **70+** → **BLOCKED**

## Configuration

Config file: `~/.config/antiphish-dns/config.yaml` (auto-created on first run)

### Reputation Engine Settings

```yaml
reputation:
  enabled: true
  block_threshold: 70      # Score >= 70 = block (0-100)
  warn_threshold: 40       # Score >= 40 = warn
  cache_ttl_hours: 4       # Cache TTL for reputation scores
  enable_whois: true       # Check domain age via RDAP
  enable_ssl_check: true   # Analyze SSL certificate
  enable_dns_analysis: true # Check DNS config (MX, SPF, DMARC, etc)
  enable_content_check: true # Fetch and analyze page content
  min_domain_age_days: 30
  max_domain_age_days: 3650
```

### Tuning for Your Needs

| Use Case | block_threshold | Notes |
|----------|-----------------|-------|
| **Paranoid** | 50 | Blocks more, more false positives |
| **Balanced** | 70 | Default, good balance |
| **Permissive** | 85 | Only blocks obvious threats |

Disable individual checks if needed:
```yaml
reputation:
  enable_content_check: false  # Disable HTTP fetching (faster, less accurate)
  enable_whois: false          # Disable WHOIS (faster, less accurate)
```

## Commands

```bash
# Run in foreground (for testing)
antiphish-dns

# Test config and exit
antiphish-dns -test

# Test reputation for a domain
antiphish-dns -rep-test suspicious-domain.xyz

# Show service status
antiphish-dns -status

# Install as system service (auto-starts on boot)
sudo antiphish-dns -install

# Uninstall service
sudo antiphish-dns -uninstall

# Custom config
antiphish-dns -config /path/to/config.yaml
```

## Service Management

| OS | Commands |
|----|----------|
| **Linux (systemd)** | `systemctl start|stop|restart|status antiphish-dns`<br>`journalctl -u antiphish-dns -f` |
| **macOS (launchd)** | `sudo launchctl start|stop com.antiphish.dns`<br>`tail -f /var/log/antiphish-dns.log` |
| **Windows** | `sc start|stop|query AntiPhishDNS`<br>Event Viewer → Windows Logs → Application |

## Testing

```bash
# Run test suite
./scripts/test.sh

# Manual tests
dig @127.0.0.1 -p 5353 google.com          # Should resolve
dig @127.0.0.1 -p 5353 test.xyz             # Should be NXDOMAIN
dig @127.0.0.1 -p 5353 paypal.evil.top      # Should be NXDOMAIN
dig @127.0.0.1 -p 5353 xn--pple-43a.com     # Should be NXDOMAIN (punycode)

# Test reputation engine
antiphish-dns -rep-test newsite.xyz
antiphish-dns -rep-test github.com
```

## Reputation Test Output Example

```bash
$ antiphish-dns -rep-test paypal-security.xyz

{
  "domain": "paypal-security.xyz",
  "score": 78.5,
  "risk_level": "high",
  "factors": [
    {
      "name": "domain_age",
      "weight": 20,
      "value": 80,
      "description": "Domain age: 3 days"
    },
    {
      "name": "ssl_certificate",
      "weight": 15,
      "value": 10,
      "description": "Let's Encrypt certificate"
    },
    {
      "name": "dns_configuration",
      "weight": 15,
      "value": 50,
      "description": "no MX record; no SPF; no DMARC; single nameserver"
    },
    {
      "name": "content_analysis",
      "weight": 20,
      "value": 85,
      "description": "login form detected; brand keywords: paypal; suspicious JS patterns: 2; brand 'paypal' in content but not in domain"
    },
    {
      "name": "whois_privacy",
      "weight": 10,
      "value": 30,
      "description": "WHOIS privacy protection enabled"
    }
  ],
  "details": {
    "domain_age_days": 3,
    "ssl_certificate": {
      "valid": true,
      "issuer": "Let's Encrypt",
      "days_until_expiry": 85,
      "is_lets_encrypt": true
    },
    "dns_records": {
      "has_mx": false,
      "has_spf": false,
      "has_dmarc": false,
      "ns_count": 1
    },
    "content_analysis": {
      "has_login_form": true,
      "brand_keywords": ["paypal"],
      "suspicious_patterns": ["eval(", "document.write("]
    },
    "whois_info": {
      "privacy_protected": true,
      "registrar": "NameCheap"
    }
  },
  "computed_at": "2024-01-15T10:30:00Z",
  "expires_at": "2024-01-15T14:30:00Z",
  "is_blocked": true,
  "block_reason": "domain_age (Domain age: 3 days); dns_configuration (no MX record; no SPF; no DMARC; single nameserver); content_analysis (login form detected; brand keywords: paypal; suspicious JS patterns: 2; brand 'paypal' in content but not in domain)"
}
```

## Building from Source

```bash
# Prerequisites: Go 1.22+
cd local-dns-proxy

# Build for current platform
go build -ldflags="-s -w" -o antiphish-dns ./cmd

# Cross-compile all platforms
./scripts/build.sh

# Binaries in dist/
```

## Threat Feeds (Auto-updated)

| Feed | Source | Update | Type |
|------|--------|--------|------|
| PhishTank | Community verified | 6h | CSV |
| OpenPhish | Real-time | 6h | TXT |
| URLhaus | Malware URLs | 1h | CSV |
| Abuse.ch FeodoTracker | Botnet C2 | 1h | CSV |

Entries expire after 24h. Feeds refresh every hour.

## Heuristics Detection (Fast Path)

Blocks immediately without reputation check:

1. **Punycode/homograph**: `xn--pple-43a.com` (looks like apple.com)
2. **Brand in subdomain**: `paypal.verify.evil.xyz` (not paypal.com)
3. **Suspicious TLDs**: `.xyz`, `.top`, `.loan`, `.click`, `.ml`, `.cf`, `.tk`, `.ga`...
4. **High entropy**: `a1b2c3d4.random.com` (algorithmically generated)
5. **Excessive depth**: `a.b.c.d.e.f.evil.com` (>5 levels)
6. **IP as hostname**: `http://192.168.1.1/login`
7. **URL shorteners**: bit.ly, tinyurl.com, etc.

## Whitelisting

Add trusted domains to config:
```yaml
whitelist:
  - "mycompany.com"
  - "internal.corp"
```

Subdomains are automatically whitelisted (`api.mycompany.com` → allowed).

## Logging

Blocked domains logged by default:
```
BLOCKED: paypal.verify.evil.xyz (query: paypal.verify.evil.xyz.) reason: heuristic
BLOCKED: newsite.xyz (query: newsite.xyz.) reason: reputation:78
```

Enable `allowed_log: true` to log all queries (verbose).

## Privacy

- **No external API calls** for DNS resolution (only for feed updates + reputation checks)
- **No query logging** to external servers
- **Local processing only** - feeds downloaded, processed locally
- **Reputation checks** only for domains not in blocklists/whitelist
- **Redis optional** - only for caching, works fine without

## Troubleshooting

### DNS not working after install
```bash
# Check service
systemctl status antiphish-dns

# Check logs
journalctl -u antiphish-dns -n 50

# Test manually
antiphish-dns -test
```

### System DNS not auto-configured
```bash
# Check config
grep auto_configure_dns ~/.config/antiphish-dns/config.yaml

# Manually set DNS to 127.0.0.1
# Linux: NetworkManager / systemd-resolved / resolv.conf
# macOS: networksetup -setdnsservers "Wi-Fi" 127.0.0.1
# Windows: netsh interface ipv4 set dns "Wi-Fi" static 127.0.0.1
```

### Reputation engine too slow
```yaml
reputation:
  enable_content_check: false  # Disable HTTP fetching
  enable_whois: false          # Disable WHOIS
  cache_ttl_hours: 24          # Increase cache TTL
```

### High CPU/memory
- Disable Redis if not needed (`enabled: false`)
- Reduce blocklist refresh frequency
- Check for DNS loops (upstream pointing to proxy)

## Uninstall

```bash
# Linux/macOS
sudo antiphish-dns -uninstall

# Windows (PowerShell Admin)
sc stop AntiPhishDNS
sc delete AntiPhishDNS
rm "C:\Program Files\antiphish-dns\antiphish-dns.exe"
rm "$env:APPDATA\antiphish-dns"

# Config
rm -rf ~/.config/antiphish-dns
```

## License

MIT

## Contributing

1. Add new threat feeds in `config.yaml`
2. Improve heuristics in `cmd/main.go`
3. Enhance reputation engine in `internal/reputation/engine.go`
4. Test with `./scripts/test.sh`
5. Submit PR
