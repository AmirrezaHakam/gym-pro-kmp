package com.gympro.app.feature.checkin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.ui.components.MemberPhotoStore
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.model.Locker
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.repository.CheckInRepository
import com.gympro.domain.repository.MemberRepository
import com.gympro.domain.validation.IranianInputValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CheckInUiState(
    val searchQuery: String = "",
    val searchResults: List<MemberSummaryDto> = emptyList(),
    val selectedMemberDetail: MemberDetailDto? = null,
    val activeCheckIns: List<ActiveCheckInDto> = emptyList(),
    val lockers: List<Locker> = emptyList(),
    val isLoading: Boolean = false,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val showCheckInDialog: Boolean = false,
    val selectedSubscriptionId: String? = null,
    val selectedLockerId: String? = null,
    val checkInNotes: String = "",
    val voidTarget: ActiveCheckInDto? = null,
    val voidReason: String = "",
    val voidReasonError: String? = null,
    val showVoidConfirmStep: Boolean = false,
)

class CheckInViewModel(
    private val checkInRepository: CheckInRepository,
    private val memberRepository: MemberRepository,
    val photoStore: MemberPhotoStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CheckInUiState())
    val uiState: StateFlow<CheckInUiState> = _uiState.asStateFlow()

    fun refreshAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val normalizedQuery = IranianInputValidator.normalizeDigits(_uiState.value.searchQuery.trim())
            val activeRes = checkInRepository.listActiveCheckIns()
            val lockersRes = checkInRepository.listLockers()
            val membersRes = memberRepository.searchMembers(query = normalizedQuery, page = 1, pageSize = 25)

            val firstError = activeRes.exceptionOrNull()
                ?: lockersRes.exceptionOrNull()
                ?: membersRes.exceptionOrNull()

            _uiState.update { state ->
                state.copy(
                    activeCheckIns = activeRes.getOrDefault(state.activeCheckIns),
                    lockers = lockersRes.getOrDefault(state.lockers),
                    searchResults = membersRes.getOrNull()?.items ?: state.searchResults,
                    isLoading = false,
                    errorMessage = firstError?.toUserMessageFa(),
                )
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        val normalized = IranianInputValidator.normalizeDigits(query.trim())
        viewModelScope.launch {
            memberRepository.searchMembers(query = normalized, page = 1, pageSize = 25).fold(
                onSuccess = { page ->
                    _uiState.update { it.copy(searchResults = page.items, errorMessage = null) }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.toUserMessageFa()) }
                },
            )
        }
    }

    fun submitSearchEnter() {
        val state = _uiState.value
        val activeIds = state.activeCheckIns.map { it.checkIn.memberId }.toSet()
        val eligible = state.searchResults.filter { it.member.isActive && it.member.id !in activeIds }
        if (eligible.size == 1) {
            openCheckInDialog(eligible.first())
        } else {
            refreshAll()
        }
    }

    fun openCheckInDialog(memberSummary: MemberSummaryDto) {
        _uiState.update {
            it.copy(
                showCheckInDialog = true,
                selectedMemberDetail = null,
                selectedSubscriptionId = memberSummary.activeSubscription?.id,
                selectedLockerId = null,
                checkInNotes = "",
                errorMessage = null,
            )
        }
        viewModelScope.launch {
            val detailRes = memberRepository.getMemberDetail(memberSummary.member.id)
            val lockersRes = checkInRepository.listLockers()
            detailRes.fold(
                onSuccess = { detail ->
                    val defaultSub = detail.subscriptions.firstOrNull {
                        it.status == SubscriptionStatus.ACTIVE
                    } ?: detail.subscriptions.firstOrNull()
                    _uiState.update {
                        it.copy(
                            selectedMemberDetail = detail,
                            selectedSubscriptionId = defaultSub?.id,
                            lockers = lockersRes.getOrDefault(it.lockers),
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            showCheckInDialog = false,
                            errorMessage = err.toUserMessageFa(),
                        )
                    }
                },
            )
        }
    }

    fun dismissCheckInDialog() {
        _uiState.update { it.copy(showCheckInDialog = false, selectedMemberDetail = null) }
    }

    fun onSelectSubscription(subId: String) {
        _uiState.update { it.copy(selectedSubscriptionId = subId) }
    }

    fun onSelectLocker(lockerId: String?) {
        _uiState.update { it.copy(selectedLockerId = lockerId) }
    }

    fun onCheckInNotesChange(notes: String) {
        _uiState.update { it.copy(checkInNotes = notes) }
    }

    fun confirmCheckIn(onShiftUpdated: () -> Unit = {}) {
        val state = _uiState.value
        if (state.isSubmitting) return
        val memberId = state.selectedMemberDetail?.member?.id ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            checkInRepository.checkIn(
                request = CreateCheckInRequest(
                    memberId = memberId,
                    subscriptionId = state.selectedSubscriptionId,
                    lockerId = state.selectedLockerId,
                    notes = state.checkInNotes,
                ),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { res ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            showCheckInDialog = false,
                            selectedMemberDetail = null,
                            successMessage = "ورود ${res.memberName} با موفقیت ثبت شد.",
                        )
                    }
                    refreshAll()
                    onShiftUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            showCheckInDialog = false,
                            errorMessage = err.toUserMessageFa(),
                        )
                    }
                },
            )
        }
    }

    fun checkOut(checkInId: String) {
        if (_uiState.value.isSubmitting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            checkInRepository.checkOut(
                checkInId = checkInId,
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { res ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            successMessage = "خروج ${res.memberName} ثبت شد و کمد آزاد گردید.",
                        )
                    }
                    refreshAll()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSubmitting = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun openVoidDialog(target: ActiveCheckInDto) {
        _uiState.update {
            it.copy(
                voidTarget = target,
                voidReason = "",
                voidReasonError = null,
                showVoidConfirmStep = false,
                errorMessage = null,
            )
        }
    }

    fun dismissVoidDialog() {
        _uiState.update {
            it.copy(
                voidTarget = null,
                voidReason = "",
                voidReasonError = null,
                showVoidConfirmStep = false,
            )
        }
    }

    fun onVoidReasonChange(reason: String) {
        _uiState.update { it.copy(voidReason = reason, voidReasonError = null) }
    }

    fun requestVoidConfirmation() {
        val state = _uiState.value
        if (state.voidReason.trim().isEmpty()) {
            _uiState.update { it.copy(voidReasonError = "وارد کردن دلیل لغو ورود الزامی است.") }
            return
        }
        _uiState.update { it.copy(showVoidConfirmStep = true) }
    }

    fun dismissVoidConfirmation() {
        _uiState.update { it.copy(showVoidConfirmStep = false) }
    }

    fun confirmVoid() {
        val state = _uiState.value
        if (state.isSubmitting) return
        val target = state.voidTarget ?: return
        val reason = state.voidReason.trim()
        if (reason.isEmpty()) {
            _uiState.update {
                it.copy(
                    showVoidConfirmStep = false,
                    voidReasonError = "وارد کردن دلیل لغو ورود الزامی است.",
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            checkInRepository.voidCheckIn(
                checkInId = target.checkIn.id,
                reason = reason,
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { res ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            voidTarget = null,
                            voidReason = "",
                            voidReasonError = null,
                            showVoidConfirmStep = false,
                            successMessage = "ورود ${res.memberName} لغو شد و جلسه/کمد بازگشت.",
                        )
                    }
                    refreshAll()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            voidTarget = null,
                            showVoidConfirmStep = false,
                            errorMessage = err.toUserMessageFa(),
                        )
                    }
                },
            )
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }

    fun availableLockers(): List<Locker> =
        _uiState.value.lockers.filter { it.status == LockerStatus.AVAILABLE }
}
