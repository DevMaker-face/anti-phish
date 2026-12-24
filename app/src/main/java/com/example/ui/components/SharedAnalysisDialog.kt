package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ai.AiDefenseAction
import com.example.data.ai.AiDefenseVerdict
import com.example.data.ai.AiUiState
import com.example.data.model.EmailAnalysisResult
import com.example.data.model.SmsAnalysisResult
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalSwgColors

@Composable
fun EmailAnalysisDialog(
    result: EmailAnalysisResult,
    aiVerdictState: AiUiState<AiDefenseVerdict> = AiUiState.Idle,
    appliedActionIds: Set<String> = emptySet(),
    onRunAiAnalysis: () -> Unit = {},
    onExecuteAiAction: (AiDefenseAction) -> Unit = {},
    onDismiss: () -> Unit
) {
    val swg = LocalSwgColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Correo: ${result.riskScore}/100")
                StatusBadge(status = result.riskLevel)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = result.verdict,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                HorizontalDivider(color = swg.border)
                CompactAuthRow("SPF", result.spfStatus.uppercase(), result.spfStatus == "pass")
                CompactAuthRow(
                    "DMARC",
                    result.dmarcStatus.uppercase(),
                    result.dmarcStatus == "reject" || result.dmarcStatus == "quarantine"
                )
                CompactAuthRow(
                    "DKIM",
                    if (result.dkimHeaderPresent) "PRESENTE" else "NO DETECTADA",
                    result.dkimHeaderPresent
                )
                CompactAuthRow("BIMI", result.bimiStatus.uppercase(), result.bimiStatus == "present")

                if (result.findings.isNotEmpty()) {
                    HorizontalDivider(color = swg.border)
                    result.findings.forEach { finding ->
                        Text(
                            text = "• $finding",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(color = swg.border)
                AiVerdictVisualPanel(
                    verdictState = aiVerdictState,
                    appliedActionIds = appliedActionIds,
                    onRunAnalysis = onRunAiAnalysis,
                    onExecuteAction = onExecuteAiAction,
                    buttonLabel = "Análisis IA + Controles"
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp).testTag("close_email_dialog_button")
            ) {
                Text(stringResource(R.string.cd_close))
            }
        }
    )
}

@Composable
fun SmsAnalysisDialog(
    result: SmsAnalysisResult,
    aiVerdictState: AiUiState<AiDefenseVerdict> = AiUiState.Idle,
    appliedActionIds: Set<String> = emptySet(),
    onRunAiAnalysis: () -> Unit = {},
    onExecuteAiAction: (AiDefenseAction) -> Unit = {},
    onReportToCommunity: () -> Unit,
    onDismiss: () -> Unit
) {
    val swg = LocalSwgColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Mensaje: ${result.riskScore}/100")
                StatusBadge(status = result.riskLevel)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = result.verdict,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                    text = "Categoría probable: ${result.scamCategory.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (result.otpDetected) {
                    Surface(
                        color = swg.warningBg,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Contiene código OTP/verificación: no lo compartas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = swg.warning,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                if (result.findings.isNotEmpty()) {
                    HorizontalDivider(color = swg.border)
                    result.findings.forEach { f ->
                        Text(
                            text = "• $f",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                AiVerdictVisualPanel(
                    verdictState = aiVerdictState,
                    appliedActionIds = appliedActionIds,
                    onRunAnalysis = onRunAiAnalysis,
                    onExecuteAction = onExecuteAiAction,
                    buttonLabel = "Análisis IA + Controles"
                )
                OutlinedButton(
                    onClick = onReportToCommunity,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("dialog_report_community_button"),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Outlined.Report, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reportar a la comunidad")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp).testTag("close_sms_dialog_button")
            ) {
                Text(stringResource(R.string.cd_close))
            }
        }
    )
}

@Composable
private fun CompactAuthRow(label: String, value: String, ok: Boolean) {
    val swg = LocalSwgColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily)
        )
        Surface(
            color = if (ok) swg.successBg else swg.warningBg,
            shape = RoundedCornerShape(6.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = if (ok) swg.success else swg.warning,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}
