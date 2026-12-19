package com.example.ui.components

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.autonomous.AutonomousSettings
import com.example.data.autonomous.AutonomousThreatCache
import com.example.data.autonomous.MiniSwgDnsVpnService
import com.example.data.autonomous.ShieldStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalSwgColors
import com.example.ui.theme.SwgDanger
import com.example.ui.theme.SwgInfo
import com.example.ui.theme.SwgPrimary
import com.example.ui.theme.SwgSuccess
import com.example.ui.theme.SwgWarning

@Composable
fun AutonomousProtectionCard(
    shieldStatus: ShieldStatus,
    autonomousSettings: AutonomousSettings,
    onUpdateSettings: (AutonomousSettings) -> Unit,
    onRefreshStatus: () -> Unit,
    showAdvancedToggles: Boolean,
    onOpenFullSettings: (() -> Unit)? = null,
    onSyncPublicSpam: (() -> Unit)? = null,
    isSyncingPublicSpam: Boolean = false,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    val context = LocalContext.current
    var showListenerDisclosure by remember { mutableStateOf(false) }
    var showBrowserDisclosure by remember { mutableStateOf(false) }
    var showVpnDisclosure by remember { mutableStateOf(false) }
    var showBrowserPicker by remember { mutableStateOf(false) }
    val preferredBrowserLabel = remember(autonomousSettings.preferredBrowserPackage) {
        AutonomousThreatCache.getPreferredBrowserLabel(context, autonomousSettings.preferredBrowserPackage)
    }

    val callRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { onRefreshStatus() }

    val browserRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { onRefreshStatus() }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            AutonomousThreatCache.setDnsVpnDesired(context, true)
            val startIntent = Intent(context, MiniSwgDnsVpnService::class.java).apply {
                action = MiniSwgDnsVpnService.ACTION_START
            }
            ContextCompat.startForegroundService(context, startIntent)
        }
        onRefreshStatus()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { onRefreshStatus() }

    val activeShieldsCount = listOf(
        shieldStatus.callScreeningEnabled,
        shieldStatus.notificationAccessEnabled,
        shieldStatus.browserLinkGuardEnabled,
        shieldStatus.dnsVpnActive,
        shieldStatus.notificationsPermissionGranted
    ).count { it }

    SwgCard(modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (activeShieldsCount >= 3) swg.successBg else swg.primaryLight),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = "Protección autónoma",
                            tint = if (activeShieldsCount >= 3) swg.success else SwgPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Protección Autónoma",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append("$activeShieldsCount/5 escudos · ${formatNumberDot(shieldStatus.cachedDomainsCount)} dom.")
                                if (shieldStatus.dnsBlockedCount > 0) {
                                    append(" · ${shieldStatus.dnsBlockedCount} bloq. DNS")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = when {
                        activeShieldsCount == 5 -> swg.successBg
                        activeShieldsCount >= 2 -> swg.infoBg
                        else -> swg.warningBg
                    }
                ) {
                    Text(
                        text = when {
                            activeShieldsCount == 5 -> "Máxima"
                            activeShieldsCount >= 2 -> "Activa"
                            else -> "Config."
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = when {
                            activeShieldsCount == 5 -> swg.success
                            activeShieldsCount >= 2 -> swg.info
                            else -> swg.warning
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            HorizontalDivider(color = swg.border)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ShieldRow(
                    icon = Icons.Outlined.Link,
                    iconTint = SwgPrimary,
                    title = "Escudo de Enlaces al pulsar",
                    description = "Bloquea phishing y descargas peligrosas. Destino seguro → $preferredBrowserLabel.",
                    enabled = shieldStatus.browserLinkGuardEnabled,
                    actionLabel = if (shieldStatus.browserLinkGuardEnabled) "Activo" else "Activar",
                    testTag = "activate_link_guard_button",
                    onAction = {
                        if (shieldStatus.browserLinkGuardEnabled) {
                            runCatching {
                                browserRoleLauncher.launch(AutonomousThreatCache.createBrowserRoleRequestIntent(context))
                            }
                        } else {
                            showBrowserDisclosure = true
                        }
                    }
                )

                ShieldRow(
                    icon = Icons.Outlined.Dns,
                    iconTint = SwgDanger,
                    title = "Filtro DNS Local (VPN sin servidor)",
                    description = "Bloquea dominios maliciosos en todas las apps y WebViews sin enviar tu tráfico web a terceros.",
                    enabled = shieldStatus.dnsVpnActive,
                    actionLabel = if (shieldStatus.dnsVpnActive) "Apagar" else "Activar",
                    testTag = "activate_dns_vpn_button",
                    onAction = {
                        if (shieldStatus.dnsVpnActive) {
                            AutonomousThreatCache.setDnsVpnDesired(context, false)
                            val stopIntent = Intent(context, MiniSwgDnsVpnService::class.java).apply {
                                action = MiniSwgDnsVpnService.ACTION_STOP
                            }
                            runCatching { context.startService(stopIntent) }
                            onRefreshStatus()
                        } else {
                            showVpnDisclosure = true
                        }
                    }
                )

                ShieldRow(
                    icon = Icons.Outlined.PhoneInTalk,
                    iconTint = SwgSuccess,
                    title = "Escudo de llamadas (Vishing)",
                    description = "Filtra y bloquea números fraudulentos y STIR/SHAKEN fallidos antes de sonar.",
                    enabled = shieldStatus.callScreeningEnabled,
                    actionLabel = if (shieldStatus.callScreeningEnabled) "Activo" else "Activar",
                    testTag = "activate_call_shield_button",
                    onAction = {
                        val intent = AutonomousThreatCache.createCallScreeningRequestIntent(context)
                        if (intent != null) {
                            runCatching { callRoleLauncher.launch(intent) }
                        }
                    }
                )

                ShieldRow(
                    icon = Icons.Outlined.NotificationsActive,
                    iconTint = SwgInfo,
                    title = "Escudo SMS, Correo y Chat",
                    description = "Analiza notificaciones entrantes en el dispositivo sin guardar textos ni códigos OTP.",
                    enabled = shieldStatus.notificationAccessEnabled,
                    actionLabel = if (shieldStatus.notificationAccessEnabled) "Ajustar" else "Activar",
                    testTag = "activate_notification_shield_button",
                    onAction = {
                        if (shieldStatus.notificationAccessEnabled) {
                            runCatching {
                                context.startActivity(AutonomousThreatCache.createNotificationAccessIntent())
                            }
                        } else {
                            showListenerDisclosure = true
                        }
                    }
                )

                ShieldRow(
                    icon = Icons.Outlined.NotificationsNone,
                    iconTint = SwgWarning,
                    title = "Alertas locales instantáneas",
                    description = "Avisa en pantalla al detectar llamadas, smishing o enlaces bloqueados.",
                    enabled = shieldStatus.notificationsPermissionGranted,
                    actionLabel = if (shieldStatus.notificationsPermissionGranted) "Activo" else "Permitir",
                    testTag = "activate_local_alerts_button",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !shieldStatus.notificationsPermissionGranted
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            runCatching {
                                context.startActivity(
                                    AutonomousThreatCache.createAppNotificationSettingsIntent(context)
                                )
                            }
                        }
                    }
                )

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = swg.surfaceHover.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = SwgInfo,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Sin READ_SMS, READ_CALL_LOG ni AccessibilityService. Los enlaces seguros pasan directo a tu navegador.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (showAdvancedToggles) {
                    HorizontalDivider(color = swg.border)
                    Text(
                        text = "Comportamiento automático",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )

                    ToggleRow(
                        title = "Abrir enlaces y teléfonos seguros sin preguntar",
                        subtitle = "Solo te interrumpe si detecta riesgo o fraude",
                        checked = autonomousSettings.autoOpenSafeLinks,
                        testTag = "toggle_auto_open_safe_links",
                        onCheckedChange = {
                            onUpdateSettings(autonomousSettings.copy(autoOpenSafeLinks = it))
                        }
                    )
                    ShieldRow(
                        icon = Icons.Outlined.OpenInBrowser,
                        iconTint = SwgPrimary,
                        title = "Navegador preferido",
                        description = "Actual: $preferredBrowserLabel (evita que se abra el navegador Mi u otro no deseado).",
                        enabled = autonomousSettings.preferredBrowserPackage.isNotBlank(),
                        actionLabel = "Elegir",
                        testTag = "select_preferred_browser_button",
                        onAction = { showBrowserPicker = true }
                    )
                    ToggleRow(
                        title = "Limpiar rastreadores de URLs",
                        subtitle = "Elimina parámetros utm_*, fbclid, gclid, igsh al pulsar enlaces",
                        checked = autonomousSettings.stripUrlTrackers,
                        testTag = "toggle_strip_trackers",
                        onCheckedChange = {
                            onUpdateSettings(autonomousSettings.copy(stripUrlTrackers = it))
                        }
                    )
                    ToggleRow(
                        title = "Usar Quad9 (9.9.9.9) en Filtro DNS",
                        subtitle = "Protección extra gratuita anti-malware (off = Cloudflare 1.1.1.1)",
                        checked = autonomousSettings.useQuad9Dns,
                        testTag = "toggle_use_quad9",
                        onCheckedChange = {
                            onUpdateSettings(autonomousSettings.copy(useQuad9Dns = it))
                        }
                    )
                    ToggleRow(
                        title = "Bloquear dominios phishing nuevos (Zero-Day DNS)",
                        subtitle = "Detiene suplantaciones punycode/TLD peligroso aunque no estén aún en listas",
                        checked = autonomousSettings.dnsHeuristicBlocking,
                        testTag = "toggle_dns_heuristics",
                        onCheckedChange = {
                            onUpdateSettings(autonomousSettings.copy(dnsHeuristicBlocking = it))
                        }
                    )
                    ToggleRow(
                        title = "Auto-analizar SMS y mensajería",
                        subtitle = "WhatsApp, SMS/RCS, Telegram, Signal y Messenger",
                        checked = autonomousSettings.autoScanSms,
                        testTag = "toggle_auto_scan_sms",
                        onCheckedChange = {
                            onUpdateSettings(autonomousSettings.copy(autoScanSms = it))
                        }
                    )
                    ToggleRow(
                        title = "Auto-analizar notificaciones de correo",
                        subtitle = "Gmail, Outlook, Proton Mail, Yahoo y clientes email",
                        checked = autonomousSettings.autoScanEmail,
                        testTag = "toggle_auto_scan_email",
                        onCheckedChange = {
                            onUpdateSettings(autonomousSettings.copy(autoScanEmail = it))
                        }
                    )
                    ToggleRow(
                        title = "Rechazar llamadas fraudulentas conocidas",
                        subtitle = "Bloquea automáticamente números del directorio comunitario",
                        checked = autonomousSettings.autoBlockFraudCalls,
                        testTag = "toggle_auto_block_calls",
                        onCheckedChange = {
                            onUpdateSettings(autonomousSettings.copy(autoBlockFraudCalls = it))
                        }
                    )
                    ToggleRow(
                        title = "Silenciar llamadas con STIR/SHAKEN fallido",
                        subtitle = "Reduce riesgo de Caller ID falsificado por operador",
                        checked = autonomousSettings.autoSilenceUnverifiedCalls,
                        testTag = "toggle_silence_unverified_calls",
                        onCheckedChange = {
                            onUpdateSettings(autonomousSettings.copy(autoSilenceUnverifiedCalls = it))
                        }
                    )
                    ToggleRow(
                        title = "Listas públicas de llamadas spam (opcional)",
                        subtitle = buildString {
                            append("FTC DNC Top 5,000 + AI-Number-Blocklist (sin API key)")
                            if (shieldStatus.publicSpamNumbersCount > 0) {
                                append(" · ${formatNumberDot(shieldStatus.publicSpamNumbersCount)} núm.")
                            }
                        },
                        checked = autonomousSettings.enablePublicSpamPhoneFeeds,
                        testTag = "toggle_public_spam_feeds",
                        onCheckedChange = {
                            onUpdateSettings(autonomousSettings.copy(enablePublicSpamPhoneFeeds = it))
                        }
                    )
                    if (autonomousSettings.enablePublicSpamPhoneFeeds && onSyncPublicSpam != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (shieldStatus.publicSpamLastSyncMillis > 0L) {
                                    "En caché: ${formatNumberDot(shieldStatus.publicSpamNumbersCount)} números públicos"
                                } else {
                                    "Sin descargar aún · pulsa Sincronizar"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = onSyncPublicSpam,
                                enabled = !isSyncingPublicSpam,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("sync_public_spam_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(if (isSyncingPublicSpam) "Sincronizando…" else "Sincronizar")
                            }
                        }
                    }
                    ToggleRow(
                        title = "Aviso rápido tras llamada para reportar",
                        subtitle = "Notificación discreta en llamadas desconocidas para reportar en 1 toque (sin READ_CALL_LOG)",
                        checked = autonomousSettings.postCallReportNotification,
                        testTag = "toggle_post_call_report",
                        onCheckedChange = {
                            onUpdateSettings(autonomousSettings.copy(postCallReportNotification = it))
                        }
                    )

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Sensibilidad de alerta (umbral mínimo)",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = "${autonomousSettings.minAlertScore}/100",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = autonomousSettings.minAlertScore.toFloat(),
                            onValueChange = {
                                onUpdateSettings(autonomousSettings.copy(minAlertScore = it.toInt()))
                            },
                            valueRange = 25f..85f,
                            steps = 11,
                            modifier = Modifier.testTag("slider_min_alert_score")
                        )
                    }

                    HorizontalDivider(color = swg.border)
                    Text(
                        text = "Inicio automático y persistencia",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )

                    ToggleRow(
                        title = "Reanudar Filtro DNS al reiniciar",
                        subtitle = "Intenta reactivar el escudo DNS y reprogramar listas tras encender o actualizar la app",
                        checked = autonomousSettings.autoStartOnBoot,
                        testTag = "toggle_auto_start_boot",
                        onCheckedChange = {
                            onUpdateSettings(autonomousSettings.copy(autoStartOnBoot = it))
                        }
                    )

                    ShieldRow(
                        icon = Icons.Outlined.VpnLock,
                        iconTint = SwgPrimary,
                        title = "VPN siempre activa (Android 15/16)",
                        description = "Activa \"VPN siempre activa\" en Ajustes → Mini-SWG para que Android la inicie sin restricciones al arrancar.",
                        enabled = false,
                        actionLabel = "Ajustes",
                        testTag = "open_always_on_vpn_button",
                        onAction = {
                            runCatching {
                                context.startActivity(AutonomousThreatCache.createVpnSettingsIntent())
                            }
                        }
                    )

                    ShieldRow(
                        icon = Icons.Outlined.BatteryChargingFull,
                        iconTint = SwgSuccess,
                        title = if (shieldStatus.batteryUnrestricted) {
                            "Batería: Sin restricción"
                        } else {
                            "Batería: Optimizado"
                        },
                        description = "Evita que Android suspenda el sincronizador de listas o el escudo DNS en segundo plano.",
                        enabled = shieldStatus.batteryUnrestricted,
                        actionLabel = if (shieldStatus.batteryUnrestricted) "Activo" else "Ajustar",
                        testTag = "open_battery_settings_button",
                        onAction = {
                            runCatching {
                                context.startActivity(
                                    AutonomousThreatCache.createBatteryOptimizationSettingsIntent()
                                )
                            }
                        }
                    )

                    ShieldRow(
                        icon = Icons.Outlined.Lock,
                        iconTint = SwgPrimary,
                        title = "Inicio automático y multitarea (Xiaomi / Samsung)",
                        description = "Abre los permisos del fabricante para permitir que Mini-SWG arranque solo y no sea cerrado por optimizadores de memoria.",
                        enabled = false,
                        actionLabel = "Ajustar",
                        testTag = "open_autostart_settings_button",
                        onAction = {
                            runCatching {
                                context.startActivity(
                                    AutonomousThreatCache.createAutostartSettingsIntent(context)
                                )
                            }
                        }
                    )

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = swg.surfaceHover.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = SwgSuccess,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Blindaje Anti-Cierre Permanente",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "Para asegurar que el sistema nunca mate los escudos de seguridad:\n• Candado en multitarea: En la vista de apps recientes, mantén pulsada Mini-SWG y pulsa el Candado 🔒.\n• VPN siempre activa: En Ajustes de Android → VPN, activa \"VPN siempre activa\" para que el kernel de Android la mantenga viva de forma ininterrumpida.\n• Los servicios cuentan con autoreanimación y vigilancia periódica activa.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (onOpenFullSettings != null) {
                    TextButton(
                        onClick = onOpenFullSettings,
                        modifier = Modifier
                            .align(Alignment.End)
                            .height(48.dp)
                            .testTag("open_shields_settings_button")
                    ) {
                        Text("Configurar reglas autónomas")
                    }
                }
            }
        }
    }

    if (showBrowserPicker) {
        val installedBrowsers = remember { AutonomousThreatCache.queryInstalledBrowsers(context) }
        val currentSelection = autonomousSettings.preferredBrowserPackage
        AlertDialog(
            onDismissRequest = { showBrowserPicker = false },
            title = { Text("Elegir navegador preferido") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Después de verificar que un enlace es seguro, Mini-SWG lo abrirá en el navegador que elijas aquí (las apps nativas como YouTube o Maps seguirán abriendo en su app).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    BrowserOptionRow(
                        label = "Automático (Chrome / Brave / Firefox)",
                        selected = currentSelection.isEmpty(),
                        testTag = "browser_option_auto",
                        onClick = {
                            onUpdateSettings(autonomousSettings.copy(preferredBrowserPackage = ""))
                            showBrowserPicker = false
                        }
                    )
                    BrowserOptionRow(
                        label = "Preguntar siempre al abrir",
                        selected = currentSelection == AutonomousThreatCache.PREFERRED_BROWSER_ASK,
                        testTag = "browser_option_ask",
                        onClick = {
                            onUpdateSettings(
                                autonomousSettings.copy(
                                    preferredBrowserPackage = AutonomousThreatCache.PREFERRED_BROWSER_ASK
                                )
                            )
                            showBrowserPicker = false
                        }
                    )
                    if (installedBrowsers.isNotEmpty()) {
                        HorizontalDivider(
                            color = swg.border,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        installedBrowsers.forEach { browser ->
                            BrowserOptionRow(
                                label = browser.label,
                                subtitle = browser.packageName,
                                selected = currentSelection == browser.packageName,
                                testTag = "browser_option_${browser.packageName.replace('.', '_')}",
                                onClick = {
                                    onUpdateSettings(
                                        autonomousSettings.copy(preferredBrowserPackage = browser.packageName)
                                    )
                                    showBrowserPicker = false
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showBrowserPicker = false },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Cerrar")
                }
            }
        )
    }

    if (showBrowserDisclosure) {
        AlertDialog(
            onDismissRequest = { showBrowserDisclosure = false },
            title = { Text("Escudo de Enlaces al pulsar") },
            text = {
                Text(
                    "Android te permitirá elegir Mini-SWG como gestor predeterminado de enlaces (Navegador). " +
                        "Cada vez que pulses un link en Gmail, WhatsApp, SMS o un PDF, Mini-SWG lo desacorta, " +
                        "quita rastreadores y comprueba si es phishing. Si es seguro, lo abre automáticamente " +
                        "en Chrome, Firefox o tu navegador habitual sin preguntarte."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBrowserDisclosure = false
                        runCatching {
                            browserRoleLauncher.launch(AutonomousThreatCache.createBrowserRoleRequestIntent(context))
                        }
                    },
                    modifier = Modifier.testTag("confirm_browser_disclosure_button")
                ) {
                    Text("Activar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBrowserDisclosure = false }) { Text("Cancelar") }
            }
        )
    }

    if (showVpnDisclosure) {
        AlertDialog(
            onDismissRequest = { showVpnDisclosure = false },
            title = { Text("Divulgación del Filtro DNS Local (VPN)") },
            text = {
                Text(
                    "Para proteger todas las apps (incluyendo navegadores internos y clientes de correo), " +
                        "Mini-SWG crea una interfaz VPN local que intercepta ÚNICAMENTE consultas DNS (nombres de dominio). " +
                        "No enruta tu tráfico web, bancario ni tus contraseñas por ningún servidor remoto. " +
                        "Los dominios maliciosos se bloquean localmente y el resto se resuelve mediante " +
                        if (autonomousSettings.useQuad9Dns) "Quad9 (9.9.9.9)." else "Cloudflare (1.1.1.1)."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showVpnDisclosure = false
                        val prepareIntent = VpnService.prepare(context)
                        if (prepareIntent != null) {
                            vpnPermissionLauncher.launch(prepareIntent)
                        } else {
                            AutonomousThreatCache.setDnsVpnDesired(context, true)
                            val startIntent = Intent(context, MiniSwgDnsVpnService::class.java).apply {
                                action = MiniSwgDnsVpnService.ACTION_START
                            }
                            ContextCompat.startForegroundService(context, startIntent)
                            onRefreshStatus()
                        }
                    },
                    modifier = Modifier.testTag("confirm_vpn_disclosure_button")
                ) {
                    Text("Aceptar y activar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showVpnDisclosure = false }) { Text("Cancelar") }
            }
        )
    }

    if (showListenerDisclosure) {
        AlertDialog(
            onDismissRequest = { showListenerDisclosure = false },
            title = { Text("Privacidad del Escudo de Notificaciones") },
            text = {
                Text(
                    "Android te pedirá activar el acceso a notificaciones para Mini-SWG. " +
                        "El análisis de SMS, correos y enlaces ocurre estrictamente en la memoria de este teléfono: " +
                        "no se guardan ni se suben cuerpos de mensajes ni códigos OTP. " +
                        "Solo se registra el dominio sospechoso, la puntuación de riesgo y un hash SHA-256 anónimo."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showListenerDisclosure = false
                        runCatching {
                            context.startActivity(AutonomousThreatCache.createNotificationAccessIntent())
                        }
                    },
                    modifier = Modifier.testTag("confirm_listener_disclosure_button")
                ) {
                    Text("Abrir Ajustes")
                }
            },
            dismissButton = {
                TextButton(onClick = { showListenerDisclosure = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun ShieldRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    description: String,
    enabled: Boolean,
    actionLabel: String,
    testTag: String,
    onAction: () -> Unit
) {
    val swg = LocalSwgColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = swg.surfaceHover.copy(alpha = 0.65f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (enabled) swg.successBg else iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = if (enabled) swg.success else iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            if (enabled) {
                OutlinedButton(
                    onClick = onAction,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag(testTag),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(actionLabel)
                }
            } else {
                Button(
                    onClick = onAction,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag(testTag),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun BrowserOptionRow(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
