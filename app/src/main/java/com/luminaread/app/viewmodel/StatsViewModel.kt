package com.luminaread.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StatsViewModel(
    private val services: AppServices
) : ViewModel() {

    private val bookDao = services.container.database.bookDao()
    private val readerPrefs = services.container.readerPreferences
    private val _uiState = MutableStateFlow(StatsUiState())
    val uiState: StateFlow<StatsUiState> = _uiState.asStateFlow()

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

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val result = withContext(Dispatchers.IO) {
                services.readingTimerController.flush()
                val books = bookDao.getAll()
                val bookMap = books.associateBy { it.bookId }
                val titleMap = books.associate { it.bookId to it.title }
                val authorMap = books.associate { it.bookId to it.author }
                val coverMap = books.associate { it.bookId to it.coverPath }
                val progressMap = books.associate { it.bookId to it.overallProgress }
                val rawSummary = services.readingTimerController.getStatsSummary(
                    bookTitles = titleMap,
                    bookAuthors = authorMap,
                    bookCovers = coverMap,
                    bookProgress = progressMap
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
                rawSummary.copy(topBooks = cleanTopBooks) to bookMap
            }
            _uiState.update {
                it.copy(
                    summary = result.first,
                    bookProgressMap = result.second,
                    isLoading = false
                )
            }
        }
    }

    companion object {
        private val RAW_BOOK_ID_RE = Regex("^(?:online|local)_[0-9a-fA-F]{8,}$")
    }
}
