package com.luminaread.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Room 轻量投影：绝不读取 ruleJson 大字段，避免 4,000+ 书源触发 CursorWindow 溢出或解码风暴。
 */
data class BookSourceSummaryRow(
    val bookSourceUrl: String,
    val bookSourceName: String,
    val bookSourceGroup: String?,
    val bookSourceType: Int,
    val enabled: Boolean,
    val enabledExplore: Boolean,
    val customOrder: Int,
    val weight: Int,
    val respondTime: Long,
    val lastUpdateTime: Long,
    val requiresWebViewFlag: Int,
    val healthScore: Int = 0,
    val usesJsFlag: Int = 0
)

@Dao
interface BookDao {
    @Query("SELECT * FROM books WHERE isInShelf = 1 ORDER BY isPinned DESC, lastReadAt DESC, addedAt DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE isInShelf = 1 ORDER BY isPinned DESC, lastReadAt DESC, addedAt DESC")
    suspend fun getAll(): List<BookEntity>

    @Query("SELECT * FROM books WHERE isInShelf = 1 AND originType IN ('ONLINE', 'ONLINE_COMIC') ORDER BY lastReadAt DESC, addedAt DESC")
    suspend fun getOnlineBooks(): List<BookEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM books WHERE bookId = :bookId)")
    suspend fun exists(bookId: String): Boolean

    @Query("UPDATE books SET isInShelf = :inShelf, updatedAt = :updatedAt WHERE bookId = :bookId")
    suspend fun setInShelf(bookId: String, inShelf: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("SELECT * FROM books WHERE onlineBookUrl = :onlineBookUrl AND originType = :originType LIMIT 1")
    suspend fun findByOnlineUrl(onlineBookUrl: String, originType: String): BookEntity?

    @Query(
        """
        SELECT bookId FROM books
        WHERE isInShelf = 0
          AND updatedAt < :cutoffMs
          AND NOT EXISTS (SELECT 1 FROM bookmarks WHERE bookmarks.bookId = books.bookId)
          AND NOT EXISTS (SELECT 1 FROM highlights WHERE highlights.bookId = books.bookId)
          AND NOT EXISTS (SELECT 1 FROM ai_chat_messages WHERE ai_chat_messages.bookId = books.bookId)
        """
    )
    suspend fun getStalePreviewBookIds(cutoffMs: Long): List<String>

    @Query(
        """
        DELETE FROM books
        WHERE isInShelf = 0
          AND updatedAt < :cutoffMs
          AND NOT EXISTS (SELECT 1 FROM bookmarks WHERE bookmarks.bookId = books.bookId)
          AND NOT EXISTS (SELECT 1 FROM highlights WHERE highlights.bookId = books.bookId)
          AND NOT EXISTS (SELECT 1 FROM ai_chat_messages WHERE ai_chat_messages.bookId = books.bookId)
        """
    )
    suspend fun deleteStalePreviewBooks(cutoffMs: Long)

    @Query(
        "UPDATE books SET chapterCount = :chapterCount, unreadNewChapters = unreadNewChapters + :delta, " +
            "lastCheckedAt = :lastCheckedAt, updatedAt = :updatedAt WHERE bookId = :bookId"
    )
    suspend fun incrementOnlineUpdateInfo(
        bookId: String,
        chapterCount: Int,
        delta: Int,
        lastCheckedAt: Long,
        updatedAt: Long
    )

    @Query(
        "UPDATE books SET chapterCount = :chapterCount, unreadNewChapters = :unreadNewChapters, " +
            "lastCheckedAt = :lastCheckedAt, updatedAt = :updatedAt WHERE bookId = :bookId"
    )
    suspend fun updateOnlineUpdateInfo(
        bookId: String,
        chapterCount: Int,
        unreadNewChapters: Int,
        lastCheckedAt: Long,
        updatedAt: Long
    )

    @Query("UPDATE books SET unreadNewChapters = 0 WHERE bookId = :bookId")
    suspend fun clearUnreadNewChapters(bookId: String)

    @Query("SELECT * FROM books WHERE syncKey = :syncKey LIMIT 1")
    suspend fun getBySyncKey(syncKey: String): BookEntity?

    @Query("UPDATE books SET syncKey = :syncKey WHERE bookId = :bookId")
    suspend fun updateSyncKey(bookId: String, syncKey: String)

    @Query("SELECT * FROM books WHERE isInShelf = 1 AND groupName = :groupName ORDER BY isPinned DESC, lastReadAt DESC, addedAt DESC")
    fun observeByGroup(groupName: String): Flow<List<BookEntity>>

    @Query("SELECT DISTINCT groupName FROM books WHERE isInShelf = 1 ORDER BY groupName ASC")
    fun observeGroups(): Flow<List<String>>

    @Query("SELECT * FROM books WHERE bookId = :bookId LIMIT 1")
    fun observeById(bookId: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE bookId = :bookId LIMIT 1")
    suspend fun getById(bookId: String): BookEntity?

    @Query("SELECT * FROM books WHERE isInShelf = 1 AND lastReadAt > 0 ORDER BY lastReadAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 10): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE isInShelf = 0 ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecentPreviews(limit: Int = 12): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE isInShelf = 1 AND (title LIKE '%' || :query || '%' OR author LIKE '%' || :query || '%') ORDER BY lastReadAt DESC")
    fun search(query: String): Flow<List<BookEntity>>

    @Upsert
    suspend fun upsert(book: BookEntity)

    @Update
    suspend fun update(book: BookEntity)

    @Query(
        """
        UPDATE books
        SET currentChapterIndex = :chapterIndex,
            currentCharOffset = :charOffset,
            overallProgress = :overallProgress,
            lastReadAt = :readAt,
            updatedAt = :readAt,
            lastChapterTitle = CASE WHEN :chapterTitle != '' THEN :chapterTitle ELSE lastChapterTitle END,
            isFinished = CASE WHEN :overallProgress >= 0.995 THEN 1 ELSE isFinished END
        WHERE bookId = :bookId
        """
    )
    suspend fun updateProgress(
        bookId: String,
        chapterIndex: Int,
        charOffset: Int,
        overallProgress: Float,
        readAt: Long = System.currentTimeMillis(),
        chapterTitle: String = ""
    )

    @Query("UPDATE books SET coverPath = :coverPath, updatedAt = :updatedAt WHERE bookId = :bookId")
    suspend fun updateCoverPath(bookId: String, coverPath: String?, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE books SET lastReadAt = :readAt WHERE bookId = :bookId")
    suspend fun touchLastRead(bookId: String, readAt: Long = System.currentTimeMillis())

    @Query("UPDATE books SET totalReadSeconds = totalReadSeconds + :deltaSeconds, lastReadAt = :readAt WHERE bookId = :bookId")
    suspend fun addReadSeconds(
        bookId: String,
        deltaSeconds: Long,
        readAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE books SET groupName = :groupName, updatedAt = :updatedAt WHERE bookId = :bookId")
    suspend fun updateGroup(bookId: String, groupName: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE books SET isPinned = :pinned, updatedAt = :updatedAt WHERE bookId = :bookId")
    suspend fun setPinned(bookId: String, pinned: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE books SET cachedChapterCount = :count, updatedAt = :updatedAt WHERE bookId = :bookId")
    suspend fun updateCachedChapterCount(
        bookId: String,
        count: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE books SET customOrder = :customOrder WHERE bookId = :bookId")
    suspend fun updateCustomOrder(bookId: String, customOrder: Int)

    @Transaction
    suspend fun updateCustomOrdersBatch(orders: Map<String, Int>) {
        for ((bookId, order) in orders) {
            updateCustomOrder(bookId, order)
        }
    }

    @Query("UPDATE books SET groupName = :groupName, updatedAt = :updatedAt WHERE bookId IN (:bookIds)")
    suspend fun updateGroupBatch(
        bookIds: List<String>,
        groupName: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE books SET isPinned = :pinned, updatedAt = :updatedAt WHERE bookId IN (:bookIds)")
    suspend fun setPinnedBatch(
        bookIds: List<String>,
        pinned: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE books SET isFinished = :finished, updatedAt = :updatedAt WHERE bookId = :bookId")
    suspend fun setFinished(bookId: String, finished: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM books WHERE bookId = :bookId")
    suspend fun deleteById(bookId: String)

    @Query("SELECT COUNT(*) FROM books WHERE isInShelf = 1 AND isFinished = 1")
    suspend fun countFinished(): Int

    @Query("SELECT * FROM books WHERE isInShelf = 1 ORDER BY totalReadSeconds DESC LIMIT :limit")
    suspend fun getTopReadBooks(limit: Int = 10): List<BookEntity>
}

@Dao
interface ChapterCacheDao {
    @Query("SELECT * FROM chapter_cache WHERE bookId = :bookId AND chapterIndex = :chapterIndex LIMIT 1")
    suspend fun getChapter(bookId: String, chapterIndex: Int): ChapterCacheEntity?

    @Query("SELECT * FROM chapter_cache WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    suspend fun getChaptersForBook(bookId: String): List<ChapterCacheEntity>

    @Query("SELECT chapterIndex, title, charCount FROM chapter_cache WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    suspend fun getCachedSummaries(bookId: String): List<ChapterCacheSummary>

    @Query("SELECT COUNT(*) FROM chapter_cache WHERE bookId = :bookId")
    suspend fun countForBook(bookId: String): Int

    @Query("SELECT chapterIndex FROM chapter_cache WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    suspend fun getCachedIndices(bookId: String): List<Int>

    @Query("SELECT chapterIndex FROM chapter_cache WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    fun observeCachedIndices(bookId: String): Flow<List<Int>>

    @Upsert
    suspend fun upsert(entity: ChapterCacheEntity)

    @Query("DELETE FROM chapter_cache WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)

    @Query(
        "SELECT chapterIndex, title, plainText FROM chapter_cache " +
            "WHERE bookId = :bookId AND chapterIndex BETWEEN :fromChapter AND :toChapter " +
            "AND plainText LIKE :likePattern ESCAPE '\\' " +
            "ORDER BY chapterIndex ASC LIMIT :limit"
    )
    suspend fun searchTextSlices(
        bookId: String,
        fromChapter: Int,
        toChapter: Int,
        likePattern: String,
        limit: Int
    ): List<ChapterCacheTextSlice>

    @Query(
        "SELECT chapterIndex, title, plainText FROM chapter_cache " +
            "WHERE bookId = :bookId AND chapterIndex BETWEEN :fromChapter AND :toChapter " +
            "ORDER BY chapterIndex ASC"
    )
    suspend fun getTextSlicesInRange(
        bookId: String,
        fromChapter: Int,
        toChapter: Int
    ): List<ChapterCacheTextSlice>
}

data class ChapterCacheSummary(
    val chapterIndex: Int,
    val title: String,
    val charCount: Int
)

data class ChapterCacheTextSlice(
    val chapterIndex: Int,
    val title: String,
    val plainText: String
)

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY chapterIndex ASC, charOffset ASC")
    fun observeForBook(bookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY chapterIndex ASC, charOffset ASC")
    suspend fun getForBook(bookId: String): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks ORDER BY chapterIndex ASC, charOffset ASC")
    suspend fun getAll(): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BookmarkEntity?

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId AND chapterIndex = :chapterIndex ORDER BY charOffset ASC")
    suspend fun getForChapter(bookId: String, chapterIndex: Int): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Delete
    suspend fun delete(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE bookmarks SET bookId = :newBookId WHERE bookId = :oldBookId")
    suspend fun migrateBookId(oldBookId: String, newBookId: String)
}

@Dao
interface HighlightDao {
    @Query("SELECT * FROM highlights WHERE bookId = :bookId ORDER BY chapterIndex ASC, startOffset ASC")
    fun observeForBook(bookId: String): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM highlights WHERE bookId = :bookId AND chapterIndex = :chapterIndex ORDER BY startOffset ASC")
    fun observeForChapter(bookId: String, chapterIndex: Int): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM highlights ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM highlights ORDER BY createdAt DESC, id DESC")
    fun observeAllOrdered(): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM highlights WHERE bookId = :bookId ORDER BY chapterIndex ASC, startOffset ASC")
    suspend fun getForBook(bookId: String): List<HighlightEntity>

    @Query("SELECT * FROM highlights ORDER BY updatedAt DESC")
    suspend fun getAll(): List<HighlightEntity>

    @Query("SELECT * FROM highlights ORDER BY createdAt DESC, id DESC")
    suspend fun getAllOrdered(): List<HighlightEntity>

    @Query("SELECT COUNT(*) FROM highlights")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM highlights WHERE TRIM(note) != ''")
    fun observeWithNoteCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM highlights")
    suspend fun getTotalCount(): Int

    @Query("SELECT COUNT(*) FROM highlights WHERE TRIM(note) != ''")
    suspend fun getWithNoteCount(): Int

    @Query("SELECT * FROM highlights WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): HighlightEntity?

    @Query("SELECT * FROM highlights WHERE bookId = :bookId AND chapterIndex = :chapterIndex ORDER BY startOffset ASC")
    suspend fun getForChapter(bookId: String, chapterIndex: Int): List<HighlightEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(highlight: HighlightEntity): Long

    @Update
    suspend fun update(highlight: HighlightEntity)

    @Query("UPDATE highlights SET note = :note, colorHex = :colorHex, style = :style, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateAnnotation(
        id: Long,
        note: String,
        colorHex: String,
        style: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE highlights SET startOffset = :startOffset, endOffset = :endOffset, selectedText = :selectedText, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateRange(
        id: Long,
        startOffset: Int,
        endOffset: Int,
        selectedText: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Delete
    suspend fun delete(highlight: HighlightEntity)

    @Query("DELETE FROM highlights WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE highlights SET bookId = :newBookId WHERE bookId = :oldBookId")
    suspend fun migrateBookId(oldBookId: String, newBookId: String)
}

data class BookReadingAggregate(
    val bookId: String,
    val totalSeconds: Long,
    val lastEndedAt: Long
)

@Dao
interface ReadingSessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: ReadingSessionEntity): Long

    @Query("SELECT * FROM reading_sessions WHERE dateEpochDay >= :startEpochDay ORDER BY dateEpochDay ASC, startedAt ASC")
    fun observeSince(startEpochDay: Long): Flow<List<ReadingSessionEntity>>

    @Query("SELECT * FROM reading_sessions WHERE dateEpochDay >= :startEpochDay ORDER BY dateEpochDay ASC")
    suspend fun getSince(startEpochDay: Long): List<ReadingSessionEntity>

    @Query("SELECT * FROM reading_sessions WHERE bookId = :bookId AND dateEpochDay >= :startEpochDay ORDER BY dateEpochDay ASC")
    suspend fun getForBookSince(bookId: String, startEpochDay: Long): List<ReadingSessionEntity>

    @Query("SELECT * FROM reading_sessions ORDER BY dateEpochDay DESC")
    suspend fun getAll(): List<ReadingSessionEntity>

    @Query(
        "SELECT bookId, COALESCE(SUM(durationSeconds), 0) AS totalSeconds, COALESCE(MAX(endedAt), 0) AS lastEndedAt " +
            "FROM reading_sessions GROUP BY bookId ORDER BY totalSeconds DESC LIMIT :limit"
    )
    suspend fun getTopBooksAggregate(limit: Int = 20): List<BookReadingAggregate>

    @Query("SELECT COALESCE(SUM(durationSeconds), 0) FROM reading_sessions WHERE dateEpochDay = :epochDay")
    suspend fun getTotalSecondsForDay(epochDay: Long): Long

    @Query("SELECT COALESCE(SUM(durationSeconds), 0) FROM reading_sessions")
    suspend fun getTotalSecondsAll(): Long

    @Query("SELECT COALESCE(SUM(charsRead), 0) FROM reading_sessions")
    suspend fun getTotalCharsAll(): Long

    @Query("SELECT COALESCE(SUM(durationSeconds), 0) FROM reading_sessions WHERE charsRead > 0")
    suspend fun getTotalTextReadSecondsAll(): Long

    @Query("SELECT dateEpochDay FROM reading_sessions GROUP BY dateEpochDay HAVING SUM(durationSeconds) >= :minSeconds ORDER BY dateEpochDay DESC")
    suspend fun getActiveDaysDesc(minSeconds: Int = 60): List<Long>

    @Query("SELECT COALESCE(SUM(durationSeconds), 0) FROM reading_sessions WHERE bookId = :bookId")
    suspend fun getTotalSecondsForBook(bookId: String): Long

    @Query("SELECT COALESCE(SUM(charsRead), 0) FROM reading_sessions WHERE bookId = :bookId")
    suspend fun getTotalCharsForBook(bookId: String): Long

    @Query("UPDATE reading_sessions SET bookId = :newBookId WHERE bookId = :oldBookId")
    suspend fun migrateBookId(oldBookId: String, newBookId: String)
}

@Dao
interface BookSourceDao {
    @Query(
        "SELECT bookSourceUrl, bookSourceName, bookSourceGroup, bookSourceType, enabled, " +
            "enabledExplore, customOrder, weight, respondTime, lastUpdateTime, " +
            "CASE WHEN (ruleJson LIKE '%webView%true%' OR ruleJson LIKE '%java.webView(%') THEN 1 ELSE 0 END AS requiresWebViewFlag, " +
            "healthScore, " +
            "CASE WHEN (ruleJson LIKE '%@js:%' OR ruleJson LIKE '%<js>%') THEN 1 ELSE 0 END AS usesJsFlag " +
            "FROM book_sources ORDER BY enabled DESC, customOrder ASC, weight DESC, bookSourceName ASC"
    )
    fun observeAllSummaries(): Flow<List<BookSourceSummaryRow>>

    @Query(
        "SELECT bookSourceUrl, bookSourceName, bookSourceGroup, bookSourceType, enabled, " +
            "enabledExplore, customOrder, weight, respondTime, lastUpdateTime, " +
            "CASE WHEN (ruleJson LIKE '%webView%true%' OR ruleJson LIKE '%java.webView(%') THEN 1 ELSE 0 END AS requiresWebViewFlag, " +
            "healthScore, " +
            "CASE WHEN (ruleJson LIKE '%@js:%' OR ruleJson LIKE '%<js>%') THEN 1 ELSE 0 END AS usesJsFlag " +
            "FROM book_sources ORDER BY enabled DESC, customOrder ASC, weight DESC, bookSourceName ASC"
    )
    suspend fun getAllSummaries(): List<BookSourceSummaryRow>

    @Query(
        "SELECT bookSourceUrl, bookSourceName, bookSourceGroup, bookSourceType, enabled, " +
            "enabledExplore, customOrder, weight, respondTime, lastUpdateTime, " +
            "CASE WHEN (ruleJson LIKE '%webView%true%' OR ruleJson LIKE '%java.webView(%') THEN 1 ELSE 0 END AS requiresWebViewFlag, " +
            "healthScore, " +
            "CASE WHEN (ruleJson LIKE '%@js:%' OR ruleJson LIKE '%<js>%') THEN 1 ELSE 0 END AS usesJsFlag " +
            "FROM book_sources WHERE enabled = 1 AND bookSourceType = :type " +
            "ORDER BY healthScore DESC, respondTime ASC, weight DESC, customOrder ASC, bookSourceName ASC"
    )
    suspend fun getEnabledSummariesByType(type: Int): List<BookSourceSummaryRow>

    @Query(
        "UPDATE book_sources SET healthScore = MAX(-10, MIN(50, healthScore + :delta)) " +
            "WHERE bookSourceUrl = :url"
    )
    suspend fun adjustHealthScore(url: String, delta: Int)

    @Transaction
    suspend fun adjustHealthScoresBatch(deltas: Map<String, Int>) {
        for ((url, delta) in deltas) {
            if (delta != 0) adjustHealthScore(url, delta)
        }
    }

    @Query("SELECT * FROM book_sources WHERE bookSourceUrl IN (:urls)")
    suspend fun getByUrls(urls: List<String>): List<BookSourceEntity>

    @Query("SELECT * FROM book_sources ORDER BY bookSourceUrl ASC LIMIT :limit OFFSET :offset")
    suspend fun getAllChunked(limit: Int, offset: Int): List<BookSourceEntity>

    @Transaction
    suspend fun updateRespondTimesBatch(updates: Map<String, Long>) {
        for ((url, respondTime) in updates) {
            updateRespondTime(url, respondTime)
        }
    }

    @Query("SELECT * FROM book_sources ORDER BY enabled DESC, customOrder ASC, weight DESC, bookSourceName ASC")
    fun observeAll(): Flow<List<BookSourceEntity>>

    @Query("SELECT * FROM book_sources WHERE enabled = 1 ORDER BY respondTime ASC, weight DESC, customOrder ASC, bookSourceName ASC")
    suspend fun getEnabled(): List<BookSourceEntity>

    @Query("SELECT * FROM book_sources WHERE bookSourceUrl = :url LIMIT 1")
    suspend fun getByUrl(url: String): BookSourceEntity?

    @Query("SELECT * FROM book_sources ORDER BY enabled DESC, customOrder ASC, weight DESC, bookSourceName ASC")
    suspend fun getAll(): List<BookSourceEntity>

    @Upsert
    suspend fun upsert(source: BookSourceEntity)

    @Upsert
    suspend fun upsertAll(sources: List<BookSourceEntity>)

    @Query("UPDATE book_sources SET enabled = :enabled, lastUpdateTime = :updatedAt WHERE bookSourceUrl = :url")
    suspend fun setEnabled(url: String, enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE book_sources SET bookSourceType = :type, lastUpdateTime = :updatedAt WHERE bookSourceUrl = :url")
    suspend fun setSourceType(url: String, type: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE book_sources SET respondTime = :respondTime WHERE bookSourceUrl = :url")
    suspend fun updateRespondTime(url: String, respondTime: Long)

    @Query("UPDATE book_sources SET enabled = 0, lastUpdateTime = :updatedAt WHERE bookSourceUrl IN (:urls)")
    suspend fun disableByUrls(urls: List<String>, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE book_sources SET enabled = :enabled, lastUpdateTime = :updatedAt WHERE bookSourceUrl IN (:urls)")
    suspend fun setEnabledByUrls(urls: List<String>, enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM book_sources WHERE bookSourceUrl IN (:urls)")
    suspend fun deleteByUrls(urls: List<String>)

    @Query("DELETE FROM book_sources WHERE bookSourceUrl = :url")
    suspend fun deleteByUrl(url: String)

    @Query("DELETE FROM book_sources")
    suspend fun deleteAll()
}

@Dao
interface AiChatDao {
    @Query("SELECT * FROM ai_chat_messages WHERE bookId = :bookId ORDER BY createdAt ASC, id ASC")
    fun observeForBook(bookId: String): Flow<List<AiChatMessageEntity>>

    @Query("SELECT * FROM ai_chat_messages WHERE bookId = :bookId AND topicId = :topicId ORDER BY createdAt ASC, id ASC")
    suspend fun getForTopic(bookId: String, topicId: Long): List<AiChatMessageEntity>

    @Query("SELECT MAX(topicId) FROM ai_chat_messages WHERE bookId = :bookId")
    suspend fun getLatestTopicId(bookId: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: AiChatMessageEntity): Long

    @Query("DELETE FROM ai_chat_messages WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM ai_chat_messages WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)

    @Query("SELECT * FROM ai_chat_messages WHERE bookId = :bookId ORDER BY createdAt ASC, id ASC")
    suspend fun getForBook(bookId: String): List<AiChatMessageEntity>

    @Query("SELECT * FROM ai_chat_messages ORDER BY createdAt ASC, id ASC")
    suspend fun getAll(): List<AiChatMessageEntity>

    @Query("UPDATE ai_chat_messages SET bookId = :newBookId WHERE bookId = :oldBookId")
    suspend fun migrateBookId(oldBookId: String, newBookId: String)
}

@Dao
interface SyncTombstoneDao {
    @Query("SELECT * FROM sync_tombstones")
    suspend fun getAll(): List<SyncTombstoneEntity>

    @Query("SELECT * FROM sync_tombstones WHERE entityType = :entityType")
    suspend fun getByType(entityType: String): List<SyncTombstoneEntity>

    @Upsert
    suspend fun upsert(tombstone: SyncTombstoneEntity)

    @Upsert
    suspend fun upsertAll(tombstones: List<SyncTombstoneEntity>)

    @Query("DELETE FROM sync_tombstones WHERE deletedAt < :beforeMs")
    suspend fun deleteOlderThan(beforeMs: Long)
}

@Dao
interface BookBackupSourceDao {
    @Query("SELECT * FROM book_backup_sources WHERE bookId = :bookId ORDER BY respondTime ASC, priority DESC, lastSyncedAt DESC")
    suspend fun getForBook(bookId: String): List<BookBackupSourceEntity>

    @Query("SELECT * FROM book_backup_sources WHERE bookId = :bookId ORDER BY respondTime ASC, priority DESC, lastSyncedAt DESC")
    fun observeForBook(bookId: String): Flow<List<BookBackupSourceEntity>>

    @Upsert
    suspend fun upsertAll(entries: List<BookBackupSourceEntity>)

    @Query("DELETE FROM book_backup_sources WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)

    @Query("SELECT COUNT(*) FROM book_backup_sources WHERE bookId = :bookId")
    suspend fun countForBook(bookId: String): Int
}

@Dao
interface SourceSubscriptionDao {
    @Query("SELECT * FROM source_subscriptions ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SourceSubscriptionEntity>>

    @Query("SELECT * FROM source_subscriptions ORDER BY createdAt DESC")
    suspend fun getAll(): List<SourceSubscriptionEntity>

    @Query("SELECT * FROM source_subscriptions WHERE autoSync = 1 ORDER BY lastSyncedAt ASC")
    suspend fun getAutoSyncEnabled(): List<SourceSubscriptionEntity>

    @Query("SELECT * FROM source_subscriptions WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): SourceSubscriptionEntity?

    @Upsert
    suspend fun upsert(subscription: SourceSubscriptionEntity)

    @Query("DELETE FROM source_subscriptions WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Query("UPDATE source_subscriptions SET autoSync = :autoSync WHERE url = :url")
    suspend fun setAutoSync(url: String, autoSync: Boolean)

    @Query("UPDATE source_subscriptions SET name = :name WHERE url = :url")
    suspend fun rename(url: String, name: String)
}

@Dao
interface ReplaceRuleDao {
    @Query("SELECT * FROM replace_rules ORDER BY orderIndex ASC, id ASC")
    fun observeAll(): Flow<List<ReplaceRuleEntity>>

    @Query("SELECT * FROM replace_rules ORDER BY orderIndex ASC, id ASC")
    suspend fun getAll(): List<ReplaceRuleEntity>

    @Query("SELECT * FROM replace_rules WHERE isEnabled = 1 ORDER BY orderIndex ASC, id ASC")
    suspend fun getEnabled(): List<ReplaceRuleEntity>

    @Query("SELECT COUNT(*) FROM replace_rules")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(rule: ReplaceRuleEntity): Long

    @Upsert
    suspend fun upsertAll(rules: List<ReplaceRuleEntity>)

    @Query("UPDATE replace_rules SET isEnabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE replace_rules SET isEnabled = :enabled, updatedAt = :updatedAt WHERE groupName = :groupName")
    suspend fun setGroupEnabled(groupName: String, enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM replace_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM replace_rules WHERE isBuiltIn = 0")
    suspend fun deleteAllCustom()
}

@Dao
interface BookAiMemoryDao {
    @Query(
        "SELECT * FROM book_ai_memories WHERE bookId = :bookId " +
            "ORDER BY CASE kind WHEN 'ARCHIVE' THEN 0 WHEN 'SUMMARY' THEN 1 ELSE 2 END, fromChapter ASC, updatedAt DESC"
    )
    fun observeForBook(bookId: String): Flow<List<BookAiMemoryEntity>>

    @Query(
        "SELECT * FROM book_ai_memories WHERE bookId = :bookId " +
            "ORDER BY CASE kind WHEN 'ARCHIVE' THEN 0 WHEN 'SUMMARY' THEN 1 ELSE 2 END, fromChapter ASC, updatedAt DESC"
    )
    suspend fun getForBook(bookId: String): List<BookAiMemoryEntity>

    @Query("SELECT * FROM book_ai_memories WHERE bookId = :bookId AND kind = :kind ORDER BY fromChapter ASC, updatedAt DESC")
    suspend fun getByKind(bookId: String, kind: String): List<BookAiMemoryEntity>

    @Query("SELECT * FROM book_ai_memories WHERE bookId = :bookId AND kind = :kind AND title = :title LIMIT 1")
    suspend fun findByKindAndTitle(bookId: String, kind: String, title: String): BookAiMemoryEntity?

    @Upsert
    suspend fun upsert(memory: BookAiMemoryEntity): Long

    @Query("DELETE FROM book_ai_memories WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM book_ai_memories WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)

    @Query("UPDATE book_ai_memories SET bookId = :newBookId WHERE bookId = :oldBookId")
    suspend fun migrateBookId(oldBookId: String, newBookId: String)
}
