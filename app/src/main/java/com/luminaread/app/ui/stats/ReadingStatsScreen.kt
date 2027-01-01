package com.luminaread.app.ui.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.core.model.BookReadingStat
import com.luminaread.app.core.model.DailyReadingStat
import com.luminaread.app.ui.adaptive.LocalAdaptiveContentInsets
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.components.LuminaProgressBar
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.FloatingGlassHeaderScaffold
import com.luminaread.app.ui.glass.GlassOpticalRole
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalBottomBarClearance
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.luminaTierShape
import com.luminaread.app.ui.glass.staggeredEntrance
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import com.luminaread.app.viewmodel.AppServices
import com.luminaread.app.viewmodel.StatsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 热力图正方形网格纯几何计算契约（消除宽屏平板被拉扁问题，支持单测锁定）。
 */
internal data class HeatmapCellGeometry(
    val cellSizePx: Float,
    val gapPx: Float,
    val leftOffsetPx: Float,
    val topOffsetPx: Float
)

internal fun computeSquareHeatmapGeometry(
    canvasWidth: Float,
    canvasHeight: Float,
    cols: Int,
    rows: Int,
    gapPx: Float,
    leftAxisPx: Float,
    topAxisPx: Float
): HeatmapCellGeometry {
    val safeCols = cols.coerceAtLeast(1)
    val safeRows = rows.coerceAtLeast(1)
    val availW = (canvasWidth - leftAxisPx).coerceAtLeast(16f)
    val availH = (canvasHeight - topAxisPx).coerceAtLeast(16f)
    val maxCellByW = (availW - gapPx * (safeCols - 1)) / safeCols
    val maxCellByH = (availH - gapPx * (safeRows - 1)) / safeRows
    val cellSize = min(maxCellByW, maxCellByH).coerceAtLeast(2f)
    val gridW = cellSize * safeCols + gapPx * (safeCols - 1)
    val gridH = cellSize * safeRows + gapPx * (safeRows - 1)
    val leftOffset = leftAxisPx + ((availW - gridW) * 0.5f).coerceAtLeast(0f)
    val topOffset = topAxisPx + ((availH - gridH) * 0.5f).coerceAtLeast(0f)
    return HeatmapCellGeometry(
        cellSizePx = cellSize,
        gapPx = gapPx,
        leftOffsetPx = leftOffset,
        topOffsetPx = topOffset
    )
}

/**
 * 独立清晰低阶可见热力图色阶：
 * - 当全局强调色与纸面背景极低对比（如浅底雪白、深底墨黑）时自动锚定清晰高对比基色；
 * - 4 档非零色阶呈明确递进，杜绝低阶格子在浅/深底隐身。
 */
internal fun resolveHeatmapAccentBase(
    accent: Color,
    surface: Color,
    isDark: Boolean
): Color {
    val ratio = ReaderThemes.contrastRatio(accent, surface)
    if (ratio >= 2.8) return accent
    return if (isDark) Color(0xFF6BC7AE) else Color(0xFF2F6658)
}

internal fun resolveHeatmapCellColor(
    minutes: Int,
    accent: Color,
    surface: Color,
    surfaceVariant: Color,
    isDark: Boolean
): Color {
    val emptyTile = if (isDark) {
        lerp(surfaceVariant, Color.White, 0.06f)
    } else {
        lerp(surfaceVariant, Color.Black, 0.04f)
    }
    if (minutes <= 0) return emptyTile
    val base = resolveHeatmapAccentBase(accent, surface, isDark)
    val t = when {
        minutes < 15 -> 0.34f
        minutes < 35 -> 0.56f
        minutes < 60 -> 0.78f
        else -> 1.0f
    }
    return lerp(emptyTile, base, t)
}

data class RhythmBucket(
    val id: String,
    val label: String,
    val rangeHint: String,
    val totalSeconds: Int,
    val share: Float
) {
    val minutes: Int get() = (totalSeconds / 60f).roundToInt()
}

/**
 * 基于真实阅读会话开始小时 `(hourOfDay in 0..23, durationSeconds)` 聚合 4 时段阅读节律。
 */
internal fun aggregateReadingRhythmBuckets(sessions: List<Pair<Int, Int>>): List<RhythmBucket> {
    var morning = 0   // 05..11
    var afternoon = 0 // 12..17
    var evening = 0   // 18..21
    var lateNight = 0 // 22..04
    for ((hourRaw, secRaw) in sessions) {
        val sec = secRaw.coerceAtLeast(0)
        if (sec <= 0) continue
        val h = ((hourRaw % 24) + 24) % 24
        when (h) {
            in 5..11 -> morning += sec
            in 12..17 -> afternoon += sec
            in 18..21 -> evening += sec
            else -> lateNight += sec
        }
    }
    val total = (morning + afternoon + evening + lateNight).toFloat()
    fun shareOf(v: Int): Float = if (total > 0f) (v / total).coerceIn(0f, 1f) else 0f
    return listOf(
        RhythmBucket("morning", "清晨", "05-12点", morning, shareOf(morning)),
        RhythmBucket("afternoon", "午后", "12-18点", afternoon, shareOf(afternoon)),
        RhythmBucket("evening", "傍晚", "18-22点", evening, shareOf(evening)),
        RhythmBucket("late_night", "深夜", "22-05点", lateNight, shareOf(lateNight))
    )
}

@Composable
fun ReadingStatsScreen(
    viewModel: StatsViewModel,
    onOpenBook: (String) -> Unit,
    onOpenNotesHub: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val isActiveTab = com.luminaread.app.ui.glass.LocalIsActiveTab.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val defaultRhythmBuckets = remember { aggregateReadingRhythmBuckets(emptyList()) }
    val totalNotesCount = state.totalNotesCount
    val withNoteCount = state.withNoteCount
    val rhythmBuckets = state.rhythmBuckets.ifEmpty { defaultRhythmBuckets }

    // 彻底移除后台常驻 Room Flow 监听：阅读期间每 15 秒刷盘零唤醒统计页，仅切入统计页或回前台时按需签名刷新
    LaunchedEffect(isActiveTab) {
        if (isActiveTab) {
            viewModel.refresh()
        }
    }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner, isActiveTab) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && isActiveTab) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val adaptiveInsets = LocalAdaptiveContentInsets.current
    val startPadding = adaptiveInsets.contentStart
    val endPadding = adaptiveInsets.contentEnd
    val summary = state.summary
    val weekMinutes = state.weekMinutes
    val last30Days = state.last30Days
    val last112Days = state.last112Days

    val metrics = remember(summary, weekMinutes) {
        listOf(
            MetricData("今日阅读", formatMinutes(summary.todayMinutes), "今日专注累计", Icons.Outlined.Schedule),
            MetricData("近 7 日累计", formatMinutes(weekMinutes), "近 7 日活跃", Icons.AutoMirrored.Outlined.TrendingUp),
            MetricData("总计阅读", formatMinutes(summary.totalMinutes), "已读完 ${summary.totalBooksFinished} 本", Icons.Outlined.AutoStories),
            MetricData(
                "平均读速",
                if (summary.avgCharsPerMinute > 0) "${summary.avgCharsPerMinute} 字/分" else "--",
                if (summary.avgCharsPerMinute > 0) "累计 ${(summary.totalCharsRead / 1000).coerceAtLeast(0)}k 字" else "手动翻页后自动统计",
                Icons.Outlined.Speed
            )
        )
    }

    val bodyRevealAlphaState = animateFloatAsState(
        targetValue = if (state.hasLoadedOnce || summary.totalMinutes > 0) 1f else 0.35f,
        animationSpec = LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config),
        label = "stats_body_reveal"
    )

    val bottomClearance = LocalBottomBarClearance.current

    FloatingGlassHeaderScaffold(
        modifier = modifier,
        defaultHeaderHeight = 68.dp,
        headerHorizontalStart = startPadding,
        headerHorizontalEnd = endPadding,
        headerTopPadding = 8.dp,
        extraTopClearance = 8.dp,
        headerContent = { headerBackdrop ->
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopCenter
            ) {
                GlassSurface(
                    tier = GlassTier.CHROME,
                    backdrop = headerBackdrop,
                    scrollAdaptive = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 1040.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                text = "阅读统计",
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = FontFamily.Serif,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 23.sp,
                                    lineHeight = 27.sp,
                                    letterSpacing = (-0.3).sp
                                ),
                                color = palette.textPrimary
                            )
                            Text(
                                text = "仅计入前台活跃阅读时长",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                        }
                        val isStreakActive = summary.streakDays >= 1
                        val streakShape = remember(config.cornerRadiusStyle) {
                            luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
                        }
                        val streakAccent = com.luminaread.app.ui.glass.readableAccentOnGlass(
                            palette.accent,
                            palette.isDark,
                            palette.textPrimary
                        )
                        val streakBg = if (isStreakActive) {
                            palette.accent.copy(alpha = if (palette.isDark) 0.20f else 0.11f)
                        } else {
                            palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.48f else 0.72f)
                        }
                        val streakBorder = if (isStreakActive) {
                            palette.accent.copy(alpha = if (palette.isDark) 0.38f else 0.24f)
                        } else {
                            palette.divider.copy(alpha = 0.65f)
                        }
                        val streakIconTint = if (isStreakActive) {
                            streakAccent
                        } else {
                            palette.textSecondary.copy(alpha = 0.78f)
                        }
                        val streakTextColor = if (isStreakActive) streakAccent else palette.textSecondary
                        Row(
                            modifier = Modifier
                                .clip(streakShape)
                                .background(streakBg, streakShape)
                                .border(if (isStreakActive) 0.65.dp else 0.5.dp, streakBorder, streakShape)
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LocalFireDepartment,
                                contentDescription = null,
                                tint = streakIconTint,
                                modifier = Modifier.size(if (isStreakActive) 16.dp else 15.dp)
                            )
                            Text(
                                text = "连续 ${summary.streakDays} 天",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (isStreakActive) FontWeight.SemiBold else FontWeight.Medium,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = streakTextColor
                            )
                        }
                    }
                }
            }
        },
        bodyContent = { topHeaderClearance ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = startPadding, end = endPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 1040.dp)
                        .graphicsLayer {
                            val a = bodyRevealAlphaState.value
                            if (a < 0.999f) alpha = a
                        }
                        .background(Color.Transparent),
                    contentPadding = PaddingValues(
                        top = topHeaderClearance,
                        bottom = bottomClearance
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {

        // 顶部焦点区：平板宽屏将「今日阅读目标环 + 全书笔记与金句」并排为双栏仪表盘，消除超宽留白
        if (layout.isExpanded) {
            item(key = "hero_goal_and_notes_row", contentType = "hero_goal_and_notes_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(modifier = Modifier.weight(1.15f)) {
                        DailyGoalRingCard(
                            todayMinutes = summary.todayMinutes,
                            goalMinutes = state.dailyGoalMinutes,
                            onSelectGoal = viewModel::updateDailyGoalMinutes
                        )
                    }
                    Box(modifier = Modifier.weight(0.85f)) {
                        NotesHubEntryCard(
                            totalCount = totalNotesCount,
                            withNoteCount = withNoteCount,
                            onClick = onOpenNotesHub
                        )
                    }
                }
            }
        } else {
            // 全书笔记与金句液态玻璃入口卡
            item(key = "notes_hub_entry", contentType = "notes_hub_entry") {
                NotesHubEntryCard(
                    totalCount = totalNotesCount,
                    withNoteCount = withNoteCount,
                    onClick = onOpenNotesHub
                )
            }

            // 今日阅读目标进度环
            item(key = "daily_goal_ring", contentType = "daily_goal_ring") {
                DailyGoalRingCard(
                    todayMinutes = summary.todayMinutes,
                    goalMinutes = state.dailyGoalMinutes,
                    onSelectGoal = viewModel::updateDailyGoalMinutes
                )
            }
        }

        // 核心大字指标卡
        item(key = "core_metrics", contentType = "core_metrics") {
            if (layout.isExpanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    metrics.forEach { m ->
                        MetricCard(data = m, modifier = Modifier.weight(1f))
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricCard(data = metrics[0], modifier = Modifier.weight(1f))
                        MetricCard(data = metrics[1], modifier = Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricCard(data = metrics[2], modifier = Modifier.weight(1f))
                        MetricCard(data = metrics[3], modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // 近 7/30 天柔光渐变柱状图 + 16 周正方形热力图（>= 960dp 宽屏舒朗并排，840~959dp 窄宽屏通栏上下排布零挤压）
        item(key = "charts_row", contentType = "charts_row") {
            if (layout.shouldUseSideBySideStatsCharts) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ReadingDurationBarChartCard(days30 = last30Days, modifier = Modifier.weight(1.15f))
                    ReadingHeatmapCard(days = last112Days, modifier = Modifier.weight(1.15f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ReadingDurationBarChartCard(days30 = last30Days, modifier = Modifier.fillMaxWidth())
                    ReadingHeatmapCard(days = last112Days, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // 杂志级阅读节律分布卡（基于近 30 天真实 ReadingSession 时段 + 工作日/周末对比）
        item(key = "reading_rhythm", contentType = "reading_rhythm") {
            ReadingRhythmCard(
                buckets = rhythmBuckets,
                last30Days = last30Days
            )
        }

        // 单书阅读排行榜
        item(key = "top_books_header", contentType = "top_books_header") {
            Text(
                text = "阅读投入排行",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        if (summary.topBooks.isEmpty()) {
            item(key = "top_books_empty", contentType = "top_books_empty") {
                GlassSurface(
                    tier = GlassTier.CARD,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "翻开一本书开始阅读，这里将记录你的每一段时光",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        } else if (layout.isExpanded) {
            val topPairs = summary.topBooks.chunked(2)
            items(
                items = topPairs,
                key = { pair -> "top_pair_${pair.first().bookId}" },
                contentType = { "top_book_pair_row" }
            ) { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    pair.forEach { item ->
                        val bookEntity = state.bookProgressMap[item.bookId]
                        Box(modifier = Modifier.weight(1f)) {
                            TopBookRow(
                                stat = item,
                                coverPath = item.coverPath ?: bookEntity?.coverPath,
                                progress = bookEntity?.overallProgress ?: item.progress,
                                onClick = { onOpenBook(item.bookId) }
                            )
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            items(
                items = summary.topBooks,
                key = { it.bookId },
                contentType = { "top_book_row" }
            ) { item ->
                val bookEntity = state.bookProgressMap[item.bookId]
                TopBookRow(
                    stat = item,
                    coverPath = item.coverPath ?: bookEntity?.coverPath,
                    progress = bookEntity?.overallProgress ?: item.progress,
                    onClick = { onOpenBook(item.bookId) }
                )
            }
        }
                }
            }
        }
    )
}

private data class MetricData(
    val label: String,
    val value: String,
    val subtext: String,
    val icon: ImageVector
)

@Composable
private fun NotesHubEntryCard(
    totalCount: Int,
    withNoteCount: Int,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val pillShape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }

    GlassSurface(
        tier = GlassTier.CARD,
        modifier = Modifier
            .fillMaxWidth()
            .staggeredEntrance(0)
            .luminaPressable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.FormatQuote,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "全书笔记与金句",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary
                )
                Text(
                    text = if (totalCount > 0) {
                        "$totalCount 条金句 · $withNoteCount 条批注 · 检索与导出"
                    } else {
                        "跨书检索 · 回跳原文 · 导出 Markdown"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .clip(pillShape)
                    .background(
                        palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.10f),
                        pillShape
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (totalCount > 0) "$totalCount 条" else "查看",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = palette.accent
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "进入全书笔记与金句",
                tint = palette.textSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun MetricCard(
    data: MetricData,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    GlassSurface(
        tier = GlassTier.CARD,
        opticalRole = GlassOpticalRole.TILE,
        modifier = modifier.staggeredEntrance(1)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = data.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textSecondary
                )
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.11f))
                        .border(0.6.dp, palette.accent.copy(alpha = if (palette.isDark) 0.32f else 0.20f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(data.icon, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = data.value,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = palette.textPrimary,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = data.subtext,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
        }
    }
}

/**
 * Apple 健康级阅读时长柱状图：
 * - 右上角紧凑「7天 | 30天」智能切换，有记录天数 <= 10 时默认自动选近 7 天，柱体舒展饱满；
 * - 垂直柔光渐变柱体 + 均值参考虚线；
 * - 点击任意柱子弹出顶部防裁切浮标气泡 + 竖直引导细线。
 */
@Composable
private fun ReadingDurationBarChartCard(
    days30: List<DailyReadingStat>,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val activeDaysCount = remember(days30) { days30.count { it.durationMinutes > 0 } }
    var manualRange by remember { mutableStateOf<Int?>(null) }
    val selectedRange = manualRange ?: if (activeDaysCount <= 10) 7 else 30
    val days = remember(days30, selectedRange) {
        if (selectedRange == 7) days30.takeLast(7) else days30
    }
    val maxMinutes = remember(days) { (days.maxOfOrNull { it.durationMinutes } ?: 30).coerceAtLeast(15) }
    val avgMinutes = remember(days, selectedRange) {
        val sample = if (selectedRange == 7) days else days.takeLast(7)
        if (sample.isEmpty()) 0f else sample.sumOf { it.durationMinutes }.toFloat() / sample.size
    }
    var selectedIdx by remember(selectedRange, days) { mutableStateOf<Int?>(null) }
    val chartAccent = remember(palette.accent, palette.surface, palette.isDark) {
        resolveHeatmapAccentBase(palette.accent, palette.surface, palette.isDark)
    }
    val capsuleShape = remember { luminaCapsuleShape() }

    GlassSurface(
        tier = GlassTier.CARD,
        modifier = modifier.staggeredEntrance(2)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "近 $selectedRange 天阅读时长",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary
                    )
                    val selected = selectedIdx?.let { days.getOrNull(it) }
                    Text(
                        text = if (selected != null) {
                            "${selected.dateLabel} · ${selected.durationMinutes} 分钟"
                        } else {
                            "${if (selectedRange == 7) "日均" else "7 日日均"} ${avgMinutes.roundToInt()} 分钟 · 峰值 ${maxMinutes} 分钟"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (selected != null) chartAccent else palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                val flatTrack = config.eInkFastMode || config.glassMode == com.luminaread.app.data.prefs.GlassMode.PURE_PAPER
                val segGlaze = remember(
                    palette.accent,
                    palette.textPrimary,
                    palette.surface,
                    palette.isDark,
                    config.glassMode,
                    config.eInkFastMode,
                    config.controlSurfaceStyle
                ) {
                    AccentGlazeTokens.segmentedThumb(
                        accent = palette.accent,
                        textPrimary = palette.textPrimary,
                        isDark = palette.isDark,
                        config = config,
                        surfaceColor = palette.surface
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(capsuleShape)
                        .background(
                            if (palette.isDark) Color.White.copy(alpha = if (flatTrack) 0.12f else 0.10f)
                            else Color(0xFF0F172A).copy(alpha = if (flatTrack) 0.10f else 0.09f),
                            capsuleShape
                        )
                        .border(
                            0.5.dp,
                            if (palette.isDark) Color.White.copy(alpha = 0.09f)
                            else Color(0xFF0F172A).copy(alpha = 0.07f),
                            capsuleShape
                        )
                        .padding(2.5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(7 to "7天", 30 to "30天").forEach { (rangeValue, label) ->
                        val active = selectedRange == rangeValue
                        Box(
                            modifier = Modifier
                                .then(
                                    if (active && segGlaze.shadowElevation > 0.dp) {
                                        Modifier.shadow(
                                            elevation = segGlaze.shadowElevation,
                                            shape = capsuleShape,
                                            clip = false,
                                            ambientColor = segGlaze.ambientShadowColor,
                                            spotColor = segGlaze.spotShadowColor
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clip(capsuleShape)
                                .then(
                                    if (active) {
                                        Modifier
                                            .background(segGlaze.fillBrush, capsuleShape)
                                            .border(0.75.dp, segGlaze.borderBrush, capsuleShape)
                                    } else {
                                        Modifier
                                    }
                                )
                                .luminaPressable(pressedScale = 0.96f) { manualRange = rangeValue }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (active) segGlaze.contentColor else palette.textSecondary
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp)
                    .pointerInput(days) {
                        detectTapGestures { offset ->
                            if (days.isEmpty()) return@detectTapGestures
                            val step = size.width.toFloat() / days.size.coerceAtLeast(1)
                            val idx = (offset.x / step).toInt().coerceIn(0, days.lastIndex)
                            selectedIdx = if (selectedIdx == idx) null else idx
                        }
                    }
            ) {
                val topReserve = 28.dp.toPx()
                val bottomReserve = 6.dp.toPx()
                val baselineY = size.height - bottomReserve
                val plotHeight = (baselineY - topReserve).coerceAtLeast(36f)
                val step = size.width / days.size.coerceAtLeast(1)
                val isWeekly = days.size <= 7
                val barW = if (isWeekly) {
                    (step * 0.44f).coerceIn(14.dp.toPx(), 30.dp.toPx())
                } else {
                    (step * 0.62f).coerceAtLeast(3.dp.toPx())
                }
                val cornerPx = min(if (isWeekly) 7.dp.toPx() else 4.dp.toPx(), barW * 0.5f)
                val barCorner = CornerRadius(cornerPx, cornerPx)

                // 参考基线与 50% 辅助线
                drawLine(
                    color = palette.divider,
                    start = Offset(0f, baselineY),
                    end = Offset(size.width, baselineY),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = palette.divider.copy(alpha = 0.45f),
                    start = Offset(0f, topReserve + plotHeight * 0.5f),
                    end = Offset(size.width, topReserve + plotHeight * 0.5f),
                    strokeWidth = 0.8.dp.toPx()
                )

                // 垂直柔光渐变柱体
                days.forEachIndexed { idx, day ->
                    val frac = (day.durationMinutes.toFloat() / maxMinutes).coerceIn(0f, 1f)
                    val h = if (day.durationMinutes > 0) (plotHeight * frac).coerceAtLeast(6.dp.toPx()) else 3.dp.toPx()
                    val x = idx * step + (step - barW) / 2f
                    val y = baselineY - h
                    val isSelected = selectedIdx == idx

                    if (day.durationMinutes > 0) {
                        if (isSelected && !config.eInkFastMode) {
                            // 选中柱体柔和强调色外辉光，提升交互景深层次
                            drawRoundRect(
                                color = chartAccent.copy(alpha = if (palette.isDark) 0.28f else 0.20f),
                                topLeft = Offset(x - 1.5.dp.toPx(), y - 1.5.dp.toPx()),
                                size = Size(barW + 3.dp.toPx(), h + 2.dp.toPx()),
                                cornerRadius = CornerRadius(cornerPx + 1.5.dp.toPx(), cornerPx + 1.5.dp.toPx()),
                                style = Stroke(width = 2.6.dp.toPx())
                            )
                        }
                        val topAlpha = if (isSelected) 1f else 0.86f
                        val bottomAlpha = if (isSelected) 0.56f else 0.28f
                        val brush = Brush.verticalGradient(
                            colors = listOf(
                                chartAccent.copy(alpha = topAlpha),
                                chartAccent.copy(alpha = bottomAlpha)
                            ),
                            startY = y,
                            endY = baselineY
                        )
                        drawRoundRect(
                            brush = brush,
                            topLeft = Offset(x, y),
                            size = Size(barW, h),
                            cornerRadius = barCorner
                        )
                        if (!config.eInkFastMode && h > 10.dp.toPx()) {
                            // 顶部细微光学高光棱
                            drawLine(
                                color = Color.White.copy(alpha = if (isSelected) 0.55f else 0.26f),
                                start = Offset(x + cornerPx * 0.55f, y + 1.dp.toPx()),
                                end = Offset(x + barW - cornerPx * 0.55f, y + 1.dp.toPx()),
                                strokeWidth = 1.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        if (isSelected) {
                            drawRoundRect(
                                color = Color.White.copy(alpha = if (palette.isDark) 0.55f else 0.72f),
                                topLeft = Offset(x, y),
                                size = Size(barW, h),
                                cornerRadius = barCorner,
                                style = Stroke(width = 1.dp.toPx())
                            )
                        }
                    } else {
                        drawRoundRect(
                            color = if (isSelected) chartAccent.copy(alpha = 0.45f) else palette.divider.copy(alpha = 0.50f),
                            topLeft = Offset(x, y),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                    }
                }

                // 均值参考虚线
                if (avgMinutes > 0.5f) {
                    val avgFrac = (avgMinutes / maxMinutes).coerceIn(0f, 1f)
                    val avgY = baselineY - plotHeight * avgFrac
                    drawLine(
                        color = chartAccent.copy(alpha = 0.72f),
                        start = Offset(0f, avgY),
                        end = Offset(size.width, avgY),
                        strokeWidth = 1.1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.5.dp.toPx()), 0f)
                    )
                }

                // 点击柱体顶部浮标气泡
                val selIndex = selectedIdx
                if (selIndex != null && selIndex in days.indices) {
                    val day = days[selIndex]
                    val frac = (day.durationMinutes.toFloat() / maxMinutes).coerceIn(0f, 1f)
                    val h = if (day.durationMinutes > 0) (plotHeight * frac).coerceAtLeast(6.dp.toPx()) else 3.dp.toPx()
                    val centerX = selIndex * step + step * 0.5f
                    val barTopY = baselineY - h

                    val label = "${day.dateLabel} · ${day.durationMinutes}分"
                    val txtPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = 10.5.sp.toPx()
                        color = ReaderThemes.contrastTextOn(chartAccent).toArgb()
                        isFakeBoldText = true
                        fontFeatureSettings = "tnum"
                    }
                    val padH = 7.dp.toPx()
                    val bubbleH = 20.dp.toPx()
                    val textW = txtPaint.measureText(label)
                    val bubbleW = textW + padH * 2f
                    val bubbleLeft = (centerX - bubbleW * 0.5f).coerceIn(0f, (size.width - bubbleW).coerceAtLeast(0f))
                    val bubbleTop = 2.dp.toPx()

                    // 细引导线连接气泡底部与柱顶
                    drawLine(
                        color = chartAccent.copy(alpha = 0.55f),
                        start = Offset(centerX, bubbleTop + bubbleH),
                        end = Offset(centerX, barTopY - 2.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawRoundRect(
                        color = chartAccent,
                        topLeft = Offset(bubbleLeft, bubbleTop),
                        size = Size(bubbleW, bubbleH),
                        cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
                    )
                    if (!config.eInkFastMode) {
                        drawRoundRect(
                            color = Color.White.copy(alpha = if (palette.isDark) 0.28f else 0.42f),
                            topLeft = Offset(bubbleLeft + 0.5.dp.toPx(), bubbleTop + 0.5.dp.toPx()),
                            size = Size(bubbleW - 1.dp.toPx(), bubbleH - 1.dp.toPx()),
                            cornerRadius = CornerRadius(6.5.dp.toPx(), 6.5.dp.toPx()),
                            style = Stroke(width = 0.8.dp.toPx())
                        )
                    }
                    val fm = txtPaint.fontMetrics
                    val textY = bubbleTop + bubbleH * 0.5f - (fm.ascent + fm.descent) * 0.5f
                    drawContext.canvas.nativeCanvas.drawText(label, bubbleLeft + padH, textY, txtPaint)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            if (selectedRange == 7) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    days.forEachIndexed { idx, day ->
                        val isToday = idx == days.lastIndex
                        val shortLabel = if (isToday) {
                            "今天"
                        } else {
                            val d = LocalDate.ofEpochDay(day.dateEpochDay)
                            "${d.monthValue}/${d.dayOfMonth}"
                        }
                        Text(
                            text = shortLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFeatureSettings = "tnum",
                                fontWeight = if (isToday || selectedIdx == idx) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (selectedIdx == idx) chartAccent else palette.textSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                val firstLabel = days.firstOrNull()?.let {
                    val d = LocalDate.ofEpochDay(it.dateEpochDay)
                    "${d.monthValue}/${d.dayOfMonth}"
                }.orEmpty()
                val midLabel = days.getOrNull(days.size / 2)?.let {
                    val d = LocalDate.ofEpochDay(it.dateEpochDay)
                    "${d.monthValue}/${d.dayOfMonth}"
                }.orEmpty()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(firstLabel, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    Text(midLabel, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    Text("今天", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun DailyGoalRingCard(
    todayMinutes: Int,
    goalMinutes: Int,
    onSelectGoal: (Int) -> Unit
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val config = LocalLuminaConfig.current
    val safeGoal = goalMinutes.coerceAtLeast(5)
    val rawRatio = (todayMinutes.toFloat() / safeGoal.toFloat()).coerceIn(0f, 1f)
    val animatedRatioState = animateFloatAsState(
        targetValue = rawRatio,
        animationSpec = LuminaMotion.tweenSpec(520, config),
        label = "daily_goal_ring_progress"
    )
    val achieved = todayMinutes >= safeGoal
    val pct = ((todayMinutes.toFloat() / safeGoal.toFloat()) * 100f).roundToInt().coerceAtLeast(0)
    val presets = listOf(15, 30, 45, 60, 90)
    val presetShape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }
    val badgeShape = remember { luminaShape(6.dp) }
    val ringArcBrush = remember(palette.accent, palette.accentGlowColor, palette.isDark, achieved, semanticColors.success) {
        if (achieved) {
            val brightSuccess = lerp(semanticColors.success, Color.White, if (palette.isDark) 0.24f else 0.18f)
            Brush.sweepGradient(
                0f to brightSuccess,
                0.55f to semanticColors.success,
                0.85f to lerp(semanticColors.success, palette.accent, 0.30f),
                1f to brightSuccess
            )
        } else {
            val head = lerp(palette.accent, Color.White, if (palette.isDark) 0.34f else 0.24f)
            val tail = lerp(palette.accent, palette.accentGlowColor, 0.48f)
            Brush.sweepGradient(
                0f to head,
                0.45f to palette.accent,
                0.85f to tail,
                1f to head
            )
        }
    }

    GlassSurface(
        tier = GlassTier.CARD,
        opticalRole = GlassOpticalRole.HERO,
        modifier = Modifier
            .fillMaxWidth()
            .staggeredEntrance(0)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier.size(82.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 9.dp.toPx()
                    val halfStroke = strokePx * 0.5f
                    val arcTopLeft = Offset(halfStroke, halfStroke)
                    val arcSize = androidx.compose.ui.geometry.Size(
                        (size.width - strokePx).coerceAtLeast(1f),
                        (size.height - strokePx).coerceAtLeast(1f)
                    )
                    drawArc(
                        color = palette.divider.copy(alpha = 0.65f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                    val animatedRatio = animatedRatioState.value
                    if (animatedRatio > 0.001f) {
                        if (config.eInkFastMode) {
                            drawArc(
                                color = if (achieved) semanticColors.success else palette.accent,
                                startAngle = -90f,
                                sweepAngle = 360f * animatedRatio,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = strokePx, cap = StrokeCap.Round)
                            )
                        } else {
                            val haloColor = if (achieved) semanticColors.success else palette.accent
                            // 极柔和光学背光微晕，增强晶体立体感
                            drawArc(
                                color = haloColor.copy(alpha = if (palette.isDark) 0.18f else 0.12f),
                                startAngle = -90f,
                                sweepAngle = 360f * animatedRatio,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = strokePx + 6.dp.toPx(), cap = StrokeCap.Round)
                            )
                            withTransform({ rotate(degrees = -90f, pivot = center) }) {
                                drawArc(
                                    brush = ringArcBrush,
                                    startAngle = 0f,
                                    sweepAngle = 360f * animatedRatio,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                )
                            }
                            // 弧末端光学高光微星点（严格与内缩圆弧同心同半径，精准落在圆弧帽中心）
                            if (animatedRatio >= 0.02f) {
                                val radius = (size.minDimension - strokePx) * 0.5f
                                val tipRad = Math.toRadians((-90.0 + 360.0 * animatedRatio))
                                val tipCenter = Offset(
                                    x = center.x + (cos(tipRad) * radius).toFloat(),
                                    y = center.y + (sin(tipRad) * radius).toFloat()
                                )
                                drawCircle(
                                    color = haloColor.copy(alpha = if (palette.isDark) 0.34f else 0.22f),
                                    radius = strokePx * 0.54f,
                                    center = tipCenter
                                )
                                drawCircle(
                                    color = Color.White.copy(alpha = if (palette.isDark) 0.86f else 0.92f),
                                    radius = strokePx * 0.24f,
                                    center = tipCenter
                                )
                            }
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (achieved) semanticColors.success else palette.textPrimary
                    )
                    Text(
                        text = if (achieved) "已达成" else "进度",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "今日阅读目标",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary
                    )
                    if (achieved) {
                        Box(
                            modifier = Modifier
                                .clip(badgeShape)
                                .background(semanticColors.success.copy(alpha = 0.14f), badgeShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("已达成", style = MaterialTheme.typography.labelSmall, color = semanticColors.success)
                        }
                    }
                }
                Text(
                    text = if (achieved) {
                        "今日已读 $todayMinutes 分钟，超出目标 ${todayMinutes - safeGoal} 分钟"
                    } else {
                        "今日 $todayMinutes / $safeGoal 分钟 · 再读 ${safeGoal - todayMinutes} 分钟达成"
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = palette.textSecondary
                )
                val goalConfig = LocalLuminaConfig.current
                val goalSelectedGlaze = remember(
                    palette.accent,
                    palette.textPrimary,
                    palette.surface,
                    palette.isDark,
                    goalConfig.glassMode,
                    goalConfig.eInkFastMode,
                    goalConfig.controlSurfaceStyle
                ) {
                    AccentGlazeTokens.selectedPill(
                        accent = palette.accent,
                        textPrimary = palette.textPrimary,
                        isDark = palette.isDark,
                        config = goalConfig,
                        surfaceColor = palette.surface
                    )
                }
                val goalUnselectedBg = if (palette.isDark) {
                    Color.White.copy(alpha = 0.08f)
                } else {
                    Color(0xFF0F172A).copy(alpha = 0.06f)
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { preset ->
                        val selected = safeGoal == preset
                        Box(
                            modifier = Modifier
                                .then(
                                    if (selected && goalSelectedGlaze.shadowElevation > 0.dp) {
                                        Modifier.shadow(
                                            elevation = goalSelectedGlaze.shadowElevation,
                                            shape = presetShape,
                                            clip = false,
                                            ambientColor = goalSelectedGlaze.ambientShadowColor,
                                            spotColor = goalSelectedGlaze.spotShadowColor
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clip(presetShape)
                                .then(
                                    if (selected) {
                                        Modifier
                                            .background(goalSelectedGlaze.fillBrush, presetShape)
                                            .border(0.75.dp, goalSelectedGlaze.borderBrush, presetShape)
                                    } else {
                                        Modifier.background(goalUnselectedBg, presetShape)
                                    }
                                )
                                .luminaPressable(pressedScale = 0.96f) { onSelectGoal(preset) }
                                .padding(horizontal = 10.dp, vertical = 4.5.dp)
                        ) {
                            Text(
                                text = "${preset}分",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = if (selected) goalSelectedGlaze.contentColor else palette.textSecondary,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 16 周打卡热力图：
 * - 强制正方形单元格（平板/宽屏绝不拉扁）；
 * - 左侧周标签 + 顶部月份轴标签；
 * - 独立清晰低阶可见色阶，根治雪白/墨黑强调色隐身。
 */
@Composable
private fun ReadingHeatmapCard(
    days: List<DailyReadingStat>,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val activeDaysCount = remember(days) { days.count { it.durationMinutes > 0 } }
    var selectedIdx by remember(days) { mutableStateOf<Int?>(null) }
    val cols = 16
    val rows = 7
    val legendShape = remember { luminaShape(3.dp) }
    val heatmapAccent = remember(palette.accent, palette.surface, palette.isDark) {
        resolveHeatmapAccentBase(palette.accent, palette.surface, palette.isDark)
    }

    // 计算每一列对应的月份标签（首次出现新月份时标记）
    val monthMarkers = remember(days) {
        val result = ArrayList<Pair<Int, String>>()
        var lastMonth = -1
        for (c in 0 until cols) {
            val firstDayOfCol = days.getOrNull(c * rows) ?: continue
            val m = LocalDate.ofEpochDay(firstDayOfCol.dateEpochDay).monthValue
            if (m != lastMonth) {
                lastMonth = m
                if (result.isEmpty() || c - result.last().first >= 3) {
                    result.add(c to "${m}月")
                }
            }
        }
        result
    }
    // 左侧星期行标签（对应 days[0] 起的星期几）
    val rowWeekLabels = remember(days) {
        val startDow = days.firstOrNull()?.let { LocalDate.ofEpochDay(it.dateEpochDay).dayOfWeek }
            ?: DayOfWeek.MONDAY
        val names = mapOf(
            DayOfWeek.MONDAY to "一",
            DayOfWeek.TUESDAY to "二",
            DayOfWeek.WEDNESDAY to "三",
            DayOfWeek.THURSDAY to "四",
            DayOfWeek.FRIDAY to "五",
            DayOfWeek.SATURDAY to "六",
            DayOfWeek.SUNDAY to "日"
        )
        (0 until rows).map { r ->
            val dow = startDow.plus(r.toLong())
            if (r == 0 || r == 2 || r == 4 || r == 6) names[dow].orEmpty() else ""
        }
    }

    GlassSurface(
        tier = GlassTier.CARD,
        modifier = modifier.staggeredEntrance(3)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "16 周打卡热力图",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary
                )
                val selected = selectedIdx?.let { days.getOrNull(it) }
                Text(
                    text = if (selected != null) {
                        "${selected.dateLabel} · ${selected.durationMinutes}分"
                    } else {
                        "活跃 $activeDaysCount / ${days.size} 天"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = heatmapAccent
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp)
                    .pointerInput(days) {
                        detectTapGestures { offset ->
                            val gap = 3.5.dp.toPx()
                            val leftAxis = 18.dp.toPx()
                            val topAxis = 18.dp.toPx()
                            val geom = computeSquareHeatmapGeometry(
                                canvasWidth = size.width.toFloat(),
                                canvasHeight = size.height.toFloat(),
                                cols = cols,
                                rows = rows,
                                gapPx = gap,
                                leftAxisPx = leftAxis,
                                topAxisPx = topAxis
                            )
                            val c = ((offset.x - geom.leftOffsetPx) / (geom.cellSizePx + geom.gapPx)).toInt()
                            val r = ((offset.y - geom.topOffsetPx) / (geom.cellSizePx + geom.gapPx)).toInt()
                            if (c in 0 until cols && r in 0 until rows) {
                                val idx = c * rows + r
                                if (idx in days.indices) {
                                    selectedIdx = if (selectedIdx == idx) null else idx
                                }
                            }
                        }
                    }
            ) {
                val gap = 3.5.dp.toPx()
                val leftAxis = 18.dp.toPx()
                val topAxis = 18.dp.toPx()
                val geom = computeSquareHeatmapGeometry(
                    canvasWidth = size.width,
                    canvasHeight = size.height,
                    cols = cols,
                    rows = rows,
                    gapPx = gap,
                    leftAxisPx = leftAxis,
                    topAxisPx = topAxis
                )
                val cell = geom.cellSizePx
                val cornerPx = min(3.5.dp.toPx(), cell * 0.28f)
                val cellCorner = CornerRadius(cornerPx, cornerPx)

                val axisPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 9.5.sp.toPx()
                    color = palette.textSecondary.toArgb()
                }
                val fm = axisPaint.fontMetrics

                // 顶部月轴标签
                val monthBaselineY = (geom.topOffsetPx - 5.dp.toPx()).coerceAtLeast(-fm.ascent)
                monthMarkers.forEach { (colIdx, label) ->
                    val x = geom.leftOffsetPx + colIdx * (cell + gap)
                    drawContext.canvas.nativeCanvas.drawText(label, x, monthBaselineY, axisPaint)
                }

                // 左侧周轴标签
                rowWeekLabels.forEachIndexed { rowIdx, label ->
                    if (label.isNotEmpty()) {
                        val centerY = geom.topOffsetPx + rowIdx * (cell + gap) + cell * 0.5f
                        val textY = centerY - (fm.ascent + fm.descent) * 0.5f
                        val labelW = axisPaint.measureText(label)
                        val x = (geom.leftOffsetPx - labelW - 5.dp.toPx()).coerceAtLeast(0f)
                        drawContext.canvas.nativeCanvas.drawText(label, x, textY, axisPaint)
                    }
                }

                // 严格正方形单元格
                days.forEachIndexed { idx, day ->
                    val c = idx / rows
                    val r = idx % rows
                    val tileColor = resolveHeatmapCellColor(
                        minutes = day.durationMinutes,
                        accent = palette.accent,
                        surface = palette.surface,
                        surfaceVariant = palette.surfaceVariant,
                        isDark = palette.isDark
                    )
                    val topLeft = Offset(
                        geom.leftOffsetPx + c * (cell + gap),
                        geom.topOffsetPx + r * (cell + gap)
                    )
                    drawRoundRect(
                        color = tileColor,
                        topLeft = topLeft,
                        size = Size(cell, cell),
                        cornerRadius = cellCorner
                    )
                    if (day.durationMinutes > 0 && !config.eInkFastMode) {
                        // 活跃打卡格极细内高光倒角，呈现琉璃微立体质感
                        val insetPx = 0.55.dp.toPx()
                        drawRoundRect(
                            color = Color.White.copy(alpha = if (palette.isDark) 0.18f else 0.36f),
                            topLeft = Offset(topLeft.x + insetPx, topLeft.y + insetPx),
                            size = Size((cell - insetPx * 2f).coerceAtLeast(1f), (cell - insetPx * 2f).coerceAtLeast(1f)),
                            cornerRadius = CornerRadius((cornerPx - insetPx).coerceAtLeast(0.5f), (cornerPx - insetPx).coerceAtLeast(0.5f)),
                            style = Stroke(width = 0.6.dp.toPx())
                        )
                    }
                    if (selectedIdx == idx) {
                        drawRoundRect(
                            color = palette.textPrimary,
                            topLeft = topLeft,
                            size = Size(cell, cell),
                            cornerRadius = cellCorner,
                            style = Stroke(width = 1.4.dp.toPx())
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(days.firstOrNull()?.dateLabel.orEmpty(), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("少", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    Spacer(modifier = Modifier.width(6.dp))
                    listOf(0, 10, 25, 45, 75).forEach { sampleMin ->
                        val c = resolveHeatmapCellColor(
                            minutes = sampleMin,
                            accent = palette.accent,
                            surface = palette.surface,
                            surfaceVariant = palette.surfaceVariant,
                            isDark = palette.isDark
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .size(10.dp)
                                .clip(legendShape)
                                .background(c, legendShape)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("多", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                }
            }
        }
    }
}

/**
 * 阅读节律分布条（基于近 30 日真实阅读会话时段 + 工作日/周末均时长对比，绝不虚构数据）。
 */
@Composable
private fun ReadingRhythmCard(
    buckets: List<RhythmBucket>,
    last30Days: List<DailyReadingStat>
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val capsuleShape = remember { luminaCapsuleShape() }
    val totalSeconds = remember(buckets) { buckets.sumOf { it.totalSeconds } }
    val peakBucket = remember(buckets, totalSeconds) {
        if (totalSeconds <= 0) null else buckets.maxByOrNull { it.totalSeconds }
    }

    // 真实统计近 30 日工作日 vs 周末日均时长
    val (weekdayAvg, weekendAvg) = remember(last30Days) {
        var wdSum = 0; var wdCount = 0
        var weSum = 0; var weCount = 0
        last30Days.forEach { d ->
            val dow = LocalDate.ofEpochDay(d.dateEpochDay).dayOfWeek
            if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
                weSum += d.durationMinutes
                weCount++
            } else {
                wdSum += d.durationMinutes
                wdCount++
            }
        }
        val wd = if (wdCount > 0) (wdSum.toFloat() / wdCount).roundToInt() else 0
        val we = if (weCount > 0) (weSum.toFloat() / weCount).roundToInt() else 0
        wd to we
    }

    val bucketColors = remember(palette.accent, semanticColors, palette.isDark) {
        listOf(
            semanticColors.warning,
            semanticColors.success,
            palette.accent,
            semanticColors.info
        )
    }

    GlassSurface(
        tier = GlassTier.CARD,
        modifier = Modifier
            .fillMaxWidth()
            .staggeredEntrance(3)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "阅读节律分布",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (peakBucket != null) {
                            "近 30 日最爱「${peakBucket.label}」阅读 · 占比 ${(peakBucket.share * 100f).roundToInt()}%"
                        } else {
                            "近 30 日暂无时段会话记录，开始阅读后自动统计"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = palette.textSecondary
                    )
                }
                if (weekdayAvg > 0 || weekendAvg > 0) {
                    LuminaSubCard(
                        shape = capsuleShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "工作日 ${weekdayAvg}分 · 周末 ${weekendAvg}分",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFeatureSettings = "tnum",
                                fontWeight = FontWeight.Medium
                            ),
                            color = palette.textSecondary
                        )
                    }
                }
            }

            // 杂志级分段占比分布条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(capsuleShape)
                    .background(palette.surfaceVariant.copy(alpha = 0.65f), capsuleShape),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (totalSeconds <= 0) {
                    Box(modifier = Modifier.fillMaxSize())
                } else {
                    buckets.forEachIndexed { idx, bucket ->
                        if (bucket.totalSeconds > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(bucket.share.coerceAtLeast(0.03f))
                                    .fillMaxHeight()
                                    .background(bucketColors[idx % bucketColors.size])
                            )
                        }
                    }
                }
            }

            // 4 时段明细网格
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                buckets.forEachIndexed { idx, bucket ->
                    val dotColor = bucketColors[idx % bucketColors.size]
                    LuminaSubCard(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Text(
                                    text = bucket.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.textPrimary
                                )
                            }
                            Text(
                                text = if (totalSeconds > 0) "${(bucket.share * 100f).roundToInt()}%" else "--",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (bucket.totalSeconds > 0) palette.textPrimary else palette.textSecondary
                            )
                            Text(
                                text = if (bucket.minutes > 0) "${bucket.minutes}分" else bucket.rangeHint,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = palette.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopBookRow(
    stat: BookReadingStat,
    coverPath: String?,
    progress: Float,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val barShape = remember { luminaCapsuleShape() }
    GlassSurface(
        tier = GlassTier.CARD,
        modifier = Modifier
            .fillMaxWidth()
            .luminaPressable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookCoverView(
                title = stat.title,
                author = stat.author,
                coverPathOrUrl = coverPath,
                modifier = Modifier.width(46.dp),
                cornerRadius = 6.dp
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stat.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "累计阅读 ${formatMinutes(stat.totalMinutes)}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = palette.accent
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LuminaProgressBar(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(barShape),
                        color = palette.accent,
                        trackColor = palette.divider.copy(alpha = 0.55f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${(progress * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

private fun formatMinutes(minutes: Int): String {
    if (minutes < 60) return "${minutes}分钟"
    val h = minutes / 60
    val m = minutes % 60
    return if (m == 0) "${h}小时" else "${h}h ${m}m"
}
