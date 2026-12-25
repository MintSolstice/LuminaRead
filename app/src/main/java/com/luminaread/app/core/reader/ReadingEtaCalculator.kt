package com.luminaread.app.core.reader

import com.luminaread.app.core.model.TocItem
import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.HighlightEntity
import kotlin.math.roundToInt

/**
 * 本章剩余阅读时长（ETA）计算结果。
 */
data class ChapterEtaResult(
    val remainingChars: Int,
    val remainingMinutes: Int,
    val effectiveCharsPerMinute: Int,
    val displayText: String,
    val shortDisplayText: String
)

/**
 * 单章书签与批注/高亮聚合密度。
 */
data class ChapterAnnotationCount(
    val chapterIndex: Int,
    val bookmarkCount: Int = 0,
    val highlightCount: Int = 0
) {
    val totalCount: Int get() = bookmarkCount + highlightCount
    val hasAny: Boolean get() = totalCount > 0
}

/**
 * 纯 Kotlin 阅读时长估算（ETA）与目录笔记密度聚合工具（零查库、零 Android 依赖）。
 */
object ReadingEtaCalculator {

    const val DEFAULT_CHARS_PER_MINUTE = 420
    const val MIN_CHARS_PER_MINUTE = 150
    const val MAX_CHARS_PER_MINUTE = 1200

    /**
     * 解析并钳制有效阅读速度（字/分）：
     * 优先取用户真实统计读速，未统计或无效时使用 [fallbackSpeed]（默认 420 字/分），
     * 最终统一钳制在 [150..1200] 字/分合理区间。
     */
    fun resolveReadingSpeed(
        avgCharsPerMinute: Int? = null,
        fallbackSpeed: Int = DEFAULT_CHARS_PER_MINUTE
    ): Int {
        val raw = if (avgCharsPerMinute != null && avgCharsPerMinute > 0) {
            avgCharsPerMinute
        } else {
            fallbackSpeed
        }
        return raw.coerceIn(MIN_CHARS_PER_MINUTE, MAX_CHARS_PER_MINUTE)
    }

    /**
     * 计算当前章节剩余字数与剩余阅读时长：
     * - 优先使用精确字符偏移 [currentCharOffset]；
     * - 若字符偏移为 0 但处于分页模式且已翻至后续页，按页进度估算剩余字数；
     * - 若已处于末页（或剩余不足 1 分钟）则输出简洁的 `本章剩 < 1 分钟`；
     * - 空章（[chapterTotalChars] <= 0）返回空文案，避免无效占位。
     */
    fun calculateChapterEta(
        chapterTotalChars: Int,
        currentCharOffset: Int,
        charsPerMinute: Int? = null,
        currentPageIndex: Int? = null,
        totalPagesInChapter: Int? = null
    ): ChapterEtaResult {
        val speed = resolveReadingSpeed(charsPerMinute)
        if (chapterTotalChars <= 0) {
            return ChapterEtaResult(
                remainingChars = 0,
                remainingMinutes = 0,
                effectiveCharsPerMinute = speed,
                displayText = "",
                shortDisplayText = ""
            )
        }

        val clampedOffset = currentCharOffset.coerceIn(0, chapterTotalChars)
        val hasValidPaging = currentPageIndex != null && totalPagesInChapter != null && totalPagesInChapter > 0
        val isLastPage = hasValidPaging && currentPageIndex >= totalPagesInChapter - 1

        val remainingChars = when {
            clampedOffset >= chapterTotalChars -> 0
            clampedOffset == 0 && hasValidPaging && currentPageIndex > 0 && totalPagesInChapter > 1 -> {
                val pageRatio = (currentPageIndex.toFloat() / totalPagesInChapter.toFloat()).coerceIn(0f, 1f)
                (chapterTotalChars * (1f - pageRatio)).roundToInt().coerceAtLeast(0)
            }
            else -> (chapterTotalChars - clampedOffset).coerceAtLeast(0)
        }

        val rawMinutes = remainingChars.toFloat() / speed.toFloat()
        val displayMinutes = if (remainingChars <= 0 || rawMinutes < 1f || (isLastPage && rawMinutes < 1.35f)) {
            0
        } else {
            rawMinutes.roundToInt().coerceAtLeast(1)
        }

        return ChapterEtaResult(
            remainingChars = remainingChars,
            remainingMinutes = displayMinutes,
            effectiveCharsPerMinute = speed,
            displayText = formatChapterEtaText(displayMinutes),
            shortDisplayText = formatShortEtaText(displayMinutes)
        )
    }

    /**
     * 格式化全书目标章或剩余时长中文文案。
     */
    fun formatChapterEtaText(minutes: Int): String {
        return when {
            minutes <= 0 -> "本章剩 < 1 分钟"
            minutes < 60 -> "本章剩约 $minutes 分钟"
            else -> {
                val hours = minutes / 60
                val remMins = minutes % 60
                if (remMins == 0) "本章剩约 ${hours} 小时"
                else "本章剩约 ${hours} 小时 ${remMins} 分"
            }
        }
    }

    fun formatShortEtaText(minutes: Int): String {
        return when {
            minutes <= 0 -> "< 1 分钟"
            minutes < 60 -> "约 $minutes 分钟"
            else -> {
                val hours = minutes / 60
                val remMins = minutes % 60
                if (remMins == 0) "约 ${hours} 小时"
                else "约 ${hours}h${remMins}m"
            }
        }
    }

    /**
     * 估算全书剩余阅读分钟数（用于拖动全书进度条时的轻量展示）。
     */
    fun estimateBookRemainingMinutes(
        totalBookChars: Long,
        progress: Float,
        charsPerMinute: Int? = null
    ): Int {
        if (totalBookChars <= 0L) return 0
        val speed = resolveReadingSpeed(charsPerMinute)
        val clampedProgress = progress.coerceIn(0f, 1f)
        val remainChars = (totalBookChars * (1f - clampedProgress)).coerceAtLeast(0f)
        if (remainChars <= 0f) return 0
        return (remainChars / speed.toFloat()).roundToInt().coerceAtLeast(1)
    }

    /**
     * 纯函数聚合每章书签数与高亮/批注数，供目录密度徽章与过滤胶囊零查库复用。
     */
    fun buildChapterAnnotationCounts(
        bookmarks: List<BookmarkEntity>,
        highlights: List<HighlightEntity>
    ): Map<Int, ChapterAnnotationCount> {
        if (bookmarks.isEmpty() && highlights.isEmpty()) return emptyMap()
        val bookmarkMap = HashMap<Int, Int>()
        for (bm in bookmarks) {
            if (bm.chapterIndex >= 0) {
                bookmarkMap[bm.chapterIndex] = (bookmarkMap[bm.chapterIndex] ?: 0) + 1
            }
        }
        val highlightMap = HashMap<Int, Int>()
        for (hl in highlights) {
            if (hl.chapterIndex >= 0) {
                highlightMap[hl.chapterIndex] = (highlightMap[hl.chapterIndex] ?: 0) + 1
            }
        }
        val allChapters = LinkedHashSet<Int>(bookmarkMap.size + highlightMap.size).apply {
            addAll(bookmarkMap.keys)
            addAll(highlightMap.keys)
        }
        val result = LinkedHashMap<Int, ChapterAnnotationCount>(allChapters.size)
        for (chIdx in allChapters.sorted()) {
            val bCount = bookmarkMap[chIdx] ?: 0
            val hCount = highlightMap[chIdx] ?: 0
            if (bCount > 0 || hCount > 0) {
                result[chIdx] = ChapterAnnotationCount(
                    chapterIndex = chIdx,
                    bookmarkCount = bCount,
                    highlightCount = hCount
                )
            }
        }
        return result
    }

    /**
     * 按笔记密度递归过滤多级目录树：仅保留有书签/批注的章节及其必要父分卷节点。
     */
    fun filterTocByAnnotations(
        roots: List<TocItem>,
        counts: Map<Int, ChapterAnnotationCount>
    ): List<TocItem> {
        if (counts.isEmpty() || roots.isEmpty()) return emptyList()
        fun filterNode(item: TocItem): TocItem? {
            if (item.children.isEmpty()) {
                return if (counts[item.chapterIndex]?.hasAny == true) item else null
            }
            val filteredChildren = item.children.mapNotNull(::filterNode)
            val selfAnnotated = counts[item.chapterIndex]?.hasAny == true
            return when {
                filteredChildren.isNotEmpty() -> item.copy(children = filteredChildren)
                selfAnnotated -> item.copy(children = emptyList())
                else -> null
            }
        }
        return roots.mapNotNull(::filterNode)
    }
}
