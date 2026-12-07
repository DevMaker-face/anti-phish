<# 
Anti-Phish DNS Proxy - Windows Installer
Run as Administrator in PowerShell
#>

param(
    [switch]$Uninstall,
    [string]$Version = "1.0.0",
    [string]$Repo = "https://github.com/yourusername/anti-phish"
)

$AppName = "antiphish-dns"
$InstallDir = "C:\Program Files\$AppName"
$ConfigDir = "$env:APPDATA\$AppName"
$ServiceName = "AntiPhishDNS"

function Log($msg) { Write-Host "[+] $msg" -ForegroundColor Green }
function Warn($msg) { Write-Host "[!] $msg" -ForegroundColor Yellow }
function Err($msg) { Write-Host "[-] $msg" -ForegroundColor Red; exit 1 }

function Check-Admin {
    $identity = [System.Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = [System.Security.Principal.WindowsPrincipal]::new($identity)
    if (-not $principal.IsInRole([System.Security.Principal.WindowsBuiltInRole]::Administrator)) {
        Err "Please run as Administrator"
    }
}

function Detect-Arch {
    $arch = [Environment]::GetEnvironmentVariable("PROCESSOR_ARCHITECTURE")
    if ($arch -eq "AMD64") { return "amd64" }
    if ($arch -eq "ARM64") { return "arm64" }
    Err "Unsupported architecture: $arch"
}

function Download-Binary {
    $arch = Detect-Arch
    $url = "$Repo/releases/download/v$Version/${AppName}_windows_${arch}.exe"
    $dest = "$InstallDir\${AppName}.exe"
    
    Log "Downloading from $url"
    if (-not (Test-Path $InstallDir)) { New-Item -ItemType Directory -Path $InstallDir -Force | Out-Null }
    
    try {
        Invoke-WebRequest -Uri $url -OutFile $dest -ErrorAction Stop
    } catch {
        Err "Download failed: $_"
    }
    Log "Installed to $dest"
}

function Create-Config {
    if (-not (Test-Path $ConfigDir)) { New-Item -ItemType Directory -Path $ConfigDir -Force | Out-Null }
    $configFile = "$ConfigDir\config.yaml"
    
    if (-not (Test-Path $configFile)) {
        Log "Creating config at $configFile"
        @"
server:
  listen: "127.0.0.1:5353"
  upstream: ["1.1.1.1:53", "8.8.8.8:53", "9.9.9.9:53"]
  timeout: "5s"

redis:
  addr: "localhost:6379"
  db: 0
  key_prefix: "antiphish:"
  enabled: false

blocklists:
  - name: "phishtank"
    url: "https://data.phishtank.com/data/online-valid.csv"
    format: "csv"
    column: 1
    refresh: "6h"
  - name: "openphish"
    url: "https://openphish.com/feed.txt"
    format: "txt"
    refresh: "6h"
  - name: "urlhaus"
    url: "https://urlhaus.abuse.ch/downloads/csv_online/"
    format: "csv"
    column: 2
    refresh: "1h"
  - name: "abuse_ch"
    url: "https://feodotracker.abuse.ch/downloads/ipblocklist.csv"
    format: "csv"
    column: 0
    refresh: "1h"

heuristics:
  enabled: true
  max_subdomain_depth: 5
  suspicious_tlds: [".xyz", ".top", ".loan", ".click", ".country", ".stream", ".gdn", ".mom", ".xin", ".kim", ".cf", ".tk", ".ml", ".ga"]
  brand_keywords: ["paypal", "amazon", "microsoft", "apple", "google", "facebook", "instagram", "whatsapp", "netflix", "spotify", "github", "gitlab", "bitbucket", "atlassian", "slack", "discord", "telegram", "signal", "protonmail", "outlook", "office365", "azure", "aws", "cloudflare", "digitalocean", "linode", "vultr", "hetzner", "ovh", "scaleway"]
  punycode_check: true
  entropy_threshold: 3.5
  min_domain_age_days: 30

whitelist:
  - "github.com"
  - "gitlab.com"
  - "google.com"
  - "microsoft.com"
  - "apple.com"
  - "cloudflare.com"
  - "localhost"

logging:
  level: "info"
  format: "text"
  blocked_log: true
  allowed_log: false

system:
  auto_configure_dns: true
  backup_dns: "1.1.1.1"
"@ | Set-Content $configFile -Encoding UTF8
    } else {
        Log "Config already exists at $configFile"
    }
}

function Install-Service {
    Log "Installing Windows service..."
    $exePath = "$InstallDir\${AppName}.exe"
    $configPath = "$ConfigDir\config.yaml"
    
    # Create service using sc.exe
    sc.exe create $ServiceName binPath= "$exePath -config $configPath" start= auto DisplayName= "Anti-Phish DNS Proxy" | Out-Null
    sc.exe start $ServiceName | Out-Null
    Log "Service installed and started. Check: sc query $ServiceName"
}

function Uninstall-Service {
    Log "Uninstalling..."
    sc.exe stop $ServiceName 2>$null
    sc.exe delete $ServiceName 2>$null
    Remove-Item -Recurse -Force $InstallDir 2>$null
    Remove-Item -Recurse -Force $ConfigDir 2>$null
    Log "Uninstalled."
}

function Test-Installation {
    Log "Testing DNS resolution..."
    Start-Sleep 2
    try {
        $result = Resolve-DnsName -Name "google.com" -Server "127.0.0.1" -Port 5353 -ErrorAction Stop
        if ($result.IPAddress -match "^\d+\.\d+\.\d+\.\d+$") {
            Log "DNS test: PASSED"
        }
    } catch {
        Warn "DNS test failed: $_"
    }
}

# Main
Check-Admin

if ($Uninstall) {
    Uninstall-Service
    exit 0
}

Log "Installing Anti-Phish DNS Proxy v$Version"
Download-Binary
Create-Config
Install-Service
Test-Installation

Write-Host @"

${Green}Installation complete!${NC}

Usage:
  $AppName.exe                    # Run in foreground
  $AppName.exe -test              # Test config and exit
  $AppName.exe -status            # Show service status

Service management:
  sc start|stop|query $ServiceName

Config file: $ConfigDir\config.yaml
Logs: Event Viewer -> Windows Logs -> Application (source: $AppName)

To configure your system DNS:
  - Service auto-configures DNS on start (if enabled in config)
  - Or manually set DNS to 127.0.0.1 in network adapter settings

To uninstall:
  .\install.ps1 -Uninstall

"@
