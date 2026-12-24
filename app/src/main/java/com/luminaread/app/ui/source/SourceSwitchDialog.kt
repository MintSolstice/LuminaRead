package com.luminaread.app.ui.source

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminaread.app.core.model.OnlineBookItem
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
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val service = remember(context) { AppServices.get(context).onlineBookService }

    var candidates by remember(title, author, mediaType) { mutableStateOf<List<OnlineBookItem>>(emptyList()) }
    var isSearching by remember(title, author, mediaType) { mutableStateOf(true) }

    LaunchedEffect(title, author, mediaType) {
        isSearching = true
        service.searchAlternativeSourcesForBook(title, author, mediaType).collect { list ->
            candidates = list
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
                Text("暂未在其他已启用书源找到同名作品", color = palette.textSecondary)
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
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isCurrent) palette.accent.copy(alpha = 0.14f)
                                    else palette.surfaceVariant.copy(alpha = 0.45f)
                                )
                                .clickable(enabled = !isCurrent) { onSelectSource(item) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.sourceName,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isCurrent) palette.accent else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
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
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = palette.textSecondary) }
        }
    )
}
