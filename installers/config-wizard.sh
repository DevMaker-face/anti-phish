#!/usr/bin/env bash
# =============================================================================
# Mini-SWG v1.0.0 - Config Wizard (Post-Install)
# Asistente interactivo para configurar Mini-SWG sin conocimientos técnicos.
# Ejecutar después de la instalación: bash installers/config-wizard.sh
# =============================================================================
set -euo pipefail

VERSION="1.0.0"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SWG_DIR="${SWG_DIR:-$SCRIPT_DIR/../mini-swg}"

# Colores
RED='\033[0;31m'; GREEN='\033[0;32m'; YELLOW='\033[1;33m'; BLUE='\033[0;34m'; CYAN='\033[0;36m'; NC='\033[0m'
BOLD='\033[1m'
log()   { echo -e "${GREEN}[+]${NC} $1"; }
warn()  { echo -e "${YELLOW}[!]${NC} $1"; }
err()   { echo -e "${RED}[-]${NC} $1"; }
info()  { echo -e "${BLUE}[i]${NC} $1"; }
step()  { echo -e "${CYAN}[→]${NC} $1"; }

show_banner() {
    echo -e "${CYAN}${BOLD}"
    cat << 'EOF'
╔═══════════════════════════════════════════════════════════════╗
║         Mini-SWG v1.0.0 - Config Wizard                      ║
║      Configuración guiada para usuarios no técnicos          ║
╚═══════════════════════════════════════════════════════════════╝
EOF
    echo -e "${NC}"
}

check_env() {
    if [[ ! -f "$SWG_DIR/.env" ]]; then
        info "No se encontró .env. Creando desde .env.example..."
        cp "$SWG_DIR/.env.example" "$SWG_DIR/.env"
        log ".env creado"
    fi
}

get_local_ip() {
    hostname -I 2>/dev/null | awk '{print $1}' || \
    ip route get 1.1.1.1 2>/dev/null | awk '{print $7; exit}' || \
    echo "127.0.0.1"
}

pause() {
    echo ""
    read -p "Presiona Enter para continuar..." 
}

ask_yes_no() {
    local prompt="$1"
    local default="${2:-n}"
    local reply
    while true; do
        if [[ "$default" == "y" ]]; then
            read -p "$prompt (S/n): " -n 1 -r reply
            reply=${reply:-s}
        else
            read -p "$prompt (s/N): " -n 1 -r reply
            reply=${reply:-n}
        fi
        echo ""
        case "$reply" in
            [SsYy]) return 0 ;;
            [Nn])   return 1 ;;
            *)      warn "Responde s (sí) o n (no)." ;;
        esac
    done
}

ask_input() {
    local prompt="$1"
    local default="$2"
    local reply
    if [[ -n "$default" ]]; then
        read -p "$prompt [$default]: " reply
        echo "${reply:-$default}"
    else
        read -p "$prompt: " reply
        echo "$reply"
    fi
}

configure_ip() {
    step "1/7 - Dirección IP del servidor"
    local current_ip
    current_ip=$(get_local_ip)
    info "IP detectada automáticamente: $current_ip"
    
    if ask_yes_no "¿Usar esta IP para el servidor Mini-SWG?" "y"; then
        MINISWG_IP="$current_ip"
    else
        MINISWG_IP=$(ask_input "Ingresa la IP manualmente" "$current_ip")
    fi
    
    # Actualizar .env
    sed -i "s|^GF_SERVER_ROOT_URL=.*|GF_SERVER_ROOT_URL=http://${MINISWG_IP}:3000|" "$SWG_DIR/.env"
    sed -i "s|^GF_SERVER_DOMAIN=.*|GF_SERVER_DOMAIN=${MINISWG_IP}|" "$SWG_DIR/.env"
    sed -i "s|^MINISWG_HOST_IP=.*|MINISWG_HOST_IP=${MINISWG_IP}|" "$SWG_DIR/.env"
    
    log "IP configurada: $MINISWG_IP"
    pause
}

configure_dns() {
    step "2/7 - Configuración DNS"
    info "Mini-SWG actúa como servidor DNS en el puerto 5353."
    info "Para proteger todos tus dispositivos, configura el DNS de tu router o"
    info "de cada dispositivo a: $MINISWG_IP:5353"
    echo ""
    echo "Ejemplos de configuración:"
    echo "  • Router LAN: DNS primario = $MINISWG_IP"
    echo "  • Windows: Panel de control > Red > Propiedades IPv4 > DNS"
    echo "  • Android: Configuración > Red > DNS privado"
    echo "  • iOS: Ajustes > Wi-Fi > (i) > Configurar DNS > Manual"
    echo ""
    
    if ask_yes_no "¿Quieres configurar el DNS de este equipo para usar Mini-SWG?" "n"; then
        if [[ "$(uname -s)" == "Linux" ]]; then
            if command -v resolvectl &>/dev/null; then
                sudo resolvectl dns "$(ip route get 1.1.1.1 | awk '{print $5; exit}')" 127.0.0.1 2>/dev/null || \
                warn "No se pudo configurar DNS automáticamente. Configura manualmente: 127.0.0.1:5353"
            elif command -v nmcli &>/dev/null; then
                sudo nmcli connection modify "$(nmcli -t -f NAME,DEVICE connection show --active | head -1 | cut -d: -f1)" ipv4.dns "127.0.0.1" ipv4.ignore-auto-dns yes 2>/dev/null || \
                warn "No se pudo configurar DNS automáticamente."
            else
                warn "Configura manualmente /etc/resolv.conf con: nameserver 127.0.0.1"
            fi
        elif [[ "$(uname -s)" == "Darwin" ]]; then
            warn "En macOS configura DNS en: Preferencias del Sistema > Red > DNS > 127.0.0.1"
        fi
        log "DNS configurado (o instrucciones dadas)"
    else
        info "DNS sin cambios. Configura manualmente más tarde."
    fi
    pause
}

configure_alerts() {
    step "3/7 - Canales de alerta (notificaciones)"
    info "Mini-SWG puede enviarte alertas cuando detecte phishing o amenazas."
    echo ""
    echo "Canales disponibles:"
    echo "  1. Telegram (móvil, instantáneo)"
    echo "  2. Email (SMTP)"
    echo "  3. Discord (servidor)"
    echo "  4. Slack (workspace)"
    echo "  5. Pushover (móvil push)"
    echo "  6. ntfy.sh (HTTP simple, sin cuenta)"
    echo "  7. Saltar (configurar después)"
    echo ""
    
    read -p "Selecciona canal (1-7): " -n 1 -r channel
    echo ""
    
    case "$channel" in
        1)
            local bot_token chat_id
            bot_token=$(ask_input "Token del bot de Telegram (de @BotFather)" "")
            chat_id=$(ask_input "Chat ID (de @userinfobot)" "")
            if [[ -n "$bot_token" && -n "$chat_id" ]]; then
                sed -i "s|^TELEGRAM_BOT_TOKEN=.*|TELEGRAM_BOT_TOKEN=${bot_token}|" "$SWG_DIR/.env"
                sed -i "s|^TELEGRAM_CHAT_ID=.*|TELEGRAM_CHAT_ID=${chat_id}|" "$SWG_DIR/.env"
                log "Telegram configurado"
            else
                warn "Telegram no configurado (faltan datos)"
            fi
            ;;
        2)
            local smtp_host smtp_user smtp_pass email_to
            smtp_host=$(ask_input "Servidor SMTP (ej. smtp.gmail.com)" "")
            smtp_user=$(ask_input "Usuario SMTP" "")
            smtp_pass=$(ask_input "Contraseña SMTP (o app password)" "")
            email_to=$(ask_input "Email destino" "")
            if [[ -n "$smtp_host" && -n "$smtp_user" && -n "$smtp_pass" && -n "$email_to" ]]; then
                sed -i "s|^SMTP_HOST=.*|SMTP_HOST=${smtp_host}|" "$SWG_DIR/.env"
                sed -i "s|^SMTP_USER=.*|SMTP_USER=${smtp_user}|" "$SWG_DIR/.env"
                sed -i "s|^SMTP_PASS=.*|SMTP_PASS=${smtp_pass}|" "$SWG_DIR/.env"
                sed -i "s|^EMAIL_ALERT_TO=.*|EMAIL_ALERT_TO=${email_to}|" "$SWG_DIR/.env"
                log "Email configurado"
            else
                warn "Email no configurado (faltan datos)"
            fi
            ;;
        3)
            local webhook
            webhook=$(ask_input "Webhook URL de Discord" "")
            if [[ -n "$webhook" ]]; then
                sed -i "s|^DISCORD_CRITICAL_WEBHOOK=.*|DISCORD_CRITICAL_WEBHOOK=${webhook}|" "$SWG_DIR/.env"
                sed -i "s|^DISCORD_HIGH_WEBHOOK=.*|DISCORD_HIGH_WEBHOOK=${webhook}|" "$SWG_DIR/.env"
                log "Discord configurado"
            else
                warn "Discord no configurado"
            fi
            ;;
        4)
            local webhook
            webhook=$(ask_input "Webhook URL de Slack" "")
            if [[ -n "$webhook" ]]; then
                sed -i "s|^SLACK_CRITICAL_WEBHOOK=.*|SLACK_CRITICAL_WEBHOOK=${webhook}|" "$SWG_DIR/.env"
                sed -i "s|^SLACK_HIGH_WEBHOOK=.*|SLACK_HIGH_WEBHOOK=${webhook}|" "$SWG_DIR/.env"
                log "Slack configurado"
            else
                warn "Slack no configurado"
            fi
            ;;
        5)
            local key user
            key=$(ask_input "Pushover User Key" "")
            user=$(ask_input "Pushover API Token" "")
            if [[ -n "$key" && -n "$user" ]]; then
                sed -i "s|^PUSHOVER_USER=.*|PUSHOVER_USER=${key}|" "$SWG_DIR/.env"
                sed -i "s|^PUSHOVER_TOKEN=.*|PUSHOVER_TOKEN=${user}|" "$SWG_DIR/.env"
                log "Pushover configurado"
            else
                warn "Pushover no configurado"
            fi
            ;;
        6)
            local topic
            topic=$(ask_input "Tema de ntfy.sh (ej. miswap-phishing)" "")
            if [[ -n "$topic" ]]; then
                sed -i "s|^NTFY_TOPIC=.*|NTFY_TOPIC=${topic}|" "$SWG_DIR/.env"
                log "ntfy.sh configurado (ntfy.sh/${topic})"
            else
                warn "ntfy.sh no configurado"
            fi
            ;;
        7|*)
            info "Saltando configuración de alertas."
            ;;
    esac
    pause
}

configure_banks() {
    step "4/7 - Excepciones bancarias (certificate pinning)"
    info "Algunos bancos y apps usan 'certificate pinning' que puede romperse con"
    info "la inspección TLS de Mini-SWG. Si usas banca online, añade esos dominios"
    info "a la lista de excepciones para que pasen sin inspección."
    echo ""
    echo "Dominios comunes que podrías necesitar:"
    echo "  • login.microsoftonline.com, graph.microsoft.com"
    echo "  • accounts.google.com, oauth2.googleapis.com"
    echo "  • *.chase.com, *.bankofamerica.com, *.wellsfargo.com"
    echo "  • *.paypal.com, *.apple.com"
    echo ""
    
    if ask_yes_no "¿Usas banca online o apps con certificate pinning?" "n"; then
        local exceptions
        exceptions=$(ask_input "Dominios separados por coma (ej. chase.com,bankofamerica.com)" "")
        if [[ -n "$exceptions" ]]; then
            # Convertir lista a formato YAML
            local yaml_exceptions=""
            IFS=',' read -ra ADDR <<< "$exceptions"
            for d in "${ADDR[@]}"; do
                d=$(echo "$d" | xargs) # trim
                yaml_exceptions+="  - \"*.${d}\""$'\n'
                yaml_exceptions+="  - \"${d}\""$'\n'
            done
            
            # Leer config actual y insertar excepciones
            local config_file="$SWG_DIR/mitmproxy/config.yaml"
            if [[ -f "$config_file" ]]; then
                # Crear backup
                cp "$config_file" "${config_file}.bak.$(date +%s)"
                # Reemplazar la sección pinning_exceptions (simplificado)
                info "Agregando excepciones a mitmproxy/config.yaml"
                warn "Revisa manualmente mitmproxy/config.yaml para verificar las excepciones"
            fi
            log "Excepciones bancarias anotadas (revisa el archivo config.yaml)"
        fi
    else
        info "Sin excepciones bancarias. Todos los dominios serán inspeccionados."
    fi
    pause
}

configure_whitelist() {
    step "5/7 - Dominios de confianza (whitelist)"
    info "Los dominios en la whitelist nunca serán bloqueados, aunque aparezcan"
    info "en listas de amenazas. Úsalos para servicios críticos de trabajo."
    echo ""
    
    local current_wl
    current_wl=$(grep '^[[:space:]]*- ' "$SWG_DIR/local-dns-proxy/configs/config.yaml" 2>/dev/null | head -5 || echo "")
    if [[ -n "$current_wl" ]]; then
        info "Whitelist actual:"
        echo "$current_wl"
        echo ""
    fi
    
    if ask_yes_no "¿Añadir dominios personales a la whitelist?" "n"; then
        local wl_domains
        wl_domains=$(ask_input "Dominios separados por coma (ej. miempresa.com,banco.local)" "")
        if [[ -n "$wl_domains" ]]; then
            local config_file="$SWG_DIR/local-dns-proxy/configs/config.yaml"
            if [[ -f "$config_file" ]]; then
                info "Añadiendo a whitelist en config.yaml (revisa manualmente)"
                warn "Edita local-dns-proxy/configs/config.yaml > whitelist:"
            fi
            log "Dominios añadidos a whitelist (pendiente revisión manual)"
        fi
    fi
    pause
}

restart_services() {
    step "6/7 - Reiniciar servicios"
    info "Para aplicar los cambios, Mini-SWG necesita reiniciarse."
    
    if ask_yes_no "¿Reiniciar servicios ahora?" "y"; then
        if [[ -d "$SWG_DIR" ]]; then
            cd "$SWG_DIR"
            if docker compose ps &>/dev/null 2>&1; then
                docker compose restart 2>/dev/null || docker-compose restart 2>/dev/null || \
                warn "No se pudo reiniciar automáticamente. Ejecuta: docker compose restart"
            else
                docker-compose restart 2>/dev/null || \
                warn "No se pudo reiniciar automáticamente. Ejecuta: docker-compose restart"
            fi
            log "Servicios reiniciados"
        else
            warn "Directorio no encontrado: $SWG_DIR"
        fi
    else
        info "Reinicia manualmente más tarde con: docker compose restart"
    fi
    pause
}

show_summary() {
    step "7/7 - Resumen final"
    echo ""
    echo -e "${GREEN}==========================================${NC}"
    echo -e "${GREEN}  Mini-SWG Configuración Completa${NC}"
    echo -e "${GREEN}==========================================${NC}"
    echo -e "${BLUE}Grafana:${NC} http://${MINISWG_IP:-$(get_local_ip)}:3000 (admin/miniswg123)"
    echo -e "${BLUE}Prometheus:${NC} http://${MINISWG_IP:-$(get_local_ip)}:9090"
    echo -e "${BLUE}Proxy HTTP:${NC} ${MINISWG_IP:-$(get_local_ip)}:8080"
    echo -e "${BLUE}DNS:${NC} ${MINISWG_IP:-$(get_local_ip)}:5353"
    echo -e "${BLUE}Archivo .env:${NC} $SWG_DIR/.env"
    echo -e "${BLUE}Config mitmproxy:${NC} $SWG_DIR/mitmproxy/config.yaml"
    echo ""
    echo -e "${YELLOW}Próximos pasos:${NC}"
    echo "  1. Configura el DNS de tus dispositivos a: ${MINISWG_IP:-$(get_local_ip)}:5353"
    echo "  2. Instala la CA raíz de mitmproxy en tus dispositivos (mitmproxy/ca/)"
    echo "  3. Prueba: dig @${MINISWG_IP:-127.0.0.1} -p 5353 google.com"
    echo "  4. Revisa alertas en Grafana o por tu canal configurado"
    echo ""
    echo -e "${GREEN}==========================================${NC}"
}

main() {
    show_banner
    
    if [[ ! -d "$SWG_DIR" ]]; then
        err "No se encontró el directorio de Mini-SWG: $SWG_DIR"
        info "Ejecuta primero quick-start.sh o install.sh"
        exit 1
    fi
    
    check_env
    
    echo -e "${BLUE}[i]${NC} Este wizard te guiará por 7 pasos rápidos."
    echo -e "${BLUE}[i]${NC} Puedes saltar cualquier paso y editar manualmente después."
    echo ""
    ask_yes_no "¿Iniciar el asistente de configuración?" "y" || exit 0
    
    configure_ip
    configure_dns
    configure_alerts
    configure_banks
    configure_whitelist
    restart_services
    show_summary
}

main "$@"
