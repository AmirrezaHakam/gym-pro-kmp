package com.gympro.server.sms

import com.gympro.domain.dto.SendReminderRequest
import com.gympro.domain.dto.SmsLogsPageDto
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.SmsLog
import com.gympro.domain.model.SmsProviderType
import com.gympro.domain.model.SmsSendStatus
import com.gympro.domain.model.SmsTemplateType
import com.gympro.domain.model.SubscriptionStatus
import com.gympro.domain.validation.IranianInputValidator
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.CheckInsTable
import com.gympro.server.db.MembersTable
import com.gympro.server.db.SmsLogsTable
import com.gympro.server.db.SubscriptionsTable
import com.gympro.server.plugins.AppException
import com.gympro.server.service.AuditService
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.UUID
import kotlin.math.ceil

private const val MS_PER_DAY = 86_400_000L

class SmsService(
    private val database: Database,
    private val config: ServerConfig,
    private val provider: SmsProvider = SmsProviderFactory.fromConfig(config),
) {
    fun activeProviderType(): SmsProviderType = provider.type

    suspend fun sendReminder(staffId: String, request: SendReminderRequest): SmsLog {
        val nowMs = System.currentTimeMillis()
        val memberMeta = transaction(database) {
            val member = MembersTable.selectAll()
                .where { MembersTable.id eq request.memberId }
                .limit(1)
                .firstOrNull()
                ?: throw AppException(
                    status = HttpStatusCode.NotFound,
                    code = "MEMBER_NOT_FOUND",
                    messageFa = "عضو مورد نظر یافت نشد.",
                )

            val memberName = member[MembersTable.fullName]
            val memberMobile = member[MembersTable.mobile]
            val memberCode = member[MembersTable.memberCode]
            val debtBalance = member[MembersTable.debtBalanceToman]

            val activeSubs = SubscriptionsTable.selectAll()
                .where { SubscriptionsTable.memberId eq request.memberId }
                .toList()
                .filter {
                    it[SubscriptionsTable.status] == SubscriptionStatus.ACTIVE.name &&
                        it[SubscriptionsTable.effectiveEndsAtMs] >= nowMs
                }
            val currentSub = activeSubs.minByOrNull { it[SubscriptionsTable.effectiveEndsAtMs] }
            val daysUntilExpiry = currentSub?.let {
                ceil((it[SubscriptionsTable.effectiveEndsAtMs] - nowMs).toDouble() / MS_PER_DAY.toDouble())
                    .toInt()
                    .coerceAtLeast(0)
            }
            val lastCheckInMs = CheckInsTable.selectAll()
                .where { CheckInsTable.memberId eq request.memberId }
                .toList()
                .filter { it[CheckInsTable.status] != "VOIDED" }
                .maxOfOrNull { it[CheckInsTable.checkedInAtMs] }
            val daysSinceCheckIn = lastCheckInMs?.let { ((nowMs - it) / MS_PER_DAY).toInt().coerceAtLeast(0) }

            MemberSmsMeta(
                name = memberName,
                mobile = memberMobile,
                code = memberCode,
                debtBalanceToman = debtBalance,
                daysUntilExpiry = daysUntilExpiry,
                daysSinceLastCheckIn = daysSinceCheckIn,
            )
        }

        val messageBody = request.customMessage?.trim()?.takeIf { it.isNotEmpty() }
            ?: when (request.templateType) {
                SmsTemplateType.WELCOME -> SmsTemplates.welcome(memberMeta.name, memberMeta.code)
                SmsTemplateType.PAYMENT_RECEIPT ->
                    SmsTemplates.paymentReceipt(memberMeta.name, 0L, "اشتراک باشگاه")
                SmsTemplateType.DEBT_SETTLEMENT ->
                    SmsTemplates.debtSettlement(memberMeta.name, 0L, memberMeta.debtBalanceToman)
                SmsTemplateType.EXPIRY_REMINDER -> {
                    if (memberMeta.daysUntilExpiry != null && memberMeta.daysUntilExpiry <= 3) {
                        SmsTemplates.expiryReminder(memberMeta.name, memberMeta.daysUntilExpiry)
                    } else if (memberMeta.daysSinceLastCheckIn != null && memberMeta.daysSinceLastCheckIn >= 10) {
                        SmsTemplates.inactiveReminder(memberMeta.name, memberMeta.daysSinceLastCheckIn)
                    } else {
                        SmsTemplates.expiryReminder(memberMeta.name, memberMeta.daysUntilExpiry)
                    }
                }
                SmsTemplateType.CUSTOM ->
                    throw AppException(
                        status = HttpStatusCode.BadRequest,
                        code = "SMS_MESSAGE_REQUIRED",
                        messageFa = "متن پیامک سفارشی نمی‌تواند خالی باشد.",
                    )
            }

        return sendSms(
            memberId = request.memberId,
            recipientMobile = memberMeta.mobile,
            templateType = request.templateType,
            messageBody = messageBody,
            sentByStaffId = staffId,
        )
    }

    suspend fun notifyPaymentReceipt(
        memberId: String,
        amountToman: Long,
        description: String,
        staffId: String,
    ) {
        val memberInfo = transaction(database) {
            MembersTable.selectAll()
                .where { MembersTable.id eq memberId }
                .limit(1)
                .firstOrNull()
                ?.let { it[MembersTable.fullName] to it[MembersTable.mobile] }
        } ?: return
        sendSms(
            memberId = memberId,
            recipientMobile = memberInfo.second,
            templateType = SmsTemplateType.PAYMENT_RECEIPT,
            messageBody = SmsTemplates.paymentReceipt(memberInfo.first, amountToman, description),
            sentByStaffId = staffId,
        )
    }

    suspend fun notifyDebtSettlement(
        memberId: String,
        settledAmountToman: Long,
        remainingDebtToman: Long,
        staffId: String,
    ) {
        val memberInfo = transaction(database) {
            MembersTable.selectAll()
                .where { MembersTable.id eq memberId }
                .limit(1)
                .firstOrNull()
                ?.let { it[MembersTable.fullName] to it[MembersTable.mobile] }
        } ?: return
        sendSms(
            memberId = memberId,
            recipientMobile = memberInfo.second,
            templateType = SmsTemplateType.DEBT_SETTLEMENT,
            messageBody = SmsTemplates.debtSettlement(memberInfo.first, settledAmountToman, remainingDebtToman),
            sentByStaffId = staffId,
        )
    }

    suspend fun sendSms(
        memberId: String?,
        recipientMobile: String,
        templateType: SmsTemplateType,
        messageBody: String,
        sentByStaffId: String?,
    ): SmsLog {
        val normalizedMobile = IranianInputValidator.normalizeMobileOrNull(recipientMobile)
            ?: recipientMobile.trim()
        val dispatch = runCatching {
            provider.send(normalizedMobile, messageBody)
        }.getOrElse { ex ->
            SmsDispatchResult(
                success = false,
                status = SmsSendStatus.FAILED,
                errorMessage = ex.message ?: "خطا در ارتباط با پنل پیامک",
            )
        }

        val nowMs = System.currentTimeMillis()
        val logId = UUID.randomUUID().toString()
        val activeProviderType = provider.type
        val cost = if (dispatch.status == SmsSendStatus.FAILED) 0L else config.smsUnitCostToman

        return transaction(database) {
            SmsLogsTable.insert {
                it[id] = logId
                it[SmsLogsTable.memberId] = memberId
                it[SmsLogsTable.recipientMobile] = normalizedMobile
                it[SmsLogsTable.templateType] = templateType.name
                it[SmsLogsTable.messageBody] = messageBody
                it[SmsLogsTable.provider] = activeProviderType.name
                it[status] = dispatch.status.name
                it[providerMessageId] = dispatch.providerMessageId
                it[costToman] = cost
                it[errorMessage] = dispatch.errorMessage?.take(500)
                it[SmsLogsTable.sentByStaffId] = sentByStaffId
                it[createdAtMs] = nowMs
            }

            if (sentByStaffId != null) {
                AuditService.appendInTx(
                    staffId = sentByStaffId,
                    actionType = if (dispatch.status == SmsSendStatus.FAILED) "SMS_FAILED" else "SMS_SENT",
                    severity = if (dispatch.status == SmsSendStatus.FAILED) AuditSeverity.WARNING else AuditSeverity.INFO,
                    entityType = if (memberId != null) "MEMBER" else "SMS",
                    entityId = memberId ?: logId,
                    description = "ارسال پیامک (${templateType.name}) به $normalizedMobile — وضعیت: ${dispatch.status.name}",
                    metadataJson = """{"smsLogId":"$logId","provider":"${activeProviderType.name}","status":"${dispatch.status.name}","costToman":$cost}""",
                    timestampMs = nowMs,
                )
            }

            SmsLogsTable.selectAll()
                .where { SmsLogsTable.id eq logId }
                .single()
                .toSmsLog()
        }
    }

    fun listLogs(page: Int, pageSize: Int): SmsLogsPageDto = transaction(database) {
        val allRows = SmsLogsTable.selectAll()
            .orderBy(SmsLogsTable.createdAtMs, SortOrder.DESC)
            .map { it.toSmsLog() }

        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val from = ((safePage - 1) * safeSize).coerceAtMost(allRows.size)
        val to = (from + safeSize).coerceAtMost(allRows.size)

        val totalCost = allRows.sumOf { it.costToman }
        val sentCount = allRows.count { it.status != SmsSendStatus.FAILED }.toLong()

        SmsLogsPageDto(
            items = allRows.subList(from, to),
            page = safePage,
            pageSize = safeSize,
            totalCount = allRows.size.toLong(),
            totalCostToman = totalCost,
            sentCount = sentCount,
            activeProvider = provider.type,
        )
    }

    private data class MemberSmsMeta(
        val name: String,
        val mobile: String,
        val code: String,
        val debtBalanceToman: Long,
        val daysUntilExpiry: Int?,
        val daysSinceLastCheckIn: Int?,
    )

    companion object {
        fun ResultRow.toSmsLog(): SmsLog = SmsLog(
            id = this[SmsLogsTable.id],
            memberId = this[SmsLogsTable.memberId],
            recipientMobile = this[SmsLogsTable.recipientMobile],
            templateType = SmsTemplateType.valueOf(this[SmsLogsTable.templateType]),
            messageBody = this[SmsLogsTable.messageBody],
            provider = SmsProviderType.valueOf(this[SmsLogsTable.provider]),
            status = SmsSendStatus.valueOf(this[SmsLogsTable.status]),
            providerMessageId = this[SmsLogsTable.providerMessageId],
            costToman = this[SmsLogsTable.costToman],
            errorMessage = this[SmsLogsTable.errorMessage],
            sentByStaffId = this[SmsLogsTable.sentByStaffId],
            createdAtMs = this[SmsLogsTable.createdAtMs],
        )
    }
}
