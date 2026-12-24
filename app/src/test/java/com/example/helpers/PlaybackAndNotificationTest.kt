package com.example.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackAndNotificationTest {

    @Test
    fun forwardSkipTargetsAlwaysMoveForwardAndNeverBackward() {
        val movieDurationMs = 3L * 60L * 60L * 1000L // 3-hour movie
        val stuckAtMs = 45L * 60L * 1000L // 00:45:00

        var prevTarget = stuckAtMs
        for (attempt in 0 until VideoPlaybackRecoveryPolicy.MAX_AUTO_FORWARD_SKIPS) {
            val next = VideoPlaybackRecoveryPolicy.computeForwardSkipTargetMs(
                lastGoodPosMs = stuckAtMs,
                totalDurationMs = movieDurationMs,
                attemptIndex = attempt
            )
            assertNotNull("Attempt $attempt must produce a forward target", next)
            assertTrue("Target $next must be strictly ahead of $prevTarget", next!! > prevTarget)
            prevTarget = next
        }

        // Beyond max attempts should stop auto-skipping and let UI show inline recovery options
        assertNull(
            VideoPlaybackRecoveryPolicy.computeForwardSkipTargetMs(
                lastGoodPosMs = stuckAtMs,
                totalDurationMs = movieDurationMs,
                attemptIndex = VideoPlaybackRecoveryPolicy.MAX_AUTO_FORWARD_SKIPS
            )
        )
    }

    @Test
    fun prematureEndedDetectsIncompleteThreeHourMovieButAllowsGenuineEnd() {
        val threeHourMs = 3L * 60L * 60L * 1000L

        // Incomplete movie stops at 1h 10m -> MUST be treated as premature (never kick to another video!)
        assertTrue(
            VideoPlaybackRecoveryPolicy.isPrematureEnded(
                currentPosMs = 70L * 60L * 1000L,
                totalDurationMs = threeHourMs,
                isPartialDownloadStream = false
            )
        )

        // Genuine end within last 2 seconds -> NOT premature
        assertFalse(
            VideoPlaybackRecoveryPolicy.isPrematureEnded(
                currentPosMs = threeHourMs - 1_500L,
                totalDurationMs = threeHourMs,
                isPartialDownloadStream = false
            )
        )
    }

    @Test
    fun partialProbeGuardNeverRunsOnCompletedThreeHourMovies() {
        assertFalse(
            VideoPlaybackRecoveryPolicy.shouldProbePartialPlayableDuration(
                isPartialDownloadStream = false,
                isNetworkStream = false
            )
        )
        assertTrue(
            VideoPlaybackRecoveryPolicy.shouldProbePartialPlayableDuration(
                isPartialDownloadStream = true,
                isNetworkStream = false
            )
        )
    }

    @Test
    fun notificationStylesIncludeFlatAnd10SecAndResolveAllCustomSlots() {
        assertEquals(
            HybridNotificationStyle.FLAT_CLEAN_MODERN,
            HybridNotificationStyle.fromId("flat_clean_modern")
        )
        assertEquals(
            HybridNotificationStyle.SEEK_10S_CINEMA,
            HybridNotificationStyle.fromId("seek_10s_cinema")
        )
        assertTrue(HybridNotificationStyle.entries.size >= 13)

        val rew = NotificationStyleStudio.resolveSlotSpec(
            slot = NotificationSlotAction.REWIND_10S,
            isShuffle = false,
            repeatMode = 0,
            isFavorite = false,
            playbackSpeed = 1.0f
        )
        assertEquals(MediaNotificationHelper.ACTION_MEDIA_REWIND_10S, rew.actionId)
        assertEquals("-10s", rew.label)

        val speed = NotificationStyleStudio.resolveSlotSpec(
            slot = NotificationSlotAction.SPEED,
            isShuffle = false,
            repeatMode = 0,
            isFavorite = false,
            playbackSpeed = 1.5f
        )
        assertEquals(MediaNotificationHelper.ACTION_MEDIA_SPEED, speed.actionId)
        assertEquals("1.5x", speed.label)
        assertTrue(speed.isActiveHighlight)

        val fav = NotificationStyleStudio.resolveSlotSpec(
            slot = NotificationSlotAction.FAVORITE,
            isShuffle = false,
            repeatMode = 0,
            isFavorite = true,
            playbackSpeed = 1.0f
        )
        assertEquals(MediaNotificationHelper.ACTION_MEDIA_FAVORITE, fav.actionId)
        assertTrue(fav.isActiveHighlight)
    }

    @Test
    fun universalAudioFormatsCoverUltraCompactAndHiRes() {
        val compactFormats = listOf("amr", "awb", "3ga", "mid", "midi", "xmf", "mxmf", "rtttl", "opus", "aac", "spx")
        for (ext in compactFormats) {
            assertTrue("Expected compact format .$ext in ULTRA_COMPACT_AUDIO_EXTENSIONS", ext in com.example.data.scanner.DeepMediaScanner.ULTRA_COMPACT_AUDIO_EXTENSIONS)
            assertTrue("Expected compact format .$ext in AUDIO_EXTENSIONS", ext in com.example.data.scanner.DeepMediaScanner.AUDIO_EXTENSIONS)
        }

        val hiResFormats = listOf("flac", "alac", "wav", "aiff", "aif", "ac3", "eac3", "dts", "dsf", "dff", "wv", "ape", "pcm")
        for (ext in hiResFormats) {
            assertTrue("Expected Hi-Res format .$ext in AUDIO_EXTENSIONS", ext in com.example.data.scanner.DeepMediaScanner.AUDIO_EXTENSIONS)
        }

        assertNotNull(HybridMediaEngineFactory.createUniversalExtractorsFactory())
    }
}
