package com.gympro.server

import com.gympro.domain.dto.ApiErrorDetail
import com.gympro.domain.dto.ApiErrorResponse
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.DatabaseFactory
import com.gympro.server.db.DatabaseHandle
import com.gympro.server.plugins.AppException
import com.gympro.server.routes.registerSlice1Routes
import com.gympro.server.routes.registerSlice2Routes
import com.gympro.server.security.JwtService
import com.gympro.server.security.PinRateLimiter
import com.gympro.server.service.AuthService
import com.gympro.server.service.CheckInAndLockerService
import com.gympro.server.service.IdempotencyService
import com.gympro.server.service.MemberAndPlanService
import com.gympro.server.service.PosAndInvoiceService
import com.gympro.server.service.ProductAndInventoryService
import com.gympro.server.service.SeedService
import com.gympro.server.service.ShiftService
import com.gympro.server.service.SubscriptionService
import com.gympro.server.service.WalletService
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import org.slf4j.event.Level

fun main() {
    val config = ServerConfig()
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
        gymProModule(config)
    }.start(wait = true)
}

fun Application.gymProModule(config: ServerConfig = ServerConfig()): DatabaseHandle {
    val jsonSerializer = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    val dbHandle = DatabaseFactory.init(config.dbUrl)
    SeedService.seedIfEmpty(dbHandle.database, config)

    monitor.subscribe(ApplicationStopped) {
        dbHandle.close()
    }

    val jwtService = JwtService(config)
    val rateLimiter = PinRateLimiter()
    val idempotencyService = IdempotencyService(dbHandle.database, jsonSerializer)
    val authService = AuthService(dbHandle.database, config, jwtService, rateLimiter)
    val shiftService = ShiftService(dbHandle.database)
    val memberAndPlanService = MemberAndPlanService(dbHandle.database)
    val subscriptionService = SubscriptionService()
    val checkInAndLockerService = CheckInAndLockerService(dbHandle.database)
    val productAndInventoryService = ProductAndInventoryService(dbHandle.database)
    val walletService = WalletService(dbHandle.database)
    val posAndInvoiceService = PosAndInvoiceService(dbHandle.database)

    install(ContentNegotiation) {
        json(jsonSerializer)
    }

    install(CallLogging) {
        level = Level.INFO
    }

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
        anyHost()
    }

    install(StatusPages) {
        exception<AppException> { call, cause ->
            call.respond(cause.status, cause.toResponse())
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

    routing {
        registerSlice1Routes(
            idempotency = idempotencyService,
            authService = authService,
            shiftService = shiftService,
            memberAndPlanService = memberAndPlanService,
            subscriptionService = subscriptionService,
            checkInAndLockerService = checkInAndLockerService,
        )
        registerSlice2Routes(
            idempotency = idempotencyService,
            productAndInventoryService = productAndInventoryService,
            walletService = walletService,
            posAndInvoiceService = posAndInvoiceService,
        )
    }

    return dbHandle
}
