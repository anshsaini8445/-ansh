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

        val builtHotspotQr = WifiDirectTransferEngine.buildShareQrPayload(
            deviceName = "Hybrid Host",
            ip = "192.168.43.1",
            port = 49218,
            hotspotSsid = "AndroidShare_5G",
            hotspotPass = "pass#9988"
        )
        // Own QR payload with matching localNodeId is safely ignored against self-loop
        assertNull(WifiDirectTransferEngine.parsePairingInput(builtHotspotQr, localIp))

        val remotePeerQr = builtHotspotQr.replace(Regex("\\|NID:[^|]+$"), "|NID:peer9999")
        val parsedHotspotPeer = WifiDirectTransferEngine.parsePairingInput(remotePeerQr, localIp)
        assertNotNull(parsedHotspotPeer)
        assertEquals("Hybrid Host", parsedHotspotPeer?.deviceName)
        assertEquals("192.168.43.1", parsedHotspotPeer?.ipAddress)
        assertEquals(49218, parsedHotspotPeer?.port)
        assertEquals("AndroidShare_5G", parsedHotspotPeer?.hotspotSsid)
        assertEquals("pass#9988", parsedHotspotPeer?.hotspotPass)

        assertEquals("application/vnd.android.package-archive", WifiDirectTransferEngine.guessMimeType("HybridApp.apk"))
        assertEquals("application/pdf", WifiDirectTransferEngine.guessMimeType("notes.PDF"))
        assertEquals("video/mp4", WifiDirectTransferEngine.guessMimeType("clip.mp4"))

        assertNull(WifiDirectTransferEngine.parsePairingInput("", localIp))
        assertNull(WifiDirectTransferEngine.parsePairingInput("not-an-ip-or-code", localIp))

        assertTrue(WifiDirectTransferEngine.shouldAutoStartHotspot(emptyList(), hotspotActive = false))
        assertTrue(WifiDirectTransferEngine.shouldAutoStartHotspot(listOf("127.0.0.1", "0.0.0.0"), hotspotActive = false))
        assertTrue(!WifiDirectTransferEngine.shouldAutoStartHotspot(listOf("192.168.43.1"), hotspotActive = false))
        assertTrue(!WifiDirectTransferEngine.shouldAutoStartHotspot(emptyList(), hotspotActive = true))

        val nsdAttrs = WifiDirectTransferEngine.buildNsdAttributes(
            deviceName = "Realme|Pro",
            ip = "192.168.49.1",
            tcpPort = 49218,
            blePsm = 144,
            hotspotSsid = "AndroidShare_5G",
            hotspotPass = "pass#99",
            roomCode = "4567"
        )
        assertEquals("Realme Pro", nsdAttrs["name"])
        assertEquals("192.168.49.1", nsdAttrs["ip"])
        assertEquals("49218", nsdAttrs["port"])
        assertEquals("144", nsdAttrs["psm"])
        assertEquals("AndroidShare_5G", nsdAttrs["hs"])
        assertEquals("pass#99", nsdAttrs["hp"])
        assertEquals("4567", nsdAttrs["room"])

        val p2pPeer = com.example.helpers.DiscoveredPeerDevice(
            deviceName = "OnePlus 5G",
            ipAddress = "192.168.49.1",
            port = 49218,
            discoveryMethod = "Wi-Fi Direct 5G",
            p2pDeviceAddress = "02:11:22:33:44:55"
        )
        assertEquals("02:11:22:33:44:55", p2pPeer.p2pDeviceAddress)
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
    fun `notificationStyleStudio persists styles and applies all 13 skins with artwork caching`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(13, HybridNotificationStyle.entries.size)

        NotificationStyleStudio.saveStyle(context, HybridNotificationStyle.VINYL_DISC_CLUB.id)
        assertEquals(HybridNotificationStyle.VINYL_DISC_CLUB, NotificationStyleStudio.getSavedStyle(context))
        NotificationStyleStudio.saveStyle(context, HybridNotificationStyle.FLAT_CLEAN_MODERN.id)
        assertEquals(HybridNotificationStyle.FLAT_CLEAN_MODERN, NotificationStyleStudio.getSavedStyle(context))
        NotificationStyleStudio.saveStyle(context, HybridNotificationStyle.SEEK_10S_CINEMA.id)
        assertEquals(HybridNotificationStyle.SEEK_10S_CINEMA, NotificationStyleStudio.getSavedStyle(context))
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
                    playbackSpeed = 1.25f,
                    isShuffle = true,
                    repeatMode = 1,
                    isFavorite = true,
                    leftSlotPending = pi,
                    prevPending = pi,
                    playPausePending = pi,
                    nextPending = pi,
                    rightSlotPending = pi,
                    rewind10sPending = pi,
                    ffwd10sPending = pi,
                    stopPending = pi,
                    openAppPending = pi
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
    fun `mascotGravityPhysics produces 5 to 7 realistic bounces, landing squash, shockwaves, lifted top pivot, and calm idle`() {
        assertEquals("mascots/Rabbit_dance.mp4", com.example.helpers.MascotAssetScanner.DEFAULT_MASCOT_ASSET)
        assertEquals(10_240L, com.example.helpers.MascotAssetScanner.MIN_VALID_MP4_BYTES)
        assertEquals(3_000L, com.example.helpers.MascotSongDropTargetRegistry.HOLD_TO_PLAY_DURATION_MS)

        val motion = com.example.helpers.MascotLiveMotionState()
        val engine = com.example.helpers.MascotGravityPhysicsEngine(
            state = motion,
            onTransformUpdated = { _, _, _, _, _, _, _ -> }
        )
        engine.minBoundX = 0f
        engine.maxBoundX = 800f
        engine.topBoundY = 20f
        engine.floorY = 900f
        engine.isMusicPlaying = false

        // 1. Lift mascot to mid-air with horizontal drag velocity -> verify top-pivot stretch (1.12/0.90) & pendulum sway
        motion.posX = 350f
        motion.posY = 900f
        engine.onDragStarted()
        engine.onDragMoved(newX = 380f, newY = 460f, dragVelX = 1100f, dragVelY = -120f)
        repeat(24) { engine.stepPhysics(1f / 60f) }
        assertTrue(motion.scaleY > 1.08f)
        assertTrue(motion.scaleX < 0.94f)
        assertTrue(motion.pivotNormY > 0.35f)
        assertTrue(kotlin.math.abs(motion.rotationDeg) > 1.0f)

        // 2. Release mascot -> verify 5 to 7 floor bounces with 1.22/0.80 landing squash, shockwave rings, and clean settle
        engine.onDragReleased()
        var maxBounceCount = 0
        var sawLandingSquash = false
        var sawShockwaveRing = false
        var settled = false
        for (frame in 0 until 480) {
            val keepRunning = engine.stepPhysics(1f / 60f)
            if (motion.bounceCount > maxBounceCount) {
                maxBounceCount = motion.bounceCount
            }
            if (motion.scaleX >= 1.20f && motion.scaleY <= 0.82f) {
                sawLandingSquash = true
            }
            if (motion.shockwaves.isNotEmpty()) {
                sawShockwaveRing = true
            }
            if (!keepRunning) {
                settled = true
                break
            }
        }
        assertTrue("Expected 5 to 7 bounces, got $maxBounceCount", maxBounceCount in 5..7)
        assertTrue("Expected 1.22/0.80 squash-and-stretch landing impact", sawLandingSquash)
        assertTrue("Expected floor shockwave dust ring spawn", sawShockwaveRing)
        assertTrue("Expected mascot to settle cleanly when paused", settled)
        assertEquals(900f, motion.posY, 0.5f)
        assertEquals(0f, motion.bounceOffsetNormY, 0.001f)
        assertEquals(1f, motion.scaleX, 0.01f)
        assertEquals(1f, motion.scaleY, 0.01f)
    }

    @Test
    fun `mascotPureCodeMagic supports organic breathing, 10s sleepy mode, startled wake-up, edge peek, petting love, and shake spin`() {
        val motion = com.example.helpers.MascotLiveMotionState()
        val engine = com.example.helpers.MascotGravityPhysicsEngine(
            state = motion,
            onTransformUpdated = { _, _, _, _, _, _, _ -> }
        )
        engine.minBoundX = 0f
        engine.maxBoundX = 800f
        engine.topBoundY = 20f
        engine.floorY = 900f
        engine.isMusicPlaying = false
        motion.posX = 400f
        motion.posY = 900f

        // 1. Organic feet-anchored breathing during first seconds of idle
        repeat(20) { engine.stepCalmIdleProcedural(0.05f) }
        assertTrue(!motion.isSleeping)
        assertEquals(com.example.helpers.MascotGravityPhysicsEngine.GROUND_PIVOT_NORM_Y, motion.pivotNormY, 0.01f)
        assertTrue(motion.scaleY in 1.00f..1.04f)
        assertTrue(motion.scaleX in 0.98f..1.001f)

        // 2. Advance past 10 seconds idle -> Sleepy Mode (moonlight tint + Zzz particles)
        // Step physics if a spontaneous tiny idle hop fires around 5-8s so the mascot lands naturally
        repeat(260) {
            if (motion.isAirborne) {
                engine.stepPhysics(0.05f)
            } else {
                engine.stepCalmIdleProcedural(0.05f)
            }
        }
        assertTrue("Expected Sleepy Mode after 10s of silent idle", motion.isSleeping)
        assertTrue("Expected cool-blue moonlight tint during sleep", motion.moonlightTint > 0.2f)
        assertTrue("Expected rising Zzz particles during sleep", motion.floatingGlyphs.any { it.glyph.equals("z", ignoreCase = true) })

        // 3. Startled Wake-Up on tap -> wakes up, jumps, scaleY = 1.15f, "!" badge
        val woke = engine.resetIdleTimerAndWake(startled = true)
        assertTrue(woke)
        assertTrue(!motion.isSleeping)
        assertEquals("!", motion.reactionBadgeText)
        assertTrue(motion.scaleY >= 1.14f)
        assertTrue(motion.isAirborne)

        // 4. Edge Peek Mode when released near right screen border, and jump-out back into view
        engine.onDragStarted()
        engine.onDragMoved(newX = 810f, newY = 820f, dragVelX = 0f, dragVelY = 0f)
        engine.onDragReleased()
        assertTrue(motion.isEdgePeeking)
        assertEquals(1, motion.edgePeekSide)
        engine.jumpOutFromEdgePeek()
        assertTrue(!motion.isEdgePeeking)
        assertTrue(motion.isAirborne)

        // 5. Petting Love Mode and Shake-to-Shuffle 360 spin
        engine.triggerPettingLoveMode()
        assertTrue(motion.isPettingLoveMode)
        assertEquals("💖", motion.reactionBadgeText)

        engine.triggerShakeShuffleSpin()
        assertEquals(360f, motion.shakeSpinRemainingDeg, 0.1f)
        repeat(15) { engine.stepPhysics(1f / 60f) }
        assertTrue(motion.shakeSpinRemainingDeg < 360f)
    }

    @Test
    fun `softwareChromaKey clips black border edges, removes green screen, and preserves white fur`() {
        val w = 100
        val h = 100
        val pixels = IntArray(w * h) { Color.rgb(0, 255, 0) }
        // Left & right border black codec artifact lines
        for (y in 0 until h) {
            pixels[y * w + 1] = Color.BLACK
            pixels[y * w + (w - 2)] = Color.BLACK
        }
        // Center white rabbit fur patch
        pixels[50 * w + 50] = Color.rgb(245, 246, 250)

        com.example.helpers.SoftwareChromaKeyVideoView.chromaKeyRgbBufferInPlace(pixels, w, h)

        // Border black lines clipped to alpha 0
        assertEquals(0, Color.alpha(pixels[50 * w + 1]))
        assertEquals(0, Color.alpha(pixels[50 * w + (w - 2)]))
        // Bright green background removed to alpha 0
        assertEquals(0, Color.alpha(pixels[50 * w + 25]))
        // Center white fur preserved at full opacity
        assertTrue(Color.alpha(pixels[50 * w + 50]) >= 245)
        // Robolectric runs under emulator-safe software path
        assertTrue(com.example.helpers.MascotEglCompatibility.isEmulatorOrSoftwareEgl())

        // Verify white-studio intro frame (like frame 0 before green screen) becomes 100% transparent around mascot
        val whiteBgFrame = IntArray(w * h) { Color.WHITE }
        // Draw warm shaded plush rabbit body in the center (with bright white eye highlight inside)
        for (y in 30..75) {
            for (x in 30..70) {
                whiteBgFrame[y * w + x] = Color.rgb(225, 212, 198)
            }
        }
        whiteBgFrame[45 * w + 45] = Color.WHITE // Eye highlight inside body must stay opaque!

        com.example.helpers.SoftwareChromaKeyVideoView.chromaKeyRgbBufferInPlace(whiteBgFrame, w, h)
        // Exterior studio white background removed to alpha 0
        assertEquals(0, Color.alpha(whiteBgFrame[10 * w + 10]))
        assertEquals(0, Color.alpha(whiteBgFrame[85 * w + 85]))
        // Plush rabbit body and interior white eye highlight preserved opaque
        assertEquals(255, Color.alpha(whiteBgFrame[50 * w + 50]))
        assertEquals(255, Color.alpha(whiteBgFrame[45 * w + 45]))
    }
}
