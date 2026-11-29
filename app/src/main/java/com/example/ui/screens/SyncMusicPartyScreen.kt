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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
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
import com.example.viewmodel.PlayerViewModel
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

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
    val isReconnecting by HybridSyncMusicEngine.isReconnecting.collectAsState()
    val hostSpeakerChannel by HybridSyncMusicEngine.hostSpeakerChannel.collectAsState()
    val guestSpeakerChannel by HybridSyncMusicEngine.guestSpeakerChannel.collectAsState()
    val latestReaction by HybridSyncMusicEngine.latestReaction.collectAsState()
    val isBtHostActive by HybridSyncMusicEngine.isBluetoothHostActive.collectAsState()
    val isScanningParties by HybridSyncMusicEngine.isScanningParties.collectAsState()

    val nowPlaying by viewModel.nowPlaying.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val playbackPos by viewModel.playbackPosition.collectAsState()
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val musicList by viewModel.musicItems.collectAsState()
    val videoList by viewModel.videoItems.collectAsState()

    var showJoinPanel by remember { mutableStateOf(false) }
    var joinTab by remember { mutableIntStateOf(0) } // 0 = QR & Barcode Scan, 1 = Nearby Radar, 2 = Bluetooth
    var manualCodeOrIp by remember { mutableStateOf("") }
    var showSongPickerSheet by remember { mutableStateOf(false) }
    var songPickerQuery by remember { mutableStateOf("") }
    var songPickerTab by remember { mutableIntStateOf(0) } // 0 = Audio, 1 = Video Songs
    var showHostQrExpanded by remember { mutableStateOf(true) }
    var pairedBtDevices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var visibleReactionId by remember { mutableLongStateOf(-1L) }

    LaunchedEffect(latestReaction?.id) {
        val id = latestReaction?.id ?: return@LaunchedEffect
        visibleReactionId = id
        kotlinx.coroutines.delay(3200L)
        if (visibleReactionId == id) {
            visibleReactionId = -1L
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasBtPermission by remember {
        mutableStateOf(WifiDirectTransferEngine.hasBluetoothPermissions(context))
    }

    val multiPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasCameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        hasBtPermission = WifiDirectTransferEngine.hasBluetoothPermissions(context)
        pairedBtDevices = HybridSyncMusicEngine.getPairedBluetoothDevices(context)
    }

    fun requestPartyPermissions() {
        val perms = buildList {
            add(Manifest.permission.CAMERA)
            addAll(WifiDirectTransferEngine.getRequiredWifiPermissions())
            addAll(WifiDirectTransferEngine.getRequiredBluetoothPermissions())
        }.distinct().toTypedArray()
        multiPermLauncher.launch(perms)
    }

    // Start UDP + Subnet discovery whenever the Join panel is visible
    LaunchedEffect(showJoinPanel, role) {
        if (showJoinPanel && role == SyncPartyRole.IDLE) {
            HybridSyncMusicEngine.startDiscoveringParties(context)
            pairedBtDevices = HybridSyncMusicEngine.getPairedBluetoothDevices(context)
        } else {
            HybridSyncMusicEngine.stopDiscovery()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            HybridSyncMusicEngine.stopDiscovery()
        }
    }

    BackHandler {
        if (showJoinPanel && role == SyncPartyRole.IDLE) {
            showJoinPanel = false
        } else {
            onBackClick()
        }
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
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSimpleMode) {
                IconButton(
                    onClick = {
                        if (showJoinPanel && role == SyncPartyRole.IDLE) {
                            showJoinPanel = false
                        } else {
                            onBackClick()
                        }
                    },
                    modifier = Modifier.size(44.dp)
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
                    size = 42.dp,
                    iconSize = 20.dp,
                    tintColor = HybridCyan,
                    glowColor = HybridCyan,
                    onClick = {
                        if (showJoinPanel && role == SyncPartyRole.IDLE) {
                            showJoinPanel = false
                        } else {
                            onBackClick()
                        }
                    }
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isHindi) "सिंक म्यूज़िक पार्टी" else "Sync Music Party",
                    color = Color.White,
                    fontWeight = FontWeight.Black,
                    fontSize = 19.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isHindi) "1 होस्ट + 5 फ़ोन • सराउंड स्प्लिट • ज़ीरो-ड्रिफ्ट" else "1 Host + 5 Phones • Surround L/R • Zero-Drift Sync",
                    color = if (isSimpleMode) simpleMuted else HybridCyan.copy(alpha = 0.85f),
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (role != SyncPartyRole.IDLE) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFFF5252).copy(alpha = 0.22f))
                        .border(1.dp, Color(0xFFFF5252), RoundedCornerShape(50))
                        .clickable {
                            HybridSyncMusicEngine.stopParty()
                            showJoinPanel = false
                            Toast.makeText(
                                context,
                                if (isHindi) "पार्टी बंद हो गई" else "Sync Party ended",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .testTag("sync_party_stop_btn")
                ) {
                    Text(
                        text = if (isHindi) "बंद करें" else "END",
                        color = Color(0xFFFF8A80),
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp
                    )
                }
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

        // Main Scrollable Body
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 42.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Live Status Pill
            item(key = "sync_status_banner") {
                val badgeColor = when {
                    isReconnecting -> HybridGold
                    role == SyncPartyRole.HOST -> HybridEmerald
                    role == SyncPartyRole.GUEST -> HybridCyan
                    else -> if (isSimpleMode) simpleAccent else HybridGold
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isSimpleMode) simpleSurface else badgeColor.copy(alpha = 0.12f))
                        .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when {
                            isReconnecting -> Icons.Default.Sync
                            role == SyncPartyRole.HOST -> Icons.Default.Podcasts
                            role == SyncPartyRole.GUEST -> Icons.Default.SpeakerGroup
                            else -> Icons.Default.MusicNote
                        },
                        contentDescription = null,
                        tint = badgeColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = statusMessage,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Quick Connectivity Bar: Hotspot | Wi-Fi | Bluetooth | Permissions
            item(key = "sync_quick_radios") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SyncRadioQuickChip(
                        icon = Icons.Default.WifiTethering,
                        label = if (isHindi) "हॉटस्पॉट ऑन करें" else "Hotspot",
                        tint = HybridGold,
                        onClick = { HybridSyncMusicEngine.openHotspotSettings(context) }
                    )
                    SyncRadioQuickChip(
                        icon = Icons.Default.Wifi,
                        label = if (isHindi) "वाई-फाई" else "Wi-Fi",
                        tint = HybridCyan,
                        onClick = { HybridSyncMusicEngine.openWifiSettings(context) }
                    )
                    SyncRadioQuickChip(
                        icon = Icons.Default.Bluetooth,
                        label = if (isHindi) "ब्लूटूथ" else "Bluetooth",
                        tint = Color(0xFF448AFF),
                        onClick = { HybridSyncMusicEngine.openBluetoothSettings(context) }
                    )
                    SyncRadioQuickChip(
                        icon = Icons.Default.VerifiedUser,
                        label = if (isHindi) "अनुमति दें" else "Permissions",
                        tint = HybridEmerald,
                        onClick = { requestPartyPermissions() }
                    )
                }
            }

            when {
                // =============================================================
                // ROLE 1: HOST PARTY STUDIO (QR + BARCODE + UP TO 5 DEVICES)
                // =============================================================
                role == SyncPartyRole.HOST -> {
                    val qrPayload = HybridSyncMusicEngine.buildQrPayload()

                    // 1. Collapsible Live QR + 1D Barcode Card
                    item(key = "host_qr_card") {
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 22.dp,
                            tintColor = HybridEmerald,
                            glassAlpha = 0.20f
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showHostQrExpanded = !showHostQrExpanded },
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.QrCode2,
                                            contentDescription = null,
                                            tint = HybridEmerald,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = if (isHindi) "QR / रूम $roomCode" else "QR & Room $roomCode",
                                            color = Color.White,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 14.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(HybridEmerald.copy(alpha = 0.22f))
                                                .border(1.dp, HybridEmerald, RoundedCornerShape(50))
                                                .padding(horizontal = 9.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = "${connectedGuests.size}/${HybridSyncMusicEngine.MAX_GUEST_DEVICES} PHONES",
                                                color = HybridEmerald,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                        Icon(
                                            imageVector = if (showHostQrExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = "Toggle QR",
                                            tint = Color.White.copy(alpha = 0.8f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }

                                AnimatedVisibility(visible = showHostQrExpanded) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        // High-Contrast White QR & 1D Barcode Sheet
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(18.dp))
                                                .background(Color.White)
                                                .padding(14.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            SyncPartyQrMatrixCanvas(
                                                payload = qrPayload,
                                                modifier = Modifier.size(176.dp)
                                            )
                                            SyncParty1DBarcodeCanvas(
                                                payload = qrPayload,
                                                modifier = Modifier
                                                    .fillMaxWidth(0.92f)
                                                    .height(38.dp)
                                            )
                                            Text(
                                                text = "ROOM: $roomCode  •  IP: $hostIp",
                                                color = Color(0xFF0E1726),
                                                fontWeight = FontWeight.Black,
                                                fontSize = 12.5.sp,
                                                letterSpacing = 0.6.sp
                                            )
                                            Text(
                                                text = if (isHindi) "केवल Hybrid Player ऐप से स्कैन करें (Hotspot / Wi-Fi / Bluetooth)"
                                                else "Scan with Hybrid Player • Hotspot, Wi-Fi or Bluetooth",
                                                color = Color(0xFF475569),
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 10.5.sp,
                                                textAlign = TextAlign.Center
                                            )
                                        }

                                        // Bluetooth Host Active Indicator
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.BluetoothAudio,
                                                contentDescription = null,
                                                tint = if (isBtHostActive) Color(0xFF448AFF) else Color.White.copy(alpha = 0.45f),
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (isBtHostActive) {
                                                    if (isHindi) "ब्लूटूथ सिंक सर्वर चालू ✓" else "Bluetooth RFCOMM Sync Active ✓"
                                                } else {
                                                    if (isHindi) "ब्लूटूथ चालू करके भी जोड़ सकते हैं" else "Enable Bluetooth for BT-only sync too"
                                                },
                                                color = if (isBtHostActive) Color(0xFF82B1FF) else Color.White.copy(alpha = 0.65f),
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. Pro Host DJ Now-Playing Control Deck (Live Seekbar + Re-Sync All + Surround L/R)
                    item(key = "host_dj_deck") {
                        val trackDurationMs = (nowPlaying?.duration?.takeIf { it > 0L } ?: 1L)
                        var isSeekingHost by remember { mutableStateOf(false) }
                        var hostSeekFraction by remember { mutableFloatStateOf(0f) }
                        val liveFraction = if (isSeekingHost) {
                            hostSeekFraction
                        } else {
                            (playbackPos.toFloat() / trackDurationMs.toFloat()).coerceIn(0f, 1f)
                        }
                        val displayPosMs = if (isSeekingHost) (hostSeekFraction * trackDurationMs).toLong() else playbackPos

                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 22.dp,
                            tintColor = HybridCyan,
                            glassAlpha = 0.20f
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
                                        Text(
                                            text = if (isHindi) "होस्ट DJ डेक (सब फ़ोन पर लाइव सिंक)" else "HOST DJ DECK • LIVE ON ALL PHONES",
                                            color = HybridCyan,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 10.sp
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
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(HybridCyan)
                                            .clickable { showSongPickerSheet = true }
                                            .padding(horizontal = 12.dp, vertical = 9.dp)
                                            .testTag("sync_host_pick_song_btn")
                                    ) {
                                        Text(
                                            text = if (isHindi) "गाना चुनें" else "Pick Song",
                                            color = Color.Black,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }

                                // Live Synced Seekbar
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
                                        enabled = nowPlaying != null,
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
                                            text = formatSyncTimeMs(if (nowPlaying != null) trackDurationMs else 0L),
                                            color = Color.White.copy(alpha = 0.65f),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }

                                // Transport Row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { viewModel.playPrevious() }) {
                                        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(30.dp))
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(CircleShape)
                                            .background(Brush.linearGradient(listOf(HybridEmerald, HybridCyan)))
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
                                            tint = Color.Black,
                                            modifier = Modifier.size(32.dp)
                                        )
                                    }
                                    IconButton(onClick = { viewModel.playNext() }) {
                                        Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(30.dp))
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
                                            .padding(horizontal = 10.dp, vertical = 9.dp)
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
                                            .padding(horizontal = 10.dp, vertical = 9.dp)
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

                    // 3. Connected Hybrid Player Devices (5 Slots Visual Bar + Per-Phone L/R Channel Control)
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

                    if (connectedGuests.isEmpty()) {
                        item(key = "host_no_guests") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (isSimpleMode) simpleSurface else Color.White.copy(alpha = 0.05f))
                                    .border(1.dp, if (isSimpleMode) simpleDivider else Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (isHindi) "दूसरे फ़ोन में Hybrid Player खोलें → Sync Music Party → Join Party → QR स्कैन करें या Nearby Radar पर टैप करें"
                                    else "On friend phones, open Hybrid Player → Sync Music Party → Join Party → Scan QR, tap Radar, or connect via Bluetooth",
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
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
                                // 1-Tap Per-Guest Spatial Speaker Channel Cycle Pill (Stereo / L / R / Bass+)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(HybridCyan.copy(alpha = 0.18f))
                                        .border(1.dp, HybridCyan.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                        .clickable {
                                            HybridSyncMusicEngine.setGuestSpeakerChannel(guest.id, guest.speakerChannel.next())
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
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
                        val guestProgress = (playbackPos.toFloat() / guestTrackDur.toFloat()).coerceIn(0f, 1f)

                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 24.dp,
                            tintColor = qualityColor,
                            glassAlpha = 0.24f
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Quality Badge Pill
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

                                Box(
                                    modifier = Modifier
                                        .size(68.dp)
                                        .clip(CircleShape)
                                        .background(qualityColor.copy(alpha = 0.16f))
                                        .border(2.5.dp, qualityColor.copy(alpha = pulseAlpha), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SpeakerGroup,
                                        contentDescription = null,
                                        tint = qualityColor,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                                Text(
                                    text = if (isHindi) "लाइव सिंक: $guestConnectedHost" else "LIVE SYNCED WITH $guestConnectedHost",
                                    color = HybridEmerald,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 13.sp,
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

                                // Live Song Progress Bar on Guest
                                if (nowPlaying != null) {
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

                                // 1-Tap Snap to Beat Button
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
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
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        TextButton(onClick = { HybridSyncMusicEngine.setGuestManualOffsetMs(guestManualOffsetMs - 50) }) {
                                            Text("-50ms", color = HybridCyan, fontSize = 11.sp)
                                        }
                                        TextButton(onClick = { HybridSyncMusicEngine.setGuestManualOffsetMs(0) }) {
                                            Text("Reset 0ms", color = Color.White, fontSize = 11.sp)
                                        }
                                        TextButton(onClick = { HybridSyncMusicEngine.setGuestManualOffsetMs(guestManualOffsetMs + 50) }) {
                                            Text("+50ms", color = HybridCyan, fontSize = 11.sp)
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
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (isHindi) "पार्टी छोड़ें" else "Leave Sync Party",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                }

                // =============================================================
                // ROLE 3: JOIN PARTY HUB (QR/BARCODE SCANNER | RADAR | BLUETOOTH)
                // =============================================================
                showJoinPanel -> {
                    item(key = "join_method_tabs") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple(0, Icons.Default.QrCodeScanner, if (isHindi) "QR / बारकोड" else "QR / Code"),
                                Triple(1, Icons.Default.Radar, if (isHindi) "नज़दीकी रडार" else "Radar (${discoveredParties.size})"),
                                Triple(2, Icons.Default.Bluetooth, if (isHindi) "ब्लूटूथ" else "Bluetooth")
                            ).forEach { (tabIdx, icon, label) ->
                                val selected = joinTab == tabIdx
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (selected) HybridCyan else Color.White.copy(alpha = 0.08f))
                                        .border(
                                            1.dp,
                                            if (selected) Color.White else Color.White.copy(alpha = 0.16f),
                                            RoundedCornerShape(14.dp)
                                        )
                                        .clickable {
                                            joinTab = tabIdx
                                            if (tabIdx == 1) HybridSyncMusicEngine.startDiscoveringParties(context)
                                            if (tabIdx == 2) pairedBtDevices = HybridSyncMusicEngine.getPairedBluetoothDevices(context)
                                        }
                                        .padding(vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (selected) Color.Black else Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = label,
                                        color = if (selected) Color.Black else Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    when (joinTab) {
                        0 -> {
                            // Live CameraX QR / Barcode Scanner + Manual Room Code / IP
                            item(key = "join_qr_scanner_card") {
                                LiquidGlassBox(
                                    modifier = Modifier.fillMaxWidth(),
                                    cornerRadius = 22.dp,
                                    tintColor = HybridCyan,
                                    glassAlpha = 0.20f
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = if (isHindi) "होस्ट का QR या बारकोड स्कैन करें" else "Scan Host's QR or Barcode",
                                            color = Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 14.5.sp
                                        )

                                        if (hasCameraPermission) {
                                            SyncCameraQrScannerBox(
                                                lifecycleOwner = lifecycleOwner,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(210.dp)
                                                    .clip(RoundedCornerShape(18.dp)),
                                                onQrPayloadDecoded = { decodedPayload ->
                                                    val parsed = HybridSyncMusicEngine.parseQrOrManualInput(decodedPayload)
                                                    if (parsed != null && role == SyncPartyRole.IDLE) {
                                                        HybridSyncMusicEngine.joinPartyOverLan(
                                                            context = context,
                                                            hostIp = parsed.hostIp,
                                                            ctrlPort = parsed.ctrlPort,
                                                            streamPort = parsed.streamPort,
                                                            expectedHostName = parsed.hostName
                                                        )
                                                    }
                                                },
                                                onOpticalBarcodeLocked = {
                                                    val discovered = discoveredParties.firstOrNull()
                                                    if (discovered != null && role == SyncPartyRole.IDLE) {
                                                        HybridSyncMusicEngine.joinPartyOverLan(
                                                            context = context,
                                                            hostIp = discovered.hostIp,
                                                            ctrlPort = discovered.ctrlPort,
                                                            streamPort = discovered.streamPort,
                                                            expectedHostName = discovered.hostName
                                                        )
                                                    } else if (role == SyncPartyRole.IDLE) {
                                                        // Trigger instant Hotspot default gateway join attempt
                                                        val myIp = WifiDirectTransferEngine.getLocalWifiIpAddress(context)
                                                        val gatewayIp = if (myIp.count { it == '.' } == 3) {
                                                            "${myIp.substringBeforeLast('.')}.1"
                                                        } else {
                                                            "192.168.43.1"
                                                        }
                                                        HybridSyncMusicEngine.joinPartyOverLan(
                                                            context = context,
                                                            hostIp = gatewayIp,
                                                            expectedHostName = "Hybrid Host"
                                                        )
                                                    }
                                                }
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(140.dp)
                                                    .clip(RoundedCornerShape(18.dp))
                                                    .background(Color.Black.copy(alpha = 0.35f))
                                                    .border(1.dp, HybridCyan.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                                                    .clickable { requestPartyPermissions() },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = HybridCyan, modifier = Modifier.size(36.dp))
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    Text(
                                                        text = if (isHindi) "कैमरा स्कैनर चालू करने के लिए टैप करें" else "Tap to Allow Camera QR/Barcode Scanner",
                                                        color = Color.White,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 12.5.sp
                                                    )
                                                }
                                            }
                                        }

                                        // Direct Room Code / Host IP Entry
                                        OutlinedTextField(
                                            value = manualCodeOrIp,
                                            onValueChange = { manualCodeOrIp = it },
                                            singleLine = true,
                                            label = {
                                                Text(
                                                    if (isHindi) "रूम कोड या होस्ट IP (उदा. 192.168.43.1)" else "Room Code or Host IP (e.g. 192.168.43.1)",
                                                    fontSize = 12.sp
                                                )
                                            },
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = HybridCyan,
                                                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                                                focusedTextColor = Color.White,
                                                unfocusedTextColor = Color.White
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("sync_join_manual_input")
                                        )

                                        Button(
                                            onClick = {
                                                val parsed = HybridSyncMusicEngine.parseQrOrManualInput(manualCodeOrIp)
                                                if (parsed != null) {
                                                    HybridSyncMusicEngine.joinPartyOverLan(
                                                        context = context,
                                                        hostIp = parsed.hostIp,
                                                        ctrlPort = parsed.ctrlPort,
                                                        streamPort = parsed.streamPort,
                                                        expectedHostName = parsed.hostName
                                                    )
                                                } else {
                                                    Toast.makeText(
                                                        context,
                                                        if (isHindi) "कृपया सही रूम कोड या IP डालें" else "Please enter a valid Room Code or Host IP",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = HybridEmerald),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("sync_join_connect_btn")
                                        ) {
                                            Text(
                                                text = if (isHindi) "सिंक पार्टी में जुड़ें" else "Connect & Sync Music",
                                                color = Color.Black,
                                                fontWeight = FontWeight.Black
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        1 -> {
                            // Nearby Discovered Hybrid Player Parties Radar
                            item(key = "radar_refresh_row") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isScanningParties) {
                                            if (isHindi) "आस-पास की Hybrid Party खोज रहे हैं..." else "Scanning Hotspot / Wi-Fi Radar..."
                                        } else {
                                            if (isHindi) "उपलब्ध Hybrid Player पार्टी (${discoveredParties.size})" else "Nearby Hybrid Parties (${discoveredParties.size})"
                                        },
                                        color = HybridCyan,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp
                                    )
                                    TextButton(onClick = { HybridSyncMusicEngine.startDiscoveringParties(context) }) {
                                        Text(if (isHindi) "रिफ्रेश" else "Rescan", color = HybridEmerald, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                            if (discoveredParties.isEmpty()) {
                                item(key = "radar_empty") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(Color.White.copy(alpha = 0.05f))
                                            .padding(18.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (isHindi) "होस्ट फ़ोन के Hotspot या एक ही Wi-Fi से जुड़ें — Hybrid Player पार्टी अपने आप यहाँ दिख जाएगी!"
                                            else "Connect to the Host phone's Hotspot or same Wi-Fi — Hybrid Player parties appear here automatically!",
                                            color = Color.White.copy(alpha = 0.72f),
                                            fontSize = 12.sp,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            } else {
                                items(discoveredParties, key = { it.hostIp }) { party ->
                                    DiscoveredPartyCard(
                                        party = party,
                                        isHindi = isHindi,
                                        onJoinClick = {
                                            HybridSyncMusicEngine.joinPartyOverLan(
                                                context = context,
                                                hostIp = party.hostIp,
                                                ctrlPort = party.ctrlPort,
                                                streamPort = party.streamPort,
                                                expectedHostName = party.hostName
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        2 -> {
                            // Paired Bluetooth Hybrid Player Devices
                            item(key = "bt_header_row") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isHindi) "पेयर्ड ब्लूटूथ डिवाइस (${pairedBtDevices.size})" else "Paired Bluetooth Devices (${pairedBtDevices.size})",
                                        color = Color(0xFF82B1FF),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp
                                    )
                                    TextButton(onClick = {
                                        if (!hasBtPermission) {
                                            requestPartyPermissions()
                                        } else {
                                            pairedBtDevices = HybridSyncMusicEngine.getPairedBluetoothDevices(context)
                                        }
                                    }) {
                                        Text(
                                            if (!hasBtPermission) (if (isHindi) "अनुमति दें" else "Allow BT") else (if (isHindi) "रिफ्रेश" else "Refresh"),
                                            color = HybridEmerald,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                            }
                            if (pairedBtDevices.isEmpty()) {
                                item(key = "bt_empty") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(Color.White.copy(alpha = 0.05f))
                                            .padding(18.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (isHindi) "ब्लूटूथ चालू करें और होस्ट फ़ोन को पेयर करें, फिर यहाँ टैप करके सीधे ब्लूटूथ से सिंक म्यूज़िक चलाएँ!"
                                            else "Turn on Bluetooth and pair with the Host phone, then tap it here to sync music directly over Bluetooth!",
                                            color = Color.White.copy(alpha = 0.72f),
                                            fontSize = 12.sp,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            } else {
                                items(pairedBtDevices, key = { it.address }) { btDev ->
                                    BluetoothHostDeviceCard(
                                        device = btDev,
                                        isHindi = isHindi,
                                        onConnectClick = {
                                            HybridSyncMusicEngine.joinPartyOverBluetooth(context, btDev)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // =============================================================
                // ROLE 0: CLEAN HOME CHOICE (HOST PARTY vs JOIN PARTY)
                // =============================================================
                else -> {
                    item(key = "sync_home_hero") {
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 24.dp,
                            tintColor = HybridEmerald,
                            glassAlpha = 0.22f
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(50.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Brush.linearGradient(listOf(HybridEmerald, HybridCyan))),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SpeakerGroup,
                                            contentDescription = null,
                                            tint = Color.Black,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isHindi) "मल्टी-फ़ोन लाइव म्यूज़िक शेयरिंग" else "Multi-Phone Live Sync Party",
                                            color = Color.White,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 16.5.sp
                                        )
                                        Text(
                                            text = if (isHindi) "1 होस्ट + 5 गेस्ट फ़ोन • बिना इंटरनेट • केवल Hybrid Player"
                                            else "1 Host + up to 5 Guest Phones • Offline • Hybrid Player Only",
                                            color = HybridCyan,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }
                                Text(
                                    text = if (isHindi) "एक फ़ोन में जो गाना बजेगा, वही गाना एक साथ 5 दोस्तों के फ़ोन में बिल्कुल सिंक होकर बजेगा — Hotspot, Wi-Fi, Bluetooth या QR/Barcode से तुरंत जुड़ें!"
                                    else "Play any song on your phone and stream it in tight beat-sync to up to 5 friends' phones at once via Hotspot, Wi-Fi, Bluetooth, or instant QR & Barcode.",
                                    color = Color.White.copy(alpha = 0.80f),
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }

                    // HOST & JOIN Big Hero Action Cards
                    item(key = "sync_home_role_cards") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // HOST CARD
                            LiquidGlassBox(
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("sync_party_host_card"),
                                cornerRadius = 22.dp,
                                tintColor = HybridEmerald,
                                glassAlpha = 0.24f,
                                onClick = {
                                    val activeTrack = nowPlaying ?: musicList.firstOrNull()
                                    HybridSyncMusicEngine.startHostParty(
                                        context = context,
                                        initialTrack = activeTrack,
                                        isPlaying = isPlaying,
                                        positionMs = playbackPos,
                                        speed = playbackSpeed
                                    )
                                    if (nowPlaying == null && activeTrack != null) {
                                        viewModel.playMusic(activeTrack)
                                    }
                                }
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
                                            .background(HybridEmerald.copy(alpha = 0.22f))
                                            .border(1.5.dp, HybridEmerald, CircleShape),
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
                                        fontSize = 15.5.sp
                                    )
                                    Text(
                                        text = if (isHindi) "QR / बारकोड बनाएं और 5 फ़ोन जोड़ें" else "Generate QR/Barcode & sync up to 5 phones",
                                        color = Color.White.copy(alpha = 0.72f),
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            // JOIN CARD
                            LiquidGlassBox(
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("sync_party_join_card"),
                                cornerRadius = 22.dp,
                                tintColor = HybridCyan,
                                glassAlpha = 0.24f,
                                onClick = {
                                    showJoinPanel = true
                                    joinTab = 0
                                }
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
                                            .background(HybridCyan.copy(alpha = 0.22f))
                                            .border(1.5.dp, HybridCyan, CircleShape),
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
                                        fontSize = 15.5.sp
                                    )
                                    Text(
                                        text = if (isHindi) "QR स्कैन, रडार या ब्लूटूथ से जुड़ें" else "Scan QR, tap Radar, or join via Bluetooth",
                                        color = Color.White.copy(alpha = 0.72f),
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    // 3-Step Quick Guide Card
                    item(key = "sync_how_it_works") {
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 20.dp,
                            tintColor = HybridGold,
                            glassAlpha = 0.14f
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text(
                                    text = if (isHindi) "कैसे चलाएं (3 आसान स्टेप्स):" else "How It Works (3 Simple Steps):",
                                    color = HybridGold,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = if (isHindi) {
                                        "1. होस्ट फ़ोन पर Hotspot या Bluetooth चालू करें और 'होस्ट बनें' दबाएँ।\n" +
                                            "2. बाकी (1 से 5) Hybrid Player फ़ोन में 'पार्टी जॉइन करें' दबाकर QR/Barcode स्कैन करें, Radar से चुनें या Bluetooth से जुड़ें।\n" +
                                            "3. होस्ट पर कोई भी गाना चलाएँ, Pause या Next करें — सभी 5 फ़ोन में वही गाना तुरंत साथ बजेगा!"
                                    } else {
                                        "1. Turn on Hotspot, shared Wi-Fi, or Bluetooth on the Host phone and tap 'Host Party'.\n" +
                                            "2. On up to 5 other phones running Hybrid Player, tap 'Join Party' and scan the QR/Barcode, tap Radar, or select Bluetooth.\n" +
                                            "3. Play, pause, seek, or switch songs on the Host — every connected phone plays in real-time sync!"
                                    },
                                    color = Color.White.copy(alpha = 0.82f),
                                    fontSize = 11.5.sp,
                                    lineHeight = 17.sp
                                )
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
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) HybridCyan else Color.White.copy(alpha = 0.08f))
                                    .clickable { songPickerTab = tabIdx }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) Color.Black else Color.White,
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
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) accentColor else Color.White.copy(alpha = 0.08f))
                        .border(
                            1.dp,
                            if (isSelected) Color.White else Color.White.copy(alpha = 0.16f),
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelect(ch) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ch.shortLabel,
                        color = if (isSelected) Color.Black else Color.White,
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
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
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
private fun SyncRadioQuickChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.55f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
        Text(text = label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
    }
}

@Composable
private fun DiscoveredPartyCard(
    party: DiscoveredSyncParty,
    isHindi: Boolean,
    onJoinClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF0E1D2D))
            .border(1.dp, HybridCyan.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .clickable(onClick = onJoinClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(HybridCyan.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Podcasts, contentDescription = null, tint = HybridCyan, modifier = Modifier.size(22.dp))
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${party.hostName} • Room ${party.roomCode}",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "♪ ${party.currentTrackTitle} • ${party.connectedCount}/${party.maxGuests} phones",
                color = HybridEmerald,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(HybridEmerald)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (isHindi) "जुड़ें" else "JOIN",
                color = Color.Black,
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
    val devName = remember(device) { runCatching { device.name }.getOrNull().orEmpty().ifBlank { "Bluetooth Device" } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF0E1A2D))
            .border(1.dp, Color(0xFF448AFF).copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .clickable(onClick = onConnectClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.BluetoothAudio, contentDescription = null, tint = Color(0xFF82B1FF), modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = devName, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, maxLines = 1)
            Text(text = device.address, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF448AFF))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (isHindi) "सिंक करें" else "BT SYNC",
                color = Color.White,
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
private fun SyncParty1DBarcodeCanvas(
    payload: String,
    modifier: Modifier = Modifier
) {
    val bars = remember(payload) {
        buildList {
            // Start guard
            add(2); add(1); add(1); add(2)
            payload.toByteArray(Charsets.UTF_8).forEach { b ->
                val v = b.toInt() and 0xFF
                for (bit in 7 downTo 0) {
                    add(if (((v ushr bit) and 1) == 1) 2 else 1)
                }
            }
            // End guard
            add(2); add(1); add(2)
        }
    }
    Canvas(modifier = modifier) {
        drawRect(Color.White)
        val totalUnits = bars.sum().coerceAtLeast(1)
        val unitW = size.width / totalUnits.toFloat()
        var x = 0f
        bars.forEachIndexed { idx, units ->
            val w = units * unitW
            if (idx % 2 == 0) {
                drawRect(Color(0xFF0B1220), Offset(x, 2f), Size(w, size.height - 4f))
            }
            x += w
        }
    }
}

@Composable
private fun SyncCameraQrScannerBox(
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    modifier: Modifier = Modifier,
    onQrPayloadDecoded: (String) -> Unit = {},
    onOpticalBarcodeLocked: () -> Unit
) {
    val currentOnQrDecoded by rememberUpdatedState(onQrPayloadDecoded)
    val currentOnLocked by rememberUpdatedState(onOpticalBarcodeLocked)
    var hasTriggered by remember { mutableStateOf(false) }
    val scanAnim = rememberInfiniteTransition(label = "qr_laser")
    val laserPos by scanAnim.animateFloat(
        initialValue = 0.12f,
        targetValue = 0.88f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laser_y"
    )

    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val executor = Executors.newSingleThreadExecutor()
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    runCatching {
                        val cameraProvider = future.get()
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        var consecutiveHighContrast = 0
                        analysis.setAnalyzer(executor) { imageProxy ->
                            try {
                                if (!hasTriggered) {
                                    val decodedText = QrBarcodeDecoderHelper.decodeImageProxy(imageProxy)
                                    if (!decodedText.isNullOrBlank()) {
                                        hasTriggered = true
                                        previewView.post { currentOnQrDecoded(decodedText) }
                                    } else {
                                        val plane = imageProxy.planes.firstOrNull()
                                        if (plane != null) {
                                            val buf = plane.buffer
                                            val w = imageProxy.width
                                            val h = imageProxy.height
                                            val rowStride = plane.rowStride
                                            val midRow = h / 2
                                            var transitions = 0
                                            var prevDark = false
                                            val startX = w / 4
                                            val endX = (w * 3) / 4
                                            for (x in startX until endX step 3) {
                                                val idx = midRow * rowStride + x
                                                if (idx < buf.limit()) {
                                                    val luma = buf.get(idx).toInt() and 0xFF
                                                    val isDark = luma < 110
                                                    if (x > startX && isDark != prevDark) transitions++
                                                    prevDark = isDark
                                                }
                                            }
                                            if (transitions >= 18) {
                                                consecutiveHighContrast++
                                                if (consecutiveHighContrast >= 5) {
                                                    hasTriggered = true
                                                    previewView.post { currentOnLocked() }
                                                }
                                            } else {
                                                consecutiveHighContrast = (consecutiveHighContrast - 1).coerceAtLeast(0)
                                            }
                                        }
                                    }
                                }
                            } catch (_: Exception) {
                            } finally {
                                imageProxy.close()
                            }
                        }
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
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

        // Glowing Laser & Corner Reticle Overlay
        Canvas(modifier = Modifier.fillMaxSize()) {
            val y = size.height * laserPos
            drawLine(
                brush = Brush.horizontalGradient(listOf(Color.Transparent, HybridEmerald, HybridCyan, Color.Transparent)),
                start = Offset(size.width * 0.12f, y),
                end = Offset(size.width * 0.88f, y),
                strokeWidth = 4f
            )
        }
    }
}
