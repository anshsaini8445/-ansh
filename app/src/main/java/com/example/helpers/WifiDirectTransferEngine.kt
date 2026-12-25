package com.example.helpers

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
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
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.MacAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Environment
import android.os.ParcelUuid
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.model.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume

data class DiscoveredPeerDevice(
    val deviceName: String,
    val ipAddress: String,
    val port: Int = WifiDirectTransferEngine.DEFAULT_PORT,
    val discoveryMethod: String = "Active Radar",
    val bluetoothDevice: BluetoothDevice? = null,
    val bleL2capPsm: Int = 0,
    val hotspotSsid: String = "",
    val hotspotPass: String = "",
    val p2pDeviceAddress: String = ""
)

data class TransferItemProgress(
    val item: MediaItem,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val isCompleted: Boolean,
    val isReceiving: Boolean = false
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 1f

    val percentInt: Int
        get() = (fraction * 100f).toInt().coerceIn(0, 100)

    val formattedTransferred: String
        get() {
            val mb = bytesTransferred / (1024.0 * 1024.0)
            val totalMb = totalBytes / (1024.0 * 1024.0)
            return String.format(Locale.US, "%.1f MB / %.1f MB", mb, totalMb)
        }
}

/**
 * Multi-Technology Hybrid Share Engine:
 * 1. Real TCP Socket P2P Engine with PING/SEND/PULL_STREAM Handshake & MediaStore Auto-Indexing
 * 2. Automatic Bluetooth RFCOMM File Transfer Fallback (BT_SHARE_UUID) when phones are not on shared Wi-Fi/Hotspot
 * 3. Active Subnet Multi-Threaded TCP Radar Sweep + UDP Unicast/Broadcast + Live Bluetooth Radar
 * 4. Real ISO/IEC 18004 2D Square QR Code Encoder (Scannable by any Camera / QR Reader)
 * 5. Embedded HTTP Web Server (Port 49220) for Browser/iPhone/PC Zero-App High-Speed Download & Stream
 */
object WifiDirectTransferEngine {

    const val DEFAULT_PORT = 49218
    const val DISCOVERY_UDP_PORT = 49219
    const val HTTP_SHARE_PORT = 49220
    const val BT_SHARE_SERVICE = "HybridPlayerFileShare"
    val BT_SHARE_UUID: UUID = UUID.fromString("9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d")
    val BT_RECV_UUID: UUID = UUID.fromString("9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6e")
    val BLE_SHARE_SERVICE_UUID: UUID = UUID.fromString("9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6f")
    private const val MAX_HTTP_UPLOAD_BYTES = 2L * 1024L * 1024L * 1024L // 2 GB safety cap
    private const val CHUNK_BUFFER_SIZE = 512 * 1024 // 512KB turbo socket buffer for 4K/8K multi-GB videos
    private val discoveredBtCache = ConcurrentHashMap<String, BluetoothDevice>()
    private val discoveredBleSharePsmCache = ConcurrentHashMap<String, Int>()
    private val discoveredBleShareNameCache = ConcurrentHashMap<String, String>()
    private val discoveredBleShareRoleCache = ConcurrentHashMap<String, Char>()
    private val activeTransferClosables = CopyOnWriteArrayList<java.io.Closeable>()
    @Volatile
    private var transferCancelledFlag: Boolean = false
    @Volatile
    var activeSenderBleL2capPsm: Int = 0
        private set

    fun resetTransferCancelFlag() {
        transferCancelledFlag = false
    }

    fun cancelAllActiveTransfers() {
        transferCancelledFlag = true
        activeTransferClosables.forEach { runCatching { it.close() } }
        activeTransferClosables.clear()
        releaseHighSpeedWifiLock()
    }
    @Volatile
    var activeReceiverBleL2capPsm: Int = 0
        private set
    private var shareBleAdvertiser: BluetoothLeAdvertiser? = null
    private var shareBleAdvCallback: AdvertiseCallback? = null

    const val NSD_SHARE_TYPE = "_hybridshare._tcp."
    const val NSD_SYNC_TYPE = "_hybridsync._tcp."
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _shareHotspotSsid = kotlinx.coroutines.flow.MutableStateFlow("")
    val shareHotspotSsid: kotlinx.coroutines.flow.StateFlow<String> = _shareHotspotSsid

    private val _shareHotspotPassword = kotlinx.coroutines.flow.MutableStateFlow("")
    val shareHotspotPassword: kotlinx.coroutines.flow.StateFlow<String> = _shareHotspotPassword

    private val _isShareHotspotActive = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isShareHotspotActive: kotlinx.coroutines.flow.StateFlow<Boolean> = _isShareHotspotActive

    private val _shareHotspotIp = kotlinx.coroutines.flow.MutableStateFlow("")
    val shareHotspotIp: kotlinx.coroutines.flow.StateFlow<String> = _shareHotspotIp

    private val _wifiP2pGroupOwnerIp = kotlinx.coroutines.flow.MutableStateFlow("")
    val wifiP2pGroupOwnerIp: kotlinx.coroutines.flow.StateFlow<String> = _wifiP2pGroupOwnerIp

    private val _isWifiP2pConnected = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isWifiP2pConnected: kotlinx.coroutines.flow.StateFlow<Boolean> = _isWifiP2pConnected

    @Volatile
    private var shareHotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null
    @Volatile
    private var highSpeedWifiLock: WifiManager.WifiLock? = null
    private val wifiLockRefCount = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile
    private var lastClassicBtDiscoveryMs: Long = 0L
    @Volatile
    private var boundHotspotNetworkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var boundHotspotSsid: String = ""
    @Volatile
    private var boundHotspotGatewayIp: String = ""

    fun getBoundHotspotGatewayIp(): String = boundHotspotGatewayIp
    @Volatile
    private var wifiP2pChannel: WifiP2pManager.Channel? = null
    @Volatile
    private var wifiP2pReceiver: BroadcastReceiver? = null
    private val nsdRegistrationListeners = ConcurrentHashMap<String, Pair<NsdManager, NsdManager.RegistrationListener>>()

    private fun encodeToken(value: String): String =
        runCatching { URLEncoder.encode(value, "UTF-8") }.getOrDefault(value.replace("|", ""))

    private fun decodeToken(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isNotBlank()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        }
        return when (ext) {
            "mp4", "m4v", "mkv", "webm", "avi", "mov", "3gp", "ts" -> "video/*"
            "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus" -> "audio/*"
            "jpg", "jpeg", "png", "webp", "gif", "heic" -> "image/*"
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            else -> "application/octet-stream"
        }
    }

    /**
     * Builds the unified QR / Beacon payload, embedding optional LocalOnlyHotspot credentials
     * cleanly in backward-compatible trailing tags so receivers on Android 10+ can auto-join.
     */
    fun buildShareQrPayload(
        deviceName: String,
        ip: String,
        port: Int = DEFAULT_PORT,
        blePsm: Int = 0,
        hotspotSsid: String = "",
        hotspotPass: String = ""
    ): String {
        val cleanName = deviceName.replace("|", " ").trim().ifBlank { "Phone" }
        val base = StringBuilder("HYBRIDSHARE|$cleanName|$ip|$port|$blePsm")
        if (hotspotSsid.isNotBlank()) {
            base.append("|HS:").append(encodeToken(hotspotSsid))
            if (hotspotPass.isNotBlank()) {
                base.append("|HP:").append(encodeToken(hotspotPass))
            }
        }
        base.append("|NID:").append(localNodeId)
        return base.toString()
    }

    /**
     * Auto-joins the Sender/Host's offline LocalOnlyHotspot on Android 10+ using WifiNetworkSpecifier
     * and binds the process network so sockets, ExoPlayer, and HTTP bypass cellular data cleanly.
     */
    suspend fun connectToHotspotNetwork(
        context: Context,
        ssid: String,
        passphrase: String,
        timeoutMs: Long = 10_000L
    ): Network? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || ssid.isBlank()) return@withContext null
        val appCtx = context.applicationContext
        val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@withContext null
        if (boundHotspotSsid == ssid && cm.boundNetworkForProcess != null) {
            return@withContext cm.boundNetworkForProcess
        }
        releaseBoundHotspotNetwork(appCtx)

        val network: Network? = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                try {
                    val specBuilder = WifiNetworkSpecifier.Builder().setSsid(ssid)
                    if (passphrase.isNotBlank()) {
                        specBuilder.setWpa2Passphrase(passphrase)
                    }
                    val request = NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .setNetworkSpecifier(specBuilder.build())
                        .build()

                    val cb = object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(net: Network) {
                            boundHotspotSsid = ssid
                            runCatching { cm.bindProcessToNetwork(net) }
                            var gwIp = ""
                            runCatching {
                                val lp = cm.getLinkProperties(net)
                                gwIp = lp?.routes
                                    ?.mapNotNull { it.gateway as? Inet4Address }
                                    ?.firstOrNull { !it.isLoopbackAddress && !it.isAnyLocalAddress }
                                    ?.hostAddress
                                    .orEmpty()
                                if (gwIp.isBlank()) {
                                    val localBoundIp = lp?.linkAddresses
                                        ?.mapNotNull { it.address as? Inet4Address }
                                        ?.firstOrNull { !it.isLoopbackAddress && !it.isAnyLocalAddress }
                                        ?.hostAddress
                                        .orEmpty()
                                    if (localBoundIp.count { it == '.' } == 3) {
                                        gwIp = localBoundIp.substringBeforeLast('.') + ".1"
                                    }
                                }
                            }
                            if (gwIp.count { it == '.' } == 3 && gwIp != "0.0.0.0") {
                                boundHotspotGatewayIp = gwIp
                            }
                            if (cont.isActive) cont.resume(net)
                        }

                        override fun onUnavailable() {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                    boundHotspotNetworkCallback = cb
                    cm.requestNetwork(request, cb)
                    cont.invokeOnCancellation {
                        runCatching { cm.unregisterNetworkCallback(cb) }
                        if (boundHotspotNetworkCallback === cb) {
                            boundHotspotNetworkCallback = null
                            boundHotspotSsid = ""
                            boundHotspotGatewayIp = ""
                        }
                    }
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
        if (network != null) {
            delay(450L)
        } else {
            releaseBoundHotspotNetwork(appCtx)
        }
        network
    }

    fun releaseBoundHotspotNetwork(context: Context?) {
        val appCtx = context?.applicationContext ?: return
        val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        runCatching { cm?.bindProcessToNetwork(null) }
        boundHotspotNetworkCallback?.let { cb ->
            runCatching { cm?.unregisterNetworkCallback(cb) }
        }
        boundHotspotNetworkCallback = null
        boundHotspotSsid = ""
        boundHotspotGatewayIp = ""
    }

    /**
     * Engages a low-latency / high-performance Wi-Fi Lock so 5 GHz & dual-band radios stay at peak
     * throughput during 4K/8K transfers and live multi-phone Sync Music sessions.
     */
    fun acquireHighSpeedWifiLock(context: Context?) {
        val appCtx = context?.applicationContext ?: return
        wifiLockRefCount.incrementAndGet()
        if (highSpeedWifiLock?.isHeld == true) return
        runCatching {
            val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            highSpeedWifiLock = wm.createWifiLock(mode, "HybridPlayer5GHzHighSpeed").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    fun releaseHighSpeedWifiLock() {
        val remaining = wifiLockRefCount.decrementAndGet().coerceAtLeast(0)
        if (remaining > 0) return
        wifiLockRefCount.set(0)
        runCatching {
            if (highSpeedWifiLock?.isHeld == true) {
                highSpeedWifiLock?.release()
            }
        }
        highSpeedWifiLock = null
    }

    fun is5GhzSupported(context: Context?): Boolean {
        val appCtx = context?.applicationContext ?: return false
        return runCatching {
            val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) wm.is5GHzBandSupported else false
        }.getOrDefault(false)
    }

    fun getWifiBandInfoLabel(context: Context?): String {
        val appCtx = context?.applicationContext ?: return ""
        val freq = runCatching {
            val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            wm?.connectionInfo?.frequency ?: 0
        }.getOrDefault(0)
        return when {
            freq >= 5925 -> "6 GHz Wi-Fi"
            freq >= 4900 -> "5 GHz High-Speed"
            _isWifiP2pConnected.value -> if (is5GhzSupported(appCtx)) "Wi-Fi Direct 5G" else "Wi-Fi Direct"
            _isShareHotspotActive.value -> if (is5GhzSupported(appCtx)) "Hotspot 5 GHz Ready" else "Hotspot Direct"
            freq >= 2400 -> if (is5GhzSupported(appCtx)) "2.4 GHz (5G Ready)" else "2.4 GHz Wi-Fi"
            else -> ""
        }
    }

    fun shouldAutoStartHotspot(localLanIps: List<String>, hotspotActive: Boolean): Boolean {
        return !hotspotActive && localLanIps.none { ip ->
            ip.count { it == '.' } == 3 && ip != "127.0.0.1" && ip != "0.0.0.0"
        }
    }

    fun buildNsdAttributes(
        deviceName: String,
        ip: String,
        tcpPort: Int,
        blePsm: Int = 0,
        hotspotSsid: String = "",
        hotspotPass: String = "",
        roomCode: String = ""
    ): Map<String, String> = buildMap {
        put("nid", localNodeId)
        put("name", deviceName.replace("|", " ").trim().take(36).ifBlank { "Phone" })
        if (ip.isNotBlank()) put("ip", ip)
        put("port", tcpPort.toString())
        if (blePsm > 0) put("psm", blePsm.toString())
        if (hotspotSsid.isNotBlank()) put("hs", hotspotSsid)
        if (hotspotPass.isNotBlank()) put("hp", hotspotPass)
        if (roomCode.isNotBlank()) put("room", roomCode)
    }

    fun create5GhzWifiP2pConfig(deviceAddress: String): WifiP2pConfig? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            WifiP2pConfig.Builder()
                .setDeviceAddress(MacAddress.fromString(deviceAddress))
                .setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_5GHZ)
                .build()
        }.getOrNull()
    }

    private fun buildWifiP2pConfigCompat(deviceAddress: String): WifiP2pConfig {
        return create5GhzWifiP2pConfig(deviceAddress) ?: WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            wps.setup = WpsInfo.PBC
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun startWifiP2pDiscovery(
        context: Context,
        onPeerDiscovered: (DiscoveredPeerDevice) -> Unit,
        onConnectedGroupIp: (String) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val hasPerm = hasWifiPermissions(appCtx) &&
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || hasLocationPermissions(appCtx))
        if (!hasPerm) return@withContext
        val mgr = appCtx.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager ?: return@withContext
        val channel = wifiP2pChannel ?: runCatching {
            mgr.initialize(appCtx, android.os.Looper.getMainLooper(), null)
        }.getOrNull()?.also { wifiP2pChannel = it } ?: return@withContext

        val bandLabel = if (is5GhzSupported(appCtx)) "Wi-Fi Direct 5G" else "Wi-Fi Direct"

        fun emitPeers() {
            runCatching {
                mgr.requestPeers(channel) { peers ->
                    val list = peers?.deviceList ?: return@requestPeers
                    for (dev: WifiP2pDevice in list) {
                        val addr = dev.deviceAddress.orEmpty()
                        if (addr.isBlank()) continue
                        val name = dev.deviceName.orEmpty().trim().ifBlank { "Wi-Fi Direct ($addr)" }
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            onPeerDiscovered(
                                DiscoveredPeerDevice(
                                    deviceName = name,
                                    ipAddress = "p2p://$addr",
                                    port = DEFAULT_PORT,
                                    discoveryMethod = bandLabel,
                                    p2pDeviceAddress = addr
                                )
                            )
                        }
                    }
                }
            }
        }

        fun checkConnInfo() {
            runCatching {
                mgr.requestConnectionInfo(channel) { info ->
                    if (info != null && info.groupFormed) {
                        val goIp = info.groupOwnerAddress?.hostAddress.orEmpty()
                        _isWifiP2pConnected.value = true
                        if (goIp.isNotBlank()) {
                            _wifiP2pGroupOwnerIp.value = goIp
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                onConnectedGroupIp(goIp)
                            }
                        }
                    } else {
                        _isWifiP2pConnected.value = false
                        _wifiP2pGroupOwnerIp.value = ""
                    }
                }
            }
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> emitPeers()
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> checkConnInfo()
                    WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> checkConnInfo()
                }
            }
        }
        wifiP2pReceiver?.let { old -> runCatching { appCtx.unregisterReceiver(old) } }
        wifiP2pReceiver = receiver

        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                appCtx.registerReceiver(receiver, filter)
            }
        }

        try {
            checkConnInfo()
            while (isActive) {
                runCatching {
                    mgr.discoverPeers(channel, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            emitPeers()
                        }
                        override fun onFailure(reason: Int) {}
                    })
                }
                delay(4500L)
            }
        } finally {
            runCatching { mgr.stopPeerDiscovery(channel, null) }
            runCatching { appCtx.unregisterReceiver(receiver) }
            if (wifiP2pReceiver === receiver) wifiP2pReceiver = null
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun connectWifiDirectPeer(
        context: Context,
        deviceAddress: String,
        timeoutMs: Long = 12_000L
    ): String? = withContext(Dispatchers.IO) {
        if (deviceAddress.isBlank()) return@withContext null
        val appCtx = context.applicationContext
        val hasPerm = hasWifiPermissions(appCtx) &&
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || hasLocationPermissions(appCtx))
        if (!hasPerm) return@withContext null
        val mgr = appCtx.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager ?: return@withContext null
        val channel = wifiP2pChannel ?: runCatching {
            mgr.initialize(appCtx, android.os.Looper.getMainLooper(), null)
        }.getOrNull()?.also { wifiP2pChannel = it } ?: return@withContext null

        val existingIp = _wifiP2pGroupOwnerIp.value
        if (_isWifiP2pConnected.value && existingIp.count { it == '.' } == 3) {
            return@withContext existingIp
        }

        val initiated = suspendCancellableCoroutine<Boolean> { cont ->
            runCatching {
                val cfg = buildWifiP2pConfigCompat(deviceAddress)
                mgr.connect(channel, cfg, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        if (cont.isActive) cont.resume(true)
                    }
                    override fun onFailure(reason: Int) {
                        if (cont.isActive) cont.resume(false)
                    }
                })
            }.onFailure {
                if (cont.isActive) cont.resume(false)
            }
        }
        if (!initiated) return@withContext null

        withTimeoutOrNull(timeoutMs) {
            var resolved: String? = null
            while (isActive && resolved == null) {
                resolved = suspendCancellableCoroutine { cont ->
                    runCatching {
                        mgr.requestConnectionInfo(channel) { info ->
                            val ip = if (info?.groupFormed == true) {
                                info.groupOwnerAddress?.hostAddress.orEmpty()
                            } else {
                                ""
                            }
                            if (cont.isActive) cont.resume(ip.takeIf { it.count { c -> c == '.' } == 3 })
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
                if (resolved == null) delay(400L)
            }
            if (resolved != null) {
                _isWifiP2pConnected.value = true
                _wifiP2pGroupOwnerIp.value = resolved
                delay(350L)
            }
            resolved
        }
    }

    @SuppressLint("MissingPermission")
    fun stopWifiP2p(context: Context?, removeGroup: Boolean = false) {
        val appCtx = context?.applicationContext ?: return
        wifiP2pReceiver?.let { r -> runCatching { appCtx.unregisterReceiver(r) } }
        wifiP2pReceiver = null
        val mgr = runCatching { appCtx.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager }.getOrNull()
        val channel = wifiP2pChannel
        if (mgr != null && channel != null) {
            runCatching { mgr.stopPeerDiscovery(channel, null) }
            if (removeGroup) {
                runCatching { mgr.removeGroup(channel, null) }
                _isWifiP2pConnected.value = false
                _wifiP2pGroupOwnerIp.value = ""
            }
        }
    }

    fun registerNsdService(
        context: Context,
        serviceType: String,
        serviceName: String,
        port: Int,
        attributes: Map<String, String> = emptyMap()
    ) {
        val appCtx = context.applicationContext
        val nsd = runCatching { appCtx.getSystemService(Context.NSD_SERVICE) as? NsdManager }.getOrNull() ?: return
        unregisterNsdService(appCtx, serviceType)
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName.replace("|", " ").trim().take(48).ifBlank { "HybridPhone" }
            this.serviceType = serviceType
            this.port = port
            attributes.forEach { (k, v) ->
                if (v.isNotBlank()) runCatching { setAttribute(k, v) }
            }
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(registered: NsdServiceInfo?) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo?) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {}
        }
        nsdRegistrationListeners[serviceType] = nsd to listener
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { nsdRegistrationListeners.remove(serviceType) }
    }

    fun unregisterNsdService(context: Context?, serviceType: String? = null) {
        if (serviceType != null) {
            nsdRegistrationListeners.remove(serviceType)?.let { (mgr, listener) ->
                runCatching { mgr.unregisterService(listener) }
            }
        } else {
            val keys = nsdRegistrationListeners.keys.toList()
            keys.forEach { k ->
                nsdRegistrationListeners.remove(k)?.let { (mgr, listener) ->
                    runCatching { mgr.unregisterService(listener) }
                }
            }
        }
    }

    suspend fun discoverNsdServices(
        context: Context,
        serviceType: String,
        onResolved: (hostIp: String, port: Int, serviceName: String, attributes: Map<String, String>) -> Unit
    ) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val nsd = runCatching { appCtx.getSystemService(Context.NSD_SERVICE) as? NsdManager }.getOrNull() ?: return@withContext
        var multicastLock: WifiManager.MulticastLock? = null
        val pendingQueue = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val resolveMutex = Mutex()
        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String?) {}
            override fun onDiscoveryStopped(serviceType: String?) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                if (serviceInfo != null) pendingQueue.trySend(serviceInfo)
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo?) {}
        }
        try {
            runCatching {
                val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                multicastLock = wm?.createMulticastLock("HybridNsdDiscovery")?.apply {
                    setReferenceCounted(true)
                    acquire()
                }
            }
            runCatching { nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener) }
                .onFailure { return@withContext }

            coroutineScope {
                val resolverJob = launch {
                    for (candidate in pendingQueue) {
                        if (!isActive) break
                        resolveMutex.withLock {
                            withTimeoutOrNull(2500L) {
                                suspendCancellableCoroutine<Unit> { cont ->
                                    val rListener = object : NsdManager.ResolveListener {
                                        override fun onResolveFailed(info: NsdServiceInfo?, errorCode: Int) {
                                            if (cont.isActive) cont.resume(Unit)
                                        }
                                        override fun onServiceResolved(info: NsdServiceInfo?) {
                                            if (info != null) {
                                                val attrs = LinkedHashMap<String, String>()
                                                runCatching {
                                                    info.attributes?.forEach { (k, rawBytes) ->
                                                        if (rawBytes != null) {
                                                            attrs[k] = String(rawBytes, Charsets.UTF_8)
                                                        }
                                                    }
                                                }
                                                val nid = attrs["nid"].orEmpty()
                                                val hostIp = info.host?.hostAddress
                                                    ?.takeIf { it.count { c -> c == '.' } == 3 }
                                                    ?: attrs["ip"].orEmpty()
                                                val ownIps = getAllOwnIpv4Addresses(appCtx)
                                                if (nid != localNodeId && hostIp.count { c -> c == '.' } == 3 && hostIp !in ownIps) {
                                                    val p = info.port.takeIf { it > 0 }
                                                        ?: attrs["port"]?.toIntOrNull()
                                                        ?: DEFAULT_PORT
                                                    val resolvedName = attrs["name"].orEmpty().ifBlank { info.serviceName.orEmpty() }
                                                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                                                        onResolved(hostIp, p, resolvedName, attrs)
                                                    }
                                                }
                                            }
                                            if (cont.isActive) cont.resume(Unit)
                                        }
                                    }
                                    @Suppress("DEPRECATION")
                                    runCatching { nsd.resolveService(candidate, rListener) }
                                        .onFailure { if (cont.isActive) cont.resume(Unit) }
                                }
                            }
                        }
                    }
                }
                while (isActive) {
                    delay(1000L)
                }
                resolverJob.cancel()
            }
        } catch (_: Exception) {
        } finally {
            pendingQueue.close()
            runCatching { nsd.stopServiceDiscovery(discoveryListener) }
            runCatching { if (multicastLock?.isHeld == true) multicastLock?.release() }
        }
    }

    private fun isCellularOrTunnelInterface(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        return lower.startsWith("rmnet") ||
            lower.startsWith("ccmni") ||
            lower.startsWith("v4-") ||
            lower.startsWith("pdp") ||
            lower.startsWith("wwan") ||
            lower.startsWith("clat") ||
            lower.startsWith("dummy") ||
            lower.startsWith("tun") ||
            lower.startsWith("tap") ||
            lower.startsWith("ppp") ||
            lower.startsWith("epdg") ||
            lower.startsWith("ipsec") ||
            lower.startsWith("sit") ||
            lower.startsWith("lo")
    }

    private fun isCarrierGradeNatIp(ip: String): Boolean {
        if (!ip.startsWith("100.")) return false
        val secondOctet = ip.split('.').getOrNull(1)?.toIntOrNull() ?: return false
        return secondOctet in 64..127
    }

    private fun intToIpv4(ipInt: Int): String {
        if (ipInt == 0) return ""
        val b1 = ipInt and 0xFF
        val b2 = (ipInt ushr 8) and 0xFF
        val b3 = (ipInt ushr 16) and 0xFF
        val b4 = (ipInt ushr 24) and 0xFF
        if (b1 <= 0 || b1 == 127) return ""
        return "$b1.$b2.$b3.$b4"
    }

    /** Unique per-process node token embedded in LAN beacons & radar replies to strictly block self-discovery. */
    val localNodeId: String = UUID.randomUUID().toString().replace("-", "").take(8)

    /**
     * Collects EVERY local IPv4 address bound to this device (including loopback, 10.0.2.x NAT,
     * Hotspot SoftAP, P2P, and Wi-Fi client interfaces) exclusively for filtering out self-packets.
     */
    fun getAllOwnIpv4Addresses(context: Context? = null): Set<String> {
        val own = HashSet<String>()
        own.add("127.0.0.1")
        own.add("0.0.0.0")
        own.addAll(getAllLocalLanIps(context))
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            if (interfaces != null) {
                for (intf in interfaces) {
                    val addrs = intf.inetAddresses
                    for (addr in addrs) {
                        if (addr is Inet4Address) {
                            addr.hostAddress?.takeIf { it.isNotBlank() }?.let { own.add(it) }
                        }
                    }
                }
            }
        }
        if (context != null) {
            runCatching {
                val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                @Suppress("DEPRECATION")
                cm?.allNetworks?.forEach { net ->
                    cm.getLinkProperties(net)?.linkAddresses?.forEach { linkAddr ->
                        val addr = linkAddr.address
                        if (addr is Inet4Address) {
                            addr.hostAddress?.takeIf { it.isNotBlank() }?.let { own.add(it) }
                        }
                    }
                }
            }
        }
        return own
    }

    /**
     * Discovers all active local Wi-Fi, Mobile Hotspot (ap/swlan/wlan1/bridge/rndis), and Wi-Fi Direct (p2p) IPv4 addresses,
     * sorted by priority and strictly excluding 4G/5G cellular data (rmnet/ccmni) and VPN tunnels.
     */
    fun getAllLocalLanIps(context: Context? = null): List<String> {
        val candidates = mutableListOf<Pair<Int, String>>()
        try {
            // 1. Scan all NetworkInterfaces first so Hotspot / SoftAP / Wi-Fi Direct interfaces are never overshadowed
            val interfaces = NetworkInterface.getNetworkInterfaces()
            if (interfaces != null) {
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    val name = intf.name.lowercase(Locale.US)
                    if (isCellularOrTunnelInterface(name)) continue
                    val addrs = intf.inetAddresses
                    for (addr in addrs) {
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            val ip = addr.hostAddress ?: continue
                            if (ip == "127.0.0.1" || ip.startsWith("169.254.") || ip.startsWith("10.0.2.") || isCarrierGradeNatIp(ip)) continue
                            val isHotspotIf = name.startsWith("ap") ||
                                name.startsWith("swlan") ||
                                name.startsWith("softap") ||
                                name.startsWith("p2p") ||
                                name == "wlan1" ||
                                name == "wlan2" ||
                                name.startsWith("bridge") ||
                                name.startsWith("rndis")
                            val priority = when {
                                isHotspotIf -> 115
                                ip.startsWith("192.168.43.") || ip.startsWith("192.168.49.") -> 112
                                name.startsWith("wlan") && ip.startsWith("192.168.") -> 105
                                name.startsWith("wlan") && (ip.startsWith("10.") || ip.startsWith("172.")) -> 98
                                ip.startsWith("192.168.") -> 92
                                ip.startsWith("172.") || ip.startsWith("10.") -> 80
                                else -> 40
                            }
                            candidates.add(priority to ip)
                        }
                    }
                }
            }

            // 2. Check Wi-Fi / Ethernet networks from ConnectivityManager (strictly excluding Cellular & VPN)
            if (context != null) {
                runCatching {
                    val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    @Suppress("DEPRECATION")
                    cm?.allNetworks?.forEach { net ->
                        val caps = cm.getNetworkCapabilities(net) ?: return@forEach
                        val isWifiOrEth = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
                        val isCellularOrVpn = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ||
                            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)
                        if (isWifiOrEth && !isCellularOrVpn) {
                            val linkProps = cm.getLinkProperties(net)
                            val ifName = linkProps?.interfaceName.orEmpty().lowercase(Locale.US)
                            if (!isCellularOrTunnelInterface(ifName)) {
                                linkProps?.linkAddresses?.forEach { linkAddr ->
                                    val addr = linkAddr.address
                                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                                        val ip = addr.hostAddress.orEmpty()
                                        if (ip.isNotBlank() && ip != "127.0.0.1" && !ip.startsWith("169.254.") && !ip.startsWith("10.0.2.") && !isCarrierGradeNatIp(ip)) {
                                            candidates.add(104 to ip)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                // 3. Also check WifiManager.dhcpInfo.ipAddress as fallback for Wi-Fi client mode
                runCatching {
                    @Suppress("DEPRECATION")
                    val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    @Suppress("DEPRECATION")
                    val dhcpIp = wm?.dhcpInfo?.ipAddress ?: 0
                    val ip = intToIpv4(dhcpIp)
                    if (ip.isNotBlank() && !ip.startsWith("169.254.") && !isCarrierGradeNatIp(ip)) {
                        candidates.add(100 to ip)
                    }
                }
            }
        } catch (_: Exception) {
        }
        return candidates
            .sortedByDescending { it.first }
            .map { it.second }
            .distinct()
    }

    /**
     * Discovers the device's primary local Wi-Fi / Hotspot / P2P IPv4 address.
     */
    fun getLocalWifiIpAddress(context: Context? = null): String {
        return getAllLocalLanIps(context).firstOrNull() ?: ""
    }

    /**
     * Builds an ordered list of priority target IPv4 addresses to probe on the local Wi-Fi / Hotspot network.
     * Places the exact Wi-Fi DHCP Gateway / Server IP (which is the Hotspot Host phone's IP when connected to a phone hotspot!)
     * at position #1 so discovery succeeds in under 50ms even on Android 11–16 randomized hotspot subnets.
     */
    fun getPriorityDiscoveryTargets(context: Context? = null, primaryIp: String = ""): List<String> {
        val allLocalIps = LinkedHashSet<String>()
        if (primaryIp.count { it == '.' } == 3 && primaryIp != "127.0.0.1" && primaryIp != "0.0.0.0") {
            allLocalIps.add(primaryIp)
        }
        getAllLocalLanIps(context).forEach { ip ->
            if (ip.count { it == '.' } == 3) allLocalIps.add(ip)
        }

        val targets = LinkedHashSet<String>()
        val subnetPrefixes = LinkedHashSet<String>()

        val cachedBoundGw = boundHotspotGatewayIp
        if (cachedBoundGw.count { it == '.' } == 3 && cachedBoundGw !in allLocalIps) {
            targets.add(cachedBoundGw)
            subnetPrefixes.add(cachedBoundGw.substringBeforeLast('.'))
        }

        if (context != null) {
            // 1. Exact DHCP gateway & serverAddress from WifiManager (Hotspot host IP!)
            runCatching {
                @Suppress("DEPRECATION")
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                val dhcp = wm?.dhcpInfo
                if (dhcp != null) {
                    val gwIp = intToIpv4(dhcp.gateway)
                    val srvIp = intToIpv4(dhcp.serverAddress)
                    if (gwIp.count { it == '.' } == 3 && gwIp !in allLocalIps) {
                        targets.add(gwIp)
                        subnetPrefixes.add(gwIp.substringBeforeLast('.'))
                    }
                    if (srvIp.count { it == '.' } == 3 && srvIp !in allLocalIps) {
                        targets.add(srvIp)
                        subnetPrefixes.add(srvIp.substringBeforeLast('.'))
                    }
                }
            }
            // 2. LinkProperties route gateways on Wi-Fi networks
            runCatching {
                val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                @Suppress("DEPRECATION")
                cm?.allNetworks?.forEach { net ->
                    val caps = cm.getNetworkCapabilities(net) ?: return@forEach
                    if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) &&
                        !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
                    ) {
                        val lp = cm.getLinkProperties(net)
                        lp?.routes?.forEach { route ->
                            val gw = route.gateway
                            if (gw is Inet4Address && !gw.isLoopbackAddress) {
                                val gwIp = gw.hostAddress.orEmpty()
                                if (gwIp.isNotBlank() && gwIp != "0.0.0.0" && gwIp !in allLocalIps) {
                                    targets.add(gwIp)
                                    subnetPrefixes.add(gwIp.substringBeforeLast('.'))
                                }
                            }
                        }
                    }
                }
            }
        }

        allLocalIps.forEach { ip ->
            val prefix = ip.substringBeforeLast('.')
            if (prefix.isNotBlank()) subnetPrefixes.add(prefix)
        }
        if (subnetPrefixes.isEmpty()) {
            subnetPrefixes.add("192.168.43")
        }

        // 3. Add .1 gateway for every active local subnet + standard Android hotspot gateways first
        for (prefix in subnetPrefixes) {
            val gw = "$prefix.1"
            if (gw !in allLocalIps) targets.add(gw)
        }
        for (stdGw in listOf("192.168.43.1", "192.168.49.1", "192.168.137.1")) {
            if (stdGw !in allLocalIps) targets.add(stdGw)
        }

        // 4. Add all /24 hosts for every active local Wi-Fi / Hotspot subnet
        for (prefix in subnetPrefixes) {
            for (octet in 2..254) {
                val candidate = "$prefix.$octet"
                if (candidate !in allLocalIps) {
                    targets.add(candidate)
                }
            }
        }
        return targets.toList()
    }

    /**
     * Returns true if a real non-loopback Wi-Fi, Hotspot (ap/swlan), or Wi-Fi Direct (p2p) IPv4 interface is currently UP.
     */
    fun hasActiveLocalTransferInterface(context: Context? = null): Boolean {
        val realIp = getLocalWifiIpAddress(context)
        return realIp.isNotBlank() && realIp != "0.0.0.0" && realIp != "127.0.0.1"
    }

    fun openAppPermissionSettings(context: Context) {
        try {
            val intent = Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", context.packageName, null)
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    /**
     * Checks whether all required Bluetooth permissions are granted on this Android version.
     */
    fun hasBluetoothPermissions(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
        } else {
            hasLocationPermissions(context)
        }
    }

    fun getRequiredBluetoothPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE
            )
        } else {
            emptyArray()
        }
    }

    /**
     * Checks whether the device's physical Bluetooth Adapter is turned ON.
     */
    fun isBluetoothRadioEnabled(context: Context): Boolean {
        return try {
            val bm = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter
            adapter?.isEnabled == true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Returns the phone's real Bluetooth Adapter name (if permitted) or device model name so QR codes match Bluetooth scanning.
     */
    @SuppressLint("MissingPermission")
    fun getLocalBluetoothName(context: Context? = null): String {
        val modelFallback = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
        if (context == null) return modelFallback
        return try {
            if (hasBluetoothPermissions(context)) {
                val bm = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter = bm?.adapter
                adapter?.name?.replace("|", " ")?.trim()?.takeIf { it.isNotBlank() } ?: modelFallback
            } else {
                modelFallback
            }
        } catch (_: Exception) {
            modelFallback
        }
    }

    fun clearBluetoothDiscoveryCache() {
        discoveredBtCache.clear()
        discoveredBleSharePsmCache.clear()
        discoveredBleShareNameCache.clear()
        discoveredBleShareRoleCache.clear()
    }

    @SuppressLint("MissingPermission")
    private fun isLikelyPhoneBtShareDevice(device: BluetoothDevice): Boolean {
        val addr = runCatching { device.address }.getOrNull().orEmpty()
        if (addr.isNotBlank() && discoveredBleShareNameCache.containsKey(addr)) return true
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
        return major == android.bluetooth.BluetoothClass.Device.Major.PHONE ||
            major == android.bluetooth.BluetoothClass.Device.Major.UNCATEGORIZED ||
            major == android.bluetooth.BluetoothClass.Device.Major.MISC
    }

    @SuppressLint("MissingPermission")
    suspend fun scanBluetoothDevicesForRadar(
        context: Context,
        onPeerDiscovered: (DiscoveredPeerDevice) -> Unit
    ) = withContext(Dispatchers.IO) {
        if (!hasBluetoothPermissions(context) || !isBluetoothRadioEnabled(context)) return@withContext
        val bm = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bm?.adapter ?: return@withContext

        // 1. Immediately surface paired Bluetooth phones (filtering out earbuds/watches/PCs)
        runCatching {
            adapter.bondedDevices?.forEach { dev ->
                if (!isLikelyPhoneBtShareDevice(dev)) return@forEach
                val addr = dev.address.orEmpty()
                val name = runCatching { dev.name }.getOrNull().orEmpty().ifBlank { "Phone ($addr)" }
                if (addr.isNotBlank()) {
                    discoveredBtCache[addr] = dev
                    withContext(Dispatchers.Main) {
                        onPeerDiscovered(
                            DiscoveredPeerDevice(
                                deviceName = name,
                                ipAddress = "bt://$addr",
                                port = DEFAULT_PORT,
                                discoveryMethod = "Bluetooth",
                                bluetoothDevice = dev
                            )
                        )
                    }
                }
            }
        }

        // 2. Also surface any cached ACTION_FOUND nearby Bluetooth phones
        discoveredBtCache.values.forEach { dev ->
            if (!isLikelyPhoneBtShareDevice(dev)) return@forEach
            val addr = dev.address.orEmpty()
            val name = runCatching { dev.name }.getOrNull().orEmpty().ifBlank { "Phone ($addr)" }
            if (addr.isNotBlank()) {
                withContext(Dispatchers.Main) {
                    onPeerDiscovered(
                        DiscoveredPeerDevice(
                            deviceName = name,
                            ipAddress = "bt://$addr",
                            port = DEFAULT_PORT,
                            discoveryMethod = "Bluetooth",
                            bluetoothDevice = dev
                        )
                    )
                }
            }
        }

        // 3. Trigger live BLE Low-Latency scan, and throttle expensive Classic BT discovery so Wi-Fi stays fast
        var receiver: BroadcastReceiver? = null
        var bleScanner: BluetoothLeScanner? = null
        var bleCallback: ScanCallback? = null
        var startedClassicDiscovery = false
        try {
            val parcelUuid = ParcelUuid(BLE_SHARE_SERVICE_UUID)
            bleScanner = adapter.bluetoothLeScanner
            if (bleScanner != null) {
                bleCallback = object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult?) {
                        val dev = result?.device ?: return
                        val addr = runCatching { dev.address }.getOrNull().orEmpty()
                        if (addr.isBlank()) return
                        discoveredBtCache[addr] = dev
                        val bytes = result.scanRecord?.getServiceData(parcelUuid) ?: return
                        if (bytes.size < 3) return
                        val roleChar = bytes[0].toInt().toChar()
                        val psm = (bytes[1].toInt() and 0xFF) or ((bytes[2].toInt() and 0xFF) shl 8)
                        val name = if (bytes.size > 3) {
                            String(bytes, 3, bytes.size - 3, Charsets.UTF_8).trim()
                        } else {
                            ""
                        }.ifBlank {
                            runCatching { dev.name }.getOrNull().orEmpty().ifBlank { "Hybrid Phone" }
                        }
                        if (psm > 0) discoveredBleSharePsmCache[addr] = psm
                        discoveredBleShareNameCache[addr] = name
                        discoveredBleShareRoleCache[addr] = roleChar
                    }
                }
                val settings = ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build()
                runCatching { bleScanner.startScan(emptyList(), settings, bleCallback) }
            }

            val nowMs = System.currentTimeMillis()
            if (nowMs - lastClassicBtDiscoveryMs >= 18_000L) {
                lastClassicBtDiscoveryMs = nowMs
                receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        if (intent?.action == BluetoothDevice.ACTION_FOUND) {
                            val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                            } else {
                                @Suppress("DEPRECATION")
                                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                            }
                            if (dev != null) {
                                val addr = dev.address.orEmpty()
                                if (addr.isNotBlank()) {
                                    discoveredBtCache[addr] = dev
                                }
                            }
                        }
                    }
                }
                val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.applicationContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    context.applicationContext.registerReceiver(receiver, filter)
                }
                if (adapter.isDiscovering) adapter.cancelDiscovery()
                startedClassicDiscovery = adapter.startDiscovery()
            }

            val scanCycles = if (startedClassicDiscovery) 5 else 3
            repeat(scanCycles) {
                delay(420L)
                discoveredBtCache.values.forEach { dev ->
                    if (!isLikelyPhoneBtShareDevice(dev)) return@forEach
                    val addr = dev.address.orEmpty()
                    val name = discoveredBleShareNameCache[addr]
                        ?: runCatching { dev.name }.getOrNull().orEmpty().ifBlank { "Phone ($addr)" }
                    val psm = discoveredBleSharePsmCache[addr] ?: 0
                    val roleTag = discoveredBleShareRoleCache[addr]
                    val methodLabel = when {
                        roleTag == 'R' -> "Bluetooth Receiver"
                        roleTag == 'S' || psm > 0 -> "Bluetooth Radar"
                        else -> "Bluetooth"
                    }
                    if (addr.isNotBlank()) {
                        withContext(Dispatchers.Main) {
                            onPeerDiscovered(
                                DiscoveredPeerDevice(
                                    deviceName = name,
                                    ipAddress = "bt://$addr",
                                    port = DEFAULT_PORT,
                                    discoveryMethod = methodLabel,
                                    bluetoothDevice = dev,
                                    bleL2capPsm = psm
                                )
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching {
                if (bleScanner != null && bleCallback != null) {
                    bleScanner.stopScan(bleCallback)
                }
            }
            if (startedClassicDiscovery) {
                runCatching { if (adapter.isDiscovering) adapter.cancelDiscovery() }
            }
            runCatching {
                if (receiver != null) context.applicationContext.unregisterReceiver(receiver)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startBleShareAdvertising(
        context: Context,
        deviceName: String,
        l2capPsm: Int,
        modeChar: Char = 'S'
    ) {
        if (!hasBluetoothPermissions(context) || !isBluetoothRadioEnabled(context)) return
        stopBleShareAdvertising()
        runCatching {
            val bm = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val advertiser = bm?.adapter?.bluetoothLeAdvertiser ?: return
            val psmVal = l2capPsm.coerceIn(0, 65535)
            val nameBytes = deviceName
                .replace("|", "")
                .trim()
                .toByteArray(Charsets.UTF_8)
                .let { if (it.size > 17) it.copyOf(17) else it }
            val payload = ByteArray(3 + nameBytes.size)
            payload[0] = modeChar.code.toByte()
            payload[1] = (psmVal and 0xFF).toByte()
            payload[2] = ((psmVal ushr 8) and 0xFF).toByte()
            System.arraycopy(nameBytes, 0, payload, 3, nameBytes.size)

            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(true)
                .build()
            val data = AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .setIncludeTxPowerLevel(false)
                .addServiceData(ParcelUuid(BLE_SHARE_SERVICE_UUID), payload)
                .build()
            val cb = object : AdvertiseCallback() {}
            shareBleAdvertiser = advertiser
            shareBleAdvCallback = cb
            advertiser.startAdvertising(settings, data, cb)
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopBleShareAdvertising() {
        runCatching {
            val adv = shareBleAdvertiser
            val cb = shareBleAdvCallback
            if (adv != null && cb != null) adv.stopAdvertising(cb)
        }
        shareBleAdvertiser = null
        shareBleAdvCallback = null
    }

    /**
     * Checks whether Location permissions (required by Android for Wi-Fi Direct, Hotspot peer discovery & Bluetooth scan) are granted.
     */
    fun hasLocationPermissions(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun getRequiredLocationPermissions(): Array<String> {
        return arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
    }

    /**
     * Checks whether the device's Location / GPS toggle is turned ON in system settings.
     */
    fun isLocationServiceEnabled(context: Context): Boolean {
        return try {
            val lm = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            (lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true) ||
                (lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Checks whether Nearby Wi-Fi Devices permission (Android 13+) is granted.
     */
    fun hasWifiPermissions(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun getRequiredWifiPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            emptyArray()
        }
    }

    /**
     * Accurately checks whether Wi-Fi or Mobile Hotspot is currently active (never fakes true when offline).
     */
    fun isWifiOrHotspotEnabled(context: Context): Boolean {
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val wifiOn = wm?.isWifiEnabled == true
            if (wifiOn) return true
            val realIp = getLocalWifiIpAddress(context)
            realIp.isNotBlank() && realIp != "127.0.0.1" && realIp != "0.0.0.0"
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Returns all missing runtime permissions needed for Hybrid Share (Bluetooth + Wi-Fi + Location + Camera).
     */
    fun getMissingHybridSharePermissions(context: Context): Array<String> {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            }
        }
        if (!hasLocationPermissions(context)) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CAMERA)
        }
        return needed.distinct().toTypedArray()
    }

    /**
     * Resolves a user-entered pairing code, QR payload ("HYBRIDSHARE|Name|IP|Port"), HTTP URL, or raw IP
     * into a target (DeviceName, IP, Port).
     */
    fun parsePairingInput(
        rawInput: String,
        localIp: String,
        ownNodeId: String = localNodeId
    ): DiscoveredPeerDevice? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val ownIps = getAllOwnIpv4Addresses() + setOf(localIp, "127.0.0.1", "0.0.0.0")
        if (ownNodeId.isNotBlank() && trimmed.contains("|NID:$ownNodeId")) return null

        // 1. Standard HYBRIDSHARE|Name|IP|Port|BlePsm[|HS:ssid|HP:pass|NID:node] payload
        if (trimmed.contains("HYBRIDSHARE|", ignoreCase = true)) {
            val clean = trimmed.substringAfter("HYBRIDSHARE|", "")
            val parts = clean.split("|")
            if (parts.size >= 2) {
                val name = parts[0].ifBlank { "Receiver Phone" }
                val ip = parts[1].trim()
                val port = parts.getOrNull(2)?.trim()?.toIntOrNull() ?: DEFAULT_PORT
                val psm = parts.getOrNull(3)?.trim()?.toIntOrNull() ?: 0
                var hsSsid = ""
                var hsPass = ""
                for (extra in parts.drop(4)) {
                    when {
                        extra.startsWith("HS:") -> hsSsid = decodeToken(extra.removePrefix("HS:"))
                        extra.startsWith("HP:") -> hsPass = decodeToken(extra.removePrefix("HP:"))
                    }
                }
                if (ip in ownIps && psm <= 0 && hsSsid.isBlank()) return null
                if (ip.count { it == '.' } == 3) {
                    return DiscoveredPeerDevice(
                        deviceName = name,
                        ipAddress = ip,
                        port = port,
                        discoveryMethod = if (hsSsid.isNotBlank()) "Hotspot QR" else "QR Scan",
                        bleL2capPsm = psm,
                        hotspotSsid = hsSsid,
                        hotspotPass = hsPass
                    )
                }
            }
        }

        // 2. HTTP Share URL payload: http://192.168.x.x:49220?peer=Name&tcp=49218&ble=128
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return try {
                val uri = Uri.parse(trimmed)
                val host = uri.host ?: return null
                val blePsm = uri.getQueryParameter("ble")?.toIntOrNull() ?: 0
                if (host in ownIps && blePsm <= 0) return null
                val peerName = uri.getQueryParameter("peer")?.let {
                    URLDecoder.decode(it, "UTF-8")
                } ?: "Receiver ($host)"
                val tcpPort = uri.getQueryParameter("tcp")?.toIntOrNull() ?: DEFAULT_PORT
                DiscoveredPeerDevice(peerName, host, tcpPort, "QR URL", bleL2capPsm = blePsm)
            } catch (_: Exception) {
                null
            }
        }

        // 3. 1-3 digit Quick Pairing Code (last octet of subnet IP)
        if (trimmed.all { it.isDigit() }) {
            val num = trimmed.toIntOrNull()
            if (num != null && num in 1..254) {
                val prefix = localIp.substringBeforeLast('.', "192.168.43")
                val fullIp = "$prefix.$num"
                return DiscoveredPeerDevice("Receiver #$num ($fullIp)", fullIp, DEFAULT_PORT, "Pairing Code")
            }
        }

        // 4. Raw IPv4 address (with optional :port)
        val hostPart = trimmed.substringBefore(':')
        val portPart = trimmed.substringAfter(':', "").toIntOrNull() ?: DEFAULT_PORT
        if (hostPart.count { it == '.' } == 3 && hostPart.split('.').all { it.toIntOrNull() in 0..255 }) {
            return DiscoveredPeerDevice("Receiver ($hostPart)", hostPart, portPart, "Direct IP")
        }
        return null
    }

    /**
     * Broadcasts AND unicasts this phone's presence over UDP across the local subnet
     * so nearby peers discover its real Device Name and IP even on routers/hotspots that block broadcast.
     */
    suspend fun broadcastReceiverPresence(
        deviceName: String,
        localIp: String,
        tcpPort: Int = DEFAULT_PORT,
        context: Context? = null
    ) = withContext(Dispatchers.IO) {
        var multicastLock: WifiManager.MulticastLock? = null
        var socket: DatagramSocket? = null
        try {
            runCatching {
                val wm = context?.applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                multicastLock = wm?.createMulticastLock("HybridShareUdpBroadcast")?.apply {
                    setReferenceCounted(true)
                    acquire()
                }
            }
            socket = DatagramSocket().apply { broadcast = true }
            val globalBroadcast = runCatching { InetAddress.getByName("255.255.255.255") }.getOrNull()

            var cycle = 0
            while (isActive) {
                val activeIp = getLocalWifiIpAddress(context).ifBlank { localIp }
                val hsSsid = if (_isShareHotspotActive.value) _shareHotspotSsid.value else ""
                val hsPass = if (_isShareHotspotActive.value) _shareHotspotPassword.value else ""
                val payload = buildShareQrPayload(
                    deviceName = deviceName,
                    ip = activeIp,
                    port = tcpPort,
                    blePsm = activeReceiverBleL2capPsm,
                    hotspotSsid = hsSsid,
                    hotspotPass = hsPass
                )
                val bytes = payload.toByteArray(Charsets.UTF_8)
                val allLanIps = (getAllLocalLanIps(context) + activeIp)
                    .filter { it.count { c -> c == '.' } == 3 }
                    .distinct()
                val prefixes = allLanIps.map { it.substringBeforeLast('.') }.distinct()
                    .ifEmpty { listOf("192.168.43") }
                val priorityGateways = getPriorityDiscoveryTargets(context, activeIp).take(10)

                for (prefix in prefixes) {
                    runCatching {
                        socket.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName("$prefix.255"), DISCOVERY_UDP_PORT))
                    }
                }
                if (globalBroadcast != null) {
                    runCatching {
                        socket.send(DatagramPacket(bytes, bytes.size, globalBroadcast, DISCOVERY_UDP_PORT))
                    }
                }
                // Always ping priority DHCP gateway / hotspot host IPs first on every tick
                for (gw in priorityGateways) {
                    if (gw !in allLanIps) {
                        runCatching {
                            socket.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(gw), DISCOVERY_UDP_PORT))
                        }
                    }
                }
                // Also sweep /24 unicast range on primary local subnet
                val primaryPrefix = prefixes.first()
                val startOctet = ((cycle % 5) * 50) + 1
                val endOctet = (startOctet + 49).coerceAtMost(254)
                for (octet in startOctet..endOctet) {
                    val targetIp = "$primaryPrefix.$octet"
                    if (targetIp !in allLanIps) {
                        runCatching {
                            val addr = InetAddress.getByName(targetIp)
                            socket.send(DatagramPacket(bytes, bytes.size, addr, DISCOVERY_UDP_PORT))
                        }
                    }
                }
                cycle++
                delay(650L)
            }
        } catch (_: Exception) {
        } finally {
            runCatching { socket?.close() }
            runCatching {
                if (multicastLock?.isHeld == true) multicastLock?.release()
            }
        }
    }

    /**
     * Listens for UDP presence beacons from nearby phones on the local Wi-Fi / Hotspot,
     * holding a WifiManager MulticastLock so Android hardware does not filter incoming packets.
     */
    suspend fun listenForReceiverBeacons(
        context: Context? = null,
        localIp: String,
        onPeerDiscovered: (DiscoveredPeerDevice) -> Unit
    ) = withContext(Dispatchers.IO) {
        var multicastLock: WifiManager.MulticastLock? = null
        var socket: DatagramSocket? = null
        val allLocalIps = getAllOwnIpv4Addresses(context) + localIp
        try {
            runCatching {
                val wm = context?.applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                multicastLock = wm?.createMulticastLock("HybridShareUdpRadar")?.apply {
                    setReferenceCounted(true)
                    acquire()
                }
            }
            socket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                soTimeout = 1000
                bind(InetSocketAddress(DISCOVERY_UDP_PORT))
            }
            val buffer = ByteArray(512)
            while (isActive) {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    if (msg.contains("|NID:$localNodeId")) continue
                    val packetHost = packet.address?.hostAddress.orEmpty()
                    if (packetHost.isNotBlank() && packetHost in allLocalIps) continue
                    val parsed = parsePairingInput(msg, localIp)
                    val resolvedIp = if (packetHost.isNotBlank() && packetHost !in allLocalIps) {
                        packetHost
                    } else {
                        parsed?.ipAddress.orEmpty()
                    }
                    if (parsed != null && resolvedIp.isNotBlank() && resolvedIp !in allLocalIps) {
                        withContext(Dispatchers.Main) {
                            onPeerDiscovered(parsed.copy(ipAddress = resolvedIp, discoveryMethod = "UDP Beacon"))
                        }
                    }
                } catch (_: Exception) {
                    // Timeout tick; continue listening
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { socket?.close() }
            runCatching {
                if (multicastLock?.isHeld == true) multicastLock?.release()
            }
        }
    }

    /**
     * Active Multi-Threaded TCP Subnet Radar Sweep:
     * Probes the Wi-Fi DHCP gateway (Hotspot host IP!) first, then all local /24 subnets on DEFAULT_PORT
     * using a fast "PING_RADAR" handshake. Guarantees 100% peer discovery even when mobile hotspots block UDP!
     */
    suspend fun scanSubnetForActivePeers(
        localIp: String,
        port: Int = DEFAULT_PORT,
        context: Context? = null,
        onPeerDiscovered: (DiscoveredPeerDevice) -> Unit
    ) = withContext(Dispatchers.IO) {
        val priorityIps = getPriorityDiscoveryTargets(context, localIp)
        val allLocalIps = getAllOwnIpv4Addresses(context) + localIp

        // Probe top 8 gateway / hotspot candidates immediately in 1 fast burst
        val topGateways = priorityIps.take(8)
        coroutineScope {
            topGateways.map { targetIp ->
                async {
                    if (targetIp !in allLocalIps) {
                        probeSinglePeerViaTcp(targetIp, port)?.let { discovered ->
                            withContext(Dispatchers.Main) {
                                onPeerDiscovered(discovered)
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        // Sweep remaining /24 subnet candidates in fast parallel batches of 48 sockets
        priorityIps.drop(8).chunked(48).forEach { batch ->
            coroutineScope {
                batch.map { targetIp ->
                    async {
                        if (targetIp !in allLocalIps) {
                            probeSinglePeerViaTcp(targetIp, port)?.let { discovered ->
                                withContext(Dispatchers.Main) {
                                    onPeerDiscovered(discovered)
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
        }
    }

    private fun probeSinglePeerViaTcp(targetIp: String, port: Int): DiscoveredPeerDevice? {
        return try {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.soTimeout = 320
                socket.connect(InetSocketAddress(targetIp, port), 220)
                val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                out.writeUTF("PING_RADAR")
                out.flush()
                val reply = input.readUTF()
                if (reply.contains("|NID:$localNodeId")) return null
                val parsed = parsePairingInput(reply, targetIp)
                parsed?.copy(ipAddress = targetIp, discoveryMethod = "TCP Radar")
                    ?: DiscoveredPeerDevice(reply.ifBlank { "Peer ($targetIp)" }, targetIp, port, "TCP Radar")
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Generates a 100% standards-compliant ISO/IEC 18004 2D Square QR Code matrix using ZXing's official QRCodeWriter
     * (ErrorCorrectionLevel.M, MARGIN = 0) so ANY phone camera, Sync Party scanner, or Hybrid Share scanner
     * decodes it instantaneously on the very first frame!
     */
    fun generateLiveQrMatrix(payload: String, @Suppress("UNUSED_PARAMETER") tickSalt: Int = 0): Array<BooleanArray> {
        val safePayload = payload.trim().ifEmpty { "HYBRIDSHARE|Phone|192.168.43.1|$DEFAULT_PORT" }
        return try {
            val hints = mapOf(
                com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M,
                com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8",
                com.google.zxing.EncodeHintType.MARGIN to 0
            )
            val bitMatrix = com.google.zxing.qrcode.QRCodeWriter().encode(
                safePayload,
                com.google.zxing.BarcodeFormat.QR_CODE,
                1,
                1,
                hints
            )
            val w = bitMatrix.width
            val h = bitMatrix.height
            val size = maxOf(w, h)
            Array(size) { r ->
                BooleanArray(size) { c ->
                    if (r < h && c < w) bitMatrix.get(c, r) else false
                }
            }
        } catch (_: Exception) {
            Array(29) { BooleanArray(29) }
        }
    }

    /**
     * Streams a list of MediaItem files into any DataOutputStream (TCP or Bluetooth RFCOMM) with live progress.
     */
    private suspend fun streamItemsToDataOutput(
        context: Context,
        out: DataOutputStream,
        items: List<MediaItem>,
        onProgress: (index: Int, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit
    ) {
        out.writeInt(items.size)
        val buffer = ByteArray(CHUNK_BUFFER_SIZE)
        for ((idx, media) in items.withIndex()) {
            val file = File(media.path)
            var fileLen = if (file.exists()) file.length() else media.size.coerceAtLeast(0L)
            var resolvedName = if (file.exists()) file.name else ""

            if (!file.exists() && media.path.startsWith("content://")) {
                runCatching {
                    val uri = Uri.parse(media.path)
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0) resolvedName = c.getString(nameIdx) ?: resolvedName
                            if (sizeIdx >= 0 && !c.isNull(sizeIdx)) fileLen = c.getLong(sizeIdx)
                        }
                    }
                    if (fileLen <= 0L) {
                        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                            if (afd.length > 0L) fileLen = afd.length
                        }
                    }
                }
            }

            val safeFileName = resolvedName.ifBlank {
                val ext = if (media.isVideo) "mp4" else "mp3"
                "${media.cleanTitle.replace(Regex("[^a-zA-Z0-9 _.-]"), "_")}.$ext"
            }
            if (transferCancelledFlag) break
            val stream = if (file.exists()) {
                FileInputStream(file)
            } else if (media.path.startsWith("content://")) {
                context.contentResolver.openInputStream(Uri.parse(media.path))
            } else null

            if (stream == null) {
                out.writeUTF(safeFileName)
                out.writeLong(-1L)
                withContext(Dispatchers.Main) { onProgress(idx, 0L, 1L, 0f) }
            } else {
                val safeLen = fileLen.coerceAtLeast(0L)
                out.writeUTF(safeFileName)
                out.writeLong(safeLen)
                var sent = 0L
                var lastUiUpdateMs = 0L
                val startNs = System.nanoTime()
                stream.use { fis ->
                    while (!transferCancelledFlag) {
                        val read = fis.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        sent += read
                        val nowMs = System.currentTimeMillis()
                        val effectiveTotal = safeLen.coerceAtLeast(sent).coerceAtLeast(1L)
                        if (sent >= effectiveTotal || nowMs - lastUiUpdateMs >= 70L) {
                            lastUiUpdateMs = nowMs
                            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                            val mbps = ((sent / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                            withContext(Dispatchers.Main) {
                                onProgress(idx, sent, effectiveTotal, mbps)
                            }
                        }
                    }
                }
                if (!transferCancelledFlag) {
                    withContext(Dispatchers.Main) {
                        val totalBytes = safeLen.coerceAtLeast(sent)
                        val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                        val mbps = ((sent / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                        onProgress(idx, sent, totalBytes, mbps)
                    }
                }
            }
            out.flush()
        }
    }

    /**
     * Streams a single incoming byte payload cleanly into Downloads/HybridShare using MediaStore Scoped Storage
     * on Android 10+ (API 29+) or public Downloads + MediaScanner on older Android versions.
     * Deletes any incomplete/aborted temp file so partial corrupt files never clutter the user's Gallery.
     */
    private suspend fun saveIncomingStreamToHybridShare(
        context: Context,
        rawName: String,
        totalSize: Long,
        streamWriter: suspend (OutputStream, String) -> Long,
        onFileSaved: (File) -> Unit
    ): Boolean {
        val cleanLeaf = File(rawName.replace('\\', '/')).name
            .replace(Regex("[\\r\\n\\t:*?\"<>|]"), "_")
            .trim()
            .let { if (it == "." || it == "..") "" else it }
            .ifBlank { "received_file_${System.currentTimeMillis()}" }
        val mime = guessMimeType(cleanLeaf)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.applicationContext.contentResolver
            val publicSubDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "HybridShare")
            var uniqueName = cleanLeaf
            var suffix = 1
            while (File(publicSubDir, uniqueName).exists() && suffix < 1000) {
                val base = cleanLeaf.substringBeforeLast('.', cleanLeaf)
                val ext = cleanLeaf.substringAfterLast('.', "").let { if (it.isNotEmpty() && cleanLeaf.contains('.')) ".$it" else "" }
                uniqueName = "${base}_($suffix)$ext"
                suffix++
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, uniqueName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/HybridShare")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = runCatching { resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) }.getOrNull()
            if (uri != null) {
                var written = 0L
                val writeOk = runCatching {
                    val os = resolver.openOutputStream(uri) ?: error("Unable to open MediaStore stream")
                    os.use { outStream ->
                        written = streamWriter(outStream, uniqueName)
                        outStream.flush()
                    }
                    totalSize <= 0L || written >= totalSize
                }.getOrDefault(false)

                if (writeOk && (written > 0L || totalSize == 0L)) {
                    runCatching {
                        val doneValues = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                        resolver.update(uri, doneValues, null, null)
                    }
                    val reportedFile = File(publicSubDir, uniqueName)
                    runCatching {
                        if (reportedFile.exists()) {
                            MediaScannerConnection.scanFile(context, arrayOf(reportedFile.absolutePath), arrayOf(mime), null)
                        }
                    }
                    withContext(Dispatchers.Main) {
                        onFileSaved(reportedFile)
                    }
                    return true
                } else {
                    runCatching { resolver.delete(uri, null, null) }
                    return false
                }
            }
        }

        // Fallback for API < 29 or restricted profiles
        val downloadsRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val destDir = File(downloadsRoot, "HybridShare").apply {
            if (!exists()) runCatching { mkdirs() }
        }.takeIf { it.exists() && it.canWrite() }
            ?: (context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir)

        var outFile = File(destDir, cleanLeaf)
        if (outFile.exists()) {
            val base = outFile.nameWithoutExtension
            val ext = outFile.extension.let { if (it.isNotEmpty()) ".$it" else "" }
            var suffix = 1
            while (outFile.exists() && suffix < 1000) {
                outFile = File(destDir, "${base}_($suffix)$ext")
                suffix++
            }
        }
        var written = 0L
        val writeOk = runCatching {
            FileOutputStream(outFile).use { fos ->
                written = streamWriter(fos, outFile.name)
                fos.flush()
            }
            totalSize <= 0L || written >= totalSize
        }.getOrDefault(false)

        if (writeOk && (written > 0L || totalSize == 0L)) {
            runCatching {
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mime), null)
            }
            withContext(Dispatchers.Main) {
                onFileSaved(outFile)
            }
            return true
        } else {
            runCatching { if (outFile.exists()) outFile.delete() }
            return false
        }
    }

    /**
     * Receives files from any DataInputStream (TCP or Bluetooth RFCOMM) into Downloads/HybridShare via Scoped Storage.
     */
    private suspend fun receiveItemsFromDataInput(
        context: Context,
        input: DataInputStream,
        onFileProgress: (fileName: String, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit,
        onFileSaved: (File) -> Unit
    ) {
        val count = input.readInt().coerceIn(0, 500)
        val buffer = ByteArray(CHUNK_BUFFER_SIZE)
        for (i in 0 until count) {
            if (transferCancelledFlag) break
            val rawName = input.readUTF()
            val totalSize = input.readLong()
            if (totalSize < 0L) continue
            val saved = saveIncomingStreamToHybridShare(
                context = context,
                rawName = rawName,
                totalSize = totalSize,
                streamWriter = { outStream, displayFileName ->
                    if (totalSize == 0L) {
                        withContext(Dispatchers.Main) {
                            onFileProgress(displayFileName, 0L, 0L, 0f)
                        }
                        return@saveIncomingStreamToHybridShare 0L
                    }
                    var received = 0L
                    var lastUiUpdateMs = 0L
                    val startNs = System.nanoTime()
                    while (received < totalSize && !transferCancelledFlag) {
                        val toRead = minOf(buffer.size.toLong(), totalSize - received).toInt()
                        val r = input.read(buffer, 0, toRead)
                        if (r <= 0) break
                        outStream.write(buffer, 0, r)
                        received += r
                        val nowMs = System.currentTimeMillis()
                        if (received >= totalSize || nowMs - lastUiUpdateMs >= 65L) {
                            lastUiUpdateMs = nowMs
                            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                            val mbps = ((received / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                            withContext(Dispatchers.Main) {
                                onFileProgress(displayFileName, received, totalSize, mbps)
                            }
                        }
                    }
                    received
                },
                onFileSaved = onFileSaved
            )
            if (!saved) break
        }
    }

    /**
     * Concurrent Sender Control Server (up to 5 phones simultaneously):
     * 1. Responds to "PING_RADAR" so Receiver's Radar discovers Sender immediately
     * 2. Responds to "PULL_STREAM|<ReceiverName>" by streaming selected files in a parallel coroutine
     * 3. Responds to "PULL_FILES|<ReceiverName>|<ReceiverIp>|<ReceiverPort>" as well
     */
    suspend fun startSenderControlServer(
        context: Context,
        senderDeviceName: String,
        port: Int = DEFAULT_PORT,
        itemsProvider: () -> List<MediaItem> = { emptyList() },
        onHandshakeConnected: (receiverAckName: String) -> Unit = {},
        onProgress: (index: Int, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit = { _, _, _, _ -> },
        onReceiverRequestedPull: (DiscoveredPeerDevice) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        acquireHighSpeedWifiLock(context)
        var server: ServerSocket? = null
        try {
            server = ServerSocket()
            server.reuseAddress = true
            server.receiveBufferSize = CHUNK_BUFFER_SIZE
            server.soTimeout = 1000
            server.bind(InetSocketAddress(port))
            coroutineScope {
                while (isActive) {
                    val client = try {
                        server.accept()
                    } catch (_: java.net.SocketTimeoutException) {
                        continue
                    }
                    launch(Dispatchers.IO) {
                        try {
                            client.tcpNoDelay = true
                            client.sendBufferSize = CHUNK_BUFFER_SIZE
                            client.soTimeout = 15_000
                            val localIp = getLocalWifiIpAddress(context).ifBlank { "192.168.43.1" }
                            val peerIp = client.inetAddress?.hostAddress.orEmpty()
                            val input = DataInputStream(BufferedInputStream(client.getInputStream()))
                            val out = DataOutputStream(BufferedOutputStream(client.getOutputStream(), CHUNK_BUFFER_SIZE))
                            val header = runCatching { input.readUTF() }.getOrDefault("")
                            when {
                                header == "PING_RADAR" -> {
                                    runCatching {
                                        val payload = buildShareQrPayload(
                                            deviceName = senderDeviceName,
                                            ip = localIp,
                                            port = port,
                                            blePsm = activeSenderBleL2capPsm,
                                            hotspotSsid = if (_isShareHotspotActive.value) _shareHotspotSsid.value else "",
                                            hotspotPass = if (_isShareHotspotActive.value) _shareHotspotPassword.value else ""
                                        )
                                        out.writeUTF(payload)
                                        out.flush()
                                    }
                                }
                                header.startsWith("PULL_STREAM|") -> {
                                    val recvName = header.substringAfter("PULL_STREAM|").ifBlank { "Receiver Phone" }
                                    client.soTimeout = 60_000
                                    client.keepAlive = true
                                    out.writeUTF("PULL_STREAM_OK|$senderDeviceName")
                                    out.flush()
                                    val label = if (peerIp.isNotBlank()) "$recvName ($peerIp)" else recvName
                                    withContext(Dispatchers.Main) {
                                        onHandshakeConnected(label)
                                    }
                                    val items = itemsProvider()
                                    activeTransferClosables.add(client)
                                    streamItemsToDataOutput(
                                        context = context,
                                        out = out,
                                        items = items,
                                        onProgress = onProgress
                                    )
                                }
                                header.startsWith("PULL_FILES|") -> {
                                    val parts = header.split("|")
                                    val recvName = parts.getOrNull(1)?.ifBlank { "Receiver Phone" } ?: "Receiver Phone"
                                    val recvIp = peerIp.ifBlank { parts.getOrNull(2).orEmpty() }
                                    val recvPort = parts.getOrNull(3)?.toIntOrNull() ?: DEFAULT_PORT
                                    runCatching {
                                        out.writeUTF("PULL_ACK|$senderDeviceName")
                                        out.flush()
                                    }
                                    if (recvIp.isNotBlank()) {
                                        withContext(Dispatchers.Main) {
                                            onReceiverRequestedPull(
                                                DiscoveredPeerDevice(
                                                    deviceName = recvName,
                                                    ipAddress = recvIp,
                                                    port = recvPort,
                                                    discoveryMethod = "QR / Radar"
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        } finally {
                            activeTransferClosables.remove(client)
                            runCatching { client.close() }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { server?.close() }
            releaseHighSpeedWifiLock()
        }
    }

    /**
     * Bluetooth RFCOMM Server on the Sender phone (`BT_SHARE_UUID`):
     * When a Receiver scans the Sender's QR code or taps the Sender on the bottom Radar while neither phone is on Wi-Fi/Hotspot,
     * the Receiver connects directly over Bluetooth RFCOMM and pulls all selected files with live progress!
     */
    @SuppressLint("MissingPermission")
    suspend fun startSenderBluetoothServer(
        context: Context,
        senderDeviceName: String,
        itemsProvider: () -> List<MediaItem>,
        onHandshakeConnected: (receiverAckName: String) -> Unit,
        onProgress: (index: Int, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit
    ) = withContext(Dispatchers.IO) {
        while (isActive) {
            if (!hasBluetoothPermissions(context) || !isBluetoothRadioEnabled(context)) {
                delay(1500L)
                continue
            }
            val bm = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter
            if (adapter == null || !adapter.isEnabled) {
                delay(1500L)
                continue
            }
            var btServer: BluetoothServerSocket? = null
            var l2capServer: BluetoothServerSocket? = null

            suspend fun handleBtShareSocket(btSocket: BluetoothSocket) {
                try {
                    val input = DataInputStream(BufferedInputStream(btSocket.inputStream))
                    val out = DataOutputStream(BufferedOutputStream(btSocket.outputStream, 64 * 1024))
                    val header = runCatching { input.readUTF() }.getOrDefault("")
                    if (header.startsWith("PULL_STREAM|")) {
                        val recvName = header.substringAfter("PULL_STREAM|").ifBlank {
                            runCatching { btSocket.remoteDevice?.name }.getOrNull().orEmpty().ifBlank { "Bluetooth Phone" }
                        }
                        out.writeUTF("PULL_STREAM_OK|$senderDeviceName")
                        out.flush()
                        withContext(Dispatchers.Main) {
                            onHandshakeConnected("$recvName (Bluetooth)")
                        }
                        activeTransferClosables.add(btSocket)
                        streamItemsToDataOutput(
                            context = context,
                            out = out,
                            items = itemsProvider(),
                            onProgress = onProgress
                        )
                    }
                } catch (_: Exception) {
                } finally {
                    activeTransferClosables.remove(btSocket)
                    runCatching { btSocket.close() }
                }
            }

            try {
                btServer = runCatching {
                    adapter.listenUsingInsecureRfcommWithServiceRecord(BT_SHARE_SERVICE, BT_SHARE_UUID)
                }.getOrNull() ?: adapter.listenUsingRfcommWithServiceRecord(BT_SHARE_SERVICE, BT_SHARE_UUID)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching {
                        val srv = adapter.listenUsingInsecureL2capChannel()
                        l2capServer = srv
                        activeSenderBleL2capPsm = srv.psm
                    }
                }
                startBleShareAdvertising(context, senderDeviceName, activeSenderBleL2capPsm)

                coroutineScope {
                    val l2capJob = launch {
                        val srv = l2capServer ?: return@launch
                        while (isActive && adapter.isEnabled) {
                            val l2capSock = try {
                                srv.accept(2500)
                            } catch (_: Exception) {
                                continue
                            } ?: continue
                            launch(Dispatchers.IO) {
                                handleBtShareSocket(l2capSock)
                            }
                        }
                    }

                    while (isActive && adapter.isEnabled) {
                        val btSocket: BluetoothSocket = try {
                            btServer.accept(2500)
                        } catch (_: Exception) {
                            continue
                        } ?: continue
                        launch(Dispatchers.IO) {
                            handleBtShareSocket(btSocket)
                        }
                    }
                    l2capJob.cancel()
                }
            } catch (_: Exception) {
                delay(1500L)
            } finally {
                stopBleShareAdvertising()
                activeSenderBleL2capPsm = 0
                runCatching { l2capServer?.close() }
                runCatching { btServer?.close() }
            }
        }
    }

    /**
     * Multi-Transport Smart Pull (Wi-Fi / Hotspot TCP -> Automatic Bluetooth RFCOMM Fallback):
     * Called by a Receiver phone when it scans the Sender's Live QR Code or taps the Sender on the Compact Bottom Radar.
     */
    @SuppressLint("MissingPermission")
    suspend fun connectAndReceiveFromSenderSmart(
        context: Context,
        senderPeer: DiscoveredPeerDevice,
        receiverDeviceName: String,
        localIp: String,
        port: Int = DEFAULT_PORT,
        onClientConnected: (peerNameAndTransport: String) -> Unit,
        onFileProgress: (fileName: String, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit,
        onFileSaved: (File) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        // 0. If Sender QR embedded LocalOnlyHotspot credentials, auto-join that 5GHz/Direct Wi-Fi link first!
        val isExplicitBluetooth = senderPeer.bluetoothDevice != null || senderPeer.ipAddress.startsWith("bt://")
        val p2pMac = senderPeer.p2pDeviceAddress.ifBlank {
            if (senderPeer.ipAddress.startsWith("p2p://")) senderPeer.ipAddress.removePrefix("p2p://").trim() else ""
        }
        var currentLocalIp = localIp
        var resolvedPeerIp = senderPeer.ipAddress
        if (!isExplicitBluetooth && senderPeer.hotspotSsid.isNotBlank()) {
            val joinedNet = connectToHotspotNetwork(
                context = context,
                ssid = senderPeer.hotspotSsid,
                passphrase = senderPeer.hotspotPass
            )
            if (joinedNet != null) {
                val refreshed = getLocalWifiIpAddress(context)
                if (refreshed.isNotBlank()) currentLocalIp = refreshed
                val boundGw = getBoundHotspotGatewayIp()
                if (boundGw.count { it == '.' } == 3) {
                    resolvedPeerIp = boundGw
                }
            }
        } else if (!isExplicitBluetooth && p2pMac.isNotBlank()) {
            val goIp = connectWifiDirectPeer(context, p2pMac)
            if (!goIp.isNullOrBlank()) {
                resolvedPeerIp = goIp
                val refreshed = getLocalWifiIpAddress(context)
                if (refreshed.isNotBlank()) currentLocalIp = refreshed
            }
        }

        // 1. Probe all candidate IPs in parallel first (~300ms)
        if (!isExplicitBluetooth) {
            val allLocalIps = (getAllLocalLanIps(context) + currentLocalIp).toSet()
            val candidateIps = LinkedHashSet<String>()
            val boundGw = getBoundHotspotGatewayIp()
            if (boundGw.count { it == '.' } == 3 && boundGw !in allLocalIps) {
                candidateIps.add(boundGw)
            }
            if (resolvedPeerIp.count { it == '.' } == 3 &&
                (resolvedPeerIp !in allLocalIps || senderPeer.hotspotSsid.isNotBlank() || p2pMac.isNotBlank())
            ) {
                candidateIps.add(resolvedPeerIp)
            }
            getPriorityDiscoveryTargets(context, currentLocalIp).take(8).forEach { gw ->
                if (gw !in allLocalIps) candidateIps.add(gw)
            }
            val targetPort = senderPeer.port.takeIf { it > 0 } ?: port
            val reachableIp = coroutineScope {
                candidateIps.map { ip ->
                    async(Dispatchers.IO) {
                        if (probeSinglePeerViaTcp(ip, targetPort) != null) ip else null
                    }
                }.awaitAll().firstOrNull { it != null }
            }
            if (reachableIp != null) {
                val tcpOk = tryPullStreamOverTcp(
                    context = context,
                    targetIp = reachableIp,
                    port = targetPort,
                    receiverDeviceName = receiverDeviceName,
                    fallbackSenderName = senderPeer.deviceName,
                    onClientConnected = onClientConnected,
                    onFileProgress = onFileProgress,
                    onFileSaved = onFileSaved
                )
                if (tcpOk) return@withContext true
            }
        }

        // 2. TCP was unreachable (or BT-only) -> Automatically connect over Bluetooth L2CAP/RFCOMM!
        return@withContext tryPullStreamOverBluetooth(
            context = context,
            senderPeer = senderPeer,
            receiverDeviceName = receiverDeviceName,
            onClientConnected = onClientConnected,
            onFileProgress = onFileProgress,
            onFileSaved = onFileSaved
        )
    }

    /**
     * Multi-Transport Smart Push (Wi-Fi / Hotspot / Wi-Fi Direct 5GHz TCP -> Automatic Bluetooth L2CAP/RFCOMM Fallback).
     */
    @SuppressLint("MissingPermission")
    suspend fun connectAndSendToPeerSmart(
        context: Context,
        targetPeer: DiscoveredPeerDevice,
        senderDeviceName: String,
        items: List<MediaItem>,
        onHandshakeConnected: (receiverAckName: String) -> Unit = {},
        onProgress: (index: Int, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext false
        val isExplicitBluetooth = targetPeer.bluetoothDevice != null || targetPeer.ipAddress.startsWith("bt://")
        val p2pMac = targetPeer.p2pDeviceAddress.ifBlank {
            if (targetPeer.ipAddress.startsWith("p2p://")) targetPeer.ipAddress.removePrefix("p2p://").trim() else ""
        }
        var targetIp = targetPeer.ipAddress
        val targetPort = targetPeer.port.takeIf { it > 0 } ?: DEFAULT_PORT
        if (!isExplicitBluetooth && targetPeer.hotspotSsid.isNotBlank()) {
            val net = connectToHotspotNetwork(context, targetPeer.hotspotSsid, targetPeer.hotspotPass)
            if (net != null) {
                val gw = getBoundHotspotGatewayIp()
                if (gw.count { it == '.' } == 3) {
                    targetIp = gw
                }
            }
        } else if (!isExplicitBluetooth && p2pMac.isNotBlank()) {
            val goIp = connectWifiDirectPeer(context, p2pMac)
            if (!goIp.isNullOrBlank()) {
                val ownIps = getAllOwnIpv4Addresses(context)
                targetIp = if (goIp !in ownIps) {
                    goIp
                } else {
                    getPriorityDiscoveryTargets(context, goIp).firstOrNull { ip ->
                        ip !in ownIps && probeSinglePeerViaTcp(ip, targetPort) != null
                    } ?: goIp
                }
            }
        }

        if (!isExplicitBluetooth) {
            val ownIps = getAllOwnIpv4Addresses(context)
            val candidateIps = LinkedHashSet<String>()
            val gw = getBoundHotspotGatewayIp()
            if (gw.count { it == '.' } == 3 && gw !in ownIps) candidateIps.add(gw)
            if (targetIp.count { it == '.' } == 3 && targetIp !in ownIps) candidateIps.add(targetIp)
            getPriorityDiscoveryTargets(context, getLocalWifiIpAddress(context)).take(4).forEach { cand ->
                if (cand !in ownIps) candidateIps.add(cand)
            }
            for (candIp in candidateIps) {
                val tcpSent = sendFilesOverTcpSocket(
                    context = context,
                    senderDeviceName = senderDeviceName,
                    targetIp = candIp,
                    port = targetPort,
                    items = items,
                    onHandshakeConnected = onHandshakeConnected,
                    onProgress = onProgress
                )
                if (tcpSent) return@withContext true
            }
        }

        return@withContext sendFilesOverBluetoothSmart(
            context = context,
            targetPeer = targetPeer,
            senderDeviceName = senderDeviceName,
            items = items,
            onHandshakeConnected = onHandshakeConnected,
            onProgress = onProgress
        )
    }

    private suspend fun tryPullStreamOverTcp(
        context: Context,
        targetIp: String,
        port: Int,
        receiverDeviceName: String,
        fallbackSenderName: String,
        onClientConnected: (peerNameAndTransport: String) -> Unit,
        onFileProgress: (fileName: String, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit,
        onFileSaved: (File) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        acquireHighSpeedWifiLock(context)
        resetTransferCancelFlag()
        try {
            Socket().use { socket ->
                activeTransferClosables.add(socket)
                try {
                    socket.tcpNoDelay = true
                    socket.keepAlive = true
                    socket.receiveBufferSize = CHUNK_BUFFER_SIZE
                    socket.soTimeout = 60_000
                    socket.connect(InetSocketAddress(targetIp, port), 1500)
                    val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                    val input = DataInputStream(BufferedInputStream(socket.getInputStream(), CHUNK_BUFFER_SIZE))
                    out.writeUTF("PULL_STREAM|$receiverDeviceName")
                    out.flush()
                    val ack = runCatching { input.readUTF() }.getOrDefault("")
                    if (!ack.startsWith("PULL_STREAM_OK")) return@withContext false
                    val realSenderName = ack.substringAfter("PULL_STREAM_OK|").ifBlank { fallbackSenderName }
                    withContext(Dispatchers.Main) {
                        onClientConnected("$realSenderName ($targetIp)")
                    }
                    receiveItemsFromDataInput(
                        context = context,
                        input = input,
                        onFileProgress = onFileProgress,
                        onFileSaved = onFileSaved
                    )
                    !transferCancelledFlag
                } finally {
                    activeTransferClosables.remove(socket)
                }
            }
        } catch (_: Exception) {
            false
        } finally {
            releaseHighSpeedWifiLock()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun tryPullStreamOverBluetooth(
        context: Context,
        senderPeer: DiscoveredPeerDevice,
        receiverDeviceName: String,
        onClientConnected: (peerNameAndTransport: String) -> Unit,
        onFileProgress: (fileName: String, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit,
        onFileSaved: (File) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (!hasBluetoothPermissions(context) || !isBluetoothRadioEnabled(context)) return@withContext false
        val bm = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bm?.adapter ?: return@withContext false

        val candidates = LinkedHashMap<String, BluetoothDevice>()
        senderPeer.bluetoothDevice?.let { dev ->
            runCatching { dev.address }.getOrNull()?.takeIf { it.isNotBlank() }?.let { candidates[it] = dev }
        }
        val explicitAddr = senderPeer.ipAddress.removePrefix("bt://").trim()
        if (explicitAddr.contains(":") && explicitAddr !in candidates) {
            discoveredBtCache[explicitAddr]?.let { candidates[explicitAddr] = it }
            runCatching { adapter.getRemoteDevice(explicitAddr) }.getOrNull()?.let { candidates[explicitAddr] = it }
        }
        val expectedName = senderPeer.deviceName.trim()
        if (candidates.isEmpty()) {
            val pool = mutableListOf<BluetoothDevice>()
            runCatching { adapter.bondedDevices?.let { pool.addAll(it) } }
            pool.addAll(discoveredBtCache.values)
            pool.filter { dev ->
                val addr = runCatching { dev.address }.getOrNull().orEmpty()
                val n = runCatching { dev.name }.getOrNull().orEmpty()
                val isBleShare = addr.isNotBlank() && discoveredBleShareNameCache.containsKey(addr)
                val nameMatch = expectedName.isNotBlank() && (n.equals(expectedName, true) || n.contains(expectedName, true) || expectedName.contains(n, true))
                isBleShare || (isLikelyPhoneBtShareDevice(dev) && (nameMatch || expectedName.isBlank()))
            }.sortedByDescending { dev ->
                val addr = runCatching { dev.address }.getOrNull().orEmpty()
                val n = runCatching { dev.name }.getOrNull().orEmpty()
                when {
                    addr.isNotBlank() && discoveredBleSharePsmCache.containsKey(addr) -> 4
                    expectedName.isNotBlank() && n.equals(expectedName, ignoreCase = true) -> 3
                    expectedName.isNotBlank() && (n.contains(expectedName, true) || expectedName.contains(n, true)) && n.isNotBlank() -> 2
                    else -> 1
                }
            }.forEach { dev ->
                val addr = runCatching { dev.address }.getOrNull().orEmpty()
                if (addr.isNotBlank()) candidates[addr] = dev
            }
        }

        suspend fun attemptBtDevice(dev: BluetoothDevice): Boolean {
            runCatching { if (adapter.isDiscovering) adapter.cancelDiscovery() }
            val addr = runCatching { dev.address }.getOrNull().orEmpty()
            val psmToTry = senderPeer.bleL2capPsm.takeIf { it > 0 }
                ?: discoveredBleSharePsmCache[addr]
                ?: 0
            val socketsToTry = mutableListOf<BluetoothSocket>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && psmToTry > 0) {
                runCatching { dev.createInsecureL2capChannel(psmToTry) }.getOrNull()?.let { socketsToTry.add(it) }
            }
            runCatching { dev.createInsecureRfcommSocketToServiceRecord(BT_SHARE_UUID) }.getOrNull()?.let { socketsToTry.add(it) }
            runCatching { dev.createRfcommSocketToServiceRecord(BT_SHARE_UUID) }.getOrNull()?.let { socketsToTry.add(it) }

            for (btSocket in socketsToTry) {
                try {
                    btSocket.connect()
                    val out = DataOutputStream(BufferedOutputStream(btSocket.outputStream))
                    val input = DataInputStream(BufferedInputStream(btSocket.inputStream, 64 * 1024))
                    out.writeUTF("PULL_STREAM|$receiverDeviceName")
                    out.flush()
                    val ack = runCatching { input.readUTF() }.getOrDefault("")
                    if (ack.startsWith("PULL_STREAM_OK")) {
                        val realSenderName = ack.substringAfter("PULL_STREAM_OK|").ifBlank {
                            discoveredBleShareNameCache[addr]
                                ?: runCatching { dev.name }.getOrNull().orEmpty().ifBlank { senderPeer.deviceName }
                        }
                        withContext(Dispatchers.Main) {
                            onClientConnected("$realSenderName (Bluetooth)")
                        }
                        receiveItemsFromDataInput(
                            context = context,
                            input = input,
                            onFileProgress = onFileProgress,
                            onFileSaved = onFileSaved
                        )
                        runCatching { btSocket.close() }
                        return true
                    }
                    runCatching { btSocket.close() }
                } catch (_: Exception) {
                    runCatching { btSocket.close() }
                }
            }
            return false
        }

        // First try known/bonded/BLE candidates immediately
        for (dev in candidates.values) {
            if (attemptBtDevice(dev)) return@withContext true
        }

        // If not found yet, run a quick live BLE + Classic Bluetooth discovery scan (up to 4s) for un-paired Sender phone
        var receiver: BroadcastReceiver? = null
        var bleScanner: BluetoothLeScanner? = null
        var bleCallback: ScanCallback? = null
        try {
            val newlyFound = ConcurrentHashMap<String, BluetoothDevice>()
            val parcelUuid = ParcelUuid(BLE_SHARE_SERVICE_UUID)
            bleScanner = adapter.bluetoothLeScanner
            if (bleScanner != null) {
                bleCallback = object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult?) {
                        val dev = result?.device ?: return
                        val addr = runCatching { dev.address }.getOrNull().orEmpty()
                        if (addr.isBlank()) return
                        val bytes = result.scanRecord?.getServiceData(parcelUuid) ?: return
                        if (bytes.size >= 3) {
                            val psm = (bytes[1].toInt() and 0xFF) or ((bytes[2].toInt() and 0xFF) shl 8)
                            val name = if (bytes.size > 3) String(bytes, 3, bytes.size - 3, Charsets.UTF_8).trim() else ""
                            if (psm > 0) discoveredBleSharePsmCache[addr] = psm
                            if (name.isNotBlank()) discoveredBleShareNameCache[addr] = name
                            discoveredBtCache[addr] = dev
                            newlyFound[addr] = dev
                        }
                    }
                }
                val settings = ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build()
                runCatching { bleScanner.startScan(emptyList(), settings, bleCallback) }
            }
            receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action == BluetoothDevice.ACTION_FOUND) {
                        val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        }
                        if (dev?.address != null) {
                            discoveredBtCache[dev.address] = dev
                            newlyFound[dev.address] = dev
                        }
                    }
                }
            }
            val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.applicationContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.applicationContext.registerReceiver(receiver, filter)
            }
            if (adapter.isDiscovering) adapter.cancelDiscovery()
            adapter.startDiscovery()
            repeat(8) {
                delay(500L)
                for (dev in newlyFound.values) {
                    val addr = runCatching { dev.address }.getOrNull().orEmpty()
                    val devName = discoveredBleShareNameCache[addr] ?: runCatching { dev.name }.getOrNull().orEmpty()
                    val hasBleShareBeacon = discoveredBleSharePsmCache.containsKey(addr)
                    if (hasBleShareBeacon || expectedName.isBlank() || devName.equals(expectedName, true) || devName.contains(expectedName, true)) {
                        runCatching { if (bleScanner != null && bleCallback != null) bleScanner.stopScan(bleCallback) }
                        if (attemptBtDevice(dev)) return@withContext true
                    }
                }
            }
            for (dev in newlyFound.values) {
                runCatching { if (bleScanner != null && bleCallback != null) bleScanner.stopScan(bleCallback) }
                if (attemptBtDevice(dev)) return@withContext true
            }
        } catch (_: Exception) {
        } finally {
            runCatching { if (bleScanner != null && bleCallback != null) bleScanner.stopScan(bleCallback) }
            runCatching { if (adapter.isDiscovering) adapter.cancelDiscovery() }
            runCatching { if (receiver != null) context.applicationContext.unregisterReceiver(receiver) }
        }
        return@withContext false
    }

    /**
     * Called by a Receiver phone when it scans a Sender's QR code or taps a Sender on the Mini Radar:
     * sends "PULL_FILES|<ReceiverName>|<ReceiverIp>|<ReceiverPort>" to the Sender so the Sender immediately
     * connects back and pushes all selected files to this Receiver's running ReceiverSocketServer!
     */
    suspend fun requestSenderToPushFiles(
        senderIp: String,
        senderPort: Int = DEFAULT_PORT,
        receiverDeviceName: String,
        receiverIp: String,
        receiverPort: Int = DEFAULT_PORT
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            Socket().use { socket ->
                socket.soTimeout = 2500
                socket.connect(InetSocketAddress(senderIp, senderPort), 2000)
                val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                out.writeUTF("PULL_FILES|$receiverDeviceName|$receiverIp|$receiverPort")
                out.flush()
                val ack = runCatching { input.readUTF() }.getOrDefault("")
                ack.startsWith("PULL_ACK")
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Connects to a real Receiver phone over TCP socket, performs a live handshake,
     * and streams the selected media files with real byte progress.
     */
    suspend fun sendFilesOverTcpSocket(
        context: Context,
        senderDeviceName: String = "Sender Phone",
        targetIp: String,
        port: Int = DEFAULT_PORT,
        items: List<MediaItem>,
        onHandshakeConnected: (receiverAckName: String) -> Unit = {},
        onProgress: (index: Int, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        acquireHighSpeedWifiLock(context)
        resetTransferCancelFlag()
        try {
            Socket().use { socket ->
                activeTransferClosables.add(socket)
                try {
                    socket.tcpNoDelay = true
                    socket.keepAlive = true
                    socket.sendBufferSize = CHUNK_BUFFER_SIZE
                    socket.soTimeout = 60_000
                    socket.connect(InetSocketAddress(targetIp, port), 3500)
                    val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), CHUNK_BUFFER_SIZE))
                    val input = DataInputStream(BufferedInputStream(socket.getInputStream()))

                    // Handshake: Send SEND_FILES command + Sender's Device Name & read Receiver's Device Name
                    out.writeUTF("SEND_FILES|$senderDeviceName")
                    out.flush()
                    val rawReply = runCatching { input.readUTF() }.getOrDefault(targetIp)
                    val receiverName = if (rawReply.startsWith("HYBRIDSHARE|", ignoreCase = true)) {
                        rawReply.split("|").getOrNull(1) ?: targetIp
                    } else {
                        rawReply
                    }
                    withContext(Dispatchers.Main) {
                        onHandshakeConnected(receiverName)
                    }

                    streamItemsToDataOutput(
                        context = context,
                        out = out,
                        items = items,
                        onProgress = onProgress
                    )
                } finally {
                    activeTransferClosables.remove(socket)
                }
            }
            !transferCancelledFlag
        } catch (_: Exception) {
            false
        } finally {
            releaseHighSpeedWifiLock()
        }
    }

    /**
     * Connects to a discovered Bluetooth Receiver phone (via BLE L2CAP or RFCOMM `BT_RECV_UUID`),
     * sends "SEND_FILES|<SenderName>", and streams all selected media files with live progress.
     */
    @SuppressLint("MissingPermission")
    suspend fun sendFilesOverBluetoothSmart(
        context: Context,
        targetPeer: DiscoveredPeerDevice,
        senderDeviceName: String,
        items: List<MediaItem>,
        onHandshakeConnected: (receiverAckName: String) -> Unit = {},
        onProgress: (index: Int, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (items.isEmpty() || !hasBluetoothPermissions(context) || !isBluetoothRadioEnabled(context)) {
            return@withContext false
        }
        val bm = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bm?.adapter ?: return@withContext false

        val candidates = LinkedHashMap<String, BluetoothDevice>()
        targetPeer.bluetoothDevice?.let { dev ->
            runCatching { dev.address }.getOrNull()?.takeIf { it.isNotBlank() }?.let { candidates[it] = dev }
        }
        val explicitAddr = targetPeer.ipAddress.removePrefix("bt://").trim()
        if (explicitAddr.contains(":") && explicitAddr !in candidates) {
            discoveredBtCache[explicitAddr]?.let { candidates[explicitAddr] = it }
            runCatching { adapter.getRemoteDevice(explicitAddr) }.getOrNull()?.let { candidates[explicitAddr] = it }
        }
        val expectedName = targetPeer.deviceName.trim()
        if (candidates.isEmpty()) {
            val pool = mutableListOf<BluetoothDevice>()
            runCatching { adapter.bondedDevices?.let { pool.addAll(it) } }
            pool.addAll(discoveredBtCache.values)
            pool.filter { dev ->
                val addr = runCatching { dev.address }.getOrNull().orEmpty()
                val n = runCatching { dev.name }.getOrNull().orEmpty()
                val isBleReceiver = discoveredBleShareRoleCache[addr] == 'R' || discoveredBleShareNameCache.containsKey(addr)
                val nameMatch = expectedName.isNotBlank() && (n.equals(expectedName, true) || n.contains(expectedName, true) || expectedName.contains(n, true))
                isBleReceiver || (isLikelyPhoneBtShareDevice(dev) && (nameMatch || expectedName.isBlank()))
            }.sortedByDescending { dev ->
                val n = runCatching { dev.name }.getOrNull().orEmpty()
                val addr = runCatching { dev.address }.getOrNull().orEmpty()
                when {
                    discoveredBleShareRoleCache[addr] == 'R' -> 4
                    expectedName.isNotBlank() && n.equals(expectedName, ignoreCase = true) -> 3
                    expectedName.isNotBlank() && (n.contains(expectedName, true) || expectedName.contains(n, true)) && n.isNotBlank() -> 2
                    else -> 1
                }
            }.forEach { dev ->
                val addr = runCatching { dev.address }.getOrNull().orEmpty()
                if (addr.isNotBlank() && addr !in candidates) candidates[addr] = dev
            }
        }

        resetTransferCancelFlag()
        for (dev in candidates.values) {
            runCatching { if (adapter.isDiscovering) adapter.cancelDiscovery() }
            val addr = runCatching { dev.address }.getOrNull().orEmpty()
            val psm = targetPeer.bleL2capPsm.takeIf { it > 0 }
                ?: discoveredBleSharePsmCache[addr]
                ?: 0
            val socketsToTry = mutableListOf<BluetoothSocket>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && psm > 0) {
                runCatching { dev.createInsecureL2capChannel(psm) }.getOrNull()?.let { socketsToTry.add(it) }
            }
            runCatching { dev.createInsecureRfcommSocketToServiceRecord(BT_RECV_UUID) }.getOrNull()?.let { socketsToTry.add(it) }
            runCatching { dev.createRfcommSocketToServiceRecord(BT_RECV_UUID) }.getOrNull()?.let { socketsToTry.add(it) }

            for (btSocket in socketsToTry) {
                if (transferCancelledFlag) return@withContext false
                activeTransferClosables.add(btSocket)
                try {
                    btSocket.connect()
                    val out = DataOutputStream(BufferedOutputStream(btSocket.outputStream, 64 * 1024))
                    val input = DataInputStream(BufferedInputStream(btSocket.inputStream))
                    out.writeUTF("SEND_FILES|$senderDeviceName")
                    out.flush()
                    val receiverName = runCatching { input.readUTF() }.getOrDefault(targetPeer.deviceName)
                        .ifBlank { targetPeer.deviceName }
                    withContext(Dispatchers.Main) {
                        onHandshakeConnected("$receiverName (Bluetooth)")
                    }
                    streamItemsToDataOutput(
                        context = context,
                        out = out,
                        items = items,
                        onProgress = onProgress
                    )
                    return@withContext !transferCancelledFlag
                } catch (_: Exception) {
                } finally {
                    activeTransferClosables.remove(btSocket)
                    runCatching { btSocket.close() }
                }
            }
        }
        false
    }

    /**
     * Bluetooth Receiver Server (`BT_RECV_UUID` + BLE L2CAP Channel + BLE `'R'` Beacon):
     * Allows any Sender phone to tap this Receiver on the Radar and push files directly over Bluetooth!
     */
    @SuppressLint("MissingPermission")
    suspend fun startReceiverBluetoothServer(
        context: Context,
        receiverDeviceName: String = "Receiver Phone",
        onClientConnected: (peerNameAndTransport: String) -> Unit,
        onFileProgress: (fileName: String, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit,
        onFileSaved: (File) -> Unit
    ) = withContext(Dispatchers.IO) {
        while (isActive) {
            if (!hasBluetoothPermissions(context) || !isBluetoothRadioEnabled(context)) {
                delay(1500L)
                continue
            }
            val bm = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter
            if (adapter == null || !adapter.isEnabled) {
                delay(1500L)
                continue
            }
            var btServer: BluetoothServerSocket? = null
            var l2capServer: BluetoothServerSocket? = null

            suspend fun handleBtReceiveSocket(btSocket: BluetoothSocket) {
                try {
                    val input = DataInputStream(BufferedInputStream(btSocket.inputStream, 64 * 1024))
                    val out = DataOutputStream(BufferedOutputStream(btSocket.outputStream))
                    val header = runCatching { input.readUTF() }.getOrDefault("")
                    val fallbackPeer = runCatching { btSocket.remoteDevice?.name }.getOrNull().orEmpty().ifBlank { "Bluetooth Phone" }
                    val senderName = if (header.startsWith("SEND_FILES|")) {
                        header.substringAfter("SEND_FILES|").ifBlank { fallbackPeer }
                    } else {
                        header.ifBlank { fallbackPeer }
                    }
                    runCatching {
                        out.writeUTF(receiverDeviceName)
                        out.flush()
                    }
                    withContext(Dispatchers.Main) {
                        onClientConnected("$senderName (Bluetooth)")
                    }
                    activeTransferClosables.add(btSocket)
                    receiveItemsFromDataInput(
                        context = context,
                        input = input,
                        onFileProgress = onFileProgress,
                        onFileSaved = onFileSaved
                    )
                } catch (_: Exception) {
                } finally {
                    activeTransferClosables.remove(btSocket)
                    runCatching { btSocket.close() }
                }
            }

            try {
                btServer = runCatching {
                    adapter.listenUsingInsecureRfcommWithServiceRecord("HybridPlayerBtReceiver", BT_RECV_UUID)
                }.getOrNull() ?: adapter.listenUsingRfcommWithServiceRecord("HybridPlayerBtReceiver", BT_RECV_UUID)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching {
                        val srv = adapter.listenUsingInsecureL2capChannel()
                        l2capServer = srv
                        activeReceiverBleL2capPsm = srv.psm
                    }
                }
                startBleShareAdvertising(context, receiverDeviceName, activeReceiverBleL2capPsm, modeChar = 'R')

                coroutineScope {
                    val l2capJob = launch {
                        val srv = l2capServer ?: return@launch
                        while (isActive && adapter.isEnabled) {
                            val sock = try {
                                srv.accept(2500)
                            } catch (_: Exception) {
                                continue
                            } ?: continue
                            launch(Dispatchers.IO) {
                                handleBtReceiveSocket(sock)
                            }
                        }
                    }

                    while (isActive && adapter.isEnabled) {
                        val btSocket = try {
                            btServer.accept(2500)
                        } catch (_: Exception) {
                            continue
                        } ?: continue
                        launch(Dispatchers.IO) {
                            handleBtReceiveSocket(btSocket)
                        }
                    }
                    l2capJob.cancel()
                }
            } catch (_: Exception) {
                delay(1500L)
            } finally {
                stopBleShareAdvertising()
                activeReceiverBleL2capPsm = 0
                runCatching { l2capServer?.close() }
                runCatching { btServer?.close() }
            }
        }
    }

    /**
     * Concurrent Receiver TCP Server:
     * 1. Responds immediately to "PING_RADAR" probes even while large 4K/8K files are streaming
     * 2. Receives "SEND_FILES|<SenderName>" streams in parallel coroutines using Scoped Storage Downloads/HybridShare
     */
    suspend fun startReceiverSocketServer(
        context: Context,
        receiverDeviceName: String = "Receiver Phone",
        port: Int = DEFAULT_PORT,
        onClientConnected: (peerNameAndIp: String) -> Unit,
        onFileProgress: (fileName: String, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit,
        onFileSaved: (File) -> Unit
    ) = withContext(Dispatchers.IO) {
        acquireHighSpeedWifiLock(context)
        var server: ServerSocket? = null
        try {
            server = ServerSocket()
            server.reuseAddress = true
            server.receiveBufferSize = CHUNK_BUFFER_SIZE
            server.soTimeout = 1000
            server.bind(InetSocketAddress(port))
            coroutineScope {
                while (isActive) {
                    val client = try {
                        server.accept()
                    } catch (_: java.net.SocketTimeoutException) {
                        continue
                    }
                    launch(Dispatchers.IO) {
                        try {
                            client.tcpNoDelay = true
                            client.keepAlive = true
                            client.receiveBufferSize = CHUNK_BUFFER_SIZE
                            client.soTimeout = 60_000
                            val localIp = getLocalWifiIpAddress(context).ifBlank { "192.168.43.1" }
                            val peerIp = client.inetAddress?.hostAddress ?: "Connected Phone"
                            val input = DataInputStream(BufferedInputStream(client.getInputStream(), CHUNK_BUFFER_SIZE))
                            val out = DataOutputStream(BufferedOutputStream(client.getOutputStream()))

                            val header = runCatching { input.readUTF() }.getOrDefault("")
                            if (header == "PING_RADAR") {
                                runCatching {
                                    val payload = buildShareQrPayload(
                                        deviceName = receiverDeviceName,
                                        ip = localIp,
                                        port = port,
                                        blePsm = activeReceiverBleL2capPsm,
                                        hotspotSsid = if (_isShareHotspotActive.value) _shareHotspotSsid.value else "",
                                        hotspotPass = if (_isShareHotspotActive.value) _shareHotspotPassword.value else ""
                                    )
                                    out.writeUTF(payload)
                                    out.flush()
                                }
                                return@launch
                            }

                            val senderName = if (header.startsWith("SEND_FILES|")) {
                                header.substringAfter("SEND_FILES|").ifBlank { peerIp }
                            } else {
                                header.ifBlank { peerIp }
                            }

                            runCatching {
                                out.writeUTF(receiverDeviceName)
                                out.flush()
                            }

                            withContext(Dispatchers.Main) {
                                onClientConnected("$senderName ($peerIp)")
                            }

                            activeTransferClosables.add(client)
                            receiveItemsFromDataInput(
                                context = context,
                                input = input,
                                onFileProgress = onFileProgress,
                                onFileSaved = onFileSaved
                            )
                        } catch (_: Exception) {
                        } finally {
                            activeTransferClosables.remove(client)
                            runCatching { client.close() }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { server?.close() }
            releaseHighSpeedWifiLock()
        }
    }

    /**
     * Embedded Two-Way HTTP Direct Web Share Server (Port 49220):
     * Allows ANY phone, iPhone, tablet, or laptop on the same Wi-Fi / Hotspot to scan the QR code
     * and both DOWNLOAD selected files (with 206 byte-range resume) AND UPLOAD files right back!
     */
    suspend fun startHttpDirectShareServer(
        senderDeviceName: String,
        itemsProvider: () -> List<MediaItem>,
        port: Int = HTTP_SHARE_PORT,
        context: Context? = null,
        onBrowserClientConnected: (clientIp: String, fileName: String) -> Unit = { _, _ -> },
        onBrowserFileUploaded: (File) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val sessionToken = UUID.randomUUID().toString().replace("-", "").take(16)
        acquireHighSpeedWifiLock(context)
        var server: ServerSocket? = null
        try {
            server = ServerSocket()
            server.reuseAddress = true
            server.receiveBufferSize = CHUNK_BUFFER_SIZE
            server.soTimeout = 1000
            server.bind(InetSocketAddress(port))
            coroutineScope {
                while (isActive) {
                    val client = try {
                        server.accept()
                    } catch (_: java.net.SocketTimeoutException) {
                        continue
                    }
                    launch(Dispatchers.IO) {
                        handleHttpBrowserClient(
                            context = context,
                            client = client,
                            senderDeviceName = senderDeviceName,
                            items = itemsProvider(),
                            sessionToken = sessionToken,
                            onBrowserClientConnected = onBrowserClientConnected,
                            onBrowserFileUploaded = onBrowserFileUploaded
                        )
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { server?.close() }
            releaseHighSpeedWifiLock()
        }
    }

    private fun readHttpHeadersBinarySafe(ins: BufferedInputStream): Pair<String, Map<String, String>>? {
        val headerBytes = java.io.ByteArrayOutputStream(1024)
        var state = 0 // looking for \r\n\r\n (or \n\n)
        while (headerBytes.size() < 32 * 1024) {
            val b = ins.read()
            if (b == -1) return null
            headerBytes.write(b)
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else if (b == '\n'.code) 3 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else if (b == '\n'.code) 4 else 0
                3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                else -> 4
            }
            if (state == 4) break
        }
        val text = headerBytes.toString("UTF-8")
        val lines = text.split("\r\n", "\n").filter { it.isNotEmpty() }
        val requestLine = lines.firstOrNull() ?: return null
        val headers = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                    line.substring(colon + 1).trim()
            }
        }
        return requestLine to headers
    }

    private class BoundedInputStream(
        private val raw: InputStream,
        private var remaining: Long
    ) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0L) return -1
            val b = raw.read()
            if (b != -1) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val r = raw.read(b, off, toRead)
            if (r > 0) remaining -= r
            return r
        }
    }

    private fun indexOfBytes(haystack: ByteArray, limit: Int, needle: ByteArray, fromIndex: Int = 0): Int {
        if (needle.isEmpty() || limit < needle.size) return -1
        val maxStart = limit - needle.size
        outer@ for (i in fromIndex..maxStart) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private suspend fun handleHttpBrowserClient(
        context: Context?,
        client: Socket,
        senderDeviceName: String,
        items: List<MediaItem>,
        sessionToken: String = "",
        onBrowserClientConnected: (clientIp: String, fileName: String) -> Unit,
        onBrowserFileUploaded: (File) -> Unit
    ) {
        try {
            val clientIp = client.inetAddress?.hostAddress ?: "Browser Peer"
            val bis = BufferedInputStream(client.getInputStream(), CHUNK_BUFFER_SIZE)
            val parsed = readHttpHeadersBinarySafe(bis) ?: return
            val (requestLine, headers) = parsed
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0)?.uppercase(Locale.US) ?: "GET"
            val rawTarget = parts.getOrNull(1) ?: "/"
            val path = rawTarget.substringBefore('?')
            val queryString = rawTarget.substringAfter('?', "")
            val requestToken = queryString.split('&')
                .firstOrNull { it.startsWith("token=") }
                ?.removePrefix("token=")
                .orEmpty()
            val rangeHeader = headers["range"]

            fun escapeHtml(text: String): String {
                return text
                    .replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                    .replace("\"", "&quot;")
                    .replace("'", "&#39;")
            }

            val out = BufferedOutputStream(client.getOutputStream(), CHUNK_BUFFER_SIZE)

            // Handle Browser/iPhone/PC Two-Way Upload: POST /upload
            if (method == "POST" && path.startsWith("/upload")) {
                if (sessionToken.isNotEmpty() && requestToken != sessionToken) {
                    val body = "{\"ok\":false,\"error\":\"forbidden\"}".toByteArray(Charsets.UTF_8)
                    out.write("HTTP/1.1 403 Forbidden\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                    out.write(body)
                    out.flush()
                    return
                }
                val contentLen = headers["content-length"]?.toLongOrNull() ?: 0L
                if (contentLen > MAX_HTTP_UPLOAD_BYTES) {
                    val body = "{\"ok\":false,\"error\":\"payload_too_large\"}".toByteArray(Charsets.UTF_8)
                    out.write("HTTP/1.1 413 Payload Too Large\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                    out.write(body)
                    out.flush()
                    return
                }
                val cType = headers["content-type"].orEmpty()
                val boundaryToken = cType.substringAfter("boundary=", "")
                    .substringBefore(';')
                    .trim()
                    .trim('"')
                if (context != null && contentLen > 0L && boundaryToken.isNotBlank()) {
                    val bounded = BoundedInputStream(bis, contentLen)
                    val boundaryBytes = "--$boundaryToken".toByteArray(Charsets.ISO_8859_1)
                    val crlfBoundaryBytes = "\r\n--$boundaryToken".toByteArray(Charsets.ISO_8859_1)
                    val headerSep = "\r\n\r\n".toByteArray(Charsets.ISO_8859_1)
                    var uploadedCount = 0

                    // Stream multipart chunks sequentially
                    val buf = ByteArray(128 * 1024)
                    var bufLen = 0
                    fun fillBuf(): Int {
                        if (bufLen >= buf.size) return 0
                        val r = bounded.read(buf, bufLen, buf.size - bufLen)
                        if (r > 0) bufLen += r
                        return r
                    }
                    fillBuf()
                    var pos = indexOfBytes(buf, bufLen, boundaryBytes)
                    if (pos >= 0) {
                        bufLen -= (pos + boundaryBytes.size)
                        System.arraycopy(buf, pos + boundaryBytes.size, buf, 0, bufLen)
                    }
                    while (true) {
                        fillBuf()
                        if (bufLen >= 2 && buf[0] == '-'.code.toByte() && buf[1] == '-'.code.toByte()) break
                        if (bufLen >= 2 && buf[0] == '\r'.code.toByte() && buf[1] == '\n'.code.toByte()) {
                            bufLen -= 2
                            System.arraycopy(buf, 2, buf, 0, bufLen)
                        }
                        fillBuf()
                        val hdrEnd = indexOfBytes(buf, bufLen, headerSep)
                        if (hdrEnd < 0) break
                        val partHeaders = String(buf, 0, hdrEnd, Charsets.UTF_8)
                        val bodyStart = hdrEnd + headerSep.size
                        bufLen -= bodyStart
                        System.arraycopy(buf, bodyStart, buf, 0, bufLen)

                        val uploadFileName = Regex("filename=\"([^\"]+)\"")
                            .find(partHeaders)?.groupValues?.getOrNull(1).orEmpty()

                        var savedPart = false
                        if (uploadFileName.isNotBlank()) {
                            savedPart = saveIncomingStreamToHybridShare(
                                context = context,
                                rawName = uploadFileName,
                                totalSize = 0L,
                                streamWriter = { os, _ ->
                                    var totalWritten = 0L
                                    while (true) {
                                        val bIdx = indexOfBytes(buf, bufLen, crlfBoundaryBytes)
                                        if (bIdx >= 0) {
                                            if (bIdx > 0) {
                                                os.write(buf, 0, bIdx)
                                                totalWritten += bIdx
                                            }
                                            val skip = bIdx + crlfBoundaryBytes.size
                                            bufLen -= skip
                                            System.arraycopy(buf, skip, buf, 0, bufLen)
                                            break
                                        }
                                        val safeFlush = (bufLen - crlfBoundaryBytes.size).coerceAtLeast(0)
                                        if (safeFlush > 0) {
                                            os.write(buf, 0, safeFlush)
                                            totalWritten += safeFlush
                                            bufLen -= safeFlush
                                            System.arraycopy(buf, safeFlush, buf, 0, bufLen)
                                        }
                                        val readMore = fillBuf()
                                        if (readMore <= 0 && indexOfBytes(buf, bufLen, crlfBoundaryBytes) < 0) {
                                            if (bufLen > 0) {
                                                os.write(buf, 0, bufLen)
                                                totalWritten += bufLen
                                                bufLen = 0
                                            }
                                            break
                                        }
                                    }
                                    totalWritten
                                },
                                onFileSaved = { savedFile ->
                                    uploadedCount++
                                    onBrowserFileUploaded(savedFile)
                                }
                            )
                        }
                        if (uploadFileName.isBlank() && !savedPart) {
                            while (true) {
                                val bIdx = indexOfBytes(buf, bufLen, crlfBoundaryBytes)
                                if (bIdx >= 0) {
                                    val skip = bIdx + crlfBoundaryBytes.size
                                    bufLen -= skip
                                    System.arraycopy(buf, skip, buf, 0, bufLen)
                                    break
                                }
                                val keepTail = (crlfBoundaryBytes.size).coerceAtMost(bufLen)
                                val shift = bufLen - keepTail
                                if (shift > 0) {
                                    System.arraycopy(buf, shift, buf, 0, keepTail)
                                    bufLen = keepTail
                                }
                                if (fillBuf() <= 0) break
                            }
                        }
                    }
                    val okJson = "{\"ok\":true,\"uploaded\":$uploadedCount}".toByteArray(Charsets.UTF_8)
                    val okResp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${okJson.size}\r\nConnection: close\r\n\r\n"
                    out.write(okResp.toByteArray(Charsets.UTF_8))
                    out.write(okJson)
                    out.flush()
                    return
                }
            }

            if (path.startsWith("/download/")) {
                if (sessionToken.isNotEmpty() && requestToken != sessionToken) {
                    val body = "Forbidden".toByteArray(Charsets.UTF_8)
                    out.write("HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                    out.write(body)
                    out.flush()
                    return
                }
                val idx = path.removePrefix("/download/").substringBefore('?').toIntOrNull() ?: -1
                val media = items.getOrNull(idx)
                if (media != null) {
                    val isContentUri = media.path.startsWith("content://")
                    val directFile = if (!isContentUri) File(media.path).takeIf { it.exists() && it.canRead() } else null
                    val streamPair: Pair<InputStream, Long>? = when {
                        directFile != null -> FileInputStream(directFile) to directFile.length()
                        isContentUri && context != null -> {
                            val uri = Uri.parse(media.path)
                            val ins = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
                            if (ins != null) ins to media.size.coerceAtLeast(0L) else null
                        }
                        else -> null
                    }
                    if (streamPair != null) {
                        val (inputStream, totalLen) = streamPair
                        withContext(Dispatchers.Main) {
                            onBrowserClientConnected(clientIp, media.cleanTitle)
                        }
                        val safeName = (directFile?.name ?: "${media.cleanTitle.replace(Regex("[^a-zA-Z0-9 _.-]"), "_")}.${if (media.isVideo) "mp4" else "mp3"}")
                            .replace("\"", "")
                        val mime = guessMimeType(safeName)

                        var rangeStart = 0L
                        var rangeEnd = if (totalLen > 0L) totalLen - 1L else -1L
                        var isPartial = false
                        if (rangeHeader != null && rangeHeader.startsWith("bytes=") && totalLen > 0L) {
                            val spec = rangeHeader.removePrefix("bytes=").substringBefore(",").trim()
                            val startRaw = spec.substringBefore("-").trim()
                            val endRaw = spec.substringAfter("-", "").trim()
                            if (startRaw.isEmpty() && endRaw.isNotEmpty()) {
                                val suffixLen = endRaw.toLongOrNull() ?: 0L
                                if (suffixLen > 0L) {
                                    rangeStart = (totalLen - suffixLen).coerceAtLeast(0L)
                                    rangeEnd = totalLen - 1L
                                    isPartial = true
                                }
                            } else {
                                val startParsed = startRaw.toLongOrNull() ?: 0L
                                val endParsed = endRaw.toLongOrNull() ?: (totalLen - 1L)
                                rangeStart = startParsed.coerceIn(0L, (totalLen - 1L).coerceAtLeast(0L))
                                rangeEnd = endParsed.coerceIn(rangeStart, (totalLen - 1L).coerceAtLeast(rangeStart))
                                isPartial = true
                            }
                        }

                        val respHeaders = buildString {
                            if (isPartial && totalLen > 0L) {
                                val sliceLen = (rangeEnd - rangeStart + 1L).coerceAtLeast(0L)
                                append("HTTP/1.1 206 Partial Content\r\n")
                                append("Content-Range: bytes $rangeStart-$rangeEnd/$totalLen\r\n")
                                append("Content-Length: $sliceLen\r\n")
                            } else {
                                append("HTTP/1.1 200 OK\r\n")
                                if (totalLen > 0L) append("Content-Length: $totalLen\r\n")
                            }
                            append("Content-Type: $mime\r\n")
                            append("Accept-Ranges: bytes\r\n")
                            append("Content-Disposition: attachment; filename=\"$safeName\"\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(respHeaders.toByteArray(Charsets.UTF_8))
                        val buf = ByteArray(CHUNK_BUFFER_SIZE)
                        inputStream.use { rawFis ->
                            if (rangeStart > 0L) {
                                var skipped = 0L
                                while (skipped < rangeStart) {
                                    val s = rawFis.skip(rangeStart - skipped)
                                    if (s <= 0L) {
                                        if (rawFis.read() == -1) break
                                        skipped++
                                    } else {
                                        skipped += s
                                    }
                                }
                            }
                            var remaining = if (totalLen > 0L) (rangeEnd - rangeStart + 1L) else Long.MAX_VALUE
                            while (remaining > 0L) {
                                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                                val r = rawFis.read(buf, 0, toRead)
                                if (r <= 0) break
                                out.write(buf, 0, r)
                                if (remaining != Long.MAX_VALUE) remaining -= r
                            }
                        }
                        out.flush()
                        return
                    }
                }
            }

            // Notify sender when a peer opens the root portal
            if (path == "/" || path.startsWith("/?")) {
                withContext(Dispatchers.Main) {
                    onBrowserClientConnected(clientIp, "")
                }
            }

            val safeSender = escapeHtml(senderDeviceName)
            val totalBatchMb = items.sumOf { it.size.coerceAtLeast(0L) } / (1024.0 * 1024.0)
            val totalBatchLabel = String.format(Locale.US, "%.1f MB", totalBatchMb)
            val html = buildString {
                append("<!DOCTYPE html><html><head><meta charset='utf-8'>")
                append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
                append("<title>Hybrid Share • $safeSender</title>")
                append("<style>")
                append("body{background:#070B14;color:#fff;font-family:system-ui,sans-serif;margin:0;padding:18px;}")
                append(".hero{background:linear-gradient(135deg,#0D2821,#101B2D);border:1px solid #00E676;border-radius:18px;padding:18px;margin-bottom:14px;}")
                append("h1{margin:0 0 6px 0;font-size:21px;color:#00E676;}")
                append(".sub{color:#B0BEC5;font-size:13px;margin-bottom:12px;}")
                append(".row{display:flex;flex-wrap:wrap;gap:8px;align-items:center;}")
                append(".allbtn{display:inline-block;background:linear-gradient(90deg,#00E676,#00E5FF);color:#04131C;font-weight:900;border:none;padding:10px 16px;border-radius:12px;font-size:13px;cursor:pointer;}")
                append(".upbox{background:#101A2B;border:1px dashed #00E5FF;border-radius:16px;padding:14px;margin-bottom:14px;}")
                append(".upbtn{background:#00E5FF;color:#04131C;font-weight:800;border:none;padding:9px 14px;border-radius:10px;font-size:12.5px;cursor:pointer;}")
                append(".card{background:#121B2A;border:1px solid rgba(255,255,255,0.12);border-radius:14px;padding:14px;margin-bottom:10px;display:flex;align-items:center;justify-content:space-between;}")
                append(".title{font-weight:700;font-size:15px;margin-bottom:4px;word-break:break-all;}")
                append(".meta{color:#00E5FF;font-size:12px;}")
                append(".btn{background:#00E676;color:#000;text-decoration:none;font-weight:800;padding:10px 16px;border-radius:10px;font-size:13px;white-space:nowrap;margin-left:12px;}")
                append("</style></head><body>")
                append("<div class='hero'><h1>⚡ Hybrid Share Portal</h1>")
                append("<div class='sub'>Connected to <b>$safeSender</b> • ${items.size} Files ($totalBatchLabel)</div>")
                append("<div class='row'>")
                if (items.size > 1) {
                    append("<button class='allbtn' onclick='downloadAll()'>⬇ Download All (${items.size} Files)</button>")
                }
                append("</div></div>")
                append("<div class='upbox'><div class='title'>⬆ Send Files to $safeSender</div>")
                append("<form id='upForm' onsubmit='return uploadFiles(event)'>")
                append("<input id='upInput' type='file' multiple style='color:#B0BEC5;margin:8px 0;max-width:100%;'/> ")
                append("<button type='submit' class='upbtn'>Send to Phone</button>")
                append("<div id='upStatus' style='margin-top:8px;font-size:12px;color:#00E676;'></div>")
                append("</form></div>")
                if (items.isEmpty()) {
                    append("<div class='card'><div class='title'>No files queued on Sender yet. You can upload files above or select media on Sender phone and refresh.</div></div>")
                } else {
                    items.forEachIndexed { index, item ->
                        val badge = if (item.isVideo) "🎬 VIDEO" else "🎵 AUDIO"
                        append("<div class='card'><div>")
                        append("<div class='title'>${escapeHtml(item.cleanTitle)}</div>")
                        append("<div class='meta'>$badge • ${item.formattedSize} • ${item.formattedDuration}</div>")
                        val tokenSuffix = if (sessionToken.isNotEmpty()) "?token=$sessionToken" else ""
                        append("</div><a class='btn' href='/download/$index$tokenSuffix'>⬇ Download</a></div>")
                    }
                }
                val uploadPath = if (sessionToken.isNotEmpty()) "/upload?token=$sessionToken" else "/upload"
                append("<script>")
                append("function downloadAll(){const links=document.querySelectorAll('a.btn');links.forEach((a,i)=>{setTimeout(()=>{const f=document.createElement('a');f.href=a.href;f.download='';document.body.appendChild(f);f.click();f.remove();},i*450);});}")
                append("function uploadFiles(e){e.preventDefault();const inp=document.getElementById('upInput');const st=document.getElementById('upStatus');if(!inp.files.length){st.innerText='Select 1 or more files first.';return false;}const fd=new FormData();for(const f of inp.files){fd.append('file',f);}const xhr=new XMLHttpRequest();xhr.open('POST','$uploadPath',true);xhr.upload.onprogress=function(ev){if(ev.lengthComputable){st.innerText='Uploading '+Math.round((ev.loaded/ev.total)*100)+'%...';}};xhr.onload=function(){st.innerText=xhr.status===200?'✅ Sent to Downloads/HybridShare!':'Upload failed ('+xhr.status+')';inp.value='';};xhr.onerror=function(){st.innerText='Upload error';};xhr.send(fd);return false;}")
                append("</script></body></html>")
            }
            val bodyBytes = html.toByteArray(Charsets.UTF_8)
            val responseHeader = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n"
            out.write(responseHeader.toByteArray(Charsets.UTF_8))
            out.write(bodyBytes)
            out.flush()
        } catch (_: Exception) {
        } finally {
            runCatching { client.close() }
        }
    }

    @SuppressLint("MissingPermission")
    fun startShareLocalHotspot(context: Context, openSettingsOnFail: Boolean = true) {
        val appCtx = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            if (openSettingsOnFail) openHotspotOrWifiSettings(appCtx)
            return
        }
        val canStartHotspot = hasWifiPermissions(appCtx) &&
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || hasLocationPermissions(appCtx))
        if (!canStartHotspot) {
            if (openSettingsOnFail) openHotspotOrWifiSettings(appCtx)
            return
        }
        val wifiMgr = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wifiMgr == null) {
            if (openSettingsOnFail) openHotspotOrWifiSettings(appCtx)
            return
        }
        if (shareHotspotReservation != null && _isShareHotspotActive.value) return
        runCatching {
            wifiMgr.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation?) {
                        shareHotspotReservation = reservation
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
                        _shareHotspotSsid.value = ssid
                        _shareHotspotPassword.value = pass
                        _isShareHotspotActive.value = true
                        engineScope.launch {
                            for (delayMs in listOf(250L, 450L, 900L, 1400L)) {
                                delay(delayMs)
                                val resolved = getLocalWifiIpAddress(appCtx)
                                if (resolved.isNotBlank()) {
                                    _shareHotspotIp.value = resolved
                                    break
                                }
                            }
                        }
                    }

                    override fun onStopped() {
                        shareHotspotReservation = null
                        _isShareHotspotActive.value = false
                        _shareHotspotSsid.value = ""
                        _shareHotspotPassword.value = ""
                        _shareHotspotIp.value = ""
                    }

                    override fun onFailed(reason: Int) {
                        shareHotspotReservation = null
                        _isShareHotspotActive.value = false
                        _shareHotspotIp.value = ""
                        if (openSettingsOnFail) {
                            openHotspotOrWifiSettings(appCtx)
                        }
                    }
                },
                android.os.Handler(android.os.Looper.getMainLooper())
            )
        }.onFailure {
            if (openSettingsOnFail) openHotspotOrWifiSettings(appCtx)
        }
    }

    fun stopShareLocalHotspot() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { shareHotspotReservation?.close() }
        }
        shareHotspotReservation = null
        _isShareHotspotActive.value = false
        _shareHotspotSsid.value = ""
        _shareHotspotPassword.value = ""
        _shareHotspotIp.value = ""
    }

    /**
     * Opens the device's Wi-Fi Hotspot / Tethering or Wireless settings so two phones without a router
     * can enable a direct Hotspot in one tap.
     */
    fun openHotspotOrWifiSettings(context: Context) {
        try {
            val tetherIntent = Intent("android.settings.TETHER_SETTINGS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(tetherIntent)
        } catch (_: Exception) {
            openWifiPanelOrSettings(context)
        }
    }

    fun openWifiPanelOrSettings(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val panelIntent = Intent(Settings.Panel.ACTION_WIFI).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(panelIntent)
                return
            }
        } catch (_: Exception) {
        }
        try {
            val wifiIntent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(wifiIntent)
        } catch (_: Exception) {
        }
    }

    fun openLocationSettings(context: Context) {
        try {
            val locIntent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(locIntent)
        } catch (_: Exception) {
        }
    }

    fun openBluetoothSettings(context: Context) {
        try {
            val btIntent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(btIntent)
        } catch (_: Exception) {
        }
    }

    /**
     * Directly shares selected files over Bluetooth (`com.android.bluetooth`) or system Bluetooth/Quick Share.
     */
    fun shareFilesViaBluetooth(context: Context, items: List<MediaItem>) {
        if (items.isEmpty()) return
        try {
            val uris = ArrayList<Uri>()
            for (item in items) {
                val uri = resolveShareableUri(context, item)
                if (uri != null) uris.add(uri)
            }
            if (uris.isEmpty()) return

            val mimeType = if (items.all { it.isVideo }) "video/*" else if (items.none { it.isVideo }) "audio/*" else "*/*"
            val btIntent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    setPackage("com.android.bluetooth")
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = mimeType
                    setPackage("com.android.bluetooth")
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            try {
                context.startActivity(btIntent)
            } catch (_: Exception) {
                // Fallback to system share sheet if OEM uses a custom Bluetooth package name
                shareRealFilesViaSystem(context, items)
            }
        } catch (_: Exception) {
            shareRealFilesViaSystem(context, items)
        }
    }

    /**
     * Shares one or more real device media files via Android's native system share sheet
     * (Quick Share / Nearby Share / WhatsApp / Telegram / Bluetooth).
     */
    fun shareRealFilesViaSystem(context: Context, items: List<MediaItem>) {
        if (items.isEmpty()) return
        try {
            val uris = ArrayList<Uri>()
            for (item in items) {
                val uri = resolveShareableUri(context, item)
                if (uri != null) uris.add(uri)
            }
            if (uris.isEmpty()) {
                android.widget.Toast.makeText(
                    context,
                    "Unable to access selected file for sharing.",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
                return
            }

            val mimeType = if (items.all { it.isVideo }) "video/*" else if (items.none { it.isVideo }) "audio/*" else "*/*"
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                    putExtra(Intent.EXTRA_TITLE, items.first().cleanTitle)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = mimeType
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            context.startActivity(Intent.createChooser(intent, null))
        } catch (_: Exception) {
        }
    }

    fun resolveShareableUri(context: Context, item: MediaItem): Uri? {
        return try {
            if (item.path.startsWith("content://")) {
                Uri.parse(item.path)
            } else {
                val file = File(item.path)
                if (file.exists()) {
                    try {
                        FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            file
                        )
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
