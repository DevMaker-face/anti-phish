# Mini-SWG Alerting Configuration Guide

Guía completa para configurar alertas multi-canal en Mini-SWG v1.0.0.

## 🎯 Resumen Rápido

| Canal | Uso Recomendado | Configuración |
|-------|-----------------|---------------|
| **Telegram** | Críticas instantáneas | Bot Token + Chat ID |
| **Email** | Warning/Info | SMTP (Outlook/Zoho/Mailgun) |
| **Discord/Slack** | Equipos | Webhook URL |
| **Pushover/Gotify/ntfy** | Móvil push | Token/URL |
| **OpsGenie/PagerDuty** | Empresas | API Key |

---

## ⚙️ Configuración por Variables de Entorno

Edita `mini-swg/.env`:

```bash
# =============================================================================
# TELEGRAM (Recomendado para críticas)
# =============================================================================
TELEGRAM_BOT_TOKEN=123456789:ABCdefGhIJKlmNoPQRsTUVwxyZ
TELEGRAM_CHAT_ID=987654321
TELEGRAM_THREAD_ID=          # Opcional: para topics en grupos
TELEGRAM_CHAT_ID_WARN=       # Opcional: chat separado para warnings

# =============================================================================
# EMAIL (Outlook/Zoho/Mailgun/SendGrid/Brevo)
# =============================================================================
SMTP_HOST=smtp-mail.outlook.com
SMTP_PORT=587
SMTP_USER=tu_correo@outlook.com
SMTP_PASSWORD=tu_app_password  # NO tu password normal
SMTP_FROM=mini-swg@tudominio.com
EMAIL_CRITICAL_TO=security@tudominio.com
EMAIL_WARNING_TO=ops@tudominio.com
EMAIL_INFO_TO=info@tudominio.com

# =============================================================================
# DISCORD
# =============================================================================
DISCORD_CRITICAL_WEBHOOK=https://discord.com/api/webhooks/xxx/yyy
DISCORD_WARNING_WEBHOOK=https://discord.com/api/webhooks/aaa/bbb

# =============================================================================
# SLACK
# =============================================================================
SLACK_CRITICAL_WEBHOOK=https://hooks.slack.com/services/xxx/yyy/zzz
SLACK_WARNING_WEBHOOK=https://hooks.slack.com/services/aaa/bbb/ccc
SLACK_MENTION_USERS=U123456,U789012  # IDs de usuario para @mencionar

# =============================================================================
# PUSHOVER (Push a móvil)
# =============================================================================
PUSHOVER_USER_KEY=tu_user_key
PUSHOVER_APP_TOKEN=tu_app_token

# =============================================================================
# GOTIFY (Self-hosted push)
# =============================================================================
GOTIFY_URL=https://gotify.tudominio.com
GOTIFY_APP_TOKEN=tu_app_token

# =============================================================================
# NTFY.SH (Simple HTTP push)
# =============================================================================
NTFY_TOPIC=miniswg-alerts
NTFY_TOKEN=                    # Opcional: para topics privados

# =============================================================================
# MATRIX/ELEMENT
# =============================================================================
MATRIX_HOMESERVER=https://matrix.org
MATRIX_ROOM_ID=!roomid:matrix.org
MATRIX_ACCESS_TOKEN=tu_access_token

# =============================================================================
# OPSGENIE / PAGERDUTY (Empresarial)
# =============================================================================
OPSGENIE_API_KEY=tu_api_key
PAGERDUTY_INTEGRATION_KEY=tu_integration_key

# =============================================================================
# WEBHOOK PERSONALIZADO
# =============================================================================
WEBHOOK_CUSTOM_URL=https://tu-api.com/webhook
WEBHOOK_CUSTOM_TOKEN=tu_bearer_token
```

---

## 🔧 Setup Rápido por Canal

### 1. **Telegram (5 min)**
```bash
# 1. Habla con @BotFather → /newbot → copia TOKEN
# 2. Habla con @userinfobot → copia tu Chat ID
# 3. En .env:
TELEGRAM_BOT_TOKEN=123456789:ABCdefGhIJKlmNoPQRsTUVwxyZ
TELEGRAM_CHAT_ID=987654321
```
**Test:** `./scripts/test-alerting.sh telegram`

### 2. **Email con Outlook (Gratis)**
```bash
# 1. Cuenta Outlook → Seguridad → Contraseñas de aplicación → Nueva
# 2. En .env:
SMTP_HOST=smtp-mail.outlook.com
SMTP_PORT=587
SMTP_USER=tu_correo@outlook.com
SMTP_PASSWORD=app_password_generado
SMTP_FROM=mini-swg@tudominio.com
EMAIL_CRITICAL_TO=security@tudominio.com
EMAIL_WARNING_TO=ops@tudominio.com
```

### 3. **Discord (Webhook)**
```bash
# 1. Servidor → Configuración → Integraciones → Webhooks → Nuevo
# 2. Canal #alerts-critical → Copia URL
# 3. En .env:
DISCORD_CRITICAL_WEBHOOK=https://discord.com/api/webhooks/xxx/yyy
DISCORD_WARNING_WEBHOOK=https://discord.com/api/webhooks/aaa/bbb
```

### 4. **Pushover (Push Móvil)**
```bash
# 1. pushover.net → Login → Create Application → Copia User Key + App Token
# 2. En .env:
PUSHOVER_USER_KEY=tu_user_key
PUSHOVER_APP_TOKEN=tu_app_token
```

### 5. **ntfy.sh (Más Simple)**
```bash
# 1. Elige topic único: miniswg-alerts-tu-usuario
# 2. En .env:
NTFY_TOPIC=miniswg-alerts-mi-usuario-unico
# 3. App ntfy en móvil → Suscribirse al topic
```

---

## 📋 Políticas de Notificación (Preconfiguradas)

| Severidad | Canales | Espera | Repetición |
|-----------|---------|--------|------------|
| **critical** | Telegram + Email + Discord + Slack + Pushover + OpsGenie | 0s | 1h |
| **high** | Telegram + Email + Discord + Slack | 30s | 2h |
| **warning** | Email + Discord + ntfy | 1m | 4h |
| **info** | Gotify + ntfy | 5m | 24h |

### Rutas Especiales por Servicio

| Servicio | Condición | Acción |
|----------|-----------|--------|
| **DNS Proxy** | severity=critical/high | Telegram instantáneo |
| **TLS Proxy** | alertname=TLS/Cert/DLP | Telegram crítico |
| **Content API** | alertname=Risk/Phish/Brand | Telegram crítico |
| **Threat Sync** | Cualquier error | Email + Discord |
| **Infraestructura** | Down/Memory/CPU | Telegram crítico |

---

## 🎨 Templates de Mensaje

### Telegram (Markdown)
```
🚨 CRITICAL - 1 alerta(s)
───────────────
📋 DNSProxyDown [CRITICAL]
🕐 15:04:05
🎯 `dns-proxy` | `mini-swg-dns-proxy`
📝 DNS proxy has been down for more than 1 minute
🔗 [Runbook](http://localhost:3000/d/runbook)
```

### Email (HTML Completo)
- Header con gradiente por severidad
- Tabla de alertas con colores
- Botones a Runbook/Dashboard
- Footer con enlaces a Grafana/Alertmanager

### Discord/Slack (Embeds/Blocks)
- Cards con colores por severidad
- Campos estructurados
- Botones de acción

---

## 🔕 Silencios (Mute Timings)

### Preconfigurados
```yaml
# Mantenimiento semanal sábados 2-4 AM
maintenance-weekly: weekly, saturday, 02:00-04:00

# Mantenimiento mensual día 1, 3-5 AM
maintenance-monthly: monthly, day 1, 03:00-05:00

# Deploy automático 00:00-01:00
deploy-window: daily, 00:00-01:00
```

### Crear Silencio Manual
1. **Grafana UI** → Alerting → Silences → New silence
2. **Alertmanager UI** → http://localhost:9093/#/silences
3. **API** → POST /api/v2/silences

---

## 🧪 Testing

```bash
# Test todos los canales configurados
./scripts/test-alerting.sh telegram email discord slack pushover gotify ntfy matrix

# Test individual
./scripts/test-alerting.sh telegram

# Ver alertas activas
curl -s http://localhost:9090/api/v1/alerts | jq '.data.alerts[] | select(.state=="firing")'

# Ver silencios
curl -s http://localhost:9093/api/v2/silences | jq .

# Ver notificaciones enviadas
curl -s http://localhost:9093/api/v2/status | jq '.config'
```

---

## 📊 Dashboards de Alerting

| Dashboard | URL | Qué Muestra |
|-----------|-----|-------------|
| **Overview** | http://localhost:3000/d/mini-swg-overview | Estado general + alertas activas |
| **Alerting Center** | http://localhost:3000/d/mini-swg-alerting | Centro completo de alertas |
| **Alertmanager** | http://localhost:9093 | UI nativa de Alertmanager |

### Paneles Clave en Overview
- 🚨 **Alertas Activas** (stat)
- 🔕 **Silencios Activos** (stat)
- 📢 **Canales Activos** (stat)
- 📊 **Alertas por Severidad** (piechart)

---

## 🔧 Troubleshooting

### Telegram no llega
```bash
# 1. Verificar bot token
curl "https://api.telegram.org/bot$TELEGRAM_BOT_TOKEN/getMe"

# 2. Verificar chat ID
curl "https://api.telegram.org/bot$TELEGRAM_BOT_TOKEN/getUpdates"

# 3. Verificar logs Alertmanager
docker-compose logs alertmanager | grep telegram
```

### Email falla
```bash
# Verificar SMTP
telnet smtp-mail.outlook.com 587

# Verificar logs
docker-compose logs alertmanager | grep -i email

# Test manual
swaks --to test@tudominio.com --from mini-swg@tudominio.com \
  --server smtp-mail.outlook.com:587 --auth LOGIN \
  --auth-user tu_correo@outlook.com --auth-password app_password \
  --tls --header "Subject: Test Mini-SWG" --body "Test"
```

### Discord/Slack falla
```bash
# Verificar webhook
curl -X POST "$DISCORD_CRITICAL_WEBHOOK" \
  -H "Content-Type: application/json" \
  -d '{"content": "Test"}'

# Verificar logs
docker-compose logs alertmanager | grep -i discord
```

---

## 🔒 Seguridad

### Rotación de Secretos
```bash
# 1. Generar nuevos tokens
# 2. Actualizar .env
# 3. Recargar Alertmanager
curl -X POST http://localhost:9093/-/reload

# 4. Verificar recarga
curl http://localhost:9093/api/v2/status | jq '.config'
```

### Principio de Menor Privilegio
- Bot Telegram: Solo enviar mensajes
- Webhook Discord/Slack: Solo canal específico
- App Passwords: Solo SMTP, sin acceso a cuenta completa
- API Keys: Scopes mínimos necesarios

---

## 📈 Métricas de Alerting

```promql
# Alertas activas por severidad
sum by (severity) (ALERTS{alertstate="firing"})

# Notificaciones enviadas por canal
rate(alertmanager_notifications_sent_total[5m])

# Fallos de notificación
rate(alertmanager_notifications_failed_total[5m])

# Silencios activos
count(alertmanager_silences_active)

# Latencia de notificación
histogram_quantile(0.95, rate(alertmanager_notification_latency_seconds_bucket[5m]))
```

---

## 🚀 Próximos Pasos

1. **Configura al menos Telegram + Email** (cobertura básica)
2. **Añade Discord/Slack** si trabajas en equipo
3. **Configura silencios** para ventanas de mantenimiento
4. **Prueba mensualmente** con `./scripts/test-alerting.sh`
5. **Documenta runbooks** para cada alerta crítica

---

**¿Dudas? Revisa logs:** `docker-compose logs -f alertmanager grafana`
