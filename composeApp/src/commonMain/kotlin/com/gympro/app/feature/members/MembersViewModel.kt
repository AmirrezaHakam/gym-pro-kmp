package com.gympro.app.feature.members

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.platform.MAX_MEMBER_PHOTO_BYTES
import com.gympro.app.platform.pickImageFile
import com.gympro.app.ui.components.MemberPhotoStore
import com.gympro.app.ui.format.formatFa
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.domain.dto.AtRiskMemberDto
import com.gympro.domain.dto.BiometricCredentialSummaryDto
import com.gympro.domain.dto.BiometricEnrollRequest
import com.gympro.domain.dto.BiometricProvider
import com.gympro.domain.dto.BiometricType
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.DebtSettlementRequest
import com.gympro.domain.dto.FreezeSubscriptionRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.dto.SendReminderRequest
import com.gympro.domain.dto.UpdateMemberRequest
import com.gympro.domain.dto.WalletTopUpRequest
import com.gympro.domain.model.DebtLedgerEntry
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.SmsTemplateType
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.Subscription
import com.gympro.domain.model.WalletLedgerEntry
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy
import com.gympro.domain.repository.BiometricRepository
import com.gympro.domain.repository.MemberRepository
import com.gympro.domain.repository.RetentionSmsRepository
import com.gympro.domain.repository.SubscriptionRepository
import com.gympro.domain.validation.IranianInputValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MembersUiState(
    val searchQuery: String = "",
    val members: List<MemberSummaryDto> = emptyList(),
    val selectedMemberDetail: MemberDetailDto? = null,
    val isLoadingList: Boolean = false,
    val isLoadingDetail: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    // Add/Edit Member dialog
    val showMemberDialog: Boolean = false,
    val editingMember: Member? = null,
    val formFullName: String = "",
    val formMobile: String = "",
    val formNationalCode: String = "",
    val formNotes: String = "",
    val formCreditDebtLimit: String = "0",
    val formIsActive: Boolean = true,
    val formFullNameError: String? = null,
    val formMobileError: String? = null,
    val formNationalCodeError: String? = null,
    // Sell Subscription dialog
    val showSellSubDialog: Boolean = false,
    val activePlans: List<MembershipPlan> = emptyList(),
    val selectedPlanId: String? = null,
    val selectedPaymentChannel: PaymentChannel = PaymentChannel.CASH,
    val discountInput: String = "0",
    val discountError: String? = null,
    // Freeze dialog
    val freezeTargetSub: Subscription? = null,
    val freezeDaysInput: String = "5",
    val freezeReasonInput: String = "",
    val freezeDaysError: String? = null,
    // Wallet & top-up dialog
    val walletLedger: List<WalletLedgerEntry> = emptyList(),
    val debtLedger: List<DebtLedgerEntry> = emptyList(),
    val showTopUpDialog: Boolean = false,
    val topUpAmountInput: String = "",
    val topUpBonusInput: String = "0",
    val topUpChannel: PaymentChannel = PaymentChannel.CASH,
    val topUpNoteInput: String = "",
    val topUpAmountError: String? = null,
    // Debt settlement dialog
    val showSettleDebtDialog: Boolean = false,
    val settleDebtAmountInput: String = "",
    val settleDebtChannel: PaymentChannel = PaymentChannel.CASH,
    val settleDebtNoteInput: String = "",
    val settleDebtAmountError: String? = null,
    // Tier 1: Photos & Churn Radar
    val isUploadingPhoto: Boolean = false,
    val atRiskMembers: List<AtRiskMemberDto> = emptyList(),
    val sendingReminderMemberIds: Set<String> = emptySet(),
    // Phase 3: Biometric credentials
    val biometrics: List<BiometricCredentialSummaryDto> = emptyList(),
    val isLoadingBiometrics: Boolean = false,
    val biometricErrorMessage: String? = null,
    val isEnrollingBiometric: Boolean = false,
    val revokingBiometricId: String? = null,
    val showEnrollBiometricDialog: Boolean = false,
    val biometricConsent: Boolean = false,
    val biometricType: BiometricType = BiometricType.FINGERPRINT,
    val biometricProvider: BiometricProvider = BiometricProvider.LOCAL_USB,
    val biometricTemplateInput: String = "",
    val biometricQualityInput: String = "",
    val biometricTemplateError: String? = null,
)

class MembersViewModel(
    private val memberRepository: MemberRepository,
    private val subscriptionRepository: SubscriptionRepository,
    private val retentionSmsRepository: RetentionSmsRepository? = null,
    private val biometricRepository: BiometricRepository? = null,
    val photoStore: MemberPhotoStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(MembersUiState())
    val uiState: StateFlow<MembersUiState> = _uiState.asStateFlow()

    fun loadMembers() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingList = true, errorMessage = null) }
            val normalizedQuery = IranianInputValidator.normalizeDigits(_uiState.value.searchQuery.trim())
            memberRepository.searchMembers(query = normalizedQuery, page = 1, pageSize = 50).fold(
                onSuccess = { page ->
                    _uiState.update { it.copy(members = page.items, isLoadingList = false) }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoadingList = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
        loadAtRiskMembers()
    }

    fun loadAtRiskMembers() {
        val repo = retentionSmsRepository ?: return
        viewModelScope.launch {
            repo.getAtRiskMembers().onSuccess { list ->
                _uiState.update { it.copy(atRiskMembers = list) }
            }
        }
    }

    fun uploadSelectedMemberPhoto() {
        val state = _uiState.value
        val member = state.selectedMemberDetail?.member ?: return
        if (state.isUploadingPhoto || state.isSaving) return

        viewModelScope.launch {
            val picked = pickImageFile() ?: return@launch
            if (picked.bytes.size > MAX_MEMBER_PHOTO_BYTES) {
                val kb = (picked.bytes.size / 1024).coerceAtLeast(201)
                _uiState.update {
                    it.copy(
                        errorMessage = "حجم تصویر انتخاب‌شده (${kb.formatFa()} کیلوبایت) بیشتر از سقف مجاز ۲۰۰ کیلوبایت است.",
                    )
                }
                return@launch
            }
            _uiState.update { it.copy(isUploadingPhoto = true, errorMessage = null, successMessage = null) }
            memberRepository.uploadMemberPhoto(
                memberId = member.id,
                imageBytes = picked.bytes,
                contentType = picked.contentType,
            ).fold(
                onSuccess = { updatedMember ->
                    photoStore?.putPhotoBytes(member.id, picked.bytes)
                    _uiState.update { cur ->
                        val updatedDetail = cur.selectedMemberDetail?.let { detail ->
                            if (detail.member.id == updatedMember.id) detail.copy(member = updatedMember) else detail
                        }
                        val updatedList = cur.members.map { sum ->
                            if (sum.member.id == updatedMember.id) sum.copy(member = updatedMember) else sum
                        }
                        cur.copy(
                            isUploadingPhoto = false,
                            selectedMemberDetail = updatedDetail,
                            members = updatedList,
                            successMessage = "تصویر ${updatedMember.fullName} با موفقیت ذخیره شد.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isUploadingPhoto = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun sendRetentionReminder(member: AtRiskMemberDto) {
        val repo = retentionSmsRepository ?: return
        if (member.memberId in _uiState.value.sendingReminderMemberIds) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    sendingReminderMemberIds = it.sendingReminderMemberIds + member.memberId,
                    errorMessage = null,
                    successMessage = null,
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
                    _uiState.update { cur ->
                        cur.copy(
                            sendingReminderMemberIds = cur.sendingReminderMemberIds - member.memberId,
                            atRiskMembers = cur.atRiskMembers.map { item ->
                                if (item.memberId == member.memberId) {
                                    item.copy(lastReminderSentAtMs = smsLog.createdAtMs)
                                } else {
                                    item
                                }
                            },
                            successMessage = "پیام یادآوری برای ${member.memberName} ثبت شد.",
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

    fun onSearchQueryChange(q: String) {
        _uiState.update { it.copy(searchQuery = q) }
        loadMembers()
    }

    fun submitSearchEnter() {
        val current = _uiState.value.members
        if (current.size == 1) {
            selectMember(current.first().member.id)
        } else {
            loadMembers()
        }
    }

    fun selectMember(memberId: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingDetail = true,
                    errorMessage = null,
                    walletLedger = emptyList(),
                    debtLedger = emptyList(),
                )
            }
            memberRepository.getMemberDetail(memberId).fold(
                onSuccess = { detail ->
                    _uiState.update { it.copy(selectedMemberDetail = detail, isLoadingDetail = false) }
                    loadWalletLedger(memberId)
                    loadDebtLedger(memberId)
                    loadBiometrics(memberId)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoadingDetail = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    private fun loadWalletLedger(memberId: String) {
        viewModelScope.launch {
            memberRepository.getWalletLedger(memberId, page = 1, pageSize = 15).onSuccess { page ->
                _uiState.update { state ->
                    if (state.selectedMemberDetail?.member?.id == memberId) {
                        state.copy(walletLedger = page.items)
                    } else {
                        state
                    }
                }
            }
        }
    }

    private fun loadDebtLedger(memberId: String) {
        viewModelScope.launch {
            memberRepository.getDebtLedger(memberId, page = 1, pageSize = 15).onSuccess { page ->
                _uiState.update { state ->
                    if (state.selectedMemberDetail?.member?.id == memberId) {
                        state.copy(debtLedger = page.items)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun clearSelectedMember() {
        _uiState.update {
            it.copy(
                selectedMemberDetail = null,
                walletLedger = emptyList(),
                debtLedger = emptyList(),
                biometrics = emptyList(),
                biometricErrorMessage = null,
                showEnrollBiometricDialog = false,
                biometricConsent = false,
                biometricTemplateInput = "",
                biometricQualityInput = "",
                biometricTemplateError = null,
            )
        }
    }

    fun loadBiometrics(memberId: String) {
        val repo = biometricRepository ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingBiometrics = true, biometricErrorMessage = null) }
            repo.listBiometrics(memberId).fold(
                onSuccess = { list ->
                    _uiState.update { state ->
                        if (state.selectedMemberDetail?.member?.id == memberId) {
                            state.copy(
                                biometrics = list,
                                isLoadingBiometrics = false,
                                biometricErrorMessage = null,
                            )
                        } else {
                            state.copy(isLoadingBiometrics = false, biometricErrorMessage = null)
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        if (state.selectedMemberDetail?.member?.id == memberId) {
                            state.copy(
                                isLoadingBiometrics = false,
                                biometricErrorMessage = err.toUserMessageFa(),
                            )
                        } else {
                            state.copy(isLoadingBiometrics = false)
                        }
                    }
                },
            )
        }
    }

    fun openEnrollBiometricDialog() {
        _uiState.update {
            it.copy(
                showEnrollBiometricDialog = true,
                biometricConsent = false,
                biometricType = BiometricType.FINGERPRINT,
                biometricProvider = BiometricProvider.LOCAL_USB,
                biometricTemplateInput = "",
                biometricQualityInput = "",
                biometricTemplateError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissEnrollBiometricDialog() {
        if (_uiState.value.isEnrollingBiometric) return
        _uiState.update { it.copy(showEnrollBiometricDialog = false, biometricTemplateError = null) }
    }

    fun onBiometricConsentChange(checked: Boolean) {
        _uiState.update { it.copy(biometricConsent = checked, errorMessage = null) }
    }

    fun onBiometricTypeChange(type: BiometricType) {
        _uiState.update { it.copy(biometricType = type, errorMessage = null) }
    }

    fun onBiometricProviderChange(provider: BiometricProvider) {
        _uiState.update { it.copy(biometricProvider = provider, errorMessage = null) }
    }

    fun onBiometricTemplateChange(value: String) {
        _uiState.update {
            it.copy(biometricTemplateInput = value, biometricTemplateError = null, errorMessage = null)
        }
    }

    fun onBiometricQualityChange(value: String) {
        _uiState.update { it.copy(biometricQualityInput = value, errorMessage = null) }
    }

    fun confirmEnrollBiometric() {
        val state = _uiState.value
        val repo = biometricRepository ?: return
        if (state.isEnrollingBiometric) return
        val memberId = state.selectedMemberDetail?.member?.id ?: return
        if (!state.biometricConsent) {
            _uiState.update { it.copy(biometricTemplateError = "رضایت عضو برای ثبت داده بیومتریک الزامی است.") }
            return
        }
        val template = state.biometricTemplateInput.trim()
        if (template.isEmpty()) {
            _uiState.update { it.copy(biometricTemplateError = "قالب بیومتریک رمزنگاری‌شده الزامی است.") }
            return
        }
        val qualityText = state.biometricQualityInput.trim()
        val quality = qualityText.toDoubleOrNull()
        if (qualityText.isNotEmpty() && (quality == null || quality < 0.0 || quality > 1.0)) {
            _uiState.update { it.copy(biometricTemplateError = "امتیاز کیفیت باید عددی بین ۰ تا ۱ باشد.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isEnrollingBiometric = true, errorMessage = null) }
            repo.enrollBiometric(
                memberId = memberId,
                request = BiometricEnrollRequest(
                    memberId = memberId,
                    type = state.biometricType,
                    provider = state.biometricProvider,
                    templateEncrypted = template,
                    qualityScore = quality,
                    consentGiven = true,
                ),
            ).fold(
                onSuccess = { created ->
                    _uiState.update { cur ->
                        cur.copy(
                            isEnrollingBiometric = false,
                            showEnrollBiometricDialog = false,
                            biometricTemplateInput = "",
                            biometricQualityInput = "",
                            biometricConsent = false,
                            biometricTemplateError = null,
                            biometrics = cur.biometrics.filterNot { it.id == created.id } + created,
                            biometricErrorMessage = null,
                            successMessage = "داده بیومتریک جدید برای ${cur.selectedMemberDetail?.member?.fullName ?: "عضو"} ثبت شد.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isEnrollingBiometric = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun revokeBiometric(credentialId: String) {
        val state = _uiState.value
        val repo = biometricRepository ?: return
        if (state.revokingBiometricId != null) return
        val memberId = state.selectedMemberDetail?.member?.id ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(revokingBiometricId = credentialId, errorMessage = null) }
            repo.revokeBiometric(memberId, credentialId).fold(
                onSuccess = { revoked ->
                    _uiState.update { cur ->
                        cur.copy(
                            revokingBiometricId = null,
                            biometrics = cur.biometrics.filterNot { it.id == revoked.id },
                            biometricErrorMessage = null,
                            successMessage = "داده بیومتریک حذف شد.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(revokingBiometricId = null, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun openCreateMemberDialog() {
        _uiState.update {
            it.copy(
                showMemberDialog = true,
                editingMember = null,
                formFullName = "",
                formMobile = "",
                formNationalCode = "",
                formNotes = "",
                formCreditDebtLimit = "0",
                formIsActive = true,
                formFullNameError = null,
                formMobileError = null,
                formNationalCodeError = null,
                errorMessage = null,
            )
        }
    }

    fun openEditMemberDialog(member: Member) {
        _uiState.update {
            it.copy(
                showMemberDialog = true,
                editingMember = member,
                formFullName = member.fullName,
                formMobile = member.mobile,
                formNationalCode = member.nationalCode ?: "",
                formNotes = member.notes,
                formCreditDebtLimit = member.creditDebtLimitToman.toString(),
                formIsActive = member.isActive,
                formFullNameError = null,
                formMobileError = null,
                formNationalCodeError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissMemberDialog() {
        _uiState.update { it.copy(showMemberDialog = false, editingMember = null) }
    }

    fun updateMemberForm(
        fullName: String? = null,
        mobile: String? = null,
        nationalCode: String? = null,
        notes: String? = null,
        creditDebtLimit: String? = null,
        isActive: Boolean? = null,
    ) {
        _uiState.update { state ->
            state.copy(
                formFullName = fullName ?: state.formFullName,
                formMobile = mobile?.let { IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() }.take(11) }
                    ?: state.formMobile,
                formNationalCode = nationalCode?.let { IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() }.take(10) }
                    ?: state.formNationalCode,
                formNotes = notes ?: state.formNotes,
                formCreditDebtLimit = creditDebtLimit?.let { IranianInputValidator.normalizeDigits(it).filter { ch -> ch.isDigit() } }
                    ?: state.formCreditDebtLimit,
                formIsActive = isActive ?: state.formIsActive,
                formFullNameError = if (fullName != null) null else state.formFullNameError,
                formMobileError = if (mobile != null) null else state.formMobileError,
                formNationalCodeError = if (nationalCode != null) null else state.formNationalCodeError,
            )
        }
    }

    fun saveMember(actorRole: StaffRole) {
        val state = _uiState.value
        if (state.isSaving) return
        val fullName = state.formFullName.trim()
        val mobile = IranianInputValidator.normalizeDigits(state.formMobile.trim())
        val nationalCode = IranianInputValidator.normalizeDigits(state.formNationalCode.trim())

        val nameErr = if (fullName.isEmpty()) "نام و نام خانوادگی عضو الزامی است." else null
        val mobileErr = if (!IranianInputValidator.isValidMobile(mobile)) {
            "شماره موبایل معتبر ۱۱ رقمی (مثلاً ۰۹۱۲۳۴۵۶۷۸۹) وارد کنید."
        } else null
        val natErr = if (nationalCode.isNotEmpty() && (nationalCode.length != 10 || nationalCode.any { it !in '0'..'9' })) {
            "کد ملی باید ۱۰ رقم باشد."
        } else null

        if (nameErr != null || mobileErr != null || natErr != null) {
            _uiState.update {
                it.copy(
                    formFullNameError = nameErr,
                    formMobileError = mobileErr,
                    formNationalCodeError = natErr,
                )
            }
            return
        }

        val debtLimit = state.formCreditDebtLimit.toLongOrNull() ?: 0L
        val canManageCreditOrStatus = RbacPolicy.hasPermission(actorRole, Permission.APPROVE_CREDIT_OR_BONUS)

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            val editing = state.editingMember
            val result = if (editing == null) {
                memberRepository.createMember(
                    request = CreateMemberRequest(
                        fullName = fullName,
                        mobile = mobile,
                        nationalCode = nationalCode.ifEmpty { null },
                        notes = state.formNotes.trim(),
                        creditDebtLimitToman = if (canManageCreditOrStatus) debtLimit else 0L,
                    ),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                )
            } else {
                memberRepository.updateMember(
                    memberId = editing.id,
                    request = UpdateMemberRequest(
                        fullName = fullName,
                        mobile = mobile,
                        nationalCode = nationalCode.ifEmpty { null },
                        notes = state.formNotes.trim(),
                        creditDebtLimitToman = if (canManageCreditOrStatus) debtLimit else null,
                        isActive = if (canManageCreditOrStatus) state.formIsActive else null,
                    ),
                    idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
                )
            }

            result.fold(
                onSuccess = { detail ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            showMemberDialog = false,
                            editingMember = null,
                            selectedMemberDetail = detail,
                            successMessage = "اطلاعات ${detail.member.fullName} ذخیره شد.",
                        )
                    }
                    loadMembers()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun openSellSubscriptionDialog() {
        _uiState.update {
            it.copy(
                showSellSubDialog = true,
                selectedPaymentChannel = PaymentChannel.CASH,
                discountInput = "0",
                discountError = null,
                errorMessage = null,
            )
        }
        viewModelScope.launch {
            subscriptionRepository.listPlans(activeOnly = true).fold(
                onSuccess = { plans ->
                    _uiState.update {
                        it.copy(
                            activePlans = plans,
                            selectedPlanId = it.selectedPlanId?.takeIf { id -> plans.any { p -> p.id == id } }
                                ?: plans.firstOrNull()?.id,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.toUserMessageFa()) }
                },
            )
        }
    }

    fun dismissSellSubDialog() {
        _uiState.update { it.copy(showSellSubDialog = false) }
    }

    fun onSelectPlan(planId: String) {
        _uiState.update { it.copy(selectedPlanId = planId, discountError = null) }
    }

    fun onSelectPaymentChannel(channel: PaymentChannel) {
        _uiState.update { it.copy(selectedPaymentChannel = channel) }
    }

    fun onDiscountChange(value: String) {
        val normalized = IranianInputValidator.normalizeDigits(value).filter { it.isDigit() }
        _uiState.update { it.copy(discountInput = normalized, discountError = null) }
    }

    fun confirmSellSubscription(onShiftUpdated: () -> Unit = {}) {
        val state = _uiState.value
        if (state.isSaving) return
        val memberId = state.selectedMemberDetail?.member?.id ?: return
        val plan = state.activePlans.firstOrNull { it.id == state.selectedPlanId }
        if (plan == null) {
            _uiState.update { it.copy(errorMessage = "لطفاً یک پلن اشتراک انتخاب کنید.") }
            return
        }
        val discount = state.discountInput.toLongOrNull() ?: 0L
        if (discount < 0L || discount > plan.priceToman) {
            _uiState.update { it.copy(discountError = "مبلغ تخفیف نمی‌تواند بیشتر از قیمت پلن باشد.") }
            return
        }
        val payable = plan.priceToman - discount
        val payments = if (payable > 0L) {
            listOf(PaymentSplitDto(channel = state.selectedPaymentChannel, amountToman = payable))
        } else {
            emptyList()
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            subscriptionRepository.createSubscription(
                request = CreateSubscriptionRequest(
                    memberId = memberId,
                    planId = plan.id,
                    discountToman = discount,
                    payments = payments,
                ),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { resp ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            showSellSubDialog = false,
                            successMessage = "اشتراک ${resp.subscription.planTitleSnapshot} ثبت شد (فاکتور ${resp.invoice.invoiceNumber}).",
                        )
                    }
                    selectMember(memberId)
                    loadMembers()
                    onShiftUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            showSellSubDialog = false,
                            errorMessage = err.toUserMessageFa(),
                        )
                    }
                },
            )
        }
    }

    fun openFreezeDialog(sub: Subscription) {
        _uiState.update {
            it.copy(
                freezeTargetSub = sub,
                freezeDaysInput = "5",
                freezeReasonInput = "",
                freezeDaysError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissFreezeDialog() {
        _uiState.update { it.copy(freezeTargetSub = null, freezeDaysError = null) }
    }

    fun onFreezeDaysChange(value: String) {
        val normalized = IranianInputValidator.normalizeDigits(value).filter { it.isDigit() }
        _uiState.update { it.copy(freezeDaysInput = normalized, freezeDaysError = null) }
    }

    fun onFreezeReasonChange(value: String) {
        _uiState.update { it.copy(freezeReasonInput = value) }
    }

    fun confirmFreeze() {
        val state = _uiState.value
        if (state.isSaving) return
        val sub = state.freezeTargetSub ?: return
        val days = state.freezeDaysInput.toIntOrNull()
        val remainingQuota = (sub.maxFreezeDays - sub.usedFreezeDays).coerceAtLeast(0)
        if (days == null || days <= 0) {
            _uiState.update { it.copy(freezeDaysError = "تعداد روز فریز باید بیشتر از صفر باشد.") }
            return
        }
        if (days > remainingQuota) {
            _uiState.update { it.copy(freezeDaysError = "حداکثر سهمیه فریز باقی‌مانده ${remainingQuota.formatFa()} روز است.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            subscriptionRepository.freezeSubscription(
                subscriptionId = sub.id,
                request = FreezeSubscriptionRequest(days = days, reason = state.freezeReasonInput.trim()),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            freezeTargetSub = null,
                            successMessage = "اشتراک به مدت ${days.formatFa()} روز فریز شد.",
                        )
                    }
                    selectMember(sub.memberId)
                    loadMembers()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            freezeTargetSub = null,
                            errorMessage = err.toUserMessageFa(),
                        )
                    }
                },
            )
        }
    }

    fun unfreezeSubscription(sub: Subscription) {
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            subscriptionRepository.unfreezeSubscription(
                subscriptionId = sub.id,
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            successMessage = "اشتراک از حالت فریز خارج شد و تاریخ اعتبار به‌روزرسانی گردید.",
                        )
                    }
                    selectMember(sub.memberId)
                    loadMembers()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun openTopUpDialog() {
        _uiState.update {
            it.copy(
                showTopUpDialog = true,
                topUpAmountInput = "",
                topUpBonusInput = "0",
                topUpChannel = PaymentChannel.CASH,
                topUpNoteInput = "",
                topUpAmountError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissTopUpDialog() {
        _uiState.update { it.copy(showTopUpDialog = false) }
    }

    fun onTopUpAmountChange(value: String) {
        val normalized = IranianInputValidator.normalizeDigits(value).filter { it.isDigit() }
        _uiState.update { it.copy(topUpAmountInput = normalized, topUpAmountError = null) }
    }

    fun onTopUpBonusChange(value: String) {
        val normalized = IranianInputValidator.normalizeDigits(value).filter { it.isDigit() }
        _uiState.update { it.copy(topUpBonusInput = normalized) }
    }

    fun onTopUpChannelChange(channel: PaymentChannel) {
        _uiState.update { it.copy(topUpChannel = channel) }
    }

    fun onTopUpNoteChange(value: String) {
        _uiState.update { it.copy(topUpNoteInput = value) }
    }

    fun confirmWalletTopUp(actorRole: StaffRole, onShiftUpdated: () -> Unit = {}) {
        val state = _uiState.value
        if (state.isSaving) return
        val member = state.selectedMemberDetail?.member ?: return
        val amount = state.topUpAmountInput.toLongOrNull()
        if (amount == null || amount <= 0L) {
            _uiState.update { it.copy(topUpAmountError = "مبلغ شارژ باید بیشتر از صفر باشد.") }
            return
        }
        val canBonus = RbacPolicy.hasPermission(actorRole, Permission.APPROVE_CREDIT_OR_BONUS)
        val bonus = if (canBonus) (state.topUpBonusInput.toLongOrNull() ?: 0L) else 0L

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            memberRepository.topUpWallet(
                memberId = member.id,
                request = WalletTopUpRequest(
                    amountToman = amount,
                    bonusToman = bonus,
                    paymentChannel = state.topUpChannel,
                    note = state.topUpNoteInput.trim(),
                ),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { resp ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            showTopUpDialog = false,
                            successMessage = "کیف پول ${member.fullName} شارژ شد (فاکتور ${resp.invoice.invoiceNumber}).",
                        )
                    }
                    selectMember(member.id)
                    loadMembers()
                    onShiftUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun openSettleDebtDialog() {
        val currentDebt = _uiState.value.selectedMemberDetail?.member?.debtBalanceToman ?: 0L
        _uiState.update {
            it.copy(
                showSettleDebtDialog = true,
                settleDebtAmountInput = if (currentDebt > 0L) currentDebt.toString() else "",
                settleDebtChannel = PaymentChannel.CASH,
                settleDebtNoteInput = "",
                settleDebtAmountError = null,
                errorMessage = null,
            )
        }
    }

    fun dismissSettleDebtDialog() {
        _uiState.update { it.copy(showSettleDebtDialog = false) }
    }

    fun onSettleDebtAmountChange(value: String) {
        val normalized = IranianInputValidator.normalizeDigits(value).filter { it.isDigit() }
        _uiState.update { it.copy(settleDebtAmountInput = normalized, settleDebtAmountError = null) }
    }

    fun onSettleDebtChannelChange(channel: PaymentChannel) {
        _uiState.update { it.copy(settleDebtChannel = channel, settleDebtAmountError = null) }
    }

    fun onSettleDebtNoteChange(value: String) {
        _uiState.update { it.copy(settleDebtNoteInput = value) }
    }

    fun confirmSettleDebt(onShiftUpdated: () -> Unit = {}) {
        val state = _uiState.value
        if (state.isSaving) return
        val member = state.selectedMemberDetail?.member ?: return
        val amount = state.settleDebtAmountInput.toLongOrNull()
        if (amount == null || amount <= 0L) {
            _uiState.update { it.copy(settleDebtAmountError = "مبلغ تسویه باید بیشتر از صفر باشد.") }
            return
        }
        if (amount > member.debtBalanceToman) {
            _uiState.update {
                it.copy(settleDebtAmountError = "مبلغ تسویه نمی‌تواند بیشتر از بدهی فعلی (${member.debtBalanceToman.formatToman()}) باشد.")
            }
            return
        }
        if (state.settleDebtChannel == PaymentChannel.WALLET_DEDUCT && amount > member.walletBalanceToman) {
            _uiState.update {
                it.copy(settleDebtAmountError = "موجودی کیف پول (${member.walletBalanceToman.formatToman()}) برای این تسویه کافی نیست.")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            memberRepository.settleDebt(
                memberId = member.id,
                request = DebtSettlementRequest(
                    amountToman = amount,
                    channel = state.settleDebtChannel,
                    note = state.settleDebtNoteInput.trim(),
                ),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { resp ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            showSettleDebtDialog = false,
                            successMessage = "بدهی ${resp.member.fullName} به مبلغ ${amount.formatToman()} تسویه شد.",
                        )
                    }
                    selectMember(member.id)
                    loadMembers()
                    onShiftUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }
}
