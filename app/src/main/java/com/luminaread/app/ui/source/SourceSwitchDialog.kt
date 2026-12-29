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
    allowReselectCurrent: Boolean = false
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val service = remember(context) { AppServices.get(context).onlineBookService }

    var candidates by remember(title, author, mediaType) { mutableStateOf<List<OnlineBookItem>>(emptyList()) }
    var firstSeenMsMap by remember(title, author, mediaType) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var sourceLatencyMap by remember(title, author, mediaType) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var isSearching by remember(title, author, mediaType) { mutableStateOf(true) }

    LaunchedEffect(title, author, mediaType) {
        isSearching = true
        val startMs = android.os.SystemClock.elapsedRealtime()
        val knownLatencies: Map<String, Long> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                service.getEnabledSources().associate { src -> src.bookSourceUrl to src.respondTime }
            }.getOrDefault(emptyMap())
        }
        sourceLatencyMap = knownLatencies
        val seen = LinkedHashMap<String, Long>()
        service.searchAlternativeSourcesForBook(title, author, mediaType).collect { list ->
            val elapsed = (android.os.SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
            for (item in list) {
                if (item.sourceUrl !in seen) {
                    seen[item.sourceUrl] = elapsed
                }
            }
            firstSeenMsMap = seen.toMap()
            // v3.3.0 智能置顶排序：有最新章节名优先 + 实测响应更快优先
            candidates = list.sortedWith(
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
                Text("切换书源 · $title", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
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
        confirmButton = {},
        dismissButton = {
            LuminaSecondaryButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
