package com.gympro.server

import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.CloseShiftRequest
import com.gympro.domain.dto.CreateExpenseRequest
import com.gympro.domain.dto.CreateMemberRequest
import com.gympro.domain.dto.CreatePlanRequest
import com.gympro.domain.dto.CreateProductRequest
import com.gympro.domain.dto.CreateStaffRequest
import com.gympro.domain.dto.CreateSubscriptionRequest
import com.gympro.domain.dto.DebtSettlementRequest
import com.gympro.domain.dto.DebtSettlementResponse
import com.gympro.domain.dto.FinancialSummaryReportDto
import com.gympro.domain.dto.LiveEventDto
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.MemberDetailDto
import com.gympro.domain.dto.OpenShiftRequest
import com.gympro.domain.dto.PagedResponse
import com.gympro.domain.dto.PaymentSplitDto
import com.gympro.domain.dto.PosCheckoutItemRequest
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.VoidInvoiceRequest
import com.gympro.domain.dto.WalletTopUpRequest
import com.gympro.domain.dto.WalletTopUpResponse
import com.gympro.domain.model.AuditLog
import com.gympro.domain.model.CashLedgerEntry
import com.gympro.domain.model.CashLedgerEntryType
import com.gympro.domain.model.DebtLedgerEntry
import com.gympro.domain.model.DebtLedgerEntryType
import com.gympro.domain.model.ExpenseCategory
import com.gympro.domain.model.ExpensePaidFrom
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.PaymentChannel
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.Product
import com.gympro.domain.model.ShiftStatus
import com.gympro.domain.model.StaffRole
import com.gympro.domain.model.WalletLedgerEntry
import com.gympro.domain.model.WalletLedgerEntryType
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.AuditLogsTable
import com.gympro.server.db.DatabaseHandle
import com.gympro.server.db.ShiftsTable
import com.gympro.server.service.AuditService
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FinancialUpgradesV120Test {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun tempConfig(): ServerConfig {
        val tempDir = Files.createTempDirectory("gym-pro-v120-test-")
        val dbFile = tempDir.resolve("test-gym-v120.db").toAbsolutePath()
        val backupDir = tempDir.resolve("backups").toFile()
        return ServerConfig(
            dbUrl = "jdbc:sqlite:$dbFile",
            jwtSecret = "test-secret-key-32-bytes-minimum!!",
            seedEnabled = true,
            seedOwnerPassword = "OwnerPassword123",
            backupDir = backupDir.absolutePath,
            enableBackupScheduler = false,
            skipInitialOwnerPasswordRotationForTests = true,
        )
    }

    private fun io.ktor.server.testing.ApplicationTestBuilder.jsonClient(): HttpClient =
        createClient {
            install(ContentNegotiation) {
                json(json)
            }
            install(WebSockets)
        }

    private suspend fun HttpClient.login(username: String, password: String): AuthResponse =
        post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username, password, "dev-${UUID.randomUUID()}", "TestPC"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body()

    @Test
    fun `credit debt sale separates debt from wallet and enforces credit limit`() = testApplication {
        application { gymProModule(tempConfig()) }
        val client = jsonClient()
        val ownerToken = client.login("owner", "OwnerPassword123").accessToken

        client.post("/api/v1/shifts/open") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(OpenShiftRequest("شیفت صبح", 500_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }

        val memberDetail = client.post("/api/v1/members") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateMemberRequest(
                    fullName = "عضو نسیه تست",
                    mobile = "09123334455",
                    creditDebtLimitToman = 300_000L,
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>()

        // Top up wallet with 100,000 Toman via BANK_TRANSFER so wallet != 0
        val topUpResp = client.post("/api/v1/members/${memberDetail.member.id}/wallet-topup") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(WalletTopUpRequest(amountToman = 100_000L, paymentChannel = PaymentChannel.BANK_TRANSFER))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<WalletTopUpResponse>()
        assertEquals(100_000L, topUpResp.newBalanceToman)

        val product = client.post("/api/v1/products") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateProductRequest(
                    sku = "PRO-SHAKE-01",
                    name = "شیک پروتئین",
                    category = "DRINK",
                    salePriceToman = 120_000L,
                    initialStockQty = 10,
                    initialUnitCostToman = 70_000L,
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Product>()

        // Buy 2 shakes = 240,000 Toman strictly on CREDIT_DEBT
        client.post("/api/v1/pos/checkout") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                PosCheckoutRequest(
                    memberId = memberDetail.member.id,
                    items = listOf(PosCheckoutItemRequest(product.id, 2)),
                    payments = listOf(PaymentSplitDto(PaymentChannel.CREDIT_DEBT, 240_000L)),
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }

        val updatedMember = client.get("/api/v1/members/${memberDetail.member.id}") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<MemberDetailDto>().member

        // Wallet remains untouched (>= 0); debt increased to 240,000
        assertEquals(100_000L, updatedMember.walletBalanceToman)
        assertEquals(240_000L, updatedMember.debtBalanceToman)

        val debtLedger = client.get("/api/v1/members/${memberDetail.member.id}/debt-ledger") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<PagedResponse<DebtLedgerEntry>>()
        assertEquals(1, debtLedger.items.size)
        assertEquals(DebtLedgerEntryType.CHARGE_CREDIT, debtLedger.items.first().entryType)
        assertEquals(240_000L, debtLedger.items.first().signedAmountToman)
        assertEquals(240_000L, debtLedger.items.first().resultingDebtToman)

        // Attempt another 120,000 CREDIT_DEBT -> 240k + 120k = 360k > 300k limit -> 409 CREDIT_LIMIT_EXCEEDED
        val overLimitResp = client.post("/api/v1/pos/checkout") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                PosCheckoutRequest(
                    memberId = memberDetail.member.id,
                    items = listOf(PosCheckoutItemRequest(product.id, 1)),
                    payments = listOf(PaymentSplitDto(PaymentChannel.CREDIT_DEBT, 120_000L)),
                )
            )
        }
        assertEquals(HttpStatusCode.Conflict, overLimitResp.status)
        assertEquals("CREDIT_LIMIT_EXCEEDED", overLimitResp.body<ApiErrorResponse>().error.code)
    }

    @Test
    fun `debt settlement handles cash, pos_card, wallet, idempotency, and overpayment rejection`() = testApplication {
        application { gymProModule(tempConfig()) }
        val client = jsonClient()
        val ownerToken = client.login("owner", "OwnerPassword123").accessToken

        val openShift = client.post("/api/v1/shifts/open") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(OpenShiftRequest("شیفت تسویه", 200_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<ShiftDetailDto>()

        val member = client.post("/api/v1/members") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(CreateMemberRequest("بدهکار نمونه", "09124445566", creditDebtLimitToman = 1_000_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>().member

        // Give wallet 150,000 via BANK_TRANSFER
        client.post("/api/v1/members/${member.id}/wallet-topup") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(WalletTopUpRequest(amountToman = 150_000L, paymentChannel = PaymentChannel.BANK_TRANSFER))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }

        // Sell a subscription on CREDIT_DEBT for 500,000
        val plan = client.post("/api/v1/plans") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(CreatePlanRequest("ماهانه نسیه", PlanType.UNLIMITED_TIME, 30, priceToman = 500_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<com.gympro.domain.model.MembershipPlan>()

        client.post("/api/v1/subscriptions") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateSubscriptionRequest(
                    memberId = member.id,
                    planId = plan.id,
                    payments = listOf(PaymentSplitDto(PaymentChannel.CREDIT_DEBT, 500_000L)),
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }

        // 1) CASH settlement of 100,000 (with idempotent retry)
        val cashKey = UUID.randomUUID().toString()
        val cashSettle1 = client.post("/api/v1/members/${member.id}/debt-settlement") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", cashKey)
            contentType(ContentType.Application.Json)
            setBody(DebtSettlementRequest(amountToman = 100_000L, channel = PaymentChannel.CASH, note = "نقد"))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<DebtSettlementResponse>()
        assertEquals(400_000L, cashSettle1.member.debtBalanceToman)

        val cashSettleReplay = client.post("/api/v1/members/${member.id}/debt-settlement") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", cashKey)
            contentType(ContentType.Application.Json)
            setBody(DebtSettlementRequest(amountToman = 100_000L, channel = PaymentChannel.CASH, note = "نقد"))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<DebtSettlementResponse>()
        assertEquals(400_000L, cashSettleReplay.member.debtBalanceToman)

        // 2) POS_CARD settlement of 200,000
        val cardSettle = client.post("/api/v1/members/${member.id}/debt-settlement") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(DebtSettlementRequest(amountToman = 200_000L, channel = PaymentChannel.POS_CARD, note = "کارت"))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<DebtSettlementResponse>()
        assertEquals(200_000L, cardSettle.member.debtBalanceToman)

        // 3) WALLET settlement using "WALLET" string alias (100,000)
        val walletSettle = client.post("/api/v1/members/${member.id}/debt-settlement") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody("""{"amountToman":100000,"channel":"WALLET","note":"از کیف پول"}""")
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<DebtSettlementResponse>()
        assertEquals(100_000L, walletSettle.member.debtBalanceToman)
        assertEquals(50_000L, walletSettle.member.walletBalanceToman)

        // 4) Overpayment rejected with 409 SETTLEMENT_EXCEEDS_DEBT
        val overpay = client.post("/api/v1/members/${member.id}/debt-settlement") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(DebtSettlementRequest(amountToman = 150_000L, channel = PaymentChannel.CASH))
        }
        assertEquals(HttpStatusCode.Conflict, overpay.status)
        assertEquals("SETTLEMENT_EXCEEDS_DEBT", overpay.body<ApiErrorResponse>().error.code)

        // Verify shift expected cash + expected card + cash ledger entry
        val shiftNow = client.get("/api/v1/shifts/current") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<ShiftDetailDto>()
        assertEquals(300_000L, shiftNow.liveExpectedCashToman) // 200k opening + 100k debt settlement
        assertEquals(200_000L, shiftNow.shift.expectedCardToman) // 200k card debt settlement

        val cashLedger = client.get("/api/v1/shifts/${openShift.shift.id}/cash-ledger") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<PagedResponse<CashLedgerEntry>>()
        assertTrue(
            cashLedger.items.any {
                it.entryType == CashLedgerEntryType.DEBT_SETTLEMENT_CASH_IN && it.signedAmountToman == 100_000L
            }
        )
    }

    @Test
    fun `invoice void reverses credit debt and reduces open shift expected card total`() = testApplication {
        application { gymProModule(tempConfig()) }
        val client = jsonClient()
        val ownerToken = client.login("owner", "OwnerPassword123").accessToken

        client.post("/api/v1/shifts/open") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(OpenShiftRequest("شیفت ابطال", 100_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }

        val member = client.post("/api/v1/members") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(CreateMemberRequest("عضو ابطال", "09125556677", creditDebtLimitToman = 500_000L))
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>().member

        val product = client.post("/api/v1/products") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                CreateProductRequest(
                    sku = "BAR-01",
                    name = "پروتئین بار",
                    category = "SNACK",
                    salePriceToman = 100_000L,
                    initialStockQty = 5,
                    initialUnitCostToman = 60_000L,
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Product>()

        // Split checkout: 60,000 POS_CARD + 140,000 CREDIT_DEBT
        val invoice = client.post("/api/v1/pos/checkout") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(
                PosCheckoutRequest(
                    memberId = member.id,
                    items = listOf(PosCheckoutItemRequest(product.id, 2)),
                    payments = listOf(
                        PaymentSplitDto(PaymentChannel.POS_CARD, 60_000L),
                        PaymentSplitDto(PaymentChannel.CREDIT_DEBT, 140_000L),
                    ),
                )
            )
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Invoice>()

        val shiftBeforeVoid = client.get("/api/v1/shifts/current") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ShiftDetailDto>()
        assertEquals(60_000L, shiftBeforeVoid.shift.expectedCardToman)

        val voided = client.post("/api/v1/invoices/${invoice.id}/void") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(VoidInvoiceRequest("خطای ثبت"))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<Invoice>()
        assertEquals(InvoiceStatus.VOIDED, voided.status)

        val memberAfterVoid = client.get("/api/v1/members/${member.id}") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<MemberDetailDto>().member
        assertEquals(0L, memberAfterVoid.debtBalanceToman)

        val debtLedger = client.get("/api/v1/members/${member.id}/debt-ledger") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<PagedResponse<DebtLedgerEntry>>()
        assertTrue(
            debtLedger.items.any {
                it.entryType == DebtLedgerEntryType.VOID_REVERSAL &&
                    it.signedAmountToman == -140_000L &&
                    it.resultingDebtToman == 0L
            }
        )

        val shiftAfterVoid = client.get("/api/v1/shifts/current") {
            header(HttpHeaders.Authorization, "Bearer $ownerToken")
        }.body<ShiftDetailDto>()
        assertEquals(0L, shiftAfterVoid.shift.expectedCardToman)
    }

    @Test
    fun `voiding partially settled credit refunds cash and wallet settlements to the wallet`() = creditVoidScenario {
        val invoice = creditSale()
        settle(20_000L, PaymentChannel.CASH)
        settle(10_000L, PaymentChannel.WALLET_DEDUCT)
        assertBalances(debtToman = 20_000L, walletToman = initialWalletToman - 10_000L)
        val cashBeforeVoid = cashLedger(initialShiftId)
        assertTrue(cashBeforeVoid.any {
            it.entryType == CashLedgerEntryType.DEBT_SETTLEMENT_CASH_IN && it.signedAmountToman == 20_000L
        })

        void(invoice)
        assertBalances(debtToman = 0L, walletToman = initialWalletToman - 10_000L + 30_000L)
        assertEquals(-20_000L, reversals(invoice).single().signedAmountToman)
        assertEquals(0L, reversals(invoice).single().resultingDebtToman)
        val refund = refunds(invoice).single()
        assertEquals(30_000L, refund.signedAmountToman)
        assertEquals(initialWalletToman + 20_000L, refund.resultingBalanceToman)
        assertEquals(cashBeforeVoid, cashLedger(initialShiftId))
        val current = get<ShiftDetailDto>("/api/v1/shifts/current")
        assertEquals(120_000L, current.liveExpectedCashToman)
        assertEquals(120_000L, current.shift.expectedCashToman)
        assertVoidAudit(invoice, unpaidToman = 20_000L, settledToman = 30_000L)

        val report = get<FinancialSummaryReportDto>("/api/v1/reports/financial-summary")
        assertEquals(0L, report.debtChargedToman)
        assertEquals(30_000L, report.debtSettledToman)
        assertEquals(30_000L, report.settledCreditRefundedToWalletToman)
        assertEquals(0L, report.totalOutstandingDebtToman)

        val csv = get<String>("/api/v1/reports/export/financial.csv")
        assertTrue(
            csv.lineSequence().any {
                it.startsWith(
                    "خلاصه مالی,بدهی تسویه‌شده برگشتی به کیف پول بابت ابطال (تومان),30000,",
                )
            },
            "financial CSV must include the settled credit wallet refund row with 30000: $csv",
        )
    }

    @Test
    fun `voiding fully settled credit refunds the full amount without a debt reversal`() = creditVoidScenario {
        val invoice = creditSale()
        settle(50_000L, PaymentChannel.POS_CARD)
        assertBalances(debtToman = 0L, walletToman = initialWalletToman)

        void(invoice)
        assertBalances(debtToman = 0L, walletToman = initialWalletToman + 50_000L)
        assertTrue(reversals(invoice).isEmpty())
        assertEquals(50_000L, refunds(invoice).single().signedAmountToman)
        assertEquals(50_000L, get<ShiftDetailDto>("/api/v1/shifts/current").shift.expectedCardToman)
        assertVoidAudit(invoice, unpaidToman = 0L, settledToman = 50_000L)
    }

    @Test
    fun `voiding unsettled credit reverses the full debt without a wallet refund`() = creditVoidScenario {
        val invoice = creditSale()
        assertBalances(debtToman = 50_000L, walletToman = initialWalletToman)

        void(invoice)
        assertBalances(debtToman = 0L, walletToman = initialWalletToman)
        assertEquals(-50_000L, reversals(invoice).single().signedAmountToman)
        assertTrue(refunds(invoice).isEmpty())
        assertVoidAudit(invoice, unpaidToman = 50_000L, settledToman = 0L)
    }

    @Test
    fun `FIFO separates two invoices and mixed credit void preserves closed shift settlements`() = creditVoidScenario {
        val olderMixed = creditSale(walletToman = 10_000L)
        val newerUnsettled = creditSale()
        settle(20_000L, PaymentChannel.CASH)
        settle(10_000L, PaymentChannel.POS_CARD)
        assertBalances(debtToman = 70_000L, walletToman = initialWalletToman - 10_000L)

        val closed = post(
            "/api/v1/shifts/$initialShiftId/close",
            CloseShiftRequest(actualCountedCashToman = 120_000L, actualCardToman = 10_000L),
            HttpStatusCode.OK,
        ).body<ShiftDetailDto>()
        assertEquals(120_000L, closed.shift.expectedCashToman)
        assertEquals(10_000L, closed.shift.expectedCardToman)
        val closedCashLedger = cashLedger(initialShiftId)
        post("/api/v1/shifts/open", OpenShiftRequest("شیفت جدید", 70_000L))

        // Total member debt is 70k, but only 20k belongs to the older invoice.
        void(olderMixed)
        assertBalances(debtToman = 50_000L, walletToman = initialWalletToman + 30_000L)
        assertEquals(-20_000L, reversals(olderMixed).single().signedAmountToman)
        assertEquals(50_000L, reversals(olderMixed).single().resultingDebtToman)
        assertEquals(
            listOf(10_000L to initialWalletToman, 30_000L to (initialWalletToman + 30_000L)),
            refunds(olderMixed).sortedBy { it.createdAtMs }.map { it.signedAmountToman to it.resultingBalanceToman },
        )

        void(newerUnsettled)
        assertBalances(debtToman = 0L, walletToman = initialWalletToman + 30_000L)
        assertEquals(-50_000L, reversals(newerUnsettled).single().signedAmountToman)
        assertTrue(refunds(newerUnsettled).isEmpty())
        assertEquals(closedCashLedger, cashLedger(initialShiftId))
        val persistedClosedTotals = transaction(database) {
            ShiftsTable.selectAll().where { ShiftsTable.id eq initialShiftId }.single().let {
                it[ShiftsTable.expectedCashToman] to it[ShiftsTable.expectedCardToman]
            }
        }
        assertEquals(120_000L to 10_000L, persistedClosedTotals)
        assertEquals(70_000L, get<ShiftDetailDto>("/api/v1/shifts/current").liveExpectedCashToman)
        assertVoidAudit(olderMixed, unpaidToman = 20_000L, settledToman = 30_000L)
        assertVoidAudit(newerUnsettled, unpaidToman = 50_000L, settledToman = 0L)
    }

    @Test
    fun `outstanding debt spans members and report windows while voided credit is excluded`() = creditVoidScenario {
        creditSale()
        settle(20_000L, PaymentChannel.BANK_TRANSFER)

        val secondMember = post(
            "/api/v1/members",
            CreateMemberRequest("عضو دوم گزارش", "09125556678", creditDebtLimitToman = 500_000L),
        ).body<MemberDetailDto>().member
        creditSale(forMemberId = secondMember.id)
        val voidedInvoice = creditSale()
        void(voidedInvoice)
        assertBalances(debtToman = 30_000L, walletToman = initialWalletToman)
        assertEquals(50_000L, get<MemberDetailDto>("/api/v1/members/${secondMember.id}").member.debtBalanceToman)

        val reportPath = "/api/v1/reports/financial-summary"
        val current = get<FinancialSummaryReportDto>(reportPath)
        assertEquals(100_000L, current.debtChargedToman)
        assertEquals(20_000L, current.debtSettledToman)
        assertEquals(1, current.voidedInvoiceCount)
        assertEquals(80_000L, current.totalOutstandingDebtToman)

        val futureStartMs = System.currentTimeMillis() + 86_400_000L
        val futureEndMs = futureStartMs + 86_400_000L
        val futureQuery = "fromMs=$futureStartMs&toMs=$futureEndMs"
        val future = get<FinancialSummaryReportDto>("$reportPath?$futureQuery")
        assertEquals(0L, future.debtChargedToman)
        assertEquals(0L, future.debtSettledToman)
        assertEquals(80_000L, future.totalOutstandingDebtToman)

        val csv = get<String>("/api/v1/reports/export/financial.csv?$futureQuery")
        assertTrue(csv.lineSequence().any { it == "خلاصه مالی,کل مانده بدهی فعلی اعضا (تومان),80000,," })
    }

    private fun creditVoidScenario(block: suspend CreditVoidFixture.() -> Unit) = testApplication {
        var handle: DatabaseHandle? = null
        application { handle = gymProModule(tempConfig()) }
        val client = jsonClient()
        val token = client.login("owner", "OwnerPassword123").accessToken
        CreditVoidFixture(client, token, checkNotNull(handle).database).apply { start() }.block()
    }

    private class CreditVoidFixture(
        private val client: HttpClient,
        private val token: String,
        val database: Database,
    ) {
        val initialWalletToman = 40_000L
        private lateinit var memberId: String
        private lateinit var productId: String
        lateinit var initialShiftId: String
            private set

        suspend fun start() {
            initialShiftId = post("/api/v1/shifts/open", OpenShiftRequest("شیفت تسویه", 100_000L))
                .body<ShiftDetailDto>().shift.id
            memberId = post(
                "/api/v1/members",
                CreateMemberRequest("عضو تسویه", "09125556677", creditDebtLimitToman = 500_000L),
            ).body<MemberDetailDto>().member.id
            post(
                "/api/v1/members/$memberId/wallet-topup",
                WalletTopUpRequest(amountToman = initialWalletToman, paymentChannel = PaymentChannel.BANK_TRANSFER),
            )
            productId = post(
                "/api/v1/products",
                CreateProductRequest(
                    sku = "CREDIT-01",
                    name = "نوشیدنی",
                    category = "DRINK",
                    salePriceToman = 10_000L,
                    initialStockQty = 20,
                    initialUnitCostToman = 5_000L,
                ),
            ).body<Product>().id
            assertBalances(debtToman = 0L, walletToman = initialWalletToman)
        }

        suspend fun creditSale(walletToman: Long = 0L, forMemberId: String = memberId): Invoice {
            val creditToman = 50_000L
            val payments = buildList {
                add(PaymentSplitDto(PaymentChannel.CREDIT_DEBT, creditToman))
                if (walletToman > 0L) add(PaymentSplitDto(PaymentChannel.WALLET_DEDUCT, walletToman))
            }
            return post(
                "/api/v1/pos/checkout",
                PosCheckoutRequest(
                    memberId = forMemberId,
                    items = listOf(PosCheckoutItemRequest(productId, ((creditToman + walletToman) / 10_000L).toInt())),
                    payments = payments,
                ),
            ).body()
        }

        suspend fun settle(amountToman: Long, channel: PaymentChannel) {
            post("/api/v1/members/$memberId/debt-settlement", DebtSettlementRequest(amountToman, channel))
        }

        suspend fun void(invoice: Invoice) {
            val voided = post(
                "/api/v1/invoices/${invoice.id}/void", VoidInvoiceRequest("دلیل \"تست\""), HttpStatusCode.OK,
            ).body<Invoice>()
            assertEquals(InvoiceStatus.VOIDED, voided.status)
        }

        suspend fun assertBalances(debtToman: Long, walletToman: Long) {
            val member = get<MemberDetailDto>("/api/v1/members/$memberId").member
            assertEquals(debtToman, member.debtBalanceToman)
            assertEquals(walletToman, member.walletBalanceToman)
            assertEquals(debtToman, debtLedger().sumOf { it.signedAmountToman })
            assertEquals(walletToman, walletLedger().sumOf { it.signedAmountToman })
        }

        suspend fun reversals(invoice: Invoice): List<DebtLedgerEntry> = debtLedger().filter {
            it.entryType == DebtLedgerEntryType.VOID_REVERSAL && it.referenceInvoiceId == invoice.id
        }

        suspend fun refunds(invoice: Invoice): List<WalletLedgerEntry> = walletLedger().filter {
            it.entryType == WalletLedgerEntryType.REFUND && it.referenceInvoiceId == invoice.id
        }

        suspend fun cashLedger(shiftId: String): List<CashLedgerEntry> =
            get<PagedResponse<CashLedgerEntry>>("/api/v1/shifts/$shiftId/cash-ledger").items

        fun assertVoidAudit(invoice: Invoice, unpaidToman: Long, settledToman: Long) {
            val row = transaction(database) {
                AuditLogsTable.selectAll().where {
                    (AuditLogsTable.entityId eq invoice.id) and (AuditLogsTable.actionType eq "INVOICE_VOIDED")
                }.single()
            }
            val metadata = Json.parseToJsonElement(row[AuditLogsTable.metadataJson]).jsonObject
            assertEquals(unpaidToman, metadata.getValue("unpaidDebtReversedToman").jsonPrimitive.long)
            assertEquals(settledToman, metadata.getValue("settledCreditRefundedToWalletToman").jsonPrimitive.long)
            assertTrue(row[AuditLogsTable.description].contains("برگشت بدهی پرداخت‌نشده: $unpaidToman تومان"))
            assertTrue(row[AuditLogsTable.description].contains("بازگشت مبلغ تسویه‌شده به کیف پول: $settledToman تومان"))
            val verification = AuditService.verifyChain(database)
            assertTrue(verification.valid, verification.message)
        }

        private suspend fun debtLedger(): List<DebtLedgerEntry> =
            get<PagedResponse<DebtLedgerEntry>>("/api/v1/members/$memberId/debt-ledger").items

        private suspend fun walletLedger(): List<WalletLedgerEntry> =
            get<PagedResponse<WalletLedgerEntry>>("/api/v1/members/$memberId/wallet-ledger").items

        suspend inline fun <reified Request : Any> post(
            path: String, request: Request, status: HttpStatusCode = HttpStatusCode.Created,
        ) = client.post(path) {
            header(HttpHeaders.Authorization, "Bearer $token")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody(request)
        }.also { assertEquals(status, it.status, it.bodyAsText()) }

        suspend inline fun <reified Response> get(path: String): Response =
            client.get(path) { header(HttpHeaders.Authorization, "Bearer $token") }
                .also { assertEquals(HttpStatusCode.OK, it.status, it.bodyAsText()) }.body()
    }

    @Test
    fun `shift close reconciles pos card totals, enforces discrepancy reason, audits metadata, and emits ws alert`() =
        testApplication {
            application { gymProModule(tempConfig()) }
            val client = jsonClient()
            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            val openShift = client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت کارتخوان", 400_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<ShiftDetailDto>()

            val product = client.post("/api/v1/products") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateProductRequest(
                        sku = "WATER-500",
                        name = "آب معدنی",
                        category = "DRINK",
                        salePriceToman = 100_000L,
                        initialStockQty = 10,
                        initialUnitCostToman = 50_000L,
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Product>()

            // Checkout 200,000 via POS_CARD
            client.post("/api/v1/pos/checkout") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    PosCheckoutRequest(
                        items = listOf(PosCheckoutItemRequest(product.id, 2)),
                        payments = listOf(PaymentSplitDto(PaymentChannel.POS_CARD, 200_000L)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val shiftBeforeClose = client.get("/api/v1/shifts/current") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.body<ShiftDetailDto>()
            assertEquals(200_000L, shiftBeforeClose.shift.expectedCardToman)

            // Cash matches (400,000), card is short by 40,000 (160,000), blank notes -> 400 DISCREPANCY_REASON_REQUIRED
            val badClose = client.post("/api/v1/shifts/${openShift.shift.id}/close") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CloseShiftRequest(
                        actualCountedCashToman = 400_000L,
                        actualCardToman = 160_000L,
                        notes = "   ",
                    )
                )
            }
            assertEquals(HttpStatusCode.BadRequest, badClose.status)
            assertEquals("DISCREPANCY_REASON_REQUIRED", badClose.body<ApiErrorResponse>().error.code)

            var receivedCardAlert: LiveEventDto? = null
            client.webSocket(
                path = "/ws/v1/live",
                request = { header(HttpHeaders.Authorization, "Bearer $ownerToken") },
            ) {
                val firstFrame = withTimeout(3_000L) { incoming.receive() } as Frame.Text
                assertEquals("LIVE_METRICS_SNAPSHOT", json.decodeFromString<LiveEventDto>(firstFrame.readText()).type)

                val closed = client.post("/api/v1/shifts/${openShift.shift.id}/close") {
                    header(HttpHeaders.Authorization, "Bearer $ownerToken")
                    header("Idempotency-Key", UUID.randomUUID().toString())
                    contentType(ContentType.Application.Json)
                    setBody(
                        CloseShiftRequest(
                            actualCountedCashToman = 400_000L,
                            actualCardToman = 160_000L,
                            notes = "یک تراکنش کارتخوان ناموفق بود",
                        )
                    )
                }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<ShiftDetailDto>()

                assertEquals(ShiftStatus.CLOSED, closed.shift.status)
                assertEquals(200_000L, closed.shift.expectedCardToman)
                assertEquals(160_000L, closed.shift.actualCardToman)
                assertEquals(-40_000L, closed.shift.cardDiscrepancyToman)

                withTimeout(5_000L) {
                    while (receivedCardAlert == null) {
                        val frame = incoming.receive() as? Frame.Text ?: continue
                        val ev = json.decodeFromString<LiveEventDto>(frame.readText())
                        if (ev.type == "ALERT_RAISED" && ev.payloadJson.contains("CARD_DISCREPANCY")) {
                            receivedCardAlert = ev
                        }
                    }
                }
            }

            val alert = receivedCardAlert
            assertNotNull(alert)
            assertTrue(alert.payloadJson.contains("40000"))

            val audits = client.get("/api/v1/audit-logs?actionType=SHIFT_CLOSED") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<PagedResponse<AuditLog>>()
            val closedAudit = audits.items.firstOrNull { it.entityId == openShift.shift.id }
            assertNotNull(closedAudit)
            assertTrue(closedAudit.metadataJson.contains("cardDiscrepancyToman"))
            assertTrue(closedAudit.metadataJson.contains("-40000"))
        }

    @Test
    fun `financial reports and excel csv exports enforce rbac, compute accurate totals, and format bom csv`() =
        testApplication {
            application { gymProModule(tempConfig()) }
            val client = jsonClient()
            val ownerToken = client.login("owner", "OwnerPassword123").accessToken

            // Create RECEPTIONIST & MANAGER staff accounts
            client.post("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateStaffRequest(
                        fullName = "پذیرش گزارش",
                        username = "recep_rep",
                        mobile = "09129990001",
                        role = StaffRole.RECEPTIONIST,
                        password = "RecepPassword123",
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            client.post("/api/v1/staff") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateStaffRequest(
                        fullName = "مدیر گزارش",
                        username = "mgr_rep",
                        mobile = "09129990002",
                        role = StaffRole.MANAGER,
                        password = "MgrPassword123",
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val recepToken = client.login("recep_rep", "RecepPassword123").accessToken
            val mgrToken = client.login("mgr_rep", "MgrPassword123").accessToken

            // Open shift & generate real financial data (including comma/quote in member name for CSV quoting test)
            client.post("/api/v1/shifts/open") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(OpenShiftRequest("شیفت گزارش مالی", 500_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val member = client.post("/api/v1/members") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateMemberRequest("سارا, \"نیکو\"", "09128887766", creditDebtLimitToman = 500_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<MemberDetailDto>().member

            val plan = client.post("/api/v1/plans") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreatePlanRequest("پلن گزارش", PlanType.UNLIMITED_TIME, 30, priceToman = 1_000_000L))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<com.gympro.domain.model.MembershipPlan>()

            client.post("/api/v1/subscriptions") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateSubscriptionRequest(
                        memberId = member.id,
                        planId = plan.id,
                        payments = listOf(PaymentSplitDto(PaymentChannel.POS_CARD, 1_000_000L)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            val product = client.post("/api/v1/products") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    CreateProductRequest(
                        sku = "REP-ITEM-1",
                        name = "مکمل تست",
                        category = "SUPPLEMENT",
                        salePriceToman = 250_000L,
                        initialStockQty = 5,
                        initialUnitCostToman = 150_000L,
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<Product>()

            client.post("/api/v1/pos/checkout") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(
                    PosCheckoutRequest(
                        memberId = member.id,
                        items = listOf(PosCheckoutItemRequest(product.id, 1)),
                        payments = listOf(PaymentSplitDto(PaymentChannel.CREDIT_DEBT, 250_000L)),
                    )
                )
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            client.post("/api/v1/members/${member.id}/debt-settlement") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(DebtSettlementRequest(amountToman = 100_000L, channel = PaymentChannel.CASH))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            client.post("/api/v1/expenses") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType(ContentType.Application.Json)
                setBody(CreateExpenseRequest("قبض برق", ExpenseCategory.RENT_UTILITIES, 300_000L, ExpensePaidFrom.BANK_ACCOUNT))
            }.also { assertEquals(HttpStatusCode.Created, it.status) }

            // RBAC: RECEPTIONIST receives 403 on all 3 reporting endpoints
            listOf(
                "/api/v1/reports/financial-summary",
                "/api/v1/reports/export/financial.csv",
                "/api/v1/reports/export/invoices.csv",
            ).forEach { path ->
                val res = client.get(path) { header(HttpHeaders.Authorization, "Bearer $recepToken") }
                assertEquals(HttpStatusCode.Forbidden, res.status)
            }

            // MANAGER gets 200 and accurate totals
            val summary = client.get("/api/v1/reports/financial-summary") {
                header(HttpHeaders.Authorization, "Bearer $mgrToken")
            }.also { assertEquals(HttpStatusCode.OK, it.status) }.body<FinancialSummaryReportDto>()

            assertEquals(1_000_000L, summary.subscriptionRevenueToman)
            assertEquals(250_000L, summary.posRevenueToman)
            assertEquals(150_000L, summary.posCogsToman)
            assertEquals(100_000L, summary.posGrossProfitToman)
            assertEquals(1_250_000L, summary.totalGrossRevenueToman)
            assertEquals(250_000L, summary.debtChargedToman)
            assertEquals(100_000L, summary.debtSettledToman)
            assertEquals(300_000L, summary.totalExpensesToman)
            assertEquals(1_250_000L - 150_000L - 300_000L, summary.netOperatingProfitToman)
            assertEquals(2, summary.paidInvoiceCount)

            // OWNER exports financial.csv
            val finCsvResp = client.get("/api/v1/reports/export/financial.csv") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }
            assertEquals(HttpStatusCode.OK, finCsvResp.status)
            assertTrue(finCsvResp.headers[HttpHeaders.ContentType]?.contains("text/csv") == true)
            assertTrue(finCsvResp.headers[HttpHeaders.ContentDisposition]?.contains("gympro-financial-summary.csv") == true)
            val finCsv = finCsvResp.bodyAsText()
            assertTrue(finCsv.startsWith("\uFEFF"), "CSV must start with UTF-8 BOM")
            assertTrue(finCsv.contains("کل درآمد ناخالص"))
            assertTrue(finCsv.contains("سود عملیاتی خالص"))
            assertTrue(finCsv.contains("\r\n"))

            // OWNER exports invoices.csv & verifies RFC 4180 escaping of comma & quotes
            val invCsvResp = client.get("/api/v1/reports/export/invoices.csv") {
                header(HttpHeaders.Authorization, "Bearer $ownerToken")
            }
            assertEquals(HttpStatusCode.OK, invCsvResp.status)
            assertTrue(invCsvResp.headers[HttpHeaders.ContentType]?.contains("text/csv") == true)
            assertTrue(invCsvResp.headers[HttpHeaders.ContentDisposition]?.contains("gympro-invoices.csv") == true)
            val invCsv = invCsvResp.bodyAsText()
            assertTrue(invCsv.startsWith("\uFEFF"))
            assertTrue(invCsv.contains("شماره فاکتور"))
            assertTrue(invCsv.contains("\"سارا, \"\"نیکو\"\"\""), "RFC 4180 quoting expected for comma/quotes in cell: $invCsv")
        }
}
