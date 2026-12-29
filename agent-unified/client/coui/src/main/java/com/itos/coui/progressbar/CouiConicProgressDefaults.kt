package com.itos.coui.progressbar

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp

/** 已由 [CouiProgressBarDefaults] 取代；保留转发以兼容既有调用。 */
@Deprecated("请改用 CouiProgressBarDefaults。")
object CouiConicProgressDefaults {
    val minHeight: Dp get() = CouiProgressBarDefaults.minHeight

    val minWidth: Dp get() = CouiProgressBarDefaults.minWidth

    val labelGap: Dp get() = CouiProgressBarDefaults.labelGap

    fun trackColor(dark: Boolean = true): Color =
        if (dark) CouiProgressBarDefaults.songTrackColor else CouiProgressBarDefaults.trackColor(dark = false)

    fun textColor(dark: Boolean = true): Color = CouiProgressBarDefaults.textColor(dark)

    @Composable
    fun textStyle(color: Color = textColor()): TextStyle =
        CouiProgressBarDefaults.textStyle(color)
}
