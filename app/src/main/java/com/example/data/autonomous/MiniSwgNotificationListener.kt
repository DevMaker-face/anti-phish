package com.example.data.autonomous

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.data.engine.EmailSpoofingAnalyzer
import com.example.data.engine.ReputationEngine
import com.example.data.engine.SmishingAnalyzer
import com.example.data.model.ThreatEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * On-device autonomous notification scanner (explicitly enabled by user in System Settings).
 * Privacy rule: raw SMS/email bodies and OTP digits are inspected strictly in memory and
 * NEVER persisted, logged, or sent over the network. Only domain/sender indicators, risk score,
 * category, and SHA-256 hash are stored locally.
 */
class MiniSwgNotificationListener : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val smsAndChatPackages = setOf(
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.thoughtcrime.securesms",
        "com.facebook.orca",
        "com.instagram.android",
        "com.discord",
        "com.Slack"
    )

    private val emailPackages = setOf(
        "com.google.android.gm",
        "com.microsoft.office.outlook",
        "com.yahoo.mobile.client.android.mail",
        "com.samsung.android.email.provider",
        "ch.protonmail.android",
        "com.fsck.k9",
        "net.thunderbird.android",
        "com.apple.android.mail"
    )

    private val urlRegex = Regex("""https?://[^\s<>"')]+""", RegexOption.IGNORE_CASE)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        // Prevent feedback loops from our own security alerts
        if (sbn.packageName == packageName) return
        if (sbn.isOngoing) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val settings = AutonomousThreatCache.loadSettings(this)
        if (!settings.autoScanNotifications) return

        val pkg = sbn.packageName
        val category = notification.category
        val isEmail = pkg in emailPackages || category == Notification.CATEGORY_EMAIL
        val isSmsOrChat = pkg in smsAndChatPackages || category == Notification.CATEGORY_MESSAGE

        if (isEmail && !settings.autoScanEmail) return
        if (isSmsOrChat && !settings.autoScanSms) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().trim()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty().trim()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty().trim()

        val messageLines = extractMessagingStyleLines(extras)
        val bodyCombined = buildString {
            if (bigText.isNotBlank()) append(bigText)
            else if (text.isNotBlank()) append(text)
            if (messageLines.isNotBlank()) {
                if (isNotEmpty()) append('\n')
                append(messageLines)
            }
        }.trim()

        if (bodyCombined.isBlank() && title.isBlank()) return

        // For apps outside email/SMS/chat categories, only inspect if there is an actual URL present
        val containsUrl = urlRegex.containsMatchIn(bodyCombined)
        if (!isEmail && !isSmsOrChat && !containsUrl) return

        val dedupHash = SmishingAnalyzer.sha256Hex("${sbn.key}|$title|$bodyCombined")
        if (!AutonomousThreatCache.markHashIfNew(this, dedupHash)) return

        serviceScope.launch {
            runCatching {
                val blocklist = AutonomousThreatCache.getBlocklistSnapshot(this@MiniSwgNotificationListener)
                if (isEmail) {
                    inspectEmailNotification(
                        senderLabel = title.ifBlank { subText.ifBlank { "Remitente de correo" } },
                        subText = subText,
                        body = bodyCombined,
                        pkg = pkg,
                        blocklist = blocklist,
                        minAlertScore = settings.minAlertScore,
                        autoBlockThreshold = settings.autoBlockThreshold
                    )
                } else {
                    inspectMessageNotification(
                        senderLabel = title.ifBlank { "Remitente desconocido" },
                        body = bodyCombined,
                        pkg = pkg,
                        isKnownMessaging = isSmsOrChat,
                        blocklist = blocklist,
                        minAlertScore = settings.minAlertScore,
                        autoBlockThreshold = settings.autoBlockThreshold
                    )
                }
            }
        }
    }

    private suspend fun inspectEmailNotification(
        senderLabel: String,
        subText: String,
        body: String,
        pkg: String,
        blocklist: Map<String, String>,
        minAlertScore: Int,
        autoBlockThreshold: Int
    ) {
        val whitelist = AutonomousThreatCache.getCombinedWhitelist(this)
        // NOTE: On Android Gmail/Outlook, EXTRA_SUB_TEXT is the recipient's own account email (or folder),
        // NOT the sender's address. Only pass senderLabel as fromHint if it explicitly contains '@'.
        val fromHint = if (senderLabel.contains("@")) senderLabel else ""
        val emailResult = EmailSpoofingAnalyzer.analyze(
            rawHeadersOrText = "",
            fromOverride = fromHint,
            bodyText = "$senderLabel\n$body",
            attachmentNames = "",
            performNetworkChecks = false
        )

        var score = emailResult.riskScore
        val extraFindings = mutableListOf<String>()
        var flaggedDomain: String? = null

        val urls = (emailResult.extractedUrls + urlRegex.findAll(body).map { it.value }).distinct().take(6)
        for (rawUrl in urls) {
            val domain = ReputationEngine.extractDomain(rawUrl)
            if (AutonomousThreatCache.isDomainTrusted(this, domain)) continue
            val blockSource = AutonomousThreatCache.findBlockedDomainSource(this, domain)
            if (blockSource != null) {
                score = maxOf(score, 92)
                flaggedDomain = domain
                extraFindings.add("Enlace en blocklist ($blockSource): $domain")
                break
            }
            val quickScore = ReputationEngine.analyzeDomainLocalOnly(rawUrl, whitelist).toInt()
            if (quickScore >= 45) {
                score = maxOf(score, quickScore)
                flaggedDomain = domain
                extraFindings.add("Dominio sospechoso en correo: $domain")
            }
        }

        // Also match local SMS/phishing urgency + shortener heuristics for email snippets
        val smsHeuristic = SmishingAnalyzer.analyze(senderLabel, body, blocklist, whitelist)
        if (smsHeuristic.shortenedUrls.isNotEmpty() || smsHeuristic.flaggedDomains.isNotEmpty()) {
            score = maxOf(score, smsHeuristic.riskScore)
            if (smsHeuristic.shortenedUrls.isNotEmpty()) {
                extraFindings.add("Incluye enlace acortado sospechoso")
            }
        }

        if (score < minAlertScore) return

        val severity = scoreToSeverity(score)
        val action = if (score >= autoBlockThreshold) "blocked" else "warned"
        val appLabel = friendlyAppLabel(pkg)
        val target = flaggedDomain ?: emailResult.senderDomain.ifBlank { senderLabel.take(48) }
        val reason = (extraFindings + emailResult.findings).firstOrNull()
            ?: emailResult.verdict

        AutonomousThreatCache.enqueueEvent(
            this,
            ThreatEvent(
                id = UUID.randomUUID().toString(),
                timestampMillis = System.currentTimeMillis(),
                target = target,
                threatType = "auto_email_phishing",
                severity = severity,
                action = action,
                score = score.toDouble(),
                source = "Escudo $appLabel",
                reason = reason.take(180)
            )
        )
        ThreatNotificationHelper.notifyThreat(
            context = this,
            title = "Alerta en correo ($appLabel) · $score/100",
            body = "Posible spoofing/phishing detectado en $target. $reason",
            uniqueKey = (target + pkg).hashCode()
        )
    }

    private fun inspectMessageNotification(
        senderLabel: String,
        body: String,
        pkg: String,
        isKnownMessaging: Boolean,
        blocklist: Map<String, String>,
        minAlertScore: Int,
        autoBlockThreshold: Int
    ) {
        val whitelist = AutonomousThreatCache.getCombinedWhitelist(this)
        val result = SmishingAnalyzer.analyze(
            senderRaw = senderLabel,
            messageBody = body,
            blocklistMap = blocklist,
            whitelist = whitelist
        )
        var score = result.riskScore
        var flaggedTarget = result.flaggedDomains.firstOrNull()?.substringBefore(" ")

        // If message came from an unknown/general app, require URL-based risk to cut false positives
        if (!isKnownMessaging && result.extractedUrls.isEmpty()) return

        if (score < minAlertScore) return

        val severity = scoreToSeverity(score)
        val action = if (score >= autoBlockThreshold) "blocked" else "warned"
        val appLabel = friendlyAppLabel(pkg)

        // Never store OTP digits or full SMS text; store sender/domain and privacy-preserving SHA-256 prefix
        val target = flaggedTarget ?: senderLabel.take(40)
        val sanitizedReason = when {
            result.otpDetected && result.extractedUrls.isNotEmpty() ->
                "Posible robo de código OTP con enlace externo (SHA: ${result.messageHashSha256.take(10)})"
            result.flaggedDomains.isNotEmpty() ->
                "Dominio sospechoso detectado: ${result.flaggedDomains.first()}"
            result.shortenedUrls.isNotEmpty() ->
                "Enlace acortado sospechoso en ${result.scamCategory.label}"
            else ->
                "${result.verdict} (SHA: ${result.messageHashSha256.take(10)})"
        }

        AutonomousThreatCache.enqueueEvent(
            this,
            ThreatEvent(
                id = UUID.randomUUID().toString(),
                timestampMillis = System.currentTimeMillis(),
                target = target,
                threatType = if (result.otpDetected) "auto_smishing_otp" else "auto_smishing",
                severity = severity,
                action = action,
                score = score.toDouble(),
                source = "Escudo $appLabel",
                reason = sanitizedReason.take(180)
            )
        )
        ThreatNotificationHelper.notifyThreat(
            context = this,
            title = "Alerta en $appLabel · $score/100",
            body = "No pulses enlaces ni compartas códigos. $sanitizedReason",
            uniqueKey = (target + pkg).hashCode()
        )
    }

    private fun extractMessagingStyleLines(extras: android.os.Bundle): String {
        val rawMessages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Bundle::class.java)
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?.filterIsInstance<android.os.Bundle>()
                ?.toTypedArray()
        } ?: return ""
        return rawMessages.takeLast(3)
            .mapNotNull { it.getCharSequence("text")?.toString()?.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }

    private fun friendlyAppLabel(pkg: String): String = when (pkg) {
        "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms" -> "SMS"
        "com.whatsapp", "com.whatsapp.w4b" -> "WhatsApp"
        "org.telegram.messenger" -> "Telegram"
        "org.thoughtcrime.securesms" -> "Signal"
        "com.google.android.gm" -> "Gmail"
        "com.microsoft.office.outlook" -> "Outlook"
        "com.yahoo.mobile.client.android.mail" -> "Yahoo Mail"
        "ch.protonmail.android" -> "Proton Mail"
        "com.facebook.orca" -> "Messenger"
        "com.instagram.android" -> "Instagram"
        "com.discord" -> "Discord"
        "com.Slack" -> "Slack"
        else -> "Notificación"
    }

    private fun scoreToSeverity(score: Int): String = when {
        score >= 75 -> "critical"
        score >= 55 -> "high"
        score >= 30 -> "medium"
        else -> "low"
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
