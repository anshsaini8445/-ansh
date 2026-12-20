package com.example.helpers

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*
import java.util.Locale
import kotlin.math.abs

/**
 * Locked gesture mode once a drag gesture exceeds the directional lock threshold.
 */
enum class LockedGestureMode {
    NONE,
    VERTICAL_BRIGHTNESS,
    VERTICAL_VOLUME,
    HORIZONTAL_SEEK,
    DYNAMIC_SPEED_SLIDE
}

/**
 * Haptic pulse intensity profiles triggered at specific gesture thresholds.
 */
enum class HapticPulseType(val durationMs: Long, val amplitude: Int) {
    STEP_TICK(14L, 90),         // Crossed a 10s seek interval or 0.5x speed notch
    MIDPOINT_TICK(20L, 140),    // Crossed 50% brightness or 100% normal volume threshold
    BOOST_THRESHOLD(28L, 200),  // Entered >100% hardware LoudnessEnhancer boost zone
    BOUNDARY_LIMIT(36L, 255)    // Reached min/max limit (2%/100% brightness, 0%/200% volume, 0s/end seek)
}

/**
 * Live state emitted to the player HUD while a user performs a swipe or hold gesture.
 */
data class GestureHudState(
    val mode: LockedGestureMode = LockedGestureMode.NONE,
    val titleText: String = "",
    val subText: String = "",
    val progressFraction: Float = 0f, // 0.0f..1.0f
    val isBoostZone: Boolean = false,
    val thresholdReached: Boolean = false
)

/**
 * Custom Gesture Detection & Threshold Haptic Engine for the 8K Pro Video Player.
 * Captures vertical swipes (left half for brightness 2%..100%, right half for volume 0%..200% boost)
 * and horizontal swipes for seeking, firing hardware haptic feedback at defined thresholds.
 */
object VideoGestureHelper {

    // Defined thresholds for Brightness (2%..100%), Volume (0%..200%), and Seek (every 10,000ms)
    val BRIGHTNESS_THRESHOLDS = setOf(2, 50, 100)
    val VOLUME_THRESHOLDS = setOf(0, 50, 100, 150, 200)
    const val SEEK_HAPTIC_STEP_MS = 10_000L // Trigger haptic tick every 10 seconds of seek scrubbing
    private const val DIRECTION_LOCK_RATIO = 1.18f

    /**
     * Determines the locked gesture axis from initial drag vector and starting X coordinate.
     */
    fun resolveGestureMode(
        startX: Float,
        viewportWidth: Float,
        dragDx: Float,
        dragDy: Float,
        isLongPressSpeedActive: Boolean
    ): LockedGestureMode {
        if (isLongPressSpeedActive) return LockedGestureMode.DYNAMIC_SPEED_SLIDE
        val absX = abs(dragDx)
        val absY = abs(dragDy)
        return if (absX > absY * DIRECTION_LOCK_RATIO) {
            LockedGestureMode.HORIZONTAL_SEEK
        } else {
            if (startX < viewportWidth / 2f) {
                LockedGestureMode.VERTICAL_BRIGHTNESS
            } else {
                LockedGestureMode.VERTICAL_VOLUME
            }
        }
    }

    /**
     * Computes updated brightness (2%..100%) and returns a [HapticPulseType] if a threshold was crossed.
     */
    fun computeBrightnessStep(
        currentBrightness: Int,
        dragDy: Float,
        viewportHeight: Float
    ): Pair<Int, HapticPulseType?> {
        if (viewportHeight <= 0f) return currentBrightness to null
        val deltaPct = ((-dragDy / viewportHeight) * 135f).toInt()
        if (deltaPct == 0) return currentBrightness to null

        val next = (currentBrightness + deltaPct).coerceIn(2, 100)
        val pulse = detectThresholdCrossing(
            previous = currentBrightness,
            current = next,
            minBound = 2,
            maxBound = 100,
            midThresholds = setOf(50),
            boostThreshold = null
        )
        return next to pulse
    }

    /**
     * Computes updated volume (0%..200% Hardware LoudnessEnhancer) and returns a [HapticPulseType]
     * when crossing 0%, 50%, 100% (Hardware Boost transition), 150%, or 200% limits.
     */
    fun computeVolumeStep(
        currentVolume: Int,
        dragDy: Float,
        viewportHeight: Float
    ): Pair<Int, HapticPulseType?> {
        if (viewportHeight <= 0f) return currentVolume to null
        val deltaPct = ((-dragDy / viewportHeight) * 160f).toInt()
        if (deltaPct == 0) return currentVolume to null

        val next = (currentVolume + deltaPct).coerceIn(0, 200)
        val pulse = detectThresholdCrossing(
            previous = currentVolume,
            current = next,
            minBound = 0,
            maxBound = 200,
            midThresholds = setOf(50, 150),
            boostThreshold = 100
        )
        return next to pulse
    }

    /**
     * Computes updated seek position (0L..durationMs) and returns a [HapticPulseType]
     * whenever a 10-second seek step or video start/end boundary is crossed.
     */
    fun computeHorizontalSeekStep(
        currentPositionMs: Long,
        durationMs: Long,
        dragDx: Float,
        viewportWidth: Float
    ): Pair<Long, HapticPulseType?> {
        val safeDuration = durationMs.coerceAtLeast(1000L)
        if (viewportWidth <= 0f) return currentPositionMs to null

        // Full screen width swipe scrubs up to 90 seconds (or 50% of short clips)
        val maxScrubSpanMs = 90_000L.coerceAtMost((safeDuration * 0.75f).toLong().coerceAtLeast(15_000L))
        val deltaMs = ((dragDx / viewportWidth) * maxScrubSpanMs).toLong()
        if (deltaMs == 0L) return currentPositionMs to null

        val nextPos = (currentPositionMs + deltaMs).coerceIn(0L, safeDuration)
        val pulse = when {
            (nextPos == 0L && currentPositionMs > 0L) ||
                (nextPos == safeDuration && currentPositionMs < safeDuration) -> HapticPulseType.BOUNDARY_LIMIT
            (nextPos / SEEK_HAPTIC_STEP_MS) != (currentPositionMs / SEEK_HAPTIC_STEP_MS) -> HapticPulseType.STEP_TICK
            else -> null
        }
        return nextPos to pulse
    }

    /**
     * Computes dynamic long-press speed slide (0.25x..8.0x) and triggers haptic ticks at preset notches.
     */
    fun computeDynamicSpeedStep(
        currentSpeed: Float,
        dragDx: Float,
        viewportWidth: Float
    ): Pair<Float, HapticPulseType?> {
        if (viewportWidth <= 0f) return currentSpeed to null
        val deltaSpeed = (dragDx / viewportWidth) * 6.0f
        val nextSpeed = (currentSpeed + deltaSpeed).coerceIn(0.25f, 8.0f)

        val prevNotch = (currentSpeed * 2f).toInt()
        val nextNotch = (nextSpeed * 2f).toInt()
        val pulse = when {
            (nextSpeed == 0.25f && currentSpeed > 0.25f) ||
                (nextSpeed == 8.0f && currentSpeed < 8.0f) -> HapticPulseType.BOUNDARY_LIMIT
            prevNotch != nextNotch -> HapticPulseType.STEP_TICK
            else -> null
        }
        return nextSpeed to pulse
    }

    /**
     * Checks whether moving from [previous] to [current] hit or crossed a threshold value.
     */
    internal fun detectThresholdCrossing(
        previous: Int,
        current: Int,
        minBound: Int,
        maxBound: Int,
        midThresholds: Set<Int>,
        boostThreshold: Int?
    ): HapticPulseType? {
        if (previous == current) return null

        // Boundary limits (min or max)
        if ((current == minBound && previous > minBound) || (current == maxBound && previous < maxBound)) {
            return HapticPulseType.BOUNDARY_LIMIT
        }

        // Boost transition threshold (e.g. 100% volume before entering 101-200% boost)
        if (boostThreshold != null) {
            val crossedUp = previous < boostThreshold && current >= boostThreshold
            val crossedDown = previous > boostThreshold && current <= boostThreshold
            if (crossedUp || crossedDown) {
                return HapticPulseType.BOOST_THRESHOLD
            }
        }

        // Midpoint notches (e.g. 50%, 150%)
        for (threshold in midThresholds) {
            val crossedUp = previous < threshold && current >= threshold
            val crossedDown = previous > threshold && current <= threshold
            if (crossedUp || crossedDown) {
                return HapticPulseType.MIDPOINT_TICK
            }
        }

        return null
    }

    /**
     * Fires hardware haptic vibration feedback on the device using VibratorManager / Vibrator
     * and View haptic feedback constants.
     */
    fun triggerHapticPulse(
        context: Context,
        view: View? = null,
        pulseType: HapticPulseType = HapticPulseType.MIDPOINT_TICK
    ) {
        try {
            view?.performHapticFeedback(
                when (pulseType) {
                    HapticPulseType.STEP_TICK -> HapticFeedbackConstants.CLOCK_TICK
                    HapticPulseType.MIDPOINT_TICK -> HapticFeedbackConstants.VIRTUAL_KEY
                    HapticPulseType.BOOST_THRESHOLD -> HapticFeedbackConstants.LONG_PRESS
                    HapticPulseType.BOUNDARY_LIMIT -> HapticFeedbackConstants.LONG_PRESS
                }
            )
        } catch (_: Exception) {
        }

        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }

            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(pulseType.durationMs, pulseType.amplitude)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(pulseType.durationMs)
                }
            }
        } catch (_: Exception) {
        }
    }

    fun formatTimestamp(ms: Long): String {
        val totalSecs = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSecs / 3600
        val minutes = (totalSecs % 3600) / 60
        val seconds = totalSecs % 60
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}

/**
 * Reusable Compose modifier that attaches Hybrid Player's direction-locked gesture detector
 * (Vertical Brightness, Vertical 200% Volume Boost, Horizontal Seek, Double-Tap 10s Seek,
 * and Long-Press Dynamic Speed Slide) with threshold haptic feedback.
 */
fun Modifier.detectVideoPlayerGestures(
    context: Context,
    hostView: View?,
    isLocked: Boolean,
    isTouchInBlockedHud: (Float, Float) -> Boolean = { _, _ -> false },
    getBrightness: () -> Int,
    getVolume: () -> Int,
    getCurrentPositionMs: () -> Long,
    getDurationMs: () -> Long,
    getPlaybackSpeed: () -> Float,
    getIsLongPressSpeedActive: () -> Boolean = { false },
    onSingleTap: () -> Unit,
    onDoubleTapSeek: (deltaMs: Long, targetMs: Long) -> Unit,
    onBrightnessChanged: (newPercent: Int, hud: GestureHudState) -> Unit,
    onVolumeChanged: (newPercent: Int, hud: GestureHudState) -> Unit,
    onHorizontalSeekStarted: () -> Unit = {},
    onHorizontalSeekChanged: (newPositionMs: Long, hud: GestureHudState) -> Unit,
    onHorizontalSeekCommitted: (finalPositionMs: Long) -> Unit = {},
    onDynamicSpeedChanged: (newSpeed: Float, isActive: Boolean, hud: GestureHudState?) -> Unit,
    onGestureEnded: () -> Unit
): Modifier {
    return this.pointerInput(isLocked) {
        val pointerJob = kotlin.coroutines.coroutineContext[Job]
        val tapScope = CoroutineScope(SupervisorJob(pointerJob) + Dispatchers.Main.immediate)
        var pendingSingleTapJob: Job? = null
        var lastTapUpTimeMs = 0L
        var lastTapUpX = 0f
        var lastTapUpY = 0f

        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val dragTouchSlopPx = 14f * density
        val holdMaxJitterPx = 22f * density
        val doubleTapMaxSlopPx = 56f * density
        val longPressTimeoutMs = 240L
        val doubleTapWindowMs = 230L

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.isConsumed || isTouchInBlockedHud(down.position.x, down.position.y)) {
                return@awaitEachGesture
            }
            val downTimeMs = System.currentTimeMillis()
            val startTouchX = down.position.x
            val startTouchY = down.position.y
            var latestX = startTouchX
            var latestY = startTouchY

            if (isLocked) {
                var hadMultiTouch = false
                var moved = false
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.size >= 2) hadMultiTouch = true
                    if (pressed.isEmpty()) break
                    val p = pressed.first()
                    if (abs(p.position.x - startTouchX) > dragTouchSlopPx || abs(p.position.y - startTouchY) > dragTouchSlopPx) {
                        moved = true
                    }
                }
                if (!hadMultiTouch && !moved) {
                    onSingleTap()
                }
                return@awaitEachGesture
            }

            val seekOriginMs = getCurrentPositionMs()
            var latestSeekTargetMs = seekOriginMs
            val startBrightness = getBrightness()
            val startVolume = getVolume()
            val savedBaseSpeed = getPlaybackSpeed().coerceIn(0.25f, 8.0f)

            var activeMode = LockedGestureMode.NONE
            var speedSlideAnchorX = startTouchX
            var speedSlideBase = 2.0f
            var hadMultiTouch = false
            var consumedByChildControl = false
            var isPointerStillDown = true

            // Cancel any queued single-tap immediately if second finger tap begins inside double-tap window
            val isPotentialDoubleTap = (downTimeMs - lastTapUpTimeMs) <= doubleTapWindowMs &&
                abs(startTouchX - lastTapUpX) <= doubleTapMaxSlopPx * 3f &&
                abs(startTouchY - lastTapUpY) <= doubleTapMaxSlopPx * 3f
            if (isPotentialDoubleTap) {
                pendingSingleTapJob?.cancel()
                pendingSingleTapJob = null
            }

            try {
                while (isPointerStillDown) {
                    val waitMs = if (activeMode == LockedGestureMode.NONE) 32L else 120L
                    val event = withTimeoutOrNull(waitMs) {
                        awaitPointerEvent()
                    }

                    if (event != null) {
                        if (activeMode == LockedGestureMode.NONE && event.changes.any { it.isConsumed }) {
                            consumedByChildControl = true
                            pendingSingleTapJob?.cancel()
                            pendingSingleTapJob = null
                            isPointerStillDown = false
                            break
                        }
                        val pressedChanges = event.changes.filter { it.pressed }
                        if (pressedChanges.isEmpty()) {
                            isPointerStillDown = false
                            break
                        }
                        if (pressedChanges.size >= 2) {
                            hadMultiTouch = true
                            pendingSingleTapJob?.cancel()
                            pendingSingleTapJob = null
                            if (activeMode == LockedGestureMode.DYNAMIC_SPEED_SLIDE) {
                                onDynamicSpeedChanged(savedBaseSpeed, false, null)
                            } else if (activeMode == LockedGestureMode.HORIZONTAL_SEEK) {
                                onHorizontalSeekCommitted(latestSeekTargetMs)
                            }
                            activeMode = LockedGestureMode.NONE
                            onGestureEnded()
                            break
                        }

                        val primary = pressedChanges.first()
                        latestX = primary.position.x
                        latestY = primary.position.y
                    }

                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val totalDragDx = latestX - startTouchX
                    val totalDragDy = latestY - startTouchY
                    val absDx = abs(totalDragDx)
                    val absDy = abs(totalDragDy)
                    val elapsedMs = System.currentTimeMillis() - downTimeMs

                    if (activeMode == LockedGestureMode.NONE) {
                        // 1. Double-Tap-and-Hold (fast 180ms) OR Single Press-and-Hold triggers 2.0x -> 8.0x Dynamic Speed Speedometer
                        val effectiveHoldMs = if (isPotentialDoubleTap) minOf(180L, longPressTimeoutMs) else longPressTimeoutMs
                        if (elapsedMs >= effectiveHoldMs && absDx <= holdMaxJitterPx && absDy <= holdMaxJitterPx) {
                            pendingSingleTapJob?.cancel()
                            pendingSingleTapJob = null
                            activeMode = LockedGestureMode.DYNAMIC_SPEED_SLIDE
                            speedSlideAnchorX = latestX
                            speedSlideBase = if (savedBaseSpeed >= 1.95f) {
                                (savedBaseSpeed + 1.0f).coerceIn(2.0f, 4.0f)
                            } else {
                                2.0f
                            }
                            VideoGestureHelper.triggerHapticPulse(context, hostView, HapticPulseType.BOOST_THRESHOLD)
                            val speedFraction = ((speedSlideBase - 0.25f) / (8.0f - 0.25f)).coerceIn(0f, 1f)
                            onDynamicSpeedChanged(
                                speedSlideBase,
                                true,
                                GestureHudState(
                                    mode = LockedGestureMode.DYNAMIC_SPEED_SLIDE,
                                    titleText = String.format(Locale.US, "%.2fx", speedSlideBase),
                                    subText = "Slide ← 0.25x – 8.0x →",
                                    progressFraction = speedFraction,
                                    thresholdReached = true
                                )
                            )
                            event?.changes?.forEach { it.consume() }
                            continue
                        }

                        // 2. Drag locks into Horizontal Seek or Vertical Brightness / Volume
                        if (absDx > dragTouchSlopPx || absDy > dragTouchSlopPx) {
                            pendingSingleTapJob?.cancel()
                            pendingSingleTapJob = null
                            activeMode = VideoGestureHelper.resolveGestureMode(
                                startX = startTouchX,
                                viewportWidth = w,
                                dragDx = totalDragDx,
                                dragDy = totalDragDy,
                                isLongPressSpeedActive = false
                            )
                            if (activeMode == LockedGestureMode.HORIZONTAL_SEEK) {
                                onHorizontalSeekStarted()
                            }
                        }
                    }

                    if (activeMode != LockedGestureMode.NONE && event != null) {
                        event.changes.forEach { it.consume() }
                    }

                    when (activeMode) {
                        LockedGestureMode.VERTICAL_BRIGHTNESS -> {
                            if (event != null) {
                                val prev = getBrightness()
                                val deltaPct = ((-totalDragDy / h) * 130f).toInt()
                                val next = (startBrightness + deltaPct).coerceIn(2, 100)
                                val pulse = VideoGestureHelper.detectThresholdCrossing(
                                    previous = prev,
                                    current = next,
                                    minBound = 2,
                                    maxBound = 100,
                                    midThresholds = setOf(50),
                                    boostThreshold = null
                                )
                                if (pulse != null) {
                                    VideoGestureHelper.triggerHapticPulse(context, hostView, pulse)
                                }
                                onBrightnessChanged(
                                    next,
                                    GestureHudState(
                                        mode = LockedGestureMode.VERTICAL_BRIGHTNESS,
                                        titleText = "Brightness $next%",
                                        subText = "Slide Up / Down",
                                        progressFraction = (next / 100f).coerceIn(0.02f, 1f),
                                        thresholdReached = next in VideoGestureHelper.BRIGHTNESS_THRESHOLDS
                                    )
                                )
                            }
                        }

                        LockedGestureMode.VERTICAL_VOLUME -> {
                            if (event != null) {
                                val prev = getVolume()
                                val deltaPct = ((-totalDragDy / h) * 165f).toInt()
                                val next = (startVolume + deltaPct).coerceIn(0, 200)
                                val pulse = VideoGestureHelper.detectThresholdCrossing(
                                    previous = prev,
                                    current = next,
                                    minBound = 0,
                                    maxBound = 200,
                                    midThresholds = setOf(50, 150),
                                    boostThreshold = 100
                                )
                                if (pulse != null) {
                                    VideoGestureHelper.triggerHapticPulse(context, hostView, pulse)
                                }
                                val isBoost = next > 100
                                onVolumeChanged(
                                    next,
                                    GestureHudState(
                                        mode = LockedGestureMode.VERTICAL_VOLUME,
                                        titleText = "Volume $next%",
                                        subText = if (isBoost) "200% Boost Active" else "Slide Up / Down",
                                        progressFraction = (next / 200f).coerceIn(0f, 1f),
                                        isBoostZone = isBoost,
                                        thresholdReached = next in VideoGestureHelper.VOLUME_THRESHOLDS
                                    )
                                )
                            }
                        }

                        LockedGestureMode.HORIZONTAL_SEEK -> {
                            if (event != null) {
                                val prevPos = latestSeekTargetMs
                                val total = getDurationMs().coerceAtLeast(1000L)
                                val maxScrubSpanMs = 150_000L.coerceAtMost((total * 0.85f).toLong().coerceAtLeast(20_000L))
                                val deltaMs = ((totalDragDx / w) * maxScrubSpanMs).toLong()
                                val nextPos = (seekOriginMs + deltaMs).coerceIn(0L, total)
                                latestSeekTargetMs = nextPos
                                val pulse = when {
                                    (nextPos == 0L && prevPos > 0L) ||
                                        (nextPos == total && prevPos < total) -> HapticPulseType.BOUNDARY_LIMIT
                                    (nextPos / VideoGestureHelper.SEEK_HAPTIC_STEP_MS) != (prevPos / VideoGestureHelper.SEEK_HAPTIC_STEP_MS) -> HapticPulseType.STEP_TICK
                                    else -> null
                                }
                                if (pulse != null) {
                                    VideoGestureHelper.triggerHapticPulse(context, hostView, pulse)
                                }
                                val diffMs = nextPos - seekOriginMs
                                val sign = if (diffMs >= 0) "+" else "-"
                                val absMs = abs(diffMs)
                                val diffSec = absMs / 1000L
                                val diffTenth = (absMs % 1000L) / 100L
                                val diffFormatted = String.format(Locale.US, "%s%02d:%02d.%1ds", sign, diffSec / 60, diffSec % 60, diffTenth)
                                onHorizontalSeekChanged(
                                    nextPos,
                                    GestureHudState(
                                        mode = LockedGestureMode.HORIZONTAL_SEEK,
                                        titleText = "${VideoGestureHelper.formatTimestamp(nextPos)} / ${VideoGestureHelper.formatTimestamp(total)}",
                                        subText = diffFormatted,
                                        progressFraction = (nextPos.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                        thresholdReached = pulse != null
                                    )
                                )
                            }
                        }

                        LockedGestureMode.DYNAMIC_SPEED_SLIDE -> {
                            if (event != null) {
                                val prevSpd = getPlaybackSpeed()
                                val slideDx = latestX - speedSlideAnchorX
                                val rawSpd = if (slideDx >= 0f) {
                                    val rightSpan = (w * 0.42f).coerceAtLeast(80f)
                                    speedSlideBase + (slideDx / rightSpan) * (8.0f - speedSlideBase)
                                } else {
                                    val leftSpan = (w * 0.32f).coerceAtLeast(60f)
                                    speedSlideBase + (slideDx / leftSpan) * (speedSlideBase - 0.25f)
                                }
                                val nextSpd = (Math.round(rawSpd * 20f) / 20f).coerceIn(0.25f, 8.0f)
                                val pulse = if ((prevSpd * 4f).toInt() != (nextSpd * 4f).toInt()) HapticPulseType.STEP_TICK else null
                                if (pulse != null) {
                                    VideoGestureHelper.triggerHapticPulse(context, hostView, pulse)
                                }
                                val speedFraction = ((nextSpd - 0.25f) / (8.0f - 0.25f)).coerceIn(0f, 1f)
                                val speedTier = when {
                                    nextSpd >= 6.0f -> "ULTRA TURBO ${String.format(Locale.US, "%.1fx", nextSpd)}"
                                    nextSpd >= 3.5f -> "SUPER FAST ${String.format(Locale.US, "%.1fx", nextSpd)}"
                                    nextSpd >= 1.75f -> "FAST FORWARD ${String.format(Locale.US, "%.2fx", nextSpd)}"
                                    nextSpd >= 0.95f -> "NORMAL SPEED ${String.format(Locale.US, "%.2fx", nextSpd)}"
                                    else -> "SLOW MOTION ${String.format(Locale.US, "%.2fx", nextSpd)}"
                                }
                                onDynamicSpeedChanged(
                                    nextSpd,
                                    true,
                                    GestureHudState(
                                        mode = LockedGestureMode.DYNAMIC_SPEED_SLIDE,
                                        titleText = String.format(Locale.US, "%.2fx", nextSpd),
                                        subText = speedTier,
                                        progressFraction = speedFraction,
                                        isBoostZone = nextSpd >= 2.0f,
                                        thresholdReached = pulse != null
                                    )
                                )
                            }
                        }

                        LockedGestureMode.NONE -> Unit
                    }
                }
            } finally {
                val upTimeMs = System.currentTimeMillis()
                val totalMove = kotlin.math.hypot((latestX - startTouchX).toDouble(), (latestY - startTouchY).toDouble()).toFloat()
                if (activeMode == LockedGestureMode.DYNAMIC_SPEED_SLIDE) {
                    VideoGestureHelper.triggerHapticPulse(context, hostView, HapticPulseType.STEP_TICK)
                    onDynamicSpeedChanged(savedBaseSpeed, false, null)
                } else if (activeMode == LockedGestureMode.HORIZONTAL_SEEK) {
                    onHorizontalSeekCommitted(latestSeekTargetMs)
                } else if (activeMode == LockedGestureMode.NONE && !consumedByChildControl && !hadMultiTouch && totalMove <= dragTouchSlopPx && (upTimeMs - downTimeMs) < longPressTimeoutMs) {
                    // Clean tap recognition with zero conflict against long-press or pinch!
                    if (isPotentialDoubleTap) {
                        lastTapUpTimeMs = 0L
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val delta = if (latestX < w / 2f) -10_000L else 10_000L
                        val dur = getDurationMs().coerceAtLeast(1L)
                        val target = (getCurrentPositionMs() + delta).coerceIn(0L, dur)
                        VideoGestureHelper.triggerHapticPulse(context, hostView, HapticPulseType.STEP_TICK)
                        onDoubleTapSeek(delta, target)
                    } else {
                        lastTapUpTimeMs = upTimeMs
                        lastTapUpX = latestX
                        lastTapUpY = latestY
                        pendingSingleTapJob?.cancel()
                        pendingSingleTapJob = tapScope.launch {
                            delay(doubleTapWindowMs)
                            onSingleTap()
                        }
                    }
                }
                if (activeMode != LockedGestureMode.NONE) {
                    onGestureEnded()
                }
            }
        }
    }
}

/**
 * HUD Overlay displaying Slim Top Speed Capsule, Seek Scrubbing Pill,
 * and Brightness/Volume Level Cards aligned with [accentColor].
 */
@Composable
fun VideoGestureHudOverlay(
    hudState: GestureHudState?,
    modifier: Modifier = Modifier,
    accentColor: Color = HybridEmerald,
    pureWhiteGlass: Boolean = false
) {
    AnimatedVisibility(
        visible = hudState != null && hudState.mode != LockedGestureMode.NONE,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val state = hudState ?: return@AnimatedVisibility

        when (state.mode) {
            LockedGestureMode.DYNAMIC_SPEED_SLIDE -> {
                LinearSpeedCapsuleHud(state = state, themeAccent = accentColor, pureWhiteGlass = pureWhiteGlass)
            }
            LockedGestureMode.HORIZONTAL_SEEK -> {
                SeekScrubHud(state = state, accentColor = accentColor, pureWhiteGlass = pureWhiteGlass)
            }
            else -> {
                StandardLevelHud(state = state, accentColor = accentColor, pureWhiteGlass = pureWhiteGlass)
            }
        }
    }
}

/**
 * Slim, non-intrusive 0.25x - 8.0x Linear Speed Bar Header for the Speed Control Sheet.
 * Replaces the bulky dial gauge so controls remain clear and unobstructed.
 */
@Composable
fun LinearSpeedPrecisionHeader(
    speed: Float,
    themeAccent: Color,
    pureWhiteGlass: Boolean = false,
    modifier: Modifier = Modifier
) {
    val clamped = speed.coerceIn(0.25f, 8.0f)
    val fraction = ((clamped - 0.25f) / (8.0f - 0.25f)).coerceIn(0f, 1f)
    val activeAccent = if (pureWhiteGlass) {
        Color.White
    } else {
        when {
            fraction >= 0.70f -> Color(0xFFFF4D6D)
            fraction >= 0.42f -> Color(0xFFFFB300)
            fraction >= 0.22f -> themeAccent
            else -> Color(0xFF38BDF8)
        }
    }
    val animatedFraction by androidx.compose.animation.core.animateFloatAsState(
        targetValue = fraction,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.80f,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
        ),
        label = "linearSpeedFraction"
    )
    val tierLabel = when {
        clamped >= 6.0f -> "Ultra Turbo"
        clamped >= 3.5f -> "Super Fast"
        clamped >= 1.75f -> "Fast Forward"
        clamped >= 0.95f -> "Normal"
        else -> "Slow Motion"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (pureWhiteGlass) Color(0x28060A12) else Color(0xFF131B2C))
            .border(
                1.dp,
                if (pureWhiteGlass) Color.White.copy(alpha = 0.36f) else activeAccent.copy(alpha = 0.35f),
                RoundedCornerShape(16.dp)
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.FastForward,
                    contentDescription = null,
                    tint = activeAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = tierLabel,
                    color = if (pureWhiteGlass) Color.White.copy(alpha = 0.92f) else activeAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Text(
                text = String.format(Locale.US, "%.2fx", clamped),
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = Color(0x28FFFFFF),
                size = Size(w, h),
                cornerRadius = CornerRadius(h / 2f)
            )
            val fillW = (w * animatedFraction).coerceIn(h, w)
            drawRoundRect(
                brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                    if (pureWhiteGlass) {
                        listOf(Color.White.copy(alpha = 0.72f), Color.White)
                    } else {
                        listOf(Color(0xFF38BDF8), themeAccent, activeAccent)
                    }
                ),
                size = Size(fillW, h),
                cornerRadius = CornerRadius(h / 2f)
            )
            drawCircle(
                color = Color.White,
                radius = 5.5.dp.toPx(),
                center = Offset(fillW.coerceIn(5.5.dp.toPx(), (w - 5.5.dp.toPx()).coerceAtLeast(5.5.dp.toPx())), h / 2f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("0.25x", color = Color.White.copy(alpha = 0.62f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text("1.0x", color = Color.White.copy(alpha = 0.78f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text("2.0x", color = if (pureWhiteGlass) Color.White else themeAccent, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold)
            Text("4.0x", color = if (pureWhiteGlass) Color.White.copy(alpha = 0.85f) else Color(0xFFFFB300), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text("8.0x", color = if (pureWhiteGlass) Color.White.copy(alpha = 0.85f) else Color(0xFFFF4D6D), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Slim Top-Floating Capsule for Hold-and-Slide Dynamic Speed (0.25x - 8.0x).
 * Leaves the video picture completely unobstructed while clearly showing active playback speed.
 */
@Composable
fun LinearSpeedCapsuleHud(
    state: GestureHudState,
    themeAccent: Color,
    pureWhiteGlass: Boolean = false
) {
    val activeAccent = if (pureWhiteGlass) {
        Color.White
    } else {
        when {
            state.progressFraction >= 0.70f -> Color(0xFFFF4D6D)
            state.progressFraction >= 0.42f -> Color(0xFFFFB300)
            state.progressFraction >= 0.22f -> themeAccent
            else -> Color(0xFF38BDF8)
        }
    }
    val animatedFraction by androidx.compose.animation.core.animateFloatAsState(
        targetValue = state.progressFraction.coerceIn(0f, 1f),
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.80f,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
        ),
        label = "capsuleSpeedFraction"
    )

    Column(
        modifier = Modifier
            .widthIn(min = 216.dp, max = 276.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (pureWhiteGlass) Color(0x52060A12) else Color(0x6E080D18))
            .border(
                1.2.dp,
                if (pureWhiteGlass) Color.White.copy(alpha = 0.68f) else activeAccent.copy(alpha = 0.78f),
                RoundedCornerShape(20.dp)
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.FastForward,
                contentDescription = null,
                tint = activeAccent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = state.titleText,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = state.subText.ifBlank { "Slide ← 0.25x – 8.0x →" },
                color = if (pureWhiteGlass) Color.White.copy(alpha = 0.86f) else activeAccent,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.5.dp)
        ) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = Color(0x28FFFFFF),
                size = Size(w, h),
                cornerRadius = CornerRadius(h / 2f)
            )
            val fillW = (w * animatedFraction.coerceIn(0.03f, 1f))
            drawRoundRect(
                brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                    if (pureWhiteGlass) {
                        listOf(Color.White.copy(alpha = 0.72f), Color.White)
                    } else {
                        listOf(Color(0xFF38BDF8), themeAccent, activeAccent)
                    }
                ),
                size = Size(fillW, h),
                cornerRadius = CornerRadius(h / 2f)
            )
        }
    }
}

/**
 * Clean Seek Scrubbing HUD card displaying +/- seconds & tenths, target/total duration,
 * and an accent-tinted precision scrubber bar.
 */
@Composable
private fun SeekScrubHud(
    state: GestureHudState,
    accentColor: Color,
    pureWhiteGlass: Boolean = false
) {
    val tintColor = if (pureWhiteGlass) Color.White else accentColor
    Column(
        modifier = Modifier
            .widthIn(min = 236.dp, max = 290.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (pureWhiteGlass) Color(0x52060A12) else Color(0x680A0F1A))
            .border(
                if (pureWhiteGlass) 1.2.dp else 1.4.dp,
                tintColor.copy(alpha = if (pureWhiteGlass) 0.68f else 0.72f),
                RoundedCornerShape(22.dp)
            )
            .padding(horizontal = 22.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            val isForward = !state.subText.startsWith("-")
            Icon(
                imageVector = if (isForward) Icons.Default.FastForward else Icons.Default.FastRewind,
                contentDescription = null,
                tint = tintColor,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = state.subText,
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = state.titleText,
            color = Color.White.copy(alpha = 0.84f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(12.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val barWidth = size.width
            val barHeight = size.height

            drawRoundRect(
                color = Color(0x30FFFFFF),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barHeight / 2f)
            )

            val fillW = (barWidth * state.progressFraction.coerceIn(0f, 1f))
            drawRoundRect(
                color = tintColor,
                size = Size(fillW, barHeight),
                cornerRadius = CornerRadius(barHeight / 2f)
            )
        }
    }
}

/**
 * Clean Level HUD for Brightness & Volume (aligned with [accentColor] & Gold boost zone).
 */
@Composable
private fun StandardLevelHud(
    state: GestureHudState,
    accentColor: Color,
    pureWhiteGlass: Boolean = false
) {
    val activeCol = when {
        pureWhiteGlass -> Color.White
        state.isBoostZone -> Color(0xFFFFB300)
        state.mode == LockedGestureMode.VERTICAL_BRIGHTNESS -> Color(0xFFFFD54F)
        else -> accentColor
    }
    val icon = when (state.mode) {
        LockedGestureMode.VERTICAL_BRIGHTNESS -> Icons.Default.BrightnessHigh
        LockedGestureMode.VERTICAL_VOLUME -> {
            if (state.progressFraction <= 0.005f) Icons.AutoMirrored.Filled.VolumeMute
            else Icons.AutoMirrored.Filled.VolumeUp
        }
        else -> Icons.Default.Info
    }

    Column(
        modifier = Modifier
            .widthIn(min = 216.dp, max = 266.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (pureWhiteGlass) Color(0x52060A12) else Color(0x680A0F1A))
            .border(
                if (pureWhiteGlass) 1.2.dp else 1.4.dp,
                activeCol.copy(alpha = 0.68f),
                RoundedCornerShape(22.dp)
            )
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = state.titleText,
                tint = activeCol,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = state.titleText,
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = state.subText,
            color = activeCol.copy(alpha = 0.9f),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(10.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val barWidth = size.width
            val barHeight = size.height

            drawRoundRect(
                color = Color(0x30FFFFFF),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barHeight / 2f)
            )

            val fillW = (barWidth * state.progressFraction.coerceIn(0f, 1f))
            drawRoundRect(
                color = activeCol,
                size = Size(fillW, barHeight),
                cornerRadius = CornerRadius(barHeight / 2f)
            )

            val midX = barWidth * 0.5f
            drawLine(
                color = Color.White.copy(alpha = 0.85f),
                start = Offset(midX, 0f),
                end = Offset(midX, barHeight),
                strokeWidth = 2.dp.toPx()
            )
        }
    }
}

