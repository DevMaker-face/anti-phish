package com.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.PhoneDisabled
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.PhoneDisabled
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.autonomous.AutonomousThreatCache
import com.example.data.autonomous.ThreatFeedSyncJobService
import com.example.data.autonomous.ThreatNotificationHelper
import com.example.data.i18n.AppLanguage
import com.example.data.i18n.AppLocaleHelper
import com.example.data.model.AppDestination
import com.example.ui.auth.attemptAutoSignIn
import com.example.ui.components.AnalysisResultDialog
import com.example.ui.components.EmailAnalysisDialog
import com.example.ui.components.SmsAnalysisDialog
import com.example.ui.components.ToastBanner
import com.example.ui.screens.ConfigScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.FraudNumbersScreen
import com.example.ui.screens.ManualDialog
import com.example.ui.screens.ThreatsScreen
import com.example.ui.theme.LocalSwgColors
import com.example.ui.theme.MiniSwgTheme
import com.example.ui.viewmodel.MiniSwgUiState
import com.example.ui.viewmodel.MiniSwgViewModel
import com.example.ui.viewmodel.ToastMessage
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay

private data class NavTab(
    val destination: AppDestination,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val navTabs = listOf(
    NavTab(AppDestination.DASHBOARD, R.string.nav_dashboard, Icons.Filled.Dashboard, Icons.Outlined.Dashboard, "nav_dashboard"),
    NavTab(AppDestination.THREATS, R.string.nav_threats, Icons.Filled.Warning, Icons.Outlined.WarningAmber, "nav_threats"),
    NavTab(AppDestination.FRAUD_NUMBERS, R.string.nav_fraud_numbers, Icons.Filled.PhoneDisabled, Icons.Outlined.PhoneDisabled, "nav_fraud_numbers"),
    NavTab(AppDestination.CONFIG, R.string.nav_config, Icons.Filled.Tune, Icons.Outlined.Tune, "nav_config")
)

class MainActivity : ComponentActivity() {
    private val incomingSharedTextState = mutableStateOf<String?>(null)
    private val incomingDestinationState = mutableStateOf<String?>(null)
    private val incomingReportCallState = mutableStateOf<Pair<String, String>?>(null)

    override fun attachBaseContext(newBase: Context) {
        val lang = AppLanguage.fromTag(AutonomousThreatCache.getAppLanguageTag(newBase))
        super.attachBaseContext(AppLocaleHelper.createLocalizedContext(newBase, lang))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ThreatFeedSyncJobService.schedulePeriodicSync(this)
        consumeIntent(intent)
        setContent {
            val vm: MiniSwgViewModel = viewModel()
            val state by vm.uiState.collectAsStateWithLifecycle()
            val sharedText by incomingSharedTextState
            val openDest by incomingDestinationState
            val reportCall by incomingReportCallState

            MiniSwgTheme(darkTheme = state.settings.darkMode) {
                MiniSwgApp(
                    viewModel = vm,
                    state = state,
                    incomingSharedText = sharedText,
                    onIncomingSharedTextConsumed = { incomingSharedTextState.value = null },
                    incomingDestination = openDest,
                    onIncomingDestinationConsumed = { incomingDestinationState.value = null },
                    incomingReportCall = reportCall,
                    onIncomingReportCallConsumed = { incomingReportCallState.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    private fun consumeIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type == "text/plain") {
                    intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let {
                        incomingSharedTextState.value = it
                    }
                }
            }
            Intent.ACTION_PROCESS_TEXT -> {
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                    ?.takeIf { it.isNotBlank() }?.let {
                        incomingSharedTextState.value = it
                    }
            }
        }
        intent.getStringExtra(ThreatNotificationHelper.EXTRA_REPORT_PHONE)
            ?.takeIf { it.isNotBlank() }?.let { phone ->
                val stir = intent.getStringExtra(ThreatNotificationHelper.EXTRA_REPORT_STIR).orEmpty()
                incomingReportCallState.value = phone to stir.ifBlank { "UNSUPPORTED" }
            }
        intent.getStringExtra(ThreatNotificationHelper.EXTRA_OPEN_DESTINATION)
            ?.takeIf { it.isNotBlank() }?.let {
                incomingDestinationState.value = it
            }
    }
}

@Composable
private fun MiniSwgApp(
    viewModel: MiniSwgViewModel,
    state: MiniSwgUiState,
    incomingSharedText: String?,
    onIncomingSharedTextConsumed: () -> Unit,
    incomingDestination: String?,
    onIncomingDestinationConsumed: () -> Unit,
    incomingReportCall: Pair<String, String>?,
    onIncomingReportCallConsumed: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppDestination.DASHBOARD.route
    val swg = LocalSwgColors.current
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var configInitialTab by rememberSaveable { mutableStateOf("shields") }
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var localToast by remember { mutableStateOf<ToastMessage?>(null) }
    var showManualDialog by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth -> currentUser = auth.currentUser }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshAutonomousStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            scope = scope,
            onAuthSuccess = { currentUser = Firebase.auth.currentUser },
            onUnauthenticated = {}
        )
    }

    fun navigateTo(dest: AppDestination) {
        navController.navigate(dest.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(incomingSharedText) {
        if (!incomingSharedText.isNullOrBlank()) {
            val target = viewModel.autoAnalyzeIncomingText(incomingSharedText)
            if (target == "fraud_numbers") {
                navigateTo(AppDestination.FRAUD_NUMBERS)
            }
            onIncomingSharedTextConsumed()
        }
    }

    LaunchedEffect(incomingReportCall) {
        if (incomingReportCall != null) {
            viewModel.prepareFraudReportFromCall(incomingReportCall.first, incomingReportCall.second)
            navigateTo(AppDestination.FRAUD_NUMBERS)
            onIncomingReportCallConsumed()
        }
    }

    LaunchedEffect(incomingDestination) {
        when (incomingDestination) {
            "threats" -> {
                navigateTo(AppDestination.THREATS)
                onIncomingDestinationConsumed()
            }
            "fraud_numbers" -> {
                navigateTo(AppDestination.FRAUD_NUMBERS)
                onIncomingDestinationConsumed()
            }
        }
    }

    val activeBanner = localToast ?: state.statusBanner
    LaunchedEffect(activeBanner?.id) {
        if (activeBanner != null) {
            delay(4000)
            if (localToast?.id == activeBanner.id) {
                localToast = null
            } else {
                viewModel.dismissToast()
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 720.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        navTabs.forEach { tab ->
                            val selected = currentRoute == tab.destination.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(tab.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(tab.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (useRail) {
                        NavigationRail(
                            modifier = Modifier.fillMaxHeight(),
                            containerColor = MaterialTheme.colorScheme.surface,
                            header = {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(top = 12.dp, bottom = 12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(swg.primaryLight),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Shield,
                                            contentDescription = stringResource(R.string.app_name),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = stringResource(R.string.app_version),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = swg.mutedText
                                    )
                                }
                            }
                        ) {
                            Spacer(modifier = Modifier.height(8.dp))
                            navTabs.forEach { tab ->
                                val selected = currentRoute == tab.destination.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTo(tab.destination) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            IconButton(
                                onClick = { showManualDialog = true },
                                modifier = Modifier.testTag("open_manual_rail_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MenuBook,
                                    contentDescription = stringResource(R.string.manual_open_cd)
                                )
                            }
                            IconButton(
                                onClick = { viewModel.toggleDarkMode() },
                                modifier = Modifier
                                    .padding(bottom = 12.dp)
                                    .testTag("toggle_dark_mode_rail_button")
                            ) {
                                Icon(
                                    imageVector = if (state.settings.darkMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                    contentDescription = stringResource(R.string.cd_toggle_theme)
                                )
                            }
                        }
                        VerticalDivider(color = swg.border)
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (!useRail) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(swg.primaryLight),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Shield,
                                                contentDescription = stringResource(R.string.app_name),
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }

                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(42.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        color = swg.surfaceHover,
                                        border = BorderStroke(1.dp, swg.border)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Search,
                                                contentDescription = null,
                                                tint = swg.mutedText,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Box(modifier = Modifier.weight(1f)) {
                                                if (state.searchQuery.isEmpty()) {
                                                    Text(
                                                        text = stringResource(R.string.search_placeholder),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = swg.mutedText,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                BasicTextField(
                                                    value = state.searchQuery,
                                                    onValueChange = { viewModel.updateSearchQuery(it) },
                                                    singleLine = true,
                                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    ),
                                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                                    keyboardActions = KeyboardActions(
                                                        onSearch = {
                                                            keyboard?.hide()
                                                            val q = state.searchQuery.trim()
                                                            if (q.contains(".") && !q.contains(" ")) {
                                                                viewModel.analyzeUrl(q)
                                                            }
                                                        }
                                                    ),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .testTag("topbar_search_input")
                                                )
                                            }
                                            if (state.searchQuery.isNotEmpty()) {
                                                IconButton(
                                                    onClick = { viewModel.updateSearchQuery("") },
                                                    modifier = Modifier.testTag("clear_search_button")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Close,
                                                        contentDescription = stringResource(R.string.cd_clear_search),
                                                        tint = swg.mutedText,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (!useRail) {
                                        IconButton(
                                            onClick = { showManualDialog = true },
                                            modifier = Modifier.testTag("open_manual_topbar_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.MenuBook,
                                                contentDescription = stringResource(R.string.manual_open_cd),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.toggleDarkMode() },
                                            modifier = Modifier.testTag("toggle_dark_mode_button")
                                        ) {
                                            Icon(
                                                imageVector = if (state.settings.darkMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                                contentDescription = stringResource(R.string.cd_toggle_theme),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(color = swg.border)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            NavHost(
                                navController = navController,
                                startDestination = AppDestination.DASHBOARD.route,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 1100.dp)
                            ) {
                                composable(AppDestination.DASHBOARD.route) {
                                    DashboardScreen(
                                        state = state,
                                        onSyncIntel = { viewModel.syncAllFeeds() },
                                        onUpdateAutonomousSettings = { viewModel.updateAutonomousSettings(it) },
                                        onRefreshAutonomousStatus = { viewModel.refreshAutonomousStatus() },
                                        onNavigateToThreats = { navigateTo(AppDestination.THREATS) },
                                        onNavigateToShieldsConfig = {
                                            configInitialTab = "shields"
                                            navigateTo(AppDestination.CONFIG)
                                        }
                                    )
                                }
                                composable(AppDestination.THREATS.route) {
                                    ThreatsScreen(
                                        state = state,
                                        onSyncFeeds = { viewModel.syncAllFeeds() },
                                        onRefreshZeroDays = { viewModel.refreshZeroDays() },
                                        onClearThreats = { viewModel.clearThreats() }
                                    )
                                }
                                composable(AppDestination.FRAUD_NUMBERS.route) {
                                    FraudNumbersScreen(
                                        currentUser = currentUser,
                                        searchQuery = state.searchQuery,
                                        pendingDraft = state.pendingFraudDraft,
                                        onDraftConsumed = { viewModel.consumePendingFraudDraft() },
                                        onCommunityCountChanged = { viewModel.updateCommunityCount(it) },
                                        onCommunityReportsSynced = { viewModel.syncCommunityNumbersCache(it) },
                                        onToast = { localToast = it }
                                    )
                                }
                                composable(AppDestination.CONFIG.route) {
                                    ConfigScreen(
                                        state = state,
                                        currentUser = currentUser,
                                        initialTab = configInitialTab,
                                        onSaveDns = { viewModel.saveDnsConfig(it) },
                                        onSaveTls = { viewModel.saveTlsConfig(it) },
                                        onUpdateAutonomousSettings = { viewModel.updateAutonomousSettings(it) },
                                        onRefreshAutonomousStatus = { viewModel.refreshAutonomousStatus() },
                                        onSyncPublicSpam = { viewModel.syncPublicSpamPhoneFeeds() },
                                        onToast = { localToast = it }
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = activeBanner != null,
                    enter = slideInVertically { -it } + fadeIn(),
                    exit = slideOutVertically { -it } + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .widthIn(max = 460.dp)
                ) {
                    activeBanner?.let { banner ->
                        ToastBanner(
                            title = banner.title,
                            message = banner.message,
                            type = banner.type,
                            modifier = Modifier.clickable {
                                if (localToast?.id == banner.id) localToast = null else viewModel.dismissToast()
                            }
                        )
                    }
                }
            }
        }
    }

    if (state.showAnalysisDialog && state.latestAnalysis != null) {
        AnalysisResultDialog(
            score = state.latestAnalysis,
            onDismiss = { viewModel.dismissAnalysisDialog() }
        )
    }

    if (state.showEmailDialog && state.latestEmailAnalysis != null) {
        EmailAnalysisDialog(
            result = state.latestEmailAnalysis,
            onDismiss = { viewModel.dismissEmailDialog() }
        )
    }

    if (state.showSmsDialog && state.latestSmsAnalysis != null) {
        SmsAnalysisDialog(
            result = state.latestSmsAnalysis,
            onReportToCommunity = {
                viewModel.dismissSmsDialog()
                viewModel.prepareFraudReportFromSms(state.latestSmsAnalysis)
                navigateTo(AppDestination.FRAUD_NUMBERS)
            },
            onDismiss = { viewModel.dismissSmsDialog() }
        )
    }

    if (showManualDialog) {
        val currentLang = remember(state.autonomousSettings.appLanguageTag) {
            AppLanguage.fromTag(state.autonomousSettings.appLanguageTag)
        }
        ManualDialog(
            currentLanguage = currentLang,
            onDismiss = { showManualDialog = false },
            onOpenLanguagePicker = {
                showManualDialog = false
                configInitialTab = "shields"
                navigateTo(AppDestination.CONFIG)
            }
        )
    }
}
