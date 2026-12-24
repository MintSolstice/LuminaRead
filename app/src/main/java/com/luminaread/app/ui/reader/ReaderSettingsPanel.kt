package com.luminaread.app.ui.reader

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminaread.app.data.prefs.BookReaderOverrides
import com.luminaread.app.data.prefs.ColumnMode
import com.luminaread.app.data.prefs.CustomFontEntry
import com.luminaread.app.data.prefs.PageTurnEffect
import com.luminaread.app.data.prefs.PaperTextureType
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ReadingMode
import com.luminaread.app.data.prefs.TapZoneScheme
import androidx.compose.runtime.CompositionLocalProvider
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaBackdrop
import com.luminaread.app.ui.glass.LocalLuminaHazeState
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.FontSourceKind
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.SettingsScope
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Readest 级全量阅读器美化设置面板：
 * - EXPANDED (>= 840dp)：右侧 380dp 悬浮抽屉，不遮挡左侧正文实时透视预览；
 * - MEDIUM (560..839dp)：居中/侧边浮动圆角卡片；
 * - COMPACT (< 560dp)：全宽底部 ModalBottomSheet。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderSettingsPanel(
    visible: Boolean = true,
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    settingsScope: SettingsScope,
    hasBookOverride: Boolean,
    onScopeChange: (SettingsScope) -> Unit,
    onUpdateConfig: (transformGlobal: (ReaderConfig) -> ReaderConfig, transformOverride: (BookReaderOverrides) -> BookReaderOverrides) -> Unit,
    onClearBookOverrides: () -> Unit,
    onImportFont: (Uri) -> Unit,
    onRemoveFont: (CustomFontEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current

    val topBarInset = if (layout.isExpanded) {
        maxOf(
            WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
            WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
        )
    } else 0.dp
    val bottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val scope = rememberCoroutineScope()
    val sheetDragY = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) sheetDragY.snapTo(0f)
    }

    val content: @Composable () -> Unit = {
        ReaderSettingsBody(
            config = config,
            customFonts = customFonts,
            settingsScope = settingsScope,
            hasBookOverride = hasBookOverride,
            topBarInset = topBarInset,
            bottomInset = if (layout.isCompact) bottomInset else 0.dp,
            showDragHandle = layout.isCompact,
            onScopeChange = onScopeChange,
            onUpdateConfig = onUpdateConfig,
            onClearBookOverrides = onClearBookOverrides,
            onImportFont = onImportFont,
            onRemoveFont = onRemoveFont,
            onDismiss = onDismiss
        )
    }

    val quickMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)
    when {
        layout.isExpanded -> {
            // 双层动画：遮罩淡入淡出 + 右侧 380dp 悬浮液态玻璃抽屉弹簧滑入滑出
            Box(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(quickMs, easing = LuminaMotion.StandardEasing)),
                    exit = fadeOut(tween(quickMs, easing = LuminaMotion.StandardEasing))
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
                    enter = slideInHorizontally(LuminaMotion.intOffsetSpring(config)) { it },
                    exit = slideOutHorizontally(tween(quickMs, easing = LuminaMotion.StandardEasing)) { it },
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
                        content()
                    }
                }
            }
        }

        layout.isMedium -> {
            Box(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(quickMs, easing = LuminaMotion.StandardEasing)),
                    exit = fadeOut(tween(quickMs, easing = LuminaMotion.StandardEasing))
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
                    enter = slideInHorizontally(LuminaMotion.intOffsetSpring(config)) { it } +
                        fadeIn(tween(quickMs, easing = LuminaMotion.StandardEasing)),
                    exit = slideOutHorizontally(tween(quickMs, easing = LuminaMotion.StandardEasing)) { it } +
                        fadeOut(tween(quickMs, easing = LuminaMotion.StandardEasing)),
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    GlassSurface(
                        tier = GlassTier.SHEET,
                        modifier = Modifier
                            .padding(16.dp)
                            .widthIn(min = 340.dp, max = 420.dp)
                            .fillMaxHeight(0.86f)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                    ) {
                        content()
                    }
                }
            }
        }

        else -> {
            // 手机端统一升级为同窗口真·液态玻璃底部滑出抽屉（与上下控制栏、听书、声景面板 100% 家族一致）
            Box(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(
                        if (quickMs <= 0) snap()
                        else tween(quickMs, easing = LuminaMotion.StandardEasing)
                    ),
                    exit = fadeOut(
                        if (quickMs <= 0) snap()
                        else tween(quickMs, easing = LuminaMotion.StandardEasing)
                    )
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
                    enter = slideInVertically(LuminaMotion.intOffsetSpring(config)) { it },
                    exit = slideOutVertically(
                        if (quickMs <= 0) snap()
                        else tween(quickMs, easing = LuminaMotion.StandardEasing)
                    ) { it },
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    GlassSurface(
                        tier = GlassTier.SHEET,
                        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 560.dp)
                            .fillMaxHeight(0.78f)
                            .offset { IntOffset(0, sheetDragY.value.coerceAtLeast(0f).roundToInt()) }
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragCancel = {
                                        scope.launch {
                                            sheetDragY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
                                        }
                                    },
                                    onDragEnd = {
                                        if (sheetDragY.value > 180f) {
                                            onDismiss()
                                        } else {
                                            scope.launch {
                                                sheetDragY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
                                            }
                                        }
                                    },
                                    onVerticalDrag = { _, dragAmount ->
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
                        content()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSettingsBody(
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    settingsScope: SettingsScope,
    hasBookOverride: Boolean,
    topBarInset: androidx.compose.ui.unit.Dp,
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
    showDragHandle: Boolean = false,
    onScopeChange: (SettingsScope) -> Unit,
    onUpdateConfig: ((ReaderConfig) -> ReaderConfig, (BookReaderOverrides) -> BookReaderOverrides) -> Unit,
    onClearBookOverrides: () -> Unit,
    onImportFont: (Uri) -> Unit,
    onRemoveFont: (CustomFontEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("主题纸面", "字体排版", "阅读方式")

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

        // 顶栏标题 + 精致作用域轻量切换胶囊 + 关闭按钮（彻底告别两排大黑杠的压迫感）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 8.dp, top = if (showDragHandle) 6.dp else topBarInset + 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "阅读美化与排版",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            // 轻量单行作用域切换胶囊（全局 / 仅本书）
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.55f else 0.72f))
                    .border(0.6.dp, palette.divider.copy(alpha = 0.72f), CircleShape)
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(SettingsScope.GLOBAL to "全局", SettingsScope.BOOK to "仅本书").forEach { (sc, label) ->
                    val active = settingsScope == sc
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (active) {
                                    if (palette.isDark) palette.accent.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.94f)
                                } else Color.Transparent
                            )
                            .luminaPressable(pressedScale = 0.94f) { onScopeChange(sc) }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (active) palette.textPrimary else palette.textSecondary
                        )
                    }
                }
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = "关闭", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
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

        // 唯一一排轻盈 3-Tab 液态玻璃分段条
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            GlassSegmentedControl(
                options = tabs.mapIndexed { idx, title -> idx to title },
                selected = selectedTab,
                onSelect = { selectedTab = it },
                height = 36.dp
            )
        }

        val tabQuickMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                val sign = if (targetState >= initialState) 1 else -1
                (slideInHorizontally(tween(tabQuickMs, easing = LuminaMotion.StandardEasing)) { sign * 28 } +
                    fadeIn(tween(tabQuickMs, easing = LuminaMotion.StandardEasing)))
                    .togetherWith(
                        slideOutHorizontally(tween(tabQuickMs, easing = LuminaMotion.StandardEasing)) { -sign * 22 } +
                            fadeOut(tween(tabQuickMs, easing = LuminaMotion.StandardEasing))
                    )
            },
            label = "reader_settings_tab",
            modifier = Modifier.weight(1f)
        ) { tab ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (tab) {
                    0 -> ThemeTabContent(config = config, onUpdateConfig = onUpdateConfig)
                    1 -> TypographyTabContent(
                        config = config,
                        customFonts = customFonts,
                        onUpdateConfig = onUpdateConfig,
                        onImportFont = onImportFont,
                        onRemoveFont = onRemoveFont
                    )
                    2 -> ReadingModeTabContent(config = config, onUpdateConfig = onUpdateConfig)
                }
                Spacer(modifier = Modifier.height(16.dp))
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
    val palette = LocalReaderPalette.current
    var showCustomEditor by remember { mutableStateOf(config.themeId == ReaderThemes.CUSTOM_THEME_ID) }

    val pickBgLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val uriStr = uri.toString()
            onUpdateConfig(
                { it.copy(customBackgroundUri = uriStr) },
                { it.copy(customBackgroundUri = uriStr) }
            )
        }
    }

    SectionTitle("精选纸墨主题（${ReaderThemes.Presets.size} 套）")
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        ReaderThemes.Presets.chunked(3).forEach { rowThemes ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                rowThemes.forEach { theme ->
                    val selected = config.themeId == theme.id
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = theme.background,
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                width = if (selected) 1.8.dp else 0.7.dp,
                                color = if (selected) theme.accent else palette.divider.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clip(RoundedCornerShape(14.dp))
                            .luminaPressable(pressedScale = 0.96f) {
                                showCustomEditor = false
                                onUpdateConfig(
                                    {
                                        if (theme.isDark) {
                                            it.copy(
                                                themeId = theme.id,
                                                customBgColorHex = null,
                                                customTextColorHex = null,
                                                customAccentColorHex = null,
                                                lastDarkThemeId = theme.id,
                                                lastDarkCustomBgHex = null,
                                                lastDarkCustomTextHex = null,
                                                lastDarkCustomAccentHex = null
                                            )
                                        } else {
                                            it.copy(
                                                themeId = theme.id,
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
                                    {
                                        it.copy(
                                            themeId = theme.id,
                                            customBgColorHex = null,
                                            customTextColorHex = null,
                                            customAccentColorHex = null
                                        )
                                    }
                                )
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "文",
                                    color = theme.textPrimary,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                )
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(theme.accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            tint = ReaderThemes.contrastTextOn(theme.accent),
                                            modifier = Modifier.size(11.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = theme.name,
                                color = theme.textPrimary,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                repeat((3 - rowThemes.size).coerceAtLeast(0)) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }

    // 快捷强调色圆点行（跟随主题 + 12 色）
    SectionTitle("强调色（12 色快捷切换）")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ReaderThemes.AccentPresets.forEach { preset ->
            val selected = config.customAccentColorHex == null && config.accentPresetId == preset.id
            val dotColor = preset.color ?: ReaderThemes.byId(config.themeId).accent
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(dotColor)
                    .border(
                        width = if (selected) 2.5.dp else 1.dp,
                        color = if (selected) palette.textPrimary else palette.divider,
                        shape = CircleShape
                    )
                    .luminaPressable {
                        val overrideHex = preset.hex.takeIf { it.isNotBlank() }
                        onUpdateConfig(
                            { it.copy(accentPresetId = preset.id, customAccentColorHex = null) },
                            { it.copy(customAccentColorHex = overrideHex) }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(Icons.Outlined.Check, null, tint = ReaderThemes.contrastTextOn(dotColor), modifier = Modifier.size(14.dp))
                }
            }
        }
    }

    // 自定义主题调色板按钮
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { showCustomEditor = !showCustomEditor }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Palette, null, tint = palette.accent, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (showCustomEditor) "收起自定义配色编辑器" else "自定义纸面 / 文字 / 强调色",
                style = MaterialTheme.typography.labelLarge,
                color = palette.textPrimary
            )
        }
    }

    LuminaAnimatedExpand(visible = showCustomEditor) {
        CustomColorEditor(
            currentPalette = palette,
            onApply = { bgHex, textHex, accentHex ->
                onUpdateConfig(
                    {
                        val isDarkCustom = ReaderThemes.resolve(
                            it.copy(
                                themeId = ReaderThemes.CUSTOM_THEME_ID,
                                customBgColorHex = bgHex,
                                customTextColorHex = textHex,
                                customAccentColorHex = accentHex
                            )
                        ).isDark
                        if (isDarkCustom) {
                            it.copy(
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
                            it.copy(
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
                    {
                        it.copy(
                            themeId = ReaderThemes.CUSTOM_THEME_ID,
                            customBgColorHex = bgHex,
                            customTextColorHex = textHex,
                            customAccentColorHex = accentHex
                        )
                    }
                )
            }
        )
    }

    HorizontalDivider(color = palette.divider)

    // 纸张纹理与强度
    SectionTitle("纸感纹理")
    GlassSlidingPillRow(
        options = listOf(
            PaperTextureType.NONE to "纯净无纹",
            PaperTextureType.RICE_PAPER to "宣纸纤维",
            PaperTextureType.COTTON to "柔棉纸",
            PaperTextureType.NEWSPRINT to "新闻纸",
            PaperTextureType.LINEN to "亚麻布纹"
        ),
        selected = config.paperTexture,
        onSelect = { type ->
            onUpdateConfig({ it.copy(paperTexture = type) }, { it.copy(paperTexture = type) })
        },
        modifier = Modifier.fillMaxWidth()
    )
    if (config.paperTexture != PaperTextureType.NONE) {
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

    // 自定义背景图
    SectionTitle("自定义背景图")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = { pickBgLauncher.launch(arrayOf("image/*")) },
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceVariant),
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Outlined.Image, null, tint = palette.textPrimary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (config.customBackgroundUri.isNullOrBlank()) "从相册选取背景" else "更换背景图",
                color = palette.textPrimary
            )
        }
        if (!config.customBackgroundUri.isNullOrBlank()) {
            TextButton(onClick = {
                onUpdateConfig(
                    { it.copy(customBackgroundUri = null) },
                    { it.copy(customBackgroundUri = null) }
                )
            }) {
                Text("清除", color = Color(0xFFB84C4C))
            }
        }
    }

    SwitchRow(
        title = "暗黑模式插图柔化",
        subtitle = "降低夜读时白底插图的亮度与刺眼对比度",
        checked = config.softenImagesInDarkMode,
        onCheckedChange = { checked ->
            onUpdateConfig(
                { it.copy(softenImagesInDarkMode = checked) },
                { it.copy(softenImagesInDarkMode = checked) }
            )
        }
    )
}

@Composable
private fun CustomColorEditor(
    currentPalette: com.luminaread.app.ui.theme.ReaderThemePalette,
    onApply: (bgHex: String, textHex: String, accentHex: String) -> Unit
) {
    var targetSlot by remember { mutableIntStateOf(0) } // 0=背景, 1=正文, 2=强调
    var bgHex by remember { mutableStateOf(ReaderThemes.colorToHex(currentPalette.background)) }
    var textHex by remember { mutableStateOf(ReaderThemes.colorToHex(currentPalette.textPrimary)) }
    var accentHex by remember { mutableStateOf(ReaderThemes.colorToHex(currentPalette.accent)) }

    val activeHex = when (targetSlot) {
        0 -> bgHex
        1 -> textHex
        else -> accentHex
    }
    val activeColor = ReaderThemes.parseHexColor(activeHex) ?: currentPalette.accent
    val hsv = remember(activeColor) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(activeColor.toArgb(), it) }
    }

    fun updateSlotColor(hex: String) {
        when (targetSlot) {
            0 -> bgHex = hex
            1 -> textHex = hex
            else -> accentHex = hex
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = currentPalette.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("背景色" to bgHex, "正文色" to textHex, "强调色" to accentHex).forEachIndexed { idx, (label, hex) ->
                    val c = ReaderThemes.parseHexColor(hex) ?: Color.Gray
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (targetSlot == idx) currentPalette.surface else Color.Transparent)
                            .border(
                                1.dp,
                                if (targetSlot == idx) currentPalette.accent else currentPalette.divider,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { targetSlot = idx }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(0.5.dp, Color.Gray.copy(alpha = 0.5f), CircleShape)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(label, style = MaterialTheme.typography.labelMedium, color = currentPalette.textPrimary)
                    }
                }
            }

            // 预设快速色板
            val swatches = when (targetSlot) {
                0 -> listOf("#F9F7F2", "#F3ECE0", "#E8DFC8", "#DFE8DC", "#E4E6E8", "#18222F", "#1E1F22", "#000000")
                1 -> listOf("#1F2328", "#2E261E", "#3D3226", "#1D2F24", "#D8DEE6", "#D2CFC9", "#B4B1AC", "#9AA5B1")
                else -> listOf("#3E6B5E", "#8C5B32", "#4A6FA5", "#7B5B82", "#A45353", "#2F6F4E", "#D29B6B", "#6EA8FE")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                swatches.forEach { sw ->
                    val swColor = ReaderThemes.parseHexColor(sw) ?: Color.Gray
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(swColor)
                            .border(
                                if (activeHex.equals(sw, true)) 2.dp else 0.75.dp,
                                if (activeHex.equals(sw, true)) currentPalette.accent else Color.Gray.copy(alpha = 0.4f),
                                CircleShape
                            )
                            .clickable {
                                updateSlotColor(sw)
                                onApply(
                                    if (targetSlot == 0) sw else bgHex,
                                    if (targetSlot == 1) sw else textHex,
                                    if (targetSlot == 2) sw else accentHex
                                )
                            }
                    )
                }
            }

            // HSV 微调滑块
            LabeledSlider(
                label = "色相 (H)",
                valueText = "${hsv[0].roundToInt()}°",
                value = hsv[0],
                range = 0f..360f,
                onValueChange = { h ->
                    val newHex = ReaderThemes.colorToHex(Color(android.graphics.Color.HSVToColor(floatArrayOf(h, hsv[1], hsv[2]))))
                    updateSlotColor(newHex)
                }
            )
            LabeledSlider(
                label = "明度 (V)",
                valueText = "${(hsv[2] * 100f).roundToInt()}%",
                value = hsv[2],
                range = 0f..1f,
                onValueChange = { v ->
                    val newHex = ReaderThemes.colorToHex(Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], v))))
                    updateSlotColor(newHex)
                }
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = activeHex,
                    onValueChange = { input ->
                        updateSlotColor(input.take(9))
                    },
                    label = { Text("Hex 色值") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { onApply(bgHex, textHex, accentHex) },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("应用配色")
                }
            }
        }
    }
}

// ==================== Tab 2: 字体排版 ====================

@Composable
private fun TypographyTabContent(
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    onUpdateConfig: ((ReaderConfig) -> ReaderConfig, (BookReaderOverrides) -> BookReaderOverrides) -> Unit,
    onImportFont: (Uri) -> Unit,
    onRemoveFont: (CustomFontEntry) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val fonts = remember(customFonts) { FontCatalog.allFonts(context, customFonts) }

    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) onImportFont(uri)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        SectionTitle("阅读字体")
        TextButton(onClick = { fontPicker.launch(arrayOf("*/*")) }) {
            Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("导入 .ttf / .otf", style = MaterialTheme.typography.labelLarge)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fonts.forEach { font ->
            val selected = config.fontId == font.id
            val fontFamily = remember(font.id, font.filePath) {
                FontCatalog.resolveFontFamily(context, font)
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (selected) palette.accent.copy(alpha = 0.10f) else palette.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = if (selected) 1.5.dp else 0.75.dp,
                        color = if (selected) palette.accent else palette.divider,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        onUpdateConfig(
                            { it.copy(fontId = font.id) },
                            { it.copy(fontId = font.id) }
                        )
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "“春风得意马蹄疾”",
                            fontFamily = fontFamily,
                            fontSize = 16.sp,
                            color = palette.textPrimary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${font.displayName} · ${font.subtitle}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) palette.accent else palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (font.sourceKind == FontSourceKind.CUSTOM) {
                        val entry = customFonts.firstOrNull { it.id == font.id }
                        if (entry != null) {
                            IconButton(onClick = { onRemoveFont(entry) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.DeleteOutline, "删除字体", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    } else if (selected) {
                        Icon(Icons.Outlined.Check, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    HorizontalDivider(color = palette.divider)
    SectionTitle("精细排印参数")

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
        label = "行距倍率",
        valueText = "${String.format(Locale.US, "%.2f", config.lineHeightMultiplier)}x",
        value = config.lineHeightMultiplier,
        range = 1.2f..2.4f,
        onValueChange = { v ->
            onUpdateConfig({ it.copy(lineHeightMultiplier = v) }, { it.copy(lineHeightMultiplier = v) })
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
        label = "水平页边距",
        valueText = "${config.marginHorizontalDp.roundToInt()} dp",
        value = config.marginHorizontalDp,
        range = 12f..88f,
        onValueChange = { v ->
            onUpdateConfig({ it.copy(marginHorizontalDp = v) }, { it.copy(marginHorizontalDp = v) })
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
    SwitchRow(
        title = "正文两端对齐",
        subtitle = "纸书级齐行排印效果",
        checked = config.justifyText,
        onCheckedChange = { checked ->
            onUpdateConfig({ it.copy(justifyText = checked) }, { it.copy(justifyText = checked) })
        }
    )
    SwitchRow(
        title = "出版级中文微排印",
        subtitle = "真字符齐行 · 连续标点挤压 · 避头尾 · 中英自动留白",
        checked = config.chineseMicroTypographyEnabled,
        onCheckedChange = { checked ->
            onUpdateConfig(
                { it.copy(chineseMicroTypographyEnabled = checked) },
                { it.copy(chineseMicroTypographyEnabled = checked) }
            )
        }
    )

    HorizontalDivider(color = palette.divider)
    SectionTitle("章节标题排版风格")
    GlassSlidingPillRow(
        options = com.luminaread.app.data.prefs.ChapterTitleStyle.entries.map { it to it.label },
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

    LabeledSlider(
        label = "无损护眼暖光",
        valueText = if (config.eyeCareWarmth <= 0.01f) "关闭" else "${(config.eyeCareWarmth * 100f).roundToInt()}%",
        value = config.eyeCareWarmth.coerceIn(0f, 0.60f),
        range = 0f..0.60f,
        onValueChange = { v ->
            onUpdateConfig({ it.copy(eyeCareWarmth = v) }, { it.copy(eyeCareWarmth = v) })
        }
    )

    HorizontalDivider(color = palette.divider)
    SectionTitle("文章分类排版与内容净化")
    GlassSlidingPillRow(
        options = com.luminaread.app.data.prefs.TextLayoutPreset.entries.map { it to it.label },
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
        title = "智能分段与乱排修复",
        subtitle = "自动修复硬断行残句与多人对话粘连",
        checked = config.smartTypesettingEnabled,
        onCheckedChange = { checked ->
            onUpdateConfig({ it.copy(smartTypesettingEnabled = checked) }, { it })
        }
    )
    SwitchRow(
        title = "启用内容净化规则",
        subtitle = "自动过滤网址水印、分页提示、求票与防盗干扰",
        checked = config.textPurifyEnabled,
        onCheckedChange = { checked ->
            onUpdateConfig({ it.copy(textPurifyEnabled = checked) }, { it.copy(textPurifyEnabled = checked) })
        }
    )
    var showReplaceRulesInReader by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = { showReplaceRulesInReader = true },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("管理净化规则库（24 条内置 + 自定义/导入）", color = palette.accent)
    }
    if (showReplaceRulesInReader) {
        com.luminaread.app.ui.settings.ReplaceRulesManagerDialog(
            onDismiss = { showReplaceRulesInReader = false },
            onShowMessage = {}
        )
    }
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

    HorizontalDivider(color = palette.divider)
    SectionTitle("点击热区与 9 宫格手势")
    var showTapGridEditor by remember { mutableStateOf(false) }
    SwitchRow(
        title = "启用自定义 9 宫格触控",
        subtitle = if (config.useCustomTapGrid) "已启用自定义 3×3 热区映射" else "当前使用预设三列/单手方案",
        checked = config.useCustomTapGrid,
        onCheckedChange = { v ->
            onUpdateConfig({ it.copy(useCustomTapGrid = v) }, { it })
        }
    )
    if (config.useCustomTapGrid) {
        OutlinedButton(
            onClick = { showTapGridEditor = true },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("编辑 9 宫格触控热区", color = palette.accent)
        }
    } else {
        GlassSlidingPillRow(
            options = listOf(
                TapZoneScheme.STANDARD_THREE_COL to "标准三列",
                TapZoneScheme.LEFT_HAND to "左手模式",
                TapZoneScheme.RIGHT_HAND to "右手模式",
                TapZoneScheme.EDGE_ONLY to "仅边缘翻页"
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

    HorizontalDivider(color = palette.divider)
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
    SwitchRow("显示时间", null, config.showClock) { v ->
        onUpdateConfig({ it.copy(showClock = v) }, { it.copy(showClock = v) })
    }
    SwitchRow("显示电量", null, config.showBattery) { v ->
        onUpdateConfig({ it.copy(showBattery = v) }, { it.copy(showBattery = v) })
    }

    HorizontalDivider(color = palette.divider)
    SwitchRow("专注护眼聚光带", "上下柔暗，中间清晰阅读窗", config.focusGuideEnabled) { v ->
        onUpdateConfig({ it.copy(focusGuideEnabled = v) }, { it })
    }
    SectionTitle("自动阅读方式")
    GlassSegmentedControl(
        options = listOf(
            com.luminaread.app.data.prefs.AutoReadMode.CURTAIN_SWEEP to "卷帘推进",
            com.luminaread.app.data.prefs.AutoReadMode.TIMED_FLIP to "定时翻页",
            com.luminaread.app.data.prefs.AutoReadMode.CONTINUOUS_SCROLL to "平滑滚屏"
        ),
        selected = config.autoReadMode,
        onSelect = { mode ->
            onUpdateConfig({
                it.copy(
                    autoReadMode = mode,
                    readingMode = if (mode == com.luminaread.app.data.prefs.AutoReadMode.CONTINUOUS_SCROLL) {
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
private fun OptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) palette.accent.copy(alpha = 0.14f) else palette.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier
            .border(
                width = if (selected) 1.5.dp else 0.75.dp,
                color = if (selected) palette.accent else palette.divider,
                shape = RoundedCornerShape(10.dp)
            )
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) palette.accent else palette.textPrimary,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
        )
    }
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
    com.luminaread.app.ui.components.SafeSettingsSlider(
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
        com.luminaread.app.ui.components.LuminaSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
