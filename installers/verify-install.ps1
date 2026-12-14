<# 
Mini-SWG v1.0.0 - Verificación de Instalación para Windows
#>

$ErrorActionPreference = "Continue"
$INSTALL_DIR = "$env:USERPROFILE\mini-swg"
$PASS = 0; $FAIL = 0

function Log { param([string]$Msg, [string]$Type = "info")
    $color = switch ($Type) {
        "success" { "Green" }
        "error"   { "Red" }
        "warning" { "Yellow" }
        default   { "Cyan" }
    }
    Write-Host "[$type] $Msg" -ForegroundColor $color
    if ($Type -eq "success") { $script:PASS++ }
    if ($Type -eq "error")   { $script:FAIL++ }
}

Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "  Mini-SWG - Verificación (Windows)" -ForegroundColor Cyan
Write-Host "==========================================" -ForegroundColor Cyan
Write-Host ""

# 1. Content API
Write-Host "Content API (puerto 8000)... " -NoNewline
try {
    $r = Invoke-RestMethod "http://127.0.0.1:8000/health" -TimeoutSec 5 -ErrorAction Stop
    Log "OK" "success"
} catch {
    Log "No responde" "error"
}

# 2. Management UI
Write-Host "Management UI (puerto 8082)... " -NoNewline
try {
    $r = Invoke-RestMethod "http://127.0.0.1:8082/api/health" -TimeoutSec 5 -ErrorAction Stop
    Log "OK" "success"
} catch {
    Log "No responde" "error"
}

# 3. DNS Proxy
Write-Host "DNS Proxy (puerto 5353)... " -NoNewline
try {
    $result = nslookup google.com 127.0.0.1 2>$null
    if ($result) { Log "Responde" "success" }
    else { Log "No resuelve" "error" }
} catch {
    Log "Error" "error"
}

# 4. CA raíz
Write-Host "Certificado CA raíz... " -NoNewline
$caCert = "$INSTALL_DIR\mini-swg\mitmproxy\ca\mitmproxy-ca.pem"
if (Test-Path $caCert) { Log "Encontrado" "success" }
else { Log "No encontrado" "warning" }

# 5. Threat Sync
Write-Host "Threat Sync... " -NoNewline
if (Get-Process threat-sync -ErrorAction SilentlyContinue) { Log "Ejecutándose" "success" }
else { Log "No detectado (opcional)" "warning" }

Write-Host ""
Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "  Resultado: $PASS pasaron, $FAIL fallaron" -ForegroundColor Cyan
Write-Host "==========================================" -ForegroundColor Cyan
