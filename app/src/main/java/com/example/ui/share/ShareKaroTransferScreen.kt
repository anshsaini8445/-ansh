package com.example.ui.share

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.data.model.MediaItem
import com.example.helpers.DiscoveredPeerDevice
import com.example.helpers.QrBarcodeDecoderHelper
import com.example.helpers.VoiceAndTtsSearchBarActions
import com.example.helpers.WifiDirectTransferEngine
import com.example.ui.components.GuaranteedAlbumArt
import com.example.ui.components.LiquidGlassBox
import com.example.ui.components.LiquidGlassIconOrb
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private enum class HybridShareStage {
    HOME_CHOICE,          // Clean entry screen: SEND & RECEIVE hero cards
    PERMISSION_GATE,      // Sequential 1-by-1 permission wizard that auto-hides each step & auto-advances
    SEND_MEDIA_PICKER,    // Step 1 of Send: Pick Videos & Songs
    SEND_CONNECT_RADAR,   // Step 2 of Send: Mini Compact Radar + Square QR Scanner (or Single Square Live QR)
    RECEIVE_LIVE_QR,      // Step 1 of Receive: Strictly ONE Single Square Live QR Code (Zero Radar, Zero 1D Barcode)
    CONNECTED_TRANSFER    // High-speed direct transfer progress + Direct Audio/Video deck
}

private data class SequentialSharePermStep(
    val key: String,
    val stepIndex: Int,
    val totalSteps: Int,
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val permissions: Array<String>
)

private data class TransferQueueEntry(
    val id: String,
    val title: String,
    val sizeText: String,
    val isVideo: Boolean,
    val progress: Float,
    val statusText: String
)

@Composable
fun ShareKaroTransferScreen(
    allMedia: List<MediaItem>,
    initialPreselectedItem: MediaItem? = null,
    onBackClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val isHindi = remember { Locale.getDefault().language == "hi" }
    val videosLabel = if (isHindi) "वीडियो" else "Videos"
    val musicLabel = if (isHindi) "ऑडियो" else "Songs"
    val accent = Color(0xFF00E5FF)
    val secondary = Color(0xFF00E676)
    val bluetoothBlue = Color(0xFF448AFF)
    val amberGold = Color(0xFFFFD54F)

    val videos = remember(allMedia) { allMedia.filter { it.isVideo } }
    val audios = remember(allMedia) { allMedia.filter { !it.isVideo } }

    var stage by remember {
        mutableStateOf(
            if (initialPreselectedItem != null) HybridShareStage.SEND_MEDIA_PICKER
            else HybridShareStage.HOME_CHOICE
        )
    }

    val selectedIds = remember {
        mutableStateListOf<String>().apply {
            if (initialPreselectedItem != null) add(initialPreselectedItem.id)
        }
    }
    var mediaPickerTab by remember {
        mutableIntStateOf(if (initialPreselectedItem != null && !initialPreselectedItem.isVideo) 1 else 0)
    }
    var mediaPickerSearch by remember { mutableStateOf("") }

    val localDeviceName = remember {
        "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
    }
    var localIpAddress by remember { mutableStateOf("192.168.43.1") }
    val localPairingCode = remember(localIpAddress) {
        localIpAddress.substringAfterLast('.', "1")
    }
    val transferPort = WifiDirectTransferEngine.DEFAULT_PORT
    val httpSharePort = WifiDirectTransferEngine.HTTP_SHARE_PORT

    val maxSharePhones = 5
    var connectedDeviceName by remember { mutableStateOf("") }
    val connectedPeersList = remember { mutableStateListOf<String>() }
    var showSuccessConnectBanner by remember { mutableStateOf(false) }
    var successConnectText by remember { mutableStateOf("") }
    // Mode in SEND_CONNECT_RADAR: 0 = Live Square QR (no radar!), 1 = Compact Radar & QR Scanner, 2 = Code / IP
    var connectMethodTab by remember { mutableIntStateOf(0) }
    var scannedCodeInput by remember { mutableStateOf("") }
    var isConnectingHandshake by remember { mutableStateOf(false) }
    var isScanningSubnet by remember { mutableStateOf(false) }
    var connectionErrorText by remember { mutableStateOf<String?>(null) }
    var opticalPatternDetectedCount by remember { mutableIntStateOf(0) }

    var isReceivingSession by remember { mutableStateOf(false) }
    var isHttpSharingSession by remember { mutableStateOf(false) }
    var showPermissionRecoveryDialog by remember { mutableStateOf(false) }
    var pendingTargetStageAfterPerm by remember { mutableStateOf<HybridShareStage?>(null) }

    LaunchedEffect(showSuccessConnectBanner, successConnectText) {
        if (showSuccessConnectBanner) {
            delay(4500L)
            showSuccessConnectBanner = false
        }
    }

    fun registerConnectedPeerAndCelebrate(peerLabel: String) {
        if (peerLabel.isNotBlank() && peerLabel !in connectedPeersList && connectedPeersList.size < maxSharePhones) {
            connectedPeersList.add(peerLabel)
        }
        connectedDeviceName = peerLabel
        showPermissionRecoveryDialog = false
        val count = connectedPeersList.size.coerceAtLeast(1)
        successConnectText = if (isHindi) {
            "सफलतापूर्वक कनेक्ट हो गया! ($count/$maxSharePhones फ़ोन)"
        } else {
            "Successfully Connected! ($count/$maxSharePhones Phones)"
        }
        showSuccessConnectBanner = true
        stage = HybridShareStage.CONNECTED_TRANSFER
    }

    // Keep receiver & HTTP sharing sessions alive across CONNECTED_TRANSFER so up to 5 phones keep transferring!
    LaunchedEffect(stage) {
        when (stage) {
            HybridShareStage.RECEIVE_LIVE_QR -> {
                isReceivingSession = true
                isHttpSharingSession = false
            }
            HybridShareStage.SEND_CONNECT_RADAR -> {
                isReceivingSession = false
                isHttpSharingSession = true
            }
            HybridShareStage.HOME_CHOICE,
            HybridShareStage.PERMISSION_GATE,
            HybridShareStage.SEND_MEDIA_PICKER -> {
                isReceivingSession = false
                isHttpSharingSession = false
            }
            HybridShareStage.CONNECTED_TRANSFER -> {
                // Preserve existing receiver or HTTP server session during live transfer!
            }
        }
    }

    // Stage-aware hardware Back navigation so pressing Back steps cleanly instead of exiting Share Hub
    BackHandler(enabled = stage != HybridShareStage.HOME_CHOICE) {
        when (stage) {
            HybridShareStage.PERMISSION_GATE -> {
                stage = if (pendingTargetStageAfterPerm == HybridShareStage.SEND_CONNECT_RADAR) {
                    HybridShareStage.SEND_MEDIA_PICKER
                } else {
                    HybridShareStage.HOME_CHOICE
                }
                pendingTargetStageAfterPerm = null
            }
            HybridShareStage.SEND_MEDIA_PICKER -> stage = HybridShareStage.HOME_CHOICE
            HybridShareStage.SEND_CONNECT_RADAR -> stage = HybridShareStage.SEND_MEDIA_PICKER
            HybridShareStage.RECEIVE_LIVE_QR -> {
                isReceivingSession = false
                stage = HybridShareStage.HOME_CHOICE
            }
            HybridShareStage.CONNECTED_TRANSFER -> {
                isReceivingSession = false
                stage = HybridShareStage.HOME_CHOICE
            }
            HybridShareStage.HOME_CHOICE -> onBackClick()
        }
    }

    // =========================================================================
    // LIVE 4-PILLAR PERMISSION & HARDWARE RADIO MONITOR
    // (Bluetooth + Wi-Fi/Nearby + Location/GPS + Camera)
    // Automatically detects when any permission or radio is turned OFF and requests it!
    // =========================================================================
    var hasBtPerm by remember { mutableStateOf(WifiDirectTransferEngine.hasBluetoothPermissions(context)) }
    var isBtRadioOn by remember { mutableStateOf(WifiDirectTransferEngine.isBluetoothRadioEnabled(context)) }

    var hasWifiPerm by remember { mutableStateOf(WifiDirectTransferEngine.hasWifiPermissions(context)) }
    var isWifiRadioOn by remember { mutableStateOf(false) }

    var hasLocationPerm by remember { mutableStateOf(WifiDirectTransferEngine.hasLocationPermissions(context)) }
    var isLocationServiceOn by remember { mutableStateOf(WifiDirectTransferEngine.isLocationServiceEnabled(context)) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    fun refreshAllPermissionsAndRadios() {
        hasBtPerm = WifiDirectTransferEngine.hasBluetoothPermissions(context)
        isBtRadioOn = WifiDirectTransferEngine.isBluetoothRadioEnabled(context)
        hasWifiPerm = WifiDirectTransferEngine.hasWifiPermissions(context)
        hasLocationPerm = WifiDirectTransferEngine.hasLocationPermissions(context)
        isLocationServiceOn = WifiDirectTransferEngine.isLocationServiceEnabled(context)
        hasCameraPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        scope.launch {
            val (wifiOn, latestIp) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val wOn = WifiDirectTransferEngine.isWifiOrHotspotEnabled(context)
                val ip = WifiDirectTransferEngine.getLocalWifiIpAddress(context)
                wOn to ip
            }
            isWifiRadioOn = wifiOn
            if (latestIp.isNotBlank()) {
                localIpAddress = latestIp
            }
        }
    }

    // System Bluetooth Turn-On Dialog Launcher
    val enableBluetoothLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshAllPermissionsAndRadios()
    }

    fun promptTurnOnBluetoothRadio() {
        try {
            val enableBtIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
            enableBluetoothLauncher.launch(enableBtIntent)
        } catch (_: Exception) {
            WifiDirectTransferEngine.openBluetoothSettings(context)
        }
    }

    // Sequential One-by-One Permission Wizard State (marks each answered step immediately so it NEVER hangs!)
    var pendingActionAfterPermissions by remember { mutableStateOf<(() -> Unit)?>(null) }
    var lastAutoPromptedStepKey by remember { mutableStateOf<String?>(null) }
    var activePromptingStepKey by remember { mutableStateOf<String?>(null) }
    val answeredPermStepKeys = remember { mutableStateListOf<String>() }
    // Sub-tab inside RECEIVE_LIVE_QR: 0 = Single Live Square QR Code (default, no radar!), 1 = Scan / Mini Radar
    var receiveSubTab by remember { mutableIntStateOf(0) }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        activePromptingStepKey?.let { key ->
            if (key !in answeredPermStepKeys) {
                answeredPermStepKeys.add(key)
            }
        }
        activePromptingStepKey = null
        refreshAllPermissionsAndRadios()
        val action = pendingActionAfterPermissions
        pendingActionAfterPermissions = null
        action?.invoke()
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if ("CAMERA_QR" !in answeredPermStepKeys) {
            answeredPermStepKeys.add("CAMERA_QR")
        }
        refreshAllPermissionsAndRadios()
        if (!granted) {
            Toast.makeText(
                context,
                if (isHindi) "QR स्कैनर के लिए कैमरा अनुमति आवश्यक है" else "Camera permission is required for Live QR Scanner",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // Re-check permissions & radio toggles every time user returns from Settings or system dialogs
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshAllPermissionsAndRadios()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Silent radio/IP refresh on entry
    LaunchedEffect(Unit) {
        refreshAllPermissionsAndRadios()
    }

    // Build the ordered list of sequential 1-by-1 permission steps for the target display.
    // As soon as a step is granted OR answered by the user, that step is immediately removed from this list!
    fun getMissingSequentialPermSteps(target: HybridShareStage): List<SequentialSharePermStep> {
        val raw = mutableListOf<Triple<String, Pair<ImageVector, Array<String>>, Pair<String, String>>>()

        val wifiPerms = WifiDirectTransferEngine.getRequiredWifiPermissions()
        if (!hasWifiPerm && wifiPerms.isNotEmpty() && "WIFI_NEARBY" !in answeredPermStepKeys) {
            raw.add(
                Triple(
                    "WIFI_NEARBY",
                    Icons.Default.Wifi to wifiPerms,
                    (if (isHindi) "नज़दीकी Wi-Fi डिवाइस अनुमति" else "Nearby Wi-Fi Devices Permission") to
                        (if (isHindi) "हाई-स्पीड डायरेक्ट ट्रांसफर के लिए अनुमति दें" else "Allow direct high-speed Wi-Fi connection")
                )
            )
        }

        val locPerms = WifiDirectTransferEngine.getRequiredLocationPermissions()
        if (!hasLocationPerm && locPerms.isNotEmpty() && "LOCATION_NEARBY" !in answeredPermStepKeys) {
            raw.add(
                Triple(
                    "LOCATION_NEARBY",
                    Icons.Default.LocationOn to locPerms,
                    (if (isHindi) "लोकेशन (पास के फ़ोन खोजने के लिए)" else "Location (Nearby Phone Discovery)") to
                        (if (isHindi) "पास के रिसीवर/सेंडर फ़ोन पकड़ने के लिए" else "Required by Android to discover nearby phones")
                )
            )
        }

        if (!hasCameraPermission && "CAMERA_QR" !in answeredPermStepKeys) {
            raw.add(
                Triple(
                    "CAMERA_QR",
                    Icons.Default.QrCodeScanner to arrayOf(Manifest.permission.CAMERA),
                    (if (isHindi) "कैमरा (लाइव QR स्कैनर)" else "Camera (Live Square QR Scanner)") to
                        (if (isHindi) "दूसरे फ़ोन का लाइव QR कोड स्कैन करने के लिए" else "To scan the other phone's single square QR code")
                )
            )
        }

        val total = raw.size.coerceAtLeast(1)
        return raw.mapIndexed { idx, item ->
            SequentialSharePermStep(
                key = item.first,
                stepIndex = idx + 1,
                totalSteps = total,
                icon = item.second.first,
                title = item.third.first,
                subtitle = item.third.second,
                permissions = item.second.second
            )
        }
    }

    fun finishPermissionGateAndOpenTarget() {
        val target = pendingTargetStageAfterPerm ?: HybridShareStage.RECEIVE_LIVE_QR
        pendingTargetStageAfterPerm = null
        lastAutoPromptedStepKey = null
        activePromptingStepKey = null
        if (target == HybridShareStage.SEND_CONNECT_RADAR) {
            // Always open directly on the Single Square Live QR Code first so the barcode is immediately visible!
            connectMethodTab = 0
        } else if (target == HybridShareStage.RECEIVE_LIVE_QR) {
            receiveSubTab = 0
        }
        stage = target
    }

    // AUTO-ADVANCE & AUTO-HIDE PERMISSION GATE:
    // The instant all sequential permissions for the target display are granted or answered, remove PERMISSION_GATE
    // and transition automatically to the next display!
    LaunchedEffect(
        stage,
        hasWifiPerm,
        hasLocationPerm,
        hasCameraPermission,
        answeredPermStepKeys.size,
        pendingTargetStageAfterPerm
    ) {
        if (stage == HybridShareStage.PERMISSION_GATE) {
            val target = pendingTargetStageAfterPerm ?: HybridShareStage.RECEIVE_LIVE_QR
            val remaining = getMissingSequentialPermSteps(target)
            if (remaining.isEmpty()) {
                finishPermissionGateAndOpenTarget()
            }
        }
    }

    // Periodic 2.0s live monitor on Dispatchers.IO so IP & radio toggles stay fresh
    LaunchedEffect(stage) {
        while (true) {
            refreshAllPermissionsAndRadios()
            delay(2000L)
        }
    }

    // Sequential 1-by-1 Permission Gate Entry:
    // If all required permissions for targetStage are already granted -> jumps immediately (0ms).
    // Otherwise opens PERMISSION_GATE which prompts one permission at a time, hides each as answered,
    // and auto-navigates to targetStage once complete!
    fun enterStageWithPermissionGate(targetStage: HybridShareStage) {
        refreshAllPermissionsAndRadios()
        answeredPermStepKeys.clear()
        val missingSteps = getMissingSequentialPermSteps(targetStage)
        if (missingSteps.isEmpty()) {
            if (targetStage == HybridShareStage.SEND_CONNECT_RADAR) {
                connectMethodTab = 0
            } else if (targetStage == HybridShareStage.RECEIVE_LIVE_QR) {
                receiveSubTab = 0
            }
            stage = targetStage
        } else {
            pendingTargetStageAfterPerm = targetStage
            lastAutoPromptedStepKey = null
            activePromptingStepKey = null
            stage = HybridShareStage.PERMISSION_GATE
        }
    }

    if (showPermissionRecoveryDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionRecoveryDialog = false },
            containerColor = Color(0xFF0F172A),
            title = {
                Text(
                    text = if (isHindi) "अनुमति आवश्यक (Permissions Needed)" else "Permissions Required for Hybrid Share",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = if (isHindi) {
                        "ऑफ़लाइन रडार, Wi-Fi Direct और ब्लूटूथ शेयर के लिए लोकेशन, नजदीकी Wi-Fi और ब्लूटूथ अनुमति चालू करना ज़रूरी है।"
                    } else {
                        "Location, Nearby Wi-Fi, and Bluetooth permissions are required for Offline Radar discovery and direct transfers. Open App Settings to enable them."
                    },
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPermissionRecoveryDialog = false
                        WifiDirectTransferEngine.openAppPermissionSettings(context)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black)
                ) {
                    Text(if (isHindi) "सेटिंग्स खोलें" else "Open App Settings", fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionRecoveryDialog = false }) {
                    Text(if (isHindi) "बंद करें" else "Cancel", color = Color.LightGray)
                }
            }
        )
    }

    // Live transfer telemetry
    var currentSpeedMbps by remember { mutableFloatStateOf(0f) }
    val transferItems = remember { mutableStateListOf<TransferQueueEntry>() }

    // Real discovered nearby phones on local Wi-Fi / Hotspot via UDP beacon + Active TCP Subnet Radar
    val discoveredPeers = remember { mutableStateListOf<DiscoveredPeerDevice>() }

    // Strictly ONE Unified Square Live QR Code Matrix (Zero 2nd QR, Zero Flat 1D Barcode!)
    val liveQrPayload = remember(localDeviceName, localIpAddress) {
        "HYBRIDSHARE|$localDeviceName|$localIpAddress|$transferPort"
    }
    val qrMatrix = remember(liveQrPayload) {
        WifiDirectTransferEngine.generateLiveQrMatrix(liveQrPayload, 0)
    }

    fun registerDiscoveredPeer(peer: DiscoveredPeerDevice) {
        if (peer.ipAddress.isBlank() || peer.ipAddress == localIpAddress || peer.ipAddress == "127.0.0.1") return
        val existingIdx = discoveredPeers.indexOfFirst { it.ipAddress == peer.ipAddress }
        if (existingIdx >= 0) {
            discoveredPeers[existingIdx] = peer
        } else {
            discoveredPeers.add(peer)
        }
    }

    fun triggerActiveSubnetRadarSweep() {
        if (isScanningSubnet) return
        isScanningSubnet = true
        scope.launch {
            val freshIp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                WifiDirectTransferEngine.getLocalWifiIpAddress(context)
            }
            if (freshIp.isNotBlank()) localIpAddress = freshIp
            WifiDirectTransferEngine.scanSubnetForActivePeers(
                localIp = localIpAddress,
                port = transferPort,
                context = context,
                onPeerDiscovered = { peer ->
                    registerDiscoveredPeer(peer)
                }
            )
            isScanningSubnet = false
        }
    }

    fun connectAndSendToRealPeer(peer: DiscoveredPeerDevice) {
        val chosenMedia = allMedia.filter { it.id in selectedIds }
        if (chosenMedia.isEmpty()) return
        if (isConnectingHandshake) return

        isConnectingHandshake = true
        connectionErrorText = null

        scope.launch {
            val preparedQueue = chosenMedia.map { item ->
                TransferQueueEntry(
                    id = item.id,
                    title = item.cleanTitle,
                    sizeText = item.formattedSize,
                    isVideo = item.isVideo,
                    progress = 0f,
                    statusText = "Waiting..."
                )
            }

            val success = WifiDirectTransferEngine.sendFilesOverTcpSocket(
                context = context,
                senderDeviceName = localDeviceName,
                targetIp = peer.ipAddress,
                port = peer.port,
                items = chosenMedia,
                onHandshakeConnected = { receiverAckName ->
                    isConnectingHandshake = false
                    transferItems.clear()
                    transferItems.addAll(preparedQueue)
                    registerConnectedPeerAndCelebrate("$receiverAckName (${peer.ipAddress})")
                    Toast.makeText(
                        context,
                        if (isHindi) "✅ सफलतापूर्वक कनेक्ट हो गया! ट्रांसफर शुरू..." else "✅ Successfully Connected! Transfer started...",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onProgress = { idx, transferred, total, speedMbps ->
                    val progress = if (total > 0L) (transferred.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 1f
                    currentSpeedMbps = speedMbps
                    if (idx in transferItems.indices) {
                        val old = transferItems[idx]
                        transferItems[idx] = old.copy(
                            progress = progress,
                            statusText = if (progress >= 1f) "Sent • 100%" else "Sending • ${(progress * 100).toInt()}%"
                        )
                    }
                }
            )

            isConnectingHandshake = false
            if (!success && stage != HybridShareStage.CONNECTED_TRANSFER) {
                connectionErrorText = if (isHindi) {
                    "दूसरे फ़ोन (${peer.ipAddress}) से कनेक्ट नहीं हो सका। सुनिश्चित करें कि दूसरे फ़ोन पर 'Receive' खुला है और दोनों एक ही Wi-Fi या Hotspot से जुड़े हैं।"
                } else {
                    "Could not connect to peer (${peer.ipAddress}). Ensure the other phone has 'Receive' open on the same Wi-Fi or Hotspot."
                }
            } else if (success) {
                currentSpeedMbps = 0f
            }
        }
    }

    // Allows a Receiver phone to initiate connection by scanning the Sender's QR code or tapping the Sender on the Receiver's Mini Radar!
    fun connectFromReceiverToSender(senderPeer: DiscoveredPeerDevice) {
        if (isConnectingHandshake) return
        isConnectingHandshake = true
        connectionErrorText = null
        scope.launch {
            val freshIp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                WifiDirectTransferEngine.getLocalWifiIpAddress(context)
            }
            if (freshIp.isNotBlank()) localIpAddress = freshIp
            val pulled = WifiDirectTransferEngine.requestSenderToPushFiles(
                senderIp = senderPeer.ipAddress,
                senderPort = senderPeer.port,
                receiverDeviceName = localDeviceName,
                receiverIp = localIpAddress,
                receiverPort = transferPort
            )
            isConnectingHandshake = false
            if (pulled) {
                Toast.makeText(
                    context,
                    if (isHindi) "✅ सेंडर फ़ोन से जुड़ गया! फ़ाइलें आ रही हैं..." else "✅ Connected to Sender! Receiving files...",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                connectionErrorText = if (isHindi) {
                    "सेंडर फ़ोन (${senderPeer.ipAddress}) से कनेक्ट नहीं हो सका। सुनिश्चित करें कि दोनों एक ही Hotspot/Wi-Fi पर हैं।"
                } else {
                    "Could not reach Sender (${senderPeer.ipAddress}). Make sure both phones are on the same Hotspot/Wi-Fi."
                }
            }
        }
    }

    // 1. Receiver TCP Server: tied to isReceivingSession (NOT stage!) so switching to CONNECTED_TRANSFER never kills the active socket!
    LaunchedEffect(isReceivingSession) {
        if (isReceivingSession) {
            WifiDirectTransferEngine.startReceiverSocketServer(
                context = context,
                receiverDeviceName = localDeviceName,
                port = transferPort,
                onClientConnected = { clientNameAndIp ->
                    currentSpeedMbps = 0f
                    registerConnectedPeerAndCelebrate(clientNameAndIp)
                    Toast.makeText(
                        context,
                        if (isHindi) "✅ सफलतापूर्वक कनेक्ट हो गया: $clientNameAndIp" else "✅ Successfully Connected: $clientNameAndIp",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onFileProgress = { fileName, transferred, total, speedMbps ->
                    val progress = if (total > 0L) (transferred.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 1f
                    currentSpeedMbps = speedMbps
                    val idx = transferItems.indexOfFirst { it.id == fileName }
                    val entry = TransferQueueEntry(
                        id = fileName,
                        title = fileName,
                        sizeText = String.format(Locale.US, "%.1f MB", total / (1024.0 * 1024.0)),
                        isVideo = fileName.endsWith(".mp4", true) || fileName.endsWith(".mkv", true) || fileName.endsWith(".webm", true),
                        progress = progress,
                        statusText = if (progress >= 1f) "Saved • 100%" else "Receiving • ${(progress * 100).toInt()}%"
                    )
                    if (idx >= 0) {
                        transferItems[idx] = entry
                    } else {
                        transferItems.add(entry)
                    }
                },
                onFileSaved = { savedFile ->
                    Toast.makeText(
                        context,
                        if (isHindi) "गैलरी में सेव हो गया: ${savedFile.name}" else "Saved to Downloads/HybridShare: ${savedFile.name}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
    }

    // 2. UDP Presence Broadcast + Background Discovery on BOTH Send & Receive screens!
    LaunchedEffect(stage == HybridShareStage.RECEIVE_LIVE_QR || stage == HybridShareStage.SEND_CONNECT_RADAR, localIpAddress) {
        if (stage == HybridShareStage.RECEIVE_LIVE_QR || stage == HybridShareStage.SEND_CONNECT_RADAR) {
            connectionErrorText = null
            // A. Broadcast our presence over UDP + direct gateway unicasts
            launch {
                WifiDirectTransferEngine.broadcastReceiverPresence(
                    deviceName = localDeviceName,
                    localIp = localIpAddress,
                    tcpPort = transferPort,
                    context = context
                )
            }
            // B. Listen for UDP beacons from the other phone
            launch {
                WifiDirectTransferEngine.listenForReceiverBeacons(
                    context = context,
                    localIp = localIpAddress,
                    onPeerDiscovered = { peer ->
                        registerDiscoveredPeer(peer)
                    }
                )
            }
            // C. If we are the Sender waiting on SEND_CONNECT_RADAR, run Sender Control Server so Receiver can scan our QR or tap us on Radar!
            if (stage == HybridShareStage.SEND_CONNECT_RADAR) {
                launch {
                    WifiDirectTransferEngine.startSenderControlServer(
                        context = context,
                        senderDeviceName = localDeviceName,
                        port = transferPort,
                        onReceiverRequestedPull = { receiverPeer ->
                            registerDiscoveredPeer(receiverPeer)
                            connectAndSendToRealPeer(receiverPeer)
                        }
                    )
                }
            }
            // D. Continuously sweep priority DHCP gateway (Hotspot host!) + active LAN /24 every 2.5 seconds
            launch {
                while (stage == HybridShareStage.RECEIVE_LIVE_QR || stage == HybridShareStage.SEND_CONNECT_RADAR) {
                    isScanningSubnet = true
                    val freshIp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        WifiDirectTransferEngine.getLocalWifiIpAddress(context)
                    }
                    if (freshIp.isNotBlank()) localIpAddress = freshIp
                    WifiDirectTransferEngine.scanSubnetForActivePeers(
                        localIp = localIpAddress,
                        port = transferPort,
                        context = context,
                        onPeerDiscovered = { peer ->
                            registerDiscoveredPeer(peer)
                        }
                    )
                    isScanningSubnet = false
                    delay(2500L)
                }
            }
        }
    }

    // 3A. Embedded HTTP Direct Server (tied to isHttpSharingSession so up to 5 phones stay connected during transfer!)
    LaunchedEffect(isHttpSharingSession, localIpAddress) {
        if (isHttpSharingSession) {
            WifiDirectTransferEngine.startHttpDirectShareServer(
                senderDeviceName = localDeviceName,
                itemsProvider = { allMedia.filter { it.id in selectedIds } },
                port = httpSharePort,
                context = context,
                onBrowserClientConnected = { clientIp, fileName ->
                    val chosen = allMedia.filter { it.id in selectedIds }
                    if (transferItems.isEmpty() && chosen.isNotEmpty()) {
                        transferItems.addAll(
                            chosen.map { item ->
                                TransferQueueEntry(
                                    id = item.id,
                                    title = item.cleanTitle,
                                    sizeText = item.formattedSize,
                                    isVideo = item.isVideo,
                                    progress = if (fileName == item.cleanTitle) 1f else 0.15f,
                                    statusText = if (fileName == item.cleanTitle) "Shared • 100%" else "Ready on Peer"
                                )
                            }
                        )
                    } else if (fileName.isNotBlank()) {
                        val idx = transferItems.indexOfFirst { it.title == fileName }
                        if (idx >= 0) {
                            transferItems[idx] = transferItems[idx].copy(progress = 1f, statusText = "Shared • 100%")
                        }
                    }
                    registerConnectedPeerAndCelebrate("Phone ($clientIp)")
                    Toast.makeText(
                        context,
                        if (isHindi) "✅ सफलतापूर्वक कनेक्ट हो गया ($clientIp)" else "✅ Successfully Connected ($clientIp)",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF070F1E),
                        Color(0xFF0B162C),
                        Color(0xFF040710)
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        // =====================================================================
        // CLEAN MINIMAL TOP HEADER (NO CLUTTERED ICON PILE OR PERMANENT STRIP)
        // =====================================================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                LiquidGlassIconOrb(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    size = 42.dp,
                    iconSize = 20.dp,
                    tintColor = accent,
                    glowColor = accent,
                    testTag = "share_back_btn",
                    onClick = {
                        when (stage) {
                            HybridShareStage.HOME_CHOICE -> onBackClick()
                            HybridShareStage.PERMISSION_GATE -> {
                                stage = if (pendingTargetStageAfterPerm == HybridShareStage.SEND_CONNECT_RADAR) {
                                    HybridShareStage.SEND_MEDIA_PICKER
                                } else {
                                    HybridShareStage.HOME_CHOICE
                                }
                                pendingTargetStageAfterPerm = null
                            }
                            HybridShareStage.SEND_MEDIA_PICKER -> stage = HybridShareStage.HOME_CHOICE
                            HybridShareStage.SEND_CONNECT_RADAR -> stage = HybridShareStage.SEND_MEDIA_PICKER
                            HybridShareStage.RECEIVE_LIVE_QR -> {
                                isReceivingSession = false
                                stage = HybridShareStage.HOME_CHOICE
                            }
                            HybridShareStage.CONNECTED_TRANSFER -> {
                                isReceivingSession = false
                                stage = HybridShareStage.HOME_CHOICE
                            }
                        }
                    }
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (stage) {
                            HybridShareStage.HOME_CHOICE -> if (isHindi) "हाइब्रिड शेयर" else "Hybrid Share"
                            HybridShareStage.PERMISSION_GATE -> if (isHindi) "आवश्यक अनुमतियाँ" else "Quick Setup"
                            HybridShareStage.SEND_MEDIA_PICKER -> if (isHindi) "फ़ाइलें चुनें" else "Select Files"
                            HybridShareStage.SEND_CONNECT_RADAR -> if (isHindi) "शेयर करने के लिए तैयार" else "Ready to Send"
                            HybridShareStage.RECEIVE_LIVE_QR -> if (isHindi) "रिसीव करने के लिए तैयार" else "Ready to Receive"
                            HybridShareStage.CONNECTED_TRANSFER -> if (isHindi) "लाइव ट्रांसफर" else "Live Transfer"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = localDeviceName,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.62f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (selectedIds.isNotEmpty() && stage == HybridShareStage.SEND_MEDIA_PICKER) {
                LiquidGlassIconOrb(
                    icon = Icons.Default.Share,
                    contentDescription = "System Share",
                    size = 40.dp,
                    iconSize = 18.dp,
                    tintColor = secondary,
                    glowColor = secondary,
                    testTag = "share_system_btn",
                    onClick = {
                        val chosen = allMedia.filter { it.id in selectedIds }
                        WifiDirectTransferEngine.shareRealFilesViaSystem(context, chosen)
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        when (stage) {
            // =====================================================================
            // 1. ULTRA-CLEAN HOME SCREEN: SEND & RECEIVE ONLY (ZERO CLUTTER)
            // =====================================================================
            HybridShareStage.HOME_CHOICE -> {
                val pulseTransition = rememberInfiniteTransition(label = "share_hero_pulse")
                val orbPulse by pulseTransition.animateFloat(
                    initialValue = 0.94f,
                    targetValue = 1.07f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 1350, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "orb_pulse"
                )

                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(12.dp))

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isHindi) "ऑफ़लाइन सुपर-फास्ट शेयरिंग" else "Offline High-Speed Transfer",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 20.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (isHindi) "बिना इंटरनेट • 45 MB/s तक • लाइव QR कोड (5 फ़ोन तक)" else "No internet • Up to 45 MB/s • Live QR Code (Up to 5 Phones)",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(28.dp))

                        // Spacious Dual Flagship Cards: SEND & RECEIVE
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            // SEND CARD -> Goes directly to clean File Picker
                            LiquidGlassBox(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(236.dp)
                                    .testTag("share_send_big_btn"),
                                cornerRadius = 28.dp,
                                tintColor = accent,
                                glassAlpha = 0.22f,
                                isActive = true,
                                onClick = {
                                    stage = HybridShareStage.SEND_MEDIA_PICKER
                                }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    Box(
                                        modifier = Modifier.size(90.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            drawCircle(
                                                color = accent.copy(alpha = 0.20f),
                                                radius = (size.minDimension / 2f) * orbPulse
                                            )
                                            drawCircle(
                                                color = accent.copy(alpha = 0.50f),
                                                radius = (size.minDimension / 2f) * 0.84f,
                                                style = Stroke(width = 2.dp.toPx())
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(68.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    Brush.linearGradient(
                                                        listOf(accent, Color(0xFF2979FF))
                                                    )
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ArrowUpward,
                                                contentDescription = "Send",
                                                tint = Color.Black,
                                                modifier = Modifier.size(34.dp)
                                            )
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = if (isHindi) "भेजें" else "SEND",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = Color.White,
                                            fontWeight = FontWeight.Black
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "${videos.size} $videosLabel • ${audios.size} $musicLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accent,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }

                            // RECEIVE CARD -> Checks permissions cleanly (auto-hides on grant) -> Opens Live Barcode/QR
                            LiquidGlassBox(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(236.dp)
                                    .testTag("share_receive_big_btn"),
                                cornerRadius = 28.dp,
                                tintColor = secondary,
                                glassAlpha = 0.22f,
                                isActive = true,
                                onClick = {
                                    enterStageWithPermissionGate(HybridShareStage.RECEIVE_LIVE_QR)
                                }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    Box(
                                        modifier = Modifier.size(90.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            drawCircle(
                                                color = secondary.copy(alpha = 0.20f),
                                                radius = (size.minDimension / 2f) * orbPulse
                                            )
                                            drawCircle(
                                                color = secondary.copy(alpha = 0.50f),
                                                radius = (size.minDimension / 2f) * 0.84f,
                                                style = Stroke(width = 2.dp.toPx())
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(68.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    Brush.linearGradient(
                                                        listOf(secondary, Color(0xFF00BFA5))
                                                    )
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ArrowDownward,
                                                contentDescription = "Receive",
                                                tint = Color.Black,
                                                modifier = Modifier.size(34.dp)
                                            )
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = if (isHindi) "प्राप्त करें" else "RECEIVE",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = Color.White,
                                            fontWeight = FontWeight.Black
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = if (isHindi) "लाइव QR कोड बनाएँ" else "Instant Live QR Code",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = secondary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Minimal Compact Footer Actions (Bluetooth & Hotspot only)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            onClick = {
                                if (!hasBtPerm) {
                                    multiPermissionLauncher.launch(WifiDirectTransferEngine.getRequiredBluetoothPermissions())
                                } else if (!isBtRadioOn) {
                                    promptTurnOnBluetoothRadio()
                                } else {
                                    stage = HybridShareStage.SEND_MEDIA_PICKER
                                }
                            },
                            color = Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .border(1.dp, bluetoothBlue.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bluetooth,
                                    contentDescription = "Bluetooth",
                                    tint = bluetoothBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isHindi) "ब्लूटूथ" else "Bluetooth",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }

                        Surface(
                            onClick = { WifiDirectTransferEngine.openHotspotOrWifiSettings(context) },
                            color = Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .border(1.dp, amberGold.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WifiTethering,
                                    contentDescription = "Hotspot",
                                    tint = amberGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isHindi) "हॉटस्पॉट / Wi-Fi" else "Hotspot / Wi-Fi",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }

            // =====================================================================
            // 1B. SEQUENTIAL ONE-BY-ONE PERMISSION WIZARD
            //     (Asks 1 permission at a time -> hides immediately on answer -> auto-opens target display!)
            // =====================================================================
            HybridShareStage.PERMISSION_GATE -> {
                val target = pendingTargetStageAfterPerm ?: HybridShareStage.RECEIVE_LIVE_QR
                val targetIsSend = target == HybridShareStage.SEND_CONNECT_RADAR
                val gateAccent = if (targetIsSend) accent else secondary
                val missingSteps = getMissingSequentialPermSteps(target)
                val currentStep = missingSteps.firstOrNull()

                // Automatically request the current single permission step one-by-one!
                LaunchedEffect(currentStep?.key) {
                    if (currentStep != null && lastAutoPromptedStepKey != currentStep.key) {
                        lastAutoPromptedStepKey = currentStep.key
                        activePromptingStepKey = currentStep.key
                        delay(110L)
                        runCatching {
                            multiPermissionLauncher.launch(currentStep.permissions)
                        }.onFailure {
                            if (currentStep.key !in answeredPermStepKeys) {
                                answeredPermStepKeys.add(currentStep.key)
                            }
                        }
                    } else if (currentStep == null) {
                        finishPermissionGateAndOpenTarget()
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (currentStep != null) {
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 26.dp,
                            tintColor = gateAccent,
                            glassAlpha = 0.22f,
                            isActive = true
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Surface(
                                    color = gateAccent.copy(alpha = 0.20f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        text = if (isHindi) {
                                            "स्टेप 1 / ${missingSteps.size} बाकी • एक-एक करके ऑटो अनुमति"
                                        } else {
                                            "1-BY-1 AUTO SETUP • ${missingSteps.size} REMAINING"
                                        },
                                        color = gateAccent,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                Box(
                                    modifier = Modifier
                                        .size(58.dp)
                                        .clip(CircleShape)
                                        .background(gateAccent.copy(alpha = 0.18f))
                                        .border(1.5.dp, gateAccent, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = currentStep.icon,
                                        contentDescription = null,
                                        tint = gateAccent,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                Text(
                                    text = currentStep.title,
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 17.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = currentStep.subtitle,
                                    color = Color.White.copy(alpha = 0.76f),
                                    fontSize = 12.5.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (isHindi) {
                                        "अनुमति देते ही यह अपने-आप हट जाएगा और अगली स्क्रीन तुरंत खुल जाएगी"
                                    } else {
                                        "Auto-hides immediately when allowed and advances automatically"
                                    },
                                    color = gateAccent.copy(alpha = 0.90f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )

                                Spacer(modifier = Modifier.height(18.dp))

                                Button(
                                    onClick = {
                                        activePromptingStepKey = currentStep.key
                                        runCatching {
                                            multiPermissionLauncher.launch(currentStep.permissions)
                                        }.onFailure {
                                            if (currentStep.key !in answeredPermStepKeys) {
                                                answeredPermStepKeys.add(currentStep.key)
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = gateAccent,
                                        contentColor = Color.Black
                                    ),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("share_allow_permissions_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (isHindi) "अनुमति दें (Allow)" else "Allow This Permission",
                                        fontWeight = FontWeight.Black,
                                        fontSize = 14.sp
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                TextButton(
                                    onClick = { finishPermissionGateAndOpenTarget() }
                                ) {
                                    Text(
                                        text = if (isHindi) "आगे बढ़ें →" else "Skip & Continue →",
                                        color = Color.White.copy(alpha = 0.60f),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // =====================================================================
            // 2. SEND STEP 1: PICK VIDEOS & SONGS (WITH VOICE SEARCH + GOOGLE TTS)
            // =====================================================================
            HybridShareStage.SEND_MEDIA_PICKER -> {
                val rawActiveList = if (mediaPickerTab == 0) videos else audios
                val activeList = remember(rawActiveList, mediaPickerSearch) {
                    val q = mediaPickerSearch.trim()
                    if (q.isBlank()) rawActiveList
                    else rawActiveList.filter {
                        it.cleanTitle.contains(q, ignoreCase = true) ||
                            it.folderName.contains(q, ignoreCase = true) ||
                            it.artist.contains(q, ignoreCase = true)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiquidGlassBox(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                        cornerRadius = 20.dp,
                        tintColor = accent,
                        isActive = mediaPickerTab == 0,
                        onClick = { mediaPickerTab = 0 }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Videocam,
                                contentDescription = null,
                                tint = if (mediaPickerTab == 0) accent else Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "$videosLabel (${videos.size})",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp
                            )
                        }
                    }

                    LiquidGlassBox(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                        cornerRadius = 20.dp,
                        tintColor = secondary,
                        isActive = mediaPickerTab == 1,
                        onClick = { mediaPickerTab = 1 }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = if (mediaPickerTab == 1) secondary else Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "$musicLabel (${audios.size})",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp
                            )
                        }
                    }

                    // Select All / Clear All Pill
                    Surface(
                        color = Color.White.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .height(42.dp)
                            .clickable {
                                val allVisibleSelected = activeList.isNotEmpty() && activeList.all { it.id in selectedIds }
                                if (allVisibleSelected) {
                                    activeList.forEach { selectedIds.remove(it.id) }
                                } else {
                                    activeList.forEach { if (it.id !in selectedIds) selectedIds.add(it.id) }
                                }
                            }
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (activeList.isNotEmpty() && activeList.all { it.id in selectedIds }) {
                                    if (isHindi) "सब हटाएं" else "Clear All"
                                } else {
                                    if (isHindi) "सब चुनें" else "Select All"
                                },
                                color = accent,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Search Bar with Bolkar Voice Search + Google Text-to-Speech Dhwani on the right side!
                OutlinedTextField(
                    value = mediaPickerSearch,
                    onValueChange = { mediaPickerSearch = it },
                    placeholder = {
                        Text(
                            if (isHindi) "बोलकर या लिखकर वीडियो/गाना खोजें..." else "Type or speak to filter videos/songs...",
                            color = Color.White.copy(alpha = 0.58f),
                            fontSize = 12.sp
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = {
                        VoiceAndTtsSearchBarActions(
                            currentQuery = mediaPickerSearch,
                            onQueryChange = { mediaPickerSearch = it },
                            isHindi = isHindi,
                            matchingCount = activeList.size,
                            topMatchTitle = activeList.firstOrNull()?.cleanTitle,
                            suggestedVoiceTerms = rawActiveList.take(8).map { it.cleanTitle.take(20) },
                            accentColor = accent
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    items(activeList, key = { it.id }) { item ->
                        val isSelected = item.id in selectedIds
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 16.dp,
                            tintColor = if (isSelected) accent else Color.White.copy(alpha = 0.2f),
                            isActive = isSelected,
                            onClick = {
                                if (isSelected) selectedIds.remove(item.id)
                                else selectedIds.add(item.id)
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GuaranteedAlbumArt(
                                    mediaPath = item.path,
                                    title = item.cleanTitle,
                                    isVideo = item.isVideo,
                                    modifier = Modifier.size(50.dp),
                                    cornerRadius = 12.dp,
                                    accentColor = if (item.isVideo) accent else secondary
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.cleanTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${item.formattedDuration} • ${item.formattedSize}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.65f)
                                    )
                                }
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { checked ->
                                        if (checked) {
                                            if (item.id !in selectedIds) selectedIds.add(item.id)
                                        } else {
                                            selectedIds.remove(item.id)
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = accent,
                                        checkmarkColor = Color.Black
                                    )
                                )
                            }
                        }
                    }
                }

                // Bottom Send Action Bar: [Scan / Radar Send] + [Bluetooth Send] + [Share Sheet]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (selectedIds.isNotEmpty()) {
                                enterStageWithPermissionGate(HybridShareStage.SEND_CONNECT_RADAR)
                            } else {
                                Toast.makeText(context, "Select at least 1 video or song", Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = selectedIds.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("proceed_send_radar_btn")
                    ) {
                        Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${if (isHindi) "भेजें" else "Send"} (${selectedIds.size})",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.5.sp
                        )
                    }

                    Button(
                        onClick = {
                            val chosen = allMedia.filter { it.id in selectedIds }
                            if (chosen.isEmpty()) {
                                Toast.makeText(context, "Select at least 1 file first", Toast.LENGTH_SHORT).show()
                            } else if (!hasBtPerm) {
                                pendingActionAfterPermissions = {
                                    if (!WifiDirectTransferEngine.isBluetoothRadioEnabled(context)) {
                                        promptTurnOnBluetoothRadio()
                                    } else {
                                        WifiDirectTransferEngine.shareFilesViaBluetooth(context, chosen)
                                    }
                                }
                                multiPermissionLauncher.launch(WifiDirectTransferEngine.getRequiredBluetoothPermissions())
                            } else if (!isBtRadioOn) {
                                promptTurnOnBluetoothRadio()
                            } else {
                                WifiDirectTransferEngine.shareFilesViaBluetooth(context, chosen)
                            }
                        },
                        enabled = selectedIds.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = bluetoothBlue,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(Icons.Default.Bluetooth, contentDescription = "Send via Bluetooth", modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "BT",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // =====================================================================
            // 3. SEND STEP 2: SINGLE LIVE SQUARE QR (NO RADAR!) | COMPACT RADAR & SCAN | CODE/IP
            // =====================================================================
            HybridShareStage.SEND_CONNECT_RADAR -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val tabs = listOf(
                        Triple(0, Icons.Default.QrCode2, if (isHindi) "लाइव QR" else "Live QR"),
                        Triple(1, Icons.Default.Radar, if (isHindi) "रडार / स्कैन" else "Radar / Scan"),
                        Triple(2, Icons.Default.Pin, if (isHindi) "कोड / IP" else "Code / IP")
                    )
                    tabs.forEach { (idx, icon, label) ->
                        val active = connectMethodTab == idx
                        LiquidGlassBox(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp),
                            cornerRadius = 14.dp,
                            tintColor = if (active) accent else Color.White,
                            glassAlpha = if (active) 0.28f else 0.08f,
                            isActive = active,
                            onClick = {
                                connectMethodTab = idx
                                if (idx == 1 && !hasCameraPermission) {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = label,
                                    tint = if (active) accent else Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = label,
                                    color = Color.White,
                                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // If a nearby Receiver phone is already discovered in the background, show an instant 1-tap connect card right at the top!
                if (discoveredPeers.isNotEmpty() && connectMethodTab == 0) {
                    val topPeer = discoveredPeers.first()
                    Surface(
                        onClick = { connectAndSendToRealPeer(topPeer) },
                        color = secondary.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .border(1.5.dp, secondary, RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Smartphone, contentDescription = null, tint = secondary, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isHindi) "📱 ${topPeer.deviceName} मिल गया!" else "📱 ${topPeer.deviceName} Found!",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.5.sp
                                )
                                Text(
                                    text = "${topPeer.ipAddress} • ${if (isHindi) "तुरंत भेजने के लिए टैप करें" else "Tap to Send Immediately"}",
                                    color = secondary,
                                    fontSize = 10.5.sp
                                )
                            }
                            Surface(color = secondary, shape = RoundedCornerShape(50)) {
                                Text(
                                    text = if (isHindi) "भेजें" else "SEND NOW",
                                    color = Color.Black,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 10.5.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                when (connectMethodTab) {
                    // TAB 0 (DEFAULT): SINGLE LIVE SQUARE QR CODE ONLY (ZERO RADAR, ZERO 1D BARCODE!)
                    0 -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            LiquidGlassBox(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 26.dp,
                                tintColor = accent,
                                glassAlpha = 0.18f,
                                isActive = true
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            color = accent.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(50)
                                        ) {
                                            Text(
                                                text = if (isHindi) "${selectedIds.size} फ़ाइलें तैयार" else "${selectedIds.size} Files Ready",
                                                color = accent,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 11.5.sp,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                        Surface(
                                            color = secondary.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(50)
                                        ) {
                                            Text(
                                                text = "${connectedPeersList.size}/$maxSharePhones PHONES",
                                                color = secondary,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(14.dp))

                                    // Crisp Single Live Square QR Code ONLY (Zero 1D barcode, Zero Radar!)
                                    Column(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(22.dp))
                                            .background(Color.White)
                                            .padding(16.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(
                                            modifier = Modifier.size(214.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            LiveQrMatrixCanvas(
                                                matrix = qrMatrix,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "CODE #$localPairingCode • $localIpAddress",
                                            color = Color(0xFF0A101D),
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 11.sp
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(14.dp))

                                    Text(
                                        text = if (isHindi) {
                                            "दूसरे फ़ोन से यह लाइव QR कोड स्कैन करें या ऊपर 'रडार / स्कैन' टैब से दूसरे फ़ोन का QR स्कैन करें"
                                        } else {
                                            "Scan this Live QR Code from the other phone, or tap 'Radar / Scan' above to scan their QR"
                                        },
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    // TAB 1: MINI RADAR (26dp) + 1-TAP NEARBY PHONES + LIVE SQUARE QR SCANNER
                    1 -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 18.dp)
                        ) {
                            // 1. Super-Compact Mini Radar Strip (26.dp orb inside 44.dp pill!)
                            item(key = "share_compact_radar_strip") {
                                DeviceNameRadarView(
                                    discoveredPeers = discoveredPeers,
                                    isScanning = isScanningSubnet,
                                    isHindi = isHindi,
                                    accentColor = accent,
                                    onRescan = { triggerActiveSubnetRadarSweep() }
                                )
                            }

                            // 2. 1-Tap Click-to-Connect Nearby Receiver Phone Cards (A-to-Z auto connect!)
                            if (discoveredPeers.isNotEmpty()) {
                                items(discoveredPeers, key = { it.ipAddress }) { peer ->
                                    Surface(
                                        onClick = { connectAndSendToRealPeer(peer) },
                                        color = secondary.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .border(1.dp, secondary.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.Smartphone, contentDescription = null, tint = secondary, modifier = Modifier.size(22.dp))
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(peer.deviceName, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                                                Text("${peer.ipAddress} • ${peer.discoveryMethod}", color = secondary, fontSize = 11.sp)
                                            }
                                            Surface(
                                                color = secondary,
                                                shape = RoundedCornerShape(50)
                                            ) {
                                                Text(
                                                    text = if (isHindi) "कनेक्ट करें" else "CONNECT",
                                                    color = Color.Black,
                                                    fontWeight = FontWeight.Black,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 3. Compact Live Square QR Camera Scanner
                            item(key = "share_live_qr_scanner") {
                                LiquidGlassBox(
                                    modifier = Modifier.fillMaxWidth(),
                                    cornerRadius = 22.dp,
                                    tintColor = accent,
                                    isActive = true
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        if (!hasCameraPermission) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = if (isHindi) "लाइव QR स्कैनर" else "Live QR Scanner",
                                                        color = Color.White,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 14.sp
                                                    )
                                                    Text(
                                                        text = if (isHindi) {
                                                            "रिसीवर का लाइव QR स्कैन करने के लिए कैमरा चालू करें"
                                                        } else {
                                                            "Allow camera to scan the Receiver's Live QR Code"
                                                        },
                                                        color = Color.White.copy(alpha = 0.72f),
                                                        fontSize = 11.sp
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Button(
                                                    onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                                                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                                                    shape = RoundedCornerShape(14.dp)
                                                ) {
                                                    Text(if (isHindi) "कैमरा खोलें" else "Enable", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                                }
                                            }
                                        } else {
                                            LiveCameraQrBarcodeScannerView(
                                                accentColor = accent,
                                                isHindi = isHindi,
                                                discoveredPeers = discoveredPeers,
                                                onQrPayloadDecoded = { decodedPayload ->
                                                    val parsedPeer = WifiDirectTransferEngine.parsePairingInput(decodedPayload, localIpAddress)
                                                    if (parsedPeer != null && !isConnectingHandshake) {
                                                        connectAndSendToRealPeer(parsedPeer)
                                                    }
                                                },
                                                onOpticalBarcodeDetected = {
                                                    opticalPatternDetectedCount++
                                                    val readyPeer = discoveredPeers.firstOrNull()
                                                    if (readyPeer != null && !isConnectingHandshake) {
                                                        connectAndSendToRealPeer(readyPeer)
                                                    } else {
                                                        triggerActiveSubnetRadarSweep()
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            if (connectionErrorText != null) {
                                item(key = "share_conn_error") {
                                    Text(
                                        text = connectionErrorText!!,
                                        color = Color(0xFFFF5252),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    // TAB 2: PAIRING CODE OR IP INPUT
                    else -> {
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 22.dp,
                            tintColor = accent,
                            isActive = true
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            ) {
                                Text(
                                    text = if (isHindi) "रिसीवर पेयरिंग कोड या IP डालें" else "Enter Receiver Pairing Code or IP",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (isHindi) {
                                        "दूसरे फ़ोन की Receive स्क्रीन पर लिखा कोड (जैसे 43 या 104) दर्ज करें"
                                    } else {
                                        "Type the 1-3 digit Pairing Code shown on the Receiver's screen (e.g. 43, 104)"
                                    },
                                    color = Color.White.copy(alpha = 0.70f),
                                    fontSize = 11.5.sp
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedTextField(
                                    value = scannedCodeInput,
                                    onValueChange = {
                                        scannedCodeInput = it
                                        connectionErrorText = null
                                    },
                                    singleLine = true,
                                    label = {
                                        Text(if (isHindi) "पेयरिंग कोड या IP" else "Pairing Code or IP Address")
                                    },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = accent,
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (connectionErrorText != null) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = connectionErrorText!!,
                                        color = Color(0xFFFF5252),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        val peer = WifiDirectTransferEngine.parsePairingInput(scannedCodeInput, localIpAddress)
                                        if (peer == null) {
                                            connectionErrorText = if (isHindi) {
                                                "कृपया सही पेयरिंग कोड (1-254) या रिसीवर IP दर्ज करें"
                                            } else {
                                                "Enter a valid Receiver Pairing Code (1-254) or IP address"
                                            }
                                        } else {
                                            connectAndSendToRealPeer(peer)
                                        }
                                    },
                                    enabled = !isConnectingHandshake,
                                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Text(
                                        text = if (isConnectingHandshake) {
                                            if (isHindi) "कनेक्ट हो रहा है..." else "Connecting..."
                                        } else {
                                            if (isHindi) "कनेक्ट करें और भेजें" else "Connect & Send"
                                        },
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // =====================================================================
            // 4. RECEIVE: SINGLE LIVE SQUARE QR CODE (DEFAULT) OR SCAN / MINI RADAR
            // =====================================================================
            HybridShareStage.RECEIVE_LIVE_QR -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val recvTabs = listOf(
                        Triple(0, Icons.Default.QrCode2, if (isHindi) "लाइव QR दिखाएँ" else "Show Live QR"),
                        Triple(1, Icons.Default.Radar, if (isHindi) "रडार / QR स्कैन" else "Radar / Scan QR")
                    )
                    recvTabs.forEach { (idx, icon, label) ->
                        val active = receiveSubTab == idx
                        LiquidGlassBox(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp),
                            cornerRadius = 14.dp,
                            tintColor = if (active) secondary else Color.White,
                            glassAlpha = if (active) 0.28f else 0.08f,
                            isActive = active,
                            onClick = {
                                receiveSubTab = idx
                                if (idx == 1 && !hasCameraPermission) {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = label,
                                    tint = if (active) secondary else Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = label,
                                    color = Color.White,
                                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // If a Sender phone is already discovered in the background while on Receive QR tab, show 1-tap connect card!
                if (discoveredPeers.isNotEmpty() && receiveSubTab == 0) {
                    val topPeer = discoveredPeers.first()
                    Surface(
                        onClick = { connectFromReceiverToSender(topPeer) },
                        color = secondary.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .border(1.5.dp, secondary, RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Smartphone, contentDescription = null, tint = secondary, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isHindi) "📱 ${topPeer.deviceName} मिल गया!" else "📱 ${topPeer.deviceName} Found!",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.5.sp
                                )
                                Text(
                                    text = "${topPeer.ipAddress} • ${if (isHindi) "फ़ाइलें रिसीव करने के लिए टैप करें" else "Tap to Receive Files Immediately"}",
                                    color = secondary,
                                    fontSize = 10.5.sp
                                )
                            }
                            Surface(color = secondary, shape = RoundedCornerShape(50)) {
                                Text(
                                    text = if (isHindi) "रिसीव करें" else "CONNECT",
                                    color = Color.Black,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 10.5.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                if (receiveSubTab == 0) {
                    // DEFAULT: SINGLE LIVE SQUARE QR CODE ONLY (ZERO RADAR, ZERO 1D BARCODE!)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 26.dp,
                            tintColor = secondary,
                            glassAlpha = 0.18f,
                            isActive = true
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = secondary.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = if (isHindi) "पेयरिंग कोड #$localPairingCode" else "Pairing Code #$localPairingCode",
                                            color = secondary,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 11.5.sp,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                        )
                                    }
                                    Surface(
                                        color = accent.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = if (isHindi) "5 फ़ोन तक" else "Up to $maxSharePhones Phones",
                                            color = accent,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                // Crisp Single Live Square QR Code ONLY (Zero 1D barcode, Zero Radar!)
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(Color.White)
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier.size(220.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        LiveQrMatrixCanvas(
                                            matrix = qrMatrix,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "CODE #$localPairingCode • $localIpAddress",
                                        color = Color(0xFF0A101D),
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 11.sp
                                    )
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                Text(
                                    text = if (isHindi) {
                                        "भेजने वाले फ़ोन से यह लाइव QR कोड स्कैन करें या ऊपर 'रडार / QR स्कैन' से सेंडर का QR स्कैन करें"
                                    } else {
                                        "Scan this Live QR Code from the Sender phone, or tap 'Radar / Scan QR' above"
                                    },
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (isHindi) {
                                        "कनेक्शन की प्रतीक्षा में... ($localDeviceName)"
                                    } else {
                                        "Waiting for sender connection... ($localDeviceName)"
                                    },
                                    color = secondary,
                                    fontSize = 11.5.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    // RECEIVE SUB-TAB 1: MINI RADAR (26dp) + SCAN SENDER'S QR CODE
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 18.dp)
                    ) {
                        item(key = "recv_compact_radar_strip") {
                            DeviceNameRadarView(
                                discoveredPeers = discoveredPeers,
                                isScanning = isScanningSubnet,
                                isHindi = isHindi,
                                accentColor = secondary,
                                onRescan = { triggerActiveSubnetRadarSweep() }
                            )
                        }

                        if (discoveredPeers.isNotEmpty()) {
                            items(discoveredPeers, key = { it.ipAddress }) { peer ->
                                Surface(
                                    onClick = { connectFromReceiverToSender(peer) },
                                    color = secondary.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, secondary.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Smartphone, contentDescription = null, tint = secondary, modifier = Modifier.size(22.dp))
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(peer.deviceName, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                                            Text("${peer.ipAddress} • ${peer.discoveryMethod}", color = secondary, fontSize = 11.sp)
                                        }
                                        Surface(color = secondary, shape = RoundedCornerShape(50)) {
                                            Text(
                                                text = if (isHindi) "कनेक्ट करें" else "CONNECT",
                                                color = Color.Black,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "recv_live_qr_scanner") {
                            LiquidGlassBox(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 22.dp,
                                tintColor = secondary,
                                isActive = true
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    if (!hasCameraPermission) {
                                        Button(
                                            onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                                            colors = ButtonDefaults.buttonColors(containerColor = secondary, contentColor = Color.Black),
                                            shape = RoundedCornerShape(14.dp)
                                        ) {
                                            Text(if (isHindi) "कैमरा चालू करें" else "Enable Camera Scanner", fontWeight = FontWeight.ExtraBold)
                                        }
                                    } else {
                                        LiveCameraQrBarcodeScannerView(
                                            accentColor = secondary,
                                            isHindi = isHindi,
                                            discoveredPeers = discoveredPeers,
                                            onQrPayloadDecoded = { decodedPayload ->
                                                val parsedPeer = WifiDirectTransferEngine.parsePairingInput(decodedPayload, localIpAddress)
                                                if (parsedPeer != null && !isConnectingHandshake) {
                                                    connectFromReceiverToSender(parsedPeer)
                                                }
                                            },
                                            onOpticalBarcodeDetected = {
                                                val readyPeer = discoveredPeers.firstOrNull()
                                                if (readyPeer != null && !isConnectingHandshake) {
                                                    connectFromReceiverToSender(readyPeer)
                                                } else {
                                                    triggerActiveSubnetRadarSweep()
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        if (connectionErrorText != null) {
                            item(key = "recv_conn_error") {
                                Text(
                                    text = connectionErrorText!!,
                                    color = Color(0xFFFF5252),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            // =====================================================================
            // 5. CONNECTED HIGH-SPEED TRANSFER (SUCCESS BANNER + DIRECT AUDIO/VIDEO FLOW)
            // =====================================================================
            HybridShareStage.CONNECTED_TRANSFER -> {
                AnimatedVisibility(
                    visible = showSuccessConnectBanner && successConnectText.isNotBlank(),
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(secondary.copy(alpha = 0.22f))
                            .border(1.5.dp, secondary, RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("share_connected_success_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Successfully Connected",
                            tint = secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = successConnectText,
                            color = Color.White,
                            fontWeight = FontWeight.Black,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                LiquidGlassBox(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    tintColor = secondary,
                    isActive = true
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = secondary,
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = if (isHindi) "सफलतापूर्वक कनेक्टेड" else "Successfully Connected",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = secondary,
                                        fontWeight = FontWeight.Black
                                    )
                                    Text(
                                        text = "${connectedDeviceName.ifBlank { "Connected Phone" }} • ${connectedPeersList.size.coerceAtLeast(1)}/$maxSharePhones",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.82f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Speed,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = String.format(Locale.US, "%.1f MB/s", currentSpeedMbps),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = accent,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 14.dp)
                ) {
                    items(transferItems, key = { it.id }) { entry ->
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 18.dp,
                            tintColor = if (entry.progress >= 1f) secondary else accent,
                            isActive = entry.progress >= 1f
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(
                                            imageVector = if (entry.isVideo) Icons.Default.Movie else Icons.Default.MusicNote,
                                            contentDescription = null,
                                            tint = if (entry.isVideo) amberGold else accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = entry.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = entry.statusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (entry.progress >= 1f) secondary else accent,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { entry.progress },
                                    color = if (entry.progress >= 1f) secondary else accent,
                                    trackColor = Color.White.copy(alpha = 0.14f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(7.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = entry.sizeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.6f)
                                )
                            }
                        }
                    }
                }

                // Direct Audio / Video Actions Bar right below Connected Transfer
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { stage = HybridShareStage.SEND_MEDIA_PICKER },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("share_more_audio_video_btn")
                    ) {
                        Icon(Icons.Default.LibraryMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isHindi) "+ ऑडियो / वीडियो" else "+ Audio / Video",
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }

                    if (!isReceivingSession && connectedPeersList.size < maxSharePhones) {
                        OutlinedButton(
                            onClick = {
                                connectMethodTab = 0
                                stage = HybridShareStage.SEND_CONNECT_RADAR
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("share_add_phone_qr_btn")
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = "Add Phone QR", tint = secondary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "QR +",
                                color = secondary,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp
                            )
                        }
                    }

                    Button(
                        onClick = {
                            isReceivingSession = false
                            isHttpSharingSession = false
                            onBackClick()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = secondary, contentColor = Color.Black),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("share_open_player_btn")
                    ) {
                        Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isHindi) "ऑडियो/वीडियो खोलें" else "Open Media",
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}



/**
 * Real Live CameraX 2D Square QR Optical Viewfinder with Multi-Pass ZXing QR Decoder:
 * Streams the back camera into a sleek viewfinder with animated laser line, flash toggle,
 * and decodes real 2D Square QR Codes via `QrBarcodeDecoderHelper.decodeImageProxy`.
 */
@Composable
private fun LiveCameraQrBarcodeScannerView(
    accentColor: Color,
    isHindi: Boolean,
    discoveredPeers: List<DiscoveredPeerDevice>,
    onQrPayloadDecoded: (String) -> Unit = {},
    onOpticalBarcodeDetected: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val currentOnQrDecoded by rememberUpdatedState(onQrPayloadDecoded)
    val currentOnDetected by rememberUpdatedState(onOpticalBarcodeDetected)

    DisposableEffect(lifecycleOwner) {
        onDispose {
            runCatching { boundProvider?.unbindAll() }
            runCatching { analysisExecutor.shutdownNow() }
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "laser_scanner")
    val laserFraction by infiniteTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laser_y"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
                .border(1.5.dp, accentColor.copy(alpha = 0.8f), RoundedCornerShape(18.dp))
                .clickable { currentOnDetected() }
        ) {
            AndroidView(
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)

                    cameraProviderFuture.addListener({
                        try {
                            val cameraProvider = cameraProviderFuture.get()
                            boundProvider = cameraProvider
                            val preview = Preview.Builder().build().also {
                                it.setSurfaceProvider(previewView.surfaceProvider)
                            }
                            var lastTriggerMs = 0L
                            val imageAnalysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                                .also { analysis ->
                                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                        try {
                                            val now = System.currentTimeMillis()
                                            val decodedText = QrBarcodeDecoderHelper.decodeImageProxy(imageProxy)
                                            if (!decodedText.isNullOrBlank() && now - lastTriggerMs > 1200L) {
                                                lastTriggerMs = now
                                                previewView.post {
                                                    currentOnQrDecoded(decodedText)
                                                }
                                            }
                                        } catch (_: Exception) {
                                        } finally {
                                            imageProxy.close()
                                        }
                                    }
                                }

                            cameraProvider.unbindAll()
                            cameraRef = cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                imageAnalysis
                            )
                        } catch (_: Exception) {
                        }
                    }, ContextCompat.getMainExecutor(ctx))

                    previewView
                },
                modifier = Modifier.fillMaxSize()
            )

            // Laser Scan Reticle & Corner Target Brackets Overlay
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val boxW = w * 0.68f
                val boxH = h * 0.76f
                val left = (w - boxW) / 2f
                val top = (h - boxH) / 2f
                val right = left + boxW
                val bottom = top + boxH
                val cornerLen = 24.dp.toPx()
                val strokeW = 3.dp.toPx()

                drawLine(accentColor, Offset(left, top), Offset(left + cornerLen, top), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(left, top), Offset(left, top + cornerLen), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(right, top), Offset(right - cornerLen, top), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(right, top), Offset(right, top + cornerLen), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(left, bottom), Offset(left + cornerLen, bottom), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(left, bottom), Offset(left, bottom - cornerLen), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(right, bottom), Offset(right - cornerLen, bottom), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(right, bottom), Offset(right, bottom - cornerLen), strokeW, StrokeCap.Round)

                val laserY = top + boxH * laserFraction
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, accentColor, Color.White, accentColor, Color.Transparent)
                    ),
                    start = Offset(left + 6f, laserY),
                    end = Offset(right - 6f, laserY),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Top-right Torch / Flash Button
            IconButton(
                onClick = {
                    val next = !torchEnabled
                    torchEnabled = next
                    runCatching { cameraRef?.cameraControl?.enableTorch(next) }
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
            ) {
                Icon(
                    imageVector = if (torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                    contentDescription = "Flash",
                    tint = if (torchEnabled) Color(0xFFFFD54F) else Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }

            // Bottom status pill inside camera viewfinder
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (discoveredPeers.isNotEmpty()) {
                        if (isHindi) "✅ ${discoveredPeers.first().deviceName} मिला! कनेक्ट करने के लिए टैप करें"
                        else "✅ Peer Ready: ${discoveredPeers.first().deviceName} • Tap to Connect"
                    } else {
                        if (isHindi) "सबनेट रडार और ऑप्टिकल स्कैनर सक्रिय • QR के सामने रखें"
                        else "Optical QR Scanner & Radar Active • Point at Receiver QR"
                    },
                    color = accentColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp
                )
            }
        }
    }
}

@Composable
private fun LiveQrMatrixCanvas(
    matrix: Array<BooleanArray>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val rows = matrix.size
        if (rows == 0) return@Canvas
        val cols = matrix[0].size
        val quiet = 2
        val totalRows = rows + quiet * 2
        val totalCols = cols + quiet * 2
        val cellW = size.width / totalCols
        val cellH = size.height / totalRows

        drawRect(color = Color.White)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                if (matrix[r][c]) {
                    drawRect(
                        color = Color(0xFF0A101D),
                        topLeft = Offset((c + quiet) * cellW, (r + quiet) * cellH),
                        size = Size(cellW + 0.6f, cellH + 0.6f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceNameRadarView(
    discoveredPeers: List<DiscoveredPeerDevice>,
    isScanning: Boolean,
    isHindi: Boolean,
    accentColor: Color,
    onRescan: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "compact_share_radar")
    val radarSweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar_angle"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(Color(0xFF0D1B2C))
            .border(1.dp, accentColor.copy(alpha = 0.48f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(modifier = Modifier.size(26.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f

            drawCircle(
                color = accentColor.copy(alpha = 0.30f),
                radius = maxR,
                center = center,
                style = Stroke(width = 1.4f)
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.22f),
                radius = maxR * 0.52f,
                center = center,
                style = Stroke(width = 1.2f)
            )

            val rad = Math.toRadians(radarSweepAngle.toDouble())
            val endX = center.x + (maxR * cos(rad)).toFloat()
            val endY = center.y + (maxR * sin(rad)).toFloat()
            drawLine(
                color = accentColor,
                start = center,
                end = Offset(endX, endY),
                strokeWidth = 2.2f
            )
            drawCircle(
                color = accentColor,
                radius = 3.2f,
                center = center
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = if (discoveredPeers.isNotEmpty()) {
                if (isHindi) "${discoveredPeers.size} फ़ोन मिला • 1-टैप कनेक्ट (5 फ़ोन तक)"
                else "${discoveredPeers.size} Phone Found • 1-Tap Connect (Up to 5)"
            } else if (isScanning) {
                if (isHindi) "मिनी रडार: पास के फ़ोन खोज रहे हैं..."
                else "Mini Radar: Scanning nearby phones..."
            } else {
                if (isHindi) "मिनी रडार तैयार • दूसरे फ़ोन पर Receive खोलें"
                else "Mini Radar Ready • Open Receive on peer"
            },
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Spacer(modifier = Modifier.width(6.dp))

        Surface(
            onClick = onRescan,
            color = accentColor.copy(alpha = 0.18f),
            shape = RoundedCornerShape(50)
        ) {
            Text(
                text = if (isHindi) "री-स्कैन" else "Rescan",
                color = accentColor,
                fontWeight = FontWeight.Black,
                fontSize = 10.5.sp,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}
