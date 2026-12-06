package com.gympro.app.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.remote.ApiException
import com.gympro.data.repository.AuthRepositoryImpl
import com.gympro.data.storage.AppConfigStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val identifier: String = "",
    val password: String = "",
    val serverUrl: String = "",
    val showServerConfig: Boolean = false,
    val isDemoMode: Boolean = false,
    val isLoading: Boolean = false,
    val rateLimitSecondsRemaining: Int = 0,
    val errorMessage: String? = null,
)

class AuthViewModel(
    private val authRepository: AuthRepositoryImpl,
    private val appConfigStore: AppConfigStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LoginUiState(serverUrl = appConfigStore.getServerBaseUrl())
    )
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var countdownJob: Job? = null

    init {
        refreshSystemInfo()
    }

    fun refreshSystemInfo() {
        viewModelScope.launch {
            authRepository.getSystemInfo().onSuccess { info ->
                _uiState.update { it.copy(isDemoMode = info.demoMode) }
            }
        }
    }

    fun onIdentifierChange(value: String) {
        _uiState.update { it.copy(identifier = value, errorMessage = null) }
    }

    fun onPasswordChange(value: String) {
        _uiState.update { it.copy(password = value, errorMessage = null) }
    }

    fun onServerUrlChange(value: String) {
        _uiState.update { it.copy(serverUrl = value, errorMessage = null) }
    }

    fun toggleServerConfig() {
        _uiState.update { it.copy(showServerConfig = !it.showServerConfig) }
    }

    private fun startCountdown(seconds: Int) {
        if (seconds <= 0) return
        countdownJob?.cancel()
        _uiState.update { it.copy(rateLimitSecondsRemaining = seconds) }
        countdownJob = viewModelScope.launch {
            var remaining = seconds
            while (remaining > 0) {
                delay(1_000L)
                remaining -= 1
                _uiState.update { it.copy(rateLimitSecondsRemaining = remaining) }
            }
        }
    }

    fun login() {
        val state = _uiState.value
        if (state.rateLimitSecondsRemaining > 0) return

        val id = state.identifier.trim()
        val pass = state.password
        if (id.isEmpty() || pass.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "نام کاربری و رمز عبور را وارد کنید.") }
            return
        }

        appConfigStore.setServerBaseUrl(state.serverUrl)
        _uiState.update {
            it.copy(
                serverUrl = appConfigStore.getServerBaseUrl(),
                isLoading = true,
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            authRepository.getSystemInfo().onSuccess { info ->
                _uiState.update { it.copy(isDemoMode = info.demoMode) }
            }
            val result = authRepository.login(
                identifier = id,
                password = pass,
                deviceId = authRepository.defaultDeviceId(),
                deviceName = authRepository.defaultDeviceName(),
            )
            result.fold(
                onSuccess = {
                    countdownJob?.cancel()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            password = "",
                            rateLimitSecondsRemaining = 0,
                            errorMessage = null,
                        )
                    }
                },
                onFailure = { err ->
                    val retryAfter = (err as? ApiException)
                        ?.details
                        ?.get("retryAfterSeconds")
                        ?.toIntOrNull()
                        ?: 0
                    if (retryAfter > 0) {
                        startCountdown(retryAfter)
                    }
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }
}
