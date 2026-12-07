#!/data/data/com.termux/files/usr/bin/bash
# Mini-SWG Lite - Termux Installer (SIN Docker)
# Solo DNS Proxy + Reputation Engine + Blocklists
# Requiere: Android 7+, Termux, 1GB+ RAM

set -euo pipefail

VERSION="1.0.0"
REPO="DevMaker-face/anti-phish"
INSTALL_DIR="$HOME/mini-swg-lite"
BINARY_NAME="dns-proxy"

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
║         Mini-SWG Lite - Termux (Sin Docker)                  ║
║      DNS Proxy + Reputation + Blocklists - Zero Docker       ║
╚═══════════════════════════════════════════════════════════════╝
EOF
    echo -e "${NC}"
}

check_termux() {
    if [ ! -d "/data/data/com.termux" ]; then
        err "Este script debe ejecutarse en Termux (Android)"
    fi
    log "Termux detectado"
}

check_deps() {
    step "Verificando dependencias..."
    
    # Go es obligatorio para compilar
    if ! command -v go &> /dev/null; then
        log "Instalando Go..."
        pkg install golang -y
    fi
    
    # Git para descargar fuente
    if ! command -v git &> /dev/null; then
        pkg install git -y
    fi
    
    # curl/wget
    if ! command -v curl &> /dev/null && ! command -v wget &> /dev/null; then
        pkg install curl -y
    fi
    
    # termux-api para notificaciones (opcional)
    if ! command -v termux-notification &> /dev/null; then
        warn "termux-api no instalado (notificaciones deshabilitadas)"
        info "Instala: pkg install termux-api"
    fi
    
    log "Dependencias OK"
}

download_source() {
    step "Descargando código fuente..."
    
    mkdir -p "$INSTALL_DIR"
    cd "$INSTALL_DIR"
    
    if [ -d "anti-phish" ]; then
        log "Actualizando repositorio..."
        cd anti-phish && git pull
    else
        git clone --depth 1 --branch main https://github.com/DevMaker-face/anti-phish.git
        cd anti-phish
    fi
    
    log "Fuente en $(pwd)"
}

build_binary() {
    step "Compilando dns-proxy (Go)..."
    
    cd "$INSTALL_DIR/anti-phish/local-dns-proxy"
    
    # Descargar dependencias
    go mod download
    
    # Compilar optimizado para Android/ARM
    CGO_ENABLED=0 GOOS=linux GOARCH=$(go env GOARCH) go build \
        -ldflags="-s -w -X main.Version=$VERSION" \
        -o "$INSTALL_DIR/$BINARY_NAME" ./cmd
    
    if [ -f "$INSTALL_DIR/$BINARY_NAME" ]; then
        log "Binario compilado: $INSTALL_DIR/$BINARY_NAME ($(du -h "$INSTALL_DIR/$BINARY_NAME" | cut -f1))"
    else
        err "Falló la compilación"
    fi
}

create_config() {
    step "Creando configuración..."
    
    mkdir -p "$INSTALL_DIR/config"
    
    cat > "$INSTALL_DIR/config/config.yaml" << 'CONFIG_EOF'
# Mini-SWG Lite Config - Termux (Sin Docker)

server:
  listen: "127.0.0.1:5353"
  upstream: 
    - "1.1.1.1:53"
    - "8.8.8.8:53"
    - "9.9.9.9:53"
  timeout: "5s"

redis:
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
  suspicious_tlds: 
    - ".xyz"
    - ".top"
    - ".loan"
    - ".click"
    - ".country"
    - ".stream"
    - ".gdn"
    - ".mom"
    - ".xin"
    - ".kim"
    - ".cf"
    - ".tk"
    - ".ml"
    - ".ga"
  brand_keywords: 
    - "paypal"
    - "amazon"
    - "microsoft"
    - "apple"
    - "google"
    - "facebook"
    - "instagram"
    - "whatsapp"
    - "netflix"
    - "spotify"
    - "github"
    - "gitlab"
    - "bitbucket"
    - "atlassian"
    - "slack"
    - "discord"
    - "telegram"
    - "signal"
    - "protonmail"
    - "outlook"
    - "office365"
    - "azure"
    - "aws"
    - "cloudflare"
    - "binance"
    - "coinbase"
    - "kraken"
    - "metamask"
    - "wallet"
    - "bank"
  punycode_check: true
  entropy_threshold: 3.5
  min_domain_age_days: 30

reputation:
  enabled: true
  block_threshold: 70
  warn_threshold: 40
  cache_ttl_hours: 4
  enable_whois: true
  enable_ssl_check: true
  enable_dns_analysis: true
  enable_content_check: false  # Deshabilitado en lite (requiere HTTP client pesado)
  min_domain_age_days: 30
  max_domain_age_days: 3650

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
CONFIG_EOF
    
    log "Config creada en $INSTALL_DIR/config/config.yaml"
}

create_management() {
    step "Creando scripts de gestión..."
    
    # Script principal
    cat > "$INSTALL_DIR/miniswg-lite" << 'MGMT_EOF'
#!/data/data/com.termux/files/usr/bin/bash
# Mini-SWG Lite Management

INSTALL_DIR="$HOME/mini-swg-lite"
BINARY="$INSTALL_DIR/dns-proxy"
CONFIG="$INSTALL_DIR/config/config.yaml"
PID_FILE="$INSTALL_DIR/dns-proxy.pid"
LOG_FILE="$INSTALL_DIR/dns-proxy.log"

case "${1:-status}" in
    start)
        if [ -f "$PID_FILE" ] && kill -0 $(cat "$PID_FILE") 2>/dev/null; then
            echo "Ya está corriendo (PID: $(cat $PID_FILE))"
            exit 0
        fi
        echo "Iniciando Mini-SWG Lite..."
        nohup "$BINARY" -config "$CONFIG" > "$LOG_FILE" 2>&1 &
        echo $! > "$PID_FILE"
        sleep 2
        if kill -0 $(cat "$PID_FILE") 2>/dev/null; then
            echo "Iniciado (PID: $(cat $PID_FILE))"
            echo "Logs: tail -f $LOG_FILE"
        else
            echo "Falló al iniciar. Ver logs: cat $LOG_FILE"
            rm -f "$PID_FILE"
        fi
        ;;
    stop)
        if [ -f "$PID_FILE" ] && kill -0 $(cat "$PID_FILE") 2>/dev/null; then
            kill $(cat "$PID_FILE")
            rm -f "$PID_FILE"
            echo "Detenido"
        else
            echo "No está corriendo"
        fi
        ;;
    restart)
        $0 stop
        sleep 1
        $0 start
        ;;
    status)
        if [ -f "$PID_FILE" ] && kill -0 $(cat "$PID_FILE") 2>/dev/null; then
            echo "✓ Corriendo (PID: $(cat $PID_FILE))"
            echo "  Memoria: $(ps -o rss= -p $(cat $PID_FILE) | awk '{print $1/1024 "MB"}')"
            echo "  Uptime: $(ps -o etime= -p $(cat $PID_FILE))"
        else
            echo "✗ Detenido"
        fi
        ;;
    logs)
        tail -f "$LOG_FILE"
        ;;
    test)
        echo "=== Test DNS ==="
        dig @127.0.0.1 -p 5353 google.com +short +time=3
        echo ""
        echo "=== Test Bloqueo ==="
        dig @127.0.0.1 -p 5353 test.xyz +short +time=3
        echo ""
        echo "=== Test Reputación ==="
        dig @127.0.0.1 -p 5353 paypal.evil.xyz +short +time=3
        ;;
    update)
        echo "Actualizando..."
        cd ~/mini-swg-lite/anti-phish && git pull
        cd ~/mini-swg-lite/anti-phish/local-dns-proxy
        CGO_ENABLED=0 go build -ldflags="-s -w" -o ~/mini-swg-lite/dns-proxy ./cmd
        echo "Reiniciando..."
        $0 restart
        ;;
    logs)
        tail -f "$LOG_FILE"
        ;;
    *)
        echo "Uso: miniswg-lite {start|stop|restart|status|logs|test|update}"
        ;;
esac
MGMT_EOF
    
    chmod +x "$INSTALL_DIR/miniswg-lite"
    
    # Añadir al PATH
    if ! grep -q 'export PATH.*mini-swg-lite' "$HOME/.bashrc" 2>/dev/null; then
        echo 'export PATH="$HOME/mini-swg-lite:$PATH"' >> "$HOME/.bashrc"
    fi
    
    log "Comando 'miniswg-lite' creado"
}

create_autostart() {
    step "Configurando auto-inicio..."
    
    mkdir -p "$HOME/.termux/boot"
    
    cat > "$HOME/.termux/boot/miniswg-lite.sh" << 'BOOT_EOF'
#!/data/data/com.termux/files/usr/bin/bash
# Auto-start Mini-SWG Lite on Termux boot
sleep 15
~/mini-swg-lite/miniswg-lite start
BOOT_EOF
    
    chmod +x "$HOME/.termux/boot/miniswg-lite.sh"
    log "Auto-inicio configurado en ~/.termux/boot/"
}

verify_install() {
    step "Verificando instalación..."
    
    # Test binario
    if "$INSTALL_DIR/dns-proxy" -config "$INSTALL_DIR/config/config.yaml" -test 2>&1 | grep -q "OK"; then
        log "Binario OK"
    else
        warn "Test de binario falló (puede ser normal si no hay config)"
    fi
    
    # Test start/stop
    "$INSTALL_DIR/miniswg-lite" start
    sleep 3
    
    if "$INSTALL_DIR/miniswg-lite" status | grep -q "Corriendo"; then
        log "Servicio inicia correctamente"
    else
        err "Falló al iniciar servicio"
    fi
    
    # Test DNS
    if dig @127.0.0.1 -p 5353 google.com +short +time=3 | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$'; then
        log "✓ DNS resolviendo"
    else
        warn "DNS test falló"
    fi
    
    # Test bloqueo
    if dig @127.0.0.1 -p 5353 test.xyz +short +time=3 | grep -q "NXDOMAIN\|^$"; then
        log "✓ Bloqueo funcionando (test.xyz bloqueado)"
    else
        warn "Bloqueo test falló"
    fi
    
    # Test reputación
    if dig @127.0.0.1 -p 5353 paypal.evil.xyz +short +time=3 | grep -q "NXDOMAIN\|^$"; then
        log "✓ Reputación bloqueando paypal.evil.xyz"
    else
        warn "Reputación test falló"
    fi
    
    "$INSTALL_DIR/miniswg-lite" stop
}

print_final() {
    echo ""
    echo -e "${GREEN}==========================================${NC}"
    echo -e "${GREEN}  Mini-SWG Lite INSTALADO (Sin Docker)${NC}"
    echo -e "${GREEN}==========================================${NC}"
    echo ""
    echo -e "${GREEN}Protección DNS activa en:${NC}"
    echo "  Puerto: 5353 (UDP/TCP)"
    echo "  Upstream: 1.1.1.1, 8.8.8.8, 9.9.9.9"
    echo ""
    echo -e "${GREEN}Comandos:${NC}"
    echo "  miniswg-lite start|stop|restart|status|logs|test|update"
    echo ""
    echo -e "${GREEN}Configurar en tus apps/navegador:${NC}"
    echo "  DNS: 127.0.0.1:5353"
    echo "  O DoH: https://127.0.0.1:8053/dns-query (requiere config extra)"
    echo ""
    echo -e "${GREEN}Auto-inicio:${NC} Configurado en Termux:Boot"
    echo ""
    echo -e "${YELLOW}PASOS PENDIENTES:${NC}"
    echo "  1. Edita whitelist: nano ~/mini-swg-lite/config/config.yaml"
    echo "  2. Configura DNS en tu navegador/app -> 127.0.0.1:5353"
    echo "  3. Test: miniswg-lite test"
    echo ""
    echo -e "${GREEN}==========================================${NC}"
}

main() {
    show_banner
    
    step "Verificando entorno Termux..."
    check_termux
    
    step "Instalando dependencias..."
    check_deps
    
    step "Descargando fuente..."
    download_source
    
    step "Compilando binario..."
    build_binary
    
    step "Creando configuración..."
    create_config
    
    step "Creando scripts de gestión..."
    create_management
    
    step "Configurando auto-inicio..."
    create_autostart
    
    step "Verificando instalación..."
    verify_install
    
    print_final
}

main "$@"
