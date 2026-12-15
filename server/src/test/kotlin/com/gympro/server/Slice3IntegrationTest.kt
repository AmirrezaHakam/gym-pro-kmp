package com.gympro.server

import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.domain.dto.AuditVerifyResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.dto.CloseShiftRequest
import com.gympro.domain.dto.CreateExpenseRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateProductRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.LiveEventDto
import com.gympro.domain.dto.LiveMetricsSnapshotDto
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.dto.PosCheckoutItemRequest
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.ShiftSummaryDto
import com.gympro.domain.model.AuditLog
import com.gympro.domain.model.Expense
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.Product
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import com.gympro.server.config.ServerConfig
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class Slice3IntegrationTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun tempConfig(): Pair<ServerConfig, File> {
        val tempDir = Files.createTempDirectory("gym-pro-slice3-test-")
        val dbFile = tempDir.resolve("test-gym-s3.db").toAbsolutePath()
        val backupDir = tempDir.resolve("backups").toFile()
        val config = ServerConfig(
            dbUrl = "jdbc:sqlite:$dbFile",
            jwtSecret = "test-secret-key-32-bytes-minimum!!",
            seedEnabled = true,
            seedOwnerPassword = "OwnerPassword123",
            backupDir = backupDir.absolutePath,
            allowPlaintextBackup = true,
            enableBackupScheduler = false,
            skipInitialOwnerPasswordRotationForTests = true,
        )
        return config to dbFile.toFile()
    }

    private fun io.ktor.server.testing.ApplicationTestBuilder.jsonClient(): HttpClient =
        createClient {
            install(ContentNegotiation) {
                json(json)
            }
            install(WebSockets)
        }

    private suspend fun HttpClient.login(username: String, password: String): AuthResponse =
        post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username, password, "dev-${UUID.randomUUID()}", "TestPC"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body()

    @Test
    fun `cash expense reduces expected cash while bank expense leaves drawer untouched and payroll enforces rbac`() =
        testApplication {
            val (config, _) = tempConfig()
            application { gymProModule(config) }
            val client = jsonClient()

            val ownerToken = client.login("owner", "OwnerPassword123").accessToken
            client.post("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateStaffRequest(
                        fullName = "پذیرش تست",
                        username = "recep1",
                        mobile = "09120000010",
                        role = StaffRole.RECEPTIONIST,
                        password = "RecepPassword123",
                        pin = "1234",
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val recepToken = client.login("recep1", "RecepPassword123").accessToken

            // Open shift with 1_000_000 opening cash
            client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت صبح", 1_000_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            // Receptionist records cash supplies expense (150_000) -> reduces expected drawer cash
            val cashExpResp = client.post("/api/v1/expenses") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateExpenseRequest(
                        title = "خرید آب و دستمال",
                        category = ExpenseCategory.SUPPLIES_RESTOCK,
                        amountToman = 150_000L,
                        paidFrom = ExpensePaidFrom.CASH_DRAWER,
                    )
                )
            }
            assertEquals(HttpStatusCode.Created, cashExpResp.status)
            val cashExp = cashExpResp.body<Expense>()
            assertEquals(ExpensePaidFrom.CASH_DRAWER, cashExp.paidFrom)

            // Receptionist blocked from COACH_PAYOUT / STAFF_SALARY (403)
            val payrollBlocked = client.post("/api/v1/expenses") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateExpenseRequest(
                        title = "حقوق مربی",
                        category = ExpenseCategory.COACH_PAYOUT,
                        amountToman = 500_000L,
                        paidFrom = ExpensePaidFrom.BANK_ACCOUNT,
                    )
                )
            }
            assertEquals(HttpStatusCode.Forbidden, payrollBlocked.status)

            // Owner records BANK_ACCOUNT coach payout -> does NOT change drawer cash
            val bankExpResp = client.post("/api/v1/expenses") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateExpenseRequest(
                        title = "حقوق مربی شیفت",
                        category = ExpenseCategory.COACH_PAYOUT,
                        amountToman = 500_000L,
                        paidFrom = ExpensePaidFrom.BANK_ACCOUNT,
                    )
                )
            }
            assertEquals(HttpStatusCode.Created, bankExpResp.status)

            val shift = client.get("/api/v1/shifts/current") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.body<ShiftDetailDto>()
            // 1_000_000 - 150_000 = 850_000 (500_000 from BANK_ACCOUNT untouched)
            assertEquals(850_000L, shift.liveExpectedCashToman)

            val expensesPage = client.get("/api/v1/expenses") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.body<PagedResponse<Expense>>()
            assertEquals(2L, expensesPage.totalCount)
        }

    @Test
    fun `shift close records discrepancy prevents double close and blocks mutations until reopened`() =
        testApplication {
            val (config, _) = tempConfig()
            application { gymProModule(config) }
            val client = jsonClient()

            val ownerToken = client.login("owner", "OwnerPassword123").accessToken
            val openResp = client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت عصر", 500_000L))
            }.body<ShiftDetailDto>()

            // Create product & do cash POS sale of 200_000
            val product = client.post("/api/v1/products") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateProductRequest(
                        sku = "DRINK-WATER",
                        name = "آب معدنی",
                        category = "DRINK",
                        salePriceToman = 20_000L,
                        initialStockQty = 50,
                        initialUnitCostToman = 10_000L,
                    )
                )
            }.body<Product>()

            client.post("/api/v1/pos/checkout") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    PosCheckoutRequest(
                        items = listOf(PosCheckoutItemRequest(product.id, 10)),
                        payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 200_000L)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            // Close shift with actual counted 620_000 (expected = 700_000 -> discrepancy = -80_000)
            val closeResp = client.post("/api/v1/shifts/${openResp.shift.id}/close") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CloseShiftRequest(actualCountedCashToman = 620_000L, notes = "کسری ۸۰ هزار تومانی"))
            }
            assertEquals(HttpStatusCode.OK, closeResp.status)
            val closed = closeResp.body<ShiftDetailDto>()
            assertEquals(ShiftStatus.CLOSED, closed.shift.status)
            assertEquals(700_000L, closed.shift.expectedCashToman)
            assertEquals(620_000L, closed.shift.actualCountedCashToman)
            assertEquals(-80_000L, closed.shift.discrepancyToman)

            // Double close -> 409 SHIFT_ALREADY_CLOSED
            val doubleClose = client.post("/api/v1/shifts/${openResp.shift.id}/close") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CloseShiftRequest(actualCountedCashToman = 620_000L))
            }
            assertEquals(HttpStatusCode.Conflict, doubleClose.status)
            assertEquals("SHIFT_ALREADY_CLOSED", doubleClose.body<ApiErrorResponse>().error.code)

            // POS checkout without open shift -> 409 NO_OPEN_SHIFT
            val posAfterClose = client.post("/api/v1/pos/checkout") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    PosCheckoutRequest(
                        items = listOf(PosCheckoutItemRequest(product.id, 1)),
                        payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 20_000L)),
                    )
                )
            }
            assertEquals(HttpStatusCode.Conflict, posAfterClose.status)
            assertEquals("NO_OPEN_SHIFT", posAfterClose.body<ApiErrorResponse>().error.code)

            // Shift history shows closed shift
            val history = client.get("/api/v1/shifts") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.body<PagedResponse<ShiftSummaryDto>>()
            assertEquals(1L, history.totalCount)
            assertEquals(-80_000L, history.items.first().shift.discrepancyToman)
        }

    @Test
    fun `audit chain verify passes on valid logs and detects direct SQL tampering`() = testApplication {
        val (config, dbFile) = tempConfig()
        application { gymProModule(config) }
        val client = jsonClient()

        val ownerToken = client.login("owner", "OwnerPassword123").accessToken

        // Generate several audit records via API
        client.post("/api/v1/shifts/open") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(OpenShiftRequest("شیفت تست", 100_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }

        client.post("/api/v1/expenses") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(CreateExpenseRequest("هزینه تست", ExpenseCategory.OTHER, 10_000L, ExpensePaidFrom.CASH_DRAWER))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }

        val logsPage = client.get("/api/v1/audit-logs") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<PagedResponse<AuditLog>>()
        assertTrue(logsPage.totalCount >= 2L)

        // Verify valid chain
        val validResp = client.post("/api/v1/audit-logs/verify") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody("{}")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<AuditVerifyResponse>()
        assertTrue(validResp.valid)
        assertTrue(validResp.totalRecords >= 2L)

        // Tamper directly with row #2 in SQLite (mutate metadata_json)
        DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { conn ->
            conn.createStatement().use { stmt ->
                stmt.executeUpdate("UPDATE audit_logs SET metadata_json = '{\"tampered\":true}' WHERE sequence_number = 2")
            }
        }

        val tamperedResp = client.post("/api/v1/audit-logs/verify") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody("{}")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<AuditVerifyResponse>()
        assertFalse(tamperedResp.valid)
        assertEquals(2L, tamperedResp.brokenAtSequence)
    }

    @Test
    fun `websocket live stream requires auth and emits snapshot and mutation events`() = testApplication {
        val (config, _) = tempConfig()
        application { gymProModule(config) }
        val client = jsonClient()

        // Unauthenticated WS handshake attempt fails (server responds 401 before upgrading)
        val unauthResult = runCatching {
            client.webSocket("/ws/v1/live") { }
        }
        assertTrue(unauthResult.isFailure)

        val ownerToken = client.login("owner", "OwnerPassword123").accessToken

        client.post("/api/v1/shifts/open") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(OpenShiftRequest("شیفت لایو", 300_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }

        val product = client.post("/api/v1/products") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateProductRequest(
                    sku = "PRO-WHEY",
                    name = "پروتئین وی",
                    category = "SUPPLEMENT",
                    salePriceToman = 100_000L,
                    initialStockQty = 5,
                    initialUnitCostToman = 60_000L,
                    minStockAlert = 3,
                )
            )
        }.body<Product>()

        val receivedTypes = mutableListOf<String>()
        client.webSocket(
            path = "/ws/v1/live",
            request = {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            },
        ) {
            // 1. Initial snapshot frame
            val firstFrame = withTimeout(3_000L) { incoming.receive() } as Frame.Text
            val firstEvent = json.decodeFromString<LiveEventDto>(firstFrame.readText())
            assertEquals("LIVE_METRICS_SNAPSHOT", firstEvent.type)
            val snap1 = json.decodeFromString<LiveMetricsSnapshotDto>(firstEvent.payloadJson)
            assertEquals(300_000L, snap1.liveShiftCashToman)

            // 2. Trigger POS checkout of 3 units (stock drops to 2 <= minStockAlert 3 -> triggers ALERT_RAISED + INVOICE_CREATED + LIVE_METRICS_SNAPSHOT)
            client.post("/api/v1/pos/checkout") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    PosCheckoutRequest(
                        items = listOf(PosCheckoutItemRequest(product.id, 3)),
                        payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 300_000L)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            repeat(3) {
                val frame = withTimeout(3_000L) { incoming.receive() } as Frame.Text
                val evt = json.decodeFromString<LiveEventDto>(frame.readText())
                receivedTypes += evt.type
            }
        }

        assertTrue("ALERT_RAISED" in receivedTypes)
        assertTrue("INVOICE_CREATED" in receivedTypes)
        assertTrue("LIVE_METRICS_SNAPSHOT" in receivedTypes)
    }

    @Test
    fun `online backup vacuum into creates valid sqlite snapshot and enforces owner rbac across slice 3 endpoints`() =
        testApplication {
            val (config, _) = tempConfig()
            application { gymProModule(config) }
            val client = jsonClient()

            val ownerToken = client.login("owner", "OwnerPassword123").accessToken
            client.post("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateStaffRequest(
                        fullName = "پذیرش",
                        username = "recep2",
                        mobile = "09120000020",
                        role = StaffRole.RECEPTIONIST,
                        password = "RecepPassword123",
                    )
                )
            }
            client.post("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateStaffRequest(
                        fullName = "مدیر",
                        username = "mgr1",
                        mobile = "09120000021",
                        role = StaffRole.MANAGER,
                        password = "MgrPassword123",
                    )
                )
            }
            val recepToken = client.login("recep2", "RecepPassword123").accessToken
            val mgrToken = client.login("mgr1", "MgrPassword123").accessToken

            // RBAC checks
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/api/v1/dashboard/summary") { header(HttpHeaders.Authorization, "Bearer $recepToken") }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/api/v1/audit-logs") { header(HttpHeaders.Authorization, "Bearer $recepToken") }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/api/v1/shifts") { header(HttpHeaders.Authorization, "Bearer $recepToken") }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client.post("/api/v1/admin/backup") {
                    header(HttpHeaders.Authorization, "Bearer $mgrToken")
                    header("Idempotency-Key", UUID.randomUUID().toString())
                }.status,
            )
            val mgrVerifyResp = client.post("/api/v1/audit-logs/verify") {
                header(HttpHeaders.Authorization, "Bearer $mgrToken")
            }
            assertEquals(HttpStatusCode.OK, mgrVerifyResp.status)
            assertTrue(mgrVerifyResp.body<AuditVerifyResponse>().valid)

            // Seed data for dashboard metrics
            client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت اصلی", 200_000L))
            }
            val plan = client.post("/api/v1/plans") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreatePlanRequest("پکیج تست", PlanType.SESSION_PACK, 30, 2, 0, 900_000L))
            }.body<MembershipPlan>()
            val member = client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateMemberRequest("عضو داشبورد", "09120000099"))
            }.body<com.gympro.domain.dto.MemberDetailDto>().member
            client.post("/api/v1/subscriptions") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateSubscriptionRequest(
                        memberId = member.id,
                        planId = plan.id,
                        payments = listOf(PaymentSplitDto(PaymentChannel.POS_CARD, 900_000L)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            // Owner dashboard summary
            val dashboard = client.get("/api/v1/dashboard/summary") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<OwnerDashboardDto>()
            assertEquals(900_000L, dashboard.todayRevenueToman)
            assertEquals(900_000L, dashboard.todaySubscriptionRevenueToman)
            assertEquals(1, dashboard.expiringSubscriptions.size) // remainingSessions == 2 <= 2

            // Trigger VACUUM INTO online backup as OWNER
            val backupResp = client.post("/api/v1/admin/backup") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<BackupResponse>()

            assertFalse(backupResp.encrypted)
            val backupFile = File(config.backupDir, backupResp.filename)
            assertTrue(backupFile.exists())
            assertTrue(backupFile.length() > 0L)

            // Verify backup SQLite DB is readable and contains members row
            DriverManager.getConnection("jdbc:sqlite:${backupFile.absolutePath}").use { conn ->
                conn.createStatement().use { stmt ->
                    val rs = stmt.executeQuery("SELECT COUNT(*) FROM members")
                    assertTrue(rs.next())
                    assertEquals(1, rs.getInt(1))
                }
            }
        }

    @Test
    fun `owner dashboard weeklyTrend returns 7 oldest-to-newest buckets excluding voided invoices and voided checkins`() =
        testApplication {
            val (config, dbFile) = tempConfig()
            application { gymProModule(config) }
            val client = jsonClient()

            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            val openShiftResp = client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت ترند", 200_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<ShiftDetailDto>()

            val plan = client.post("/api/v1/plans") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreatePlanRequest("پکیج ترند", PlanType.UNLIMITED_TIME, 30, null, 0, 800_000L))
            }.body<MembershipPlan>()

            val member = client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateMemberRequest("عضو ترند", "09120000123"))
            }.body<com.gympro.domain.dto.MemberDetailDto>().member

            val subDetail = client.post("/api/v1/subscriptions") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateSubscriptionRequest(
                        memberId = member.id,
                        planId = plan.id,
                        payments = listOf(PaymentSplitDto(PaymentChannel.POS_CARD, 800_000L)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<com.gympro.domain.dto.CreateSubscriptionResponse>()

            val product = client.post("/api/v1/products") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateProductRequest(
                        sku = "TREND-01",
                        name = "نوشابه انرژی",
                        category = "DRINK",
                        salePriceToman = 100_000L,
                        initialStockQty = 20,
                        initialUnitCostToman = 60_000L,
                    )
                )
            }.body<Product>()

            // Backdated paid invoice (moved 2 days ago via SQL below)
            val pastInvoice = client.post("/api/v1/pos/checkout") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    PosCheckoutRequest(
                        items = listOf(PosCheckoutItemRequest(product.id, 1)),
                        payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 100_000L)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<com.gympro.domain.model.Invoice>()

            // Voided invoice today -> must NOT count in revenue
            val voidTargetInvoice = client.post("/api/v1/pos/checkout") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    PosCheckoutRequest(
                        items = listOf(PosCheckoutItemRequest(product.id, 2)),
                        payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 200_000L)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<com.gympro.domain.model.Invoice>()

            client.post("/api/v1/invoices/${voidTargetInvoice.id}/void") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(com.gympro.domain.dto.VoidInvoiceRequest("خطای تست"))
            }.also { assertEquals(HttpStatusCode.OK, it.status) }

            // Check-in 1 today, Check-in 2 today voided, plus a backdated check-in row 2 days ago
            val chk1 = client.post("/api/v1/check-ins") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    com.gympro.domain.dto.CreateCheckInRequest(
                        memberId = member.id,
                        subscriptionId = subDetail.subscription.id,
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<com.gympro.domain.dto.CheckInResultDto>().checkIn

            client.post("/api/v1/check-ins/${chk1.id}/checkout") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
            }.also { assertEquals(HttpStatusCode.OK, it.status) }

            val chkVoid = client.post("/api/v1/check-ins") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    com.gympro.domain.dto.CreateCheckInRequest(
                        memberId = member.id,
                        subscriptionId = subDetail.subscription.id,
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<com.gympro.domain.dto.CheckInResultDto>().checkIn

            client.post("/api/v1/check-ins/${chkVoid.id}/void") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(com.gympro.domain.dto.VoidCheckInRequest("ورود اشتباه"))
            }.also { assertEquals(HttpStatusCode.OK, it.status) }

            val twoDaysAgoMs = System.currentTimeMillis() - 2L * 86_400_000L
            DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { conn ->
                conn.prepareStatement("UPDATE invoices SET created_at_ms = ? WHERE id = ?").use { ps ->
                    ps.setLong(1, twoDaysAgoMs)
                    ps.setString(2, pastInvoice.id)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    """
                    INSERT INTO check_ins (
                        id, member_id, subscription_id, locker_id, shift_id, staff_id,
                        idempotency_key, session_deducted, status, checked_in_at_ms, checked_out_at_ms, notes
                    ) VALUES (?, ?, ?, NULL, ?, ?, ?, 0, 'CHECKED_OUT', ?, ?, '')
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, "chk-past-1")
                    ps.setString(2, member.id)
                    ps.setString(3, subDetail.subscription.id)
                    ps.setString(4, openShiftResp.shift.id)
                    ps.setString(5, openShiftResp.shift.openedByStaffId)
                    ps.setString(6, UUID.randomUUID().toString())
                    ps.setLong(7, twoDaysAgoMs)
                    ps.setLong(8, twoDaysAgoMs + 3_600_000L)
                    ps.executeUpdate()
                }
            }

            val dashboard = client.get("/api/v1/dashboard/summary") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<OwnerDashboardDto>()

            val trend = dashboard.weeklyTrend
            assertEquals(7, trend.size)
            for (i in 1 until trend.size) {
                assertEquals(86_400_000L, trend[i].dateEpochMs - trend[i - 1].dateEpochMs)
            }
            // Bucket 4 is 2 days ago; Bucket 6 is today
            assertEquals(100_000L, trend[4].revenueToman)
            assertEquals(1, trend[4].checkInsCount)
            assertEquals(800_000L, trend[6].revenueToman)
            assertEquals(1, trend[6].checkInsCount)
            assertEquals(0L, trend[0].revenueToman)
            assertEquals(0, trend[0].checkInsCount)
        }
}
