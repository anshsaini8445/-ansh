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

        val escapedLine = "SYNC|trk%7C1|Love%7CMix 100%25|DJ%7CPro|180000|12000|true|1.0|tok77|${System.currentTimeMillis()}|NORM"
        val escapedState = HybridSyncMusicEngine.parseSyncLine(escapedLine) { tok -> "http://192.168.43.1:49322/track/$tok" }
        assertNotNull(escapedState)
        assertEquals("trk|1", escapedState!!.trackId)
        assertEquals("Love|Mix 100%", escapedState.title)
        assertEquals("DJ|Pro", escapedState.artist)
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

        val hsQr = HybridSyncMusicEngine.parseQrOrManualInput(
            "HMP1|192.168.43.1|49321|49322|8412|Pixel+DJ|0|HS:Hybrid+Party+5G|HP:pass%23123"
        )
        assertNotNull(hsQr)
        assertEquals("192.168.43.1", hsQr!!.hostIp)
        assertEquals("Hybrid Party 5G", hsQr.hotspotSsid)
        assertEquals("pass#123", hsQr.hotspotPass)
    }

    @Test
    fun setGuestManualOffsetMs_clampsRangeAndAdjustsParsedSyncPosition() {
        HybridSyncMusicEngine.setGuestManualOffsetMs(950)
        assertEquals(500, HybridSyncMusicEngine.guestManualOffsetMs.value)

        HybridSyncMusicEngine.setGuestManualOffsetMs(-950)
        assertEquals(-500, HybridSyncMusicEngine.guestManualOffsetMs.value)

        HybridSyncMusicEngine.setGuestManualOffsetMs(150)
        val syncState = HybridSyncMusicEngine.parseSyncLine(
            "SYNC|t1|Beat|Artist|180000|10000|true|1.0|tok1|${System.currentTimeMillis()}|NORM"
        ) { "http://192.168.43.1:49322/track/$it" }
        assertNotNull(syncState)
        assertTrue(syncState!!.positionMs >= 10_150L)

        HybridSyncMusicEngine.setGuestManualOffsetMs(0)
        val builtQr = HybridSyncMusicEngine.buildQrPayload()
        assertTrue(builtQr.startsWith("${HybridSyncMusicEngine.QR_PREFIX}|"))
        assertNotNull(HybridSyncMusicEngine.parseQrOrManualInput(builtQr))
    }

    @Test
    fun stopParty_clearsConnectingAndReconnectingStates() {
        assertFalse(HybridSyncMusicEngine.isConnecting.value)
        assertFalse(HybridSyncMusicEngine.isReconnecting.value)
        assertEquals(SyncPartyRole.IDLE, HybridSyncMusicEngine.role.value)
    }

    @Test
    fun wifiTransferEngine_cancelAndResetExecuteCleanly() {
        WifiDirectTransferEngine.cancelAllActiveTransfers()
        WifiDirectTransferEngine.resetTransferCancelFlag()
        val matrix = WifiDirectTransferEngine.generateLiveQrMatrix("HYBRID|Test|192.168.43.1|49218")
        assertTrue(matrix.isNotEmpty())
    }

    @Test
    fun probeOkAndUdpBeacon_roundTripHotspotMetadataAndFilterOwnNode() {
        val probeLine = HybridSyncMusicEngine.buildProbeOkLine(
            hostName = "Pixel Host",
            roomCode = "5521",
            streamPort = 49322,
            trackTitle = "Neon Beat",
            connectedCount = 2,
            maxGuests = 5,
            nodeId = "host_node_1",
            hotspotSsid = "HybridParty_5G",
            hotspotPass = "pass#7788"
        )
        // Own node ID must be ignored
        val selfProbe = HybridSyncMusicEngine.parseProbeOkLine(
            resp = probeLine,
            ip = "192.168.43.1",
            ctrlPort = 49321,
            ownNodeId = "host_node_1"
        )
        assertEquals(null, selfProbe)

        val remoteProbe = HybridSyncMusicEngine.parseProbeOkLine(
            resp = probeLine,
            ip = "192.168.43.1",
            ctrlPort = 49321,
            ownNodeId = "guest_node_2"
        )
        assertNotNull(remoteProbe)
        assertEquals("Pixel Host", remoteProbe!!.hostName)
        assertEquals("5521", remoteProbe.roomCode)
        assertEquals("Hotspot 5G", remoteProbe.transport)
        assertEquals("HybridParty_5G", remoteProbe.hotspotSsid)
        assertEquals("pass#7788", remoteProbe.hotspotPass)

        val beacon = HybridSyncMusicEngine.buildUdpPartyBeacon(
            roomCode = "5521",
            hostName = "Pixel Host",
            ip = "192.168.49.1",
            ctrlPort = 49321,
            streamPort = 49322,
            trackTitle = "Neon Beat",
            connectedCount = 1,
            maxGuests = 5,
            nodeId = "host_node_1",
            hotspotSsid = "DirectHotspot",
            hotspotPass = "secret99"
        )
        assertEquals(
            null,
            HybridSyncMusicEngine.parseUdpPartyBeacon(beacon, "192.168.49.1", ownNodeId = "host_node_1")
        )
        val parsedBeacon = HybridSyncMusicEngine.parseUdpPartyBeacon(
            msg = beacon,
            resolvedHostIp = "192.168.49.1",
            ownNodeId = "guest_node_2"
        )
        assertNotNull(parsedBeacon)
        assertEquals("192.168.49.1", parsedBeacon!!.hostIp)
        assertEquals("DirectHotspot", parsedBeacon.hotspotSsid)
        assertEquals("secret99", parsedBeacon.hotspotPass)
        assertEquals("Hotspot 5G", parsedBeacon.transport)
    }

    @Test
    fun shareQrPayloadAndHotspotMetadataRoundTrip() {
        val qr = WifiDirectTransferEngine.buildShareQrPayload(
            deviceName = "Hybrid Test",
            ip = "192.168.187.1",
            port = WifiDirectTransferEngine.DEFAULT_PORT,
            blePsm = 142,
            hotspotSsid = "HybridShare_5G",
            hotspotPass = "key#9876"
        )
        // Own node ID payload must be filtered out
        assertEquals(null, WifiDirectTransferEngine.parsePairingInput(qr, "192.168.187.42"))

        // Remote peer parsing extracts hotspot credentials and BLE L2CAP PSM
        val parsed = WifiDirectTransferEngine.parsePairingInput(
            rawInput = qr,
            localIp = "192.168.187.42",
            ownNodeId = "remote_peer_node"
        )
        assertNotNull(parsed)
        assertEquals("Hybrid Test", parsed!!.deviceName)
        assertEquals("192.168.187.1", parsed.ipAddress)
        assertEquals(WifiDirectTransferEngine.DEFAULT_PORT, parsed.port)
        assertEquals(142, parsed.bleL2capPsm)
        assertEquals("HybridShare_5G", parsed.hotspotSsid)
        assertEquals("key#9876", parsed.hotspotPass)
        assertTrue(WifiDirectTransferEngine.getBoundHotspotGatewayIp().isEmpty())
    }
}
