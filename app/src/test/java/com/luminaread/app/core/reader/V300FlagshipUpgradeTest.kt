package com.luminaread.app.core.reader

import com.luminaread.app.core.audio.AmbientDspSynthesizer
import com.luminaread.app.core.audio.AmbientScene
import com.luminaread.app.core.audio.AmbientSoundEngine
import com.luminaread.app.core.model.BlockAlign
import com.luminaread.app.ui.theme.CoverPaletteExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class V300FlagshipUpgradeTest {

    private val metrics = ChineseTypesetter.FontMetricsBox(
        ascentPx = 16f,
        descentPx = 4f,
        emWidthPx = 20f
    )

    private val monoCjkMeasurer = ChineseTypesetter.WidthMeasurer { seg ->
        if (seg.length == 1 && seg[0].code < 128) 10f else 20f
    }

    @Test
    fun `ChineseTypesetter squeezes consecutive fullwidth punctuation and adds Pangu CJK-Latin spacing`() {
        val text = "他说：“好了，”HP值300点。"
        val layout = ChineseTypesetter.layoutPure(
            text = text,
            widthPx = 600f,
            metrics = metrics,
            lineSpacingMult = 1.4f,
            align = BlockAlign.START,
            indentPx = 0f,
            justify = false,
            measurer = monoCjkMeasurer
        )
        assertEquals(1, layout.lineCount)
        val glyphs = layout.lines.first().glyphs
        // 连续标点 `，` + `”` 应当被光学挤压（间距明显小于全角 20f）
        val commaIdx = glyphs.indexOfFirst { it.text == "，" }
        val closeQuoteIdx = glyphs.indexOfFirst { it.text == "”" }
        assertTrue(commaIdx >= 0 && closeQuoteIdx == commaIdx + 1)
        val commaAdvance = glyphs[closeQuoteIdx].x - glyphs[commaIdx].x
        assertTrue("Expected squeezed comma+quote advance < 16f, got $commaAdvance", commaAdvance < 16f)

        // 中英交界 `P` -> `值` 与 `值` -> `3` 应当自动插入 ~0.18em (3.6f) 盘古留白且不改原始偏移
        val pGlyph = glyphs.first { it.text == "P" }
        val zhiGlyph = glyphs.first { it.text == "值" }
        val threeGlyph = glyphs.first { it.text == "3" }
        assertTrue("Expected Pangu gap between P and 值", (zhiGlyph.x - pGlyph.x) > 12f)
        assertTrue("Expected Pangu gap between 值 and 3", (threeGlyph.x - zhiGlyph.x) > 22f)
        assertEquals(text.indexOf('值'), zhiGlyph.startOffset)
        assertEquals(text.indexOf('3'), threeGlyph.startOffset)
    }

    @Test
    fun `ChineseTypesetter enforces Kinsoku line-start and line-end rules and true CJK justification`() {
        // 构造刚好在句号前满行、且在开引号处换行的文本（宽度 200px = 10 个全角字）
        val text = "一二三四五六七八九十，后面还有很长一段话用来验证《书名号》绝不孤悬行尾而且每行齐平。"
        val layout = ChineseTypesetter.layoutPure(
            text = text,
            widthPx = 200f,
            metrics = metrics,
            lineSpacingMult = 1.4f,
            align = BlockAlign.JUSTIFY,
            indentPx = 40f,
            justify = true,
            measurer = monoCjkMeasurer
        )
        assertTrue(layout.lineCount >= 3)
        val prohibitedStart = setOf("，", "。", "、", "！", "？", "；", "：", "”", "》", "」")
        val prohibitedEnd = setOf("“", "《", "「", "『", "（")
        for (line in layout.lines) {
            val firstText = line.glyphs.firstOrNull()?.text
            val lastText = line.glyphs.lastOrNull()?.text
            assertFalse("Line ${line.lineIndex} started with prohibited '$firstText'", firstText in prohibitedStart)
            if (!line.isParagraphEnd) {
                assertFalse("Line ${line.lineIndex} ended with prohibited '$lastText'", lastText in prohibitedEnd)
                // 非段末行应当严格两端对齐至 200f（误差 <= 2px）
                assertTrue(
                    "Expected justified right ~200f, got ${line.contentRightPx}",
                    abs(line.contentRightPx - 200f) <= 2.5f
                )
            }
        }

        // 跨页延续行 forceJustifyLastLine=true 时最后一行也应当对齐
        val continued = ChineseTypesetter.layoutPure(
            text = "一二三四五六七八九",
            widthPx = 200f,
            metrics = metrics,
            lineSpacingMult = 1.4f,
            align = BlockAlign.JUSTIFY,
            indentPx = 0f,
            justify = true,
            forceJustifyLastLine = true,
            measurer = monoCjkMeasurer
        )
        assertEquals(1, continued.lineCount)
        assertTrue(abs(continued.lines.first().contentRightPx - 200f) <= 2.5f)
    }

    @Test
    fun `ChineseTypesetter preserves surrogate pairs and provides accurate hit-test round-trip`() {
        val text = "星河😀璀璨，微排印测试。"
        val layout = ChineseTypesetter.layoutPure(
            text = text,
            widthPx = 360f,
            metrics = metrics,
            lineSpacingMult = 1.4f,
            align = BlockAlign.JUSTIFY,
            indentPx = 0f,
            justify = true,
            measurer = monoCjkMeasurer
        )
        val emojiGlyph = layout.lines.first().glyphs.firstOrNull { it.text == "😀" }
        assertNotNull("Emoji surrogate pair must not be split", emojiGlyph)
        assertEquals(2, emojiGlyph!!.endOffset - emojiGlyph.startOffset)

        // 命中测试往返一致
        val xOfEmoji = layout.getPrimaryHorizontal(emojiGlyph.startOffset)
        val hit = layout.getOffsetForHorizontal(0, xOfEmoji + 4f)
        assertEquals(emojiGlyph.startOffset, hit)
    }

    @Test
    fun `splitChapterHeading extracts chapter prefix cleanly for classic book title style`() {
        val (p1, b1) = ChineseTypesetter.splitChapterHeading("第85章 她不缺钱，但缺德")
        assertEquals("第 85 章", p1)
        assertEquals("她不缺钱，但缺德", b1)

        val (p2, b2) = ChineseTypesetter.splitChapterHeading("Chapter 12: The Awakening")
        assertEquals("Chapter 12", p2)
        assertEquals("The Awakening", b2)

        val (p3, b3) = ChineseTypesetter.splitChapterHeading("楔子")
        assertNull(p3)
        assertEquals("楔子", b3)
    }

    @Test
    fun `AmbientDspSynthesizer renders bounded stereo PCM across all 5 scenes without clipping`() {
        val dsp = AmbientDspSynthesizer(sampleRate = 44100, seed = 42)
        val pcm = ShortArray(2048 * 2)

        for (scene in AmbientScene.entries) {
            val vols = FloatArray(AmbientScene.entries.size)
            vols[scene.ordinal] = 0.8f
            val endGain = dsp.renderStereoBlock(pcm, 2048, vols, currentGain = 0f, targetGain = 0.8f)
            assertEquals(0.8f, endGain, 0.001f)
            val nonZero = pcm.count { it.toInt() != 0 }
            assertTrue("Scene ${scene.name} produced silent PCM", nonZero > 1000)
            assertTrue("Scene ${scene.name} exceeded safe PCM range", pcm.all { it in -32767..32767 })
        }

        // 5 轨满开叠加也不得溢出爆音
        val allFull = FloatArray(AmbientScene.entries.size) { 1f }
        dsp.renderStereoBlock(pcm, 2048, allFull, currentGain = 1f, targetGain = 1f)
        assertTrue(pcm.all { it in -32767..32767 })

        val encoded = AmbientSoundEngine.encodeVolumesJson(
            mapOf(AmbientScene.RAIN to 0.62f, AmbientScene.FIREPLACE to 0.45f)
        )
        val decoded = AmbientSoundEngine.decodeVolumesJson(encoded)
        assertEquals(2, decoded.size)
        assertEquals(0.62f, decoded[AmbientScene.RAIN] ?: 0f, 0.01f)
        assertEquals(0.45f, decoded[AmbientScene.FIREPLACE] ?: 0f, 0.01f)
    }

    @Test
    fun `CoverPaletteExtractor modulates saturated cover seeds into tasteful Morandi moods`() {
        val vividRed = 0xFFFF1122.toInt()
        val lightMood = CoverPaletteExtractor.toMorandiMood(vividRed, isDark = false)
        val (_, ls, lv) = CoverPaletteExtractor.rgbToHsvPure(
            ((lightMood.primaryGlowArgb ushr 16) and 0xFF) / 255f,
            ((lightMood.primaryGlowArgb ushr 8) and 0xFF) / 255f,
            (lightMood.primaryGlowArgb and 0xFF) / 255f
        )
        assertTrue("Light Morandi glow must stay low-saturation (<=0.30), got $ls", ls <= 0.30f)
        assertTrue("Light Morandi glow must stay airy (>=0.88), got $lv", lv >= 0.88f)

        val darkMood = CoverPaletteExtractor.toMorandiMood(vividRed, isDark = true)
        val (_, ds, dv) = CoverPaletteExtractor.rgbToHsvPure(
            ((darkMood.primaryGlowArgb ushr 16) and 0xFF) / 255f,
            ((darkMood.primaryGlowArgb ushr 8) and 0xFF) / 255f,
            (darkMood.primaryGlowArgb and 0xFF) / 255f
        )
        assertTrue("Dark Morandi glow must stay muted (<=0.45), got $ds", ds <= 0.45f)
        assertTrue("Dark Morandi glow must stay deep (<=0.35), got $dv", dv <= 0.35f)
    }
}
