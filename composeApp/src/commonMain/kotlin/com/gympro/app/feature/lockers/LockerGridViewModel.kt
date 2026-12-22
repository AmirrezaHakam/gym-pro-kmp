package com.gympro.app.feature.lockers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.remote.ApiException
import com.gympro.domain.dto.LockerCreateRequest
import com.gympro.domain.dto.LockerGender
import com.gympro.domain.dto.LockerStatus
import com.gympro.domain.dto.LockerUpdateRequest
import com.gympro.domain.dto.LockerViewDto
import com.gympro.domain.repository.GateAndLockerRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LockerGridUiState(
    val lockers: List<LockerViewDto> = emptyList(),
    val statusFilter: LockerStatus? = null,
    val genderFilter: LockerGender? = null,
    val zoneFilter: String? = null,
    val isLoading: Boolean = false,
    val isMutating: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val selectedLocker: LockerViewDto? = null,
    val showAddDialog: Boolean = false,
    val addNumber: String = "",
    val addZone: String = "MAIN",
    val addGender: LockerGender = LockerGender.ANY,
    val addNumberError: String? = null,
) {
    val zones: List<String>
        get() = lockers.map { it.zone }.filter { it.isNotBlank() }.distinct().sorted()

    val filteredLockers: List<LockerViewDto>
        get() = lockers.filter { locker ->
            (statusFilter == null || locker.status == statusFilter) &&
                (genderFilter == null || locker.gender == genderFilter) &&
                (zoneFilter == null || locker.zone.equals(zoneFilter, ignoreCase = true))
        }
}

class LockerGridViewModel(
    private val gateAndLockerRepository: GateAndLockerRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LockerGridUiState())
    val uiState: StateFlow<LockerGridUiState> = _uiState.asStateFlow()

    fun loadLockers() {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            gateAndLockerRepository.listLockers().fold(
                onSuccess = { list ->
                    _uiState.update { state ->
                        state.copy(
                            lockers = list,
                            isLoading = false,
                            selectedLocker = state.selectedLocker?.let { selected ->
                                list.firstOrNull { it.id == selected.id }
                            },
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.toUserMessageFa()) }
                },
            )
        }
    }

    fun onStatusFilterChange(status: LockerStatus?) {
        _uiState.update { it.copy(statusFilter = status) }
    }

    fun onGenderFilterChange(gender: LockerGender?) {
        _uiState.update { it.copy(genderFilter = gender) }
    }

    fun onZoneFilterChange(zone: String?) {
        _uiState.update { it.copy(zoneFilter = zone?.takeIf { it.isNotBlank() }) }
    }

    fun selectLocker(locker: LockerViewDto) {
        _uiState.update { it.copy(selectedLocker = locker, errorMessage = null) }
    }

    fun dismissLockerDetail() {
        _uiState.update { it.copy(selectedLocker = null) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }

    fun forceReleaseSelected() {
        val state = _uiState.value
        if (state.isMutating) return
        val target = state.selectedLocker ?: return
        if (target.status != LockerStatus.OCCUPIED) return

        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null, successMessage = null) }
            gateAndLockerRepository.forceReleaseLocker(target.id).fold(
                onSuccess = { released ->
                    _uiState.update { cur ->
                        cur.copy(
                            isMutating = false,
                            lockers = cur.lockers.replaceLocker(released),
                            selectedLocker = released,
                            successMessage = "کمد ${released.number} به‌صورت دستی آزاد شد.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isMutating = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun toggleMaintenance(locker: LockerViewDto) {
        if (_uiState.value.isMutating) return
        if (locker.status == LockerStatus.OCCUPIED) return
        val targetStatus = if (locker.status == LockerStatus.MAINTENANCE) {
            LockerStatus.AVAILABLE
        } else {
            LockerStatus.MAINTENANCE
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutating = true,
                    errorMessage = null,
                    successMessage = null,
                    selectedLocker = if (it.selectedLocker?.id == locker.id) locker else it.selectedLocker,
                )
            }
            gateAndLockerRepository.updateLocker(
                lockerId = locker.id,
                request = LockerUpdateRequest(status = targetStatus),
            ).fold(
                onSuccess = { updated ->
                    _uiState.update { cur ->
                        cur.copy(
                            isMutating = false,
                            lockers = cur.lockers.replaceLocker(updated),
                            selectedLocker = if (cur.selectedLocker?.id == updated.id) updated else cur.selectedLocker,
                            successMessage = if (updated.status == LockerStatus.MAINTENANCE) {
                                "کمد ${updated.number} به حالت تعمیرات منتقل شد."
                            } else {
                                "کمد ${updated.number} به حالت آزاد برگشت."
                            },
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isMutating = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }

    fun openAddDialog() {
        _uiState.update {
            it.copy(
                showAddDialog = true,
                addNumber = "",
                addZone = "MAIN",
                addGender = LockerGender.ANY,
                addNumberError = null,
                errorMessage = null,
                successMessage = null,
            )
        }
    }

    fun dismissAddDialog() {
        if (_uiState.value.isMutating) return
        _uiState.update { it.copy(showAddDialog = false, addNumberError = null, errorMessage = null) }
    }

    fun onAddNumberChange(value: String) {
        _uiState.update { it.copy(addNumber = value, addNumberError = null) }
    }

    fun onAddZoneChange(value: String) {
        _uiState.update { it.copy(addZone = value) }
    }

    fun onAddGenderChange(gender: LockerGender) {
        _uiState.update { it.copy(addGender = gender) }
    }

    fun confirmAddLocker() {
        val state = _uiState.value
        if (state.isMutating) return
        val number = state.addNumber.trim()
        if (number.isEmpty()) {
            _uiState.update { it.copy(addNumberError = "شماره کمد الزامی است.") }
            return
        }
        val zone = state.addZone.trim().ifEmpty { "MAIN" }

        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null, successMessage = null) }
            gateAndLockerRepository.createLocker(
                LockerCreateRequest(number = number, gender = state.addGender, zone = zone),
            ).fold(
                onSuccess = { created ->
                    _uiState.update { cur ->
                        cur.copy(
                            isMutating = false,
                            showAddDialog = false,
                            addNumber = "",
                            addNumberError = null,
                            lockers = (cur.lockers.filterNot { it.id == created.id } + created)
                                .sortedBy { it.number },
                            successMessage = "کمد ${created.number} با موفقیت اضافه شد.",
                        )
                    }
                },
                onFailure = { err ->
                    val isDuplicate = (err is ApiException && err.code == "LOCKER_EXISTS") ||
                        (err is ApiException && err.httpStatus == 409)
                    _uiState.update {
                        if (isDuplicate) {
                            it.copy(
                                isMutating = false,
                                addNumberError = "کمدی با این شماره قبلاً ثبت شده است.",
                            )
                        } else {
                            it.copy(isMutating = false, errorMessage = err.toUserMessageFa())
                        }
                    }
                },
            )
        }
    }
}

private fun List<LockerViewDto>.replaceLocker(updated: LockerViewDto): List<LockerViewDto> =
    map { if (it.id == updated.id) updated else it }
