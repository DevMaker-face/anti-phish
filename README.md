# Mini-SWG (Android)

Native Android (Kotlin + Jetpack Compose) rewrite of **Mini-SWG** (`DevMaker-face/anti-phish`), a Personal Secure Web Gateway & anti-phishing management console.

## Features

- **Panel Principal (Dashboard)**: Overview KPIs (DNS queries, blocked domains, detected threats, active alerts, healthy services), service health summary table, recent activity feed, and threats-over-time trend chart.
- **Gestión de Amenazas (Threats & Analyzer)**:
  - Native anti-phishing & domain reputation engine ported from `local-dns-proxy` and `content-api` (heuristics, punycode, suspicious TLDs, brand impersonation, Shannon entropy, live DNS-over-HTTPS, RDAP WHOIS, strict TLS certificate inspection, HTML content analysis).
  - OPA Rego policy evaluation engine ported from `policies/phishing.rego` (`allow`, `warn`, `challenge`, `isolate`, `deny`).
  - DLP Scanner ported from `mitmproxy/scripts/dlp_scanner.py` (credit cards with Luhn check, SSN, API/cloud tokens, private keys, JWT, crypto addresses, internal IPs/hostnames).
- **Servicios (Services)**: Infrastructure health monitoring (`Content API`, `OPA Policy Engine`, `Prometheus`, `Alertmanager`, `DNS Proxy`, `mitmproxy`), remote optional component installation trigger, and live Threat Intelligence Feed sync (`openphish`, `urlhaus`, `abuse_ch_feodo`, `abuse_ch_sslbl`, `alienvault_otx`, `phishtank`).
- **Configuración (Config)**: DNS Proxy, TLS/mitmproxy (with certificate pinning exceptions), and Notification settings persisted locally via DataStore and synced to an optional self-hosted Mini-SWG backend.
- **Alertas (Alerts)**: Configured channel status (`Telegram`, `Email`, `Discord`, `ntfy.sh`, `Webhook`) and real test alert dispatch.
- **Adaptive Light/Dark UI**: Material 3 responsive layout with `NavigationBar` on phones and `NavigationRail` on tablets/foldables, using the original Mini-SWG color palette.

## Notes & Limitations

- Local bare-metal proxy daemons (UDP port 5353 DNS proxy, mitmproxy TLS MITM proxy, Prometheus/Alertmanager/OPA installation) and direct SMTP relay require a connected self-hosted Mini-SWG server URL configured in **Ajustes > DNS Proxy**.
- Without a remote server configured, the app runs its native Kotlin reputation engine, heuristics, OPA policy engine, DLP scanner, threat feed sync, and HTTP webhook/Telegram/Discord/ntfy alert tests directly on the device.
- API tokens and webhooks are configured dynamically in-app under **Ajustes > Notificaciones** (stored via DataStore).
