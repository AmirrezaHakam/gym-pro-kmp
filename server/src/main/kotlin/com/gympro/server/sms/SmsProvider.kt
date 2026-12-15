package com.gympro.server.sms

import com.gympro.domain.model.SmsProviderType
import com.gympro.domain.model.SmsSendStatus
import com.gympro.server.config.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.UUID

data class SmsDispatchResult(
    val success: Boolean,
    val status: SmsSendStatus,
    val providerMessageId: String? = null,
    val errorMessage: String? = null,
)

interface SmsProvider {
    val type: SmsProviderType
    suspend fun send(mobile: String, message: String): SmsDispatchResult
}

object SmsProviderFactory {
    private val sharedHttpClient: HttpClient by lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build()
    }

    fun fromConfig(config: ServerConfig): SmsProvider {
        val providerType = runCatching {
            SmsProviderType.valueOf(config.smsProvider.trim().uppercase())
        }.getOrDefault(SmsProviderType.MOCK)

        return when (providerType) {
            SmsProviderType.MOCK -> MockSmsProvider()
            SmsProviderType.KAVENEGAR -> KavenegarSmsProvider(
                apiKey = config.smsApiKey,
                senderLine = config.smsSenderLine,
                httpClient = sharedHttpClient,
            )
            SmsProviderType.MELIPAYAMAK -> MelipayamakSmsProvider(
                apiKey = config.smsApiKey,
                senderLine = config.smsSenderLine,
                httpClient = sharedHttpClient,
            )
            SmsProviderType.FARAZSMS -> FarazSmsProvider(
                apiKey = config.smsApiKey,
                senderLine = config.smsSenderLine,
                httpClient = sharedHttpClient,
            )
        }
    }
}

class MockSmsProvider : SmsProvider {
    private val logger = LoggerFactory.getLogger(MockSmsProvider::class.java)
    override val type: SmsProviderType = SmsProviderType.MOCK

    override suspend fun send(mobile: String, message: String): SmsDispatchResult {
        val msgId = "mock-${UUID.randomUUID()}"
        logger.info("MOCK SMS dispatched to {} [id={}]: {}", mobile, msgId, message)
        return SmsDispatchResult(
            success = true,
            status = SmsSendStatus.MOCK_SENT,
            providerMessageId = msgId,
        )
    }
}

class KavenegarSmsProvider(
    private val apiKey: String?,
    private val senderLine: String?,
    private val httpClient: HttpClient,
    private val baseUrl: String = "https://api.kavenegar.com",
) : SmsProvider {
    override val type: SmsProviderType = SmsProviderType.KAVENEGAR

    override suspend fun send(mobile: String, message: String): SmsDispatchResult = withContext(Dispatchers.IO) {
        val key = apiKey?.trim().orEmpty()
        if (key.isEmpty()) {
            return@withContext SmsDispatchResult(
                success = false,
                status = SmsSendStatus.FAILED,
                errorMessage = "GYM_SMS_API_KEY برای کاوه‌نگار تنظیم نشده است.",
            )
        }
        runCatching {
            val formParams = buildList {
                add("receptor=${URLEncoder.encode(mobile, StandardCharsets.UTF_8)}")
                add("message=${URLEncoder.encode(message, StandardCharsets.UTF_8)}")
                senderLine?.trim()?.takeIf { it.isNotEmpty() }?.let { sender ->
                    add("sender=${URLEncoder.encode(sender, StandardCharsets.UTF_8)}")
                }
            }.joinToString("&")

            val request = HttpRequest.newBuilder()
                .uri(URI.create("${baseUrl.trimEnd('/')}/v1/$key/sms/send.json"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(formParams, StandardCharsets.UTF_8))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            val parsed = runCatching { Json.parseToJsonElement(response.body()).jsonObject }.getOrNull()
            val returnStatus = parsed?.get("return")?.jsonObject?.get("status")?.jsonPrimitive?.intOrNull
            if (response.statusCode() in 200..299 && (returnStatus == null || returnStatus == 200)) {
                val entries = parsed?.get("entries") as? JsonArray
                val msgId = (entries?.firstOrNull() as? JsonObject)
                    ?.get("messageid")
                    ?.jsonPrimitive
                    ?.content
                SmsDispatchResult(
                    success = true,
                    status = SmsSendStatus.SENT,
                    providerMessageId = msgId,
                )
            } else {
                val errMsg = parsed?.get("return")?.jsonObject?.get("message")?.jsonPrimitive?.content
                    ?: "HTTP ${response.statusCode()}"
                SmsDispatchResult(
                    success = false,
                    status = SmsSendStatus.FAILED,
                    errorMessage = errMsg,
                )
            }
        }.getOrElse { ex ->
            SmsDispatchResult(
                success = false,
                status = SmsSendStatus.FAILED,
                errorMessage = ex.message ?: ex::class.simpleName ?: "Unknown Kavenegar error",
            )
        }
    }
}

class MelipayamakSmsProvider(
    private val apiKey: String?,
    private val senderLine: String?,
    private val httpClient: HttpClient,
    private val baseUrl: String = "https://console.melipayamak.com",
) : SmsProvider {
    override val type: SmsProviderType = SmsProviderType.MELIPAYAMAK

    override suspend fun send(mobile: String, message: String): SmsDispatchResult = withContext(Dispatchers.IO) {
        val key = apiKey?.trim().orEmpty()
        if (key.isEmpty()) {
            return@withContext SmsDispatchResult(
                success = false,
                status = SmsSendStatus.FAILED,
                errorMessage = "GYM_SMS_API_KEY برای ملی‌پیامک تنظیم نشده است.",
            )
        }
        runCatching {
            val payload = buildJsonObject {
                put("to", mobile)
                put("text", message)
                senderLine?.trim()?.takeIf { it.isNotEmpty() }?.let { put("from", it) }
            }.toString()

            val request = HttpRequest.newBuilder()
                .uri(URI.create("${baseUrl.trimEnd('/')}/api/send/simple/$key"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            val parsed = runCatching { Json.parseToJsonElement(response.body()).jsonObject }.getOrNull()
            if (response.statusCode() in 200..299) {
                val recId = (parsed?.get("recId") as? JsonPrimitive)?.content
                SmsDispatchResult(
                    success = true,
                    status = SmsSendStatus.SENT,
                    providerMessageId = recId,
                )
            } else {
                val errMsg = (parsed?.get("status") as? JsonPrimitive)?.content ?: "HTTP ${response.statusCode()}"
                SmsDispatchResult(
                    success = false,
                    status = SmsSendStatus.FAILED,
                    errorMessage = errMsg,
                )
            }
        }.getOrElse { ex ->
            SmsDispatchResult(
                success = false,
                status = SmsSendStatus.FAILED,
                errorMessage = ex.message ?: ex::class.simpleName ?: "Unknown Melipayamak error",
            )
        }
    }
}

class FarazSmsProvider(
    private val apiKey: String?,
    private val senderLine: String?,
    private val httpClient: HttpClient,
    private val baseUrl: String = "https://api2.ippanel.com",
) : SmsProvider {
    override val type: SmsProviderType = SmsProviderType.FARAZSMS

    override suspend fun send(mobile: String, message: String): SmsDispatchResult = withContext(Dispatchers.IO) {
        val key = apiKey?.trim().orEmpty()
        val sender = senderLine?.trim().orEmpty()
        if (key.isEmpty() || sender.isEmpty()) {
            return@withContext SmsDispatchResult(
                success = false,
                status = SmsSendStatus.FAILED,
                errorMessage = "GYM_SMS_API_KEY یا GYM_SMS_SENDER_LINE برای فرازاس‌ام‌اس تنظیم نشده است.",
            )
        }
        runCatching {
            val payload = buildJsonObject {
                putJsonArray("recipient") { add(JsonPrimitive(mobile)) }
                put("sender", sender)
                put("message", message)
            }.toString()

            val request = HttpRequest.newBuilder()
                .uri(URI.create("${baseUrl.trimEnd('/')}/api/v1/sms/send/webservice/single"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("apikey", key)
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            val parsed = runCatching { Json.parseToJsonElement(response.body()).jsonObject }.getOrNull()
            if (response.statusCode() in 200..299) {
                val msgId = parsed?.get("data")?.jsonObject?.get("message_id")?.jsonPrimitive?.content
                SmsDispatchResult(
                    success = true,
                    status = SmsSendStatus.SENT,
                    providerMessageId = msgId,
                )
            } else {
                val errMsg = parsed?.get("error_message")?.jsonPrimitive?.content ?: "HTTP ${response.statusCode()}"
                SmsDispatchResult(
                    success = false,
                    status = SmsSendStatus.FAILED,
                    errorMessage = errMsg,
                )
            }
        }.getOrElse { ex ->
            SmsDispatchResult(
                success = false,
                status = SmsSendStatus.FAILED,
                errorMessage = ex.message ?: ex::class.simpleName ?: "Unknown FarazSMS error",
            )
        }
    }
}
