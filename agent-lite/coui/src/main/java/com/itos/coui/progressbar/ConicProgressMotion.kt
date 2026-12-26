package com.itos.coui.progressbar

import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.itos.coui.motion.CouiSeekBarFling
import com.itos.coui.motion.CouiSpring
import kotlin.math.abs
import kotlin.math.min

internal class ConicProgressMotion(val songStyle: Boolean) {
    private val shape = CouiSpring(1f, minimumChange = .0001f)
    private val opacity = CouiSpring(1f, minimumChange = .0001f)
    private val highlight = CouiSpring(1f, minimumChange = .0001f)
    private val press: CouiSpring = CouiSpring(0f, minimumChange = .01f) {
        // 与 Slider 一样，短按至少展开一半。到达终点的帧由结束回调负责回落。
        if (!songStyle && releaseAfterExpansion && expansion >= .5f && expansion < 1f) release(true)
    }
    private val seek = CouiSpring(0f) { syncHighlightDuringMotion() }
    private val tap = CouiSpring(0f) { syncHighlightDuringMotion() }
    private val fling = CouiSeekBarFling()
    private var from = Mode.Off.profile
    private var mode by mutableStateOf(Mode.Off)
    private var highlightVisible = false
    private var highlightFrom = 0f
    private var highlightTarget = 0f
    private var pressed = false
    private var expandOnPress = songStyle
    private var releaseAfterExpansion = false
    private var catchingUp = false
    private var hostPlaying = false
    private var conicLightEnabled = false
    private var hostInteractive = false
    private var hostProgress = 0f
    private var animatorsEnabled = true
    private var labelProgress by mutableFloatStateOf(0f)
    private var draggingState by mutableStateOf(false)
    private var flinging by mutableStateOf(false)
    private var tapping by mutableStateOf(false)

    val isDragging: Boolean get() = draggingState
    val expansion: Float get() = press.value.coerceIn(0f, 1f)
    val position: State<Float>?
        get() = when {
            draggingState || flinging -> seek.state
            tapping -> tap.state
            else -> null
        }
    val animatedProgress: Float? get() = position?.value?.coerceIn(0f, 1f)
    val highlightAlpha: Float get() = lerp(highlightFrom, highlightTarget, highlight.value)
    val drawsCone: Boolean get() = mode != Mode.Off || shape.isRunning || opacity.isRunning
    val height: Float get() = lerp(from.height, mode.profile.height, shape.value)
    val falloff: Float get() = lerp(from.falloff, mode.profile.falloff, shape.value)
    val slope: Float get() = lerp(from.slope, mode.profile.slope, shape.value)
    val wingExpansion: Float get() = slope / Mode.Playing.profile.slope
    val baseWidth: Float get() = lerp(from.baseWidth, mode.profile.baseWidth, shape.value)
    val alpha1: Float get() = lerp(from.alpha1, mode.profile.alpha1, opacity.value)
    val alpha2: Float get() = lerp(from.alpha2, mode.profile.alpha2, opacity.value)

    fun isTracking(interactive: Boolean): Boolean = draggingState || (interactive && tapping)

    fun elapsedProgress(progress: Float, interactive: Boolean): Float =
        if (interactive && (draggingState || flinging || tapping)) labelProgress else progress

    fun sync(
        playing: Boolean,
        interactive: Boolean,
        progress: Float,
        showConicLight: Boolean,
        expandBackgroundOnPress: Boolean,
        animate: Boolean,
    ) {
        hostPlaying = playing
        conicLightEnabled = showConicLight
        hostInteractive = interactive
        hostProgress = progress
        animatorsEnabled = animate
        if (!interactive) {
            pressed = false
            if (draggingState) {
                seek.cancelComplete()
                catchingUp = false
                draggingState = false
            }
            cancelPlaybackMotion()
        }
        if (!songStyle && expandOnPress != expandBackgroundOnPress) {
            expandOnPress = expandBackgroundOnPress
            releaseAfterExpansion = false
            press.snapTo(if (pressed && expandOnPress) 1f else 0f)
        }
        updateEffects(animate)
    }

    fun dispose() {
        stopDrag(animate = false)
        cancelPlaybackMotion()
        shape.cancel()
        opacity.cancel()
        highlight.cancel()
        press.cancel()
    }

    fun expand(animate: Boolean) {
        if (!songStyle) {
            pressed = true
            updateEffects(animate)
        }
        if (!expandOnPress) return
        releaseAfterExpansion = false
        if (!animate) {
            press.snapTo(1f)
            return
        }
        press.animateTo(1f, response = .5f) {
            if (releaseAfterExpansion) release(true)
        }
    }

    fun release(animate: Boolean) {
        // 短按时背景还会继续展开，锥光按实际抬手时机恢复。
        if (pressed) {
            pressed = false
            updateEffects(animate)
        }
        if (!expandOnPress) return
        val minimum = if (songStyle) 1f else .5f
        releaseAfterExpansion = animate && press.isRunning && expansion < minimum
        if (!releaseAfterExpansion) {
            if (animate) press.animateTo(0f, response = .5f) else press.snapTo(0f)
        }
    }

    fun moveDrag(start: Float?, target: Float, width: Int, animate: Boolean) {
        animatorsEnabled = animate
        if (start != null) {
            cancelPlaybackMotion()
            seek.snapTo(start)
            labelProgress = start
            catchingUp = abs(target.coerceIn(0f, 1f) - start) > 1f / CouiProgressBarDefaults.seekUnits
        }
        val clamped = target.coerceIn(0f, 1f)
        if (!animate) {
            seek.snapTo(clamped)
            labelProgress = quantizeSeek(clamped)
        } else if (catchingUp) {
            val units = CouiProgressBarDefaults.seekUnits
            seek.animateTo(target, response = .15f, minimumChange = 1f / width, onFrame = {
                labelProgress = (it.coerceIn(0f, 1f) * units).toInt() / units.toFloat()
            })
        } else {
            labelProgress = quantizeSeek(clamped)
            seek.animateTo(clamped, response = .15f, minimumChange = 1f / CouiProgressBarDefaults.seekUnits)
        }
        if (!draggingState) {
            draggingState = true
            updateEffects(animate)
        } else if (!animate) {
            // snapTo 不触发弹簧帧回调，从零拖出时也要点亮进度头。
            syncHighlightDuringMotion()
        }
    }

    fun stopDrag(animate: Boolean = animatorsEnabled) {
        seek.cancelComplete()
        catchingUp = false
        if (draggingState) {
            draggingState = false
            updateEffects(animate)
        }
    }

    fun releaseDrag(target: Float, width: Int, speed: Float, frameSeconds: Float, onEnd: (Float) -> Unit) {
        if (abs(speed) < 100f) {
            onEnd(target)
            return
        }
        seek.snapTo(target)
        labelProgress = target
        flinging = true
        fling.start(target * width, speed, frameSeconds, endPosition = width.toFloat(), onFrame = { x, _ ->
            seek.snapTo((x / width).coerceIn(0f, 1f))
            labelProgress = quantizeSeek(seek.value)
            syncHighlightDuringMotion()
            true
        }, onEnd = {
            flinging = false
            updateEffects(animatorsEnabled)
            onEnd(labelProgress)
        })
    }

    fun moveTap(current: Float, target: Float, width: Int, animate: Boolean, onEnd: (Float) -> Unit) {
        animatorsEnabled = animate
        val start = animatedProgress ?: current
        if (!flinging && !tapping) labelProgress = current
        cancelPlaybackMotion()
        if (!animate || start == target) {
            updateEffects(animate)
            onEnd(target)
            return
        }
        tap.snapTo(start)
        tapping = true
        updateEffects(animate)
        // 原厂以像素求解位置弹簧，最小可见变化为 1px。
        tap.animateTo(target, response = .3f, minimumChange = 1f / width) {
            tapping = false
            updateEffects(animatorsEnabled)
            onEnd(target)
        }
    }

    fun stopPlaybackMotion() {
        val hadMotion = flinging || tapping
        cancelPlaybackMotion()
        if (hadMotion) updateEffects(animatorsEnabled)
    }

    private fun cancelPlaybackMotion() {
        if (flinging) {
            fling.cancel()
            flinging = false
        }
        if (!tapping) return
        tap.cancelComplete()
        tapping = false
    }

    private fun syncHighlightDuringMotion() {
        if (!highlightVisible &&
            (animatedProgress ?: hostProgress) > 0f &&
            (hostPlaying || isTracking(hostInteractive))
        ) {
            updateEffects(animatorsEnabled)
        }
    }

    private fun updateEffects(animate: Boolean) {
        val tracking = isTracking(hostInteractive)
        // 通用条按下即收光，松手后的点击跳转不经过歌曲条的扁平光芯。
        val next = when {
            !conicLightEnabled || !hostPlaying || pressed || (draggingState && !songStyle) -> Mode.Off
            songStyle && tracking -> Mode.Dragging
            else -> Mode.Playing
        }
        if (next != mode) {
            from = Profile(height, falloff, slope, baseWidth, alpha1, alpha2)
            mode = next
            shape.restart(if (next == Mode.Playing) .9f else .4f, animate)
            opacity.restart(if (next == Mode.Playing) .3f else .4f, animate)
        } else if (!animate) {
            if (shape.isRunning) shape.snapTo(1f)
            if (opacity.isRunning) opacity.snapTo(1f)
        }
        val progress = animatedProgress ?: hostProgress
        val showHighlight = progress > 0f && (hostPlaying || tracking)
        if (progress > 0f && showHighlight != highlightVisible) {
            highlightFrom = highlightAlpha
            highlightTarget = if (showHighlight) 1f else 0f
            highlightVisible = showHighlight
            highlight.restart(.5f, animate)
        }
        if (!animate && highlight.isRunning) highlight.snapTo(1f)
    }

    private fun CouiSpring.restart(response: Float, animate: Boolean) {
        snapTo(if (animate) 0f else 1f)
        if (animate) animateTo(1f, response)
    }

    private enum class Mode(val profile: Profile) {
        Off(Profile(.1f, 0f, 0f, 0f, 0f, 0f)),
        Playing(Profile(.6f, .6f, .2f, .008f, 1f, .6f)),
        Dragging(Profile(.2f, 2f, 0f, .014f, .3f, .3f)),
    }

    private data class Profile(
        val height: Float,
        val falloff: Float,
        val slope: Float,
        val baseWidth: Float,
        val alpha1: Float,
        val alpha2: Float,
    )
}

internal fun conicHighlightFraction(progress: Float, playing: Boolean, dragging: Boolean): Float =
    when {
        playing -> min(progress, CouiProgressBarDefaults.playingHighlight)
        dragging -> min(progress, CouiProgressBarDefaults.draggingHighlight)
        else -> 0f
    }

private fun lerp(start: Float, end: Float, fraction: Float): Float =
    start + (end - start) * fraction.coerceIn(0f, 1f)
