package com.gympro.server.routes

import com.gympro.domain.dto.ChangePasswordRequest
import com.gympro.domain.dto.CreateCheckInRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.FreezeSubscriptionRequest
import com.gympro.domain.dto.ItemsResponse
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PinSwitchRequest
import com.gympro.domain.dto.RefreshTokenRequest
import com.gympro.domain.dto.UpdateMemberRequest
import com.gympro.domain.dto.UpdatePlanRequest
import com.gympro.domain.dto.UploadMemberPhotoRequest
import com.gympro.domain.dto.VoidCheckInRequest
import com.gympro.domain.model.SmsTemplateType
import com.gympro.domain.model.StaffRole
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.DatabaseHandle
import com.gympro.server.plugins.AppException
import com.gympro.server.plugins.receiveBoundedBytes
import com.gympro.server.plugins.requireRoles
import com.gympro.server.plugins.requireStaff
import com.gympro.server.service.AuthService
import com.gympro.server.service.CheckInAndLockerService
import com.gympro.server.service.IdempotencyService
import com.gympro.server.service.MemberAndPlanService
import com.gympro.server.service.MemberPhotoService
import com.gympro.server.service.ShiftService
import com.gympro.server.service.SubscriptionService
import com.gympro.server.service.SystemInfoService
import com.gympro.server.sms.SmsService
import com.gympro.server.sms.SmsTemplates
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.util.Base64

private const val MAX_PHOTO_BASE64_CHARS = ((MemberPhotoService.MAX_PHOTO_BYTES + 2) / 3) * 4
private const val MAX_PHOTO_JSON_BYTES = MAX_PHOTO_BASE64_CHARS + 1024

fun Route.registerSlice1Routes(
    config: ServerConfig,
    dbHandle: DatabaseHandle,
    json: Json,
    idempotency: IdempotencyService,
    authService: AuthService,
    shiftService: ShiftService,
    memberAndPlanService: MemberAndPlanService,
    subscriptionService: SubscriptionService,
    checkInAndLockerService: CheckInAndLockerService,
    memberPhotoService: MemberPhotoService,
    smsService: SmsService,
) {
    get("/health") {
        val dbOk = withContext(Dispatchers.IO) {
            runCatching {
                dbHandle.dataSource.connection.use { conn ->
                    conn.createStatement().use { stmt ->
                        stmt.executeQuery("SELECT 1").use { rs ->
                            rs.next() && rs.getInt(1) == 1
                        }
                    }
                }
            }.getOrDefault(false)
        }

        if (dbOk) {
            call.respondText("""{"status":"ok","db":"ok"}""", ContentType.Application.Json, HttpStatusCode.OK)
        } else {
            call.respondText(
                """{"status":"degraded","db":"error"}""",
                ContentType.Application.Json,
                HttpStatusCode.ServiceUnavailable,
            )
        }
    }

    route("/api/v1") {
        // Public System Info
        get("/system/info") {
            call.respond(HttpStatusCode.OK, SystemInfoService.getSystemInfo(config))
        }

        // Public Auth
        route("/auth") {
            post("/login") {
                val req = call.receive<LoginRequest>()
                val remoteHost = call.request.local.remoteHost
                call.respond(HttpStatusCode.OK, authService.login(req, remoteHost))
            }
            post("/refresh") {
                val req = call.receive<RefreshTokenRequest>()
                call.respond(HttpStatusCode.OK, authService.refresh(req))
            }
        }

        authenticate("auth-jwt") {
            // Password Change / Logout (any authenticated staff) & PIN quick-switch (MANAGER & RECEPTIONIST only)
            route("/auth") {
                post("/change-password") {
                    val staff = call.requireStaff()
                    val req = call.receive<ChangePasswordRequest>()
                    call.respond(HttpStatusCode.OK, authService.changePassword(staff, req))
                }
                post("/logout") {
                    val staff = call.requireStaff()
                    authService.logout(staff)
                    call.respondText("""{"status":"logged_out"}""", ContentType.Application.Json, HttpStatusCode.OK)
                }
                requireRoles(StaffRole.MANAGER, StaffRole.RECEPTIONIST) {
                    post("/pin-switch") {
                        val staff = call.requireStaff()
                        val req = call.receive<PinSwitchRequest>()
                        call.respond(HttpStatusCode.OK, authService.pinSwitch(staff, req))
                    }
                }
            }

            // Staff
            route("/staff") {
                get {
                    val staff = call.requireStaff()
                    val activeOnly = call.request.queryParameters["activeOnly"]?.toBooleanStrictOrNull() ?: true
                    call.respond(HttpStatusCode.OK, ItemsResponse(authService.listStaff(activeOnly, staff.role)))
                }
                requireRoles(StaffRole.OWNER) {
                    post {
                        val staff = call.requireStaff()
                        idempotency.executeIdempotent<CreateStaffRequest, _>(
                            call = call,
                            staffId = staff.staffId,
                            successStatus = HttpStatusCode.Created,
                        ) { req ->
                            authService.createStaff(staff.staffId, req)
                        }
                    }
                    post("/{id}/unlock") {
                        val staff = call.requireStaff()
                        val targetId = call.parameters["id"]!!
                        idempotency.executeIdempotent<Unit, _>(
                            call = call,
                            staffId = staff.staffId,
                            successStatus = HttpStatusCode.OK,
                        ) {
                            authService.unlockStaff(staff.staffId, targetId)
                        }
                    }
                }
            }

            // Shifts
            route("/shifts") {
                get("/current") {
                    val current = shiftService.getCurrentShift()
                    if (current == null) {
                        call.respondText("null", ContentType.Application.Json, HttpStatusCode.OK)
                    } else {
                        call.respond(HttpStatusCode.OK, current)
                    }
                }
                post("/open") {
                    val staff = call.requireStaff()
                    idempotency.executeIdempotent<OpenShiftRequest, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.Created,
                    ) { req ->
                        shiftService.openShiftInTx(staff.staffId, req)
                    }
                }
                get("/{id}/cash-ledger") {
                    val staff = call.requireStaff()
                    val shiftId = call.parameters["id"]!!
                    val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 50
                    call.respond(
                        HttpStatusCode.OK,
                        shiftService.getShiftCashLedger(shiftId, staff.role, page, pageSize),
                    )
                }
            }

            // Members
            route("/members") {
                get {
                    val q = call.request.queryParameters["q"] ?: ""
                    val status = call.request.queryParameters["status"] ?: "ALL"
                    val hasDebt = call.request.queryParameters["hasDebt"]?.toBooleanStrictOrNull()
                    val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 25
                    call.respond(
                        HttpStatusCode.OK,
                        memberAndPlanService.searchMembers(q, status, hasDebt, page, pageSize),
                    )
                }
                get("/{id}") {
                    val memberId = call.parameters["id"]!!
                    call.respond(HttpStatusCode.OK, memberAndPlanService.getMemberDetail(memberId))
                }
                post {
                    val staff = call.requireStaff()
                    idempotency.executeIdempotent<CreateMemberRequest, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.Created,
                        afterCommit = { detail ->
                            smsService.sendSms(
                                memberId = detail.member.id,
                                recipientMobile = detail.member.mobile,
                                templateType = SmsTemplateType.WELCOME,
                                messageBody = SmsTemplates.welcome(detail.member.fullName, detail.member.memberCode),
                                sentByStaffId = staff.staffId,
                            )
                        },
                    ) { req ->
                        memberAndPlanService.createMemberInTx(staff.staffId, req)
                    }
                }
                patch("/{id}") {
                    val staff = call.requireStaff()
                    val memberId = call.parameters["id"]!!
                    idempotency.executeIdempotent<UpdateMemberRequest, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.OK,
                    ) { req ->
                        memberAndPlanService.updateMemberInTx(staff.staffId, staff.role, memberId, req)
                    }
                }
                post("/{id}/photo") {
                    val staff = call.requireStaff()
                    val memberId = call.parameters["id"]!!
                    val contentType = call.request.contentType()
                    val bytes = if (contentType.match(ContentType.Application.Json)) {
                        val raw = call.receiveBoundedBytes(MAX_PHOTO_JSON_BYTES, "PHOTO_TOO_LARGE")
                        val req = try {
                            json.decodeFromString<UploadMemberPhotoRequest>(raw.decodeToString())
                        } catch (_: SerializationException) {
                            throw AppException(
                                status = HttpStatusCode.BadRequest,
                                code = "VALIDATION_ERROR",
                                messageFa = "ساختار بدنه درخواست نامعتبر است.",
                            )
                        }
                        val cleaned = req.base64Data.substringAfter("base64,", req.base64Data).trim()
                        val padding = cleaned.takeLast(2).count { it == '=' }
                        if (cleaned.length > MAX_PHOTO_BASE64_CHARS ||
                            cleaned.length * 3 / 4 - padding > MemberPhotoService.MAX_PHOTO_BYTES
                        ) {
                            throw AppException(
                                status = HttpStatusCode.PayloadTooLarge,
                                code = "PHOTO_TOO_LARGE",
                                messageFa = "حجم تصویر بیش از حد مجاز است.",
                                details = mapOf("maxBytes" to MemberPhotoService.MAX_PHOTO_BYTES.toString()),
                            )
                        }
                        runCatching { Base64.getDecoder().decode(cleaned) }.getOrElse {
                            throw AppException(
                                status = HttpStatusCode.BadRequest,
                                code = "INVALID_BASE64_IMAGE",
                                messageFa = "داده تصویر Base64 نامعتبر است.",
                            )
                        }
                    } else {
                        call.receiveBoundedBytes(MemberPhotoService.MAX_PHOTO_BYTES, "PHOTO_TOO_LARGE")
                    }
                    val updated = withContext(Dispatchers.IO) {
                        memberPhotoService.uploadPhoto(staff.staffId, memberId, bytes)
                    }
                    call.respond(HttpStatusCode.OK, updated)
                }
                get("/{id}/photo") {
                    call.requireStaff()
                    val memberId = call.parameters["id"]!!
                    val (bytes, contentType) = withContext(Dispatchers.IO) {
                        memberPhotoService.loadPhoto(memberId)
                    }
                    call.response.header(HttpHeaders.CacheControl, "private, max-age=3600")
                    call.respondBytes(bytes = bytes, contentType = contentType, status = HttpStatusCode.OK)
                }
            }

            // Membership Plans
            route("/plans") {
                get {
                    val activeOnly = call.request.queryParameters["activeOnly"]?.toBooleanStrictOrNull() ?: true
                    call.respond(HttpStatusCode.OK, ItemsResponse(memberAndPlanService.listPlans(activeOnly)))
                }
                requireRoles(StaffRole.OWNER, StaffRole.MANAGER) {
                    post {
                        val staff = call.requireStaff()
                        idempotency.executeIdempotent<CreatePlanRequest, _>(
                            call = call,
                            staffId = staff.staffId,
                            successStatus = HttpStatusCode.Created,
                        ) { req ->
                            memberAndPlanService.createPlanInTx(staff.staffId, req)
                        }
                    }
                    patch("/{id}") {
                        val staff = call.requireStaff()
                        val planId = call.parameters["id"]!!
                        idempotency.executeIdempotent<UpdatePlanRequest, _>(
                            call = call,
                            staffId = staff.staffId,
                            successStatus = HttpStatusCode.OK,
                        ) { req ->
                            memberAndPlanService.updatePlanInTx(staff.staffId, planId, req)
                        }
                    }
                }
            }

            // Subscriptions
            route("/subscriptions") {
                post {
                    val staff = call.requireStaff()
                    idempotency.executeIdempotent<CreateSubscriptionRequest, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.Created,
                        afterCommit = { res ->
                            smsService.notifyPaymentReceipt(
                                memberId = res.subscription.memberId,
                                amountToman = res.invoice.totalPayableToman,
                                description = res.subscription.planTitleSnapshot,
                                staffId = staff.staffId,
                            )
                        },
                    ) { req ->
                        subscriptionService.createSubscriptionInTx(staff.staffId, req)
                    }
                }
                post("/{id}/freeze") {
                    val staff = call.requireStaff()
                    val subId = call.parameters["id"]!!
                    idempotency.executeIdempotent<FreezeSubscriptionRequest, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.OK,
                    ) { req ->
                        subscriptionService.freezeSubscriptionInTx(staff.staffId, subId, req)
                    }
                }
                post("/{id}/unfreeze") {
                    val staff = call.requireStaff()
                    val subId = call.parameters["id"]!!
                    idempotency.executeIdempotent<Unit, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.OK,
                    ) {
                        subscriptionService.unfreezeSubscriptionInTx(staff.staffId, subId)
                    }
                }
            }

            // Lockers are registered in registerPhase2Routes.

            // Check-Ins
            route("/check-ins") {
                get("/active") {
                    call.respond(HttpStatusCode.OK, ItemsResponse(checkInAndLockerService.listActiveCheckIns()))
                }
                post {
                    val staff = call.requireStaff()
                    val key = call.request.headers["Idempotency-Key"]?.trim() ?: ""
                    idempotency.executeIdempotent<CreateCheckInRequest, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.Created,
                    ) { req ->
                        checkInAndLockerService.checkInInTx(staff.staffId, key, req)
                    }
                }
                post("/{id}/checkout") {
                    val staff = call.requireStaff()
                    val checkInId = call.parameters["id"]!!
                    idempotency.executeIdempotent<Unit, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.OK,
                    ) {
                        checkInAndLockerService.checkOutInTx(staff.staffId, checkInId)
                    }
                }
                requireRoles(StaffRole.OWNER, StaffRole.MANAGER) {
                    post("/{id}/void") {
                        val staff = call.requireStaff()
                        val checkInId = call.parameters["id"]!!
                        idempotency.executeIdempotent<VoidCheckInRequest, _>(
                            call = call,
                            staffId = staff.staffId,
                            successStatus = HttpStatusCode.OK,
                        ) { req ->
                            checkInAndLockerService.voidCheckInInTx(staff.staffId, checkInId, req)
                        }
                    }
                }
            }
        }
    }
}
