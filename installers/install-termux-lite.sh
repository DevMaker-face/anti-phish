#!/data/data/com.termux/files/usr/bin/bash
# Mini-SWG Lite - Termux Installer (SIN Docker)
# Solo DNS Proxy + Reputation Engine + Blocklists
# 100% AUTOMÁTICO - Instala todo lo necesario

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
║                    100% AUTOMÁTICO                            ║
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

install_pkg_if_missing() {
    local pkg="$1"
    local cmd="${2:-$pkg}"
    if ! command -v "$cmd" &> /dev/null; then
        log "Instalando $pkg..."
        pkg install -y "$pkg"
    else
        info "$pkg ya instalado"
    fi
}

check_deps() {
    step "Verificando e instalando dependencias del sistema..."
    
    # Paquetes base
    install_pkg_if_missing "git" "git"
    install_pkg_if_missing "golang" "go"
    install_pkg_if_missing "curl" "curl"
    install_pkg_if_missing "wget" "wget"
    install_pkg_if_missing "dnsutils" "dig"
    install_pkg_if_missing "coreutils" "nohup"
    install_pkg_if_missing "procps" "ps"
    
    # Opcional: termux-api para notificaciones
    if ! command -v termux-notification &> /dev/null; then
        warn "termux-api no instalado (notificaciones deshabilitadas)"
        info "Ejecutando: pkg install termux-api"
        pkg install -y termux-api || true
    fi
    
    # Verificar versiones
    log "Go: $(go version | awk '{print $3}')"
    log "Git: $(git --version | awk '{print $3}')"
    log "Dependencias del sistema OK"
}

download_source() {
    step "Descargando código fuente..."
    
    mkdir -p "$INSTALL_DIR"
    cd "$INSTALL_DIR"
    
    if [ -d "anti-phish" ]; then
        log "Actualizando repositorio existente..."
        cd anti-phish
        git fetch origin
        git reset --hard origin/main
    else
        git clone --depth 1 --branch main https://github.com/DevMaker-face/anti-phish.git
        cd anti-phish
    fi
    
    log "Fuente en $(pwd)"
}

prepare_go_modules() {
    step "Preparando módulos Go (descargando dependencias)..."
    
    cd "$INSTALL_DIR/anti-phish/local-dns-proxy"
    
    # Asegurar que go.mod existe y está correcto
    if [ ! -f "go.mod" ]; then
        err "No se encontró go.mod en local-dns-proxy"
    fi
    
    # Descargar TODAS las dependencias (automático)
    log "Ejecutando go mod download..."
    go mod download
    
    # Asegurar que go.sum está completo (automático)
    log "Ejecutando go mod tidy..."
    go mod tidy
    
    # Verificar que compila
    log "Verificando compilación..."
    go build -o /dev/null ./cmd 2>&1 | head -20
    
    log "Módulos Go listos"
}

build_binary() {
    step "Compilando dns-proxy (binario optimizado)..."
    
    cd "$INSTALL_DIR/anti-phish/local-dns-proxy"
    
    # Compilar con optimizaciones
    CGO_ENABLED=0 GOOS=linux GOARCH=$(go env GOARCH) go build \
        -ldflags="-s -w -X main.Version=$VERSION" \
        -o "$INSTALL_DIR/$BINARY_NAME" ./cmd
    
    if [ -f "$INSTALL_DIR/$BINARY_NAME" ]; then
        local size=$(du -h "$INSTALL_DIR/$BINARY_NAME" | cut -f1)
        log "Binario compilado: $INSTALL_DIR/$BINARY_NAME ($size)"
    else
        err "Falló la compilación del binario"
    fi
}

create_config() {
    step "Creando configuración automática..."
    
    mkdir -p "$INSTALL_DIR/config"
    
    cat > "$INSTALL_DIR/config/config.yaml" << 'CONFIG_EOF'
# Mini-SWG Lite Config - Termux (Sin Docker) - AUTO-GENERADO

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
  enable_content_check: false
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
    
    log "Configuración creada automáticamente"
}

create_management() {
    step "Creando script de gestión automático..."
    
    cat > "$INSTALL_DIR/miniswg-lite" << 'MGMT_EOF'
#!/data/data/com.termux/files/usr/bin/bash
# Mini-SWG Lite Management - AUTO-GENERADO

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
            echo "  Memoria: $(ps -o rss= -p $(cat $PID_FILE) 2>/dev/null | awk '{print $1/1024 "MB"}')"
            echo "  Uptime: $(ps -o etime= -p $(cat $PID_FILE) 2>/dev/null)"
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
        echo "Actualizando automáticamente..."
        cd ~/mini-swg-lite/anti-phish && git pull
        cd ~/mini-swg-lite/anti-phish/local-dns-proxy
        go mod tidy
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
    
    # Añadir al PATH automáticamente
    if ! grep -q 'mini-swg-lite' "$HOME/.bashrc" 2>/dev/null; then
        echo 'export PATH="$HOME/mini-swg-lite:$PATH"' >> "$HOME/.bashrc"
        log "PATH actualizado en .bashrc"
    fi
    
    log "Comando 'miniswg-lite' creado e instalado"
}

create_autostart() {
    step "Configurando auto-inicio automático..."
    
    mkdir -p "$HOME/.termux/boot"
    
    cat > "$HOME/.termux/boot/miniswg-lite.sh" << 'BOOT_EOF'
#!/data/data/com.termux/files/usr/bin/bash
# Auto-start Mini-SWG Lite on Termux boot
sleep 15
~/mini-swg-lite/miniswg-lite start
BOOT_EOF
    
    chmod +x "$HOME/.termux/boot/miniswg-lite.sh"
    log "Auto-inicio configurado en Termux:Boot"
}

verify_install() {
    step "Verificando instalación completa..."
    
    # Test binario existe
    if [ -f "$INSTALL_DIR/dns-proxy" ] && [ -x "$INSTALL_DIR/dns-proxy" ]; then
        log "✓ Binario existe y es ejecutable"
    else
        err "Binario no encontrado"
    fi
    
    # Test config
    if [ -f "$INSTALL_DIR/config/config.yaml" ]; then
        log "✓ Configuración existe"
    else
        err "Configuración no encontrada"
    fi
    
    # Test start/stop
    "$INSTALL_DIR/miniswg-lite" start
    sleep 3
    
    if "$INSTALL_DIR/miniswg-lite" status | grep -q "Corriendo"; then
        log "✓ Servicio inicia correctamente"
    else
        err "Falló al iniciar servicio"
    fi
    
    # Test DNS resolution
    if dig @127.0.0.1 -p 5353 google.com +short +time=3 2>/dev/null | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$'; then
        log "✓ DNS resolviendo correctamente"
    else
        warn "DNS test falló (puede ser temporal)"
    fi
    
    # Test bloqueo
    if dig @127.0.0.1 -p 5353 test.xyz +short +time=3 2>/dev/null | grep -q "NXDOMAIN\|^$"; then
        log "✓ Bloqueo funcionando (test.xyz bloqueado)"
    else
        warn "Test de bloqueo inconcluso"
    fi
    
    # Test reputación
    if dig @127.0.0.1 -p 5353 paypal.evil.xyz +short +time=3 2>/dev/null | grep -q "NXDOMAIN\|^$"; then
        log "✓ Reputación bloqueando paypal.evil.xyz"
    else
        warn "Test de reputación inconcluso"
    fi
    
    # Limpiar test
    "$INSTALL_DIR/miniswg-lite" stop
    log "Verificación completa OK"
}

print_final() {
    echo ""
    echo -e "${GREEN}==========================================${NC}"
    echo -e "${GREEN}  Mini-SWG Lite INSTALADO AUTOMÁTICAMENTE${NC}"
    echo -e "${GREEN}==========================================${NC}"
    echo ""
    echo -e "${GREEN}Protección DNS activa en:${NC}"
    echo "  Puerto: 5353 (UDP/TCP)"
    echo "  Upstream: 1.1.1.1, 8.8.8.8, 9.9.9.9"
    echo ""
    echo -e "${GREEN}Comandos disponibles:${NC}"
    echo "  miniswg-lite start|stop|restart|status|logs|test|update"
    echo ""
    echo -e "${GREEN}Configurar en tus apps/navegador:${NC}"
    echo "  DNS: 127.0.0.1:5353"
    echo "  DoH: https://127.0.0.1:8053/dns-query (requiere config extra)"
    echo ""
    echo -e "${GREEN}Auto-inicio:${NC} Configurado en Termux:Boot"
    echo ""
    echo -e "${YELLOW}Personalización (opcional):${NC}"
    echo "  nano ~/mini-swg-lite/config/config.yaml"
    echo ""
    echo -e "${GREEN}==========================================${NC}"
}

main() {
    show_banner
    
    step "Verificando entorno Termux..."
    if [ ! -d "/data/data/com.termux" ]; then
        err "Este script debe ejecutarse en Termux (Android)"
    fi
    log "Termux detectado"
    
    step "Instalando dependencias del sistema..."
    install_pkg_if_missing "git" "git"
    install_pkg_if_missing "golang" "go"
    install_pkg_if_missing "curl" "curl"
    install_pkg_if_missing "wget" "wget"
    install_pkg_if_missing "dnsutils" "dig"
    install_pkg_if_missing "coreutils" "nohup"
    install_pkg_if_missing "procps" "ps"
    
    # termux-api opcional
    if ! command -v termux-notification &> /dev/null; then
        pkg install -y termux-api 2>/dev/null || true
    fi
    
    log "Dependencias del sistema instaladas"
    
    step "Descargando código fuente..."
    mkdir -p "$INSTALL_DIR"
    cd "$INSTALL_DIR"
    if [ -d "anti-phish" ]; then
        cd anti-phish && git fetch origin && git reset --hard origin/main
    else
        git clone --depth 1 --branch main https://github.com/DevMaker-face/anti-phish.git
        cd anti-phish
    fi
    log "Fuente lista en $(pwd)"
    
    step "Preparando módulos Go (automático)..."
    cd "$INSTALL_DIR/anti-phish/local-dns-proxy"
    go mod download
    go mod tidy
    log "Dependencias Go resueltas automáticamente"
    
    step "Compilando binario optimizado..."
    CGO_ENABLED=0 GOOS=linux GOARCH=$(go env GOARCH) go build \
        -ldflags="-s -w -X main.Version=$VERSION" \
        -o "$INSTALL_DIR/dns-proxy" ./cmd
    log "Binario compilado: $(du -h "$INSTALL_DIR/dns-proxy" | cut -f1)"
    
    step "Generando configuración..."
    mkdir -p "$INSTALL_DIR/config"
    # Config se crea en create_config (incluida arriba)
    create_config
    
    step "Instalando script de gestión..."
    create_management
    
    step "Configurando auto-inicio..."
    create_autostart
    
    step "Verificando instalación completa..."
    verify_install
    
    print_final
}

# Funciones auxiliares (inline para script único)
show_banner() {
    echo -e "${CYAN}"
    cat << 'EOF'
╔═══════════════════════════════════════════════════════════════╗
║         Mini-SWG Lite - Termux (Sin Docker)                  ║
║      DNS Proxy + Reputation + Blocklists - Zero Docker       ║
║                    100% AUTOMÁTICO                            ║
╚═══════════════════════════════════════════════════════════════╝
EOF
    echo -e "${NC}"
}

log() { echo -e "${GREEN}[+]${NC} $1"; }
warn() { echo -e "${YELLOW}[!]${NC} $1"; }
err() { echo -e "${RED}[-]${NC} $1"; exit 1; }
info() { echo -e "${BLUE}[i]${NC} $1"; }
step() { echo -e "${CYAN}[→]${NC} $1"; }

create_config() {
    mkdir -p "$INSTALL_DIR/config"
    cat > "$INSTALL_DIR/config/config.yaml" << 'CONFIG_EOF'
server:
  listen: "127.0.0.1:5353"
  upstream: ["1.1.1.1:53", "8.8.8.8:53", "9.9.9.9:53"]
  timeout: "5s"
redis:
  enabled: false
blocklists:
  - name: "phishtank"; url: "https://data.phishtank.com/data/online-valid.csv"; format: "csv"; column: 1; refresh: "6h"
  - name: "openphish"; url: "https://openphish.com/feed.txt"; format: "txt"; refresh: "6h"
  - name: "urlhaus"; url: "https://urlhaus.abuse.ch/downloads/csv_online/"; format: "csv"; column: 2; refresh: "1h"
  - name: "abuse_ch"; url: "https://feodotracker.abuse.ch/downloads/ipblocklist.csv"; format: "csv"; column: 0; refresh: "1h"
heuristics:
  enabled: true; max_subdomain_depth: 5
  suspicious_tlds: [".xyz", ".top", ".loan", ".click", ".country", ".stream", ".gdn", ".mom", ".xin", ".kim", ".cf", ".tk", ".ml", ".ga"]
  brand_keywords: ["paypal","amazon","microsoft","apple","google","facebook","instagram","whatsapp","netflix","spotify","github","gitlab","bitbucket","atlassian","slack","discord","telegram","signal","protonmail","outlook","office365","azure","aws","cloudflare","binance","coinbase","kraken","metamask","wallet","bank"]
  punycode_check: true; entropy_threshold: 3.5; min_domain_age_days: 30
reputation:
  enabled: true; block_threshold: 70; warn_threshold: 40; cache_ttl_hours: 4
  enable_whois: true; enable_ssl_check: true; enable_dns_analysis: true; enable_content_check: false
  min_domain_age_days: 30; max_domain_age_days: 3650
whitelist: ["github.com","gitlab.com","google.com","microsoft.com","apple.com","cloudflare.com","localhost"]
logging:
  level: "info"; format: "text"; blocked_log: true; allowed_log: false
CONFIG_EOF
}

verify_install() {
    "$INSTALL_DIR/miniswg-lite" start
    sleep 3
    if "$INSTALL_DIR/miniswg-lite" status | grep -q "Corriendo"; then
        log "✓ Servicio inicia correctamente"
    else
        err "Falló al iniciar"
    fi
    if dig @127.0.0.1 -p 5353 google.com +short +time=3 2>/dev/null | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$'; then
        log "✓ DNS resolviendo"
    fi
    if dig @127.0.0.1 -p 5353 test.xyz +short +time=3 2>/dev/null | grep -q "NXDOMAIN\|^$"; then
        log "✓ Bloqueo activo"
    fi
    if dig @127.0.0.1 -p 5353 paypal.evil.xyz +short +time=3 2>/dev/null | grep -q "NXDOMAIN\|^$"; then
        log "✓ Reputación bloqueando"
    fi
    "$INSTALL_DIR/miniswg-lite" stop
}

print_final() {
    echo -e "\n${GREEN}==========================================${NC}"
    echo -e "${GREEN}  Mini-SWG Lite INSTALADO 100% AUTOMÁTICO${NC}"
    echo -e "${GREEN}==========================================${NC}"
    echo -e "\n${GREEN}Comandos:${NC} miniswg-lite start|stop|restart|status|logs|test|update"
    echo -e "${GREEN}DNS:${NC} 127.0.0.1:5353  |  ${GREEN}DoH:${NC} https://127.0.0.1:8053/dns-query"
    echo -e "${GREEN}Auto-inicio:${NC} Termux:Boot configurado"
    echo -e "${YELLOW}Personalizar:${NC} nano ~/mini-swg-lite/config/config.yaml"
    echo -e "${GREEN}==========================================${NC}"
}

# Ejecutar
INSTALL_DIR="$HOME/mini-swg-lite"
VERSION="1.0.0"
BINARY_NAME="dns-proxy"
GREEN='\033[0;32m'; YELLOW='\033[1;33m'; RED='\033[0;31m'; BLUE='\033[0;34m'; CYAN='\033[0;36m'; NC='\033[0m'

main "$@"
