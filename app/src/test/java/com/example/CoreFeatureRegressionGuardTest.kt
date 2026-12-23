package com.example

import com.example.helpers.LockedGestureMode
import com.example.helpers.ShakeDetectionEvent
import com.example.helpers.ShakeDetectorEngine
import com.example.helpers.ShakeSkipAction
import com.example.helpers.VideoGestureHelper
import com.example.helpers.VideoPlaybackRecoveryPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `shakeDetector rejects normal walking, jogging, sprinting racing, pocket mismatch, and bike vibration`() {
        // 1. Walking pocket bounce
        val walkEngine = ShakeDetectorEngine()
        var t = 100L
        walkEngine.processSample(0f, 9.81f, 0f, t, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        repeat(25) { step ->
            t += 60L
            val bounceY = 9.81f + if (step % 2 == 0) 4.2f else -4.2f
            val event = walkEngine.processSample(1.8f, bounceY, 0.9f, t, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
            assertNotEquals("Walking bounce must never skip song", ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED, event)
        }

        // 2. Jogging & Sprinting / Racing with pocket thigh-swing gravity pitch mismatch
        for (mode in listOf("Low", "Normal", "High")) {
            val raceEngine = ShakeDetectorEngine()
            var rt = 1000L
            raceEngine.processSample(0f, 9.81f, 0f, rt, mode, doubleShakeEnabled = true, vaultPanicActive = false)
            repeat(40) { frame ->
                rt += 45L
                // Simulate running/racing vertical footstrikes + pocket pitch oscillation without calm zero-rest
                val phase = frame % 5
                val verticalFootstrike = when (phase) {
                    0 -> 21.5f
                    1 -> 13.8f
                    2 -> 6.8f
                    3 -> 12.6f
                    else -> 16.2f
                }
                val pocketPitchX = if (frame % 2 == 0) 4.5f else -4.2f
                val event = raceEngine.processSample(
                    pocketPitchX,
                    verticalFootstrike,
                    3.1f,
                    rt,
                    mode,
                    doubleShakeEnabled = true,
                    vaultPanicActive = false
                )
                assertNotEquals(
                    "Jogging/Racing/Pocket mismatch must never skip song in $mode mode",
                    ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED,
                    event
                )
            }
        }

        // 3. Bike / Motorcycle high-frequency road & engine vibration chatter (< 115ms spikes)
        for (mode in listOf("Low", "Normal", "High")) {
            val bikeEngine = ShakeDetectorEngine()
            var bt = 5000L
            bikeEngine.processSample(0f, 0f, 9.81f, bt, mode, doubleShakeEnabled = true, vaultPanicActive = false)
            repeat(30) { i ->
                bt += 55L
                val chatterX = if (i % 2 == 0) 11.2f else -10.8f
                val chatterZ = 9.81f + if (i % 3 == 0) 6.5f else -5.4f
                val event = bikeEngine.processSample(
                    chatterX,
                    3.4f,
                    chatterZ,
                    bt,
                    mode,
                    doubleShakeEnabled = true,
                    vaultPanicActive = false
                )
                assertNotEquals(
                    "Bike road vibration must never skip song in $mode mode",
                    ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED,
                    event
                )
            }
        }
    }

    @Test
    fun `shakeDetector Low sensitivity requires 3 intentional firm shakes and never triggers on 1 or 2 shakes`() {
        val engine = ShakeDetectorEngine()
        assertEquals("Low", ShakeDetectorEngine.normalizeSensitivity("Low"))
        assertEquals("Low", ShakeDetectorEngine.normalizeSensitivity("Firm"))
        assertEquals(3, engine.requiredShakesForSensitivity("Low"))
        assertEquals(2, engine.requiredShakesForSensitivity("Normal"))
        assertEquals(2, engine.requiredShakesForSensitivity("High"))

        // Resting baseline
        assertEquals(
            ShakeDetectionEvent.NONE,
            engine.processSample(0f, 0f, 9.81f, 1000L, "Low", doubleShakeEnabled = true, vaultPanicActive = false)
        )
        // Jolt #1 (+X firm jolt) -> arms #1, does NOT trigger
        assertEquals(
            ShakeDetectionEvent.FIRST_SHAKE_ARMED,
            engine.processSample(21.0f, 0f, 9.81f, 1040L, "Low", doubleShakeEnabled = true, vaultPanicActive = false)
        )
        // Jolt #2 (-X firm opposite jolt at +180ms) -> arms #2, still does NOT trigger on Low!
        assertEquals(
            ShakeDetectionEvent.FIRST_SHAKE_ARMED,
            engine.processSample(-21.0f, 0f, 9.81f, 1220L, "Low", doubleShakeEnabled = true, vaultPanicActive = false)
        )
        // Jolt #3 (+X firm opposite jolt at +390ms) -> 3rd jolt triggers song change!
        assertEquals(
            ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED,
            engine.processSample(21.5f, 0f, 9.81f, 1410L, "Low", doubleShakeEnabled = true, vaultPanicActive = false)
        )
    }

    @Test
    fun `shakeDetector works reliably on realistic 50Hz continuous 20ms phone samples across Low Normal High`() {
        // Real Android SENSOR_DELAY_GAME streams ~50 samples/sec (20ms apart), so each shake stroke
        // spans 6+ consecutive rising/falling samples. Must NEVER self-lock on same-stroke samples!
        val stroke1 = listOf(4.0f, 8.5f, 14.0f, 18.0f, 12.5f, 5.0f, 1.2f)
        val stroke2 = listOf(-4.5f, -10.0f, -15.5f, -18.5f, -11.0f, -4.0f, -0.5f)
        val stroke3 = listOf(5.0f, 11.0f, 17.5f, 19.0f, 12.0f, 4.0f)

        // Normal & High must trigger cleanly on stroke2
        for (mode in listOf("Normal", "High")) {
            val engine = ShakeDetectorEngine()
            var t = 1000L
            repeat(5) {
                t += 20L
                engine.processSample(0f, 0f, 9.81f, t, mode, doubleShakeEnabled = true, vaultPanicActive = false)
            }
            val events = mutableListOf<ShakeDetectionEvent>()
            for (x in stroke1) {
                t += 20L
                events += engine.processSample(x, 0f, 9.81f, t, mode, doubleShakeEnabled = true, vaultPanicActive = false)
            }
            assertTrue("Expected FIRST_SHAKE_ARMED on $mode 50Hz stroke1", ShakeDetectionEvent.FIRST_SHAKE_ARMED in events)
            assertTrue("Must not double-trigger on stroke1 in $mode", ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED !in events)

            val events2 = mutableListOf<ShakeDetectionEvent>()
            for (x in stroke2) {
                t += 20L
                events2 += engine.processSample(x, 0f, 9.81f, t, mode, doubleShakeEnabled = true, vaultPanicActive = false)
            }
            assertTrue("Expected DOUBLE_SHAKE_TRIGGERED on $mode 50Hz stroke2", ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED in events2)
        }

        // Low must require stroke3 on 50Hz waveform
        val lowEngine = ShakeDetectorEngine()
        var lt = 2000L
        repeat(5) {
            lt += 20L
            lowEngine.processSample(0f, 0f, 9.81f, lt, "Low", doubleShakeEnabled = true, vaultPanicActive = false)
        }
        val low1And2 = mutableListOf<ShakeDetectionEvent>()
        for (x in stroke1 + stroke2) {
            lt += 20L
            low1And2 += lowEngine.processSample(x, 0f, 9.81f, lt, "Low", doubleShakeEnabled = true, vaultPanicActive = false)
        }
        assertTrue("Low must NOT trigger after 2 strokes on 50Hz", ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED !in low1And2)

        val low3 = mutableListOf<ShakeDetectionEvent>()
        for (x in stroke3) {
            lt += 20L
            low3 += lowEngine.processSample(x, 0f, 9.81f, lt, "Low", doubleShakeEnabled = true, vaultPanicActive = false)
        }
        assertTrue("Low MUST trigger on 3rd crisp stroke on 50Hz", ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED in low3)
    }

    @Test
    fun `shakeDetector supports vault panic single-shake lock and Next Previous Shuffle action mapping`() {
        val engine = ShakeDetectorEngine()
        engine.processSample(0f, 0f, 9.81f, 500L, "Low", doubleShakeEnabled = false, vaultPanicActive = true)
        val panic = engine.processSample(19.5f, 0f, 9.81f, 560L, "Low", doubleShakeEnabled = false, vaultPanicActive = true)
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

    @Test
    fun `hybridPipSizingDefaultsToCompactSmallAndCyclesPresets`() {
        assertEquals("Small", com.example.helpers.HybridPipHelper.normalizeSizeMode(null))
        assertEquals("Small", com.example.helpers.HybridPipHelper.normalizeSizeMode("Unknown"))
        assertEquals("Medium", com.example.helpers.HybridPipHelper.nextSizeMode("Small"))
        assertEquals("Large", com.example.helpers.HybridPipHelper.nextSizeMode("Medium"))
        assertEquals("Small", com.example.helpers.HybridPipHelper.nextSizeMode("Large"))

        val (sw, sh) = com.example.helpers.HybridPipHelper.resolveFloatingWindowDp("Small")
        val (mw, mh) = com.example.helpers.HybridPipHelper.resolveFloatingWindowDp("Medium")
        val (lw, lh) = com.example.helpers.HybridPipHelper.resolveFloatingWindowDp("Large")
        assertTrue(sw < mw && mw < lw)
        assertTrue(sh < mh && mh < lh)
        assertTrue("Compact Small PiP width should stay <= 170dp", sw <= 170)
    }

    @Test
    fun `shakeDetector supports wrist tilt-twist gyroscope shakes and rejects gentle rotation`() {
        // 1. Gentle hand movement / slow orientation tilt (1.2 rad/s) must NEVER arm or trigger
        val gentleEngine = ShakeDetectorEngine()
        var gt = 1000L
        repeat(10) { i ->
            gt += 60L
            val sign = if (i % 2 == 0) 1f else -1f
            val ev = gentleEngine.processGyroSample(0.4f, 1.1f * sign, 0.2f, gt, "High", doubleShakeEnabled = true, vaultPanicActive = false)
            assertEquals("Gentle rotation must stay quiet", ShakeDetectionEvent.NONE, ev)
        }

        // 2. Crisp wrist tilt-twist & snap back upright on Normal & High -> arms #1 then triggers #2
        for (mode in listOf("Normal", "High")) {
            val twistEngine = ShakeDetectorEngine()
            assertEquals(
                ShakeDetectionEvent.FIRST_SHAKE_ARMED,
                twistEngine.processGyroSample(0f, 0f, 4.6f, 2000L, mode, doubleShakeEnabled = true, vaultPanicActive = false)
            )
            assertEquals(
                ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED,
                twistEngine.processGyroSample(0f, 0f, -4.7f, 2180L, mode, doubleShakeEnabled = true, vaultPanicActive = false)
            )
        }

        // 3. Hybrid gyro twist + moderate linear snap works seamlessly in Normal mode
        val fusionEngine = ShakeDetectorEngine()
        fusionEngine.processSample(0f, 0f, 9.81f, 3000L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        assertEquals(
            ShakeDetectionEvent.FIRST_SHAKE_ARMED,
            fusionEngine.processGyroSample(0f, 4.4f, 0f, 3040L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        )
        assertEquals(
            ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED,
            fusionEngine.processSample(9.0f, 0f, 9.81f, 3250L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        )
    }

    @Test
    fun `ultraHdResolutionClassificationAndBufferSizingCover8kThrough480p`() {
        assertEquals("8K UHD", com.example.helpers.HybridPerformanceGuard.classifyResolutionBadge(7680, 4320))
        assertEquals("4K UHD", com.example.helpers.HybridPerformanceGuard.classifyResolutionBadge(3840, 2160))
        assertEquals("2K QHD", com.example.helpers.HybridPerformanceGuard.classifyResolutionBadge(2560, 1440))
        assertEquals("1080p FHD", com.example.helpers.HybridPerformanceGuard.classifyResolutionBadge(1920, 1080))
        assertEquals("720p HD", com.example.helpers.HybridPerformanceGuard.classifyResolutionBadge(1280, 720))
        assertEquals("480p SD", com.example.helpers.HybridPerformanceGuard.classifyResolutionBadge(854, 480))

        assertTrue(com.example.helpers.HybridPerformanceGuard.isUltraHdResolution(7680, 4320))
        assertTrue(com.example.helpers.HybridPerformanceGuard.isUltraHdResolution(3840, 2160))
        assertFalse(com.example.helpers.HybridPerformanceGuard.isUltraHdResolution(1920, 1080))

        val localBytes = com.example.helpers.HybridPerformanceGuard.videoTargetBufferBytesForSource(null, isNetworkStream = false)
        val networkBytes = com.example.helpers.HybridPerformanceGuard.videoTargetBufferBytesForSource(null, isNetworkStream = true)
        assertTrue("Local 4K/8K target buffer should exceed network buffer", localBytes > networkBytes)
        assertTrue("Local 4K/8K buffer should be at least 24MB", localBytes >= 24 * 1024 * 1024)
    }

    @Test
    fun `syncMusicClockCalibrationAndQualityClassificationRemainTight`() {
        val (rtt, offset) = com.example.helpers.HybridSyncMusicEngine.estimateClockOffsetMs(
            clientSentMs = 10_000L,
            hostTimeMs = 10_510L,
            clientRecvMs = 10_020L
        )
        assertEquals(20L, rtt)
        assertEquals(500L, offset)

        assertEquals(
            com.example.helpers.SyncQualityLevel.LOCKED,
            com.example.helpers.HybridSyncMusicEngine.computeSyncQuality(absDriftMs = 12L, rttMs = 24L, isReconnecting = false)
        )
        assertEquals(
            com.example.helpers.SyncQualityLevel.GOOD,
            com.example.helpers.HybridSyncMusicEngine.computeSyncQuality(absDriftMs = 60L, rttMs = 90L, isReconnecting = false)
        )
        assertEquals(
            com.example.helpers.SyncQualityLevel.ADJUSTING,
            com.example.helpers.HybridSyncMusicEngine.computeSyncQuality(absDriftMs = 160L, rttMs = 180L, isReconnecting = false)
        )
        assertEquals(
            com.example.helpers.SyncQualityLevel.RECONNECTING,
            com.example.helpers.HybridSyncMusicEngine.computeSyncQuality(absDriftMs = 10L, rttMs = 15L, isReconnecting = true)
        )
    }

    @Test
    fun `shakeDetector ignores smooth portrait-to-landscape phone pickup and rotation without false vibration`() {
        val tiltEngine = ShakeDetectorEngine()
        var t = 1000L
        // Smooth 90-degree phone rotation over 240ms keeping 1g norm (~9.81) + moderate gyro twist
        val steps = listOf(
            Triple(0f, 9.81f, 0f),
            Triple(2.4f, 9.51f, 0.2f),
            Triple(4.9f, 8.50f, 0.3f),
            Triple(7.1f, 6.77f, 0.2f),
            Triple(8.8f, 4.30f, 0f),
            Triple(9.81f, 0.4f, 0f)
        )
        for ((x, y, z) in steps) {
            t += 40L
            val ev = tiltEngine.processSample(x, y, z, t, "High", doubleShakeEnabled = true, vaultPanicActive = false)
            assertEquals("Smooth phone tilt must not arm or skip song", ShakeDetectionEvent.NONE, ev)
        }
    }

    @Test
    fun `shakeDetector hardware linear acceleration supports 100Hz fast human shakes and pocket shield`() {
        // 1. Hardware DSP Linear Acceleration (gravity already removed) with 80ms fast human reversal
        val linearEngine = ShakeDetectorEngine()
        assertEquals(
            ShakeDetectionEvent.FIRST_SHAKE_ARMED,
            linearEngine.processLinearAccelSample(13.0f, 1.5f, 0f, 2000L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        )
        // Return through calm valley (80ms) then reverse shake at +160ms
        assertEquals(
            ShakeDetectionEvent.NONE,
            linearEngine.processLinearAccelSample(1.0f, 0.2f, 0f, 2080L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        )
        assertEquals(
            ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED,
            linearEngine.processLinearAccelSample(-13.5f, -1.0f, 0f, 2160L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        )

        // 2. Pocket-Shield blocks pocket bounce bumps (~11.8 m/s² < 13.57f pocket threshold) while still allowing crisp 16 m/s² pocket shake
        val pocketEngine = ShakeDetectorEngine()
        assertEquals(
            ShakeDetectionEvent.NONE,
            pocketEngine.processLinearAccelSample(11.8f, 0f, 0f, 3000L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false, isPocketProtected = true)
        )
        assertEquals(
            ShakeDetectionEvent.FIRST_SHAKE_ARMED,
            pocketEngine.processLinearAccelSample(16.0f, 0f, 0f, 3200L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false, isPocketProtected = true)
        )
        assertEquals(
            ShakeDetectionEvent.NONE,
            pocketEngine.processLinearAccelSample(0.5f, 0f, 0f, 3300L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false, isPocketProtected = true)
        )
        assertEquals(
            ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED,
            pocketEngine.processLinearAccelSample(-16.2f, 0f, 0f, 3420L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false, isPocketProtected = true)
        )
    }

    @Test
    fun `shakeDetector rejects continuous gyro swivel turns and expires stale armed chain after calm gap`() {
        // 1. Sustained same-direction spin (chair/car roundabout) should not chain-trigger once sustained
        val gyroEngine = ShakeDetectorEngine()
        var gt = 5000L
        repeat(8) { idx ->
            gt += 50L
            gyroEngine.processGyroSample(0f, 0f, 3.8f, gt, "High", doubleShakeEnabled = true, vaultPanicActive = false)
            if (idx >= 6) {
                val ev = gyroEngine.processGyroSample(0f, 0f, 4.2f, gt + 20L, "High", doubleShakeEnabled = true, vaultPanicActive = false)
                assertEquals("Continuous swivel turn must stay quiet", ShakeDetectionEvent.NONE, ev)
            }
        }

        // 2. Stale single shake (> 1250ms calm) must expire instead of triggering 2 seconds later on a random bump
        val expiryEngine = ShakeDetectorEngine()
        expiryEngine.processLinearAccelSample(0f, 0f, 0f, 1000L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        assertEquals(
            ShakeDetectionEvent.FIRST_SHAKE_ARMED,
            expiryEngine.processLinearAccelSample(13.0f, 0f, 0f, 1050L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        )
        // Calm after 1500ms -> resets chain, then next single bump re-arms #1 rather than firing DOUBLE_SHAKE_TRIGGERED
        assertEquals(
            ShakeDetectionEvent.NONE,
            expiryEngine.processLinearAccelSample(0.2f, 0f, 0f, 2550L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        )
        assertEquals(
            ShakeDetectionEvent.FIRST_SHAKE_ARMED,
            expiryEngine.processLinearAccelSample(13.0f, 0f, 0f, 2600L, "Normal", doubleShakeEnabled = true, vaultPanicActive = false)
        )
    }
}
