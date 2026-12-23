package com.example.helpers

import kotlin.math.abs
import kotlin.math.max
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

private enum class ShakePeakSource {
    NONE,
    LINEAR_ACCEL,
    GYRO_TWIST
}

/**
 * Next-Gen Orientation-Agnostic Multi-IMU Shake & Panic-Lock Engine.
 *
 * Supports:
 * - Hardware-fused `TYPE_LINEAR_ACCELERATION` (zero gravity-lag on tilted/curved phones)
 * - Fallback 3D `TYPE_ACCELEROMETER` with Gravity-Norm + 3D Jerk rotation immunity (ignores slow pickups/tilts)
 * - `TYPE_GYROSCOPE` wrist-twist & tilt-snap fusion with continuous-swivel/chair-turn filtering
 * - `TYPE_PROXIMITY` Pocket-Shield mode (prevents walking/running pocket false skips while keeping firm shakes responsive)
 *
 * Three clean sensitivity profiles (`Low`, `Normal`, `High`):
 * - `Low` (also maps legacy `"Firm"`): `16.0 m/s²` (`5.8 rad/s` gyro twist), requires **3 crisp shakes**.
 * - `Normal`: `11.5 m/s²` (`4.35 rad/s` gyro twist), requires **2 crisp shakes**.
 * - `High`: `8.8 m/s²` (`3.55 rad/s` gyro twist), requires **2 crisp flicks**.
 */
class ShakeDetectorEngine {

    private val gravity = FloatArray(3)
    private var gravityInitialized = false
    private var lastSampleTimestampMs = 0L

    private var prevRawX = 0f
    private var prevRawY = 0f
    private var prevRawZ = 0f
    private var hasPrevRaw = false

    private var currentShakeCount = 0
    private var lastShakePeakTimestampMs = 0L
    private var lastPeakSource = ShakePeakSource.NONE
    private var lastPeakUnitX = 0f
    private var lastPeakUnitY = 0f
    private var lastPeakUnitZ = 0f
    private var valleySeenSinceLastPeak = false
    private var lastTriggerTimestampMs = 0L

    // Gyroscope wrist-twist / tilt-snap & swivel-turn guard state
    private var lastGyroActivityMs = 0L
    private var lastGyroSpeed = 0f
    private var lastGyroPeakUnitX = 0f
    private var lastGyroPeakUnitY = 0f
    private var lastGyroPeakUnitZ = 0f
    private var gyroValleySeenSinceLastPeak = false
    private var prevGyroUnitX = 0f
    private var prevGyroUnitY = 0f
    private var prevGyroUnitZ = 0f
    private var hasPrevGyroVec = false
    private var lastGyroContinuousSampleMs = 0L
    private var sustainedGyroTurnCount = 0

    // Hysteresis-based walking/jogging & engine-buzz rejection (50Hz - 200Hz safe)
    private var prevSampleUnitX = 0f
    private var prevSampleUnitY = 0f
    private var prevSampleUnitZ = 0f
    private var hasPrevSampleVector = false
    private var lastPolarityFlipMs = 0L
    private var rapidBuzzFlipCount = 0
    private var inBounceCycle = false
    private var sustainedBounceCount = 0
    private var lastCalmTimestampMs = 0L
    private var guardLockoutUntilMs = 0L

    fun reset() {
        gravity[0] = 0f
        gravity[1] = 0f
        gravity[2] = 0f
        gravityInitialized = false
        lastSampleTimestampMs = 0L
        prevRawX = 0f
        prevRawY = 0f
        prevRawZ = 0f
        hasPrevRaw = false
        clearShakeChain()
        lastGyroActivityMs = 0L
        lastGyroSpeed = 0f
        prevGyroUnitX = 0f
        prevGyroUnitY = 0f
        prevGyroUnitZ = 0f
        hasPrevGyroVec = false
        lastGyroContinuousSampleMs = 0L
        sustainedGyroTurnCount = 0
        prevSampleUnitX = 0f
        prevSampleUnitY = 0f
        prevSampleUnitZ = 0f
        hasPrevSampleVector = false
        lastPolarityFlipMs = 0L
        rapidBuzzFlipCount = 0
        inBounceCycle = false
        sustainedBounceCount = 0
        lastCalmTimestampMs = 0L
        guardLockoutUntilMs = 0L
    }

    private fun clearShakeChain() {
        currentShakeCount = 0
        lastShakePeakTimestampMs = 0L
        lastPeakSource = ShakePeakSource.NONE
        lastPeakUnitX = 0f
        lastPeakUnitY = 0f
        lastPeakUnitZ = 0f
        valleySeenSinceLastPeak = false
        lastGyroPeakUnitX = 0f
        lastGyroPeakUnitY = 0f
        lastGyroPeakUnitZ = 0f
        gyroValleySeenSinceLastPeak = false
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
            "High" -> 8.8f
            "Low" -> 16.0f
            else -> 11.5f
        }
    }

    fun gyroThresholdForSensitivity(sensitivity: String): Float {
        return when (normalizeSensitivity(sensitivity)) {
            "High" -> 3.55f
            "Low" -> 5.8f
            else -> 4.35f
        }
    }

    fun requiredShakesForSensitivity(sensitivity: String): Int {
        return when (normalizeSensitivity(sensitivity)) {
            "Low" -> 3
            else -> 2
        }
    }

    fun processGyroSample(
        gyroX: Float,
        gyroY: Float,
        gyroZ: Float,
        timestampMs: Long,
        sensitivity: String,
        doubleShakeEnabled: Boolean,
        vaultPanicActive: Boolean,
        isPocketProtected: Boolean = false
    ): ShakeDetectionEvent {
        if (!doubleShakeEnabled && !vaultPanicActive) {
            clearShakeChain()
            return ShakeDetectionEvent.NONE
        }

        if (currentShakeCount > 0 && lastShakePeakTimestampMs > 0L && (timestampMs - lastShakePeakTimestampMs) > 1250L) {
            clearShakeChain()
        }

        val angularSpeed = sqrt(gyroX * gyroX + gyroY * gyroY + gyroZ * gyroZ)
        val invG = 1f / angularSpeed.coerceAtLeast(0.001f)
        val gx = gyroX * invG
        val gy = gyroY * invG
        val gz = gyroZ * invG

        // Filter out slow continuous turns (swivel chair / car turn / long tilt)
        if (angularSpeed >= 2.0f) {
            if (hasPrevGyroVec && (timestampMs - lastGyroContinuousSampleMs) in 12L..120L) {
                val turnContinuity = prevGyroUnitX * gx + prevGyroUnitY * gy + prevGyroUnitZ * gz
                if (turnContinuity > 0.85f) {
                    sustainedGyroTurnCount++
                } else if (turnContinuity < 0.35f) {
                    sustainedGyroTurnCount = 0
                }
            } else {
                sustainedGyroTurnCount = 0
            }
            prevGyroUnitX = gx
            prevGyroUnitY = gy
            prevGyroUnitZ = gz
            hasPrevGyroVec = true
            lastGyroContinuousSampleMs = timestampMs
        } else {
            hasPrevGyroVec = false
            sustainedGyroTurnCount = 0
        }

        val isSmoothSustainedTurn = sustainedGyroTurnCount >= 6
        if (angularSpeed >= 2.6f && !isSmoothSustainedTurn) {
            lastGyroActivityMs = timestampMs
            lastGyroSpeed = angularSpeed
        }

        val normalizedLevel = normalizeSensitivity(sensitivity)
        val pocketFactor = if (isPocketProtected) 1.18f else 1.0f
        val gyroThreshold = gyroThresholdForSensitivity(normalizedLevel) * pocketFactor
        val requiredShakes = requiredShakesForSensitivity(normalizedLevel)

        if (vaultPanicActive &&
            !isSmoothSustainedTurn &&
            angularSpeed >= gyroThreshold * 1.25f &&
            (lastTriggerTimestampMs == 0L || (timestampMs - lastTriggerTimestampMs) > 1000L)
        ) {
            lastTriggerTimestampMs = timestampMs
            clearShakeChain()
            return ShakeDetectionEvent.PANIC_SHAKE_LOCK
        }

        if (!doubleShakeEnabled || isSmoothSustainedTurn) {
            return ShakeDetectionEvent.NONE
        }

        if (lastTriggerTimestampMs > 0L && (timestampMs - lastTriggerTimestampMs) < 1100L) {
            return ShakeDetectionEvent.NONE
        }

        if (timestampMs < guardLockoutUntilMs) {
            clearShakeChain()
            return ShakeDetectionEvent.NONE
        }

        if (currentShakeCount == 0) {
            if (angularSpeed >= gyroThreshold) {
                recordGyroPeak(1, timestampMs, gyroX, gyroY, gyroZ)
                return ShakeDetectionEvent.FIRST_SHAKE_ARMED
            }
            return ShakeDetectionEvent.NONE
        }

        val gap = timestampMs - lastShakePeakTimestampMs
        if (angularSpeed < gyroThreshold * 0.42f) {
            gyroValleySeenSinceLastPeak = true
        }

        // Prevent double-counting the exact same linear stroke as a second gyro stroke
        val minGapMs = if (lastPeakSource == ShakePeakSource.LINEAR_ACCEL) 195L else 140L
        if (gap >= minGapMs && angularSpeed >= gyroThreshold) {
            val gyroDot = if (lastGyroPeakUnitX != 0f || lastGyroPeakUnitY != 0f || lastGyroPeakUnitZ != 0f) {
                lastGyroPeakUnitX * gx + lastGyroPeakUnitY * gy + lastGyroPeakUnitZ * gz
            } else {
                0f
            }
            if (gyroValleySeenSinceLastPeak || gyroDot < -0.22f || lastPeakSource == ShakePeakSource.LINEAR_ACCEL) {
                val nextCount = currentShakeCount + 1
                if (nextCount >= requiredShakes) {
                    clearShakeChain()
                    sustainedBounceCount = 0
                    lastTriggerTimestampMs = timestampMs
                    return ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED
                } else {
                    recordGyroPeak(nextCount, timestampMs, gyroX, gyroY, gyroZ)
                    return ShakeDetectionEvent.FIRST_SHAKE_ARMED
                }
            }
        }

        return ShakeDetectionEvent.NONE
    }

    /**
     * Direct processing path for hardware-fused `Sensor.TYPE_LINEAR_ACCELERATION` (gravity already stripped by DSP).
     */
    fun processLinearAccelSample(
        lx: Float,
        ly: Float,
        lz: Float,
        timestampMs: Long,
        sensitivity: String,
        doubleShakeEnabled: Boolean,
        vaultPanicActive: Boolean,
        isPocketProtected: Boolean = false
    ): ShakeDetectionEvent {
        if (!doubleShakeEnabled && !vaultPanicActive) {
            clearShakeChain()
            return ShakeDetectionEvent.NONE
        }
        return evaluateLinearSignal(
            lx = lx,
            ly = ly,
            lz = lz,
            timestampMs = timestampMs,
            sensitivity = sensitivity,
            doubleShakeEnabled = doubleShakeEnabled,
            vaultPanicActive = vaultPanicActive,
            isPocketProtected = isPocketProtected
        )
    }

    /**
     * Orientation-agnostic 3D `Sensor.TYPE_ACCELEROMETER` path with Gravity-Norm + 3D Jerk rotation immunity.
     */
    fun processSample(
        rawX: Float,
        rawY: Float,
        rawZ: Float,
        timestampMs: Long,
        sensitivity: String,
        doubleShakeEnabled: Boolean,
        vaultPanicActive: Boolean,
        isPocketProtected: Boolean = false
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
            prevRawX = rawX
            prevRawY = rawY
            prevRawZ = rawZ
            hasPrevRaw = true
            lastSampleTimestampMs = timestampMs
            lastCalmTimestampMs = timestampMs
            return ShakeDetectionEvent.NONE
        }

        val dtMs = if (lastSampleTimestampMs > 0L && timestampMs > lastSampleTimestampMs) {
            (timestampMs - lastSampleTimestampMs).coerceIn(5L, 250L)
        } else {
            20L
        }
        lastSampleTimestampMs = timestampMs

        val rawNorm = sqrt(rawX * rawX + rawY * rawY + rawZ * rawZ)
        val rawJerk = if (hasPrevRaw) {
            val jx = rawX - prevRawX
            val jy = rawY - prevRawY
            val jz = rawZ - prevRawZ
            sqrt(jx * jx + jy * jy + jz * jz) / (dtMs.toFloat() / 1000f)
        } else {
            0f
        }
        prevRawX = rawX
        prevRawY = rawY
        prevRawZ = rawZ
        hasPrevRaw = true

        val preDeltaX = rawX - gravity[0]
        val preDeltaY = rawY - gravity[1]
        val preDeltaZ = rawZ - gravity[2]
        val preDeltaMag = sqrt(preDeltaX * preDeltaX + preDeltaY * preDeltaY + preDeltaZ * preDeltaZ)

        val hasRecentGyroTwist = lastGyroActivityMs > 0L &&
            (timestampMs - lastGyroActivityMs) in 0L..250L &&
            lastGyroSpeed >= 3.6f

        // Smooth orientation changes / picking up the phone keep total vector norm near 1g (~9.81 m/s²).
        // Track gravity tightly during pure low-jerk rotation and prevent lag-induced false triggers.
        val isPureRotation = abs(rawNorm - 9.81f) < 1.6f && rawJerk < 95f
        val isActiveSpike = !isPureRotation && (preDeltaMag >= 6.5f || hasRecentGyroTwist)
        val tauMs = when {
            isPureRotation -> 60f
            isActiveSpike -> 2400f
            else -> 900f
        }
        val minAlpha = when {
            isPureRotation -> 0.25f
            isActiveSpike -> 0.92f
            else -> 0.75f
        }
        val alpha = (tauMs / (tauMs + dtMs.toFloat())).coerceIn(minAlpha, 0.985f)
        gravity[0] = alpha * gravity[0] + (1f - alpha) * rawX
        gravity[1] = alpha * gravity[1] + (1f - alpha) * rawY
        gravity[2] = alpha * gravity[2] + (1f - alpha) * rawZ

        val lx = rawX - gravity[0]
        val ly = rawY - gravity[1]
        val lz = rawZ - gravity[2]

        return evaluateLinearSignal(
            lx = lx,
            ly = ly,
            lz = lz,
            timestampMs = timestampMs,
            sensitivity = sensitivity,
            doubleShakeEnabled = doubleShakeEnabled,
            vaultPanicActive = vaultPanicActive,
            isPocketProtected = isPocketProtected,
            suppressPeakForPureRotation = isPureRotation
        )
    }

    private fun evaluateLinearSignal(
        lx: Float,
        ly: Float,
        lz: Float,
        timestampMs: Long,
        sensitivity: String,
        doubleShakeEnabled: Boolean,
        vaultPanicActive: Boolean,
        isPocketProtected: Boolean,
        suppressPeakForPureRotation: Boolean = false
    ): ShakeDetectionEvent {
        if (currentShakeCount > 0 && lastShakePeakTimestampMs > 0L && (timestampMs - lastShakePeakTimestampMs) > 1250L) {
            clearShakeChain()
        }

        if (suppressPeakForPureRotation) {
            return ShakeDetectionEvent.NONE
        }

        val linearMag = sqrt(lx * lx + ly * ly + lz * lz)

        val hasRecentGyroTwist = lastGyroActivityMs > 0L &&
            (timestampMs - lastGyroActivityMs) in 0L..250L &&
            lastGyroSpeed >= 3.6f

        val normalizedLevel = normalizeSensitivity(sensitivity)
        val baseThreshold = thresholdForSensitivity(normalizedLevel)
        val gyroAdjusted = if (hasRecentGyroTwist) baseThreshold * 0.70f else baseThreshold
        val threshold = gyroAdjusted * (if (isPocketProtected) 1.18f else 1.0f)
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

        // Cooldown right after a completed shake so trailing oscillations never double-skip
        if (lastTriggerTimestampMs > 0L && (timestampMs - lastTriggerTimestampMs) < 1100L) {
            return ShakeDetectionEvent.NONE
        }

        // 2. High-frequency buzz detector: rejects <66ms half-cycle engine/speaker/road chatter
        // while allowing ultra-fast intentional human wrist shakes (>= 70ms turnaround) across 50-200Hz phones.
        if (linearMag >= 4.2f) {
            val invS = 1f / linearMag.coerceAtLeast(0.001f)
            val sx = lx * invS
            val sy = ly * invS
            val sz = lz * invS
            if (hasPrevSampleVector) {
                val sampleDot = prevSampleUnitX * sx + prevSampleUnitY * sy + prevSampleUnitZ * sz
                if (sampleDot < -0.35f) {
                    val sinceFlip = timestampMs - lastPolarityFlipMs
                    if (lastPolarityFlipMs > 0L && sinceFlip in 10L..66L) {
                        rapidBuzzFlipCount++
                        if (rapidBuzzFlipCount >= 2) {
                            guardLockoutUntilMs = timestampMs + 750L
                            clearShakeChain()
                        }
                    } else if (sinceFlip > 240L) {
                        rapidBuzzFlipCount = 0
                    }
                    lastPolarityFlipMs = timestampMs
                }
            }
            prevSampleUnitX = sx
            prevSampleUnitY = sy
            prevSampleUnitZ = sz
            hasPrevSampleVector = true
        } else if (linearMag < 1.8f) {
            hasPrevSampleVector = false
            rapidBuzzFlipCount = 0
        }

        // 3. Hysteresis bounce cycle counter: catches continuous rhythmic walking/jogging in pocket
        val maxBounceCycles = if (isPocketProtected) 3 else 5
        if (linearMag < 1.8f) {
            if (timestampMs - lastCalmTimestampMs >= 280L) {
                sustainedBounceCount = 0
            }
            lastCalmTimestampMs = timestampMs
            inBounceCycle = false
        } else if (linearMag < 2.2f) {
            inBounceCycle = false
        } else if (!inBounceCycle && linearMag >= 4.2f) {
            inBounceCycle = true
            if (timestampMs - lastCalmTimestampMs > 280L) {
                sustainedBounceCount++
                if (sustainedBounceCount >= maxBounceCycles) {
                    guardLockoutUntilMs = timestampMs + 750L
                    clearShakeChain()
                }
            }
        }

        if (timestampMs < guardLockoutUntilMs) {
            clearShakeChain()
            return ShakeDetectionEvent.NONE
        }

        // 4. Clean 2x (Normal/High) or 3x (Low) Shake State Machine
        if (currentShakeCount == 0) {
            if (linearMag >= threshold) {
                recordShakePeak(1, timestampMs, lx, ly, lz)
                return ShakeDetectionEvent.FIRST_SHAKE_ARMED
            }
            return ShakeDetectionEvent.NONE
        }

        val gap = timestampMs - lastShakePeakTimestampMs
        if (linearMag < max(threshold * 0.44f, 4.2f)) {
            valleySeenSinceLastPeak = true
        }

        val minGapMs = if (lastPeakSource == ShakePeakSource.GYRO_TWIST) 195L else 135L
        if (gap >= minGapMs && linearMag >= threshold) {
            val invMag = 1f / linearMag.coerceAtLeast(0.001f)
            val ux = lx * invMag
            val uy = ly * invMag
            val uz = lz * invMag
            val dot = lastPeakUnitX * ux + lastPeakUnitY * uy + lastPeakUnitZ * uz
            if (valleySeenSinceLastPeak || dot < -0.18f || lastPeakSource == ShakePeakSource.GYRO_TWIST) {
                val nextCount = currentShakeCount + 1
                if (nextCount >= requiredShakes) {
                    clearShakeChain()
                    sustainedBounceCount = 0
                    lastTriggerTimestampMs = timestampMs
                    return ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED
                } else {
                    recordShakePeak(nextCount, timestampMs, lx, ly, lz)
                    return ShakeDetectionEvent.FIRST_SHAKE_ARMED
                }
            }
        }

        return ShakeDetectionEvent.NONE
    }

    private fun recordShakePeak(count: Int, timestampMs: Long, lx: Float, ly: Float, lz: Float) {
        val inv = 1f / sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(0.001f)
        currentShakeCount = count
        lastShakePeakTimestampMs = timestampMs
        lastPeakSource = ShakePeakSource.LINEAR_ACCEL
        lastPeakUnitX = lx * inv
        lastPeakUnitY = ly * inv
        lastPeakUnitZ = lz * inv
        valleySeenSinceLastPeak = false
    }

    private fun recordGyroPeak(count: Int, timestampMs: Long, gx: Float, gy: Float, gz: Float) {
        val inv = 1f / sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(0.001f)
        currentShakeCount = count
        lastShakePeakTimestampMs = timestampMs
        lastPeakSource = ShakePeakSource.GYRO_TWIST
        lastGyroPeakUnitX = gx * inv
        lastGyroPeakUnitY = gy * inv
        lastGyroPeakUnitZ = gz * inv
        gyroValleySeenSinceLastPeak = false
    }
}
