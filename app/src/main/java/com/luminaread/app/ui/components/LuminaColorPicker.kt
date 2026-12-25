package com.luminaread.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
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

// ==================== 1. 五套一键风格套装画廊 ====================

/**
 * 5 套一键美学风格套装横滑精装画廊（青瓷微光 / 羊皮书房 / 暗夜曜石 / 极简白玻 / 极速墨韵）：
 * - 每卡内置微缩双层纸页 + 琉璃角标预览 + 套装名 + 一句话风格描述；
 * - 点击一键应用整套视觉参数并触发轻触觉反馈。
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
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(16.dp)
    val cardShape = remember(cardCorner) { luminaShape(cardCorner) }
    val innerCorner = (cardCorner - 4.dp).coerceAtLeast(8.dp)
    val innerShape = remember(innerCorner) { luminaShape(innerCorner) }
    val capsuleShape = remember { luminaCapsuleShape() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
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

            LuminaSubCard(
                shape = cardShape,
                borderColor = borderColor,
                containerColor = if (isMatched) {
                    palette.accent.copy(alpha = if (palette.isDark) 0.14f else 0.08f)
                } else {
                    null
                },
                onClick = {
                    if (!canInteract()) return@LuminaSubCard
                    if (config.hapticsEnabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onApplyPreset(preset)
                },
                modifier = Modifier
                    .width(148.dp)
                    .then(
                        if (isMatched) {
                            Modifier.border(1.4.dp, palette.accent, cardShape)
                        } else {
                            Modifier
                        }
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // 微缩双层纸页 + 琉璃角标预览舞台
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(66.dp)
                            .clip(innerShape)
                            .background(preset.previewBg)
                            .border(
                                0.5.dp,
                                preset.previewText.copy(alpha = 0.12f),
                                innerShape
                            )
                    ) {
                        Spacer(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawWithCache {
                                    val glowCenter = Offset(size.width * 0.82f, size.height * 0.24f)
                                    val glowRadius = size.width * 0.62f
                                    val glowBrush = Brush.radialGradient(
                                        colors = listOf(
                                            preset.previewAccent.copy(alpha = 0.28f),
                                            preset.previewAccent.copy(alpha = 0.08f),
                                            Color.Transparent
                                        ),
                                        center = glowCenter,
                                        radius = glowRadius
                                    )
                                    // 后层偏移纸页
                                    val backLeft = 10.dp.toPx()
                                    val backTop = 14.dp.toPx()
                                    val backW = size.width * 0.58f
                                    val backH = size.height - backTop - 6.dp.toPx()
                                    val pageCorner = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                                    // 前层主纸页
                                    val frontLeft = 16.dp.toPx()
                                    val frontTop = 20.dp.toPx()
                                    val frontW = size.width * 0.60f
                                    val frontH = size.height - frontTop - 5.dp.toPx()
                                    val lineH = 2.dp.toPx()
                                    val lineCorner = CornerRadius(1.dp.toPx(), 1.dp.toPx())

                                    onDrawBehind {
                                        drawCircle(brush = glowBrush, radius = glowRadius, center = glowCenter)
                                        drawRoundRect(
                                            color = preset.previewSurface.copy(alpha = 0.68f),
                                            topLeft = Offset(backLeft, backTop),
                                            size = Size(backW, backH),
                                            cornerRadius = pageCorner
                                        )
                                        drawRoundRect(
                                            color = preset.previewText.copy(alpha = 0.10f),
                                            topLeft = Offset(backLeft, backTop),
                                            size = Size(backW, backH),
                                            cornerRadius = pageCorner,
                                            style = Stroke(width = 0.6.dp.toPx())
                                        )
                                        drawRoundRect(
                                            color = preset.previewSurface,
                                            topLeft = Offset(frontLeft, frontTop),
                                            size = Size(frontW, frontH),
                                            cornerRadius = pageCorner
                                        )
                                        drawRoundRect(
                                            color = preset.previewText.copy(alpha = 0.14f),
                                            topLeft = Offset(frontLeft, frontTop),
                                            size = Size(frontW, frontH),
                                            cornerRadius = pageCorner,
                                            style = Stroke(width = 0.7.dp.toPx())
                                        )
                                        // 纸页内微缩文本排印线条
                                        val padX = frontLeft + 7.dp.toPx()
                                        drawRoundRect(
                                            color = preset.previewAccent.copy(alpha = 0.78f),
                                            topLeft = Offset(padX, frontTop + 7.dp.toPx()),
                                            size = Size(frontW * 0.36f, lineH),
                                            cornerRadius = lineCorner
                                        )
                                        drawRoundRect(
                                            color = preset.previewText.copy(alpha = 0.36f),
                                            topLeft = Offset(padX, frontTop + 14.dp.toPx()),
                                            size = Size(frontW * 0.70f, lineH),
                                            cornerRadius = lineCorner
                                        )
                                        drawRoundRect(
                                            color = preset.previewText.copy(alpha = 0.24f),
                                            topLeft = Offset(padX, frontTop + 20.dp.toPx()),
                                            size = Size(frontW * 0.54f, lineH),
                                            cornerRadius = lineCorner
                                        )
                                        drawRoundRect(
                                            color = preset.previewText.copy(alpha = 0.20f),
                                            topLeft = Offset(padX, frontTop + 26.dp.toPx()),
                                            size = Size(frontW * 0.62f, lineH),
                                            cornerRadius = lineCorner
                                        )
                                    }
                                }
                        )

                        // 右上角微缩琉璃角标胶囊
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .clip(capsuleShape)
                                .background(
                                    preset.previewSurface.copy(alpha = 0.84f)
                                )
                                .border(
                                    0.6.dp,
                                    Color.White.copy(alpha = if (preset.previewBg.luminance() < 0.4f) 0.26f else 0.76f),
                                    capsuleShape
                                )
                                .padding(horizontal = 6.dp, vertical = 2.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(preset.previewAccent)
                            )
                            if (isMatched) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = "已应用",
                                    tint = preset.previewAccent,
                                    modifier = Modifier.size(10.dp)
                                )
                            } else {
                                Text(
                                    text = "Aa",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 8.5.sp,
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = preset.previewText
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.padding(horizontal = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = if (isMatched) readableAccentOnGlass(palette.accent, palette.isDark, palette.textPrimary) else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = preset.subtitle,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

// ==================== 2. 六大类双轨强调色选择器 ====================

/**
 * 6 大美学分类 × 22 枚双轨强调色选择器：
 * - 顶部紧凑分类胶囊条（「全部」+ 6 大 [AccentCategory]），显示当前生效色名与色系标签；
 * - 每个色点按 [isDarkTheme] 实时绘制 `preset.colorFor(isDarkTheme)` 所见即所得；
 * - 「跟随主题」使用双色斜切 + 星标微光图标，「随书流光」使用棱镜渐变光环图标；
 * - 选中态外环微亮光圈 + 中心自动高对比勾选。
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
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val haptic = LocalHapticFeedback.current
    val activePreset = remember(selectedAccentPresetId) {
        AccentPresets.findById(selectedAccentPresetId) ?: AccentPresets.all.first()
    }

    var selectedCategory by rememberSaveable { mutableStateOf<AccentCategory?>(null) }

    val categoryOptions = remember {
        listOf<Pair<AccentCategory?, String>>(null to "全部") +
            AccentCategory.entries.map { it to it.label }
    }
    val displayedPresets = remember(selectedCategory) {
        if (selectedCategory == null) AccentPresets.all
        else AccentPresets.byCategory(selectedCategory!!)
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
        // 顶栏：强调色 + 当前生效色名与色系
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "强调色",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(effectiveSwatchColor)
                        .border(0.6.dp, palette.divider, CircleShape)
                )
                Text(
                    text = effectiveStatusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 紧凑分类胶囊条
        GlassSlidingPillRow(
            options = categoryOptions,
            selected = selectedCategory,
            onSelect = { cat -> if (canInteract()) selectedCategory = cat },
            itemHorizontalPadding = 10.dp,
            itemVerticalPadding = 5.dp,
            itemSpacing = 5.dp,
            modifier = Modifier.fillMaxWidth()
        )

        // 双轨色点矩阵
        val safeCols = columns.coerceIn(4, 8)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
    }
}

@Composable
private fun AccentSwatchItem(
    preset: AccentPreset,
    selected: Boolean,
    themeBaseAccent: Color,
    isDarkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val isThemeDefault = preset.id == AccentPresets.THEME_DEFAULT_ID
    val isCoverDynamic = preset.id == AccentPresets.COVER_DYNAMIC_ID
    val dotColor = when {
        isThemeDefault -> themeBaseAccent
        else -> preset.colorFor(isDarkTheme)
    }
    val ringColor = if (isCoverDynamic) palette.accent else dotColor

    Column(
        modifier = modifier
            .clip(luminaShape(10.dp))
            .luminaPressable(pressedScale = 0.92f, onClick = onClick)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier.size(36.dp),
            contentAlignment = Alignment.Center
        ) {
            // 选中态外环微亮光圈
            if (selected) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val outerR = size.minDimension / 2f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                ringColor.copy(alpha = if (palette.isDark) 0.42f else 0.28f),
                                ringColor.copy(alpha = 0.08f),
                                Color.Transparent
                            ),
                            center = center,
                            radius = outerR
                        ),
                        radius = outerR
                    )
                    drawCircle(
                        color = ringColor.copy(alpha = 0.92f),
                        radius = outerR - 1.5.dp.toPx(),
                        style = Stroke(width = 1.8.dp.toPx())
                    )
                }
            }

            // 30dp 主色圆
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (selected) 1.dp else 0.75.dp,
                        color = if (selected) {
                            palette.surface.copy(alpha = 0.92f)
                        } else {
                            palette.divider.copy(alpha = 0.9f)
                        },
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isThemeDefault -> {
                        // 双色斜切 + 微光星标圆环
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val halfBg = palette.background
                            val accentC = themeBaseAccent
                            drawRect(color = accentC)
                            val diagPath = Path().apply {
                                moveTo(size.width, 0f)
                                lineTo(size.width, size.height)
                                lineTo(0f, size.height)
                                close()
                            }
                            drawPath(path = diagPath, color = halfBg)
                            drawLine(
                                color = Color.White.copy(alpha = if (palette.isDark) 0.35f else 0.78f),
                                start = Offset(0f, size.height),
                                end = Offset(size.width, 0f),
                                strokeWidth = 1.dp.toPx()
                            )
                            if (!selected) {
                                // 微光四角星
                                val cx = size.width * 0.5f
                                val cy = size.height * 0.5f
                                val rOuter = size.minDimension * 0.27f
                                val rInner = rOuter * 0.36f
                                val star = Path().apply {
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
                                drawPath(star, color = Color.White.copy(alpha = 0.92f))
                                drawPath(
                                    star,
                                    color = accentC.copy(alpha = 0.65f),
                                    style = Stroke(width = 0.7.dp.toPx())
                                )
                            }
                        }
                    }

                    isCoverDynamic -> {
                        // 棱镜渐变微光环
                        Canvas(modifier = Modifier.fillMaxSize()) {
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
                            drawCircle(
                                brush = Brush.sweepGradient(prismColors),
                                radius = size.minDimension / 2f
                            )
                            // 内芯琉璃光晕环
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.85f),
                                        Color.White.copy(alpha = 0.25f),
                                        Color.Transparent
                                    ),
                                    center = center,
                                    radius = size.minDimension * 0.34f
                                ),
                                radius = size.minDimension * 0.34f
                            )
                        }
                    }

                    else -> {
                        // 真实深浅轨生效色 + 顶部微高光
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(color = dotColor)
                            drawCircle(
                                brush = Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = if (dotColor.luminance() > 0.65f) 0.30f else 0.20f),
                                    0.48f to Color.Transparent
                                )
                            )
                        }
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
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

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

// ==================== 3. 四大类纸张主题微缩卡网格 ====================

/**
 * 4 大类 × 16 套纸张主题分类选择器：
 * - 顶部显示当前生效主题名 + 简介，搭配「全部 + 4 大 [ThemeCategory]」分类胶囊筛选；
 * - 每张书页微缩卡展示纸面底色、左上 `Aa` 排印字样、右下主题原配强调色微点、主题名与墨水屏推荐小标。
 */
@Composable
fun LuminaCategorizedThemeGrid(
    selectedThemeId: String,
    onSelectTheme: (ReaderThemePalette) -> Unit,
    canInteract: () -> Boolean = { true },
    columns: Int = 3,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val haptic = LocalHapticFeedback.current

    var selectedCategory by rememberSaveable { mutableStateOf<ThemeCategory?>(null) }

    val categoryOptions = remember {
        listOf<Pair<ThemeCategory?, String>>(null to "全部") +
            ThemeCategory.entries.map { it to it.label }
    }
    val displayedThemes = remember(selectedCategory) {
        if (selectedCategory == null) ReaderThemes.Presets
        else ReaderThemes.byCategory(selectedCategory!!)
    }

    val activeThemeMeta = remember(selectedThemeId) {
        if (selectedThemeId == ReaderThemes.CUSTOM_THEME_ID) {
            "自定义" to "专属调色纸面"
        } else {
            val found = ReaderThemes.byId(selectedThemeId)
            found.name to found.description
        }
    }

    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(14.dp)
    val cardShape = remember(cardCorner) { luminaShape(cardCorner) }
    val capsuleShape = remember { luminaCapsuleShape() }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 顶栏：纸张主题 + 当前主题简述
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "纸张主题",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary
            )
            Text(
                text = "${activeThemeMeta.first} · ${activeThemeMeta.second}",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp)
            )
        }

        // 4 大类分类胶囊筛选
        GlassSlidingPillRow(
            options = categoryOptions,
            selected = selectedCategory,
            onSelect = { cat -> if (canInteract()) selectedCategory = cat },
            itemHorizontalPadding = 11.dp,
            itemVerticalPadding = 5.dp,
            itemSpacing = 5.dp,
            modifier = Modifier.fillMaxWidth()
        )

        // 精致书页微缩卡网格
        val safeCols = columns.coerceIn(2, 4)
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            displayedThemes.chunked(safeCols).forEach { rowThemes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    rowThemes.forEach { theme ->
                        val isSelected = selectedThemeId == theme.id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(74.dp)
                                .clip(cardShape)
                                .background(theme.background)
                                .border(
                                    width = if (isSelected) 2.dp else 0.75.dp,
                                    color = if (isSelected) theme.accent else palette.divider.copy(alpha = 0.85f),
                                    shape = cardShape
                                )
                                .luminaPressable(pressedScale = 0.96f) {
                                    if (!canInteract()) return@luminaPressable
                                    if (config.hapticsEnabled) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    onSelectTheme(theme)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                // 顶行：左上 Aa 排印 + 右上选中勾选 / 墨水屏微标
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Aa",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp
                                        ),
                                        color = theme.textPrimary
                                    )
                                    when {
                                        isSelected -> {
                                            Box(
                                                modifier = Modifier
                                                    .size(17.dp)
                                                    .clip(CircleShape)
                                                    .background(theme.accent),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Check,
                                                    contentDescription = "已选",
                                                    tint = ReaderThemes.contrastTextOn(theme.accent),
                                                    modifier = Modifier.size(11.dp)
                                                )
                                            }
                                        }

                                        theme.isEInkRecommended -> {
                                            Box(
                                                modifier = Modifier
                                                    .clip(capsuleShape)
                                                    .background(theme.textPrimary.copy(alpha = 0.08f))
                                                    .border(
                                                        0.5.dp,
                                                        theme.textSecondary.copy(alpha = 0.35f),
                                                        capsuleShape
                                                    )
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

                                // 中部微弱书页排印细线装饰
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.76f)
                                            .height(1.8.dp)
                                            .clip(capsuleShape)
                                            .background(theme.textPrimary.copy(alpha = 0.16f))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.52f)
                                            .height(1.8.dp)
                                            .clip(capsuleShape)
                                            .background(theme.textPrimary.copy(alpha = 0.11f))
                                    )
                                }

                                // 底行：左下主题名 + 右下原配强调色微点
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
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(theme.accent)
                                            .border(0.5.dp, theme.textPrimary.copy(alpha = 0.2f), CircleShape)
                                    )
                                }
                            }
                        }
                    }
                    repeat((safeCols - rowThemes.size).coerceAtLeast(0)) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

// ==================== 4. 完整 HSL 调色器（H + S + L + WCAG 对比度 + HEX） ====================

private enum class HslPickerMode {
    ACCENT_ONLY,
    FULL_THEME
}

/**
 * 完整 H（色相彩虹条）+ S（饱和度渐变条）+ L（明度条）三轨调色器：
 * - 支持「仅自定义强调色（保留当前预设纸张，绝不强行跳 `CUSTOM_THEME_ID`）」与「完整自定义纸面」双模式；
 * - 实时计算 WCAG 对比度并显示 `AAA / AA / 偏低` 语义徽章；
 * - 内置共享 [LuminaTextField] HEX 输入与快捷色点。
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

    // 独立保存 H/S/L 状态，避免在 L=0/1 或 S=0 极端边界时色相归零跳变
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

    // 实时对比度计算（AccentOnly：强调色 vs 当前背景；FullTheme：当前编辑目标 vs 背景）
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

    // HSL 三轨动态渐变色表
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

    LuminaSubCard(
        contentPadding = PaddingValues(12.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 清晰双模式分段切换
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
                    .background(previewBg)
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
                // WCAG 实时对比度徽章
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

            // 完整模式下选择背景 / 正文 / 强调 3 槽位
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
                                .background(
                                    if (selected) currentPalette.surface else Color.Transparent
                                )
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

            // H（色相彩虹条）+ S（饱和度渐变条）+ L（明度条）三轨滑块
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

            // 共享 LuminaTextField HEX 输入 + 应用/重置
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LuminaTextField(
                    value = activeHex,
                    onValueChange = { raw ->
                        val filtered = raw.take(9)
                        setSlotHex(filtered)
                    },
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
