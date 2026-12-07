#!/data/data/com.termux/files/usr/bin/bash
# Mini-SWG Lite - Termux Installer (SIN Docker)
# 100% AUTOMÁTICO - Resuelve dependencias, compila, configura, inicia

set -euo pipefail

VERSION="1.0.0"
INSTALL_DIR="$HOME/mini-swg-lite"
BINARY_NAME="dns-proxy"

# Colores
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

install_pkg() {
    local pkg="$1"; local cmd="${2:-$1}"
    if ! command -v "$cmd" &>/dev/null; then
        log "Instalando $pkg..."
        pkg install -y "$pkg"
    fi
}

main() {
    show_banner
    
    step "Verificando Termux..."
    [ -d "/data/data/com.termux" ] || err "Solo para Termux (Android)"
    log "Termux detectado"
    
    step "Instalando dependencias del sistema..."
    for pkg in git golang curl wget dnsutils coreutils procps; do
        install_pkg "$pkg"
    done
    pkg install -y termux-api 2>/dev/null || true
    log "Dependencias del sistema OK"
    
    step "Descargando código fuente..."
    INSTALL_DIR="$HOME/mini-swg-lite"
    mkdir -p "$INSTALL_DIR"
    cd "$INSTALL_DIR"
    
    if [ -d "anti-phish" ]; then
        cd anti-phish && git fetch origin && git reset --hard origin/main
    else
        git clone --depth 1 --branch main https://github.com/DevMaker-face/anti-phish.git
        cd anti-phish
    fi
    log "Fuente en $(pwd)"
    
    step "Resolviendo dependencias Go (automático)..."
    cd "$INSTALL_DIR/anti-phish/local-dns-proxy"
    
    # CLAVE: go mod tidy ANTES de compilar
    log "Descargando dependencias..."
    go mod download
    
    log "Limpiando y completando módulos..."
    go mod tidy
    
    # Verificar que compila
    log "Verificando compilación..."
    go build -o /dev/null ./cmd
    log "Dependencias Go resueltas"
    
    step "Compilando binario optimizado..."
    CGO_ENABLED=0 GOOS=linux GOARCH=$(go env GOARCH) go build \
        -ldflags="-s -w -X main.Version=1.0.0" \
        -o "$HOME/mini-swg-lite/dns-proxy" ./cmd
    log "Binario: $(du -h "$HOME/mini-swg-lite/dns-proxy" | cut -f1)"
    
    step "Generando configuración..."
    mkdir -p "$HOME/mini-swg-lite/config"
    cat > "$HOME/mini-swg-lite/config/config.yaml" << 'CONFIG_EOF'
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
    log "Configuración generada"
    
    step "Instalando gestor de servicios..."
    cat > "$HOME/mini-swg-lite/miniswg-lite" << 'MGMT_EOF'
#!/data/data/com.termux/files/usr/bin/bash
INSTALL_DIR="$HOME/mini-swg-lite"
BINARY="$INSTALL_DIR/dns-proxy"
CONFIG="$INSTALL_DIR/config/config.yaml"
PID_FILE="$INSTALL_DIR/dns-proxy.pid"
LOG_FILE="$INSTALL_DIR/dns-proxy.log"

case "${1:-status}" in
    start)
        [ -f "$PID_FILE" ] && kill -0 $(cat "$PID_FILE") 2>/dev/null && { echo "Ya corriendo (PID: $(cat $PID_FILE))"; exit 0; }
        nohup "$BINARY" -config "$CONFIG" > "$LOG_FILE" 2>&1 &
        echo $! > "$PID_FILE"
        sleep 2
        kill -0 $(cat "$PID_FILE") 2>/dev/null && { echo "Iniciado (PID: $(cat $PID_FILE))"; echo "Logs: tail -f $LOG_FILE"; } || { echo "Falló"; rm -f "$PID_FILE"; }
        ;;
    stop) [ -f "$PID_FILE" ] && kill -0 $(cat "$PID_FILE") 2>/dev/null && { kill $(cat "$PID_FILE"); rm -f "$PID_FILE"; echo "Detenido"; } || echo "No corriendo";;
    restart) $0 stop; sleep 1; $0 start;;
    status) [ -f "$PID_FILE" ] && kill -0 $(cat "$PID_FILE") 2>/dev/null && echo "✓ Corriendo (PID: $(cat $PID_FILE), Mem: $(ps -o rss= -p $(cat $PID_FILE) 2>/dev/null | awk '{print $1/1024 "MB"}'))" || echo "✗ Detenido";;
    logs) tail -f "$LOG_FILE";;
    test)
        echo "=== DNS ==="; dig @127.0.0.1 -p 5353 google.com +short +time=3
        echo "=== Bloqueo ==="; dig @127.0.0.1 -p 5353 test.xyz +short +time=3
        echo "=== Reputación ==="; dig @127.0.0.1 -p 5353 paypal.evil.xyz +short +time=3
        ;;
    update)
        cd ~/mini-swg-lite/anti-phish && git pull
        cd ~/mini-swg-lite/anti-phish/local-dns-proxy && go mod tidy && CGO_ENABLED=0 go build -ldflags="-s -w" -o ~/mini-swg-lite/dns-proxy ./cmd
        $0 restart
        ;;
    logs) tail -f "$LOG_FILE";;
    *) echo "Uso: miniswg-lite {start|stop|restart|status|logs|test|update}";;
esac
MGMT_EOF
    
    chmod +x "$HOME/mini-swg-lite/miniswg-lite"
    grep -q 'mini-swg-lite' "$HOME/.bashrc" 2>/dev/null || echo 'export PATH="$HOME/mini-swg-lite:$PATH"' >> "$HOME/.bashrc"
    log "Gestor instalado"
    
    step "Configurando auto-inicio..."
    mkdir -p "$HOME/.termux/boot"
    cat > "$HOME/.termux/boot/miniswg-lite.sh" << 'BOOT_EOF'
#!/data/data/com.termux/files/usr/bin/bash
sleep 15
~/mini-swg-lite/miniswg-lite start
BOOT_EOF
    chmod +x "$HOME/.termux/boot/miniswg-lite.sh"
    log "Auto-inicio en Termux:Boot"
    
    step "Verificando instalación..."
    ~/mini-swg-lite/miniswg-lite start
    sleep 3
    ~/mini-swg-lite/miniswg-lite status | grep -q "Corriendo" && log "✓ Servicio iniciado" || { echo "Falló inicio"; exit 1; }
    
    dig @127.0.0.1 -p 5353 google.com +short +time=3 2>/dev/null | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$' && log "✓ DNS OK" || warn "DNS test falló"
    dig @127.0.0.1 -p 5353 test.xyz +short +time=3 2>/dev/null | grep -q "NXDOMAIN\|^$" && log "✓ Bloqueo activo" || warn "Bloqueo test falló"
    dig @127.0.0.1 -p 5353 paypal.evil.xyz +short +time=3 2>/dev/null | grep -q "NXDOMAIN\|^$" && log "✓ Reputación bloqueando" || warn "Reputación test falló"
    
    ~/mini-swg-lite/miniswg-lite stop
    
    echo -e "\n\033[0;32m==========================================\033[0m"
    echo -e "\033[0;32m  Mini-SWG Lite INSTALADO 100% AUTOMÁTICO\033[0m"
    echo -e "\033[0;32m==========================================\033[0m"
    echo -e "\n\033[0;32mComandos:\033[0m miniswg-lite start|stop|restart|status|logs|test|update"
    echo -e "\033[0;32mDNS:\033[0m 127.0.0.1:5353  |  \033[0;32mDoH:\033[0m https://127.0.0.1:8053/dns-query"
    echo -e "\033[0;32mAuto-inicio:\033[0m Termux:Boot configurado"
    echo -e "\033[0;33mConfigurar:\033[0m nano ~/mini-swg-lite/config/config.yaml"
    echo -e "\033[0;32m==========================================\033[0m"
}

# Colores
RED='\033[0;31m'; GREEN='\033[0;32m'; YELLOW='\033[1;33m'; BLUE='\033[0;34m'; CYAN='\033[0;36m'; NC='\033[0m'
log() { echo -e "\033[0;32m[+]\033[0m $1"; }
warn() { echo -e "\033[1;33m[!]\033[0m $1"; }
err() { echo -e "\033[0;31m[-]\033[0m $1"; exit 1; }
info() { echo -e "\033[0;34m[i]\033[0m $1"; }
step() { echo -e "\033[0;36m[→]\033[0m $1"; }

# Verificar Termux
[ -d "/data/data/com.termux" ] || { echo -e "\033[0;31m[-]\033[0m Solo para Termux"; exit 1; }
echo -e "\033[0;32m[+]\033[0m Termux detectado"

# Instalar paquetes
for pkg in git golang curl wget dnsutils coreutils procps; do
    command -v ${pkg##*/} &>/dev/null || pkg install -y "$pkg"
done
pkg install -y termux-api 2>/dev/null || true

# Ejecutar
mkdir -p "$HOME/mini-swg-lite"
cd "$HOME/mini-swg-lite"

if [ -d "anti-phish" ]; then
    cd anti-phish && git fetch origin && git reset --hard origin/main
else
    git clone --depth 1 --branch main https://github.com/DevMaker-face/anti-phish.git
    cd anti-phish
fi

cd "$HOME/mini-swg-lite/anti-phish/local-dns-proxy"
go mod download
go mod tidy
go build -o /dev/null ./cmd

CGO_ENABLED=0 GOOS=linux GOARCH=$(go env GOARCH) go build -ldflags="-s -w -X main.Version=1.0.0" -o "$HOME/mini-swg-lite/dns-proxy" ./cmd

mkdir -p "$HOME/mini-swg-lite/config"
# Config ya creada arriba

# Gestor ya creado arriba

mkdir -p "$HOME/.termux/boot"
cat > "$HOME/.termux/boot/miniswg-lite.sh" << 'BOOT_EOF'
#!/data/data/com.termux/files/usr/bin/bash
sleep 15
~/mini-swg-lite/miniswg-lite start
BOOT_EOF
chmod +x "$HOME/.termux/boot/miniswg-lite.sh"

# Gestor ya creado arriba, dar permisos
chmod +x ~/mini-swg-lite/miniswg-lite
grep -q 'mini-swg-lite' "$HOME/.bashrc" 2>/dev/null || echo 'export PATH="$HOME/mini-swg-lite:$PATH"' >> "$HOME/.bashrc"

# Verificar
~/mini-swg-lite/miniswg-lite start
sleep 3
~/mini-swg-lite/miniswg-lite status | grep -q "Corriendo" && echo "✓ Servicio OK" || { echo "Falló"; exit 1; }
dig @127.0.0.1 -p 5353 google.com +short +time=3 2>/dev/null | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$' && echo "✓ DNS OK"
dig @127.0.0.1 -p 5353 test.xyz +short +time=3 2>/dev/null | grep -q "NXDOMAIN\|^$" && echo "✓ Bloqueo OK"
dig @127.0.0.1 -p 5353 paypal.evil.xyz +short +time=3 2>/dev/null | grep -q "NXDOMAIN\|^$" && echo "✓ Reputación OK"

echo -e "\n\033[0;32m==========================================\033[0m"
echo -e "\033[0;32m  Mini-SWG Lite LISTO - 100% AUTOMÁTICO\033[0m"
echo -e "\033[0;32m==========================================\033[0m"
echo -e "\nComandos: miniswg-lite start|stop|restart|status|logs|test|update"
echo "DNS: 127.0.0.1:5353  |  DoH: https://127.0.0.1:8053/dns-query"
echo "Auto-inicio: Termux:Boot configurado"
