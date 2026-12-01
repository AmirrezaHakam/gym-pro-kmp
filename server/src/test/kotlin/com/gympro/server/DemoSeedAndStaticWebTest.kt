package com.gympro.server

import com.gympro.domain.dto.AuditVerifyResponse
import com.gympro.domain.dto.AuthResponse
import com.gympro.domain.dto.LoginRequest
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.model.StaffRole
import com.gympro.server.config.ServerConfig
import com.gympro.server.service.AuditService
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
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
import kotlinx.serialization.json.Json
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DemoSeedAndStaticWebTest {

    @Test
    fun `demoSeedEnabled populates realistic gym state, valid audit chain, and static wasm web hosting`() =
        testApplication {
            val tempRoot = Files.createTempDirectory("gym-pro-demo-web-")
            val dbFile = tempRoot.resolve("demo.db").toAbsolutePath()
            val backupDir = tempRoot.resolve("backups").toFile().absolutePath
            val webDir = Files.createDirectories(tempRoot.resolve("web"))

            Files.writeString(
                webDir.resolve("index.html"),
                """<!DOCTYPE html><html lang="fa" dir="rtl"><head><title>GymPro</title></head><body><script src="gympro-web.js"></script></body></html>""",
            )
            Files.writeString(
                webDir.resolve("gympro-web.js"),
                "console.log('gympro-web');".repeat(20),
            )
            // > 1024 bytes so gzip compression engages on .wasm assets
            val wasmBytes = ByteArray(2048) { (it % 13).toByte() }
            Files.write(webDir.resolve("test-bundle.wasm"), wasmBytes)

            var dbHandleRef: com.gympro.server.db.DatabaseHandle? = null
            application {
                dbHandleRef = gymProModule(
                    ServerConfig(
                        env = "development",
                        dbUrl = "jdbc:sqlite:$dbFile",
                        backupDir = backupDir,
                        enableBackupScheduler = false,
                        seedEnabled = true,
                        demoSeedEnabled = true,
                        webDir = webDir.toAbsolutePath().toString(),
                    )
                )
            }

            val jsonClient = createClient {
                install(ContentNegotiation) {
                    json(Json { ignoreUnknownKeys = true })
                }
            }

            // 1. Static root serves index.html with Cache-Control: no-cache
            val indexResp = client.get("/")
            assertEquals(HttpStatusCode.OK, indexResp.status)
            assertTrue(indexResp.bodyAsText().contains("gympro-web.js"))
            assertEquals("no-cache", indexResp.headers[HttpHeaders.CacheControl])

            // 2. gympro-web.js has Cache-Control: no-cache
            val jsResp = client.get("/gympro-web.js")
            assertEquals(HttpStatusCode.OK, jsResp.status)
            assertEquals("no-cache", jsResp.headers[HttpHeaders.CacheControl])

            // 3. .wasm asset is served with application/wasm and immutable cache header
            val wasmResp = client.get("/test-bundle.wasm") {
                header(HttpHeaders.AcceptEncoding, "gzip")
            }
            assertEquals(HttpStatusCode.OK, wasmResp.status)
            assertEquals("application/wasm", wasmResp.contentType()?.withoutParameters()?.toString())
            assertEquals("public, max-age=31536000, immutable", wasmResp.headers[HttpHeaders.CacheControl])

            // 4. SPA fallback serves index.html for unknown client routes, but NOT missing assets or /api/
            val spaResp = client.get("/dashboard/live")
            assertEquals(HttpStatusCode.OK, spaResp.status)
            assertTrue(spaResp.bodyAsText().contains("gympro-web.js"))
            assertEquals("no-cache", spaResp.headers[HttpHeaders.CacheControl])

            val missingAssetResp = client.get("/missing.wasm")
            assertEquals(HttpStatusCode.NotFound, missingAssetResp.status)

            // 5. /health takes precedence over static hosting
            val healthResp = client.get("/health")
            assertEquals(HttpStatusCode.OK, healthResp.status)
            assertEquals("""{"status":"ok","db":"ok"}""", healthResp.bodyAsText())

            // 6. Demo staff accounts work (owner, manager, reception)
            val ownerLogin = jsonClient.post("/api/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(LoginRequest("owner", "Owner@1234", "dev-1", "Test"))
            }.body<AuthResponse>()
            assertEquals(StaffRole.OWNER, ownerLogin.staff.role)

            val managerLogin = jsonClient.post("/api/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(LoginRequest("manager", "Manager@1234", "dev-2", "Test"))
            }.body<AuthResponse>()
            assertEquals(StaffRole.MANAGER, managerLogin.staff.role)

            val receptionLogin = jsonClient.post("/api/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(LoginRequest("reception", "Recep@1234", "dev-3", "Test"))
            }.body<AuthResponse>()
            assertEquals(StaffRole.RECEPTIONIST, receptionLogin.staff.role)

            // 7. Audit log chain verification passes cleanly out of the box
            val dbHandle = requireNotNull(dbHandleRef)
            val chainResult = AuditService.verifyChain(dbHandle.database)
            assertTrue(chainResult.valid, "Expected valid audit chain, got: ${chainResult.message}")
            assertTrue(chainResult.totalRecords >= 8L)

            val verifyApiResp = jsonClient.post("/api/v1/audit-logs/verify") {
                header(HttpHeaders.Authorization, "Bearer ${ownerLogin.accessToken}")
            }.body<AuditVerifyResponse>()
            assertTrue(verifyApiResp.valid)

            // 8. Owner Dashboard summary reflects active check-ins, open shift, cash math, low stock, expiring subs
            val dashboard = jsonClient.get("/api/v1/dashboard/summary") {
                header(HttpHeaders.Authorization, "Bearer ${ownerLogin.accessToken}")
            }.body<OwnerDashboardDto>()

            assertNotNull(dashboard.activeShift)
            assertEquals("شیفت عصر", dashboard.activeShift?.shift?.title)
            assertEquals(2, dashboard.snapshot.activeCheckInsCount)
            assertEquals(2, dashboard.snapshot.occupiedLockersCount)
            assertEquals(980_000L, dashboard.snapshot.liveShiftCashToman)
            assertEquals(150_000L, dashboard.todayExpensesToman)
            assertTrue(dashboard.lowStockProducts.any { it.sku == "BAR-PROT-01" && it.stockQty == 3 })
            assertEquals(2, dashboard.expiringSubscriptions.size)
        }
}
