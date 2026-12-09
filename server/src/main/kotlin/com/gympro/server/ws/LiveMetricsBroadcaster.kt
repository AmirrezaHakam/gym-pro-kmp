package com.gympro.server.ws

import com.gympro.domain.dto.LiveEventDto
import com.gympro.server.service.DashboardService
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@Serializable
data class AlertEventPayload(
    val severity: String,
    val code: String,
    val messageFa: String,
)

@Serializable
data class CheckInEventPayload(
    val action: String,
    val checkInId: String,
    val memberName: String,
    val lockerId: String? = null,
)

@Serializable
data class InvoiceEventPayload(
    val invoiceId: String,
    val invoiceNumber: String,
    val invoiceType: String,
    val totalPayableToman: Long,
    val voidedBy: String? = null,
)

@Serializable
data class ShiftEventPayload(
    val action: String,
    val shiftId: String,
    val discrepancyToman: Long? = null,
)

class LiveMetricsBroadcaster(
    private val json: Json,
) {
    private val activeClients = AtomicInteger(0)

    private val _events = MutableSharedFlow<LiveEventDto>(
        replay = 0,
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<LiveEventDto> = _events.asSharedFlow()

    fun onClientConnected(): Int = activeClients.incrementAndGet()

    fun onClientDisconnected(): Int = activeClients.updateAndGet { (it - 1).coerceAtLeast(0) }

    fun activeClientCount(): Int = activeClients.get()

    fun emitEvent(
        type: String,
        payloadJson: String,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        _events.tryEmit(
            LiveEventDto(
                eventId = "evt_${UUID.randomUUID()}",
                type = type,
                timestampMs = timestampMs,
                payloadJson = payloadJson,
            )
        )
    }

    fun emitSnapshotInTx(nowMs: Long = System.currentTimeMillis()) {
        val snapshot = DashboardService.computeSnapshotInTx(nowMs)
        emitEvent(
            type = "LIVE_METRICS_SNAPSHOT",
            payloadJson = json.encodeToString(snapshot),
            timestampMs = nowMs,
        )
    }

    fun emitCheckInUpdated(
        action: String,
        checkInId: String,
        memberName: String,
        lockerId: String?,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        emitEvent(
            type = "CHECKIN_UPDATED",
            payloadJson = json.encodeToString(
                CheckInEventPayload(
                    action = action,
                    checkInId = checkInId,
                    memberName = memberName,
                    lockerId = lockerId,
                )
            ),
            timestampMs = nowMs,
        )
    }

    fun emitInvoiceCreated(
        invoiceId: String,
        invoiceNumber: String,
        invoiceType: String,
        totalPayableToman: Long,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        emitEvent(
            type = "INVOICE_CREATED",
            payloadJson = json.encodeToString(
                InvoiceEventPayload(
                    invoiceId = invoiceId,
                    invoiceNumber = invoiceNumber,
                    invoiceType = invoiceType,
                    totalPayableToman = totalPayableToman,
                )
            ),
            timestampMs = nowMs,
        )
    }

    fun emitInvoiceVoided(
        invoiceId: String,
        invoiceNumber: String,
        invoiceType: String,
        totalPayableToman: Long,
        voidedBy: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        emitEvent(
            type = "INVOICE_VOIDED",
            payloadJson = json.encodeToString(
                InvoiceEventPayload(
                    invoiceId = invoiceId,
                    invoiceNumber = invoiceNumber,
                    invoiceType = invoiceType,
                    totalPayableToman = totalPayableToman,
                    voidedBy = voidedBy,
                )
            ),
            timestampMs = nowMs,
        )
    }

    fun emitShiftEvent(
        action: String,
        shiftId: String,
        discrepancyToman: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        emitEvent(
            type = "SHIFT_EVENT",
            payloadJson = json.encodeToString(
                ShiftEventPayload(
                    action = action,
                    shiftId = shiftId,
                    discrepancyToman = discrepancyToman,
                )
            ),
            timestampMs = nowMs,
        )
    }

    fun emitAlert(
        severity: String,
        code: String,
        messageFa: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        emitEvent(
            type = "ALERT_RAISED",
            payloadJson = json.encodeToString(
                AlertEventPayload(
                    severity = severity,
                    code = code,
                    messageFa = messageFa,
                )
            ),
            timestampMs = nowMs,
        )
    }
}
