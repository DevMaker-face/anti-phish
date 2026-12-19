package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AttestationLevel
import com.example.data.model.FraudChannelType
import com.example.data.model.FraudNumberReport
import com.example.data.model.FraudThreatVector
import com.example.data.model.ScamCategory
import com.example.data.model.StirShakenStatus
import com.example.data.model.UserActionTaken
import com.example.data.repository.FraudNumbersRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface FraudDirectoryUiState {
    data object Loading : FraudDirectoryUiState
    data class Success(val reports: List<FraudNumberReport>) : FraudDirectoryUiState
    data class Error(val message: String) : FraudDirectoryUiState
}

class FraudNumbersViewModel(
    private val repository: FraudNumbersRepository,
    val currentUserId: String
) : ViewModel() {

    val reportsState: StateFlow<FraudDirectoryUiState> = repository.observeCommunityReports()
        .map<List<FraudNumberReport>, FraudDirectoryUiState> { FraudDirectoryUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(FraudDirectoryUiState.Error(rootError.message ?: "No se pudo cargar el directorio comunitario."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = FraudDirectoryUiState.Loading
        )

    val confirmedIds: StateFlow<Set<String>> = repository.observeMyConfirmationIds()
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(emptySet())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptySet()
        )

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    private val _feedback = MutableStateFlow<ToastMessage?>(null)
    val feedback: StateFlow<ToastMessage?> = _feedback.asStateFlow()

    fun clearFeedback() {
        _feedback.value = null
    }

    fun submitReport(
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
        messageBodyHash: String?,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            _isSubmitting.value = true
            val result = repository.submitReport(
                rawPhone = rawPhone,
                countryCode = countryCode,
                channelType = channelType,
                threatVector = threatVector,
                scamCategory = scamCategory,
                stirShakenStatus = stirShakenStatus,
                attestationLevel = attestationLevel,
                reason = reason,
                userActionTaken = userActionTaken,
                landingUrlDomain = landingUrlDomain,
                messageBodyHash = messageBodyHash
            )
            _isSubmitting.value = false
            result.fold(
                onSuccess = {
                    _feedback.value = ToastMessage(
                        title = "Número reportado",
                        message = "Compartido en el directorio comunitario",
                        type = "success"
                    )
                    onDone()
                },
                onFailure = { err ->
                    _feedback.value = ToastMessage(
                        title = "No se pudo guardar",
                        message = err.message ?: "Verifica el formato E.164 y los campos",
                        type = "error"
                    )
                }
            )
        }
    }

    fun updateReport(
        reportId: String,
        channelType: FraudChannelType,
        threatVector: FraudThreatVector,
        scamCategory: ScamCategory,
        stirShakenStatus: StirShakenStatus,
        attestationLevel: AttestationLevel,
        reason: String,
        userActionTaken: UserActionTaken,
        landingUrlDomain: String?,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            _isSubmitting.value = true
            val result = repository.updateReport(
                reportId = reportId,
                channelType = channelType,
                threatVector = threatVector,
                scamCategory = scamCategory,
                stirShakenStatus = stirShakenStatus,
                attestationLevel = attestationLevel,
                reason = reason,
                userActionTaken = userActionTaken,
                landingUrlDomain = landingUrlDomain
            )
            _isSubmitting.value = false
            result.fold(
                onSuccess = {
                    _feedback.value = ToastMessage(
                        title = "Reporte actualizado",
                        message = "Cambios sincronizados",
                        type = "success"
                    )
                    onDone()
                },
                onFailure = { err ->
                    _feedback.value = ToastMessage(
                        title = "Error al actualizar",
                        message = err.message ?: "Intenta nuevamente",
                        type = "error"
                    )
                }
            )
        }
    }

    fun confirmReport(report: FraudNumberReport) {
        viewModelScope.launch {
            val result = repository.confirmReport(report)
            result.fold(
                onSuccess = {
                    _feedback.value = ToastMessage(
                        title = "Confirmado (+1)",
                        message = "Gracias por validar ${report.phoneNumber}",
                        type = "success"
                    )
                },
                onFailure = { err ->
                    _feedback.value = ToastMessage(
                        title = "No se pudo confirmar",
                        message = err.message ?: "Error al confirmar",
                        type = "warning"
                    )
                }
            )
        }
    }

    fun deleteReport(reportId: String) {
        viewModelScope.launch {
            val result = repository.deleteReport(reportId)
            result.fold(
                onSuccess = {
                    _feedback.value = ToastMessage(
                        title = "Reporte eliminado",
                        message = "Se retiró del directorio",
                        type = "info"
                    )
                },
                onFailure = { err ->
                    _feedback.value = ToastMessage(
                        title = "No se pudo eliminar",
                        message = err.message ?: "Solo puedes borrar tus propios reportes",
                        type = "error"
                    )
                }
            )
        }
    }
}
