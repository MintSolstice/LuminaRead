package com.luminaread.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminaread.app.core.model.DailyReadingStat
import com.luminaread.app.core.model.ReadingStatsSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * 纯函数：按基准日期补齐连续 [dayCount] 天阅读记录（供 IO 线程预计算与 JVM 单元测试复用）。
 */
internal fun buildPaddedDailyReadingStats(
    summary: ReadingStatsSummary,
    today: LocalDate,
    dayCount: Int
): List<DailyReadingStat> {
    if (dayCount <= 0) return emptyList()
    val merged = (summary.bookHeatmap + summary.weeklyDailyMinutes)
        .associateBy { it.dateEpochDay }
    return ((dayCount - 1) downTo 0).map { offset ->
        val day = today.minusDays(offset.toLong())
        val epoch = day.toEpochDay()
        merged[epoch] ?: DailyReadingStat(
            dateEpochDay = epoch,
            dateLabel = "${day.monthValue}/${day.dayOfMonth}",
            durationMinutes = 0,
            charsRead = 0
        )
    }
}

class StatsViewModel(
    private val services: AppServices
) : ViewModel() {

    private val bookDao = services.container.database.bookDao()
    private val readerPrefs = services.container.readerPreferences
    private val _uiState = MutableStateFlow(StatsUiState())
    val uiState: StateFlow<StatsUiState> = _uiState.asStateFlow()

    @Volatile
    private var lastFreshSignature: String? = null

    init {
        viewModelScope.launch {
            readerPrefs.globalConfigFlow.collect { cfg ->
                _uiState.update { it.copy(dailyGoalMinutes = cfg.dailyReadingGoalMinutes.coerceIn(5, 360)) }
            }
        }
    }

    fun updateDailyGoalMinutes(minutes: Int) {
        val safe = minutes.coerceIn(5, 360)
        viewModelScope.launch {
            readerPrefs.updateGlobalConfig { it.copy(dailyReadingGoalMinutes = safe) }
        }
    }

    fun refresh(force: Boolean = false) {
        viewModelScope.launch {
            val todayEpoch = LocalDate.now().toEpochDay()
            val prevState = _uiState.value
            val cachedSig = lastFreshSignature
            val computed = withContext(Dispatchers.IO) {
                services.readingTimerController.flush()
                val timerVer = services.readingTimerController.mutationVersion
                val books = bookDao.getAll()
                var bookFingerprint = books.size.toLong()
                for (b in books) {
                    bookFingerprint = 31L * bookFingerprint + b.bookId.hashCode()
                    bookFingerprint = 31L * bookFingerprint + b.title.hashCode()
                    bookFingerprint = 31L * bookFingerprint + (b.coverPath?.hashCode() ?: 0)
                    bookFingerprint = 31L * bookFingerprint + (b.overallProgress * 1000f).toInt()
                    bookFingerprint = 31L * bookFingerprint + (if (b.isFinished) 1L else 0L)
                    bookFingerprint = 31L * bookFingerprint + b.lastReadAt
                }
                val nextSig = "$timerVer|$bookFingerprint|$todayEpoch"
                if (!force && prevState.hasLoadedOnce && cachedSig == nextSig) {
                    return@withContext null
                }
                val bookMap = books.associateBy { it.bookId }
                val titleMap = books.associate { it.bookId to it.title }
                val authorMap = books.associate { it.bookId to it.author }
                val coverMap = books.associate { it.bookId to it.coverPath }
                val progressMap = books.associate { it.bookId to it.overallProgress }
                val finishedIds = books.filter { it.isFinished }.map { it.bookId }.toSet()
                val rawSummary = services.readingTimerController.getStatsSummary(
                    bookTitles = titleMap,
                    bookAuthors = authorMap,
                    bookCovers = coverMap,
                    bookProgress = progressMap,
                    finishedBookIds = finishedIds
                )
                val cleanTopBooks = rawSummary.topBooks.mapNotNull { item ->
                    val book = bookMap[item.bookId] ?: return@mapNotNull null
                    val safeTitle = book.title.trim()
                    if (safeTitle.isEmpty() || RAW_BOOK_ID_RE.matches(safeTitle)) {
                        return@mapNotNull null
                    }
                    item.copy(
                        title = safeTitle,
                        author = book.author,
                        coverPath = book.coverPath,
                        progress = book.overallProgress
                    )
                }
                val finalSummary = rawSummary.copy(topBooks = cleanTopBooks)
                val today = LocalDate.now()
                // 直接汇总近 7 日总秒数再折算分钟，避免单日不足 1 分钟截断导致“总计有分钟、近 7 日为 0”
                val recent7DaySeconds = services.container.database.readingSessionDao()
                    .getSince(today.minusDays(6).toEpochDay())
                    .sumOf { it.durationSeconds.toLong() }
                val weekMins = (recent7DaySeconds / 60L).toInt()
                    .coerceAtLeast(finalSummary.weeklyDailyMinutes.takeLast(7).sumOf { it.durationMinutes })
                val days30 = buildPaddedDailyReadingStats(finalSummary, today, 30)
                val days112 = buildPaddedDailyReadingStats(finalSummary, today, 112)
                lastFreshSignature = nextSig
                ComputedStatsSnapshot(
                    summary = finalSummary,
                    bookMap = bookMap,
                    weekMinutes = weekMins,
                    last30Days = days30,
                    last112Days = days112
                )
            }
            if (computed != null) {
                _uiState.update {
                    it.copy(
                        summary = computed.summary,
                        bookProgressMap = computed.bookMap,
                        weekMinutes = computed.weekMinutes,
                        last30Days = computed.last30Days,
                        last112Days = computed.last112Days,
                        hasLoadedOnce = true,
                        isLoading = false
                    )
                }
            }
        }
    }

    private data class ComputedStatsSnapshot(
        val summary: ReadingStatsSummary,
        val bookMap: Map<String, com.luminaread.app.data.db.BookEntity>,
        val weekMinutes: Int,
        val last30Days: List<DailyReadingStat>,
        val last112Days: List<DailyReadingStat>
    )

    companion object {
        private val RAW_BOOK_ID_RE = Regex("^(?:online|local)_[0-9a-fA-F]{8,}$")
    }
}
