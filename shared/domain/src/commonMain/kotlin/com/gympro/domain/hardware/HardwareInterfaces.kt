package com.gympro.domain.hardware

import kotlinx.serialization.Serializable

@Serializable
data class PrintableReceiptLine(
    val title: String,
    val qty: Int,
    val unitPriceToman: Long,
    val lineTotalToman: Long,
)

@Serializable
data class PrintableReceipt(
    val invoiceNumber: String,
    val issuedAtMs: Long,
    val memberName: String? = null,
    val staffName: String,
    val items: List<PrintableReceiptLine>,
    val discountToman: Long,
    val totalPayableToman: Long,
)

interface ReceiptPrinter {
    suspend fun printInvoice(receipt: PrintableReceipt): Result<Unit>
    suspend fun isConnected(): Boolean
}

interface AccessControlBridge {
    suspend fun unlockTurnstile(memberId: String, checkInId: String): Result<Unit>
    suspend fun releaseLockerLock(lockerCode: String): Result<Unit>
}

class NoOpReceiptPrinter : ReceiptPrinter {
    override suspend fun printInvoice(receipt: PrintableReceipt): Result<Unit> = Result.success(Unit)
    override suspend fun isConnected(): Boolean = false
}

class NoOpAccessControlBridge : AccessControlBridge {
    override suspend fun unlockTurnstile(memberId: String, checkInId: String): Result<Unit> = Result.success(Unit)
    override suspend fun releaseLockerLock(lockerCode: String): Result<Unit> = Result.success(Unit)
}
