package com.luminaread.app.data.prefs

import com.luminaread.app.core.update.AppUpdateManager
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassPresetProfilesTest {

    private val testJson = Json { ignoreUnknownKeys = true }

    @Test
    fun newInstallDefault_matchesNativeAppleCrystalPresetAndIsUnmodified() {
        val fresh = ReaderConfig()
        assertEquals(GlassPresetProfiles.PRESET_CRYSTAL, GlassPresetProfiles.resolveActivePresetId(fresh))
        assertEquals(GlassMode.LIQUID_BLUR, fresh.glassMode)
        assertEquals(0.08f, fresh.glassOpacity, 0.0001f)
        assertEquals(5f, fresh.glassBlurDp, 0.0001f)
        assertTrue(fresh.glassLensEnabled)
        assertEquals(1.0f, fresh.glassLensStrength, 0.0001f)
        assertFalse(GlassPresetProfiles.isActivePresetModified(fresh))
        assertTrue(fresh.updatePushNotificationEnabled)
    }

    @Test
    fun switchingPresets_preservesCustomParametersIndependentlyAcrossAllFourStyles() {
        var cfg = ReaderConfig()

        // 1. 在清透水晶下自定义成 6% / 4dp / 折射 120%
        cfg = GlassPresetProfiles.updateActivePresetParams(cfg) {
            it.copy(glassOpacity = 0.06f, glassBlurDp = 4f, glassLensStrength = 1.2f)
        }
        assertTrue(GlassPresetProfiles.isActivePresetModified(cfg))

        // 2. 切到均衡磨砂，应拿到原厂均衡磨砂参数（42% / 12dp），并在均衡磨砂下自定义成 30% / 14dp
        cfg = GlassPresetProfiles.switchPreset(cfg, GlassPresetProfiles.PRESET_BALANCED)
        assertEquals(GlassPresetProfiles.PRESET_BALANCED, cfg.activeGlassPresetId)
        assertEquals(0.42f, cfg.glassOpacity, 0.0001f)
        assertEquals(12f, cfg.glassBlurDp, 0.0001f)
        assertFalse(GlassPresetProfiles.isActivePresetModified(cfg))

        cfg = GlassPresetProfiles.updateActivePresetParams(cfg) {
            it.copy(glassOpacity = 0.16f, glassBlurDp = 14f)
        }
        // 即使均衡磨砂里把不透明度拉低到 16%，预设 ID 也绝不能乱跳成清透水晶！
        assertEquals(GlassPresetProfiles.PRESET_BALANCED, GlassPresetProfiles.resolveActivePresetId(cfg))

        // 3. 切到轻磨砂再切回清透水晶：清透水晶自定义参数 6% / 4dp / 120% 完整保留
        cfg = GlassPresetProfiles.switchPreset(cfg, GlassPresetProfiles.PRESET_LITE)
        assertEquals(GlassMode.FROSTED_LITE, cfg.glassMode)
        assertEquals(0.54f, cfg.glassOpacity, 0.0001f)

        cfg = GlassPresetProfiles.switchPreset(cfg, GlassPresetProfiles.PRESET_CRYSTAL)
        assertEquals(GlassPresetProfiles.PRESET_CRYSTAL, cfg.activeGlassPresetId)
        assertEquals(0.06f, cfg.glassOpacity, 0.0001f)
        assertEquals(4f, cfg.glassBlurDp, 0.0001f)
        assertEquals(1.2f, cfg.glassLensStrength, 0.0001f)

        // 4. 再切回均衡磨砂：刚才的 16% / 14dp 也完整保留
        cfg = GlassPresetProfiles.switchPreset(cfg, GlassPresetProfiles.PRESET_BALANCED)
        assertEquals(0.16f, cfg.glassOpacity, 0.0001f)
        assertEquals(14f, cfg.glassBlurDp, 0.0001f)
    }

    @Test
    fun resetActivePresetToDefault_resetsOnlyCurrentPresetWithoutTouchingOthers() {
        var cfg = ReaderConfig()
        cfg = GlassPresetProfiles.updateActivePresetParams(cfg) { it.copy(glassOpacity = 0.06f, glassBlurDp = 4f) }
        cfg = GlassPresetProfiles.switchPreset(cfg, GlassPresetProfiles.PRESET_BALANCED)
        cfg = GlassPresetProfiles.updateActivePresetParams(cfg) { it.copy(glassOpacity = 0.50f, glassBlurDp = 16f) }

        // 仅恢复均衡磨砂的默认
        cfg = GlassPresetProfiles.resetActivePresetToDefault(cfg)
        assertEquals(0.42f, cfg.glassOpacity, 0.0001f)
        assertEquals(12f, cfg.glassBlurDp, 0.0001f)
        assertFalse(GlassPresetProfiles.isActivePresetModified(cfg))

        // 清透水晶的 6% / 4dp 完好无损
        cfg = GlassPresetProfiles.switchPreset(cfg, GlassPresetProfiles.PRESET_CRYSTAL)
        assertEquals(0.06f, cfg.glassOpacity, 0.0001f)
        assertEquals(4f, cfg.glassBlurDp, 0.0001f)
        assertTrue(GlassPresetProfiles.isActivePresetModified(cfg))
    }

    @Test
    fun legacyDataStoreJson_deserializesCleanlyAndFormatsDownloadProgress() {
        val legacyJson = """{"themeId":"frost_white","glassMode":"LIQUID_BLUR","glassOpacity":0.52,"glassBlurDp":22.0}"""
        val decoded = testJson.decodeFromString<ReaderConfig>(legacyJson)
        assertEquals(GlassMode.LIQUID_BLUR, decoded.glassMode)
        assertTrue(decoded.updatePushNotificationEnabled)

        val formatted = AppUpdateManager.formatDownloadProgress(31L * 1024L * 1024L, 62L * 1024L * 1024L, 50)
        assertEquals("已下载 31.0 / 62.0 MB (50%)", formatted)
    }
}
