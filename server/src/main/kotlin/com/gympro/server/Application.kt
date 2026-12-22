package com.gympro.server

import com.gympro.domain.dto.ApiErrorDetail
import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.DatabaseFactory
import com.gympro.server.db.DatabaseHandle
import com.gympro.server.db.sqliteFilePath
import com.gympro.server.db.tryLockDatabase
import com.gympro.server.db.StaffUsersTable
import com.gympro.server.plugins.AppException
import com.gympro.server.routes.registerPhase2Routes
import com.gympro.server.routes.registerSlice1Routes
import com.gympro.server.routes.registerSlice2Routes
import com.gympro.server.routes.registerSlice3Routes
import com.gympro.server.security.JwtService
import com.gympro.server.security.PinRateLimiter
import com.gympro.server.service.AccessScanService
import com.gympro.server.service.AuthService
import com.gympro.server.service.BackupService
import com.gympro.server.service.BiometricService
import com.gympro.server.service.CheckInAndLockerService
import com.gympro.server.service.DashboardService
import com.gympro.server.service.ExpenseService
import com.gympro.server.service.FinancialReportService
import com.gympro.server.service.IdempotencyService
import com.gympro.server.service.MemberAndPlanService
import com.gympro.server.service.MemberPhotoService
import com.gympro.server.service.PosAndInvoiceService
import com.gympro.server.service.ProductAndInventoryService
import com.gympro.server.service.SeedService
import com.gympro.server.service.ShiftService
import com.gympro.server.service.SubscriptionService
import com.gympro.server.service.SystemHealthService
import com.gympro.server.service.WalletService
import com.gympro.server.sms.SmsProvider
import com.gympro.server.sms.SmsProviderFactory
import com.gympro.server.sms.SmsService
import com.gympro.server.ws.LiveMetricsBroadcaster
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.auth.HttpAuthHeader
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStarted
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.AuthenticationChecked
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.auth.parseAuthorizationHeader
import io.ktor.server.auth.principal
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticFiles
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.slf4j.event.Level
import java.io.File
import java.net.URI
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

private val SecurityHeadersPlugin = createApplicationPlugin(name = "SecurityHeadersPlugin") {
    onCall { call ->
        call.response.header("X-Content-Type-Options", "nosniff")
        call.response.header("X-Frame-Options", "DENY")
        call.response.header("Referrer-Policy", "no-referrer")
        call.response.header(
            "Content-Security-Policy",
            "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; font-src 'self' data:; connect-src 'self' ws: wss:; object-src 'none'; frame-ancestors 'none';",
        )
    }
}

fun main(args: Array<String>) {
    if (args.firstOrNull() == "restore") {
        exitProcess(BackupRestoreCli.run(args.drop(1)))
    }

    val config = ServerConfig()
    val dbLock = sqliteFilePath(config.dbUrl)?.let {
        checkNotNull(tryLockDatabase(it)) { "The GymPro database is in use by another server or offline restore." }
    }
    dbLock.use {
        embeddedServer(Netty, port = config.port, host = config.host) {
            gymProModule(config)
        }.start(wait = true)
    }
}

fun Application.gymProModule(
    config: ServerConfig = ServerConfig(),
    smsProviderOverride: SmsProvider? = null,
): DatabaseHandle {
    config.validateForStartup()

    val jsonSerializer = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    val dbHandle = DatabaseFactory.init(config.dbUrl)
    SeedService.seedIfEmpty(dbHandle.database, config)

    val jwtService = JwtService(config)
    val rateLimiter = PinRateLimiter()
    val broadcaster = LiveMetricsBroadcaster(jsonSerializer)
    val idempotencyService = IdempotencyService(dbHandle.database, jsonSerializer)
    idempotencyService.markInterruptedReservations()
    val authService = AuthService(dbHandle.database, config, jwtService, rateLimiter)
    val shiftService = ShiftService(dbHandle.database, broadcaster)
    val memberAndPlanService = MemberAndPlanService(dbHandle.database)
    val subscriptionService = SubscriptionService(broadcaster)
    val checkInAndLockerService = CheckInAndLockerService(dbHandle.database, broadcaster)
    val accessScanService = AccessScanService(dbHandle.database, config, broadcaster)
    val biometricService = BiometricService(dbHandle.database, config)
    val productAndInventoryService = ProductAndInventoryService(dbHandle.database)
    val walletService = WalletService(dbHandle.database, broadcaster)
    val posAndInvoiceService = PosAndInvoiceService(dbHandle.database, broadcaster)
    val expenseService = ExpenseService(dbHandle.database, broadcaster)
    val dashboardService = DashboardService(dbHandle.database, shiftService)
    val financialReportService = FinancialReportService(dbHandle.database)
    val memberPhotoService = MemberPhotoService(dbHandle.database, config)
    val smsService = SmsService(
        database = dbHandle.database,
        config = config,
        provider = smsProviderOverride ?: SmsProviderFactory.fromConfig(config),
    )
    val backupService = BackupService(
        dbHandle = dbHandle,
        backupDirPath = config.backupDir,
        encryptionKey = config.backupEncryptionKey,
        backupRetentionDays = config.backupRetentionDays,
        offsiteDirPath = config.backupOffsiteDir,
        allowPlaintextBackup = config.permitsPlaintextBackup(),
    )
    val systemHealthService = SystemHealthService(
        config = config,
        dbHandle = dbHandle,
        backupService = backupService,
        broadcaster = broadcaster,
    )

    val backupScope = if (config.enableBackupScheduler) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scope ->
            monitor.subscribe(ApplicationStarted) {
                backupService.scheduleIn(scope, config.backupIntervalHours.hours)
            }
        }
    } else {
        null
    }

    monitor.subscribe(ApplicationStopping) {
        backupScope?.cancel()
    }
    monitor.subscribe(ApplicationStopped) {
        backupScope?.cancel()
        dbHandle.close()
    }

    install(Compression) {
        gzip()
    }

    install(ContentNegotiation) {
        json(jsonSerializer)
    }

    install(WebSockets) {
        pingPeriod = 15.seconds
        timeout = 30.seconds
        maxFrameSize = Long.MAX_VALUE
        masking = false
    }

    install(CallLogging) {
        level = Level.INFO
        format { call ->
            val status = call.response.status()
            val method = call.request.httpMethod.value
            val path = call.request.path()
            "${status ?: "?"}: $method - $path"
        }
    }

    install(SecurityHeadersPlugin)

    install(CORS) {
        allowMethod(HttpMethod.Options)
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Patch)
        allowMethod(HttpMethod.Delete)
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
        allowHeader("Idempotency-Key")
        if (config.corsAllowedOrigins.isNotEmpty()) {
            config.corsAllowedOrigins.forEach { rawOrigin ->
                if (rawOrigin.contains("://")) {
                    val uri = URI(rawOrigin)
                    val hostWithPort = if (uri.port != -1) "${uri.host}:${uri.port}" else uri.host
                    if (!hostWithPort.isNullOrBlank() && !uri.scheme.isNullOrBlank()) {
                        allowHost(hostWithPort, schemes = listOf(uri.scheme))
                    }
                } else {
                    val schemes = if (config.isProduction()) listOf("https") else listOf("http", "https")
                    allowHost(rawOrigin, schemes = schemes)
                }
            }
        } else if (!config.isProduction() && config.webDir == null) {
            allowOrigins { origin ->
                val parsed = runCatching { URI(origin) }.getOrNull()
                val schemeOk = parsed?.scheme == "http" || parsed?.scheme == "https"
                val host = parsed?.host
                schemeOk && (host == "localhost" || host == "127.0.0.1")
            }
        }
    }

    install(StatusPages) {
        exception<AppException> { call, cause ->
            cause.details["retryAfterSeconds"]?.let { retryAfter ->
                call.response.header(HttpHeaders.RetryAfter, retryAfter)
            }
            call.respond(cause.status, cause.toResponse())
        }
        exception<BadRequestException> { call, _ ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiErrorResponse(
                    ApiErrorDetail(
                        code = "VALIDATION_ERROR",
                        messageFa = "ساختار یا مقادیر درخواست نامعتبر است.",
                    )
                ),
            )
        }
        exception<ContentTransformationException> { call, _ ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiErrorResponse(
                    ApiErrorDetail(
                        code = "VALIDATION_ERROR",
                        messageFa = "ساختار بدنه درخواست نامعتبر است.",
                    )
                ),
            )
        }
        exception<SerializationException> { call, _ ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiErrorResponse(
                    ApiErrorDetail(
                        code = "VALIDATION_ERROR",
                        messageFa = "قالب JSON درخواست نامعتبر است.",
                    )
                ),
            )
        }
        exception<IllegalArgumentException> { call, cause ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiErrorResponse(
                    ApiErrorDetail(
                        code = "VALIDATION_ERROR",
                        messageFa = cause.message ?: "اطلاعات ارسالی معتبر نیست.",
                    )
                ),
            )
        }
        exception<Throwable> { call, cause ->
            call.application.environment.log.error("Unhandled server error", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiErrorResponse(
                    ApiErrorDetail(
                        code = "INTERNAL_ERROR",
                        messageFa = "خطای داخلی سرور رخ داد.",
                    )
                ),
            )
        }
    }

    install(Authentication) {
        jwt("auth-jwt") {
            verifier(jwtService.verifier)
            authHeader { call ->
                call.request.parseAuthorizationHeader()
                    ?: call.request.queryParameters["token"]?.takeIf { it.isNotBlank() }?.let {
                        HttpAuthHeader.Single("Bearer", it)
                    }
            }
            validate { credential ->
                if (credential.payload.subject != null) JWTPrincipal(credential.payload) else null
            }
            challenge { _, _ ->
                call.respond(
                    HttpStatusCode.Unauthorized,
                    ApiErrorResponse(
                        ApiErrorDetail(
                            code = "UNAUTHORIZED",
                            messageFa = "احراز هویت الزامی است یا توکن منقضی شده است.",
                        )
                    ),
                )
            }
        }
    }

    val passwordChangeEnforcementPlugin = createRouteScopedPlugin(name = "PasswordChangeEnforcementPlugin") {
        on(AuthenticationChecked) { call ->
            val principal = call.principal<JWTPrincipal>() ?: return@on
            val staffId = principal.subject ?: return@on
            val method = call.request.httpMethod
            val path = call.request.path()

            val isAllowed =
                (method == HttpMethod.Post && path == "/api/v1/auth/change-password") ||
                    (method == HttpMethod.Post && path == "/api/v1/auth/logout") ||
                    (method == HttpMethod.Post && path == "/api/v1/auth/refresh") ||
                    (method == HttpMethod.Get && path == "/api/v1/system/info") ||
                    (method == HttpMethod.Get && path == "/health")

            if (isAllowed) return@on

            val mustChange = transaction(dbHandle.database) {
                StaffUsersTable.selectAll()
                    .where { StaffUsersTable.id eq staffId }
                    .limit(1)
                    .firstOrNull()
                    ?.get(StaffUsersTable.mustChangePassword) == 1
            }
            if (mustChange) {
                throw AppException(
                    status = HttpStatusCode.Forbidden,
                    code = "PASSWORD_CHANGE_REQUIRED",
                    messageFa = "پیش از ادامه باید رمز عبور خود را تغییر دهید.",
                )
            }
        }
    }

    routing {
        install(passwordChangeEnforcementPlugin)
        registerSlice1Routes(
            config = config,
            dbHandle = dbHandle,
            json = jsonSerializer,
            idempotency = idempotencyService,
            authService = authService,
            shiftService = shiftService,
            memberAndPlanService = memberAndPlanService,
            subscriptionService = subscriptionService,
            checkInAndLockerService = checkInAndLockerService,
            memberPhotoService = memberPhotoService,
            smsService = smsService,
        )
        registerSlice2Routes(
            idempotency = idempotencyService,
            productAndInventoryService = productAndInventoryService,
            walletService = walletService,
            posAndInvoiceService = posAndInvoiceService,
            smsService = smsService,
        )
        registerSlice3Routes(
            database = dbHandle.database,
            json = jsonSerializer,
            idempotency = idempotencyService,
            shiftService = shiftService,
            expenseService = expenseService,
            dashboardService = dashboardService,
            financialReportService = financialReportService,
            backupService = backupService,
            systemHealthService = systemHealthService,
            broadcaster = broadcaster,
            smsService = smsService,
        )
        registerPhase2Routes(
            json = jsonSerializer,
            checkInAndLockerService = checkInAndLockerService,
            accessScanService = accessScanService,
            biometricService = biometricService,
        )

        val webDir = config.webDir?.let(::File)
        val indexFile = webDir?.let { File(it, "index.html") }
        if (webDir != null && indexFile != null && indexFile.isFile) {
            staticFiles("/", webDir) {
                filter { call ->
                    val path = call.request.path()
                    path == "/health" ||
                        path == "/api" ||
                        path.startsWith("/api/") ||
                        path == "/ws" ||
                        path.startsWith("/ws/")
                }
                contentType { file ->
                    if (file.extension.equals("wasm", ignoreCase = true)) {
                        ContentType("application", "wasm")
                    } else {
                        null
                    }
                }
                modify { file, call ->
                    when (file.name.lowercase()) {
                        "index.html", "gympro-web.js" -> {
                            call.response.header(HttpHeaders.CacheControl, "no-cache")
                        }
                        else -> if (
                            file.extension.equals("wasm", ignoreCase = true) ||
                            file.extension.equals("js", ignoreCase = true)
                        ) {
                            call.response.header(HttpHeaders.CacheControl, "public, max-age=31536000, immutable")
                        }
                    }
                }
                fallback { requestedPath, call ->
                    val lastSegment = requestedPath.substringAfterLast('/')
                    if (lastSegment.contains('.')) {
                        call.respond(HttpStatusCode.NotFound)
                    } else {
                        call.response.header(HttpHeaders.CacheControl, "no-cache")
                        call.respondFile(indexFile)
                    }
                }
            }
        }
    }

    return dbHandle
}
