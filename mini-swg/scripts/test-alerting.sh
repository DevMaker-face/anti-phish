#!/bin/bash
# Test script for alerting configuration

set -e

GRAFANA_URL="http://localhost:3000"
ALERTMANAGER_URL="http://localhost:9093"
PROMETHEUS_URL="http://localhost:9090"

# Colors
GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[1;33m'
NC='\033[0m'

log() { echo -e "${GREEN}[+]${NC} $1"; }
warn() { echo -e "${YELLOW}[!]${NC} $1"; }
err() { echo -e "${RED}[-]${NC} $1"; }

test_endpoint() {
    local name=$1
    local url=$2
    local expected=${3:-200}
    
    code=$(curl -s -o /dev/null -w "%{http_code}" "$url" --max-time 5)
    if [ "$code" = "$expected" ]; then
        log "$name: OK ($code)"
        return 0
    else
        err "$name: FAIL ($code)"
        return 1
    fi
}

test_grafana_alerting() {
    log "Testing Grafana Alerting API..."
    
    # Test contact points
    code=$(curl -s -o /dev/null -w "%{http_code}" -u admin:miniswg123 "$GRAFANA_URL/api/v1/provisioning/contact-points" --max-time 5)
    if [ "$code" = "200" ]; then
        log "Grafana Contact Points API: OK"
        # Show configured contact points
        curl -s -u admin:miniswg123 "$GRAFANA_URL/api/v1/provisioning/contact-points" | jq '.[] | {name: .name, type: .type}' 2>/dev/null || true
    else
        warn "Grafana Contact Points API: $code"
    fi
    
    # Test notification policies
    code=$(curl -s -o /dev/null -w "%{http_code}" -u admin:miniswg123 "$GRAFANA_URL/api/v1/provisioning/policies" --max-time 5)
    if [ "$code" = "200" ]; then
        log "Grafana Notification Policies API: OK"
    else
        warn "Grafana Notification Policies API: $code"
    fi
    
    # Test templates
    code=$(curl -s -o /dev/null -w "%{http_code}" -u admin:miniswg123 "$GRAFANA_URL/api/v1/provisioning/templates" --max-time 5)
    if [ "$code" = "200" ]; then
        log "Grafana Templates API: OK"
    else
        warn "Grafana Templates API: $code"
    fi
}

test_alertmanager() {
    log "Testing Alertmanager..."
    
    # Test API
    test_endpoint "Alertmanager API" "$ALERTMANAGER_URL/api/v2/status"
    
    # Test config
    test_endpoint "Alertmanager Config" "$ALERTMANAGER_URL/api/v2/status" | head -1
    
    # Show config
    curl -s "$ALERTMANAGER_URL/api/v2/status" | jq '.config' 2>/dev/null || true
}

test_prometheus_alerts() {
    log "Testing Prometheus Alerts..."
    
    # Test rules
    test_endpoint "Prometheus Rules" "$PROMETHEUS_URL/api/v1/rules"
    
    # Test alerts
    test_endpoint "Prometheus Alerts" "$PROMETHEUS_URL/api/v1/alerts"
    
    # Show firing alerts
    curl -s "$PROMETHEUS_URL/api/v1/alerts" | jq '.data.alerts[] | select(.state=="firing") | {alertname: .labels.alertname, severity: .labels.severity, state: .state}' 2>/dev/null || true
}

test_notification() {
    local channel=$1
    
    log "Testing notification: $channel"
    
    case $channel in
        telegram)
            if [ -n "$TELEGRAM_BOT_TOKEN" ] && [ -n "$TELEGRAM_CHAT_ID" ]; then
                curl -s -X POST "https://api.telegram.org/bot$TELEGRAM_BOT_TOKEN/sendMessage" \
                    -d chat_id="$TELEGRAM_CHAT_ID" \
                    -d text="🧪 Test Mini-SWG Alerting" \
                    -d parse_mode=Markdown \
                    --max-time 10
                log "Telegram test sent"
            else
                warn "Telegram not configured (TELEGRAM_BOT_TOKEN/TELEGRAM_CHAT_ID)"
            fi
            ;;
        email)
            if [ -n "$SMTP_PASSWORD" ]; then
                # This would need alertmanager test API
                warn "Email test via Alertmanager API (manual)"
            else
                warn "Email not configured (SMTP_PASSWORD)"
            fi
            ;;
        discord)
            if [ -n "$DISCORD_CRITICAL_WEBHOOK" ]; then
                curl -s -X POST "$DISCORD_CRITICAL_WEBHOOK" \
                    -H "Content-Type: application/json" \
                    -d '{"content": "🧪 Test Mini-SWG Alerting", "username": "Mini-SWG"}' \
                    --max-time 10
                log "Discord test sent"
            else
                warn "Discord not configured"
            fi
            ;;
        *)
            warn "Unknown channel: $channel"
            ;;
    esac
}

main() {
    echo "=========================================="
    echo "Mini-SWG Alerting Test Suite"
    echo "=========================================="
    echo ""
    
    # Load env
    if [ -f ../mini-swg/.env ]; then
        export $(cat ../mini-swg/.env | grep -v '^#' | xargs)
    fi
    
    test_endpoint "Grafana" "$GRAFANA_URL/api/health"
    test_endpoint "Prometheus" "$PROMETHEUS_URL/-/healthy"
    test_endpoint "Alertmanager" "$ALERTMANAGER_URL/-/healthy"
    
    echo ""
    test_grafana_alerting
    
    echo ""
    test_alertmanager
    
    echo ""
    test_prometheus_alerts
    
    echo ""
    echo "=========================================="
    echo "Notification Channel Tests"
    echo "=========================================="
    echo "Usage: $0 [telegram|email|discord|slack|pushover|gotify|ntfy|matrix]"
    echo ""
    
    if [ $# -gt 0 ]; then
        for channel in "$@"; do
            test_notification "$channel"
        done
    fi
}

main "$@"
