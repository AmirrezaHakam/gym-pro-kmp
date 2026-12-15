package com.gympro.server

import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.dto.ChangePasswordRequest
import com.gympro.domain.dto.CheckInResultDto
import com.gympro.domain.dto.CloseShiftRequest
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateExpenseRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateProductRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.CreateSubscriptionResponse
import com.gympro.domain.dto.ItemsResponse
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.dto.PosCheckoutItemRequest
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.dto.RefreshTokenRequest
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.dto.SystemInfoDto
import com.gympro.domain.dto.WalletTopUpRequest
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.Product
import com.gympro.domain.model.StaffRole
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.CashLedgerTable
import com.gympro.server.db.DatabaseFactory
import com.gympro.server.db.MembersTable
import com.gympro.server.db.ShiftsTable
import com.gympro.server.service.AuditService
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
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HardeningV101IntegrationTest {

    private fun tempConfig(
        env: String = "development",
        demoSeedEnabled: Boolean = false,
        seedOwnerPassword: String? = "OwnerPassword123",
        skipInitialOwnerPasswordRotationForTests: Boolean = true,
        webDir: String? = null,
        corsAllowedOrigins: List<String> = emptyList(),
    ): ServerConfig {
        val tempDir = Files.createTempDirectory("gym-pro-v101-test-")
        val dbFile = tempDir.resolve("test-gym-v101.db").toAbsolutePath()
        return ServerConfig(
            env = env,
            dbUrl = "jdbc:sqlite:$dbFile",
            jwtSecret = "test-secret-key-32-bytes-minimum!!",
            seedEnabled = true,
            seedOwnerPassword = seedOwnerPassword,
            backupDir = tempDir.resolve("backups").toFile().absolutePath,
            backupEncryptionKey = if (env == "production") "test-production-backup-key-for-regression-tests!" else null,
            allowPlaintextBackup = true,
            enableBackupScheduler = false,
            corsAllowedOrigins = corsAllowedOrigins,
            webDir = webDir,
            demoSeedEnabled = demoSeedEnabled,
            skipInitialOwnerPasswordRotationForTests = skipInitialOwnerPasswordRotationForTests,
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
        deviceId: String = "test-dev-1",
    ): AuthResponse =
        post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(identifier, password, deviceId, "Integration Test"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body()

    @Test
    fun `cash drawer overdraft, receptionist ceiling, shift close rbac, discrepancy note, and persisted expected cash`() =
        testApplication {
            val config = tempConfig()
            var dbHandleRef: com.gympro.server.db.DatabaseHandle? = null
            application { dbHandleRef = gymProModule(config) }
            val client = jsonClient()

            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            client.post("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateStaffRequest(
                        fullName = "پذیرش تست",
                        username = "recep_fin",
                        mobile = "09120000010",
                        role = StaffRole.RECEPTIONIST,
                        password = "RecepPassword123",
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }
            val recepToken = client.login("recep_fin", "RecepPassword123").accessToken

            // Open shift with 200,000 Toman float
            val openedShift = client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت تست مالی", 200_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<ShiftDetailDto>()

            // Overdraft rejection: 250,000 > 200,000 live expected cash -> 409 INSUFFICIENT_DRAWER_CASH
            val overdraftResp = client.post("/api/v1/expenses") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateExpenseRequest(
                        title = "خرید بیش از موجودی صندوق",
                        category = ExpenseCategory.SUPPLIES_RESTOCK,
                        amountToman = 250_000L,
                        paidFrom = ExpensePaidFrom.CASH_DRAWER,
                    )
                )
            }
            assertEquals(HttpStatusCode.Conflict, overdraftResp.status)
            assertEquals("INSUFFICIENT_DRAWER_CASH", overdraftResp.body<ApiErrorResponse>().error.code)

            // Overdraft rejection even when > 500,000 receptionist cap: 600,000 > 200,000 drawer cash -> 409 INSUFFICIENT_DRAWER_CASH
            val largeOverdraftResp = client.post("/api/v1/expenses") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateExpenseRequest(
                        title = "خرید کلان بیش از موجودی صندوق",
                        category = ExpenseCategory.SUPPLIES_RESTOCK,
                        amountToman = 600_000L,
                        paidFrom = ExpensePaidFrom.CASH_DRAWER,
                    )
                )
            }
            assertEquals(HttpStatusCode.Conflict, largeOverdraftResp.status)
            assertEquals("INSUFFICIENT_DRAWER_CASH", largeOverdraftResp.body<ApiErrorResponse>().error.code)

            // Add cash via wallet top-up (+500,000 -> live expected cash = 700,000)
            val member = client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateMemberRequest("عضو تست مالی", "۰۹۱۲۳۴۵۶۷۸۹"))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>().member
            assertEquals("09123456789", member.mobile)

            client.post("/api/v1/members/${member.id}/wallet-topup") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(WalletTopUpRequest(amountToman = 500_000L, paymentChannel = PaymentChannel.CASH))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            // Receptionist ceiling: 600,000 > 500,000 -> 403 RBAC_DENIED even though drawer has 700,000
            val ceilingResp = client.post("/api/v1/expenses") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateExpenseRequest(
                        title = "هزینه بالای سقف پذیرش",
                        category = ExpenseCategory.SUPPLIES_RESTOCK,
                        amountToman = 600_000L,
                        paidFrom = ExpensePaidFrom.CASH_DRAWER,
                    )
                )
            }
            assertEquals(HttpStatusCode.Forbidden, ceilingResp.status)
            assertEquals("RBAC_DENIED", ceilingResp.body<ApiErrorResponse>().error.code)

            // Owner records 100,000 cash expense -> expected cash = 600,000
            client.post("/api/v1/expenses") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateExpenseRequest(
                        title = "خرید ملزومات",
                        category = ExpenseCategory.SUPPLIES_RESTOCK,
                        amountToman = 100_000L,
                        paidFrom = ExpensePaidFrom.CASH_DRAWER,
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            // Verify persisted shifts.expected_cash_toman stays synchronized at 600,000
            val persistedExpectedCash = transaction(dbHandleRef!!.database) {
                ShiftsTable.selectAll()
                    .where { ShiftsTable.id eq openedShift.shift.id }
                    .single()[ShiftsTable.expectedCashToman]
            }
            assertEquals(600_000L, persistedExpectedCash)

            // Receptionist cannot close shift -> 403 RBAC_DENIED
            val recepCloseResp = client.post("/api/v1/shifts/${openedShift.shift.id}/close") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CloseShiftRequest(actualCountedCashToman = 600_000L, notes = ""))
            }
            assertEquals(HttpStatusCode.Forbidden, recepCloseResp.status)
            assertEquals("RBAC_DENIED", recepCloseResp.body<ApiErrorResponse>().error.code)

            // Owner closing with non-zero discrepancy and blank notes -> 400 DISCREPANCY_REASON_REQUIRED
            val missingNoteResp = client.post("/api/v1/shifts/${openedShift.shift.id}/close") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CloseShiftRequest(actualCountedCashToman = 580_000L, notes = "   "))
            }
            assertEquals(HttpStatusCode.BadRequest, missingNoteResp.status)
            assertEquals("DISCREPANCY_REASON_REQUIRED", missingNoteResp.body<ApiErrorResponse>().error.code)

            // Owner closing with valid explanation succeeds
            val closedShift = client.post("/api/v1/shifts/${openedShift.shift.id}/close") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CloseShiftRequest(actualCountedCashToman = 580_000L, notes = "کسری ۲۰ هزار تومانی"))
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<ShiftDetailDto>()
            assertEquals(-20_000L, closedShift.shift.discrepancyToman)
        }

    @Test
    fun `overlapping subscriptions rejected, auto-chaining works, and check-in selects currently active window`() =
        testApplication {
            application { gymProModule(tempConfig()) }
            val client = jsonClient()
            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت اشتراک", 100_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val plan = client.post("/api/v1/plans") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreatePlanRequest("پلن ۳۰ روزه تست", PlanType.UNLIMITED_TIME, 30, null, 5, 1_000_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MembershipPlan>()

            val member = client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateMemberRequest("عضو تمدید", "09128889900"))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>().member

            // First subscription (active right now)
            val sub1 = client.post("/api/v1/subscriptions") {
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

            // Explicit overlapping startsAtMs -> 409 OVERLAPPING_SUBSCRIPTION
            val overlapResp = client.post("/api/v1/subscriptions") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateSubscriptionRequest(
                        memberId = member.id,
                        planId = plan.id,
                        startsAtMs = sub1.startsAtMs + 86_400_000L,
                        payments = listOf(PaymentSplitDto(PaymentChannel.POS_CARD, plan.priceToman)),
                    )
                )
            }
            assertEquals(HttpStatusCode.Conflict, overlapResp.status)
            assertEquals("OVERLAPPING_SUBSCRIPTION", overlapResp.body<ApiErrorResponse>().error.code)

            // Renewal with startsAtMs == null auto-chains at sub1.effectiveEndsAtMs
            val sub2 = client.post("/api/v1/subscriptions") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateSubscriptionRequest(
                        memberId = member.id,
                        planId = plan.id,
                        startsAtMs = null,
                        payments = listOf(PaymentSplitDto(PaymentChannel.POS_CARD, plan.priceToman)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<CreateSubscriptionResponse>().subscription
            assertEquals(sub1.effectiveEndsAtMs, sub2.startsAtMs)

            // Check-in targeting chained future sub2 explicitly must fail with SUBSCRIPTION_NOT_STARTED_YET
            val futureCheckInResp = client.post("/api/v1/check-ins") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateCheckInRequest(memberId = member.id, subscriptionId = sub2.id))
            }
            assertEquals(HttpStatusCode.Conflict, futureCheckInResp.status)
            assertEquals("SUBSCRIPTION_NOT_STARTED_YET", futureCheckInResp.body<ApiErrorResponse>().error.code)

            // Auto-selection check-in (subscriptionId == null) picks sub1 (active at nowMs)
            val okCheckIn = client.post("/api/v1/check-ins") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateCheckInRequest(memberId = member.id, subscriptionId = null))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<CheckInResultDto>()
            assertEquals(sub1.id, okCheckIn.subscription.id)
        }

    @Test
    fun `production owner must change password, scoped rate limit has retry-after and owner unlock, malformed json returns 400`() =
        testApplication {
            application {
                gymProModule(
                    tempConfig(
                        env = "production",
                        skipInitialOwnerPasswordRotationForTests = false,
                    )
                )
            }
            val client = jsonClient()

            // Public system info
            val info = client.get("/api/v1/system/info")
                .also { assertEquals(HttpStatusCode.OK, it.status) }
                .body<SystemInfoDto>()
            assertFalse(info.demoMode)
            assertTrue(info.version.isNotBlank())

            // Production owner initially has mustChangePassword = true
            val initialAuth = client.login("owner", "OwnerPassword123", deviceId = "dev-owner")
            assertTrue(initialAuth.staff.mustChangePassword)

            // Weak password rejected with 400 WEAK_PASSWORD
            val weakPassResp = client.post("/api/v1/auth/change-password") {
                header(HttpHeaders.Authorization, "Bearer ${initialAuth.accessToken}")
                contentType(ContentType.Application.Json)
                setBody(ChangePasswordRequest("OwnerPassword123", "onlychars"))
            }
            assertEquals(HttpStatusCode.BadRequest, weakPassResp.status)
            assertEquals("WEAK_PASSWORD", weakPassResp.body<ApiErrorResponse>().error.code)

            // Valid password change clears mustChangePassword & revokes prior refresh token
            val changedStaff = client.post("/api/v1/auth/change-password") {
                header(HttpHeaders.Authorization, "Bearer ${initialAuth.accessToken}")
                contentType(ContentType.Application.Json)
                setBody(ChangePasswordRequest("OwnerPassword123", "NewStrongPass99"))
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<StaffSummaryDto>()
            assertFalse(changedStaff.mustChangePassword)

            val revokedRefreshResp = client.post("/api/v1/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody(RefreshTokenRequest(initialAuth.refreshToken, "dev-owner"))
            }
            assertEquals(HttpStatusCode.Unauthorized, revokedRefreshResp.status)

            val newOwnerAuth = client.login("owner", "NewStrongPass99", deviceId = "dev-owner")
            assertFalse(newOwnerAuth.staff.mustChangePassword)

            // Malformed JSON -> 400 VALIDATION_ERROR (never 500)
            val malformedResp = client.post("/api/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody("""{"identifier": "owner", "broken_json": """)
            }
            assertEquals(HttpStatusCode.BadRequest, malformedResp.status)
            assertEquals("VALIDATION_ERROR", malformedResp.body<ApiErrorResponse>().error.code)

            // Invalid mobile rejected -> 400 INVALID_MOBILE
            val badMobileResp = client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer ${newOwnerAuth.accessToken}")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateMemberRequest("عضو نامعتبر", "12345"))
            }
            assertEquals(HttpStatusCode.BadRequest, badMobileResp.status)
            assertEquals("INVALID_MOBILE", badMobileResp.body<ApiErrorResponse>().error.code)

            // Create receptionist to test scoped rate limit + owner unlock
            val recep = client.post("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer ${newOwnerAuth.accessToken}")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateStaffRequest(
                        fullName = "پذیرش قفل",
                        username = "recep_lock",
                        mobile = "09120000033",
                        role = StaffRole.RECEPTIONIST,
                        password = "RecepPassword123",
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<StaffSummaryDto>()

            // 5 failures on dev-locked
            repeat(5) {
                val failResp = client.post("/api/v1/auth/login") {
                    contentType(ContentType.Application.Json)
                    setBody(LoginRequest("recep_lock", "WrongPass", "dev-locked", "Desktop"))
                }
                assertEquals(HttpStatusCode.Unauthorized, failResp.status)
            }

            // 6th attempt on dev-locked -> 429 + Retry-After header + details["retryAfterSeconds"]
            val blockedResp = client.post("/api/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(LoginRequest("recep_lock", "RecepPassword123", "dev-locked", "Desktop"))
            }
            assertEquals(HttpStatusCode.TooManyRequests, blockedResp.status)
            val retryAfterHeader = blockedResp.headers[HttpHeaders.RetryAfter]?.toIntOrNull()
            assertNotNull(retryAfterHeader)
            assertTrue(retryAfterHeader > 0)
            val blockedErr = blockedResp.body<ApiErrorResponse>().error
            assertEquals("RATE_LIMITED", blockedErr.code)
            assertNotNull(blockedErr.details["retryAfterSeconds"]?.toIntOrNull())

            // Another device ("dev-other") is NOT locked out
            client.login("recep_lock", "RecepPassword123", deviceId = "dev-other")

            // Owner unlocks recep_lock -> dev-locked can log in immediately
            client.post("/api/v1/staff/${recep.id}/unlock") {
                header(HttpHeaders.Authorization, "Bearer ${newOwnerAuth.accessToken}")
                header("Idempotency-Key", UUID.randomUUID().toString())
            }.also { assertEquals(HttpStatusCode.OK, it.status) }

            client.login("recep_lock", "RecepPassword123", deviceId = "dev-locked")
        }

    @Test
    fun `least privilege rbac scopes receptionist invoices and redacts staff mobile, plus cors withheld with webDir`() =
        testApplication {
            val webDir = Files.createTempDirectory("gym-pro-cors-web-").also {
                Files.writeString(it.resolve("index.html"), "<html></html>")
            }
            application { gymProModule(tempConfig(env = "development", webDir = webDir.toAbsolutePath().toString())) }
            val client = jsonClient()

            // When webDir is set in dev with empty corsAllowedOrigins, wildcard CORS must NOT be returned
            val corsCheck = client.get("/api/v1/system/info") {
                header(HttpHeaders.Origin, "https://untrusted.example.com")
            }
            assertNull(corsCheck.headers[HttpHeaders.AccessControlAllowOrigin])

            val sameOriginInfo = client.get("/api/v1/system/info")
                .also { assertEquals(HttpStatusCode.OK, it.status) }
                .body<SystemInfoDto>()
            assertFalse(sameOriginInfo.demoMode)

            val ownerToken = client.login("owner", "OwnerPassword123").accessToken
            client.post("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateStaffRequest(
                        fullName = "پذیرش محدود",
                        username = "recep_rbac",
                        mobile = "09120000044",
                        role = StaffRole.RECEPTIONIST,
                        password = "RecepPassword123",
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }
            val recepToken = client.login("recep_rbac", "RecepPassword123").accessToken

            // Staff mobile redacted for RECEPTIONIST
            val recepStaffList = client.get("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<ItemsResponse<StaffSummaryDto>>().items
            assertTrue(recepStaffList.isNotEmpty())
            assertTrue(recepStaffList.all { it.mobile.isEmpty() })

            // Create product & closed shift invoice, then open shift invoice
            val prod = client.post("/api/v1/products") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateProductRequest("RBAC-1", "آب", "DRINK", 20_000L, 10, 10_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Product>()

            val shift1 = client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت اول", 100_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<ShiftDetailDto>()

            val inv1 = client.post("/api/v1/pos/checkout") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    PosCheckoutRequest(
                        items = listOf(PosCheckoutItemRequest(prod.id, 1)),
                        payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 20_000L)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Invoice>()

            client.post("/api/v1/shifts/${shift1.shift.id}/close") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CloseShiftRequest(actualCountedCashToman = 120_000L, notes = ""))
            }.also { assertEquals(HttpStatusCode.OK, it.status) }

            // Open shift 2 & create invoice 2
            client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت دوم", 50_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val inv2 = client.post("/api/v1/pos/checkout") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    PosCheckoutRequest(
                        items = listOf(PosCheckoutItemRequest(prod.id, 1)),
                        payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 20_000L)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Invoice>()

            // RECEPTIONIST GET /api/v1/invoices only sees open shift invoice (inv2), never inv1
            val recepInvoices = client.get("/api/v1/invoices") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<PagedResponse<Invoice>>().items
            assertEquals(listOf(inv2.id), recepInvoices.map { it.id })
            assertFalse(inv1.id in recepInvoices.map { it.id })

            // RECEPTIONIST querying closed shiftId explicitly gets 403 RBAC_DENIED
            val forbiddenShiftInvoices = client.get("/api/v1/invoices?shiftId=${shift1.shift.id}") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
            }
            assertEquals(HttpStatusCode.Forbidden, forbiddenShiftInvoices.status)
            assertEquals("RBAC_DENIED", forbiddenShiftInvoices.body<ApiErrorResponse>().error.code)

            // RECEPTIONIST requesting closed shift invoice detail by ID gets 403 RBAC_DENIED (no IDOR)
            val forbiddenInvoiceDetail = client.get("/api/v1/invoices/${inv1.id}") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
            }
            assertEquals(HttpStatusCode.Forbidden, forbiddenInvoiceDetail.status)
            assertEquals("RBAC_DENIED", forbiddenInvoiceDetail.body<ApiErrorResponse>().error.code)

            // RECEPTIONIST requesting open shift invoice detail by ID succeeds
            val openInvoiceDetail = client.get("/api/v1/invoices/${inv2.id}") {
                header(HttpHeaders.Authorization, "Bearer $recepToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<Invoice>()
            assertEquals(inv2.id, openInvoiceDetail.id)
        }

    @Test
    fun `backup restore produces readable database with intact members shifts cash ledger and valid audit chain`() =
        testApplication {
            val config = tempConfig()
            application { gymProModule(config) }
            val client = jsonClient()

            val ownerToken = client.login("owner", "OwnerPassword123").accessToken
            val shift = client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت بکاپ", 300_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<ShiftDetailDto>()

            val member = client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateMemberRequest("عضو بکاپ", "09125554433"))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>().member

            client.post("/api/v1/members/${member.id}/wallet-topup") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(WalletTopUpRequest(amountToman = 150_000L, paymentChannel = PaymentChannel.CASH))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val backupResp = client.post("/api/v1/admin/backup") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<BackupResponse>()

            val backupFile = File(config.backupDir, backupResp.filename)
            assertTrue(backupFile.exists() && backupFile.length() > 0L)

            val restoredHandle = DatabaseFactory.init("jdbc:sqlite:${backupFile.absolutePath}")
            try {
                val (restoredMembers, restoredShiftExpected, restoredLedgerSum) = transaction(restoredHandle.database) {
                    val memberCount = MembersTable.selectAll().count()
                    val expected = ShiftsTable.selectAll()
                        .where { ShiftsTable.id eq shift.shift.id }
                        .single()[ShiftsTable.expectedCashToman]
                    val ledgerSum = CashLedgerTable.selectAll()
                        .where { CashLedgerTable.shiftId eq shift.shift.id }
                        .sumOf { it[CashLedgerTable.signedAmountToman] }
                    Triple(memberCount, expected, ledgerSum)
                }
                assertEquals(1L, restoredMembers)
                assertEquals(450_000L, restoredShiftExpected)
                assertEquals(restoredShiftExpected, restoredLedgerSum)

                val verifyResult = AuditService.verifyChain(restoredHandle.database)
                assertTrue(verifyResult.valid, "Restored audit chain must be valid: ${verifyResult.message}")
                assertNull(verifyResult.brokenAtSequence)
            } finally {
                restoredHandle.close()
            }
        }

    @Test
    fun `non-demo dev install generates one-time bootstrap password, enforces password rotation on api routes, and unlocks after change`() =
        testApplication {
            val capturedOut = java.io.ByteArrayOutputStream()
            val prevOut = System.out
            val teeOut = java.io.PrintStream(
                object : java.io.OutputStream() {
                    override fun write(b: Int) {
                        prevOut.write(b)
                        capturedOut.write(b)
                    }
                },
                true,
                Charsets.UTF_8,
            )

            System.setOut(teeOut)
            try {
                application {
                    gymProModule(
                        tempConfig(
                            env = "development",
                            demoSeedEnabled = false,
                            seedOwnerPassword = null,
                            skipInitialOwnerPasswordRotationForTests = false,
                        )
                    )
                }
                val client = jsonClient()

                // 1. Default demo password Owner@1234 MUST fail (401)
                val demoPassAttempt = client.post("/api/v1/auth/login") {
                    contentType(ContentType.Application.Json)
                    setBody(LoginRequest("owner", ServerConfig.DEV_DEFAULT_SEED_OWNER_PASSWORD, "dev-boot", "Test"))
                }
                assertEquals(HttpStatusCode.Unauthorized, demoPassAttempt.status)

                // 2. Extract generated one-time bootstrap password from stdout banner
                val stdoutText = capturedOut.toString(Charsets.UTF_8)
                val match = Regex("""Password\s*:\s*(\S+)""").find(stdoutText)
                val bootstrapPassword = assertNotNull(match?.groupValues?.get(1), "Expected bootstrap password in stdout:\n$stdoutText")
                assertEquals(16, bootstrapPassword.length)
                assertTrue(bootstrapPassword.any { it.isUpperCase() })
                assertTrue(bootstrapPassword.any { it.isLowerCase() })
                assertTrue(bootstrapPassword.any { it.isDigit() })
                assertTrue(bootstrapPassword.any { !it.isLetterOrDigit() })

                // 3. Log in with generated password -> 200 with mustChangePassword = true
                val initialAuth = client.login("owner", bootstrapPassword, deviceId = "dev-boot")
                assertTrue(initialAuth.staff.mustChangePassword)

                // 4. Protected routes rejected with 403 PASSWORD_CHANGE_REQUIRED while mustChangePassword == true
                val blockedDashboard = client.get("/api/v1/dashboard/summary") {
                    header(HttpHeaders.Authorization, "Bearer ${initialAuth.accessToken}")
                }
                assertEquals(HttpStatusCode.Forbidden, blockedDashboard.status)
                assertEquals("PASSWORD_CHANGE_REQUIRED", blockedDashboard.body<ApiErrorResponse>().error.code)

                val blockedMembers = client.get("/api/v1/members") {
                    header(HttpHeaders.Authorization, "Bearer ${initialAuth.accessToken}")
                }
                assertEquals(HttpStatusCode.Forbidden, blockedMembers.status)
                assertEquals("PASSWORD_CHANGE_REQUIRED", blockedMembers.body<ApiErrorResponse>().error.code)

                val wsClient = createClient { install(WebSockets) }
                val wsFailure = runCatching {
                    wsClient.webSocket("/ws/v1/live?token=${initialAuth.accessToken}") {
                        // Must never open while mustChangePassword == true
                    }
                }.exceptionOrNull()
                assertNotNull(wsFailure, "Expected /ws/v1/live handshake to fail with 403 while mustChangePassword == true")

                // Allowed public & logout endpoints still succeed while mustChangePassword == true
                client.get("/health").also { assertEquals(HttpStatusCode.OK, it.status) }
                client.get("/api/v1/system/info").also { assertEquals(HttpStatusCode.OK, it.status) }

                val logoutSession = client.login("owner", bootstrapPassword, deviceId = "dev-logout")
                client.post("/api/v1/auth/logout") {
                    header(HttpHeaders.Authorization, "Bearer ${logoutSession.accessToken}")
                }.also { assertEquals(HttpStatusCode.OK, it.status) }
                val loggedOutRefresh = client.post("/api/v1/auth/refresh") {
                    contentType(ContentType.Application.Json)
                    setBody(RefreshTokenRequest(logoutSession.refreshToken, "dev-logout"))
                }
                assertEquals(HttpStatusCode.Unauthorized, loggedOutRefresh.status)

                // 5. Rotating password clears mustChangePassword, revokes old refresh token, and unlocks API & WS
                val rotated = client.post("/api/v1/auth/change-password") {
                    header(HttpHeaders.Authorization, "Bearer ${initialAuth.accessToken}")
                    contentType(ContentType.Application.Json)
                    setBody(ChangePasswordRequest(bootstrapPassword, "RotatedProdPass!99"))
                }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<StaffSummaryDto>()
                assertFalse(rotated.mustChangePassword)

                val oldRefreshResp = client.post("/api/v1/auth/refresh") {
                    contentType(ContentType.Application.Json)
                    setBody(RefreshTokenRequest(initialAuth.refreshToken, "dev-boot"))
                }
                assertEquals(HttpStatusCode.Unauthorized, oldRefreshResp.status)

                client.get("/api/v1/dashboard/summary") {
                    header(HttpHeaders.Authorization, "Bearer ${initialAuth.accessToken}")
                }.also { assertEquals(HttpStatusCode.OK, it.status) }

                client.get("/api/v1/members") {
                    header(HttpHeaders.Authorization, "Bearer ${initialAuth.accessToken}")
                }.also { assertEquals(HttpStatusCode.OK, it.status) }

                var wsConnected = false
                wsClient.webSocket("/ws/v1/live?token=${initialAuth.accessToken}") {
                    val frame = incoming.receive()
                    assertTrue(frame is io.ktor.websocket.Frame.Text)
                    wsConnected = true
                }
                assertTrue(wsConnected, "Expected /ws/v1/live to open after password rotation")
            } finally {
                System.setOut(prevOut)
            }
        }
}
