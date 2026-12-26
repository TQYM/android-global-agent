package com.itos.coui.progressbar

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import com.itos.coui.theme.CouiTheme

/**
 * 流体云深色歌曲卡片的兼容入口，保留锥光及 4dp 到 6dp 的触控增高。
 */
@Deprecated("请改用 ProgressBar，深色歌曲卡片传入 showConicLight = true 和 dark = true。新入口可用 expandBackgroundOnPress = true 开启按压背景展开。")
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
fun ConicGlowProgressBar(
    modifier: Modifier = Modifier,
    progress: Float,
    playing: Boolean,
    onSeek: ((Float) -> Unit)? = null,
    enabled: Boolean = true,
    renderer: CouiConicProgressRenderer = remember { CouiConicProgressRenderer() },
    color: Color = CouiTheme.colorScheme.controlAccent,
    trackColor: Color = CouiProgressBarDefaults.songTrackColor,
    textStyle: TextStyle = CouiProgressBarDefaults.textStyle(CouiProgressBarDefaults.textColor(dark = true)),
    elapsedText: ((Float) -> String)? = null,
    durationText: String? = null,
) {
    ProgressBarContent(
        modifier = modifier,
        progress = progress,
        playing = playing,
        bufferedProgress = null,
        onSeek = onSeek,
        enabled = enabled,
        showConicLight = true,
        expandBackgroundOnPress = false,
        renderer = renderer,
        dark = true,
        thickness = CouiProgressBarDefaults.thickness,
        color = color,
        trackColor = trackColor,
        bufferedColor = Color.Unspecified,
        textStyle = textStyle,
        elapsedText = elapsedText,
        durationText = durationText,
        songStyle = true,
    )
}
