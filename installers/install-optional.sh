#!/usr/bin/env bash
# Install optional Mini-SWG components (prometheus|alertmanager|opa) without Docker.
set -euo pipefail
COMPONENT="${1:-}"
INSTALL_DIR="${MINISWG_HOME:-$HOME/mini-swg}"
BIN_DIR="$INSTALL_DIR/bin"; CFG_DIR="$INSTALL_DIR/config"; LOG_DIR="$INSTALL_DIR/logs"; DATA_DIR="$INSTALL_DIR/data"
mkdir -p "$BIN_DIR" "$CFG_DIR" "$LOG_DIR" "$DATA_DIR"

if [ -z "$COMPONENT" ]; then echo "Uso: $0 prometheus|alertmanager|opa"; exit 1; fi
OS="$(uname -s | tr '[:upper:]' '[:lower:]')"
ARCH="$(uname -m)"
case "$ARCH" in x86_64|amd64) ARCH=amd64;; aarch64|arm64) ARCH=arm64;; armv7l|armv7) ARCH=armv7;; *) echo "Arquitectura no soportada: $ARCH"; exit 1;; esac
case "$OS" in linux|darwin) ;; *) echo "SO no soportado: $OS"; exit 1;; esac

need(){ command -v "$1" >/dev/null 2>&1; }
fetch(){
  url="$1"; out="$2";
  if need curl; then curl -fsSL "$url" -o "$out"; elif need wget; then wget -qO "$out" "$url"; else echo "Necesitas curl o wget"; exit 1; fi
}
latest_asset(){
  repo="$1"; pattern="$2";
  api="https://api.github.com/repos/$repo/releases/latest"
  json="$(curl -fsSL -H 'User-Agent: mini-swg' "$api")"
  echo "$json" | grep -oE '"browser_download_url"[^"]+"[^"]+"' | sed -E 's/.*"(https:[^"]+)"/\1/' | grep -E "$pattern" | head -n1
}

extract(){
  file="$1"; dest="$2";
  mkdir -p "$dest"
  case "$file" in
    *.zip) unzip -o "$file" -d "$dest" >/dev/null;;
    *.tar.gz|*.tgz) tar -xzf "$file" -C "$dest";;
    *) cp "$file" "$dest/";;
  esac
}

ensure_prom_cfg(){
  if [ ! -f "$CFG_DIR/prometheus.yml" ]; then
    cat > "$CFG_DIR/prometheus.yml" <<'YML'
global:
  scrape_interval: 15s
scrape_configs:
  - job_name: 'prometheus'
    static_configs:
      - targets: ['127.0.0.1:9090']
  - job_name: 'mini-swg-content-api'
    static_configs:
      - targets: ['127.0.0.1:8000']
YML
  fi
}
ensure_am_cfg(){
  if [ ! -f "$CFG_DIR/alertmanager.yml" ]; then
    cat > "$CFG_DIR/alertmanager.yml" <<'YML'
route:
  receiver: 'default'
receivers:
  - name: 'default'
YML
  fi
}

start_bg(){
  name="$1"; shift
  pkill -f "$BIN_DIR/$name" >/dev/null 2>&1 || true
  nohup "$@" >"$LOG_DIR/$name.out.log" 2>"$LOG_DIR/$name.err.log" &
  echo $! > "$LOG_DIR/$name.pid"
}

case "$COMPONENT" in
  prometheus)
    ensure_prom_cfg
    url="$(latest_asset prometheus/prometheus "${OS}-${ARCH}\\.tar\\.gz$")"
    [ -n "$url" ] || { echo "No se encontró release de Prometheus para $OS/$ARCH"; exit 1; }
    tmp="$(mktemp -d)"; fetch "$url" "$tmp/p.tar.gz"; extract "$tmp/p.tar.gz" "$tmp"
    exe="$(find "$tmp" -type f -name prometheus | head -n1)"; cp "$exe" "$BIN_DIR/prometheus"; chmod +x "$BIN_DIR/prometheus"
    mkdir -p "$DATA_DIR/prometheus"
    start_bg prometheus "$BIN_DIR/prometheus" --config.file="$CFG_DIR/prometheus.yml" --storage.tsdb.path="$DATA_DIR/prometheus" --web.listen-address=127.0.0.1:9090
    echo "[OK] Prometheus en http://127.0.0.1:9090";;
  alertmanager)
    ensure_am_cfg
    url="$(latest_asset prometheus/alertmanager "${OS}-${ARCH}\\.tar\\.gz$")"
    [ -n "$url" ] || { echo "No se encontró release de Alertmanager para $OS/$ARCH"; exit 1; }
    tmp="$(mktemp -d)"; fetch "$url" "$tmp/a.tar.gz"; extract "$tmp/a.tar.gz" "$tmp"
    exe="$(find "$tmp" -type f -name alertmanager | head -n1)"; cp "$exe" "$BIN_DIR/alertmanager"; chmod +x "$BIN_DIR/alertmanager"
    mkdir -p "$DATA_DIR/alertmanager"
    start_bg alertmanager "$BIN_DIR/alertmanager" --config.file="$CFG_DIR/alertmanager.yml" --storage.path="$DATA_DIR/alertmanager" --web.listen-address=127.0.0.1:9093
    echo "[OK] Alertmanager en http://127.0.0.1:9093";;
  opa)
    # OPA binary names vary: opa_linux_amd64_static / opa_darwin_arm64_static etc.
    url="$(latest_asset open-policy-agent/opa "${OS}_${ARCH}.*static.*$|${OS}_${ARCH}\.exe$|${OS}_${ARCH}$")"
    [ -n "$url" ] || url="$(latest_asset open-policy-agent/opa "${OS}_${ARCH}")"
    [ -n "$url" ] || { echo "No se encontró release de OPA para $OS/$ARCH"; exit 1; }
    fetch "$url" "$BIN_DIR/opa"; chmod +x "$BIN_DIR/opa"
    mkdir -p "$INSTALL_DIR/opa-policies"
    [ -f "$INSTALL_DIR/opa-policies/policy.rego" ] || cat > "$INSTALL_DIR/opa-policies/policy.rego" <<'REGO'
package miniswg
default allow = true
REGO
    start_bg opa "$BIN_DIR/opa" run --server --addr 127.0.0.1:8181 "$INSTALL_DIR/opa-policies"
    echo "[OK] OPA en http://127.0.0.1:8181";;
  *) echo "Componente desconocido: $COMPONENT"; exit 1;;
esac
