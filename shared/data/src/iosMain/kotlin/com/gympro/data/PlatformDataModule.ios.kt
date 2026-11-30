package com.gympro.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.gympro.data.local.GymCacheDatabase
import com.gympro.data.storage.AppConfigStore
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.data.storage.TokenSession
import com.gympro.data.storage.TokenStore
import com.gympro.data.storage.normalizeBaseUrl
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.serialization.json.Json
import org.koin.core.module.Module
import org.koin.dsl.module
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIDevice

class IosTokenStore(
    private val json: Json,
) : TokenStore {
    private val defaults = NSUserDefaults.standardUserDefaults
    private var cached: TokenSession? = loadFromDefaults()

    private fun loadFromDefaults(): TokenSession? {
        val raw = defaults.stringForKey(KEY_SESSION) ?: return null
        return runCatching { json.decodeFromString<TokenSession>(raw) }.getOrNull()
    }

    override fun loadSession(): TokenSession? = cached

    override fun saveSession(session: TokenSession) {
        cached = session
        defaults.setObject(json.encodeToString(session), forKey = KEY_SESSION)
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
        defaults.removeObjectForKey(KEY_SESSION)
    }

    private companion object {
        const val KEY_SESSION = "gympro_token_session"
    }
}

class IosAppConfigStore : AppConfigStore {
    private val defaults = NSUserDefaults.standardUserDefaults

    override fun getServerBaseUrl(): String =
        defaults.stringForKey(KEY_SERVER_URL) ?: "http://127.0.0.1:8080"

    override fun setServerBaseUrl(url: String) {
        defaults.setObject(normalizeBaseUrl(url), forKey = KEY_SERVER_URL)
    }

    override fun getOrCreateDeviceId(): String {
        val existing = defaults.stringForKey(KEY_DEVICE_ID)
        if (!existing.isNullOrBlank()) return existing
        val created = IdempotencyKeyGenerator.newUuidV4()
        defaults.setObject(created, forKey = KEY_DEVICE_ID)
        return created
    }

    override fun getDeviceName(): String = "iOS-${UIDevice.currentDevice.name}"

    private companion object {
        const val KEY_SERVER_URL = "gympro_server_base_url"
        const val KEY_DEVICE_ID = "gympro_device_id"
    }
}

private fun buildIosCacheDatabase(): GymCacheDatabase {
    val dbFilePath = NSHomeDirectory() + "/Documents/gym-cache.db"
    return Room.databaseBuilder<GymCacheDatabase>(name = dbFilePath)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()
}

actual fun platformDataModule(): Module = module {
    single<TokenStore> { IosTokenStore(get()) }
    single<AppConfigStore> { IosAppConfigStore() }
    single<HttpClientEngine> { Darwin.create() }
    single<GymCacheDatabase> { buildIosCacheDatabase() }
}
