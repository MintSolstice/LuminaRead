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
        SourceSubscriptionEntity::class
    ],
    version = 5,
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

        fun create(context: Context): LuminaDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                LuminaDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
    }
}
