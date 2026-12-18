package com.example.helpers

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
 * Advanced, orientation-agnostic 3D Accelerometer + Gyroscope Fusion Shake & Panic-Lock Engine.
 *
 * Three clean sensitivity profiles (`Low`, `Normal`, `High`):
 * - `Low` (also maps legacy `"Firm"`): `16.0 m/s²` (`5.6 rad/s` gyro twist), requires **3 crisp shakes** (pocket/bike/running safe).
 * - `Normal`: `11.5 m/s²` (`4.2 rad/s` gyro twist), requires **2 crisp shakes** (balanced daily mode, rejects walking).
 * - `High`: `8.8 m/s²` (`3.2 rad/s` gyro twist), requires **2 light shakes** (fast wrist flick).
 *
 * Combines 3D accelerometer gravity filtering with real-time Gyroscope wrist-twist detection so
 * rotating/tilting the phone sideways and snapping back upright ("tircha karke shake") triggers cleanly
 * while walking, pocket bounce, running, and high-frequency bike vibrations stay rejected.
 */
class ShakeDetectorEngine {

    private val gravity = FloatArray(3)
    private var gravityInitialized = false
    private var lastSampleTimestampMs = 0L

    private var currentShakeCount = 0
    private var lastShakePeakTimestampMs = 0L
    private var lastPeakSource = ShakePeakSource.NONE
    private var lastPeakUnitX = 0f
    private var lastPeakUnitY = 0f
    private var lastPeakUnitZ = 0f
    private var valleySeenSinceLastPeak = false
    private var lastTriggerTimestampMs = 0L

    // Gyroscope wrist-twist / tilt-snap state
    private var lastGyroActivityMs = 0L
    private var lastGyroSpeed = 0f
    private var lastGyroPeakUnitX = 0f
    private var lastGyroPeakUnitY = 0f
    private var lastGyroPeakUnitZ = 0f
    private var gyroValleySeenSinceLastPeak = false

    // Hysteresis-based walking/jogging & engine-buzz rejection (50 Hz safe)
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
        clearShakeChain()
        lastGyroActivityMs = 0L
        lastGyroSpeed = 0f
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
            "High" -> 3.2f
            "Low" -> 5.6f
            else -> 4.2f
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
        vaultPanicActive: Boolean
    ): ShakeDetectionEvent {
        if (!doubleShakeEnabled && !vaultPanicActive) {
            return ShakeDetectionEvent.NONE
        }

        val angularSpeed = sqrt(gyroX * gyroX + gyroY * gyroY + gyroZ * gyroZ)
        if (angularSpeed >= 2.4f) {
            lastGyroActivityMs = timestampMs
            lastGyroSpeed = angularSpeed
        }

        val normalizedLevel = normalizeSensitivity(sensitivity)
        val gyroThreshold = gyroThresholdForSensitivity(normalizedLevel)
        val requiredShakes = requiredShakesForSensitivity(normalizedLevel)

        if (vaultPanicActive &&
            angularSpeed >= gyroThreshold * 1.25f &&
            (lastTriggerTimestampMs == 0L || (timestampMs - lastTriggerTimestampMs) > 1000L)
        ) {
            lastTriggerTimestampMs = timestampMs
            clearShakeChain()
            return ShakeDetectionEvent.PANIC_SHAKE_LOCK
        }

        if (!doubleShakeEnabled) {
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
        if (gap > 1250L) {
            clearShakeChain()
            if (angularSpeed >= gyroThreshold) {
                recordGyroPeak(1, timestampMs, gyroX, gyroY, gyroZ)
                return ShakeDetectionEvent.FIRST_SHAKE_ARMED
            }
            return ShakeDetectionEvent.NONE
        }

        if (angularSpeed < gyroThreshold * 0.42f) {
            gyroValleySeenSinceLastPeak = true
        }

        // Prevent double-counting the exact same linear stroke as a second gyro stroke
        val minGapMs = if (lastPeakSource == ShakePeakSource.LINEAR_ACCEL) 195L else 140L
        if (gap >= minGapMs && angularSpeed >= gyroThreshold) {
            val invG = 1f / angularSpeed.coerceAtLeast(0.001f)
            val gx = gyroX * invG
            val gy = gyroY * invG
            val gz = gyroZ * invG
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
            lastCalmTimestampMs = timestampMs
            return ShakeDetectionEvent.NONE
        }

        val dtMs = if (lastSampleTimestampMs > 0L && timestampMs > lastSampleTimestampMs) {
            (timestampMs - lastSampleTimestampMs).coerceIn(5L, 250L)
        } else {
            20L
        }
        lastSampleTimestampMs = timestampMs

        val preDeltaX = rawX - gravity[0]
        val preDeltaY = rawY - gravity[1]
        val preDeltaZ = rawZ - gravity[2]
        val preDeltaMag = sqrt(preDeltaX * preDeltaX + preDeltaY * preDeltaY + preDeltaZ * preDeltaZ)

        val hasRecentGyroTwist = lastGyroActivityMs > 0L &&
            (timestampMs - lastGyroActivityMs) in 0L..250L &&
            lastGyroSpeed >= 2.6f

        // Slow gravity tracking (0.9s calm, froze/ultra-slow during spikes or wrist twists)
        val isActiveSpike = preDeltaMag >= 6.5f || hasRecentGyroTwist
        val tauMs = if (isActiveSpike) 2400f else 900f
        val minAlpha = if (isActiveSpike) 0.92f else 0.75f
        val alpha = (tauMs / (tauMs + dtMs.toFloat())).coerceIn(minAlpha, 0.985f)
        gravity[0] = alpha * gravity[0] + (1f - alpha) * rawX
        gravity[1] = alpha * gravity[1] + (1f - alpha) * rawY
        gravity[2] = alpha * gravity[2] + (1f - alpha) * rawZ

        val lx = rawX - gravity[0]
        val ly = rawY - gravity[1]
        val lz = rawZ - gravity[2]
        val linearMag = sqrt(lx * lx + ly * ly + lz * lz)

        val normalizedLevel = normalizeSensitivity(sensitivity)
        val baseThreshold = thresholdForSensitivity(normalizedLevel)
        val threshold = if (hasRecentGyroTwist) baseThreshold * 0.70f else baseThreshold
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

        // 2. Sample polarity-flip detector: catches high-frequency bike/engine buzz (< 82ms back-and-forth)
        // WITHOUT locking out fast human wrist twist-shakes (~95-140ms) or 50Hz same-stroke frames!
        if (linearMag >= 4.2f) {
            val invS = 1f / linearMag.coerceAtLeast(0.001f)
            val sx = lx * invS
            val sy = ly * invS
            val sz = lz * invS
            if (hasPrevSampleVector) {
                val sampleDot = prevSampleUnitX * sx + prevSampleUnitY * sy + prevSampleUnitZ * sz
                if (sampleDot < -0.35f) {
                    val sinceFlip = timestampMs - lastPolarityFlipMs
                    if (lastPolarityFlipMs > 0L && sinceFlip in 15L..82L) {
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

        // 3. Hysteresis bounce cycle counter: catches continuous rhythmic running/jogging in pocket
        // Enters once per stroke (>= 4.2), exits only when calm (< 2.2), so 50 Hz frames never over-count!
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
                if (sustainedBounceCount >= 5) {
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
        if (gap > 1250L) {
            clearShakeChain()
            if (linearMag >= threshold) {
                recordShakePeak(1, timestampMs, lx, ly, lz)
                return ShakeDetectionEvent.FIRST_SHAKE_ARMED
            }
            return ShakeDetectionEvent.NONE
        }

        if (linearMag < threshold * 0.44f) {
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
