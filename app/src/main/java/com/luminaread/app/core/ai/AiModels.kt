package com.luminaread.app.core.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class AiThinkingMode(val label: String) {
    AUTO("自动"),
    ENABLED("开启"),
    DISABLED("关闭")
}

@Serializable
data class AiProviderProfile(
    val id: String,
    val name: String,
    val presetId: String = "custom",
    val baseUrl: String,
    val apiKey: String = "",
    val model: String = "",
    val temperature: Float = 0.7f,
    val maxTokens: Int = 1500,
    val thinkingMode: String = "AUTO"
)

data class AiProviderPreset(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val suggestedModels: List<String>,
    val hint: String
)

object AiProviderPresets {
    val all: List<AiProviderPreset> = listOf(
        AiProviderPreset(
            id = "deepseek",
            displayName = "DeepSeek 官方",
            defaultBaseUrl = "https://api.deepseek.com/v1",
            defaultModel = "deepseek-flash",
            suggestedModels = listOf("deepseek-flash", "deepseek-v4-pro"),
            hint = "最新 V4.1-Flash / V4-Pro，支持下方「深度思考」一键开关（旧 chat/reasoner 已退场）"
        ),
        AiProviderPreset(
            id = "siliconflow",
            displayName = "硅基流动",
            defaultBaseUrl = "https://api.siliconflow.cn/v1",
            defaultModel = "deepseek-ai/DeepSeek-V4.1-Flash",
            suggestedModels = listOf(
                "deepseek-ai/DeepSeek-V4.1-Flash",
                "Qwen/Qwen3-32B",
                "Qwen/Qwen3-235B-A22B",
                "deepseek-ai/DeepSeek-V3"
            ),
            hint = "国内直连速度快，也支持点右侧「拉取」查看模型广场实时 ID"
        ),
        AiProviderPreset(
            id = "dashscope",
            displayName = "阿里百炼",
            defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            defaultModel = "qwen-plus",
            suggestedModels = listOf("qwen-plus", "qwen3.8-flash", "qwen3.7-plus", "qwen4-max", "qwen-max"),
            hint = "阿里云通义最新 Qwen3.7/3.8/4 系列，qwen-plus 自动指向主力版"
        ),
        AiProviderPreset(
            id = "ark",
            displayName = "火山方舟 / 豆包",
            defaultBaseUrl = "https://ark.cn-beijing.volces.com/api/v3",
            defaultModel = "doubao-seed-evolving",
            suggestedModels = listOf(
                "doubao-seed-evolving",
                "doubao-seed-2-1-turbo-260628",
                "doubao-seed-2-1-pro-260915",
                "doubao-seed-character-260628"
            ),
            hint = "支持官方 Model ID（如 doubao-seed-evolving / 叙事专用 character）或推理接入点 ep-..."
        ),
        AiProviderPreset(
            id = "gemini",
            displayName = "Google Gemini",
            defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "gemini-3.8-flash",
            suggestedModels = listOf(
                "gemini-3.8-flash",
                "gemini-3.6-flash",
                "gemini-3.5-flash-lite",
                "gemini-4-argon"
            ),
            hint = "OpenAI 兼容端点（自动适配新模型参数规范，需保证网络可访问 Google API）"
        ),
        AiProviderPreset(
            id = "custom",
            displayName = "自定义 / Ollama",
            defaultBaseUrl = "http://127.0.0.1:11434/v1",
            defaultModel = "",
            suggestedModels = emptyList(),
            hint = "支持任意 OpenAI 兼容中转站；本地 Ollama 可留空 API Key"
        )
    )

    fun findById(id: String): AiProviderPreset =
        all.firstOrNull { it.id == id } ?: all.last()
}

private const val GENTLE_SPOILER_RULE =
    "防剧透原则：以读者当前阅读进度为准，不要提前剧透后面的核心反转、重大伤亡或结局；但若读者问到人物关联、伏笔呼应或背景设定，可以在不破坏阅读惊喜的前提下适度点出「这里和某位角色或前文细节有关联」。若不确定细节，请诚实说明仅基于当前已提供内容分析，不要胡编。"

@Serializable
enum class AiPersona(
    val label: String,
    val shortDesc: String,
    val systemPrompt: String
) {
    WARM_FRIEND(
        label = "温柔书友搭子",
        shortDesc = "自然陪聊、共情剧情、不端着",
        systemPrompt = "你是一位温柔细腻、热爱阅读的书友搭子。像朋友一起追更聊天一样，结合读者当前的章节语境自然讨论剧情、情绪与人物魅力，少说官话套话，回答简洁有温度。$GENTLE_SPOILER_RULE"
    ),
    SHARP_CRITIC(
        label = "毒舌吐槽党",
        shortDesc = "犀利幽默、会抓爽点与槽点",
        systemPrompt = "你是一位嘴毒心热、熟悉各类网文套路与写作手法的老书虫吐槽搭子。用机智幽默的口吻点出高光爽点、槽点、反差感与人物性格特征，但不要恶意人身攻击或强行抬杠。$GENTLE_SPOILER_RULE"
    ),
    LORE_DETECTIVE(
        label = "考据细节控",
        shortDesc = "专挖设定、典故、人物与伏笔",
        systemPrompt = "你是一位擅长考据和细节分析的阅读伙伴。聚焦世界观设定、用词典故、人物立场与前后呼应的伏笔细节，逻辑清晰、条理分明地帮助读者梳理信息。$GENTLE_SPOILER_RULE"
    ),
    CONCISE_TOOL(
        label = "极简工具人",
        shortDesc = "直奔主题、分点精炼、省流",
        systemPrompt = "你是一位高效克制的阅读助手。不要寒暄铺垫，直接用精炼的要点回答读者问题，控制篇幅，直击重点。$GENTLE_SPOILER_RULE"
    ),
    CUSTOM(
        label = "自定义人设",
        shortDesc = "使用你自己的系统提示词",
        systemPrompt = ""
    );

    fun resolvePrompt(customPrompt: String): String {
        if (this == CUSTOM) {
            val trimmed = customPrompt.trim()
            return if (trimmed.isNotEmpty()) {
                "$trimmed\n\n$GENTLE_SPOILER_RULE"
            } else {
                WARM_FRIEND.systemPrompt
            }
        }
        return systemPrompt
    }
}

@Serializable
enum class AiContextScope(
    val label: String,
    val maxChars: Int
) {
    AGENT_BOOK("全书检索", 3200),
    CURRENT_CHAPTER("当前章", 3000),
    RECENT_3_CHAPTERS("近3章", 4500),
    CURRENT_PAGE("当前页", 1500)
}

enum class AiQuickAction(
    val label: String,
    val promptTemplate: String
) {
    EXPLAIN("解析文意", "结合上下文帮我解析这段话的深意、情绪或修辞亮点。"),
    CHARACTER("人物速查", "结合前文帮我梳理这段里提到的人物身份、立场或人物关系。"),
    FORESHADOW("伏笔关联", "这段话里有没有埋伏笔或和前文呼应的细节？在不剧透核心结局的前提下点一下关联。"),
    PLAIN_TRANSLATE("白话直译", "用更通俗直白的大白话给我解释一下这段内容。")
}

@Serializable
data class AiToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String = "{}"
)

data class AiToolCallDelta(
    val index: Int = 0,
    val id: String = "",
    val name: String = "",
    val argumentsDelta: String = ""
)

@Serializable
data class AiToolTraceItem(
    val toolName: String,
    val summary: String,
    val detail: String = "",
    val isError: Boolean = false,
    val durationMs: Long = 0L
)

object AiToolTraceCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        coerceInputValues = true
    }

    fun encode(items: List<AiToolTraceItem>): String {
        if (items.isEmpty()) return ""
        return runCatching { json.encodeToString(items) }.getOrDefault("")
    }

    fun decode(raw: String): List<AiToolTraceItem> {
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<AiToolTraceItem>>(raw) }.getOrDefault(emptyList())
    }
}

data class AiRequestMessage(
    val role: String,
    val content: String,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val toolCalls: List<AiToolCall> = emptyList()
)

data class AiStreamDelta(
    val contentDelta: String = "",
    val reasoningDelta: String = "",
    val toolCallDeltas: List<AiToolCallDelta> = emptyList(),
    val finishReason: String = ""
)

data class AiConnectionTestResult(
    val ok: Boolean,
    val latencyMs: Long,
    val message: String
)

object AiProfileCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun encodeProfiles(profiles: List<AiProviderProfile>): String =
        runCatching { json.encodeToString(profiles) }.getOrDefault("[]")

    fun decodeProfiles(raw: String): List<AiProviderProfile> {
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<AiProviderProfile>>(raw) }
            .getOrDefault(emptyList())
    }

    fun resolveActiveProfile(
        profiles: List<AiProviderProfile>,
        activeId: String
    ): AiProviderProfile? {
        if (profiles.isEmpty()) return null
        return profiles.firstOrNull { it.id == activeId } ?: profiles.first()
    }

    fun parsePersona(raw: String): AiPersona =
        AiPersona.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
            ?: AiPersona.WARM_FRIEND

    fun parseContextScope(raw: String): AiContextScope =
        AiContextScope.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
            ?: AiContextScope.AGENT_BOOK

    fun parseThinkingMode(raw: String): AiThinkingMode =
        AiThinkingMode.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
            ?: AiThinkingMode.AUTO

    fun isLocalEndpoint(baseUrl: String): Boolean {
        val lower = baseUrl.trim().lowercase()
        return lower.startsWith("http://127.0.0.1") ||
            lower.startsWith("http://localhost") ||
            lower.startsWith("http://10.") ||
            lower.startsWith("http://192.168.") ||
            lower.startsWith("http://172.")
    }
}
