package com.itos.coui.progressbar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.slider.CouiSliderDefaults
import com.itos.coui.theme.CouiTheme

/** 通用进度条的外观与布局预设。 */
object CouiProgressBarDefaults {
    /** 轨道默认最小高度。 */
    val minHeight: Dp = 24.dp

    /** 轨道默认最小宽度。 */
    val minWidth: Dp = 144.dp

    /** 两侧时间文案与轨道的默认间距。 */
    val labelGap: Dp = 4.dp

    /** 常态轨道、已播填充和缓冲段的厚度。 */
    val thickness: Dp = 4.dp

    /** 未播放底轨在深色表面使用半透明白，浅色表面使用半透明黑。 */
    fun trackColor(dark: Boolean): Color = CouiSliderDefaults.inactiveTrackColor(dark)

    /** 缓冲段与底轨同色，提高不透明度以区分两者。 */
    fun bufferedColor(trackColor: Color): Color =
        trackColor.copy(alpha = (trackColor.alpha * 2.5f).coerceIn(0f, 1f))

    /** 轨道两侧的时间文字颜色。 */
    fun textColor(dark: Boolean): Color = Color(if (dark) 0x8AFFFFFF else 0x8A000000)

    /** 流体云时间文案参考样式：10dp 固定字号并启用等宽数字（`tnum`），避免数字变化导致轨道宽度抖动。 */
    @Composable
    fun textStyle(color: Color = textColor(CouiTheme.isDark)): TextStyle {
        val size = with(LocalDensity.current) { 10.dp.toSp() }
        return remember(size, color) {
            TextStyle(color = color, fontSize = size, fontFeatureSettings = "tnum")
        }
    }

    // 粗轨沿用 Slider 的展开比例，细轨每侧至少留出 2dp，让按压反馈清晰可见。
    internal fun pressOutset(thickness: Dp): Dp = maxOf(thickness * .2f, 2.dp)

    internal const val songEnlargeScale = 1.5f
    internal val songTrackColor = Color(0x26FFFFFF)
    internal const val seekUnits = 1000
    internal const val keyIncrement = .05f
    internal const val playingHighlight = .2f
    internal const val draggingHighlight = .1f
    internal const val lightHeight = 450f
    internal const val lightPadding = 300f
    internal const val spotRadius = 500f
}
