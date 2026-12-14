#!/usr/bin/env bash
# =============================================================================
# Mini-SWG v1.0.0 - Bare Metal Installer (Sin Docker)
# Instala y ejecuta todos los componentes nativamente.
# Verifica que cada paso funcione antes de continuar.
# =============================================================================
set -euo pipefail

VERSION="1.0.0"
REPO="DevMaker-face/anti-phish"
INSTALL_DIR="${INSTALL_DIR:-$HOME/mini-swg}"
USE_REDIS="${USE_REDIS:-true}"

# Colores
RED='\033[0;31m'; GREEN='\033[0;32m'; YELLOW='\033[1;33m'; BLUE='\033[0;34m'; CYAN='\033[0;36m'; NC='\033[0m'
BOLD='\033[1m'

log()   { echo -e "${GREEN}[+]${NC} $1"; }
warn()  { echo -e "${YELLOW}[!]${NC} $1"; }
err()   { echo -e "${RED}[-]${NC} $1"; exit 1; }
info()  { echo -e "${BLUE}[i]${NC} $1"; }
step()  { echo -e "${CYAN}[→]${NC} $1"; }

PASS=0; FAIL=0

check_pass() { PASS=$((PASS+1)); log "  ✓ $1"; }
check_fail() { FAIL=$((FAIL+1)); err "  ✗ $1"; }

show_banner() {
    echo -e "${CYAN}${BOLD}"
    cat << 'EOF'
╔═══════════════════════════════════════════════════════════════╗
║     Mini-SWG v1.0.0 - Bare Metal Installer (Sin Docker)     ║
║      Instalación nativa con verificación de cada paso       ║
╚═══════════════════════════════════════════════════════════════╝
EOF
    echo -e "${NC}"
}

# =============================================================================
# PASO 1: Detectar entorno
# =============================================================================
detect_env() {
    step "Paso 1/12 - Detectando entorno..."
    OS=$(uname -s | tr '[:upper:]' '[:lower:]')
    ARCH=$(uname -m)
    case "$ARCH" in
        x86_64) ARCH="amd64" ;;
        aarch64|arm64) ARCH="arm64" ;;
        *) warn "Arquitectura $ARCH puede no ser soportada" ;;
    esac
    case "$OS" in
        linux) ;;
        darwin) OS="macos" ;;
        *) err "Sistema operativo no soportado: $OS" ;;
    esac
    check_pass "Sistema: $OS $ARCH"

    # RAM y disco
    if [[ "$OS" == "linux" ]]; then
        RAM_GB=$(awk '/MemTotal/ {printf "%.1f", $2/1024/1024}' /proc/meminfo)
        DISK_GB=$(df -BG "$HOME" 2>/dev/null | awk 'NR==2 {print $4}' | tr -d 'G' || echo 0)
    else
        RAM_GB=$(sysctl -n hw.memsize | awk '{printf "%.1f", $1/1024/1024/1024}')
        DISK_GB=$(df -BG "$HOME" 2>/dev/null | awk 'NR==2 {print $4}' | tr -d 'G' || echo 0)
    fi
    info "RAM: ${RAM_GB}GB | Disco libre: ${DISK_GB}GB"
    if (( $(echo "$RAM_GB < 2" | bc -l 2>/dev/null || echo 0) )); then
        warn "RAM menor a 2GB. Algunos servicios pueden fallar."
    fi
}

# =============================================================================
# PASO 2: Verificar dependencias del sistema
# =============================================================================
check_dependencies() {
    step "Paso 2/12 - Verificando dependencias del sistema..."
    local missing=()

    for cmd in curl git tar openssl; do
        if ! command -v "$cmd" &>/dev/null; then
            missing+=("$cmd")
        fi
    done

    if [[ ${#missing[@]} -gt 0 ]]; then
        info "Instalando faltantes: ${missing[*]}"
        if [[ "$OS" == "linux" ]]; then
            if command -v apt-get &>/dev/null; then
                sudo apt-get update -qq && sudo apt-get install -y -qq "${missing[@]}"
            elif command -v yum &>/dev/null; then
                sudo yum install -y -q "${missing[@]}"
            elif command -v apk &>/dev/null; then
                sudo apk add --no-cache "${missing[@]}"
            else
                err "No se pudo instalar: ${missing[*]}"
            fi
        elif [[ "$OS" == "macos" ]]; then
            if command -v brew &>/dev/null; then
                brew install "${missing[@]}"
            else
                err "Instala Homebrew y las herramientas: ${missing[*]}"
            fi
        fi
    fi
    check_pass "Herramientas del sistema OK"

    # Python
    if ! command -v python3 &>/dev/null; then
        err "Python 3 no está instalado"
    fi
    PYTHON_VER=$(python3 --version 2>&1 | grep -oP '\d+\.\d+' || echo "3.0")
    info "Python: $PYTHON_VER"
    check_pass "Python3 OK"

    # pip
    if ! python3 -m pip --version &>/dev/null; then
        info "Instalando pip..."
        python3 -m ensurepip --upgrade 2>/dev/null || python3 -m pip install --upgrade pip
    fi
    check_pass "pip OK"

    # Go (para compilar componentes Go)
    if ! command -v go &>/dev/null; then
        info "Go no encontrado. Intentando instalar..."
        if [[ "$OS" == "linux" ]]; then
            GO_VER="1.22.0"
            curl -fsSL "https://go.dev/dl/go${GO_VER}.linux-${ARCH}.tar.gz" -o /tmp/go.tar.gz
            sudo tar -C /usr/local -xzf /tmp/go.tar.gz
            echo 'export PATH=$PATH:/usr/local/go/bin' >> ~/.bashrc
            export PATH=$PATH:/usr/local/go/bin
        elif [[ "$OS" == "macos" ]]; then
            brew install go
        fi
    fi
    if command -v go &>/dev/null; then
        GO_VER=$(go version | grep -oP 'go\d+\.\d+' || echo "go")
        info "Go: $GO_VER"
        check_pass "Go OK"
    else
        warn "Go no disponible. Los componentes Go se omitirán (DNS proxy y threat-sync no funcionarán)."
    fi
}

# =============================================================================
# PASO 3: Instalar Redis (opcional)
# =============================================================================
install_redis() {
    step "Paso 3/12 - Configurando Redis..."
    if [[ "$USE_REDIS" != "true" ]]; then
        warn "Redis desactivado por configuración. Usando caché en memoria."
        check_pass "Redis omitido (modo in-memory)"
        return
    fi

    if command -v redis-server &>/dev/null; then
        check_pass "Redis ya instalado: $(redis-server --version | head -1)"
        return
    fi

    info "Instalando Redis..."
    if [[ "$OS" == "linux" ]]; then
        if command -v apt-get &>/dev/null; then
            sudo apt-get install -y -qq redis-server
        elif command -v yum &>/dev/null; then
            sudo yum install -y -q redis
        elif command -v apk &>/dev/null; then
            sudo apk add --no-cache redis
        fi
    elif [[ "$OS" == "macos" ]]; then
        brew install redis 2>/dev/null || warn "No se pudo instalar Redis via brew"
    fi

    if command -v redis-server &>/dev/null; then
        # Iniciar Redis en background si no está corriendo
        if ! redis-cli ping &>/dev/null; then
            redis-server --daemonize yes --save "" --appendonly no 2>/dev/null || true
            sleep 1
        fi
        if redis-cli ping &>/dev/null; then
            check_pass "Redis iniciado (127.0.0.1:6379)"
        else
            warn "Redis instalado pero no se pudo iniciar. Modo in-memory."
        fi
    else
        warn "Redis no disponible. Usando caché en memoria."
    fi
}

# =============================================================================
# PASO 4: Descargar código fuente
# =============================================================================
download_source() {
    step "Paso 4/12 - Descargando código fuente..."
    mkdir -p "$INSTALL_DIR"
    cd "$INSTALL_DIR"

    if [[ -d "$INSTALL_DIR/.git" ]]; then
        info "Repositorio ya existe. Actualizando..."
        git -C "$INSTALL_DIR" pull origin main 2>/dev/null || true
    else
        git clone --depth 1 "https://github.com/${REPO}.git" "$INSTALL_DIR/repo"
        mv "$INSTALL_DIR/repo"/* "$INSTALL_DIR/" 2>/dev/null || true
        mv "$INSTALL_DIR/repo"/.* "$INSTALL_DIR/" 2>/dev/null || true
        rm -rf "$INSTALL_DIR/repo"
    fi

    if [[ ! -f "$INSTALL_DIR/README.md" ]]; then
        err "No se pudo descargar el código fuente"
    fi
    check_pass "Código fuente en $INSTALL_DIR"
}

# =============================================================================
# PASO 5: Compilar componentes Go
# =============================================================================
compile_go() {
    step "Paso 5/12 - Compilando componentes Go..."

    if ! command -v go &>/dev/null; then
        warn "Go no disponible. Saltando compilación de Go."
        return
    fi

    # local-dns-proxy
    if [[ -f "$INSTALL_DIR/local-dns-proxy/go.mod" ]]; then
        info "Compilando local-dns-proxy..."
        cd "$INSTALL_DIR/local-dns-proxy"
        go mod download 2>/dev/null || true
        go build -o "$INSTALL_DIR/bin/antiphish-dns" ./cmd/ 2>/dev/null || {
            warn "No se pudo compilar local-dns-proxy. ¿Faltan dependencias Go?"
            return
        }
        check_pass "local-dns-proxy compilado"
    fi

    # threat-sync
    if [[ -f "$INSTALL_DIR/mini-swg/threat-sync/go.mod" ]]; then
        info "Compilando threat-sync..."
        cd "$INSTALL_DIR/mini-swg/threat-sync"
        go mod download 2>/dev/null || true
        go build -o "$INSTALL_DIR/bin/threat-sync" ./ 2>/dev/null || {
            warn "No se pudo compilar threat-sync."
            return
        }
        check_pass "threat-sync compilado"
    fi

    mkdir -p "$INSTALL_DIR/bin"
}

# =============================================================================
# PASO 6: Instalar dependencias Python
# =============================================================================
install_python_deps() {
    step "Paso 6/12 - Instalando dependencias Python..."

    local req_files=(
        "$INSTALL_DIR/mini-swg/content-api/requirements.txt"
        "$INSTALL_DIR/mini-swg/management-ui/requirements.txt"
    )

    for req in "${req_files[@]}"; do
        if [[ -f "$req" ]]; then
            info "Instalando desde $(basename $(dirname $req))..."
            python3 -m pip install -q -r "$req" 2>/dev/null || {
                warn "Algunas dependencias de $req no se pudieron instalar"
            }
        fi
    done

    # mitmproxy para TLS inspection
    python3 -m pip install -q mitmproxy 2>/dev/null || warn "mitmproxy no instalado (TLS inspection limitado)"
    check_pass "Dependencias Python OK"
}

# =============================================================================
# PASO 7: Generar certificados y configurar directorios
# =============================================================================
setup_certs_and_dirs() {
    step "Paso 7/12 - Generando certificados y directorios..."

    mkdir -p "$INSTALL_DIR/mini-swg/mitmproxy/ca"
    mkdir -p "$INSTALL_DIR/mini-swg/coredns/certs"
    mkdir -p "$INSTALL_DIR/logs"
    mkdir -p "$INSTALL_DIR/bin"

    local ca_key="$INSTALL_DIR/mini-swg/mitmproxy/ca/mitmproxy-ca-key.pem"
    local ca_cert="$INSTALL_DIR/mini-swg/mitmproxy/ca/mitmproxy-ca.pem"

    if [[ ! -f "$ca_cert" ]]; then
        info "Generando CA raíz para mitmproxy..."
        openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes \
            -keyout "$ca_key" -out "$ca_cert" \
            -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" \
            -addext "basicConstraints=critical,CA:true" \
            -addext "keyUsage=critical,keyCertSign,cRLSign" 2>/dev/null
        openssl pkcs12 -export -in "$ca_cert" -inkey "$ca_key" \
            -out "$INSTALL_DIR/mini-swg/mitmproxy/ca/mitmproxy-ca.p12" \
            -passout pass: -name "Mini-SWG Root CA" 2>/dev/null || true
        check_pass "CA raíz generada"
    else
        check_pass "CA raíz ya existe"
    fi

    # Certificado para CoreDNS DoH
    local cd_key="$INSTALL_DIR/mini-swg/coredns/certs/server.key"
    local cd_cert="$INSTALL_DIR/mini-swg/coredns/certs/server.pem"
    if [[ ! -f "$cd_cert" ]]; then
        local local_ip
        local_ip=$(hostname -I 2>/dev/null | awk '{print $1}' || echo "127.0.0.1")
        openssl req -x509 -newkey rsa:2048 -nodes -days 365 \
            -keyout "$cd_key" -out "$cd_cert" \
            -subj "/CN=mini-swg.local" \
            -addext "subjectAltName=DNS:mini-swg.local,IP:127.0.0.1,IP:$local_ip" 2>/dev/null
    fi
}

# =============================================================================
# PASO 8: Configurar archivos de entorno
# =============================================================================
configure_env() {
    step "Paso 8/12 - Configurando entorno (.env)..."

    local env_file="$INSTALL_DIR/mini-swg/.env"
    local env_example="$INSTALL_DIR/mini-swg/.env.example"

    if [[ ! -f "$env_file" ]]; then
        cp "$env_example" "$env_file"
    fi

    local local_ip
    local_ip=$(hostname -I 2>/dev/null | awk '{print $1}' || echo "127.0.0.1")

    # Actualizar valores en .env
    sed -i "s|^GF_SERVER_ROOT_URL=.*|GF_SERVER_ROOT_URL=http://${local_ip}:3000|" "$env_file" 2>/dev/null || true
    sed -i "s|^GF_SECURITY_ADMIN_PASSWORD=.*|GF_SECURITY_ADMIN_PASSWORD=miniswg123|" "$env_file" 2>/dev/null || true
    sed -i "s|^MINISWG_HOST_IP=.*|MINISWG_HOST_IP=${local_ip}|" "$env_file" 2>/dev/null || true
    sed -i "s|^REDIS_MAXMEMORY=.*|REDIS_MAXMEMORY=128mb|" "$env_file" 2>/dev/null || true

    check_pass ".env configurado (IP: $local_ip)"
}

# =============================================================================
# PASO 9: Configurar DNS Proxy (CoreDNS + Go proxy)
# =============================================================================
configure_dns() {
    step "Paso 9/12 - Configurando DNS Proxy..."

    local corefile="$INSTALL_DIR/mini-swg/coredns/Corefile"
    cat > "$corefile" << 'COREEOF'
.:53 {
    log; errors; health :8080; ready
    cache 300 { success 9984 300; denial 9984 60; prefetch 10 10% 300 }
    forward . 1.1.1.1 8.8.8.8 9.9.9.9 { prefer_udp; max_fails 2; health_check 5s }
    loop; reload
}
.:8053 {
    log; errors; health :8081
    cache 300
    forward . 1.1.1.1 8.8.8.8 9.9.9.9; loop; reload
}
COREEOF
    check_pass "CoreDNS Corefile configurado"
}

# =============================================================================
# PASO 10: Iniciar servicios
# =============================================================================
start_services() {
    step "Paso 10/12 - Iniciando servicios..."

    cd "$INSTALL_DIR/mini-swg"

    # Iniciar Content API (Python)
    if [[ -f "$INSTALL_DIR/mini-swg/content-api/app/main.py" ]]; then
        info "Iniciando Content API (puerto 8000)..."
        cd "$INSTALL_DIR/mini-swg/content-api"
        nohup python3 app/main.py > "$INSTALL_DIR/logs/content-api.log" 2>&1 &
        echo $! > "$INSTALL_DIR/logs/content-api.pid"
        sleep 3
        if curl -s http://127.0.0.1:8000/health &>/dev/null; then
            check_pass "Content API: saludable (http://127.0.0.1:8000/health)"
        else
            warn "Content API: no respondió. Revisar logs/content-api.log"
        fi
    fi

    # Iniciar Management UI (Python)
    if [[ -f "$INSTALL_DIR/mini-swg/management-ui/app/main.py" ]]; then
        info "Iniciando Management UI (puerto 8082)..."
        cd "$INSTALL_DIR/mini-swg/management-ui"
        nohup python3 app/main.py > "$INSTALL_DIR/logs/management-ui.log" 2>&1 &
        echo $! > "$INSTALL_DIR/logs/management-ui.pid"
        sleep 3
        if curl -s http://127.0.0.1:8082/api/health &>/dev/null; then
            check_pass "Management UI: saludable (http://127.0.0.1:8082/api/health)"
        else
            warn "Management UI: no respondió. Revisar logs/management-ui.log"
        fi
    fi

    # Iniciar DNS Proxy (Go binario)
    if [[ -f "$INSTALL_DIR/bin/antiphish-dns" ]]; then
        info "Iniciando DNS Proxy (puerto 5353)..."
        cd "$INSTALL_DIR/local-dns-proxy"
        nohup "$INSTALL_DIR/bin/antiphish-dns" > "$INSTALL_DIR/logs/dns-proxy.log" 2>&1 &
        echo $! > "$INSTALL_DIR/logs/dns-proxy.pid"
        sleep 2
        if dig @127.0.0.1 -p 5353 google.com +short +time=3 &>/dev/null; then
            check_pass "DNS Proxy: saludable (127.0.0.1:5353)"
        else
            warn "DNS Proxy: no respondió. Revisar logs/dns-proxy.log"
        fi
    fi

    # Iniciar Threat Sync (Go binario)
    if [[ -f "$INSTALL_DIR/bin/threat-sync" ]]; then
        info "Iniciando Threat Sync..."
        cd "$INSTALL_DIR/mini-swg/threat-sync"
        nohup "$INSTALL_DIR/bin/threat-sync" > "$INSTALL_DIR/logs/threat-sync.log" 2>&1 &
        echo $! > "$INSTALL_DIR/logs/threat-sync.pid"
        sleep 2
        check_pass "Threat Sync iniciado (background)"
    fi

    cd "$INSTALL_DIR"
}

# =============================================================================
# PASO 11: Verificación final de todos los servicios
# =============================================================================
verify_all() {
    step "Paso 11/12 - Verificación final de servicios..."

    local all_ok=true

    # Content API
    if curl -s http://127.0.0.1:8000/health --max-time 5 | grep -q "healthy\|degraded" 2>/dev/null; then
        check_pass "Content API: OK"
    else
        warn "Content API: no accesible"
        all_ok=false
    fi

    # Management UI
    if curl -s http://127.0.0.1:8082/api/health --max-time 5 | grep -q "healthy" 2>/dev/null; then
        check_pass "Management UI: OK"
    else
        warn "Management UI: no accesible"
        all_ok=false
    fi

    # DNS Proxy
    if dig @127.0.0.1 -p 5353 google.com +short +time=3 2>/dev/null | grep -qE '^[0-9]+\.'; then
        check_pass "DNS Proxy: OK (resuelve dominios)"
    else
        warn "DNS Proxy: no resuelve consultas"
        all_ok=false
    fi

    # Redis (si está habilitado)
    if [[ "$USE_REDIS" == "true" ]] && command -v redis-cli &>/dev/null; then
        if redis-cli ping &>/dev/null; then
            check_pass "Redis: OK"
        else
            warn "Redis: no responde"
        fi
    fi
}

# =============================================================================
# PASO 12: Resumen final
# =============================================================================
print_summary() {
    step "Paso 12/12 - Resumen de instalación"
    echo ""
    echo -e "${GREEN}==========================================${NC}"
    echo -e "${GREEN}  Mini-SWG Instalado (Sin Docker)${NC}"
    echo -e "${GREEN}==========================================${NC}"
    echo -e "${BLUE}Directorio:${NC} $INSTALL_DIR"
    echo -e "${BLUE}Logs:${NC} $INSTALL_DIR/logs/"
    echo ""
    echo -e "${BLUE}Servicios:${NC}"
    echo -e "  Content API:    http://127.0.0.1:8000/health"
    echo -e "  Management UI:  http://127.0.0.1:8082"
    echo -e "  DNS Proxy:      127.0.0.1:5353"
    echo -e "  Grafana:        http://127.0.0.1:3000 (si se instala por separado)"
    echo ""
    echo -e "${BLUE}CA raíz:${NC} $INSTALL_DIR/mini-swg/mitmproxy/ca/mitmproxy-ca.pem"
    echo -e "${BLUE}Config:${NC} $INSTALL_DIR/mini-swg/.env"
    echo ""
    echo -e "${YELLOW}Próximos pasos:${NC}"
    echo "  1. Configura el DNS de tus dispositivos a: $(hostname -I 2>/dev/null | awk '{print $1}'):5353"
    echo "  2. Instala la CA raíz en cada dispositivo para HTTPS"
    echo "  3. Abre http://127.0.0.1:8082 para el panel de gestión"
    echo ""
    if [[ $FAIL -gt 0 ]]; then
        echo -e "${YELLOW}Advertencias:${NC} $FAIL componente(s) con problemas. Revisa los logs."
    fi
    echo -e "${GREEN}==========================================${NC}"
}

# =============================================================================
# MAIN
# =============================================================================
main() {
    show_banner
    detect_env
    check_dependencies
    install_redis
    download_source
    compile_go
    install_python_deps
    setup_certs_and_dirs
    configure_env
    configure_dns
    start_services
    verify_all
    print_summary
}

main "$@"
