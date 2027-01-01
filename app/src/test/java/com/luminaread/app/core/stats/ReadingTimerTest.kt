package com.luminaread.app.core.stats

import com.luminaread.app.data.db.BookReadingAggregate
import com.luminaread.app.data.db.ReadingSessionDao
import com.luminaread.app.data.db.ReadingSessionEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ReadingTimerTest {

    private class FakeReadingSessionDao : ReadingSessionDao {
        val inserted = mutableListOf<ReadingSessionEntity>()
        private val flow = MutableStateFlow<List<ReadingSessionEntity>>(emptyList())

        override suspend fun insert(session: ReadingSessionEntity): Long = synchronized(inserted) {
            val saved = session.copy(id = (inserted.size + 1).toLong())
            inserted.add(saved)
            flow.value = inserted.toList()
            saved.id
        }

        override fun observeSince(startEpochDay: Long): Flow<List<ReadingSessionEntity>> = flow

        override suspend fun getSince(startEpochDay: Long): List<ReadingSessionEntity> = synchronized(inserted) {
            inserted.filter { it.dateEpochDay >= startEpochDay }
        }

        override suspend fun getForBookSince(bookId: String, startEpochDay: Long): List<ReadingSessionEntity> = synchronized(inserted) {
            inserted.filter { it.bookId == bookId && it.dateEpochDay >= startEpochDay }
        }

        override suspend fun getAll(): List<ReadingSessionEntity> = synchronized(inserted) { inserted.toList() }

        override suspend fun getTopBooksAggregate(limit: Int): List<BookReadingAggregate> = synchronized(inserted) {
            inserted.groupBy { it.bookId }
                .map { (bookId, list) ->
                    BookReadingAggregate(
                        bookId = bookId,
                        totalSeconds = list.sumOf { it.durationSeconds.toLong() },
                        lastEndedAt = list.maxOfOrNull { it.endedAt } ?: 0L
                    )
                }
                .sortedByDescending { it.totalSeconds }
                .take(limit)
        }

        override suspend fun getTotalSecondsForDay(epochDay: Long): Long = synchronized(inserted) {
            inserted.filter { it.dateEpochDay == epochDay }.sumOf { it.durationSeconds.toLong() }
        }

        override suspend fun getTotalSecondsAll(): Long = synchronized(inserted) {
            inserted.sumOf { it.durationSeconds.toLong() }
        }

        override suspend fun getTotalCharsAll(): Long = synchronized(inserted) {
            inserted.sumOf { it.charsRead.toLong() }
        }

        override suspend fun getTotalTextReadSecondsAll(): Long = synchronized(inserted) {
            inserted.filter { it.charsRead > 0 }.sumOf { it.durationSeconds.toLong() }
        }

        override suspend fun getActiveDaysDesc(minSeconds: Int): List<Long> = synchronized(inserted) {
            inserted.groupBy { it.dateEpochDay }
                .filterValues { list -> list.sumOf { it.durationSeconds } >= minSeconds }
                .keys
                .sortedDescending()
        }

        override suspend fun getTotalSecondsForBook(bookId: String): Long = synchronized(inserted) {
            inserted.filter { it.bookId == bookId }.sumOf { it.durationSeconds.toLong() }
        }

        override suspend fun getTotalCharsForBook(bookId: String): Long = synchronized(inserted) {
            inserted.filter { it.bookId == bookId }.sumOf { it.charsRead.toLong() }
        }

        override suspend fun migrateBookId(oldBookId: String, newBookId: String) = synchronized(inserted) {
            for (i in inserted.indices) {
                if (inserted[i].bookId == oldBookId) {
                    inserted[i] = inserted[i].copy(bookId = newBookId)
                }
            }
            flow.value = inserted.toList()
        }
    }

    @Test
    fun activeAccumulationIdleTimeoutAndBackgroundFlush() = runTest {
        val dao = FakeReadingSessionDao()
        var now = LocalDate.of(2026, 12, 20).atTime(10, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val controller = ReadingTimerController(dao, clockMs = { now }, zoneId = ZoneOffset.UTC)

        controller.onBookOpened("book_1", now)

        // 前 15 秒活跃阅读 -> 触发自动刷盘
        now += 15_000L
        controller.tick(now)
        assertEquals(15L, dao.getTotalSecondsAll())

        // 继续读 10 秒并模拟无操作 300 秒（超过 180s 阈值）
        controller.onInteraction(now)
        now += 300_000L
        controller.tick(now)
        // 只应计入 180s 活跃窗口，剩余 120s 不应虚记！
        assertEquals(15L + 180L, dao.getTotalSecondsAll())

        // 再过 60s 仍然没有任何交互，不应再增加
        now += 60_000L
        controller.tick(now)
        assertEquals(15L + 180L, dao.getTotalSecondsAll())

        // 用户交互并阅读 20 秒后切后台，应立即刷盘并停止后续计时
        controller.onInteraction(now)
        now += 20_000L
        controller.onForegroundChanged(false, now)
        controller.flush(now)
        assertEquals(15L + 180L + 20L, dao.getTotalSecondsAll())

        // 后台停顿 120 秒 -> 不应计入
        now += 120_000L
        controller.tick(now)
        assertEquals(15L + 180L + 20L, dao.getTotalSecondsAll())
    }

    @Test
    fun midnightCrossingSplitsIntoTwoDailySessions() = runTest {
        val dao = FakeReadingSessionDao()
        val day1 = LocalDate.of(2026, 12, 20)
        val day2 = LocalDate.of(2026, 12, 21)

        // 23:59:30 开始阅读，持续到 00:00:40（共 70 秒：前一天 30 秒，后一天 40 秒）
        var now = day1.atTime(23, 59, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val controller = ReadingTimerController(dao, clockMs = { now }, zoneId = ZoneOffset.UTC)

        controller.onBookOpened("book_night", now)
        controller.recordPageTurn(charsOnPage = 700, nowMs = now)
        now += 70_000L
        controller.flush(now)

        assertEquals("跨午夜必须拆分为两条记录", 2, dao.inserted.size)
        val first = dao.inserted[0]
        val second = dao.inserted[1]
        assertEquals(day1.toEpochDay(), first.dateEpochDay)
        assertEquals(day2.toEpochDay(), second.dateEpochDay)
        assertEquals(30, first.durationSeconds)
        assertEquals(40, second.durationSeconds)
        assertEquals(700, first.charsRead + second.charsRead)
        assertEquals("2026-12-20", ReadingTimerController.formatEpochDay(first.dateEpochDay))
        assertEquals("2026-12-21", ReadingTimerController.formatEpochDay(second.dateEpochDay))

        // 验证统计汇总（含 16 周 = 112 天热力图与已读完统计）
        val summary = controller.getStatsSummary(
            bookTitles = mapOf("book_night" to "夜读"),
            bookProgress = mapOf("book_night" to 1.0f)
        )
        assertTrue(summary.totalMinutes >= 1)
        assertEquals(700L, summary.totalCharsRead)
        assertEquals("夜读", summary.topBooks.first().title)
        assertEquals(112, summary.bookHeatmap.size)
        assertEquals(1, summary.totalBooksFinished)
    }

    @Test
    fun fkSafeDropMissingBookAndPureTextAvgSpeed() = runTest {
        val dao = FakeReadingSessionDao()
        val persistedBookUpdates = mutableListOf<String>()
        var now = LocalDate.of(2026, 12, 23).atTime(10, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val controller = ReadingTimerController(
            sessionDao = dao,
            clockMs = { now },
            zoneId = ZoneOffset.UTC,
            bookExists = { id -> id != "deleted_book" },
            onSessionPersisted = { bookId, _, _ -> persistedBookUpdates.add(bookId) }
        )

        // 1. v3.9.0 移除 reading_sessions 外键级联后，已删除书籍的历史阅读时长永久保留在 reading_sessions，但不更新已删书籍行
        controller.onBookOpened("deleted_book", now)
        now += 30_000L
        controller.flush(now)
        assertEquals(1, dao.inserted.size)
        assertEquals(0, persistedBookUpdates.size)

        // 2. 漫画/听书会话（charsRead == 0）不稀释文字平均读速
        controller.onBookOpened("comic_1", now)
        now += 600_000L
        controller.flush(now)

        controller.onBookOpened("novel_1", now)
        controller.recordPageTurn(charsOnPage = 400, nowMs = now)
        now += 60_000L
        controller.flush(now)

        val summary = controller.getStatsSummary()
        assertEquals(400, summary.avgCharsPerMinute)
    }
}
