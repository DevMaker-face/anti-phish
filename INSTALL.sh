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

$PYTHON - <<'PY'
import importlib, sys
mods = ["fastapi","uvicorn","httpx","pydantic"]
missing = [m for m in mods if importlib.util.find_spec(m) is None]
if missing:
    print("MISSING:" + ",".join(missing))
    sys.exit(1)
print("DEPS_OK")
PY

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

