param(
  [Parameter(Mandatory=$true)][ValidateSet('prometheus','alertmanager','opa')][string]$Component,
  [string]$InstallDir = "$env:USERPROFILE\mini-swg"
)
$ErrorActionPreference = 'Stop'
function Write-Info($m){ Write-Host "[INFO] $m" -ForegroundColor Cyan }
function Write-Ok($m){ Write-Host "[OK] $m" -ForegroundColor Green }
function Write-Warn($m){ Write-Host "[WARN] $m" -ForegroundColor Yellow }

$binDir = Join-Path $InstallDir 'bin'
$cfgDir = Join-Path $InstallDir 'config'
$logDir = Join-Path $InstallDir 'logs'
New-Item -ItemType Directory -Force -Path $binDir,$cfgDir,$logDir | Out-Null

# detect arch
$arch = if ($env:PROCESSOR_ARCHITECTURE -match 'ARM64' -or $env:PROCESSOR_ARCHITEW6432 -match 'ARM64') { 'arm64' } else { 'amd64' }
$os = 'windows'

function Get-LatestAssetUrl($repo, $pattern){
  $api = "https://api.github.com/repos/$repo/releases/latest"
  $rel = Invoke-RestMethod -Uri $api -Headers @{ 'User-Agent'='mini-swg-installer' }
  $asset = $rel.assets | Where-Object { $_.name -match $pattern } | Select-Object -First 1
  if(-not $asset){ throw "No se encontró asset para $repo ($pattern)" }
  return $asset.browser_download_url
}

function Download-And-Extract($url, $name){
  $tmp = Join-Path $env:TEMP ("miniswg-" + $name + "-" + [guid]::NewGuid().ToString())
  New-Item -ItemType Directory -Force -Path $tmp | Out-Null
  $file = Join-Path $tmp ([IO.Path]::GetFileName($url.Split('?')[0]))
  Write-Info "Descargando $url"
  Invoke-WebRequest -Uri $url -OutFile $file -UseBasicParsing
  if($file -match '\.zip$'){
    Expand-Archive -Path $file -DestinationPath $tmp -Force
  } elseif($file -match '\.(tar\.gz|tgz)$'){
    tar -xzf $file -C $tmp
  } else {
    # single binary
    Copy-Item $file (Join-Path $tmp ([IO.Path]::GetFileName($file))) -Force
  }
  return $tmp
}

function Ensure-PrometheusConfig(){
  $promCfg = Join-Path $cfgDir 'prometheus.yml'
  if(-not (Test-Path $promCfg)){
    @"
global:
  scrape_interval: 15s
scrape_configs:
  - job_name: 'prometheus'
    static_configs:
      - targets: ['127.0.0.1:9090']
  - job_name: 'mini-swg-content-api'
    static_configs:
      - targets: ['127.0.0.1:8000']
"@ | Set-Content -Path $promCfg -Encoding UTF8
  }
  return $promCfg
}
function Ensure-AlertmanagerConfig(){
  $amCfg = Join-Path $cfgDir 'alertmanager.yml'
  if(-not (Test-Path $amCfg)){
    @"
route:
  receiver: 'default'
receivers:
  - name: 'default'
"@ | Set-Content -Path $amCfg -Encoding UTF8
  }
  return $amCfg
}

switch($Component){
  'prometheus' {
    $url = $null
    try { $url = Get-LatestAssetUrl 'prometheus/prometheus' "windows-$arch\.zip$" } catch { if($arch -eq 'arm64'){ Write-Warn 'No se encontró build arm64; intentando amd64.'; $url = Get-LatestAssetUrl 'prometheus/prometheus' "windows-amd64\.zip$" } else { throw } }
    $tmp = Download-And-Extract $url 'prometheus'
    $exe = Get-ChildItem -Path $tmp -Recurse -Filter 'prometheus.exe' | Select-Object -First 1
    if(-not $exe){ throw 'prometheus.exe no encontrado en el paquete' }
    Copy-Item $exe.FullName (Join-Path $binDir 'prometheus.exe') -Force
    $cfg = Ensure-PrometheusConfig
    # start
    Get-CimInstance Win32_Process -Filter "Name='prometheus.exe'" -ErrorAction SilentlyContinue | Where-Object { $_.CommandLine -match 'mini-swg' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
    Start-Process -FilePath (Join-Path $binDir 'prometheus.exe') -ArgumentList "--config.file=`"$cfg`" --storage.tsdb.path=`"$InstallDir\data\prometheus`" --web.listen-address=127.0.0.1:9090" -WorkingDirectory $InstallDir -WindowStyle Hidden -RedirectStandardOutput (Join-Path $logDir 'prometheus.out.log') -RedirectStandardError (Join-Path $logDir 'prometheus.err.log')
    Write-Ok 'Prometheus instalado e iniciado en http://127.0.0.1:9090'
  }
  'alertmanager' {
    $url = $null
    try { $url = Get-LatestAssetUrl 'prometheus/alertmanager' "windows-$arch\.zip$" } catch { if($arch -eq 'arm64'){ Write-Warn 'No se encontró build arm64; intentando amd64.'; $url = Get-LatestAssetUrl 'prometheus/alertmanager' "windows-amd64\.zip$" } else { throw } }
    $tmp = Download-And-Extract $url 'alertmanager'
    $exe = Get-ChildItem -Path $tmp -Recurse -Filter 'alertmanager.exe' | Select-Object -First 1
    if(-not $exe){ throw 'alertmanager.exe no encontrado en el paquete' }
    Copy-Item $exe.FullName (Join-Path $binDir 'alertmanager.exe') -Force
    $cfg = Ensure-AlertmanagerConfig
    Get-CimInstance Win32_Process -Filter "Name='alertmanager.exe'" -ErrorAction SilentlyContinue | Where-Object { $_.CommandLine -match 'mini-swg' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
    New-Item -ItemType Directory -Force -Path (Join-Path $InstallDir 'data\alertmanager') | Out-Null
    Start-Process -FilePath (Join-Path $binDir 'alertmanager.exe') -ArgumentList "--config.file=`"$cfg`" --storage.path=`"$InstallDir\data\alertmanager`" --web.listen-address=127.0.0.1:9093" -WorkingDirectory $InstallDir -WindowStyle Hidden -RedirectStandardOutput (Join-Path $logDir 'alertmanager.out.log') -RedirectStandardError (Join-Path $logDir 'alertmanager.err.log')
    Write-Ok 'Alertmanager instalado e iniciado en http://127.0.0.1:9093'
  }
  'opa' {
    # OPA publishes binary names like opa_windows_amd64.exe
    $url = $null
    try { $url = Get-LatestAssetUrl 'open-policy-agent/opa' "windows_$arch\.exe$" } catch { if($arch -eq 'arm64'){ Write-Warn 'No se encontró build arm64; intentando amd64.'; $url = Get-LatestAssetUrl 'open-policy-agent/opa' "windows_amd64\.exe$" } else { throw } }
    $tmp = Download-And-Extract $url 'opa'
    $exe = Get-ChildItem -Path $tmp -Recurse -Filter '*.exe' | Select-Object -First 1
    if(-not $exe){ throw 'opa exe no encontrado' }
    Copy-Item $exe.FullName (Join-Path $binDir 'opa.exe') -Force
    # minimal policy bundle dir
    $policyDir = Join-Path $InstallDir 'opa-policies'
    New-Item -ItemType Directory -Force -Path $policyDir | Out-Null
    if(-not (Test-Path (Join-Path $policyDir 'policy.rego'))){
      @"
package miniswg
default allow = true
"@ | Set-Content -Path (Join-Path $policyDir 'policy.rego') -Encoding UTF8
    }
    Get-CimInstance Win32_Process -Filter "Name='opa.exe'" -ErrorAction SilentlyContinue | Where-Object { $_.CommandLine -match 'mini-swg' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
    Start-Process -FilePath (Join-Path $binDir 'opa.exe') -ArgumentList "run --server --addr 127.0.0.1:8181 `"$policyDir`"" -WorkingDirectory $InstallDir -WindowStyle Hidden -RedirectStandardOutput (Join-Path $logDir 'opa.out.log') -RedirectStandardError (Join-Path $logDir 'opa.err.log')
    Write-Ok 'OPA instalado e iniciado en http://127.0.0.1:8181'
  }
}
