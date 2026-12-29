package com.luminaread.app.core.tts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Custom HTTP / OpenAI-compatible TTS client supporting GET/POST templates,
 * dynamic headers, and streaming audio download to `cacheDir/tts/`.
 */
class CustomHttpTtsClient(
    baseOkHttpClient: OkHttpClient
) {
    // 派生专用 45 秒超时客户端，防止 CosyVoice2 / Qwen3-TTS 等大模型 TTS 长句触发全局 14s callTimeout 超时失败
    private val okHttpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .callTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    suspend fun synthesizeToFile(
        text: String,
        profile: CustomTtsProfile,
        rate: Float,
        pitch: Float,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanText = text.trim()
            if (cleanText.isEmpty()) throw IllegalArgumentException("待朗读文本为空")
            val endpoint = renderTemplate(profile.endpointUrl.trim(), cleanText, profile, rate, pitch)
            if (endpoint.isEmpty() || (!endpoint.startsWith("http://") && !endpoint.startsWith("https://"))) {
                throw IllegalArgumentException("语音接口地址无效：请填写以 http(s):// 开头的 URL")
            }

            val reqBuilder = Request.Builder().url(endpoint)
            val headers = parseHeaders(profile.headersJson, cleanText, profile, rate, pitch)
            headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) {
                    reqBuilder.header(k, v)
                }
            }
            if (profile.apiKey.isNotBlank() &&
                headers.keys.none { it.equals("Authorization", ignoreCase = true) }
            ) {
                reqBuilder.header("Authorization", "Bearer ${profile.apiKey}")
            }

            val method = profile.method.trim().uppercase()
            if (method == "POST") {
                val mediaType = profile.contentType.ifBlank { "application/json" }.toMediaType()
                val renderedBody = renderTemplate(profile.bodyTemplate, cleanText, profile, rate, pitch)
                reqBuilder.post(renderedBody.toRequestBody(mediaType))
            } else {
                reqBuilder.get()
            }

            okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errSnippet = runCatching { resp.body.string().take(160) }.getOrDefault("")
                    throw IllegalStateException("自定义 TTS 请求失败（HTTP ${resp.code}）${if (errSnippet.isNotBlank()) "：$errSnippet" else ""}")
                }
                val bytes = resp.body.bytes()
                if (bytes.size < 64) {
                    throw IllegalStateException("自定义 TTS 返回音频过短或为空")
                }
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("application/json") || ct.contains("text/html")) {
                    throw IllegalStateException("接口返回了非音频数据（$ct），请检查鉴权与参数模板")
                }
                outputFile.parentFile?.mkdirs()
                val tmp = File(outputFile.parentFile, "${outputFile.name}.tmp")
                tmp.writeBytes(bytes)
                if (outputFile.exists()) outputFile.delete()
                if (!tmp.renameTo(outputFile)) {
                    tmp.copyTo(outputFile, overwrite = true)
                    tmp.delete()
                }
                outputFile
            }
        }
    }

    private fun parseHeaders(
        headersJson: String,
        text: String,
        profile: CustomTtsProfile,
        rate: Float,
        pitch: Float
    ): Map<String, String> {
        val raw = headersJson.trim()
        if (raw.isEmpty() || !raw.startsWith("{")) return emptyMap()
        return runCatching {
            val obj: JsonObject = json.parseToJsonElement(raw).jsonObject
            obj.entries.associate { (k, v) ->
                k.trim() to renderTemplate(v.jsonPrimitive.content, text, profile, rate, pitch)
            }
        }.getOrDefault(emptyMap())
    }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        /**
         * Replaces supported placeholders inside URL, header values, or request body templates.
         */
        fun renderTemplate(
            template: String,
            text: String,
            profile: CustomTtsProfile,
            rate: Float = 1.0f,
            pitch: Float = 1.0f
        ): String {
            if (template.isEmpty()) return ""
            val encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8.name())
            val isJsonTemplate = template.trimStart().startsWith("{")
            val escapedText = if (isJsonTemplate) escapeJsonString(text) else text
            val safeVoice = if (isJsonTemplate) escapeJsonString(profile.voice) else profile.voice
            val safeModel = if (isJsonTemplate) escapeJsonString(profile.model) else profile.model
            val safeApiKey = if (isJsonTemplate) escapeJsonString(profile.apiKey) else profile.apiKey
            val speedStr = String.format(Locale.US, "%.2f", rate.coerceIn(0.5f, 2.0f))
            val pitchStr = String.format(Locale.US, "%.2f", pitch.coerceIn(0.5f, 1.8f))

            return template
                .replace("{{urlEncodedText}}", encodedText)
                .replace("{{text}}", escapedText)
                .replace("{{voice}}", safeVoice)
                .replace("{{model}}", safeModel)
                .replace("{{speed}}", speedStr)
                .replace("{{pitch}}", pitchStr)
                .replace("{{apiKey}}", safeApiKey)
        }

        private fun escapeJsonString(raw: String): String = buildString(raw.length + 8) {
            for (ch in raw) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }
    }
}
