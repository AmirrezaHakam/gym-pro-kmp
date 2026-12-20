package com.gympro.server

import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateProductRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.CreateSubscriptionResponse
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.dto.PosCheckoutItemRequest
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.SystemHealthDto
import com.gympro.domain.model.CheckInStatus
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.Product
import com.gympro.domain.model.StaffRole
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.CashLedgerTable
import com.gympro.server.db.CheckInsTable
import com.gympro.server.db.DatabaseFactory
import com.gympro.server.db.DatabaseHandle
import com.gympro.server.db.MembersTable
import com.gympro.server.db.ProductsTable
import com.gympro.server.db.ShiftsTable
import com.gympro.server.db.SubscriptionsTable
import com.gympro.server.service.AuditService
import com.gympro.server.service.BackupCrypto
import com.gympro.server.service.BackupService
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.UUID
import javax.crypto.AEADBadTagException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConcurrencyAndRecoveryTest {

    private fun tempConfig(
        tempDir: java.nio.file.Path = Files.createTempDirectory("gym-pro-v110-test-"),
        backupEncryptionKey: String? = null,
        backupRetentionDays: Int = 30,
        backupOffsiteDir: String? = null,
        logDir: String = tempDir.resolve("logs").toFile().absolutePath,
    ): ServerConfig {
        val dbFile = tempDir.resolve("test-gym-v110.db").toAbsolutePath()
        return ServerConfig(
            env = "development",
            dbUrl = "jdbc:sqlite:$dbFile",
            jwtSecret = "test-secret-key-32-bytes-minimum!!",
            seedEnabled = true,
            seedOwnerPassword = "OwnerPassword123",
            backupDir = tempDir.resolve("backups").toFile().absolutePath,
            backupEncryptionKey = backupEncryptionKey,
            backupRetentionDays = backupRetentionDays,
            backupOffsiteDir = backupOffsiteDir,
            logDir = logDir,
            enableBackupScheduler = false,
            demoSeedEnabled = false,
            skipInitialOwnerPasswordRotationForTests = true,
        )
    }

    private fun io.ktor.server.testing.ApplicationTestBuilder.jsonClient(): HttpClient =
        createClient {
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        encodeDefaults = true
                        explicitNulls = false
                    }
                )
            }
        }

    private suspend fun HttpClient.login(
        identifier: String,
        password: String,
        deviceId: String = "conc-dev-1",
    ): AuthResponse =
        post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(identifier, password, deviceId, "Concurrency Test"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body()

    @Test
    fun `10 concurrent pos checkouts for 3 in-stock items yield 3 successes, 7 409s, 0 stock, and exact ledger cash`() =
        testApplication {
            var dbHandleRef: DatabaseHandle? = null
            application { dbHandleRef = gymProModule(tempConfig()) }
            val client = jsonClient()
            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            val shift = client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت همزمانی بوفه", 100_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<ShiftDetailDto>().shift

            val product = client.post("/api/v1/products") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateProductRequest(
                        sku = "CONC-WATER-1",
                        name = "نوشیدنی ایزوتونیک",
                        category = "DRINK",
                        salePriceToman = 45_000L,
                        initialStockQty = 3,
                        initialUnitCostToman = 25_000L,
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Product>()

            val gate = CompletableDeferred<Unit>()
            val results = coroutineScope {
                val jobs = (1..10).map {
                    async(Dispatchers.Default) {
                        gate.await()
                        val resp = client.post("/api/v1/pos/checkout") {
                            header(HttpHeaders.Authorization, "Bearer $ownerToken")
                            header("Idempotency-Key", UUID.randomUUID().toString())
                            contentType(ContentType.Application.Json)
                            setBody(
                                PosCheckoutRequest(
                                    items = listOf(PosCheckoutItemRequest(product.id, 1)),
                                    payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 45_000L)),
                                )
                            )
                        }
                        val code = if (resp.status == HttpStatusCode.Conflict) {
                            resp.body<ApiErrorResponse>().error.code
                        } else {
                            null
                        }
                        resp.status to code
                    }
                }
                gate.complete(Unit)
                jobs.awaitAll()
            }

            val createdCount = results.count { it.first == HttpStatusCode.Created }
            val conflictInsufficient = results.count { it.first == HttpStatusCode.Conflict && it.second == "INSUFFICIENT_STOCK" }
            assertEquals(3, createdCount, "Expected exactly 3 successful checkouts, got $results")
            assertEquals(7, conflictInsufficient, "Expected exactly 7 INSUFFICIENT_STOCK conflicts, got $results")

            val (finalStock, expectedCash, ledgerSum) = transaction(dbHandleRef!!.database) {
                val stock = ProductsTable.selectAll()
                    .where { ProductsTable.id eq product.id }
                    .single()[ProductsTable.stockQty]
                val expected = ShiftsTable.selectAll()
                    .where { ShiftsTable.id eq shift.id }
                    .single()[ShiftsTable.expectedCashToman]
                val sum = CashLedgerTable.selectAll()
                    .where { CashLedgerTable.shiftId eq shift.id }
                    .sumOf { it[CashLedgerTable.signedAmountToman] }
                Triple(stock, expected, sum)
            }
            assertEquals(0, finalStock)
            assertEquals(100_000L + 3L * 45_000L, expectedCash)
            assertEquals(expectedCash, ledgerSum)
        }

    @Test
    fun `6 concurrent check-ins for same member yield 1 success, 5 409 ALREADY_CHECKED_IN, and 1 deducted session`() =
        testApplication {
            var dbHandleRef: DatabaseHandle? = null
            application { dbHandleRef = gymProModule(tempConfig()) }
            val client = jsonClient()
            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت همزمانی ورود", 50_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val plan = client.post("/api/v1/plans") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreatePlanRequest("پکیج ۱۰ جلسه‌ای", PlanType.SESSION_PACK, 60, 10, 0, 1_000_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MembershipPlan>()

            val member = client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateMemberRequest("ورزشکار همزمانی", "09127776655"))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>().member

            val sub = client.post("/api/v1/subscriptions") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateSubscriptionRequest(
                        memberId = member.id,
                        planId = plan.id,
                        payments = listOf(PaymentSplitDto(PaymentChannel.POS_CARD, plan.priceToman)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<CreateSubscriptionResponse>().subscription
            assertEquals(10, sub.remainingSessions)

            val gate = CompletableDeferred<Unit>()
            val results = coroutineScope {
                val jobs = (1..6).map {
                    async(Dispatchers.Default) {
                        gate.await()
                        val resp = client.post("/api/v1/check-ins") {
                            header(HttpHeaders.Authorization, "Bearer $ownerToken")
                            header("Idempotency-Key", UUID.randomUUID().toString())
                            contentType(ContentType.Application.Json)
                            setBody(CreateCheckInRequest(memberId = member.id))
                        }
                        val code = if (resp.status == HttpStatusCode.Conflict) {
                            resp.body<ApiErrorResponse>().error.code
                        } else {
                            null
                        }
                        resp.status to code
                    }
                }
                gate.complete(Unit)
                jobs.awaitAll()
            }

            assertEquals(1, results.count { it.first == HttpStatusCode.Created }, "Results: $results")
            assertEquals(
                5,
                results.count { it.first == HttpStatusCode.Conflict && it.second == "ALREADY_CHECKED_IN" },
                "Results: $results",
            )

            val (activeCheckIns, remainingSessions) = transaction(dbHandleRef!!.database) {
                val activeCount = CheckInsTable.selectAll()
                    .where {
                        (CheckInsTable.memberId eq member.id) and
                            (CheckInsTable.status eq CheckInStatus.CHECKED_IN.name)
                    }
                    .count()
                val sessions = SubscriptionsTable.selectAll()
                    .where { SubscriptionsTable.id eq sub.id }
                    .single()[SubscriptionsTable.remainingSessions]
                activeCount to sessions
            }
            assertEquals(1L, activeCheckIns)
            assertEquals(9, remainingSessions)
        }

    @Test
    fun `keyless manual backups fail closed by default in development and demo`() {
        assertBackupKeyRequired(tempConfig())
        assertBackupKeyRequired(tempConfig().copy(demoSeedEnabled = true))
        assertBackupKeyRequired(tempConfig().copy(env = "demo", demoSeedEnabled = true))
    }

    @Test
    fun `manual backup without a key is denied when plaintext backups are explicitly disabled`() =
        assertBackupKeyRequired(tempConfig().copy(allowPlaintextBackup = false))

    private fun assertBackupKeyRequired(config: ServerConfig) =
        testApplication {
            application { gymProModule(config) }
            val client = jsonClient()
            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            val response = client.post("/api/v1/admin/backup") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
            }
            assertEquals(HttpStatusCode.InternalServerError, response.status)
            assertEquals("BACKUP_KEY_REQUIRED", response.body<ApiErrorResponse>().error.code)
            assertFalse(File(config.backupDir).exists())
        }

    @Test
    fun `manual backup without a key succeeds with plaintext when plaintext backups are enabled`() =
        testApplication {
            val config = tempConfig().copy(allowPlaintextBackup = true)
            application { gymProModule(config) }
            val client = jsonClient()
            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            val response = client.post("/api/v1/admin/backup") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
            }
            assertEquals(HttpStatusCode.Created, response.status)
            val backup = response.body<BackupResponse>()
            assertFalse(backup.encrypted)
            assertTrue(backup.filename.endsWith(".db"))
            val backupFile = File(config.backupDir, backup.filename)
            assertTrue(backupFile.isFile)
            assertEquals(backupFile.length(), backup.sizeBytes)
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `scheduler makes an encrypted backup after 30 seconds then follows the configured interval`() = runTest {
        val tempDir = Files.createTempDirectory("gym-pro-scheduler-bkp-")
        try {
            val offsiteDir = tempDir.resolve("offsite").toFile().apply { mkdir() }
            val config = tempConfig(tempDir)
            val primaryDir = File(config.backupDir).apply { mkdir() }
            val staleBackups = listOf(primaryDir, offsiteDir).map { dir ->
                File(dir, "gym-pro-backup-stale.db.enc").apply {
                    writeText("expired")
                    assertTrue(setLastModified(1L))
                }
            }

            val dbHandle = DatabaseFactory.init(config.dbUrl)
            try {
                val service = BackupService(
                    dbHandle = dbHandle,
                    backupDirPath = config.backupDir,
                    encryptionKey = "test-scheduled-backup-key-for-regression-tests!",
                    offsiteDirPath = offsiteDir.absolutePath,
                )
                service.scheduleIn(backgroundScope, interval = 2.hours)

                advanceTimeBy(29.seconds)
                runCurrent()
                assertEquals(listOf(staleBackups.first()), primaryDir.listFiles()?.toList())
                advanceTimeBy(1.seconds)
                runCurrent()

                assertTrue(staleBackups.none { it.exists() })
                val backup = primaryDir.listFiles()?.single() ?: error("Missing scheduled backup")
                assertTrue(backup.name.endsWith(".db.enc"))
                assertTrue(service.latestBackupInfo().lastBackupEncrypted)
                assertEquals(backup.name, offsiteDir.listFiles()?.single()?.name)
                assertTrue(backup.readBytes().contentEquals(File(offsiteDir, backup.name).readBytes()))

                advanceTimeBy(2.hours)
                runCurrent()
                assertEquals(2, primaryDir.listFiles()?.size)
                assertEquals(2, offsiteDir.listFiles()?.size)
            } finally {
                dbHandle.close()
            }
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `encrypted backup with offsite copy decrypts cleanly, rejects wrong key, verifies integrity and retention`() =
        testApplication {
            val tempDir = Files.createTempDirectory("gym-pro-enc-bkp-")
            val offsiteDir = tempDir.resolve("offsite").toFile()
            val encryptionKey = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
            val config = tempConfig(
                tempDir = tempDir,
                backupEncryptionKey = encryptionKey,
                backupRetentionDays = 2,
                backupOffsiteDir = offsiteDir.absolutePath,
            )

            application { gymProModule(config) }
            val client = jsonClient()
            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateMemberRequest("عضو بکاپ رمزشده", "09129998877"))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            // Create an expired backup file older than 2 days in primary and offsite dirs
            val primaryDir = File(config.backupDir).apply { mkdirs() }
            offsiteDir.mkdirs()
            val staleTime = System.currentTimeMillis() - 5L * 24L * 60L * 60L * 1000L
            val stalePrimary = File(primaryDir, "gym-pro-backup-20200101-000000-stale1.db.enc").apply {
                writeText("stale")
                setLastModified(staleTime)
            }
            val staleOffsite = File(offsiteDir, "gym-pro-backup-20200101-000000-stale1.db.enc").apply {
                writeText("stale")
                setLastModified(staleTime)
            }

            val backupResp = client.post("/api/v1/admin/backup") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<BackupResponse>()

            assertTrue(backupResp.encrypted)
            assertTrue(backupResp.filename.endsWith(".db.enc"))

            // Retention pruned stale files
            assertFalse(stalePrimary.exists())
            assertFalse(staleOffsite.exists())

            val primaryEncFile = File(primaryDir, backupResp.filename)
            val offsiteEncFile = File(offsiteDir, backupResp.filename)
            assertTrue(primaryEncFile.isFile && primaryEncFile.length() > 33L)
            assertTrue(offsiteEncFile.isFile && offsiteEncFile.length() == primaryEncFile.length())

            // Zero unencrypted .db or .tmp.db files left in primaryDir or offsiteDir
            val plainLeftovers = (primaryDir.listFiles()?.toList().orEmpty() + offsiteDir.listFiles()?.toList().orEmpty())
                .filter { it.name.endsWith(".db") || it.name.endsWith(".tmp.db") }
            assertTrue(plainLeftovers.isEmpty(), "Found unexpected plaintext DB files: $plainLeftovers")

            // Wrong passphrase -> AEADBadTagException
            val badDecryptTarget = tempDir.resolve("bad-decrypt.db").toFile()
            assertFailsWith<AEADBadTagException> {
                BackupCrypto.decryptFile(primaryEncFile, badDecryptTarget, "WrongPassphrase!")
            }
            assertFalse(badDecryptTarget.exists())

            // Correct passphrase -> valid SQLite DB + integrity_check == ok + valid audit chain
            val decryptedDbFile = tempDir.resolve("restored-decrypted.db").toFile()
            BackupCrypto.decryptFile(offsiteEncFile, decryptedDbFile, encryptionKey)
            assertTrue(decryptedDbFile.isFile && decryptedDbFile.length() > 0L)

            val restoredHandle = DatabaseFactory.init("jdbc:sqlite:${decryptedDbFile.absolutePath}")
            try {
                val integrityResult = restoredHandle.dataSource.connection.use { conn ->
                    conn.createStatement().use { stmt ->
                        stmt.executeQuery("PRAGMA integrity_check;").use { rs ->
                            if (rs.next()) rs.getString(1) else null
                        }
                    }
                }
                assertEquals("ok", integrityResult)

                val memberCount = transaction(restoredHandle.database) {
                    MembersTable.selectAll().count()
                }
                assertEquals(1L, memberCount)

                val auditVerify = AuditService.verifyChain(restoredHandle.database)
                assertTrue(auditVerify.valid, auditVerify.message)
                assertNull(auditVerify.brokenAtSequence)
            } finally {
                restoredHandle.close()
            }

            // Offsite unavailable (pointing at a regular file) must log warning and NOT fail primary backup
            val blockedOffsite = tempDir.resolve("not-a-directory.txt").toFile().apply { writeText("blocker") }
            val secondaryHandle = DatabaseFactory.init(config.dbUrl)
            try {
                val serviceWithLiveHandle = BackupService(
                    dbHandle = secondaryHandle,
                    backupDirPath = config.backupDir,
                    encryptionKey = encryptionKey,
                    backupRetentionDays = 0,
                    offsiteDirPath = blockedOffsite.absolutePath,
                )
                val secondBackup = serviceWithLiveHandle.createOnlineBackup(staffId = null)
                assertTrue(secondBackup.encrypted)
                assertTrue(File(primaryDir, secondBackup.filename).isFile)
            } finally {
                secondaryHandle.close()
            }
        }

    @Test
    fun `admin health counts uncheckpointed SQLite WAL and SHM bytes with JDBC query parameters`() =
        testApplication {
            val tempDir = Files.createTempDirectory("gym-pro-health-wal-")
            val dbFile = tempDir.resolve("health test.db").toFile()
            val walFile = File("${dbFile.path}-wal")
            val shmFile = File("${dbFile.path}-shm")
            val config = tempConfig(tempDir).copy(dbUrl = "jdbc:sqlite:${dbFile.path}?busy_timeout=5000")
            var dbHandle: DatabaseHandle? = null
            application { dbHandle = gymProModule(config) }

            val client = jsonClient()
            val ownerToken = client.login("owner", "OwnerPassword123").accessToken
            checkNotNull(dbHandle).dataSource.connection.use { connection ->
                connection.autoCommit = true
                connection.createStatement().use { statement ->
                    statement.executeQuery("PRAGMA journal_mode").use { rows ->
                        assertTrue(rows.next())
                        assertEquals("wal", rows.getString(1))
                    }
                    statement.execute("PRAGMA wal_autocheckpoint = 0")
                    statement.execute("PRAGMA wal_checkpoint(TRUNCATE)")
                }
            }
            assertEquals(0L, walFile.length())

            client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateMemberRequest("عضو تست سلامت", "09120000063"))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            assertTrue(dbFile.isFile)
            assertTrue(walFile.isFile && walFile.length() > 32L, "Expected uncheckpointed frames in the WAL")
            assertTrue(shmFile.isFile && shmFile.length() > 0L)
            val measuredBytes = dbFile.length() + walFile.length() + shmFile.length()
            val health = client.get("/api/v1/admin/health") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<SystemHealthDto>()

            assertEquals("ok", health.dbStatus)
            assertTrue(health.dbDiskFreeBytes > 0L)
            assertEquals(measuredBytes, health.dbSizeBytes)
            assertTrue(health.dbSizeBytes > dbFile.length())
            assertTrue(health.dbSizeBytes > 4096L)
        }

    @Test
    fun `admin health and recent logs enforce rbac, reflect live websocket count, and redact secrets`() =
        testApplication {
            val tempDir = Files.createTempDirectory("gym-pro-obs-")
            val logDir = tempDir.resolve("logs").toFile().apply { mkdirs() }
            File(logDir, "gympro-server.log").writeText(
                listOf(
                    "2026-12-09 10:00:00 INFO [main] Server booted on 127.0.0.1:8080",
                    "2026-12-09 10:00:01 INFO [nio] 200 OK: GET - /api/v1/dashboard/summary Authorization: Bearer secret.jwt.token",
                    "2026-12-09 10:00:02 INFO [ws] WS connected /ws/v1/live?token=secret.ws.jwt",
                ).joinToString("\n"),
                Charsets.UTF_8,
            )

            val config = tempConfig(
                tempDir = tempDir,
                backupEncryptionKey = "HealthTestKey123!",
                logDir = logDir.absolutePath,
            )
            application { gymProModule(config) }
            val client = jsonClient()

            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            // Create MANAGER and RECEPTIONIST
            client.post("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateStaffRequest(
                        fullName = "مدیر تست سلامت",
                        username = "mgr_health",
                        mobile = "09120000051",
                        role = StaffRole.MANAGER,
                        password = "ManagerPassword123",
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }
            val managerToken = client.login("mgr_health", "ManagerPassword123").accessToken

            client.post("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateStaffRequest(
                        fullName = "پذیرش تست سلامت",
                        username = "recep_health",
                        mobile = "09120000052",
                        role = StaffRole.RECEPTIONIST,
                        password = "RecepPassword123",
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }
            val recepToken = client.login("recep_health", "RecepPassword123").accessToken

            // RECEPTIONIST denied on both /admin/health and /admin/logs/recent
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/api/v1/admin/health") {
                    header(HttpHeaders.Authorization, "Bearer $recepToken")
                }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/api/v1/admin/logs/recent") {
                    header(HttpHeaders.Authorization, "Bearer $recepToken")
                }.status,
            )

            // MANAGER allowed on /admin/health (initially MISSING backup), denied on /admin/logs/recent
            val initialHealth = client.get("/api/v1/admin/health") {
                header(HttpHeaders.Authorization, "Bearer $managerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<SystemHealthDto>()
            assertEquals("ok", initialHealth.dbStatus)
            assertEquals("MISSING", initialHealth.backupStatus)
            assertTrue(initialHealth.dbDiskFreeBytes > 0L)
            assertEquals(0, initialHealth.activeWebSocketClients)

            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/api/v1/admin/logs/recent") {
                    header(HttpHeaders.Authorization, "Bearer $managerToken")
                }.status,
            )

            // Trigger encrypted backup -> backupStatus becomes OK, lastBackupEncrypted = true
            client.post("/api/v1/admin/backup") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            // Connect a live WebSocket client and check activeWebSocketClients == 1
            val wsClient = createClient { install(WebSockets) }
            val wsReady = CompletableDeferred<Unit>()
            val wsHold = CompletableDeferred<Unit>()
            coroutineScope {
                val wsJob = launch {
                    wsClient.webSocket("/ws/v1/live?token=$ownerToken") {
                        val firstFrame = incoming.receive()
                        assertTrue(firstFrame is Frame.Text)
                        wsReady.complete(Unit)
                        wsHold.await()
                        close()
                    }
                }
                wsReady.await()

                val liveHealth = client.get("/api/v1/admin/health") {
                    header(HttpHeaders.Authorization, "Bearer $ownerToken")
                }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<SystemHealthDto>()
                assertEquals("OK", liveHealth.backupStatus)
                assertTrue(liveHealth.lastBackupEncrypted)
                assertNotNull(liveHealth.lastBackupAtMs)
                assertEquals(1, liveHealth.activeWebSocketClients)

                wsHold.complete(Unit)
                wsJob.join()
            }
            // Brief yield for server finally block to decrement active client counter
            repeat(10) {
                val after = client.get("/api/v1/admin/health") {
                    header(HttpHeaders.Authorization, "Bearer $ownerToken")
                }.body<SystemHealthDto>()
                if (after.activeWebSocketClients == 0) return@repeat
                delay(25.milliseconds)
            }
            val afterDisconnectHealth = client.get("/api/v1/admin/health") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.body<SystemHealthDto>()
            assertEquals(0, afterDisconnectHealth.activeWebSocketClients)

            // OWNER reads recent logs -> 200 and secrets redacted
            val logResp = client.get("/api/v1/admin/logs/recent?lines=2") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }
            assertEquals(HttpStatusCode.OK, logResp.status)
            val logBody = logResp.bodyAsText()
            assertFalse(logBody.contains("secret.jwt.token"))
            assertFalse(logBody.contains("secret.ws.jwt"))
            assertTrue(logBody.contains("***REDACTED***"))
            assertEquals(2, logBody.lines().size)
        }
}
