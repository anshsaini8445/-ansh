package com.example.helpers

import kotlin.math.abs
import kotlin.math.sqrt

enum class ShakeDetectionEvent {
    NONE,
    PANIC_SHAKE_LOCK,
    FIRST_SHAKE_ARMED,
    DOUBLE_SHAKE_TRIGGERED
}

enum class ShakeSkipAction(
    val id: String,
    val labelEn: String,
    val labelHi: String
) {
    NEXT("Next", "Next Song", "अगला गाना"),
    PREVIOUS("Previous", "Previous Song", "पिछला गाना"),
    SHUFFLE("Shuffle", "Shuffle Track", "शफ़ल गाना");

    companion object {
        fun fromId(raw: String?): ShakeSkipAction {
            return entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: NEXT
        }
    }
}

/**
 * Advanced Orientation-Agnostic 3D Accelerometer Multi-Jolt (2x / 3x) Shake & Panic-Lock DSP Engine.
 *
 * Sensitivity Profiles (`Low` -> `Normal` -> `High`):
 * - `Low` (also maps legacy `"Firm"`): Ultra-strict mode (`17.5 m/s²`, requires **3 crisp intentional shakes/jolts**)
 *   with maximum Anti-Pocket, Anti-Walking, Anti-Jogging, Anti-Running/Racing, and Anti-Bike-Vibration rejection.
 * - `Normal`: Balanced mode (`12.0 m/s²`, requires **2 crisp intentional shakes/jolts**).
 * - `High`: Fast response mode (`9.0 m/s²`, requires **2 crisp intentional shakes/jolts**).
 *
 * Locomotion & Pocket Mismatch Rejection Guards:
 * 1. Time-compensated 3D gravity isolation (`tauMs = 900ms / 1800ms`) works across all sensor rates and 3D angles.
 * 2. Bike & Engine Road-Chatter Rejection: High-frequency continuous vibration spikes (`< 125ms` interval or
 *    unbroken baseline rumble without calm intervals) are flagged and disarmed.
 * 3. Walking / Jogging / Sprinting / Racing & Pocket Mismatch Rejection:
 *    - Detects continuous rhythmic step cadence combined with pocket thigh-swing gravity pitch rotation
 *      and mid-stride non-zero valley energy (`minLinearSinceLastPeak >= 2.1f m/s²`).
 *    - Intentional hand shakes either reverse 3D direction (`dot < -0.18f` wrist whip) OR return to a genuine
 *      calm rest baseline (`minLinearSinceLastPeak < 2.1f m/s²`) between distinct jolts.
 */
class ShakeDetectorEngine {

    private val gravity = FloatArray(3)
    private var gravityInitialized = false
    private var lastSampleTimestampMs = 0L

    private var currentShakeCount = 0
    private var lastShakePeakTimestampMs = 0L
    private var lastPeakUnitX = 0f
    private var lastPeakUnitY = 0f
    private var lastPeakUnitZ = 0f
    private var valleySeenSinceLastPeak = false
    private var minLinearSinceLastPeak = Float.MAX_VALUE
    private var maxGravityShiftSinceLastPeak = 0f
    private var lastTriggerTimestampMs = 0L

    // Anti-Pocket / Walking / Jogging / Racing / Bike DSP state
    private var continuousCadenceCount = 0
    private var lastCadencePulseTimestampMs = 0L
    private var rapidBikeChatterCount = 0
    private var locomotionLockoutUntilMs = 0L
    private var lastCalmBaselineTimestampMs = 0L

    fun reset() {
        gravity[0] = 0f
        gravity[1] = 0f
        gravity[2] = 0f
        gravityInitialized = false
        lastSampleTimestampMs = 0L
        clearShakeChain()
        continuousCadenceCount = 0
        lastCadencePulseTimestampMs = 0L
        rapidBikeChatterCount = 0
        locomotionLockoutUntilMs = 0L
        lastCalmBaselineTimestampMs = 0L
    }

    private fun clearShakeChain() {
        currentShakeCount = 0
        lastShakePeakTimestampMs = 0L
        lastPeakUnitX = 0f
        lastPeakUnitY = 0f
        lastPeakUnitZ = 0f
        valleySeenSinceLastPeak = false
        minLinearSinceLastPeak = Float.MAX_VALUE
        maxGravityShiftSinceLastPeak = 0f
    }

    companion object {
        fun normalizeSensitivity(raw: String?): String {
            return when {
                raw.equals("Low", ignoreCase = true) || raw.equals("Firm", ignoreCase = true) -> "Low"
                raw.equals("High", ignoreCase = true) -> "High"
                else -> "Normal"
            }
        }
    }

    fun thresholdForSensitivity(sensitivity: String): Float {
        return when (normalizeSensitivity(sensitivity)) {
            "High" -> 9.0f
            "Low" -> 17.5f
            else -> 12.0f
        }
    }

    fun requiredShakesForSensitivity(sensitivity: String): Int {
        return when (normalizeSensitivity(sensitivity)) {
            "Low" -> 3
            else -> 2
        }
    }

    fun processSample(
        rawX: Float,
        rawY: Float,
        rawZ: Float,
        timestampMs: Long,
        sensitivity: String,
        doubleShakeEnabled: Boolean,
        vaultPanicActive: Boolean
    ): ShakeDetectionEvent {
        if (!doubleShakeEnabled && !vaultPanicActive) {
            clearShakeChain()
            return ShakeDetectionEvent.NONE
        }

        if (!gravityInitialized) {
            gravity[0] = rawX
            gravity[1] = rawY
            gravity[2] = rawZ
            gravityInitialized = true
            lastSampleTimestampMs = timestampMs
            lastCalmBaselineTimestampMs = timestampMs
            return ShakeDetectionEvent.NONE
        }

        val dtMs = if (lastSampleTimestampMs > 0L && timestampMs > lastSampleTimestampMs) {
            (timestampMs - lastSampleTimestampMs).coerceIn(5L, 250L)
        } else {
            20L
        }
        lastSampleTimestampMs = timestampMs

        val prevGx = gravity[0]
        val prevGy = gravity[1]
        val prevGz = gravity[2]

        val preDeltaX = rawX - prevGx
        val preDeltaY = rawY - prevGy
        val preDeltaZ = rawZ - prevGz
        val preDeltaMag = sqrt(preDeltaX * preDeltaX + preDeltaY * preDeltaY + preDeltaZ * preDeltaZ)

        // Slow gravity tracking (0.9s calm, 1.8s during spikes) so sharp shake impulses stay intact
        val tauMs = if (preDeltaMag >= 7.0f) 1800f else 900f
        val alpha = (tauMs / (tauMs + dtMs.toFloat())).coerceIn(0.75f, 0.985f)
        gravity[0] = alpha * prevGx + (1f - alpha) * rawX
        gravity[1] = alpha * prevGy + (1f - alpha) * rawY
        gravity[2] = alpha * prevGz + (1f - alpha) * rawZ

        val gShiftX = gravity[0] - prevGx
        val gShiftY = gravity[1] - prevGy
        val gShiftZ = gravity[2] - prevGz
        val gravityShiftMag = sqrt(gShiftX * gShiftX + gShiftY * gShiftY + gShiftZ * gShiftZ)

        val lx = rawX - gravity[0]
        val ly = rawY - gravity[1]
        val lz = rawZ - gravity[2]
        val linearMag = sqrt(lx * lx + ly * ly + lz * lz)

        val normalizedLevel = normalizeSensitivity(sensitivity)
        val threshold = thresholdForSensitivity(normalizedLevel)
        val requiredShakes = requiredShakesForSensitivity(normalizedLevel)

        // 1. Vault Emergency Panic Lock (single crisp intentional shake locks vault immediately)
        if (vaultPanicActive && linearMag >= threshold && (lastTriggerTimestampMs == 0L || (timestampMs - lastTriggerTimestampMs) > 1000L)) {
            lastTriggerTimestampMs = timestampMs
            clearShakeChain()
            return ShakeDetectionEvent.PANIC_SHAKE_LOCK
        }

        if (!doubleShakeEnabled) {
            return ShakeDetectionEvent.NONE
        }

        // Cooldown right after a completed multi-shake so bounce tails never double-skip
        if (lastTriggerTimestampMs > 0L && (timestampMs - lastTriggerTimestampMs) < 1100L) {
            return ShakeDetectionEvent.NONE
        }

        // Track calm baseline vs continuous locomotion / pocket bounce / bike vibration
        if (linearMag < 1.85f) {
            if (timestampMs - lastCalmBaselineTimestampMs >= 320L) {
                continuousCadenceCount = 0
                rapidBikeChatterCount = 0
            }
            lastCalmBaselineTimestampMs = timestampMs
        } else if (linearMag >= 3.6f) {
            val sinceLastPulse = if (lastCadencePulseTimestampMs > 0L) timestampMs - lastCadencePulseTimestampMs else 9999L
            if (sinceLastPulse in 15L..120L) {
                // High-frequency bike / vehicle road vibration chatter (< 120ms between spikes)
                lastCadencePulseTimestampMs = timestampMs
                rapidBikeChatterCount++
                if (rapidBikeChatterCount >= 2) {
                    locomotionLockoutUntilMs = timestampMs + 950L
                    clearShakeChain()
                    return ShakeDetectionEvent.NONE
                }
            } else if (sinceLastPulse in 145L..680L && (timestampMs - lastCalmBaselineTimestampMs) > 950L) {
                // Continuous walking / jogging / running / racing stride (> 950ms of unbroken motion without calm rest)
                continuousCadenceCount++
                lastCadencePulseTimestampMs = timestampMs
                if (continuousCadenceCount >= 4) {
                    locomotionLockoutUntilMs = timestampMs + 900L
                    clearShakeChain()
                    return ShakeDetectionEvent.NONE
                }
            } else if (sinceLastPulse > 1100L) {
                continuousCadenceCount = 1
                rapidBikeChatterCount = 0
                lastCadencePulseTimestampMs = timestampMs
            } else if (lastCadencePulseTimestampMs == 0L) {
                lastCadencePulseTimestampMs = timestampMs
            }
        }

        if (timestampMs < locomotionLockoutUntilMs) {
            clearShakeChain()
            return ShakeDetectionEvent.NONE
        }

        // Pocket-Mismatch Guard: detect gravity-aligned vertical footstrikes combined with pocket thigh-swing pitch
        val gMag = sqrt(gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2]).coerceAtLeast(0.001f)
        val verticalAlignment = if (linearMag > 0.001f) {
            abs((lx * gravity[0] + ly * gravity[1] + lz * gravity[2]) / (linearMag * gMag))
        } else {
            0f
        }
        val isPocketRunningFootstrike = verticalAlignment > 0.84f &&
            gravityShiftMag > 0.42f &&
            (timestampMs - lastCalmBaselineTimestampMs) > 260L

        if (isPocketRunningFootstrike) {
            clearShakeChain()
            return ShakeDetectionEvent.NONE
        }

        // First jolt in the 2x or 3x shake sequence
        if (currentShakeCount == 0) {
            if (linearMag >= threshold) {
                recordShakePeak(1, timestampMs, lx, ly, lz, linearMag)
                return ShakeDetectionEvent.FIRST_SHAKE_ARMED
            }
            return ShakeDetectionEvent.NONE
        }

        val gap = timestampMs - lastShakePeakTimestampMs
        val maxWindowMs = if (normalizedLevel == "Low") 880L else 950L
        if (gap > maxWindowMs) {
            clearShakeChain()
            if (linearMag >= threshold) {
                recordShakePeak(1, timestampMs, lx, ly, lz, linearMag)
                return ShakeDetectionEvent.FIRST_SHAKE_ARMED
            }
            return ShakeDetectionEvent.NONE
        }

        if (linearMag < minLinearSinceLastPeak) {
            minLinearSinceLastPeak = linearMag
        }
        if (gravityShiftMag > maxGravityShiftSinceLastPeak) {
            maxGravityShiftSinceLastPeak = gravityShiftMag
        }
        val valleyRatio = if (normalizedLevel == "Low") 0.48f else 0.62f
        if (linearMag < threshold * valleyRatio) {
            valleySeenSinceLastPeak = true
        }

        // Bike/vibration guard: reject ultra-rapid chatter spikes (< 125ms) that aren't human wrist swings
        if (gap in 35L..120L && linearMag >= threshold * 0.85f && !valleySeenSinceLastPeak) {
            rapidBikeChatterCount++
            if (rapidBikeChatterCount >= 3) {
                locomotionLockoutUntilMs = timestampMs + 950L
                clearShakeChain()
                return ShakeDetectionEvent.NONE
            }
        }

        val minGapMs = if (normalizedLevel == "Low") 140L else 135L
        if (gap >= minGapMs && linearMag >= threshold) {
            val invMag = 1f / linearMag.coerceAtLeast(0.001f)
            val ux = lx * invMag
            val uy = ly * invMag
            val uz = lz * invMag
            val dot = lastPeakUnitX * ux + lastPeakUnitY * uy + lastPeakUnitZ * uz

            val hasDirectionReversal = dot < (if (normalizedLevel == "Low") -0.22f else -0.18f)
            // Same-direction impacts (dot >= -0.18f) must pass through a genuine calm valley (< 2.1 m/s^2)
            // so mid-stride running/racing/bike bounces (where valley stays > 2.2 m/s^2) never false-trigger!
            val hasCleanCalmValley = valleySeenSinceLastPeak && minLinearSinceLastPeak < 2.15f
            val pocketMismatchDuringStride = !hasDirectionReversal &&
                maxGravityShiftSinceLastPeak > 0.55f &&
                minLinearSinceLastPeak >= 1.5f

            if ((hasDirectionReversal || hasCleanCalmValley) && !pocketMismatchDuringStride) {
                val nextCount = currentShakeCount + 1
                if (nextCount >= requiredShakes) {
                    clearShakeChain()
                    lastTriggerTimestampMs = timestampMs
                    return ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED
                } else {
                    recordShakePeak(nextCount, timestampMs, lx, ly, lz, linearMag)
                    return ShakeDetectionEvent.FIRST_SHAKE_ARMED
                }
            }
        }

        return ShakeDetectionEvent.NONE
    }

    private fun recordShakePeak(count: Int, timestampMs: Long, lx: Float, ly: Float, lz: Float, mag: Float) {
        val inv = 1f / mag.coerceAtLeast(0.001f)
        currentShakeCount = count
        lastShakePeakTimestampMs = timestampMs
        lastPeakUnitX = lx * inv
        lastPeakUnitY = ly * inv
        lastPeakUnitZ = lz * inv
        valleySeenSinceLastPeak = false
        minLinearSinceLastPeak = mag
        maxGravityShiftSinceLastPeak = 0f
    }
}
