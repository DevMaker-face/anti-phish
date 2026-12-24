package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.ai.AiActionType
import com.example.data.ai.AiCveTriage
import com.example.data.ai.AiDefenseAction
import com.example.data.ai.AiDefensePosture
import com.example.data.ai.AiDefenseVerdict
import com.example.data.ai.AiUiState
import com.example.data.ai.AiVectorScore
import com.example.data.autonomous.AutonomousSettings
import com.example.data.autonomous.ShieldStatus
import com.example.data.model.ThreatEvent
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalSwgColors
import com.example.ui.theme.SwgDanger
import com.example.ui.theme.SwgInfo
import com.example.ui.theme.SwgPrimary
import com.example.ui.theme.SwgSuccess
import com.example.ui.theme.SwgWarning
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Computes a local, zero-cost initial 5-axis threat radar preview before the user triggers AI synthesis.
 */
fun computeLocalRadarBaseline(
    shieldStatus: ShieldStatus,
    settings: AutonomousSettings,
    threats: List<ThreatEvent>,
    zeroDayCount: Int
): List<AiVectorScore> {
    val phishingHits = threats.count { it.threatType.contains("phish", true) || it.threatType.contains("blocklist", true) }
    val smishingHits = threats.count { it.threatType.contains("smish", true) || it.threatType.contains("sms", true) }
    val vishingHits = threats.count { it.threatType.contains("vish", true) || it.threatType.contains("tel_", true) || it.threatType.contains("stir", true) }
    val dnsProtectionGap = (if (shieldStatus.dnsVpnActive) 15 else 55) + (if (settings.dnsHeuristicBlocking) 0 else 20) + (if (settings.useQuad9Dns) 0 else 15)
    val zeroDayExposure = (zeroDayCount.coerceAtMost(100) * 0.6f).toInt().coerceIn(20, 90)
    return listOf(
        AiVectorScore("phishing", "Phishing", (25 + phishingHits * 12).coerceIn(15, 95)),
        AiVectorScore("smishing", "Smishing", (20 + smishingHits * 15 + if (shieldStatus.notificationAccessEnabled) 0 else 25).coerceIn(15, 95)),
        AiVectorScore("vishing", "Vishing", (20 + vishingHits * 15 + if (shieldStatus.callScreeningEnabled) 0 else 25).coerceIn(15, 95)),
        AiVectorScore("dns", "Red/DNS", dnsProtectionGap.coerceIn(15, 95)),
        AiVectorScore("zeroday", "Zero-Day", zeroDayExposure)
    )
}

@Composable
fun AiTacticalRadarCard(
    postureState: AiUiState<AiDefensePosture>,
    shieldStatus: ShieldStatus,
    autonomousSettings: AutonomousSettings,
    tlsStrictEnabled: Boolean = true,
    recentThreats: List<ThreatEvent>,
    zeroDayCount: Int,
    appliedActionIds: Set<String>,
    onRunPostureScan: (String) -> Unit,
    onExecuteAction: (AiDefenseAction) -> Unit,
    onApplyAllPlaybooks: (List<AiDefenseAction>) -> Unit = {},
    onPickScreenshot: (android.net.Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickScreenshot(uri)
    }

    val isLoading = postureState is AiUiState.Loading
    val posture = (postureState as? AiUiState.Success)?.data
    val errorMsg = (postureState as? AiUiState.Error)?.message

    val radarAxes = posture?.radarAxes ?: computeLocalRadarBaseline(
        shieldStatus = shieldStatus,
        settings = autonomousSettings,
        threats = recentThreats,
        zeroDayCount = zeroDayCount
    )
    val accentColor = when (posture?.alertLevel) {
        "CRITICAL" -> SwgDanger
        "ELEVATED" -> SwgWarning
        "OPTIMAL" -> SwgSuccess
        else -> SwgPrimary
    }

    SwgCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accentColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Radar,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.ai_radar_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = posture?.summary ?: stringResource(R.string.ai_radar_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (posture != null) {
                    Surface(
                        color = accentColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "${posture.postureScore}",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = accentColor
                            )
                            Text(
                                text = posture.alertLevel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = accentColor
                            )
                        }
                    }
                }
            }

            // Interactive 5-axis threat radar visualization
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ThreatRadarChart(
                    axes = radarAxes,
                    accentColor = accentColor,
                    isScanning = isLoading,
                    modifier = Modifier.size(164.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    radarAxes.forEach { axis ->
                        val barColor = riskColorForScore(axis.score)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = axis.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${axis.score}%",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = barColor
                                )
                            }
                            LinearProgressIndicator(
                                progress = { axis.score / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = barColor,
                                trackColor = swg.surfaceHover,
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }
            }

            // Active AI-managed policy summary pills
            AiPolicySummaryPills(
                settings = autonomousSettings,
                tlsStrictEnabled = tlsStrictEnabled
            )

            // Quick tactical profile presets controlled by AI
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AssistChip(
                    onClick = { onRunPostureScan("Activa máxima protección en todos los frentes: DNS Quad9, heurística zero-day, bloquear llamadas fraude, silenciar no verificadas, TLS estricto y umbrales agresivos.") },
                    enabled = !isLoading,
                    label = { Text("Máxima", maxLines = 1) },
                    modifier = Modifier.weight(1f).testTag("ai_preset_max")
                )
                AssistChip(
                    onClick = { onRunPostureScan("Configura modo equilibrado entre seguridad y comodidad: DNS Quad9, heurística activa, rastreadores limpios, apertura rápida de enlaces seguros y alertas ≥ 50.") },
                    enabled = !isLoading,
                    label = { Text("Equilibrado", maxLines = 1) },
                    modifier = Modifier.weight(1f).testTag("ai_preset_balanced")
                )
                AssistChip(
                    onClick = { onRunPostureScan("Reduce falsos positivos al mínimo: sube alerta ≥ 65 y bloqueo ≥ 85, mantén protección crítica de listas negras y llamadas fraude.") },
                    enabled = !isLoading,
                    label = { Text("Sin FP", maxLines = 1) },
                    modifier = Modifier.weight(1f).testTag("ai_preset_low_fp")
                )
            }

            // Primary action buttons: AI Posture Auto-Tune + Multimodal Screenshot/QR Inspector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onRunPostureScan("") },
                    enabled = !isLoading,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("ai_radar_scan_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Evaluando…", maxLines = 1)
                    } else {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (posture == null) "Evaluar IA" else "Re-evaluar",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("ai_vision_scan_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Outlined.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Captura / QR", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (errorMsg != null) {
                AiErrorBanner(message = errorMsg, onRetry = { onRunPostureScan("") })
            }

            // Executable one-tap defense playbooks generated by AI
            AnimatedVisibility(visible = posture != null && posture.playbooks.isNotEmpty()) {
                val playbooks = posture?.playbooks.orEmpty()
                val pendingCount = playbooks.count { it.id !in appliedActionIds }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = swg.border)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.ai_playbooks_title),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (pendingCount > 1) {
                            FilledTonalButton(
                                onClick = { onApplyAllPlaybooks(playbooks) },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("ai_apply_all_playbooks_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Aplicar todo ($pendingCount)")
                            }
                        }
                    }
                    playbooks.forEach { action ->
                        AiActionRowCard(
                            action = action,
                            isApplied = action.id in appliedActionIds,
                            onExecute = { onExecuteAction(action) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiPolicySummaryPills(
    settings: AutonomousSettings,
    tlsStrictEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    val items = buildList {
        add("Alerta ≥${settings.minAlertScore}" to true)
        add("Bloqueo ≥${settings.autoBlockThreshold}" to true)
        add((if (settings.useQuad9Dns) "Quad9 DNS" else "Cloudflare DNS") to settings.useQuad9Dns)
        add("Zero-Day DNS" to settings.dnsHeuristicBlocking)
        add("Anti-Vishing" to settings.autoBlockFraudCalls)
        add("STIR Silencio" to settings.autoSilenceUnverifiedCalls)
        add("Sin trackers" to settings.stripUrlTrackers)
        add("TLS Estricto" to tlsStrictEnabled)
    }
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEach { (label, active) ->
            Surface(
                color = if (active) swg.successBg else swg.surfaceHover,
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                    ),
                    color = if (active) swg.success else swg.mutedText,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
fun CompactOsShieldsStrip(
    shieldStatus: ShieldStatus,
    onManagePermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    val shields = listOf(
        "Enlaces" to shieldStatus.browserLinkGuardEnabled,
        "DNS" to shieldStatus.dnsVpnActive,
        "Llamadas" to shieldStatus.callScreeningEnabled,
        "SMS/Mail" to shieldStatus.notificationAccessEnabled,
        "Alertas" to shieldStatus.notificationsPermissionGranted
    )
    val activeCount = shields.count { it.second }
    val needsSetup = activeCount < shields.size

    SwgCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (!needsSetup) swg.successBg else swg.warningBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = if (!needsSetup) swg.success else swg.warning,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Permisos del sistema: $activeCount/${shields.size} activos",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val missing = shields.filterNot { it.second }.map { it.first }
                Text(
                    text = if (missing.isEmpty()) "Todos los escudos de Android están concedidos."
                    else "Falta activar: ${missing.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onManagePermissions,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("dashboard_manage_os_permissions"),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(if (needsSetup) "Activar" else "Ver")
            }
        }
    }
}

@Composable
fun ThreatRadarChart(
    axes: List<AiVectorScore>,
    accentColor: Color,
    isScanning: Boolean,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    val gridColor = swg.border
    val labelTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    val infinite = rememberInfiniteTransition(label = "radarPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )
    val sweepAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweepAngle"
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val count = axes.size.coerceAtLeast(3)
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = (minOf(size.width, size.height) / 2f) * 0.84f

            // Concentric rings
            for (level in 1..4) {
                val r = radius * (level / 4f)
                val ringPath = Path()
                for (i in 0 until count) {
                    val angle = -PI / 2.0 + (2.0 * PI * i / count)
                    val x = cx + (r * cos(angle)).toFloat()
                    val y = cy + (r * sin(angle)).toFloat()
                    if (i == 0) ringPath.moveTo(x, y) else ringPath.lineTo(x, y)
                }
                ringPath.close()
                drawPath(
                    path = ringPath,
                    color = gridColor.copy(alpha = 0.55f),
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            // Radial spokes
            for (i in 0 until count) {
                val angle = -PI / 2.0 + (2.0 * PI * i / count)
                val endX = cx + (radius * cos(angle)).toFloat()
                val endY = cy + (radius * sin(angle)).toFloat()
                drawLine(
                    color = gridColor.copy(alpha = 0.5f),
                    start = Offset(cx, cy),
                    end = Offset(endX, endY),
                    strokeWidth = 1.dp.toPx()
                )
            }

            // Radar scanning sweep sector
            if (isScanning) {
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(Color.Transparent, accentColor.copy(alpha = 0.45f), Color.Transparent)
                    ),
                    startAngle = sweepAngle,
                    sweepAngle = 70f,
                    useCenter = true,
                    topLeft = Offset(cx - radius, cy - radius),
                    size = Size(radius * 2f, radius * 2f)
                )
            }

            // Active risk polygon
            val polyPath = Path()
            val pts = mutableListOf<Offset>()
            for (i in 0 until count) {
                val frac = (axes[i].score / 100f).coerceIn(0.08f, 1f)
                val angle = -PI / 2.0 + (2.0 * PI * i / count)
                val x = cx + (radius * frac * cos(angle)).toFloat()
                val y = cy + (radius * frac * sin(angle)).toFloat()
                pts.add(Offset(x, y))
                if (i == 0) polyPath.moveTo(x, y) else polyPath.lineTo(x, y)
            }
            polyPath.close()

            drawPath(
                path = polyPath,
                color = accentColor.copy(alpha = if (isScanning) 0.16f + pulse * 0.14f else 0.22f)
            )
            drawPath(
                path = polyPath,
                color = accentColor,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )

            // Vertex markers colored by individual axis risk
            pts.forEachIndexed { idx, pt ->
                val dotColor = riskColorForScore(axes[idx].score)
                drawCircle(color = dotColor, radius = 4.5.dp.toPx(), center = pt)
                drawCircle(
                    color = labelTextColor.copy(alpha = 0.25f),
                    radius = 7.dp.toPx(),
                    center = pt,
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }
        if (isScanning) {
            Text(
                text = "IA",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = accentColor
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiVerdictVisualPanel(
    verdictState: AiUiState<AiDefenseVerdict>,
    appliedActionIds: Set<String>,
    onRunAnalysis: () -> Unit,
    onExecuteAction: (AiDefenseAction) -> Unit,
    buttonLabel: String = "Diagnóstico y controles IA",
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (verdictState) {
            is AiUiState.Idle -> {
                FilledTonalButton(
                    onClick = onRunAnalysis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("ai_verdict_trigger_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(buttonLabel)
                }
            }

            is AiUiState.Loading -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Column {
                            Text(
                                text = "Motor táctico IA evaluando…",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "Calculando vectores de manipulación y controles",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            is AiUiState.Error -> {
                AiErrorBanner(message = verdictState.message, onRetry = onRunAnalysis)
            }

            is AiUiState.Success -> {
                val verdict = verdictState.data
                val riskColor = riskColorForScore(verdict.riskScore)

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = riskColor.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, riskColor.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RiskGaugeRing(
                                score = verdict.riskScore,
                                color = riskColor,
                                modifier = Modifier.size(58.dp)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        color = riskColor.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = verdict.threatVector,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = riskColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = "Conf. ${verdict.confidence}%",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = swg.mutedText
                                    )
                                }
                                Text(
                                    text = verdict.headline,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        // Social-engineering vector meter bars
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            verdict.vectorScores.forEach { vec ->
                                val vc = riskColorForScore(vec.score)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = vec.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.width(80.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    LinearProgressIndicator(
                                        progress = { vec.score / 100f },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp)),
                                        color = vc,
                                        trackColor = swg.surfaceHover,
                                        strokeCap = StrokeCap.Round
                                    )
                                    Text(
                                        text = "${vec.score}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = vc,
                                        modifier = Modifier.width(26.dp),
                                        textAlign = TextAlign.End
                                    )
                                }
                            }
                        }

                        // Tactic pills
                        if (verdict.manipulationTactics.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                verdict.manipulationTactics.forEach { tactic ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, swg.border),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = tactic,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Extracted indicators (URLs, phones, QR targets)
                        if (verdict.extractedIndicators.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                verdict.extractedIndicators.forEach { ind ->
                                    Surface(
                                        color = swg.surfaceHover,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = ind,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        // One-tap executable defense controls
                        if (verdict.recommendedActions.isNotEmpty()) {
                            HorizontalDivider(color = riskColor.copy(alpha = 0.25f))
                            verdict.recommendedActions.forEach { action ->
                                AiActionRowCard(
                                    action = action,
                                    isApplied = action.id in appliedActionIds,
                                    onExecute = { onExecuteAction(action) }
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
fun AiCveTriagePanel(
    triageState: AiUiState<AiCveTriage>,
    appliedActionIds: Set<String>,
    onRunTriage: () -> Unit,
    onExecuteAction: (AiDefenseAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (triageState) {
            is AiUiState.Idle -> {
                FilledTonalButton(
                    onClick = onRunTriage,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("cve_ai_triage_button"),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Evaluar impacto real (IA)")
                }
            }

            is AiUiState.Loading -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(vertical = 6.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Evaluando exposición Android/web…", style = MaterialTheme.typography.bodySmall)
                }
            }

            is AiUiState.Error -> {
                AiErrorBanner(message = triageState.message, onRetry = onRunTriage)
            }

            is AiUiState.Success -> {
                val triage = triageState.data
                val color = riskColorForScore(triage.urgencyScore)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = color.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RiskGaugeRing(
                                score = triage.urgencyScore,
                                color = color,
                                modifier = Modifier.size(48.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${triage.exposureLevel} · ${triage.attackSurface}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = color
                                )
                                Text(
                                    text = triage.headline,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                        if (triage.mitigationSteps.isNotEmpty()) {
                            triage.mitigationSteps.forEachIndexed { i, step ->
                                Text(
                                    text = "${i + 1}. $step",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        if (triage.recommendedActions.isNotEmpty()) {
                            HorizontalDivider(color = swg.border.copy(alpha = 0.5f))
                            triage.recommendedActions.forEach { action ->
                                AiActionRowCard(
                                    action = action,
                                    isApplied = action.id in appliedActionIds,
                                    onExecute = { onExecuteAction(action) }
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
fun AiVisionInspectorDialog(
    visionState: AiUiState<AiDefenseVerdict>,
    appliedActionIds: Set<String>,
    onExecuteAction: (AiDefenseAction) -> Unit,
    onPickAnother: () -> Unit,
    onDismiss: () -> Unit
) {
    val swg = LocalSwgColors.current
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DocumentScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.ai_vision_dialog_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = stringResource(R.string.ai_vision_dialog_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_ai_vision_dialog")
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.cd_close))
                    }
                }
                HorizontalDivider(color = swg.border)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AiVerdictVisualPanel(
                        verdictState = visionState,
                        appliedActionIds = appliedActionIds,
                        onRunAnalysis = onPickAnother,
                        onExecuteAction = onExecuteAction,
                        buttonLabel = "Elegir otra captura"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickAnother,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("ai_vision_pick_another"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Otra imagen")
                        }
                        Button(
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("ai_vision_done"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(stringResource(R.string.cd_close))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AiActionRowCard(
    action: AiDefenseAction,
    isApplied: Boolean,
    onExecute: () -> Unit,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    val icon = actionIcon(action.type)
    val isDestructive = action.type == AiActionType.ADD_DOMAIN_BLOCK || action.type == AiActionType.REPORT_FRAUD_DRAFT
    val accent = when {
        isApplied -> SwgSuccess
        isDestructive -> SwgDanger
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (isApplied) SwgSuccess.copy(alpha = 0.5f) else swg.border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isApplied) Icons.Outlined.CheckCircle else icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = action.title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (action.description.isNotBlank()) {
                    Text(
                        text = action.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Button(
                onClick = onExecute,
                enabled = !isApplied && action.type != AiActionType.NO_ACTION,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isApplied) SwgSuccess else accent
                ),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("ai_action_btn_${action.type.name.lowercase()}"),
                shape = RoundedCornerShape(8.dp)
            ) {
                if (isApplied) {
                    Text("Hecho")
                } else {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("Aplicar")
                }
            }
        }
    }
}

@Composable
fun RiskGaugeRing(
    score: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val stroke = 5.dp.toPx()
            drawArc(
                color = swg.surfaceHover,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(size.width - stroke, size.height - stroke),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = (score.coerceIn(0, 100) / 100f) * 360f,
                useCenter = false,
                topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(size.width - stroke, size.height - stroke),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Text(
            text = "$score",
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold
            ),
            color = color
        )
    }
}

@Composable
fun AiErrorBanner(
    message: String,
    onRetry: () -> Unit
) {
    val swg = LocalSwgColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = swg.dangerBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = swg.danger, modifier = Modifier.size(18.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = swg.danger,
                modifier = Modifier.weight(1f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("ai_retry_button"),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Reintentar")
            }
        }
    }
}

private fun actionIcon(type: AiActionType): ImageVector = when (type) {
    AiActionType.ADD_DOMAIN_BLOCK -> Icons.Outlined.Block
    AiActionType.ADD_DOMAIN_TRUST, AiActionType.ADD_PHONE_TRUST -> Icons.Outlined.CheckCircle
    AiActionType.ADJUST_THRESHOLDS -> Icons.Outlined.Tune
    AiActionType.TOGGLE_DNS_HEURISTICS,
    AiActionType.TOGGLE_QUAD9_DNS,
    AiActionType.TOGGLE_BLOCK_FRAUD_CALLS,
    AiActionType.TOGGLE_SILENCE_UNVERIFIED,
    AiActionType.TOGGLE_STRIP_TRACKERS,
    AiActionType.TOGGLE_AUTO_OPEN_SAFE_LINKS,
    AiActionType.TOGGLE_POST_CALL_REPORT,
    AiActionType.TOGGLE_AUTO_START_BOOT,
    AiActionType.TOGGLE_TLS_STRICT -> Icons.Outlined.Shield
    AiActionType.TOGGLE_AUTO_SCAN_SMS,
    AiActionType.TOGGLE_AUTO_SCAN_EMAIL -> Icons.Outlined.DocumentScanner
    AiActionType.TOGGLE_PUBLIC_SPAM_FEEDS,
    AiActionType.SYNC_FEEDS -> Icons.Outlined.Sync
    AiActionType.REPORT_FRAUD_DRAFT -> Icons.Outlined.Report
    AiActionType.NO_ACTION -> Icons.Outlined.AutoAwesome
}

fun riskColorForScore(score: Int): Color = when {
    score >= 75 -> SwgDanger
    score >= 50 -> SwgWarning
    score >= 25 -> SwgInfo
    else -> SwgSuccess
}
