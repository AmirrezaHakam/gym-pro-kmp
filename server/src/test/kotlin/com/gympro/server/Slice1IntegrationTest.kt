package com.gympro.server

import com.gympro.domain.calculator.CashDrawerReconciler
import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.CheckInResultDto
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.FreezeSubscriptionRequest
import com.gympro.domain.dto.ItemsResponse
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.dto.PinSwitchRequest
import com.gympro.domain.dto.RefreshResponse
import com.gympro.domain.dto.RefreshTokenRequest
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.dto.SubscriptionWithFreezeDto
import com.gympro.domain.dto.VoidCheckInRequest
import com.gympro.domain.model.CashLedgerEntry
import com.gympro.domain.model.Locker
import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.server.config.ServerConfig
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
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
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class Slice1IntegrationTest {
    private fun tempConfig(): Pair<ServerConfig, java.nio.file.Path> {
        val tempDir = Files.createTempDirectory("gym-pro-test-")
        val dbFile = tempDir.resolve("test-gym.db").toAbsolutePath()
        val config = ServerConfig(
            dbUrl = "jdbc:sqlite:$dbFile",
            jwtSecret = "test-secret-key-32-bytes-minimum!!",
            seedEnabled = true,
            seedOwnerPassword = "OwnerPassword123",
            skipInitialOwnerPasswordRotationForTests = true,
        )
        return config to tempDir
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

    @Test
    fun `rbac blocks receptionist from owner and manager endpoints`() = testApplication {
        val (config, _) = tempConfig()
        application { gymProModule(config) }
        val client = jsonClient()

        // 1. Login as seeded OWNER
        val ownerAuth = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("owner", "OwnerPassword123", "dev-1", "TestPC"))
        }.also {
            assertEquals(HttpStatusCode.OK, it.status)
        }.body<AuthResponse>()

        // 2. Owner creates RECEPTIONIST
        val createRecResp = client.post("/api/v1/staff") {
            header(HttpHeaders.Authorization, "Bearer ${ownerAuth.accessToken}")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateStaffRequest(
                    fullName = "سارا پذیرش",
                    username = "sara",
                    mobile = "09121112233",
                    role = StaffRole.RECEPTIONIST,
                    password = "RecPassword123",
                    pin = "1357",
                    allowPinSwitch = true,
                )
            )
        }
        assertEquals(HttpStatusCode.Created, createRecResp.status)
        val recStaff = createRecResp.body<StaffSummaryDto>()

        // 3. Login as RECEPTIONIST
        val recAuth = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("sara", "RecPassword123", "desk-1", "DeskPC"))
        }.body<AuthResponse>()

        // 4. Refresh token works & rotates
        val refreshResp = client.post("/api/v1/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody(RefreshTokenRequest(recAuth.refreshToken, "desk-1"))
        }
        assertEquals(HttpStatusCode.OK, refreshResp.status)
        val refreshed = refreshResp.body<RefreshResponse>()
        assertTrue(refreshed.accessToken.isNotBlank())

        // 5. RECEPTIONIST blocked (403) from creating staff (OWNER only)
        val staffForbidden = client.post("/api/v1/staff") {
            header(HttpHeaders.Authorization, "Bearer ${recAuth.accessToken}")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateStaffRequest("Test", "u2", "09129998877", StaffRole.RECEPTIONIST, "Pass123")
            )
        }
        assertEquals(HttpStatusCode.Forbidden, staffForbidden.status)
        assertEquals("RBAC_DENIED", staffForbidden.body<ApiErrorResponse>().error.code)

        // 6. RECEPTIONIST blocked (403) from creating plans (OWNER/MANAGER only)
        val planForbidden = client.post("/api/v1/plans") {
            header(HttpHeaders.Authorization, "Bearer ${recAuth.accessToken}")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(CreatePlanRequest("VIP", PlanType.UNLIMITED_TIME, 30, null, 5, 2_000_000L))
        }
        assertEquals(HttpStatusCode.Forbidden, planForbidden.status)

        // 7. PIN quick-switch works for RECEPTIONIST -> RECEPTIONIST, blocked for OWNER target
        val pinOk = client.post("/api/v1/auth/pin-switch") {
            header(HttpHeaders.Authorization, "Bearer ${recAuth.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(PinSwitchRequest(targetStaffId = recStaff.id, pin = "1357", deviceId = "desk-1"))
        }
        assertEquals(HttpStatusCode.OK, pinOk.status)

        val pinOwnerBlocked = client.post("/api/v1/auth/pin-switch") {
            header(HttpHeaders.Authorization, "Bearer ${recAuth.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(PinSwitchRequest(targetStaffId = ownerAuth.staff.id, pin = "0000", deviceId = "desk-1"))
        }
        assertEquals(HttpStatusCode.Forbidden, pinOwnerBlocked.status)
    }

    @Test
    fun `end to end slice 1 check-in idempotency, freeze unfreeze, void restore, and cash ledger reconciliation`() = testApplication {
        val (config, _) = tempConfig()
        application { gymProModule(config) }
        val client = jsonClient()

        // 1. Login as seeded OWNER
        val ownerToken = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("owner", "OwnerPassword123", "dev-1", "OwnerPhone"))
        }.body<AuthResponse>().accessToken

        // 2. Open shift with 500_000 Toman float
        val shiftResp = client.post("/api/v1/shifts/open") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(OpenShiftRequest("شیفت صبح", 500_000L))
        }
        assertEquals(HttpStatusCode.Created, shiftResp.status)
        val openedShift = shiftResp.body<ShiftDetailDto>()
        assertEquals(500_000L, openedShift.liveExpectedCashToman)

        // 3. Create a 12-session pack plan (price 1_200_000, maxFreezeDays = 5)
        val plan = client.post("/api/v1/plans") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreatePlanRequest(
                    title = "پکیج ۱۲ جلسه تست",
                    planType = PlanType.SESSION_PACK,
                    durationDays = 30,
                    includedSessions = 12,
                    maxFreezeDays = 5,
                    priceToman = 1_200_000L,
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }
            .body<MembershipPlan>()

        // 4. Register a member
        val memberDetail = client.post("/api/v1/members") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(CreateMemberRequest(fullName = "علی رضایی", mobile = "09123456789"))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }
            .body<MemberDetailDto>()

        // 5. Sell subscription with split payment (700_000 CASH + 400_000 POS_CARD, 100_000 discount)
        val subCreated = client.post("/api/v1/subscriptions") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateSubscriptionRequest(
                    memberId = memberDetail.member.id,
                    planId = plan.id,
                    discountToman = 100_000L,
                    payments = listOf(
                        PaymentSplitDto(PaymentChannel.CASH, 700_000L),
                        PaymentSplitDto(PaymentChannel.POS_CARD, 400_000L),
                    ),
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }
            .body<com.gympro.domain.dto.CreateSubscriptionResponse>()

        assertEquals(12, subCreated.subscription.remainingSessions)
        assertEquals(1_100_000L, subCreated.invoice.totalPayableToman)

        // 6. Verify cash_ledger drawer balance == 500_000 + 700_000 = 1_200_000 Toman
        val currentShift = client.get("/api/v1/shifts/current") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ShiftDetailDto>()
        assertEquals(1_200_000L, currentShift.liveExpectedCashToman)

        val ledgerPage = client.get("/api/v1/shifts/${currentShift.shift.id}/cash-ledger") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<PagedResponse<CashLedgerEntry>>()
        assertEquals(2, ledgerPage.items.size)
        assertEquals(1_200_000L, CashDrawerReconciler.expectedCashInDrawerToman(ledgerPage.items))

        // 7. Pick an available locker
        val lockers = client.get("/api/v1/lockers") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ItemsResponse<Locker>>().items
        val firstLocker = lockers.first { it.status == LockerStatus.AVAILABLE }

        // 8. Missing Idempotency-Key returns 400
        val missingKeyResp = client.post("/api/v1/check-ins") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            contentType(ContentType.Application.Json)
            setBody(CreateCheckInRequest(memberId = memberDetail.member.id, lockerId = firstLocker.id))
        }
        assertEquals(HttpStatusCode.BadRequest, missingKeyResp.status)
        assertEquals("IDEMPOTENCY_KEY_REQUIRED", missingKeyResp.body<ApiErrorResponse>().error.code)

        // 9. Idempotent duplicate check-in deducts EXACTLY 1 session (12 -> 11)
        val checkInKey = UUID.randomUUID().toString()
        val firstCheckIn = client.post("/api/v1/check-ins") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", checkInKey)
            contentType(ContentType.Application.Json)
            setBody(CreateCheckInRequest(memberId = memberDetail.member.id, lockerId = firstLocker.id))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }
            .body<CheckInResultDto>()

        assertEquals(11, firstCheckIn.subscription.remainingSessions)
        assertEquals(LockerStatus.OCCUPIED, firstCheckIn.locker?.status)

        // Retry with EXACT same Idempotency-Key and payload
        val duplicateCheckIn = client.post("/api/v1/check-ins") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", checkInKey)
            contentType(ContentType.Application.Json)
            setBody(CreateCheckInRequest(memberId = memberDetail.member.id, lockerId = firstLocker.id))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }
            .body<CheckInResultDto>()

        assertEquals(firstCheckIn.checkIn.id, duplicateCheckIn.checkIn.id)
        assertEquals(11, duplicateCheckIn.subscription.remainingSessions)

        // Reusing same key with different payload -> 422 IDEMPOTENCY_KEY_REUSED
        val reusedKeyResp = client.post("/api/v1/check-ins") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", checkInKey)
            contentType(ContentType.Application.Json)
            setBody(CreateCheckInRequest(memberId = memberDetail.member.id, lockerId = null, notes = "different"))
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, reusedKeyResp.status)
        assertEquals("IDEMPOTENCY_KEY_REUSED", reusedKeyResp.body<ApiErrorResponse>().error.code)

        // 10. Voiding check-in restores session count (11 -> 12) and releases locker
        val voided = client.post("/api/v1/check-ins/${firstCheckIn.checkIn.id}/void") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(VoidCheckInRequest(reason = "ثبت اشتباه پذیرش"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }
            .body<CheckInResultDto>()

        assertEquals(12, voided.subscription.remainingSessions)
        assertEquals(LockerStatus.AVAILABLE, voided.locker?.status)

        val activeAfterVoid = client.get("/api/v1/check-ins/active") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ItemsResponse<ActiveCheckInDto>>().items
        assertTrue(activeAfterVoid.none { it.checkIn.id == firstCheckIn.checkIn.id })

        // 11. Freeze & Unfreeze shifts effectiveEndsAtMs
        val frozen = client.post("/api/v1/subscriptions/${subCreated.subscription.id}/freeze") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(FreezeSubscriptionRequest(days = 3, reason = "سفر"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }
            .body<SubscriptionWithFreezeDto>()
        assertEquals(SubscriptionStatus.FROZEN, frozen.subscription.status)

        // Check-in while frozen is rejected (409 SUBSCRIPTION_FROZEN)
        val frozenCheckIn = client.post("/api/v1/check-ins") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(CreateCheckInRequest(memberId = memberDetail.member.id))
        }
        assertEquals(HttpStatusCode.Conflict, frozenCheckIn.status)
        assertEquals("SUBSCRIPTION_FROZEN", frozenCheckIn.body<ApiErrorResponse>().error.code)

        // Unfreeze shifts effectiveEndsAtMs by >= 1 day
        val unfrozen = client.post("/api/v1/subscriptions/${subCreated.subscription.id}/unfreeze") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody("{}")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }
            .body<SubscriptionWithFreezeDto>()
        assertEquals(SubscriptionStatus.ACTIVE, unfrozen.subscription.status)
        assertTrue(unfrozen.subscription.usedFreezeDays >= 1)
        assertEquals(
            subCreated.subscription.effectiveEndsAtMs + unfrozen.subscription.usedFreezeDays * 86_400_000L,
            unfrozen.subscription.effectiveEndsAtMs,
        )

        // 12. Check-in again with locker and then checkout releases locker
        val secondCheckIn = client.post("/api/v1/check-ins") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(CreateCheckInRequest(memberId = memberDetail.member.id, lockerId = firstLocker.id))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }
            .body<CheckInResultDto>()
        assertEquals(11, secondCheckIn.subscription.remainingSessions)
        assertEquals(LockerStatus.OCCUPIED, secondCheckIn.locker?.status)

        val checkedOut = client.post("/api/v1/check-ins/${secondCheckIn.checkIn.id}/checkout") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody("{}")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }
            .body<CheckInResultDto>()
        assertNotNull(checkedOut.checkIn.checkedOutAtMs)
        assertEquals(LockerStatus.AVAILABLE, checkedOut.locker?.status)
    }
}
