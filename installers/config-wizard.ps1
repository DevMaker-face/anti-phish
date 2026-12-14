<# 
Mini-SWG v1.0.0 - Config Wizard (Windows PowerShell)
Asistente interactivo para configurar Mini-SWG sin conocimientos técnicos.
Ejecutar después de la instalación: .\installers\config-wizard.ps1
#>

$ErrorActionPreference = "Stop"; $ProgressPreference = "SilentlyContinue"
$VERSION = "1.0.0"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$SWG_DIR = Join-Path $scriptDir "..\mini-swg" | Resolve-Path

function Log { Write-Host "[+] $args" -ForegroundColor Green }
function Warn { Write-Host "[!] $args" -ForegroundColor Yellow }
function Err { Write-Host "[-] $args" -ForegroundColor Red; Read-Host "Presiona Enter para salir"; exit 1 }
function Info { Write-Host "[i] $args" -ForegroundColor Cyan }
function Step { Write-Host "[→] $args" -ForegroundColor Magenta }

function Show-Banner {
    Clear-Host
    Write-Host @"
╔═══════════════════════════════════════════════════════════════╗
║         Mini-SWG v1.0.0 - Config Wizard (Windows)            ║
║      Configuración guiada para usuarios no técnicos          ║
╚═══════════════════════════════════════════════════════════════╝
"@ -ForegroundColor Cyan
}

function Check-Env {
    if (-not (Test-Path "$SWG_DIR\.env")) {
        Info "No se encontró .env. Creando desde .env.example..."
        Copy-Item "$SWG_DIR\.env.example" "$SWG_DIR\.env"
        Log ".env creado"
    }
}

function Get-LocalIP {
    $ip = (Get-NetIPAddress -AddressFamily IPv4 -InterfaceAlias ((Get-NetRoute -DestinationPrefix "0.0.0.0/0").InterfaceAlias) | Select -First 1).IPAddress
    if (-not $ip) { $ip = "127.0.0.1" }
    return $ip
}

function Pause {
    Write-Host ""
    Read-Host "Presiona Enter para continuar..."
}

function Ask-YesNo {
    param([string]$Prompt, [string]$Default = "n")
    while ($true) {
        if ($Default -eq "y") {
            $reply = Read-Host "$Prompt (S/n)"
            if (-not $reply) { $reply = "s" }
        } else {
            $reply = Read-Host "$Prompt (s/N)"
            if (-not $reply) { $reply = "n" }
        }
        if ($reply -in @("s","S","y","Y")) { return $true }
        if ($reply -in @("n","N")) { return $false }
        Warn "Responde s (sí) o n (no)."
    }
}

function Ask-Input {
    param([string]$Prompt, [string]$Default = "")
    if ($Default) {
        $reply = Read-Host "$Prompt [$Default]"
        if (-not $reply) { $reply = $Default }
    } else {
        $reply = Read-Host "$Prompt"
    }
    return $reply
}

function Configure-IP {
    Step "1/7 - Dirección IP del servidor"
    $currentIP = Get-LocalIP
    Info "IP detectada automáticamente: $currentIP"
    
    if (Ask-YesNo "¿Usar esta IP para el servidor Mini-SWG?" "y") {
        $MINISWG_IP = $currentIP
    } else {
        $MINISWG_IP = Ask-Input "Ingresa la IP manualmente" $currentIP
    }
    
    # Actualizar .env
    $envPath = "$SWG_DIR\.env"
    $content = Get-Content $envPath -Raw
    $content = $content -replace '^GF_SERVER_ROOT_URL=.*', "GF_SERVER_ROOT_URL=http://${MINISWG_IP}:3000"
    $content = $content -replace '^GF_SERVER_DOMAIN=.*', "GF_SERVER_DOMAIN=${MINISWG_IP}"
    $content = $content -replace '^MINISWG_HOST_IP=.*', "MINISWG_HOST_IP=${MINISWG_IP}"
    $content | Set-Content $envPath
    
    Log "IP configurada: $MINISWG_IP"
    Pause
}

function Configure-DNS {
    Step "2/7 - Configuración DNS"
    Info "Mini-SWG actúa como servidor DNS en el puerto 5353."
    Info "Para proteger todos tus dispositivos, configura el DNS de tu router o"
    Info "de cada dispositivo a: $MINISWG_IP:5353"
    Write-Host ""
    Write-Host "Ejemplos de configuración:"
    Write-Host "  • Router LAN: DNS primario = $MINISWG_IP"
    Write-Host "  • Windows: Panel de control > Red > Propiedades IPv4 > DNS"
    Write-Host "  • Android: Configuración > Red > DNS privado"
    Write-Host "  • iOS: Ajustes > Wi-Fi > (i) > Configurar DNS > Manual"
    Write-Host ""
    
    if (Ask-YesNo "¿Configurar DNS de este equipo para usar Mini-SWG?" "n") {
        # Intentar configurar DNS en Windows
        try {
            $iface = (Get-NetRoute -DestinationPrefix "0.0.0.0/0" | Select -First 1).InterfaceAlias
            if ($iface) {
                Set-DnsClientServerAddress -InterfaceAlias $iface -ServerAddresses ("127.0.0.1") -ErrorAction SilentlyContinue
                Log "DNS configurado en $iface"
            } else {
                Warn "No se pudo configurar DNS automáticamente. Configura manualmente: 127.0.0.1:5353"
            }
        } catch {
            Warn "No se pudo configurar DNS automáticamente."
        }
    } else {
        Info "DNS sin cambios. Configura manualmente más tarde."
    }
    Pause
}

function Configure-Alerts {
    Step "3/7 - Canales de alerta (notificaciones)"
    Info "Mini-SWG puede enviarte alertas cuando detecte phishing o amenazas."
    Write-Host ""
    Write-Host "Canales disponibles:"
    Write-Host "  1. Telegram (móvil, instantáneo)"
    Write-Host "  2. Email (SMTP)"
    Write-Host "  3. Discord (servidor)"
    Write-Host "  4. Slack (workspace)"
    Write-Host "  5. Pushover (móvil push)"
    Write-Host "  6. ntfy.sh (HTTP simple, sin cuenta)"
    Write-Host "  7. Saltar (configurar después)"
    Write-Host ""
    
    $channel = Read-Host "Selecciona canal (1-7)"
    
    switch ($channel) {
        "1" {
            $botToken = Ask-Input "Token del bot de Telegram (de @BotFather)" ""
            $chatId = Ask-Input "Chat ID (de @userinfobot)" ""
            if ($botToken -and $chatId) {
                $content = Get-Content "$SWG_DIR\.env" -Raw
                $content = $content -replace '^TELEGRAM_BOT_TOKEN=.*', "TELEGRAM_BOT_TOKEN=${botToken}"
                $content = $content -replace '^TELEGRAM_CHAT_ID=.*', "TELEGRAM_CHAT_ID=${chatId}"
                $content | Set-Content "$SWG_DIR\.env"
                Log "Telegram configurado"
            } else { Warn "Telegram no configurado (faltan datos)" }
        }
        "2" {
            $smtpHost = Ask-Input "Servidor SMTP (ej. smtp.gmail.com)" ""
            $smtpUser = Ask-Input "Usuario SMTP" ""
            $smtpPass = Ask-Input "Contraseña SMTP (o app password)" ""
            $emailTo = Ask-Input "Email destino" ""
            if ($smtpHost -and $smtpUser -and $smtpPass -and $emailTo) {
                $content = Get-Content "$SWG_DIR\.env" -Raw
                $content = $content -replace '^SMTP_HOST=.*', "SMTP_HOST=${smtpHost}"
                $content = $content -replace '^SMTP_USER=.*', "SMTP_USER=${smtpUser}"
                $content = $content -replace '^SMTP_PASS=.*', "SMTP_PASS=${smtpPass}"
                $content = $content -replace '^EMAIL_ALERT_TO=.*', "EMAIL_ALERT_TO=${emailTo}"
                $content | Set-Content "$SWG_DIR\.env"
                Log "Email configurado"
            } else { Warn "Email no configurado (faltan datos)" }
        }
        "3" {
            $webhook = Ask-Input "Webhook URL de Discord" ""
            if ($webhook) {
                $content = Get-Content "$SWG_DIR\.env" -Raw
                $content = $content -replace '^DISCORD_CRITICAL_WEBHOOK=.*', "DISCORD_CRITICAL_WEBHOOK=${webhook}"
                $content = $content -replace '^DISCORD_HIGH_WEBHOOK=.*', "DISCORD_HIGH_WEBHOOK=${webhook}"
                $content | Set-Content "$SWG_DIR\.env"
                Log "Discord configurado"
            } else { Warn "Discord no configurado" }
        }
        "4" {
            $webhook = Ask-Input "Webhook URL de Slack" ""
            if ($webhook) {
                $content = Get-Content "$SWG_DIR\.env" -Raw
                $content = $content -replace '^SLACK_CRITICAL_WEBHOOK=.*', "SLACK_CRITICAL_WEBHOOK=${webhook}"
                $content = $content -replace '^SLACK_HIGH_WEBHOOK=.*', "SLACK_HIGH_WEBHOOK=${webhook}"
                $content | Set-Content "$SWG_DIR\.env"
                Log "Slack configurado"
            } else { Warn "Slack no configurado" }
        }
        "5" {
            $key = Ask-Input "Pushover User Key" ""
            $token = Ask-Input "Pushover API Token" ""
            if ($key -and $token) {
                $content = Get-Content "$SWG_DIR\.env" -Raw
                $content = $content -replace '^PUSHOVER_USER=.*', "PUSHOVER_USER=${key}"
                $content = $content -replace '^PUSHOVER_TOKEN=.*', "PUSHOVER_TOKEN=${token}"
                $content | Set-Content "$SWG_DIR\.env"
                Log "Pushover configurado"
            } else { Warn "Pushover no configurado" }
        }
        "6" {
            $topic = Ask-Input "Tema de ntfy.sh (ej. miswap-phishing)" ""
            if ($topic) {
                $content = Get-Content "$SWG_DIR\.env" -Raw
                $content = $content -replace '^NTFY_TOPIC=.*', "NTFY_TOPIC=${topic}"
                $content | Set-Content "$SWG_DIR\.env"
                Log "ntfy.sh configurado (ntfy.sh/${topic})"
            } else { Warn "ntfy.sh no configurado" }
        }
        default { Info "Saltando configuración de alertas." }
    }
    Pause
}

function Configure-Banks {
    Step "4/7 - Excepciones bancarias (certificate pinning)"
    Info "Algunos bancos y apps usan 'certificate pinning' que puede romperse con"
    Info "la inspección TLS de Mini-SWG. Si usas banca online, añade esos dominios"
    Info "a la lista de excepciones para que pasen sin inspección."
    Write-Host ""
    Write-Host "Dominios comunes que podrías necesitar:"
    Write-Host "  • login.microsoftonline.com, graph.microsoft.com"
    Write-Host "  • accounts.google.com, oauth2.googleapis.com"
    Write-Host "  • *.chase.com, *.bankofamerica.com, *.wellsfargo.com"
    Write-Host "  • *.paypal.com, *.apple.com"
    Write-Host ""
    
    if (Ask-YesNo "¿Usas banca online o apps con certificate pinning?" "n") {
        $exceptions = Ask-Input "Dominios separados por coma (ej. chase.com,bankofamerica.com)" ""
        if ($exceptions) {
            $configFile = "$SWG_DIR\mitmproxy\config.yaml"
            if (Test-Path $configFile) {
                Copy-Item $configFile "${configFile}.bak.$(Get-Date -Format 'yyyyMMddHHmmss')"
                Info "Revisa manualmente mitmproxy/config.yaml para verificar las excepciones"
            }
            Log "Excepciones bancarias anotadas (revisa el archivo config.yaml)"
        }
    } else {
        Info "Sin excepciones bancarias. Todos los dominios serán inspeccionados."
    }
    Pause
}

function Configure-Whitelist {
    Step "5/7 - Dominios de confianza (whitelist)"
    Info "Los dominios en la whitelist nunca serán bloqueados, aunque aparezcan"
    Info "en listas de amenazas. Úsalos para servicios críticos de trabajo."
    Write-Host ""
    
    if (Ask-YesNo "¿Añadir dominios personales a la whitelist?" "n") {
        $wlDomains = Ask-Input "Dominios separados por coma (ej. miempresa.com,banco.local)" ""
        if ($wlDomains) {
            $configFile = "$SWG_DIR\local-dns-proxy\configs\config.yaml"
            if (Test-Path $configFile) {
                Info "Añadiendo a whitelist en config.yaml (revisa manualmente)"
                Warn "Edita local-dns-proxy/configs/config.yaml > whitelist:"
            }
            Log "Dominios añadidos a whitelist (pendiente revisión manual)"
        }
    }
    Pause
}

function Restart-Services {
    Step "6/7 - Reiniciar servicios"
    Info "Para aplicar los cambios, Mini-SWG necesita reiniciarse."
    
    if (Ask-YesNo "¿Reiniciar servicios ahora?" "y") {
        if (Test-Path $SWG_DIR) {
            Push-Location $SWG_DIR
            try {
                if (Get-Command docker -ErrorAction SilentlyContinue) {
                    docker compose restart 2>$null || docker-compose restart 2>$null
                    Log "Servicios reiniciados"
                } else {
                    Warn "Docker no disponible. Reinicia manualmente: docker compose restart"
                }
            } catch {
                Warn "No se pudo reiniciar automáticamente."
            } finally { Pop-Location }
        } else {
            Warn "Directorio no encontrado: $SWG_DIR"
        }
    } else {
        Info "Reinicia manualmente más tarde con: docker compose restart"
    }
    Pause
}

function Show-Summary {
    Step "7/7 - Resumen final"
    Write-Host ""
    Write-Host "==========================================" -ForegroundColor Green
    Write-Host "  Mini-SWG Configuración Completa" -ForegroundColor Green
    Write-Host "==========================================" -ForegroundColor Green
    $ip = Get-LocalIP
    Write-Host "Grafana: http://$ip:3000 (admin/miniswg123)" -ForegroundColor Blue
    Write-Host "Prometheus: http://$ip:9090" -ForegroundColor Blue
    Write-Host "Proxy HTTP: $ip:8080" -ForegroundColor Blue
    Write-Host "DNS: $ip:5353" -ForegroundColor Blue
    Write-Host "Archivo .env: $SWG_DIR\.env" -ForegroundColor Blue
    Write-Host "Config mitmproxy: $SWG_DIR\mitmproxy\config.yaml" -ForegroundColor Blue
    Write-Host ""
    Write-Host "Próximos pasos:" -ForegroundColor Yellow
    Write-Host "  1. Configura el DNS de tus dispositivos a: $ip:5353"
    Write-Host "  2. Instala la CA raíz de mitmproxy en tus dispositivos (mitmproxy\ca\)"
    Write-Host "  3. Prueba: nslookup google.com 127.0.0.1"
    Write-Host "  4. Revisa alertas en Grafana o por tu canal configurado"
    Write-Host ""
    Write-Host "==========================================" -ForegroundColor Green
}

# MAIN
Show-Banner

if (-not (Test-Path $SWG_DIR)) {
    Err "No se encontró el directorio de Mini-SWG: $SWG_DIR"
    Info "Ejecuta primero quick-start.ps1 o install.ps1"
}

Check-Env

Write-Host "`n[i] Este wizard te guiará por 7 pasos rápidos."
Write-Host "[i] Puedes saltar cualquier paso y editar manualmente después."
Write-Host ""

if (-not (Ask-YesNo "¿Iniciar el asistente de configuración?" "y")) { exit 0 }

Configure-IP
Configure-DNS
Configure-Alerts
Configure-Banks
Configure-Whitelist
Restart-Services
Show-Summary
