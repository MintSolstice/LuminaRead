package com.luminaread.app.ui.comic

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Nightlight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.SingletonImageLoader
import coil3.compose.SubcomposeAsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.size.Size
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.luminaread.app.core.comic.ComicArchiveParser
import com.luminaread.app.core.comic.ComicManifest
import com.luminaread.app.core.comic.ComicPageImage
import com.luminaread.app.core.comic.ComicReadingMode
import com.luminaread.app.core.comic.ComicSpread
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalGlassPureFrostMode
import com.luminaread.app.ui.glass.LocalLuminaBackdrop
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LocalLuminaHazeState
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.reader.ReaderSyncConflictBanner
import com.luminaread.app.ui.reader.VolumeKeyDirection
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemePalette
import com.luminaread.app.viewmodel.AppServices
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * LuminaRead v1.8.0 原生 120Hz 漫画阅读器（零 WebView）：
 * - 支持本地 `.cbz/.zip`（按需单页流式解压）、本地图片文件夹与 Legado `bookSourceType == 2` 在线漫画源；
 * - 3 种模式：条漫瀑布流 (WEBTOON)、日漫 (RTL 右→左)、普漫 (LTR 左→右)；
 * - 平板横屏智能双页对开（跨页宽图自动独占居中，普通竖图自动两两配对）；
 * - 双指无级缩放 (1x–4x) + 双击放大/还原 + 放大状态平移不与翻页冲突；
 * - 后台 Coil 预加载前后 4 页、防盗链 header 注入、整话离线缓存、夜间护眼压暗；
 * - 深度接入阅读时长统计、进度持久化、云同步防抖推送与音量键翻页。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComicReaderScreen(
    bookId: String,
    config: ReaderConfig,
    volumeKeyEvents: SharedFlow<VolumeKeyDirection>,
    onUpdateGlobalConfig: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    onVolumeTurnEnabledChanged: (Boolean) -> Unit,
    onOverlayVisibilityChanged: (Boolean) -> Unit = {},
    onForceDarkSurfaceChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val layout = LocalWindowLayoutState.current
    val basePalette = LocalReaderPalette.current
    // 漫画阅读器专属暗房玻璃色板（保留用户强调色与光晕色，根治浅色全局主题下暗底白条/反差刺眼）
    val palette = remember(
        basePalette.accent,
        basePalette.accentGlowColor,
        basePalette.secondaryGlowColor
    ) {
        ReaderThemePalette(
            id = "comic_darkroom",
            name = "漫画暗房",
            description = "漫画沉浸暗房玻璃色板",
            background = Color(0xFF0E0F12),
            surface = Color(0xFF17191E),
            surfaceVariant = Color(0xFF23262E),
            textPrimary = Color(0xFFECEEF2),
            textSecondary = Color(0xFFA0A6B2),
            accent = basePalette.accent,
            divider = Color(0xFF2D313B),
            isDark = true,
            accentGlowColor = basePalette.accentGlowColor,
            secondaryGlowColor = basePalette.secondaryGlowColor
        )
    }
    val scope = rememberCoroutineScope()
    val services = remember(context) { AppServices.get(context) }
    val bookDao = services.container.database.bookDao()
    val syncEngine = services.syncEngine
    val timer = services.readingTimerController

    var bookEntity by remember(bookId) { mutableStateOf<BookEntity?>(null) }
    var manifest by remember(bookId) { mutableStateOf<ComicManifest?>(null) }
    var currentChapterIndex by remember(bookId) { mutableIntStateOf(0) }
    var currentPageIndex by remember(bookId) { mutableIntStateOf(0) }
    var pages by remember(bookId) { mutableStateOf<List<ComicPageImage>>(emptyList()) }
    var isLoading by remember(bookId) { mutableStateOf(true) }
    var errorMsg by remember(bookId) { mutableStateOf<String?>(null) }
    var showControls by remember { mutableStateOf(false) }
    var showChapterDrawer by remember { mutableStateOf(false) }
    var showNightDimBar by remember { mutableStateOf(false) }
    var showSwitchSourceDialog by remember(bookId) { mutableStateOf(false) }
    var showPreviewExitDialog by remember(bookId) { mutableStateOf(false) }
    var isCachingChapter by remember { mutableStateOf(false) }
    var reloadNonce by remember(bookId) { mutableIntStateOf(0) }
    var manifestReloadNonce by remember(bookId) { mutableIntStateOf(0) }
    var pendingGoToLastPage by remember(bookId) { mutableStateOf(false) }
    var isComicForeground by remember { mutableStateOf(true) }
    // 滑条拖动目标页通道（确保条漫与翻页模式下拖动底栏滑条都能精准跳页）
    var jumpTargetPage by remember(bookId, currentChapterIndex) { mutableStateOf<Pair<Int, Long>?>(null) }
    // 实时图片真实宽高缓存（用于平板横屏动态识别跨页宽图并独占一屏）
    var pageDimensions by remember(bookId, currentChapterIndex) { mutableStateOf<Map<Int, Pair<Int, Int>>>(emptyMap()) }

    var readingMode by remember(config.comicReadingMode) {
        mutableStateOf(ComicReadingMode.parse(config.comicReadingMode))
    }
    var doublePageEnabled by remember(config.comicDoublePageOnTablet) {
        mutableStateOf(config.comicDoublePageOnTablet)
    }
    var nightDimAlpha by remember(config.comicNightDimAlpha) {
        mutableFloatStateOf(config.comicNightDimAlpha.coerceIn(0f, 0.45f))
    }

    val isOnlineComic = bookEntity?.originType == BookOriginType.ONLINE_COMIC.name
    val chapters = manifest?.chapters.orEmpty()
    val activeChapter = chapters.getOrNull(currentChapterIndex)

    // 保持屏幕常亮
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity, config.comicKeepScreenOn) {
        if (config.comicKeepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // 强制暗房系统栏：漫画底色恒暗，浅色全局主题下也保持状态栏/导航栏亮白图标不隐身
    val currentOnForceDarkSurface by rememberUpdatedState(onForceDarkSurfaceChanged)
    DisposableEffect(Unit) {
        currentOnForceDarkSurface(true)
        onDispose { currentOnForceDarkSurface(false) }
    }

    // 状态栏联动：与顶底栏动画错峰 180ms，避开 HyperOS InsetsAnimation 与 AGSL 滑入/滑出撞车触发 QueueBuffer 超时
    LaunchedEffect(showControls, showChapterDrawer) {
        val visible = showControls || showChapterDrawer
        delay(if (visible) 180L else 190L)
        onOverlayVisibilityChanged(visible)
    }

    // 音量键翻页
    // v3.3.0 漫画阅读器同步防音量键冲突：打开控制栏或目录抽屉时归还实体音量键给系统调音量
    val interceptVol = config.volumeKeyTurnPage && !showChapterDrawer && !showControls
    LaunchedEffect(interceptVol) { onVolumeTurnEnabledChanged(interceptVol) }
    DisposableEffect(Unit) {
        onDispose { onVolumeTurnEnabledChanged(false) }
    }

    // 阅读时长统计（含 5s 前台增量心跳落盘）与退出云同步
    DisposableEffect(lifecycleOwner, bookId) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isComicForeground = true
                    timer.onForegroundChanged(true)
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isComicForeground = false
                    timer.onForegroundChanged(false)
                    syncEngine.pushImmediateOnExit()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        timer.onBookOpened(bookId)
        timer.onForegroundChanged(true)
        syncEngine.onEnterReadingSession(bookId)
        onDispose {
            isComicForeground = false
            timer.onForegroundChanged(false)
            syncEngine.pushImmediateOnExit()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 自动同步跨设备新进度后的底部撤销弹条状态（支持 8 秒自动收起与一键返回原话）
    var comicAutoSyncUndoHint by remember(bookId) {
        mutableStateOf(syncEngine.consumePendingAutoJumpHint(bookId))
    }

    LaunchedEffect(comicAutoSyncUndoHint) {
        if (comicAutoSyncUndoHint != null) {
            kotlinx.coroutines.delay(8_000L)
            comicAutoSyncUndoHint = null
        }
    }

    // 另一设备有更新进度时自动无感跟进跳转，并弹出底部撤销弹条支持一键返回原话
    LaunchedEffect(syncEngine, bookId, chapters.size) {
        if (chapters.isEmpty()) return@LaunchedEffect
        syncEngine.autoAppliedSync.collect { applied ->
            if (applied != null && applied.bookId == bookId) {
                val targetCh = if (applied.remoteChapterTitle.isNotBlank()) {
                    val asOnline = chapters.mapIndexed { i, c ->
                        com.luminaread.app.core.model.OnlineChapterItem(i, c.title, c.onlineChapterUrl)
                    }
                    com.luminaread.app.core.source.OnlineBookService.matchChapterIndex(
                        applied.remoteChapterTitle,
                        applied.remoteChapterIndex,
                        asOnline
                    )
                } else {
                    applied.remoteChapterIndex.coerceIn(0, chapters.lastIndex)
                }
                val targetPage = applied.remoteCharOffset.coerceAtLeast(0)
                if (targetCh == currentChapterIndex) {
                    currentPageIndex = targetPage
                    jumpTargetPage = targetPage to System.nanoTime()
                } else {
                    currentChapterIndex = targetCh
                    currentPageIndex = targetPage
                }
                bookEntity = bookEntity?.copy(
                    currentChapterIndex = targetCh,
                    currentCharOffset = targetPage,
                    lastChapterTitle = chapters.getOrNull(targetCh)?.title.orEmpty()
                )
                syncEngine.clearAutoAppliedSync()
                comicAutoSyncUndoHint = applied
            }
        }
    }
    LaunchedEffect(bookId, isComicForeground) {
        if (!isComicForeground) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(5000L)
            timer.tick()
        }
    }

    // 初始化漫画元数据（若刚从云端同步过来尚无本地 ComicManifest，自动拉取在线漫画目录重建并跨源对齐话数）
    LaunchedEffect(bookId, manifestReloadNonce) {
        isLoading = true
        errorMsg = null
        var entity = withContext(Dispatchers.IO) { bookDao.getById(bookId) }
        var mf = withContext(Dispatchers.IO) { ComicArchiveParser.loadManifest(context, bookId) }
        val curEntity = entity
        if (curEntity != null && curEntity.originType == BookOriginType.ONLINE_COMIC.name && (mf == null || mf.chapters.isEmpty())) {
            val onlineUrl = curEntity.onlineBookUrl.orEmpty()
            val srcUrl = curEntity.sourceUrl.orEmpty()
            if (onlineUrl.isNotBlank() && srcUrl.isNotBlank()) {
                val rebuilt = withContext(Dispatchers.IO) {
                    runCatching {
                        val detail = services.onlineBookService.getBookDetail(
                            com.luminaread.app.core.model.OnlineBookItem(
                                sourceUrl = srcUrl,
                                sourceName = "在线漫画源",
                                bookUrl = onlineUrl,
                                name = curEntity.title,
                                author = curEntity.author,
                                coverUrl = curEntity.coverPath,
                                bookSourceType = 2
                            )
                        ).getOrThrow()
                        if (detail.chapters.isEmpty()) error("漫画目录为空")
                        val resolvedCover = curEntity.coverPath?.takeIf { it.isNotBlank() } ?: detail.item.coverUrl
                        val newMf = ComicManifest(
                            bookId = bookId,
                            title = curEntity.title,
                            author = curEntity.author,
                            coverPath = resolvedCover,
                            sourceUrl = srcUrl,
                            chapters = detail.chapters.mapIndexed { idx, ch ->
                                com.luminaread.app.core.comic.ComicLocalChapter(
                                    index = idx,
                                    title = ch.title,
                                    onlineChapterUrl = ch.url
                                )
                            }
                        )
                        ComicArchiveParser.saveManifest(context, newMf)
                        val alignedIdx = if (curEntity.lastChapterTitle.isNotBlank()) {
                            com.luminaread.app.core.source.OnlineBookService.matchChapterIndex(
                                curEntity.lastChapterTitle,
                                curEntity.currentChapterIndex,
                                detail.chapters
                            )
                        } else {
                            curEntity.currentChapterIndex.coerceIn(0, detail.chapters.lastIndex)
                        }
                        val updatedEnt = curEntity.copy(
                            coverPath = resolvedCover,
                            chapterCount = detail.chapters.size,
                            currentChapterIndex = alignedIdx
                        )
                        bookDao.upsert(updatedEnt)
                        updatedEnt to newMf
                    }.getOrNull()
                }
                if (rebuilt != null) {
                    entity = rebuilt.first
                    mf = rebuilt.second
                }
            }
        }
        bookEntity = entity
        manifest = mf
        if (entity == null || mf == null || mf.chapters.isEmpty()) {
            errorMsg = if (entity?.originType == BookOriginType.ONLINE_COMIC.name) {
                "在线漫画目录加载失败，请检查书源或点击「换其他源」"
            } else {
                "未找到漫画目录数据，请重新导入或从书源打开"
            }
            isLoading = false
            return@LaunchedEffect
        }
        var targetChIdx = entity.currentChapterIndex.coerceIn(0, mf.chapters.lastIndex)
        if (entity.lastChapterTitle.isNotBlank()) {
            val curTitle = mf.chapters.getOrNull(targetChIdx)?.title.orEmpty()
            if (curTitle.isBlank() ||
                com.luminaread.app.core.source.OnlineBookService.normalizeChapterTitle(curTitle) !=
                com.luminaread.app.core.source.OnlineBookService.normalizeChapterTitle(entity.lastChapterTitle)
            ) {
                val asOnline = mf.chapters.mapIndexed { i, c ->
                    com.luminaread.app.core.model.OnlineChapterItem(i, c.title, c.onlineChapterUrl)
                }
                targetChIdx = com.luminaread.app.core.source.OnlineBookService.matchChapterIndex(
                    entity.lastChapterTitle,
                    targetChIdx,
                    asOnline
                )
            }
        }
        currentChapterIndex = targetChIdx
        currentPageIndex = entity.currentCharOffset.coerceAtLeast(0)
    }

    // 按话加载图片列表（本地 CBZ 按需解压 / 在线优先查离线缓存再拉书源）
    LaunchedEffect(manifest?.bookId, currentChapterIndex, reloadNonce) {
        val mf = manifest ?: return@LaunchedEffect
        val ch = mf.chapters.getOrNull(currentChapterIndex) ?: return@LaunchedEffect
        // 切话立即清空旧页，防止加载窗口期把旧话页数误写入新话进度
        pages = emptyList()
        isLoading = true
        errorMsg = null
        val loaded = withContext(Dispatchers.IO) {
            if (isOnlineComic) {
                val localCacheDir = File(context.filesDir, "books/$bookId/comic_cache/ch_$currentChapterIndex")
                val inspection = com.luminaread.app.core.source.GlobalDownloadManager.inspectComicChapterCache(localCacheDir)
                if (inspection.isComplete && inspection.filesByIndex.isNotEmpty()) {
                    return@withContext Result.success(
                        inspection.filesByIndex.entries.mapIndexed { idx, (_, f) -> ComicPageImage(idx, f.absolutePath) }
                    )
                }
                val srcUrl = mf.sourceUrl ?: bookEntity?.sourceUrl.orEmpty()
                val onlineRes = services.onlineBookService.fetchComicChapterPages(srcUrl, ch.onlineChapterUrl)
                onlineRes.fold(
                    onSuccess = { remotePages ->
                        // 局部残缺缓存时：已缓存页直读本地，漏页自动联网补齐，彻底告别残缺 1 页永久屏蔽联网
                        val merged = remotePages.mapIndexed { idx, remote ->
                            val cachedFile = inspection.filesByIndex[idx]
                            if (cachedFile != null) ComicPageImage(idx, cachedFile.absolutePath) else remote
                        }
                        Result.success(merged)
                    },
                    onFailure = { err ->
                        if (inspection.filesByIndex.isNotEmpty()) {
                            Result.success(
                                inspection.filesByIndex.entries.mapIndexed { idx, (_, f) -> ComicPageImage(idx, f.absolutePath) }
                            )
                        } else {
                            Result.failure(err)
                        }
                    }
                )
            } else {
                val list = ch.entryPaths.mapIndexed { idx, entryPath ->
                    val resolved = ComicArchiveParser.resolveLocalComicPage(context, mf, currentChapterIndex, idx)
                        ?: entryPath
                    ComicPageImage(index = idx, uriOrUrl = resolved)
                }
                if (list.isEmpty()) Result.failure(IllegalStateException("本话没有图片"))
                else Result.success(list)
            }
        }
        loaded.onSuccess { list ->
            pages = list
            if (pendingGoToLastPage) {
                currentPageIndex = list.lastIndex.coerceAtLeast(0)
                pendingGoToLastPage = false
            } else if (currentPageIndex >= list.size) {
                currentPageIndex = 0
            }
            isLoading = false
        }.onFailure { err ->
            pendingGoToLastPage = false
            pages = emptyList()
            errorMsg = err.message ?: "加载漫画图片失败"
            isLoading = false
        }
    }

    // 进度持久化 + 活跃阅读计时心跳（仅真实位置变化才写库更新 updatedAt，彻底避免进书覆盖另一设备进度）
    LaunchedEffect(currentChapterIndex, currentPageIndex, pages.size, chapters.size) {
        if (chapters.isEmpty() || pages.isEmpty()) return@LaunchedEffect
        timer.onInteraction()
        val ent = bookEntity
        val posChanged = ent == null ||
            ent.currentChapterIndex != currentChapterIndex ||
            ent.currentCharOffset != currentPageIndex
        if (!posChanged) return@LaunchedEffect
        val chapterFrac = (currentPageIndex + 1).toFloat() / pages.size.coerceAtLeast(1)
        val overall = ((currentChapterIndex + chapterFrac) / chapters.size.coerceAtLeast(1)).coerceIn(0f, 1f)
        val curChTitle = chapters.getOrNull(currentChapterIndex)?.title.orEmpty()
        bookEntity = ent?.copy(
            currentChapterIndex = currentChapterIndex,
            currentCharOffset = currentPageIndex,
            overallProgress = overall,
            lastChapterTitle = curChTitle.ifBlank { ent.lastChapterTitle }
        )
        syncEngine.markProgressDirty(bookId)
        services.appIoScope.launch(NonCancellable) {
            runCatching {
                bookDao.updateProgress(
                    bookId = bookId,
                    chapterIndex = currentChapterIndex,
                    charOffset = currentPageIndex,
                    overallProgress = overall,
                    chapterTitle = curChTitle
                )
            }
        }
    }

    // 后台预加载前后 4 页图片
    val imageLoader = remember(context) { SingletonImageLoader.get(context) }
    LaunchedEffect(currentPageIndex, pages) {
        if (pages.isEmpty()) return@LaunchedEffect
        val prefetchRange = (currentPageIndex - 1).coerceAtLeast(0)..(currentPageIndex + 4).coerceAtMost(pages.lastIndex)
        for (i in prefetchRange) {
            val page = pages[i]
            val req = buildComicImageRequest(context, page)
            imageLoader.enqueue(req)
        }
    }

    val requestExitComic: () -> Unit = {
        if (isOnlineComic && bookEntity?.isInShelf == false) {
            showPreviewExitDialog = true
        } else {
            onBack()
        }
    }

    BackHandler {
        when {
            showPreviewExitDialog -> showPreviewExitDialog = false
            showSwitchSourceDialog -> showSwitchSourceDialog = false
            showChapterDrawer -> showChapterDrawer = false
            showControls && showNightDimBar -> showNightDimBar = false
            showControls -> showControls = false
            else -> requestExitComic()
        }
    }

    val comicBackdrop = rememberLayerBackdrop()
    val comicHazeState = rememberHazeState()
    // 与系统状态栏显隐策略保持唯一真相源对齐，消除 ALWAYS_HIDE 顶部空白与 HIDE_IN_READER 状态栏碰撞
    val topBarInset = com.luminaread.app.ui.glass.resolveReaderOverlayTopInsetDp(
        statusBarMode = config.statusBarMode,
        extendIntoCutout = config.extendIntoCutout,
        statusBarTopDp = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
        cutoutTopDp = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    )
    val bottomBarInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()

    // 单轨互斥离屏抓帧：仅浮层可见或动态退场保活期间挂载 layerBackdrop，正常看漫 0 全屏离屏开销、退场零白闪
    val hasVisibleComicOverlay = showControls || showChapterDrawer
    var keepComicBackdropAlive by remember { mutableStateOf(hasVisibleComicOverlay) }
    LaunchedEffect(hasVisibleComicOverlay, config.motionStyle, config.motionSpeedScale, config.eInkFastMode) {
        if (hasVisibleComicOverlay) {
            keepComicBackdropAlive = true
        } else {
            val keepMs = LuminaMotion.durationMs(280, config).toLong()
            if (keepMs > 0L) delay(keepMs + 60L)
            keepComicBackdropAlive = false
        }
    }
    val effectiveComicOverlayActive = hasVisibleComicOverlay || keepComicBackdropAlive
    val comicAgslCapable = !config.eInkFastMode &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        config.glassMode == GlassMode.LIQUID_BLUR
    val enableComicAgslBackdrop = effectiveComicOverlayActive && comicAgslCapable
    val enableComicHazeFallback = effectiveComicOverlayActive &&
        !config.eInkFastMode &&
        !comicAgslCapable &&
        config.glassMode == GlassMode.LIQUID_BLUR

    CompositionLocalProvider(
        LocalReaderPalette provides palette,
        LocalLuminaBackdrop provides if (enableComicAgslBackdrop) comicBackdrop else null,
        LocalLuminaHazeState provides if (enableComicHazeFallback) comicHazeState else null,
        LocalGlassPureFrostMode provides true
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0E0F12))
        ) {
            val isWideLandscape = maxWidth >= 700.dp && maxWidth > maxHeight
            val enrichedPages = remember(pages, pageDimensions) {
                if (pageDimensions.isEmpty()) pages
                else pages.map { p ->
                    val dims = pageDimensions[p.index]
                    if (dims != null && (p.width != dims.first || p.height != dims.second)) {
                        p.copy(width = dims.first, height = dims.second)
                    } else p
                }
            }
            val spreads = remember(enrichedPages, isWideLandscape, doublePageEnabled, readingMode) {
                ComicArchiveParser.groupIntoSpreads(
                    pages = enrichedPages,
                    isWideLandscape = isWideLandscape && readingMode != ComicReadingMode.WEBTOON,
                    doublePageEnabled = doublePageEnabled
                )
            }

            // 漫画内容主层（单轨互斥作为液态玻璃控制栏取样源）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        when {
                            enableComicAgslBackdrop -> Modifier.layerBackdrop(comicBackdrop)
                            enableComicHazeFallback -> Modifier.hazeSource(state = comicHazeState)
                            else -> Modifier
                        }
                    )
            ) {
                when {
                    isLoading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = palette.accent)
                                Spacer(modifier = Modifier.height(10.dp))
                                Text("正在加载漫画…", color = Color.White.copy(alpha = 0.78f))
                            }
                        }
                    }

                    errorMsg != null -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Text(errorMsg.orEmpty(), color = Color.White.copy(alpha = 0.85f))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    LuminaPrimaryButton(
                                        onClick = {
                                            if (manifest == null || chapters.isEmpty()) {
                                                manifestReloadNonce++
                                            } else {
                                                reloadNonce++
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("重试", style = MaterialTheme.typography.labelLarge)
                                    }
                                    if (isOnlineComic) {
                                        LuminaPrimaryButton(
                                            onClick = { showSwitchSourceDialog = true },
                                            containerColor = Color(0xFF2D313B)
                                        ) {
                                            Icon(Icons.Outlined.SwapHoriz, null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("换其他源", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    readingMode == ComicReadingMode.WEBTOON -> {
                        key("${bookId}_$currentChapterIndex") {
                            WebtoonScrollViewer(
                                pages = pages,
                                initialPageIndex = currentPageIndex,
                                jumpTarget = jumpTargetPage,
                                hasNextChapter = currentChapterIndex < chapters.lastIndex,
                                onPageChanged = { currentPageIndex = it },
                                onDimensionsResolved = { idx, w, h ->
                                    if (pageDimensions[idx] == null && w > 0 && h > 0) {
                                        pageDimensions = pageDimensions + (idx to (w to h))
                                    }
                                },
                                onToggleControls = {
                                    val next = !showControls
                                    showControls = next
                                    if (!next) showNightDimBar = false
                                },
                                onNextChapter = {
                                    if (currentChapterIndex < chapters.lastIndex) {
                                        currentChapterIndex++
                                        currentPageIndex = 0
                                    }
                                },
                                volumeKeyEvents = volumeKeyEvents,
                                interceptVolume = interceptVol
                            )
                        }
                    }

                    else -> {
                        key("${bookId}_$currentChapterIndex") {
                            ComicPagedViewer(
                            spreads = spreads,
                            isRtl = readingMode == ComicReadingMode.RTL,
                            initialPageIndex = currentPageIndex,
                            jumpTarget = jumpTargetPage,
                            onPageChanged = { currentPageIndex = it },
                            onDimensionsResolved = { idx, w, h ->
                                if (pageDimensions[idx] == null && w > 0 && h > 0) {
                                    pageDimensions = pageDimensions + (idx to (w to h))
                                }
                            },
                            onToggleControls = {
                                val next = !showControls
                                showControls = next
                                if (!next) showNightDimBar = false
                            },
                            onReachPrevChapter = {
                                if (currentChapterIndex > 0) {
                                    pendingGoToLastPage = true
                                    currentChapterIndex--
                                    currentPageIndex = 0
                                } else {
                                    onShowMessage("已经是第一话")
                                }
                            },
                            onReachNextChapter = {
                                if (currentChapterIndex < chapters.lastIndex) {
                                    currentChapterIndex++
                                    currentPageIndex = 0
                                } else {
                                    onShowMessage("已经是最新一话")
                                }
                            },
                            volumeKeyEvents = volumeKeyEvents,
                            interceptVolume = interceptVol
                        )
                        }
                    }
                }

                // 夜间护眼压暗层（零性能损耗）
                if (nightDimAlpha > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = nightDimAlpha))
                    )
                }
            }

            // 云同步自动跳转撤销弹条（漫画手机与平板同步支持）
            com.luminaread.app.ui.reader.ReaderSyncAutoJumpUndoBanner(
                hint = comicAutoSyncUndoHint,
                canShow = !showControls && !showChapterDrawer && !isLoading,
                config = config,
                onUndo = { undoTarget ->
                    if (chapters.isNotEmpty() && undoTarget.previousChapterIndex >= 0) {
                        val prevCh = undoTarget.previousChapterIndex.coerceIn(0, chapters.lastIndex)
                        val prevPage = undoTarget.previousCharOffset.coerceAtLeast(0)
                        if (prevCh == currentChapterIndex) {
                            currentPageIndex = prevPage
                            jumpTargetPage = prevPage to System.nanoTime()
                        } else {
                            currentChapterIndex = prevCh
                            currentPageIndex = prevPage
                        }
                        bookEntity = bookEntity?.copy(
                            currentChapterIndex = prevCh,
                            currentCharOffset = prevPage,
                            lastChapterTitle = chapters.getOrNull(prevCh)?.title.orEmpty()
                        )
                        syncEngine.markProgressDirty(bookId)
                        syncEngine.pushImmediateOnExit(delayMs = 150L, force = true)
                    }
                    comicAutoSyncUndoHint = null
                },
                onDismiss = { comicAutoSyncUndoHint = null },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 28.dp)
            )

            // 云同步进度冲突温和提示（漫画阅读器同步支持）
            ReaderSyncConflictBanner(
                bookId = bookId,
                syncEngine = syncEngine,
                canShow = comicAutoSyncUndoHint == null && !showControls && !showChapterDrawer && !isLoading,
                config = config,
                onAcceptRemote = { chIdx, pageIdx, chTitle ->
                    if (chapters.isNotEmpty()) {
                        val targetCh = if (chTitle.isNotBlank()) {
                            val asOnline = chapters.mapIndexed { i, c ->
                                com.luminaread.app.core.model.OnlineChapterItem(i, c.title, c.onlineChapterUrl)
                            }
                            com.luminaread.app.core.source.OnlineBookService.matchChapterIndex(
                                chTitle,
                                chIdx,
                                asOnline
                            )
                        } else {
                            chIdx.coerceIn(0, chapters.lastIndex)
                        }
                        val targetPage = pageIdx.coerceAtLeast(0)
                        if (targetCh == currentChapterIndex) {
                            currentPageIndex = targetPage
                            jumpTargetPage = targetPage to System.nanoTime()
                        } else {
                            currentChapterIndex = targetCh
                            currentPageIndex = targetPage
                        }
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomBarInset + 22.dp)
            )

            // 极简页码角标（隐藏控制栏时显示）
            if (!showControls && !isLoading && pages.isNotEmpty()) {
                val badgeShape = remember { luminaShape(10.dp) }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 12.dp, bottom = bottomBarInset + 10.dp)
                        .clip(badgeShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "${activeChapter?.title?.take(8).orEmpty()} · ${currentPageIndex + 1}/${pages.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.88f)
                    )
                }
            }

            // 顶部液态玻璃控制栏
            AnimatedVisibility(
                visible = showControls,
                enter = LuminaMotion.chromeBarEnter(fromTop = true, config = config),
                exit = LuminaMotion.chromeBarExit(toTop = true, config = config),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                GlassSurface(
                    tier = GlassTier.CHROME,
                    dockedEdge = GlassDockedEdge.TOP,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, top = topBarInset + 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = requestExitComic) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = palette.textPrimary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = bookEntity?.title ?: "漫画",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = activeChapter?.title ?: "第 ${currentChapterIndex + 1} 话",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isOnlineComic && bookEntity?.isInShelf == false) {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                        bookDao.setInShelf(bookId, true)
                                        bookEntity = bookEntity?.copy(isInShelf = true)
                                    }
                                    onShowMessage("已加入书架")
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .clip(remember { luminaCapsuleShape() })
                                    .background(palette.accent.copy(alpha = 0.14f))
                                    .height(30.dp)
                            ) {
                                Text("+ 书架", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                            }
                        }
                        if (isOnlineComic) {
                            IconButton(onClick = {
                                showSwitchSourceDialog = true
                                showControls = false
                                showNightDimBar = false
                            }) {
                                Icon(Icons.Outlined.SwapHoriz, "切换漫画源", tint = palette.textPrimary)
                            }
                        }
                        if (isOnlineComic && pages.isNotEmpty()) {
                            var showComicCacheMenu by remember { mutableStateOf(false) }
                            IconButton(
                                enabled = !isCachingChapter,
                                onClick = { showComicCacheMenu = true }
                            ) {
                                if (isCachingChapter) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = palette.accent)
                                } else {
                                    Icon(Icons.Outlined.Download, "离线缓存漫画", tint = palette.textPrimary)
                                }
                            }
                            val curComicBook = bookEntity
                            if (showComicCacheMenu && curComicBook != null) {
                                com.luminaread.app.ui.glass.LuminaAlertDialog(
                                    onDismissRequest = { showComicCacheMenu = false },
                                    title = { Text("离线缓存漫画《${curComicBook.title}》") },
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                text = "已缓存的话将在目录亮起绿点，并在书架「本地·离线」直接可见，断网秒看。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = palette.textSecondary
                                            )
                                            LuminaPrimaryButton(
                                                onClick = {
                                                    showComicCacheMenu = false
                                                    isCachingChapter = true
                                                    scope.launch {
                                                        val dir = File(context.filesDir, "books/$bookId")
                                                        val res = services.onlineBookService.cacheComicChapterImages(
                                                            bookDir = dir,
                                                            chapterIndex = currentChapterIndex,
                                                            pages = pages
                                                        )
                                                        isCachingChapter = false
                                                        res.onSuccess { count ->
                                                            withContext(Dispatchers.IO) {
                                                                if (!curComicBook.isInShelf) bookDao.setInShelf(bookId, true)
                                                                val cachedTotal = com.luminaread.app.core.source.GlobalDownloadManager.countCachedComicChapters(context, bookId)
                                                                bookDao.updateCachedChapterCount(bookId, cachedTotal)
                                                            }
                                                            onShowMessage("已缓存本话 $count / ${pages.size} 页")
                                                        }.onFailure { err ->
                                                            onShowMessage("缓存失败：${err.message}")
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            ) { Text("立即缓存当前话", style = MaterialTheme.typography.labelLarge) }
                                            com.luminaread.app.core.source.OfflineCacheScope.entries.forEach { sc ->
                                                val label = if (sc == com.luminaread.app.core.source.OfflineCacheScope.NEXT_50) "后 10 话" else sc.label
                                                LuminaPrimaryButton(
                                                    onClick = {
                                                        showComicCacheMenu = false
                                                        services.globalDownloadManager.startOfflineCacheForBook(
                                                            book = curComicBook,
                                                            cacheScope = sc,
                                                            onMessage = onShowMessage
                                                        )
                                                    },
                                                    modifier = Modifier.fillMaxWidth()
                                                ) { Text("后台批量缓存 · $label", style = MaterialTheme.typography.labelLarge) }
                                            }
                                        }
                                    },
                                    confirmButton = {},
                                    dismissButton = {
                                        TextButton(onClick = { showComicCacheMenu = false }) { Text("取消") }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 底部液态玻璃控制栏（夜间压暗条抽离至独立悬浮条，零底栏 AGSL FBO 重建）
            val dimBarShape = remember { luminaShape(16.dp) }
            AnimatedVisibility(
                visible = showControls,
                enter = LuminaMotion.chromeBarEnter(fromTop = false, config = config),
                exit = LuminaMotion.chromeBarExit(toTop = false, config = config),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    LuminaAnimatedExpand(visible = showNightDimBar) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                .clip(dimBarShape)
                                .background(palette.surface.copy(alpha = 0.92f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.14f), dimBarShape)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Nightlight, null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                            com.luminaread.app.ui.components.LuminaThinSlider(
                                value = nightDimAlpha,
                                onValueChange = { nightDimAlpha = it },
                                onValueChangeFinished = {
                                    onUpdateGlobalConfig { it.copy(comicNightDimAlpha = nightDimAlpha) }
                                },
                                valueRange = 0f..0.45f,
                                modifier = Modifier.weight(1f)
                            )
                            Text("${(nightDimAlpha * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                    }

                    GlassSurface(
                        tier = GlassTier.CHROME,
                        dockedEdge = GlassDockedEdge.BOTTOM,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = bottomBarInset + 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {

                        // 上一话 / 页码滑条 / 下一话
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            IconButton(
                                enabled = currentChapterIndex > 0,
                                onClick = {
                                    currentChapterIndex--
                                    currentPageIndex = 0
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Outlined.SkipPrevious, "上一话", tint = if (currentChapterIndex > 0) palette.textPrimary else palette.textSecondary.copy(alpha = 0.4f))
                            }
                            com.luminaread.app.ui.components.LuminaThinSlider(
                                value = currentPageIndex.toFloat().coerceIn(0f, (pages.size - 1).coerceAtLeast(1).toFloat()),
                                onValueChange = { currentPageIndex = it.roundToInt().coerceIn(0, (pages.size - 1).coerceAtLeast(0)) },
                                onValueChangeFinished = {
                                    jumpTargetPage = currentPageIndex to System.nanoTime()
                                },
                                valueRange = 0f..(pages.size - 1).coerceAtLeast(1).toFloat(),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${currentPageIndex + 1}/${pages.size.coerceAtLeast(1)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                            IconButton(
                                enabled = currentChapterIndex < chapters.lastIndex,
                                onClick = {
                                    currentChapterIndex++
                                    currentPageIndex = 0
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Outlined.SkipNext, "下一话", tint = if (currentChapterIndex < chapters.lastIndex) palette.textPrimary else palette.textSecondary.copy(alpha = 0.4f))
                            }
                        }

                        // 模式切换与快捷操作
                        GlassSegmentedControl(
                            options = ComicReadingMode.entries.map { it to it.label },
                            selected = readingMode,
                            height = 36.dp,
                            onSelect = { next ->
                                readingMode = next
                                onUpdateGlobalConfig { it.copy(comicReadingMode = next.name) }
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GlassPill(
                                selected = showChapterDrawer,
                                modifier = Modifier
                                    .weight(1f)
                                    .luminaPressable {
                                        showChapterDrawer = true
                                        showControls = false
                                        showNightDimBar = false
                                    }
                            ) {
                                val chapterPillColor = if (showChapterDrawer) LocalContentColor.current else palette.textPrimary
                                Row(
                                    modifier = Modifier.align(Alignment.Center).padding(vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, null, tint = chapterPillColor, modifier = Modifier.size(16.dp))
                                    Text("话数 (${chapters.size})", style = MaterialTheme.typography.labelMedium, color = chapterPillColor)
                                }
                            }
                            if (layout.isExpanded && readingMode != ComicReadingMode.WEBTOON) {
                                GlassPill(
                                    selected = doublePageEnabled,
                                    modifier = Modifier
                                        .weight(1f)
                                        .luminaPressable {
                                            val next = !doublePageEnabled
                                            doublePageEnabled = next
                                            onUpdateGlobalConfig { it.copy(comicDoublePageOnTablet = next) }
                                        }
                                ) {
                                    Text(
                                        text = if (doublePageEnabled) "双页对开：开" else "双页对开：关",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (doublePageEnabled) LocalContentColor.current else palette.textPrimary,
                                        modifier = Modifier.align(Alignment.Center).padding(vertical = 7.dp)
                                    )
                                }
                            }
                            GlassPill(
                                selected = showNightDimBar,
                                modifier = Modifier
                                    .weight(1f)
                                    .luminaPressable { showNightDimBar = !showNightDimBar }
                            ) {
                                val dimPillColor = if (showNightDimBar) LocalContentColor.current else palette.textPrimary
                                Row(
                                    modifier = Modifier.align(Alignment.Center).padding(vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Outlined.Nightlight, null, tint = dimPillColor, modifier = Modifier.size(15.dp))
                                    Text("压暗", style = MaterialTheme.typography.labelMedium, color = dimPillColor)
                                }
                            }
                        }
                    }
                    }
                }
            }

            // 话数目录抽屉（双层 AnimatedVisibility：遮罩独立淡入淡出 + 左侧玻璃抽屉弹簧滑入/缓动滑出）
            AnimatedVisibility(
                visible = showChapterDrawer,
                enter = LuminaMotion.scrimEnter(config),
                exit = LuminaMotion.scrimExit(config),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { showChapterDrawer = false }
                        )
                )
            }

            val drawerExitMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)
            AnimatedVisibility(
                visible = showChapterDrawer,
                enter = if (LuminaMotion.isMotionDisabled(config)) {
                    EnterTransition.None
                } else {
                    slideInHorizontally(LuminaMotion.intOffsetSpring(config)) { -it }
                },
                exit = if (LuminaMotion.isMotionDisabled(config)) {
                    ExitTransition.None
                } else {
                    slideOutHorizontally(tween(drawerExitMs.coerceAtLeast(1), easing = LuminaMotion.StandardEasing)) { -it }
                },
                modifier = Modifier.align(Alignment.CenterStart)
            ) {
                val safeStartInset = maxOf(
                    WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                    WindowInsets.displayCutout.asPaddingValues().calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
                )
                GlassSurface(
                    tier = GlassTier.SHEET,
                    dockedEdge = if (layout.isExpanded) null else GlassDockedEdge.START,
                    modifier = (if (layout.isExpanded) {
                        Modifier
                            .padding(
                                start = safeStartInset + 14.dp,
                                top = topBarInset + 12.dp,
                                bottom = bottomBarInset + 12.dp
                            )
                            .fillMaxHeight()
                            .width(360.dp)
                    } else {
                        Modifier
                            .fillMaxHeight()
                            .width(280.dp)
                    }).clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                top = if (layout.isExpanded) 6.dp else topBarInset,
                                bottom = if (layout.isExpanded) 8.dp else bottomBarInset
                            )
                    ) {
                        var reverseComicChapters by remember { mutableStateOf(false) }
                        val drawerListState = rememberLazyListState()
                        LaunchedEffect(showChapterDrawer, reverseComicChapters, chapters.size) {
                            if (showChapterDrawer && chapters.isNotEmpty()) {
                                val visualIdx = if (reverseComicChapters) {
                                    (chapters.lastIndex - currentChapterIndex).coerceIn(0, chapters.lastIndex)
                                } else {
                                    currentChapterIndex.coerceIn(0, chapters.lastIndex)
                                }
                                drawerListState.scrollToItem((visualIdx - 3).coerceAtLeast(0))
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "目录（共 ${chapters.size} 话）",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { reverseComicChapters = !reverseComicChapters },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (reverseComicChapters) "倒序" else "正序",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.accent
                                )
                            }
                            IconButton(onClick = { showChapterDrawer = false }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Outlined.Close, "关闭", tint = palette.textSecondary)
                            }
                        }
                        HorizontalDivider(color = palette.divider.copy(alpha = 0.5f))
                        val cachedComicIndices by produceState(
                            initialValue = emptySet<Int>(),
                            key1 = showChapterDrawer,
                            key2 = isCachingChapter
                        ) {
                            value = if (isOnlineComic && showChapterDrawer) {
                                withContext(Dispatchers.IO) {
                                    com.luminaread.app.core.source.GlobalDownloadManager.getCachedComicChapterIndices(context, bookId)
                                }
                            } else emptySet()
                        }
                        val orderedChapters = remember(chapters, reverseComicChapters) {
                            if (reverseComicChapters) chapters.mapIndexed { idx, c -> idx to c }.asReversed()
                            else chapters.mapIndexed { idx, c -> idx to c }
                        }
                        LazyColumn(
                            state = drawerListState,
                            contentPadding = PaddingValues(vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            itemsIndexed(
                                items = orderedChapters,
                                key = { _, (origIdx, ch) -> "${origIdx}_${ch.title}" },
                                contentType = { _, _ -> "comic_chapter_row" }
                            ) { _, (idx, ch) ->
                                val selected = idx == currentChapterIndex
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .luminaPressable(pressedScale = 0.99f) {
                                            currentChapterIndex = idx
                                            currentPageIndex = 0
                                            showChapterDrawer = false
                                            showControls = false
                                            showNightDimBar = false
                                        }
                                        .background(if (selected) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isOnlineComic) {
                                        val isCached = ch.index in cachedComicIndices
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(androidx.compose.foundation.shape.CircleShape)
                                                .background(if (isCached) Color(0xFF4CAF70) else palette.divider)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Text(
                                        text = ch.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (ch.entryPaths.isNotEmpty()) {
                                        Text(
                                            text = "${ch.entryPaths.size}P",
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

            if (showPreviewExitDialog) {
                com.luminaread.app.ui.glass.LuminaAlertDialog(
                    onDismissRequest = { showPreviewExitDialog = false },
                    title = { Text("加入书架吗？") },
                    text = { Text("当前《${bookEntity?.title.orEmpty()}》处于试读模式，尚未加入书架。") },
                    confirmButton = {
                        LuminaPrimaryButton(onClick = {
                            services.appIoScope.launch(NonCancellable) {
                                runCatching { bookDao.setInShelf(bookId, true) }
                            }
                            showPreviewExitDialog = false
                            onBack()
                        }) { Text("加入书架并退出") }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            showPreviewExitDialog = false
                            onBack()
                        }) { Text("不加入直接退出") }
                    }
                )
            }

            val curBook = bookEntity
            if (showSwitchSourceDialog && curBook != null) {
                com.luminaread.app.ui.source.SourceSwitchDialog(
                    title = curBook.title,
                    author = curBook.author,
                    currentSourceUrl = curBook.sourceUrl,
                    mediaType = 2,
                    allowReselectCurrent = errorMsg != null || manifest == null,
                    bookId = bookId,
                    onSelectSource = { candidate ->
                        showSwitchSourceDialog = false
                        scope.launch {
                            onShowMessage("正在切换漫画源「${candidate.sourceName}」…")
                            val curTitle = activeChapter?.title?.ifBlank { curBook.lastChapterTitle }.orEmpty()
                            val res = withContext(Dispatchers.IO) {
                                runCatching {
                                    val detail = services.onlineBookService.getBookDetail(candidate).getOrThrow()
                                    if (detail.chapters.isEmpty()) error("新漫画源目录为空")
                                    val targetIdx = com.luminaread.app.core.source.OnlineBookService.matchChapterIndex(
                                        curTitle, currentChapterIndex, detail.chapters
                                    )
                                    val resolvedCover = curBook.coverPath?.takeIf { it.isNotBlank() }
                                        ?: detail.item.coverUrl
                                        ?: candidate.coverUrl
                                    val newManifest = com.luminaread.app.core.comic.ComicManifest(
                                        bookId = bookId,
                                        title = curBook.title,
                                        author = curBook.author,
                                        coverPath = resolvedCover,
                                        sourceUrl = candidate.sourceUrl,
                                        chapters = detail.chapters.mapIndexed { idx, ch ->
                                            com.luminaread.app.core.comic.ComicLocalChapter(
                                                index = idx,
                                                title = ch.title,
                                                onlineChapterUrl = ch.url
                                            )
                                        }
                                    )
                                    File(context.filesDir, "books/$bookId/comic_cache").deleteRecursively()
                                    ComicArchiveParser.saveManifest(context, newManifest)
                                    val updatedEntity = curBook.copy(
                                        sourceUrl = candidate.sourceUrl,
                                        onlineBookUrl = candidate.bookUrl,
                                        coverPath = resolvedCover,
                                        chapterCount = detail.chapters.size,
                                        cachedChapterCount = 0,
                                        currentChapterIndex = targetIdx,
                                        lastChapterTitle = detail.chapters.getOrNull(targetIdx)?.title.orEmpty().ifBlank { curBook.lastChapterTitle },
                                        updatedAt = System.currentTimeMillis()
                                    )
                                    bookDao.upsert(updatedEntity)
                                    Triple(newManifest, updatedEntity, targetIdx)
                                }
                            }
                            res.onSuccess { (mf, ent, idx) ->
                                manifest = mf
                                bookEntity = ent
                                errorMsg = null
                                currentChapterIndex = idx
                                currentPageIndex = 0
                                reloadNonce++
                                syncEngine.scheduleDebouncedPush()
                                onShowMessage("已切换至「${candidate.sourceName}」，对齐至第 ${idx + 1} 话")
                            }.onFailure { err ->
                                onShowMessage("换源失败：${err.message}")
                            }
                        }
                    },
                    onDismiss = { showSwitchSourceDialog = false }
                )
            }
        }
    }
}

@Composable
private fun WebtoonScrollViewer(
    pages: List<ComicPageImage>,
    initialPageIndex: Int,
    jumpTarget: Pair<Int, Long>?,
    hasNextChapter: Boolean,
    onPageChanged: (Int) -> Unit,
    onDimensionsResolved: (index: Int, width: Int, height: Int) -> Unit,
    onToggleControls: () -> Unit,
    onNextChapter: () -> Unit,
    volumeKeyEvents: SharedFlow<VolumeKeyDirection>,
    interceptVolume: Boolean
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialPageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0)))

    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    val scaleAnim = remember { androidx.compose.animation.core.Animatable(1f) }
    val offsetXAnim = remember { androidx.compose.animation.core.Animatable(0f) }
    val config = com.luminaread.app.ui.glass.LocalLuminaConfig.current

    fun animateZoomTo(targetScale: Float, targetOffsetX: Float) {
        scope.launch {
            if (com.luminaread.app.ui.glass.LuminaMotion.isMotionDisabled(config)) {
                scale = targetScale
                offsetX = targetOffsetX
                scaleAnim.snapTo(targetScale)
                offsetXAnim.snapTo(targetOffsetX)
            } else {
                val spec = com.luminaread.app.ui.glass.LuminaMotion.detentSpring<Float>(config)
                scaleAnim.snapTo(scale)
                offsetXAnim.snapTo(offsetX)
                launch { scaleAnim.animateTo(targetScale, spec) { scale = value } }
                launch { offsetXAnim.animateTo(targetOffsetX, spec) { offsetX = value } }
            }
        }
    }

    LaunchedEffect(jumpTarget) {
        val target = jumpTarget?.first ?: return@LaunchedEffect
        if (pages.isNotEmpty()) {
            listState.scrollToItem(target.coerceIn(0, pages.lastIndex))
        }
    }

    val firstVisible by remember { derivedStateOf { listState.firstVisibleItemIndex } }
    LaunchedEffect(firstVisible) {
        if (pages.isNotEmpty()) onPageChanged(firstVisible.coerceIn(0, pages.lastIndex))
    }

    val interceptState = rememberUpdatedState(interceptVolume)
    LaunchedEffect(volumeKeyEvents) {
        volumeKeyEvents.collect { dir ->
            if (!interceptState.value) return@collect
            val target = when (dir) {
                VolumeKeyDirection.NEXT -> (listState.firstVisibleItemIndex + 1).coerceAtMost(pages.lastIndex)
                VolumeKeyDirection.PREV -> (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
            }
            scope.launch { listState.animateScrollToItem(target) }
        }
    }

    // 条漫静默近邻预加载：每滚到新页自动预取后续 3 页进 Coil 缓存，大幅减少高速滑屏黑块转圈
    LaunchedEffect(listState, pages) {
        if (pages.size <= 1) return@LaunchedEffect
        val loader = coil3.SingletonImageLoader.get(context)
        androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { firstIdx ->
                val endIdx = (firstIdx + 3).coerceAtMost(pages.lastIndex)
                for (i in (firstIdx + 1)..endIdx) {
                    loader.enqueue(buildComicImageRequest(context, pages[i], 0))
                }
            }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onToggleControls() },
                    onDoubleTap = { tapOffset ->
                        // v3.3.0 条漫流体弹簧双击缩放 + 焦点居中跟随
                        if (scale > 1.2f) {
                            animateZoomTo(1f, 0f)
                        } else {
                            val targetScale = 2.15f
                            val centerX = size.width * 0.5f
                            val desiredOffset = ((centerX - tapOffset.x) * (targetScale - 1f))
                                .coerceIn(-size.width * 0.55f, size.width * 0.55f)
                            animateZoomTo(targetScale, desiredOffset)
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var pinched = false
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size >= 2) {
                            pinched = true
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val nextScale = (scale * zoom).coerceIn(1f, 3.5f)
                            scale = nextScale
                            if (nextScale > 1.05f) {
                                val maxPanX = size.width * (nextScale - 1f) * 0.52f
                                offsetX = (offsetX + pan.x).coerceIn(-maxPanX, maxPanX)
                            } else {
                                offsetX = 0f
                            }
                            event.changes.forEach { it.consume() }
                        } else if (event.changes.size == 1 && scale > 1.05f) {
                            // 双击放大后允许单指横向拖拽查看画面两侧（竖滑仍放行给 LazyColumn 滚条漫）
                            val pan = event.calculatePan()
                            if (kotlin.math.abs(pan.x) > kotlin.math.abs(pan.y) * 1.15f && kotlin.math.abs(pan.x) > 1.5f) {
                                val maxPanX = size.width * (scale - 1f) * 0.52f
                                offsetX = (offsetX + pan.x).coerceIn(-maxPanX, maxPanX)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (pinched && scale < 1.06f) {
                        animateZoomTo(1f, 0f)
                    }
                }
            }
    ) {
        // 精准计算中心放大后的纵向补偿留白，确保放大 2.15x~3.5x 时首图顶边与末图底边 100% 完整可达、不裁切
        val zoomVerticalPadDp = computeWebtoonZoomVerticalPaddingDp(maxHeight.value, scale).dp
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = zoomVerticalPadDp),
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offsetX
                }
        ) {
            itemsIndexed(
                items = pages,
                key = { idx, p -> "${idx}_${p.uriOrUrl}" },
                contentType = { _, _ -> "comic_webtoon_page" }
            ) { _, page ->
                ComicPageImageView(
                    context = context,
                    page = page,
                    contentScale = ContentScale.FillWidth,
                    onDimensionsResolved = { w, h -> onDimensionsResolved(page.index, w, h) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (hasNextChapter) {
                item(key = "next_chapter_footer", contentType = "next_chapter_footer") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LuminaPrimaryButton(
                            onClick = onNextChapter
                        ) {
                            Text("继续阅读下一话", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComicPagedViewer(
    spreads: List<ComicSpread>,
    isRtl: Boolean,
    initialPageIndex: Int,
    jumpTarget: Pair<Int, Long>?,
    onPageChanged: (Int) -> Unit,
    onDimensionsResolved: (index: Int, width: Int, height: Int) -> Unit,
    onToggleControls: () -> Unit,
    onReachPrevChapter: () -> Unit,
    onReachNextChapter: () -> Unit,
    volumeKeyEvents: SharedFlow<VolumeKeyDirection>,
    interceptVolume: Boolean
) {
    val context = LocalContext.current
    val config = LocalLuminaConfig.current
    val scope = rememberCoroutineScope()
    val initSpreadIdx = remember(spreads, initialPageIndex) {
        spreads.indexOfFirst {
            it.primaryPage.index == initialPageIndex || it.secondaryPage?.index == initialPageIndex
        }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initSpreadIdx) { spreads.size.coerceAtLeast(1) }
    var anchoredPageIdx by remember { mutableIntStateOf(initialPageIndex) }

    // 平板双页动态识别宽图导致 spreads 重组时，精准锚定当前正在阅读的页号，防止画面凭空瞬移跳页
    LaunchedEffect(spreads) {
        if (spreads.isEmpty()) return@LaunchedEffect
        val alignedSpread = spreads.indexOfFirst {
            it.primaryPage.index == anchoredPageIdx || it.secondaryPage?.index == anchoredPageIdx
        }
        if (alignedSpread >= 0 && alignedSpread != pagerState.currentPage) {
            pagerState.scrollToPage(alignedSpread)
        }
    }

    LaunchedEffect(jumpTarget, spreads) {
        val targetPage = jumpTarget?.first ?: return@LaunchedEffect
        anchoredPageIdx = targetPage
        val targetSpread = spreads.indexOfFirst {
            it.primaryPage.index == targetPage || it.secondaryPage?.index == targetPage
        }
        if (targetSpread >= 0 && targetSpread != pagerState.currentPage) {
            pagerState.animateScrollToPage(targetSpread)
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        val sp = spreads.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        anchoredPageIdx = sp.primaryPage.index
        onPageChanged(sp.primaryPage.index)
    }

    val interceptState = rememberUpdatedState(interceptVolume)
    LaunchedEffect(volumeKeyEvents, isRtl) {
        volumeKeyEvents.collect { dir ->
            if (!interceptState.value || spreads.isEmpty()) return@collect
            when (dir) {
                VolumeKeyDirection.NEXT -> {
                    if (pagerState.currentPage < spreads.lastIndex) {
                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                    } else onReachNextChapter()
                }
                VolumeKeyDirection.PREV -> {
                    if (pagerState.currentPage > 0) {
                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                    } else onReachPrevChapter()
                }
            }
        }
    }

    HorizontalPager(
        state = pagerState,
        reverseLayout = isRtl,
        beyondViewportPageCount = 2,
        modifier = Modifier.fillMaxSize()
    ) { spreadIdx ->
        val spread = spreads.getOrNull(spreadIdx) ?: return@HorizontalPager
        // 120Hz 跟手拖拽热路径直写 FloatState（由 graphicsLayer 在 Draw 阶段直读，零每帧协程分配与争抢）；
        // 双击缩放与松手越界回弹走 Animatable + LuminaMotion.transformSpring。
        var zoomState by remember(spreadIdx) { mutableFloatStateOf(1f) }
        var offsetXState by remember(spreadIdx) { mutableFloatStateOf(0f) }
        var offsetYState by remember(spreadIdx) { mutableFloatStateOf(0f) }
        LaunchedEffect(pagerState.currentPage) {
            // 滑出当前页时自动归位缩放态，避免 beyondViewportPageCount 缓存残留放大态
            if (pagerState.currentPage != spreadIdx && zoomState > 1.01f) {
                zoomState = 1f
                offsetXState = 0f
                offsetYState = 0f
            }
        }
        val zoomAnim = remember(spreadIdx) { androidx.compose.animation.core.Animatable(1f) }
        val offsetXAnim = remember(spreadIdx) { androidx.compose.animation.core.Animatable(0f) }
        val offsetYAnim = remember(spreadIdx) { androidx.compose.animation.core.Animatable(0f) }
        var springJob by remember(spreadIdx) { mutableStateOf<kotlinx.coroutines.Job?>(null) }

        fun animateTransformTo(targetScale: Float, targetX: Float, targetY: Float) {
            springJob?.cancel()
            val spec = LuminaMotion.transformSpring(config, dampingFluid = 0.80f, stiffness = 460f)
            springJob = scope.launch {
                zoomAnim.snapTo(zoomState)
                offsetXAnim.snapTo(offsetXState)
                offsetYAnim.snapTo(offsetYState)
                launch { zoomAnim.animateTo(targetScale, spec) { zoomState = value } }
                launch { offsetXAnim.animateTo(targetX, spec) { offsetXState = value } }
                launch { offsetYAnim.animateTo(targetY, spec) { offsetYState = value } }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(spreadIdx, isRtl) {
                    detectTapGestures(
                        onDoubleTap = { tap ->
                            val targetScale = if (zoomState > 1.25f) 1f else 2.4f
                            val maxOffX = size.width * (targetScale - 1f) * 0.5f
                            val maxOffY = size.height * (targetScale - 1f) * 0.5f
                            val targetX = if (targetScale > 1f) {
                                ((size.width * 0.5f - tap.x) * (targetScale - 1f)).coerceIn(-maxOffX, maxOffX)
                            } else 0f
                            val targetY = if (targetScale > 1f) {
                                ((size.height * 0.5f - tap.y) * (targetScale - 1f)).coerceIn(-maxOffY, maxOffY)
                            } else 0f
                            animateTransformTo(targetScale, targetX, targetY)
                        },
                        onTap = { tap ->
                            // 放大浏览细节期间轻点只呼出/隐藏控制栏，绝不误翻走当前页
                            if (zoomState > 1.05f) {
                                onToggleControls()
                                return@detectTapGestures
                            }
                            val frac = tap.x / size.width.coerceAtLeast(1)
                            when {
                                frac < 0.30f -> {
                                    val goForward = isRtl
                                    if (goForward) {
                                        if (pagerState.currentPage < spreads.lastIndex) {
                                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                        } else onReachNextChapter()
                                    } else {
                                        if (pagerState.currentPage > 0) {
                                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                        } else onReachPrevChapter()
                                    }
                                }
                                frac > 0.70f -> {
                                    val goForward = !isRtl
                                    if (goForward) {
                                        if (pagerState.currentPage < spreads.lastIndex) {
                                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                        } else onReachNextChapter()
                                    } else {
                                        if (pagerState.currentPage > 0) {
                                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                        } else onReachPrevChapter()
                                    }
                                }
                                else -> onToggleControls()
                            }
                        }
                    )
                }
                .pointerInput(spreadIdx, isRtl, spreads.size) {
                    val edgePullThresholdPx = 88.dp.toPx()
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var handledTransform = false
                        var boundaryPullX = 0f
                        var boundaryTriggered = false
                        do {
                            val event = awaitPointerEvent()
                            val curScale = zoomState
                            if (event.changes.size >= 2 || curScale > 1.05f) {
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                val nextScale = (curScale * zoom).coerceIn(0.92f, 4f)
                                val clampedScale = nextScale.coerceAtLeast(1f)
                                val maxX = size.width * (clampedScale - 1f) * 0.5f
                                val maxY = size.height * (clampedScale - 1f) * 0.5f
                                val curX = offsetXState
                                val atHorizontalEdge = event.changes.size == 1 && nextScale > 1.05f &&
                                    kotlin.math.abs(pan.x) > kotlin.math.abs(pan.y) * 1.4f && (
                                    (curX >= maxX - 4f && pan.x > 4f) || (curX <= -maxX + 4f && pan.x < -4f)
                                )
                                // 放大态滑到画面边缘继续推时，放行给 HorizontalPager 平滑切页
                                if (!atHorizontalEdge && (nextScale > 1.05f || event.changes.size >= 2)) {
                                    if (!handledTransform) {
                                        springJob?.cancel()
                                        handledTransform = true
                                    }
                                    val nextX = if (nextScale > 1.05f) (curX + pan.x).coerceIn(-maxX, maxX) else 0f
                                    val nextY = if (nextScale > 1.05f) (offsetYState + pan.y).coerceIn(-maxY, maxY) else 0f
                                    zoomState = nextScale
                                    offsetXState = nextX
                                    offsetYState = nextY
                                    event.changes.forEach { it.consume() }
                                }
                            } else if (event.changes.size == 1 && !boundaryTriggered && !pagerState.isScrollInProgress) {
                                // 首末页横向过拉自动触发跨话衔接（兼容日漫 RTL 与常规 LTR 方向）
                                val pan = event.calculatePan()
                                if (kotlin.math.abs(pan.x) > kotlin.math.abs(pan.y) * 1.25f) {
                                    boundaryPullX += pan.x
                                    val atFirst = pagerState.currentPage == 0
                                    val atLast = pagerState.currentPage == spreads.lastIndex
                                    val pullingNext = if (isRtl) boundaryPullX > edgePullThresholdPx else boundaryPullX < -edgePullThresholdPx
                                    val pullingPrev = if (isRtl) boundaryPullX < -edgePullThresholdPx else boundaryPullX > edgePullThresholdPx
                                    if (atLast && pullingNext) {
                                        boundaryTriggered = true
                                        onReachNextChapter()
                                    } else if (atFirst && pullingPrev) {
                                        boundaryTriggered = true
                                        onReachPrevChapter()
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        if (handledTransform) {
                            val settledScale = if (zoomState < 1.04f) 1f else zoomState.coerceIn(1f, 4f)
                            val maxX = size.width * (settledScale - 1f) * 0.5f
                            val maxY = size.height * (settledScale - 1f) * 0.5f
                            val settledX = if (settledScale > 1f) offsetXState.coerceIn(-maxX, maxX) else 0f
                            val settledY = if (settledScale > 1f) offsetYState.coerceIn(-maxY, maxY) else 0f
                            if (settledScale != zoomState || settledX != offsetXState || settledY != offsetYState) {
                                animateTransformTo(settledScale, settledX, settledY)
                            }
                        }
                    }
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoomState
                        scaleY = zoomState
                        translationX = offsetXState
                        translationY = offsetYState
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (spread.isDouble && spread.secondaryPage != null) {
                    val leftPage = if (isRtl) spread.secondaryPage else spread.primaryPage
                    val rightPage = if (isRtl) spread.primaryPage else spread.secondaryPage
                    ComicPageImageView(
                        context = context,
                        page = leftPage,
                        contentScale = ContentScale.Fit,
                        onDimensionsResolved = { w, h -> onDimensionsResolved(leftPage.index, w, h) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    ComicPageImageView(
                        context = context,
                        page = rightPage,
                        contentScale = ContentScale.Fit,
                        onDimensionsResolved = { w, h -> onDimensionsResolved(rightPage.index, w, h) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                } else {
                    ComicPageImageView(
                        context = context,
                        page = spread.primaryPage,
                        contentScale = ContentScale.Fit,
                        onDimensionsResolved = { w, h -> onDimensionsResolved(spread.primaryPage.index, w, h) },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun ComicPageImageView(
    context: Context,
    page: ComicPageImage,
    contentScale: ContentScale,
    onDimensionsResolved: (width: Int, height: Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    var retryNonce by remember(page.uriOrUrl) { mutableIntStateOf(0) }
    val request = remember(page.uriOrUrl, page.headers, retryNonce) {
        buildComicImageRequest(context, page, retryNonce)
    }
    SubcomposeAsyncImage(
        model = request,
        contentDescription = "第 ${page.index + 1} 页",
        contentScale = contentScale,
        onSuccess = { state ->
            val img = state.result.image
            if (img.width > 0 && img.height > 0) {
                onDimensionsResolved(img.width, img.height)
            }
        },
        loading = {
            val aspectMod = if (page.width > 0 && page.height > 0) {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio((page.width.toFloat() / page.height.toFloat()).coerceIn(0.25f, 3f))
            } else {
                Modifier
                    .fillMaxWidth()
                    .height(260.dp)
            }
            Box(
                modifier = aspectMod.background(Color(0xFF15161A)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(22.dp)
                )
            }
        },
        error = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .background(Color(0xFF18191E))
                    .luminaPressable(pressedScale = 0.985f) { retryNonce++ },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.Refresh, null, tint = Color.White.copy(alpha = 0.65f), modifier = Modifier.size(20.dp))
                    Text(
                        text = "第 ${page.index + 1} 页加载失败 · 点击重试",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                }
            }
        },
        modifier = modifier
    )
}

private fun buildComicImageRequest(
    context: Context,
    page: ComicPageImage,
    retryNonce: Int = 0
): ImageRequest {
    val model: Any = when {
        page.uriOrUrl.startsWith("http://") || page.uriOrUrl.startsWith("https://") -> page.uriOrUrl
        page.uriOrUrl.startsWith("content://") || page.uriOrUrl.startsWith("file://") -> Uri.parse(page.uriOrUrl)
        else -> File(page.uriOrUrl)
    }
    val builder = ImageRequest.Builder(context)
        .data(model)
        .size(Size(1600, 4096)) // 限制超长条漫解码上限，防止 GPU 硬件位图溢出黑块/闪退
        .allowHardware(false)
        .crossfade(120)
    if (retryNonce > 0) {
        builder.memoryCacheKey("${page.uriOrUrl}#retry$retryNonce")
        builder.diskCacheKey("${page.uriOrUrl}#retry$retryNonce")
    }
    if (page.headers.isNotEmpty()) {
        val nh = NetworkHeaders.Builder().apply {
            page.headers.forEach { (k, v) -> set(k, v) }
        }.build()
        builder.httpHeaders(nh)
    }
    return builder.build()
}

/**
 * 纯函数：计算条漫（Webtoon）中心放大时 LazyColumn 上下所需的精准补偿留白（dp），
 * 保证中心缩放 scale 倍后首图顶端与末图底端恰好落于视口 0..viewportHeight 内，100% 可滑达不裁切。
 */
internal fun computeWebtoonZoomVerticalPaddingDp(viewportHeightDp: Float, scale: Float): Float {
    if (viewportHeightDp <= 0f || scale <= 1.01f) return 0f
    return (viewportHeightDp * ((scale - 1f) / (2f * scale))).coerceAtLeast(0f)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
