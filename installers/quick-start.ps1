<# 
Mini-SWG v1.0.0 - Quick Start (Auto-Detect) para Windows
Detecta si es PowerShell y ejecuta el instalador correcto.
100% gratuito, autohospedado, sin vendor-lock-in.
#>

$ErrorActionPreference = "Stop"; $ProgressPreference = "SilentlyContinue"
$VERSION = "1.0.0"
$REPO_URL = "https://github.com/DevMaker-face/anti-phish"

function Log { Write-Host "[+] $args" -ForegroundColor Green }
function Warn { Write-Host "[!] $args" -ForegroundColor Yellow }
function Err { Write-Host "[-] $args" -ForegroundColor Red; Read-Host "Presiona Enter para salir"; exit 1 }
function Info { Write-Host "[i] $args" -ForegroundColor Cyan }
function Step { Write-Host "[→] $args" -ForegroundColor Magenta }

function Show-Banner {
    Clear-Host
    Write-Host @"
╔═══════════════════════════════════════════════════════════════╗
║         Mini-SWG v1.0.0 - Quick Start (Windows)              ║
║   Personal Secure Web Gateway - Zero Cost, Zero Cloud        ║
║              Instalación automática para usuarios            ║
╚═══════════════════════════════════════════════════════════════╝
"@ -ForegroundColor Cyan
}

function Check-Prerequisites {
    Step "Verificando requisitos mínimos..."
    $missing = @()
    foreach ($cmd in @("curl","git","tar")) {
        if (-not (Get-Command $cmd -ErrorAction SilentlyContinue)) { $missing += $cmd }
    }
    if ($missing.Count -gt 0) {
        Err "Faltan herramientas: $($missing -join ', '). Instálalas primero."
    }
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        Warn "Docker no está instalado. El instalador intentará instalar Docker Desktop."
    }
    Log "Requisitos básicos OK"
}

function Ask-Confirmation {
    Write-Host ""
    $confirm = Read-Host "¿Deseas continuar con la instalación? (s/N)"
    if ($confirm -notin @("s","S","y","Y")) {
        Info "Instalación cancelada por el usuario."
        exit 0
    }
}

function Run-Installer {
    Step "Ejecutando instalador de Windows..."
    $scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
    $installer = Join-Path $scriptDir "install.ps1"

    if (-not (Test-Path $installer)) {
        Err "No se encontró el instalador: $installer"
    }

    Set-Location $scriptDir
    & "$installer" @PSBoundParameters
}

# MAIN
Show-Banner
Check-Prerequisites
Ask-Confirmation
Run-Installer
Log "¡Instalación completada!"
