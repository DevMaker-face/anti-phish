package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AreaChart
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.net.Uri
import com.example.R
import com.example.data.ai.AiDefenseAction
import com.example.data.autonomous.AutonomousSettings
import com.example.data.model.TrendPoint
import com.example.ui.components.AiSecurityLabCard
import com.example.ui.components.AiTacticalRadarCard
import com.example.ui.components.CompactOsShieldsStrip
import com.example.ui.components.PageHeader
import com.example.ui.components.StatTile
import com.example.ui.components.StatusBadge
import com.example.ui.components.SwgCard
import com.example.ui.components.formatNumberDot
import com.example.ui.components.formatTimeOnly
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalSwgColors
import com.example.ui.theme.SwgDanger
import com.example.ui.theme.SwgInfo
import com.example.ui.theme.SwgPrimary
import com.example.ui.theme.SwgSuccess
import com.example.ui.theme.SwgWarning
import com.example.ui.viewmodel.MiniSwgUiState

@Composable
fun DashboardScreen(
    state: MiniSwgUiState,
    onSyncIntel: () -> Unit,
    onUpdateAutonomousSettings: (AutonomousSettings) -> Unit,
    onRefreshAutonomousStatus: () -> Unit,
    onNavigateToThreats: () -> Unit,
    onNavigateToShieldsConfig: () -> Unit,
    onRunAiPostureScan: (String) -> Unit = {},
    onExecuteAiAction: (AiDefenseAction) -> Unit = {},
    onApplyAllAiPlaybooks: (List<AiDefenseAction>) -> Unit = {},
    onPickScreenshotForAi: (Uri) -> Unit = {},
    onRunNetworkAudit: () -> Unit = {},
    onRunPocSuite: () -> Unit = {},
    onTestUrlSample: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    val stats = state.stats

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= 680.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                PageHeader(
                    title = stringResource(R.string.dashboard_title),
                    subtitle = stringResource(R.string.dashboard_subtitle),
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = swg.successBg
                            ) {
                                Text(
                                    text = "En dispositivo",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = swg.success,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            IconButton(
                                onClick = onSyncIntel,
                                enabled = !state.isSyncingFeeds,
                                modifier = Modifier.testTag("dashboard_sync_intel_button")
                            ) {
                                if (state.isSyncingFeeds) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = stringResource(R.string.cd_refresh_intel)
                                    )
                                }
                            }
                        }
                    }
                )
            }

            // Stat Tiles
            item {
                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        StatTile(
                            value = formatNumberDot(stats.totalScans),
                            label = stringResource(R.string.stat_total_scans),
                            accentColor = SwgPrimary,
                            trendText = "${stats.blockedDomains} bloq.",
                            trendIcon = Icons.Outlined.Shield,
                            modifier = Modifier.weight(1f)
                        )
                        StatTile(
                            value = formatNumberDot(stats.zeroDayCount),
                            label = stringResource(R.string.stat_zero_days),
                            accentColor = SwgDanger,
                            trendText = "CISA KEV",
                            trendIcon = Icons.Outlined.BugReport,
                            modifier = Modifier.weight(1f)
                        )
                        StatTile(
                            value = formatNumberDot(stats.blocklistEntries),
                            label = stringResource(R.string.stat_feed_iocs),
                            accentColor = SwgWarning,
                            trendText = "${state.feeds.count { it.status == "ok" }}/${state.feeds.size} feeds",
                            trendIcon = Icons.Outlined.PriorityHigh,
                            modifier = Modifier.weight(1f)
                        )
                        StatTile(
                            value = formatNumberDot(stats.communityReportsCount),
                            label = stringResource(R.string.stat_fraud_numbers),
                            accentColor = SwgInfo,
                            trendText = "Comunidad",
                            trendIcon = Icons.Outlined.Groups,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StatTile(
                                value = formatNumberDot(stats.totalScans),
                                label = stringResource(R.string.stat_total_scans),
                                accentColor = SwgPrimary,
                                trendText = "${stats.blockedDomains} bloqueados",
                                trendIcon = Icons.Outlined.Shield,
                                modifier = Modifier.weight(1f)
                            )
                            StatTile(
                                value = formatNumberDot(stats.zeroDayCount),
                                label = stringResource(R.string.stat_zero_days),
                                accentColor = SwgDanger,
                                trendText = "CISA KEV",
                                trendIcon = Icons.Outlined.BugReport,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StatTile(
                                value = formatNumberDot(stats.blocklistEntries),
                                label = stringResource(R.string.stat_feed_iocs),
                                accentColor = SwgWarning,
                                trendText = "${state.feeds.count { it.status == "ok" }}/${state.feeds.size} activos",
                                trendIcon = Icons.Outlined.PriorityHigh,
                                modifier = Modifier.weight(1f)
                            )
                            StatTile(
                                value = formatNumberDot(stats.communityReportsCount),
                                label = stringResource(R.string.stat_fraud_numbers),
                                accentColor = SwgInfo,
                                trendText = "Comunidad",
                                trendIcon = Icons.Outlined.Groups,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // AI Tactical Radar & Natural-Language Control Center
            item {
                AiTacticalRadarCard(
                    postureState = state.aiPostureState,
                    shieldStatus = state.shieldStatus,
                    autonomousSettings = state.autonomousSettings,
                    tlsStrictEnabled = state.settings.tls.strictCertCheck,
                    recentThreats = state.threats,
                    zeroDayCount = state.zeroDays.size,
                    appliedActionIds = state.aiAppliedActionIds,
                    onRunPostureScan = onRunAiPostureScan,
                    onExecuteAction = onExecuteAiAction,
                    onApplyAllPlaybooks = onApplyAllAiPlaybooks,
                    onPickScreenshot = onPickScreenshotForAi
                )
            }

            // Compact Android OS Shield Permissions Strip (detailed controls live in Config / AI)
            item {
                CompactOsShieldsStrip(
                    shieldStatus = state.shieldStatus,
                    onManagePermissions = onNavigateToShieldsConfig
                )
            }

            // AI Network/Port Compromise Auditor & Built-in PoC Security Lab
            item {
                AiSecurityLabCard(
                    telemetry = state.networkTelemetry,
                    auditState = state.aiCompromiseState,
                    pocReport = state.pocSuiteReport,
                    isRunningPoc = state.isRunningPocSuite,
                    appliedActionIds = state.aiAppliedActionIds,
                    onRunNetworkAudit = onRunNetworkAudit,
                    onRunPocSuite = onRunPocSuite,
                    onTestUrlSample = onTestUrlSample,
                    onExecuteAction = onExecuteAiAction
                )
            }

            // Recent Activity & Latest Zero-Days
            item {
                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        LatestZeroDaysCard(
                            state = state,
                            onSeeAll = onNavigateToThreats,
                            modifier = Modifier.weight(1f)
                        )
                        RecentActivityCard(
                            state = state,
                            onSeeAll = onNavigateToThreats,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        LatestZeroDaysCard(state = state, onSeeAll = onNavigateToThreats)
                        RecentActivityCard(state = state, onSeeAll = onNavigateToThreats)
                    }
                }
            }

            // Trend Chart
            item {
                ThreatsTrendCard(
                    trendPoints = state.trendPoints,
                    onAnalyzeHintClick = onNavigateToShieldsConfig
                )
            }
        }
    }
}

@Composable
private fun LatestZeroDaysCard(
    state: MiniSwgUiState,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    SwgCard(modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Zero-Days recientes (CISA KEV)",
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(
                    onClick = onSeeAll,
                    modifier = Modifier.testTag("dashboard_zerodays_see_all")
                ) {
                    Text("Ver todo")
                }
            }
            HorizontalDivider(color = swg.border)

            if (state.zeroDays.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BugReport,
                        contentDescription = null,
                        tint = swg.mutedText,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (state.isLoadingZeroDays) "Consultando CISA KEV..." else "Pulsa actualizar para descargar CVEs explotados",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.zeroDays.take(4).forEach { cve ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSeeAll() },
                            shape = RoundedCornerShape(8.dp),
                            color = swg.surfaceHover.copy(alpha = 0.7f)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${cve.cveId} · ${cve.vendorProject}",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = cve.vulnerabilityName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                StatusBadge(
                                    status = if (cve.knownRansomwareCampaignUse) "critical" else "high"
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
private fun RecentActivityCard(
    state: MiniSwgUiState,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    SwgCard(modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.recent_activity_title),
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(
                    onClick = onSeeAll,
                    modifier = Modifier.testTag("dashboard_activity_see_all")
                ) {
                    Text("Eventos")
                }
            }
            HorizontalDivider(color = swg.border)

            if (state.threats.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = swg.mutedText,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.empty_recent_activity),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.threats.take(5).forEach { event ->
                        val (bg, fg, icon) = when (event.action.lowercase()) {
                            "blocked", "denied", "deny" -> Triple(swg.dangerBg, swg.danger, Icons.Outlined.Block)
                            "warned", "warn", "challenge", "challenged" -> Triple(swg.warningBg, swg.warning, Icons.Outlined.PriorityHigh)
                            else -> Triple(swg.infoBg, swg.info, Icons.Outlined.Shield)
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = swg.surfaceHover.copy(alpha = 0.7f)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(bg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = fg,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = event.target,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = JetBrainsMonoFontFamily
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${event.source} · ${formatTimeOnly(event.timestampMillis)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusBadge(status = event.severity)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThreatsTrendCard(
    trendPoints: List<TrendPoint>,
    onAnalyzeHintClick: () -> Unit
) {
    val swg = LocalSwgColors.current
    SwgCard {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.threats_chart_title),
                    style = MaterialTheme.typography.titleMedium
                )
                if (trendPoints.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LegendDot(color = SwgWarning, label = "Amenazas")
                        LegendDot(color = SwgDanger, label = "Bloqueados")
                    }
                }
            }
            HorizontalDivider(color = swg.border)

            if (trendPoints.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAnalyzeHintClick() }
                        .padding(vertical = 32.dp, horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AreaChart,
                        contentDescription = null,
                        tint = swg.border,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.empty_threats_chart),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val gridColor = swg.border
                Column(modifier = Modifier.padding(16.dp)) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                    ) {
                        val maxVal = trendPoints.maxOf { maxOf(it.threats, it.blocked, 1) }.toFloat()
                        val w = size.width
                        val h = size.height
                        val stepX = if (trendPoints.size > 1) w / (trendPoints.size - 1) else w

                        for (g in 0..3) {
                            val y = h * (g / 3f)
                            drawLine(
                                color = gridColor.copy(alpha = 0.5f),
                                start = Offset(0f, y),
                                end = Offset(w, y),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        val threatPath = Path()
                        val threatFill = Path()
                        val blockedPath = Path()
                        trendPoints.forEachIndexed { idx, pt ->
                            val x = if (trendPoints.size > 1) idx * stepX else w / 2f
                            val ty = h - (pt.threats / maxVal) * (h * 0.85f) - 4.dp.toPx()
                            val by = h - (pt.blocked / maxVal) * (h * 0.85f) - 4.dp.toPx()
                            if (idx == 0) {
                                threatPath.moveTo(x, ty)
                                threatFill.moveTo(x, h)
                                threatFill.lineTo(x, ty)
                                blockedPath.moveTo(x, by)
                            } else {
                                threatPath.lineTo(x, ty)
                                threatFill.lineTo(x, ty)
                                blockedPath.lineTo(x, by)
                            }
                            if (idx == trendPoints.lastIndex) {
                                threatFill.lineTo(x, h)
                                threatFill.close()
                            }
                        }

                        drawPath(
                            path = threatFill,
                            brush = Brush.verticalGradient(
                                listOf(SwgWarning.copy(alpha = 0.25f), Color.Transparent)
                            )
                        )
                        drawPath(
                            path = threatPath,
                            color = SwgWarning,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                        drawPath(
                            path = blockedPath,
                            color = SwgDanger,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                        )

                        trendPoints.forEachIndexed { idx, pt ->
                            val x = if (trendPoints.size > 1) idx * stepX else w / 2f
                            val ty = h - (pt.threats / maxVal) * (h * 0.85f) - 4.dp.toPx()
                            drawCircle(color = SwgWarning, radius = 4.dp.toPx(), center = Offset(x, ty))
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        trendPoints.forEach { pt ->
                            Text(
                                text = pt.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
