# Manual de Instalación, Configuración y Uso — Mini-SWG (Android)

> **Desarrollado por INSE EIRL**  
> Guía práctica paso a paso diseñada para **todos los niveles** (principiante, intermedio y avanzado), con ejemplos reales e ilustraciones guía de la interfaz ubicadas en `app/src/main/res/drawable/`.
>
> *Nota: Las imágenes incluidas son ilustraciones guía fieles a las pantallas reales de la aplicación.*

---

## 1. Instalación y Primer Arranque

| Panel Principal | Ajustes → Escudos |
| :---: | :---: |
| ![Panel Principal](app/src/main/res/drawable/img_manual_dashboard.jpg) | ![Escudos y Configuración](app/src/main/res/drawable/img_manual_shields.jpg) |

1. **Instalar la app**: Instala el paquete de aplicación oficial distribuido por **INSE EIRL**. Si el sistema Android solicita autorización, activa *"Instalar apps desconocidas"* únicamente para el instalador o gestor de archivos durante dicho proceso.
2. **Primer inicio (sin registros externos ni claves)**: Abre **Mini-SWG**. No necesitas crear cuentas ni configurar servicios externos. Desde el primer momento la app:
   - Sincroniza la lista de amenazas críticas y vulnerabilidades activas **CISA KEV**.
   - Programa una actualización automática cada **6 horas** en segundo plano sin intervención tuya.
3. **Idioma de la aplicación**: Ve a **Ajustes → Escudos → Idioma de la aplicación** y elige **Español**, **English**, **Português** o **Sistema (automático)**. El idioma se aplica al instante a la interfaz y al **Escudo de Enlaces**.
4. **Directorio comunitario (opcional)**: En la pestaña **Números**, inicia sesión con tu cuenta de Google si deseas consultar y compartir reportes de teléfonos fraudulentos con otros usuarios protegidos.

---

## 2. Configuración por Niveles de Conocimiento

### Nivel Básico (2 minutos — Recomendado para todos)
1. En **Panel Principal → Protección Autónoma**, pulsa **Permitir** en **Alertas locales instantáneas**.
2. Pulsa **Activar** en **Escudo de Enlaces al pulsar** y elige **Mini-SWG** como tu gestor de enlaces predeterminado.
3. Ve a **Ajustes → Escudos → Navegador preferido** y selecciona **Chrome**, **Brave**, **Firefox** (o *Preguntar siempre al abrir*) para evitar que se abra un navegador secundario no deseado (como Mi Browser).

### Nivel Intermedio (5 minutos — Protección total contra SMS y llamadas)
1. Activa **Escudo de llamadas (Vishing)** y autoriza el filtrado nativo de llamadas de Android.
2. Activa **Escudo SMS, Correo y Chat** (acceso a notificaciones; todo se procesa localmente en la memoria del móvil sin guardar textos ni códigos OTP).
3. Activa opcionalmente **Listas públicas de llamadas spam (opcional)** y pulsa **Sincronizar** para descargar las bases de spam telefónico **FTC DNC Top 5,000** y **AI-Number-Blocklist**.
4. Deja activado **Aviso rápido tras llamada para reportar** para denunciar llamadas spam o fraudulentas en 1 solo toque.

### Nivel Avanzado (10 minutos — Persistencia Total y Filtro DNS Local)
1. Activa **Filtro DNS Local (VPN sin servidor)**.
   - Puedes elegir entre **Quad9 (9.9.9.9)** (protección anti-malware extra) o **Cloudflare (1.1.1.1)**.
   - Activa **Bloquear dominios phishing nuevos (Zero-Day DNS)** para detener suplantaciones punycode y TLDs de alto riesgo.
2. En **Inicio automático y persistencia**:
   - Activa **Reanudar Filtro DNS al reiniciar**.
   - Entra a **VPN siempre activa (Android 15/16)** → Ajustes de Android → VPN → Mini-SWG → activa **VPN siempre activa**. Esto delega la protección al núcleo del sistema Android para que sea imposible de detener.
   - Entra a **Batería: Optimizado** y cámbialo a **Sin restricción**.
   - Entra a **Inicio automático (Xiaomi / Samsung)** para evitar que la capa del fabricante pause los escudos.
   - **Candado en Multitarea**: En la pantalla de aplicaciones recientes (multitarea de tu móvil), mantén pulsada Mini-SWG y activa el Candado 🔒 para evitar que el limpiador de memoria la cierre al deslizar. Los servicios cuentan con autoreanimación automática permanente.

---

## 3. Ejemplos Reales de Uso Diario

### Ejemplo A — SMS de paquete retenido con enlace acortado
![Escudo de Enlaces bloqueando phishing](app/src/main/res/drawable/img_manual_link_guard.jpg)

- **Situación**: Recibes `"Correos: su paquete está retenido, pague 2.99€ en https://bit.ly/ejemplo"`.
- **Qué hace Mini-SWG**:
  1. El **Escudo de Notificaciones** detecta el patrón de *smishing* y te avisa localmente sin almacenar tu mensaje.
  2. Si pulsas el enlace, el **Escudo de Enlaces** expande `bit.ly/ejemplo`, elimina rastreadores (`utm_*`, `fbclid`), y detecta el dominio real `correos-pago-falso.xyz` (**95/100 CRÍTICO**).
  3. Muestra la pantalla roja con **Volver (Recomendado)** para impedir el fraude.

### Ejemplo B — Enlaces seguros de YouTube, Maps o tu banco
- Si pulsas un enlace legítimo de YouTube (`youtube.com` / `youtu.be`), Maps o Spotify, Mini-SWG lo abre **directamente en su app nativa oficial**.
- Si es una web normal segura, se abre sin preguntarte en tu **Navegador preferido** (Chrome, Brave, Firefox, etc.).

### Ejemplo C — Correo electrónico sospechoso (sin copiar ni pegar)
- Dentro de Gmail u Outlook, pulsa **Compartir → Analizar con Mini-SWG** (o selecciona el texto → **Verificar en Mini-SWG**).
- Mini-SWG analiza remitente, suplantación de marca, SPF/DMARC y enlaces ocultos al instante.

### Ejemplo D — Filtro DNS Local (cómo protege todas tus apps)
![Arquitectura Filtro DNS Local](app/src/main/res/drawable/img_manual_dns_vpn.jpg)

- Solo las consultas de dominio (DNS) pasan por `10.111.222.2`. Tu tráfico HTTPS, banca y vídeo **no pasan por ningún servidor externo**.
- Si tu Wi-Fi o red móvil bloquea UDP/53, la app hace respaldo automático hacia el DNS de tu red local o **DNS-over-HTTPS (puerto 443)**.

### Ejemplo E — Llamadas spam y reporte en 1 toque
![Números Fraudulentos y Llamadas Recientes](app/src/main/res/drawable/img_manual_fraud_calls.jpg)

- Si te llama un número de la comunidad o de las listas públicas FTC/AI, se bloquea automáticamente antes de sonar.
- Si llama un número desconocido y resulta ser spam:
  1. Pulsa la notificación discreta **¿Era spam o estafa? Pulsa para reportar**, **o**
  2. Abre **Números → Llamadas recientes detectadas** y pulsa **Reportar**, **o**
  3. Desde la app **Teléfono**, usa **Compartir → Mini-SWG**.
- El formulario se abre ya prellenado con el número en formato E.164 y el estado **STIR/SHAKEN**.

---

## 4. Solución de Problemas Frecuentes (FAQ)

| Problema | Solución |
| :--- | :--- |
| **No cargan páginas con Filtro DNS Local** | Ve a **Ajustes de Android → Red → DNS privado** y cámbialo a **Automático** o **Desactivado**; luego apaga y enciende el Filtro DNS. |
| **Los enlaces se abren en Mi Browser** | Ve a **Ajustes → Escudos → Navegador preferido** y elige **Chrome**, **Brave**, **Firefox** o **Preguntar siempre**. |
| **Android cierra los escudos al reiniciar** | En **Ajustes → Escudos → Inicio automático y persistencia**, activa **VPN siempre activa** y **Batería sin restricción**. |
| **No recibo avisos de SMS/llamadas** | Comprueba que **Alertas locales instantáneas** esté permitido en Android y que el teléfono no esté en modo *No molestar*. |

---

## 5. Privacidad y Seguridad del Usuario

Mini-SWG garantiza la máxima privacidad personal:
- **Tus mensajes privados y códigos bancarios nunca se leen ni se almacenan**: el análisis de notificaciones se procesa de forma transitoria en la memoria de tu teléfono sin guardarse jamás.
- **Tu historial personal de llamadas no se examina**: la aplicación únicamente filtra y bloquea las llamadas entrantes maliciosas en el momento que se reciben.
- **Sin captura de contraseñas ni espionaje de pantalla**: no utiliza servicios invasivos de accesibilidad para observar tu actividad.
- **Tus datos bancarios y tráfico web no pasan por servidores externos**: el Filtro DNS Local solo resuelve nombres de dominio para bloquear malware; el resto de tu tráfico viaja directo y cifrado.

---

## 6. Glosario para Principiantes

- **Phishing**: Página web falsa que imita a un banco o empresa para robar contraseñas o tarjetas.
- **Smishing**: Estafa enviada por SMS/RCS o apps de mensajería con enlaces falsos.
- **Vishing**: Estafa por llamada telefónica (falsos bancos, soporte técnico, premios).
- **DNS**: La "agenda" de Internet que traduce nombres (`google.com`) en direcciones IP.
- **Zero-Day / CVE**: Vulnerabilidad de seguridad recién descubierta o explotada activamente.
- **STIR/SHAKEN**: Firma criptográfica de los operadores telefónicos para detectar llamadas con número falsificado.
- **E.164**: Formato telefónico internacional estándar (ejemplo: `+34912345678`, `+525512345678`).

---

*Mini-SWG © INSE EIRL. Todos los derechos reservados.*
