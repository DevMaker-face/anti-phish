package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.autonomous.AutonomousSettings
import com.example.data.autonomous.AutonomousThreatCache
import com.example.data.autonomous.OtaCheckResult
import com.example.data.autonomous.OtaReleaseInfo
import com.example.data.autonomous.OtaUpdateManager
import com.example.data.autonomous.OtaVersionComparator
import com.example.data.autonomous.PublicSpamPhoneFeedClient
import com.example.data.autonomous.ShieldStatus
import com.example.data.autonomous.ThreatNotificationHelper
import com.example.data.engine.EmailSpoofingAnalyzer
import com.example.data.engine.ReputationEngine
import com.example.data.engine.SmishingAnalyzer
import com.example.data.engine.ThreatDeduplicator
import com.example.data.model.AppSettings
import com.example.data.model.DashboardStats
import com.example.data.model.DnsConfig
import com.example.data.model.EmailAnalysisResult
import com.example.data.model.FraudChannelType
import com.example.data.model.FraudNumberReport
import com.example.data.model.FraudThreatVector
import com.example.data.model.PendingFraudDraft
import com.example.data.model.ReputationScore
import com.example.data.model.SmsAnalysisResult
import com.example.data.model.StirShakenStatus
import com.example.data.model.ThreatEvent
import com.example.data.model.ThreatFeed
import com.example.data.model.TlsConfig
import com.example.data.model.TrendPoint
import com.example.data.model.ZeroDayCve
import com.example.data.repository.MiniSwgNetworkClient
import com.example.data.repository.MiniSwgStore
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ToastMessage(
    val id: Long = System.currentTimeMillis(),
    val title: String,
    val message: String,
    val type: String = "info" // success, error, warning, info
)

data class MiniSwgUiState(
    val settings: AppSettings = AppSettings(),
    val stats: DashboardStats = DashboardStats(),
    val threats: List<ThreatEvent> = emptyList(),
    val feeds: List<ThreatFeed> = MiniSwgNetworkClient.defaultFeeds,
    val zeroDays: List<ZeroDayCve> = emptyList(),
    val searchQuery: String = "",
    val isAnalyzingUrl: Boolean = false,
    val isAnalyzingEmail: Boolean = false,
    val isSyncingFeeds: Boolean = false,
    val isSyncingPublicSpam: Boolean = false,
    val isLoadingZeroDays: Boolean = false,
    val zeroDayError: String? = null,
    val latestAnalysis: ReputationScore? = null,
    val showAnalysisDialog: Boolean = false,
    val latestEmailAnalysis: EmailAnalysisResult? = null,
    val showEmailDialog: Boolean = false,
    val latestSmsAnalysis: SmsAnalysisResult? = null,
    val showSmsDialog: Boolean = false,
    val pendingFraudDraft: PendingFraudDraft? = null,
    val statusBanner: ToastMessage? = null,
    val lastSyncLabel: String = "",
    val configSaveMessage: String? = null,
    val configSaveSection: String? = null,
    val autonomousSettings: AutonomousSettings = AutonomousSettings(),
    val shieldStatus: ShieldStatus = ShieldStatus(),
    val isCheckingOta: Boolean = false,
    val otaCheckResult: OtaCheckResult? = null,
    val availableOtaRelease: OtaReleaseInfo? = null,
    val showOtaDialog: Boolean = false
) {
    val filteredThreats: List<ThreatEvent>
        get() {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) return threats
            return threats.filter {
                it.target.lowercase().contains(q) ||
                    it.threatType.lowercase().contains(q) ||
                    it.severity.lowercase().contains(q) ||
                    it.action.lowercase().contains(q) ||
                    it.source.lowercase().contains(q) ||
                    it.reason.lowercase().contains(q)
            }
        }

    val filteredZeroDays: List<ZeroDayCve>
        get() {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) return zeroDays
            return zeroDays.filter {
                it.cveId.lowercase().contains(q) ||
                    it.vendorProject.lowercase().contains(q) ||
                    it.product.lowercase().contains(q) ||
                    it.vulnerabilityName.lowercase().contains(q) ||
                    it.shortDescription.lowercase().contains(q)
            }
        }

    val trendPoints: List<TrendPoint>
        get() {
            if (threats.isEmpty()) return emptyList()
            val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            val buckets = threats.take(24)
                .groupBy { fmt.format(Date((it.timestampMillis / 60_000L) * 60_000L)) }
                .toList()
                .reversed()
                .takeLast(8)
            return buckets.map { (label, events) ->
                TrendPoint(
                    label = label,
                    threats = events.count { it.severity == "high" || it.severity == "critical" || it.severity == "medium" },
                    blocked = events.count { it.action == "blocked" || it.action == "denied" }
                )
            }
        }
}

class MiniSwgViewModel @JvmOverloads constructor(
    application: Application
) : AndroidViewModel(application) {

    private val store = MiniSwgStore(application.applicationContext)
    private val blocklistCache = LinkedHashMap<String, String>()

    private val _uiState = MutableStateFlow(MiniSwgUiState())
    val uiState: StateFlow<MiniSwgUiState> = _uiState.asStateFlow()

    private var localTotalScans = 0
    private var localBlocked = 0
    private var localThreats = 0
    private var localBlocklistCount = 0

    init {
        ThreatNotificationHelper.ensureChannel(application.applicationContext)
        viewModelScope.launch {
            val ctx = application.applicationContext
            val savedSettings = store.settingsFlow.first()
            val savedThreats = store.loadThreats()
            val (tScans, tBlocked, tThreats) = store.loadCounters()
            val (savedFeeds, blCount) = store.loadFeedsMeta(MiniSwgNetworkClient.defaultFeeds)
            val savedZeroDays = store.loadZeroDays()
            val autoSettings = AutonomousThreatCache.loadSettings(ctx)

            // Sync user whitelist so background shields (DNS VPN, Click Guard, Notifications) honor it
            AutonomousThreatCache.syncUserWhitelist(ctx, savedSettings.dns.whitelist)

            // Merge any trusted domains added directly from SafeLinkGuardActivity back into UI settings
            val cachedUserWhitelist = AutonomousThreatCache.getUserWhitelist(ctx)
            val effectiveSettings = if (cachedUserWhitelist.any { it !in savedSettings.dns.whitelist }) {
                val mergedWhitelist = (savedSettings.dns.whitelist + cachedUserWhitelist).distinct()
                savedSettings.copy(dns = savedSettings.dns.copy(whitelist = mergedWhitelist)).also {
                    store.saveSettings(it)
                }
            } else {
                savedSettings
            }

            // Restore cached domains in memory for instant scanner lookup
            val cachedDomains = AutonomousThreatCache.getBlocklistSnapshot(ctx)
            if (cachedDomains.isNotEmpty()) {
                blocklistCache.putAll(cachedDomains)
            }

            // Merge any background detections captured while app was closed using deterministic deduplication
            val drained = AutonomousThreatCache.drainPendingEvents(ctx)
            val combined = ThreatDeduplicator.deduplicateThreatList(drained + savedThreats).take(200)
            val mergedThreats = if (combined.isNotEmpty()) {
                store.saveThreats(combined)
                localTotalScans = maxOf(tScans, combined.size)
                localBlocked = combined.count { it.action == "blocked" || it.action == "denied" }
                localThreats = combined.count { it.severity == "high" || it.severity == "critical" || it.severity == "medium" }
                store.saveCounters(localTotalScans, localBlocked, localThreats)
                combined
            } else {
                localTotalScans = tScans
                localBlocked = tBlocked
                localThreats = tThreats
                emptyList()
            }
            localBlocklistCount = maxOf(blCount, blocklistCache.size)

            val cachedOta = AutonomousThreatCache.getCachedOtaRelease(ctx)?.takeIf { rel ->
                OtaVersionComparator.isRemoteNewer(
                    remoteVersionCode = rel.versionCode,
                    remoteVersionName = rel.versionName,
                    localVersionCode = BuildConfig.VERSION_CODE,
                    localVersionName = BuildConfig.VERSION_NAME
                )
            }
            if (cachedOta == null) {
                AutonomousThreatCache.saveCachedOtaRelease(ctx, null)
            }

            AutonomousThreatCache.setDarkModeMirror(ctx, effectiveSettings.darkMode)
            _uiState.update {
                it.copy(
                    settings = effectiveSettings,
                    threats = mergedThreats,
                    feeds = savedFeeds,
                    zeroDays = savedZeroDays,
                    autonomousSettings = autoSettings,
                    shieldStatus = AutonomousThreatCache.getShieldStatus(ctx),
                    stats = buildLocalStats(mergedThreats, savedZeroDays.size),
                    availableOtaRelease = cachedOta
                )
            }

            if (savedZeroDays.isEmpty()) {
                refreshZeroDays(silent = true)
            }

            val hasOtaSource = autoSettings.otaGithubRepo.isNotBlank() ||
                autoSettings.otaDriveUrl.isNotBlank() ||
                BuildConfig.DEFAULT_OTA_GITHUB_REPO.isNotBlank() ||
                BuildConfig.DEFAULT_OTA_DRIVE_URL.isNotBlank()
            if (autoSettings.autoCheckOtaUpdates && hasOtaSource) {
                checkOtaUpdates(silent = true)
            }
        }
    }

    fun checkOtaUpdates(silent: Boolean = false) {
        if (_uiState.value.isCheckingOta) return
        val ctx = getApplication<Application>().applicationContext
        val autoSettings = _uiState.value.autonomousSettings
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingOta = true) }
            val result = OtaUpdateManager.checkBothSources(
                githubRepo = autoSettings.otaGithubRepo,
                driveUrl = autoSettings.otaDriveUrl
            )
            val newer = result.availableUpdate
            if (newer != null) {
                AutonomousThreatCache.saveCachedOtaRelease(ctx, newer)
                if (AutonomousThreatCache.getLastNotifiedOtaKey(ctx) != newer.uniqueVersionKey) {
                    AutonomousThreatCache.setLastNotifiedOtaKey(ctx, newer.uniqueVersionKey)
                    ThreatNotificationHelper.notifyOtaUpdate(ctx, newer)
                }
            } else if (result.errorMessage == null && (result.checkedGitHub || result.checkedDrive)) {
                AutonomousThreatCache.saveCachedOtaRelease(ctx, null)
            }

            _uiState.update { state ->
                val toast = when {
                    newer != null -> ToastMessage(
                        title = "Nueva versión ${newer.formattedVersion}",
                        message = "Disponible vía ${newer.source.displayName}",
                        type = "info"
                    )
                    !silent && !result.errorMessage.isNullOrBlank() -> ToastMessage(
                        title = "Actualización OTA",
                        message = result.errorMessage,
                        type = "warning"
                    )
                    !silent -> ToastMessage(
                        title = "Mini-SWG está actualizado",
                        message = "Versión instalada: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        type = "success"
                    )
                    else -> state.statusBanner
                }
                state.copy(
                    isCheckingOta = false,
                    otaCheckResult = result,
                    availableOtaRelease = newer,
                    showOtaDialog = if (newer != null) true else state.showOtaDialog,
                    statusBanner = toast
                )
            }
        }
    }

    fun saveOtaSources(githubRepo: String, driveUrl: String, autoCheck: Boolean) {
        val ctx = getApplication<Application>().applicationContext
        val updated = _uiState.value.autonomousSettings.copy(
            autoCheckOtaUpdates = autoCheck,
            otaGithubRepo = githubRepo.trim(),
            otaDriveUrl = driveUrl.trim()
        )
        AutonomousThreatCache.saveSettings(ctx, updated)
        _uiState.update {
            it.copy(
                autonomousSettings = updated,
                statusBanner = ToastMessage(
                    title = "Fuentes OTA guardadas",
                    message = "GitHub y Google Drive actualizados",
                    type = "success"
                )
            )
        }
        val hasSource = updated.otaGithubRepo.isNotBlank() ||
            updated.otaDriveUrl.isNotBlank() ||
            BuildConfig.DEFAULT_OTA_GITHUB_REPO.isNotBlank() ||
            BuildConfig.DEFAULT_OTA_DRIVE_URL.isNotBlank()
        if (hasSource) {
            checkOtaUpdates(silent = false)
        }
    }

    fun openOtaDialogIfAvailable() {
        val ctx = getApplication<Application>().applicationContext
        val current = _uiState.value.availableOtaRelease
            ?: AutonomousThreatCache.getCachedOtaRelease(ctx)?.takeIf { rel ->
                OtaVersionComparator.isRemoteNewer(
                    remoteVersionCode = rel.versionCode,
                    remoteVersionName = rel.versionName,
                    localVersionCode = BuildConfig.VERSION_CODE,
                    localVersionName = BuildConfig.VERSION_NAME
                )
            }
        if (current != null) {
            _uiState.update { it.copy(availableOtaRelease = current, showOtaDialog = true) }
        } else {
            checkOtaUpdates(silent = false)
        }
    }

    fun dismissOtaDialog() {
        _uiState.update { it.copy(showOtaDialog = false) }
    }

    fun refreshAutonomousStatus() {
        val ctx = getApplication<Application>().applicationContext
        val drained = AutonomousThreatCache.drainPendingEvents(ctx)
        val status = AutonomousThreatCache.getShieldStatus(ctx)
        val autoSettings = AutonomousThreatCache.loadSettings(ctx)
        if (drained.isNotEmpty()) {
            viewModelScope.launch {
                val merged = ThreatDeduplicator.deduplicateThreatList(drained + _uiState.value.threats).take(200)
                localTotalScans = maxOf(localTotalScans, merged.size)
                localBlocked = merged.count { it.action == "blocked" || it.action == "denied" }
                localThreats = merged.count { it.severity == "high" || it.severity == "critical" || it.severity == "medium" }
                store.saveThreats(merged)
                store.saveCounters(localTotalScans, localBlocked, localThreats)
                _uiState.update {
                    it.copy(
                        threats = merged,
                        shieldStatus = status,
                        autonomousSettings = autoSettings,
                        stats = buildLocalStats(merged)
                    )
                }
            }
        } else {
            _uiState.update {
                it.copy(
                    shieldStatus = status,
                    autonomousSettings = autoSettings
                )
            }
        }
    }

    fun updateAutonomousSettings(settings: AutonomousSettings) {
        val ctx = getApplication<Application>().applicationContext
        val previous = _uiState.value.autonomousSettings
        AutonomousThreatCache.saveSettings(ctx, settings)
        _uiState.update {
            it.copy(
                autonomousSettings = settings,
                shieldStatus = AutonomousThreatCache.getShieldStatus(ctx),
                statusBanner = ToastMessage(
                    title = "Escudos actualizados",
                    message = "Preferencias de protección autónoma guardadas",
                    type = "success"
                )
            )
        }
        // Automatically download public spam phone lists the first time the optional toggle is turned ON
        if (!previous.enablePublicSpamPhoneFeeds && settings.enablePublicSpamPhoneFeeds) {
            syncPublicSpamPhoneFeeds()
        }
    }

    fun syncPublicSpamPhoneFeeds() {
        if (_uiState.value.isSyncingPublicSpam) return
        val ctx = getApplication<Application>().applicationContext
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingPublicSpam = true) }
            val result = runCatching { PublicSpamPhoneFeedClient.fetchAllPublicFeeds() }.getOrNull()
            if (result != null && result.numbers.isNotEmpty()) {
                AutonomousThreatCache.savePublicSpamNumbers(ctx, result.numbers)
                _uiState.update {
                    it.copy(
                        isSyncingPublicSpam = false,
                        shieldStatus = AutonomousThreatCache.getShieldStatus(ctx),
                        statusBanner = ToastMessage(
                            title = "Listas públicas spam sincronizadas",
                            message = "${result.numbers.size} números (FTC: ${result.ftcCount}, AI-List: ${result.aiBlocklistCount})",
                            type = "success"
                        )
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isSyncingPublicSpam = false,
                        shieldStatus = AutonomousThreatCache.getShieldStatus(ctx),
                        statusBanner = ToastMessage(
                            title = "No se pudieron descargar listas spam",
                            message = "Verifica tu conexión e inténtalo de nuevo.",
                            type = "warning"
                        )
                    )
                }
            }
        }
    }

    fun prepareFraudReportFromCall(phoneRaw: String, stirStatusName: String = "UNSUPPORTED") {
        val e164 = SmishingAnalyzer.normalizeToE164(phoneRaw)
        val stirEnum = enumValues<StirShakenStatus>().firstOrNull { it.name == stirStatusName }
            ?: StirShakenStatus.UNSUPPORTED
        _uiState.update {
            it.copy(
                pendingFraudDraft = PendingFraudDraft(
                    phoneNumber = e164.ifBlank { phoneRaw.trim() },
                    channelType = FraudChannelType.VOICE,
                    threatVector = FraudThreatVector.VISHING,
                    stirShakenStatus = stirEnum,
                    reason = "Llamada sospechosa / spam reportada desde el móvil"
                )
            )
        }
    }

    fun syncCommunityNumbersCache(reports: List<FraudNumberReport>) {
        val ctx = getApplication<Application>().applicationContext
        AutonomousThreatCache.saveFraudNumbers(ctx, reports)
        _uiState.update {
            it.copy(shieldStatus = AutonomousThreatCache.getShieldStatus(ctx))
        }
    }

    /**
     * Automatically classifies incoming shared or selected text (ACTION_SEND / ACTION_PROCESS_TEXT)
     * and launches the right on-device analyzer immediately without manual copy/paste.
     * Returns the scanner tab to navigate to ("url", "email", or "sms").
     */
    fun autoAnalyzeIncomingText(rawText: String): String {
        val text = rawText.trim()
        if (text.isEmpty()) return "url"
        val singleToken = !text.contains(" ") && !text.contains("\n")
        val looksLikeUrl = singleToken && (
            text.startsWith("http://", ignoreCase = true) ||
                text.startsWith("https://", ignoreCase = true) ||
                (text.contains(".") && !text.contains("@"))
            )
        val looksLikeEmail = text.contains("From:", ignoreCase = true) ||
            text.contains("Reply-To:", ignoreCase = true) ||
            text.contains("Authentication-Results:", ignoreCase = true) ||
            (text.contains("@") && text.length > 30)

        val digitsOnly = text.filter { it.isDigit() }
        val looksLikePhone = singleToken ||
            (text.length <= 24 && text.none { it.isLetter() } && digitsOnly.length in 7..15)
        if (looksLikePhone && !text.contains(".") && !text.contains("://") && !text.contains("@") && digitsOnly.length in 7..15) {
            prepareFraudReportFromCall(text)
            return "fraud_numbers"
        }

        return when {
            looksLikeUrl -> {
                analyzeUrl(text)
                "url"
            }
            looksLikeEmail -> {
                analyzeEmail(rawHeaders = text, fromOverride = "", bodyText = text, attachments = "")
                "email"
            }
            else -> {
                analyzeSms(sender = "Texto compartido", body = text)
                "sms"
            }
        }
    }

    private fun buildLocalStats(
        threatsList: List<ThreatEvent> = _uiState.value.threats,
        zeroDaysCount: Int = _uiState.value.zeroDays.size,
        communityCount: Int = _uiState.value.stats.communityReportsCount
    ): DashboardStats {
        val activeAlerts = threatsList.count {
            (it.severity == "critical" || it.severity == "high") &&
                (System.currentTimeMillis() - it.timestampMillis) < 24 * 3600_000L
        }
        return DashboardStats(
            totalScans = localTotalScans,
            blockedDomains = localBlocked,
            threatsDetected = localThreats,
            activeAlerts = activeAlerts,
            blocklistEntries = maxOf(blocklistCache.size, localBlocklistCount),
            zeroDayCount = zeroDaysCount,
            communityReportsCount = communityCount
        )
    }

    fun updateCommunityCount(count: Int) {
        _uiState.update { state ->
            state.copy(stats = state.stats.copy(communityReportsCount = count))
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleDarkMode() {
        val next = !_uiState.value.settings.darkMode
        AutonomousThreatCache.setDarkModeMirror(getApplication<Application>().applicationContext, next)
        _uiState.update { it.copy(settings = it.settings.copy(darkMode = next)) }
        viewModelScope.launch { store.setDarkMode(next) }
    }

    fun analyzeUrl(rawInput: String) {
        val cleaned = rawInput.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzingUrl = true) }
            val settings = _uiState.value.settings
            val combinedWhitelist = (settings.dns.whitelist + AutonomousThreatCache.getUserWhitelist(getApplication())).distinct()
            val result = ReputationEngine.analyze(
                rawInput = cleaned,
                whitelist = combinedWhitelist,
                blocklistMap = blocklistCache.toMap(),
                blockThreshold = settings.dns.blockThreshold,
                performNetworkChecks = true
            )

            val eventAction = when {
                result.isBlocked -> "blocked"
                result.policyDecision?.action != null -> result.policyDecision.action
                else -> "allowed"
            }
            val threatType = when {
                !result.blocklistSource.isNullOrBlank() -> "blocklist:${result.blocklistSource}"
                result.heuristicHits.any { it.contains("Brand") } -> "brand_impersonation"
                result.heuristicHits.any { it.contains("Punycode") } -> "punycode_homograph"
                result.contentInfo?.dlpViolations?.isNotEmpty() == true -> "dlp_violation"
                result.contentInfo?.hasLoginForm == true && result.score >= 30 -> "phishing_login"
                else -> "url_scan"
            }

            recordEvent(
                target = result.domain.ifBlank { cleaned },
                threatType = threatType,
                severity = result.riskLevel,
                action = eventAction,
                score = result.score,
                source = if (result.usedNetwork) "DoH/TLS/RDAP" else "Motor local",
                reason = result.blockReason.ifBlank { result.policyDecision?.reason.orEmpty() }
            )

            _uiState.update { state ->
                state.copy(
                    isAnalyzingUrl = false,
                    latestAnalysis = result,
                    showAnalysisDialog = true,
                    statusBanner = ToastMessage(
                        title = if (result.isBlocked) "Dominio bloqueado" else "Análisis web completado",
                        message = "${result.domain}: ${result.score.toInt()}/100 (${result.riskLevel})",
                        type = if (result.isBlocked || result.riskLevel == "critical" || result.riskLevel == "high") "warning" else "success"
                    )
                )
            }
        }
    }

    fun analyzeEmail(rawHeaders: String, fromOverride: String, bodyText: String, attachments: String) {
        if (rawHeaders.isBlank() && fromOverride.isBlank() && bodyText.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzingEmail = true) }
            val result = EmailSpoofingAnalyzer.analyze(
                rawHeadersOrText = rawHeaders,
                fromOverride = fromOverride,
                bodyText = bodyText,
                attachmentNames = attachments,
                performNetworkChecks = true
            )

            val action = when (result.riskLevel) {
                "critical", "high" -> "blocked"
                "medium" -> "warned"
                else -> "allowed"
            }
            recordEvent(
                target = result.fromAddress,
                threatType = if (result.headerMismatch || result.spoofedBrand != null) "email_spoofing" else "email_scan",
                severity = result.riskLevel,
                action = action,
                score = result.riskScore.toDouble(),
                source = if (result.usedNetwork) "SPF/DMARC/DKIM" else "Motor local",
                reason = result.verdict
            )

            _uiState.update {
                it.copy(
                    isAnalyzingEmail = false,
                    latestEmailAnalysis = result,
                    showEmailDialog = true,
                    statusBanner = ToastMessage(
                        title = "Análisis de correo",
                        message = "${result.riskScore}/100 · ${result.verdict}",
                        type = if (result.riskScore >= 55) "warning" else "success"
                    )
                )
            }
        }
    }

    fun analyzeSms(sender: String, body: String) {
        if (body.isBlank()) return
        viewModelScope.launch {
            val combinedWhitelist = (_uiState.value.settings.dns.whitelist +
                AutonomousThreatCache.getUserWhitelist(getApplication())).distinct()
            val result = SmishingAnalyzer.analyze(
                senderRaw = sender,
                messageBody = body,
                blocklistMap = blocklistCache.toMap(),
                whitelist = combinedWhitelist
            )
            val action = when (result.riskLevel) {
                "critical", "high" -> "blocked"
                "medium" -> "warned"
                else -> "allowed"
            }
            recordEvent(
                target = result.sender,
                threatType = if (result.otpDetected) "smishing_otp" else "smishing_sms",
                severity = result.riskLevel,
                action = action,
                score = result.riskScore.toDouble(),
                source = "Compartir / Selección",
                reason = result.verdict
            )
            _uiState.update {
                it.copy(
                    latestSmsAnalysis = result,
                    showSmsDialog = true,
                    statusBanner = ToastMessage(
                        title = "Análisis de mensaje",
                        message = "${result.riskScore}/100 · ${result.verdict}",
                        type = if (result.riskScore >= 55) "warning" else "success"
                    )
                )
            }
        }
    }

    fun prepareFraudReportFromSms(result: SmsAnalysisResult) {
        val domain = result.extractedUrls.firstOrNull()?.let { raw ->
            val norm = if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw"
            ReputationEngine.extractDomain(norm)
        }.orEmpty()
        val e164 = if (result.senderType == "e164") SmishingAnalyzer.normalizeToE164(result.sender) else ""
        val reasonText = buildString {
            append(result.verdict)
            if (result.findings.isNotEmpty()) {
                append(". ")
                append(result.findings.take(2).joinToString("; "))
            }
        }.take(500)

        _uiState.update {
            it.copy(
                pendingFraudDraft = PendingFraudDraft(
                    phoneNumber = e164,
                    channelType = FraudChannelType.SMS,
                    threatVector = FraudThreatVector.SMISHING,
                    scamCategory = result.scamCategory,
                    reason = reasonText,
                    landingUrlDomain = domain,
                    messageBodyHash = result.messageHashSha256
                )
            )
        }
    }

    fun consumePendingFraudDraft() {
        _uiState.update { it.copy(pendingFraudDraft = null) }
    }

    fun dismissAnalysisDialog() {
        _uiState.update { it.copy(showAnalysisDialog = false) }
    }

    fun dismissEmailDialog() {
        _uiState.update { it.copy(showEmailDialog = false) }
    }

    fun dismissSmsDialog() {
        _uiState.update { it.copy(showSmsDialog = false) }
    }

    private suspend fun recordEvent(
        target: String,
        threatType: String,
        severity: String,
        action: String,
        score: Double,
        source: String,
        reason: String
    ) {
        val incoming = ThreatEvent(
            id = UUID.randomUUID().toString(),
            timestampMillis = System.currentTimeMillis(),
            target = target,
            threatType = threatType,
            severity = severity,
            action = action,
            score = score,
            source = source,
            reason = reason
        )
        // Deduplicate using oldest-precedence rule: keeps earliest timestamp and provider attribution
        val (updated, isNewUniqueThreat) = ThreatDeduplicator.mergeSingleEvent(_uiState.value.threats, incoming)
        val capped = updated.take(200)

        if (isNewUniqueThreat) {
            localTotalScans += 1
            if (action == "blocked" || action == "denied") localBlocked += 1
            if (severity == "high" || severity == "critical" || severity == "medium") localThreats += 1
        } else {
            // Re-align counters with deduplicated state without phantom inflation
            localBlocked = capped.count { it.action == "blocked" || it.action == "denied" }
            localThreats = capped.count { it.severity == "high" || it.severity == "critical" || it.severity == "medium" }
        }

        store.saveThreats(capped)
        store.saveCounters(localTotalScans, localBlocked, localThreats)
        _uiState.update { it.copy(threats = capped, stats = buildLocalStats(capped)) }
    }

    fun trustFromThreatEvent(event: ThreatEvent) {
        val ctx = getApplication<Application>().applicationContext
        val target = event.target.trim()
        if (target.isBlank()) return
        viewModelScope.launch {
            val isPhone = event.threatType.startsWith("vishing") ||
                event.threatType.startsWith("tel_") ||
                event.threatType.startsWith("stir_") ||
                Regex("""^\+?[0-9\s\-().]{7,18}$""").matches(target)

            val trustedLabel = if (isPhone) {
                AutonomousThreatCache.addTrustedPhone(ctx, target)
            } else {
                val cleanDomain = AutonomousThreatCache.addTrustedDomain(ctx, target)
                if (cleanDomain.isNotBlank()) {
                    blocklistCache.remove(cleanDomain)
                    val currentSettings = _uiState.value.settings
                    val updatedWhitelist = (currentSettings.dns.whitelist + cleanDomain).distinct()
                    val nextSettings = currentSettings.copy(dns = currentSettings.dns.copy(whitelist = updatedWhitelist))
                    store.saveSettings(nextSettings)
                    _uiState.update { it.copy(settings = nextSettings) }
                }
                cleanDomain
            }

            val updatedThreats = _uiState.value.threats.map { existing ->
                if (existing.id == event.id || existing.target.equals(target, ignoreCase = true)) {
                    existing.copy(
                        action = "allowed",
                        severity = "clean",
                        score = 0.0,
                        reason = "Marcado como confiable por el usuario"
                    )
                } else existing
            }
            store.saveThreats(updatedThreats)
            _uiState.update { state ->
                state.copy(
                    threats = updatedThreats,
                    shieldStatus = AutonomousThreatCache.getShieldStatus(ctx),
                    stats = buildLocalStats(updatedThreats),
                    statusBanner = ToastMessage(
                        title = "Falso positivo corregido",
                        message = "$trustedLabel añadido a tu lista de confianza",
                        type = "success"
                    )
                )
            }
        }
    }

    fun clearThreats() {
        viewModelScope.launch {
            localTotalScans = 0
            localBlocked = 0
            localThreats = 0
            store.saveThreats(emptyList())
            store.saveCounters(0, 0, 0)
            _uiState.update {
                it.copy(
                    threats = emptyList(),
                    stats = buildLocalStats(emptyList()),
                    statusBanner = ToastMessage(title = "Registro limpio", message = "Historial local borrado", type = "info")
                )
            }
        }
    }

    fun refreshZeroDays(silent: Boolean = false) {
        if (_uiState.value.isLoadingZeroDays) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingZeroDays = true, zeroDayError = null) }
            val result = MiniSwgNetworkClient.fetchCisaKev(120)
            result.fold(
                onSuccess = { list ->
                    store.saveZeroDays(list)
                    _uiState.update { state ->
                        val updatedFeeds = state.feeds.map { f ->
                            if (f.name == "cisa_kev") {
                                f.copy(
                                    lastSyncMillis = System.currentTimeMillis(),
                                    entryCount = list.size,
                                    status = "ok",
                                    errorMessage = null
                                )
                            } else f
                        }
                        store.saveFeedsMeta(updatedFeeds, maxOf(blocklistCache.size, localBlocklistCount))
                        state.copy(
                            isLoadingZeroDays = false,
                            zeroDays = list,
                            feeds = updatedFeeds,
                            stats = buildLocalStats(state.threats, list.size),
                            statusBanner = if (silent) state.statusBanner else ToastMessage(
                                title = "Catálogo CISA KEV actualizado",
                                message = "${list.size} vulnerabilidades explotadas (zero-days/CVEs)",
                                type = "success"
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        state.copy(
                            isLoadingZeroDays = false,
                            zeroDayError = err.message ?: "No se pudo consultar CISA KEV",
                            statusBanner = if (silent) state.statusBanner else ToastMessage(
                                title = "Error CISA KEV",
                                message = err.message ?: "Verifica tu conexión",
                                type = "warning"
                            )
                        )
                    }
                }
            )
        }
    }

    fun syncAllFeeds() {
        if (_uiState.value.isSyncingFeeds) return
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isSyncingFeeds = true,
                    feeds = state.feeds.map { it.copy(status = "syncing", errorMessage = null) }
                )
            }
            val currentFeeds = _uiState.value.feeds
            val syncThrottle = Semaphore(3)
            val results = coroutineScope {
                currentFeeds.map { feed ->
                    async {
                        syncThrottle.withPermit { MiniSwgNetworkClient.syncFeed(feed) }
                    }
                }.map { it.await() }
            }
            var kevList: List<ZeroDayCve>? = null
            if (currentFeeds.any { it.name == "cisa_kev" }) {
                kevList = MiniSwgNetworkClient.fetchCisaKev(120).getOrNull()
                if (kevList != null) store.saveZeroDays(kevList)
            }

            var totalAdded = 0
            val updatedFeeds = results.map { (feed, map) ->
                if (map.isNotEmpty()) {
                    for ((domain, source) in map) {
                        if (!blocklistCache.containsKey(domain)) {
                            blocklistCache[domain] = source
                        }
                    }
                    totalAdded += map.size
                }
                feed
            }
            localBlocklistCount = maxOf(blocklistCache.size, localBlocklistCount)
            store.saveFeedsMeta(updatedFeeds, localBlocklistCount)
            val ctx = getApplication<Application>().applicationContext
            if (blocklistCache.isNotEmpty()) {
                AutonomousThreatCache.saveBlocklistDomains(ctx, blocklistCache)
            }

            val okCount = updatedFeeds.count { it.status == "ok" }
            val timeLabel = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            _uiState.update { state ->
                val finalZeroDays = kevList ?: state.zeroDays
                state.copy(
                    isSyncingFeeds = false,
                    feeds = updatedFeeds,
                    zeroDays = finalZeroDays,
                    lastSyncLabel = timeLabel,
                    shieldStatus = AutonomousThreatCache.getShieldStatus(ctx),
                    stats = buildLocalStats(state.threats, finalZeroDays.size),
                    statusBanner = ToastMessage(
                        title = "Feeds sincronizados ($okCount/${updatedFeeds.size})",
                        message = if (totalAdded > 0) "${blocklistCache.size} IOCs + ${finalZeroDays.size} CVEs" else "CISA KEV: ${finalZeroDays.size} CVEs",
                        type = if (okCount > 0) "success" else "warning"
                    )
                )
            }
        }
    }

    fun saveDnsConfig(dns: DnsConfig) {
        AutonomousThreatCache.syncUserWhitelist(getApplication<Application>().applicationContext, dns.whitelist)
        val next = _uiState.value.settings.copy(dns = dns)
        persistSettings("dns", next)
    }

    fun saveTlsConfig(tls: TlsConfig) {
        val next = _uiState.value.settings.copy(tls = tls)
        persistSettings("tls", next)
    }

    private fun persistSettings(section: String, settings: AppSettings) {
        viewModelScope.launch {
            store.saveSettings(settings)
            _uiState.update {
                it.copy(
                    settings = settings,
                    configSaveSection = section,
                    configSaveMessage = "Configuración guardada en este dispositivo.",
                    statusBanner = ToastMessage(
                        title = "Guardado",
                        message = "Ajustes locales actualizados",
                        type = "success"
                    )
                )
            }
        }
    }

    fun dismissToast() {
        _uiState.update { it.copy(statusBanner = null) }
    }
}
