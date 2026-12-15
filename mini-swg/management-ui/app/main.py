#!/usr/bin/env python3
"""
Mini-SWG Management UI - Professional Dashboard Backend
Aggregates data from existing Mini-SWG services (Content API, OPA, Prometheus, etc.)
"""
import asyncio
import json
import os
import sys
import subprocess
import platform
import shutil
import httpx
from contextlib import asynccontextmanager
from datetime import datetime, timedelta
from typing import Dict, List, Optional, Any

from fastapi import FastAPI, HTTPException, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import HTMLResponse, FileResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

# Service URLs (defaults work for bare-metal/no-Docker install; Docker overrides via env vars)
CONTENT_API_URL = os.getenv("CONTENT_API_URL", "http://127.0.0.1:8000")
OPA_URL = os.getenv("OPA_URL", "http://127.0.0.1:8181")
PROMETHEUS_URL = os.getenv("PROMETHEUS_URL", "http://127.0.0.1:9090")
ALERTMANAGER_URL = os.getenv("ALERTMANAGER_URL", "http://127.0.0.1:9093")
DNS_PROXY_URL = os.getenv("DNS_PROXY_URL", "http://127.0.0.1:5353")

# HTTP client
http_client: Optional[httpx.AsyncClient] = None

class ConnectionManager:
    def __init__(self):
        self.active_connections: List[WebSocket] = []

    async def connect(self, websocket: WebSocket):
        await websocket.accept()
        self.active_connections.append(websocket)

    def disconnect(self, websocket: WebSocket):
        if websocket in self.active_connections:
            self.active_connections.remove(websocket)

    async def broadcast(self, message: dict):
        for connection in self.active_connections:
            try:
                await connection.send_json(message)
            except Exception:
                pass

manager = ConnectionManager()

@asynccontextmanager
async def lifespan(app: FastAPI):
    global http_client
    http_client = httpx.AsyncClient(
        timeout=httpx.Timeout(10.0),
        limits=httpx.Limits(max_connections=50, max_keepalive_connections=10),
    )
    yield
    if http_client:
        await http_client.aclose()

app = FastAPI(
    title="Mini-SWG Management UI",
    version="1.0.0",
    description="Professional dashboard for Mini-SWG Secure Web Gateway",
    lifespan=lifespan,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# Resolve static directory (works in Docker: /app/static, and bare-metal: <repo>/mini-swg/management-ui/static)
_BASE_DIR = os.path.dirname(os.path.abspath(__file__))
_STATIC_CANDIDATES = [
    os.path.join(os.path.dirname(_BASE_DIR), "static"),  # ../static (repo layout)
    os.path.join(os.getcwd(), "static"),                   # cwd/static
    os.path.join(_BASE_DIR, "static"),                    # app/static (fallback)
]
STATIC_DIR = next((p for p in _STATIC_CANDIDATES if os.path.isdir(p)), _STATIC_CANDIDATES[0])
if os.path.isdir(STATIC_DIR):
    app.mount("/static", StaticFiles(directory=STATIC_DIR), name="static")

# =============================================================================
# MODELS
# =============================================================================

class ServiceStatus(BaseModel):
    name: str
    status: str  # healthy, degraded, down
    url: str
    response_time_ms: Optional[int] = None
    optional: bool = False

class DashboardStats(BaseModel):
    total_dns_queries: int = 0
    blocked_domains: int = 0
    threats_detected: int = 0
    active_alerts: int = 0
    services_healthy: int = 0
    services_total: int = 0

# Settings models
class APIKeys(BaseModel):
    virustotal: Optional[str] = None
    abuseipdb: Optional[str] = None
    alienvault: Optional[str] = None
    greynoise: Optional[str] = None
    ibm_xforce: Optional[str] = None
    urlhaus: Optional[str] = None
    phishtank: Optional[str] = None
    openphish: Optional[str] = None

class DNSConfig(BaseModel):
    enabled: bool = True
    listen_port: int = 5353
    upstream_dns: List[str] = ["1.1.1.1", "8.8.8.8", "9.9.9.9"]
    block_threshold: int = 70
    whitelist: List[str] = []

class TLSConfig(BaseModel):
    enabled: bool = False
    listen_port: int = 8080
    ca_cert_path: str = ""
    pinning_exceptions: List[str] = []

class Settings(BaseModel):
    api_keys: APIKeys = APIKeys()
    dns: DNSConfig = DNSConfig()
    tls: TLSConfig = TLSConfig()
    notifications: Dict[str, Any] = {}

class ThreatEvent(BaseModel):
    timestamp: str
    domain: str
    threat_type: str
    severity: str
    action: str  # blocked, warned, isolated, challenged
    source_ip: Optional[str] = None

# =============================================================================
# HELPERS
# =============================================================================

async def check_service_health(url: str, name: str, timeout: float = 3.0) -> ServiceStatus:
    """Check if a service is healthy"""
    start = datetime.utcnow()
    try:
        if not http_client:
            return ServiceStatus(name=name, status="down", url=url)
        resp = await http_client.get(f"{url}/health", timeout=timeout)
        elapsed = int((datetime.utcnow() - start).total_seconds() * 1000)
        if resp.status_code == 200:
            return ServiceStatus(name=name, status="healthy", url=url, response_time_ms=elapsed)
        else:
            return ServiceStatus(name=name, status="degraded", url=url, response_time_ms=elapsed)
    except Exception:
        return ServiceStatus(name=name, status="down", url=url)

def _repo_root() -> str:
    # app/main.py -> app -> management-ui -> mini-swg -> <root>
    return os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..', '..'))

def _install_dir() -> str:
    # default install dir used by installers
    return os.environ.get('MINISWG_HOME') or os.path.join(os.path.expanduser('~'), 'mini-swg')

def _find_optional_script() -> dict:
    candidates = []
    roots = [_install_dir(), _repo_root()]
    for r in roots:
        candidates.append(os.path.join(r, 'installers', 'install-optional.ps1'))
        candidates.append(os.path.join(r, 'installers', 'install-optional.sh'))
    found = {'ps1': None, 'sh': None}
    for p in candidates:
        if os.path.isfile(p) and p.endswith('.ps1') and not found['ps1']:
            found['ps1'] = p
        if os.path.isfile(p) and p.endswith('.sh') and not found['sh']:
            found['sh'] = p
    return found

# =============================================================================
# ROUTES - API
# =============================================================================

@app.get("/api/health")
async def health():
    return {"status": "healthy", "service": "management-ui", "mode": "bare-metal"}

@app.get("/api/services", response_model=List[ServiceStatus])
async def get_services():
    """Get status of all Mini-SWG services"""
    services = [
        ("Content API", CONTENT_API_URL, False),
        ("OPA Policy Engine", OPA_URL, True),
        ("Prometheus", PROMETHEUS_URL, True),
        ("Alertmanager", ALERTMANAGER_URL, True),
    ]
    checks = await asyncio.gather(*[check_service_health(url, name) for name, url, _ in services])
    results = []
    for st, (_, _, optional) in zip(checks, services):
        st.optional = optional
        if optional and st.status == "down":
            st.status = "not_installed"
        results.append(st)
    return results

@app.get("/api/stats", response_model=DashboardStats)
async def get_stats():
    """Get dashboard statistics"""
    services = await get_services()
    core = [s for s in services if not s.optional]
    healthy = sum(1 for s in core if s.status == "healthy")
    total = len(core)

    # Try to get real stats from Content API
    total_queries = 0
    blocked = 0
    threats = 0
    alerts = 0

    try:
        if http_client:
            # Content API metrics
            try:
                resp = await http_client.get(f"{CONTENT_API_URL}/metrics", timeout=5)
                if resp.status_code == 200:
                    metrics_text = resp.text
                    for line in metrics_text.split("\n"):
                        if "content_api_requests_total" in line and "status=\"completed\"" in line:
                            try:
                                total_queries += int(line.split()[-1])
                            except Exception:
                                pass
            except Exception:
                pass

            # Prometheus alerts
            try:
                resp = await http_client.get(f"{PROMETHEUS_URL}/api/v1/alerts", timeout=5)
                if resp.status_code == 200:
                    data = resp.json()
                    alerts = len(data.get("data", {}).get("alerts", []))
            except Exception:
                pass
    except Exception:
        pass

    return DashboardStats(
        total_dns_queries=total_queries,
        blocked_domains=blocked,
        threats_detected=threats,
        active_alerts=alerts,
        services_healthy=healthy,
        services_total=total,
    )

@app.get("/api/threats", response_model=List[ThreatEvent])
async def get_threats(limit: int = 50):
    """Get recent threat events from Loki or Prometheus"""
    threats = []
    try:
        if http_client:
            # Try Loki for recent threat logs
            try:
                query = '{service="dns-proxy"} |= "BLOCKED"'
                resp = await http_client.get(
                    f"{os.getenv('LOKI_URL', 'http://loki:3100')}/loki/api/v1/query",
                    params={"query": query, "limit": limit},
                    timeout=10,
                )
                if resp.status_code == 200:
                    data = resp.json()
                    for entry in data.get("data", {}).get("result", []):
                        for value in entry.get("values", []):
                            ts, msg = value
                            threats.append(ThreatEvent(
                                timestamp=ts,
                                domain="unknown",
                                threat_type="blocked_domain",
                                severity="high",
                                action="blocked",
                            ))
                            if len(threats) >= limit:
                                break
            except Exception:
                pass
    except Exception:
        pass

    # If no real data, return empty (frontend will show skeleton/empty state)
    return threats[:limit]

@app.post("/api/analyze")
async def analyze_url(url_data: dict):
    """Proxy analyze request to Content API"""
    try:
        if not http_client:
            raise HTTPException(status_code=503, detail="HTTP client not available")
        resp = await http_client.post(
            f"{CONTENT_API_URL}/analyze",
            json=url_data,
            timeout=30,
        )
        return resp.json()
    except Exception as e:
        raise HTTPException(status_code=502, detail=str(e))

@app.get('/api/config')
async def get_config():
    """Get current Mini-SWG configuration (sanitized)"""
    return {
        "version": "1.0.0",
        "mode": "bare-metal",
        "optional_install": _find_optional_script(),
        "services": {
            "dns_proxy": "127.0.0.1:5353",
            "content_api": "127.0.0.1:8000",
            "opa": "127.0.0.1:8181",
            "grafana": "127.0.0.1:3000",
            "prometheus": "127.0.0.1:9090",
            "alertmanager": "127.0.0.1:9093",
        },
        "features": {
            "dns_filtering": True,
            "tls_inspection": True,
            "content_analysis": True,
            "dlp_scanning": True,
            "threat_intel": True,
            "alerting": True,
        },
    }

@app.get("/api/settings", response_model=Settings)
async def get_settings():
    """Get current settings (API keys masked)"""
    settings = _load_settings()
    # Mask API keys for display
    masked = settings.model_copy(deep=True)
    for field in masked.api_keys.model_fields:
        val = getattr(masked.api_keys, field)
        if val and len(val) > 8:
            setattr(masked.api_keys, field, val[:4] + "*" * (len(val) - 8) + val[-4:])
        elif val:
            setattr(masked.api_keys, field, "***")
    return masked

@app.post("/api/settings")
async def save_settings(settings: Settings):
    """Save settings (API keys, DNS, TLS config)"""
    _save_settings(settings)
    # Apply DNS config changes if needed
    _apply_dns_config(settings.dns)
    # Apply TLS config changes if needed
    _apply_tls_config(settings.tls)
    return {"ok": True, "message": "Configuracion guardada. Algunos cambios requieren reinicio de servicios."}

@app.post('/api/optional/install/{component}')
async def install_optional(component: str):
    """Install an optional component (prometheus/alertmanager/opa) on the local machine."""
    allowed = {'prometheus', 'alertmanager', 'opa'}
    if component not in allowed:
        raise HTTPException(status_code=400, detail='Componente no soportado')

    scripts = _find_optional_script()
    install_dir = _install_dir()
    try:
        if os.name == 'nt':
            ps1 = scripts.get('ps1')
            if not ps1:
                raise HTTPException(status_code=404, detail='No se encontró install-optional.ps1. Ejecuta INSTALL-WINDOWS.bat para actualizar.')
            cmd = ['powershell', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', ps1, '-Component', component, '-InstallDir', install_dir]
        else:
            sh = scripts.get('sh')
            if not sh:
                raise HTTPException(status_code=404, detail='No se encontró install-optional.sh. Ejecuta INSTALL.sh para actualizar.')
            cmd = ['bash', sh, component]
        env = os.environ.copy()
        env['MINISWG_HOME'] = install_dir
        proc = await asyncio.create_subprocess_exec(*cmd, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.STDOUT, cwd=install_dir, env=env)
        out, _ = await asyncio.wait_for(proc.communicate(), timeout=900)
        text = (out or b'').decode('utf-8', errors='ignore')
        return {"ok": proc.returncode == 0, "component": component, "returncode": proc.returncode, "log_tail": text.splitlines()[-40:]}
    except asyncio.TimeoutError:
        raise HTTPException(status_code=504, detail='Timeout instalando componente')
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(status_code=500, detail=str(e))

# =============================================================================
# WEBSOCKET - Real-time alerts
# =============================================================================

@app.websocket("/ws/alerts")
async def websocket_alerts(websocket: WebSocket):
    await manager.connect(websocket)
    try:
        while True:
            data = await websocket.receive_text()
            # Echo back or handle client messages
            await manager.broadcast({"type": "ack", "data": data})
    except WebSocketDisconnect:
        manager.disconnect(websocket)

# =============================================================================
# FRONTEND ROUTES
# =============================================================================

@app.get("/", response_class=HTMLResponse)
async def dashboard():
    """Serve the main dashboard HTML"""
    html_path = os.path.join(STATIC_DIR, "index.html")
    if os.path.exists(html_path):
        return FileResponse(html_path, headers={"Cache-Control": "no-store, max-age=0"})
    return HTMLResponse(
        content=(
            "<h1>Mini-SWG Management UI</h1>"
            f"<p>Frontend not found. Looked for: {html_path}</p>"
            "<p>Si instalaste con una versiÃ³n vieja, borra %USERPROFILE%\\mini-swg y ejecuta INSTALL-WINDOWS.bat de nuevo.</p>"
        ),
        status_code=404, headers={"Cache-Control": "no-store, max-age=0"},
    )

def _load_settings() -> Settings:
    """Load settings from JSON file"""
    import json
    settings_file = os.path.join(_install_dir(), "settings.json")
    if os.path.exists(settings_file):
        try:
            with open(settings_file, "r") as f:
                data = json.load(f)
                return Settings(**data)
        except Exception:
            pass
    return Settings()

def _save_settings(settings: Settings):
    """Save settings to JSON file"""
    import json
    settings_file = os.path.join(_install_dir(), "settings.json")
    try:
        with open(settings_file, "w") as f:
            json.dump(settings.model_dump(), f, indent=2)
    except Exception as e:
        print(f"Error saving settings: {e}")

def _apply_dns_config(dns: DNSConfig):
    """Apply DNS configuration changes"""
    # Update DNS proxy config.yaml
    cfg_path = os.path.join(_install_dir(), "local-dns-proxy", "config.yaml")
    if os.path.exists(cfg_path):
        import yaml
        with open(cfg_path, "r") as f:
            cfg = yaml.safe_load(f) or {}
        cfg.setdefault("server", {})["listen"] = f"127.0.0.1:{dns.listen_port}"
        cfg.setdefault("server", {})["upstream"] = dns.upstream_dns
        cfg.setdefault("reputation", {})["block_threshold"] = dns.block_threshold
        cfg.setdefault("whitelist", dns.whitelist)
        with open(cfg_path, "w") as f:
            yaml.dump(cfg, f)
        print("DNS config updated")

def _apply_tls_config(tls: TLSConfig):
    """Apply TLS/mitmproxy configuration changes"""
    cfg_path = os.path.join(_install_dir(), "mini-swg", "mitmproxy", "config.yaml")
    if os.path.exists(cfg_path):
        import yaml
        with open(cfg_path, "r") as f:
            cfg = yaml.safe_load(f) or {}
        if tls.enabled:
            cfg["listen_port"] = tls.listen_port
            cfg["pinning_exceptions"] = tls.pinning_exceptions
            with open(cfg_path, "w") as f:
                yaml.dump(cfg, f)
        print("TLS config updated")

if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="0.0.0.0", port=8082)










