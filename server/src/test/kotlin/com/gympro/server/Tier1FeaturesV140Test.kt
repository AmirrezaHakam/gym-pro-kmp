package com.gympro.server

import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.domain.dto.AtRiskMemberDto
import com.gympro.domain.dto.AuditVerifyResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.CheckInResultDto
import com.gympro.domain.dto.ChurnRiskReason
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.CreateSubscriptionResponse
import com.gympro.domain.dto.DebtSettlementRequest
import com.gympro.domain.dto.DebtSettlementResponse
import com.gympro.domain.dto.ItemsResponse
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.dto.SendReminderRequest
import com.gympro.domain.dto.SmsLogsPageDto
import com.gympro.domain.dto.SystemInfoDto
import com.gympro.domain.dto.UploadMemberPhotoRequest
import com.gympro.domain.model.AuditLog
import com.gympro.domain.model.CheckInStatus
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.SmsLog
import com.gympro.domain.model.SmsProviderType
import com.gympro.domain.model.SmsSendStatus
import com.gympro.domain.model.SmsTemplateType
import com.gympro.domain.model.StaffRole
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.CheckInsTable
import com.gympro.server.db.DatabaseHandle
import com.gympro.server.db.SubscriptionsTable
import com.gympro.server.security.TokenHashUtil
import com.gympro.server.service.IdempotencyService
import com.gympro.server.service.MemberPhotoService
import com.gympro.server.sms.SmsDispatchResult
import com.gympro.server.sms.SmsProvider
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.content.OutgoingContent
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class Tier1FeaturesV140Test {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun tempConfig(tempDir: Path = Files.createTempDirectory("gym-pro-v140-test-")): ServerConfig {
        val dbFile = tempDir.resolve("test-gym-v140.db").toAbsolutePath()
        val backupDir = tempDir.resolve("backups").toFile()
        val mediaDir = tempDir.resolve("media").toFile()
        return ServerConfig(
            dbUrl = "jdbc:sqlite:$dbFile",
            jwtSecret = "test-secret-key-32-bytes-minimum!!",
            seedEnabled = true,
            seedOwnerPassword = "OwnerPassword123",
            backupDir = backupDir.absolutePath,
            mediaDir = mediaDir.absolutePath,
            enableBackupScheduler = false,
            skipInitialOwnerPasswordRotationForTests = true,
        )
    }

    private fun io.ktor.server.testing.ApplicationTestBuilder.jsonClient(): HttpClient =
        createClient {
            install(ContentNegotiation) {
                json(json)
            }
        }

    private suspend fun HttpClient.login(username: String, password: String): AuthResponse =
        post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username, password, "dev-${UUID.randomUUID()}", "TestPC"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body()

    private fun sampleJpegBytes(extraPadding: Int = 64): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) +
            ByteArray(extraPadding) { (it % 200).toByte() }

    private fun samplePngBytes(extraPadding: Int = 64): ByteArray =
        byteArrayOf(
            0x89.toByte(),
            0x50.toByte(),
            0x4E.toByte(),
            0x47.toByte(),
            0x0D.toByte(),
            0x0A.toByte(),
            0x1A.toByte(),
            0x0A.toByte(),
        ) + ByteArray(extraPadding) { ((it + 17) % 200).toByte() }

    @Test
    fun `SMS reservation blocks concurrent dispatch and scopes replay by staff`() = testApplication {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val dispatches = AtomicInteger()
        val reminderText = "Appointment reminder"
        val provider = object : SmsProvider {
            override val type = SmsProviderType.MOCK

            override suspend fun send(mobile: String, message: String): SmsDispatchResult {
                if (message == reminderText && dispatches.incrementAndGet() == 1) {
                    entered.complete(Unit)
                    release.await()
                }
                return SmsDispatchResult(true, SmsSendStatus.MOCK_SENT)
            }
        }
        lateinit var database: DatabaseHandle
        application { database = gymProModule(tempConfig(), smsProviderOverride = provider) }
        val client = jsonClient()
        val owner = client.login("owner", "OwnerPassword123")
        val key = UUID.randomUUID().toString()
        client.post("/api/v1/staff") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
            header("Idempotency-Key", key)
            contentType(ContentType.Application.Json)
            setBody(CreateStaffRequest("Test Staff", "smsstaff", "09120001112", StaffRole.RECEPTIONIST, "TestPassword123"))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }
        val other = client.login("smsstaff", "TestPassword123")
        val member = client.createIdempotencyTestMember(owner.accessToken, key)
        val endpoint = "/api/v1/sms/send-reminder"
        val request = SendReminderRequest(member.id, SmsTemplateType.CUSTOM, reminderText)

        suspend fun reminder(token: String, id: String, payload: SendReminderRequest = request) = client.post(endpoint) {
            header(HttpHeaders.Authorization, "Bearer $token")
            header("Idempotency-Key", id)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(payload))
        }

        val ownerResult = coroutineScope {
            val first = async { reminder(owner.accessToken, key) }
            try {
                withTimeout(10_000) { entered.await() }
                val busy = withTimeout(10_000) { reminder(owner.accessToken, key) }
                assertEquals(HttpStatusCode.Conflict, busy.status)
                assertEquals("IDEMPOTENCY_IN_PROGRESS", busy.body<ApiErrorResponse>().error.code)
                assertEquals(1, dispatches.get())
            } finally {
                release.complete(Unit)
            }
            first.await().also { assertEquals(HttpStatusCode.Created, it.status) }.body<SmsLog>()
        }
        assertEquals(ownerResult.id, reminder(owner.accessToken, key).body<SmsLog>().id)
        val otherResult = reminder(other.accessToken, key).also {
            assertEquals(HttpStatusCode.Created, it.status)
        }.body<SmsLog>()
        assertNotEquals(ownerResult.id, otherResult.id)
        assertEquals(2, dispatches.get())
        val mismatch = reminder(owner.accessToken, key, request.copy(customMessage = "Changed"))
        assertEquals(HttpStatusCode.UnprocessableEntity, mismatch.status)
        assertEquals("IDEMPOTENCY_KEY_REUSED", mismatch.body<ApiErrorResponse>().error.code)

        val interruptedKey = UUID.randomUUID().toString()
        val store = IdempotencyService(database.database, json)
        val operation = "POST $endpoint"
        store.reserve(
            IdempotencyService.RequestScope(
                owner.staff.id, operation, interruptedKey,
                TokenHashUtil.sha256Hex("$operation|${json.encodeToString(request)}"),
            )
        )
        store.markInterruptedReservations()
        val uncertain = reminder(owner.accessToken, interruptedKey)
        assertEquals(HttpStatusCode.Conflict, uncertain.status)
        assertEquals("IDEMPOTENCY_OUTCOME_UNKNOWN", uncertain.body<ApiErrorResponse>().error.code)
        assertEquals(2, dispatches.get())
    }

    @Test
    fun `body limits apply before decoding and accept a photo exactly at its limit`() = testApplication {
        application { gymProModule(tempConfig()) }
        val client = jsonClient()
        val token = client.login("owner", "OwnerPassword123").accessToken
        val member = client.createIdempotencyTestMember(token, UUID.randomUUID().toString())
        val photoPath = "/api/v1/members/${member.id}/photo"

        val oversizedMutation = client.post("/api/v1/members") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header("Idempotency-Key", UUID.randomUUID().toString())
            setBody(object : OutgoingContent.ReadChannelContent() {
                override val contentType = ContentType.Application.Json
                override fun readFrom() = ByteReadChannel(ByteArray(256 * 1024 + 1))
            })
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, oversizedMutation.status)
        assertEquals("REQUEST_BODY_TOO_LARGE", oversizedMutation.body<ApiErrorResponse>().error.code)

        val oversizedJson = client.post(photoPath) {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("{".repeat(280_000))
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, oversizedJson.status)
        assertEquals("PHOTO_TOO_LARGE", oversizedJson.body<ApiErrorResponse>().error.code)

        suspend fun upload(bytes: ByteArray) = client.post(photoPath) {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(UploadMemberPhotoRequest(Base64.getEncoder().encodeToString(bytes)))
        }
        val max = MemberPhotoService.MAX_PHOTO_BYTES
        assertEquals(HttpStatusCode.OK, upload(sampleJpegBytes(max - 4)).status)
        assertEquals(HttpStatusCode.PayloadTooLarge, upload(sampleJpegBytes(max - 3)).status)
    }

    private suspend fun HttpClient.createIdempotencyTestMember(token: String, key: String): Member =
        post("/api/v1/members") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header("Idempotency-Key", key)
            contentType(ContentType.Application.Json)
            setBody(CreateMemberRequest(fullName = "Test Member", mobile = "09120002222"))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>().member

    @Test
    fun `churn radar detects inactive and expiring without renewal, excludes queued renewals, and tracks reminders`() =
        testApplication {
            var dbHandle: DatabaseHandle? = null
            application {
                dbHandle = gymProModule(tempConfig())
            }
            val client = jsonClient()
            val ownerAuth = client.login("owner", "OwnerPassword123")
            val ownerToken = ownerAuth.accessToken

            // Verify reported server version is 1.4.0
            val sysInfo = client.get("/api/v1/system/info").let {
                assertEquals(HttpStatusCode.OK, it.status)
                it.body<SystemInfoDto>()
            }
            assertEquals("1.4.0", sysInfo.version)

            // Create Receptionist & Manager accounts
            client.post("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateStaffRequest(
                        fullName = "پذیرش شیفت",
                        username = "rec1",
                        mobile = "09120001111",
                        role = StaffRole.RECEPTIONIST,
                        password = "RecPassword123",
                        pin = "1357",
                        allowPinSwitch = true,
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }
            val recToken = client.login("rec1", "RecPassword123").accessToken

            // Open shift & create a monthly plan
            client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت صبح", 500_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val plan = client.post("/api/v1/plans") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreatePlanRequest(
                        title = "اشتراک ماهانه تست",
                        planType = PlanType.UNLIMITED_TIME,
                        durationDays = 30,
                        maxFreezeDays = 5,
                        priceToman = 1_000_000L,
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MembershipPlan>()

            suspend fun createMemberWithPlan(fullName: String, mobile: String): CreateSubscriptionResponse {
                val member = client.post("/api/v1/members") {
                    header(HttpHeaders.Authorization, "Bearer $ownerToken")
                    header("Idempotency-Key", UUID.randomUUID().toString())
                    contentType(ContentType.Application.Json)
                    setBody(CreateMemberRequest(fullName = fullName, mobile = mobile))
                }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>()

                return client.post("/api/v1/subscriptions") {
                    header(HttpHeaders.Authorization, "Bearer $ownerToken")
                    header("Idempotency-Key", UUID.randomUUID().toString())
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateSubscriptionRequest(
                            memberId = member.member.id,
                            planId = plan.id,
                            payments = listOf(PaymentSplitDto(PaymentChannel.CASH, plan.priceToman)),
                        )
                    )
                }.also { assertEquals(HttpStatusCode.Created, it.status) }.body()
            }

            val inactiveSub = createMemberWithPlan("عضو غیرفعال ۱۰ روزه", "09121112233")
            val expiringSub = createMemberWithPlan("عضو در آستانه انقضا", "09121112244")
            val renewedSub = createMemberWithPlan("عضو دارای تمدید رزرو", "09121112255")
            val healthySub = createMemberWithPlan("عضو منظم حاضر", "09121112266")

            // Add queued renewal for renewedSub
            val queuedRenewal = client.post("/api/v1/subscriptions") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateSubscriptionRequest(
                        memberId = renewedSub.subscription.memberId,
                        planId = plan.id,
                        payments = listOf(PaymentSplitDto(PaymentChannel.POS_CARD, plan.priceToman)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<CreateSubscriptionResponse>()

            val nowMs = System.currentTimeMillis()
            val msPerDay = 86_400_000L
            transaction(dbHandle!!.database) {
                // Member A: started 20 days ago, last check-in 12 days ago -> INACTIVE_10_DAYS
                SubscriptionsTable.update({ SubscriptionsTable.id eq inactiveSub.subscription.id }) {
                    it[startsAtMs] = nowMs - 20L * msPerDay
                    it[originalEndsAtMs] = nowMs + 10L * msPerDay
                    it[effectiveEndsAtMs] = nowMs + 10L * msPerDay
                }
                CheckInsTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[memberId] = inactiveSub.subscription.memberId
                    it[subscriptionId] = inactiveSub.subscription.id
                    it[lockerId] = null
                    it[shiftId] = inactiveSub.invoice.shiftId
                    it[staffId] = ownerAuth.staff.id
                    it[idempotencyKey] = "seed-old-chk-${UUID.randomUUID()}"
                    it[sessionDeducted] = 0
                    it[status] = CheckInStatus.CHECKED_OUT.name
                    it[checkedInAtMs] = nowMs - 12L * msPerDay
                    it[checkedOutAtMs] = nowMs - 12L * msPerDay + 3_600_000L
                    it[notes] = ""
                }

                // Member B: started 28 days ago, ends in 2 days, no renewal -> EXPIRING_NO_RENEWAL
                SubscriptionsTable.update({ SubscriptionsTable.id eq expiringSub.subscription.id }) {
                    it[startsAtMs] = nowMs - 28L * msPerDay
                    it[originalEndsAtMs] = nowMs + 2L * msPerDay
                    it[effectiveEndsAtMs] = nowMs + 2L * msPerDay
                }
                CheckInsTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[memberId] = expiringSub.subscription.memberId
                    it[subscriptionId] = expiringSub.subscription.id
                    it[lockerId] = null
                    it[shiftId] = expiringSub.invoice.shiftId
                    it[staffId] = ownerAuth.staff.id
                    it[idempotencyKey] = "seed-exp-chk-${UUID.randomUUID()}"
                    it[sessionDeducted] = 0
                    it[status] = CheckInStatus.CHECKED_OUT.name
                    it[checkedInAtMs] = nowMs - 1L * msPerDay
                    it[checkedOutAtMs] = nowMs - 1L * msPerDay + 3_600_000L
                    it[notes] = ""
                }

                // Member C: ends in 2 days, HAS queued future renewal and recent check-in -> MUST NOT BE FLAGGED
                SubscriptionsTable.update({ SubscriptionsTable.id eq renewedSub.subscription.id }) {
                    it[startsAtMs] = nowMs - 28L * msPerDay
                    it[originalEndsAtMs] = nowMs + 2L * msPerDay
                    it[effectiveEndsAtMs] = nowMs + 2L * msPerDay
                }
                SubscriptionsTable.update({ SubscriptionsTable.id eq queuedRenewal.subscription.id }) {
                    it[startsAtMs] = nowMs + 2L * msPerDay
                    it[originalEndsAtMs] = nowMs + 32L * msPerDay
                    it[effectiveEndsAtMs] = nowMs + 32L * msPerDay
                }
                CheckInsTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[memberId] = renewedSub.subscription.memberId
                    it[subscriptionId] = renewedSub.subscription.id
                    it[lockerId] = null
                    it[shiftId] = renewedSub.invoice.shiftId
                    it[staffId] = ownerAuth.staff.id
                    it[idempotencyKey] = "seed-renewed-chk-${UUID.randomUUID()}"
                    it[sessionDeducted] = 0
                    it[status] = CheckInStatus.CHECKED_OUT.name
                    it[checkedInAtMs] = nowMs - 1L * msPerDay
                    it[checkedOutAtMs] = nowMs - 1L * msPerDay + 3_600_000L
                    it[notes] = ""
                }

                // Member D: checked in today -> MUST NOT BE FLAGGED
                CheckInsTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[memberId] = healthySub.subscription.memberId
                    it[subscriptionId] = healthySub.subscription.id
                    it[lockerId] = null
                    it[shiftId] = healthySub.invoice.shiftId
                    it[staffId] = ownerAuth.staff.id
                    it[idempotencyKey] = "seed-healthy-chk-${UUID.randomUUID()}"
                    it[sessionDeducted] = 0
                    it[status] = CheckInStatus.CHECKED_OUT.name
                    it[checkedInAtMs] = nowMs - 3_600_000L
                    it[checkedOutAtMs] = nowMs - 1_800_000L
                    it[notes] = ""
                }
            }

            // Receptionist CAN call /retention/at-risk (200)
            val atRiskList = client.get("/api/v1/retention/at-risk") {
                header(HttpHeaders.Authorization, "Bearer $recToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }
                .body<ItemsResponse<AtRiskMemberDto>>()
                .items

            assertEquals(2, atRiskList.size)
            val flaggedInactive = atRiskList.firstOrNull { it.memberId == inactiveSub.subscription.memberId }
            val flaggedExpiring = atRiskList.firstOrNull { it.memberId == expiringSub.subscription.memberId }
            assertNotNull(flaggedInactive)
            assertEquals(ChurnRiskReason.INACTIVE_10_DAYS, flaggedInactive.reason)
            assertTrue((flaggedInactive.daysSinceLastCheckIn ?: 0) >= 10)
            assertNotNull(flaggedExpiring)
            assertEquals(ChurnRiskReason.EXPIRING_NO_RENEWAL, flaggedExpiring.reason)
            assertFalse(atRiskList.any { it.memberId == renewedSub.subscription.memberId })
            assertFalse(atRiskList.any { it.memberId == healthySub.subscription.memberId })

            // Owner dashboard includes same atRiskMembers
            val dashboard = client.get("/api/v1/dashboard/summary") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }
                .body<OwnerDashboardDto>()
            assertEquals(2, dashboard.atRiskMembers.size)

            // Receptionist sends reminder via /sms/send-reminder with Idempotency-Key
            val idemKey = UUID.randomUUID().toString()
            val reminderReq = SendReminderRequest(
                memberId = flaggedExpiring.memberId,
                templateType = SmsTemplateType.EXPIRY_REMINDER,
            )
            val firstSms = client.post("/api/v1/sms/send-reminder") {
                header(HttpHeaders.Authorization, "Bearer $recToken")
                header("Idempotency-Key", idemKey)
                contentType(ContentType.Application.Json)
                setBody(reminderReq)
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<SmsLog>()

            assertEquals(SmsProviderType.MOCK, firstSms.provider)
            assertEquals(SmsSendStatus.MOCK_SENT, firstSms.status)
            assertEquals(150L, firstSms.costToman)

            // Replay same Idempotency-Key returns identical SmsLog without duplicate dispatch
            val replayedSms = client.post("/api/v1/sms/send-reminder") {
                header(HttpHeaders.Authorization, "Bearer $recToken")
                header("Idempotency-Key", idemKey)
                contentType(ContentType.Application.Json)
                setBody(reminderReq)
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<SmsLog>()
            assertEquals(firstSms.id, replayedSms.id)

            // At-risk item now shows lastReminderSentAtMs
            val updatedAtRisk = client.get("/api/v1/retention/at-risk") {
                header(HttpHeaders.Authorization, "Bearer $recToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }
                .body<ItemsResponse<AtRiskMemberDto>>()
                .items
            val updatedExpiring = updatedAtRisk.first { it.memberId == flaggedExpiring.memberId }
            assertEquals(firstSms.createdAtMs, updatedExpiring.lastReminderSentAtMs)

            // Receptionist CANNOT view /sms/logs (403); Owner CAN view (200)
            client.get("/api/v1/sms/logs") {
                header(HttpHeaders.Authorization, "Bearer $recToken")
            }.also { assertEquals(HttpStatusCode.Forbidden, it.status) }

            val logsPage = client.get("/api/v1/sms/logs") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<SmsLogsPageDto>()

            // 4 WELCOME + 5 PAYMENT_RECEIPT + 1 EXPIRY_REMINDER = 10 SMS logs
            assertEquals(10L, logsPage.totalCount)
            assertEquals(10L, logsPage.sentCount)
            assertEquals(1_500L, logsPage.totalCostToman)
            assertEquals(SmsProviderType.MOCK, logsPage.activeProvider)
        }

    @Test
    fun `sms gateway failure never fails member creation, subscription sale, or debt settlement`() =
        testApplication {
            val failingProvider = object : SmsProvider {
                override val type: SmsProviderType = SmsProviderType.KAVENEGAR
                override suspend fun send(mobile: String, message: String): SmsDispatchResult {
                    throw RuntimeException("Simulated Kavenegar 504 Gateway Timeout")
                }
            }
            application {
                gymProModule(tempConfig(), smsProviderOverride = failingProvider)
            }
            val client = jsonClient()
            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت تست پیامک", 100_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val plan = client.post("/api/v1/plans") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreatePlanRequest(
                        title = "پلن مقاوم",
                        planType = PlanType.UNLIMITED_TIME,
                        durationDays = 30,
                        priceToman = 500_000L,
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MembershipPlan>()

            // 1. Member creation MUST succeed (201) despite SMS failure
            val memberDetail = client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateMemberRequest(
                        fullName = "عضو نسیه",
                        mobile = "09123334455",
                        creditDebtLimitToman = 1_000_000L,
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>()

            // 2. Credit-debt subscription MUST succeed (201) despite SMS failure
            client.post("/api/v1/subscriptions") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateSubscriptionRequest(
                        memberId = memberDetail.member.id,
                        planId = plan.id,
                        payments = listOf(PaymentSplitDto(PaymentChannel.CREDIT_DEBT, plan.priceToman)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            // 3. Debt settlement MUST succeed (201) despite SMS failure
            val settlement = client.post("/api/v1/members/${memberDetail.member.id}/debt-settlement") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(DebtSettlementRequest(amountToman = 200_000L, channel = PaymentChannel.CASH))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<DebtSettlementResponse>()
            assertEquals(300_000L, settlement.member.debtBalanceToman)

            // All 3 SMS attempts are logged cleanly as FAILED with 0 cost
            val logsPage = client.get("/api/v1/sms/logs") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<SmsLogsPageDto>()

            assertEquals(3L, logsPage.totalCount)
            assertEquals(0L, logsPage.sentCount)
            assertEquals(0L, logsPage.totalCostToman)
            assertEquals(SmsProviderType.KAVENEGAR, logsPage.activeProvider)
            assertTrue(logsPage.items.all { it.status == SmsSendStatus.FAILED })
            assertEquals(
                setOf(
                    SmsTemplateType.WELCOME,
                    SmsTemplateType.PAYMENT_RECEIPT,
                    SmsTemplateType.DEBT_SETTLEMENT,
                ),
                logsPage.items.map { it.templateType }.toSet(),
            )
            assertTrue(logsPage.items.all { it.errorMessage?.contains("504") == true })
        }

    @Test
    fun `member photo upload validates magic bytes and size, serves cached photo, replaces stale extension, propagates hasPhoto to check-in, and audits`() =
        testApplication {
            val tempDir = Files.createTempDirectory("gym-pro-v140-photos-")
            val cfg = tempConfig(tempDir)
            application {
                gymProModule(cfg)
            }
            val client = jsonClient()
            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت عکاسی", 200_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val plan = client.post("/api/v1/plans") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreatePlanRequest(
                        title = "پلن عکس",
                        planType = PlanType.UNLIMITED_TIME,
                        durationDays = 30,
                        priceToman = 300_000L,
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MembershipPlan>()

            val memberDetail = client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateMemberRequest(fullName = "سارا عکس‌دار", mobile = "09124445566"))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>()
            val memberId = memberDetail.member.id
            assertFalse(memberDetail.member.hasPhoto)

            client.post("/api/v1/subscriptions") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateSubscriptionRequest(
                        memberId = memberId,
                        planId = plan.id,
                        payments = listOf(PaymentSplitDto(PaymentChannel.CASH, plan.priceToman)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            // Unauthenticated photo GET -> 401
            client.get("/api/v1/members/$memberId/photo").also {
                assertEquals(HttpStatusCode.Unauthorized, it.status)
            }

            // Authenticated photo GET before upload -> 404
            client.get("/api/v1/members/$memberId/photo") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also {
                assertEquals(HttpStatusCode.NotFound, it.status)
            }

            // Invalid magic bytes -> 400 INVALID_IMAGE_FORMAT
            val invalidErr = client.post("/api/v1/members/$memberId/photo") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                contentType(ContentType.Image.JPEG)
                setBody("NOT_A_REAL_JPEG".encodeToByteArray())
            }.also { assertEquals(HttpStatusCode.BadRequest, it.status) }.body<ApiErrorResponse>()
            assertEquals("INVALID_IMAGE_FORMAT", invalidErr.error.code)

            // Oversized > 200 KB -> 413 PHOTO_TOO_LARGE
            val oversizedErr = client.post("/api/v1/members/$memberId/photo") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                contentType(ContentType.Image.JPEG)
                setBody(sampleJpegBytes(extraPadding = 205_000))
            }.also { assertEquals(HttpStatusCode.PayloadTooLarge, it.status) }.body<ApiErrorResponse>()
            assertEquals("PHOTO_TOO_LARGE", oversizedErr.error.code)

            // Valid raw JPEG upload -> 200 & hasPhoto=true
            val jpegBytes = sampleJpegBytes()
            val afterJpeg = client.post("/api/v1/members/$memberId/photo") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                contentType(ContentType.Image.JPEG)
                setBody(jpegBytes)
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<Member>()
            assertTrue(afterJpeg.hasPhoto)

            val jpgGetResp = client.get("/api/v1/members/$memberId/photo") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }
            assertEquals("private, max-age=3600", jpgGetResp.headers[HttpHeaders.CacheControl])
            assertTrue(jpgGetResp.contentType()?.match(ContentType.Image.JPEG) == true)
            assertContentEquals(jpegBytes, jpgGetResp.readRawBytes())
            val membersMediaDir = tempDir.resolve("media").resolve("members")
            assertTrue(Files.isRegularFile(membersMediaDir.resolve("$memberId.jpg")))

            // Re-upload via Base64 JSON with PNG -> replaces .jpg with .png
            val pngBytes = samplePngBytes()
            val b64Png = "data:image/png;base64," + Base64.getEncoder().encodeToString(pngBytes)
            val afterPng = client.post("/api/v1/members/$memberId/photo") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                contentType(ContentType.Application.Json)
                setBody(UploadMemberPhotoRequest(base64Data = b64Png, contentType = "image/png"))
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<Member>()
            assertTrue(afterPng.hasPhoto)
            assertFalse(Files.exists(membersMediaDir.resolve("$memberId.jpg")))
            assertTrue(Files.isRegularFile(membersMediaDir.resolve("$memberId.png")))

            val pngGetResp = client.get("/api/v1/members/$memberId/photo") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }
            assertTrue(pngGetResp.contentType()?.match(ContentType.Image.PNG) == true)
            assertContentEquals(pngBytes, pngGetResp.readRawBytes())

            // Check-in and active check-ins expose hasPhoto = true
            val checkInRes = client.post("/api/v1/check-ins") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateCheckInRequest(memberId = memberId))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<CheckInResultDto>()
            assertTrue(checkInRes.hasPhoto)

            val activeList = client.get("/api/v1/check-ins/active") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }
                .body<ItemsResponse<ActiveCheckInDto>>()
                .items
            assertTrue(activeList.first { it.checkIn.memberId == memberId }.hasPhoto)

            // Audit log has MEMBER_PHOTO_UPDATED and hash chain remains valid
            val auditPage = client.get("/api/v1/audit-logs?actionType=MEMBER_PHOTO_UPDATED") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<PagedResponse<AuditLog>>()
            assertEquals(2, auditPage.items.size)

            val verifyResp = client.post("/api/v1/audit-logs/verify") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<AuditVerifyResponse>()
            assertTrue(verifyResp.valid)
        }
}
