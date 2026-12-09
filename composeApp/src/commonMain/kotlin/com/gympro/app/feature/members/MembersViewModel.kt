package com.gympro.app.feature.members

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.DebtSettlementRequest
import com.gympro.domain.dto.FreezeSubscriptionRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.MemberSummaryDto
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.dto.UpdateMemberRequest
import com.gympro.domain.dto.WalletTopUpRequest
import com.gympro.domain.model.DebtLedgerEntry
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.Subscription
import com.gympro.domain.model.WalletLedgerEntry
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy
import com.gympro.domain.repository.MemberRepository
import com.gympro.domain.repository.SubscriptionRepository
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
    // Sell Subscription dialog
    val showSellSubDialog: Boolean = false,
    val activePlans: List<MembershipPlan> = emptyList(),
    val selectedPlanId: String? = null,
    val selectedPaymentChannel: PaymentChannel = PaymentChannel.CASH,
    val discountInput: String = "0",
    // Freeze dialog
    val freezeTargetSub: Subscription? = null,
    val freezeDaysInput: String = "5",
    val freezeReasonInput: String = "",
    // Wallet & top-up dialog
    val walletLedger: List<WalletLedgerEntry> = emptyList(),
    val debtLedger: List<DebtLedgerEntry> = emptyList(),
    val showTopUpDialog: Boolean = false,
    val topUpAmountInput: String = "",
    val topUpBonusInput: String = "0",
    val topUpChannel: PaymentChannel = PaymentChannel.CASH,
    val topUpNoteInput: String = "",
    // Debt settlement dialog
    val showSettleDebtDialog: Boolean = false,
    val settleDebtAmountInput: String = "",
    val settleDebtChannel: PaymentChannel = PaymentChannel.CASH,
    val settleDebtNoteInput: String = "",
)

class MembersViewModel(
    private val memberRepository: MemberRepository,
    private val subscriptionRepository: SubscriptionRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(MembersUiState())
    val uiState: StateFlow<MembersUiState> = _uiState.asStateFlow()

    fun loadMembers() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingList = true, errorMessage = null) }
            memberRepository.searchMembers(query = _uiState.value.searchQuery, page = 1, pageSize = 50).fold(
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
    }

    fun onSearchQueryChange(q: String) {
        _uiState.update { it.copy(searchQuery = q) }
        loadMembers()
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
                formMobile = mobile ?: state.formMobile,
                formNationalCode = nationalCode ?: state.formNationalCode,
                formNotes = notes ?: state.formNotes,
                formCreditDebtLimit = creditDebtLimit?.filter { it.isDigit() } ?: state.formCreditDebtLimit,
                formIsActive = isActive ?: state.formIsActive,
            )
        }
    }

    fun saveMember(actorRole: StaffRole) {
        val state = _uiState.value
        val fullName = state.formFullName.trim()
        val mobile = state.formMobile.trim()
        if (fullName.isEmpty() || mobile.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "نام کامل و شماره موبایل عضو الزامی است.") }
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
                        nationalCode = state.formNationalCode.trim().ifEmpty { null },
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
                        nationalCode = state.formNationalCode.trim().ifEmpty { null },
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
        _uiState.update { it.copy(selectedPlanId = planId) }
    }

    fun onSelectPaymentChannel(channel: PaymentChannel) {
        _uiState.update { it.copy(selectedPaymentChannel = channel) }
    }

    fun onDiscountChange(value: String) {
        if (value.all { it.isDigit() }) {
            _uiState.update { it.copy(discountInput = value) }
        }
    }

    fun confirmSellSubscription(onShiftUpdated: () -> Unit = {}) {
        val state = _uiState.value
        val memberId = state.selectedMemberDetail?.member?.id ?: return
        val plan = state.activePlans.firstOrNull { it.id == state.selectedPlanId }
        if (plan == null) {
            _uiState.update { it.copy(errorMessage = "لطفاً یک پلن اشتراک انتخاب کنید.") }
            return
        }
        val discount = state.discountInput.toLongOrNull() ?: 0L
        if (discount < 0L || discount > plan.priceToman) {
            _uiState.update { it.copy(errorMessage = "مبلغ تخفیف نمی‌تواند بیشتر از قیمت پلن باشد.") }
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
                errorMessage = null,
            )
        }
    }

    fun dismissFreezeDialog() {
        _uiState.update { it.copy(freezeTargetSub = null) }
    }

    fun onFreezeDaysChange(value: String) {
        if (value.all { it.isDigit() }) {
            _uiState.update { it.copy(freezeDaysInput = value) }
        }
    }

    fun onFreezeReasonChange(value: String) {
        _uiState.update { it.copy(freezeReasonInput = value) }
    }

    fun confirmFreeze() {
        val state = _uiState.value
        val sub = state.freezeTargetSub ?: return
        val days = state.freezeDaysInput.toIntOrNull()
        if (days == null || days <= 0) {
            _uiState.update { it.copy(errorMessage = "تعداد روز فریز باید بیشتر از صفر باشد.") }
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
                            successMessage = "اشتراک به مدت $days روز فریز شد.",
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
                errorMessage = null,
            )
        }
    }

    fun dismissTopUpDialog() {
        _uiState.update { it.copy(showTopUpDialog = false) }
    }

    fun onTopUpAmountChange(value: String) {
        if (value.all { it.isDigit() }) {
            _uiState.update { it.copy(topUpAmountInput = value) }
        }
    }

    fun onTopUpBonusChange(value: String) {
        if (value.all { it.isDigit() }) {
            _uiState.update { it.copy(topUpBonusInput = value) }
        }
    }

    fun onTopUpChannelChange(channel: PaymentChannel) {
        _uiState.update { it.copy(topUpChannel = channel) }
    }

    fun onTopUpNoteChange(value: String) {
        _uiState.update { it.copy(topUpNoteInput = value) }
    }

    fun confirmWalletTopUp(actorRole: StaffRole, onShiftUpdated: () -> Unit = {}) {
        val state = _uiState.value
        val member = state.selectedMemberDetail?.member ?: return
        val amount = state.topUpAmountInput.toLongOrNull()
        if (amount == null || amount <= 0L) {
            _uiState.update { it.copy(errorMessage = "مبلغ شارژ باید بیشتر از صفر باشد.") }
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
                errorMessage = null,
            )
        }
    }

    fun dismissSettleDebtDialog() {
        _uiState.update { it.copy(showSettleDebtDialog = false) }
    }

    fun onSettleDebtAmountChange(value: String) {
        if (value.all { it.isDigit() }) {
            _uiState.update { it.copy(settleDebtAmountInput = value) }
        }
    }

    fun onSettleDebtChannelChange(channel: PaymentChannel) {
        _uiState.update { it.copy(settleDebtChannel = channel) }
    }

    fun onSettleDebtNoteChange(value: String) {
        _uiState.update { it.copy(settleDebtNoteInput = value) }
    }

    fun confirmSettleDebt(onShiftUpdated: () -> Unit = {}) {
        val state = _uiState.value
        val member = state.selectedMemberDetail?.member ?: return
        val amount = state.settleDebtAmountInput.toLongOrNull()
        if (amount == null || amount <= 0L) {
            _uiState.update { it.copy(errorMessage = "مبلغ تسویه باید بیشتر از صفر باشد.") }
            return
        }
        if (amount > member.debtBalanceToman) {
            _uiState.update {
                it.copy(errorMessage = "مبلغ تسویه نمی‌تواند بیشتر از بدهی فعلی (${member.debtBalanceToman.formatToman()}) باشد.")
            }
            return
        }
        if (state.settleDebtChannel == PaymentChannel.WALLET_DEDUCT && amount > member.walletBalanceToman) {
            _uiState.update {
                it.copy(errorMessage = "موجودی کیف پول (${member.walletBalanceToman.formatToman()}) برای این تسویه کافی نیست.")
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
