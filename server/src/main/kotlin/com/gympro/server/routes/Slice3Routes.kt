package com.gympro.server.routes

import com.gympro.domain.dto.BackupResponse
import com.gympro.domain.dto.CloseShiftRequest
import com.gympro.domain.dto.CreateExpenseRequest
import com.gympro.domain.dto.ItemsResponse
import com.gympro.domain.dto.LiveEventDto
import com.gympro.domain.dto.SendReminderRequest
import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.SmsLog
import com.gympro.domain.model.SmsSendStatus
import com.gympro.domain.model.StaffRole
import com.gympro.server.plugins.requireRoles
import com.gympro.server.plugins.requireStaff
import com.gympro.server.service.AuditService
import com.gympro.server.service.BackupService
import com.gympro.server.service.DashboardService
import com.gympro.server.service.ExpenseService
import com.gympro.server.service.FinancialReportService
import com.gympro.server.service.IdempotencyService
import com.gympro.server.service.ShiftService
import com.gympro.server.service.SystemHealthService
import com.gympro.server.sms.SmsService
import com.gympro.server.ws.LiveMetricsBroadcaster
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.auth.authenticate
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.jdbc.Database
import java.util.UUID

fun Route.registerSlice3Routes(
    database: Database,
    json: Json,
    idempotency: IdempotencyService,
    shiftService: ShiftService,
    expenseService: ExpenseService,
    dashboardService: DashboardService,
    financialReportService: FinancialReportService,
    backupService: BackupService,
    systemHealthService: SystemHealthService,
    broadcaster: LiveMetricsBroadcaster,
    smsService: SmsService,
) {
    authenticate("auth-jwt") {
        // Real-time WebSocket hub for Owner Dashboard & Reception sync
        webSocket("/ws/v1/live") {
            call.requireStaff()
            broadcaster.onClientConnected()
            val forwardJob = try {
                val initialSnapshot = dashboardService.getSnapshot()
                val initialEvent = LiveEventDto(
                    eventId = "evt_${UUID.randomUUID()}",
                    type = "LIVE_METRICS_SNAPSHOT",
                    timestampMs = System.currentTimeMillis(),
                    payloadJson = json.encodeToString(initialSnapshot),
                )
                send(Frame.Text(json.encodeToString(initialEvent)))

                val job = launch {
                    broadcaster.events.collect { evt ->
                        send(Frame.Text(json.encodeToString(evt)))
                    }
                }
                for (frame in incoming) {
                    if (frame is Frame.Close) break
                }
                job
            } finally {
                broadcaster.onClientDisconnected()
            }
            forwardJob.cancel()
        }
    }

    route("/api/v1") {
        authenticate("auth-jwt") {
            // Shift Closing & History (OWNER & MANAGER only)
            route("/shifts") {
                requireRoles(StaffRole.OWNER, StaffRole.MANAGER) {
                    post("/{id}/close") {
                        val staff = call.requireStaff()
                        val shiftId = call.parameters["id"]!!
                        idempotency.executeIdempotent<CloseShiftRequest, _>(
                            call = call,
                            staffId = staff.staffId,
                            successStatus = HttpStatusCode.OK,
                        ) { req ->
                            shiftService.closeShiftInTx(staff.staffId, shiftId, req)
                        }
                    }
                    get {
                        val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                        val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 20
                        call.respond(HttpStatusCode.OK, shiftService.listShifts(page, pageSize))
                    }
                }
            }

            // Operating Expenses
            route("/expenses") {
                get {
                    val staff = call.requireStaff()
                    val shiftId = call.request.queryParameters["shiftId"]
                    val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 50
                    call.respond(
                        HttpStatusCode.OK,
                        expenseService.listExpenses(shiftId, staff.role, page, pageSize),
                    )
                }
                post {
                    val staff = call.requireStaff()
                    idempotency.executeIdempotent<CreateExpenseRequest, _>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.Created,
                    ) { req ->
                        expenseService.createExpenseInTx(staff.staffId, staff.role, req)
                    }
                }
            }

            // Expiring subscriptions list
            get("/subscriptions/expiring") {
                val withinDays = call.request.queryParameters["withinDays"]?.toIntOrNull() ?: 7
                call.respond(HttpStatusCode.OK, ItemsResponse(dashboardService.listExpiringSubscriptions(withinDays)))
            }

            // Churn Radar & SMS Reminders (OWNER, MANAGER, RECEPTIONIST)
            requireRoles(StaffRole.OWNER, StaffRole.MANAGER, StaffRole.RECEPTIONIST) {
                get("/retention/at-risk") {
                    call.respond(HttpStatusCode.OK, ItemsResponse(dashboardService.listAtRiskMembers()))
                }
                post("/sms/send-reminder") {
                    val staff = call.requireStaff()
                    idempotency.executeIdempotentOutsideTx<SendReminderRequest, SmsLog>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.Created,
                        outcomeIsUncertain = { it.status == SmsSendStatus.FAILED },
                    ) { req ->
                        smsService.sendReminder(staff.staffId, req)
                    }
                }
            }

            // Owner & Manager Live Dashboard
            requireRoles(StaffRole.OWNER, StaffRole.MANAGER) {
                route("/dashboard") {
                    get("/summary") {
                        val fromMs = call.request.queryParameters["fromMs"]?.toLongOrNull()
                        val toMs = call.request.queryParameters["toMs"]?.toLongOrNull()
                        call.respond(HttpStatusCode.OK, dashboardService.getOwnerDashboard(fromMs, toMs))
                    }
                    get("/live") {
                        val fromMs = call.request.queryParameters["fromMs"]?.toLongOrNull()
                        val toMs = call.request.queryParameters["toMs"]?.toLongOrNull()
                        call.respond(HttpStatusCode.OK, dashboardService.getOwnerDashboard(fromMs, toMs))
                    }
                }

                // Audit Logs
                route("/audit-logs") {
                    get {
                        val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                        val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 30
                        val actionType = call.request.queryParameters["actionType"]
                        val entityType = call.request.queryParameters["entityType"]
                        val staffId = call.request.queryParameters["staffId"]
                        val severity = call.request.queryParameters["severity"]
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { runCatching { AuditSeverity.valueOf(it.uppercase()) }.getOrNull() }
                        call.respond(
                            HttpStatusCode.OK,
                            AuditService.listAuditLogs(
                                database = database,
                                page = page,
                                pageSize = pageSize,
                                actionType = actionType,
                                severity = severity,
                                entityType = entityType,
                                staffId = staffId,
                            ),
                        )
                    }
                    post("/verify") {
                        call.respond(HttpStatusCode.OK, AuditService.verifyChain(database))
                    }
                    get("/verify") {
                        call.respond(HttpStatusCode.OK, AuditService.verifyChain(database))
                    }
                }
            }

            // Owner & Manager Admin Health
            requireRoles(StaffRole.OWNER, StaffRole.MANAGER) {
                get("/admin/health") {
                    call.respond(HttpStatusCode.OK, systemHealthService.getHealth())
                }

                // Financial Summary & Excel-compatible CSV Exports (v1.2.0)
                route("/reports") {
                    get("/financial-summary") {
                        val fromMs = call.request.queryParameters["fromMs"]?.toLongOrNull()
                        val toMs = call.request.queryParameters["toMs"]?.toLongOrNull()
                        call.respond(HttpStatusCode.OK, financialReportService.getFinancialSummary(fromMs, toMs))
                    }
                    get("/export/financial.csv") {
                        val fromMs = call.request.queryParameters["fromMs"]?.toLongOrNull()
                        val toMs = call.request.queryParameters["toMs"]?.toLongOrNull()
                        val csv = financialReportService.exportFinancialCsv(fromMs, toMs)
                        call.response.header(
                            HttpHeaders.ContentDisposition,
                            "attachment; filename=\"gympro-financial-summary.csv\"",
                        )
                        call.respondText(
                            text = csv,
                            contentType = ContentType.Text.CSV.withCharset(Charsets.UTF_8),
                            status = HttpStatusCode.OK,
                        )
                    }
                    get("/export/invoices.csv") {
                        val fromMs = call.request.queryParameters["fromMs"]?.toLongOrNull()
                        val toMs = call.request.queryParameters["toMs"]?.toLongOrNull()
                        val csv = financialReportService.exportInvoicesCsv(fromMs, toMs)
                        call.response.header(
                            HttpHeaders.ContentDisposition,
                            "attachment; filename=\"gympro-invoices.csv\"",
                        )
                        call.respondText(
                            text = csv,
                            contentType = ContentType.Text.CSV.withCharset(Charsets.UTF_8),
                            status = HttpStatusCode.OK,
                        )
                    }
                }

                // SMS Gateway Logs & Spend Summary (OWNER & MANAGER)
                get("/sms/logs") {
                    val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
                    val pageSize = call.request.queryParameters["pageSize"]?.toIntOrNull() ?: 30
                    call.respond(HttpStatusCode.OK, smsService.listLogs(page, pageSize))
                }
            }

            requireRoles(StaffRole.OWNER, StaffRole.MANAGER) {
                post("/admin/backup/verify-latest") {
                    val staff = call.requireStaff()
                    val verification = withContext(Dispatchers.IO) {
                        backupService.verifyLatestBackup(staff.staffId)
                    }
                    call.respond(HttpStatusCode.OK, verification)
                }
            }

            // Owner-only Online Backup & Diagnostics Logs
            requireRoles(StaffRole.OWNER) {
                post("/admin/backup") {
                    val staff = call.requireStaff()
                    idempotency.executeIdempotentOutsideTx<Unit, BackupResponse>(
                        call = call,
                        staffId = staff.staffId,
                        successStatus = HttpStatusCode.Created,
                    ) {
                        backupService.createOnlineBackup(staff.staffId)
                    }
                }
                get("/admin/logs/recent") {
                    val lines = (call.request.queryParameters["lines"]?.toIntOrNull() ?: 100).coerceIn(1, 500)
                    val logTail = systemHealthService.readRecentLogs(lines)
                    call.respondText(
                        text = logTail,
                        contentType = ContentType.Text.Plain.withCharset(Charsets.UTF_8),
                        status = HttpStatusCode.OK,
                    )
                }
            }
        }
    }
}
