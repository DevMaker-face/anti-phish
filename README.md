# Mini-SWG v1.0.0

> **Personal Secure Web Gateway** - Protección anti-phishing de grado empresarial para tu bolsillo. Self-hosted, zero-cost, zero-vendor-lock-in.

[![Release](https://img.shields.io/github/v/release/mini-swg/anti-phish?style=flat-square)](https://github.com/mini-swg/anti-phish/releases)
[![Build](https://img.shields.io/github/actions/workflow/status/mini-swg/anti-phish/ci.yml?style=flat-square)](https://github.com/mini-swg/anti-phish/actions)
[![License](https://img.shields.io/github/license/mini-swg/anti-phish?style=flat-square)](LICENSE)
[![Docker](https://img.shields.io/badge/docker-ghcr.io-blue?style=flat-square)](https://github.com/mini-swg/anti-phish/pkgs/container/anti-phish)
[![Discord](https://img.shields.io/discord/123456789?style=flat-square&logo=discord)](https://discord.gg/mini-swg)

---

## 🛡️ Qué Es Mini-SWG

Un **Secure Web Gateway (SWG) personal y autohospedado** que implementa protección anti-phishing de grado empresarial. Funciona en laptop, Raspberry Pi, VPS, Android (Termux) y Windows.

**Coste: $0/mes** (solo tu hardware) vs $500-2000/usuario/año soluciones empresariales.

---

## 🏗️ Arquitectura (14 Servicios)

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                           TU DISPOSITIVO                                    │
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
│  │            │   (7 feeds auto-sync)  │                             │   │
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

---

## ✨ Características

| Capa | Protección | Tecnología |
|------|------------|------------|
| **DNS** | Blocklists + Heurísticas + RPZ | CoreDNS + Go Proxy |
| **TLS** | MITM Inspection + Cert Validation | mitmproxy + CA propia |
| **Content** | Phishing, Brand Impersonation, DLP | FastAPI + ML/Regex |
| **Policy** | Allow/Deny/Isolate/Challenge/Warn | OPA (Rego) |
| **Intel** | 7 Feeds auto-sync (PhishTank, URLhaus, etc.) | Go Sync Service |
| **Observability** | Métricas, Logs, Dashboards, Alertas | Prometheus + Grafana + Loki |
| **Alerting** | 10+ canales (Telegram, Email, Discord, Slack, Pushover, etc.) | Alertmanager + Grafana |

---

## 🚀 Instalación Rápida

### Linux/macOS/Raspberry Pi/VPS
```bash
curl -fsSL https://github.com/mini-swg/anti-phish/releases/latest/download/mini-swg-v1.0.0.tar.gz | tar -xz
cd mini-swg-v1.0.0/mini-swg
./scripts/setup.sh
```

### Android (Termux)
```bash
pkg install git curl -y
curl -fsSL https://github.com/mini-swg/anti-phish/releases/latest/download/mini-swg-v1.0.0.tar.gz | tar -xz
cd mini-swg-v1.0.0/installers/termux
chmod +x install-termux.sh
./install-termux.sh
```

### Windows (PowerShell Admin)
```powershell
curl -fsSL https://github.com/mini-swg/anti-phish/releases/latest/download/mini-swg-v1.0.0.tar.gz -o mini-swg.tar.gz
tar -xzf mini-swg.tar.gz
cd mini-swg-v1.0.0\installers\windows
Set-ExecutionPolicy Bypass -Scope Process -Force
.\install-windows.ps1
```

### Docker (Cualquier plataforma)
```bash
docker pull ghcr.io/mini-swg/mitmproxy:latest
docker pull ghcr.io/mini-swg/content-api:latest
docker pull ghcr.io/mini-swg/threat-sync:latest
docker-compose -f docker-compose.yml up -d
```

---

## ⚙️ Post-Install (5 min)

```bash
cd mini-swg

# 1. Configura credenciales mínimas
cp .env.example .env
nano .env  # Mínimo: TELEGRAM_BOT_TOKEN + TELEGRAM_CHAT_ID

# 2. Añade TUS bancos (evita problemas bancarios)
nano mitmproxy/config.yaml  # pinning_exceptions:

# 3. Reinicia y verifica
./scripts/stop.sh restart
./scripts/stop.sh test
```

---

## 🌐 Accesos Post-Install

| Servicio | URL | Credenciales |
|----------|-----|--------------|
| **Grafana** | http://localhost:3000 | admin / miniswg123 |
| **Prometheus** | http://localhost:9090 | - |
| **Alertmanager** | http://localhost:9093 | - |
| **mitmproxy UI** | http://localhost:8081 | - |
| **Content API** | http://localhost:8000/docs | - |
| **OPA** | http://localhost:8181 | - |

---

## 🔔 Alertas Multi-Canal (Ya Configuradas)

| Canal | Variable `.env` | Uso |
|-------|-----------------|-----|
| **Telegram** | `TELEGRAM_BOT_TOKEN`, `TELEGRAM_CHAT_ID` | Críticas instantáneas 📱 |
| **Email** | `SMTP_*`, `EMAIL_*_TO` | Warning/Info 📧 |
| **Discord** | `DISCORD_*_WEBHOOK` | Equipos 💬 |
| **Slack** | `SLACK_*_WEBHOOK` | Trabajo 📢 |
| **Pushover** | `PUSHOVER_*` | Push móvil 📲 |
| **Gotify** | `GOTIFY_*` | Push self-hosted 🏠 |
| **ntfy.sh** | `NTFY_TOPIC` | HTTP simple 🌐 |
| **Matrix** | `MATRIX_*` | Descentralizado 🔐 |
| **OpsGenie** | `OPSGENIE_API_KEY` | Empresarial 🏢 |

**Políticas automáticas:**
- **Critical (0s)** → Telegram + Email + Discord + Slack + Pushover + OpsGenie
- **High (30s)** → Telegram + Email + Discord + Slack
- **Warning (1m)** → Email + Discord + ntfy
- **Info (5m)** → Gotify + ntfy

---

## 🛡️ Protección en Acción

```
Usuario clickea link → 
    DNS Proxy (5353): Blocklist + Heurísticas → 
    TLS Proxy (8080): MITM + Cert Validation → 
    Content API (8000): WHOIS + SSL + DNS + HTML Analysis → 
    OPA (8181): Policy Decision (allow/warn/challenge/isolate/deny) → 
    Acción: Carga / Aviso / MFA / RBI / Bloqueo
```

---

## 📊 Dashboards Incluidos

| Dashboard | Qué Ver |
|-----------|---------|
| **Overview** | Estado general, request rates, alertas activas |
| **Alerting Center** | Centro completo: alertas, notificaciones, silencios |
| **DNS Proxy** | Queries/sec, bloqueos, latencia |
| **TLS Proxy** | Conexiones, versiones TLS, validación certs |
| **Content Analysis** | Scores, brand impersonation, DLP |
| **Threat Intel** | Sync status, indicators/hora |
| **System** | CPU/RAM/Disco por contenedor |

---

## 📦 Despliegue en LAN (Ej: Raspberry Pi en 192.168.1.72)

```bash
# En la Pi:
curl -fsSL https://github.com/mini-swg/anti-phish/releases/latest/download/mini-swg-v1.0.0.tar.gz | tar -xz
cd mini-swg-v1.0.0/mini-swg
./scripts/setup.sh

# En tus dispositivos LAN:
# Proxy: 192.168.1.72:8080
# DNS: 192.168.1.72:5353
# DoH: https://192.168.1.72:8053/dns-query
```

---

## 🔧 Hardware Soportado

| Dispositivo | RAM Mín | Qué Corre |
|-------------|---------|-----------|
| **Laptop** | 8GB | Stack completo |
| **Raspberry Pi 4** | 4GB | Stack completo |
| **Mini PC (N100)** | 8GB | Ideal 24/7, 10W |
| **VPS $4/mes** | 2GB | Solo DNS + API |
| **Android (Termux)** | 4GB | DNS + API |

---

## 💰 Coste Real: **$0/mes**

| Componente | Mini-SWG | Enterprise Equiv. |
|------------|----------|-------------------|
| DNS Filtering | Gratis (7 feeds) | Cisco Umbrella ~$30/usuario/año |
| TLS Inspection | Gratis (mitmproxy) | Zscaler ~$100/usuario/año |
| Content Analysis | Gratis (FastAPI) | Netskope ~$200/usuario/año |
| Policy Engine | Gratis (OPA) | Incluido |
| Threat Intel | Gratis (público) | Proofpoint ~$50k/año |
| SIEM/Logs | Gratis (Loki) | Splunk ~$100/GB/mes |
| Dashboards | Gratis (Grafana) | Incluido |

---

## 📚 Documentación

| Archivo | Descripción |
|---------|-------------|
| [QUICKSTART.md](QUICKSTART.md) | Inicio rápido 5 min |
| [ALERTING.md](ALERTING.md) | Guía completa alertas multi-canal |
| [RELEASE_NOTES.md](RELEASE_NOTES.md) | Changelog v1.0.0 |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Cómo contribuir |
| [CHANGELOG.md](CHANGELOG.md) | Historial de cambios |

---

## 🤝 Contribuir

```bash
# 1. Fork → Clone → Branch
git checkout -b feature/mi-mejora

# 2. Desarrolla + Test
./scripts/test-alerting.sh telegram

# 3. Commit (Conventional Commits)
git commit -m "feat(alerting): añade soporte para X"

# 4. Push + PR
git push origin feature/mi-mejora
```

Ver [CONTRIBUTING.md](CONTRIBUTING.md) para detalles.

---

## 📄 Licencia

MIT License - Ver [LICENSE](LICENSE)

---

## 🙏 Agradecimientos

- [OPA](https://www.openpolicyagent.org/) - Policy Engine
- [mitmproxy](https://mitmproxy.org/) - TLS Proxy
- [CoreDNS](https://coredns.io/) - DNS Server
- [PhishTank](https://www.phishtank.com/), [URLhaus](https://urlhaus.abuse.ch/), [Abuse.ch](https://abuse.ch/) - Threat Feeds
- [Prometheus](https://prometheus.io/), [Grafana](https://grafana.com/), [Loki](https://grafana.com/oss/loki/) - Observability

---

## 📞 Soporte

- **Issues**: [GitHub Issues](https://github.com/mini-swg/anti-phish/issues)
- **Discord**: [Mini-SWG Community](https://discord.gg/mini-swg)
- **Email**: support@mini-swg.example.com
- **Security**: security@mini-swg.example.com

---

**Hecho con ❤️ para la privacidad y seguridad de todos.**

> *"La mejor defensa no es un producto, es conocimiento y control."* — Mini-SWG Team
