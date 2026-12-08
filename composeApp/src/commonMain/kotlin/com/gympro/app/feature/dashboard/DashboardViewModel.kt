package com.gympro.app.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.remote.LiveMetricsSocketClient
import com.gympro.data.remote.SocketConnectionState
import com.gympro.data.repository.SessionManager
import com.gympro.data.repository.SessionState
import com.gympro.domain.dto.LiveMetricsSnapshotDto
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.repository.DashboardRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardUiState(
    val summary: OwnerDashboardDto? = null,
    val liveSnapshot: LiveMetricsSnapshotDto? = null,
    val recentLiveAlerts: List<String> = emptyList(),
    val lastLiveEventNote: String? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

class DashboardViewModel(
    private val dashboardRepository: DashboardRepository,
    private val liveMetricsSocketClient: LiveMetricsSocketClient,
    private val sessionManager: SessionManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    val connectionState: StateFlow<SocketConnectionState> = liveMetricsSocketClient.connectionState

    private var socketJob: Job? = null

    init {
        viewModelScope.launch {
            sessionManager.sessionState.collect { state ->
                if (state is SessionState.Unauthenticated) {
                    socketJob?.cancel()
                    socketJob = null
                    _uiState.value = DashboardUiState()
                }
            }
        }
    }

    fun startObserving() {
        if (!sessionManager.hasValidSession()) return
        loadSummary()
        if (socketJob?.isActive == true) return
        socketJob = viewModelScope.launch {
            dashboardRepository.observeLiveEvents().collect { event ->
                when (event.type) {
                    "LIVE_METRICS_SNAPSHOT" -> {
                        val snap = liveMetricsSocketClient.decodeSnapshot(event.payloadJson)
                        if (snap != null) {
                            _uiState.update { state ->
                                state.copy(
                                    liveSnapshot = snap,
                                    summary = state.summary?.copy(snapshot = snap),
                                )
                            }
                        }
                    }
                    "ALERT_RAISED" -> {
                        val alertMsg = liveMetricsSocketClient.extractAlertMessage(event.payloadJson)
                        _uiState.update { state ->
                            val updatedAlerts = if (alertMsg != null) {
                                (listOf(alertMsg) + state.recentLiveAlerts).distinct().take(10)
                            } else {
                                state.recentLiveAlerts
                            }
                            state.copy(
                                recentLiveAlerts = updatedAlerts,
                                lastLiveEventNote = alertMsg ?: "هشدار جدید ثبت شد",
                            )
                        }
                        refreshSummarySilently()
                    }
                    else -> {
                        _uiState.update { it.copy(lastLiveEventNote = eventTypeLabelFa(event.type)) }
                        refreshSummarySilently()
                    }
                }
            }
        }
    }

    fun loadSummary() {
        if (!sessionManager.hasValidSession()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            dashboardRepository.getSummary().fold(
                onSuccess = { dto ->
                    _uiState.update {
                        it.copy(
                            summary = dto,
                            liveSnapshot = dto.snapshot,
                            isLoading = false,
                            errorMessage = null,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.toUserMessageFa(),
                        )
                    }
                },
            )
        }
    }

    private fun refreshSummarySilently() {
        if (!sessionManager.hasValidSession()) return
        viewModelScope.launch {
            dashboardRepository.getSummary().onSuccess { dto ->
                _uiState.update {
                    it.copy(
                        summary = dto,
                        liveSnapshot = dto.snapshot,
                    )
                }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun eventTypeLabelFa(type: String): String = when (type) {
        "CHECKIN_UPDATED" -> "به‌روزرسانی تردد و کمد"
        "INVOICE_CREATED" -> "ثبت فاکتور جدید"
        "INVOICE_VOIDED" -> "ابطال فاکتور"
        "SHIFT_EVENT" -> "تغییر وضعیت شیفت"
        else -> "رویداد زنده دریافت شد"
    }
}
