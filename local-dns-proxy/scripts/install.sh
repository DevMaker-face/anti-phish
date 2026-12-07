#!/bin/bash
# Anti-Phish DNS Proxy - Linux/macOS Installer

set -e

APP_NAME="antiphish-dns"
VERSION="1.0.0"
REPO="https://github.com/yourusername/anti-phish"  # Update this
INSTALL_DIR="/usr/local/bin"
CONFIG_DIR="$HOME/.config/$APP_NAME"
SYSTEMD_DIR="/etc/systemd/system"
LAUNCHD_DIR="/Library/LaunchDaemons"

# Colors
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

log() { echo -e "${GREEN}[+]${NC} $1"; }
warn() { echo -e "${YELLOW}[!]${NC} $1"; }
err() { echo -e "${RED}[-]${NC} $1"; }

detect_os() {
    case "$(uname -s)" in
        Linux*)     OS="linux";;
        Darwin*)    OS="darwin";;
        *)          err "Unsupported OS"; exit 1;;
    esac
    ARCH=$(uname -m)
    case "$ARCH" in
        x86_64)     ARCH="amd64";;
        arm64|aarch64) ARCH="arm64";;
        armv7l)     ARCH="armv7";;
        *)          err "Unsupported arch: $ARCH"; exit 1;;
    esac
    log "Detected: $OS/$ARCH"
}

check_root() {
    if [[ $EUID -ne 0 ]]; then
        warn "Not running as root. Service installation will require sudo."
        SUDO="sudo"
    else
        SUDO=""
    fi
}

download_binary() {
    local url="${REPO}/releases/download/v${VERSION}/${APP_NAME}_${OS}_${ARCH}"
    local dest="${INSTALL_DIR}/${APP_NAME}"
    
    log "Downloading binary from $url"
    if command -v curl &> /dev/null; then
        $SUDO curl -fsSL "$url" -o "$dest" || { err "Download failed"; exit 1; }
    elif command -v wget &> /dev/null; then
        $SUDO wget -q "$url" -O "$dest" || { err "Download failed"; exit 1; }
    else
        err "curl or wget required"; exit 1
    fi
    $SUDO chmod +x "$dest"
    log "Installed to $dest"
}

create_config() {
    mkdir -p "$CONFIG_DIR"
    local config_file="$CONFIG_DIR/config.yaml"
    
    if [[ ! -f "$config_file" ]]; then
        log "Creating default config at $config_file"
        cat > "$config_file" << 'CONFIGEOF'
server:
  listen: "127.0.0.1:5353"
  upstream: ["1.1.1.1:53", "8.8.8.8:53", "9.9.9.9:53"]
  timeout: "5s"

redis:
  addr: "localhost:6379"
  db: 0
  key_prefix: "antiphish:"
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
  suspicious_tlds: [".xyz", ".top", ".loan", ".click", ".country", ".stream", ".gdn", ".mom", ".xin", ".kim", ".cf", ".tk", ".ml", ".ga"]
  brand_keywords: ["paypal", "amazon", "microsoft", "apple", "google", "facebook", "instagram", "whatsapp", "netflix", "spotify", "github", "gitlab", "bitbucket", "atlassian", "slack", "discord", "telegram", "signal", "protonmail", "outlook", "office365", "azure", "aws", "cloudflare", "digitalocean", "linode", "vultr", "hetzner", "ovh", "scaleway"]
  punycode_check: true
  entropy_threshold: 3.5
  min_domain_age_days: 30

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

system:
  auto_configure_dns: true
  backup_dns: "1.1.1.1"
CONFIGEOF
    else
        log "Config already exists at $config_file"
    fi
}

install_service() {
    if [[ "$OS" == "linux" ]]; then
        log "Installing systemd service..."
        $SUDO tee "$SYSTEMD_DIR/$APP_NAME.service" > /dev/null << SVC_EOF
[Unit]
Description=Anti-Phish DNS Proxy
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
ExecStart=$INSTALL_DIR/$APP_NAME -config $CONFIG_DIR/config.yaml
Restart=on-failure
RestartSec=5
StandardOutput=journal
StandardError=journal
CapabilityBoundingSet=CAP_NET_BIND_SERVICE
AmbientCapabilities=CAP_NET_BIND_SERVICE

[Install]
WantedBy=multi-user.target
SVC_EOF
        $SUDO systemctl daemon-reload
        $SUDO systemctl enable $APP_NAME
        $SUDO systemctl start $APP_NAME
        log "Service installed and started. Check: systemctl status $APP_NAME"

    elif [[ "$OS" == "darwin" ]]; then
        log "Installing launchd service..."
        $SUDO tee "$LAUNCHD_DIR/com.antiphish.dns.plist" > /dev/null << PLIST_EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>Label</key>
    <string>com.antiphish.dns</string>
    <key>ProgramArguments</key>
    <array>
        <string>$INSTALL_DIR/$APP_NAME</string>
        <string>-config</string>
        <string>$CONFIG_DIR/config.yaml</string>
    </array>
    <key>RunAtLoad</key>
    <true/>
    <key>KeepAlive</key>
    <true/>
    <key>StandardOutPath</key>
    <string>/var/log/antiphish-dns.log</string>
    <key>StandardErrorPath</key>
    <string>/var/log/antiphish-dns.error.log</string>
</dict>
</plist>
PLIST_EOF
        $SUDO launchctl load "$LAUNCHD_DIR/com.antiphish.dns.plist"
        log "Service installed. Check: sudo launchctl list | grep antiphish"
    fi
}

verify_installation() {
    log "Verifying installation..."
    sleep 2
    
    # Test DNS resolution
    if command -v dig &> /dev/null; then
        if dig @127.0.0.1 -p 5353 google.com +short | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$'; then
            log "DNS resolution test: PASSED"
        else
            warn "DNS resolution test: FAILED (check logs)"
        fi
    fi
    
    # Test blocking
    if dig @127.0.0.1 -p 5353 test.xyz +short | grep -q "NXDOMAIN"; then
        log "Blocking test: PASSED"
    else
        warn "Blocking test: may not be working"
    fi
}

print_usage() {
    cat << USAGE_EOF

${GREEN}Installation complete!${NC}

Usage:
  $APP_NAME                    # Run in foreground
  $APP_NAME -test              # Test config and exit
  $APP_NAME -status            # Show service status

Service management:
  systemctl start|stop|restart|status $APP_NAME    # Linux
  sudo launchctl start|stop com.antiphish.dns      # macOS

Config file: $CONFIG_DIR/config.yaml
Logs: journalctl -u $APP_NAME -f          # Linux
      tail -f /var/log/antiphish-dns.log  # macOS

To configure your system DNS to use this proxy:
  - The service auto-configures DNS on start (if enabled in config)
  - Or manually set DNS to 127.0.0.1:5353

To uninstall:
  $0 --uninstall

USAGE_EOF
}

uninstall() {
    log "Uninstalling..."
    if [[ "$OS" == "linux" ]]; then
        $SUDO systemctl stop $APP_NAME 2>/dev/null
        $SUDO systemctl disable $APP_NAME 2>/dev/null
        $SUDO rm -f "$SYSTEMD_DIR/$APP_NAME.service"
        $SUDO systemctl daemon-reload
    elif [[ "$OS" == "darwin" ]]; then
        $SUDO launchctl unload "$LAUNCHD_DIR/com.antiphish.dns.plist" 2>/dev/null
        $SUDO rm -f "$LAUNCHD_DIR/com.antiphish.dns.plist"
    fi
    $SUDO rm -f "$INSTALL_DIR/$APP_NAME"
    rm -rf "$CONFIG_DIR"
    log "Uninstalled."
}

main() {
    detect_os
    check_root
    
    if [[ "$1" == "--uninstall" ]]; then
        uninstall
        exit 0
    fi
    
    log "Installing Anti-Phish DNS Proxy v$VERSION"
    download_binary
    create_config
    install_service
    verify_installation
    print_usage
}

main "$@"
