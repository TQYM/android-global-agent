package com.itos.coui.progressbar

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import com.itos.coui.shape.CouiCapsuleShape
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 每个 [ProgressBar] 节点独立持有的着色器与绘制缓存，禁止跨节点复用。
 *
 * 公开无参构造立即编译锥光 `RuntimeShader`，宿主可通过
 * `remember { runCatching { CouiConicProgressRenderer() } }` 捕获初始化失败并选择替代界面。
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class CouiConicProgressRenderer internal constructor(precompileCone: Boolean) {
    private val trackPath = Path()
    private var backgroundSize = Size.Zero
    private var backgroundOrigin = Offset.Zero
    private var backgroundPath = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightMatrix = Matrix()
    private var gradientWidthPx = 0
    private var lastHighlightWidthPx = 0
    private var cone: RuntimeShader? = null
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        blendMode = BlendMode.SCREEN
    }

    init {
        if (precompileCone) prepareCone()
    }

    constructor() : this(precompileCone = true)

    internal fun prepareCone(): RuntimeShader = cone ?: RuntimeShader(ConicProgressShader).also {
        light.shader = it
        cone = it
    }

    internal fun draw(
        scope: DrawScope,
        thickness: Float,
        pressOutset: Float,
        progress: Float,
        bufferedProgress: Float?,
        bufferedColor: Color,
        drawSpotlight: (DrawScope.() -> Unit)?,
        playing: Boolean,
        dragging: Boolean,
        rtl: Boolean,
        color: Color,
        trackColor: Color,
        motion: ConicProgressMotion,
    ) {
        val width = scope.size.width
        val height = scope.size.height
        if (width <= 0f || height <= 0f) return
        val canvas = scope.drawContext.canvas.nativeCanvas
        val centerY = (height.toInt() / 2).toFloat()
        val expansion = if (motion.songStyle || pressOutset > 0f) motion.expansion else 0f
        val visibleHeight = if (motion.songStyle) {
            minOf(height, thickness * lerp(1f, CouiProgressBarDefaults.songEnlargeScale, expansion))
        } else {
            minOf(height, thickness)
        }
        val radius = visibleHeight / 2f
        val baseRadius = CouiProgressBarDefaults.thickness.value * scope.density / 2f
        val lightRadius = if (motion.songStyle) baseRadius else radius
        val top = centerY - radius
        val bottom = centerY + radius
        val currentHighlightWidthPx = (width * conicHighlightFraction(progress, playing, dragging)).roundToInt()
        if (currentHighlightWidthPx > 0) lastHighlightWidthPx = currentHighlightWidthPx
        val head = width * progress
        val saved = canvas.save()
        try {
            fill.color = trackColor.toArgb()
            if (motion.songStyle) {
                canvas.drawRoundRect(0f, top, width, bottom, radius, radius, fill)
            } else {
                val expanded = visibleHeight + 2f * pressOutset * expansion
                // 与 Slider 一样，中间帧取整像素，避免同一像素内反复生成平滑轮廓。
                val backgroundHeight = if (expansion > 0f && expansion < 1f) expanded.roundToInt().toFloat() else expanded
                val outset = (backgroundHeight.coerceIn(visibleHeight, height) - visibleHeight) / 2f
                val size = Size(width + 2f * outset, visibleHeight + 2f * outset)
                val origin = Offset(-outset, top - outset)
                if (backgroundSize != size || backgroundOrigin != origin) {
                    val direction = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                    val outline = CouiCapsuleShape.createOutline(size, direction, scope) as Outline.Generic
                    backgroundPath = outline.path.asAndroidPath()
                    // 短边不超过 2px 时平滑胶囊没有内部区域，细轨仍需保留可见的底色。
                    if (backgroundPath.isEmpty) {
                        val r = size.height / 2f
                        backgroundPath.addRoundRect(0f, 0f, size.width, size.height, r, r, Path.Direction.CW)
                    }
                    backgroundPath.offset(origin.x, origin.y)
                    backgroundSize = size
                    backgroundOrigin = origin
                }
                // 跟手光只和轨道合成。外侧锥光须在还原图层后与卡片混色，避免进出时被裁断。
                if (drawSpotlight != null) canvas.saveLayer(-outset, top - outset, width + outset, bottom + outset, null)
                canvas.drawPath(backgroundPath, fill)
            }
            val bufferedWidth = width * (bufferedProgress ?: 0f)
            if (bufferedWidth > 0f || head > 0f) {
                trackPath.rewind()
                trackPath.addRoundRect(0f, top, width, bottom, radius, radius, Path.Direction.CW)
                val clip = canvas.save()
                if (rtl) {
                    canvas.translate(width, 0f)
                    canvas.scale(-1f, 1f)
                }
                canvas.clipPath(trackPath)
                // 已播填充可能半透明，越过缓冲位置时仍须保留其下方的缓冲色。
                if (bufferedWidth > 0f) {
                    fill.color = bufferedColor.toArgb()
                    canvas.drawRoundRect(0f, top, bufferedWidth, bottom, radius, radius, fill)
                }
                if (head > 0f) {
                    fill.color = color.toArgb()
                    canvas.drawRoundRect(0f, top, head, bottom, radius, radius, fill)
                }
                val alpha = (motion.highlightAlpha * 255f).toInt().coerceIn(0, 255)
                if (head > 0f && alpha > 0 && lastHighlightWidthPx > 0) {
                    if (gradientWidthPx != lastHighlightWidthPx) {
                        gradientWidthPx = lastHighlightWidthPx
                        highlight.shader = LinearGradient(
                            0f, 0f, gradientWidthPx.toFloat(), 0f, 0x00FFFFFF, -1, Shader.TileMode.CLAMP,
                        )
                    }
                    val left = head - gradientWidthPx
                    highlightMatrix.setTranslate(left, 0f)
                    highlight.shader?.setLocalMatrix(highlightMatrix)
                    highlight.alpha = alpha
                    // 粗轨高光沿用已播段的轮廓。渐变起点之前全透明，避免在轨道中间露出第二个圆头。
                    val highlightLeft = if (lightRadius > baseRadius) 0f else left
                    canvas.drawRoundRect(highlightLeft, top, head, bottom, radius, radius, highlight)
                }
                canvas.restoreToCount(clip)
            }
            if (drawSpotlight != null) {
                canvas.clipPath(backgroundPath)
                drawSpotlight(scope)
                canvas.restore()
            }
            if (motion.drawsCone && motion.falloff > 0f) {
                drawCone(canvas, width, centerY, lightRadius, baseRadius, progress, rtl, color.toArgb(), motion)
            }
        } finally {
            canvas.restoreToCount(saved)
        }
    }

    private fun drawCone(
        canvas: Canvas,
        width: Float,
        centerY: Float,
        trackRadius: Float,
        baseRadius: Float,
        progress: Float,
        rtl: Boolean,
        argb: Int,
        motion: ConicProgressMotion,
    ) {
        val cone = prepareCone()
        val lightHeight = CouiProgressBarDefaults.lightHeight
        val pad = CouiProgressBarDefaults.lightPadding
        // 原厂以物理横坐标调制高度，再在片元中按 RTL 翻转光尾。
        val physicalProgress = if (rtl) 1f - progress else progress
        val modulation = conicLightModulation(physicalProgress)
        cone.setFloatUniform("origin", width * progress + pad, lightHeight / 2f)
        cone.setFloatUniform(
            "tint", ((argb shr 16) and 255) * .003921f,
            ((argb shr 8) and 255) * .003921f, (argb and 255) * .003921f,
        )
        // 粗轨内部拉伸光芯，外侧平移光翼，让轨道边缘保持 4dp 时的亮度和张角。
        // 光翼平移量和张角同步变化，避免播放恢复时光芯跳变。
        val wingOffset = (trackRadius - baseRadius).coerceAtLeast(0f) * motion.wingExpansion
        val coreRadius = trackRadius - wingOffset
        cone.setFloatUniform("verticalMap", coreRadius / trackRadius, wingOffset)
        cone.setFloatUniform(
            "shape", motion.height * modulation, motion.falloff * modulation,
            motion.slope * minOf(trackRadius / baseRadius, 1f), motion.baseWidth * (coreRadius / baseRadius),
        )
        cone.setFloatUniform("strength", motion.alpha1, motion.alpha2)
        cone.setFloatUniform("spotRadius", CouiProgressBarDefaults.spotRadius)
        canvas.translate(if (rtl) width + pad else -pad, centerY - lightHeight / 2f)
        if (rtl) canvas.scale(-1f, 1f)
        canvas.drawRect(0f, 0f, width + pad * 2f, lightHeight, light)
    }
}

private fun conicLightModulation(position: Float): Float {
    val threshold = CouiProgressBarDefaults.playingHighlight
    if (position > threshold) return 1f
    val x = (position / (threshold + .01f)).coerceIn(0f, 1f)
    // 原厂先由曲线的 x 反求参数，再求 y。固定八次迭代保留接近端点的结果。
    var t = .5f
    repeat(8) {
        val error = (3f - 2f * t) * t * t - x
        val derivative = abs((6f - 6f * t) * t).coerceAtLeast(.000001f)
        t = (t - error / derivative).coerceIn(0f, 1f)
    }
    return (3f - 2f * t) * t * t
}

// 两束同色锥光共用空间衰减。保留两路 alpha 合成及 RGB 主导时的预乘约束。
private const val ConicProgressShader = """
    uniform float2 origin;
    uniform float3 tint;
    uniform float2 verticalMap;
    uniform float4 shape;
    uniform float2 strength;
    uniform float spotRadius;

    half4 main(float2 pixel) {
        float2 offset = pixel - origin;
        if (offset.x >= 0.0 || shape.y <= 0.0) return half4(0.0);
        float trailDistance = -offset.x;
        float distanceY = abs(offset.y);
        float vertical = max(distanceY * verticalMap.x, distanceY - verticalMap.y);
        float coneWidth = shape.w * spotRadius + shape.z * trailDistance;
        float span = spotRadius * shape.x;
        float radial = vertical / (coneWidth + 0.0001);
        float falloff = 1.0 - pow(clamp(trailDistance / (span + 0.0001), 0.0, 1.0), shape.y);
        falloff *= exp(-3.0 * (trailDistance - span) / spotRadius * step(span, trailDistance));
        float intensity = (1.0 - smoothstep(0.0, 2.0 * spotRadius, vertical - coneWidth))
            * exp(-radial * radial) * falloff * exp(-2.0 * trailDistance / spotRadius)
            * smoothstep(0.0, 0.03 * spotRadius, trailDistance);
        float2 alphas = intensity * strength;
        float alpha = alphas.x * (1.0 - alphas.y) + alphas.y;
        float3 single = tint * intensity;
        float dominance = abs(alphas.x - alphas.y) / max(alpha, 0.000001);
        float3 rgb = clamp(mix(min(float3(1.0), single + single), single, dominance), 0.0, 1.0);
        float brightest = max(rgb.r, max(rgb.g, rgb.b));
        return half4(rgb, clamp(max(alpha, brightest), 0.0, 1.0));
    }
"""
