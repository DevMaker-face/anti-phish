package com.example.ui.screens

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.BuildConfig
import com.example.R
import com.example.data.autonomous.AutonomousSettings
import com.example.data.autonomous.AutonomousThreatCache
import com.example.data.i18n.AppLanguage
import com.example.data.i18n.AppLocaleHelper
import com.example.data.model.DnsConfig
import com.example.data.model.TlsConfig
import com.example.ui.auth.onGoogleSignInClicked
import com.example.ui.auth.performSignOut
import com.example.ui.components.AiPolicySummaryPills
import com.example.ui.components.AutonomousProtectionCard
import com.example.ui.components.PageHeader
import com.example.ui.components.SwgCard
import com.example.ui.theme.LocalSwgColors
import com.example.ui.viewmodel.MiniSwgUiState
import com.example.ui.viewmodel.ToastMessage
import com.google.firebase.auth.FirebaseUser

/**
 * Streamlined AI-first Config screen:
 *  1. AI-managed policy summary + 1-tap navigation to Radar IA.
 *  2. Android OS Permissions & Roles (cannot be granted by AI — requires explicit user consent).
 *  3. Essentials: Language, Google Account (for community directory), and OTA Updates.
 *  4. Collapsed-by-default Manual Override drawer preserving full granular DNS/TLS/shield controls.
 */
@Composable
fun ConfigScreen(
    state: MiniSwgUiState,
    currentUser: FirebaseUser?,
    initialTab: String = "shields",
    onSaveDns: (DnsConfig) -> Unit,
    onSaveTls: (TlsConfig) -> Unit,
    onUpdateAutonomousSettings: (AutonomousSettings) -> Unit,
    onRefreshAutonomousStatus: () -> Unit,
    onSyncPublicSpam: () -> Unit,
    onSaveOtaSources: (githubRepo: String, driveUrl: String, autoCheck: Boolean) -> Unit,
    onCheckOtaNow: () -> Unit,
    onOpenOtaDialog: () -> Unit,
    onOpenAiRadar: () -> Unit = {},
    onToast: (ToastMessage) -> Unit,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var isAuthLoading by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showOtaSources by rememberSaveable { mutableStateOf(false) }
    var showManualOverride by rememberSaveable {
        mutableStateOf(initialTab == "dns" || initialTab == "tls")
    }

    val currentLanguage = remember(state.autonomousSettings.appLanguageTag) {
        AppLanguage.fromTag(state.autonomousSettings.appLanguageTag)
    }

    var dnsEnabled by rememberSaveable { mutableStateOf(state.settings.dns.enabled) }
    var dnsUpstream by rememberSaveable { mutableStateOf(state.settings.dns.upstreamDns.joinToString("\n")) }
    var dnsThreshold by rememberSaveable { mutableStateOf(state.settings.dns.blockThreshold.toString()) }
    var dnsWhitelist by rememberSaveable { mutableStateOf(state.settings.dns.whitelist.joinToString("\n")) }

    var tlsStrict by rememberSaveable { mutableStateOf(state.settings.tls.strictCertCheck) }
    var tlsPinning by rememberSaveable { mutableStateOf(state.settings.tls.pinningExceptions.joinToString("\n")) }

    var otaAutoCheck by rememberSaveable { mutableStateOf(state.autonomousSettings.autoCheckOtaUpdates) }
    var otaGithubRepo by rememberSaveable {
        mutableStateOf(state.autonomousSettings.otaGithubRepo.ifBlank { BuildConfig.DEFAULT_OTA_GITHUB_REPO })
    }
    var otaDriveUrl by rememberSaveable {
        mutableStateOf(state.autonomousSettings.otaDriveUrl.ifBlank { BuildConfig.DEFAULT_OTA_DRIVE_URL })
    }

    LaunchedEffect(state.settings) {
        dnsEnabled = state.settings.dns.enabled
        dnsUpstream = state.settings.dns.upstreamDns.joinToString("\n")
        dnsThreshold = state.settings.dns.blockThreshold.toString()
        dnsWhitelist = state.settings.dns.whitelist.joinToString("\n")
        tlsStrict = state.settings.tls.strictCertCheck
        tlsPinning = state.settings.tls.pinningExceptions.joinToString("\n")
    }

    LaunchedEffect(
        state.autonomousSettings.otaGithubRepo,
        state.autonomousSettings.otaDriveUrl,
        state.autonomousSettings.autoCheckOtaUpdates
    ) {
        otaAutoCheck = state.autonomousSettings.autoCheckOtaUpdates
        if (state.autonomousSettings.otaGithubRepo.isNotBlank()) {
            otaGithubRepo = state.autonomousSettings.otaGithubRepo
        }
        if (state.autonomousSettings.otaDriveUrl.isNotBlank()) {
            otaDriveUrl = state.autonomousSettings.otaDriveUrl
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            PageHeader(
                title = stringResource(R.string.config_title),
                subtitle = stringResource(R.string.config_subtitle)
            )
        }

        // 1. AI-managed active defense policy summary
        item {
            SwgCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Política gestionada por IA",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "Umbrales, DNS, TLS y filtros se ajustan desde el Radar IA.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    AiPolicySummaryPills(
                        settings = state.autonomousSettings,
                        tlsStrictEnabled = state.settings.tls.strictCertCheck
                    )
                    Button(
                        onClick = onOpenAiRadar,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("config_open_ai_radar_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Configurar con IA en Radar")
                    }
                }
            }
        }

        // 2. Android OS Permissions & Roles (manual consent required by OS)
        item {
            AutonomousProtectionCard(
                shieldStatus = state.shieldStatus,
                autonomousSettings = state.autonomousSettings,
                onUpdateSettings = onUpdateAutonomousSettings,
                onRefreshStatus = onRefreshAutonomousStatus,
                showAdvancedToggles = false,
                onSyncPublicSpam = onSyncPublicSpam,
                isSyncingPublicSpam = state.isSyncingPublicSpam
            )
        }

        // 3. Essentials: Language + Google Account
        item {
            SwgCard {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.language_row_title),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = currentLanguage.nativeLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { showLanguageDialog = true },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("select_language_button"),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(stringResource(R.string.language_change_btn))
                        }
                    }
                    HorizontalDivider(color = swg.border)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AccountCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentUser?.displayName ?: "Cuenta Google (Comunidad)",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = currentUser?.email ?: "Conéctate para reportar números fraudulentos",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (currentUser != null) {
                            OutlinedButton(
                                onClick = {
                                    performSignOut(credentialManager, scope) {
                                        onToast(ToastMessage(title = "Sesión cerrada", message = "Desconectado de Google", type = "info"))
                                    }
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("sign_out_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Salir")
                            }
                        } else {
                            Button(
                                onClick = {
                                    isAuthLoading = true
                                    onGoogleSignInClicked(
                                        context = context,
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onAuthSuccess = {
                                            isAuthLoading = false
                                            onToast(ToastMessage(title = "Sesión iniciada", message = "Conectado con Google", type = "success"))
                                        },
                                        onAuthError = { msg ->
                                            isAuthLoading = false
                                            onToast(ToastMessage(title = "Error de acceso", message = msg, type = "error"))
                                        },
                                        onAuthCancelled = { isAuthLoading = false }
                                    )
                                },
                                enabled = !isAuthLoading,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("config_google_sign_in_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                if (isAuthLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                } else {
                                    Icon(Icons.Outlined.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Acceder")
                            }
                        }
                    }
                }
            }
        }

        // 4. Compact OTA Updates Card
        item {
            SwgCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.ota_card_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        state.availableOtaRelease?.let { update ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = swg.infoBg,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clickable { onOpenOtaDialog() }
                                    .testTag("ota_available_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = update.formattedVersion,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = swg.info
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onCheckOtaNow,
                            enabled = !state.isCheckingOta,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("check_ota_now_button"),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            if (state.isCheckingOta) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.ota_checking_btn))
                            } else {
                                Text(stringResource(R.string.ota_check_now_btn))
                            }
                        }
                        OutlinedButton(
                            onClick = { showOtaSources = !showOtaSources },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("toggle_ota_sources_button"),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(if (showOtaSources) "Ocultar" else "Fuentes")
                        }
                    }

                    AnimatedVisibility(visible = showOtaSources) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HorizontalDivider(color = swg.border)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.ota_auto_check_title),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = otaAutoCheck,
                                    onCheckedChange = { checked ->
                                        otaAutoCheck = checked
                                        onSaveOtaSources(otaGithubRepo, otaDriveUrl, checked)
                                    },
                                    modifier = Modifier.testTag("toggle_auto_ota_updates")
                                )
                            }
                            OutlinedTextField(
                                value = otaGithubRepo,
                                onValueChange = { otaGithubRepo = it },
                                label = { Text(stringResource(R.string.ota_github_repo_label)) },
                                placeholder = { Text("inse-eirl/mini-swg") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ota_github_repo_input"),
                                shape = RoundedCornerShape(8.dp)
                            )
                            OutlinedTextField(
                                value = otaDriveUrl,
                                onValueChange = { otaDriveUrl = it },
                                label = { Text(stringResource(R.string.ota_drive_url_label)) },
                                placeholder = { Text("https://drive.google.com/file/d/.../view") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ota_drive_url_input"),
                                shape = RoundedCornerShape(8.dp)
                            )
                            OutlinedButton(
                                onClick = { onSaveOtaSources(otaGithubRepo, otaDriveUrl, otaAutoCheck) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("save_ota_sources_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(stringResource(R.string.ota_save_sources_btn))
                            }
                        }
                    }

                    state.otaCheckResult?.let { res ->
                        val statusText = when {
                            res.availableUpdate != null ->
                                "Disponible: ${res.availableUpdate.formattedVersion} en ${res.availableUpdate.source.displayName}"
                            !res.errorMessage.isNullOrBlank() -> res.errorMessage
                            else -> "Sin novedades · GitHub: ${res.githubLatest?.formattedVersion ?: "—"} · Drive: ${res.driveLatest?.formattedVersion ?: "—"}"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (res.availableUpdate != null) swg.info else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 5. Collapsed Manual Technical Override (preserves full underlying system logic for power users)
        item {
            SwgCard {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showManualOverride = !showManualOverride }
                            .padding(16.dp)
                            .testTag("config_manual_override_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = null,
                            tint = swg.mutedText,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.config_manual_override_title),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = stringResource(R.string.config_manual_override_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = if (showManualOverride) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (showManualOverride) "Contraer" else "Expandir",
                            tint = swg.mutedText
                        )
                    }

                    AnimatedVisibility(visible = showManualOverride) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 14.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            HorizontalDivider(color = swg.border)

                            AutonomousProtectionCard(
                                shieldStatus = state.shieldStatus,
                                autonomousSettings = state.autonomousSettings,
                                onUpdateSettings = onUpdateAutonomousSettings,
                                onRefreshStatus = onRefreshAutonomousStatus,
                                showAdvancedToggles = true,
                                onSyncPublicSpam = onSyncPublicSpam,
                                isSyncingPublicSpam = state.isSyncingPublicSpam
                            )

                            HorizontalDivider(color = swg.border)
                            Text(
                                text = "Motor DNS y Whitelist",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Análisis DNS sobre HTTPS activo", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = dnsEnabled,
                                    onCheckedChange = { dnsEnabled = it },
                                    modifier = Modifier.testTag("config_dns_enabled_switch")
                                )
                            }
                            OutlinedTextField(
                                value = dnsUpstream,
                                onValueChange = { dnsUpstream = it },
                                label = { Text("Servidores DNS de referencia (uno por línea)") },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth().testTag("config_dns_upstream_input"),
                                shape = RoundedCornerShape(8.dp)
                            )
                            OutlinedTextField(
                                value = dnsThreshold,
                                onValueChange = { dnsThreshold = it.filter { c -> c.isDigit() } },
                                label = { Text("Umbral de bloqueo (0-100)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("config_dns_threshold_input"),
                                shape = RoundedCornerShape(8.dp)
                            )
                            OutlinedTextField(
                                value = dnsWhitelist,
                                onValueChange = { dnsWhitelist = it },
                                label = { Text("Whitelist (dominios confiables)") },
                                minLines = 3,
                                maxLines = 6,
                                modifier = Modifier.fillMaxWidth().testTag("config_dns_whitelist_input"),
                                shape = RoundedCornerShape(8.dp)
                            )
                            Button(
                                onClick = {
                                    onSaveDns(
                                        DnsConfig(
                                            enabled = dnsEnabled,
                                            upstreamDns = dnsUpstream.lines().map { it.trim() }.filter { it.isNotEmpty() },
                                            blockThreshold = dnsThreshold.toIntOrNull()?.coerceIn(0, 100) ?: 70,
                                            whitelist = dnsWhitelist.lines().map { it.trim() }.filter { it.isNotEmpty() }
                                        )
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_dns_config_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Guardar DNS manual")
                            }

                            HorizontalDivider(color = swg.border)
                            Text(
                                text = "TLS y Certificate Pinning",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Validación estricta de certificados", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "Rechaza certificados autofirmados o caducados.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = tlsStrict,
                                    onCheckedChange = { tlsStrict = it },
                                    modifier = Modifier.testTag("config_tls_strict_switch")
                                )
                            }
                            OutlinedTextField(
                                value = tlsPinning,
                                onValueChange = { tlsPinning = it },
                                label = { Text("Excepciones Certificate Pinning") },
                                minLines = 3,
                                maxLines = 6,
                                modifier = Modifier.fillMaxWidth().testTag("config_tls_pinning_input"),
                                shape = RoundedCornerShape(8.dp)
                            )
                            Button(
                                onClick = {
                                    onSaveTls(
                                        TlsConfig(
                                            strictCertCheck = tlsStrict,
                                            pinningExceptions = tlsPinning.lines().map { it.trim() }.filter { it.isNotEmpty() }
                                        )
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_tls_config_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Guardar TLS manual")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.language_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        val selected = lang == currentLanguage
                        val displayLabel = if (lang == AppLanguage.SYSTEM) {
                            stringResource(R.string.language_system_option)
                        } else {
                            lang.nativeLabel
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    showLanguageDialog = false
                                    if (lang != currentLanguage) {
                                        AutonomousThreatCache.saveAppLanguageTagSync(context, lang.tag)
                                        onUpdateAutonomousSettings(
                                            state.autonomousSettings.copy(appLanguageTag = lang.tag)
                                        )
                                        AppLocaleHelper.syncWithSystemLocaleManager(context, lang)
                                        (context as? Activity)?.recreate()
                                    }
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .testTag("language_option_${lang.tag.ifBlank { "system" }}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = displayLabel,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showLanguageDialog = false },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(stringResource(R.string.cd_close))
                }
            }
        )
    }
}
