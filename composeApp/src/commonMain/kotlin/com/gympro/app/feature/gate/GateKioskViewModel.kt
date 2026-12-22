package com.gympro.app.feature.gate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.domain.dto.AccessAction
import com.gympro.domain.dto.AccessMethod
import com.gympro.domain.dto.AccessScanRequest
import com.gympro.domain.dto.AccessScanResultDto
import com.gympro.domain.repository.GateAndLockerRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GateKioskUiState(
    val method: AccessMethod = AccessMethod.MANUAL,
    val action: AccessAction = AccessAction.CHECK_IN,
    val input: String = "",
    val inputError: String? = blankInputMessageFa(AccessMethod.MANUAL),
    val isScanning: Boolean = false,
    val result: AccessScanResultDto? = null,
    val errorMessage: String? = null,
    val history: List<AccessScanResultDto> = emptyList(),
)

private fun blankInputMessageFa(method: AccessMethod): String = when (method) {
    AccessMethod.QR -> "داده QR را وارد کنید."
    AccessMethod.FACE, AccessMethod.FINGERPRINT -> "شناسه عضو را وارد کنید."
    AccessMethod.MANUAL -> "شناسه عضو را وارد کنید."
}

class GateKioskViewModel(
    private val gateAndLockerRepository: GateAndLockerRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(GateKioskUiState())
    val uiState: StateFlow<GateKioskUiState> = _uiState.asStateFlow()

    fun onMethodChange(method: AccessMethod) {
        if (_uiState.value.isScanning) return
        _uiState.update {
            it.copy(
                method = method,
                inputError = if (it.input.isBlank()) blankInputMessageFa(method) else null,
            )
        }
    }

    fun onActionChange(action: AccessAction) {
        if (_uiState.value.isScanning) return
        if (action == AccessAction.DENIED) return
        _uiState.update { it.copy(action = action) }
    }

    fun onInputChange(value: String) {
        _uiState.update {
            it.copy(
                input = value,
                inputError = if (value.isBlank()) blankInputMessageFa(it.method) else null,
            )
        }
    }

    fun clearResult() {
        _uiState.update { it.copy(result = null, errorMessage = null) }
    }

    fun clearHistory() {
        _uiState.update { it.copy(history = emptyList()) }
    }

    fun submitScan() {
        val state = _uiState.value
        if (state.isScanning) return
        val trimmed = state.input.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(inputError = blankInputMessageFa(state.method)) }
            return
        }

        val request = when (state.method) {
            AccessMethod.MANUAL -> AccessScanRequest(
                action = state.action,
                method = AccessMethod.MANUAL,
                memberId = trimmed,
            )
            AccessMethod.QR -> AccessScanRequest(
                action = state.action,
                method = AccessMethod.QR,
                qrPayload = trimmed,
            )
            AccessMethod.FACE, AccessMethod.FINGERPRINT -> AccessScanRequest(
                action = state.action,
                method = state.method,
                memberId = trimmed,
            )
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, errorMessage = null, result = null) }
            gateAndLockerRepository.scanAccess(request).fold(
                onSuccess = { result ->
                    _uiState.update { current ->
                        current.copy(
                            isScanning = false,
                            result = result,
                            input = "",
                            inputError = null,
                            history = (listOf(result) + current.history).take(10),
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isScanning = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }
}
