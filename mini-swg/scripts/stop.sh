#!/bin/bash
# Mini-SWG Stop/Cleanup Script

set -e

PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

# Colors
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

log() { echo -e "${GREEN}[+]${NC} $1"; }
warn() { echo -e "${YELLOW}[!]${NC} $1"; }

cd "$PROJECT_ROOT"

case "${1:-stop}" in
    stop)
        log "Stopping Mini-SWG stack..."
        docker-compose down
        log "Stack stopped"
        ;;
    restart)
        log "Restarting Mini-SWG stack..."
        docker-compose down
        docker-compose up -d
        log "Stack restarted"
        ;;
    clean)
        log "Cleaning Mini-SWG stack (removes volumes)..."
        read -p "This will delete all data. Continue? (y/N) " -n 1 -r
        echo
        if [[ $REPLY =~ ^[Yy]$ ]]; then
            docker-compose down -v --remove-orphans
            docker system prune -f
            log "Stack cleaned"
        else
            log "Cancelled"
        fi
        ;;
    logs)
        service="${2:-}"
        if [ -n "$service" ]; then
            docker-compose logs -f "$service"
        else
            docker-compose logs -f
        fi
        ;;
    status)
        docker-compose ps
        ;;
    *)
        echo "Usage: $0 {stop|restart|clean|logs [service]|status}"
        exit 1
        ;;
esac
