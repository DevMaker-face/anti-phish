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
    const badgeClass = `badge-${svc.status}`;
    const port = portMap[svc.name] || '-';
    
    tr.innerHTML = `
      <td>${svc.name}</td>
      <td><span class="badge badge-${svc.status}">${svc.status}</span></td>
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
  } catch (e) {
    console.error('Error loading services:', e);
  }
}

function renderServicesGrid(services) {
  const grid = document.getElementById('services-grid');
  grid.innerHTML = '';
  
  const descriptions = {
    'Content API': 'Análisis de contenido web y detección de phishing',
    'OPA Policy Engine': 'Motor de políticas para decisiones de acceso',
    'Prometheus': 'Recolección y almacenamiento de métricas',
    'Alertmanager': 'Gestión de alertas y notificaciones',
    'DNS Proxy': 'Filtrado de DNS y blocklists',
    'mitmproxy': 'Inspección de tráfico TLS/HTTPS',
    'Loki': 'Almacenamiento de logs',
    'Grafana': 'Dashboards y visualización',
  };
  
  services.forEach(svc => {
    const card = document.createElement('div');
    card.className = 'card';
    card.style.padding = '20px';
    
    const statusClass = `badge-${svc.status}`;
    
    card.innerHTML = `
      <div style="display: flex; justify-content: space-between; align-items: start; margin-bottom: 12px;">
        <div>
          <div style="font-weight: 600; font-size: 15px;">${svc.name}</div>
          <div style="font-size: 12px; color: var(--text-muted);">${descriptions[svc.name] || 'Servicio Mini-SWG'}</div>
        </div>
        <span class="badge ${statusClass}">${svc.status}</span>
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
      showToast('Prueba enviada', `Alerta de prueba enviada vía ${channel}`, 'success');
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
