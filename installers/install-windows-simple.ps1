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

function Write-Log {
    param([string]$Message, [string]$Level = "INFO")
    $timestamp = Get-Date -Format "HH:mm:ss"
    "$timestamp [$Level] $Message" | Out-File -FilePath $LOG_FILE -Append -Encoding utf8
    Write-Host "[$timestamp] $Message" -ForegroundColor Cyan
}
function Write-Success { param([string]$Message) Write-Host "[OK] $Message" -ForegroundColor Green; Write-Log $Message "SUCCESS" }
function Write-ErrMsg  { param([string]$Message) Write-Host "[ERROR] $Message" -ForegroundColor Red; Write-Log $Message "ERROR" }
function Write-Warning { param([string]$Message) Write-Host "[WARN] $Message" -ForegroundColor Yellow; Write-Log $Message "WARNING" }
function Write-Info    { param([string]$Message) Write-Host "[INFO] $Message" -ForegroundColor Cyan; Write-Log $Message "INFO" }

function Refresh-Path {
    $machine = [Environment]::GetEnvironmentVariable("Path", [EnvironmentVariableTarget]::Machine)
    $user = [Environment]::GetEnvironmentVariable("Path", [EnvironmentVariableTarget]::User)
    $env:Path = (($machine + ";" + $user).Trim(";"))
}

function Install-Package {
    param([string]$Package)
    Write-Info "Instalando $Package..."
    if (Get-Command winget -ErrorAction SilentlyContinue) {
        winget install --id "$Package" --accept-source-agreements --accept-package-agreements 2>$null
        if ($LASTEXITCODE -eq 0) { Write-Success "$Package instalado vía winget"; return $true }
    }
    if (Get-Command choco -ErrorAction SilentlyContinue) {
        choco install -y "$Package" 2>$null
        if ($LASTEXITCODE -eq 0) { Write-Success "$Package instalado vía chocolatey"; return $true }
    }
    Write-Warning "No se pudo instalar $Package automáticamente"
    return $false
}

function Resolve-Python {
    # Find real Python, skip WindowsApps stub
    $candidates = @()
    foreach ($cmd in @("python", "python3", "py")) {
        $c = Get-Command $cmd -ErrorAction SilentlyContinue
        if ($c -and $c.Source -notlike "*WindowsApps*" -and $c.Source -notlike "*Microsoft.WindowsStore*") {
            $candidates += $c
        }
    }
    
    if ($candidates.Count -gt 0) { return $candidates[0] }
    
    # Fallback: check common install locations
    $paths = @(
        "$env:LOCALAPPDATA\Programs\Python\Python3*\python.exe",
        "$env:ProgramFiles\Python3*\python.exe",
        "C:\Python3*\python.exe"
    )
    foreach ($pattern in $paths) {
        $found = Resolve-Path $pattern -ErrorAction SilentlyContinue | Sort-Object -Descending | Select-Object -First 1
        if ($found) { return Get-Command $found.Path -ErrorAction SilentlyContinue }
    }
    
    # Last resort: any python command
    $cmd = Get-Command python -ErrorAction SilentlyContinue
    if (-not $cmd) { $cmd = Get-Command python3 -ErrorAction SilentlyContinue }
    if (-not $cmd) { $cmd = Get-Command py -ErrorAction SilentlyContinue }
    return $cmd
}

function Start-PythonService {
    param(
        [string]$Name,
        [string]$WorkDir,
        [string]$ScriptPath,
        [string]$HealthUrl,
        [int]$Port
    )
    if (-not (Test-Path $ScriptPath)) {
        Write-ErrMsg "No se encontró $Name en $ScriptPath"
        return $false
    }
    Write-Info "Iniciando $Name (puerto $Port)..."
    $outLog = "$INSTALL_DIR\logs\$Name.out.log"
    $errLog = "$INSTALL_DIR\logs\$Name.err.log"
    if (Test-Path $outLog) { Remove-Item $outLog -Force -ErrorAction SilentlyContinue }
    if (Test-Path $errLog) { Remove-Item $errLog -Force -ErrorAction SilentlyContinue }
    try {
        $proc = Start-Process -FilePath $pythonExe -ArgumentList "`"$ScriptPath`"" -WorkingDirectory $WorkDir -RedirectStandardOutput $outLog -RedirectStandardError $errLog -WindowStyle Hidden -PassThru
        Write-Info ($Name + " PID: " + $proc.Id)
    } catch {
        Write-ErrMsg ("No se pudo iniciar " + $Name + ": " + $_.Exception.Message)
        return $false
    }
    $healthy = $false
    for ($i = 1; $i -le 10; $i++) {
        Start-Sleep -Seconds 2
        try {
            Invoke-RestMethod $HealthUrl -TimeoutSec 3 -ErrorAction Stop | Out-Null
            $healthy = $true
            break
        } catch { }
    }
    if ($healthy) {
        Write-Success ($Name + ": saludable (" + $HealthUrl + ")")
        return $true
    }
    Write-Warning ($Name + ": no respondió en " + $HealthUrl)
    if (Test-Path $errLog) {
        Write-Host "--- Últimas líneas de $errLog ---" -ForegroundColor DarkYellow
        Get-Content $errLog -Tail 30 | ForEach-Object { Write-Host $_ -ForegroundColor DarkYellow }
    }
    if (Test-Path $outLog) {
        Write-Host "--- Últimas líneas de $outLog ---" -ForegroundColor DarkYellow
        Get-Content $outLog -Tail 30 | ForEach-Object { Write-Host $_ -ForegroundColor DarkYellow }
    }
    return $false
}

Write-Host ""
Write-Host "================================================================" -ForegroundColor Cyan
Write-Host "  Mini-SWG v$VERSION - Instalador Simple (Sin Docker)" -ForegroundColor Cyan
Write-Host "  Secure Web Gateway - Protección anti-phishing personal" -ForegroundColor Cyan
Write-Host "================================================================" -ForegroundColor Cyan
Write-Host ""
Write-Log "=== Iniciando Mini-SWG Installer v$VERSION ===" "INFO"
Write-Log "PowerShell: $($PSVersionTable.PSVersion)" "INFO"

# PASO 1: Dependencias
Write-Host ""
Write-Host "PASO 1/7: Verificando e instalando dependencias..." -ForegroundColor Yellow

$pythonCmd = Resolve-Python
if ($pythonCmd) {
    $pythonExe = $pythonCmd.Source
    Write-Success "Python 3 encontrado: $pythonExe ($(& $pythonExe --version 2>&1))"
} else {
    Write-Info "Instalando Python 3..."
    Install-Package "Python.Python.3"
    Start-Sleep -Seconds 3
    Refresh-Path
    $pythonCmd = Resolve-Python
    if (-not $pythonCmd) {
        Write-ErrMsg "Python 3 NO está instalado. Instálalo desde https://python.org y vuelve a ejecutar."
        Read-Host "Presiona Enter para salir"
        exit 1
    }
    $pythonExe = $pythonCmd.Source
    Write-Success "Python 3 instalado: $pythonExe ($(& $pythonExe --version 2>&1))"
}

Write-Info "Verificando pip..."
& $pythonExe -m pip --version 2>$null
if ($LASTEXITCODE -ne 0) {
    Write-Info "Instalando pip..."
    & $pythonExe -m ensurepip --upgrade 2>$null
    & $pythonExe -m pip install --upgrade pip 2>$null
}
& $pythonExe -m pip --version 2>$null
if ($LASTEXITCODE -ne 0) {
    Write-ErrMsg "No se pudo instalar pip para $pythonExe"
    Read-Host "Presiona Enter para salir"
    exit 1
}
Write-Success "pip disponible para $pythonExe"

if (Get-Command git -ErrorAction SilentlyContinue) {
    Write-Success "Git encontrado: $(git --version)"
} else {
    Write-Info "Instalando Git..."
    Install-Package "Git.Git"
    Refresh-Path
    if (-not (Get-Command git -ErrorAction SilentlyContinue)) {
        Write-ErrMsg "Git es obligatorio. Instálalo y vuelve a ejecutar."
        Read-Host "Presiona Enter para salir"
        exit 1
    }
}

if (-not (Get-Command go -ErrorAction SilentlyContinue)) {
    Write-Info "Instalando Go..."
    Install-Package "Golang.Go"
    Start-Sleep -Seconds 5
    Refresh-Path
}
if (Get-Command go -ErrorAction SilentlyContinue) { Write-Success "Go detectado: $(go version)" }
else { Write-Warning "Go no se detectó en esta sesión. Se omitirán componentes Go (reinicia PowerShell para compilarlos)." }



# ---- Visual C++ Build Tools (needed for mitmproxy, cryptography, etc. on ARM64) ----
function Install-VisualCppBuildTools {
    Write-Info "Verificando Visual C++ Build Tools..."
    
    # Check if link.exe already available (VC++ tools installed)
    $vsWhere = "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe"
    $vcInstalled = $false
    if (Test-Path $vsWhere) {
        $vcPath = & $vsWhere -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools -property installationPath 2>$null
        if ($vcPath) {
            $linkExe = Get-ChildItem -Path "$vcPath\VC\Tools\MSVC" -Filter link.exe -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
            if ($linkExe) {
                Write-Success "Visual C++ Build Tools ya instalado: $($linkExe.FullName)"
                $vcInstalled = $true
            }
        }
    }
    
    if ($vcInstalled) { return $true }
    
    Write-Info "Instalando Visual C++ Build Tools (puede tardar 5-15 min, ~1-2 GB descarga)..."
    
    # Try winget first (native, preferred)
    $wingetOk = $false
    if (Get-Command winget -ErrorAction SilentlyContinue) {
        $override = "--passive --wait --add Microsoft.VisualStudio.Workload.VCTools --includeRecommended"
        if ($env:PROCESSOR_ARCHITECTURE -eq "ARM64" -or $env:PROCESSOR_ARCHITEW6432 -eq "ARM64") {
            $override += " --add Microsoft.VisualStudio.Component.VC.Tools.ARM64"
        }
        Write-Info "Ejecutando: winget install Microsoft.VisualStudio.2022.BuildTools ..."
        $result = winget install -e --id Microsoft.VisualStudio.2022.BuildTools --override $override --accept-source-agreements --accept-package-agreements 2>&1
        if ($LASTEXITCODE -eq 0) { $wingetOk = $true }
    }
    
    if ($wingetOk) { 
        Write-Success "Visual C++ Build Tools instalado via winget"
        return $true 
    }
    
    # Fallback: Chocolatey
    if (Get-Command choco -ErrorAction SilentlyContinue) {
        Write-Warning "winget falló, intentando Chocolatey..."
        $params = "--passive --wait --add Microsoft.VisualStudio.Workload.VCTools --includeRecommended"
        if ($env:PROCESSOR_ARCHITECTURE -eq "ARM64" -or $env:PROCESSOR_ARCHITEW6432 -eq "ARM64") {
            $params += " --add Microsoft.VisualStudio.Component.VC.Tools.ARM64"
        }
        choco install visualstudio2022buildtools --package-parameters "$params" -y
        if ($LASTEXITCODE -eq 0) {
            Write-Success "Visual C++ Build Tools instalado via Chocolatey"
            return $true
        }
    }
    
    Write-Warning "No se pudo instalar Visual C++ Build Tools automáticamente."
    Write-Warning "Para mitmproxy/cryptography en ARM64, instale manualmente: https://visualstudio.microsoft.com/downloads/#build-tools-for-visual-studio-2022"
    return $false
}

# Install Visual C++ Build Tools (non-blocking - continues even if fails)
Install-VisualCppBuildTools

# Reserve UDP port 5353 for DNS proxy (allows non-admin binding)
function Reserve-DnsPort {
    Write-Info "Reservando puerto 5353 para DNS proxy..."
    try {
        # Reserve the UDP port range so non-admin processes can bind to it
        netsh int ipv4 add excludedportrange protocol=udp startport=5353 numberofports=1 store=persistent 2>$null
        Write-Success "Puerto 5353 reservado para DNS proxy"
        return $true
    } catch {
        Write-Warning "No se pudo reservar puerto 5353: $($_.Exception.Message)"
        return $false
    }
}

# Reserve DNS port during installation (runs as admin)
Reserve-DnsPort

if (-not (Get-Command redis-server -ErrorAction SilentlyContinue)) {
    Write-Info "Instalando Redis (opcional)..."
    Install-Package "Redis.Redis" 2>$null
    Start-Sleep -Seconds 3
    Refresh-Path
}
if (Get-Command redis-server -ErrorAction SilentlyContinue) { Write-Success "Redis detectado" }
else { Write-Warning "Redis no disponible. El sistema usará caché en memoria (funciona igual)." }

if (Get-Command openssl -ErrorAction SilentlyContinue) { Write-Success "OpenSSL encontrado" }
else { Write-Warning "OpenSSL no encontrado. Se usará certificado generado por PowerShell nativo." }

Write-Host ""
Write-Host "Presiona Enter para continuar con la instalación..." -ForegroundColor Cyan
Read-Host

# PASO 2: Descargar código
Write-Host ""
Write-Host "PASO 2/7: Descargando código fuente..." -ForegroundColor Yellow
if (-not (Test-Path $INSTALL_DIR)) { New-Item -ItemType Directory -Force -Path $INSTALL_DIR | Out-Null; Write-Success "Directorio creado: $INSTALL_DIR" }
cd $INSTALL_DIR

# Corregir instalación previa anidada (mini-swg\mini-swg\...)
if ((Test-Path "$INSTALL_DIR\mini-swg\mini-swg\content-api\app\main.py") -and -not (Test-Path "$INSTALL_DIR\mini-swg\content-api\app\main.py")) {
    Write-Info "Detectada estructura anidada antigua. Corrigiendo..."
    Get-ChildItem -Path "$INSTALL_DIR\mini-swg" -Force | ForEach-Object {
        Move-Item $_.FullName "$INSTALL_DIR\" -Force -ErrorAction SilentlyContinue
    }
}

# Si el instalador se ejecuta desde dentro del repo, usar los archivos locales (incluye fixes)
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$localRepoRoot = Split-Path -Parent $scriptDir
if (-not (Test-Path "$localRepoRoot\mini-swg\content-api\app\main.py")) {
    # por si se ejecuta desde otra ubicación
    $localRepoRoot = $null
}

if ($localRepoRoot -and ((Resolve-Path $localRepoRoot).Path -ne (Resolve-Path $INSTALL_DIR).Path)) {
    Write-Info "Usando código fuente local desde: $localRepoRoot"
    # Copy mini-swg contents (not the folder itself to avoid nesting)
    $src = Join-Path $localRepoRoot "mini-swg"
    $dst = Join-Path $INSTALL_DIR "mini-swg"
    if (Test-Path $src) {
        if (-not (Test-Path $dst)) { New-Item -ItemType Directory -Force -Path $dst | Out-Null }
        Copy-Item -Path (Join-Path $src "*") -Destination $dst -Recurse -Force -ErrorAction SilentlyContinue
    }
    # Copy local-dns-proxy and installers normally
    foreach ($name in @("local-dns-proxy","installers")) {
        $src = Join-Path $localRepoRoot $name
        if (Test-Path $src) {
            $dst = Join-Path $INSTALL_DIR $name
            if (-not (Test-Path $dst)) { New-Item -ItemType Directory -Force -Path $dst | Out-Null }
            Copy-Item -Path (Join-Path $src "*") -Destination $dst -Recurse -Force -ErrorAction SilentlyContinue
        }
    }
    foreach ($name in @(".env.example","README.md","LICENSE")) {
        $src = Join-Path $localRepoRoot $name
        if (Test-Path $src) { Copy-Item $src (Join-Path $INSTALL_DIR $name) -Force -ErrorAction SilentlyContinue }
    }
    Write-Success "Código fuente copiado desde el paquete local"
} elseif (Test-Path "$INSTALL_DIR\mini-swg\content-api\app\main.py") {
    Write-Info "Código fuente ya presente. Omitiendo clonación."
} elseif (Test-Path "$INSTALL_DIR\.git") {
    Write-Info "Repositorio ya existe. Actualizando..."
    git -C "$INSTALL_DIR" pull origin main 2>$null
    if ($LASTEXITCODE -ne 0) { Write-Warning "No se pudo actualizar el repositorio (continuando con copia local)" }
} else {
    Write-Info "Clonando repositorio..."
    if (Test-Path "$INSTALL_DIR\repo-temp") { Remove-Item "$INSTALL_DIR\repo-temp" -Recurse -Force -ErrorAction SilentlyContinue }
    git clone --depth 1 "https://github.com/$REPO.git" "$INSTALL_DIR\repo-temp"
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path "$INSTALL_DIR\repo-temp")) {
        Write-ErrMsg "No se pudo clonar el repositorio. Verifica tu conexión a internet."
        Read-Host "Presiona Enter para salir"
        exit 1
    }
    $sourceRoot = $null
    if (Test-Path "$INSTALL_DIR\repo-temp\mini-swg\content-api\app\main.py") { $sourceRoot = "$INSTALL_DIR\repo-temp" }
    if (-not $sourceRoot) {
        $candidate = Get-ChildItem -Path "$INSTALL_DIR\repo-temp" -Directory -ErrorAction SilentlyContinue | Where-Object { Test-Path "$($_.FullName)\mini-swg\content-api\app\main.py" } | Select-Object -First 1
        if ($candidate) { $sourceRoot = $candidate.FullName }
    }
    if (-not $sourceRoot) { $sourceRoot = "$INSTALL_DIR\repo-temp" }
    Get-ChildItem -Path $sourceRoot -Force | Where-Object { $_.Name -ne ".git" } | ForEach-Object {
        $dest = Join-Path $INSTALL_DIR $_.Name
        if ((Test-Path $dest) -and $_.PSIsContainer) {
            Copy-Item $_.FullName $dest -Recurse -Force -ErrorAction SilentlyContinue
        } else {
            Move-Item $_.FullName "$INSTALL_DIR\" -Force -ErrorAction SilentlyContinue
        }
    }
    Remove-Item "$INSTALL_DIR\repo-temp" -Recurse -Force -ErrorAction SilentlyContinue
    Write-Success "Código fuente descargado"
}

# Normalizar estructura anidada por si quedó
if ((Test-Path "$INSTALL_DIR\mini-swg\mini-swg\content-api\app\main.py") -and -not (Test-Path "$INSTALL_DIR\mini-swg\content-api\app\main.py")) {
    Write-Info "Corrigiendo estructura anidada..."
    Get-ChildItem -Path "$INSTALL_DIR\mini-swg" -Force | ForEach-Object {
        Move-Item $_.FullName "$INSTALL_DIR\" -Force -ErrorAction SilentlyContinue
    }
}

$contentApiPath = "$INSTALL_DIR\mini-swg\content-api\app\main.py"
$mgmtUiPath = "$INSTALL_DIR\mini-swg\management-ui\app\main.py"
if (-not (Test-Path $contentApiPath) -or -not (Test-Path $mgmtUiPath)) {
    Write-Warning "Estructura esperada no encontrada. Buscando..."
    $found = Get-ChildItem -Path $INSTALL_DIR -Filter "main.py" -Recurse -ErrorAction SilentlyContinue | Where-Object { $_.FullName -like "*content-api*app*main.py" } | Select-Object -First 1
    if ($found) {
        $base = Split-Path (Split-Path (Split-Path $found.FullName -Parent) -Parent) -Parent
        if (Test-Path "$base\mini-swg\management-ui\app\main.py") {
            if ($base -ne $INSTALL_DIR) {
                Write-Info "Ajustando estructura desde $base..."
                Get-ChildItem -Path $base -Force | ForEach-Object {
                    $dest = Join-Path $INSTALL_DIR $_.Name
                    if (-not (Test-Path $dest)) { Move-Item $_.FullName "$INSTALL_DIR\" -Force -ErrorAction SilentlyContinue }
                }
            }
        }
    }
}
if (-not (Test-Path "$INSTALL_DIR\mini-swg\content-api\app\main.py")) {
    Write-ErrMsg "No se encontró mini-swg/content-api/app/main.py en $INSTALL_DIR"
    Write-ErrMsg "Revisa la carpeta. Puede haber quedado una estructura anidada."
    Read-Host "Presiona Enter para salir"
    exit 1
}
# Limpieza de caches Python antiguas (evita ejecutar .pyc viejo tras actualización)
Get-ChildItem -Path "$INSTALL_DIR\mini-swg" -Directory -Recurse -Filter "__pycache__" -ErrorAction SilentlyContinue | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
Write-Success "Código fuente verificado en: $INSTALL_DIR"

# PASO 3: Dependencias Python
Write-Host ""
Write-Host "PASO 3/7: Instalando dependencias Python..." -ForegroundColor Yellow
Write-Info "Actualizando pip..."
& $pythonExe -m pip install --upgrade pip setuptools wheel

$reqFiles = @("$INSTALL_DIR\mini-swg\content-api\requirements.txt","$INSTALL_DIR\mini-swg\management-ui\requirements.txt")
foreach ($req in $reqFiles) {
    if (Test-Path $req) {
        Write-Info "Instalando desde: $req"
        & $pythonExe -m pip install --prefer-binary -r $req
        if ($LASTEXITCODE -ne 0) {
            Write-Warning "Reintentando con --user: $req"
            & $pythonExe -m pip install --user --prefer-binary -r $req
        }
        if ($LASTEXITCODE -ne 0) {
            Write-Warning "Reintentando sin cache: $req"
            & $pythonExe -m pip install --no-cache-dir --prefer-binary -r $req
        }
        if ($LASTEXITCODE -ne 0) { Write-ErrMsg "No se pudieron instalar dependencias desde $req" }
        else { Write-Success "Dependencias instaladas: $req" }
    } else {
        Write-Warning "No se encontró $req"
    }
}

# Instalación explícita de paquetes críticos (por si requirements falló parcialmente)
Write-Info "Asegurando paquetes críticos (web + content-api)..."
& $pythonExe -m pip install --prefer-binary --upgrade fastapi "uvicorn[standard]" httpx pydantic python-multipart jinja2 pyyaml redis prometheus-client dnspython

Write-Info "Verificando dependencias Python críticas..."
$importTest = & $pythonExe -c "import fastapi,uvicorn,httpx,pydantic,redis,prometheus_client; print('OK')" 2>&1
if ($LASTEXITCODE -eq 0) { Write-Success "Dependencias Python críticas OK" }
else {
    Write-ErrMsg "Faltan dependencias Python críticas. Intentando instalación individual..."
    $importTest | ForEach-Object { Write-Host "  $_" -ForegroundColor Red }
    foreach ($pkg in @("fastapi","uvicorn","httpx","pydantic","python-multipart","jinja2","pyyaml","redis","prometheus-client","dnspython")) {
        & $pythonExe -m pip install --prefer-binary --upgrade $pkg
    }
    $importTest2 = & $pythonExe -c "import fastapi,uvicorn,httpx,pydantic,redis,prometheus_client; print('OK')" 2>&1
    if ($LASTEXITCODE -eq 0) { Write-Success "Dependencias Python críticas OK (tras reintento)" }
    else {
        Write-ErrMsg "SIGUEN faltando dependencias. Los servicios web NO arrancarán."
        $importTest2 | ForEach-Object { Write-Host "  $_" -ForegroundColor Red }
        Write-ErrMsg "Ejecuta manualmente: $pythonExe -m pip install fastapi uvicorn httpx pydantic redis prometheus-client dnspython python-multipart"
    }
}

Write-Info "Instalando mitmproxy..."
& $pythonExe -m pip install --prefer-binary mitmproxy
if ($LASTEXITCODE -eq 0) { Write-Success "mitmproxy instalado" } else { 
    Write-Warning "Reintentando mitmproxy sin cache..."
    & $pythonExe -m pip install --no-cache-dir --prefer-binary mitmproxy
    if ($LASTEXITCODE -eq 0) { Write-Success "mitmproxy instalado" } else { Write-Warning "mitmproxy no se pudo instalar (TLS inspection limitado)" }
}

# PASO 4: Certificados
Write-Host ""
Write-Host "PASO 4/7: Generando certificados CA..." -ForegroundColor Yellow
$caDir = "$INSTALL_DIR\mini-swg\mitmproxy\ca"
$caKey = "$caDir\mitmproxy-ca-key.pem"
$caCert = "$caDir\mitmproxy-ca.pem"
foreach ($d in @("$INSTALL_DIR\mini-swg\mitmproxy\ca","$INSTALL_DIR\mini-swg\coredns\certs","$INSTALL_DIR\logs","$INSTALL_DIR\bin")) {
    if (-not (Test-Path $d)) { New-Item -ItemType Directory -Force -Path $d | Out-Null }
}
if (-not (Test-Path $caCert)) {
    Write-Info "Generando CA raíz para mitmproxy..."
    $generated = $false
    if (Get-Command openssl -ErrorAction SilentlyContinue) {
        openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes -keyout $caKey -out $caCert -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" -addext "basicConstraints=critical,CA:true" -addext "keyUsage=critical,keyCertSign,cRLSign" 2>$null
        if (Test-Path $caCert) { $generated = $true; Write-Success "CA raíz generada con OpenSSL: $caCert" }
    }
    if (-not $generated) {
        try {
            $cert = New-SelfSignedCertificate -DnsName "Mini-SWG Root CA" -CertStoreLocation "Cert:\CurrentUser\My" -KeyExportPolicy Exportable -KeyLength 4096 -KeyAlgorithm RSA -HashAlgorithm SHA256 -NotAfter (Get-Date).AddYears(10)
            if ($cert) {
                Export-Certificate -Cert $cert -FilePath $caCert -Type CERT 2>$null
                if (Test-Path $caCert) { $generated = $true; Write-Success "CA raíz generada con PowerShell: $caCert" }
            }
        } catch { Write-Warning "Error generando CA: $($_.Exception.Message)" }
    }
    if (-not $generated) { Write-Warning "No se pudo generar CA raíz. HTTPS inspection quedará limitado." }
} else { Write-Success "CA raíz ya existe: $caCert" }


# Ensure mitmproxy config.yaml exists
$mitmCfg = "$INSTALL_DIR\mini-swg\mitmproxy\config.yaml"
if (-not (Test-Path $mitmCfg)) {
    Write-Info "Creando config.yaml para mitmproxy..."
    @"
# mitmproxy config for Mini-SWG
listen_host: "0.0.0.0"
listen_port: 8080
mode: "regular"
ssl_insecure: false
ca_dir: "./ca"
ca_cert: "./ca/mitmproxy-ca.pem"
ca_key: "./ca/mitmproxy-ca-key.pem"
pinning_exceptions: []
verbosity: "info"
web_host: "0.0.0.0"
web_port: 8081
"@ | Set-Content -Path $mitmCfg -Encoding UTF8
    Write-Success "config.yaml creado"
}

# PASO 5: Configurar .env
Write-Host ""
Write-Host "PASO 5/7: Configurando entorno (.env)..." -ForegroundColor Yellow
$envFile = "$INSTALL_DIR\mini-swg\.env"
$envExample = "$INSTALL_DIR\mini-swg\.env.example"
if (-not (Test-Path $envFile)) {
    if (Test-Path $envExample) { Copy-Item $envExample $envFile }
    else { "# Mini-SWG`nMINISWG_HOST_IP=127.0.0.1`n" | Set-Content $envFile -Encoding UTF8 }
}
$localIp = "127.0.0.1"
try {
    $detectedIp = (Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -notlike "127.*" -and $_.IPAddress -notlike "169.254.*" -and $_.PrefixOrigin -ne "WellKnown" } | Select-Object -First 1 -ExpandProperty IPAddress)
    if ($detectedIp) { $localIp = $detectedIp }
} catch { }
$content = Get-Content $envFile -Raw -ErrorAction SilentlyContinue
if ($null -eq $content) { $content = "" }
if ($content -match '(?m)^GF_SERVER_ROOT_URL=') { $content = [regex]::Replace($content,'(?m)^GF_SERVER_ROOT_URL=.*$',"GF_SERVER_ROOT_URL=http://${localIp}:3000") } else { $content += "`nGF_SERVER_ROOT_URL=http://${localIp}:3000" }
if ($content -match '(?m)^GF_SECURITY_ADMIN_PASSWORD=') { $content = [regex]::Replace($content,'(?m)^GF_SECURITY_ADMIN_PASSWORD=.*$',"GF_SECURITY_ADMIN_PASSWORD=miniswg123") } else { $content += "`nGF_SECURITY_ADMIN_PASSWORD=miniswg123" }
if ($content -match '(?m)^MINISWG_HOST_IP=') { $content = [regex]::Replace($content,'(?m)^MINISWG_HOST_IP=.*$',"MINISWG_HOST_IP=$localIp") } else { $content += "`nMINISWG_HOST_IP=$localIp" }
if ($content -match '(?m)^REDIS_MAXMEMORY=') { $content = [regex]::Replace($content,'(?m)^REDIS_MAXMEMORY=.*$',"REDIS_MAXMEMORY=128mb") } else { $content += "`nREDIS_MAXMEMORY=128mb" }
$content | Set-Content $envFile -Encoding UTF8
Write-Success ".env configurado (IP: $localIp)"


# Also copy DNS proxy config if exists
$dnsCfgExample = "$INSTALL_DIR\local-dns-proxy\configs\config.yaml"
$dnsCfgTarget = "$INSTALL_DIR\local-dns-proxy\config.yaml"
if ((Test-Path $dnsCfgExample) -and (-not (Test-Path $dnsCfgTarget))) {
    Copy-Item $dnsCfgExample $dnsCfgTarget -Force
    Write-Success "DNS proxy config.yaml copiado"
}

# PASO 6: Compilar Go
Write-Host ""
Write-Host "PASO 6/7: Compilando componentes Go..." -ForegroundColor Yellow
if (Get-Command go -ErrorAction SilentlyContinue) {
    $binDir = "$INSTALL_DIR\bin"
    if (-not (Test-Path $binDir)) { New-Item -ItemType Directory -Force -Path $binDir | Out-Null }
    if (Test-Path "$INSTALL_DIR\local-dns-proxy\go.mod") {
        Write-Info "Compilando local-dns-proxy..."
        Push-Location "$INSTALL_DIR\local-dns-proxy"
        go mod tidy 2>$null
        if ($LASTEXITCODE -ne 0) { go mod download 2>$null }
        go build -o "$binDir\antiphish-dns.exe" ./cmd/
        if ($LASTEXITCODE -ne 0) {
            Write-Warning "Reintentando compilación local-dns-proxy (go mod tidy)..."
            go mod tidy
            go build -o "$binDir\antiphish-dns.exe" ./cmd/
        }
        if ($LASTEXITCODE -eq 0) { Write-Success "antiphish-dns.exe compilado" } else { Write-Warning "No se pudo compilar local-dns-proxy (opcional; la Web UI funciona sin esto)" }
        Pop-Location
    }
    if (Test-Path "$INSTALL_DIR\mini-swg\threat-sync\go.mod") {
        Write-Info "Compilando threat-sync..."
        Push-Location "$INSTALL_DIR\mini-swg\threat-sync"
        go mod tidy 2>$null
        if ($LASTEXITCODE -ne 0) { go mod download 2>$null }
        go build -o "$binDir\threat-sync.exe" ./
        if ($LASTEXITCODE -ne 0) {
            Write-Warning "Reintentando compilación threat-sync (go mod tidy)..."
            go mod tidy
            go build -o "$binDir\threat-sync.exe" ./
        }
        if ($LASTEXITCODE -eq 0) { Write-Success "threat-sync.exe compilado" } else { Write-Warning "No se pudo compilar threat-sync (opcional; la Web UI funciona sin esto)" }
        Pop-Location
    }
} else {
    Write-Warning "Go no está instalado. Se omiten DNS proxy y threat-sync (los servicios web sí funcionan)."
}

# PASO 7: Iniciar servicios
Write-Host ""
Write-Host "PASO 7/7: Iniciando servicios..." -ForegroundColor Yellow
# Auto-reparación: detener procesos previos de Mini-SWG
Get-CimInstance Win32_Process -Filter "Name='python.exe'" -ErrorAction SilentlyContinue |
    Where-Object { $_.CommandLine -match 'mini-swg' -and ($_.CommandLine -match 'content-api' -or $_.CommandLine -match 'management-ui') } |
    ForEach-Object { try { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue; Write-Info "Proceso anterior detenido (PID $($_.ProcessId))" } catch {} }
New-Item -ItemType Directory -Force -Path "$INSTALL_DIR\logs" | Out-Null

$apiOk = Start-PythonService -Name "content-api" -WorkDir "$INSTALL_DIR\mini-swg\content-api" -ScriptPath "$INSTALL_DIR\mini-swg\content-api\app\main.py" -HealthUrl "http://127.0.0.1:8000/health" -Port 8000
$uiOk  = Start-PythonService -Name "management-ui" -WorkDir "$INSTALL_DIR\mini-swg\management-ui" -ScriptPath "$INSTALL_DIR\mini-swg\management-ui\app\main.py" -HealthUrl "http://127.0.0.1:8082/api/health" -Port 8082

if ($uiOk) {
    Write-Success "Abriendo Web UI: http://127.0.0.1:8082"
    try { Start-Process "http://127.0.0.1:8082" | Out-Null } catch { }
}

# Redis (opcional)
if (Get-Command redis-server -ErrorAction SilentlyContinue) {
    $redisRunning = $false
    try { $pong = redis-cli ping 2>$null; if ($pong -match "PONG") { $redisRunning = $true } } catch { }
    if (-not $redisRunning) {
        Write-Info "Iniciando Redis..."
        try { Start-Process redis-server -WindowStyle Hidden -ErrorAction SilentlyContinue | Out-Null; Start-Sleep -Seconds 2 } catch { }
    }
}

# DNS Proxy / Threat Sync / mitmproxy
$dnsBin = "$INSTALL_DIRinntiphish-dns.exe"
if (Test-Path $dnsBin) {
    # Install DNS Proxy as Windows Service (runs as SYSTEM, can bind to port 5353)
    $svcName = "MiniSWG-DNS"
    if (-not (Get-Service $svcName -ErrorAction SilentlyContinue)) {
        Write-Info "Instalando DNS Proxy como servicio Windows..."
        try {
            $binPath = '"' + $dnsBin + '"'
            sc.exe create $svcName binPath= $binPath start= auto obj= "NT AUTHORITY\SYSTEM" displayName= "Mini-SWG DNS Proxy"
            Write-Success "Servicio $svcName creado"
        } catch { Write-Warning "No se pudo crear servicio: $($_.Exception.Message)" }
    }
    # Start service
    Write-Info "Iniciando DNS Proxy (puerto 5353) como servicio..."
    try {
        sc.exe start $svcName 2>$null
        Start-Sleep -Seconds 2
        if ((Get-Service $svcName -ErrorAction SilentlyContinue).Status -eq "Running") {
            Write-Success "DNS Proxy servicio iniciado en puerto 5353"
        } else {
            Write-Warning "Servicio no se inició, intentando modo consola..."
            Start-Process -FilePath $dnsBin -WorkingDirectory "$INSTALL_DIR\local-dns-proxy" -RedirectStandardOutput "$INSTALL_DIR\logs\dns-proxy.out.log" -RedirectStandardError "$INSTALL_DIR\logs\dns-proxy.err.log" -WindowStyle Hidden | Out-Null
            Write-Success "DNS Proxy iniciado (modo consola)"
        }
    } catch { Write-Warning "No se pudo iniciar DNS Proxy: $($_.Exception.Message)" }
}
$syncBin = "$INSTALL_DIR\bin\threat-sync.exe"
if (Test-Path $syncBin) {
    Write-Info "Iniciando Threat Sync..."
    try { Start-Process -FilePath $syncBin -WorkingDirectory "$INSTALL_DIR\mini-swg\threat-sync" -RedirectStandardOutput "$INSTALL_DIR\logs\threat-sync.out.log" -RedirectStandardError "$INSTALL_DIR\logs\threat-sync.err.log" -WindowStyle Hidden | Out-Null; Write-Success "Threat Sync iniciado" } catch { Write-Warning "No se pudo iniciar Threat Sync: $($_.Exception.Message)" }
}

# mitmproxy (TLS inspection) - only start if package is installed
$mitmDir = "$INSTALL_DIR\mini-swg\mitmproxy"
$mitmCfg = "$mitmDir\config.yaml"
$mitmInstalled = $false
try { & $pythonExe -c "import mitmproxy; print('ok')" 2>$null; $mitmInstalled = $true } catch { }
if ((Test-Path $mitmCfg) -and (Get-Command $pythonExe -ErrorAction SilentlyContinue) -and $mitmInstalled) {
    Write-Info "Iniciando mitmproxy (puerto 8080/8081)..."
    try {
        Start-Process -FilePath $pythonExe -ArgumentList "-m mitmproxy", "--set", "confdir=$mitmDir" -WorkingDirectory $mitmDir -RedirectStandardOutput "$INSTALL_DIR\logs\mitmproxy.out.log" -RedirectStandardError "$INSTALL_DIR\logs\mitmproxy.err.log" -WindowStyle Hidden | Out-Null
        Write-Success "mitmproxy iniciado (proxy: 8080, web: 8081)"
    } catch { Write-Warning "No se pudo iniciar mitmproxy: $($_.Exception.Message)" }
} else {
    Write-Warning "mitmproxy no instalado (requiere Visual C++ Build Tools en Windows ARM64). TLS inspection no disponible."
}

# Configurar DNS del sistema a 127.0.0.1:5353 (proteccion automatica)
if (Test-Path $dnsBin) {
    Write-Info "Configurando DNS del sistema a 127.0.0.1:5353..."
    try {
        $adapters = Get-NetAdapter | Where-Object { $_.Status -eq "Up" -and $_.InterfaceDescription -notlike "*Virtual*" -and $_.InterfaceDescription -notlike "*Hyper-V*" }
        foreach ($adapter in $adapters) {
            try {
                Set-DnsClientServerAddress -InterfaceIndex $adapter.InterfaceIndex -ServerAddresses 127.0.0.1 -ErrorAction Stop
                Write-Success "DNS configurado en adaptador: $($adapter.Name) -> 127.0.0.1"
            } catch {
                Write-Warning "No se pudo configurar DNS en $($adapter.Name): $($_.Exception.Message)"
            }
        }
    } catch { Write-Warning "Error configurando DNS del sistema: $($_.Exception.Message)" }
}

Write-Host "================================================================" -ForegroundColor Green
Write-Host "  Mini-SWG v$VERSION - Instalación Completada" -ForegroundColor Green
Write-Host "================================================================" -ForegroundColor Green
Write-Host ""
Write-Host "Directorio: $INSTALL_DIR" -ForegroundColor Cyan
Write-Host "Logs:       $INSTALL_DIR\logs\" -ForegroundColor Cyan
Write-Host ""
Write-Host "Servicios:" -ForegroundColor Cyan
Write-Host "  Management UI: http://127.0.0.1:8082" -ForegroundColor Cyan
Write-Host "  Content API:   http://127.0.0.1:8000/health" -ForegroundColor Cyan
Write-Host "  DNS Proxy:     127.0.0.1:5353 (si fue compilado)" -ForegroundColor Cyan
Write-Host ""
Write-Host "Archivos importantes:" -ForegroundColor Cyan
Write-Host "  Configuración:     $INSTALL_DIR\mini-swg\.env" -ForegroundColor Cyan
Write-Host "  CA raíz:           $INSTALL_DIR\mini-swg\mitmproxy\ca\mitmproxy-ca.pem" -ForegroundColor Cyan
Write-Host "  Config mitmproxy:  $INSTALL_DIR\mini-swg\mitmproxy\config.yaml" -ForegroundColor Cyan
Write-Host ""
if (-not $apiOk -or -not $uiOk) {
    Write-Host "ATENCIÓN: algún servicio web no respondió." -ForegroundColor Red
    Write-Host "Revisa los logs en $INSTALL_DIR\logs\*.err.log" -ForegroundColor Red
    Write-Host "También puedes ejecutar: powershell -ExecutionPolicy Bypass -File `"$INSTALL_DIR\..\install-windows-diagnose.ps1`"" -ForegroundColor Red
}
Write-Host ""
Write-Host "Próximos pasos:" -ForegroundColor Yellow
Write-Host "  1. Abre http://127.0.0.1:8082 para gestión" -ForegroundColor Yellow
Write-Host ("  2. Configura DNS de tus dispositivos a: " + $localIp + ":5353") -ForegroundColor Yellow
Write-Host "  3. Instala la CA raíz en dispositivos para HTTPS" -ForegroundColor Yellow
Write-Host "  4. Edita .env para configurar alertas (Telegram, Email, etc.)" -ForegroundColor Yellow
Write-Host ""
Write-Host "Presiona Enter para salir..." -ForegroundColor Cyan
Read-Host







