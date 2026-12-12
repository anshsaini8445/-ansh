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

/**
 * Simple, rock-solid, orientation-agnostic 3D accelerometer Shake & Panic-Lock Engine.
 *
 * Three clean sensitivity profiles (`Low`, `Normal`, `High`):
 * - `Low` (also maps legacy `"Firm"`): `16.0 m/s²`, requires **3 crisp shakes** (pocket/bike/running safe).
 * - `Normal`: `11.5 m/s²`, requires **2 crisp shakes** (balanced daily mode, rejects walking).
 * - `High`: `8.8 m/s²`, requires **2 light shakes** (fast wrist flick).
 *
 * Designed specifically for real 50 Hz (`20ms`) and 16 Hz (`60ms`) Android accelerometers:
 * - Never counts consecutive 20ms samples inside the same shake stroke as vibration chatter.
 * - Uses hysteresis bounce counting + sample polarity-flip engine-buzz rejection so real hand
 *   shakes always trigger cleanly while walking, pocket bounce, running, and bike vibrations stay quiet.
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
    private var lastTriggerTimestampMs = 0L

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
        lastPeakUnitX = 0f
        lastPeakUnitY = 0f
        lastPeakUnitZ = 0f
        valleySeenSinceLastPeak = false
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

        // Slow gravity tracking (0.9s calm, 1.8s during spikes) so sharp wrist shakes stay intact
        val tauMs = if (preDeltaMag >= 7.0f) 1800f else 900f
        val alpha = (tauMs / (tauMs + dtMs.toFloat())).coerceIn(0.75f, 0.985f)
        gravity[0] = alpha * gravity[0] + (1f - alpha) * rawX
        gravity[1] = alpha * gravity[1] + (1f - alpha) * rawY
        gravity[2] = alpha * gravity[2] + (1f - alpha) * rawZ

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

        // Cooldown right after a completed shake so trailing oscillations never double-skip
        if (lastTriggerTimestampMs > 0L && (timestampMs - lastTriggerTimestampMs) < 1100L) {
            return ShakeDetectionEvent.NONE
        }

        // 2. Sample polarity-flip detector: catches high-frequency bike/engine buzz (< 105ms back-and-forth)
        // WITHOUT ever interfering with smooth 50 Hz (20ms) human wrist shakes!
        if (linearMag >= 4.2f) {
            val invS = 1f / linearMag.coerceAtLeast(0.001f)
            val sx = lx * invS
            val sy = ly * invS
            val sz = lz * invS
            if (hasPrevSampleVector) {
                val sampleDot = prevSampleUnitX * sx + prevSampleUnitY * sy + prevSampleUnitZ * sz
                if (sampleDot < -0.35f) {
                    val sinceFlip = timestampMs - lastPolarityFlipMs
                    if (lastPolarityFlipMs > 0L && sinceFlip in 15L..105L) {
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
        if (gap > 950L) {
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

        if (gap >= 135L && linearMag >= threshold) {
            val invMag = 1f / linearMag.coerceAtLeast(0.001f)
            val ux = lx * invMag
            val uy = ly * invMag
            val uz = lz * invMag
            val dot = lastPeakUnitX * ux + lastPeakUnitY * uy + lastPeakUnitZ * uz
            if (valleySeenSinceLastPeak || dot < -0.18f) {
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
        lastPeakUnitX = lx * inv
        lastPeakUnitY = ly * inv
        lastPeakUnitZ = lz * inv
        valleySeenSinceLastPeak = false
    }
}
