package com.gympro.server.security

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import com.gympro.domain.model.StaffRole
import com.gympro.server.config.ServerConfig
import de.mkammerer.argon2.Argon2Factory
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Date
import java.util.concurrent.ConcurrentHashMap

object PasswordHasher {
    private val argon2 = Argon2Factory.create(Argon2Factory.Argon2Types.ARGON2id)

    fun hash(secret: String): String {
        val chars = secret.toCharArray()
        return try {
            argon2.hash(2, 65536, 1, chars)
        } finally {
            argon2.wipeArray(chars)
        }
    }

    fun verify(hash: String, secret: String): Boolean {
        val chars = secret.toCharArray()
        return try {
            argon2.verify(hash, chars)
        } finally {
            argon2.wipeArray(chars)
        }
    }
}

object TokenHashUtil {
    private val random = SecureRandom()

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun generateOpaqueToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}

class JwtService(private val config: ServerConfig) {
    private val algorithm = Algorithm.HMAC256(config.jwtSecret)

    val verifier: JWTVerifier = JWT.require(algorithm)
        .withIssuer(config.jwtIssuer)
        .withAudience(config.jwtAudience)
        .build()

    fun issueAccessToken(
        staffId: String,
        role: StaffRole,
        deviceId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<String, Long> {
        val expiresAtMs = nowMs + config.accessTokenTtlMs
        val token = JWT.create()
            .withIssuer(config.jwtIssuer)
            .withAudience(config.jwtAudience)
            .withSubject(staffId)
            .withClaim("role", role.name)
            .withClaim("deviceId", deviceId)
            .withIssuedAt(Date(nowMs))
            .withExpiresAt(Date(expiresAtMs))
            .sign(algorithm)
        return token to expiresAtMs
    }
}

class PinRateLimiter(
    private val maxFailures: Int = 5,
    private val windowMs: Long = 5L * 60L * 1000L,
) {
    private val failures = ConcurrentHashMap<String, MutableList<Long>>()

    fun isBlocked(key: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        remainingBlockSeconds(key, nowMs) > 0L

    fun remainingBlockSeconds(key: String, nowMs: Long = System.currentTimeMillis()): Long {
        val list = failures[key] ?: return 0L
        synchronized(list) {
            list.removeAll { nowMs - it > windowMs }
            if (list.size < maxFailures) return 0L
            val oldest = list.minOrNull() ?: return 0L
            val remainingMs = (oldest + windowMs - nowMs).coerceAtLeast(1_000L)
            return ((remainingMs + 999L) / 1000L).coerceAtLeast(1L)
        }
    }

    fun recordFailure(key: String, nowMs: Long = System.currentTimeMillis()) {
        val list = failures.computeIfAbsent(key) { mutableListOf() }
        synchronized(list) {
            list.removeAll { nowMs - it > windowMs }
            list.add(nowMs)
        }
    }

    fun clear(key: String) {
        failures.remove(key)
    }

    fun clearStaffKeys(staffId: String, username: String, mobile: String) {
        val normalizedUser = username.trim().lowercase()
        val normalizedMobile = mobile.trim().lowercase()
        val normalizedId = staffId.trim().lowercase()
        failures.keys.removeIf { key ->
            key.startsWith("login:$normalizedUser:") ||
                key.startsWith("login:$normalizedMobile:") ||
                key.startsWith("login:$normalizedId:") ||
                key.endsWith(":$staffId")
        }
    }
}
