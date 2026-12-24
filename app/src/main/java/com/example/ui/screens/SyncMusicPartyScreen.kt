package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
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
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.MediaItem
import com.example.helpers.DiscoveredSyncParty
import com.example.helpers.HybridSyncMusicEngine
import com.example.helpers.QrBarcodeDecoderHelper
import com.example.helpers.SyncPartyRole
import com.example.helpers.SyncQualityLevel
import com.example.helpers.SyncSpeakerChannel
import com.example.helpers.WifiDirectTransferEngine
import com.example.ui.components.LiquidGlassBox
import com.example.ui.components.LiquidGlassIconOrb
import com.example.ui.components.SimpleModeUiState
import com.example.ui.i18n.WorldLanguageEngine
import com.example.ui.theme.HybridCyan
import com.example.ui.theme.HybridEmerald
import com.example.ui.theme.HybridGold
import com.example.ui.theme.contrastContentColor
import com.example.viewmodel.PlayerViewModel
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.sin

private data class SequentialSyncPermStep(
    val key: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: String,
    val subtitle: String,
    val permissions: Array<String>
)

@Composable
fun SyncMusicPartyScreen(
    viewModel: PlayerViewModel,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val selectedLanguage by viewModel.selectedLanguage.collectAsState()
    val isHindi = remember(selectedLanguage) { WorldLanguageEngine.isHindiActive(selectedLanguage) }
    val isSimpleMode = SimpleModeUiState.isEnabled
    val simpleAccent = SimpleModeUiState.accentColor()
    val simpleSurface = SimpleModeUiState.surfaceColor()
    val simpleElevated = SimpleModeUiState.elevatedSurfaceColor()
    val simpleDivider = SimpleModeUiState.dividerColor()
    val simpleMuted = SimpleModeUiState.secondaryTextColor()

    val role by HybridSyncMusicEngine.role.collectAsState()
    val connectedGuests by HybridSyncMusicEngine.connectedGuests.collectAsState()
    val discoveredParties by HybridSyncMusicEngine.discoveredParties.collectAsState()
    val roomCode by HybridSyncMusicEngine.roomCode.collectAsState()
    val hostIp by HybridSyncMusicEngine.hostIpAddress.collectAsState()
    val statusMessage by HybridSyncMusicEngine.statusMessage.collectAsState()
    val guestConnectedHost by HybridSyncMusicEngine.guestConnectedHostName.collectAsState()
    val guestTransport by HybridSyncMusicEngine.guestTransportMode.collectAsState()
    val guestRttMs by HybridSyncMusicEngine.guestRttMs.collectAsState()
    val guestManualOffsetMs by HybridSyncMusicEngine.guestManualOffsetMs.collectAsState()
    val guestSyncQuality by HybridSyncMusicEngine.guestSyncQuality.collectAsState()
    val isConnecting by HybridSyncMusicEngine.isConnecting.collectAsState()
    val isReconnecting by HybridSyncMusicEngine.isReconnecting.collectAsState()
    val hostSpeakerChannel by HybridSyncMusicEngine.hostSpeakerChannel.collectAsState()
    val guestSpeakerChannel by HybridSyncMusicEngine.guestSpeakerChannel.collectAsState()
    val latestReaction by HybridSyncMusicEngine.latestReaction.collectAsState()
    val isBtHostActive by HybridSyncMusicEngine.isBluetoothHostActive.collectAsState()
    val hostBlePsm by HybridSyncMusicEngine.hostBleL2capPsmFlow.collectAsState()
    val isScanningParties by HybridSyncMusicEngine.isScanningParties.collectAsState()
    val guestDriftMs by HybridSyncMusicEngine.guestEstimatedDriftMs.collectAsState()
    val localHotspotSsid by HybridSyncMusicEngine.localHotspotSsid.collectAsState()
    val localHotspotPass by HybridSyncMusicEngine.localHotspotPassword.collectAsState()
    val isLocalHotspotActive by HybridSyncMusicEngine.isLocalHotspotActive.collectAsState()
    val isWifiP2pConnected by WifiDirectTransferEngine.isWifiP2pConnected.collectAsState()
    val wifiP2pGroupIp by WifiDirectTransferEngine.wifiP2pGroupOwnerIp.collectAsState()
    val clipboardManager = LocalClipboardManager.current

    val nowPlaying by viewModel.nowPlaying.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val isShuffleMode by viewModel.isShuffleMode.collectAsState()
    val repeatMode by viewModel.repeatMode.collectAsState()
    val musicList by viewModel.musicItems.collectAsState()
    val videoList by viewModel.videoItems.collectAsState()

    var showJoinPanel by remember { mutableStateOf(false) }
    var joinTab by remember { mutableIntStateOf(0) } // 0 = Compact Radar + Live Square QR Scanner, 1 = Bluetooth
    var manualCodeOrIp by remember { mutableStateOf("") }
    var showSongPickerSheet by remember { mutableStateOf(false) }
    var songPickerQuery by remember { mutableStateOf("") }
    var songPickerTab by remember { mutableIntStateOf(0) } // 0 = Audio, 1 = Video
    var inlineMediaTab by remember { mutableIntStateOf(0) } // 0 = Audio, 1 = Video (Direct Audio/Video Deck!)
    var inlineMediaQuery by remember { mutableStateOf("") }
    var showHostQrExpanded by remember { mutableStateOf(true) }
    var pairedBtDevices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var visibleReactionId by remember { mutableLongStateOf(-1L) }

    // Instant "Successfully Connected!" celebration banner & auto-dismiss state
    var showSuccessConnectBanner by remember { mutableStateOf(false) }
    var successConnectText by remember { mutableStateOf("") }
    var prevGuestCount by remember { mutableIntStateOf(0) }
    var prevRole by remember { mutableStateOf(role) }
    var hasCelebratedGuestConnect by remember { mutableStateOf(false) }

    LaunchedEffect(latestReaction?.id) {
        val id = latestReaction?.id ?: return@LaunchedEffect
        visibleReactionId = id
        kotlinx.coroutines.delay(3200L)
        if (visibleReactionId == id) {
            visibleReactionId = -1L
        }
    }

    // Auto-dismiss QR, Radar, and all popups + show "Successfully Connected!" on Host when a phone joins
    LaunchedEffect(role, connectedGuests.size) {
        if (role == SyncPartyRole.HOST && connectedGuests.size > prevGuestCount) {
            val newestName = connectedGuests.lastOrNull()?.deviceName ?: "Phone"
            showHostQrExpanded = false // Hide QR immediately so user lands directly on Audio & Video deck!
            showJoinPanel = false
            showSongPickerSheet = false
            successConnectText = if (isHindi) {
                "सफलतापूर्वक कनेक्ट हो गया! ($newestName • ${connectedGuests.size}/${HybridSyncMusicEngine.MAX_GUEST_DEVICES} फ़ोन)"
            } else {
                "Successfully Connected! ($newestName • ${connectedGuests.size}/${HybridSyncMusicEngine.MAX_GUEST_DEVICES} Phones)"
            }
            showSuccessConnectBanner = true
            Toast.makeText(context, "✅ $successConnectText", Toast.LENGTH_SHORT).show()
        } else if (role == SyncPartyRole.HOST && connectedGuests.isEmpty() && prevRole != SyncPartyRole.HOST) {
            showHostQrExpanded = true
        }
        prevGuestCount = connectedGuests.size
    }

    // Auto-dismiss Join radar/scanner/popups + show "Successfully Connected!" ONLY after real Guest handshake succeeds
    LaunchedEffect(role, isConnecting, guestConnectedHost) {
        if (role != SyncPartyRole.GUEST) {
            hasCelebratedGuestConnect = false
        } else if (!isConnecting && !hasCelebratedGuestConnect) {
            hasCelebratedGuestConnect = true
            showJoinPanel = false
            showSongPickerSheet = false
            successConnectText = if (isHindi) {
                "सफलतापूर्वक कनेक्ट हो गया! ($guestConnectedHost)"
            } else {
                "Successfully Connected! ($guestConnectedHost)"
            }
            showSuccessConnectBanner = true
            Toast.makeText(context, "✅ $successConnectText", Toast.LENGTH_SHORT).show()
        }
        prevRole = role
    }

    LaunchedEffect(showSuccessConnectBanner, successConnectText) {
        if (showSuccessConnectBanner) {
            kotlinx.coroutines.delay(4500L)
            showSuccessConnectBanner = false
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasWifiPermission by remember {
        mutableStateOf(WifiDirectTransferEngine.hasWifiPermissions(context))
    }
    var hasLocationPermission by remember {
        mutableStateOf(WifiDirectTransferEngine.hasLocationPermissions(context))
    }
    var hasBtPermission by remember {
        mutableStateOf(WifiDirectTransferEngine.hasBluetoothPermissions(context))
    }
    var isBtRadioOn by remember {
        mutableStateOf(WifiDirectTransferEngine.isBluetoothRadioEnabled(context))
    }
    var isLocationServiceOn by remember {
        mutableStateOf(WifiDirectTransferEngine.isLocationServiceEnabled(context))
    }
    var isWifiRadioOn by remember { mutableStateOf(false) }
    var pendingActionAfterPerm by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showSequentialPermWizard by remember { mutableStateOf(false) }
    var pendingPermForJoin by remember { mutableStateOf(false) }
    var lastAutoPromptedSyncPermKey by remember { mutableStateOf<String?>(null) }
    var activePromptingSyncPermKey by remember { mutableStateOf<String?>(null) }
    val answeredSyncPermKeys = remember { mutableStateListOf<String>() }

    val enableBtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        hasBtPermission = WifiDirectTransferEngine.hasBluetoothPermissions(context)
        isBtRadioOn = WifiDirectTransferEngine.isBluetoothRadioEnabled(context)
        if (hasBtPermission) {
            pairedBtDevices = HybridSyncMusicEngine.getPairedBluetoothDevices(context)
        }
    }

    fun ensureBluetoothRadioOnIfPermitted() {
        if (WifiDirectTransferEngine.hasBluetoothPermissions(context) &&
            !WifiDirectTransferEngine.isBluetoothRadioEnabled(context)
        ) {
            runCatching {
                enableBtLauncher.launch(android.content.Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }.onFailure {
                WifiDirectTransferEngine.openBluetoothSettings(context)
            }
        }
    }

    fun refreshPartyPermissions() {
        hasCameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        hasWifiPermission = WifiDirectTransferEngine.hasWifiPermissions(context)
        hasLocationPermission = WifiDirectTransferEngine.hasLocationPermissions(context)
        hasBtPermission = WifiDirectTransferEngine.hasBluetoothPermissions(context)
        isBtRadioOn = WifiDirectTransferEngine.isBluetoothRadioEnabled(context)
        isLocationServiceOn = WifiDirectTransferEngine.isLocationServiceEnabled(context)
        isWifiRadioOn = WifiDirectTransferEngine.isWifiOrHotspotEnabled(context)
        if (hasBtPermission) {
            pairedBtDevices = HybridSyncMusicEngine.getPairedBluetoothDevices(context)
        }
    }

    val multiPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val finishedKey = activePromptingSyncPermKey
        finishedKey?.let { key ->
            if (key !in answeredSyncPermKeys) {
                answeredSyncPermKeys.add(key)
            }
        }
        activePromptingSyncPermKey = null
        refreshPartyPermissions()
        if (finishedKey == "SYNC_BLUETOOTH_NEARBY" || hasBtPermission) {
            ensureBluetoothRadioOnIfPermitted()
        }
        if (!showSequentialPermWizard) {
            val pending = pendingActionAfterPerm
            pendingActionAfterPerm = null
            pending?.invoke()
        }
    }

    val cameraOnlyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if ("SYNC_CAMERA_QR" !in answeredSyncPermKeys) {
            answeredSyncPermKeys.add("SYNC_CAMERA_QR")
        }
        refreshPartyPermissions()
    }

    fun getMissingSequentialSyncPermSteps(forJoin: Boolean): List<SequentialSyncPermStep> {
        val steps = mutableListOf<SequentialSyncPermStep>()
        val btPerms = WifiDirectTransferEngine.getRequiredBluetoothPermissions()
        if (!hasBtPermission && btPerms.isNotEmpty() && "SYNC_BLUETOOTH_NEARBY" !in answeredSyncPermKeys) {
            steps.add(
                SequentialSyncPermStep(
                    key = "SYNC_BLUETOOTH_NEARBY",
                    icon = Icons.Default.Bluetooth,
                    title = if (isHindi) "ब्लूटूथ कनेक्ट अनुमति" else "Bluetooth Nearby Devices Permission",
                    subtitle = if (isHindi) "बिना Wi-Fi के भी ब्लूटूथ और QR से तुरंत कनेक्ट करने के लिए" else "For instant QR & Radar connection over Bluetooth or Hotspot",
                    permissions = btPerms
                )
            )
        }
        val wifiPerms = WifiDirectTransferEngine.getRequiredWifiPermissions()
        if (!hasWifiPermission && wifiPerms.isNotEmpty() && "SYNC_WIFI_NEARBY" !in answeredSyncPermKeys) {
            steps.add(
                SequentialSyncPermStep(
                    key = "SYNC_WIFI_NEARBY",
                    icon = Icons.Default.Wifi,
                    title = if (isHindi) "नज़दीकी Wi-Fi डिवाइस अनुमति" else "Nearby Wi-Fi Devices Permission",
                    subtitle = if (isHindi) "हाई-स्पीड सिंक म्यूज़िक कनेक्शन के लिए" else "For direct zero-drift multi-phone audio sync",
                    permissions = wifiPerms
                )
            )
        }
        val locPerms = WifiDirectTransferEngine.getRequiredLocationPermissions()
        if (!hasLocationPermission && locPerms.isNotEmpty() && "SYNC_LOCATION_NEARBY" !in answeredSyncPermKeys) {
            steps.add(
                SequentialSyncPermStep(
                    key = "SYNC_LOCATION_NEARBY",
                    icon = Icons.Default.LocationOn,
                    title = if (isHindi) "लोकेशन (पास के फ़ोन खोजने के लिए)" else "Location (Nearby Phone Discovery)",
                    subtitle = if (isHindi) "पास के होस्ट/गेस्ट फ़ोन पकड़ने के लिए" else "Required by Android to discover nearby party phones",
                    permissions = locPerms
                )
            )
        }
        if (forJoin && !hasCameraPermission && "SYNC_CAMERA_QR" !in answeredSyncPermKeys) {
            steps.add(
                SequentialSyncPermStep(
                    key = "SYNC_CAMERA_QR",
                    icon = Icons.Default.QrCodeScanner,
                    title = if (isHindi) "कैमरा (लाइव QR स्कैनर)" else "Camera (Live Square QR Scanner)",
                    subtitle = if (isHindi) "होस्ट का लाइव QR कोड स्कैन करने के लिए" else "To scan the Host's single square Live QR Code",
                    permissions = arrayOf(Manifest.permission.CAMERA)
                )
            )
        }
        // Hardware radios (Bluetooth + 5GHz-ready Hotspot) auto-engage when starting/joining party.
        return steps
    }

    fun finishSequentialPermWizardAndProceed() {
        showSequentialPermWizard = false
        lastAutoPromptedSyncPermKey = null
        activePromptingSyncPermKey = null
        ensureBluetoothRadioOnIfPermitted()
        val pending = pendingActionAfterPerm
        pendingActionAfterPerm = null
        pending?.invoke()
    }

    // Auto-hide sequential permission wizard & auto-advance the instant all required steps + radios are ready or answered!
    LaunchedEffect(
        showSequentialPermWizard,
        hasBtPermission,
        hasWifiPermission,
        hasLocationPermission,
        hasCameraPermission,
        isBtRadioOn,
        isLocationServiceOn,
        isWifiRadioOn,
        isLocalHotspotActive,
        answeredSyncPermKeys.size,
        pendingPermForJoin
    ) {
        if (showSequentialPermWizard) {
            val remaining = getMissingSequentialSyncPermSteps(pendingPermForJoin)
            if (remaining.isEmpty()) {
                finishSequentialPermWizardAndProceed()
            }
        }
    }

    fun runWithCorePartyPermissions(forJoin: Boolean = false, action: () -> Unit) {
        refreshPartyPermissions()
        answeredSyncPermKeys.clear()
        val missingSteps = getMissingSequentialSyncPermSteps(forJoin)
        if (missingSteps.isEmpty()) {
            ensureBluetoothRadioOnIfPermitted()
            action()
        } else {
            pendingPermForJoin = forJoin
            pendingActionAfterPerm = action
            lastAutoPromptedSyncPermKey = null
            activePromptingSyncPermKey = null
            showSequentialPermWizard = true
        }
    }

    fun requestBluetoothPermissionsAndRefresh() {
        val btPerms = WifiDirectTransferEngine.getRequiredBluetoothPermissions()
        if (btPerms.isNotEmpty() && !WifiDirectTransferEngine.hasBluetoothPermissions(context)) {
            pendingActionAfterPerm = {
                ensureBluetoothRadioOnIfPermitted()
                pairedBtDevices = HybridSyncMusicEngine.getPairedBluetoothDevices(context)
            }
            multiPermLauncher.launch(btPerms)
        } else {
            ensureBluetoothRadioOnIfPermitted()
            pairedBtDevices = HybridSyncMusicEngine.getPairedBluetoothDevices(context)
        }
    }

    val needsCorePermissions = !hasBtPermission || !hasWifiPermission || !hasLocationPermission

    // Re-check permissions on resume so granted permissions auto-hide immediately
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPartyPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            HybridSyncMusicEngine.stopDiscovery()
        }
    }

    // Run live radar discovery & radio status polling ONLY on Join screen or Host QR waiting screen
    val isHostQrWaitingScreen = role == SyncPartyRole.HOST && (showHostQrExpanded || connectedGuests.isEmpty())
    LaunchedEffect(showJoinPanel, role, isHostQrWaitingScreen, hasBtPermission, hasWifiPermission, hasLocationPermission) {
        if ((showJoinPanel && role == SyncPartyRole.IDLE) || isHostQrWaitingScreen) {
            HybridSyncMusicEngine.startDiscoveringParties(context)
            pairedBtDevices = HybridSyncMusicEngine.getPairedBluetoothDevices(context)
            while (true) {
                refreshPartyPermissions()
                kotlinx.coroutines.delay(3200L)
            }
        } else {
            HybridSyncMusicEngine.stopDiscovery()
        }
    }

    fun handleSyncBackNavigation() {
        when {
            showSequentialPermWizard -> {
                showSequentialPermWizard = false
                pendingActionAfterPerm = null
            }
            role == SyncPartyRole.HOST && showHostQrExpanded && connectedGuests.isNotEmpty() -> {
                showHostQrExpanded = false
            }
            role == SyncPartyRole.HOST && connectedGuests.isEmpty() -> {
                HybridSyncMusicEngine.stopParty()
                showHostQrExpanded = false
            }
            role == SyncPartyRole.GUEST && isConnecting -> {
                HybridSyncMusicEngine.stopParty()
            }
            showJoinPanel && role == SyncPartyRole.IDLE -> {
                showJoinPanel = false
            }
            else -> {
                onBackClick()
            }
        }
    }

    BackHandler {
        handleSyncBackNavigation()
    }

    val screenBgModifier = if (isSimpleMode) {
        Modifier.background(SimpleModeUiState.bgColor())
    } else {
        Modifier.background(
            Brush.verticalGradient(
                listOf(Color(0xFF060E18), Color(0xFF0B1626), Color(0xFF060B12))
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(screenBgModifier)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Ultra-Clean Minimal Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSimpleMode) {
                IconButton(
                    onClick = { handleSyncBackNavigation() }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
            } else {
                LiquidGlassIconOrb(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    size = 48.dp,
                    iconSize = 20.dp,
                    tintColor = HybridCyan,
                    glowColor = HybridCyan,
                    onClick = { handleSyncBackNavigation() }
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = if (isHindi) "सिंक म्यूज़िक पार्टी" else "Sync Music Party",
                color = Color.White,
                fontWeight = FontWeight.Black,
                fontSize = 19.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            // Show QR+ during active connected Host session (< max guests) & always show END/Leave for active Host/Guest
            if (role == SyncPartyRole.HOST && connectedGuests.isNotEmpty() && connectedGuests.size < HybridSyncMusicEngine.MAX_GUEST_DEVICES) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .background(HybridEmerald.copy(alpha = 0.20f))
                        .border(1.dp, HybridEmerald, RoundedCornerShape(50))
                        .clickable { showHostQrExpanded = !showHostQrExpanded }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("sync_party_toggle_qr_btn")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.QrCode2, contentDescription = "Show QR", tint = HybridEmerald, modifier = Modifier.size(14.dp))
                        Text(
                            text = if (showHostQrExpanded) (if (isHindi) "बंद" else "Deck") else "QR +",
                            color = HybridEmerald,
                            fontWeight = FontWeight.Black,
                            fontSize = 11.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.width(6.dp))
            }
            if (role == SyncPartyRole.HOST || role == SyncPartyRole.GUEST) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFFF5252).copy(alpha = 0.22f))
                        .border(1.dp, Color(0xFFFF5252), RoundedCornerShape(50))
                        .clickable {
                            val wasGuest = role == SyncPartyRole.GUEST
                            HybridSyncMusicEngine.stopParty()
                            showJoinPanel = false
                            showSuccessConnectBanner = false
                            Toast.makeText(
                                context,
                                if (wasGuest) {
                                    if (isHindi) "पार्टी छोड़ दी गई" else "Left Sync Party"
                                } else {
                                    if (isHindi) "पार्टी बंद हो गई" else "Sync Party ended"
                                },
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .testTag("sync_party_stop_btn")
                ) {
                    Text(
                        text = if (role == SyncPartyRole.GUEST) {
                            if (isHindi) "बाहर निकलें" else "Leave"
                        } else {
                            if (isHindi) "बंद करें" else "END"
                        },
                        color = Color(0xFFFF8A80),
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Animated "Successfully Connected!" Banner
        AnimatedVisibility(
            visible = showSuccessConnectBanner && successConnectText.isNotBlank(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(HybridEmerald.copy(alpha = 0.22f))
                    .border(1.5.dp, HybridEmerald, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("sync_connected_success_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Successfully Connected",
                    tint = HybridEmerald,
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

        // Animated Live Party Reaction Toast Banner (Visible to Host & All Guests!)
        AnimatedVisibility(
            visible = visibleReactionId != -1L && latestReaction != null && role != SyncPartyRole.IDLE,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            latestReaction?.let { ev ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(HybridGold.copy(alpha = 0.18f))
                        .border(1.dp, HybridGold.copy(alpha = 0.65f), RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(text = ev.emoji, fontSize = 17.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${ev.senderName} reacted ${ev.emoji}",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        val hostDeviceName by produceState(initialValue = HybridSyncMusicEngine.getLocalDeviceName(), context, hasBtPermission) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                HybridSyncMusicEngine.getLocalBluetoothName(context)
            }
        }

        // Main Scrollable Body (Zero top clutter — starts directly with main content!)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 42.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                // =============================================================
                // SEQUENTIAL ONE-BY-ONE PERMISSION WIZARD
                // (Asks 1 permission at a time -> hides immediately on grant -> auto-opens target display!)
                // =============================================================
                showSequentialPermWizard -> {
                    val missingSteps = getMissingSequentialSyncPermSteps(pendingPermForJoin)
                    val currentStep = missingSteps.firstOrNull()
                    val gateAccent = if (pendingPermForJoin) HybridCyan else HybridEmerald

                    item(key = "sync_sequential_perm_gate") {
                        LaunchedEffect(currentStep?.key) {
                            if (currentStep != null && lastAutoPromptedSyncPermKey != currentStep.key) {
                                lastAutoPromptedSyncPermKey = currentStep.key
                                activePromptingSyncPermKey = currentStep.key
                                kotlinx.coroutines.delay(110L)
                                if (currentStep.permissions.isNotEmpty()) {
                                    runCatching {
                                        multiPermLauncher.launch(currentStep.permissions)
                                    }.onFailure {
                                        if (currentStep.key !in answeredSyncPermKeys) {
                                            answeredSyncPermKeys.add(currentStep.key)
                                        }
                                    }
                                }
                            } else if (currentStep == null) {
                                finishSequentialPermWizardAndProceed()
                            }
                        }

                        if (currentStep != null) {
                            LiquidGlassBox(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 24.dp,
                                tintColor = gateAccent,
                                glassAlpha = 0.22f
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(gateAccent.copy(alpha = 0.20f))
                                            .padding(horizontal = 12.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = if (isHindi) {
                                                "स्टेप 1 / ${missingSteps.size} बाकी • तैयार करें"
                                            } else {
                                                "SETUP • ${missingSteps.size} STEP${if (missingSteps.size > 1) "S" else ""} LEFT"
                                            },
                                            color = gateAccent,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 11.sp
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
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

                                    Text(
                                        text = currentStep.title,
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 16.5.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = currentStep.subtitle,
                                        color = Color.White.copy(alpha = 0.76f),
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = if (isHindi) {
                                            "चालू होते ही यह अपने-आप हट जाएगा और अगली स्क्रीन खुल जाएगी"
                                        } else {
                                            "Auto-hides immediately when ready and opens cleanly"
                                        },
                                        color = gateAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center
                                    )

                                    run {
                                        Button(
                                            onClick = {
                                                activePromptingSyncPermKey = currentStep.key
                                                runCatching {
                                                    multiPermLauncher.launch(currentStep.permissions)
                                                }.onFailure {
                                                    if (currentStep.key !in answeredSyncPermKeys) {
                                                        answeredSyncPermKeys.add(currentStep.key)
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
                                                .height(48.dp)
                                                .testTag("sync_allow_permission_step_btn")
                                        ) {
                                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = if (isHindi) "अनुमति दें (Allow)" else "Allow This Permission",
                                                fontWeight = FontWeight.Black,
                                                fontSize = 13.5.sp
                                            )
                                        }

                                        OutlinedButton(
                                            onClick = { WifiDirectTransferEngine.openAppPermissionSettings(context) },
                                            border = androidx.compose.foundation.BorderStroke(1.dp, gateAccent.copy(alpha = 0.45f)),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("sync_open_app_settings_btn")
                                        ) {
                                            Icon(Icons.Default.Settings, contentDescription = null, tint = gateAccent, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (isHindi) "फ़ोन सेटिंग्स से अनुमति दें" else "Open App Settings",
                                                color = gateAccent,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.5.sp
                                            )
                                        }

                                        TextButton(onClick = { finishSequentialPermWizardAndProceed() }) {
                                            Text(
                                                text = if (isHindi) "आगे बढ़ें →" else "Skip & Continue →",
                                                color = Color.White.copy(alpha = 0.62f),
                                                fontSize = 11.5.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // =============================================================
                // ROLE 1: HOST PARTY STUDIO
                // - While waiting for connections (showHostQrExpanded || connectedGuests.isEmpty()):
                //   ONLY 1. Big Square Live QR Code + Device Name, and 2. Compact SHAREit-style Bottom Radar!
                // - Once connected (connectedGuests.isNotEmpty() && !showHostQrExpanded):
                //   Auto-transitions straight to Live Connected DJ Deck & Direct Audio/Video Library!
                // =============================================================
                role == SyncPartyRole.HOST -> {
                    if (showHostQrExpanded || connectedGuests.isEmpty()) {
                        // 1. BIG CRISP SQUARE LIVE QR CODE PLATE + DEVICE NAME
                        item(key = "host_qr_card") {
                            val hostPlateBg = if (isSimpleMode) simpleSurface else Color(0xFF0E1726)
                            Surface(
                                color = hostPlateBg,
                                shape = RoundedCornerShape(22.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.2.dp, HybridEmerald.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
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
                                                text = hostDeviceName,
                                                color = Color.White,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 15.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (isHindi) "रूम $roomCode • स्कैन करें और जुड़ें" else "Room $roomCode • Scan QR to Connect",
                                                color = HybridCyan,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        val hostTransportTag = remember(isLocalHotspotActive, isWifiP2pConnected, hostIp) {
                                            val band = WifiDirectTransferEngine.getWifiBandInfoLabel(context)
                                            when {
                                                isLocalHotspotActive -> if (band.contains("5 GHz", true)) "Hotspot 5G" else "Hotspot ON"
                                                isWifiP2pConnected -> "Wi-Fi Direct"
                                                band.contains("6 GHz", true) -> "Wi-Fi 6G"
                                                band.contains("5 GHz", true) -> "Wi-Fi 5G"
                                                else -> "Wi-Fi + BT"
                                            }
                                        }
                                        Column(
                                            horizontalAlignment = Alignment.End,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Surface(
                                                color = HybridEmerald.copy(alpha = 0.20f),
                                                shape = RoundedCornerShape(50),
                                                modifier = Modifier.border(1.dp, HybridEmerald.copy(alpha = 0.7f), RoundedCornerShape(50))
                                            ) {
                                                Text(
                                                    text = "${connectedGuests.size}/${HybridSyncMusicEngine.MAX_GUEST_DEVICES} CONNECTED",
                                                    color = HybridEmerald,
                                                    fontWeight = FontWeight.Black,
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                )
                                            }
                                            Surface(
                                                color = HybridCyan.copy(alpha = 0.16f),
                                                shape = RoundedCornerShape(50),
                                                modifier = Modifier.border(1.dp, HybridCyan.copy(alpha = 0.50f), RoundedCornerShape(50))
                                            ) {
                                                Text(
                                                    text = hostTransportTag,
                                                    color = HybridCyan,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 9.5.sp,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }

                                    // Crisp Square Live QR Code inside clean white frame
                                    Column(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(Color.White)
                                            .padding(14.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val qrPayload = remember(
                                            hostIp,
                                            roomCode,
                                            hostBlePsm,
                                            isLocalHotspotActive,
                                            localHotspotSsid,
                                            localHotspotPass
                                        ) {
                                            HybridSyncMusicEngine.buildQrPayload()
                                        }
                                        SyncPartyQrMatrixCanvas(
                                            payload = qrPayload,
                                            modifier = Modifier.size(204.dp)
                                        )
                                        Text(
                                            text = "$hostDeviceName  •  ROOM $roomCode",
                                            color = Color(0xFF0E1726),
                                            fontWeight = FontWeight.Black,
                                            fontSize = 12.5.sp,
                                            letterSpacing = 0.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    // 1-Tap Private Party Hotspot + Browser Party Link Plates
                                    val browserPartyUrl = remember(hostIp) {
                                        val effectiveIp = hostIp.ifBlank { "192.168.43.1" }
                                        "http://$effectiveIp:${HybridSyncMusicEngine.SYNC_STREAM_PORT}"
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            onClick = {
                                                if (isLocalHotspotActive) {
                                                    HybridSyncMusicEngine.stopLocalPartyHotspot()
                                                } else {
                                                    HybridSyncMusicEngine.startLocalPartyHotspot(context)
                                                }
                                            },
                                            color = if (isLocalHotspotActive) HybridEmerald.copy(alpha = 0.20f) else HybridCyan.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .border(
                                                    1.dp,
                                                    if (isLocalHotspotActive) HybridEmerald else HybridCyan.copy(alpha = 0.55f),
                                                    RoundedCornerShape(14.dp)
                                                )
                                                .testTag("sync_host_local_hotspot_btn")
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
                                                    contentDescription = "Party Hotspot",
                                                    tint = if (isLocalHotspotActive) HybridEmerald else HybridCyan,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = if (isLocalHotspotActive) {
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
                                                clipboardManager.setText(AnnotatedString(browserPartyUrl))
                                                Toast.makeText(
                                                    context,
                                                    if (isHindi) "ब्राउज़र पार्टी लिंक कॉपी हुआ: $browserPartyUrl" else "Copied Party Link: $browserPartyUrl",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            },
                                            color = HybridGold.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .border(1.dp, HybridGold.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                                                .testTag("sync_host_copy_browser_link_btn")
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(horizontal = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.ContentCopy,
                                                    contentDescription = "Copy Browser Party Link",
                                                    tint = HybridGold,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = if (isHindi) "वेब लिंक कॉपी" else "Web Party Link",
                                                    color = Color.White,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 11.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }

                                    if (isLocalHotspotActive && localHotspotSsid.isNotBlank()) {
                                        Surface(
                                            onClick = {
                                                clipboardManager.setText(AnnotatedString(localHotspotPass))
                                                Toast.makeText(
                                                    context,
                                                    if (isHindi) "पासवर्ड कॉपी हुआ: $localHotspotPass" else "Password copied: $localHotspotPass",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            },
                                            color = HybridEmerald.copy(alpha = 0.15f),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .border(1.dp, HybridEmerald.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Wi-Fi: $localHotspotSsid",
                                                    color = HybridEmerald,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "Pass: $localHotspotPass",
                                                    color = Color.White,
                                                    fontWeight = FontWeight.Black,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                    }

                                    if (connectedGuests.isNotEmpty()) {
                                        val deckBtnColor = if (isSimpleMode) simpleAccent else HybridEmerald
                                        Button(
                                            onClick = { showHostQrExpanded = false },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = deckBtnColor,
                                                contentColor = contrastContentColor(deckBtnColor)
                                            ),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (isHindi) "गाने चलाएँ (${connectedGuests.size} फ़ोन जुड़े हैं)"
                                                else "Open Music Deck (${connectedGuests.size} Connected)",
                                                fontWeight = FontWeight.Black,
                                                fontSize = 13.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Strictly 2 things on Host Waiting Screen: (1) Live QR Card + (2) Interactive Sonar Radar!

                        // 2. INTERACTIVE SONAR RADAR SYSTEM (Right below QR code with live clickable phone blips!)
                        item(key = "host_bottom_compact_radar") {
                            InteractiveSyncRadarSystem(
                                discoveredParties = discoveredParties,
                                isScanning = isScanningParties,
                                isHindi = isHindi,
                                isHostMode = true,
                                onPartyTap = { party ->
                                    HybridSyncMusicEngine.connectFromRadarSmart(context, party)
                                },
                                onRescan = { HybridSyncMusicEngine.startDiscoveringParties(context) }
                            )
                        }
                    } else {
                        // CONNECTED HOST DJ DECK & DIRECT AUDIO/VIDEO LIBRARY
                        item(key = "host_dj_deck") {
                            val trackDurationMs = (nowPlaying?.duration?.takeIf { it > 0L } ?: 1L)
                            val deckPlateBg = if (isSimpleMode) simpleSurface else Color(0xFF0E1726)

                            Surface(
                                color = deckPlateBg,
                                shape = RoundedCornerShape(22.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.2.dp, HybridCyan.copy(alpha = 0.42f), RoundedCornerShape(22.dp))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            val deckNetLabel = remember(isLocalHotspotActive, isWifiP2pConnected, hostIp) {
                                                val band = WifiDirectTransferEngine.getWifiBandInfoLabel(context)
                                                when {
                                                    isLocalHotspotActive -> "HOTSPOT"
                                                    isWifiP2pConnected -> "WI-FI DIRECT"
                                                    band.contains("5 GHz", true) -> "5 GHz WI-FI"
                                                    else -> "WI-FI + BT"
                                                }
                                            }
                                            Text(
                                                text = if (isHindi) "होस्ट DJ डेक • $deckNetLabel" else "HOST DJ DECK • $deckNetLabel • LIVE",
                                                color = HybridCyan,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 10.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = nowPlaying?.cleanTitle ?: if (isHindi) "कोई गाना चुनें..." else "Select a song to start party...",
                                                color = Color.White,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 15.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = nowPlaying?.artist?.ifBlank { "Hybrid Audio" }
                                                    ?: if (isHindi) "गाना चुनें दबाएँ" else "Tap 'Pick Song' to begin",
                                                color = Color.White.copy(alpha = 0.7f),
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        val pickBtnColor = if (isSimpleMode) simpleAccent else HybridCyan
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(pickBtnColor)
                                                .clickable { showSongPickerSheet = true }
                                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                                .testTag("sync_host_pick_song_btn")
                                        ) {
                                            Text(
                                                text = if (isHindi) "गाना चुनें" else "Pick Song",
                                                color = contrastContentColor(pickBtnColor),
                                                fontWeight = FontWeight.Black,
                                                fontSize = 11.5.sp
                                            )
                                        }
                                    }

                                    // Live 16-Band Beat-Reactive Party Visualizer (isolated recomposition scope)
                                    SyncLiveBeatSpectrumHost(
                                        viewModel = viewModel,
                                        isPlaying = isPlaying,
                                        primaryColor = if (isSimpleMode) simpleAccent else HybridEmerald,
                                        secondaryColor = if (isSimpleMode) simpleAccent.copy(alpha = 0.7f) else HybridCyan,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(42.dp)
                                    )

                                    // Live Synced Seekbar (isolated recomposition scope)
                                    SyncHostDeckSeekBar(
                                        viewModel = viewModel,
                                        hasActiveTrack = nowPlaying != null,
                                        trackDurationMs = trackDurationMs
                                    )

                                    // Transport Row (Shuffle | Prev | Play/Pause | Next | Repeat)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = { viewModel.toggleShuffleMode() },
                                            modifier = Modifier.testTag("sync_host_shuffle_btn")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Shuffle,
                                                contentDescription = "Shuffle",
                                                tint = if (isShuffleMode) HybridEmerald else Color.White.copy(alpha = 0.55f),
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                        IconButton(onClick = { viewModel.playPrevious() }) {
                                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(30.dp))
                                        }
                                        val hostOrbBg = if (isSimpleMode) {
                                            Brush.linearGradient(listOf(simpleAccent, simpleAccent.copy(alpha = 0.85f)))
                                        } else {
                                            Brush.linearGradient(listOf(HybridEmerald, HybridCyan))
                                        }
                                        val hostOrbFg = contrastContentColor(if (isSimpleMode) simpleAccent else HybridEmerald)
                                        Box(
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(CircleShape)
                                                .background(hostOrbBg)
                                                .clickable {
                                                    if (nowPlaying == null && musicList.isNotEmpty()) {
                                                        viewModel.playMusic(musicList.first())
                                                    } else {
                                                        viewModel.togglePlayPause()
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                contentDescription = "Play/Pause",
                                                tint = hostOrbFg,
                                                modifier = Modifier.size(32.dp)
                                            )
                                        }
                                        IconButton(onClick = { viewModel.playNext() }) {
                                            Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(30.dp))
                                        }
                                        IconButton(
                                            onClick = { viewModel.cycleRepeatMode() },
                                            modifier = Modifier.testTag("sync_host_repeat_btn")
                                        ) {
                                            Icon(
                                                imageVector = if (repeatMode == 2) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                                contentDescription = "Repeat",
                                                tint = if (repeatMode > 0) HybridCyan else Color.White.copy(alpha = 0.55f),
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }

                                    // Live Engine Status / Warning Pill (e.g. >35MB BT track warning or Hotspot hint)
                                    val showHostAlert = statusMessage.isNotBlank() &&
                                        !statusMessage.startsWith("Ready to Host") &&
                                        !statusMessage.startsWith("Host Party LIVE")
                                    if (showHostAlert) {
                                        val isWarn = statusMessage.contains("35MB", true) ||
                                            statusMessage.contains("failed", true) ||
                                            statusMessage.contains("Hotspot", true) ||
                                            statusMessage.contains("Unreachable", true)
                                        val alertTint = if (isWarn) HybridGold else HybridCyan
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(alertTint.copy(alpha = 0.14f))
                                                .border(1.dp, alertTint.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isWarn) Icons.Default.WarningAmber else Icons.Default.Info,
                                                contentDescription = null,
                                                tint = alertTint,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = statusMessage,
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }

                                    // 1-Tap Pro Sync Tools: Re-Sync All Phones & Auto Surround L/R Split
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(HybridEmerald.copy(alpha = 0.16f))
                                                .border(1.dp, HybridEmerald.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                                .clickable {
                                                    HybridSyncMusicEngine.forceResyncAllGuests()
                                                    Toast.makeText(
                                                        context,
                                                        if (isHindi) "सभी फ़ोन एक बीट पर लॉक!" else "Re-synced beat on all phones!",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                                .padding(horizontal = 10.dp, vertical = 10.dp)
                                                .testTag("sync_host_resync_btn"),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.Sync, contentDescription = null, tint = HybridEmerald, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = if (isHindi) "री-सिंक ऑल" else "Re-Sync All",
                                                color = Color.White,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 11.5.sp,
                                                maxLines = 1
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(HybridGold.copy(alpha = 0.16f))
                                                .border(1.dp, HybridGold.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                                .clickable {
                                                    HybridSyncMusicEngine.applyPartyStereoSplitPreset()
                                                    Toast.makeText(
                                                        context,
                                                        if (isHindi) "सराउंड L/R स्प्लिट चालू!" else "Surround L/R Split applied!",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                                .padding(horizontal = 10.dp, vertical = 10.dp)
                                                .testTag("sync_host_stereo_split_btn"),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.SurroundSound, contentDescription = null, tint = HybridGold, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = if (isHindi) "सराउंड L/R" else "Surround L/R",
                                                color = Color.White,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 11.5.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }

                                    // Compact Wi-Fi Hotspot & Browser Party Link inside Host DJ Deck (for adding phones anytime)
                                    val deckPartyUrl = remember(hostIp, wifiP2pGroupIp) {
                                        val effectiveIp = hostIp.ifBlank { wifiP2pGroupIp.ifBlank { "192.168.43.1" } }
                                        "http://$effectiveIp:${HybridSyncMusicEngine.SYNC_STREAM_PORT}"
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (isLocalHotspotActive) HybridEmerald.copy(alpha = 0.20f)
                                                    else HybridCyan.copy(alpha = 0.14f)
                                                )
                                                .border(
                                                    1.dp,
                                                    if (isLocalHotspotActive) HybridEmerald else HybridCyan.copy(alpha = 0.50f),
                                                    RoundedCornerShape(12.dp)
                                                )
                                                .clickable {
                                                    if (isLocalHotspotActive) {
                                                        HybridSyncMusicEngine.stopLocalPartyHotspot()
                                                    } else {
                                                        HybridSyncMusicEngine.startLocalPartyHotspot(context)
                                                    }
                                                }
                                                .padding(horizontal = 10.dp, vertical = 9.dp)
                                                .testTag("sync_host_deck_hotspot_btn"),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.WifiTethering,
                                                contentDescription = "Party Hotspot",
                                                tint = if (isLocalHotspotActive) HybridEmerald else HybridCyan,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = if (isLocalHotspotActive) {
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
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(HybridGold.copy(alpha = 0.14f))
                                                .border(1.dp, HybridGold.copy(alpha = 0.50f), RoundedCornerShape(12.dp))
                                                .clickable {
                                                    clipboardManager.setText(AnnotatedString(deckPartyUrl))
                                                    Toast.makeText(
                                                        context,
                                                        if (isHindi) "पार्टी लिंक कॉपी हुआ: $deckPartyUrl" else "Copied Party Link: $deckPartyUrl",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                                .padding(horizontal = 10.dp, vertical = 9.dp)
                                                .testTag("sync_host_deck_web_link_btn"),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ContentCopy,
                                                contentDescription = "Web Party Link",
                                                tint = HybridGold,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = if (isHindi) "वेब लिंक कॉपी" else "Web Party Link",
                                                color = Color.White,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    if (isLocalHotspotActive && localHotspotSsid.isNotBlank()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(HybridEmerald.copy(alpha = 0.14f))
                                                .border(1.dp, HybridEmerald.copy(alpha = 0.40f), RoundedCornerShape(12.dp))
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Wi-Fi: $localHotspotSsid",
                                                color = HybridEmerald,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "Pass: $localHotspotPass",
                                                color = Color.White,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }

                                    // Host Phone Speaker Role Chips
                                    SyncSpeakerChannelSelectorRow(
                                        title = if (isHindi) "इस फ़ोन का स्पीकर रोल" else "This Phone Speaker Role",
                                        selected = hostSpeakerChannel,
                                        accentColor = HybridEmerald,
                                        onSelect = { HybridSyncMusicEngine.setHostSpeakerChannel(it) }
                                    )

                                    // Live Party Reactions Strip
                                    SyncPartyReactionBar(
                                        isHindi = isHindi,
                                        onSendReaction = { HybridSyncMusicEngine.sendPartyReaction(it) }
                                    )
                                }
                            }
                        }

                        // Connected Hybrid Player Devices (5 Slots Visual Bar + Per-Phone L/R Channel Control)
                        item(key = "host_connected_guests_header") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = if (isHindi) "कनेक्टेड Hybrid Player फ़ोन (${connectedGuests.size}/${HybridSyncMusicEngine.MAX_GUEST_DEVICES})"
                                    else "Connected Hybrid Player Devices (${connectedGuests.size}/${HybridSyncMusicEngine.MAX_GUEST_DEVICES})",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    repeat(HybridSyncMusicEngine.MAX_GUEST_DEVICES) { slot ->
                                        val filled = slot < connectedGuests.size
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(7.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(
                                                    if (filled) HybridEmerald else Color.White.copy(alpha = 0.14f)
                                                )
                                        )
                                    }
                                }
                            }
                        }

                        items(connectedGuests, key = { it.id }) { guest ->
                            val pingColor = when {
                                guest.pingMs < 35L -> HybridEmerald
                                guest.pingMs < 90L -> HybridCyan
                                else -> HybridGold
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (isSimpleMode) simpleSurface else Color(0xFF102030))
                                    .border(1.dp, pingColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(pingColor.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (guest.transport == "Bluetooth") Icons.Default.BluetoothConnected else Icons.Default.Smartphone,
                                        contentDescription = null,
                                        tint = pingColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = guest.deviceName,
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(pingColor)
                                        )
                                        Text(
                                            text = "${guest.transport} • ${guest.pingMs} ms",
                                            color = pingColor,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(HybridCyan.copy(alpha = 0.18f))
                                        .border(1.dp, HybridCyan.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                        .clickable {
                                            HybridSyncMusicEngine.setGuestSpeakerChannel(guest.id, guest.speakerChannel.next())
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = guest.speakerChannel.shortLabel,
                                        color = Color.White,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 11.sp
                                    )
                                }
                                IconButton(onClick = { HybridSyncMusicEngine.kickGuest(guest.id) }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Disconnect guest",
                                        tint = Color(0xFFFF8A80)
                                    )
                                }
                            }
                        }

                        // DIRECT INLINE AUDIO & VIDEO LIBRARY (No popups needed — 1-tap plays across all up to 5 phones!)
                        item(key = "host_direct_media_header") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = if (isHindi) "डायरेक्ट ऑडियो / वीडियो चलाएँ" else "Play Audio & Video Directly",
                                    color = HybridCyan,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 14.sp
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(
                                        0 to (if (isHindi) "ऑडियो (${musicList.size})" else "Audio (${musicList.size})"),
                                        1 to (if (isHindi) "वीडियो (${videoList.size})" else "Video (${videoList.size})")
                                    ).forEach { (tabIdx, label) ->
                                        val selected = inlineMediaTab == tabIdx
                                        val tabAccent = if (isSimpleMode) simpleAccent else HybridEmerald
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(if (selected) tabAccent else Color.White.copy(alpha = 0.08f))
                                                .border(
                                                    1.dp,
                                                    if (selected) Color.White else Color.White.copy(alpha = 0.16f),
                                                    RoundedCornerShape(14.dp)
                                                )
                                                .clickable { inlineMediaTab = tabIdx }
                                                .padding(vertical = 10.dp)
                                                .testTag("sync_direct_media_tab_$tabIdx"),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = if (tabIdx == 0) Icons.Default.MusicNote else Icons.Default.Movie,
                                                contentDescription = null,
                                                tint = if (selected) contrastContentColor(tabAccent) else Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = label,
                                                color = if (selected) contrastContentColor(tabAccent) else Color.White,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 12.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = inlineMediaQuery,
                                    onValueChange = { inlineMediaQuery = it },
                                    singleLine = true,
                                    placeholder = {
                                        Text(
                                            if (isHindi) "गाना या वीडियो खोजें..." else "Search audio or video...",
                                            fontSize = 12.sp
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Default.Search, contentDescription = null, tint = HybridCyan, modifier = Modifier.size(18.dp))
                                    },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = HybridCyan,
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        val directPool = if (inlineMediaTab == 0) musicList else videoList
                        val directMediaItems = if (inlineMediaQuery.isBlank()) {
                            directPool.take(40)
                        } else {
                            directPool.filter {
                                it.cleanTitle.contains(inlineMediaQuery, ignoreCase = true) ||
                                    it.artist.contains(inlineMediaQuery, ignoreCase = true)
                            }.take(40)
                        }
                        if (directMediaItems.isEmpty()) {
                            item(key = "direct_media_empty_plate") {
                                Surface(
                                    color = if (isSimpleMode) simpleSurface else Color(0xFF0E1726),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(18.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = if (inlineMediaQuery.isNotBlank()) {
                                                if (isHindi) "\"$inlineMediaQuery\" के लिए कोई ट्रैक नहीं मिला" else "No tracks matching \"$inlineMediaQuery\""
                                            } else {
                                                if (isHindi) "इस लाइब्रेरी में कोई ट्रैक नहीं मिला" else "No tracks available in this tab"
                                            },
                                            color = Color.White.copy(alpha = 0.8f),
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center
                                        )
                                        if (inlineMediaQuery.isNotBlank()) {
                                            OutlinedButton(
                                                onClick = { inlineMediaQuery = "" },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.height(48.dp)
                                            ) {
                                                Text(
                                                    text = if (isHindi) "खोज साफ़ करें" else "Clear Search",
                                                    color = HybridCyan,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        items(directMediaItems, key = { "direct_${it.id}" }) { media ->
                            val isActiveTrack = media.id == nowPlaying?.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (isActiveTrack) HybridEmerald.copy(alpha = 0.22f)
                                        else if (isSimpleMode) simpleSurface else Color.White.copy(alpha = 0.06f)
                                    )
                                    .border(
                                        1.dp,
                                        if (isActiveTrack) HybridEmerald else Color.White.copy(alpha = 0.10f),
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable {
                                        if (media.isVideo) {
                                            viewModel.playVideoInBackground(media, 0L, 1.0f)
                                        } else {
                                            viewModel.playMusic(media)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background((if (media.isVideo) HybridGold else HybridCyan).copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isActiveTrack && isPlaying) Icons.Default.GraphicEq else if (media.isVideo) Icons.Default.Movie else Icons.Default.MusicNote,
                                        contentDescription = null,
                                        tint = if (isActiveTrack) HybridEmerald else if (media.isVideo) HybridGold else HybridCyan,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = media.cleanTitle,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = media.artist.ifBlank { if (media.isVideo) "Video Audio" else "Audio Track" },
                                        color = Color.White.copy(alpha = 0.65f),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = if (isActiveTrack && isPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                                    contentDescription = "Play",
                                    tint = if (isActiveTrack) HybridEmerald else HybridCyan,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                }

                // =============================================================
                // ROLE 2: GUEST SYNCED LIVE STUDIO
                // =============================================================
                role == SyncPartyRole.GUEST -> {
                    item(key = "guest_synced_live_card") {
                        val pulseTransition = rememberInfiniteTransition(label = "sync_pulse")
                        val pulseAlpha by pulseTransition.animateFloat(
                            initialValue = 0.35f,
                            targetValue = 0.95f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(900, easing = LinearEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "pulse_alpha"
                        )
                        val qualityColor = when (guestSyncQuality) {
                            SyncQualityLevel.LOCKED -> HybridEmerald
                            SyncQualityLevel.GOOD -> HybridCyan
                            SyncQualityLevel.ADJUSTING -> HybridGold
                            SyncQualityLevel.RECONNECTING -> Color(0xFFFFAB40)
                        }
                        val qualityLabel = when (guestSyncQuality) {
                            SyncQualityLevel.LOCKED -> if (isHindi) "बीट लॉक्ड • ${guestRttMs}ms" else "BEAT LOCKED • ${guestRttMs}ms"
                            SyncQualityLevel.GOOD -> if (isHindi) "अच्छा सिंक • ${guestRttMs}ms" else "SYNC GOOD • ${guestRttMs}ms"
                            SyncQualityLevel.ADJUSTING -> if (isHindi) "बीट मिल रहा है..." else "ALIGNING • ${guestRttMs}ms"
                            SyncQualityLevel.RECONNECTING -> if (isHindi) "री-कनेक्ट हो रहा है..." else "RECONNECTING..."
                        }
                        val guestTrackDur = (nowPlaying?.duration?.takeIf { it > 0L } ?: 1L)

                        val cardTintColor = if (isConnecting) HybridGold else qualityColor
                        val guestPlateBg = if (isSimpleMode) simpleSurface else Color(0xFF0E1726)
                        Surface(
                            color = guestPlateBg,
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.2.dp, cardTintColor.copy(alpha = 0.48f), RoundedCornerShape(22.dp))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (isConnecting) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(HybridGold.copy(alpha = 0.20f))
                                            .border(1.dp, HybridGold.copy(alpha = pulseAlpha), RoundedCornerShape(50))
                                            .padding(horizontal = 14.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            color = HybridGold,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = if (isHindi) "कनेक्ट हो रहा है..." else "CONNECTING TO HOST...",
                                            color = HybridGold,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 11.5.sp
                                        )
                                    }

                                    Text(
                                        text = guestConnectedHost.ifBlank { if (isHindi) "होस्ट फ़ोन" else "Host Phone" },
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 17.sp,
                                        textAlign = TextAlign.Center
                                    )

                                    if (statusMessage.isNotBlank()) {
                                        Text(
                                            text = statusMessage,
                                            color = HybridCyan.copy(alpha = 0.90f),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                } else {
                                    // Quality Badge Pill + Live Beat Drift Meter
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(qualityColor.copy(alpha = 0.2f))
                                                .border(1.dp, qualityColor.copy(alpha = pulseAlpha), RoundedCornerShape(50))
                                                .padding(horizontal = 12.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(qualityColor.copy(alpha = pulseAlpha))
                                            )
                                            Text(
                                                text = qualityLabel,
                                                color = qualityColor,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 11.5.sp
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        val driftAbs = kotlin.math.abs(guestDriftMs)
                                        val driftTagColor = when {
                                            driftAbs <= 20L -> HybridEmerald
                                            driftAbs <= 90L -> HybridCyan
                                            else -> HybridGold
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(driftTagColor.copy(alpha = 0.16f))
                                                .border(1.dp, driftTagColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                text = "Drift ${if (guestDriftMs >= 0) "+" else ""}${guestDriftMs}ms",
                                                color = driftTagColor,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                    }

                                    SyncGuestSpeakerStageOrb(
                                        viewModel = viewModel,
                                        qualityColor = qualityColor,
                                        pulseAlpha = pulseAlpha
                                    )
                                    Text(
                                        text = if (isHindi) "कनेक्टेड • $guestConnectedHost (1/${HybridSyncMusicEngine.MAX_GUEST_DEVICES})"
                                        else "CONNECTED • $guestConnectedHost (1/${HybridSyncMusicEngine.MAX_GUEST_DEVICES})",
                                        color = HybridEmerald,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 12.5.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = nowPlaying?.cleanTitle ?: if (isHindi) "होस्ट के गाने का इंतज़ार..." else "Waiting for Host to play a song...",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 17.5.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                    if (statusMessage.isNotBlank()) {
                                        Text(
                                            text = statusMessage,
                                            color = HybridCyan.copy(alpha = 0.85f),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }

                                SyncLiveBeatSpectrumHost(
                                    viewModel = viewModel,
                                    isPlaying = isPlaying,
                                    primaryColor = qualityColor,
                                    secondaryColor = HybridCyan,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                )

                                // Live Song Progress Bar on Guest (isolated recomposition scope)
                                if (nowPlaying != null) {
                                    SyncGuestLiveProgressBar(
                                        viewModel = viewModel,
                                        guestTrackDur = guestTrackDur,
                                        isPlaying = isPlaying
                                    )
                                }

                                // 1-Tap Snap to Beat Button
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(HybridEmerald.copy(alpha = 0.18f))
                                        .border(1.dp, HybridEmerald.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                                        .clickable {
                                            HybridSyncMusicEngine.requestInstantResync()
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "बीट री-सिंक रिक्वेस्ट भेजी गई!" else "Snapping to Host beat...",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        .padding(vertical = 10.dp)
                                        .testTag("sync_guest_snap_btn"),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Sync, contentDescription = null, tint = HybridEmerald, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isHindi) "1-टैप बीट पर लॉक करें (Snap to Beat)" else "Snap to Beat (Instant Re-Sync)",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 12.5.sp
                                    )
                                }

                                // Speaker Channel Role Selector on Guest (Host-Assigned or Local Override)
                                SyncSpeakerChannelSelectorRow(
                                    title = if (isHindi) "स्पीकर चैनल ($guestTransport)" else "Speaker Channel ($guestTransport)",
                                    selected = guestSpeakerChannel,
                                    accentColor = HybridCyan,
                                    onSelect = { HybridSyncMusicEngine.setGuestSpeakerChannelLocal(it) }
                                )

                                // Fine Millisecond Beat Alignment Slider (-500ms to +500ms)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (isSimpleMode) simpleElevated else Color.Black.copy(alpha = 0.28f))
                                        .padding(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = if (isHindi) "बीट फाइन-सिंक (Offset)" else "Beat Fine-Sync Offset",
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                        Text(
                                            text = "${if (guestManualOffsetMs >= 0) "+" else ""}${guestManualOffsetMs} ms",
                                            color = HybridGold,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Slider(
                                        value = guestManualOffsetMs.toFloat(),
                                        onValueChange = { HybridSyncMusicEngine.setGuestManualOffsetMs(it.toInt()) },
                                        valueRange = -500f..500f,
                                        colors = SliderDefaults.colors(
                                            thumbColor = HybridCyan,
                                            activeTrackColor = HybridEmerald
                                        )
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        listOf(
                                            -50 to "-50ms",
                                            -10 to "-10ms",
                                            0 to "0ms",
                                            10 to "+10ms",
                                            50 to "+50ms"
                                        ).forEach { (delta, label) ->
                                            val isReset = delta == 0
                                            TextButton(
                                                onClick = {
                                                    if (isReset) HybridSyncMusicEngine.setGuestManualOffsetMs(0)
                                                    else HybridSyncMusicEngine.setGuestManualOffsetMs(guestManualOffsetMs + delta)
                                                },
                                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                            ) {
                                                Text(
                                                    text = label,
                                                    color = if (isReset) Color.White else HybridCyan,
                                                    fontSize = 11.sp,
                                                    fontWeight = if (isReset) FontWeight.Bold else FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }

                                // Live Party Reactions Strip
                                SyncPartyReactionBar(
                                    isHindi = isHindi,
                                    onSendReaction = { HybridSyncMusicEngine.sendPartyReaction(it) }
                                )

                                Button(
                                    onClick = {
                                        HybridSyncMusicEngine.stopParty()
                                        showJoinPanel = false
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252)),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Text(
                                        text = if (isConnecting) {
                                            if (isHindi) "कनेक्शन रद्द करें" else "Cancel Connection"
                                        } else {
                                            if (isHindi) "पार्टी छोड़ें" else "Leave Sync Party"
                                        },
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                }

                // =============================================================
                // ROLE 3: JOIN PARTY SCREEN (ONLY LARGE LIVE CAMERA QR SCANNER + COMPACT BOTTOM RADAR!)
                // =============================================================
                showJoinPanel -> {
                    val joinPlateBg = if (isSimpleMode) simpleSurface else Color(0xFF0E1726)
                    if (isConnecting) {
                        item(key = "join_connecting_plate") {
                            Surface(
                                color = HybridCyan.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, HybridCyan.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = HybridCyan,
                                        strokeWidth = 2.2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = statusMessage.ifBlank {
                                            if (isHindi) "होस्ट पार्टी से जुड़ रहा है..." else "Connecting to Host Party..."
                                        },
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // 1. LARGE LIVE CAMERA SQUARE QR SCANNER PLATE AT TOP
                    item(key = "join_qr_scanner_card") {
                        Surface(
                            color = joinPlateBg,
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.2.dp, HybridCyan.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isHindi) "होस्ट का लाइव QR कोड स्कैन करें" else "Scan Host's Live QR",
                                        color = Color.White,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 14.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    val syncBandText = remember(isLocalHotspotActive, isWifiP2pConnected, isWifiRadioOn) {
                                        val band = WifiDirectTransferEngine.getWifiBandInfoLabel(context)
                                        when {
                                            isWifiP2pConnected -> "Wi-Fi Direct + BT"
                                            isLocalHotspotActive -> "Hotspot + Wi-Fi 5G"
                                            band.contains("6 GHz", true) -> "6 GHz + BT Auto"
                                            band.contains("5 GHz", true) -> "5 GHz + BT Auto"
                                            else -> "Wi-Fi + BT Auto"
                                        }
                                    }
                                    Surface(
                                        color = HybridCyan.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.border(1.dp, HybridCyan.copy(alpha = 0.45f), RoundedCornerShape(50))
                                    ) {
                                        Text(
                                            text = syncBandText,
                                            color = HybridCyan,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                if (hasCameraPermission) {
                                    SyncCameraQrScannerBox(
                                        lifecycleOwner = lifecycleOwner,
                                        isHindi = isHindi,
                                        discoveredCount = discoveredParties.size,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(310.dp)
                                            .clip(RoundedCornerShape(18.dp)),
                                        onQrPayloadDecoded = { decodedPayload ->
                                            val parsed = HybridSyncMusicEngine.parseQrOrManualInput(decodedPayload)
                                            if (parsed != null && role == SyncPartyRole.IDLE) {
                                                HybridSyncMusicEngine.joinPartyFromQrSmart(context, parsed)
                                            }
                                        },
                                        onOpticalBarcodeLocked = {
                                            val discovered = discoveredParties.firstOrNull()
                                            if (discovered != null && role == SyncPartyRole.IDLE) {
                                                HybridSyncMusicEngine.connectFromRadarSmart(context, discovered)
                                            }
                                        }
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(250.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(Color.Black.copy(alpha = 0.35f))
                                            .border(1.dp, HybridCyan.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                                            .clickable { cameraOnlyLauncher.launch(Manifest.permission.CAMERA) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = HybridCyan, modifier = Modifier.size(44.dp))
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Text(
                                                text = if (isHindi) "QR स्कैनर चालू करने के लिए टैप करें" else "Tap to Allow Camera QR Scanner",
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.5.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Strictly 2 things on Join Screen: (1) Live Camera QR Scanner + (2) Interactive Sonar Radar!

                    // 2. INTERACTIVE SONAR RADAR SYSTEM + 1-TAP NEARBY PHONES (Wi-Fi/Hotspot + BLE/Bluetooth)
                    item(key = "compact_join_radar_bar") {
                        InteractiveSyncRadarSystem(
                            discoveredParties = discoveredParties,
                            isScanning = isScanningParties,
                            isHindi = isHindi,
                            isHostMode = false,
                            onPartyTap = { party ->
                                HybridSyncMusicEngine.connectFromRadarSmart(context, party)
                            },
                            onRescan = { HybridSyncMusicEngine.startDiscoveringParties(context) }
                        )
                    }
                }

                // =============================================================
                // ROLE 0: CLEAN HOME CHOICE (HOST PARTY vs JOIN PARTY + RADIO PLATE)
                // =============================================================
                else -> {
                    val idlePlateBg = if (isSimpleMode) simpleSurface else Color(0xFF0E1726)

                    // Slim Live Radio Readiness Plate (Wi-Fi/5GHz + Bluetooth)
                    item(key = "sync_home_radio_plate") {
                        val idleWifiBandLabel = remember(hostIp, isLocalHotspotActive, isWifiP2pConnected, isWifiRadioOn) {
                            val band = WifiDirectTransferEngine.getWifiBandInfoLabel(context)
                            when {
                                isWifiP2pConnected -> "Wi-Fi Direct 5G"
                                isLocalHotspotActive -> if (isHindi) "हॉटस्पॉट चालू" else "Hotspot ON"
                                band.isNotBlank() -> band
                                isWifiRadioOn -> "Wi-Fi Ready"
                                else -> if (isHindi) "Wi-Fi बंद" else "Wi-Fi Off"
                            }
                        }
                        Surface(
                            onClick = { refreshPartyPermissions() },
                            color = idlePlateBg,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                                .testTag("sync_radio_status_plate")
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
                                        tint = if (isWifiRadioOn || isLocalHotspotActive || isWifiP2pConnected) HybridEmerald else Color.White.copy(alpha = 0.45f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = idleWifiBandLabel,
                                        color = if (isWifiRadioOn || isLocalHotspotActive || isWifiP2pConnected) Color.White else Color.White.copy(alpha = 0.6f),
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
                                        tint = if (isBtRadioOn) Color(0xFF448AFF) else Color.White.copy(alpha = 0.45f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (isBtRadioOn) "BT Ready" else if (isHindi) "BT बंद" else "BT Off",
                                        color = if (isBtRadioOn) Color(0xFF82B1FF) else Color.White.copy(alpha = 0.55f),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.5.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // HOST & JOIN Big Hero Action Plates
                    item(key = "sync_home_role_cards") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // HOST PLATE -> Sequential 1-by-1 permissions -> Opens Single Live Square QR + Radar!
                            Surface(
                                onClick = {
                                    runWithCorePartyPermissions(forJoin = false) {
                                        showHostQrExpanded = true
                                        val activeTrack = nowPlaying ?: musicList.firstOrNull()
                                        HybridSyncMusicEngine.startHostParty(
                                            context = context,
                                            initialTrack = activeTrack,
                                            isPlaying = isPlaying,
                                            positionMs = viewModel.playbackPosition.value,
                                            speed = playbackSpeed
                                        )
                                        if (nowPlaying == null && activeTrack != null) {
                                            viewModel.playMusic(activeTrack)
                                        }
                                    }
                                },
                                color = idlePlateBg,
                                shape = RoundedCornerShape(22.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .border(1.2.dp, HybridEmerald.copy(alpha = 0.52f), RoundedCornerShape(22.dp))
                                    .testTag("sync_party_host_card")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(CircleShape)
                                            .background(HybridEmerald.copy(alpha = 0.18f))
                                            .border(1.4.dp, HybridEmerald, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.QrCode2,
                                            contentDescription = "Host Party",
                                            tint = HybridEmerald,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                    Text(
                                        text = if (isHindi) "होस्ट बनें (DJ)" else "Host Party",
                                        color = Color.White,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 15.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (isHindi) "लाइव QR + रडार" else "Live QR Code + Radar",
                                        color = HybridEmerald,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            // JOIN PLATE -> Sequential 1-by-1 permissions -> Opens Square QR Scanner + Radar!
                            Surface(
                                onClick = {
                                    runWithCorePartyPermissions(forJoin = true) {
                                        showJoinPanel = true
                                        joinTab = 0
                                    }
                                },
                                color = idlePlateBg,
                                shape = RoundedCornerShape(22.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .border(1.2.dp, HybridCyan.copy(alpha = 0.52f), RoundedCornerShape(22.dp))
                                    .testTag("sync_party_join_card")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(CircleShape)
                                            .background(HybridCyan.copy(alpha = 0.18f))
                                            .border(1.4.dp, HybridCyan, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.QrCodeScanner,
                                            contentDescription = "Join Party",
                                            tint = HybridCyan,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                    Text(
                                        text = if (isHindi) "पार्टी जॉइन करें" else "Join Party",
                                        color = Color.White,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 15.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (isHindi) "स्कैनर + लाइव रडार" else "QR Scanner + Live Radar",
                                        color = HybridCyan,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Clean Single-Row Room Code / Host IP Quick Connect Plate
                    item(key = "sync_home_pro_connect_bar") {
                        Surface(
                            color = idlePlateBg,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, HybridCyan.copy(alpha = 0.30f), RoundedCornerShape(18.dp))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = manualCodeOrIp,
                                    onValueChange = { manualCodeOrIp = it },
                                    singleLine = true,
                                    placeholder = {
                                        Text(
                                            text = if (isHindi) "रूम कोड (4 अंक) या होस्ट IP डालें..." else "Room Code (4-digit) or Host IP...",
                                            fontSize = 12.sp
                                        )
                                    },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = HybridCyan,
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("sync_manual_room_input")
                                )
                                val connectBg = if (isSimpleMode) simpleAccent else HybridCyan
                                Button(
                                    onClick = {
                                        val parsed = HybridSyncMusicEngine.parseQrOrManualInput(manualCodeOrIp)
                                        if (parsed != null) {
                                            runWithCorePartyPermissions(forJoin = true) {
                                                HybridSyncMusicEngine.joinPartyFromQrSmart(context, parsed)
                                            }
                                        } else {
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "सही 4-अंक कोड या IP डालें" else "Enter valid 4-digit Room Code or Host IP",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = connectBg,
                                        contentColor = contrastContentColor(connectBg)
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .height(52.dp)
                                        .testTag("sync_manual_join_btn")
                                ) {
                                    Text(
                                        text = if (isHindi) "जुड़ें" else "Join",
                                        fontWeight = FontWeight.Black,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Inline Song & Video-Song Picker Dialog for Host DJ
    if (showSongPickerSheet) {
        val activePool = if (songPickerTab == 0) musicList else videoList
        val filteredSongs = remember(activePool, songPickerQuery) {
            if (songPickerQuery.isBlank()) activePool.take(100)
            else activePool.filter {
                it.cleanTitle.contains(songPickerQuery, ignoreCase = true) ||
                    it.artist.contains(songPickerQuery, ignoreCase = true)
            }.take(100)
        }
        AlertDialog(
            onDismissRequest = { showSongPickerSheet = false },
            containerColor = if (isSimpleMode) simpleSurface else Color(0xFF0E1826),
            title = {
                Text(
                    text = if (isHindi) "पार्टी के लिए गाना चुनें" else "Pick Party Track",
                    color = Color.White,
                    fontWeight = FontWeight.Black
                )
            },
            text = {
                Column(modifier = Modifier.heightIn(max = 420.dp)) {
                    // Audio / Video-Songs Toggle Tabs
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            0 to (if (isHindi) "ऑडियो (${musicList.size})" else "Music (${musicList.size})"),
                            1 to (if (isHindi) "वीडियो गाने (${videoList.size})" else "Video Audio (${videoList.size})")
                        ).forEach { (tabIdx, label) ->
                            val selected = songPickerTab == tabIdx
                            val pickerTabBg = if (isSimpleMode) simpleAccent else HybridCyan
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) pickerTabBg else Color.White.copy(alpha = 0.08f))
                                    .clickable { songPickerTab = tabIdx }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) contrastContentColor(pickerTabBg) else Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 11.5.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = songPickerQuery,
                        onValueChange = { songPickerQuery = it },
                        singleLine = true,
                        placeholder = { Text(if (isHindi) "गाना खोजें..." else "Search song...") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = HybridCyan,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(filteredSongs, key = { it.id }) { song ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (song.id == nowPlaying?.id) HybridEmerald.copy(alpha = 0.22f)
                                        else Color.White.copy(alpha = 0.06f)
                                    )
                                    .clickable {
                                        if (song.isVideo) {
                                            viewModel.playVideoInBackground(song, 0L, 1.0f)
                                        } else {
                                            viewModel.playMusic(song)
                                        }
                                        showSongPickerSheet = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (song.isVideo) Icons.Default.Movie else Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = if (song.isVideo) HybridGold else HybridCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.cleanTitle,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = song.artist.ifBlank { if (song.isVideo) "Video Audio Track" else "Hybrid Audio" },
                                        color = Color.White.copy(alpha = 0.65f),
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSongPickerSheet = false }) {
                    Text(if (isHindi) "बंद करें" else "Close", color = HybridCyan)
                }
            }
        )
    }
}

private fun formatSyncTimeMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val min = totalSec / 60
    val sec = totalSec % 60
    return String.format(Locale.US, "%02d:%02d", min, sec)
}

@Composable
private fun SyncLiveBeatSpectrumHost(
    viewModel: PlayerViewModel,
    isPlaying: Boolean,
    primaryColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    val visualizerFreqs by viewModel.visualizerFrequencies.collectAsState()
    val beatEnergy by viewModel.beatEnergy.collectAsState()
    SyncLiveBeatSpectrumBar(
        frequencies = visualizerFreqs,
        beatEnergy = beatEnergy,
        isPlaying = isPlaying,
        primaryColor = primaryColor,
        secondaryColor = secondaryColor,
        modifier = modifier
    )
}

@Composable
private fun SyncHostDeckSeekBar(
    viewModel: PlayerViewModel,
    hasActiveTrack: Boolean,
    trackDurationMs: Long
) {
    val playbackPos by viewModel.playbackPosition.collectAsState()
    var isSeekingHost by remember { mutableStateOf(false) }
    var hostSeekFraction by remember { mutableFloatStateOf(0f) }
    val liveFraction = if (isSeekingHost) {
        hostSeekFraction
    } else {
        (playbackPos.toFloat() / trackDurationMs.toFloat()).coerceIn(0f, 1f)
    }
    val displayPosMs = if (isSeekingHost) (hostSeekFraction * trackDurationMs).toLong() else playbackPos

    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = liveFraction,
            onValueChange = {
                isSeekingHost = true
                hostSeekFraction = it
            },
            onValueChangeFinished = {
                val targetMs = (hostSeekFraction * trackDurationMs).toLong()
                viewModel.seekTo(targetMs)
                isSeekingHost = false
            },
            enabled = hasActiveTrack,
            colors = SliderDefaults.colors(
                thumbColor = HybridEmerald,
                activeTrackColor = HybridEmerald,
                inactiveTrackColor = Color.White.copy(alpha = 0.16f)
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatSyncTimeMs(displayPosMs),
                color = HybridCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = formatSyncTimeMs(if (hasActiveTrack) trackDurationMs else 0L),
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun SyncGuestSpeakerStageOrb(
    viewModel: PlayerViewModel,
    qualityColor: Color,
    pulseAlpha: Float
) {
    val beatEnergy by viewModel.beatEnergy.collectAsState()
    val guestStageGlow = (0.35f + beatEnergy * 0.65f).coerceIn(0.35f, 1f)
    Box(
        modifier = Modifier
            .size(68.dp)
            .clip(CircleShape)
            .background(qualityColor.copy(alpha = 0.16f * guestStageGlow))
            .border(2.5.dp, qualityColor.copy(alpha = pulseAlpha), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.SpeakerGroup,
            contentDescription = "Synced Speaker Stage",
            tint = qualityColor,
            modifier = Modifier.size(34.dp)
        )
    }
}

@Composable
private fun SyncGuestLiveProgressBar(
    viewModel: PlayerViewModel,
    guestTrackDur: Long,
    isPlaying: Boolean
) {
    val playbackPos by viewModel.playbackPosition.collectAsState()
    val guestProgress = (playbackPos.toFloat() / guestTrackDur.toFloat()).coerceIn(0f, 1f)
    Column(modifier = Modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            progress = { guestProgress },
            color = HybridEmerald,
            trackColor = Color.White.copy(alpha = 0.14f),
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(50))
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatSyncTimeMs(playbackPos), color = HybridCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(
                if (isPlaying) "▶ LIVE SYNC" else "⏸ PAUSED",
                color = HybridEmerald,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Black
            )
            Text(formatSyncTimeMs(guestTrackDur), color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp)
        }
    }
}

@Composable
private fun SyncLiveBeatSpectrumBar(
    frequencies: List<Float>,
    beatEnergy: Float,
    isPlaying: Boolean,
    primaryColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    val phase = if (isPlaying) {
        val anim = rememberInfiniteTransition(label = "sync_spectrum_idle")
        val animPhase by anim.animateFloat(
            initialValue = 0f,
            targetValue = 6.283185f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sync_spec_phase"
        )
        animPhase
    } else {
        0f
    }

    val primaryBrush = remember(primaryColor) {
        Brush.verticalGradient(listOf(primaryColor, primaryColor.copy(alpha = 0.42f)))
    }
    val secondaryBrush = remember(secondaryColor) {
        Brush.verticalGradient(listOf(secondaryColor, secondaryColor.copy(alpha = 0.42f)))
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.30f))
            .border(
                1.dp,
                primaryColor.copy(alpha = if (isPlaying) (0.28f + beatEnergy * 0.45f).coerceIn(0.28f, 0.75f) else 0.16f),
                RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val barCount = 16
            val gap = 4.dp.toPx()
            val barW = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(3f)
            for (i in 0 until barCount) {
                val raw = frequencies.getOrElse(i) { 0.15f }
                val wave = if (isPlaying) {
                    (raw.coerceIn(0.14f, 1.0f) * 0.75f + (0.25f * ((sin(phase + i * 0.55f) + 1f) * 0.5f)))
                        .coerceIn(0.16f, 1.0f)
                } else {
                    0.16f
                }
                val barH = size.height * wave
                val x = i * (barW + gap)
                val y = size.height - barH
                drawRoundRect(
                    brush = if (i % 2 == 0) primaryBrush else secondaryBrush,
                    topLeft = Offset(x, y),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }
        }
    }
}

@Composable
private fun SyncSpeakerChannelSelectorRow(
    title: String,
    selected: SyncSpeakerChannel,
    accentColor: Color,
    onSelect: (SyncSpeakerChannel) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            color = Color.White.copy(alpha = 0.78f),
            fontWeight = FontWeight.Bold,
            fontSize = 11.5.sp
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SyncSpeakerChannel.entries.forEach { ch ->
                val isSelected = ch == selected
                val isSimpleMode = SimpleModeUiState.isEnabled
                val chipBg = when {
                    isSelected -> if (isSimpleMode) SimpleModeUiState.accentColor() else accentColor
                    isSimpleMode -> SimpleModeUiState.elevatedSurfaceColor()
                    else -> Color.White.copy(alpha = 0.08f)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(chipBg)
                        .border(
                            1.dp,
                            if (isSelected) Color.White else if (isSimpleMode) SimpleModeUiState.dividerColor() else Color.White.copy(alpha = 0.16f),
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelect(ch) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ch.shortLabel,
                        color = if (isSelected) contrastContentColor(chipBg) else Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncPartyReactionBar(
    isHindi: Boolean,
    onSendReaction: (String) -> Unit
) {
    val reactions = remember { listOf("🔥", "🎵", "💃", "🔊", "❤️") }
    val isSimpleMode = SimpleModeUiState.isEnabled
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = if (isHindi) "लाइव पार्टी रिएक्शन भेजें" else "Send Live Party Vibe",
            color = Color.White.copy(alpha = 0.72f),
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            reactions.forEach { emoji ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSimpleMode) SimpleModeUiState.elevatedSurfaceColor() else Color.White.copy(alpha = 0.08f))
                        .border(
                            1.dp,
                            if (isSimpleMode) SimpleModeUiState.dividerColor() else Color.White.copy(alpha = 0.16f),
                            RoundedCornerShape(12.dp)
                        )
                        .clickable { onSendReaction(emoji) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = emoji, fontSize = 18.sp)
                }
            }
        }
    }
}


@Composable
private fun DiscoveredPartyCard(
    party: DiscoveredSyncParty,
    isHindi: Boolean,
    onJoinClick: () -> Unit
) {
    val isSimpleMode = SimpleModeUiState.isEnabled
    val isBt = party.bluetoothDevice != null || party.transport.contains("Bluetooth", ignoreCase = true)
    val accent = when {
        isSimpleMode -> SimpleModeUiState.accentColor()
        isBt -> Color(0xFF448AFF)
        else -> HybridCyan
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (isSimpleMode) SimpleModeUiState.surfaceColor() else Color(0xFF0E1D2D))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
            .clickable(onClick = onJoinClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isBt) Icons.Default.BluetoothAudio else Icons.Default.Podcasts,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(21.dp)
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = party.hostName,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${party.transport} • ♪ ${party.currentTrackTitle}",
                color = if (isSimpleMode) SimpleModeUiState.secondaryTextColor() else HybridEmerald,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        val connectBg = if (isSimpleMode) SimpleModeUiState.accentColor() else HybridEmerald
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(connectBg)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (isHindi) "कनेक्ट" else "CONNECT",
                color = contrastContentColor(connectBg),
                fontWeight = FontWeight.Black,
                fontSize = 11.sp
            )
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun BluetoothHostDeviceCard(
    device: BluetoothDevice,
    isHindi: Boolean,
    onConnectClick: () -> Unit
) {
    val isSimpleMode = SimpleModeUiState.isEnabled
    val devName = remember(device) { runCatching { device.name }.getOrNull().orEmpty().ifBlank { "Bluetooth Device" } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isSimpleMode) SimpleModeUiState.surfaceColor() else Color(0xFF0E1A2D))
            .border(1.dp, (if (isSimpleMode) SimpleModeUiState.accentColor() else Color(0xFF448AFF)).copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .clickable(onClick = onConnectClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.BluetoothAudio, contentDescription = null, tint = if (isSimpleMode) SimpleModeUiState.accentColor() else Color(0xFF82B1FF), modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = devName, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, maxLines = 1)
            Text(text = device.address, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
        }
        val btBtnBg = if (isSimpleMode) SimpleModeUiState.accentColor() else Color(0xFF448AFF)
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(btBtnBg)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (isHindi) "सिंक करें" else "BT SYNC",
                color = contrastContentColor(btBtnBg),
                fontWeight = FontWeight.Black,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun SyncPartyQrMatrixCanvas(
    payload: String,
    modifier: Modifier = Modifier
) {
    val matrix = remember(payload) { WifiDirectTransferEngine.generateLiveQrMatrix(payload) }
    Canvas(modifier = modifier) {
        val count = matrix.size
        if (count <= 0) return@Canvas
        val quiet = 2
        val total = count + quiet * 2
        val cell = minOf(size.width, size.height) / total.toFloat()
        val ox = (size.width - cell * total) / 2f
        val oy = (size.height - cell * total) / 2f
        drawRect(Color.White)
        for (r in 0 until count) {
            for (c in 0 until count) {
                if (matrix[r][c]) {
                    drawRect(
                        color = Color(0xFF0B1220),
                        topLeft = Offset(ox + (c + quiet) * cell, oy + (r + quiet) * cell),
                        size = Size(cell + 0.5f, cell + 0.5f)
                    )
                }
            }
        }
    }
}

@Composable
private fun InteractiveSyncRadarSystem(
    discoveredParties: List<DiscoveredSyncParty>,
    isScanning: Boolean,
    isHindi: Boolean,
    isHostMode: Boolean,
    onPartyTap: (DiscoveredSyncParty) -> Unit,
    onRescan: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "interactive_sync_radar")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sync_radar_sweep"
    )
    val pulseRadiusFrac by infiniteTransition.animateFloat(
        initialValue = 0.20f,
        targetValue = 0.96f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sync_radar_pulse"
    )

    val isSimpleMode = SimpleModeUiState.isEnabled
    val radarAccent = when {
        isSimpleMode -> SimpleModeUiState.accentColor()
        isHostMode -> HybridEmerald
        else -> HybridCyan
    }
    val nodeAnglesDeg = remember { floatArrayOf(35f, 145f, 225f, 310f, 90f) }
    val nodeRadiusFracs = remember { floatArrayOf(0.64f, 0.70f, 0.62f, 0.72f, 0.56f) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isSimpleMode) SimpleModeUiState.surfaceColor() else Color(0xFF0A1626))
            .border(1.dp, radarAccent.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Compact Horizontal Radar Header + Mini 78dp Circular Sonar Dish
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
                                radarAccent.copy(alpha = 0.22f),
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
                            color = radarAccent.copy(alpha = 0.28f),
                            radius = maxR * frac,
                            center = center,
                            style = Stroke(width = 0.9.dp.toPx())
                        )
                    }

                    drawCircle(
                        color = HybridEmerald.copy(alpha = (1f - pulseRadiusFrac).coerceIn(0f, 0.52f)),
                        radius = maxR * pulseRadiusFrac,
                        center = center,
                        style = Stroke(width = 1.4.dp.toPx())
                    )

                    drawLine(
                        color = radarAccent.copy(alpha = 0.16f),
                        start = Offset(center.x - maxR, center.y),
                        end = Offset(center.x + maxR, center.y),
                        strokeWidth = 0.8.dp.toPx()
                    )
                    drawLine(
                        color = radarAccent.copy(alpha = 0.16f),
                        start = Offset(center.x, center.y - maxR),
                        end = Offset(center.x, center.y + maxR),
                        strokeWidth = 0.8.dp.toPx()
                    )

                    drawArc(
                        brush = Brush.sweepGradient(
                            0f to Color.Transparent,
                            0.82f to Color.Transparent,
                            0.95f to radarAccent.copy(alpha = 0.24f),
                            1f to HybridEmerald.copy(alpha = 0.50f),
                            center = center
                        ),
                        startAngle = sweepAngle - 46f,
                        sweepAngle = 46f,
                        useCenter = true,
                        topLeft = Offset(center.x - maxR, center.y - maxR),
                        size = Size(maxR * 2f, maxR * 2f)
                    )

                    val rad = Math.toRadians(sweepAngle.toDouble())
                    drawLine(
                        color = HybridEmerald,
                        start = center,
                        end = Offset(
                            center.x + (maxR * cos(rad)).toFloat(),
                            center.y + (maxR * sin(rad)).toFloat()
                        ),
                        strokeWidth = 1.6.dp.toPx()
                    )
                }

                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(HybridEmerald, HybridCyan)))
                        .border(1.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isHostMode) Icons.Default.Podcasts else Icons.Default.Smartphone,
                        contentDescription = "This Phone",
                        tint = contrastContentColor(HybridEmerald),
                        modifier = Modifier.size(10.dp)
                    )
                }

                // Clean unclipped radar blips (full names shown clearly below without clipping)
                discoveredParties.take(5).forEachIndexed { idx, party ->
                    val angleDeg = nodeAnglesDeg[idx % nodeAnglesDeg.size]
                    val rFrac = nodeRadiusFracs[idx % nodeRadiusFracs.size]
                    val rad = Math.toRadians(angleDeg.toDouble())
                    val offsetX = (27f * rFrac * cos(rad)).dp
                    val offsetY = (27f * rFrac * sin(rad)).dp
                    val isBt = party.bluetoothDevice != null || party.transport.contains("Bluetooth", ignoreCase = true)
                    val blipColor = if (isBt) Color(0xFF448AFF) else HybridEmerald

                    Box(
                        modifier = Modifier
                            .offset(x = offsetX, y = offsetY)
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable { onPartyTap(party) },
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
                                imageVector = if (isBt) Icons.Default.BluetoothAudio else Icons.Default.PhoneAndroid,
                                contentDescription = party.hostName,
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
                            .background(if (discoveredParties.isNotEmpty()) HybridEmerald else radarAccent)
                    )
                    Text(
                        text = if (discoveredParties.isNotEmpty()) {
                            if (isHindi) "रडार • ${discoveredParties.size} फ़ोन मिला"
                            else "Radar • ${discoveredParties.size} Device Found"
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
                    text = if (discoveredParties.isNotEmpty()) {
                        if (isHindi) "जोड़ने के लिए नीचे डिवाइस पर टैप करें"
                        else "Tap a device below to connect"
                    } else {
                        if (isHindi) "Wi-Fi, Hotspot और Bluetooth सिंक सक्रिय"
                        else "Wi-Fi, Hotspot & Bluetooth active"
                    },
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(50))
                    .background(radarAccent.copy(alpha = 0.16f))
                    .border(1.dp, radarAccent.copy(alpha = 0.6f), RoundedCornerShape(50))
                    .clickable(onClick = onRescan)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("sync_radar_rescan_btn")
            ) {
                Text(
                    text = if (isHindi) "री-स्कैन" else "Rescan",
                    color = radarAccent,
                    fontWeight = FontWeight.Black,
                    fontSize = 10.5.sp
                )
            }
        }

        // 1-Tap Connect Cards for every discovered phone right inside the Radar Box
        if (discoveredParties.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                discoveredParties.forEach { party ->
                    DiscoveredPartyCard(
                        party = party,
                        isHindi = isHindi,
                        onJoinClick = { onPartyTap(party) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncCameraQrScannerBox(
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    isHindi: Boolean = false,
    discoveredCount: Int = 0,
    modifier: Modifier = Modifier,
    onQrPayloadDecoded: (String) -> Unit = {},
    @Suppress("UNUSED_PARAMETER")
    onOpticalBarcodeLocked: () -> Unit = {}
) {
    val currentOnQrDecoded by rememberUpdatedState(onQrPayloadDecoded)
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(lifecycleOwner) {
        onDispose {
            runCatching { cameraRef?.cameraControl?.enableTorch(false) }
            runCatching { boundProvider?.unbindAll() }
            runCatching { analysisExecutor.shutdownNow() }
            boundProvider = null
            cameraRef = null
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
            kotlinx.coroutines.delay(2200L)
        }
    }

    val scanAnim = rememberInfiniteTransition(label = "qr_laser")
    val laserPos by scanAnim.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laser_y"
    )

    Box(
        modifier = modifier
            .background(Color.Black)
            .border(1.5.dp, HybridCyan.copy(alpha = 0.78f), RoundedCornerShape(18.dp))
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    runCatching {
                        val cameraProvider = future.get()
                        boundProvider = cameraProvider
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }
                        val syncQrResSelector = ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    android.util.Size(1280, 720),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                )
                            )
                            .build()
                        val analysis = ImageAnalysis.Builder()
                            .setResolutionSelector(syncQrResSelector)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        var lastTriggerMs = 0L
                        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                            try {
                                val now = System.currentTimeMillis()
                                val decodedText = QrBarcodeDecoderHelper.decodeImageProxy(imageProxy)
                                if (!decodedText.isNullOrBlank() && now - lastTriggerMs > 1200L) {
                                    lastTriggerMs = now
                                    previewView.post { currentOnQrDecoded(decodedText) }
                                }
                            } catch (_: Exception) {
                            } finally {
                                imageProxy.close()
                            }
                        }
                        cameraProvider.unbindAll()
                        cameraRef = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            }
        )

        // Square Glowing Laser & Corner Reticle Overlay (generously inset so Flash icon never overlaps)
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

            drawLine(HybridCyan, Offset(left, top), Offset(left + cornerLen, top), strokeW, StrokeCap.Round)
            drawLine(HybridCyan, Offset(left, top), Offset(left, top + cornerLen), strokeW, StrokeCap.Round)
            drawLine(HybridCyan, Offset(right, top), Offset(right - cornerLen, top), strokeW, StrokeCap.Round)
            drawLine(HybridCyan, Offset(right, top), Offset(right, top + cornerLen), strokeW, StrokeCap.Round)
            drawLine(HybridCyan, Offset(left, bottom), Offset(left + cornerLen, bottom), strokeW, StrokeCap.Round)
            drawLine(HybridCyan, Offset(left, bottom), Offset(left, bottom - cornerLen), strokeW, StrokeCap.Round)
            drawLine(HybridCyan, Offset(right, bottom), Offset(right - cornerLen, bottom), strokeW, StrokeCap.Round)
            drawLine(HybridCyan, Offset(right, bottom), Offset(right, bottom - cornerLen), strokeW, StrokeCap.Round)

            val y = top + boxSize * laserPos
            drawLine(
                brush = Brush.horizontalGradient(listOf(Color.Transparent, HybridEmerald, HybridCyan, Color.Transparent)),
                start = Offset(left + 6f, y),
                end = Offset(right - 6f, y),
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
                .padding(4.dp)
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

        // Bottom live viewfinder hint pill
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            Text(
                text = if (discoveredCount > 0) {
                    if (isHindi) "$discoveredCount पास की पार्टी मिली • नीचे टैप करें" else "$discoveredCount Nearby Party • Tap Radar below"
                } else {
                    if (isHindi) "जोड़ने के लिए होस्ट का QR कोड स्कैन करें" else "Point camera at Host's QR code"
                },
                color = HybridCyan,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SyncWizardRadioToggleBtn(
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
