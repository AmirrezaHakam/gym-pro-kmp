package com.gympro.server

import com.gympro.domain.dto.AccessAction
import com.gympro.domain.dto.AccessMethod
import com.gympro.domain.dto.AccessScanRequest
import com.gympro.domain.dto.AccessScanResultDto
import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.BiometricCredentialSummaryDto
import com.gympro.domain.dto.BiometricEnrollRequest
import com.gympro.domain.dto.BiometricProvider
import com.gympro.domain.dto.BiometricType
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.CreateSubscriptionResponse
import com.gympro.domain.dto.FreezeSubscriptionRequest
import com.gympro.domain.dto.ItemsResponse
import com.gympro.domain.dto.LockerCreateRequest
import com.gympro.domain.dto.LockerDto
import com.gympro.domain.dto.LockerGender
import com.gympro.domain.dto.LockerStatus as LockerStatusDto
import com.gympro.domain.dto.LockerUpdateRequest
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.DatabaseHandle
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import java.sql.ResultSet
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BiometricsLockersIntegrationTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun tempConfig(
        tempDir: java.nio.file.Path = Files.createTempDirectory("gym-pro-biometrics-test-"),
        backupEncryptionKey: String? = "test-biometric-key-32-bytes-minimum!!",
    ): ServerConfig {
        val dbFile = tempDir.resolve("test-gym.db").toAbsolutePath()
        return ServerConfig(
            env = "development",
            dbUrl = "jdbc:sqlite:$dbFile",
            jwtSecret = "test-secret-key-32-bytes-minimum!!",
            seedEnabled = true,
            seedOwnerPassword = "OwnerPassword123",
            backupDir = tempDir.resolve("backups").toFile().absolutePath,
            backupEncryptionKey = backupEncryptionKey,
            mediaDir = tempDir.resolve("media").toFile().absolutePath,
            logDir = tempDir.resolve("logs").toFile().absolutePath,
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

    private suspend fun HttpClient.loginOwner(): AuthResponse =
        post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("owner", "OwnerPassword123", "test-device", "TestPC"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body()

    private suspend fun HttpClient.openShift(token: String) {
        post("/api/v1/shifts/open") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(OpenShiftRequest("Test Shift", 100_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }
    }

    private suspend fun HttpClient.createMember(token: String, name: String, mobile: String): String =
        post("/api/v1/members") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(CreateMemberRequest(fullName = name, mobile = mobile))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>().member.id

    private suspend fun HttpClient.createPlan(token: String): MembershipPlan =
        post("/api/v1/plans") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreatePlanRequest(
                    title = "Test Session Pack",
                    planType = PlanType.SESSION_PACK,
                    durationDays = 365,
                    includedSessions = 100,
                    maxFreezeDays = 5,
                    priceToman = 100_000L,
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body()

    private suspend fun HttpClient.subscribe(token: String, memberId: String, planId: String): CreateSubscriptionResponse =
        post("/api/v1/subscriptions") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateSubscriptionRequest(
                    memberId = memberId,
                    planId = planId,
                    payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 100_000L)),
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body()

    private suspend fun HttpClient.createSubscribedMember(
        token: String,
        planId: String,
        name: String,
        mobile: String,
    ): String {
        val memberId = createMember(token, name, mobile)
        subscribe(token, memberId, planId)
        return memberId
    }

    private suspend fun HttpClient.scan(
        token: String,
        request: AccessScanRequest,
        gender: LockerGender? = null,
        zone: String? = null,
    ) = post("/api/v1/access/scan") {
        header(HttpHeaders.Authorization, "Bearer $token")
        contentType(ContentType.Application.Json)
        val payload = buildJsonObject {
            put("action", request.action.name)
            put("method", request.method.name)
            request.memberId?.let { put("memberId", it) }
            request.credentialId?.let { put("credentialId", it) }
            request.qrPayload?.let { put("qrPayload", it) }
            request.templateEncrypted?.let { put("templateEncrypted", it) }
            request.deviceId?.let { put("deviceId", it) }
            request.occurredAtMs?.let { put("occurredAtMs", it) }
            gender?.let { put("gender", it.name) }
            zone?.let { put("zone", it) }
        }
        setBody(payload.toString())
    }

    private suspend fun HttpClient.createLocker(token: String, request: LockerCreateRequest): LockerDto =
        post("/api/v1/lockers") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(request)
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body()

    private fun DatabaseHandle.queryOne(sql: String, mapper: (ResultSet) -> String?): String? =
        dataSource.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery(sql).use { rs ->
                    if (rs.next()) mapper(rs) else null
                }
            }
        }

    private fun DatabaseHandle.update(sql: String) {
        dataSource.connection.use { conn ->
            conn.createStatement().use { st -> st.executeUpdate(sql) }
            conn.commit()
        }
    }

    @Test
    fun `CHECK_IN assigns matching locker and CHECK_OUT releases it`() = testApplication {
        var dbHandle: DatabaseHandle? = null
        application { dbHandle = gymProModule(tempConfig()) }
        val client = jsonClient()
        val owner = client.loginOwner()
        client.openShift(owner.accessToken)
        val plan = client.createPlan(owner.accessToken)
        val memberId = client.createSubscribedMember(owner.accessToken, plan.id, "Locker Member", "09130000001")

        val maleVip = client.createLocker(owner.accessToken, LockerCreateRequest("M-VIP", LockerGender.MALE, "VIP"))
        val femaleVip = client.createLocker(owner.accessToken, LockerCreateRequest("F-VIP", LockerGender.FEMALE, "VIP"))

        val nowMs = System.currentTimeMillis()
        val checkIn = client.scan(
            token = owner.accessToken,
            request = AccessScanRequest(
                action = AccessAction.CHECK_IN,
                method = AccessMethod.MANUAL,
                memberId = memberId,
                deviceId = "turnstile-1",
                occurredAtMs = nowMs,
            ),
            gender = LockerGender.FEMALE,
            zone = "VIP",
        ).also { assertEquals(HttpStatusCode.OK, it.status) }.body<AccessScanResultDto>()

        assertTrue(checkIn.allowed)
        assertEquals(AccessAction.CHECK_IN, checkIn.action)
        assertEquals(femaleVip.id, checkIn.lockerId)
        assertEquals(femaleVip.number, checkIn.lockerNumber)
        assertNull(checkIn.reasonCode)
        assertNotNull(checkIn.checkInId)

        val occupied = client.get("/api/v1/lockers?status=OCCUPIED") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
        }.body<ItemsResponse<LockerDto>>().items.first { it.id == femaleVip.id }
        assertEquals(LockerStatusDto.OCCUPIED, occupied.status)
        assertEquals(memberId, occupied.currentMemberId)
        assertNotNull(occupied.assignedAtMs)

        val assignmentOpen = dbHandle!!.queryOne(
            "SELECT released_at FROM locker_assignments WHERE locker_id = '${femaleVip.id}' ORDER BY assigned_at DESC LIMIT 1"
        ) { it.getString(1) }
        assertNull(assignmentOpen, "New assignment must not be released yet")

        val checkOut = client.scan(
            token = owner.accessToken,
            request = AccessScanRequest(
                action = AccessAction.CHECK_OUT,
                method = AccessMethod.MANUAL,
                memberId = memberId,
                deviceId = "turnstile-2",
                occurredAtMs = nowMs + 61_000L,
            ),
        ).also { assertEquals(HttpStatusCode.OK, it.status) }.body<AccessScanResultDto>()

        assertTrue(checkOut.allowed)
        assertEquals(AccessAction.CHECK_OUT, checkOut.action)
        assertEquals(checkIn.checkInId, checkOut.checkInId)
        assertEquals(femaleVip.id, checkOut.lockerId)

        val released = client.get("/api/v1/lockers?status=AVAILABLE") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
        }.body<ItemsResponse<LockerDto>>().items.first { it.id == femaleVip.id }
        assertEquals(LockerStatusDto.AVAILABLE, released.status)
        assertNull(released.currentMemberId)
        assertNull(released.assignedAtMs)

        dbHandle!!.dataSource.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT checked_out_at_ms, exit_method, device_id FROM check_ins WHERE id = '${checkIn.checkInId}'").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(nowMs + 61_000L, rs.getLong(1))
                    assertEquals("MANUAL", rs.getString(2))
                    assertEquals("turnstile-2", rs.getString(3))
                }
                st.executeQuery("SELECT released_at, release_reason FROM locker_assignments WHERE locker_id = '${femaleVip.id}'").use { rs ->
                    assertTrue(rs.next())
                    assertNotNull(rs.getString(1))
                    assertEquals("CHECKOUT", rs.getString(2))
                }
                st.executeQuery("SELECT status FROM lockers WHERE id = '${maleVip.id}'").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("AVAILABLE", rs.getString(1))
                }
            }
        }
    }

    @Test
    fun `duplicate scan within 60 seconds does not check out`() = testApplication {
        var dbHandle: DatabaseHandle? = null
        application { dbHandle = gymProModule(tempConfig()) }
        val client = jsonClient()
        val owner = client.loginOwner()
        client.openShift(owner.accessToken)
        val plan = client.createPlan(owner.accessToken)
        val memberId = client.createSubscribedMember(owner.accessToken, plan.id, "Debounce Member", "09130000002")
        val nowMs = System.currentTimeMillis()

        val first = client.scan(
            owner.accessToken,
            AccessScanRequest(method = AccessMethod.MANUAL, memberId = memberId, occurredAtMs = nowMs),
        ).also { assertEquals(HttpStatusCode.OK, it.status) }.body<AccessScanResultDto>()
        val second = client.scan(
            owner.accessToken,
            AccessScanRequest(
                action = AccessAction.CHECK_OUT,
                method = AccessMethod.MANUAL,
                memberId = memberId,
                occurredAtMs = nowMs + 30_000L,
            ),
        ).also { assertEquals(HttpStatusCode.OK, it.status) }.body<AccessScanResultDto>()

        assertTrue(first.allowed)
        assertTrue(second.allowed)
        assertEquals(AccessAction.CHECK_IN, second.action)
        assertEquals(first.checkInId, second.checkInId)
        assertEquals(first.lockerId, second.lockerId)

        val activeStatus = dbHandle!!.queryOne("SELECT status FROM check_ins WHERE id = '${first.checkInId}'") { it.getString(1) }
        assertEquals("CHECKED_IN", activeStatus, "Debounced duplicate must not change check-in state")
        val checkedOutAt = dbHandle!!.queryOne("SELECT checked_out_at_ms FROM check_ins WHERE id = '${first.checkInId}'") { it.getString(1) }
        assertNull(checkedOutAt)
        val lockerStatus = dbHandle!!.queryOne("SELECT status FROM lockers WHERE id = '${first.lockerId}'") { it.getString(1) }
        assertEquals("OCCUPIED", lockerStatus)
    }

    @Test
    fun `concurrent CHECK_INs for different members never share a locker`() = testApplication {
        var dbHandle: DatabaseHandle? = null
        application { dbHandle = gymProModule(tempConfig()) }
        val client = jsonClient()
        val owner = client.loginOwner()
        client.openShift(owner.accessToken)
        val plan = client.createPlan(owner.accessToken)
        val memberIds = (1..5).map { idx ->
            client.createSubscribedMember(
                owner.accessToken,
                plan.id,
                "Concurrent Member $idx",
                "0913000010$idx",
            )
        }

        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val results = coroutineScope {
            val jobs = memberIds.mapIndexed { idx, memberId ->
                async(Dispatchers.Default) {
                    gate.await()
                    client.scan(
                        owner.accessToken,
                        AccessScanRequest(
                            method = AccessMethod.MANUAL,
                            memberId = memberId,
                            deviceId = "concurrent-$idx",
                        ),
                    ).also { assertEquals(HttpStatusCode.OK, it.status) }.body<AccessScanResultDto>()
                }
            }
            gate.complete(Unit)
            jobs.awaitAll()
        }

        assertTrue(results.all { it.allowed && it.action == AccessAction.CHECK_IN })
        val lockerIds = results.map { it.lockerId }
        assertTrue(lockerIds.all { it != null })
        assertEquals(memberIds.size, lockerIds.toSet().size, "Each concurrent member must receive a distinct locker")

        val duplicateOccupancy = dbHandle!!.dataSource.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery(
                    "SELECT current_member_id, COUNT(*) FROM lockers WHERE status = 'OCCUPIED' GROUP BY current_member_id"
                ).use { rs ->
                    var duplicates = 0
                    while (rs.next()) {
                        if (rs.getInt(2) > 1) duplicates++
                    }
                    duplicates
                }
            }
        }
        assertEquals(0, duplicateOccupancy)
    }

    @Test
    fun `lockers full completes check-in with null locker and LOCKERS_FULL reason`() = testApplication {
        var dbHandle: DatabaseHandle? = null
        application { dbHandle = gymProModule(tempConfig()) }
        val client = jsonClient()
        val owner = client.loginOwner()
        client.openShift(owner.accessToken)
        val plan = client.createPlan(owner.accessToken)
        val memberId = client.createSubscribedMember(owner.accessToken, plan.id, "No Locker Member", "09130000003")

        val allLockers = client.get("/api/v1/lockers") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
        }.body<ItemsResponse<LockerDto>>().items
        allLockers.forEach { locker ->
            client.patch("/api/v1/lockers/${locker.id}") {
                header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
                contentType(ContentType.Application.Json)
                setBody("""{"status":"MAINTENANCE"}""")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }
        }

        val result = client.scan(
            owner.accessToken,
            AccessScanRequest(method = AccessMethod.MANUAL, memberId = memberId),
        ).also { assertEquals(HttpStatusCode.OK, it.status) }.body<AccessScanResultDto>()

        assertTrue(result.allowed)
        assertEquals(AccessAction.CHECK_IN, result.action)
        assertNull(result.lockerId)
        assertNull(result.lockerNumber)
        assertEquals("LOCKERS_FULL", result.reasonCode)

        val storedLockerId = dbHandle!!.dataSource.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT locker_id FROM check_ins WHERE id = '${result.checkInId}'").use { rs ->
                    assertTrue(rs.next())
                    rs.getString(1)
                }
            }
        }
        assertNull(storedLockerId)
    }

    @Test
    fun `force-release frees occupied locker with STAFF_OVERRIDE and audit log`() = testApplication {
        var dbHandle: DatabaseHandle? = null
        application { dbHandle = gymProModule(tempConfig()) }
        val client = jsonClient()
        val owner = client.loginOwner()
        client.openShift(owner.accessToken)
        val plan = client.createPlan(owner.accessToken)
        val memberId = client.createSubscribedMember(owner.accessToken, plan.id, "Override Member", "09130000004")

        val locker = client.createLocker(owner.accessToken, LockerCreateRequest("OV-1", LockerGender.ANY, "OVERFLOW"))
        val scan = client.scan(
            owner.accessToken,
            AccessScanRequest(method = AccessMethod.MANUAL, memberId = memberId),
            zone = "OVERFLOW",
        ).also { assertEquals(HttpStatusCode.OK, it.status) }.body<AccessScanResultDto>()
        assertEquals(locker.id, scan.lockerId)

        val released = client.post("/api/v1/lockers/${locker.id}/force-release") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<LockerDto>()
        assertEquals(LockerStatusDto.AVAILABLE, released.status)
        assertNull(released.currentMemberId)

        dbHandle!!.dataSource.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery(
                    "SELECT released_at, release_reason FROM locker_assignments WHERE locker_id = '${locker.id}' ORDER BY assigned_at DESC LIMIT 1"
                ).use { rs ->
                    assertTrue(rs.next())
                    assertNotNull(rs.getString(1))
                    assertEquals("STAFF_OVERRIDE", rs.getString(2))
                }
                st.executeQuery(
                    "SELECT COUNT(*) FROM audit_logs WHERE action_type = 'LOCKER_FORCE_RELEASED' AND entity_id = '${locker.id}'"
                ).use { rs ->
                    assertTrue(rs.next())
                    assertEquals(1, rs.getInt(1))
                }
            }
        }
    }

    @Test
    fun `locker create update list filters and duplicate conflict`() = testApplication {
        var dbHandle: DatabaseHandle? = null
        application { dbHandle = gymProModule(tempConfig()) }
        val client = jsonClient()
        val owner = client.loginOwner()

        val created = client.createLocker(owner.accessToken, LockerCreateRequest("Z-1", LockerGender.FEMALE, "ZONE-A"))
        assertEquals("Z-1", created.number)
        assertEquals(LockerGender.FEMALE, created.gender)
        assertEquals("ZONE-A", created.zone)
        assertEquals(LockerStatusDto.AVAILABLE, created.status)

        val duplicate = client.post("/api/v1/lockers") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(LockerCreateRequest("Z-1", LockerGender.MALE, "ZONE-B"))
        }
        assertEquals(HttpStatusCode.Conflict, duplicate.status)
        assertEquals("LOCKER_EXISTS", duplicate.body<ApiErrorResponse>().error.code)

        val maintenance = client.patch("/api/v1/lockers/${created.id}") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(LockerUpdateRequest(status = LockerStatusDto.MAINTENANCE))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<LockerDto>()
        assertEquals(LockerStatusDto.MAINTENANCE, maintenance.status)
        assertEquals(
            "OUT_OF_SERVICE",
            dbHandle!!.queryOne("SELECT status FROM lockers WHERE id = '${created.id}'") { it.getString(1) },
        )

        val filtered = client.get("/api/v1/lockers?status=MAINTENANCE&gender=FEMALE&zone=ZONE-A") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
        }.body<ItemsResponse<LockerDto>>().items
        assertEquals(listOf(created.id), filtered.map { it.id })

        val available = client.get("/api/v1/lockers?status=AVAILABLE") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
        }.body<ItemsResponse<LockerDto>>().items
        assertTrue(available.none { it.id == created.id })

        val availableAgain = client.patch("/api/v1/lockers/${created.id}") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(LockerUpdateRequest(status = LockerStatusDto.AVAILABLE))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<LockerDto>()
        assertEquals(LockerStatusDto.AVAILABLE, availableAgain.status)

        val invalidOccupied = client.patch("/api/v1/lockers/${created.id}") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(LockerUpdateRequest(status = LockerStatusDto.OCCUPIED))
        }
        assertEquals(HttpStatusCode.BadRequest, invalidOccupied.status)
    }

    @Test
    fun `biometric enroll requires consent encrypts at rest and never leaks template`() = testApplication {
        var dbHandle: DatabaseHandle? = null
        application { dbHandle = gymProModule(tempConfig()) }
        val client = jsonClient()
        val owner = client.loginOwner()
        val memberId = client.createMember(owner.accessToken, "Biometric Member", "09130000005")
        val plaintext = "raw-biometric-embedding-123456"

        val noConsent = client.post("/api/v1/members/$memberId/biometrics") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(
                BiometricEnrollRequest(
                    memberId = memberId,
                    type = BiometricType.FINGERPRINT,
                    provider = BiometricProvider.LOCAL_USB,
                    templateEncrypted = plaintext,
                    qualityScore = 0.94,
                    consentGiven = false,
                )
            )
        }
        assertEquals(HttpStatusCode.BadRequest, noConsent.status)
        assertEquals("CONSENT_REQUIRED", noConsent.body<ApiErrorResponse>().error.code)
        assertEquals(
            0,
            dbHandle!!.queryOne("SELECT COUNT(*) FROM biometric_credentials WHERE member_id = '$memberId'") { it.getString(1) }?.toInt(),
        )

        val enrollResp = client.post("/api/v1/members/$memberId/biometrics") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(
                BiometricEnrollRequest(
                    memberId = memberId,
                    type = BiometricType.FINGERPRINT,
                    provider = BiometricProvider.LOCAL_USB,
                    templateEncrypted = plaintext,
                    qualityScore = 0.94,
                    consentGiven = true,
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }
        val enrollText = enrollResp.bodyAsText()
        assertFalse(enrollText.contains("template_encrypted"))
        assertFalse(enrollText.contains(plaintext))
        val summary = json.decodeFromString<BiometricCredentialSummaryDto>(enrollText)
        assertEquals(memberId, summary.memberId)
        assertEquals(BiometricType.FINGERPRINT, summary.type)
        assertEquals(BiometricProvider.LOCAL_USB, summary.provider)
        assertNull(summary.revokedAtMs)

        val storedCiphertext = dbHandle!!.queryOne(
            "SELECT template_encrypted FROM biometric_credentials WHERE id = '${summary.id}'"
        ) { it.getString(1) }
        assertNotNull(storedCiphertext)
        assertNotEquals(plaintext, storedCiphertext)
        assertTrue(storedCiphertext.startsWith("v1:gcm:"))
        assertEquals(
            1,
            dbHandle!!.queryOne(
                "SELECT COUNT(*) FROM biometric_consents WHERE member_id = '$memberId' AND consent_given = 1 AND revoked_at IS NULL"
            ) { it.getString(1) }?.toInt(),
        )

        val listResp = client.get("/api/v1/members/$memberId/biometrics") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }
        val listText = listResp.bodyAsText()
        assertFalse(listText.contains("template_encrypted"))
        assertFalse(listText.contains(plaintext))
        val listed = json.decodeFromString<ItemsResponse<BiometricCredentialSummaryDto>>(listText)
        assertEquals(listOf(summary.id), listed.items.map { it.id })

        val revoked = client.delete("/api/v1/members/$memberId/biometrics/${summary.id}") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<BiometricCredentialSummaryDto>()
        assertNotNull(revoked.revokedAtMs)

        val activeAfterRevoke = client.get("/api/v1/members/$memberId/biometrics") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
        }.body<ItemsResponse<BiometricCredentialSummaryDto>>().items
        assertTrue(activeAfterRevoke.isEmpty())
    }

    @Test
    fun `biometric enrollment fails closed without encryption key`() = testApplication {
        var dbHandle: DatabaseHandle? = null
        application { dbHandle = gymProModule(tempConfig(backupEncryptionKey = null)) }
        val client = jsonClient()
        val owner = client.loginOwner()
        val memberId = client.createMember(owner.accessToken, "No Key Member", "09130000006")

        val resp = client.post("/api/v1/members/$memberId/biometrics") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(
                BiometricEnrollRequest(
                    memberId = memberId,
                    type = BiometricType.FACE,
                    provider = BiometricProvider.ONNX_FACE,
                    templateEncrypted = "encrypted-client-probe",
                    consentGiven = true,
                )
            )
        }
        assertEquals(HttpStatusCode.InternalServerError, resp.status)
        assertEquals("BIOMETRIC_KEY_REQUIRED", resp.body<ApiErrorResponse>().error.code)
        assertEquals(
            0,
            dbHandle!!.queryOne("SELECT COUNT(*) FROM biometric_credentials WHERE member_id = '$memberId'") { it.getString(1) }?.toInt(),
        )
        assertEquals(
            0,
            dbHandle!!.queryOne("SELECT COUNT(*) FROM biometric_consents WHERE member_id = '$memberId'") { it.getString(1) }?.toInt(),
        )

        val scanResp = client.scan(
            owner.accessToken,
            AccessScanRequest(
                method = AccessMethod.FACE,
                memberId = memberId,
                templateEncrypted = "encrypted-client-probe",
            ),
        )
        assertEquals(HttpStatusCode.InternalServerError, scanResp.status)
        assertEquals("BIOMETRIC_KEY_REQUIRED", scanResp.body<ApiErrorResponse>().error.code)
    }

    @Test
    fun `check-in transaction rolls back locker check-in and audit on failure`() = testApplication {
        var dbHandle: DatabaseHandle? = null
        application { dbHandle = gymProModule(tempConfig()) }
        val client = jsonClient()
        val owner = client.loginOwner()
        client.openShift(owner.accessToken)
        val plan = client.createPlan(owner.accessToken)
        val memberId = client.createSubscribedMember(owner.accessToken, plan.id, "Rollback Member", "09130000010")

        dbHandle!!.update(
            "CREATE TRIGGER fail_access_checkin_audit BEFORE INSERT ON audit_logs " +
                "WHEN NEW.action_type = 'ACCESS_CHECKIN' " +
                "BEGIN SELECT RAISE(ABORT, 'forced audit failure'); END"
        )
        try {
            val failed = client.scan(
                owner.accessToken,
                AccessScanRequest(method = AccessMethod.MANUAL, memberId = memberId),
            )
            assertEquals(HttpStatusCode.InternalServerError, failed.status)
        } finally {
            dbHandle!!.update("DROP TRIGGER fail_access_checkin_audit")
        }

        assertEquals(
            "0",
            dbHandle!!.queryOne("SELECT COUNT(*) FROM check_ins WHERE member_id = '$memberId'") { it.getString(1) },
        )
        assertEquals(
            "0",
            dbHandle!!.queryOne("SELECT COUNT(*) FROM locker_assignments WHERE member_id = '$memberId'") { it.getString(1) },
        )
        assertEquals(
            "0",
            dbHandle!!.queryOne("SELECT COUNT(*) FROM lockers WHERE current_member_id = '$memberId'") { it.getString(1) },
        )
        assertEquals(
            "100",
            dbHandle!!.queryOne("SELECT remaining_sessions FROM subscriptions WHERE member_id = '$memberId'") { it.getString(1) },
        )
    }

    @Test
    fun `access scan denies inactive membership with clear reason codes`() = testApplication {
        var dbHandle: DatabaseHandle? = null
        application { dbHandle = gymProModule(tempConfig()) }
        val client = jsonClient()
        val owner = client.loginOwner()
        client.openShift(owner.accessToken)
        val plan = client.createPlan(owner.accessToken)

        val missingId = client.createMember(owner.accessToken, "Missing Sub", "09130000007")
        val missing = client.scan(
            owner.accessToken,
            AccessScanRequest(method = AccessMethod.MANUAL, memberId = missingId),
        ).body<AccessScanResultDto>()
        assertFalse(missing.allowed)
        assertEquals(AccessAction.DENIED, missing.action)
        assertEquals("NO_ACTIVE_SUBSCRIPTION", missing.reasonCode)

        val frozenId = client.createMember(owner.accessToken, "Frozen Sub", "09130000008")
        val frozenSub = client.subscribe(owner.accessToken, frozenId, plan.id)
        client.post("/api/v1/subscriptions/${frozenSub.subscription.id}/freeze") {
            header(HttpHeaders.Authorization, "Bearer ${owner.accessToken}")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(FreezeSubscriptionRequest(days = 3, reason = "Test freeze"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }
        val frozen = client.scan(
            owner.accessToken,
            AccessScanRequest(method = AccessMethod.MANUAL, memberId = frozenId),
        ).body<AccessScanResultDto>()
        assertFalse(frozen.allowed)
        assertEquals(AccessAction.DENIED, frozen.action)
        assertEquals("SUBSCRIPTION_FROZEN", frozen.reasonCode)

        val expiredId = client.createMember(owner.accessToken, "Expired Sub", "09130000009")
        val expiredSub = client.subscribe(owner.accessToken, expiredId, plan.id)
        val pastMs = System.currentTimeMillis() - 86_400_000L
        dbHandle!!.update(
            "UPDATE subscriptions SET status = 'EXPIRED', effective_ends_at_ms = $pastMs " +
                "WHERE id = '${expiredSub.subscription.id}'"
        )
        val expired = client.scan(
            owner.accessToken,
            AccessScanRequest(method = AccessMethod.MANUAL, memberId = expiredId),
        ).body<AccessScanResultDto>()
        assertFalse(expired.allowed)
        assertEquals(AccessAction.DENIED, expired.action)
        assertEquals("SUBSCRIPTION_EXPIRED", expired.reasonCode)
    }
}
