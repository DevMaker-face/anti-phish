/**
 * Mini-SWG Management UI - Frontend Application
 */

const API_BASE = '';
let ws = null;
let refreshInterval = null;

// Initialize
document.addEventListener('DOMContentLoaded', () => {
  initNavigation();
  initTheme();
  initMobileMenu();
  loadDashboardData();
  startAutoRefresh();
  initAlertTestForm();
  connectWebSocket();
});

// =============================================================================
// Navigation
// =============================================================================

function initNavigation() {
  const navItems = document.querySelectorAll('.nav-item');
  
  navItems.forEach(item => {
    item.addEventListener('click', (e) => {
      e.preventDefault();
      
      // Remove active from all
      navItems.forEach(n => n.classList.remove('active'));
      // Add active to clicked
      item.classList.add('active');
      
      // Get page from data attribute
      const page = item.getAttribute('data-page');
      switchPage(page);
    });
  });
}

function switchPage(page) {
  // Hide all pages
  document.querySelectorAll('.page').forEach(p => {
    p.classList.remove('active');
    p.classList.add('hidden');
  });
  
  // Show selected page
  const target = document.getElementById(`page-${page}`);
  if (target) {
    target.classList.remove('hidden');
    target.classList.add('active');
  }
  
  // Load data based on page
  if (page === 'dashboard') {
    loadDashboardData();
  } else if (page === 'config') {
    loadSettings();
  } else if (page === 'threats') {
    loadThreats();
  } else if (page === 'services') {
    loadServices();
  } else if (page === 'alerts') {
    loadAlerts();
  }
}

// =============================================================================
// Theme
// =============================================================================

function initTheme() {
  const btn = document.getElementById('btn-dark-mode');
  const saved = localStorage.getItem('mini-swg-theme');
  
  if (saved === 'dark') {
    document.body.classList.add('dark');
    btn.innerHTML = '<i class="fas fa-sun"></i>';
  }
  
  btn.addEventListener('click', () => {
    const isDark = document.body.classList.toggle('dark');
    localStorage.setItem('mini-swg-theme', isDark ? 'dark' : 'light');
    btn.innerHTML = isDark ? '<i class="fas fa-sun"></i>' : '<i class="fas fa-moon"></i>';
  });
}

// =============================================================================
// Mobile Menu
// =============================================================================

function initMobileMenu() {
  const btn = document.getElementById('btn-menu');
  const sidebar = document.querySelector('.sidebar');
  
  btn.addEventListener('click', () => {
    sidebar.classList.toggle('collapsed');
  });
}

// =============================================================================
// Data Loading
// =============================================================================

async function loadDashboardData() {
  try {
    const [servicesRes, statsRes] = await Promise.all([
      fetch(`${API_BASE}/api/services`),
      fetch(`${API_BASE}/api/stats`),
    ]);
    
    const services = await servicesRes.json();
    const stats = await statsRes.json();
    
    renderStats(stats);
    renderServices(services);
    loadRecentActivity();
  } catch (e) {
    console.error('Error loading dashboard:', e);
  }
}

function renderStats(stats) {
  document.getElementById('stat-dns-queries').textContent = formatNumber(stats.total_dns_queries);
  document.getElementById('stat-blocked').textContent = formatNumber(stats.blocked_domains);
  document.getElementById('stat-threats').textContent = formatNumber(stats.threats_detected);
  document.getElementById('stat-alerts').textContent = formatNumber(stats.active_alerts);
  document.getElementById('stat-healthy').textContent = `${stats.services_healthy}/${stats.services_total}`;
}

function renderServices(services) {
  const tbody = document.getElementById('services-table-body');
  tbody.innerHTML = '';

  const portMap = {
    'Content API': '8000',
    'OPA Policy Engine': '8181',
    'Prometheus': '9090',
    'Alertmanager': '9093',
  };

  services.forEach(svc => {
    const tr = document.createElement('tr');
    const status = svc.status || 'down';
    const label = status === 'not_installed' ? 'no instalado (opcional)' : status;
    const badgeClass = 'badge-' + status;
    const port = portMap[svc.name] || '-';

    tr.innerHTML = `
      <td>${svc.name}</td>
      <td><span class="badge ${badgeClass}">${label}</span></td>
      <td>${port}</td>
      <td>${svc.response_time_ms ? svc.response_time_ms + 'ms' : '-'}</td>
    `;
    tbody.appendChild(tr);
  });
}

async function loadThreats() {
  try {
    const res = await fetch(`${API_BASE}/api/threats?limit=50`);
    const threats = await res.json();
    renderThreats(threats);
  } catch (e) {
    console.error('Error loading threats:', e);
  }
}

function renderThreats(threats) {
  const tbody = document.getElementById('threats-table-body');
  tbody.innerHTML = '';
  
  if (threats.length === 0) {
    tbody.innerHTML = `
      <tr>
        <td colspan="6" style="text-align: center; padding: 40px; color: var(--text-muted);">
          No hay amenazas registradas recientemente
        </td>
      </tr>
    `;
    return;
  }
  
  threats.forEach(t => {
    const tr = document.createElement('tr');
    const date = new Date(t.timestamp).toLocaleString();
    
    tr.innerHTML = `
      <td>${date}</td>
      <td><code>${t.domain}</code></td>
      <td>${t.threat_type}</td>
      <td><span class="badge badge-${t.severity}">${t.severity}</span></td>
      <td>${t.action}</td>
      <td>${t.source_ip || '-'}</td>
    `;
    tbody.appendChild(tr);
  });
}

async function loadServices() {
  try {
    const res = await fetch(`${API_BASE}/api/services`);
    const services = await res.json();
    renderServicesGrid(services);
    renderOptionalInstallers(services);
  } catch (e) {
    console.error('Error loading services:', e);
  }
}

async function installOptional(component) {
  const btn = document.getElementById('btn-install-' + component);
  const status = document.getElementById('optional-status');
  if (btn) { btn.disabled = true; btn.textContent = 'Instalando...'; }
  if (status) status.textContent = 'Instalando ' + component + '... (puede tardar unos minutos)';
  try {
    const res = await fetch(`${API_BASE}/api/optional/install/${component}`, { method: 'POST' });
    const data = await res.json();
    if (status) status.textContent = data.ok ? (component + ' instalado. Actualizando estado...') : ('Error instalando ' + component + ': ' + (data.detail || 'ver logs'));
    await loadServices();
  } catch (e) {
    if (status) status.textContent = 'Error: ' + e.message;
  } finally {
    if (btn) { btn.disabled = false; btn.textContent = 'Instalar'; }
  }
}

function renderOptionalInstallers(services) {
  let box = document.getElementById('optional-installers');
  if (!box) {
    const grid = document.getElementById('services-grid');
    if (!grid || !grid.parentElement) return;
    box = document.createElement('div');
    box.id = 'optional-installers';
    box.className = 'card';
    box.style.padding = '16px';
    box.style.marginBottom = '16px';
    grid.parentElement.insertBefore(box, grid);
  }
  const map = {'OPA Policy Engine':'opa','Prometheus':'prometheus','Alertmanager':'alertmanager'};
  const missing = services.filter(s => s.status === 'not_installed' && map[s.name]);
  if (missing.length === 0) {
    box.innerHTML = '<div style="font-weight:600;margin-bottom:6px;">Componentes opcionales</div><div style="color:var(--text-muted);font-size:13px;">Todos los componentes opcionales disponibles están instalados.</div><div id="optional-status" style="margin-top:8px;font-size:12px;color:var(--text-muted);"></div>';
    return;
  }
  const rows = missing.map(s => {
    const c = map[s.name];
    return `<div style="display:flex;justify-content:space-between;align-items:center;padding:8px 0;border-bottom:1px solid var(--border-color,#eee);">
      <div><div style="font-weight:600;">${s.name}</div><div style="font-size:12px;color:var(--text-muted);">Opcional (modo avanzado). Se descarga e inicia localmente.</div></div>
      <button id="btn-install-${c}" class="btn btn-primary" onclick="installOptional('${c}')">Instalar</button>
    </div>`;
  }).join('');
  box.innerHTML = `<div style="font-weight:600;margin-bottom:6px;">Componentes opcionales</div>
  <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px;">Puedes instalarlos con 1 clic (sin Docker). Se descargan binarios oficiales y se ejecutan en tu PC.</div>
  ${rows}
  <div id="optional-status" style="margin-top:8px;font-size:12px;color:var(--text-muted);"></div>`;
}

function renderServicesGrid(services) {
  const grid = document.getElementById('services-grid');
  grid.innerHTML = '';
  
  const descriptions = {
    'Content API': 'AnÃ¡lisis de contenido web y detecciÃ³n de phishing',
    'OPA Policy Engine': 'Motor de polÃ­ticas para decisiones de acceso',
    'Prometheus': 'RecolecciÃ³n y almacenamiento de mÃ©tricas',
    'Alertmanager': 'GestiÃ³n de alertas y notificaciones',
    'DNS Proxy': 'Filtrado de DNS y blocklists',
    'mitmproxy': 'InspecciÃ³n de trÃ¡fico TLS/HTTPS',
    'Loki': 'Almacenamiento de logs',
    'Grafana': 'Dashboards y visualizaciÃ³n',
  };
  
  services.forEach(svc => {
    const card = document.createElement('div');
    card.className = 'card';
    card.style.padding = '20px';
    
    const status = svc.status || 'down';
    const label = status === 'not_installed' ? 'no instalado (opcional)' : status;
    const statusClass = 'badge-' + status;
    
    card.innerHTML = `
      <div style="display: flex; justify-content: space-between; align-items: start; margin-bottom: 12px;">
        <div>
          <div style="font-weight: 600; font-size: 15px;">${svc.name}</div>
          <div style="font-size: 12px; color: var(--text-muted);">${descriptions[svc.name] || 'Servicio Mini-SWG'}</div>
        </div>
        <span class="badge ${statusClass}">${label}</span>
      </div>
      <div style="margin-top: 16px;">
        <div style="font-size: 12px; color: var(--text-muted); margin-bottom: 4px;">URL</div>
        <div style="font-size: 12px; font-family: monospace; color: var(--primary); word-break: break-all;">${svc.url}</div>
      </div>
      ${svc.response_time_ms ? `
        <div style="margin-top: 8px; font-size: 12px; color: var(--text-secondary);">
          Respuesta: ${svc.response_time_ms}ms
        </div>
      ` : ''}
    `;
    grid.appendChild(card);
  });
}

async function loadRecentActivity() {
  try {
    const res = await fetch(`${API_BASE}/api/threats?limit=5`);
    const threats = await res.json();
    const list = document.getElementById('activity-list');
    list.innerHTML = '';
    
    if (threats.length === 0) {
      list.innerHTML = '<div style="text-align: center; color: var(--text-muted); padding: 20px;">Sin actividad reciente</div>';
      return;
    }
    
    threats.forEach(t => {
      const item = document.createElement('div');
      item.className = 'activity-item';
      const actionClass = t.action === 'blocked' ? 'blocked' : t.action === 'warned' ? 'warned' : 'isolated';
      
      item.innerHTML = `
        <div class="activity-icon ${actionClass}">
          <i class="fas ${t.action === 'blocked' ? 'fa-ban' : t.action === 'warned' ? 'fa-exclamation' : 'fa-shield-alt'}"></i>
        </div>
        <div class="activity-content">
          <div class="activity-title">${t.domain} - ${t.action}</div>
          <div class="activity-time">${new Date(t.timestamp).toLocaleTimeString()}</div>
        </div>
      `;
      list.appendChild(item);
    });
  } catch (e) {
    console.error('Error loading activity:', e);
  }
}

async function loadAlerts() {
  try {
    const res = await fetch(`${API_BASE}/api/config`);
    const config = await res.json();
    renderAlertChannels(config);
  } catch (e) {
    console.error('Error loading alerts:', e);
  }
}

function renderAlertChannels(config) {
  const container = document.querySelector('.channels-list');
  if (!container) return;
  
  const channels = [
    { name: 'Telegram', enabled: false },
    { name: 'Email', enabled: false },
    { name: 'Discord', enabled: false },
    { name: 'ntfy.sh', enabled: false },
  ];
  
  container.innerHTML = channels.map(ch => `
    <div class="channel-item">
      <span class="channel-name">${ch.name}</span>
      <span class="channel-status ${ch.enabled ? 'enabled' : 'disabled'}">${ch.enabled ? 'Activo' : 'Inactivo'}</span>
    </div>
  `).join('');
}

// =============================================================================
// Auto Refresh
// =============================================================================

function startAutoRefresh() {
  refreshInterval = setInterval(() => {
    const activePage = document.querySelector('.nav-item.active').getAttribute('data-page');
    if (activePage === 'dashboard') {
      loadDashboardData();
    }
  }, 10000);
}

// =============================================================================
// WebSocket
// =============================================================================

function connectWebSocket() {
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  const wsUrl = `${protocol}//${window.location.host}/ws/alerts`;
  
  try {
    ws = new WebSocket(wsUrl);
    ws.onopen = () => console.log('WebSocket connected');
    ws.onmessage = (event) => {
      const data = JSON.parse(event.data);
      if (data.type === 'alert') {
        showToast('Nueva alerta', data.message || 'Evento de seguridad detectado', 'warning');
      }
    };
    ws.onclose = () => {
      // Reconnect after 5 seconds
      setTimeout(connectWebSocket, 5000);
    };
  } catch (e) {
    console.error('WebSocket error:', e);
  }
}

// =============================================================================
// Alert Test Form
// =============================================================================

function initAlertTestForm() {
  const form = document.getElementById('alert-test-form');
  if (!form) return;
  
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const channel = document.getElementById('alert-channel').value;
    const btn = form.querySelector('button[type="submit"]');
    const originalText = btn.textContent;
    
    btn.textContent = 'Enviando...';
    btn.disabled = true;
    
    try {
      // Simulate sending test alert
      await new Promise(r => setTimeout(r, 1000));
      showToast('Prueba enviada', `Alerta de prueba enviada vÃ­a ${channel}`, 'success');
    } catch (err) {
      showToast('Error', 'No se pudo enviar la alerta de prueba', 'error');
    } finally {
      btn.textContent = originalText;
      btn.disabled = false;
    }
  });
}

// =============================================================================
// Utilities
// =============================================================================

function formatNumber(n) {
  return n.toString().replace(/\B(?=(\d{3})+(?!\d))/g, '.');
}

function showToast(title, message, type = 'info') {
  // Remove existing toasts
  document.querySelectorAll('.toast').forEach(t => t.remove());
  
  const toast = document.createElement('div');
  toast.className = `toast toast-${type}`;
  toast.style.cssText = `
    position: fixed;
    top: 20px;
    right: 20px;
    padding: 16px 24px;
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: var(--radius);
    box-shadow: var(--shadow-lg);
    z-index: 1000;
    display: flex;
    align-items: center;
    gap: 12px;
    min-width: 300px;
    animation: slideIn 0.3s ease;
  `;
  
  const colorMap = {
    success: 'var(--success)',
    error: 'var(--danger)',
    warning: 'var(--warning)',
    info: 'var(--info)',
  };
  
  toast.innerHTML = `
    <i class="fas ${type === 'success' ? 'fa-check-circle' : type === 'error' ? 'fa-exclamation-circle' : type === 'warning' ? 'fa-exclamation-triangle' : 'fa-info-circle'}" style="color: ${colorMap[type]}"></i>
    <div>
      <div style="font-weight: 600; font-size: 14px;">${title}</div>
      <div style="font-size: 12px; color: var(--text-secondary);">${message}</div>
    </div>
    <button onclick="this.parentElement.remove()" style="background: none; border: none; color: var(--text-muted); cursor: pointer; margin-left: auto;">
      <i class="fas fa-times"></i>
    </button>
  `;
  
  document.body.appendChild(toast);
  
  setTimeout(() => {
    toast.style.animation = 'slideOut 0.3s ease forwards';
    setTimeout(() => toast.remove(), 300);
  }, 4000);
}

// Add slide animations


// =============================================================================
// SETTINGS / CONFIG PAGE
// =============================================================================

let currentSettings = null;

async function loadSettings() {
  try {
    const res = await fetch(`${API_BASE}/api/settings`);
    if (!res.ok) throw new Error('Failed to load settings');
    currentSettings = await res.json();
    populateSettingsForm(currentSettings);
    initTabSwitching();
  } catch (e) {
    console.error('Error loading settings:', e);
    showStatus("dns-status", "Error cargando configuración: " + e.message, "error");
  }
}

function populateSettingsForm(settings) {
  // DNS Config
  if (settings.dns) {
    const dnsEnabled = document.getElementById("dns-enabled");
    if (dnsEnabled) dnsEnabled.checked = settings.dns.enabled !== false;
    
    const dnsPort = document.getElementById("dns-port");
    if (dnsPort && settings.dns.listen_port) dnsPort.value = settings.dns.listen_port;
    
    const dnsUpstream = document.getElementById("dns-upstream");
    if (dnsUpstream && settings.dns.upstream_dns) dnsUpstream.value = settings.dns.upstream_dns.join("\n");
    
    const dnsThreshold = document.getElementById("dns-block-threshold");
    if (dnsThreshold && settings.dns.block_threshold) dnsThreshold.value = settings.dns.block_threshold;
    
    const dnsWhitelist = document.getElementById("dns-whitelist");
    if (dnsWhitelist && settings.dns.whitelist) dnsWhitelist.value = settings.dns.whitelist.join("\n");
  }
  
  // TLS Config
  if (settings.tls) {
    const tlsEnabled = document.getElementById("tls-enabled");
    if (tlsEnabled) tlsEnabled.checked = settings.tls.enabled === true;
    
    const tlsPort = document.getElementById("tls-port");
    if (tlsPort && settings.tls.listen_port) tlsPort.value = settings.tls.listen_port;
    
    const tlsPinning = document.getElementById("tls-pinning");
    if (tlsPinning && settings.tls.pinning_exceptions) tlsPinning.value = settings.tls.pinning_exceptions.join("\n");
  }
  
  // Notifications
  if (settings.notifications) {
    const notify = settings.notifications;
    const tgToken = document.getElementById("notify-telegram-token");
    if (tgToken && notify.telegram_token) tgToken.value = notify.telegram_token;
    
    const tgChat = document.getElementById("notify-telegram-chat");
    if (tgChat && notify.telegram_chat_id) tgChat.value = notify.telegram_chat_id;
    
    const email = document.getElementById("notify-email-smtp");
    if (email && notify.email_smtp) email.value = notify.email_smtp;
    
    const webhook = document.getElementById("notify-webhook");
    if (webhook && notify.webhook_url) webhook.value = notify.webhook_url;
  }
}

function initTabSwitching() {
  document.querySelectorAll(".tab-btn").forEach(btn => {
    btn.addEventListener("click", () => {
      const tab = btn.dataset.tab;
      document.querySelectorAll(".tab-btn").forEach(b => b.classList.remove("active"));
      btn.classList.add("active");
      document.querySelectorAll(".tab-content").forEach(c => c.classList.add("hidden"));
      const target = document.getElementById("tab-" + tab);
      if (target) target.classList.remove("hidden");
    });
  });
  
  // Ensure DNS tab is active by default
  const dnsTab = document.getElementById("tab-dns");
  if (dnsTab) {
    document.querySelectorAll(".tab-content").forEach(c => c.classList.add("hidden"));
    dnsTab.classList.remove("hidden");
    document.querySelectorAll(".tab-btn").forEach(b => b.classList.remove("active"));
    const dnsBtn = document.querySelector('.tab-btn[data-tab="dns"]');
    if (dnsBtn) dnsBtn.classList.add("active");
  }
  
  // Save handlers
  const saveDns = document.getElementById("btn-save-dns");
  if (saveDns) saveDns.addEventListener("click", () => saveSettings("dns"));
  
  const saveTls = document.getElementById("btn-save-tls");
  if (saveTls) saveTls.addEventListener("click", () => saveSettings("tls"));
  
  const saveNotify = document.getElementById("btn-save-notify");
  if (saveNotify) saveNotify.addEventListener("click", () => saveSettings("notifications"));
}

async function saveSettings(section) {
  if (!currentSettings) return;
  
  const statusId = section + "-status";
  showStatus(statusId, "Guardando...", "info");
  
  try {
    if (section === "dns") {
      currentSettings.dns.enabled = document.getElementById("dns-enabled").checked;
      currentSettings.dns.listen_port = parseInt(document.getElementById("dns-port").value) || 5353;
      currentSettings.dns.upstream_dns = document.getElementById("dns-upstream").value.split("\n").map(s => s.trim()).filter(s => s);
      currentSettings.dns.block_threshold = parseInt(document.getElementById("dns-block-threshold").value) || 70;
      currentSettings.dns.whitelist = document.getElementById("dns-whitelist").value.split("\n").map(s => s.trim()).filter(s => s);
    } else if (section === "tls") {
      currentSettings.tls.enabled = document.getElementById("tls-enabled").checked;
      currentSettings.tls.listen_port = parseInt(document.getElementById("tls-port").value) || 8080;
      currentSettings.tls.pinning_exceptions = document.getElementById("tls-pinning").value.split("\n").map(s => s.trim()).filter(s => s);
    } else if (section === "notifications") {
      currentSettings.notifications = currentSettings.notifications || {};
      currentSettings.notifications.telegram_token = document.getElementById("notify-telegram-token").value;
      currentSettings.notifications.telegram_chat_id = document.getElementById("notify-telegram-chat").value;
      currentSettings.notifications.email_smtp = document.getElementById("notify-email-smtp").value;
      currentSettings.notifications.webhook_url = document.getElementById("notify-webhook").value;
    }
    
    const res = await fetch(`${API_BASE}/api/settings`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(currentSettings)
    });
    
    const data = await res.json();
    if (data.ok) {
      showStatus(section + "-status", "Configuración guardada correctamente", "success");
      loadSettings();
    } else {
      showStatus(section + "-status", "Error: " + (data.detail || "Error desconocido"), "error");
    }
  } catch (e) {
    showStatus(section + "-status", "Error: " + e.message, "error");
  }
}

function showStatus(elementId, message, type) {
  const el = document.getElementById(elementId);
  if (!el) return;
  el.textContent = message;
  el.style.color = type === "success" ? "var(--success)" : type === "error" ? "var(--danger)" : "var(--primary)";
}

// Load settings when config page is shown
const originalSwitchPage = window.switchPage;
window.switchPage = function(page) {
  originalSwitchPage(page);
  if (page === "config") {
    loadSettings();
  }
};

const style = document.createElement('style');
style.textContent = `
  @keyframes slideIn {
    from { transform: translateX(100%); opacity: 0; }
    to { transform: translateX(0); opacity: 1; }
  }
  @keyframes slideOut {
    from { transform: translateX(0); opacity: 1; }
    to { transform: translateX(100%); opacity: 0; }
  }
`;
document.head.appendChild(style);









