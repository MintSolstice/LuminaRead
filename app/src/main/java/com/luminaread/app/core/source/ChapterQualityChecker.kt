package com.luminaread.app.core.source

data class ChapterQualityVerdict(
    val isHealthy: Boolean,
    val reason: String? = null
)

/**
 * 在线章节正文质量体检器（纯 JVM 可单测）：
 * 识别空内容、超短残缺章、防盗占位文案、反爬报错页与严重乱码，
 * 供多源无感自愈与通用正文密度提取兜底统一判定。
 */
object ChapterQualityChecker {

    private const val MIN_NORMAL_CONTENT_LENGTH = 80
    private const val MAX_REPLACEMENT_CHAR_COUNT = 4
    private const val MAX_REPLACEMENT_CHAR_RATIO = 0.05

    private val SHORT_TITLE_EXEMPT_KEYWORDS = listOf(
        "楔子", "序", "前言", "后记", "番外", "通知", "请假", "感言", "说明", "单章", "尾声"
    )

    private val BOILERPLATE_PATTERNS = listOf(
        "正在手打中",
        "请稍后刷新",
        "防盗章节",
        "请订阅正版",
        "本章内容正在更新",
        "404 not found",
        "502 bad gateway",
        "access denied",
        "checking your browser",
        "please enable javascript",
        "该章节已被屏蔽"
    )

    fun evaluate(title: String, content: String): ChapterQualityVerdict {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            return ChapterQualityVerdict(isHealthy = false, reason = "正文为空")
        }

        val lower = trimmed.lowercase()
        val matchedBoilerplate = BOILERPLATE_PATTERNS.firstOrNull { lower.contains(it) }
        if (matchedBoilerplate != null) {
            return ChapterQualityVerdict(
                isHealthy = false,
                reason = "疑似防盗/报错占位：$matchedBoilerplate"
            )
        }

        val replacementCount = trimmed.count { it == '\uFFFD' }
        val replacementRatio = replacementCount.toDouble() / trimmed.length.toDouble()
        if (replacementCount >= MAX_REPLACEMENT_CHAR_COUNT || replacementRatio > MAX_REPLACEMENT_CHAR_RATIO) {
            return ChapterQualityVerdict(
                isHealthy = false,
                reason = "疑似乱码（替换字符 $replacementCount 处）"
            )
        }

        val compactLength = trimmed.count { !it.isWhitespace() }
        val isExemptTitle = SHORT_TITLE_EXEMPT_KEYWORDS.any { title.contains(it) }
        if (compactLength < MIN_NORMAL_CONTENT_LENGTH && !isExemptTitle) {
            return ChapterQualityVerdict(
                isHealthy = false,
                reason = "正文过短（仅 $compactLength 字）"
            )
        }

        return ChapterQualityVerdict(isHealthy = true)
    }
}
