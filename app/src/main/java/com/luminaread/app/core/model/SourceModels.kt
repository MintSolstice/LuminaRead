package com.luminaread.app.core.model

import kotlinx.serialization.Serializable

@Serializable
data class BookSourceRule(
    val bookSourceUrl: String,
    val bookSourceName: String,
    val bookSourceGroup: String? = null,
    val bookSourceType: Int = 0,
    val bookSourceComment: String? = null,
    val enabled: Boolean = true,
    val enabledExplore: Boolean = true,
    val customOrder: Int = 0,
    val weight: Int = 0,
    val header: String? = null,
    val loginUrl: String? = null,
    val searchUrl: String? = null,
    val exploreUrl: String? = null,
    val ruleSearch: SearchRule? = null,
    val ruleExplore: ExploreRule? = null,
    val ruleBookInfo: BookInfoRule? = null,
    val ruleToc: TocRule? = null,
    val ruleContent: ContentRule? = null,
    val respondTime: Long = 180000L,
    val lastUpdateTime: Long = 0L,
    val enabledCookieJar: Boolean = false,
    val jsLib: String? = null,
    val loginHeader: String? = null,
    val variableComment: String? = null
)

/**
 * 书源轻量元数据投影（不含大体积 ruleJson），供列表展示、分组筛选、测速排序和搜书调度使用，
 * 避免 4,000+ 书源时在主线程或 Room CursorWindow 产生全量 JSON 解码风暴与 OOM。
 */
data class BookSourceSummary(
    val bookSourceUrl: String,
    val bookSourceName: String,
    val bookSourceGroup: String? = null,
    val bookSourceType: Int = 0,
    val enabled: Boolean = true,
    val enabledExplore: Boolean = true,
    val customOrder: Int = 0,
    val weight: Int = 0,
    val respondTime: Long = 180000L,
    val lastUpdateTime: Long = 0L,
    val requiresWebView: Boolean = false,
    val healthScore: Int = 0
)

@Serializable
data class SearchRule(
    val bookList: String? = null,
    val name: String? = null,
    val author: String? = null,
    val intro: String? = null,
    val kind: String? = null,
    val lastChapter: String? = null,
    val updateTime: String? = null,
    val bookUrl: String? = null,
    val coverUrl: String? = null,
    val wordCount: String? = null,
    val checkKeyWord: String? = null
)

@Serializable
data class ExploreRule(
    val bookList: String? = null,
    val name: String? = null,
    val author: String? = null,
    val intro: String? = null,
    val kind: String? = null,
    val lastChapter: String? = null,
    val updateTime: String? = null,
    val bookUrl: String? = null,
    val coverUrl: String? = null,
    val wordCount: String? = null
)

@Serializable
data class BookInfoRule(
    val init: String? = null,
    val name: String? = null,
    val author: String? = null,
    val intro: String? = null,
    val kind: String? = null,
    val lastChapter: String? = null,
    val updateTime: String? = null,
    val coverUrl: String? = null,
    val tocUrl: String? = null,
    val wordCount: String? = null,
    val canReName: String? = null
)

@Serializable
data class TocRule(
    val preUpdateJs: String? = null,
    val chapterList: String? = null,
    val chapterName: String? = null,
    val chapterUrl: String? = null,
    val formatJs: String? = null,
    val isVolume: String? = null,
    val isVip: String? = null,
    val isPay: String? = null,
    val updateTime: String? = null,
    val nextTocUrl: String? = null
)

@Serializable
data class ContentRule(
    val content: String? = null,
    val nextContentUrl: String? = null,
    val webJs: String? = null,
    val sourceRegex: String? = null,
    val replaceRegex: String? = null,
    val imageStyle: String? = null,
    val payAction: String? = null
)

@Serializable
data class OnlineBookItem(
    val sourceUrl: String,
    val sourceName: String,
    val bookUrl: String,
    val name: String,
    val author: String = "",
    val kind: String? = null,
    val latestChapter: String? = null,
    val intro: String? = null,
    val coverUrl: String? = null,
    val coverReferer: String? = null,
    val wordCount: String? = null,
    val tocUrl: String? = null,
    val bookSourceType: Int = 0,
    val alternateSources: List<OnlineBookItem> = emptyList(),
    val consensusCount: Int = 1,
    val consensusSourceNames: List<String> = emptyList()
)

@Serializable
data class OnlineChapterItem(
    val index: Int,
    val title: String,
    val url: String,
    val isVolume: Boolean = false,
    val isVip: Boolean = false,
    val isPay: Boolean = false,
    val updateInfo: String? = null,
    val overrideSourceUrl: String? = null,
    val overrideSourceName: String? = null,
    val overrideBookUrl: String? = null
)

data class SelfHealChapterResult(
    val content: String,
    val healedFromSourceName: String? = null,
    val usedDensityFallback: Boolean = false
)

@Serializable
data class OnlineBookDetail(
    val item: OnlineBookItem,
    val tocUrl: String? = null,
    val chapters: List<OnlineChapterItem> = emptyList(),
    val isHeuristicToc: Boolean = false,
    val diagnosticReason: String? = null,
    val tocIncomplete: Boolean = false
)

enum class SourceDiagStatus {
    PASS,
    WARN,
    FAIL,
    SKIPPED
}

data class SourceDiagStep(
    val stepName: String,
    val status: SourceDiagStatus,
    val elapsedMs: Long,
    val summary: String,
    val detail: String? = null
)

data class SourceDiagnosticReport(
    val sourceName: String,
    val sourceUrl: String,
    val mediaType: Int,
    val requiresWebView: Boolean,
    val steps: List<SourceDiagStep>,
    val conclusion: String
)
