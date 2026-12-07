# Contributing to Mini-SWG

¡Gracias por contribuir! Mini-SWG es un proyecto comunitario para proteger la privacidad y seguridad de todos.

## 🚀 Quick Start para Contribuir

```bash
# 1. Fork el repo
# 2. Clona tu fork
git clone https://github.com/TU-USUARIO/anti-phish.git
cd anti-phish

# 3. Crea rama
git checkout -b feature/mi-nueva-funcion

# 4. Desarrolla y testea
./scripts/test-alerting.sh telegram

# 5. Commit y push
git commit -m "feat: añade nueva función X"
git push origin feature/mi-nueva-funcion

# 6. Abre Pull Request
```

## 📋 Tipos de Contribuciones Bienvenidas

| Tipo | Ejemplos |
|------|----------|
| 🐛 **Bug Fixes** | Falsos positivos, crashes, memory leaks |
| 🚀 **Features** | Nuevos feeds, canales de alerta, políticas OPA |
| 🔒 **Security** | Mejoras en TLS, DLP, reputación |
| 📝 **Docs** | README, ALERTING.md, comentarios código |
| 🧪 **Tests** | Unit tests, integration tests, fuzzing |
| 🎨 **UX** | Dashboards Grafana, templates alertas |
| 🌐 **i18n** | Traducciones (ES/EN/PT/FR/etc.) |

## 🎯 Áreas de Impacto Alto

### 1. **Threat Intelligence Feeds**
```yaml
# Añadir en mini-swg/threat-sync/config.yaml
feeds:
  - name: "mi-feed-nuevo"
    url: "https://api.ejemplo.com/feed.json"
    format: "json"
    indicator_field: "ioc"
    enabled: true
```

### 2. **OPA Policies**
```rego
# mini-swg/policies/custom.rego
package antiphish

deny_reasons[reason] {
  input.custom_mi_regla == true
  reason := "Mi regla personalizada"
}
```

### 3. **Alerting Templates**
```go
// mini-swg/grafana/provisioning/alerting/templates.yaml
- name: mi-template
  template: |
    {{ define "mi-template.message" }}
    🎯 Mi template personalizado
    {{ end }}
```

### 4. **DLP Patterns**
```python
# mini-swg/mitmproxy/scripts/dlp_scanner.py
self.dlp_patterns["mi_patron"] = {
    "name": "Mi Patrón",
    "pattern": r"MI_REGEX",
    "severity": "high",
    "action": "block"
}
```

## 🧪 Testing Requirements

```bash
# Antes de PR, ejecuta TODOS los tests:
./scripts/test-alerting.sh telegram email discord

# Tests automáticos en CI:
# - Lint (yamllint, shellcheck, hadolint)
# - Unit tests (Go, Python)
# - OPA policy tests
# - Integration tests (stack completo)
# - Security scan (Trivy, TruffleHog)
```

## 📝 Commit Convention

Usamos **Conventional Commits**:

```
<type>(<scope>): <description>

[optional body]

[optional footer]
```

| Type | Descripción |
|------|-------------|
| `feat` | Nueva funcionalidad |
| `fix` | Bug fix |
| `docs` | Documentación |
| `style` | Formato, sin cambios funcionales |
| `refactor` | Refactor sin cambio funcional |
| `test` | Tests |
| `chore` | Mantenimiento, deps |
| `security` | Seguridad |
| `perf` | Performance |

**Ejemplos:**
```
feat(alerting): añade soporte para Matrix/Element
fix(dns): corrige memory leak en cache DNS
docs(alerting): actualiza guía Telegram
test(content-api): añade tests para WHOIS
security(tls): añade validación CT logs
```

## 🔒 Security Reporting

**NO abras issues públicos para vulnerabilidades.**

Reporta a: **security@mini-swg.example.com** (o vía GitHub Security Advisories)

Incluye:
- Descripción de la vulnerabilidad
- Pasos para reproducir
- Impacto potencial
- Versión afectada

## 🏷️ Labels para PRs

| Label | Descripción |
|-------|-------------|
| `feature` | Nueva funcionalidad |
| `bug` | Bug fix |
| `security` | Seguridad |
| `docs` | Documentación |
| `breaking` | Breaking change |
| `needs-review` | Listo para review |
| `approved` | Aprobado |
| `help-wanted` | Busca contribuidor |
| `good-first-issue` | Ideal para principiantes |

## 🎯 Good First Issues

Busca issues etiquetados `good-first-issue`:

- Añadir nuevo feed de amenazas
- Crear template de alerta para nuevo canal
- Añadir test unitario para función X
- Mejorar mensaje de error en Y
- Traducir documentación a nuevo idioma

## 📞 Comunicación

- **Discord**: [Mini-SWG Community](https://discord.gg/mini-swg)
- **GitHub Discussions**: Para preguntas y propuestas
- **Email**: contribute@mini-swg.example.com

## 🙏 Reconocimiento

Todos los contribuidores aparecen en:
- `AUTHORS.md`
- Release notes
- Página web del proyecto

¡Gracias por hacer Mini-SWG mejor para todos! 🛡️
