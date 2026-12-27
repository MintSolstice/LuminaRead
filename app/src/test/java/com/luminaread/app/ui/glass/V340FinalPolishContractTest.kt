package com.luminaread.app.ui.glass

import androidx.compose.ui.unit.dp
import com.luminaread.app.core.comic.ComicReadingMode
import com.luminaread.app.core.sync.SyncedAppearance
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.StatusBarMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V340FinalPolishContractTest {

    @Test
    fun resolveEffectiveMainTopInsetDp_removesTopGapWhenStatusBarAlwaysHidden() {
        // 全程隐藏 + 铺满挖孔：彻底上移至 0dp，彻底消除 38dp 顶部留白
        assertEquals(
            0.dp,
            resolveEffectiveMainTopInsetDp(
                statusBarMode = StatusBarMode.ALWAYS_HIDE,
                extendIntoCutout = true,
                statusBarTopDp = 38.dp,
                cutoutTopDp = 28.dp
            )
        )
        // 全程隐藏 + 关闭铺满挖孔：仅精准避让物理摄像头挖孔，绝不叠加已隐藏的状态栏高度
        assertEquals(
            28.dp,
            resolveEffectiveMainTopInsetDp(
                statusBarMode = StatusBarMode.ALWAYS_HIDE,
                extendIntoCutout = false,
                statusBarTopDp = 38.dp,
                cutoutTopDp = 28.dp
            )
        )
        // 全程隐藏 + 无挖孔平板 + 关闭铺满挖孔：0dp
        assertEquals(
            0.dp,
            resolveEffectiveMainTopInsetDp(
                statusBarMode = StatusBarMode.ALWAYS_HIDE,
                extendIntoCutout = false,
                statusBarTopDp = 24.dp,
                cutoutTopDp = 0.dp
            )
        )
        // 阅读隐藏 / 始终显示：保留 maxOf(statusBar, cutout)，主界面与进出阅读器零跳动
        assertEquals(
            38.dp,
            resolveEffectiveMainTopInsetDp(
                statusBarMode = StatusBarMode.HIDE_IN_READER,
                extendIntoCutout = true,
                statusBarTopDp = 38.dp,
                cutoutTopDp = 28.dp
            )
        )
        assertEquals(
            42.dp,
            resolveEffectiveMainTopInsetDp(
                statusBarMode = StatusBarMode.ALWAYS_SHOW,
                extendIntoCutout = false,
                statusBarTopDp = 36.dp,
                cutoutTopDp = 42.dp
            )
        )
    }

    @Test
    fun comicReadingModeParse_handlesCanonicalAndLegacyAliases() {
        assertEquals(ComicReadingMode.WEBTOON, ComicReadingMode.parse("WEBTOON"))
        assertEquals(ComicReadingMode.RTL, ComicReadingMode.parse("RTL"))
        assertEquals(ComicReadingMode.LTR, ComicReadingMode.parse("LTR"))
        assertEquals(ComicReadingMode.RTL, ComicReadingMode.parse("PAGED_RTL"))
        assertEquals(ComicReadingMode.LTR, ComicReadingMode.parse("PAGED_LTR"))
        assertEquals(ComicReadingMode.WEBTOON, ComicReadingMode.parse("unknown"))

        val settingsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/SettingsScreen.kt").readText()
        assertFalse("SettingsScreen must not match legacy PAGED_LTR directly", settingsSrc.contains("\"PAGED_LTR\""))
        assertFalse("SettingsScreen must not match legacy PAGED_RTL directly", settingsSrc.contains("\"PAGED_RTL\""))
        assertTrue("SettingsScreen must resolve comic mode via ComicReadingMode.parse", settingsSrc.contains("ComicReadingMode.parse(config.comicReadingMode)"))
    }

    @Test
    fun syncedAppearance_roundTripsV340ExpandedPreferences() {
        val original = ReaderConfig(
            separateDayNightAccent = true,
            lightAccentPresetId = "glacier_cyan",
            darkAccentPresetId = "celadon_jade",
            statusBarMode = StatusBarMode.ALWAYS_HIDE,
            extendIntoCutout = false,
            accentBackdropTintStrength = 0.75f,
            focusGuideEnabled = true,
            autoReadSpeedWpm = 520,
            comicReadingMode = "RTL",
            comicDoublePageOnTablet = false,
            comicNightDimAlpha = 0.25f,
            comicKeepScreenOn = false,
            eyeCareWarmth = 0.30f,
            eyeCareNightOnly = true,
            shelfStudyHeroEnabled = false,
            useCustomTapGrid = true,
            customTapGridJson = "[\"PREV\",\"MENU\",\"NEXT\"]"
        )
        val synced = SyncedAppearance.fromConfig(original)
        val restored = synced.applyTo(ReaderConfig())

        assertEquals(original.separateDayNightAccent, restored.separateDayNightAccent)
        assertEquals(original.lightAccentPresetId, restored.lightAccentPresetId)
        assertEquals(original.darkAccentPresetId, restored.darkAccentPresetId)
        assertEquals(original.statusBarMode, restored.statusBarMode)
        assertEquals(original.extendIntoCutout, restored.extendIntoCutout)
        assertEquals(original.accentBackdropTintStrength, restored.accentBackdropTintStrength, 0.001f)
        assertEquals(original.focusGuideEnabled, restored.focusGuideEnabled)
        assertEquals(original.autoReadSpeedWpm, restored.autoReadSpeedWpm)
        assertEquals(original.comicReadingMode, restored.comicReadingMode)
        assertEquals(original.comicDoublePageOnTablet, restored.comicDoublePageOnTablet)
        assertEquals(original.comicNightDimAlpha, restored.comicNightDimAlpha, 0.001f)
        assertEquals(original.comicKeepScreenOn, restored.comicKeepScreenOn)
        assertEquals(original.eyeCareWarmth, restored.eyeCareWarmth, 0.001f)
        assertEquals(original.eyeCareNightOnly, restored.eyeCareNightOnly)
        assertEquals(original.shelfStudyHeroEnabled, restored.shelfStudyHeroEnabled)
        assertEquals(original.useCustomTapGrid, restored.useCustomTapGrid)
        assertEquals(original.customTapGridJson, restored.customTapGridJson)
    }

    @Test
    fun mainTabPlan2_preservesFullSlideWithSnappySpringAndZeroTopBarFlash() {
        assertTrue(LuminaMotion.MAIN_TAB_SLIDE_STIFFNESS >= 600f)
        assertTrue(LuminaMotion.MAIN_TAB_SLIDE_DAMPING in 0.94f..1.0f)
        assertTrue(LuminaMotion.MAIN_TAB_SOFT_FADE_DEPTH in 0.08f..0.22f)

        val mainSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/MainActivity.kt").readText()
        val physicsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LiquidGlassPhysics.kt").readText()
        val glassSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt").readText()

        assertTrue("MainActivity must use MAIN_TAB_SLIDE_STIFFNESS", mainSrc.contains("LuminaMotion.MAIN_TAB_SLIDE_STIFFNESS"))
        assertTrue("MainActivity must preserve full-width translationX", mainSrc.contains("translationX = -dir * p * wf"))
        assertTrue("MainActivity must apply gentle fade buffer", mainSrc.contains("LuminaMotion.MAIN_TAB_SOFT_FADE_DEPTH"))
        assertTrue("MainActivity must blend shelf ambient with top accent", mainSrc.contains("topAccentDampProvider"))
        assertTrue("LuminaBackdrop must support topAccentDampProvider", glassSrc.contains("topAccentDampProvider: () -> Float"))
        assertFalse("Dead LocalTopChromeFastSlide must stay removed", physicsSrc.contains("LocalTopChromeFastSlide"))
        assertFalse("fastSlideBoost white flash must never return", glassSrc.contains("fastSlideBoost"))
    }

    @Test
    fun settingsPages_haveClearReaderFacingLabelsAndNoDeveloperJargon() {
        val readingSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/ReadingAndComicSettings.kt").readText()
        val appearanceSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/AppearanceAndGlassSettings.kt").readText()
        val syncSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/SyncSettingsSection.kt").readText()
        val aiSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/AiSettingsSection.kt").readText()

        listOf("顶部状态栏", "点击翻页区域", "翻页动画", "页面分栏", "翻页方式", "简繁转换", "默认阅读方向").forEach { label ->
            assertTrue("Missing reader label '$label' in ReadingAndComicSettings.kt", readingSrc.contains(label))
        }
        listOf("材质质感", "界面圆角", "光场档位", "动效风格", "续读卡片样式").forEach { label ->
            assertTrue("Missing reader label '$label' in AppearanceAndGlassSettings.kt", appearanceSrc.contains(label))
        }
        assertTrue("SyncSettingsSection must label sync mode", syncSrc.contains("同步方式"))
        assertTrue("AiSettingsSection must label context scope", aiSrc.contains("伴读参考范围"))

        // 严禁开发黑话回流到面向用户的设置页文案
        assertFalse(appearanceSrc.contains("GPU 负载"))
        assertFalse(syncSrc.contains("防抖推送"))
        assertFalse(syncSrc.contains("墓碑防复活"))
    }

    private fun resolveRepoFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.isFile) return direct
        val fromModule = File("..", relativePath)
        if (fromModule.isFile) return fromModule
        error("Cannot locate repo file: $relativePath from ${File(".").absolutePath}")
    }
}
