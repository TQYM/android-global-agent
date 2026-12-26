package com.itos.coui.effect

import android.graphics.BlendMode
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.backdrop.LocalCouiBackdrop
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.navigation.CouiNavigationBarDefaults
import com.itos.coui.shape.CouiShape
import com.itos.coui.theme.CouiTheme

/**
 * 用单主体浮动表面绘制玻璃面板。模糊和混色只作用于背景，前景内容单独录制。
 *
 * 本入口自持渲染器、内容图层与包围盒并复用单主体浮动表面装配，供弹窗、浮窗等非按钮容器使用；
 * 纯模糊不需要本入口，直接使用背景采样绘制的模糊效果即可。渲染器和内容图层绑定当前绘制节点，
 * 不可跨节点复用；第二个节点须单独应用本修饰符。调用方不要在外层裁剪，否则会裁掉投影与外光晕。
 * 默认渲染器构造失败时异常直接传给宿主，宿主可自行构造渲染器并传入，或改用纯色与模糊表面。
 *
 * @param backdrop 覆盖采样区域的不透明 SDR 背景源，不得包含当前节点本身；省略时读取所属 COUI Scaffold 独立栏位或 ProvideCouiBackdrop，缺源抛出 IllegalStateException
 * @param renderer 单主体渲染器，默认在当前节点新建；宿主替换时仍须保证每个节点独立持有
 * @param dark 深浅色模式，省略时读取当前主题并决定默认材质、染色与投影
 * @param shape 内容裁剪与材质共用的圆角半径和权重
 * @param material 省略时使用 [CouiGlassPanelDefaults.material]，显式材质保留自身染色与采样范围
 * @param shadow 省略时使用 [CouiGlassPanelDefaults.shadow]
 * @param contourGlowEnabled 是否启用轮廓光与外光晕，省略时读取主题开关
 * @param foregroundComposition 默认只叠加前景。关闭时以采样结果回填矩形区域，可能覆盖未录入背景的相邻内容
 * @param alpha 同时控制材质、投影、光效和前景内容，必须是 0 到 1 之间的有限值
 */
@RequiresApi(34)
@Composable
fun Modifier.couiGlassPanel(
    backdrop: CouiBackdrop = checkNotNull(LocalCouiBackdrop.current) {
        "玻璃面板需要显式 backdrop 或 COUI Scaffold 的独立栏位"
    },
    renderer: CouiFloatingRenderer = remember { CouiFloatingRenderer.standalone() },
    dark: Boolean = CouiTheme.isDark,
    shape: CouiShape = CouiGlassPanelDefaults.shape,
    material: CouiFloatingMaterial? = null,
    shadow: CouiFloatingShadow? = null,
    contourGlowEnabled: Boolean = LocalCouiContourGlowEnabled.current,
    foregroundComposition: Boolean = true,
    alpha: Float = 1f,
): Modifier {
    require(alpha.isFinite() && alpha in 0f..1f) { "玻璃面板透明度必须是 0 到 1 之间的有限值" }
    val density = LocalDensity.current
    val cornerRadius = with(density) { shape.radius.toPx() }
    val resolvedMaterial = material ?: CouiGlassPanelDefaults.material(dark)
    val resolvedShadow = shadow ?: CouiGlassPanelDefaults.shadow(dark, density.density, contourGlowEnabled)
    val contentLayer = rememberGraphicsLayer()
    var boundsSize by remember { mutableStateOf(IntSize.Zero) }
    return this.onSizeChanged { boundsSize = it }
        .couiFloatingSurface(
            backdrop,
            renderer,
            resolvedMaterial,
            resolvedShadow,
            shape,
            contentLayer,
            contourGlowEnabled,
            foregroundComposition = foregroundComposition,
        ) {
            CouiFloatingSurface(
                bounds = Rect(Offset.Zero, boundsSize.toSize()),
                cornerWeight = shape.cornerWeight,
                cornerRadius = cornerRadius,
                alpha = alpha,
            )
        }
        .drawWithContent { contentLayer.record { this@drawWithContent.drawContent() } }
}

/** 单主体玻璃面板的形状、材质与投影预设。 */
object CouiGlassPanelDefaults {
    val shape: CouiShape = CouiPageDefaults.shape

    /** 沿用 BottomSheet 的两组色值。高斯半径和混色模式为玻璃面板单独选取，extension 的单位为 px。 */
    @Composable
    fun material(
        dark: Boolean = CouiTheme.isDark,
        themeTint: Color = CouiTheme.materialTintFor(dark),
        extension: Int = with(LocalDensity.current) { 4.dp.roundToPx() },
    ): CouiFloatingMaterial = CouiNavigationBarDefaults.material(dark, themeTint = themeTint).copy(
        extension = extension,
        firstColor = Color(if (dark) 0xA4515151 else 0xDCC8C8C8),
        firstBlendMode = BlendMode.LUMINOSITY,
        secondColor = Color(if (dark) 0xB30F0F0F else 0x376E6E6E),
        secondBlendMode = BlendMode.OVERLAY,
        blurRadius = 120f,
        strokeType = if (dark) DarkGlassPanelStroke else LightGlassPanelStroke,
        edgeAlpha = if (dark) 0.8f else 0.23f,
        edgeWidthDp = 3.5f,
        innerGlowAlpha = if (dark) 0.12f else 0.145f,
    )

    /** 默认玻璃面板投影；[density] 为屏幕密度倍率（如 `LocalDensity.current.density`）。圆角达到短边一半时仍按胶囊投影，避免宽面板落入椭圆分支。 */
    fun shadow(dark: Boolean, density: Float, contourGlowEnabled: Boolean): CouiFloatingShadow =
        CouiNavigationBarDefaults.transparentShadow(dark, density, contourGlowEnabled, Color.White, capsule = false)
            .copy(smoothCorner = true)
}
