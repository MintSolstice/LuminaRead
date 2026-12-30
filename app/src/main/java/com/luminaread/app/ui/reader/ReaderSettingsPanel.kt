package com.luminaread.app.ui.reader

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.data.prefs.AutoReadMode
import com.luminaread.app.data.prefs.BookReaderOverrides
import com.luminaread.app.data.prefs.ChapterTitleStyle
import com.luminaread.app.data.prefs.ColumnMode
import com.luminaread.app.data.prefs.CustomFontEntry
import com.luminaread.app.data.prefs.PageTurnEffect
import com.luminaread.app.data.prefs.PaperTextureType
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ReadingMode
import com.luminaread.app.data.prefs.TapZoneScheme
import com.luminaread.app.data.prefs.TextLayoutPreset
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.LuminaCategorizedAccentSelector
import com.luminaread.app.ui.components.LuminaCategorizedThemeGrid
import com.luminaread.app.ui.components.LuminaHslColorPicker
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.LuminaSwitch
import com.luminaread.app.ui.components.LuminaThinSlider
import com.luminaread.app.ui.components.SafeSettingsSlider
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.FontSourceKind
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberAsyncFontFamily
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import com.luminaread.app.viewmodel.SettingsScope
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Readest 级全量阅读器美化设置面板：
 * - EXPANDED (>= 840dp)：右侧 380dp 悬浮抽屉，不遮挡左侧正文实时透视预览；
 * - MEDIUM (560..839dp)：侧边浮动圆角卡片；
 * - COMPACT (< 560dp)：两档智能高度液态玻璃底部抽屉（默认 0.54f 半高透视真实书页，可一键切换 0.82f）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderSettingsPanel(
    visible: Boolean = true,
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    settingsScope: SettingsScope,
    hasBookOverride: Boolean,
    currentBookId: String? = null,
    currentBookTitle: String? = null,
    onScopeChange: (SettingsScope) -> Unit,
    onUpdateConfig: (transformGlobal: (ReaderConfig) -> ReaderConfig, transformOverride: (BookReaderOverrides) -> BookReaderOverrides) -> Unit,
    onClearBookOverrides: () -> Unit,
    onImportFont: (Uri) -> Unit,
    onRemoveFont: (CustomFontEntry) -> Unit,
    onDismiss: () -> Unit,
    onShowMessage: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val effectiveShowMessage: (String) -> Unit = remember(onShowMessage, context) {
        onShowMessage ?: { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }
    val layout = LocalWindowLayoutState.current
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 88.dp.toPx() }
    val expandSwipeThresholdPx = with(density) { 56.dp.toPx() }

    val panelConfig = com.luminaread.app.ui.glass.LocalLuminaConfig.current
    val rawTopInset = com.luminaread.app.ui.glass.resolveReaderOverlayTopInsetDp(
        statusBarMode = panelConfig.statusBarMode,
        extendIntoCutout = panelConfig.extendIntoCutout,
        statusBarTopDp = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
        cutoutTopDp = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    )
    val topBarInset = 0.dp
    val safeEndInset = maxOf(
        WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
        WindowInsets.displayCutout.asPaddingValues().calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
    )
    val bottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val scope = rememberCoroutineScope()
    val sheetDragY = remember { Animatable(0f) }
    var isCompactExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(visible) {
        if (visible) {
            sheetDragY.snapTo(0f)
            isCompactExpanded = false
        }
    }

    val compactExpandProgressState = animateFloatAsState(
        targetValue = if (isCompactExpanded) 1f else 0f,
        animationSpec = LuminaMotion.spatialSpring(config),
        label = "reader_settings_compact_expand"
    )

    val renderBody: @Composable (Dp) -> Unit = { extraBottom ->
        ReaderSettingsBody(
            config = config,
            customFonts = customFonts,
            settingsScope = settingsScope,
            hasBookOverride = hasBookOverride,
            currentBookId = currentBookId,
            currentBookTitle = currentBookTitle,
            topBarInset = topBarInset,
            bottomInset = if (layout.isCompact) bottomInset + extraBottom else 0.dp,
            showDragHandle = layout.isCompact,
            showHeightToggle = layout.isCompact,
            isCompactExpanded = isCompactExpanded,
            onToggleCompactHeight = { isCompactExpanded = !isCompactExpanded },
            onScopeChange = onScopeChange,
            onUpdateConfig = onUpdateConfig,
            onClearBookOverrides = onClearBookOverrides,
            onImportFont = onImportFont,
            onRemoveFont = onRemoveFont,
            onDismiss = onDismiss,
            onShowMessage = effectiveShowMessage
        )
    }

    when {
        layout.isExpanded -> {
            Box(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = visible,
                    enter = LuminaMotion.scrimEnter(config),
                    exit = LuminaMotion.scrimExit(config)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onDismiss
                            )
                    )
                }
                AnimatedVisibility(
                    visible = visible,
                    enter = LuminaMotion.sheetSlideEnter(fromEnd = true, config = config),
                    exit = LuminaMotion.sheetSlideExit(toEnd = true, config = config),
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    // 4A：平板端统一悬浮圆角液态玻璃侧卡（四周留呼吸边距 + 精确避让状态栏与挖孔，零撞车、告别死白贴边板）
                    GlassSurface(
                        tier = GlassTier.SHEET,
                        modifier = Modifier
                            .padding(
                                top = rawTopInset + 12.dp,
                                end = safeEndInset + 14.dp,
                                bottom = bottomInset + 12.dp
                            )
                            .fillMaxHeight()
                            .width(396.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            renderBody(0.dp)
                        }
                    }
                }
            }
        }

        layout.isMedium -> {
            Box(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = visible,
                    enter = LuminaMotion.scrimEnter(config),
                    exit = LuminaMotion.scrimExit(config)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.20f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onDismiss
                            )
                    )
                }
                AnimatedVisibility(
                    visible = visible,
                    enter = LuminaMotion.sheetSlideEnter(fromEnd = true, config = config),
                    exit = LuminaMotion.sheetSlideExit(toEnd = true, config = config),
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    GlassSurface(
                        tier = GlassTier.SHEET,
                        modifier = Modifier
                            .padding(
                                start = 16.dp,
                                end = safeEndInset + 16.dp,
                                top = rawTopInset + 12.dp,
                                bottom = bottomInset + 12.dp
                            )
                            .widthIn(min = 340.dp, max = 420.dp)
                            .fillMaxHeight(0.88f)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                    ) {
                        renderBody(0.dp)
                    }
                }
            }
        }

        else -> {
            // 手机端固定 73% 满高（严格落在 GPU 2048px 纹理对齐阈值内，避免跨 2048 线 FBO 显存翻倍）+ graphicsLayer 平移两档高度
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val collapsedShiftDp = maxHeight * (0.73f - 0.54f)
                val collapsedShiftPx = with(density) { collapsedShiftDp.toPx().coerceAtLeast(0f) }
                val extraBottomClearance = if (isCompactExpanded) 0.dp else collapsedShiftDp
                AnimatedVisibility(
                    visible = visible,
                    enter = LuminaMotion.scrimEnter(config),
                    exit = LuminaMotion.scrimExit(config)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.14f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onDismiss
                            )
                    )
                }
                AnimatedVisibility(
                    visible = visible,
                    enter = LuminaMotion.sheetSlideEnter(fromEnd = false, config = config),
                    exit = LuminaMotion.sheetSlideExit(toEnd = false, config = config),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    GlassSurface(
                        tier = GlassTier.SHEET,
                        dockedEdge = GlassDockedEdge.BOTTOM,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 560.dp)
                            .fillMaxHeight(0.73f)
                            .graphicsLayer {
                                translationY = (collapsedShiftPx * (1f - compactExpandProgressState.value) + sheetDragY.value)
                                    .coerceAtLeast(0f)
                            }
                            .pointerInput(dismissThresholdPx, expandSwipeThresholdPx, isCompactExpanded, config) {
                                var dragTotalY = 0f
                                detectVerticalDragGestures(
                                    onDragStart = { dragTotalY = 0f },
                                    onDragCancel = {
                                        dragTotalY = 0f
                                        scope.launch {
                                            sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                        }
                                    },
                                    onDragEnd = {
                                        when {
                                            !isCompactExpanded && dragTotalY < -expandSwipeThresholdPx -> {
                                                isCompactExpanded = true
                                                scope.launch {
                                                    sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                                }
                                            }
                                            isCompactExpanded && sheetDragY.value > dismissThresholdPx * 0.7f -> {
                                                isCompactExpanded = false
                                                scope.launch {
                                                    sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                                }
                                            }
                                            !isCompactExpanded && sheetDragY.value > dismissThresholdPx -> {
                                                onDismiss()
                                            }
                                            else -> {
                                                scope.launch {
                                                    sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                                }
                                            }
                                        }
                                        dragTotalY = 0f
                                    },
                                    onVerticalDrag = { _, dragAmount ->
                                        dragTotalY += dragAmount
                                        val next = (sheetDragY.value + dragAmount).coerceAtLeast(0f)
                                        scope.launch { sheetDragY.snapTo(next) }
                                    }
                                )
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                    ) {
                        renderBody(extraBottomClearance)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderSettingsBody(
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    settingsScope: SettingsScope,
    hasBookOverride: Boolean,
    currentBookId: String? = null,
    currentBookTitle: String? = null,
    topBarInset: androidx.compose.ui.unit.Dp,
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
    showDragHandle: Boolean = false,
    showHeightToggle: Boolean = false,
    isCompactExpanded: Boolean = false,
    onToggleCompactHeight: () -> Unit = {},
    onScopeChange: (SettingsScope) -> Unit,
    onUpdateConfig: ((ReaderConfig) -> ReaderConfig, (BookReaderOverrides) -> BookReaderOverrides) -> Unit,
    onClearBookOverrides: () -> Unit,
    onImportFont: (Uri) -> Unit,
    onRemoveFont: (CustomFontEntry) -> Unit,
    onDismiss: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val palette = LocalReaderPalette.current
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("主题纸面", "字体排版", "阅读方式")
    val expandIconRotationState = animateFloatAsState(
        targetValue = if (isCompactExpanded) 180f else 0f,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.78f, stiffnessBase = 440f),
        label = "reader_sheet_expand_arrow"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = bottomInset)
    ) {
        if (showDragHandle) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 10.dp, bottom = 2.dp)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(palette.textSecondary.copy(alpha = 0.28f))
            )
        }

        // 顶栏标题 + 作用域切换胶囊 + 两档高度展开/收起按钮 + 关闭按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 8.dp, top = if (showDragHandle) 6.dp else topBarInset + 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "阅读美化与排版",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            val scopeGlaze = remember(
                palette.accent,
                palette.textPrimary,
                palette.surface,
                palette.isDark,
                config.glassMode,
                config.activeGlassPresetId,
                config.glassOpacity,
                config.eInkFastMode,
                config.controlSurfaceStyle
            ) {
                AccentGlazeTokens.selectedPill(
                    accent = palette.accent,
                    textPrimary = palette.textPrimary,
                    isDark = palette.isDark,
                    config = config,
                    surfaceColor = palette.surface
                )
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (palette.isDark) Color.White.copy(alpha = 0.06f)
                        else Color.Black.copy(alpha = 0.042f)
                    )
                    .border(
                        0.6.dp,
                        if (palette.isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.72f),
                        CircleShape
                    )
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(SettingsScope.GLOBAL to "全局", SettingsScope.BOOK to "仅本书").forEach { (sc, label) ->
                    val active = settingsScope == sc
                    Box(
                        modifier = Modifier
                            .then(
                                if (active && scopeGlaze.shadowElevation > 0.dp) {
                                    Modifier.shadow(
                                        elevation = scopeGlaze.shadowElevation,
                                        shape = CircleShape,
                                        clip = false,
                                        ambientColor = scopeGlaze.ambientShadowColor,
                                        spotColor = scopeGlaze.spotShadowColor
                                    )
                                } else Modifier
                            )
                            .clip(CircleShape)
                            .then(
                                if (active) {
                                    Modifier
                                        .background(scopeGlaze.fillBrush)
                                        .background(scopeGlaze.specularBrush)
                                        .border(0.85.dp, scopeGlaze.borderBrush, CircleShape)
                                } else Modifier
                            )
                            .luminaPressable(pressedScale = 0.94f) { onScopeChange(sc) }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (active) scopeGlaze.contentColor else palette.textSecondary
                        )
                    }
                }
            }

            if (showHeightToggle) {
                IconButton(
                    onClick = onToggleCompactHeight,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowUp,
                        contentDescription = if (isCompactExpanded) "收起至半高" else "展开更多内容",
                        tint = palette.textSecondary,
                        modifier = Modifier
                            .size(19.dp)
                            .graphicsLayer { rotationZ = expandIconRotationState.value }
                    )
                }
            }

            IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "关闭",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (hasBookOverride) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "当前书籍已启用独立覆盖配置",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent
                )
                TextButton(
                    onClick = onClearBookOverrides,
                    modifier = Modifier.height(26.dp)
                ) {
                    Icon(Icons.Outlined.RestartAlt, null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("恢复全局", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // 轻盈 3-Tab 液态玻璃分段条 + 清晰滚动边界分割，防止首行滑块标题被分段栏切头
        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp)) {
            GlassSegmentedControl(
                options = tabs.mapIndexed { idx, title -> idx to title },
                selected = selectedTab,
                onSelect = { selectedTab = it },
                height = 36.dp
            )
        }
        HorizontalDivider(
            color = palette.divider.copy(alpha = if (palette.isDark) 0.28f else 0.36f),
            thickness = 0.5.dp
        )

        val tabQuickMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                if (tabQuickMs <= 0) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    val sign = if (targetState >= initialState) 1 else -1
                    (slideInHorizontally(tween(tabQuickMs, easing = LuminaMotion.StandardEasing)) { sign * 28 } +
                        fadeIn(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, config)))
                        .togetherWith(
                            slideOutHorizontally(tween(tabQuickMs, easing = LuminaMotion.ExitEasing)) { -sign * 22 } +
                                fadeOut(LuminaMotion.exitAlphaSpec(LuminaMotion.QUICK_MS, config))
                        )
                }
            },
            label = "reader_settings_tab",
            modifier = Modifier
                .weight(1f)
                .clipToBounds()
        ) { tab ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (tab) {
                    0 -> ThemeTabContent(config = config, onUpdateConfig = onUpdateConfig)
                    1 -> TypographyTabContent(
                        config = config,
                        customFonts = customFonts,
                        currentBookId = currentBookId,
                        currentBookTitle = currentBookTitle,
                        onUpdateConfig = onUpdateConfig,
                        onImportFont = onImportFont,
                        onRemoveFont = onRemoveFont,
                        onShowMessage = onShowMessage
                    )
                    2 -> ReadingModeTabContent(config = config, onUpdateConfig = onUpdateConfig)
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

// ==================== Tab 1: 主题纸面 ====================

@Composable
private fun ThemeTabContent(
    config: ReaderConfig,
    onUpdateConfig: ((ReaderConfig) -> ReaderConfig, (BookReaderOverrides) -> BookReaderOverrides) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalReaderPalette.current
    val semantic = rememberSemanticColors(palette)
    var showCustomEditor by remember { mutableStateOf(config.themeId == ReaderThemes.CUSTOM_THEME_ID) }
    val baseThemeAccent = remember(config.themeId) { ReaderThemes.byId(config.themeId).accent }

    val pickBgLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            scope.launch {
                val persisted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val dir = java.io.File(context.filesDir, "wallpapers").apply { mkdirs() }
                        val outFile = java.io.File(dir, "reader_bg_${System.currentTimeMillis()}.img")
                        dir.listFiles()?.filter { it.name.startsWith("reader_bg_") }?.forEach { it.delete() }
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            outFile.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (outFile.exists() && outFile.length() > 0L) Uri.fromFile(outFile).toString() else uri.toString()
                    }.getOrDefault(uri.toString())
                }
                onUpdateConfig(
                    { it.copy(customBackgroundUri = persisted) },
                    { it.copy(customBackgroundUri = persisted) }
                )
            }
        }
    }

    // 1. 纸张主题（默认精选 6 套 2 行紧凑卡 + 「全部 16 套 ▾」展开 4 大类）
    LuminaCategorizedThemeGrid(
        selectedThemeId = config.themeId,
        columns = 3,
        defaultCompact = true,
        onSelectTheme = { theme ->
            showCustomEditor = false
            onUpdateConfig(
                { current ->
                    val nextAccentId = if (current.separateDayNightAccent) {
                        if (theme.isDark) current.darkAccentPresetId else current.lightAccentPresetId
                    } else {
                        current.accentPresetId
                    }
                    if (theme.isDark) {
                        current.copy(
                            themeId = theme.id,
                            accentPresetId = nextAccentId,
                            customBgColorHex = null,
                            customTextColorHex = null,
                            customAccentColorHex = null,
                            lastDarkThemeId = theme.id,
                            lastDarkCustomBgHex = null,
                            lastDarkCustomTextHex = null,
                            lastDarkCustomAccentHex = null
                        )
                    } else {
                        current.copy(
                            themeId = theme.id,
                            accentPresetId = nextAccentId,
                            customBgColorHex = null,
                            customTextColorHex = null,
                            customAccentColorHex = null,
                            lastLightThemeId = theme.id,
                            lastLightCustomBgHex = null,
                            lastLightCustomTextHex = null,
                            lastLightCustomAccentHex = null
                        )
                    }
                },
                { override ->
                    override.copy(
                        themeId = theme.id,
                        customBgColorHex = null,
                        customTextColorHex = null,
                        customAccentColorHex = null
                    )
                }
            )
        }
    )

    val effectiveAccentPresetId = if (config.separateDayNightAccent) {
        if (palette.isDark) config.darkAccentPresetId else config.lightAccentPresetId
    } else {
        config.accentPresetId
    }

    // 2. 强调色（默认 1 行 8 枚清爽纯圆点 + 「全部 22 色 ▾」展开 6 大类，零套娃边框）
    LuminaCategorizedAccentSelector(
        selectedAccentPresetId = effectiveAccentPresetId,
        customAccentHex = config.customAccentColorHex,
        themeBaseAccent = baseThemeAccent,
        isDarkTheme = palette.isDark,
        columns = 5,
        defaultCompact = true,
        onSelectPreset = { preset ->
            onUpdateConfig(
                { current ->
                    if (current.separateDayNightAccent) {
                        if (palette.isDark) {
                            current.copy(
                                accentPresetId = preset.id,
                                darkAccentPresetId = preset.id,
                                customAccentColorHex = null
                            )
                        } else {
                            current.copy(
                                accentPresetId = preset.id,
                                lightAccentPresetId = preset.id,
                                customAccentColorHex = null
                            )
                        }
                    } else {
                        current.copy(
                            accentPresetId = preset.id,
                            customAccentColorHex = null
                        )
                    }
                },
                { override ->
                    override.copy(
                        accentPresetId = preset.id,
                        customAccentColorHex = null
                    )
                }
            )
        }
    )

    // 3. 纸张纹理与强度（紧跟主题与强调色，确保 0.54f 半高抽屉首屏露出）
    SectionTitle("纸感纹理")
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
            onUpdateConfig({ it.copy(paperTexture = type) }, { it.copy(paperTexture = type) })
        },
        itemHorizontalPadding = 11.dp,
        itemVerticalPadding = 5.dp,
        modifier = Modifier.fillMaxWidth()
    )
    LuminaAnimatedExpand(visible = config.paperTexture != PaperTextureType.NONE) {
        LabeledSlider(
            label = "纹理质感强度",
            valueText = "${(config.paperTextureIntensity * 100f).roundToInt()}%",
            value = config.paperTextureIntensity,
            range = 0.10f..0.85f,
            onValueChange = { v ->
                onUpdateConfig(
                    { it.copy(paperTextureIntensity = v) },
                    { it.copy(paperTextureIntensity = v) }
                )
            }
        )
    }

    // 4. 无损护眼暖光 + 仅夜间生效（紧接纸纹，半高抽屉首屏一次性可见）
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "无损护眼暖光",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary
            )
            Text(
                text = if (config.eyeCareWarmth <= 0.01f) "关闭" else "${(config.eyeCareWarmth * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.accent
            )
        }
        val warmthGradient = remember {
            listOf(
                Color(0xFFE8EEF5),
                Color(0xFFFFE5B8),
                Color(0xFFFFC168),
                Color(0xFFF39C38)
            )
        }
        LuminaThinSlider(
            value = config.eyeCareWarmth.coerceIn(0f, 0.60f),
            onValueChange = { v ->
                val snapped = if (v < 0.02f) 0f else v.coerceIn(0f, 0.60f)
                onUpdateConfig(
                    { it.copy(eyeCareWarmth = snapped) },
                    { it.copy(eyeCareWarmth = snapped) }
                )
            },
            valueRange = 0f..0.60f,
            accentColor = if (config.eyeCareWarmth > 0.01f) Color(0xFFE59A3C) else palette.accent,
            trackGradient = warmthGradient,
            modifier = Modifier.fillMaxWidth()
        )
        LuminaAnimatedExpand(visible = config.eyeCareWarmth > 0.01f) {
            SwitchRow(
                title = "仅暗夜主题生效",
                subtitle = null,
                checked = config.eyeCareNightOnly,
                onCheckedChange = { checked ->
                    onUpdateConfig({ it.copy(eyeCareNightOnly = checked) }, { it })
                }
            )
        }
    }

    HorizontalDivider(color = palette.divider.copy(alpha = 0.45f))

    // 5. 自定义 HSL / Hex 调色器（单层可展开卡片，无套娃边框）
    val editorChevronRotationState = animateFloatAsState(
        targetValue = if (showCustomEditor) 180f else 0f,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.78f, stiffnessBase = 440f),
        label = "reader_custom_color_chevron"
    )
    LuminaSubCard(
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 11.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(luminaShape(8.dp))
                    .luminaPressable(pressedScale = 0.985f) { showCustomEditor = !showCustomEditor },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Palette, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (showCustomEditor) "收起精细调色器 (HSL / Hex)" else "自定义强调色或纸面配色 (HSL)",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = null,
                    tint = palette.textSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = editorChevronRotationState.value }
                )
            }

            LuminaAnimatedExpand(visible = showCustomEditor) {
                LuminaHslColorPicker(
                    currentPalette = palette,
                    customBgHex = config.customBgColorHex,
                    customTextHex = config.customTextColorHex,
                    customAccentHex = config.customAccentColorHex,
                    isFullCustomTheme = config.themeId == ReaderThemes.CUSTOM_THEME_ID,
                    onApplyAccentOnly = { accentHex ->
                        onUpdateConfig(
                            { it.copy(customAccentColorHex = accentHex) },
                            { it.copy(customAccentColorHex = accentHex) }
                        )
                    },
                    onApplyFullTheme = { bgHex, textHex, accentHex ->
                        onUpdateConfig(
                            { current ->
                                val isDarkCustom = ReaderThemes.resolve(
                                    current.copy(
                                        themeId = ReaderThemes.CUSTOM_THEME_ID,
                                        customBgColorHex = bgHex,
                                        customTextColorHex = textHex,
                                        customAccentColorHex = accentHex
                                    )
                                ).isDark
                                if (isDarkCustom) {
                                    current.copy(
                                        themeId = ReaderThemes.CUSTOM_THEME_ID,
                                        customBgColorHex = bgHex,
                                        customTextColorHex = textHex,
                                        customAccentColorHex = accentHex,
                                        lastDarkThemeId = ReaderThemes.CUSTOM_THEME_ID,
                                        lastDarkCustomBgHex = bgHex,
                                        lastDarkCustomTextHex = textHex,
                                        lastDarkCustomAccentHex = accentHex
                                    )
                                } else {
                                    current.copy(
                                        themeId = ReaderThemes.CUSTOM_THEME_ID,
                                        customBgColorHex = bgHex,
                                        customTextColorHex = textHex,
                                        customAccentColorHex = accentHex,
                                        lastLightThemeId = ReaderThemes.CUSTOM_THEME_ID,
                                        lastLightCustomBgHex = bgHex,
                                        lastLightCustomTextHex = textHex,
                                        lastLightCustomAccentHex = accentHex
                                    )
                                }
                            },
                            { override ->
                                override.copy(
                                    themeId = ReaderThemes.CUSTOM_THEME_ID,
                                    customBgColorHex = bgHex,
                                    customTextColorHex = textHex,
                                    customAccentColorHex = accentHex
                                )
                            }
                        )
                    },
                    onResetCustom = {
                        onUpdateConfig(
                            { current ->
                                current.copy(
                                    themeId = if (current.themeId == ReaderThemes.CUSTOM_THEME_ID) {
                                        ReaderThemes.FrostWhite.id
                                    } else {
                                        current.themeId
                                    },
                                    customBgColorHex = null,
                                    customTextColorHex = null,
                                    customAccentColorHex = null
                                )
                            },
                            { override ->
                                override.copy(
                                    themeId = if (override.themeId == ReaderThemes.CUSTOM_THEME_ID) null else override.themeId,
                                    customBgColorHex = null,
                                    customTextColorHex = null,
                                    customAccentColorHex = null
                                )
                            }
                        )
                    }
                )
            }
        }
    }

    // 自定义背景图
    SectionTitle("自定义背景图")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LuminaSecondaryButton(
            onClick = { pickBgLauncher.launch(arrayOf("image/*")) },
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Outlined.Image, null, modifier = Modifier.size(17.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (config.customBackgroundUri.isNullOrBlank()) "从相册选取背景" else "更换背景图",
                style = MaterialTheme.typography.labelLarge
            )
        }
        if (!config.customBackgroundUri.isNullOrBlank()) {
            TextButton(onClick = {
                onUpdateConfig(
                    { it.copy(customBackgroundUri = null) },
                    { it.copy(customBackgroundUri = null) }
                )
            }) {
                Text("清除", color = semantic.danger)
            }
        }
    }

    SwitchRow(
        title = "暗黑模式插图柔化",
        subtitle = null,
        checked = config.softenImagesInDarkMode,
        onCheckedChange = { checked ->
            onUpdateConfig(
                { it.copy(softenImagesInDarkMode = checked) },
                { it.copy(softenImagesInDarkMode = checked) }
            )
        }
    )
}

// ==================== Tab 2: 字体排版 ====================

@Composable
private fun TypographyTabContent(
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    currentBookId: String? = null,
    currentBookTitle: String? = null,
    onUpdateConfig: ((ReaderConfig) -> ReaderConfig, (BookReaderOverrides) -> BookReaderOverrides) -> Unit,
    onImportFont: (Uri) -> Unit,
    onRemoveFont: (CustomFontEntry) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val fontDownloader = remember(context) { com.luminaread.app.viewmodel.AppServices.get(context).cloudFontDownloadManager }
    val fontDownloadStates by fontDownloader.downloadStates.collectAsStateWithLifecycle()
    val fontRevision by fontDownloader.revision.collectAsStateWithLifecycle()
    val fonts = remember(customFonts, fontRevision) { FontCatalog.allFonts(context, customFonts) }
    val fontCardShape = remember(config.cornerRadiusStyle) {
        luminaShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(12.dp))
    }
    val capsuleShape = remember { luminaCapsuleShape() }

    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) onImportFont(uri)
    }

    var expandFontPicker by rememberSaveable { mutableStateOf(false) }
    var selectedFontCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var expandFineTypography by rememberSaveable { mutableStateOf(false) }

    val currentFont = remember(fonts, config.fontId) {
        fonts.firstOrNull { it.id == config.fontId } ?: fonts.firstOrNull()
    }
    val currentFontFamily = rememberAsyncFontFamily(currentFont)
    // 仅预热当前选中字体（其余字体展开选择器后按需异步加载，压降 FreeType Native Heap 驻留）
    LaunchedEffect(config.fontId, customFonts, fontRevision) {
        FontCatalog.warmUpSelectedFontAsync(context, config.fontId, customFonts)
    }
    val fontPickerChevronState = animateFloatAsState(
        targetValue = if (expandFontPicker) 180f else 0f,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.78f, stiffnessBase = 440f),
        label = "reader_font_picker_chevron"
    )

    val fontCategoryOptions = remember {
        listOf<Pair<String?, String>>(
            null to "全部",
            "kaiti" to "楷体",
            "serif" to "宋体",
            "sans" to "黑体",
            "rounded" to "圆体",
            "marker" to "手写",
            "custom" to "自定义"
        )
    }
    val filteredFonts = remember(fonts, selectedFontCategory) {
        if (selectedFontCategory == null) fonts
        else fonts.filter { it.category == selectedFontCategory }
    }

    // 0. v3.3.0 一键黄金排版套装（出版精装 / 畅读网文 / 轻小说 / 极简留白，一键联动全套黄金比例）
    SectionTitle("一键黄金排版套装")
    val goldenPresets = remember {
        listOf(
            Triple("出版精装", "18.5sp · 典雅微排") { cfg: ReaderConfig ->
                cfg.copy(
                    fontSizeSp = 18.5f,
                    fontWeight = 400,
                    lineHeightMultiplier = 1.75f,
                    paragraphSpacingEm = 0.65f,
                    firstLineIndentEm = 2.0f,
                    marginHorizontalDp = 24f,
                    marginTopDp = 34f,
                    marginBottomDp = 34f,
                    justifyText = true,
                    chineseMicroTypographyEnabled = true,
                    textLayoutPreset = TextLayoutPreset.PUBLISHED,
                    chapterTitleStyle = com.luminaread.app.data.prefs.ChapterTitleStyle.CLASSIC_BOOK
                )
            },
            Triple("畅读网文", "19.5sp · 疏朗护眼") { cfg: ReaderConfig ->
                cfg.copy(
                    fontSizeSp = 19.5f,
                    fontWeight = 400,
                    lineHeightMultiplier = 1.85f,
                    paragraphSpacingEm = 0.78f,
                    firstLineIndentEm = 2.0f,
                    marginHorizontalDp = 18f,
                    marginTopDp = 30f,
                    marginBottomDp = 30f,
                    justifyText = true,
                    smartTypesettingEnabled = true,
                    chineseMicroTypographyEnabled = true,
                    textLayoutPreset = TextLayoutPreset.WEB_NOVEL,
                    chapterTitleStyle = com.luminaread.app.data.prefs.ChapterTitleStyle.COMPACT_NOVEL
                )
            },
            Triple("轻小说", "18sp · 轻快对话") { cfg: ReaderConfig ->
                cfg.copy(
                    fontSizeSp = 18.0f,
                    fontWeight = 400,
                    lineHeightMultiplier = 1.68f,
                    paragraphSpacingEm = 0.52f,
                    firstLineIndentEm = 2.0f,
                    marginHorizontalDp = 20f,
                    marginTopDp = 32f,
                    marginBottomDp = 32f,
                    justifyText = true,
                    chineseMicroTypographyEnabled = true,
                    textLayoutPreset = TextLayoutPreset.LIGHT_NOVEL,
                    chapterTitleStyle = com.luminaread.app.data.prefs.ChapterTitleStyle.MINIMAL_MAGAZINE
                )
            },
            Triple("极简留白", "17.5sp · 宽边齐头") { cfg: ReaderConfig ->
                cfg.copy(
                    fontSizeSp = 17.5f,
                    fontWeight = 400,
                    lineHeightMultiplier = 1.95f,
                    paragraphSpacingEm = 0.90f,
                    firstLineIndentEm = 0.0f,
                    marginHorizontalDp = 32f,
                    marginTopDp = 40f,
                    marginBottomDp = 40f,
                    justifyText = true,
                    chineseMicroTypographyEnabled = true,
                    textLayoutPreset = TextLayoutPreset.AUTO,
                    chapterTitleStyle = com.luminaread.app.data.prefs.ChapterTitleStyle.MINIMAL_MAGAZINE
                )
            }
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        goldenPresets.forEach { (title, sub, transform) ->
            val targetSample = transform(config)
            val isMatched = kotlin.math.abs(config.fontSizeSp - targetSample.fontSizeSp) < 0.3f &&
                kotlin.math.abs(config.lineHeightMultiplier - targetSample.lineHeightMultiplier) < 0.04f &&
                kotlin.math.abs(config.marginHorizontalDp - targetSample.marginHorizontalDp) < 2f
            val chipGlaze = if (isMatched) AccentGlazeTokens.saturated(palette.accent, palette.isDark, config) else null
            Box(
                modifier = Modifier
                    .clip(fontCardShape)
                    .then(
                        if (chipGlaze != null) {
                            Modifier
                                .background(chipGlaze.fillBrush, fontCardShape)
                                .border(0.9.dp, chipGlaze.borderBrush, fontCardShape)
                        } else {
                            Modifier
                                .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.45f else 0.56f), fontCardShape)
                                .border(0.6.dp, palette.divider.copy(alpha = 0.72f), fontCardShape)
                        }
                    )
                    .luminaPressable(pressedScale = 0.96f) {
                        onUpdateConfig(
                            { transform(it) },
                            { b ->
                                val applied = transform(config)
                                b.copy(
                                    fontSizeSp = applied.fontSizeSp,
                                    fontWeight = applied.fontWeight,
                                    lineHeightMultiplier = applied.lineHeightMultiplier,
                                    paragraphSpacingEm = applied.paragraphSpacingEm,
                                    firstLineIndentEm = applied.firstLineIndentEm,
                                    marginHorizontalDp = applied.marginHorizontalDp,
                                    marginTopDp = applied.marginTopDp,
                                    marginBottomDp = applied.marginBottomDp
                                )
                            }
                        )
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = chipGlaze?.contentColor ?: palette.textPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = chipGlaze?.contentColor?.copy(alpha = 0.82f) ?: palette.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }

    // 1. 高频 3 项常用滑块最前（Apple Books 级直达调字号 / 行距 / 边距）
    LabeledSlider(
        label = "字号",
        valueText = "${String.format(Locale.US, "%.1f", config.fontSizeSp)} sp",
        value = config.fontSizeSp,
        range = 12f..32f,
        onValueChange = { v ->
            onUpdateConfig({ it.copy(fontSizeSp = v) }, { it.copy(fontSizeSp = v) })
        }
    )
    LabeledSlider(
        label = "行距倍率",
        valueText = "${String.format(Locale.US, "%.2f", config.lineHeightMultiplier)}x",
        value = config.lineHeightMultiplier,
        range = 1.2f..2.4f,
        onValueChange = { v ->
            onUpdateConfig({ it.copy(lineHeightMultiplier = v) }, { it.copy(lineHeightMultiplier = v) })
        }
    )
    LabeledSlider(
        label = "水平页边距",
        valueText = "${config.marginHorizontalDp.roundToInt()} dp",
        value = config.marginHorizontalDp,
        range = 12f..88f,
        onValueChange = { v ->
            onUpdateConfig({ it.copy(marginHorizontalDp = v) }, { it.copy(marginHorizontalDp = v) })
        }
    )

    // 2. 阅读字体默认收为清爽一行「当前字体 + 切换字体 ▾」，点击展开分类选卡
    LuminaSubCard(
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 11.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(luminaShape(8.dp))
                    .luminaPressable(pressedScale = 0.985f) { expandFontPicker = !expandFontPicker },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "阅读字体",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                    Text(
                        text = currentFont?.displayName ?: "系统衬线",
                        fontFamily = currentFontFamily,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (expandFontPicker) "收起" else "切换字体",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = palette.accent
                )
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = if (expandFontPicker) "收起字体列表" else "展开字体列表",
                    tint = palette.accent,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = fontPickerChevronState.value }
                )
            }

            LuminaAnimatedExpand(visible = expandFontPicker) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    HorizontalDivider(color = palette.divider.copy(alpha = 0.42f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "按字形筛选",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textSecondary
                        )
                        TextButton(
                            onClick = { fontPicker.launch(arrayOf("*/*")) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Icon(Icons.Outlined.Add, null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("导入字体", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    FontCategoryPillRow(
                        options = fontCategoryOptions,
                        selected = selectedFontCategory,
                        onSelect = { selectedFontCategory = it },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (filteredFonts.isEmpty()) {
                        Text(
                            text = "当前分类暂无已导入字体，点击右上角「导入字体」支持 .ttf / .otf / .ttc。",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            filteredFonts.forEach { font ->
                                val selected = config.fontId == font.id && font.isDownloaded
                                val dlState = fontDownloadStates[font.id]
                                val isCloudPending = font.sourceKind == FontSourceKind.CLOUD && !font.isDownloaded
                                val fontFamily = rememberAsyncFontFamily(font)
                                LuminaSubCard(
                                    selected = selected,
                                    shape = fontCardShape,
                                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                                    onClick = {
                                        if (isCloudPending) {
                                            if (dlState !is com.luminaread.app.ui.theme.FontDownloadState.Downloading) {
                                                onShowMessage("开始免梯下载「${font.displayName}」…")
                                                fontDownloader.downloadFont(
                                                    option = font,
                                                    useMirrorFallback = config.updateUseMirrorFallback,
                                                    onCompleted = { res ->
                                                        res.onSuccess {
                                                            onUpdateConfig(
                                                                { it.copy(fontId = font.id) },
                                                                { it.copy(fontId = font.id) }
                                                            )
                                                            onShowMessage("已下载并切换至「${font.displayName}」")
                                                        }.onFailure { err ->
                                                            onShowMessage("下载失败：${err.message ?: "网络波动"}")
                                                        }
                                                    }
                                                )
                                            }
                                        } else {
                                            onUpdateConfig(
                                                { it.copy(fontId = font.id) },
                                                { it.copy(fontId = font.id) }
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(1.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = font.displayName,
                                                    fontFamily = fontFamily,
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        fontSize = 14.5.sp,
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                                    ),
                                                    color = palette.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .clip(capsuleShape)
                                                        .background(palette.surface.copy(alpha = 0.72f))
                                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                                ) {
                                                    Text(
                                                        text = if (isCloudPending) {
                                                            "云端 · ${FontCatalog.formatSizeMb(font.sizeBytes)}"
                                                        } else {
                                                            fontCategoryDisplayName(font.category)
                                                        },
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                                        color = if (isCloudPending) palette.accent else palette.textSecondary
                                                    )
                                                }
                                            }
                                            val previewSub = when (dlState) {
                                                is com.luminaread.app.ui.theme.FontDownloadState.Downloading ->
                                                    "正在下载 ${dlState.percent}% · ${dlState.routeLabel}"
                                                is com.luminaread.app.ui.theme.FontDownloadState.Failed ->
                                                    "下载失败：${dlState.message}（点击重试）"
                                                null -> if (isCloudPending) {
                                                    "${FontCatalog.formatSizeMb(font.sizeBytes)} · 点击下载"
                                                } else {
                                                    "春风得意马蹄疾"
                                                }
                                            }
                                            Text(
                                                text = previewSub,
                                                fontFamily = fontFamily,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) palette.accent else palette.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        when {
                                            dlState is com.luminaread.app.ui.theme.FontDownloadState.Downloading -> {
                                                androidx.compose.material3.CircularProgressIndicator(
                                                    progress = { (dlState.percent / 100f).coerceIn(0.05f, 1f) },
                                                    color = palette.accent,
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            isCloudPending -> {
                                                Text(
                                                    text = "下载",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = palette.accent
                                                )
                                            }
                                            font.sourceKind == FontSourceKind.CLOUD -> {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    if (selected) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.Check,
                                                            contentDescription = "已选",
                                                            tint = palette.accent,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                    IconButton(
                                                        onClick = {
                                                            fontDownloader.deleteDownloadedFont(font)
                                                            if (config.fontId == font.id) {
                                                                onUpdateConfig(
                                                                    { it.copy(fontId = "lxgw_wenkai") },
                                                                    { it.copy(fontId = "lxgw_wenkai") }
                                                                )
                                                            }
                                                            onShowMessage("已清理「${font.displayName}」缓存字体")
                                                        },
                                                        modifier = Modifier.size(28.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.DeleteOutline,
                                                            contentDescription = "删除已下载字体",
                                                            tint = palette.textSecondary,
                                                            modifier = Modifier.size(15.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            font.sourceKind == FontSourceKind.CUSTOM -> {
                                                val entry = customFonts.firstOrNull { it.id == font.id }
                                                if (entry != null) {
                                                    IconButton(onClick = { onRemoveFont(entry) }, modifier = Modifier.size(28.dp)) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.DeleteOutline,
                                                            contentDescription = "删除字体",
                                                            tint = palette.textSecondary,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            selected -> {
                                                Icon(
                                                    imageVector = Icons.Outlined.Check,
                                                    contentDescription = "已选",
                                                    tint = palette.accent,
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
        }
    }

    // 3. 精调排印（默认收起：字重 / 段距 / 字距 / 缩进 / 上下边距 / 双栏距）
    val fineTypoChevron by animateFloatAsState(
        targetValue = if (expandFineTypography) 180f else 0f,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.78f, stiffnessBase = 440f),
        label = "reader_fine_typo_chevron"
    )
    LuminaSubCard(
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 11.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(luminaShape(8.dp))
                    .luminaPressable(pressedScale = 0.985f) { expandFineTypography = !expandFineTypography },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.Tune, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "精调排印",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary
                    )
                    Text(
                        text = "字重 ${config.fontWeight} · 段距 ${String.format(Locale.US, "%.1f", config.paragraphSpacingEm)}em · 缩进 ${String.format(Locale.US, "%.1f", config.firstLineIndentEm)}em",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = if (expandFineTypography) "收起" else "展开",
                    tint = palette.textSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = fineTypoChevron }
                )
            }

            LuminaAnimatedExpand(visible = expandFineTypography) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HorizontalDivider(color = palette.divider.copy(alpha = 0.45f))
                    LabeledSlider(
                        label = "字重",
                        valueText = "${config.fontWeight}",
                        value = config.fontWeight.toFloat(),
                        range = 300f..700f,
                        steps = 3,
                        onValueChange = { v ->
                            val w = (v / 100f).roundToInt() * 100
                            onUpdateConfig({ it.copy(fontWeight = w) }, { it.copy(fontWeight = w) })
                        }
                    )
                    LabeledSlider(
                        label = "段间距",
                        valueText = "${String.format(Locale.US, "%.2f", config.paragraphSpacingEm)} em",
                        value = config.paragraphSpacingEm,
                        range = 0f..1.8f,
                        onValueChange = { v ->
                            onUpdateConfig({ it.copy(paragraphSpacingEm = v) }, { it.copy(paragraphSpacingEm = v) })
                        }
                    )
                    LabeledSlider(
                        label = "字间距",
                        valueText = "${String.format(Locale.US, "%.2f", config.letterSpacingEm)} em",
                        value = config.letterSpacingEm,
                        range = -0.02f..0.15f,
                        onValueChange = { v ->
                            onUpdateConfig({ it.copy(letterSpacingEm = v) }, { it.copy(letterSpacingEm = v) })
                        }
                    )
                    LabeledSlider(
                        label = "首行缩进",
                        valueText = "${String.format(Locale.US, "%.1f", config.firstLineIndentEm)} em",
                        value = config.firstLineIndentEm,
                        range = 0f..3f,
                        onValueChange = { v ->
                            onUpdateConfig({ it.copy(firstLineIndentEm = v) }, { it.copy(firstLineIndentEm = v) })
                        }
                    )
                    LabeledSlider(
                        label = "上边距",
                        valueText = "${config.marginTopDp.roundToInt()} dp",
                        value = config.marginTopDp,
                        range = 16f..72f,
                        onValueChange = { v ->
                            onUpdateConfig({ it.copy(marginTopDp = v) }, { it.copy(marginTopDp = v) })
                        }
                    )
                    LabeledSlider(
                        label = "下边距",
                        valueText = "${config.marginBottomDp.roundToInt()} dp",
                        value = config.marginBottomDp,
                        range = 16f..72f,
                        onValueChange = { v ->
                            onUpdateConfig({ it.copy(marginBottomDp = v) }, { it.copy(marginBottomDp = v) })
                        }
                    )
                    LabeledSlider(
                        label = "双栏栏间距",
                        valueText = "${config.columnGapDp.roundToInt()} dp",
                        value = config.columnGapDp,
                        range = 20f..84f,
                        onValueChange = { v ->
                            onUpdateConfig({ it.copy(columnGapDp = v) }, { it.copy(columnGapDp = v) })
                        }
                    )
                }
            }
        }
    }

    SwitchRow(
        title = "正文两端对齐",
        subtitle = null,
        checked = config.justifyText,
        onCheckedChange = { checked ->
            onUpdateConfig({ it.copy(justifyText = checked) }, { it.copy(justifyText = checked) })
        }
    )
    SwitchRow(
        title = "中文微排印",
        subtitle = "标点挤压、避头尾与中英留白",
        checked = config.chineseMicroTypographyEnabled,
        onCheckedChange = { checked ->
            onUpdateConfig(
                { it.copy(chineseMicroTypographyEnabled = checked) },
                { it.copy(chineseMicroTypographyEnabled = checked) }
            )
        }
    )

    HorizontalDivider(color = palette.divider.copy(alpha = 0.65f))
    SectionTitle("章节标题排版风格")
    GlassSlidingPillRow(
        options = ChapterTitleStyle.entries.map { it to it.label },
        selected = config.chapterTitleStyle,
        onSelect = { style ->
            onUpdateConfig(
                { it.copy(chapterTitleStyle = style) },
                { it.copy(chapterTitleStyle = style) }
            )
        },
        modifier = Modifier.fillMaxWidth()
    )
    Text(
        text = config.chapterTitleStyle.desc,
        style = MaterialTheme.typography.labelSmall,
        color = palette.textSecondary
    )

    HorizontalDivider(color = palette.divider.copy(alpha = 0.65f))
    SectionTitle("文章分类排版与内容净化")
    GlassSlidingPillRow(
        options = TextLayoutPreset.entries.map { it to it.label },
        selected = config.textLayoutPreset,
        onSelect = { preset ->
            onUpdateConfig({ it.copy(textLayoutPreset = preset) }, { it.copy(textLayoutPreset = preset) })
        },
        modifier = Modifier.fillMaxWidth()
    )
    Text(
        text = config.textLayoutPreset.desc,
        style = MaterialTheme.typography.labelSmall,
        color = palette.textSecondary
    )
    SwitchRow(
        title = "智能分段修复",
        subtitle = null,
        checked = config.smartTypesettingEnabled,
        onCheckedChange = { checked ->
            onUpdateConfig({ it.copy(smartTypesettingEnabled = checked) }, { it })
        }
    )
    SwitchRow(
        title = "内容净化规则",
        subtitle = null,
        checked = config.textPurifyEnabled,
        onCheckedChange = { checked ->
            onUpdateConfig({ it.copy(textPurifyEnabled = checked) }, { it.copy(textPurifyEnabled = checked) })
        }
    )
    var showReplaceRulesInReader by remember { mutableStateOf(false) }
    LuminaSecondaryButton(
        onClick = { showReplaceRulesInReader = true },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("管理净化规则", style = MaterialTheme.typography.labelLarge)
    }
    if (showReplaceRulesInReader) {
        com.luminaread.app.ui.settings.ReplaceRulesManagerDialog(
            currentBookId = currentBookId,
            currentBookTitle = currentBookTitle,
            onDismiss = { showReplaceRulesInReader = false },
            onShowMessage = onShowMessage
        )
    }
}

@Composable
private fun FontCategoryPillRow(
    options: List<Pair<String?, String>>,
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val density = LocalDensity.current
    val scrollState = rememberScrollState()
    val canScrollStart by remember(scrollState) { derivedStateOf { scrollState.value > 2 } }
    val canScrollEnd by remember(scrollState) {
        derivedStateOf { scrollState.maxValue > 0 && scrollState.value < scrollState.maxValue - 2 }
    }
    val edgeFadeModifier = if (canScrollStart || canScrollEnd) {
        val fadeWidthPx = with(density) { 24.dp.toPx() }
        Modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithCache {
                val w = size.width
                val fadeBrush = if (w > 4f) {
                    val startFrac = if (canScrollStart) (fadeWidthPx / w).coerceIn(0.02f, 0.25f) else 0f
                    val endFrac = if (canScrollEnd) (1f - fadeWidthPx / w).coerceIn(0.72f, 0.98f) else 1f
                    Brush.horizontalGradient(
                        0f to if (canScrollStart) Color.Transparent else Color.Black,
                        startFrac to Color.Black,
                        endFrac to Color.Black,
                        1f to if (canScrollEnd) Color.Transparent else Color.Black
                    )
                } else null
                onDrawWithContent {
                    drawContent()
                    if (fadeBrush != null) {
                        drawRect(brush = fadeBrush, blendMode = BlendMode.DstIn)
                    }
                }
            }
    } else {
        Modifier
    }

    Row(
        modifier = modifier
            .then(edgeFadeModifier)
            .horizontalScroll(scrollState)
            .padding(end = 12.dp, top = 2.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (key, label) ->
            val isSelected = selected == key
            GlassPill(
                selected = isSelected,
                modifier = Modifier.luminaPressable(pressedScale = 0.95f) { onSelect(key) }
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) LocalContentColor.current else palette.textPrimary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

private fun fontCategoryDisplayName(category: String): String = when (category) {
    "kaiti" -> "楷体"
    "serif" -> "宋体"
    "sans" -> "黑体"
    "rounded" -> "圆体"
    "marker" -> "手写"
    "custom" -> "自定义"
    else -> "字体"
}

// ==================== Tab 3: 阅读方式 ====================

@Composable
private fun ReadingModeTabContent(
    config: ReaderConfig,
    onUpdateConfig: ((ReaderConfig) -> ReaderConfig, (BookReaderOverrides) -> BookReaderOverrides) -> Unit
) {
    val palette = LocalReaderPalette.current

    SectionTitle("阅读模式")
    GlassSegmentedControl(
        options = listOf(
            ReadingMode.PAGINATED to "分页阅读",
            ReadingMode.SCROLLED to "连续滚动"
        ),
        selected = config.readingMode,
        onSelect = { mode ->
            onUpdateConfig({ it.copy(readingMode = mode) }, { it.copy(readingMode = mode) })
        },
        height = 38.dp
    )

    if (config.readingMode == ReadingMode.PAGINATED) {
        SectionTitle("翻页动效（120Hz）")
        GlassSlidingPillRow(
            options = listOf(
                PageTurnEffect.CURL to "仿真卷页",
                PageTurnEffect.COVER to "覆盖",
                PageTurnEffect.SLIDE to "平移",
                PageTurnEffect.FADE to "淡入",
                PageTurnEffect.NONE to "瞬切"
            ),
            selected = config.pageTurnEffect,
            onSelect = { effect ->
                onUpdateConfig({ it.copy(pageTurnEffect = effect) }, { it.copy(pageTurnEffect = effect) })
            },
            modifier = Modifier.fillMaxWidth()
        )

        SectionTitle("分栏策略")
        GlassSegmentedControl(
            options = listOf(
                ColumnMode.AUTO to "自动适配",
                ColumnMode.SINGLE to "单栏",
                ColumnMode.DOUBLE to "双栏对开"
            ),
            selected = config.columnMode,
            onSelect = { mode ->
                onUpdateConfig({ it.copy(columnMode = mode) }, { it.copy(columnMode = mode) })
            },
            height = 38.dp
        )
        Text(
            text = "窄分屏与单栏净宽低于 240dp 时会自动回退单栏保障阅读体验。",
            style = MaterialTheme.typography.labelSmall,
            color = palette.textSecondary
        )
    }

    HorizontalDivider(color = palette.divider.copy(alpha = 0.65f))
    SectionTitle("点击热区与 9 宫格手势")
    var showTapGridEditor by remember { mutableStateOf(false) }
    SwitchRow(
        title = "启用自定义 9 宫格触控",
        subtitle = if (config.useCustomTapGrid) "已启用自定义 3×3 热区" else null,
        checked = config.useCustomTapGrid,
        onCheckedChange = { v ->
            onUpdateConfig({ it.copy(useCustomTapGrid = v) }, { it })
        }
    )
    if (config.useCustomTapGrid) {
        LuminaSecondaryButton(
            onClick = { showTapGridEditor = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("编辑 9 宫格触控热区", style = MaterialTheme.typography.labelLarge)
        }
    } else {
        GlassSlidingPillRow(
            options = listOf(
                TapZoneScheme.STANDARD_THREE_COL to "标准三列",
                TapZoneScheme.LEFT_HAND to "左手模式",
                TapZoneScheme.RIGHT_HAND to "右手模式",
                TapZoneScheme.EDGE_ONLY to "仅边缘翻页",
                TapZoneScheme.ALL_NEXT to "单手全屏下页"
            ),
            selected = config.tapZoneScheme,
            onSelect = { scheme ->
                onUpdateConfig({ it.copy(tapZoneScheme = scheme) }, { it.copy(tapZoneScheme = scheme) })
            },
            modifier = Modifier.fillMaxWidth()
        )
        TextButton(onClick = { showTapGridEditor = true }) {
            Text("高级：自定义 9 宫格热区 →", style = MaterialTheme.typography.labelMedium, color = palette.accent)
        }
    }
    if (showTapGridEditor) {
        TapZoneGridEditorDialog(
            config = config,
            onDismiss = { showTapGridEditor = false },
            onApply = { useCustom, gridJson ->
                onUpdateConfig(
                    { it.copy(useCustomTapGrid = useCustom, customTapGridJson = gridJson) },
                    { it }
                )
            }
        )
    }

    HorizontalDivider(color = palette.divider.copy(alpha = 0.65f))
    SectionTitle("页眉与页脚")
    SwitchRow("显示页眉", null, config.showHeader) { v ->
        onUpdateConfig({ it.copy(showHeader = v) }, { it.copy(showHeader = v) })
    }
    SwitchRow("显示页脚", null, config.showFooter) { v ->
        onUpdateConfig({ it.copy(showFooter = v) }, { it.copy(showFooter = v) })
    }
    SwitchRow("显示章节名", null, config.showChapterTitle) { v ->
        onUpdateConfig({ it.copy(showChapterTitle = v) }, { it.copy(showChapterTitle = v) })
    }
    SwitchRow("显示页码进度", null, config.showProgress) { v ->
        onUpdateConfig({ it.copy(showProgress = v) }, { it.copy(showProgress = v) })
    }
    SwitchRow("显示本章剩余页数", "页脚柔和标注本章还剩几页", config.showRemainingChapterPages) { v ->
        onUpdateConfig({ it.copy(showRemainingChapterPages = v) }, { it.copy(showRemainingChapterPages = v) })
    }
    SwitchRow("显示全书总进度", "页脚展示全书累计百分比", config.showOverallBookProgress) { v ->
        onUpdateConfig({ it.copy(showOverallBookProgress = v) }, { it.copy(showOverallBookProgress = v) })
    }
    SwitchRow("显示时间", null, config.showClock) { v ->
        onUpdateConfig({ it.copy(showClock = v) }, { it.copy(showClock = v) })
    }
    SwitchRow("显示电量", null, config.showBattery) { v ->
        onUpdateConfig({ it.copy(showBattery = v) }, { it.copy(showBattery = v) })
    }

    HorizontalDivider(color = palette.divider.copy(alpha = 0.65f))
    SwitchRow("专注护眼聚光带", "上下柔暗，中间清晰阅读窗", config.focusGuideEnabled) { v ->
        onUpdateConfig({ it.copy(focusGuideEnabled = v) }, { it })
    }
    SectionTitle("自动阅读方式")
    GlassSegmentedControl(
        options = listOf(
            AutoReadMode.CURTAIN_SWEEP to "卷帘推进",
            AutoReadMode.TIMED_FLIP to "定时翻页",
            AutoReadMode.CONTINUOUS_SCROLL to "平滑滚屏"
        ),
        selected = config.autoReadMode,
        onSelect = { mode ->
            onUpdateConfig({
                it.copy(
                    autoReadMode = mode,
                    readingMode = if (mode == AutoReadMode.CONTINUOUS_SCROLL) {
                        ReadingMode.SCROLLED
                    } else {
                        it.readingMode
                    }
                )
            }, { it })
        },
        height = 36.dp
    )
    LabeledSlider(
        label = "自动阅读速度",
        valueText = "${config.autoReadSpeedWpm} 字/分",
        value = config.autoReadSpeedWpm.toFloat(),
        range = 150f..1200f,
        onValueChange = { v ->
            val wpm = v.roundToInt()
            onUpdateConfig({ it.copy(autoReadSpeedWpm = wpm) }, { it })
        }
    )
    SwitchRow("音量键翻页", "使用平板实体音量键上下翻页", config.volumeKeyTurnPage) { v ->
        onUpdateConfig({ it.copy(volumeKeyTurnPage = v) }, { it.copy(volumeKeyTurnPage = v) })
    }
    SwitchRow("阅读时屏幕常亮", "防止长句阅读期间自动息屏", config.keepScreenOn) { v ->
        onUpdateConfig({ it.copy(keepScreenOn = v) }, { it.copy(keepScreenOn = v) })
    }
}

@Composable
private fun SectionTitle(text: String) {
    val palette = LocalReaderPalette.current
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
        color = palette.textPrimary
    )
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit
) {
    val span = (range.endInclusive - range.start).coerceAtLeast(0.01f)
    val computedStep = if (steps > 0) {
        span / (steps + 1)
    } else when {
        span >= 200f -> 50f
        span >= 15f -> 1f
        span >= 5f -> 0.5f
        else -> 0.05f
    }
    SafeSettingsSlider(
        label = label,
        value = value,
        range = range,
        step = computedStep,
        formatValue = { v ->
            if (abs(v - value) < 0.0001f) valueText
            else String.format(Locale.US, if (computedStep >= 1f) "%.0f" else "%.2f", v)
        },
        onValueCommit = onValueChange
    )
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalReaderPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
            }
        }
        LuminaSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
