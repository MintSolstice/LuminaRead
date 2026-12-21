package com.luminaread.app.core.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Pure-Kotlin OpenAI-compatible SSE streaming client (DeepSeek / SiliconFlow / DashScope / Ark / Gemini / Ollama).
 * Always derives from [baseOkHttpClient] with `callTimeout(0)` so long streaming replies never die at 14s.
 */
class OpenAiCompatibleClient(
    baseOkHttpClient: OkHttpClient
) {
    private val streamClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .callTimeout(0, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun streamChat(
        profile: AiProviderProfile,
        messages: List<AiRequestMessage>
    ): Flow<AiStreamDelta> = callbackFlow {
        val url = normalizeChatCompletionsUrl(profile.baseUrl)
        if (url.isBlank()) {
            close(IllegalArgumentException("请先填写有效的 Base URL"))
            return@callbackFlow
        }
        val model = profile.model.trim()
        if (model.isBlank()) {
            close(IllegalArgumentException("请先填写或选择模型名称"))
            return@callbackFlow
        }

        val payload = buildChatPayloadJson(
            profile = profile,
            messages = messages,
            stream = true
        )

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
        val key = profile.apiKey.trim()
        if (key.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer $key")
        }

        val call = streamClient.newCall(reqBuilder.build())
        var closed = false

        try {
            val response = call.execute()
            response.use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = runCatching { resp.body.string() }.getOrDefault("")
                    val detail = parseErrorMessage(errBody, resp.code, resp.message)
                    throw IOException(detail)
                }
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val body = resp.body

                if (contentType.contains("application/json") && !contentType.contains("event-stream")) {
                    val raw = body.string()
                    val delta = parseNonStreamResponse(raw)
                    if (delta != null) {
                        trySend(delta)
                    } else {
                        throw IOException("无法解析模型返回：${raw.take(180)}")
                    }
                } else {
                    val source = body.source()
                    while (!source.exhausted()) {
                        currentCoroutineContext().ensureActive()
                        val line = source.readUtf8Line() ?: break
                        val trimmed = line.trim()
                        if (trimmed.isEmpty() || trimmed.startsWith(":")) continue
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        val delta = parseSseDelta(data)
                        if (delta != null && (delta.contentDelta.isNotEmpty() || delta.reasoningDelta.isNotEmpty())) {
                            trySend(delta)
                        }
                    }
                }
            }
            closed = true
            close()
        } catch (t: Throwable) {
            if (!closed && !call.isCanceled()) {
                close(t)
            } else if (!closed) {
                close()
            }
        }

        awaitClose {
            if (!call.isCanceled()) {
                call.cancel()
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun fetchModels(profile: AiProviderProfile): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = normalizeModelsUrl(profile.baseUrl)
            require(url.isNotBlank()) { "请先填写有效的 Base URL" }
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
            val key = profile.apiKey.trim()
            if (key.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $key")
            }
            streamClient.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body.string()
                if (!resp.isSuccessful) {
                    throw IOException(parseErrorMessage(raw, resp.code, resp.message))
                }
                val models = parseModelsResponse(raw)
                if (models.isEmpty()) {
                    throw IOException("接口未返回可用模型列表，可手动填写模型名")
                }
                models
            }
        }
    }

    suspend fun testConnection(profile: AiProviderProfile): AiConnectionTestResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        runCatching {
            val url = normalizeChatCompletionsUrl(profile.baseUrl)
            require(url.isNotBlank()) { "请先填写有效的 Base URL" }
            val model = profile.model.trim()
            require(model.isNotBlank()) { "请先填写模型名称" }

            val payload = buildChatPayloadJson(
                profile = profile,
                messages = listOf(AiRequestMessage(role = "user", content = "回复OK")),
                stream = false,
                maxTokensOverride = 16
            )

            val reqBuilder = Request.Builder()
                .url(url)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            val key = profile.apiKey.trim()
            if (key.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $key")
            }

            streamClient.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body.string()
                val latency = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                if (!resp.isSuccessful) {
                    return@runCatching AiConnectionTestResult(
                        ok = false,
                        latencyMs = latency,
                        message = parseErrorMessage(raw, resp.code, resp.message)
                    )
                }
                val delta = parseNonStreamResponse(raw)
                val preview = delta?.contentDelta?.ifBlank { delta.reasoningDelta }?.trim()?.take(24).orEmpty()
                AiConnectionTestResult(
                    ok = true,
                    latencyMs = latency,
                    message = if (preview.isNotEmpty()) "连接正常（回复：$preview）" else "连接正常"
                )
            }
        }.getOrElse { err ->
            val latency = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            AiConnectionTestResult(
                ok = false,
                latencyMs = latency,
                message = err.message ?: "连接失败"
            )
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Omits `temperature` for thinking mode / reasoning models and Gemini 3.5+/4 models
         * which ignore or reject deprecated sampling parameters.
         */
        internal fun shouldOmitTemperature(profile: AiProviderProfile): Boolean {
            val m = profile.model.trim().lowercase()
            val mode = AiProfileCodec.parseThinkingMode(profile.thinkingMode)
            if (mode == AiThinkingMode.ENABLED) return true
            if (
                m.startsWith("gemini-3.5") ||
                m.startsWith("gemini-3.6") ||
                m.startsWith("gemini-3.7") ||
                m.startsWith("gemini-3.8") ||
                m.startsWith("gemini-4")
            ) {
                return true
            }
            if (m.contains("reasoner") || Regex("(^|[-_/])r1($|[-_/])").containsMatchIn(m)) {
                return true
            }
            return false
        }

        internal fun buildChatPayloadJson(
            profile: AiProviderProfile,
            messages: List<AiRequestMessage>,
            stream: Boolean,
            maxTokensOverride: Int? = null
        ): String {
            val mode = AiProfileCodec.parseThinkingMode(profile.thinkingMode)
            val omitTemp = shouldOmitTemperature(profile)
            return buildJsonObject {
                put("model", profile.model.trim())
                put("stream", stream)
                put("max_tokens", (maxTokensOverride ?: profile.maxTokens).coerceIn(1, 8192))
                if (!omitTemp) {
                    val cleanTemp = kotlin.math.round(profile.temperature.coerceIn(0f, 2f) * 100.0) / 100.0
                    put("temperature", cleanTemp)
                }
                when (mode) {
                    AiThinkingMode.ENABLED -> put("thinking", buildJsonObject { put("type", "enabled") })
                    AiThinkingMode.DISABLED -> put("thinking", buildJsonObject { put("type", "disabled") })
                    AiThinkingMode.AUTO -> Unit
                }
                put(
                    "messages",
                    buildJsonArray {
                        messages.forEach { msg ->
                            add(
                                buildJsonObject {
                                    put("role", msg.role)
                                    put("content", msg.content)
                                }
                            )
                        }
                    }
                )
            }.toString()
        }

        fun normalizeChatCompletionsUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            return if (trimmed.endsWith("/chat/completions", ignoreCase = true)) {
                trimmed
            } else {
                "$trimmed/chat/completions"
            }
        }

        fun normalizeModelsUrl(baseUrl: String): String {
            var trimmed = baseUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            if (trimmed.endsWith("/chat/completions", ignoreCase = true)) {
                trimmed = trimmed.dropLast("/chat/completions".length).trimEnd('/')
            }
            return if (trimmed.endsWith("/models", ignoreCase = true)) {
                trimmed
            } else {
                "$trimmed/models"
            }
        }

        fun parseSseDelta(rawJson: String): AiStreamDelta? {
            if (rawJson.isBlank()) return null
            return runCatching {
                val obj = json.parseToJsonElement(rawJson) as? JsonObject ?: return null
                val choices = obj["choices"] as? JsonArray ?: return null
                val first = choices.firstOrNull() as? JsonObject ?: return null
                val delta = first["delta"] as? JsonObject ?: return null
                val content = (delta["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val reasoning = (delta["reasoning_content"] as? JsonPrimitive)?.contentOrNull
                    ?: (delta["reasoning"] as? JsonPrimitive)?.contentOrNull
                    ?: ""
                AiStreamDelta(contentDelta = content, reasoningDelta = reasoning)
            }.getOrNull()
        }

        fun parseNonStreamResponse(rawJson: String): AiStreamDelta? {
            if (rawJson.isBlank()) return null
            return runCatching {
                val obj = json.parseToJsonElement(rawJson) as? JsonObject ?: return null
                val choices = obj["choices"] as? JsonArray ?: return null
                val first = choices.firstOrNull() as? JsonObject ?: return null
                val message = first["message"] as? JsonObject ?: return null
                val content = (message["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val reasoning = (message["reasoning_content"] as? JsonPrimitive)?.contentOrNull
                    ?: (message["reasoning"] as? JsonPrimitive)?.contentOrNull
                    ?: ""
                AiStreamDelta(contentDelta = content, reasoningDelta = reasoning)
            }.getOrNull()
        }

        fun parseModelsResponse(rawJson: String): List<String> {
            return runCatching {
                val obj = json.parseToJsonElement(rawJson).jsonObject
                val data = obj["data"]?.jsonArray ?: return emptyList()
                data.mapNotNull { el ->
                    runCatching { el.jsonObject["id"]?.jsonPrimitive?.content?.trim() }.getOrNull()
                }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .sorted()
            }.getOrDefault(emptyList())
        }

        fun parseErrorMessage(rawBody: String, httpCode: Int, fallbackMsg: String): String {
            val apiMsg = runCatching {
                val obj = json.parseToJsonElement(rawBody).jsonObject
                val errObj = obj["error"]
                when (errObj) {
                    is JsonObject -> (errObj["message"] as? JsonPrimitive)?.contentOrNull
                    is JsonPrimitive -> errObj.contentOrNull
                    else -> (obj["message"] as? JsonPrimitive)?.contentOrNull
                }
            }.getOrNull()?.trim()

            val base = when (httpCode) {
                401 -> "API Key 无效或未授权"
                403 -> "无权限访问该模型或接口"
                404 -> "接口地址或模型不存在，请检查 Base URL"
                429 -> "请求频率超限或余额不足"
                else -> "HTTP $httpCode ${fallbackMsg.ifBlank { "请求失败" }}"
            }
            return if (!apiMsg.isNullOrBlank()) "$base：${apiMsg.take(180)}" else base
        }

        private val JsonPrimitive.contentOrNull: String?
            get() = if (isString || content != "null") content else null
    }
}
