package com.example.data.autonomous

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import com.example.data.engine.SmishingAnalyzer
import com.example.data.model.ThreatEvent
import java.util.UUID

/**
 * Autonomous, Play-compliant incoming call screening service using ROLE_CALL_SCREENING
 * (no READ_CALL_LOG required). Checks Android's native STIR/SHAKEN attestation and the
 * local synced community fraud directory before the phone even rings.
 */
class MiniSwgCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val responseBuilder = CallResponse.Builder()
        try {
            val isIncoming = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                callDetails.callDirection == Call.Details.DIRECTION_INCOMING
            } else {
                true
            }
            if (!isIncoming) {
                respondToCall(callDetails, responseBuilder.build())
                return
            }

            val rawNumber = callDetails.handle?.schemeSpecificPart.orEmpty().trim()
            if (rawNumber.isBlank()) {
                respondToCall(callDetails, responseBuilder.build())
                return
            }

            val settings = AutonomousThreatCache.loadSettings(this)
            val e164 = SmishingAnalyzer.normalizeToE164(rawNumber)
            val stirFailed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                callDetails.callerNumberVerificationStatus == android.telecom.Connection.VERIFICATION_STATUS_FAILED
            } else {
                false
            }
            val stirLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                when (callDetails.callerNumberVerificationStatus) {
                    android.telecom.Connection.VERIFICATION_STATUS_PASSED -> "STIR/SHAKEN verificada"
                    android.telecom.Connection.VERIFICATION_STATUS_FAILED -> "STIR/SHAKEN FALLIDA"
                    else -> "STIR/SHAKEN no disponible"
                }
            } else {
                "STIR/SHAKEN no disponible"
            }

            val stirEnumName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                when (callDetails.callerNumberVerificationStatus) {
                    android.telecom.Connection.VERIFICATION_STATUS_PASSED -> "AUTHENTICATED"
                    android.telecom.Connection.VERIFICATION_STATUS_FAILED -> "NOT_AUTHENTICATED"
                    else -> "UNSUPPORTED"
                }
            } else {
                "UNSUPPORTED"
            }

            val fraudMatch = AutonomousThreatCache.findFraudNumber(this, e164)
            var outcome = "allowed"
            when {
                fraudMatch != null && settings.autoBlockFraudCalls -> {
                    outcome = "blocked"
                    responseBuilder
                        .setDisallowCall(true)
                        .setRejectCall(true)
                        .setSkipCallLog(false)
                        .setSkipNotification(false)

                    val reason = "${fraudMatch.categoryLabel} · ${fraudMatch.reportCount} rep. ($stirLabel)"
                    AutonomousThreatCache.enqueueEvent(
                        this,
                        ThreatEvent(
                            id = UUID.randomUUID().toString(),
                            timestampMillis = System.currentTimeMillis(),
                            target = fraudMatch.phoneNumber,
                            threatType = "vishing_auto_block",
                            severity = "critical",
                            action = "blocked",
                            score = 95.0,
                            source = "Escudo Llamadas",
                            reason = reason
                        )
                    )
                    ThreatNotificationHelper.notifyThreat(
                        context = this,
                        title = "Llamada fraudulenta bloqueada",
                        body = "Número ${fraudMatch.phoneNumber} rechazado automáticamente. $reason",
                        uniqueKey = fraudMatch.phoneNumber.hashCode()
                    )
                }

                fraudMatch != null -> {
                    outcome = "warned"
                    val reason = "${fraudMatch.categoryLabel} · ${fraudMatch.reportCount} rep. ($stirLabel)"
                    AutonomousThreatCache.enqueueEvent(
                        this,
                        ThreatEvent(
                            id = UUID.randomUUID().toString(),
                            timestampMillis = System.currentTimeMillis(),
                            target = fraudMatch.phoneNumber,
                            threatType = "vishing_warning",
                            severity = "high",
                            action = "warned",
                            score = 80.0,
                            source = "Escudo Llamadas",
                            reason = reason
                        )
                    )
                    ThreatNotificationHelper.notifyThreat(
                        context = this,
                        title = "Posible llamada de fraude",
                        body = "Precaución con ${fraudMatch.phoneNumber}. $reason",
                        uniqueKey = fraudMatch.phoneNumber.hashCode()
                    )
                }

                stirFailed && settings.autoSilenceUnverifiedCalls -> {
                    outcome = "silenced"
                    responseBuilder.setSilenceCall(true)
                    AutonomousThreatCache.enqueueEvent(
                        this,
                        ThreatEvent(
                            id = UUID.randomUUID().toString(),
                            timestampMillis = System.currentTimeMillis(),
                            target = e164,
                            threatType = "stir_shaken_failed",
                            severity = "high",
                            action = "warned",
                            score = 72.0,
                            source = "Escudo Llamadas",
                            reason = "Posible Caller ID suplantado ($stirLabel)"
                        )
                    )
                    ThreatNotificationHelper.notifyThreat(
                        context = this,
                        title = "Llamada silenciada (STIR/SHAKEN)",
                        body = "El número $e164 falló la verificación criptográfica del operador.",
                        uniqueKey = e164.hashCode()
                    )
                }

                settings.postCallReportNotification -> {
                    ThreatNotificationHelper.notifyQuickReportCall(
                        context = this,
                        phoneE164 = e164,
                        stirStatus = stirEnumName
                    )
                }
            }

            // Store screened call locally (no READ_CALL_LOG needed) so user can report in 1 tap from Números tab
            AutonomousThreatCache.recordRecentScreenedCall(
                this,
                RecentScreenedCall(
                    phoneNumber = e164,
                    timestampMillis = System.currentTimeMillis(),
                    stirStatus = stirEnumName,
                    outcome = outcome
                )
            )
        } catch (_: Exception) {
            // Never stall an incoming call if lookup throws.
        } finally {
            respondToCall(callDetails, responseBuilder.build())
        }
    }
}
