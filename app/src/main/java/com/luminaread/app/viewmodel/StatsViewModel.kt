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
                val books = bookDao.getTopReadBooks(50)
                val titleMap = books.associate { it.bookId to it.title }
                val authorMap = books.associate { it.bookId to it.author }
                val coverMap = books.associate { it.bookId to it.coverPath }
                val progressMap = books.associate { it.bookId to it.overallProgress }
                val summary = services.readingTimerController.getStatsSummary(
                    bookTitles = titleMap,
                    bookAuthors = authorMap,
                    bookCovers = coverMap,
                    bookProgress = progressMap
                )
                val bookMap = books.associateBy { it.bookId }
                summary to bookMap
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
}
