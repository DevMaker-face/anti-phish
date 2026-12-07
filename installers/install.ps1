<# 
Mini-SWG v1.0.0 - Windows PowerShell Installer (100% Automático)
Instala Docker, descarga release, configura y deja funcionando
#>

param([string]$InstallPath = "$env:ProgramFiles\mini-swg", [switch]$SkipDocker = $false)

$ErrorActionPreference = "Stop"; $ProgressPreference = "SilentlyContinue"
function Log { Write-Host "[+] $args" -Fore Green }
function Warn { Write-Host "[!] $args" -Fore Yellow }
function Err { Write-Host "[-] $args" -Fore Red; Read-Host "Enter para salir"; exit 1 }
function Step { Write-Host "[→] $args" -Fore Magenta }
function Log { Write-Host "[+] $args" -Fore Green }
function Warn { Write-Host "[!] $args" -Fore Yellow }
function Err { Write-Host "[-] $args" -Fore Red; Read-Host "Enter para salir"; exit 1 }
function Info { Write-Host "[i] $args" -Fore Cyan }
function Step { Write-Host "[→] $args" -Fore Magenta }

function Show-Banner {
    Clear-Host
    Write-Host @"
╔═══════════════════════════════════════════════════════════════╗
║           Mini-SWG v1.0.0 - Windows Installer                ║
║      Personal Secure Web Gateway - Zero Cost, Zero Cloud      ║
║                    100% AUTOMÁTICO                            ║
╚═══════════════════════════════════════════════════════════════╝
"@ -Fore Cyan
}

function Check-Admin {
    $id = [Security.Principal.WindowsIdentity]::GetCurrent()
    $pr = [Security.Principal.WindowsPrincipal]::new($id)
    if (-not $pr.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { Err "Ejecutar como Admin" }
    Log "Admin OK"
}

function Install-Docker {
    Step "Instalando Docker Desktop..."
    if (Get-Command docker -ea 0) { Log "Docker: $(docker --version)"; return }
    $url = "https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe"
    $inst = "$env:TEMP\DockerDesktopInstaller.exe"
    Log "Descargando..."; iwr -Uri $url -OutFile $inst -UseBasicParsing
    Log "Instalando..."; Start-Process -FilePath $inst -Args "install --quiet --accept-license --backend=wsl-2" -Wait
    ri $inst -ea 0; Start-Sleep 15
    if (Get-Command docker -ea 0) { Log "Docker: $(docker --version)" } else { Warn "Reinicia terminal" }
}

function Download-Release {
    Step "Descargando release..."
    $ip = "https://github.com/DevMaker-face/anti-phish/releases/latest/download/mini-swg-v1.0.0.tar.gz"
    if (-not (Test-Path $InstallPath)) { ni -ItemType Directory -Force -Path $InstallPath | Out-Null }
    sl $InstallPath
    Log "Descargando..."; iwr "https://github.com/DevMaker-face/anti-phish/releases/latest/download/mini-swg-v1.0.0.tar.gz" -OutFile "mini-swg.tar.gz" -UseBasicParsing
    Log "Extrayendo..."; tar -xzf mini-swg.tar.gz; sl "mini-swg-v1.0.0\mini-swg"
    Log "Release en $(gl)"
}

function Configure-Env {
    Step "Configurando..."
    if (-not (Test-Path .env)) { cp .env.example .env; Log ".env creado" }
    $caDir="mitmproxy\ca"; $caCert="$caDir\mitmproxy-ca.pem"; $caKey="$caDir\mitmproxy-ca-key.pem"
    if (-not (Test-Path $caDir)) { ni -ItemType Directory -Force -Path $caDir | Out-Null }
    if (-not (Test-Path $caCert)) {
        Log "Generando CA..."
        openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes -keyout $caKey -out $caCert -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" -addext "basicConstraints=critical,CA:true" -addext "keyUsage=critical,keyCertSign,cRLSign" 2>$null
        openssl pkcs12 -export -in $caCert -inkey $caKey -out "$caDir\mitmproxy-ca.p12" -passout pass: -name "Mini-SWG Root CA" 2>$null
        Log "CA generada"
    }
    $localIp = (Get-NetIPAddress -AddressFamily IPv4 -InterfaceAlias ((Get-NetRoute -DestinationPrefix "0.0.0.0/0").InterfaceAlias) | Select -First 1).IPAddress
    if ($localIp) { (gc .env) -replace 'GF_SERVER_ROOT_URL=.*', "GF_SERVER_ROOT_URL=http://$localIp:3000" | sc .env; $script:localIp=$localIp; Log "IP: $localIp" }
}

function Configure-LAN {
    Step "Configurando LAN..."
    $corefile = @"
.:53 { log; errors; health :8080; prometheus :9153; ready; cache 300 { success 9984 300; denial 9984 60; prefetch 10 10% 300 }; forward . 1.1.1.1 8.8.8.8 9.9.9.9 { prefer_udp; max_fails 2; health_check 5s; policy sequential }; loop; reload }
.:8053 { log; errors; health :8081; prometheus :9154; doh ./certs/server.pem ./certs/server.key { endpoint /dns-query }; cache 300; forward . 1.1.1.1 8.8.8.8 9.9.9.9; loop; reload }
"@
    $corefile | sc coredns\Corefile -Enc UTF8
    if (-not (Test-Path "coredns\certs")) { ni -ItemType Directory -Force -Path "coredns\certs" | Out-Null }
    if (-not (Test-Path "coredns\certs\server.pem")) { openssl req -x509 -newkey rsa:2048 -nodes -days 365 -keyout coredns\certs\server.key -out coredns\certs\server.pem -subj "/CN=mini-swg.local" -addext "subjectAltName=DNS:mini-swg.local,IP:127.0.0.1,IP:$localIp" 2>$null }
    $override = @"
version: '3.8'
services:
  coredns: { ports: ["53:53/udp","53:53/tcp","8053:8053"]; cap_add: [NET_BIND_SERVICE]; sysctls: [net.ipv4.ip_unprivileged_port_start=0] }
  mitmproxy: { ports: ["8080:8080","8081:8081"]; environment: [MITMPROXY_CA_DIR=/home/mitmproxy/.mitmproxy] }
  dns-proxy: { ports: ["5353:5353/udp","5353:5353/tcp"]; cap_add: [NET_BIND_SERVICE] }
  grafana: { environment: [GF_SERVER_ROOT_URL=http://$localIp:3000, GF_SERVER_DOMAIN=$localIp] }
  prometheus: { command: ['--config.file=/etc/prometheus/prometheus.yml','--storage.tsdb.path=/prometheus','--storage.tsdb.retention.time=30d','--web.enable-lifecycle','--web.listen-address=0.0.0.0:9090'] }
  grafana: { environment: [GF_SERVER_ROOT_URL=http://$localIp:3000, GF_SERVER_DOMAIN=$localIp, GF_SERVER_HTTP_ADDR=0.0.0.0, GF_SERVER_HTTP_PORT=3000] }
  alertmanager: { command: ['--config.file=/etc/alertmanager/config.yml','--storage.path=/alertmanager','--web.listen-address=0.0.0.0:9093','--web.external-url=http://$localIp:9093'] }
  loki: { command: '-config.file=/etc/loki/local-config.yaml -target=all' }
  promtail: { volumes: ['/var/log:/var/log:ro', './mitmproxy:/var/log/mitmproxy:ro'] }
"@
    $override | sc docker-compose.override.yml -Enc UTF8
    Log "Config LAN lista"
}

function Create-Shortcuts {
    Step "Creando accesos..."
    $bat = @"
@echo off
CD /D "$(gl)"
IF "%%1"=="" GOTO STATUS
IF /I "%%1"=="start" docker-compose up -d & GOTO END
IF /I "%%1"=="stop" docker-compose down & GOTO END
IF /I "%%1"=="restart" docker-compose restart & GOTO END
IF /I "%%1"=="logs" docker-compose logs -f %%2 & GOTO END
IF /I "%%1"=="status" docker-compose ps & GOTO END
IF /I "%%1"=="update" git pull &^& docker-compose pull &^& docker-compose up -d --build & GOTO END
IF /I "%%1"=="clean" docker-compose down -v --remove-orphans & GOTO END
IF /I "%%1"=="test" (echo Testing DNS... & nslookup google.com 127.0.0.1 & echo Testing Proxy... & curl -s -x http://127.0.0.1:8080 http://httpbin.org/get & echo Testing API... & curl -s http://127.0.0.1:8000/health & echo Testing Alerting... & .\scripts\test-alerting.sh telegram & GOTO END)
:STATUS
docker-compose ps
:END
"@
    $bat | sc "$env:USERPROFILE\miniswg.bat" -Enc ASCII
    $up = [Environment]::GetEnvironmentVariable("Path","User")
    if ($up -notlike "*$env:USERPROFILE*") { [Environment]::SetEnvironmentVariable("Path","$up;$env:USERPROFILE","User"); Log "PATH actualizado" }
    Log "miniswg.bat en %USERPROFILE%"
}

function Configure-Firewall {
    Step "Firewall..."
    @(@{N="Mini-SWG DNS UDP";P=53;Pr="UDP"},@{N="Mini-SWG DNS TCP";P=53;Pr="TCP"},@{N="Mini-SWG DoH";P=8053;Pr="TCP"},@{N="Mini-SWG Proxy";P=8080;Pr="TCP"},@{N="Mini-SWG Proxy UI";P=8081;Pr="TCP"},@{N="Mini-SWG Grafana";P=3000;Pr="TCP"},@{N="Mini-SWG Prometheus";P=9090;Pr="TCP"},@{N="Mini-SWG Alertmanager";P=9093;Pr="TCP"}) | % {
        if (-not (Get-NetFirewallRule -DisplayName $_.N -ea 0)) { New-NetFirewallRule -DisplayName $_.N -Dir In -Action Allow -Protocol $_.Pr -LocalPort $_.P -Profile Any | Out-Null; Log "FW: $($_.N) ($($_.Pr)/$($_.P))" }
    }
}

function Start-Stack {
    Step "Iniciando stack..."; docker-compose up -d; Start-Sleep 15
    $svcs=@("redis","opa","coredns","dns-proxy","mitmproxy","content-api","threat-sync","prometheus","grafana","loki","promtail","alertmanager"); $f=0
    foreach($s in $svcs){ if((docker-compose ps $s) -match "Up"){Log "  [OK] $s"}else{Warn "  [FAIL] $s";$f++}}
    if($f-eq0){Log "Todos OK"}else{Warn "$f fallaron"}
}

function Verify { Step "Verificando..."; $ip=(Get-NetIPAddress -AddressFamily IPv4 -InterfaceAlias ((Get-NetRoute -DestinationPrefix "0.0.0.0/0").InterfaceAlias)|Select -First 1).IPAddress; Resolve-DnsName google.com -Server 127.0.0.1 -Port 5353 -ea 0|Out-Null && Log "✓ DNS"||Warn "DNS fail"; iwr -Uri "http://httpbin.org/get" -Proxy "http://127.0.0.1:8080" -TimeoutSec 10 -UseBasicParsing | select -exp Content | sls "origin" >$null && Log "✓ Proxy"||Warn "Proxy fail"; iwr "http://127.0.0.1:8000/health" -TimeoutSec 5 -UseBasicParsing | sls "healthy" >$null && Log "✓ API"||Warn "API fail"; iwr "http://127.0.0.1:3000/api/health" -TimeoutSec 5 -UseBasicParsing | sls "ok" >$null && Log "✓ Grafana"||Warn "Grafana fail" }

function Print-Final {
    $ip=$script:localIp??(Get-NetIPAddress -AddressFamily IPv4 -InterfaceAlias ((Get-NetRoute -DestinationPrefix "0.0.0.0/0").InterfaceAlias)|Select -First 1).IPAddress
    Write-Host "`n==========================================" -Fore Green; Write-Host "  Mini-SWG INSTALADO" -Fore Green; Write-Host "==========================================" -Fore Green
    Write-Host "`nGrafana: http://$ip:3000 (admin/miniswg123)"; Write-Host "Proxy: $ip:8080 | DNS: $ip:5353"
    Write-Host "`nGestión: miniswg.bat start|stop|restart|logs|status|update|test"
    Write-Host "`nEditar: notepad .env y notepad mitmproxy\config.yaml"; Write-Host "==========================================" -Fore Green
}

# MAIN
Show-Banner
$ident=[Security.Principal.WindowsIdentity]::GetCurrent(); $pr=[Security.Principal.WindowsPrincipal]::new($ident)
if(-not $pr.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)){Err "Ejecutar como Admin"} Log "Admin OK"
$ram=[math]::Round((gcim Win32_ComputerSystem).TotalPhysicalMemory/1GB,1); $cpu=(gcim Win32_Processor).NumberOfLogicalProcessors; $free=[math]::Round((gpdr C).Free/1GB,1)
Log "Hardware: ${ram}GB RAM | ${cpu} cores | ${free}GB libre"; if($ram -lt 4){Warn "RAM<4GB"}; if($free -lt 10){Warn "Disco<10GB"}
$confirm=Read-Host "Continuar? (y/N)"; if($confirm-notin 'y','Y'){exit 0}
if(-not $SkipDocker){Install-Docker}
Download-Release; Configure-Env; Configure-LAN; Create-Shortcuts; Configure-Firewall; Start-Stack; Verify; Print-Final
Log "¡Instalación completada!"
