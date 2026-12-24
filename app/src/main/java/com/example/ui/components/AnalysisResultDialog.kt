package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Https
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.ai.AiDefenseAction
import com.example.data.ai.AiDefenseVerdict
import com.example.data.ai.AiUiState
import com.example.data.model.ReputationScore
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalSwgColors
import com.example.ui.theme.SwgDanger
import com.example.ui.theme.SwgInfo
import com.example.ui.theme.SwgSuccess
import com.example.ui.theme.SwgWarning
import kotlin.math.roundToInt

@Composable
fun AnalysisResultDialog(
    score: ReputationScore,
    aiVerdictState: AiUiState<AiDefenseVerdict> = AiUiState.Idle,
    appliedActionIds: Set<String> = emptySet(),
    onRunAiAnalysis: () -> Unit = {},
    onExecuteAiAction: (AiDefenseAction) -> Unit = {},
    onDismiss: () -> Unit
) {
    val swg = LocalSwgColors.current
    val riskColor = when (score.riskLevel.lowercase()) {
        "critical", "high" -> SwgDanger
        "medium" -> SwgWarning
        "low" -> SwgInfo
        else -> SwgSuccess
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(vertical = 24.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, swg.border),
            tonalElevation = 4.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (score.isBlocked) Icons.Outlined.GppBad else Icons.Outlined.GppGood,
                        contentDescription = null,
                        tint = riskColor,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = score.domain,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.SemiBold
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (score.usedNetwork) "Análisis live: DoH · TLS · RDAP · Content" else "Análisis local: Heurísticas + Blocklist",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_analysis_dialog_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.cd_close)
                        )
                    }
                }
                HorizontalDivider(color = swg.border)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Score Summary Box
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = riskColor.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, riskColor.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Puntuación de Riesgo",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(verticalAlignment = Alignment.Bottom) {
                                        Text(
                                            text = "${score.score.roundToInt()}",
                                            style = MaterialTheme.typography.headlineLarge.copy(
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = riskColor
                                        )
                                        Text(
                                            text = " / 100",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(bottom = 3.dp)
                                        )
                                    }
                                }
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    StatusBadge(status = score.riskLevel)
                                    if (score.isWhitelisted) {
                                        StatusBadge(status = "allow")
                                    } else if (score.isBlocked) {
                                        StatusBadge(status = "blocked")
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { (score.score.toFloat() / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = riskColor,
                                trackColor = swg.surfaceHover,
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }

                    // Interactive AI Tactical Verdict & One-Tap Controls
                    AiVerdictVisualPanel(
                        verdictState = aiVerdictState,
                        appliedActionIds = appliedActionIds,
                        onRunAnalysis = onRunAiAnalysis,
                        onExecuteAction = onExecuteAiAction,
                        buttonLabel = "Acción inteligente IA"
                    )

                    // OPA Policy Decision
                    score.policyDecision?.let { decision ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            border = BorderStroke(1.dp, swg.border)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Policy,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Decisión OPA (Rego)",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        StatusBadge(status = decision.action)
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = decision.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // Heuristic Hits
                    if (score.heuristicHits.isNotEmpty()) {
                        SectionBlock(
                            icon = Icons.Outlined.WarningAmber,
                            title = "Heurísticas activadas (${score.heuristicHits.size})"
                        ) {
                            score.heuristicHits.forEach { hit ->
                                Text(
                                    text = "• $hit",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    // DNS & SSL & WHOIS
                    score.dnsInfo?.let { dns ->
                        SectionBlock(icon = Icons.Outlined.Dns, title = "Registros DNS (DoH)") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MiniPill("A", dns.hasA)
                                MiniPill("AAAA", dns.hasAAAA)
                                MiniPill("MX", dns.hasMX)
                                MiniPill("SPF", dns.hasSPF)
                                MiniPill("DMARC", dns.hasDMARC)
                            }
                            Text(
                                text = "NS: ${dns.nameservers.size} · TTL: ${dns.ttl}s" +
                                    if (dns.cloudProvider.isNotEmpty()) " · Cloud: ${dns.cloudProvider}" else "",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    score.sslInfo?.let { ssl ->
                        SectionBlock(icon = Icons.Outlined.Https, title = "Certificado TLS/SSL") {
                            Text(
                                text = if (ssl.valid) {
                                    "Válido · Expira en ${ssl.daysUntilExpiry} días" +
                                        if (ssl.isLetsEncrypt) " (Let's Encrypt)" else ""
                                } else {
                                    ssl.error ?: if (ssl.isSelfSigned) "Autofirmado" else "Inválido"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ssl.valid) swg.success else swg.danger
                            )
                            if (ssl.keySize > 0) {
                                Text(
                                    text = "Clave: ${ssl.keySize} bits · ${ssl.signatureAlgorithm}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    score.whoisInfo?.let { whois ->
                        SectionBlock(icon = Icons.Outlined.Public, title = "WHOIS / RDAP") {
                            val ageText = whois.domainAgeDays?.let { "$it días" } ?: "Desconocida"
                            Text(
                                text = "Antigüedad: $ageText · Privacidad: ${if (whois.privacyProtected) "Sí" else "No"}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (whois.registrar.isNotBlank()) {
                                Text(
                                    text = "Registrador: ${whois.registrar}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Content & DLP
                    score.contentInfo?.let { content ->
                        SectionBlock(icon = Icons.Outlined.Shield, title = "Contenido HTML y DLP") {
                            Text(
                                text = "Login form: ${if (content.hasLoginForm) "Sí" else "No"} · Password input: ${if (content.hasPasswordField) "Sí" else "No"} · Scripts: ${content.scriptCount} · Iframes: ${content.iframeCount}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (content.brandKeywords.isNotEmpty()) {
                                Text(
                                    text = "Marcas detectadas: ${content.brandKeywords.take(6).joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = swg.warning
                                )
                            }
                            if (content.dlpViolations.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                content.dlpViolations.forEach { v ->
                                    Text(
                                        text = "DLP [${v.severity.uppercase()}] ${v.name} (${v.count})",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = swg.danger
                                    )
                                }
                            }
                        }
                    }

                    // Weighted Factors Breakdown
                    if (score.factors.isNotEmpty()) {
                        HorizontalDivider(color = swg.border)
                        Text(
                            text = "Factores evaluados",
                            style = MaterialTheme.typography.titleSmall
                        )
                        score.factors.forEach { factor ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = factor.name,
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily)
                                    )
                                    Text(
                                        text = factor.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${factor.value.roundToInt()} (w${factor.weight.roundToInt()})",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionBlock(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    val swg = LocalSwgColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, swg.border)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall
                )
            }
            content()
        }
    }
}

@Composable
private fun MiniPill(label: String, active: Boolean) {
    val swg = LocalSwgColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) swg.successBg else swg.surfaceHover)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold
            ),
            color = if (active) swg.success else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
