#!/usr/bin/env bash
# Mini-SWG v1.0.0 - Universal Linux/macOS Installer (100% Automático)
# Detecta OS, instala dependencias, compila, configura y deja funcionando

set -euo pipefail

VERSION="1.0.0"
REPO="DevMaker-face/anti-phish"
INSTALL_DIR="${INSTALL_DIR:-/opt/mini-swg}"
RELEASE_URL="https://github.com/${REPO}/releases/latest/download/mini-swg-v${VERSION}.tar.gz"

RED='\033[0;31m'; GREEN='\033[0;32m'; YELLOW='\033[1;33m'; BLUE='\033[0;34m'; CYAN='\033[0;36m'; NC='\033[0m'
log() { echo -e "${GREEN}[+]${NC} $1"; }
warn() { echo -e "${YELLOW}[!]${NC} $1"; }
err() { echo -e "${RED}[-]${NC} $1"; exit 1; }
info() { echo -e "${BLUE}[i]${NC} $1"; }
step() { echo -e "${CYAN}[→]${NC} $1"; }

show_banner() {
    echo -e "${CYAN}"
    cat << 'EOF'
╔═══════════════════════════════════════════════════════════════╗
║           Mini-SWG v1.0.0 - Universal Installer               ║
║      Personal Secure Web Gateway - Zero Cost, Zero Cloud      ║
║                    100% AUTOMÁTICO                            ║
╚═══════════════════════════════════════════════════════════════╝
EOF
    echo -e "${NC}"
}

check_root() { [[ $EUID -eq 0 ]] || err "Ejecutar como root: sudo ./install.sh"; }

detect_os() {
    OS=$(uname -s | tr '[:upper:]' '[:lower:]')
    ARCH=$(uname -m)
    case "$OS" in
        linux) DISTRO=$(. /etc/os-release 2>/dev/null && echo $ID) ;;
        darwin) DISTRO="macos" ;;
        *) err "OS no soportado: $OS" ;;
    esac
    log "OS: $OS ($DISTRO) - Arch: $ARCH"
}

check_hardware() {
    if [[ "$OS" == "linux" ]]; then
        RAM_GB=$(awk '/MemTotal/ {print int($2/1024/1024)}' /proc/meminfo)
        CPU_CORES=$(nproc)
        DISK_GB=$(df -BG "$INSTALL_DIR" 2>/dev/null | awk 'NR==2 {print $4}' | tr -d 'G' || echo 0)
    else
        RAM_GB=$(sysctl -n hw.memsize | awk '{print int($1/1024/1024/1024)}')
        CPU_CORES=$(sysctl -n hw.ncpu)
        DISK_GB=$(df -BG "$INSTALL_DIR" 2>/dev/null | awk 'NR==2 {print $4}' | tr -d 'G' || echo 0)
    fi
    log "Hardware: ${RAM_GB}GB RAM | ${CPU_CORES} cores | ${DISK_GB}GB libre"
    [[ $RAM_GB -lt 2 ]] && warn "RAM < 2GB. Recomendado: 4GB+"
    [[ $DISK_GB -lt 5 ]] && warn "Disco < 5GB. Necesario: 10GB+"
}

install_docker() {
    step "Instalando Docker..."
    if command -v docker &>/dev/null; then
        log "Docker: $(docker --version)"
    else
        case "$OS" in
            linux) curl -fsSL https://get.docker.com | sh ;;
            darwin) 
                command -v brew &>/dev/null && brew install --cask docker || err "Instala Docker Desktop: https://docker.com/products/docker-desktop"
                ;;
        esac
        log "Docker instalado"
    fi
    
    if docker compose version &>/dev/null; then
        log "Docker Compose: $(docker compose version)"
    elif command -v docker-compose &>/dev/null; then
        log "Docker Compose: $(docker-compose --version)"
    else
        case "$OS" in
            linux)
                COMPOSE_VERSION=$(curl -s https://api.github.com/repos/docker/compose/releases/latest | grep tag_name | cut -d '"' -f 4)
                curl -fsSL "https://github.com/docker/compose/releases/download/${COMPOSE_VERSION}/docker-compose-$(uname -s)-$(uname -m)" -o /usr/local/bin/docker-compose
                chmod +x /usr/local/bin/docker-compose
                ;;
            darwin) brew install docker-compose ;;
        esac
    fi
    
    [[ "$OS" == "linux" && -n "${SUDO_USER:-}" ]] && usermod -aG docker "$SUDO_USER" && log "Usuario $SUDO_USER -> grupo docker"
}

download_release() {
    step "Descargando Mini-SWG v$VERSION..."
    mkdir -p "$INSTALL_DIR"
    cd "$INSTALL_DIR"
    curl -fsSL "$RELEASE_URL" -o mini-swg.tar.gz || wget -q "$RELEASE_URL" -O mini-swg.tar.gz
    tar -xzf mini-swg.tar.gz
    cd mini-swg-v${VERSION}/mini-swg
    log "Release en $(pwd)"
}

configure_environment() {
    step "Configurando entorno..."
    
    # .env
    [[ -f .env ]] || { cp .env.example .env; log ".env creado"; }
    
    # CA para mitmproxy
    mkdir -p mitmproxy/ca
    CA_CERT="mitmproxy/ca/mitmproxy-ca.pem"
    CA_KEY="mitmproxy/ca/mitmproxy-ca-key.pem"
    
    if [[ ! -f "$CA_CERT" ]]; then
        log "Generando CA..."
        openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes \
            -keyout "$CA_KEY" -out "$CA_CERT" \
            -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" \
            -addext "basicConstraints=critical,CA:true" -addext "keyUsage=critical,keyCertSign,cRLSign" 2>/dev/null
        openssl pkcs12 -export -in "$CA_CERT" -inkey "$CA_KEY" -out "mitmproxy/ca/mitmproxy-ca.p12" -passout pass: -name "Mini-SWG Root CA" 2>/dev/null || true
        log "CA generada"
    fi
    
    # IP local
    LOCAL_IP=$(hostname -I | awk '{print $1}' 2>/dev/null || ifconfig | grep -Eo 'inet (addr:)?([0-9]*\.){3}[0-9]*' | grep -v '127.0.0.1' | head -1 | awk '{print $2}')
    [[ -n "$LOCAL_IP" ]] && sed -i "s|GF_SERVER_ROOT_URL=.*|GF_SERVER_ROOT_URL=http://$LOCAL_IP:3000|" .env && log "IP: $LOCAL_IP"
}

configure_lan() {
    step "Configurando para red local (LAN)..."
    
    # Corefile LAN
    cat > coredns/Corefile << 'COREEOF'
.:53 {
    log; errors; health :8080; prometheus :9153; ready
    cache 300 { success 9984 300; denial 9984 60; prefetch 10 10% 300 }
    forward . 1.1.1.1 8.8.8.8 9.9.9.9 { prefer_udp; max_fails 2; health_check 5s; policy sequential }
    loop; reload
}
.:8053 {
    log; errors; health :8081; prometheus :9154
    doh ./certs/server.pem ./certs/server.key { endpoint /dns-query }
    cache 300
    forward . 1.1.1.1 8.8.8.8 9.9.9.9; loop; reload
}
COREEOF
    
    mkdir -p coredns/certs
    [[ -f coredns/certs/server.pem ]] || openssl req -x509 -newkey rsa:2048 -nodes -days 365 \
        -keyout coredns/certs/server.key -out coredns/certs/server.pem \
        -subj "/CN=mini-swg.local" -addext "subjectAltName=DNS:mini-swg.local,IP:127.0.0.1,IP:$LOCAL_IP" 2>/dev/null
    
    # Docker Compose override
    cat > docker-compose.override.yml << OVERRIDE_EOF
version: '3.8'
services:
  coredns:
    ports: ["53:53/udp", "53:53/tcp", "8053:8053"]
    cap_add: [NET_BIND_SERVICE]
    sysctls: [net.ipv4.ip_unprivileged_port_start=0]
  mitmproxy:
    ports: ["8080:8080", "8081:8081"]
    environment: [MITMPROXY_CA_DIR=/home/mitmproxy/.mitmproxy]
  dns-proxy:
    ports: ["5353:5353/udp", "5353:5353/tcp"]
    cap_add: [NET_BIND_SERVICE]
  grafana:
    environment: [GF_SERVER_ROOT_URL=http://${MINISWG_HOST_IP:-$LOCAL_IP}:3000, GF_SERVER_DOMAIN=${MINISWG_HOST_IP:-$LOCAL_IP}]
  prometheus:
    command: ['--config.file=/etc/prometheus/prometheus.yml', '--storage.tsdb.path=/prometheus', '--storage.tsdb.retention.time=30d', '--web.enable-lifecycle', '--web.listen-address=0.0.0.0:9090']
  grafana:
    environment: [GF_SERVER_ROOT_URL=http://${MINISWG_HOST_IP:-$LOCAL_IP}:3000, GF_SERVER_DOMAIN=${MINISWG_HOST_IP:-$LOCAL_IP}, GF_SERVER_HTTP_ADDR=0.0.0.0, GF_SERVER_HTTP_PORT=3000]
  alertmanager:
    command: ['--config.file=/etc/alertmanager/config.yml', '--storage.path=/alertmanager', '--web.listen-address=0.0.0.0:9093', '--web.external-url=http://${MINISWG_HOST_IP:-$LOCAL_IP}:9093']
  loki:
    command: -config.file=/etc/loki/local-config.yaml -target=all
  promtail:
    volumes: [/var/log:/var/log:ro, ./mitmproxy:/var/log/mitmproxy:ro]
OVERRIDE_EOF
    log "Configuración LAN aplicada"
}

create_systemd() {
    [[ "$OS" == "linux" ]] || return
    step "Creando servicio systemd..."
    cat > /etc/systemd/system/mini-swg.service << 'SYSTEMD_EOF'
[Unit]
Description=Mini-SWG v1.0.0
After=docker.service network-online.target
Wants=docker.service network-online.target
Requires=docker.service
[Service]
Type=oneshot; RemainAfterExit=yes
WorkingDirectory=/opt/mini-swg/mini-swg-v1.0.0/mini-swg
ExecStart=/usr/bin/docker-compose up -d
ExecStop=/usr/bin/docker-compose down
TimeoutStartSec=300; TimeoutStopSec=60
StandardOutput=journal; StandardError=journal
[Install] WantedBy=multi-user.target
SYSTEMD_EOF
    systemctl daemon-reload && systemctl enable mini-swg
    log "Servicio systemd: systemctl start mini-swg"
}

create_management() {
    step "Creando comando de gestión..."
    cat > /usr/local/bin/miniswg << 'MGMT_EOF'
#!/bin/bash
cd /opt/mini-swg/mini-swg-v1.0.0/mini-swg
case "${1:-status}" in
    start) docker-compose up -d ;;
    stop) docker-compose down ;;
    restart) docker-compose restart ;;
    logs) docker-compose logs -f "${2:-}" ;;
    status) docker-compose ps ;;
    update) git pull && docker-compose pull && docker-compose up -d --build ;;
    clean) docker-compose down -v --remove-orphans ;;
    test) 
        echo "=== DNS ==="; dig @127.0.0.1 -p 5353 google.com +short
        echo "=== Proxy ==="; curl -s -x http://127.0.0.1:8080 http://httpbin.org/get | jq .origin
        echo "=== API ==="; curl -s http://127.0.0.1:8000/health | jq .
        echo "=== Alerting ==="; ./scripts/test-alerting.sh telegram
        ;;
    *) echo "Uso: miniswg {start|stop|restart|logs|status|update|clean|test}" ;;
esac
MGMT_EOF
    chmod +x /usr/local/bin/miniswg
    log "Comando 'miniswg' global"
}

start_stack() {
    step "Iniciando stack..."
    docker-compose up -d
    sleep 15
    for svc in redis opa coredns dns-proxy mitmproxy content-api threat-sync prometheus grafana loki promtail alertmanager; do
        docker-compose ps "$svc" | grep -q "Up" && log "  ✓ $svc" || { warn "  ✗ $svc"; FAILED=1; }
    done
    [[ ${FAILED:-0} -eq 0 ]] && log "Todos los servicios OK" || warn "Algunos servicios fallaron"
}

verify_installation() {
    step "Verificando..."
    LOCAL_IP=$(hostname -I | awk '{print $1}')
    dig @127.0.0.1 -p 5353 google.com +short +time=3 2>/dev/null | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$' && log "✓ DNS OK" || warn "DNS falló"
    curl -s -x http://127.0.0.1:8080 http://httpbin.org/get --max-time 10 | grep -q "origin" && log "✓ Proxy OK" || warn "Proxy falló"
    curl -s http://127.0.0.1:8000/health --max-time 5 | grep -q "healthy" && log "✓ API OK" || warn "API falló"
    curl -s http://127.0.0.1:3000/api/health --max-time 5 | grep -q "ok" && log "✓ Grafana OK" || warn "Grafana falló"
}

print_final() {
    LOCAL_IP=$(hostname -I | awk '{print $1}')
    echo -e "\n${GREEN}==========================================${NC}"
    echo -e "${GREEN}  Mini-SWG v$VERSION INSTALADO${NC}"
    echo -e "${GREEN}==========================================${NC}"
    echo -e "${BLUE}Grafana:${NC} http://$LOCAL_IP:3000 (admin/miniswg123)"
    echo -e "${BLUE}Prometheus:${NC} http://$LOCAL_IP:9090"
    echo -e "${BLUE}Proxy:${NC} $LOCAL_IP:8080 | ${BLUE}DNS:${NC} $LOCAL_IP:5353"
    echo -e "${BLUE}Gestión:${NC} miniswg start|stop|restart|logs|status|update|test"
    echo -e "${YELLOW}Editar .env y mitmproxy/config.yaml (bancos)${NC}"
    echo -e "${GREEN}==========================================${NC}"
}

main() {
    show_banner; check_root; detect_os; check_hardware
    read -p "Continuar? (y/N) " -n 1 -r; echo; [[ $REPLY =~ ^[Yy]$ ]] || exit 0
    install_docker; download_release; configure_environment; configure_lan; create_systemd; create_management; start_stack; verify_installation; print_final
}
main "$@"
