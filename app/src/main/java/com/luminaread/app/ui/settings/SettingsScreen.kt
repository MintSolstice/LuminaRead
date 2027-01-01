package com.luminaread.app.ui.settings

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import com.luminaread.app.ui.glass.LocalIsActiveTab
import com.luminaread.app.ui.glass.luminaSelectionPop
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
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
import com.luminaread.app.ui.glass.GlassOpticalRole
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalBottomBarClearance
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.readableAccentOnGlass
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
 * LuminaRead v3.2.9 统一设置页（iOS 风格二级子页推入导航）：
 * - 彻底摒弃多卡手风琴动态改高导致的卡顿与跳动；
 * - 一级页为疏密舒展的状态概览卡 + 强调色琉璃图标入口卡，点击后 120Hz 视差横滑推入独立二级子页；
 * - 支持系统侧滑手势返回（`BackHandler`）与顶栏返回钮。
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

internal enum class SettingsSubPage(
    val categoryName: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector
) {
    APPEARANCE_THEME("APPEARANCE", "视觉主题与配色", "纸韵主题、清透强调色、纸张肌理与自定义调色", Icons.Outlined.Palette),
    APPEARANCE_GLASS("APPEARANCE", "液态玻璃与光场", "实时预览、控件质感、玻璃材质与光场流光", Icons.Outlined.BlurOn),
    APPEARANCE_MOTION_SHELF("APPEARANCE", "动效与书架陈列", "流体弹性动效、触感反馈、书架样式与续读区形态", Icons.Outlined.Animation),

    READING_TYPO("READING", "小说排版与字体", "字号行距、仿真翻页与自定义字体", Icons.AutoMirrored.Outlined.MenuBook),
    READING_PURIFY("READING", "净化与智能分段", "内容净化、防盗换源与文体排版", Icons.Outlined.AutoFixHigh),
    READING_CONTROL("READING", "翻页、触控与屏幕", "点按与 9 宫格、触控笔、音量键与状态栏", Icons.Outlined.TouchApp),
    READING_COMIC("READING", "漫画阅读偏好", "条漫 / 单页 / 日漫方向、平板双页与夜间柔暗", Icons.Outlined.ViewCarousel),

    TTS_ENGINE("TTS", "朗读引擎与音色", "微软神经高清、多角色剧场、系统本地与自定义接口", Icons.Outlined.Headphones),
    TTS_PARAMS("TTS", "播报参数与交互", "语速音调调节、点字跳读与听书交互习惯", Icons.Outlined.Tune),

    AI_IDENTITY_MODEL("AI_COMPANION", "伴读形象与模型", "自定义伴读昵称头像与大模型接口", Icons.Outlined.AutoAwesome),
    AI_PERSONA_TOKEN("AI_COMPANION", "人设口吻与记忆范围", "对话人格设定、本地回忆检索与上下文轮数", Icons.Outlined.Tune),

    SYS_STORAGE_ABOUT("SYSTEM", "存储与版本更新", "书库缓存清理、数据库压缩整理与新版本检测", Icons.Outlined.Storage),
    SYS_CLOUD_SYNC("SYSTEM", "云同步与备份", "百度网盘 / WebDAV 多端同步与本地备份恢复", Icons.Outlined.CloudSync),
    SYS_DICT_LOGS("SYSTEM", "离线词典与导入诊断", "双语离线词典查词测试与最近导入错误日志", Icons.Outlined.Translate)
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
    val isActiveTab = LocalIsActiveTab.current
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
    var activeSubPage by rememberSaveable { mutableStateOf<SettingsSubPage?>(null) }

    // 仅当前激活为设置 Tab 时才响应二级子页返回键，根治在书架/统计/书源按返回误关设置子页的跨 Tab 劫持 Bug
    BackHandler(enabled = isActiveTab && !layout.isExpanded && activeSubPage != null) {
        activeSubPage = null
    }
    LaunchedEffect(selectedCategory) {
        onCategoryChanged(selectedCategory.name)
        if (activeSubPage != null && activeSubPage?.categoryName != selectedCategory.name) {
            activeSubPage = null
        }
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
            // 3A：iPadOS 悬浮液态玻璃分级目录树 + 右侧直达具体设置面板（彻底告别 70% 空白死白长柱与二次空壳入口）
            val currentExpandedSubPage = activeSubPage
                ?: remember(selectedCategory) {
                    SettingsSubPage.entries.firstOrNull { it.categoryName == selectedCategory.name }
                        ?: SettingsSubPage.APPEARANCE_THEME
                }
            val sideNavGlaze = remember(palette.accent, palette.textPrimary, palette.isDark, palette.surface, config) {
                AccentGlazeTokens.navigation(
                    accent = palette.accent,
                    textPrimary = palette.textPrimary,
                    isDark = palette.isDark,
                    config = config,
                    surfaceColor = palette.surface
                )
            }
            val sideColorSpec = LuminaMotion.colorSpec(140, config)
            val sideItemShape = remember(config.cornerRadiusStyle) {
                luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 4.dp).coerceAtLeast(10.dp))
            }
            val navListState = rememberLazyListState()

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = startPad, end = endPad, top = adaptiveInsets.topInset + 14.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // 左侧清透液态玻璃分级目录树（GlassTier.CARD 融入主壳体空间天窗光场，告别实心死白柱）
                GlassSurface(
                    tier = GlassTier.CARD,
                    modifier = Modifier
                        .width(layout.settingsDualPaneNavWidthDp)
                        .fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "设置",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = FontFamily.Serif,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 22.sp,
                                    letterSpacing = (-0.3).sp
                                ),
                                color = palette.textPrimary
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = palette.textSecondary.copy(alpha = 0.85f)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))

                        LazyColumn(
                            state = navListState,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            contentPadding = PaddingValues(bottom = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            SettingsCategory.entries.forEachIndexed { catIdx, cat ->
                                val subPages = SettingsSubPage.entries.filter { it.categoryName == cat.name }
                                item(key = "cat_hdr_${cat.name}", contentType = "settings_tree_group") {
                                    Text(
                                        text = cat.title,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 0.6.sp
                                        ),
                                        color = palette.textSecondary.copy(alpha = 0.78f),
                                        modifier = Modifier.padding(
                                            start = 10.dp,
                                            top = if (catIdx == 0) 0.dp else 8.dp,
                                            bottom = 2.dp
                                        )
                                    )
                                }
                                items(
                                    items = subPages,
                                    key = { "tree_${it.name}" },
                                    contentType = { "settings_tree_item" }
                                ) { sp ->
                                    val selected = currentExpandedSubPage == sp
                                    val itemTint by animateColorAsState(
                                        targetValue = if (selected) sideNavGlaze.contentColor else palette.textSecondary,
                                        animationSpec = sideColorSpec,
                                        label = "settings_tree_tint"
                                    )
                                    val itemTextColor by animateColorAsState(
                                        targetValue = if (selected) sideNavGlaze.contentColor else palette.textPrimary,
                                        animationSpec = sideColorSpec,
                                        label = "settings_tree_text"
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(36.dp)
                                            .then(
                                                if (selected) {
                                                    Modifier
                                                        .clip(sideItemShape)
                                                        .background(sideNavGlaze.fillBrush, sideItemShape)
                                                        .background(sideNavGlaze.specularBrush, sideItemShape)
                                                        .border(0.75.dp, sideNavGlaze.borderBrush, sideItemShape)
                                                } else {
                                                    Modifier.clip(sideItemShape)
                                                }
                                            )
                                            .luminaPressable(pressedScale = 0.985f) {
                                                selectedCategory = cat
                                                activeSubPage = sp
                                            }
                                            .padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                                    ) {
                                        Icon(
                                            imageVector = sp.icon,
                                            contentDescription = null,
                                            tint = itemTint,
                                            modifier = Modifier
                                                .size(17.dp)
                                                .luminaSelectionPop(selected)
                                        )
                                        Text(
                                            text = sp.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = itemTextColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 右侧宽幅直达真实设置内容区：>= 1080dp 自动双列卡片流（上限 960dp），窄宽屏居中 680dp 消灭面条行
                val useWideDualColumn = layout.widthDp >= 1080.dp
                val detailMaxWidth = if (useWideDualColumn) 960.dp else 680.dp
                AnimatedContent(
                    targetState = currentExpandedSubPage,
                    transitionSpec = {
                        if (LuminaMotion.isMotionDisabled(config) || animMs <= 0) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            val sign = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                            (slideInVertically(tween(animMs, easing = LuminaMotion.StandardEasing)) { sign * 20 } +
                                fadeIn(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)))
                                .togetherWith(
                                    slideOutVertically(tween(animMs, easing = LuminaMotion.ExitEasing)) { -sign * 16 } +
                                        fadeOut(LuminaMotion.exitAlphaSpec(LuminaMotion.QUICK_MS, config))
                                )
                        }
                    },
                    label = "settings_expanded_detail_pane",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) { targetSubPage ->
                    val targetCat = SettingsCategory.entries.firstOrNull { it.name == targetSubPage.categoryName }
                        ?: selectedCategory
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        SettingsCategoryPane(
                            category = targetCat,
                            activeSubPage = targetSubPage,
                            onOpenSubPage = { activeSubPage = it },
                            onCloseSubPage = { activeSubPage = null },
                            showInlineSubPageHeader = true,
                            directDetailOnly = true,
                            useWideDualColumn = useWideDualColumn,
                            config = config,
                            customFonts = prefState.customFonts,
                            contentPadding = PaddingValues(top = 2.dp, bottom = bottomClearance.coerceAtLeast(36.dp)),
                            initialScroll = getCategoryScroll("sub_${targetSubPage.name}"),
                            onSaveScroll = { i, o -> saveCategoryScroll("sub_${targetSubPage.name}", i, o) },
                            onUpdateGlobal = updateGlobal,
                            onImportFont = onImportFont,
                            onRemoveFont = onRemoveFont,
                            onShowMessage = onShowMessage,
                            modifier = Modifier
                                .fillMaxHeight()
                                .widthIn(max = detailMaxWidth)
                                .fillMaxWidth()
                        )
                    }
                }
            }
        } else {
            val categoryOptions = remember { SettingsCategory.entries.map { it to it.title } }
            val currentSubPage = activeSubPage?.takeIf { it.categoryName == selectedCategory.name }
            val mobileScrollOverlapState = com.luminaread.app.ui.glass.rememberHeaderScrollOverlapState(
                resetKey = selectedCategory to currentSubPage
            )
            FloatingGlassHeaderScaffold(
                defaultHeaderHeight = if (currentSubPage != null) 64.dp else 104.dp,
                headerHorizontalStart = startPad,
                headerHorizontalEnd = endPad,
                headerTopPadding = 6.dp,
                extraTopClearance = 8.dp,
                scrollResetKey = selectedCategory to currentSubPage,
                scrollOverlapState = mobileScrollOverlapState,
                headerContent = { headerBackdrop ->
                    val headerMotionDisabled = LuminaMotion.isMotionDisabled(config) || animMs <= 0
                    val headerAnimMs = LuminaMotion.durationMs(LuminaMotion.SETTINGS_HEADER_MS, config)
                    GlassSurface(
                        tier = GlassTier.CHROME,
                        backdrop = headerBackdrop,
                        scrollAdaptive = true,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        AnimatedContent(
                            targetState = currentSubPage,
                            transitionSpec = {
                                if (headerMotionDisabled || headerAnimMs <= 0) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else {
                                    val enteringSub = targetState != null
                                    val fadeSpec = LuminaMotion.alphaSpec(LuminaMotion.SETTINGS_HEADER_MS, config)
                                    val exitFadeSpec = LuminaMotion.exitAlphaSpec(LuminaMotion.SETTINGS_HEADER_MS, config)
                                    val slideSpec = LuminaMotion.settingsSubPageSlideSpec(config)
                                    (slideInHorizontally(slideSpec) { fullW ->
                                        if (enteringSub) fullW / 14 else -fullW / 14
                                    } + fadeIn(fadeSpec))
                                        .togetherWith(
                                            slideOutHorizontally(slideSpec) { fullW ->
                                                if (enteringSub) -fullW / 14 else fullW / 14
                                            } + fadeOut(exitFadeSpec)
                                        ).using(
                                            SizeTransform(clip = true) { _, _ ->
                                                LuminaMotion.intSizeSpring(config)
                                            }
                                        )
                                }
                            },
                            label = "settings_header_mode"
                        ) { subPage ->
                            if (subPage != null) {
                                val backPillShape = remember { CircleShape }
                                val catBadgeShape = remember { luminaCapsuleShape() }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(backPillShape)
                                            .background(palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.11f), backPillShape)
                                            .border(0.65.dp, palette.accent.copy(alpha = if (palette.isDark) 0.34f else 0.22f), backPillShape)
                                            .luminaPressable(pressedScale = 0.92f) { activeSubPage = null },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                            contentDescription = "返回设置",
                                            tint = readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Text(
                                        text = subPage.title,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp
                                        ),
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(catBadgeShape)
                                            .background(palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.10f), catBadgeShape)
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = selectedCategory.title,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary)
                                        )
                                    }
                                }
                            } else {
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
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = palette.textSecondary.copy(alpha = 0.85f)
                                        )
                                    }

                                    GlassSegmentedControl(
                                        options = categoryOptions,
                                        selected = selectedCategory,
                                        onSelect = {
                                            selectedCategory = it
                                            activeSubPage = null
                                        },
                                        height = 38.dp,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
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
                                        slideOutHorizontally(tween(animMs, easing = LuminaMotion.ExitEasing)) { -sign * 24 } +
                                            fadeOut(LuminaMotion.exitAlphaSpec(LuminaMotion.QUICK_MS, config))
                                    )
                            }
                        },
                        label = "settings_mobile_pane",
                        modifier = Modifier.fillMaxSize()
                    ) { cat ->
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            SettingsCategoryPane(
                                category = cat,
                                activeSubPage = activeSubPage?.takeIf { it.categoryName == cat.name },
                                onOpenSubPage = { activeSubPage = it },
                                onCloseSubPage = { activeSubPage = null },
                                showInlineSubPageHeader = false,
                                config = config,
                                customFonts = prefState.customFonts,
                                contentPadding = PaddingValues(
                                    start = startPad,
                                    end = endPad,
                                    top = topHeaderClearance,
                                    bottom = bottomClearance
                                ),
                                initialScroll = getCategoryScroll(cat.name),
                                onSaveScroll = { i, o -> saveCategoryScroll(cat.name, i, o) },
                                onSyncHeaderOverlap = { idx, off ->
                                    mobileScrollOverlapState.updateFromScroll(idx, off)
                                },
                                onUpdateGlobal = updateGlobal,
                                onImportFont = onImportFont,
                                onRemoveFont = onRemoveFont,
                                onShowMessage = onShowMessage,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .widthIn(max = 680.dp)
                                    .fillMaxWidth()
                            )
                        }
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun SettingsCategoryPane(
    category: SettingsCategory,
    activeSubPage: SettingsSubPage?,
    onOpenSubPage: (SettingsSubPage) -> Unit,
    onCloseSubPage: () -> Unit,
    showInlineSubPageHeader: Boolean,
    directDetailOnly: Boolean = false,
    useWideDualColumn: Boolean = false,
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    contentPadding: PaddingValues,
    initialScroll: Pair<Int, Int> = 0 to 0,
    onSaveScroll: (Int, Int) -> Unit = { _, _ -> },
    onSyncHeaderOverlap: ((Int, Int) -> Unit)? = null,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onImportFont: (Uri) -> Unit,
    onRemoveFont: (CustomFontEntry) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val services = remember(context) { AppServices.get(context) }
    val ttsManager = services.ttsManager
    val prefetchStrategy = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = 3) }
    val hubListState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialScroll.first,
        initialFirstVisibleItemScrollOffset = initialScroll.second,
        prefetchStrategy = prefetchStrategy
    )
    androidx.compose.runtime.DisposableEffect(category, hubListState) {
        onDispose {
            onSaveScroll(hubListState.firstVisibleItemIndex, hubListState.firstVisibleItemScrollOffset)
        }
    }
    val scope = rememberCoroutineScope()
    val isCompact = LocalWindowLayoutState.current.isCompact

    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            scope.launch {
                val persisted = withContext(Dispatchers.IO) {
                    runCatching {
                        val dir = File(context.filesDir, "wallpapers").apply { mkdirs() }
                        val outFile = File(dir, "app_wallpaper_${System.currentTimeMillis()}.img")
                        dir.listFiles()?.filter { it.name.startsWith("app_wallpaper_") }?.forEach { it.delete() }
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            outFile.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (outFile.exists() && outFile.length() > 0L) android.net.Uri.fromFile(outFile).toString() else uri.toString()
                    }.getOrDefault(uri.toString())
                }
                onUpdateGlobal { it.copy(appWallpaperUri = persisted) }
            }
        }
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

    val importEntries by ImportDiagnostics.entriesFlow.collectAsStateWithLifecycle()
    var dictReady by remember { mutableStateOf(services.offlineDictManager.isReady()) }
    var testQuery by remember { mutableStateOf("") }
    var isTestingDict by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<DictLookupResult?>(null) }
    var testError by remember { mutableStateOf<String?>(null) }
    var booksBytes by remember { mutableLongStateOf(0L) }
    var comicOfflineBytes by remember { mutableLongStateOf(0L) }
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
                comicOfflineBytes = comicCacheBytes
                legacyVoiceBytes = folderSize(File(context.filesDir, "sherpa_tts"))
                cacheBytes = folderSize(context.cacheDir)
            }
        }
    }

    var glassPreviewConfig by remember(config) { mutableStateOf(config) }

    // 各板块实时状态摘要（供一级总览与入口卡展示）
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
    val activeGlassId = com.luminaread.app.data.prefs.GlassPresetProfiles.resolveActivePresetId(config)
    val glassModeLabel = com.luminaread.app.data.prefs.GlassPresetProfiles.labelFor(activeGlassId)
    val effectiveBackdropLabel = if (config.glassMode == GlassMode.PURE_PAPER) {
        if (config.backdropTextureStyle == com.luminaread.app.data.prefs.BackdropTextureStyle.SKY_GRAIN) "宣纸纤纹" else "温润纯纸"
    } else {
        config.backdropTextureStyle.label
    }
    val glassSummary = if (config.eInkFastMode) {
        "极速 / 墨水屏模式已开启"
    } else {
        "$glassModeLabel · ${config.controlSurfaceStyle.label} · $effectiveBackdropLabel"
    }
    val motionLabel = when (config.motionStyle) {
        MotionStyle.OFF -> "无动效"
        MotionStyle.STANDARD -> "克制标准"
        MotionStyle.FLUID -> "流体弹性"
    }
    val densityLabel = when (config.shelfDensity) {
        ShelfDensity.COMPACT -> "紧凑"
        ShelfDensity.COMFORTABLE -> "均衡"
        ShelfDensity.SPACIOUS -> "宽松"
    }
    val turnLabel = when (config.pageTurnEffect) {
        PageTurnEffect.CURL -> "仿真翻页"
        PageTurnEffect.COVER -> "覆盖翻页"
        PageTurnEffect.SLIDE -> "平移翻页"
        PageTurnEffect.FADE -> "淡入翻页"
        PageTurnEffect.NONE -> "瞬切"
    }
    val tapLabel = when (config.tapZoneScheme) {
        TapZoneScheme.STANDARD_THREE_COL -> "标准三区"
        TapZoneScheme.LEFT_HAND -> "左手模式"
        TapZoneScheme.RIGHT_HAND -> "右手模式"
        TapZoneScheme.EDGE_ONLY -> "仅边缘"
        TapZoneScheme.ALL_NEXT -> "单手全屏下页"
    }
    val statusLabel = when (config.statusBarMode) {
        StatusBarMode.HIDE_IN_READER -> "阅读隐藏"
        StatusBarMode.ALWAYS_HIDE -> "全程隐藏"
        StatusBarMode.ALWAYS_SHOW -> "始终显示"
    }
    val comicModeLabel = when (com.luminaread.app.core.comic.ComicReadingMode.parse(config.comicReadingMode)) {
        com.luminaread.app.core.comic.ComicReadingMode.LTR -> "普漫左→右"
        com.luminaread.app.core.comic.ComicReadingMode.RTL -> "日漫右→左"
        com.luminaread.app.core.comic.ComicReadingMode.WEBTOON -> "条漫模式"
    }
    val ttsEngineSummary = when (config.ttsEngineType) {
        TtsEngineType.EDGE_NEURAL -> "微软神经 · ${if (config.ttsEdgeHighQuality) "96k 高清" else "48k 省流"}"
        TtsEngineType.SYSTEM_LOCAL -> "系统本地引擎"
        TtsEngineType.CUSTOM_HTTP -> "自定义接口（${customTtsProfiles.size} 项）"
    }
    val activeAiProfile = AiProfileCodec.resolveActiveProfile(aiProfiles, config.aiActiveProfileId)
    val aiModelSummary = buildString {
        append(config.aiCompanionName.ifBlank { "伴读" })
        if (activeAiProfile != null) append(" · ${activeAiProfile.name}")
        else append(" · 尚未配置模型")
    }
    val personaLabel = AiProfileCodec.parsePersona(config.aiPersona).label
    val syncProviderLabel = when (config.syncProvider) {
        com.luminaread.app.core.sync.SyncProviderType.BAIDU_NETDISK.name -> "百度网盘"
        com.luminaread.app.core.sync.SyncProviderType.WEBDAV.name -> if (config.webDavUrl.isNotBlank()) "WebDAV 已配置" else "WebDAV 未配置"
        else -> "本地备份 / 未启用"
    }

    val navAnimMs = LuminaMotion.durationMs(LuminaMotion.SETTINGS_SUBPAGE_MS, config)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val edgeSwipeZonePx = remember(density) { with(density) { 36.dp.toPx() } }
    val flingCloseVelocityPx = remember(density) { with(density) { 420.dp.toPx() } }
    val latestOnCloseSubPage by rememberUpdatedState(onCloseSubPage)
    val latestHapticsEnabled by rememberUpdatedState(config.hapticsEnabled)

    AnimatedContent(
        targetState = activeSubPage,
        transitionSpec = {
            if (LuminaMotion.isMotionDisabled(config) || navAnimMs <= 0) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                val slideSpec = LuminaMotion.settingsSubPageSlideSpec(config)
                val fadeSpec = LuminaMotion.alphaSpec(LuminaMotion.SETTINGS_SUBPAGE_MS, config)
                val exitFadeSpec = LuminaMotion.exitAlphaSpec(LuminaMotion.SETTINGS_SUBPAGE_MS, config)
                if (targetState != null) {
                    // 手感 A 流体同步推入：子页与顶栏同弹簧滑入，一级页轻退柔隐
                    (slideInHorizontally(slideSpec) { it / 3 } + fadeIn(fadeSpec))
                        .togetherWith(
                            slideOutHorizontally(slideSpec) { -it / 6 } + fadeOut(exitFadeSpec)
                        )
                } else {
                    // 手感 A 流体同步返回：一级页滑回，子页向右柔滑退场
                    (slideInHorizontally(slideSpec) { -it / 6 } + fadeIn(fadeSpec))
                        .togetherWith(
                            slideOutHorizontally(slideSpec) { it / 3 } + fadeOut(exitFadeSpec)
                        )
                }
            }
        },
        label = "settings_subpage_nav",
        modifier = modifier.fillMaxSize()
    ) { subPage ->
        if (subPage == null) {
            LaunchedEffect(hubListState, onSyncHeaderOverlap) {
                val sync = onSyncHeaderOverlap ?: return@LaunchedEffect
                snapshotFlow { hubListState.firstVisibleItemIndex to hubListState.firstVisibleItemScrollOffset }
                    .collect { (idx, off) -> sync(idx, off) }
            }
            val hubCanInteract = rememberScrollSettledGuard(hubListState)

            val entries: List<Pair<SettingsSubPage, String>> = when (category) {
                SettingsCategory.APPEARANCE -> listOf(
                    SettingsSubPage.APPEARANCE_THEME to "$themeName · $accentName · $paperLabel",
                    SettingsSubPage.APPEARANCE_GLASS to glassSummary,
                    SettingsSubPage.APPEARANCE_MOTION_SHELF to "$motionLabel · ${config.shelfLayoutStyle.label} · ${densityLabel}书架"
                )
                SettingsCategory.READING -> listOf(
                    SettingsSubPage.READING_TYPO to "${String.format(Locale.US, "%.0f", config.fontSizeSp)}sp · ${String.format(Locale.US, "%.1f", config.lineHeightMultiplier)}x · $turnLabel",
                    SettingsSubPage.READING_PURIFY to "${config.textLayoutPreset.label} · ${if (config.textPurifyEnabled) "净化开" else "净化关"} · ${if (config.useCustomTapGrid) "自定义热区" else "默认热区"}",
                    SettingsSubPage.READING_CONTROL to "$tapLabel · ${if (config.volumeKeyTurnPage) "音量翻页开" else "触控翻页"} · $statusLabel",
                    SettingsSubPage.READING_COMIC to "$comicModeLabel · ${if (config.comicDoublePageOnTablet) "平板双页开" else "单页"}"
                )
                SettingsCategory.TTS -> listOf(
                    SettingsSubPage.TTS_ENGINE to ttsEngineSummary,
                    SettingsSubPage.TTS_PARAMS to "语速 ${String.format(Locale.US, "%.2fx", config.ttsSpeechRate)} · 音调 ${String.format(Locale.US, "%.2fx", config.ttsPitch)} · ${if (config.ttsTapToJumpEnabled) "点字跳读开" else "点字跳读关"}"
                )
                SettingsCategory.AI_COMPANION -> listOf(
                    SettingsSubPage.AI_IDENTITY_MODEL to aiModelSummary,
                    SettingsSubPage.AI_PERSONA_TOKEN to "$personaLabel · ${if (config.aiLocalRecallEnabled) "本地回忆开" else "本地回忆关"} · ${config.aiMaxHistoryTurns} 轮上下文"
                )
                SettingsCategory.SYSTEM -> listOf(
                    SettingsSubPage.SYS_STORAGE_ABOUT to "书库 ${formatBytes(booksBytes)} · 缓存 ${formatBytes(cacheBytes)} · v${BuildConfig.VERSION_NAME}",
                    SettingsSubPage.SYS_CLOUD_SYNC to syncProviderLabel,
                    SettingsSubPage.SYS_DICT_LOGS to "${if (dictReady) "双词典已就绪" else "按需解压"} · ${importEntries.size}/20 条导入日志"
                )
            }

            val overviewTitle: String
            val overviewChips: List<String>
            when (category) {
                SettingsCategory.APPEARANCE -> {
                    overviewTitle = "当前外观状态"
                    overviewChips = listOf(themeName, accentName, glassModeLabel, config.controlSurfaceStyle.label, effectiveBackdropLabel)
                }
                SettingsCategory.READING -> {
                    overviewTitle = "当前阅读配置"
                    overviewChips = listOf("${String.format(Locale.US, "%.0f", config.fontSizeSp)}sp", "${String.format(Locale.US, "%.1f", config.lineHeightMultiplier)}x 行距", turnLabel, config.textLayoutPreset.label)
                }
                SettingsCategory.TTS -> {
                    overviewTitle = "当前听书配置"
                    overviewChips = listOf(ttsEngineSummary, "语速 ${String.format(Locale.US, "%.2fx", config.ttsSpeechRate)}", if (config.ttsMultiRoleEnabled) "多角色剧场" else "单声线朗读")
                }
                SettingsCategory.AI_COMPANION -> {
                    overviewTitle = "当前伴读状态"
                    overviewChips = listOf(config.aiCompanionName.ifBlank { "Lumina" }, personaLabel, activeAiProfile?.name ?: "待配置模型")
                }
                SettingsCategory.SYSTEM -> {
                    overviewTitle = "存储与同步概览"
                    overviewChips = listOf("v${BuildConfig.VERSION_NAME}", "书库 ${formatBytes(booksBytes)}", syncProviderLabel)
                }
            }

            LazyColumn(
                state = hubListState,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item(key = "overview_${category.name}", contentType = "settings_overview") {
                    SettingsCategoryOverviewBanner(
                        title = overviewTitle,
                        icon = category.icon,
                        chips = overviewChips
                    )
                }
                entries.forEach { (page, statusText) ->
                    item(key = "entry_${page.name}", contentType = "settings_hub_entry") {
                        SettingsHubEntryCard(
                            page = page,
                            statusSummary = statusText,
                            canInteract = hubCanInteract,
                            onClick = { onOpenSubPage(page) }
                        )
                    }
                }
            }
        } else {
            val subListState = rememberLazyListState(
                initialFirstVisibleItemIndex = if (directDetailOnly) initialScroll.first else 0,
                initialFirstVisibleItemScrollOffset = if (directDetailOnly) initialScroll.second else 0,
                prefetchStrategy = prefetchStrategy
            )
            if (directDetailOnly) {
                androidx.compose.runtime.DisposableEffect(subPage, subListState) {
                    onDispose {
                        onSaveScroll(subListState.firstVisibleItemIndex, subListState.firstVisibleItemScrollOffset)
                    }
                }
            }
            // 无感分帧挂载消峰：滑入首帧先保 120Hz 丝滑起飞，随后 1~2 帧无感补齐重型实时预览台与滑条卡片（零特效削减）
            var subPageStage by remember(subPage) {
                mutableIntStateOf(if (LuminaMotion.isMotionDisabled(config)) 2 else 0)
            }
            LaunchedEffect(subPage) {
                if (subPageStage < 2) {
                    withFrameNanos {}
                    subPageStage = 1
                    withFrameNanos {}
                    subPageStage = 2
                }
            }
            LaunchedEffect(subListState, onSyncHeaderOverlap) {
                val sync = onSyncHeaderOverlap ?: return@LaunchedEffect
                snapshotFlow { subListState.firstVisibleItemIndex to subListState.firstVisibleItemScrollOffset }
                    .collect { (idx, off) -> sync(idx, off) }
            }
            val canInteract = rememberScrollSettledGuard(subListState)
            val edgeSwipeAnim = remember(subPage) { Animatable(0f) }
            var liveEdgeDragPx by remember(subPage) { mutableFloatStateOf(0f) }
            var isEdgeDragging by remember(subPage) { mutableStateOf(false) }
            var subPageWidthPx by remember { mutableIntStateOf(1) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { sz ->
                        if (sz.width > 0 && sz.width != subPageWidthPx) {
                            subPageWidthPx = sz.width
                        }
                    }
                    .pointerInput(subPage, directDetailOnly, edgeSwipeZonePx, touchSlop) {
                        if (directDetailOnly) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            // 仅在左侧边缘 36dp 内监听右滑返回，彻底避开所有滑条与横向控件
                            if (down.position.x > edgeSwipeZonePx) return@awaitEachGesture
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)
                            var tracking = false
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val dx = change.position.x - down.position.x
                                    val dy = change.position.y - down.position.y
                                    if (!change.pressed) {
                                        if (tracking) {
                                            val draggedPx = liveEdgeDragPx
                                            isEdgeDragging = false
                                            liveEdgeDragPx = 0f
                                            val w = subPageWidthPx.toFloat().coerceAtLeast(1f)
                                            val vx = velocityTracker.calculateVelocity().x
                                            val shouldClose = draggedPx >= w * 0.28f || vx >= flingCloseVelocityPx
                                            if (shouldClose) {
                                                if (latestHapticsEnabled) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                scope.launch {
                                                    edgeSwipeAnim.snapTo(draggedPx)
                                                    edgeSwipeAnim.animateTo(
                                                        targetValue = w * 0.42f,
                                                        animationSpec = tween(
                                                            durationMillis = LuminaMotion.durationMs(120, config).coerceAtLeast(1),
                                                            easing = LuminaMotion.StandardEasing
                                                        )
                                                    )
                                                    latestOnCloseSubPage()
                                                }
                                            } else {
                                                scope.launch {
                                                    edgeSwipeAnim.snapTo(draggedPx)
                                                    edgeSwipeAnim.animateTo(
                                                        targetValue = 0f,
                                                        animationSpec = LuminaMotion.spatialSpring(config, dampingFluid = 0.86f, stiffnessBase = 520f)
                                                    )
                                                }
                                            }
                                        }
                                        break
                                    }
                                    if (!tracking) {
                                        if (abs(dy) > touchSlop && abs(dy) > abs(dx) * 0.85f) {
                                            break
                                        }
                                        if (dx > touchSlop && dx > abs(dy) * 1.35f) {
                                            tracking = true
                                            isEdgeDragging = true
                                        }
                                    }
                                    if (tracking) {
                                        change.consume()
                                        liveEdgeDragPx = dx.coerceAtLeast(0f)
                                    }
                                }
                            } finally {
                                if (isEdgeDragging) {
                                    isEdgeDragging = false
                                    liveEdgeDragPx = 0f
                                }
                            }
                        }
                    }
                    .graphicsLayer {
                        val off = if (isEdgeDragging) liveEdgeDragPx else edgeSwipeAnim.value
                        if (off > 0.5f) {
                            val w = size.width.coerceAtLeast(1f)
                            translationX = off
                            alpha = (1f - (off / w) * 0.36f).coerceIn(0.68f, 1f)
                        }
                    }
            ) {
            LazyColumn(
                state = subListState,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (showInlineSubPageHeader) {
                    item(key = "inline_back_${subPage.name}", contentType = "settings_inline_header") {
                        if (directDetailOnly) {
                            // 平板直达详情页头：轻量简洁图标 + 标题行，去掉厚重复卡片与冗余副标题
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val iconBoxShape = remember { luminaShape(10.dp) }
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(iconBoxShape)
                                        .background(palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.10f), iconBoxShape)
                                        .border(0.6.dp, palette.accent.copy(alpha = if (palette.isDark) 0.28f else 0.18f), iconBoxShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = subPage.icon,
                                        contentDescription = null,
                                        tint = readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary),
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Text(
                                    text = subPage.title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp
                                    ),
                                    color = palette.textPrimary
                                )
                            }
                        } else {
                            val backPillShape = remember { CircleShape }
                            GlassSurface(tier = GlassTier.CARD, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(backPillShape)
                                            .background(palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.11f), backPillShape)
                                            .border(0.65.dp, palette.accent.copy(alpha = if (palette.isDark) 0.34f else 0.22f), backPillShape)
                                            .luminaPressable(pressedScale = 0.92f) { onCloseSubPage() },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                            contentDescription = "返回",
                                            tint = readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Text(
                                        text = subPage.title,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.sp
                                        ),
                                        color = palette.textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                when (subPage) {
                    SettingsSubPage.APPEARANCE_THEME -> {
                        item(key = "atelier_presets", contentType = "settings_atelier_row") {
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
                        if (subPageStage >= 1) {
                            item(key = "theme_accent", contentType = "settings_theme_accent") {
                                AppearanceThemeAndAccentCard(
                                    config = config,
                                    isCompact = isCompact,
                                    canInteract = canInteract,
                                    onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                    onUpdateGlobal = onUpdateGlobal
                                )
                            }
                        }
                        if (subPageStage >= 2) {
                            if (useWideDualColumn) {
                                item(key = "paper_and_hsl_pair", contentType = "settings_dual_pair") {
                                    SettingsAdaptivePairRow(
                                        left = {
                                            AppearancePaperAndWallpaperCard(
                                                config = config,
                                                canInteract = canInteract,
                                                onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                                onUpdateGlobal = onUpdateGlobal,
                                                onPickWallpaper = { wallpaperPicker.launch(arrayOf("image/*")) }
                                            )
                                        },
                                        right = {
                                            AppearanceHslColorPickerCard(
                                                config = config,
                                                canInteract = canInteract,
                                                onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                                onUpdateGlobal = onUpdateGlobal
                                            )
                                        }
                                    )
                                }
                            } else {
                                item(key = "paper_wallpaper", contentType = "settings_paper_wallpaper") {
                                    AppearancePaperAndWallpaperCard(
                                        config = config,
                                        canInteract = canInteract,
                                        onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                        onUpdateGlobal = onUpdateGlobal,
                                        onPickWallpaper = { wallpaperPicker.launch(arrayOf("image/*")) }
                                    )
                                }
                                item(key = "hsl_picker", contentType = "settings_collapsible_card") {
                                    AppearanceHslColorPickerCard(
                                        config = config,
                                        canInteract = canInteract,
                                        onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                        onUpdateGlobal = onUpdateGlobal
                                    )
                                }
                            }
                        }
                    }

                    SettingsSubPage.APPEARANCE_GLASS -> {
                        item(key = "glass_preview", contentType = "settings_glass_preview") {
                            if (subPageStage >= 1) {
                                GlassRefractionPreviewCard(config = glassPreviewConfig)
                            } else {
                                val placeholderShape = remember(config.cornerRadiusStyle) {
                                    luminaShape(glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle))
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(172.dp)
                                        .clip(placeholderShape)
                                        .background(palette.surfaceVariant.copy(alpha = 0.45f), placeholderShape)
                                        .border(0.75.dp, palette.divider.copy(alpha = 0.5f), placeholderShape)
                                )
                            }
                        }
                        if (subPageStage >= 1) {
                            if (useWideDualColumn) {
                                item(key = "glass_style_and_eink_pair", contentType = "settings_dual_pair") {
                                    SettingsAdaptivePairRow(
                                        left = {
                                            LiquidGlassControlStyleCard(
                                                config = config,
                                                canInteract = canInteract,
                                                onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                                onUpdateGlobal = onUpdateGlobal
                                            )
                                        },
                                        right = {
                                            LiquidGlassEInkModeCard(
                                                config = config,
                                                canInteract = canInteract,
                                                onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                                onUpdateGlobal = onUpdateGlobal
                                            )
                                        }
                                    )
                                }
                            } else {
                                item(key = "glass_control_style", contentType = "settings_card") {
                                    LiquidGlassControlStyleCard(
                                        config = config,
                                        canInteract = canInteract,
                                        onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                        onUpdateGlobal = onUpdateGlobal
                                    )
                                }
                            }
                        }
                        if (subPageStage >= 2) {
                            item(key = "glass_material_glow", contentType = "settings_glass_params") {
                                LiquidGlassMaterialAndGlowCard(
                                    config = config,
                                    canInteract = canInteract,
                                    onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                    onUpdateGlobal = onUpdateGlobal,
                                    onShowMessage = onShowMessage
                                )
                            }
                            item(key = "glass_light_field", contentType = "settings_glass_params") {
                                LiquidGlassLightFieldCard(
                                    config = config,
                                    canInteract = canInteract,
                                    onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                    onUpdateGlobal = onUpdateGlobal,
                                    onShowMessage = onShowMessage
                                )
                            }
                            if (!useWideDualColumn) {
                                item(key = "glass_eink", contentType = "settings_card") {
                                    LiquidGlassEInkModeCard(
                                        config = config,
                                        canInteract = canInteract,
                                        onPreviewChange = { transform -> glassPreviewConfig = transform(glassPreviewConfig) },
                                        onUpdateGlobal = onUpdateGlobal
                                    )
                                }
                            }
                        }
                    }

                    SettingsSubPage.APPEARANCE_MOTION_SHELF -> {
                        if (useWideDualColumn) {
                            item(key = "motion_and_shelf_pair", contentType = "settings_dual_pair") {
                                SettingsAdaptivePairRow(
                                    left = {
                                        MotionFluidSettingsCard(
                                            config = config,
                                            canInteract = canInteract,
                                            onUpdateGlobal = onUpdateGlobal
                                        )
                                    },
                                    right = {
                                        ShelfShowcaseSettingsCard(
                                            config = config,
                                            canInteract = canInteract,
                                            onUpdateGlobal = onUpdateGlobal
                                        )
                                    }
                                )
                            }
                        } else {
                            item(key = "motion_fluid", contentType = "settings_card") {
                                MotionFluidSettingsCard(
                                    config = config,
                                    canInteract = canInteract,
                                    onUpdateGlobal = onUpdateGlobal
                                )
                            }
                            if (subPageStage >= 1) {
                                item(key = "shelf_showcase", contentType = "settings_card") {
                                    ShelfShowcaseSettingsCard(
                                        config = config,
                                        canInteract = canInteract,
                                        onUpdateGlobal = onUpdateGlobal
                                    )
                                }
                            }
                        }
                    }

                    SettingsSubPage.READING_TYPO -> {
                        if (useWideDualColumn) {
                            item(key = "typo_pair", contentType = "settings_dual_pair") {
                                SettingsAdaptivePairRow(
                                    left = {
                                        TypographyLayoutAndTurnCard(
                                            config = config,
                                            canInteract = canInteract,
                                            onUpdateGlobal = onUpdateGlobal
                                        )
                                    },
                                    right = {
                                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            TypographyTextAndScreenCard(
                                                config = config,
                                                canInteract = canInteract,
                                                onUpdateGlobal = onUpdateGlobal
                                            )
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
                                    }
                                )
                            }
                        } else {
                            item(key = "typo_layout", contentType = "settings_card") {
                                TypographyLayoutAndTurnCard(
                                    config = config,
                                    canInteract = canInteract,
                                    onUpdateGlobal = onUpdateGlobal
                                )
                            }
                            if (subPageStage >= 1) {
                                item(key = "typo_fonts", contentType = "settings_collapsible_card") {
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
                                item(key = "typo_text_screen", contentType = "settings_card") {
                                    TypographyTextAndScreenCard(
                                        config = config,
                                        canInteract = canInteract,
                                        onUpdateGlobal = onUpdateGlobal
                                    )
                                }
                            }
                        }
                    }

                    SettingsSubPage.READING_PURIFY -> {
                        if (subPageStage >= 1) {
                            item(key = "body_reading_purify", contentType = "settings_sub_body") {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    PurifyAndGestureSectionContent(
                                        config = config,
                                        canInteract = canInteract,
                                        onUpdateGlobal = onUpdateGlobal,
                                        onShowMessage = onShowMessage
                                    )
                                }
                            }
                        }
                    }

                    SettingsSubPage.READING_CONTROL -> {
                        if (subPageStage >= 1) {
                            item(key = "body_reading_control", contentType = "settings_sub_body") {
                                ReadingInteractionSectionContent(
                                    config = config,
                                    canInteract = canInteract,
                                    onUpdateGlobal = onUpdateGlobal,
                                    useWideDualColumn = useWideDualColumn
                                )
                            }
                        }
                    }

                    SettingsSubPage.READING_COMIC -> {
                        if (subPageStage >= 1) {
                            item(key = "body_reading_comic", contentType = "settings_sub_body") {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    ComicSettingsSectionContent(
                                        config = config,
                                        canInteract = canInteract,
                                        onUpdateGlobal = onUpdateGlobal
                                    )
                                }
                            }
                        }
                    }

                    SettingsSubPage.TTS_ENGINE -> {
                        if (subPageStage >= 1) {
                            item(key = "body_tts_engine", contentType = "settings_sub_body") {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                            }
                        }
                    }

                    SettingsSubPage.TTS_PARAMS -> {
                        if (subPageStage >= 1) {
                            item(key = "body_tts_params", contentType = "settings_sub_body") {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TtsPlaybackParamsSectionContent(
                                        config = config,
                                        canInteract = canInteract,
                                        onApplyConfig = applyTtsConfig
                                    )
                                }
                            }
                        }
                    }

                    SettingsSubPage.AI_IDENTITY_MODEL -> {
                        if (subPageStage >= 1) {
                            item(key = "body_ai_identity", contentType = "settings_sub_body") {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                            }
                        }
                    }

                    SettingsSubPage.AI_PERSONA_TOKEN -> {
                        if (subPageStage >= 1) {
                            item(key = "body_ai_persona", contentType = "settings_sub_body") {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                        }
                    }

                    SettingsSubPage.SYS_STORAGE_ABOUT -> {
                        item(key = "body_sys_storage", contentType = "settings_sub_body") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SystemStorageAndAboutSectionContent(
                                    booksBytes = booksBytes,
                                    comicOfflineBytes = comicOfflineBytes,
                                    legacyVoiceBytes = legacyVoiceBytes,
                                    cacheBytes = cacheBytes,
                                    canInteract = canInteract,
                                    onClearCache = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                // 通过 Coil 官方接口安全清理封面缓存，避免硬删目录破坏 DiskLruCache journal
                                                runCatching { coil3.SingletonImageLoader.get(context).diskCache?.clear() }
                                                val keepTts = ttsManager.state.value.isPlaying
                                                context.cacheDir.listFiles()?.forEach { f ->
                                                    val skip = f.name == "coil_covers" ||
                                                        (keepTts && f.name == "tts") ||
                                                        f.name == "cloud_import" ||
                                                        f.name.startsWith("import_")
                                                    if (!skip) {
                                                        runCatching { f.deleteRecursively() }
                                                    }
                                                }
                                                // 绝不静默删光用户已下载的离线漫画（filesDir/books/*/comic_cache 由独立带确认入口管理）
                                                File(context.filesDir, "sherpa_tts").deleteRecursively()
                                            }
                                            storageRefreshKey++
                                            onShowMessage("临时缓存与旧语音残留已清理（离线漫画与书库已保留）")
                                        }
                                    },
                                    onClearOfflineComics = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                File(context.filesDir, "books").listFiles()?.forEach { dir ->
                                                    runCatching { File(dir, "comic_cache").deleteRecursively() }
                                                }
                                                val bookDao = (context.applicationContext as LuminaApp).container.database.bookDao()
                                                bookDao.getOnlineBooks()
                                                    .filter { it.originType == com.luminaread.app.core.model.BookOriginType.ONLINE_COMIC.name }
                                                    .forEach { comic ->
                                                        runCatching { bookDao.updateCachedChapterCount(comic.bookId, 0) }
                                                    }
                                            }
                                            storageRefreshKey++
                                            onShowMessage("已清理全部离线漫画图片并重置离线计数")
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
                        }
                    }

                    SettingsSubPage.SYS_CLOUD_SYNC -> {
                        item(key = "body_sys_cloud", contentType = "settings_sub_body") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                CloudSyncSettingsContent(
                                    config = config,
                                    canInteract = canInteract,
                                    onUpdateGlobal = onUpdateGlobal,
                                    onShowMessage = onShowMessage
                                )
                            }
                        }
                    }

                    SettingsSubPage.SYS_DICT_LOGS -> {
                        val renderDict: @Composable () -> Unit = {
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
                        val renderLogs: @Composable () -> Unit = {
                            SystemImportLogsCard(
                                importEntries = importEntries,
                                canInteract = canInteract,
                                onClearLogs = { ImportDiagnostics.clear() }
                            )
                        }
                        if (useWideDualColumn) {
                            item(key = "sys_dict_logs_pair", contentType = "settings_dual_pair") {
                                SettingsAdaptivePairRow(left = renderDict, right = renderLogs)
                            }
                        } else {
                            item(key = "sys_dict", contentType = "settings_collapsible_card") { renderDict() }
                            item(key = "sys_logs", contentType = "settings_collapsible_card") { renderLogs() }
                        }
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

// ==================== 一级设置状态总览卡 & 强调色琉璃入口卡 ====================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsCategoryOverviewBanner(
    title: String,
    icon: ImageVector,
    chips: List<String>
) {
    val palette = LocalReaderPalette.current
    val badgeShape = remember { luminaShape(11.dp) }
    val chipShape = remember { luminaCapsuleShape() }
    val readableAccent = readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary)

    GlassSurface(tier = GlassTier.CARD, opticalRole = GlassOpticalRole.HERO, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(badgeShape)
                        .background(palette.accent.copy(alpha = if (palette.isDark) 0.20f else 0.12f), badgeShape)
                        .border(0.65.dp, palette.accent.copy(alpha = if (palette.isDark) 0.34f else 0.22f), badgeShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = readableAccent,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                chips.forEachIndexed { idx, label ->
                    // v3.3.1 焦点减法美学：仅第 1 枚核心标签保留克制强调色焦点，其余回归干净中性墨灰，杜绝满屏发花
                    val isLead = idx == 0
                    Box(
                        modifier = Modifier
                            .clip(chipShape)
                            .background(
                                if (isLead) {
                                    palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.095f)
                                } else {
                                    if (palette.isDark) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.075f)
                                    else androidx.compose.ui.graphics.Color(0xFF0F172A).copy(alpha = 0.05f)
                                },
                                chipShape
                            )
                            .border(
                                0.55.dp,
                                if (isLead) palette.accent.copy(alpha = if (palette.isDark) 0.26f else 0.17f) else palette.divider.copy(alpha = 0.42f),
                                chipShape
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isLead) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (isLead) readableAccent else palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsHubEntryCard(
    page: SettingsSubPage,
    statusSummary: String,
    canInteract: () -> Boolean,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val badgeShape = remember { luminaShape(12.dp) }
    val readableAccent = readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary)

    GlassSurface(
        tier = GlassTier.CARD,
        modifier = Modifier
            .fillMaxWidth()
            .luminaPressable(pressedScale = 0.985f) {
                if (canInteract()) onClick()
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(badgeShape)
                    .background(palette.accent.copy(alpha = if (palette.isDark) 0.15f else 0.085f), badgeShape)
                    .border(0.65.dp, palette.accent.copy(alpha = if (palette.isDark) 0.26f else 0.16f), badgeShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = page.icon,
                    contentDescription = null,
                    tint = readableAccent,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = page.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.15.sp
                    ),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (statusSummary.isNotBlank()) {
                    // v3.3.1 焦点减法美学：副标题回归干净温润的次级墨灰，不再满屏刷强调色小字
                    Text(
                        text = statusSummary,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Normal),
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "进入${page.title}",
                tint = palette.textSecondary.copy(alpha = 0.72f),
                modifier = Modifier.size(21.dp)
            )
        }
    }
}

// ==================== 可复用防误触组件 ====================

internal data class SettingsAccordionGroupMeta(
    val groupKey: String,
    val childCardCount: Int
)

internal fun computeAccordionHeaderLazyIndex(
    groups: List<SettingsAccordionGroupMeta>,
    targetGroupKey: String,
    expandedKeys: Set<String>
): Int {
    var index = 0
    for (group in groups) {
        if (group.groupKey == targetGroupKey) return index
        index += 1
        if (group.groupKey in expandedKeys) {
            index += group.childCardCount.coerceAtLeast(0)
        }
    }
    return 0
}

internal fun computeExactAccordionCushionPx(
    viewportHeightPx: Int,
    beforePaddingPx: Int,
    afterPaddingPx: Int,
    targetAndBelowHeightPx: Int
): Int {
    if (viewportHeightPx <= 0) return 0
    val neededNetViewport = (viewportHeightPx - beforePaddingPx - afterPaddingPx).coerceAtLeast(0)
    return (neededNetViewport - targetAndBelowHeightPx.coerceAtLeast(0)).coerceAtLeast(0)
}

internal fun computeAccordionCollapseStartCushionPx(
    viewportHeightPx: Int,
    beforePaddingPx: Int,
    afterPaddingPx: Int,
    firstVisibleScrollOffsetPx: Int,
    keptFromFirstVisibleHeightPx: Int,
    existingSettledCushionPx: Int,
    scrolledPastTop: Boolean
): Int {
    if (!scrolledPastTop || viewportHeightPx <= 0) return 0
    val neededPx = (viewportHeightPx - beforePaddingPx - afterPaddingPx).coerceAtLeast(0) +
        firstVisibleScrollOffsetPx.coerceAtLeast(0)
    val deficitPx = (neededPx - keptFromFirstVisibleHeightPx.coerceAtLeast(0)).coerceAtLeast(0)
    return maxOf(existingSettledCushionPx.coerceAtLeast(0), deficitPx)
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
internal fun SettingsAdaptivePairRow(
    left: @Composable () -> Unit,
    right: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(modifier = Modifier.weight(1f)) { left() }
        Box(modifier = Modifier.weight(1f)) { right() }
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
    val motionDisabled = LuminaMotion.isMotionDisabled(config)
    var expanded by rememberSaveable(title) { mutableStateOf(defaultExpanded) }
    val chevronRotationState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.78f, stiffnessBase = 420f),
        label = "settings_chevron"
    )
    // 彻底弃用会导致收起首帧内容瞬间白闪顿挫的 animateContentSize + if(expanded)：
    // 改为单层物理高度裁剪 Animatable，收起全程保持内容柔顺卷起渐隐至 0px 后再卸载，展开与收起同等丝滑！
    val expandProgress = remember(title) {
        androidx.compose.animation.core.Animatable(if (expanded) 1f else 0f)
    }
    LaunchedEffect(expanded, motionDisabled) {
        if (motionDisabled) {
            expandProgress.snapTo(if (expanded) 1f else 0f)
        } else {
            val ms = LuminaMotion.durationMs(if (expanded) 270 else 260, config).coerceAtLeast(1)
            expandProgress.animateTo(
                targetValue = if (expanded) 1f else 0f,
                animationSpec = tween(
                    durationMillis = ms,
                    easing = androidx.compose.animation.core.CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
                )
            )
        }
    }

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

            if (expanded || expandProgress.value > 0.005f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clipToBounds()
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            val p = expandProgress.value.coerceIn(0f, 1f)
                            val h = (placeable.height * p).roundToInt().coerceAtLeast(0)
                            layout(placeable.width, h) {
                                if (p >= 0.999f) {
                                    // 完全展开稳态释放离屏层，避免所有常开折叠卡片永久占用 RenderLayer
                                    placeable.placeRelative(0, 0)
                                } else if (h > 0) {
                                    placeable.placeWithLayer(0, h - placeable.height) {
                                        alpha = ((p - 0.04f) / 0.96f).coerceIn(0f, 1f)
                                    }
                                }
                            }
                        }
                ) {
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
}

@Composable
internal fun SettingsFieldLabel(
    title: String,
    trailingHint: String = "",
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (trailingHint.isNotBlank()) {
            Text(
                text = trailingHint,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp)
            )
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
