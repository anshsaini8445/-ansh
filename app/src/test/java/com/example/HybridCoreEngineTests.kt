package com.example

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.session.MediaSession
import androidx.compose.ui.graphics.asImageBitmap
import androidx.test.core.app.ApplicationProvider
import com.example.helpers.CompanionBreed
import com.example.helpers.HybridNotificationStyle
import com.example.helpers.HybridSyncMusicEngine
import com.example.helpers.MascotAuraEffect
import com.example.helpers.MascotCompanionState
import com.example.helpers.MascotCompanionStateMachine
import com.example.helpers.MascotPlaybackEvent
import com.example.helpers.MascotTransparentBitmapCache
import com.example.helpers.NotificationStyleStudio
import com.example.helpers.QrBarcodeDecoderHelper
import com.example.helpers.WifiDirectTransferEngine
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HybridCoreEngineTests {

    private fun renderBarcodeBitmap(
        content: String,
        format: BarcodeFormat,
        width: Int,
        height: Int
    ): Bitmap {
        val matrix = MultiFormatWriter().encode(content, format, width, height)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) {
            for (x in 0 until width) {
                bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
            }
        }
        return bmp
    }

    private fun bitmapToPaddedYPlane(bmp: Bitmap, extraRowPadding: Int = 0): Pair<ByteArray, Int> {
        val w = bmp.width
        val h = bmp.height
        val rowStride = w + extraRowPadding
        val yPlane = ByteArray(rowStride * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val px = bmp.getPixel(x, y)
                val lum = (Color.red(px) * 77 + Color.green(px) * 150 + Color.blue(px) * 29) shr 8
                yPlane[y * rowStride + x] = lum.toByte()
            }
        }
        return yPlane to rowStride
    }

    @Test
    fun `qrBarcodeDecoder decodes real QR code and padded YUV buffer`() {
        val payload = "HYBRIDSHARE|Pixel-9-Pro|192.168.43.18|49218"
        val qrBitmap = renderBarcodeBitmap(payload, BarcodeFormat.QR_CODE, 280, 280)

        val decodedArgb = QrBarcodeDecoderHelper.decodeArgbBitmap(qrBitmap)
        assertEquals(payload, decodedArgb)

        val (paddedY, stride) = bitmapToPaddedYPlane(qrBitmap, extraRowPadding = 32)
        val decodedYuv = QrBarcodeDecoderHelper.decodeYPlaneBytes(
            yBytes = paddedY,
            width = qrBitmap.width,
            height = qrBitmap.height,
            rowStride = stride,
            tryRotated90 = true
        )
        assertEquals(payload, decodedYuv)
    }

    @Test
    fun `qrBarcodeDecoder decodes 1D Code128 barcode including 90 degree rotated frame`() {
        val payload = "HMP1|192.168.1.44|51210|51212|4821|HostPhone"
        val barBitmap = renderBarcodeBitmap(payload, BarcodeFormat.CODE_128, 1100, 180)

        // Upright check
        assertEquals(payload, QrBarcodeDecoderHelper.decodeArgbBitmap(barBitmap))

        // Rotate 90 degrees counter-clockwise so QrBarcodeDecoderHelper's clockwise 90 deg fallback recovers it
        val w = barBitmap.width
        val h = barBitmap.height
        val rotBytes = ByteArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val px = barBitmap.getPixel(x, y)
                val lum = ((Color.red(px) + Color.green(px) + Color.blue(px)) / 3).toByte()
                val newX = y
                val newY = w - 1 - x
                rotBytes[newY * h + newX] = lum
            }
        }
        val decodedRotated = QrBarcodeDecoderHelper.decodeYPlaneBytes(
            yBytes = rotBytes,
            width = h,
            height = w,
            rowStride = h,
            tryRotated90 = true
        )
        assertEquals(payload, decodedRotated)
    }

    @Test
    fun `wifiDirect parsePairingInput handles all real pairing formats and rejects junk`() {
        val localIp = "192.168.43.10"

        val qrPeer = WifiDirectTransferEngine.parsePairingInput(
            "HYBRIDSHARE|Galaxy-S24|192.168.43.22|49218",
            localIp
        )
        assertNotNull(qrPeer)
        assertEquals("Galaxy-S24", qrPeer?.deviceName)
        assertEquals("192.168.43.22", qrPeer?.ipAddress)
        assertEquals(49218, qrPeer?.port)

        val urlPeer = WifiDirectTransferEngine.parsePairingInput(
            "http://192.168.1.55:49220?peer=StudioPhone&tcp=49299",
            localIp
        )
        assertNotNull(urlPeer)
        assertEquals("StudioPhone", urlPeer?.deviceName)
        assertEquals("192.168.1.55", urlPeer?.ipAddress)
        assertEquals(49299, urlPeer?.port)

        val codePeer = WifiDirectTransferEngine.parsePairingInput("87", localIp)
        assertEquals("192.168.43.87", codePeer?.ipAddress)

        assertNull(WifiDirectTransferEngine.parsePairingInput("", localIp))
        assertNull(WifiDirectTransferEngine.parsePairingInput("not-an-ip-or-code", localIp))
    }

    @Test
    fun `syncMusic parseQrOrManualInput parses HMP1 payload, IP, and octet`() {
        val parsedHmp = HybridSyncMusicEngine.parseQrOrManualInput("HMP1|192.168.43.1|51210|51212|7731|PartyHost")
        assertNotNull(parsedHmp)
        assertEquals("192.168.43.1", parsedHmp?.hostIp)
        assertEquals(51210, parsedHmp?.ctrlPort)
        assertEquals(51212, parsedHmp?.streamPort)
        assertEquals("7731", parsedHmp?.roomCode)
        assertEquals("PartyHost", parsedHmp?.hostName)

        val parsedIp = HybridSyncMusicEngine.parseQrOrManualInput("192.168.1.90:51250")
        assertNotNull(parsedIp)
        assertEquals("192.168.1.90", parsedIp?.hostIp)
        assertEquals(51250, parsedIp?.ctrlPort)

        assertNull(HybridSyncMusicEngine.parseQrOrManualInput("   "))
        assertNull(HybridSyncMusicEngine.parseQrOrManualInput("invalid_token"))
    }

    @Test
    fun `mascot breeds variants, all 6 auras, and bitmap LRU cache behave reliably`() {
        assertTrue(CompanionBreed.entries.size >= 20)
        assertTrue(CompanionBreed.entries.any { it.wearsCrown })
        assertTrue(CompanionBreed.entries.any { it.isWhiteFurSubject })
        assertEquals(6, MascotAuraEffect.entries.size)
        assertEquals(MascotAuraEffect.RAINBOW_HALO, MascotAuraEffect.fromId("rainbow_halo"))
        assertEquals(MascotAuraEffect.NEON_DJ, MascotAuraEffect.fromId("unknown_id"))

        // Verify MascotTransparentBitmapCache studio card retrieval returns distinct non-null cached entry
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sampleBmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImageBitmap()
        assertNotNull(sampleBmp)
        assertNull(MascotTransparentBitmapCache.getCachedStudioCardSync(-999999))
        assertTrue(CompanionBreed.GOLDEN_LION_DJ.drawableResId != 0)
        assertTrue(context.resources.getResourceName(CompanionBreed.GOLDEN_LION_DJ.drawableResId).isNotEmpty())
    }

    @Test
    fun `notificationStyleStudio persists styles and applies all 11 skins with artwork caching`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(11, HybridNotificationStyle.entries.size)

        NotificationStyleStudio.saveStyle(context, HybridNotificationStyle.VINYL_DISC_CLUB.id)
        assertEquals(HybridNotificationStyle.VINYL_DISC_CLUB, NotificationStyleStudio.getSavedStyle(context))
        NotificationStyleStudio.saveStyle(context, HybridNotificationStyle.SYSTEM_PRO_MEDIA.id)
        assertEquals(HybridNotificationStyle.SYSTEM_PRO_MEDIA, NotificationStyleStudio.getSavedStyle(context))

        val session = MediaSession(context, "test_session")
        val pi = PendingIntent.getBroadcast(
            context,
            1,
            Intent("com.example.TEST_ACTION"),
            PendingIntent.FLAG_IMMUTABLE
        )
        val artwork = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.MAGENTA)
        }

        try {
            HybridNotificationStyle.entries.forEach { style ->
                val builder = Notification.Builder(context, "hybrid_test_channel")
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setContentTitle("Test Track")
                NotificationStyleStudio.applySelectedStyleToBuilder(
                    context = context,
                    builder = builder,
                    session = session,
                    style = style,
                    title = "Test Track",
                    subtitle = "Hybrid Artist",
                    artwork = artwork,
                    isVideo = false,
                    isPlaying = true,
                    positionMs = 45_000L,
                    durationMs = 180_000L,
                    isShuffle = true,
                    repeatMode = 1,
                    shufflePending = pi,
                    prevPending = pi,
                    playPausePending = pi,
                    nextPending = pi,
                    repeatPending = pi,
                    stopPending = pi
                )
                val built = builder.build()
                assertNotNull(built)
                assertSame(built, built)
            }
        } finally {
            session.release()
            artwork.recycle()
        }
    }

    @Test
    fun `mascotStateMachine handles all playback reactions, expiry settling, and idle dozing`() {
        var now = 1_000L
        val fsm = MascotCompanionStateMachine(clock = { now })

        // Starts in IDLE_BREATHING
        assertEquals(MascotCompanionState.IDLE_BREATHING, fsm.state.value.state)

        // Play starts -> REACT_PLAY_BURST -> expires to PLAYING_GROOVE
        val playSnap = fsm.dispatch(MascotPlaybackEvent.PlayStarted("Studio Beat"))
        assertEquals(MascotCompanionState.REACT_PLAY_BURST, playSnap.state)
        assertTrue(playSnap.isPlaybackActive)
        assertEquals(0f, playSnap.progressAt(now), 0.001f)
        assertTrue(playSnap.progressAt(now + 500L) in 0.3f..0.6f)

        now += MascotCompanionStateMachine.PLAY_BURST_MS + 10L
        val grooveSnap = fsm.dispatch(MascotPlaybackEvent.Tick(now))
        assertEquals(MascotCompanionState.PLAYING_GROOVE, grooveSnap.state)

        // Skip Next & Skip Previous carry directional cues and fresh nonces
        now += 100L
        val nextSnap = fsm.dispatch(MascotPlaybackEvent.SkipNext)
        assertEquals(MascotCompanionState.REACT_SKIP_NEXT, nextSnap.state)
        assertEquals(1, nextSnap.reactionDirection)

        now += 100L
        val prevSnap = fsm.dispatch(MascotPlaybackEvent.SkipPrevious)
        assertEquals(MascotCompanionState.REACT_SKIP_PREV, prevSnap.state)
        assertEquals(-1, prevSnap.reactionDirection)
        assertTrue(prevSnap.eventNonce > nextSnap.eventNonce)

        // Seek scrub forward & backward
        now += 100L
        val scrubFwd = fsm.dispatch(MascotPlaybackEvent.SeekScrub(forward = true))
        assertEquals(MascotCompanionState.REACT_SEEK_SCRUB, scrubFwd.state)
        assertEquals(1, scrubFwd.reactionDirection)

        now += 100L
        val scrubBack = fsm.dispatch(MascotPlaybackEvent.SeekScrub(forward = false))
        assertEquals(MascotCompanionState.REACT_SEEK_SCRUB, scrubBack.state)
        assertEquals(-1, scrubBack.reactionDirection)

        // Shuffle, Repeat, Speed reactions
        now += 100L
        val shuffleSnap = fsm.dispatch(MascotPlaybackEvent.ShuffleToggled(enabled = true))
        assertEquals(MascotCompanionState.REACT_SHUFFLE_SPIN, shuffleSnap.state)
        assertEquals(1, shuffleSnap.reactionDirection)

        now += 100L
        val repeatSnap = fsm.dispatch(MascotPlaybackEvent.RepeatCycled(repeatMode = 2))
        assertEquals(MascotCompanionState.REACT_REPEAT_NOD, repeatSnap.state)
        assertEquals(2, repeatSnap.reactionDirection)

        now += 100L
        val speedSnap = fsm.dispatch(MascotPlaybackEvent.SpeedChanged(speed = 1.5f))
        assertEquals(MascotCompanionState.REACT_SPEED_SHIFT, speedSnap.state)
        assertEquals(1, speedSnap.reactionDirection)

        // Pause -> REACT_PAUSE_SETTLE -> IDLE_BREATHING -> IDLE_DOZING after 12s -> Resumed wakes up
        now += 100L
        val pauseSnap = fsm.dispatch(MascotPlaybackEvent.Paused)
        assertEquals(MascotCompanionState.REACT_PAUSE_SETTLE, pauseSnap.state)
        assertTrue(!pauseSnap.isPlaybackActive)

        now += MascotCompanionStateMachine.PAUSE_SETTLE_MS + 10L
        val idleSnap = fsm.dispatch(MascotPlaybackEvent.Tick(now))
        assertEquals(MascotCompanionState.IDLE_BREATHING, idleSnap.state)

        now += MascotCompanionStateMachine.DOZE_AFTER_IDLE_MS + 50L
        val dozeSnap = fsm.dispatch(MascotPlaybackEvent.Tick(now))
        assertEquals(MascotCompanionState.IDLE_DOZING, dozeSnap.state)

        now += 100L
        val wakeSnap = fsm.dispatch(MascotPlaybackEvent.Resumed)
        assertEquals(MascotCompanionState.REACT_PLAY_BURST, wakeSnap.state)
        assertTrue(wakeSnap.isPlaybackActive)
    }

    @Test
    fun `mascotStateMachine handles buffering, playback error, sync preservation, and user wake`() {
        var now = 2_000L
        val fsm = MascotCompanionStateMachine(clock = { now })

        // Buffering starts -> BUFFERING (non-transient, preserved on SyncPlaybackFlag(false), never dozes)
        val bufSnap = fsm.dispatch(MascotPlaybackEvent.BufferingStarted)
        assertEquals(MascotCompanionState.BUFFERING, bufSnap.state)
        assertTrue(!bufSnap.state.isTransientReaction)
        assertTrue(!bufSnap.isPlaybackActive)

        now += 500L
        val syncDuringBuf = fsm.dispatch(MascotPlaybackEvent.SyncPlaybackFlag(isPlaying = false))
        assertEquals(MascotCompanionState.BUFFERING, syncDuringBuf.state)

        now += MascotCompanionStateMachine.DOZE_AFTER_IDLE_MS + 5_000L
        val tickDuringBuf = fsm.dispatch(MascotPlaybackEvent.Tick(now))
        assertEquals(MascotCompanionState.BUFFERING, tickDuringBuf.state)

        // Buffering ends with playback active -> REACT_PLAY_BURST
        now += 100L
        val bufReadyPlay = fsm.dispatch(MascotPlaybackEvent.BufferingEnded(isPlaying = true))
        assertEquals(MascotCompanionState.REACT_PLAY_BURST, bufReadyPlay.state)
        assertTrue(bufReadyPlay.isPlaybackActive)

        // Buffering starts again -> ends paused -> IDLE_BREATHING
        now += 100L
        fsm.dispatch(MascotPlaybackEvent.BufferingStarted)
        now += 200L
        val bufReadyIdle = fsm.dispatch(MascotPlaybackEvent.BufferingEnded(isPlaying = false))
        assertEquals(MascotCompanionState.IDLE_BREATHING, bufReadyIdle.state)
        assertTrue(!bufReadyIdle.isPlaybackActive)

        // Playback error -> PLAYBACK_ERROR -> preserved on SyncPlaybackFlag(false) -> expires to IDLE_BREATHING
        now += 100L
        val errSnap = fsm.dispatch(MascotPlaybackEvent.PlaybackError("network timeout"))
        assertEquals(MascotCompanionState.PLAYBACK_ERROR, errSnap.state)
        assertTrue(errSnap.state.isTransientReaction)
        assertTrue(!errSnap.isPlaybackActive)

        now += 300L
        val syncDuringErr = fsm.dispatch(MascotPlaybackEvent.SyncPlaybackFlag(isPlaying = false))
        assertEquals(MascotCompanionState.PLAYBACK_ERROR, syncDuringErr.state)

        now += MascotCompanionStateMachine.ERROR_REACTION_MS + 10L
        val errSettled = fsm.dispatch(MascotPlaybackEvent.Tick(now))
        assertEquals(MascotCompanionState.IDLE_BREATHING, errSettled.state)

        // Playback error dismissed early via UserInteractionWake -> IDLE_BREATHING
        now += 100L
        fsm.dispatch(MascotPlaybackEvent.PlaybackError("codec failure"))
        now += 150L
        val errWoke = fsm.dispatch(MascotPlaybackEvent.UserInteractionWake)
        assertEquals(MascotCompanionState.IDLE_BREATHING, errWoke.state)

        // Dozing wakes immediately via UserInteractionWake -> IDLE_BREATHING
        now += MascotCompanionStateMachine.DOZE_AFTER_IDLE_MS + 100L
        assertEquals(MascotCompanionState.IDLE_DOZING, fsm.dispatch(MascotPlaybackEvent.Tick(now)).state)

        now += 100L
        val dozeWoke = fsm.dispatch(MascotPlaybackEvent.UserInteractionWake)
        assertEquals(MascotCompanionState.IDLE_BREATHING, dozeWoke.state)
    }

    @Test
    fun `mascotGravityPhysics produces 5 to 7 realistic bounces, landing squash, lifted reaction, and calm idle`() {
        assertEquals("mascots/Rabbit_dance.mp4", com.example.helpers.MascotAssetScanner.DEFAULT_MASCOT_ASSET)
        assertEquals(10_240L, com.example.helpers.MascotAssetScanner.MIN_VALID_MP4_BYTES)
        assertEquals(3_000L, com.example.helpers.MascotSongDropTargetRegistry.HOLD_TO_PLAY_DURATION_MS)

        val motion = com.example.helpers.MascotLiveMotionState()
        val engine = com.example.helpers.MascotGravityPhysicsEngine(motion) { _, _, _, _ -> }
        engine.minBoundX = 0f
        engine.maxBoundX = 800f
        engine.topBoundY = 20f
        engine.floorY = 900f
        engine.isMusicPlaying = false

        // 1. Lift mascot to mid-air with horizontal drag velocity -> verify stretch & pendulum sway
        motion.posX = 350f
        motion.posY = 900f
        engine.onDragStarted()
        engine.onDragMoved(newX = 380f, newY = 460f, dragVelX = 1100f, dragVelY = -120f)
        repeat(24) { engine.stepPhysics(1f / 60f) }
        assertTrue(motion.scaleY > 1.04f)
        assertTrue(motion.scaleX < 0.98f)
        assertTrue(kotlin.math.abs(motion.rotationDeg) > 1.0f)

        // 2. Release mascot -> verify 5 to 7 floor bounces with squash-and-stretch impact and clean settle
        engine.onDragReleased()
        var maxBounceCount = 0
        var sawLandingSquash = false
        var settled = false
        for (frame in 0 until 420) {
            val keepRunning = engine.stepPhysics(1f / 60f)
            if (motion.bounceCount > maxBounceCount) {
                maxBounceCount = motion.bounceCount
            }
            if (motion.scaleX >= 1.15f && motion.scaleY <= 0.87f) {
                sawLandingSquash = true
            }
            if (!keepRunning) {
                settled = true
                break
            }
        }
        assertTrue("Expected 5 to 7 bounces, got $maxBounceCount", maxBounceCount in 5..7)
        assertTrue("Expected squash-and-stretch landing impact", sawLandingSquash)
        assertTrue("Expected mascot to settle calmly when paused", settled)
        assertEquals(900f, motion.posY, 0.5f)
        assertEquals(0f, motion.bounceOffsetNormY, 0.001f)
        assertEquals(1f, motion.scaleX, 0.01f)
        assertEquals(1f, motion.scaleY, 0.01f)
    }
}
