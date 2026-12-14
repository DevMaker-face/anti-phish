#!/usr/bin/env bash
# =============================================================================
# Mini-SWG v1.0.0 - Quick Start (Auto-Detect)
# Detecta el SO y ejecuta el instalador correcto para usuarios no técnicos.
# 100% gratuito, autohospedado, sin vendor-lock-in.
# =============================================================================
set -euo pipefail

VERSION="1.0.0"
REPO_URL="https://github.com/DevMaker-face/anti-phish"

# Colores
RED='\033[0;31m'; GREEN='\033[0;32m'; YELLOW='\033[1;33m'; BLUE='\033[0;34m'; CYAN='\033[0;36m'; NC='\033[0m'
log()   { echo -e "${GREEN}[+]${NC} $1"; }
warn()  { echo -e "${YELLOW}[!]${NC} $1"; }
err()   { echo -e "${RED}[-]${NC} $1"; }
info()  { echo -e "${BLUE}[i]${NC} $1"; }
step()  { echo -e "${CYAN}[→]${NC} $1"; }

show_banner() {
    echo -e "${CYAN}"
    cat << 'EOF'
╔═══════════════════════════════════════════════════════════════╗
║         Mini-SWG v1.0.0 - Quick Start (Auto-Detect)          ║
║   Personal Secure Web Gateway - Zero Cost, Zero Cloud        ║
║              Instalación automática para usuarios            ║
╚═══════════════════════════════════════════════════════════════╝
EOF
    echo -e "${NC}"
}

detect_os() {
    OS=$(uname -s | tr '[:upper:]' '[:lower:]')
    case "$OS" in
        linux)   echo "linux" ;;
        darwin)  echo "macos" ;;
        *)       echo "unsupported" ;;
    esac
}

is_termux() {
    [ -d "/data/data/com.termux" ] && return 0 || return 1
}

check_prerequisites() {
    step "Verificando requisitos mínimos..."
    local missing=()

    for cmd in curl git tar; do
        if ! command -v "$cmd" &>/dev/null; then
            missing+=("$cmd")
        fi
    done

    if [[ ${#missing[@]} -gt 0 ]]; then
        err "Faltan herramientas: ${missing[*]}. Instálalas primero."
        exit 1
    fi

    if ! command -v docker &>/dev/null; then
        warn "Docker no está instalado. El instalador intentará instalarlo."
    fi

    log "Requisitos básicos OK"
}

ask_confirmation() {
    echo ""
    read -p "¿Deseas continuar con la instalación? (s/N): " -n 1 -r
    echo ""
    if [[ ! $REPLY =~ ^[SsYy]$ ]]; then
        info "Instalación cancelada por el usuario."
        exit 0
    fi
}

run_installer() {
    local os_type="$1"
    local script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
    local installer=""

    case "$os_type" in
        linux)
            if is_termux; then
                installer="$script_dir/install-termux.sh"
            else
                installer="$script_dir/install.sh"
            fi
            ;;
        macos)
            installer="$script_dir/install.sh"
            ;;
        *)
            err "Sistema operativo no soportado por este script."
            err "Usa Windows (quick-start.ps1) o consulta el README."
            exit 1
            ;;
    esac

    if [[ ! -f "$installer" ]]; then
        err "No se encontró el instalador: $installer"
        exit 1
    fi

    step "Ejecutando instalador: $(basename "$installer")"
    chmod +x "$installer"
    bash "$installer" "$@"
}

main() {
    show_banner

    # Detectar si estamos en Termux primero
    if is_termux; then
        info "Entorno detectado: Termux (Android)"
        ask_confirmation
        run_installer "linux"
        exit 0
    fi

    local os_type
    os_type=$(detect_os)

    case "$os_type" in
        linux|macos)
            info "Sistema detectado: $os_type"
            ask_confirmation
            run_installer "$os_type"
            ;;
        unsupported)
            err "Sistema operativo no soportado por quick-start.sh"
            info "Si usas Windows, ejecuta: installers\\quick-start.ps1"
            info "Si usas Android/Termux, ejecuta: bash installers/install-termux.sh"
            exit 1
            ;;
    esac
}

main "$@"
