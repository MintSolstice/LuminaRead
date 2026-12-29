package com.luminaread.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.core.reader.TextPurifierAndFormatter
import com.luminaread.app.data.db.ReplaceRuleEntity
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.LuminaSwitch
import com.luminaread.app.ui.components.LuminaTextField
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaDialogCard
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberSemanticColors
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 完整的内容净化规则管理中心弹窗：
 * - 内置 24 条高准确率通用规则（网址/水印/分页/求票/防盗/排版），支持搜索、分组开关、增删改；
 * - 完整兼容 Legado 3.0 净化规则 JSON 导入/导出；
 * - 支持规则实时测试沙箱，所见即所得。
 */
@Composable
fun ReplaceRulesManagerDialog(
    currentBookId: String? = null,
    currentBookTitle: String? = null,
    onDismiss: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val semanticColors = rememberSemanticColors(palette)
    val scope = rememberCoroutineScope()
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val tagShape = remember(cardCorner) { luminaShape((cardCorner * 0.45f).coerceIn(4.dp, 7.dp)) }
    val repo = remember(context) { AppServices.get(context).replaceRuleRepository }
    val allRules by repo.observeAll().collectAsStateWithLifecycle(initialValue = emptyList())

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { repo.ensureBuiltInRulesSeeded() }
    }

    var searchQuery by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf<String?>(null) }
    var editingRule by remember { mutableStateOf<ReplaceRuleEntity?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var showImportJsonDialog by remember { mutableStateOf(false) }

    val jsonFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }.getOrNull()
                }
                if (text.isNullOrBlank()) {
                    onShowMessage("读取文件失败")
                    return@launch
                }
                TextPurifierAndFormatter.parseLegadoReplaceRulesJson(text).fold(
                    onSuccess = { parsed ->
                        withContext(Dispatchers.IO) { repo.upsertAll(parsed) }
                        onShowMessage("已导入 ${parsed.size} 条净化规则")
                    },
                    onFailure = { onShowMessage("解析失败：${it.message}") }
                )
            }
        }
    }

    val groups = remember(allRules) {
        allRules.map { it.groupName }.filter { it.isNotBlank() }.distinct()
    }
    val filtered = remember(allRules, searchQuery, selectedGroup) {
        val q = searchQuery.trim().lowercase()
        allRules.filter { rule ->
            val matchGroup = selectedGroup == null || rule.groupName == selectedGroup
            val matchQuery = q.isEmpty() ||
                rule.name.lowercase().contains(q) ||
                rule.pattern.lowercase().contains(q) ||
                rule.groupName.lowercase().contains(q) ||
                rule.scope.lowercase().contains(q)
            matchGroup && matchQuery
        }
    }
    val enabledCount = remember(allRules) { allRules.count { it.isEnabled } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LuminaDialogCard(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "内容净化规则库",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "已启用 $enabledCount / ${allRules.size} 条 · 兼容 Legado 净化规则 JSON",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, "关闭", tint = palette.textSecondary)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 顶栏工具动作：新建 / 粘贴JSON / 文件导入 / 导出 / 恢复内置
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LuminaPrimaryButton(
                    onClick = {
                        isCreatingNew = true
                        editingRule = ReplaceRuleEntity(
                            name = "",
                            groupName = "自定义",
                            pattern = "",
                            replacement = "",
                            isRegex = true,
                            scope = currentBookTitle.orEmpty(),
                            scopeContent = true,
                            isEnabled = true,
                            isBuiltIn = false,
                            orderIndex = (allRules.maxOfOrNull { it.orderIndex } ?: 100) + 1
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新建规则", style = MaterialTheme.typography.labelMedium)
                }
                LuminaSecondaryButton(
                    onClick = { showImportJsonDialog = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Icon(Icons.Outlined.Upload, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("粘贴 JSON", style = MaterialTheme.typography.labelMedium)
                }
                LuminaSecondaryButton(
                    onClick = { jsonFileLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Icon(Icons.Outlined.FileOpen, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("文件导入", style = MaterialTheme.typography.labelMedium)
                }
                LuminaSecondaryButton(
                    onClick = {
                        val exported = TextPurifierAndFormatter.exportLegadoReplaceRulesJson(allRules)
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("LuminaReplaceRules", exported))
                        onShowMessage("已复制 ${allRules.size} 条规则为 Legado JSON")
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("导出复制", style = MaterialTheme.typography.labelMedium)
                }
                LuminaSecondaryButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            repo.restoreBuiltInDefaults()
                            withContext(Dispatchers.Main) {
                                onShowMessage("已补全全部 24 条内置精选规则")
                            }
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Icon(Icons.Outlined.Restore, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("补全内置", style = MaterialTheme.typography.labelMedium)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            LuminaTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "搜索规则名称、正则或作用域...",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            // 分组筛选胶囊
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GlassPill(
                    selected = selectedGroup == null,
                    modifier = Modifier.luminaPressable { selectedGroup = null }
                ) {
                    Text(
                        text = "全部 (${allRules.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selectedGroup == null) LocalContentColor.current else palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                groups.forEach { g ->
                    val sel = selectedGroup == g
                    GlassPill(
                        selected = sel,
                        modifier = Modifier.luminaPressable { selectedGroup = if (sel) null else g }
                    ) {
                        Text(
                            text = g,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (sel) LocalContentColor.current else palette.textPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            val grp = selectedGroup
            if (grp != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = {
                        scope.launch(Dispatchers.IO) { repo.setGroupEnabled(grp, true) }
                    }) { Text("本组全开", style = MaterialTheme.typography.labelSmall, color = palette.accent) }
                    TextButton(onClick = {
                        scope.launch(Dispatchers.IO) { repo.setGroupEnabled(grp, false) }
                    }) { Text("本组全关", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary) }
                }
            }

            HorizontalDivider(color = palette.divider.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 6.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(filtered, key = { it.id }) { rule ->
                    LuminaSubCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        onClick = {
                            isCreatingNew = false
                            editingRule = rule
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = rule.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(tagShape)
                                            .background(palette.accent.copy(alpha = 0.14f))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = rule.groupName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.accent
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = buildString {
                                        append(if (rule.isRegex) "正则：" else "文本：")
                                        append(rule.pattern)
                                        if (rule.replacement.isNotEmpty()) append(" → ${rule.replacement}")
                                        if (rule.scope.isNotBlank()) append("  [作用域:${rule.scope}]")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    isCreatingNew = false
                                    editingRule = rule
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Outlined.Edit, "编辑", tint = palette.textSecondary, modifier = Modifier.size(17.dp))
                            }
                            IconButton(
                                onClick = {
                                    scope.launch(Dispatchers.IO) { repo.deleteById(rule.id) }
                                    onShowMessage("已删除规则「${rule.name}」")
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, "删除", tint = semanticColors.danger, modifier = Modifier.size(17.dp))
                            }
                            LuminaSwitch(
                                checked = rule.isEnabled,
                                onCheckedChange = { checked ->
                                    scope.launch(Dispatchers.IO) { repo.setEnabled(rule.id, checked) }
                                }
                            )
                        }
                    }
                }
            }
            }
        }
    }

    editingRule?.let { initial ->
        ReplaceRuleEditorDialog(
            initial = initial,
            isNew = isCreatingNew,
            currentBookTitle = currentBookTitle,
            onDismiss = { editingRule = null },
            onSave = { updated ->
                scope.launch(Dispatchers.IO) {
                    repo.upsert(updated)
                }
                editingRule = null
                onShowMessage(if (isCreatingNew) "已添加规则「${updated.name}」" else "已更新规则「${updated.name}」")
            }
        )
    }

    if (showImportJsonDialog) {
        var jsonText by remember { mutableStateOf("") }
        LuminaAlertDialog(
            onDismissRequest = { showImportJsonDialog = false },
            title = { Text("粘贴 Legado 净化规则 JSON") },
            text = {
                LuminaTextField(
                    value = jsonText,
                    onValueChange = { jsonText = it },
                    placeholder = "[{\"name\":\"去广告\",\"pattern\":\"...\",\"isRegex\":true}]",
                    singleLine = false,
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                LuminaPrimaryButton(onClick = {
                    TextPurifierAndFormatter.parseLegadoReplaceRulesJson(jsonText).fold(
                        onSuccess = { parsed ->
                            scope.launch(Dispatchers.IO) { repo.upsertAll(parsed) }
                            showImportJsonDialog = false
                            onShowMessage("成功导入 ${parsed.size} 条净化规则")
                        },
                        onFailure = { onShowMessage("JSON 解析失败：${it.message}") }
                    )
                }) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { showImportJsonDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ReplaceRuleEditorDialog(
    initial: ReplaceRuleEntity,
    isNew: Boolean,
    currentBookTitle: String?,
    onDismiss: () -> Unit,
    onSave: (ReplaceRuleEntity) -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val previewShape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 4.dp).coerceAtLeast(6.dp))
    }
    var name by remember(initial) { mutableStateOf(initial.name) }
    var groupName by remember(initial) { mutableStateOf(initial.groupName) }
    var pattern by remember(initial) { mutableStateOf(initial.pattern) }
    var replacement by remember(initial) { mutableStateOf(initial.replacement) }
    var isRegex by remember(initial) { mutableStateOf(initial.isRegex) }
    var scope by remember(initial) { mutableStateOf(initial.scope) }
    var scopeTitle by remember(initial) { mutableStateOf(initial.scopeTitle) }
    var scopeContent by remember(initial) { mutableStateOf(initial.scopeContent) }
    var testInput by remember { mutableStateOf("天才一秒记住本站地址 www.example.com\n“你好。”张三说。") }

    val regexError = remember(pattern, isRegex) {
        if (!isRegex || pattern.isEmpty()) null
        else runCatching {
            Regex(pattern, setOf(RegexOption.MULTILINE))
            null
        }.getOrElse { it.message?.substringBefore('\n') ?: "正则表达式语法有误" }
    }
    var testPreview by remember(testInput) { mutableStateOf(testInput) }
    LaunchedEffect(testInput, pattern, replacement, isRegex, regexError) {
        if (pattern.isEmpty() || regexError != null) {
            testPreview = testInput
        } else {
            testPreview = withContext(Dispatchers.Default) {
                TextPurifierAndFormatter.applySingleRule(
                    testInput,
                    initial.copy(pattern = pattern, replacement = replacement, isRegex = isRegex)
                )
            }
        }
    }

    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "新建净化规则" else "编辑净化规则") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LuminaTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = "规则名称",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LuminaTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = "分组（如 网址与水印 / 自定义）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LuminaTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = if (isRegex) "匹配正则表达式" else "匹配纯文本",
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                if (regexError != null) {
                    Text(
                        text = "正则语法错误：$regexError",
                        style = MaterialTheme.typography.labelSmall,
                        color = rememberSemanticColors(palette).danger
                    )
                }
                LuminaTextField(
                    value = replacement,
                    onValueChange = { replacement = it },
                    label = "替换为（留空表示删除）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LuminaTextField(
                    value = scope,
                    onValueChange = { scope = it },
                    label = "作用域（留空=全局，可填书名逗号分隔）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!currentBookTitle.isNullOrBlank() && scope != currentBookTitle) {
                    TextButton(
                        onClick = { scope = currentBookTitle },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("仅对当前书《$currentBookTitle》生效", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("使用正则表达式", style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
                    LuminaSwitch(checked = isRegex, onCheckedChange = { isRegex = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("净化正文", style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
                    LuminaSwitch(checked = scopeContent, onCheckedChange = { scopeContent = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("净化章节标题", style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
                    LuminaSwitch(checked = scopeTitle, onCheckedChange = { scopeTitle = it })
                }
                HorizontalDivider(color = palette.divider.copy(alpha = 0.5f))
                Text("实时测试沙箱", style = MaterialTheme.typography.labelMedium, color = palette.accent)
                LuminaTextField(
                    value = testInput,
                    onValueChange = { testInput = it },
                    label = "输入测试文本",
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                LuminaSubCard(
                    shape = previewShape,
                    contentPadding = PaddingValues(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = testPreview.ifBlank { "（已完全清除）" },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textPrimary
                    )
                }
            }
        },
        confirmButton = {
            LuminaPrimaryButton(
                enabled = pattern.isNotEmpty() && regexError == null,
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim().ifBlank { "自定义规则" },
                            groupName = groupName.trim().ifBlank { "自定义" },
                            pattern = pattern,
                            replacement = replacement,
                            isRegex = isRegex,
                            scope = scope.trim(),
                            scopeTitle = scopeTitle,
                            scopeContent = scopeContent
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
