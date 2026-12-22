package com.gympro.data.storage

import com.gympro.domain.dto.StaffSummaryDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
data class TokenSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val staff: StaffSummaryDto,
    val deviceId: String,
    val serverBaseUrl: String? = null,
    val cacheSessionId: String? = null,
)

interface TokenStore {
    fun loadSession(): TokenSession?
    fun saveSession(session: TokenSession)
    fun updateTokens(accessToken: String, refreshToken: String, expiresAtMs: Long)
    fun clearSession()
}

interface AppConfigStore {
    val themeModeFlow: StateFlow<String>
    fun getServerBaseUrl(): String
    fun setServerBaseUrl(url: String)
    fun getThemeMode(): String
    fun setThemeMode(mode: String)
    fun getOrCreateDeviceId(): String
    fun getDeviceName(): String
}

class InMemoryTokenStore(
    initialSession: TokenSession? = null,
) : TokenStore {
    private var session: TokenSession? = initialSession

    override fun loadSession(): TokenSession? = session

    override fun saveSession(session: TokenSession) {
        this.session = session
    }

    override fun updateTokens(accessToken: String, refreshToken: String, expiresAtMs: Long) {
        val current = session ?: return
        session = current.copy(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtMs = expiresAtMs,
        )
    }

    override fun clearSession() {
        session = null
    }
}

class InMemoryAppConfigStore(
    initialBaseUrl: String = "http://127.0.0.1:8080",
    initialThemeMode: String = THEME_MODE_SYSTEM,
    private val deviceId: String = IdempotencyKeyGenerator.newUuidV4(),
    private val deviceName: String = "GymPro-Test-Device",
) : AppConfigStore {
    private var baseUrl: String = normalizeBaseUrl(initialBaseUrl)
    private val _themeModeFlow = MutableStateFlow(normalizeThemeMode(initialThemeMode))
    override val themeModeFlow: StateFlow<String> = _themeModeFlow.asStateFlow()

    override fun getServerBaseUrl(): String = baseUrl

    override fun setServerBaseUrl(url: String) {
        baseUrl = normalizeBaseUrl(url)
    }

    override fun getThemeMode(): String = _themeModeFlow.value

    override fun setThemeMode(mode: String) {
        _themeModeFlow.value = normalizeThemeMode(mode)
    }

    override fun getOrCreateDeviceId(): String = deviceId

    override fun getDeviceName(): String = deviceName
}

const val THEME_MODE_SYSTEM = "SYSTEM"
const val THEME_MODE_LIGHT = "LIGHT"
const val THEME_MODE_DARK = "DARK"

fun normalizeThemeMode(raw: String?): String = when (raw?.trim()?.uppercase()) {
    THEME_MODE_LIGHT -> THEME_MODE_LIGHT
    THEME_MODE_DARK -> THEME_MODE_DARK
    else -> THEME_MODE_SYSTEM
}

fun normalizeBaseUrl(raw: String): String {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) return "http://127.0.0.1:8080"
    return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
        trimmed
    } else {
        "http://$trimmed"
    }
}

object IdempotencyKeyGenerator {
    fun newUuidV4(): String {
        val bytes = Random.nextBytes(16)
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
        val hex = CharArray(32)
        val digits = "0123456789abcdef"
        for (i in 0 until 16) {
            val v = bytes[i].toInt() and 0xFF
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0F]
        }
        return buildString(36) {
            appendRange(hex, 0, 8)
            append('-')
            appendRange(hex, 8, 12)
            append('-')
            appendRange(hex, 12, 16)
            append('-')
            appendRange(hex, 16, 20)
            append('-')
            appendRange(hex, 20, 32)
        }
    }
}
