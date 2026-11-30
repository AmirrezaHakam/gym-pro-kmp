package com.gympro.data.remote

import com.gympro.data.storage.InMemoryAppConfigStore
import com.gympro.data.storage.InMemoryTokenStore
import com.gympro.data.storage.TokenSession
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.RefreshResponse
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.Shift
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KtorClientAndApiTests {
    private val json = HttpClientFactory.createJson()

    private val testStaff = StaffSummaryDto(
        id = "staff-1",
        fullName = "علی رضایی",
        username = "ali",
        mobile = "09120000002",
        role = StaffRole.MANAGER,
        allowPinSwitch = true,
        isActive = true,
    )

    @Test
    fun bearerTokenInjectionAnd401RefreshRetryUpdatesTokenStore() = runTest {
        val tokenStore = InMemoryTokenStore(
            TokenSession(
                accessToken = "expired-access",
                refreshToken = "valid-refresh-1",
                expiresAtMs = 1000L,
                staff = testStaff,
                deviceId = "dev-1",
            )
        )
        val configStore = InMemoryAppConfigStore(initialBaseUrl = "http://localhost:8080", deviceId = "dev-1")

        val recordedAuthHeaders = mutableListOf<String?>()
        var plansAttempt = 0
        var refreshCalled = false

        val mockEngine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v1/plans" -> {
                    plansAttempt++
                    recordedAuthHeaders += request.headers[HttpHeaders.Authorization]
                    if (plansAttempt == 1) {
                        respond(
                            content = """{"error":{"code":"UNAUTHORIZED","messageFa":"توکن منقضی شده"}}""",
                            status = HttpStatusCode.Unauthorized,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    } else {
                        val samplePlan = MembershipPlan(
                            id = "plan-1",
                            title = "ماهانه",
                            planType = PlanType.UNLIMITED_TIME,
                            durationDays = 30,
                            includedSessions = null,
                            maxFreezeDays = 7,
                            priceToman = 1_500_000L,
                            isActive = true,
                            sortOrder = 1,
                            createdAtMs = 100L,
                            updatedAtMs = 100L,
                        )
                        respond(
                            content = """{"items":[${json.encodeToString(samplePlan)}]}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                }
                "/api/v1/auth/refresh" -> {
                    refreshCalled = true
                    val bodyText = request.body.toByteArray().decodeToString()
                    assertTrue(bodyText.contains("valid-refresh-1"))
                    respond(
                        content = json.encodeToString(
                            RefreshResponse(
                                accessToken = "fresh-access-2",
                                refreshToken = "fresh-refresh-2",
                                expiresAtMs = 9_999_999L,
                            )
                        ),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val client = HttpClientFactory.create(mockEngine, tokenStore, configStore, json)
        val api = GymProApiClient(client, configStore, json)

        val plans = api.listPlans(activeOnly = true)

        assertTrue(refreshCalled, "Expected /api/v1/auth/refresh to be invoked on 401")
        assertEquals(2, plansAttempt)
        assertEquals(listOf<String?>("Bearer expired-access", "Bearer fresh-access-2"), recordedAuthHeaders)
        assertEquals("fresh-access-2", tokenStore.loadSession()?.accessToken)
        assertEquals("fresh-refresh-2", tokenStore.loadSession()?.refreshToken)
        assertEquals(1, plans.size)
        assertEquals("plan-1", plans.first().id)
    }

    @Test
    fun automaticAndExplicitIdempotencyKeyHeadersOnMutations() = runTest {
        val tokenStore = InMemoryTokenStore(
            TokenSession(
                accessToken = "token-ok",
                refreshToken = "refresh-ok",
                expiresAtMs = 9_999_999L,
                staff = testStaff,
                deviceId = "dev-1",
            )
        )
        val configStore = InMemoryAppConfigStore(initialBaseUrl = "http://localhost:8080", deviceId = "dev-1")

        val capturedKeys = mutableMapOf<String, String?>()

        val mockEngine = MockEngine { request ->
            capturedKeys[request.url.encodedPath] = request.headers["Idempotency-Key"]
            when (request.url.encodedPath) {
                "/api/v1/plans" -> {
                    val plan = MembershipPlan(
                        id = "p-1",
                        title = "تست",
                        planType = PlanType.UNLIMITED_TIME,
                        durationDays = 30,
                        includedSessions = null,
                        maxFreezeDays = 5,
                        priceToman = 1_000_000L,
                        isActive = true,
                        sortOrder = 0,
                        createdAtMs = 1L,
                        updatedAtMs = 1L,
                    )
                    respond(
                        content = json.encodeToString(plan),
                        status = HttpStatusCode.Created,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                "/api/v1/check-ins" -> {
                    respond(
                        content = """{"error":{"code":"NO_OPEN_SHIFT","messageFa":"شیفت باز نیست"}}""",
                        status = HttpStatusCode.Conflict,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        }

        val client = HttpClientFactory.create(mockEngine, tokenStore, configStore, json)
        val api = GymProApiClient(client, configStore, json)

        // 1. Omitted key -> plugin injects UUIDv4 automatically
        api.createPlan(
            CreatePlanRequest(
                title = "تست",
                planType = PlanType.UNLIMITED_TIME,
                durationDays = 30,
                priceToman = 1_000_000L,
            ),
            idempotencyKey = null,
        )
        val autoKey = capturedKeys["/api/v1/plans"]
        assertNotNull(autoKey)
        assertEquals(36, autoKey.length)

        // 2. Explicit key -> preserved
        val explicitKey = "11111111-2222-4333-8444-555555555555"
        runCatching {
            api.checkIn(CreateCheckInRequest(memberId = "m-1"), idempotencyKey = explicitKey)
        }
        assertEquals(explicitKey, capturedKeys["/api/v1/check-ins"])
    }

    @Test
    fun getCurrentShiftDeserializesBothNullAndShiftDetailDto() = runTest {
        val tokenStore = InMemoryTokenStore(
            TokenSession(
                accessToken = "token-ok",
                refreshToken = "refresh-ok",
                expiresAtMs = 9_999_999L,
                staff = testStaff,
                deviceId = "dev-1",
            )
        )
        val configStore = InMemoryAppConfigStore(initialBaseUrl = "http://localhost:8080", deviceId = "dev-1")

        var callCount = 0
        val expectedDto = ShiftDetailDto(
            shift = Shift(
                id = "shift-1",
                title = "شیفت عصر",
                openedByStaffId = "staff-1",
                status = ShiftStatus.OPEN,
                openedAtMs = 1_700_000_000_000L,
                openingCashToman = 500_000L,
                expectedCashToman = 500_000L,
            ),
            liveExpectedCashToman = 2_000_000L,
            paymentBreakdownToman = mapOf(PaymentChannel.CASH to 1_500_000L),
        )

        val mockEngine = MockEngine {
            callCount++
            val body = if (callCount == 1) "null" else json.encodeToString(expectedDto)
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }

        val client = HttpClientFactory.create(mockEngine, tokenStore, configStore, json)
        val api = GymProApiClient(client, configStore, json)

        assertNull(api.getCurrentShift())
        val second = api.getCurrentShift()
        assertNotNull(second)
        assertEquals("shift-1", second.shift.id)
        assertEquals(2_000_000L, second.liveExpectedCashToman)
        assertEquals(1_500_000L, second.paymentBreakdownToman[PaymentChannel.CASH])
    }
}
