#!/usr/bin/env bash
# Mini-SWG - Instalador/auto-reparador universal (Linux/macOS/Termux)
# Uso: bash INSTALL.sh   (o doble clic donde aplique)
set -euo pipefail

REPO_URL="https://github.com/DevMaker-face/anti-phish.git"
INSTALL_DIR="${MINISWG_HOME:-$HOME/mini-swg}"
LOG_DIR="$INSTALL_DIR/logs"
mkdir -p "$LOG_DIR"

info(){ echo "[INFO] $*"; }
ok(){ echo "[OK]   $*"; }
warn(){ echo "[WARN] $*"; }
err(){ echo "[ERR]  $*" >&2; }

need_cmd(){ command -v "$1" >/dev/null 2>&1; }

# Resolve python
PYTHON=""
for c in python3 python; do
  if need_cmd "$c"; then PYTHON="$c"; break; fi
done

install_deps(){
  info "Instalando dependencias del sistema (si faltan)..."
  if need_cmd apt-get; then
    sudo apt-get update -y >/dev/null 2>&1 || apt-get update -y >/dev/null 2>&1 || true
    sudo apt-get install -y python3 python3-pip python3-venv git curl ca-certificates >/dev/null 2>&1 || apt-get install -y python3 python3-pip python3-venv git curl ca-certificates >/dev/null 2>&1 || true
  elif need_cmd dnf; then
    sudo dnf install -y python3 python3-pip git curl ca-certificates >/dev/null 2>&1 || dnf install -y python3 python3-pip git curl ca-certificates >/dev/null 2>&1 || true
  elif need_cmd yum; then
    sudo yum install -y python3 python3-pip git curl ca-certificates >/dev/null 2>&1 || yum install -y python3 python3-pip git curl ca-certificates >/dev/null 2>&1 || true
  elif need_cmd pacman; then
    sudo pacman -Sy --noconfirm python python-pip git curl ca-certificates >/dev/null 2>&1 || true
  elif need_cmd apk; then
    sudo apk add --no-cache python3 py3-pip git curl ca-certificates >/dev/null 2>&1 || apk add --no-cache python3 py3-pip git curl ca-certificates >/dev/null 2>&1 || true
  elif need_cmd brew; then
    brew install python git curl >/dev/null 2>&1 || true
  elif need_cmd pkg; then
    # Termux
    pkg update -y >/dev/null 2>&1 || true
    pkg install -y python git curl openssl >/dev/null 2>&1 || true
  else
    warn "No se detectó gestor de paquetes. Asegura python3+pip+git manualmente."
  fi
}

if ! need_cmd git || ! need_cmd curl; then
  install_deps
fi
if [ -z "$PYTHON" ]; then
  install_deps
  for c in python3 python; do if need_cmd "$c"; then PYTHON="$c"; break; fi; done
fi
if [ -z "$PYTHON" ]; then
  err "Python no está instalado. Instala Python 3 y vuelve a ejecutar."
  exit 1
fi
ok "Python: $($PYTHON --version 2>&1)"

# Ensure pip
if ! $PYTHON -m pip --version >/dev/null 2>&1; then
  info "Instalando pip..."
  $PYTHON -m ensurepip --upgrade >/dev/null 2>&1 || true
fi
if ! $PYTHON -m pip --version >/dev/null 2>&1; then
  err "pip no disponible. Instala python3-pip y reintenta."
  exit 1
fi
ok "pip disponible"

# Get source (prefer local repo when running from it)
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd 2>/dev/null || echo "")"
if [ -f "$REPO_ROOT/mini-swg/management-ui/app/main.py" ]; then
  info "Usando código local desde $REPO_ROOT"
  mkdir -p "$INSTALL_DIR"
  cp -R "$REPO_ROOT/mini-swg" "$INSTALL_DIR/" 2>/dev/null || true
  cp -R "$REPO_ROOT/local-dns-proxy" "$INSTALL_DIR/" 2>/dev/null || true
  cp -R "$REPO_ROOT/installers" "$INSTALL_DIR/" 2>/dev/null || true
  cp "$REPO_ROOT/.env.example" "$INSTALL_DIR/" 2>/dev/null || true
elif [ -f "$INSTALL_DIR/mini-swg/management-ui/app/main.py" ]; then
  info "Código ya presente en $INSTALL_DIR (modo reparación)"
else
  info "Descargando código..."
  if need_cmd git; then
    rm -rf "$INSTALL_DIR/repo-tmp"
    git clone --depth 1 "$REPO_URL" "$INSTALL_DIR/repo-tmp"
    mkdir -p "$INSTALL_DIR"
    cp -R "$INSTALL_DIR/repo-tmp/mini-swg" "$INSTALL_DIR/" 2>/dev/null || true
    cp -R "$INSTALL_DIR/repo-tmp/local-dns-proxy" "$INSTALL_DIR/" 2>/dev/null || true
    cp -R "$INSTALL_DIR/repo-tmp/installers" "$INSTALL_DIR/" 2>/dev/null || true
    cp "$INSTALL_DIR/repo-tmp/.env.example" "$INSTALL_DIR/" 2>/dev/null || true
    rm -rf "$INSTALL_DIR/repo-tmp"
  else
    err "Se necesita git para descargar Mini-SWG."
    exit 1
  fi
fi

# Fix nested structure from old installs
if [ -f "$INSTALL_DIR/mini-swg/mini-swg/management-ui/app/main.py" ] && [ ! -f "$INSTALL_DIR/mini-swg/management-ui/app/main.py" ]; then
  info "Corrigiendo estructura anidada..."
  cp -R "$INSTALL_DIR/mini-swg/mini-swg/"* "$INSTALL_DIR/mini-swg/" 2>/dev/null || true
fi

# Env
if [ ! -f "$INSTALL_DIR/mini-swg/.env" ] && [ -f "$INSTALL_DIR/.env.example" ]; then
  cp "$INSTALL_DIR/.env.example" "$INSTALL_DIR/mini-swg/.env"
fi

# Install python deps (same python)
info "Instalando dependencias Python..."
$PYTHON -m pip install --upgrade pip setuptools wheel >/dev/null 2>&1 || true
for req in "$INSTALL_DIR/mini-swg/content-api/requirements.txt" "$INSTALL_DIR/mini-swg/management-ui/requirements.txt"; do
  if [ -f "$req" ]; then
    $PYTHON -m pip install --prefer-binary -r "$req" || $PYTHON -m pip install --user --prefer-binary -r "$req" || true
  fi
done
# critical packages (covers partial failures / old installs)
$PYTHON -m pip install --prefer-binary --upgrade fastapi "uvicorn[standard]" httpx pydantic python-multipart jinja2 pyyaml redis prometheus-client dnspython >/dev/null 2>&1 || \
$PYTHON -m pip install --prefer-binary --upgrade fastapi uvicorn httpx pydantic python-multipart jinja2 pyyaml redis prometheus-client dnspython || true

# Install mitmproxy for TLS inspection
info "Instalando mitmproxy..."
$PYTHON -m pip install --prefer-binary mitmproxy >/dev/null 2>&1 || $PYTHON -m pip install --no-cache-dir --prefer-binary mitmproxy >/dev/null 2>&1 || warn "mitmproxy no se pudo instalar (TLS inspection limitado)"



$PYTHON - <<'PY'
import importlib, sys
mods = ["fastapi","uvicorn","httpx","pydantic"]
missing = [m for m in mods if importlib.util.find_spec(m) is None]
if missing:
    print("MISSING:" + ",".join(missing))
    sys.exit(1)
print("DEPS_OK")
PY

# Compile DNS proxy (Go)
if command -v go >/dev/null 2>&1; then
    info "Compilando DNS proxy..."
    mkdir -p "$INSTALL_DIR/bin"
    cd "$INSTALL_DIR/local-dns-proxy"
    go mod tidy >/dev/null 2>&1 || go mod download >/dev/null 2>&1 || true
    go build -o "$INSTALL_DIR/bin/antiphish-dns" ./cmd/ || warn "No se pudo compilar DNS proxy"
    # Copy config
    if [ -f "$INSTALL_DIR/local-dns-proxy/configs/config.yaml" ] && [ ! -f "$INSTALL_DIR/local-dns-proxy/config.yaml" ]; then
        cp "$INSTALL_DIR/local-dns-proxy/configs/config.yaml" "$INSTALL_DIR/local-dns-proxy/config.yaml"
    fi
else
    warn "Go no instalado, DNS proxy no disponible"
fi

# Generate mitmproxy CA if needed
if [ ! -f "$INSTALL_DIR/mini-swg/mitmproxy/ca/mitmproxy-ca.pem" ]; then
    info "Generando CA para mitmproxy..."
    mkdir -p "$INSTALL_DIR/mini-swg/mitmproxy/ca"
    if command -v openssl >/dev/null 2>&1; then
        openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes             -keyout "$INSTALL_DIR/mini-swg/mitmproxy/ca/mitmproxy-ca-key.pem"             -out "$INSTALL_DIR/mini-swg/mitmproxy/ca/mitmproxy-ca.pem"             -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US"             -addext "basicConstraints=critical,CA:true"             -addext "keyUsage=critical,keyCertSign,cRLSign" 2>/dev/null &&             ok "CA generada con OpenSSL" || warn "Error generando CA con OpenSSL"
    else
        warn "OpenSSL no disponible, mitmproxy generara su propia CA al iniciar"
    fi
fi

# Ensure mitmproxy config.yaml exists
if [ ! -f "$INSTALL_DIR/mini-swg/mitmproxy/config.yaml" ]; then
    cat > "$INSTALL_DIR/mini-swg/mitmproxy/config.yaml" <<'MITMCFG'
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
MITMCFG
    ok "mitmproxy config.yaml creado"
fi

# Stop old processes
pkill -f "mini-swg/content-api/app/main.py" >/dev/null 2>&1 || true
pkill -f "mini-swg/management-ui/app/main.py" >/dev/null 2>&1 || true

start_svc(){
  name="$1"; dir="$2"; port="$3"
  mkdir -p "$LOG_DIR"
  nohup "$PYTHON" app/main.py >"$LOG_DIR/$name.out.log" 2>"$LOG_DIR/$name.err.log" &
  echo $! > "$LOG_DIR/$name.pid"
  # health wait
  for i in 1 2 3 4 5 6 7 8 9 10; do
    if curl -fsS "http://127.0.0.1:$port/health" >/dev/null 2>&1 || curl -fsS "http://127.0.0.1:$port/api/health" >/dev/null 2>&1; then
      ok "$name activo en puerto $port"
      return 0
    fi
    sleep 2
  done
  warn "$name no respondió en puerto $port. Log: $LOG_DIR/$name.err.log"
  tail -n 20 "$LOG_DIR/$name.err.log" 2>/dev/null || true
  return 1
}

info "Iniciando servicios..."
(cd "$INSTALL_DIR/mini-swg/content-api" && start_svc content-api "$INSTALL_DIR/mini-swg/content-api" 8000) || true
(cd "$INSTALL_DIR/mini-swg/management-ui" && start_svc management-ui "$INSTALL_DIR/mini-swg/management-ui" 8082) || true

# Start DNS proxy
if [ -f "$INSTALL_DIR/bin/antiphish-dns" ]; then
    info "Iniciando DNS Proxy (puerto 5354)..."
    mkdir -p "$LOG_DIR"
    nohup "$INSTALL_DIR/bin/antiphish-dns" >"$LOG_DIR/dns-proxy.out.log" 2>"$LOG_DIR/dns-proxy.err.log" &
    echo $! > "$LOG_DIR/dns-proxy.pid"
    sleep 2
    if curl -fsS "http://127.0.0.1:5354/health" >/dev/null 2>&1 || nc -z 127.0.0.1 5354 >/dev/null 2>&1; then
        ok "DNS Proxy activo en puerto 5354"
    else
        warn "DNS Proxy iniciado (ver logs)"
    fi
    
    # Configure system DNS to 127.0.0.1
    info "Configurando DNS del sistema a 127.0.0.1..."
    if command -v resolvectl >/dev/null 2>&1; then
        # systemd-resolved
        for iface in $(networkctl list --no-legend -o json 2>/dev/null | jq -r ".[] | select(.type=="ether" or .type=="wifi") | .name" 2>/dev/null); do
            resolvectl dns "$iface" 127.0.0.1 2>/dev/null && ok "DNS configurado en $iface via systemd-resolved" || true
        done
    elif command -v nmcli >/dev/null 2>&1; then
        # NetworkManager
        for con in $(nmcli -t -f NAME,TYPE connection show --active 2>/dev/null | grep -E "(ethernet|wifi):" | cut -d: -f1); do
            nmcli connection modify "$con" ipv4.dns "127.0.0.1" ipv4.ignore-auto-dns yes 2>/dev/null &&             nmcli connection up "$con" 2>/dev/null && ok "DNS configurado en $con via NetworkManager" || true
        done
    elif [ -f /etc/resolv.conf ]; then
        # Fallback: direct edit (requires sudo)
        if [ "$EUID" -eq 0 ] || sudo -n true 2>/dev/null; then
            cp /etc/resolv.conf /etc/resolv.conf.miniswg.bak 2>/dev/null || true
            echo "nameserver 127.0.0.1" | tee /etc/resolv.conf >/dev/null && ok "DNS configurado en /etc/resolv.conf" || warn "No se pudo escribir /etc/resolv.conf"
        else
            warn "Para configurar DNS automaticamente, ejecuta como root o usa sudo"
        fi
    fi
fi

# Start mitmproxy
if command -v "$PYTHON" >/dev/null 2>&1 && [ -f "$INSTALL_DIR/mini-swg/mitmproxy/config.yaml" ]; then
    info "Iniciando mitmproxy (puerto 8080/8081)..."
    mkdir -p "$LOG_DIR"
    cd "$INSTALL_DIR/mini-swg/mitmproxy"
    nohup "$PYTHON" -m mitmproxy --set "confdir=$INSTALL_DIR/mini-swg/mitmproxy" >"$LOG_DIR/mitmproxy.out.log" 2>"$LOG_DIR/mitmproxy.err.log" &
    echo $! > "$LOG_DIR/mitmproxy.pid"
    sleep 3
    if nc -z 127.0.0.1 8080 >/dev/null 2>&1; then
        ok "mitmproxy activo (proxy: 8080, web: 8081)"
    else
        warn "mitmproxy iniciado (ver logs: $LOG_DIR/mitmproxy.err.log)"
    fi
fi

echo
echo "==============================================="
echo "  Mini-SWG listo"
echo "  UI:     http://127.0.0.1:8082"
echo "  API:    http://127.0.0.1:8000/health"
echo "  Logs:   $LOG_DIR"
echo "==============================================="

# Try open browser
if need_cmd xdg-open; then xdg-open "http://127.0.0.1:8082" >/dev/null 2>&1 || true
elif need_cmd open; then open "http://127.0.0.1:8082" >/dev/null 2>&1 || true
elif need_cmd termux-open-url; then termux-open-url "http://127.0.0.1:8082" >/dev/null 2>&1 || true
fi


