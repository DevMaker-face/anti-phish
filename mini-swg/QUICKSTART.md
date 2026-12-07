# Mini-SWG v1.0.0 - Quick Start

## 🚀 Instalación en 3 pasos

### Linux/macOS/Raspberry Pi/VPS
```bash
tar -xzf mini-swg-v1.0.0.tar.gz
cd mini-swg-v1.0.0/mini-swg
./scripts/setup.sh
```

### Android (Termux)
```bash
pkg install git curl -y
tar -xzf mini-swg-v1.0.0.tar.gz
cd mini-swg-v1.0.0/installers/termux
chmod +x install-termux.sh
./install-termux.sh
```

### Windows (PowerShell Admin)
```powershell
tar -xzf mini-swg-v1.0.0.tar.gz
cd mini-swg-v1.0.0\installers\windows
Set-ExecutionPolicy Bypass -Scope Process -Force
.\install-windows.ps1
```

---

## ⚙️ Post-Install (Obligatorio - 5 min)

```bash
cd mini-swg-v1.0.0/mini-swg

# 1. Configura credenciales BÁSICAS
cp .env.example .env
nano .env  # Edita: GF_SECURITY_ADMIN_PASSWORD, SMTP_PASSWORD mínimo

# 2. Añade TUS bancos a pinning exceptions (EVITA problemas bancarios)
nano mitmproxy/config.yaml
# Busca: pinning_exceptions: y añade tus dominios bancarios

# 3. Configura ALERTAS (recomendado: Telegram + Email)
# Ver ALERTING.md para guía completa
# Mínimo recomendado:
TELEGRAM_BOT_TOKEN=123456789:ABC...
TELEGRAM_CHAT_ID=987654321
SMTP_PASSWORD=tu_app_password

# 4. Reinicia para aplicar alertas
./scripts/stop.sh restart

# 5. Verifica todo funciona
./scripts/stop.sh test
# O en Windows: miniswg.bat test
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

## 🛡️ Configurar Tu Sistema

### Proxy HTTP/HTTPS (Todo el tráfico)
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

# Windows (Admin)
Set-ItemProperty -Path "HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings" -Name ProxyServer -Value "localhost:8080"
Set-ItemProperty -Path "HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings" -Name ProxyEnable -Value 1
```

### Solo DNS (Ligero)
```bash
# Cualquier OS: DNS → 127.0.0.1:5353
# O DoH: https://localhost:8053/dns-query
```

### **Obligatorio: Confiar en la CA**
```bash
# Linux
sudo cp mitmproxy/ca/mitmproxy-ca.pem /usr/local/share/ca-certificates/mini-swg-ca.crt
sudo update-ca-certificates

# macOS
sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain mitmproxy/ca/mitmproxy-ca.pem

# Windows (Admin PowerShell)
Import-Certificate -FilePath mitmproxy\ca\mitmproxy-ca.pem -CertStoreLocation Cert:\LocalMachine\Root

# Firefox (usa store propio)
# Settings → Certificates → Authorities → Import mitmproxy-ca.pem

# Android (Termux - auto en installer)
# cp mitmproxy/ca/mitmproxy-ca.pem $PREFIX/etc/tls/certs/
```

---

## 🔔 Configurar Alertas (5 min adicionales)

### Opción Rápida: Solo Telegram
```bash
# 1. @BotFather → /newbot → TOKEN
# 2. @userinfobot → Chat ID
# 3. En .env:
TELEGRAM_BOT_TOKEN=123456789:ABCdefGhIJKlmNoPQRsTUVwxyZ
TELEGRAM_CHAT_ID=987654321

# 4. Test
./scripts/test-alerting.sh telegram
```

### Opción Completa: Multi-canal
Ver **ALERTING.md** para: Email, Discord, Slack, Pushover, ntfy, Matrix, OpsGenie, etc.

---

## 🛠️ Gestión Diaria

```bash
# Linux/macOS/Android (Termux)
miniswg start|stop|restart|logs|status|update|test

# Windows
miniswg.bat start|stop|restart|logs|status|update|test

# Ver logs específicos
./scripts/stop.sh logs mitmproxy
./scripts/stop.sh logs alertmanager
```

---

## 📊 Dashboards Clave

| Dashboard | Qué Ver |
|-----------|---------|
| **Overview** | Estado general, request rates, alertas activas |
| **Alerting Center** | Centro completo de alertas, notificaciones, silencios |
| **Prometheus** | Métricas crudas, rules, targets |
| **Alertmanager** | Silencios, configuración, notificaciones |

---

## 🔍 Verificar Que Funciona

```bash
# Test DNS blocking
dig @localhost -p 5353 test.xyz          # NXDOMAIN (bloqueado)
dig @localhost -p 5353 google.com        # Resuelve OK

# Test TLS proxy
curl -x localhost:8080 http://httpbin.org/get
curl -x localhost:8080 https://httpbin.org/get

# Test Content API
curl -X POST http://localhost:8000/analyze \
  -H "Content-Type: application/json" \
  -d '{"url": "http://example.com"}'

# Test Alerting
./scripts/test-alerting.sh telegram
```

---

## 📁 Archivos Importantes

```
mini-swg/
├── .env                    # CONFIGURACIÓN PRINCIPAL (edita esto)
├── docker-compose.yml      # Orquestación
├── scripts/
│   ├── setup.sh           # Instalador principal
│   ├── stop.sh            # Control: start/stop/restart/logs/test
│   └── test-alerting.sh   # Test canales de alerta
├── mitmproxy/
│   ├── config.yaml        # Pinning exceptions, scripts
│   └── ca/                # Certificados CA (auto-generados)
├── policies/              # OPA Rego policies
├── grafana/
│   ├── dashboards/        # Dashboards JSON
│   └── provisioning/      # Auto-provisioning
└── ALERTING.md            # Guía completa de alertas
```

---

## 🆘 Troubleshooting Rápido

| Problema | Solución |
|----------|----------|
| `mitmproxy` cert errors | Re-importar CA, check pinning exceptions |
| DNS no resuelve | `docker-compose logs coredns` |
| Alertas no llegan | `./scripts/test-alerting.sh telegram` |
| Alto CPU | Desactiva `enable_content_check` en config.yaml |
| Puerto 53 ocupado | `sudo lsof -i :53` → mata proceso o usa 5353 |

---

## 📖 Documentación Completa

- **README.md** - Arquitectura, componentes, hardening
- **ALERTING.md** - Guía completa multi-canal de alertas
- **RELEASE_NOTES.md** - Changelog v1.0.0

---

**¡Listo! Tu Mini-SWG está protegiendo tu tráfico.** 🛡️
