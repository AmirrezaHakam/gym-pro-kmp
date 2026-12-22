package com.gympro.data.repository

import com.gympro.data.local.GymLocalCache
import com.gympro.data.local.SessionScopedGymLocalCache
import com.gympro.data.storage.AppConfigStore
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.data.storage.TokenSession
import com.gympro.data.storage.TokenStore
import com.gympro.domain.dto.StaffSummaryDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Clock

sealed interface SessionState {
    data object Unauthenticated : SessionState
    data class Authenticated(val staff: StaffSummaryDto) : SessionState
}

class SessionManager(
    private val tokenStore: TokenStore,
    private val appConfigStore: AppConfigStore? = null,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val _sessionState = MutableStateFlow(initialSessionState(tokenStore))
    val sessionState: StateFlow<SessionState> = _sessionState.asStateFlow()

    private val _isOffline = MutableStateFlow(false)
    val isOffline: StateFlow<Boolean> = _isOffline.asStateFlow()

    init {
        val restored = tokenStore.loadSession()
        if (restored != null && restored.cacheSessionId == null && appConfigStore != null) {
            tokenStore.saveSession(
                restored.copy(
                    serverBaseUrl = appConfigStore.getServerBaseUrl(),
                    cacheSessionId = IdempotencyKeyGenerator.newUuidV4(),
                )
            )
        }
    }

    fun hasValidSession(): Boolean = tokenStore.loadSession()?.hasUsableTokens() == true

    fun onAuthenticated(session: TokenSession) {
        if (!session.hasUsableTokens()) {
            tokenStore.clearSession()
            _sessionState.value = SessionState.Unauthenticated
            _isOffline.value = false
            return
        }
        tokenStore.saveSession(
            session.copy(
                serverBaseUrl = session.serverBaseUrl ?: appConfigStore?.getServerBaseUrl(),
                cacheSessionId = IdempotencyKeyGenerator.newUuidV4(),
            )
        )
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

    internal fun scopedCache(cache: GymLocalCache): GymLocalCache {
        val identity = cacheIdentity()
        return SessionScopedGymLocalCache(
            cache,
            isCurrent = { cacheIdentity() == identity },
            storageScope = {
                val session = tokenStore.loadSession()
                if (identity != null && session != null && cacheIdentity(session) == identity && session.expiresAtMs > nowMs()) {
                    "${identity.serverUrl.length}:${identity.serverUrl}:${identity.staffId}:${identity.sessionId}:${session.expiresAtMs}"
                } else {
                    null
                }
            },
        )
    }

    private data class CacheIdentity(val serverUrl: String, val staffId: String, val sessionId: String)

    private fun cacheIdentity(session: TokenSession? = tokenStore.loadSession()): CacheIdentity? {
        if (session == null) return null
        val serverUrl = appConfigStore?.getServerBaseUrl() ?: return null
        if (session.serverBaseUrl != serverUrl) return null
        val sessionId = session.cacheSessionId ?: return null
        return CacheIdentity(serverUrl, session.staff.id, sessionId)
    }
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
