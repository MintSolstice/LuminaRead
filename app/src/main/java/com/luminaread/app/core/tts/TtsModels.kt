package com.luminaread.app.core.tts

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class SpeechRole(val label: String) {
    NARRATION("旁白"),
    DIALOGUE_MALE("男声"),
    DIALOGUE_FEMALE("女声")
}

data class TtsRolePreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val narrationVoice: String,
    val maleVoice: String,
    val femaleVoice: String
)

enum class EdgeVoiceCategory(val label: String) {
    MANDARIN("标准叙事"),
    TAIWAN("柔美台腔"),
    MULTILINGUAL("新一代多语大模型")
}

val EdgeRolePresets: List<TtsRolePreset> = listOf(
    TtsRolePreset(
        id = "theater_classic",
        name = "沉浸史诗书场（推荐）",
        subtitle = "旁白云扬 · 男声云希 · 女声晓晓",
        narrationVoice = "zh-CN-YunyangNeural",
        maleVoice = "zh-CN-YunxiNeural",
        femaleVoice = "zh-CN-XiaoxiaoNeural"
    ),
    TtsRolePreset(
        id = "theater_bright",
        name = "温柔轻小说剧场",
        subtitle = "旁白晓伊 · 男声云哲 · 女声晓臻",
        narrationVoice = "zh-CN-XiaoyiNeural",
        maleVoice = "zh-TW-YunJheNeural",
        femaleVoice = "zh-TW-HsiaoChenNeural"
    ),
    TtsRolePreset(
        id = "theater_modern",
        name = "新一代多语剧场",
        subtitle = "旁白 Andrew · 男声云健 · 女声 Ava",
        narrationVoice = "en-US-AndrewMultilingualNeural",
        maleVoice = "zh-CN-YunjianNeural",
        femaleVoice = "en-US-AvaMultilingualNeural"
    )
)

data class EdgeVoicePreset(
    val shortName: String,
    val displayName: String,
    val locale: String,
    val styleHint: String,
    val category: EdgeVoiceCategory = EdgeVoiceCategory.MANDARIN
)

val EdgeVoicePresets: List<EdgeVoicePreset> = listOf(
    EdgeVoicePreset("zh-CN-YunxiNeural", "云希（推荐）", "zh-CN", "温暖叙事男声", EdgeVoiceCategory.MANDARIN),
    EdgeVoicePreset("zh-CN-YunyangNeural", "云扬", "zh-CN", "专业播音旁白男", EdgeVoiceCategory.MANDARIN),
    EdgeVoicePreset("zh-CN-YunjianNeural", "云健", "zh-CN", "沉稳浑厚男声", EdgeVoiceCategory.MANDARIN),
    EdgeVoicePreset("zh-CN-XiaoxiaoNeural", "晓晓", "zh-CN", "清亮自然女声", EdgeVoiceCategory.MANDARIN),
    EdgeVoicePreset("zh-CN-XiaoyiNeural", "晓伊", "zh-CN", "柔和细腻女声", EdgeVoiceCategory.MANDARIN),
    EdgeVoicePreset("zh-CN-YunxiaNeural", "云夏", "zh-CN", "少年轻快音色", EdgeVoiceCategory.MANDARIN),
    EdgeVoicePreset("zh-TW-HsiaoChenNeural", "晓臻", "zh-TW", "温柔自然台腔女", EdgeVoiceCategory.TAIWAN),
    EdgeVoicePreset("zh-TW-HsiaoYuNeural", "晓雨", "zh-TW", "清雅温婉台腔女", EdgeVoiceCategory.TAIWAN),
    EdgeVoicePreset("zh-TW-YunJheNeural", "云哲", "zh-TW", "温和儒雅台腔男", EdgeVoiceCategory.TAIWAN),
    EdgeVoicePreset("en-US-AvaMultilingualNeural", "Ava 多语", "zh-CN", "新一代亲切女声", EdgeVoiceCategory.MULTILINGUAL),
    EdgeVoicePreset("en-US-AndrewMultilingualNeural", "Andrew 多语", "zh-CN", "新一代播客男声", EdgeVoiceCategory.MULTILINGUAL),
    EdgeVoicePreset("en-US-EmmaMultilingualNeural", "Emma 多语", "zh-CN", "新一代清脆女声", EdgeVoiceCategory.MULTILINGUAL),
    EdgeVoicePreset("en-US-BrianMultilingualNeural", "Brian 多语", "zh-CN", "新一代随和男声", EdgeVoiceCategory.MULTILINGUAL)
)

data class ExternalTtsPresetTemplate(
    val id: String,
    val title: String,
    val subtitle: String,
    val endpointUrl: String,
    val defaultModel: String,
    val defaultVoice: String,
    val voiceHints: String,
    val needsApiKey: Boolean = true
)

val ExternalTtsPresetTemplates: List<ExternalTtsPresetTemplate> = listOf(
    ExternalTtsPresetTemplate(
        id = "siliconflow_cosyvoice2",
        title = "硅基流动 · CosyVoice2",
        subtitle = "中文有声书自然度极高 · 兼容 OpenAI",
        endpointUrl = "https://api.siliconflow.cn/v1/audio/speech",
        defaultModel = "FunAudioLLM/CosyVoice2-0.5B",
        defaultVoice = "FunAudioLLM/CosyVoice2-0.5B:alex",
        voiceHints = "备选：anna / bella / benjamin（完整前缀同默认）"
    ),
    ExternalTtsPresetTemplate(
        id = "dashscope_qwen3_tts",
        title = "阿里百炼 · Qwen3-TTS",
        subtitle = "情感层次丰富 · 中文小说顶配",
        endpointUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1/audio/speech",
        defaultModel = "qwen3-tts-flash",
        defaultVoice = "Cherry",
        voiceHints = "备选：Ethan / Serena"
    ),
    ExternalTtsPresetTemplate(
        id = "openai_or_local",
        title = "OpenAI / 自建服务",
        subtitle = "可改填电脑局域网或 Tailscale 地址",
        endpointUrl = "https://api.openai.com/v1/audio/speech",
        defaultModel = "tts-1",
        defaultVoice = "alloy",
        voiceHints = "自建服务可留空 API Key"
    )
)

@Serializable
data class CustomTtsProfile(
    val id: String,
    val name: String,
    val endpointUrl: String,
    val method: String = "POST",
    val headersJson: String = "{}",
    val bodyTemplate: String = "",
    val contentType: String = "application/json",
    val voice: String = "alloy",
    val model: String = "tts-1",
    val apiKey: String = ""
) {
    companion object {
        private val lenientJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun openAiTemplate(
            id: String = "openai_tts_default",
            name: String = "OpenAI 兼容 TTS",
            endpointUrl: String = "https://api.openai.com/v1/audio/speech",
            apiKey: String = "",
            model: String = "tts-1",
            voice: String = "alloy"
        ): CustomTtsProfile = CustomTtsProfile(
            id = id,
            name = name,
            endpointUrl = endpointUrl,
            method = "POST",
            headersJson = """{"Authorization":"Bearer {{apiKey}}"}""",
            bodyTemplate = """{"model":"{{model}}","voice":"{{voice}}","input":"{{text}}","speed":{{speed}}}""",
            contentType = "application/json",
            voice = voice,
            model = model,
            apiKey = apiKey
        )

        /**
         * Parses Legado-style HttpTTS JSON (array or single object).
         * Supports trailing `,{...}` request options in `url` (method/body/headers).
         */
        fun parseLegadoHttpTtsJson(json: String): List<CustomTtsProfile> {
            val trimmed = json.trim().removePrefix("\uFEFF")
            if (trimmed.isEmpty()) return emptyList()

            val root = runCatching { lenientJson.parseToJsonElement(trimmed) }.getOrNull() ?: return emptyList()
            val objects = when (root) {
                is JsonArray -> root.mapNotNull { it as? JsonObject }
                is JsonObject -> listOf(root)
                else -> emptyList()
            }

            return objects.mapIndexedNotNull { idx, obj ->
                val rawUrl = obj.str("url")?.trim().orEmpty()
                if (rawUrl.isEmpty()) return@mapIndexedNotNull null
                val name = obj.str("name")?.trim().takeUnless { it.isNullOrEmpty() }
                    ?: "导入语音 ${idx + 1}"
                val rawId = obj.str("id")?.trim().takeUnless { it.isNullOrEmpty() }
                    ?: "legado_${name.hashCode().toUInt()}_$idx"

                val commaIdx = rawUrl.indexOf(",{")
                val endpoint = if (commaIdx > 0) rawUrl.substring(0, commaIdx).trim() else rawUrl
                val optionsJson = if (commaIdx > 0) rawUrl.substring(commaIdx + 1).trim() else null
                val optionsObj = optionsJson?.let {
                    runCatching { lenientJson.parseToJsonElement(it) as? JsonObject }.getOrNull()
                }

                val method = (optionsObj?.str("method") ?: obj.str("method") ?: "GET")
                    .trim()
                    .uppercase()
                    .let { if (it == "POST") "POST" else "GET" }

                val bodyTemplate = normalizeLegadoPlaceholders(
                    optionsObj?.str("body") ?: obj.str("bodyTemplate").orEmpty()
                )
                val normalizedEndpoint = normalizeLegadoPlaceholders(endpoint)
                val headers = obj.str("header")
                    ?: optionsObj?.str("headers")
                    ?: obj.str("headersJson")
                    ?: "{}"
                val contentType = obj.str("contentType")?.trim().takeUnless { it.isNullOrEmpty() }
                    ?: if (bodyTemplate.trimStart().startsWith("{")) {
                        "application/json"
                    } else if (method == "POST") {
                        "application/x-www-form-urlencoded"
                    } else {
                        "application/json"
                    }

                CustomTtsProfile(
                    id = rawId,
                    name = name,
                    endpointUrl = normalizedEndpoint,
                    method = method,
                    headersJson = normalizeLegadoPlaceholders(headers),
                    bodyTemplate = bodyTemplate,
                    contentType = contentType,
                    voice = obj.str("voice").orEmpty().ifBlank { "alloy" },
                    model = obj.str("model").orEmpty().ifBlank { "tts-1" },
                    apiKey = obj.str("apiKey").orEmpty()
                )
            }
        }

        private fun normalizeLegadoPlaceholders(raw: String): String = raw
            .replace("{{java.encodeURI(speakText)}}", "{{urlEncodedText}}")
            .replace("{{speakText}}", "{{text}}")
            .replace("{{speakSpeed}}", "{{speed}}")

        private fun JsonObject.str(key: String): String? {
            val el = this[key] ?: return null
            return when (el) {
                is JsonPrimitive -> el.content
                is JsonObject, is JsonArray -> el.toString()
            }
        }
    }
}

data class SystemTtsEngineInfo(
    val packageName: String,
    val label: String
)

data class SystemTtsVoiceInfo(
    val name: String,
    val locale: String
)

data class TtsPlaybackState(
    val isPlaying: Boolean = false,
    val isSynthesizing: Boolean = false,
    val bookId: String? = null,
    val bookTitle: String = "",
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val sentenceIndex: Int = 0,
    val totalSentences: Int = 0,
    val sentenceStartOffset: Int = 0,
    val sentenceEndOffset: Int = 0,
    val currentSentenceText: String = "",
    val currentRole: SpeechRole = SpeechRole.NARRATION,
    val activeEngineLabel: String = "",
    val sleepTimerMinutesRemaining: Int? = null,
    val sleepAfterChapter: Boolean = false,
    val errorMessage: String? = null
)
