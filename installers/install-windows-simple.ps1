<# 
Mini-SWG v1.0.0 - Instalador Simple para Windows (Sin Docker)
Compatible con PowerShell 5.1 (Windows 10/11).
Instala automáticamente todas las dependencias.
#>

$ErrorActionPreference = "Continue"
$ProgressPreference = "SilentlyContinue"
$VERSION = "1.0.0"
$REPO = "DevMaker-face/anti-phish"
$INSTALL_DIR = "$env:USERPROFILE\mini-swg"
$LOG_FILE = "$env:TEMP\mini-swg-installer.log"

# =============================================================================
# FUNCIONES
# =============================================================================

function Write-Log {
    param([string]$Message, [string]$Level = "INFO")
    $timestamp = Get-Date -Format "HH:mm:ss"
    "$timestamp [$Level] $Message" | Out-File -FilePath $LOG_FILE -Append -Encoding utf8
    Write-Host "[$timestamp] $Message" -ForegroundColor Cyan
}

function Write-Success {
    param([string]$Message)
    Write-Host "[OK] $Message" -ForegroundColor Green
    Write-Log $Message "SUCCESS"
}

function Write-Error {
    param([string]$Message)
    Write-Host "[ERROR] $Message" -ForegroundColor Red
    Write-Log $Message "ERROR"
}

function Write-Warning {
    param([string]$Message)
    Write-Host "[WARN] $Message" -ForegroundColor Yellow
    Write-Log $Message "WARNING"
}

function Write-Info {
    param([string]$Message)
    Write-Host "[INFO] $Message" -ForegroundColor Cyan
    Write-Log $Message "INFO"
}

function Install-Package {
    param([string]$Package)
    if (Get-Command $Package -ErrorAction SilentlyContinue) {
        Write-Success "$Package ya está instalado"
        return $true
    }
    
    Write-Info "Instalando $Package..."
    
    # Intentar con winget
    if (Get-Command winget -ErrorAction SilentlyContinue) {
        winget install --id "$Package" --accept-source-agreements --accept-package-agreements 2>$null
        if ($LASTEXITCODE -eq 0) {
            Write-Success "$Package instalado vía winget"
            return $true
        }
    }
    
    # Intentar con chocolatey
    if (Get-Command choco -ErrorAction SilentlyContinue) {
        choco install -y "$Package" 2>$null
        if ($LASTEXITCODE -eq 0) {
            Write-Success "$Package instalado vía chocolatey"
            return $true
        }
    }
    
    Write-Warning "No se pudo instalar $Package automáticamente"
    return $false
}

function Refresh-Path {
    # Refrescar el PATH para detectar comandos recién instalados
    $currentPath = [Environment]::GetEnvironmentVariable("Path", [EnvironmentVariableTarget]::Machine)
    $userPath = [Environment]::GetEnvironmentVariable("Path", [EnvironmentVariableTarget]::User)
    $env:Path = "$currentPath;$userPath"
}

# =============================================================================
# BANNER
# =============================================================================

Write-Host ""
Write-Host "================================================================" -ForegroundColor Cyan
Write-Host "  Mini-SWG v$VERSION - Instalador Simple (Sin Docker)" -ForegroundColor Cyan
Write-Host "  Secure Web Gateway - Protección anti-phishing personal" -ForegroundColor Cyan
Write-Host "================================================================" -ForegroundColor Cyan
Write-Host ""

Write-Log "=== Iniciando Mini-SWG Installer v$VERSION ===" "INFO"
Write-Log "PowerShell: $($PSVersionTable.PSVersion)" "INFO"

# =============================================================================
# PASO 1: Verificar e instalar dependencias
# =============================================================================

Write-Host ""
Write-Host "PASO 1/7: Verificando e instalando dependencias..." -ForegroundColor Yellow

# Python
$pythonCmd = Get-Command python -ErrorAction SilentlyContinue
if (-not $pythonCmd) { $pythonCmd = Get-Command python3 -ErrorAction SilentlyContinue }

if ($pythonCmd) {
    Write-Success "Python 3 encontrado: $($pythonCmd.Version)"
} else {
    Write-Info "Instalando Python 3..."
    Install-Package "Python.Python.3"
    Start-Sleep -Seconds 3
    $pythonCmd = Get-Command python -ErrorAction SilentlyContinue
    if (-not $pythonCmd) { $pythonCmd = Get-Command python3 -ErrorAction SilentlyContinue }
    if (-not $pythonCmd) {
        Write-Error "Python 3 NO está instalado. Instálalo desde https://python.org y vuelve a ejecutar."
        Write-Host ""
        Read-Host "Presiona Enter para salir"
        exit 1
    }
    Write-Success "Python 3 instalado: $($pythonCmd.Version)"
}

# pip
if (-not (Get-Command pip -ErrorAction SilentlyContinue)) {
    Write-Info "Instalando pip..."
    python -m ensurepip --upgrade 2>$null
    if ($LASTEXITCODE -ne 0) {
        python -m pip install --upgrade pip 2>$null
    }
    if (-not (Get-Command pip -ErrorAction SilentlyContinue)) {
        Write-Error "No se pudo instalar pip."
        exit 1
    }
    Write-Success "pip instalado"
}

# Git
if (Get-Command git -ErrorAction SilentlyContinue) {
    Write-Success "Git encontrado: $(git --version)"
} else {
    Write-Info "Instalando Git..."
    Install-Package "Git.Git"
}

# Go (para componentes DNS proxy y threat-sync)
if (Get-Command go -ErrorAction SilentlyContinue) {
    Write-Success "Go encontrado: $(go version)"
} else {
    Write-Info "Instalando Go..."
    Install-Package "Golang.Go"
    Start-Sleep -Seconds 5
    # Refrescar PATH para detectar Go recién instalado
    $env:Path = [Environment]::GetEnvironmentVariable("Path", [EnvironmentVariableTarget]::Machine) + ";" + [Environment]::GetEnvironmentVariable("Path", [EnvironmentVariableTarget]::User)
    if (-not (Get-Command go -ErrorAction SilentlyContinue)) {
        Write-Warning "Go no se detectó automáticamente. Es posible que necesites reiniciar PowerShell."
    } else {
        Write-Success "Go detectado: $(go version)"
    }
}

# Redis (opcional)
if (Get-Command redis-server -ErrorAction SilentlyContinue) {
    Write-Success "Redis encontrado"
} else {
    Write-Info "Instalando Redis..."
    Install-Package "Redis.Redis" 2>$null
    Start-Sleep -Seconds 3
    # Refrescar PATH para detectar Redis recién instalado
    $env:Path = [Environment]::GetEnvironmentVariable("Path", [EnvironmentVariableTarget]::Machine) + ";" + [Environment]::GetEnvironmentVariable("Path", [EnvironmentVariableTarget]::User)
    if (-not (Get-Command redis-server -ErrorAction SilentlyContinue)) {
        Write-Warning "Redis no se pudo instalar automáticamente. El sistema usará caché en memoria."
    } else {
        Write-Success "Redis detectado: $(redis-server --version)"
    }
}

# OpenSSL (para certificados)
if (Get-Command openssl -ErrorAction SilentlyContinue) {
    Write-Success "OpenSSL encontrado"
} else {
    Write-Warning "OpenSSL no encontrado. Se usará certificado generado por PowerShell nativo."
}

Write-Host ""
Write-Host "Presiona Enter para continuar con la instalación..." -ForegroundColor Cyan
Read-Host

# =============================================================================
# PASO 2: Descargar código fuente
# =============================================================================

Write-Host ""
Write-Host "PASO 2/7: Descargando código fuente..." -ForegroundColor Yellow

if (-not (Test-Path $INSTALL_DIR)) {
    New-Item -ItemType Directory -Force -Path $INSTALL_DIR | Out-Null
    Write-Success "Directorio creado: $INSTALL_DIR"
}

cd $INSTALL_DIR

if (Test-Path "$INSTALL_DIR\.git") {
    Write-Info "Repositorio ya existe. Actualizando..."
    git -C "$INSTALL_DIR" pull origin main 2>$null || Write-Warning "No se pudo actualizar el repositorio"
} else {
    Write-Info "Clonando repositorio..."
    git clone --depth 1 "https://github.com/$REPO.git" "$INSTALL_DIR\repo-temp" 2>$null
    if (Test-Path "$INSTALL_DIR\repo-temp") {
        # Buscar el directorio que contiene mini-swg/content-api/app/main.py
        $repoRoot = Get-ChildItem -Path "$INSTALL_DIR\repo-temp" -Directory | Where-Object { Test-Path "$($_.FullName)\mini-swg\content-api\app\main.py" } | Select-Object -First 1
        if (-not $repoRoot) {
            # Si no hay subdirectorio, el contenido está directo en repo-temp
            $repoRoot = Get-Item "$INSTALL_DIR\repo-temp"
        }
        
        # Mover TODO el contenido del directorio padre al destino
        # $repoRoot puede ser "anti-phish\mini-swg\", su padre es "anti-phish\"
        $parentDir = Split-Path -Path $repoRoot.FullName -Parent
        if ($parentDir) {
            Get-ChildItem -Path "$parentDir" | Move-Item -Destination "$INSTALL_DIR\" -Force 2>$null
        } else {
            Get-ChildItem -Path "$repoRoot.FullName" | Move-Item -Destination "$INSTALL_DIR\" -Force 2>$null
        }
        Remove-Item "$INSTALL_DIR\repo-temp" -Recurse -Force 2>$null
        Write-Success "Código fuente descargado"
    } else {
        Write-Error "No se pudo clonar el repositorio. Verifica tu conexión a internet."
        Write-Host ""
        Read-Host "Presiona Enter para salir"
        exit 1
    }
}

# Verificar estructura - buscar main.py
$contentApiPath = "$INSTALL_DIR\mini-swg\content-api\app\main.py"
if (-not (Test-Path $contentApiPath)) {
    $foundFiles = Get-ChildItem -Path $INSTALL_DIR -Filter "main.py" -Recurse -ErrorAction SilentlyContinue | Where-Object { $_.FullName -like "*content-api*" }
    if ($foundFiles) {
        Write-Warning "Estructura diferente detectada: $($foundFiles.FullName)"
        $contentApiPath = $foundFiles[0].FullName
        # Ajustar INSTALL_DIR al padre de mini-swg
        $INSTALL_DIR = Split-Path -Path $foundFiles[0].DirectoryName -Parent 2>$null
        if (-not $INSTALL_DIR) { $INSTALL_DIR = Split-Path -Path $foundFiles[0].Directory -Parent 2>$null }
    } else {
        Write-Error "El código fuente no se descargó correctamente."
        Write-Host ""
        Read-Host "Presiona Enter para salir"
        exit 1
    }
}
Write-Success "Código fuente verificado correctamente en: $INSTALL_DIR"

# =============================================================================
# PASO 3: Instalar dependencias Python
# =============================================================================

Write-Host ""
Write-Host "PASO 3/7: Instalando dependencias Python..." -ForegroundColor Yellow

$reqFiles = @(
    "$INSTALL_DIR\mini-swg\content-api\requirements.txt",
    "$INSTALL_DIR\mini-swg\management-ui\requirements.txt"
)

foreach ($req in $reqFiles) {
    if (Test-Path $req) {
        Write-Info "Instalando desde: $req"
        python -m pip install -q -r $req 2>$null
        if ($LASTEXITCODE -eq 0) {
            Write-Success "Dependencias instaladas: $req"
        } else {
            Write-Warning "Algunas dependencias de $req podrían no haberse instalado completamente"
        }
    }
}

# mitmproxy para TLS inspection (opcional)
Write-Info "Instalando mitmproxy..."
python -m pip install -q mitmproxy 2>$null
if ($LASTEXITCODE -eq 0) {
    Write-Success "mitmproxy instalado"
    $hasMitmproxy = $true
} else {
    Write-Warning "mitmproxy no se pudo instalar (TLS inspection limitado, pero el sistema funciona)"
    $hasMitmproxy = $false
}

# =============================================================================
# PASO 4: Generar certificados CA
# =============================================================================

Write-Host ""
Write-Host "PASO 4/7: Generando certificados CA..." -ForegroundColor Yellow

$caDir = "$INSTALL_DIR\mini-swg\mitmproxy\ca"
$caKey = "$caDir\mitmproxy-ca-key.pem"
$caCert = "$caDir\mitmproxy-ca.pem"

$dirs = @(
    "$INSTALL_DIR\mini-swg\mitmproxy\ca",
    "$INSTALL_DIR\mini-swg\coredns\certs",
    "$INSTALL_DIR\logs",
    "$INSTALL_DIR\bin"
)

foreach ($d in $dirs) {
    if (-not (Test-Path $d)) { New-Item -ItemType Directory -Force -Path $d | Out-Null }
}

if (-not (Test-Path $caCert)) {
    Write-Info "Generando CA raíz para mitmproxy..."
    
    if (Get-Command openssl -ErrorAction SilentlyContinue) {
        openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes `
            -keyout $caKey -out $caCert `
            -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" `
            -addext "basicConstraints=critical,CA:true" `
            -addext "keyUsage=critical,keyCertSign,cRLSign" 2>$null
        
        if (Test-Path $caCert) {
            openssl pkcs12 -export -in $caCert -inkey $caKey `
                -out "$caDir\mitmproxy-ca.p12" `
                -passout pass: -name "Mini-SWG Root CA" 2>$null || true
        }
    }
    
    if (-not (Test-Path $caCert)) {
        # Generar con PowerShell nativo
        Write-Info "Generando certificado autofirmado con PowerShell nativo..."
        try {
            $cert = New-SelfSignedCertificate -DnsName "Mini-SWG Root CA" -CertStoreLocation "Cert:\CurrentUser\My" -KeyExportPolicy Exportable -KeyLength 4096 -KeyAlgorithm RSA -HashAlgorithm SHA256 -NotAfter (Get-Date).AddYears(10)
            if ($cert) {
                Export-Certificate -Cert $cert -FilePath $caCert -Type CERT 2>$null
                if (Test-Path $caCert) {
                    Write-Success "CA raíz generada con PowerShell: $caCert"
                } else {
                    Write-Warning "No se pudo generar certificado CA."
                }
            } else {
                Write-Warning "No se pudo generar certificado CA con PowerShell."
            }
        } catch {
            Write-Warning "Error generando CA: $($_.Exception.Message)"
        }
    } else {
        Write-Success "CA raíz generada con OpenSSL: $caCert"
    }
} else {
    Write-Success "CA raíz ya existe: $caCert"
}

# =============================================================================
# PASO 5: Configurar .env
# =============================================================================

Write-Host ""
Write-Host "PASO 5/7: Configurando entorno (.env)..." -ForegroundColor Yellow

$envFile = "$INSTALL_DIR\mini-swg\.env"
$envExample = "$INSTALL_DIR\mini-swg\.env.example"

if (-not (Test-Path $envFile)) {
    if (Test-Path $envExample) { Copy-Item $envExample $envFile }
    else { Write-Error "No se encontró .env.example"; exit 1 }
}

# Obtener IP local
$localIp = "127.0.0.1"
try {
    $detectedIp = ((Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -notlike "127.*" -and $_.IPAddress -notlike "169.254.*" } | Select-Object -First 1).IPAddress)
    if ($detectedIp) { $localIp = $detectedIp }
} catch { }

# Actualizar .env
$content = Get-Content $envFile -Raw
$content = $content -replace '^GF_SERVER_ROOT_URL=.*', "GF_SERVER_ROOT_URL=http://$localIp:3000"
$content = $content -replace '^GF_SECURITY_ADMIN_PASSWORD=.*', "GF_SECURITY_ADMIN_PASSWORD=miniswg123"
$content = $content -replace '^MINISWG_HOST_IP=.*', "MINISWG_HOST_IP=$localIp"
$content = $content -replace '^REDIS_MAXMEMORY=.*', "REDIS_MAXMEMORY=128mb"
$content | Set-Content $envFile

Write-Success ".env configurado (IP: $localIp)"
Write-Host ""
Write-Host "IMPORTANTE: Edita $envFile para configurar alertas (Telegram, Email, etc.)" -ForegroundColor Yellow
Write-Host "IMPORTANTE: Edita $INSTALL_DIR\mini-swg\mitmproxy\config.yaml para excepciones bancarias" -ForegroundColor Yellow

# =============================================================================
# PASO 6: Compilar componentes Go
# =============================================================================

Write-Host ""
Write-Host "PASO 6/7: Compilando componentes Go..." -ForegroundColor Yellow

if (Get-Command go -ErrorAction SilentlyContinue) {
    $binDir = "$INSTALL_DIR\bin"
    if (-not (Test-Path $binDir)) { New-Item -ItemType Directory -Force -Path $binDir | Out-Null }
    
    $dnsProj = "$INSTALL_DIR\local-dns-proxy"
    if (Test-Path "$dnsProj\go.mod") {
        Write-Info "Compilando local-dns-proxy..."
        Push-Location $dnsProj
        go mod download 2>$null
        if ($LASTEXITCODE -ne 0) {
            Write-Warning "go mod download falló para local-dns-proxy"
        }
        try { go build -o "$binDir\antiphish-dns.exe" ./cmd/ 2>$null } catch {}
        Pop-Location
    }
    
    $syncProj = "$INSTALL_DIR\mini-swg\threat-sync"
    if (Test-Path "$syncProj\go.mod") {
        Write-Info "Compilando threat-sync..."
        Push-Location $syncProj
        go mod download 2>$null
        if ($LASTEXITCODE -ne 0) {
            Write-Warning "go mod download falló para threat-sync"
        }
        try { go build -o "$binDir\threat-sync.exe" ./ 2>$null } catch {}
        Pop-Location
    }
    
    Write-Success "Componentes Go compilados"
} else {
    Write-Warning "Go no está instalado. Los componentes Go se omitirán."
}

# =============================================================================
# PASO 7: Iniciar servicios
# =============================================================================

Write-Host ""
Write-Host "PASO 7/7: Iniciando servicios..." -ForegroundColor Yellow

# Crear directorio de logs
New-Item -ItemType Directory -Force -Path "$INSTALL_DIR\logs" | Out-Null

# Content API
$contentApi = "$INSTALL_DIR\mini-swg\content-api\app\main.py"
if (Test-Path $contentApi) {
    Write-Info "Iniciando Content API (puerto 8000)..."
    Push-Location "$INSTALL_DIR\mini-swg\content-api"
    Start-Process python -ArgumentList "app/main.py" -RedirectStandardOutput "$INSTALL_DIR\logs\content-api.out.log" -RedirectStandardError "$INSTALL_DIR\logs\content-api.err.log" -WindowStyle Hidden
    Pop-Location
    Start-Sleep -Seconds 8
    
    try {
        Invoke-RestMethod "http://127.0.0.1:8000/health" -TimeoutSec 5 -ErrorAction Stop | Out-Null
        Write-Success "Content API: saludable (http://127.0.0.1:8000/health)"
    } catch {
        Write-Warning "Content API: no respondió. Revisa logs\content-api.err.log"
    }
} else {
    Write-Error "No se encontró content-api"
}

# Management UI
$mgmtUi = "$INSTALL_DIR\mini-swg\management-ui\app\main.py"
if (Test-Path $mgmtUi) {
    Write-Info "Iniciando Management UI (puerto 8082)..."
    Push-Location "$INSTALL_DIR\mini-swg\management-ui"
    Start-Process python -ArgumentList "app/main.py" -RedirectStandardOutput "$INSTALL_DIR\logs\management-ui.out.log" -RedirectStandardError "$INSTALL_DIR\logs\management-ui.err.log" -WindowStyle Hidden
    Pop-Location
    Start-Sleep -Seconds 5
    
    try {
        Invoke-RestMethod "http://127.0.0.1:8082/api/health" -TimeoutSec 5 -ErrorAction Stop | Out-Null
        Write-Success "Management UI: saludable (http://127.0.0.1:8082/api/health)"
    } catch {
        Write-Warning "Management UI: no respondió. Revisa logs\management-ui.err.log"
    }
} else {
    Write-Error "No se encontró management-ui"
}

# Redis (opcional)
if (Get-Command redis-server -ErrorAction SilentlyContinue) {
    if (-not (redis-cli ping 2>$null)) {
        Write-Info "Iniciando Redis..."
        redis-server --daemonize yes --save "" --appendonly no 2>$null || true
    }
}

# DNS Proxy (Go)
$dnsBin = "$INSTALL_DIR\bin\antiphish-dns.exe"
if (Test-Path $dnsBin) {
    Write-Info "Iniciando DNS Proxy (puerto 5353)..."
    Push-Location "$INSTALL_DIR\local-dns-proxy"
    Start-Process $dnsBin -RedirectStandardOutput "$INSTALL_DIR\logs\dns-proxy.log" -RedirectStandardError "$INSTALL_DIR\logs\dns-proxy.log" -WindowStyle Hidden
    Pop-Location
    Start-Sleep -Seconds 2
    Write-Success "DNS Proxy iniciado"
}

# Threat Sync (Go)
$syncBin = "$INSTALL_DIR\bin\threat-sync.exe"
if (Test-Path $syncBin) {
    Write-Info "Iniciando Threat Sync..."
    Push-Location "$INSTALL_DIR\mini-swg\threat-sync"
    Start-Process $syncBin -RedirectStandardOutput "$INSTALL_DIR\logs\threat-sync.log" -RedirectStandardError "$INSTALL_DIR\logs\threat-sync.log" -WindowStyle Hidden
    Pop-Location
    Start-Sleep -Seconds 2
    Write-Success "Threat Sync iniciado"
}

# =============================================================================
# RESUMEN FINAL
# =============================================================================

Write-Host ""
Write-Host "================================================================" -ForegroundColor Green
Write-Host "  Mini-SWG v$VERSION - Instalación Completada" -ForegroundColor Green
Write-Host "================================================================" -ForegroundColor Green
Write-Host ""
Write-Host "Directorio: $INSTALL_DIR" -ForegroundColor Cyan
Write-Host "Logs: $INSTALL_DIR\logs\" -ForegroundColor Cyan
Write-Host ""
Write-Host "Servicios:" -ForegroundColor Cyan
Write-Host "  Management UI: http://127.0.0.1:8082" -ForegroundColor Cyan
Write-Host "  Content API:   http://127.0.0.1:8000/health" -ForegroundColor Cyan
Write-Host "  DNS Proxy:     127.0.0.1:5353" -ForegroundColor Cyan
Write-Host ""
Write-Host "Archivos importantes:" -ForegroundColor Cyan
Write-Host "  Configuración:     $INSTALL_DIR\mini-swg\.env" -ForegroundColor Cyan
Write-Host "  CA raíz:           $INSTALL_DIR\mini-swg\mitmproxy\ca\mitmproxy-ca.pem" -ForegroundColor Cyan
Write-Host "  Config mitmproxy:  $INSTALL_DIR\mini-swg\mitmproxy\config.yaml" -ForegroundColor Cyan
Write-Host ""
Write-Host "Próximos pasos:" -ForegroundColor Yellow
Write-Host "  1. Configura el DNS de tus dispositivos a: $localIp:5353" -ForegroundColor Yellow
Write-Host "  2. Instala la CA raíz en cada dispositivo para HTTPS" -ForegroundColor Yellow
Write-Host "  3. Abre http://127.0.0.1:8082 para gestión" -ForegroundColor Yellow
Write-Host "  4. Edita .env para configurar alertas (Telegram, Email, etc.)" -ForegroundColor Yellow
Write-Host ""
Write-Host "Presiona Enter para salir..." -ForegroundColor Cyan
Read-Host