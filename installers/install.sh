#!/usr/bin/env bash
# Mini-SWG v1.0.0 - Universal Linux/macOS Installer
# Detecta OS, instala dependencias, configura y deja el sistema funcionando

set -euo pipefail

VERSION="1.0.0"
REPO="DevMaker-face/anti-phish"
INSTALL_DIR="${INSTALL_DIR:-/opt/mini-swg}"
RELEASE_URL="https://github.com/${REPO}/releases/latest/download/mini-swg-v${VERSION}.tar.gz"

# Colores
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
CYAN='\033[0;36m'
NC='\033[0m'

log() { echo -e "${GREEN}[+]${NC} $1"; }
warn() { echo -e "${YELLOW}[!]${NC} $1"; }
err() { echo -e "${RED}[-]${NC} $1"; exit 1; }
info() { echo -e "${BLUE}[i]${NC} $1"; }
step() { echo -e "${CYAN}[→]${NC} $1"; }

# Banner
show_banner() {
    echo -e "${CYAN}"
    cat << 'EOF'
╔═══════════════════════════════════════════════════════════════╗
║           Mini-SWG v1.0.0 - Universal Installer               ║
║      Personal Secure Web Gateway - Zero Cost, Zero Cloud      ║
╚═══════════════════════════════════════════════════════════════╝
EOF
    echo -e "${NC}"
}

check_root() {
    if [[ $EUID -ne 0 ]]; then
        err "Ejecutar como root: sudo ./install.sh"
    fi
}

detect_os() {
    OS="$(uname -s | tr '[:upper:]' '[:lower:]')"
    ARCH="$(uname -m)"
    
    case "$OS" in
        linux)
            if [[ -f /etc/os-release ]]; then
                . /etc/os-release
                DISTRO="$ID"
                DISTRO_VERSION="$VERSION_ID"
            fi
            ;;
        darwin)
            DISTRO="macos"
            ;;
        *)
            err "OS no soportado: $OS"
            ;;
    esac
    
    log "OS detectado: $OS ($DISTRO $DISTRO_VERSION) - Arch: $ARCH"
}

check_hardware() {
    # RAM
    if [[ "$OS" == "linux" ]]; then
        RAM_GB=$(awk '/MemTotal/ {print int($2/1024/1024)}' /proc/meminfo)
    else
        RAM_GB=$(sysctl -n hw.memsize | awk '{print int($1/1024/1024/1024)}')
    fi
    
    # CPU cores
    CPU_CORES=$(nproc 2>/dev/null || sysctl -n hw.ncpu 2>/dev/null)
    
    # Disk space
    DISK_GB=$(df -BG "$INSTALL_DIR" 2>/dev/null | awk 'NR==2 {print $4}' | tr -d 'G' || echo "0")
    
    log "Hardware: ${RAM_GB}GB RAM | ${CPU_CORES} cores | ${DISK_GB}GB libre"
    
    if [[ $RAM_GB -lt 2 ]]; then
        warn "RAM < 2GB. Funcionará pero puede ser lento. Recomendado: 4GB+"
    fi
    if [[ $DISK_GB -lt 5 ]]; then
        warn "Disco < 5GB libre. Necesario: 10GB+"
    fi
}

install_docker() {
    step "Instalando Docker..."
    
    if command -v docker &> /dev/null; then
        log "Docker ya instalado: $(docker --version)"
    else
        case "$OS" in
            linux)
                curl -fsSL https://get.docker.com | sh
                ;;
            darwin)
                if command -v brew &> /dev/null; then
                    brew install --cask docker
                else
                    err "Instala Docker Desktop manualmente en macOS: https://docker.com/products/docker-desktop"
                fi
                ;;
        esac
        log "Docker instalado"
    fi
    
    # Docker Compose
    if docker compose version &> /dev/null; then
        log "Docker Compose (plugin): $(docker compose version)"
    elif command -v docker-compose &> /dev/null; then
        log "Docker Compose (standalone): $(docker-compose --version)"
    else
        case "$OS" in
            linux)
                COMPOSE_VERSION=$(curl -s https://api.github.com/repos/docker/compose/releases/latest | grep tag_name | cut -d '"' -f 4)
                curl -fsSL "https://github.com/docker/compose/releases/download/${COMPOSE_VERSION}/docker-compose-$(uname -s)-$(uname -m)" -o /usr/local/bin/docker-compose
                chmod +x /usr/local/bin/docker-compose
                ;;
            darwin)
                brew install docker-compose
                ;;
        esac
        log "Docker Compose instalado"
    fi
    
    # Add user to docker group (Linux)
    if [[ "$OS" == "linux" && -n "${SUDO_USER:-}" ]]; then
        usermod -aG docker "$SUDO_USER"
        log "Usuario $SUDO_USER añadido al grupo docker (requiere re-login)"
    fi
}

download_release() {
    step "Descargando Mini-SWG v$VERSION..."
    
    mkdir -p "$INSTALL_DIR"
    cd "$INSTALL_DIR"
    
    if command -v curl &> /dev/null; then
        curl -fsSL "$RELEASE_URL" -o mini-swg.tar.gz
    elif command -v wget &> /dev/null; then
        wget -q "$RELEASE_URL" -O mini-swg.tar.gz
    else
        err "curl o wget requerido"
    fi
    
    tar -xzf mini-swg.tar.gz
    cd mini-swg-v${VERSION}/mini-swg
    log "Release extraído en $(pwd)"
}

configure_environment() {
    step "Configurando entorno..."
    
    # .env
    if [[ ! -f .env ]]; then
        cp .env.example .env
        log ".env creado desde template"
    else
        log ".env ya existe"
    fi
    
    # Generar CA para mitmproxy
    mkdir -p mitmproxy/ca
    CA_CERT="mitmproxy/ca/mitmproxy-ca.pem"
    CA_KEY="mitmproxy/ca/mitmproxy-ca-key.pem"
    
    if [[ ! -f "$CA_CERT" ]]; then
        log "Generando certificados CA..."
        openssl req -x509 -newkey rsa:4096 -sha256 \
            -days 3650 -nodes \
            -keyout "$CA_KEY" -out "$CA_CERT" \
            -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" \
            -addext "basicConstraints=critical,CA:true" \
            -addext "keyUsage=critical,keyCertSign,cRLSign" 2>/dev/null
        
        openssl pkcs12 -export \
            -in "$CA_CERT" -inkey "$CA_KEY" \
            -out "mitmproxy/ca/mitmproxy-ca.p12" \
            -passout pass: -name "Mini-SWG Root CA" 2>/dev/null || true
        
        log "CA generada en $CA_CERT"
    fi
    
    # Configurar .env con IP local
    LOCAL_IP=$(hostname -I | awk '{print $1}' 2>/dev/null || ifconfig | grep -Eo 'inet (addr:)?([0-9]*\.){3}[0-9]*' | grep -v '127.0.0.1' | head -1 | awk '{print $2}')
    if [[ -n "$LOCAL_IP" ]]; then
        sed -i "s|^GF_SERVER_ROOT_URL=.*|GF_SERVER_ROOT_URL=http://$LOCAL_IP:3000|" .env
        log "IP local detectada: $LOCAL_IP"
    fi
}

configure_dns_for_lan() {
    step "Configurando DNS para red local..."
    
    # Corefile para LAN
    cat > coredns/Corefile << 'COREEOF'
.:53 {
    log
    errors
    health :8080
    prometheus :9153
    ready
    
    cache 300 {
        success 9984 300
        denial 9984 60
        prefetch 10 10% 300
    }
    
    forward . 1.1.1.1 8.8.8.8 9.9.9.9 {
        prefer_udp
        max_fails 2
        health_check 5s
        policy sequential
    }
    
    loop
    reload
}

# DoH en puerto 8053
.:8053 {
    log
    errors
    health :8081
    prometheus :9154
    
    doh ./certs/server.pem ./certs/server.key {
        endpoint /dns-query
    }
    
    cache 300
    forward . 1.1.1.1 8.8.8.8 9.9.9.9
    loop
    reload
}
COREEOF
    
    # Certificados DoH
    mkdir -p coredns/certs
    if [[ ! -f coredns/certs/server.pem ]]; then
        LOCAL_IP=$(hostname -I | awk '{print $1}')
        openssl req -x509 -newkey rsa:2048 -nodes \
            -days 365 -keyout coredns/certs/server.key \
            -out coredns/certs/server.pem \
            -subj "/CN=mini-swg.local" \
            -addext "subjectAltName=DNS:mini-swg.local,IP:127.0.0.1,IP:$LOCAL_IP" 2>/dev/null
    fi
    
    # Docker Compose override para LAN
    cat > docker-compose.override.yml << 'OVERRIDE_EOF'
version: '3.8'

services:
  coredns:
    ports:
      - "53:53/udp"
      - "53:53/tcp"
      - "8053:8053"
    cap_add:
      - NET_BIND_SERVICE
    sysctls:
      - net.ipv4.ip_unprivileged_port_start=0

  mitmproxy:
    ports:
      - "8080:8080"
      - "8081:8081"
    environment:
      - MITMPROXY_CA_DIR=/home/mitmproxy/.mitmproxy

  dns-proxy:
    ports:
      - "5353:5353/udp"
      - "5353:5353/tcp"
    cap_add:
      - NET_BIND_SERVICE

  grafana:
    environment:
      - GF_SERVER_ROOT_URL=http://${MINISWG_HOST_IP:-192.168.1.72}:3000
      - GF_SERVER_DOMAIN=${MINISWG_HOST_IP:-192.168.1.72}

  prometheus:
    command:
      - '--config.file=/etc/prometheus/prometheus.yml'
      - '--storage.tsdb.path=/prometheus'
      - '--storage.tsdb.retention.time=30d'
      - '--web.enable-lifecycle'
      - '--web.listen-address=0.0.0.0:9090'

  grafana:
    environment:
      - GF_SERVER_ROOT_URL=http://${MINISWG_HOST_IP:-192.168.1.72}:3000
      - GF_SERVER_DOMAIN=${MINISWG_HOST_IP:-192.168.1.72}
      - GF_SERVER_HTTP_ADDR=0.0.0.0
      - GF_SERVER_HTTP_PORT=3000

  alertmanager:
    command:
      - '--config.file=/etc/alertmanager/config.yml'
      - '--storage.path=/alertmanager'
      - '--web.listen-address=0.0.0.0:9093'
      - '--web.external-url=http://${MINISWG_HOST_IP:-192.168.1.72}:9093'

  loki:
    command: -config.file=/etc/loki/local-config.yaml -target=all

  promtail:
    volumes:
      - /var/log:/var/log:ro
      - ./mitmproxy:/var/log/mitmproxy:ro
OVERRIDE_EOF
    
    log "Configuración LAN aplicada"
}

create_systemd_service() {
    if [[ "$OS" == "linux" ]]; then
        step "Creando servicio systemd..."
        
        cat > /etc/systemd/system/mini-swg.service << 'SYSTEMD_EOF'
[Unit]
Description=Mini-SWG v1.0.0 - Personal Secure Web Gateway
After=docker.service network-online.target
Wants=docker.service network-online.target
Requires=docker.service

[Service]
Type=oneshot
RemainAfterExit=yes
WorkingDirectory=/opt/mini-swg/mini-swg-v1.0.0/mini-swg
ExecStart=/usr/bin/docker-compose up -d
ExecStop=/usr/bin/docker-compose down
TimeoutStartSec=300
TimeoutStopSec=60
StandardOutput=journal
StandardError=journal

[Install]
WantedBy=multi-user.target
SYSTEMD_EOF
        
        systemctl daemon-reload
        systemctl enable mini-swg
        log "Servicio systemd creado y habilitado: systemctl start mini-swg"
    fi
}

create_management_command() {
    step "Creando comando de gestión global..."
    
    cat > /usr/local/bin/miniswg << 'MGMT_EOF'
#!/bin/bash
# Mini-SWG Management

cd /opt/mini-swg/mini-swg-v1.0.0/mini-swg

case "${1:-status}" in
    start)   docker-compose up -d ;;
    stop)    docker-compose down ;;
    restart) docker-compose restart ;;
    logs)    docker-compose logs -f "${2:-}" ;;
    status)  docker-compose ps ;;
    update)  git pull && docker-compose pull && docker-compose up -d --build ;;
    clean)   docker-compose down -v --remove-orphans ;;
    test)    
        echo "=== DNS Test ==="
        dig @127.0.0.1 -p 5353 google.com +short
        echo "=== Proxy Test ==="
        curl -s -x http://127.0.0.1:8080 http://httpbin.org/get | jq .origin
        echo "=== API Test ==="
        curl -s http://127.0.0.1:8000/health | jq .
        echo "=== Alerting Test ==="
        ./scripts/test-alerting.sh telegram
        ;;
    *) echo "Uso: miniswg {start|stop|restart|logs|status|update|clean|test}" ;;
esac
MGMT_EOF
    
    chmod +x /usr/local/bin/miniswg
    log "Comando 'miniswg' disponible globalmente"
}

start_stack() {
    step "Iniciando stack Mini-SWG..."
    
    docker-compose up -d
    
    log "Esperando servicios..."
    sleep 15
    
    local services=("redis" "opa" "coredns" "dns-proxy" "mitmproxy" "content-api" "threat-sync" "prometheus" "grafana" "loki" "promtail" "alertmanager")
    local failed=0
    
    for svc in "${services[@]}"; do
        if docker-compose ps "$svc" | grep -q "Up"; then
            log "  ✓ $svc"
        else
            warn "  ✗ $svc - revisa: docker-compose logs $svc"
            failed=$((failed + 1))
        fi
    done
    
    if [[ $failed -eq 0 ]]; then
        log "Todos los servicios iniciados correctamente"
    else
        warn "$failed servicios con problemas"
    fi
}

verify_installation() {
    step "Verificando instalación..."
    
    LOCAL_IP=$(hostname -I | awk '{print $1}')
    
    # Test DNS
    if dig @127.0.0.1 -p 5353 google.com +short +time=5 | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$'; then
        log "  ✓ DNS Proxy: Resolviendo"
    else
        warn "  ✗ DNS Proxy: No resuelve"
    fi
    
    # Test Proxy
    if curl -s -x http://127.0.0.1:8080 http://httpbin.org/get --max-time 10 | grep -q "origin"; then
        log "  ✓ TLS Proxy: Funcionando"
    else
        warn "  ✗ TLS Proxy: No responde"
    fi
    
    # Test API
    if curl -s http://127.0.0.1:8000/health --max-time 5 | grep -q "healthy"; then
        log "  ✓ Content API: Healthy"
    else
        warn "  ✗ Content API: No responde"
    fi
    
    # Test Grafana
    if curl -s http://127.0.0.1:3000/api/health --max-time 5 | grep -q "ok"; then
        log "  ✓ Grafana: OK"
    else
        warn "  ✗ Grafana: No responde"
    fi
}

print_final_info() {
    LOCAL_IP=$(hostname -I | awk '{print $1}')
    
    echo ""
    echo -e "${GREEN}==========================================${NC}"
    echo -e "${GREEN}  Mini-SWG v$VERSION INSTALADO Y FUNCIONANDO${NC}"
    echo -e "${GREEN}==========================================${NC}"
    echo ""
    echo -e "${BLUE}Accesos Web:${NC}"
    echo "  Grafana:        http://$LOCAL_IP:3000 (admin/miniswg123)"
    echo "  Prometheus:     http://$LOCAL_IP:9090"
    echo "  Alertmanager:   http://$LOCAL_IP:9093"
    echo "  mitmproxy UI:   http://$LOCAL_IP:8081"
    echo "  Content API:    http://$LOCAL_IP:8000/docs"
    echo "  OPA:            http://$LOCAL_IP:8181"
    echo ""
    echo -e "${BLUE}Proxy Configuration:${NC}"
    echo "  HTTP/HTTPS:     $LOCAL_IP:8080"
    echo "  DNS:            $LOCAL_IP:5353"
    echo "  DoH:            https://$LOCAL_IP:8053/dns-query"
    echo ""
    echo -e "${BLUE}CA Certificate:${NC}"
    echo "  $PWD/mitmproxy/ca/mitmproxy-ca.pem"
    echo "  $PWD/mitmproxy/ca/mitmproxy-ca.p12"
    echo ""
    echo -e "${BLUE}Gestión:${NC}"
    echo "  miniswg start|stop|restart|logs|status|update|test"
    if [[ "$OS" == "linux" ]]; then
        echo "  systemctl start|stop|restart|status mini-swg"
    fi
    echo ""
    echo -e "${YELLOW}PASOS PENDIENTES (OBLIGATORIOS):${NC}"
    echo "  1. Edita credenciales alertas:"
    echo "     nano $PWD/.env"
    echo ""
    echo "  2. Añade TUS bancos a pinning exceptions:"
    echo "     nano $PWD/mitmproxy/config.yaml"
    echo ""
    echo "  3. Importa CA en tus dispositivos:"
    echo "     Linux: sudo cp $PWD/mitmproxy/ca/mitmproxy-ca.pem /usr/local/share/ca-certificates/ && update-ca-certificates"
    echo "     Windows: Import-Certificate -FilePath mitmproxy-ca.pem -CertStoreLocation Cert:\LocalMachine\Root"
    echo "     macOS: sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain mitmproxy-ca.pem"
    echo ""
    echo "  4. Configura proxy en dispositivos:"
    echo "     HTTP/HTTPS Proxy: $LOCAL_IP:8080"
    echo "     DNS: $LOCAL_IP:5353"
    echo ""
    echo "  5. Verifica funcionamiento:"
    echo "     miniswg test"
    echo ""
    echo -e "${GREEN}==========================================${NC}"
}

main() {
    show_banner
    check_root
    detect_os
    check_hardware
    
    read -p "Continuar instalación? (y/N) " -n 1 -r
    echo
    [[ $REPLY =~ ^[Yy]$ ]] || exit 0
    
    install_docker
    download_release
    configure_environment
    configure_dns_for_lan
    create_systemd_service
    create_management_command
    start_stack
    verify_installation
    print_final_info
}

main "$@"
