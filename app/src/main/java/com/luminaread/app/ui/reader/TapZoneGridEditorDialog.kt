package com.luminaread.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.TapZoneAction
import com.luminaread.app.data.prefs.TapZoneScheme
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberSemanticColors
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 3×3 九宫格自定义触控热区编解码与预设模板。
 * 索引顺序：0=左上, 1=中上, 2=右上, 3=左中, 4=正中, 5=右中, 6=左下, 7=中下, 8=右下。
 */
object TapZoneGridCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val PRESET_CLASSIC = listOf(
        TapZoneAction.PREV_PAGE, TapZoneAction.PREV_PAGE, TapZoneAction.NEXT_PAGE,
        TapZoneAction.PREV_PAGE, TapZoneAction.TOGGLE_MENU, TapZoneAction.NEXT_PAGE,
        TapZoneAction.PREV_PAGE, TapZoneAction.NEXT_PAGE, TapZoneAction.NEXT_PAGE
    )

    val PRESET_LEFT_HAND = listOf(
        TapZoneAction.PREV_PAGE, TapZoneAction.TOGGLE_BOOKMARK, TapZoneAction.PREV_PAGE,
        TapZoneAction.NEXT_PAGE, TapZoneAction.TOGGLE_MENU, TapZoneAction.PREV_PAGE,
        TapZoneAction.NEXT_PAGE, TapZoneAction.NEXT_PAGE, TapZoneAction.NEXT_PAGE
    )

    val PRESET_RIGHT_HAND = listOf(
        TapZoneAction.PREV_PAGE, TapZoneAction.TOGGLE_BOOKMARK, TapZoneAction.NEXT_PAGE,
        TapZoneAction.PREV_PAGE, TapZoneAction.TOGGLE_MENU, TapZoneAction.NEXT_PAGE,
        TapZoneAction.NEXT_PAGE, TapZoneAction.NEXT_PAGE, TapZoneAction.NEXT_PAGE
    )

    val PRESET_ALL_NEXT = listOf(
        TapZoneAction.NEXT_PAGE, TapZoneAction.TOGGLE_MENU, TapZoneAction.NEXT_PAGE,
        TapZoneAction.NEXT_PAGE, TapZoneAction.TOGGLE_MENU, TapZoneAction.NEXT_PAGE,
        TapZoneAction.NEXT_PAGE, TapZoneAction.NEXT_PAGE, TapZoneAction.NEXT_PAGE
    )

    fun decode(rawJson: String, fallbackScheme: TapZoneScheme = TapZoneScheme.STANDARD_THREE_COL): List<TapZoneAction> {
        if (rawJson.isNotBlank()) {
            val parsed = runCatching {
                json.decodeFromString<List<String>>(rawJson).mapNotNull { name ->
                    runCatching { TapZoneAction.valueOf(name) }.getOrNull()
                }
            }.getOrNull()
            if (parsed != null && parsed.size == 9) return parsed
        }
        return when (fallbackScheme) {
            TapZoneScheme.LEFT_HAND -> PRESET_LEFT_HAND
            TapZoneScheme.RIGHT_HAND -> PRESET_RIGHT_HAND
            TapZoneScheme.EDGE_ONLY -> listOf(
                TapZoneAction.PREV_PAGE, TapZoneAction.TOGGLE_MENU, TapZoneAction.NEXT_PAGE,
                TapZoneAction.PREV_PAGE, TapZoneAction.TOGGLE_MENU, TapZoneAction.NEXT_PAGE,
                TapZoneAction.PREV_PAGE, TapZoneAction.TOGGLE_MENU, TapZoneAction.NEXT_PAGE
            )
            TapZoneScheme.ALL_NEXT -> PRESET_ALL_NEXT
            TapZoneScheme.STANDARD_THREE_COL -> PRESET_CLASSIC
        }
    }

    fun encode(grid: List<TapZoneAction>): String =
        json.encodeToString(grid.take(9).map { it.name })

    fun resolveAction(relX: Float, relY: Float, config: ReaderConfig): TapZoneAction {
        if (config.useCustomTapGrid && config.customTapGridJson.isNotBlank()) {
            val grid = decode(config.customTapGridJson, config.tapZoneScheme)
            val col = when {
                relX < 1f / 3f -> 0
                relX < 2f / 3f -> 1
                else -> 2
            }
            val row = when {
                relY < 1f / 3f -> 0
                relY < 2f / 3f -> 1
                else -> 2
            }
            return grid[(row * 3 + col).coerceIn(0, 8)]
        }
        return when (config.tapZoneScheme) {
            TapZoneScheme.STANDARD_THREE_COL -> when {
                relX < 0.30f -> TapZoneAction.PREV_PAGE
                relX > 0.70f -> TapZoneAction.NEXT_PAGE
                else -> TapZoneAction.TOGGLE_MENU
            }
            TapZoneScheme.LEFT_HAND -> when {
                relX < 0.42f -> TapZoneAction.NEXT_PAGE
                relX > 0.72f -> TapZoneAction.PREV_PAGE
                else -> TapZoneAction.TOGGLE_MENU
            }
            TapZoneScheme.RIGHT_HAND -> when {
                relX < 0.28f -> TapZoneAction.PREV_PAGE
                relX > 0.58f -> TapZoneAction.NEXT_PAGE
                else -> TapZoneAction.TOGGLE_MENU
            }
            TapZoneScheme.EDGE_ONLY -> when {
                relX < 0.18f -> TapZoneAction.PREV_PAGE
                relX > 0.82f -> TapZoneAction.NEXT_PAGE
                else -> TapZoneAction.TOGGLE_MENU
            }
            TapZoneScheme.ALL_NEXT -> when {
                relX in 0.36f..0.64f && relY in 0.34f..0.66f -> TapZoneAction.TOGGLE_MENU
                else -> TapZoneAction.NEXT_PAGE
            }
        }
    }
}

@Composable
fun TapZoneGridEditorDialog(
    config: ReaderConfig,
    onDismiss: () -> Unit,
    onApply: (useCustom: Boolean, gridJson: String) -> Unit
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val cellShape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 2.dp).coerceAtLeast(6.dp))
    }
    var grid by remember(config.customTapGridJson, config.tapZoneScheme) {
        mutableStateOf(TapZoneGridCodec.decode(config.customTapGridJson, config.tapZoneScheme))
    }
    var activeCellIndex by remember { mutableStateOf<Int?>(null) }

    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义 9 宫格触控热区") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "点击任意方格自定义动作，也可一键套用单手模板。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "经典" to TapZoneGridCodec.PRESET_CLASSIC,
                        "左手单手" to TapZoneGridCodec.PRESET_LEFT_HAND,
                        "右手单手" to TapZoneGridCodec.PRESET_RIGHT_HAND,
                        "全屏下页" to TapZoneGridCodec.PRESET_ALL_NEXT
                    ).forEach { (label, preset) ->
                        val isSel = grid == preset
                        GlassPill(
                            selected = isSel,
                            modifier = Modifier.luminaPressable { grid = preset }
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSel) LocalContentColor.current else palette.textPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    for (r in 0..2) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            for (c in 0..2) {
                                val idx = r * 3 + c
                                val act = grid[idx]
                                val cellColor = when (act) {
                                    TapZoneAction.NEXT_PAGE -> palette.accent.copy(alpha = 0.18f)
                                    TapZoneAction.PREV_PAGE -> semanticColors.success.copy(alpha = 0.16f)
                                    TapZoneAction.TOGGLE_MENU -> semanticColors.warning.copy(alpha = 0.16f)
                                    TapZoneAction.NONE -> palette.surfaceVariant.copy(alpha = 0.35f)
                                    else -> semanticColors.info.copy(alpha = 0.16f)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1.15f)
                                        .clip(cellShape)
                                        .background(cellColor)
                                        .border(
                                            width = if (activeCellIndex == idx) 1.5.dp else 0.75.dp,
                                            color = if (activeCellIndex == idx) palette.accent else palette.divider,
                                            shape = cellShape
                                        )
                                        .luminaPressable(pressedScale = 0.95f) { activeCellIndex = idx },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = act.label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        color = palette.textPrimary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                activeCellIndex?.let { selIdx ->
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "选择第 ${selIdx + 1} 格动作：",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TapZoneAction.entries.forEach { action ->
                            val isSel = grid[selIdx] == action
                            GlassPill(
                                selected = isSel,
                                modifier = Modifier.luminaPressable {
                                    grid = grid.toMutableList().also { it[selIdx] = action }
                                }
                            ) {
                                Text(
                                    text = action.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSel) LocalContentColor.current else palette.textPrimary,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
                val hasMenuCell = grid.any { it == TapZoneAction.TOGGLE_MENU }
                if (!hasMenuCell) {
                    Text(
                        text = "请至少保留 1 格「呼出菜单」，否则阅读时将无法打开设置面板",
                        style = MaterialTheme.typography.labelSmall,
                        color = com.luminaread.app.ui.theme.rememberSemanticColors(palette).danger
                    )
                }
            }
        },
        confirmButton = {
            val hasMenuCell = grid.any { it == TapZoneAction.TOGGLE_MENU }
            com.luminaread.app.ui.components.LuminaPrimaryButton(
                enabled = hasMenuCell,
                onClick = {
                    if (hasMenuCell) {
                        onApply(true, TapZoneGridCodec.encode(grid))
                        onDismiss()
                    }
                }
            ) { Text("保存并启用") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (config.useCustomTapGrid) {
                    TextButton(onClick = {
                        onApply(false, config.customTapGridJson)
                        onDismiss()
                    }) { Text("改回预设") }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}
