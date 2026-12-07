# Changelog

All notable changes to Mini-SWG will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [1.0.0] - 2024-12-07

### 🚀 Features
- **Core DNS Proxy** - Go-based DNS proxy with blocklist integration (PhishTank, OpenPhish, URLhaus, Abuse.ch)
- **Heuristic Detection** - Punycode, brand impersonation, suspicious TLDs, entropy analysis, subdomain depth
- **Reputation Engine** - Multi-factor scoring (WHOIS age, SSL cert, DNS config, content analysis, WHOIS privacy)
- **TLS/SSL Inspection** - mitmproxy-based MITM with certificate pinning exceptions for banking/updates
- **Content Analysis API** - FastAPI service with WHOIS, SSL, DNS, HTML analysis, DLP patterns
- **Threat Intelligence Sync** - Go service auto-syncing 7 feeds (PhishTank, OpenPhish, URLhaus, Abuse.ch Feodo/SSLBL, AlienVault OTX)
- **Policy Engine** - OPA (Rego) with allow/deny/isolate/challenge/warn decisions
- **Multi-Channel Alerting** - 10+ channels (Telegram, Email, Discord, Slack, Pushover, Gotify, ntfy, Matrix, OpsGenie, PagerDuty)
- **Observability Stack** - Prometheus, Grafana (6 dashboards), Loki, Promtail, Alertmanager
- **Cross-Platform Installers** - Linux/macOS (setup.sh), Windows (install-windows.ps1), Android Termux (install-termux.sh)
- **LAN Deployment** - Auto-config for Raspberry Pi/VPS with systemd service
- **Docker Images** - Multi-arch (amd64/arm64) on ghcr.io

### 🔒 Security
- Certificate Transparency log validation
- DLP patterns (credit cards, AWS keys, GitHub tokens, private keys, JWT, SSN)
- Certificate pinning exceptions for banking/financial/updates
- OPA policies with device posture, identity strength, network trust
- Mute timings for maintenance windows

### 📦 Infrastructure
- Docker Compose orchestration (14 services)
- CoreDNS with RPZ and DoH support
- Redis caching with TTL
- Automated threat feed updates (hourly)
- Prometheus metrics with 25 alerting rules
- Grafana dashboards (7 pre-built)
- Loki log aggregation with Promtail
- Automated CI/CD with GitHub Actions

### 📱 Platform Support
- Linux (systemd)
- macOS (launchd)
- Windows (sc.exe service)
- Android Termux (proot-distro compatible)
- Raspberry Pi 4 (ARM64)
- Docker multi-arch (amd64/arm64)

### 📚 Documentation
- QUICKSTART.md (5-min setup)
- ALERTING.md (complete multi-channel guide)
- RELEASE_NOTES.md (this file)
- CONTRIBUTING.md
- Comprehensive README

---

## [Unreleased]

### Planned for v1.1.0
- **Remote Browser Isolation (RBI)** - Integration with browserless/chrome
- **ML-based Phishing Detection** - ONNX/TensorFlow Lite models
- **YARA Rules Integration** - For content scanning
- **SAML/OIDC Integration** - For enterprise identity
- **WebSocket Inspection** - For real-time apps
- **GraphQL API** - For custom integrations
- **Mobile Apps** - iOS/Android companion apps
- **Threat Sharing** - MISP/STIX/TAXII export

### Planned for v1.2.0
- **Distributed Deployment** - Multi-node with consensus
- **Advanced ML** - Transformer-based URL classification
- **Auto-Remediation** - Auto-block + user notification
- **Compliance Reports** - SOC2/ISO27001/NIST mappings

---

## Version History Format

- **Major** - Breaking changes, architecture changes
- **Minor** - New features, backward compatible
- **Patch** - Bug fixes, security fixes, documentation

For detailed commit history, see [GitHub Commits](https://github.com/mini-swg/anti-phish/commits/main).
