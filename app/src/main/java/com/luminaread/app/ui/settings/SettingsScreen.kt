package com.luminaread.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.luminaSelectionPop
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FontDownload
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.luminaread.app.BuildConfig
import com.luminaread.app.LuminaApp
import com.luminaread.app.core.ai.AiProfileCodec
import com.luminaread.app.core.ai.AiProviderProfile
import com.luminaread.app.core.epub.ImportDiagnostics
import com.luminaread.app.core.epub.ImportLogEntry
import com.luminaread.app.core.model.DictLookupResult
import com.luminaread.app.core.reader.PaperTextureHelper
import com.luminaread.app.core.tts.ExternalTtsPresetTemplate
import com.luminaread.app.core.tts.SystemTtsEngineInfo
import com.luminaread.app.core.tts.SystemTtsVoiceInfo
import com.luminaread.app.core.tts.TtsPlaybackManager
import com.luminaread.app.core.update.AppReleaseInfo
import com.luminaread.app.core.update.UpdateCheckResult
import com.luminaread.app.data.prefs.ChineseConvertMode
import com.luminaread.app.data.prefs.ColumnMode
import com.luminaread.app.data.prefs.CornerRadiusStyle
import com.luminaread.app.data.prefs.CustomFontEntry
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.PageTurnEffect
import com.luminaread.app.data.prefs.PaperTextureType
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ReaderPreferencesState
import com.luminaread.app.data.prefs.ReadingMode
import com.luminaread.app.data.prefs.ShelfDensity
import com.luminaread.app.data.prefs.StatusBarMode
import com.luminaread.app.data.prefs.TapZoneScheme
import com.luminaread.app.data.prefs.TtsEngineType
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.SafeSettingsSlider
import com.luminaread.app.ui.components.rememberScrollSettledGuard
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.reader.TtsCustomHttpConfigSection
import com.luminaread.app.ui.reader.TtsCustomProfileDialogs
import com.luminaread.app.ui.reader.TtsEdgeConfigSection
import com.luminaread.app.ui.reader.TtsEngineSelectorRow
import com.luminaread.app.ui.reader.TtsPlaybackParamsSection
import com.luminaread.app.ui.reader.TtsSystemConfigSection
import com.luminaread.app.ui.reader.decodeCustomTtsProfiles
import com.luminaread.app.ui.reader.encodeCustomTtsProfiles
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.FontSourceKind
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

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

    val startPad = if (layout.isCompact) 14.dp else 94.dp
    val endPad = if (layout.isCompact) 14.dp else 24.dp
    val animMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)

    Box(modifier = modifier.fillMaxSize()) {
        if (layout.isExpanded) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = startPad, end = endPad, top = 14.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                GlassSurface(
                    tier = GlassTier.CHROME,
                    modifier = Modifier
                        .width(204.dp)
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
                    val sideNavSheen = remember(palette.isDark) {
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = if (palette.isDark) 0.14f else 0.34f),
                            0.55f to Color.Transparent
                        )
                    }
                    val sideItemShape = remember(config.cornerRadiusStyle) {
                        RoundedCornerShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle))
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
                                .clip(sideItemShape)
                                .background(palette.accent.copy(alpha = 0.16f))
                                .background(sideNavSheen)
                                .border(
                                    width = 0.6.dp,
                                    color = Color.White.copy(alpha = 0.30f),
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
                                    targetValue = if (selected) palette.accent else palette.textSecondary,
                                    animationSpec = tween(LuminaMotion.durationMs(140, config), easing = LuminaMotion.StandardEasing),
                                    label = "settings_nav_tint"
                                )
                                val itemTextColor by animateColorAsState(
                                    targetValue = if (selected) palette.accent else palette.textPrimary,
                                    animationSpec = tween(LuminaMotion.durationMs(140, config), easing = LuminaMotion.StandardEasing),
                                    label = "settings_nav_text"
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(itemH)
                                        .clip(RoundedCornerShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)))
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
                        val sign = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                        (slideInVertically(tween(animMs, easing = LuminaMotion.StandardEasing)) { sign * 24 } +
                            fadeIn(tween(animMs, easing = LuminaMotion.StandardEasing)))
                            .togetherWith(
                                slideOutVertically(tween(animMs, easing = LuminaMotion.StandardEasing)) { -sign * 20 } +
                                    fadeOut(tween(animMs, easing = LuminaMotion.StandardEasing))
                            )
                    },
                    label = "settings_pane",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) { cat ->
                    SettingsCategoryPane(
                        category = cat,
                        config = config,
                        customFonts = prefState.customFonts,
                        contentPadding = PaddingValues(bottom = 36.dp),
                        initialScroll = getCategoryScroll(cat.name),
                        onSaveScroll = { i, o -> saveCategoryScroll(cat.name, i, o) },
                        onUpdateGlobal = updateGlobal,
                        onImportFont = onImportFont,
                        onRemoveFont = onRemoveFont,
                        onShowMessage = onShowMessage
                    )
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                GlassSegmentedControl(
                    options = SettingsCategory.entries.map { it to it.title },
                    selected = selectedCategory,
                    onSelect = { selectedCategory = it },
                    height = 42.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = startPad, end = endPad, top = 12.dp, bottom = 10.dp)
                )

                AnimatedContent(
                    targetState = selectedCategory,
                    transitionSpec = {
                        val sign = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                        (slideInHorizontally(tween(animMs, easing = LuminaMotion.StandardEasing)) { sign * 32 } +
                            fadeIn(tween(animMs, easing = LuminaMotion.StandardEasing)))
                            .togetherWith(
                                slideOutHorizontally(tween(animMs, easing = LuminaMotion.StandardEasing)) { -sign * 24 } +
                                    fadeOut(tween(animMs, easing = LuminaMotion.StandardEasing))
                            )
                    },
                    label = "settings_mobile_pane",
                    modifier = Modifier.weight(1f)
                ) { cat ->
                    SettingsCategoryPane(
                        category = cat,
                        config = config,
                        customFonts = prefState.customFonts,
                        contentPadding = PaddingValues(start = startPad, end = endPad, bottom = 96.dp),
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
        }
    }
}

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
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val services = remember(context) { AppServices.get(context) }
    val ttsManager = services.ttsManager
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialScroll.first,
        initialFirstVisibleItemScrollOffset = initialScroll.second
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

    // 13 个设置大类的可折叠状态（高频核心大类默认展开，进阶/低频大类默认收起并展示实时摘要）
    var expAppearanceTheme by rememberSaveable { mutableStateOf(true) }
    var expAppearanceGlass by rememberSaveable { mutableStateOf(false) }
    var expAppearanceMotion by rememberSaveable { mutableStateOf(false) }

    var expReadingTypo by rememberSaveable { mutableStateOf(true) }
    var expReadingPurify by rememberSaveable { mutableStateOf(false) }
    var expReadingControl by rememberSaveable { mutableStateOf(false) }
    var expReadingComic by rememberSaveable { mutableStateOf(false) }

    var expTtsEngine by rememberSaveable { mutableStateOf(true) }
    var expTtsParams by rememberSaveable { mutableStateOf(false) }

    var expAiIdentity by rememberSaveable { mutableStateOf(true) }
    var expAiPersona by rememberSaveable { mutableStateOf(false) }

    var expSystemStorage by rememberSaveable { mutableStateOf(true) }
    var expSystemSync by rememberSaveable { mutableStateOf(false) }
    var expSystemDict by rememberSaveable { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (category) {
                SettingsCategory.APPEARANCE -> {
                    val themeName = if (config.themeId == ReaderThemes.CUSTOM_THEME_ID) "自定义" else ReaderThemes.byId(config.themeId).name
                    val accentName = if (config.customAccentColorHex != null) "自定义色" else ReaderThemes.accentPresetById(config.accentPresetId).name
                    val paperLabel = when (config.paperTexture) {
                        PaperTextureType.NONE -> "纯色无纹"
                        PaperTextureType.RICE_PAPER -> "宣纸"
                        PaperTextureType.COTTON -> "棉纸"
                        PaperTextureType.NEWSPRINT -> "新闻纸"
                        PaperTextureType.LINEN -> "亚麻"
                    }
                    settingsAccordionGroup(
                        groupKey = "appearance_theme",
                        title = "视觉主题",
                        summary = "$themeName · $accentName · $paperLabel",
                        icon = Icons.Outlined.Palette,
                        expanded = expAppearanceTheme,
                        first = true,
                        canInteract = canInteract,
                        onToggle = { expAppearanceTheme = !expAppearanceTheme }
                    ) {
                        AppearanceSectionContent(
                            config = config,
                            previewConfig = glassPreviewConfig,
                            isCompact = isCompact,
                            canInteract = canInteract,
                            onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                            onUpdateGlobal = onUpdateGlobal,
                            onPickWallpaper = { wallpaperPicker.launch(arrayOf("image/*")) }
                        )
                    }

                    val glassSummary = if (config.eInkFastMode) {
                        "极速 / 墨水屏模式已开启"
                    } else {
                        val modeLabel = when (config.glassMode) {
                            GlassMode.LIQUID_BLUR -> "液态真模糊"
                            GlassMode.FROSTED_LITE -> "轻磨砂"
                            GlassMode.PURE_PAPER -> "纯纸面"
                        }
                        if (config.glassMode == GlassMode.PURE_PAPER) {
                            "$modeLabel · ${if (config.ambientGlowEnabled) "光晕开" else "光晕关"}"
                        } else {
                            "$modeLabel · ${if (config.glassLensEnabled) "透镜开" else "透镜关"} · ${if (config.ambientGlowEnabled) "光晕开" else "光晕关"}"
                        }
                    }
                    settingsAccordionGroup(
                        groupKey = "appearance_glass",
                        title = "液态玻璃",
                        summary = glassSummary,
                        icon = Icons.Outlined.BlurOn,
                        expanded = expAppearanceGlass,
                        canInteract = canInteract,
                        onToggle = { expAppearanceGlass = !expAppearanceGlass }
                    ) {
                        GlassRefractionPreviewCard(config = glassPreviewConfig)
                        LiquidGlassSectionContent(
                            config = config,
                            canInteract = canInteract,
                            onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                            onUpdateGlobal = onUpdateGlobal
                        )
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
                    settingsAccordionGroup(
                        groupKey = "appearance_motion_shelf",
                        title = "动效与书架",
                        summary = "$motionLabel ${String.format(Locale.US, "%.1fx", config.motionSpeedScale)} · $densityLabel · ${if (config.showHeroBanner) "横条开" else "横条关"}",
                        icon = Icons.Outlined.Animation,
                        expanded = expAppearanceMotion,
                        canInteract = canInteract,
                        onToggle = { expAppearanceMotion = !expAppearanceMotion }
                    ) {
                        MotionAndShelfSectionContent(
                            config = config,
                            canInteract = canInteract,
                            onUpdateGlobal = onUpdateGlobal
                        )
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
                    settingsAccordionGroup(
                        groupKey = "reading_typo",
                        title = "小说排版与字体",
                        summary = "${String.format(Locale.US, "%.0f", config.fontSizeSp)}sp · ${String.format(Locale.US, "%.1f", config.lineHeightMultiplier)}x · $turnLabel",
                        icon = Icons.AutoMirrored.Outlined.MenuBook,
                        expanded = expReadingTypo,
                        first = true,
                        canInteract = canInteract,
                        onToggle = { expReadingTypo = !expReadingTypo }
                    ) {
                        TypographySectionContent(
                            context = context,
                            config = config,
                            customFonts = customFonts,
                            canInteract = canInteract,
                            onUpdateGlobal = onUpdateGlobal,
                            onImportFontClick = { fontPicker.launch(arrayOf("*/*")) },
                            onRemoveFont = onRemoveFont
                        )
                    }

                    settingsAccordionGroup(
                        groupKey = "reading_purify",
                        title = "净化、分段与 9 宫格手势",
                        summary = "${config.textLayoutPreset.label} · ${if (config.textPurifyEnabled) "净化开" else "净化关"} · ${if (config.useCustomTapGrid) "自定义热区" else "默认热区"}",
                        icon = Icons.Outlined.AutoFixHigh,
                        expanded = expReadingPurify,
                        canInteract = canInteract,
                        onToggle = { expReadingPurify = !expReadingPurify }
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
                        expanded = expReadingControl,
                        canInteract = canInteract,
                        onToggle = { expReadingControl = !expReadingControl }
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
                        expanded = expReadingComic,
                        canInteract = canInteract,
                        onToggle = { expReadingComic = !expReadingComic }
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
                        expanded = expTtsEngine,
                        first = true,
                        canInteract = canInteract,
                        onToggle = { expTtsEngine = !expTtsEngine }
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
                        expanded = expTtsParams,
                        canInteract = canInteract,
                        onToggle = { expTtsParams = !expTtsParams }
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
                        expanded = expAiIdentity,
                        first = true,
                        canInteract = canInteract,
                        onToggle = { expAiIdentity = !expAiIdentity }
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
                        expanded = expAiPersona,
                        canInteract = canInteract,
                        onToggle = { expAiPersona = !expAiPersona }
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
                        expanded = expSystemStorage,
                        first = true,
                        canInteract = canInteract,
                        onToggle = { expSystemStorage = !expSystemStorage }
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
                        expanded = expSystemSync,
                        canInteract = canInteract,
                        onToggle = { expSystemSync = !expSystemSync }
                    ) {
                        CloudSyncSettingsContent(
                            config = config,
                            canInteract = canInteract,
                            onUpdateGlobal = onUpdateGlobal,
                            onShowMessage = onShowMessage
                        )
                    }

                    settingsAccordionGroup(
                        groupKey = "sys_dict_logs",
                        title = "离线词典与导入诊断",
                        summary = "${if (dictReady) "双词典已就绪" else "按需解压"} · ${importEntries.size}/20 条导入日志",
                        icon = Icons.Outlined.Translate,
                        expanded = expSystemDict,
                        canInteract = canInteract,
                        onToggle = { expSystemDict = !expSystemDict }
                    ) {
                        SystemDictAndLogsSectionContent(
                            dictReady = dictReady,
                            testQuery = testQuery,
                            isTestingDict = isTestingDict,
                            testResult = testResult,
                            testError = testError,
                            importEntries = importEntries,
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
                            },
                            onClearLogs = { ImportDiagnostics.clear() }
                        )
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

// ==================== 固定 AGSL 阅读实景实时预览台 ====================

@Composable
private fun GlassRefractionPreviewCard(
    config: ReaderConfig,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val previewBackdrop = rememberLayerBackdrop()
    val glowS = if (config.ambientGlowEnabled) config.ambientGlowStrength.coerceIn(0f, 1f) else 0f
    val modeShort = when (config.glassMode) {
        GlassMode.LIQUID_BLUR -> "真模糊"
        GlassMode.FROSTED_LITE -> "轻磨砂"
        GlassMode.PURE_PAPER -> "纯纸面"
    }
    val cardRadius = glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle)
    val cardShape = RoundedCornerShape(cardRadius)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(172.dp)
            .clip(cardShape)
            .border(0.75.dp, palette.divider.copy(alpha = 0.85f), cardShape)
    ) {
        // 底层 Apple 级书韵实景舞台：柔和主题氛围光斑 + 右侧精致微缩典藏书封插画 + 左侧优雅留白排布，无刺眼杂乱斜条
        val stageBgBrush = remember(palette.background, palette.surfaceVariant, palette.isDark) {
            Brush.linearGradient(
                colors = listOf(
                    palette.background,
                    palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.92f else 0.72f),
                    palette.background
                )
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(previewBackdrop)
                .background(stageBgBrush)
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val orbBase1 = (0.10f + 0.52f * glowS).coerceIn(0f, 0.74f)
                        val orbBase2 = (0.08f + 0.44f * glowS).coerceIn(0f, 0.64f)
                        val orb1Center = Offset(size.width * 0.20f, size.height * 0.22f)
                        val orb1Radius = size.height * 0.95f
                        val orb1Brush = Brush.radialGradient(
                            colors = listOf(
                                palette.accentGlowColor.copy(alpha = orbBase1),
                                palette.accentGlowColor.copy(alpha = orbBase1 * 0.35f),
                                Color.Transparent
                            ),
                            center = orb1Center,
                            radius = orb1Radius
                        )
                        val orb2Center = Offset(size.width * 0.82f, size.height * 0.76f)
                        val orb2Radius = size.height * 0.98f
                        val orb2Brush = Brush.radialGradient(
                            colors = listOf(
                                palette.secondaryGlowColor.copy(alpha = orbBase2),
                                palette.accent.copy(alpha = orbBase2 * 0.32f),
                                Color.Transparent
                            ),
                            center = orb2Center,
                            radius = orb2Radius
                        )
                        val coverW = size.width * 0.30f
                        val coverH = size.height * 0.76f
                        val coverLeft = size.width - coverW - 14.dp.toPx()
                        val coverTop = (size.height - coverH) * 0.5f
                        val coverCorner = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx(), 14.dp.toPx())
                        val coverBrush = Brush.linearGradient(
                            colors = listOf(
                                palette.accent.copy(alpha = if (palette.isDark) 0.72f else 0.82f),
                                palette.accent.copy(alpha = if (palette.isDark) 0.38f else 0.52f)
                            ),
                            start = Offset(coverLeft, coverTop),
                            end = Offset(coverLeft + coverW, coverTop + coverH)
                        )
                        val sunColor = Color(0xFFFFF3DC).copy(alpha = if (palette.isDark) 0.58f else 0.76f)
                        val barCorner = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        val barInset = 10.dp.toPx()
                        val bar1H = 3.dp.toPx()
                        val bar2H = 2.5.dp.toPx()
                        onDrawBehind {
                            drawCircle(brush = orb1Brush, radius = orb1Radius, center = orb1Center)
                            drawCircle(brush = orb2Brush, radius = orb2Radius, center = orb2Center)
                            drawRoundRect(
                                brush = coverBrush,
                                topLeft = Offset(coverLeft, coverTop),
                                size = Size(coverW, coverH),
                                cornerRadius = coverCorner
                            )
                            drawCircle(
                                color = sunColor,
                                radius = coverW * 0.22f,
                                center = Offset(coverLeft + coverW * 0.62f, coverTop + coverH * 0.34f)
                            )
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.24f),
                                topLeft = Offset(coverLeft + barInset, coverTop + coverH * 0.64f),
                                size = Size(coverW * 0.58f, bar1H),
                                cornerRadius = barCorner
                            )
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.16f),
                                topLeft = Offset(coverLeft + barInset, coverTop + coverH * 0.74f),
                                size = Size(coverW * 0.40f, bar2H),
                                cornerRadius = barCorner
                            )
                        }
                    }
            )

            // 底层干净排版书页文字（放在左侧上方与中段，与下方胶囊错位不打架，同时可清晰验证透字与模糊柔化）
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.64f)
                    .padding(start = 16.dp, top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "卷一 · 云海初霁",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp
                    ),
                    color = palette.accent.copy(alpha = 0.85f),
                    maxLines = 1
                )
                Text(
                    text = "长风卷过青石古阶，檐角铜铃清越微鸣。书页翻动间墨香四溢，云开雾散见青山。",
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                    color = palette.textPrimary.copy(alpha = 0.78f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 上层悬浮：真实液态玻璃顶栏卡片 + 底部双书名胶囊，留白充裕、层次通透
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.height(6.dp))

            GlassSurface(
                tier = GlassTier.CHROME,
                backdrop = previewBackdrop,
                config = config,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "液态玻璃 · 实时效果",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = when (config.glassMode) {
                                GlassMode.PURE_PAPER -> "纯纸面实底 · 防透字遮罩"
                                GlassMode.FROSTED_LITE -> "轻磨砂 · 透 ${(config.glassOpacity * 100).roundToInt()}% · 光晕 ${(glowS * 100).roundToInt()}%"
                                GlassMode.LIQUID_BLUR -> {
                                    val lensPart = if (config.glassLensEnabled) " · 折射 ${(config.glassLensStrength * 100).roundToInt()}%" else ""
                                    "真模糊 ${config.glassBlurDp.roundToInt()}dp · 透 ${(config.glassOpacity * 100).roundToInt()}%$lensPart"
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(palette.accent.copy(alpha = 0.13f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = modeShort,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                com.luminaread.app.ui.glass.GlassPill(
                    selected = true,
                    backdrop = previewBackdrop,
                    config = config
                ) {
                    Text(
                        text = "剑来",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
                com.luminaread.app.ui.glass.GlassPill(
                    selected = false,
                    backdrop = previewBackdrop,
                    config = config
                ) {
                    Text(
                        text = "道诡异仙",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

// ==================== 1. 主题外观 ====================

@Composable
private fun AppearanceSectionContent(
    config: ReaderConfig,
    previewConfig: ReaderConfig,
    isCompact: Boolean,
    canInteract: () -> Boolean,
    onPreviewChange: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onPickWallpaper: () -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        val themeName = if (config.themeId == ReaderThemes.CUSTOM_THEME_ID) "自定义" else ReaderThemes.byId(config.themeId).name
        val accentName = when {
            config.customAccentColorHex != null -> "自定义色"
            else -> ReaderThemes.AccentPresets.firstOrNull { it.id == config.accentPresetId }?.name ?: "默认"
        }
        val themeCols = if (isCompact) 2 else 4
        var expandMoreThemes by rememberSaveable { mutableStateOf(false) }
        var expandMoreAccents by rememberSaveable { mutableStateOf(false) }

        // 前排精选 4 款高频主题（若当前选中了更多区主题，自动提前至第 4 位展示），其余优雅收起
        val featuredThemeIds = remember { listOf("frost_white", "warm_paper", "bamboo_green", "deep_charcoal") }
        val (primaryThemes, extraThemes) = remember(config.themeId) {
            val all = ReaderThemes.Presets
            val base = featuredThemeIds.mapNotNull { id -> all.firstOrNull { it.id == id } }.toMutableList()
            val active = all.firstOrNull { it.id == config.themeId }
            if (active != null && base.none { it.id == active.id }) {
                if (base.size >= 4) base[3] = active else base.add(active)
            }
            val baseIds = base.map { it.id }.toSet()
            base.toList() to all.filterNot { it.id in baseIds }
        }

        // 前排精选 8 款高频强调色（含跟随主题 + 黑白灰 + 东方低饱和主力色），其余收起
        val (primaryAccents, extraAccents) = remember(config.accentPresetId) {
            val all = ReaderThemes.AccentPresets
            val base = all.take(8).toMutableList()
            val active = all.firstOrNull { it.id == config.accentPresetId }
            if (active != null && base.none { it.id == active.id }) {
                base[base.lastIndex] = active
            }
            val baseIds = base.map { it.id }.toSet()
            base.toList() to all.filterNot { it.id in baseIds }
        }

        SettingsSectionCard(
            title = "主题与强调色",
            summary = "$themeName · $accentName"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable
                fun ThemeGridRows(list: List<com.luminaread.app.ui.theme.ReaderThemePalette>) {
                    list.chunked(themeCols).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { theme ->
                                val selected = config.themeId == theme.id
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(theme.background)
                                        .border(
                                            if (selected) 2.dp else 0.5.dp,
                                            if (selected) palette.accent else palette.divider,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .luminaPressable {
                                            if (!canInteract()) return@luminaPressable
                                            onUpdateGlobal {
                                                if (theme.isDark) {
                                                    it.copy(
                                                        themeId = theme.id,
                                                        customBgColorHex = null,
                                                        customTextColorHex = null,
                                                        lastDarkThemeId = theme.id,
                                                        lastDarkCustomBgHex = null,
                                                        lastDarkCustomTextHex = null
                                                    )
                                                } else {
                                                    it.copy(
                                                        themeId = theme.id,
                                                        customBgColorHex = null,
                                                        customTextColorHex = null,
                                                        lastLightThemeId = theme.id,
                                                        lastLightCustomBgHex = null,
                                                        lastLightCustomTextHex = null
                                                    )
                                                }
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 9.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clip(CircleShape)
                                                .background(theme.accent)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = theme.name,
                                            color = theme.textPrimary,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                            repeat((themeCols - row.size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                ThemeGridRows(primaryThemes)

                if (extraThemes.isNotEmpty()) {
                    LuminaAnimatedExpand(visible = expandMoreThemes) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            ThemeGridRows(extraThemes)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(palette.surfaceVariant.copy(alpha = 0.42f))
                            .clickable { if (canInteract()) expandMoreThemes = !expandMoreThemes }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = if (expandMoreThemes) "收起更多主题" else "展开更多主题 (+${extraThemes.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.accent
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Outlined.KeyboardArrowDown,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier
                                .size(16.dp)
                                .graphicsLayer { rotationZ = if (expandMoreThemes) 180f else 0f }
                        )
                    }
                }
            }

            // 明确子模块内嵌分组：强调色与主题清晰区分
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surfaceVariant.copy(alpha = 0.28f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("强调色", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                    if (extraAccents.isNotEmpty()) {
                        Text(
                            text = if (expandMoreAccents) "收起" else "更多 +${extraAccents.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { if (canInteract()) expandMoreAccents = !expandMoreAccents }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                @Composable
                fun AccentRow(list: List<com.luminaread.app.ui.theme.AccentPreset>) {
                    list.chunked(8).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            row.forEach { preset ->
                                val selected = config.customAccentColorHex == null && config.accentPresetId == preset.id
                                val dotColor = preset.color ?: ReaderThemes.byId(config.themeId).accent
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                        .border(
                                            if (selected) 2.5.dp else 1.dp,
                                            if (selected) palette.textPrimary else palette.divider,
                                            CircleShape
                                        )
                                        .luminaPressable {
                                            if (!canInteract()) return@luminaPressable
                                            onUpdateGlobal { it.copy(accentPresetId = preset.id, customAccentColorHex = null) }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) Icon(Icons.Outlined.Check, null, tint = ReaderThemes.contrastTextOn(dotColor), modifier = Modifier.size(14.dp))
                                }
                            }
                            repeat((8 - row.size).coerceAtLeast(0)) { Spacer(modifier = Modifier.size(30.dp)) }
                        }
                    }
                }
                AccentRow(primaryAccents)
                if (extraAccents.isNotEmpty()) {
                    LuminaAnimatedExpand(visible = expandMoreAccents) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            AccentRow(extraAccents)
                        }
                    }
                }
            }
        }
    }

    run {
        val palette = LocalReaderPalette.current
        val paperLabel = when (config.paperTexture) {
            PaperTextureType.NONE -> "无纹"
            PaperTextureType.RICE_PAPER -> "宣纸"
            PaperTextureType.COTTON -> "棉纸"
            PaperTextureType.NEWSPRINT -> "新闻纸"
            PaperTextureType.LINEN -> "亚麻"
        }
        val wpSummary = if (config.appWallpaperUri.isNullOrBlank()) "无壁纸" else "已设壁纸"
        SettingsSectionCard(
            title = "纸感与壁纸",
            summary = "$paperLabel · $wpSummary"
        ) {
            GlassSlidingPillRow(
                options = listOf(
                    PaperTextureType.NONE to "无纹",
                    PaperTextureType.RICE_PAPER to "宣纸",
                    PaperTextureType.COTTON to "棉纸",
                    PaperTextureType.NEWSPRINT to "新闻纸",
                    PaperTextureType.LINEN to "亚麻"
                ),
                selected = config.paperTexture,
                onSelect = { type ->
                    if (canInteract()) {
                        onPreviewChange { it.copy(paperTexture = type) }
                        onUpdateGlobal { it.copy(paperTexture = type) }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            // 实时实体纸感大画幅预览（96dp，清晰对比宣纸竹帘纤维 / 棉纸哑光绒面 / 新闻纸木浆微粒 / 亚麻经纬织纹）
            val paperTraitDesc = when (previewConfig.paperTexture) {
                PaperTextureType.NONE -> "纯净无纹 · 极致清爽"
                PaperTextureType.RICE_PAPER -> "手工宣纸 · 竹帘横韵与长丝纤维"
                PaperTextureType.COTTON -> "进口棉纸 · 厚实柔绒哑光纸齿"
                PaperTextureType.NEWSPRINT -> "复古新闻纸 · 干爽木浆与细微再生点"
                PaperTextureType.LINEN -> "精装亚麻 · 立体经纬交错织纹"
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.background)
                    .border(0.75.dp, palette.divider, RoundedCornerShape(12.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawIntoCanvas { canvas ->
                        PaperTextureHelper.drawPaperTexture(
                            canvas = canvas.nativeCanvas,
                            width = size.width.toInt(),
                            height = size.height.toInt(),
                            textureType = previewConfig.paperTexture,
                            strength = previewConfig.paperTextureIntensity,
                            isDark = palette.isDark
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = paperTraitDesc,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (previewConfig.paperTexture == PaperTextureType.NONE) "0%"
                            else "${(previewConfig.paperTextureIntensity * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.textSecondary
                        )
                    }
                    Text(
                        text = "清风拂过书页，纸面肌理清晰可辨；指尖轻翻一页，墨韵与光影恰到好处。",
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                        color = palette.textPrimary.copy(alpha = 0.88f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            LuminaAnimatedExpand(visible = config.paperTexture != PaperTextureType.NONE) {
                SafeSettingsSlider(
                    label = "纹理强度",
                    value = config.paperTextureIntensity,
                    range = 0.10f..0.85f,
                    step = 0.05f,
                    formatValue = { "${(it * 100f).roundToInt()}%" },
                    canInteract = canInteract,
                    onValuePreview = { v -> onPreviewChange { it.copy(paperTextureIntensity = v) } },
                    onValueCommit = { v -> onUpdateGlobal { it.copy(paperTextureIntensity = v) } }
                )
            }
            HorizontalDivider(color = palette.divider.copy(alpha = 0.55f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { if (canInteract()) onPickWallpaper() },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceVariant),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Image, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (config.appWallpaperUri.isNullOrBlank()) "选择壁纸" else "更换壁纸", color = palette.textPrimary)
                }
                if (!config.appWallpaperUri.isNullOrBlank()) {
                    TextButton(onClick = { if (canInteract()) onUpdateGlobal { it.copy(appWallpaperUri = null) } }) {
                        Text("清除", color = Color(0xFFB84C4C))
                    }
                }
            }
            LuminaAnimatedExpand(visible = !config.appWallpaperUri.isNullOrBlank()) {
                SafeSettingsSlider(
                    label = "壁纸模糊",
                    value = config.appWallpaperBlurDp,
                    range = 0f..28f,
                    step = 1f,
                    formatValue = { "${it.roundToInt()} dp" },
                    canInteract = canInteract,
                    onValueCommit = { v -> onUpdateGlobal { it.copy(appWallpaperBlurDp = v) } }
                )
            }
        }
    }

    run {
        val palette = LocalReaderPalette.current
        val isCustom = config.themeId == ReaderThemes.CUSTOM_THEME_ID || config.customAccentColorHex != null
        CollapsibleSettingsCard(
            title = "自定义配色 (Hex)",
            summary = if (isCustom) "已启用" else "使用预设",
            defaultExpanded = false,
            canInteract = canInteract
        ) {
            var bgHex by remember(config.customBgColorHex, config.themeId) {
                mutableStateOf(config.customBgColorHex ?: ReaderThemes.colorToHex(palette.background))
            }
            var textHex by remember(config.customTextColorHex, config.themeId) {
                mutableStateOf(config.customTextColorHex ?: ReaderThemes.colorToHex(palette.textPrimary))
            }
            var accentHex by remember(config.customAccentColorHex, config.accentPresetId, config.themeId) {
                mutableStateOf(config.customAccentColorHex ?: ReaderThemes.colorToHex(palette.accent))
            }
            if (isCompact) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(bgHex, { bgHex = it.take(9) }, label = { Text("背景") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(textHex, { textHex = it.take(9) }, label = { Text("文字") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(accentHex, { accentHex = it.take(9) }, label = { Text("强调色") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(bgHex, { bgHex = it.take(9) }, label = { Text("背景") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(textHex, { textHex = it.take(9) }, label = { Text("文字") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(accentHex, { accentHex = it.take(9) }, label = { Text("强调") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (!canInteract()) return@Button
                        val parsedBg = ReaderThemes.parseHexColor(bgHex)?.let(ReaderThemes::colorToHex)
                        val parsedText = ReaderThemes.parseHexColor(textHex)?.let(ReaderThemes::colorToHex)
                        val parsedAccent = ReaderThemes.parseHexColor(accentHex)?.let(ReaderThemes::colorToHex)
                        onUpdateGlobal {
                            val isDarkCustom = ReaderThemes.resolve(
                                it.copy(
                                    themeId = ReaderThemes.CUSTOM_THEME_ID,
                                    customBgColorHex = parsedBg,
                                    customTextColorHex = parsedText,
                                    customAccentColorHex = parsedAccent
                                )
                            ).isDark
                            if (isDarkCustom) {
                                it.copy(
                                    themeId = ReaderThemes.CUSTOM_THEME_ID,
                                    customBgColorHex = parsedBg,
                                    customTextColorHex = parsedText,
                                    customAccentColorHex = parsedAccent,
                                    lastDarkThemeId = ReaderThemes.CUSTOM_THEME_ID,
                                    lastDarkCustomBgHex = parsedBg,
                                    lastDarkCustomTextHex = parsedText,
                                    lastDarkCustomAccentHex = parsedAccent
                                )
                            } else {
                                it.copy(
                                    themeId = ReaderThemes.CUSTOM_THEME_ID,
                                    customBgColorHex = parsedBg,
                                    customTextColorHex = parsedText,
                                    customAccentColorHex = parsedAccent,
                                    lastLightThemeId = ReaderThemes.CUSTOM_THEME_ID,
                                    lastLightCustomBgHex = parsedBg,
                                    lastLightCustomTextHex = parsedText,
                                    lastLightCustomAccentHex = parsedAccent
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) { Text("应用") }
                TextButton(onClick = {
                    if (!canInteract()) return@TextButton
                    onUpdateGlobal {
                        it.copy(
                            themeId = ReaderThemes.FrostWhite.id,
                            accentPresetId = ReaderThemes.THEME_DEFAULT_ACCENT_ID,
                            customBgColorHex = null,
                            customTextColorHex = null,
                            customAccentColorHex = null
                        )
                    }
                }) { Text("重置") }
            }
        }
    }
}

// ==================== 2. 液态玻璃 ====================

@Composable
private fun LiquidGlassSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onPreviewChange: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        // 方案 A：合二为一的四档玻璃材质（每个状态 100% 唯一映射，杜绝上下两行打架与错亮）
        val activeGlassStyle = remember(config.glassMode, config.glassOpacity) {
            when {
                config.glassMode == GlassMode.PURE_PAPER -> "paper"
                config.glassMode == GlassMode.FROSTED_LITE -> "lite"
                config.glassOpacity <= 0.42f -> "crystal"
                else -> "balanced"
            }
        }
        val styleLabel = when (activeGlassStyle) {
            "crystal" -> "清透水晶"
            "balanced" -> "均衡磨砂"
            "lite" -> "轻磨砂"
            else -> "纯纸面"
        }
        val styleDesc = when (activeGlassStyle) {
            "crystal" -> "GPU 实时背景模糊 + 边缘透镜折射，高通透水晶质感"
            "balanced" -> "GPU 实时背景模糊 + 适度遮罩，通透与文字清晰度兼得"
            "lite" -> "轻量半透明磨砂底色，无实时模糊开销，续航更省电"
            else -> "100% 不透明实体纸面卡片，彻底零透字"
        }
        val glowLabel = if (config.ambientGlowEnabled) "光晕 ${(config.ambientGlowStrength * 100).roundToInt()}%" else "无光晕"
        val summaryText = if (config.glassMode == GlassMode.PURE_PAPER) {
            "$styleLabel · $glowLabel"
        } else {
            "$styleLabel · 透 ${(config.glassOpacity * 100).roundToInt()}% · $glowLabel"
        }

        SettingsSectionCard(
            title = "玻璃材质与光晕",
            summary = summaryText
        ) {
            GlassSegmentedControl(
                options = listOf(
                    "crystal" to "清透水晶",
                    "balanced" to "均衡磨砂",
                    "lite" to "轻磨砂",
                    "paper" to "纯纸面"
                ),
                selected = activeGlassStyle,
                onSelect = { style ->
                    if (!canInteract()) return@GlassSegmentedControl
                    val updater: (ReaderConfig) -> ReaderConfig = when (style) {
                        "crystal" -> { it ->
                            it.copy(
                                glassMode = GlassMode.LIQUID_BLUR,
                                glassOpacity = 0.28f,
                                glassBlurDp = 22f,
                                glassLensEnabled = true,
                                glassLensStrength = 1.25f
                            )
                        }
                        "balanced" -> { it ->
                            it.copy(
                                glassMode = GlassMode.LIQUID_BLUR,
                                glassOpacity = 0.54f,
                                glassBlurDp = 18f,
                                glassLensEnabled = true,
                                glassLensStrength = 0.85f
                            )
                        }
                        "lite" -> { it ->
                            it.copy(
                                glassMode = GlassMode.FROSTED_LITE,
                                glassOpacity = it.glassOpacity.coerceIn(0.45f, 0.80f)
                            )
                        }
                        else -> { it -> it.copy(glassMode = GlassMode.PURE_PAPER) }
                    }
                    onPreviewChange(updater)
                    onUpdateGlobal(updater)
                }
            )

            Text(
                text = styleDesc,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )

            // 仅展示当前材质下真正生效的光学参数，杜绝空转假滑块
            LuminaAnimatedExpand(visible = config.glassMode != GlassMode.PURE_PAPER) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val opacityRange = if (config.glassMode == GlassMode.LIQUID_BLUR) 0.18f..0.88f else 0.25f..0.90f
                    SafeSettingsSlider(
                        label = "不透明度",
                        value = config.glassOpacity.coerceIn(opacityRange.start, opacityRange.endInclusive),
                        range = opacityRange,
                        step = 0.05f,
                        formatValue = { "${(it * 100f).roundToInt()}%" },
                        canInteract = canInteract,
                        onValuePreview = { v -> onPreviewChange { it.copy(glassOpacity = v) } },
                        onValueCommit = { v -> onUpdateGlobal { it.copy(glassOpacity = v) } }
                    )
                    LuminaAnimatedExpand(visible = config.glassMode == GlassMode.LIQUID_BLUR) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SafeSettingsSlider(
                                label = "模糊半径",
                                value = config.glassBlurDp.coerceIn(4f, 32f),
                                range = 4f..32f,
                                step = 1f,
                                formatValue = { "${it.roundToInt()} dp" },
                                canInteract = canInteract,
                                onValuePreview = { v -> onPreviewChange { it.copy(glassBlurDp = v) } },
                                onValueCommit = { v -> onUpdateGlobal { it.copy(glassBlurDp = v) } }
                            )
                            MiniSwitch("边缘透镜折射", config.glassLensEnabled, canInteract) { v ->
                                onPreviewChange { it.copy(glassLensEnabled = v) }
                                onUpdateGlobal { it.copy(glassLensEnabled = v) }
                            }
                            LuminaAnimatedExpand(visible = config.glassLensEnabled) {
                                SafeSettingsSlider(
                                    label = "折射强度",
                                    value = config.glassLensStrength.coerceIn(0.3f, 1.6f),
                                    range = 0.3f..1.6f,
                                    step = 0.1f,
                                    formatValue = { "${(it * 100f).roundToInt()}%" },
                                    canInteract = canInteract,
                                    onValuePreview = { v -> onPreviewChange { it.copy(glassLensStrength = v) } },
                                    onValueCommit = { v -> onUpdateGlobal { it.copy(glassLensStrength = v) } }
                                )
                            }
                        }
                    }
                }
            }
            GlassSegmentedControl(
                options = listOf(
                    CornerRadiusStyle.SOFT to "柔和圆角",
                    CornerRadiusStyle.STANDARD to "标准圆角",
                    CornerRadiusStyle.SHARP to "利落微圆"
                ),
                selected = config.cornerRadiusStyle,
                onSelect = { s ->
                    if (canInteract()) {
                        onPreviewChange { it.copy(cornerRadiusStyle = s) }
                        onUpdateGlobal { it.copy(cornerRadiusStyle = s) }
                    }
                }
            )
            HorizontalDivider(color = palette.divider.copy(alpha = 0.55f))
            MiniSwitch("环境光晕", config.ambientGlowEnabled, canInteract) { v ->
                onPreviewChange { it.copy(ambientGlowEnabled = v) }
                onUpdateGlobal { it.copy(ambientGlowEnabled = v) }
            }
            LuminaAnimatedExpand(visible = config.ambientGlowEnabled) {
                SafeSettingsSlider(
                    label = "光晕强度",
                    value = config.ambientGlowStrength,
                    range = 0f..1f,
                    step = 0.05f,
                    formatValue = { "${(it * 100f).roundToInt()}%" },
                    canInteract = canInteract,
                    onValuePreview = { v -> onPreviewChange { it.copy(ambientGlowStrength = v) } },
                    onValueCommit = { v -> onUpdateGlobal { it.copy(ambientGlowStrength = v) } }
                )
            }
        }
    }

    run {
        val palette = LocalReaderPalette.current
        SettingsSectionCard(
            title = "极速无动画 / 墨水屏模式",
            summary = if (config.eInkFastMode) "已开启 · 零模糊零动画高对比" else "常规 120Hz 液态玻璃动效"
        ) {
            MiniSwitch(
                title = "一键开启极速 / 墨水屏模式",
                checked = config.eInkFastMode,
                canInteract = canInteract
            ) { enabled ->
                val updater: (ReaderConfig) -> ReaderConfig = {
                    if (enabled) {
                        it.copy(
                            eInkFastMode = true,
                            glassMode = GlassMode.PURE_PAPER,
                            motionStyle = MotionStyle.OFF,
                            pageTurnEffect = PageTurnEffect.NONE,
                            volumeKeyTurnPage = true
                        )
                    } else {
                        it.copy(
                            eInkFastMode = false,
                            glassMode = GlassMode.LIQUID_BLUR,
                            motionStyle = MotionStyle.FLUID,
                            pageTurnEffect = PageTurnEffect.CURL
                        )
                    }
                }
                onPreviewChange(updater)
                onUpdateGlobal(updater)
            }
            Text(
                text = "开启后瞬间关闭所有实时模糊、过渡动效与阴影，适合墨水屏设备或追求极致省电与瞬时响应。",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
        }
    }
}

// ==================== 3. 阅读排版 ====================

@Composable
private fun TypographySectionContent(
    context: android.content.Context,
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onImportFontClick: () -> Unit,
    onRemoveFont: (CustomFontEntry) -> Unit
) {
    run {
        val turnLabel = when (config.pageTurnEffect) {
            PageTurnEffect.CURL -> "仿真"
            PageTurnEffect.COVER -> "覆盖"
            PageTurnEffect.SLIDE -> "平移"
            PageTurnEffect.FADE -> "淡入"
            PageTurnEffect.NONE -> "瞬切"
        }
        SettingsSectionCard(
            title = "排印与翻页",
            summary = "${String.format(Locale.US, "%.0f", config.fontSizeSp)}sp · ${String.format(Locale.US, "%.1f", config.lineHeightMultiplier)}x · $turnLabel"
        ) {
            SafeSettingsSlider(
                label = "字号",
                value = config.fontSizeSp,
                range = 12f..32f,
                step = 0.5f,
                formatValue = { "${String.format(Locale.US, "%.1f", it)} sp" },
                canInteract = canInteract,
                onValueCommit = { v -> onUpdateGlobal { it.copy(fontSizeSp = v) } }
            )
            SafeSettingsSlider(
                label = "行距",
                value = config.lineHeightMultiplier,
                range = 1.2f..2.4f,
                step = 0.05f,
                formatValue = { "${String.format(Locale.US, "%.2f", it)}x" },
                canInteract = canInteract,
                onValueCommit = { v -> onUpdateGlobal { it.copy(lineHeightMultiplier = v) } }
            )
            SafeSettingsSlider(
                label = "段距",
                value = config.paragraphSpacingEm,
                range = 0f..1.8f,
                step = 0.1f,
                formatValue = { "${String.format(Locale.US, "%.2f", it)} em" },
                canInteract = canInteract,
                onValueCommit = { v -> onUpdateGlobal { it.copy(paragraphSpacingEm = v) } }
            )
            GlassSegmentedControl(
                options = listOf(
                    PageTurnEffect.CURL to "仿真",
                    PageTurnEffect.COVER to "覆盖",
                    PageTurnEffect.SLIDE to "平移",
                    PageTurnEffect.FADE to "淡入",
                    PageTurnEffect.NONE to "瞬切"
                ),
                selected = config.pageTurnEffect,
                onSelect = { e -> if (canInteract()) onUpdateGlobal { it.copy(pageTurnEffect = e) } }
            )
            GlassSegmentedControl(
                options = listOf(
                    ColumnMode.AUTO to "自动栏",
                    ColumnMode.SINGLE to "单栏",
                    ColumnMode.DOUBLE to "双栏"
                ),
                selected = config.columnMode,
                onSelect = { m -> if (canInteract()) onUpdateGlobal { it.copy(columnMode = m) } }
            )
            GlassSegmentedControl(
                options = listOf(
                    ReadingMode.PAGINATED to "左右翻页",
                    ReadingMode.SCROLLED to "上下滚动"
                ),
                selected = config.readingMode,
                onSelect = { m -> if (canInteract()) onUpdateGlobal { it.copy(readingMode = m) } }
            )
        }
    }

    run {
        val palette = LocalReaderPalette.current
        val fonts = remember(customFonts) { FontCatalog.allFonts(context, customFonts) }
        val activeFontName = fonts.firstOrNull { it.id == config.fontId }?.displayName ?: "系统衬线"

        CollapsibleSettingsCard(
            title = "阅读字体",
            summary = "当前：$activeFontName（共 ${fonts.size} 套）",
            defaultExpanded = false,
            canInteract = canInteract,
            trailing = {
                TextButton(onClick = { if (canInteract()) onImportFontClick() }) {
                    Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("导入")
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fonts.forEach { font ->
                    val selected = config.fontId == font.id
                    val family = remember(font.id, font.filePath) { FontCatalog.resolveFontFamily(context, font) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) palette.accent.copy(alpha = 0.14f) else palette.surfaceVariant.copy(alpha = 0.45f))
                            .border(
                                if (selected) 1.25.dp else 0.5.dp,
                                if (selected) palette.accent else palette.divider,
                                RoundedCornerShape(12.dp)
                            )
                            .luminaPressable {
                                if (!canInteract()) return@luminaPressable
                                onUpdateGlobal { it.copy(fontId = font.id) }
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("春风得意马蹄疾", fontFamily = family, fontSize = 16.sp, color = palette.textPrimary)
                            Text(
                                font.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) palette.accent else palette.textSecondary
                            )
                        }
                        if (font.sourceKind == FontSourceKind.CUSTOM) {
                            val entry = customFonts.firstOrNull { it.id == font.id }
                            if (entry != null) {
                                IconButton(
                                    onClick = { if (canInteract()) onRemoveFont(entry) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, "删除", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                        } else if (selected) {
                            Icon(Icons.Outlined.Check, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    run {
        val palette = LocalReaderPalette.current
        val convertLabel = when (config.chineseConvertMode) {
            ChineseConvertMode.NONE -> "原样"
            ChineseConvertMode.TO_SIMPLIFIED -> "简体"
            ChineseConvertMode.TO_TRADITIONAL -> "繁体"
        }
        SettingsSectionCard(
            title = "文字与画面",
            summary = "$convertLabel · 自动阅读 ${config.autoReadSpeedWpm}字/分"
        ) {
            GlassSegmentedControl(
                options = listOf(
                    ChineseConvertMode.NONE to "原样",
                    ChineseConvertMode.TO_SIMPLIFIED to "简体",
                    ChineseConvertMode.TO_TRADITIONAL to "繁体"
                ),
                selected = config.chineseConvertMode,
                onSelect = { m -> if (canInteract()) onUpdateGlobal { it.copy(chineseConvertMode = m) } }
            )
            SafeSettingsSlider(
                label = "自动阅读",
                value = config.autoReadSpeedWpm.toFloat(),
                range = 150f..900f,
                step = 50f,
                formatValue = { "${it.roundToInt()} 字/分" },
                canInteract = canInteract,
                onValueCommit = { v -> onUpdateGlobal { it.copy(autoReadSpeedWpm = v.roundToInt()) } }
            )
            HorizontalDivider(color = palette.divider.copy(alpha = 0.55f))
            MiniSwitch("深色柔化插图", config.softenImagesInDarkMode, canInteract) { v ->
                onUpdateGlobal { it.copy(softenImagesInDarkMode = v) }
            }
        }
    }
}

@Composable
private fun PurifyAndGestureSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        var showReplaceRulesDialog by remember { mutableStateOf(false) }
        var showTapGridDialog by remember { mutableStateOf(false) }
        SettingsSectionCard(
            title = "内容净化、智能分段与 9 宫格手势",
            summary = "${config.textLayoutPreset.label} · ${if (config.textPurifyEnabled) "净化已开" else "净化已关"}"
        ) {
            MiniSwitch("启用内容净化规则（去广告/水印/乱码）", config.textPurifyEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(textPurifyEnabled = v) }
            }
            MiniSwitch("智能分段与对话拆行（治好乱分段）", config.smartTypesettingEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(smartTypesettingEnabled = v) }
            }
            MiniSwitch("防盗章 / 乱码章自动换备用源修复", config.antiTheftAutoHealEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(antiTheftAutoHealEnabled = v) }
            }
            Text(
                text = "默认文体分类排版（阅读内可按单书独立覆盖）",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
            GlassSlidingPillRow(
                options = com.luminaread.app.data.prefs.TextLayoutPreset.entries.map { it to it.label },
                selected = config.textLayoutPreset,
                onSelect = { preset ->
                    if (canInteract()) onUpdateGlobal { it.copy(textLayoutPreset = preset) }
                },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = config.textLayoutPreset.desc,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { if (canInteract()) showReplaceRulesDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("管理净化规则库")
                }
                OutlinedButton(
                    onClick = { if (canInteract()) showTapGridDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("9 宫格触控热区")
                }
            }
        }
        if (showReplaceRulesDialog) {
            ReplaceRulesManagerDialog(
                onDismiss = { showReplaceRulesDialog = false },
                onShowMessage = {}
            )
        }
        if (showTapGridDialog) {
            com.luminaread.app.ui.reader.TapZoneGridEditorDialog(
                config = config,
                onDismiss = { showTapGridDialog = false },
                onApply = { useCustom, gridJson ->
                    onUpdateGlobal { it.copy(useCustomTapGrid = useCustom, customTapGridJson = gridJson) }
                }
            )
        }
    }
}

// ==================== 4. 有声听书（完整摊开） ====================

@Composable
private fun TtsSettingsSectionContent(
    config: ReaderConfig,
    ttsManager: TtsPlaybackManager,
    systemEngines: List<SystemTtsEngineInfo>,
    systemVoices: List<SystemTtsVoiceInfo>,
    customProfiles: List<com.luminaread.app.core.tts.CustomTtsProfile>,
    previewingKey: String?,
    isTestingProfile: Boolean,
    canInteract: () -> Boolean,
    onPreviewKeyChange: (String?) -> Unit,
    onApplyConfig: (ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onTestProfile: (com.luminaread.app.core.tts.CustomTtsProfile) -> Unit,
    onOpenAddDialog: (ExternalTtsPresetTemplate?) -> Unit,
    onOpenImportDialog: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    run {
        val engineLabel = when (config.ttsEngineType) {
            TtsEngineType.EDGE_NEURAL -> buildString {
                append("免费微软神经")
                append(if (config.ttsEdgeHighQuality) " · 96k 高清" else " · 48k 省流")
                if (config.ttsEdgeContextBatching) append(" · 连贯合成")
            }
            TtsEngineType.SYSTEM_LOCAL -> "系统引擎"
            TtsEngineType.CUSTOM_HTTP -> "外置接口"
        }
        SettingsSectionCard(
            title = "朗读引擎",
            summary = engineLabel
        ) {
            TtsEngineSelectorRow(
                config = config,
                canInteract = canInteract,
                onSelectEngine = { type -> onApplyConfig(config.copy(ttsEngineType = type)) }
            )
        }
    }

    run {
        val sectionTitle = when (config.ttsEngineType) {
            TtsEngineType.EDGE_NEURAL -> "云端音色与剧场"
            TtsEngineType.SYSTEM_LOCAL -> "系统引擎与语音"
            TtsEngineType.CUSTOM_HTTP -> "大模型预设与外置接口"
        }
        SettingsSectionCard(title = sectionTitle) {
            AnimatedContent(
                targetState = config.ttsEngineType,
                transitionSpec = {
                    val ms = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)
                    (fadeIn(tween(ms, easing = LuminaMotion.StandardEasing)) +
                        scaleIn(tween(ms, easing = LuminaMotion.StandardEasing), initialScale = 0.98f))
                        .togetherWith(fadeOut(tween(ms, easing = LuminaMotion.StandardEasing)))
                },
                label = "tts_engine_content"
            ) { engine ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (engine) {
                        TtsEngineType.EDGE_NEURAL -> TtsEdgeConfigSection(
                            config = config,
                            ttsManager = ttsManager,
                            previewingKey = previewingKey,
                            onPreviewKeyChange = onPreviewKeyChange,
                            onApplyConfig = onApplyConfig,
                            onShowMessage = onShowMessage,
                            canInteract = canInteract
                        )

                        TtsEngineType.SYSTEM_LOCAL -> TtsSystemConfigSection(
                            config = config,
                            systemEngines = systemEngines,
                            systemVoices = systemVoices,
                            onApplyConfig = onApplyConfig,
                            canInteract = canInteract
                        )

                        TtsEngineType.CUSTOM_HTTP -> TtsCustomHttpConfigSection(
                            config = config,
                            customProfiles = customProfiles,
                            isTestingProfile = isTestingProfile,
                            onTestProfile = onTestProfile,
                            onSelectProfile = { id -> onUpdateGlobal { it.copy(ttsActiveCustomProfileId = id) } },
                            onDeleteProfile = { id ->
                                val updated = customProfiles.filterNot { it.id == id }
                                onUpdateGlobal {
                                    it.copy(
                                        ttsCustomProfilesJson = encodeCustomTtsProfiles(updated),
                                        ttsActiveCustomProfileId = updated.firstOrNull()?.id.orEmpty()
                                    )
                                }
                            },
                            onOpenAddDialog = onOpenAddDialog,
                            onOpenImportDialog = onOpenImportDialog,
                            canInteract = canInteract
                        )
                    }
                }
            }
        }
    }

}

@Composable
private fun TtsPlaybackParamsSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onApplyConfig: (ReaderConfig) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        SettingsSectionCard(
            title = "播报参数与交互",
            summary = "语速 ${String.format(Locale.US, "%.2fx", config.ttsSpeechRate)} · 音调 ${String.format(Locale.US, "%.2fx", config.ttsPitch)}"
        ) {
            Text(
                text = "听书播放时，音量键自动归还系统调节音量；停止后恢复翻页。",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
            TtsPlaybackParamsSection(
                config = config,
                onApplyConfig = onApplyConfig,
                canInteract = canInteract
            )
        }
    }
}

// ==================== 动效与书架（归属外观） ====================

@Composable
private fun MotionAndShelfSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    run {
        val motionLabel = when (config.motionStyle) {
            MotionStyle.OFF -> "关闭"
            MotionStyle.STANDARD -> "标准"
            MotionStyle.FLUID -> "流体弹性"
        }
        SettingsSectionCard(
            title = "流体动效与触感",
            summary = "$motionLabel · ${String.format(Locale.US, "%.2f", config.motionSpeedScale)}x"
        ) {
            GlassSegmentedControl(
                options = listOf(
                    MotionStyle.OFF to "关闭",
                    MotionStyle.STANDARD to "标准",
                    MotionStyle.FLUID to "流体弹性"
                ),
                selected = config.motionStyle,
                onSelect = { s -> if (canInteract()) onUpdateGlobal { it.copy(motionStyle = s) } }
            )
            LuminaAnimatedExpand(visible = config.motionStyle != MotionStyle.OFF) {
                SafeSettingsSlider(
                    label = "速度倍率",
                    value = config.motionSpeedScale,
                    range = 0.6f..1.4f,
                    step = 0.1f,
                    formatValue = { "${String.format(Locale.US, "%.2f", it)}x" },
                    canInteract = canInteract,
                    onValueCommit = { v -> onUpdateGlobal { it.copy(motionSpeedScale = v) } }
                )
            }
            MiniSwitch("按压缩放", config.pressScaleEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(pressScaleEnabled = v) }
            }
            MiniSwitch("错落入场", config.staggerAnimationEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(staggerAnimationEnabled = v) }
            }
            MiniSwitch("触感反馈", config.hapticsEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(hapticsEnabled = v) }
            }
        }
    }

    run {
        val densityLabel = when (config.shelfDensity) {
            ShelfDensity.COMPACT -> "紧凑"
            ShelfDensity.COMFORTABLE -> "均衡"
            ShelfDensity.SPACIOUS -> "宽松"
        }
        SettingsSectionCard(
            title = "书架界面",
            summary = "$densityLabel · ${if (config.showHeroBanner) "横条开" else "横条关"}"
        ) {
            GlassSegmentedControl(
                options = listOf(
                    ShelfDensity.COMPACT to "紧凑",
                    ShelfDensity.COMFORTABLE to "均衡",
                    ShelfDensity.SPACIOUS to "宽松"
                ),
                selected = config.shelfDensity,
                onSelect = { d -> if (canInteract()) onUpdateGlobal { it.copy(shelfDensity = d) } }
            )
            MiniSwitch("继续阅读横条", config.showHeroBanner, canInteract) { v ->
                onUpdateGlobal { it.copy(showHeroBanner = v) }
            }
            if (config.showHeroBanner) {
                MiniSwitch("沉浸大书房（莫兰迪封面柔光）", config.shelfStudyHeroEnabled, canInteract) { v ->
                    onUpdateGlobal { it.copy(shelfStudyHeroEnabled = v) }
                }
            }
            MiniSwitch("低清封面相框", config.smartCoverFraming, canInteract) { v ->
                onUpdateGlobal { it.copy(smartCoverFraming = v) }
            }
        }
    }
}

// ==================== 操控与屏幕（归属阅读） ====================

@Composable
private fun ReadingInteractionSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        val tapLabel = when (config.tapZoneScheme) {
            TapZoneScheme.STANDARD_THREE_COL -> "标准"
            TapZoneScheme.LEFT_HAND -> "左手"
            TapZoneScheme.RIGHT_HAND -> "右手"
            TapZoneScheme.EDGE_ONLY -> "边缘"
        }
        val statusLabel = when (config.statusBarMode) {
            StatusBarMode.HIDE_IN_READER -> "阅读隐藏"
            StatusBarMode.ALWAYS_HIDE -> "全程隐藏"
            StatusBarMode.ALWAYS_SHOW -> "始终显示"
        }
        SettingsSectionCard(
            title = "翻页与屏幕",
            summary = "$tapLabel · ${if (config.volumeKeyTurnPage) "音量翻页" else "触控翻页"} · $statusLabel"
        ) {
            GlassSegmentedControl(
                options = listOf(
                    TapZoneScheme.STANDARD_THREE_COL to "标准",
                    TapZoneScheme.LEFT_HAND to "左手",
                    TapZoneScheme.RIGHT_HAND to "右手",
                    TapZoneScheme.EDGE_ONLY to "边缘"
                ),
                selected = config.tapZoneScheme,
                onSelect = { t -> if (canInteract()) onUpdateGlobal { it.copy(tapZoneScheme = t) } }
            )
            MiniSwitch("专注聚光带", config.focusGuideEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(focusGuideEnabled = v) }
            }
            MiniSwitch("音量键翻页", config.volumeKeyTurnPage, canInteract) { v ->
                onUpdateGlobal { it.copy(volumeKeyTurnPage = v) }
            }
            MiniSwitch("屏幕常亮", config.keepScreenOn, canInteract) { v ->
                onUpdateGlobal { it.copy(keepScreenOn = v) }
            }
            MiniSwitch("在线阅读自动加入书架", config.autoAddOnlineBookToShelf, canInteract) { v ->
                onUpdateGlobal { it.copy(autoAddOnlineBookToShelf = v) }
            }
            HorizontalDivider(color = palette.divider.copy(alpha = 0.55f))
            GlassSegmentedControl(
                options = listOf(
                    StatusBarMode.HIDE_IN_READER to "阅读隐藏",
                    StatusBarMode.ALWAYS_HIDE to "全程隐藏",
                    StatusBarMode.ALWAYS_SHOW to "始终显示"
                ),
                selected = config.statusBarMode,
                onSelect = { m -> if (canInteract()) onUpdateGlobal { it.copy(statusBarMode = m) } }
            )
            MiniSwitch("铺满挖孔区域", config.extendIntoCutout, canInteract) { v ->
                onUpdateGlobal { it.copy(extendIntoCutout = v) }
            }
        }
    }
}

// ==================== 漫画默认偏好 ====================

@Composable
private fun ComicSettingsSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    run {
        val mode = config.comicReadingMode
        val modeLabel = when (mode) {
            "RTL" -> "日漫右→左"
            "LTR" -> "普漫左→右"
            else -> "条漫"
        }
        SettingsSectionCard(
            title = "漫画阅读默认",
            summary = "$modeLabel · ${if (config.comicDoublePageOnTablet) "平板双页开" else "单页"}"
        ) {
            GlassSegmentedControl(
                options = listOf(
                    "WEBTOON" to "条漫",
                    "RTL" to "日漫右→左",
                    "LTR" to "普漫左→右"
                ),
                selected = mode,
                onSelect = { m -> if (canInteract()) onUpdateGlobal { it.copy(comicReadingMode = m) } }
            )
            MiniSwitch("平板横屏智能双页", config.comicDoublePageOnTablet, canInteract) { v ->
                onUpdateGlobal { it.copy(comicDoublePageOnTablet = v) }
            }
            MiniSwitch("看漫保持屏幕常亮", config.comicKeepScreenOn, canInteract) { v ->
                onUpdateGlobal { it.copy(comicKeepScreenOn = v) }
            }
            SafeSettingsSlider(
                label = "默认夜间压暗",
                value = config.comicNightDimAlpha,
                range = 0f..0.45f,
                step = 0.05f,
                formatValue = { "${(it * 100).roundToInt()}%" },
                canInteract = canInteract,
                onValueCommit = { v -> onUpdateGlobal { it.copy(comicNightDimAlpha = v) } }
            )
        }
    }
}

// ==================== 6. 词典系统 ====================

@Composable
private fun SystemDictAndLogsSectionContent(
    dictReady: Boolean,
    testQuery: String,
    isTestingDict: Boolean,
    testResult: DictLookupResult?,
    testError: String?,
    importEntries: List<ImportLogEntry>,
    canInteract: () -> Boolean,
    onTestQueryChange: (String) -> Unit,
    onRunDictTest: () -> Unit,
    onClearLogs: () -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        CollapsibleSettingsCard(
            title = "离线双词典",
            summary = if (dictReady) "已就绪 · 点击展开测试查词" else "按需解压 · 点击展开测试",
            defaultExpanded = true,
            canInteract = canInteract
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (dictReady) Color(0xFF4B8E5C) else Color(0xFFD99A2B))
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (dictReady) "已就绪" else "首次查词按需解压",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = testQuery,
                    onValueChange = onTestQueryChange,
                    placeholder = { Text("输入测试词") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null, tint = palette.textSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.divider
                    ),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { if (canInteract()) onRunDictTest() },
                    enabled = !isTestingDict && testQuery.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(50.dp)
                ) {
                    if (isTestingDict) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    else Text("查词")
                }
            }
            testResult?.let { res ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.surfaceVariant.copy(alpha = 0.55f))
                        .padding(10.dp)
                ) {
                    Text(res.word, style = MaterialTheme.typography.titleMedium, color = palette.accent)
                    if (res.translation.isNotBlank()) {
                        Text(res.translation, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                    }
                }
            }
            testError?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = Color(0xFFB84C4C)) }
        }
    }

    run {
        val palette = LocalReaderPalette.current
        CollapsibleSettingsCard(
            title = "导入诊断日志",
            summary = "${importEntries.size}/20 条",
            defaultExpanded = false,
            canInteract = canInteract,
            trailing = {
                if (importEntries.isNotEmpty()) {
                    TextButton(onClick = { if (canInteract()) onClearLogs() }) { Text("清空") }
                }
            }
        ) {
            if (importEntries.isEmpty()) {
                Text("暂无记录", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            } else {
                val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    importEntries.forEach { entry -> ImportLogRow(entry, timeFmt, canInteract) }
                }
            }
        }
    }
}

@Composable
private fun SystemStorageAndAboutSectionContent(
    booksBytes: Long,
    legacyVoiceBytes: Long,
    cacheBytes: Long,
    canInteract: () -> Boolean,
    onClearCache: () -> Unit,
    onVacuumDatabase: () -> Unit,
    config: ReaderConfig,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        val summary = if (legacyVoiceBytes > 0L) {
            "书库 ${formatBytes(booksBytes)} · 缓存 ${formatBytes(cacheBytes)} · 旧语音残留 ${formatBytes(legacyVoiceBytes)}"
        } else {
            "书库 ${formatBytes(booksBytes)} · 缓存 ${formatBytes(cacheBytes)}"
        }
        SettingsSectionCard(
            title = "存储与缓存",
            summary = summary
        ) {
            // Apple 风格分段彩色占比进度条
            val totalBytes = (booksBytes + cacheBytes + legacyVoiceBytes).coerceAtLeast(1L).toFloat()
            val bookRatio = (booksBytes / totalBytes).coerceIn(0f, 1f)
            val cacheRatio = (cacheBytes / totalBytes).coerceIn(0f, 1f)
            val legacyRatio = (legacyVoiceBytes / totalBytes).coerceIn(0f, 1f)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.divider.copy(alpha = 0.45f))
            ) {
                if (bookRatio > 0.01f) {
                    Box(modifier = Modifier.weight(bookRatio).fillMaxHeight().background(palette.accent))
                }
                if (cacheRatio > 0.01f) {
                    Box(modifier = Modifier.weight(cacheRatio).fillMaxHeight().background(Color(0xFF5A9BD5)))
                }
                if (legacyRatio > 0.01f) {
                    Box(modifier = Modifier.weight(legacyRatio).fillMaxHeight().background(Color(0xFFB84C4C)))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(palette.accent))
                        Text("书库", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    }
                    Text(formatBytes(booksBytes), style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF5A9BD5)))
                        Text("缓存", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    }
                    Text(formatBytes(cacheBytes), style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                }
                if (legacyVoiceBytes > 0L) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFB84C4C)))
                            Text("旧语音", style = MaterialTheme.typography.labelSmall, color = Color(0xFFB84C4C))
                        }
                        Text(formatBytes(legacyVoiceBytes), style = MaterialTheme.typography.titleMedium, color = Color(0xFFB84C4C))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { if (canInteract()) onVacuumDatabase() },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("整理库", color = palette.textPrimary, style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = { if (canInteract()) onClearCache() },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceVariant)
                    ) {
                        Icon(Icons.Outlined.CleaningServices, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("清理", color = palette.textPrimary)
                    }
                }
            }
        }
    }

    run {
        val context = LocalContext.current
        val palette = LocalReaderPalette.current
        val scope = rememberCoroutineScope()
        val updateManager = remember(context) { AppServices.get(context).appUpdateManager }
        var isChecking by remember { mutableStateOf(false) }
        var foundRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
        var statusNote by remember { mutableStateOf<String?>(null) }
        var downloadPct by remember { mutableStateOf<Int?>(null) }
        var pendingInstallApk by remember { mutableStateOf<java.io.File?>(null) }

        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        androidx.compose.runtime.DisposableEffect(lifecycleOwner, pendingInstallApk) {
            val apkToInstall = pendingInstallApk
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME &&
                    apkToInstall != null &&
                    apkToInstall.isFile &&
                    updateManager.canRequestPackageInstalls()
                ) {
                    pendingInstallApk = null
                    context.startActivity(updateManager.buildInstallApkIntent(apkToInstall))
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        GlassSurface(tier = GlassTier.CARD, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("LuminaRead", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} · Apache-2.0 · ${updateManager.githubRepo}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                    Button(
                        onClick = {
                            if (!canInteract() || isChecking) return@Button
                            isChecking = true
                            statusNote = null
                            scope.launch {
                                val res = updateManager.checkLatestRelease(
                                    lastCheckedAt = 0L,
                                    ignoredVersion = "",
                                    useMirrorFallback = config.updateUseMirrorFallback,
                                    force = true
                                )
                                isChecking = false
                                onUpdateGlobal { it.copy(updateLastCheckedAt = System.currentTimeMillis()) }
                                when (res) {
                                    is UpdateCheckResult.UpdateAvailable -> {
                                        foundRelease = res.release
                                        statusNote = "发现新版本 v${res.release.versionName}"
                                    }
                                    is UpdateCheckResult.UpToDate -> {
                                        foundRelease = null
                                        statusNote = "已是最新版本"
                                    }
                                    is UpdateCheckResult.Error -> {
                                        statusNote = "检查失败：${res.message}"
                                    }
                                    is UpdateCheckResult.Skipped -> Unit
                                }
                            }
                        },
                        enabled = !isChecking && downloadPct == null,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                    ) {
                        if (isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = ReaderThemes.contrastTextOn(palette.accent)
                            )
                        } else {
                            Text("检查更新", color = ReaderThemes.contrastTextOn(palette.accent))
                        }
                    }
                }

                MiniSwitch(
                    title = "国内加速镜像回退",
                    checked = config.updateUseMirrorFallback,
                    canInteract = canInteract
                ) { v ->
                    onUpdateGlobal { it.copy(updateUseMirrorFallback = v) }
                }

                statusNote?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = palette.accent)
                }

                foundRelease?.let { release ->
                    val cachedApk = remember(release, downloadPct) { updateManager.findCachedApk(release) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                downloadPct != null -> "下载中 $downloadPct%"
                                cachedApk != null -> "安装包已就绪，点击立即安装"
                                else -> "点击下载并安装 v${release.versionName}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textPrimary
                        )
                        if (release.apkDownloadUrl.isNotBlank()) {
                            TextButton(
                                enabled = downloadPct == null,
                                onClick = {
                                    val readyApk = updateManager.findCachedApk(release)
                                    if (readyApk != null) {
                                        if (!updateManager.canRequestPackageInstalls()) {
                                            pendingInstallApk = readyApk
                                            onShowMessage("请允许「安装未知应用」，返回后将自动安装")
                                            context.startActivity(updateManager.buildInstallPermissionIntent())
                                        } else {
                                            context.startActivity(updateManager.buildInstallApkIntent(readyApk))
                                        }
                                        return@TextButton
                                    }
                                    scope.launch {
                                        downloadPct = 0
                                        val res = updateManager.downloadAndPrepareApk(
                                            release = release,
                                            useMirrorFallback = config.updateUseMirrorFallback
                                        ) { downloaded, total ->
                                            if (total > 0L) {
                                                downloadPct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                            }
                                        }
                                        downloadPct = null
                                        res.fold(
                                            onSuccess = { apk ->
                                                if (!updateManager.canRequestPackageInstalls()) {
                                                    pendingInstallApk = apk
                                                    onShowMessage("请允许「安装未知应用」，返回后将自动安装")
                                                    context.startActivity(updateManager.buildInstallPermissionIntent())
                                                } else {
                                                    context.startActivity(updateManager.buildInstallApkIntent(apk))
                                                }
                                            },
                                            onFailure = { onShowMessage("下载失败：${it.message}") }
                                        )
                                    }
                                }
                            ) {
                                Text(if (cachedApk != null) "立即安装" else "立即更新", color = palette.accent)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==================== 可复用防误触组件 ====================

/**
 * 丝滑高度伸缩大类折叠单元（v2.2.0）：
 * - 每个大类作为单一稳定 LazyColumn item 存在，外层零绘制开销 Column 包裹「独立毛玻璃折叠头 + LuminaAnimatedExpand」；
 * - 严格零嵌套 GlassSurface，收起后退出动画完毕即自动销毁子项；
 * - 展开/收起全程 120Hz 连续高度伸缩，底部大类顺滑跟移彻底消除“闪现跳屏”；
 * - 箭头旋转与按压缩放均在 graphicsLayer 渲染阶段直读（0 重组）。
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
    item(key = "grp_acc_$groupKey", contentType = "group_accordion") {
        val palette = LocalReaderPalette.current
        val config = LocalLuminaConfig.current
        val chevronRotationState = animateFloatAsState(
            targetValue = if (expanded) 180f else 0f,
            animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.78f, stiffnessBase = 440f),
            label = "grp_chevron_$groupKey"
        )
        val badgeColorSpec = tween<Color>(
            durationMillis = LuminaMotion.durationMs(160, config).coerceAtLeast(1),
            easing = LuminaMotion.StandardEasing
        )
        val badgeBg by animateColorAsState(
            targetValue = if (expanded) {
                palette.accent.copy(alpha = if (palette.isDark) 0.24f else 0.14f)
            } else {
                palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.75f else 0.90f)
            },
            animationSpec = badgeColorSpec,
            label = "grp_badge_$groupKey"
        )
        val accentOrSecondary by animateColorAsState(
            targetValue = if (expanded) palette.accent else palette.textSecondary,
            animationSpec = badgeColorSpec,
            label = "grp_tint_$groupKey"
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (first) 2.dp else 6.dp)
        ) {
            GlassSurface(
                tier = GlassTier.CARD,
                modifier = Modifier
                    .fillMaxWidth()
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
                            .clip(RoundedCornerShape(10.dp))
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

            LuminaAnimatedExpand(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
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
                .padding(horizontal = 16.dp, vertical = 15.dp),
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
            HorizontalDivider(color = palette.divider.copy(alpha = 0.42f))
            content()
        }
    }
}

@Composable
private fun ImportLogRow(entry: ImportLogEntry, timeFmt: SimpleDateFormat, canInteract: () -> Boolean) {
    val palette = LocalReaderPalette.current
    var expanded by remember { mutableStateOf(false) }
    val color = if (entry.success) Color(0xFF3E8457) else Color(0xFFB84C4C)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.08f))
            .border(0.5.dp, color.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
            .clickable { if (canInteract() && entry.detail.isNotBlank()) expanded = !expanded }
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (entry.success) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                null,
                tint = color,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                entry.fileName.ifBlank { "未知文件" },
                style = MaterialTheme.typography.labelLarge,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(timeFmt.format(Date(entry.timestampMs)), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        }
        Text(entry.summary, style = MaterialTheme.typography.labelMedium, color = if (entry.success) palette.textSecondary else color)
        if (expanded && entry.detail.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(entry.detail, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        }
    }
}

@Composable
private fun CollapsibleSettingsCard(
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

    GlassSurface(tier = GlassTier.CARD, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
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

            LuminaAnimatedExpand(visible = expanded) {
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
private fun MiniSwitch(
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

private fun folderSize(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    return String.format(Locale.US, "%.2f MB", kb / 1024.0)
}
