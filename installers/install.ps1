<# 
Mini-SWG v1.0.0 - Windows PowerShell Installer (Mejorado)
Instala Docker, descarga release, configura y deja el sistema funcionando
#>

param(
    [string]$InstallPath = "$env:ProgramFiles\mini-swg",
    [string]$Version = "1.0.0",
    [string]$Repo = "DevMaker-face/anti-phish",
    [switch]$SkipDocker = $false,
    [switch]$AutoStart = $true
)

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

function Log { param($msg) Write-Host "[+] $msg" -ForegroundColor Green }
function Warn { param($msg) Write-Host "[!] $msg" -ForegroundColor Yellow }
function Err { param($msg) Write-Host "[-] $msg" -ForegroundColor Red; Read-Host "Presiona Enter para salir"; exit 1 }
function Info { param($msg) Write-Host "[i] $msg" -ForegroundColor Cyan }
function Step { param($msg) Write-Host "[→] $msg" -ForegroundColor Magenta }

function Show-Banner {
    Clear-Host
    Write-Host @"
╔═══════════════════════════════════════════════════════════════╗
║           Mini-SWG v$Version - Windows PowerShell Installer    ║
║      Personal Secure Web Gateway - Zero Cost, Zero Cloud       ║
╚═══════════════════════════════════════════════════════════════╝
"@ -ForegroundColor Cyan
}

function Check-Admin {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = [Security.Principal.WindowsPrincipal]::new($identity)
    if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
        Err "Ejecutar como Administrador (click derecho -> Run as Administrator)"
    }
    Log "Ejecutando como Administrador"
}

function Check-Hardware {
    $ram = [math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory / 1GB, 1)
    $cpu = (Get-CimInstance Win32_Processor).NumberOfLogicalProcessors
    $free = [math]::Round((Get-PSDrive C).Free / 1GB, 1)
    
    Log "Hardware: ${ram}GB RAM | ${cpu} cores | ${free}GB libre"
    if ($ram -lt 4) { Warn "RAM < 4GB. Recomendado: 4GB+" }
    if ($free -lt 10) { Warn "Disco < 10GB libre. Necesario: 10GB+" }
}

function Install-Docker {
    Step "Instalando Docker Desktop..."
    
    if (Get-Command "docker" -ErrorAction SilentlyContinue) {
        Log "Docker ya instalado: $(docker --version)"
        return
    }
    
    $url = "https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe"
    $installer = "$env:TEMP\DockerDesktopInstaller.exe"
    
    Log "Descargando Docker Desktop..."
    Invoke-WebRequest -Uri "https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe" -OutFile $installer -UseBasicParsing
    
    Log "Instalando Docker Desktop (silencioso)..."
    $proc = Start-Process -FilePath $installer -ArgumentList "install --quiet --accept-license --backend=wsl-2" -Wait -PassThru
    
    Remove-Item $installer -Force -ErrorAction SilentlyContinue
    
    Log "Docker Desktop instalado. Esperando servicio..."
    Start-Sleep 15
    
    # Verificar
    if (Get-Command "docker" -ErrorAction SilentlyContinue) {
        Log "Docker verificado: $(docker --version)"
    } else {
        Warn "Docker instalado pero no en PATH. Reinicia la terminal."
    }
}

function Download-Release {
    Step "Descargando Mini-SWG v$Version..."
    
    $releaseUrl = "https://github.com/$Repo/releases/latest/download/mini-swg-v$Version.tar.gz"
    
    if (-not (Test-Path $InstallPath)) {
        New-Item -ItemType Directory -Force -Path $InstallPath | Out-Null
    }
    
    Set-Location $InstallPath
    
    Log "Descargando release..."
    try {
        Invoke-WebRequest -Uri "https://github.com/$Repo/releases/latest/download/mini-swg-v$Version.tar.gz" -OutFile "mini-swg.tar.gz" -UseBasicParsing
    } catch {
        Err "Error descargando: $_"
    }
    
    Log "Extrayendo..."
    tar -xzf mini-swg.tar.gz
    Set-Location "mini-swg-v$Version\mini-swg"
    
    Log "Release extraído en $(Get-Location)"
}

function Configure-Environment {
    Step "Configurando entorno..."
    
    # .env
    if (-not (Test-Path ".env")) {
        Copy-Item .env.example .env
        Log ".env creado desde template"
    } else {
        Log ".env ya existe"
    }
    
    # CA para mitmproxy
    $caDir = "mitmproxy\ca"
    $caCert = "$caDir\mitmproxy-ca.pem"
    $caKey = "$caDir\mitmproxy-ca-key.pem"
    
    if (-not (Test-Path $caDir)) { New-Item -ItemType Directory -Force -Path $caDir | Out-Null }
    
    if (-not (Test-Path $caCert)) {
        Log "Generando certificados CA..."
        openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes `
            -keyout $caKey -out $caCert `
            -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" `
            -addext "basicConstraints=critical,CA:true" -addext "keyUsage=critical,keyCertSign,cRLSign" 2>$null
        
        openssl pkcs12 -export -in $caCert -inkey $caKey `
            -out "$caDir\mitmproxy-ca.p12" -passout pass: -name "Mini-SWG Root CA" 2>$null
        
        Log "CA generada en $caCert"
    }
    
    # IP local
    $localIp = (Get-NetIPAddress -AddressFamily IPv4 -InterfaceAlias ((Get-NetRoute -DestinationPrefix "0.0.0.0/0").InterfaceAlias) | Select-Object -First 1).IPAddress
    if ($localIp) {
        (Get-Content .env) -replace 'GF_SERVER_ROOT_URL=.*', "GF_SERVER_ROOT_URL=http://$localIp:3000" | Set-Content .env
        Log "IP local detectada: $localIp"
        $script:localIp = $localIp
    }
}

function Configure-LAN {
    Step "Configurando para red local..."
    
    # Corefile para LAN
    $corefile = @"
.:53 {
    log
    errors
    health :8080
    prometheus :9153
    ready
    
    cache 300 {
        success 9984 300
        denial 9984 60
        prefetch 10 10% 300
    }
    
    forward . 1.1.1.1 8.8.8.8 9.9.9.9 {
        prefer_udp
        max_fails 2
        health_check 5s
        policy sequential
    }
    
    loop
    reload
}

# DoH en puerto 8053
.:8053 {
    log
    errors
    health :8081
    prometheus :9154
    
    doh ./certs/server.pem ./certs/server.key {
        endpoint /dns-query
    }
    
    cache 300
    forward . 1.1.1.1 8.8.8.8 9.9.9.9
    loop
    reload
}
"@
    $corefile | Set-Content coredns\Corefile -Encoding UTF8
    
    # Certificados DoH
    if (-not (Test-Path "coredns\certs")) { New-Item -ItemType Directory -Force -Path "coredns\certs" | Out-Null }
    if (-not (Test-Path "coredns\certs\server.pem")) {
        openssl req -x509 -newkey rsa:2048 -nodes -days 365 `
            -keyout coredns\certs\server.key -out coredns\certs\server.pem `
            -subj "/CN=mini-swg.local" `
            -addext "subjectAltName=DNS:mini-swg.local,IP:127.0.0.1,IP:$localIp" 2>$null
    }
    
    # Docker Compose override
    $override = @"
version: '3.8'

services:
  coredns:
    ports:
      - "53:53/udp"
      - "53:53/tcp"
      - "8053:8053"
    cap_add:
      - NET_BIND_SERVICE
    sysctls:
      - net.ipv4.ip_unprivileged_port_start=0

  mitmproxy:
    ports:
      - "8080:8080"
      - "8081:8081"
    environment:
      - MITMPROXY_CA_DIR=/home/mitmproxy/.mitmproxy

  dns-proxy:
    ports:
      - "5353:5353/udp"
      - "5353:5353/tcp"
    cap_add:
      - NET_BIND_SERVICE

  grafana:
    environment:
      - GF_SERVER_ROOT_URL=http://$localIp:3000
      - GF_SERVER_DOMAIN=$localIp

  prometheus:
    command:
      - '--config.file=/etc/prometheus/prometheus.yml'
      - '--storage.tsdb.path=/prometheus'
      - '--storage.tsdb.retention.time=30d'
      - '--web.enable-lifecycle'
      - '--web.listen-address=0.0.0.0:9090'

  grafana:
    environment:
      - GF_SERVER_ROOT_URL=http://$localIp:3000
      - GF_SERVER_DOMAIN=$localIp
      - GF_SERVER_HTTP_ADDR=0.0.0.0
      - GF_SERVER_HTTP_PORT=3000

  alertmanager:
    command:
      - '--config.file=/etc/alertmanager/config.yml'
      - '--storage.path=/alertmanager'
      - '--web.listen-address=0.0.0.0:9093'
      - '--web.external-url=http://$localIp:9093'

  loki:
    command: -config.file=/etc/loki/local-config.yaml -target=all

  promtail:
    volumes:
      - /var/log:/var/log:ro
      - ./mitmproxy:/var/log/mitmproxy:ro
"@
    $override | Set-Content docker-compose.override.yml -Encoding UTF8
    
    Log "Configuración LAN aplicada"
}

function Create-Shortcuts {
    Step "Creando accesos directos..."
    
    # miniswg.bat
    $batContent = @"
@echo off
REM Mini-SWG Management

CD /D "$(Get-Location)"

IF "%1"=="" GOTO STATUS

IF /I "%1"=="start" docker-compose up -d & GOTO END
IF /I "%1"=="stop" docker-compose down & GOTO END
IF /I "%1"=="restart" docker-compose restart & GOTO END
IF /I "%1"=="logs" docker-compose logs -f %2 & GOTO END
IF /I "%1"=="status" docker-compose ps & GOTO END
IF /I "%1"=="update" git pull &^& docker-compose pull &^& docker-compose up -d --build & GOTO END
IF /I "%1"=="clean" docker-compose down -v --remove-orphans & GOTO END
IF /I "%1"=="test" (
    echo Testing DNS...
    nslookup google.com 127.0.0.1
    echo Testing Proxy...
    curl -s -x http://127.0.0.1:8080 http://httpbin.org/get
    echo Testing API...
    curl -s http://127.0.0.1:8000/health
    echo Testing Alerting...
    .\scripts\test-alerting.sh telegram
    & GOTO END
)

:STATUS
docker-compose ps

:END
"@
    $batContent | Set-Content "$env:USERPROFILE\miniswg.bat" -Encoding ASCII
    
    # Añadir al PATH
    $userPath = [Environment]::GetEnvironmentVariable("Path", "User")
    if ($userPath -notlike "*$env:USERPROFILE*") {
        [Environment]::SetEnvironmentVariable("Path", "$userPath;$env:USERPROFILE", "User")
        Log "PATH actualizado (reinicia terminal para efecto)"
    }
    
    Log "Comando 'miniswg.bat' creado en $env:USERPROFILE"
}

function Configure-Firewall {
    Step "Configurando Firewall de Windows..."
    
    $ports = @(
        @{Name="Mini-SWG DNS UDP"; Port=53; Protocol="UDP"},
        @{Name="Mini-SWG DNS TCP"; Port=53; Protocol="TCP"},
        @{Name="Mini-SWG DoH"; Port=8053; Protocol="TCP"},
        @{Name="Mini-SWG Proxy"; Port=8080; Protocol="TCP"},
        @{Name="Mini-SWG Proxy UI"; Port=8081; Protocol="TCP"},
        @{Name="Mini-SWG Grafana"; Port=3000; Protocol="TCP"},
        @{Name="Mini-SWG Prometheus"; Port=9090; Protocol="TCP"},
        @{Name="Mini-SWG Alertmanager"; Port=9093; Protocol="TCP"}
    )
    
    foreach ($p in $ports) {
        $ruleName = $p.Name
        if (-not (Get-NetFirewallRule -DisplayName $ruleName -ErrorAction SilentlyContinue)) {
            New-NetFirewallRule -DisplayName $ruleName -Direction Inbound -Action Allow -Protocol $p.Protocol -LocalPort $p.Port -Profile Any | Out-Null
            Log "Regla firewall: $ruleName (puerto $($p.Protocol)/$($p.Port))"
        }
    }
    
    Log "Reglas de firewall configuradas"
}

function Start-Stack {
    Step "Iniciando stack Mini-SWG..."
    
    docker-compose up -d
    
    Info "Esperando servicios..."
    Start-Sleep 15
    
    $services = @("redis", "opa", "coredns", "dns-proxy", "mitmproxy", "content-api", "threat-sync", "prometheus", "grafana", "loki", "promtail", "alertmanager")
    $failed = 0
    
    foreach ($svc in $services) {
        $status = docker-compose ps $svc
        if ($status -match "Up") {
            Log "  [OK] $svc"
        } else {
            Warn "  [FAIL] $svc - revisa: docker-compose logs $svc"
            $failed++
        }
    }
    
    if ($failed -eq 0) { Log "Todos los servicios iniciados correctamente" }
    else { Warn "$failed servicios con problemas" }
}

function Verify-Installation {
    Step "Verificando instalación..."
    
    # DNS
    try { Resolve-DnsName google.com -Server 127.0.0.1 -Port 5353 -ErrorAction Stop | Out-Null; Log "  [OK] DNS Proxy: Resolviendo" }
    catch { Warn "  [FAIL] DNS Proxy: No resuelve" }
    
    # Proxy
    try { $r = Invoke-WebRequest -Uri "http://httpbin.org/get" -Proxy "http://127.0.0.1:8080" -TimeoutSec 10 -UseBasicParsing; if ($r.Content -match "origin") { Log "  [OK] TLS Proxy: Funcionando" } else { Warn "  [FAIL] TLS Proxy: Respuesta inesperada" } }
    catch { Warn "  [FAIL] TLS Proxy: $_" }
    
    # API
    try { $r = Invoke-WebRequest -Uri "http://127.0.0.1:8000/health" -TimeoutSec 5 -UseBasicParsing; if ($r.Content -match "healthy") { Log "  [OK] Content API: Healthy" } else { Warn "  [FAIL] Content API: Respuesta inesperada" } }
    catch { Warn "  [FAIL] Content API: $_" }
    
    # Grafana
    try { $r = Invoke-WebRequest -Uri "http://127.0.0.1:3000/api/health" -TimeoutSec 5 -UseBasicParsing; if ($r.Content -match "ok") { Log "  [OK] Grafana: OK" } else { Warn "  [FAIL] Grafana: Respuesta inesperada" } }
    catch { Warn "  [FAIL] Grafana: $_" }
}

function Print-Final {
    $localIp = $script:localIp
    if (-not $localIp) {
        $localIp = (Get-NetIPAddress -AddressFamily IPv4 -InterfaceAlias ((Get-NetRoute -DestinationPrefix "0.0.0.0/0").InterfaceAlias) | Select-Object -First 1).IPAddress
    }
    
    Write-Host ""
    Write-Host "==========================================" -ForegroundColor Green
    Write-Host "  Mini-SWG v$Version INSTALADO Y FUNCIONANDO" -ForegroundColor Green
    Write-Host "==========================================" -ForegroundColor Green
    Write-Host ""
    Write-Host "Accesos Web:" -ForegroundColor Blue
    Write-Host "  Grafana:        http://$localIp:3000 (admin/miniswg123)"
    Write-Host "  Prometheus:     http://$localIp:9090"
    Write-Host "  Alertmanager:   http://$localIp:9093"
    Write-Host "  mitmproxy UI:   http://$localIp:8081"
    Write-Host "  Content API:    http://$localIp:8000/docs"
    Write-Host "  OPA:            http://$localIp:8181"
    Write-Host ""
    Write-Host "Proxy Configuration:" -ForegroundColor Blue
    Write-Host "  HTTP/HTTPS:     $localIp:8080"
    Write-Host "  DNS:            $localIp:5353"
    Write-Host "  DoH:            https://$localIp:8053/dns-query"
    Write-Host ""
    Write-Host "CA Certificate:" -ForegroundColor Blue
    Write-Host "  $(Get-Location)\mitmproxy\ca\mitmproxy-ca.pem"
    Write-Host "  $(Get-Location)\mitmproxy\ca\mitmproxy-ca.p12"
    Write-Host ""
    Write-Host "Gestión:" -ForegroundColor Blue
    Write-Host "  miniswg.bat start|stop|restart|logs|status|update|test"
    Write-Host ""
    Write-Host "PASOS PENDIENTES (OBLIGATORIOS):" -ForegroundColor Yellow
    Write-Host "  1. Edita credenciales alertas: notepad $(Get-Location)\.env"
    Write-Host "  2. Añade TUS bancos: notepad $(Get-Location)\mitmproxy\config.yaml"
    Write-Host "  3. Importa CA: Import-Certificate -FilePath mitmproxy\ca\mitmproxy-ca.pem -CertStoreLocation Cert:\LocalMachine\Root"
    Write-Host "  4. Proxy en dispositivos: $localIp:8080 / DNS: $localIp:5353"
    Write-Host "  5. Verifica: miniswg.bat test"
    Write-Host ""
    Write-Host "==========================================" -ForegroundColor Green
}

# =============================================================================
# MAIN
# =============================================================================

Show-Banner
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = [Security.Principal.WindowsPrincipal]::new($identity)
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    Err "Ejecutar como Administrador (click derecho -> Run as Administrator)"
}
Log "Ejecutando como Administrador"

$ram = [math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory / 1GB, 1)
$cpu = (Get-CimInstance Win32_Processor).NumberOfLogicalProcessors
$free = [math]::Round((Get-PSDrive C).Free / 1GB, 1)
Log "Hardware: ${ram}GB RAM | ${cpu} cores | ${free}GB libre"
if ($ram -lt 4) { Warn "RAM < 4GB" }
if ($free -lt 10) { Warn "Disco < 10GB" }

$confirm = Read-Host "Continuar instalación? (y/N)"
if ($confirm -notin @('y','Y')) { exit 0 }

if (-not $SkipDocker) { Install-Docker }

$releaseUrl = "https://github.com/$Repo/releases/latest/download/mini-swg-v$Version.tar.gz"
if (-not (Test-Path $InstallPath)) { New-Item -ItemType Directory -Force -Path $InstallPath | Out-Null }
Set-Location $InstallPath
Log "Descargando release..."
Invoke-WebRequest -Uri "https://github.com/$Repo/releases/latest/download/mini-swg-v$Version.tar.gz" -OutFile "mini-swg.tar.gz" -UseBasicParsing
Log "Extrayendo..."
tar -xzf mini-swg.tar.gz
Set-Location "mini-swg-v$Version\mini-swg"
Log "Release extraído en $(Get-Location)"

Configure-Environment
Configure-LAN
Create-Shortcuts
Configure-Firewall
Start-Stack
Verify-Installation
Print-Final

Log "¡Instalación completada! Mini-SWG listo para proteger tu red."
