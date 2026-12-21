package com.luminaread.app.core.epub

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ImportLogEntry(
    val timestampMs: Long,
    val fileName: String,
    val sourceUri: String,
    val success: Boolean,
    val summary: String,
    val detail: String = ""
)

/**
 * 线程安全的本地书籍导入内存诊断日志（保留最近 20 条，最新在前）。
 * 供 UI 设置/书架排查真机导入失败原因。
 */
object ImportDiagnostics {
    const val MAX_ENTRIES = 20

    private val lock = Any()
    private val entries = ArrayDeque<ImportLogEntry>(MAX_ENTRIES)
    private val _entriesFlow = MutableStateFlow<List<ImportLogEntry>>(emptyList())

    val entriesFlow: StateFlow<List<ImportLogEntry>> = _entriesFlow.asStateFlow()

    fun record(
        fileName: String,
        sourceUri: String,
        success: Boolean,
        summary: String,
        detail: String = "",
        timestampMs: Long = System.currentTimeMillis()
    ) {
        val entry = ImportLogEntry(
            timestampMs = timestampMs,
            fileName = fileName,
            sourceUri = sourceUri,
            success = success,
            summary = summary,
            detail = detail
        )
        synchronized(lock) {
            entries.addFirst(entry)
            while (entries.size > MAX_ENTRIES) {
                entries.removeLast()
            }
            _entriesFlow.value = entries.toList()
        }
    }

    fun recentEntries(): List<ImportLogEntry> = _entriesFlow.value

    fun clear() {
        synchronized(lock) {
            entries.clear()
            _entriesFlow.value = emptyList()
        }
    }
}
