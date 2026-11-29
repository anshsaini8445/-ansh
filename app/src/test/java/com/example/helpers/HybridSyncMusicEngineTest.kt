package com.example.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HybridSyncMusicEngineTest {

    @Before
    fun resetEngineState() {
        HybridSyncMusicEngine.stopParty()
    }

    @Test
    fun estimateClockOffsetMs_calculatesSymmetricRttAndOffset() {
        val (rtt, offset) = HybridSyncMusicEngine.estimateClockOffsetMs(
            clientSentMs = 10_000L,
            hostTimeMs = 15_020L,
            clientRecvMs = 10_040L
        )
        assertEquals(40L, rtt)
        // Client midpoint is 10_020; host time is 15_020 => offset is +5000ms
        assertEquals(5_000L, offset)
    }

    @Test
    fun computeMedianLong_filtersNetworkJitterOutliers() {
        val samples = listOf(14L, 16L, 280L, 15L, 18L, 12L, 17L)
        val median = HybridSyncMusicEngine.computeMedianLong(samples)
        assertEquals(16L, median)
    }

    @Test
    fun computeSyncQuality_classifiesLockedGoodAdjustingAndReconnecting() {
        assertEquals(
            SyncQualityLevel.LOCKED,
            HybridSyncMusicEngine.computeSyncQuality(absDriftMs = 18L, rttMs = 24L, isReconnecting = false)
        )
        assertEquals(
            SyncQualityLevel.GOOD,
            HybridSyncMusicEngine.computeSyncQuality(absDriftMs = 75L, rttMs = 95L, isReconnecting = false)
        )
        assertEquals(
            SyncQualityLevel.ADJUSTING,
            HybridSyncMusicEngine.computeSyncQuality(absDriftMs = 210L, rttMs = 40L, isReconnecting = false)
        )
        assertEquals(
            SyncQualityLevel.RECONNECTING,
            HybridSyncMusicEngine.computeSyncQuality(absDriftMs = 5L, rttMs = 10L, isReconnecting = true)
        )
    }

    @Test
    fun speakerChannel_wireParsingAndCyclingWorkCleanly() {
        assertEquals(SyncSpeakerChannel.LEFT, SyncSpeakerChannel.fromWireName("LEFT"))
        assertEquals(SyncSpeakerChannel.RIGHT, SyncSpeakerChannel.fromWireName("right"))
        assertEquals(SyncSpeakerChannel.SUB_BASS, SyncSpeakerChannel.fromWireName("SUB_BASS"))
        assertEquals(SyncSpeakerChannel.STEREO, SyncSpeakerChannel.fromWireName("unknown"))

        assertEquals(SyncSpeakerChannel.LEFT, SyncSpeakerChannel.STEREO.next())
        assertEquals(SyncSpeakerChannel.RIGHT, SyncSpeakerChannel.LEFT.next())
        assertEquals(SyncSpeakerChannel.SUB_BASS, SyncSpeakerChannel.RIGHT.next())
        assertEquals(SyncSpeakerChannel.STEREO, SyncSpeakerChannel.SUB_BASS.next())
    }

    @Test
    fun parseSyncLine_parsesNormalAndForceHardSyncFlags() {
        val normLine = "SYNC|track_42|Kesariya|Arijit|245000|60000|true|1.0|tok99|${System.currentTimeMillis()}|NORM"
        val normState = HybridSyncMusicEngine.parseSyncLine(normLine) { tok -> "http://192.168.43.1:49322/track/$tok" }
        assertNotNull(normState)
        assertEquals("track_42", normState!!.trackId)
        assertEquals("Kesariya", normState.title)
        assertTrue(normState.isPlaying)
        assertFalse(normState.forceHardSync)
        assertEquals("http://192.168.43.1:49322/track/tok99", normState.streamUrlOrLocalPath)

        val forceLine = "SYNC|track_42|Kesariya|Arijit|245000|60000|true|1.0|tok99|${System.currentTimeMillis()}|FORCE"
        val forceState = HybridSyncMusicEngine.parseSyncLine(forceLine) { tok -> "http://192.168.43.1:49322/track/$tok" }
        assertNotNull(forceState)
        assertTrue(forceState!!.forceHardSync)
    }

    @Test
    fun parseQrOrManualInput_parsesHmp1QrAndDirectIp() {
        val qr = HybridSyncMusicEngine.parseQrOrManualInput("HMP1|192.168.43.1|49321|49322|7482|Pixel 9")
        assertNotNull(qr)
        assertEquals("192.168.43.1", qr!!.hostIp)
        assertEquals(49321, qr.ctrlPort)
        assertEquals(49322, qr.streamPort)
        assertEquals("7482", qr.roomCode)
        assertEquals("Pixel 9", qr.hostName)

        val directIp = HybridSyncMusicEngine.parseQrOrManualInput("192.168.1.45")
        assertNotNull(directIp)
        assertEquals("192.168.1.45", directIp!!.hostIp)
    }
}
