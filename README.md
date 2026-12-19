# Mini-SWG — Manual de Usuario y Guía de Protección

> **Desarrollado por INSE EIRL**  
> Solución autónoma de ciberseguridad en el dispositivo. Protege en tiempo real contra sitios web de phishing, malware, mensajes fraudulentos (SMS/mensajería), llamadas engañosas (vishing, estafas telefónicas) y fugas de datos, sin necesidad de registros externos ni servidores intermediarios que vulneren la privacidad del usuario.

---

## 📸 Guía Visual de la Aplicación

| Panel Principal (Dashboard) | Escudos y Ajustes |
| :---: | :---: |
| ![Panel Principal](app/src/main/res/drawable/img_manual_dashboard.jpg) | ![Escudos y Configuración](app/src/main/res/drawable/img_manual_shields.jpg) |

| Escudo de Enlaces al Pulsar | Filtro DNS Local | Directorio Anti-Fraude |
| :---: | :---: | :---: |
| ![Escudo de Enlaces](app/src/main/res/drawable/img_manual_link_guard.jpg) | ![Filtro DNS Local](app/src/main/res/drawable/img_manual_dns_vpn.jpg) | ![Directorio de Llamadas](app/src/main/res/drawable/img_manual_fraud_calls.jpg) |

---

## 🛡️ ¿Qué hace Mini-SWG por ti?

- **Sin registros externos ni claves**: No necesitas darte de alta en servicios externos ni introducir claves complejas. Toda la protección heurística y el análisis de reputación operan directamente en tu teléfono.
- **Protección 100% autónoma**: No requiere que copies ni pegues enlaces o correos. El sistema actúa como guardián al pulsar enlaces, recibir avisos o recibir llamadas telefónicas.
- **Filtro DNS Local**: Resuelve de manera local las consultas de nombres de dominio y bloquea al instante webs peligrosas conocidas. El resto de tu tráfico web, bancario y de aplicaciones navega de forma directa y cifrada.
- **Escudo de Enlaces al Pulsar**: Detecta y expande enlaces acortados (bit.ly, tinyurl, etc.), elimina parámetros espía de rastreo publicitario (`utm_*`, `fbclid`), detiene descargas peligrosas y abre aplicaciones oficiales verificadas (YouTube, Maps, Spotify) directamente en su app original.
- **Navegador Preferido a tu Medida**: Te permite fijar tu navegador habitual (Chrome, Brave, Firefox, etc.) para que los enlaces seguros se abran siempre en él, impidiendo que navegadores secundarios no deseados tomen el control.
- **Escudo contra Llamadas Spam y Estafas**: Bloquea llamadas sospechosas antes de que suene el teléfono apoyándose en la base comunitaria, en la verificación oficial de las operadoras (STIR/SHAKEN) y en listas públicas de números spam.
- **Reporte Rápido de Llamadas**: Si recibes una llamada de un número desconocido, recibes un aviso discreto para calificarla y reportarla en un solo toque, colaborando con toda la comunidad sin que la app acceda a tus contactos privados.
- **Escudo de Notificaciones**: Revisa en tiempo real los mensajes sospechosos de SMS, WhatsApp, Telegram o correo electrónico en la memoria del dispositivo, sin guardar tus textos privados ni códigos bancarios.
- **Actualización Automática**: El sistema se encarga de mantener al día las listas de amenazas y vulnerabilidades cada 6 horas en segundo plano.
- **Multilingüe en Vivo**: Disponible en Español, English, Português o según el idioma configurado en tu móvil.

---

## 🚀 Instalación y Primer Arranque

1. **Instalación**: Instala la aplicación oficial distribuida por **INSE EIRL**. Si el sistema Android solicita confirmación, autoriza *"Instalar apps desconocidas"* únicamente durante la instalación.
2. **Primer inicio**: Al abrir Mini-SWG por primera vez:
   - Se descargan y aplican automáticamente las listas de amenazas críticas conocidas (**CISA KEV**).
   - Queda programada la actualización silenciosa cada 6 horas.
3. **Selección de Idioma**: Entra a **Ajustes → Escudos → Idioma de la aplicación** para seleccionar tu idioma preferido (Español, English, Português o Sistema).
4. **Directorio Comunitario (Opcional)**: En la pestaña **Números**, puedes iniciar sesión de forma segura con tu cuenta de Google si deseas consultar o reportar teléfonos spam y estafas con otros usuarios.

---

## ⚙️ Guía de Configuración por Niveles

### Nivel 1: Básico (2 minutos — Recomendado para todos)
1. En **Panel Principal → Protección Autónoma**, pulsa **Permitir** en **Alertas locales instantáneas**.
2. Pulsa **Activar** en **Escudo de Enlaces al pulsar** y confirma a Mini-SWG como gestor de enlaces.
3. En **Ajustes → Escudos → Navegador preferido**, escoge tu navegador habitual (**Chrome**, **Brave**, **Firefox** o *Preguntar siempre*).

### Nivel 2: Intermedio (5 minutos — Protección de Llamadas y Mensajes)
1. Activa **Escudo de llamadas (Vishing)** y autoriza el filtrado nativo de llamadas en Android.
2. Activa **Escudo SMS, Correo y Chat** para que el sistema analice notificaciones sospechosas de forma privada y local.
3. (Opcional) Activa **Listas públicas de llamadas spam (opcional)** y pulsa **Sincronizar** para añadir bases de números no deseados (FTC y robocalls).
4. Mantén activo **Aviso rápido tras llamada para reportar**.

### Nivel 3: Avanzado (10 minutos — Persistencia Total y Filtro DNS)
1. Activa **Filtro DNS Local (VPN sin servidor)** y acepta la conexión en tu móvil.
   - Elige entre **Quad9** (anti-malware recomendado) o **Cloudflare**.
   - Mantén marcado **Bloquear dominios phishing nuevos**.
2. En la sección **Inicio automático y persistencia**:
   - Activa **Reanudar Filtro DNS al reiniciar**.
   - Entra a **VPN siempre activa** en los ajustes del sistema y actívala para Mini-SWG (garantiza protección permanente blindada por el núcleo de Android).
   - Entra a **Batería sin restricción** para que Android no pause la protección en segundo plano.
   - Entra a **Inicio automático (Xiaomi / Samsung)** para autorizar la autoejecución permanente.
   - **Candado en Multitarea**: En la vista de aplicaciones recientes de tu móvil, mantén pulsada Mini-SWG y activa el Candado 🔒 para evitar cierres accidentales al limpiar memoria. Todos los servicios cuentan con autoreanimación y vigilancia nativa.

---

## 💡 Ejemplos Prácticos de Protección Diaria

### Caso 1: Mensaje SMS con aviso de paquete retenido
- **Mensaje**: *"Su paquete está pendiente de entrega. Pague las tasas en https://bit.ly/ejemplo"*.
- **Cómo actúa Mini-SWG**:
  1. El Escudo de Notificaciones detecta el intento de fraude y te muestra una alerta local de precaución sin guardar el contenido de tu mensaje.
  2. Si pulsas sobre el enlace, el Escudo de Enlaces de Mini-SWG expande la dirección acortada, limpia las etiquetas de rastreo y analiza el destino real.
  3. Al descubrir que se trata de una web clonada fraudulenta, bloquea la navegación con una pantalla roja clara y el botón **Volver (Recomendado)**.

### Caso 2: Enlaces a aplicaciones oficiales
- Al pulsar un enlace oficial de YouTube, Google Maps o Spotify, Mini-SWG verifica que es seguro y lo abre **directamente en su aplicación oficial**, sin pasar por el navegador web ni perder tiempo.

### Caso 3: Correos electrónicos sospechosos
- Sin necesidad de copiar texto manualmente, desde tu aplicación de correo pulsa **Compartir → Analizar con Mini-SWG** (o selecciona el texto sospechoso y pulsa **Verificar en Mini-SWG**). La app revisa la legitimidad del remitente y los enlaces ocultos al instante.

### Caso 4: Llamadas spam y reporte posterior
- Si te llama un número no identificado y resulta ser telemarketing o intento de timo:
  1. Pulsa la notificación que aparece al terminar: *"¿Era spam o estafa? Pulsa para reportar"*, **o**
  2. Abre la pestaña **Números → Llamadas recientes detectadas** y pulsa **Reportar**.
  3. El número quedará prellenado en formato estándar listo para confirmar y proteger a otros usuarios.

---

## ❓ Preguntas Frecuentes y Solución de Problemas (FAQ)

| Situación | Causa y Solución |
| :--- | :--- |
| **No cargan las páginas web con el Filtro DNS activado** | Ve a **Ajustes de Android → Red e Internet → DNS privado** y asegúrate de que esté configurado en **Automático** o **Desactivado**. Luego reinicia el Filtro DNS en la app. |
| **Los enlaces se abren en un navegador que no utilizo (ej. Mi Browser)** | Dirígete a **Ajustes → Escudos → Navegador preferido** y selecciona explícitamente tu navegador favorito (Chrome, Brave, Firefox, etc.). |
| **Android detiene la protección tras reiniciar el móvil** | En **Ajustes → Escudos → Inicio automático y persistencia**, activa la opción **VPN siempre activa** en los ajustes del sistema y configura la batería de Mini-SWG como **Sin restricción**. |
| **¿Mis contraseñas, mensajes bancarios o códigos salen de mi teléfono?** | **No, nunca**. Todo el análisis de mensajes, llamadas y enlaces ocurre estrictamente dentro del teléfono. Solo se comparten los números telefónicos que decidas reportar explícitamente a la comunidad. |

---

## 🔒 Privacidad y Seguridad Garantizada

Mini-SWG protege tu información sin invadir tu intimidad:
- **Sin acceso a mensajes privados ni SMS bancarios**: las notificaciones se procesan únicamente en la memoria transitoria del teléfono para detectar enlaces falsos y se descartan de inmediato.
- **Sin lectura de tu agenda ni de tu historial de llamadas**: el escudo solo filtra llamadas sospechosas entrantes en tiempo real.
- **Sin capturas de pantalla ni espionaje de teclado**: no utiliza servicios invasivos de accesibilidad.
- **Sin servidores espía intermedios**: la navegación web y las operaciones bancarias nunca pasan por servidores de terceros.

---

## 📖 Glosario para Todos los Públicos

- **Phishing**: Sitio web fraudulento diseñado para imitar la apariencia de una entidad bancaria o empresa legítima y robar contraseñas o datos de pago.
- **Smishing**: Intento de estafa enviado a través de mensajes de texto (SMS) o apps de mensajería con enlaces falsos.
- **Vishing**: Estafas mediante llamadas de voz donde delincuentes se hacen pasar por bancos, empresas de paquetería o soporte técnico.
- **DNS**: La guía telefónica de Internet que traduce nombres comprensibles (`google.com`) en direcciones numéricas.
- **Zero-Day**: Fallo o vulnerabilidad de seguridad recién descubierto que los atacantes aprovechan antes de que exista solución oficial.
- **STIR/SHAKEN**: Verificación criptográfica oficial de las empresas de telefonía para certificar que el número que llama no es un número falsificado.
- **Formato E.164**: Estándar internacional para números telefónicos que incluye el código de país (ejemplo: `+34912345678` o `+525512345678`).

---

## 📱 Compatibilidad y Requisitos

- **Sistema operativo**: Compatible con dispositivos móviles Android (versión 8.0 en adelante).
- **Conexión**: Compatible con redes móviles (4G/5G) y Wi-Fi sin necesidad de configuraciones especiales.
- **Seguridad**: Funcionamiento autónomo en el teléfono sin suscripciones de pago ni claves externas.

---

## 🏢 Desarrollado por

**INSE EIRL**  
Todos los derechos reservados.
