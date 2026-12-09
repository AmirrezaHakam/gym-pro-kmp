package com.gympro.app.feature.shift

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.platform.saveCsvReport
import com.gympro.app.ui.format.formatToman
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.domain.calendar.JalaliCalendar
import com.gympro.domain.dto.CloseShiftRequest
import com.gympro.domain.dto.CreateExpenseRequest
import com.gympro.domain.dto.FinancialSummaryReportDto
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.ShiftSummaryDto
import com.gympro.domain.model.CashLedgerEntry
import com.gympro.domain.model.Expense
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.repository.ExpenseRepository
import com.gympro.domain.repository.ReportRepository
import com.gympro.domain.repository.ShiftRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

data class ShiftUiState(
    val currentShift: ShiftDetailDto? = null,
    val cashLedger: List<CashLedgerEntry> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val shiftHistory: List<ShiftSummaryDto> = emptyList(),
    val isLoading: Boolean = false,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    // Create expense dialog
    val showExpenseDialog: Boolean = false,
    val expenseTitle: String = "",
    val expenseCategory: ExpenseCategory = ExpenseCategory.SUPPLIES_RESTOCK,
    val expenseAmountInput: String = "",
    val expensePaidFrom: ExpensePaidFrom = ExpensePaidFrom.CASH_DRAWER,
    // Close shift reconciliation dialog
    val showCloseShiftDialog: Boolean = false,
    val countedCashInput: String = "",
    val actualCardInput: String = "",
    val closeShiftNotes: String = "",
    // Financial reports & Excel CSV exports
    val reportPeriodDays: Int = 30,
    val financialSummary: FinancialSummaryReportDto? = null,
    val isLoadingReport: Boolean = false,
    val isExportingCsv: Boolean = false,
    val lastCsvExportContent: String? = null,
    val lastCsvExportFilename: String? = null,
)

class ShiftViewModel(
    private val shiftRepository: ShiftRepository,
    private val expenseRepository: ExpenseRepository,
    private val reportRepository: ReportRepository? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ShiftUiState())
    val uiState: StateFlow<ShiftUiState> = _uiState.asStateFlow()

    private var lastCanViewPastShifts: Boolean = false

    fun loadAll(canViewPastShifts: Boolean) {
        lastCanViewPastShifts = canViewPastShifts
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val currentRes = shiftRepository.getCurrentShift()
            val current = currentRes.getOrNull()

            val ledgerRes = if (current != null) {
                shiftRepository.getShiftCashLedger(current.shift.id, page = 1, pageSize = 100)
            } else {
                null
            }
            val expensesRes = expenseRepository.listExpenses(
                shiftId = current?.shift?.id,
                page = 1,
                pageSize = 50,
            )
            val historyRes = if (canViewPastShifts) {
                shiftRepository.listShifts(page = 1, pageSize = 30)
            } else {
                null
            }

            val firstErr = currentRes.exceptionOrNull()
                ?: ledgerRes?.exceptionOrNull()
                ?: expensesRes.exceptionOrNull()
                ?: historyRes?.exceptionOrNull()

            _uiState.update { state ->
                state.copy(
                    currentShift = current,
                    cashLedger = if (current == null) emptyList() else ledgerRes?.getOrNull()?.items ?: state.cashLedger,
                    expenses = expensesRes.getOrNull()?.items ?: state.expenses,
                    shiftHistory = historyRes?.getOrNull()?.items ?: state.shiftHistory,
                    isLoading = false,
                    errorMessage = firstErr?.toUserMessageFa(),
                )
            }
        }
    }

    // --- Expense Dialog ---

    fun openExpenseDialog() {
        _uiState.update {
            it.copy(
                showExpenseDialog = true,
                expenseTitle = "",
                expenseCategory = ExpenseCategory.SUPPLIES_RESTOCK,
                expenseAmountInput = "",
                expensePaidFrom = ExpensePaidFrom.CASH_DRAWER,
                errorMessage = null,
            )
        }
    }

    fun dismissExpenseDialog() {
        _uiState.update { it.copy(showExpenseDialog = false) }
    }

    fun updateExpenseForm(
        title: String? = null,
        category: ExpenseCategory? = null,
        amountInput: String? = null,
        paidFrom: ExpensePaidFrom? = null,
    ) {
        _uiState.update { state ->
            state.copy(
                expenseTitle = title ?: state.expenseTitle,
                expenseCategory = category ?: state.expenseCategory,
                expenseAmountInput = amountInput?.filter { it.isDigit() } ?: state.expenseAmountInput,
                expensePaidFrom = paidFrom ?: state.expensePaidFrom,
            )
        }
    }

    fun submitExpense(onShiftChanged: () -> Unit) {
        val state = _uiState.value
        val title = state.expenseTitle.trim()
        val amount = state.expenseAmountInput.toLongOrNull()
        if (title.isEmpty() || amount == null || amount <= 0L) {
            _uiState.update { it.copy(errorMessage = "عنوان هزینه و مبلغ معتبر (بزرگ‌تر از صفر) را وارد کنید.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            expenseRepository.createExpense(
                request = CreateExpenseRequest(
                    title = title,
                    category = state.expenseCategory,
                    amountToman = amount,
                    paidFrom = state.expensePaidFrom,
                ),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { created ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            showExpenseDialog = false,
                            successMessage = "هزینه «${created.title}» (${created.amountToman.formatToman()}) ثبت شد.",
                        )
                    }
                    onShiftChanged()
                    loadAll(lastCanViewPastShifts)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSubmitting = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    // --- Close Shift Dialog ---

    fun openCloseShiftDialog() {
        val current = _uiState.value.currentShift
        val expectedCash = current?.liveExpectedCashToman ?: 0L
        val expectedCard = current?.shift?.expectedCardToman ?: 0L
        _uiState.update {
            it.copy(
                showCloseShiftDialog = true,
                countedCashInput = expectedCash.toString(),
                actualCardInput = expectedCard.toString(),
                closeShiftNotes = "",
                errorMessage = null,
            )
        }
    }

    fun dismissCloseShiftDialog() {
        _uiState.update { it.copy(showCloseShiftDialog = false) }
    }

    fun onCountedCashChange(value: String) {
        if (value.all { it.isDigit() }) {
            _uiState.update { it.copy(countedCashInput = value) }
        }
    }

    fun onActualCardChange(value: String) {
        if (value.all { it.isDigit() }) {
            _uiState.update { it.copy(actualCardInput = value) }
        }
    }

    fun onCloseShiftNotesChange(value: String) {
        _uiState.update { it.copy(closeShiftNotes = value) }
    }

    fun submitCloseShift(onShiftClosed: () -> Unit) {
        val state = _uiState.value
        val shift = state.currentShift ?: return
        val counted = state.countedCashInput.toLongOrNull()
        if (counted == null || counted < 0L) {
            _uiState.update { it.copy(errorMessage = "مبلغ شمارش‌شده صندوق معتبر نیست.") }
            return
        }
        val actualCard = state.actualCardInput.toLongOrNull()
        if (actualCard == null || actualCard < 0L) {
            _uiState.update { it.copy(errorMessage = "مبلغ گزارش کارتخوان معتبر نیست.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            shiftRepository.closeShift(
                shiftId = shift.shift.id,
                request = CloseShiftRequest(
                    actualCountedCashToman = counted,
                    actualCardToman = actualCard,
                    notes = state.closeShiftNotes.trim(),
                ),
                idempotencyKey = IdempotencyKeyGenerator.newUuidV4(),
            ).fold(
                onSuccess = { closed ->
                    val cashDisc = closed.shift.discrepancyToman
                    val cardDisc = closed.shift.cardDiscrepancyToman
                    val cashNote = when {
                        cashDisc == 0L -> "صندوق تراز"
                        cashDisc > 0L -> "اضافه صندوق ${cashDisc.formatToman()}"
                        else -> "کسری صندوق ${(-cashDisc).formatToman()}"
                    }
                    val cardNote = when {
                        cardDisc == 0L -> "کارتخوان تراز"
                        cardDisc > 0L -> "اضافه کارتخوان ${cardDisc.formatToman()}"
                        else -> "کسری کارتخوان ${(-cardDisc).formatToman()}"
                    }
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            showCloseShiftDialog = false,
                            successMessage = "شیفت «${closed.shift.title}» بسته شد ($cashNote، $cardNote).",
                        )
                    }
                    onShiftClosed()
                    loadAll(lastCanViewPastShifts)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSubmitting = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    // --- Financial Reports & Excel CSV Exports ---

    @OptIn(ExperimentalTime::class)
    private fun resolvePeriodRange(days: Int): Pair<Long?, Long?> {
        if (days == 30) return null to null
        val nowMs = Clock.System.now().toEpochMilliseconds()
        val offsetMs = JalaliCalendar.TEHRAN_OFFSET_MINUTES * 60_000L
        val msPerDay = 86_400_000L
        val localDayStart = ((nowMs + offsetMs) / msPerDay) * msPerDay - offsetMs
        val fromMs = if (days <= 1) localDayStart else localDayStart - (days - 1).toLong() * msPerDay
        return fromMs to nowMs
    }

    fun selectReportPeriod(days: Int) {
        _uiState.update { it.copy(reportPeriodDays = days) }
        loadFinancialReport(days)
    }

    fun loadFinancialReport(days: Int = _uiState.value.reportPeriodDays) {
        val repo = reportRepository ?: return
        val (fromMs, toMs) = resolvePeriodRange(days)
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingReport = true, errorMessage = null) }
            repo.getFinancialSummary(fromMs = fromMs, toMs = toMs).fold(
                onSuccess = { summary ->
                    _uiState.update { it.copy(financialSummary = summary, isLoadingReport = false) }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isLoadingReport = false, errorMessage = err.toUserMessageFa()) }
                },
            )
        }
    }

    fun exportFinancialCsv() {
        val repo = reportRepository ?: return
        val days = _uiState.value.reportPeriodDays
        val (fromMs, toMs) = resolvePeriodRange(days)
        val filename = "gympro-financial-summary-${days}d.csv"
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingCsv = true, errorMessage = null) }
            repo.exportFinancialCsv(fromMs = fromMs, toMs = toMs).fold(
                onSuccess = { csv ->
                    saveCsvReport(filename, csv).fold(
                        onSuccess = { savedTarget ->
                            _uiState.update {
                                it.copy(
                                    isExportingCsv = false,
                                    lastCsvExportContent = csv,
                                    lastCsvExportFilename = filename,
                                    successMessage = "خروجی اکسل خلاصه مالی ذخیره/دانلود شد ($savedTarget).",
                                )
                            }
                        },
                        onFailure = { err ->
                            _uiState.update {
                                it.copy(
                                    isExportingCsv = false,
                                    lastCsvExportContent = csv,
                                    lastCsvExportFilename = filename,
                                    errorMessage = err.toUserMessageFa(),
                                )
                            }
                        },
                    )
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isExportingCsv = false, errorMessage = err.toUserMessageFa()) }
                },
            )
        }
    }

    fun exportInvoicesCsv() {
        val repo = reportRepository ?: return
        val days = _uiState.value.reportPeriodDays
        val (fromMs, toMs) = resolvePeriodRange(days)
        val filename = "gympro-invoices-${days}d.csv"
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingCsv = true, errorMessage = null) }
            repo.exportInvoicesCsv(fromMs = fromMs, toMs = toMs).fold(
                onSuccess = { csv ->
                    saveCsvReport(filename, csv).fold(
                        onSuccess = { savedTarget ->
                            _uiState.update {
                                it.copy(
                                    isExportingCsv = false,
                                    lastCsvExportContent = csv,
                                    lastCsvExportFilename = filename,
                                    successMessage = "خروجی اکسل فاکتورها ذخیره/دانلود شد ($savedTarget).",
                                )
                            }
                        },
                        onFailure = { err ->
                            _uiState.update {
                                it.copy(
                                    isExportingCsv = false,
                                    lastCsvExportContent = csv,
                                    lastCsvExportFilename = filename,
                                    errorMessage = err.toUserMessageFa(),
                                )
                            }
                        },
                    )
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isExportingCsv = false, errorMessage = err.toUserMessageFa()) }
                },
            )
        }
    }

    fun markCsvCopied() {
        val name = _uiState.value.lastCsvExportFilename ?: "CSV"
        _uiState.update { it.copy(successMessage = "محتوای فایل $name در حافظه کلیپ‌بورد کپی شد.") }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }
}
