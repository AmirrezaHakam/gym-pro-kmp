package com.gympro.server.service

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM file encryption/decryption for SQLite backups with PBKDF2-HMAC-SHA256 key derivation.
 *
 * Binary format (33-byte header + ciphertext + 16-byte GCM authentication tag):
 * - 4 bytes: Magic ("GMPB")
 * - 1 byte : Format version (0x01)
 * - 16 bytes: Random PBKDF2 salt
 * - 12 bytes: Random AES-GCM IV
 */
object BackupCrypto {
    private val MAGIC = byteArrayOf('G'.code.toByte(), 'M'.code.toByte(), 'P'.code.toByte(), 'B'.code.toByte())
    private const val VERSION: Byte = 1
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val BUFFER_SIZE = 64 * 1024

    private val secureRandom = SecureRandom()

    fun encryptFile(
        sourceFile: File,
        targetFile: File,
        passphrase: String,
    ) {
        require(passphrase.isNotEmpty()) { "Backup encryption passphrase must not be empty." }
        require(sourceFile.isFile) { "Source backup file does not exist: ${sourceFile.absolutePath}" }

        targetFile.parentFile?.mkdirs()
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val keySpec = deriveKey(passphrase, salt)

        val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
            }

            partFile.outputStream().buffered().use { out ->
                out.write(MAGIC)
                out.write(byteArrayOf(VERSION))
                out.write(salt)
                out.write(iv)

                val buffer = ByteArray(BUFFER_SIZE)
                sourceFile.inputStream().buffered().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        val encryptedChunk = cipher.update(buffer, 0, read)
                        if (encryptedChunk != null && encryptedChunk.isNotEmpty()) {
                            out.write(encryptedChunk)
                        }
                    }
                }
                val finalBlock = cipher.doFinal()
                if (finalBlock != null && finalBlock.isNotEmpty()) {
                    out.write(finalBlock)
                }
                out.flush()
            }

            moveAtomically(partFile, targetFile)
        } finally {
            Files.deleteIfExists(partFile.toPath())
        }
    }

    fun decryptFile(
        encryptedFile: File,
        outputDbFile: File,
        passphrase: String,
    ) {
        require(passphrase.isNotEmpty()) { "Backup decryption passphrase must not be empty." }
        require(encryptedFile.isFile) { "Encrypted backup file does not exist: ${encryptedFile.absolutePath}" }

        outputDbFile.parentFile?.mkdirs()
        val partFile = File(outputDbFile.parentFile, "${outputDbFile.name}.decrypt.part")
        try {
            encryptedFile.inputStream().buffered().use { input ->
                val headerMagic = input.readExactBytes(MAGIC.size)
                if (!headerMagic.contentEquals(MAGIC)) {
                    throw IOException("Invalid encrypted backup header magic.")
                }
                val versionByte = input.readExactBytes(1)[0]
                if (versionByte != VERSION) {
                    throw IOException("Unsupported encrypted backup version: $versionByte")
                }
                val salt = input.readExactBytes(SALT_BYTES)
                val iv = input.readExactBytes(IV_BYTES)
                val keySpec = deriveKey(passphrase, salt)

                val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
                }

                partFile.outputStream().buffered().use { out ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        val decryptedChunk = cipher.update(buffer, 0, read)
                        if (decryptedChunk != null && decryptedChunk.isNotEmpty()) {
                            out.write(decryptedChunk)
                        }
                    }
                    // Explicitly invokes GCM tag verification; throws AEADBadTagException on wrong passphrase or tampering.
                    val finalBlock = cipher.doFinal()
                    if (finalBlock != null && finalBlock.isNotEmpty()) {
                        out.write(finalBlock)
                    }
                    out.flush()
                }
            }

            moveAtomically(partFile, outputDbFile)
        } catch (t: Throwable) {
            Files.deleteIfExists(partFile.toPath())
            throw t
        }
    }

    fun secureDelete(file: File) {
        if (!file.exists()) return
        runCatching {
            if (file.isFile) {
                val len = file.length()
                if (len > 0L) {
                    val zeros = ByteArray(BUFFER_SIZE)
                    RandomAccessFile(file, "rw").use { raf ->
                        raf.seek(0L)
                        var remaining = len
                        while (remaining > 0L) {
                            val toWrite = minOf(remaining, zeros.size.toLong()).toInt()
                            raf.write(zeros, 0, toWrite)
                            remaining -= toWrite
                        }
                        raf.fd.sync()
                    }
                }
            }
        }
        Files.deleteIfExists(file.toPath())
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val chars = passphrase.toCharArray()
        val spec = PBEKeySpec(chars, salt, PBKDF2_ITERATIONS, KEY_BITS)
        var rawKey: ByteArray? = null
        return try {
            rawKey = factory.generateSecret(spec).encoded
            SecretKeySpec(rawKey, "AES")
        } finally {
            chars.fill('\u0000')
            spec.clearPassword()
            rawKey?.fill(0)
        }
    }

    private fun moveAtomically(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    private fun java.io.InputStream.readExactBytes(count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = read(buf, offset, count - offset)
            if (n < 0) {
                throw IOException("Unexpected EOF while reading encrypted backup header.")
            }
            offset += n
        }
        return buf
    }
}
