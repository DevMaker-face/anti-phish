#!/data/data/com.termux/files/usr/bin/bash
# Mini-SWG v1.0.0 - Termux (Android) Installer
# Requiere: Android 7+, Termux 0.118+, 2GB+ RAM, 3GB+ storage
# Opcional: Root (para DNS system-wide), proot-distro (para mejor compatibilidad)

set -euo pipefail

VERSION="1.0.0"
REPO="DevMaker-face/anti-phish"
INSTALL_DIR="$HOME/mini-swg"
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

show_banner() {
    echo -e "${CYAN}"
    cat << 'EOF'
╔═══════════════════════════════════════════════════════════════╗
║         Mini-SWG v1.0.0 - Termux (Android) Installer         ║
║      Personal Secure Web Gateway - Zero Cost, Zero Cloud      ║
╚═══════════════════════════════════════════════════════════════╝
EOF
    echo -e "${NC}"
}

check_termux() {
    if [ ! -d "/data/data/com.termux" ]; then
        err "Este script debe ejecutarse en Termux (Android)"
    fi
    log "Termux detectado: $(termux-version 2>/dev/null || echo 'unknown')"
}

check_android() {
    local version=$(getprop ro.build.version.sdk 2>/dev/null || echo "0")
    if [ "$version" -lt 24 ]; then
        warn "Android SDK $version (< 24/Android 7). Algunas funciones pueden no trabajar."
    else
        log "Android SDK $version (OK)"
    fi
}

check_storage() {
    local free=$(df -h "$HOME" | awk 'NR==2 {print $4}' | sed 's/[A-Z]//g')
    log "Espacio libre: $free"
}

check_ram() {
    local total_kb=$(grep MemTotal /proc/meminfo | awk '{print $2}')
    local total_gb=$((total_kb / 1024 / 1024))
    if [ "$total_gb" -lt 2 ]; then
        warn "RAM: ${total_gb}GB (< 2GB recomendado). Puede fallar con contenedores pesados."
    else
        log "RAM: ${total_gb}GB (OK)"
    fi
}

has_root() {
    if [ "$(id -u)" -eq 0 ] || command -v su >/dev/null 2>&1; then
        return 0
    fi
    return 1
}

install_packages() {
    step "Instalando paquetes base..."
    pkg update -y && pkg upgrade -y
    pkg install -y \
        git \
        docker \
        docker-compose \
        python \
        python-pip \
        openssl \
        curl \
        wget \
        jq \
        proot-distro \
        tsu \
        net-tools \
        iproute2 \
        dnsutils \
        htop \
        vim \
        termux-api
    log "Paquetes base instalados"
}

setup_docker() {
    step "Configurando Docker en Termux..."
    
    # Iniciar dockerd en background
    if ! pgrep -f "dockerd" >/dev/null; then
        log "Iniciando dockerd..."
        dockerd > "$HOME/dockerd.log" 2>&1 &
        sleep 5
    fi
    
    # Verificar docker
    local retries=10
    while [ $retries -gt 0 ]; do
        if docker version >/dev/null 2>&1; then
            log "Docker daemon corriendo"
            break
        fi
        sleep 2
        retries=$((retries - 1))
    done
    
    if [ $retries -eq 0 ]; then
        err "Docker daemon no inició. Revisa $HOME/dockerd.log"
    fi
    
    # docker-compose
    if ! command -v docker-compose >/dev/null 2>&1; then
        pip install docker-compose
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
    
    log "Descomprimiendo..."
    tar -xzf mini-swg.tar.gz
    cd mini-swg-v${VERSION}/mini-swg
    log "Release listo en $(pwd)"
}

configure_environment() {
    step "Configurando entorno..."
    
    # .env
    if [ ! -f .env ]; then
        cp .env.example .env
        log ".env creado desde template"
    else
        log ".env ya existe"
    fi
    
    # CA para mitmproxy
    mkdir -p mitmproxy/ca
    CA_CERT="mitmproxy/ca/mitmproxy-ca.pem"
    CA_KEY="mitmproxy/ca/mitmproxy-ca-key.pem"
    
    if [ ! -f "$CA_CERT" ]; then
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
    
    # Instalar CA en Termux trust store
    mkdir -p "$PREFIX/etc/tls/certs"
    cp "$CA_CERT" "$PREFIX/etc/tls/certs/mini-swg-ca.pem"
    log "CA instalada en Termux trust store"
}

configure_dns_termux() {
    step "Configurando DNS para Termux..."
    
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
    if [ ! -f coredns/certs/server.pem ]; then
        openssl req -x509 -newkey rsa:2048 -nodes \
            -days 365 -keyout coredns/certs/server.key \
            -out coredns/certs/server.pem \
            -subj "/CN=mini-swg.local" \
            -addext "subjectAltName=DNS:mini-swg.local,IP:127.0.0.1" 2>/dev/null
    fi
    
    # Docker Compose override para Termux
    cat > docker-compose.override.yml << 'OVERRIDE_EOF'
version: '3.8'

services:
  coredns:
    ports:
      - "5353:53/udp"
      - "5353:53/tcp"
      - "8053:8053"
    cap_add:
      - NET_BIND_SERVICE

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
      - GF_SERVER_ROOT_URL=http://127.0.0.1:3000
      - GF_SERVER_DOMAIN=127.0.0.1

  prometheus:
    command:
      - '--config.file=/etc/prometheus/prometheus.yml'
      - '--storage.tsdb.path=/prometheus'
      - '--storage.tsdb.retention.time=30d'
      - '--web.enable-lifecycle'
      - '--web.listen-address=0.0.0.0:9090'

  grafana:
    environment:
      - GF_SERVER_ROOT_URL=http://127.0.0.1:3000
      - GF_SERVER_DOMAIN=127.0.0.1
      - GF_SERVER_HTTP_ADDR=0.0.0.0
      - GF_SERVER_HTTP_PORT=3000

  alertmanager:
    command:
      - '--config.file=/etc/alertmanager/config.yml'
      - '--storage.path=/alertmanager'
      - '--web.listen-address=0.0.0.0:9093'
      - '--web.external-url=http://127.0.0.1:9093'

  loki:
    command: -config.file=/etc/loki/local-config.yaml -target=all

  promtail:
    volumes:
      - /var/log:/var/log:ro
      - ./mitmproxy:/var/log/mitmproxy:ro
OVERRIDE_EOF
    
    # Auto-start DNS en boot
    mkdir -p "$HOME/.termux/boot"
    cat > "$HOME/.termux/boot/start-dns.sh" << 'DNSEOF'
#!/data/data/com.termux/files/usr/bin/bash
# Auto-start DNS proxy on Termux boot
sleep 10
cd ~/mini-swg/mini-swg-v1.0.0/mini-swg
docker-compose up -d dns-proxy 2>/dev/null
DNSEOF
    chmod +x "$HOME/.termux/boot/start-dns.sh"
    
    if has_root; then
        log "Root detectado: configurando DNS system-wide"
        cat > /system/etc/resolv.conf << 'RESOLVEOF'
nameserver 127.0.0.1
options edns0 trust-ad
RESOLVEOF
        chmod 644 /system/etc/resolv.conf 2>/dev/null || true
    else
        warn "Sin root: DNS system-wide no disponible"
        info "Usa proxy en navegador o configura DNS manual"
    fi
    
    log "DNS configurado para Termux"
}

configure_network_termux() {
    step "Configurando red para Termux..."
    
    # Permitir binding a puertos < 1024 (requiere root o capabilities)
    if has_root; then
        setcap 'cap_net_bind_service=ep' $(which docker-proxy) 2>/dev/null || true
    fi
    
    # iptables para redirigir tráfico (requiere root)
    if has_root; then
        cat > "$HOME/iptables-miniswg.sh" << 'IPTEOF'
#!/system/bin/sh
# Redirigir DNS y HTTP a Mini-SWG (requiere root)
iptables -t nat -A OUTPUT -p udp --dport 53 -j REDIRECT --to-ports 5353
iptables -t nat -A OUTPUT -p tcp --dport 53 -j REDIRECT --to-ports 5353
iptables -t nat -A OUTPUT -p tcp --dport 80 -j REDIRECT --to-ports 8080
iptables -t nat -A OUTPUT -p tcp --dport 443 -j REDIRECT --to-ports 8080
IPTEOF
        chmod +x "$HOME/iptables-miniswg.sh"
        log "Script iptables creado (ejecuta con root): $HOME/iptables-miniswg.sh"
    fi
}

create_management_script() {
    step "Creando script de gestión..."
    
    cat > "$HOME/miniswg" << 'MGMT_EOF'
#!/data/data/com.termux/files/usr/bin/bash
# Mini-SWG Management

cd ~/mini-swg/mini-swg-v1.0.0/mini-swg

case "${1:-status}" in
    start)
        docker-compose up -d
        ;;
    stop)
        docker-compose down
        ;;
    restart)
        docker-compose restart
        ;;
    logs)
        docker-compose logs -f "${2:-}"
        ;;
    status)
        docker-compose ps
        ;;
    update)
        cd ~/mini-swg && git pull && docker-compose pull && docker-compose up -d --build
        ;;
    clean)
        docker-compose down -v --remove-orphans
        ;;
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
    *)
        echo "Uso: miniswg {start|stop|restart|logs|status|update|clean|test}"
        ;;
esac
MGMT_EOF
    chmod +x "$HOME/miniswg"
    
    # Añadir al PATH
    if ! grep -q 'export PATH.*miniswg' "$HOME/.bashrc" 2>/dev/null; then
        echo 'export PATH="$HOME:$PATH"' >> "$HOME/.bashrc"
    fi
    
    log "Comando 'miniswg' creado en \$HOME"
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
    
    if [ $failed -eq 0 ]; then
        log "Todos los servicios iniciados correctamente"
    else
        warn "$failed servicios con problemas"
    fi
}

verify_installation() {
    step "Verificando instalación..."
    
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
    echo ""
    echo -e "${GREEN}==========================================${NC}"
    echo -e "${GREEN}  Mini-SWG v$VERSION INSTALADO EN TERMUX${NC}"
    echo -e "${GREEN}==========================================${NC}"
    echo ""
    echo -e "${GREEN}Accesos:${NC}"
    echo "  Grafana:        http://localhost:3000 (admin/miniswg123)"
    echo "  Prometheus:     http://localhost:9090"
    echo "  OPA:            http://localhost:8181"
    echo "  mitmproxy UI:   http://localhost:8081"
    echo "  Content API:    http://localhost:8000/docs"
    echo ""
    echo -e "${GREEN}Proxy Configuration:${NC}"
    echo "  HTTP/HTTPS:     localhost:8080"
    echo "  DNS:            localhost:5353"
    echo ""
    echo -e "${GREEN}CA Certificate:${NC}"
    echo "  $HOME/mini-swg/mini-swg-v1.0.0/mini-swg/mitmproxy/ca/mitmproxy-ca.pem"
    echo "  (Ya instalada en Termux trust store)"
    echo ""
    echo -e "${GREEN}Gestión:${NC}"
    echo "  miniswg start|stop|restart|logs|status|update|test"
    echo ""
    echo -e "${YELLOW}PASOS PENDIENTES (OBLIGATORIOS):${NC}"
    echo "  1. Edita .env con tus credenciales:"
    echo "     nano $HOME/mini-swg/mini-swg-v1.0.0/mini-swg/.env"
    echo ""
    echo "  2. Añade TUS bancos a pinning exceptions:"
    echo "     nano $HOME/mini-swg/mini-swg-v1.0.0/mini-swg/mitmproxy/config.yaml"
    echo ""
    echo "  3. Configura proxy en tu navegador/app:"
    echo "     HTTP/HTTPS Proxy: localhost:8080"
    echo ""
    echo "  4. Si tienes ROOT, ejecuta para DNS system-wide:"
    echo "     su -c '$HOME/iptables-miniswg.sh'"
    echo ""
    echo "  5. Verifica funcionamiento:"
    echo "     miniswg test"
    echo ""
    echo -e "${CYAN}==========================================${NC}"
}

main() {
    show_banner
    check_termux
    
    ROOT_AVAILABLE=false
    if has_root; then
        ROOT_AVAILABLE=true
        log "Root disponible: SÍ (funciones avanzadas habilitadas)"
    else
        warn "Root NO disponible: modo limitado (sin DNS system-wide, sin iptables)"
    fi
    
    check_android
    check_ram
    check_storage
    
    read -p "Continuar instalación? (y/N) " -n 1 -r
    echo
    [[ $REPLY =~ ^[Yy]$ ]] || exit 0
    
    install_packages
    setup_docker
    download_release
    configure_environment
    configure_dns_termux
    configure_network_termux
    create_management_script
    start_stack
    verify_installation
    print_final_info
}

main "$@"
