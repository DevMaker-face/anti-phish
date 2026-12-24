package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.RssFeed
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ai.AiCveTriage
import com.example.data.ai.AiDefenseAction
import com.example.data.ai.AiDefenseVerdict
import com.example.data.ai.AiUiState
import com.example.data.model.ThreatEvent
import com.example.data.model.ThreatFeed
import com.example.data.model.ZeroDayCve
import com.example.ui.components.AiCveTriagePanel
import com.example.ui.components.AiVerdictVisualPanel
import com.example.ui.components.PageHeader
import com.example.ui.components.StatusBadge
import com.example.ui.components.SwgCard
import com.example.ui.components.formatTimeOnly
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalSwgColors
import com.example.ui.viewmodel.MiniSwgUiState
import kotlin.math.roundToInt

@Composable
fun ThreatsScreen(
    state: MiniSwgUiState,
    onSyncFeeds: () -> Unit,
    onRefreshZeroDays: () -> Unit,
    onClearThreats: () -> Unit,
    onTrustEvent: (ThreatEvent) -> Unit = {},
    onTriageCveWithAi: (ZeroDayCve) -> Unit = {},
    onAnalyzeEventWithAi: (ThreatEvent) -> Unit = {},
    onExecuteAiAction: (AiDefenseAction) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val swg = LocalSwgColors.current
    var activeTab by rememberSaveable { mutableStateOf("zerodays") }
    var onlyRansomware by rememberSaveable { mutableStateOf(false) }

    val cves = if (onlyRansomware) {
        state.filteredZeroDays.filter { it.knownRansomwareCampaignUse }
    } else {
        state.filteredZeroDays
    }
    val events = state.filteredThreats

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            PageHeader(
                title = stringResource(R.string.threats_title),
                subtitle = stringResource(R.string.threats_subtitle),
                trailing = if (activeTab == "events" && state.threats.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = onClearThreats,
                            modifier = Modifier.testTag("clear_threats_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Limpiar eventos"
                            )
                        }
                    }
                } else null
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
                    selected = activeTab == "zerodays",
                    onClick = { activeTab = "zerodays" },
                    label = { Text("Zero-Day / CVE (${state.zeroDays.size})") },
                    leadingIcon = { Icon(Icons.Outlined.BugReport, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("threats_tab_zerodays")
                )
                FilterChip(
                    selected = activeTab == "feeds",
                    onClick = { activeTab = "feeds" },
                    label = { Text("Feeds IOC (${state.feeds.size})") },
                    leadingIcon = { Icon(Icons.Outlined.RssFeed, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("threats_tab_feeds")
                )
                FilterChip(
                    selected = activeTab == "events",
                    onClick = { activeTab = "events" },
                    label = { Text("Eventos (${events.size})") },
                    leadingIcon = { Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("threats_tab_events")
                )
            }
        }

        when (activeTab) {
            "zerodays" -> {
                item {
                    SwgCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Catálogo oficial CISA KEV",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = state.zeroDayError
                                        ?: "Vulnerabilidades explotadas activamente (zero-days) sin API key.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (state.zeroDayError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = onRefreshZeroDays,
                                enabled = !state.isLoadingZeroDays,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("refresh_zerodays_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                if (state.isLoadingZeroDays) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (state.isLoadingZeroDays) "Cargando" else "Actualizar")
                            }
                        }
                    }
                }
                item {
                    FilterChip(
                        selected = onlyRansomware,
                        onClick = { onlyRansomware = !onlyRansomware },
                        label = { Text("Solo campañas ransomware") },
                        modifier = Modifier.testTag("filter_ransomware_chip")
                    )
                }

                if (cves.isEmpty()) {
                    item {
                        SwgCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp, horizontal = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Outlined.BugReport, contentDescription = null, tint = swg.mutedText, modifier = Modifier.size(38.dp))
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = if (state.isLoadingZeroDays) "Descargando catálogo CISA KEV..." else "Sin resultados. Pulsa Actualizar para descargar los últimos CVEs.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(cves, key = { it.cveId }) { cve ->
                        ZeroDayCard(
                            cve = cve,
                            triageState = state.aiCveTriages[cve.cveId] ?: AiUiState.Idle,
                            appliedActionIds = state.aiAppliedActionIds,
                            onRunAiTriage = { onTriageCveWithAi(cve) },
                            onExecuteAiAction = onExecuteAiAction
                        )
                    }
                }
            }

            "feeds" -> {
                item {
                    SwgCard {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.threat_feeds_title),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "${state.stats.blocklistEntries} IOCs en memoria + ${state.zeroDays.size} CVEs",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = onSyncFeeds,
                                    enabled = !state.isSyncingFeeds,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("sync_feeds_button"),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    if (state.isSyncingFeeds) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (state.isSyncingFeeds) "Sync..." else "Sincronizar")
                                }
                            }
                            HorizontalDivider(color = swg.border)
                            state.feeds.forEachIndexed { idx, feed ->
                                ThreatFeedRow(feed = feed)
                                if (idx < state.feeds.lastIndex) HorizontalDivider(color = swg.border.copy(alpha = 0.6f))
                            }
                        }
                    }
                }
            }

            else -> {
                if (events.isEmpty()) {
                    item {
                        SwgCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp, horizontal = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Outlined.Shield, contentDescription = null, tint = swg.mutedText, modifier = Modifier.size(40.dp))
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = stringResource(R.string.empty_threats_list),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(events, key = { it.id }) { event ->
                        val eventAiState = if (state.aiVerdictTargetKey == "event:${event.id}") {
                            state.aiVerdictState
                        } else {
                            AiUiState.Idle
                        }
                        ThreatEventCard(
                            event = event,
                            aiState = eventAiState,
                            appliedActionIds = state.aiAppliedActionIds,
                            onTrust = { onTrustEvent(event) },
                            onAnalyzeAi = { onAnalyzeEventWithAi(event) },
                            onExecuteAiAction = onExecuteAiAction
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZeroDayCard(
    cve: ZeroDayCve,
    triageState: AiUiState<AiCveTriage>,
    appliedActionIds: Set<String>,
    onRunAiTriage: () -> Unit,
    onExecuteAiAction: (AiDefenseAction) -> Unit
) {
    val swg = LocalSwgColors.current
    var expanded by rememberSaveable(cve.cveId) { mutableStateOf(false) }

    SwgCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = cve.cveId,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${cve.vendorProject} · ${cve.product}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                if (cve.knownRansomwareCampaignUse) {
                    Surface(color = swg.dangerBg, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = "RANSOMWARE",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = swg.danger,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                } else {
                    StatusBadge(status = "high")
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "Contraer" else "Expandir",
                    tint = swg.mutedText
                )
            }

            Text(
                text = cve.vulnerabilityName,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
            )
            Text(
                text = "Añadida: ${cve.dateAdded} · Límite parche: ${cve.dueDate}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = swg.mutedText
            )

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = swg.border.copy(alpha = 0.6f))
                    Text(
                        text = cve.shortDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        color = swg.warningBg,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Acción requerida: ${cve.requiredAction}",
                            style = MaterialTheme.typography.bodySmall,
                            color = swg.warning,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    if (cve.cwes.isNotEmpty()) {
                        Text(
                            text = "CWE: ${cve.cwes.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = swg.mutedText
                        )
                    }
                    AiCveTriagePanel(
                        triageState = triageState,
                        appliedActionIds = appliedActionIds,
                        onRunTriage = onRunAiTriage,
                        onExecuteAction = onExecuteAiAction
                    )
                }
            }
        }
    }
}

@Composable
private fun ThreatFeedRow(feed: ThreatFeed) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = feed.name,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                )
                val meta = buildString {
                    append(feed.format.uppercase())
                    append(" · ")
                    append(feed.tags.joinToString(", "))
                    if (feed.entryCount > 0) append(" · ${feed.entryCount} entradas")
                    feed.lastSyncMillis?.let { append(" · ${formatTimeOnly(it)}") }
                }
                Text(
                    text = feed.errorMessage ?: meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (feed.errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusBadge(status = feed.status)
        }
        if (feed.requiresAuthNote != null) {
            Text(
                text = "Nota: ${feed.requiresAuthNote}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ThreatEventCard(
    event: ThreatEvent,
    aiState: AiUiState<AiDefenseVerdict>,
    appliedActionIds: Set<String>,
    onTrust: () -> Unit,
    onAnalyzeAi: () -> Unit,
    onExecuteAiAction: (AiDefenseAction) -> Unit
) {
    val swg = LocalSwgColors.current
    val canTrust = event.action != "allowed" && event.severity != "clean" && event.target.isNotBlank()
    SwgCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = event.target,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                StatusBadge(status = event.severity)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusBadge(status = event.action)
                Text(
                    text = event.threatType,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${event.score.roundToInt()}/100",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                )
            }

            if (event.reason.isNotBlank()) {
                Text(
                    text = event.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            AiVerdictVisualPanel(
                verdictState = aiState,
                appliedActionIds = appliedActionIds,
                onRunAnalysis = onAnalyzeAi,
                onExecuteAction = onExecuteAiAction,
                buttonLabel = "Veredicto y control IA"
            )

            if (canTrust) {
                OutlinedButton(
                    onClick = onTrust,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("trust_event_button_${event.id}"),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("No es amenaza · Confiar")
                }
            }

            HorizontalDivider(color = swg.border.copy(alpha = 0.6f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatTimestamp(event.timestampMillis),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = swg.mutedText
                )
                Text(
                    text = event.source,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = swg.mutedText
                )
            }
        }
    }
}
