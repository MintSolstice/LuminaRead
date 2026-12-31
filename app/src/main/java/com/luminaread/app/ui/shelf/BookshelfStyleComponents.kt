package com.luminaread.app.ui.shelf

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.sync.SyncEngine
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.ShelfBadgeLevel
import com.luminaread.app.data.prefs.ShelfBoardMaterial
import com.luminaread.app.data.prefs.ShelfDensity
import com.luminaread.app.data.prefs.ShelfHeroStyle
import com.luminaread.app.data.prefs.ShelfLayoutStyle
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaProgressBar
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.LuminaSwitch
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassOpticalRole
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalIsActiveTab
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaCombinedPressable
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.staggeredEntrance
import com.luminaread.app.ui.theme.CoverPaletteExtractor
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.MorandiCoverMood
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * 书架角标解析结果：
 * - 彻底取消普通 `"本地"` / `"在线"` 噪点黑块；
 * - `COMPACT` 默认精简档位下，在线书离线状态收敛为封面右下角 `18.dp` 半透磨砂微圆标（`showOfflineDot`），不再在左上角糊封面书名；
 * - `showPinBadge` 永远独立于 `statusBadge`，置顶图钉绝不被离线/云端/漫画角标吞噬。
 */
data class ShelfBadgePresentation(
    val statusBadge: String? = null,
    val showOfflineDot: Boolean = false,
    val isFullOffline: Boolean = false,
    val showPinBadge: Boolean = false,
    val unreadNewLabel: String? = null
)

/**
 * 纯函数（JVM 可直接单测）：按角标档位与书本状态解析角标展示模型。
 */
fun resolveShelfBadge(
    book: BookEntity,
    level: ShelfBadgeLevel,
    isOrganizing: Boolean = false
): ShelfBadgePresentation {
    val unread = if (!isOrganizing && book.unreadNewChapters > 0) {
        if (book.unreadNewChapters > 99) "+99" else "+${book.unreadNewChapters}"
    } else {
        null
    }

    val isOnlineCached = (book.originType == BookOriginType.ONLINE.name ||
        book.originType == BookOriginType.ONLINE_COMIC.name) && book.cachedChapterCount > 0
    val fullCached = isOnlineCached && book.chapterCount > 0 && book.cachedChapterCount >= book.chapterCount

    val showOfflineDot = level == ShelfBadgeLevel.COMPACT && isOnlineCached

    val statusBadge = when (level) {
        ShelfBadgeLevel.CLEAN -> null
        ShelfBadgeLevel.COMPACT -> when {
            book.originType == SyncEngine.ORIGIN_CLOUD_PENDING -> "云端"
            isOnlineCached -> null
            book.originType == BookOriginType.LOCAL_COMIC.name ||
                book.originType == BookOriginType.ONLINE_COMIC.name -> "漫画"
            else -> null
        }
        ShelfBadgeLevel.FULL -> when {
            book.originType == SyncEngine.ORIGIN_CLOUD_PENDING -> "云端"
            book.originType == BookOriginType.ONLINE_COMIC.name && book.cachedChapterCount > 0 ->
                if (fullCached) "全漫离线"
                else "离线${book.cachedChapterCount}话"
            book.originType == BookOriginType.LOCAL_COMIC.name -> "本地漫"
            book.originType == BookOriginType.ONLINE_COMIC.name -> "漫画"
            book.originType == BookOriginType.WEB_ARTICLE.name -> "网页"
            book.originType == BookOriginType.ONLINE.name && book.cachedChapterCount > 0 ->
                if (fullCached) "全本离线"
                else "离线${book.cachedChapterCount}章"
            book.isFinished -> "完结"
            else -> null
        }
    }

    return ShelfBadgePresentation(
        statusBadge = statusBadge,
        showOfflineDot = showOfflineDot,
        isFullOffline = showOfflineDot && fullCached,
        showPinBadge = book.isPinned,
        unreadNewLabel = unread
    )
}

/**
 * 纯函数：按章节数与字数映射典藏书脊宽度（严格锁定 `36f..62f` dp）。
 */
fun computeBookSpineWidthDp(chapterCount: Int, totalCharCount: Long): Float {
    val safeChapters = chapterCount.coerceAtLeast(0)
    val safeChars = totalCharCount.coerceAtLeast(0L)
    if (safeChapters == 0 && safeChars == 0L) return 38f
    val chapterScore = if (safeChapters > 0) {
        (ln(safeChapters.toFloat() + 1f) / ln(1001f)).coerceIn(0f, 1f)
    } else 0f
    val charScore = if (safeChars > 0L) {
        (ln(safeChars.toFloat() + 1f) / ln(5_000_001f)).coerceIn(0f, 1f)
    } else 0f
    val weight = maxOf(chapterScore, charScore)
    return (36f + weight * 26f).coerceIn(36f, 62f)
}

/**
 * 纯函数：按书名确定性微调书脊高度（`154f..174f` dp），营造私家书架高低错落感。
 */
fun computeBookSpineHeightDp(title: String): Float {
    val step = abs(title.hashCode()) % 5
    return 154f + step * 5f
}

/**
 * 纯函数：按容器净宽将书脊贪心打包成一层层书架行（每行至少容纳 1 本，绝不横向溢出）。
 */
fun packSpinesIntoRows(
    books: List<BookEntity>,
    availableWidthDp: Float,
    gapDp: Float = 4f
): List<List<BookEntity>> {
    if (books.isEmpty()) return emptyList()
    val maxRowW = availableWidthDp.coerceAtLeast(64f)
    val rows = mutableListOf<List<BookEntity>>()
    var currentRow = mutableListOf<BookEntity>()
    var usedWidth = 0f

    for (book in books) {
        val spineW = computeBookSpineWidthDp(book.chapterCount, book.totalCharCount)
        val needed = if (currentRow.isEmpty()) spineW else usedWidth + gapDp + spineW
        if (currentRow.isNotEmpty() && needed > maxRowW) {
            rows.add(currentRow)
            currentRow = mutableListOf(book)
            usedWidth = spineW
        } else {
            currentRow.add(book)
            usedWidth = needed
        }
    }
    if (currentRow.isNotEmpty()) {
        rows.add(currentRow)
    }
    return rows
}

/**
 * 书架拖拽目标格虚线落位框装饰器。
 */
internal fun Modifier.dragTargetDashedOutline(
    active: Boolean,
    accent: Color,
    cornerRadius: Dp = 10.dp
): Modifier = if (!active) {
    this
} else {
    drawWithContent {
        drawContent()
        val cr = cornerRadius.toPx()
        val dash = 6.dp.toPx()
        val gap = 4.dp.toPx()
        drawRoundRect(
            color = accent.copy(alpha = 0.10f),
            cornerRadius = CornerRadius(cr, cr)
        )
        drawRoundRect(
            color = accent.copy(alpha = 0.88f),
            cornerRadius = CornerRadius(cr, cr),
            style = Stroke(
                width = 1.6.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap), 0f)
            )
        )
    }
}

/**
 * 通用封面真实取色（含在线书 Coil DiskCache）→ 低饱和莫兰迪双色氛围 Hook。
 */
@Composable
internal fun rememberBookCoverMood(
    book: BookEntity?,
    isDark: Boolean,
    enabled: Boolean
): MorandiCoverMood? {
    val context = LocalContext.current
    val initialSyncMood = remember(book?.bookId, book?.coverPath, isDark, enabled) {
        if (enabled && book != null) {
            CoverPaletteExtractor.peekCachedMood(book.bookId, book.coverPath, isDark)
        } else {
            null
        }
    }
    val mood by produceState<MorandiCoverMood?>(
        initialValue = initialSyncMood,
        book?.bookId,
        book?.coverPath,
        isDark,
        enabled
    ) {
        value = if (!enabled || book == null) {
            null
        } else {
            val extracted = CoverPaletteExtractor.extractAccentFromCover(context, book.coverPath)
            if (extracted != null) {
                CoverPaletteExtractor.toMorandiMood(extracted.toArgb(), isDark)
            } else {
                CoverPaletteExtractor.extractMood(
                    bookId = book.bookId,
                    title = book.title,
                    coverPathOrUrl = book.coverPath,
                    isDark = isDark
                )
            }
        }
    }
    return mood
}

/**
 * 动态氛围弥散书架背景：
 * - 启用 `ambientShelfCanvas` 时提取最近阅读书籍封面低饱和双色（alpha `0.08..0.14`）；
 * - 全部绘制封装在 `drawWithCache` 内，0 帧分配、120Hz 丝滑。
 */
@Composable
internal fun BookshelfAmbientCanvas(
    heroBook: BookEntity?,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    // 纯纸面模式自动收起封面光雾底色，呈现温润纯净的出版纸感书架；轻磨砂适度柔和收敛避免底色发灰
    val enabled = config.ambientShelfCanvas &&
        !config.eInkFastMode &&
        config.glassMode != GlassMode.PURE_PAPER &&
        heroBook != null
    val mood = rememberBookCoverMood(book = heroBook, isDark = palette.isDark, enabled = enabled)

    if (!enabled || mood == null) return

    val primary = mood.primaryGlow
    val secondary = lerp(mood.secondaryGlow, palette.accent, 0.22f)
    val isDark = palette.isDark
    val modeScale = if (config.glassMode == GlassMode.FROSTED_LITE) 0.58f else 1f

    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val primaryAlpha = (if (isDark) 0.14f else 0.11f) * modeScale
                val secondaryAlpha = (if (isDark) 0.10f else 0.08f) * modeScale
                val radius1 = (size.width * 0.72f).coerceAtLeast(240f)
                val radius2 = (size.width * 0.60f).coerceAtLeast(200f)
                val brush1 = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = primaryAlpha),
                        primary.copy(alpha = primaryAlpha * 0.42f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.22f, size.height * 0.06f),
                    radius = radius1
                )
                val brush2 = Brush.radialGradient(
                    colors = listOf(
                        secondary.copy(alpha = secondaryAlpha),
                        secondary.copy(alpha = secondaryAlpha * 0.35f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.84f, size.height * 0.14f),
                    radius = radius2
                )
                onDrawBehind {
                    drawRect(brush1)
                    drawRect(brush2)
                }
            }
    )
}

/**
 * 双形态续读 Hero 区域：
 * - 手机 / 中屏：按 `config.shelfHeroStyle` 渲染「紧凑续读岛」或「沉浸大书房（HorizontalPager 轻滑最近 3 本）」；
 * - 平板 `EXPANDED`（>= 840dp）：升级为「左主续读卡 + 右最近在看副卡」双栏，彻底告别 13:1 细长扁条。
 */
@Composable
internal fun BookshelfHeroSection(
    recentBooks: List<BookEntity>,
    heroStyle: ShelfHeroStyle,
    isExpanded: Boolean,
    onOpenBook: (BookEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = recentBooks.firstOrNull() ?: return
    val secondaryBooks = remember(recentBooks) { recentBooks.drop(1).take(2) }

    if (isExpanded) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(modifier = Modifier.weight(1.55f)) {
                if (heroStyle == ShelfHeroStyle.STUDY_HERO) {
                    StudyHeroPagerCard(
                        recentBooks = recentBooks.take(3),
                        onOpenBook = onOpenBook
                    )
                } else {
                    CompactContinueBar(
                        book = primary,
                        onContinue = { onOpenBook(primary) }
                    )
                }
            }
            ExpandedRecentSecondaryCard(
                primaryBook = primary,
                secondaryBooks = secondaryBooks,
                matchStudyHeight = heroStyle == ShelfHeroStyle.STUDY_HERO,
                onOpenBook = onOpenBook,
                modifier = Modifier.weight(1f)
            )
        }
    } else {
        Box(modifier = modifier.fillMaxWidth()) {
            if (heroStyle == ShelfHeroStyle.STUDY_HERO) {
                StudyHeroPagerCard(
                    recentBooks = recentBooks.take(3),
                    onOpenBook = onOpenBook
                )
            } else {
                CompactContinueBar(
                    book = primary,
                    onContinue = { onOpenBook(primary) }
                )
            }
        }
    }
}

@Composable
private fun StudyHeroPagerCard(
    recentBooks: List<BookEntity>,
    onOpenBook: (BookEntity) -> Unit
) {
    if (recentBooks.isEmpty()) return
    val palette = LocalReaderPalette.current
    val pagerState = rememberPagerState(pageCount = { recentBooks.size })

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .staggeredEntrance(0)
    ) {
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            StudyHeroSingleCard(
                book = recentBooks[page],
                rankLabel = if (page == 0) "正在阅读" else "最近在读 · ${page + 1}",
                onContinue = { onOpenBook(recentBooks[page]) }
            )
        }
        if (recentBooks.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(recentBooks.size) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(3.5.dp)
                            .width(if (selected) 14.dp else 4.dp)
                            .clip(luminaCapsuleShape())
                            .background(
                                if (selected) palette.accent.copy(alpha = 0.78f)
                                else palette.textSecondary.copy(alpha = 0.20f)
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun StudyHeroSingleCard(
    book: BookEntity,
    rankLabel: String,
    onContinue: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val isDark = palette.isDark
    val showCoverGlow = config.shelfStudyHeroEnabled &&
        !config.eInkFastMode &&
        config.glassMode != GlassMode.PURE_PAPER
    val coverGlowScale = if (config.glassMode == GlassMode.FROSTED_LITE) 0.56f else 1f
    val coverMood = rememberBookCoverMood(book = book, isDark = isDark, enabled = showCoverGlow)
    val pct = (book.overallProgress * 100f).coerceIn(0f, 100f)

    val bleedPrimary = coverMood?.bleedPrimary
    val bleedSecondary = coverMood?.bleedSecondary
    val heroAccent = remember(coverMood, palette.accent, palette.surface, isDark, showCoverGlow) {
        if (showCoverGlow && coverMood != null) {
            val tuned = CoverPaletteExtractor.adjustCoverAccentForTheme(coverMood.accent, isDark)
            ReaderThemes.ensureContrast(tuned, palette.surface, isDark, minRatio = 4.6)
        } else {
            palette.accent
        }
    }

    val borderColor = remember(heroAccent, bleedPrimary, isDark, config.glassMode) {
        if (config.glassMode == GlassMode.PURE_PAPER) {
            null
        } else if (bleedPrimary != null) {
            if (isDark) {
                lerp(Color.White.copy(alpha = 0.22f), bleedPrimary.copy(alpha = 0.58f), 0.46f)
            } else {
                lerp(Color.White.copy(alpha = 0.88f), bleedPrimary.copy(alpha = 0.48f), 0.42f)
            }
        } else if (isDark) {
            lerp(Color.White.copy(alpha = 0.22f), palette.accent.copy(alpha = 0.45f), 0.35f)
        } else {
            lerp(Color.White.copy(alpha = 0.86f), palette.accent.copy(alpha = 0.32f), 0.32f)
        }
    }

    val chapterMeta = remember(book.currentChapterIndex, book.chapterCount, book.totalReadSeconds, pct) {
        val unit = if (book.originType.contains("COMIC")) "话" else "章"
        val chPart = if (book.chapterCount > 0) {
            val ch = (book.currentChapterIndex + 1).coerceIn(1, book.chapterCount)
            "第 $ch / ${book.chapterCount} $unit"
        } else {
            String.format(Locale.US, "已读 %.1f%%", pct)
        }
        val durPart = if (book.totalReadSeconds >= 60L) " · 已读 ${formatDurationChinese(book.totalReadSeconds)}" else ""
        "$chPart$durPart"
    }

    GlassSurface(
        tier = GlassTier.CARD,
        opticalRole = GlassOpticalRole.HERO,
        borderColorOverride = borderColor,
        modifier = Modifier
            .fillMaxWidth()
            .luminaPressable(onClick = onContinue)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(164.dp)
        ) {
            if (showCoverGlow && bleedPrimary != null && bleedSecondary != null) {
                // Apple Music × Apple Books 级三层封面色彩满溢（严格锁定在续读卡内，绝不染脏全屏纯白底色）：
                // 1) 左侧封面背后浓郁反光 Aura；2) 右上角封面副色微彩柔雾；3) 右下极轻护读透明底纱保字锐利
                val surfaceProtect = palette.surface
                Spacer(
                    modifier = Modifier
                        .matchParentSize()
                        .drawWithCache {
                            val auraRadius = (size.width * 0.62f).coerceAtLeast(180f)
                            val spillRadius = (size.width * 0.56f).coerceAtLeast(160f)
                            val coverAura = Brush.radialGradient(
                                0.00f to bleedPrimary.copy(alpha = (if (isDark) 0.52f else 0.40f) * coverGlowScale),
                                0.38f to bleedPrimary.copy(alpha = (if (isDark) 0.28f else 0.22f) * coverGlowScale),
                                0.72f to bleedPrimary.copy(alpha = (if (isDark) 0.09f else 0.07f) * coverGlowScale),
                                1.00f to Color.Transparent,
                                center = Offset(size.width * 0.17f, size.height * 0.52f),
                                radius = auraRadius
                            )
                            val secondarySpill = Brush.radialGradient(
                                0.00f to bleedSecondary.copy(alpha = (if (isDark) 0.32f else 0.24f) * coverGlowScale),
                                0.52f to bleedSecondary.copy(alpha = (if (isDark) 0.11f else 0.09f) * coverGlowScale),
                                1.00f to Color.Transparent,
                                center = Offset(size.width * 0.86f, size.height * 0.16f),
                                radius = spillRadius
                            )
                            val horizontalFlow = Brush.horizontalGradient(
                                0.00f to bleedPrimary.copy(alpha = (if (isDark) 0.22f else 0.16f) * coverGlowScale),
                                0.34f to bleedPrimary.copy(alpha = (if (isDark) 0.12f else 0.08f) * coverGlowScale),
                                0.72f to bleedSecondary.copy(alpha = (if (isDark) 0.06f else 0.05f) * coverGlowScale),
                                1.00f to surfaceProtect.copy(alpha = (if (isDark) 0.08f else 0.16f) * coverGlowScale)
                            )
                            val topRimGlow = Brush.verticalGradient(
                                0.00f to Color.White.copy(alpha = (if (isDark) 0.12f else 0.42f) * coverGlowScale),
                                0.22f to Color.Transparent,
                                0.82f to Color.Transparent,
                                1.00f to bleedPrimary.copy(alpha = (if (isDark) 0.14f else 0.10f) * coverGlowScale)
                            )
                            onDrawBehind {
                                drawRect(horizontalFlow)
                                drawRect(coverAura)
                                drawRect(secondarySpill)
                                drawRect(topRimGlow)
                            }
                        }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(contentAlignment = Alignment.Center) {
                    // 封面底部同色环境柔影（Colored Ambient Shadow）
                    if (showCoverGlow && bleedPrimary != null) {
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .drawWithCache {
                                    val halo = Brush.radialGradient(
                                        0f to bleedPrimary.copy(alpha = if (isDark) 0.45f else 0.36f),
                                        0.7f to bleedPrimary.copy(alpha = if (isDark) 0.14f else 0.10f),
                                        1f to Color.Transparent,
                                        center = Offset(size.width * 0.5f, size.height * 0.62f),
                                        radius = size.maxDimension * 0.78f
                                    )
                                    onDrawBehind {
                                        drawCircle(
                                            brush = halo,
                                            radius = size.maxDimension * 0.78f,
                                            center = Offset(size.width * 0.5f, size.height * 0.62f)
                                        )
                                    }
                                }
                        )
                    }
                    BookCoverView(
                        title = book.title,
                        author = book.author,
                        coverPathOrUrl = book.coverPath,
                        referer = book.sourceUrl?.trimEnd('/')?.plus("/"),
                        chapterCount = book.chapterCount,
                        decodeWidthPx = 360,
                        decodeHeightPx = 504,
                        cornerRadius = 8.dp,
                        elevation = 5.dp,
                        modifier = Modifier.width(88.dp)
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = rankLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.6.sp
                            ),
                            color = heroAccent,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.5.sp,
                                lineHeight = 21.sp,
                                lineBreak = LineBreak.Heading
                            ),
                            color = palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (book.author.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = book.author,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = chapterMeta,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = String.format(Locale.US, "%.1f%%", pct),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = heroAccent
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            LuminaProgressBar(
                                progress = { book.overallProgress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(3.5.dp),
                                color = heroAccent,
                                trackColor = palette.divider.copy(alpha = 0.56f)
                            )
                            LuminaPrimaryButton(
                                onClick = onContinue,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                                Text("续读", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 平板 `EXPANDED` 右侧「最近在看」副卡：与左侧主续读卡平衡 12.1 寸横屏比例。
 */
@Composable
private fun ExpandedRecentSecondaryCard(
    primaryBook: BookEntity,
    secondaryBooks: List<BookEntity>,
    matchStudyHeight: Boolean,
    onOpenBook: (BookEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val cardHeight = if (matchStudyHeight) 164.dp else 88.dp

    GlassSurface(
        tier = GlassTier.CARD,
        modifier = modifier.staggeredEntrance(1)
    ) {
        if (secondaryBooks.isEmpty()) {
            val pct = (primaryBook.overallProgress * 100f).roundToInt()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = cardHeight)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "阅读概览",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (primaryBook.totalReadSeconds > 0L) {
                        "累计阅读 ${formatDurationChinese(primaryBook.totalReadSeconds)}"
                    } else {
                        "当前进度 $pct%"
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Serif),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (matchStudyHeight) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "继续阅读其他书籍后，这里将快捷呈现最近在看",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 2
                    )
                }
            }
        } else if (!matchStudyHeight) {
            val second = secondaryBooks.first()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = cardHeight)
                    .luminaPressable { onOpenBook(second) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookCoverView(
                    title = second.title,
                    author = second.author,
                    coverPathOrUrl = second.coverPath,
                    referer = second.sourceUrl?.trimEnd('/')?.plus("/"),
                    chapterCount = second.chapterCount,
                    cornerRadius = 6.dp,
                    elevation = 2.dp,
                    modifier = Modifier.width(44.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "最近在看",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        maxLines = 1
                    )
                    Text(
                        text = second.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${(second.overallProgress * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = cardHeight)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "最近在看",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.5.sp
                    ),
                    color = palette.accent
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    secondaryBooks.forEach { item ->
                        LuminaSubCard(
                            onClick = { onOpenBook(item) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                BookCoverView(
                                    title = item.title,
                                    author = item.author,
                                    coverPathOrUrl = item.coverPath,
                                    referer = item.sourceUrl?.trimEnd('/')?.plus("/"),
                                    chapterCount = item.chapterCount,
                                    cornerRadius = 4.dp,
                                    elevation = 1.dp,
                                    hardcoverDepth = false,
                                    modifier = Modifier.width(30.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = FontWeight.Medium
                                        ),
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${(item.overallProgress * 100f).roundToInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary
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

/**
 * 建筑级纤薄物理层板（供「层板书柜」与「书脊典藏」共用）：
 * - `FROSTED_GLASS`：6dp 利落纤薄透亮玻璃台面（微圆角 3dp）+ 顶部 1dp 清晰菲涅尔折射亮丝 + 12dp 柔和衰减环境投影；
 * - `WARM_WOOD`：8dp 精致建筑感实木台面（微圆角 2.5dp）+ 顶部受光丝线 + 极细木纹 + 12dp 自然落影。
 */
@Composable
internal fun ShelfBoardPlank(
    material: ShelfBoardMaterial,
    reflectionColors: List<Color> = emptyList(),
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val isDark = palette.isDark
    val eInk = config.eInkFastMode
    val isWood = material == ShelfBoardMaterial.WARM_WOOD
    val totalHeightDp = if (isWood) 24.dp else 21.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(totalHeightDp)
            .drawWithCache {
                val plankH = if (isWood) 10.dp.toPx() else 8.dp.toPx()
                val cr = if (isWood) 3.dp.toPx() else 3.5.dp.toPx()
                val shadowH = 14.dp.toPx().coerceAtMost((size.height - plankH).coerceAtLeast(4f))
                val highlightStroke = 1.dp.toPx()

                val woodTextureBrush = rememberWoodPlankBrush(isDark = isDark)
                val woodBodyBrush = Brush.verticalGradient(
                    colors = if (isDark) {
                        listOf(Color(0xFF60493B), Color(0xFF453429), Color(0xFF2B2019))
                    } else {
                        listOf(Color(0xFFF0DFC6), Color(0xFFD8B68E), Color(0xFFBC9368))
                    },
                    startY = 0f,
                    endY = plankH
                )
                val woodEndCapBrush = Brush.horizontalGradient(
                    0.00f to Color.Black.copy(alpha = if (isDark) 0.24f else 0.10f),
                    0.08f to Color.Transparent,
                    0.92f to Color.Transparent,
                    1.00f to Color.Black.copy(alpha = if (isDark) 0.24f else 0.10f)
                )
                val woodGrainColor = if (isDark) {
                    Color.Black.copy(alpha = 0.16f)
                } else {
                    Color(0xFF6B4828).copy(alpha = 0.12f)
                }
                val woodGrainHighlight = if (isDark) {
                    Color(0xFFFFE6C8).copy(alpha = 0.08f)
                } else {
                    Color.White.copy(alpha = 0.26f)
                }
                val woodTopHighlight = if (isDark) {
                    Color(0xFFFFE8CE).copy(alpha = 0.22f)
                } else {
                    Color.White.copy(alpha = 0.70f)
                }
                val woodBottomEdge = if (isDark) {
                    Color.Black.copy(alpha = 0.34f)
                } else {
                    Color(0xFF7B5734).copy(alpha = 0.28f)
                }

                val glassBodyBrush = Brush.verticalGradient(
                    colors = if (isDark) {
                        listOf(
                            Color.White.copy(alpha = 0.20f),
                            Color.White.copy(alpha = 0.09f),
                            Color.White.copy(alpha = 0.04f)
                        )
                    } else {
                        listOf(
                            Color.White.copy(alpha = 0.92f),
                            Color(0xFFEFF4FA).copy(alpha = 0.74f),
                            Color(0xFFDCE6F2).copy(alpha = 0.58f)
                        )
                    },
                    startY = 0f,
                    endY = plankH
                )
                val glassFresnelTop = Color.White.copy(alpha = if (isDark) 0.48f else 0.98f)
                val glassFresnelBottom = Color(0xFFB4D8FF).copy(alpha = if (isDark) 0.28f else 0.52f)
                val glassBorder = if (isDark) {
                    Color.White.copy(alpha = 0.16f)
                } else {
                    Color(0xFF7B8FA8).copy(alpha = 0.22f)
                }
                val dropShadowBrush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Black.copy(
                            alpha = when {
                                isDark -> if (isWood) 0.44f else 0.34f
                                isWood -> 0.19f
                                else -> 0.11f
                            }
                        ),
                        Color.Black.copy(alpha = if (isDark) 0.14f else 0.045f),
                        Color.Transparent
                    ),
                    startY = plankH,
                    endY = plankH + shadowH
                )
                val eInkLine = palette.divider

                onDrawBehind {
                    if (eInk) {
                        drawRoundRect(
                            color = eInkLine,
                            topLeft = Offset.Zero,
                            size = Size(size.width, 2.dp.toPx()),
                            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                        )
                        return@onDrawBehind
                    }

                    // 下方 14dp 柔和环境投影
                    val shadowInsetX = 6.dp.toPx()
                    drawRoundRect(
                        brush = dropShadowBrush,
                        topLeft = Offset(shadowInsetX, plankH - 0.5f),
                        size = Size((size.width - shadowInsetX * 2f).coerceAtLeast(4f), shadowH + 0.5f),
                        cornerRadius = CornerRadius(cr, cr)
                    )

                    if (isWood) {
                        drawRoundRect(
                            brush = woodBodyBrush,
                            topLeft = Offset.Zero,
                            size = Size(size.width, plankH),
                            cornerRadius = CornerRadius(cr, cr)
                        )
                        if (woodTextureBrush != null) {
                            drawRoundRect(
                                brush = woodTextureBrush,
                                topLeft = Offset.Zero,
                                size = Size(size.width, plankH),
                                cornerRadius = CornerRadius(cr, cr),
                                alpha = if (isDark) 0.56f else 0.50f
                            )
                        }
                        drawRoundRect(
                            brush = woodEndCapBrush,
                            topLeft = Offset.Zero,
                            size = Size(size.width, plankH),
                            cornerRadius = CornerRadius(cr, cr)
                        )
                        if (woodTextureBrush == null) {
                            // 回退：无预烘培木纹资产时的三层有机木纹细线
                            drawLine(woodGrainColor, Offset(10.dp.toPx(), plankH * 0.32f), Offset(size.width * 0.48f, plankH * 0.28f), 0.75f)
                            drawLine(woodGrainHighlight, Offset(size.width * 0.24f, plankH * 0.48f), Offset(size.width - 18.dp.toPx(), plankH * 0.46f), 0.65f)
                            drawLine(woodGrainColor, Offset(18.dp.toPx(), plankH * 0.68f), Offset(size.width - 12.dp.toPx(), plankH * 0.64f), 0.8f)
                            drawLine(woodGrainColor, Offset(size.width * 0.56f, plankH * 0.34f), Offset(size.width - 20.dp.toPx(), plankH * 0.38f), 0.6f)
                        }
                        // 顶部前倒角受光丝线 + 底部收口暗线
                        drawLine(woodTopHighlight, Offset(cr, highlightStroke * 0.5f), Offset(size.width - cr, highlightStroke * 0.5f), highlightStroke)
                        drawLine(woodBottomEdge, Offset(cr, plankH - 0.5f), Offset(size.width - cr, plankH - 0.5f), 0.85f)
                    } else {
                        // 8dp 双折射纤薄厚玻璃台面 + 每本书下方真实封面主色柔光倒影晕
                        drawRoundRect(
                            brush = glassBodyBrush,
                            topLeft = Offset.Zero,
                            size = Size(size.width, plankH),
                            cornerRadius = CornerRadius(cr, cr)
                        )
                        if (reflectionColors.isNotEmpty()) {
                            val slotW = size.width / reflectionColors.size.coerceAtLeast(1)
                            reflectionColors.forEachIndexed { idx, reflColor ->
                                val cx = slotW * idx + slotW * 0.5f
                                val reflW = (slotW * 0.66f).coerceAtLeast(28f)
                                val left = (cx - reflW * 0.5f).coerceAtLeast(4f)
                                val drawW = reflW.coerceAtMost(size.width - left - 4f).coerceAtLeast(4f)
                                val reflBrush = Brush.verticalGradient(
                                    colors = listOf(
                                        reflColor.copy(alpha = if (isDark) 0.24f else 0.16f),
                                        reflColor.copy(alpha = if (isDark) 0.08f else 0.05f),
                                        Color.Transparent
                                    ),
                                    startY = 0f,
                                    endY = plankH + 5.dp.toPx()
                                )
                                drawRoundRect(
                                    brush = reflBrush,
                                    topLeft = Offset(left, 0f),
                                    size = Size(drawW, plankH + 4.dp.toPx()),
                                    cornerRadius = CornerRadius(cr, cr)
                                )
                            }
                        }
                        // 双折射顶棱白丝 + 底棱微冷折射丝线
                        drawLine(glassFresnelTop, Offset(cr, highlightStroke * 0.5f), Offset(size.width - cr, highlightStroke * 0.5f), highlightStroke)
                        drawLine(glassFresnelBottom, Offset(cr, plankH - 0.7f), Offset(size.width - cr, plankH - 0.7f), 0.75.dp.toPx())
                        drawRoundRect(
                            color = glassBorder,
                            topLeft = Offset.Zero,
                            size = Size(size.width, plankH),
                            cornerRadius = CornerRadius(cr, cr),
                            style = Stroke(width = 0.55.dp.toPx())
                        )
                    }
                }
            }
    )
}

/**
 * 「层板书柜」单行：上方书封整齐落座在物理层板顶缘，下方紧贴层板与雅致书名行。
 */
private fun rememberWoodPlankBrush(isDark: Boolean): androidx.compose.ui.graphics.ShaderBrush? {
    val shader = com.luminaread.app.core.reader.PaperTextureHelper.getWoodPlankShader(isDark) ?: return null
    return androidx.compose.ui.graphics.ShaderBrush(shader)
}
@Composable
internal fun ShelfBoardRowItem(
    books: List<BookEntity>,
    columns: Int,
    horizontalGap: Dp,
    material: ShelfBoardMaterial,
    badgeLevel: ShelfBadgeLevel,
    isOrganizing: Boolean,
    selectedBookIds: Set<String>,
    onBookClick: (BookEntity) -> Unit,
    onBookLongClick: (BookEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val reflectionColors = remember(books, palette.isDark) {
        books.map { book ->
            val seed = CoverPaletteExtractor.deterministicSeedArgb(book.title.ifBlank { book.bookId })
            CoverPaletteExtractor.toMorandiMood(seed, palette.isDark).accent
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // 封面排（底部对齐，稳稳立在层板顶面）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(horizontalGap),
            verticalAlignment = Alignment.Bottom
        ) {
            books.forEach { book ->
                val isSelected = isOrganizing && book.bookId in selectedBookIds
                Box(modifier = Modifier.weight(1f)) {
                    ShelfBookCoverSlot(
                        book = book,
                        badgeLevel = badgeLevel,
                        isOrganizing = isOrganizing,
                        isSelected = isSelected,
                        pureGallery = false,
                        onClick = { onBookClick(book) },
                        onLongClick = { onBookLongClick(book) }
                    )
                }
            }
            val placeholders = (columns - books.size).coerceAtLeast(0)
            repeat(placeholders) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }

        // 物理层板顶缘极细落座接触影（消除悬浮脱离感，像精装书稳稳立在板面）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = if (palette.isDark) 0.28f else 0.14f)
                        )
                    )
                )
        )

        // 物理层板紧贴书底
        ShelfBoardPlank(
            material = material,
            reflectionColors = reflectionColors
        )

        // 层板下方精简书名与作者（无作者自动隐藏，无进度重复）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(horizontalGap),
            verticalAlignment = Alignment.Top
        ) {
            books.forEach { book ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .luminaCombinedPressable(
                            onClick = { onBookClick(book) },
                            onLongClick = { onBookLongClick(book) }
                        )
                ) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            lineHeight = 15.5.sp,
                            lineBreak = LineBreak.Heading
                        ),
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (book.author.isNotBlank()) {
                        Text(
                            text = book.author,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = palette.textSecondary.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 1.dp)
                        )
                    }
                }
            }
            val placeholders = (columns - books.size).coerceAtLeast(0)
            repeat(placeholders) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

/**
 * 「书脊典藏」单层书柜：竖排精装书脊并排成列 + 底部层板承托。
 */
@Composable
internal fun BookSpineShelfRow(
    books: List<BookEntity>,
    material: ShelfBoardMaterial,
    isOrganizing: Boolean,
    selectedBookIds: Set<String>,
    onBookClick: (BookEntity) -> Unit,
    onBookLongClick: (BookEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val reflectionColors = remember(books, palette.isDark) {
        books.map { book ->
            val seed = CoverPaletteExtractor.deterministicSeedArgb(book.title.ifBlank { book.bookId })
            CoverPaletteExtractor.toMorandiMood(seed, palette.isDark).accent
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            books.forEach { book ->
                BookSpineItem(
                    book = book,
                    isOrganizing = isOrganizing,
                    isSelected = isOrganizing && book.bookId in selectedBookIds,
                    onClick = { onBookClick(book) },
                    onLongClick = { onBookLongClick(book) }
                )
            }
        }
        ShelfBoardPlank(
            material = material,
            reflectionColors = reflectionColors
        )
    }
}

/**
 * 单本典藏精装书脊（重构升阶版）：
 * - 按章节/字数映射宽（38~64dp）+ 书名确定性高度差（156~180dp）；
 * - 织带堵头布端帽 + 布纹竖向微理 + 圆柱弧面高光 + 上下双道烫金压线 + 宣纸/暗金题签竖排衬线书名；
 * - 灵动抽拉微动效：按压时向上微抽出 7dp、轻倾并放大 1.045×，松手弹性落回槽位。
 */
@Composable
private fun BookSpineItem(
    book: BookEntity,
    isOrganizing: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val semantic = rememberSemanticColors(palette)
    val spineWidth = remember(book.chapterCount, book.totalCharCount) {
        (computeBookSpineWidthDp(book.chapterCount, book.totalCharCount) + 2f).coerceIn(38f, 64f).dp
    }
    val spineHeight = remember(book.title) {
        (computeBookSpineHeightDp(book.title) + 4f).dp
    }
    val coverMood = rememberBookCoverMood(book = book, isDark = palette.isDark, enabled = !config.eInkFastMode)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pullMotionDisabled = LuminaMotion.isMotionDisabled(config)
    val pullProgressState = animateFloatAsState(
        targetValue = if (isPressed && !pullMotionDisabled) 1f else 0f,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.72f, stiffnessBase = 480f),
        label = "spine_pull_out"
    )

    val spineBaseColor = remember(coverMood, book.title, palette.isDark, config.eInkFastMode) {
        if (config.eInkFastMode) {
            palette.surfaceVariant
        } else if (coverMood != null) {
            if (palette.isDark) {
                lerp(coverMood.primaryGlow, coverMood.accent, 0.34f)
            } else {
                lerp(coverMood.accent, Color(0xFF28231E), 0.32f)
            }
        } else {
            val seed = CoverPaletteExtractor.deterministicSeedArgb(book.title.ifBlank { book.bookId })
            val fallbackMood = CoverPaletteExtractor.toMorandiMood(seed, palette.isDark)
            if (palette.isDark) lerp(fallbackMood.primaryGlow, fallbackMood.accent, 0.34f)
            else lerp(fallbackMood.accent, Color(0xFF28231E), 0.32f)
        }
    }
    val textColor = remember(spineBaseColor) { ReaderThemes.contrastTextOn(spineBaseColor) }
    val goldAccent = remember(spineBaseColor, palette.isDark) {
        lerp(if (palette.isDark) Color(0xFFEBD09E) else Color(0xFFF3DDB4), textColor, 0.25f)
    }
    val headbandColor = remember(spineBaseColor, palette.accent) {
        lerp(palette.accent, Color(0xFFD6B985), 0.45f)
    }
    val spineShape = remember { luminaShape(topStart = 4.5.dp, topEnd = 4.5.dp, bottomEnd = 1.5.dp, bottomStart = 1.5.dp) }
    val labelShape = remember { luminaShape(2.5.dp) }
    val cylinderBrush = remember(spineBaseColor, config.eInkFastMode) {
        if (config.eInkFastMode) {
            Brush.horizontalGradient(listOf(spineBaseColor, spineBaseColor))
        } else {
            Brush.horizontalGradient(
                0.00f to Color.Black.copy(alpha = 0.28f),
                0.14f to Color.White.copy(alpha = 0.14f),
                0.34f to Color.White.copy(alpha = 0.08f),
                0.76f to Color.Black.copy(alpha = 0.05f),
                1.00f to Color.Black.copy(alpha = 0.32f)
            )
        }
    }
    val verticalTitle = remember(book.title) {
        val raw = book.title.ifBlank { "未命名" }.trim()
        // 超长系列名保留尾部卷号/数字，避免多卷丛书在书脊模式下全部撞名
        val clean = if (raw.length <= 9) {
            raw
        } else {
            val tail = raw.takeLast(3)
            val hasVolumeTail = tail.any { it.isDigit() || it in "卷册部集上下中终一二三四五六七八九十" }
            if (hasVolumeTail) "${raw.take(5)}·$tail" else raw.take(9)
        }
        clean.toCharArray().joinToString("\n")
    }

    Box(
        modifier = Modifier
            .width(spineWidth)
            .height(spineHeight)
            .graphicsLayer {
                val p = pullProgressState.value
                if (!pullMotionDisabled && p > 0.001f) {
                    translationY = -7.dp.toPx() * p
                    val s = 1f + 0.045f * p
                    scaleX = s
                    scaleY = s
                    rotationZ = -1.1f * p
                    shadowElevation = 6.dp.toPx() * p
                }
            }
            .clip(spineShape)
            .background(spineBaseColor)
            .background(cylinderBrush)
            .border(
                width = if (isSelected) 1.8.dp else 0.65.dp,
                color = if (isSelected) palette.accent else goldAccent.copy(alpha = 0.26f),
                shape = spineShape
            )
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        // 织带堵头布端帽 + 布纹竖向微理 + 上下双道烫金典藏压线
        Canvas(modifier = Modifier.fillMaxSize()) {
            val topBandH = 3.dp.toPx()
            drawRect(color = headbandColor.copy(alpha = 0.86f), topLeft = Offset.Zero, size = Size(size.width, topBandH))
            if (!config.eInkFastMode) {
                val weaveColor = Color.White.copy(alpha = 0.045f)
                var x = 5.dp.toPx()
                while (x < size.width - 4.dp.toPx()) {
                    drawLine(weaveColor, Offset(x, topBandH), Offset(x, size.height), 0.7f)
                    x += 4.5.dp.toPx()
                }
            }
            val lineColor = goldAccent.copy(alpha = 0.44f)
            val padX = 4.dp.toPx()
            drawLine(lineColor, Offset(padX, 11.dp.toPx()), Offset(size.width - padX, 11.dp.toPx()), 0.9.dp.toPx())
            drawLine(lineColor.copy(alpha = 0.24f), Offset(padX + 2.dp.toPx(), 13.5.dp.toPx()), Offset(size.width - padX - 2.dp.toPx(), 13.5.dp.toPx()), 0.6.dp.toPx())
            drawLine(lineColor.copy(alpha = 0.24f), Offset(padX + 2.dp.toPx(), size.height - 16.5.dp.toPx()), Offset(size.width - padX - 2.dp.toPx(), size.height - 16.5.dp.toPx()), 0.6.dp.toPx())
            drawLine(lineColor, Offset(padX, size.height - 14.dp.toPx()), Offset(size.width - padX, size.height - 14.dp.toPx()), 0.9.dp.toPx())
        }

        // 顶部状态：整理态选框 / 置顶图钉 / 追更红点
        if (isOrganizing) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 5.dp)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) palette.accent else Color.Black.copy(alpha = 0.45f))
                    .border(1.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(Icons.Outlined.Check, "已选", tint = ReaderThemes.contrastTextOn(palette.accent), modifier = Modifier.size(11.dp))
                }
            }
        } else if (book.isPinned || book.unreadNewChapters > 0) {
            Row(
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (book.isPinned) {
                    Icon(Icons.Rounded.PushPin, "置顶", tint = goldAccent, modifier = Modifier.size(10.dp))
                }
                if (book.unreadNewChapters > 0) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(semantic.danger))
                }
            }
        }

        // 典藏宣纸/暗金题签框 + 竖排衬线书名
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 20.dp, bottom = 21.dp, start = 5.dp, end = 5.dp)
                .clip(labelShape)
                .background(if (config.eInkFastMode) Color.Transparent else Color.Black.copy(alpha = 0.14f), labelShape)
                .border(0.65.dp, goldAccent.copy(alpha = 0.34f), labelShape)
                .padding(vertical = 4.dp, horizontal = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = verticalTitle,
                color = textColor,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (spineWidth >= 50.dp) 11.5.sp else 10.sp,
                lineHeight = if (spineWidth >= 50.dp) 13.8.sp else 12.2.sp,
                textAlign = TextAlign.Center,
                maxLines = 9,
                overflow = TextOverflow.Clip
            )
        }

        // 底部精致烫金进度丝带
        if (book.overallProgress > 0.005f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.5.dp)
                    .background(Color.Black.copy(alpha = 0.32f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(book.overallProgress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(lerp(palette.accent, goldAccent, 0.38f))
                )
            }
        }
    }
}

/**
 * 顶栏一键「书架陈列美学」同窗口玻璃浮层：
 * 实时切换 5 套样式 × 书架密度 × 层板材质 × 角标档位 × Hero 形态 × 动态氛围弥散背景。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BoxScope.BookshelfAestheticsSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onSelectLayoutStyle: (ShelfLayoutStyle) -> Unit,
    onSelectDensity: (ShelfDensity) -> Unit,
    onSelectBoardMaterial: (ShelfBoardMaterial) -> Unit,
    onSelectBadgeLevel: (ShelfBadgeLevel) -> Unit,
    onSelectHeroStyle: (ShelfHeroStyle) -> Unit,
    onToggleShowHero: (Boolean) -> Unit,
    onToggleAmbientCanvas: (Boolean) -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val layout = com.luminaread.app.ui.adaptive.LocalWindowLayoutState.current
    val adaptiveInsets = com.luminaread.app.ui.adaptive.LocalAdaptiveContentInsets.current
    val isActiveTab = LocalIsActiveTab.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    BackHandler(enabled = isActiveTab && visible) {
        onDismiss()
    }

    val dragOffsetY = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 88.dp.toPx() }
    LaunchedEffect(visible) {
        if (visible) dragOffsetY.snapTo(0f)
    }
    val navBottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val useSideSheet = layout.isExpanded

    AnimatedVisibility(
        visible = visible,
        enter = LuminaMotion.scrimEnter(config),
        exit = LuminaMotion.scrimExit(config),
        modifier = Modifier
            .fillMaxSize()
            .zIndex(22f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (palette.isDark) 0.54f else 0.32f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
        )
    }

    AnimatedVisibility(
        visible = visible,
        enter = LuminaMotion.sheetSlideEnter(fromEnd = useSideSheet, config = config),
        exit = LuminaMotion.sheetSlideExit(toEnd = useSideSheet, config = config),
        modifier = Modifier
            .align(if (useSideSheet) Alignment.CenterEnd else Alignment.BottomCenter)
            .zIndex(23f)
    ) {
        GlassSurface(
            tier = GlassTier.SHEET,
            dockedEdge = if (useSideSheet) GlassDockedEdge.END else GlassDockedEdge.BOTTOM,
            modifier = (if (useSideSheet) {
                Modifier
                    .width(400.dp)
                    .fillMaxHeight()
            } else {
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 580.dp)
                    .graphicsLayer {
                        translationY = dragOffsetY.value.coerceAtLeast(0f)
                    }
            }).pointerInput(Unit) { detectTapGestures {} }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        top = if (useSideSheet) 12.dp else 0.dp,
                        end = if (useSideSheet) adaptiveInsets.rightInset else 0.dp,
                        bottom = navBottomInset
                    )
            ) {
                // 下拉抓手（手机/中屏底部抽屉展示）
                if (!useSideSheet) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(dismissThresholdPx, config) {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        if (dragOffsetY.value >= dismissThresholdPx) {
                                            onDismiss()
                                        } else {
                                            scope.launch {
                                                dragOffsetY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch {
                                            dragOffsetY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                        }
                                    },
                                    onVerticalDrag = { _, dragAmount ->
                                        val next = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                        scope.launch { dragOffsetY.snapTo(next) }
                                    }
                                )
                            }
                            .padding(top = 10.dp, bottom = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(luminaCapsuleShape())
                                .background(palette.textSecondary.copy(alpha = 0.34f))
                        )
                    }
                }

                // 标题栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "书架陈列美学",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = palette.textPrimary
                        )
                        Text(
                            text = config.shelfLayoutStyle.desc,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Close, "关闭", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(top = 6.dp, bottom = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. 4 套核心陈列样式卡片均分同屏全可见
                    Text(
                        text = "陈列样式",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ShelfLayoutStyle.entries.forEach { style ->
                            val selected = config.shelfLayoutStyle == style
                            LuminaSubCard(
                                onClick = { onSelectLayoutStyle(style) },
                                selected = selected,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    ShelfStylePreviewGlyph(
                                        style = style,
                                        tint = if (selected) palette.accent else palette.textSecondary,
                                        modifier = Modifier.size(width = 48.dp, height = 34.dp)
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = style.label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                        ),
                                        color = if (selected) palette.accent else palette.textPrimary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // 2. 层板材质（层板书柜 / 书脊典藏专属高亮；非书柜样式自动淡化提示）
                    val usesBoard = config.shelfLayoutStyle == ShelfLayoutStyle.SHELF_BOARD ||
                        config.shelfLayoutStyle == ShelfLayoutStyle.SPINE_LIBRARY
                    LuminaSubCard(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = if (usesBoard) 1f else 0.58f }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "层板材质",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = if (usesBoard) "当前样式生效中" else "用于层板书柜 / 书脊典藏",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (usesBoard) palette.accent else palette.textSecondary
                                )
                            }
                            com.luminaread.app.ui.glass.GlassSegmentedControl(
                                options = ShelfBoardMaterial.entries.map { it to it.label },
                                selected = config.shelfBoardMaterial,
                                onSelect = onSelectBoardMaterial,
                                height = 34.dp
                            )
                        }
                    }

                    // 3. 密度与角标降噪
                    LuminaSubCard(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "排布密度",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.textPrimary
                                )
                                com.luminaread.app.ui.glass.GlassSegmentedControl(
                                    options = listOf(
                                        ShelfDensity.COMPACT to "紧凑",
                                        ShelfDensity.COMFORTABLE to "均衡",
                                        ShelfDensity.SPACIOUS to "宽松"
                                    ),
                                    selected = config.shelfDensity,
                                    onSelect = onSelectDensity,
                                    height = 34.dp
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "封面角标",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = config.shelfBadgeLevel.desc,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(start = 8.dp)
                                    )
                                }
                                com.luminaread.app.ui.glass.GlassSegmentedControl(
                                    options = ShelfBadgeLevel.entries.map { it to it.label },
                                    selected = config.shelfBadgeLevel,
                                    onSelect = onSelectBadgeLevel,
                                    height = 34.dp
                                )
                            }
                        }
                    }

                    // 4. 续读 Hero 形态与氛围背景
                    LuminaSubCard(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "顶部续读区",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = config.shelfHeroStyle.desc,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary
                                    )
                                }
                                LuminaSwitch(
                                    checked = config.showHeroBanner,
                                    onCheckedChange = onToggleShowHero
                                )
                            }

                            if (config.showHeroBanner) {
                                com.luminaread.app.ui.glass.GlassSegmentedControl(
                                    options = ShelfHeroStyle.entries.map { it to it.label },
                                    selected = config.shelfHeroStyle,
                                    onSelect = onSelectHeroStyle,
                                    height = 34.dp
                                )
                            }

                            if (config.glassMode != GlassMode.PURE_PAPER && !config.eInkFastMode) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "动态氛围弥散背景",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            color = palette.textPrimary
                                        )
                                        Text(
                                            text = "从最近阅读封面提取低饱和双色，柔光晕染书架顶部",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.textSecondary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    LuminaSwitch(
                                        checked = config.ambientShelfCanvas,
                                        onCheckedChange = onToggleAmbientCanvas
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

/**
 * 5 套陈列样式极简矢量示意缩略图（零位图、零分配）。
 */
@Composable
private fun ShelfStylePreviewGlyph(
    style: ShelfLayoutStyle,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cr = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        when (style) {
            ShelfLayoutStyle.CLASSIC_GRID -> {
                val cellW = (w - 8.dp.toPx()) / 3f
                val bookH = h * 0.62f
                for (i in 0 until 3) {
                    val x = i * (cellW + 4.dp.toPx())
                    drawRoundRect(tint.copy(alpha = 0.80f), Offset(x, 2f), Size(cellW, bookH), cr)
                    drawRoundRect(tint.copy(alpha = 0.35f), Offset(x, bookH + 5f), Size(cellW * 0.8f, 3f), cr)
                }
            }
            ShelfLayoutStyle.SHELF_BOARD -> {
                val cellW = (w - 8.dp.toPx()) / 3f
                val bookH = h * 0.66f
                for (i in 0 until 3) {
                    val x = i * (cellW + 4.dp.toPx())
                    drawRoundRect(tint.copy(alpha = 0.78f), Offset(x, 2f), Size(cellW, bookH), cr)
                }
                drawRoundRect(
                    tint,
                    Offset(0f, bookH + 3f),
                    Size(w, 4.5.dp.toPx()),
                    CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
            }
            ShelfLayoutStyle.GALLERY_PURE -> {
                val cellW = (w - 4.dp.toPx()) / 2f
                for (i in 0 until 2) {
                    val x = i * (cellW + 4.dp.toPx())
                    drawRoundRect(tint.copy(alpha = 0.85f), Offset(x, 1f), Size(cellW, h - 2f), cr)
                }
            }
            ShelfLayoutStyle.SPINE_LIBRARY -> {
                val widths = floatArrayOf(0.16f, 0.22f, 0.14f, 0.20f, 0.16f)
                val heights = floatArrayOf(0.76f, 0.82f, 0.70f, 0.80f, 0.74f)
                var x = 2f
                val plankY = h - 5.dp.toPx()
                for (i in widths.indices) {
                    val bw = w * widths[i]
                    val bh = plankY * heights[i]
                    drawRoundRect(tint.copy(alpha = 0.78f), Offset(x, plankY - bh), Size(bw, bh), cr)
                    x += bw + 2.dp.toPx()
                }
                drawRoundRect(tint, Offset(0f, plankY + 1f), Size(w, 3.5.dp.toPx()), cr)
            }
        }
    }
}
