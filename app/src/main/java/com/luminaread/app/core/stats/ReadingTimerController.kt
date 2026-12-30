package com.luminaread.app.core.stats

import com.luminaread.app.core.model.BookReadingStat
import com.luminaread.app.core.model.DailyReadingStat
import com.luminaread.app.core.model.ReadingStatsSummary
import com.luminaread.app.data.db.ReadingSessionDao
import com.luminaread.app.data.db.ReadingSessionEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.min

/**
 * 防虚记活跃阅读时长追踪器。
 *
 * 规则：
 * 1. 仅在阅读页前台可见 (`isForeground == true`) 且距上次交互 `< 180_000L` ms 时累计活跃秒数；
 * 2. 切后台 / 息屏 / 失焦立即暂停并刷盘；
 * 3. 每累计 15 秒自动增量刷盘；
 * 4. 跨午夜（00:00）自动按本地时区日期拆分为两条 `ReadingSessionEntity`。
 */
class ReadingTimerController(
    private val sessionDao: ReadingSessionDao,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val flushScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val bookExists: suspend (String) -> Boolean = { true },
    private val onSessionPersisted: suspend (bookId: String, durationSeconds: Long, endedAt: Long) -> Unit = { _, _, _ -> }
) {
    private val stateLock = Any()
    private val flushMutex = Mutex()
    private val dayFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val mutationCounter = java.util.concurrent.atomic.AtomicLong(0L)

    /** 每次有新阅读记录真实落库时递增，供统计页精确判断缓存是否仍新鲜。 */
    val mutationVersion: Long get() = mutationCounter.get()

    /** 云同步/本地备份导入外部 reading_sessions 后通知统计缓存失效。 */
    fun notifyExternalMutation() {
        mutationCounter.incrementAndGet()
    }

    private data class PendingSnapshot(
        val bookId: String,
        val startMs: Long,
        val endMs: Long,
        val durationSeconds: Int,
        val charsRead: Int,
        val pagesTurned: Int
    )

    private var activeBookId: String? = null
    private var isForeground: Boolean = false
    private var lastInteractionMs: Long = 0L
    private var lastTickMs: Long = 0L

    private var pendingBookId: String? = null
    private var pendingStartMs: Long = 0L
    private var pendingEndMs: Long = 0L
    private var pendingActiveSeconds: Int = 0
    private var pendingCharsRead: Int = 0
    private var pendingPagesTurned: Int = 0

    private val queuedSnapshots = ArrayDeque<PendingSnapshot>()

    /**
     * 打开或切换书籍；如前一本有未落盘活跃时长，会入队并异步刷盘。
     */
    fun onBookOpened(bookId: String, nowMs: Long = clockMs()) {
        val needsAsyncFlush = synchronized(stateLock) {
            var queued = false
            if (activeBookId != null && activeBookId != bookId) {
                if (isForeground) {
                    accumulateLocked(nowMs)
                }
                queued = enqueueCurrentPendingLocked()
            }
            activeBookId = bookId
            isForeground = true
            lastInteractionMs = nowMs
            lastTickMs = nowMs
            queued
        }
        if (needsAsyncFlush) {
            flushScope.launch { drainQueue() }
        }
    }

    fun onInteraction(nowMs: Long = clockMs()) {
        synchronized(stateLock) {
            if (activeBookId == null) return
            lastInteractionMs = nowMs
            if (lastTickMs == 0L) {
                lastTickMs = nowMs
            }
        }
    }

    fun recordPageTurn(charsOnPage: Int = 0, nowMs: Long = clockMs()) {
        synchronized(stateLock) {
            if (activeBookId == null) return
            lastInteractionMs = nowMs
            if (charsOnPage > 0) {
                pendingCharsRead += charsOnPage
            }
            pendingPagesTurned += 1
        }
    }

    /**
     * 切换前后台状态；切后台时立即结算最后一段活跃时长、暂停计时并异步刷盘。
     */
    fun onForegroundChanged(isForeground: Boolean, nowMs: Long = clockMs()) {
        val needsAsyncFlush = synchronized(stateLock) {
            if (isForeground) {
                this.isForeground = true
                lastInteractionMs = nowMs
                lastTickMs = nowMs
                false
            } else {
                accumulateLocked(nowMs)
                this.isForeground = false
                lastTickMs = 0L
                enqueueCurrentPendingLocked()
            }
        }
        if (needsAsyncFlush) {
            flushScope.launch { drainQueue() }
        }
    }

    suspend fun tick(nowMs: Long = clockMs()) {
        val shouldFlush = synchronized(stateLock) {
            accumulateLocked(nowMs)
            if (pendingActiveSeconds >= AUTO_FLUSH_INTERVAL_SECONDS || queuedSnapshots.isNotEmpty()) {
                enqueueCurrentPendingLocked() || queuedSnapshots.isNotEmpty()
            } else {
                false
            }
        }
        if (shouldFlush) {
            drainQueue()
        }
    }

    suspend fun flush(nowMs: Long = clockMs()) {
        synchronized(stateLock) {
            if (isForeground) {
                accumulateLocked(nowMs)
            }
            enqueueCurrentPendingLocked()
        }
        drainQueue()
    }

    private fun accumulateLocked(nowMs: Long) {
        val bookId = activeBookId ?: return
        if (!isForeground) {
            lastTickMs = nowMs
            return
        }
        if (lastTickMs <= 0L || nowMs <= lastTickMs) {
            lastTickMs = nowMs
            return
        }

        // 计算 [lastTickMs, nowMs] 与活跃窗口 [0, lastInteractionMs + IDLE_TIMEOUT_MS] 的交集
        val activeDeadlineMs = lastInteractionMs + IDLE_TIMEOUT_MS
        val effectiveStart = lastTickMs
        val effectiveEnd = min(nowMs, activeDeadlineMs)

        if (effectiveEnd <= effectiveStart) {
            lastTickMs = nowMs
            return
        }

        val deltaSeconds = ((effectiveEnd - effectiveStart) / 1000L).toInt()
        if (deltaSeconds <= 0) {
            // 仅当已超出活跃窗口时推进时间戳；仍在活跃期内保留亚秒余数避免快速连续翻页丢时长
            if (nowMs > activeDeadlineMs) {
                lastTickMs = nowMs
            }
            return
        }
        // 按整秒推进 lastTickMs，保留不足 1 秒的余数在下次 tick 合并累计
        lastTickMs = if (nowMs > activeDeadlineMs) nowMs else effectiveStart + deltaSeconds * 1000L

        if (pendingBookId == null) {
            pendingBookId = bookId
            pendingStartMs = effectiveStart
        }
        pendingEndMs = effectiveStart + deltaSeconds * 1000L
        pendingActiveSeconds += deltaSeconds
    }

    private fun enqueueCurrentPendingLocked(): Boolean {
        val bookId = pendingBookId ?: return false
        val totalSeconds = pendingActiveSeconds
        val startMs = pendingStartMs
        val endMs = max(pendingEndMs, startMs + totalSeconds * 1000L)
        val chars = pendingCharsRead
        val pages = pendingPagesTurned

        pendingBookId = null
        pendingStartMs = 0L
        pendingEndMs = 0L
        pendingActiveSeconds = 0
        pendingCharsRead = 0
        pendingPagesTurned = 0

        if (totalSeconds <= 0) return false
        queuedSnapshots.addLast(
            PendingSnapshot(
                bookId = bookId,
                startMs = startMs,
                endMs = endMs,
                durationSeconds = totalSeconds,
                charsRead = chars,
                pagesTurned = pages
            )
        )
        return true
    }

    private suspend fun drainQueue() = flushMutex.withLock {
        while (true) {
            val snap = synchronized(stateLock) {
                if (queuedSnapshots.isEmpty()) null else queuedSnapshots.removeFirst()
            } ?: break

            // reading_sessions 已独立保留历史统计（无外键级联删除），即使书已移除仍可安全入库；仅当书仍在库时累加 books.totalReadSeconds
            val exists = runCatching { bookExists(snap.bookId) }.getOrDefault(false)
            val segments = splitByLocalMidnight(
                startMs = snap.startMs,
                endMs = snap.endMs,
                totalSeconds = snap.durationSeconds,
                totalChars = snap.charsRead,
                totalPages = snap.pagesTurned
            )
            for (seg in segments) {
                runCatching {
                    sessionDao.insert(
                        ReadingSessionEntity(
                            bookId = snap.bookId,
                            dateEpochDay = seg.dateEpochDay,
                            startedAt = seg.startedAt,
                            endedAt = seg.endedAt,
                            durationSeconds = seg.durationSeconds,
                            charsRead = seg.charsRead,
                            pagesTurned = seg.pagesTurned
                        )
                    )
                    if (exists) {
                        runCatching { onSessionPersisted(snap.bookId, seg.durationSeconds.toLong(), seg.endedAt) }
                    }
                    mutationCounter.incrementAndGet()
                }
            }
        }
    }

    private data class SessionSegment(
        val dateEpochDay: Long,
        val startedAt: Long,
        val endedAt: Long,
        val durationSeconds: Int,
        val charsRead: Int,
        val pagesTurned: Int
    )

    private fun splitByLocalMidnight(
        startMs: Long,
        endMs: Long,
        totalSeconds: Int,
        totalChars: Int,
        totalPages: Int
    ): List<SessionSegment> {
        val startDate = Instant.ofEpochMilli(startMs).atZone(zoneId).toLocalDate()
        val endDate = Instant.ofEpochMilli(endMs).atZone(zoneId).toLocalDate()
        if (startDate == endDate) {
            return listOf(
                SessionSegment(
                    dateEpochDay = startDate.toEpochDay(),
                    startedAt = startMs,
                    endedAt = endMs,
                    durationSeconds = totalSeconds,
                    charsRead = totalChars,
                    pagesTurned = totalPages
                )
            )
        }

        val totalSpanMs = max(1L, endMs - startMs)
        val result = mutableListOf<SessionSegment>()
        var currentDay = startDate
        var segStart = startMs
        var assignedSeconds = 0
        var assignedChars = 0
        var assignedPages = 0

        while (currentDay <= endDate) {
            val nextMidnightMs = currentDay.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val segEnd = min(endMs, nextMidnightMs)
            val isLast = currentDay == endDate || segEnd >= endMs
            val segSpanMs = max(0L, segEnd - segStart)

            val segSeconds = if (isLast) {
                (totalSeconds - assignedSeconds).coerceAtLeast(0)
            } else {
                ((totalSeconds * segSpanMs) / totalSpanMs).toInt().coerceIn(0, totalSeconds - assignedSeconds)
            }
            val segChars = if (isLast) {
                (totalChars - assignedChars).coerceAtLeast(0)
            } else {
                ((totalChars * segSpanMs) / totalSpanMs).toInt().coerceIn(0, totalChars - assignedChars)
            }
            val segPages = if (isLast) {
                (totalPages - assignedPages).coerceAtLeast(0)
            } else {
                ((totalPages * segSpanMs) / totalSpanMs).toInt().coerceIn(0, totalPages - assignedPages)
            }

            if (segSeconds > 0 || segChars > 0) {
                result.add(
                    SessionSegment(
                        dateEpochDay = currentDay.toEpochDay(),
                        startedAt = segStart,
                        endedAt = max(segEnd, segStart + segSeconds * 1000L),
                        durationSeconds = segSeconds,
                        charsRead = segChars,
                        pagesTurned = segPages
                    )
                )
            }
            assignedSeconds += segSeconds
            assignedChars += segChars
            assignedPages += segPages
            segStart = nextMidnightMs
            currentDay = currentDay.plusDays(1)
        }
        return result
    }

    suspend fun getStatsSummary(
        bookTitles: Map<String, String> = emptyMap(),
        bookAuthors: Map<String, String> = emptyMap(),
        bookCovers: Map<String, String?> = emptyMap(),
        bookProgress: Map<String, Float> = emptyMap(),
        finishedBookIds: Set<String> = emptySet(),
        remainingCharsForCurrentBook: Long? = null
    ): ReadingStatsSummary {
        val today = Instant.ofEpochMilli(clockMs()).atZone(zoneId).toLocalDate()
        val todayEpoch = today.toEpochDay()
        val todaySeconds = sessionDao.getTotalSecondsForDay(todayEpoch)
        val totalSeconds = sessionDao.getTotalSecondsAll()
        val totalChars = sessionDao.getTotalCharsAll()
        val activeDays = sessionDao.getActiveDaysDesc(minSeconds = 60)
        val streak = calculateStreak(todayEpoch, activeDays)

        val heatmapStart = today.minusDays(111).toEpochDay()
        val sessions = sessionDao.getSince(heatmapStart)
        val byDaySeconds = mutableMapOf<Long, Int>()
        val byDayChars = mutableMapOf<Long, Int>()
        for (s in sessions) {
            byDaySeconds[s.dateEpochDay] = (byDaySeconds[s.dateEpochDay] ?: 0) + s.durationSeconds
            byDayChars[s.dateEpochDay] = (byDayChars[s.dateEpochDay] ?: 0) + s.charsRead
        }

        val weekly = (6 downTo 0).map { offset ->
            val day = today.minusDays(offset.toLong())
            val epoch = day.toEpochDay()
            DailyReadingStat(
                dateEpochDay = epoch,
                dateLabel = day.format(dayFormatter),
                durationMinutes = ((byDaySeconds[epoch] ?: 0) / 60),
                charsRead = byDayChars[epoch] ?: 0
            )
        }

        val heatmap = (111 downTo 0).map { offset ->
            val day = today.minusDays(offset.toLong())
            val epoch = day.toEpochDay()
            DailyReadingStat(
                dateEpochDay = epoch,
                dateLabel = day.format(dayFormatter),
                durationMinutes = ((byDaySeconds[epoch] ?: 0) / 60),
                charsRead = byDayChars[epoch] ?: 0
            )
        }

        val allSessions = sessionDao.getAll()
        val byBookSeconds = mutableMapOf<String, Long>()
        val byBookLastRead = mutableMapOf<String, Long>()
        for (s in allSessions) {
            byBookSeconds[s.bookId] = (byBookSeconds[s.bookId] ?: 0L) + s.durationSeconds
            val prev = byBookLastRead[s.bookId] ?: 0L
            if (s.endedAt > prev) byBookLastRead[s.bookId] = s.endedAt
        }
        val filterToKnownShelf = bookTitles.isNotEmpty()
        val topBooks = byBookSeconds.entries
            .asSequence()
            .filter { !filterToKnownShelf || it.key in bookTitles }
            .sortedByDescending { it.value }
            .take(10)
            .map { (bookId, secs) ->
                BookReadingStat(
                    bookId = bookId,
                    title = bookTitles[bookId] ?: bookId,
                    author = bookAuthors[bookId].orEmpty(),
                    coverPath = bookCovers[bookId],
                    totalMinutes = (secs / 60L).toInt(),
                    progress = bookProgress[bookId] ?: 0f,
                    lastReadAt = byBookLastRead[bookId] ?: 0L
                )
            }
            .toList()

        val totalMinutes = (totalSeconds / 60L).toInt()
        // 纯文字平均读速：仅按 charsRead > 0 的文字阅读会话计算分母，避免漫画/听书时长稀释真实读速
        val textReadSeconds = runCatching { sessionDao.getTotalTextReadSecondsAll() }.getOrDefault(0L)
        val effectiveSecs = if (textReadSeconds > 0L) textReadSeconds else 0L
        val avgCpm = if (effectiveSecs >= 30L && totalChars > 0) {
            ((totalChars * 60L) / effectiveSecs).toInt().coerceIn(1, 3000)
        } else 0
        val estimatedRemain = if (remainingCharsForCurrentBook != null && avgCpm > 0) {
            (remainingCharsForCurrentBook / avgCpm).toInt().coerceAtLeast(1)
        } else null

        val finishedCount = (bookProgress.filterValues { it >= 0.995f }.keys + finishedBookIds).size

        return ReadingStatsSummary(
            todayMinutes = (todaySeconds / 60L).toInt(),
            streakDays = streak,
            totalMinutes = totalMinutes,
            totalBooksFinished = finishedCount,
            totalCharsRead = totalChars,
            avgCharsPerMinute = avgCpm,
            estimatedRemainingMinutes = estimatedRemain,
            weeklyDailyMinutes = weekly,
            bookHeatmap = heatmap,
            topBooks = topBooks
        )
    }

    private fun calculateStreak(todayEpoch: Long, activeDaysDesc: List<Long>): Int {
        if (activeDaysDesc.isEmpty()) return 0
        val activeSet = activeDaysDesc.toHashSet()
        var cursor = if (activeSet.contains(todayEpoch)) todayEpoch else todayEpoch - 1
        var streak = 0
        while (activeSet.contains(cursor)) {
            streak++
            cursor--
        }
        return streak
    }

    companion object {
        const val IDLE_TIMEOUT_MS = 180_000L
        const val AUTO_FLUSH_INTERVAL_SECONDS = 15

        fun formatEpochDay(epochDay: Long): String =
            LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    }
}
