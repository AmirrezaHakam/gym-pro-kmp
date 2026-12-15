package com.gympro.app.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.remote.LiveMetricsSocketClient
import com.gympro.data.remote.SocketConnectionState
import com.gympro.data.repository.SessionManager
import com.gympro.data.repository.SessionState
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.domain.dto.AtRiskMemberDto
import com.gympro.domain.dto.LiveMetricsSnapshotDto
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.dto.SendReminderRequest
import com.gympro.domain.model.SmsTemplateType
import com.gympro.domain.repository.DashboardRepository
import com.gympro.domain.repository.RetentionSmsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardUiState(
    val summary: OwnerDashboardDto? = null,
    val liveSnapshot: LiveMetricsSnapshotDto? = null,
    val recentLiveAlerts: List<String> = emptyList(),
    val lastLiveEventNote: String? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val sendingReminderMemberIds: Set<String> = emptySet(),
    val reminderFeedbackMessage: String? = null,
)

class DashboardViewModel(
    private val dashboardRepository: DashboardRepository,
    private val liveMetricsSocketClient: LiveMetricsSocketClient,
    private val sessionManager: SessionManager,
    private val retentionSmsRepository: RetentionSmsRepository? = null,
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

    fun sendChurnReminder(member: AtRiskMemberDto) {
        val repo = retentionSmsRepository ?: return
        if (member.memberId in _uiState.value.sendingReminderMemberIds) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    sendingReminderMemberIds = it.sendingReminderMemberIds + member.memberId,
                    errorMessage = null,
                    reminderFeedbackMessage = null,
                )
            }
            repo.sendReminder(
                request = SendReminderRequest(
                    memberId = member.memberId,
                    templateType = SmsTemplateType.EXPIRY_REMINDER,
                ),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { smsLog ->
                    _uiState.update { state ->
                        val updatedAtRisk = state.summary?.atRiskMembers?.map { item ->
                            if (item.memberId == member.memberId) {
                                item.copy(lastReminderSentAtMs = smsLog.createdAtMs)
                            } else {
                                item
                            }
                        }
                        state.copy(
                            sendingReminderMemberIds = state.sendingReminderMemberIds - member.memberId,
                            summary = if (updatedAtRisk != null) {
                                state.summary.copy(atRiskMembers = updatedAtRisk)
                            } else {
                                state.summary
                            },
                            reminderFeedbackMessage = "پیام یادآوری برای ${member.memberName} ثبت شد.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            sendingReminderMemberIds = it.sendingReminderMemberIds - member.memberId,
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
        _uiState.update { it.copy(errorMessage = null, reminderFeedbackMessage = null) }
    }

    private fun eventTypeLabelFa(type: String): String = when (type) {
        "CHECKIN_UPDATED" -> "به‌روزرسانی تردد و کمد"
        "INVOICE_CREATED" -> "ثبت فاکتور جدید"
        "INVOICE_VOIDED" -> "ابطال فاکتور"
        "SHIFT_EVENT" -> "تغییر وضعیت شیفت"
        else -> "رویداد زنده دریافت شد"
    }
}
