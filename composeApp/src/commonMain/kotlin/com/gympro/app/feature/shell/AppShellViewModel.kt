package com.gympro.app.feature.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.repository.AuthRepositoryImpl
import com.gympro.data.repository.SessionManager
import com.gympro.data.repository.SessionState
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.domain.dto.ChangePasswordRequest
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.repository.ShiftRepository
import com.gympro.domain.validation.IranianInputValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppShellUiState(
    val currentShift: ShiftDetailDto? = null,
    val isLoadingShift: Boolean = false,
    val showOpenShiftDialog: Boolean = false,
    val openShiftTitle: String = "شیفت پذیرش",
    val openShiftCashInput: String = "0",
    val showPinSwitchDialog: Boolean = false,
    val switchableStaff: List<StaffSummaryDto> = emptyList(),
    val selectedTargetStaffId: String? = null,
    val pinInput: String = "",
    val isSubmitting: Boolean = false,
    val dialogError: String? = null,
    val bannerMessage: String? = null,
    val bannerIsError: Boolean = false,
    // Mandatory password change
    val currentPasswordInput: String = "",
    val newPasswordInput: String = "",
    val confirmPasswordInput: String = "",
    val changePasswordError: String? = null,
    val isChangingPassword: Boolean = false,
)

class AppShellViewModel(
    private val shiftRepository: ShiftRepository,
    private val authRepository: AuthRepositoryImpl,
    val sessionManager: SessionManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AppShellUiState())
    val uiState: StateFlow<AppShellUiState> = _uiState.asStateFlow()

    val sessionState: StateFlow<SessionState> = sessionManager.sessionState
    val isOffline: StateFlow<Boolean> = sessionManager.isOffline

    init {
        viewModelScope.launch {
            sessionManager.sessionState.collect { state ->
                if (state is SessionState.Unauthenticated) {
                    _uiState.value = AppShellUiState()
                }
            }
        }
    }

    fun refreshShift() {
        if (!sessionManager.hasValidSession()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingShift = true) }
            shiftRepository.getCurrentShift().fold(
                onSuccess = { shift ->
                    _uiState.update { it.copy(currentShift = shift, isLoadingShift = false) }
                },
                onFailure = { err ->
                    val showError = sessionManager.hasValidSession()
                    _uiState.update {
                        it.copy(
                            isLoadingShift = false,
                            bannerMessage = if (showError) err.toUserMessageFa() else null,
                            bannerIsError = showError,
                        )
                    }
                },
            )
        }
    }

    fun openOpenShiftDialog() {
        _uiState.update {
            it.copy(
                showOpenShiftDialog = true,
                openShiftTitle = "شیفت پذیرش",
                openShiftCashInput = "0",
                dialogError = null,
            )
        }
    }

    fun dismissOpenShiftDialog() {
        _uiState.update { it.copy(showOpenShiftDialog = false, dialogError = null) }
    }

    fun onOpenShiftTitleChange(value: String) {
        _uiState.update { it.copy(openShiftTitle = value, dialogError = null) }
    }

    fun onOpenShiftCashChange(value: String) {
        if (value.all { it.isDigit() }) {
            _uiState.update { it.copy(openShiftCashInput = value, dialogError = null) }
        }
    }

    fun submitOpenShift() {
        val state = _uiState.value
        val cash = state.openShiftCashInput.toLongOrNull()
        if (cash == null || cash < 0L) {
            _uiState.update { it.copy(dialogError = "مبلغ تنخواه اولیه معتبر نیست.") }
            return
        }
        val title = state.openShiftTitle.trim().ifEmpty { "شیفت پذیرش" }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, dialogError = null) }
            shiftRepository.openShift(
                request = OpenShiftRequest(title = title, openingCashToman = cash),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { opened ->
                    _uiState.update {
                        it.copy(
                            currentShift = opened,
                            showOpenShiftDialog = false,
                            isSubmitting = false,
                            bannerMessage = "شیفت «${opened.shift.title}» با موفقیت باز شد.",
                            bannerIsError = false,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSubmitting = false, dialogError = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun openPinSwitchDialog() {
        _uiState.update {
            it.copy(
                showPinSwitchDialog = true,
                pinInput = "",
                dialogError = null,
            )
        }
        viewModelScope.launch {
            authRepository.listStaff(activeOnly = true).fold(
                onSuccess = { list ->
                    val switchable = list.filter { it.allowPinSwitch && it.isActive }
                    _uiState.update {
                        it.copy(
                            switchableStaff = switchable,
                            selectedTargetStaffId = it.selectedTargetStaffId
                                ?: switchable.firstOrNull()?.id,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(dialogError = err.toUserMessageFa()) }
                },
            )
        }
    }

    fun dismissPinSwitchDialog() {
        _uiState.update { it.copy(showPinSwitchDialog = false, pinInput = "", dialogError = null) }
    }

    fun onSelectTargetStaff(staffId: String) {
        _uiState.update { it.copy(selectedTargetStaffId = staffId, dialogError = null) }
    }

    fun onPinInputChange(pin: String) {
        if (pin.length <= 8 && pin.all { it.isDigit() }) {
            _uiState.update { it.copy(pinInput = pin, dialogError = null) }
        }
    }

    fun submitPinSwitch() {
        val state = _uiState.value
        val targetId = state.selectedTargetStaffId
        if (targetId == null) {
            _uiState.update { it.copy(dialogError = "لطفاً اپراتور مقصد را انتخاب کنید.") }
            return
        }
        if (state.pinInput.length < 4) {
            _uiState.update { it.copy(dialogError = "پین باید حداقل ۴ رقم باشد.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, dialogError = null) }
            authRepository.pinSwitch(
                targetStaffId = targetId,
                pin = state.pinInput,
                deviceId = authRepository.defaultDeviceId(),
            ).fold(
                onSuccess = { resp ->
                    _uiState.update {
                        it.copy(
                            showPinSwitchDialog = false,
                            pinInput = "",
                            isSubmitting = false,
                            bannerMessage = "اپراتور به ${resp.staff.fullName} تغییر یافت.",
                            bannerIsError = false,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSubmitting = false, dialogError = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun onCurrentPasswordChange(value: String) {
        _uiState.update { it.copy(currentPasswordInput = value, changePasswordError = null) }
    }

    fun onNewPasswordChange(value: String) {
        _uiState.update { it.copy(newPasswordInput = value, changePasswordError = null) }
    }

    fun onConfirmPasswordChange(value: String) {
        _uiState.update { it.copy(confirmPasswordInput = value, changePasswordError = null) }
    }

    fun submitMandatoryPasswordChange() {
        val state = _uiState.value
        if (state.currentPasswordInput.isEmpty()) {
            _uiState.update { it.copy(changePasswordError = "رمز عبور فعلی را وارد کنید.") }
            return
        }
        if (!IranianInputValidator.isStrongPassword(state.newPasswordInput)) {
            _uiState.update {
                it.copy(changePasswordError = "رمز عبور جدید باید حداقل ۸ کاراکتر و شامل حروف و عدد باشد.")
            }
            return
        }
        if (state.newPasswordInput != state.confirmPasswordInput) {
            _uiState.update { it.copy(changePasswordError = "تکرار رمز عبور با رمز عبور جدید مطابقت ندارد.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isChangingPassword = true, changePasswordError = null) }
            authRepository.changePassword(
                ChangePasswordRequest(
                    currentPassword = state.currentPasswordInput,
                    newPassword = state.newPasswordInput,
                )
            ).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isChangingPassword = false,
                            currentPasswordInput = "",
                            newPasswordInput = "",
                            confirmPasswordInput = "",
                            changePasswordError = null,
                            bannerMessage = "رمز عبور با موفقیت به‌روزرسانی شد.",
                            bannerIsError = false,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isChangingPassword = false, changePasswordError = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(bannerMessage = null, bannerIsError = false) }
    }

    fun logout() {
        _uiState.value = AppShellUiState()
        authRepository.logout()
    }
}
