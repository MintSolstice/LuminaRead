package com.luminaread.app.core.model

import kotlinx.serialization.Serializable

@Serializable
data class DictLookupResult(
    val word: String,
    val phoneticUs: String? = null,
    val phoneticUk: String? = null,
    val translation: String = "",
    val definition: String = "",
    val pos: String? = null,
    val collins: Int = 0,
    val oxford: Boolean = false,
    val tag: String? = null,
    val exchange: String? = null,
    val bnc: Int = 0,
    val frq: Int = 0,
    val lemma: String? = null,
    val isExactMatch: Boolean = true
)

@Serializable
data class DailyReadingStat(
    val dateEpochDay: Long,
    val dateLabel: String,
    val durationMinutes: Int,
    val charsRead: Int
)

@Serializable
data class BookReadingStat(
    val bookId: String,
    val title: String,
    val author: String,
    val coverPath: String? = null,
    val totalMinutes: Int,
    val progress: Float,
    val lastReadAt: Long
)

@Serializable
data class ReadingStatsSummary(
    val todayMinutes: Int = 0,
    val streakDays: Int = 0,
    val totalMinutes: Int = 0,
    val totalBooksFinished: Int = 0,
    val totalCharsRead: Long = 0L,
    val avgCharsPerMinute: Int = 0,
    val estimatedRemainingMinutes: Int? = null,
    val weeklyDailyMinutes: List<DailyReadingStat> = emptyList(),
    val bookHeatmap: List<DailyReadingStat> = emptyList(),
    val topBooks: List<BookReadingStat> = emptyList()
)
