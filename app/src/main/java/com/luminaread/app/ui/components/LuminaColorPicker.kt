package com.luminaread.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.readableAccentOnGlass
import com.luminaread.app.ui.theme.AccentCategory
import com.luminaread.app.ui.theme.AccentPreset
import com.luminaread.app.ui.theme.AccentPresets
import com.luminaread.app.ui.theme.AtelierStylePreset
import com.luminaread.app.ui.theme.AtelierStylePresets
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemePalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.ThemeCategory
import com.luminaread.app.ui.theme.rememberSemanticColors
import java.util.Locale
import kotlin.math.roundToInt

private val FEATURED_THEME_IDS: List<String> = listOf(
    ReaderThemes.FrostWhite.id,
    ReaderThemes.WarmPaper.id,
    ReaderThemes.BambooGreen.id,
    ReaderThemes.PureWhiteMono.id,
    ReaderThemes.QuietNightBlue.id,
    ReaderThemes.OledBlack.id
)

private val FEATURED_ACCENT_IDS: List<String> = listOf(
    AccentPresets.THEME_DEFAULT_ID,
    AccentPresets.COVER_DYNAMIC_ID,
    "ios_blue",
    "linear_indigo",
    "arc_violet",
    "coral_sunset",
    "emerald_teal",
    "berry_rose"
)

// ==================== 1. 五套一键风格套装（紧凑横滑迷你卡，总高 <= 64dp） ====================

/**
 * 5 套一键美学风格套装横滑紧凑迷你卡（总高 52dp，不抢视觉焦点、一点即换整套风格）：
 * - 青瓷微光 / 羊皮书房 / 暗夜曜石 / 极简白玻 / 极速墨韵；
 * - 零外层套娃卡片、零每帧分配（全部 Shape 与色盘绘制均缓存）。
 */
@Composable
fun LuminaAtelierPresetRow(
    config: ReaderConfig,
    onApplyPreset: (AtelierStylePreset) -> Unit,
    canInteract: () -> Boolean = { true },
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val haptic = LocalHapticFeedback.current
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(13.dp)
    val cardShape = remember(cardCorner) { luminaShape(cardCorner) }
    val swatchShape = remember { luminaShape(8.dp) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AtelierStylePresets.all.forEach { preset ->
            val isMatched = remember(
                preset.id,
                config.themeId,
                config.accentPresetId,
                config.glassMode,
                config.eInkFastMode,
                config.customBgColorHex,
                config.customAccentColorHex
            ) {
                val target = preset.applyTo(config)
                config.customBgColorHex == null &&
                    config.customAccentColorHex == null &&
                    config.themeId == target.themeId &&
                    config.accentPresetId == target.accentPresetId &&
                    config.glassMode == target.glassMode &&
                    config.eInkFastMode == target.eInkFastMode
            }

            val borderColor by animateColorAsState(
                targetValue = if (isMatched) palette.accent else palette.divider.copy(alpha = 0.72f),
                animationSpec = LuminaMotion.colorSpec(LuminaMotion.QUICK_MS, config),
                label = "atelier_border_${preset.id}"
            )
            val containerBg = if (isMatched) {
                palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
            } else {
                palette.surface.copy(alpha = if (palette.isDark) 0.72f else 0.88f)
            }
            val shortTag = remember(preset.subtitle) {
                preset.subtitle.substringBefore(" ·").ifBlank { preset.subtitle }
            }

            Row(
                modifier = Modifier
                    .height(50.dp)
                    .widthIn(min = 112.dp)
                    .clip(cardShape)
                    .background(containerBg, cardShape)
                    .border(
                        width = if (isMatched) 1.3.dp else 0.7.dp,
                        color = borderColor,
                        shape = cardShape
                    )
                    .luminaPressable(pressedScale = 0.96f) {
                        if (!canInteract()) return@luminaPressable
                        if (config.hapticsEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onApplyPreset(preset)
                    }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 30dp 微缩双色纸页徽章（drawWithCache 零每帧分配）
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(swatchShape)
                        .background(preset.previewBg, swatchShape)
                        .border(0.6.dp, preset.previewText.copy(alpha = 0.16f), swatchShape),
                    contentAlignment = Alignment.Center
                ) {
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val cornerTri = Path().apply {
                                    moveTo(size.width, size.height * 0.44f)
                                    lineTo(size.width, size.height)
                                    lineTo(size.width * 0.44f, size.height)
                                    close()
                                }
                                onDrawBehind {
                                    drawPath(path = cornerTri, color = preset.previewAccent)
                                }
                            }
                    )
                    if (isMatched) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = "已应用",
                            tint = preset.previewAccent,
                            modifier = Modifier.size(14.dp)
                        )
                    } else {
                        Text(
                            text = "Aa",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = preset.previewText
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = preset.name,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        ),
                        color = if (isMatched) {
                            readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary)
                        } else {
                            palette.textPrimary
                        },
                        maxLines = 1
                    )
                    Text(
                        text = shortTag,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = palette.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

// ==================== 2. 六大类双轨强调色选择器（高频精选 + 按需展开 + 零分配） ====================

/**
 * 6 大美学分类 × 22 枚双轨强调色选择器：
 * - [defaultCompact] = true 时默认仅展示 1 行 8 枚清爽纯圆点（不带底行文字，行头右侧优雅显示当前色名与色系）；
 * - 点击「全部 22 色 ▾」平滑展开 6 大分类胶囊 + 22 色带名色卡矩阵 + 可选 [expandedFooter]（如日夜独立开关）；
 * - 所有色块渐变/光环均使用 `drawWithCache` 缓存且 Shape 全部 `remember`，消除滚动与重绘期间 GC。
 */
@Composable
fun LuminaCategorizedAccentSelector(
    selectedAccentPresetId: String,
    customAccentHex: String?,
    themeBaseAccent: Color,
    isDarkTheme: Boolean,
    onSelectPreset: (AccentPreset) -> Unit,
    canInteract: () -> Boolean = { true },
    columns: Int = 5,
    defaultCompact: Boolean = true,
    expandedFooter: (@Composable ColumnScope.() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val haptic = LocalHapticFeedback.current
    val activePreset = remember(selectedAccentPresetId) {
        AccentPresets.findById(selectedAccentPresetId) ?: AccentPresets.all.first()
    }

    var expandedAll by rememberSaveable(defaultCompact) { mutableStateOf(!defaultCompact) }
    var selectedCategory by rememberSaveable { mutableStateOf<AccentCategory?>(null) }

    val toggleShape = remember { luminaShape(8.dp) }
    val itemShape = remember { luminaShape(10.dp) }
    val chevronRotationState = animateFloatAsState(
        targetValue = if (expandedAll) 180f else 0f,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.78f, stiffnessBase = 440f),
        label = "accent_expand_chevron"
    )

    val categoryOptions = remember {
        listOf<Pair<AccentCategory?, String>>(null to "全部") +
            AccentCategory.entries.map { it to it.label }
    }
    val featuredPresets = remember(activePreset.id) {
        val base = FEATURED_ACCENT_IDS.mapNotNull { AccentPresets.findById(it) }.toMutableList()
        if (base.none { it.id == activePreset.id } && base.isNotEmpty()) {
            base[base.lastIndex] = activePreset
        }
        base.toList()
    }
    val displayedPresets = remember(selectedCategory) {
        val cat = selectedCategory
        if (cat == null) AccentPresets.all
        else AccentPresets.byCategory(cat)
    }

    val effectiveStatusLabel = remember(customAccentHex, activePreset) {
        if (!customAccentHex.isNullOrBlank()) {
            "自定义 · ${customAccentHex.uppercase(Locale.US)}"
        } else {
            "${activePreset.name} · ${activePreset.category.label}"
        }
    }
    val effectiveSwatchColor = remember(customAccentHex, activePreset, themeBaseAccent, isDarkTheme) {
        ReaderThemes.parseHexColor(customAccentHex)
            ?: when (activePreset.id) {
                AccentPresets.THEME_DEFAULT_ID -> themeBaseAccent
                else -> activePreset.colorFor(isDarkTheme)
            }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 顶栏：左侧强调色，右侧当前生效色名与色系 + 「全部 22 色 ▾」展开开关
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "强调色",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary
            )
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(effectiveSwatchColor)
                        .border(0.6.dp, palette.divider, CircleShape)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = effectiveStatusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (defaultCompact) {
                Row(
                    modifier = Modifier
                        .clip(toggleShape)
                        .luminaPressable(pressedScale = 0.94f) {
                            if (canInteract()) expandedAll = !expandedAll
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (expandedAll) "收起" else "全部 ${AccentPresets.all.size} 色",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary)
                    )
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (expandedAll) "收起强调色" else "展开全部强调色",
                        tint = readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary),
                        modifier = Modifier
                            .size(15.dp)
                            .graphicsLayer { rotationZ = chevronRotationState.value }
                    )
                }
            }
        }

        val expandSizeModifier = Modifier
            .fillMaxWidth()
            .then(
                if (LuminaMotion.isMotionDisabled(config)) {
                    Modifier
                } else {
                    Modifier.animateContentSize(
                        animationSpec = LuminaMotion.intSizeSpring(config)
                    )
                }
            )

        Column(
            modifier = expandSizeModifier,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!expandedAll) {
                // 紧凑态：仅 1 行 8 枚清爽纯圆点（无底行文字）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    featuredPresets.forEach { preset ->
                        val isSelected = customAccentHex.isNullOrBlank() && activePreset.id == preset.id
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .luminaPressable(pressedScale = 0.90f) {
                                    if (!canInteract()) return@luminaPressable
                                    if (config.hapticsEnabled) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    onSelectPreset(preset)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            AccentSwatchCircle(
                                preset = preset,
                                selected = isSelected,
                                themeBaseAccent = themeBaseAccent,
                                isDarkTheme = isDarkTheme,
                                outerSize = 34.dp,
                                dotSize = 26.dp
                            )
                        }
                    }
                }
            } else {
                // 展开态：单一 animateContentSize 弹簧平滑撑开，消除「同帧销毁紧凑行 + 嵌套 AnimatedVisibility 逐帧重排」卡顿
                GlassSlidingPillRow(
                    options = categoryOptions,
                    selected = selectedCategory,
                    onSelect = { cat -> if (canInteract()) selectedCategory = cat },
                    itemHorizontalPadding = 10.dp,
                    itemVerticalPadding = 5.dp,
                    itemSpacing = 5.dp,
                    modifier = Modifier.fillMaxWidth()
                )

                val safeCols = columns.coerceIn(4, 8)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    displayedPresets.chunked(safeCols).forEach { rowPresets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            rowPresets.forEach { preset ->
                                val isSelected = customAccentHex.isNullOrBlank() && activePreset.id == preset.id
                                AccentSwatchItem(
                                    preset = preset,
                                    selected = isSelected,
                                    themeBaseAccent = themeBaseAccent,
                                    isDarkTheme = isDarkTheme,
                                    itemShape = itemShape,
                                    onClick = {
                                        if (!canInteract()) return@AccentSwatchItem
                                        if (config.hapticsEnabled) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        onSelectPreset(preset)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat((safeCols - rowPresets.size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                expandedFooter?.invoke(this)
            }
        }
    }
}

@Composable
private fun AccentSwatchItem(
    preset: AccentPreset,
    selected: Boolean,
    themeBaseAccent: Color,
    isDarkTheme: Boolean,
    itemShape: androidx.compose.ui.graphics.Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current

    Column(
        modifier = modifier
            .clip(itemShape)
            .luminaPressable(pressedScale = 0.92f, onClick = onClick)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        AccentSwatchCircle(
            preset = preset,
            selected = selected,
            themeBaseAccent = themeBaseAccent,
            isDarkTheme = isDarkTheme,
            outerSize = 36.dp,
            dotSize = 28.dp
        )

        Text(
            text = preset.name,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (selected) {
                readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary)
            } else {
                palette.textSecondary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * 零每帧分配的强调色圆点绘制单元：
 * 全部渐变 Brush、Path、Stroke 均在 `drawWithCache` 内按尺寸与色彩参数缓存，杜绝滑动期 GC。
 */
@Composable
private fun AccentSwatchCircle(
    preset: AccentPreset,
    selected: Boolean,
    themeBaseAccent: Color,
    isDarkTheme: Boolean,
    outerSize: Dp,
    dotSize: Dp
) {
    val palette = LocalReaderPalette.current
    val isThemeDefault = preset.id == AccentPresets.THEME_DEFAULT_ID
    val isCoverDynamic = preset.id == AccentPresets.COVER_DYNAMIC_ID
    val dotColor = if (isThemeDefault) themeBaseAccent else preset.colorFor(isDarkTheme)
    val ringColor = if (isCoverDynamic) palette.accent else dotColor

    Box(
        modifier = Modifier.size(outerSize),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val outerR = size.minDimension / 2f
                        val ringCenter = Offset(size.width * 0.5f, size.height * 0.5f)
                        val haloBrush = Brush.radialGradient(
                            colors = listOf(
                                ringColor.copy(alpha = if (palette.isDark) 0.34f else 0.22f),
                                ringColor.copy(alpha = 0.06f),
                                Color.Transparent
                            ),
                            center = ringCenter,
                            radius = outerR
                        )
                        val ringRadius = outerR - 1.4.dp.toPx()
                        val ringStroke = Stroke(width = 1.7.dp.toPx())
                        val strokeColor = ringColor.copy(alpha = 0.92f)
                        onDrawBehind {
                            drawCircle(brush = haloBrush, radius = outerR, center = ringCenter)
                            drawCircle(
                                color = strokeColor,
                                radius = ringRadius,
                                center = ringCenter,
                                style = ringStroke
                            )
                        }
                    }
            )
        }

        Box(
            modifier = Modifier
                .size(dotSize)
                .clip(CircleShape)
                .border(
                    width = if (selected) 1.dp else 0.75.dp,
                    color = if (selected) {
                        palette.surface.copy(alpha = 0.92f)
                    } else {
                        palette.divider.copy(alpha = 0.88f)
                    },
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            when {
                isThemeDefault -> {
                    val halfBg = palette.background
                    val sepColor = Color.White.copy(alpha = if (palette.isDark) 0.34f else 0.76f)
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val diagPath = Path().apply {
                                    moveTo(size.width, 0f)
                                    lineTo(size.width, size.height)
                                    lineTo(0f, size.height)
                                    close()
                                }
                                val cx = size.width * 0.5f
                                val cy = size.height * 0.5f
                                val rOuter = size.minDimension * 0.27f
                                val rInner = rOuter * 0.36f
                                val starPath = Path().apply {
                                    moveTo(cx, cy - rOuter)
                                    lineTo(cx + rInner, cy - rInner)
                                    lineTo(cx + rOuter, cy)
                                    lineTo(cx + rInner, cy + rInner)
                                    lineTo(cx, cy + rOuter)
                                    lineTo(cx - rInner, cy + rInner)
                                    lineTo(cx - rOuter, cy)
                                    lineTo(cx - rInner, cy - rInner)
                                    close()
                                }
                                val lineWidth = 1.dp.toPx()
                                val starStroke = Stroke(width = 0.7.dp.toPx())
                                val starFill = Color.White.copy(alpha = 0.92f)
                                val starOutline = themeBaseAccent.copy(alpha = 0.62f)
                                onDrawBehind {
                                    drawRect(color = themeBaseAccent)
                                    drawPath(path = diagPath, color = halfBg)
                                    drawLine(
                                        color = sepColor,
                                        start = Offset(0f, size.height),
                                        end = Offset(size.width, 0f),
                                        strokeWidth = lineWidth
                                    )
                                    if (!selected) {
                                        drawPath(starPath, color = starFill)
                                        drawPath(starPath, color = starOutline, style = starStroke)
                                    }
                                }
                            }
                    )
                }

                isCoverDynamic -> {
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val prismColors = if (isDarkTheme) {
                                    listOf(
                                        Color(0xFF6BC7AE),
                                        Color(0xFF649BFF),
                                        Color(0xFFB185FF),
                                        Color(0xFFF07A6E),
                                        Color(0xFFE5BD63),
                                        Color(0xFF6BC7AE)
                                    )
                                } else {
                                    listOf(
                                        Color(0xFF2F6658),
                                        Color(0xFF2563C9),
                                        Color(0xFF7B4AC9),
                                        Color(0xFFC44D58),
                                        Color(0xFFC98A2E),
                                        Color(0xFF2F6658)
                                    )
                                }
                                val sweepBrush = Brush.sweepGradient(prismColors)
                                val c = Offset(size.width * 0.5f, size.height * 0.5f)
                                val outerR = size.minDimension * 0.5f
                                val coreR = size.minDimension * 0.34f
                                val coreBrush = Brush.radialGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.82f),
                                        Color.White.copy(alpha = 0.22f),
                                        Color.Transparent
                                    ),
                                    center = c,
                                    radius = coreR
                                )
                                onDrawBehind {
                                    drawCircle(brush = sweepBrush, radius = outerR, center = c)
                                    drawCircle(brush = coreBrush, radius = coreR, center = c)
                                }
                            }
                    )
                }

                else -> {
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val topSheen = Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = if (dotColor.luminance() > 0.65f) 0.18f else 0.14f),
                                    0.45f to Color.Transparent
                                )
                                onDrawBehind {
                                    drawCircle(color = dotColor)
                                    drawCircle(brush = topSheen)
                                }
                            }
                    )
                }
            }

            if (selected) {
                val checkTint = if (isCoverDynamic) {
                    Color(0xFF1A1C1E)
                } else {
                    ReaderThemes.contrastTextOn(dotColor)
                }
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "已选中",
                    tint = checkTint,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

// ==================== 3. 四大类纸张主题微缩卡网格（精选 6 套 + 按需展开 16 套） ====================

/**
 * 4 大类 × 16 套纸张主题分类选择器：
 * - [defaultCompact] = true 时默认仅展示精选 6 套紧凑小卡（2 行、单卡高 48dp、总高 ~104dp）；
 * - 点击右上角「全部 16 套 ▾」平滑展开 4 大分类胶囊与完整 16 套主题卡。
 */
@Composable
fun LuminaCategorizedThemeGrid(
    selectedThemeId: String,
    onSelectTheme: (ReaderThemePalette) -> Unit,
    canInteract: () -> Boolean = { true },
    columns: Int = 3,
    defaultCompact: Boolean = true,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val haptic = LocalHapticFeedback.current

    var expandedAll by rememberSaveable(defaultCompact) { mutableStateOf(!defaultCompact) }
    var selectedCategory by rememberSaveable { mutableStateOf<ThemeCategory?>(null) }

    val chevronRotationState = animateFloatAsState(
        targetValue = if (expandedAll) 180f else 0f,
        animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.78f, stiffnessBase = 440f),
        label = "theme_expand_chevron"
    )

    val categoryOptions = remember {
        listOf<Pair<ThemeCategory?, String>>(null to "全部") +
            ThemeCategory.entries.map { it to it.label }
    }
    val featuredThemes = remember(selectedThemeId) {
        val base = FEATURED_THEME_IDS.mapNotNull { id ->
            ReaderThemes.Presets.firstOrNull { it.id == id }
        }.toMutableList()
        if (selectedThemeId != ReaderThemes.CUSTOM_THEME_ID) {
            val active = ReaderThemes.Presets.firstOrNull { it.id == selectedThemeId }
            if (active != null && base.none { it.id == active.id } && base.isNotEmpty()) {
                base[base.lastIndex] = active
            }
        }
        base.toList()
    }
    val displayedThemes = remember(selectedCategory) {
        val cat = selectedCategory
        if (cat == null) ReaderThemes.Presets
        else ReaderThemes.byCategory(cat)
    }

    val activeThemeName = remember(selectedThemeId) {
        if (selectedThemeId == ReaderThemes.CUSTOM_THEME_ID) "自定义"
        else ReaderThemes.byId(selectedThemeId).name
    }

    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(12.dp)
    val cardShape = remember(cardCorner) { luminaShape(cardCorner) }
    val toggleShape = remember { luminaShape(8.dp) }
    val capsuleShape = remember { luminaCapsuleShape() }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        // 顶栏：纸张主题 + 当前主题名 + 「全部 16 套 ▾」开关
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "纸张主题",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary
            )
            Text(
                text = activeThemeName,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (defaultCompact) {
                Row(
                    modifier = Modifier
                        .clip(toggleShape)
                        .luminaPressable(pressedScale = 0.94f) {
                            if (canInteract()) expandedAll = !expandedAll
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (expandedAll) "收起" else "全部 ${ReaderThemes.Presets.size} 套",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary)
                    )
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (expandedAll) "收起主题列表" else "展开全部主题",
                        tint = readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary),
                        modifier = Modifier
                            .size(15.dp)
                            .graphicsLayer { rotationZ = chevronRotationState.value }
                    )
                }
            }
        }

        val themeExpandModifier = Modifier
            .fillMaxWidth()
            .then(
                if (LuminaMotion.isMotionDisabled(config)) {
                    Modifier
                } else {
                    Modifier.animateContentSize(
                        animationSpec = LuminaMotion.intSizeSpring(config)
                    )
                }
            )

        Column(
            modifier = themeExpandModifier,
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (!expandedAll) {
                // 紧凑态：精选 6 套，手机 3 列 × 2 行（每卡 48dp + 8dp 间距 = 104dp <= 115dp）
                val compactCols = if (columns >= 4) 6 else 3
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    featuredThemes.chunked(compactCols).forEach { rowThemes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowThemes.forEach { theme ->
                                val isSelected = selectedThemeId == theme.id
                                CompactThemeCard(
                                    theme = theme,
                                    isSelected = isSelected,
                                    cardShape = cardShape,
                                    fallbackBorderColor = palette.divider.copy(alpha = 0.85f),
                                    onClick = {
                                        if (!canInteract()) return@CompactThemeCard
                                        if (config.hapticsEnabled) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        onSelectTheme(theme)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat((compactCols - rowThemes.size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                // 展开态：单一 animateContentSize 弹簧平滑撑开，零双动画互搏
                GlassSlidingPillRow(
                    options = categoryOptions,
                    selected = selectedCategory,
                    onSelect = { cat -> if (canInteract()) selectedCategory = cat },
                    itemHorizontalPadding = 11.dp,
                    itemVerticalPadding = 5.dp,
                    itemSpacing = 5.dp,
                    modifier = Modifier.fillMaxWidth()
                )

                val safeCols = columns.coerceIn(2, 4)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    displayedThemes.chunked(safeCols).forEach { rowThemes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowThemes.forEach { theme ->
                                val isSelected = selectedThemeId == theme.id
                                ExpandedThemeCard(
                                    theme = theme,
                                    isSelected = isSelected,
                                    cardShape = cardShape,
                                    capsuleShape = capsuleShape,
                                    fallbackBorderColor = palette.divider.copy(alpha = 0.85f),
                                    onClick = {
                                        if (!canInteract()) return@ExpandedThemeCard
                                        if (config.hapticsEnabled) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        onSelectTheme(theme)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat((safeCols - rowThemes.size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactThemeCard(
    theme: ReaderThemePalette,
    isSelected: Boolean,
    cardShape: androidx.compose.ui.graphics.Shape,
    fallbackBorderColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(cardShape)
            .background(theme.background, cardShape)
            .border(
                width = if (isSelected) 1.75.dp else 0.75.dp,
                color = if (isSelected) theme.accent else fallbackBorderColor,
                shape = cardShape
            )
            .luminaPressable(pressedScale = 0.96f, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Aa",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp
                    ),
                    color = theme.textPrimary
                )
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(15.dp)
                            .clip(CircleShape)
                            .background(theme.accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = "已选",
                            tint = ReaderThemes.contrastTextOn(theme.accent),
                            modifier = Modifier.size(10.dp)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(theme.accent)
                            .border(0.5.dp, theme.textPrimary.copy(alpha = 0.18f), CircleShape)
                    )
                }
            }
            Text(
                text = theme.name,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = theme.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ExpandedThemeCard(
    theme: ReaderThemePalette,
    isSelected: Boolean,
    cardShape: androidx.compose.ui.graphics.Shape,
    capsuleShape: androidx.compose.ui.graphics.Shape,
    fallbackBorderColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(58.dp)
            .clip(cardShape)
            .background(theme.background, cardShape)
            .border(
                width = if (isSelected) 1.75.dp else 0.75.dp,
                color = if (isSelected) theme.accent else fallbackBorderColor,
                shape = cardShape
            )
            .luminaPressable(pressedScale = 0.96f, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Aa",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    ),
                    color = theme.textPrimary
                )
                when {
                    isSelected -> {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(theme.accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = "已选",
                                tint = ReaderThemes.contrastTextOn(theme.accent),
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    }

                    theme.isEInkRecommended -> {
                        Box(
                            modifier = Modifier
                                .clip(capsuleShape)
                                .background(theme.textPrimary.copy(alpha = 0.08f))
                                .border(0.5.dp, theme.textSecondary.copy(alpha = 0.35f), capsuleShape)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "墨水屏",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                color = theme.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = theme.name,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = theme.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(7.5.dp)
                        .clip(CircleShape)
                        .background(theme.accent)
                        .border(0.5.dp, theme.textPrimary.copy(alpha = 0.2f), CircleShape)
                )
            }
        }
    }
}

// ==================== 4. 完整 HSL 调色器（无外层套娃边框 + H/S/L + WCAG + HEX） ====================

private enum class HslPickerMode {
    ACCENT_ONLY,
    FULL_THEME
}

/**
 * 完整 H（色相彩虹条）+ S（饱和度渐变条）+ L（明度条）三轨调色器：
 * - 不自带外层 [LuminaSubCard]，直接融入宿主卡片，彻底消除多重套娃边框；
 * - 支持「仅自定义强调色（保留当前预设纸张）」与「完整自定义纸面」双模式；
 * - 实时计算 WCAG 对比度并显示 `AAA / AA / 偏低` 语义徽章。
 */
@Composable
fun LuminaHslColorPicker(
    currentPalette: ReaderThemePalette,
    customBgHex: String?,
    customTextHex: String?,
    customAccentHex: String?,
    isFullCustomTheme: Boolean,
    onApplyAccentOnly: (accentHex: String) -> Unit,
    onApplyFullTheme: (bgHex: String, textHex: String, accentHex: String) -> Unit,
    onResetCustom: (() -> Unit)? = null,
    canInteract: () -> Boolean = { true },
    modifier: Modifier = Modifier
) {
    val config = LocalLuminaConfig.current
    val semantic = rememberSemanticColors(currentPalette)
    val capsuleShape = remember { luminaCapsuleShape() }
    val innerCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(12.dp)
    val innerShape = remember(innerCorner) { luminaShape(innerCorner) }

    var mode by rememberSaveable {
        mutableStateOf(if (isFullCustomTheme) HslPickerMode.FULL_THEME else HslPickerMode.ACCENT_ONLY)
    }
    var targetSlot by rememberSaveable { mutableIntStateOf(2) } // 0=背景, 1=正文, 2=强调

    var bgHex by remember(customBgHex, currentPalette.id) {
        mutableStateOf(customBgHex ?: ReaderThemes.colorToHex(currentPalette.background))
    }
    var textHex by remember(customTextHex, currentPalette.id) {
        mutableStateOf(customTextHex ?: ReaderThemes.colorToHex(currentPalette.textPrimary))
    }
    var accentHex by remember(customAccentHex, currentPalette.accent) {
        mutableStateOf(customAccentHex ?: ReaderThemes.colorToHex(currentPalette.accent))
    }

    val effectiveSlot = if (mode == HslPickerMode.ACCENT_ONLY) 2 else targetSlot
    val activeHex = when (effectiveSlot) {
        0 -> bgHex
        1 -> textHex
        else -> accentHex
    }

    fun setSlotHex(hex: String) {
        when (effectiveSlot) {
            0 -> bgHex = hex
            1 -> textHex = hex
            else -> accentHex = hex
        }
    }

    var hue by remember { mutableFloatStateOf(165f) }
    var sat by remember { mutableFloatStateOf(0.45f) }
    var light by remember { mutableFloatStateOf(0.42f) }
    var lastSyncedHex by remember { mutableStateOf("") }

    LaunchedEffect(activeHex, effectiveSlot) {
        if (!activeHex.equals(lastSyncedHex, ignoreCase = true)) {
            val parsed = ReaderThemes.parseHexColor(activeHex)
            if (parsed != null) {
                val hsl = FloatArray(3)
                ColorUtils.colorToHSL(parsed.toArgb(), hsl)
                if (hsl[1] > 0.01f && hsl[2] in 0.02f..0.98f) {
                    hue = hsl[0]
                }
                if (hsl[2] in 0.02f..0.98f) {
                    sat = hsl[1]
                }
                light = hsl[2]
                lastSyncedHex = activeHex
            }
        }
    }

    fun emitFromHsl(nextH: Float, nextS: Float, nextL: Float) {
        hue = nextH.coerceIn(0f, 360f)
        sat = nextS.coerceIn(0f, 1f)
        light = nextL.coerceIn(0f, 1f)
        val argb = ColorUtils.HSLToColor(floatArrayOf(hue, sat, light))
        val hex = ReaderThemes.colorToHex(Color(argb))
        lastSyncedHex = hex
        setSlotHex(hex)
    }

    val previewBg = if (mode == HslPickerMode.ACCENT_ONLY) {
        currentPalette.background
    } else {
        ReaderThemes.parseHexColor(bgHex) ?: currentPalette.background
    }
    val previewText = if (mode == HslPickerMode.ACCENT_ONLY) {
        currentPalette.textPrimary
    } else {
        ReaderThemes.parseHexColor(textHex) ?: currentPalette.textPrimary
    }
    val previewAccent = ReaderThemes.parseHexColor(accentHex) ?: currentPalette.accent
    val activeColor = when (effectiveSlot) {
        0 -> previewBg
        1 -> previewText
        else -> previewAccent
    }

    val contrastPairLabel: String
    val contrastRatio: Double
    if (mode == HslPickerMode.ACCENT_ONLY || effectiveSlot == 2) {
        contrastPairLabel = "强调色 / 纸面"
        contrastRatio = ReaderThemes.contrastRatio(previewAccent, previewBg)
    } else {
        contrastPairLabel = "正文 / 纸面"
        contrastRatio = ReaderThemes.contrastRatio(previewText, previewBg)
    }
    val (contrastGrade, contrastBadgeColor) = when {
        contrastRatio >= 7.0 -> "AAA" to semantic.success
        contrastRatio >= 4.5 -> "AA" to semantic.info
        contrastRatio >= 3.0 -> "大字 AA" to semantic.warning
        else -> "偏低" to semantic.danger
    }

    val modeOptions = remember {
        listOf(
            HslPickerMode.ACCENT_ONLY to "仅自定义强调色",
            HslPickerMode.FULL_THEME to "完整自定义纸面"
        )
    }

    val hueGradient = remember {
        listOf(
            Color(0xFFFF3B30),
            Color(0xFFFFCC00),
            Color(0xFF34C759),
            Color(0xFF00C7BE),
            Color(0xFF007AFF),
            Color(0xFFAF52DE),
            Color(0xFFFF3B30)
        )
    }
    val satGradient = remember(hue, light) {
        val midL = light.coerceIn(0.18f, 0.82f)
        listOf(
            Color(ColorUtils.HSLToColor(floatArrayOf(hue, 0f, midL))),
            Color(ColorUtils.HSLToColor(floatArrayOf(hue, 0.5f, midL))),
            Color(ColorUtils.HSLToColor(floatArrayOf(hue, 1f, midL)))
        )
    }
    val lightGradient = remember(hue, sat) {
        listOf(
            Color(ColorUtils.HSLToColor(floatArrayOf(hue, sat, 0.04f))),
            Color(ColorUtils.HSLToColor(floatArrayOf(hue, sat, 0.50f))),
            Color(ColorUtils.HSLToColor(floatArrayOf(hue, sat, 0.96f)))
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassSegmentedControl(
            options = modeOptions,
            selected = mode,
            onSelect = { nextMode ->
                if (!canInteract()) return@GlassSegmentedControl
                mode = nextMode
                if (nextMode == HslPickerMode.ACCENT_ONLY) {
                    targetSlot = 2
                }
            },
            height = 36.dp
        )

        // 实时微缩书页预览 + WCAG 对比度徽章
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(innerShape)
                .background(previewBg, innerShape)
                .border(0.75.dp, currentPalette.divider.copy(alpha = 0.85f), innerShape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (mode == HslPickerMode.ACCENT_ONLY) "保留当前纸面 · 仅调强调色" else "云海初霁 · 实时纸面预览",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = previewAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "清风拂过书页，墨韵与光影恰到好处。",
                    style = MaterialTheme.typography.bodySmall,
                    color = previewText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(capsuleShape)
                        .background(contrastBadgeColor.copy(alpha = 0.16f))
                        .border(0.6.dp, contrastBadgeColor.copy(alpha = 0.55f), capsuleShape)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "$contrastGrade ${String.format(Locale.US, "%.1f", contrastRatio)}:1",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = contrastBadgeColor
                    )
                }
                Text(
                    text = contrastPairLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = previewText.copy(alpha = 0.65f)
                )
            }
        }

        if (mode == HslPickerMode.FULL_THEME) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("背景色" to bgHex, "正文色" to textHex, "强调色" to accentHex).forEachIndexed { idx, (label, hex) ->
                    val slotColor = ReaderThemes.parseHexColor(hex) ?: Color.Gray
                    val selected = targetSlot == idx
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(innerShape)
                            .background(if (selected) currentPalette.surface else Color.Transparent, innerShape)
                            .border(
                                width = if (selected) 1.2.dp else 0.7.dp,
                                color = if (selected) currentPalette.accent else currentPalette.divider.copy(alpha = 0.8f),
                                shape = innerShape
                            )
                            .luminaPressable(pressedScale = 0.96f) {
                                if (canInteract()) targetSlot = idx
                            }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(13.dp)
                                .clip(CircleShape)
                                .background(slotColor)
                                .border(0.6.dp, currentPalette.divider, CircleShape)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = currentPalette.textPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // 快捷参考色点
        val quickSwatches = remember(effectiveSlot, currentPalette.isDark) {
            when (effectiveSlot) {
                0 -> listOf("#FAF9F6", "#F5EFE2", "#ECE2C9", "#E3ECDF", "#E6E5E1", "#15202B", "#1E1F22", "#000000")
                1 -> listOf("#1F2328", "#2E261E", "#362A1B", "#223026", "#D3DCE6", "#D6D3CD", "#BFBDBA", "#F2F2F2")
                else -> if (currentPalette.isDark) {
                    listOf("#6BC7AE", "#649BFF", "#E5A35E", "#F07A6E", "#AE99DB", "#7CC979", "#E5BD63", "#F2F2F7")
                } else {
                    listOf("#2F6658", "#1D56C9", "#8F5624", "#B33F34", "#64518E", "#3B6E3A", "#8A6518", "#1C1C1E")
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            quickSwatches.forEach { sw ->
                val swColor = ReaderThemes.parseHexColor(sw) ?: Color.Gray
                val isSwSelected = activeHex.equals(sw, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(swColor)
                        .border(
                            width = if (isSwSelected) 2.dp else 0.75.dp,
                            color = if (isSwSelected) currentPalette.accent else currentPalette.divider,
                            shape = CircleShape
                        )
                        .luminaPressable(pressedScale = 0.90f) {
                            if (!canInteract()) return@luminaPressable
                            setSlotHex(sw)
                        }
                )
            }
        }

        HslSliderRow(
            label = "色相 H",
            valueText = "${hue.roundToInt()}°",
            value = hue,
            valueRange = 0f..360f,
            trackGradient = hueGradient,
            thumbColor = Color(ColorUtils.HSLToColor(floatArrayOf(hue, 0.85f, 0.50f))),
            onValueChange = { nextH -> emitFromHsl(nextH, sat, light) }
        )
        HslSliderRow(
            label = "饱和度 S",
            valueText = "${(sat * 100f).roundToInt()}%",
            value = sat,
            valueRange = 0f..1f,
            trackGradient = satGradient,
            thumbColor = activeColor,
            onValueChange = { nextS -> emitFromHsl(hue, nextS, light) }
        )
        HslSliderRow(
            label = "明度 L",
            valueText = "${(light * 100f).roundToInt()}%",
            value = light,
            valueRange = 0.02f..0.98f,
            trackGradient = lightGradient,
            thumbColor = activeColor,
            onValueChange = { nextL -> emitFromHsl(hue, sat, nextL) }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LuminaTextField(
                value = activeHex,
                onValueChange = { raw -> setSlotHex(raw.take(9)) },
                label = "HEX 色值",
                placeholder = "#2F6658",
                singleLine = true,
                leadingIcon = {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(activeColor)
                            .border(0.75.dp, currentPalette.divider, CircleShape)
                    )
                },
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (!canInteract()) return@Button
                    val parsedAccent = ReaderThemes.parseHexColor(accentHex)?.let(ReaderThemes::colorToHex)
                        ?: ReaderThemes.colorToHex(currentPalette.accent)
                    if (mode == HslPickerMode.ACCENT_ONLY) {
                        onApplyAccentOnly(parsedAccent)
                    } else {
                        val parsedBg = ReaderThemes.parseHexColor(bgHex)?.let(ReaderThemes::colorToHex)
                            ?: ReaderThemes.colorToHex(currentPalette.background)
                        val parsedText = ReaderThemes.parseHexColor(textHex)?.let(ReaderThemes::colorToHex)
                            ?: ReaderThemes.colorToHex(currentPalette.textPrimary)
                        onApplyFullTheme(parsedBg, parsedText, parsedAccent)
                    }
                },
                shape = innerShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = currentPalette.accent,
                    contentColor = ReaderThemes.contrastTextOn(currentPalette.accent)
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.height(42.dp)
            ) {
                Text(
                    text = if (mode == HslPickerMode.ACCENT_ONLY) "应用强调色" else "应用整套",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        if (onResetCustom != null && (customAccentHex != null || isFullCustomTheme)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = { if (canInteract()) onResetCustom() },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.RestartAlt,
                        contentDescription = null,
                        tint = currentPalette.textSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (mode == HslPickerMode.ACCENT_ONLY) "清除自定义强调色" else "重置为预设主题",
                        style = MaterialTheme.typography.labelSmall,
                        color = currentPalette.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun HslSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    trackGradient: List<Color>,
    thumbColor: Color,
    onValueChange: (Float) -> Unit
) {
    val palette = LocalReaderPalette.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = palette.textPrimary
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = palette.textSecondary
            )
        }
        LuminaThinSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            accentColor = thumbColor,
            trackGradient = trackGradient,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
