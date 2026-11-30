package com.gympro.data

import com.gympro.domain.hardware.AccessControlBridge
import com.gympro.domain.hardware.NoOpAccessControlBridge
import com.gympro.domain.hardware.NoOpReceiptPrinter
import com.gympro.domain.hardware.ReceiptPrinter
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Minimal compiling stub for :shared:data ready for Step 3B (Ktor client, Room KMP cache, and outbox sync).
 */
fun dataModule(): Module = module {
    single<ReceiptPrinter> { NoOpReceiptPrinter() }
    single<AccessControlBridge> { NoOpAccessControlBridge() }
}
