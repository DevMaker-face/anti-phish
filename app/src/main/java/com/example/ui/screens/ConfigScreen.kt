package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Surface
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import com.example.ui.components.AutonomousProtectionCard
import com.example.ui.components.PageHeader
import com.example.ui.components.SwgCard
import com.example.ui.theme.LocalSwgColors
import com.example.ui.viewmodel.MiniSwgUiState
import com.example.ui.viewmodel.ToastMessage
import com.google.firebase.auth.FirebaseUser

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
    onToast: (ToastMessage) -> Unit,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var activeTab by rememberSaveable { mutableStateOf(initialTab.ifBlank { "shields" }) }
    LaunchedEffect(initialTab) {
        if (initialTab.isNotBlank()) activeTab = initialTab
    }
    var isAuthLoading by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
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

    LaunchedEffect(state.autonomousSettings.otaGithubRepo, state.autonomousSettings.otaDriveUrl, state.autonomousSettings.autoCheckOtaUpdates) {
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
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            PageHeader(
                title = stringResource(R.string.config_title),
                subtitle = stringResource(R.string.config_subtitle)
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = activeTab == "shields",
                    onClick = { activeTab = "shields" },
                    label = { Text(stringResource(R.string.tab_shields)) },
                    leadingIcon = { Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("config_tab_shields")
                )
                FilterChip(
                    selected = activeTab == "dns",
                    onClick = { activeTab = "dns" },
                    label = { Text(stringResource(R.string.tab_dns)) },
                    leadingIcon = { Icon(Icons.Outlined.Router, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("config_tab_dns")
                )
                FilterChip(
                    selected = activeTab == "tls",
                    onClick = { activeTab = "tls" },
                    label = { Text("TLS") },
                    leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("config_tab_tls")
                )
                FilterChip(
                    selected = activeTab == "account",
                    onClick = { activeTab = "account" },
                    label = { Text("Cuenta") },
                    leadingIcon = { Icon(Icons.Outlined.AccountCircle, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("config_tab_account")
                )
            }
        }

        when (activeTab) {
            "shields" -> item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SwgCard {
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
                    }

                    AutonomousProtectionCard(
                        shieldStatus = state.shieldStatus,
                        autonomousSettings = state.autonomousSettings,
                        onUpdateSettings = onUpdateAutonomousSettings,
                        onRefreshStatus = onRefreshAutonomousStatus,
                        showAdvancedToggles = true,
                        onSyncPublicSpam = onSyncPublicSpam,
                        isSyncingPublicSpam = state.isSyncingPublicSpam
                    )

                    SwgCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "Versión instalada: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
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

                            HorizontalDivider(color = swg.border)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        text = stringResource(R.string.ota_auto_check_title),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                    )
                                    Text(
                                        text = stringResource(R.string.ota_auto_check_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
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

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onSaveOtaSources(otaGithubRepo, otaDriveUrl, otaAutoCheck) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("save_ota_sources_button"),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(stringResource(R.string.ota_save_sources_btn))
                                }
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
            }

            "dns" -> item {
                SwgCard {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Motor de protección en el dispositivo",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                        HorizontalDivider(color = swg.border)
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Análisis DNS sobre HTTPS activo", style = MaterialTheme.typography.bodyLarge)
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
                                minLines = 3,
                                maxLines = 5,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("config_dns_upstream_input"),
                                shape = RoundedCornerShape(8.dp)
                            )
                            OutlinedTextField(
                                value = dnsThreshold,
                                onValueChange = { dnsThreshold = it.filter { c -> c.isDigit() } },
                                label = { Text("Umbral de bloqueo (0-100)") },
                                supportingText = { Text("Dominios con riesgo >= este valor se marcan como bloqueados.") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("config_dns_threshold_input"),
                                shape = RoundedCornerShape(8.dp)
                            )
                            OutlinedTextField(
                                value = dnsWhitelist,
                                onValueChange = { dnsWhitelist = it },
                                label = { Text("Whitelist (dominios confiables)") },
                                minLines = 4,
                                maxLines = 8,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("config_dns_whitelist_input"),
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("save_dns_config_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Guardar ajustes locales")
                            }
                            if (state.configSaveSection == "dns" && !state.configSaveMessage.isNullOrBlank()) {
                                Text(
                                    text = state.configSaveMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = swg.success
                                )
                            }
                        }
                    }
                }
            }

            "tls" -> item {
                SwgCard {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Verificación TLS y Certificate Pinning",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                        HorizontalDivider(color = swg.border)
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Validación estricta de certificados", style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "Rechaza certificados autofirmados o caducados en análisis web.",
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
                                label = { Text("Lista de dominios con Certificate Pinning") },
                                supportingText = { Text("Referencia de servicios sensibles protegidos.") },
                                minLines = 6,
                                maxLines = 12,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("config_tls_pinning_input"),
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("save_tls_config_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Guardar ajustes TLS")
                            }
                            if (state.configSaveSection == "tls" && !state.configSaveMessage.isNullOrBlank()) {
                                Text(
                                    text = state.configSaveMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = swg.success
                                )
                            }
                        }
                    }
                }
            }

            else -> item {
                SwgCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Cuenta para el directorio compartido",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Las alertas externas (Telegram, Discord, ntfy, SMTP, Webhook) y sus API keys fueron eliminadas porque la protección ocurre localmente en este dispositivo. Tu cuenta de Google solo se usa para leer/reportar números fraudulentos compartidos.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(color = swg.border)

                        if (currentUser != null) {
                            Text(
                                text = currentUser.displayName ?: "Usuario conectado",
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = currentUser.email.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = {
                                    performSignOut(credentialManager, scope) {
                                        onToast(ToastMessage(title = "Sesión cerrada", message = "Desconectado de Google", type = "info"))
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("sign_out_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Cerrar sesión")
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
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("config_google_sign_in_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                if (isAuthLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                } else {
                                    Icon(Icons.Outlined.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Iniciar sesión con Google")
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
