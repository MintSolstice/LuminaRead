package com.luminaread.app

import com.luminaread.app.core.reader.TextPurifierAndFormatter
import com.luminaread.app.data.db.ReplaceRuleEntity
import com.luminaread.app.data.prefs.TextLayoutPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.3.0 底层优化回归测试：
 * - 净化规则预编译 Regex 缓存一致性与非法正则容错；
 * - 对话自动拆分与 HTML 块级提取常量化回归；
 * - 批量规则重复执行稳定性。
 */
class V230OptimizationAndPurifierTest {

    @Test
    fun `cached regex rule applies identically across repeated calls`() {
        val rule = ReplaceRuleEntity(
            id = 1L,
            name = "广告尾注",
            groupName = "广告",
            pattern = """(?m)^.*求月票.*$""",
            replacement = "",
            isRegex = true,
            scope = "",
            excludeScope = "",
            scopeTitle = false,
            scopeContent = true,
            isEnabled = true,
            isBuiltIn = true,
            orderIndex = 0
        )
        val sample = "第一段正文内容。\n求月票求收藏请大家支持！\n第二段正文内容。"
        val first = TextPurifierAndFormatter.applySingleRule(sample, rule)
        repeat(50) {
            val repeated = TextPurifierAndFormatter.applySingleRule(sample, rule)
            assertEquals(first, repeated)
        }
        assertFalse(first.contains("求月票"))
        assertTrue(first.contains("第一段正文内容"))
        assertTrue(first.contains("第二段正文内容"))
    }

    @Test
    fun `invalid regex rule fails safely without throwing`() {
        val badRule = ReplaceRuleEntity(
            id = 2L,
            name = "坏正则",
            groupName = "测试",
            pattern = "[unclosed(group",
            replacement = "X",
            isRegex = true,
            scope = "",
            excludeScope = "",
            scopeTitle = false,
            scopeContent = true,
            isEnabled = true,
            isBuiltIn = false,
            orderIndex = 1
        )
        val raw = "保持原文不崩溃"
        assertEquals(raw, TextPurifierAndFormatter.applySingleRule(raw, badRule))
    }

    @Test
    fun `html extraction and web novel dialogue splitting work with hoisted constants`() {
        val html = "<p>他轻声说道...“明天见。”“好的，不见不散。”</p><p>第二段内容。。。</p>"
        val purified = TextPurifierAndFormatter.purifyAndFormat(
            rawTitle = "第10章 测试",
            rawText = html,
            bookId = "test_book",
            bookTitle = "测试小说",
            rules = emptyList(),
            purifyEnabled = true,
            smartTypesettingEnabled = true,
            preset = TextLayoutPreset.WEB_NOVEL,
            isOnline = true
        )
        assertTrue(purified.text.contains("……"))
        assertTrue(purified.text.contains("“明天见。”\n“好的，不见不散。”"))
        assertTrue(purified.text.contains("第二段内容……"))
    }
}
