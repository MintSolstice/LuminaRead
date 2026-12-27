package com.luminaread.app.ui.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V3214FixesAndOpticsContractTest {

    @Test
    fun agslGlintShader_satisfiesSkiaAndArmGpuSafetyRules() {
        val shader = LIQUID_GLINT_AGSL_SHADER
        val requiredUniforms = listOf(
            "uResolution",
            "uCornerRadius",
            "uDensity",
            "uLightDir",
            "uIntensity",
            "uPrism",
            "uCaustic",
            "uIsDark",
            "uSweepCenter",
            "uSweepWidth",
            "uSweepBoost",
            "uCoolColor",
            "uWarmColor",
            "uSecondaryColor",
            "uCausticOppColor"
        )
        listOf(LIQUID_GLINT_AGSL_SHADER, LIQUID_SWEEP_AGSL_SHADER).forEach { src ->
            assertFalse("AGSL forbids discard", src.contains("discard"))
            assertFalse("AGSL forbids dFdx/dFdy", src.contains("dFdx") || src.contains("dFdy"))
            val smoothstepRegex = Regex("""smoothstep\(\s*([+-]?\d*\.?\d+)\s*,\s*([+-]?\d*\.?\d+)\s*,""")
            val matches = smoothstepRegex.findAll(src).toList()
            assertTrue("Expected smoothstep calls in shader", matches.isNotEmpty())
            matches.forEach { m ->
                val e0 = m.groupValues[1].toFloat()
                val e1 = m.groupValues[2].toFloat()
                assertTrue("smoothstep requires edge0 < edge1, found ($e0, $e1)", e0 < e1)
            }
            assertFalse("Gaussian band must use t*t instead of pow()", src.contains("pow((dp"))
            assertTrue("Shader should output premultiplied alpha via compositeOver", src.contains("compositeOver"))
        }
        requiredUniforms.forEach { name ->
            assertTrue("Missing uniform $name", shader.contains(name))
        }
        // 因果联动纯函数边界断言
        val center = computeCausalSweepCenter(angleDeg = 45f)
        assertEquals(0.50f, center, 0.001f)
        assertTrue(computeCausalSweepCenter(angleDeg = -90f, swipeShift = -1f) >= 0.06f)
        assertTrue(computeCausalSweepCenter(angleDeg = 180f, swipeShift = 1f) <= 0.94f)
    }

    @Test
    fun computeEllipseSweepScale_normalizesAspectRatio() {
        val (sxWide, syWide) = computeEllipseSweepScale(1000f, 200f)
        assertEquals(5.0f, sxWide, 0.001f)
        assertEquals(1.0f, syWide, 0.001f)

        val (sxTall, syTall) = computeEllipseSweepScale(200f, 800f)
        assertEquals(1.0f, sxTall, 0.001f)
        assertEquals(4.0f, syTall, 0.001f)

        val (sxSquare, sySquare) = computeEllipseSweepScale(320f, 320f)
        assertEquals(1.0f, sxSquare, 0.001f)
        assertEquals(1.0f, sySquare, 0.001f)
    }

    @Test
    fun luminaGlass_usesMutableBitmapForPaperGrainAndToroidalWrap() {
        val file = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt")
        val src = file.readText()
        assertFalse(
            "Immutable Bitmap.createBitmap(pixels, ...) must never be passed to Canvas",
            src.contains("Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)")
        )
        assertTrue(
            "Paper grain bitmap must allocate mutable Bitmap and fill via setPixels",
            src.contains("val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)") &&
                src.contains("bmp.setPixels(pixels, 0, size, 0, 0, size, size)")
        )
        assertTrue(
            "Paper grain fibers must wrap toroidally across 3x3 tile neighbors",
            src.contains("for (ox in -1..1)") && src.contains("for (oy in -1..1)")
        )
    }

    @Test
    fun quotePosterDialog_doesNotSynchronouslyRecycleDisplayedBitmap() {
        val file = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/QuotePosterDialog.kt")
        val src = file.readText()
        assertFalse("QuotePosterDialog must not synchronously recycle bitmaps on RenderThread", src.contains(".recycle()"))
    }

    private fun resolveRepoFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.isFile) return direct
        val fromApp = File("..", relativePath)
        if (fromApp.isFile) return fromApp
        error("Cannot locate $relativePath from ${File(".").absolutePath}")
    }
}
