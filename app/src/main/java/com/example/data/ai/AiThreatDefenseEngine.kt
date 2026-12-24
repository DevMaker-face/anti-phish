package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import com.example.data.autonomous.AutonomousSettings
import com.example.data.autonomous.NetworkSecurityTelemetryCollector
import com.example.data.autonomous.ShieldStatus
import com.example.data.model.DashboardStats
import com.example.data.model.EmailAnalysisResult
import com.example.data.model.ReputationScore
import com.example.data.model.SmsAnalysisResult
import com.example.data.model.ThreatEvent
import com.example.data.model.ZeroDayCve
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val TAG = "AiThreatDefense"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_IMAGE_DIM_PX = 1024

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

private val ALLOWED_ACTION_TYPES = AiActionType.entries.map { it.name }

/**
 * Firebase AI Logic defense engine powering structured JSON threat verdicts,
 * multimodal screenshot/QR inspection, tactical defense posture synthesis,
 * and executable one-tap controls across all Mini-SWG security fronts.
 */
object AiThreatDefenseEngine {

    private val systemPrompt = content {
        text(
            "Eres el motor táctico de ciberdefensa de Mini-SWG (INSE EIRL). " +
                "Responde SIEMPRE en español claro, directo y accionable. " +
                "No generes texto conversacional ni explicaciones largas: produce señales cuantificadas, " +
                "indicadores extraídos (dominios, teléfonos, URLs, códigos QR si aparecen) y acciones ejecutables " +
                "exactas usando únicamente los tipos de acción permitidos. " +
                "Evita falsos positivos con dominios bancarios/plataformas legítimas verificadas."
        )
    }

    private val vectorScoreSchema = Schema.obj(
        properties = mapOf(
            "key" to Schema.string(description = "Short machine key"),
            "label" to Schema.string(description = "Short Spanish label (1-2 words)"),
            "score" to Schema.integer(description = "Risk intensity from 0 to 100")
        )
    )

    private val defenseActionSchema = Schema.obj(
        properties = mapOf(
            "type" to Schema.enumeration(
                values = ALLOWED_ACTION_TYPES,
                description = "Executable control action type"
            ),
            "title" to Schema.string(description = "Short button title in Spanish (max 5 words)"),
            "description" to Schema.string(description = "Concise effect description (max 14 words)"),
            "impactLabel" to Schema.enumeration(
                values = listOf("ALTO", "MEDIO", "BAJO"),
                description = "Security impact level"
            ),
            "target" to Schema.string(description = "Domain or E.164 phone if applicable", nullable = true),
            "minAlertScore" to Schema.integer(description = "Proposed alert threshold (25-85) for ADJUST_THRESHOLDS", nullable = true),
            "autoBlockThreshold" to Schema.integer(description = "Proposed block threshold (45-98) for ADJUST_THRESHOLDS", nullable = true),
            "enableValue" to Schema.boolean(description = "Target boolean state for TOGGLE_* actions", nullable = true)
        ),
        optionalProperties = listOf("target", "minAlertScore", "autoBlockThreshold", "enableValue")
    )

    private val verdictSchema = Schema.obj(
        properties = mapOf(
            "riskScore" to Schema.integer(description = "Overall threat risk 0 to 100"),
            "confidence" to Schema.integer(description = "AI confidence 0 to 100"),
            "verdictCode" to Schema.enumeration(
                values = listOf("CRITICAL", "HIGH", "MEDIUM", "LOW", "SAFE"),
                description = "Normalized risk level"
            ),
            "threatVector" to Schema.enumeration(
                values = listOf("PHISHING", "SMISHING", "VISHING", "QR_SCAM", "MALWARE", "SPOOFING", "LEGIT"),
                description = "Primary attack vector"
            ),
            "headline" to Schema.string(description = "Punchy one-line tactical verdict (max 14 words)"),
            "manipulationTactics" to Schema.array(
                items = Schema.string(),
                description = "Up to 5 short Spanish manipulation tactic tags (e.g. Urgencia artificial)"
            ),
            "extractedIndicators" to Schema.array(
                items = Schema.string(),
                description = "Domains, URLs, phones or QR targets found"
            ),
            "detectedPhone" to Schema.string(description = "Most suspicious phone number if present", nullable = true),
            "detectedDomain" to Schema.string(description = "Most suspicious domain if present", nullable = true),
            "vectorScores" to Schema.array(
                items = vectorScoreSchema,
                description = "Exactly 4 scored dimensions: Urgencia, Autoridad, Robo Datos, Ofuscación"
            ),
            "recommendedActions" to Schema.array(
                items = defenseActionSchema,
                description = "1 to 4 concrete executable defense controls"
            )
        ),
        optionalProperties = listOf("detectedPhone", "detectedDomain")
    )

    private val postureSchema = Schema.obj(
        properties = mapOf(
            "postureScore" to Schema.integer(description = "Overall defense resilience score 0 to 100 (higher is safer)"),
            "alertLevel" to Schema.enumeration(
                values = listOf("OPTIMAL", "GUARDED", "ELEVATED", "CRITICAL"),
                description = "Current posture alert level"
            ),
            "summary" to Schema.string(description = "Max 18 words tactical posture summary"),
            "radarAxes" to Schema.array(
                items = vectorScoreSchema,
                description = "Exactly 5 risk radar axes: Phishing, Smishing, Vishing, Red/DNS, Zero-Day"
            ),
            "playbooks" to Schema.array(
                items = defenseActionSchema,
                description = "2 to 6 prioritized one-tap defense reconfiguration actions"
            )
        )
    )

    private val cveTriageSchema = Schema.obj(
        properties = mapOf(
            "exposureLevel" to Schema.enumeration(
                values = listOf("CRITICAL", "HIGH", "MODERATE", "LOW", "MINIMAL"),
                description = "Exposure level for Android/personal web users"
            ),
            "urgencyScore" to Schema.integer(description = "Urgency score 0 to 100"),
            "affectsMobileOrWeb" to Schema.boolean(description = "True if mobile OS, browser, router, or common cloud/mail app"),
            "headline" to Schema.string(description = "One-line operational impact (max 14 words)"),
            "attackSurface" to Schema.string(description = "Short attack surface tag (e.g. Navegador móvil / Router)"),
            "mitigationSteps" to Schema.array(
                items = Schema.string(),
                description = "Exactly 3 concise, concrete mitigation steps in Spanish"
            ),
            "recommendedActions" to Schema.array(
                items = defenseActionSchema,
                description = "1 to 2 executable Mini-SWG shield actions"
            )
        )
    )

    private val compromiseSchema = Schema.obj(
        properties = mapOf(
            "compromiseScore" to Schema.integer(description = "Estimated compromise risk 0 to 100"),
            "compromiseLevel" to Schema.enumeration(
                values = listOf("SECURE", "LOW", "ELEVATED", "HIGH", "CRITICAL"),
                description = "Overall compromise risk level"
            ),
            "headline" to Schema.string(description = "Short punchy verdict in Spanish (max 14 words)"),
            "networkVerdict" to Schema.string(description = "Concise operational status (max 22 words)"),
            "exposureAxes" to Schema.array(
                items = vectorScoreSchema,
                description = "Exactly 5 risk axes: DNS, Puertos, Proxy, Túnel/C2, Comms"
            ),
            "findings" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "category" to Schema.enumeration(values = listOf("DNS", "PUERTO", "PROXY", "TUNEL", "COMMS")),
                        "severity" to Schema.enumeration(values = listOf("CRITICAL", "HIGH", "MEDIUM", "LOW")),
                        "title" to Schema.string(description = "Short Spanish finding title (max 7 words)"),
                        "evidence" to Schema.string(description = "Exact metric/port/domain evidence"),
                        "mitigation" to Schema.string(description = "Concrete step to remediate (max 12 words)")
                    )
                ),
                description = "0 to 5 key Indicators of Compromise or hardening gaps"
            ),
            "recommendedActions" to Schema.array(
                items = defenseActionSchema,
                description = "1 to 4 executable Mini-SWG defense actions"
            )
        )
    )

    private fun buildModel(
        modelName: String,
        level: ThinkingLevel,
        schema: Schema,
        maxTokens: Int
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        systemInstruction = systemPrompt,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }
    )

    // Lazily constructed primary (gemini-4-hydrogen, LOW) and fallback (gemini-3.5-flash-lite, MINIMAL) pairs
    private val primaryVerdictModel by lazy { buildModel(PRIMARY_MODEL, ThinkingLevel.LOW, verdictSchema, 4096) }
    private val fallbackVerdictModel by lazy { buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, verdictSchema, 4096) }

    private val primaryPostureModel by lazy { buildModel(PRIMARY_MODEL, ThinkingLevel.LOW, postureSchema, 6144) }
    private val fallbackPostureModel by lazy { buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, postureSchema, 6144) }

    private val primaryCveModel by lazy { buildModel(PRIMARY_MODEL, ThinkingLevel.LOW, cveTriageSchema, 4096) }
    private val fallbackCveModel by lazy { buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, cveTriageSchema, 4096) }

    private val primaryCompromiseModel by lazy { buildModel(PRIMARY_MODEL, ThinkingLevel.LOW, compromiseSchema, 4096) }
    private val fallbackCompromiseModel by lazy { buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, compromiseSchema, 4096) }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun streamJsonWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        prompt: Content
    ): Pair<String, String> {
        try {
            val text = withTimeout(PRIMARY_TIMEOUT_MS) {
                collectStream(primary, prompt)
            }
            return text to PRIMARY_MODEL
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        val fallbackText = withTimeout(FALLBACK_TIMEOUT_MS) {
            collectStream(fallback, prompt)
        }
        return fallbackText to FALLBACK_MODEL
    }

    private suspend fun collectStream(model: GenerativeModel, prompt: Content): String {
        val buffer = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
            }
        }
        val out = buffer.toString()
        if (out.isBlank()) {
            throw IllegalStateException("La respuesta estructurada de IA llegó vacía.")
        }
        return out
    }

    /**
     * Multimodal visual inspection of screenshots (SMS, WhatsApp, email, call screen, QR codes, browser popups).
     * Image is decoded and downscaled off the main thread to remain well under the 20MB inline payload limit.
     */
    suspend fun analyzeVisualEvidence(
        context: Context,
        imageUri: Uri,
        contextHint: String = "Captura sospechosa (SMS, correo, llamada o código QR)"
    ): AiDefenseVerdict {
        val bitmap = withContext(Dispatchers.IO) {
            decodeScaledBitmap(context, imageUri, MAX_IMAGE_DIM_PX)
        } ?: throw IllegalArgumentException("No se pudo leer la imagen seleccionada.")

        val prompt = content {
            image(bitmap)
            text(
                "Analiza visualmente esta captura de pantalla de seguridad móvil.\n" +
                    "Contexto: $contextHint\n" +
                    "1. Extrae dominios, URLs, números telefónicos o destino de códigos QR visibles.\n" +
                    "2. Detecta ingeniería social, suplantación de bancos/paquetería/gobierno, códigos OTP o malware.\n" +
                    "3. Puntúa las 4 dimensiones (Urgencia, Autoridad, Robo Datos, Ofuscación).\n" +
                    "4. Propón acciones ejecutables reales (ADD_DOMAIN_BLOCK, REPORT_FRAUD_DRAFT, ADJUST_THRESHOLDS, TOGGLE_BLOCK_FRAUD_CALLS, etc.)."
            )
        }
        val (json, modelName) = streamJsonWithFallback(primaryVerdictModel, fallbackVerdictModel, prompt)
        return AiThreatJsonParser.parseVerdict(
            jsonString = json,
            subjectLabel = "Evidencia visual",
            channelSource = "vision",
            modelUsed = modelName
        )
    }

    suspend fun evaluateUrlAndPolicy(score: ReputationScore): AiDefenseVerdict {
        val summary = buildString {
            appendLine("Dominio: ${score.domain}")
            appendLine("URL analizada: ${score.url}")
            appendLine("Puntaje heurístico/local: ${score.score.toInt()}/100 (${score.riskLevel})")
            appendLine("Bloqueado actualmente: ${score.isBlocked} | En whitelist: ${score.isWhitelisted}")
            if (!score.blocklistSource.isNullOrBlank()) appendLine("Fuente blocklist: ${score.blocklistSource}")
            if (score.blockReason.isNotBlank()) appendLine("Motivo: ${score.blockReason}")
            if (score.heuristicHits.isNotEmpty()) appendLine("Heurísticas: ${score.heuristicHits.take(10).joinToString(" | ")}")
            score.sslInfo?.let { appendLine("SSL válido=${it.valid}, autofirmado=${it.isSelfSigned}, días=${it.daysUntilExpiry}") }
            score.whoisInfo?.let { appendLine("WHOIS edadDias=${it.domainAgeDays}, privacidad=${it.privacyProtected}, reg=${it.registrar}") }
            score.contentInfo?.let {
                appendLine("HTML login=${it.hasLoginForm}, password=${it.hasPasswordField}, marcas=${it.brandKeywords.take(5).joinToString(",")}, dlp=${it.dlpViolations.size}")
            }
            appendLine("Evalúa si es amenaza real o posible falso positivo. Propón ADD_DOMAIN_BLOCK o ADD_DOMAIN_TRUST usando target='${score.domain}', y opcionalmente ADJUST_THRESHOLDS.")
        }
        val (json, modelName) = streamJsonWithFallback(
            primaryVerdictModel,
            fallbackVerdictModel,
            content { text(summary) }
        )
        return AiThreatJsonParser.parseVerdict(
            jsonString = json,
            subjectLabel = score.domain,
            channelSource = "url",
            modelUsed = modelName
        )
    }

    suspend fun evaluateSms(result: SmsAnalysisResult): AiDefenseVerdict {
        val summary = buildString {
            appendLine("Canal: SMS / Mensajería")
            appendLine("Remitente: ${result.sender} (tipo: ${result.senderType})")
            appendLine("Puntaje local: ${result.riskScore}/100 (${result.riskLevel})")
            appendLine("Categoría heurística: ${result.scamCategory.label}")
            appendLine("OTP detectado: ${result.otpDetected}")
            appendLine("Veredicto local: ${result.verdict}")
            if (result.extractedUrls.isNotEmpty()) appendLine("URLs extraídas: ${result.extractedUrls.take(5).joinToString(", ")}")
            if (result.findings.isNotEmpty()) appendLine("Hallazgos: ${result.findings.take(8).joinToString(" | ")}")
            appendLine("Evalúa ingeniería social (Urgencia, Autoridad, Robo Datos, Ofuscación) y devuelve acciones ejecutables (ADD_DOMAIN_BLOCK, REPORT_FRAUD_DRAFT, ADJUST_THRESHOLDS, TOGGLE_DNS_HEURISTICS).")
        }
        val (json, modelName) = streamJsonWithFallback(
            primaryVerdictModel,
            fallbackVerdictModel,
            content { text(summary) }
        )
        return AiThreatJsonParser.parseVerdict(
            jsonString = json,
            subjectLabel = result.sender.ifBlank { "SMS" },
            channelSource = "sms",
            modelUsed = modelName
        )
    }

    suspend fun evaluateEmail(result: EmailAnalysisResult): AiDefenseVerdict {
        val summary = buildString {
            appendLine("Canal: Correo Electrónico")
            appendLine("From: ${result.fromAddress} | Reply-To mismatch: ${result.headerMismatch}")
            appendLine("SPF=${result.spfStatus} | DMARC=${result.dmarcStatus} | DKIM presente=${result.dkimHeaderPresent} | BIMI=${result.bimiStatus}")
            appendLine("Marca suplantada: ${result.spoofedBrand ?: "ninguna"}")
            appendLine("Puntaje local: ${result.riskScore}/100 (${result.riskLevel})")
            appendLine("Veredicto local: ${result.verdict}")
            if (result.findings.isNotEmpty()) appendLine("Hallazgos: ${result.findings.take(8).joinToString(" | ")}")
            appendLine("Evalúa spoofing/suplantación e ingeniería social y devuelve controles ejecutables (ADD_DOMAIN_BLOCK, ADD_DOMAIN_TRUST, REPORT_FRAUD_DRAFT, ADJUST_THRESHOLDS).")
        }
        val (json, modelName) = streamJsonWithFallback(
            primaryVerdictModel,
            fallbackVerdictModel,
            content { text(summary) }
        )
        return AiThreatJsonParser.parseVerdict(
            jsonString = json,
            subjectLabel = result.fromAddress.ifBlank { "Correo" },
            channelSource = "email",
            modelUsed = modelName
        )
    }

    suspend fun evaluateThreatEvent(event: ThreatEvent): AiDefenseVerdict {
        val summary = buildString {
            appendLine("Evento de amenaza registrado localmente (deduplicado por origen más antiguo)")
            appendLine("Objetivo: ${event.target}")
            appendLine("Tipo: ${event.threatType} | Severidad: ${event.severity} | Acción: ${event.action}")
            appendLine("Score: ${event.score.toInt()}/100 | Proveedor inicial: ${event.source}")
            appendLine("Motivo: ${event.reason}")
            appendLine("Evalúa riesgo real vs falso positivo y devuelve controles exactos (ADD_DOMAIN_BLOCK, ADD_DOMAIN_TRUST, ADD_PHONE_TRUST, REPORT_FRAUD_DRAFT, ADJUST_THRESHOLDS).")
        }
        val (json, modelName) = streamJsonWithFallback(
            primaryVerdictModel,
            fallbackVerdictModel,
            content { text(summary) }
        )
        return AiThreatJsonParser.parseVerdict(
            jsonString = json,
            subjectLabel = event.target,
            channelSource = "event",
            modelUsed = modelName
        )
    }

    suspend fun evaluateGuardUrl(
        finalDomain: String,
        cleanedUrl: String,
        score: Int,
        reasons: List<String>
    ): AiDefenseVerdict {
        val summary = buildString {
            appendLine("Inspección en tiempo de clic (SafeLinkGuard)")
            appendLine("Dominio real: $finalDomain")
            appendLine("URL limpia: $cleanedUrl")
            appendLine("Riesgo local: $score/100")
            if (reasons.isNotEmpty()) appendLine("Señales: ${reasons.take(8).joinToString(" | ")}")
            appendLine("Devuelve un veredicto rápido de seguridad y si conviene bloquear (ADD_DOMAIN_BLOCK) o confiar (ADD_DOMAIN_TRUST) en '$finalDomain'.")
        }
        val (json, modelName) = streamJsonWithFallback(
            fallbackVerdictModel,
            primaryVerdictModel,
            content { text(summary) }
        )
        return AiThreatJsonParser.parseVerdict(
            jsonString = json,
            subjectLabel = finalDomain.ifBlank { "Enlace" },
            channelSource = "url",
            modelUsed = modelName
        )
    }

    suspend fun synthesizeDefensePosture(
        stats: DashboardStats,
        settings: AutonomousSettings,
        shieldStatus: ShieldStatus,
        recentThreats: List<ThreatEvent>,
        activeCves: List<ZeroDayCve>,
        userCommand: String = ""
    ): AiDefensePosture {
        val topThreats = recentThreats.take(8).joinToString("\n") {
            "- ${it.threatType} | ${it.severity} | ${it.score.toInt()}/100 | ${it.action} | src=${it.source} | ${it.target}"
        }.ifBlank { "- Sin eventos recientes" }

        val topCves = activeCves.take(5).joinToString("\n") {
            "- ${it.cveId} (${it.vendorProject} ${it.product}) ransomware=${it.knownRansomwareCampaignUse}"
        }.ifBlank { "- Sin CVEs descargados aún" }

        val promptText = buildString {
            if (userCommand.isNotBlank()) {
                appendLine("INSTRUCCIÓN DIRECTA DEL USUARIO: \"$userCommand\"")
                appendLine("Traduce esta orden en un plan completo de configuración usando los tipos de acción exactos.")
            } else {
                appendLine("Genera la postura táctica de ciberdefensa del dispositivo y playbooks ejecutables.")
            }
            appendLine("Telemetría:")
            appendLine("- Escaneos=${stats.totalScans}, Bloqueados=${stats.blockedDomains}, Alertas24h=${stats.activeAlerts}, IOCs=${stats.blocklistEntries}, CVEs=${stats.zeroDayCount}, FraudeComunidad=${stats.communityReportsCount}")
            appendLine("Estado escudos:")
            appendLine("- Notificaciones=${shieldStatus.notificationAccessEnabled}, CallScreening=${shieldStatus.callScreeningEnabled}, LinkGuard=${shieldStatus.browserLinkGuardEnabled}, DnsVPN=${shieldStatus.dnsVpnActive}, DnsBlocked=${shieldStatus.dnsBlockedCount}")
            appendLine("Configuración actual:")
            appendLine("- minAlertScore=${settings.minAlertScore}, autoBlockThreshold=${settings.autoBlockThreshold}, dnsHeuristicBlocking=${settings.dnsHeuristicBlocking}, useQuad9Dns=${settings.useQuad9Dns}, autoBlockFraudCalls=${settings.autoBlockFraudCalls}, autoSilenceUnverifiedCalls=${settings.autoSilenceUnverifiedCalls}, stripUrlTrackers=${settings.stripUrlTrackers}, autoOpenSafeLinks=${settings.autoOpenSafeLinks}, autoScanSms=${settings.autoScanSms}, autoScanEmail=${settings.autoScanEmail}, enablePublicSpamPhoneFeeds=${settings.enablePublicSpamPhoneFeeds}, postCallReportNotification=${settings.postCallReportNotification}, autoStartOnBoot=${settings.autoStartOnBoot}")
            appendLine("Eventos recientes deduplicados:")
            appendLine(topThreats)
            appendLine("Zero-Days CISA KEV recientes:")
            appendLine(topCves)
            appendLine("Para radarAxes devuelve exactamente 5 ejes con keys: phishing, smishing, vishing, dns, zeroday (score 0-100 representando nivel de amenaza/exposición actual).")
            appendLine("Para playbooks propón de 2 a 6 acciones útiles que cumplan la orden del usuario o mejoren la postura (ADJUST_THRESHOLDS, TOGGLE_DNS_HEURISTICS, TOGGLE_QUAD9_DNS, TOGGLE_BLOCK_FRAUD_CALLS, TOGGLE_SILENCE_UNVERIFIED, TOGGLE_STRIP_TRACKERS, TOGGLE_AUTO_OPEN_SAFE_LINKS, TOGGLE_AUTO_SCAN_SMS, TOGGLE_AUTO_SCAN_EMAIL, TOGGLE_PUBLIC_SPAM_FEEDS, TOGGLE_POST_CALL_REPORT, TOGGLE_AUTO_START_BOOT, TOGGLE_TLS_STRICT, SYNC_FEEDS).")
        }
        val (json, modelName) = streamJsonWithFallback(
            primaryPostureModel,
            fallbackPostureModel,
            content { text(promptText) }
        )
        return AiThreatJsonParser.parsePosture(jsonString = json, modelUsed = modelName)
    }

    suspend fun triageZeroDayCve(cve: ZeroDayCve): AiCveTriage {
        val promptText = buildString {
            appendLine("Evalúa el impacto práctico de este CVE explotado activamente (CISA KEV) para un usuario Android/web y oficina pequeña:")
            appendLine("CVE: ${cve.cveId}")
            appendLine("Proveedor/Producto: ${cve.vendorProject} / ${cve.product}")
            appendLine("Nombre: ${cve.vulnerabilityName}")
            appendLine("Ransomware conocido: ${cve.knownRansomwareCampaignUse}")
            appendLine("Descripción: ${cve.shortDescription}")
            appendLine("Acción oficial: ${cve.requiredAction}")
            appendLine("Devuelve 3 pasos concretos de mitigación y 1-2 acciones de escudo Mini-SWG (por ej. TOGGLE_DNS_HEURISTICS, TOGGLE_QUAD9_DNS, SYNC_FEEDS, ADJUST_THRESHOLDS).")
        }
        val (json, modelName) = streamJsonWithFallback(
            primaryCveModel,
            fallbackCveModel,
            content { text(promptText) }
        )
        return AiThreatJsonParser.parseCveTriage(
            jsonString = json,
            cveId = cve.cveId,
            modelUsed = modelName
        )
    }

    /**
     * Analyzes real non-root device network, loopback port, proxy, DNS tunneling,
     * and communications telemetry in search of Indicators of Compromise (IoC).
     */
    suspend fun analyzeNetworkCompromise(
        snapshot: NetworkSecurityTelemetryCollector.NetworkTelemetrySnapshot,
        settings: AutonomousSettings
    ): AiCompromiseAudit {
        val promptText = buildString {
            appendLine("Audita esta telemetría real de red, puertos locales, DNS y comunicaciones Android en busca de compromiso de seguridad (IoC), MITM, DNS tunneling o C2.")
            appendLine("Nota: En Android 10+ sin root /proc/net/tcp puede estar restringido por SELinux (${snapshot.procSockets.restrictedByOs}); no lo reportes como compromiso, evalúa la evidencia real disponible.")
            appendLine("Red: transporte=${snapshot.transportLabel}, validada=${snapshot.isValidated}, portalCautivo=${snapshot.isCaptivePortal}, vpnActiva=${snapshot.isVpnActive}, escudoDnsMiniSwg=${snapshot.dnsVpnShieldActive}")
            appendLine("DNS: servidores=${snapshot.dnsServers.joinToString(",").ifBlank { "auto" }}, privateDns=${snapshot.privateDnsActive} (${snapshot.privateDnsServer.ifBlank { "ninguno" }})")
            appendLine("Proxy HTTP: host=${snapshot.httpProxyHost.ifBlank { "ninguno" }}, puerto=${snapshot.httpProxyPort}")
            val openPortsText = if (snapshot.openLoopbackPorts.isEmpty()) "ninguno de ${snapshot.probedPortCount} sondados"
            else snapshot.openLoopbackPorts.joinToString(" | ") { "${it.port} (${it.serviceLabel})" }
            appendLine("Puertos loopback abiertos: $openPortsText")
            if (!snapshot.procSockets.restrictedByOs) {
                appendLine("Sockets /proc: total=${snapshot.procSockets.totalSockets}, extEst=${snapshot.procSockets.externalEstablishedCount}, remotosSospechosos=${snapshot.procSockets.suspiciousRemotePorts.joinToString(",")}")
            }
            appendLine("Telemetría DNS reciente: consultas=${snapshot.recentDnsCount}, bloqueadas=${snapshot.blockedDnsCount}, sospechosas=${snapshot.suspiciousDnsDomains.joinToString(" | ").ifBlank { "ninguna" }}")
            appendLine("Comunicaciones: llamadasAnalizadas=${snapshot.screenedCallsCount}, noVerificadasOBloqueadas=${snapshot.unverifiedCallsCount}")
            appendLine("Eventos altos/críticos recientes: ${snapshot.recentHighSeverityEvents.joinToString(" | ").ifBlank { "ninguno" }}")
            appendLine("Puntaje determinista local: ${snapshot.localRiskScore}/100 | Hallazgos: ${snapshot.localFindings.joinToString(" | ").ifBlank { "ninguno" }}")
            appendLine("Configuración actual: Quad9=${settings.useQuad9Dns}, heuristicaDNS=${settings.dnsHeuristicBlocking}, bloqueoVishing=${settings.autoBlockFraudCalls}, silencioSTIR=${settings.autoSilenceUnverifiedCalls}, umbralAlerta=${settings.minAlertScore}, umbralBloqueo=${settings.autoBlockThreshold}")
            appendLine("Devuelve exactamente 5 ejes en exposureAxes con keys: dns, ports, proxy, tunnel, comms (score 0-100).")
            appendLine("Devuelve 1 a 4 acciones ejecutables reales (TOGGLE_QUAD9_DNS, TOGGLE_DNS_HEURISTICS, TOGGLE_TLS_STRICT, TOGGLE_SILENCE_UNVERIFIED, ADJUST_THRESHOLDS, SYNC_FEEDS, ADD_DOMAIN_BLOCK).")
        }
        val (json, modelName) = streamJsonWithFallback(
            primaryCompromiseModel,
            fallbackCompromiseModel,
            content { text(promptText) }
        )
        return AiThreatJsonParser.parseCompromiseAudit(jsonString = json, modelUsed = modelName)
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxDimPx: Int): Bitmap? {
        return runCatching {
            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val longest = maxOf(w, h)
                    if (longest > maxDimPx) {
                        val scale = maxDimPx.toFloat() / longest.toFloat()
                        decoder.setTargetSize(
                            (w * scale).toInt().coerceAtLeast(1),
                            (h * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            } ?: return null

            val longest = maxOf(raw.width, raw.height)
            if (longest > maxDimPx) {
                val scale = maxDimPx.toFloat() / longest.toFloat()
                Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                raw
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to decode visual evidence bitmap", err)
        }.getOrNull()
    }
}
