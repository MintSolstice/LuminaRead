package com.luminaread.app.ui.reader

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.BatteryManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.LibraryAdd
import com.luminaread.app.ui.components.LuminaThinSlider
import com.luminaread.app.ui.glass.PageSnapshotBackdrop
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.ui.text.TextLayoutResult
import coil3.compose.AsyncImage
import com.luminaread.app.core.reader.PageLayoutEngine
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.core.content.FileProvider
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.luminaread.app.core.ai.AiProfileCodec
import com.luminaread.app.core.model.TocItem
import com.luminaread.app.core.reader.NotesMarkdownExporter
import com.luminaread.app.core.reader.QuoteCardGenerator
import com.luminaread.app.ui.settings.AiProfileEditorDialog
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaDropdownItem
import com.luminaread.app.ui.glass.LuminaDropdownMenu
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.LocalLuminaBackdrop
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asComposeColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.core.model.BlockAlign
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.ChapterContent
import com.luminaread.app.core.model.SpanType
import com.luminaread.app.core.model.TextSelectionRange
import com.luminaread.app.core.reader.PageCanvasRenderer
import com.luminaread.app.core.reader.PageHighlightOverlay
import com.luminaread.app.core.reader.PageTurnCanvas
import com.luminaread.app.core.reader.PaperTextureHelper
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.ReadingMode
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaHazeState
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.ReaderViewModel
import com.luminaread.app.viewmodel.ReaderViewport
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 音量键事件方向：+1 下一页（音量减），-1 上一页（音量加）。
 */
enum class VolumeKeyDirection {
    PREV,
    NEXT
}

private data class JumpBackAnchor(
    val chapterIndex: Int,
    val charOffset: Int,
    val chapterTitle: String
)

private fun copyPlainText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(
    bookId: String,
    viewModel: ReaderViewModel,
    volumeKeyEvents: SharedFlow<VolumeKeyDirection>,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    onVolumeTurnEnabledChanged: (Boolean) -> Unit,
    onOverlayVisibilityChanged: (Boolean) -> Unit = {},
    onSwitchBook: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current
    val density = LocalDensity.current

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val config = state.effectiveConfig

    var showControls by remember { mutableStateOf(false) }
    var showSettingsPanel by remember { mutableStateOf(false) }
    var showDrawer by remember { mutableStateOf(false) }
    var showPreviewExitDialog by remember { mutableStateOf(false) }
    var showDownloadScopeDialog by remember { mutableStateOf(false) }
    var drawerInitialTab by remember { mutableIntStateOf(0) } // 0=目录, 1=书签, 2=批注, 3=搜索
    var showNoteDialog by remember { mutableStateOf(false) }
    var showBrightnessBar by remember { mutableStateOf(false) }
    var showTtsSheet by remember { mutableStateOf(false) }
    var ttsPickSentenceMode by remember(bookId) { mutableStateOf(false) }
    var aiPanelMode by remember(bookId) { mutableStateOf(AiPanelMode.CLOSED) }
    var aiLastOpenMode by remember(bookId) { mutableStateOf(AiPanelMode.DOCKED_SPLIT) }
    var aiWideTabletPane by remember(bookId) { mutableStateOf(false) }
    var aiTabletDragging by remember(bookId) { mutableStateOf(false) }
    var aiHasUnreadWhileMinimized by remember(bookId) { mutableStateOf(false) }
    var showQuickAiConfigDialog by remember { mutableStateOf(false) }
    var showSwitchSourceDialog by remember(bookId) { mutableStateOf(false) }
    var showAmbientDialog by remember { mutableStateOf(false) }
    var quoteCardText by remember { mutableStateOf<String?>(null) }

    val phoneAiDetent = remember(config.aiPhoneDetent) {
        PhoneAiDetent.parse(config.aiPhoneDetent)
    }

    LaunchedEffect(state.aiMessages.size) {
        if (aiPanelMode == AiPanelMode.MINIMIZED && state.aiMessages.lastOrNull()?.role == "assistant") {
            aiHasUnreadWhileMinimized = true
        }
    }

    // 懒加载三轨听书引擎状态、沉浸声景引擎、AI 客户端与云同步引擎
    val ttsManager = remember(context) { AppServices.get(context).ttsManager }
    val ambientEngine = remember(context) { AppServices.get(context).ambientSoundEngine }
    val aiClient = remember(context) { AppServices.get(context).aiClient }
    val syncEngine = remember(context) { AppServices.get(context).syncEngine }
    val ttsState by ttsManager.state.collectAsStateWithLifecycle()
    val ambientState by ambientEngine.state.collectAsStateWithLifecycle()
    val syncState by syncEngine.state.collectAsStateWithLifecycle()

    // 恢复上次混音配比（绝不自动播放出声），并联动听书自动压低垫底
    LaunchedEffect(Unit) {
        ambientEngine.restoreSavedMix(config.ambientSoundVolumesJson)
    }
    LaunchedEffect(ttsState.isPlaying, config.ambientDuckWithTts) {
        ambientEngine.setTtsDucking(ttsState.isPlaying && config.ambientDuckWithTts)
    }
    DisposableEffect(Unit) {
        onDispose {
            ambientEngine.stop()
        }
    }

    LaunchedEffect(showTtsSheet, config.ttsEngineType, config.ttsEdgeHighQuality) {
        if (showTtsSheet) {
            ttsManager.prewarmIfNeeded(config)
        }
    }

    // 双指捏合实时字号气泡
    var pinchHudFontSizeSp by remember { mutableStateOf<Float?>(null) }

    // 自动阅读（Auto-Read）状态（切书自动复位，与 TTS 听书互斥）
    var isAutoReading by remember(bookId) { mutableStateOf(false) }
    var autoReadProgress by remember(bookId) { mutableFloatStateOf(0f) }
    var isDraggingSelection by remember(bookId) { mutableStateOf(false) }
    val layoutEngine = remember(context) { AppServices.get(context).pageLayoutEngine }
    LaunchedEffect(ttsState.isPlaying) {
        if (ttsState.isPlaying && isAutoReading) {
            isAutoReading = false
            autoReadProgress = 0f
        }
    }

    // 进度预览气泡与「返回原位」撤销状态
    var isScrubbingProgress by remember { mutableStateOf(false) }
    var scrubbingProgress by remember { mutableFloatStateOf(0f) }
    var jumpBackTarget by remember(bookId) { mutableStateOf<JumpBackAnchor?>(null) }

    val uiScope = rememberCoroutineScope()
    val buildNotesMarkdown: () -> String = {
        NotesMarkdownExporter.exportBookNotesToMarkdown(
            bookTitle = state.bookEntity?.title.orEmpty(),
            author = state.bookEntity?.author.orEmpty(),
            highlights = state.highlights,
            bookmarks = state.bookmarks
        )
    }
    val exportNotesLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) {
            uiScope.launch {
                val md = withContext(Dispatchers.Default) { buildNotesMarkdown() }
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(md.toByteArray(Charsets.UTF_8))
                        } ?: error("无法打开输出文件")
                    }
                }
                res.onSuccess { onShowMessage("已导出 Markdown 读书笔记") }
                    .onFailure { onShowMessage("导出失败：${it.message}") }
            }
        }
    }

    val pageRenderer = remember(bookId) {
        PageCanvasRenderer(
            bookId = bookId,
            imageFileResolver = { href -> viewModel.resolveImageFile(href) }
        )
    }
    DisposableEffect(bookId) {
        onDispose { pageRenderer.clearImageCache() }
    }

    // 电量监听
    val batteryPercent = rememberBatteryPercent(context)

    // 打开书籍
    LaunchedEffect(bookId) {
        viewModel.openBook(bookId)
    }

    // 通知 MainActivity 当前是否启用音量键翻页拦截（听书期间/打开听书面板时自动归还系统调音量）
    val shouldInterceptVolume = config.volumeKeyTurnPage &&
        !ttsState.isPlaying && !ttsState.isSynthesizing && !showTtsSheet
    LaunchedEffect(shouldInterceptVolume) {
        onVolumeTurnEnabledChanged(shouldInterceptVolume)
    }
    DisposableEffect(Unit) {
        onDispose { onVolumeTurnEnabledChanged(false) }
    }

    // 监听音量键翻页事件
    val currentInterceptState = rememberUpdatedState(shouldInterceptVolume)
    LaunchedEffect(volumeKeyEvents) {
        volumeKeyEvents.collect { dir ->
            if (!currentInterceptState.value) return@collect
            when (dir) {
                VolumeKeyDirection.NEXT -> viewModel.goToNextPage(isTtsPlaying = ttsState.isPlaying)
                VolumeKeyDirection.PREV -> viewModel.goToPrevPage()
            }
        }
    }

    // 加载自定义背景图给离屏 Canvas 渲染器
    LaunchedEffect(config.customBackgroundUri) {
        val uriStr = config.customBackgroundUri
        if (uriStr.isNullOrBlank()) {
            pageRenderer.setCustomBackgroundBitmap(null, null)
        } else {
            val bmp = withContext(Dispatchers.IO) {
                decodeSampledBackground(context, uriStr)
            }
            pageRenderer.setCustomBackgroundBitmap(uriStr, bmp)
        }
    }

    // 绑定活跃阅读计时器与进度刷盘
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onForegroundChanged(true)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    viewModel.onForegroundChanged(false)
                    syncEngine.scheduleDebouncedPush()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.onForegroundChanged(true)
        onDispose {
            viewModel.onForegroundChanged(false)
            syncEngine.scheduleDebouncedPush()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 监听 TTS 朗读句位置变化，自动翻页跟随当前句
    LaunchedEffect(ttsState.bookId, ttsState.chapterIndex, ttsState.sentenceStartOffset, ttsState.isPlaying) {
        if (!ttsState.isPlaying || ttsState.bookId != bookId) return@LaunchedEffect
        if (ttsState.chapterIndex == state.currentChapterIndex) {
            viewModel.jumpToPageForCharOffset(ttsState.sentenceStartOffset)
        }
    }

    // 递归构建下一章连续听书回调，修复此前仅能自动连播一章的问题
    fun buildNextChapterCallback(curChapterIndex: Int): () -> Unit = {
        val last = (viewModel.uiState.value.parsedBook?.spine?.size ?: 1) - 1
        if (curChapterIndex < last) {
            val nextIdx = curChapterIndex + 1
            viewModel.loadChapter(nextIdx, 0)
            uiScope.launch {
                // 等待目标章节加载完成（最多 ~2.4s）
                var waited = 0
                while (waited < 24 && viewModel.uiState.value.currentChapterContent?.chapterIndex != nextIdx) {
                    delay(100L)
                    waited++
                }
                val nextCh = viewModel.uiState.value.currentChapterContent
                if (nextCh != null && nextCh.chapterIndex == nextIdx) {
                    val curState = viewModel.uiState.value
                    ttsManager.startReading(
                        bookId = bookId,
                        bookTitle = curState.bookEntity?.title.orEmpty(),
                        chapterIndex = nextCh.chapterIndex,
                        chapterTitle = nextCh.title,
                        plainText = nextCh.plainText,
                        startCharOffset = 0,
                        config = curState.effectiveConfig,
                        onRequestNextChapter = buildNextChapterCallback(nextIdx)
                    )
                }
            }
        }
    }

    val startTtsFrom: (Int, Int?) -> Unit = { charOffset, sentenceIndex ->
        val ch = state.currentChapterContent
        if (ch != null) {
            ttsManager.startReading(
                bookId = bookId,
                bookTitle = state.bookEntity?.title.orEmpty(),
                chapterIndex = ch.chapterIndex,
                chapterTitle = ch.title,
                plainText = ch.plainText,
                startCharOffset = charOffset,
                config = config,
                onRequestNextChapter = buildNextChapterCallback(ch.chapterIndex),
                startSentenceIndex = sentenceIndex
            )
        }
    }
    val startTtsPlayback: () -> Unit = {
        startTtsFrom(state.currentCharOffset, null)
    }

    // 屏幕常亮 + 独立亮度控制 + 同步浮层显隐状态给 MainActivity 统一管理系统栏策略
    val activity = remember(context) { context.findActivity() }
    val overlayVisible = showControls || showSettingsPanel || showDrawer || showTtsSheet || showAmbientDialog || aiPanelMode == AiPanelMode.EXPANDED_CHAT
    LaunchedEffect(overlayVisible, config.statusBarMode, config.extendIntoCutout, palette.isDark) {
        onOverlayVisibilityChanged(overlayVisible)
    }
    LaunchedEffect(config.keepScreenOn, config.brightnessOverride) {
        val window = activity?.window ?: return@LaunchedEffect
        if (config.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        val lp = window.attributes
        lp.screenBrightness = config.brightnessOverride?.coerceIn(0.02f, 1.0f)
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
    }
    DisposableEffect(activity) {
        onDispose {
            onOverlayVisibilityChanged(false)
            val window = activity?.window ?: return@onDispose
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val lp = window.attributes
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp
        }
    }

    // 自动阅读定时器：按 autoReadSpeedWpm 与当页字符数平滑推进进度并自动翻页
    LaunchedEffect(
        isAutoReading,
        config.autoReadSpeedWpm,
        state.currentChapterIndex,
        state.currentPageIndex,
        config.readingMode
    ) {
        if (!isAutoReading || config.readingMode != ReadingMode.PAGINATED) {
            autoReadProgress = 0f
            return@LaunchedEffect
        }
        val currPage = state.pages.getOrNull(state.currentPageIndex)
        val charCount = if (currPage != null) {
            (currPage.endCharOffset - currPage.startCharOffset).coerceAtLeast(80)
        } else {
            240
        }
        val wpm = config.autoReadSpeedWpm.coerceIn(150, 1200)
        val durationMs = ((charCount.toFloat() / wpm) * 60_000f).coerceIn(1800f, 60_000f)
        val stepMs = 50L
        var elapsed = 0f
        autoReadProgress = 0f
        while (isAutoReading && elapsed < durationMs) {
            delay(stepMs)
            elapsed += stepMs
            autoReadProgress = (elapsed / durationMs).coerceIn(0f, 1f)
        }
        if (isAutoReading) {
            autoReadProgress = 0f
            viewModel.goToNextPage(isTtsPlaying = ttsState.isPlaying)
        }
    }

    val readerHaptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
            if (com.luminaread.app.ui.components.LuminaToastState.isBoundaryMessage(msg)) {
                readerHaptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            }
            onShowMessage(msg)
            viewModel.consumeToast()
        }
    }

    val requestExitReader: () -> Unit = {
        val cur = state.bookEntity
        if (cur != null && !cur.isInShelf && cur.originType == com.luminaread.app.core.model.BookOriginType.ONLINE.name) {
            showPreviewExitDialog = true
        } else {
            onBack()
        }
    }

    BackHandler {
        when {
            showPreviewExitDialog -> showPreviewExitDialog = false
            showDownloadScopeDialog -> showDownloadScopeDialog = false
            showAmbientDialog -> showAmbientDialog = false
            quoteCardText != null -> quoteCardText = null
            aiPanelMode == AiPanelMode.EXPANDED_CHAT -> aiPanelMode = AiPanelMode.DOCKED_SPLIT
            aiPanelMode == AiPanelMode.DOCKED_SPLIT -> {
                aiLastOpenMode = AiPanelMode.DOCKED_SPLIT
                aiPanelMode = AiPanelMode.MINIMIZED
            }
            showTtsSheet -> showTtsSheet = false
            ttsPickSentenceMode -> ttsPickSentenceMode = false
            state.showDictPopup || state.selectionRange != null -> viewModel.clearSelection()
            showSettingsPanel -> showSettingsPanel = false
            showDrawer -> showDrawer = false
            showControls -> showControls = false
            else -> requestExitReader()
        }
    }

    val currentPageHighlights = remember(state.highlights, state.currentChapterIndex) {
        state.highlights
            .filter { it.chapterIndex == state.currentChapterIndex }
            .map { hl ->
                PageHighlightOverlay(
                    startOffset = hl.startOffset,
                    endOffset = hl.endOffset,
                    colorInt = (ReaderThemes.parseHexColor(hl.colorHex) ?: Color(0xFFF5D76E)).copy(alpha = 0.42f).toArgb(),
                    style = hl.style
                )
            }
    }

    val isCurrentBookmarked = remember(state.bookmarks, state.currentChapterIndex, state.currentCharOffset) {
        state.bookmarks.any {
            it.chapterIndex == state.currentChapterIndex &&
                abs(it.charOffset - state.currentCharOffset) < 60
        }
    }

    // 零抖动真·AGSL 液态玻璃架构：
    // - 翻页模式（PAGINATED）：通过 PageSnapshotBackdrop 直接复用 PageTurnCanvas 当前页 Bitmap 精确对齐屏幕坐标，
    //   底层正文画布永远无需挂载/卸载 Modifier.layerBackdrop，彻底根治拉起/收起菜单时的 1px 亚像素抖动与 FBO 切换闪烁，
    //   同时 100% 保留真·AGSL 实时高斯模糊与镜面高光的液态玻璃质感！
    // - 滚动模式（SCROLLED）：无单页 Bitmap，稳定常驻 layerBackdrop（不动态拆装），同样零热切换抖动。
    val hasVisibleGlassOverlay = showControls ||
        showSettingsPanel ||
        showDrawer ||
        showTtsSheet ||
        showAmbientDialog ||
        showBrightnessBar ||
        state.selectionRange != null ||
        state.showDictPopup ||
        aiPanelMode != AiPanelMode.CLOSED ||
        ttsState.isPlaying ||
        ttsState.isSynthesizing ||
        pinchHudFontSizeSp != null
    var keepReaderBackdropAlive by remember { mutableStateOf(hasVisibleGlassOverlay) }
    LaunchedEffect(hasVisibleGlassOverlay) {
        if (hasVisibleGlassOverlay) {
            keepReaderBackdropAlive = true
        } else {
            delay(280L)
            keepReaderBackdropAlive = false
        }
    }
    val effectiveGlassOverlayActive = hasVisibleGlassOverlay || keepReaderBackdropAlive
    val isScrolledMode = config.readingMode == ReadingMode.SCROLLED
    val agslCapable = !config.eInkFastMode &&
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
        config.glassMode == com.luminaread.app.data.prefs.GlassMode.LIQUID_BLUR
    val enableScrolledAgslBackdrop = isScrolledMode && agslCapable
    val enableHazeReaderFallback = effectiveGlassOverlayActive &&
        !config.eInkFastMode &&
        !agslCapable &&
        config.glassMode == com.luminaread.app.data.prefs.GlassMode.LIQUID_BLUR

    var currentPageBmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var currentPageBmpVersion by remember { mutableIntStateOf(0) }
    var readerViewportOrigin by remember { mutableStateOf(Offset.Zero) }
    val latestPaletteBg by rememberUpdatedState(palette.background)
    val effectiveWarmthAlpha = if (config.eyeCareWarmth > 0.01f && (!config.eyeCareNightOnly || palette.isDark)) {
        config.eyeCareWarmth.coerceIn(0f, 0.60f) * 0.28f
    } else 0f
    val latestWarmthColor by rememberUpdatedState(
        if (effectiveWarmthAlpha > 0.001f) Color(0xFFFFB74D).copy(alpha = effectiveWarmthAlpha) else Color.Transparent
    )

    val readerHazeState = rememberHazeState()
    val scrolledLayerBackdrop = rememberLayerBackdrop()
    val pageSnapshotBackdrop = remember {
        PageSnapshotBackdrop(
            bitmapProvider = { currentPageBmp },
            versionProvider = { currentPageBmpVersion },
            originProvider = { readerViewportOrigin },
            fallbackColorProvider = { latestPaletteBg },
            warmthOverlayProvider = { latestWarmthColor }
        )
    }
    val activeReaderBackdrop = when {
        !agslCapable -> null
        isScrolledMode -> scrolledLayerBackdrop
        else -> pageSnapshotBackdrop
    }
    CompositionLocalProvider(
        LocalLuminaBackdrop provides activeReaderBackdrop,
        LocalLuminaHazeState provides if (enableHazeReaderFallback) readerHazeState else null,
        com.luminaread.app.ui.glass.LocalGlassPureFrostMode provides true
    ) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        val isWideAiHost = !layout.isCompact && maxWidth >= 600.dp
        val isAiPanelVisible = aiPanelMode == AiPanelMode.DOCKED_SPLIT || aiPanelMode == AiPanelMode.EXPANDED_CHAT
        val preferredTabletWidthDp = config.aiTabletWidthDp.coerceIn(310f, (maxWidth.value * 0.56f).coerceAtLeast(380f)).dp
        val tabletAiWidthDp = if (isWideAiHost && isAiPanelVisible) {
            preferredTabletWidthDp
        } else {
            0.dp
        }
        // 手机端：分屏与沉浸互切及拖拽预览期间，锁定底层阅读视口高度避免整本重排卡顿
        val phoneDockedFraction = if (phoneAiDetent == PhoneAiDetent.EXPANDED) {
            PhoneAiDetent.HALF.fraction
        } else {
            phoneAiDetent.fraction
        }
        val phoneDockedAiHeightDp = if (!isWideAiHost) {
            (maxHeight * phoneDockedFraction).coerceAtLeast(240.dp)
        } else {
            0.dp
        }
        val phoneActiveSplitHeightDp = if (!isWideAiHost && isAiPanelVisible) {
            phoneDockedAiHeightDp
        } else {
            0.dp
        }
        val readerWidthDp = (maxWidth - tabletAiWidthDp).coerceAtLeast(220.dp)
        val readerHeightDp = (maxHeight - phoneActiveSplitHeightDp).coerceAtLeast(220.dp)
        val widthPx = with(density) { readerWidthDp.toPx().roundToInt() }
        val heightPx = with(density) { readerHeightDp.toPx().roundToInt() }
        val fullWidthPx = with(density) { maxWidth.toPx() }
        val fullHeightPx = with(density) { maxHeight.toPx() }
        val effectiveMarginH = if (readerWidthDp < 520.dp) {
            minOf(layout.effectiveHorizontalMarginDp(config), 22f)
        } else {
            layout.effectiveHorizontalMarginDp(config)
        }
        val useDoubleColumn = readerWidthDp >= 580.dp && layout.shouldUseDoubleColumn(config)

        LaunchedEffect(widthPx, heightPx, effectiveMarginH, useDoubleColumn, aiTabletDragging) {
            if (aiTabletDragging) return@LaunchedEffect
            viewModel.onViewportChanged(
                ReaderViewport(
                    widthPx = widthPx,
                    heightPx = heightPx,
                    density = density.density,
                    scaledDensity = density.fontScale * density.density,
                    effectiveMarginHorizontalDp = effectiveMarginH,
                    useDoubleColumn = useDoubleColumn
                )
            )
        }

        // 阅读正文主画布：翻页模式全程 0 layerBackdrop 侵入（120Hz 原生直出、绝对零抖动）；仅滚动模式常驻 layerBackdrop
        val readerCaptureModifier = when {
            enableScrolledAgslBackdrop -> Modifier.layerBackdrop(scrolledLayerBackdrop)
            enableHazeReaderFallback -> Modifier.hazeSource(state = readerHazeState)
            else -> Modifier
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(readerCaptureModifier)
        ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .width(readerWidthDp)
                .height(readerHeightDp)
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) {
                        val p = coords.positionInWindow()
                        if (p != readerViewportOrigin) readerViewportOrigin = p
                    }
                }
        ) {
        when {
            state.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = palette.accent, strokeWidth = 2.5.dp)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("正在排印书页...", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            state.errorMessage != null -> {
                Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.errorMessage!!, color = palette.textPrimary, textAlign = TextAlign.Center)
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = onBack) { Text("返回书架") }
                    }
                }
            }

            config.readingMode == ReadingMode.SCROLLED -> {
                val activeTtsRange = if (
                    ttsState.isPlaying &&
                    ttsState.bookId == bookId &&
                    ttsState.chapterIndex == state.currentChapterIndex &&
                    ttsState.sentenceEndOffset > ttsState.sentenceStartOffset
                ) {
                    ttsState.sentenceStartOffset until ttsState.sentenceEndOffset
                } else null
                val tapTextForTtsActive = ttsPickSentenceMode || (
                    ttsState.bookId == bookId &&
                        (ttsState.isPlaying || ttsState.isSynthesizing) &&
                        config.ttsTapToJumpEnabled
                    )
                ScrolledReaderContent(
                    chapters = state.loadedScrollChapters.ifEmpty { listOfNotNull(state.currentChapterContent) },
                    currentChapterIndex = state.currentChapterIndex,
                    currentCharOffset = state.currentCharOffset,
                    config = config,
                    customFonts = state.prefsState.customFonts,
                    highlights = state.highlights,
                    selection = state.selectionRange,
                    ttsHighlightRange = activeTtsRange,
                    ttsTapToJumpEnabled = tapTextForTtsActive,
                    isAutoReading = isAutoReading,
                    onTapCharOffsetForTts = { charOffset ->
                        startTtsFrom(charOffset, null)
                        ttsPickSentenceMode = false
                    },
                    marginHorizontalDp = effectiveMarginH,
                    onResolveImage = viewModel::resolveImageFile,
                    onCenterTap = {
                        viewModel.onUserInteraction()
                        if (state.selectionRange != null) viewModel.clearSelection()
                        else showControls = !showControls
                    },
                    onLongPressText = { range, x, y ->
                        viewModel.selectTextManually(range, x, y)
                    },
                    onReachEnd = { viewModel.appendNextScrollChapter() },
                    onScrollChapterChanged = { chIdx, offset ->
                        viewModel.onScrollPositionChanged(chIdx, offset, isTtsPlaying = ttsState.isPlaying)
                    }
                )
            }

            else -> {
                val curr = state.pages.getOrNull(state.currentPageIndex)
                val atomicSpec = state.activeLayoutSpec
                val specMatchesViewport = atomicSpec != null &&
                    abs(atomicSpec.widthPx - widthPx) <= 2 &&
                    abs(atomicSpec.heightPx - heightPx) <= 2
                // 始终保持 PageTurnCanvas 挂载不卸载：分屏开合/调宽/收起气泡期间保留旧帧不闪白、不拉伸
                if (curr != null && atomicSpec != null) {
                    val prev = if (state.currentPageIndex > 0) {
                        state.pages.getOrNull(state.currentPageIndex - 1)
                    } else {
                        state.prevChapterLastPage
                    }
                    val next = if (state.currentPageIndex < state.pages.lastIndex) {
                        state.pages.getOrNull(state.currentPageIndex + 1)
                    } else {
                        state.nextChapterFirstPage
                    }
                    val activeTtsRange = if (
                        ttsState.isPlaying &&
                        ttsState.bookId == bookId &&
                        ttsState.chapterIndex == state.currentChapterIndex &&
                        ttsState.sentenceEndOffset > ttsState.sentenceStartOffset
                    ) {
                        ttsState.sentenceStartOffset until ttsState.sentenceEndOffset
                    } else null

                    val tapTextForTtsActive = ttsPickSentenceMode || (
                        ttsState.bookId == bookId &&
                            (ttsState.isPlaying || ttsState.isSynthesizing) &&
                            config.ttsTapToJumpEnabled
                        )

                    PageTurnCanvas(
                        currentPage = curr,
                        prevPage = prev,
                        nextPage = next,
                        spec = atomicSpec,
                        renderer = pageRenderer,
                        effect = config.pageTurnEffect,
                        bookId = bookId,
                        tapZoneScheme = config.tapZoneScheme,
                        bookTitle = state.bookEntity?.title.orEmpty(),
                        batteryPercent = batteryPercent,
                        totalPagesInChapter = state.pages.size.coerceAtLeast(1),
                        highlights = currentPageHighlights,
                        selection = state.selectionRange,
                        focusGuideEnabled = config.focusGuideEnabled,
                        autoReadProgress = if (isAutoReading && config.autoReadMode != com.luminaread.app.data.prefs.AutoReadMode.TIMED_FLIP) {
                            autoReadProgress
                        } else null,
                        ttsHighlightRange = activeTtsRange,
                        onPinchFontScale = { scale ->
                            val newSize = (config.fontSizeSp * scale).coerceIn(12f, 32f)
                            pinchHudFontSizeSp = newSize
                            viewModel.updateConfig(
                                { it.copy(fontSizeSp = newSize) },
                                { it.copy(fontSizeSp = newSize) }
                            )
                        },
                        onNextPage = {
                            if (isAutoReading) autoReadProgress = 0f
                            viewModel.goToNextPage(isTtsPlaying = ttsState.isPlaying)
                        },
                        onPrevPage = {
                            if (isAutoReading) autoReadProgress = 0f
                            viewModel.goToPrevPage()
                        },
                        onCenterTap = {
                            viewModel.onUserInteraction()
                            if (state.selectionRange != null || state.showDictPopup) {
                                viewModel.clearSelection()
                            } else {
                                showControls = !showControls
                            }
                        },
                        onTapZoneAction = { action ->
                            viewModel.onUserInteraction()
                            when (action) {
                                com.luminaread.app.data.prefs.TapZoneAction.TOGGLE_BOOKMARK -> viewModel.toggleBookmarkAtCurrentPage()
                                com.luminaread.app.data.prefs.TapZoneAction.TOGGLE_DARK -> viewModel.toggleDarkQuickly()
                                com.luminaread.app.data.prefs.TapZoneAction.TOGGLE_AUTO_READ -> {
                                    isAutoReading = !isAutoReading
                                    onShowMessage(if (isAutoReading) "已开启自动阅读" else "已暂停自动阅读")
                                }
                                com.luminaread.app.data.prefs.TapZoneAction.TOGGLE_TTS -> {
                                    if (ttsState.isPlaying && ttsState.bookId == bookId) {
                                        ttsManager.pause()
                                    } else {
                                        showTtsSheet = true
                                    }
                                }
                                else -> showControls = !showControls
                            }
                        },
                        onAutoReadSpeedDelta = { delta ->
                            val next = (config.autoReadSpeedWpm + delta).coerceIn(150, 1200)
                            viewModel.updateGlobalConfig { it.copy(autoReadSpeedWpm = next) }
                        },
                        onLongPressWord = { x, y, page ->
                            viewModel.onLongPressWordOnPage(x, y, page)
                        },
                        layoutEngine = layoutEngine,
                        onSelectionRangeChanged = { s, e, ax, ay ->
                            viewModel.updateSelectionOffsets(s, e, ax, ay)
                        },
                        onSelectionDraggingChanged = { dragging -> isDraggingSelection = dragging },
                        onClearSelection = { viewModel.clearSelection() },
                        ttsTapToJumpEnabled = tapTextForTtsActive,
                        onTapCharOffsetForTts = { charOffset ->
                            startTtsFrom(charOffset, null)
                            ttsPickSentenceMode = false
                        },
                        onInteraction = { viewModel.onUserInteraction() },
                        onCurrentPageBitmapChanged = { bmp, ver ->
                            currentPageBmp = bmp
                            currentPageBmpVersion = ver
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // 旋转屏尺寸变化瞬间安全纯背景过渡，杜绝旧竖屏页错画到横屏！
                    Box(modifier = Modifier.fillMaxSize().background(palette.background))
                }
            }
        }
        } // end reader viewport box
        } // end hazeSource Box

        // 划词与词典浮层限定在阅读视口内，防止与右侧/底部 AI 分栏碰撞
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .width(readerWidthDp)
                .height(readerHeightDp)
        ) {
        // 重排微提示（分屏拖拽时轻量指示，带柔和淡入淡出）
        val overlayAnimMs = LuminaMotion.durationMs(150, config)
        AnimatedVisibility(
            visible = state.isPaginating && !state.isLoading,
            enter = fadeIn(if (overlayAnimMs <= 0) snap() else tween(overlayAnimMs, easing = LuminaMotion.StandardEasing)),
            exit = fadeOut(if (overlayAnimMs <= 0) snap() else tween(overlayAnimMs, easing = LuminaMotion.StandardEasing)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 18.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surface.copy(alpha = 0.88f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("正在适配窗口...", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
            }
        }

        // 划词浮动操作条（拖动手柄期间自动隐藏，松手即现，完整缩放淡入淡出动效）
        val selection = state.selectionRange
        var cachedSelectionForExit by remember { mutableStateOf(selection) }
        if (selection != null) cachedSelectionForExit = selection
        AnimatedVisibility(
            visible = selection != null && !state.showDictPopup && !isDraggingSelection,
            enter = scaleIn(LuminaMotion.transformSpring(config, dampingFluid = 0.78f, stiffness = 480f), initialScale = 0.92f) +
                fadeIn(if (overlayAnimMs <= 0) snap() else tween(overlayAnimMs, easing = LuminaMotion.StandardEasing)),
            exit = scaleOut(if (overlayAnimMs <= 0) snap() else tween(overlayAnimMs, easing = LuminaMotion.StandardEasing), targetScale = 0.94f) +
                fadeOut(if (overlayAnimMs <= 0) snap() else tween(overlayAnimMs, easing = LuminaMotion.StandardEasing))
        ) {
            val activeSelection = selection ?: cachedSelectionForExit
            if (activeSelection != null) {
                TextSelectionActionBar(
                    anchorXPx = state.selectionAnchorX,
                    anchorYPx = state.selectionAnchorY,
                    selectedText = activeSelection.selectedText,
                    onCopy = {
                        copyPlainText(context, "LuminaRead", activeSelection.selectedText)
                        onShowMessage("已复制选中文本")
                        viewModel.clearSelection()
                    },
                    onHighlight = { hex ->
                        viewModel.addHighlight(activeSelection, hex)
                        viewModel.clearSelection()
                    },
                    onWriteNote = { showNoteDialog = true },
                    onLookupDict = { viewModel.lookupSelectionInDict() },
                    onCreateQuoteCard = {
                        quoteCardText = activeSelection.selectedText
                        viewModel.clearSelection()
                    },
                    onExpandSentence = { viewModel.expandSelectionToSentence() },
                    onExpandParagraph = { viewModel.expandSelectionToParagraph() },
                    onAskAi = {
                        viewModel.setAiPendingQuote(activeSelection)
                        viewModel.clearSelection()
                        viewModel.refreshAiContextEstimate()
                        aiHasUnreadWhileMinimized = false
                        if (aiPanelMode == AiPanelMode.CLOSED || aiPanelMode == AiPanelMode.MINIMIZED) {
                            aiPanelMode = AiPanelMode.DOCKED_SPLIT
                            aiLastOpenMode = AiPanelMode.DOCKED_SPLIT
                        }
                        showControls = false
                    },
                    onStartTtsFromHere = {
                        startTtsFrom(activeSelection.startOffset, null)
                        viewModel.clearSelection()
                        onShowMessage("已从选中位置开始听书")
                    },
                    onDismiss = { viewModel.clearSelection() }
                )
            }
        }

        // 离线中英双词典气泡卡片（完整缩放淡入淡出动效）
        AnimatedVisibility(
            visible = state.showDictPopup && selection != null,
            enter = scaleIn(LuminaMotion.transformSpring(config, dampingFluid = 0.78f, stiffness = 460f), initialScale = 0.92f) +
                fadeIn(if (overlayAnimMs <= 0) snap() else tween(overlayAnimMs, easing = LuminaMotion.StandardEasing)),
            exit = scaleOut(if (overlayAnimMs <= 0) snap() else tween(overlayAnimMs, easing = LuminaMotion.StandardEasing), targetScale = 0.94f) +
                fadeOut(if (overlayAnimMs <= 0) snap() else tween(overlayAnimMs, easing = LuminaMotion.StandardEasing))
        ) {
            val activeSelection = selection ?: cachedSelectionForExit
            if (activeSelection != null) {
                DictPopupCard(
                    word = activeSelection.selectedText,
                    anchorXPx = state.selectionAnchorX,
                    anchorYPx = state.selectionAnchorY,
                    isLoading = state.isLookingUpDict,
                    result = state.dictResult,
                    errorMessage = state.dictError,
                    onSaveAsNote = {
                        viewModel.saveDictResultAsNote()
                        viewModel.clearSelection()
                    },
                    onCopy = { text ->
                        copyPlainText(context, "LuminaRead Dict", text)
                        onShowMessage("已复制词典释义")
                    },
                    onDismiss = { viewModel.clearSelection() }
                )
            }
        }
        } // end reader overlays box

        // 点击空白区域退出控制菜单
        if (showControls && !showSettingsPanel && !showDrawer && !showTtsSheet && aiPanelMode != AiPanelMode.EXPANDED_CHAT) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showControls = false }
                    )
            )
        }

        // 顶部液态玻璃轻量控制栏 + 内嵌式多书秒切副栏
        // 彻底移除随状态栏动画逐帧变化的 safeDrawing，仅读取稳定 IgnoringVisibility Insets，消除拉起菜单时的整页重组
        val bottomBarInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
        val topBarInset = maxOf(
            WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
            WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
        )
        val orderedRecent = remember(state.recentBooks, state.bookEntity, bookId) {
            val current = state.bookEntity
                ?: state.recentBooks.firstOrNull { it.bookId == bookId }
            buildList {
                if (current != null) add(current)
                state.recentBooks.forEach { rb ->
                    if (rb.bookId != bookId) add(rb)
                }
            }
        }
        val primaryBooks = remember(orderedRecent) { orderedRecent.take(4) }
        val overflowBooks = remember(orderedRecent) { orderedRecent.drop(4) }
        var showMoreBooksMenu by remember(showControls) { mutableStateOf(false) }
        var showTopOverflowMenu by remember(showControls) { mutableStateOf(false) }
        val isOnlineBook = state.bookEntity?.originType == com.luminaread.app.core.model.BookOriginType.ONLINE.name

        AnimatedVisibility(
            visible = showControls && !showSettingsPanel && !showDrawer && !showTtsSheet && !showAmbientDialog && aiPanelMode != AiPanelMode.EXPANDED_CHAT,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            GlassSurface(
                tier = GlassTier.CHROME,
                shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = topBarInset, start = 4.dp, end = 6.dp)
                            .height(54.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = requestExitReader) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = palette.textPrimary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.bookEntity?.title.orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = state.currentChapterContent?.title.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        // 高频直达：护眼暖光与沉浸声景（保留外显）
                        IconButton(onClick = {
                            showAmbientDialog = true
                            showControls = false
                        }) {
                            val activeAmb = ambientState.isPlaying || config.eyeCareWarmth > 0.01f
                            Icon(
                                imageVector = Icons.Outlined.MusicNote,
                                contentDescription = "护眼暖光与白噪音",
                                tint = if (activeAmb) palette.accent else palette.textPrimary
                            )
                        }
                        // 高频直达：AI 伴读（保留外显）
                        IconButton(onClick = {
                            viewModel.refreshAiContextEstimate()
                            aiHasUnreadWhileMinimized = false
                            aiPanelMode = if (isAiPanelVisible) AiPanelMode.CLOSED else AiPanelMode.DOCKED_SPLIT
                            if (aiPanelMode == AiPanelMode.DOCKED_SPLIT) aiLastOpenMode = AiPanelMode.DOCKED_SPLIT
                            showControls = false
                        }) {
                            Icon(Icons.Outlined.AutoAwesome, "AI 伴读", tint = palette.accent)
                        }
                        // 高频直达：离线下载 / 导出 EPUB（在线书保留外显）
                        if (isOnlineBook) {
                            IconButton(onClick = {
                                showDownloadScopeDialog = true
                                showControls = false
                            }) {
                                Icon(Icons.Outlined.Download, "离线下载", tint = palette.textPrimary)
                            }
                        }

                        if (!layout.isCompact) {
                            // 平板宽屏：空间宽裕，保持展开直达
                            if (state.bookEntity?.isInShelf == false) {
                                TextButton(
                                    onClick = viewModel::promoteCurrentBookToShelf,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier
                                        .padding(end = 2.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(palette.accent.copy(alpha = 0.14f))
                                        .height(30.dp)
                                ) {
                                    Text("+ 书架", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                                }
                            }
                            if (isOnlineBook) {
                                IconButton(onClick = {
                                    showSwitchSourceDialog = true
                                    showControls = false
                                }) {
                                    Icon(Icons.Outlined.SwapHoriz, "切换书源", tint = palette.textPrimary)
                                }
                            }
                            IconButton(onClick = {
                                drawerInitialTab = 3
                                showDrawer = true
                                showControls = false
                            }) {
                                Icon(Icons.Outlined.Search, "全书搜索", tint = palette.textPrimary)
                            }
                            IconButton(onClick = { viewModel.toggleBookmarkAtCurrentPage() }) {
                                Icon(
                                    imageVector = if (isCurrentBookmarked) Icons.Outlined.BookmarkAdded else Icons.Outlined.BookmarkAdd,
                                    contentDescription = "书签",
                                    tint = if (isCurrentBookmarked) palette.accent else palette.textPrimary
                                )
                            }
                        } else {
                            // 手机紧凑顶栏：书签 / 搜索 / 换源 / 加书架优雅收纳进「更多」液态玻璃菜单，书名宽敞不拥挤
                            Box {
                                IconButton(onClick = { showTopOverflowMenu = true }) {
                                    Box {
                                        Icon(Icons.Outlined.MoreVert, "更多操作", tint = palette.textPrimary)
                                        if (isCurrentBookmarked) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(palette.accent)
                                            )
                                        }
                                    }
                                }
                                LuminaDropdownMenu(
                                    expanded = showTopOverflowMenu,
                                    onDismissRequest = { showTopOverflowMenu = false }
                                ) {
                                    LuminaDropdownItem(
                                        text = if (isCurrentBookmarked) "取消本页书签" else "添加书签",
                                        leadingIcon = if (isCurrentBookmarked) Icons.Outlined.BookmarkAdded else Icons.Outlined.BookmarkAdd,
                                        selected = isCurrentBookmarked,
                                        onClick = {
                                            showTopOverflowMenu = false
                                            viewModel.toggleBookmarkAtCurrentPage()
                                        }
                                    )
                                    LuminaDropdownItem(
                                        text = "全书搜索",
                                        leadingIcon = Icons.Outlined.Search,
                                        onClick = {
                                            showTopOverflowMenu = false
                                            drawerInitialTab = 3
                                            showDrawer = true
                                            showControls = false
                                        }
                                    )
                                    if (isOnlineBook) {
                                        LuminaDropdownItem(
                                            text = "切换书源",
                                            leadingIcon = Icons.Outlined.SwapHoriz,
                                            onClick = {
                                                showTopOverflowMenu = false
                                                showSwitchSourceDialog = true
                                                showControls = false
                                            }
                                        )
                                    }
                                    if (state.bookEntity?.isInShelf == false) {
                                        LuminaDropdownItem(
                                            text = "加入书架",
                                            leadingIcon = Icons.Outlined.LibraryAdd,
                                            onClick = {
                                                showTopOverflowMenu = false
                                                viewModel.promoteCurrentBookToShelf()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 内嵌式多书秒切副栏：与顶栏共享同一块真·液态玻璃，彻底告别悬空透明叠字！
                    if (orderedRecent.size > 1) {
                        HorizontalDivider(
                            color = palette.divider.copy(alpha = if (palette.isDark) 0.32f else 0.45f),
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(horizontal = 14.dp)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            primaryBooks.forEach { rb ->
                                val isCurrent = rb.bookId == bookId
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            if (isCurrent) {
                                                palette.accent.copy(alpha = if (palette.isDark) 0.24f else 0.14f)
                                            } else {
                                                palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.46f else 0.62f)
                                            }
                                        )
                                        .border(
                                            width = 0.6.dp,
                                            color = if (isCurrent) palette.accent.copy(alpha = 0.55f) else palette.divider.copy(alpha = 0.55f),
                                            shape = CircleShape
                                        )
                                        .luminaPressable(pressedScale = 0.95f) {
                                            if (!isCurrent) {
                                                viewModel.saveProgressNow(force = true)
                                                onSwitchBook(rb.bookId)
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = rb.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isCurrent) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 124.dp)
                                    )
                                }
                            }

                            if (overflowBooks.isNotEmpty()) {
                                Box {
                                    Row(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.46f else 0.62f))
                                            .border(0.6.dp, palette.divider.copy(alpha = 0.55f), CircleShape)
                                            .luminaPressable(pressedScale = 0.95f) { showMoreBooksMenu = true }
                                            .padding(start = 11.dp, end = 7.dp, top = 5.dp, bottom = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "更多 +${overflowBooks.size}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = if (showMoreBooksMenu) palette.accent else palette.textPrimary,
                                            maxLines = 1
                                        )
                                        Icon(
                                            imageVector = Icons.Outlined.KeyboardArrowDown,
                                            contentDescription = "展开更多最近阅读书籍",
                                            tint = if (showMoreBooksMenu) palette.accent else palette.textSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }

                                    LuminaDropdownMenu(
                                        expanded = showMoreBooksMenu,
                                        onDismissRequest = { showMoreBooksMenu = false }
                                    ) {
                                        overflowBooks.forEach { rb ->
                                            val progressPct = (rb.overallProgress * 100f).roundToInt().coerceIn(0, 100)
                                            val subLabel = buildString {
                                                if (rb.author.isNotBlank()) {
                                                    append(rb.author)
                                                    append(" · ")
                                                }
                                                append("已读 ")
                                                append(progressPct)
                                                append('%')
                                            }
                                            LuminaDropdownItem(
                                                text = rb.title,
                                                subtitle = subLabel,
                                                onClick = {
                                                    showMoreBooksMenu = false
                                                    viewModel.saveProgressNow(force = true)
                                                    onSwitchBook(rb.bookId)
                                                },
                                                modifier = Modifier.widthIn(min = 180.dp, max = 280.dp)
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

        // 底部液态玻璃轻量控制栏
        AnimatedVisibility(
            visible = showControls && !showSettingsPanel && !showDrawer && !showTtsSheet && !showAmbientDialog,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            GlassSurface(
                tier = GlassTier.CHROME,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = 10.dp,
                            bottom = bottomBarInset + 8.dp
                        )
                ) {
                    // 独立亮度条展开区（统一纤细玻璃滑块）
                    AnimatedVisibility(visible = showBrightnessBar) {
                        val bVal = config.brightnessOverride ?: 0.5f
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            Icon(Icons.Outlined.Brightness6, null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            LuminaThinSlider(
                                value = bVal,
                                onValueChange = { v ->
                                    viewModel.updateConfig(
                                        { it.copy(brightnessOverride = v) },
                                        { it.copy(brightnessOverride = v) }
                                    )
                                },
                                valueRange = 0.05f..1.0f,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                viewModel.updateConfig(
                                    { it.copy(brightnessOverride = null) },
                                    { it.copy(brightnessOverride = null) }
                                )
                            }) {
                                Text("自动", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    // 拖动进度条时弹出悬浮毛玻璃预览卡（目标章节名 + 百分比 + 估算剩余分钟数）
                    AnimatedVisibility(visible = isScrubbingProgress) {
                        val spine = state.parsedBook?.spine.orEmpty()
                        val targetIdx = if (spine.isNotEmpty()) {
                            (scrubbingProgress * spine.lastIndex).roundToInt().coerceIn(0, spine.lastIndex)
                        } else 0
                        val targetTitle = spine.getOrNull(targetIdx)?.title?.ifBlank { "第 ${targetIdx + 1} 章" } ?: ""
                        val totalChars = (state.parsedBook?.totalCharCount ?: 0L).coerceAtLeast(1000L)
                        val remainChars = (totalChars * (1f - scrubbingProgress)).coerceAtLeast(0f)
                        val remainMin = (remainChars / config.autoReadSpeedWpm.coerceIn(150, 900)).roundToInt()

                        GlassSurface(
                            tier = GlassTier.PILL,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = targetTitle,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "${String.format(Locale.US, "%.1f%%", scrubbingProgress * 100f)} · 约剩 ${remainMin} 分",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.accent
                                )
                            }
                        }
                    }

                    // 章节与总进度滑块
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                if (state.currentChapterIndex > 0) {
                                    jumpBackTarget = JumpBackAnchor(
                                        state.currentChapterIndex,
                                        state.currentCharOffset,
                                        state.currentChapterContent?.title.orEmpty()
                                    )
                                    viewModel.loadChapter(state.currentChapterIndex - 1, 0)
                                }
                            },
                            enabled = state.currentChapterIndex > 0
                        ) { Text("上一章", style = MaterialTheme.typography.labelMedium) }

                        LuminaThinSlider(
                            value = if (isScrubbingProgress) scrubbingProgress else state.overallProgress.coerceIn(0f, 1f),
                            onValueChange = { v ->
                                if (!isScrubbingProgress) {
                                    isScrubbingProgress = true
                                }
                                scrubbingProgress = v
                            },
                            onValueChangeFinished = {
                                if (isScrubbingProgress) {
                                    jumpBackTarget = JumpBackAnchor(
                                        state.currentChapterIndex,
                                        state.currentCharOffset,
                                        state.currentChapterContent?.title.orEmpty()
                                    )
                                    viewModel.seekToOverallProgress(scrubbingProgress)
                                    isScrubbingProgress = false
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )

                        TextButton(
                            onClick = {
                                val last = (state.parsedBook?.spine?.size ?: 1) - 1
                                if (state.currentChapterIndex < last) {
                                    jumpBackTarget = JumpBackAnchor(
                                        state.currentChapterIndex,
                                        state.currentCharOffset,
                                        state.currentChapterContent?.title.orEmpty()
                                    )
                                    viewModel.loadChapter(state.currentChapterIndex + 1, 0)
                                }
                            },
                            enabled = state.currentChapterIndex < ((state.parsedBook?.spine?.size ?: 1) - 1)
                        ) { Text("下一章", style = MaterialTheme.typography.labelMedium) }
                    }

                    // 快捷工具栏（含聚光带与自动阅读一键开关）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ToolbarIconButton(Icons.AutoMirrored.Outlined.FormatListBulleted, "目录", compact = layout.isCompact) {
                            drawerInitialTab = 0
                            showDrawer = true
                            showControls = false
                        }
                        ToolbarIconButton(
                            icon = Icons.Outlined.Headphones,
                            label = "听书",
                            compact = layout.isCompact,
                            tintOverride = if (ttsState.isPlaying) palette.accent else null
                        ) {
                            showTtsSheet = true
                            showControls = false
                        }
                        ToolbarIconButton(
                            icon = if (isAutoReading) Icons.Outlined.PauseCircle else Icons.Outlined.PlayCircle,
                            label = if (isAutoReading) "暂停" else "自动",
                            compact = layout.isCompact
                        ) {
                            val nextAuto = !isAutoReading
                            if (nextAuto && ttsState.isPlaying) {
                                ttsManager.stop()
                            }
                            isAutoReading = nextAuto
                            if (nextAuto) showControls = false
                        }
                        ToolbarIconButton(
                            icon = Icons.Outlined.CenterFocusStrong,
                            label = "聚光",
                            compact = layout.isCompact,
                            tintOverride = if (config.focusGuideEnabled) palette.accent else null
                        ) {
                            val next = !config.focusGuideEnabled
                            viewModel.updateGlobalConfig { it.copy(focusGuideEnabled = next) }
                        }
                        ToolbarIconButton(Icons.Outlined.Brightness6, "亮度", compact = layout.isCompact) {
                            showBrightnessBar = !showBrightnessBar
                        }
                        ToolbarIconButton(
                            icon = if (palette.isDark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                            label = if (palette.isDark) "日间" else "夜间",
                            compact = layout.isCompact
                        ) {
                            viewModel.toggleDarkQuickly()
                        }
                        ToolbarIconButton(Icons.Outlined.Tune, "美化", compact = layout.isCompact) {
                            showSettingsPanel = true
                            showControls = false
                        }
                    }
                }
            }
        }

        // Readest 美化与排版面板（宽屏/中屏双层滑入滑出，手机原生 BottomSheet）
        ReaderSettingsPanel(
            visible = showSettingsPanel,
            config = config,
            customFonts = state.prefsState.customFonts,
            settingsScope = state.settingsScope,
            hasBookOverride = state.hasBookOverride,
            onScopeChange = viewModel::setSettingsScope,
            onUpdateConfig = viewModel::updateConfig,
            onClearBookOverrides = viewModel::clearBookOverrides,
            onImportFont = viewModel::importCustomFont,
            onRemoveFont = viewModel::removeCustomFont,
            onDismiss = { showSettingsPanel = false }
        )

        // 目录 / 书签 / 批注 / 全书搜索 侧边抽屉（宽屏双层滑入滑出，手机原生 BottomSheet）
        ReaderDrawerPanel(
            visible = showDrawer,
            initialTab = drawerInitialTab,
            state = state,
            onJumpToChapter = { chIdx, offset ->
                val farJump = chIdx != state.currentChapterIndex || abs(offset - state.currentCharOffset) > 400
                if (farJump && jumpBackTarget == null) {
                    jumpBackTarget = JumpBackAnchor(
                        chapterIndex = state.currentChapterIndex,
                        charOffset = state.currentCharOffset,
                        chapterTitle = state.currentChapterContent?.title.orEmpty()
                    )
                }
                viewModel.loadChapter(chIdx, offset)
                showDrawer = false
            },
            onDeleteBookmark = viewModel::deleteBookmark,
            onDeleteHighlight = viewModel::deleteHighlight,
            onSearchInBook = viewModel::searchInBook,
            onExportNotesMarkdown = {
                val fileName = NotesMarkdownExporter.sanitizeFileName(state.bookEntity?.title.orEmpty())
                exportNotesLauncher.launch(fileName)
            },
            onShareNotesMarkdown = {
                uiScope.launch {
                    val md = withContext(Dispatchers.Default) { buildNotesMarkdown() }
                    val file = withContext(Dispatchers.IO) {
                        val dir = File(context.cacheDir, "shared_notes").apply { mkdirs() }
                        val f = File(dir, NotesMarkdownExporter.sanitizeFileName(state.bookEntity?.title.orEmpty()))
                        f.writeText(md, Charsets.UTF_8)
                        f
                    }
                    runCatching {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/markdown"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, "《${state.bookEntity?.title.orEmpty()}》读书笔记")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "分享读书笔记"))
                    }.onFailure {
                        onShowMessage("分享失败：${it.message}")
                    }
                }
            },
            onDismiss = { showDrawer = false }
        )

        if (showPreviewExitDialog) {
            val bookTitle = state.bookEntity?.title.orEmpty()
            LuminaAlertDialog(
                onDismissRequest = { showPreviewExitDialog = false },
                title = { Text("加入书架吗？") },
                text = { Text("当前《$bookTitle》处于试读模式，尚未加入书架。下次还想接着看的话可以一键放入书架。") },
                confirmButton = {
                    Button(onClick = {
                        viewModel.promoteCurrentBookToShelf()
                        showPreviewExitDialog = false
                        onBack()
                    }) {
                        Text("加入书架并退出")
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showPreviewExitDialog = false
                        onBack()
                    }) {
                        Text("不加入直接退出")
                    }
                }
            )
        }

        if (showDownloadScopeDialog && state.bookEntity != null) {
            val curOnlineBook = state.bookEntity!!
            var forceOverwrite by remember(curOnlineBook.bookId) { mutableStateOf(false) }
            LuminaAlertDialog(
                onDismissRequest = { showDownloadScopeDialog = false },
                title = { Text("离线下载《${curOnlineBook.title}》") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "离线缓存保存在原书中（当前已缓存 ${state.cachedChapterIndices.size} 章），下载后自动加入书架并出现在「本地·离线」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("强制重新下载（覆盖旧缓存）", style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
                            com.luminaread.app.ui.components.LuminaSwitch(
                                checked = forceOverwrite,
                                onCheckedChange = { forceOverwrite = it }
                            )
                        }
                        com.luminaread.app.core.source.OfflineCacheScope.entries.forEach { sc ->
                            Button(
                                onClick = {
                                    showDownloadScopeDialog = false
                                    com.luminaread.app.viewmodel.AppServices.get(context).globalDownloadManager.startOfflineCacheForBook(
                                        book = curOnlineBook,
                                        cacheScope = sc,
                                        forceOverwrite = forceOverwrite,
                                        onMessage = onShowMessage
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("离线缓存 · ${sc.label}")
                            }
                        }
                        TextButton(
                            onClick = {
                                showDownloadScopeDialog = false
                                com.luminaread.app.viewmodel.AppServices.get(context).globalDownloadManager.startEpubDownloadForShelfBook(
                                    book = curOnlineBook,
                                    onMessage = onShowMessage
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("打包导出为本地 EPUB（继承进度）", color = palette.accent)
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showDownloadScopeDialog = false }) { Text("取消") }
                }
            )
        }

        // 双指捏合实时字号气泡 HUD（平滑缩放淡入淡出）
        var lastPinchHudSp by remember { mutableFloatStateOf(config.fontSizeSp) }
        pinchHudFontSizeSp?.let { fs ->
            lastPinchHudSp = fs
            LaunchedEffect(fs) {
                delay(900L)
                if (pinchHudFontSizeSp == fs) pinchHudFontSizeSp = null
            }
        }
        val hudAnimMs = LuminaMotion.durationMs(140, config)
        AnimatedVisibility(
            visible = pinchHudFontSizeSp != null,
            enter = scaleIn(LuminaMotion.transformSpring(config, dampingFluid = 0.76f, stiffness = 480f), initialScale = 0.86f) +
                fadeIn(if (hudAnimMs <= 0) snap() else tween(hudAnimMs, easing = LuminaMotion.StandardEasing)),
            exit = scaleOut(if (hudAnimMs <= 0) snap() else tween(hudAnimMs, easing = LuminaMotion.StandardEasing), targetScale = 0.88f) +
                fadeOut(if (hudAnimMs <= 0) snap() else tween(hudAnimMs, easing = LuminaMotion.StandardEasing)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            GlassSurface(tier = GlassTier.CHROME) {
                Text(
                    text = "${String.format(Locale.US, "%.1f", lastPinchHudSp)} sp",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.accent,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)
                )
            }
        }

        // 听书「点文选句」引导胶囊
        AnimatedVisibility(
            visible = ttsPickSentenceMode && !showTtsSheet,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = topBarInset + 14.dp)
        ) {
            GlassSurface(tier = GlassTier.CHROME) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Headphones, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "点击正文任意一句话开始听书",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.textPrimary
                    )
                    TextButton(
                        onClick = { ttsPickSentenceMode = false },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("取消", color = palette.accent, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // 听书迷你控制胶囊（面板收起且正在播音时浮于角落，缩放+淡入淡出）
        AnimatedVisibility(
            visible = (ttsState.isPlaying || ttsState.isSynthesizing) && !showTtsSheet && !showControls && !showSettingsPanel && !showDrawer && !isAiPanelVisible && !ttsPickSentenceMode,
            enter = scaleIn(LuminaMotion.transformSpring(config, dampingFluid = 0.78f, stiffness = 460f), initialScale = 0.86f) +
                fadeIn(if (hudAnimMs <= 0) snap() else tween(hudAnimMs, easing = LuminaMotion.StandardEasing)),
            exit = scaleOut(if (hudAnimMs <= 0) snap() else tween(hudAnimMs, easing = LuminaMotion.StandardEasing), targetScale = 0.88f) +
                fadeOut(if (hudAnimMs <= 0) snap() else tween(hudAnimMs, easing = LuminaMotion.StandardEasing)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = bottomBarInset + 74.dp)
        ) {
            GlassSurface(
                tier = GlassTier.CHROME,
                modifier = Modifier.luminaPressable { showTtsSheet = true }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Headphones, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            ttsState.isPlaying && config.ttsMultiRoleEnabled -> ttsState.currentRole.label
                            ttsState.isPlaying -> "听书中"
                            else -> "缓冲中"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    TextButton(
                        onClick = {
                            val next = !config.ttsTapToJumpEnabled
                            viewModel.updateGlobalConfig { it.copy(ttsTapToJumpEnabled = next) }
                            onShowMessage(
                                if (next) "已开启点字跳读：点击任意句子即可从该句听"
                                else "已关闭点字跳读，恢复点击翻页"
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                        modifier = Modifier
                            .height(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (config.ttsTapToJumpEnabled) palette.accent.copy(alpha = 0.16f)
                                else Color.Transparent
                            )
                    ) {
                        Text(
                            text = "点句",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (config.ttsTapToJumpEnabled) palette.accent else palette.textSecondary
                        )
                    }
                    IconButton(
                        onClick = {
                            if (ttsState.isPlaying) ttsManager.pause() else ttsManager.resume()
                        },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = if (ttsState.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = "播放/暂停",
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // 三轨有声听书控制面板（常驻双层动画容器，保证关闭/返回完整滑出退场）
        TtsControlSheet(
            visible = showTtsSheet,
            config = config,
            onUpdateGlobalConfig = { transform -> viewModel.updateGlobalConfig(transform) },
            onStartOrTogglePlayback = startTtsPlayback,
            onShowMessage = onShowMessage,
            onDismiss = { showTtsSheet = false },
            chapterTitle = state.currentChapterContent?.title.orEmpty(),
            chapterPlainText = state.currentChapterContent?.plainText.orEmpty(),
            currentPageCharOffset = state.currentCharOffset,
            onStartFromOffset = { offset -> startTtsFrom(offset, null) },
            onStartFromSentenceIndex = { idx -> startTtsFrom(0, idx) },
            onEnterTapPickMode = {
                showTtsSheet = false
                showControls = false
                ttsPickSentenceMode = true
            }
        )

        // 自适应无打断液态玻璃 AI 伴读分栏（丝滑滑入/滑出 + 悬浮气泡缩放动效）
        val safePanelMode = remember(aiPanelMode) {
            if (aiPanelMode == AiPanelMode.DOCKED_SPLIT || aiPanelMode == AiPanelMode.EXPANDED_CHAT) aiPanelMode
            else aiLastOpenMode.takeIf { it == AiPanelMode.DOCKED_SPLIT || it == AiPanelMode.EXPANDED_CHAT } ?: AiPanelMode.DOCKED_SPLIT
        }
        val safePanelWidthDp = remember(isWideAiHost, preferredTabletWidthDp) {
            if (isWideAiHost) preferredTabletWidthDp else 0.dp
        }
        AnimatedVisibility(
            visible = isAiPanelVisible,
            enter = if (config.motionStyle == MotionStyle.OFF) {
                fadeIn(tween(0))
            } else if (isWideAiHost) {
                slideInHorizontally(spring(dampingRatio = 0.86f, stiffness = 400f)) { it } + fadeIn(tween(180))
            } else {
                slideInVertically(spring(dampingRatio = 0.84f, stiffness = 390f)) { it } + fadeIn(tween(180))
            },
            exit = if (config.motionStyle == MotionStyle.OFF) {
                fadeOut(tween(0))
            } else if (isWideAiHost) {
                slideOutHorizontally(spring(dampingRatio = 0.92f, stiffness = 460f)) { it } + fadeOut(tween(140))
            } else {
                slideOutVertically(spring(dampingRatio = 0.92f, stiffness = 460f)) { it } + fadeOut(tween(140))
            }
        ) {
            AiCompanionPanel(
                state = state,
                config = config,
                isWideMode = isWideAiHost,
                panelMode = safePanelMode,
                panelWidthDp = safePanelWidthDp,
                dockedPhoneHeightDp = phoneDockedAiHeightDp,
                maxWidthDp = maxWidth,
                maxHeightDp = maxHeight,
                phoneDetent = phoneAiDetent,
                isWideTabletPane = aiWideTabletPane,
                onPhoneDetentCommit = { detent ->
                    viewModel.updateGlobalConfig { it.copy(aiPhoneDetent = detent.name) }
                },
                onTabletWidthCommit = { widthDp ->
                    aiWideTabletPane = widthDp >= 430f
                    viewModel.updateGlobalConfig { it.copy(aiTabletWidthDp = widthDp) }
                },
                onTabletDraggingChanged = { dragging -> aiTabletDragging = dragging },
                onToggleTabletWidth = {
                    aiWideTabletPane = !aiWideTabletPane
                    val nextW = if (aiWideTabletPane) minOf(468f, maxWidth.value * 0.48f) else 384f
                    viewModel.updateGlobalConfig { it.copy(aiTabletWidthDp = nextW) }
                },
                onSetPanelMode = { next ->
                    aiPanelMode = next
                    if (next == AiPanelMode.DOCKED_SPLIT || next == AiPanelMode.EXPANDED_CHAT) {
                        aiLastOpenMode = next
                        aiHasUnreadWhileMinimized = false
                    }
                },
                onMinimize = {
                    aiLastOpenMode = if (isWideAiHost) AiPanelMode.DOCKED_SPLIT else aiPanelMode
                    aiPanelMode = AiPanelMode.MINIMIZED
                },
                onSendMessage = { msg, action -> viewModel.sendAiMessage(msg, action) },
                onStopStreaming = { viewModel.stopAiStreaming() },
                onSetContextScope = { scope -> viewModel.setAiContextScope(scope) },
                onToggleSpoilerTools = { viewModel.toggleAiAllowSpoilerTools() },
                onSummarizeReadChapters = { viewModel.summarizeReadChapters() },
                onStopSummarizing = { viewModel.stopAiSummarizing() },
                onSaveManualMemory = { id, kind, title, content, fromCh, toCh ->
                    viewModel.saveManualBookMemory(id, kind, title, content, fromCh, toCh)
                },
                onDeleteMemory = { id -> viewModel.deleteBookMemory(id) },
                onClearMemories = { viewModel.clearBookMemories() },
                onClearPendingQuote = { viewModel.clearAiPendingQuote() },
                onNewTopic = { viewModel.startNewAiTopic() },
                onClearHistory = { viewModel.clearBookAiHistory() },
                onSwitchProfile = { profileId ->
                    viewModel.updateGlobalConfig { it.copy(aiActiveProfileId = profileId) }
                },
                onSwitchPersona = { persona ->
                    viewModel.updateGlobalConfig { it.copy(aiPersona = persona.name) }
                },
                onOpenConfig = { showQuickAiConfigDialog = true },
                onSaveAsNote = { msg -> viewModel.saveAiReplyAsNote(msg) },
                onCopyText = { text ->
                    copyPlainText(context, "LuminaRead AI", text)
                    onShowMessage("已复制回复")
                },
                onDeleteMessage = { id -> viewModel.deleteAiMessage(id) },
                onClearError = { viewModel.clearAiError() },
                onDismiss = { aiPanelMode = AiPanelMode.CLOSED }
            )
        }

        AnimatedVisibility(
            visible = aiPanelMode == AiPanelMode.MINIMIZED,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 420f), initialScale = 0.72f) + fadeIn(tween(160)),
            exit = scaleOut(tween(140, easing = FastOutSlowInEasing), targetScale = 0.72f) + fadeOut(tween(120))
        ) {
            AiFloatingBubble(
                companionName = config.aiCompanionName,
                avatarPath = config.aiCompanionAvatarPath,
                isStreaming = state.aiIsStreaming,
                hasUnread = aiHasUnreadWhileMinimized,
                maxWidthPx = fullWidthPx,
                maxHeightPx = fullHeightPx,
                onRestore = {
                    aiHasUnreadWhileMinimized = false
                    aiPanelMode = aiLastOpenMode.takeIf {
                        it == AiPanelMode.DOCKED_SPLIT || it == AiPanelMode.EXPANDED_CHAT
                    } ?: AiPanelMode.DOCKED_SPLIT
                    viewModel.refreshAiContextEstimate()
                },
                onDismissAll = {
                    aiHasUnreadWhileMinimized = false
                    aiPanelMode = AiPanelMode.CLOSED
                }
            )
        }

        if (showQuickAiConfigDialog) {
            val aiProfiles = remember(config.aiProfilesJson) {
                AiProfileCodec.decodeProfiles(config.aiProfilesJson)
            }
            val currentActive = remember(aiProfiles, config.aiActiveProfileId) {
                AiProfileCodec.resolveActiveProfile(aiProfiles, config.aiActiveProfileId)
            }
            AiProfileEditorDialog(
                initialProfile = currentActive,
                aiClient = aiClient,
                onSave = { saved ->
                    val updated = aiProfiles.toMutableList().apply {
                        val idx = indexOfFirst { it.id == saved.id }
                        if (idx >= 0) set(idx, saved) else add(saved)
                    }
                    viewModel.updateGlobalConfig {
                        it.copy(
                            aiProfilesJson = AiProfileCodec.encodeProfiles(updated),
                            aiActiveProfileId = saved.id
                        )
                    }
                    viewModel.clearAiError()
                    showQuickAiConfigDialog = false
                    onShowMessage("已保存 AI 方案「${saved.name}」")
                },
                onDismiss = { showQuickAiConfigDialog = false }
            )
        }

        // 自动阅读浮空调速/暂停小胶囊
        AnimatedVisibility(
            visible = isAutoReading && !showControls && !showSettingsPanel && !showDrawer,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = bottomBarInset + 26.dp)
        ) {
            GlassSurface(tier = GlassTier.PILL) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            val next = (config.autoReadSpeedWpm - 60).coerceIn(150, 1200)
                            viewModel.updateGlobalConfig { it.copy(autoReadSpeedWpm = next) }
                        }
                    ) { Text("－", color = palette.textPrimary) }
                    Text(
                        text = "${config.autoReadSpeedWpm} 字/分",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent
                    )
                    TextButton(
                        onClick = {
                            val next = (config.autoReadSpeedWpm + 60).coerceIn(150, 1200)
                            viewModel.updateGlobalConfig { it.copy(autoReadSpeedWpm = next) }
                        }
                    ) { Text("＋", color = palette.textPrimary) }
                    IconButton(onClick = { isAutoReading = false }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.PauseCircle, "暂停自动阅读", tint = palette.accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        // 跳转后「回到原位」增强毛玻璃胶囊（分屏时自动贴合阅读视口底部）
        val undoTarget = jumpBackTarget
        AnimatedVisibility(
            visible = undoTarget != null && !showControls && !showSettingsPanel && !showDrawer && aiPanelMode != AiPanelMode.EXPANDED_CHAT,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = 16.dp,
                    bottom = phoneActiveSplitHeightDp + bottomBarInset + 20.dp
                )
        ) {
            val undoLabel = remember(undoTarget) {
                if (undoTarget == null) {
                    "返回原位"
                } else {
                    val title = undoTarget.chapterTitle.trim()
                    if (title.isNotEmpty() && title.length <= 10) "回到·$title"
                    else "回到第 ${undoTarget.chapterIndex + 1} 章原位"
                }
            }
            GlassSurface(
                tier = GlassTier.PILL,
                modifier = Modifier.clickable {
                    undoTarget?.let { anchor ->
                        viewModel.loadChapter(anchor.chapterIndex, anchor.charOffset)
                    }
                    jumpBackTarget = null
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(undoLabel, style = MaterialTheme.typography.labelLarge, color = palette.accent, maxLines = 1)
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭",
                        tint = palette.textSecondary,
                        modifier = Modifier
                            .size(15.dp)
                            .clickable { jumpBackTarget = null }
                    )
                }
            }
        }

        // 云同步进度冲突温和提示（跨度 >=1 章时不强行跳页，由用户确认）
        val activeConflict = syncState.activeConflict?.takeIf { it.bookId == bookId }
        AnimatedVisibility(
            visible = activeConflict != null && !showControls && !showSettingsPanel && !showDrawer && aiPanelMode != AiPanelMode.EXPANDED_CHAT,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = phoneActiveSplitHeightDp + bottomBarInset + 20.dp)
        ) {
            activeConflict?.let { conflict ->
                GlassSurface(tier = GlassTier.PILL) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "另一设备读至第 ${conflict.remoteChapterIndex + 1} 章",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "同步过去",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    viewModel.loadChapter(conflict.remoteChapterIndex, conflict.remoteCharOffset)
                                    syncEngine.clearActiveConflict()
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                        Text(
                            text = "留在当前",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { syncEngine.clearActiveConflict() }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        // 护眼暖光与纯本地 5 声景实时 DSP 液态玻璃滑出面板（同窗口共享真·AGSL 玻璃底板）
        AmbientAndEyeCareDialog(
            visible = showAmbientDialog,
            config = config,
            ambientState = ambientState,
            onEyeCareWarmthChange = { v ->
                viewModel.updateConfig({ it.copy(eyeCareWarmth = v) }, { it.copy(eyeCareWarmth = v) })
            },
            onEyeCareNightOnlyChange = { nightOnly ->
                viewModel.updateGlobalConfig { it.copy(eyeCareNightOnly = nightOnly) }
            },
            onAmbientDuckWithTtsChange = { duck ->
                viewModel.updateGlobalConfig { it.copy(ambientDuckWithTts = duck) }
            },
            onTogglePlayPause = { ambientEngine.togglePlayPause() },
            onApplyPreset = { preset ->
                ambientEngine.applyPreset(preset)
                val encoded = ambientEngine.encodeCurrentMixJson()
                viewModel.updateGlobalConfig { it.copy(ambientSoundVolumesJson = encoded) }
            },
            onSceneVolumeChange = { scene, vol ->
                ambientEngine.setSceneVolume(scene, vol)
                val encoded = ambientEngine.encodeCurrentMixJson()
                viewModel.updateGlobalConfig { it.copy(ambientSoundVolumesJson = encoded) }
            },
            onToggleScene = { scene ->
                ambientEngine.toggleScene(scene)
                val encoded = ambientEngine.encodeCurrentMixJson()
                viewModel.updateGlobalConfig { it.copy(ambientSoundVolumesJson = encoded) }
            },
            onMasterVolumeChange = { ambientEngine.setMasterVolume(it) },
            onSetSleepTimer = { mins ->
                ambientEngine.setSleepTimer(mins)
                onShowMessage(if (mins == null) "已关闭声景定时" else "声景将在 $mins 分钟后渐弱停止")
            },
            onDismiss = { showAmbientDialog = false }
        )

        // 无损护眼暖色温滤镜（纯零开销柔暖琥珀层，完全透传触控，不改变用户主题配色）
        val effectiveWarmth = if (config.eyeCareWarmth > 0.01f && (!config.eyeCareNightOnly || palette.isDark)) {
            config.eyeCareWarmth.coerceIn(0f, 0.60f)
        } else 0f
        if (effectiveWarmth > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFFB74D).copy(alpha = effectiveWarmth * 0.28f))
            )
        }
    }
    } // end CompositionLocalProvider(LocalLuminaHazeState)

    // 在线小说一键换源弹窗
    if (showSwitchSourceDialog && state.bookEntity != null) {
        val curBook = state.bookEntity!!
        val scopeForSwitch = rememberCoroutineScope()
        com.luminaread.app.ui.source.SourceSwitchDialog(
            title = curBook.title,
            author = curBook.author,
            currentSourceUrl = curBook.sourceUrl,
            mediaType = 0,
            onSelectSource = { candidate ->
                showSwitchSourceDialog = false
                scopeForSwitch.launch {
                    onShowMessage("正在切换至「${candidate.sourceName}」…")
                    val res = viewModel.switchOnlineSource(candidate)
                    res.onFailure { onShowMessage("换源失败：${it.message}") }
                }
            },
            onDismiss = { showSwitchSourceDialog = false }
        )
    }

    // v3.0.0 四套出版级高清金句书摘海报生成与分享弹窗
    val activeQuote = quoteCardText
    if (activeQuote != null) {
        val posterTypeface = remember(config.fontId, state.prefsState.customFonts, config.fontWeight) {
            FontCatalog.resolveTypeface(context, config.fontId, state.prefsState.customFonts, config.fontWeight)
        }
        QuotePosterDialog(
            input = com.luminaread.app.core.reader.QuotePosterInput(
                quoteText = activeQuote,
                bookTitle = state.bookEntity?.title.orEmpty(),
                author = state.bookEntity?.author.orEmpty(),
                chapterTitle = state.currentChapterContent?.title.orEmpty(),
                coverPathOrUrl = state.bookEntity?.coverPath
            ),
            typeface = posterTypeface,
            onMessage = onShowMessage,
            onDismiss = { quoteCardText = null }
        )
    }

    // 写批注对话框
    val noteSelection = state.selectionRange
    if (showNoteDialog && noteSelection != null) {
        var noteText by remember { mutableStateOf("") }
        var selectedColor by remember { mutableStateOf(ReaderThemes.HighlightColors.first().second) }
        LuminaAlertDialog(
            onDismissRequest = { showNoteDialog = false },
            title = { Text("添加高亮与批注", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "“${noteSelection.selectedText.take(60)}”",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ReaderThemes.HighlightColors.forEach { (_, hex) ->
                            val c = ReaderThemes.parseHexColor(hex) ?: Color(0xFFF5D76E)
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(
                                        if (selectedColor == hex) 2.5.dp else 1.dp,
                                        if (selectedColor == hex) palette.textPrimary else palette.divider,
                                        CircleShape
                                    )
                                    .clickable { selectedColor = hex }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        placeholder = { Text("写下此刻的阅读感想...") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.addHighlight(noteSelection, selectedColor, noteText)
                    showNoteDialog = false
                    viewModel.clearSelection()
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showNoteDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ScrolledReaderContent(
    chapters: List<ChapterContent>,
    currentChapterIndex: Int,
    currentCharOffset: Int,
    config: com.luminaread.app.data.prefs.ReaderConfig,
    customFonts: List<com.luminaread.app.data.prefs.CustomFontEntry>,
    highlights: List<com.luminaread.app.data.db.HighlightEntity>,
    selection: TextSelectionRange? = null,
    ttsHighlightRange: IntRange? = null,
    ttsTapToJumpEnabled: Boolean = false,
    isAutoReading: Boolean = false,
    onTapCharOffsetForTts: ((Int) -> Unit)? = null,
    marginHorizontalDp: Float,
    onResolveImage: (String) -> File?,
    onCenterTap: () -> Unit,
    onLongPressText: (TextSelectionRange, Float, Float) -> Unit,
    onReachEnd: () -> Unit,
    onScrollChapterChanged: (chapterIndex: Int, charOffset: Int) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val listState = rememberLazyListState()
    val fontOption = remember(config.fontId, customFonts) {
        FontCatalog.findFont(context, config.fontId, customFonts)
    }
    val fontFamily = remember(fontOption.id, fontOption.filePath) {
        FontCatalog.resolveFontFamily(context, fontOption)
    }
    val imgColorFilter: ColorFilter? = remember(palette.isDark, config.softenImagesInDarkMode) {
        PaperTextureHelper.imageColorFilter(palette.isDark, config.softenImagesInDarkMode)?.asComposeColorFilter()
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 4
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onReachEnd()
    }

    // 平坦化章节块并记录章内偏移
    data class ScrollItem(val key: String, val chapterIndex: Int, val charOffset: Int, val block: ChapterBlock, val chapterTitle: String? = null)
    val items = remember(chapters) {
        chapters.flatMap { ch ->
            val out = mutableListOf<ScrollItem>()
            var offset = 0
            out.add(
                ScrollItem(
                    key = "hdr_${ch.chapterIndex}",
                    chapterIndex = ch.chapterIndex,
                    charOffset = 0,
                    block = ChapterBlock.Heading(level = 1, text = ch.title),
                    chapterTitle = ch.title
                )
            )
            ch.blocks.forEachIndexed { idx, block ->
                val len = when (block) {
                    is ChapterBlock.Paragraph -> block.text.length
                    is ChapterBlock.Heading -> block.text.length
                    is ChapterBlock.BlockQuote -> block.text.length
                    is ChapterBlock.ListItem -> block.text.length
                    is ChapterBlock.CodeBlock -> block.code.length
                    else -> 0
                }
                out.add(ScrollItem("b_${ch.chapterIndex}_$idx", ch.chapterIndex, offset, block))
                offset += len + 1
            }
            out
        }
    }

    var didInitialAnchor by remember { mutableStateOf(false) }
    LaunchedEffect(items.isNotEmpty()) {
        if (!didInitialAnchor && items.isNotEmpty()) {
            val targetIdx = items.indexOfFirst {
                it.chapterIndex == currentChapterIndex && it.charOffset >= currentCharOffset
            }.takeIf { it >= 0 }
                ?: items.indexOfFirst { it.chapterIndex == currentChapterIndex }
                .takeIf { it >= 0 }
                ?: 0
            listState.scrollToItem(targetIdx)
            didInitialAnchor = true
        }
    }

    LaunchedEffect(listState.firstVisibleItemIndex, items.size, didInitialAnchor, listState.isScrollInProgress) {
        if (!didInitialAnchor || !listState.isScrollInProgress) return@LaunchedEffect
        val current = items.getOrNull(listState.firstVisibleItemIndex) ?: return@LaunchedEffect
        onScrollChapterChanged(current.chapterIndex, current.charOffset)
    }

    // 滚动模式 120Hz 连续像素平滑自动滚屏
    val densityPx = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(isAutoReading, config.autoReadSpeedWpm, config.fontSizeSp) {
        if (!isAutoReading) return@LaunchedEffect
        var lastNanos = androidx.compose.runtime.withFrameNanos { it }
        while (isAutoReading) {
            val now = androidx.compose.runtime.withFrameNanos { it }
            val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNanos = now
            // 按阅读速度（150..1200 字/分）换算平滑滚屏像素速率
            val pxPerSec = (config.autoReadSpeedWpm.coerceIn(150, 1200) / 360f) * 34f * densityPx
            val delta = pxPerSec * dtSec
            if (delta > 0.01f && !listState.isScrollInProgress) {
                runCatching {
                    listState.dispatchRawDelta(delta)
                }
            }
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(
            start = marginHorizontalDp.dp,
            end = marginHorizontalDp.dp,
            top = config.marginTopDp.dp,
            bottom = config.marginBottomDp.dp + 48.dp
        ),
        verticalArrangement = Arrangement.spacedBy((config.fontSizeSp * config.paragraphSpacingEm).dp),
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .drawBehind {
                PaperTextureHelper.drawPaperTexture(
                    canvas = drawContext.canvas.nativeCanvas,
                    width = size.width.roundToInt(),
                    height = size.height.roundToInt(),
                    textureType = config.paperTexture,
                    strength = config.paperTextureIntensity,
                    isDark = palette.isDark
                )
            }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onCenterTap() })
            }
    ) {
        items(items, key = { it.key }) { item ->
            val block = item.block
            when (block) {
                is ChapterBlock.Heading -> {
                    Text(
                        text = block.text,
                        fontFamily = fontFamily,
                        fontSize = (config.fontSizeSp * (if (block.level <= 1) 1.38f else 1.2f)).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        lineHeight = (config.fontSizeSp * 1.6f).sp,
                        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp)
                    )
                }

                is ChapterBlock.Paragraph -> {
                    val indent = if ((block.indentEm ?: config.firstLineIndentEm) > 0f && !block.isFirstInSection) "\u3000\u3000" else ""
                    val fullText = indent + block.text
                    val chapterHls = highlights.filter { it.chapterIndex == item.chapterIndex }
                    val annotated = remember(fullText, block.spans, chapterHls, item.charOffset, selection, ttsHighlightRange) {
                        buildAnnotatedString {
                            append(fullText)
                            val base = indent.length
                            block.spans.forEach { sp ->
                                val s = (base + sp.start).coerceIn(0, length)
                                val e = (base + sp.end).coerceIn(s, length)
                                if (s < e) {
                                    when (sp.type) {
                                        SpanType.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s, e)
                                        SpanType.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s, e)
                                        SpanType.UNDERLINE -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), s, e)
                                        SpanType.STRIKETHROUGH -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s, e)
                                        else -> Unit
                                    }
                                }
                            }
                            chapterHls.forEach { hl ->
                                val hs = (hl.startOffset - item.charOffset + base).coerceIn(0, length)
                                val he = (hl.endOffset - item.charOffset + base).coerceIn(hs, length)
                                if (hs < he) {
                                    val c = (ReaderThemes.parseHexColor(hl.colorHex) ?: Color(0xFFF5D76E)).copy(alpha = 0.4f)
                                    addStyle(SpanStyle(background = c), hs, he)
                                }
                            }
                            if (selection != null && selection.chapterIndex == item.chapterIndex) {
                                val ss = (selection.startOffset - item.charOffset + base).coerceIn(0, length)
                                val se = (selection.endOffset - item.charOffset + base).coerceIn(ss, length)
                                if (ss < se) {
                                    addStyle(SpanStyle(background = palette.accent.copy(alpha = 0.34f)), ss, se)
                                }
                            }
                            if (ttsHighlightRange != null && !ttsHighlightRange.isEmpty() && item.chapterIndex == currentChapterIndex) {
                                val ts = (ttsHighlightRange.first - item.charOffset + base).coerceIn(0, length)
                                val te = (ttsHighlightRange.last + 1 - item.charOffset + base).coerceIn(ts, length)
                                if (ts < te) {
                                    addStyle(
                                        SpanStyle(
                                            background = palette.accent.copy(alpha = 0.18f),
                                            textDecoration = TextDecoration.Underline
                                        ),
                                        ts,
                                        te
                                    )
                                }
                            }
                        }
                    }
                    var textLayoutResult by remember(item.key) { mutableStateOf<TextLayoutResult?>(null) }
                    Text(
                        text = annotated,
                        fontFamily = fontFamily,
                        fontSize = config.fontSizeSp.sp,
                        lineHeight = (config.fontSizeSp * config.lineHeightMultiplier).sp,
                        letterSpacing = config.letterSpacingEm.sp,
                        color = palette.textPrimary,
                        textAlign = if (config.justifyText && block.align == BlockAlign.JUSTIFY) TextAlign.Justify else TextAlign.Start,
                        onTextLayout = { textLayoutResult = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(item.key, block.text, ttsTapToJumpEnabled) {
                                detectTapGestures(
                                    onTap = { tapOffset ->
                                        val tl = textLayoutResult
                                        if (ttsTapToJumpEnabled && onTapCharOffsetForTts != null && tl != null && block.text.isNotEmpty()) {
                                            val rawIdx = (tl.getOffsetForPosition(tapOffset) - indent.length)
                                                .coerceIn(0, block.text.lastIndex)
                                            onTapCharOffsetForTts(item.charOffset + rawIdx)
                                        } else {
                                            onCenterTap()
                                        }
                                    },
                                    onLongPress = { offset ->
                                        val tl = textLayoutResult
                                        if (tl != null && block.text.isNotEmpty()) {
                                            val rawIdx = (tl.getOffsetForPosition(offset) - indent.length)
                                                .coerceIn(0, block.text.lastIndex)
                                            val (ws, we) = PageLayoutEngine.expandWordBoundaryPure(block.text, rawIdx)
                                            val picked = block.text.substring(ws, we).trim()
                                            if (picked.isNotEmpty()) {
                                                onLongPressText(
                                                    TextSelectionRange(
                                                        chapterIndex = item.chapterIndex,
                                                        startOffset = item.charOffset + ws,
                                                        endOffset = item.charOffset + we,
                                                        selectedText = picked
                                                    ),
                                                    offset.x,
                                                    offset.y + 220f
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                    )
                }

                is ChapterBlock.BlockQuote -> {
                    Surface(
                        color = palette.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = block.text,
                            fontFamily = fontFamily,
                            fontSize = (config.fontSizeSp * 0.94f).sp,
                            lineHeight = (config.fontSizeSp * config.lineHeightMultiplier).sp,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                is ChapterBlock.ImageBlock -> {
                    val imgFile = remember(block.resolvedPath, block.src) {
                        block.resolvedPath?.let { File(it) }?.takeIf { it.exists() }
                            ?: onResolveImage(block.src)
                    }
                    if (imgFile != null) {
                        AsyncImage(
                            model = imgFile,
                            contentDescription = block.alt,
                            contentScale = ContentScale.Fit,
                            colorFilter = imgColorFilter,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    }
                }

                is ChapterBlock.Divider -> {
                    HorizontalDivider(
                        color = palette.divider,
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 32.dp)
                    )
                }

                is ChapterBlock.ListItem -> {
                    Text(
                        text = "${block.marker} ${block.text}",
                        fontFamily = fontFamily,
                        fontSize = config.fontSizeSp.sp,
                        lineHeight = (config.fontSizeSp * config.lineHeightMultiplier).sp,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(start = (block.depth * 14).dp)
                    )
                }

                is ChapterBlock.CodeBlock -> {
                    Surface(
                        color = palette.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = block.code,
                            fontSize = (config.fontSizeSp * 0.85f).sp,
                            color = palette.textPrimary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                is ChapterBlock.FootnoteBlock -> {
                    Text(
                        text = "[${block.label}] ${block.text}",
                        fontSize = (config.fontSizeSp * 0.82f).sp,
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReaderDrawerPanel(
    visible: Boolean,
    initialTab: Int,
    state: com.luminaread.app.viewmodel.ReaderUiState,
    onJumpToChapter: (chapterIndex: Int, charOffset: Int) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onDeleteHighlight: (Long) -> Unit,
    onSearchInBook: (String) -> Unit,
    onExportNotesMarkdown: () -> Unit,
    onShareNotesMarkdown: () -> Unit,
    onDismiss: () -> Unit
) {
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var searchText by remember { mutableStateOf("") }
    val tabs = listOf("目录", "书签", "批注", "搜索")

    val topBarInset = if (layout.isExpanded) {
        maxOf(
            WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
            WindowInsets.displayCutout.asPaddingValues().calculateTopPadding(),
            WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        )
    } else 0.dp

    val body: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 8.dp, top = topBarInset + 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.bookEntity?.title.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, "关闭", tint = palette.textSecondary)
                }
            }

            GlassSegmentedControl(
                options = tabs.mapIndexed { idx, label -> idx to label },
                selected = selectedTab,
                onSelect = { selectedTab = it },
                height = 38.dp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            )

            androidx.compose.animation.AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val sign = if (targetState >= initialState) 1 else -1
                    val ms = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, state.effectiveConfig)
                    (slideInHorizontally(tween(ms, easing = LuminaMotion.StandardEasing)) { sign * 28 } +
                        fadeIn(tween(ms, easing = LuminaMotion.StandardEasing)))
                        .togetherWith(
                            slideOutHorizontally(tween(ms, easing = LuminaMotion.StandardEasing)) { -sign * 22 } +
                                fadeOut(tween(ms, easing = LuminaMotion.StandardEasing))
                        )
                },
                label = "reader_drawer_tab",
                modifier = Modifier.weight(1f)
            ) { tab ->
            Column(modifier = Modifier.fillMaxSize()) {
            when (tab) {
                0 -> {
                    CollapsibleTocTabContent(
                        toc = state.parsedBook?.toc.orEmpty(),
                        spine = state.parsedBook?.spine.orEmpty(),
                        currentChapterIndex = state.currentChapterIndex,
                        isOnlineBook = state.bookEntity?.originType == com.luminaread.app.core.model.BookOriginType.ONLINE.name,
                        cachedChapterIndices = state.cachedChapterIndices,
                        onJumpToChapter = onJumpToChapter,
                        modifier = Modifier.weight(1f)
                    )
                }

                1 -> {
                    if (state.bookmarks.isEmpty()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("暂无书签", color = palette.textSecondary)
                        }
                    } else {
                        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                            items(state.bookmarks, key = { it.id }) { bm ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = palette.surfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onJumpToChapter(bm.chapterIndex, bm.charOffset) }
                                ) {
                                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(bm.chapterTitle, style = MaterialTheme.typography.labelMedium, color = palette.accent)
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(bm.snippet, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, maxLines = 2)
                                        }
                                        IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                            Icon(Icons.Outlined.DeleteOutline, "删除", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (state.highlights.isNotEmpty() || state.bookmarks.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = onExportNotesMarkdown,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Outlined.FileDownload, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("导出 Markdown", color = palette.accent, style = MaterialTheme.typography.labelLarge)
                                }
                                TextButton(
                                    onClick = onShareNotesMarkdown,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Outlined.Share, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("分享", color = palette.textPrimary, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            HorizontalDivider(color = palette.divider.copy(alpha = 0.45f))
                        }
                        if (state.highlights.isEmpty()) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("长按正文划词即可添加高亮与批注", color = palette.textSecondary)
                            }
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                                items(state.highlights, key = { it.id }) { hl ->
                                    val barColor = ReaderThemes.parseHexColor(hl.colorHex) ?: palette.accent
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = palette.surfaceVariant.copy(alpha = 0.55f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { onJumpToChapter(hl.chapterIndex, hl.startOffset) }
                                    ) {
                                        Row(modifier = Modifier.padding(12.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .width(4.dp)
                                                    .height(48.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(barColor)
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(hl.chapterTitle, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                                Text(hl.selectedText, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, maxLines = 3)
                                                if (hl.note.isNotBlank()) {
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                    Text("笔记：${hl.note}", style = MaterialTheme.typography.labelMedium, color = palette.accent)
                                                }
                                            }
                                            IconButton(onClick = { onDeleteHighlight(hl.id) }) {
                                                Icon(Icons.Outlined.DeleteOutline, "删除", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    Column(modifier = Modifier.weight(1f).padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = searchText,
                                onValueChange = { searchText = it },
                                placeholder = { Text("输入关键词全书检索...") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = { onSearchInBook(searchText) }) { Text("搜") }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (state.isSearchingInBook) {
                            Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = palette.accent)
                            }
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f)) {
                                items(
                                    items = state.searchHits,
                                    key = { "${it.chapterIndex}_${it.charOffset}_${it.matchLength}" }
                                ) { hit ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onJumpToChapter(hit.chapterIndex, hit.charOffset) }
                                            .padding(vertical = 10.dp)
                                    ) {
                                        Text(hit.chapterTitle, style = MaterialTheme.typography.labelMedium, color = palette.accent)
                                        Text(hit.snippet, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, maxLines = 2)
                                    }
                                    HorizontalDivider(color = palette.divider.copy(alpha = 0.45f))
                                }
                            }
                        }
                    }
                }
                }
            }
            }
        }
    }

    val drawerQuickMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, state.effectiveConfig)
    if (layout.isExpanded) {
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(drawerQuickMs, easing = LuminaMotion.StandardEasing)),
                exit = fadeOut(tween(drawerQuickMs, easing = LuminaMotion.StandardEasing))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.16f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                )
            }
            AnimatedVisibility(
                visible = visible,
                enter = slideInHorizontally(LuminaMotion.intOffsetSpring(state.effectiveConfig)) { it },
                exit = slideOutHorizontally(tween(drawerQuickMs, easing = LuminaMotion.StandardEasing)) { it },
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                GlassSurface(
                    tier = GlassTier.SHEET,
                    shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(380.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    body()
                }
            }
        }
    } else {
        // 手机端统一升级为同窗口真·液态玻璃底部滑出抽屉（支持下拉手势关闭）
        val drawerScope = rememberCoroutineScope()
        val sheetDragY = remember { androidx.compose.animation.core.Animatable(0f) }
        val bottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
        LaunchedEffect(visible) {
            if (visible) sheetDragY.snapTo(0f)
        }
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(if (drawerQuickMs <= 0) snap() else tween(drawerQuickMs, easing = LuminaMotion.StandardEasing)),
                exit = fadeOut(if (drawerQuickMs <= 0) snap() else tween(drawerQuickMs, easing = LuminaMotion.StandardEasing))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.22f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                )
            }
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(LuminaMotion.intOffsetSpring(state.effectiveConfig)) { it },
                exit = slideOutVertically(if (drawerQuickMs <= 0) snap() else tween(drawerQuickMs, easing = LuminaMotion.StandardEasing)) { it },
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                GlassSurface(
                    tier = GlassTier.SHEET,
                    shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .fillMaxHeight(0.82f)
                        .offset { IntOffset(0, sheetDragY.value.coerceAtLeast(0f).roundToInt()) }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragCancel = {
                                    drawerScope.launch {
                                        sheetDragY.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.84f, stiffness = 420f))
                                    }
                                },
                                onDragEnd = {
                                    if (sheetDragY.value > 180f) {
                                        onDismiss()
                                    } else {
                                        drawerScope.launch {
                                            sheetDragY.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.84f, stiffness = 420f))
                                        }
                                    }
                                },
                                onVerticalDrag = { _, dragAmount ->
                                    val next = (sheetDragY.value + dragAmount).coerceAtLeast(0f)
                                    drawerScope.launch { sheetDragY.snapTo(next) }
                                }
                            )
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = bottomInset)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(top = 10.dp, bottom = 2.dp)
                                .width(38.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(palette.textSecondary.copy(alpha = 0.28f))
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            body()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolbarIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    compact: Boolean = false,
    tintOverride: Color? = null,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val tint = tintOverride ?: palette.textPrimary
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .luminaPressable(pressedScale = 0.90f, onClick = onClick)
            .padding(horizontal = if (compact) 4.dp else 8.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(if (compact) 19.dp else 21.dp))
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = tintOverride ?: palette.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun rememberBatteryPercent(context: Context): Int? {
    var level by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val lv = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                if (lv >= 0 && scale > 0) {
                    level = (lv * 100f / scale).roundToInt()
                }
            }
        }
        val sticky = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        sticky?.let {
            val lv = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (lv >= 0 && scale > 0) level = (lv * 100f / scale).roundToInt()
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return level
}

private fun decodeSampledBackground(context: Context, uriStr: String): Bitmap? {
    return runCatching {
        val uri = Uri.parse(uriStr)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    }.getOrNull()
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun CollapsibleTocTabContent(
    toc: List<TocItem>,
    spine: List<com.luminaread.app.core.model.ChapterMeta>,
    currentChapterIndex: Int,
    isOnlineBook: Boolean = false,
    cachedChapterIndices: Set<Int> = emptySet(),
    onJumpToChapter: (chapterIndex: Int, charOffset: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var filterQuery by remember { mutableStateOf("") }
    var reversed by remember { mutableStateOf(false) }

    // 构建统一节点（优先用多级 TocItem 树，空则回退 spine）
    val roots = remember(toc, spine) {
        if (toc.isNotEmpty()) {
            toc
        } else {
            spine.map { ch ->
                TocItem(
                    title = ch.title.ifBlank { "第 ${ch.index + 1} 章" },
                    href = ch.href,
                    chapterIndex = ch.index,
                    level = 0
                )
            }
        }
    }

    // 收集包含当前章的父分卷路径，默认自动展开
    val defaultExpandedKeys: Set<String> = remember(roots, currentChapterIndex) {
        val set = mutableSetOf<String>()
        fun walk(items: List<TocItem>, prefix: String): Boolean {
            var hit = false
            items.forEachIndexed { idx, item ->
                val key = "$prefix/$idx:${item.title}"
                val childHit = item.children.isNotEmpty() && walk(item.children, key)
                if (childHit) {
                    set.add(key)
                    hit = true
                }
                if (item.chapterIndex == currentChapterIndex) hit = true
            }
            return hit
        }
        walk(roots, "r")
        set.toSet()
    }

    var expandedKeys by remember(defaultExpandedKeys) { mutableStateOf<Set<String>>(defaultExpandedKeys) }

    val allParentKeys = remember(roots) {
        val set = mutableSetOf<String>()
        fun collect(items: List<TocItem>, prefix: String) {
            items.forEachIndexed { idx, item ->
                val key = "$prefix/$idx:${item.title}"
                if (item.children.isNotEmpty()) {
                    set.add(key)
                    collect(item.children, key)
                }
            }
        }
        collect(roots, "r")
        set
    }

    data class FlatTocRow(
        val key: String,
        val item: TocItem,
        val depth: Int,
        val hasChildren: Boolean,
        val childCount: Int,
        val isExpanded: Boolean
    )

    val q = filterQuery.trim().lowercase()
    val rows = remember(roots, expandedKeys, q, reversed) {
        val out = mutableListOf<FlatTocRow>()
        fun countLeaves(item: TocItem): Int =
            if (item.children.isEmpty()) 1 else item.children.sumOf(::countLeaves)

        fun flatten(items: List<TocItem>, prefix: String, depth: Int) {
            val ordered = if (reversed) items.asReversed() else items
            ordered.forEachIndexed { idx, item ->
                val origIdx = if (reversed) items.lastIndex - idx else idx
                val key = "$prefix/$origIdx:${item.title}"
                val hasKids = item.children.isNotEmpty()
                val matchesSelf = q.isEmpty() || item.title.lowercase().contains(q)
                val isExp = q.isNotEmpty() || expandedKeys.contains(key)
                if (q.isEmpty()) {
                    out.add(FlatTocRow(key, item, depth, hasKids, countLeaves(item), isExp))
                    if (hasKids && isExp) flatten(item.children, key, depth + 1)
                } else {
                    if (matchesSelf) {
                        out.add(FlatTocRow(key, item, depth, hasKids, countLeaves(item), true))
                    }
                    if (hasKids) flatten(item.children, key, depth + 1)
                }
            }
        }
        flatten(roots, "r", 0)
        out
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 顶部快捷操作条：搜索 + 展开/收起 + 倒序 + 定位当前章
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = { Text("搜目录...", style = MaterialTheme.typography.labelMedium) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
            )
            if (allParentKeys.isNotEmpty()) {
                val allOpen = expandedKeys.size >= allParentKeys.size
                IconButton(
                    onClick = {
                        expandedKeys = if (allOpen) emptySet() else allParentKeys
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (allOpen) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore,
                        contentDescription = "全部展开/收起",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            IconButton(
                onClick = { reversed = !reversed },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.SwapVert,
                    contentDescription = "正/倒序",
                    tint = if (reversed) palette.accent else palette.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = {
                    val idx = rows.indexOfFirst { it.item.chapterIndex == currentChapterIndex && !it.hasChildren }
                        .takeIf { it >= 0 } ?: rows.indexOfFirst { it.item.chapterIndex == currentChapterIndex }
                    if (idx >= 0) {
                        scope.launch { listState.animateScrollToItem(idx) }
                    }
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.MyLocation,
                    contentDescription = "定位当前章",
                    tint = palette.accent,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        HorizontalDivider(color = palette.divider.copy(alpha = 0.55f))

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 6.dp)
        ) {
            items(rows, key = { it.key }) { row ->
                val isCurrent = row.item.chapterIndex == currentChapterIndex
                if (row.hasChildren) {
                    // 可折叠分卷/分册玻璃卡片头
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceVariant.copy(alpha = 0.65f))
                            .clickable {
                                expandedKeys = if (expandedKeys.contains(row.key)) {
                                    expandedKeys - row.key
                                } else {
                                    expandedKeys + row.key
                                }
                            }
                            .padding(start = (12 + row.depth * 14).dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (row.isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = row.item.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.accent.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${row.childCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onJumpToChapter(row.item.chapterIndex, 0) }
                            .background(if (isCurrent) palette.accent.copy(alpha = 0.10f) else Color.Transparent)
                            .padding(start = (18 + row.depth * 16).dp, end = 16.dp, top = 11.dp, bottom = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isOnlineBook) {
                            val isCached = row.item.chapterIndex in cachedChapterIndices
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isCached) Color(0xFF4CAF70) else palette.divider)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = row.item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isCurrent) palette.accent else palette.textPrimary,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (isCurrent) {
                            Text("当前", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                        }
                    }
                    HorizontalDivider(color = palette.divider.copy(alpha = 0.35f), modifier = Modifier.padding(start = (18 + row.depth * 16).dp))
                }
            }
        }
    }
}
