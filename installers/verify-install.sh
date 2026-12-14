#!/usr/bin/env bash
# =============================================================================
# Mini-SWG v1.0.0 - Verificación de Instalación (Sin Docker)
# Ejecutar después de la instalación para confirmar que todo funciona.
# =============================================================================
set -euo pipefail

INSTALL_DIR="${INSTALL_DIR:-$HOME/mini-swg}"
RED='\033[0;31m'; GREEN='\033[0;32m'; YELLOW='\033[1;33m'; BLUE='\033[0;34m'; NC='\033[0m'
PASS=0; FAIL=0

log()   { echo -e "${GREEN}[✓]${NC} $1"; PASS=$((PASS+1)); }
warn()  { echo -e "${YELLOW}[✗]${NC} $1"; FAIL=$((FAIL+1)); }
info()  { echo -e "${BLUE}[i]${NC} $1"; }

echo -e "${BLUE}==========================================${NC}"
echo -e "${BLUE}  Mini-SWG - Verificación de Instalación${NC}"
echo -e "${BLUE}==========================================${NC}"
echo ""

# 1. Content API
echo -n "Content API (puerto 8000)... "
if curl -s http://127.0.0.1:8000/health --max-time 5 | grep -q "healthy\|degraded" 2>/dev/null; then
    log "Responde en http://127.0.0.1:8000/health"
else
    warn "No responde. Inicia: cd $INSTALL_DIR/mini-swg/content-api && python3 app/main.py"
fi

# 2. Management UI
echo -n "Management UI (puerto 8082)... "
if curl -s http://127.0.0.1:8082/api/health --max-time 5 | grep -q "healthy" 2>/dev/null; then
    log "Responde en http://127.0.0.1:8082/api/health"
else
    warn "No responde. Inicia: cd $INSTALL_DIR/mini-swg/management-ui && python3 app/main.py"
fi

# 3. DNS Proxy
echo -n "DNS Proxy (puerto 5353)... "
if dig @127.0.0.1 -p 5353 google.com +short +time=3 2>/dev/null | grep -qE '^[0-9]+\.'; then
    log "Resuelve dominios en 127.0.0.1:5353"
else
    warn "No resuelve. Inicia: $INSTALL_DIR/bin/antiphish-dns (requiere Go compilado)"
fi

# 4. Redis (opcional)
echo -n "Redis (puerto 6379)... "
if command -v redis-cli &>/dev/null && redis-cli ping &>/dev/null; then
    log "Redis disponible en 127.0.0.1:6379"
else
    info "Redis no disponible (opcional - modo en memoria)"
fi

# 5. CA raíz
echo -n "Certificado CA raíz... "
CA_CERT="$INSTALL_DIR/mini-swg/mitmproxy/ca/mitmproxy-ca.pem"
if [[ -f "$CA_CERT" ]]; then
    log "Encontrado en $CA_CERT"
else
    warn "No encontrado. Genera con: openssl req -x509 -newkey rsa:4096 ..."
fi

# 6. Threat Sync
echo -n "Threat Sync... "
if [[ -f "$INSTALL_DIR/bin/threat-sync" ]] && pgrep -f threat-sync >/dev/null 2>&1; then
    log "Ejecutándose (PID: $(pgrep -f threat-sync))"
else
    info "No detectado (opcional - sincroniza feeds de amenazas)"
fi

# 7. Prueba de bloqueo DNS
echo -n "Prueba de bloqueo (dominio sospechoso)... "
if dig @127.0.0.1 -p 5353 test.xyz +short +time=3 2>/dev/null | grep -q "NXDOMAIN\|^$"; then
    log "Bloquea TLDs sospechosos correctamente"
else
    info "No se pudo verificar bloqueo (DNS puede no estar corriendo)"
fi

# 8. Prueba de análisis de contenido
echo -n "Análisis de contenido... "
if curl -s -X POST http://127.0.0.1:8000/analyze \
    -H "Content-Type: application/json" \
    -d '{"url":"http://example.com"}' --max-time 10 2>/dev/null | grep -q "score\|risk_level"; then
    log "API de análisis funcionando"
else
    warn "API de análisis no responde o Content API no iniciada"
fi

echo ""
echo -e "${BLUE}==========================================${NC}"
echo -e "${GREEN}Resultados: $PASS pasaron, $FAIL fallaron${NC}"
echo -e "${BLUE}==========================================${NC}"

if [[ $FAIL -gt 0 ]]; then
    echo ""
    echo -e "${YELLOW}Algunos componentes fallaron. Revisa los logs en:$NC"
    echo "  $INSTALL_DIR/logs/"
    exit 1
fi

echo ""
echo -e "${GREEN}¡Mini-SWG está funcionando correctamente!${NC}"
echo ""
echo "Acceso al panel de gestión: http://127.0.0.1:8082"
echo "Acceso a Grafana: http://127.0.0.1:3000 (si se instaló por separado)"
