package com.luminaread.app.ui.source

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminaread.app.core.model.BookSourceSummary
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.SourceDiagStatus
import com.luminaread.app.core.model.SourceDiagnosticReport
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import com.luminaread.app.viewmodel.DownloadTaskState


@Composable
internal fun BookDetailPane(
    detail: OnlineBookDetail,
    isLoading: Boolean,
    downloadState: DownloadTaskState,
    canReturnToMatcher: Boolean = false,
    onReadOnline: () -> Unit,
    onAddToShelfOnly: () -> Unit = {},
    onOpenChapter: (Int) -> Unit = { _ -> onReadOnline() },
    onDownloadEpub: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenDownloadedBook: (String) -> Unit,
    onSwitchSource: (OnlineBookItem) -> Unit = {},
    onClose: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val semanticColors = rememberSemanticColors(palette)
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val buttonShape = remember(cardCorner) { luminaShape(cardCorner.coerceAtMost(12.dp)) }
    val badgeShape = remember(cardCorner) { luminaShape((cardCorner * 0.42f).coerceIn(4.dp, 7.dp)) }
    val item = detail.item
    val thisBookKey = "${item.sourceUrl}::${item.bookUrl}"
    val isThisDownloading = downloadState.isDownloading && downloadState.bookKey == thisBookKey
    val isOtherDownloading = downloadState.isDownloading && !isThisDownloading
    val isThisCompleted = !downloadState.isDownloading &&
        downloadState.completedBookId != null &&
        downloadState.bookKey == thisBookKey

    var showSwitchInDetail by remember(item.bookUrl) { mutableStateOf(false) }
    val totalSourcesForDetail = 1 + item.alternateSources.size
    val onOpenDetailBook: (OnlineBookItem) -> Unit = { alt ->
        showSwitchInDetail = false
        onSwitchSource(alt)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canReturnToMatcher) {
                TextButton(
                    onClick = onClose,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text("‹ 返回选源", color = palette.accent, style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = "书籍详情与目录",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary,
                modifier = Modifier.weight(1f)
            )
            if (totalSourcesForDetail > 1) {
                TextButton(onClick = { showSwitchInDetail = true }) {
                    Text("换源 ($totalSourcesForDetail)", color = palette.accent, style = MaterialTheme.typography.labelMedium)
                }
            }
            IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Outlined.Close, null, tint = palette.textSecondary)
            }
        }
        if (showSwitchInDetail) {
            SourceSwitchDialog(
                title = item.name,
                author = item.author,
                currentSourceUrl = item.sourceUrl,
                mediaType = item.bookSourceType,
                onSelectSource = onOpenDetailBook,
                onDismiss = { showSwitchInDetail = false }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookCoverView(
                title = item.name,
                author = item.author,
                coverPathOrUrl = item.coverUrl,
                referer = (item.coverReferer ?: item.sourceUrl).trimEnd('/') + "/",
                modifier = Modifier.width(74.dp),
                cornerRadius = 8.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${item.author.ifBlank { "未知作者" }} · ${item.sourceName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!item.latestChapter.isNullOrBlank()) {
                    Text(
                        text = item.latestChapter,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (!item.intro.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = item.intro,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }

        val isComicDetail = item.bookSourceType == 2
        val hasChapters = detail.chapters.isNotEmpty()
        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onReadOnline,
                enabled = isLoading || hasChapters,
                shape = buttonShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    disabledContainerColor = palette.surfaceVariant.copy(alpha = 0.7f)
                ),
                modifier = Modifier.weight(1f)
            ) {
                val onAccent = ReaderThemes.contrastTextOn(palette.accent)
                val fg = if (isLoading || hasChapters) onAccent else palette.textSecondary
                Icon(Icons.Outlined.AutoStories, null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (isComicDetail) "在线看漫" else "在线阅读", color = fg)
            }
            if (isComicDetail) {
                Button(
                    onClick = if (!isLoading && !hasChapters) ({ showSwitchInDetail = true }) else onAddToShelfOnly,
                    shape = buttonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceVariant),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (!isLoading && !hasChapters) Icons.Outlined.SwapHoriz else Icons.Outlined.Add,
                        contentDescription = null,
                        tint = palette.textPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (!isLoading && !hasChapters) "换其他源" else "加入书架",
                        color = palette.textPrimary,
                        maxLines = 1
                    )
                }
            } else {
                Button(
                    onClick = {
                        if (isThisCompleted) {
                            onOpenDownloadedBook(requireNotNull(downloadState.completedBookId))
                        } else {
                            onDownloadEpub()
                        }
                    },
                    enabled = isThisCompleted || (!downloadState.isDownloading && hasChapters),
                    shape = buttonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isThisCompleted) palette.accent.copy(alpha = 0.16f) else palette.surfaceVariant,
                        disabledContainerColor = palette.surfaceVariant.copy(alpha = 0.7f)
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    when {
                        isThisDownloading -> {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = palette.accent,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "打包中 ${downloadState.current}/${downloadState.total.coerceAtLeast(1)}",
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        isThisCompleted -> {
                            Icon(Icons.Outlined.AutoStories, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("已打包 · 去阅读", color = palette.accent, maxLines = 1)
                        }
                        isOtherDownloading -> {
                            Text("另有任务打包中", color = palette.textSecondary, maxLines = 1)
                        }
                        else -> {
                            Icon(Icons.Outlined.Download, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("打包 EPUB", color = palette.textPrimary, maxLines = 1)
                        }
                    }
                }
            }
        }

        LuminaAnimatedExpand(visible = downloadState.isDownloading) {
            val total = downloadState.total.coerceAtLeast(1)
            val prog = (downloadState.current.toFloat() / total).coerceIn(0f, 1f)
            val pct = (prog * 100f).toInt()
            LuminaSubCard(
                containerColor = palette.accent.copy(alpha = 0.08f),
                borderColor = palette.accent.copy(alpha = 0.24f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "正在打包《${downloadState.bookTitle.ifBlank { item.name }}》 · $pct%",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${downloadState.current}/$total 章 · ${downloadState.chapterTitle}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = onCancelDownload,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("取消", style = MaterialTheme.typography.labelSmall, color = semanticColors.danger)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { prog },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(luminaCapsuleShape()),
                        color = palette.accent,
                        trackColor = palette.divider
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = palette.divider)
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "目录（共 ${detail.chapters.size} 章）",
                style = MaterialTheme.typography.labelLarge,
                color = palette.textPrimary
            )
            if (detail.isHeuristicToc) {
                Box(
                    modifier = Modifier
                        .clip(badgeShape)
                        .background(semanticColors.warning.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "智能兜底提取",
                        style = MaterialTheme.typography.labelSmall,
                        color = semanticColors.warning
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "换源",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent,
                    modifier = Modifier.clickable { showSwitchInDetail = true }
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = palette.accent)
            }
        } else if (detail.chapters.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    Text(
                        text = detail.diagnosticReason
                            ?: if (isComicDetail) "该漫画源暂未解析出目录（可能规则失效或需换源）" else "该书源暂未解析出目录，建议切换其他源",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    TextButton(onClick = { showSwitchInDetail = true }) {
                        Icon(Icons.Outlined.SwapHoriz, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("搜索其他可用源", color = palette.accent)
                    }
                }
            }
        } else {
            val chapterKeys = remember(detail.chapters) {
                buildUniqueLazyKeys(detail.chapters) { "${it.index}::${it.url}" }
            }
            LazyColumn(modifier = Modifier.weight(1f)) {
                itemsIndexed(
                    items = detail.chapters,
                    key = { idx, _ -> chapterKeys[idx] },
                    contentType = { _, ch -> if (ch.isVolume) "toc_volume" else "toc_chapter" }
                ) { _, ch ->
                    Text(
                        text = ch.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (ch.isVolume) palette.accent else palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .let { mod ->
                                if (ch.isVolume) mod else mod.clickable { onOpenChapter(ch.index) }
                            }
                            .padding(vertical = 9.dp)
                    )
                    HorizontalDivider(color = palette.divider.copy(alpha = 0.5f))
                }
            }
        }
    }
}

@Composable
internal fun SourceDiagnosticDialog(
    source: BookSourceSummary,
    isDiagnosing: Boolean,
    report: SourceDiagnosticReport?,
    onRetest: () -> Unit,
    onDisableSource: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "书源诊断 · ${source.bookSourceName}",
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = source.bookSourceUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isDiagnosing || report == null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 12.dp)
                    ) {
                        CircularProgressIndicator(
                            color = palette.accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "正在依次体检：搜索 → 详情 → 目录 → ${if (source.bookSourceType == 2) "图片" else "正文"}…",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                } else {
                    report.steps.forEach { step ->
                        val badgeColor = when (step.status) {
                            SourceDiagStatus.PASS -> semanticColors.success
                            SourceDiagStatus.WARN -> semanticColors.warning
                            SourceDiagStatus.FAIL -> semanticColors.danger
                            SourceDiagStatus.SKIPPED -> palette.textSecondary
                        }
                        val badgeText = when (step.status) {
                            SourceDiagStatus.PASS -> "通过"
                            SourceDiagStatus.WARN -> "兜底"
                            SourceDiagStatus.FAIL -> "失败"
                            SourceDiagStatus.SKIPPED -> "跳过"
                        }
                        LuminaSubCard(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = step.stepName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = palette.textPrimary
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (step.elapsedMs > 0L) {
                                            Text(
                                                text = "${step.elapsedMs}ms",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.textSecondary
                                            )
                                        }
                                        Text(
                                            text = badgeText,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = badgeColor
                                        )
                                    }
                                }
                                Text(
                                    text = step.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textPrimary
                                )
                                if (!step.detail.isNullOrBlank()) {
                                    Text(
                                        text = step.detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = palette.divider)
                    Text(
                        text = report.conclusion,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = if (report.steps.any { it.status == SourceDiagStatus.FAIL }) semanticColors.danger else palette.accent
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (report != null && source.enabled && report.steps.any { it.status == SourceDiagStatus.FAIL }) {
                    TextButton(onClick = onDisableSource) {
                        Text("停用该源", color = semanticColors.danger)
                    }
                }
                TextButton(onClick = onRetest, enabled = !isDiagnosing) {
                    Text("重新诊断")
                }
                Button(onClick = onDismiss) {
                    Text("关闭")
                }
            }
        }
    )
}
