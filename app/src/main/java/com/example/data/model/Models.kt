package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

data class DashboardStats(
    val totalScans: Int = 0,
    val blockedDomains: Int = 0,
    val threatsDetected: Int = 0,
    val activeAlerts: Int = 0,
    val blocklistEntries: Int = 0,
    val zeroDayCount: Int = 0,
    val communityReportsCount: Int = 0
)

data class DnsConfig(
    val enabled: Boolean = true,
    val upstreamDns: List<String> = listOf("1.1.1.1", "8.8.8.8", "9.9.9.9"),
    val blockThreshold: Int = 70,
    val whitelist: List<String> = listOf(
        "github.com",
        "gitlab.com",
        "google.com",
        "microsoft.com",
        "apple.com",
        "cloudflare.com",
        "localhost"
    )
)

data class TlsConfig(
    val strictCertCheck: Boolean = true,
    val pinningExceptions: List<String> = listOf(
        "login.microsoftonline.com",
        "graph.microsoft.com",
        "accounts.google.com",
        "oauth2.googleapis.com",
        "*.apple.com",
        "*.chase.com",
        "*.bankofamerica.com",
        "*.paypal.com",
        "*.windowsupdate.com",
        "*.slack.com",
        "*.discord.com",
        "*.zoom.us",
        "*.signal.org",
        "*.telegram.org",
        "*.whatsapp.net"
    )
)

data class AppSettings(
    val darkMode: Boolean = false,
    val dns: DnsConfig = DnsConfig(),
    val tls: TlsConfig = TlsConfig()
)

data class ThreatEvent(
    val id: String,
    val timestampMillis: Long,
    val target: String,
    val threatType: String,
    val severity: String, // critical, high, medium, low, clean
    val action: String,   // blocked, denied, isolated, challenged, warned, allowed
    val score: Double = 0.0,
    val source: String = "Local Engine",
    val reason: String = ""
)

data class ReputationFactor(
    val name: String,
    val weight: Double,
    val value: Double,
    val description: String
)

data class SslInfo(
    val valid: Boolean = false,
    val issuer: String = "",
    val subject: String = "",
    val daysUntilExpiry: Int = 0,
    val isSelfSigned: Boolean = false,
    val isLetsEncrypt: Boolean = false,
    val sans: List<String> = emptyList(),
    val keySize: Int = 0,
    val signatureAlgorithm: String = "",
    val error: String? = null
)

data class DnsInfo(
    val hasA: Boolean = false,
    val hasAAAA: Boolean = false,
    val hasMX: Boolean = false,
    val hasTXT: Boolean = false,
    val hasSPF: Boolean = false,
    val hasDMARC: Boolean = false,
    val hasDKIM: Boolean = false,
    val nameservers: List<String> = emptyList(),
    val cnameChain: List<String> = emptyList(),
    val isCnameToCloud: Boolean = false,
    val cloudProvider: String = "",
    val ttl: Long = 0,
    val fastFlux: Boolean = false
)

data class WhoisInfo(
    val registrar: String = "",
    val creationDateIso: String? = null,
    val expiryDateIso: String? = null,
    val domainAgeDays: Int? = null,
    val registrantOrg: String = "",
    val privacyProtected: Boolean = false,
    val nameServers: List<String> = emptyList()
)

data class ContentInfo(
    val hasLoginForm: Boolean = false,
    val hasPasswordField: Boolean = false,
    val brandKeywords: List<String> = emptyList(),
    val pageTitle: String = "",
    val scriptCount: Int = 0,
    val iframeCount: Int = 0,
    val suspiciousPatterns: List<String> = emptyList(),
    val entropy: Double = 0.0,
    val dlpViolations: List<DlpViolation> = emptyList()
)

data class DlpViolation(
    val ruleId: String,
    val name: String,
    val severity: String, // critical, high, medium, low
    val action: String,   // block, warn, log
    val count: Int,
    val sample: String = ""
)

data class PolicyDecision(
    val action: String, // allow, warn, challenge, isolate, deny
    val reason: String,
    val isVerifiedService: Boolean = false,
    val isAllowedCategory: Boolean = false,
    val isAlwaysIsolate: Boolean = false
)

data class ReputationScore(
    val domain: String,
    val url: String,
    val score: Double,
    val riskLevel: String, // clean, low, medium, high, critical
    val factors: List<ReputationFactor>,
    val heuristicHits: List<String>,
    val sslInfo: SslInfo? = null,
    val dnsInfo: DnsInfo? = null,
    val whoisInfo: WhoisInfo? = null,
    val contentInfo: ContentInfo? = null,
    val policyDecision: PolicyDecision? = null,
    val isBlocked: Boolean = false,
    val isWhitelisted: Boolean = false,
    val blocklistSource: String? = null,
    val blockReason: String = "",
    val analyzedAtMillis: Long = System.currentTimeMillis(),
    val usedNetwork: Boolean = false,
    val entropy: Double = 0.0
)

data class ThreatFeed(
    val name: String,
    val url: String,
    val format: String, // csv, txt, json
    val column: Int = 0,
    val refreshLabel: String,
    val tags: List<String>,
    val requiresAuthNote: String? = null,
    val enabled: Boolean = true,
    val lastSyncMillis: Long? = null,
    val entryCount: Int = 0,
    val status: String = "idle", // idle, syncing, ok, error
    val errorMessage: String? = null
)

data class ZeroDayCve(
    val cveId: String,
    val vendorProject: String,
    val product: String,
    val vulnerabilityName: String,
    val dateAdded: String,
    val shortDescription: String,
    val requiredAction: String,
    val dueDate: String,
    val knownRansomwareCampaignUse: Boolean,
    val cwes: List<String> = emptyList()
)

data class EmailAnalysisResult(
    val fromAddress: String,
    val displayName: String,
    val replyToAddress: String,
    val returnPathAddress: String,
    val senderDomain: String,
    val spfStatus: String,    // pass, missing, softfail, permfail, unknown
    val spfRecord: String,
    val dmarcStatus: String,  // reject, quarantine, none, missing, unknown
    val dmarcRecord: String,
    val dkimHeaderPresent: Boolean,
    val dkimSelectorHint: String,
    val bimiStatus: String,   // present, missing, unknown
    val headerMismatch: Boolean,
    val spoofedBrand: String?,
    val suspiciousAttachments: List<String>,
    val urgencyHits: List<String>,
    val extractedUrls: List<String>,
    val riskScore: Int,
    val riskLevel: String,    // clean, low, medium, high, critical
    val verdict: String,
    val findings: List<String>,
    val usedNetwork: Boolean,
    val analyzedAtMillis: Long = System.currentTimeMillis()
)

data class SmsAnalysisResult(
    val sender: String,
    val senderType: String, // alphanumeric, e164, shortcode, unknown
    val messageHashSha256: String,
    val extractedUrls: List<String>,
    val shortenedUrls: List<String>,
    val flaggedDomains: List<String>,
    val otpDetected: Boolean,
    val detectedCodes: List<String>,
    val scamCategory: ScamCategory,
    val urgencyHits: List<String>,
    val senderSpoofHints: List<String>,
    val riskScore: Int,
    val riskLevel: String,
    val verdict: String,
    val findings: List<String>,
    val analyzedAtMillis: Long = System.currentTimeMillis()
)

data class TrendPoint(
    val label: String,
    val threats: Int,
    val blocked: Int
)

enum class FraudChannelType(val label: String) {
    VOICE("Llamada (Voz)"),
    SMS("SMS"),
    MMS("MMS"),
    RCS("RCS")
}

enum class FraudThreatVector(val label: String) {
    VISHING("Vishing"),
    SMISHING("Smishing"),
    ROBOCALL("Robocall"),
    SPAM_TEXT("Spam SMS")
}

enum class ScamCategory(val label: String) {
    GOVERNMENT_IMPOSTOR("Gobierno / Hacienda"),
    FINANCIAL_BANKING("Banco / Finanzas"),
    TECH_SUPPORT("Soporte técnico"),
    PACKAGE_DELIVERY("Paquetería / Envíos"),
    LOAN_DEBT_RELIEF("Préstamos / Deudas"),
    SWEEPSTAKES_PRIZE("Premios / Sorteos"),
    HEALTHCARE_INSURANCE("Salud / Seguros"),
    OTP_THEFT("Robo de código OTP"),
    OTHER("Otro fraude")
}

enum class StirShakenStatus(val label: String) {
    AUTHENTICATED("Autenticada"),
    NOT_AUTHENTICATED("No autenticada"),
    UNSUPPORTED("No soportada / Desc.")
}

enum class AttestationLevel(val label: String) {
    A("A (Completa)"),
    B("B (Parcial)"),
    C("C (Gateway)"),
    NONE("Sin nivel")
}

enum class UserActionTaken(val label: String) {
    DISCONNECTED_IMMEDIATELY("Colgué / Ignoré"),
    INTERACTED_WITH_BOT("Respondí al bot"),
    CREDENTIALS_COMPROMISED("Credenciales expuestas"),
    FINANCIAL_LOSS("Pérdida económica"),
    BLOCKED_LOCALLY("Bloqueado localmente")
}

@Keep
@IgnoreExtraProperties
data class FraudNumberReport(
    @DocumentId val id: String = "",
    val userId: String = "",
    val visibility: String = "COMMUNITY",
    val phoneNumber: String = "",
    val countryCode: String? = null,
    val channelType: String = FraudChannelType.SMS.name,
    val threatVector: String = FraudThreatVector.SMISHING.name,
    val scamCategory: String = ScamCategory.OTHER.name,
    val stirShakenStatus: String = StirShakenStatus.UNSUPPORTED.name,
    val attestationLevel: String = AttestationLevel.NONE.name,
    val reason: String = "",
    val userActionTaken: String = UserActionTaken.BLOCKED_LOCALLY.name,
    val landingUrlDomain: String? = null,
    val messageBodyHash: String? = null,
    val reportCount: Long = 1L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class PendingFraudDraft(
    val phoneNumber: String = "",
    val channelType: FraudChannelType = FraudChannelType.SMS,
    val threatVector: FraudThreatVector = FraudThreatVector.SMISHING,
    val scamCategory: ScamCategory = ScamCategory.OTHER,
    val stirShakenStatus: StirShakenStatus = StirShakenStatus.UNSUPPORTED,
    val reason: String = "",
    val landingUrlDomain: String = "",
    val messageBodyHash: String = ""
)

enum class AppDestination(val route: String) {
    DASHBOARD("dashboard"),
    THREATS("threats"),
    FRAUD_NUMBERS("fraud_numbers"),
    CONFIG("config")
}
