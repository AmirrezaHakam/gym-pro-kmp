package com.gympro.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.gympro.data.local.GymCacheDatabase
import com.gympro.data.local.GymLocalCache
import com.gympro.data.local.RoomGymLocalCache
import com.gympro.data.storage.AppConfigStore
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.data.storage.THEME_MODE_SYSTEM
import com.gympro.data.storage.TokenSession
import com.gympro.data.storage.TokenStore
import com.gympro.data.storage.normalizeBaseUrl
import com.gympro.data.storage.normalizeThemeMode
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File
import java.net.InetAddress

@Serializable
private data class DesktopConfigFile(
    val serverBaseUrl: String = "http://127.0.0.1:8080",
    val deviceId: String,
    val themeMode: String = THEME_MODE_SYSTEM,
)

class DesktopTokenStore(
    private val dir: File,
    private val json: Json,
) : TokenStore {
    private val file = File(dir, "session.json")
    private var cached: TokenSession? = loadFromDisk()

    private fun loadFromDisk(): TokenSession? {
        if (!file.exists()) return null
        return runCatching {
            json.decodeFromString<TokenSession>(file.readText())
        }.getOrNull()
    }

    override fun loadSession(): TokenSession? = cached

    override fun saveSession(session: TokenSession) {
        cached = session
        dir.mkdirs()
        file.writeText(json.encodeToString(session))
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
        if (file.exists()) file.delete()
    }
}

class DesktopAppConfigStore(
    private val dir: File,
    private val json: Json,
) : AppConfigStore {
    private val file = File(dir, "config.json")
    private var config: DesktopConfigFile = loadOrCreate()
    private val _themeModeFlow = MutableStateFlow(normalizeThemeMode(config.themeMode))
    override val themeModeFlow: StateFlow<String> = _themeModeFlow.asStateFlow()

    private fun loadOrCreate(): DesktopConfigFile {
        if (file.exists()) {
            val loaded = runCatching {
                json.decodeFromString<DesktopConfigFile>(file.readText())
            }.getOrNull()
            if (loaded != null) return loaded
        }
        val created = DesktopConfigFile(
            serverBaseUrl = "http://127.0.0.1:8080",
            deviceId = IdempotencyKeyGenerator.newUuidV4(),
            themeMode = THEME_MODE_SYSTEM,
        )
        dir.mkdirs()
        file.writeText(json.encodeToString(created))
        return created
    }

    override fun getServerBaseUrl(): String = config.serverBaseUrl

    override fun setServerBaseUrl(url: String) {
        config = config.copy(serverBaseUrl = normalizeBaseUrl(url))
        dir.mkdirs()
        file.writeText(json.encodeToString(config))
    }

    override fun getThemeMode(): String = _themeModeFlow.value

    override fun setThemeMode(mode: String) {
        val normalized = normalizeThemeMode(mode)
        _themeModeFlow.value = normalized
        config = config.copy(themeMode = normalized)
        dir.mkdirs()
        file.writeText(json.encodeToString(config))
    }

    override fun getOrCreateDeviceId(): String = config.deviceId

    override fun getDeviceName(): String =
        runCatching { "Desktop-${InetAddress.getLocalHost().hostName}" }
            .getOrDefault("GymPro-Desktop")
}

private fun buildDesktopCacheDatabase(dir: File): GymCacheDatabase {
    dir.mkdirs()
    val dbFile = File(dir, "gym-cache.db")
    return Room.databaseBuilder<GymCacheDatabase>(name = dbFile.absolutePath)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()
}

actual fun platformDataModule(): Module = module {
    val configDir = File(System.getProperty("user.home"), ".gympro")
    single<TokenStore> { DesktopTokenStore(configDir, get()) }
    single<AppConfigStore> { DesktopAppConfigStore(configDir, get()) }
    single<HttpClientEngine> { CIO.create() }
    single<GymCacheDatabase> { buildDesktopCacheDatabase(configDir) }
    single<GymLocalCache> { RoomGymLocalCache(get(), get()) }
}
