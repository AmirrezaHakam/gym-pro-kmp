package com.gympro.server.routes

import com.gympro.domain.dto.AccessScanRequest
import com.gympro.domain.dto.BiometricEnrollRequest
import com.gympro.domain.dto.ItemsResponse
import com.gympro.domain.dto.LockerCreateRequest
import com.gympro.domain.dto.LockerGender
import com.gympro.domain.dto.LockerStatus
import com.gympro.domain.dto.LockerUpdateRequest
import com.gympro.domain.model.StaffRole
import com.gympro.domain.rbac.Permission
import com.gympro.server.plugins.AppException
import com.gympro.server.plugins.receiveBoundedBytes
import com.gympro.server.plugins.requirePermission
import com.gympro.server.plugins.requireRoles
import com.gympro.server.plugins.requireStaff
import com.gympro.server.service.AccessScanService
import com.gympro.server.service.BiometricService
import com.gympro.server.service.CheckInAndLockerService
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.httpMethod
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val MAX_PHASE2_BODY_BYTES = 256 * 1024

fun Route.registerPhase2Routes(
    json: Json,
    checkInAndLockerService: CheckInAndLockerService,
    accessScanService: AccessScanService,
    biometricService: BiometricService,
) {
    route("/api/v1") {
        authenticate("auth-jwt") {
            // Access scan: transactional check-in/check-out with locker assignment.
            route("/access") {
                requirePermission(Permission.PERFORM_CHECKIN_AND_FREEZE) {
                    post("/scan") {
                        val staff = call.requireStaff()
                        val raw = call.receiveBoundedBytes(MAX_PHASE2_BODY_BYTES, "REQUEST_BODY_TOO_LARGE").decodeToString()
                        val body = parseJsonObject(raw, json)
                        val request = decodeBody<AccessScanRequest>(raw, json)
                        val preferredGender = (stringField(body, "preferredGender") ?: stringField(body, "gender"))
                            ?.let { parseLockerGender(it) }
                        val preferredZone = stringField(body, "preferredZone") ?: stringField(body, "zone")
                        val result = accessScanService.scan(
                            staffId = staff.staffId,
                            staffDeviceId = staff.deviceId,
                            request = request,
                            preferredGender = preferredGender,
                            preferredZone = preferredZone,
                        )
                        call.respond(HttpStatusCode.OK, result)
                    }
                }
            }

            // Lockers management
            route("/lockers") {
                get {
                    val status = call.request.queryParameters["status"]?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { parseLockerStatus(it) }
                    val gender = call.request.queryParameters["gender"]?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { parseLockerGender(it) }
                    val zone = call.request.queryParameters["zone"]?.trim()?.takeIf { it.isNotEmpty() }
                    call.respond(
                        HttpStatusCode.OK,
                        ItemsResponse(checkInAndLockerService.listLockerViews(status, gender, zone)),
                    )
                }
                requireRoles(StaffRole.OWNER, StaffRole.MANAGER) {
                    post {
                        val staff = call.requireStaff()
                        val raw = call.receiveBoundedBytes(MAX_PHASE2_BODY_BYTES, "REQUEST_BODY_TOO_LARGE").decodeToString()
                        val body = parseJsonObject(raw, json)
                        val number = stringField(body, "number") ?: stringField(body, "lockerNumber")
                            ?: throw AppException(
                                status = HttpStatusCode.BadRequest,
                                code = "VALIDATION_ERROR",
                                messageFa = "شماره کمد الزامی است.",
                            )
                        val gender = stringField(body, "gender")?.let { parseLockerGender(it) } ?: LockerGender.ANY
                        val zone = stringField(body, "zone")?.trim()?.takeIf { it.isNotEmpty() } ?: "MAIN"
                        val created = checkInAndLockerService.createLockerV2InTx(
                            staffId = staff.staffId,
                            request = LockerCreateRequest(number = number, gender = gender, zone = zone),
                        )
                        call.respond(HttpStatusCode.Created, created)
                    }
                    patch("/{id}") {
                        val staff = call.requireStaff()
                        val lockerId = call.parameters["id"]!!
                        val raw = call.receiveBoundedBytes(MAX_PHASE2_BODY_BYTES, "REQUEST_BODY_TOO_LARGE").decodeToString()
                        val body = parseJsonObject(raw, json)
                        val request = LockerUpdateRequest(
                            number = stringField(body, "number") ?: stringField(body, "lockerNumber"),
                            gender = stringField(body, "gender")?.let { parseLockerGender(it) },
                            zone = stringField(body, "zone"),
                            status = stringField(body, "status")?.let { parseLockerStatus(it) },
                        )
                        val updated = checkInAndLockerService.updateLockerV2InTx(
                            staffId = staff.staffId,
                            lockerId = lockerId,
                            request = request,
                        )
                        call.respond(HttpStatusCode.OK, updated)
                    }
                    post("/{id}/force-release") {
                        val staff = call.requireStaff()
                        val lockerId = call.parameters["id"]!!
                        val released = checkInAndLockerService.forceReleaseLockerInTx(
                            staffId = staff.staffId,
                            lockerId = lockerId,
                        )
                        call.respond(HttpStatusCode.OK, released)
                    }
                }
            }

            // Biometric enrollment / listing / revocation
            route("/members/{id}/biometrics") {
                requirePermission(Permission.MANAGE_MEMBER_BASIC) {
                    post {
                        val staff = call.requireStaff()
                        val memberId = call.parameters["id"]!!
                        val raw = call.receiveBoundedBytes(MAX_PHASE2_BODY_BYTES, "REQUEST_BODY_TOO_LARGE").decodeToString()
                        val request = decodeBody<BiometricEnrollRequest>(raw, json)
                        val summary = biometricService.enrollInTx(staff.staffId, memberId, request)
                        call.respond(HttpStatusCode.Created, summary)
                    }
                    get {
                        val memberId = call.parameters["id"]!!
                        call.respond(
                            HttpStatusCode.OK,
                            ItemsResponse(biometricService.listActiveSummaries(memberId)),
                        )
                    }
                    delete("/{credentialId}") {
                        val staff = call.requireStaff()
                        val memberId = call.parameters["id"]!!
                        val credentialId = call.parameters["credentialId"]!!
                        val summary = biometricService.revokeInTx(staff.staffId, memberId, credentialId)
                        call.respond(HttpStatusCode.OK, summary)
                    }
                }
            }
        }
    }
}

private fun parseJsonObject(raw: String, json: Json): JsonObject {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) {
        throw AppException(
            status = HttpStatusCode.BadRequest,
            code = "VALIDATION_ERROR",
            messageFa = "بدنه درخواست الزامی است.",
        )
    }
    return try {
        json.parseToJsonElement(trimmed).jsonObject
    } catch (_: SerializationException) {
        throw AppException(
            status = HttpStatusCode.BadRequest,
            code = "VALIDATION_ERROR",
            messageFa = "قالب JSON درخواست نامعتبر است.",
        )
    } catch (_: IllegalArgumentException) {
        throw AppException(
            status = HttpStatusCode.BadRequest,
            code = "VALIDATION_ERROR",
            messageFa = "ساختار بدنه درخواست نامعتبر است.",
        )
    }
}

private inline fun <reified T> decodeBody(raw: String, json: Json): T = try {
    json.decodeFromString<T>(raw)
} catch (_: SerializationException) {
    throw AppException(
        status = HttpStatusCode.BadRequest,
        code = "VALIDATION_ERROR",
        messageFa = "ساختار بدنه درخواست نامعتبر است.",
    )
} catch (_: IllegalArgumentException) {
    throw AppException(
        status = HttpStatusCode.BadRequest,
        code = "VALIDATION_ERROR",
        messageFa = "مقادیر بدنه درخواست نامعتبر است.",
    )
}

private fun stringField(body: JsonObject, key: String): String? {
    val element = body[key] ?: return null
    if (element !is JsonPrimitive) return null
    return element.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}

private fun parseLockerGender(raw: String): LockerGender = try {
    LockerGender.valueOf(raw.trim().uppercase())
} catch (_: IllegalArgumentException) {
    throw AppException(
        status = HttpStatusCode.BadRequest,
        code = "VALIDATION_ERROR",
        messageFa = "جنسیت کمد ارسالی نامعتبر است.",
    )
}

private fun parseLockerStatus(raw: String): LockerStatus = when (raw.trim().uppercase()) {
    "AVAILABLE" -> LockerStatus.AVAILABLE
    "OCCUPIED" -> LockerStatus.OCCUPIED
    "MAINTENANCE", "OUT_OF_SERVICE" -> LockerStatus.MAINTENANCE
    else -> throw AppException(
        status = HttpStatusCode.BadRequest,
        code = "VALIDATION_ERROR",
        messageFa = "وضعیت کمد ارسالی نامعتبر است.",
    )
}
