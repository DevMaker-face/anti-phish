package com.example.data.ai

import com.example.data.autonomous.AutonomousSettings
import org.json.JSONArray
import org.json.JSONObject

sealed interface AiUiState<out T> {
    data object Idle : AiUiState<Nothing>
    data object Loading : AiUiState<Nothing>
    data class Success<T>(val data: T) : AiUiState<T>
    data class Error(val message: String) : AiUiState<Nothing>
}

enum class AiActionType(val labelFallback: String) {
    ADD_DOMAIN_BLOCK("Bloquear dominio"),
    ADD_DOMAIN_TRUST("Confiar en dominio"),
    ADD_PHONE_TRUST("Confiar en número"),
    ADJUST_THRESHOLDS("Ajustar umbrales"),
    TOGGLE_DNS_HEURISTICS("Activar heurística DNS"),
    TOGGLE_QUAD9_DNS("Activar Quad9 DNS"),
    TOGGLE_BLOCK_FRAUD_CALLS("Bloquear llamadas fraude"),
    TOGGLE_SILENCE_UNVERIFIED("Silenciar no verificadas"),
    TOGGLE_STRIP_TRACKERS("Limpiar rastreadores"),
    TOGGLE_AUTO_OPEN_SAFE_LINKS("Abrir seguros auto"),
    TOGGLE_AUTO_SCAN_SMS("Auto-analizar SMS"),
    TOGGLE_AUTO_SCAN_EMAIL("Auto-analizar correo"),
    TOGGLE_PUBLIC_SPAM_FEEDS("Listas públicas spam"),
    TOGGLE_POST_CALL_REPORT("Aviso post-llamada"),
    TOGGLE_AUTO_START_BOOT("Inicio automático"),
    TOGGLE_TLS_STRICT("TLS estricto"),
    REPORT_FRAUD_DRAFT("Preparar reporte"),
    SYNC_FEEDS("Sincronizar feeds"),
    NO_ACTION("Sin cambios");

    companion object {
        fun fromWire(raw: String): AiActionType {
            val key = raw.trim().uppercase()
            return entries.firstOrNull { it.name == key } ?: NO_ACTION
        }
    }
}

data class AiDefenseAction(
    val id: String,
    val type: AiActionType,
    val title: String,
    val description: String,
    val impactLabel: String, // ALTO, MEDIO, BAJO
    val target: String = "",
    val minAlertScore: Int? = null,
    val autoBlockThreshold: Int? = null,
    val enableValue: Boolean? = null,
    val applied: Boolean = false
)

data class AiVectorScore(
    val key: String,
    val label: String,
    val score: Int // 0..100 risk intensity
)

data class AiDefenseVerdict(
    val subjectLabel: String,
    val riskScore: Int, // 0..100
    val confidence: Int, // 0..100
    val verdictCode: String, // CRITICAL, HIGH, MEDIUM, LOW, SAFE
    val threatVector: String, // PHISHING, SMISHING, VISHING, QR_SCAM, MALWARE, SPOOFING, LEGIT
    val headline: String,
    val manipulationTactics: List<String>,
    val extractedIndicators: List<String>, // domains, phones, URLs extracted by AI (including from screenshots/QR)
    val vectorScores: List<AiVectorScore>,
    val recommendedActions: List<AiDefenseAction>,
    val channelSource: String, // url, sms, email, vision, event
    val detectedPhone: String = "",
    val detectedDomain: String = "",
    val modelUsed: String = ""
)

data class AiDefensePosture(
    val postureScore: Int, // 0..100 resilience (higher = better protected)
    val alertLevel: String, // OPTIMAL, GUARDED, ELEVATED, CRITICAL
    val summary: String,
    val radarAxes: List<AiVectorScore>, // 5 axes: Phishing, Smishing, Vishing, DNS/Red, Zero-Day
    val playbooks: List<AiDefenseAction>,
    val generatedAtMillis: Long = System.currentTimeMillis(),
    val modelUsed: String = ""
)

data class AiCveTriage(
    val cveId: String,
    val exposureLevel: String, // CRITICAL, HIGH, MODERATE, LOW, MINIMAL
    val urgencyScore: Int, // 0..100
    val affectsMobileOrWeb: Boolean,
    val headline: String,
    val attackSurface: String,
    val mitigationSteps: List<String>,
    val recommendedActions: List<AiDefenseAction>,
    val modelUsed: String = ""
)

data class AiCompromiseFinding(
    val category: String, // DNS, PUERTO, PROXY, TUNEL, COMMS
    val severity: String, // CRITICAL, HIGH, MEDIUM, LOW
    val title: String,
    val evidence: String,
    val mitigation: String
)

data class AiCompromiseAudit(
    val compromiseScore: Int, // 0..100 (higher = higher risk of compromise)
    val compromiseLevel: String, // SECURE, LOW, ELEVATED, HIGH, CRITICAL
    val headline: String,
    val networkVerdict: String,
    val exposureAxes: List<AiVectorScore>, // DNS, Puertos, Proxy, Túnel/C2, Comms
    val findings: List<AiCompromiseFinding>,
    val recommendedActions: List<AiDefenseAction>,
    val generatedAtMillis: Long = System.currentTimeMillis(),
    val modelUsed: String = ""
)

/**
 * Result of applying an AI-proposed control action to device settings/caches.
 */
data class AiActionApplicationResult(
    val updatedSettings: AutonomousSettings,
    val statusTitle: String,
    val statusMessage: String,
    val blockedDomain: String? = null,
    val trustedDomain: String? = null,
    val trustedPhone: String? = null,
    val reportPhoneDraft: String? = null,
    val reportDomainDraft: String? = null,
    val reportReasonDraft: String? = null,
    val triggerSyncFeeds: Boolean = false,
    val triggerSyncPublicSpam: Boolean = false,
    val updatedDnsThreshold: Int? = null,
    val updatedTlsStrict: Boolean? = null
)

object AiThreatJsonParser {

    fun clampScore(value: Int): Int = value.coerceIn(0, 100)

    fun clampAlertThreshold(value: Int): Int = value.coerceIn(25, 85)

    fun clampBlockThreshold(value: Int, minAlert: Int): Int = value.coerceIn(maxOf(minAlert + 5, 45), 98)

    fun parseVerdict(
        jsonString: String,
        subjectLabel: String,
        channelSource: String,
        modelUsed: String = ""
    ): AiDefenseVerdict {
        val j = JSONObject(jsonString)
        val riskScore = clampScore(j.optInt("riskScore", 0))
        val confidence = clampScore(j.optInt("confidence", 75))
        val verdictCode = j.optString("verdictCode", scoreToVerdictCode(riskScore)).uppercase()
        val threatVector = j.optString("threatVector", "UNKNOWN").uppercase()
        val headline = j.optString("headline", "Evaluación completada").trim()
        val detectedPhone = j.optString("detectedPhone", "").trim()
        val detectedDomain = j.optString("detectedDomain", "").trim().lowercase()

        val tactics = readStringList(j.optJSONArray("manipulationTactics"), maxItems = 6)
        val indicators = readStringList(j.optJSONArray("extractedIndicators"), maxItems = 8)

        val vectors = readVectorScores(j.optJSONArray("vectorScores"))
            .ifEmpty { defaultVerdictVectors(riskScore) }

        val actions = readActions(j.optJSONArray("recommendedActions"), prefix = channelSource)

        return AiDefenseVerdict(
            subjectLabel = subjectLabel,
            riskScore = riskScore,
            confidence = confidence,
            verdictCode = verdictCode,
            threatVector = threatVector,
            headline = headline,
            manipulationTactics = tactics,
            extractedIndicators = indicators,
            vectorScores = vectors,
            recommendedActions = actions,
            channelSource = channelSource,
            detectedPhone = detectedPhone,
            detectedDomain = detectedDomain,
            modelUsed = modelUsed
        )
    }

    fun parsePosture(jsonString: String, modelUsed: String = ""): AiDefensePosture {
        val j = JSONObject(jsonString)
        val postureScore = clampScore(j.optInt("postureScore", 50))
        val alertLevel = j.optString("alertLevel", "GUARDED").uppercase()
        val summary = j.optString("summary", "Postura defensiva evaluada.").trim()
        val rawAxes = readVectorScores(j.optJSONArray("radarAxes"))
        val radarAxes = if (rawAxes.size >= 3) {
            rawAxes.take(5)
        } else {
            listOf(
                AiVectorScore("phishing", "Phishing", 50),
                AiVectorScore("smishing", "Smishing", 45),
                AiVectorScore("vishing", "Vishing", 40),
                AiVectorScore("dns", "Red/DNS", 50),
                AiVectorScore("zeroday", "Zero-Day", 55)
            )
        }
        val playbooks = readActions(j.optJSONArray("playbooks"), prefix = "playbook")

        return AiDefensePosture(
            postureScore = postureScore,
            alertLevel = alertLevel,
            summary = summary,
            radarAxes = radarAxes,
            playbooks = playbooks,
            modelUsed = modelUsed
        )
    }

    fun parseCveTriage(
        jsonString: String,
        cveId: String,
        modelUsed: String = ""
    ): AiCveTriage {
        val j = JSONObject(jsonString)
        val exposureLevel = j.optString("exposureLevel", "MODERATE").uppercase()
        val urgencyScore = clampScore(j.optInt("urgencyScore", 50))
        val affectsMobileOrWeb = j.optBoolean("affectsMobileOrWeb", false)
        val headline = j.optString("headline", "Evaluación CVE completada").trim()
        val attackSurface = j.optString("attackSurface", "General").trim()
        val steps = readStringList(j.optJSONArray("mitigationSteps"), maxItems = 5)
        val actions = readActions(j.optJSONArray("recommendedActions"), prefix = cveId)

        return AiCveTriage(
            cveId = cveId,
            exposureLevel = exposureLevel,
            urgencyScore = urgencyScore,
            affectsMobileOrWeb = affectsMobileOrWeb,
            headline = headline,
            attackSurface = attackSurface,
            mitigationSteps = steps,
            recommendedActions = actions,
            modelUsed = modelUsed
        )
    }

    fun parseCompromiseAudit(jsonString: String, modelUsed: String = ""): AiCompromiseAudit {
        val j = JSONObject(jsonString)
        val score = clampScore(j.optInt("compromiseScore", 0))
        val level = j.optString("compromiseLevel", scoreToVerdictCode(score)).uppercase()
        val headline = j.optString("headline", "Auditoría de red completada").trim()
        val verdict = j.optString("networkVerdict", "Sin señales críticas de compromiso.").trim()

        val axes = readVectorScores(j.optJSONArray("exposureAxes")).ifEmpty {
            listOf(
                AiVectorScore("dns", "DNS", score),
                AiVectorScore("ports", "Puertos", (score * 0.7f).toInt()),
                AiVectorScore("proxy", "Proxy", (score * 0.6f).toInt()),
                AiVectorScore("tunnel", "Túnel/C2", (score * 0.8f).toInt()),
                AiVectorScore("comms", "Comms", (score * 0.7f).toInt())
            )
        }.take(5)

        val findingsArr = j.optJSONArray("findings")
        val findings = mutableListOf<AiCompromiseFinding>()
        if (findingsArr != null) {
            for (i in 0 until minOf(findingsArr.length(), 6)) {
                val obj = findingsArr.optJSONObject(i) ?: continue
                val title = obj.optString("title", "").trim()
                if (title.isBlank()) continue
                findings.add(
                    AiCompromiseFinding(
                        category = obj.optString("category", "RED").uppercase(),
                        severity = obj.optString("severity", "LOW").uppercase(),
                        title = title,
                        evidence = obj.optString("evidence", "").trim(),
                        mitigation = obj.optString("mitigation", "").trim()
                    )
                )
            }
        }
        val actions = readActions(j.optJSONArray("recommendedActions"), prefix = "audit")

        return AiCompromiseAudit(
            compromiseScore = score,
            compromiseLevel = level,
            headline = headline,
            networkVerdict = verdict,
            exposureAxes = axes,
            findings = findings,
            recommendedActions = actions,
            modelUsed = modelUsed
        )
    }

    /**
     * Pure JVM-testable settings mutation resolver for AI-proposed control actions.
     */
    fun applyActionToSettings(
        current: AutonomousSettings,
        action: AiDefenseAction
    ): AiActionApplicationResult {
        return when (action.type) {
            AiActionType.ADJUST_THRESHOLDS -> {
                val nextMin = clampAlertThreshold(action.minAlertScore ?: current.minAlertScore)
                val nextBlock = clampBlockThreshold(
                    action.autoBlockThreshold ?: current.autoBlockThreshold,
                    nextMin
                )
                val updated = current.copy(
                    minAlertScore = nextMin,
                    autoBlockThreshold = nextBlock
                )
                AiActionApplicationResult(
                    updatedSettings = updated,
                    statusTitle = "Umbrales ajustados por IA",
                    statusMessage = "Alerta ≥ $nextMin · Bloqueo ≥ $nextBlock",
                    updatedDnsThreshold = nextBlock
                )
            }
            AiActionType.TOGGLE_DNS_HEURISTICS -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current.copy(dnsHeuristicBlocking = enabled),
                    statusTitle = if (enabled) "Heurística DNS activada" else "Heurística DNS ajustada",
                    statusMessage = if (enabled) "Bloqueo predictivo de subdominios y TLDs activos" else "Modo conservador DNS aplicado"
                )
            }
            AiActionType.TOGGLE_QUAD9_DNS -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current.copy(useQuad9Dns = enabled),
                    statusTitle = if (enabled) "Quad9 DNS activado" else "DNS alterno aplicado",
                    statusMessage = if (enabled) "Filtrado global Quad9 Threat Intel habilitado" else "Resolución DNS estándar configurada"
                )
            }
            AiActionType.TOGGLE_BLOCK_FRAUD_CALLS -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current.copy(autoBlockFraudCalls = enabled),
                    statusTitle = if (enabled) "Bloqueo Vishing activado" else "Bloqueo Vishing ajustado",
                    statusMessage = "Control de llamadas fraudulentas actualizado"
                )
            }
            AiActionType.TOGGLE_SILENCE_UNVERIFIED -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current.copy(autoSilenceUnverifiedCalls = enabled),
                    statusTitle = if (enabled) "Silencio STIR/SHAKEN activo" else "Silencio STIR/SHAKEN desactivado",
                    statusMessage = if (enabled) "Llamadas sin autenticar se silenciarán" else "Todas las llamadas no reportadas sonarán"
                )
            }
            AiActionType.TOGGLE_STRIP_TRACKERS -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current.copy(stripUrlTrackers = enabled),
                    statusTitle = if (enabled) "Limpieza de rastreadores activa" else "Limpieza de rastreadores pausada",
                    statusMessage = "Escudo de clics reconfigurado"
                )
            }
            AiActionType.TOGGLE_AUTO_OPEN_SAFE_LINKS -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current.copy(autoOpenSafeLinks = enabled),
                    statusTitle = if (enabled) "Apertura rápida activa" else "Confirmación previa activa",
                    statusMessage = if (enabled) "Enlaces seguros se abrirán directo" else "Se mostrará verificación en cada enlace"
                )
            }
            AiActionType.TOGGLE_AUTO_SCAN_SMS -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current.copy(autoScanSms = enabled),
                    statusTitle = if (enabled) "Escudo SMS/Chat activo" else "Escudo SMS/Chat pausado",
                    statusMessage = "Escaneo local de mensajería actualizado"
                )
            }
            AiActionType.TOGGLE_AUTO_SCAN_EMAIL -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current.copy(autoScanEmail = enabled),
                    statusTitle = if (enabled) "Escudo Correo activo" else "Escudo Correo pausado",
                    statusMessage = "Escaneo local de correo actualizado"
                )
            }
            AiActionType.TOGGLE_PUBLIC_SPAM_FEEDS -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current.copy(enablePublicSpamPhoneFeeds = enabled),
                    statusTitle = if (enabled) "Listas spam públicas activas" else "Listas spam públicas desactivadas",
                    statusMessage = if (enabled) "FTC DNC y listas comunitarias habilitadas" else "Solo se usará el directorio comunitario",
                    triggerSyncPublicSpam = enabled && !current.enablePublicSpamPhoneFeeds
                )
            }
            AiActionType.TOGGLE_POST_CALL_REPORT -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current.copy(postCallReportNotification = enabled),
                    statusTitle = if (enabled) "Aviso post-llamada activo" else "Aviso post-llamada oculto",
                    statusMessage = "Preferencia de reporte rápido actualizada"
                )
            }
            AiActionType.TOGGLE_AUTO_START_BOOT -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current.copy(autoStartOnBoot = enabled),
                    statusTitle = if (enabled) "Inicio automático activo" else "Inicio automático pausado",
                    statusMessage = "Persistencia tras reinicio actualizada"
                )
            }
            AiActionType.TOGGLE_TLS_STRICT -> {
                val enabled = action.enableValue ?: true
                AiActionApplicationResult(
                    updatedSettings = current,
                    statusTitle = if (enabled) "TLS estricto activado" else "TLS relajado",
                    statusMessage = if (enabled) "Se rechazarán certificados autofirmados o caducados" else "Menor fricción ante certificados locales",
                    updatedTlsStrict = enabled
                )
            }
            AiActionType.ADD_DOMAIN_BLOCK -> {
                val clean = normalizeDomain(action.target)
                AiActionApplicationResult(
                    updatedSettings = current,
                    statusTitle = if (clean.isNotBlank()) "Dominio bloqueado" else "Sin dominio válido",
                    statusMessage = if (clean.isNotBlank()) "$clean añadido a bloqueo local" else "No se encontró un dominio para bloquear",
                    blockedDomain = clean.ifBlank { null }
                )
            }
            AiActionType.ADD_DOMAIN_TRUST -> {
                val clean = normalizeDomain(action.target)
                AiActionApplicationResult(
                    updatedSettings = current,
                    statusTitle = if (clean.isNotBlank()) "Dominio confiable" else "Sin dominio válido",
                    statusMessage = if (clean.isNotBlank()) "$clean añadido a la lista blanca" else "No se encontró un dominio válido",
                    trustedDomain = clean.ifBlank { null }
                )
            }
            AiActionType.ADD_PHONE_TRUST -> {
                val phone = action.target.trim()
                AiActionApplicationResult(
                    updatedSettings = current,
                    statusTitle = if (phone.isNotBlank()) "Número confiable" else "Sin número válido",
                    statusMessage = if (phone.isNotBlank()) "$phone excluido de alertas" else "No se encontró un número válido",
                    trustedPhone = phone.ifBlank { null }
                )
            }
            AiActionType.REPORT_FRAUD_DRAFT -> {
                val target = action.target.trim()
                val looksLikePhone = target.any { it.isDigit() } && !target.contains(".")
                AiActionApplicationResult(
                    updatedSettings = current,
                    statusTitle = "Borrador de reporte listo",
                    statusMessage = "Revisa y confirma el envío comunitario",
                    reportPhoneDraft = if (looksLikePhone) target else "",
                    reportDomainDraft = if (!looksLikePhone) normalizeDomain(target) else "",
                    reportReasonDraft = action.description.ifBlank { action.title }.take(300)
                )
            }
            AiActionType.SYNC_FEEDS -> {
                AiActionApplicationResult(
                    updatedSettings = current,
                    statusTitle = "Sincronización iniciada",
                    statusMessage = "Actualizando feeds públicos y CISA KEV",
                    triggerSyncFeeds = true
                )
            }
            AiActionType.NO_ACTION -> {
                AiActionApplicationResult(
                    updatedSettings = current,
                    statusTitle = "Sin cambios necesarios",
                    statusMessage = action.description.ifBlank { "Tu configuración actual ya protege este frente." }
                )
            }
        }
    }

    private fun readStringList(arr: JSONArray?, maxItems: Int): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until minOf(arr.length(), maxItems)) {
            val v = arr.optString(i).trim()
            if (v.isNotBlank()) out.add(v)
        }
        return out
    }

    private fun readVectorScores(arr: JSONArray?): List<AiVectorScore> {
        if (arr == null) return emptyList()
        val out = mutableListOf<AiVectorScore>()
        for (i in 0 until minOf(arr.length(), 6)) {
            val obj = arr.optJSONObject(i) ?: continue
            val label = obj.optString("label", "").trim()
            if (label.isBlank()) continue
            val key = obj.optString("key", label.lowercase()).trim()
            val score = clampScore(obj.optInt("score", 0))
            out.add(AiVectorScore(key = key, label = label, score = score))
        }
        return out
    }

    private fun readActions(arr: JSONArray?, prefix: String): List<AiDefenseAction> {
        if (arr == null) return emptyList()
        val out = mutableListOf<AiDefenseAction>()
        for (i in 0 until minOf(arr.length(), 5)) {
            val obj = arr.optJSONObject(i) ?: continue
            val type = AiActionType.fromWire(obj.optString("type", "NO_ACTION"))
            val title = obj.optString("title", type.labelFallback).trim().ifBlank { type.labelFallback }
            val description = obj.optString("description", "").trim()
            val impact = obj.optString("impactLabel", "MEDIO").uppercase()
            val target = obj.optString("target", "").trim()
            val minAlert = if (obj.has("minAlertScore") && !obj.isNull("minAlertScore")) {
                obj.optInt("minAlertScore")
            } else null
            val autoBlock = if (obj.has("autoBlockThreshold") && !obj.isNull("autoBlockThreshold")) {
                obj.optInt("autoBlockThreshold")
            } else null
            val enableVal = if (obj.has("enableValue") && !obj.isNull("enableValue")) {
                obj.optBoolean("enableValue")
            } else null
            out.add(
                AiDefenseAction(
                    id = "${prefix}_${i}_${type.name}",
                    type = type,
                    title = title,
                    description = description,
                    impactLabel = impact,
                    target = target,
                    minAlertScore = minAlert,
                    autoBlockThreshold = autoBlock,
                    enableValue = enableVal
                )
            )
        }
        return out
    }

    private fun defaultVerdictVectors(riskScore: Int): List<AiVectorScore> = listOf(
        AiVectorScore("urgency", "Urgencia", (riskScore * 0.85f).toInt().coerceIn(0, 100)),
        AiVectorScore("authority", "Autoridad", (riskScore * 0.75f).toInt().coerceIn(0, 100)),
        AiVectorScore("credentials", "Robo Datos", (riskScore * 0.90f).toInt().coerceIn(0, 100)),
        AiVectorScore("obfuscation", "Ofuscación", (riskScore * 0.65f).toInt().coerceIn(0, 100))
    )

    private fun scoreToVerdictCode(score: Int): String = when {
        score >= 80 -> "CRITICAL"
        score >= 60 -> "HIGH"
        score >= 35 -> "MEDIUM"
        score >= 15 -> "LOW"
        else -> "SAFE"
    }

    private fun normalizeDomain(raw: String): String {
        val cleaned = raw.trim().lowercase()
            .removePrefix("https://").removePrefix("http://").removePrefix("www.")
            .substringBefore("/").substringBefore("?").substringBefore("#").substringBefore(":").trimEnd('.')
        return if (cleaned.contains('.') && !cleaned.contains(' ')) cleaned else ""
    }
}
