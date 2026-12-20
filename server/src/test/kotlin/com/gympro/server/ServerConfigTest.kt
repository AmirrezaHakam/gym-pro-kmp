package com.gympro.server

import com.gympro.server.config.ServerConfig
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerConfigTest {

    private fun tempProdConfig(
        jwtSecret: String = "prod-secret-key-with-at-least-32-characters-12345",
        seedEnabled: Boolean = true,
        seedOwnerPassword: String = "StrongProdPass!99",
        corsAllowedOrigins: List<String> = listOf("https://gym.example.com"),
    ): ServerConfig {
        val tempDir = Files.createTempDirectory("gym-pro-prod-cfg-")
        val dbFile = tempDir.resolve("prod-test.db").toAbsolutePath()
        return ServerConfig(
            env = "production",
            dbUrl = "jdbc:sqlite:$dbFile",
            jwtSecret = jwtSecret,
            seedEnabled = seedEnabled,
            seedOwnerPassword = seedOwnerPassword,
            backupDir = tempDir.resolve("backups").toFile().absolutePath,
            backupEncryptionKey = "test-production-backup-key-for-regression-tests!",
            enableBackupScheduler = false,
            corsAllowedOrigins = corsAllowedOrigins,
        )
    }

    @Test
    fun `validateForStartup passes in development mode with unset or strong credentials`() {
        val devDefault = ServerConfig(env = "development")
        assertNull(devDefault.seedOwnerPassword)
        devDefault.validateForStartup()

        val devStrong = ServerConfig(env = "development", seedOwnerPassword = "DevStrongPass!1")
        devStrong.validateForStartup()
    }

    @Test
    fun `validateForStartup rejects default or weak seedOwnerPassword even in development when demoSeedEnabled is false`() {
        val devWithDemoPass = ServerConfig(
            env = "development",
            demoSeedEnabled = false,
            seedEnabled = true,
            seedOwnerPassword = ServerConfig.DEV_DEFAULT_SEED_OWNER_PASSWORD,
        )
        val ex1 = assertFailsWith<IllegalStateException> {
            devWithDemoPass.validateForStartup()
        }
        assertTrue(ex1.message?.contains("GYM_SEED_OWNER_PASSWORD") == true)

        val devWeakPass = ServerConfig(
            env = "development",
            demoSeedEnabled = false,
            seedEnabled = true,
            seedOwnerPassword = "weak",
        )
        val ex2 = assertFailsWith<IllegalStateException> {
            devWeakPass.validateForStartup()
        }
        assertTrue(ex2.message?.contains("GYM_SEED_OWNER_PASSWORD") == true)

        // Demo mode allows Owner@1234
        devWithDemoPass.copy(demoSeedEnabled = true).validateForStartup()
    }

    @Test
    fun `validateForStartup rejects default or short jwtSecret in production mode`() {
        val defaultSecretConfig = ServerConfig(
            env = "production",
            jwtSecret = ServerConfig.DEV_DEFAULT_JWT_SECRET,
            seedOwnerPassword = "StrongProdPass!99",
        )
        val ex1 = assertFailsWith<IllegalStateException> {
            defaultSecretConfig.validateForStartup()
        }
        assertTrue(ex1.message?.contains("GYM_JWT_SECRET") == true)

        val shortSecretConfig = ServerConfig(
            env = "PRODUCTION",
            jwtSecret = "too-short-secret",
            seedOwnerPassword = "StrongProdPass!99",
        )
        val ex2 = assertFailsWith<IllegalStateException> {
            shortSecretConfig.validateForStartup()
        }
        assertTrue(ex2.message?.contains("GYM_JWT_SECRET") == true)
    }

    @Test
    fun `validateForStartup rejects default seedOwnerPassword when seedEnabled in production and allows null bootstrap`() {
        val weakSeedConfig = ServerConfig(
            env = "production",
            jwtSecret = "a-very-strong-production-secret-key-32chars!",
            backupEncryptionKey = "test-production-backup-key-for-regression-tests!",
            seedEnabled = true,
            seedOwnerPassword = ServerConfig.DEV_DEFAULT_SEED_OWNER_PASSWORD,
        )
        val ex = assertFailsWith<IllegalStateException> {
            weakSeedConfig.validateForStartup()
        }
        assertTrue(ex.message?.contains("GYM_SEED_OWNER_PASSWORD") == true)

        // When seedEnabled is false, default seedOwnerPassword is ignored
        val noSeedConfig = weakSeedConfig.copy(seedEnabled = false)
        noSeedConfig.validateForStartup()

        // When seedOwnerPassword is null in production, startup proceeds to generate a one-time random bootstrap password
        val bootstrapProd = weakSeedConfig.copy(seedOwnerPassword = null)
        bootstrapProd.validateForStartup()
    }

    @Test
    fun `validateForStartup rejects demoSeedEnabled in production mode and defaults host to loopback`() {
        val devDefault = ServerConfig(env = "development")
        assertEquals("127.0.0.1", devDefault.host)

        val prodDemo = ServerConfig(
            env = "production",
            jwtSecret = "a-very-strong-production-secret-key-32chars!",
            seedOwnerPassword = "StrongProdPass!99",
            demoSeedEnabled = true,
        )
        val ex = assertFailsWith<IllegalStateException> {
            prodDemo.validateForStartup()
        }
        assertTrue(ex.message?.contains("GYM_DEMO_SEED") == true)
    }

    @Test
    fun `validateForStartup passes in production with strong secret and custom password`() {
        val validProd = tempProdConfig()
        validProd.validateForStartup()
    }

    @Test
    fun `production requires a strong backup key even with scheduling off and plaintext opted in`() {
        val config = tempProdConfig().copy(allowPlaintextBackup = true)
        val shortEncoded = Base64.getEncoder().encodeToString(ByteArray(31) { it.toByte() })
        for (weakKey in listOf(null, "   ", "weak", shortEncoded, shortEncoded.trimEnd('='), "a1".repeat(31))) {
            val failure = assertFailsWith<IllegalStateException> {
                config.copy(backupEncryptionKey = weakKey).validateForStartup()
            }
            assertTrue(failure.message.orEmpty().contains("GYM_BACKUP_ENCRYPTION_KEY"))
        }

        val encoded = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
        for (validKey in listOf(encoded, encoded.trimEnd('='), "0123456789abcdef".repeat(4), "a passphrase with at least 32 characters")) {
            config.copy(backupEncryptionKey = validKey).validateForStartup()
        }
    }

    @Test
    fun `only development with explicit opt-in permits plaintext backups`() {
        assertTrue(ServerConfig(env = "development", allowPlaintextBackup = true).permitsPlaintextBackup())
        assertFalse(ServerConfig(env = "development", allowPlaintextBackup = false).permitsPlaintextBackup())
        for (flag in listOf(null, "   ", "1", "yes", "invalid")) {
            assertFalse(ServerConfig.resolveAllowPlaintextBackup("development", flag))
        }
        for (mode in listOf("demo", "staging", "unknown")) {
            assertFalse(ServerConfig.resolveAllowPlaintextBackup(mode, null))
            assertFalse(ServerConfig.resolveAllowPlaintextBackup(mode, "true"))
            assertFalse(ServerConfig(env = mode, allowPlaintextBackup = true).permitsPlaintextBackup())
        }
        assertTrue(ServerConfig.resolveAllowPlaintextBackup("development", "true"))
        assertTrue(ServerConfig.resolveAllowPlaintextBackup("DEVELOPMENT", " TRUE "))
        assertFalse(ServerConfig.resolveAllowPlaintextBackup("development", "false"))
        assertFalse(ServerConfig.resolveAllowPlaintextBackup("production", null))
        assertFalse(ServerConfig.resolveAllowPlaintextBackup("production", "true"))
    }

    @Test
    fun `production never permits plaintext backups even when explicitly requested`() {
        assertFalse(tempProdConfig().copy(allowPlaintextBackup = true).permitsPlaintextBackup())
    }

    @Test
    fun `backup retention defaults to 30 and sms media defaults are offline safe`() {
        val defaultCfg = ServerConfig()
        assertEquals(30, defaultCfg.backupRetentionDays)
        assertTrue(defaultCfg.enableBackupScheduler)
        assertEquals(24, defaultCfg.backupIntervalHours)
        assertNull(defaultCfg.backupEncryptionKey)
        assertNull(defaultCfg.backupOffsiteDir)
        assertEquals("./logs", defaultCfg.logDir)
        assertEquals("./media", defaultCfg.mediaDir)
        assertEquals("MOCK", defaultCfg.smsProvider)
        assertEquals(150L, defaultCfg.smsUnitCostToman)
        assertNull(defaultCfg.smsApiKey)
        assertNull(defaultCfg.smsSenderLine)
    }

    @Test
    fun `health endpoint checks sqlite connectivity, security headers, and strict cors`() =
        testApplication {
            var dbHandleRef: com.gympro.server.db.DatabaseHandle? = null
            application {
                dbHandleRef = gymProModule(
                    tempProdConfig(corsAllowedOrigins = listOf("https://gym.example.com"))
                )
            }

            // Allowed origin receives CORS header + hardened HTTP security headers
            val allowedResp = client.get("/health") {
                header(HttpHeaders.Origin, "https://gym.example.com")
            }
            assertEquals(HttpStatusCode.OK, allowedResp.status)
            assertEquals("""{"status":"ok","db":"ok"}""", allowedResp.bodyAsText())
            assertEquals(
                "https://gym.example.com",
                allowedResp.headers[HttpHeaders.AccessControlAllowOrigin],
            )
            assertEquals("nosniff", allowedResp.headers["X-Content-Type-Options"])
            assertEquals("DENY", allowedResp.headers["X-Frame-Options"])
            assertEquals("no-referrer", allowedResp.headers["Referrer-Policy"])
            assertTrue(allowedResp.headers["Content-Security-Policy"]?.contains("'wasm-unsafe-eval'") == true)

            // Disallowed origin does not receive Access-Control-Allow-Origin
            val disallowedResp = client.get("/health") {
                header(HttpHeaders.Origin, "https://evil.example.net")
            }
            assertNull(disallowedResp.headers[HttpHeaders.AccessControlAllowOrigin])

            // When DB datasource is closed, /health returns 503 degraded
            dbHandleRef?.close()
            val degradedResp = client.get("/health")
            assertEquals(HttpStatusCode.ServiceUnavailable, degradedResp.status)
            assertEquals("""{"status":"degraded","db":"error"}""", degradedResp.bodyAsText())
        }
}
