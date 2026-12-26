package com.luminaread.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.luminaSelectionPop
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.BuildConfig
import com.luminaread.app.LuminaApp
import com.luminaread.app.core.ai.AiProfileCodec
import com.luminaread.app.core.ai.AiProviderProfile
import com.luminaread.app.core.epub.ImportDiagnostics
import com.luminaread.app.core.model.DictLookupResult
import com.luminaread.app.core.tts.ExternalTtsPresetTemplate
import com.luminaread.app.core.tts.SystemTtsEngineInfo
import com.luminaread.app.core.tts.SystemTtsVoiceInfo
import com.luminaread.app.data.prefs.CustomFontEntry
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.PageTurnEffect
import com.luminaread.app.data.prefs.PaperTextureType
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ReaderPreferencesState
import com.luminaread.app.data.prefs.ShelfDensity
import com.luminaread.app.data.prefs.StatusBarMode
import com.luminaread.app.data.prefs.TapZoneScheme
import com.luminaread.app.data.prefs.TtsEngineType
import com.luminaread.app.ui.adaptive.LocalAdaptiveContentInsets
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.rememberScrollSettledGuard
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.FloatingGlassHeaderScaffold
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalBottomBarClearance
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.reader.TtsCustomProfileDialogs
import com.luminaread.app.ui.reader.decodeCustomTtsProfiles
import com.luminaread.app.ui.theme.AccentPresets
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * LuminaRead v1.8.0 统一设置页：
 * - 五大清晰分类（外观 / 阅读 / 听书 / 伴读 / 系统），手机端一屏排开无横滑截断；
 * - 液态玻璃折射预览卡按需置于「外观」内，不再霸占手机首屏；
 * - 防误触：滚动停止冷却锁 + 水平意图锁滑动条（松手落盘 DataStore）+ 精确 −/+ 步进按钮；
 * - 听书设置严格随引擎自洽显隐，内置漫画默认阅读偏好。
 */
private enum class SettingsCategory(
    val title: String,
    val icon: ImageVector
) {
    APPEARANCE("外观", Icons.Outlined.Palette),
    READING("阅读", Icons.AutoMirrored.Outlined.MenuBook),
    TTS("听书", Icons.Outlined.Headphones),
    AI_COMPANION("伴读", Icons.Outlined.AutoAwesome),
    SYSTEM("系统", Icons.Outlined.CloudSync)
}

@Composable
fun SettingsScreen(
    prefState: ReaderPreferencesState,
    onShowMessage: (String) -> Unit,
    initialCategoryName: String? = null,
    onCategoryChanged: (String) -> Unit = {},
    getCategoryScroll: (String) -> Pair<Int, Int> = { 0 to 0 },
    saveCategoryScroll: (String, Int, Int) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current
    val scope = rememberCoroutineScope()
    val app = remember(context) { context.applicationContext as LuminaApp }
    val prefs = app.container.readerPreferences
    val config = prefState.globalConfig

    var selectedCategory by remember {
        mutableStateOf(
            SettingsCategory.entries.firstOrNull { it.name == initialCategoryName }
                ?: SettingsCategory.APPEARANCE
        )
    }
    LaunchedEffect(selectedCategory) {
        onCategoryChanged(selectedCategory.name)
    }
    val updateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit = remember {
        { transform -> scope.launch { prefs.updateGlobalConfig(transform) } }
    }

    val onImportFont: (Uri) -> Unit = { uri ->
        scope.launch {
            FontCatalog.importFontFromUri(context, uri).onSuccess { entry ->
                prefs.addCustomFont(entry)
                prefs.updateGlobalConfig { it.copy(fontId = entry.id) }
                onShowMessage("已应用「${entry.name}」")
            }.onFailure { err ->
                onShowMessage("导入失败：${err.message}")
            }
        }
    }
    val onRemoveFont: (CustomFontEntry) -> Unit = { entry ->
        scope.launch {
            prefs.removeCustomFont(entry.id)
            FontCatalog.deleteCustomFontFile(entry)
            if (config.fontId == entry.id) {
                prefs.updateGlobalConfig { it.copy(fontId = FontCatalog.SYSTEM_SERIF_ID) }
            }
            onShowMessage("已删除「${entry.name}」")
        }
    }

    val adaptiveInsets = LocalAdaptiveContentInsets.current
    val startPad = adaptiveInsets.contentStart
    val endPad = adaptiveInsets.contentEnd
    val bottomClearance = LocalBottomBarClearance.current
    val animMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)

    Box(modifier = modifier.fillMaxSize()) {
        if (layout.isExpanded) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = startPad, end = endPad, top = adaptiveInsets.topInset + 14.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                GlassSurface(
                    tier = GlassTier.CHROME,
                    modifier = Modifier
                        .width(layout.settingsDualPaneNavWidthDp)
                        .fillMaxHeight()
                ) {
                    val itemH = 44.dp
                    val itemGap = 6.dp
                    val selectedIdx = SettingsCategory.entries.indexOf(selectedCategory).coerceAtLeast(0)
                    val indicatorYState = animateDpAsState(
                        targetValue = (itemH + itemGap) * selectedIdx,
                        animationSpec = LuminaMotion.detentSpring(config),
                        label = "settings_nav_slide_y"
                    )
                    val sideNavGlaze = remember(palette.accent, palette.textPrimary, palette.isDark, config) {
                        AccentGlazeTokens.navigation(palette.accent, palette.textPrimary, palette.isDark, config)
                    }
                    val sideColorSpec = LuminaMotion.colorSpec(140, config)
                    val sideItemShape = remember(config.cornerRadiusStyle) {
                        luminaShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle))
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(0, indicatorYState.value.roundToPx()) }
                                .fillMaxWidth()
                                .height(itemH)
                                .then(
                                    if (sideNavGlaze.shadowElevation > 0.dp) {
                                        Modifier.shadow(
                                            elevation = sideNavGlaze.shadowElevation,
                                            shape = sideItemShape,
                                            clip = false,
                                            ambientColor = sideNavGlaze.ambientShadowColor,
                                            spotColor = sideNavGlaze.spotShadowColor
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clip(sideItemShape)
                                .background(sideNavGlaze.fillBrush, sideItemShape)
                                .background(sideNavGlaze.specularBrush, sideItemShape)
                                .border(
                                    width = 0.8.dp,
                                    brush = sideNavGlaze.borderBrush,
                                    shape = sideItemShape
                                )
                        )
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(itemGap)
                        ) {
                            SettingsCategory.entries.forEach { cat ->
                                val selected = selectedCategory == cat
                                val itemTint by animateColorAsState(
                                    targetValue = if (selected) sideNavGlaze.contentColor else palette.textSecondary,
                                    animationSpec = sideColorSpec,
                                    label = "settings_nav_tint"
                                )
                                val itemTextColor by animateColorAsState(
                                    targetValue = if (selected) sideNavGlaze.contentColor else palette.textPrimary,
                                    animationSpec = sideColorSpec,
                                    label = "settings_nav_text"
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(itemH)
                                        .clip(sideItemShape)
                                        .luminaPressable { selectedCategory = cat }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = cat.icon,
                                        contentDescription = null,
                                        tint = itemTint,
                                        modifier = Modifier
                                            .size(19.dp)
                                            .luminaSelectionPop(selected)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = cat.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = itemTextColor
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedContent(
                    targetState = selectedCategory,
                    transitionSpec = {
                        if (LuminaMotion.isMotionDisabled(config) || animMs <= 0) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            val sign = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                            (slideInVertically(tween(animMs, easing = LuminaMotion.StandardEasing)) { sign * 24 } +
                                fadeIn(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)))
                                .togetherWith(
                                    slideOutVertically(tween(animMs, easing = LuminaMotion.StandardEasing)) { -sign * 20 } +
                                        fadeOut(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config))
                                )
                        }
                    },
                    label = "settings_pane",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) { cat ->
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        SettingsCategoryPane(
                            category = cat,
                            config = config,
                            customFonts = prefState.customFonts,
                            contentPadding = PaddingValues(bottom = bottomClearance.coerceAtLeast(36.dp)),
                            initialScroll = getCategoryScroll(cat.name),
                            onSaveScroll = { i, o -> saveCategoryScroll(cat.name, i, o) },
                            onUpdateGlobal = updateGlobal,
                            onImportFont = onImportFont,
                            onRemoveFont = onRemoveFont,
                            onShowMessage = onShowMessage,
                            modifier = Modifier
                                .fillMaxHeight()
                                .widthIn(max = 760.dp)
                        )
                    }
                }
            }
        } else {
            val categoryOptions = remember { SettingsCategory.entries.map { it to it.title } }
            FloatingGlassHeaderScaffold(
                defaultHeaderHeight = 104.dp,
                headerHorizontalStart = startPad,
                headerHorizontalEnd = endPad,
                headerTopPadding = 6.dp,
                extraTopClearance = 8.dp,
                scrollResetKey = selectedCategory,
                headerContent = { headerBackdrop ->
                    GlassSurface(
                        tier = GlassTier.CHROME,
                        backdrop = headerBackdrop,
                        scrollAdaptive = true,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "设置",
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 24.sp,
                                        lineHeight = 28.sp,
                                        letterSpacing = (-0.3).sp
                                    ),
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary.copy(alpha = 0.78f)
                                )
                            }

                            GlassSegmentedControl(
                                options = categoryOptions,
                                selected = selectedCategory,
                                onSelect = { selectedCategory = it },
                                height = 38.dp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                },
                bodyContent = { topHeaderClearance ->
                    AnimatedContent(
                        targetState = selectedCategory,
                        transitionSpec = {
                            if (LuminaMotion.isMotionDisabled(config) || animMs <= 0) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                val sign = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                (slideInHorizontally(tween(animMs, easing = LuminaMotion.StandardEasing)) { sign * 32 } +
                                    fadeIn(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)))
                                    .togetherWith(
                                        slideOutHorizontally(tween(animMs, easing = LuminaMotion.StandardEasing)) { -sign * 24 } +
                                            fadeOut(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config))
                                    )
                            }
                        },
                        label = "settings_mobile_pane",
                        modifier = Modifier.fillMaxSize()
                    ) { cat ->
                        SettingsCategoryPane(
                            category = cat,
                            config = config,
                            customFonts = prefState.customFonts,
                            contentPadding = PaddingValues(
                                start = startPad,
                                end = endPad,
                                top = topHeaderClearance,
                                bottom = bottomClearance
                            ),
                            headerHorizontalPadding = startPad to endPad,
                            initialScroll = getCategoryScroll(cat.name),
                            onSaveScroll = { i, o -> saveCategoryScroll(cat.name, i, o) },
                            onUpdateGlobal = updateGlobal,
                            onImportFont = onImportFont,
                            onRemoveFont = onRemoveFont,
                            onShowMessage = onShowMessage
                        )
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SettingsCategoryPane(
    category: SettingsCategory,
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    contentPadding: PaddingValues,
    headerHorizontalPadding: Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> = 0.dp to 0.dp,
    initialScroll: Pair<Int, Int> = 0 to 0,
    onSaveScroll: (Int, Int) -> Unit = { _, _ -> },
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onImportFont: (Uri) -> Unit,
    onRemoveFont: (CustomFontEntry) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val services = remember(context) { AppServices.get(context) }
    val ttsManager = services.ttsManager
    val prefetchStrategy = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = 3) }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialScroll.first,
        initialFirstVisibleItemScrollOffset = initialScroll.second,
        prefetchStrategy = prefetchStrategy
    )
    androidx.compose.runtime.DisposableEffect(category, listState) {
        onDispose {
            onSaveScroll(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
    }
    val canInteract = rememberScrollSettledGuard(listState)
    val scope = rememberCoroutineScope()
    val isCompact = LocalWindowLayoutState.current.isCompact

    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onUpdateGlobal { it.copy(appWallpaperUri = uri.toString()) }
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportFont(uri)
    }
    val aiAvatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                importAiAvatarFromUri(context, uri).onSuccess { savedPath ->
                    onUpdateGlobal { it.copy(aiCompanionAvatarPath = savedPath) }
                    onShowMessage("已更新伴读头像")
                }.onFailure { err ->
                    onShowMessage("头像导入失败：${err.message}")
                }
            }
        }
    }

    // TTS tab state
    var systemEngines by remember { mutableStateOf<List<SystemTtsEngineInfo>>(emptyList()) }
    var systemVoices by remember { mutableStateOf<List<SystemTtsVoiceInfo>>(emptyList()) }
    var previewingTtsKey by remember { mutableStateOf<String?>(null) }
    var showAddTtsDialog by remember { mutableStateOf(false) }
    var pendingTtsTemplate by remember { mutableStateOf<ExternalTtsPresetTemplate?>(null) }
    var showImportTtsDialog by remember { mutableStateOf(false) }
    var isTestingTtsProfile by remember { mutableStateOf(false) }
    val customTtsProfiles = remember(config.ttsCustomProfilesJson) {
        decodeCustomTtsProfiles(config.ttsCustomProfilesJson)
    }
    // AI Companion tab state
    val aiProfiles = remember(config.aiProfilesJson) {
        AiProfileCodec.decodeProfiles(config.aiProfilesJson)
    }
    var showAiProfileDialog by remember { mutableStateOf(false) }
    var editingAiProfile by remember { mutableStateOf<AiProviderProfile?>(null) }
    val applyTtsConfig: (ReaderConfig) -> Unit = remember(onUpdateGlobal, ttsManager) {
        { next ->
            onUpdateGlobal { next }
            ttsManager.updateConfig(next)
        }
    }

    LaunchedEffect(category, config.ttsEngineType, config.ttsSystemEnginePkg) {
        if (category == SettingsCategory.TTS && config.ttsEngineType == TtsEngineType.SYSTEM_LOCAL) {
            systemEngines = ttsManager.listSystemEngines()
            systemVoices = runCatching { ttsManager.listSystemVoices(config.ttsSystemEnginePkg) }.getOrDefault(emptyList())
        }
    }

    // System tab state lifted outside LazyColumn so collapsed cards stay zero-cost
    val importEntries by ImportDiagnostics.entriesFlow.collectAsStateWithLifecycle()
    var dictReady by remember { mutableStateOf(services.offlineDictManager.isReady()) }
    var testQuery by remember { mutableStateOf("") }
    var isTestingDict by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<DictLookupResult?>(null) }
    var testError by remember { mutableStateOf<String?>(null) }
    var booksBytes by remember { mutableLongStateOf(0L) }
    var legacyVoiceBytes by remember { mutableLongStateOf(0L) }
    var cacheBytes by remember { mutableLongStateOf(0L) }
    var storageRefreshKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(category, storageRefreshKey) {
        if (category == SettingsCategory.SYSTEM) {
            withContext(Dispatchers.IO) {
                val booksRoot = File(context.filesDir, "books")
                val comicCacheBytes = booksRoot.listFiles()
                    ?.sumOf { dir -> folderSize(File(dir, "comic_cache")) } ?: 0L
                val totalBooksBytes = folderSize(booksRoot)
                booksBytes = (totalBooksBytes - comicCacheBytes).coerceAtLeast(0L)
                legacyVoiceBytes = folderSize(File(context.filesDir, "sherpa_tts"))
                cacheBytes = folderSize(context.cacheDir) + comicCacheBytes
            }
        }
    }

    var glassPreviewConfig by remember(config) { mutableStateOf(config) }

    // 5 大分类手风琴零闪现零跳变单展聚焦状态（v3.2.7）：
    // 「先柔滑滚顶、离屏静默收旧」协议：展开下方新组时暂留上方旧组不动，仅执行唯一一次平滑滚顶，
    // 等旧组完全滑出视口顶部后再在同帧静默收旧并锚定新组于 index 0，0px 跳动、0 闪现、0 重测掉帧！
    var expandedAppearanceGroup by rememberSaveable { mutableStateOf<String?>("appearance_theme") }
    var expandedReadingGroup by rememberSaveable { mutableStateOf<String?>("reading_typo") }
    var expandedTtsGroup by rememberSaveable { mutableStateOf<String?>("tts_engine_group") }
    var expandedAiGroup by rememberSaveable { mutableStateOf<String?>("ai_identity_model") }
    var expandedSystemGroup by rememberSaveable { mutableStateOf<String?>("sys_storage_about") }

    var keepAboveDuringScrollKey by remember(category) { mutableStateOf<String?>(null) }
    var pendingScrollHeaderIndex by remember(category) { mutableIntStateOf(-1) }
    var pendingCollapsedHeaderIndex by remember(category) { mutableIntStateOf(-1) }
    var scrollTriggerSeq by remember(category) { mutableIntStateOf(0) }

    val categoryGroupMetas = remember(category) {
        when (category) {
            SettingsCategory.APPEARANCE -> listOf(
                SettingsAccordionGroupMeta("appearance_theme", childCardCount = 4),
                SettingsAccordionGroupMeta("appearance_glass", childCardCount = 4),
                SettingsAccordionGroupMeta("appearance_motion_shelf", childCardCount = 2)
            )
            SettingsCategory.READING -> listOf(
                SettingsAccordionGroupMeta("reading_typo", childCardCount = 3),
                SettingsAccordionGroupMeta("reading_purify", childCardCount = 1),
                SettingsAccordionGroupMeta("reading_control", childCardCount = 1),
                SettingsAccordionGroupMeta("reading_comic", childCardCount = 1)
            )
            SettingsCategory.TTS -> listOf(
                SettingsAccordionGroupMeta("tts_engine_group", childCardCount = 1),
                SettingsAccordionGroupMeta("tts_params_group", childCardCount = 1)
            )
            SettingsCategory.AI_COMPANION -> listOf(
                SettingsAccordionGroupMeta("ai_identity_model", childCardCount = 1),
                SettingsAccordionGroupMeta("ai_persona_token", childCardCount = 1)
            )
            SettingsCategory.SYSTEM -> listOf(
                SettingsAccordionGroupMeta("sys_storage_about", childCardCount = 1),
                SettingsAccordionGroupMeta("sys_cloud_sync", childCardCount = 1),
                SettingsAccordionGroupMeta("sys_dict_logs", childCardCount = 2)
            )
        }
    }

    LaunchedEffect(scrollTriggerSeq) {
        val targetHeaderLazyIdx = pendingScrollHeaderIndex
        val collapsedHeaderLazyIdx = pendingCollapsedHeaderIndex
        if (scrollTriggerSeq <= 0 || targetHeaderLazyIdx < 0) return@LaunchedEffect
        val aboveKey = keepAboveDuringScrollKey
        if (LuminaMotion.isMotionDisabled(config)) {
            keepAboveDuringScrollKey = null
            listState.scrollToItem(collapsedHeaderLazyIdx.coerceAtLeast(0), 0)
        } else {
            androidx.compose.runtime.withFrameNanos {}
            listState.animateScrollToItem(targetHeaderLazyIdx, 0)
            if (aboveKey != null) {
                keepAboveDuringScrollKey = null
                androidx.compose.runtime.withFrameNanos {}
                listState.scrollToItem(collapsedHeaderLazyIdx.coerceAtLeast(0), 0)
            }
        }
    }

    val toggleCategoryGroup: (current: String?, groupKey: String, groupOrder: Int, assign: (String?) -> Unit) -> Unit =
        { current, groupKey, groupOrder, assign ->
            if (current == groupKey) {
                keepAboveDuringScrollKey = null
                assign(null)
            } else {
                val prevOrder = current?.let { key -> categoryGroupMetas.indexOfFirst { it.groupKey == key } } ?: -1
                val keepAbove = if (current != null && prevOrder in 0 until groupOrder) current else null
                keepAboveDuringScrollKey = keepAbove
                assign(groupKey)
                val expandedDuringScroll = buildSet {
                    add(groupKey)
                    if (keepAbove != null) add(keepAbove)
                }
                pendingScrollHeaderIndex = computeAccordionHeaderLazyIndex(
                    groups = categoryGroupMetas,
                    targetGroupKey = groupKey,
                    expandedKeys = expandedDuringScroll
                )
                pendingCollapsedHeaderIndex = computeAccordionHeaderLazyIndex(
                    groups = categoryGroupMetas,
                    targetGroupKey = groupKey,
                    expandedKeys = setOf(groupKey)
                )
                scrollTriggerSeq++
            }
        }

    fun isGroupExpanded(activeKey: String?, groupKey: String): Boolean =
        activeKey == groupKey || keepAboveDuringScrollKey == groupKey

    Column(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (category) {
                SettingsCategory.APPEARANCE -> {
                    val themeName = if (config.themeId == ReaderThemes.CUSTOM_THEME_ID) "自定义" else ReaderThemes.byId(config.themeId).name
                    val currentPaletteIsDark = ReaderThemes.resolve(config).isDark
                    val effectiveAccentId = if (config.separateDayNightAccent) {
                        if (currentPaletteIsDark) config.darkAccentPresetId else config.lightAccentPresetId
                    } else {
                        config.accentPresetId
                    }
                    val accentName = if (config.customAccentColorHex != null) {
                        "自定义色"
                    } else {
                        AccentPresets.findById(effectiveAccentId)?.name ?: "跟随主题"
                    }
                    val paperLabel = when (config.paperTexture) {
                        PaperTextureType.NONE -> "纯色无纹"
                        PaperTextureType.RICE_PAPER -> "宣纸"
                        PaperTextureType.COTTON -> "棉纸"
                        PaperTextureType.NEWSPRINT -> "新闻纸"
                        PaperTextureType.LINEN -> "亚麻"
                    }
                    settingsAccordionGroupCards(
                        groupKey = "appearance_theme",
                        title = "视觉主题",
                        summary = "$themeName · $accentName · $paperLabel",
                        icon = Icons.Outlined.Palette,
                        expanded = isGroupExpanded(expandedAppearanceGroup, "appearance_theme"),
                        first = true,
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedAppearanceGroup, "appearance_theme", 0) {
                                expandedAppearanceGroup = it
                            }
                        }
                    ) {
                        card("atelier_presets", "settings_atelier_row") {
                            AppearanceAtelierRowCard(
                                config = config,
                                canInteract = canInteract,
                                onApplyAtelierPreset = { preset ->
                                    glassPreviewConfig = preset.applyTo(glassPreviewConfig)
                                    onUpdateGlobal(preset.applyTo)
                                    onShowMessage("已应用「${preset.name}」风格")
                                }
                            )
                        }
                        card("theme_accent", "settings_theme_accent") {
                            AppearanceThemeAndAccentCard(
                                config = config,
                                isCompact = isCompact,
                                canInteract = canInteract,
                                onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                onUpdateGlobal = onUpdateGlobal
                            )
                        }
                        card("paper_wallpaper", "settings_paper_wallpaper") {
                            AppearancePaperAndWallpaperCard(
                                config = config,
                                canInteract = canInteract,
                                onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                onUpdateGlobal = onUpdateGlobal,
                                onPickWallpaper = { wallpaperPicker.launch(arrayOf("image/*")) }
                            )
                        }
                        card("hsl_picker", "settings_collapsible_card") {
                            AppearanceHslColorPickerCard(
                                config = config,
                                canInteract = canInteract,
                                onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                onUpdateGlobal = onUpdateGlobal
                            )
                        }
                    }

                    val glassSummary = if (config.eInkFastMode) {
                        "极速 / 墨水屏模式已开启"
                    } else {
                        val activeGlassId = com.luminaread.app.data.prefs.GlassPresetProfiles.resolveActivePresetId(config)
                        val modeLabel = com.luminaread.app.data.prefs.GlassPresetProfiles.labelFor(activeGlassId)
                        if (config.glassMode == GlassMode.PURE_PAPER) {
                            "$modeLabel · ${if (config.ambientGlowEnabled) "光晕开" else "光晕关"}"
                        } else {
                            "$modeLabel · ${if (config.glassLensEnabled) "透镜开" else "透镜关"} · ${if (config.ambientGlowEnabled) "光晕开" else "光晕关"}"
                        }
                    }
                    settingsAccordionGroupCards(
                        groupKey = "appearance_glass",
                        title = "液态玻璃",
                        summary = glassSummary,
                        icon = Icons.Outlined.BlurOn,
                        expanded = isGroupExpanded(expandedAppearanceGroup, "appearance_glass"),
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedAppearanceGroup, "appearance_glass", 1) {
                                expandedAppearanceGroup = it
                            }
                        }
                    ) {
                        card("glass_preview", "settings_glass_preview") {
                            GlassRefractionPreviewCard(config = glassPreviewConfig)
                        }
                        card("glass_control_style", "settings_card") {
                            LiquidGlassControlStyleCard(
                                config = config,
                                canInteract = canInteract,
                                onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                onUpdateGlobal = onUpdateGlobal
                            )
                        }
                        card("glass_material_glow", "settings_glass_params") {
                            LiquidGlassMaterialAndGlowCard(
                                config = config,
                                canInteract = canInteract,
                                onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                onUpdateGlobal = onUpdateGlobal,
                                onShowMessage = onShowMessage
                            )
                        }
                        card("glass_eink", "settings_card") {
                            LiquidGlassEInkModeCard(
                                config = config,
                                canInteract = canInteract,
                                onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                onUpdateGlobal = onUpdateGlobal
                            )
                        }
                    }

                    val motionLabel = when (config.motionStyle) {
                        MotionStyle.OFF -> "无动效"
                        MotionStyle.STANDARD -> "克制标准"
                        MotionStyle.FLUID -> "流体弹性"
                    }
                    val densityLabel = when (config.shelfDensity) {
                        ShelfDensity.COMPACT -> "紧凑书架"
                        ShelfDensity.COMFORTABLE -> "舒适书架"
                        ShelfDensity.SPACIOUS -> "宽松书架"
                    }
                    settingsAccordionGroupCards(
                        groupKey = "appearance_motion_shelf",
                        title = "动效与书架",
                        summary = "$motionLabel · ${config.shelfLayoutStyle.label} · $densityLabel",
                        icon = Icons.Outlined.Animation,
                        expanded = isGroupExpanded(expandedAppearanceGroup, "appearance_motion_shelf"),
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedAppearanceGroup, "appearance_motion_shelf", 2) {
                                expandedAppearanceGroup = it
                            }
                        }
                    ) {
                        card("motion_fluid", "settings_card") {
                            MotionFluidSettingsCard(
                                config = config,
                                canInteract = canInteract,
                                onUpdateGlobal = onUpdateGlobal
                            )
                        }
                        card("shelf_showcase", "settings_card") {
                            ShelfShowcaseSettingsCard(
                                config = config,
                                canInteract = canInteract,
                                onUpdateGlobal = onUpdateGlobal
                            )
                        }
                    }
                }

                SettingsCategory.READING -> {
                    val turnLabel = when (config.pageTurnEffect) {
                        PageTurnEffect.CURL -> "仿真翻页"
                        PageTurnEffect.COVER -> "覆盖翻页"
                        PageTurnEffect.SLIDE -> "平移翻页"
                        PageTurnEffect.FADE -> "淡入翻页"
                        PageTurnEffect.NONE -> "瞬切"
                    }
                    settingsAccordionGroupCards(
                        groupKey = "reading_typo",
                        title = "小说排版与字体",
                        summary = "${String.format(Locale.US, "%.0f", config.fontSizeSp)}sp · ${String.format(Locale.US, "%.1f", config.lineHeightMultiplier)}x · $turnLabel",
                        icon = Icons.AutoMirrored.Outlined.MenuBook,
                        expanded = isGroupExpanded(expandedReadingGroup, "reading_typo"),
                        first = true,
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedReadingGroup, "reading_typo", 0) {
                                expandedReadingGroup = it
                            }
                        }
                    ) {
                        card("typo_layout", "settings_card") {
                            TypographyLayoutAndTurnCard(
                                config = config,
                                canInteract = canInteract,
                                onUpdateGlobal = onUpdateGlobal
                            )
                        }
                        card("typo_fonts", "settings_collapsible_card") {
                            TypographyFontsCollapsibleCard(
                                context = context,
                                config = config,
                                customFonts = customFonts,
                                canInteract = canInteract,
                                onUpdateGlobal = onUpdateGlobal,
                                onImportFontClick = { fontPicker.launch(arrayOf("*/*")) },
                                onRemoveFont = onRemoveFont
                            )
                        }
                        card("typo_text_screen", "settings_card") {
                            TypographyTextAndScreenCard(
                                config = config,
                                canInteract = canInteract,
                                onUpdateGlobal = onUpdateGlobal
                            )
                        }
                    }

                    settingsAccordionGroup(
                        groupKey = "reading_purify",
                        title = "净化、分段与 9 宫格手势",
                        summary = "${config.textLayoutPreset.label} · ${if (config.textPurifyEnabled) "净化开" else "净化关"} · ${if (config.useCustomTapGrid) "自定义热区" else "默认热区"}",
                        icon = Icons.Outlined.AutoFixHigh,
                        expanded = isGroupExpanded(expandedReadingGroup, "reading_purify"),
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedReadingGroup, "reading_purify", 1) {
                                expandedReadingGroup = it
                            }
                        }
                    ) {
                        PurifyAndGestureSectionContent(
                            config = config,
                            canInteract = canInteract,
                            onUpdateGlobal = onUpdateGlobal
                        )
                    }

                    val tapLabel = when (config.tapZoneScheme) {
                        TapZoneScheme.STANDARD_THREE_COL -> "标准三区"
                        TapZoneScheme.LEFT_HAND -> "左手模式"
                        TapZoneScheme.RIGHT_HAND -> "右手模式"
                        TapZoneScheme.EDGE_ONLY -> "仅边缘"
                    }
                    val statusLabel = when (config.statusBarMode) {
                        StatusBarMode.HIDE_IN_READER -> "阅读隐藏"
                        StatusBarMode.ALWAYS_HIDE -> "全屏沉浸"
                        StatusBarMode.ALWAYS_SHOW -> "始终显示"
                    }
                    settingsAccordionGroup(
                        groupKey = "reading_control",
                        title = "操控与屏幕",
                        summary = "$tapLabel · ${if (config.volumeKeyTurnPage) "音量翻页开" else "触控翻页"} · $statusLabel",
                        icon = Icons.Outlined.TouchApp,
                        expanded = isGroupExpanded(expandedReadingGroup, "reading_control"),
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedReadingGroup, "reading_control", 2) {
                                expandedReadingGroup = it
                            }
                        }
                    ) {
                        ReadingInteractionSectionContent(
                            config = config,
                            canInteract = canInteract,
                            onUpdateGlobal = onUpdateGlobal
                        )
                    }

                    val comicModeLabel = when (config.comicReadingMode) {
                        "PAGED_LTR" -> "左→右单页"
                        "PAGED_RTL" -> "日漫右→左"
                        else -> "条漫模式"
                    }
                    settingsAccordionGroup(
                        groupKey = "reading_comic",
                        title = "漫画阅读",
                        summary = "$comicModeLabel · ${if (config.comicDoublePageOnTablet) "平板双页开" else "单页"}",
                        icon = Icons.Outlined.ViewCarousel,
                        expanded = isGroupExpanded(expandedReadingGroup, "reading_comic"),
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedReadingGroup, "reading_comic", 3) {
                                expandedReadingGroup = it
                            }
                        }
                    ) {
                        ComicSettingsSectionContent(
                            config = config,
                            canInteract = canInteract,
                            onUpdateGlobal = onUpdateGlobal
                        )
                    }
                }

                SettingsCategory.TTS -> {
                    val ttsEngineSummary = when (config.ttsEngineType) {
                        TtsEngineType.EDGE_NEURAL -> "免费微软神经 · ${if (config.ttsEdgeHighQuality) "96k 高清" else "48k 省流"}"
                        TtsEngineType.SYSTEM_LOCAL -> "系统本地引擎"
                        TtsEngineType.CUSTOM_HTTP -> "外置自定义接口（${customTtsProfiles.size} 项）"
                    }
                    settingsAccordionGroup(
                        groupKey = "tts_engine_group",
                        title = "朗读引擎与音色",
                        summary = ttsEngineSummary,
                        icon = Icons.Outlined.Headphones,
                        expanded = isGroupExpanded(expandedTtsGroup, "tts_engine_group"),
                        first = true,
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedTtsGroup, "tts_engine_group", 0) {
                                expandedTtsGroup = it
                            }
                        }
                    ) {
                        TtsSettingsSectionContent(
                            config = config,
                            ttsManager = ttsManager,
                            systemEngines = systemEngines,
                            systemVoices = systemVoices,
                            customProfiles = customTtsProfiles,
                            previewingKey = previewingTtsKey,
                            isTestingProfile = isTestingTtsProfile,
                            canInteract = canInteract,
                            onPreviewKeyChange = { previewingTtsKey = it },
                            onApplyConfig = applyTtsConfig,
                            onUpdateGlobal = onUpdateGlobal,
                            onTestProfile = { profile ->
                                scope.launch {
                                    isTestingTtsProfile = true
                                    val res = ttsManager.testCustomProfile(profile, "你好，这是 LuminaRead 试听语音。", config.ttsSpeechRate, config.ttsPitch)
                                    isTestingTtsProfile = false
                                    res.onSuccess { onShowMessage("试听成功") }
                                        .onFailure { onShowMessage("试听失败：${it.message}") }
                                }
                            },
                            onOpenAddDialog = { tpl ->
                                pendingTtsTemplate = tpl
                                showAddTtsDialog = true
                            },
                            onOpenImportDialog = { showImportTtsDialog = true },
                            onShowMessage = onShowMessage
                        )
                    }

                    settingsAccordionGroup(
                        groupKey = "tts_params_group",
                        title = "播报参数与交互",
                        summary = "语速 ${String.format(Locale.US, "%.2fx", config.ttsSpeechRate)} · 音调 ${String.format(Locale.US, "%.2fx", config.ttsPitch)} · ${if (config.ttsTapToJumpEnabled) "点字跳读开" else "点字跳读关"}",
                        icon = Icons.Outlined.Tune,
                        expanded = isGroupExpanded(expandedTtsGroup, "tts_params_group"),
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedTtsGroup, "tts_params_group", 1) {
                                expandedTtsGroup = it
                            }
                        }
                    ) {
                        TtsPlaybackParamsSectionContent(
                            config = config,
                            canInteract = canInteract,
                            onApplyConfig = applyTtsConfig
                        )
                    }
                }

                SettingsCategory.AI_COMPANION -> {
                    val activeAiProfile = AiProfileCodec.resolveActiveProfile(aiProfiles, config.aiActiveProfileId)
                    val aiModelSummary = buildString {
                        append(config.aiCompanionName.ifBlank { "伴读" })
                        if (activeAiProfile != null) append(" · ${activeAiProfile.name}")
                        else append(" · 尚未配置模型")
                    }
                    settingsAccordionGroup(
                        groupKey = "ai_identity_model",
                        title = "伴读形象与模型",
                        summary = aiModelSummary,
                        icon = Icons.Outlined.AutoAwesome,
                        expanded = isGroupExpanded(expandedAiGroup, "ai_identity_model"),
                        first = true,
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedAiGroup, "ai_identity_model", 0) {
                                expandedAiGroup = it
                            }
                        }
                    ) {
                        AiCompanionSettingsContent(
                            config = config,
                            profiles = aiProfiles,
                            canInteract = canInteract,
                            onUpdateGlobal = onUpdateGlobal,
                            onPickAvatarClick = {
                                aiAvatarPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onResetAvatarClick = {
                                deleteAiAvatarFile(config.aiCompanionAvatarPath)
                                onUpdateGlobal { it.copy(aiCompanionAvatarPath = null) }
                                onShowMessage("已恢复默认头像")
                            },
                            onOpenAddProfile = {
                                editingAiProfile = null
                                showAiProfileDialog = true
                            },
                            onOpenEditProfile = { profile ->
                                editingAiProfile = profile
                                showAiProfileDialog = true
                            },
                            onDeleteProfile = { target ->
                                val updated = aiProfiles.filterNot { it.id == target.id }
                                val nextActive = if (config.aiActiveProfileId == target.id) {
                                    updated.firstOrNull()?.id.orEmpty()
                                } else {
                                    config.aiActiveProfileId
                                }
                                onUpdateGlobal {
                                    it.copy(
                                        aiProfilesJson = AiProfileCodec.encodeProfiles(updated),
                                        aiActiveProfileId = nextActive
                                    )
                                }
                                onShowMessage("已删除「${target.name}」")
                            },
                            onShowMessage = onShowMessage,
                            includeIdentityAndModel = true,
                            includePersonaAndToken = false
                        )
                    }

                    val personaLabel = AiProfileCodec.parsePersona(config.aiPersona).label
                    settingsAccordionGroup(
                        groupKey = "ai_persona_token",
                        title = "人设口吻与省 Token 策略",
                        summary = "$personaLabel · ${if (config.aiLocalRecallEnabled) "本地回忆开" else "本地回忆关"} · ${config.aiMaxHistoryTurns} 轮上下文",
                        icon = Icons.Outlined.Tune,
                        expanded = isGroupExpanded(expandedAiGroup, "ai_persona_token"),
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedAiGroup, "ai_persona_token", 1) {
                                expandedAiGroup = it
                            }
                        }
                    ) {
                        AiCompanionSettingsContent(
                            config = config,
                            profiles = aiProfiles,
                            canInteract = canInteract,
                            onUpdateGlobal = onUpdateGlobal,
                            onPickAvatarClick = {},
                            onResetAvatarClick = {},
                            onOpenAddProfile = {},
                            onOpenEditProfile = {},
                            onDeleteProfile = {},
                            onShowMessage = onShowMessage,
                            includeIdentityAndModel = false,
                            includePersonaAndToken = true
                        )
                    }
                }

                SettingsCategory.SYSTEM -> {
                    val storageSummary = "书库 ${formatBytes(booksBytes)} · 缓存 ${formatBytes(cacheBytes)} · v${BuildConfig.VERSION_NAME}"
                    settingsAccordionGroup(
                        groupKey = "sys_storage_about",
                        title = "存储与版本更新",
                        summary = storageSummary,
                        icon = Icons.Outlined.Storage,
                        expanded = isGroupExpanded(expandedSystemGroup, "sys_storage_about"),
                        first = true,
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedSystemGroup, "sys_storage_about", 0) {
                                expandedSystemGroup = it
                            }
                        }
                    ) {
                        SystemStorageAndAboutSectionContent(
                            booksBytes = booksBytes,
                            legacyVoiceBytes = legacyVoiceBytes,
                            cacheBytes = cacheBytes,
                            canInteract = canInteract,
                            onClearCache = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                                        File(context.filesDir, "books").listFiles()?.forEach { dir ->
                                            File(dir, "comic_cache").deleteRecursively()
                                        }
                                        File(context.filesDir, "sherpa_tts").deleteRecursively()
                                    }
                                    storageRefreshKey++
                                    onShowMessage("缓存、漫画离线图片与旧语音残留已清理")
                                }
                            },
                            onVacuumDatabase = {
                                scope.launch {
                                    onShowMessage("正在压缩整理数据库，请稍候…")
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching {
                                            (context.applicationContext as LuminaApp).container.database.vacuumAndOptimize(context)
                                        }
                                    }
                                    storageRefreshKey++
                                    result.onSuccess { (before, after) ->
                                        val saved = (before - after).coerceAtLeast(0L)
                                        onShowMessage("数据库已整理：${formatBytes(before)} → ${formatBytes(after)}（释放 ${formatBytes(saved)}）")
                                    }.onFailure { err ->
                                        onShowMessage("数据库整理失败：${err.message}")
                                    }
                                }
                            },
                            config = config,
                            onUpdateGlobal = onUpdateGlobal,
                            onShowMessage = onShowMessage
                        )
                    }

                    val syncProviderLabel = when (config.syncProvider) {
                        com.luminaread.app.core.sync.SyncProviderType.BAIDU_NETDISK.name -> "百度网盘"
                        com.luminaread.app.core.sync.SyncProviderType.WEBDAV.name -> if (config.webDavUrl.isNotBlank()) "WebDAV 已配置" else "WebDAV 未配置"
                        else -> "本地备份 / 未启用"
                    }
                    settingsAccordionGroup(
                        groupKey = "sys_cloud_sync",
                        title = "云同步与备份",
                        summary = syncProviderLabel,
                        icon = Icons.Outlined.CloudSync,
                        expanded = isGroupExpanded(expandedSystemGroup, "sys_cloud_sync"),
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedSystemGroup, "sys_cloud_sync", 1) {
                                expandedSystemGroup = it
                            }
                        }
                    ) {
                        CloudSyncSettingsContent(
                            config = config,
                            canInteract = canInteract,
                            onUpdateGlobal = onUpdateGlobal,
                            onShowMessage = onShowMessage
                        )
                    }

                    settingsAccordionGroupCards(
                        groupKey = "sys_dict_logs",
                        title = "离线词典与导入诊断",
                        summary = "${if (dictReady) "双词典已就绪" else "按需解压"} · ${importEntries.size}/20 条导入日志",
                        icon = Icons.Outlined.Translate,
                        expanded = isGroupExpanded(expandedSystemGroup, "sys_dict_logs"),
                        canInteract = canInteract,
                        onToggle = {
                            toggleCategoryGroup(expandedSystemGroup, "sys_dict_logs", 2) {
                                expandedSystemGroup = it
                            }
                        }
                    ) {
                        card("sys_dict", "settings_collapsible_card") {
                            SystemOfflineDictCard(
                                dictReady = dictReady,
                                testQuery = testQuery,
                                isTestingDict = isTestingDict,
                                testResult = testResult,
                                testError = testError,
                                canInteract = canInteract,
                                onTestQueryChange = { testQuery = it },
                                onRunDictTest = {
                                    val q = testQuery.trim()
                                    if (q.isNotEmpty()) {
                                        scope.launch {
                                            isTestingDict = true
                                            testError = null
                                            testResult = null
                                            val ready = withContext(Dispatchers.IO) { services.offlineDictManager.ensureReady() }
                                            dictReady = services.offlineDictManager.isReady()
                                            if (ready.isFailure) {
                                                testError = ready.exceptionOrNull()?.message ?: "加载失败"
                                            } else {
                                                val res = withContext(Dispatchers.IO) { services.offlineDictManager.lookup(q) }
                                                if (res == null) testError = "未找到「$q」" else testResult = res
                                            }
                                            isTestingDict = false
                                        }
                                    }
                                }
                            )
                        }
                        card("sys_logs", "settings_collapsible_card") {
                            SystemImportLogsCard(
                                importEntries = importEntries,
                                canInteract = canInteract,
                                onClearLogs = { ImportDiagnostics.clear() }
                            )
                        }
                    }
                }
            }
        }
    }

    TtsCustomProfileDialogs(
        showAddDialog = showAddTtsDialog,
        initialTemplate = pendingTtsTemplate,
        showImportDialog = showImportTtsDialog,
        customProfiles = customTtsProfiles,
        onUpdateGlobalConfig = onUpdateGlobal,
        onShowMessage = onShowMessage,
        onDismissAdd = {
            showAddTtsDialog = false
            pendingTtsTemplate = null
        },
        onDismissImport = { showImportTtsDialog = false }
    )

    if (showAiProfileDialog) {
        AiProfileEditorDialog(
            initialProfile = editingAiProfile,
            aiClient = services.aiClient,
            onSave = { saved ->
                val updated = aiProfiles.toMutableList().apply {
                    val idx = indexOfFirst { it.id == saved.id }
                    if (idx >= 0) set(idx, saved) else add(saved)
                }
                onUpdateGlobal {
                    it.copy(
                        aiProfilesJson = AiProfileCodec.encodeProfiles(updated),
                        aiActiveProfileId = saved.id
                    )
                }
                showAiProfileDialog = false
                editingAiProfile = null
                onShowMessage("已保存 AI 方案「${saved.name}」")
            },
            onDismiss = {
                showAiProfileDialog = false
                editingAiProfile = null
            }
        )
    }
}

// ==================== 可复用防误触组件 ====================

internal data class SettingsAccordionGroupMeta(
    val groupKey: String,
    val childCardCount: Int
)

/**
 * 计算按子卡片拆平后的大类 Header 在 `LazyColumn` 中的精确索引，
 * 确保展开下方大类滚顶与离屏收旧后精准锁顶（0px 跳动）。
 */
internal fun computeAccordionHeaderLazyIndex(
    groups: List<SettingsAccordionGroupMeta>,
    targetGroupKey: String,
    expandedKeys: Set<String>
): Int {
    var index = 0
    for (group in groups) {
        if (group.groupKey == targetGroupKey) return index
        index += 1 // header item
        if (group.groupKey in expandedKeys) {
            index += group.childCardCount.coerceAtLeast(0)
        }
    }
    return 0
}

private class SettingsAccordionCardScope {
    data class CardEntry(
        val id: String,
        val contentType: String,
        val content: @Composable () -> Unit
    )

    val entries = mutableListOf<CardEntry>()

    fun card(
        cardId: String,
        contentType: String = "settings_card",
        content: @Composable () -> Unit
    ) {
        entries.add(CardEntry(cardId, contentType, content))
    }
}

private fun LazyListScope.settingsAccordionHeaderItem(
    groupKey: String,
    title: String,
    summary: String,
    icon: ImageVector,
    expanded: Boolean,
    first: Boolean,
    canInteract: () -> Boolean,
    onToggle: () -> Unit
) {
    item(key = "hdr_$groupKey", contentType = "group_accordion_header") {
        val palette = LocalReaderPalette.current
        val config = LocalLuminaConfig.current
        val chevronRotationState = animateFloatAsState(
            targetValue = if (expanded) 180f else 0f,
            animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.78f, stiffnessBase = 440f),
            label = "grp_chevron_$groupKey"
        )
        val badgeColorSpec = LuminaMotion.colorSpec(160, config)
        val badgeBg by animateColorAsState(
            targetValue = if (expanded) {
                palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.13f)
            } else {
                if (palette.isDark) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.09f)
                else androidx.compose.ui.graphics.Color(0xFF0F172A).copy(alpha = 0.065f)
            },
            animationSpec = badgeColorSpec,
            label = "grp_badge_$groupKey"
        )
        val accentOrSecondary by animateColorAsState(
            targetValue = if (expanded) palette.accent else palette.textSecondary,
            animationSpec = badgeColorSpec,
            label = "grp_tint_$groupKey"
        )
        val badgeShape = remember { luminaShape(10.dp) }

        GlassSurface(
            tier = GlassTier.CARD,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (first) 2.dp else 4.dp)
                .luminaPressable(pressedScale = 0.985f) {
                    if (canInteract()) onToggle()
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(badgeShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentOrSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.2.sp
                        ),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (summary.isNotBlank()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelSmall,
                    color = accentOrSecondary
                )
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = accentOrSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = chevronRotationState.value }
                )
            }
        }
    }
}

/**
 * 拆平子卡片版 120Hz 手风琴大类（v3.2.8）：
 * - 展开时将大类下每张子卡片注册为独立 `LazyColumn` Item，展开/收起任意小类零兄弟重测重组；
 * - 折叠态不挂载任何子卡片节点，彻底消除隐藏节点占位与嵌套 `LuminaAnimatedExpand` 卡顿。
 */
private fun LazyListScope.settingsAccordionGroupCards(
    groupKey: String,
    title: String,
    summary: String,
    icon: ImageVector,
    expanded: Boolean,
    first: Boolean = false,
    canInteract: () -> Boolean,
    onToggle: () -> Unit,
    cardsBuilder: SettingsAccordionCardScope.() -> Unit
) {
    settingsAccordionHeaderItem(
        groupKey = groupKey,
        title = title,
        summary = summary,
        icon = icon,
        expanded = expanded,
        first = first,
        canInteract = canInteract,
        onToggle = onToggle
    )
    if (expanded) {
        val scope = SettingsAccordionCardScope().apply(cardsBuilder)
        scope.entries.forEach { entry ->
            item(key = "card_${groupKey}_${entry.id}", contentType = entry.contentType) {
                entry.content()
            }
        }
    }
}

/**
 * 单卡片兜底手风琴大类（折叠态零挂载，展开态作为独立 Item 直接渲染）。
 */
private fun LazyListScope.settingsAccordionGroup(
    groupKey: String,
    title: String,
    summary: String,
    icon: ImageVector,
    expanded: Boolean,
    first: Boolean = false,
    canInteract: () -> Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    settingsAccordionHeaderItem(
        groupKey = groupKey,
        title = title,
        summary = summary,
        icon = icon,
        expanded = expanded,
        first = first,
        canInteract = canInteract,
        onToggle = onToggle
    )
    if (expanded) {
        item(key = "body_$groupKey", contentType = "group_accordion_body") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
        }
    }
}

@Composable
internal fun SettingsSectionCard(
    title: String,
    summary: String = "",
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalReaderPalette.current
    GlassSurface(tier = GlassTier.CARD, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (summary.isNotBlank()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (trailing != null) {
                    trailing()
                }
            }
            content()
        }
    }
}

@Composable
internal fun CollapsibleSettingsCard(
    title: String,
    summary: String,
    defaultExpanded: Boolean = true,
    canInteract: () -> Boolean,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    var expanded by rememberSaveable(title) { mutableStateOf(defaultExpanded) }
    val chevronRotationState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.78f, stiffnessBase = 420f),
        label = "settings_chevron"
    )

    val cardAnimModifier = if (LuminaMotion.isMotionDisabled(config)) {
        Modifier.fillMaxWidth()
    } else {
        Modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(dampingRatio = 0.90f, stiffness = 480f)
            )
    }

    GlassSurface(tier = GlassTier.CARD, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = cardAnimModifier) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .luminaPressable(pressedScale = 0.99f) { if (canInteract()) expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (summary.isNotBlank()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (expanded && trailing != null) {
                    trailing()
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = palette.textSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = chevronRotationState.value }
                )
            }

            if (expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 15.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
internal fun MiniSwitch(
    title: String,
    checked: Boolean,
    canInteract: () -> Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalReaderPalette.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, modifier = Modifier.weight(1f))
        com.luminaread.app.ui.components.LuminaSwitch(
            checked = checked,
            onCheckedChange = { next -> if (canInteract()) onCheckedChange(next) }
        )
    }
}

internal fun folderSize(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    return String.format(Locale.US, "%.2f MB", kb / 1024.0)
}
