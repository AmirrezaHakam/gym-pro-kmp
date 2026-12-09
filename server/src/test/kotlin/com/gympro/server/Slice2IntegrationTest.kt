package com.gympro.server

import com.gympro.domain.calculator.WacInventoryCalculator
import com.gympro.domain.dto.AdjustInventoryRequest
import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreateProductRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.ItemsResponse
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.dto.PosCheckoutItemRequest
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.StockInRequest
import com.gympro.domain.dto.VoidInvoiceRequest
import com.gympro.domain.dto.WalletTopUpRequest
import com.gympro.domain.dto.WalletTopUpResponse
import com.gympro.domain.model.InventoryMovement
import com.gympro.domain.model.InventoryMovementType
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.Product
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.WalletLedgerEntry
import com.gympro.domain.model.WalletLedgerEntryType
import com.gympro.server.config.ServerConfig
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Slice2IntegrationTest {
    private fun tempConfig(): ServerConfig {
        val tempDir = Files.createTempDirectory("gym-pro-slice2-test-")
        val dbFile = tempDir.resolve("test-gym-s2.db").toAbsolutePath()
        return ServerConfig(
            dbUrl = "jdbc:sqlite:$dbFile",
            jwtSecret = "test-secret-key-32-bytes-minimum!!",
            seedEnabled = true,
            seedOwnerPassword = "OwnerPassword123",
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

    private suspend fun HttpClient.login(username: String, password: String): AuthResponse =
        post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username, password, "dev-${UUID.randomUUID()}", "TestPC"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body()

    @Test
    fun `wac recalculation across two stock-in batches and movements tracking`() = testApplication {
        application { gymProModule(tempConfig()) }
        val client = jsonClient()
        val ownerToken = client.login("owner", "OwnerPassword123").accessToken

        // Create product with 10 units @ 100_000 Toman
        val created = client.post("/api/v1/products") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateProductRequest(
                    sku = "SUP-CREATINE-01",
                    name = "کراتین مونوهیدرات ۳۰۰ گرمی",
                    category = "SUPPLEMENT",
                    salePriceToman = 180_000L,
                    initialStockQty = 10,
                    initialUnitCostToman = 100_000L,
                    minStockAlert = 3,
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Product>()

        assertEquals(10, created.stockQty)
        assertEquals(100_000L, created.wacCostToman)

        // Batch 2: stock-in 5 units @ 130_000 Toman -> expected WAC = (10*100_000 + 5*130_000) / 15 = 110_000
        val afterBatch2 = client.post("/api/v1/products/${created.id}/stock-in") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(StockInRequest(qtyAdded = 5, unitPurchaseCostToman = 130_000L, note = "فاکتور خرید ۱۰۲"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<Product>()

        assertEquals(15, afterBatch2.stockQty)
        assertEquals(110_000L, afterBatch2.wacCostToman)
        assertEquals(130_000L, afterBatch2.lastCostToman)

        // Batch 3: stock-in 10 units @ 160_000 Toman -> expected WAC = (15*110_000 + 10*160_000) / 25 = 130_000
        val expectedBatch3 = WacInventoryCalculator.calculateStockIn(15, 110_000L, 10, 160_000L)
        val afterBatch3 = client.post("/api/v1/products/${created.id}/stock-in") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(StockInRequest(qtyAdded = 10, unitPurchaseCostToman = 160_000L, note = "فاکتور خرید ۱۰۸"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<Product>()

        assertEquals(expectedBatch3.newStockQty, afterBatch3.stockQty)
        assertEquals(expectedBatch3.newWacCostToman, afterBatch3.wacCostToman)
        assertEquals(130_000L, afterBatch3.wacCostToman)

        val movements = client.get("/api/v1/products/${created.id}/movements") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<PagedResponse<InventoryMovement>>()

        assertEquals(3, movements.items.size)
        assertTrue(movements.items.all { it.movementType == InventoryMovementType.PURCHASE_IN })
    }

    @Test
    fun `pos checkout rejects oversell, payment mismatch, and debt or wallet over-limit atomically`() = testApplication {
        application { gymProModule(tempConfig()) }
        val client = jsonClient()
        val ownerToken = client.login("owner", "OwnerPassword123").accessToken

        // Open shift
        val shift = client.post("/api/v1/shifts/open") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(OpenShiftRequest("شیفت تست POS", 200_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<ShiftDetailDto>()

        // Create product with stock = 3
        val product = client.post("/api/v1/products") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateProductRequest(
                    sku = "BAR-ENERGY-01",
                    name = "انرژی‌بار پروتئینی",
                    category = "SNACK",
                    salePriceToman = 50_000L,
                    initialStockQty = 3,
                    initialUnitCostToman = 30_000L,
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Product>()

        // Create member with debt limit 60_000 Toman & 0 wallet balance
        val member = client.post("/api/v1/members") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateMemberRequest(
                    fullName = "امیر حسینی",
                    mobile = "09120001122",
                    creditDebtLimitToman = 60_000L,
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>().member

        // 1. Oversell (request 4 when stock is 3, even across split lines 2 + 2) -> 409 INSUFFICIENT_STOCK
        val oversellResp = client.post("/api/v1/pos/checkout") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                PosCheckoutRequest(
                    items = listOf(
                        PosCheckoutItemRequest(product.id, 2),
                        PosCheckoutItemRequest(product.id, 2),
                    ),
                    payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 200_000L)),
                )
            )
        }
        assertEquals(HttpStatusCode.Conflict, oversellResp.status)
        assertEquals("INSUFFICIENT_STOCK", oversellResp.body<ApiErrorResponse>().error.code)

        // Verify stock and cash drawer remain untouched
        val productsAfterOversell = client.get("/api/v1/products") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ItemsResponse<Product>>().items
        assertEquals(3, productsAfterOversell.first { it.id == product.id }.stockQty)
        val shiftAfterOversell = client.get("/api/v1/shifts/current") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ShiftDetailDto>()
        assertEquals(shift.liveExpectedCashToman, shiftAfterOversell.liveExpectedCashToman)

        // 2. Payment sum mismatch -> 422 PAYMENT_SUM_MISMATCH
        val mismatchResp = client.post("/api/v1/pos/checkout") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                PosCheckoutRequest(
                    items = listOf(PosCheckoutItemRequest(product.id, 2)), // 100_000
                    discountToman = 10_000L, // payable = 90_000
                    payments = listOf(PaymentSplitDto(PaymentChannel.CASH, 80_000L)),
                )
            )
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, mismatchResp.status)
        assertEquals("PAYMENT_SUM_MISMATCH", mismatchResp.body<ApiErrorResponse>().error.code)

        // 3. Insufficient wallet balance -> 409 INSUFFICIENT_WALLET_BALANCE
        val walletLowResp = client.post("/api/v1/pos/checkout") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                PosCheckoutRequest(
                    memberId = member.id,
                    items = listOf(PosCheckoutItemRequest(product.id, 1)),
                    payments = listOf(PaymentSplitDto(PaymentChannel.WALLET_DEDUCT, 50_000L)),
                )
            )
        }
        assertEquals(HttpStatusCode.Conflict, walletLowResp.status)
        assertEquals("INSUFFICIENT_WALLET_BALANCE", walletLowResp.body<ApiErrorResponse>().error.code)

        // 4. Debt limit exceeded (2 items = 100_000 > limit 60_000) -> 409 CREDIT_LIMIT_EXCEEDED
        val debtExceededResp = client.post("/api/v1/pos/checkout") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                PosCheckoutRequest(
                    memberId = member.id,
                    items = listOf(PosCheckoutItemRequest(product.id, 2)),
                    payments = listOf(PaymentSplitDto(PaymentChannel.CREDIT_DEBT, 100_000L)),
                )
            )
        }
        assertEquals(HttpStatusCode.Conflict, debtExceededResp.status)
        assertEquals("CREDIT_LIMIT_EXCEEDED", debtExceededResp.body<ApiErrorResponse>().error.code)
    }

    @Test
    fun `wallet cash top-up, idempotent pos checkout, atomic invoice void, and rbac enforcement`() = testApplication {
        application { gymProModule(tempConfig()) }
        val client = jsonClient()
        val ownerToken = client.login("owner", "OwnerPassword123").accessToken

        // Create RECEPTIONIST to test RBAC
        client.post("/api/v1/staff") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateStaffRequest(
                    fullName = "نگار پذیرش",
                    username = "negar",
                    mobile = "09128889900",
                    role = StaffRole.RECEPTIONIST,
                    password = "RecPassword123",
                    pin = "2468",
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }
        val recToken = client.login("negar", "RecPassword123").accessToken

        // Open shift with 300_000 float
        client.post("/api/v1/shifts/open") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(OpenShiftRequest("شیفت عصر", 300_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }

        // Create product with 10 units @ WAC 80_000, sale price 120_000
        val product = client.post("/api/v1/products") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateProductRequest(
                    sku = "SHK-ISO-01",
                    name = "شیک پروتئین ایزوله",
                    category = "DRINK",
                    salePriceToman = 120_000L,
                    initialStockQty = 10,
                    initialUnitCostToman = 80_000L,
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Product>()

        // RBAC checks for RECEPTIONIST
        val recCreateProduct = client.post("/api/v1/products") {
            header(HttpHeaders.Authorization, "Bearer $recToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(CreateProductRequest("X-1", "Test", "DRINK", 10_000L))
        }
        assertEquals(HttpStatusCode.Forbidden, recCreateProduct.status)
        assertEquals("RBAC_DENIED", recCreateProduct.body<ApiErrorResponse>().error.code)

        val recStockIn = client.post("/api/v1/products/${product.id}/stock-in") {
            header(HttpHeaders.Authorization, "Bearer $recToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(StockInRequest(5, 70_000L))
        }
        assertEquals(HttpStatusCode.Forbidden, recStockIn.status)

        val recAdjust = client.post("/api/v1/products/${product.id}/adjust") {
            header(HttpHeaders.Authorization, "Bearer $recToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(AdjustInventoryRequest(-1, InventoryMovementType.WASTE, "شکستگی"))
        }
        assertEquals(HttpStatusCode.Forbidden, recAdjust.status)

        // RECEPTIONIST sees products with WAC and lastCost redacted (null)
        val recProducts = client.get("/api/v1/products") {
            header(HttpHeaders.Authorization, "Bearer $recToken")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<ItemsResponse<Product>>().items
        val maskedProd = recProducts.first { it.id == product.id }
        assertNull(maskedProd.wacCostToman)
        assertNull(maskedProd.lastCostToman)

        // Register member
        val member = client.post("/api/v1/members") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(CreateMemberRequest("سهراب کریمی", "09127776655", creditDebtLimitToman = 100_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>().member

        // Wallet cash top-up: 200_000 CASH + 50_000 bonus -> wallet = 250_000, expected cash = 300_000 + 200_000 = 500_000
        val topUpResp = client.post("/api/v1/members/${member.id}/wallet-topup") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                WalletTopUpRequest(
                    amountToman = 200_000L,
                    bonusToman = 50_000L,
                    paymentChannel = PaymentChannel.CASH,
                    note = "شارژ نقدی اول ماه",
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<WalletTopUpResponse>()
        assertEquals(250_000L, topUpResp.newBalanceToman)

        val shiftAfterTopUp = client.get("/api/v1/shifts/current") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ShiftDetailDto>()
        assertEquals(500_000L, shiftAfterTopUp.liveExpectedCashToman)

        // POS Checkout: 3 units = 360_000 - 20_000 discount = 340_000 payable
        // Split: 140_000 CASH + 150_000 WALLET_DEDUCT + 50_000 POS_CARD
        val checkoutKey = UUID.randomUUID().toString()
        val checkoutPayload = PosCheckoutRequest(
            memberId = member.id,
            items = listOf(PosCheckoutItemRequest(product.id, 3)),
            discountToman = 20_000L,
            payments = listOf(
                PaymentSplitDto(PaymentChannel.CASH, 140_000L),
                PaymentSplitDto(PaymentChannel.WALLET_DEDUCT, 150_000L),
                PaymentSplitDto(PaymentChannel.POS_CARD, 50_000L),
            ),
        )
        val invoice1 = client.post("/api/v1/pos/checkout") {
            header(HttpHeaders.Authorization, "Bearer $recToken")
            header("Idempotency-Key", checkoutKey)
            contentType(ContentType.Application.Json)
            setBody(checkoutPayload)
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Invoice>()

        assertEquals(360_000L, invoice1.subtotalToman)
        assertEquals(340_000L, invoice1.totalPayableToman)
        assertEquals(240_000L, invoice1.totalCogsToman) // 3 * 80_000

        // Idempotent retry with SAME key returns same invoice without double-deducting stock or wallet
        val invoiceRetry = client.post("/api/v1/pos/checkout") {
            header(HttpHeaders.Authorization, "Bearer $recToken")
            header("Idempotency-Key", checkoutKey)
            contentType(ContentType.Application.Json)
            setBody(checkoutPayload)
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Invoice>()
        assertEquals(invoice1.id, invoiceRetry.id)

        // Verify stock is 7 (10 - 3), wallet is 100_000 (250_000 - 150_000), cash drawer is 640_000 (500_000 + 140_000)
        val stockAfterSale = client.get("/api/v1/products") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ItemsResponse<Product>>().items.first { it.id == product.id }.stockQty
        assertEquals(7, stockAfterSale)

        val memberAfterSale = client.get("/api/v1/members/${member.id}") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<MemberDetailDto>().member
        assertEquals(100_000L, memberAfterSale.walletBalanceToman)

        val shiftAfterSale = client.get("/api/v1/shifts/current") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ShiftDetailDto>()
        assertEquals(640_000L, shiftAfterSale.liveExpectedCashToman)

        // RECEPTIONIST cannot void invoice (403 RBAC_DENIED)
        val recVoidForbidden = client.post("/api/v1/invoices/${invoice1.id}/void") {
            header(HttpHeaders.Authorization, "Bearer $recToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(VoidInvoiceRequest("درخواست اشتباه"))
        }
        assertEquals(HttpStatusCode.Forbidden, recVoidForbidden.status)
        assertEquals("RBAC_DENIED", recVoidForbidden.body<ApiErrorResponse>().error.code)

        // OWNER voids invoice atomically
        val voidedInvoice = client.post("/api/v1/invoices/${invoice1.id}/void") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(VoidInvoiceRequest("انصراف مشتری بلافاصله پس از خرید"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<Invoice>()

        assertEquals(InvoiceStatus.VOIDED, voidedInvoice.status)
        assertNotNull(voidedInvoice.voidedAtMs)
        assertEquals(6, voidedInvoice.payments.size) // 3 original + 3 reversals
        assertEquals(3, voidedInvoice.payments.count { it.isReversal })

        // Stock restored to 10 & VOID_RETURN movement recorded
        val stockAfterVoid = client.get("/api/v1/products") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ItemsResponse<Product>>().items.first { it.id == product.id }.stockQty
        assertEquals(10, stockAfterVoid)

        val movements = client.get("/api/v1/products/${product.id}/movements") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<PagedResponse<InventoryMovement>>().items
        assertTrue(movements.any { it.movementType == InventoryMovementType.VOID_RETURN && it.qtyDelta == 3 })

        // Wallet restored to 250_000 & REFUND ledger entry recorded
        val memberAfterVoid = client.get("/api/v1/members/${member.id}") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<MemberDetailDto>().member
        assertEquals(250_000L, memberAfterVoid.walletBalanceToman)

        val walletLedger = client.get("/api/v1/members/${member.id}/wallet-ledger") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<PagedResponse<WalletLedgerEntry>>().items
        assertTrue(walletLedger.any { it.entryType == WalletLedgerEntryType.REFUND && it.signedAmountToman == 150_000L })

        // Cash drawer restored to 500_000 (640_000 - 140_000)
        val shiftAfterVoid = client.get("/api/v1/shifts/current") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ShiftDetailDto>()
        assertEquals(500_000L, shiftAfterVoid.liveExpectedCashToman)

        // Double void rejected -> 409 INVOICE_ALREADY_VOIDED
        val doubleVoidResp = client.post("/api/v1/invoices/${invoice1.id}/void") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(VoidInvoiceRequest("ابطال مجدد"))
        }
        assertEquals(HttpStatusCode.Conflict, doubleVoidResp.status)
        assertEquals("INVOICE_ALREADY_VOIDED", doubleVoidResp.body<ApiErrorResponse>().error.code)
    }
}
