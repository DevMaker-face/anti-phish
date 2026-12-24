package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.PhoneDisabled
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.autonomous.AutonomousThreatCache
import com.example.data.autonomous.RecentScreenedCall
import com.example.data.engine.SmishingAnalyzer
import com.example.data.model.AttestationLevel
import com.example.data.model.FraudChannelType
import com.example.data.model.FraudNumberReport
import com.example.data.model.FraudThreatVector
import com.example.data.model.PendingFraudDraft
import com.example.data.model.ScamCategory
import com.example.data.model.StirShakenStatus
import com.example.data.model.UserActionTaken
import com.example.data.repository.FraudNumbersRepository
import com.example.ui.auth.onGoogleSignInClicked
import com.example.ui.components.PageHeader
import com.example.ui.components.SwgCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalSwgColors
import com.example.ui.viewmodel.FraudDirectoryUiState
import com.example.ui.viewmodel.FraudNumbersViewModel
import com.example.ui.viewmodel.ToastMessage
import com.google.firebase.auth.FirebaseUser

@Composable
fun FraudNumbersScreen(
    currentUser: FirebaseUser?,
    searchQuery: String,
    pendingDraft: PendingFraudDraft?,
    onDraftConsumed: () -> Unit,
    onCommunityCountChanged: (Int) -> Unit,
    onCommunityReportsSynced: (List<FraudNumberReport>) -> Unit,
    onToast: (ToastMessage) -> Unit,
    onPickScreenshotForAi: (Uri) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (currentUser == null) {
        FraudAuthGateCard(
            modifier = modifier,
            onToast = onToast,
            onPickScreenshotForAi = onPickScreenshotForAi
        )
    } else {
        val uid = currentUser.uid
        val context = LocalContext.current
        key(uid) {
            val vm: FraudNumbersViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        FraudNumbersViewModel(
                            repository = FraudNumbersRepository(context.applicationContext),
                            currentUserId = uid
                        )
                    }
                }
            )
            FraudDirectoryContent(
                viewModel = vm,
                searchQuery = searchQuery,
                pendingDraft = pendingDraft,
                onDraftConsumed = onDraftConsumed,
                onCommunityCountChanged = onCommunityCountChanged,
                onCommunityReportsSynced = onCommunityReportsSynced,
                onToast = onToast,
                onPickScreenshotForAi = onPickScreenshotForAi,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun FraudAuthGateCard(
    onToast: (ToastMessage) -> Unit,
    onPickScreenshotForAi: (Uri) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isLoading by remember { mutableStateOf(false) }
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickScreenshotForAi(uri)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            PageHeader(
                title = stringResource(R.string.fraud_numbers_title),
                subtitle = stringResource(R.string.fraud_numbers_subtitle)
            )
        }
        item {
            SwgCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Groups,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "Directorio comunitario anti-fraude",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Inicia sesión con tu cuenta de Google para consultar y reportar números fraudulentos (formato E.164, motivo, categoría, vector vishing/smishing, STIR/SHAKEN y hash SHA-256 privado del SMS) compartidos con otros usuarios de la app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            isLoading = true
                            onGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                scope = scope,
                                onAuthSuccess = {
                                    isLoading = false
                                    onToast(
                                        ToastMessage(
                                            title = "Sesión iniciada",
                                            message = "Conectado al directorio comunitario",
                                            type = "success"
                                        )
                                    )
                                },
                                onAuthError = { msg ->
                                    isLoading = false
                                    onToast(
                                        ToastMessage(
                                            title = "Error de acceso",
                                            message = msg,
                                            type = "error"
                                        )
                                    )
                                },
                                onAuthCancelled = { isLoading = false }
                            )
                        },
                        enabled = !isLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("google_sign_in_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Conectando...")
                        } else {
                            Icon(Icons.Outlined.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Iniciar sesión con Google")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("fraud_auth_ai_screenshot_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Outlined.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.ai_fraud_scan_screenshot_btn))
                    }
                }
            }
        }
    }
}

@Composable
private fun FraudDirectoryContent(
    viewModel: FraudNumbersViewModel,
    searchQuery: String,
    pendingDraft: PendingFraudDraft?,
    onDraftConsumed: () -> Unit,
    onCommunityCountChanged: (Int) -> Unit,
    onCommunityReportsSynced: (List<FraudNumberReport>) -> Unit,
    onToast: (ToastMessage) -> Unit,
    onPickScreenshotForAi: (Uri) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickScreenshotForAi(uri)
    }
    val swg = LocalSwgColors.current
    val dirState by viewModel.reportsState.collectAsStateWithLifecycle()
    val confirmedIds by viewModel.confirmedIds.collectAsStateWithLifecycle()
    val isSubmitting by viewModel.isSubmitting.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()

    var filterMode by rememberSaveable { mutableStateOf("all") }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var activeDraft by remember { mutableStateOf<PendingFraudDraft?>(null) }
    var editingReport by remember { mutableStateOf<FraudNumberReport?>(null) }
    val context = LocalContext.current
    var recentCalls by remember { mutableStateOf(AutonomousThreatCache.getRecentScreenedCalls(context)) }
    val publicSpamCount = remember(dirState) {
        AutonomousThreatCache.getPublicSpamNumbersSnapshot(context).size
    }
    val publicSpamEnabled = remember(dirState) {
        AutonomousThreatCache.loadSettings(context).enablePublicSpamPhoneFeeds
    }

    LaunchedEffect(feedback?.id) {
        feedback?.let {
            onToast(it)
            viewModel.clearFeedback()
        }
    }

    LaunchedEffect(pendingDraft) {
        if (pendingDraft != null) {
            activeDraft = pendingDraft
            editingReport = null
            showCreateDialog = true
            onDraftConsumed()
        }
    }

    LaunchedEffect(dirState) {
        if (dirState is FraudDirectoryUiState.Success) {
            val list = (dirState as FraudDirectoryUiState.Success).reports
            onCommunityCountChanged(list.size)
            onCommunityReportsSynced(list)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            PageHeader(
                title = stringResource(R.string.fraud_numbers_title),
                subtitle = stringResource(R.string.fraud_numbers_subtitle),
                trailing = {
                    Button(
                        onClick = {
                            activeDraft = null
                            editingReport = null
                            showCreateDialog = true
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("add_fraud_report_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reportar")
                    }
                }
            )
        }

        item {
            OutlinedButton(
                onClick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("fraud_ai_screenshot_button"),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Outlined.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.ai_fraud_scan_screenshot_btn))
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = filterMode == "all",
                    onClick = { filterMode = "all" },
                    label = { Text("Todos") },
                    modifier = Modifier.testTag("fraud_filter_all")
                )
                FilterChip(
                    selected = filterMode == "mine",
                    onClick = { filterMode = "mine" },
                    label = { Text("Mis reportes") },
                    modifier = Modifier.testTag("fraud_filter_mine")
                )
                FilterChip(
                    selected = filterMode == "smishing",
                    onClick = { filterMode = "smishing" },
                    label = { Text("Smishing") },
                    modifier = Modifier.testTag("fraud_filter_smishing")
                )
                FilterChip(
                    selected = filterMode == "vishing",
                    onClick = { filterMode = "vishing" },
                    label = { Text("Vishing") },
                    modifier = Modifier.testTag("fraud_filter_vishing")
                )
            }
        }

        if (publicSpamEnabled && publicSpamCount > 0) {
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = swg.infoBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Listas públicas activas: $publicSpamCount números spam/robocall (FTC DNC + AI-Number-Blocklist) protegiendo tus llamadas localmente.",
                        style = MaterialTheme.typography.bodySmall,
                        color = swg.info,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }

        if (recentCalls.isNotEmpty()) {
            item {
                RecentScreenedCallsCard(
                    calls = recentCalls.take(8),
                    onReportCall = { call ->
                        val stirEnum = enumValues<StirShakenStatus>()
                            .firstOrNull { it.name == call.stirStatus } ?: StirShakenStatus.UNSUPPORTED
                        activeDraft = PendingFraudDraft(
                            phoneNumber = call.phoneNumber,
                            channelType = FraudChannelType.VOICE,
                            threatVector = FraudThreatVector.VISHING,
                            stirShakenStatus = stirEnum,
                            reason = "Llamada reciente detectada en el móvil (${call.outcome})"
                        )
                        editingReport = null
                        showCreateDialog = true
                    },
                    onClear = {
                        AutonomousThreatCache.clearRecentScreenedCalls(context)
                        recentCalls = emptyList()
                    }
                )
            }
        }

        when (val current = dirState) {
            is FraudDirectoryUiState.Loading -> item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            is FraudDirectoryUiState.Error -> item {
                SwgCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Error cargando reportes",
                            style = MaterialTheme.typography.titleSmall,
                            color = swg.danger
                        )
                        Text(
                            text = current.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            is FraudDirectoryUiState.Success -> {
                val q = searchQuery.trim().lowercase()
                val filtered = current.reports.filter { r ->
                    val matchesFilter = when (filterMode) {
                        "mine" -> r.userId == viewModel.currentUserId
                        "smishing" -> r.threatVector == FraudThreatVector.SMISHING.name
                        "vishing" -> r.threatVector == FraudThreatVector.VISHING.name
                        else -> true
                    }
                    val matchesQuery = q.isEmpty() ||
                        r.phoneNumber.lowercase().contains(q) ||
                        r.reason.lowercase().contains(q) ||
                        r.scamCategory.lowercase().contains(q) ||
                        r.landingUrlDomain.orEmpty().lowercase().contains(q)
                    matchesFilter && matchesQuery
                }

                if (filtered.isEmpty()) {
                    item {
                        SwgCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp, horizontal = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PhoneDisabled,
                                    contentDescription = null,
                                    tint = swg.mutedText,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "No hay números registrados todavía con este filtro.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { report ->
                        val isOwner = report.userId == viewModel.currentUserId
                        val alreadyConfirmed = confirmedIds.contains(report.id)
                        FraudReportCard(
                            report = report,
                            isOwner = isOwner,
                            alreadyConfirmed = alreadyConfirmed,
                            onConfirm = { viewModel.confirmReport(report) },
                            onEdit = {
                                editingReport = report
                                activeDraft = null
                                showCreateDialog = true
                            },
                            onDelete = { viewModel.deleteReport(report.id) }
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        FraudReportDialog(
            editingReport = editingReport,
            draft = activeDraft,
            isSubmitting = isSubmitting,
            onDismiss = { showCreateDialog = false },
            onSave = { phone, cc, channel, vector, category, stir, att, reason, action, domain, hash ->
                val target = editingReport
                if (target != null) {
                    viewModel.updateReport(
                        reportId = target.id,
                        channelType = channel,
                        threatVector = vector,
                        scamCategory = category,
                        stirShakenStatus = stir,
                        attestationLevel = att,
                        reason = reason,
                        userActionTaken = action,
                        landingUrlDomain = domain,
                        onDone = { showCreateDialog = false }
                    )
                } else {
                    viewModel.submitReport(
                        rawPhone = phone,
                        countryCode = cc,
                        channelType = channel,
                        threatVector = vector,
                        scamCategory = category,
                        stirShakenStatus = stir,
                        attestationLevel = att,
                        reason = reason,
                        userActionTaken = action,
                        landingUrlDomain = domain,
                        messageBodyHash = hash,
                        onDone = { showCreateDialog = false }
                    )
                }
            }
        )
    }
}

@Composable
private fun FraudReportCard(
    report: FraudNumberReport,
    isOwner: Boolean,
    alreadyConfirmed: Boolean,
    onConfirm: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val swg = LocalSwgColors.current
    val category = enumValues<ScamCategory>().firstOrNull { it.name == report.scamCategory } ?: ScamCategory.OTHER
    val vector = enumValues<FraudThreatVector>().firstOrNull { it.name == report.threatVector } ?: FraudThreatVector.SMISHING
    val channel = enumValues<FraudChannelType>().firstOrNull { it.name == report.channelType } ?: FraudChannelType.SMS
    val stir = enumValues<StirShakenStatus>().firstOrNull { it.name == report.stirShakenStatus } ?: StirShakenStatus.UNSUPPORTED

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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = report.phoneNumber,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        text = "${category.label} · ${vector.label} (${channel.name})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(color = swg.dangerBg, shape = RoundedCornerShape(16.dp)) {
                    Text(
                        text = "${report.reportCount} rep.",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = swg.danger,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = report.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(color = swg.surfaceHover, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = "STIR: ${stir.name.take(6)} · Niv. ${report.attestationLevel}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
                report.countryCode?.takeIf { it.isNotBlank() }?.let { cc ->
                    Surface(color = swg.infoBg, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = cc,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = swg.info,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (!report.landingUrlDomain.isNullOrBlank()) {
                Text(
                    text = "Dominio asociado: ${report.landingUrlDomain}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!report.messageBodyHash.isNullOrBlank()) {
                Text(
                    text = "Hash SMS SHA-256: ${report.messageBodyHash.take(20)}…",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = swg.mutedText
                )
            }

            HorizontalDivider(color = swg.border.copy(alpha = 0.6f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isOwner) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("edit_fraud_report_${report.id}")
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Editar reporte", modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_fraud_report_${report.id}")
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Eliminar reporte", tint = swg.danger, modifier = Modifier.size(18.dp))
                    }
                } else {
                    OutlinedButton(
                        onClick = onConfirm,
                        enabled = !alreadyConfirmed,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("confirm_fraud_report_${report.id}"),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Outlined.ThumbUp, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (alreadyConfirmed) "Confirmado" else "Confirmar (+1)")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FraudReportDialog(
    editingReport: FraudNumberReport?,
    draft: PendingFraudDraft?,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        phone: String,
        countryCode: String?,
        channel: FraudChannelType,
        vector: FraudThreatVector,
        category: ScamCategory,
        stir: StirShakenStatus,
        attestation: AttestationLevel,
        reason: String,
        action: UserActionTaken,
        domain: String?,
        hash: String?
    ) -> Unit
) {
    val isEditing = editingReport != null
    var phone by remember { mutableStateOf(editingReport?.phoneNumber ?: draft?.phoneNumber.orEmpty()) }
    var countryCode by remember { mutableStateOf(editingReport?.countryCode.orEmpty()) }
    var channel by remember {
        mutableStateOf(
            enumValues<FraudChannelType>().firstOrNull { it.name == editingReport?.channelType }
                ?: draft?.channelType ?: FraudChannelType.SMS
        )
    }
    var vector by remember {
        mutableStateOf(
            enumValues<FraudThreatVector>().firstOrNull { it.name == editingReport?.threatVector }
                ?: draft?.threatVector ?: FraudThreatVector.SMISHING
        )
    }
    var category by remember {
        mutableStateOf(
            enumValues<ScamCategory>().firstOrNull { it.name == editingReport?.scamCategory }
                ?: draft?.scamCategory ?: ScamCategory.OTHER
        )
    }
    var stir by remember {
        mutableStateOf(
            enumValues<StirShakenStatus>().firstOrNull { it.name == editingReport?.stirShakenStatus }
                ?: draft?.stirShakenStatus ?: StirShakenStatus.UNSUPPORTED
        )
    }
    var attestation by remember {
        mutableStateOf(
            enumValues<AttestationLevel>().firstOrNull { it.name == editingReport?.attestationLevel }
                ?: AttestationLevel.NONE
        )
    }
    var userAction by remember {
        mutableStateOf(
            enumValues<UserActionTaken>().firstOrNull { it.name == editingReport?.userActionTaken }
                ?: UserActionTaken.BLOCKED_LOCALLY
        )
    }
    var reason by remember { mutableStateOf(editingReport?.reason ?: draft?.reason.orEmpty()) }
    var landingDomain by remember { mutableStateOf(editingReport?.landingUrlDomain ?: draft?.landingUrlDomain.orEmpty()) }
    var messageHash by remember { mutableStateOf(editingReport?.messageBodyHash ?: draft?.messageBodyHash.orEmpty()) }

    val normalizedPreview = SmishingAnalyzer.normalizeToE164(phone)
    val phoneValid = isEditing || SmishingAnalyzer.isValidE164(normalizedPreview)
    val reasonValid = reason.trim().length in 5..600

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEditing) "Editar reporte" else "Reportar número fraudulento") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    enabled = !isEditing,
                    label = { Text("Número (formato E.164)") },
                    placeholder = { Text("+34912345678") },
                    isError = phone.isNotBlank() && !phoneValid,
                    supportingText = {
                        if (!isEditing) Text("Normalizado: ${normalizedPreview.ifBlank { "+código..." }}")
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fraud_phone_input")
                )
                OutlinedTextField(
                    value = countryCode,
                    onValueChange = { countryCode = it.uppercase().filter { c -> c in 'A'..'Z' }.take(2) },
                    label = { Text("País ISO (opcional, ej. ES, MX, US)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                EnumDropdown(
                    label = "Canal",
                    selected = channel.label,
                    options = FraudChannelType.entries.map { it to it.label },
                    onSelected = { channel = it }
                )
                EnumDropdown(
                    label = "Vector de amenaza",
                    selected = vector.label,
                    options = FraudThreatVector.entries.map { it to it.label },
                    onSelected = { vector = it }
                )
                EnumDropdown(
                    label = "Categoría del fraude",
                    selected = category.label,
                    options = ScamCategory.entries.map { it to it.label },
                    onSelected = { category = it }
                )
                EnumDropdown(
                    label = "Estado STIR/SHAKEN",
                    selected = stir.label,
                    options = StirShakenStatus.entries.map { it to it.label },
                    onSelected = { stir = it }
                )
                EnumDropdown(
                    label = "Nivel de atestación",
                    selected = attestation.label,
                    options = AttestationLevel.entries.map { it to it.label },
                    onSelected = { attestation = it }
                )
                EnumDropdown(
                    label = "Acción tomada",
                    selected = userAction.label,
                    options = UserActionTaken.entries.map { it to it.label },
                    onSelected = { userAction = it }
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it.take(600) },
                    label = { Text("Motivo / descripción (mín. 5 caracteres)") },
                    minLines = 3,
                    maxLines = 5,
                    isError = reason.isNotBlank() && !reasonValid,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fraud_reason_input")
                )
                OutlinedTextField(
                    value = landingDomain,
                    onValueChange = { landingDomain = it.take(253) },
                    label = { Text("Dominio malicioso asociado (opcional)") },
                    placeholder = { Text("correos-pago-falso.xyz") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (messageHash.isNotBlank()) {
                    OutlinedTextField(
                        value = messageHash,
                        onValueChange = { messageHash = it.take(64) },
                        label = { Text("Hash SHA-256 del SMS (privado)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        normalizedPreview,
                        countryCode.takeIf { it.length == 2 },
                        channel,
                        vector,
                        category,
                        stir,
                        attestation,
                        reason,
                        userAction,
                        landingDomain.takeIf { it.isNotBlank() },
                        messageHash.takeIf { it.length == 64 }
                    )
                },
                enabled = !isSubmitting && phoneValid && reasonValid,
                modifier = Modifier.testTag("save_fraud_report_button")
            ) {
                Text(if (isSubmitting) "Guardando..." else "Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> EnumDropdown(
    label: String,
    selected: String,
    options: List<Pair<T, String>>,
    onSelected: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it }
    ) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onSelected(value)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun RecentScreenedCallsCard(
    calls: List<RecentScreenedCall>,
    onReportCall: (RecentScreenedCall) -> Unit,
    onClear: () -> Unit
) {
    val swg = LocalSwgColors.current
    val fmt = remember { java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault()) }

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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Llamadas recientes detectadas",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = "Capturadas por Escudo de Llamadas (sin permiso READ_CALL_LOG).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onClear,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("clear_recent_calls_button")
                ) {
                    Text("Limpiar")
                }
            }
            HorizontalDivider(color = swg.border.copy(alpha = 0.6f))
            calls.forEach { call ->
                val dateLabel = remember(call.timestampMillis) {
                    if (call.timestampMillis > 0L) fmt.format(java.util.Date(call.timestampMillis)) else ""
                }
                val badgeText = when (call.outcome) {
                    "blocked" -> "Bloq."
                    "warned" -> "Aviso"
                    "silenced" -> "Silen."
                    else -> "Entr."
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = call.phoneNumber,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.SemiBold
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$dateLabel · $badgeText · STIR: ${call.stirStatus.take(6)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = { onReportCall(call) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("report_recent_call_${call.phoneNumber.filter { it.isDigit() }}"),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Reportar")
                    }
                }
            }
        }
    }
}
