package com.gympro.data.repository

import com.gympro.data.storage.TokenSession
import com.gympro.data.storage.TokenStore
import com.gympro.domain.dto.StaffSummaryDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface SessionState {
    data object Unauthenticated : SessionState
    data class Authenticated(val staff: StaffSummaryDto) : SessionState
}

class SessionManager(
    private val tokenStore: TokenStore,
) {
    private val _sessionState = MutableStateFlow(initialSessionState(tokenStore))
    val sessionState: StateFlow<SessionState> = _sessionState.asStateFlow()

    private val _isOffline = MutableStateFlow(false)
    val isOffline: StateFlow<Boolean> = _isOffline.asStateFlow()

    fun hasValidSession(): Boolean = tokenStore.loadSession()?.hasUsableTokens() == true

    fun onAuthenticated(session: TokenSession) {
        if (!session.hasUsableTokens()) {
            tokenStore.clearSession()
            _sessionState.value = SessionState.Unauthenticated
            _isOffline.value = false
            return
        }
        tokenStore.saveSession(session)
        _sessionState.value = SessionState.Authenticated(session.staff)
        _isOffline.value = false
    }

    fun onLoggedOut() {
        tokenStore.clearSession()
        _sessionState.value = SessionState.Unauthenticated
        _isOffline.value = false
    }

    fun updateStaff(staff: StaffSummaryDto) {
        tokenStore.loadSession()?.let { existing ->
            tokenStore.saveSession(existing.copy(staff = staff))
        }
        if (_sessionState.value is SessionState.Authenticated) {
            _sessionState.value = SessionState.Authenticated(staff)
        }
    }

    fun markOnline() {
        if (_isOffline.value) _isOffline.value = false
    }

    fun markOffline() {
        if (!_isOffline.value) _isOffline.value = true
    }

    fun currentStaff(): StaffSummaryDto? =
        (_sessionState.value as? SessionState.Authenticated)?.staff
}

private fun initialSessionState(tokenStore: TokenStore): SessionState {
    val stored = tokenStore.loadSession()
    return if (stored != null && stored.hasUsableTokens()) {
        SessionState.Authenticated(stored.staff)
    } else {
        if (stored != null) tokenStore.clearSession()
        SessionState.Unauthenticated
    }
}

private fun TokenSession.hasUsableTokens(): Boolean =
    accessToken.isNotBlank() && refreshToken.isNotBlank() && staff.id.isNotBlank()
