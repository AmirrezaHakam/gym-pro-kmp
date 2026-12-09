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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppShellUiState(
    val currentShift: ShiftDetailDto? = null,
    val isLoadingShift: Boolean = false,
    val showOpenShiftDialog: Boolean = false,
    val openShiftTitle: String = "شیفت پذیرش",
    val openShiftCashInput: String = "0",
    val openShiftTitleError: String? = null,
    val openShiftCashError: String? = null,
    val showPinSwitchDialog: Boolean = false,
    val switchableStaff: List<StaffSummaryDto> = emptyList(),
    val selectedTargetStaffId: String? = null,
    val pinInput: String = "",
    val pinError: String? = null,
    val isSubmitting: Boolean = false,
    val dialogError: String? = null,
    val bannerMessage: String? = null,
    val bannerIsError: Boolean = false,
    // Mandatory password change
    val currentPasswordInput: String = "",
    val newPasswordInput: String = "",
    val confirmPasswordInput: String = "",
    val currentPasswordError: String? = null,
    val newPasswordError: String? = null,
    val confirmPasswordError: String? = null,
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
                openShiftTitleError = null,
                openShiftCashError = null,
                dialogError = null,
            )
        }
    }

    fun dismissOpenShiftDialog() {
        _uiState.update { it.copy(showOpenShiftDialog = false, dialogError = null) }
    }

    fun onOpenShiftTitleChange(value: String) {
        _uiState.update { it.copy(openShiftTitle = value, openShiftTitleError = null, dialogError = null) }
    }

    fun onOpenShiftCashChange(value: String) {
        val normalized = IranianInputValidator.normalizeDigits(value).filter { it.isDigit() }
        _uiState.update { it.copy(openShiftCashInput = normalized, openShiftCashError = null, dialogError = null) }
    }

    fun submitOpenShift() {
        val state = _uiState.value
        if (state.isSubmitting) return
        val title = state.openShiftTitle.trim()
        val cash = state.openShiftCashInput.toLongOrNull()

        val titleErr = if (title.isEmpty()) "عنوان شیفت را وارد کنید." else null
        val cashErr = if (cash == null || cash < 0L) "مبلغ تنخواه اولیه معتبر نیست." else null
        if (titleErr != null || cashErr != null) {
            _uiState.update { it.copy(openShiftTitleError = titleErr, openShiftCashError = cashErr) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, dialogError = null) }
            shiftRepository.openShift(
                request = OpenShiftRequest(title = title, openingCashToman = cash!!),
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
                pinError = null,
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
        _uiState.update { it.copy(showPinSwitchDialog = false, pinInput = "", pinError = null, dialogError = null) }
    }

    fun onSelectTargetStaff(staffId: String) {
        _uiState.update { it.copy(selectedTargetStaffId = staffId, dialogError = null) }
    }

    fun onPinInputChange(pin: String) {
        val normalized = IranianInputValidator.normalizeDigits(pin).filter { it.isDigit() }.take(8)
        _uiState.update { it.copy(pinInput = normalized, pinError = null, dialogError = null) }
    }

    fun submitPinSwitch() {
        val state = _uiState.value
        if (state.isSubmitting) return
        val targetId = state.selectedTargetStaffId
        if (targetId == null) {
            _uiState.update { it.copy(dialogError = "لطفاً اپراتور مقصد را انتخاب کنید.") }
            return
        }
        if (state.pinInput.length < 4) {
            _uiState.update { it.copy(pinError = "پین باید حداقل ۴ رقم باشد.") }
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
        _uiState.update { it.copy(currentPasswordInput = value, currentPasswordError = null, changePasswordError = null) }
    }

    fun onNewPasswordChange(value: String) {
        _uiState.update { it.copy(newPasswordInput = value, newPasswordError = null, changePasswordError = null) }
    }

    fun onConfirmPasswordChange(value: String) {
        _uiState.update { it.copy(confirmPasswordInput = value, confirmPasswordError = null, changePasswordError = null) }
    }

    fun submitMandatoryPasswordChange() {
        val state = _uiState.value
        if (state.isChangingPassword) return
        val curErr = if (state.currentPasswordInput.isEmpty()) "رمز عبور فعلی را وارد کنید." else null
        val newErr = if (!IranianInputValidator.isStrongPassword(state.newPasswordInput)) {
            "رمز عبور جدید باید حداقل ۸ کاراکتر و شامل حروف و عدد باشد."
        } else null
        val confErr = if (state.newPasswordInput != state.confirmPasswordInput) {
            "تکرار رمز عبور با رمز عبور جدید مطابقت ندارد."
        } else null

        if (curErr != null || newErr != null || confErr != null) {
            _uiState.update {
                it.copy(
                    currentPasswordError = curErr,
                    newPasswordError = newErr,
                    confirmPasswordError = confErr,
                )
            }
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
                            currentPasswordError = null,
                            newPasswordError = null,
                            confirmPasswordError = null,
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
