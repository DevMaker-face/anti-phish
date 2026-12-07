#!/bin/bash
# Mini-SWG Setup Script
# Sets up the complete anti-phishing stack

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"

# Colors
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m'

log() { echo -e "${GREEN}[+]${NC} $1"; }
warn() { echo -e "${YELLOW}[!]${NC} $1"; }
err() { echo -e "${RED}[-]${NC} $1"; }
info() { echo -e "${BLUE}[i]${NC} $1"; }

check_requirements() {
    log "Checking requirements..."
    
    # Docker
    if ! command -v docker &> /dev/null; then
        err "Docker not found. Please install Docker first."
        exit 1
    fi
    
    # Docker Compose
    if ! command -v docker-compose &> /dev/null && ! docker compose version &> /dev/null; then
        err "Docker Compose not found. Please install Docker Compose first."
        exit 1
    fi
    
    # Check Docker daemon
    if ! docker info &> /dev/null; then
        err "Docker daemon not running. Please start Docker."
        exit 1
    fi
    
    log "Requirements OK"
}

create_directories() {
    log "Creating directories..."
    
    dirs=(
        "policies"
        "mitmproxy/scripts"
        "mitmproxy/ca"
        "content-api/app"
        "threat-sync"
        "grafana/provisioning/datasources"
        "grafana/provisioning/dashboards"
        "grafana/dashboards"
        "prometheus/rules"
        "loki"
        "promtail"
        "alertmanager"
        "coredns"
        "scripts"
        "ca"
        "data"
    )
    
    for dir in "${dirs[@]}"; do
        mkdir -p "$PROJECT_ROOT/$dir"
    done
    
    log "Directories created"
}

generate_ca() {
    log "Generating CA certificate for mitmproxy..."
    
    CA_DIR="$PROJECT_ROOT/mitmproxy/ca"
    CA_CERT="$CA_DIR/mitmproxy-ca.pem"
    CA_KEY="$CA_DIR/mitmproxy-ca-key.pem"
    
    if [ ! -f "$CA_CERT" ] || [ ! -f "$CA_KEY" ]; then
        openssl req -x509 -newkey rsa:4096 -sha256 \
            -days 3650 \
            -nodes \
            -keyout "$CA_KEY" \
            -out "$CA_CERT" \
            -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" \
            -addext "basicConstraints=critical,CA:true" \
            -addext "keyUsage=critical,keyCertSign,cRLSign" \
            2>/dev/null
        
        # Create P12 for Windows import
        openssl pkcs12 -export \
            -in "$CA_CERT" \
            -inkey "$CA_KEY" \
            -out "$CA_DIR/mitmproxy-ca.p12" \
            -passout pass: \
            -name "Mini-SWG Root CA" 2>/dev/null || true
        
        log "CA certificate generated at $CA_CERT"
    else
        log "CA certificate already exists"
    fi
}

create_env_file() {
    log "Creating .env file..."
    
    cat > "$PROJECT_ROOT/.env" << ENVEOF
# Mini-SWG Environment Variables
# Copy to .env and customize

# SMTP for alerts (optional)
SMTP_PASSWORD=changeme

# External APIs (optional)
VIRUSTOTAL_API_KEY=
ABUSE_CH_API_KEY=
WHOIS_API_KEY=

# Grafana
GF_SECURITY_ADMIN_PASSWORD=miniswg123

# Timezone
TZ=UTC
ENVEOF
    
    log ".env file created. Please edit with your credentials."
}

build_images() {
    log "Building Docker images..."
    
    cd "$PROJECT_ROOT"
    
    # Build custom images
    docker-compose build --parallel mitmproxy content-api threat-sync dns-proxy 2>&1 | tail -20
    
    log "Images built"
}

pull_images() {
    log "Pulling base images..."
    
    cd "$PROJECT_ROOT"
    docker-compose pull --ignore-pull-failures 2>&1 | tail -10
    
    log "Base images pulled"
}

start_stack() {
    log "Starting Mini-SWG stack..."
    
    cd "$PROJECT_ROOT"
    docker-compose up -d
    
    log "Waiting for services to be healthy..."
    sleep 10
    
    # Check health
    check_health
}

check_health() {
    log "Checking service health..."
    
    services=("redis" "opa" "coredns" "mitmproxy" "content-api" "threat-sync" "dns-proxy" "prometheus" "grafana" "loki" "promtail" "alertmanager")
    
    for service in "${services[@]}"; do
        if docker-compose ps "$service" | grep -q "Up"; then
            log "  ✓ $service: Running"
        else
            warn "  ✗ $service: Not running"
        fi
    done
}

print_access_info() {
    echo ""
    echo "=========================================="
    echo "Mini-SWG Stack Deployed Successfully!"
    echo "=========================================="
    echo ""
    echo "Access Points:"
    echo "  Grafana:        http://localhost:3000 (admin/miniswg123)"
    echo "  Prometheus:     http://localhost:9090"
    echo "  Alertmanager:   http://localhost:9093"
    echo "  OPA:            http://localhost:8181"
    echo "  mitmproxy UI:   http://localhost:8081"
    echo "  Content API:    http://localhost:8000/docs"
    echo "  Loki:           http://localhost:3100"
    echo ""
    echo "Proxy Configuration:"
    echo "  HTTP/HTTPS Proxy:  localhost:8080"
    echo "  DNS Proxy:         localhost:5353 (UDP/TCP)"
    echo "  DoH Endpoint:      https://localhost:8053/dns-query"
    echo ""
    echo "CA Certificate (for trust store):"
    echo "  $PROJECT_ROOT/mitmproxy/ca/mitmproxy-ca.pem"
    echo "  $PROJECT_ROOT/mitmproxy/ca/mitmproxy-ca.p12 (no password)"
    echo ""
    echo "Configure your system/browser:"
    echo "  1. Import CA certificate to trust store"
    echo "  2. Set HTTP/HTTPS proxy to localhost:8080"
    echo "  3. Set DNS to localhost:5353 (or use DoH)"
    echo ""
    echo "Logs:"
    echo "  docker-compose logs -f [service]"
    echo ""
    echo "Stop:"
    echo "  docker-compose down"
    echo ""
}

main() {
    echo "=========================================="
    echo "Mini-SWG Setup"
    echo "=========================================="
    echo ""
    
    check_requirements
    create_directories
    generate_ca
    create_env_file
    pull_images
    build_images
    start_stack
    print_access_info
}

main "$@"
