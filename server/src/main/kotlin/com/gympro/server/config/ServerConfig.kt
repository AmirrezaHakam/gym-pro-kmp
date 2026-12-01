package com.gympro.server.config

data class ServerConfig(
    val dbUrl: String = System.getenv("GYM_DB_URL") ?: "jdbc:sqlite:./data/gym-pro.db",
    val jwtSecret: String = System.getenv("GYM_JWT_SECRET") ?: "dev-gym-pro-jwt-secret-change-in-prod-32chars!",
    val jwtIssuer: String = System.getenv("GYM_JWT_ISSUER") ?: "gym-pro-server",
    val jwtAudience: String = System.getenv("GYM_JWT_AUDIENCE") ?: "gym-pro-clients",
    val accessTokenTtlMs: Long = 15L * 60L * 1000L, // 15 minutes
    val refreshTokenTtlMs: Long = 30L * 24L * 60L * 60L * 1000L, // 30 days
    val port: Int = System.getenv("GYM_PORT")?.toIntOrNull() ?: 8080,
    val seedEnabled: Boolean = (System.getenv("GYM_SEED_ENABLED") ?: "true").toBoolean(),
    val seedOwnerUsername: String = System.getenv("GYM_SEED_OWNER_USERNAME") ?: "owner",
    val seedOwnerMobile: String = System.getenv("GYM_SEED_OWNER_MOBILE") ?: "09120000001",
    val seedOwnerPassword: String = System.getenv("GYM_SEED_OWNER_PASSWORD") ?: "Owner@1234",
    val backupDir: String = System.getenv("GYM_BACKUP_DIR") ?: "./backups",
    val enableBackupScheduler: Boolean = (System.getenv("GYM_BACKUP_SCHEDULER") ?: "true").toBoolean(),
)
