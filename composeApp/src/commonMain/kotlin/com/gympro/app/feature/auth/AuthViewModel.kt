package com.gympro.app.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gympro.app.ui.format.toUserMessageFa
import com.gympro.data.repository.AuthRepositoryImpl
import com.gympro.data.storage.AppConfigStore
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
    val isLoading: Boolean = false,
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

    fun login() {
        val state = _uiState.value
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
            val result = authRepository.login(
                identifier = id,
                password = pass,
                deviceId = authRepository.defaultDeviceId(),
                deviceName = authRepository.defaultDeviceName(),
            )
            result.fold(
                onSuccess = {
                    _uiState.update { it.copy(isLoading = false, password = "", errorMessage = null) }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.toUserMessageFa())
                    }
                },
            )
        }
    }
}
