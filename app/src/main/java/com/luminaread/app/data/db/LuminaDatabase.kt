package com.luminaread.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class,
        ChapterCacheEntity::class,
        BookmarkEntity::class,
        HighlightEntity::class,
        ReadingSessionEntity::class,
        BookSourceEntity::class,
        AiChatMessageEntity::class,
        SyncTombstoneEntity::class,
        BookBackupSourceEntity::class,
        SourceSubscriptionEntity::class,
        ReplaceRuleEntity::class,
        BookAiMemoryEntity::class
    ],
    version = 9,
    exportSchema = true
)
abstract class LuminaDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun chapterCacheDao(): ChapterCacheDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun highlightDao(): HighlightDao
    abstract fun readingSessionDao(): ReadingSessionDao
    abstract fun bookSourceDao(): BookSourceDao
    abstract fun aiChatDao(): AiChatDao
    abstract fun syncTombstoneDao(): SyncTombstoneDao
    abstract fun bookBackupSourceDao(): BookBackupSourceDao
    abstract fun sourceSubscriptionDao(): SourceSubscriptionDao
    abstract fun replaceRuleDao(): ReplaceRuleDao
    abstract fun bookAiMemoryDao(): BookAiMemoryDao

    companion object {
        const val DATABASE_NAME = "luminaread.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_chat_messages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `topicId` INTEGER NOT NULL,
                        `role` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `reasoning` TEXT NOT NULL,
                        `quoteText` TEXT NOT NULL,
                        `chapterIndex` INTEGER NOT NULL,
                        `chapterTitle` TEXT NOT NULL,
                        `charOffset` INTEGER NOT NULL,
                        `modelLabel` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`bookId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ai_chat_messages_bookId` ON `ai_chat_messages` (`bookId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ai_chat_messages_bookId_topicId` ON `ai_chat_messages` (`bookId`, `topicId`)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `books` ADD COLUMN `syncKey` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_books_syncKey` ON `books` (`syncKey`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_tombstones` (
                        `entityType` TEXT NOT NULL,
                        `entityKey` TEXT NOT NULL,
                        `deletedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`entityType`, `entityKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `unreadNewChapters` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `lastCheckedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_backup_sources` (
                        `bookId` TEXT NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `bookUrl` TEXT NOT NULL,
                        `latestChapter` TEXT,
                        `chapterCount` INTEGER NOT NULL,
                        `respondTime` INTEGER NOT NULL,
                        `priority` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`bookId`, `sourceUrl`, `bookUrl`),
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`bookId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_book_backup_sources_bookId` ON `book_backup_sources` (`bookId`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `source_subscriptions` (
                        `url` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `autoSync` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        `lastImportedCount` INTEGER NOT NULL,
                        `lastAddedCount` INTEGER NOT NULL,
                        `lastError` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`url`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `isInShelf` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `book_sources` ADD COLUMN `healthScore` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `customOrder` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `cachedChapterCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE `books` SET `cachedChapterCount` = " +
                        "(SELECT COUNT(*) FROM `chapter_cache` WHERE `chapter_cache`.`bookId` = `books`.`bookId`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `replace_rules` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `groupName` TEXT NOT NULL,
                        `pattern` TEXT NOT NULL,
                        `replacement` TEXT NOT NULL,
                        `isRegex` INTEGER NOT NULL,
                        `scope` TEXT NOT NULL,
                        `excludeScope` TEXT NOT NULL,
                        `scopeTitle` INTEGER NOT NULL,
                        `scopeContent` INTEGER NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `isBuiltIn` INTEGER NOT NULL,
                        `orderIndex` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_replace_rules_isEnabled` ON `replace_rules` (`isEnabled`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_replace_rules_orderIndex` ON `replace_rules` (`orderIndex`)"
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `ai_chat_messages` ADD COLUMN `toolTraceJson` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_ai_memories` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `fromChapter` INTEGER NOT NULL,
                        `toChapter` INTEGER NOT NULL,
                        `content` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`bookId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_book_ai_memories_bookId` ON `book_ai_memories` (`bookId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_book_ai_memories_bookId_kind` ON `book_ai_memories` (`bookId`, `kind`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_book_ai_memories_bookId_toChapter` ON `book_ai_memories` (`bookId`, `toChapter`)"
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `lastChapterTitle` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 重建 reading_sessions 移除 books 外键级联删除，确保移除书架书籍后历史阅读时长、打卡连续天数与热力图永久保留
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reading_sessions_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `dateEpochDay` INTEGER NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `endedAt` INTEGER NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `charsRead` INTEGER NOT NULL,
                        `pagesTurned` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `reading_sessions_new` (`id`, `bookId`, `dateEpochDay`, `startedAt`, `endedAt`, `durationSeconds`, `charsRead`, `pagesTurned`)
                    SELECT `id`, `bookId`, `dateEpochDay`, `startedAt`, `endedAt`, `durationSeconds`, `charsRead`, `pagesTurned` FROM `reading_sessions`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `reading_sessions`")
                db.execSQL("ALTER TABLE `reading_sessions_new` RENAME TO `reading_sessions`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_sessions_bookId` ON `reading_sessions` (`bookId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_sessions_dateEpochDay` ON `reading_sessions` (`dateEpochDay`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_sessions_bookId_dateEpochDay` ON `reading_sessions` (`bookId`, `dateEpochDay`)")
            }
        }

        fun create(context: Context): LuminaDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                LuminaDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9
                )
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        // 针对 50MB+ 囤书大库的 SQLite 底层性能调优：8MB 页缓存 + 16MB 内存映射（平衡大库秒开与 Native 内存）+ WAL 安全快速刷盘
                        runCatching { db.query("PRAGMA cache_size = -8000").close() }
                        runCatching { db.query("PRAGMA temp_store = MEMORY").close() }
                        runCatching { db.query("PRAGMA synchronous = NORMAL").close() }
                        runCatching { db.query("PRAGMA mmap_size = 16777216").close() }
                    }
                })
                .build()
    }

    /**
     * 执行 WAL 截断检查点 + VACUUM 碎片整理 + PRAGMA optimize，返回整理前后数据库文件体积（字节）。
     */
    fun vacuumAndOptimize(context: Context): Pair<Long, Long> {
        val dbFile = context.getDatabasePath(DATABASE_NAME)
        val walFile = java.io.File("${dbFile.absolutePath}-wal")
        val beforeBytes = dbFile.length() + walFile.length()
        val db = openHelper.writableDatabase
        runCatching { db.query("PRAGMA wal_checkpoint(TRUNCATE)").close() }
        runCatching { db.execSQL("VACUUM") }
        runCatching { db.query("PRAGMA optimize").close() }
        val afterBytes = dbFile.length() + walFile.length()
        return beforeBytes to afterBytes
    }
}
