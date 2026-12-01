package com.example.helpers

/**
 * Pure playback recovery policy for long movies (3+ hours) and incomplete/partially downloaded
 * or damaged local video files.
 *
 * Design guarantees:
 * 1. Never jump backward to 0:00 or kick the user back to the video list on mid-movie errors.
 * 2. When a damaged or missing chunk is encountered, progressively skip FORWARD past the gap
 *    (+2.5s, +6s, +15s, +30s) so playback keeps advancing smoothly.
 * 3. Detect premature EOF / STATE_ENDED on incomplete movies so Auto-Play Next never hijacks
 *    an unfinished 3-hour movie and kicks the user to another file.
 */
object VideoPlaybackRecoveryPolicy {

    const val MAX_AUTO_FORWARD_SKIPS = 6
    private const val PREMATURE_END_MIN_DURATION_MS = 30_000L
    private const val PREMATURE_END_TOLERANCE_MS = 8_000L
    private const val END_OF_FILE_GUARD_MS = 4_000L

    private val FORWARD_SKIP_OFFSETS_MS = longArrayOf(
        1_000L,
        2_500L,
        6_000L,
        15_000L,
        30_000L,
        60_000L
    )

    /**
     * Returns true if STATE_ENDED occurred prematurely (e.g., an incomplete or partially downloaded
     * movie stopped midway instead of reaching its true ending).
     */
    fun isPrematureEnded(
        currentPosMs: Long,
        totalDurationMs: Long,
        isPartialDownloadStream: Boolean
    ): Boolean {
        if (isPartialDownloadStream) return true
        if (totalDurationMs < PREMATURE_END_MIN_DURATION_MS) return false
        val safePos = currentPosMs.coerceAtLeast(0L)
        return safePos < (totalDurationMs - PREMATURE_END_TOLERANCE_MS)
    }

    /**
     * Computes the next FORWARD seek position (in ms) to bypass a corrupted or missing chunk.
     * Never returns a timestamp earlier than [lastGoodPosMs].
     * Returns `null` when retries are exhausted or the movie is already at its genuine end.
     */
    fun computeForwardSkipTargetMs(
        lastGoodPosMs: Long,
        totalDurationMs: Long,
        attemptIndex: Int
    ): Long? {
        if (attemptIndex !in 0 until MAX_AUTO_FORWARD_SKIPS) return null
        val safePos = lastGoodPosMs.coerceAtLeast(0L)
        if (totalDurationMs > END_OF_FILE_GUARD_MS && safePos >= totalDurationMs - END_OF_FILE_GUARD_MS) {
            return null
        }
        val offset = FORWARD_SKIP_OFFSETS_MS[attemptIndex]
        val candidate = safePos + offset
        return if (totalDurationMs > 3_000L) {
            val maxSafeTarget = (totalDurationMs - 1_500L).coerceAtLeast(safePos + 500L)
            if (safePos >= maxSafeTarget) null else candidate.coerceAtMost(maxSafeTarget)
        } else {
            candidate
        }
    }

    /**
     * Returns true only when probing via MediaExtractor should be allowed to narrow duration.
     * Never narrows duration on normal completed movies (which previously truncated 3-hour MKV files!).
     */
    fun shouldProbePartialPlayableDuration(
        isPartialDownloadStream: Boolean,
        isNetworkStream: Boolean
    ): Boolean {
        return isPartialDownloadStream && !isNetworkStream
    }
}
