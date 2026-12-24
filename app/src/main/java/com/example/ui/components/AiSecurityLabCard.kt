package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ai.AiCompromiseAudit
import com.example.data.ai.AiDefenseAction
import com.example.data.ai.AiUiState
import com.example.data.autonomous.NetworkSecurityTelemetryCollector
import com.example.data.engine.SecurityPocTestSites
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalSwgColors
import com.example.ui.theme.SwgDanger
import com.example.ui.theme.SwgInfo
import com.example.ui.theme.SwgSuccess
import com.example.ui.theme.SwgWarning

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiSecurityLabCard(
    telemetry: NetworkSecurityTelemetryCollector.NetworkTelemetrySnapshot?,
    auditState: AiUiState<AiCompromiseAudit>,
    pocReport: SecurityPocTestSites.PocSuiteReport?,
    isRunningPoc: Boolean,
    appliedActionIds: Set<String>,
    onRunNetworkAudit: () -> Unit,
    onRunPocSuite: () -> Unit,
    onTestUrlSample: (String) -> Unit,
    onExecuteAction: (AiDefenseAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    SwgCard(modifier = modifier.fillMaxWidth()) {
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
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lan,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Laboratorio IA: Red y Pruebas PoC",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Detección de puertos/compromiso sin root y validación contra sitios de prueba.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
            }

            TabRow(
                selectedTabIndex = selectedTab,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("lab_tab_network_audit"),
                    text = {
                        Text(
                            text = "Red y Puertos IA",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("lab_tab_poc_tests"),
                    text = {
                        Text(
                            text = "Pruebas PoC",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                )
            }

            if (selectedTab == 0) {
                NetworkAuditTabContent(
                    telemetry = telemetry,
                    auditState = auditState,
                    appliedActionIds = appliedActionIds,
                    onRunNetworkAudit = onRunNetworkAudit,
                    onExecuteAction = onExecuteAction
                )
            } else {
                PocValidationTabContent(
                    pocReport = pocReport,
                    isRunningPoc = isRunningPoc,
                    onRunPocSuite = onRunPocSuite,
                    onTestUrlSample = onTestUrlSample
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkAuditTabContent(
    telemetry: NetworkSecurityTelemetryCollector.NetworkTelemetrySnapshot?,
    auditState: AiUiState<AiCompromiseAudit>,
    appliedActionIds: Set<String>,
    onRunNetworkAudit: () -> Unit,
    onExecuteAction: (AiDefenseAction) -> Unit
) {
    val swg = LocalSwgColors.current
    val isLoading = auditState is AiUiState.Loading

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (telemetry != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TelemetryPill(
                    label = telemetry.transportLabel,
                    accent = if (telemetry.isCaptivePortal) SwgWarning else SwgInfo
                )
                TelemetryPill(
                    label = if (telemetry.dnsVpnShieldActive) "Escudo DNS activo" else "DNS sistema",
                    accent = if (telemetry.dnsVpnShieldActive) SwgSuccess else SwgWarning
                )
                TelemetryPill(
                    label = if (telemetry.openLoopbackPorts.isEmpty()) {
                        "0/${telemetry.probedPortCount} puertos riesgo"
                    } else {
                        "${telemetry.openLoopbackPorts.size} puerto(s) abierto(s)"
                    },
                    accent = if (telemetry.openLoopbackPorts.isEmpty()) SwgSuccess else SwgDanger
                )
                TelemetryPill(
                    label = if (telemetry.httpProxyHost.isNotBlank()) {
                        "Proxy ${telemetry.httpProxyHost}"
                    } else {
                        "Sin proxy MITM"
                    },
                    accent = if (telemetry.httpProxyHost.isNotBlank()) SwgDanger else SwgSuccess
                )
                TelemetryPill(
                    label = "DNS rec.: ${telemetry.recentDnsCount} (${telemetry.blockedDnsCount} bloq.)",
                    accent = if (telemetry.suspiciousDnsDomains.isEmpty()) SwgInfo else SwgWarning
                )
            }
        }

        Button(
            onClick = onRunNetworkAudit,
            enabled = !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("lab_run_network_audit_button"),
            shape = RoundedCornerShape(10.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("Auditando red, puertos y DNS con IA…")
            } else {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Auditar compromiso de red con IA")
            }
        }

        if (telemetry != null && telemetry.localFindings.isNotEmpty() && auditState !is AiUiState.Success) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = swg.warningBg,
                border = BorderStroke(1.dp, SwgWarning.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Pre-chequeo local (riesgo ${telemetry.localRiskScore}/100)",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = swg.warning
                    )
                    telemetry.localFindings.take(4).forEach { finding ->
                        Text(
                            text = "• $finding",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        when (auditState) {
            is AiUiState.Idle -> {
                Text(
                    text = "Revisa en vivo puertos locales sensibles (ADB 5555, C2 4444, proxies 8080/8888), proxy HTTP, DNS privado, túneles DNS de alta entropía y llamadas sin verificar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            is AiUiState.Loading -> Unit
            is AiUiState.Error -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = swg.dangerBg
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = swg.danger, modifier = Modifier.size(18.dp))
                        Text(
                            text = auditState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = swg.danger,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            is AiUiState.Success -> {
                val audit = auditState.data
                val riskColor = riskColorForScore(audit.compromiseScore)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, riskColor.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = riskColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = "${audit.compromiseScore}",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = riskColor,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = audit.headline,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 2
                                )
                                Text(
                                    text = audit.networkVerdict,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3
                                )
                            }
                        }

                        // 5 exposure bars
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            audit.exposureAxes.forEach { axis ->
                                val barColor = riskColorForScore(axis.score)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = axis.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.width(66.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    LinearProgressIndicator(
                                        progress = { (axis.score / 100f).coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(7.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                        color = barColor,
                                        trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                    )
                                    Text(
                                        text = "${axis.score}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = barColor,
                                        modifier = Modifier.width(26.dp)
                                    )
                                }
                            }
                        }

                        if (audit.findings.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                audit.findings.forEach { f ->
                                    val fColor = when (f.severity) {
                                        "CRITICAL", "HIGH" -> SwgDanger
                                        "MEDIUM" -> SwgWarning
                                        else -> SwgInfo
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.WarningAmber,
                                            contentDescription = null,
                                            tint = fColor,
                                            modifier = Modifier.size(16.dp).padding(top = 2.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "[${f.category}] ${f.title}",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            if (f.evidence.isNotBlank()) {
                                                Text(
                                                    text = f.evidence,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2
                                                )
                                            }
                                            if (f.mitigation.isNotBlank()) {
                                                Text(
                                                    text = "Acción: ${f.mitigation}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (audit.recommendedActions.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                audit.recommendedActions.forEach { action ->
                                    val applied = action.id in appliedActionIds
                                    FilledTonalButton(
                                        onClick = { if (!applied) onExecuteAction(action) },
                                        enabled = !applied,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("audit_action_${action.id}"),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (applied) Icons.Outlined.CheckCircle else Icons.Outlined.Shield,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (applied) "Aplicado" else action.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PocValidationTabContent(
    pocReport: SecurityPocTestSites.PocSuiteReport?,
    isRunningPoc: Boolean,
    onRunPocSuite: () -> Unit,
    onTestUrlSample: (String) -> Unit
) {
    val swg = LocalSwgColors.current

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Valida de forma segura (sin descargar malware real) todos los motores locales frente a sitios oficiales de prueba, phishing, smishing, correo BEC, DLP y controles sin falsos positivos.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Button(
            onClick = onRunPocSuite,
            enabled = !isRunningPoc,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("lab_run_poc_button"),
            shape = RoundedCornerShape(10.dp)
        ) {
            if (isRunningPoc) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("Ejecutando pruebas de concepto…")
            } else {
                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Ejecutar batería PoC (13 vectores)")
            }
        }

        // Quick manual probe chips for official safe test sites
        Text(
            text = "Probar enlace en analizador:",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AssistChip(
                onClick = { onTestUrlSample("https://testsafebrowsing.appspot.com/s/phishing.html") },
                label = { Text("GSB Phishing") },
                modifier = Modifier.testTag("poc_chip_gsb_phish")
            )
            AssistChip(
                onClick = { onTestUrlSample("https://testsafebrowsing.appspot.com/s/malware.html") },
                label = { Text("GSB Malware") },
                modifier = Modifier.testTag("poc_chip_gsb_malware")
            )
            AssistChip(
                onClick = { onTestUrlSample("https://www.amtso.org/check-android-phishing-page/") },
                label = { Text("AMTSO Móvil") },
                modifier = Modifier.testTag("poc_chip_amtso")
            )
        }

        AnimatedVisibility(visible = pocReport != null) {
            if (pocReport != null) {
                val allPassed = pocReport.totalPassed == pocReport.totalCases
                val accent = if (allPassed) SwgSuccess else SwgWarning
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (allPassed) Icons.Outlined.VerifiedUser else Icons.Outlined.Security,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "${pocReport.totalPassed}/${pocReport.totalCases} pruebas aprobadas (${pocReport.passRatePercent}%)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = accent,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${pocReport.totalDurationMs} ms",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (pocReport.passRatePercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = accent,
                            trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            pocReport.results.forEach { item ->
                                val itemColor = if (item.passed) swg.success else swg.danger
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = if (item.passed) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                                        contentDescription = null,
                                        tint = itemColor,
                                        modifier = Modifier.size(16.dp).padding(top = 2.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${item.title} (${item.channel.label})",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${item.actualScore}/100 · ${item.evidence}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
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

@Composable
private fun TelemetryPill(label: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.32f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = accent,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
