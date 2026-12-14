# Seguridad — Mini-SWG / Anti-Phish

## Versiones soportadas

| Versión | Estado           |
|---------|------------------|
| 1.0.0   | ✅ Soportada     |
| < 1.0.0 | ❌ No soportada  |

## Reportar una vulnerabilidad

Si descubres un problema de seguridad, por favor **no abras un issue público**. Envía un correo a:

**security@mini-swg.example.com**

Incluye:
- Descripción de la vulnerabilidad
- Pasos para reproducirla
- Versión del componente afectado
- Impacto potencial

## Endurecimiento del despliegue (Hardening)

### 1. Validación de certificados TLS

Todos los clientes HTTP internos ahora validan certificados contra el almacén de raíces del sistema (`InsecureSkipVerify` ha sido eliminado). No desactives esta validación para solucionar errores de certificado; en su lugar, importa las CA raíz correctas en el sistema operativo del servidor.

### 2. CA raíz de mitmproxy (TLS interception)

El proxy TLS (`mitmproxy`) genera una CA propia para inspeccionar tráfico HTTPS.

- **Instala la CA solo en dispositivos de confianza** que vayas a proteger con este gateway.
- **Protege la clave privada** (`./ca/mitmproxy-ca-key.pem`). Si se compromete, un atacante puede realizar ataques MITM indetectables.
- Establece `ca_passphrase` en producción.
- Rotar la CA periódicamente.

### 3. Excepciones de pinning (`mitmproxy/config.yaml`)

La lista `pinning_exceptions` deja pasar tráfico sin inspección. Cada excepción es un punto ciego.

- Mantén la lista lo más corta posible.
- Solo añade dominios que rompan con la inspección TLS (apps con certificate pinning, bancos, etc.).
- Revisa la lista periódicamente.

### 4. Blocklists y falsos positivos

Las listas de bloqueo (PhishTank, OpenPhish, URLhaus, Abuse.ch) se sincronizan automáticamente, pero pueden contener falsos positivos.

- Antes de apuntar el DNS del sistema al proxy (`127.0.0.1:5353`), prueba en un entorno aislado.
- Usa la whitelist del DNS para excluir dominios críticos (bancos, servicios de trabajo).
- Revisa los logs de bloqueo (`BLOCKED: ...`) regularmente.

### 5. Contraseñas y secretos

- Las credenciales de alerta (Telegram, SMTP, Discord, Slack, etc.) van en `.env`, nunca en el repositorio.
- Usa variables de entorno o secretos de Docker para valores sensibles.
- El archivo `.env.example` solo contiene plantillas, no valores reales.

### 6. Red y exposición

- No expongas los puertos del gateway (8080, 8000, 8181, 9090, 3000, etc.) a Internet sin autenticación y TLS.
- Usa el gateway solo en redes de confianza (LAN local, VPN).
- Si lo expones, pon un reverse proxy con autenticación delante.

### 7. Recursos

El stack completo incluye 14 contenedores. Según el dispositivo:

| Dispositivo | RAM recomendada | Servicios |
|-------------|-----------------|-----------|
| Raspberry Pi 4 | 4 GB | Stack completo |
| Mini PC / VPS | 2–8 GB | Stack completo o solo DNS + API |
| Android (Termux) | 4 GB | DNS + API (reducido) |

## Licencia

MIT License. El software se proporciona "tal cual", sin garantías de ningún tipo.
