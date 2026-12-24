package com.example

import com.example.data.ai.AiActionType
import com.example.data.ai.AiDefenseAction
import com.example.data.ai.AiThreatJsonParser
import com.example.data.autonomous.AutonomousSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiThreatDefenseParserTest {

    @Test
    fun parseVerdict_parsesStructuredFieldsAndClampsScores() {
        val json = """
            {
              "riskScore": 120,
              "confidence": 92,
              "verdictCode": "CRITICAL",
              "threatVector": "SMISHING",
              "headline": "Suplantación bancaria con robo de clave OTP",
              "manipulationTactics": ["Urgencia artificial", "Autoridad bancaria"],
              "extractedIndicators": ["https://banco-alerta.top/login", "+56912345678"],
              "detectedPhone": "+56912345678",
              "detectedDomain": "banco-alerta.top",
              "vectorScores": [
                {"key": "urgency", "label": "Urgencia", "score": 95},
                {"key": "authority", "label": "Autoridad", "score": 88},
                {"key": "credentials", "label": "Robo Datos", "score": 99},
                {"key": "obfuscation", "label": "Ofuscación", "score": 70}
              ],
              "recommendedActions": [
                {
                  "type": "ADD_DOMAIN_BLOCK",
                  "title": "Bloquear banco-alerta.top",
                  "description": "Bloquea el dominio phishing en DNS y clics",
                  "impactLabel": "ALTO",
                  "target": "banco-alerta.top"
                },
                {
                  "type": "ADJUST_THRESHOLDS",
                  "title": "Endurecer alertas",
                  "description": "Baja alerta a 40 y bloqueo a 65",
                  "impactLabel": "MEDIO",
                  "minAlertScore": 40,
                  "autoBlockThreshold": 65
                }
              ]
            }
        """.trimIndent()

        val verdict = AiThreatJsonParser.parseVerdict(json, "SMS", "sms", "gemini-4-hydrogen")

        assertEquals(100, verdict.riskScore)
        assertEquals(92, verdict.confidence)
        assertEquals("SMISHING", verdict.threatVector)
        assertEquals("banco-alerta.top", verdict.detectedDomain)
        assertEquals("+56912345678", verdict.detectedPhone)
        assertEquals(2, verdict.manipulationTactics.size)
        assertEquals(4, verdict.vectorScores.size)
        assertEquals(2, verdict.recommendedActions.size)
        assertEquals(AiActionType.ADD_DOMAIN_BLOCK, verdict.recommendedActions[0].type)
        assertEquals(40, verdict.recommendedActions[1].minAlertScore)
    }

    @Test
    fun parsePosture_parsesRadarAxesAndPlaybooks() {
        val json = """
            {
              "postureScore": 78,
              "alertLevel": "GUARDED",
              "summary": "Buena base, refuerza heurística DNS y vishing.",
              "radarAxes": [
                {"key": "phishing", "label": "Phishing", "score": 45},
                {"key": "smishing", "label": "Smishing", "score": 60},
                {"key": "vishing", "label": "Vishing", "score": 72},
                {"key": "dns", "label": "Red/DNS", "score": 30},
                {"key": "zeroday", "label": "Zero-Day", "score": 55}
              ],
              "playbooks": [
                {
                  "type": "TOGGLE_SILENCE_UNVERIFIED",
                  "title": "Silenciar no verificadas",
                  "description": "Silencia llamadas sin firma STIR/SHAKEN",
                  "impactLabel": "ALTO",
                  "enableValue": true
                }
              ]
            }
        """.trimIndent()

        val posture = AiThreatJsonParser.parsePosture(json, "gemini-4-hydrogen")
        assertEquals(78, posture.postureScore)
        assertEquals("GUARDED", posture.alertLevel)
        assertEquals(5, posture.radarAxes.size)
        assertEquals(1, posture.playbooks.size)
        assertEquals(AiActionType.TOGGLE_SILENCE_UNVERIFIED, posture.playbooks[0].type)
    }

    @Test
    fun applyActionToSettings_clampsThresholdsSafely() {
        val current = AutonomousSettings(minAlertScore = 50, autoBlockThreshold = 75)
        val extremeAction = AiDefenseAction(
            id = "a1",
            type = AiActionType.ADJUST_THRESHOLDS,
            title = "Ajustar",
            description = "Prueba límites",
            impactLabel = "ALTO",
            minAlertScore = 10,
            autoBlockThreshold = 20
        )
        val result = AiThreatJsonParser.applyActionToSettings(current, extremeAction)
        assertEquals(25, result.updatedSettings.minAlertScore)
        assertEquals(45, result.updatedSettings.autoBlockThreshold)
    }

    @Test
    fun applyActionToSettings_normalizesBlockedDomainAndFlagsSync() {
        val current = AutonomousSettings()
        val blockRes = AiThreatJsonParser.applyActionToSettings(
            current,
            AiDefenseAction(
                id = "b1",
                type = AiActionType.ADD_DOMAIN_BLOCK,
                title = "Bloquear",
                description = "Phishing",
                impactLabel = "ALTO",
                target = "https://www.Evil-Site.TOP/login?foo=bar"
            )
        )
        assertEquals("evil-site.top", blockRes.blockedDomain)
        assertFalse(blockRes.triggerSyncFeeds)

        val syncRes = AiThreatJsonParser.applyActionToSettings(
            current,
            AiDefenseAction(
                id = "s1",
                type = AiActionType.SYNC_FEEDS,
                title = "Sync",
                description = "Actualizar feeds",
                impactLabel = "MEDIO"
            )
        )
        assertTrue(syncRes.triggerSyncFeeds)
    }

    @Test
    fun parseCveTriage_readsMitigationStepsAndActions() {
        val json = """
            {
              "exposureLevel": "HIGH",
              "urgencyScore": 84,
              "affectsMobileOrWeb": true,
              "headline": "Afecta motores de navegador móvil sin parche",
              "attackSurface": "Navegador Android",
              "mitigationSteps": ["Actualizar Chrome", "Activar DNS Quad9", "Evitar enlaces acortados"],
              "recommendedActions": [
                {
                  "type": "TOGGLE_QUAD9_DNS",
                  "title": "Activar Quad9",
                  "description": "Protege resolución DNS",
                  "impactLabel": "ALTO",
                  "enableValue": true
                }
              ]
            }
        """.trimIndent()
        val triage = AiThreatJsonParser.parseCveTriage(json, "CVE-2026-1234", "gemini-4-hydrogen")
        assertEquals("CVE-2026-1234", triage.cveId)
        assertEquals(84, triage.urgencyScore)
        assertTrue(triage.affectsMobileOrWeb)
        assertEquals(3, triage.mitigationSteps.size)
        assertEquals(1, triage.recommendedActions.size)
    }

    @Test
    fun applyActionToSettings_handlesAllNewAiControlActions() {
        val initial = AutonomousSettings(
            minAlertScore = 50,
            autoBlockThreshold = 75,
            autoOpenSafeLinks = false,
            autoScanSms = false,
            autoScanEmail = false,
            enablePublicSpamPhoneFeeds = false,
            postCallReportNotification = false,
            autoStartOnBoot = false
        )

        val thresholdRes = AiThreatJsonParser.applyActionToSettings(
            initial,
            AiDefenseAction(
                id = "t1",
                type = AiActionType.ADJUST_THRESHOLDS,
                title = "Ajustar umbrales",
                description = "Más estricto",
                impactLabel = "ALTO",
                minAlertScore = 35,
                autoBlockThreshold = 60
            )
        )
        assertEquals(35, thresholdRes.updatedSettings.minAlertScore)
        assertEquals(60, thresholdRes.updatedSettings.autoBlockThreshold)
        assertEquals(60, thresholdRes.updatedDnsThreshold)

        val tlsRes = AiThreatJsonParser.applyActionToSettings(
            initial,
            AiDefenseAction(
                id = "tls1",
                type = AiActionType.TOGGLE_TLS_STRICT,
                title = "TLS estricto",
                description = "Valida certificados",
                impactLabel = "ALTO",
                enableValue = true
            )
        )
        assertEquals(true, tlsRes.updatedTlsStrict)

        val spamEnableRes = AiThreatJsonParser.applyActionToSettings(
            initial,
            AiDefenseAction(
                id = "sp1",
                type = AiActionType.TOGGLE_PUBLIC_SPAM_FEEDS,
                title = "Feeds de spam",
                description = "Activa listas públicas",
                impactLabel = "ALTO",
                enableValue = true
            )
        )
        assertTrue(spamEnableRes.updatedSettings.enablePublicSpamPhoneFeeds)
        assertTrue(spamEnableRes.triggerSyncPublicSpam)

        val spamAlreadyOnRes = AiThreatJsonParser.applyActionToSettings(
            spamEnableRes.updatedSettings,
            AiDefenseAction(
                id = "sp2",
                type = AiActionType.TOGGLE_PUBLIC_SPAM_FEEDS,
                title = "Feeds de spam",
                description = "Mantiene listas públicas",
                impactLabel = "BAJO",
                enableValue = true
            )
        )
        assertFalse(spamAlreadyOnRes.triggerSyncPublicSpam)

        val safeLinksRes = AiThreatJsonParser.applyActionToSettings(
            initial,
            AiDefenseAction("l1", AiActionType.TOGGLE_AUTO_OPEN_SAFE_LINKS, "Auto", "Desc", "BAJO", enableValue = true)
        )
        assertTrue(safeLinksRes.updatedSettings.autoOpenSafeLinks)

        val smsRes = AiThreatJsonParser.applyActionToSettings(
            initial,
            AiDefenseAction("sm1", AiActionType.TOGGLE_AUTO_SCAN_SMS, "SMS", "Desc", "MEDIO", enableValue = true)
        )
        assertTrue(smsRes.updatedSettings.autoScanSms)

        val emailRes = AiThreatJsonParser.applyActionToSettings(
            initial,
            AiDefenseAction("em1", AiActionType.TOGGLE_AUTO_SCAN_EMAIL, "Email", "Desc", "MEDIO", enableValue = true)
        )
        assertTrue(emailRes.updatedSettings.autoScanEmail)

        val postCallRes = AiThreatJsonParser.applyActionToSettings(
            initial,
            AiDefenseAction("pc1", AiActionType.TOGGLE_POST_CALL_REPORT, "Post-call", "Desc", "BAJO", enableValue = true)
        )
        assertTrue(postCallRes.updatedSettings.postCallReportNotification)

        val bootRes = AiThreatJsonParser.applyActionToSettings(
            initial,
            AiDefenseAction("bt1", AiActionType.TOGGLE_AUTO_START_BOOT, "Boot", "Desc", "MEDIO", enableValue = true)
        )
        assertTrue(bootRes.updatedSettings.autoStartOnBoot)
    }
}

