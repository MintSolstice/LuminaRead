package com.luminaread.app.ui.source

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.viewmodel.AppServices

/**
 * 通用液态玻璃「切换书源」弹窗（供在线小说阅读页与在线漫画阅读页复用）。
 */
@Composable
fun SourceSwitchDialog(
    title: String,
    author: String,
    currentSourceUrl: String?,
    mediaType: Int, // 0=小说, 2=漫画
    onSelectSource: (OnlineBookItem) -> Unit,
    onDismiss: () -> Unit,
    allowReselectCurrent: Boolean = false,
    initialCandidates: List<OnlineBookItem> = emptyList(),
    bookId: String? = null
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val services = remember(context) { AppServices.get(context) }
    val service = services.onlineBookService

    val initialDeduped = remember(initialCandidates) {
        initialCandidates.distinctBy { it.sourceUrl }
    }
    var candidates by remember(title, author, mediaType, initialDeduped) { mutableStateOf(initialDeduped) }
    var firstSeenMsMap by remember(title, author, mediaType) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var sourceLatencyMap by remember(title, author, mediaType) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var isSearching by remember(title, author, mediaType) { mutableStateOf(true) }
    var searchNonce by remember(title, author, mediaType) { androidx.compose.runtime.mutableIntStateOf(0) }
    var userStopped by remember(title, author, mediaType) { mutableStateOf(false) }

    LaunchedEffect(title, author, mediaType, bookId, searchNonce) {
        if (userStopped) {
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        val startMs = android.os.SystemClock.elapsedRealtime()
        val knownLatencies: Map<String, Long> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                service.getEnabledSources().associate { src -> src.bookSourceUrl to src.respondTime }
            }.getOrDefault(emptyMap())
        }
        sourceLatencyMap = knownLatencies

        // 0ms 优先预置已有备源 + 本地持久化的 book_backup_sources 缓存，无需干等全库盲搜
        val mergedBySource = LinkedHashMap<String, OnlineBookItem>()
        initialDeduped.forEach { mergedBySource[it.sourceUrl] = it }
        if (!bookId.isNullOrBlank()) {
            val savedBackups = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    services.container.database.bookBackupSourceDao().getForBook(bookId)
                }.getOrDefault(emptyList())
            }
            for (b in savedBackups) {
                if (b.sourceUrl !in mergedBySource) {
                    mergedBySource[b.sourceUrl] = OnlineBookItem(
                        sourceUrl = b.sourceUrl,
                        sourceName = b.sourceName.ifBlank { b.sourceUrl },
                        bookSourceType = mediaType,
                        name = title,
                        author = author,
                        bookUrl = b.bookUrl,
                        latestChapter = b.latestChapter?.takeIf { it.isNotBlank() }
                    )
                }
            }
        }
        if (mergedBySource.isNotEmpty()) {
            candidates = mergedBySource.values.toList()
        }

        val seen = LinkedHashMap<String, Long>()
        service.searchAlternativeSourcesForBook(title, author, mediaType).collect { list ->
            val elapsed = (android.os.SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
            for (item in list) {
                if (item.sourceUrl !in seen) {
                    seen[item.sourceUrl] = elapsed
                }
                val prev = mergedBySource[item.sourceUrl]
                if (prev == null || (prev.latestChapter.isNullOrBlank() && !item.latestChapter.isNullOrBlank())) {
                    mergedBySource[item.sourceUrl] = item
                }
            }
            firstSeenMsMap = seen.toMap()
            // 智能置顶排序：有最新章节名优先 + 实测响应更快优先
            candidates = mergedBySource.values.sortedWith(
                compareBy<OnlineBookItem>(
                    { it.latestChapter.isNullOrBlank() },
                    { item -> seen[item.sourceUrl] ?: knownLatencies[item.sourceUrl] ?: 9999L }
                )
            )
        }
        isSearching = false
    }

    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (candidates.isNotEmpty()) "切换书源（${candidates.size}）· $title" else "切换书源 · $title",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isSearching) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accent)
                }
            }
        },
        text = {
            if (candidates.isEmpty() && !isSearching) {
                Text(
                    text = "暂未在其他已启用书源找到同名作品，请确认已同步或导入可用书源",
                    color = palette.textSecondary
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    itemsIndexed(
                        items = candidates,
                        key = { index, item -> "${index}::${item.sourceUrl}::${item.bookUrl}" }
                    ) { _, item ->
                        val isCurrent = item.sourceUrl == currentSourceUrl
                        val latencyMs = firstSeenMsMap[item.sourceUrl]
                            ?: sourceLatencyMap[item.sourceUrl]?.takeIf { it in 1L..29_999L }
                        val latencyColor = when {
                            latencyMs == null -> palette.textSecondary
                            latencyMs <= 900L -> androidx.compose.ui.graphics.Color(0xFF2E8B57)
                            latencyMs <= 2400L -> androidx.compose.ui.graphics.Color(0xFFD48806)
                            else -> androidx.compose.ui.graphics.Color(0xFFC94A4A)
                        }
                        LuminaSubCard(
                            selected = isCurrent,
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            onClick = if (isCurrent && !allowReselectCurrent) null else ({ onSelectSource(item) })
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = item.sourceName,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (isCurrent) palette.accent else palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (latencyMs != null) {
                                            Text(
                                                text = "${latencyMs}ms",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                                color = latencyColor
                                            )
                                        }
                                    }
                                    Text(
                                        text = item.latestChapter?.takeIf { it.isNotBlank() } ?: "点击切换并自动对齐章节",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isCurrent) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(Icons.Outlined.CheckCircle, "当前源", tint = palette.accent, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isSearching) {
                LuminaSecondaryButton(
                    onClick = {
                        userStopped = true
                        isSearching = false
                        searchNonce++
                    }
                ) { Text("停止扫描") }
            }
        },
        dismissButton = {
            LuminaSecondaryButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
