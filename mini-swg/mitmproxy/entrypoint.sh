#!/bin/bash
# mitmproxy entrypoint - generates CA cert if needed and starts proxy

set -e

CA_DIR="/home/mitmproxy/.mitmproxy"
CA_CERT="$CA_DIR/mitmproxy-ca.pem"
CA_KEY="$CA_DIR/mitmproxy-ca-key.pem"

# Generate CA if not exists
if [ ! -f "$CA_CERT" ] || [ ! -f "$CA_KEY" ]; then
    echo "Generating mitmproxy CA certificate..."
    mitmproxy --quiet --set confdir="$CA_DIR" --set "ssl_insecure=false" &
    MITMPROXY_PID=$!
    sleep 3
    kill $MITMPROXY_PID 2>/dev/null || true
    wait $MITMPROXY_PID 2>/dev/null || true
    
    # The CA is generated at ~/.mitmproxy/mitmproxy-ca.pem
    if [ -f "$CA_CERT" ]; then
        echo "CA certificate generated successfully"
        # Also create P12 for Windows import
        openssl pkcs12 -export \
            -in "$CA_CERT" \
            -inkey "$CA_KEY" \
            -out "$CA_DIR/mitmproxy-ca.p12" \
            -passout pass: \
            -name "Mini-SWG Root CA" 2>/dev/null || true
    fi
fi

# Print CA info for trust installation
if [ -f "$CA_CERT" ]; then
    echo "=========================================="
    echo "MITMPROXY CA CERTIFICATE (for trust store)"
    echo "=========================================="
    openssl x509 -in "$CA_CERT" -text -noout | head -20
    echo "=========================================="
    echo "Install this CA in your system/browser trust store"
    echo "File: $CA_CERT"
    echo "P12:  $CA_DIR/mitmproxy-ca.p12 (no password)"
    echo "=========================================="
fi

# Start mitmproxy with config
exec mitmweb \
    --set confdir="$CA_DIR" \
    --mode regular \
    --listen-port 8080 \
    --web-port 8081 \
    --web-host 0.0.0.0 \
    --scripts /scripts/tls_inspector.py \
    --scripts /scripts/content_filter.py \
    --scripts /scripts/dlp_scanner.py \
    --scripts /scripts/opa_enforcer.py
