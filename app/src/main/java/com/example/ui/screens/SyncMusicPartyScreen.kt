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
import com.example.helpers.WifiDirectTransferEngine
import com.example.ui.components.LiquidGlassBox
import com.example.ui.components.LiquidGlassIconOrb
import com.example.ui.i18n.WorldLanguageEngine
import com.example.ui.theme.HybridCyan
import com.example.ui.theme.HybridEmerald
import com.example.ui.theme.HybridGold
import com.example.viewmodel.PlayerViewModel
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
    val isBtHostActive by HybridSyncMusicEngine.isBluetoothHostActive.collectAsState()
    val isScanningParties by HybridSyncMusicEngine.isScanningParties.collectAsState()

    val nowPlaying by viewModel.nowPlaying.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val playbackPos by viewModel.playbackPosition.collectAsState()
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val musicList by viewModel.musicItems.collectAsState()

    var showJoinPanel by remember { mutableStateOf(false) }
    var joinTab by remember { mutableIntStateOf(0) } // 0 = QR & Barcode Scan, 1 = Nearby Radar, 2 = Bluetooth
    var manualCodeOrIp by remember { mutableStateOf("") }
    var showSongPickerSheet by remember { mutableStateOf(false) }
    var songPickerQuery by remember { mutableStateOf("") }
    var pairedBtDevices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF060E18), Color(0xFF0B1626), Color(0xFF060B12))
                )
            )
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
            Spacer(modifier = Modifier.width(12.dp))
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
                    text = if (isHindi) "एक साथ 5 Hybrid Player फ़ोन पर वही गाना चलाएँ" else "Play the exact same song on up to 5 Hybrid Player phones",
                    color = HybridCyan.copy(alpha = 0.85f),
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
                        .padding(horizontal = 11.dp, vertical = 6.dp)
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

        // Main Scrollable Body
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 42.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Live Status Pill
            item(key = "sync_status_banner") {
                val badgeColor = when (role) {
                    SyncPartyRole.HOST -> HybridEmerald
                    SyncPartyRole.GUEST -> HybridCyan
                    SyncPartyRole.IDLE -> HybridGold
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(badgeColor.copy(alpha = 0.12f))
                        .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when (role) {
                            SyncPartyRole.HOST -> Icons.Default.Podcasts
                            SyncPartyRole.GUEST -> Icons.Default.SpeakerGroup
                            SyncPartyRole.IDLE -> Icons.Default.MusicNote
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
                        overflow = TextOverflow.Ellipsis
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

                    // 1. Live QR + 1D Barcode Card
                    item(key = "host_qr_card") {
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 24.dp,
                            tintColor = HybridEmerald,
                            glassAlpha = 0.22f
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
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isHindi) "QR / बारकोड स्कैन करवाएं" else "Scan QR or Barcode to Sync",
                                        color = Color.White,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 15.sp
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(HybridEmerald.copy(alpha = 0.22f))
                                            .border(1.dp, HybridEmerald, RoundedCornerShape(50))
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "${connectedGuests.size}/${HybridSyncMusicEngine.MAX_GUEST_DEVICES} PHONES",
                                            color = HybridEmerald,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 11.sp
                                        )
                                    }
                                }

                                // High-Contrast White QR & 1D Barcode Sheet
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(Color.White)
                                        .padding(14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    SyncPartyQrMatrixCanvas(
                                        payload = qrPayload,
                                        modifier = Modifier.size(188.dp)
                                    )
                                    SyncParty1DBarcodeCanvas(
                                        payload = qrPayload,
                                        modifier = Modifier
                                            .fillMaxWidth(0.92f)
                                            .height(42.dp)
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
                                        else "Exclusive to Hybrid Player • Connect via Hotspot, Wi-Fi or Bluetooth",
                                        color = Color(0xFF475569),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 10.5.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }

                                // Bluetooth Host Active Indicator
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.BluetoothAudio,
                                            contentDescription = null,
                                            tint = if (isBtHostActive) Color(0xFF448AFF) else Color.White.copy(alpha = 0.45f),
                                            modifier = Modifier.size(17.dp)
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

                    // 2. Host DJ Now-Playing Control Deck
                    item(key = "host_dj_deck") {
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
                                            text = if (isHindi) "होस्ट DJ डेक (सब फ़ोन पर यही बजेगा)" else "HOST DJ DECK (PLAYING ON ALL PHONES)",
                                            color = HybridCyan,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 10.sp
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = nowPlaying?.cleanTitle ?: if (isHindi) "कोई गाना चुनें..." else "Select a song to start party...",
                                            color = Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = nowPlaying?.artist?.ifBlank { "Hybrid Audio" }
                                                ?: if (isHindi) "नीचे 'गाना चुनें' दबाएँ" else "Tap 'Pick Song' below",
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
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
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
                                            .size(54.dp)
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
                            }
                        }
                    }

                    // 3. Connected Hybrid Player Devices (5 Slots Visual Bar + List)
                    item(key = "host_connected_guests_header") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = if (isHindi) "कनेक्टेड Hybrid Player फ़ोन (${connectedGuests.size}/${HybridSyncMusicEngine.MAX_GUEST_DEVICES})"
                                else "Connected Hybrid Player Devices (${connectedGuests.size}/${HybridSyncMusicEngine.MAX_GUEST_DEVICES})",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp
                            )
                            // 5-Slot Capacity Indicator Bar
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
                                    .background(Color.White.copy(alpha = 0.05f))
                                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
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
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF102030))
                                    .border(1.dp, HybridEmerald.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(HybridEmerald.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (guest.transport == "Bluetooth") Icons.Default.BluetoothConnected else Icons.Default.Smartphone,
                                        contentDescription = null,
                                        tint = HybridEmerald,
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
                                    Text(
                                        text = "${guest.transport} • ${guest.pingMs} ms sync",
                                        color = HybridCyan,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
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
                // ROLE 2: GUEST SYNCED LIVE VIEW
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
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 24.dp,
                            tintColor = HybridCyan,
                            glassAlpha = 0.25f
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(74.dp)
                                        .clip(CircleShape)
                                        .background(HybridCyan.copy(alpha = 0.18f))
                                        .border(2.5.dp, HybridEmerald.copy(alpha = pulseAlpha), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SpeakerGroup,
                                        contentDescription = null,
                                        tint = HybridEmerald,
                                        modifier = Modifier.size(38.dp)
                                    )
                                }
                                Text(
                                    text = if (isHindi) "लाइव सिंक चालू: $guestConnectedHost" else "LIVE SYNCED WITH $guestConnectedHost",
                                    color = HybridEmerald,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = nowPlaying?.cleanTitle ?: if (isHindi) "होस्ट के गाने का इंतज़ार..." else "Waiting for Host to play a song...",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 18.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    AssistChip(
                                        onClick = {},
                                        label = { Text("$guestTransport", fontSize = 11.sp, color = Color.White) }
                                    )
                                    AssistChip(
                                        onClick = {},
                                        label = { Text("Ping: ${guestRttMs}ms", fontSize = 11.sp, color = HybridCyan) }
                                    )
                                    AssistChip(
                                        onClick = {},
                                        label = {
                                            Text(
                                                if (isPlaying) "▶ PLAYING" else "⏸ PAUSED",
                                                fontSize = 11.sp,
                                                color = HybridEmerald
                                            )
                                        }
                                    )
                                }

                                // Fine Millisecond Beat Alignment Slider (-500ms to +500ms)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color.Black.copy(alpha = 0.28f))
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

    // Inline Song Picker Dialog for Host DJ
    if (showSongPickerSheet) {
        val filteredSongs = remember(musicList, songPickerQuery) {
            if (songPickerQuery.isBlank()) musicList.take(80)
            else musicList.filter {
                it.cleanTitle.contains(songPickerQuery, ignoreCase = true) ||
                    it.artist.contains(songPickerQuery, ignoreCase = true)
            }.take(80)
        }
        AlertDialog(
            onDismissRequest = { showSongPickerSheet = false },
            containerColor = Color(0xFF0E1826),
            title = {
                Text(
                    text = if (isHindi) "पार्टी के लिए गाना चुनें" else "Pick Party Track",
                    color = Color.White,
                    fontWeight = FontWeight.Black
                )
            },
            text = {
                Column(modifier = Modifier.heightIn(max = 380.dp)) {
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
                                        viewModel.playMusic(song)
                                        showSongPickerSheet = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.MusicNote, contentDescription = null, tint = HybridCyan, modifier = Modifier.size(18.dp))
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
                                        text = song.artist.ifBlank { "Hybrid Audio" },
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
