package com.luminaread.app.data.db

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Immutable
@Entity(
    tableName = "books",
    indices = [
        Index(value = ["lastReadAt"]),
        Index(value = ["addedAt"]),
        Index(value = ["groupName"]),
        Index(value = ["syncKey"])
    ]
)
data class BookEntity(
    @PrimaryKey
    val bookId: String,
    val title: String,
    val author: String = "",
    val language: String = "zh",
    val description: String = "",
    val publisher: String = "",
    val isbn: String = "",
    val coverPath: String? = null,
    val rootDir: String,
    val sourceUri: String? = null,
    val originType: String = "LOCAL_EPUB",
    val sourceUrl: String? = null,
    val onlineBookUrl: String? = null,
    val groupName: String = "默认书架",
    val tagsJson: String = "[]",
    val chapterCount: Int = 0,
    val totalCharCount: Long = 0L,
    val currentChapterIndex: Int = 0,
    val currentCharOffset: Int = 0,
    val overallProgress: Float = 0f,
    val totalReadSeconds: Long = 0L,
    val isFinished: Boolean = false,
    val isPinned: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val lastReadAt: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val syncKey: String = "",
    val unreadNewChapters: Int = 0,
    val lastCheckedAt: Long = 0L,
    val isInShelf: Boolean = true,
    val customOrder: Int = 0,
    val cachedChapterCount: Int = 0,
    val lastChapterTitle: String = ""
)

@Entity(
    tableName = "chapter_cache",
    primaryKeys = ["bookId", "chapterIndex"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["bookId"])]
)
data class ChapterCacheEntity(
    val bookId: String,
    val chapterIndex: Int,
    val title: String,
    val blocksJson: String,
    val plainText: String,
    val charCount: Int,
    val updatedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["bookId"]),
        Index(value = ["bookId", "chapterIndex"])
    ]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val snippet: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "highlights",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["bookId"]),
        Index(value = ["bookId", "chapterIndex"])
    ]
)
data class HighlightEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val startOffset: Int,
    val endOffset: Int,
    val selectedText: String,
    val note: String = "",
    val colorHex: String = "#F6D365",
    val style: String = "HIGHLIGHT",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "reading_sessions",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["bookId"]),
        Index(value = ["dateEpochDay"]),
        Index(value = ["bookId", "dateEpochDay"])
    ]
)
data class ReadingSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: String,
    val dateEpochDay: Long,
    val startedAt: Long,
    val endedAt: Long,
    val durationSeconds: Int,
    val charsRead: Int = 0,
    val pagesTurned: Int = 0
)

@Immutable
@Entity(
    tableName = "book_sources",
    indices = [
        Index(value = ["enabled"]),
        Index(value = ["customOrder"])
    ]
)
data class BookSourceEntity(
    @PrimaryKey
    val bookSourceUrl: String,
    val bookSourceName: String,
    val bookSourceGroup: String? = null,
    val bookSourceType: Int = 0,
    val enabled: Boolean = true,
    val enabledExplore: Boolean = true,
    val customOrder: Int = 0,
    val weight: Int = 0,
    val respondTime: Long = 180000L,
    val ruleJson: String,
    val lastUpdateTime: Long = System.currentTimeMillis(),
    val healthScore: Int = 0
)

@Immutable
@Entity(
    tableName = "ai_chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["bookId"]),
        Index(value = ["bookId", "topicId"])
    ]
)
data class AiChatMessageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: String,
    val topicId: Long,
    val role: String,
    val content: String,
    val reasoning: String = "",
    val quoteText: String = "",
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val charOffset: Int = 0,
    val modelLabel: String = "",
    val toolTraceJson: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "book_ai_memories",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["bookId"]),
        Index(value = ["bookId", "kind"]),
        Index(value = ["bookId", "toChapter"])
    ]
)
data class BookAiMemoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: String,
    /** ARCHIVE: 全局档案(人物/设定/主线/伏笔); SUMMARY: 分段前文梗概; NOTE: AI检索随手记 */
    val kind: String,
    val title: String,
    val fromChapter: Int = 0,
    val toChapter: Int = 0,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "sync_tombstones",
    primaryKeys = ["entityType", "entityKey"]
)
data class SyncTombstoneEntity(
    val entityType: String,
    val entityKey: String,
    val deletedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "book_backup_sources",
    primaryKeys = ["bookId", "sourceUrl", "bookUrl"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["bookId"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["bookId"])
    ]
)
data class BookBackupSourceEntity(
    val bookId: String,
    val sourceUrl: String,
    val sourceName: String,
    val bookUrl: String,
    val latestChapter: String? = null,
    val chapterCount: Int = 0,
    val respondTime: Long = 180000L,
    val priority: Int = 0,
    val lastSyncedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "source_subscriptions")
data class SourceSubscriptionEntity(
    @PrimaryKey
    val url: String,
    val name: String,
    val autoSync: Boolean = true,
    val lastSyncedAt: Long = 0L,
    val lastImportedCount: Int = 0,
    val lastAddedCount: Int = 0,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "replace_rules",
    indices = [
        Index(value = ["isEnabled"]),
        Index(value = ["orderIndex"])
    ]
)
data class ReplaceRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val groupName: String = "通用净化",
    val pattern: String,
    val replacement: String = "",
    val isRegex: Boolean = true,
    val scope: String = "",
    val excludeScope: String = "",
    val scopeTitle: Boolean = false,
    val scopeContent: Boolean = true,
    val isEnabled: Boolean = true,
    val isBuiltIn: Boolean = false,
    val orderIndex: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)
