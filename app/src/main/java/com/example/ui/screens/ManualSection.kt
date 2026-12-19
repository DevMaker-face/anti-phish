package com.example.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.i18n.AppLanguage
import com.example.data.i18n.AppLocaleHelper
import com.example.ui.components.SwgCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalSwgColors
import com.example.ui.theme.SwgInfo
import com.example.ui.theme.SwgPrimary
import com.example.ui.theme.SwgSuccess

private data class ManualGuideSection(
    val id: String,
    val badge: String,
    val title: String,
    val summary: String,
    @DrawableRes val imageRes: Int? = null,
    val imageCaption: String? = null,
    val bullets: List<String>,
    val exampleBox: Pair<String, String>? = null
)

@Composable
fun ManualContentSection(
    currentLanguage: AppLanguage,
    onOpenLanguagePicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    val langCode = remember(currentLanguage) { AppLocaleHelper.effectiveCode(currentLanguage) }
    val headerTitle = when (langCode) {
        "en" -> "User, Setup & Installation Manual"
        "pt" -> "Manual de Instalação, Configuração e Uso"
        else -> "Manual de Instalación, Configuración y Uso"
    }
    val headerSubtitle = when (langCode) {
        "en" -> "INSE EIRL · Step-by-step guide for beginners and advanced users with UI illustrations and real-life examples."
        "pt" -> "INSE EIRL · Guia passo a passo para iniciantes e avançados com ilustrações visuais e exemplos reais."
        else -> "INSE EIRL · Guía paso a paso para todos los niveles con ilustraciones de referencia de la interfaz y ejemplos reales."
    }
    val noteBanner = when (langCode) {
        "en" -> "Note: The images below are visual UI guide illustrations matching Mini-SWG's real screens and workflows (not raw emulator captures)."
        "pt" -> "Nota: As imagens abaixo são ilustrações visuais de referência fiéis às telas reais do Mini-SWG."
        else -> "Nota: Las imágenes son ilustraciones guía fieles a las pantallas reales de Mini-SWG (el archivo completo también está en MANUAL_USUARIO.md)."
    }

    val sections = remember(langCode) { buildManualSections(langCode) }
    var expandedId by remember { mutableStateOf("install") }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SwgCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(swg.primaryLight),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MenuBook,
                            contentDescription = null,
                            tint = SwgPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = headerTitle,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = headerSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = swg.infoBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = noteBanner,
                        style = MaterialTheme.typography.labelSmall,
                        color = swg.info,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                OutlinedButton(
                    onClick = onOpenLanguagePicker,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("manual_language_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when (langCode) {
                            "en" -> "Language: ${currentLanguage.nativeLabel}"
                            "pt" -> "Idioma: ${currentLanguage.nativeLabel}"
                            else -> "Idioma del manual/app: ${currentLanguage.nativeLabel}"
                        }
                    )
                }
            }
        }

        sections.forEach { sec ->
            val isExpanded = expandedId == sec.id
            SwgCard {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandedId = if (isExpanded) "" else sec.id }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("manual_section_${sec.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(if (isExpanded) SwgPrimary else swg.surfaceHover),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = sec.badge,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (isExpanded) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sec.title,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = sec.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            tint = swg.mutedText
                        )
                    }

                    AnimatedVisibility(visible = isExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(color = swg.border)

                            sec.imageRes?.let { resId ->
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        tonalElevation = 2.dp,
                                        shadowElevation = 2.dp,
                                        modifier = Modifier
                                            .fillMaxWidth(0.76f)
                                            .aspectRatio(9f / 16f)
                                    ) {
                                        Image(
                                            painter = painterResource(id = resId),
                                            contentDescription = sec.imageCaption ?: sec.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    sec.imageCaption?.let { cap ->
                                        Text(
                                            text = cap,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = swg.mutedText
                                        )
                                    }
                                }
                            }

                            sec.bullets.forEach { line ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Shield,
                                        contentDescription = null,
                                        tint = SwgSuccess,
                                        modifier = Modifier
                                            .padding(top = 3.dp)
                                            .size(14.dp)
                                    )
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            sec.exampleBox?.let { (title, body) ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = swg.surfaceHover,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = title,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = SwgInfo
                                        )
                                        Text(
                                            text = body,
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildManualSections(lang: String): List<ManualGuideSection> {
    return when (lang) {
        "en" -> listOf(
            ManualGuideSection(
                id = "install",
                badge = "1",
                title = "Installation & First Launch",
                summary = "Zero API keys, Android 8+ (API 26–36).",
                imageRes = R.drawable.img_manual_dashboard,
                imageCaption = "Main Dashboard: live status, KPIs & 5 shields",
                bullets = listOf(
                    "Install the official APK provided by INSE EIRL. If prompted by Android, allow 'Install unknown apps' only during installation.",
                    "Open Mini-SWG: the app immediately starts syncing zero-API-key CISA KEV vulnerabilities and schedules an automatic 6-hour background refresh.",
                    "No API keys are required for VirusTotal, Abuse.ch, OTX, or WHOIS — everything runs locally on this phone.",
                    "Optional: sign in with Google under the Numbers tab to join the shared community fraud phone directory."
                ),
                exampleBox = "Quick Check" to "After first open, look at the Autonomous Protection card: it shows active shields (0/5 → 5/5) and cached threat domains."
            ),
            ManualGuideSection(
                id = "levels",
                badge = "2",
                title = "Setup by Experience Level",
                summary = "Basic (2 min) · Intermediate (5 min) · Advanced (10 min).",
                imageRes = R.drawable.img_manual_shields,
                imageCaption = "Settings → Shields: toggles, browser, language & persistence",
                bullets = listOf(
                    "BASIC (2 min): Allow Local Alerts (notifications) and turn on the Link Guard. Pick your preferred browser (Chrome, Brave, Firefox) so links never open in an unwanted browser by mistake.",
                    "INTERMEDIATE (5 min): Enable Call Screening (Vishing + STIR/SHAKEN) and SMS/Email Notification Shield. Optionally toggle 'Public spam call lists' (FTC DNC Top 5,000 + AI-Number-Blocklist).",
                    "ADVANCED (10 min): Turn on Local DNS Filter (VPN without remote servers). In Android Settings → VPN → Mini-SWG, turn on 'Always-on VPN' (recommended on Android 15/16) and set Battery to 'Unrestricted'."
                )
            ),
            ManualGuideSection(
                id = "links",
                badge = "3",
                title = "Daily Use: Links, SMS & Email",
                summary = "Zero typing — automatic click-time & share protection.",
                imageRes = R.drawable.img_manual_link_guard,
                imageCaption = "Link Guard blocking a phishing domain before opening",
                bullets = listOf(
                    "Shortened links (bit.ly, tinyurl): Mini-SWG expands the redirect, strips tracking parameters (utm_*, fbclid), checks blocklists/Zero-Day heuristics, and blocks risky pages before Chrome loads them.",
                    "Verified native apps: safe links to YouTube, Maps, or Spotify open directly in their official app.",
                    "Dangerous downloads (.apk, .exe, .iso) and insecure HTTP login forms always trigger a warning screen.",
                    "Full emails or SMS: tap Share → 'Analyze with Mini-SWG' (or select text → 'Check in Mini-SWG') for instant spoofing/smishing analysis."
                ),
                exampleBox = "Example: Fake Parcel SMS" to "SMS: \"Package held, pay €2.99: https://bit.ly/fake\"\n1) Notification Shield warns locally (no OTP saved).\n2) Tapping the link triggers Link Guard → Dest: correos-pago-falso.xyz (95/100 CRITICAL) → Back (Recommended)."
            ),
            ManualGuideSection(
                id = "dns",
                badge = "4",
                title = "How Local DNS VPN Works",
                summary = "Why banking & HTTPS traffic stays fast and private.",
                imageRes = R.drawable.img_manual_dns_vpn,
                imageCaption = "Local DNS filter architecture (10.111.222.2)",
                bullets = listOf(
                    "Only DNS domain lookups go into the local tunnel (10.111.222.2/32). Regular HTTPS web, video, and banking traffic bypasses the tunnel completely untouched.",
                    "If UDP port 53 is blocked on Wi-Fi/carrier, Mini-SWG automatically fails over to your network DNS and DNS-over-HTTPS (port 443).",
                    "If Android Private DNS uses a strict custom hostname, set Private DNS to 'Automatic' or 'Off' so local protection works reliably."
                )
            ),
            ManualGuideSection(
                id = "calls",
                badge = "5",
                title = "Calls, Recent Numbers & Reporting",
                summary = "Block vishing & report callers in 1 tap (no READ_CALL_LOG).",
                imageRes = R.drawable.img_manual_fraud_calls,
                imageCaption = "Fraud Numbers directory & recent screened calls",
                bullets = listOf(
                    "Known fraud numbers (community + optional FTC/AI lists) are blocked automatically before ringing.",
                    "After any unknown call, tap the discreet quick-report notification OR open Numbers → 'Recent screened calls' and press 'Report'.",
                    "You can also share a phone number directly from the Phone app to Mini-SWG to pre-fill the report dialog."
                )
            ),
            ManualGuideSection(
                id = "faq",
                badge = "?",
                title = "Troubleshooting, Privacy & Glossary",
                summary = "Common fixes + key security terms explained simply.",
                bullets = listOf(
                    "No websites load with DNS VPN: check Private DNS is 'Automatic' or 'Off', then toggle DNS Filter OFF and ON.",
                    "Wrong browser opens links: go to Settings → Shields → Preferred browser and pick Chrome/Brave/Firefox (or 'Ask every time').",
                    "Xiaomi/MIUI kills background shields: enable Autostart + Unrestricted Battery in app info.",
                    "Total Privacy: Mini-SWG never reads your personal messages, calls, or banking passwords; all security checks run 100% locally on your phone.",
                    "Glossary: Phishing = fake login site · Smishing = scam SMS · Vishing = scam call · E.164 = global phone format (+34...) · STIR/SHAKEN = carrier caller verification."
                )
            )
        )

        "pt" -> listOf(
            ManualGuideSection(
                id = "install",
                badge = "1",
                title = "Instalação e Primeiro Acesso",
                summary = "Sem chaves API, Android 8+ (API 26–36).",
                imageRes = R.drawable.img_manual_dashboard,
                imageCaption = "Painel Principal: métricas e estado dos 5 escudos",
                bullets = listOf(
                    "Instale o APK oficial fornecido por INSE EIRL. Se solicitado pelo Android, autorize 'Instalar apps desconhecidas' apenas durante a instalação.",
                    "Ao abrir, o Mini-SWG sincroniza o catálogo público CISA KEV e agenda atualização automática a cada 6 horas.",
                    "Não precisa de chaves API (VirusTotal, Abuse.ch, OTX ou WHOIS).",
                    "Opcional: entre com Google na aba Números para consultar e reportar fraudes com a comunidade."
                )
            ),
            ManualGuideSection(
                id = "levels",
                badge = "2",
                title = "Configuração por Nível",
                summary = "Básico (2 min) · Intermediário (5 min) · Avançado (10 min).",
                imageRes = R.drawable.img_manual_shields,
                imageCaption = "Ajustes → Escudos: idioma, navegador e persistência",
                bullets = listOf(
                    "BÁSICO: Permita Alertas Locais, ative o Escudo de Links e escolha seu Navegador preferido (Chrome, Brave ou Firefox).",
                    "INTERMEDIÁRIO: Ative o Escudo de Chamadas (Vishing) e o Escudo de SMS/E-mail. Ative se desejar 'Listas públicas de spam'.",
                    "AVANÇADO: Ative o Filtro DNS Local (VPN sem servidor remoto), 'VPN sempre ativa' (Android 15/16) e 'Bateria sem restrição'."
                )
            ),
            ManualGuideSection(
                id = "links",
                badge = "3",
                title = "Uso Diário: Links, SMS e E-mail",
                summary = "Proteção automática ao tocar ou compartilhar.",
                imageRes = R.drawable.img_manual_link_guard,
                imageCaption = "Bloqueio de link de phishing antes de abrir",
                bullets = listOf(
                    "Links encurtados são expandidos e limpos de rastreadores (utm_*, fbclid) antes da abertura.",
                    "Links seguros do YouTube, Maps ou Spotify abrem direto no app oficial.",
                    "Downloads perigosos (.apk, .exe) e logins HTTP inseguros exibem alerta.",
                    "Use Compartilhar → 'Analisar com Mini-SWG' em e-mails ou mensagens suspeitas."
                )
            ),
            ManualGuideSection(
                id = "dns",
                badge = "4",
                title = "Como funciona o Filtro DNS Local",
                summary = "Tráfego bancário e HTTPS intactos.",
                imageRes = R.drawable.img_manual_dns_vpn,
                imageCaption = "Arquitetura do Filtro DNS Local (10.111.222.2)",
                bullets = listOf(
                    "Apenas consultas DNS passam pelo túnel local; seu tráfego HTTPS vai direto para a rede.",
                    "Fallback automático entre Quad9/Cloudflare UDP, DNS da rede local e DoH (porta 443)."
                )
            ),
            ManualGuideSection(
                id = "calls",
                badge = "5",
                title = "Chamadas e Reporte em 1 Toque",
                summary = "Sem permissão READ_CALL_LOG.",
                imageRes = R.drawable.img_manual_fraud_calls,
                imageCaption = "Diretório comunitário e chamadas recentes",
                bullets = listOf(
                    "Números fraudulentos conhecidos são bloqueados antes do toque.",
                    "Use a notificação pós-chamada ou Números → 'Chamadas recentes detectadas' → 'Reportar'."
                )
            ),
            ManualGuideSection(
                id = "faq",
                badge = "?",
                title = "Problemas Comuns e Privacidade",
                summary = "Soluções rápidas e permissões seguras.",
                bullets = listOf(
                    "Sem internet com DNS VPN: defina 'DNS Privado' do Android em Automático ou Desativado.",
                    "Navegador errado: escolha Chrome/Brave/Firefox em Ajustes → Escudos → Navegador preferido.",
                    "Privacidade total: o Mini-SWG nunca lê suas mensagens pessoais, chamadas ou senhas bancárias; toda a proteção é executada localmente no seu aparelho."
                )
            )
        )

        else -> listOf(
            ManualGuideSection(
                id = "install",
                badge = "1",
                title = "Instalación y Primer Arranque",
                summary = "Cero claves API · Compatible con Android 8 a 16.",
                imageRes = R.drawable.img_manual_dashboard,
                imageCaption = "Panel Principal: métricas en vivo y estado de los 5 escudos",
                bullets = listOf(
                    "Descarga o instala el APK oficial proporcionado por INSE EIRL. Si el sistema Android lo solicita, autoriza 'Instalar apps desconocidas' únicamente durante la instalación.",
                    "Al abrir Mini-SWG por primera vez, se sincronizan automáticamente las vulnerabilidades Zero-Day (CISA KEV) y se programa una actualización automática cada 6 horas.",
                    "No necesitas crear cuentas externas ni escribir API keys (VirusTotal, Abuse.ch, OTX ni WHOIS).",
                    "Opcional: en la pestaña Números, inicia sesión con Google para consultar y reportar teléfonos fraudulentos con otros usuarios."
                ),
                exampleBox = "Verificación rápida" to "En el Panel Principal verás 'Protección Autónoma' con el contador de escudos (0/5 → 5/5) y los dominios maliciosos en caché."
            ),
            ManualGuideSection(
                id = "levels",
                badge = "2",
                title = "Configuración por Niveles de Conocimiento",
                summary = "Básico (2 min) · Intermedio (5 min) · Avanzado (10 min).",
                imageRes = R.drawable.img_manual_shields,
                imageCaption = "Ajustes → Escudos: idioma, navegador preferido, spam y persistencia",
                bullets = listOf(
                    "NIVEL BÁSICO (2 min): Permite 'Alertas locales', activa 'Escudo de Enlaces al pulsar' (puedes elegir Mini-SWG como navegador por defecto) y selecciona tu 'Navegador preferido' (Chrome, Brave, Firefox) para que no se abra Mi Browser.",
                    "NIVEL INTERMEDIO (5 min): Activa 'Escudo de llamadas (Vishing)' y 'Escudo SMS, Correo y Chat'. Si quieres cobertura extra, activa 'Listas públicas de llamadas spam (opcional)' (FTC DNC Top 5,000 + AI-Number-Blocklist).",
                    "NIVEL AVANZADO (10 min): Activa 'Filtro DNS Local (VPN sin servidor)'. En 'Inicio automático y persistencia', entra a 'VPN siempre activa' (Android 15/16) para que el escudo arranque solo al encender el móvil y pon 'Batería sin restricción'."
                ),
                exampleBox = "Consejo Anti-Cierre (Xiaomi / Samsung)" to "1. En Ajustes → Escudos pulsa 'Inicio automático y multitarea' y autorízalo.\n2. En apps recientes, mantén pulsada Mini-SWG y activa el Candado 🔒 para que el limpiador de memoria nunca la mate.\n3. Activa 'VPN siempre activa' en ajustes de red para blindaje continuo a nivel de sistema."
            ),
            ManualGuideSection(
                id = "links",
                badge = "3",
                title = "Ejemplos de Uso Diario (Enlaces, SMS y Correo)",
                summary = "Sin copiar, pegar ni escribir nada manualmente.",
                imageRes = R.drawable.img_manual_link_guard,
                imageCaption = "Escudo de Enlaces bloqueando una web de phishing antes de abrirse",
                bullets = listOf(
                    "Enlaces acortados (bit.ly, tinyurl): Mini-SWG los expande, quita rastreadores (utm_*, fbclid, gclid) y comprueba listas negras + heurística Zero-Day antes de abrir tu navegador.",
                    "Apps verificadas: si pulsas un enlace seguro de YouTube, Google Maps o Spotify, se abre directo en su app nativa.",
                    "Descargas y logins peligrosos: alerta siempre antes de bajar archivos .apk, .exe, .msi, .iso o abrir formularios HTTP sin candado.",
                    "Correos sospechosos: pulsa Compartir → 'Analizar con Mini-SWG' (o selecciona texto → 'Verificar en Mini-SWG') para revisar suplantación de marca, SPF/DMARC y enlaces ocultos."
                ),
                exampleBox = "Ejemplo real: SMS de paquete retenido" to "Mensaje: \"Correos: paga 2.99€ para liberar tu envío: https://bit.ly/demo\"\n1) El Escudo de Notificaciones alerta sin guardar tu SMS ni OTP.\n2) Al pulsar el link, Mini-SWG muestra: Destino real correos-pago-falso.xyz (95/100 CRÍTICO).\n3) Pulsas 'Volver (Recomendado)' y evitas el fraude."
            ),
            ManualGuideSection(
                id = "dns",
                badge = "4",
                title = "Cómo funciona el Filtro DNS Local (VPN)",
                summary = "Protege todas las apps sin afectar tu banca ni velocidad.",
                imageRes = R.drawable.img_manual_dns_vpn,
                imageCaption = "Esquema del Filtro DNS Local (solo enruta consultas a 10.111.222.2)",
                bullets = listOf(
                    "Solo envía consultas de nombres de dominio (DNS) al escudo local 10.111.222.2. Tu tráfico web, bancario, fotos y vídeos pasan directo por tu red normal.",
                    "Si el dominio es phishing o malware, devuelve NXDOMAIN (bloqueo inmediato). Si es seguro, resuelve mediante Quad9 (9.9.9.9) o Cloudflare (1.1.1.1).",
                    "Si una red Wi-Fi bloquea UDP/53, el sistema cambia automáticamente al DNS de tu propia red o a DNS-over-HTTPS (puerto 443)."
                )
            ),
            ManualGuideSection(
                id = "calls",
                badge = "5",
                title = "Llamadas, Spam Público y Reporte en 1 Toque",
                summary = "Bloqueo vishing y reporte post-llamada sin READ_CALL_LOG.",
                imageRes = R.drawable.img_manual_fraud_calls,
                imageCaption = "Pestaña Números: llamadas recientes y directorio comunitario",
                bullets = listOf(
                    "Antes de sonar, el Escudo de Llamadas cruza el número con la base comunitaria, las listas públicas opcionales (FTC + AI-Number-Blocklist) y la verificación STIR/SHAKEN del operador.",
                    "Cuando te llama un número desconocido, recibirás una notificación discreta '¿Era spam o estafa?' que abre el reporte ya rellenado en 1 toque.",
                    "También puedes entrar después a la pestaña Números → 'Llamadas recientes detectadas' y pulsar 'Reportar' (o Compartir el número desde la app Teléfono).",
                    "El botón '+1 Confirmar' ayuda a validar reportes de otros usuarios para mejorar la protección colectiva."
                )
            ),
            ManualGuideSection(
                id = "faq",
                badge = "?",
                title = "Solución de Problemas, Privacidad y Glosario",
                summary = "Respuestas claras y términos explicados para principiantes.",
                bullets = listOf(
                    "No cargan páginas con Filtro DNS Local: entra en Ajustes de Android → Red → DNS privado y ponlo en 'Automático' o 'Desactivado'; luego apaga y enciende el Filtro DNS.",
                    "Se abre Mi Browser en vez de Chrome/Brave: ve a Ajustes → Escudos → Navegador preferido y elige tu navegador (o 'Preguntar siempre').",
                    "Privacidad garantizada: Mini-SWG nunca lee tus mensajes privados, llamadas ni contraseñas bancarias; toda la protección se ejecuta de manera 100% local en tu teléfono.",
                    "Glosario rápido: Phishing = web falsa para robar claves · Smishing = estafa por SMS · Vishing = estafa por llamada · E.164 = formato telefónico internacional (+34...) · Zero-Day/CVE = fallo de seguridad reciente · STIR/SHAKEN = firma del operador contra números falsificados."
                )
            )
        )
    }
}

@Composable
fun ManualDialog(
    currentLanguage: AppLanguage,
    onDismiss: () -> Unit,
    onOpenLanguagePicker: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = "Manual Mini-SWG",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ManualContentSection(
                    currentLanguage = currentLanguage,
                    onOpenLanguagePicker = onOpenLanguagePicker
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text(stringResource(R.string.cd_close))
            }
        }
    )
}
