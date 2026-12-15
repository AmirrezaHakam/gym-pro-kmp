package com.gympro.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.ui.format.formatFa
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.repository.LockerAdminRepository
import com.gympro.data.repository.StaffAdminRepository
import com.gympro.data.storage.AppConfigStore
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.data.storage.THEME_MODE_SYSTEM
import com.gympro.domain.dto.AuditVerifyResponse
import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.dto.BackupVerifyResponse
import com.gympro.domain.dto.ChangePasswordRequest
import com.gympro.domain.dto.CreateLockerRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.SmsLogsPageDto
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.dto.SystemHealthDto
import com.gympro.domain.dto.SystemInfoDto
import com.gympro.domain.dto.UpdateLockerRequest
import com.gympro.domain.dto.UpdatePlanRequest
import com.gympro.domain.model.AuditLog
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.Locker
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.StaffRole
import com.gympro.domain.repository.AdminRepository
import com.gympro.domain.repository.AuditRepository
import com.gympro.domain.repository.AuthRepository
import com.gympro.domain.repository.CheckInRepository
import com.gympro.domain.repository.RetentionSmsRepository
import com.gympro.domain.repository.SubscriptionRepository
import com.gympro.domain.validation.IranianInputValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val plans: List<MembershipPlan> = emptyList(),
    val lockers: List<Locker> = emptyList(),
    val staffList: List<StaffSummaryDto> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    // Plan dialog
    val showPlanDialog: Boolean = false,
    val editingPlan: MembershipPlan? = null,
    val planTitle: String = "",
    val planType: PlanType = PlanType.UNLIMITED_TIME,
    val planDurationDays: String = "30",
    val planIncludedSessions: String = "12",
    val planMaxFreezeDays: String = "7",
    val planPriceToman: String = "1500000",
    val planIsActive: Boolean = true,
    val planTitleError: String? = null,
    val planDurationError: String? = null,
    val planSessionsError: String? = null,
    val planPriceError: String? = null,
    // Locker dialog
    val showLockerDialog: Boolean = false,
    val lockerNumberInput: String = "",
    val lockerZoneInput: String = "GENERAL",
    val lockerNumberError: String? = null,
    // Staff dialog
    val showStaffDialog: Boolean = false,
    val staffFullName: String = "",
    val staffUsername: String = "",
    val staffMobile: String = "",
    val staffRole: StaffRole = StaffRole.RECEPTIONIST,
    val staffPassword: String = "",
    val staffPin: String = "",
    val staffAllowPinSwitch: Boolean = true,
    val staffFullNameError: String? = null,
    val staffUsernameError: String? = null,
    val staffMobileError: String? = null,
    val staffPasswordError: String? = null,
    val staffPinError: String? = null,
    // Audit logs & backup (Slice 3)
    val auditLogs: List<AuditLog> = emptyList(),
    val auditSeverityFilter: AuditSeverity? = null,
    val auditActionFilter: String = "",
    val isLoadingAudit: Boolean = false,
    val auditVerifyResult: AuditVerifyResponse? = null,
    val isVerifyingChain: Boolean = false,
    val lastBackup: BackupResponse? = null,
    val isBackingUp: Boolean = false,
    val backupVerification: BackupVerifyResponse? = null,
    val isVerifyingBackup: Boolean = false,
    // System info & password change (v1.0.1) & System health (v1.1.0)
    val systemInfo: SystemInfoDto? = null,
    val systemHealth: SystemHealthDto? = null,
    val showChangePasswordDialog: Boolean = false,
    val currentPasswordInput: String = "",
    val newPasswordInput: String = "",
    val confirmPasswordInput: String = "",
    val currentPasswordError: String? = null,
    val newPasswordError: String? = null,
    val confirmPasswordError: String? = null,
    // SMS Logs & Spend (v1.4.0)
    val smsLogsPage: SmsLogsPageDto? = null,
    val isLoadingSmsLogs: Boolean = false,
)

class SettingsViewModel(
    private val subscriptionRepository: SubscriptionRepository,
    private val checkInRepository: CheckInRepository,
    private val lockerAdminRepository: LockerAdminRepository,
    private val authRepository: AuthRepository,
    private val staffAdminRepository: StaffAdminRepository,
    private val auditRepository: AuditRepository,
    private val adminRepository: AdminRepository,
    private val appConfigStore: AppConfigStore? = null,
    private val retentionSmsRepository: RetentionSmsRepository? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    val themeMode: StateFlow<String> =
        appConfigStore?.themeModeFlow ?: MutableStateFlow(THEME_MODE_SYSTEM).asStateFlow()

    fun setThemeMode(mode: String) {
        appConfigStore?.setThemeMode(mode)
    }

    fun loadAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val plansRes = subscriptionRepository.listPlans(activeOnly = false)
            val lockersRes = checkInRepository.listLockers()
            val staffRes = authRepository.listStaff(activeOnly = false)
            val infoRes = authRepository.getSystemInfo()
            val err = plansRes.exceptionOrNull() ?: lockersRes.exceptionOrNull() ?: staffRes.exceptionOrNull()

            _uiState.update { state ->
                state.copy(
                    plans = plansRes.getOrDefault(state.plans),
                    lockers = lockersRes.getOrDefault(state.lockers),
                    staffList = staffRes.getOrDefault(state.staffList),
                    systemInfo = infoRes.getOrNull() ?: state.systemInfo,
                    isLoading = false,
                    errorMessage = err?.toUserMessageFa(),
                )
            }
        }
    }

    // --- Plans ---

    fun openCreatePlanDialog() {
        _uiState.update {
            it.copy(
                showPlanDialog = true,
                editingPlan = null,
                planTitle = "",
                planType = PlanType.UNLIMITED_TIME,
                planDurationDays = "30",
                planIncludedSessions = "12",
                planMaxFreezeDays = "7",
                planPriceToman = "1500000",
                planIsActive = true,
                planTitleError = null,
                planDurationError = null,
                planSessionsError = null,
                planPriceError = null,
                errorMessage = null,
            )
        }
    }

    fun openEditPlanDialog(plan: MembershipPlan) {
        _uiState.update {
            it.copy(
                showPlanDialog = true,
                editingPlan = plan,
                planTitle = plan.title,
                planType = plan.planType,
                planDurationDays = plan.durationDays.toString(),
                planIncludedSessions = (plan.includedSessions ?: 12).toString(),
                planMaxFreezeDays = plan.maxFreezeDays.toString(),
                planPriceToman = plan.priceToman.toString(),
                planIsActive = plan.isActive,
                planTitleError = null,
                planDurationError = null,
                planSessionsError = null,
                planPriceError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissPlanDialog() {
        _uiState.update { it.copy(showPlanDialog = false, editingPlan = null) }
    }

    fun updatePlanForm(
        title: String? = null,
        planType: PlanType? = null,
        durationDays: String? = null,
        includedSessions: String? = null,
        maxFreezeDays: String? = null,
        priceToman: String? = null,
        isActive: Boolean? = null,
    ) {
        _uiState.update { state ->
            state.copy(
                planTitle = title ?: state.planTitle,
                planType = planType ?: state.planType,
                planDurationDays = durationDays?.let {
                    IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() }
                } ?: state.planDurationDays,
                planIncludedSessions = includedSessions?.let {
                    IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() }
                } ?: state.planIncludedSessions,
                planMaxFreezeDays = maxFreezeDays?.let {
                    IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() }
                } ?: state.planMaxFreezeDays,
                planPriceToman = priceToman?.let {
                    IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() }
                } ?: state.planPriceToman,
                planIsActive = isActive ?: state.planIsActive,
                planTitleError = if (title != null) null else state.planTitleError,
                planDurationError = if (durationDays != null) null else state.planDurationError,
                planSessionsError = if (includedSessions != null || planType != null) null else state.planSessionsError,
                planPriceError = if (priceToman != null) null else state.planPriceError,
            )
        }
    }

    fun savePlan() {
        val state = _uiState.value
        if (state.isSaving) return
        val title = state.planTitle.trim()
        val duration = state.planDurationDays.toIntOrNull()
        val maxFreeze = state.planMaxFreezeDays.toIntOrNull() ?: 0
        val price = state.planPriceToman.toLongOrNull()
        val sessions = if (state.planType == PlanType.SESSION_PACK) {
            state.planIncludedSessions.toIntOrNull()
        } else {
            null
        }

        val titleErr = if (title.isEmpty()) "عنوان پلن را وارد کنید." else null
        val durationErr = if (duration == null || duration <= 0) "مدت اعتبار باید بیشتر از صفر روز باشد." else null
        val sessionsErr = if (state.planType == PlanType.SESSION_PACK && (sessions == null || sessions <= 0)) {
            "تعداد جلسات برای پکیج جلسه‌ای الزامی است."
        } else null
        val priceErr = if (price == null || price < 0L) "قیمت معتبر (به تومان) وارد کنید." else null

        if (titleErr != null || durationErr != null || sessionsErr != null || priceErr != null) {
            _uiState.update {
                it.copy(
                    planTitleError = titleErr,
                    planDurationError = durationErr,
                    planSessionsError = sessionsErr,
                    planPriceError = priceErr,
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            val editing = state.editingPlan
            val res = if (editing == null) {
                subscriptionRepository.createPlan(
                    request = CreatePlanRequest(
                        title = title,
                        planType = state.planType,
                        durationDays = duration!!,
                        includedSessions = sessions,
                        maxFreezeDays = maxFreeze,
                        priceToman = price!!,
                    ),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                )
            } else {
                subscriptionRepository.updatePlan(
                    planId = editing.id,
                    request = UpdatePlanRequest(
                        title = title,
                        durationDays = duration,
                        includedSessions = sessions,
                        maxFreezeDays = maxFreeze,
                        priceToman = price,
                        isActive = state.planIsActive,
                    ),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                )
            }
            res.fold(
                onSuccess = { saved ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            showPlanDialog = false,
                            editingPlan = null,
                            successMessage = "پلن «${saved.title}» ذخیره شد.",
                        )
                    }
                    loadAll()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    // --- Lockers ---

    fun openCreateLockerDialog() {
        _uiState.update {
            it.copy(
                showLockerDialog = true,
                lockerNumberInput = "",
                lockerZoneInput = "GENERAL",
                lockerNumberError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissLockerDialog() {
        _uiState.update { it.copy(showLockerDialog = false) }
    }

    fun onLockerNumberChange(value: String) {
        _uiState.update {
            it.copy(
                lockerNumberInput = IranianInputValidator.normalizeDigits(value),
                lockerNumberError = null,
            )
        }
    }

    fun onLockerZoneChange(value: String) {
        _uiState.update { it.copy(lockerZoneInput = value) }
    }

    fun createLocker() {
        val state = _uiState.value
        if (state.isSaving) return
        val number = state.lockerNumberInput.trim()
        if (number.isEmpty()) {
            _uiState.update { it.copy(lockerNumberError = "شماره کمد الزامی است.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            lockerAdminRepository.createLocker(
                request = CreateLockerRequest(
                    lockerNumber = number,
                    zone = state.lockerZoneInput.trim().ifEmpty { "GENERAL" },
                ),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { locker ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            showLockerDialog = false,
                            successMessage = "کمد ${locker.lockerNumber} ایجاد شد.",
                        )
                    }
                    loadAll()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun toggleLockerOutOfService(locker: Locker) {
        if (_uiState.value.isSaving) return
        val targetStatus = if (locker.status == LockerStatus.OUT_OF_SERVICE) {
            LockerStatus.AVAILABLE
        } else {
            LockerStatus.OUT_OF_SERVICE
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            lockerAdminRepository.updateLocker(
                lockerId = locker.id,
                request = UpdateLockerRequest(status = targetStatus),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { updated ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            successMessage = "وضعیت کمد ${updated.lockerNumber} به‌روزرسانی شد.",
                        )
                    }
                    loadAll()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    // --- Staff ---

    fun openCreateStaffDialog() {
        _uiState.update {
            it.copy(
                showStaffDialog = true,
                staffFullName = "",
                staffUsername = "",
                staffMobile = "",
                staffRole = StaffRole.RECEPTIONIST,
                staffPassword = "",
                staffPin = "",
                staffAllowPinSwitch = true,
                staffFullNameError = null,
                staffUsernameError = null,
                staffMobileError = null,
                staffPasswordError = null,
                staffPinError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissStaffDialog() {
        _uiState.update { it.copy(showStaffDialog = false) }
    }

    fun updateStaffForm(
        fullName: String? = null,
        username: String? = null,
        mobile: String? = null,
        role: StaffRole? = null,
        password: String? = null,
        pin: String? = null,
        allowPinSwitch: Boolean? = null,
    ) {
        _uiState.update { state ->
            state.copy(
                staffFullName = fullName ?: state.staffFullName,
                staffUsername = username ?: state.staffUsername,
                staffMobile = mobile?.let { IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() } }
                    ?: state.staffMobile,
                staffRole = role ?: state.staffRole,
                staffPassword = password ?: state.staffPassword,
                staffPin = pin?.let { IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() }.take(6) }
                    ?: state.staffPin,
                staffAllowPinSwitch = allowPinSwitch ?: state.staffAllowPinSwitch,
                staffFullNameError = if (fullName != null) null else state.staffFullNameError,
                staffUsernameError = if (username != null) null else state.staffUsernameError,
                staffMobileError = if (mobile != null) null else state.staffMobileError,
                staffPasswordError = if (password != null) null else state.staffPasswordError,
                staffPinError = if (pin != null || role != null) null else state.staffPinError,
            )
        }
    }

    fun createStaff() {
        val state = _uiState.value
        if (state.isSaving) return
        val fullName = state.staffFullName.trim()
        val username = state.staffUsername.trim()
        val mobile = IranianInputValidator.normalizeDigits(state.staffMobile.trim())
        val password = state.staffPassword
        val pin = IranianInputValidator.normalizeDigits(state.staffPin.trim())

        val nameErr = if (fullName.isEmpty()) "نام و نام خانوادگی الزامی است." else null
        val userErr = if (username.length < 3) "نام کاربری حداقل باید ۳ کاراکتر باشد." else null
        val mobileErr = if (!IranianInputValidator.isValidMobile(mobile)) {
            "شماره موبایل معتبر (مثلاً ۰۹۱۲۳۴۵۶۷۸۹) وارد کنید."
        } else null
        val passErr = if (!IranianInputValidator.isStrongPassword(password)) {
            "رمز عبور باید حداقل ۸ کاراکتر و شامل حروف و عدد باشد."
        } else null
        val pinErr = if (state.staffRole != StaffRole.OWNER && pin.isNotEmpty() && (pin.length !in 4..6 || pin.any { !it.isDigit() })) {
            "پین باید ۴ تا ۶ رقم باشد."
        } else null

        if (nameErr != null || userErr != null || mobileErr != null || passErr != null || pinErr != null) {
            _uiState.update {
                it.copy(
                    staffFullNameError = nameErr,
                    staffUsernameError = userErr,
                    staffMobileError = mobileErr,
                    staffPasswordError = passErr,
                    staffPinError = pinErr,
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            staffAdminRepository.createStaff(
                request = CreateStaffRequest(
                    fullName = fullName,
                    username = username,
                    mobile = mobile,
                    role = state.staffRole,
                    password = password,
                    pin = pin.takeIf { it.isNotBlank() },
                    allowPinSwitch = if (state.staffRole == StaffRole.OWNER) false else state.staffAllowPinSwitch,
                ),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { created ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            showStaffDialog = false,
                            successMessage = "کاربر ${created.fullName} با موفقیت ایجاد شد.",
                        )
                    }
                    loadAll()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun unlockStaff(staff: StaffSummaryDto) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            staffAdminRepository.unlockStaff(
                staffId = staff.id,
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { unlocked ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            successMessage = "قفل حساب ${unlocked.fullName} رفع شد.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun openChangePasswordDialog() {
        _uiState.update {
            it.copy(
                showChangePasswordDialog = true,
                currentPasswordInput = "",
                newPasswordInput = "",
                confirmPasswordInput = "",
                currentPasswordError = null,
                newPasswordError = null,
                confirmPasswordError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissChangePasswordDialog() {
        _uiState.update { it.copy(showChangePasswordDialog = false) }
    }

    fun updateChangePasswordForm(
        current: String? = null,
        newPass: String? = null,
        confirm: String? = null,
    ) {
        _uiState.update {
            it.copy(
                currentPasswordInput = current ?: it.currentPasswordInput,
                newPasswordInput = newPass ?: it.newPasswordInput,
                confirmPasswordInput = confirm ?: it.confirmPasswordInput,
                currentPasswordError = if (current != null) null else it.currentPasswordError,
                newPasswordError = if (newPass != null) null else it.newPasswordError,
                confirmPasswordError = if (confirm != null || newPass != null) null else it.confirmPasswordError,
            )
        }
    }

    fun submitChangePassword() {
        val state = _uiState.value
        if (state.isSaving) return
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
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            authRepository.changePassword(
                ChangePasswordRequest(
                    currentPassword = state.currentPasswordInput,
                    newPassword = state.newPasswordInput,
                )
            ).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            showChangePasswordDialog = false,
                            currentPasswordInput = "",
                            newPasswordInput = "",
                            confirmPasswordInput = "",
                            successMessage = "رمز عبور شما با موفقیت تغییر یافت.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    // --- Audit Logs & Backup ---

    fun loadAuditLogs() {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingAudit = true, errorMessage = null) }
            auditRepository.listAuditLogs(
                page = 1,
                pageSize = 50,
                actionType = state.auditActionFilter.trim().takeIf { it.isNotEmpty() },
                severity = state.auditSeverityFilter,
            ).fold(
                onSuccess = { resp ->
                    _uiState.update {
                        it.copy(auditLogs = resp.items, isLoadingAudit = false)
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoadingAudit = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun onAuditSeverityFilterChange(severity: AuditSeverity?) {
        _uiState.update { it.copy(auditSeverityFilter = severity) }
        loadAuditLogs()
    }

    fun onAuditActionFilterChange(action: String) {
        _uiState.update { it.copy(auditActionFilter = action) }
    }

    fun verifyAuditChain() {
        viewModelScope.launch {
            _uiState.update { it.copy(isVerifyingChain = true, errorMessage = null) }
            auditRepository.verifyChain().fold(
                onSuccess = { resp ->
                    _uiState.update {
                        it.copy(
                            isVerifyingChain = false,
                            auditVerifyResult = resp,
                            successMessage = if (resp.valid) {
                                "زنجیره SHA-256 لاگ حسابرسی معتبر است (${resp.totalRecords.formatFa()} رکورد)."
                            } else {
                                null
                            },
                            errorMessage = if (!resp.valid) {
                                "خطای اصالت زنجیره در ردیف ${(resp.brokenAtSequence ?: 0L).formatFa()}: ${resp.message}"
                            } else {
                                null
                            },
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isVerifyingChain = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun loadSystemHealth() {
        viewModelScope.launch {
            adminRepository.getSystemHealth().onSuccess { health ->
                _uiState.update { it.copy(systemHealth = health) }
            }
        }
    }

    fun verifyLatestBackup() {
        if (_uiState.value.isVerifyingBackup) return
        _uiState.update { it.copy(isVerifyingBackup = true, backupVerification = null, errorMessage = null) }
        viewModelScope.launch {
            adminRepository.verifyLatestBackup().fold(
                onSuccess = { verification ->
                    _uiState.update { it.copy(isVerifyingBackup = false, backupVerification = verification) }
                    loadAuditLogs()
                },
                onFailure = { error ->
                    _uiState.update { it.copy(isVerifyingBackup = false, errorMessage = error.toUserMessageFa()) }
                },
            )
        }
    }

    fun triggerBackup() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBackingUp = true, errorMessage = null) }
            adminRepository.triggerBackup(IdempotencyKeyGenerator.newUuidV4()).fold(
                onSuccess = { resp ->
                    _uiState.update {
                        it.copy(
                            isBackingUp = false,
                            lastBackup = resp,
                            backupVerification = null,
                            successMessage = "نسخه پشتیبان آنلاین «${resp.filename}» با موفقیت ایجاد شد.",
                        )
                    }
                    loadAuditLogs()
                    loadSystemHealth()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBackingUp = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun loadSmsLogs() {
        val repo = retentionSmsRepository ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSmsLogs = true) }
            repo.listSmsLogs(page = 1, pageSize = 30).fold(
                onSuccess = { page ->
                    _uiState.update { it.copy(smsLogsPage = page, isLoadingSmsLogs = false) }
                },
                onFailure = {
                    _uiState.update { it.copy(isLoadingSmsLogs = false) }
                },
            )
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }
}
