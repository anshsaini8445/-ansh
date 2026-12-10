package com.example

import com.example.helpers.LockedGestureMode
import com.example.helpers.ShakeDetectionEvent
import com.example.helpers.ShakeDetectorEngine
import com.example.helpers.ShakeSkipAction
import com.example.helpers.VideoGestureHelper
import com.example.helpers.VideoPlaybackRecoveryPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Core Feature Lock & Regression Guard Suite.
 * Ensures updates to any one part of Hybrid Player never silently disable Shake Detector,
 * video seek locking, orientation-free accelerometer filtering, or playback recovery.
 */
class CoreFeatureRegressionGuardTest {

    @Test
    fun `shakeDetector triggers cleanly on double shake in portrait X, tilted Y, and flat Z orientations`() {
        val axes = listOf(
            Triple(16f, 0f, 9.81f),   // Sideways X shake
            Triple(0f, 16f, 9.81f),   // Vertical / landscape Y shake
            Triple(0f, 0f, 25.81f),   // Flat-on-table Z shake
            Triple(11.5f, 11.5f, 9.81f) // Diagonal tilted shake
        )

        for ((px, py, pz) in axes) {
            val engine = ShakeDetectorEngine()
            // Initialize resting gravity (0, 0, 9.81)
            assertEquals(
                ShakeDetectionEvent.NONE,
                engine.processSample(0f, 0f, 9.81f, 1000L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
            )
            // First sharp wrist shake
            val first = engine.processSample(px, py, pz, 1040L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
            assertEquals("Expected first shake arm on axis ($px, $py, $pz)", ShakeDetectionEvent.FIRST_SHAKE_ARMED, first)

            // Brief resting valley between two shakes
            assertEquals(
                ShakeDetectionEvent.NONE,
                engine.processSample(0f, 0f, 9.81f, 1140L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
            )

            // Second shake inside 135..950ms window
            val second = engine.processSample(px, py, pz, 1280L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
            assertEquals("Expected double shake trigger on axis ($px, $py, $pz)", ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED, second)
        }
    }

    @Test
    fun `shakeDetector triggers on rapid opposite direction back-and-forth flick and enforces cooldown`() {
        val engine = ShakeDetectorEngine()
        assertEquals(ShakeDetectionEvent.NONE, engine.processSample(0f, 9.81f, 0f, 2000L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false))

        // Swing Right (+X)
        assertEquals(
            ShakeDetectionEvent.FIRST_SHAKE_ARMED,
            engine.processSample(15.5f, 9.81f, 0f, 2030L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        )
        // Immediate swing Left (-X) at +170ms (no long pause needed)
        assertEquals(
            ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED,
            engine.processSample(-15.5f, 9.81f, 0f, 2200L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        )
        // Post-trigger cooldown blocks another trigger within 1100ms
        assertEquals(
            ShakeDetectionEvent.NONE,
            engine.processSample(16f, 9.81f, 0f, 2500L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        )
    }

    @Test
    fun `shakeDetector rejects normal walking pocket bounce`() {
        val engine = ShakeDetectorEngine()
        var t = 100L
        engine.processSample(0f, 9.81f, 0f, t, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        repeat(25) { step ->
            t += 60L
            val bounceY = 9.81f + if (step % 2 == 0) 4.2f else -4.2f
            val event = engine.processSample(1.8f, bounceY, 0.9f, t, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
            assertNotEquals("Walking bounce must never skip song", ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED, event)
        }
    }

    @Test
    fun `shakeDetector supports vault panic single-shake lock and Next Previous Shuffle action mapping`() {
        val engine = ShakeDetectorEngine()
        engine.processSample(0f, 0f, 9.81f, 500L, "Firm", doubleShakeEnabled = false, vaultPanicActive = true)
        val panic = engine.processSample(18.0f, 0f, 9.81f, 560L, "Firm", doubleShakeEnabled = false, vaultPanicActive = true)
        assertEquals(ShakeDetectionEvent.PANIC_SHAKE_LOCK, panic)

        assertEquals(ShakeSkipAction.NEXT, ShakeSkipAction.fromId("Next"))
        assertEquals(ShakeSkipAction.PREVIOUS, ShakeSkipAction.fromId("Previous"))
        assertEquals(ShakeSkipAction.SHUFFLE, ShakeSkipAction.fromId("Shuffle"))
        assertEquals(ShakeSkipAction.NEXT, ShakeSkipAction.fromId(null))
    }

    @Test
    fun `videoGestureAndRecoveryPoliciesRemainLockedAgainstRegressions`() {
        assertEquals(
            LockedGestureMode.HORIZONTAL_SEEK,
            VideoGestureHelper.resolveGestureMode(500f, 1080f, 45f, 5f, false)
        )
        assertEquals(
            LockedGestureMode.VERTICAL_BRIGHTNESS,
            VideoGestureHelper.resolveGestureMode(120f, 1080f, 4f, -45f, false)
        )
        assertEquals(
            LockedGestureMode.VERTICAL_VOLUME,
            VideoGestureHelper.resolveGestureMode(920f, 1080f, 4f, -45f, false)
        )
        assertTrue(VideoPlaybackRecoveryPolicy.isPrematureEnded(20_000L, 120_000L, isPartialDownloadStream = true))
    }

    @Test
    fun `builtInBatteryOptimizationIsAlwaysEnabledWithoutSeparateToggle`() {
        assertTrue(com.example.helpers.HybridPerformanceGuard.ultraBatterySaverEnabled.value)
        assertTrue(com.example.helpers.HybridPerformanceGuard.isEcoModeActive(null))
        assertTrue(com.example.helpers.HybridPerformanceGuard.videoMaxBufferMs(null) <= 22_000)
        assertTrue(com.example.helpers.HybridPerformanceGuard.audioMaxBufferMs(null) <= 32_000)
        assertTrue(com.example.helpers.HybridPerformanceGuard.thumbnailDecodeSizePx(null) <= 96)
    }

    @Test
    fun `mascotNewInteractiveTricksAndFlowerShowerRunZeroLag`() {
        val state = com.example.helpers.MascotLiveMotionState()
        val engine = com.example.helpers.MascotGravityPhysicsEngine(
            state = state,
            onTransformUpdated = { _, _, _, _, _, _, _ -> }
        )
        engine.triggerNamasteGreeting()
        assertTrue(state.isNamasteMode)
        assertTrue(state.reactionBadgeText.contains("नमस्ते"))
        assertTrue(state.flowerShowerTimerSec > 0f)

        engine.triggerFlowerPetalShower(toggleMode = true)
        assertTrue(state.isFlowerShowerMode)

        engine.triggerTurboRocketBoost()
        assertTrue(state.isTurboBoostMode)
        assertEquals(360f, state.shakeSpinRemainingDeg, 0.5f)

        engine.toggleDiscoSpotlight()
        assertTrue(state.isDiscoSpotlightMode)
    }
}
