package com.example.helpers

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.ParcelUuid
import android.provider.Settings
import android.webkit.MimeTypeMap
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
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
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
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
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
    val lastSeenMs: Long = System.currentTimeMillis(),
    val bluetoothDevice: BluetoothDevice? = null,
    val transport: String = "Wi-Fi / Hotspot",
    val bleL2capPsm: Int = 0,
    val hotspotSsid: String = "",
    val hotspotPass: String = "",
    val p2pDeviceAddress: String = ""
)

data class ParsedSyncQrPayload(
    val hostIp: String,
    val ctrlPort: Int,
    val streamPort: Int,
    val roomCode: String,
    val hostName: String,
    val bleL2capPsm: Int = 0,
    val hotspotSsid: String = "",
    val hotspotPass: String = "",
    val p2pDeviceAddress: String = ""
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
 *   2. Pure Bluetooth RFCOMM Automatic Fallback (UUID 8c6f4b2e-7b9d-4c88-a7f1-61b5d9a4c501) with automatic audio file relay + real-time sync commands
 *   3. Instant QR Code (`HMP1|ip|ctrlPort|streamPort|roomCode|hostName`) + Bi-Directional Hybrid Radar
 */
object HybridSyncMusicEngine {

    const val MAX_GUEST_DEVICES = 5
    const val SYNC_CTRL_PORT = 49321
    const val SYNC_STREAM_PORT = 49322
    const val SYNC_BEACON_UDP_PORT = 49323
    const val SYNC_GUEST_INVITE_PORT = 49324
    const val APP_SIGNATURE = "HYBRID_PLAYER_SYNC_V1"
    const val QR_PREFIX = "HMP1"

    private const val BT_SERVICE_NAME = "HybridPlayerSyncParty"
    private val BT_PARTY_UUID: UUID = UUID.fromString("8c6f4b2e-7b9d-4c88-a7f1-61b5d9a4c501")
    private val BLE_PARTY_SERVICE_UUID: UUID = UUID.fromString("0000fd81-0000-1000-8000-00805f9b34fb")
    private val localNodeId: String = UUID.randomUUID().toString().replace("-", "").take(8)

    interface GuestPlaybackListener {
        fun onRemoteSyncState(state: RemoteSyncTrackState)
        fun onDisconnectedFromHost(reason: String)
        fun onSpeakerChannelChanged(channel: SyncSpeakerChannel) {}
        fun onManualOffsetAdjusted(deltaMs: Int) {}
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

    private val _isConnecting = MutableStateFlow(false)
    val isConnecting: StateFlow<Boolean> = _isConnecting.asStateFlow()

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

    private val _localHotspotSsid = MutableStateFlow("")
    val localHotspotSsid: StateFlow<String> = _localHotspotSsid.asStateFlow()

    private val _localHotspotPassword = MutableStateFlow("")
    val localHotspotPassword: StateFlow<String> = _localHotspotPassword.asStateFlow()

    private val _isLocalHotspotActive = MutableStateFlow(false)
    val isLocalHotspotActive: StateFlow<Boolean> = _isLocalHotspotActive.asStateFlow()

    @Volatile
    private var localHotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var guestListener: GuestPlaybackListener? = null

    // NTP-style sliding window clock offset calibration for Guest (HostClock - GuestClock)
    private data class ClockCalibrationSample(val rttMs: Long, val offsetMs: Long)
    private val rttSamples = ArrayDeque<Long>()
    private val clockOffsetSamples = ArrayDeque<ClockCalibrationSample>()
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
    private val tokenToTrackMap = ConcurrentHashMap<String, MediaItem>()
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
        val nodeId: String = "",
        @Volatile var lastSentBtToken: String = ""
    )

    private val activeHostClients = CopyOnWriteArrayList<HostClientSession>()
    private var tcpControlServer: ServerSocket? = null
    private var httpStreamServer: ServerSocket? = null
    private var btServerSocket: BluetoothServerSocket? = null
    private var btL2capServerSocket: BluetoothServerSocket? = null
    private val isStartingBtHost = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile
    private var hostBleL2capPsm: Int = 0
    private val _hostBleL2capPsm = MutableStateFlow(0)
    val hostBleL2capPsmFlow: StateFlow<Int> = _hostBleL2capPsm.asStateFlow()
    private var hostJobs = mutableListOf<Job>()

    // Guest Sockets & Jobs
    private var guestTcpSocket: Socket? = null
    private var guestBtSocket: BluetoothSocket? = null
    private var guestInviteTcpServer: ServerSocket? = null
    private var guestInviteBtServer: BluetoothServerSocket? = null
    private var guestInviteL2capServer: BluetoothServerSocket? = null
    @Volatile
    private var guestBleL2capPsm: Int = 0
    private var guestSessionJob: Job? = null
    private var discoveryJob: Job? = null
    @Volatile
    private var lastQrJoinAttemptMs: Long = 0L
    @Volatile
    private var lastClassicBtDiscoveryMs: Long = 0L
    private val liveDiscoveredBtDevices = ConcurrentHashMap<String, BluetoothDevice>()
    private val btRelayJobs = ConcurrentHashMap<String, Job>()
    private val extractedAudioCache = ConcurrentHashMap<String, File>()
    private val failedExtractionTokens = ConcurrentHashMap.newKeySet<String>()
    private val extractionLocks = ConcurrentHashMap<String, Any>()

    private data class BlePartyBeaconInfo(
        val device: BluetoothDevice,
        val deviceName: String,
        val l2capPsm: Int,
        val roomCode: String,
        val isHost: Boolean,
        val lastSeenMs: Long = System.currentTimeMillis()
    )
    private val liveBlePartyPeers = ConcurrentHashMap<String, BlePartyBeaconInfo>()
    private var activeBleAdvertiser: BluetoothLeAdvertiser? = null
    private var activeBleAdvertiseCallback: AdvertiseCallback? = null
    private var activeBleScanner: BluetoothLeScanner? = null
    private var activeBleScanCallback: ScanCallback? = null
    @Volatile
    private var btReceiverRegistered = false
    private var btReceiverContext: Context? = null

    private val btFoundReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BluetoothDevice.ACTION_FOUND) {
                val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                }
                val addr = runCatching { device?.address }.getOrNull()
                if (device != null && !addr.isNullOrBlank()) {
                    liveDiscoveredBtDevices[addr] = device
                }
            }
        }
    }

    fun setGuestPlaybackListener(listener: GuestPlaybackListener?) {
        guestListener = listener
    }

    fun setGuestManualOffsetMs(offsetMs: Int) {
        val oldVal = _guestManualOffsetMs.value
        val newVal = offsetMs.coerceIn(-500, 500)
        _guestManualOffsetMs.value = newVal
        val delta = newVal - oldVal
        if (delta != 0 && _role.value == SyncPartyRole.GUEST) {
            guestListener?.onManualOffsetAdjusted(delta)
        }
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
            while (rttSamples.size > 9) rttSamples.removeFirst()
            // Favor the lower-percentile RTT so occasional spikes do not inflate beat estimation
            val sortedRtt = rttSamples.sorted()
            _guestRttMs.value = sortedRtt[(sortedRtt.size / 3).coerceAtMost(sortedRtt.lastIndex)]
        }
        if (hostTimeMs != null && hostTimeMs > 0L) {
            val (_, offset) = estimateClockOffsetMs(sentAtMs, hostTimeMs, receivedAtMs)
            synchronized(clockOffsetSamples) {
                clockOffsetSamples.addLast(ClockCalibrationSample(rtt, offset))
                while (clockOffsetSamples.size > 10) clockOffsetSamples.removeFirst()
                // Prefer the lowest-RTT samples where network queueing asymmetry is smallest
                val bestOffsets = clockOffsetSamples.sortedBy { it.rttMs }.take(3).map { it.offsetMs }
                calibratedClockOffsetMs = computeMedianLong(bestOffsets)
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
        val sender = getLocalBluetoothName().replace("|", "").take(20)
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
            nodeId = current.nodeId,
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
        val rawBrand = runCatching { Build.MANUFACTURER }.getOrNull().orEmpty().ifBlank { "Hybrid" }
        val brand = rawBrand.replaceFirstChar { it.uppercase() }
        val model = runCatching { Build.MODEL }.getOrNull().orEmpty().ifBlank { "Android" }
        return if (model.startsWith(brand, ignoreCase = true)) model else "$brand $model"
    }

    @SuppressLint("MissingPermission")
    fun getLocalBluetoothName(context: Context? = appContext): String {
        val ctx = context ?: appContext ?: return getLocalDeviceName()
        return try {
            if (WifiDirectTransferEngine.hasBluetoothPermissions(ctx)) {
                val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val btName = bm?.adapter?.name?.trim().orEmpty()
                if (btName.isNotBlank()) return btName
            }
            val settingsBtName = runCatching {
                Settings.Secure.getString(ctx.contentResolver, "bluetooth_name")
            }.getOrNull()?.trim().orEmpty()
            if (settingsBtName.isNotBlank()) settingsBtName else getLocalDeviceName()
        } catch (_: Exception) {
            getLocalDeviceName()
        }
    }

    fun buildQrPayload(): String {
        val ip = _hostIpAddress.value.ifBlank { "192.168.43.1" }
        val code = _roomCode.value.ifBlank { "1001" }
        val shortName = getLocalBluetoothName(appContext).replace("|", "").take(20)
        val base = "$QR_PREFIX|$ip|$SYNC_CTRL_PORT|$SYNC_STREAM_PORT|$code|$shortName|$hostBleL2capPsm"
        val ssid = _localHotspotSsid.value.trim()
        val pass = _localHotspotPassword.value.trim()
        return if (_isLocalHotspotActive.value && ssid.isNotBlank()) {
            val encSsid = runCatching { URLEncoder.encode(ssid, "UTF-8") }.getOrElse { ssid.replace("|", "") }
            val encPass = runCatching { URLEncoder.encode(pass, "UTF-8") }.getOrElse { pass.replace("|", "") }
            "$base|HS:$encSsid|HP:$encPass"
        } else {
            base
        }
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
                val psm = parts.getOrNull(6)?.trim()?.toIntOrNull() ?: 0
                var hsSsid = ""
                var hsPass = ""
                parts.drop(6).forEach { seg ->
                    when {
                        seg.startsWith("HS:") -> hsSsid = runCatching { URLDecoder.decode(seg.removePrefix("HS:"), "UTF-8") }.getOrDefault("").trim()
                        seg.startsWith("HP:") -> hsPass = runCatching { URLDecoder.decode(seg.removePrefix("HP:"), "UTF-8") }.getOrDefault("").trim()
                    }
                }
                if (ip.isNotBlank()) {
                    return ParsedSyncQrPayload(ip, ctrlPort, streamPort, code, name, psm, hsSsid, hsPass)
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
                hostName = matchedDiscovered.hostName,
                bleL2capPsm = matchedDiscovered.bleL2capPsm,
                hotspotSsid = matchedDiscovered.hotspotSsid,
                hotspotPass = matchedDiscovered.hotspotPass,
                p2pDeviceAddress = matchedDiscovered.p2pDeviceAddress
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
        WifiDirectTransferEngine.acquireHighSpeedWifiLock(appContext)

        val realLanIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context)
        val localIp = realLanIp.ifBlank { "192.168.43.1" }
        _hostIpAddress.value = localIp
        val generatedCode = ((abs((localIp + getLocalBluetoothName(context)).hashCode()) % 9000) + 1000).toString()
        _roomCode.value = generatedCode

        updateHostTrackSnapshot(initialTrack, isPlaying, positionMs, speed)
        val startToken = hostCurrentToken
        if (initialTrack != null && initialTrack.isVideo && startToken != "0") {
            engineScope.launch(Dispatchers.IO) {
                resolveOrExtractSyncAudioFile(appContext ?: context.applicationContext, initialTrack, startToken)
            }
        }
        _statusMessage.value = "Host Party LIVE • Waiting for Hybrid Player phones (0/$MAX_GUEST_DEVICES)"

        // If offline without an active Wi-Fi/Hotspot IP, automatically engage Local Party Hotspot using granted Wi-Fi/Location permissions
        if (realLanIp.isBlank() && !_isLocalHotspotActive.value) {
            startLocalPartyHotspot(context.applicationContext, openSettingsOnFail = false)
        }

        // 1. Start HTTP Range Audio Stream Server (Port 49322)
        hostJobs += engineScope.launch { runHttpAudioStreamServer() }

        // 2. Start TCP Sync Control Server (Port 49321, max 5 guests)
        hostJobs += engineScope.launch { runTcpControlServer() }

        // 3. Start UDP Discovery Beacon (Port 49323)
        hostJobs += engineScope.launch { runUdpHostBeacon(context.applicationContext) }

        // 4. Register Android NsdManager Zero-Conf Service (_hybridsync._tcp.)
        registerHostNsdService(context.applicationContext)

        // 5. Start Bluetooth RFCOMM + BLE L2CAP Host Server (if Bluetooth radio & permission are available)
        hostJobs += engineScope.launch { runBluetoothHostServer(context.applicationContext) }

        // 6. Precision Heartbeat + IP Refresh + Auto-Start Bluetooth/BLE Server if Bluetooth was turned on after Host started
        hostJobs += engineScope.launch {
            var tick = 0
            while (isActive && _role.value == SyncPartyRole.HOST) {
                delay(750L)
                tick++
                if (tick % 2 == 0) {
                    val latestIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context.applicationContext)
                    if (latestIp.isNotBlank() && latestIp != _hostIpAddress.value) {
                        _hostIpAddress.value = latestIp
                    }
                    if (!_isBluetoothHostActive.value &&
                        WifiDirectTransferEngine.hasBluetoothPermissions(context.applicationContext) &&
                        WifiDirectTransferEngine.isBluetoothRadioEnabled(context.applicationContext)
                    ) {
                        hostJobs += engineScope.launch { runBluetoothHostServer(context.applicationContext) }
                    }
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
        val activeToken = hostCurrentToken
        val trackChanged = activeToken != previousToken
        engineScope.launch {
            // Immediately broadcast LAN state (<5ms) so Wi-Fi/Hotspot guests never wait for Bluetooth or extraction!
            broadcastCurrentStateToAllGuests(isHeartbeat = false)
            if (trackChanged && track != null) {
                if (track.isVideo) {
                    engineScope.launch(Dispatchers.IO) {
                        resolveOrExtractSyncAudioFile(appContext ?: return@launch, track, activeToken)
                        pushTrackToBluetoothGuestsIfNeeded(track, activeToken)
                    }
                } else {
                    pushTrackToBluetoothGuestsIfNeeded(track, activeToken)
                }
            }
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
        if (track != null && hostCurrentToken != "0") {
            tokenToTrackMap[hostCurrentToken] = track
            if (tokenToTrackMap.size > 6) {
                val keysToDrop = tokenToTrackMap.keys.filter { it != hostCurrentToken }.take(tokenToTrackMap.size - 6)
                keysToDrop.forEach { tokenToTrackMap.remove(it) }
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

    private fun escapeWireField(raw: String): String {
        return raw
            .replace("%", "%25")
            .replace("|", "%7C")
            .replace("\n", " ")
            .replace("\r", " ")
    }

    private fun unescapeWireField(raw: String): String {
        return raw
            .replace("%7C", "|")
            .replace("%25", "%")
    }

    private fun buildSyncLine(forceHardSync: Boolean = false): String? {
        val track = hostCurrentTrack ?: return null
        val livePos = computeLiveHostPositionMs()
        val safeTitle = escapeWireField(track.cleanTitle)
        val safeArtist = escapeWireField(track.artist.ifBlank { "Hybrid Sync Party" })
        val safeId = escapeWireField(track.id)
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
        btRelayJobs.remove(session.guest.id)?.cancel()
        activeHostClients.remove(session)
        runCatching { session.closeAction() }
        refreshConnectedGuestsFlow()
    }

    private fun evictStaleHostSessions(address: String, nodeId: String, deviceName: String) {
        val stale = activeHostClients.filter { existing ->
            (nodeId.isNotBlank() && existing.nodeId == nodeId) ||
                (address.isNotBlank() && existing.guest.address == address && existing.guest.deviceName == deviceName)
        }
        stale.forEach { removeHostClient(it) }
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
                val hostName = getLocalBluetoothName(appContext).replace("|", "")
                val trackTitle = hostCurrentTrack?.cleanTitle?.replace("|", "") ?: "Ready to Play"
                sendLine(
                    buildProbeOkLine(
                        hostName = hostName,
                        roomCode = _roomCode.value,
                        streamPort = SYNC_STREAM_PORT,
                        trackTitle = trackTitle,
                        connectedCount = activeHostClients.size,
                        maxGuests = MAX_GUEST_DEVICES,
                        nodeId = localNodeId,
                        hotspotSsid = if (_isLocalHotspotActive.value) _localHotspotSsid.value else "",
                        hotspotPass = if (_isLocalHotspotActive.value) _localHotspotPassword.value else ""
                    )
                )
                runCatching { socket.close() }
                return@withContext
            }

            if (parts.firstOrNull() != "HELLO" || parts.getOrNull(1) != APP_SIGNATURE) {
                sendLine("REJECT|Hybrid Player Required")
                runCatching { socket.close() }
                return@withContext
            }
            val requestedRoom = parts.getOrNull(4)?.trim().orEmpty()
            if (requestedRoom.isNotEmpty() && requestedRoom != _roomCode.value) {
                sendLine("REJECT|Invalid Room Code")
                runCatching { socket.close() }
                return@withContext
            }

            val guestName = parts.getOrNull(2)?.ifBlank { "Hybrid Phone" } ?: "Hybrid Phone"
            val guestNodeId = parts.getOrNull(3)?.trim().orEmpty()
            val guestIp = socket.inetAddress?.hostAddress ?: "LAN"

            evictStaleHostSessions(address = guestIp, nodeId = guestNodeId, deviceName = guestName)

            if (activeHostClients.size >= MAX_GUEST_DEVICES) {
                sendLine("REJECT|Party Full ($MAX_GUEST_DEVICES/$MAX_GUEST_DEVICES)")
                runCatching { socket.close() }
                return@withContext
            }

            val guestId = "tcp_${guestIp}_${System.currentTimeMillis() % 10000}"

            val hostName = getLocalBluetoothName(appContext).replace("|", "")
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
                closeAction = { runCatching { socket.close() } },
                nodeId = guestNodeId
            )
            activeHostClients.add(session)
            refreshConnectedGuestsFlow()

            // Immediately push current song state to newly joined phone!
            buildSyncLine()?.let { syncLine ->
                synchronized(session.writeLock) {
                    sendLine(syncLine)
                }
            }

            // 15s read timeout prevents dead half-open Wi-Fi sockets from leaking party slots
            socket.soTimeout = 15_000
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
                                nodeId = currentSession.nodeId,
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
            socket.tcpNoDelay = true
            socket.sendBufferSize = 262144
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

            val out = BufferedOutputStream(socket.getOutputStream(), 262144)
            val reqPath = requestLine.split(" ").getOrNull(1).orEmpty().substringBefore("?").trim()
            val ctx = appContext

            // Browser Party JSON Status endpoint (for iPhone / PC / Chrome Guest Web Player)
            if (reqPath == "/now") {
                val track = hostCurrentTrack
                val livePos = computeLiveHostPositionMs()
                val safeTitle = (track?.cleanTitle ?: "Waiting for Host Track...")
                    .replace("\\", "\\\\").replace("\"", "\\\"")
                val safeArtist = (track?.artist?.ifBlank { "Hybrid Sync Party" } ?: "Hybrid Player")
                    .replace("\\", "\\\\").replace("\"", "\\\"")
                val json = """{"title":"$safeTitle","artist":"$safeArtist","posMs":$livePos,"durationMs":${track?.duration ?: 0L},"playing":$hostIsPlaying,"speed":$hostSpeed,"token":"$hostCurrentToken","room":"${_roomCode.value}"}"""
                val bytes = json.toByteArray(Charsets.UTF_8)
                out.write(
                    ("HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nAccess-Control-Allow-Origin: *\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.UTF_8)
                )
                out.write(bytes)
                out.flush()
                return
            }

            // Browser Party Live Web Player (GET / or /party) — lets ANY phone/PC listen in sync via browser!
            if (reqPath.isEmpty() || reqPath == "/" || reqPath == "/party") {
                val htmlBytes = buildBrowserPartyHtml(
                    hostName = getLocalBluetoothName(ctx),
                    roomCode = _roomCode.value.ifBlank { "1001" }
                ).toByteArray(Charsets.UTF_8)
                out.write(
                    ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${htmlBytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.UTF_8)
                )
                out.write(htmlBytes)
                out.flush()
                return
            }

            val reqToken = reqPath.substringAfter("/track/", "").trim()
            val track = if (reqToken.isNotBlank() && reqToken != "current") {
                tokenToTrackMap[reqToken] ?: hostCurrentTrack
            } else {
                hostCurrentTrack
            }
            if (track == null || ctx == null) {
                val body = "No track active".toByteArray()
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(body)
                out.flush()
                return
            }

            val resolvedToken = if (reqToken.isNotBlank() && reqToken != "current") reqToken else hostCurrentToken
            val extractedFile = if (track.isVideo) {
                resolveOrExtractSyncAudioFile(ctx, track, resolvedToken)
            } else {
                null
            }
            val isHead = requestLine.startsWith("HEAD", ignoreCase = true)
            val totalLength = if (extractedFile != null && extractedFile.exists()) {
                extractedFile.length()
            } else {
                resolveTrackLength(ctx, track)
            }
            val mimeType = if (extractedFile != null) {
                when (extractedFile.extension.lowercase()) {
                    "webm" -> "audio/webm"
                    "ogg" -> "audio/ogg"
                    else -> "audio/mp4"
                }
            } else {
                guessAudioMimeType(track.path, track.format)
            }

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
                val streamSource: InputStream? = if (extractedFile != null && extractedFile.exists()) {
                    FileInputStream(extractedFile)
                } else {
                    openTrackInputStream(ctx, track)
                }
                streamSource?.use { rawIn ->
                    val input = BufferedInputStream(rawIn, 262144)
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
                    val buffer = ByteArray(262144)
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

    /**
     * Native MediaExtractor + MediaMuxer zero-transcode audio extractor:
     * Strips 4K/8K video frames from a video track into a tiny ~3-6MB .m4a file so Sync Party
     * streams smoothly over Wi-Fi AND fits easily inside Bluetooth relay limits!
     */
    private fun resolveOrExtractSyncAudioFile(context: Context, track: MediaItem, token: String): File? {
        if (!track.isVideo || token.isBlank() || token == "0") return null
        extractedAudioCache[token]?.takeIf { it.exists() && it.length() > 1024L }?.let { return it }
        if (token in failedExtractionTokens) return null

        val lock = extractionLocks.getOrPut(token) { Any() }
        synchronized(lock) {
            extractedAudioCache[token]?.takeIf { it.exists() && it.length() > 1024L }?.let { return it }
            if (token in failedExtractionTokens) return null

            val safeToken = token.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val existingCached = listOf("m4a", "webm", "ogg")
                .map { ext -> File(context.cacheDir, "hybrid_sync_audio_${safeToken}.$ext") }
                .firstOrNull { it.exists() && it.length() > 1024L }
            if (existingCached != null) {
                extractedAudioCache[token] = existingCached
                return existingCached
            }

            var extractor: MediaExtractor? = null
            var muxer: MediaMuxer? = null
            var tempFile: File? = null
            try {
                // Keep cache compact (max 3 extracted tracks)
                runCatching {
                    val existing = context.cacheDir.listFiles { f -> f.name.startsWith("hybrid_sync_audio_") }
                    if (existing != null && existing.size > 4) {
                        existing.sortedBy { it.lastModified() }.take(existing.size - 3).forEach { it.delete() }
                    }
                }
                extractor = MediaExtractor()
                if (track.path.startsWith("content://")) {
                    extractor.setDataSource(context, Uri.parse(track.path), null)
                } else {
                    extractor.setDataSource(track.path)
                }
                var aacTrackIdx = -1
                var aacFormat: MediaFormat? = null
                var webmTrackIdx = -1
                var webmFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
                    if (aacTrackIdx < 0 && (mime.startsWith("audio/mp4") || mime.startsWith("audio/aac") || mime == "audio/3gpp")) {
                        aacTrackIdx = i
                        aacFormat = fmt
                        break
                    } else if (webmTrackIdx < 0 && (mime == "audio/opus" || mime == "audio/vorbis")) {
                        webmTrackIdx = i
                        webmFormat = fmt
                    }
                }
                val (audioTrackIdx, audioFormat, outExt, muxFormat) = when {
                    aacTrackIdx >= 0 && aacFormat != null -> {
                        arrayOf(aacTrackIdx, aacFormat, "m4a", MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    }
                    webmTrackIdx >= 0 && webmFormat != null -> {
                        arrayOf(webmTrackIdx, webmFormat, "webm", MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM)
                    }
                    else -> {
                        failedExtractionTokens.add(token)
                        return null
                    }
                }
                val chosenIdx = audioTrackIdx as Int
                val chosenFmt = audioFormat as MediaFormat
                val chosenExt = outExt as String
                val chosenMuxFmt = muxFormat as Int
                val finalFile = File(context.cacheDir, "hybrid_sync_audio_${safeToken}.$chosenExt")
                val tmp = File(context.cacheDir, "hybrid_sync_audio_${safeToken}.tmp")
                tempFile = tmp

                extractor.selectTrack(chosenIdx)
                if (tmp.exists()) tmp.delete()
                muxer = MediaMuxer(tmp.absolutePath, chosenMuxFmt)
                val muxAudioTrack = muxer.addTrack(chosenFmt)
                muxer.start()

                val maxInput = if (chosenFmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    chosenFmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(64 * 1024, 1024 * 1024)
                } else {
                    256 * 1024
                }
                val buf = ByteBuffer.allocate(maxInput)
                val info = MediaCodec.BufferInfo()
                while (true) {
                    info.offset = 0
                    info.size = extractor.readSampleData(buf, 0)
                    if (info.size < 0) break
                    info.presentationTimeUs = extractor.sampleTime
                    @Suppress("DEPRECATION")
                    val flags = extractor.sampleFlags
                    info.flags = if ((flags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    muxer.writeSampleData(muxAudioTrack, buf, info)
                    extractor.advance()
                }
                muxer.stop()
                muxer.release()
                muxer = null
                if (tmp.exists() && tmp.length() > 1024L) {
                    if (finalFile.exists()) finalFile.delete()
                    if (tmp.renameTo(finalFile)) {
                        extractedAudioCache[token] = finalFile
                        return finalFile
                    }
                }
                failedExtractionTokens.add(token)
                return null
            } catch (_: Exception) {
                runCatching { tempFile?.delete() }
                failedExtractionTokens.add(token)
                return null
            } finally {
                runCatching { muxer?.release() }
                runCatching { extractor?.release() }
            }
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

    private fun encodeWireToken(value: String): String =
        runCatching { URLEncoder.encode(value, "UTF-8") }.getOrElse { value.replace("|", "") }

    private fun decodeWireToken(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault("").trim()

    internal fun buildProbeOkLine(
        hostName: String,
        roomCode: String,
        streamPort: Int,
        trackTitle: String,
        connectedCount: Int,
        maxGuests: Int,
        nodeId: String = localNodeId,
        hotspotSsid: String = "",
        hotspotPass: String = ""
    ): String {
        val base = "PROBE_OK|$APP_SIGNATURE|${hostName.replace("|", " ")}|$roomCode|$streamPort|${trackTitle.replace("|", " ")}|$connectedCount|$maxGuests|$nodeId"
        return if (hotspotSsid.isNotBlank()) {
            "$base|HS:${encodeWireToken(hotspotSsid)}|HP:${encodeWireToken(hotspotPass)}"
        } else {
            base
        }
    }

    internal fun parseProbeOkLine(
        resp: String,
        ip: String,
        ctrlPort: Int,
        ownNodeId: String = localNodeId
    ): DiscoveredSyncParty? {
        val p = resp.split("|")
        if (p.size < 8 || p[0] != "PROBE_OK" || p[1] != APP_SIGNATURE || p.getOrNull(8) == ownNodeId) {
            return null
        }
        var hsSsid = ""
        var hsPass = ""
        p.drop(9).forEach { seg ->
            when {
                seg.startsWith("HS:") -> hsSsid = decodeWireToken(seg.removePrefix("HS:"))
                seg.startsWith("HP:") -> hsPass = decodeWireToken(seg.removePrefix("HP:"))
            }
        }
        return DiscoveredSyncParty(
            hostName = p[2],
            hostIp = ip,
            ctrlPort = ctrlPort,
            streamPort = p[4].toIntOrNull() ?: SYNC_STREAM_PORT,
            roomCode = p[3],
            currentTrackTitle = p[5],
            connectedCount = p[6].toIntOrNull() ?: 0,
            maxGuests = p[7].toIntOrNull() ?: MAX_GUEST_DEVICES,
            transport = if (hsSsid.isNotBlank()) "Hotspot 5G" else "Wi-Fi / Hotspot",
            hotspotSsid = hsSsid,
            hotspotPass = hsPass
        )
    }

    internal fun buildUdpPartyBeacon(
        roomCode: String,
        hostName: String,
        ip: String,
        ctrlPort: Int,
        streamPort: Int,
        trackTitle: String,
        connectedCount: Int,
        maxGuests: Int,
        nodeId: String = localNodeId,
        hotspotSsid: String = "",
        hotspotPass: String = ""
    ): String {
        val base = "HYBRID_PARTY_BEACON|$APP_SIGNATURE|$roomCode|${hostName.replace("|", " ")}|$ip|$ctrlPort|$streamPort|${trackTitle.replace("|", " ")}|$connectedCount|$maxGuests|$nodeId"
        return if (hotspotSsid.isNotBlank()) {
            "$base|HS:${encodeWireToken(hotspotSsid)}|HP:${encodeWireToken(hotspotPass)}"
        } else {
            base
        }
    }

    internal fun parseUdpPartyBeacon(
        msg: String,
        resolvedHostIp: String,
        ownNodeId: String = localNodeId
    ): DiscoveredSyncParty? {
        val p = msg.split("|")
        if (p.size < 10 || p[0] != "HYBRID_PARTY_BEACON" || p[1] != APP_SIGNATURE) return null
        if (p.getOrNull(10) == ownNodeId) return null
        val effectiveIp = resolvedHostIp.ifBlank { p[4] }
        if (effectiveIp.isBlank()) return null
        var hsSsid = ""
        var hsPass = ""
        p.drop(11).forEach { seg ->
            when {
                seg.startsWith("HS:") -> hsSsid = decodeWireToken(seg.removePrefix("HS:"))
                seg.startsWith("HP:") -> hsPass = decodeWireToken(seg.removePrefix("HP:"))
            }
        }
        return DiscoveredSyncParty(
            hostName = p[3],
            hostIp = effectiveIp,
            ctrlPort = p[5].toIntOrNull() ?: SYNC_CTRL_PORT,
            streamPort = p[6].toIntOrNull() ?: SYNC_STREAM_PORT,
            roomCode = p[2],
            currentTrackTitle = p[7],
            connectedCount = p[8].toIntOrNull() ?: 0,
            maxGuests = p[9].toIntOrNull() ?: MAX_GUEST_DEVICES,
            lastSeenMs = System.currentTimeMillis(),
            transport = if (hsSsid.isNotBlank()) "Hotspot 5G" else "Wi-Fi / Hotspot",
            hotspotSsid = hsSsid,
            hotspotPass = hsPass
        )
    }

    private fun registerHostNsdService(context: Context?) {
        val appCtx = context?.applicationContext ?: return
        if (_role.value != SyncPartyRole.HOST) return
        val ip = _hostIpAddress.value.ifBlank { WifiDirectTransferEngine.getLocalWifiIpAddress(appCtx) }
        val attrs = WifiDirectTransferEngine.buildNsdAttributes(
            deviceName = getLocalBluetoothName(appCtx).replace("|", ""),
            ip = ip,
            tcpPort = SYNC_CTRL_PORT,
            blePsm = hostBleL2capPsm,
            hotspotSsid = if (_isLocalHotspotActive.value) _localHotspotSsid.value else "",
            hotspotPass = if (_isLocalHotspotActive.value) _localHotspotPassword.value else "",
            roomCode = _roomCode.value
        ) + mapOf(
            "streamPort" to SYNC_STREAM_PORT.toString(),
            "nid" to localNodeId
        )
        WifiDirectTransferEngine.registerNsdService(
            context = appCtx,
            serviceType = WifiDirectTransferEngine.NSD_SYNC_TYPE,
            serviceName = "HybridSync_${_roomCode.value}",
            port = SYNC_CTRL_PORT,
            attributes = attrs
        )
    }

    private suspend fun runUdpHostBeacon(context: Context) = withContext(Dispatchers.IO) {
        var multicastLock: WifiManager.MulticastLock? = null
        var socket: DatagramSocket? = null
        try {
            runCatching {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                multicastLock = wm?.createMulticastLock("HybridSyncHostBeaconLock")?.apply {
                    setReferenceCounted(true)
                    acquire()
                }
            }
            socket = DatagramSocket().apply { broadcast = true }
            val globalBroadcast = runCatching { InetAddress.getByName("255.255.255.255") }.getOrNull()
            var cycle = 0
            while (isActive && _role.value == SyncPartyRole.HOST) {
                val freshIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context)
                if (freshIp.isNotBlank() && freshIp != "127.0.0.1" && freshIp != _hostIpAddress.value) {
                    _hostIpAddress.value = freshIp
                    registerHostNsdService(context)
                }
                val ip = _hostIpAddress.value
                if (ip.isNotBlank() && ip != "127.0.0.1") {
                    val hostName = getLocalBluetoothName(context).replace("|", "")
                    val title = hostCurrentTrack?.cleanTitle?.replace("|", "") ?: "Ready to Play"
                    val msg = buildUdpPartyBeacon(
                        roomCode = _roomCode.value,
                        hostName = hostName,
                        ip = ip,
                        ctrlPort = SYNC_CTRL_PORT,
                        streamPort = SYNC_STREAM_PORT,
                        trackTitle = title,
                        connectedCount = activeHostClients.size,
                        maxGuests = MAX_GUEST_DEVICES,
                        nodeId = localNodeId,
                        hotspotSsid = if (_isLocalHotspotActive.value) _localHotspotSsid.value else "",
                        hotspotPass = if (_isLocalHotspotActive.value) _localHotspotPassword.value else ""
                    )
                    val bytes = msg.toByteArray(Charsets.UTF_8)
                    val allLanIps = (WifiDirectTransferEngine.getAllLocalLanIps(context) + ip)
                        .filter { it.count { c -> c == '.' } == 3 }
                        .distinct()
                    val prefixes = allLanIps.map { it.substringBeforeLast('.') }.distinct()
                        .ifEmpty { listOf("192.168.43") }

                    if (globalBroadcast != null) {
                        runCatching {
                            socket.send(DatagramPacket(bytes, bytes.size, globalBroadcast, SYNC_BEACON_UDP_PORT))
                        }
                    }
                    for (prefix in prefixes) {
                        runCatching {
                            socket.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName("$prefix.255"), SYNC_BEACON_UDP_PORT))
                        }
                    }
                    WifiDirectTransferEngine.getPriorityDiscoveryTargets(context, ip).take(10).forEach { gw ->
                        if (gw !in allLanIps) {
                            runCatching {
                                socket.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(gw), SYNC_BEACON_UDP_PORT))
                            }
                        }
                    }
                    // Also unicast UDP beacon across primary DHCP range so hotspots that drop broadcast still deliver it
                    val primaryPrefix = prefixes.first()
                    val startOctet = ((cycle % 5) * 50) + 1
                    val endOctet = (startOctet + 49).coerceAtMost(254)
                    for (octet in startOctet..endOctet) {
                        val candidate = "$primaryPrefix.$octet"
                        if (candidate !in allLanIps) {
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
            runCatching { if (multicastLock?.isHeld == true) multicastLock?.release() }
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
        if (!isStartingBtHost.compareAndSet(false, true)) return@withContext
        try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter ?: return@withContext
            val server = adapter.listenUsingInsecureRfcommWithServiceRecord(BT_SERVICE_NAME, BT_PARTY_UUID)
            btServerSocket = server
            _isBluetoothHostActive.value = true

            // Also open BLE L2CAP Connection-Oriented Channel (Android 10+ API 29) + BLE Radar Beacon
            // so un-paired nearby phones discover this Host in 0.2s and connect over Bluetooth with zero pairing!
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    val l2capServer = adapter.listenUsingInsecureL2capChannel()
                    btL2capServerSocket = l2capServer
                    hostBleL2capPsm = l2capServer.psm
                    _hostBleL2capPsm.value = hostBleL2capPsm
                    hostJobs += engineScope.launch {
                        while (isActive && _role.value == SyncPartyRole.HOST) {
                            val l2capSock = try {
                                l2capServer.accept()
                            } catch (_: Exception) {
                                break
                            }
                            engineScope.launch {
                                handleIncomingBluetoothGuest(l2capSock)
                            }
                        }
                    }
                }
            }
            startBlePartyAdvertising(
                context = context,
                isHost = true,
                l2capPsm = hostBleL2capPsm,
                roomCode = _roomCode.value.ifBlank { "1001" }
            )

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
            isStartingBtHost.set(false)
            stopBlePartyAdvertising()
            runCatching { btL2capServerSocket?.close() }
            btL2capServerSocket = null
            hostBleL2capPsm = 0
            _hostBleL2capPsm.value = 0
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
            val requestedRoom = parts.getOrNull(4)?.trim().orEmpty()
            if (requestedRoom.isNotEmpty() && requestedRoom != _roomCode.value) {
                sendBtText("REJECT|Invalid Room Code")
                runCatching { btSocket.close() }
                return@withContext
            }

            val guestName = parts.getOrNull(2)?.ifBlank { btSocket.remoteDevice?.name ?: "Bluetooth Phone" }
                ?: "Bluetooth Phone"
            val guestNodeId = parts.getOrNull(3)?.trim().orEmpty()
            val guestAddr = btSocket.remoteDevice?.address ?: "BT"

            evictStaleHostSessions(address = guestAddr, nodeId = guestNodeId, deviceName = guestName)

            if (activeHostClients.size >= MAX_GUEST_DEVICES) {
                sendBtText("REJECT|Party Full ($MAX_GUEST_DEVICES/$MAX_GUEST_DEVICES)")
                runCatching { btSocket.close() }
                return@withContext
            }

            val guestId = "bt_${guestAddr}_${System.currentTimeMillis() % 10000}"

            sendBtText("WELCOME|$APP_SIGNATURE|${getLocalBluetoothName(appContext).replace("|", "")}|0|${_roomCode.value}")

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
                closeAction = { runCatching { btSocket.close() } },
                nodeId = guestNodeId
            )
            activeHostClients.add(session)
            refreshConnectedGuestsFlow()

            // Launch non-blocking background Bluetooth audio relay + sync state
            hostCurrentTrack?.let { current ->
                val activeToken = hostCurrentToken
                val activeSession = session
                btRelayJobs.remove(activeSession.guest.id)?.cancel()
                btRelayJobs[activeSession.guest.id] = engineScope.launch(Dispatchers.IO) {
                    relayAudioTrackToSingleBtClient(activeSession, current, activeToken)
                    buildSyncLine()?.let { line ->
                        runCatching {
                            synchronized(activeSession.writeLock) {
                                sendBtText(line)
                            }
                        }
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
                btRelayJobs.remove(client.guest.id)?.cancel()
                btRelayJobs[client.guest.id] = engineScope.launch(Dispatchers.IO) {
                    relayAudioTrackToSingleBtClient(client, track, token)
                    buildSyncLine()?.let { line ->
                        runCatching {
                            synchronized(client.writeLock) {
                                client.writer(line)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun relayAudioTrackToSingleBtClient(client: HostClientSession, track: MediaItem, token: String) {
        val ctx = appContext ?: return
        val dataOut = client.btOutput ?: return
        val extractedFile = if (track.isVideo) resolveOrExtractSyncAudioFile(ctx, track, token) else null
        val length = if (extractedFile != null && extractedFile.exists()) {
            extractedFile.length()
        } else {
            resolveTrackLength(ctx, track)
        }
        if (length <= 0L || length > 35L * 1024L * 1024L) {
            if (length > 35L * 1024L * 1024L && _role.value == SyncPartyRole.HOST) {
                _statusMessage.value = "Track > 35MB • Use Wi-Fi Hotspot for large video/FLAC (${client.guest.deviceName})"
            }
            return
        }
        val streamExt = if (extractedFile != null) {
            extractedFile.extension.ifBlank { "m4a" }
        } else {
            val formatExt = track.format.trim().lowercase()
                .takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) }
            val mimeExt = runCatching {
                val mime = ctx.contentResolver.getType(Uri.parse(track.path))
                if (mime != null) MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) else null
            }.getOrNull()?.trim()?.lowercase()
                ?.takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) }
            val pathExt = track.path.substringBefore('?').substringBefore('#')
                .substringAfterLast('/', "")
                .substringAfterLast('.', "")
                .trim()
                .lowercase()
                .takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) }
            formatExt ?: mimeExt ?: pathExt ?: "mp3"
        }
        val inputStream = if (extractedFile != null && extractedFile.exists()) {
            runCatching { FileInputStream(extractedFile) }.getOrNull()
        } else {
            openTrackInputStream(ctx, track)
        }
        try {
            inputStream?.use { rawIn ->
                synchronized(client.writeLock) {
                    dataOut.writeByte(2) // Frame type 2 = Audio File Payload
                    dataOut.writeUTF(token)
                    dataOut.writeUTF(streamExt)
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

    @SuppressLint("MissingPermission")
    private fun ensureBtDiscoveryReceiver(context: Context) {
        if (!WifiDirectTransferEngine.hasBluetoothPermissions(context)) return
        val appCtx = context.applicationContext
        if (!btReceiverRegistered) {
            runCatching {
                val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
                ContextCompat.registerReceiver(
                    appCtx,
                    btFoundReceiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED
                )
                btReceiverRegistered = true
                btReceiverContext = appCtx
            }
        }
        runCatching {
            val bm = appCtx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter
            if (adapter?.isEnabled == true) {
                adapter.bondedDevices?.forEach { dev ->
                    val addr = runCatching { dev.address }.getOrNull()
                    if (!addr.isNullOrBlank()) liveDiscoveredBtDevices[addr] = dev
                }
                val now = System.currentTimeMillis()
                if (!adapter.isDiscovering && now - lastClassicBtDiscoveryMs >= 18_000L) {
                    lastClassicBtDiscoveryMs = now
                    adapter.startDiscovery()
                }
            }
        }
        startBlePartyScanner(appCtx)
    }

    @SuppressLint("MissingPermission")
    private fun startBlePartyAdvertising(
        context: Context,
        isHost: Boolean,
        l2capPsm: Int,
        roomCode: String
    ) {
        if (!WifiDirectTransferEngine.hasBluetoothPermissions(context) ||
            !WifiDirectTransferEngine.isBluetoothRadioEnabled(context)
        ) return
        stopBlePartyAdvertising()
        runCatching {
            val bm = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val advertiser = bm?.adapter?.bluetoothLeAdvertiser ?: return
            val modeByte = (if (isHost) 'P' else 'G').code.toByte()
            val psmVal = l2capPsm.coerceIn(0, 65535)
            val roomVal = (roomCode.toIntOrNull() ?: 1001).coerceIn(0, 65535)
            val nameBytes = getLocalBluetoothName(context)
                .replace("|", "")
                .trim()
                .toByteArray(Charsets.UTF_8)
                .let { if (it.size > 15) it.copyOf(15) else it }

            val payload = ByteArray(5 + nameBytes.size)
            payload[0] = modeByte
            payload[1] = (psmVal and 0xFF).toByte()
            payload[2] = ((psmVal ushr 8) and 0xFF).toByte()
            payload[3] = (roomVal and 0xFF).toByte()
            payload[4] = ((roomVal ushr 8) and 0xFF).toByte()
            System.arraycopy(nameBytes, 0, payload, 5, nameBytes.size)

            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(true)
                .build()

            val data = AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .setIncludeTxPowerLevel(false)
                .addServiceData(ParcelUuid(BLE_PARTY_SERVICE_UUID), payload)
                .build()

            val callback = object : AdvertiseCallback() {}
            activeBleAdvertiser = advertiser
            activeBleAdvertiseCallback = callback
            advertiser.startAdvertising(settings, data, callback)
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopBlePartyAdvertising() {
        runCatching {
            val adv = activeBleAdvertiser
            val cb = activeBleAdvertiseCallback
            if (adv != null && cb != null) {
                adv.stopAdvertising(cb)
            }
        }
        activeBleAdvertiser = null
        activeBleAdvertiseCallback = null
    }

    @SuppressLint("MissingPermission")
    private fun startBlePartyScanner(context: Context) {
        if (!WifiDirectTransferEngine.hasBluetoothPermissions(context) ||
            !WifiDirectTransferEngine.isBluetoothRadioEnabled(context)
        ) return
        if (activeBleScanner != null && activeBleScanCallback != null) return
        runCatching {
            val bm = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val scanner = bm?.adapter?.bluetoothLeScanner ?: return
            val parcelUuid = ParcelUuid(BLE_PARTY_SERVICE_UUID)
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult?) {
                    val dev = result?.device ?: return
                    val addr = runCatching { dev.address }.getOrNull().orEmpty()
                    if (addr.isBlank()) return
                    liveDiscoveredBtDevices[addr] = dev
                    val bytes = result.scanRecord?.getServiceData(parcelUuid) ?: return
                    if (bytes.size < 5) return
                    val mode = bytes[0].toInt().toChar()
                    if (mode != 'P' && mode != 'G') return
                    val psm = (bytes[1].toInt() and 0xFF) or ((bytes[2].toInt() and 0xFF) shl 8)
                    val room = ((bytes[3].toInt() and 0xFF) or ((bytes[4].toInt() and 0xFF) shl 8)).toString()
                    val name = if (bytes.size > 5) {
                        String(bytes, 5, bytes.size - 5, Charsets.UTF_8).trim()
                    } else {
                        ""
                    }.ifBlank {
                        runCatching { dev.name }.getOrNull().orEmpty().ifBlank { "Hybrid Phone" }
                    }
                    liveBlePartyPeers[addr] = BlePartyBeaconInfo(
                        device = dev,
                        deviceName = name,
                        l2capPsm = psm,
                        roomCode = room,
                        isHost = (mode == 'P'),
                        lastSeenMs = System.currentTimeMillis()
                    )
                }
            }
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            activeBleScanner = scanner
            activeBleScanCallback = callback
            scanner.startScan(emptyList(), settings, callback)
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopBlePartyScanner() {
        runCatching {
            val sc = activeBleScanner
            val cb = activeBleScanCallback
            if (sc != null && cb != null) {
                sc.stopScan(cb)
            }
        }
        activeBleScanner = null
        activeBleScanCallback = null
    }

    @SuppressLint("MissingPermission")
    private fun stopBtDiscoveryScan(context: Context? = appContext) {
        stopBlePartyScanner()
        val ctx = context?.applicationContext ?: btReceiverContext
        runCatching {
            if (ctx != null && WifiDirectTransferEngine.hasBluetoothPermissions(ctx)) {
                val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                if (bm?.adapter?.isDiscovering == true) {
                    bm.adapter?.cancelDiscovery()
                }
            }
        }
        if (btReceiverRegistered && btReceiverContext != null) {
            runCatching { btReceiverContext?.unregisterReceiver(btFoundReceiver) }
            btReceiverRegistered = false
            btReceiverContext = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun isLikelyPhoneOrAudioBtDevice(device: BluetoothDevice): Boolean {
        val addr = runCatching { device.address }.getOrNull().orEmpty()
        if (addr.isNotBlank() && liveBlePartyPeers.containsKey(addr)) return true
        val lowerName = runCatching { device.name }.getOrNull().orEmpty().trim().lowercase()
        val peripheralKeywords = listOf(
            "watch", "band", "buds", "airpods", "earbud", "earphone", "headphone", "headset",
            "tws", "speaker", "soundbar", "homepod", "tv", "bravia", "firetv", "carplay",
            "car ", "car_", "mouse", "keyboard", "laptop", "macbook", "desktop", "printer"
        )
        if (lowerName.isNotBlank() && peripheralKeywords.any { lowerName.contains(it) }) {
            return false
        }
        val major = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull() ?: return true
        return major == BluetoothClass.Device.Major.PHONE ||
            major == BluetoothClass.Device.Major.UNCATEGORIZED ||
            major == BluetoothClass.Device.Major.MISC
    }

    @SuppressLint("MissingPermission")
    private fun collectCandidateBluetoothDevices(context: Context, preferredHostName: String = ""): List<BluetoothDevice> {
        val byAddr = LinkedHashMap<String, BluetoothDevice>()
        getPairedBluetoothDevices(context).forEach { dev ->
            val addr = runCatching { dev.address }.getOrNull().orEmpty()
            if (addr.isNotBlank()) byAddr[addr] = dev
        }
        liveDiscoveredBtDevices.values.forEach { dev ->
            val addr = runCatching { dev.address }.getOrNull().orEmpty()
            if (addr.isNotBlank()) byAddr[addr] = dev
        }
        val cleanTarget = preferredHostName.trim().lowercase()
        val targetTokens = cleanTarget.split(" ", "_", "-").filter { it.length >= 3 }
        return byAddr.values
            .filter { isLikelyPhoneOrAudioBtDevice(it) }
            .sortedWith(
                compareByDescending<BluetoothDevice> { dev ->
                    val name = runCatching { dev.name }.getOrNull().orEmpty().trim().lowercase()
                    when {
                        cleanTarget.isNotBlank() && name == cleanTarget -> 100
                        cleanTarget.isNotBlank() && (name.contains(cleanTarget) || cleanTarget.contains(name.takeIf { it.length >= 3 } ?: "___")) -> 85
                        targetTokens.isNotEmpty() && targetTokens.any { tok -> name.contains(tok) } -> 70
                        runCatching { dev.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false) -> 50
                        name.isNotBlank() -> 30
                        else -> 10
                    }
                }
            )
    }

    // =========================================================================
    // DISCOVERY RADAR + MULTI-TRANSPORT JOIN (WI-FI / HOTSPOT / QR / BLUETOOTH)
    // =========================================================================

    @SuppressLint("MissingPermission")
    fun startDiscoveringParties(context: Context) {
        appContext = context.applicationContext
        discoveryJob?.cancel()
        _isScanningParties.value = true

        discoveryJob = engineScope.launch {
            val foundMap = LinkedHashMap<String, DiscoveredSyncParty>()

            fun publishDiscoveredWithBluetooth() {
                val merged = LinkedHashMap<String, DiscoveredSyncParty>()
                synchronized(foundMap) {
                    merged.putAll(foundMap)
                }
                if (WifiDirectTransferEngine.hasBluetoothPermissions(context) &&
                    WifiDirectTransferEngine.isBluetoothRadioEnabled(context)
                ) {
                    val connectedAddrs = _connectedGuests.value.map { it.address }.toSet()
                    // 1. Prioritize live BLE Hybrid Player party beacons (instant zero-pairing discovery!)
                    val nowMs = System.currentTimeMillis()
                    liveBlePartyPeers.values
                        .filter { nowMs - it.lastSeenMs < 18_000L }
                        .forEach { bleInfo ->
                            val addr = runCatching { bleInfo.device.address }.getOrNull().orEmpty()
                            if (addr.isNotBlank() && addr !in connectedAddrs) {
                                val alreadyInLan = merged.values.any {
                                    it.hostName.equals(bleInfo.deviceName, ignoreCase = true)
                                }
                                if (!alreadyInLan) {
                                    val key = "bt:$addr"
                                    merged[key] = DiscoveredSyncParty(
                                        hostName = bleInfo.deviceName,
                                        hostIp = key,
                                        ctrlPort = 0,
                                        streamPort = 0,
                                        roomCode = bleInfo.roomCode.ifBlank { "BT" },
                                        currentTrackTitle = if (bleInfo.isHost) "Live Host • 1-Tap Sync" else "Ready to Join Party",
                                        connectedCount = if (bleInfo.isHost) 1 else 0,
                                        maxGuests = MAX_GUEST_DEVICES,
                                        lastSeenMs = bleInfo.lastSeenMs,
                                        bluetoothDevice = bleInfo.device,
                                        transport = "Bluetooth Radar",
                                        bleL2capPsm = bleInfo.l2capPsm
                                    )
                                }
                            }
                        }

                    // 2. Also include bonded / classic discovered Bluetooth phones
                    collectCandidateBluetoothDevices(context).forEach { btDev ->
                        val addr = runCatching { btDev.address }.getOrNull().orEmpty()
                        val name = runCatching { btDev.name }.getOrNull().orEmpty().trim()
                        if (addr.isNotBlank() && name.isNotBlank() && addr !in connectedAddrs) {
                            val alreadyInLan = merged.values.any {
                                it.hostName.equals(name, ignoreCase = true) || it.hostIp == "bt:$addr"
                            }
                            if (!alreadyInLan) {
                                val key = "bt:$addr"
                                val knownBlePsm = liveBlePartyPeers[addr]?.l2capPsm ?: 0
                                merged[key] = DiscoveredSyncParty(
                                    hostName = name,
                                    hostIp = key,
                                    ctrlPort = 0,
                                    streamPort = 0,
                                    roomCode = "BT",
                                    currentTrackTitle = "Bluetooth Direct Sync",
                                    connectedCount = 0,
                                    maxGuests = MAX_GUEST_DEVICES,
                                    lastSeenMs = System.currentTimeMillis(),
                                    bluetoothDevice = btDev,
                                    transport = "Bluetooth",
                                    bleL2capPsm = knownBlePsm
                                )
                            }
                        }
                    }
                }
                _discoveredParties.value = merged.values.toList()
            }

            ensureBtDiscoveryReceiver(context)
            publishDiscoveredWithBluetooth()

            // When on Join screen (IDLE), also listen for Host Radar Invites over TCP (49324) & Bluetooth (BT_PARTY_UUID)
            val guestInviteTcpJob = launch {
                if (_role.value == SyncPartyRole.IDLE) {
                    runGuestInviteTcpListener(context.applicationContext)
                }
            }
            val guestInviteBtJob = launch {
                if (_role.value == SyncPartyRole.IDLE) {
                    runGuestInviteBluetoothListener(context.applicationContext)
                }
            }

            // 0.5 Zero-Conf mDNS (_hybridsync._tcp.) + Wi-Fi Direct 5GHz Peer Discovery
            val nsdJob = launch {
                if (_role.value == SyncPartyRole.IDLE) {
                    WifiDirectTransferEngine.discoverNsdServices(
                        context = context.applicationContext,
                        serviceType = WifiDirectTransferEngine.NSD_SYNC_TYPE
                    ) { hostIp, port, resolvedName, attrs ->
                        val party = DiscoveredSyncParty(
                            hostName = resolvedName.ifBlank { "Hybrid Host" },
                            hostIp = hostIp,
                            ctrlPort = port.takeIf { it > 0 } ?: SYNC_CTRL_PORT,
                            streamPort = attrs["streamPort"]?.toIntOrNull() ?: SYNC_STREAM_PORT,
                            roomCode = attrs["room"].orEmpty().ifBlank { hostIp.substringAfterLast('.') },
                            currentTrackTitle = "Live mDNS • 1-Tap Join",
                            connectedCount = 1,
                            maxGuests = MAX_GUEST_DEVICES,
                            lastSeenMs = System.currentTimeMillis(),
                            transport = if (!attrs["hs"].isNullOrBlank()) "Hotspot 5G" else "Wi-Fi mDNS",
                            bleL2capPsm = attrs["psm"]?.toIntOrNull() ?: 0,
                            hotspotSsid = attrs["hs"].orEmpty(),
                            hotspotPass = attrs["hp"].orEmpty()
                        )
                        synchronized(foundMap) {
                            foundMap[party.hostIp] = party
                        }
                        publishDiscoveredWithBluetooth()
                    }
                }
            }
            val wifiP2pJob = launch {
                WifiDirectTransferEngine.startWifiP2pDiscovery(
                    context = context.applicationContext,
                    onPeerDiscovered = { p2pPeer ->
                        val p2pKey = "p2p://${p2pPeer.p2pDeviceAddress}"
                        val party = DiscoveredSyncParty(
                            hostName = p2pPeer.deviceName,
                            hostIp = p2pKey,
                            ctrlPort = SYNC_CTRL_PORT,
                            streamPort = SYNC_STREAM_PORT,
                            roomCode = "5G",
                            currentTrackTitle = if (_role.value == SyncPartyRole.HOST) "Tap to Invite via Wi-Fi Direct" else "Tap to Sync via Wi-Fi Direct",
                            connectedCount = 0,
                            maxGuests = MAX_GUEST_DEVICES,
                            lastSeenMs = System.currentTimeMillis(),
                            transport = p2pPeer.discoveryMethod,
                            p2pDeviceAddress = p2pPeer.p2pDeviceAddress
                        )
                        synchronized(foundMap) {
                            if (!foundMap.containsKey(p2pKey)) {
                                foundMap[p2pKey] = party
                            }
                        }
                        publishDiscoveredWithBluetooth()
                    },
                    onConnectedGroupIp = { goIp ->
                        if (_role.value == SyncPartyRole.HOST && goIp.isNotBlank()) {
                            _hostIpAddress.value = WifiDirectTransferEngine.getLocalWifiIpAddress(context).ifBlank { goIp }
                            registerHostNsdService(context)
                        }
                    }
                )
            }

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
                    val myLocalIps = WifiDirectTransferEngine.getAllOwnIpv4Addresses(context)
                    while (isActive && (_role.value == SyncPartyRole.IDLE || _role.value == SyncPartyRole.HOST)) {
                        val pkt = DatagramPacket(buf, buf.size)
                        try {
                            udpSocket.receive(pkt)
                            val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                            val pktIp = pkt.address?.hostAddress.orEmpty()
                            if (pktIp.isNotBlank() && pktIp in myLocalIps) continue
                            val resolvedHostIp = pktIp.takeIf { it.isNotBlank() && it !in myLocalIps }.orEmpty()
                            val party = parseUdpPartyBeacon(msg, resolvedHostIp, localNodeId)
                            if (party != null && party.hostIp !in myLocalIps) {
                                synchronized(foundMap) {
                                    foundMap[party.hostIp] = party
                                }
                                publishDiscoveredWithBluetooth()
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

            // 2. Continuous Active Fast Subnet TCP Probe + Live Bluetooth Radar Refresh
            while (isActive && (_role.value == SyncPartyRole.IDLE || _role.value == SyncPartyRole.HOST)) {
                _isScanningParties.value = true
                ensureBtDiscoveryReceiver(context)
                publishDiscoveredWithBluetooth()

                val myIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context)
                val myOwnIps = WifiDirectTransferEngine.getAllOwnIpv4Addresses(context)
                if (myIp.isNotBlank() && myIp != "127.0.0.1") {
                    val priorityIps = WifiDirectTransferEngine.getPriorityDiscoveryTargets(context, myIp)
                        .filter { it !in myOwnIps }
                    val probePort = if (_role.value == SyncPartyRole.HOST) SYNC_GUEST_INVITE_PORT else SYNC_CTRL_PORT

                    // Instant burst for top 8 gateway / hotspot host IPs
                    val topGateways = priorityIps.take(8)
                    coroutineScope {
                        topGateways.map { targetIp ->
                            async(Dispatchers.IO) {
                                probeHostTcp(targetIp, probePort)
                            }
                        }.awaitAll().filterNotNull().forEach { party ->
                            synchronized(foundMap) {
                                foundMap[party.hostIp] = party
                            }
                            publishDiscoveredWithBluetooth()
                        }
                    }

                    // Sweep remaining /24 subnet candidates in fast batches of 48 sockets
                    val batches = priorityIps.drop(8).chunked(48)
                    for (batch in batches) {
                        if (!isActive || (_role.value != SyncPartyRole.IDLE && _role.value != SyncPartyRole.HOST)) break
                        coroutineScope {
                            batch.map { targetIp ->
                                async(Dispatchers.IO) {
                                    probeHostTcp(targetIp, probePort)
                                }
                            }.awaitAll().filterNotNull().forEach { party ->
                                synchronized(foundMap) {
                                    foundMap[party.hostIp] = party
                                }
                                publishDiscoveredWithBluetooth()
                            }
                        }
                    }
                }
                delay(if (foundMap.isEmpty()) 1100L else 2000L)
            }
            _isScanningParties.value = false
            nsdJob.cancel()
            wifiP2pJob.cancel()
            udpJob.cancel()
            guestInviteTcpJob.cancel()
            guestInviteBtJob.cancel()
        }
    }

    fun stopDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = null
        appContext?.let { WifiDirectTransferEngine.stopWifiP2p(it, removeGroup = false) }
        if (_role.value != SyncPartyRole.HOST) {
            stopBlePartyAdvertising()
        }
        runCatching { guestInviteTcpServer?.close() }
        guestInviteTcpServer = null
        runCatching { guestInviteBtServer?.close() }
        guestInviteBtServer = null
        runCatching { guestInviteL2capServer?.close() }
        guestInviteL2capServer = null
        guestBleL2capPsm = 0
        stopBtDiscoveryScan()
        _isScanningParties.value = false
    }

    private suspend fun runGuestInviteTcpListener(context: Context) = withContext(Dispatchers.IO) {
        try {
            val server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(SYNC_GUEST_INVITE_PORT))
            }
            guestInviteTcpServer = server
            while (isActive && _role.value == SyncPartyRole.IDLE && !server.isClosed) {
                val sock = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                try {
                    sock.soTimeout = 3000
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                    val out = BufferedOutputStream(sock.getOutputStream())
                    val line = reader.readLine().orEmpty()
                    val parts = line.split("|")
                    when (parts.firstOrNull()) {
                        "PROBE" -> {
                            val myName = getLocalBluetoothName(context).replace("|", "")
                            val resp = "PROBE_OK|$APP_SIGNATURE|$myName|JOIN|$SYNC_STREAM_PORT|Ready to Join|0|$MAX_GUEST_DEVICES|$localNodeId\n"
                            out.write(resp.toByteArray(Charsets.UTF_8))
                            out.flush()
                            runCatching { sock.close() }
                        }
                        "HOST_INVITE" -> {
                            if (parts.getOrNull(1) == APP_SIGNATURE) {
                                val hostName = parts.getOrNull(2).orEmpty().ifBlank { "Hybrid Host" }
                                val hostIpFromWire = parts.getOrNull(3).orEmpty()
                                val hostIp = sock.inetAddress?.hostAddress?.takeIf { it.isNotBlank() && it != "127.0.0.1" }
                                    ?: hostIpFromWire
                                val ctrlPort = parts.getOrNull(4)?.toIntOrNull() ?: SYNC_CTRL_PORT
                                val streamPort = parts.getOrNull(5)?.toIntOrNull() ?: SYNC_STREAM_PORT
                                out.write("INVITE_OK|$APP_SIGNATURE\n".toByteArray(Charsets.UTF_8))
                                out.flush()
                                runCatching { sock.close() }
                                if (hostIp.isNotBlank()) {
                                    joinPartyOverLan(context, hostIp, ctrlPort, streamPort, hostName)
                                }
                                break
                            }
                        }
                    }
                } catch (_: Exception) {
                    runCatching { sock.close() }
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { guestInviteTcpServer?.close() }
            guestInviteTcpServer = null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun runGuestInviteBluetoothListener(context: Context) = withContext(Dispatchers.IO) {
        if (!WifiDirectTransferEngine.hasBluetoothPermissions(context) ||
            !WifiDirectTransferEngine.isBluetoothRadioEnabled(context)
        ) return@withContext

        suspend fun handleIncomingHostBtInviteSocket(btSocket: BluetoothSocket): Boolean {
            return try {
                val dataIn = DataInputStream(BufferedInputStream(btSocket.inputStream))
                val dataOut = DataOutputStream(BufferedOutputStream(btSocket.outputStream))
                val frameType = runCatching { dataIn.readByte().toInt() }.getOrDefault(-1)
                if (frameType == 1) {
                    val line = runCatching { dataIn.readUTF() }.getOrDefault("")
                    val parts = line.split("|")
                    if (parts.firstOrNull() == "HOST_INVITE" && parts.getOrNull(1) == APP_SIGNATURE) {
                        val hostName = parts.getOrNull(2).orEmpty().ifBlank {
                            runCatching { btSocket.remoteDevice?.name }.getOrNull().orEmpty().ifBlank { "Bluetooth Host" }
                        }
                        val room = parts.getOrNull(3).orEmpty().ifBlank { "BT" }
                        dataOut.writeByte(1)
                        dataOut.writeUTF("GUEST_READY|$APP_SIGNATURE|${getLocalBluetoothName(context).replace("|", "")}")
                        dataOut.flush()
                        runCatching { guestInviteBtServer?.close() }
                        guestInviteBtServer = null
                        runCatching { guestInviteL2capServer?.close() }
                        guestInviteL2capServer = null
                        attachConnectedBluetoothGuestSession(context, btSocket, dataIn, dataOut, hostName, room)
                        return true
                    }
                }
                runCatching { btSocket.close() }
                false
            } catch (_: Exception) {
                runCatching { btSocket.close() }
                false
            }
        }

        try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter ?: return@withContext
            val server = adapter.listenUsingInsecureRfcommWithServiceRecord(BT_SERVICE_NAME, BT_PARTY_UUID)
            guestInviteBtServer = server

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    val l2capSrv = adapter.listenUsingInsecureL2capChannel()
                    guestInviteL2capServer = l2capSrv
                    guestBleL2capPsm = l2capSrv.psm
                    engineScope.launch {
                        while (isActive && _role.value == SyncPartyRole.IDLE) {
                            val l2capSock = try {
                                l2capSrv.accept()
                            } catch (_: Exception) {
                                break
                            }
                            if (handleIncomingHostBtInviteSocket(l2capSock)) break
                        }
                    }
                }
            }
            startBlePartyAdvertising(
                context = context,
                isHost = false,
                l2capPsm = guestBleL2capPsm,
                roomCode = "1001"
            )

            while (isActive && _role.value == SyncPartyRole.IDLE) {
                val btSocket = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                if (handleIncomingHostBtInviteSocket(btSocket)) break
            }
        } catch (_: Exception) {
        } finally {
            if (_role.value != SyncPartyRole.HOST) {
                stopBlePartyAdvertising()
            }
            runCatching { guestInviteBtServer?.close() }
            guestInviteBtServer = null
            runCatching { guestInviteL2capServer?.close() }
            guestInviteL2capServer = null
            guestBleL2capPsm = 0
        }
    }

    private fun probeHostTcp(ip: String, port: Int): DiscoveredSyncParty? {
        var sock: Socket? = null
        return try {
            sock = Socket()
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(ip, port), 320)
            sock.soTimeout = 450
            val out = sock.getOutputStream()
            out.write("PROBE|$APP_SIGNATURE\n".toByteArray(Charsets.UTF_8))
            out.flush()
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            val resp = reader.readLine() ?: return null
            parseProbeOkLine(resp, ip, port, localNodeId)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { sock?.close() }
        }
    }

    /**
     * Bi-Directional 1-Tap Radar Connect:
     * - When called on Guest/Joiner (IDLE): connects to the tapped Host via Wi-Fi/Hotspot TCP or Bluetooth RFCOMM.
     * - When called on Host (HOST): invites/connects the tapped Guest phone into this Host's party via TCP or Bluetooth RFCOMM!
     */
    @SuppressLint("MissingPermission")
    fun connectFromRadarSmart(context: Context, party: DiscoveredSyncParty) {
        appContext = context.applicationContext
        if (_role.value == SyncPartyRole.HOST) {
            // Host tapped a discovered phone on the Host's bottom radar!
            engineScope.launch {
                val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val btAddr = party.hostIp.removePrefix("bt:").trim()
                val btDev = party.bluetoothDevice
                    ?: liveDiscoveredBtDevices[btAddr]
                    ?: if (party.hostIp.startsWith("bt:") && btAddr.contains(":")) {
                        runCatching { bm?.adapter?.getRemoteDevice(btAddr) }.getOrNull()
                    } else null
                if (btDev != null) {
                    _statusMessage.value = "Connecting to ${party.hostName} over Bluetooth..."
                    stopBtDiscoveryScan(context)
                    var btSocket: BluetoothSocket? = null
                    try {
                        val psm = party.bleL2capPsm.takeIf { it > 0 }
                            ?: liveBlePartyPeers[runCatching { btDev.address }.getOrNull().orEmpty()]?.l2capPsm
                            ?: 0
                        btSocket = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && psm > 0) {
                            runCatching {
                                val s = btDev.createInsecureL2capChannel(psm)
                                s.connect()
                                s
                            }.getOrNull()
                        } else null
                        if (btSocket == null) {
                            btSocket = btDev.createInsecureRfcommSocketToServiceRecord(BT_PARTY_UUID)
                            btSocket.connect()
                        }
                        val dataIn = DataInputStream(BufferedInputStream(btSocket.inputStream))
                        val dataOut = DataOutputStream(BufferedOutputStream(btSocket.outputStream))
                        fun sendBtText(line: String) {
                            dataOut.writeByte(1)
                            dataOut.writeUTF(line)
                            dataOut.flush()
                        }
                        sendBtText("HOST_INVITE|$APP_SIGNATURE|${getLocalBluetoothName(context).replace("|", "")}|${_roomCode.value}")
                        val ft = dataIn.readByte().toInt()
                        val reply = if (ft == 1) dataIn.readUTF() else ""
                        val rp = reply.split("|")
                        if (rp.firstOrNull() == "GUEST_READY" && rp.getOrNull(1) == APP_SIGNATURE) {
                            val guestName = rp.getOrNull(2)?.ifBlank { party.hostName } ?: party.hostName
                            val guestAddr = runCatching { btDev.address }.getOrNull() ?: "BT"
                            val guestId = "bt_${guestAddr}_${System.currentTimeMillis() % 10000}"
                            val guestModel = SyncGuestDevice(
                                id = guestId,
                                deviceName = guestName,
                                address = guestAddr,
                                transport = "Bluetooth",
                                pingMs = 26L
                            )
                            evictStaleHostSessions(address = guestAddr, nodeId = "", deviceName = guestName)
                            val session = HostClientSession(
                                guest = guestModel,
                                writer = { line -> sendBtText(line) },
                                btOutput = dataOut,
                                closeAction = { runCatching { btSocket.close() } }
                            )
                            activeHostClients.add(session)
                            refreshConnectedGuestsFlow()
                            hostCurrentTrack?.let { current ->
                                val activeToken = hostCurrentToken
                                btRelayJobs.remove(session.guest.id)?.cancel()
                                btRelayJobs[session.guest.id] = engineScope.launch(Dispatchers.IO) {
                                    relayAudioTrackToSingleBtClient(session, current, activeToken)
                                    buildSyncLine()?.let { line ->
                                        runCatching {
                                            synchronized(session.writeLock) {
                                                sendBtText(line)
                                            }
                                        }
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
                                            val reactParts = line.split("|")
                                            val sender = reactParts.getOrNull(1)?.ifBlank { session.guest.deviceName } ?: session.guest.deviceName
                                            val emoji = reactParts.getOrNull(2).orEmpty()
                                            if (emoji.isNotBlank()) {
                                                emitReactionLocally(sender, emoji)
                                                broadcastRawLineToAllGuests("REACT|$sender|$emoji", excludeSession = session)
                                            }
                                        }
                                        line == "BYE" -> break
                                    }
                                }
                            }
                            removeHostClient(session)
                        } else {
                            runCatching { btSocket.close() }
                        }
                    } catch (_: Exception) {
                        runCatching { btSocket?.close() }
                    }
                } else if (party.p2pDeviceAddress.isNotBlank() || party.hostIp.startsWith("p2p://")) {
                    val p2pMac = party.p2pDeviceAddress.ifBlank { party.hostIp.removePrefix("p2p://").trim() }
                    _statusMessage.value = "Connecting Wi-Fi Direct 5GHz to ${party.hostName}..."
                    val goIp = WifiDirectTransferEngine.connectWifiDirectPeer(context, p2pMac)
                    val ownIps = WifiDirectTransferEngine.getAllOwnIpv4Addresses(context)
                    val resolvedIp = if (!goIp.isNullOrBlank() && goIp !in ownIps) {
                        goIp
                    } else if (!goIp.isNullOrBlank()) {
                        WifiDirectTransferEngine.getPriorityDiscoveryTargets(context, goIp).firstOrNull { cand ->
                            cand !in ownIps && probeHostTcpFast(cand, SYNC_GUEST_INVITE_PORT, timeoutMs = 450) != null
                        } ?: ""
                    } else ""
                    if (resolvedIp.isNotBlank()) {
                        try {
                            Socket().use { sock ->
                                sock.connect(InetSocketAddress(resolvedIp, SYNC_GUEST_INVITE_PORT), 1800)
                                sock.soTimeout = 1500
                                val out = sock.getOutputStream()
                                val myIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context).ifBlank { _hostIpAddress.value }
                                val cmd = "HOST_INVITE|$APP_SIGNATURE|${getLocalBluetoothName(context).replace("|", "")}|$myIp|$SYNC_CTRL_PORT|$SYNC_STREAM_PORT|${_roomCode.value}\n"
                                out.write(cmd.toByteArray(Charsets.UTF_8))
                                out.flush()
                            }
                        } catch (e: Exception) {
                            _statusMessage.value = "Invite failed (${party.hostName}): ${e.message ?: "Unreachable"}"
                        }
                    } else {
                        _statusMessage.value = "Wi-Fi Direct peer did not respond yet. Tap again once accepted."
                    }
                } else if (!party.hostIp.startsWith("bt:")) {
                    _statusMessage.value = "Inviting ${party.hostName} (${party.hostIp})..."
                    try {
                        Socket().use { sock ->
                            sock.connect(InetSocketAddress(party.hostIp, SYNC_GUEST_INVITE_PORT), 1500)
                            sock.soTimeout = 1500
                            val out = sock.getOutputStream()
                            val myIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context).ifBlank { _hostIpAddress.value }
                            val cmd = "HOST_INVITE|$APP_SIGNATURE|${getLocalBluetoothName(context).replace("|", "")}|$myIp|$SYNC_CTRL_PORT|$SYNC_STREAM_PORT|${_roomCode.value}\n"
                            out.write(cmd.toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                    } catch (e: Exception) {
                        _statusMessage.value = "Invite failed (${party.hostName}): ${e.message ?: "Unreachable"}"
                    }
                }
            }
            return
        }

        // Guest/Joiner tapped a discovered Host on the bottom radar!
        val btDev = party.bluetoothDevice
        if (btDev != null) {
            joinPartyOverBluetooth(context, btDev, party.bleL2capPsm)
        } else {
            joinPartyFromQrSmart(
                context = context,
                parsed = ParsedSyncQrPayload(
                    hostIp = party.hostIp,
                    ctrlPort = party.ctrlPort.takeIf { it > 0 } ?: SYNC_CTRL_PORT,
                    streamPort = party.streamPort.takeIf { it > 0 } ?: SYNC_STREAM_PORT,
                    roomCode = party.roomCode,
                    hostName = party.hostName,
                    bleL2capPsm = party.bleL2capPsm,
                    hotspotSsid = party.hotspotSsid,
                    hotspotPass = party.hotspotPass,
                    p2pDeviceAddress = party.p2pDeviceAddress
                )
            )
        }
    }

    /**
     * Multi-Transport Smart QR & Radar Join:
     * 1. Auto-joins Host LocalOnlyHotspot (WifiNetworkSpecifier) or Wi-Fi Direct 5GHz (WifiP2pManager) if provided.
     * 2. Probes all candidate Wi-Fi / Hotspot / Wi-Fi Direct TCP IPs in parallel (1.1s timeout).
     * 3. If no Wi-Fi/Hotspot link exists between the phones, automatically connects over BLE L2CAP or Bluetooth RFCOMM!
     */
    @SuppressLint("MissingPermission")
    fun joinPartyFromQrSmart(
        context: Context,
        parsed: ParsedSyncQrPayload
    ) {
        val now = System.currentTimeMillis()
        if (_role.value == SyncPartyRole.GUEST && now - lastQrJoinAttemptMs < 6500L) {
            return
        }
        lastQrJoinAttemptMs = now
        stopParty()
        appContext = context.applicationContext
        _role.value = SyncPartyRole.GUEST
        _isConnecting.value = true
        WifiDirectTransferEngine.acquireHighSpeedWifiLock(appContext)
        _guestTransportMode.value = "Auto Sync"
        _guestConnectedHostName.value = parsed.hostName
        _guestSpeakerChannel.value = SyncSpeakerChannel.STEREO
        _isReconnecting.value = false
        synchronized(rttSamples) { rttSamples.clear() }
        synchronized(clockOffsetSamples) { clockOffsetSamples.clear() }
        calibratedClockOffsetMs = 0L
        hasClockCalibration = false
        _statusMessage.value = "Connecting to ${parsed.hostName}..."

        guestSessionJob = engineScope.launch {
            // STEP 0A: Auto-join Host's Private Local Hotspot via API 29+ WifiNetworkSpecifier if embedded
            var resolvedDirectIp = parsed.hostIp
            if (parsed.hotspotSsid.isNotBlank() && parsed.hostIp !in WifiDirectTransferEngine.getAllLocalLanIps(context)) {
                _statusMessage.value = "Joining Host Wi-Fi Hotspot (${parsed.hotspotSsid})..."
                val joinedNet = WifiDirectTransferEngine.connectToHotspotNetwork(
                    context = context,
                    ssid = parsed.hotspotSsid,
                    passphrase = parsed.hotspotPass,
                    timeoutMs = 8500L
                )
                if (joinedNet != null) {
                    val boundGw = WifiDirectTransferEngine.getBoundHotspotGatewayIp()
                    if (boundGw.count { it == '.' } == 3) {
                        resolvedDirectIp = boundGw
                    }
                }
            }

            // STEP 0B: Establish 5 GHz Wi-Fi Direct link if selected from Wi-Fi Direct Radar
            val p2pMac = parsed.p2pDeviceAddress.ifBlank {
                if (parsed.hostIp.startsWith("p2p://")) parsed.hostIp.removePrefix("p2p://").trim() else ""
            }
            if (p2pMac.isNotBlank()) {
                _statusMessage.value = "Connecting Wi-Fi Direct 5GHz to ${parsed.hostName}..."
                val goIp = WifiDirectTransferEngine.connectWifiDirectPeer(context, p2pMac, timeoutMs = 11_000L)
                if (!goIp.isNullOrBlank()) {
                    resolvedDirectIp = goIp
                }
            }

            // STEP 1: Fast Parallel Multi-IP TCP Probe (Wi-Fi / Hotspot / P2P Gateway)
            val myIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context)
            val myIps = WifiDirectTransferEngine.getAllLocalLanIps(context).toSet() + setOf("127.0.0.1", "0.0.0.0")
            val candidateTcpIps = LinkedHashSet<String>()
            val boundGw = WifiDirectTransferEngine.getBoundHotspotGatewayIp()
            if (boundGw.count { it == '.' } == 3 && boundGw !in myIps) {
                candidateTcpIps.add(boundGw)
            }
            if (resolvedDirectIp.count { it == '.' } == 3 &&
                (resolvedDirectIp !in myIps || parsed.hotspotSsid.isNotBlank() || p2pMac.isNotBlank())
            ) {
                candidateTcpIps.add(resolvedDirectIp)
            }
            _discoveredParties.value.forEach { d ->
                if (!d.hostIp.startsWith("bt:") && !d.hostIp.startsWith("p2p://") && d.hostIp.count { it == '.' } == 3 && d.hostIp !in myIps) {
                    candidateTcpIps.add(d.hostIp)
                }
            }
            if (myIp.isNotBlank()) {
                WifiDirectTransferEngine.getPriorityDiscoveryTargets(context, myIp).take(8).forEach { gw ->
                    if (gw !in myIps) candidateTcpIps.add(gw)
                }
            }
            listOf("192.168.43.1", "192.168.49.1", "192.168.137.1").forEach { std ->
                if (std !in myIps) candidateTcpIps.add(std)
            }

            var reachableTcpIp: String? = null
            if (myIp.isNotBlank() || resolvedDirectIp != "192.168.43.1" || parsed.hotspotSsid.isNotBlank() || p2pMac.isNotBlank()) {
                val matchedParty = coroutineScope {
                    candidateTcpIps.take(12).map { ip ->
                        async(Dispatchers.IO) {
                            probeHostTcpFast(ip, parsed.ctrlPort, timeoutMs = 1100)
                        }
                    }.awaitAll().filterNotNull().firstOrNull()
                }
                if (matchedParty != null) {
                    reachableTcpIp = matchedParty.hostIp
                }
            }

            if (reachableTcpIp != null) {
                _guestTransportMode.value = when {
                    p2pMac.isNotBlank() || reachableTcpIp.startsWith("192.168.49.") -> "Wi-Fi Direct 5G"
                    else -> "Hotspot / Wi-Fi"
                }
                runLanGuestLoop(
                    hostIp = reachableTcpIp,
                    ctrlPort = parsed.ctrlPort,
                    streamPort = parsed.streamPort,
                    expectedHostName = parsed.hostName
                )
                return@launch
            }

            // STEP 2: Automatic Seamless BLE L2CAP + Bluetooth RFCOMM Connection (Works with ZERO Wi-Fi / ZERO Hotspot / ZERO Pre-Pairing!)
            if (WifiDirectTransferEngine.hasBluetoothPermissions(context) &&
                WifiDirectTransferEngine.isBluetoothRadioEnabled(context)
            ) {
                _guestTransportMode.value = "Bluetooth"
                _statusMessage.value = "Connecting to ${parsed.hostName} via Bluetooth..."
                val connectedBt = tryConnectHostOverBluetoothSmart(
                    context = context,
                    preferredHostName = parsed.hostName,
                    preferredPsm = parsed.bleL2capPsm,
                    preferredRoomCode = parsed.roomCode
                )
                if (connectedBt) {
                    return@launch
                }
            }

            // STEP 3: Final direct TCP attempt on resolvedDirectIp (1.8s timeout) if Bluetooth didn't connect
            var finalTcpReached = false
            if (resolvedDirectIp.count { it == '.' } == 3 &&
                probeHostTcpFast(resolvedDirectIp, parsed.ctrlPort, timeoutMs = 1800) != null
            ) {
                finalTcpReached = true
                _guestTransportMode.value = "Hotspot / Wi-Fi"
                runLanGuestLoop(
                    hostIp = resolvedDirectIp,
                    ctrlPort = parsed.ctrlPort,
                    streamPort = parsed.streamPort,
                    expectedHostName = parsed.hostName
                )
            }

            if (!finalTcpReached && _role.value == SyncPartyRole.GUEST) {
                lastQrJoinAttemptMs = 0L
                val btHint = if (!WifiDirectTransferEngine.isBluetoothRadioEnabled(context)) {
                    "Turn ON Bluetooth or Hotspot on both phones and tap Rescan."
                } else {
                    "Make sure Host Party is open on ${parsed.hostName} with Bluetooth or Hotspot ON."
                }
                _isConnecting.value = false
                _statusMessage.value = btHint
                _role.value = SyncPartyRole.IDLE
                guestListener?.onDisconnectedFromHost(btHint)
            }
        }
    }

    private fun probeHostTcpFast(ip: String, port: Int, timeoutMs: Int = 1100): DiscoveredSyncParty? {
        var sock: Socket? = null
        return try {
            sock = Socket()
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(ip, port), timeoutMs)
            sock.soTimeout = timeoutMs
            val out = sock.getOutputStream()
            out.write("PROBE|$APP_SIGNATURE\n".toByteArray(Charsets.UTF_8))
            out.flush()
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            val resp = reader.readLine() ?: return null
            parseProbeOkLine(resp, ip, port, localNodeId)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { sock?.close() }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun tryConnectHostOverBluetoothSmart(
        context: Context,
        preferredHostName: String,
        preferredPsm: Int = 0,
        preferredRoomCode: String = ""
    ): Boolean = withContext(Dispatchers.IO) {
        val triedKeys = HashSet<String>()

        suspend fun handshakeOverBtSocket(btSocket: BluetoothSocket, fallbackName: String): Boolean {
            return try {
                val dataIn = DataInputStream(BufferedInputStream(btSocket.inputStream))
                val dataOut = DataOutputStream(BufferedOutputStream(btSocket.outputStream))
                dataOut.writeByte(1)
                dataOut.writeUTF("HELLO|$APP_SIGNATURE|${getLocalBluetoothName(context).replace("|", "")}|$localNodeId")
                dataOut.flush()
                val type0 = dataIn.readByte().toInt()
                if (type0 != 1) throw IllegalStateException("Unexpected BT frame")
                val welcome = dataIn.readUTF()
                val wp = welcome.split("|")
                if (wp.firstOrNull() != "WELCOME" || wp.getOrNull(1) != APP_SIGNATURE) {
                    throw IllegalStateException("Not a Hybrid Host")
                }
                val realHostName = wp.getOrNull(2)?.ifBlank { fallbackName } ?: fallbackName
                val room = wp.getOrNull(4).orEmpty().ifBlank { "BT" }
                runConnectedBluetoothGuestLoop(context, btSocket, dataIn, dataOut, realHostName, room)
                true
            } catch (_: Exception) {
                runCatching { btSocket.close() }
                false
            }
        }

        suspend fun trySingleBtDevice(device: BluetoothDevice, explicitPsm: Int = 0): Boolean {
            val addr = runCatching { device.address }.getOrNull().orEmpty()
            if (addr.isBlank()) return false
            val psmToTry = explicitPsm.takeIf { it > 0 }
                ?: liveBlePartyPeers[addr]?.l2capPsm?.takeIf { it > 0 }
                ?: preferredPsm
            val attemptKey = "$addr:$psmToTry"
            if (!triedKeys.add(attemptKey)) return false
            val devName = liveBlePartyPeers[addr]?.deviceName
                ?: runCatching { device.name }.getOrNull().orEmpty().ifBlank { preferredHostName }

            // 1. Try BLE L2CAP CoC first on Android 10+ (connects to un-paired BLE peers in ~250ms!)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && psmToTry > 0) {
                var l2capSock: BluetoothSocket? = null
                try {
                    stopBtDiscoveryScan(context)
                    l2capSock = device.createInsecureL2capChannel(psmToTry)
                    l2capSock.connect()
                    if (handshakeOverBtSocket(l2capSock, devName)) return true
                } catch (_: Exception) {
                    runCatching { l2capSock?.close() }
                }
            }

            // 2. Fallback to Classic Bluetooth RFCOMM
            var rfcommSock: BluetoothSocket? = null
            return try {
                stopBtDiscoveryScan(context)
                rfcommSock = device.createInsecureRfcommSocketToServiceRecord(BT_PARTY_UUID)
                rfcommSock.connect()
                handshakeOverBtSocket(rfcommSock, devName)
            } catch (_: Exception) {
                runCatching { rfcommSock?.close() }
                false
            }
        }

        // Start BLE + Classic scan immediately so nearby un-paired Host BLE beacons arrive within 200ms
        ensureBtDiscoveryReceiver(context)
        delay(260L)

        // 1. First try all live BLE Hybrid Player Host beacons sorted by roomCode / name match!
        val sortedBlePeers = liveBlePartyPeers.values.sortedByDescending { info ->
            when {
                preferredRoomCode.isNotBlank() && info.roomCode == preferredRoomCode -> 100
                preferredHostName.isNotBlank() && info.deviceName.equals(preferredHostName, ignoreCase = true) -> 90
                info.isHost -> 80
                else -> 50
            }
        }
        for (bleInfo in sortedBlePeers) {
            if (!isActive || _role.value != SyncPartyRole.GUEST) return@withContext false
            if (trySingleBtDevice(bleInfo.device, bleInfo.l2capPsm)) return@withContext true
        }

        // 2. Next try bonded + classic discovered Bluetooth candidates matching preferredHostName
        val initialCandidates = collectCandidateBluetoothDevices(context, preferredHostName)
        for (candidate in initialCandidates) {
            if (!isActive || _role.value != SyncPartyRole.GUEST) return@withContext false
            if (trySingleBtDevice(candidate, preferredPsm)) return@withContext true
        }

        // 3. Run a 4.5-second live BLE + Classic Bluetooth scan for newly discovered Host phones
        ensureBtDiscoveryReceiver(context)
        val deadline = System.currentTimeMillis() + 4500L
        while (isActive && _role.value == SyncPartyRole.GUEST && System.currentTimeMillis() < deadline) {
            delay(400L)
            for (bleInfo in liveBlePartyPeers.values) {
                if (trySingleBtDevice(bleInfo.device, bleInfo.l2capPsm)) return@withContext true
            }
            val freshCandidates = collectCandidateBluetoothDevices(context, preferredHostName)
            for (candidate in freshCandidates) {
                if (trySingleBtDevice(candidate, preferredPsm)) return@withContext true
            }
        }
        false
    }

    private fun attachConnectedBluetoothGuestSession(
        context: Context,
        btSocket: BluetoothSocket,
        dataIn: DataInputStream,
        dataOut: DataOutputStream,
        hostName: String,
        roomCode: String
    ) {
        stopDiscovery()
        appContext = context.applicationContext
        _role.value = SyncPartyRole.GUEST
        _isConnecting.value = false
        _guestTransportMode.value = "Bluetooth"
        _guestConnectedHostName.value = hostName
        _roomCode.value = roomCode
        _guestSpeakerChannel.value = SyncSpeakerChannel.STEREO
        _isReconnecting.value = false
        synchronized(rttSamples) { rttSamples.clear() }
        synchronized(clockOffsetSamples) { clockOffsetSamples.clear() }
        calibratedClockOffsetMs = 0L
        hasClockCalibration = false
        guestSessionJob?.cancel()
        guestSessionJob = engineScope.launch {
            runConnectedBluetoothGuestLoop(context, btSocket, dataIn, dataOut, hostName, roomCode)
        }
    }

    private suspend fun runConnectedBluetoothGuestLoop(
        context: Context,
        btSocket: BluetoothSocket,
        dataIn: DataInputStream,
        dataOut: DataOutputStream,
        realHostName: String,
        roomCode: String
    ) = coroutineScope {
        guestBtSocket = btSocket
        val btCachedTracks = HashMap<String, String>()
        val writeLock = Any()

        fun sendBtText(line: String) {
            synchronized(writeLock) {
                dataOut.writeByte(1)
                dataOut.writeUTF(line)
                dataOut.flush()
            }
        }

        activeGuestLineSender = { line -> sendBtText(line) }
        _isConnecting.value = false
        _guestTransportMode.value = "Bluetooth"
        _guestConnectedHostName.value = realHostName
        if (roomCode.isNotBlank()) _roomCode.value = roomCode
        _statusMessage.value = "Successfully Connected • Bluetooth Synced with $realHostName!"

        val btPingJob = launch {
            repeat(3) {
                if (!isActive || _role.value != SyncPartyRole.GUEST) return@launch
                runCatching { sendBtText("PING|${System.currentTimeMillis()}") }
                delay(220L)
            }
            while (isActive && _role.value == SyncPartyRole.GUEST) {
                delay(2000L)
                runCatching { sendBtText("PING|${System.currentTimeMillis()}") }
            }
        }

        try {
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
                        val token = dataIn.readUTF()
                        val ext = dataIn.readUTF().ifBlank { "mp3" }
                        val fileSize = dataIn.readLong()
                        _statusMessage.value = "Buffering Bluetooth Audio..."
                        runCatching {
                            context.cacheDir.listFiles { f ->
                                f.name.startsWith("hybrid_bt_sync_") && !btCachedTracks.containsValue(f.absolutePath)
                            }?.forEach { it.delete() }
                        }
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
        } catch (e: Exception) {
            if (_role.value == SyncPartyRole.GUEST) {
                val reason = e.message ?: "Bluetooth link closed"
                _statusMessage.value = "Bluetooth Sync ended: $reason"
                _role.value = SyncPartyRole.IDLE
                guestListener?.onDisconnectedFromHost(reason)
            }
        } finally {
            btPingJob.cancel()
            activeGuestLineSender = null
            runCatching { btSocket.close() }
            if (_role.value == SyncPartyRole.GUEST) {
                _role.value = SyncPartyRole.IDLE
            }
        }
    }

    fun joinPartyOverLan(
        context: Context,
        hostIp: String,
        ctrlPort: Int = SYNC_CTRL_PORT,
        streamPort: Int = SYNC_STREAM_PORT,
        expectedHostName: String = "Hybrid Host"
    ) {
        joinPartyFromQrSmart(
            context = context,
            parsed = ParsedSyncQrPayload(
                hostIp = hostIp,
                ctrlPort = ctrlPort,
                streamPort = streamPort,
                roomCode = "",
                hostName = expectedHostName
            )
        )
    }

    private suspend fun runLanGuestLoop(
        hostIp: String,
        ctrlPort: Int,
        streamPort: Int,
        expectedHostName: String
    ) = coroutineScope {
        var hasEverConnected = false
        var reconnectAttempt = 0
        val backoffDelaysMs = longArrayOf(1200L, 2400L, 3800L, 5000L)

        while (isActive && _role.value == SyncPartyRole.GUEST) {
            var socket: Socket? = null
            var kickedOrRejected = false
            try {
                socket = Socket()
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(hostIp, ctrlPort), 3500)
                socket.soTimeout = 12_000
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
                sendLine("HELLO|$APP_SIGNATURE|${getLocalBluetoothName().replace("|", "")}|$localNodeId")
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
                _isConnecting.value = false
                _isReconnecting.value = false
                val realHostName = wp.getOrNull(2)?.ifBlank { expectedHostName } ?: expectedHostName
                val resolvedStreamPort = wp.getOrNull(3)?.toIntOrNull() ?: streamPort
                val room = wp.getOrNull(4).orEmpty()
                _guestConnectedHostName.value = realHostName
                _roomCode.value = room
                _hostIpAddress.value = hostIp
                _statusMessage.value = "Successfully Connected • Synced with $realHostName!"

                val pingJob = launch {
                    repeat(5) {
                        if (!isActive || _role.value != SyncPartyRole.GUEST) return@launch
                        runCatching { sendLine("PING|${System.currentTimeMillis()}") }
                        delay(140L)
                    }
                    while (isActive && _role.value == SyncPartyRole.GUEST) {
                        delay(1400L)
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

    @SuppressLint("MissingPermission")
    fun joinPartyOverBluetooth(context: Context, device: BluetoothDevice, bleL2capPsm: Int = 0) {
        stopParty()
        appContext = context.applicationContext
        val addr = runCatching { device.address }.getOrNull().orEmpty()
        val deviceName = liveBlePartyPeers[addr]?.deviceName
            ?: runCatching { device.name }.getOrNull().orEmpty().ifBlank { "Bluetooth Host" }
        _role.value = SyncPartyRole.GUEST
        _isConnecting.value = true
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
            val ok = tryConnectHostOverBluetoothSmart(
                context = context,
                preferredHostName = deviceName,
                preferredPsm = bleL2capPsm
            )
            if (!ok && _role.value == SyncPartyRole.GUEST) {
                _isConnecting.value = false
                _statusMessage.value = "Make sure Host Party is open on $deviceName"
                _role.value = SyncPartyRole.IDLE
                guestListener?.onDisconnectedFromHost("Host not reachable over Bluetooth")
            }
        }
    }

    internal fun parseSyncLine(
        line: String,
        streamUrl: (token: String) -> String
    ): RemoteSyncTrackState? {
        val p = line.split("|")
        if (p.size < 10) return null
        val trackId = unescapeWireField(p[1])
        val title = unescapeWireField(p[2])
        val artist = unescapeWireField(p[3])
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
        stopBlePartyAdvertising()
        WifiDirectTransferEngine.unregisterNsdService(appContext, WifiDirectTransferEngine.NSD_SYNC_TYPE)
        WifiDirectTransferEngine.stopWifiP2p(appContext, removeGroup = true)
        WifiDirectTransferEngine.releaseHighSpeedWifiLock()
        _role.value = SyncPartyRole.IDLE
        _isBluetoothHostActive.value = false
        _isConnecting.value = false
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
        btRelayJobs.values.forEach { it.cancel() }
        btRelayJobs.clear()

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
        runCatching { btL2capServerSocket?.close() }
        btL2capServerSocket = null
        hostBleL2capPsm = 0
        _hostBleL2capPsm.value = 0

        runCatching { guestTcpSocket?.close() }
        guestTcpSocket = null
        runCatching { guestBtSocket?.close() }
        guestBtSocket = null

        _guestConnectedHostName.value = ""
        _guestTransportMode.value = ""
        stopLocalPartyHotspot()
        appContext?.let { WifiDirectTransferEngine.releaseBoundHotspotNetwork(it) }
        tokenToTrackMap.clear()
        extractedAudioCache.clear()
        failedExtractionTokens.clear()
        extractionLocks.clear()
        runCatching {
            appContext?.cacheDir?.listFiles { f ->
                f.name.startsWith("hybrid_bt_sync_") || f.name.startsWith("hybrid_sync_audio_")
            }?.forEach { it.delete() }
        }
        _statusMessage.value = "Ready to Host or Join a Sync Music Party (Up to 5 Phones)"
    }

    private fun buildBrowserPartyHtml(hostName: String, roomCode: String): String {
        val safeHost = hostName.replace("<", "&lt;").replace(">", "&gt;")
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8"/>
              <meta name="viewport" content="width=device-width,initial-scale=1"/>
              <title>Hybrid Player • Live Sync Party</title>
              <style>
                body{margin:0;min-height:100vh;background:linear-gradient(160deg,#06101c,#0b1c2e,#060b12);color:#fff;font-family:system-ui,-apple-system,sans-serif;display:flex;align-items:center;justify-content:center;padding:18px;}
                .card{width:100%;max-width:420px;background:rgba(16,32,52,.86);border:1px solid rgba(0,229,255,.35);border-radius:24px;padding:22px;box-shadow:0 20px 50px rgba(0,0,0,.55);text-align:center;}
                .pill{display:inline-block;padding:5px 12px;border-radius:999px;background:rgba(0,230,118,.16);border:1px solid #00e676;color:#00e676;font-size:11px;font-weight:800;letter-spacing:.7px;}
                h2{margin:14px 0 4px;font-size:20px;line-height:1.25;}
                .sub{margin:0 0 16px;color:#93c5fd;font-size:13px;}
                audio{width:100%;margin:10px 0 14px;border-radius:12px;}
                button{width:100%;padding:13px 16px;border:none;border-radius:14px;background:linear-gradient(90deg,#00e676,#00e5ff);color:#04131c;font-weight:900;font-size:14px;cursor:pointer;}
                .meta{margin-top:12px;font-size:11px;color:rgba(255,255,255,.65);}
              </style>
            </head>
            <body>
              <div class="card">
                <div class="pill">HYBRID PLAYER • ROOM $roomCode</div>
                <h2 id="title">Connecting to $safeHost...</h2>
                <p class="sub" id="artist">Tap Sync &amp; Play below</p>
                <audio id="player" controls playsinline></audio>
                <button onclick="snapSync(true)">⚡ Sync &amp; Play with Host</button>
                <div class="meta" id="meta">Host: $safeHost</div>
              </div>
              <script>
                let currentToken = "";
                const audio = document.getElementById('player');
                async function pollNow(forcePlay) {
                  try {
                    const t0 = Date.now();
                    const res = await fetch('/now', { cache: 'no-store' });
                    const d = await res.json();
                    const halfRtt = (Date.now() - t0) / 2000;
                    document.getElementById('title').textContent = d.title || 'Waiting for Track';
                    document.getElementById('artist').textContent = d.artist || 'Hybrid Sync Party';
                    const targetSec = Math.max(0, (d.posMs / 1000) + (d.playing ? halfRtt : 0));
                    if (d.token && d.token !== '0' && d.token !== currentToken) {
                      currentToken = d.token;
                      audio.src = '/track/' + encodeURIComponent(d.token);
                      audio.onloadedmetadata = () => {
                        audio.currentTime = targetSec;
                        if (d.playing && forcePlay) audio.play().catch(()=>{});
                      };
                    } else if (forcePlay || Math.abs(audio.currentTime - targetSec) > 0.35) {
                      if (isFinite(targetSec)) audio.currentTime = targetSec;
                    }
                    audio.playbackRate = d.speed || 1.0;
                    if (d.playing && forcePlay) audio.play().catch(()=>{});
                    if (!d.playing && !audio.paused) audio.pause();
                    document.getElementById('meta').textContent = (d.playing ? '▶ LIVE' : '⏸ PAUSED') + ' • Synced @ ' + targetSec.toFixed(1) + 's';
                  } catch (e) {}
                }
                function snapSync(playNow) { pollNow(playNow); }
                pollNow(false);
                setInterval(() => pollNow(false), 1800);
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    @SuppressLint("MissingPermission")
    fun startLocalPartyHotspot(context: Context, openSettingsOnFail: Boolean = true) {
        val appCtx = context.applicationContext
        appContext = appCtx
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            if (openSettingsOnFail) {
                _statusMessage.value = "Opening Phone Hotspot Settings..."
                openHotspotSettings(appCtx)
            }
            return
        }
        val canStartHotspot = WifiDirectTransferEngine.hasWifiPermissions(appCtx) &&
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || WifiDirectTransferEngine.hasLocationPermissions(appCtx))
        if (!canStartHotspot) {
            if (openSettingsOnFail) openHotspotSettings(appCtx)
            return
        }
        val wifiMgr = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wifiMgr == null) {
            if (openSettingsOnFail) openHotspotSettings(appCtx)
            return
        }
        if (localHotspotReservation != null && _isLocalHotspotActive.value) {
            return
        }
        runCatching {
            wifiMgr.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation?) {
                        localHotspotReservation = reservation
                        val ssid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            reservation?.softApConfiguration?.ssid.orEmpty()
                        } else {
                            @Suppress("DEPRECATION")
                            reservation?.wifiConfiguration?.SSID.orEmpty().trim('"')
                        }
                        val pass = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            reservation?.softApConfiguration?.passphrase.orEmpty()
                        } else {
                            @Suppress("DEPRECATION")
                            reservation?.wifiConfiguration?.preSharedKey.orEmpty().trim('"')
                        }
                        _localHotspotSsid.value = ssid
                        _localHotspotPassword.value = pass
                        _isLocalHotspotActive.value = true
                        engineScope.launch {
                            for (delayMs in listOf(250L, 450L, 900L)) {
                                delay(delayMs)
                                val ip = WifiDirectTransferEngine.getLocalWifiIpAddress(appCtx)
                                if (ip.isNotBlank() && ip != "127.0.0.1") {
                                    _hostIpAddress.value = ip
                                    break
                                }
                            }
                            registerHostNsdService(appCtx)
                        }
                        _statusMessage.value = if (ssid.isNotBlank()) {
                            "Party Hotspot ON • $ssid (Pass: $pass)"
                        } else {
                            "Private Party Hotspot Active!"
                        }
                    }

                    override fun onStopped() {
                        localHotspotReservation = null
                        _isLocalHotspotActive.value = false
                        _localHotspotSsid.value = ""
                        _localHotspotPassword.value = ""
                        registerHostNsdService(appCtx)
                    }

                    override fun onFailed(reason: Int) {
                        localHotspotReservation = null
                        _isLocalHotspotActive.value = false
                        if (openSettingsOnFail) {
                            openHotspotSettings(appCtx)
                        }
                    }
                },
                android.os.Handler(android.os.Looper.getMainLooper())
            )
        }.onFailure {
            if (openSettingsOnFail) openHotspotSettings(appCtx)
        }
    }

    fun stopLocalPartyHotspot() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { localHotspotReservation?.close() }
        }
        localHotspotReservation = null
        _isLocalHotspotActive.value = false
        _localHotspotSsid.value = ""
        _localHotspotPassword.value = ""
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
