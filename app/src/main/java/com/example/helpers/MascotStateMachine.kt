package com.example.helpers

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Explicit finite states for the 3D companion mascot driven by media player playback controls
 * and sustained idle inactivity.
 */
enum class MascotCompanionState(
    val isTransientReaction: Boolean = false
) {
    /** Calm awake idle: gentle breathing, subtle curious sway & natural blinks. */
    IDLE_BREATHING(isTransientReaction = false),

    /** Sustained paused idle (>= 12s): sleepy rhythmic head nod, half-lidded eyes & floating Zzz. */
    IDLE_DOZING(isTransientReaction = false),

    /** Active playback steady state: beat-synced plush groove & dance choreography. */
    PLAYING_GROOVE(isTransientReaction = false),

    /** Triggered on Play / Resume / Track Start: joyful leap, cheering paws & star burst. */
    REACT_PLAY_BURST(isTransientReaction = true),

    /** Triggered on Pause: soothing settle crouch, relaxed arms & gentle blink. */
    REACT_PAUSE_SETTLE(isTransientReaction = true),

    /** Triggered on Next Track: energetic rightward dash lean, 3D turn & happy hop. */
    REACT_SKIP_NEXT(isTransientReaction = true),

    /** Triggered on Previous Track: energetic leftward rewind turn & hop. */
    REACT_SKIP_PREV(isTransientReaction = true),

    /** Triggered on Seek / Scrub: DJ earcup-hold + turntable scratch leaning in scrub direction. */
    REACT_SEEK_SCRUB(isTransientReaction = true),

    /** Triggered on Shuffle Toggle / Shuffle Play: 360° celebratory twirl & rainbow burst. */
    REACT_SHUFFLE_SPIN(isTransientReaction = true),

    /** Triggered on Repeat Mode Cycle: rhythmic double DJ head-nod & loop halo pulse. */
    REACT_REPEAT_NOD(isTransientReaction = true),

    /** Triggered on Playback Speed / Pitch shift: turbo bounce (>1x) or chilled float (<1x). */
    REACT_SPEED_SHIFT(isTransientReaction = true),

    /** Active while audio/video stream is buffering: curious tilt, orbiting spinner & dial-turn pose. */
    BUFFERING(isTransientReaction = false),

    /** Triggered on audio/video playback failure: startled shake, dizzy/X eyes, droopy ears & '!' alert. */
    PLAYBACK_ERROR(isTransientReaction = true)
}

/**
 * Playback & lifecycle events routed into [MascotCompanionStateMachine].
 */
sealed interface MascotPlaybackEvent {
    data class PlayStarted(val trackTitle: String = "") : MascotPlaybackEvent
    data object Resumed : MascotPlaybackEvent
    data object Paused : MascotPlaybackEvent
    data object SkipNext : MascotPlaybackEvent
    data object SkipPrevious : MascotPlaybackEvent
    data class SeekScrub(val forward: Boolean) : MascotPlaybackEvent
    data class ShuffleToggled(val enabled: Boolean) : MascotPlaybackEvent
    data class RepeatCycled(val repeatMode: Int) : MascotPlaybackEvent
    data class SpeedChanged(val speed: Float) : MascotPlaybackEvent
    data object BufferingStarted : MascotPlaybackEvent
    data class BufferingEnded(val isPlaying: Boolean) : MascotPlaybackEvent
    data class PlaybackError(val reason: String = "") : MascotPlaybackEvent
    data object UserInteractionWake : MascotPlaybackEvent
    data object Stopped : MascotPlaybackEvent
    data class SyncPlaybackFlag(val isPlaying: Boolean) : MascotPlaybackEvent
    data class Tick(val nowMs: Long) : MascotPlaybackEvent
}

/**
 * Immutable snapshot emitted by [MascotCompanionStateMachine] for zero-glitch Compose observation.
 */
data class MascotStateSnapshot(
    val state: MascotCompanionState = MascotCompanionState.IDLE_BREATHING,
    val isPlaybackActive: Boolean = false,
    /** +1 = forward/right/fast, -1 = backward/left/slow, 0 = neutral */
    val reactionDirection: Int = 0,
    /** Normalized intensity (0.5f..1.5f) scaling reactive amplitude */
    val reactionIntensity: Float = 1.0f,
    val stateEnteredAtMs: Long = 0L,
    /** 0L indicates a steady (non-expiring) state */
    val expiresAtMs: Long = 0L,
    val idleSinceMs: Long = 0L,
    /** Monotonic nonce so repeated controls (e.g., Next twice) always fire fresh physical impulses */
    val eventNonce: Long = 0L,
    val lastEventLabel: String = "IDLE"
) {
    fun progressAt(nowMs: Long): Float {
        if (!state.isTransientReaction || expiresAtMs <= stateEnteredAtMs) return 1f
        val duration = (expiresAtMs - stateEnteredAtMs).coerceAtLeast(1L).toFloat()
        return ((nowMs - stateEnteredAtMs).toFloat() / duration).coerceIn(0f, 1f)
    }
}

/**
 * Deterministic finite state machine managing transitions between idle, dozing, active groove,
 * buffering, playback errors, and transient media-control reactions for the 3D mascot companion.
 */
class MascotCompanionStateMachine(
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val _state = MutableStateFlow(
        MascotStateSnapshot(
            state = MascotCompanionState.IDLE_BREATHING,
            stateEnteredAtMs = clock(),
            idleSinceMs = clock()
        )
    )
    val state: StateFlow<MascotStateSnapshot> = _state.asStateFlow()

    fun dispatch(event: MascotPlaybackEvent): MascotStateSnapshot {
        val now = if (event is MascotPlaybackEvent.Tick) event.nowMs else clock()
        val next = reduce(_state.value, event, now)
        if (next != _state.value) {
            _state.value = next
        }
        return next
    }

    companion object {
        const val PLAY_BURST_MS = 1_150L
        const val PAUSE_SETTLE_MS = 850L
        const val SKIP_REACTION_MS = 950L
        const val SEEK_SCRUB_MS = 780L
        const val SHUFFLE_SPIN_MS = 1_100L
        const val REPEAT_NOD_MS = 900L
        const val SPEED_SHIFT_MS = 950L
        const val ERROR_REACTION_MS = 2_800L
        const val DOZE_AFTER_IDLE_MS = 18_000L

        /**
         * Pure state-transition reducer (side-effect free for deterministic unit testing).
         */
        fun reduce(
            current: MascotStateSnapshot,
            event: MascotPlaybackEvent,
            nowMs: Long
        ): MascotStateSnapshot {
            val nextNonce = current.eventNonce + 1L
            return when (event) {
                is MascotPlaybackEvent.PlayStarted -> MascotStateSnapshot(
                    state = MascotCompanionState.REACT_PLAY_BURST,
                    isPlaybackActive = true,
                    reactionDirection = 0,
                    reactionIntensity = 1.15f,
                    stateEnteredAtMs = nowMs,
                    expiresAtMs = nowMs + PLAY_BURST_MS,
                    idleSinceMs = 0L,
                    eventNonce = nextNonce,
                    lastEventLabel = "PLAY_START"
                )

                MascotPlaybackEvent.Resumed -> MascotStateSnapshot(
                    state = MascotCompanionState.REACT_PLAY_BURST,
                    isPlaybackActive = true,
                    reactionDirection = 0,
                    reactionIntensity = 1.0f,
                    stateEnteredAtMs = nowMs,
                    expiresAtMs = nowMs + PLAY_BURST_MS,
                    idleSinceMs = 0L,
                    eventNonce = nextNonce,
                    lastEventLabel = "RESUME"
                )

                MascotPlaybackEvent.Paused -> MascotStateSnapshot(
                    state = MascotCompanionState.REACT_PAUSE_SETTLE,
                    isPlaybackActive = false,
                    reactionDirection = 0,
                    reactionIntensity = 1.0f,
                    stateEnteredAtMs = nowMs,
                    expiresAtMs = nowMs + PAUSE_SETTLE_MS,
                    idleSinceMs = nowMs + PAUSE_SETTLE_MS,
                    eventNonce = nextNonce,
                    lastEventLabel = "PAUSE"
                )

                MascotPlaybackEvent.Stopped -> MascotStateSnapshot(
                    state = MascotCompanionState.IDLE_BREATHING,
                    isPlaybackActive = false,
                    reactionDirection = 0,
                    reactionIntensity = 1.0f,
                    stateEnteredAtMs = nowMs,
                    expiresAtMs = 0L,
                    idleSinceMs = nowMs,
                    eventNonce = nextNonce,
                    lastEventLabel = "STOP"
                )

                MascotPlaybackEvent.SkipNext -> MascotStateSnapshot(
                    state = MascotCompanionState.REACT_SKIP_NEXT,
                    isPlaybackActive = true,
                    reactionDirection = 1,
                    reactionIntensity = 1.15f,
                    stateEnteredAtMs = nowMs,
                    expiresAtMs = nowMs + SKIP_REACTION_MS,
                    idleSinceMs = 0L,
                    eventNonce = nextNonce,
                    lastEventLabel = "SKIP_NEXT"
                )

                MascotPlaybackEvent.SkipPrevious -> MascotStateSnapshot(
                    state = MascotCompanionState.REACT_SKIP_PREV,
                    isPlaybackActive = true,
                    reactionDirection = -1,
                    reactionIntensity = 1.15f,
                    stateEnteredAtMs = nowMs,
                    expiresAtMs = nowMs + SKIP_REACTION_MS,
                    idleSinceMs = 0L,
                    eventNonce = nextNonce,
                    lastEventLabel = "SKIP_PREV"
                )

                is MascotPlaybackEvent.SeekScrub -> MascotStateSnapshot(
                    state = MascotCompanionState.REACT_SEEK_SCRUB,
                    isPlaybackActive = current.isPlaybackActive,
                    reactionDirection = if (event.forward) 1 else -1,
                    reactionIntensity = 1.05f,
                    stateEnteredAtMs = nowMs,
                    expiresAtMs = nowMs + SEEK_SCRUB_MS,
                    idleSinceMs = if (current.isPlaybackActive) 0L else nowMs + SEEK_SCRUB_MS,
                    eventNonce = nextNonce,
                    lastEventLabel = if (event.forward) "SEEK_FWD" else "SEEK_REV"
                )

                is MascotPlaybackEvent.ShuffleToggled -> MascotStateSnapshot(
                    state = MascotCompanionState.REACT_SHUFFLE_SPIN,
                    isPlaybackActive = current.isPlaybackActive,
                    reactionDirection = if (event.enabled) 1 else -1,
                    reactionIntensity = if (event.enabled) 1.2f else 0.9f,
                    stateEnteredAtMs = nowMs,
                    expiresAtMs = nowMs + SHUFFLE_SPIN_MS,
                    idleSinceMs = if (current.isPlaybackActive) 0L else nowMs + SHUFFLE_SPIN_MS,
                    eventNonce = nextNonce,
                    lastEventLabel = if (event.enabled) "SHUFFLE_ON" else "SHUFFLE_OFF"
                )

                is MascotPlaybackEvent.RepeatCycled -> MascotStateSnapshot(
                    state = MascotCompanionState.REACT_REPEAT_NOD,
                    isPlaybackActive = current.isPlaybackActive,
                    reactionDirection = event.repeatMode.coerceIn(0, 2),
                    reactionIntensity = 1.0f,
                    stateEnteredAtMs = nowMs,
                    expiresAtMs = nowMs + REPEAT_NOD_MS,
                    idleSinceMs = if (current.isPlaybackActive) 0L else nowMs + REPEAT_NOD_MS,
                    eventNonce = nextNonce,
                    lastEventLabel = "REPEAT_${event.repeatMode}"
                )

                is MascotPlaybackEvent.SpeedChanged -> MascotStateSnapshot(
                    state = MascotCompanionState.REACT_SPEED_SHIFT,
                    isPlaybackActive = current.isPlaybackActive,
                    reactionDirection = when {
                        event.speed > 1.05f -> 1
                        event.speed < 0.95f -> -1
                        else -> 0
                    },
                    reactionIntensity = event.speed.coerceIn(0.5f, 1.8f),
                    stateEnteredAtMs = nowMs,
                    expiresAtMs = nowMs + SPEED_SHIFT_MS,
                    idleSinceMs = if (current.isPlaybackActive) 0L else nowMs + SPEED_SHIFT_MS,
                    eventNonce = nextNonce,
                    lastEventLabel = "SPEED"
                )

                MascotPlaybackEvent.BufferingStarted -> {
                    if (current.state == MascotCompanionState.BUFFERING) {
                        current
                    } else {
                        MascotStateSnapshot(
                            state = MascotCompanionState.BUFFERING,
                            isPlaybackActive = false,
                            reactionDirection = 0,
                            reactionIntensity = 1.0f,
                            stateEnteredAtMs = nowMs,
                            expiresAtMs = 0L,
                            idleSinceMs = 0L,
                            eventNonce = nextNonce,
                            lastEventLabel = "BUFFERING"
                        )
                    }
                }

                is MascotPlaybackEvent.BufferingEnded -> {
                    if (current.state != MascotCompanionState.BUFFERING) {
                        current
                    } else if (event.isPlaying) {
                        MascotStateSnapshot(
                            state = MascotCompanionState.REACT_PLAY_BURST,
                            isPlaybackActive = true,
                            reactionDirection = 0,
                            reactionIntensity = 1.0f,
                            stateEnteredAtMs = nowMs,
                            expiresAtMs = nowMs + PLAY_BURST_MS,
                            idleSinceMs = 0L,
                            eventNonce = nextNonce,
                            lastEventLabel = "BUFFER_READY_PLAY"
                        )
                    } else {
                        MascotStateSnapshot(
                            state = MascotCompanionState.IDLE_BREATHING,
                            isPlaybackActive = false,
                            reactionDirection = 0,
                            reactionIntensity = 1.0f,
                            stateEnteredAtMs = nowMs,
                            expiresAtMs = 0L,
                            idleSinceMs = nowMs,
                            eventNonce = nextNonce,
                            lastEventLabel = "BUFFER_READY_IDLE"
                        )
                    }
                }

                is MascotPlaybackEvent.PlaybackError -> MascotStateSnapshot(
                    state = MascotCompanionState.PLAYBACK_ERROR,
                    isPlaybackActive = false,
                    reactionDirection = -1,
                    reactionIntensity = 1.25f,
                    stateEnteredAtMs = nowMs,
                    expiresAtMs = nowMs + ERROR_REACTION_MS,
                    idleSinceMs = nowMs + ERROR_REACTION_MS,
                    eventNonce = nextNonce,
                    lastEventLabel = "ERROR"
                )

                MascotPlaybackEvent.UserInteractionWake -> {
                    if (current.isPlaybackActive) {
                        current
                    } else if (
                        current.state == MascotCompanionState.IDLE_DOZING ||
                        current.state == MascotCompanionState.PLAYBACK_ERROR
                    ) {
                        current.copy(
                            state = MascotCompanionState.IDLE_BREATHING,
                            reactionDirection = 0,
                            reactionIntensity = 1.0f,
                            stateEnteredAtMs = nowMs,
                            expiresAtMs = 0L,
                            idleSinceMs = nowMs,
                            eventNonce = nextNonce,
                            lastEventLabel = "WAKE"
                        )
                    } else if (current.state == MascotCompanionState.IDLE_BREATHING) {
                        // Reset idle doze clock whenever the user interacts with the mascot!
                        current.copy(idleSinceMs = nowMs)
                    } else {
                        current
                    }
                }

                is MascotPlaybackEvent.SyncPlaybackFlag -> {
                    if (event.isPlaying == current.isPlaybackActive) {
                        current
                    } else if (event.isPlaying) {
                        MascotStateSnapshot(
                            state = MascotCompanionState.REACT_PLAY_BURST,
                            isPlaybackActive = true,
                            reactionDirection = 0,
                            reactionIntensity = 1.0f,
                            stateEnteredAtMs = nowMs,
                            expiresAtMs = nowMs + PLAY_BURST_MS,
                            idleSinceMs = 0L,
                            eventNonce = nextNonce,
                            lastEventLabel = "SYNC_PLAY"
                        )
                    } else if (
                        current.state == MascotCompanionState.BUFFERING ||
                        current.state == MascotCompanionState.PLAYBACK_ERROR
                    ) {
                        // Preserve active buffering or error visual feedback instead of overwriting with pause!
                        current
                    } else {
                        MascotStateSnapshot(
                            state = MascotCompanionState.REACT_PAUSE_SETTLE,
                            isPlaybackActive = false,
                            reactionDirection = 0,
                            reactionIntensity = 0.95f,
                            stateEnteredAtMs = nowMs,
                            expiresAtMs = nowMs + PAUSE_SETTLE_MS,
                            idleSinceMs = nowMs + PAUSE_SETTLE_MS,
                            eventNonce = nextNonce,
                            lastEventLabel = "SYNC_PAUSE"
                        )
                    }
                }

                is MascotPlaybackEvent.Tick -> {
                    if (current.state.isTransientReaction && current.expiresAtMs > 0L && nowMs >= current.expiresAtMs) {
                        val settledState = if (current.isPlaybackActive) {
                            MascotCompanionState.PLAYING_GROOVE
                        } else {
                            MascotCompanionState.IDLE_BREATHING
                        }
                        current.copy(
                            state = settledState,
                            reactionDirection = 0,
                            reactionIntensity = 1.0f,
                            stateEnteredAtMs = nowMs,
                            expiresAtMs = 0L,
                            idleSinceMs = if (settledState == MascotCompanionState.IDLE_BREATHING) nowMs else 0L
                        )
                    } else if (
                        !current.isPlaybackActive &&
                        current.state == MascotCompanionState.IDLE_BREATHING &&
                        current.idleSinceMs > 0L &&
                        nowMs - current.idleSinceMs >= DOZE_AFTER_IDLE_MS
                    ) {
                        current.copy(
                            state = MascotCompanionState.IDLE_DOZING,
                            stateEnteredAtMs = nowMs,
                            expiresAtMs = 0L
                        )
                    } else {
                        current
                    }
                }
            }
        }
    }
}
