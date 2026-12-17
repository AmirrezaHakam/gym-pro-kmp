package com.gympro.server.config

import com.gympro.domain.validation.IranianInputValidator
import java.util.Base64

data class ServerConfig(
    val env: String = System.getenv("GYM_ENV") ?: "development",
    val dbUrl: String = System.getenv("GYM_DB_URL") ?: "jdbc:sqlite:./data/gym-pro.db",
    val jwtSecret: String = System.getenv("GYM_JWT_SECRET") ?: DEV_DEFAULT_JWT_SECRET,
    val jwtIssuer: String = System.getenv("GYM_JWT_ISSUER") ?: "gym-pro-server",
    val jwtAudience: String = System.getenv("GYM_JWT_AUDIENCE") ?: "gym-pro-clients",
    val accessTokenTtlMs: Long = 15L * 60L * 1000L, // 15 minutes
    val refreshTokenTtlMs: Long = 30L * 24L * 60L * 60L * 1000L, // 30 days
    val port: Int = System.getenv("GYM_PORT")?.toIntOrNull() ?: 8080,
    val host: String = System.getenv("GYM_HOST")?.trim()?.takeIf { it.isNotEmpty() } ?: "127.0.0.1",
    val seedEnabled: Boolean = (System.getenv("GYM_SEED_ENABLED") ?: "true").toBoolean(),
    val seedOwnerUsername: String = System.getenv("GYM_SEED_OWNER_USERNAME") ?: "owner",
    val seedOwnerMobile: String = System.getenv("GYM_SEED_OWNER_MOBILE") ?: "09120000001",
    val seedOwnerPassword: String? = System.getenv("GYM_SEED_OWNER_PASSWORD")?.trim()?.takeIf { it.isNotEmpty() },
    val backupDir: String = System.getenv("GYM_BACKUP_DIR") ?: "./backups",
    val backupEncryptionKey: String? = System.getenv("GYM_BACKUP_ENCRYPTION_KEY")?.trim()?.takeIf { it.isNotEmpty() },
    val backupRetentionDays: Int = (System.getenv("GYM_BACKUP_RETENTION_DAYS")?.toIntOrNull() ?: 30).coerceAtLeast(1),
    val backupOffsiteDir: String? = System.getenv("GYM_BACKUP_OFFSITE_DIR")?.trim()?.takeIf { it.isNotEmpty() },
    val logDir: String = System.getenv("GYM_LOG_DIR")?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getProperty("GYM_LOG_DIR")?.trim()?.takeIf { it.isNotEmpty() }
        ?: "./logs",
    val enableBackupScheduler: Boolean = !System.getenv("GYM_BACKUP_SCHEDULER").orEmpty().trim().equals("false", ignoreCase = true),
    val backupIntervalHours: Int = System.getenv("GYM_BACKUP_INTERVAL_HOURS")?.toIntOrNull()?.coerceAtLeast(1) ?: 24,
    val allowPlaintextBackup: Boolean = resolveAllowPlaintextBackup(
        env,
        System.getenv("GYM_ALLOW_PLAINTEXT_BACKUP"),
    ),
    val corsAllowedOrigins: List<String> = parseOrigins(System.getenv("GYM_CORS_ALLOWED_ORIGINS")),
    val webDir: String? = System.getenv("GYM_WEB_DIR")?.trim()?.takeIf { it.isNotEmpty() },
    val demoSeedEnabled: Boolean = (System.getenv("GYM_DEMO_SEED") ?: "false").toBoolean(),
    val mediaDir: String = System.getenv("GYM_MEDIA_DIR")?.trim()?.takeIf { it.isNotEmpty() } ?: "./media",
    val smsProvider: String = System.getenv("GYM_SMS_PROVIDER")?.trim()?.takeIf { it.isNotEmpty() } ?: "MOCK",
    val smsApiKey: String? = System.getenv("GYM_SMS_API_KEY")?.trim()?.takeIf { it.isNotEmpty() },
    val smsSenderLine: String? = System.getenv("GYM_SMS_SENDER_LINE")?.trim()?.takeIf { it.isNotEmpty() },
    val smsUnitCostToman: Long = (System.getenv("GYM_SMS_UNIT_COST_TOMAN")?.toLongOrNull() ?: 150L).coerceAtLeast(0L),
    internal val skipInitialOwnerPasswordRotationForTests: Boolean = false,
) {
    fun isProduction(): Boolean = env.equals("production", ignoreCase = true)

    internal fun permitsPlaintextBackup(): Boolean = !isProduction() && allowPlaintextBackup

    fun validateForStartup() {
        if (isProduction()) {
            if (demoSeedEnabled) {
                throw IllegalStateException(
                    "Production startup blocked: GYM_DEMO_SEED cannot be enabled in production mode."
                )
            }
            if (jwtSecret.isBlank() || jwtSecret == DEV_DEFAULT_JWT_SECRET || jwtSecret.length < MIN_JWT_SECRET_LENGTH) {
                throw IllegalStateException(
                    "Production startup blocked: GYM_JWT_SECRET must be set to a strong non-default secret of at least $MIN_JWT_SECRET_LENGTH characters."
                )
            }
            if (!isStrongBackupKey(backupEncryptionKey)) {
                throw IllegalStateException(
                    "Production startup blocked: GYM_BACKUP_ENCRYPTION_KEY must be set to at least 32 decoded bytes " +
                        "(Base64 or hex) or a passphrase of at least 32 characters."
                )
            }
        }

        if (!demoSeedEnabled && seedEnabled && seedOwnerPassword != null) {
            if (seedOwnerPassword == DEV_DEFAULT_SEED_OWNER_PASSWORD ||
                !IranianInputValidator.isStrongPassword(seedOwnerPassword)
            ) {
                throw IllegalStateException(
                    "Startup blocked: GYM_SEED_OWNER_PASSWORD must not be the default demo password and must be at least 8 characters with letters and digits."
                )
            }
        }
    }

    companion object {
        const val DEV_DEFAULT_JWT_SECRET = "dev-gym-pro-jwt-secret-change-in-prod-32chars!"
        const val DEV_DEFAULT_SEED_OWNER_PASSWORD = "Owner@1234"
        const val MIN_JWT_SECRET_LENGTH = 32

        private val hexKeyPattern = Regex("[0-9a-fA-F]+")
        private val base64KeyPattern = Regex("[A-Za-z0-9+/_-]+={0,2}")

        private fun isStrongBackupKey(rawKey: String?): Boolean {
            val key = rawKey?.trim().orEmpty()
            if (key.length < 32) return false
            if (hexKeyPattern.matches(key) && key.length % 2 == 0) return key.length >= 64

            // Treat a valid encoded value as bytes so short keys cannot pass as long text.
            if (base64KeyPattern.matches(key)) {
                val decoder = if ('-' in key || '_' in key) Base64.getUrlDecoder() else Base64.getDecoder()
                val decoded = try {
                    decoder.decode(key)
                } catch (_: IllegalArgumentException) {
                    return '=' !in key
                }
                return (decoded.size >= 32).also { decoded.fill(0) }
            }
            return true
        }

        internal fun resolveAllowPlaintextBackup(env: String, rawFlag: String?): Boolean {
            if (env.equals("production", ignoreCase = true)) {
                return false
            }
            val flag = rawFlag?.trim()
            if (!flag.isNullOrEmpty()) {
                return flag.toBoolean()
            }
            return true
        }

        fun parseOrigins(raw: String?): List<String> =
            raw.orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
    }
}
