package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.engine.SmishingAnalyzer
import com.example.data.model.AttestationLevel
import com.example.data.model.FraudChannelType
import com.example.data.model.FraudNumberReport
import com.example.data.model.FraudThreatVector
import com.example.data.model.ScamCategory
import com.example.data.model.StirShakenStatus
import com.example.data.model.UserActionTaken
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FraudNumbersRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Debes iniciar sesión con Google para acceder al directorio compartido.")
        }
        return uid
    }

    fun observeCommunityReports(): Flow<List<FraudNumberReport>> = flow {
        val uid = requireUserId()
        val path = "fraudNumbers"
        emitAll(
            db.collection(path)
                .whereEqualTo("visibility", "COMMUNITY")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FraudNumberReport::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<FraudNumberReport> { it.reportCount }
                            .thenByDescending { it.updatedAt?.seconds ?: 0L }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeMyConfirmationIds(): Flow<Set<String>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/confirmations"
        emitAll(
            db.collection("users").document(uid).collection("confirmations")
                .snapshots()
                .map { snapshot -> snapshot.documents.map { it.id }.toSet() }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun submitReport(
        rawPhone: String,
        countryCode: String?,
        channelType: FraudChannelType,
        threatVector: FraudThreatVector,
        scamCategory: ScamCategory,
        stirShakenStatus: StirShakenStatus,
        attestationLevel: AttestationLevel,
        reason: String,
        userActionTaken: UserActionTaken,
        landingUrlDomain: String?,
        messageBodyHash: String?
    ): Result<Unit> {
        var docPath = "fraudNumbers"
        return try {
            val uid = requireUserId()
            val normalizedPhone = SmishingAnalyzer.normalizeToE164(rawPhone)
            require(SmishingAnalyzer.isValidE164(normalizedPhone)) {
                "El número debe estar en formato internacional E.164 (ej. +34912345678)."
            }
            val cleanReason = reason.trim()
            require(cleanReason.length in 5..600) {
                "El motivo debe tener entre 5 y 600 caracteres."
            }
            val cleanCountry = countryCode?.trim()?.uppercase()?.takeIf { it.matches(Regex("^[A-Z]{2}$")) }
            val cleanDomain = landingUrlDomain?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it.length <= 253 }
            val cleanHash = messageBodyHash?.trim()?.lowercase()
                ?.takeIf { it.matches(Regex("^[a-f0-9]{64}$")) }

            val docRef = db.collection("fraudNumbers").document()
            docPath = docRef.path

            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "visibility" to "COMMUNITY",
                "phoneNumber" to normalizedPhone,
                "countryCode" to cleanCountry,
                "channelType" to channelType.name,
                "threatVector" to threatVector.name,
                "scamCategory" to scamCategory.name,
                "stirShakenStatus" to stirShakenStatus.name,
                "attestationLevel" to attestationLevel.name,
                "reason" to cleanReason,
                "userActionTaken" to userActionTaken.name,
                "landingUrlDomain" to cleanDomain,
                "messageBodyHash" to cleanHash,
                "reportCount" to 1L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateReport(
        reportId: String,
        channelType: FraudChannelType,
        threatVector: FraudThreatVector,
        scamCategory: ScamCategory,
        stirShakenStatus: StirShakenStatus,
        attestationLevel: AttestationLevel,
        reason: String,
        userActionTaken: UserActionTaken,
        landingUrlDomain: String?
    ): Result<Unit> {
        var docPath = "fraudNumbers/$reportId"
        return try {
            requireUserId()
            require(reportId.isNotBlank()) { "ID de reporte inválido." }
            val cleanReason = reason.trim()
            require(cleanReason.length in 5..600) {
                "El motivo debe tener entre 5 y 600 caracteres."
            }
            val cleanDomain = landingUrlDomain?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it.length <= 253 }
            val docRef = db.collection("fraudNumbers").document(reportId)
            docPath = docRef.path

            val updates = mapOf<String, Any?>(
                "channelType" to channelType.name,
                "threatVector" to threatVector.name,
                "scamCategory" to scamCategory.name,
                "stirShakenStatus" to stirShakenStatus.name,
                "attestationLevel" to attestationLevel.name,
                "reason" to cleanReason,
                "userActionTaken" to userActionTaken.name,
                "landingUrlDomain" to (cleanDomain ?: FieldValue.delete()),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun confirmReport(report: FraudNumberReport): Result<Unit> {
        var docPath = "fraudNumbers/${report.id}"
        return try {
            val uid = requireUserId()
            require(report.id.isNotBlank()) { "ID de reporte inválido." }
            require(report.userId != uid) { "No puedes confirmar tu propio reporte." }

            val reportRef = db.collection("fraudNumbers").document(report.id)
            val confirmRef = db.collection("users").document(uid).collection("confirmations").document(report.id)
            docPath = reportRef.path

            val batch = db.batch()
            batch.set(
                confirmRef,
                mapOf(
                    "reportId" to report.id,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                reportRef,
                mapOf(
                    "reportCount" to report.reportCount + 1L,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteReport(reportId: String): Result<Unit> {
        var docPath = "fraudNumbers/$reportId"
        return try {
            requireUserId()
            require(reportId.isNotBlank()) { "ID de reporte inválido." }
            val docRef = db.collection("fraudNumbers").document(reportId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
