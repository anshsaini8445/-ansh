package com.example.helpers

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.data.model.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

enum class SyncPartyRole {
    IDLE,
    HOST,
    GUEST
}

enum class SyncSpeakerChannel(val shortLabel: String, val displayLabel: String) {
    STEREO("Stereo", "Full Stereo"),
    LEFT("L", "Left Speaker"),
    RIGHT("R", "Right Speaker"),
    SUB_BASS("Bass+", "Sub Bass Boost");

    fun next(): SyncSpeakerChannel {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromWireName(raw: String?): SyncSpeakerChannel {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: STEREO
        }
    }
}

enum class SyncQualityLevel {
    LOCKED,
    GOOD,
    ADJUSTING,
    RECONNECTING
}

data class PartyReactionEvent(
    val id: Long,
    val senderName: String,
    val emoji: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class SyncGuestDevice(
    val id: String,
    val deviceName: String,
    val address: String,
    val transport: String, // "Hotspot / Wi-Fi" or "Bluetooth"
    val pingMs: Long = 12L,
    val connectedAtMs: Long = System.currentTimeMillis(),
    val speakerChannel: SyncSpeakerChannel = SyncSpeakerChannel.STEREO
)

data class DiscoveredSyncParty(
    val hostName: String,
    val hostIp: String,
    val ctrlPort: Int,
    val streamPort: Int,
    val roomCode: String,
    val currentTrackTitle: String,
    val connectedCount: Int,
    val maxGuests: Int = HybridSyncMusicEngine.MAX_GUEST_DEVICES,
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class ParsedSyncQrPayload(
    val hostIp: String,
    val ctrlPort: Int,
    val streamPort: Int,
    val roomCode: String,
    val hostName: String
)

data class RemoteSyncTrackState(
    val trackId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val positionMs: Long,
    val isPlaying: Boolean,
    val speed: Float,
    val streamUrlOrLocalPath: String,
    val streamToken: String,
    val estimatedLatencyMs: Long,
    val forceHardSync: Boolean = false
)

/**
 * Dedicated Multi-Device Synchronized Music Sharing Engine ("Sync Music Party") for Hybrid Player.
 *
 * Architecture:
 * - Supports 1 Host + up to 5 Simultaneous Connected Hybrid Player Guest Phones.
 * - App-Exclusive Handshake (`HYBRID_PLAYER_SYNC_V1`) ensures only Hybrid Player phones join.
 * - Multi-Transport Connectivity:
 *   1. Mobile Hotspot / Same Wi-Fi LAN: TCP Sync Control Hub (49321) + HTTP Range Audio Stream Server (49322) + UDP Auto-Beacon (49323)
 *   2. Pure Bluetooth RFCOMM Fallback (UUID 8c6f4b2e-7b9d-4c88-a7f1-61b5d9a4c501) with automatic audio file relay + real-time sync commands
 *   3. Instant QR Code & 1D Barcode (`HMP1|ip|ctrlPort|streamPort|roomCode|hostName`) + 4-Digit Room Code
 */
object HybridSyncMusicEngine {

    const val MAX_GUEST_DEVICES = 5
    const val SYNC_CTRL_PORT = 49321
    const val SYNC_STREAM_PORT = 49322
    const val SYNC_BEACON_UDP_PORT = 49323
    const val APP_SIGNATURE = "HYBRID_PLAYER_SYNC_V1"
    const val QR_PREFIX = "HMP1"

    private const val BT_SERVICE_NAME = "HybridPlayerSyncParty"
    private val BT_PARTY_UUID: UUID = UUID.fromString("8c6f4b2e-7b9d-4c88-a7f1-61b5d9a4c501")

    interface GuestPlaybackListener {
        fun onRemoteSyncState(state: RemoteSyncTrackState)
        fun onDisconnectedFromHost(reason: String)
        fun onSpeakerChannelChanged(channel: SyncSpeakerChannel) {}
    }

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _role = MutableStateFlow(SyncPartyRole.IDLE)
    val role: StateFlow<SyncPartyRole> = _role.asStateFlow()

    private val _connectedGuests = MutableStateFlow<List<SyncGuestDevice>>(emptyList())
    val connectedGuests: StateFlow<List<SyncGuestDevice>> = _connectedGuests.asStateFlow()

    private val _discoveredParties = MutableStateFlow<List<DiscoveredSyncParty>>(emptyList())
    val discoveredParties: StateFlow<List<DiscoveredSyncParty>> = _discoveredParties.asStateFlow()

    private val _roomCode = MutableStateFlow("")
    val roomCode: StateFlow<String> = _roomCode.asStateFlow()

    private val _hostIpAddress = MutableStateFlow("")
    val hostIpAddress: StateFlow<String> = _hostIpAddress.asStateFlow()

    private val _statusMessage = MutableStateFlow("Ready to Host or Join a Sync Music Party (Up to 5 Phones)")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _guestConnectedHostName = MutableStateFlow("")
    val guestConnectedHostName: StateFlow<String> = _guestConnectedHostName.asStateFlow()

    private val _guestTransportMode = MutableStateFlow("")
    val guestTransportMode: StateFlow<String> = _guestTransportMode.asStateFlow()

    private val _guestRttMs = MutableStateFlow(18L)
    val guestRttMs: StateFlow<Long> = _guestRttMs.asStateFlow()

    private val _guestManualOffsetMs = MutableStateFlow(0)
    val guestManualOffsetMs: StateFlow<Int> = _guestManualOffsetMs.asStateFlow()

    private val _guestEstimatedDriftMs = MutableStateFlow(0L)
    val guestEstimatedDriftMs: StateFlow<Long> = _guestEstimatedDriftMs.asStateFlow()

    private val _guestSyncQuality = MutableStateFlow(SyncQualityLevel.GOOD)
    val guestSyncQuality: StateFlow<SyncQualityLevel> = _guestSyncQuality.asStateFlow()

    private val _isReconnecting = MutableStateFlow(false)
    val isReconnecting: StateFlow<Boolean> = _isReconnecting.asStateFlow()

    private val _hostSpeakerChannel = MutableStateFlow(SyncSpeakerChannel.STEREO)
    val hostSpeakerChannel: StateFlow<SyncSpeakerChannel> = _hostSpeakerChannel.asStateFlow()

    private val _guestSpeakerChannel = MutableStateFlow(SyncSpeakerChannel.STEREO)
    val guestSpeakerChannel: StateFlow<SyncSpeakerChannel> = _guestSpeakerChannel.asStateFlow()

    private val _latestReaction = MutableStateFlow<PartyReactionEvent?>(null)
    val latestReaction: StateFlow<PartyReactionEvent?> = _latestReaction.asStateFlow()

    private val _isBluetoothHostActive = MutableStateFlow(false)
    val isBluetoothHostActive: StateFlow<Boolean> = _isBluetoothHostActive.asStateFlow()

    private val _isScanningParties = MutableStateFlow(false)
    val isScanningParties: StateFlow<Boolean> = _isScanningParties.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var guestListener: GuestPlaybackListener? = null

    // NTP-style sliding window clock offset calibration for Guest (HostClock - GuestClock)
    private val rttSamples = ArrayDeque<Long>()
    private val clockOffsetSamples = ArrayDeque<Long>()
    @Volatile
    private var calibratedClockOffsetMs: Long = 0L
    @Volatile
    private var hasClockCalibration: Boolean = false
    @Volatile
    private var activeGuestLineSender: ((String) -> Unit)? = null
    private var reactionSequenceId: Long = 1L

    // Active Host Track Snapshot
    @Volatile
    private var hostCurrentTrack: MediaItem? = null
    @Volatile
    private var hostCurrentToken: String = "0"
    @Volatile
    private var hostIsPlaying: Boolean = false
    @Volatile
    private var hostPositionMs: Long = 0L
    @Volatile
    private var hostPositionUpdatedAtMs: Long = 0L
    @Volatile
    private var hostSpeed: Float = 1.0f

    // Host Sockets & Jobs
    private class HostClientSession(
        val guest: SyncGuestDevice,
        val writeLock: Any = Any(),
        val writer: (String) -> Unit,
        val btOutput: DataOutputStream? = null,
        val closeAction: () -> Unit,
        @Volatile var lastSentBtToken: String = ""
    )

    private val activeHostClients = CopyOnWriteArrayList<HostClientSession>()
    private var tcpControlServer: ServerSocket? = null
    private var httpStreamServer: ServerSocket? = null
    private var btServerSocket: BluetoothServerSocket? = null
    private var hostJobs = mutableListOf<Job>()

    // Guest Sockets & Jobs
    private var guestTcpSocket: Socket? = null
    private var guestBtSocket: BluetoothSocket? = null
    private var guestSessionJob: Job? = null
    private var discoveryJob: Job? = null

    fun setGuestPlaybackListener(listener: GuestPlaybackListener?) {
        guestListener = listener
    }

    fun setGuestManualOffsetMs(offsetMs: Int) {
        _guestManualOffsetMs.value = offsetMs.coerceIn(-500, 500)
    }

    fun setHostSpeakerChannel(channel: SyncSpeakerChannel) {
        _hostSpeakerChannel.value = channel
        guestListener?.onSpeakerChannelChanged(channel)
    }

    fun setGuestSpeakerChannelLocal(channel: SyncSpeakerChannel) {
        _guestSpeakerChannel.value = channel
        guestListener?.onSpeakerChannelChanged(channel)
    }

    fun reportGuestMeasuredDriftMs(driftMs: Long) {
        _guestEstimatedDriftMs.value = driftMs
        updateGuestSyncQuality(abs(driftMs), _guestRttMs.value, _isReconnecting.value)
    }

    internal fun computeMedianLong(samples: List<Long>): Long {
        if (samples.isEmpty()) return 0L
        val sorted = samples.sorted()
        return sorted[sorted.size / 2]
    }

    internal fun estimateClockOffsetMs(clientSentMs: Long, hostTimeMs: Long, clientRecvMs: Long): Pair<Long, Long> {
        val rtt = (clientRecvMs - clientSentMs).coerceIn(2L, 1200L)
        val midpoint = clientSentMs + (rtt / 2L)
        val offset = hostTimeMs - midpoint
        return rtt to offset
    }

    internal fun computeSyncQuality(absDriftMs: Long, rttMs: Long, isReconnecting: Boolean): SyncQualityLevel {
        return when {
            isReconnecting -> SyncQualityLevel.RECONNECTING
            absDriftMs <= 35L && rttMs <= 65L -> SyncQualityLevel.LOCKED
            absDriftMs <= 110L && rttMs <= 150L -> SyncQualityLevel.GOOD
            else -> SyncQualityLevel.ADJUSTING
        }
    }

    private fun updateGuestSyncQuality(absDriftMs: Long, rttMs: Long, isReconnecting: Boolean) {
        _guestSyncQuality.value = computeSyncQuality(absDriftMs, rttMs, isReconnecting)
    }

    private fun recordGuestClockSample(sentAtMs: Long, hostTimeMs: Long?, receivedAtMs: Long) {
        val rtt = (receivedAtMs - sentAtMs).coerceIn(2L, 1200L)
        synchronized(rttSamples) {
            rttSamples.addLast(rtt)
            while (rttSamples.size > 7) rttSamples.removeFirst()
            _guestRttMs.value = computeMedianLong(rttSamples.toList())
        }
        if (hostTimeMs != null && hostTimeMs > 0L) {
            val (_, offset) = estimateClockOffsetMs(sentAtMs, hostTimeMs, receivedAtMs)
            synchronized(clockOffsetSamples) {
                clockOffsetSamples.addLast(offset)
                while (clockOffsetSamples.size > 7) clockOffsetSamples.removeFirst()
                calibratedClockOffsetMs = computeMedianLong(clockOffsetSamples.toList())
                hasClockCalibration = true
            }
        }
        updateGuestSyncQuality(abs(_guestEstimatedDriftMs.value), _guestRttMs.value, _isReconnecting.value)
    }

    private fun emitReactionLocally(senderName: String, emoji: String) {
        val cleanEmoji = emoji.trim().take(8)
        if (cleanEmoji.isEmpty()) return
        val cleanSender = senderName.trim().ifBlank { "Hybrid Phone" }.take(24)
        _latestReaction.value = PartyReactionEvent(
            id = reactionSequenceId++,
            senderName = cleanSender,
            emoji = cleanEmoji
        )
    }

    fun sendPartyReaction(emoji: String) {
        val cleanEmoji = emoji.replace("|", "").replace("\n", "").trim().take(8)
        if (cleanEmoji.isEmpty()) return
        val sender = getLocalDeviceName().replace("|", "").take(20)
        emitReactionLocally(sender, cleanEmoji)
        val wire = "REACT|$sender|$cleanEmoji"
        when (_role.value) {
            SyncPartyRole.HOST -> {
                engineScope.launch { broadcastRawLineToAllGuests(wire) }
            }
            SyncPartyRole.GUEST -> {
                engineScope.launch { runCatching { activeGuestLineSender?.invoke(wire) } }
            }
            SyncPartyRole.IDLE -> Unit
        }
    }

    fun forceResyncAllGuests() {
        if (_role.value != SyncPartyRole.HOST) return
        engineScope.launch {
            broadcastCurrentStateToAllGuests(isHeartbeat = false, forceHardSync = true)
            _statusMessage.value = if (activeHostClients.isEmpty()) {
                "Host Ready • Waiting for Hybrid Player phones"
            } else {
                "Beat Locked across ${activeHostClients.size}/$MAX_GUEST_DEVICES phones!"
            }
        }
    }

    fun requestInstantResync() {
        if (_role.value != SyncPartyRole.GUEST) return
        engineScope.launch {
            runCatching {
                activeGuestLineSender?.invoke("SYNC_REQ")
            }
        }
    }

    fun setGuestSpeakerChannel(guestId: String, channel: SyncSpeakerChannel) {
        if (_role.value != SyncPartyRole.HOST) return
        val idx = activeHostClients.indexOfFirst { it.guest.id == guestId }
        if (idx < 0) return
        val current = activeHostClients[idx]
        val updatedGuest = current.guest.copy(speakerChannel = channel)
        val replacement = HostClientSession(
            guest = updatedGuest,
            writeLock = current.writeLock,
            writer = current.writer,
            btOutput = current.btOutput,
            closeAction = current.closeAction,
            lastSentBtToken = current.lastSentBtToken
        )
        activeHostClients[idx] = replacement
        refreshConnectedGuestsFlow()
        engineScope.launch {
            runCatching {
                synchronized(replacement.writeLock) {
                    replacement.writer("CHANNEL|${channel.name}")
                }
            }
        }
    }

    fun applyPartyStereoSplitPreset() {
        if (_role.value != SyncPartyRole.HOST) return
        val guests = activeHostClients.toList()
        if (guests.isEmpty()) {
            setHostSpeakerChannel(SyncSpeakerChannel.STEREO)
            return
        }
        setHostSpeakerChannel(SyncSpeakerChannel.LEFT)
        val guestPattern = listOf(
            SyncSpeakerChannel.RIGHT,
            SyncSpeakerChannel.STEREO,
            SyncSpeakerChannel.SUB_BASS,
            SyncSpeakerChannel.LEFT,
            SyncSpeakerChannel.RIGHT
        )
        guests.forEachIndexed { index, session ->
            val assigned = guestPattern[index % guestPattern.size]
            setGuestSpeakerChannel(session.guest.id, assigned)
        }
        _statusMessage.value = "Surround Split Active • Host (L) + ${guests.size} Guest Speakers!"
    }

    fun getLocalDeviceName(): String {
        val brand = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.ifBlank { "Android" }
        return if (model.startsWith(brand, ignoreCase = true)) model else "$brand $model"
    }

    fun buildQrPayload(): String {
        val ip = _hostIpAddress.value.ifBlank { "192.168.43.1" }
        val code = _roomCode.value.ifBlank { "1001" }
        val shortName = getLocalDeviceName().replace("|", "").take(16)
        return "$QR_PREFIX|$ip|$SYNC_CTRL_PORT|$SYNC_STREAM_PORT|$code|$shortName"
    }

    fun parseQrOrManualInput(rawInput: String): ParsedSyncQrPayload? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        // Full HMP1 QR/Barcode payload
        if (trimmed.startsWith("$QR_PREFIX|")) {
            val parts = trimmed.split("|")
            if (parts.size >= 5) {
                val ip = parts[1].trim()
                val ctrlPort = parts[2].toIntOrNull() ?: SYNC_CTRL_PORT
                val streamPort = parts[3].toIntOrNull() ?: SYNC_STREAM_PORT
                val code = parts[4].trim()
                val name = parts.getOrNull(5)?.trim().orEmpty().ifBlank { "Hybrid Host" }
                if (ip.isNotBlank()) {
                    return ParsedSyncQrPayload(ip, ctrlPort, streamPort, code, name)
                }
            }
        }

        // Direct IP or IP:Port
        val cleanIp = trimmed.substringBefore(":").trim()
        if (cleanIp.count { it == '.' } == 3 && cleanIp.all { it.isDigit() || it == '.' }) {
            val port = trimmed.substringAfter(":", "").toIntOrNull() ?: SYNC_CTRL_PORT
            return ParsedSyncQrPayload(cleanIp, port, SYNC_STREAM_PORT, cleanIp.substringAfterLast('.'), "Hybrid Host ($cleanIp)")
        }

        // Match 4-digit room code against discovered parties
        val matchedDiscovered = _discoveredParties.value.firstOrNull {
            it.roomCode.equals(trimmed, ignoreCase = true) ||
                it.hostIp.endsWith(".$trimmed")
        }
        if (matchedDiscovered != null) {
            return ParsedSyncQrPayload(
                hostIp = matchedDiscovered.hostIp,
                ctrlPort = matchedDiscovered.ctrlPort,
                streamPort = matchedDiscovered.streamPort,
                roomCode = matchedDiscovered.roomCode,
                hostName = matchedDiscovered.hostName
            )
        }

        // Last-octet shortcut on current local subnet
        val octet = trimmed.toIntOrNull()
        if (octet != null && octet in 1..254) {
            val myIp = appContext?.let { WifiDirectTransferEngine.getLocalWifiIpAddress(it) }.orEmpty()
            val prefix = if (myIp.count { it == '.' } == 3) myIp.substringBeforeLast('.') else "192.168.43"
            return ParsedSyncQrPayload(
                hostIp = "$prefix.$octet",
                ctrlPort = SYNC_CTRL_PORT,
                streamPort = SYNC_STREAM_PORT,
                roomCode = trimmed,
                hostName = "Hybrid Host"
            )
        }
        return null
    }

    // =========================================================================
    // HOST MODE: START / BROADCAST / STREAM / KICK / STOP
    // =========================================================================

    fun startHostParty(
        context: Context,
        initialTrack: MediaItem?,
        isPlaying: Boolean,
        positionMs: Long,
        speed: Float
    ) {
        stopParty()
        appContext = context.applicationContext
        _role.value = SyncPartyRole.HOST

        val localIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context).ifBlank { "192.168.43.1" }
        _hostIpAddress.value = localIp
        val generatedCode = ((abs(localIp.hashCode()) % 9000) + 1000).toString()
        _roomCode.value = generatedCode

        updateHostTrackSnapshot(initialTrack, isPlaying, positionMs, speed)
        _statusMessage.value = "Host Party LIVE • Waiting for Hybrid Player phones (0/$MAX_GUEST_DEVICES)"

        // 1. Start HTTP Range Audio Stream Server (Port 49322)
        hostJobs += engineScope.launch { runHttpAudioStreamServer() }

        // 2. Start TCP Sync Control Server (Port 49321, max 5 guests)
        hostJobs += engineScope.launch { runTcpControlServer() }

        // 3. Start UDP Discovery Beacon (Port 49323)
        hostJobs += engineScope.launch { runUdpHostBeacon(context.applicationContext) }

        // 4. Start Bluetooth RFCOMM Host Server (if Bluetooth radio & permission are available)
        hostJobs += engineScope.launch { runBluetoothHostServer(context.applicationContext) }

        // 5. Precision Heartbeat + IP Refresh every 1.5s for zero-drift multi-phone sync
        hostJobs += engineScope.launch {
            while (isActive && _role.value == SyncPartyRole.HOST) {
                delay(1500L)
                val latestIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context.applicationContext)
                if (latestIp.isNotBlank() && latestIp != _hostIpAddress.value) {
                    _hostIpAddress.value = latestIp
                }
                if (activeHostClients.isNotEmpty() && hostCurrentTrack != null) {
                    broadcastCurrentStateToAllGuests(isHeartbeat = true)
                }
            }
        }
    }

    fun publishHostPlaybackState(
        track: MediaItem?,
        isPlaying: Boolean,
        positionMs: Long,
        speed: Float = 1.0f
    ) {
        if (_role.value != SyncPartyRole.HOST) return
        val previousToken = hostCurrentToken
        updateHostTrackSnapshot(track, isPlaying, positionMs, speed)
        val trackChanged = hostCurrentToken != previousToken
        engineScope.launch {
            if (trackChanged && track != null) {
                pushTrackToBluetoothGuestsIfNeeded(track, hostCurrentToken)
            }
            broadcastCurrentStateToAllGuests(isHeartbeat = false)
        }
    }

    private fun updateHostTrackSnapshot(
        track: MediaItem?,
        isPlaying: Boolean,
        positionMs: Long,
        speed: Float
    ) {
        val changed = track?.id != hostCurrentTrack?.id || track?.path != hostCurrentTrack?.path
        hostCurrentTrack = track
        if (changed) {
            hostCurrentToken = if (track != null) {
                "${abs(track.id.hashCode())}_${System.currentTimeMillis() % 100000}"
            } else {
                "0"
            }
        }
        hostIsPlaying = isPlaying
        hostPositionMs = positionMs.coerceAtLeast(0L)
        hostPositionUpdatedAtMs = System.currentTimeMillis()
        hostSpeed = speed.coerceIn(0.5f, 2.0f)
    }

    private fun computeLiveHostPositionMs(): Long {
        val base = hostPositionMs
        return if (hostIsPlaying) {
            val elapsed = ((System.currentTimeMillis() - hostPositionUpdatedAtMs) * hostSpeed).toLong().coerceAtLeast(0L)
            val dur = hostCurrentTrack?.duration?.takeIf { it > 0L } ?: Long.MAX_VALUE
            (base + elapsed).coerceAtMost(dur)
        } else {
            base
        }
    }

    private fun buildSyncLine(forceHardSync: Boolean = false): String? {
        val track = hostCurrentTrack ?: return null
        val livePos = computeLiveHostPositionMs()
        val safeTitle = track.cleanTitle.replace("|", " ").replace("\n", " ")
        val safeArtist = track.artist.ifBlank { "Hybrid Sync Party" }.replace("|", " ").replace("\n", " ")
        val safeId = track.id.replace("|", "_")
        val flag = if (forceHardSync) "FORCE" else "NORM"
        return "SYNC|$safeId|$safeTitle|$safeArtist|${track.duration}|$livePos|$hostIsPlaying|$hostSpeed|$hostCurrentToken|${System.currentTimeMillis()}|$flag"
    }

    private fun broadcastRawLineToAllGuests(line: String, excludeSession: HostClientSession? = null) {
        val deadSessions = mutableListOf<HostClientSession>()
        for (session in activeHostClients) {
            if (excludeSession != null && session.guest.id == excludeSession.guest.id) continue
            try {
                synchronized(session.writeLock) {
                    session.writer(line)
                }
            } catch (_: Exception) {
                deadSessions.add(session)
            }
        }
        if (deadSessions.isNotEmpty()) {
            deadSessions.forEach { removeHostClient(it) }
        }
    }

    private fun broadcastCurrentStateToAllGuests(isHeartbeat: Boolean, forceHardSync: Boolean = false) {
        val line = buildSyncLine(forceHardSync = forceHardSync) ?: return
        val beforeCount = activeHostClients.size
        broadcastRawLineToAllGuests(line)
        if (!isHeartbeat && activeHostClients.isNotEmpty() && activeHostClients.size == beforeCount) {
            _statusMessage.value = "Synced ${activeHostClients.size}/$MAX_GUEST_DEVICES phones • ${hostCurrentTrack?.cleanTitle.orEmpty()}"
        }
    }

    fun kickGuest(guestId: String) {
        val target = activeHostClients.firstOrNull { it.guest.id == guestId } ?: return
        engineScope.launch {
            runCatching {
                synchronized(target.writeLock) {
                    target.writer("KICK|Removed by Host")
                }
            }
            removeHostClient(target)
        }
    }

    private fun removeHostClient(session: HostClientSession) {
        activeHostClients.remove(session)
        runCatching { session.closeAction() }
        refreshConnectedGuestsFlow()
    }

    private fun refreshConnectedGuestsFlow() {
        val list = activeHostClients.map { it.guest }
        _connectedGuests.value = list
        if (_role.value == SyncPartyRole.HOST) {
            _statusMessage.value = if (list.isEmpty()) {
                "Host Party LIVE • Waiting for Hybrid Player phones (0/$MAX_GUEST_DEVICES)"
            } else {
                "Party LIVE • ${list.size}/$MAX_GUEST_DEVICES Hybrid Player phones synced"
            }
        }
    }

    private suspend fun runTcpControlServer() = withContext(Dispatchers.IO) {
        try {
            val server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(SYNC_CTRL_PORT))
            }
            tcpControlServer = server
            while (isActive && _role.value == SyncPartyRole.HOST && !server.isClosed) {
                val clientSocket = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                engineScope.launch {
                    handleIncomingTcpGuest(clientSocket)
                }
            }
        } catch (e: Exception) {
            if (_role.value == SyncPartyRole.HOST) {
                _statusMessage.value = "Sync Control Server: ${e.message ?: "Busy port"}"
            }
        }
    }

    private suspend fun handleIncomingTcpGuest(socket: Socket) = withContext(Dispatchers.IO) {
        var session: HostClientSession? = null
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 12_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val out = BufferedOutputStream(socket.getOutputStream())

            fun sendLine(msg: String) {
                out.write((msg + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            }

            val hello = reader.readLine() ?: return@withContext
            val parts = hello.split("|")
            if (parts.firstOrNull() == "PROBE") {
                val hostName = getLocalDeviceName().replace("|", "")
                val trackTitle = hostCurrentTrack?.cleanTitle?.replace("|", "") ?: "Ready to Play"
                sendLine("PROBE_OK|$APP_SIGNATURE|$hostName|${_roomCode.value}|$SYNC_STREAM_PORT|$trackTitle|${activeHostClients.size}|$MAX_GUEST_DEVICES")
                runCatching { socket.close() }
                return@withContext
            }

            if (parts.firstOrNull() != "HELLO" || parts.getOrNull(1) != APP_SIGNATURE) {
                sendLine("REJECT|Hybrid Player Required")
                runCatching { socket.close() }
                return@withContext
            }

            if (activeHostClients.size >= MAX_GUEST_DEVICES) {
                sendLine("REJECT|Party Full ($MAX_GUEST_DEVICES/$MAX_GUEST_DEVICES)")
                runCatching { socket.close() }
                return@withContext
            }

            val guestName = parts.getOrNull(2)?.ifBlank { "Hybrid Phone" } ?: "Hybrid Phone"
            val guestIp = socket.inetAddress?.hostAddress ?: "LAN"
            val guestId = "tcp_${guestIp}_${System.currentTimeMillis() % 10000}"

            val hostName = getLocalDeviceName().replace("|", "")
            sendLine("WELCOME|$APP_SIGNATURE|$hostName|$SYNC_STREAM_PORT|${_roomCode.value}")

            val guestModel = SyncGuestDevice(
                id = guestId,
                deviceName = guestName,
                address = guestIp,
                transport = "Hotspot / Wi-Fi",
                pingMs = 10L
            )
            session = HostClientSession(
                guest = guestModel,
                writer = { line -> sendLine(line) },
                closeAction = { runCatching { socket.close() } }
            )
            activeHostClients.add(session)
            refreshConnectedGuestsFlow()

            // Immediately push current song state to newly joined phone!
            buildSyncLine()?.let { syncLine ->
                synchronized(session.writeLock) {
                    sendLine(syncLine)
                }
            }

            socket.soTimeout = 0
            while (isActive && _role.value == SyncPartyRole.HOST && !socket.isClosed) {
                val currentSession = session ?: break
                val line = reader.readLine() ?: break
                when {
                    line.startsWith("PING|") -> {
                        val ts = line.substringAfter("PING|", "0")
                        synchronized(currentSession.writeLock) {
                            sendLine("PONG|$ts|${System.currentTimeMillis()}")
                        }
                    }
                    line.startsWith("RTT|") -> {
                        val rtt = line.substringAfter("RTT|", "12").toLongOrNull() ?: 12L
                        val updated = currentSession.guest.copy(pingMs = rtt.coerceIn(1L, 999L))
                        val idx = activeHostClients.indexOfFirst { it.guest.id == currentSession.guest.id }
                        if (idx >= 0) {
                            val replacement = HostClientSession(
                                guest = updated,
                                writeLock = currentSession.writeLock,
                                writer = currentSession.writer,
                                btOutput = currentSession.btOutput,
                                closeAction = currentSession.closeAction,
                                lastSentBtToken = currentSession.lastSentBtToken
                            )
                            activeHostClients[idx] = replacement
                            session = replacement
                            refreshConnectedGuestsFlow()
                        }
                    }
                    line == "SYNC_REQ" -> {
                        buildSyncLine(forceHardSync = true)?.let { syncLine ->
                            synchronized(currentSession.writeLock) {
                                sendLine(syncLine)
                            }
                        }
                    }
                    line.startsWith("REACT|") -> {
                        val rp = line.split("|")
                        val sender = rp.getOrNull(1)?.ifBlank { currentSession.guest.deviceName } ?: currentSession.guest.deviceName
                        val emoji = rp.getOrNull(2).orEmpty()
                        if (emoji.isNotBlank()) {
                            emitReactionLocally(sender, emoji)
                            broadcastRawLineToAllGuests("REACT|$sender|$emoji", excludeSession = currentSession)
                        }
                    }
                    line == "BYE" -> break
                }
            }
        } catch (_: Exception) {
        } finally {
            session?.let { removeHostClient(it) }
            runCatching { socket.close() }
        }
    }

    /**
     * Embedded HTTP 1.1 Audio Streaming Server with `Accept-Ranges: bytes` & `206 Partial Content`.
     * Streams the host's currently playing track (File or content:// URI) directly to up to 5 guest phones.
     */
    private suspend fun runHttpAudioStreamServer() = withContext(Dispatchers.IO) {
        try {
            val server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(SYNC_STREAM_PORT))
            }
            httpStreamServer = server
            while (isActive && _role.value == SyncPartyRole.HOST && !server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                engineScope.launch {
                    serveHttpAudioRequest(client)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun serveHttpAudioRequest(socket: Socket) {
        try {
            socket.soTimeout = 15_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val requestLine = reader.readLine() ?: return
            var rangeHeader: String? = null
            while (true) {
                val header = reader.readLine() ?: break
                if (header.isEmpty()) break
                if (header.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = header.substringAfter(":").trim()
                }
            }

            val out = BufferedOutputStream(socket.getOutputStream(), 65536)
            val track = hostCurrentTrack
            val ctx = appContext
            if (track == null || ctx == null) {
                val body = "No track active".toByteArray()
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(body)
                out.flush()
                return
            }

            val isHead = requestLine.startsWith("HEAD", ignoreCase = true)
            val totalLength = resolveTrackLength(ctx, track)
            val mimeType = guessAudioMimeType(track.path, track.format)

            var rangeStart = 0L
            var rangeEnd = if (totalLength > 0L) totalLength - 1L else -1L
            var isPartial = false

            if (rangeHeader != null && rangeHeader.startsWith("bytes=") && totalLength > 0L) {
                val rangeSpec = rangeHeader.removePrefix("bytes=").substringBefore(",").trim()
                val startStr = rangeSpec.substringBefore("-").trim()
                val endStr = rangeSpec.substringAfter("-", "").trim()
                val parsedStart = startStr.toLongOrNull() ?: 0L
                val parsedEnd = endStr.toLongOrNull() ?: (totalLength - 1L)
                rangeStart = parsedStart.coerceIn(0L, (totalLength - 1L).coerceAtLeast(0L))
                rangeEnd = parsedEnd.coerceIn(rangeStart, (totalLength - 1L).coerceAtLeast(rangeStart))
                isPartial = true
            }

            val headers = buildString {
                if (isPartial && totalLength > 0L) {
                    val contentLen = (rangeEnd - rangeStart + 1L).coerceAtLeast(0L)
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Range: bytes $rangeStart-$rangeEnd/$totalLength\r\n")
                    append("Content-Length: $contentLen\r\n")
                } else {
                    append("HTTP/1.1 200 OK\r\n")
                    if (totalLength > 0L) {
                        append("Content-Length: $totalLength\r\n")
                    }
                }
                append("Content-Type: $mimeType\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Cache-Control: no-cache\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(headers.toByteArray(Charsets.UTF_8))
            out.flush()

            if (!isHead) {
                openTrackInputStream(ctx, track)?.use { rawIn ->
                    val input = BufferedInputStream(rawIn, 65536)
                    if (rangeStart > 0L) {
                        var skipped = 0L
                        while (skipped < rangeStart) {
                            val s = input.skip(rangeStart - skipped)
                            if (s <= 0L) {
                                if (input.read() == -1) break
                                skipped++
                            } else {
                                skipped += s
                            }
                        }
                    }
                    val buffer = ByteArray(65536)
                    var remaining = if (totalLength > 0L) (rangeEnd - rangeStart + 1L) else Long.MAX_VALUE
                    while (remaining > 0L) {
                        val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                        val read = input.read(buffer, 0, toRead)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        if (remaining != Long.MAX_VALUE) remaining -= read
                    }
                    out.flush()
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun resolveTrackLength(context: Context, track: MediaItem): Long {
        if (track.path.startsWith("content://")) {
            return try {
                context.contentResolver.openAssetFileDescriptor(Uri.parse(track.path), "r")?.use {
                    if (it.length > 0L) it.length else track.size
                } ?: track.size
            } catch (_: Exception) {
                track.size
            }
        }
        val f = File(track.path)
        return if (f.exists() && f.length() > 0L) f.length() else track.size
    }

    private fun openTrackInputStream(context: Context, track: MediaItem): InputStream? {
        return try {
            if (track.path.startsWith("content://")) {
                context.contentResolver.openInputStream(Uri.parse(track.path))
            } else {
                val f = File(track.path)
                if (f.exists()) FileInputStream(f) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun guessAudioMimeType(path: String, format: String): String {
        val ext = path.substringAfterLast('.', format).lowercase()
        return when (ext) {
            "mp3" -> "audio/mpeg"
            "m4a", "aac", "mp4", "3gp" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            "webm" -> "audio/webm"
            "mkv" -> "video/x-matroska"
            "amr" -> "audio/amr"
            else -> "audio/mpeg"
        }
    }

    private suspend fun runUdpHostBeacon(context: Context) = withContext(Dispatchers.IO) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply { broadcast = true }
            var cycle = 0
            while (isActive && _role.value == SyncPartyRole.HOST) {
                val freshIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context)
                if (freshIp.isNotBlank() && freshIp != "127.0.0.1" && freshIp != _hostIpAddress.value) {
                    _hostIpAddress.value = freshIp
                }
                val ip = _hostIpAddress.value
                if (ip.isNotBlank() && ip != "127.0.0.1") {
                    val hostName = getLocalDeviceName().replace("|", "")
                    val title = hostCurrentTrack?.cleanTitle?.replace("|", "") ?: "Ready to Play"
                    val msg = "HYBRID_PARTY_BEACON|$APP_SIGNATURE|${_roomCode.value}|$hostName|$ip|$SYNC_CTRL_PORT|$SYNC_STREAM_PORT|$title|${activeHostClients.size}|$MAX_GUEST_DEVICES"
                    val bytes = msg.toByteArray(Charsets.UTF_8)
                    val prefix = ip.substringBeforeLast('.')
                    val targets = listOfNotNull(
                        runCatching { InetAddress.getByName("255.255.255.255") }.getOrNull(),
                        runCatching { InetAddress.getByName("$prefix.255") }.getOrNull()
                    )
                    for (addr in targets) {
                        runCatching {
                            socket.send(DatagramPacket(bytes, bytes.size, addr, SYNC_BEACON_UDP_PORT))
                        }
                    }
                    // Also unicast UDP beacon across active DHCP range so hotspots that drop broadcast still deliver it
                    val startOctet = ((cycle % 5) * 50) + 1
                    val endOctet = (startOctet + 49).coerceAtMost(254)
                    for (octet in startOctet..endOctet) {
                        val candidate = "$prefix.$octet"
                        if (candidate != ip) {
                            runCatching {
                                socket.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(candidate), SYNC_BEACON_UDP_PORT))
                            }
                        }
                    }
                }
                cycle++
                delay(850L)
            }
        } catch (_: Exception) {
        } finally {
            runCatching { socket?.close() }
        }
    }

    // =========================================================================
    // BLUETOOTH RFCOMM HOST + AUDIO FILE RELAY (Works even without Wi-Fi/Hotspot!)
    // =========================================================================

    @SuppressLint("MissingPermission")
    private suspend fun runBluetoothHostServer(context: Context) = withContext(Dispatchers.IO) {
        if (!WifiDirectTransferEngine.hasBluetoothPermissions(context) ||
            !WifiDirectTransferEngine.isBluetoothRadioEnabled(context)
        ) {
            _isBluetoothHostActive.value = false
            return@withContext
        }
        try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter ?: return@withContext
            val server = adapter.listenUsingInsecureRfcommWithServiceRecord(BT_SERVICE_NAME, BT_PARTY_UUID)
            btServerSocket = server
            _isBluetoothHostActive.value = true
            while (isActive && _role.value == SyncPartyRole.HOST) {
                val btSocket = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                engineScope.launch {
                    handleIncomingBluetoothGuest(btSocket)
                }
            }
        } catch (_: Exception) {
            _isBluetoothHostActive.value = false
        } finally {
            _isBluetoothHostActive.value = false
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun handleIncomingBluetoothGuest(btSocket: BluetoothSocket) = withContext(Dispatchers.IO) {
        var session: HostClientSession? = null
        try {
            val dataIn = DataInputStream(BufferedInputStream(btSocket.inputStream))
            val dataOut = DataOutputStream(BufferedOutputStream(btSocket.outputStream))

            fun sendBtText(line: String) {
                dataOut.writeByte(1) // Frame type 1 = UTF Control Message
                dataOut.writeUTF(line)
                dataOut.flush()
            }

            val frameType = dataIn.readByte().toInt()
            if (frameType != 1) return@withContext
            val hello = dataIn.readUTF()
            val parts = hello.split("|")
            if (parts.firstOrNull() != "HELLO" || parts.getOrNull(1) != APP_SIGNATURE) {
                sendBtText("REJECT|Hybrid Player Required")
                runCatching { btSocket.close() }
                return@withContext
            }
            if (activeHostClients.size >= MAX_GUEST_DEVICES) {
                sendBtText("REJECT|Party Full ($MAX_GUEST_DEVICES/$MAX_GUEST_DEVICES)")
                runCatching { btSocket.close() }
                return@withContext
            }

            val guestName = parts.getOrNull(2)?.ifBlank { btSocket.remoteDevice?.name ?: "Bluetooth Phone" }
                ?: "Bluetooth Phone"
            val guestAddr = btSocket.remoteDevice?.address ?: "BT"
            val guestId = "bt_${guestAddr}_${System.currentTimeMillis() % 10000}"

            sendBtText("WELCOME|$APP_SIGNATURE|${getLocalDeviceName().replace("|", "")}|0|${_roomCode.value}")

            val guestModel = SyncGuestDevice(
                id = guestId,
                deviceName = guestName,
                address = guestAddr,
                transport = "Bluetooth",
                pingMs = 28L
            )
            session = HostClientSession(
                guest = guestModel,
                writer = { line -> sendBtText(line) },
                btOutput = dataOut,
                closeAction = { runCatching { btSocket.close() } }
            )
            activeHostClients.add(session)
            refreshConnectedGuestsFlow()

            // Immediately relay active song over Bluetooth RFCOMM + sync state
            hostCurrentTrack?.let { current ->
                relayAudioTrackToSingleBtClient(session, current, hostCurrentToken)
                buildSyncLine()?.let { line ->
                    synchronized(session.writeLock) {
                        sendBtText(line)
                    }
                }
            }

            while (isActive && _role.value == SyncPartyRole.HOST && btSocket.isConnected) {
                val type = dataIn.readByte().toInt()
                if (type == 1) {
                    val line = dataIn.readUTF()
                    when {
                        line.startsWith("PING|") -> {
                            val ts = line.substringAfter("PING|", "0")
                            synchronized(session.writeLock) {
                                sendBtText("PONG|$ts|${System.currentTimeMillis()}")
                            }
                        }
                        line == "SYNC_REQ" -> {
                            buildSyncLine(forceHardSync = true)?.let { syncLine ->
                                synchronized(session.writeLock) {
                                    sendBtText(syncLine)
                                }
                            }
                        }
                        line.startsWith("REACT|") -> {
                            val rp = line.split("|")
                            val sender = rp.getOrNull(1)?.ifBlank { session.guest.deviceName } ?: session.guest.deviceName
                            val emoji = rp.getOrNull(2).orEmpty()
                            if (emoji.isNotBlank()) {
                                emitReactionLocally(sender, emoji)
                                broadcastRawLineToAllGuests("REACT|$sender|$emoji", excludeSession = session)
                            }
                        }
                        line == "BYE" -> break
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            session?.let { removeHostClient(it) }
            runCatching { btSocket.close() }
        }
    }

    private fun pushTrackToBluetoothGuestsIfNeeded(track: MediaItem, token: String) {
        for (client in activeHostClients) {
            if (client.btOutput != null && client.lastSentBtToken != token) {
                relayAudioTrackToSingleBtClient(client, track, token)
            }
        }
    }

    private fun relayAudioTrackToSingleBtClient(client: HostClientSession, track: MediaItem, token: String) {
        val ctx = appContext ?: return
        val dataOut = client.btOutput ?: return
        val length = resolveTrackLength(ctx, track)
        if (length <= 0L || length > 35L * 1024L * 1024L) return // Cap single BT relay at 35MB
        try {
            openTrackInputStream(ctx, track)?.use { rawIn ->
                synchronized(client.writeLock) {
                    dataOut.writeByte(2) // Frame type 2 = Audio File Payload
                    dataOut.writeUTF(token)
                    dataOut.writeUTF(track.path.substringAfterLast('.', "mp3").take(8))
                    dataOut.writeLong(length)
                    val buffer = ByteArray(16384)
                    var remaining = length
                    while (remaining > 0L) {
                        val read = rawIn.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (read == -1) break
                        dataOut.write(buffer, 0, read)
                        remaining -= read
                    }
                    dataOut.flush()
                    client.lastSentBtToken = token
                }
            }
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    fun getPairedBluetoothDevices(context: Context): List<BluetoothDevice> {
        if (!WifiDirectTransferEngine.hasBluetoothPermissions(context)) return emptyList()
        return try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter ?: return emptyList()
            if (!adapter.isEnabled) return emptyList()
            adapter.bondedDevices?.toList()?.sortedBy { it.name ?: "" } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    // =========================================================================
    // GUEST MODE: DISCOVERY RADAR + JOIN OVER WI-FI/HOTSPOT/QR + JOIN OVER BLUETOOTH
    // =========================================================================

    fun startDiscoveringParties(context: Context) {
        appContext = context.applicationContext
        discoveryJob?.cancel()
        _isScanningParties.value = true

        discoveryJob = engineScope.launch {
            val foundMap = LinkedHashMap<String, DiscoveredSyncParty>()

            // 1. Listen to UDP Beacons in background
            val udpJob = launch {
                var multicastLock: WifiManager.MulticastLock? = null
                var udpSocket: DatagramSocket? = null
                try {
                    val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    multicastLock = wm?.createMulticastLock("HybridSyncPartyLock")?.apply {
                        setReferenceCounted(true)
                        acquire()
                    }
                    udpSocket = DatagramSocket(null).apply {
                        reuseAddress = true
                        broadcast = true
                        soTimeout = 1200
                        bind(InetSocketAddress(SYNC_BEACON_UDP_PORT))
                    }
                    val buf = ByteArray(1024)
                    while (isActive && _role.value == SyncPartyRole.IDLE) {
                        val pkt = DatagramPacket(buf, buf.size)
                        try {
                            udpSocket.receive(pkt)
                            val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                            val p = msg.split("|")
                            if (p.size >= 10 && p[0] == "HYBRID_PARTY_BEACON" && p[1] == APP_SIGNATURE) {
                                val pktIp = pkt.address?.hostAddress.orEmpty()
                                val resolvedHostIp = if (pktIp.isNotBlank() && pktIp != "127.0.0.1" && pktIp != "0.0.0.0") {
                                    pktIp
                                } else {
                                    p[4]
                                }
                                val party = DiscoveredSyncParty(
                                    hostName = p[3],
                                    hostIp = resolvedHostIp,
                                    ctrlPort = p[5].toIntOrNull() ?: SYNC_CTRL_PORT,
                                    streamPort = p[6].toIntOrNull() ?: SYNC_STREAM_PORT,
                                    roomCode = p[2],
                                    currentTrackTitle = p[7],
                                    connectedCount = p[8].toIntOrNull() ?: 0,
                                    maxGuests = p[9].toIntOrNull() ?: MAX_GUEST_DEVICES,
                                    lastSeenMs = System.currentTimeMillis()
                                )
                                synchronized(foundMap) {
                                    foundMap[party.hostIp] = party
                                    _discoveredParties.value = foundMap.values.toList()
                                }
                            }
                        } catch (_: Exception) {
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    runCatching { udpSocket?.close() }
                    runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }
                }
            }

            // 2. Continuous Active Fast Subnet TCP Probe on port 49321:
            // Probes the exact Wi-Fi DHCP gateway (Hotspot host IP!) FIRST in < 50ms, then sweeps all active LAN /24 IPs,
            // repeating every 2.2 seconds while the Join screen is open so a Host started at any time appears immediately!
            while (isActive && _role.value == SyncPartyRole.IDLE) {
                _isScanningParties.value = true
                val myIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context)
                val priorityIps = WifiDirectTransferEngine.getPriorityDiscoveryTargets(context, myIp)

                // Instant burst for top 8 gateway / hotspot host IPs
                val topGateways = priorityIps.take(8)
                coroutineScope {
                    topGateways.map { targetIp ->
                        async(Dispatchers.IO) {
                            probeHostTcp(targetIp, SYNC_CTRL_PORT)
                        }
                    }.awaitAll().filterNotNull().forEach { party ->
                        synchronized(foundMap) {
                            foundMap[party.hostIp] = party
                            _discoveredParties.value = foundMap.values.toList()
                        }
                    }
                }

                // Sweep remaining /24 subnet candidates in fast batches of 48 sockets
                val batches = priorityIps.drop(8).chunked(48)
                for (batch in batches) {
                    if (!isActive || _role.value != SyncPartyRole.IDLE) break
                    coroutineScope {
                        batch.map { targetIp ->
                            async(Dispatchers.IO) {
                                probeHostTcp(targetIp, SYNC_CTRL_PORT)
                            }
                        }.awaitAll().filterNotNull().forEach { party ->
                            synchronized(foundMap) {
                                foundMap[party.hostIp] = party
                                _discoveredParties.value = foundMap.values.toList()
                            }
                        }
                    }
                }
                delay(2200L)
            }
            _isScanningParties.value = false
            udpJob.cancel()
        }
    }

    fun stopDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = null
        _isScanningParties.value = false
    }

    private fun probeHostTcp(ip: String, port: Int): DiscoveredSyncParty? {
        var sock: Socket? = null
        return try {
            sock = Socket()
            sock.connect(InetSocketAddress(ip, port), 220)
            sock.soTimeout = 350
            val out = sock.getOutputStream()
            out.write("PROBE|$APP_SIGNATURE\n".toByteArray(Charsets.UTF_8))
            out.flush()
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            val resp = reader.readLine() ?: return null
            val p = resp.split("|")
            if (p.size >= 8 && p[0] == "PROBE_OK" && p[1] == APP_SIGNATURE) {
                DiscoveredSyncParty(
                    hostName = p[2],
                    hostIp = ip,
                    ctrlPort = port,
                    streamPort = p[4].toIntOrNull() ?: SYNC_STREAM_PORT,
                    roomCode = p[3],
                    currentTrackTitle = p[5],
                    connectedCount = p[6].toIntOrNull() ?: 0,
                    maxGuests = p[7].toIntOrNull() ?: MAX_GUEST_DEVICES
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { sock?.close() }
        }
    }

    fun joinPartyOverLan(
        context: Context,
        hostIp: String,
        ctrlPort: Int = SYNC_CTRL_PORT,
        streamPort: Int = SYNC_STREAM_PORT,
        expectedHostName: String = "Hybrid Host"
    ) {
        stopParty()
        appContext = context.applicationContext
        _role.value = SyncPartyRole.GUEST
        _guestTransportMode.value = "Hotspot / Wi-Fi"
        _guestConnectedHostName.value = expectedHostName
        _guestSpeakerChannel.value = SyncSpeakerChannel.STEREO
        _isReconnecting.value = false
        synchronized(rttSamples) { rttSamples.clear() }
        synchronized(clockOffsetSamples) { clockOffsetSamples.clear() }
        calibratedClockOffsetMs = 0L
        hasClockCalibration = false
        _statusMessage.value = "Connecting to $expectedHostName ($hostIp)..."

        guestSessionJob = engineScope.launch {
            var hasEverConnected = false
            var reconnectAttempt = 0
            val backoffDelaysMs = longArrayOf(1200L, 2400L, 3800L, 5000L)

            while (isActive && _role.value == SyncPartyRole.GUEST) {
                var socket: Socket? = null
                var kickedOrRejected = false
                try {
                    socket = Socket()
                    socket.tcpNoDelay = true
                    socket.connect(InetSocketAddress(hostIp, ctrlPort), 5000)
                    guestTcpSocket = socket

                    val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                    val out = BufferedOutputStream(socket.getOutputStream())
                    val writeLock = Any()

                    fun sendLine(msg: String) {
                        synchronized(writeLock) {
                            out.write((msg + "\n").toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                    }

                    activeGuestLineSender = { line -> sendLine(line) }
                    sendLine("HELLO|$APP_SIGNATURE|${getLocalDeviceName().replace("|", "")}")
                    val welcome = reader.readLine() ?: throw IllegalStateException("Host did not respond")
                    val wp = welcome.split("|")
                    if (wp.firstOrNull() == "REJECT") {
                        kickedOrRejected = true
                        throw IllegalStateException(wp.getOrNull(1) ?: "Rejected by Host")
                    }
                    if (wp.firstOrNull() != "WELCOME" || wp.getOrNull(1) != APP_SIGNATURE) {
                        kickedOrRejected = true
                        throw IllegalStateException("Not a Hybrid Player Host")
                    }

                    hasEverConnected = true
                    reconnectAttempt = 0
                    _isReconnecting.value = false
                    val realHostName = wp.getOrNull(2)?.ifBlank { expectedHostName } ?: expectedHostName
                    val resolvedStreamPort = wp.getOrNull(3)?.toIntOrNull() ?: streamPort
                    val room = wp.getOrNull(4).orEmpty()
                    _guestConnectedHostName.value = realHostName
                    _roomCode.value = room
                    _hostIpAddress.value = hostIp
                    _statusMessage.value = "Synced with $realHostName • Ready for Live Audio!"

                    // Fast initial 3-burst NTP calibration + steady 2.2s RTT ping loop
                    val pingJob = launch {
                        repeat(3) {
                            if (!isActive || _role.value != SyncPartyRole.GUEST) return@launch
                            runCatching { sendLine("PING|${System.currentTimeMillis()}") }
                            delay(280L)
                        }
                        while (isActive && _role.value == SyncPartyRole.GUEST) {
                            delay(2200L)
                            runCatching { sendLine("PING|${System.currentTimeMillis()}") }
                        }
                    }

                    while (isActive && _role.value == SyncPartyRole.GUEST && !socket.isClosed) {
                        val line = reader.readLine() ?: break
                        when {
                            line.startsWith("PONG|") -> {
                                val parts = line.split("|")
                                val sentAt = parts.getOrNull(1)?.toLongOrNull() ?: continue
                                val hostTs = parts.getOrNull(2)?.toLongOrNull()
                                val now = System.currentTimeMillis()
                                recordGuestClockSample(sentAt, hostTs, now)
                                runCatching { sendLine("RTT|${_guestRttMs.value}") }
                            }
                            line.startsWith("SYNC|") -> {
                                val state = parseSyncLine(line, streamUrl = { token ->
                                    "http://$hostIp:$resolvedStreamPort/track/$token"
                                })
                                if (state != null) {
                                    _statusMessage.value = "Live Synced • ${state.title}"
                                    guestListener?.onRemoteSyncState(state)
                                }
                            }
                            line.startsWith("CHANNEL|") -> {
                                val ch = SyncSpeakerChannel.fromWireName(line.substringAfter("CHANNEL|", "STEREO"))
                                _guestSpeakerChannel.value = ch
                                guestListener?.onSpeakerChannelChanged(ch)
                                _statusMessage.value = "Speaker Role set to ${ch.displayLabel}"
                            }
                            line.startsWith("REACT|") -> {
                                val rp = line.split("|")
                                val sender = rp.getOrNull(1).orEmpty()
                                val emoji = rp.getOrNull(2).orEmpty()
                                if (emoji.isNotBlank()) emitReactionLocally(sender, emoji)
                            }
                            line.startsWith("KICK|") -> {
                                kickedOrRejected = true
                                val reason = line.substringAfter("KICK|", "Disconnected by Host")
                                _statusMessage.value = reason
                                guestListener?.onDisconnectedFromHost(reason)
                                break
                            }
                        }
                    }
                    pingJob.cancel()
                } catch (e: Exception) {
                    if (kickedOrRejected || !hasEverConnected || reconnectAttempt >= backoffDelaysMs.size) {
                        if (_role.value == SyncPartyRole.GUEST) {
                            val reason = e.message ?: "Connection lost"
                            _isReconnecting.value = false
                            _statusMessage.value = "Could not connect: $reason"
                            _role.value = SyncPartyRole.IDLE
                            guestListener?.onDisconnectedFromHost(reason)
                        }
                        break
                    }
                } finally {
                    activeGuestLineSender = null
                    runCatching { socket?.close() }
                }

                if (kickedOrRejected || _role.value != SyncPartyRole.GUEST || !hasEverConnected) {
                    break
                }
                if (reconnectAttempt < backoffDelaysMs.size) {
                    _isReconnecting.value = true
                    updateGuestSyncQuality(abs(_guestEstimatedDriftMs.value), _guestRttMs.value, true)
                    val waitMs = backoffDelaysMs[reconnectAttempt]
                    reconnectAttempt++
                    _statusMessage.value = "Reconnecting to ${_guestConnectedHostName.value} ($reconnectAttempt/${backoffDelaysMs.size})..."
                    delay(waitMs)
                } else {
                    _isReconnecting.value = false
                    _statusMessage.value = "Connection lost with ${_guestConnectedHostName.value}"
                    _role.value = SyncPartyRole.IDLE
                    guestListener?.onDisconnectedFromHost("Connection lost")
                    break
                }
            }
            _isReconnecting.value = false
            if (_role.value == SyncPartyRole.GUEST) {
                _role.value = SyncPartyRole.IDLE
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun joinPartyOverBluetooth(context: Context, device: BluetoothDevice) {
        stopParty()
        appContext = context.applicationContext
        val deviceName = runCatching { device.name }.getOrNull().orEmpty().ifBlank { "Bluetooth Host" }
        _role.value = SyncPartyRole.GUEST
        _guestTransportMode.value = "Bluetooth"
        _guestConnectedHostName.value = deviceName
        _guestSpeakerChannel.value = SyncSpeakerChannel.STEREO
        _isReconnecting.value = false
        synchronized(rttSamples) { rttSamples.clear() }
        synchronized(clockOffsetSamples) { clockOffsetSamples.clear() }
        calibratedClockOffsetMs = 0L
        hasClockCalibration = false
        _statusMessage.value = "Connecting over Bluetooth to $deviceName..."

        guestSessionJob = engineScope.launch {
            var btSocket: BluetoothSocket? = null
            val btCachedTracks = HashMap<String, String>()
            try {
                btSocket = device.createInsecureRfcommSocketToServiceRecord(BT_PARTY_UUID)
                btSocket.connect()
                guestBtSocket = btSocket

                val dataIn = DataInputStream(BufferedInputStream(btSocket.inputStream))
                val dataOut = DataOutputStream(BufferedOutputStream(btSocket.outputStream))
                val writeLock = Any()

                fun sendBtText(line: String) {
                    synchronized(writeLock) {
                        dataOut.writeByte(1)
                        dataOut.writeUTF(line)
                        dataOut.flush()
                    }
                }

                activeGuestLineSender = { line -> sendBtText(line) }
                sendBtText("HELLO|$APP_SIGNATURE|${getLocalDeviceName().replace("|", "")}")
                val type0 = dataIn.readByte().toInt()
                if (type0 != 1) throw IllegalStateException("Unexpected Bluetooth response")
                val welcome = dataIn.readUTF()
                val wp = welcome.split("|")
                if (wp.firstOrNull() == "REJECT") {
                    throw IllegalStateException(wp.getOrNull(1) ?: "Rejected by Host")
                }
                if (wp.firstOrNull() != "WELCOME" || wp.getOrNull(1) != APP_SIGNATURE) {
                    throw IllegalStateException("Hybrid Player Host not running on $deviceName")
                }

                val realHostName = wp.getOrNull(2)?.ifBlank { deviceName } ?: deviceName
                _guestConnectedHostName.value = realHostName
                _statusMessage.value = "Bluetooth Synced with $realHostName!"

                val btPingJob = launch {
                    while (isActive && _role.value == SyncPartyRole.GUEST) {
                        delay(3000L)
                        runCatching { sendBtText("PING|${System.currentTimeMillis()}") }
                    }
                }

                while (isActive && _role.value == SyncPartyRole.GUEST && btSocket.isConnected) {
                    val frameType = dataIn.readByte().toInt()
                    when (frameType) {
                        1 -> {
                            val line = dataIn.readUTF()
                            when {
                                line.startsWith("PONG|") -> {
                                    val parts = line.split("|")
                                    val sentAt = parts.getOrNull(1)?.toLongOrNull() ?: continue
                                    val hostTs = parts.getOrNull(2)?.toLongOrNull()
                                    recordGuestClockSample(sentAt, hostTs, System.currentTimeMillis())
                                }
                                line.startsWith("SYNC|") -> {
                                    val state = parseSyncLine(line, streamUrl = { token ->
                                        btCachedTracks[token].orEmpty()
                                    })
                                    if (state != null && state.streamUrlOrLocalPath.isNotBlank()) {
                                        _statusMessage.value = "Bluetooth Sync • ${state.title}"
                                        guestListener?.onRemoteSyncState(state)
                                    }
                                }
                                line.startsWith("CHANNEL|") -> {
                                    val ch = SyncSpeakerChannel.fromWireName(line.substringAfter("CHANNEL|", "STEREO"))
                                    _guestSpeakerChannel.value = ch
                                    guestListener?.onSpeakerChannelChanged(ch)
                                }
                                line.startsWith("REACT|") -> {
                                    val rp = line.split("|")
                                    val sender = rp.getOrNull(1).orEmpty()
                                    val emoji = rp.getOrNull(2).orEmpty()
                                    if (emoji.isNotBlank()) emitReactionLocally(sender, emoji)
                                }
                                line.startsWith("KICK|") -> {
                                    val reason = line.substringAfter("KICK|", "Removed by Host")
                                    _statusMessage.value = reason
                                    guestListener?.onDisconnectedFromHost(reason)
                                    break
                                }
                            }
                        }
                        2 -> {
                            // Receive relayed audio file over Bluetooth RFCOMM
                            val token = dataIn.readUTF()
                            val ext = dataIn.readUTF().ifBlank { "mp3" }
                            val fileSize = dataIn.readLong()
                            _statusMessage.value = "Buffering Bluetooth Audio..."
                            val cacheFile = File(context.cacheDir, "hybrid_bt_sync_$token.$ext")
                            FileOutputStream(cacheFile).use { fos ->
                                val buf = ByteArray(16384)
                                var remaining = fileSize
                                while (remaining > 0L) {
                                    val read = dataIn.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                                    if (read == -1) break
                                    fos.write(buf, 0, read)
                                    remaining -= read
                                }
                            }
                            btCachedTracks[token] = cacheFile.absolutePath
                        }
                    }
                }
                btPingJob.cancel()
            } catch (e: Exception) {
                if (_role.value == SyncPartyRole.GUEST) {
                    val reason = e.message ?: "Bluetooth link closed"
                    _statusMessage.value = "Bluetooth Sync failed: $reason"
                    _role.value = SyncPartyRole.IDLE
                    guestListener?.onDisconnectedFromHost(reason)
                }
            } finally {
                activeGuestLineSender = null
                runCatching { btSocket?.close() }
                if (_role.value == SyncPartyRole.GUEST) {
                    _role.value = SyncPartyRole.IDLE
                }
            }
        }
    }

    internal fun parseSyncLine(
        line: String,
        streamUrl: (token: String) -> String
    ): RemoteSyncTrackState? {
        val p = line.split("|")
        if (p.size < 10) return null
        val trackId = p[1]
        val title = p[2]
        val artist = p[3]
        val durationMs = p[4].toLongOrNull() ?: 0L
        val posMs = p[5].toLongOrNull() ?: 0L
        val isPlaying = p[6].equals("true", ignoreCase = true)
        val speed = p[7].toFloatOrNull() ?: 1.0f
        val token = p[8]
        val hostSentAtMs = p.getOrNull(9)?.toLongOrNull()
        val forceHardSync = p.getOrNull(10).equals("FORCE", ignoreCase = true)

        val networkDelayMs = if (hasClockCalibration && hostSentAtMs != null && hostSentAtMs > 0L) {
            val estimatedHostNow = System.currentTimeMillis() + calibratedClockOffsetMs
            (estimatedHostNow - hostSentAtMs).coerceIn(0L, 1200L)
        } else {
            (_guestRttMs.value / 2L).coerceIn(0L, 600L)
        }
        val totalCompensationMs = ((networkDelayMs * speed).toLong() + _guestManualOffsetMs.value)
        val compensatedPos = if (isPlaying) (posMs + totalCompensationMs).coerceAtLeast(0L) else posMs
        return RemoteSyncTrackState(
            trackId = trackId,
            title = title,
            artist = artist,
            durationMs = durationMs,
            positionMs = compensatedPos,
            isPlaying = isPlaying,
            speed = speed,
            streamUrlOrLocalPath = streamUrl(token),
            streamToken = token,
            estimatedLatencyMs = _guestRttMs.value,
            forceHardSync = forceHardSync
        )
    }

    fun stopParty() {
        stopDiscovery()
        _role.value = SyncPartyRole.IDLE
        _isBluetoothHostActive.value = false
        _isReconnecting.value = false
        _hostSpeakerChannel.value = SyncSpeakerChannel.STEREO
        _guestSpeakerChannel.value = SyncSpeakerChannel.STEREO
        _guestEstimatedDriftMs.value = 0L
        _guestSyncQuality.value = SyncQualityLevel.GOOD
        _latestReaction.value = null
        activeGuestLineSender = null
        hasClockCalibration = false
        calibratedClockOffsetMs = 0L
        synchronized(rttSamples) { rttSamples.clear() }
        synchronized(clockOffsetSamples) { clockOffsetSamples.clear() }
        guestListener?.onSpeakerChannelChanged(SyncSpeakerChannel.STEREO)

        hostJobs.forEach { it.cancel() }
        hostJobs.clear()

        guestSessionJob?.cancel()
        guestSessionJob = null

        activeHostClients.forEach { runCatching { it.closeAction() } }
        activeHostClients.clear()
        _connectedGuests.value = emptyList()

        runCatching { tcpControlServer?.close() }
        tcpControlServer = null
        runCatching { httpStreamServer?.close() }
        httpStreamServer = null
        runCatching { btServerSocket?.close() }
        btServerSocket = null

        runCatching { guestTcpSocket?.close() }
        guestTcpSocket = null
        runCatching { guestBtSocket?.close() }
        guestBtSocket = null

        _guestConnectedHostName.value = ""
        _guestTransportMode.value = ""
        _statusMessage.value = "Ready to Host or Join a Sync Music Party (Up to 5 Phones)"
    }

    // Quick System Settings Openers (Hotspot / Wi-Fi / Bluetooth)
    fun openHotspotSettings(context: Context) {
        val intents = listOf(
            Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_WIFI_SETTINGS)
        )
        for (intent in intents) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
    }

    fun openWifiSettings(context: Context) {
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_WIFI)
            } else {
                Intent(Settings.ACTION_WIFI_SETTINGS)
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun openBluetoothSettings(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }
}
