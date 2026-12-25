package com.luminaread.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminaread.app.core.ai.AiToolTraceCodec
import com.luminaread.app.core.ai.AiToolTraceItem
import com.luminaread.app.core.ai.BookMemoryKind
import com.luminaread.app.data.db.AiChatMessageEntity
import com.luminaread.app.data.db.BookAiMemoryEntity
import com.luminaread.app.ui.components.LuminaTextField
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import com.luminaread.app.viewmodel.ReaderUiState
import java.io.File

@Composable
internal fun TopicDividerRow() {
    val palette = LocalReaderPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = palette.divider.copy(alpha = 0.6f))
        Text("新话题", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        HorizontalDivider(modifier = Modifier.weight(1f), color = palette.divider.copy(alpha = 0.6f))
    }
}

@Composable
internal fun UserMessageBubble(msg: AiChatMessageEntity) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val bubbleCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(16.dp)
    val tailCorner = (bubbleCorner * 0.38f).coerceAtLeast(4.dp)
    val bubbleShape = remember(bubbleCorner, tailCorner) {
        luminaShape(topStart = bubbleCorner, topEnd = tailCorner, bottomEnd = bubbleCorner, bottomStart = bubbleCorner)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .clip(bubbleShape)
                .background(palette.accent.copy(alpha = if (palette.isDark) 0.24f else 0.14f))
                .border(0.6.dp, palette.accent.copy(alpha = 0.3f), bubbleShape)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (msg.quoteText.isNotBlank()) {
                Text(
                    text = "「${msg.quoteText.replace('\n', ' ').trim()}」",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = msg.content,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                color = palette.textPrimary
            )
        }
    }
}

@Composable
internal fun AssistantMessageBubble(
    msg: AiChatMessageEntity,
    companionName: String,
    avatarFile: File?,
    onCopy: () -> Unit,
    onSaveAsNote: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val bubbleCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(16.dp)
    val tailCorner = (bubbleCorner * 0.38f).coerceAtLeast(4.dp)
    val bubbleShape = remember(bubbleCorner, tailCorner) {
        luminaShape(topStart = tailCorner, topEnd = bubbleCorner, bottomEnd = bubbleCorner, bottomStart = bubbleCorner)
    }
    var showReasoning by remember(msg.id) { mutableStateOf(false) }
    var showTraces by remember(msg.id) { mutableStateOf(false) }
    val traces = remember(msg.id, msg.toolTraceJson) { AiToolTraceCodec.decode(msg.toolTraceJson) }
    val formattedText = remember(msg.id, msg.content, palette.textPrimary) {
        formatLightMarkdown(msg.content, palette.textPrimary)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth(0.95f)
            .clip(bubbleShape)
            .background(palette.background.copy(alpha = if (palette.isDark) 0.56f else 0.72f))
            .border(0.6.dp, palette.divider, bubbleShape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompanionAvatar(avatarFile = avatarFile, size = 18.dp)
            Text(
                text = companionName,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = palette.textSecondary,
                maxLines = 1
            )
        }

        if (traces.isNotEmpty()) {
            ToolTraceBlock(
                traces = traces,
                phaseText = "",
                expanded = showTraces,
                isStreaming = false,
                onToggle = { showTraces = !showTraces }
            )
        }

        if (msg.reasoning.isNotBlank()) {
            ReasoningBlock(
                reasoning = msg.reasoning,
                expanded = showReasoning,
                isStreaming = false,
                onToggle = { showReasoning = !showReasoning }
            )
        }

        SelectionContainer {
            Text(
                text = formattedText,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                color = palette.textPrimary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallBubbleAction(Icons.Outlined.ContentCopy, "复制", onCopy)
            Spacer(modifier = Modifier.width(4.dp))
            SmallBubbleAction(Icons.Outlined.BookmarkAdd, "存笔记", onSaveAsNote)
            Spacer(modifier = Modifier.width(4.dp))
            SmallBubbleAction(Icons.Outlined.DeleteOutline, "删", onDelete)
        }
    }
}

@Composable
internal fun StreamingAssistantBubble(
    content: String,
    reasoning: String,
    phaseText: String,
    toolTraces: List<AiToolTraceItem>,
    companionName: String,
    avatarFile: File?
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val bubbleCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(16.dp)
    val tailCorner = (bubbleCorner * 0.38f).coerceAtLeast(4.dp)
    val bubbleShape = remember(bubbleCorner, tailCorner) {
        luminaShape(topStart = tailCorner, topEnd = bubbleCorner, bottomEnd = bubbleCorner, bottomStart = bubbleCorner)
    }
    var showReasoning by remember { mutableStateOf(content.isBlank()) }
    var showTraces by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxWidth(0.95f)
            .clip(bubbleShape)
            .background(palette.background.copy(alpha = if (palette.isDark) 0.56f else 0.72f))
            .border(0.6.dp, palette.accent.copy(alpha = 0.35f), bubbleShape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompanionAvatar(avatarFile = avatarFile, size = 18.dp)
            Text(
                text = if (phaseText.isNotBlank()) "$companionName · $phaseText" else "$companionName · 思考回复中",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = palette.accent.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (toolTraces.isNotEmpty() || phaseText.isNotBlank()) {
            ToolTraceBlock(
                traces = toolTraces,
                phaseText = phaseText,
                expanded = showTraces || content.isBlank(),
                isStreaming = content.isBlank(),
                onToggle = { showTraces = !showTraces }
            )
        }
        if (reasoning.isNotBlank()) {
            ReasoningBlock(
                reasoning = reasoning,
                expanded = showReasoning || content.isBlank(),
                isStreaming = content.isBlank(),
                onToggle = { showReasoning = !showReasoning }
            )
        }
        if (content.isNotBlank() || (toolTraces.isEmpty() && phaseText.isBlank())) {
            Text(
                text = if (content.isNotBlank()) "${content}▌" else "思考中...",
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                color = if (content.isNotBlank()) palette.textPrimary else palette.textSecondary
            )
        }
    }
}

@Composable
internal fun ToolTraceBlock(
    traces: List<AiToolTraceItem>,
    phaseText: String,
    expanded: Boolean,
    isStreaming: Boolean,
    onToggle: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val semanticColors = rememberSemanticColors(palette)
    val traceShape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 4.dp).coerceIn(6.dp, 12.dp))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(traceShape)
            .background(palette.accent.copy(alpha = 0.08f))
            .border(0.5.dp, palette.accent.copy(alpha = 0.22f), traceShape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (isStreaming && phaseText.isNotBlank()) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.6.dp,
                    color = palette.accent
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = when {
                    isStreaming && phaseText.isNotBlank() -> phaseText
                    traces.isNotEmpty() -> "已自主检索 ${traces.size} 步"
                    else -> "全书检索过程"
                },
                style = MaterialTheme.typography.labelSmall,
                color = palette.accent,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp)
            )
        }
        LuminaAnimatedExpand(visible = expanded && traces.isNotEmpty()) {
            Column(
                modifier = Modifier.padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                traces.forEachIndexed { idx, step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${idx + 1}.",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (step.isError) semanticColors.danger else palette.accent
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = step.summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (step.isError) semanticColors.danger else palette.textPrimary
                            )
                            if (step.detail.isNotBlank() || step.durationMs > 0L) {
                                Text(
                                    text = buildString {
                                        if (step.detail.isNotBlank()) append(step.detail)
                                        if (step.durationMs > 0L) {
                                            if (isNotEmpty()) append(" · ")
                                            append("${step.durationMs}ms")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BookAiMemoryDialog(
    state: ReaderUiState,
    onDismiss: () -> Unit,
    onSummarizeReadChapters: () -> Unit,
    onStopSummarizing: () -> Unit,
    onSaveManualMemory: (Long?, String, String, String, Int, Int) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onClearMemories: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val semanticColors = rememberSemanticColors(palette)
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val kindShape = remember(cardCorner) { luminaShape((cardCorner - 6.dp).coerceIn(6.dp, 10.dp)) }
    val itemCardShape = remember(cardCorner) { luminaShape(cardCorner.coerceAtMost(12.dp)) }
    val tagShape = remember(cardCorner) { luminaShape((cardCorner * 0.42f).coerceIn(4.dp, 7.dp)) }
    val kindGlaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }
    val onAccent = remember(palette.accent) { ReaderThemes.contrastTextOn(palette.accent) }
    val onDanger = remember(semanticColors.danger) { ReaderThemes.contrastTextOn(semanticColors.danger) }
    val memories = state.aiBookMemories
    val currentCh1 = state.currentChapterIndex + 1
    val isOnline = state.bookEntity?.originType == com.luminaread.app.core.model.BookOriginType.ONLINE.name
    val cachedCount = if (isOnline) state.cachedChapterIndices.size else (state.parsedBook?.spine?.size ?: state.bookEntity?.chapterCount ?: currentCh1)
    val coveredMax = memories.filter { it.kind == BookMemoryKind.SUMMARY }.maxOfOrNull { it.toChapter + 1 } ?: 0

    var editingMemory by remember { mutableStateOf<BookAiMemoryEntity?>(null) }
    var creatingNew by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var expandedId by remember { mutableStateOf<Long?>(memories.firstOrNull { it.kind == BookMemoryKind.ARCHIVE }?.id) }

    if (editingMemory != null || creatingNew) {
        val target = editingMemory
        var title by remember(target?.id) { mutableStateOf(target?.title.orEmpty()) }
        var content by remember(target?.id) { mutableStateOf(target?.content.orEmpty()) }
        var kind by remember(target?.id) { mutableStateOf(target?.kind ?: BookMemoryKind.NOTE) }
        LuminaAlertDialog(
            onDismissRequest = {
                editingMemory = null
                creatingNew = false
            },
            title = { Text(if (target == null) "新增本书档案条目" else "编辑「${target.title}」") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(BookMemoryKind.ARCHIVE, BookMemoryKind.SUMMARY, BookMemoryKind.NOTE).forEach { k ->
                            val sel = kind == k
                            Box(
                                modifier = Modifier
                                    .then(
                                        if (sel && kindGlaze.shadowElevation > 0.dp) {
                                            Modifier.shadow(
                                                elevation = kindGlaze.shadowElevation,
                                                shape = kindShape,
                                                clip = false,
                                                ambientColor = kindGlaze.ambientShadowColor,
                                                spotColor = kindGlaze.spotShadowColor
                                            )
                                        } else Modifier
                                    )
                                    .clip(kindShape)
                                    .then(
                                        if (sel) {
                                            Modifier
                                                .background(kindGlaze.fillBrush)
                                                .background(kindGlaze.specularBrush)
                                                .border(0.85.dp, kindGlaze.borderBrush, kindShape)
                                        } else {
                                            Modifier
                                                .background(palette.background.copy(alpha = 0.5f))
                                                .border(0.7.dp, palette.divider, kindShape)
                                        }
                                    )
                                    .luminaPressable(pressedScale = 0.94f) { kind = k }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = BookMemoryKind.label(k),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (sel) kindGlaze.contentColor else palette.textSecondary
                                )
                            }
                        }
                    }
                    LuminaTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = "标题",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LuminaTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = "档案内容（人物/设定/剧情梗概）",
                        singleLine = false,
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveManualMemory(
                            target?.id,
                            kind,
                            title.ifBlank { BookMemoryKind.label(kind) },
                            content,
                            target?.fromChapter ?: 0,
                            target?.toChapter ?: state.currentChapterIndex
                        )
                        editingMemory = null
                        creatingNew = false
                    },
                    enabled = content.isNotBlank()
                ) { Text("保存", color = palette.accent) }
            },
            dismissButton = {
                TextButton(onClick = { editingMemory = null; creatingNew = false }) {
                    Text("取消", color = palette.textSecondary)
                }
            }
        )
    }

    if (showClearConfirm) {
        LuminaAlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空本书 AI 档案与梗概？") },
            text = { Text("仅清空本地持久化的剧情总结与人物档案，不影响正文与你的划线笔记。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearMemories()
                    }
                ) { Text("清空", color = semanticColors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消", color = palette.textSecondary) }
            }
        )
    }

    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                Text(
                    text = "本书档案与前文总结",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f)
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Status summary strip
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(itemCardShape)
                        .background(palette.accent.copy(alpha = 0.09f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "当前进度：第 $currentCh1 章 · 本地可读 $cachedCount 章 · 记忆 ${memories.size} 条",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (coveredMax > 0) {
                            "分段梗概已覆盖至第 $coveredMax 章（每次对话自动携带精简总档案，省 Token 又有全局观）"
                        } else {
                            "点击下方按钮手动总结已读前文（每批最多 15 章，绝不后台偷跑额度）"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }

                // Action row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.aiIsSummarizing) {
                        Button(
                            onClick = onStopSummarizing,
                            shape = itemCardShape,
                            colors = ButtonDefaults.buttonColors(containerColor = semanticColors.danger),
                            modifier = Modifier.weight(1f)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.8.dp,
                                color = onDanger
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = state.aiSummaryProgressText.ifBlank { "总结中…点此停止" },
                                color = onDanger,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    } else {
                        Button(
                            onClick = onSummarizeReadChapters,
                            shape = itemCardShape,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, null, tint = onAccent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (coveredMax > 0) "继续总结前文 (≤15章)" else "一键总结前文 (≤15章)",
                                style = MaterialTheme.typography.labelMedium,
                                color = onAccent,
                                maxLines = 1
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { creatingNew = true },
                        shape = itemCardShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Outlined.Add, null, modifier = Modifier.size(15.dp))
                    }
                }

                // Memory items list
                if (memories.isEmpty()) {
                    Text(
                        text = "暂无档案。你可以点上方「一键总结前文」建立全书人物/设定/伏笔档案，或在「全书检索」聊天时让 AI 边查边记。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(
                            items = memories,
                            key = { _, m -> m.id },
                            contentType = { _, m -> m.kind }
                        ) { _, mem ->
                            val isExp = expandedId == mem.id
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(itemCardShape)
                                    .background(palette.background.copy(alpha = 0.65f))
                                    .border(
                                        0.6.dp,
                                        if (mem.kind == BookMemoryKind.ARCHIVE) palette.accent.copy(alpha = 0.45f)
                                        else palette.divider,
                                        itemCardShape
                                    )
                                    .clickable { expandedId = if (isExp) null else mem.id }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(tagShape)
                                            .background(palette.accent.copy(alpha = 0.14f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = BookMemoryKind.label(mem.kind),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = palette.accent,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Text(
                                        text = mem.title,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "第${mem.fromChapter + 1}–${mem.toChapter + 1}章",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = palette.textSecondary
                                    )
                                }
                                Text(
                                    text = mem.content,
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                    color = palette.textSecondary,
                                    maxLines = if (isExp) Int.MAX_VALUE else 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isExp) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        SmallBubbleAction(Icons.Outlined.Edit, "编辑") { editingMemory = mem }
                                        Spacer(modifier = Modifier.width(6.dp))
                                        SmallBubbleAction(Icons.Outlined.DeleteOutline, "删除") { onDeleteMemory(mem.id) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成", color = palette.accent) }
        },
        dismissButton = {
            if (memories.isNotEmpty()) {
                TextButton(onClick = { showClearConfirm = true }) {
                    Text("清空档案", color = semanticColors.danger)
                }
            }
        }
    )
}

@Composable
private fun ReasoningBlock(
    reasoning: String,
    expanded: Boolean,
    isStreaming: Boolean,
    onToggle: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val blockShape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 4.dp).coerceIn(6.dp, 12.dp))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(blockShape)
            .background(palette.accent.copy(alpha = 0.08f))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isStreaming) "深度思考中..." else "深度思考过程",
                style = MaterialTheme.typography.labelSmall,
                color = palette.accent,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp)
            )
        }
        LuminaAnimatedExpand(visible = expanded) {
            Text(
                text = reasoning,
                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 17.sp),
                color = palette.textSecondary,
                modifier = Modifier.padding(top = 5.dp)
            )
        }
    }
}

@Composable
private fun SmallBubbleAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val actionShape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) * 0.45f).coerceIn(4.dp, 8.dp))
    }
    Row(
        modifier = Modifier
            .clip(actionShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(icon, null, tint = palette.textSecondary, modifier = Modifier.size(13.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
    }
}

/**
 * Lightweight zero-WebView inline markdown formatter (**bold** and leading bullet markers).
 */
internal fun formatLightMarkdown(raw: String, baseColor: Color): AnnotatedString = buildAnnotatedString {
    val lines = raw.lines()
    lines.forEachIndexed { lineIdx, line ->
        val normalized = when {
            line.startsWith("### ") -> "▪ " + line.removePrefix("### ")
            line.startsWith("## ") -> "▪ " + line.removePrefix("## ")
            line.startsWith("# ") -> "▪ " + line.removePrefix("# ")
            line.startsWith("- ") -> "• " + line.removePrefix("- ")
            line.startsWith("* ") -> "• " + line.removePrefix("* ")
            else -> line
        }
        val isHeading = line.startsWith("#")
        var cursor = 0
        while (cursor < normalized.length) {
            val openIdx = normalized.indexOf("**", cursor)
            if (openIdx < 0) {
                val tail = normalized.substring(cursor)
                val start = length
                append(tail)
                if (isHeading) {
                    addStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = baseColor), start, length)
                }
                break
            }
            if (openIdx > cursor) {
                val plain = normalized.substring(cursor, openIdx)
                val start = length
                append(plain)
                if (isHeading) {
                    addStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = baseColor), start, length)
                }
            }
            val closeIdx = normalized.indexOf("**", openIdx + 2)
            if (closeIdx < 0) {
                append(normalized.substring(openIdx))
                break
            }
            val boldText = normalized.substring(openIdx + 2, closeIdx)
            val start = length
            append(boldText)
            addStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = baseColor), start, length)
            cursor = closeIdx + 2
        }
        if (lineIdx < lines.lastIndex) append('\n')
    }
}
