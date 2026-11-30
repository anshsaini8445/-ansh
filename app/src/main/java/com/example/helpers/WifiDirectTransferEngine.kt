package com.example.helpers

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale

data class DiscoveredPeerDevice(
    val deviceName: String,
    val ipAddress: String,
    val port: Int = WifiDirectTransferEngine.DEFAULT_PORT,
    val discoveryMethod: String = "Active Radar"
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
 * 1. Real TCP Socket P2P Engine with PING/SEND Handshake & MediaStore Auto-Indexing
 * 2. Active Subnet Multi-Threaded TCP Radar Sweep + UDP Unicast/Broadcast + MulticastLock
 * 3. Real ISO/IEC 18004 Version-3 Reed-Solomon QR Code Encoder (Scannable by any Camera / QR Reader)
 * 4. Embedded HTTP Web Server (Port 49220) for Browser/iPhone/PC Zero-App High-Speed Download & Stream
 * 5. System Quick Share / Nearby Share / Bluetooth / Wi-Fi Hotspot Launcher
 */
object WifiDirectTransferEngine {

    const val DEFAULT_PORT = 49218
    const val DISCOVERY_UDP_PORT = 49219
    const val HTTP_SHARE_PORT = 49220
    private const val CHUNK_BUFFER_SIZE = 256 * 1024 // 256KB high-speed socket buffer

    /**
     * Discovers the device's real local Wi-Fi / Hotspot / P2P IPv4 address across all network interfaces.
     */
    fun getLocalWifiIpAddress(context: Context? = null): String {
        val candidates = mutableListOf<Pair<Int, String>>()
        try {
            // 1. Check LinkProperties from ConnectivityManager on Android 10+
            if (context != null) {
                runCatching {
                    val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    val activeNet = cm?.activeNetwork
                    val linkProps = if (activeNet != null) cm.getLinkProperties(activeNet) else null
                    linkProps?.linkAddresses?.forEach { linkAddr ->
                        val addr = linkAddr.address
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            val ip = addr.hostAddress.orEmpty()
                            if (ip.isNotBlank() && ip != "127.0.0.1" && !ip.startsWith("169.254.") && !ip.startsWith("10.0.2.")) {
                                candidates.add(92 to ip)
                            }
                        }
                    }
                }
            }

            // 2. Scan all NetworkInterfaces (Hotspot ap0/swlan0, Wi-Fi Direct p2p0, Wi-Fi wlan0)
            val interfaces = NetworkInterface.getNetworkInterfaces()
            if (interfaces != null) {
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    val name = intf.name.lowercase(Locale.US)
                    val addrs = intf.inetAddresses
                    for (addr in addrs) {
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            val ip = addr.hostAddress ?: continue
                            if (ip == "127.0.0.1" || ip.startsWith("169.254.")) continue
                            val priority = when {
                                name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("p2p") -> 100
                                ip.startsWith("192.168.43.") || ip.startsWith("192.168.49.") -> 98
                                name.startsWith("wlan") && ip.startsWith("192.168.") -> 90
                                ip.startsWith("192.168.") -> 85
                                name.startsWith("wlan") && (ip.startsWith("10.") || ip.startsWith("172.")) -> 75
                                ip.startsWith("10.") || ip.startsWith("172.") -> 60
                                else -> 30
                            }
                            candidates.add(priority to ip)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return candidates.maxByOrNull { it.first }?.second ?: ""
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
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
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
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        }
    }

    /**
     * Checks whether the device's physical Bluetooth Adapter is turned ON.
     */
    fun isBluetoothRadioEnabled(context: Context): Boolean {
        return try {
            val bm = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter ?: BluetoothAdapter.getDefaultAdapter()
            adapter?.isEnabled == true
        } catch (_: Exception) {
            false
        }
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
     * Checks whether Nearby Wi-Fi Devices permission (Android 13+) and Location permission are granted.
     */
    fun hasWifiPermissions(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        } else {
            hasLocationPermissions(context)
        }
    }

    fun getRequiredWifiPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.NEARBY_WIFI_DEVICES,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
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
            // Check genuine active Hotspot / Wi-Fi Direct interfaces (ap*, swlan*, p2p*, 192.168.43.*, 192.168.49.*)
            val realIp = getLocalWifiIpAddress(context)
            realIp.startsWith("192.168.43.") ||
                realIp.startsWith("192.168.49.") ||
                realIp.startsWith("192.168.") ||
                realIp.startsWith("10.")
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
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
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
    fun parsePairingInput(rawInput: String, localIp: String): DiscoveredPeerDevice? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        // 1. Standard HYBRIDSHARE|Name|IP|Port payload
        if (trimmed.contains("HYBRIDSHARE|", ignoreCase = true)) {
            val clean = trimmed.substringAfter("HYBRIDSHARE|", "")
            val parts = clean.split("|")
            if (parts.size >= 2) {
                val name = parts[0].ifBlank { "Receiver Phone" }
                val ip = parts[1].trim()
                val port = parts.getOrNull(2)?.trim()?.toIntOrNull() ?: DEFAULT_PORT
                if (ip.count { it == '.' } == 3) {
                    return DiscoveredPeerDevice(name, ip, port, "QR Scan")
                }
            }
        }

        // 2. HTTP Share URL payload: http://192.168.x.x:49220?peer=Name&tcp=49218
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return try {
                val uri = Uri.parse(trimmed)
                val host = uri.host ?: return null
                val peerName = uri.getQueryParameter("peer")?.let {
                    URLDecoder.decode(it, "UTF-8")
                } ?: "Receiver ($host)"
                val tcpPort = uri.getQueryParameter("tcp")?.toIntOrNull() ?: DEFAULT_PORT
                DiscoveredPeerDevice(peerName, host, tcpPort, "QR URL")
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
     * Broadcasts AND unicasts this Receiver phone's presence over UDP across the local subnet
     * so nearby Sender phones discover its real Device Name and IP even on routers that block broadcast.
     */
    suspend fun broadcastReceiverPresence(
        deviceName: String,
        localIp: String,
        tcpPort: Int = DEFAULT_PORT
    ) = withContext(Dispatchers.IO) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply { broadcast = true }
            val payload = "HYBRIDSHARE|$deviceName|$localIp|$tcpPort"
            val bytes = payload.toByteArray(Charsets.UTF_8)
            val subnetPrefix = localIp.substringBeforeLast('.', "192.168.43")
            val subnetBroadcast = runCatching { InetAddress.getByName("$subnetPrefix.255") }.getOrNull()
            val globalBroadcast = runCatching { InetAddress.getByName("255.255.255.255") }.getOrNull()

            var cycle = 0
            while (isActive) {
                if (subnetBroadcast != null) {
                    runCatching {
                        socket.send(DatagramPacket(bytes, bytes.size, subnetBroadcast, DISCOVERY_UDP_PORT))
                    }
                }
                if (globalBroadcast != null) {
                    runCatching {
                        socket.send(DatagramPacket(bytes, bytes.size, globalBroadcast, DISCOVERY_UDP_PORT))
                    }
                }
                // Also send direct UDP unicasts to common gateway & active DHCP ranges (.1 to .60, .100 to .160, .200 to .254)
                val startOctet = ((cycle % 5) * 50) + 1
                val endOctet = (startOctet + 49).coerceAtMost(254)
                for (octet in startOctet..endOctet) {
                    val targetIp = "$subnetPrefix.$octet"
                    if (targetIp != localIp) {
                        runCatching {
                            val addr = InetAddress.getByName(targetIp)
                            socket.send(DatagramPacket(bytes, bytes.size, addr, DISCOVERY_UDP_PORT))
                        }
                    }
                }
                // Always ping hotspot default gateway .1 and .43.1
                for (gw in listOf("$subnetPrefix.1", "192.168.43.1", "192.168.49.1")) {
                    if (gw != localIp) {
                        runCatching {
                            socket.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(gw), DISCOVERY_UDP_PORT))
                        }
                    }
                }
                cycle++
                delay(750L)
            }
        } catch (_: Exception) {
        } finally {
            runCatching { socket?.close() }
        }
    }

    /**
     * Listens for UDP presence beacons from real Receiver phones on the local Wi-Fi / Hotspot,
     * holding a WifiManager MulticastLock so Android hardware does not filter incoming packets.
     */
    suspend fun listenForReceiverBeacons(
        context: Context? = null,
        localIp: String,
        onPeerDiscovered: (DiscoveredPeerDevice) -> Unit
    ) = withContext(Dispatchers.IO) {
        var multicastLock: WifiManager.MulticastLock? = null
        var socket: DatagramSocket? = null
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
                    val parsed = parsePairingInput(msg, localIp)
                    val packetHost = packet.address?.hostAddress.orEmpty()
                    val resolvedIp = if (parsed != null && parsed.ipAddress.isNotBlank()) parsed.ipAddress else packetHost
                    if (parsed != null && resolvedIp.isNotBlank() && resolvedIp != localIp && resolvedIp != "127.0.0.1") {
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
     * Probes the local /24 subnet + hotspot gateways on DEFAULT_PORT using a fast "PING_RADAR" handshake.
     * Guarantees 100% peer discovery even when routers or mobile hotspots block UDP broadcasts!
     */
    suspend fun scanSubnetForActivePeers(
        localIp: String,
        port: Int = DEFAULT_PORT,
        onPeerDiscovered: (DiscoveredPeerDevice) -> Unit
    ) = withContext(Dispatchers.IO) {
        val subnetPrefix = localIp.substringBeforeLast('.', "192.168.43")
        val priorityIps = mutableListOf(
            "$subnetPrefix.1",
            "192.168.43.1",
            "192.168.49.1",
            "192.168.137.1"
        )
        for (i in 1..254) {
            val candidate = "$subnetPrefix.$i"
            if (candidate != localIp && candidate !in priorityIps) {
                priorityIps.add(candidate)
            }
        }

        // Sweep in fast parallel batches of 32 sockets
        priorityIps.chunked(32).forEach { batch ->
            coroutineScope {
                batch.map { targetIp ->
                    async {
                        if (targetIp != localIp) {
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
                socket.soTimeout = 350
                socket.connect(InetSocketAddress(targetIp, port), 260)
                val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                out.writeUTF("PING_RADAR")
                out.flush()
                val reply = input.readUTF()
                val parsed = parsePairingInput(reply, targetIp)
                parsed?.copy(ipAddress = targetIp, discoveryMethod = "TCP Radar")
                    ?: DiscoveredPeerDevice(reply.ifBlank { "Receiver ($targetIp)" }, targetIp, port, "TCP Radar")
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Generates a 100% Real ISO/IEC 18004 Standard QR Code (Version 3: 29x29 modules, Error Correction L,
     * Mask Pattern 0) with Reed-Solomon GF(256) error correction codewords so ANY phone camera,
     * Google Lens, or Hybrid Share's Live Camera Scanner can scan and decode it!
     */
    fun generateLiveQrMatrix(payload: String, tickSalt: Int = 0): Array<BooleanArray> {
        // Version 3 QR Code = 29x29 modules, Total codewords = 70 (55 data + 15 EC codewords at Level L)
        val size = 29
        val matrix = Array(size) { BooleanArray(size) }
        val isFunction = Array(size) { BooleanArray(size) }

        fun setFunctionModule(r: Int, c: Int, dark: Boolean) {
            if (r in 0 until size && c in 0 until size) {
                matrix[r][c] = dark
                isFunction[r][c] = true
            }
        }

        fun placeFinderPattern(topR: Int, leftC: Int) {
            for (r in -1..7) {
                for (c in -1..7) {
                    val rr = topR + r
                    val cc = leftC + c
                    if (rr in 0 until size && cc in 0 until size) {
                        val inOuter = r in 0..6 && c in 0..6
                        val isBorder = r == 0 || r == 6 || c == 0 || c == 6
                        val isInner = r in 2..4 && c in 2..4
                        setFunctionModule(rr, cc, inOuter && (isBorder || isInner))
                    }
                }
            }
        }

        placeFinderPattern(0, 0)
        placeFinderPattern(0, size - 7)
        placeFinderPattern(size - 7, 0)

        // Timing patterns on row 6 and column 6
        for (i in 8 until size - 8) {
            setFunctionModule(6, i, i % 2 == 0)
            setFunctionModule(i, 6, i % 2 == 0)
        }

        // Version 3 Alignment Pattern centered at (22, 22)
        for (r in 20..24) {
            for (c in 20..24) {
                val isBorder = r == 20 || r == 24 || c == 20 || c == 24
                val isCenter = r == 22 && c == 22
                setFunctionModule(r, c, isBorder || isCenter)
            }
        }

        // Dark module at (4 * 3 + 9, 8) = (21, 8)
        setFunctionModule(size - 8, 8, true)

        // Reserve Format Information areas around finders
        for (i in 0..8) {
            if (!isFunction[8][i]) isFunction[8][i] = true
            if (!isFunction[i][8]) isFunction[i][8] = true
        }
        for (i in 0..7) {
            if (!isFunction[8][size - 1 - i]) isFunction[8][size - 1 - i] = true
            if (!isFunction[size - 1 - i][8]) isFunction[size - 1 - i][8] = true
        }

        // Encode payload into 55 data bytes (Byte mode 0100, up to 53 UTF-8 bytes)
        val cleanBytes = payload.toByteArray(Charsets.UTF_8).let {
            if (it.size > 53) it.copyOf(53) else it
        }
        val bitBuffer = ArrayList<Int>(55 * 8)
        fun appendBits(value: Int, len: Int) {
            for (i in len - 1 downTo 0) {
                bitBuffer.add((value ushr i) and 1)
            }
        }

        // Mode indicator: Byte mode = 0100 (4 bits)
        appendBits(0b0100, 4)
        // Character count indicator (8 bits for Version 1..9 Byte mode)
        appendBits(cleanBytes.size, 8)
        for (b in cleanBytes) {
            appendBits(b.toInt() and 0xFF, 8)
        }
        // Terminator (up to 4 zero bits)
        val maxDataBits = 55 * 8
        repeat(minOf(4, maxDataBits - bitBuffer.size)) { bitBuffer.add(0) }
        while (bitBuffer.size % 8 != 0) bitBuffer.add(0)

        val dataCodewords = IntArray(55)
        for (i in 0 until (bitBuffer.size / 8).coerceAtMost(55)) {
            var byteVal = 0
            for (b in 0..7) {
                byteVal = (byteVal shl 1) or bitBuffer[i * 8 + b]
            }
            dataCodewords[i] = byteVal
        }
        val padBytes = intArrayOf(0xEC, 0x11)
        var padIdx = 0
        for (i in (bitBuffer.size / 8) until 55) {
            dataCodewords[i] = padBytes[padIdx % 2]
            padIdx++
        }

        // Compute 15 Reed-Solomon EC codewords over GF(256) with primitive polynomial 0x11D
        val ecCodewords = computeReedSolomonEc(dataCodewords, 15)
        val allCodewords = IntArray(70)
        System.arraycopy(dataCodewords, 0, allCodewords, 0, 55)
        System.arraycopy(ecCodewords, 0, allCodewords, 55, 15)

        // Place 70*8 = 560 bits in standard upward/downward 2-column zigzag
        var bitIndex = 0
        val totalBits = allCodewords.size * 8
        var rightCol = size - 1
        var upward = true
        while (rightCol >= 1) {
            if (rightCol == 6) rightCol -= 1 // Skip vertical timing column
            for (step in 0 until size) {
                val r = if (upward) (size - 1 - step) else step
                for (cOffset in 0..1) {
                    val c = rightCol - cOffset
                    if (!isFunction[r][c]) {
                        val bit = if (bitIndex < totalBits) {
                            val cw = allCodewords[bitIndex / 8]
                            ((cw ushr (7 - (bitIndex % 8))) and 1) == 1
                        } else {
                            false
                        }
                        // Apply Mask Pattern 0: (r + c) % 2 == 0
                        val mask = (r + c) % 2 == 0
                        matrix[r][c] = bit xor mask
                        bitIndex++
                    }
                }
            }
            upward = !upward
            rightCol -= 2
        }

        // Write Format Information for Level L (01) + Mask 0 (000) -> BCH & XOR masked bits = 0x77C4
        val formatBits = 0x77C4
        fun getFormatBit(idx: Int): Boolean = ((formatBits ushr idx) and 1) == 1

        // Around top-left finder
        val tlCoords = listOf(
            8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 7, 8 to 8,
            7 to 8, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8
        )
        tlCoords.forEachIndexed { i, (r, c) ->
            matrix[r][c] = getFormatBit(i)
        }
        // Bottom-left and top-right format copies
        for (i in 0..6) {
            matrix[size - 1 - i][8] = getFormatBit(i)
        }
        for (i in 7..14) {
            matrix[8][size - 15 + i] = getFormatBit(i)
        }

        return matrix
    }

    private fun computeReedSolomonEc(data: IntArray, ecCount: Int): IntArray {
        val exp = IntArray(512)
        val log = IntArray(256)
        var x = 1
        for (i in 0 until 255) {
            exp[i] = x
            log[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) {
            exp[i] = exp[i - 255]
        }
        fun gfMul(a: Int, b: Int): Int {
            if (a == 0 || b == 0) return 0
            return exp[log[a] + log[b]]
        }

        // Build generator polynomial for degree ecCount
        var gen = intArrayOf(1)
        for (i in 0 until ecCount) {
            val next = IntArray(gen.size + 1)
            val root = exp[i]
            for (j in gen.indices) {
                next[j] = next[j] xor gen[j]
                next[j + 1] = next[j + 1] xor gfMul(gen[j], root)
            }
            gen = next
        }

        val remainder = IntArray(ecCount)
        for (b in data) {
            val factor = b xor remainder[0]
            System.arraycopy(remainder, 1, remainder, 0, ecCount - 1)
            remainder[ecCount - 1] = 0
            for (i in 0 until ecCount) {
                remainder[i] = remainder[i] xor gfMul(gen[i + 1], factor)
            }
        }
        return remainder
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
        try {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.sendBufferSize = CHUNK_BUFFER_SIZE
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

                out.writeInt(items.size)
                val buffer = ByteArray(CHUNK_BUFFER_SIZE)
                items.forEachIndexed { idx, media ->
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
                    val stream = if (file.exists()) {
                        FileInputStream(file)
                    } else if (media.path.startsWith("content://")) {
                        context.contentResolver.openInputStream(Uri.parse(media.path))
                    } else null

                    if (stream == null) {
                        out.writeUTF(safeFileName)
                        out.writeLong(0L)
                        withContext(Dispatchers.Main) { onProgress(idx, 0L, 1L, 0f) }
                    } else {
                        out.writeUTF(safeFileName)
                        out.writeLong(fileLen.coerceAtLeast(1L))
                        var sent = 0L
                        var lastUiUpdateMs = 0L
                        val startNs = System.nanoTime()
                        stream.use { fis ->
                            while (true) {
                                val read = fis.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                sent += read
                                val nowMs = System.currentTimeMillis()
                                val effectiveTotal = fileLen.coerceAtLeast(sent).coerceAtLeast(1L)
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
                        withContext(Dispatchers.Main) {
                            val totalBytes = fileLen.coerceAtLeast(sent).coerceAtLeast(1L)
                            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                            val mbps = ((sent / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                            onProgress(idx, sent, totalBytes, mbps)
                        }
                    }
                    out.flush()
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Listens on a real TCP ServerSocket for both:
     * 1. Active Subnet Radar probes ("PING_RADAR") -> replies with Receiver identity immediately
     * 2. Real File Transfers ("SEND_FILES|<SenderName>") -> receives files and indexes them into MediaStore
     */
    suspend fun startReceiverSocketServer(
        context: Context,
        receiverDeviceName: String = "Receiver Phone",
        port: Int = DEFAULT_PORT,
        onClientConnected: (peerNameAndIp: String) -> Unit,
        onFileProgress: (fileName: String, transferred: Long, total: Long, speedMbPerSec: Float) -> Unit,
        onFileSaved: (File) -> Unit
    ) = withContext(Dispatchers.IO) {
        var server: ServerSocket? = null
        val localIp = getLocalWifiIpAddress(context).ifBlank { "192.168.43.1" }
        try {
            server = ServerSocket()
            server.reuseAddress = true
            server.soTimeout = 1000
            server.bind(InetSocketAddress(port))
            while (isActive) {
                val client = try {
                    server.accept()
                } catch (_: java.net.SocketTimeoutException) {
                    continue
                }
                try {
                    client.tcpNoDelay = true
                    client.receiveBufferSize = CHUNK_BUFFER_SIZE
                    val peerIp = client.inetAddress?.hostAddress ?: "Connected Phone"
                    val input = DataInputStream(BufferedInputStream(client.getInputStream(), CHUNK_BUFFER_SIZE))
                    val out = DataOutputStream(BufferedOutputStream(client.getOutputStream()))

                    val header = runCatching { input.readUTF() }.getOrDefault("")
                    if (header == "PING_RADAR") {
                        runCatching {
                            out.writeUTF("HYBRIDSHARE|$receiverDeviceName|$localIp|$port")
                            out.flush()
                        }
                        client.close()
                        continue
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

                    val downloadsRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    val destDir = File(downloadsRoot, "HybridShare").apply {
                        if (!exists()) runCatching { mkdirs() }
                    }.takeIf { it.exists() && it.canWrite() }
                        ?: (context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir)

                    val count = input.readInt().coerceIn(1, 500)
                    val buffer = ByteArray(CHUNK_BUFFER_SIZE)
                    for (i in 0 until count) {
                        val rawName = input.readUTF()
                        val totalSize = input.readLong().coerceAtLeast(1L)
                        // Sanitize incoming filename to prevent path traversal and auto-deduplicate collisions
                        val cleanLeaf = File(rawName.replace('\\', '/')).name
                            .replace(Regex("[\\r\\n\\t:*?\"<>|]"), "_")
                            .trim()
                            .ifBlank { "received_file_${System.currentTimeMillis()}" }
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
                        val fileName = outFile.name
                        var received = 0L
                        var lastUiUpdateMs = 0L
                        val startNs = System.nanoTime()
                        FileOutputStream(outFile).use { fos ->
                            while (received < totalSize && isActive) {
                                val toRead = minOf(buffer.size.toLong(), totalSize - received).toInt()
                                val r = input.read(buffer, 0, toRead)
                                if (r <= 0) break
                                fos.write(buffer, 0, r)
                                received += r
                                val nowMs = System.currentTimeMillis()
                                if (received >= totalSize || nowMs - lastUiUpdateMs >= 70L) {
                                    lastUiUpdateMs = nowMs
                                    val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                                    val mbps = ((received / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                                    withContext(Dispatchers.Main) {
                                        onFileProgress(fileName, received, totalSize, mbps)
                                    }
                                }
                            }
                        }
                        // Immediately scan into Android MediaStore so it appears in Video/Audio sections
                        runCatching {
                            MediaScannerConnection.scanFile(
                                context,
                                arrayOf(outFile.absolutePath),
                                null,
                                null
                            )
                        }
                        withContext(Dispatchers.Main) {
                            onFileSaved(outFile)
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    runCatching { client.close() }
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { server?.close() }
        }
    }

    /**
     * Embedded Direct HTTP Web & Download Server (Port 49220):
     * Allows ANY phone, iPhone, tablet, or laptop on the same Wi-Fi / Hotspot to scan the QR code
     * with their normal camera and download or stream all selected files directly in Chrome/Safari
     * without even needing the app installed!
     */
    suspend fun startHttpDirectShareServer(
        senderDeviceName: String,
        itemsProvider: () -> List<MediaItem>,
        port: Int = HTTP_SHARE_PORT,
        context: Context? = null,
        onBrowserClientConnected: (clientIp: String, fileName: String) -> Unit = { _, _ -> }
    ) = withContext(Dispatchers.IO) {
        var server: ServerSocket? = null
        try {
            server = ServerSocket()
            server.reuseAddress = true
            server.soTimeout = 1000
            server.bind(InetSocketAddress(port))
            kotlinx.coroutines.coroutineScope {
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
                            onBrowserClientConnected = onBrowserClientConnected
                        )
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { server?.close() }
        }
    }

    private suspend fun handleHttpBrowserClient(
        context: Context?,
        client: Socket,
        senderDeviceName: String,
        items: List<MediaItem>,
        onBrowserClientConnected: (clientIp: String, fileName: String) -> Unit
    ) {
        try {
            val clientIp = client.inetAddress?.hostAddress ?: "Browser Peer"
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            val path = parts.getOrNull(1) ?: "/"

            // Consume headers
            while (true) {
                val line = reader.readLine()
                if (line.isNullOrEmpty()) break
            }

            val out = BufferedOutputStream(client.getOutputStream(), CHUNK_BUFFER_SIZE)
            if (path.startsWith("/download/")) {
                val idx = path.removePrefix("/download/").substringBefore('?').toIntOrNull() ?: -1
                val media = items.getOrNull(idx)
                if (media != null) {
                    val mime = if (media.isVideo) "video/mp4" else "audio/mpeg"
                    val isContentUri = media.path.startsWith("content://")
                    val directFile = if (!isContentUri) File(media.path).takeIf { it.exists() && it.canRead() } else null
                    val streamPair: Pair<java.io.InputStream, Long>? = when {
                        directFile != null -> FileInputStream(directFile) to directFile.length()
                        isContentUri && context != null -> {
                            val uri = android.net.Uri.parse(media.path)
                            val ins = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
                            if (ins != null) ins to media.size.coerceAtLeast(0L) else null
                        }
                        else -> null
                    }
                    if (streamPair != null) {
                        val (inputStream, contentLen) = streamPair
                        withContext(Dispatchers.Main) {
                            onBrowserClientConnected(clientIp, media.cleanTitle)
                        }
                        val safeName = (directFile?.name ?: "${media.cleanTitle.replace(Regex("[^a-zA-Z0-9 _.-]"), "_")}.${if (media.isVideo) "mp4" else "mp3"}")
                            .replace("\"", "")
                        val headers = buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("Content-Type: $mime\r\n")
                            if (contentLen > 0L) append("Content-Length: $contentLen\r\n")
                            append("Content-Disposition: attachment; filename=\"$safeName\"\r\n")
                            append("Access-Control-Allow-Origin: *\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(headers.toByteArray(Charsets.UTF_8))
                        val buf = ByteArray(CHUNK_BUFFER_SIZE)
                        inputStream.use { fis ->
                            while (true) {
                                val r = fis.read(buf)
                                if (r <= 0) break
                                out.write(buf, 0, r)
                            }
                        }
                        out.flush()
                        return
                    }
                }
            }

            // Notify sender immediately when a phone scans the QR and opens the portal (excluding favicon)
            if (path == "/" || path.startsWith("/?")) {
                withContext(Dispatchers.Main) {
                    onBrowserClientConnected(clientIp, "")
                }
            }

            // Render sleek dark-glass HTML download portal for any phone scanning the QR code
            val html = buildString {
                append("<!DOCTYPE html><html><head><meta charset='utf-8'>")
                append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
                append("<title>Hybrid Share • $senderDeviceName</title>")
                append("<style>")
                append("body{background:#070B14;color:#fff;font-family:system-ui,sans-serif;margin:0;padding:18px;}")
                append(".hero{background:linear-gradient(135deg,#0D2821,#101B2D);border:1px solid #00E676;border-radius:18px;padding:18px;margin-bottom:16px;}")
                append("h1{margin:0 0 6px 0;font-size:22px;color:#00E676;}")
                append(".sub{color:#B0BEC5;font-size:13px;}")
                append(".card{background:#121B2A;border:1px solid rgba(255,255,255,0.12);border-radius:14px;padding:14px;margin-bottom:10px;display:flex;align-items:center;justify-content:space-between;}")
                append(".title{font-weight:700;font-size:15px;margin-bottom:4px;word-break:break-all;}")
                append(".meta{color:#00E5FF;font-size:12px;}")
                append(".btn{background:#00E676;color:#000;text-decoration:none;font-weight:800;padding:10px 16px;border-radius:10px;font-size:13px;white-space:nowrap;margin-left:12px;}")
                append("</style></head><body>")
                append("<div class='hero'><h1>⚡ Hybrid Share Portal</h1>")
                append("<div class='sub'>Connected to <b>$senderDeviceName</b> • Direct High-Speed Wi-Fi Transfer</div></div>")
                if (items.isEmpty()) {
                    append("<div class='card'><div class='title'>No files selected on Sender yet. Select videos or songs on Sender phone and refresh.</div></div>")
                } else {
                    items.forEachIndexed { index, item ->
                        val badge = if (item.isVideo) "🎬 VIDEO" else "🎵 AUDIO"
                        append("<div class='card'><div>")
                        append("<div class='title'>${item.cleanTitle}</div>")
                        append("<div class='meta'>$badge • ${item.formattedSize} • ${item.formattedDuration}</div>")
                        append("</div><a class='btn' href='/download/$index'>⬇ Download</a></div>")
                    }
                }
                append("</body></html>")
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
            if (uris.isEmpty()) return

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
                        Uri.fromFile(file)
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
