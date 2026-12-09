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
 * Orientation-agnostic 3D accelerometer Double-Shake & Panic-Lock DSP engine.
 *
 * Design guarantees:
 * 1. Time-compensated high-pass gravity isolation (`dt`-adaptive `alpha`) works consistently
 *    across 16 Hz (`SENSOR_DELAY_UI`), 50 Hz (`SENSOR_DELAY_GAME`), and 5 Hz (`SENSOR_DELAY_NORMAL`).
 * 2. Works in ANY phone orientation (portrait, landscape, tilted, flat, vertical/horizontal/Z flick)
 *    using full 3D linear vector magnitude instead of brittle X-axis-only locking.
 * 3. Rejects walking/pocket bounce (~2.0–6.0 m/s^2) while reliably catching intentional wrist snaps
 *    with `High` (9.0 m/s^2), `Normal` (12.0 m/s^2), and `Firm` (15.5 m/s^2) thresholds.
 * 4. Requires either a distinct quiet valley between two peaks OR a crisp 3D direction reversal
 *    within `135ms..950ms`, plus a `1100ms` post-trigger cooldown so a single double-shake never
 *    skips two songs.
 */
class ShakeDetectorEngine {

    private val gravity = FloatArray(3)
    private var gravityInitialized = false
    private var lastSampleTimestampMs = 0L

    private var firstShakeTimestampMs = 0L
    private var firstUnitX = 0f
    private var firstUnitY = 0f
    private var firstUnitZ = 0f
    private var valleySeenSinceFirstPeak = false
    private var lastTriggerTimestampMs = 0L

    fun reset() {
        gravity[0] = 0f
        gravity[1] = 0f
        gravity[2] = 0f
        gravityInitialized = false
        lastSampleTimestampMs = 0L
        firstShakeTimestampMs = 0L
        firstUnitX = 0f
        firstUnitY = 0f
        firstUnitZ = 0f
        valleySeenSinceFirstPeak = false
    }

    fun thresholdForSensitivity(sensitivity: String): Float {
        return when (sensitivity) {
            "High" -> 9.0f
            "Firm" -> 15.5f
            else -> 12.0f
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
            firstShakeTimestampMs = 0L
            valleySeenSinceFirstPeak = false
            return ShakeDetectionEvent.NONE
        }

        if (!gravityInitialized) {
            gravity[0] = rawX
            gravity[1] = rawY
            gravity[2] = rawZ
            gravityInitialized = true
            lastSampleTimestampMs = timestampMs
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
        // Slow gravity tracking (0.9s calm, 1.8s during spikes) so sharp shake impulses stay intact
        val tauMs = if (preDeltaMag >= 7.0f) 1800f else 900f
        val alpha = (tauMs / (tauMs + dtMs.toFloat())).coerceIn(0.75f, 0.985f)
        gravity[0] = alpha * gravity[0] + (1f - alpha) * rawX
        gravity[1] = alpha * gravity[1] + (1f - alpha) * rawY
        gravity[2] = alpha * gravity[2] + (1f - alpha) * rawZ

        val lx = rawX - gravity[0]
        val ly = rawY - gravity[1]
        val lz = rawZ - gravity[2]
        val linearMag = sqrt(lx * lx + ly * ly + lz * lz)

        val threshold = thresholdForSensitivity(sensitivity)

        // 1. Vault Emergency Panic Lock (single crisp intentional shake locks vault immediately)
        if (vaultPanicActive && linearMag >= threshold && (lastTriggerTimestampMs == 0L || (timestampMs - lastTriggerTimestampMs) > 1000L)) {
            lastTriggerTimestampMs = timestampMs
            firstShakeTimestampMs = 0L
            valleySeenSinceFirstPeak = false
            return ShakeDetectionEvent.PANIC_SHAKE_LOCK
        }

        if (!doubleShakeEnabled) {
            return ShakeDetectionEvent.NONE
        }

        // Cooldown right after a completed double-shake so bounce tails never double-skip
        if (lastTriggerTimestampMs > 0L && (timestampMs - lastTriggerTimestampMs) < 1100L) {
            return ShakeDetectionEvent.NONE
        }

        if (firstShakeTimestampMs == 0L) {
            if (linearMag >= threshold) {
                armFirstShake(timestampMs, lx, ly, lz, linearMag)
                return ShakeDetectionEvent.FIRST_SHAKE_ARMED
            }
            return ShakeDetectionEvent.NONE
        }

        val gap = timestampMs - firstShakeTimestampMs
        if (gap > 950L) {
            firstShakeTimestampMs = 0L
            valleySeenSinceFirstPeak = false
            if (linearMag >= threshold) {
                armFirstShake(timestampMs, lx, ly, lz, linearMag)
                return ShakeDetectionEvent.FIRST_SHAKE_ARMED
            }
            return ShakeDetectionEvent.NONE
        }

        if (linearMag < threshold * 0.62f) {
            valleySeenSinceFirstPeak = true
        }

        if (gap >= 135L && linearMag >= threshold) {
            val invMag = 1f / linearMag.coerceAtLeast(0.001f)
            val ux = lx * invMag
            val uy = ly * invMag
            val uz = lz * invMag
            val dot = firstUnitX * ux + firstUnitY * uy + firstUnitZ * uz
            if (valleySeenSinceFirstPeak || dot < -0.18f) {
                firstShakeTimestampMs = 0L
                valleySeenSinceFirstPeak = false
                lastTriggerTimestampMs = timestampMs
                return ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED
            }
        }

        return ShakeDetectionEvent.NONE
    }

    private fun armFirstShake(timestampMs: Long, lx: Float, ly: Float, lz: Float, mag: Float) {
        val inv = 1f / mag.coerceAtLeast(0.001f)
        firstShakeTimestampMs = timestampMs
        firstUnitX = lx * inv
        firstUnitY = ly * inv
        firstUnitZ = lz * inv
        valleySeenSinceFirstPeak = false
    }
}
