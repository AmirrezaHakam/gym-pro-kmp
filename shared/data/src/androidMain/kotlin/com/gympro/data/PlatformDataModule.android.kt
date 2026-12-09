package com.gympro.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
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
import kotlinx.serialization.json.Json
import org.koin.core.module.Module
import org.koin.dsl.module
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class AndroidTokenStore(
    context: Context,
    private val json: Json,
) : TokenStore {
    private val prefs = context.applicationContext
        .getSharedPreferences("gympro_secure_prefs", Context.MODE_PRIVATE)
    private var cached: TokenSession? = loadFromPrefs()

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val encrypted = Base64.encodeToString(
            cipher.doFinal(plainText.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP,
        )
        return "$iv:$encrypted"
    }

    private fun decrypt(payload: String): String? {
        val parts = payload.split(':', limit = 2)
        if (parts.size != 2) return null
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    private fun loadFromPrefs(): TokenSession? {
        val encoded = prefs.getString(KEY_SESSION_BLOB, null) ?: return null
        return runCatching {
            val raw = decrypt(encoded) ?: return null
            json.decodeFromString<TokenSession>(raw)
        }.getOrNull()
    }

    override fun loadSession(): TokenSession? = cached

    override fun saveSession(session: TokenSession) {
        cached = session
        val raw = json.encodeToString(session)
        val encrypted = runCatching { encrypt(raw) }.getOrNull()
        prefs.edit().apply {
            if (encrypted != null) {
                putString(KEY_SESSION_BLOB, encrypted)
            } else {
                putString(KEY_SESSION_BLOB, raw)
            }
        }.apply()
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
        prefs.edit().remove(KEY_SESSION_BLOB).apply()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "gympro_token_aes_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_SESSION_BLOB = "session_blob"
    }
}

class AndroidAppConfigStore(context: Context) : AppConfigStore {
    private val prefs = context.applicationContext
        .getSharedPreferences("gympro_app_config", Context.MODE_PRIVATE)
    private val _themeModeFlow = MutableStateFlow(
        normalizeThemeMode(prefs.getString(KEY_THEME_MODE, THEME_MODE_SYSTEM))
    )
    override val themeModeFlow: StateFlow<String> = _themeModeFlow.asStateFlow()

    override fun getServerBaseUrl(): String =
        prefs.getString(KEY_SERVER_URL, null) ?: DEFAULT_ANDROID_URL

    override fun setServerBaseUrl(url: String) {
        prefs.edit().putString(KEY_SERVER_URL, normalizeBaseUrl(url)).apply()
    }

    override fun getThemeMode(): String = _themeModeFlow.value

    override fun setThemeMode(mode: String) {
        val normalized = normalizeThemeMode(mode)
        _themeModeFlow.value = normalized
        prefs.edit().putString(KEY_THEME_MODE, normalized).apply()
    }

    override fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val generated = IdempotencyKeyGenerator.newUuidV4()
        prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
        return generated
    }

    override fun getDeviceName(): String = "Android-${Build.MODEL}"

    private companion object {
        const val KEY_SERVER_URL = "server_base_url"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_DEVICE_ID = "device_id"
        const val DEFAULT_ANDROID_URL = "http://10.0.2.2:8080"
    }
}

private fun buildAndroidCacheDatabase(context: Context): GymCacheDatabase {
    val appContext = context.applicationContext
    val dbFile = appContext.getDatabasePath("gym-cache.db")
    return Room.databaseBuilder<GymCacheDatabase>(
        context = appContext,
        name = dbFile.absolutePath,
    )
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()
}

actual fun platformDataModule(): Module = module {
    single<TokenStore> { AndroidTokenStore(get(), get()) }
    single<AppConfigStore> { AndroidAppConfigStore(get()) }
    single<HttpClientEngine> { CIO.create() }
    single<GymCacheDatabase> { buildAndroidCacheDatabase(get()) }
    single<GymLocalCache> { RoomGymLocalCache(get(), get()) }
}
