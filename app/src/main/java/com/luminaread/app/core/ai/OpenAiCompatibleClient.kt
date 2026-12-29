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
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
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
        messages: List<AiRequestMessage>,
        tools: JsonArray? = null,
        maxTokensOverride: Int? = null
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
            stream = true,
            maxTokensOverride = maxTokensOverride,
            tools = tools
        )

        val req = runCatching {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept", "text/event-stream")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            val key = profile.apiKey.trim()
            if (key.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $key")
            }
            reqBuilder.build()
        }.getOrElse { err ->
            close(IllegalArgumentException("Base URL 格式有误：${err.message ?: url}"))
            return@callbackFlow
        }

        val call = streamClient.newCall(req)
        // 关键：在 call.execute() 阻塞前注册协程取消钩子，点「停止」立即中断底层 Socket/SSE 绝不偷跑 Token
        val cancelHandle = coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion { err ->
            if (err != null && !call.isCanceled()) {
                call.cancel()
            }
        }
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
                        if (delta != null && (
                                delta.contentDelta.isNotEmpty() ||
                                    delta.reasoningDelta.isNotEmpty() ||
                                    delta.toolCallDeltas.isNotEmpty() ||
                                    delta.finishReason.isNotEmpty()
                                )
                        ) {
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
        } finally {
            cancelHandle?.dispose()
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

            val mode = AiProfileCodec.parseThinkingMode(profile.thinkingMode)
            val testMaxTokens = if (mode == AiThinkingMode.ENABLED) 256 else 64
            val payload = buildChatPayloadJson(
                profile = profile,
                messages = listOf(AiRequestMessage(role = "user", content = "回复OK")),
                stream = false,
                maxTokensOverride = testMaxTokens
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
            maxTokensOverride: Int? = null,
            tools: JsonArray? = null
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
                val supportsThinkingField = supportsProviderThinkingObject(profile)
                if (supportsThinkingField) {
                    when (mode) {
                        AiThinkingMode.ENABLED -> put("thinking", buildJsonObject { put("type", "enabled") })
                        AiThinkingMode.DISABLED -> put("thinking", buildJsonObject { put("type", "disabled") })
                        AiThinkingMode.AUTO -> Unit
                    }
                }
                if (tools != null && tools.isNotEmpty()) {
                    put("tools", tools)
                    put("tool_choice", "auto")
                }
                put(
                    "messages",
                    buildJsonArray {
                        messages.forEach { msg ->
                            add(
                                buildJsonObject {
                                    put("role", msg.role)
                                    if (msg.role == "assistant" && msg.toolCalls.isNotEmpty()) {
                                        if (msg.content.isNotEmpty()) {
                                            put("content", msg.content)
                                        } else {
                                            put("content", "")
                                        }
                                        put(
                                            "tool_calls",
                                            buildJsonArray {
                                                msg.toolCalls.forEach { tc ->
                                                    add(
                                                        buildJsonObject {
                                                            put("id", tc.id)
                                                            put("type", "function")
                                                            putJsonObject("function") {
                                                                put("name", tc.name)
                                                                put("arguments", tc.argumentsJson.ifBlank { "{}" })
                                                            }
                                                        }
                                                    )
                                                }
                                            }
                                        )
                                    } else {
                                        put("content", msg.content)
                                    }
                                    if (msg.role == "tool") {
                                        msg.toolCallId?.takeIf { it.isNotBlank() }?.let { put("tool_call_id", it) }
                                        msg.toolName?.takeIf { it.isNotBlank() }?.let { put("name", it) }
                                    }
                                }
                            )
                        }
                    }
                )
            }.toString()
        }

        private fun supportsProviderThinkingObject(profile: AiProviderProfile): Boolean {
            val url = profile.baseUrl.lowercase()
            val model = profile.model.lowercase()
            return url.contains("deepseek.com") ||
                url.contains("volces.com") ||
                url.contains("dashscope.aliyuncs.com") ||
                url.contains("siliconflow") ||
                url.contains("bigmodel.cn") ||
                model.contains("deepseek") ||
                model.contains("doubao") ||
                model.contains("glm-") ||
                model.contains("qwen3")
        }

        fun normalizeChatCompletionsUrl(baseUrl: String): String {
            val raw = baseUrl.trim()
            if (raw.isEmpty()) return ""
            if (!raw.startsWith("http://", ignoreCase = true) && !raw.startsWith("https://", ignoreCase = true)) {
                return ""
            }
            val qIdx = raw.indexOf('?')
            val pathPart = (if (qIdx >= 0) raw.substring(0, qIdx) else raw).trimEnd('/')
            val queryPart = if (qIdx >= 0) raw.substring(qIdx) else ""
            val resolvedPath = if (pathPart.endsWith("/chat/completions", ignoreCase = true)) {
                pathPart
            } else {
                "$pathPart/chat/completions"
            }
            return resolvedPath + queryPart
        }

        fun normalizeModelsUrl(baseUrl: String): String {
            val raw = baseUrl.trim()
            if (raw.isEmpty()) return ""
            if (!raw.startsWith("http://", ignoreCase = true) && !raw.startsWith("https://", ignoreCase = true)) {
                return ""
            }
            val qIdx = raw.indexOf('?')
            var pathPart = (if (qIdx >= 0) raw.substring(0, qIdx) else raw).trimEnd('/')
            val queryPart = if (qIdx >= 0) raw.substring(qIdx) else ""
            if (pathPart.endsWith("/chat/completions", ignoreCase = true)) {
                pathPart = pathPart.dropLast("/chat/completions".length).trimEnd('/')
            }
            val resolvedPath = if (pathPart.endsWith("/models", ignoreCase = true)) {
                pathPart
            } else {
                "$pathPart/models"
            }
            return resolvedPath + queryPart
        }

        fun parseSseDelta(rawJson: String): AiStreamDelta? {
            if (rawJson.isBlank()) return null
            return runCatching {
                val obj = json.parseToJsonElement(rawJson) as? JsonObject ?: return null
                val choices = obj["choices"] as? JsonArray ?: return null
                val first = choices.firstOrNull() as? JsonObject ?: return null
                val delta = first["delta"] as? JsonObject
                val finishReason = (first["finish_reason"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val content = (delta?.get("content") as? JsonPrimitive)?.contentOrNull.orEmpty()
                val reasoning = (delta?.get("reasoning_content") as? JsonPrimitive)?.contentOrNull
                    ?: (delta?.get("reasoning") as? JsonPrimitive)?.contentOrNull
                    ?: ""
                val toolCalls = parseToolCallDeltas(delta?.get("tool_calls") as? JsonArray)
                AiStreamDelta(
                    contentDelta = content,
                    reasoningDelta = reasoning,
                    toolCallDeltas = toolCalls,
                    finishReason = finishReason
                )
            }.getOrNull()
        }

        fun parseNonStreamResponse(rawJson: String): AiStreamDelta? {
            if (rawJson.isBlank()) return null
            return runCatching {
                val obj = json.parseToJsonElement(rawJson) as? JsonObject ?: return null
                val choices = obj["choices"] as? JsonArray ?: return null
                val first = choices.firstOrNull() as? JsonObject ?: return null
                val message = first["message"] as? JsonObject ?: return null
                val finishReason = (first["finish_reason"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val content = (message["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val reasoning = (message["reasoning_content"] as? JsonPrimitive)?.contentOrNull
                    ?: (message["reasoning"] as? JsonPrimitive)?.contentOrNull
                    ?: ""
                val toolCalls = parseToolCallDeltas(message["tool_calls"] as? JsonArray)
                AiStreamDelta(
                    contentDelta = content,
                    reasoningDelta = reasoning,
                    toolCallDeltas = toolCalls,
                    finishReason = finishReason
                )
            }.getOrNull()
        }

        private fun parseToolCallDeltas(arr: JsonArray?): List<AiToolCallDelta> {
            if (arr == null || arr.isEmpty()) return emptyList()
            val out = mutableListOf<AiToolCallDelta>()
            arr.forEachIndexed { pos, el ->
                val tcObj = el as? JsonObject ?: return@forEachIndexed
                val idx = (tcObj["index"] as? JsonPrimitive)?.intOrNull ?: pos
                val id = (tcObj["id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val fnObj = tcObj["function"] as? JsonObject
                val name = (fnObj?.get("name") as? JsonPrimitive)?.contentOrNull.orEmpty()
                val argsDelta = (fnObj?.get("arguments") as? JsonPrimitive)?.contentOrNull.orEmpty()
                if (id.isNotEmpty() || name.isNotEmpty() || argsDelta.isNotEmpty()) {
                    out.add(AiToolCallDelta(index = idx, id = id, name = name, argumentsDelta = argsDelta))
                }
            }
            return out
        }

        /**
         * Detects API errors indicating that the chosen model/proxy does not support native `tools` /
         * function calling, so the caller can seamlessly retry with prompt-based `<tool_call>` fallback.
         */
        fun isUnsupportedToolsError(errorMessage: String): Boolean {
            val lower = errorMessage.lowercase()
            return (lower.contains("tool") || lower.contains("function")) && (
                lower.contains("not support") ||
                    lower.contains("unsupported") ||
                    lower.contains("does not support") ||
                    lower.contains("invalid") ||
                    lower.contains("unrecognized") ||
                    lower.contains("not allowed") ||
                    lower.contains("unknown field")
                )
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

/**
 * Reassembles incremental SSE `delta.tool_calls` chunks into complete [AiToolCall] objects.
 */
class AiToolCallAccumulator {
    private data class Slot(
        var id: String = "",
        val nameBuf: StringBuilder = StringBuilder(),
        val argsBuf: StringBuilder = StringBuilder()
    )

    private val slots = linkedMapOf<Int, Slot>()

    fun append(deltas: List<AiToolCallDelta>) {
        deltas.forEach { d ->
            val slot = slots.getOrPut(d.index) { Slot() }
            if (d.id.isNotEmpty()) slot.id = d.id
            if (d.name.isNotEmpty()) slot.nameBuf.append(d.name)
            if (d.argumentsDelta.isNotEmpty()) slot.argsBuf.append(d.argumentsDelta)
        }
    }

    fun hasToolCalls(): Boolean = slots.values.any { it.nameBuf.isNotEmpty() }

    fun buildCalls(): List<AiToolCall> =
        slots.entries
            .sortedBy { it.key }
            .mapIndexedNotNull { idx, (_, slot) ->
                val name = slot.nameBuf.toString().trim()
                if (name.isEmpty()) return@mapIndexedNotNull null
                val id = slot.id.trim().ifBlank { "call_${idx + 1}" }
                val args = slot.argsBuf.toString().trim().ifBlank { "{}" }
                AiToolCall(id = id, name = name, argumentsJson = args)
            }
}
