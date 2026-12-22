package com.gympro.server.service

import com.gympro.server.plugins.AppException
import io.ktor.http.HttpStatusCode
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM envelope encryption for biometric templates at rest.
 *
 * Envelope format: `v1:gcm:<base64url(12-byte IV)>:<base64url(ciphertext + 16-byte tag)>`.
 * Fails closed when no key is configured; plaintext templates are never persisted or logged.
 */
object BiometricCrypto {
    private const val PREFIX = "v1:gcm:"
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val KEY_BYTES = 32

    private val secureRandom = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun resolveKey(configuredBackupKey: String?): String? =
        configuredBackupKey?.trim()?.takeIf { it.isNotEmpty() }
            ?: System.getenv("GYM_BIOMETRIC_ENCRYPTION_KEY")?.trim()?.takeIf { it.isNotEmpty() }

    fun requireKey(configuredBackupKey: String?): String =
        resolveKey(configuredBackupKey)
            ?: throw AppException(
                status = HttpStatusCode.InternalServerError,
                code = "BIOMETRIC_KEY_REQUIRED",
                messageFa = "کلید رمزنگاری بیومتریک تنظیم نشده است.",
            )

    fun encrypt(plaintext: String, configuredBackupKey: String?): String {
        val passphrase = requireKey(configuredBackupKey)
        require(plaintext.isNotEmpty()) { "Biometric template must not be empty." }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, deriveKey(passphrase), GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        val ciphertext = cipher.doFinal(plaintext.encodeToByteArray())
        return PREFIX + encoder.encodeToString(iv) + ":" + encoder.encodeToString(ciphertext)
    }

    fun decrypt(envelope: String, configuredBackupKey: String?): String {
        val passphrase = requireKey(configuredBackupKey)
        require(envelope.startsWith(PREFIX)) { "Unsupported biometric ciphertext envelope." }
        val parts = envelope.removePrefix(PREFIX).split(':')
        require(parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) {
            "Malformed biometric ciphertext envelope."
        }
        val iv = decoder.decode(parts[0])
        require(iv.size == IV_BYTES) { "Malformed biometric ciphertext IV." }
        val ciphertext = decoder.decode(parts[1])
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, deriveKey(passphrase), GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return cipher.doFinal(ciphertext).decodeToString()
    }

    private fun deriveKey(passphrase: String): SecretKeySpec {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(passphrase.encodeToByteArray())
        val keyBytes = digest.copyOf(KEY_BYTES)
        digest.fill(0)
        return try {
            SecretKeySpec(keyBytes, "AES")
        } finally {
            keyBytes.fill(0)
        }
    }
}
