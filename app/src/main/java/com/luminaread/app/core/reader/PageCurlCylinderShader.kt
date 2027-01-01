package com.luminaread.app.core.reader

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 3D 虚拟圆柱卷页单帧物理参数（纯 JVM 可测、零堆分配复用）。
 *
 * 物理模型（对标 Apple Books / Core Image CIPageCurlTransition / 微信读书）：
 * - 书页绕一根虚拟 3D 圆柱体（半径 `radiusPx`）滚动翻折；
 * - 圆柱轴线法向 `nx, ny`（单位向量，指向书页自由外缘侧）由手指真实落点与实时滑动方向无级连续驱动：
 *   * 从屏幕正中间水平滑动：圆柱竖直滚过整页，文字沿 3D 圆柱弧面真实弯曲压缩 + 柔和弯曲反字 + 双侧立体柔影；
 *   * 从屏幕中间斜滑或中途上下拐弯：圆柱轴线实时无级旋转，书页柔韧扭转，绝无区域硬切跳变；
 *   * 从右上/右下角滑或点：圆柱沿自然对角从对应书角优雅卷起；
 * - 平板双栏模式：有效翻动纸张锁定为右半页或左半页，圆柱从外缘平滑滚至书脊 `x = midX`，
 *   背面直接镜像采样下一页对面半页，并在 `p -> 1` 时 `radiusPx -> 0`、`angle -> 0`、`axisProj -> midX` 实现 0.0px 精准落平。
 */
internal class MutableCylinderCurlParams {
    var nx = 1f
    var ny = 0f
    var axisProj = 0f
    var radiusPx = 0f
    var sheetLeft = 0f
    var sheetRight = 0f
    var shadowStrength = 1f
    var isDualSpread = false
    var dualMirrorLeftToRight = false
}

internal data class CylinderCurlSnapshot(
    val nx: Float,
    val ny: Float,
    val axisProj: Float,
    val radiusPx: Float,
    val sheetLeft: Float,
    val sheetRight: Float,
    val shadowStrength: Float,
    val isDualSpread: Boolean,
    val dualMirrorLeftToRight: Boolean
)

internal object CylinderCurlSolver {
    private const val PI_F = PI.toFloat()

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val u = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }

    /**
     * 计算矩形 `[left, right] x [0, height]` 的 4 个顶点在单位向量 `(nx, ny)` 上的投影极值 `[minProj, maxProj]`。
     */
    private fun projectRectBounds(
        left: Float,
        right: Float,
        height: Float,
        nx: Float,
        ny: Float
    ): Pair<Float, Float> {
        val p0 = left * nx
        val p1 = right * nx
        val p2 = left * nx + height * ny
        val p3 = right * nx + height * ny
        val minP = min(min(p0, p1), min(p2, p3))
        val maxP = max(max(p0, p1), max(p2, p3))
        return minP to maxP
    }

    /**
     * 求解单栏 3D 圆柱卷页参数（支持全屏任意位置滑动、正中立体平卷、四角斜卷、点击翻页与松手零跳变）：
     * - `t ∈ [0, 1]`：`0` 表示 `turningBmp` 平展盖满全屏，`1` 表示 `turningBmp` 完全卷离露出 `underBmp`；
     * - 向前翻页时 `t = progress`（0→1）；向后翻页时 `t = 1 - progress`（1→0）。
     */
    fun solveSingleColumn(
        t: Float,
        width: Float,
        height: Float,
        rawTouchX: Float,
        rawTouchY: Float,
        rawTouchDownX: Float,
        rawTouchDownY: Float,
        dragBlend: Float,
        isBackwardDrag: Boolean,
        out: MutableCylinderCurlParams
    ) {
        val p = t.coerceIn(0f, 1f)
        val w = width.coerceAtLeast(2f)
        val h = height.coerceAtLeast(2f)
        val blend = dragBlend.coerceIn(0f, 1f)

        val anchorY = when {
            rawTouchDownY > 0f -> rawTouchDownY
            rawTouchY > 0f -> rawTouchY
            else -> h * 0.78f
        }
        val liveY = if (rawTouchY > 0f) rawTouchY else anchorY
        val anchorFrac = (anchorY / h).coerceIn(0.02f, 0.98f)
        val liveFrac = (liveY / h).coerceIn(0.02f, 0.98f)

        // 1. 圆柱滚轴倾角 angleRad（0 = 竖直 3D 滚筒；>0 = 右下角起卷；<0 = 右上角起卷）：
        //    - 点击/自动模式：正中 (0.50H) 为纯正竖直 3D 圆柱平卷，越靠上下书角平滑加大斜卷角（±21°）
        //    - 拖拽模式：连续融合「指尖高度」与「实时纵向施力 (anchorY - liveY)」，
        //      屏幕正中水平横滑 -> 竖直 3D 圆柱立体平卷；斜着划或中途上下拐 -> 圆柱实时无级斜转！
        val signedAnchor = ((anchorFrac - 0.5f) * 2f).coerceIn(-1f, 1f)
        val autoAngleRad = signedAnchor * abs(signedAnchor) * 0.36f

        val dragAngleRad = if (blend > 0.001f && rawTouchY > 0f) {
            val signedLive = ((liveFrac - 0.5f) * 2f).coerceIn(-1f, 1f)
            val cornerBias = signedLive * abs(signedLive) * 0.34f
            val verticalSwipe = ((anchorY - liveY) / max(w * 0.85f, h * 0.38f)).coerceIn(-0.65f, 0.65f)
            val centerSuppress = 1f - smoothStep(0.18f, 0.56f, abs(signedAnchor))
            val combined = cornerBias * (1f - 0.55f * centerSuppress) + verticalSwipe * 0.38f
            combined.coerceIn(-0.48f, 0.48f)
        } else {
            autoAngleRad
        }

        val tailStraighten = 1f - smoothStep(0.76f, 0.98f, p) * 0.38f
        val angleRad = (autoAngleRad + (dragAngleRad - autoAngleRad) * blend) * tailStraighten
        val nx = cos(angleRad)
        val ny = sin(angleRad)

        val (minProj, maxProj) = projectRectBounds(0f, w, h, nx, ny)

        // 2. 真实 3D 圆柱半径 R（中段饱满约 13.5% 页宽，起手与离场柔和呼吸，0 帧突跳）
        val baseRadius = (w * 0.135f).coerceIn(36f, 190f)
        val onsetEnv = smoothStep(0f, 0.08f, p)
        val exitEnv = 1f - smoothStep(0.90f, 1f, p) * 0.35f
        val radiusPx = (baseRadius * (0.35f + 0.65f * onsetEnv) * exitEnv).coerceAtLeast(4f)

        // 3. 圆柱切线原点沿法向的投影位置 axisProj：
        //    - p = 0 -> maxProj（100% 紧贴起卷书角/右缘，零像素突跳）
        //    - p = 1 -> minProj - baseRadius * 2.0f（恒定出口，确保全进度绝对单调平滑滚离左边界，尾段零回抽）
        val startProj = maxProj
        val endProj = minProj - baseRadius * 2.0f
        val totalSpan = (startProj - endProj).coerceAtLeast(1f)
        val autoAxisProj = startProj + (endProj - startProj) * p

        val axisProj = if (blend > 0.001f && rawTouchX >= 0f) {
            val dragFrac = if (!isBackwardDrag) {
                val downX = if (rawTouchDownX > 0f) rawTouchDownX.coerceIn(w * 0.12f, w) else w
                val movedLeft = (downX - rawTouchX).coerceAtLeast(0f)
                // 右缘拖拽 gain ≈ 1.15（纸背自由边 1:1 精准贴合指尖）；屏幕正中起手平滑提至 ~1.65，轻划半屏即可优雅卷过
                val downNorm = (downX / w).coerceIn(0.25f, 1f)
                val gain = 1.12f + (1f - downNorm) * 1.15f
                (movedLeft * gain / totalSpan).coerceIn(0f, 1.02f)
            } else {
                val downX = if (rawTouchDownX > 0f) rawTouchDownX.coerceIn(0f, w * 0.88f) else 0f
                val movedRight = (rawTouchX - downX).coerceAtLeast(0f)
                val remainNorm = ((w - downX) / w).coerceIn(0.25f, 1f)
                val gain = 1.12f + (1f - remainNorm) * 1.15f
                (1f - (movedRight * gain / totalSpan)).coerceIn(0f, 1f)
            }
            val dragAxisProj = startProj + (endProj - startProj) * dragFrac
            autoAxisProj + (dragAxisProj - autoAxisProj) * blend
        } else {
            autoAxisProj
        }

        val effectiveP = ((startProj - axisProj) / (startProj - endProj).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val shadowStrength = smoothStep(0f, 0.06f, effectiveP) * smoothStep(0f, 0.06f, 1f - effectiveP)

        out.nx = nx
        out.ny = ny
        out.axisProj = axisProj
        out.radiusPx = radiusPx
        out.sheetLeft = 0f
        out.sheetRight = w
        out.shadowStrength = shadowStrength
        out.isDualSpread = false
        out.dualMirrorLeftToRight = false
    }

    /**
     * 求解平板双栏「整页跨书脊 3D 圆柱翻书」参数（Apple Books iPad 级）：
     * - 向前翻（右翻左，`isForward = true`）：有效纸张为右半页 `[midX, W]`，圆柱从右外缘平滑滚至书脊 `midX`；
     * - 向后翻（左翻右，`isForward = false`）：有效纸张为左半页 `[0, midX]`，严格水平镜像对称；
     * - 全位置联动：点/拖上角、屏幕正中平卷、下角全部 100% 跟随真实手势与倾角，并在落平瞬间 `radius -> 0`、`angle -> 0`、`axisProj -> midX`，
     *   保证背面采样 `targetBitmap` 对面半页与目标页 0.0px 无缝重合！
     */
    fun solveDualColumn(
        progress: Float,
        isForward: Boolean,
        width: Float,
        height: Float,
        rawTouchX: Float,
        rawTouchY: Float,
        rawTouchDownX: Float,
        rawTouchDownY: Float,
        dragBlend: Float,
        out: MutableCylinderCurlParams
    ) {
        val rawP = progress.coerceIn(0f, 1f)
        val w = width.coerceAtLeast(4f)
        val h = height.coerceAtLeast(4f)
        val midX = w * 0.5f
        val blend = dragBlend.coerceIn(0f, 1f)

        // 1. 统一映射为标准「右半页 `[midX, W]` 向左翻过书脊到 `[0, midX]`」进度 p ∈ [0, 1]
        val p = if (blend > 0.001f && rawTouchX >= 0f) {
            val localX = if (isForward) rawTouchX else (w - rawTouchX)
            val localDownX = if (rawTouchDownX > 0f) {
                if (isForward) rawTouchDownX else (w - rawTouchDownX)
            } else w
            val moved = (localDownX - localX).coerceAtLeast(0f)
            val span = localDownX.coerceAtLeast(w * 0.55f)
            val dragP = (moved / span).coerceIn(0.001f, 0.999f)
            (rawP + (dragP - rawP) * blend).coerceIn(0f, 1f)
        } else {
            rawP
        }

        val bell = sin(p * PI_F).coerceIn(0f, 1f)

        val anchorY = when {
            rawTouchDownY > 0f -> rawTouchDownY
            rawTouchY > 0f -> rawTouchY
            else -> h * 0.78f
        }
        val liveY = if (rawTouchY > 0f) rawTouchY else anchorY
        val anchorFrac = (anchorY / h).coerceIn(0.02f, 0.98f)
        val liveFrac = (liveY / h).coerceIn(0.02f, 0.98f)

        // 2. 双栏倾角：右上/右中平卷/右下连续联动；落平前平滑回正对齐竖直书脊 (angle -> 0)
        val signedAnchor = ((anchorFrac - 0.5f) * 2f).coerceIn(-1f, 1f)
        val autoBaseAngle = signedAnchor * abs(signedAnchor) * 0.28f
        val dragBaseAngle = if (blend > 0.001f && rawTouchY > 0f) {
            val signedLive = ((liveFrac - 0.5f) * 2f).coerceIn(-1f, 1f)
            val cornerBias = signedLive * abs(signedLive) * 0.26f
            val verticalSwipe = ((anchorY - liveY) / max(midX * 0.9f, h * 0.42f)).coerceIn(-0.55f, 0.55f)
            val centerSuppress = 1f - smoothStep(0.18f, 0.56f, abs(signedAnchor))
            (cornerBias * (1f - 0.55f * centerSuppress) + verticalSwipe * 0.30f).coerceIn(-0.36f, 0.36f)
        } else {
            autoBaseAngle
        }
        // 前半程掀角自然斜卷，接近中缝前柔和回正为竖直书脊（angle -> 0），彻底避免书脊上下端撕脱
        val spineAlignEnv = smoothStep(0f, 0.08f, p) * (1f - smoothStep(0.42f, 0.84f, p))
        val angleRad = (autoBaseAngle + (dragBaseAngle - autoBaseAngle) * blend) * spineAlignEnv

        val stdNx = cos(angleRad)
        val stdNy = sin(angleRad)

        // 3. 3D 圆柱半径 R：中段饱满（约 17.5% 单栏宽），落平时严格满足 πR < W*(1-p) 并收敛至 0
        val maxRadius = (midX * 0.175f).coerceIn(32f, 168f)
        val safeSpineRadius = (w * 0.28f * (1f - p)).coerceAtLeast(0f)
        val radiusPx = min(maxRadius * bell, safeSpineRadius)

        // 4. 精确外角跟手公式 + 书脊全高锁定：p=0 紧贴右外缘，p=0.5 跨过中缝，p=1 时 axisProj == midX 0px 落平
        val (_, maxRightProj) = projectRectBounds(midX, w, h, stdNx, stdNy)
        val maxSpineProj = max(midX * stdNx, midX * stdNx + h * stdNy)
        val spineCenterProj = midX * stdNx + (h * 0.5f) * stdNy
        val targetOuterEdgeProj = maxRightProj - (maxRightProj - spineCenterProj) * 2f * p
        val rawAxisProj = (maxRightProj + targetOuterEdgeProj - PI_F * radiusPx) * 0.5f
        val stdAxisProj = rawAxisProj.coerceIn(maxSpineProj.coerceAtMost(maxRightProj), maxRightProj)

        // 5. 向后翻页（左半页翻向右半页）严格水平镜像对称
        val finalNx: Float
        val finalNy: Float
        val finalAxisProj: Float
        val sheetLeft: Float
        val sheetRight: Float
        if (isForward) {
            finalNx = stdNx
            finalNy = stdNy
            finalAxisProj = stdAxisProj
            sheetLeft = midX
            sheetRight = w
        } else {
            finalNx = -stdNx
            finalNy = stdNy
            finalAxisProj = stdAxisProj - w * stdNx
            sheetLeft = 0f
            sheetRight = midX
        }

        val shadowStrength = smoothStep(0f, 0.05f, p) * smoothStep(0f, 0.06f, 1f - p)

        out.nx = finalNx
        out.ny = finalNy
        out.axisProj = finalAxisProj
        out.radiusPx = radiusPx
        out.sheetLeft = sheetLeft
        out.sheetRight = sheetRight
        out.shadowStrength = shadowStrength
        out.isDualSpread = true
        out.dualMirrorLeftToRight = !isForward
    }

    fun computeSingleSnapshot(
        t: Float,
        width: Float,
        height: Float,
        rawTouchX: Float = -1f,
        rawTouchY: Float = -1f,
        rawTouchDownX: Float = -1f,
        rawTouchDownY: Float = -1f,
        dragBlend: Float = 0f,
        isBackwardDrag: Boolean = false
    ): CylinderCurlSnapshot {
        val out = MutableCylinderCurlParams()
        solveSingleColumn(t, width, height, rawTouchX, rawTouchY, rawTouchDownX, rawTouchDownY, dragBlend, isBackwardDrag, out)
        return out.toSnapshot()
    }

    fun computeDualSnapshot(
        progress: Float,
        isForward: Boolean,
        width: Float,
        height: Float,
        rawTouchX: Float = -1f,
        rawTouchY: Float = -1f,
        rawTouchDownX: Float = -1f,
        rawTouchDownY: Float = -1f,
        dragBlend: Float = 0f
    ): CylinderCurlSnapshot {
        val out = MutableCylinderCurlParams()
        solveDualColumn(progress, isForward, width, height, rawTouchX, rawTouchY, rawTouchDownX, rawTouchDownY, dragBlend, out)
        return out.toSnapshot()
    }

    private fun MutableCylinderCurlParams.toSnapshot(): CylinderCurlSnapshot = CylinderCurlSnapshot(
        nx = nx,
        ny = ny,
        axisProj = axisProj,
        radiusPx = radiusPx,
        sheetLeft = sheetLeft,
        sheetRight = sheetRight,
        shadowStrength = shadowStrength,
        isDualSpread = isDualSpread,
        dualMirrorLeftToRight = dualMirrorLeftToRight
    )
}

/**
 * Android 13+（API 33+）纯 GPU AGSL 真 3D 虚拟圆柱卷页渲染器（零每帧对象分配、1 次 DrawCall 满帧 120Hz）：
 * - 逐像素求解 3D 圆柱逆投影，文字和插图随 3D 曲率真实弯曲收缩与展开；
 * - 2px 亚像素有符号盒距离抗锯齿（0 锯齿、0 卡通黑框）；
 * - 单栏模式：纸背渲染 100% 不透明厚纸底色 + 去饱和柔和弯曲反字 + 哑光圆柱漫反射；
 * - 平板双栏模式：零拷贝双采样 `uFrontPage` / `uUnderPage`，纸背精准镜像呈现下一页对面半页并 0px 落平。
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class AgslCylinderPageCurlRenderer {

    private val shader = RuntimeShader(CYLINDER_PAGE_CURL_AGSL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        this.shader = this@AgslCylinderPageCurlRenderer.shader
    }

    private var cachedFrontBmp: Bitmap? = null
    private var cachedUnderBmp: Bitmap? = null
    private var cachedFrontShader: BitmapShader? = null
    private var cachedUnderShader: BitmapShader? = null

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        frontBitmap: Bitmap,
        underBitmap: Bitmap,
        params: MutableCylinderCurlParams,
        paperBackColor: Int,
        backTextAlpha: Int,
        isDark: Boolean,
        density: Float
    ) {
        if (cachedFrontBmp !== frontBitmap || cachedFrontShader == null) {
            cachedFrontBmp = frontBitmap
            cachedFrontShader = BitmapShader(frontBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.setInputShader("uFrontPage", cachedFrontShader!!)
        }
        if (cachedUnderBmp !== underBitmap || cachedUnderShader == null) {
            cachedUnderBmp = underBitmap
            cachedUnderShader = BitmapShader(underBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.setInputShader("uUnderPage", cachedUnderShader!!)
        }

        val backR = Color.red(paperBackColor) / 255f
        val backG = Color.green(paperBackColor) / 255f
        val backB = Color.blue(paperBackColor) / 255f

        shader.setFloatUniform("uSize", width, height)
        shader.setFloatUniform("uNormal", params.nx, params.ny)
        shader.setFloatUniform("uAxisProj", params.axisProj)
        shader.setFloatUniform("uRadius", params.radiusPx)
        shader.setFloatUniform("uSheetBounds", params.sheetLeft, params.sheetRight)
        shader.setFloatUniform("uBackPaperRgb", backR, backG, backB)
        shader.setFloatUniform(
            "uStyleParams",
            (backTextAlpha / 255f).coerceIn(0f, 0.45f),
            if (isDark) 1f else 0f,
            params.shadowStrength.coerceIn(0f, 1f),
            density.coerceIn(1f, 5f)
        )
        shader.setFloatUniform(
            "uModeParams",
            if (params.isDualSpread) 1f else 0f,
            if (params.dualMirrorLeftToRight) 1f else 0f
        )

        canvas.drawRect(0f, 0f, width, height, paint)
    }

    companion object {
        internal val CYLINDER_PAGE_CURL_AGSL = """
            uniform shader uFrontPage;
            uniform shader uUnderPage;
            uniform float2 uSize;
            uniform float2 uNormal;
            uniform float uAxisProj;
            uniform float uRadius;
            uniform float2 uSheetBounds;   // x = sheetLeft, y = sheetRight
            uniform float3 uBackPaperRgb;  // 100% 不透明厚纸背底色
            uniform float4 uStyleParams;   // x = backTextMix, y = isDark, z = shadowStrength, w = density
            uniform float2 uModeParams;    // x = isDualSpread, y = dualMirrorLeftToRight

            const float PI = 3.14159265;

            // 2D 盒有符号距离（矩形内 <= 0，矩形外 > 0），用于 2px 亚像素抗锯齿与纸背悬空外沿柔影
            float rectSignedDist(float2 q, float2 rMin, float2 rMax) {
                float2 dLo = rMin - q;
                float2 dHi = q - rMax;
                float2 d = max(dLo, dHi);
                return length(max(d, float2(0.0))) + min(max(d.x, d.y), 0.0);
            }

            // 采样单栏背面柔墨反字或双栏下一页对面半页
            float3 sampleBackSurface(float2 q, float isDual, float backTextMix, float isDark) {
                if (isDual > 0.5) {
                    float2 mirrored = float2(uSize.x - q.x, q.y);
                    return uUnderPage.eval(mirrored).rgb;
                }
                float3 src = uFrontPage.eval(q).rgb;
                float luma = dot(src, float3(0.299, 0.587, 0.114));
                float3 softInk = mix(float3(luma), src, isDark > 0.5 ? 0.24 : 0.30);
                return mix(uBackPaperRgb, softInk, backTextMix);
            }

            // 采样静态底页（单栏=uUnderPage；双栏=掀开侧为uUnderPage，静止侧为uFrontPage）
            float3 sampleUnderBase(float2 p, float isDual, float isLeftToRight) {
                if (isDual < 0.5) {
                    return uUnderPage.eval(p).rgb;
                }
                float midX = uSize.x * 0.5;
                bool inActiveHalf = (isLeftToRight > 0.5) ? (p.x < midX) : (p.x >= midX);
                return inActiveHalf ? uUnderPage.eval(p).rgb : uFrontPage.eval(p).rgb;
            }

            half4 main(float2 fragCoord) {
                float isDual = uModeParams.x;
                float isLeftToRight = uModeParams.y;
                float backTextMix = uStyleParams.x;
                float isDark = uStyleParams.y;
                float shadowStrength = uStyleParams.z;
                float density = uStyleParams.w;

                float2 rMin = float2(uSheetBounds.x, 0.0);
                float2 rMax = float2(uSheetBounds.y, uSize.y);
                float2 n = uNormal;
                float d = dot(fragCoord, n) - uAxisProj;
                float R = max(uRadius, 0.001);
                float castMax = (isDark > 0.5 ? 0.44 : 0.28) * shadowStrength;

                float3 underRgb = sampleUnderBase(fragCoord, isDual, isLeftToRight);

                // =========================================================================
                // 区域 1：圆柱滚过之后（d > R）—— 露出底层新页 + 3D 圆柱指数衰减投射影
                // =========================================================================
                if (d > R) {
                    float distFromRidge = d - R;
                    float castWidth = max(24.0 * density, R * 0.85);
                    float castDecay = exp(-distFromRidge / (castWidth * 0.34));
                    float2 ridgePt = fragCoord - (d - R) * n;
                    float sdRidge = rectSignedDist(ridgePt, rMin, rMax);
                    float ridgeMask = 1.0 - smoothstep(0.0, castWidth * 0.65, sdRidge);
                    float shade = 1.0 - castMax * castDecay * ridgeMask;
                    return half4(clamp(underRgb * shade, 0.0, 1.0), 1.0);
                }

                // =========================================================================
                // 区域 2：圆柱弧面投影区内（0 <= d <= R）—— 逐像素 3D 圆柱弯曲正面 & 背面
                // =========================================================================
                if (d >= 0.0 && uRadius >= 0.8) {
                    float sinA = clamp(d / R, 0.0, 0.9998);
                    float alpha = asin(sinA);

                    // 2A. 圆柱下弧面（正在向上弯卷的纸张正面）：弧长 sFront = R * alpha
                    float2 qFront = fragCoord + (R * alpha - d) * n;
                    float sdFront = rectSignedDist(qFront, rMin, rMax);
                    float frontMask = 1.0 - smoothstep(-1.0, 1.0, sdFront);

                    // 与区域 1 在 d = R 处严格 C0 连续衔接的圆柱底影
                    float underAO = 1.0 - castMax * smoothstep(0.0, R, d);
                    float3 baseRgb = underRgb * underAO;

                    if (frontMask > 0.001) {
                        float3 frontRgb = uFrontPage.eval(qFront).rgb;
                        float frontShade = mix(1.0, isDark > 0.5 ? 0.72 : 0.83, pow(sinA, 1.55) * shadowStrength);
                        baseRgb = mix(baseRgb, frontRgb * frontShade, frontMask);
                    }

                    // 2B. 圆柱上弧面（绕过折脊翻过来的纸背，Z 更靠近眼睛）：弧长 sBack = R * (PI - alpha)
                    float2 qBack = fragCoord + (R * (PI - alpha) - d) * n;
                    float sdBack = rectSignedDist(qBack, rMin, rMax);
                    float backMask = 1.0 - smoothstep(-1.0, 1.0, sdBack);

                    if (sdBack > 0.0) {
                        float lipW = max(14.0 * density, R * 0.32);
                        float lipShadow = (isDark > 0.5 ? 0.30 : 0.19) * shadowStrength * exp(-sdBack / (lipW * 0.38));
                        baseRgb *= (1.0 - lipShadow);
                    }

                    if (backMask > 0.001) {
                        float3 backRgb = sampleBackSurface(qBack, isDual, backTextMix, isDark);
                        // 3D 圆柱背面哑光受光：d -> 0 (sinA -> 0) 时精确归 1.0 与区域 3 C1 无缝衔接
                        float ridgeDim = pow(sinA, 2.1) * (isDark > 0.5 ? 0.30 : 0.18);
                        float crestRamp = smoothstep(0.0, 0.25, sinA);
                        float crestLift = crestRamp * exp(-pow((sinA - 0.62) / 0.28, 2.0)) * (isDark > 0.5 ? 0.055 : 0.048);
                        float3 litBackRgb = backRgb * (1.0 - ridgeDim * shadowStrength) + float3(crestLift * shadowStrength);
                        baseRgb = mix(baseRgb, litBackRgb, backMask);
                    }

                    return half4(clamp(baseRgb, 0.0, 1.0), 1.0);
                }

                // =========================================================================
                // 区域 3：圆柱切线之后（d < 0）—— 未翻起平展前页 + 上方平展悬空纸背
                // =========================================================================
                float3 frontFlatRgb = uFrontPage.eval(fragCoord).rgb;

                float2 qBackFlat = fragCoord + (PI * uRadius - 2.0 * d) * n;
                float sdBackFlat = rectSignedDist(qBackFlat, rMin, rMax);
                float backFlatMask = 1.0 - smoothstep(-1.0, 1.0, sdBackFlat);

                float3 resultRgb = frontFlatRgb;
                if (sdBackFlat > 0.0) {
                    float dropW = max(18.0 * density, uRadius * 0.45);
                    float dropDecay = exp(-sdBackFlat / (dropW * 0.35));
                    float dropMax = (isDark > 0.5 ? 0.34 : 0.20) * shadowStrength;
                    resultRgb *= (1.0 - dropMax * dropDecay);
                }

                if (backFlatMask > 0.001) {
                    float3 flatBackRgb = sampleBackSurface(qBackFlat, isDual, backTextMix, isDark);
                    resultRgb = mix(resultRgb, flatBackRgb, backFlatMask);
                }

                return half4(clamp(resultRgb, 0.0, 1.0), 1.0);
            }
        """.trimIndent()
    }
}
