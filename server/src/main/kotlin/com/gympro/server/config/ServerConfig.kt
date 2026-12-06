package com.gympro.server.config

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
    val seedOwnerPassword: String = System.getenv("GYM_SEED_OWNER_PASSWORD") ?: DEV_DEFAULT_SEED_OWNER_PASSWORD,
    val backupDir: String = System.getenv("GYM_BACKUP_DIR") ?: "./backups",
    val enableBackupScheduler: Boolean = (System.getenv("GYM_BACKUP_SCHEDULER") ?: "true").toBoolean(),
    val corsAllowedOrigins: List<String> = parseOrigins(System.getenv("GYM_CORS_ALLOWED_ORIGINS")),
    val webDir: String? = System.getenv("GYM_WEB_DIR")?.trim()?.takeIf { it.isNotEmpty() },
    val demoSeedEnabled: Boolean = (System.getenv("GYM_DEMO_SEED") ?: "false").toBoolean(),
) {
    fun isProduction(): Boolean = env.equals("production", ignoreCase = true)

    fun validateForStartup() {
        if (!isProduction()) return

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
        if (seedEnabled && (seedOwnerPassword.isBlank() || seedOwnerPassword == DEV_DEFAULT_SEED_OWNER_PASSWORD)) {
            throw IllegalStateException(
                "Production startup blocked: GYM_SEED_OWNER_PASSWORD must be changed from the default value when GYM_SEED_ENABLED=true."
            )
        }
    }

    companion object {
        const val DEV_DEFAULT_JWT_SECRET = "dev-gym-pro-jwt-secret-change-in-prod-32chars!"
        const val DEV_DEFAULT_SEED_OWNER_PASSWORD = "Owner@1234"
        const val MIN_JWT_SECRET_LENGTH = 32

        fun parseOrigins(raw: String?): List<String> =
            raw.orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
    }
}
