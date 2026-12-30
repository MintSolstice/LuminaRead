package com.luminaread.app.ui.source

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luminaread.app.core.model.BookSourceSummary
import com.luminaread.app.data.db.SourceSubscriptionEntity
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaProgressBar
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.LuminaSwitch
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalBottomBarClearance
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaDropdownItem
import com.luminaread.app.ui.glass.LuminaDropdownMenu
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberSemanticColors


@Composable
internal fun ManageSourcesTab(
    isComicMode: Boolean,
    sources: List<BookSourceSummary>,
    selectedGroup: String?,
    searchQuery: String,
    testingUrls: Set<String>,
    testResults: Map<String, String>,
    isBatchTesting: Boolean,
    batchTestDone: Int,
    batchTestTotal: Int,
    failedCount: Int,
    subscriptionCount: Int,
    startPadding: Dp,
    endPadding: Dp,
    onSearchQueryChange: (String) -> Unit,
    onSelectGroup: (String?) -> Unit,
    onOpenSubscriptions: () -> Unit,
    onBatchTest: () -> Unit,
    onDeepTest: () -> Unit,
    onRetestDisabled: () -> Unit,
    onCleanEncrypted: () -> Unit,
    onDisableFailed: () -> Unit,
    onReclassifyAll: () -> Unit,
    onSetFilteredEnabled: (List<String>, Boolean) -> Unit,
    onDeleteFiltered: (List<String>) -> Unit,
    onCopyExportSources: (List<String>) -> Unit = {},
    onExportSourcesToFile: (List<String>) -> Unit = {},
    onToggleEnabled: (BookSourceSummary) -> Unit,
    onToggleType: (BookSourceSummary) -> Unit,
    onTest: (BookSourceSummary) -> Unit,
    onDiagnose: (BookSourceSummary) -> Unit,
    onDelete: (BookSourceSummary) -> Unit,
    onOpenImportMenu: () -> Unit = {}
) {
    val palette = LocalReaderPalette.current
    val bottomClearance = LocalBottomBarClearance.current
    val semanticColors = rememberSemanticColors(palette)
    var showBatchMenu by remember { mutableStateOf(false) }
    var pendingBatchDeleteUrls by remember { mutableStateOf<List<String>?>(null) }
    var pendingDeleteSource by remember { mutableStateOf<BookSourceSummary?>(null) }

    pendingBatchDeleteUrls?.let { urlsToDelete ->
        LuminaAlertDialog(
            onDismissRequest = { pendingBatchDeleteUrls = null },
            title = { Text("批量删除 ${urlsToDelete.size} 个书源？", color = palette.textPrimary) },
            text = {
                Text(
                    text = "将永久删除当前列表中的 ${urlsToDelete.size} 个${if (isComicMode) "漫画" else "小说"}源并同步记录删除状态，建议先导出 JSON 备份。",
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                LuminaPrimaryButton(
                    containerColor = semanticColors.danger,
                    onClick = {
                        onDeleteFiltered(urlsToDelete)
                        pendingBatchDeleteUrls = null
                    }
                ) { Text("确认删除") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = { pendingBatchDeleteUrls = null }) { Text("取消") }
            }
        )
    }

    pendingDeleteSource?.let { srcToDelete ->
        LuminaAlertDialog(
            onDismissRequest = { pendingDeleteSource = null },
            title = { Text("删除书源「${srcToDelete.bookSourceName}」？", color = palette.textPrimary) },
            text = {
                Text(
                    text = "删除后不再参与搜书与发现，已加入书架的书籍可通过「换源」继续阅读。",
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                LuminaPrimaryButton(
                    containerColor = semanticColors.danger,
                    onClick = {
                        onDelete(srcToDelete)
                        pendingDeleteSource = null
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = { pendingDeleteSource = null }) { Text("取消") }
            }
        )
    }

    // 拆分复合分组标签（如 "💯【稳定】; ❕【发现】"）并统计数量，避免大量碎片分组
    val groupCounts = remember(sources) {
        val map = LinkedHashMap<String, Int>()
        var ungrouped = 0
        for (src in sources) {
            val tags = splitSourceGroups(src.bookSourceGroup)
            if (tags.isEmpty()) {
                ungrouped++
            } else {
                tags.forEach { t -> map[t] = (map[t] ?: 0) + 1 }
            }
        }
        val sorted = map.entries.sortedByDescending { it.value }.map { it.key to it.value }
        if (ungrouped > 0) sorted + (UNGROUPED_SOURCE_KEY to ungrouped) else sorted
    }

    val filtered = remember(sources, selectedGroup, searchQuery) {
        val q = searchQuery.trim().lowercase()
        sources.filter { src ->
            val matchGroup = when (selectedGroup) {
                null -> true
                UNGROUPED_SOURCE_KEY -> splitSourceGroups(src.bookSourceGroup).isEmpty()
                else -> selectedGroup in splitSourceGroups(src.bookSourceGroup)
            }
            val matchQuery = q.isEmpty() ||
                src.bookSourceName.lowercase().contains(q) ||
                src.bookSourceUrl.lowercase().contains(q) ||
                src.bookSourceGroup.orEmpty().lowercase().contains(q)
            matchGroup && matchQuery
        }.sortedByDescending { it.enabled } // 启用源优先，已停用源自动沉底
    }
    val enabledList = remember(filtered) { filtered.filter { it.enabled } }
    val disabledList = remember(filtered) { filtered.filter { !it.enabled } }
    val filteredUrls = remember(filtered) { filtered.map { it.bookSourceUrl } }
    val anyDisabled = remember(sources) { sources.any { !it.enabled } }
    val enabledKeys = remember(enabledList) { buildUniqueLazyKeys(enabledList) { it.bookSourceUrl } }
    val disabledKeys = remember(disabledList) { buildUniqueLazyKeys(disabledList) { it.bookSourceUrl } }

    Column(modifier = Modifier.fillMaxSize()) {
        // 顶部单行实时筛选输入框（仅筛选当前舱位：小说源或漫画源）
        if (sources.isNotEmpty()) {
            LuminaSingleLineSearchBar(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = if (isComicMode) "筛选漫画源名称 / 网址 / 分组..." else "筛选小说源名称 / 网址 / 分组...",
                height = 42.dp,
                cornerRadius = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, top = 4.dp, bottom = 6.dp)
            )
        }

        // 工具条：一键测速 / 停用失效 / 智能归类 / 批量更多菜单
        if (sources.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassPill(
                        selected = isBatchTesting,
                        modifier = Modifier.luminaPressable(pressedScale = 0.95f, onClick = onBatchTest)
                    ) {
                        val fg = if (isBatchTesting) LocalContentColor.current else palette.accent
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isBatchTesting) Icons.Outlined.Stop else Icons.Outlined.Bolt,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isBatchTesting) "停止 ($batchTestDone/$batchTestTotal)" else "测速${if (isComicMode) "漫画" else "小说"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = fg
                            )
                        }
                    }
                    GlassPill(
                        selected = false,
                        modifier = Modifier.luminaPressable(pressedScale = 0.95f, onClick = onReclassifyAll)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoFixHigh,
                                contentDescription = null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "智能归类",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textPrimary
                            )
                        }
                    }
                    GlassPill(
                        selected = false,
                        modifier = Modifier.luminaPressable(pressedScale = 0.95f, onClick = onOpenSubscriptions)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Link,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "我的订阅 ($subscriptionCount)",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textPrimary
                            )
                        }
                    }
                    if (failedCount > 0) {
                        GlassPill(
                            selected = false,
                            modifier = Modifier.luminaPressable(pressedScale = 0.95f, onClick = onDisableFailed)
                        ) {
                            Text(
                                text = "停用失效 ($failedCount)",
                                style = MaterialTheme.typography.labelMedium,
                                color = semanticColors.danger,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
                Box {
                    IconButton(
                        onClick = { showBatchMenu = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = "批量操作",
                            tint = palette.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    LuminaDropdownMenu(
                        expanded = showBatchMenu,
                        onDismissRequest = { showBatchMenu = false }
                    ) {
                        val urls = filteredUrls
                        LuminaDropdownItem(
                            text = "深度体检（搜书+目录）",
                            leadingIcon = Icons.Outlined.Speed,
                            onClick = {
                                showBatchMenu = false
                                onDeepTest()
                            }
                        )
                        if (anyDisabled) {
                            LuminaDropdownItem(
                                text = "复测已停用源（复活检测）",
                                leadingIcon = Icons.Outlined.Refresh,
                                onClick = {
                                    showBatchMenu = false
                                    onRetestDisabled()
                                }
                            )
                        }
                        LuminaDropdownItem(
                            text = "清理异次元加密不兼容源",
                            leadingIcon = Icons.Outlined.AutoFixHigh,
                            onClick = {
                                showBatchMenu = false
                                onCleanEncrypted()
                            }
                        )
                        HorizontalDivider(color = palette.divider.copy(alpha = 0.6f))
                        if (urls.isNotEmpty()) {
                            LuminaDropdownItem(
                                text = "复制当前列表 JSON (${urls.size})",
                                leadingIcon = Icons.Outlined.ContentCopy,
                                onClick = {
                                    showBatchMenu = false
                                    onCopyExportSources(urls)
                                }
                            )
                            LuminaDropdownItem(
                                text = "导出当前列表到文件 (${urls.size})",
                                leadingIcon = Icons.Outlined.FileDownload,
                                onClick = {
                                    showBatchMenu = false
                                    onExportSourcesToFile(urls)
                                }
                            )
                            HorizontalDivider(color = palette.divider.copy(alpha = 0.6f))
                        }
                        LuminaDropdownItem(
                            text = "启用当前列表 (${urls.size})",
                            onClick = {
                                showBatchMenu = false
                                onSetFilteredEnabled(urls, true)
                            }
                        )
                        LuminaDropdownItem(
                            text = "停用当前列表 (${urls.size})",
                            onClick = {
                                showBatchMenu = false
                                onSetFilteredEnabled(urls, false)
                            }
                        )
                        LuminaDropdownItem(
                            text = "删除当前列表 (${urls.size})",
                            leadingIcon = Icons.Outlined.DeleteOutline,
                            destructive = true,
                            onClick = {
                                showBatchMenu = false
                                if (urls.isNotEmpty()) {
                                    pendingBatchDeleteUrls = urls
                                }
                            }
                        )
                    }
                }
            }
            if (isBatchTesting && batchTestTotal > 0) {
                LuminaProgressBar(
                    progress = { batchTestDone.toFloat() / batchTestTotal.coerceAtLeast(1).toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = startPadding, end = endPadding, bottom = 6.dp)
                        .height(3.dp)
                )
            }
        }

        if (groupCounts.isNotEmpty()) {
            var expandAllGroups by remember { mutableStateOf(false) }
            val regularCount = remember(groupCounts) { groupCounts.count { it.first != UNGROUPED_SOURCE_KEY } }
            val groupOptions = remember(groupCounts, sources.size, selectedGroup, expandAllGroups) {
                val ungroupedPair = groupCounts.firstOrNull { it.first == UNGROUPED_SOURCE_KEY }
                val regular = groupCounts.filter { it.first != UNGROUPED_SOURCE_KEY }
                val visibleRegular = if (expandAllGroups) {
                    regular.toMutableList()
                } else {
                    regular.take(MAX_VISIBLE_GROUP_PILLS).toMutableList()
                }
                if (selectedGroup != null && selectedGroup != UNGROUPED_SOURCE_KEY && visibleRegular.none { it.first == selectedGroup }) {
                    regular.firstOrNull { it.first == selectedGroup }?.let { visibleRegular.add(0, it) }
                }
                val combined = if (ungroupedPair != null) visibleRegular + ungroupedPair else visibleRegular
                val base = listOf("" to "全部 (${sources.size})") + combined.map { (key, count) ->
                    val label = if (key == UNGROUPED_SOURCE_KEY) "未分组" else key
                    key to "$label ($count)"
                }
                if (!expandAllGroups && regularCount > MAX_VISIBLE_GROUP_PILLS) {
                    base + ("__expand_more_groups__" to "更多分组 (+${regularCount - MAX_VISIBLE_GROUP_PILLS})")
                } else base
            }
            GlassSlidingPillRow(
                options = groupOptions,
                selected = selectedGroup.orEmpty(),
                onSelect = { key ->
                    if (key == "__expand_more_groups__") {
                        expandAllGroups = true
                    } else {
                        onSelectGroup(key.takeIf { it.isNotEmpty() })
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, top = 2.dp, bottom = 4.dp)
            )
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 28.dp)
                ) {
                    Text(
                        text = when {
                            sources.isEmpty() && isComicMode -> "还没有导入漫画书源"
                            sources.isEmpty() -> "还没有导入小说书源"
                            else -> "当前筛选条件下没有匹配的源"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary
                    )
                    Text(
                        text = when {
                            sources.isEmpty() -> "可粘贴订阅链接或导入本地 JSON 书源"
                            else -> "换个关键词或分组试试"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    if (sources.isEmpty()) {
                        LuminaPrimaryButton(onClick = onOpenImportMenu) {
                            Text(if (isComicMode) "立即导入漫画源" else "立即导入书源")
                        }
                    } else if (searchQuery.isNotBlank() || selectedGroup != null) {
                        LuminaSecondaryButton(
                            onClick = {
                                onSearchQueryChange("")
                                onSelectGroup(null)
                            }
                        ) { Text("清空筛选条件") }
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = startPadding,
                    end = endPadding,
                    top = 6.dp,
                    bottom = bottomClearance
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(
                    items = enabledList,
                    key = { idx, _ -> enabledKeys[idx] },
                    contentType = { _, _ -> "source_manage_card" }
                ) { _, src ->
                    SourceManageCard(
                        src = src,
                        isTesting = testingUrls.contains(src.bookSourceUrl),
                        testInfo = testResults[src.bookSourceUrl],
                        onToggleEnabled = onToggleEnabled,
                        onToggleType = onToggleType,
                        onTest = onTest,
                        onDiagnose = onDiagnose,
                        onDelete = { pendingDeleteSource = it }
                    )
                }
                if (disabledList.isNotEmpty()) {
                    item(key = "__disabled_header__", contentType = "disabled_divider") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (enabledList.isEmpty()) 2.dp else 10.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f), color = palette.divider)
                            Text(
                                text = "已停用 (${disabledList.size}) · 不参与搜书与发现",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f), color = palette.divider)
                        }
                    }
                    itemsIndexed(
                        items = disabledList,
                        key = { idx, _ -> disabledKeys[idx] },
                        contentType = { _, _ -> "source_manage_card" }
                    ) { _, src ->
                        SourceManageCard(
                            src = src,
                            isTesting = testingUrls.contains(src.bookSourceUrl),
                            testInfo = testResults[src.bookSourceUrl],
                            onToggleEnabled = onToggleEnabled,
                            onToggleType = onToggleType,
                            onTest = onTest,
                            onDiagnose = onDiagnose,
                            onDelete = { pendingDeleteSource = it }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceManageCard(
    src: BookSourceSummary,
    isTesting: Boolean,
    testInfo: String?,
    onToggleEnabled: (BookSourceSummary) -> Unit,
    onToggleType: (BookSourceSummary) -> Unit,
    onTest: (BookSourceSummary) -> Unit,
    onDiagnose: (BookSourceSummary) -> Unit,
    onDelete: (BookSourceSummary) -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val semanticColors = rememberSemanticColors(palette)
    val badgeShape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) * 0.42f).coerceIn(4.dp, 7.dp))
    }
    GlassSurface(
        tier = GlassTier.CARD,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (src.enabled) 1f else 0.58f)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = src.bookSourceName,
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .clip(badgeShape)
                                .background(
                                    if (src.bookSourceType == 2) palette.accent.copy(alpha = 0.16f)
                                    else palette.surfaceVariant.copy(alpha = 0.6f)
                                )
                                .luminaPressable(pressedScale = 0.96f) { onToggleType(src) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SwapHoriz,
                                contentDescription = null,
                                tint = if (src.bookSourceType == 2) palette.accent else palette.textSecondary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = if (src.bookSourceType == 2) "转小说" else "转漫画",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (src.bookSourceType == 2) palette.accent else palette.textSecondary
                            )
                        }
                        if (src.requiresWebView) {
                            Box(
                                modifier = Modifier
                                    .clip(badgeShape)
                                    .background(semanticColors.warning.copy(alpha = 0.16f))
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "需WebView",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semanticColors.warning
                                )
                            }
                        }
                    }
                    Text(
                        text = src.bookSourceUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                LuminaSwitch(
                    checked = src.enabled,
                    onCheckedChange = { onToggleEnabled(src) }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = when {
                        isTesting -> "正在测速..."
                        testInfo != null -> testInfo
                        src.respondTime in 1L..60_000L -> "延迟 ${src.respondTime}ms"
                        !src.bookSourceGroup.isNullOrBlank() -> "分组：${src.bookSourceGroup}"
                        else -> "未分组"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        testInfo?.startsWith("可用") == true -> semanticColors.success
                        testInfo?.startsWith("失败") == true -> semanticColors.danger
                        else -> palette.textSecondary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(badgeShape)
                            .background(palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.10f))
                            .luminaPressable(pressedScale = 0.94f) { onDiagnose(src) }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("诊断", style = MaterialTheme.typography.labelMedium, color = palette.accent)
                    }
                    Row(
                        modifier = Modifier
                            .clip(badgeShape)
                            .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.50f else 0.68f))
                            .luminaPressable(enabled = !isTesting, pressedScale = 0.94f) { onTest(src) }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.Speed,
                            null,
                            tint = if (isTesting) palette.textSecondary.copy(alpha = 0.5f) else palette.textPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            "测试",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isTesting) palette.textSecondary.copy(alpha = 0.5f) else palette.textPrimary
                        )
                    }
                    IconButton(
                        onClick = { onDelete(src) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "删除书源",
                            tint = semanticColors.danger,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SourceSubscriptionsDialog(
    subscriptions: List<SourceSubscriptionEntity>,
    isSyncing: Boolean,
    onSyncOne: (String) -> Unit,
    onSyncAll: () -> Unit,
    onToggleAutoSync: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onAddNew: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    var pendingDeleteSub by remember { mutableStateOf<SourceSubscriptionEntity?>(null) }

    pendingDeleteSub?.let { sub ->
        LuminaAlertDialog(
            onDismissRequest = { pendingDeleteSub = null },
            title = { Text("删除订阅「${sub.name}」？", color = palette.textPrimary) },
            text = { Text("仅移除该订阅记录，不会删除已导入的书源。", color = palette.textSecondary) },
            confirmButton = {
                LuminaPrimaryButton(
                    containerColor = semanticColors.danger,
                    onClick = {
                        onDelete(sub.url)
                        pendingDeleteSub = null
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = { pendingDeleteSub = null }) { Text("取消") }
            }
        )
    }
    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("我的书源订阅", color = palette.textPrimary)
                if (subscriptions.isNotEmpty()) {
                    TextButton(onClick = onSyncAll, enabled = !isSyncing) {
                        Text(if (isSyncing) "同步中…" else "全部同步", color = palette.accent)
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "增量同步不会覆盖你手动停用的失效书源。",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                if (subscriptions.isEmpty()) {
                    Text(
                        text = "暂无保存的订阅记录。通过「订阅 URL 导入」添加后会自动归档在此处。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    val subKeys = remember(subscriptions) {
                        buildUniqueLazyKeys(subscriptions) { it.url }
                    }
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((subscriptions.size * 86).coerceIn(100, 320).dp)
                    ) {
                        itemsIndexed(
                            items = subscriptions,
                            key = { idx, _ -> subKeys[idx] },
                            contentType = { _, _ -> "source_subscription_row" }
                        ) { _, sub ->
                            LuminaSubCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(10.dp)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = sub.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = sub.url,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        LuminaSwitch(
                                            checked = sub.autoSync,
                                            onCheckedChange = { onToggleAutoSync(sub.url, it) }
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        val statusText = when {
                                            !sub.lastError.isNullOrBlank() -> "失败：${sub.lastError.take(18)}"
                                            sub.lastImportedCount > 0 -> "共 ${sub.lastImportedCount} 条 · 上次新增 ${sub.lastAddedCount}"
                                            else -> "待同步"
                                        }
                                        Text(
                                            text = statusText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (!sub.lastError.isNullOrBlank()) semanticColors.danger else palette.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            TextButton(
                                                onClick = { onSyncOne(sub.url) },
                                                enabled = !isSyncing,
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                            ) {
                                                Text("同步", color = palette.accent)
                                            }
                                            IconButton(
                                                onClick = { pendingDeleteSub = sub },
                                                modifier = Modifier.size(30.dp)
                                            ) {
                                                Icon(
                                                    Icons.Outlined.DeleteOutline,
                                                    contentDescription = "删除订阅",
                                                    tint = semanticColors.danger,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            LuminaPrimaryButton(onClick = onAddNew) { Text("新增订阅") }
        },
        dismissButton = {
            LuminaSecondaryButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
