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
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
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
import com.example.ui.components.SimpleModeUiState
import com.example.ui.i18n.WorldLanguageEngine
import com.example.ui.theme.HybridCyan
import com.example.ui.theme.HybridEmerald
import com.example.ui.theme.HybridTextSecondary
import com.example.ui.theme.contrastContentColor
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
    val statusText: String,
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 0L
)

@Composable
fun HybridShareTransferScreen(
    allMedia: List<MediaItem>,
    initialPreselectedItem: MediaItem? = null,
    selectedLanguage: String = "System",
    onBackClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val isHindi = remember(selectedLanguage) { WorldLanguageEngine.isHindiActive(selectedLanguage) }
    val shareHotspotSsid by WifiDirectTransferEngine.shareHotspotSsid.collectAsState()
    val shareHotspotPass by WifiDirectTransferEngine.shareHotspotPassword.collectAsState()
    val isShareHotspotActive by WifiDirectTransferEngine.isShareHotspotActive.collectAsState()
    val shareHotspotIp by WifiDirectTransferEngine.shareHotspotIp.collectAsState()
    val wifiP2pGroupIp by WifiDirectTransferEngine.wifiP2pGroupOwnerIp.collectAsState()
    val isWifiP2pConnected by WifiDirectTransferEngine.isWifiP2pConnected.collectAsState()
    val isSimpleMode = SimpleModeUiState.isEnabled
    val videosLabel = if (isHindi) "वीडियो" else "Videos"
    val musicLabel = if (isHindi) "ऑडियो" else "Songs"
    val accent = if (isSimpleMode) SimpleModeUiState.accentColor() else Color(0xFF00E5FF)
    val secondary = if (isSimpleMode) SimpleModeUiState.accentColor() else Color(0xFF00E676)
    val bluetoothBlue = if (isSimpleMode) SimpleModeUiState.accentColor() else Color(0xFF448AFF)
    val amberGold = Color(0xFFFFD54F)

    val videos = remember(allMedia) { allMedia.filter { it.isVideo } }
    val audios = remember(allMedia) { allMedia.filter { !it.isVideo } }
    val extraPickedMedia = remember { mutableStateListOf<MediaItem>() }
    val combinedShareMedia = remember(allMedia, extraPickedMedia.size) {
        allMedia + extraPickedMedia
    }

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

    val anyFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val resolved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    uris.mapNotNull { uri ->
                        val uriStr = uri.toString()
                        var fileName = "File_${uriStr.hashCode()}"
                        var fileSize = 0L
                        runCatching {
                            context.contentResolver.query(
                                uri,
                                arrayOf(
                                    android.provider.OpenableColumns.DISPLAY_NAME,
                                    android.provider.OpenableColumns.SIZE
                                ),
                                null,
                                null,
                                null
                            )?.use { c ->
                                if (c.moveToFirst()) {
                                    val nameIdx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                                    val sizeIdx = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                                    if (nameIdx >= 0) fileName = c.getString(nameIdx) ?: fileName
                                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) fileSize = c.getLong(sizeIdx)
                                }
                            }
                            if (fileSize <= 0L) {
                                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                                    if (afd.length > 0L) fileSize = afd.length
                                }
                            }
                        }
                        val lower = fileName.lowercase(Locale.US)
                        val isVid = lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") || lower.endsWith(".mov")
                        MediaItem(
                            id = uriStr,
                            title = fileName,
                            artist = "Picked File",
                            path = uriStr,
                            duration = 0L,
                            size = fileSize,
                            isVideo = isVid,
                            folderName = "Files"
                        )
                    }
                }
                resolved.forEach { item ->
                    if (extraPickedMedia.none { it.id == item.id }) {
                        extraPickedMedia.add(item)
                    }
                    if (item.id !in selectedIds) {
                        selectedIds.add(item.id)
                    }
                }
                if (resolved.isNotEmpty()) {
                    Toast.makeText(
                        context,
                        if (isHindi) "${resolved.size} फ़ाइलें शेयर लिस्ट में जोड़ी गईं" else "Added ${resolved.size} file(s) to send",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val localDeviceName = remember {
        "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
    }
    var localIpAddress by remember { mutableStateOf("") }
    LaunchedEffect(shareHotspotIp, wifiP2pGroupIp, isShareHotspotActive) {
        val resolved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            WifiDirectTransferEngine.getLocalWifiIpAddress(context)
        }
        if (resolved.isNotBlank()) {
            localIpAddress = resolved
        } else if (shareHotspotIp.isNotBlank()) {
            localIpAddress = shareHotspotIp
        }
    }
    val displayQrIp = localIpAddress.ifBlank { "192.168.43.1" }
    val localPairingCode = remember(displayQrIp) {
        displayQrIp.substringAfterLast('.', "1")
    }
    val transferPort = WifiDirectTransferEngine.DEFAULT_PORT
    val httpSharePort = WifiDirectTransferEngine.HTTP_SHARE_PORT

    val maxSharePhones = 5
    var connectedDeviceName by remember { mutableStateOf("") }
    val connectedPeersList = remember { mutableStateListOf<String>() }
    val connectedPeerObjects = remember { mutableStateListOf<DiscoveredPeerDevice>() }
    var showSuccessConnectBanner by remember { mutableStateOf(false) }
    var successConnectText by remember { mutableStateOf("") }
    var isConnectingHandshake by remember { mutableStateOf(false) }
    var isScanningSubnet by remember { mutableStateOf(false) }
    var connectionErrorText by remember { mutableStateOf<String?>(null) }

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
            HybridShareStage.SEND_CONNECT_RADAR -> {
                WifiDirectTransferEngine.unregisterNsdService(context, WifiDirectTransferEngine.NSD_SHARE_TYPE)
                WifiDirectTransferEngine.stopWifiP2p(context, removeGroup = false)
                WifiDirectTransferEngine.stopShareLocalHotspot()
                stage = HybridShareStage.SEND_MEDIA_PICKER
            }
            HybridShareStage.RECEIVE_LIVE_QR -> {
                isReceivingSession = false
                WifiDirectTransferEngine.unregisterNsdService(context, WifiDirectTransferEngine.NSD_SHARE_TYPE)
                WifiDirectTransferEngine.stopWifiP2p(context, removeGroup = false)
                WifiDirectTransferEngine.cancelAllActiveTransfers()
                WifiDirectTransferEngine.stopShareLocalHotspot()
                WifiDirectTransferEngine.releaseBoundHotspotNetwork(context)
                stage = HybridShareStage.HOME_CHOICE
            }
            HybridShareStage.CONNECTED_TRANSFER -> {
                isReceivingSession = false
                isHttpSharingSession = false
                WifiDirectTransferEngine.unregisterNsdService(context, WifiDirectTransferEngine.NSD_SHARE_TYPE)
                WifiDirectTransferEngine.stopWifiP2p(context, removeGroup = false)
                WifiDirectTransferEngine.cancelAllActiveTransfers()
                WifiDirectTransferEngine.stopShareLocalHotspot()
                WifiDirectTransferEngine.releaseBoundHotspotNetwork(context)
                connectedPeersList.clear()
                connectedPeerObjects.clear()
                connectedDeviceName = ""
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
    var wifiBandInfo by remember { mutableStateOf("") }

    var hasLocationPerm by remember { mutableStateOf(WifiDirectTransferEngine.hasLocationPermissions(context)) }
    var isLocationServiceOn by remember { mutableStateOf(WifiDirectTransferEngine.isLocationServiceEnabled(context)) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    LaunchedEffect(localIpAddress, isShareHotspotActive, isWifiP2pConnected, isWifiRadioOn) {
        wifiBandInfo = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            WifiDirectTransferEngine.getWifiBandInfoLabel(context)
        }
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
            val (wifiOn, latestIp, band) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val wOn = WifiDirectTransferEngine.isWifiOrHotspotEnabled(context)
                val ip = WifiDirectTransferEngine.getLocalWifiIpAddress(context)
                val bandInfo = WifiDirectTransferEngine.getWifiBandInfoLabel(context)
                Triple(wOn, ip, bandInfo)
            }
            isWifiRadioOn = wifiOn
            wifiBandInfo = band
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

    fun ensureBluetoothRadioOnIfPermitted() {
        if (WifiDirectTransferEngine.hasBluetoothPermissions(context) &&
            !WifiDirectTransferEngine.isBluetoothRadioEnabled(context)
        ) {
            promptTurnOnBluetoothRadio()
        }
    }

    // Sequential One-by-One Permission Wizard State (marks each answered step immediately so it NEVER hangs!)
    var pendingActionAfterPermissions by remember { mutableStateOf<(() -> Unit)?>(null) }
    var lastAutoPromptedStepKey by remember { mutableStateOf<String?>(null) }
    var activePromptingStepKey by remember { mutableStateOf<String?>(null) }
    val answeredPermStepKeys = remember { mutableStateListOf<String>() }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val finishedKey = activePromptingStepKey
        finishedKey?.let { key ->
            if (key !in answeredPermStepKeys) {
                answeredPermStepKeys.add(key)
            }
        }
        activePromptingStepKey = null
        refreshAllPermissionsAndRadios()
        if (finishedKey == "BT_NEARBY" || WifiDirectTransferEngine.hasBluetoothPermissions(context)) {
            ensureBluetoothRadioOnIfPermitted()
        }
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
            WifiDirectTransferEngine.clearBluetoothDiscoveryCache()
            WifiDirectTransferEngine.unregisterNsdService(context, WifiDirectTransferEngine.NSD_SHARE_TYPE)
            WifiDirectTransferEngine.stopWifiP2p(context, removeGroup = false)
            WifiDirectTransferEngine.stopShareLocalHotspot()
            WifiDirectTransferEngine.releaseBoundHotspotNetwork(context)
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

        val btPerms = WifiDirectTransferEngine.getRequiredBluetoothPermissions()
        if (!hasBtPerm && btPerms.isNotEmpty() && "BT_NEARBY" !in answeredPermStepKeys) {
            raw.add(
                Triple(
                    "BT_NEARBY",
                    Icons.Default.Bluetooth to btPerms,
                    (if (isHindi) "ब्लूटूथ डिवाइस अनुमति" else "Bluetooth Nearby Devices Permission") to
                        (if (isHindi) "बिना Wi-Fi के भी ब्लूटूथ और QR से तुरंत फ़ाइलें भेजने के लिए" else "For direct QR & Radar file transfer over Bluetooth or Hotspot")
                )
            )
        }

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

        // Only Receiver needs Camera QR Scanner! Sender only displays a QR code.
        if (target == HybridShareStage.RECEIVE_LIVE_QR && !hasCameraPermission && "CAMERA_QR" !in answeredPermStepKeys) {
            raw.add(
                Triple(
                    "CAMERA_QR",
                    Icons.Default.QrCodeScanner to arrayOf(Manifest.permission.CAMERA),
                    (if (isHindi) "कैमरा (लाइव QR स्कैनर)" else "Camera (Live Square QR Scanner)") to
                        (if (isHindi) "सेंडर फ़ोन का लाइव QR कोड स्कैन करने के लिए" else "To scan the Sender phone's single square QR code")
                )
            )
        }

        // Hardware radios (Bluetooth & Offline Hotspot) are auto-engaged silently right upon entry,
        // without blocking the user on a radio-setup wall screen.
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

    fun ensureSenderHotspotReadyIfOffline() {
        scope.launch {
            val shouldStart = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val lanIps = WifiDirectTransferEngine.getAllLocalLanIps(context)
                WifiDirectTransferEngine.shouldAutoStartHotspot(lanIps, isShareHotspotActive)
            }
            if (shouldStart) {
                WifiDirectTransferEngine.startShareLocalHotspot(context, openSettingsOnFail = false)
            }
        }
    }

    fun finishPermissionGateAndOpenTarget() {
        val target = pendingTargetStageAfterPerm ?: HybridShareStage.RECEIVE_LIVE_QR
        pendingTargetStageAfterPerm = null
        lastAutoPromptedStepKey = null
        activePromptingStepKey = null
        ensureBluetoothRadioOnIfPermitted()
        if (target == HybridShareStage.SEND_CONNECT_RADAR) {
            ensureSenderHotspotReadyIfOffline()
        }
        stage = target
    }

    // AUTO-ADVANCE & AUTO-HIDE PERMISSION GATE:
    // The instant all sequential permissions + radios for the target display are ready or answered, remove PERMISSION_GATE
    // and transition automatically to the next display!
    LaunchedEffect(
        stage,
        hasBtPerm,
        hasWifiPerm,
        hasLocationPerm,
        hasCameraPermission,
        isBtRadioOn,
        isLocationServiceOn,
        isWifiRadioOn,
        isShareHotspotActive,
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

    // Battery-friendly monitor on Dispatchers.IO so IP & radio toggles stay fresh only during active share stages
    LaunchedEffect(stage) {
        refreshAllPermissionsAndRadios()
        while (stage == HybridShareStage.PERMISSION_GATE ||
            stage == HybridShareStage.SEND_CONNECT_RADAR ||
            stage == HybridShareStage.RECEIVE_LIVE_QR ||
            stage == HybridShareStage.CONNECTED_TRANSFER
        ) {
            delay(3500L)
            refreshAllPermissionsAndRadios()
        }
    }

    // Sequential 1-by-1 Permission Gate Entry:
    // If all required permissions + radios for targetStage are already ready -> jumps immediately (0ms).
    // Otherwise opens PERMISSION_GATE which prompts one step at a time, hides each as answered,
    // and auto-navigates to targetStage once complete!
    fun enterStageWithPermissionGate(targetStage: HybridShareStage) {
        refreshAllPermissionsAndRadios()
        answeredPermStepKeys.clear()
        val missingSteps = getMissingSequentialPermSteps(targetStage)
        if (missingSteps.isEmpty()) {
            ensureBluetoothRadioOnIfPermitted()
            if (targetStage == HybridShareStage.SEND_CONNECT_RADAR) {
                ensureSenderHotspotReadyIfOffline()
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
            containerColor = if (isSimpleMode) SimpleModeUiState.elevatedSurfaceColor() else Color(0xFF0F172A),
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
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = contrastContentColor(accent))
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
    var peakSpeedMbps by remember { mutableFloatStateOf(0f) }
    val transferItems = remember { mutableStateListOf<TransferQueueEntry>() }

    // Real discovered nearby phones on local Wi-Fi / Hotspot / Bluetooth via UDP beacon + Active TCP Subnet Radar + Bluetooth Radar
    val discoveredPeers = remember { mutableStateListOf<DiscoveredPeerDevice>() }

    // Strictly ONE Unified Square Live QR Code Matrix encoding the phone's real Bluetooth name + Local IP + BLE L2CAP PSM
    val localBluetoothName by produceState(initialValue = localDeviceName, hasBtPerm, isBtRadioOn) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            WifiDirectTransferEngine.getLocalBluetoothName(context).ifBlank { localDeviceName }
        }
    }
    var ownIpv4Set by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(localIpAddress, stage) {
        ownIpv4Set = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            WifiDirectTransferEngine.getAllOwnIpv4Addresses(context)
        }
    }
    var senderBlePsm by remember { mutableIntStateOf(WifiDirectTransferEngine.activeSenderBleL2capPsm) }
    LaunchedEffect(stage, isHttpSharingSession) {
        while (stage == HybridShareStage.SEND_CONNECT_RADAR || isHttpSharingSession) {
            senderBlePsm = WifiDirectTransferEngine.activeSenderBleL2capPsm
            delay(600L)
        }
    }
    val liveQrPayload = remember(
        localBluetoothName,
        displayQrIp,
        senderBlePsm,
        isShareHotspotActive,
        shareHotspotSsid,
        shareHotspotPass
    ) {
        WifiDirectTransferEngine.buildShareQrPayload(
            deviceName = localBluetoothName,
            ip = displayQrIp,
            port = transferPort,
            blePsm = senderBlePsm,
            hotspotSsid = if (isShareHotspotActive) shareHotspotSsid else "",
            hotspotPass = if (isShareHotspotActive) shareHotspotPass else ""
        )
    }
    val qrMatrix = remember(liveQrPayload) {
        WifiDirectTransferEngine.generateLiveQrMatrix(liveQrPayload, 0)
    }

    fun registerDiscoveredPeer(peer: DiscoveredPeerDevice) {
        if (peer.ipAddress.isBlank() || peer.ipAddress == "127.0.0.1") return
        val isBtPeer = peer.ipAddress.startsWith("bt://")
        val isP2pPeer = peer.ipAddress.startsWith("p2p://")
        if (!isBtPeer && !isP2pPeer) {
            val ownIps = ownIpv4Set + localIpAddress
            if (peer.ipAddress in ownIps) return
        }
        val existingIdx = discoveredPeers.indexOfFirst {
            it.ipAddress == peer.ipAddress ||
                (it.deviceName.equals(peer.deviceName, ignoreCase = true) && peer.deviceName.isNotBlank())
        }
        if (existingIdx >= 0) {
            val existing = discoveredPeers[existingIdx]
            val existingIsTcp = !existing.ipAddress.startsWith("bt://") &&
                !existing.ipAddress.startsWith("p2p://") &&
                existing.bluetoothDevice == null
            if (existingIsTcp && (isBtPeer || isP2pPeer)) return // Preserve direct TCP peer over BT/unformed P2P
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
            launch {
                WifiDirectTransferEngine.scanBluetoothDevicesForRadar(
                    context = context,
                    onPeerDiscovered = { btPeer -> registerDiscoveredPeer(btPeer) }
                )
            }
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

    fun rememberConnectedPeerObject(peer: DiscoveredPeerDevice) {
        val exists = connectedPeerObjects.any {
            it.ipAddress == peer.ipAddress ||
                (it.deviceName.equals(peer.deviceName, ignoreCase = true) && peer.deviceName.isNotBlank())
        }
        if (!exists && connectedPeerObjects.size < maxSharePhones) {
            connectedPeerObjects.add(peer)
        }
    }

    fun connectAndSendToRealPeer(peer: DiscoveredPeerDevice) {
        val chosenMedia = combinedShareMedia.filter { it.id in selectedIds }
        if (chosenMedia.isEmpty()) return
        if (isConnectingHandshake) return

        isConnectingHandshake = true
        connectionErrorText = null
        rememberConnectedPeerObject(peer)

        scope.launch {
            val preparedQueue = chosenMedia.map { item ->
                TransferQueueEntry(
                    id = item.id,
                    title = item.cleanTitle,
                    sizeText = item.formattedSize,
                    isVideo = item.isVideo,
                    progress = 0f,
                    statusText = "Waiting...",
                    bytesTransferred = 0L,
                    totalBytes = item.size.coerceAtLeast(0L)
                )
            }

            val success = WifiDirectTransferEngine.connectAndSendToPeerSmart(
                context = context,
                targetPeer = peer,
                senderDeviceName = localBluetoothName,
                items = chosenMedia,
                onHandshakeConnected = { receiverAckName ->
                    isConnectingHandshake = false
                    peakSpeedMbps = 0f
                    transferItems.clear()
                    transferItems.addAll(preparedQueue)
                    registerConnectedPeerAndCelebrate(receiverAckName)
                    Toast.makeText(
                        context,
                        if (isHindi) "✅ सफलतापूर्वक कनेक्ट हो गया! ट्रांसफर शुरू..." else "✅ Successfully Connected! Transfer started...",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onProgress = { idx, transferred, total, speedMbps ->
                    val progress = if (total > 0L) (transferred.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 1f
                    currentSpeedMbps = speedMbps
                    if (speedMbps > peakSpeedMbps) peakSpeedMbps = speedMbps
                    if (idx in transferItems.indices) {
                        val old = transferItems[idx]
                        transferItems[idx] = old.copy(
                            progress = progress,
                            bytesTransferred = transferred,
                            totalBytes = total,
                            statusText = if (progress >= 1f) "Sent • 100%" else "Sending • ${(progress * 100).toInt()}%"
                        )
                    }
                }
            )

            isConnectingHandshake = false
            if (!success && stage != HybridShareStage.CONNECTED_TRANSFER) {
                connectionErrorText = if (isHindi) {
                    "दूसरे फ़ोन (${peer.deviceName}) से कनेक्ट नहीं हो सका। सुनिश्चित करें कि दूसरे फ़ोन पर 'Receive' खुला है और Bluetooth/Hotspot चालू है।"
                } else {
                    "Could not connect to ${peer.deviceName}. Ensure 'Receive' is open on the other phone with Bluetooth or Hotspot ON."
                }
            } else if (success) {
                currentSpeedMbps = 0f
            }
        }
    }

    // Allows a Receiver phone to initiate connection by scanning the Sender's QR code or tapping the Sender on the Receiver's Compact Bottom Radar:
    // Automatically transfers over Wi-Fi/Hotspot TCP OR Bluetooth RFCOMM!
    fun connectFromReceiverToSender(senderPeer: DiscoveredPeerDevice) {
        if (isConnectingHandshake) return
        isConnectingHandshake = true
        connectionErrorText = null
        if (senderPeer.hotspotSsid.isNotBlank()) {
            Toast.makeText(
                context,
                if (isHindi) "हॉटस्पॉट (${senderPeer.hotspotSsid}) से ऑटो-कनेक्ट हो रहा है..." else "Auto-joining Hotspot (${senderPeer.hotspotSsid})...",
                Toast.LENGTH_SHORT
            ).show()
        }
        scope.launch {
            val freshIp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                WifiDirectTransferEngine.getLocalWifiIpAddress(context)
            }
            if (freshIp.isNotBlank()) localIpAddress = freshIp
            val pulled = WifiDirectTransferEngine.connectAndReceiveFromSenderSmart(
                context = context,
                senderPeer = senderPeer,
                receiverDeviceName = localBluetoothName,
                localIp = localIpAddress,
                port = transferPort,
                onClientConnected = { peerNameAndTransport ->
                    isConnectingHandshake = false
                    currentSpeedMbps = 0f
                    registerConnectedPeerAndCelebrate(peerNameAndTransport)
                    Toast.makeText(
                        context,
                        if (isHindi) "✅ सफलतापूर्वक कनेक्ट हो गया: $peerNameAndTransport" else "✅ Successfully Connected: $peerNameAndTransport",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onFileProgress = { fileName, transferred, total, speedMbps ->
                    val progress = if (total > 0L) (transferred.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 1f
                    currentSpeedMbps = speedMbps
                    if (speedMbps > peakSpeedMbps) peakSpeedMbps = speedMbps
                    val idx = transferItems.indexOfFirst { it.id == fileName }
                    val entry = TransferQueueEntry(
                        id = fileName,
                        title = fileName,
                        sizeText = String.format(Locale.US, "%.1f MB", total / (1024.0 * 1024.0)),
                        isVideo = fileName.endsWith(".mp4", true) || fileName.endsWith(".mkv", true) || fileName.endsWith(".webm", true),
                        progress = progress,
                        statusText = if (progress >= 1f) "Saved • 100%" else "Receiving • ${(progress * 100).toInt()}%",
                        bytesTransferred = transferred,
                        totalBytes = total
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
            isConnectingHandshake = false
            if (!pulled && stage != HybridShareStage.CONNECTED_TRANSFER) {
                connectionErrorText = if (isHindi) {
                    "सेंडर फ़ोन (${senderPeer.deviceName}) से कनेक्ट नहीं हो सका। सुनिश्चित करें कि दोनों फ़ोन में ब्लूटूथ या Hotspot चालू है।"
                } else {
                    "Could not reach Sender (${senderPeer.deviceName}). Ensure Bluetooth or Hotspot/Wi-Fi is turned ON on both phones."
                }
            } else if (pulled) {
                currentSpeedMbps = 0f
            }
        }
    }

    // 1. Receiver TCP + Bluetooth Servers: tied to isReceivingSession so switching to CONNECTED_TRANSFER never kills active transfers!
    LaunchedEffect(isReceivingSession) {
        if (isReceivingSession) {
            fun handleIncomingFileProgress(fileName: String, transferred: Long, total: Long, speedMbps: Float) {
                val progress = if (total > 0L) (transferred.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 1f
                currentSpeedMbps = speedMbps
                if (speedMbps > peakSpeedMbps) peakSpeedMbps = speedMbps
                val idx = transferItems.indexOfLast { it.title == fileName && it.progress < 1f }
                    .takeIf { it >= 0 }
                    ?: transferItems.indexOfLast { it.title == fileName }
                val entry = TransferQueueEntry(
                    id = if (idx >= 0) transferItems[idx].id else "${fileName}_${System.currentTimeMillis()}",
                    title = fileName,
                    sizeText = String.format(Locale.US, "%.1f MB", total / (1024.0 * 1024.0)),
                    isVideo = fileName.endsWith(".mp4", true) || fileName.endsWith(".mkv", true) || fileName.endsWith(".webm", true),
                    progress = progress,
                    statusText = if (progress >= 1f) "Saved • 100%" else "Receiving • ${(progress * 100).toInt()}%",
                    bytesTransferred = transferred,
                    totalBytes = total
                )
                if (idx >= 0 && (transferItems[idx].progress < 1f || progress >= 1f)) {
                    transferItems[idx] = entry
                } else {
                    transferItems.add(entry)
                }
            }

            launch {
                WifiDirectTransferEngine.startReceiverBluetoothServer(
                    context = context,
                    receiverDeviceName = localBluetoothName,
                    onClientConnected = { clientNameAndTransport ->
                        currentSpeedMbps = 0f
                        registerConnectedPeerAndCelebrate(clientNameAndTransport)
                        Toast.makeText(
                            context,
                            if (isHindi) "✅ ब्लूटूथ से कनेक्ट हो गया: $clientNameAndTransport" else "✅ Connected via Bluetooth: $clientNameAndTransport",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onFileProgress = ::handleIncomingFileProgress,
                    onFileSaved = { savedFile ->
                        Toast.makeText(
                            context,
                            if (isHindi) "गैलरी में सेव हो गया: ${savedFile.name}" else "Saved to Downloads/HybridShare: ${savedFile.name}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
            }

            WifiDirectTransferEngine.startReceiverSocketServer(
                context = context,
                receiverDeviceName = localBluetoothName,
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
                onFileProgress = ::handleIncomingFileProgress,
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

    // 2. UDP Presence Broadcast + mDNS Zero-Conf + Wi-Fi Direct 5GHz + Subnet TCP + BLE Radar
    LaunchedEffect(
        stage == HybridShareStage.RECEIVE_LIVE_QR || stage == HybridShareStage.SEND_CONNECT_RADAR,
        localIpAddress,
        isShareHotspotActive,
        shareHotspotSsid,
        hasBtPerm,
        isBtRadioOn
    ) {
        if (stage == HybridShareStage.RECEIVE_LIVE_QR || stage == HybridShareStage.SEND_CONNECT_RADAR) {
            connectionErrorText = null
            // A0. Register Android NsdManager Zero-Conf Service (_hybridshare._tcp.)
            WifiDirectTransferEngine.registerNsdService(
                context = context,
                serviceType = WifiDirectTransferEngine.NSD_SHARE_TYPE,
                serviceName = "HybridShare_${localBluetoothName.take(20)}",
                port = transferPort,
                attributes = WifiDirectTransferEngine.buildNsdAttributes(
                    deviceName = localBluetoothName,
                    ip = displayQrIp,
                    tcpPort = transferPort,
                    blePsm = senderBlePsm.takeIf { it > 0 } ?: WifiDirectTransferEngine.activeReceiverBleL2capPsm,
                    hotspotSsid = if (isShareHotspotActive) shareHotspotSsid else "",
                    hotspotPass = if (isShareHotspotActive) shareHotspotPass else ""
                )
            )
            // A1. Discover mDNS peers on local Wi-Fi / Hotspot / Wi-Fi Direct interfaces
            launch {
                WifiDirectTransferEngine.discoverNsdServices(
                    context = context,
                    serviceType = WifiDirectTransferEngine.NSD_SHARE_TYPE
                ) { hostIp, port, resolvedName, attrs ->
                    registerDiscoveredPeer(
                        DiscoveredPeerDevice(
                            deviceName = resolvedName.ifBlank { "Peer ($hostIp)" },
                            ipAddress = hostIp,
                            port = port,
                            discoveryMethod = if (!attrs["hs"].isNullOrBlank()) "Hotspot mDNS" else "Wi-Fi mDNS",
                            bleL2capPsm = attrs["psm"]?.toIntOrNull() ?: 0,
                            hotspotSsid = attrs["hs"].orEmpty(),
                            hotspotPass = attrs["hp"].orEmpty()
                        )
                    )
                }
            }
            // A2. Discover Wi-Fi Direct 5 GHz peers (WifiP2pManager) even without shared router
            launch {
                WifiDirectTransferEngine.startWifiP2pDiscovery(
                    context = context,
                    onPeerDiscovered = { p2pPeer -> registerDiscoveredPeer(p2pPeer) },
                    onConnectedGroupIp = { goIp ->
                        if (goIp.isNotBlank()) {
                            val fresh = WifiDirectTransferEngine.getLocalWifiIpAddress(context)
                            if (fresh.isNotBlank()) localIpAddress = fresh
                        }
                    }
                )
            }
            // A3. Broadcast our presence over UDP + direct gateway unicasts
            launch {
                WifiDirectTransferEngine.broadcastReceiverPresence(
                    deviceName = localBluetoothName,
                    localIp = displayQrIp,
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
            // C. Sweep BLE beacons gently (classic discovery throttled internally) + Priority LAN TCP Radar
            launch {
                while (stage == HybridShareStage.RECEIVE_LIVE_QR || stage == HybridShareStage.SEND_CONNECT_RADAR) {
                    WifiDirectTransferEngine.scanBluetoothDevicesForRadar(
                        context = context,
                        onPeerDiscovered = { btPeer -> registerDiscoveredPeer(btPeer) }
                    )
                    delay(6500L)
                }
            }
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
                    delay(if (discoveredPeers.isEmpty()) 1600L else 2800L)
                }
            }
        }
    }

    // 3A. Embedded HTTP Direct Server + Sender TCP PULL_STREAM Server + Sender Bluetooth RFCOMM Server
    //     Keyed strictly on isHttpSharingSession so IP/Hotspot toggles NEVER kill live connected sockets!
    LaunchedEffect(isHttpSharingSession) {
        if (isHttpSharingSession) {
            fun prepareSenderTransferQueue(): List<MediaItem> {
                val chosen = combinedShareMedia.filter { it.id in selectedIds }
                val allCompleted = transferItems.isNotEmpty() && transferItems.all { it.progress >= 1f }
                if ((transferItems.isEmpty() || allCompleted) && chosen.isNotEmpty()) {
                    transferItems.clear()
                    val stamp = System.currentTimeMillis()
                    transferItems.addAll(
                        chosen.map { item ->
                            TransferQueueEntry(
                                id = "${item.id}_$stamp",
                                title = item.cleanTitle,
                                sizeText = item.formattedSize,
                                isVideo = item.isVideo,
                                progress = 0f,
                                statusText = "Sending...",
                                totalBytes = item.size.coerceAtLeast(0L)
                            )
                        }
                    )
                }
                return chosen
            }

            launch {
                WifiDirectTransferEngine.startSenderControlServer(
                    context = context,
                    senderDeviceName = localBluetoothName,
                    port = transferPort,
                    itemsProvider = { combinedShareMedia.filter { it.id in selectedIds } },
                    onHandshakeConnected = { receiverLabel ->
                        peakSpeedMbps = 0f
                        prepareSenderTransferQueue()
                        registerConnectedPeerAndCelebrate(receiverLabel)
                        Toast.makeText(
                            context,
                            if (isHindi) "✅ सफलतापूर्वक कनेक्ट हो गया: $receiverLabel" else "✅ Successfully Connected: $receiverLabel",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onProgress = { idx, transferred, total, speedMbps ->
                        val progress = if (total > 0L) (transferred.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 1f
                        currentSpeedMbps = speedMbps
                        if (speedMbps > peakSpeedMbps) peakSpeedMbps = speedMbps
                        if (idx in transferItems.indices) {
                            val old = transferItems[idx]
                            transferItems[idx] = old.copy(
                                progress = progress,
                                bytesTransferred = transferred,
                                totalBytes = total,
                                statusText = if (progress >= 1f) "Sent • 100%" else "Sending • ${(progress * 100).toInt()}%"
                            )
                        }
                    },
                    onReceiverRequestedPull = { receiverPeer ->
                        registerDiscoveredPeer(receiverPeer)
                        rememberConnectedPeerObject(receiverPeer)
                        connectAndSendToRealPeer(receiverPeer)
                    }
                )
            }

            launch {
                WifiDirectTransferEngine.startSenderBluetoothServer(
                    context = context,
                    senderDeviceName = localBluetoothName,
                    itemsProvider = { combinedShareMedia.filter { it.id in selectedIds } },
                    onHandshakeConnected = { receiverLabel ->
                        peakSpeedMbps = 0f
                        prepareSenderTransferQueue()
                        registerConnectedPeerAndCelebrate(receiverLabel)
                        Toast.makeText(
                            context,
                            if (isHindi) "✅ ब्लूटूथ से सफलतापूर्वक कनेक्ट हो गया: $receiverLabel" else "✅ Successfully Connected via Bluetooth: $receiverLabel",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onProgress = { idx, transferred, total, speedMbps ->
                        val progress = if (total > 0L) (transferred.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 1f
                        currentSpeedMbps = speedMbps
                        if (speedMbps > peakSpeedMbps) peakSpeedMbps = speedMbps
                        if (idx in transferItems.indices) {
                            val old = transferItems[idx]
                            transferItems[idx] = old.copy(
                                progress = progress,
                                bytesTransferred = transferred,
                                totalBytes = total,
                                statusText = if (progress >= 1f) "Sent • 100%" else "Sending (BT) • ${(progress * 100).toInt()}%"
                            )
                        }
                    }
                )
            }

            WifiDirectTransferEngine.startHttpDirectShareServer(
                senderDeviceName = localBluetoothName,
                itemsProvider = { combinedShareMedia.filter { it.id in selectedIds } },
                port = httpSharePort,
                context = context,
                onBrowserClientConnected = { clientIp, fileName ->
                    val chosen = combinedShareMedia.filter { it.id in selectedIds }
                    if (transferItems.isEmpty() && chosen.isNotEmpty()) {
                        transferItems.addAll(
                            chosen.map { item ->
                                val matched = fileName.isNotBlank() && fileName == item.cleanTitle
                                TransferQueueEntry(
                                    id = item.id,
                                    title = item.cleanTitle,
                                    sizeText = item.formattedSize,
                                    isVideo = item.isVideo,
                                    progress = if (matched) 1f else 0f,
                                    statusText = if (matched) "Shared • 100%" else "Waiting...",
                                    bytesTransferred = if (matched) item.size.coerceAtLeast(0L) else 0L,
                                    totalBytes = item.size.coerceAtLeast(0L)
                                )
                            }
                        )
                    } else if (fileName.isNotBlank()) {
                        val idx = transferItems.indexOfFirst { it.title == fileName }
                        if (idx >= 0) {
                            val old = transferItems[idx]
                            transferItems[idx] = old.copy(
                                progress = 1f,
                                bytesTransferred = old.totalBytes,
                                statusText = "Shared • 100%"
                            )
                        }
                    }
                    registerConnectedPeerAndCelebrate("Web ($clientIp)")
                    Toast.makeText(
                        context,
                        if (isHindi) "✅ सफलतापूर्वक कनेक्ट हो गया ($clientIp)" else "✅ Successfully Connected ($clientIp)",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onBrowserFileUploaded = { uploadedFile ->
                    val sizeMb = String.format(Locale.US, "%.1f MB", uploadedFile.length() / (1024.0 * 1024.0))
                    val entry = TransferQueueEntry(
                        id = "web_${uploadedFile.name}_${System.currentTimeMillis()}",
                        title = uploadedFile.name,
                        sizeText = sizeMb,
                        isVideo = uploadedFile.name.endsWith(".mp4", true) || uploadedFile.name.endsWith(".mkv", true),
                        progress = 1f,
                        statusText = "Uploaded • 100%",
                        bytesTransferred = uploadedFile.length(),
                        totalBytes = uploadedFile.length()
                    )
                    transferItems.add(0, entry)
                    Toast.makeText(
                        context,
                        if (isHindi) "वेब से फ़ाइल प्राप्त हुई: ${uploadedFile.name}" else "Received from Web: ${uploadedFile.name}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
    }

    val rootBgModifier = if (isSimpleMode) {
        Modifier.background(SimpleModeUiState.bgColor())
    } else {
        Modifier.background(
            Brush.verticalGradient(
                listOf(
                    Color(0xFF070F1E),
                    Color(0xFF0B162C),
                    Color(0xFF040710)
                )
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(rootBgModifier)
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
                    size = 48.dp,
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
                            HybridShareStage.SEND_CONNECT_RADAR -> {
                                WifiDirectTransferEngine.unregisterNsdService(context, WifiDirectTransferEngine.NSD_SHARE_TYPE)
                                WifiDirectTransferEngine.stopWifiP2p(context, removeGroup = false)
                                WifiDirectTransferEngine.stopShareLocalHotspot()
                                stage = HybridShareStage.SEND_MEDIA_PICKER
                            }
                            HybridShareStage.RECEIVE_LIVE_QR -> {
                                isReceivingSession = false
                                WifiDirectTransferEngine.unregisterNsdService(context, WifiDirectTransferEngine.NSD_SHARE_TYPE)
                                WifiDirectTransferEngine.stopWifiP2p(context, removeGroup = false)
                                WifiDirectTransferEngine.cancelAllActiveTransfers()
                                WifiDirectTransferEngine.stopShareLocalHotspot()
                                WifiDirectTransferEngine.releaseBoundHotspotNetwork(context)
                                stage = HybridShareStage.HOME_CHOICE
                            }
                            HybridShareStage.CONNECTED_TRANSFER -> {
                                isReceivingSession = false
                                isHttpSharingSession = false
                                WifiDirectTransferEngine.unregisterNsdService(context, WifiDirectTransferEngine.NSD_SHARE_TYPE)
                                WifiDirectTransferEngine.stopWifiP2p(context, removeGroup = false)
                                WifiDirectTransferEngine.cancelAllActiveTransfers()
                                WifiDirectTransferEngine.stopShareLocalHotspot()
                                WifiDirectTransferEngine.releaseBoundHotspotNetwork(context)
                                connectedPeersList.clear()
                                connectedPeerObjects.clear()
                                connectedDeviceName = ""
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
                        text = localBluetoothName,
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
                    size = 48.dp,
                    iconSize = 18.dp,
                    tintColor = secondary,
                    glowColor = secondary,
                    testTag = "share_system_btn",
                    onClick = {
                        val chosen = combinedShareMedia.filter { it.id in selectedIds }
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
                val wifiBandBadge = remember(wifiBandInfo, isShareHotspotActive, isWifiP2pConnected, isWifiRadioOn, isHindi) {
                    val band = wifiBandInfo
                    when {
                        isWifiP2pConnected -> "Wi-Fi Direct 5G"
                        isShareHotspotActive -> if (isHindi) "हॉटस्पॉट चालू" else "Hotspot ON"
                        band.isNotBlank() -> band
                        isWifiRadioOn -> "Wi-Fi Ready"
                        else -> if (isHindi) "Wi-Fi बंद" else "Wi-Fi Off"
                    }
                }
                val plateSurface = if (isSimpleMode) SimpleModeUiState.surfaceColor() else Color(0xFF0E1726)

                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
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
                        text = if (isHindi) "बिना इंटरनेट • डायरेक्ट QR और रडार" else "No internet • Direct QR & Radar Transfer",
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(22.dp))

                    // Strictly 2 Clean Flagship Plates: SEND & RECEIVE
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // SEND PLATE -> Goes directly to clean File Picker
                        Surface(
                            onClick = { stage = HybridShareStage.SEND_MEDIA_PICKER },
                            color = plateSurface,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(236.dp)
                                .border(1.2.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                                .testTag("share_send_big_btn")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceEvenly
                            ) {
                                Box(
                                    modifier = Modifier.size(86.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        drawCircle(
                                            color = accent.copy(alpha = 0.16f),
                                            radius = (size.minDimension / 2f) * orbPulse
                                        )
                                        drawCircle(
                                            color = accent.copy(alpha = 0.45f),
                                            radius = (size.minDimension / 2f) * 0.84f,
                                            style = Stroke(width = 1.6.dp.toPx())
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .background(accent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ArrowUpward,
                                            contentDescription = "Send",
                                            tint = contrastContentColor(accent),
                                            modifier = Modifier.size(32.dp)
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
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // RECEIVE PLATE -> Checks permissions & radios cleanly -> Opens Scanner + Radar
                        Surface(
                            onClick = { enterStageWithPermissionGate(HybridShareStage.RECEIVE_LIVE_QR) },
                            color = plateSurface,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(236.dp)
                                .border(1.2.dp, secondary.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                                .testTag("share_receive_big_btn")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceEvenly
                            ) {
                                Box(
                                    modifier = Modifier.size(86.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        drawCircle(
                                            color = secondary.copy(alpha = 0.16f),
                                            radius = (size.minDimension / 2f) * orbPulse
                                        )
                                        drawCircle(
                                            color = secondary.copy(alpha = 0.45f),
                                            radius = (size.minDimension / 2f) * 0.84f,
                                            style = Stroke(width = 1.6.dp.toPx())
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .background(secondary),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ArrowDownward,
                                            contentDescription = "Receive",
                                            tint = contrastContentColor(secondary),
                                            modifier = Modifier.size(32.dp)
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
                                        text = if (isHindi) "स्कैनर + रडार" else "QR Scanner + Radar",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = secondary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Slim Dual-Radio Readiness Plate (Wi-Fi / 5GHz + Bluetooth)
                    Surface(
                        onClick = { refreshAllPermissionsAndRadios() },
                        color = plateSurface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                            .testTag("share_radio_status_plate")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Wifi,
                                    contentDescription = "Wi-Fi Status",
                                    tint = if (isWifiRadioOn || isShareHotspotActive || isWifiP2pConnected) accent else Color.White.copy(alpha = 0.45f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = wifiBandBadge,
                                    color = if (isWifiRadioOn || isShareHotspotActive || isWifiP2pConnected) Color.White else Color.White.copy(alpha = 0.6f),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isBtRadioOn) Icons.Default.BluetoothConnected else Icons.Default.Bluetooth,
                                    contentDescription = "Bluetooth Status",
                                    tint = if (isBtRadioOn) bluetoothBlue else Color.White.copy(alpha = 0.45f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (isBtRadioOn) "BT Ready" else if (isHindi) "BT बंद" else "BT Off",
                                    color = if (isBtRadioOn) bluetoothBlue else Color.White.copy(alpha = 0.55f),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }

            // =====================================================================
            // 1B. SEQUENTIAL ONE-BY-ONE PERMISSION & RADIO SETUP WIZARD
            //     (Handles Bluetooth, Wi-Fi/Hotspot, Location & Camera cleanly BEFORE entering Send/Receive!)
            // =====================================================================
            HybridShareStage.PERMISSION_GATE -> {
                val target = pendingTargetStageAfterPerm ?: HybridShareStage.RECEIVE_LIVE_QR
                val targetIsSend = target == HybridShareStage.SEND_CONNECT_RADAR
                val gateAccent = if (targetIsSend) accent else secondary
                val missingSteps = getMissingSequentialPermSteps(target)
                val currentStep = missingSteps.firstOrNull()

                // Automatically request the current single permission or radio toggle one-by-one!
                LaunchedEffect(currentStep?.key) {
                    if (currentStep != null && lastAutoPromptedStepKey != currentStep.key) {
                        lastAutoPromptedStepKey = currentStep.key
                        activePromptingStepKey = currentStep.key
                        delay(110L)
                        if (currentStep.permissions.isNotEmpty()) {
                            runCatching {
                                multiPermissionLauncher.launch(currentStep.permissions)
                            }.onFailure {
                                if (currentStep.key !in answeredPermStepKeys) {
                                    answeredPermStepKeys.add(currentStep.key)
                                }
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
                                            "स्टेप 1 / ${missingSteps.size} बाकी • तैयार करें"
                                        } else {
                                            "SETUP • ${missingSteps.size} STEP${if (missingSteps.size > 1) "S" else ""} LEFT"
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
                                        "चालू होते ही यह अपने-आप हट जाएगा और अगली स्क्रीन खुल जाएगी"
                                    } else {
                                        "Auto-hides immediately when ready and opens cleanly"
                                    },
                                    color = gateAccent.copy(alpha = 0.90f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )

                                Spacer(modifier = Modifier.height(18.dp))

                                run {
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
                                            contentColor = contrastContentColor(gateAccent)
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

                                    Spacer(modifier = Modifier.height(8.dp))

                                    OutlinedButton(
                                        onClick = { WifiDirectTransferEngine.openAppPermissionSettings(context) },
                                        border = androidx.compose.foundation.BorderStroke(1.dp, gateAccent.copy(alpha = 0.45f)),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("share_open_app_settings_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Settings,
                                            contentDescription = null,
                                            tint = gateAccent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (isHindi) "फ़ोन सेटिंग्स से अनुमति दें" else "Open App Settings",
                                            color = gateAccent,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(4.dp))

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
                val pickerSurface = if (isSimpleMode) SimpleModeUiState.surfaceColor() else Color(0xFF0E1726)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Row 1: Primary Category Plates (Unclipped on narrow screens)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isVidSelected = mediaPickerTab == 0
                        Surface(
                            onClick = { mediaPickerTab = 0 },
                            color = if (isVidSelected) accent.copy(alpha = 0.20f) else pickerSurface,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .border(
                                    1.2.dp,
                                    if (isVidSelected) accent else Color.White.copy(alpha = 0.14f),
                                    RoundedCornerShape(16.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Videocam,
                                    contentDescription = null,
                                    tint = if (isVidSelected) accent else Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "$videosLabel (${videos.size})",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        val isAudioSelected = mediaPickerTab == 1
                        Surface(
                            onClick = { mediaPickerTab = 1 },
                            color = if (isAudioSelected) secondary.copy(alpha = 0.20f) else pickerSurface,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .border(
                                    1.2.dp,
                                    if (isAudioSelected) secondary else Color.White.copy(alpha = 0.14f),
                                    RoundedCornerShape(16.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = if (isAudioSelected) secondary else Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "$musicLabel (${audios.size})",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Row 2: + Any File | Select All / Clear | Selected Count Plate
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                runCatching { anyFilePickerLauncher.launch(arrayOf("*/*")) }
                            },
                            color = amberGold.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .border(1.dp, amberGold.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                                .testTag("share_pick_any_file_btn")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AttachFile,
                                    contentDescription = null,
                                    tint = amberGold,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (extraPickedMedia.isNotEmpty()) {
                                        if (isHindi) "+${extraPickedMedia.size} फ़ाइल" else "+${extraPickedMedia.size} Files"
                                    } else {
                                        if (isHindi) "अन्य फ़ाइल" else "Any File"
                                    },
                                    color = amberGold,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        val allVisibleSelected = activeList.isNotEmpty() && activeList.all { it.id in selectedIds }
                        Surface(
                            onClick = {
                                if (allVisibleSelected) {
                                    activeList.forEach { selectedIds.remove(it.id) }
                                } else {
                                    activeList.forEach { if (it.id !in selectedIds) selectedIds.add(it.id) }
                                }
                            },
                            color = pickerSurface,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .border(1.dp, accent.copy(alpha = 0.40f), RoundedCornerShape(14.dp))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (allVisibleSelected) {
                                        if (isHindi) "सब हटाएं" else "Clear All"
                                    } else {
                                        if (isHindi) "सब चुनें" else "Select All"
                                    },
                                    color = accent,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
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

                if (activeList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = pickerSurface,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (mediaPickerSearch.isNotBlank()) Icons.Default.SearchOff else Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = if (mediaPickerSearch.isNotBlank()) {
                                        if (isHindi) "\"$mediaPickerSearch\" के लिए कोई मीडिया नहीं मिला" else "No matches for \"$mediaPickerSearch\""
                                    } else {
                                        if (isHindi) "इस टैब में कोई मीडिया नहीं मिला" else "No media files found in this tab"
                                    },
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp,
                                    textAlign = TextAlign.Center
                                )
                                OutlinedButton(
                                    onClick = {
                                        if (mediaPickerSearch.isNotBlank()) {
                                            mediaPickerSearch = ""
                                        } else {
                                            runCatching { anyFilePickerLauncher.launch(arrayOf("*/*")) }
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text(
                                        text = if (mediaPickerSearch.isNotBlank()) {
                                            if (isHindi) "खोज साफ़ करें" else "Clear Search"
                                        } else {
                                            if (isHindi) "फ़ोन से फ़ाइल चुनें" else "Pick Any File"
                                        },
                                        color = accent,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        items(activeList, key = { it.id }) { item ->
                            val isSelected = item.id in selectedIds
                            Surface(
                                onClick = {
                                    if (isSelected) selectedIds.remove(item.id)
                                    else selectedIds.add(item.id)
                                },
                                color = if (isSelected) accent.copy(alpha = 0.16f) else pickerSurface,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        if (isSelected) accent.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.10f),
                                        RoundedCornerShape(16.dp)
                                    )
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
                                            color = Color.White.copy(alpha = 0.65f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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
                                            checkmarkColor = contrastContentColor(accent)
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                // Single Clean Full-Width Primary Send Action Button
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
                        contentColor = contrastContentColor(accent)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .height(52.dp)
                        .testTag("proceed_send_radar_btn")
                ) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${if (isHindi) "भेजें" else "Send"} (${selectedIds.size})",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp
                    )
                }
            }

            // =====================================================================
            // 3. SENDER SCREEN: STRICTLY 2 THINGS ONLY -> (1) SQUARE LIVE QR CODE + (2) INTERACTIVE SONAR RADAR SYSTEM
            // =====================================================================
            HybridShareStage.SEND_CONNECT_RADAR -> {
                val sendPlateColor = if (isSimpleMode) SimpleModeUiState.surfaceColor() else Color(0xFF0E1726)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 18.dp)
                ) {
                    if (isConnectingHandshake) {
                        item(key = "sender_connecting_plate") {
                            Surface(
                                color = accent.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = accent,
                                        strokeWidth = 2.2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (isHindi) "सीधा हाई-स्पीड कनेक्शन जुड़ रहा है..." else "Establishing direct high-speed transfer...",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    if (connectedPeerObjects.isNotEmpty()) {
                        item(key = "sender_quick_push_connected") {
                            Button(
                                onClick = {
                                    connectedPeerObjects.firstOrNull()?.let { targetPeer ->
                                        connectAndSendToRealPeer(targetPeer)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = secondary,
                                    contentColor = contrastContentColor(secondary)
                                ),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("share_quick_push_connected_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isHindi) {
                                        "जुड़े फ़ोन (${connectedPeerObjects.first().deviceName}) को अभी भेजें (${selectedIds.size})"
                                    } else {
                                        "Send Now to ${connectedPeerObjects.first().deviceName} (${selectedIds.size})"
                                    },
                                    fontWeight = FontWeight.Black,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // 1. SINGLE SQUARE LIVE QR CODE PLATE
                    item(key = "sender_single_qr_card") {
                        Surface(
                            color = sendPlateColor,
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.2.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = localBluetoothName,
                                            color = Color.White,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val senderBandLabel = remember(wifiBandInfo, isShareHotspotActive, isWifiP2pConnected, isHindi) {
                                            val band = wifiBandInfo
                                            when {
                                                isWifiP2pConnected -> band.ifBlank { "Wi-Fi Direct 5G" }
                                                isShareHotspotActive -> band.ifBlank { "Hotspot Direct" }
                                                band.isNotBlank() -> "$band + BT"
                                                else -> if (isHindi) "Wi-Fi Direct + BT ऑटो" else "Wi-Fi Direct + BT Auto"
                                            }
                                        }
                                        Text(
                                            text = senderBandLabel,
                                            color = accent,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Surface(
                                            color = accent.copy(alpha = 0.18f),
                                            shape = RoundedCornerShape(50)
                                        ) {
                                            Text(
                                                text = if (isHindi) "${selectedIds.size} फ़ाइल" else "${selectedIds.size} Files",
                                                color = accent,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                        Surface(
                                            color = secondary.copy(alpha = 0.18f),
                                            shape = RoundedCornerShape(50)
                                        ) {
                                            Text(
                                                text = "${connectedPeersList.size}/$maxSharePhones",
                                                color = secondary,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }

                                // Single Crisp Square Live QR Code inside high-contrast white frame
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(Color.White)
                                        .padding(12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier.size(198.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        LiveQrMatrixCanvas(
                                            matrix = qrMatrix,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "$localBluetoothName • #$localPairingCode",
                                        color = Color(0xFF0A101D),
                                        fontWeight = FontWeight.Black,
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // 1-Tap Local Hotspot + Browser / iPhone / PC Web Share URL Plate Buttons
                                val webShareUrl = remember(displayQrIp, httpSharePort) {
                                    "http://$displayQrIp:$httpSharePort"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        onClick = {
                                            if (isShareHotspotActive) {
                                                WifiDirectTransferEngine.stopShareLocalHotspot()
                                            } else {
                                                WifiDirectTransferEngine.startShareLocalHotspot(context)
                                            }
                                        },
                                        color = if (isShareHotspotActive) secondary.copy(alpha = 0.20f) else accent.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .border(
                                                1.dp,
                                                if (isShareHotspotActive) secondary else accent.copy(alpha = 0.55f),
                                                RoundedCornerShape(14.dp)
                                            )
                                            .testTag("share_local_hotspot_btn")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.WifiTethering,
                                                contentDescription = "Offline Hotspot",
                                                tint = if (isShareHotspotActive) secondary else accent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (isShareHotspotActive) {
                                                    if (isHindi) "हॉटस्पॉट चालू ✓" else "Hotspot ON ✓"
                                                } else {
                                                    if (isHindi) "1-टैप हॉटस्पॉट" else "1-Tap Hotspot"
                                                },
                                                color = Color.White,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Surface(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(webShareUrl))
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "वेब शेयर लिंक कॉपी हुआ: $webShareUrl" else "Copied Web Share Link: $webShareUrl",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        color = amberGold.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .border(1.dp, amberGold.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                                            .testTag("share_copy_web_link_btn")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Language,
                                                contentDescription = "Copy Browser Web Share Link",
                                                tint = amberGold,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (isHindi) "वेब/iPhone लिंक" else "Web/iPhone Link",
                                                color = Color.White,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                if (isShareHotspotActive && shareHotspotSsid.isNotBlank()) {
                                    Surface(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(shareHotspotPass))
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "पासवर्ड कॉपी हुआ: $shareHotspotPass" else "Password copied: $shareHotspotPass",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        color = secondary.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .border(1.dp, secondary.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Wi-Fi: $shareHotspotSsid",
                                                color = secondary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "Pass: $shareHotspotPass",
                                                color = Color.White,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Strictly 2 things on Ready to Send: (1) Single Square Live QR Card + (2) Interactive Sonar Radar!

                    if (!connectionErrorText.isNullOrBlank()) {
                        item(key = "sender_error_banner") {
                            Text(
                                text = connectionErrorText.orEmpty(),
                                color = Color(0xFFFF8A80),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFFFF5252).copy(alpha = 0.14f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    // 2. INTERACTIVE SONAR RADAR SYSTEM (Sender can also see nearby phones & tap to send!)
                    item(key = "sender_radar_system") {
                        DeviceNameRadarView(
                            discoveredPeers = discoveredPeers,
                            isScanning = isScanningSubnet,
                            isHindi = isHindi,
                            accentColor = accent,
                            onPeerTap = { peer -> connectAndSendToRealPeer(peer) },
                            onRescan = { triggerActiveSubnetRadarSweep() }
                        )
                    }
                }
            }

            // =====================================================================
            // 4. RECEIVER SCREEN: STRICTLY 2 THINGS ONLY -> (1) LIVE CAMERA QR SCANNER + (2) INTERACTIVE SONAR RADAR SYSTEM
            // =====================================================================
            HybridShareStage.RECEIVE_LIVE_QR -> {
                val recvPlateColor = if (isSimpleMode) SimpleModeUiState.surfaceColor() else Color(0xFF0E1726)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 18.dp)
                ) {
                    if (isConnectingHandshake) {
                        item(key = "recv_connecting_plate") {
                            Surface(
                                color = secondary.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, secondary.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = secondary,
                                        strokeWidth = 2.2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (isHindi) "सेंडर से सुरक्षित हाई-स्पीड लिंक जुड़ रहा है..." else "Joining Sender's Wi-Fi / Hotspot / Bluetooth link...",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    // 1. LARGE LIVE CAMERA SQUARE QR SCANNER PLATE AT TOP
                    item(key = "recv_live_qr_scanner") {
                        Surface(
                            color = recvPlateColor,
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.2.dp, secondary.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isHindi) "सेंडर का लाइव QR स्कैन करें" else "Scan Sender's Live QR",
                                        color = Color.White,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 14.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    val wifiBandText = remember(wifiBandInfo, isWifiP2pConnected) {
                                        val band = wifiBandInfo
                                        when {
                                            isWifiP2pConnected -> "Wi-Fi Direct 5G"
                                            band.contains("6 GHz", true) -> "6 GHz + BT Auto"
                                            band.contains("5 GHz", true) -> "5 GHz + BT Auto"
                                            else -> "Wi-Fi + BT Auto"
                                        }
                                    }
                                    Surface(
                                        color = secondary.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.border(1.dp, secondary.copy(alpha = 0.45f), RoundedCornerShape(50))
                                    ) {
                                        Text(
                                            text = wifiBandText,
                                            color = secondary,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                if (!hasCameraPermission) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(250.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(Color.Black.copy(alpha = 0.40f))
                                            .border(1.5.dp, secondary.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                                            .clickable { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                imageVector = Icons.Default.QrCodeScanner,
                                                contentDescription = null,
                                                tint = secondary,
                                                modifier = Modifier.size(44.dp)
                                            )
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Text(
                                                text = if (isHindi) "कैमरा स्कैनर चालू करने के लिए टैप करें" else "Tap to Enable Camera QR Scanner",
                                                color = Color.White,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 13.5.sp
                                            )
                                        }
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

                    // Strictly 2 things on Ready to Receive: (1) Live Camera QR Scanner + (2) Interactive Sonar Radar!

                    if (!connectionErrorText.isNullOrBlank()) {
                        item(key = "recv_error_banner") {
                            Text(
                                text = connectionErrorText.orEmpty(),
                                color = Color(0xFFFF8A80),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFFFF5252).copy(alpha = 0.14f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    // 2. INTERACTIVE SONAR RADAR SYSTEM (Includes live clickable blips + inline 1-tap connect list)
                    item(key = "recv_compact_radar_strip") {
                        DeviceNameRadarView(
                            discoveredPeers = discoveredPeers,
                            isScanning = isScanningSubnet,
                            isHindi = isHindi,
                            accentColor = secondary,
                            onPeerTap = { peer -> connectFromReceiverToSender(peer) },
                            onRescan = { triggerActiveSubnetRadarSweep() }
                        )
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

                val batchTotalBytes = transferItems.sumOf { it.totalBytes.coerceAtLeast(0L) }
                val batchSentBytes = transferItems.sumOf { it.bytesTransferred.coerceAtLeast(0L) }
                val completedCount = transferItems.count { it.progress >= 1f }
                val batchProgress = if (batchTotalBytes > 0L) {
                    (batchSentBytes.toFloat() / batchTotalBytes.toFloat()).coerceIn(0f, 1f)
                } else if (transferItems.isNotEmpty()) {
                    (transferItems.sumOf { it.progress.toDouble() } / transferItems.size.toDouble()).toFloat().coerceIn(0f, 1f)
                } else 0f
                val etaLabel = remember(batchTotalBytes, batchSentBytes, currentSpeedMbps, completedCount, transferItems.size) {
                    val remainingBytes = (batchTotalBytes - batchSentBytes).coerceAtLeast(0L)
                    if (transferItems.isNotEmpty() && completedCount >= transferItems.size) {
                        if (isHindi) "पूर्ण ✓" else "Done ✓"
                    } else if (currentSpeedMbps > 0.05f && remainingBytes > 0L) {
                        val remSec = (remainingBytes / (currentSpeedMbps * 1024.0 * 1024.0)).toInt().coerceAtLeast(1)
                        val mins = remSec / 60
                        val secs = remSec % 60
                        if (mins > 0) "ETA ${mins}m ${secs}s" else "ETA ${secs}s"
                    } else {
                        if (isHindi) "कनेक्टेड" else "Live"
                    }
                }

                val connectedPlateColor = if (isSimpleMode) SimpleModeUiState.surfaceColor() else Color(0xFF0E1726)
                Surface(
                    color = connectedPlateColor,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.2.dp, secondary.copy(alpha = 0.48f), RoundedCornerShape(20.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                    modifier = Modifier.size(24.dp)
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

                            Column(horizontalAlignment = Alignment.End) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Speed,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = String.format(Locale.US, "%.1f MB/s", currentSpeedMbps),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = accent,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                                if (peakSpeedMbps > 0.1f) {
                                    Text(
                                        text = String.format(Locale.US, "Peak %.1f MB/s • %s", peakSpeedMbps, etaLabel),
                                        color = amberGold,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        if (transferItems.isNotEmpty()) {
                            LinearProgressIndicator(
                                progress = { batchProgress },
                                color = secondary,
                                trackColor = Color.White.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "$completedCount / ${transferItems.size} ${if (isHindi) "फ़ाइलें" else "Files"} (${(batchProgress * 100).toInt()}%)",
                                    color = Color.White.copy(alpha = 0.82f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isReceivingSession) "Downloads/HybridShare" else "Direct Lossless Stream",
                                    color = secondary,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 14.dp)
                ) {
                    items(transferItems, key = { it.id }) { entry ->
                        val itemDone = entry.progress >= 1f
                        val itemAccent = if (itemDone) secondary else accent
                        Surface(
                            color = connectedPlateColor,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, itemAccent.copy(alpha = if (itemDone) 0.50f else 0.25f), RoundedCornerShape(16.dp))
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
                                        color = itemAccent,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { entry.progress },
                                    color = itemAccent,
                                    trackColor = Color.White.copy(alpha = 0.14f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = entry.sizeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.62f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Direct Audio / Video + Cancel/Disconnect Actions Bar right below Connected Transfer (Unclipped on 360dp!)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { stage = HybridShareStage.SEND_MEDIA_PICKER },
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = contrastContentColor(accent)),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("share_more_audio_video_btn")
                        ) {
                            Icon(Icons.Default.LibraryMusic, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isHindi) "+ मीडिया" else "+ Media",
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (!isReceivingSession && connectedPeersList.size < maxSharePhones) {
                            OutlinedButton(
                                onClick = {
                                    stage = HybridShareStage.SEND_CONNECT_RADAR
                                },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("share_add_phone_qr_btn")
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = "Add Phone QR", tint = secondary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "QR +",
                                    color = secondary,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                        }

                        Button(
                            onClick = {
                                isReceivingSession = false
                                isHttpSharingSession = false
                                WifiDirectTransferEngine.cancelAllActiveTransfers()
                                WifiDirectTransferEngine.stopShareLocalHotspot()
                                WifiDirectTransferEngine.releaseBoundHotspotNetwork(context)
                                onBackClick()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = secondary, contentColor = contrastContentColor(secondary)),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("share_open_player_btn")
                        ) {
                            Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isHindi) "मीडिया खोलें" else "Open Media",
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    val hasInProgressTransfer = transferItems.any { it.progress < 1f }
                    OutlinedButton(
                        onClick = {
                            WifiDirectTransferEngine.cancelAllActiveTransfers()
                            isReceivingSession = false
                            isHttpSharingSession = false
                            WifiDirectTransferEngine.stopShareLocalHotspot()
                            WifiDirectTransferEngine.releaseBoundHotspotNetwork(context)
                            currentSpeedMbps = 0f
                            connectedPeersList.clear()
                            connectedPeerObjects.clear()
                            connectedDeviceName = ""
                            stage = HybridShareStage.HOME_CHOICE
                            Toast.makeText(
                                context,
                                if (isHindi) "ट्रांसफर और कनेक्शन बंद किया गया" else "Transfer & Connection Disconnected",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF5252).copy(alpha = 0.72f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("share_cancel_disconnect_btn")
                    ) {
                        Icon(Icons.Default.Cancel, contentDescription = null, tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (hasInProgressTransfer) {
                                if (isHindi) "ट्रांसफर रद्द करें व डिस्कनेक्ट करें" else "Cancel Transfer & Disconnect"
                            } else {
                                if (isHindi) "कनेक्शन डिस्कनेक्ट करें" else "Disconnect Session"
                            },
                            color = Color(0xFFFF8A80),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.5.sp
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
    @Suppress("UNUSED_PARAMETER")
    onOpticalBarcodeDetected: () -> Unit = {}
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val currentOnQrDecoded by rememberUpdatedState(onQrPayloadDecoded)

    DisposableEffect(lifecycleOwner) {
        onDispose {
            runCatching { cameraRef?.cameraControl?.enableTorch(false) }
            runCatching { boundProvider?.unbindAll() }
            runCatching { analysisExecutor.shutdownNow() }
        }
    }

    LaunchedEffect(cameraRef) {
        val cam = cameraRef ?: return@LaunchedEffect
        val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
        while (true) {
            runCatching {
                val centerPt = factory.createPoint(0.5f, 0.5f)
                val afAction = FocusMeteringAction.Builder(
                    centerPt,
                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                ).setAutoCancelDuration(2, java.util.concurrent.TimeUnit.SECONDS).build()
                cam.cameraControl.startFocusAndMetering(afAction)
            }
            delay(2200L)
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
                .height(290.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
                .border(1.5.dp, accentColor.copy(alpha = 0.8f), RoundedCornerShape(18.dp))
        ) {
            AndroidView(
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        layoutParams = android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT
                        )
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
                            val qrResSelector = ResolutionSelector.Builder()
                                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                                .setResolutionStrategy(
                                    ResolutionStrategy(
                                        android.util.Size(1280, 720),
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                    )
                                )
                                .build()
                            val imageAnalysis = ImageAnalysis.Builder()
                                .setResolutionSelector(qrResSelector)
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

            // Square Laser Scan Reticle & Corner Target Brackets (generously inset so Flash icon never overlaps)
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val boxSize = minOf(w * 0.68f, h * 0.64f)
                val left = (w - boxSize) / 2f
                val top = (h - boxSize) / 2f - 6.dp.toPx()
                val right = left + boxSize
                val bottom = top + boxSize
                val cornerLen = 26.dp.toPx()
                val strokeW = 3.dp.toPx()

                drawLine(accentColor, Offset(left, top), Offset(left + cornerLen, top), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(left, top), Offset(left, top + cornerLen), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(right, top), Offset(right - cornerLen, top), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(right, top), Offset(right, top + cornerLen), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(left, bottom), Offset(left + cornerLen, bottom), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(left, bottom), Offset(left, bottom - cornerLen), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(right, bottom), Offset(right - cornerLen, bottom), strokeW, StrokeCap.Round)
                drawLine(accentColor, Offset(right, bottom), Offset(right, bottom - cornerLen), strokeW, StrokeCap.Round)

                val laserY = top + boxSize * laserFraction
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, accentColor, Color.White, accentColor, Color.Transparent)
                    ),
                    start = Offset(left + 6f, laserY),
                    end = Offset(right - 6f, laserY),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Top-right Torch / Flash Button (48.dp touch target)
            IconButton(
                onClick = {
                    val next = !torchEnabled
                    torchEnabled = next
                    runCatching { cameraRef?.cameraControl?.enableTorch(next) }
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.62f))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                        contentDescription = "Flash",
                        tint = if (torchEnabled) Color(0xFFFFD54F) else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Bottom status pill inside camera viewfinder
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(
                    text = if (discoveredPeers.isNotEmpty()) {
                        if (isHindi) "${discoveredPeers.first().deviceName} मिला • टैप करें"
                        else "Nearby: ${discoveredPeers.first().deviceName} • Tap Radar"
                    } else {
                        if (isHindi) "कनेक्ट करने के लिए QR कोड स्कैन करें"
                        else "Point camera at Sender's QR code"
                    },
                    color = accentColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
    onPeerTap: (DiscoveredPeerDevice) -> Unit = {},
    onRescan: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "compact_share_radar")
    val radarSweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar_angle"
    )
    val pulseFrac by infiniteTransition.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.96f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1550, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar_pulse"
    )
    val nodeAnglesDeg = remember { floatArrayOf(40f, 145f, 225f, 315f, 95f) }
    val nodeRadiusFracs = remember { floatArrayOf(0.64f, 0.70f, 0.62f, 0.72f, 0.56f) }

    val isSimpleRadar = SimpleModeUiState.isEnabled
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isSimpleRadar) SimpleModeUiState.surfaceColor() else Color(0xFF0A1626))
            .border(1.dp, accentColor.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Compact Horizontal Radar Header + Mini 78dp Sonar Dish
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(78.dp)
                    .padding(2.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxR = size.minDimension / 2f

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.22f),
                                Color(0xFF07111E).copy(alpha = 0.94f)
                            ),
                            center = center,
                            radius = maxR
                        ),
                        radius = maxR,
                        center = center
                    )

                    for (frac in floatArrayOf(0.35f, 0.67f, 0.97f)) {
                        drawCircle(
                            color = accentColor.copy(alpha = 0.28f),
                            radius = maxR * frac,
                            center = center,
                            style = Stroke(width = 0.9.dp.toPx())
                        )
                    }

                    drawCircle(
                        color = accentColor.copy(alpha = (1f - pulseFrac).coerceIn(0f, 0.52f)),
                        radius = maxR * pulseFrac,
                        center = center,
                        style = Stroke(width = 1.4.dp.toPx())
                    )

                    drawLine(
                        color = accentColor.copy(alpha = 0.16f),
                        start = Offset(center.x - maxR, center.y),
                        end = Offset(center.x + maxR, center.y),
                        strokeWidth = 0.8.dp.toPx()
                    )
                    drawLine(
                        color = accentColor.copy(alpha = 0.16f),
                        start = Offset(center.x, center.y - maxR),
                        end = Offset(center.x, center.y + maxR),
                        strokeWidth = 0.8.dp.toPx()
                    )

                    drawArc(
                        brush = Brush.sweepGradient(
                            0f to Color.Transparent,
                            0.82f to Color.Transparent,
                            0.95f to accentColor.copy(alpha = 0.26f),
                            1f to accentColor.copy(alpha = 0.52f),
                            center = center
                        ),
                        startAngle = radarSweepAngle - 46f,
                        sweepAngle = 46f,
                        useCenter = true,
                        topLeft = Offset(center.x - maxR, center.y - maxR),
                        size = Size(maxR * 2f, maxR * 2f)
                    )

                    val rad = Math.toRadians(radarSweepAngle.toDouble())
                    val endX = center.x + (maxR * cos(rad)).toFloat()
                    val endY = center.y + (maxR * sin(rad)).toFloat()
                    drawLine(
                        color = accentColor,
                        start = center,
                        end = Offset(endX, endY),
                        strokeWidth = 1.6.dp.toPx()
                    )
                }

                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                        .border(1.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Smartphone,
                        contentDescription = "This Phone",
                        tint = contrastContentColor(accentColor),
                        modifier = Modifier.size(10.dp)
                    )
                }

                // Clean unclipped radar blips (full names shown clearly below without clipping)
                discoveredPeers.take(5).forEachIndexed { idx, peer ->
                    val angleDeg = nodeAnglesDeg[idx % nodeAnglesDeg.size]
                    val rFrac = nodeRadiusFracs[idx % nodeRadiusFracs.size]
                    val rad = Math.toRadians(angleDeg.toDouble())
                    val offsetX = (27f * rFrac * cos(rad)).dp
                    val offsetY = (27f * rFrac * sin(rad)).dp
                    val isBt = peer.bluetoothDevice != null || peer.discoveryMethod.contains("Bluetooth", true)
                    val blipColor = if (isBt) Color(0xFF448AFF) else accentColor

                    Box(
                        modifier = Modifier
                            .offset(x = offsetX, y = offsetY)
                            .minimumInteractiveComponentSize()
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable { onPeerTap(peer) },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(blipColor)
                                .border(1.dp, Color.White, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isBt) Icons.Default.BluetoothConnected else Icons.Default.PhoneAndroid,
                                contentDescription = peer.deviceName,
                                tint = contrastContentColor(blipColor),
                                modifier = Modifier.size(9.dp)
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (discoveredPeers.isNotEmpty()) HybridEmerald else accentColor)
                    )
                    Text(
                        text = if (discoveredPeers.isNotEmpty()) {
                            if (isHindi) "रडार • ${discoveredPeers.size} फ़ोन मिला"
                            else "Radar • ${discoveredPeers.size} Device Found"
                        } else if (isScanning) {
                            if (isHindi) "रडार • पास के फ़ोन खोज रहे..."
                            else "Radar • Scanning nearby..."
                        } else {
                            if (isHindi) "रडार तैयार है" else "Radar Ready"
                        },
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (discoveredPeers.isNotEmpty()) {
                        if (isHindi) "कनेक्ट करने के लिए नीचे डिवाइस पर टैप करें"
                        else "Tap a device below to connect directly"
                    } else {
                        if (isHindi) "Wi-Fi, Hotspot और Bluetooth रडार सक्रिय"
                        else "Wi-Fi, Hotspot & Bluetooth active"
                    },
                    color = HybridTextSecondary,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                onClick = onRescan,
                color = accentColor.copy(alpha = 0.16f),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .border(1.dp, accentColor.copy(alpha = 0.5f), RoundedCornerShape(50))
            ) {
                Text(
                    text = if (isHindi) "री-स्कैन" else "Rescan",
                    color = accentColor,
                    fontWeight = FontWeight.Black,
                    fontSize = 10.5.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (discoveredPeers.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                discoveredPeers.take(5).forEach { peer ->
                    val isBt = peer.bluetoothDevice != null || peer.discoveryMethod.contains("Bluetooth", true)
                    val peerTint = if (isBt) Color(0xFF448AFF) else accentColor
                    val transportTag = when {
                        peer.hotspotSsid.isNotBlank() -> "Hotspot"
                        peer.discoveryMethod.contains("Direct", true) -> "5GHz P2P"
                        isBt -> "BT"
                        else -> "Wi-Fi LAN"
                    }
                    Surface(
                        onClick = { onPeerTap(peer) },
                        color = if (isSimpleRadar) SimpleModeUiState.elevatedSurfaceColor() else Color(0xFF132236),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .border(1.dp, peerTint.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isBt) Icons.Default.BluetoothConnected else Icons.Default.Smartphone,
                                contentDescription = null,
                                tint = peerTint,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = peer.deviceName,
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$transportTag • ${if (isHindi) "1-टैप कनेक्ट" else "1-Tap Connect"}",
                                    color = peerTint,
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(color = accentColor, shape = RoundedCornerShape(50)) {
                                Text(
                                    text = if (isHindi) "कनेक्ट" else "CONNECT",
                                    color = contrastContentColor(accentColor),
                                    fontWeight = FontWeight.Black,
                                    fontSize = 10.5.sp,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareWizardRadioToggleBtn(
    label: String,
    isReady: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val activeColor = if (isReady) HybridEmerald else tint
    Surface(
        onClick = onClick,
        color = activeColor.copy(alpha = if (isReady) 0.18f else 0.22f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .height(48.dp)
            .border(1.dp, activeColor.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (isReady) HybridEmerald else Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}
