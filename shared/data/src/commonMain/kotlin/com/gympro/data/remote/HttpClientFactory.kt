package com.gympro.data.remote

import com.gympro.data.storage.AppConfigStore
import com.gympro.data.storage.IdempotencyKeyGenerator
import com.gympro.data.storage.TokenStore
import com.gympro.domain.dto.RefreshResponse
import com.gympro.domain.dto.RefreshTokenRequest
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.auth.authProvider
import io.ktor.client.plugins.auth.providers.BearerAuthProvider
import io.ktor.client.plugins.auth.providers.BearerTokens
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.logging.SIMPLE
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodedPath
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

val IdempotencyHeaderPlugin = createClientPlugin("IdempotencyHeaderPlugin") {
    onRequest { request, _ ->
        val method = request.method
        val isMutating = method == HttpMethod.Post ||
            method == HttpMethod.Put ||
            method == HttpMethod.Patch ||
            method == HttpMethod.Delete
        val path = request.url.encodedPath
        val isAuthRoute = path.endsWith("/auth/login") ||
            path.endsWith("/auth/refresh") ||
            path.endsWith("/auth/pin-switch")
        if (isMutating && !isAuthRoute && !request.headers.contains("Idempotency-Key")) {
            request.headers.append("Idempotency-Key", IdempotencyKeyGenerator.newUuidV4())
        }
    }
}

object HttpClientFactory {
    fun createJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun create(
        engine: HttpClientEngine,
        tokenStore: TokenStore,
        appConfigStore: AppConfigStore,
        json: Json = createJson(),
        onSessionInvalidated: () -> Unit = {},
        enableLogging: Boolean = false,
    ): HttpClient {
        return HttpClient(engine) {
            expectSuccess = false

            install(ContentNegotiation) {
                json(json)
            }

            install(WebSockets)

            if (enableLogging) {
                install(Logging) {
                    logger = Logger.SIMPLE
                    level = LogLevel.INFO
                }
            }

            install(IdempotencyHeaderPlugin)

            install(Auth) {
                bearer {
                    loadTokens {
                        val session = tokenStore.loadSession() ?: return@loadTokens null
                        BearerTokens(
                            accessToken = session.accessToken,
                            refreshToken = session.refreshToken,
                        )
                    }
                    refreshTokens {
                        val current = tokenStore.loadSession()
                        if (current == null) {
                            client.clearCachedBearerTokens()
                            onSessionInvalidated()
                            return@refreshTokens null
                        }
                        val refreshToUse = oldTokens?.refreshToken ?: current.refreshToken
                        val baseUrl = appConfigStore.getServerBaseUrl().trimEnd('/')
                        val refreshResponse = try {
                            client.post("$baseUrl/api/v1/auth/refresh") {
                                markAsRefreshTokenRequest()
                                contentType(ContentType.Application.Json)
                                setBody(
                                    RefreshTokenRequest(
                                        refreshToken = refreshToUse,
                                        deviceId = appConfigStore.getOrCreateDeviceId(),
                                    )
                                )
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            null
                        }

                        val refreshed = if (refreshResponse != null && refreshResponse.status.isSuccess()) {
                            try {
                                refreshResponse.body<RefreshResponse>()
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Exception) {
                                null
                            }
                        } else {
                            null
                        }

                        if (refreshed != null) {
                            tokenStore.updateTokens(
                                accessToken = refreshed.accessToken,
                                refreshToken = refreshed.refreshToken,
                                expiresAtMs = refreshed.expiresAtMs,
                            )
                            BearerTokens(
                                accessToken = refreshed.accessToken,
                                refreshToken = refreshed.refreshToken,
                            )
                        } else {
                            tokenStore.clearSession()
                            client.clearCachedBearerTokens()
                            onSessionInvalidated()
                            null
                        }
                    }
                    sendWithoutRequest { request ->
                        val path = request.url.encodedPath
                        val isPublic = path.endsWith("/auth/login") ||
                            path.endsWith("/auth/refresh") ||
                            path.endsWith("/system/info") ||
                            path.endsWith("/health")
                        !isPublic
                    }
                }
            }
        }
    }
}

fun HttpClient.clearCachedBearerTokens() {
    authProvider<BearerAuthProvider>()?.clearToken()
}
