package com.luminaread.app.ui.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.core.model.BookReadingStat
import com.luminaread.app.core.model.DailyReadingStat
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.staggeredEntrance
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.viewmodel.StatsViewModel
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun ReadingStatsScreen(
    viewModel: StatsViewModel,
    onOpenBook: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    val startPadding = if (layout.isCompact) 16.dp else 94.dp
    val endPadding = if (layout.isCompact) 16.dp else 24.dp
    val summary = state.summary
    val weekMinutes = remember(summary.weeklyDailyMinutes) {
        summary.weeklyDailyMinutes.takeLast(7).sumOf { it.durationMinutes }
    }

    // 统一补齐近 30 天柱状图与热力图数据（真实数据缺失日期填 0）
    val last30Days = remember(summary.weeklyDailyMinutes, summary.bookHeatmap) {
        val merged = (summary.bookHeatmap + summary.weeklyDailyMinutes)
            .associateBy { it.dateEpochDay }
        val today = LocalDate.now()
        (29 downTo 0).map { offset ->
            val day = today.minusDays(offset.toLong())
            val epoch = day.toEpochDay()
            merged[epoch] ?: DailyReadingStat(
                dateEpochDay = epoch,
                dateLabel = "${day.monthValue}/${day.dayOfMonth}",
                durationMinutes = 0,
                charsRead = 0
            )
        }
    }

    val last112Days = remember(summary.bookHeatmap, summary.weeklyDailyMinutes) {
        val merged = (summary.bookHeatmap + summary.weeklyDailyMinutes)
            .associateBy { it.dateEpochDay }
        val today = LocalDate.now()
        (111 downTo 0).map { offset ->
            val day = today.minusDays(offset.toLong())
            val epoch = day.toEpochDay()
            merged[epoch] ?: DailyReadingStat(
                dateEpochDay = epoch,
                dateLabel = "${day.monthValue}/${day.dayOfMonth}",
                durationMinutes = 0,
                charsRead = 0
            )
        }
    }

    val metrics = remember(summary, weekMinutes) {
        listOf(
            MetricData("今日阅读", formatMinutes(summary.todayMinutes), "分钟/小时", Icons.Outlined.Schedule),
            MetricData("本周累计", formatMinutes(weekMinutes), "近 7 日活跃", Icons.AutoMirrored.Outlined.TrendingUp),
            MetricData("总计阅读", formatMinutes(summary.totalMinutes), "已读完 ${summary.totalBooksFinished} 本", Icons.Outlined.AutoStories),
            MetricData(
                "平均读速",
                if (summary.avgCharsPerMinute > 0) "${summary.avgCharsPerMinute} 字/分" else "--",
                if (summary.avgCharsPerMinute > 0) "累计 ${(summary.totalCharsRead / 1000).coerceAtLeast(0)}k 字" else "手动翻页后自动统计",
                Icons.Outlined.Speed
            )
        )
    }

    if (state.isLoading && summary.totalMinutes == 0) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = palette.accent)
        }
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentPadding = PaddingValues(
            start = startPadding,
            end = endPadding,
            top = 20.dp,
            bottom = 112.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 顶部标题 + 连续阅读天数徽章
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "阅读统计",
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif),
                        color = palette.textPrimary
                    )
                    Text(
                        text = "仅计入前台活跃阅读时长",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = palette.accent.copy(alpha = 0.14f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.LocalFireDepartment,
                            contentDescription = null,
                            tint = Color(0xFFD9822B),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "连续 ${summary.streakDays} 天",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.textPrimary
                        )
                    }
                }
            }
        }

        // 今日阅读目标进度环（支持一键切换 15/30/45/60/90 分钟目标）
        item(key = "daily_goal_ring") {
            DailyGoalRingCard(
                todayMinutes = summary.todayMinutes,
                goalMinutes = state.dailyGoalMinutes,
                onSelectGoal = viewModel::updateDailyGoalMinutes
            )
        }

        // 核心大字指标卡
        item(key = "core_metrics") {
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

        // 近 30 天柱状图 + 16 周 GitHub 风格热力图（宽屏并排）
        item(key = "charts_row") {
            if (layout.isExpanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ThirtyDayBarChartCard(days = last30Days, modifier = Modifier.weight(1.2f))
                    ReadingHeatmapCard(days = last112Days, modifier = Modifier.weight(1.1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ThirtyDayBarChartCard(days = last30Days, modifier = Modifier.fillMaxWidth())
                    ReadingHeatmapCard(days = last112Days, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // 单书阅读排行榜
        item {
            Text(
                text = "阅读投入排行",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        if (summary.topBooks.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.75.dp, palette.divider, RoundedCornerShape(16.dp))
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
        } else {
            items(summary.topBooks, key = { it.bookId }) { item ->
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

private data class MetricData(
    val label: String,
    val value: String,
    val subtext: String,
    val icon: ImageVector
)

@Composable
private fun MetricCard(
    data: MetricData,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    GlassSurface(
        tier = GlassTier.CARD,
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
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(data.icon, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = data.value,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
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

@Composable
private fun ThirtyDayBarChartCard(
    days: List<DailyReadingStat>,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val maxMinutes = remember(days) { (days.maxOfOrNull { it.durationMinutes } ?: 30).coerceAtLeast(15) }
    var selectedIdx by remember { mutableStateOf<Int?>(null) }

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
                Text(
                    text = "近 30 天阅读时长",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary
                )
                val selected = selectedIdx?.let { days.getOrNull(it) }
                Text(
                    text = if (selected != null) "${selected.dateLabel} · ${selected.durationMinutes} 分钟" else "峰值 ${maxMinutes} 分钟",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected != null) palette.accent else palette.textSecondary
                )
            }
            Spacer(modifier = Modifier.height(16.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .pointerInput(days) {
                        detectTapGestures { offset ->
                            val step = size.width.toFloat() / days.size.coerceAtLeast(1)
                            val idx = (offset.x / step).toInt().coerceIn(0, days.lastIndex)
                            selectedIdx = if (selectedIdx == idx) null else idx
                        }
                    }
            ) {
                val chartHeight = size.height - 8f
                val step = size.width / days.size.coerceAtLeast(1)
                val barW = (step * 0.62f).coerceAtLeast(3f)

                // 参考基线
                drawLine(
                    color = palette.divider,
                    start = Offset(0f, chartHeight),
                    end = Offset(size.width, chartHeight),
                    strokeWidth = 1.5f
                )
                drawLine(
                    color = palette.divider.copy(alpha = 0.5f),
                    start = Offset(0f, chartHeight * 0.5f),
                    end = Offset(size.width, chartHeight * 0.5f),
                    strokeWidth = 1f
                )

                days.forEachIndexed { idx, day ->
                    val frac = (day.durationMinutes.toFloat() / maxMinutes).coerceIn(0f, 1f)
                    val h = if (day.durationMinutes > 0) (chartHeight * frac).coerceAtLeast(6f) else 3f
                    val x = idx * step + (step - barW) / 2f
                    val y = chartHeight - h
                    val color = when {
                        selectedIdx == idx -> palette.accent
                        day.durationMinutes > 0 -> palette.accent.copy(alpha = 0.62f)
                        else -> palette.divider.copy(alpha = 0.55f)
                    }
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, y),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(days.firstOrNull()?.dateLabel.orEmpty(), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Text(days.getOrNull(days.size / 2)?.dateLabel.orEmpty(), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Text("今天", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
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
    val safeGoal = goalMinutes.coerceAtLeast(5)
    val rawRatio = (todayMinutes.toFloat() / safeGoal.toFloat()).coerceIn(0f, 1f)
    val animatedRatio by animateFloatAsState(
        targetValue = rawRatio,
        animationSpec = tween(durationMillis = 520),
        label = "daily_goal_ring_progress"
    )
    val achieved = todayMinutes >= safeGoal
    val pct = ((todayMinutes.toFloat() / safeGoal.toFloat()) * 100f).roundToInt().coerceAtLeast(0)
    val presets = listOf(15, 30, 45, 60, 90)

    GlassSurface(
        tier = GlassTier.CARD,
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
                    drawArc(
                        color = palette.divider.copy(alpha = 0.65f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = if (achieved) Color(0xFF3E8457) else palette.accent,
                        startAngle = -90f,
                        sweepAngle = 360f * animatedRatio,
                        useCenter = false,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (achieved) Color(0xFF3E8457) else palette.textPrimary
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
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF3E8457).copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("已达成", style = MaterialTheme.typography.labelSmall, color = Color(0xFF3E8457))
                        }
                    }
                }
                Text(
                    text = if (achieved) {
                        "今日已读 $todayMinutes 分钟，超出目标 ${todayMinutes - safeGoal} 分钟"
                    } else {
                        "今日 $todayMinutes / $safeGoal 分钟 · 再读 ${safeGoal - todayMinutes} 分钟达成"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { preset ->
                        val selected = safeGoal == preset
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (selected) palette.accent.copy(alpha = 0.16f)
                                    else palette.background.copy(alpha = 0.5f)
                                )
                                .border(
                                    0.6.dp,
                                    if (selected) palette.accent else palette.divider,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { onSelectGoal(preset) }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${preset}分",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) palette.accent else palette.textSecondary,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadingHeatmapCard(
    days: List<DailyReadingStat>,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val activeDaysCount = remember(days) { days.count { it.durationMinutes > 0 } }
    var selectedIdx by remember(days) { mutableStateOf<Int?>(null) }
    val cols = 16
    val rows = 7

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
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent
                )
            }
            Spacer(modifier = Modifier.height(14.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .pointerInput(days) {
                        detectTapGestures { offset ->
                            val gap = 4.dp.toPx()
                            val cellW = (size.width - gap * (cols - 1)) / cols
                            val cellH = ((size.height - gap * (rows - 1)) / rows).coerceAtMost(cellW)
                            val topOffset = (size.height - (cellH * rows + gap * (rows - 1))) / 2f
                            val c = (offset.x / (cellW + gap)).toInt().coerceIn(0, cols - 1)
                            val r = ((offset.y - topOffset) / (cellH + gap)).toInt().coerceIn(0, rows - 1)
                            val idx = c * rows + r
                            if (idx in days.indices) {
                                selectedIdx = if (selectedIdx == idx) null else idx
                            }
                        }
                    }
            ) {
                val gap = 4.dp.toPx()
                val cellW = (size.width - gap * (cols - 1)) / cols
                val cellH = ((size.height - gap * (rows - 1)) / rows).coerceAtMost(cellW)
                val totalGridW = cellW * cols + gap * (cols - 1)
                val leftOffset = (size.width - totalGridW) / 2f
                val topOffset = (size.height - (cellH * rows + gap * (rows - 1))) / 2f

                days.forEachIndexed { idx, day ->
                    val c = idx / rows
                    val r = idx % rows
                    val alpha = when {
                        day.durationMinutes <= 0 -> 0f
                        day.durationMinutes < 15 -> 0.25f
                        day.durationMinutes < 35 -> 0.48f
                        day.durationMinutes < 60 -> 0.72f
                        else -> 1.0f
                    }
                    val color = if (alpha == 0f) palette.surfaceVariant else palette.accent.copy(alpha = alpha)
                    val topLeft = Offset(leftOffset + c * (cellW + gap), topOffset + r * (cellH + gap))
                    drawRoundRect(
                        color = color,
                        topLeft = topLeft,
                        size = Size(cellW, cellH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                    if (selectedIdx == idx) {
                        drawRoundRect(
                            color = palette.textPrimary,
                            topLeft = topLeft,
                            size = Size(cellW, cellH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                            style = Stroke(width = 1.5.dp.toPx())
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
                    listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { a ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .size(10.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (a == 0f) palette.surfaceVariant else palette.accent.copy(alpha = a))
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("多", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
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
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = palette.accent,
                        trackColor = palette.divider
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${(progress * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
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
