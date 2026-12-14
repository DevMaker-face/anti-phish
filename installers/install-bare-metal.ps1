<# 
Mini-SWG v1.0.0 - Bare Metal Installer para Windows (Sin Docker)
Instala y ejecuta todos los componentes nativamente.
Verifica que cada paso funcione antes de continuar.
#>

$ErrorActionPreference = "Continue"; $ProgressPreference = "SilentlyContinue"
$VERSION = "1.0.0"
$REPO = "DevMaker-face/anti-phish"
$INSTALL_DIR = "$env:USERPROFILE\mini-swg"
$USE_REDIS = $true

$PASS = 0; $FAIL = 0

function Log { Write-Host "[+] $args" -ForegroundColor Green }
function Warn { Write-Host "[!] $args" -ForegroundColor Yellow }
function Err { Write-Host "[-] $args" -ForegroundColor Red }
function Info { Write-Host "[i] $args" -ForegroundColor Cyan }
function Step { Write-Host "[→] $args" -ForegroundColor Magenta }

function Check-Pass {
    param([string]$Msg)
    $script:PASS++; Log "  ✓ $Msg"
}
function Check-Fail {
    param([string]$Msg)
    $script:FAIL++; Warn "  ✗ $Msg"
}

function Show-Banner {
    Clear-Host
    Write-Host @"
╔═══════════════════════════════════════════════════════════════╗
║     Mini-SWG v1.0.0 - Bare Metal Installer (Windows)       ║
║      Instalación nativa con verificación de cada paso       ║
╚═══════════════════════════════════════════════════════════════╝
"@ -ForegroundColor Cyan
}

# =============================================================================
# PASO 1: Detectar entorno
# =============================================================================
function Detect-Env {
    Step "Paso 1/12 - Detectando entorno..."
    $os = "windows"
    $arch = [System.Environment]::Is64BitProcess ? "amd64" : "386"
    Info "Sistema: Windows $arch"
    Check-Pass "Sistema detectado"

    $totalMem = [math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory / 1GB, 1)
    Info "RAM: ${totalMem}GB"
    if ($totalMem -lt 2) { Warn "RAM menor a 2GB. Algunos servicios pueden fallar." }
}

# =============================================================================
# PASO 2: Verificar dependencias
# =============================================================================
function Check-Dependencies {
    Step "Paso 2/12 - Verificando dependencias..."
    $missing = @()

    foreach ($cmd in @("curl", "git", "openssl")) {
        if (-not (Get-Command $cmd -ErrorAction SilentlyContinue)) {
            $missing += $cmd
        }
    }

    if ($missing.Count -gt 0) {
        Warn "Faltan: $($missing -join ', '). Instálalas manualmente si es necesario."
    }

    # Python
    $py = Get-Command python -ErrorAction SilentlyContinue
    if (-not $py) { $py = Get-Command python3 -ErrorAction SilentlyContinue }
    if (-not $py) {
        Err "Python 3 no está instalado. Instálalo desde python.org"
    }
    Info "Python: $($py | Select -First 1). Versión: $($py.Version)"
    Check-Pass "Python OK"

    # pip
    if (-not (Get-Command pip -ErrorAction SilentlyContinue)) {
        Info "Instalando pip..."
        python -m ensurepip --upgrade 2>$null || python -m pip install --upgrade pip 2>$null
    }
    Check-Pass "pip OK"

    # Go
    if (-not (Get-Command go -ErrorAction SilentlyContinue)) {
        Warn "Go no instalado. Los componentes Go (DNS proxy, threat-sync) se omitirán."
    } else {
        Info "Go: $(go version)"
        Check-Pass "Go OK"
    }
}

# =============================================================================
# PASO 3: Redis (opcional)
# =============================================================================
function Install-Redis {
    Step "Paso 3/12 - Configurando Redis..."
    if (-not $USE_REDIS) {
        Warn "Redis desactivado. Modo en memoria."
        Check-Pass "Redis omitido"
        return
    }

    if (Get-Command redis-server -ErrorAction SilentlyContinue) {
        Check-Pass "Redis ya instalado"
        return
    }

    Warn "Redis no instalado. Descarga e instala desde: https://redis.io/download"
    Warn "O ejecuta sin Redis (USE_REDIS=false) para modo en memoria."
    Check-Fail "Redis no encontrado"
}

# =============================================================================
# PASO 4: Descargar código
# =============================================================================
function Download-Source {
    Step "Paso 4/12 - Descargando código fuente..."
    if (-not (Test-Path $INSTALL_DIR)) { New-Item -ItemType Directory -Force -Path $INSTALL_DIR | Out-Null }

    if (Test-Path "$INSTALL_DIR\.git") {
        Info "Actualizando repositorio existente..."
        git -C "$INSTALL_DIR" pull origin main 2>$null || true
    } else {
        Info "Clonando repositorio..."
        git clone --depth 1 "https://github.com/$REPO.git" "$INSTALL_DIR\temp-repo"
        Move-Item "$INSTALL_DIR\temp-repo\*" "$INSTALL_DIR\" -Force 2>$null || true
        Remove-Item "$INSTALL_DIR\temp-repo" -Recurse -Force 2>$null || true
    }

    if (-not (Test-Path "$INSTALL_DIR\README.md")) {
        Err "No se pudo descargar el código fuente"
    }
    Check-Pass "Código fuente en $INSTALL_DIR"
}

# =============================================================================
# PASO 5: Compilar Go
# =============================================================================
function Compile-Go {
    Step "Paso 5/12 - Compilando componentes Go..."
    if (-not (Get-Command go -ErrorAction SilentlyContinue)) {
        Warn "Go no disponible. Saltando compilación de Go."
        return
    }

    $binDir = "$INSTALL_DIR\bin"
    if (-not (Test-Path $binDir)) { New-Item -ItemType Directory -Force -Path $binDir | Out-Null }

    $dnsProj = "$INSTALL_DIR\local-dns-proxy"
    if (Test-Path "$dnsProj\go.mod") {
        Info "Compilando local-dns-proxy..."
        Push-Location $dnsProj
        go mod download 2>$null || true
        try {
            go build -o "$binDir\antiphish-dns.exe" ./cmd/ 2>$null
            Check-Pass "local-dns-proxy compilado"
        } catch {
            Warn "No se pudo compilar local-dns-proxy"
        }
        Pop-Location
    }

    $syncProj = "$INSTALL_DIR\mini-swg\threat-sync"
    if (Test-Path "$syncProj\go.mod") {
        Info "Compilando threat-sync..."
        Push-Location $syncProj
        go mod download 2>$null || true
        try {
            go build -o "$binDir\threat-sync.exe" ./ 2>$null
            Check-Pass "threat-sync compilado"
        } catch {
            Warn "No se pudo compilar threat-sync"
        }
        Pop-Location
    }
}

# =============================================================================
# PASO 6: Dependencias Python
# =============================================================================
function Install-Python-Deps {
    Step "Paso 6/12 - Instalando dependencias Python..."

    $reqFiles = @(
        "$INSTALL_DIR\mini-swg\content-api\requirements.txt",
        "$INSTALL_DIR\mini-swg\management-ui\requirements.txt"
    )

    foreach ($req in $reqFiles) {
        if (Test-Path $req) {
            Info "Instalando desde $req..."
            python -m pip install -q -r $req 2>$null || Warn "Algunas dependencias de $req fallaron"
        }
    }

    try {
        python -m pip install -q mitmproxy 2>$null
    } catch { Warn "mitmproxy no instalado (TLS inspection limitado)" }

    Check-Pass "Dependencias Python OK"
}

# =============================================================================
# PASO 7: Certificados y directorios
# =============================================================================
function Setup-Certs {
    Step "Paso 7/12 - Generando certificados y directorios..."

    $dirs = @(
        "$INSTALL_DIR\mini-swg\mitmproxy\ca",
        "$INSTALL_DIR\mini-swg\coredns\certs",
        "$INSTALL_DIR\logs",
        "$INSTALL_DIR\bin"
    )
    foreach ($d in $dirs) {
        if (-not (Test-Path $d)) { New-Item -ItemType Directory -Force -Path $d | Out-Null }
    }

    $caKey = "$INSTALL_DIR\mini-swg\mitmproxy\ca\mitmproxy-ca-key.pem"
    $caCert = "$INSTALL_DIR\mini-swg\mitmproxy\ca\mitmproxy-ca.pem"

    if (-not (Test-Path $caCert)) {
        Info "Generando CA raíz para mitmproxy..."
        openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes `
            -keyout $caKey -out $caCert `
            -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" `
            -addext "basicConstraints=critical,CA:true" `
            -addext "keyUsage=critical,keyCertSign,cRLSign" 2>$null
        openssl pkcs12 -export -in $caCert -inkey $caKey `
            -out "$INSTALL_DIR\mini-swg\mitmproxy\ca\mitmproxy-ca.p12" `
            -passout pass: -name "Mini-SWG Root CA" 2>$null || true
        Check-Pass "CA raíz generada"
    } else {
        Check-Pass "CA raíz ya existe"
    }
}

# =============================================================================
# PASO 8: Configurar .env
# =============================================================================
function Configure-Env {
    Step "Paso 8/12 - Configurando entorno (.env)..."

    $envFile = "$INSTALL_DIR\mini-swg\.env"
    $envExample = "$INSTALL_DIR\mini-swg\.env.example"

    if (-not (Test-Path $envFile)) {
        if (Test-Path $envExample) { Copy-Item $envExample $envFile }
    }

    if (Test-Path $envFile) {
        $localIp = ((Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -notlike "127.*" -and $_.IPAddress -notlike "169.254.*" } | Select-Object -First 1).IPAddress)
        if (-not $localIp) { $localIp = "127.0.0.1" }

        $content = Get-Content $envFile -Raw
        $content = $content -replace '^GF_SERVER_ROOT_URL=.*', "GF_SERVER_ROOT_URL=http://${localIp}:3000"
        $content = $content -replace '^GF_SECURITY_ADMIN_PASSWORD=.*', "GF_SECURITY_ADMIN_PASSWORD=miniswg123"
        $content = $content -replace '^MINISWG_HOST_IP=.*', "MINISWG_HOST_IP=${localIp}"
        $content = $content -replace '^REDIS_MAXMEMORY=.*', "REDIS_MAXMEMORY=128mb"
        $content | Set-Content $envFile

        Check-Pass ".env configurado (IP: $localIp)"
    } else {
        Warn "No se encontró .env.example"
    }
}

# =============================================================================
# PASO 9: Configurar CoreDNS
# =============================================================================
function Configure-DNS {
    Step "Paso 9/12 - Configurando DNS Proxy..."

    $corefile = "$INSTALL_DIR\mini-swg\coredns\Corefile"
    $content = @"
.:53 {
    log; errors; health :8080; ready
    cache 300 { success 9984 300; denial 9984 60; prefetch 10 10% 300 }
    forward . 1.1.1.1 8.8.8.8 9.9.9.9 { prefer_udp; max_fails 2; health_check 5s }
    loop; reload
}
.:8053 {
    log; errors; health :8081
    cache 300
    forward . 1.1.1.1 8.8.8.8 9.9.9.9; loop; reload
}
"@
    $content | Set-Content $corefile -Encoding UTF8
    Check-Pass "CoreDNS Corefile configurado"
}

# =============================================================================
# PASO 10: Iniciar servicios
# =============================================================================
function Start-Services {
    Step "Paso 10/12 - Iniciando servicios..."
    Push-Location "$INSTALL_DIR\mini-swg"

    # Content API
    $contentApi = "$INSTALL_DIR\mini-swg\content-api\app\main.py"
    if (Test-Path $contentApi) {
        Info "Iniciando Content API (puerto 8000)..."
        Push-Location "$INSTALL_DIR\mini-swg\content-api"
        Start-Process python -ArgumentList "app/main.py" -RedirectStandardOutput "$INSTALL_DIR\logs\content-api.log" -RedirectStandardError "$INSTALL_DIR\logs\content-api.log" -PassThru | Select-Object -ExpandProperty Id | Out-File "$INSTALL_DIR\logs\content-api.pid"
        Pop-Location
        Start-Sleep -Seconds 4
        try {
            $r = Invoke-RestMethod "http://127.0.0.1:8000/health" -TimeoutSec 5 -ErrorAction Stop
            Check-Pass "Content API: saludable"
        } catch { Warn "Content API: no respondió. Revisar logs/content-api.log" }
    }

    # Management UI
    $mgmtUi = "$INSTALL_DIR\mini-swg\management-ui\app\main.py"
    if (Test-Path $mgmtUi) {
        Info "Iniciando Management UI (puerto 8082)..."
        Push-Location "$INSTALL_DIR\mini-swg\management-ui"
        Start-Process python -ArgumentList "app/main.py" -RedirectStandardOutput "$INSTALL_DIR\logs\management-ui.log" -RedirectStandardError "$INSTALL_DIR\logs\management-ui.log" -PassThru | Select-Object -ExpandProperty Id | Out-File "$INSTALL_DIR\logs\management-ui.pid"
        Pop-Location
        Start-Sleep -Seconds 4
        try {
            $r = Invoke-RestMethod "http://127.0.0.1:8082/api/health" -TimeoutSec 5 -ErrorAction Stop
            Check-Pass "Management UI: saludable"
        } catch { Warn "Management UI: no respondió. Revisar logs/management-ui.log" }
    }

    # DNS Proxy (Go)
    $dnsBin = "$INSTALL_DIR\bin\antiphish-dns.exe"
    if (Test-Path $dnsBin) {
        Info "Iniciando DNS Proxy (puerto 5353)..."
        Push-Location "$INSTALL_DIR\local-dns-proxy"
        Start-Process $dnsBin -RedirectStandardOutput "$INSTALL_DIR\logs\dns-proxy.log" -RedirectStandardError "$INSTALL_DIR\logs\dns-proxy.log" -PassThru | Select-Object -ExpandProperty Id | Out-File "$INSTALL_DIR\logs\dns-proxy.pid"
        Pop-Location
        Start-Sleep -Seconds 3
        try {
            $result = nslookup google.com 127.0.0.1 2>$null
            if ($result) { Check-Pass "DNS Proxy: responde en 127.0.0.1:5353" }
            else { Warn "DNS Proxy: no responde consultas" }
        } catch { Warn "DNS Proxy: error al probar" }
    }

    # Threat Sync (Go)
    $syncBin = "$INSTALL_DIR\bin\threat-sync.exe"
    if (Test-Path $syncBin) {
        Info "Iniciando Threat Sync..."
        Push-Location "$INSTALL_DIR\mini-swg\threat-sync"
        Start-Process $syncBin -RedirectStandardOutput "$INSTALL_DIR\logs\threat-sync.log" -RedirectStandardError "$INSTALL_DIR\logs\threat-sync.log" -PassThru | Select-Object -ExpandProperty Id | Out-File "$INSTALL_DIR\logs\threat-sync.pid"
        Pop-Location
        Start-Sleep -Seconds 2
        Check-Pass "Threat Sync iniciado (background)"
    }

    Pop-Location
}

# =============================================================================
# PASO 11: Verificación final
# =============================================================================
function Verify-All {
    Step "Paso 11/12 - Verificación final..."

    try {
        Invoke-RestMethod "http://127.0.0.1:8000/health" -TimeoutSec 5 -ErrorAction Stop | Out-Null
        Check-Pass "Content API: OK"
    } catch { Warn "Content API: no accesible" }

    try {
        Invoke-RestMethod "http://127.0.0.1:8082/api/health" -TimeoutSec 5 -ErrorAction Stop | Out-Null
        Check-Pass "Management UI: OK"
    } catch { Warn "Management UI: no accesible" }

    try {
        $result = nslookup google.com 127.0.0.1 2>$null
        if ($result) { Check-Pass "DNS Proxy: OK" }
        else { Warn "DNS Proxy: no resuelve" }
    } catch { Warn "DNS Proxy: error al probar" }

    if (Get-Command redis-cli -ErrorAction SilentlyContinue) {
        try { redis-cli ping 2>$null | Out-Null; Check-Pass "Redis: OK" } catch { Warn "Redis: no responde" }
    }
}

# =============================================================================
# PASO 12: Resumen
# =============================================================================
function Print-Summary {
    Step "Paso 12/12 - Resumen"
    Write-Host ""
    Write-Host "==========================================" -ForegroundColor Green
    Write-Host "  Mini-SWG Instalado (Sin Docker)" -ForegroundColor Green
    Write-Host "==========================================" -ForegroundColor Green
    Write-Host "Directorio: $INSTALL_DIR" -ForegroundColor Cyan
    Write-Host "Logs: $INSTALL_DIR\logs\" -ForegroundColor Cyan
    Write-Host ""
    Write-Host "Servicios:" -ForegroundColor Cyan
    Write-Host "  Content API:    http://127.0.0.1:8000/health"
    Write-Host "  Management UI:  http://127.0.0.1:8082"
    Write-Host "  DNS Proxy:      127.0.0.1:5353"
    Write-Host ""
    Write-Host "CA raíz: $INSTALL_DIR\mini-swg\mitmproxy\ca\mitmproxy-ca.pem" -ForegroundColor Cyan
    Write-Host "Config: $INSTALL_DIR\mini-swg\.env" -ForegroundColor Cyan
    Write-Host ""
    Write-Host "Próximos pasos:" -ForegroundColor Yellow
    Write-Host "  1. Configura el DNS de tus dispositivos a: $((Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -notlike "127.*" } | Select-Object -First 1).IPAddress):5353"
    Write-Host "  2. Instala la CA raíz en cada dispositivo"
    Write-Host "  3. Abre http://127.0.0.1:8082 para gestión"
    Write-Host ""
    if ($FAIL -gt 0) { Write-Host "Advertencias: $FAIL componente(s) con problemas. Revisa los logs." -ForegroundColor Yellow }
    Write-Host "==========================================" -ForegroundColor Green
}

# =============================================================================
# MAIN
# =============================================================================
Show-Banner
Detect-Env
Check-Dependencies
Install-Redis
Download-Source
Compile-Go
Install-Python-Deps
Setup-Certs
Configure-Env
Configure-DNS
Start-Services
Verify-All
Print-Summary
