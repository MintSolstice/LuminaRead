package com.luminaread.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.ui.theme.FontDownloadState
import com.luminaread.app.viewmodel.AppServices
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminaread.app.data.prefs.ChineseConvertMode
import com.luminaread.app.data.prefs.ColumnMode
import com.luminaread.app.data.prefs.CustomFontEntry
import com.luminaread.app.data.prefs.PageTurnEffect
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ReadingMode
import com.luminaread.app.data.prefs.StatusBarMode
import com.luminaread.app.data.prefs.TapZoneScheme
import com.luminaread.app.data.prefs.TextLayoutPreset
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.SafeSettingsSlider
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.reader.TapZoneGridEditorDialog
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.FontSourceKind
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberAsyncFontFamily
import java.util.Locale
import kotlin.math.roundToInt

// ==================== 3. 阅读排版（拆平为 3 张独立 LazyColumn 子卡，阅读字体展开零兄弟重测） ====================

@Composable
internal fun TypographyLayoutAndTurnCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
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
            val pageTurnOptions = remember {
                listOf(
                    PageTurnEffect.CURL to "仿真",
                    PageTurnEffect.COVER to "覆盖",
                    PageTurnEffect.SLIDE to "平移",
                    PageTurnEffect.FADE to "淡入",
                    PageTurnEffect.NONE to "瞬切"
                )
            }
            val columnModeOptions = remember {
                listOf(
                    ColumnMode.AUTO to "自动栏",
                    ColumnMode.SINGLE to "单栏",
                    ColumnMode.DOUBLE to "双栏"
                )
            }
            val readingModeOptions = remember {
                listOf(
                    ReadingMode.PAGINATED to "左右翻页",
                    ReadingMode.SCROLLED to "上下滚动"
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsFieldLabel(title = "翻页动画")
                GlassSegmentedControl(
                    options = pageTurnOptions,
                    selected = config.pageTurnEffect,
                    onSelect = { e -> if (canInteract()) onUpdateGlobal { it.copy(pageTurnEffect = e) } }
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsFieldLabel(title = "页面分栏")
                GlassSegmentedControl(
                    options = columnModeOptions,
                    selected = config.columnMode,
                    onSelect = { m -> if (canInteract()) onUpdateGlobal { it.copy(columnMode = m) } }
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsFieldLabel(title = "翻页方式")
                GlassSegmentedControl(
                    options = readingModeOptions,
                    selected = config.readingMode,
                    onSelect = { m -> if (canInteract()) onUpdateGlobal { it.copy(readingMode = m) } }
                )
            }
        }
    }
}

@Composable
internal fun TypographyFontsCollapsibleCard(
    context: android.content.Context,
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onImportFontClick: () -> Unit,
    onRemoveFont: (CustomFontEntry) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        val fontDownloader = remember(context) { AppServices.get(context).cloudFontDownloadManager }
        val downloadStates by fontDownloader.downloadStates.collectAsStateWithLifecycle()
        val fontRevision by fontDownloader.revision.collectAsStateWithLifecycle()
        val fontItemShape = remember(config.cornerRadiusStyle) {
            luminaShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(12.dp))
        }
        val fonts = remember(customFonts, fontRevision) { FontCatalog.allFonts(context, customFonts) }
        val activeFontName = fonts.firstOrNull { it.id == config.fontId }?.displayName ?: "系统衬线"
        val readyCount = remember(fonts) { fonts.count { it.isDownloaded } }
        LaunchedEffect(config.fontId, customFonts, fontRevision) {
            FontCatalog.warmUpSelectedFontAsync(context, config.fontId, customFonts)
        }

        CollapsibleSettingsCard(
            title = "阅读字体",
            summary = "当前：$activeFontName · 已就绪 $readyCount/${fonts.size} 套",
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
                    androidx.compose.runtime.key(font.id, font.isDownloaded) {
                        val selected = config.fontId == font.id && font.isDownloaded
                        val dlState = downloadStates[font.id]
                        val isCloudPending = font.sourceKind == FontSourceKind.CLOUD && !font.isDownloaded
                        val family = rememberAsyncFontFamily(font)
                        LuminaSubCard(
                            selected = selected,
                            shape = fontItemShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                            onClick = {
                                if (!canInteract()) return@LuminaSubCard
                                if (isCloudPending) {
                                    if (dlState !is FontDownloadState.Downloading) {
                                        fontDownloader.downloadFont(
                                            option = font,
                                            useMirrorFallback = config.updateUseMirrorFallback,
                                            onCompleted = { res ->
                                                if (res.isSuccess) {
                                                    onUpdateGlobal { it.copy(fontId = font.id) }
                                                }
                                            }
                                        )
                                    }
                                } else {
                                    onUpdateGlobal { it.copy(fontId = font.id) }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isCloudPending) font.displayName else "春风得意马蹄疾",
                                        fontFamily = family,
                                        fontSize = 16.sp,
                                        color = palette.textPrimary
                                    )
                                    val subLine = when {
                                        dlState is FontDownloadState.Downloading ->
                                            "${font.displayName} · 正在下载 ${dlState.percent}%（${dlState.routeLabel}）"
                                        dlState is FontDownloadState.Failed ->
                                            "${font.displayName} · 下载失败（轻点重试）"
                                        isCloudPending ->
                                            "${FontCatalog.formatSizeMb(font.sizeBytes)} · 点击下载"
                                        font.sourceKind == FontSourceKind.CLOUD ->
                                            "${font.displayName} · 已下载 ${FontCatalog.formatSizeMb(font.sizeBytes)}"
                                        else -> font.displayName
                                    }
                                    Text(
                                        text = subLine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) palette.accent else palette.textSecondary
                                    )
                                }
                                when {
                                    dlState is FontDownloadState.Downloading -> {
                                        CircularProgressIndicator(
                                            progress = { (dlState.percent / 100f).coerceIn(0.05f, 1f) },
                                            color = palette.accent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    isCloudPending -> {
                                        Icon(
                                            imageVector = Icons.Outlined.CloudDownload,
                                            contentDescription = "免梯下载字体",
                                            tint = palette.accent,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    font.sourceKind == FontSourceKind.CLOUD -> {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (selected) {
                                                Icon(Icons.Outlined.Check, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                            }
                                            IconButton(
                                                onClick = {
                                                    if (!canInteract()) return@IconButton
                                                    fontDownloader.deleteDownloadedFont(font)
                                                    if (config.fontId == font.id) {
                                                        onUpdateGlobal { it.copy(fontId = "lxgw_wenkai") }
                                                    }
                                                },
                                                modifier = Modifier.size(30.dp)
                                            ) {
                                                Icon(Icons.Outlined.DeleteOutline, "清理已下载字体", tint = palette.textSecondary, modifier = Modifier.size(17.dp))
                                            }
                                        }
                                    }
                                    font.sourceKind == FontSourceKind.CUSTOM -> {
                                        val entry = customFonts.firstOrNull { it.id == font.id }
                                        if (entry != null) {
                                            IconButton(
                                                onClick = { if (canInteract()) onRemoveFont(entry) },
                                                modifier = Modifier.size(30.dp)
                                            ) {
                                                Icon(Icons.Outlined.DeleteOutline, "删除", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                    selected -> {
                                        Icon(Icons.Outlined.Check, null, tint = palette.accent, modifier = Modifier.size(18.dp))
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

@Composable
internal fun TypographyTextAndScreenCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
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
            val chineseConvertOptions = remember {
                listOf(
                    ChineseConvertMode.NONE to "原样",
                    ChineseConvertMode.TO_SIMPLIFIED to "简体",
                    ChineseConvertMode.TO_TRADITIONAL to "繁体"
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsFieldLabel(title = "简繁转换")
                GlassSegmentedControl(
                    options = chineseConvertOptions,
                    selected = config.chineseConvertMode,
                    onSelect = { m -> if (canInteract()) onUpdateGlobal { it.copy(chineseConvertMode = m) } }
                )
            }
            SafeSettingsSlider(
                label = "自动阅读",
                value = config.autoReadSpeedWpm.toFloat(),
                range = 150f..1200f,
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
internal fun PurifyAndGestureSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit = {}
) {
    run {
        var showReplaceRulesDialog by remember { mutableStateOf(false) }
        SettingsSectionCard(
            title = "内容净化与智能分段",
            summary = "${config.textLayoutPreset.label} · ${if (config.textPurifyEnabled) "净化已开" else "净化已关"}"
        ) {
            MiniSwitch("内容净化规则", config.textPurifyEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(textPurifyEnabled = v) }
            }
            MiniSwitch("智能分段与拆行", config.smartTypesettingEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(smartTypesettingEnabled = v) }
            }
            MiniSwitch("防盗乱码自动换源", config.antiTheftAutoHealEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(antiTheftAutoHealEnabled = v) }
            }
            SettingsFieldLabel(title = "默认文体排版")
            val textLayoutOptions = remember {
                TextLayoutPreset.entries.map { it to it.label }
            }
            GlassSlidingPillRow(
                options = textLayoutOptions,
                selected = config.textLayoutPreset,
                onSelect = { preset ->
                    if (canInteract()) onUpdateGlobal { it.copy(textLayoutPreset = preset) }
                },
                modifier = Modifier.fillMaxWidth()
            )
            LuminaPrimaryButton(
                onClick = { if (canInteract()) showReplaceRulesDialog = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("管理净化规则库", style = MaterialTheme.typography.labelLarge)
            }
        }
        if (showReplaceRulesDialog) {
            ReplaceRulesManagerDialog(
                onDismiss = { showReplaceRulesDialog = false },
                onShowMessage = onShowMessage
            )
        }
    }
}

// ==================== 翻页、触控与屏幕（归属阅读） ====================

@Composable
internal fun ReadingInteractionSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    useWideDualColumn: Boolean = false
) {
    run {
        var showTapGridDialog by remember { mutableStateOf(false) }
        val tapLabel = if (config.useCustomTapGrid) {
            "自定义 9 宫格"
        } else {
            when (config.tapZoneScheme) {
                TapZoneScheme.STANDARD_THREE_COL -> "标准"
                TapZoneScheme.LEFT_HAND -> "左手"
                TapZoneScheme.RIGHT_HAND -> "右手"
                TapZoneScheme.EDGE_ONLY -> "边缘"
                TapZoneScheme.ALL_NEXT -> "全屏下页"
            }
        }
        val statusLabel = when (config.statusBarMode) {
            StatusBarMode.HIDE_IN_READER -> "阅读隐藏"
            StatusBarMode.ALWAYS_HIDE -> "全程隐藏"
            StatusBarMode.ALWAYS_SHOW -> "始终显示"
        }
        val tapZoneOptions = remember {
            listOf(
                TapZoneScheme.STANDARD_THREE_COL to "标准",
                TapZoneScheme.LEFT_HAND to "左手",
                TapZoneScheme.RIGHT_HAND to "右手",
                TapZoneScheme.EDGE_ONLY to "边缘",
                TapZoneScheme.ALL_NEXT to "全屏下页"
            )
        }
        val statusBarOptions = remember {
            listOf(
                StatusBarMode.HIDE_IN_READER to "阅读隐藏",
                StatusBarMode.ALWAYS_HIDE to "全程隐藏",
                StatusBarMode.ALWAYS_SHOW to "始终显示"
            )
        }

        val tapAndTurnCard: @Composable () -> Unit = {
            SettingsSectionCard(
                title = "翻页与热区",
                summary = "$tapLabel · ${if (config.volumeKeyTurnPage) "音量翻页" else "触控翻页"}"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsFieldLabel(
                        title = "点击翻页区域",
                        trailingHint = if (config.useCustomTapGrid) "当前用 9 宫格" else ""
                    )
                    GlassSegmentedControl(
                        options = tapZoneOptions,
                        selected = config.tapZoneScheme,
                        onSelect = { t ->
                            if (canInteract()) {
                                // 切换到预设翻页方案时自动停用自定义 9 宫格，彻底杜绝预设沦为假开关
                                onUpdateGlobal { it.copy(tapZoneScheme = t, useCustomTapGrid = false) }
                            }
                        }
                    )
                }
                LuminaSecondaryButton(
                    onClick = { if (canInteract()) showTapGridDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (config.useCustomTapGrid) "编辑 9 宫格触控热区（已启用）" else "自定义 9 宫格触控热区",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                MiniSwitch("专注聚光带", config.focusGuideEnabled, canInteract) { v ->
                    onUpdateGlobal { it.copy(focusGuideEnabled = v) }
                }
                MiniSwitch("音量键翻页", config.volumeKeyTurnPage, canInteract) { v ->
                    onUpdateGlobal { it.copy(volumeKeyTurnPage = v) }
                }
                MiniSwitch("在线阅读自动加入书架", config.autoAddOnlineBookToShelf, canInteract) { v ->
                    onUpdateGlobal { it.copy(autoAddOnlineBookToShelf = v) }
                }
            }
        }

        val stylusCard: @Composable () -> Unit = {
            SettingsSectionCard(
                title = "平板触控笔",
                summary = if (config.stylusDirectHighlightEnabled) "直划高亮已开" else "常规触控"
            ) {
                MiniSwitch("笔尖直划即高亮", config.stylusDirectHighlightEnabled, canInteract) { v ->
                    onUpdateGlobal { it.copy(stylusDirectHighlightEnabled = v) }
                }
                MiniSwitch("笔尖悬停准星", config.stylusHoverPreviewEnabled, canInteract) { v ->
                    onUpdateGlobal { it.copy(stylusHoverPreviewEnabled = v) }
                }
                MiniSwitch("侧键 / 方向键翻页", config.stylusSideKeyTurnPage, canInteract) { v ->
                    onUpdateGlobal { it.copy(stylusSideKeyTurnPage = v) }
                }
            }
        }

        val screenCard: @Composable () -> Unit = {
            SettingsSectionCard(
                title = "屏幕与状态栏",
                summary = "$statusLabel · ${if (config.keepScreenOn) "常亮" else "自动熄屏"}"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsFieldLabel(title = "顶部状态栏")
                    GlassSegmentedControl(
                        options = statusBarOptions,
                        selected = config.statusBarMode,
                        onSelect = { m -> if (canInteract()) onUpdateGlobal { it.copy(statusBarMode = m) } }
                    )
                }
                MiniSwitch("屏幕常亮", config.keepScreenOn, canInteract) { v ->
                    onUpdateGlobal { it.copy(keepScreenOn = v) }
                }
                MiniSwitch("铺满挖孔区域", config.extendIntoCutout, canInteract) { v ->
                    onUpdateGlobal { it.copy(extendIntoCutout = v) }
                }
            }
        }

        if (useWideDualColumn) {
            SettingsAdaptivePairRow(
                left = tapAndTurnCard,
                right = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        stylusCard()
                        screenCard()
                    }
                }
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                tapAndTurnCard()
                stylusCard()
                screenCard()
            }
        }

        if (showTapGridDialog) {
            TapZoneGridEditorDialog(
                config = config,
                onDismiss = { showTapGridDialog = false },
                onApply = { useCustom, gridJson ->
                    onUpdateGlobal { it.copy(useCustomTapGrid = useCustom, customTapGridJson = gridJson) }
                }
            )
        }
    }
}

// ==================== 漫画默认偏好 ====================

@Composable
internal fun ComicSettingsSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    run {
        val parsedMode = com.luminaread.app.core.comic.ComicReadingMode.parse(config.comicReadingMode)
        val mode = parsedMode.name
        val modeLabel = when (parsedMode) {
            com.luminaread.app.core.comic.ComicReadingMode.RTL -> "日漫右→左"
            com.luminaread.app.core.comic.ComicReadingMode.LTR -> "普漫左→右"
            com.luminaread.app.core.comic.ComicReadingMode.WEBTOON -> "条漫"
        }
        SettingsSectionCard(
            title = "漫画阅读默认",
            summary = "$modeLabel · ${if (config.comicDoublePageOnTablet) "平板双页开" else "单页"}"
        ) {
            val comicModeOptions = remember {
                listOf(
                    "WEBTOON" to "条漫",
                    "RTL" to "日漫右→左",
                    "LTR" to "普漫左→右"
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsFieldLabel(title = "默认阅读方向")
                GlassSegmentedControl(
                    options = comicModeOptions,
                    selected = mode,
                    onSelect = { m -> if (canInteract()) onUpdateGlobal { it.copy(comicReadingMode = m) } }
                )
            }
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
