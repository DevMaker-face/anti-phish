# 🚀 Mini-SWG v1.0.0 - Auto-Install & Config (Usuarios No Técnicos)

Esta guía te lleva de cero a tener tu propio **Secure Web Gateway anti-phishing** funcionando en menos de 15 minutos, sin necesidad de saber programar ni administrar servidores.

> **Costo: $0/mes** (solo tu hardware). Sin suscripciones, sin vendor-lock-in, código abierto.

---

## 📋 ¿Qué necesitas?

| Requisito | Mínimo | Recomendado |
|-----------|--------|-------------|
| RAM | 2 GB | 4 GB+ |
| Espacio en disco | 5 GB | 10 GB+ |
| Conexión a internet | Sí (para descargar) | Sí |
| Derechos de administrador | Sí | Sí |

Sistemas soportados:
- ✅ **Windows 10/11** (PowerShell)
- ✅ **Linux** (Ubuntu, Debian, CentOS, Fedora, Arch, etc.)
- ✅ **macOS** (Intel y Apple Silicon)
- ✅ **Android** (Termux)

---

## 🎯 Paso 1: Descargar e instalar (3 opciones)

### Opción A: Script rápido (recomendado)

Detecta tu sistema operativo automáticamente y ejecuta el instalador correcto.

**Windows (PowerShell como Administrador):**
```powershell
Set-ExecutionPolicy Bypass -Scope Process -Force
iwr -Uri https://raw.githubusercontent.com/DevMaker-face/anti-phish/main/installers/quick-start.ps1 -OutFile quick-start.ps1
.\quick-start.ps1
```

**Linux/macOS (Terminal):**
```bash
curl -fsSL https://raw.githubusercontent.com/DevMaker-face/anti-phish/main/installers/quick-start.sh -o quick-start.sh
chmod +x quick-start.sh
sudo ./quick-start.sh
```

**Android (Termux):**
```bash
pkg install git curl -y
curl -fsSL https://raw.githubusercontent.com/DevMaker-face/anti-phish/main/installers/install-termux.sh -o install-termux.sh
chmod +x install-termux.sh
bash install-termux.sh
```

### Opción B: Instalador directo por SO

Si el script rápido no funciona, usa el instalador específico:

| Sistema | Archivo |
|---------|---------|
| Windows | `installers/install.ps1` (PowerShell) |
| Windows | `installers/install.bat` (CMD) |
| Linux/macOS | `installers/install.sh` |
| Android/Termux | `installers/install-termux.sh` |

---

## ⚙️ Paso 2: Configuración guiada (wizard)

Después de instalar, ejecuta el **Config Wizard** para ajustar Mini-SWG a tu red sin editar archivos a mano:

**Windows:**
```powershell
.\installers\config-wizard.ps1
```

**Linux/macOS/Android:**
```bash
bash installers/config-wizard.sh
```

El wizard te preguntará (7 pasos rápidos):

1. **IP del servidor** — Detecta automáticamente la IP de tu equipo
2. **DNS** — Te dice cómo configurar tus dispositivos para usarla
3. **Alertas** — Telegram, Email, Discord, Slack, Pushover o ntfy.sh (elige uno)
4. **Bancos** — Excepciones para banca online (evita problemas con certificate pinning)
5. **Whitelist** — Dominios que nunca se bloquearán (trabajo, empresa)
6. **Reiniciar** — Aplica los cambios automáticamente
7. **Resumen** — Muestra todas las URLs de acceso

> 💡 **Consejo:** Si no sabes qué responder en algún paso, presiona **Enter** para usar el valor predeterminado. Puedes cambiarlo después editando el archivo `.env`.

---

## 🌐 Paso 3: Conectar tus dispositivos

Para que Mini-SWG te proteja, todos tus dispositivos deben usar su DNS:

### En tu router (recomendado - protege toda la casa)
Entra a la configuración de tu router y pon como **DNS primario**:
```
La IP de tu servidor Mini-SWG:5353
```
Ejemplo: `192.168.1.50:5353`

### En cada dispositivo individual

| Dispositivo | Dónde configurar |
|-------------|------------------|
| **Windows** | Configuración > Red e Internet > Propiedades > IPv4 > DNS |
| **Mac** | Ajustes del Sistema > Red > Wi-Fi > Detalles > DNS |
| **Android** | Configuración > Red e internet > DNS privado > `privado://tu-ip` |
| **iPhone/iPad** | Ajustes > Wi-Fi > (i junto a tu red) > Configurar DNS > Manual |
| **Linux** | Configuración > Red > DNS > `127.0.0.1` (si está en el mismo equipo) |

---

## 🔐 Paso 4: Instalar el certificado CA (súper importante)

Mini-SWG inspecciona tráfico HTTPS para detectar phishing en páginas cifradas. Para que esto funcione, debes instalar el **certificado CA raíz** en cada dispositivo:

1. Busca el archivo: `mitmproxy/ca/mitmproxy-ca.pem` (o `.p12` en Windows)
2. Enviarlo a cada dispositivo (email, USB, etc.)
3. Instalarlo como "Certificado de raíz de confianza" o "CA raíz"

**Sin este certificado**, algunos sitios HTTPS no cargarán correctamente.

---

## 📊 Paso 4: Verificar que funciona

Desde una terminal en el servidor Mini-SWG:

```bash
# Probar DNS
dig @127.0.0.1 -p 5353 google.com +short

# Probar proxy HTTP
curl -s -x http://127.0.0.1:8080 http://httpbin.org/get | jq .origin

# Probar API
curl -s http://127.0.0.1:8000/health
```

También puedes usar el comando de gestión (Linux/macOS):
```bash
miniswg status      # Ver estado de servicios
miniswg test        # Ejecutar pruebas de diagnóstico
miniswg logs        # Ver logs en tiempo real
miniswg update      # Actualizar a la última versión
```

O en Windows (PowerShell/CMD):
```powershell
miniswg.bat status
miniswg.bat test
miniswg.bat logs
```

---

## 🎛️ Acceso a los servicios

Después de la instalación, abre en tu navegador:

| Servicio | URL | Usuario | Contraseña |
|----------|-----|---------|------------|
| **Grafana** (dashboards) | `http://TU-IP:3000` | `admin` | `miniswg123` |
| **Prometheus** (métricas) | `http://TU-IP:9090` | - | - |
| **Alertmanager** (alertas) | `http://TU-IP:9093` | - | - |
| **mitmproxy UI** | `http://TU-IP:8081` | - | - |
| **Content API** | `http://TU-IP:8000/docs` | - | - |

---

## 🛡️ ¿Qué protege Mini-SWG?

| Capa | Qué detecta | Tecnología |
|------|-------------|------------|
| **DNS** | Dominios de phishing conocidos, TLDs sospechosos, punycode | CoreDNS + blocklists (PhishTank, URLhaus, etc.) |
| **TLS** | Certificados falsos, inspección de HTTPS | mitmproxy + CA propia |
| **Contenido** | Páginas de phishing, robo de marcas, DLP | FastAPI + análisis HTML |
| **Política** | Bloquear / Advertir / Aislar / Desafiar | OPA (Rego) |
| **Inteligencia** | 7 feeds de amenazas auto-actualizados | Go Sync Service |

---

## 🔧 Comandos útiles (gestión)

### Linux/macOS (comando `miniswg`)

```bash
miniswg start     # Iniciar todos los servicios
miniswg stop      # Detener todos los servicios
miniswg restart   # Reiniciar
miniswg status    # Ver estado de servicios
miniswg logs      # Ver logs (añade nombre de servicio para filtrar)
miniswg update    # Actualizar a la última versión
miniswg clean     # Eliminar todo y empezar de cero
miniswg test      # Ejecutar pruebas de diagnóstico
```

### Windows (`miniswg.bat`)

```powershell
miniswg.bat start
miniswg.bat stop
miniswg.bat status
miniswg.bat test
```

---

## ❓ Solución de problemas comunes

| Problema | Solución |
|----------|----------|
| "No puedo entrar a mi banco" | Añade el dominio del banco a `mitmproxy/config.yaml` en `pinning_exceptions` y reinicia |
| "Algunos sitios HTTPS no cargan" | Instala el certificado CA raíz en ese dispositivo |
| "El DNS no bloquea nada" | Verifica que tus dispositivos usen la IP del servidor como DNS (puerto 5353) |
| "Grafana no carga" | Espera 1-2 minutos después de la instalación (los contenedores tardan en iniciar) |
| "Olvidé la contraseña de Grafana" | Edita `.env` y cambia `GF_SECURITY_ADMIN_PASSWORD`, luego reinicia |
| "Quiero cambiar el canal de alertas" | Ejecuta `config-wizard.sh` o `config-wizard.ps1` de nuevo |

---

## 📞 Soporte

- **Issues**: https://github.com/DevMaker-face/anti-phish/issues
- **Documentación**: `README.md`, `QUICKSTART.md`, `ALERTING.md`
- **Seguridad**: `SECURITY.md` (para reportar vulnerabilidades)

---

## 📄 Licencia

MIT License - Software libre, sin garantías, úsalo bajo tu propia responsabilidad.

---

**¿Necesitas ayuda?** Ejecuta `miniswg test` o `miniswg.bat test` para generar un reporte de diagnóstico que puedes compartir en un issue de GitHub.
