package com.gympro.data.remote

import com.gympro.data.storage.AppConfigStore
import com.gympro.data.storage.TokenStore
import com.gympro.domain.dto.LiveEventDto
import com.gympro.domain.dto.LiveMetricsSnapshotDto
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.http.encodeURLParameter
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

enum class SocketConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
}

class LiveMetricsSocketClient(
    private val httpClient: HttpClient,
    private val appConfigStore: AppConfigStore,
    private val tokenStore: TokenStore,
    private val json: Json,
) {
    private val _connectionState = MutableStateFlow(SocketConnectionState.DISCONNECTED)
    val connectionState: StateFlow<SocketConnectionState> = _connectionState.asStateFlow()

    fun observeLiveEvents(): Flow<LiveEventDto> = flow {
        var backoffMs = 1_000L
        while (currentCoroutineContext().isActive) {
            val session = tokenStore.loadSession()
            if (session == null || session.accessToken.isBlank()) {
                _connectionState.value = SocketConnectionState.DISCONNECTED
                delay(2_000L)
                continue
            }

            _connectionState.value = if (backoffMs == 1_000L) {
                SocketConnectionState.CONNECTING
            } else {
                SocketConnectionState.RECONNECTING
            }

            val wsUrl = buildLiveWebSocketUrl(
                serverBaseUrl = appConfigStore.getServerBaseUrl(),
                accessToken = session.accessToken,
            )
            try {
                httpClient.webSocket(urlString = wsUrl) {
                    _connectionState.value = SocketConnectionState.CONNECTED
                    backoffMs = 1_000L
                    for (frame in incoming) {
                        if (frame is Frame.Text) {
                            val event = parseEvent(frame.readText())
                            if (event != null) {
                                emit(event)
                            }
                        }
                    }
                }
                _connectionState.value = SocketConnectionState.RECONNECTING
            } catch (ce: CancellationException) {
                _connectionState.value = SocketConnectionState.DISCONNECTED
                throw ce
            } catch (_: Exception) {
                _connectionState.value = SocketConnectionState.RECONNECTING
            }

            delay(backoffMs)
            backoffMs = (backoffMs * 2L).coerceAtMost(30_000L)
        }
        _connectionState.value = SocketConnectionState.DISCONNECTED
    }

    internal fun parseEvent(rawText: String): LiveEventDto? =
        runCatching { json.decodeFromString<LiveEventDto>(rawText) }.getOrNull()

    fun decodeSnapshot(payloadJson: String): LiveMetricsSnapshotDto? =
        runCatching { json.decodeFromString<LiveMetricsSnapshotDto>(payloadJson) }.getOrNull()

    fun extractAlertMessage(payloadJson: String): String? =
        runCatching {
            val obj = json.decodeFromString<JsonObject>(payloadJson)
            (obj["messageFa"] ?: obj["message"])?.jsonPrimitive?.content
        }.getOrNull()

    companion object {
        fun buildLiveWebSocketUrl(serverBaseUrl: String, accessToken: String? = null): String {
            val trimmed = serverBaseUrl.trim().trimEnd('/')
            val wsBase = when {
                trimmed.startsWith("https://", ignoreCase = true) -> "wss://${trimmed.substring(8)}"
                trimmed.startsWith("http://", ignoreCase = true) -> "ws://${trimmed.substring(7)}"
                trimmed.startsWith("wss://", ignoreCase = true) ||
                    trimmed.startsWith("ws://", ignoreCase = true) -> trimmed
                else -> "ws://$trimmed"
            }
            val tokenQuery = accessToken?.takeIf { it.isNotBlank() }?.let {
                "?token=${it.encodeURLParameter()}"
            } ?: ""
            return "$wsBase/ws/v1/live$tokenQuery"
        }
    }
}
