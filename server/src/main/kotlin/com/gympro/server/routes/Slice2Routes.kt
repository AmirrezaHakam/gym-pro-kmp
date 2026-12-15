package com.gympro.server.routes

import com.gympro.domain.dto.AdjustInventoryRequest
import com.gympro.domain.dto.CreateProductRequest
import com.gympro.domain.dto.DebtSettlementRequest
import com.gympro.domain.dto.ItemsResponse
import com.gympro.domain.dto.PosCheckoutRequest
import com.gympro.domain.dto.StockInRequest
import com.gympro.domain.dto.UpdateProductRequest
import com.gympro.domain.dto.VoidInvoiceRequest
import com.gympro.domain.dto.WalletTopUpRequest
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.StaffRole
import com.gympro.server.plugins.requireRoles
import com.gympro.server.plugins.requireStaff
import com.gympro.server.service.IdempotencyService
import com.gympro.server.service.PosAndInvoiceService
import com.gympro.server.service.ProductAndInventoryService
import com.gympro.server.service.WalletService
import com.gympro.server.sms.SmsService
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route

fun Route.registerSlice2Routes(
    idempotency: IdempotencyService,
    productAndInventoryService: ProductAndInventoryService,
    walletService: WalletService,
    posAndInvoiceService: PosAndInvoiceService,
    smsService: SmsService,
) {
    route("/api/v1") {
        authenticate("auth-jwt") {
            // Member Wallet
            route("/members/{id}") {
                get("/wallet-ledger") {
                    val memberId = call.parameters["id"]!!
                    val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 30
                    call.respond(
                        HttpStatusCode.OK,
                        walletService.getWalletLedger(memberId, page, pageSize),
                    )
                }
                post("/wallet-topup") {
                    val staff = call.requireStaff()
                    val memberId = call.parameters["id"]!!
                    idempotency.executeIdempotent<WalletTopUpRequest, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.Created,
                    ) { req ->
                        walletService.topUpWalletInTx(staff.staffId, staff.role, memberId, req)
                    }
                }
                post("/wallet/top-up") {
                    val staff = call.requireStaff()
                    val memberId = call.parameters["id"]!!
                    idempotency.executeIdempotent<WalletTopUpRequest, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.Created,
                    ) { req ->
                        walletService.topUpWalletInTx(staff.staffId, staff.role, memberId, req)
                    }
                }
                post("/debt-settlement") {
                    val staff = call.requireStaff()
                    val memberId = call.parameters["id"]!!
                    idempotency.executeIdempotent<DebtSettlementRequest, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.Created,
                        afterCommit = { res ->
                            smsService.notifyDebtSettlement(
                                memberId = res.member.id,
                                settledAmountToman = -res.debtEntry.signedAmountToman,
                                remainingDebtToman = res.member.debtBalanceToman,
                                staffId = staff.staffId,
                            )
                        },
                    ) { req ->
                        walletService.settleDebtInTx(staff.staffId, memberId, req)
                    }
                }
                get("/debt-ledger") {
                    val memberId = call.parameters["id"]!!
                    val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 30
                    call.respond(
                        HttpStatusCode.OK,
                        walletService.getDebtLedger(memberId, page, pageSize),
                    )
                }
            }

            // Products & WAC Inventory
            route("/products") {
                get {
                    val staff = call.requireStaff()
                    val query = call.request.queryParameters["q"] ?: ""
                    val category = call.request.queryParameters["category"]
                    val lowStockOnly = call.request.queryParameters["lowStockOnly"]?.toBooleanStrictOrNull() ?: false
                    val activeOnly = call.request.queryParameters["activeOnly"]?.toBooleanStrictOrNull() ?: true
                    call.respond(
                        HttpStatusCode.OK,
                        ItemsResponse(
                            productAndInventoryService.listProducts(
                                query = query,
                                category = category,
                                lowStockOnly = lowStockOnly,
                                activeOnly = activeOnly,
                                actorRole = staff.role,
                            )
                        ),
                    )
                }

                requireRoles(StaffRole.OWNER, StaffRole.MANAGER) {
                    post {
                        val staff = call.requireStaff()
                        idempotency.executeIdempotent<CreateProductRequest, _>(
                            call = call,
                            staffId = staff.staffId,
                            successStatus = HttpStatusCode.Created,
                        ) { req ->
                            productAndInventoryService.createProductInTx(staff.staffId, req)
                        }
                    }
                    patch("/{id}") {
                        val staff = call.requireStaff()
                        val productId = call.parameters["id"]!!
                        idempotency.executeIdempotent<UpdateProductRequest, _>(
                            call = call,
                            staffId = staff.staffId,
                            successStatus = HttpStatusCode.OK,
                        ) { req ->
                            productAndInventoryService.updateProductInTx(staff.staffId, productId, req)
                        }
                    }
                    post("/{id}/stock-in") {
                        val staff = call.requireStaff()
                        val productId = call.parameters["id"]!!
                        idempotency.executeIdempotent<StockInRequest, _>(
                            call = call,
                            staffId = staff.staffId,
                            successStatus = HttpStatusCode.OK,
                        ) { req ->
                            productAndInventoryService.stockInInTx(staff.staffId, productId, req)
                        }
                    }
                    post("/{id}/adjust") {
                        val staff = call.requireStaff()
                        val productId = call.parameters["id"]!!
                        idempotency.executeIdempotent<AdjustInventoryRequest, _>(
                            call = call,
                            staffId = staff.staffId,
                            successStatus = HttpStatusCode.OK,
                        ) { req ->
                            productAndInventoryService.adjustInventoryInTx(staff.staffId, productId, req)
                        }
                    }
                    get("/{id}/movements") {
                        val productId = call.parameters["id"]!!
                        val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                        val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 30
                        call.respond(
                            HttpStatusCode.OK,
                            productAndInventoryService.listMovements(productId, page, pageSize),
                        )
                    }
                }
            }

            requireRoles(StaffRole.OWNER, StaffRole.MANAGER) {
                get("/inventory-movements") {
                    val productId = call.request.queryParameters["productId"]
                    val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 30
                    call.respond(
                        HttpStatusCode.OK,
                        productAndInventoryService.listMovements(productId, page, pageSize),
                    )
                }
            }

            // POS Checkout
            route("/pos") {
                post("/checkout") {
                    val staff = call.requireStaff()
                    idempotency.executeIdempotent<PosCheckoutRequest, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.Created,
                    ) { req ->
                        posAndInvoiceService.checkoutInTx(staff.staffId, req)
                    }
                }
            }

            // Invoices & Atomic Void
            route("/invoices") {
                get {
                    val staff = call.requireStaff()
                    val shiftId = call.request.queryParameters["shiftId"]
                    val memberId = call.request.queryParameters["memberId"]
                    val statusParam = call.request.queryParameters["status"]?.trim()?.uppercase()
                    val status = statusParam?.takeIf { it.isNotEmpty() && it != "ALL" }
                        ?.let { runCatching { InvoiceStatus.valueOf(it) }.getOrNull() }
                    val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 25
                    call.respond(
                        HttpStatusCode.OK,
                        posAndInvoiceService.listInvoices(shiftId, memberId, status, staff.role, page, pageSize),
                    )
                }
                get("/{id}") {
                    val staff = call.requireStaff()
                    val invoiceId = call.parameters["id"]!!
                    call.respond(HttpStatusCode.OK, posAndInvoiceService.getInvoiceDetail(invoiceId, staff.role))
                }
                requireRoles(StaffRole.OWNER, StaffRole.MANAGER) {
                    post("/{id}/void") {
                        val staff = call.requireStaff()
                        val invoiceId = call.parameters["id"]!!
                        idempotency.executeIdempotent<VoidInvoiceRequest, _>(
                            call = call,
                            staffId = staff.staffId,
                            successStatus = HttpStatusCode.OK,
                        ) { req ->
                            posAndInvoiceService.voidInvoiceInTx(staff.staffId, invoiceId, req)
                        }
                    }
                }
            }
        }
    }
}
