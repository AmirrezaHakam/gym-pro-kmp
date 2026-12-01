@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.gympro.data

import com.gympro.data.local.GymLocalCache
import com.gympro.data.local.WebGymLocalCache
import com.gympro.data.storage.AppConfigStore
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.data.storage.TokenSession
import com.gympro.data.storage.TokenStore
import com.gympro.data.storage.normalizeBaseUrl
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.js.Js
import kotlinx.serialization.json.Json
import org.koin.core.module.Module
import org.koin.dsl.module

private fun storageGetItem(key: String): String? =
    js("window.localStorage.getItem(key)")

private fun storageSetItem(key: String, value: String) {
    js("window.localStorage.setItem(key, value)")
}

private fun storageRemoveItem(key: String) {
    js("window.localStorage.removeItem(key)")
}

private fun browserLocationOrigin(): String =
    js("window.location.origin || ''")

private fun browserLocationHostname(): String =
    js("window.location.hostname || ''")

private fun browserLocationPort(): String =
    js("window.location.port || ''")

class WebTokenStore(
    private val json: Json,
) : TokenStore {
    private var cached: TokenSession? = loadFromStorage()

    private fun loadFromStorage(): TokenSession? {
        val raw = runCatching { storageGetItem(KEY_SESSION) }.getOrNull() ?: return null
        return runCatching { json.decodeFromString<TokenSession>(raw) }.getOrNull()
    }

    override fun loadSession(): TokenSession? = cached

    override fun saveSession(session: TokenSession) {
        cached = session
        runCatching { storageSetItem(KEY_SESSION, json.encodeToString(session)) }
    }

    override fun updateTokens(accessToken: String, refreshToken: String, expiresAtMs: Long) {
        val current = cached ?: return
        saveSession(
            current.copy(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAtMs = expiresAtMs,
            )
        )
    }

    override fun clearSession() {
        cached = null
        runCatching { storageRemoveItem(KEY_SESSION) }
    }

    private companion object {
        const val KEY_SESSION = "gympro.web.token_session"
    }
}

class WebAppConfigStore : AppConfigStore {
    override fun getServerBaseUrl(): String {
        val stored = runCatching { storageGetItem(KEY_SERVER_URL) }.getOrNull()
        if (!stored.isNullOrBlank()) return normalizeBaseUrl(stored)
        return resolveDefaultServerBaseUrl()
    }

    override fun setServerBaseUrl(url: String) {
        runCatching { storageSetItem(KEY_SERVER_URL, normalizeBaseUrl(url)) }
    }

    override fun getOrCreateDeviceId(): String {
        val existing = runCatching { storageGetItem(KEY_DEVICE_ID) }.getOrNull()
        if (!existing.isNullOrBlank()) return existing
        val generated = IdempotencyKeyGenerator.newUuidV4()
        runCatching { storageSetItem(KEY_DEVICE_ID, generated) }
        return generated
    }

    override fun getDeviceName(): String = "GymPro-Web"

    private fun resolveDefaultServerBaseUrl(): String = runCatching {
        val host = browserLocationHostname().lowercase()
        val port = browserLocationPort()
        val origin = browserLocationOrigin()
        when {
            (host == "localhost" || host == "127.0.0.1") && port != "8080" ->
                "http://127.0.0.1:8080"
            origin.isNotBlank() && origin != "null" ->
                normalizeBaseUrl(origin)
            else ->
                "http://127.0.0.1:8080"
        }
    }.getOrDefault("http://127.0.0.1:8080")

    private companion object {
        const val KEY_SERVER_URL = "gympro.web.server_base_url"
        const val KEY_DEVICE_ID = "gympro.web.device_id"
    }
}

actual fun platformDataModule(): Module = module {
    single<TokenStore> { WebTokenStore(get()) }
    single<AppConfigStore> { WebAppConfigStore() }
    single<HttpClientEngine> { Js.create() }
    single<GymLocalCache> { WebGymLocalCache() }
}
