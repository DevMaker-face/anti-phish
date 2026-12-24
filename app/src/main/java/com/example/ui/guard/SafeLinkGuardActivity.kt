package com.example.ui.guard

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PhoneDisabled
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ai.AiActionType
import com.example.data.ai.AiDefenseVerdict
import com.example.data.ai.AiThreatDefenseEngine
import com.example.data.ai.AiUiState
import com.example.data.ai.configureAppCheck
import com.example.data.autonomous.AutonomousThreatCache
import com.example.data.autonomous.UrlInspectionPrep
import com.example.data.autonomous.UrlUnshortener
import com.example.data.i18n.AppLanguage
import com.example.data.i18n.AppLocaleHelper
import com.example.data.engine.EmailSpoofingAnalyzer
import com.example.data.engine.ReputationEngine
import com.example.data.engine.SmishingAnalyzer
import com.example.data.model.ThreatEvent
import com.example.ui.components.AiVerdictVisualPanel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalSwgColors
import com.example.ui.theme.MiniSwgTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import java.util.UUID

private sealed interface GuardUiState {
    data class Checking(val label: String, val subtitle: String) : GuardUiState

    data class UrlVerdict(
        val prep: UrlInspectionPrep,
        val score: Int,
        val riskLevel: String,
        val reasons: List<String>,
        val isBlocked: Boolean,
        val blockSource: String?
    ) : GuardUiState

    data class PhoneVerdict(
        val normalizedE164: String,
        val rawNumber: String,
        val isFraud: Boolean,
        val category: String,
        val reason: String,
        val reportCount: Long
    ) : GuardUiState

    data class MailVerdict(
        val address: String,
        val domain: String,
        val score: Int,
        val riskLevel: String,
        val findings: List<String>
    ) : GuardUiState
}

/**
 * Click-time autonomous link/phone/email guard (URLCheck/LinkSheet architecture).
 * Activated when the user sets Mini-SWG as Default Browser (ROLE_BROWSER) or chooses it
 * when tapping http/https, tel:, or mailto: links inside Gmail, WhatsApp, SMS, PDFs, etc.
 * Safe destinations open automatically in the real browser/dialer/email app with zero friction.
 */
class SafeLinkGuardActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        val tag = runCatching { AutonomousThreatCache.getAppLanguageTag(newBase) }.getOrDefault("")
        val lang = AppLanguage.fromTag(tag)
        super.attachBaseContext(AppLocaleHelper.createLocalizedContext(newBase, lang))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        val incomingUri = intent?.data
        if (incomingUri == null) {
            finish()
            return
        }

        setContent {
            val darkMode = remember { AutonomousThreatCache.isDarkModeMirrored(this) }
            MiniSwgTheme(darkTheme = darkMode) {
                SafeLinkGuardScreen(
                    uri = incomingUri,
                    onCancel = { finish() },
                    onProceedUrl = { finalUrl ->
                        openInExternalBrowserOrApp(finalUrl)
                        finish()
                    },
                    onProceedPhone = { phone ->
                        openInExternalDialer(phone)
                        finish()
                    },
                    onProceedMail = { mailtoUri ->
                        openInExternalMailApp(mailtoUri)
                        finish()
                    }
                )
            }
        }
    }

    private fun openInExternalBrowserOrApp(urlString: String) {
        val uri = Uri.parse(urlString)
        val baseIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val settings = AutonomousThreatCache.loadSettings(this)
        val installedBrowserPackages = AutonomousThreatCache.queryInstalledBrowsers(this)
            .map { it.packageName }
            .toSet()

        val matches = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                baseIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(baseIntent, PackageManager.MATCH_ALL)
        }
        val candidates = matches
            .mapNotNull { it.activityInfo?.packageName }
            .filter { it != packageName }
            .distinct()

        // 1) Prefer a true native app specifically registered for this exact URL (e.g. YouTube, Maps, Spotify)
        //    Only apps NOT in the general browser list qualify — prevents Mi Browser/OEM browsers from hijacking links.
        val nativeApp = candidates.firstOrNull { it !in installedBrowserPackages }
        if (nativeApp != null) {
            baseIntent.setPackage(nativeApp)
            runCatching { startActivity(baseIntent) }.onFailure {
                baseIntent.setPackage(null)
                openWithBrowserChoice(baseIntent, candidates, settings.preferredBrowserPackage)
            }
            return
        }

        // 2) Normal web link: honor user's chosen preferred browser (or chooser)
        openWithBrowserChoice(baseIntent, candidates, settings.preferredBrowserPackage)
    }

    private fun openWithBrowserChoice(
        baseIntent: Intent,
        candidates: List<String>,
        preferredBrowserPackage: String
    ) {
        if (preferredBrowserPackage == AutonomousThreatCache.PREFERRED_BROWSER_ASK) {
            runCatching { startActivity(Intent.createChooser(baseIntent, "Abrir enlace con")) }
            return
        }

        val targetPackage = resolvePreferredBrowserPackage(candidates, preferredBrowserPackage)
        if (targetPackage != null) {
            baseIntent.setPackage(targetPackage)
            runCatching { startActivity(baseIntent) }.onFailure {
                baseIntent.setPackage(null)
                runCatching { startActivity(Intent.createChooser(baseIntent, "Abrir enlace con")) }
            }
        } else {
            runCatching { startActivity(Intent.createChooser(baseIntent, "Abrir con navegador")) }
        }
    }

    private fun resolvePreferredBrowserPackage(
        candidates: List<String>,
        preferredBrowserPackage: String
    ): String? {
        if (preferredBrowserPackage.isNotBlank() && preferredBrowserPackage in candidates) {
            return preferredBrowserPackage
        }
        val fallbackOrder = listOf(
            "com.android.chrome",
            "com.brave.browser",
            "org.mozilla.firefox",
            "com.microsoft.emmx",
            "com.duckduckgo.mobile.android",
            "com.sec.android.app.sbrowser",
            "com.opera.browser"
        )
        return fallbackOrder.firstOrNull { it in candidates } ?: candidates.firstOrNull()
    }

    private fun openInExternalDialer(rawPhone: String) {
        val sanitized = rawPhone.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (sanitized.isBlank()) return
        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$sanitized")).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val targetPackage = resolveOtherHandlerPackage(dialIntent)
        if (targetPackage != null) dialIntent.setPackage(targetPackage)
        runCatching { startActivity(dialIntent) }
    }

    private fun openInExternalMailApp(mailtoUri: Uri) {
        val mailIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val targetPackage = resolveOtherHandlerPackage(mailIntent)
        if (targetPackage != null) mailIntent.setPackage(targetPackage)
        runCatching { startActivity(mailIntent) }
    }

    private fun resolveOtherHandlerPackage(intent: Intent): String? {
        val matches = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        val candidates = matches
            .mapNotNull { it.activityInfo?.packageName }
            .filter { it != packageName }
            .distinct()

        // Prefer common trusted browsers if multiple exist
        val preferredOrder = listOf(
            "com.android.chrome",
            "org.mozilla.firefox",
            "com.brave.browser",
            "com.microsoft.emmx",
            "com.sec.android.app.sbrowser",
            "com.opera.browser"
        )
        return preferredOrder.firstOrNull { it in candidates } ?: candidates.firstOrNull()
    }
}

@Composable
private fun SafeLinkGuardScreen(
    uri: Uri,
    onCancel: () -> Unit,
    onProceedUrl: (String) -> Unit,
    onProceedPhone: (String) -> Unit,
    onProceedMail: (Uri) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val swg = LocalSwgColors.current
    val scheme = uri.scheme?.lowercase().orEmpty()
    var aiVerdictState by remember(uri) { mutableStateOf<AiUiState<AiDefenseVerdict>>(AiUiState.Idle) }
    var aiAppliedIds by remember(uri) { mutableStateOf<Set<String>>(emptySet()) }

    var uiState by remember(uri) {
        mutableStateOf<GuardUiState>(
            GuardUiState.Checking(
                label = when (scheme) {
                    "tel" -> "Verificando número…"
                    "mailto" -> "Verificando correo…"
                    else -> "Verificando enlace…"
                },
                subtitle = uri.toString().take(80)
            )
        )
    }

    LaunchedEffect(uri) {
        val settings = AutonomousThreatCache.loadSettings(context)
        when (scheme) {
            "tel" -> {
                val rawPhone = uri.schemeSpecificPart.orEmpty().trim()
                val e164 = SmishingAnalyzer.normalizeToE164(rawPhone)
                val fraudMatch = AutonomousThreatCache.findFraudNumber(context, e164)
                if (fraudMatch != null) {
                    AutonomousThreatCache.enqueueEvent(
                        context,
                        ThreatEvent(
                            id = UUID.randomUUID().toString(),
                            timestampMillis = System.currentTimeMillis(),
                            target = fraudMatch.phoneNumber,
                            threatType = "tel_click_fraud_block",
                            severity = "critical",
                            action = "warned",
                            score = 92.0,
                            source = "Escudo de Clics",
                            reason = "${fraudMatch.categoryLabel} (${fraudMatch.reportCount} rep.)"
                        )
                    )
                    uiState = GuardUiState.PhoneVerdict(
                        normalizedE164 = fraudMatch.phoneNumber,
                        rawNumber = rawPhone,
                        isFraud = true,
                        category = fraudMatch.categoryLabel,
                        reason = fraudMatch.reason.ifBlank { "Reportado en el directorio comunitario anti-fraude." },
                        reportCount = fraudMatch.reportCount
                    )
                } else if (settings.autoOpenSafeLinks) {
                    onProceedPhone(rawPhone)
                } else {
                    uiState = GuardUiState.PhoneVerdict(
                        normalizedE164 = e164.ifBlank { rawPhone },
                        rawNumber = rawPhone,
                        isFraud = false,
                        category = "Sin reportes conocidos",
                        reason = "Este número no figura en la base local de fraudes.",
                        reportCount = 0L
                    )
                }
            }

            "mailto" -> {
                val address = uri.schemeSpecificPart.orEmpty().substringBefore("?").trim()
                val domain = address.substringAfter("@", "").lowercase()
                val isTrusted = AutonomousThreatCache.isDomainTrusted(context, domain)
                val blockSource = if (isTrusted) null else AutonomousThreatCache.findBlockedDomainSource(context, domain)
                val analysis = EmailSpoofingAnalyzer.analyze(
                    rawHeadersOrText = "",
                    fromOverride = address,
                    bodyText = "",
                    attachmentNames = "",
                    performNetworkChecks = !isTrusted,
                    mailtoOnly = true
                )
                val finalScore = when {
                    isTrusted -> 0
                    blockSource != null -> maxOf(analysis.riskScore, 95)
                    else -> analysis.riskScore
                }
                val riskLevel = when {
                    finalScore >= 75 -> "critical"
                    finalScore >= 50 -> "high"
                    finalScore >= 30 -> "medium"
                    else -> "clean"
                }
                val findings = buildList {
                    if (blockSource != null) add("Dominio en lista negra de amenazas ($blockSource)")
                    addAll(analysis.findings)
                }
                val shouldWarn = !isTrusted && (finalScore >= settings.minAlertScore || blockSource != null)
                if (!shouldWarn && settings.autoOpenSafeLinks) {
                    onProceedMail(uri)
                } else {
                    if (shouldWarn) {
                        AutonomousThreatCache.enqueueEvent(
                            context,
                            ThreatEvent(
                                id = UUID.randomUUID().toString(),
                                timestampMillis = System.currentTimeMillis(),
                                target = domain.ifBlank { address },
                                threatType = "mailto_spoof_check",
                                severity = riskLevel,
                                action = if (finalScore >= settings.autoBlockThreshold) "blocked" else "warned",
                                score = finalScore.toDouble(),
                                source = "Escudo de Clics",
                                reason = findings.firstOrNull() ?: analysis.verdict
                            )
                        )
                    }
                    uiState = GuardUiState.MailVerdict(
                        address = address,
                        domain = domain,
                        score = finalScore,
                        riskLevel = riskLevel,
                        findings = findings
                    )
                }
            }

            else -> {
                val rawUrl = uri.toString()
                val prep = UrlUnshortener.inspectAndExpand(
                    rawUrl = rawUrl,
                    stripTrackersEnabled = settings.stripUrlTrackers
                )
                val combinedWhitelist = AutonomousThreatCache.getCombinedWhitelist(context)
                val isTrusted = AutonomousThreatCache.isDomainTrusted(context, prep.finalDomain)
                val blockSource = if (isTrusted) null else AutonomousThreatCache.findBlockedDomainSource(context, prep.finalDomain)
                val zeroDayHit = if (isTrusted) null else AutonomousThreatCache.checkZeroDayPhishingDomain(prep.finalDomain)
                val blockMap = if (blockSource != null) mapOf(prep.finalDomain to blockSource) else emptyMap()
                val rep = ReputationEngine.analyze(
                    rawInput = prep.cleanedUrl,
                    whitelist = combinedWhitelist,
                    blocklistMap = blockMap,
                    blockThreshold = settings.autoBlockThreshold,
                    performNetworkChecks = !isTrusted && blockSource == null && zeroDayHit == null
                )

                val lowerPath = prep.cleanedUrl.substringBefore("?").lowercase()
                val riskyExts = listOf(".apk", ".exe", ".msi", ".bat", ".cmd", ".scr", ".vbs", ".ps1", ".iso", ".dmg", ".jar")
                val matchedDownloadExt = riskyExts.firstOrNull { lowerPath.endsWith(it) }
                val insecureAuthRegex = Regex(
                    """/(?:login|signin|sign-in|auth|verify|password|checkout|wallet|pago)(?:[/?#.]|$)|[?&](?:password|pass|pwd|otp|token|pin|card|cvv)=""",
                    RegexOption.IGNORE_CASE
                )
                val insecureLogin = !isTrusted &&
                    prep.cleanedUrl.startsWith("http://", ignoreCase = true) &&
                    insecureAuthRegex.containsMatchIn(prep.cleanedUrl)

                var score = if (isTrusted) 0 else rep.score.toInt().coerceIn(0, 100)
                if (zeroDayHit != null) score = maxOf(score, 85)
                if (matchedDownloadExt != null) score = maxOf(score, 78)
                if (prep.decodedObfuscatedIp != null) score = maxOf(score, 75)
                if (insecureLogin) score = maxOf(score, 65)
                if (prep.extractedOpenRedirectUrl != null && !isTrusted) score = maxOf(score, 60)

                val reasons = buildList {
                    if (blockSource != null) add("Coincide con lista de phishing/malware: $blockSource")
                    if (zeroDayHit != null) add("Alerta Zero-Day: $zeroDayHit")
                    if (matchedDownloadExt != null) add("Descarga directa de archivo potencialmente peligroso ($matchedDownloadExt)")
                    if (prep.decodedObfuscatedIp != null) add("Host con IP ofuscada (hex/decimal decodificada a ${prep.decodedObfuscatedIp})")
                    if (prep.extractedOpenRedirectUrl != null) add("Redirección externa oculta en parámetros hacia: ${prep.finalDomain}")
                    if (insecureLogin) add("Conexión HTTP sin cifrar que solicita inicio de sesión o datos")
                    if (prep.wasShortened) add("Enlace acortado expandido hacia: ${prep.finalDomain}")
                    if (prep.removedTrackersCount > 0) add("Se eliminaron ${prep.removedTrackersCount} parámetro(s) de rastreo")
                    addAll(rep.heuristicHits)
                    if (rep.sslInfo != null && !rep.sslInfo.valid) {
                        add("Certificado SSL/TLS inválido o autofirmado")
                    }
                    if (rep.whoisInfo?.domainAgeDays != null && rep.whoisInfo.domainAgeDays < 14) {
                        add("Dominio muy reciente (${rep.whoisInfo.domainAgeDays} días)")
                    }
                }
                val isRisky = blockSource != null || zeroDayHit != null || matchedDownloadExt != null ||
                    insecureLogin || (!isTrusted && (score >= settings.minAlertScore || rep.isBlocked))
                if (!isRisky && settings.autoOpenSafeLinks) {
                    onProceedUrl(prep.cleanedUrl)
                } else {
                    if (isRisky) {
                        AutonomousThreatCache.enqueueEvent(
                            context,
                            ThreatEvent(
                                id = UUID.randomUUID().toString(),
                                timestampMillis = System.currentTimeMillis(),
                                target = prep.finalDomain.ifBlank { rawUrl.take(48) },
                                threatType = when {
                                    matchedDownloadExt != null -> "risky_download_$matchedDownloadExt"
                                    blockSource != null -> "link_click_blocklist"
                                    zeroDayHit != null -> "link_click_zeroday"
                                    else -> "link_click_phishing"
                                },
                                severity = if (score >= 75) "critical" else rep.riskLevel,
                                action = if (score >= settings.autoBlockThreshold || blockSource != null) "blocked" else "warned",
                                score = score.toDouble(),
                                source = "Escudo de Clics",
                                reason = reasons.firstOrNull() ?: "Enlace bloqueado antes de abrirse"
                            )
                        )
                    }
                    uiState = GuardUiState.UrlVerdict(
                        prep = prep,
                        score = score,
                        riskLevel = if (score >= 75) "critical" else if (score >= 55) "high" else rep.riskLevel,
                        reasons = reasons,
                        isBlocked = isRisky,
                        blockSource = blockSource ?: zeroDayHit
                    )
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
            .safeDrawingPadding()
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 480.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 10.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (val s = uiState) {
                    is GuardUiState.Checking -> {
                        CircularProgressIndicator(modifier = Modifier.size(44.dp), strokeWidth = 3.dp)
                        Text(text = s.label, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = s.subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = onCancel, modifier = Modifier.height(48.dp)) {
                            Text("Cancelar")
                        }
                    }

                    is GuardUiState.UrlVerdict -> {
                        val isDanger = s.isBlocked
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(if (isDanger) swg.dangerBg else swg.successBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isDanger) Icons.Outlined.Block else Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = if (isDanger) swg.danger else swg.success,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Text(
                            text = if (isDanger) "Enlace bloqueado por seguridad" else "Enlace verificado",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = if (isDanger) swg.danger else MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            color = swg.surfaceHover,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Destino real:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = swg.mutedText
                                )
                                Text(
                                    text = s.prep.finalDomain.ifBlank { s.prep.cleanedUrl },
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                                Text(
                                    text = "Riesgo: ${s.score}/100 (${s.riskLevel.uppercase()})",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = if (isDanger) swg.danger else swg.success
                                )
                            }
                        }
                        if (s.reasons.isNotEmpty()) {
                            HorizontalDivider(color = swg.border)
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                s.reasons.forEach { reason ->
                                    Text(
                                        text = "• $reason",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        AiVerdictVisualPanel(
                            verdictState = aiVerdictState,
                            appliedActionIds = aiAppliedIds,
                            onRunAnalysis = {
                                scope.launch {
                                    aiVerdictState = AiUiState.Loading
                                    try {
                                        val verdict = AiThreatDefenseEngine.evaluateGuardUrl(
                                            finalDomain = s.prep.finalDomain,
                                            cleanedUrl = s.prep.cleanedUrl,
                                            score = s.score,
                                            reasons = s.reasons
                                        )
                                        aiVerdictState = AiUiState.Success(verdict)
                                    } catch (e: TimeoutCancellationException) {
                                        aiVerdictState = AiUiState.Error("Tiempo agotado al consultar IA.")
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        aiVerdictState = AiUiState.Error(e.localizedMessage ?: "Error IA.")
                                    }
                                }
                            },
                            onExecuteAction = { action ->
                                scope.launch {
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        when (action.type) {
                                            AiActionType.ADD_DOMAIN_BLOCK -> {
                                                val target = action.target.ifBlank { s.prep.finalDomain }
                                                AutonomousThreatCache.addBlockedDomain(context, target, "Guardia IA")
                                            }
                                            AiActionType.ADD_DOMAIN_TRUST -> {
                                                val target = action.target.ifBlank { s.prep.finalDomain }
                                                AutonomousThreatCache.addTrustedDomain(context, target)
                                            }
                                            else -> Unit
                                        }
                                    }
                                    aiAppliedIds = aiAppliedIds + action.id
                                }
                            },
                            buttonLabel = "Segunda opinión IA"
                        )
                        if (isDanger) {
                            Button(
                                onClick = onCancel,
                                colors = ButtonDefaults.buttonColors(containerColor = swg.danger),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("guard_cancel_safe_button"),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Volver (Recomendado)")
                            }
                            if (s.prep.finalDomain.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        AutonomousThreatCache.addTrustedDomain(context, s.prep.finalDomain)
                                        onProceedUrl(s.prep.cleanedUrl)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("guard_trust_domain_button"),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Confiar en ${s.prep.finalDomain}")
                                }
                            }
                            TextButton(
                                onClick = { onProceedUrl(s.prep.cleanedUrl) },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("guard_proceed_risk_button")
                            ) {
                                Text("Abrir bajo mi riesgo", color = swg.mutedText)
                            }
                        } else {
                            Button(
                                onClick = { onProceedUrl(s.prep.cleanedUrl) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("guard_open_safe_button"),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Abrir en navegador")
                            }
                            OutlinedButton(
                                onClick = onCancel,
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Cerrar")
                            }
                        }
                    }

                    is GuardUiState.PhoneVerdict -> {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(if (s.isFraud) swg.dangerBg else swg.successBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (s.isFraud) Icons.Outlined.PhoneDisabled else Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = if (s.isFraud) swg.danger else swg.success,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Text(
                            text = if (s.isFraud) "Número reportado como fraude" else "Número sin reportes de fraude",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = if (s.isFraud) swg.danger else MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            color = swg.surfaceHover,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = s.normalizedE164,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                                Text(
                                    text = if (s.isFraud) "${s.category} · ${s.reportCount} reporte(s)" else s.category,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (s.isFraud) swg.danger else swg.success
                                )
                                Text(
                                    text = s.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (s.isFraud) {
                            Button(
                                onClick = onCancel,
                                colors = ButtonDefaults.buttonColors(containerColor = swg.danger),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Cancelar llamada (Recomendado)")
                            }
                            OutlinedButton(
                                onClick = {
                                    AutonomousThreatCache.addTrustedPhone(context, s.normalizedE164.ifBlank { s.rawNumber })
                                    onProceedPhone(s.rawNumber)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("guard_trust_phone_button"),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Confiar en este número")
                            }
                            TextButton(
                                onClick = { onProceedPhone(s.rawNumber) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Ir al marcador igualmente", color = swg.mutedText)
                            }
                        } else {
                            Button(
                                onClick = { onProceedPhone(s.rawNumber) },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Abrir marcador")
                            }
                        }
                    }

                    is GuardUiState.MailVerdict -> {
                        val risky = s.score >= 50
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(if (risky) swg.warningBg else swg.successBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (risky) Icons.Outlined.WarningAmber else Icons.Outlined.Email,
                                contentDescription = null,
                                tint = if (risky) swg.warning else swg.success,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Text(
                            text = if (risky) "Correo de riesgo detectado" else "Dirección verificada",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "${s.address} · ${s.score}/100",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                        )
                        if (s.findings.isNotEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                s.findings.forEach {
                                    Text(
                                        text = "• $it",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        if (risky) {
                            Button(
                                onClick = onCancel,
                                colors = ButtonDefaults.buttonColors(containerColor = swg.danger),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("No escribir (Seguro)")
                            }
                            if (s.domain.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        AutonomousThreatCache.addTrustedDomain(context, s.domain)
                                        onProceedMail(uri)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("guard_trust_mail_domain_button"),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Confiar en ${s.domain}")
                                }
                            }
                            TextButton(onClick = { onProceedMail(uri) }, modifier = Modifier.height(48.dp)) {
                                Text("Continuar al correo", color = swg.mutedText)
                            }
                        } else {
                            Button(
                                onClick = { onProceedMail(uri) },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Abrir app de correo")
                            }
                        }
                    }
                }
            }
        }
    }
}
