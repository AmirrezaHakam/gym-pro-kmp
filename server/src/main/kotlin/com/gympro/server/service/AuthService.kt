package com.gympro.server.service

import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.PinSwitchRequest
import com.gympro.domain.dto.RefreshResponse
import com.gympro.domain.dto.RefreshTokenRequest
import com.gympro.domain.dto.StaffSummaryDto
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.StaffRole
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.StaffRefreshTokensTable
import com.gympro.server.db.StaffUsersTable
import com.gympro.server.plugins.AppException
import com.gympro.server.plugins.AuthenticatedStaff
import com.gympro.server.security.JwtService
import com.gympro.server.security.PasswordHasher
import com.gympro.server.security.PinRateLimiter
import com.gympro.server.security.TokenHashUtil
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

class AuthService(
    private val database: Database,
    private val config: ServerConfig,
    private val jwtService: JwtService,
    private val rateLimiter: PinRateLimiter,
) {
    fun login(request: LoginRequest): AuthResponse {
        val identifier = request.identifier.trim()
        val rateKey = "login:$identifier"
        if (rateLimiter.isBlocked(rateKey)) {
            throw AppException(
                status = HttpStatusCode.TooManyRequests,
                code = "RATE_LIMITED",
                messageFa = "تعداد تلاش‌های ناموفق بیش از حد مجاز است. لطفاً چند دقیقه صبر کنید.",
            )
        }

        val row = transaction(database) {
            StaffUsersTable.selectAll()
                .where { (StaffUsersTable.username eq identifier) or (StaffUsersTable.mobile eq identifier) }
                .limit(1)
                .firstOrNull()
        }

        if (row == null || row[StaffUsersTable.isActive] == 0 ||
            !PasswordHasher.verify(row[StaffUsersTable.passwordHash], request.password)
        ) {
            rateLimiter.recordFailure(rateKey)
            throw AppException(
                status = HttpStatusCode.Unauthorized,
                code = "INVALID_CREDENTIALS",
                messageFa = "نام کاربری یا رمز عبور اشتباه است.",
            )
        }
        rateLimiter.clear(rateKey)

        val staff = row.toStaffSummary()
        val nowMs = System.currentTimeMillis()
        val (accessToken, expiresAtMs) = jwtService.issueAccessToken(
            staffId = staff.id,
            role = staff.role,
            deviceId = request.deviceId,
            nowMs = nowMs,
        )
        val refreshToken = TokenHashUtil.generateOpaqueToken()

        transaction(database) {
            StaffRefreshTokensTable.insert {
                it[id] = UUID.randomUUID().toString()
                it[staffId] = staff.id
                it[tokenHash] = TokenHashUtil.sha256Hex(refreshToken)
                it[deviceId] = request.deviceId
                it[deviceName] = request.deviceName
                it[StaffRefreshTokensTable.expiresAtMs] = nowMs + config.refreshTokenTtlMs
                it[revokedAtMs] = null
                it[createdAtMs] = nowMs
            }
            AuditService.appendInTx(
                staffId = staff.id,
                actionType = "STAFF_LOGIN",
                severity = AuditSeverity.INFO,
                entityType = "STAFF",
                entityId = staff.id,
                description = "ورود اپراتور ${staff.fullName}",
                metadataJson = """{"deviceId":"${request.deviceId}"}""",
                timestampMs = nowMs,
            )
        }

        return AuthResponse(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtMs = expiresAtMs,
            staff = staff,
        )
    }

    fun refresh(request: RefreshTokenRequest): RefreshResponse {
        val nowMs = System.currentTimeMillis()
        val oldHash = TokenHashUtil.sha256Hex(request.refreshToken)

        return transaction(database) {
            val tokenRow = StaffRefreshTokensTable.selectAll()
                .where { StaffRefreshTokensTable.tokenHash eq oldHash }
                .limit(1)
                .firstOrNull()
                ?: throw AppException(
                    status = HttpStatusCode.Unauthorized,
                    code = "INVALID_REFRESH_TOKEN",
                    messageFa = "توکن بازیابی نامعتبر است.",
                )

            if (tokenRow[StaffRefreshTokensTable.revokedAtMs] != null ||
                tokenRow[StaffRefreshTokensTable.expiresAtMs] < nowMs ||
                tokenRow[StaffRefreshTokensTable.deviceId] != request.deviceId
            ) {
                throw AppException(
                    status = HttpStatusCode.Unauthorized,
                    code = "REFRESH_TOKEN_EXPIRED",
                    messageFa = "نشست منقضی شده است. لطفاً مجدداً وارد شوید.",
                )
            }

            val staffId = tokenRow[StaffRefreshTokensTable.staffId]
            val staffRow = StaffUsersTable.selectAll()
                .where { StaffUsersTable.id eq staffId }
                .limit(1)
                .firstOrNull()
                ?: throw AppException(
                    status = HttpStatusCode.Unauthorized,
                    code = "STAFF_NOT_FOUND",
                    messageFa = "کاربر یافت نشد.",
                )

            if (staffRow[StaffUsersTable.isActive] == 0) {
                throw AppException(
                    status = HttpStatusCode.Unauthorized,
                    code = "STAFF_INACTIVE",
                    messageFa = "حساب کاربری غیرفعال است.",
                )
            }

            // Rotate refresh token
            StaffRefreshTokensTable.update({ StaffRefreshTokensTable.id eq tokenRow[StaffRefreshTokensTable.id] }) {
                it[revokedAtMs] = nowMs
            }

            val newRefresh = TokenHashUtil.generateOpaqueToken()
            StaffRefreshTokensTable.insert {
                it[id] = UUID.randomUUID().toString()
                it[StaffRefreshTokensTable.staffId] = staffId
                it[tokenHash] = TokenHashUtil.sha256Hex(newRefresh)
                it[deviceId] = request.deviceId
                it[deviceName] = tokenRow[StaffRefreshTokensTable.deviceName]
                it[expiresAtMs] = nowMs + config.refreshTokenTtlMs
                it[revokedAtMs] = null
                it[createdAtMs] = nowMs
            }

            val role = StaffRole.valueOf(staffRow[StaffUsersTable.role])
            val (accessToken, expiresAtMs) = jwtService.issueAccessToken(
                staffId = staffId,
                role = role,
                deviceId = request.deviceId,
                nowMs = nowMs,
            )

            RefreshResponse(
                accessToken = accessToken,
                refreshToken = newRefresh,
                expiresAtMs = expiresAtMs,
            )
        }
    }

    fun pinSwitch(currentStaff: AuthenticatedStaff, request: PinSwitchRequest): AuthResponse {
        val rateKey = "pin:${request.deviceId}:${request.targetStaffId}"
        if (rateLimiter.isBlocked(rateKey)) {
            throw AppException(
                status = HttpStatusCode.TooManyRequests,
                code = "PIN_RATE_LIMITED",
                messageFa = "تعداد تلاش‌های پین ناموفق بیش از حد مجاز است.",
            )
        }

        val targetRow = transaction(database) {
            StaffUsersTable.selectAll()
                .where { StaffUsersTable.id eq request.targetStaffId }
                .limit(1)
                .firstOrNull()
        } ?: throw AppException(
            status = HttpStatusCode.NotFound,
            code = "STAFF_NOT_FOUND",
            messageFa = "اپراتور انتخاب‌شده یافت نشد.",
        )

        val targetRole = StaffRole.valueOf(targetRow[StaffUsersTable.role])
        val allowPinSwitch = targetRow[StaffUsersTable.allowPinSwitch] == 1
        val pinHash = targetRow[StaffUsersTable.pinHash]

        if (targetRow[StaffUsersTable.isActive] == 0) {
            throw AppException(
                status = HttpStatusCode.Forbidden,
                code = "STAFF_INACTIVE",
                messageFa = "حساب کاربری غیرفعال است.",
            )
        }

        if (!allowPinSwitch || pinHash.isNullOrBlank()) {
            throw AppException(
                status = HttpStatusCode.Forbidden,
                code = "PIN_SWITCH_DISABLED",
                messageFa = "تعویض سریع با پین برای این کاربر فعال نیست.",
            )
        }

        if (!PasswordHasher.verify(pinHash, request.pin)) {
            rateLimiter.recordFailure(rateKey)
            throw AppException(
                status = HttpStatusCode.Unauthorized,
                code = "INVALID_PIN",
                messageFa = "پین وارد شده نادرست است.",
            )
        }
        rateLimiter.clear(rateKey)

        val targetStaff = targetRow.toStaffSummary()
        val nowMs = System.currentTimeMillis()
        val (accessToken, expiresAtMs) = jwtService.issueAccessToken(
            staffId = targetStaff.id,
            role = targetRole,
            deviceId = request.deviceId,
            nowMs = nowMs,
        )
        val refreshToken = TokenHashUtil.generateOpaqueToken()

        transaction(database) {
            StaffRefreshTokensTable.insert {
                it[id] = UUID.randomUUID().toString()
                it[staffId] = targetStaff.id
                it[tokenHash] = TokenHashUtil.sha256Hex(refreshToken)
                it[deviceId] = request.deviceId
                it[deviceName] = "Reception-PIN-Switch"
                it[StaffRefreshTokensTable.expiresAtMs] = nowMs + config.refreshTokenTtlMs
                it[revokedAtMs] = null
                it[createdAtMs] = nowMs
            }
            AuditService.appendInTx(
                staffId = currentStaff.staffId,
                actionType = "STAFF_SWITCHED",
                severity = AuditSeverity.INFO,
                entityType = "STAFF",
                entityId = targetStaff.id,
                description = "تعویض اپراتور به ${targetStaff.fullName}",
                metadataJson = """{"fromStaffId":"${currentStaff.staffId}","toStaffId":"${targetStaff.id}"}""",
                timestampMs = nowMs,
            )
        }

        return AuthResponse(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtMs = expiresAtMs,
            staff = targetStaff,
        )
    }

    fun listStaff(activeOnly: Boolean): List<StaffSummaryDto> = transaction(database) {
        val query = if (activeOnly) {
            StaffUsersTable.selectAll().where { StaffUsersTable.isActive eq 1 }
        } else {
            StaffUsersTable.selectAll()
        }
        query.orderBy(StaffUsersTable.fullName, SortOrder.ASC).map { it.toStaffSummary() }
    }

    fun createStaff(actorStaffId: String, request: CreateStaffRequest): StaffSummaryDto {
        val username = request.username.trim()
        val mobile = request.mobile.trim()
        require(username.isNotEmpty() && mobile.isNotEmpty()) { "username and mobile required" }
        val nowMs = System.currentTimeMillis()
        val newId = UUID.randomUUID().toString()
        val allowPin = if (request.role == StaffRole.OWNER) false else request.allowPinSwitch

        return transaction(database) {
            val duplicate = StaffUsersTable.selectAll()
                .where { (StaffUsersTable.username eq username) or (StaffUsersTable.mobile eq mobile) }
                .limit(1)
                .any()
            if (duplicate) {
                throw AppException(
                    status = HttpStatusCode.Conflict,
                    code = "STAFF_ALREADY_EXISTS",
                    messageFa = "نام کاربری یا شماره موبایل تکراری است.",
                )
            }

            StaffUsersTable.insert {
                it[id] = newId
                it[fullName] = request.fullName.trim()
                it[StaffUsersTable.username] = username
                it[StaffUsersTable.mobile] = mobile
                it[role] = request.role.name
                it[passwordHash] = PasswordHasher.hash(request.password)
                it[pinHash] = request.pin?.takeIf { p -> p.isNotBlank() }?.let { p -> PasswordHasher.hash(p) }
                it[allowPinSwitch] = if (allowPin) 1 else 0
                it[isActive] = 1
                it[createdAtMs] = nowMs
                it[updatedAtMs] = nowMs
            }

            AuditService.appendInTx(
                staffId = actorStaffId,
                actionType = "STAFF_CREATED",
                severity = AuditSeverity.INFO,
                entityType = "STAFF",
                entityId = newId,
                description = "ایجاد کاربر ${request.fullName} (${request.role.name})",
                timestampMs = nowMs,
            )

            StaffSummaryDto(
                id = newId,
                fullName = request.fullName.trim(),
                username = username,
                mobile = mobile,
                role = request.role,
                allowPinSwitch = allowPin,
                isActive = true,
            )
        }
    }

    private fun ResultRow.toStaffSummary(): StaffSummaryDto = StaffSummaryDto(
        id = this[StaffUsersTable.id],
        fullName = this[StaffUsersTable.fullName],
        username = this[StaffUsersTable.username],
        mobile = this[StaffUsersTable.mobile],
        role = StaffRole.valueOf(this[StaffUsersTable.role]),
        allowPinSwitch = this[StaffUsersTable.allowPinSwitch] == 1,
        isActive = this[StaffUsersTable.isActive] == 1,
    )
}
