<# 
Mini-SWG v1.0.0 - Instalador Simple para Windows (Sin Docker)
Compatible con PowerShell 5.1 (Windows 10/11).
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

# =============================================================================
# PASO 0: Banner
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
# PASO 1: Verificar requisitos
# =============================================================================

Write-Host ""
Write-Host "PASO 1/6: Verificando requisitos del sistema..." -ForegroundColor Yellow

# Verificar Python
$pythonCmd = Get-Command python -ErrorAction SilentlyContinue
if (-not $pythonCmd) { $pythonCmd = Get-Command python3 -ErrorAction SilentlyContinue }

if ($pythonCmd) {
    Write-Success "Python 3 encontrado: $($pythonCmd.Version)"
} else {
    Write-Error "Python 3 NO está instalado. Instálalo desde https://python.org y vuelve a ejecutar."
    Write-Host ""
    Read-Host "Presiona Enter para salir"
    exit 1
}

# Verificar pip
if (-not (Get-Command pip -ErrorAction SilentlyContinue)) {
    Write-Warning "pip no encontrado. Intentando instalarlo..."
    python -m ensurepip --upgrade 2>$null
    if ($LASTEXITCODE -ne 0) {
        python -m pip install --upgrade pip 2>$null
    }
    if (Get-Command pip -ErrorAction SilentlyContinue) {
        Write-Success "pip instalado"
    } else {
        Write-Error "No se pudo instalar pip. Instálalo manualmente."
        exit 1
    }
}

# Verificar Git (opcional pero recomendado)
if (Get-Command git -ErrorAction SilentlyContinue) {
    Write-Success "Git encontrado: $(git --version)"
} else {
    Write-Warning "Git no encontrado. Se usará descarga directa vía curl."
}

# Verificar Go (opcional para componentes Go)
if (Get-Command go -ErrorAction SilentlyContinue) {
    Write-Success "Go encontrado: $(go version)"
} else {
    Write-Warning "Go no encontrado. Los componentes Go (DNS proxy, threat-sync) se omitirán."
}

# Verificar Redis (opcional)
if (Get-Command redis-server -ErrorAction SilentlyContinue) {
    Write-Success "Redis encontrado"
} else {
    Write-Warning "Redis no encontrado. El sistema usará caché en memoria (funcional pero menos eficiente)."
}

# Verificar OpenSSL (opcional para generar CA)
if (Get-Command openssl -ErrorAction SilentlyContinue) {
    Write-Success "OpenSSL encontrado"
    $hasOpenSSL = $true
} else {
    Write-Warning "OpenSSL no encontrado. Se generará certificado con PowerShell nativo."
    $hasOpenSSL = $false
}

Write-Host ""
Write-Host "Presiona Enter para continuar con la instalación..." -ForegroundColor Cyan
Read-Host

# =============================================================================
# PASO 2: Descargar código fuente
# =============================================================================

Write-Host ""
Write-Host "PASO 2/6: Descargando código fuente..." -ForegroundColor Yellow

if (-not (Test-Path $INSTALL_DIR)) {
    New-Item -ItemType Directory -Force -Path $INSTALL_DIR | Out-Null
    Write-Success "Directorio creado: $INSTALL_DIR"
}

cd $INSTALL_DIR

if (Test-Path "$INSTALL_DIR\.git") {
    Write-Info "Repositorio ya existe. Actualizando..."
    git -C "$INSTALL_DIR" pull origin main 2>$null
    if ($LASTEXITCODE -ne 0) {
        Write-Warning "No se pudo actualizar el repositorio"
    }
} else {
    Write-Info "Clonando repositorio..."
    git clone --depth 1 "https://github.com/$REPO.git" "$INSTALL_DIR\mini-swg-repo" 2>$null
    if (Test-Path "$INSTALL_DIR\mini-swg-repo") {
        # Mover contenido al directorio raíz
        Move-Item "$INSTALL_DIR\mini-swg-repo\*" "$INSTALL_DIR\" -Force 2>$null
        Remove-Item "$INSTALL_DIR\mini-swg-repo" -Recurse -Force 2>$null
        Write-Success "Código fuente descargado"
    } else {
        Write-Error "No se pudo clonar el repositorio. Verifica tu conexión a internet."
        exit 1
    }
}

# Verificar que se descargó correctamente
$contentApiPath = "$INSTALL_DIR\mini-swg\content-api\app\main.py"
if (-not (Test-Path $contentApiPath)) {
    # Quizás la estructura es diferente, buscar main.py
    $foundFiles = Get-ChildItem -Path $INSTALL_DIR -Filter "main.py" -Recurse -ErrorAction SilentlyContinue
    if ($foundFiles) {
        Write-Warning "Estructura de directorios diferente. Encontrado: $($foundFiles.FullName)"
        $contentApiPath = $foundFiles[0].FullName
        # Ajustar rutas base
        $INSTALL_DIR = Split-Path -Path $foundFiles[0].FullName -Parent 2>$null
        if (-not $INSTALL_DIR) { $INSTALL_DIR = Split-Path -Path $foundFiles[0].DirectoryName -Parent 2>$null }
    } else {
        Write-Error "El código fuente no se descargó correctamente. Falta: mini-swg\content-api\app\main.py"
        exit 1
    }
}
Write-Success "Código fuente verificado correctamente"

# =============================================================================
# PASO 3: Instalar dependencias Python
# =============================================================================

Write-Host ""
Write-Host "PASO 3/6: Instalando dependencias Python..." -ForegroundColor Yellow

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

# Instalar mitmproxy para TLS inspection (opcional)
Write-Info "Instalando mitmproxy..."
python -m pip install -q mitmproxy 2>$null
if ($LASTEXITCODE -eq 0) {
    Write-Success "mitmproxy instalado"
    $hasMitmproxy = $true
} else {
    Write-Warning "mitmproxy no se pudo instalar (TLS inspection limitado, pero el sistema funciona sin él)"
    $hasMitmproxy = $false
}

# =============================================================================
# PASO 4: Generar certificados y configurar directorios
# =============================================================================

Write-Host ""
Write-Host "PASO 4/6: Generando certificados y configurando..." -ForegroundColor Yellow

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
    if (-not (Test-Path $d)) {
        New-Item -ItemType Directory -Force -Path $d | Out-Null
    }
}

# Generar certificado CA raíz
if (-not (Test-Path $caCert)) {
    Write-Info "Generando CA raíz para mitmproxy..."
    
    if ($hasOpenSSL) {
        openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes `
            -keyout $caKey -out $caCert `
            -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" `
            -addext "basicConstraints=critical,CA:true" `
            -addext "keyUsage=critical,keyCertSign,cRLSign" 2>$null
        
        if (Test-Path $caCert) {
            openssl pkcs12 -export -in $caCert -inkey $caKey `
                -out "$caDir\mitmproxy-ca.p12" `
                -passout pass: -name "Mini-SWG Root CA" 2>$null
            Write-Success "CA raíz generada con OpenSSL: $caCert"
        } else {
            Write-Warning "OpenSSL falló al generar CA. Intentando con PowerShell nativo..."
            $hasOpenSSL = $false
        }
    }
    
    if (-not $hasOpenSSL) {
        # Generar certificado autofirmado con PowerShell nativo
        Write-Info "Generando certificado autofirmado con PowerShell..."
        $cert = New-SelfSignedCertificate -DnsName "Mini-SWG Root CA" -CertStoreLocation "Cert:\CurrentUser\My" -KeyExportPolicy Exportable -KeyLength 4096 -KeyAlgorithm RSA -HashAlgorithm SHA256 -NotAfter (Get-Date).AddYears(10)
        if ($cert) {
            Export-Certificate -Cert $cert -FilePath $caCert -Type CERT 2>$null
            if (Test-Path $caCert) {
                Write-Success "CA raíz generada con PowerShell: $caCert"
                $hasOpenSSL = $true  # Marcar como disponible para otros usos
            } else {
                Write-Warning "No se pudo generar certificado CA. La inspección TLS funcionará limitada."
            }
        } else {
            Write-Warning "No se pudo generar certificado CA con PowerShell."
        }
    }
} else {
    Write-Success "CA raíz ya existe: $caCert"
}

# Certificado para CoreDNS DoH (opcional)
$cdKey = "$INSTALL_DIR\mini-swg\coredns\certs\server.key"
$cdCert = "$INSTALL_DIR\mini-swg\coredns\certs\server.pem"
if (-not (Test-Path $cdCert)) {
    if ($hasOpenSSL) {
        $localIp = "127.0.0.1"
        try {
            $detectedIp = ((Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -notlike "127.*" -and $_.IPAddress -notlike "169.254.*" } | Select-Object -First 1).IPAddress)
            if ($detectedIp) { $localIp = $detectedIp }
        } catch { }
        
        openssl req -x509 -newkey rsa:2048 -nodes -days 365 `
            -keyout $cdKey -out $cdCert `
            -subj "/CN=mini-swg.local" `
            -addext "subjectAltName=DNS:mini-swg.local,IP:127.0.0.1,IP:$localIp" 2>$null
    }
}

Write-Success "Certificados y directorios configurados"

# =============================================================================
# PASO 5: Configurar .env
# =============================================================================

Write-Host ""
Write-Host "PASO 5/6: Configurando entorno (.env)..." -ForegroundColor Yellow

$envFile = "$INSTALL_DIR\mini-swg\.env"
$envExample = "$INSTALL_DIR\mini-swg\.env.example"

if (-not (Test-Path $envFile)) {
    if (Test-Path $envExample) {
        Copy-Item $envExample $envFile
    } else {
        Write-Error "No se encontró .env.example"
        exit 1
    }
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
# PASO 6: Iniciar servicios
# =============================================================================

Write-Host ""
Write-Host "PASO 6/6: Iniciando servicios..." -ForegroundColor Yellow

# Crear directorio de logs
New-Item -ItemType Directory -Force -Path "$INSTALL_DIR\logs" | Out-Null

# Content API
$contentApi = "$INSTALL_DIR\mini-swg\content-api\app\main.py"
if (Test-Path $contentApi) {
    Write-Info "Iniciando Content API (puerto 8000)..."
    Push-Location "$INSTALL_DIR\mini-swg\content-api"
    Start-Process python -ArgumentList "app/main.py" -RedirectStandardOutput "$INSTALL_DIR\logs\content-api.out.log" -RedirectStandardError "$INSTALL_DIR\logs\content-api.err.log" -WindowStyle Hidden
    Pop-Location
    Start-Sleep -Seconds 5
    
    try {
        $r = Invoke-RestMethod "http://127.0.0.1:8000/health" -TimeoutSec 5 -ErrorAction Stop
        Write-Success "Content API: saludable (http://127.0.0.1:8000/health)"
    } catch {
        Write-Warning "Content API: no respondió. Revisa $INSTALL_DIR\logs\content-api.err.log"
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
        $r = Invoke-RestMethod "http://127.0.0.1:8082/api/health" -TimeoutSec 5 -ErrorAction Stop
        Write-Success "Management UI: saludable (http://127.0.0.1:8082/api/health)"
    } catch {
        Write-Warning "Management UI: no respondió. Revisa $INSTALL_DIR\logs\management-ui.err.log"
    }
} else {
    Write-Error "No se encontró management-ui"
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
Write-Host "  DNS Proxy:     127.0.0.1:5353 (si se instaló Go)" -ForegroundColor Cyan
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