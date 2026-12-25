package com.example.ui.screens

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.MediaItem
import com.example.helpers.CompanionBreed
import com.example.helpers.FluffyMascot3DStudioPortrait
import com.example.helpers.MultiLanguageHelper
import com.example.helpers.Music3DThemeEngine
import com.example.helpers.PermanentDeleteHelper
import com.example.helpers.mascotActionDropTarget
import com.example.ui.components.LiquidGlassBox
import com.example.ui.components.LiquidGlassIconOrb
import com.example.ui.i18n.WorldLanguageEngine
import com.example.ui.theme.HybridCyan
import com.example.ui.theme.HybridEmerald
import com.example.ui.theme.HybridGold
import com.example.ui.theme.StudioThemes
import com.example.ui.theme.contrastContentColor
import com.example.viewmodel.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class MeSubScreen {
    MAIN_LIST,
    SIMPLE_MODE_FOLDER,
    THEMES_GALLERY,
    VISUALIZER_3D_SETTINGS,
    COMPANION_GALLERY,
    LANGUAGE_PICKER,
    RECYCLE_BIN,
    NETWORK_STREAM_STUDIO
}

private data class BuiltInNetworkStreamChannel(
    val title: String,
    val subtitle: String,
    val badge: String,
    val url: String,
    val accentColor: Color
)

private val VERIFIED_WORKING_HD_STREAMS = listOf(
    BuiltInNetworkStreamChannel(
        title = "Big Buck Bunny (Full HD Cinema)",
        subtitle = "1080p 60fps • Blender Open Movie • Direct HTTPS MP4",
        badge = "1080p HD",
        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
        accentColor = Color(0xFF00E676)
    ),
    BuiltInNetworkStreamChannel(
        title = "Blender Sintel (4K Fantasy Epic)",
        subtitle = "Ultra HD Cinema • Surround Audio • Direct HTTPS MP4",
        badge = "4K UHD",
        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4",
        accentColor = Color(0xFF00E5FF)
    ),
    BuiltInNetworkStreamChannel(
        title = "Tears of Steel (Sci-Fi VFX Action)",
        subtitle = "1080p High Bitrate • Live Action + CGI • Direct Stream",
        badge = "SCI-FI HD",
        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4",
        accentColor = Color(0xFFFFD54F)
    ),
    BuiltInNetworkStreamChannel(
        title = "For Bigger Blazes (HDR 60fps Demo)",
        subtitle = "Ultra-Fast Instant Start • High Contrast HDR Stream",
        badge = "HDR 60FPS",
        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
        accentColor = Color(0xFFFF5252)
    ),
    BuiltInNetworkStreamChannel(
        title = "For Bigger Escapes (4K Nature Scenic)",
        subtitle = "Mountain & Alpine Panorama • Crystal Clear Stream",
        badge = "4K NATURE",
        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4",
        accentColor = Color(0xFF69F0AE)
    ),
    BuiltInNetworkStreamChannel(
        title = "Elephants Dream (3D Studio Classic)",
        subtitle = "1080p Remastered • Stereo Soundstage • Direct Stream",
        badge = "3D FILM",
        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4",
        accentColor = Color(0xFFB388FF)
    ),
    BuiltInNetworkStreamChannel(
        title = "For Bigger Fun (Adventure HD)",
        subtitle = "High-Energy Outdoor Action • Instant Buffer Stream",
        badge = "FAST HD",
        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4",
        accentColor = Color(0xFFFF80AB)
    ),
    BuiltInNetworkStreamChannel(
        title = "We Are Going On Bullrun (Supercar Rally)",
        subtitle = "Live Motorsport Documentary • Direct HTTPS MP4",
        badge = "RALLY HD",
        url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/WeAreGoingOnBullrun.mp4",
        accentColor = Color(0xFF40C4FF)
    )
)

@Composable
fun MeToolkitScreen(
    viewModel: PlayerViewModel,
    onOpenPrivacyVault: () -> Unit = {},
    onOpenTurboShare: () -> Unit = {},
    onOpenSyncMusicParty: () -> Unit = {},
    onOpenNotificationStudio: () -> Unit = {},
    onOpenMp3Converter: () -> Unit = {},
    onOpenStatusSaver: () -> Unit = {},
    onOpenCleanerHub: () -> Unit = {},
    onOpenPdfReader: () -> Unit = {},
    onOpenPlaylists: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onPlayStreamVideo: (MediaItem) -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("HYBRID_PLAYER_PREFS", Context.MODE_PRIVATE) }
    val selectedLanguage by viewModel.selectedLanguage.collectAsState()
    val isHindi = remember(selectedLanguage) {
        WorldLanguageEngine.isHindiActive(selectedLanguage)
    }
    val accent = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    val currentThemeName by viewModel.activeTheme.collectAsState()
    val simpleModeEnabled by viewModel.simpleModeEnabled.collectAsState()
    val simpleModeStyle by viewModel.simpleModeStyle.collectAsState()
    val simpleHideMascot by viewModel.simpleHideMascot.collectAsState()
    val simpleHideHistory by viewModel.simpleHideHistory.collectAsState()
    val simpleCompactRows by viewModel.simpleCompactRows.collectAsState()
    val customWallpaperUri by viewModel.customWallpaperUri.collectAsState()
    val visualizer3DEnabled by viewModel.visualizer3DEnabled.collectAsState()
    val selected3DThemeName by viewModel.active3DMusicTheme.collectAsState()
    val shakeToSkipEnabled by viewModel.doubleShakeEnabled.collectAsState()
    val shakeSensitivity by viewModel.shakeSensitivity.collectAsState()
    val normalizedShakeLevel = com.example.helpers.ShakeDetectorEngine.normalizeSensitivity(shakeSensitivity)
    val shakeJoltLabel = if (normalizedShakeLevel == "Low") "3x" else "2x"
    val shakeActionMode by viewModel.shakeActionMode.collectAsState()
    val activeShakeAction = com.example.helpers.ShakeSkipAction.fromId(shakeActionMode)
    var showMeShakeConfigDialog by remember { mutableStateOf(false) }
    val companionEnabled by viewModel.companionEnabled.collectAsState()
    val selectedCompanionName by viewModel.companionBreed.collectAsState()
    val companionSizeDp by viewModel.companionSizeDp.collectAsState()
    val companionDanceMode by viewModel.companionDanceMode.collectAsState()
    val companionAuraEffect by viewModel.companionAuraEffect.collectAsState()
    val companionAutoWalk by viewModel.companionAutoWalk.collectAsState()
    val companionAnimSpeed by viewModel.companionAnimSpeed.collectAsState()
    val isMusicPlaying by viewModel.isPlaying.collectAsState()
    val activeNotifStyleId by viewModel.notificationStyleId.collectAsState()
    val activeNotifStyle = remember(activeNotifStyleId) {
        com.example.helpers.HybridNotificationStyle.fromId(activeNotifStyleId)
    }
    val syncPartyRole by com.example.helpers.HybridSyncMusicEngine.role.collectAsState()
    val syncPartyGuests by com.example.helpers.HybridSyncMusicEngine.connectedGuests.collectAsState()

    val meGalleryWallpaperLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.saveCustomGalleryWallpaperFromUri(uri)
            Toast.makeText(
                context,
                if (isHindi) "✨ आपकी फोटो हर स्क्रीन पर स्थायी रूप से सेट हो गई!" else "✨ Your Gallery Photo is set permanently across all screens!",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    var subScreen by remember { mutableStateOf(MeSubScreen.MAIN_LIST) }
    var activeBottomModal by remember { mutableStateOf<String?>(null) }

    // Network Stream Studio State
    var streamUrlInput by remember { mutableStateOf("") }
    var streamTitleInput by remember { mutableStateOf("") }
    var streamBufferProfile by remember { mutableStateOf("Smooth 4K Buffer") }
    var streamPlayAsAudioOnly by remember { mutableStateOf(false) }
    val savedStreamHistory = remember {
        val raw = prefs.getString("saved_network_stream_history_v2", "") ?: ""
        mutableStateListOf<String>().apply {
            raw.split("\n").map { it.trim() }.filter { it.startsWith("http") }.forEach { add(it) }
        }
    }

    fun launchNetworkStreamUrl(rawUrl: String, customTitle: String = "") {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            Toast.makeText(
                context,
                if (isHindi) "कृपया स्ट्रीम URL दर्ज करें या नीचे से चैनल चुनें" else "Please enter a stream URL or tap a channel below",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val normalizedUrl = if (!trimmed.startsWith("http://", true) &&
            !trimmed.startsWith("https://", true) &&
            !trimmed.startsWith("rtsp://", true) &&
            !trimmed.startsWith("rtmp://", true)
        ) {
            "https://$trimmed"
        } else {
            trimmed
        }

        // Save to recent stream history
        savedStreamHistory.remove(normalizedUrl)
        savedStreamHistory.add(0, normalizedUrl)
        while (savedStreamHistory.size > 15) {
            savedStreamHistory.removeAt(savedStreamHistory.lastIndex)
        }
        prefs.edit().putString("saved_network_stream_history_v2", savedStreamHistory.joinToString("\n")).apply()

        val resolvedTitle = customTitle.ifBlank {
            normalizedUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Live Network Stream" }
        }
        val item = MediaItem(
            id = "stream_${normalizedUrl.hashCode()}",
            title = resolvedTitle,
            artist = "Network Stream ($streamBufferProfile)",
            duration = 0L,
            size = 0L,
            path = normalizedUrl,
            isVideo = !streamPlayAsAudioOnly,
            folderName = "Network Streams",
            resolution = "4K/HD",
            format = if (normalizedUrl.contains(".m3u8", true)) "HLS LIVE" else "STREAM"
        )
        if (streamPlayAsAudioOnly) {
            viewModel.playMusic(item)
            Toast.makeText(
                context,
                if (isHindi) "🎵 बैकग्राउंड ऑडियो स्ट्रीम शुरू: $resolvedTitle" else "🎵 Playing Audio Stream: $resolvedTitle",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            onPlayStreamVideo(item)
        }
    }

    BackHandler(enabled = subScreen != MeSubScreen.MAIN_LIST) {
        subScreen = MeSubScreen.MAIN_LIST
    }

    if (showMeShakeConfigDialog) {
        val isSimpleShakeDlg = com.example.ui.components.SimpleModeUiState.isEnabled
        val accentColor = if (isSimpleShakeDlg) com.example.ui.components.SimpleModeUiState.accentColor() else Color(0xFF00E676)
        val shakeDlgBg = if (isSimpleShakeDlg) com.example.ui.components.SimpleModeUiState.surfaceColor() else Color(0xF50B101B)
        val shakeDlgDivider = if (isSimpleShakeDlg) com.example.ui.components.SimpleModeUiState.dividerColor() else Color.White.copy(alpha = 0.16f)
        val shakeDlgMuted = if (isSimpleShakeDlg) com.example.ui.components.SimpleModeUiState.secondaryTextColor() else Color.White.copy(alpha = 0.72f)
        AlertDialog(
            onDismissRequest = { showMeShakeConfigDialog = false },
            containerColor = shakeDlgBg,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Vibration,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (isHindi) "$shakeJoltLabel शेक कंट्रोल (Low • Normal • High)" else "$shakeJoltLabel Shake Track Control",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isHindi) "2x/3x फ़ोन झटकने पर गाना बदलें" else "Enable 2x/3x Shake Skip",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = if (isHindi) {
                                    "वॉकिंग, जॉगिंग, रेसिंग, बाइक और पॉकेट-मिसमैच सेफ़"
                                } else {
                                    "Anti-Pocket, Walking, Jogging, Racing & Bike Safe"
                                },
                                color = accentColor.copy(alpha = 0.85f),
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = shakeToSkipEnabled,
                            onCheckedChange = { viewModel.setDoubleShakeEnabled(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = contrastContentColor(accentColor),
                                checkedTrackColor = accentColor
                            )
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (isHindi) "शेक एक्शन (आगे / पीछे / शफ़ल)" else "Shake Action",
                            color = shakeDlgMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            com.example.helpers.ShakeSkipAction.entries.forEach { action ->
                                val selected = shakeActionMode.equals(action.id, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (selected) accentColor.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f))
                                        .border(
                                            1.dp,
                                            if (selected) accentColor else shakeDlgDivider,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .clickable { viewModel.setShakeActionMode(action.id) }
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (isHindi) action.labelHi else action.labelEn,
                                        color = if (selected) accentColor else Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (isHindi) "शेक सेंसिटिविटी" else "Shake Sensitivity",
                            color = shakeDlgMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple("Low", "Low", if (isHindi) "3x कड़क" else "3x Firm"),
                                Triple("Normal", "Normal", if (isHindi) "2x मीडियम" else "2x Balanced"),
                                Triple("High", "High", if (isHindi) "2x हल्का" else "2x Light")
                            ).forEach { (level, titleText, subText) ->
                                val selected = normalizedShakeLevel.equals(level, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (selected) accentColor.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f))
                                        .border(1.dp, if (selected) accentColor else shakeDlgDivider, RoundedCornerShape(12.dp))
                                        .clickable { viewModel.setShakeSensitivity(level) }
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = titleText,
                                            color = if (selected) accentColor else Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = subText,
                                            color = if (selected) Color.White else shakeDlgMuted,
                                            fontSize = 10.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!shakeToSkipEnabled) {
                            viewModel.setDoubleShakeEnabled(true)
                        }
                        viewModel.executeDoubleShakeNextSong()
                    }
                ) {
                    Text(
                        if (isHindi) "टेस्ट शेक" else "Test Shake",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showMeShakeConfigDialog = false }) {
                    Text(if (isHindi) "ठीक है" else "Done", color = accentColor, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        // Sub-Screen Back Header when inside a sub-page
        if (subScreen != MeSubScreen.MAIN_LIST) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassIconOrb(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    size = 40.dp,
                    iconSize = 20.dp,
                    tintColor = accent,
                    glowColor = accent,
                    onClick = { subScreen = MeSubScreen.MAIN_LIST }
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = when (subScreen) {
                        MeSubScreen.MAIN_LIST -> if (isHindi) "हाइब्रिड प्लेयर" else "Hybrid Player"
                        MeSubScreen.SIMPLE_MODE_FOLDER -> if (isHindi) "📁 सरल मोड फ़ोल्डर" else "📁 Simple Mode Folder"
                        MeSubScreen.THEMES_GALLERY -> "${if (isHindi) "थीम्स" else "Themes"} (${StudioThemes.size})"
                        MeSubScreen.VISUALIZER_3D_SETTINGS -> if (isHindi) "3D विज़ुअलाइज़र (15 थीम्स)" else "3D Visualizer & 15 Themes"
                        MeSubScreen.COMPANION_GALLERY -> if (isHindi) "रियल 3D टेडी और मैस्कॉट (${CompanionBreed.entries.size})" else "Real 3D Teddy & Mascots (${CompanionBreed.entries.size})"
                        MeSubScreen.LANGUAGE_PICKER -> if (isHindi) "ऐप की भाषा (25 भाषाएं)" else "App Language (25 Languages)"
                        MeSubScreen.RECYCLE_BIN -> if (isHindi) "रीसायकल बिन (30 दिन)" else "Recycle Bin (30 Days)"
                        MeSubScreen.NETWORK_STREAM_STUDIO -> if (isHindi) "नेटवर्क स्ट्रीम प्रो स्टूडियो" else "Network Stream Pro Studio"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        when (subScreen) {
            // =========================================================================
            // MAIN ME SECTION
            // =========================================================================
            MeSubScreen.MAIN_LIST -> {
                var recycledCount by remember { mutableIntStateOf(0) }
                LaunchedEffect(subScreen) {
                    recycledCount = withContext(Dispatchers.IO) {
                        PermanentDeleteHelper.getRecycledItems(context).size
                    }
                }

                if (simpleModeEnabled) {
                    val simpleAccent = com.example.ui.components.SimpleModeUiState.accentColor()
                    val simpleMuted = com.example.ui.components.SimpleModeUiState.secondaryTextColor()
                    val simpleDivider = com.example.ui.components.SimpleModeUiState.dividerColor()
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
                    ) {
                        // Clean Compact Top Title
                        item(key = "simple_me_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (isHindi) "मी (सेटिंग्स व टूल्स)" else "Me",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 21.sp
                                )
                                Text(
                                    text = simpleModeStyle,
                                    color = simpleAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { subScreen = MeSubScreen.SIMPLE_MODE_FOLDER }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            HorizontalDivider(thickness = 0.7.dp, color = simpleDivider)
                        }

                        // Simple Mode Quick Toggle Row
                        item(key = "me_top_simple_mode_card") {
                            SimpleMeListRow(
                                icon = Icons.Default.Tune,
                                title = if (isHindi) "सरल मोड (Simple Mode)" else "Simple Mode",
                                subtitle = if (isHindi) "बंद करने पर फुल हाइब्रिड मोड वापस आएगा" else "Turn off to restore Full Hybrid Pro UI",
                                iconTint = simpleAccent,
                                testTag = "me_top_simple_mode_card",
                                onClick = { subScreen = MeSubScreen.SIMPLE_MODE_FOLDER },
                                trailing = {
                                    Switch(
                                        checked = simpleModeEnabled,
                                        onCheckedChange = { enabled ->
                                            viewModel.setSimpleModeEnabled(enabled)
                                            Toast.makeText(
                                                context,
                                                if (enabled) {
                                                    if (isHindi) "✅ सरल मोड चालू हो गया" else "✅ Simple Mode Enabled"
                                                } else {
                                                    if (isHindi) "✨ फुल हाइब्रिड मोड वापस चालू" else "✨ Full Hybrid Mode Restored"
                                                },
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = contrastContentColor(simpleAccent),
                                            checkedTrackColor = simpleAccent
                                        ),
                                        modifier = Modifier.testTag("me_top_simple_mode_switch")
                                    )
                                }
                            )
                        }

                        // SECTION 1: MEDIA TOOLS (Core Hybrid Player Tools)
                        item(key = "simple_sec_tools") {
                            SimpleMeSectionHeader(if (isHindi) "मीडिया टूल्स" else "Media Tools")
                        }
                        item(key = "simple_vault") {
                            SimpleMeListRow(
                                icon = Icons.Default.Lock,
                                title = if (isHindi) "प्राइवेट वॉल्ट" else "Private Vault",
                                subtitle = if (isHindi) "PIN • पैटर्न • फ़ोटो • PDF वॉल्ट" else "PIN, Pattern, Photos & PDF Vault",
                                iconTint = simpleAccent,
                                testTag = "me_box_private_vault",
                                onClick = onOpenPrivacyVault
                            )
                        }
                        item(key = "simple_share") {
                            SimpleMeListRow(
                                icon = Icons.Default.Share,
                                title = if (isHindi) "हाइब्रिड शेयर" else "Hybrid Share",
                                subtitle = if (isHindi) "ऑफ़लाइन तेज़ फ़ाइल शेयर" else "Fast offline file transfer",
                                iconTint = simpleAccent,
                                testTag = "me_box_hybrid_share",
                                onClick = onOpenTurboShare
                            )
                        }
                        item(key = "simple_mp3") {
                            SimpleMeListRow(
                                icon = Icons.Default.GraphicEq,
                                title = if (isHindi) "वीडियो से ऑडियो (MP3)" else "Video to Audio (MP3)",
                                subtitle = if (isHindi) "वीडियो से MP3/M4A निकालें" else "Extract MP3/M4A from videos",
                                iconTint = simpleAccent,
                                testTag = "me_box_mp3_converter",
                                onClick = onOpenMp3Converter
                            )
                        }
                        item(key = "simple_stream") {
                            SimpleMeListRow(
                                icon = Icons.Default.Link,
                                title = if (isHindi) "नेटवर्क स्ट्रीम" else "Network Stream",
                                subtitle = if (isHindi) "4K/HD URL चलाएं" else "Play 4K/HD stream URLs",
                                iconTint = simpleAccent,
                                testTag = "me_box_stream_url",
                                onClick = { subScreen = MeSubScreen.NETWORK_STREAM_STUDIO }
                            )
                        }
                        item(key = "simple_status_saver") {
                            SimpleMeListRow(
                                icon = Icons.Default.DownloadForOffline,
                                title = if (isHindi) "स्टेटस सेवर" else "Status Saver",
                                subtitle = if (isHindi) "रील्स और स्टेटस सेव करें" else "Save WhatsApp status & reels",
                                iconTint = simpleAccent,
                                testTag = "me_box_status_saver",
                                onClick = onOpenStatusSaver
                            )
                        }
                        item(key = "simple_cleaner") {
                            SimpleMeListRow(
                                icon = Icons.Default.CleaningServices,
                                title = if (isHindi) "स्टोरेज क्लीनर" else "Storage Cleaner",
                                subtitle = if (isHindi) "बड़ी और डुप्लीकेट फ़ाइलें साफ़ करें" else "Clean large & duplicate files",
                                iconTint = simpleAccent,
                                testTag = "me_box_cleaner",
                                onClick = onOpenCleanerHub
                            )
                        }
                        item(key = "simple_pdf") {
                            SimpleMeListRow(
                                icon = Icons.Default.PictureAsPdf,
                                title = if (isHindi) "पीडीएफ रीडर" else "PDF Reader",
                                subtitle = if (isHindi) "फ़ोन की PDF फ़ाइलें पढ़ें" else "Read device PDF documents",
                                iconTint = simpleAccent,
                                testTag = "me_box_pdf_reader",
                                onClick = onOpenPdfReader
                            )
                        }
                        item(key = "simple_recycle") {
                            SimpleMeListRow(
                                icon = Icons.Default.DeleteSweep,
                                title = if (isHindi) "रीसायकल बिन" else "Recycle Bin",
                                subtitle = if (isHindi) "$recycledCount आइटम • 30 दिन" else "$recycledCount items • 30 days",
                                iconTint = simpleAccent,
                                testTag = "me_box_recycle_bin",
                                onClick = { subScreen = MeSubScreen.RECYCLE_BIN }
                            )
                        }
                        item(key = "simple_playlists") {
                            SimpleMeListRow(
                                icon = Icons.AutoMirrored.Filled.QueueMusic,
                                title = if (isHindi) "प्लेलिस्ट" else "Playlists",
                                subtitle = if (isHindi) "पसंदीदा और कस्टम प्लेलिस्ट" else "Manage music playlists",
                                iconTint = simpleAccent,
                                testTag = "me_box_playlists",
                                onClick = onOpenPlaylists
                            )
                        }
                        item(key = "simple_history") {
                            SimpleMeListRow(
                                icon = Icons.Default.History,
                                title = if (isHindi) "चलाने का इतिहास" else "Playback History",
                                subtitle = if (isHindi) "हाल ही में देखे और सुने गए" else "Recently played media",
                                iconTint = simpleAccent,
                                testTag = "me_box_history",
                                onClick = onOpenHistory
                            )
                        }

                        // SECTION 2: PLAYBACK & EXTRA FEATURES
                        item(key = "simple_sec_playback") {
                            SimpleMeSectionHeader(if (isHindi) "प्लेबैक और फीचर्स" else "Playback & Features")
                        }
                        item(key = "simple_sync_party") {
                            SimpleMeListRow(
                                icon = Icons.Default.SpeakerGroup,
                                title = if (isHindi) "सिंक म्यूज़िक पार्टी" else "Sync Music Party",
                                subtitle = when (syncPartyRole) {
                                    com.example.helpers.SyncPartyRole.HOST -> "LIVE HOST • ${syncPartyGuests.size}/5 Phones"
                                    com.example.helpers.SyncPartyRole.GUEST -> "LIVE SYNCED"
                                    else -> if (isHindi) "5 फ़ोन तक एक साथ म्यूज़िक" else "Sync music across up to 5 phones"
                                },
                                iconTint = simpleMuted,
                                testTag = "me_box_sync_music_party",
                                onClick = onOpenSyncMusicParty
                            )
                        }
                        item(key = "simple_notif_styles") {
                            SimpleMeListRow(
                                icon = Icons.Default.NotificationsActive,
                                title = if (isHindi) "नोटिफिकेशन स्टाइल" else "Notification Style",
                                subtitle = if (isHindi) activeNotifStyle.titleHi else activeNotifStyle.titleEn,
                                iconTint = simpleMuted,
                                testTag = "me_box_notification_styles",
                                onClick = onOpenNotificationStudio
                            )
                        }
                        item(key = "simple_shake") {
                            SimpleMeListRow(
                                icon = Icons.Default.Vibration,
                                title = if (isHindi) "$shakeJoltLabel शेक स्किप ($normalizedShakeLevel)" else "$shakeJoltLabel Shake to Skip ($normalizedShakeLevel)",
                                subtitle = if (shakeToSkipEnabled) {
                                    if (isHindi) "चालू • $normalizedShakeLevel ($shakeJoltLabel) • ${activeShakeAction.labelHi}" else "ON • $normalizedShakeLevel ($shakeJoltLabel) • ${activeShakeAction.labelEn}"
                                } else {
                                    if (isHindi) "बंद • सेटिंग्स के लिए टैप करें" else "Off • Tap for Low/Normal/High"
                                },
                                iconTint = simpleMuted,
                                onClick = { showMeShakeConfigDialog = true },
                                trailing = {
                                    Switch(
                                        checked = shakeToSkipEnabled,
                                        onCheckedChange = { viewModel.setDoubleShakeEnabled(it) },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = contrastContentColor(simpleAccent),
                                            checkedTrackColor = simpleAccent
                                        )
                                    )
                                }
                            )
                        }

                        // SECTION 3: APPEARANCE & SETTINGS
                        item(key = "simple_sec_settings") {
                            SimpleMeSectionHeader(if (isHindi) "सेटिंग्स" else "Settings")
                        }
                        item(key = "simple_folder_settings") {
                            SimpleMeListRow(
                                icon = Icons.Default.FolderSpecial,
                                title = if (isHindi) "सरल मोड दिखावट" else "Simple Mode Appearance",
                                subtitle = simpleModeStyle,
                                iconTint = simpleMuted,
                                testTag = "me_simple_mode_folder_card",
                                onClick = { subScreen = MeSubScreen.SIMPLE_MODE_FOLDER }
                            )
                        }
                        item(key = "simple_language") {
                            SimpleMeListRow(
                                icon = Icons.Default.Language,
                                title = if (isHindi) "भाषा (Language)" else "Language",
                                subtitle = selectedLanguage,
                                iconTint = simpleMuted,
                                testTag = "me_box_language",
                                onClick = { subScreen = MeSubScreen.LANGUAGE_PICKER }
                            )
                        }
                        item(key = "simple_themes") {
                            SimpleMeListRow(
                                icon = Icons.Default.ColorLens,
                                title = if (isHindi) "थीम्स (${StudioThemes.size})" else "Themes (${StudioThemes.size})",
                                subtitle = currentThemeName,
                                iconTint = simpleMuted,
                                testTag = "me_box_themes",
                                onClick = { subScreen = MeSubScreen.THEMES_GALLERY }
                            )
                        }
                        item(key = "simple_rate") {
                            SimpleMeListRow(
                                icon = Icons.Default.StarRate,
                                title = if (isHindi) "रेट करें" else "Rate Us",
                                subtitle = null,
                                iconTint = simpleMuted,
                                onClick = { activeBottomModal = "rate_us" }
                            )
                        }
                        item(key = "simple_report") {
                            SimpleMeListRow(
                                icon = Icons.Default.BugReport,
                                title = if (isHindi) "रिपोर्ट" else "Report Issue",
                                subtitle = null,
                                iconTint = simpleMuted,
                                onClick = { activeBottomModal = "report" }
                            )
                        }
                        item(key = "simple_latest") {
                            SimpleMeListRow(
                                icon = Icons.Default.NewReleases,
                                title = if (isHindi) "नवीनतम वर्शन" else "What's New",
                                subtitle = null,
                                iconTint = simpleMuted,
                                onClick = { activeBottomModal = "latest" }
                            )
                        }
                        item(key = "simple_privacy") {
                            SimpleMeListRow(
                                icon = Icons.Default.Policy,
                                title = if (isHindi) "गोपनीयता नीति" else "Privacy Policy",
                                subtitle = null,
                                iconTint = simpleMuted,
                                showDivider = false,
                                onClick = { activeBottomModal = "privacy_policy" }
                            )
                        }
                    }
                } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("me_toolkit_lazy_list"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 160.dp)
                ) {
                    // 1. GRAND HYBRID PLAYER ALL-FEATURES SHOWCASE BANNER (Smooth Bit-by-Bit Auto Carousel + Expand All 12)
                    item(key = "me_top_hybrid_showcase") {
                        HybridPlayerFeatureShowcaseCard(
                            isHindi = isHindi,
                            simpleModeEnabled = simpleModeEnabled,
                            themesCount = StudioThemes.size,
                            mascotsCount = CompanionBreed.entries.size,
                            onOpenEngineInfo = { activeBottomModal = "engine_info" },
                            onOpenMp3Converter = onOpenMp3Converter,
                            onOpenVisualizer = { subScreen = MeSubScreen.VISUALIZER_3D_SETTINGS },
                            onOpenMascots = { subScreen = MeSubScreen.COMPANION_GALLERY },
                            onOpenTurboShare = onOpenTurboShare,
                            onOpenSyncParty = onOpenSyncMusicParty,
                            onOpenStatusSaver = onOpenStatusSaver,
                            onOpenNetworkStream = { subScreen = MeSubScreen.NETWORK_STREAM_STUDIO },
                            onOpenPrivacyVault = onOpenPrivacyVault,
                            onOpenCleanerHub = onOpenCleanerHub,
                            onOpenThemes = { subScreen = MeSubScreen.THEMES_GALLERY },
                            onOpenPdfReader = onOpenPdfReader
                        )
                    }

                    // 1A. PROMINENT 1-TAP SIMPLE MODE CARD (RIGHT UNDER HYBRID PLAYER BANNER)
                    item(key = "me_top_simple_mode_card") {
                        LiquidGlassBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("me_top_simple_mode_card"),
                            cornerRadius = 20.dp,
                            tintColor = if (simpleModeEnabled) Color(0xFF38BDF8) else Color(0xFF64748B),
                            glassAlpha = if (simpleModeEnabled) 0.24f else 0.16f,
                            isActive = simpleModeEnabled,
                            onClick = { subScreen = MeSubScreen.SIMPLE_MODE_FOLDER }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (simpleModeEnabled) Color(0xFF38BDF8).copy(alpha = 0.22f)
                                                else Color.White.copy(alpha = 0.08f)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Tune,
                                            contentDescription = "Simple Mode",
                                            tint = if (simpleModeEnabled) Color(0xFF38BDF8) else Color.White,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = if (isHindi) "सरल मोड (Simple Mode)" else "Simple Mode (1-Tap Clean UI)",
                                            color = Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (simpleModeEnabled) {
                                                if (isHindi) "चालू • सादा डार्क-स्लेट लुक ($simpleModeStyle)" else "ON • Clean dark-slate mode ($simpleModeStyle)"
                                            } else {
                                                if (isHindi) "नियॉन और मैस्कॉट हटाकर सुपर-फास्ट सादा लुक पाएं" else "Remove neon glow & mascots for an ultra-clean fast look"
                                            },
                                            color = if (simpleModeEnabled) Color(0xFF7DD3FC) else Color.White.copy(alpha = 0.72f),
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = simpleModeEnabled,
                                    onCheckedChange = { enabled ->
                                        viewModel.setSimpleModeEnabled(enabled)
                                        Toast.makeText(
                                            context,
                                            if (enabled) {
                                                if (isHindi) "✅ सरल मोड चालू हो गया" else "✅ Simple Mode Enabled"
                                            } else {
                                                if (isHindi) "✨ फुल हाइब्रिड मोड वापस चालू" else "✨ Full Hybrid Mode Restored"
                                            },
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = contrastContentColor(Color(0xFF38BDF8)),
                                        checkedTrackColor = Color(0xFF38BDF8)
                                    ),
                                    modifier = Modifier.testTag("me_top_simple_mode_switch")
                                )
                            }
                        }
                    }

                    // =====================================================================
                    // 100% REAL 3D PLUSH MASCOTS SHOWCASE (Hidden automatically in Simple Mode!)
                    // =====================================================================
                    if (!simpleModeEnabled) {
                    item(key = "me_saved_mascots_section") {
                        val studioMascots = remember { CompanionBreed.entries }
                        LiquidGlassBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("me_saved_mascots_section"),
                            cornerRadius = 24.dp,
                            tintColor = Color(0xFFFF80AB),
                            glassAlpha = 0.22f
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(Color(0xFF0E1628))
                                                .border(1.5.dp, Color(0xFFFF80AB), RoundedCornerShape(12.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            val activeBreed = CompanionBreed.entries.find {
                                                it.displayName == selectedCompanionName || it.name == selectedCompanionName
                                            } ?: CompanionBreed.GOLDEN_LION_DJ
                                            FluffyMascot3DStudioPortrait(
                                                breed = activeBreed,
                                                showStudioBackdrop = true,
                                                animateReels = isMusicPlaying,
                                                isMusicPlaying = isMusicPlaying,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (isHindi) "रियल 3D शेर, टेडी और पपी मैस्कॉट" else "Real 3D Lion, Teddy & Pets Mascots",
                                                color = Color.White,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 13.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (isHindi) "3D डांसिंग मैस्कॉट • उल्टा फोन करने पर ऊपर जाता है" else "3D Dancing Mascot • Upside-Down Gravity Ready",
                                                color = Color(0xFF00E676),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0xFF00E676).copy(alpha = 0.16f))
                                            .border(1.dp, Color(0xFF00E676), RoundedCornerShape(10.dp))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = "3D LIVE",
                                            color = Color(0xFF00E676),
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 10.sp
                                        )
                                    }
                                }

                                // Mascot Resizable Control + Auto-Walk + Speed
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Text(
                                        text = if (isHindi) "आकार:" else "Size:",
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    )
                                    listOf(
                                        124 to (if (isHindi) "छोटा (S)" else "S (124dp)"),
                                        152 to (if (isHindi) "मध्यम (M)" else "M (152dp)"),
                                        176 to (if (isHindi) "बड़ा (L)" else "L (176dp)"),
                                        196 to (if (isHindi) "विशाल (XL)" else "XL (196dp)"),
                                        210 to "XXL"
                                    ).forEach { (size, label) ->
                                        val isSelectedSize = companionSizeDp == size
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (isSelectedSize) Color(0xFFFF80AB) else Color.White.copy(alpha = 0.12f))
                                                .clickable { viewModel.setCompanionSize(size) }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = label,
                                                color = if (isSelectedSize) Color.Black else Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                    }

                                    // Auto-Walk Toggle Chip
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (companionAutoWalk) Color(0xFF69F0AE) else Color.White.copy(alpha = 0.12f))
                                            .clickable { viewModel.setCompanionAutoWalk(!companionAutoWalk) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = if (companionAutoWalk) "🚶 Walk: ON" else "🚶 Walk: OFF",
                                            color = if (companionAutoWalk) Color.Black else Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.5.sp
                                        )
                                    }

                                    // Speed Multiplier Chip
                                    val speedLabel = when {
                                        companionAnimSpeed >= 1.75f -> "⚡ 2x Speed"
                                        companionAnimSpeed >= 1.35f -> "⚡ 1.5x Speed"
                                        else -> "⚡ 1x Speed"
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color(0xFFE040FB).copy(alpha = 0.25f))
                                            .border(1.dp, Color(0xFFE040FB), RoundedCornerShape(12.dp))
                                            .clickable {
                                                val nextSpeed = when {
                                                    companionAnimSpeed < 1.3f -> 1.5f
                                                    companionAnimSpeed < 1.75f -> 2.0f
                                                    else -> 1.0f
                                                }
                                                viewModel.setCompanionAnimSpeed(nextSpeed)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = speedLabel,
                                            color = Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 10.5.sp
                                        )
                                    }
                                }

                                // 8 Live Mascot Gudda Dance Animations Row
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    com.example.helpers.MascotDanceMode.entries.forEach { mode ->
                                        val isSelectedMode = companionDanceMode.equals(mode.id, ignoreCase = true)
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (isSelectedMode) mode.accentColor else mode.accentColor.copy(alpha = 0.14f))
                                                .border(
                                                    width = 1.dp,
                                                    color = if (isSelectedMode) Color.White else mode.accentColor.copy(alpha = 0.55f),
                                                    shape = RoundedCornerShape(12.dp)
                                                )
                                                .clickable { viewModel.selectCompanionDanceMode(mode.id) }
                                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = if (isHindi) mode.labelHi else mode.labelEn,
                                                color = if (isSelectedMode) contrastContentColor(mode.accentColor) else Color.White,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                }

                                // 6 Glowing Aura & Particle Effects Row
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    com.example.helpers.MascotAuraEffect.entries.forEach { effect ->
                                        val isSelectedAura = companionAuraEffect.equals(effect.id, ignoreCase = true)
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (isSelectedAura) effect.primaryColor else effect.primaryColor.copy(alpha = 0.14f))
                                                .border(
                                                    width = 1.dp,
                                                    color = if (isSelectedAura) Color.White else effect.primaryColor.copy(alpha = 0.55f),
                                                    shape = RoundedCornerShape(12.dp)
                                                )
                                                .clickable { viewModel.selectCompanionAuraEffect(effect.id) }
                                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = if (isHindi) effect.labelHi else effect.labelEn,
                                                color = if (isSelectedAura) contrastContentColor(effect.primaryColor) else Color.White,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }

                    // ROW 0 (NEW): Sync Music Party (Up to 5 Phones) | Notification Widgets (11 Live Styles)
                    item(key = "me_row_sync_party_and_notif_widgets") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.SpeakerGroup,
                                title = if (isHindi) "सिंक म्यूज़िक पार्टी" else "Sync Music Party",
                                subtitle = when (syncPartyRole) {
                                    com.example.helpers.SyncPartyRole.HOST -> "LIVE HOST • ${syncPartyGuests.size}/5 Phones"
                                    com.example.helpers.SyncPartyRole.GUEST -> "LIVE SYNCED ✓"
                                    else -> if (isHindi) "5 फ़ोन तक • QR/BT/Hotspot" else "Up to 5 Phones • QR/BT"
                                },
                                accentColor = HybridCyan,
                                testTag = "me_box_sync_music_party",
                                onClick = onOpenSyncMusicParty
                            )
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.NotificationsActive,
                                title = if (isHindi) "नोटिफिकेशन विजेट (11)" else "Notification Styles (11)",
                                subtitle = if (isHindi) activeNotifStyle.titleHi else activeNotifStyle.titleEn,
                                accentColor = Color(0xFFFF4081),
                                testTag = "me_box_notification_styles",
                                onClick = onOpenNotificationStudio
                            )
                        }
                    }

                    // ROW 1: Hybrid Share | Private Vault
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Share,
                                title = if (isHindi) "हाइब्रिड शेयर" else "Hybrid Share",
                                subtitle = if (isHindi) "लाइव स्कैनर • रडार" else "Live Scanner • Radar",
                                accentColor = accent,
                                testTag = "me_box_hybrid_share",
                                onClick = onOpenTurboShare
                            )
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Lock,
                                title = if (isHindi) "प्राइवेट वॉल्ट" else "Private Vault",
                                subtitle = if (isHindi) "PIN • पैटर्न • फ़ोटो • PDF" else "AES-256 • Photos • PDF",
                                accentColor = Color(0xFFFFB300),
                                testTag = "me_box_private_vault",
                                onClick = onOpenPrivacyVault
                            )
                        }
                    }

                    // ROW 2: Themes (60) | 3D Visualizer
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.ColorLens,
                                title = if (isHindi) "थीम्स (${StudioThemes.size})" else "Themes (${StudioThemes.size})",
                                subtitle = currentThemeName,
                                accentColor = secondary,
                                testTag = "me_box_themes",
                                onClick = { subScreen = MeSubScreen.THEMES_GALLERY }
                            )
                            CompactGridBoxWithToggle(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.AutoAwesome,
                                title = if (isHindi) "3D विज़ुअलाइज़र" else "3D Visualizer",
                                subtitle = if (visualizer3DEnabled) selected3DThemeName else "OFF • 15 Themes",
                                accentColor = Color(0xFF00E5FF),
                                checked = visualizer3DEnabled,
                                onCheckedChange = { viewModel.setVisualizer3DEnabled(it) },
                                onClick = { subScreen = MeSubScreen.VISUALIZER_3D_SETTINGS }
                            )
                        }
                    }

                    // ROW 3: 2x Shake | Real 3D Mascots (12)
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompactGridBoxWithToggle(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Vibration,
                                title = if (isHindi) "$shakeJoltLabel शेक स्किप ($normalizedShakeLevel)" else "$shakeJoltLabel Shake Skip ($normalizedShakeLevel)",
                                subtitle = if (shakeToSkipEnabled) {
                                    if (isHindi) "$normalizedShakeLevel ($shakeJoltLabel) • ${activeShakeAction.labelHi}" else "$normalizedShakeLevel ($shakeJoltLabel) • ${activeShakeAction.labelEn}"
                                } else {
                                    if (isHindi) "बंद (टैप: Low/Normal/High)" else "OFF (Tap: Low/Normal/High)"
                                },
                                accentColor = Color(0xFF00E676),
                                checked = shakeToSkipEnabled,
                                onCheckedChange = { viewModel.setDoubleShakeEnabled(it) },
                                onClick = { showMeShakeConfigDialog = true }
                            )
                            CompactGridBoxWithToggle(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Pets,
                                title = if (isHindi) "3D टेडी (${CompanionBreed.entries.size})" else "3D Mascots (${CompanionBreed.entries.size})",
                                subtitle = selectedCompanionName,
                                accentColor = Color(0xFFFF80AB),
                                checked = companionEnabled,
                                onCheckedChange = { viewModel.setCompanionEnabled(it) },
                                onClick = { subScreen = MeSubScreen.COMPANION_GALLERY }
                            )
                        }
                    }

                    // ROW 4: Language (Hindi / English) | PDF Reader
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Language,
                                title = if (isHindi) "भाषा (25)" else "Language (25)",
                                subtitle = selectedLanguage,
                                accentColor = Color(0xFF7C4DFF),
                                testTag = "me_box_language",
                                onClick = { subScreen = MeSubScreen.LANGUAGE_PICKER }
                            )
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.PictureAsPdf,
                                title = if (isHindi) "पीडीएफ रीडर" else "PDF Reader",
                                subtitle = if (isHindi) "फुल-स्क्रीन ज़ूम" else "Full-Screen Zoom",
                                accentColor = Color(0xFFFF5252),
                                testTag = "me_box_pdf_reader",
                                onClick = onOpenPdfReader
                            )
                        }
                    }

                    // ROW 5: Video to Audio | Storage Cleaner
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.GraphicEq,
                                title = if (isHindi) "वीडियो से ऑडियो" else "Video to Audio",
                                subtitle = if (isHindi) "MP3/M4A निकालें" else "Extract MP3/M4A",
                                accentColor = Color(0xFF18FFFF),
                                testTag = "me_box_mp3_converter",
                                onClick = onOpenMp3Converter
                            )
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.CleaningServices,
                                title = if (isHindi) "स्टोरेज क्लीनर" else "Storage Cleaner",
                                subtitle = if (isHindi) "बड़ी और डुप्लीकेट फ़ाइलें" else "Large & Duplicates",
                                accentColor = Color(0xFF69F0AE),
                                testTag = "me_box_cleaner",
                                onClick = onOpenCleanerHub
                            )
                        }
                    }

                    // ROW 6: Recycle Bin (30 Days) | Network Stream Pro Studio
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.DeleteSweep,
                                title = if (isHindi) "रीसायकल बिन" else "Recycle Bin",
                                subtitle = if (isHindi) "$recycledCount आइटम • 30 दिन" else "$recycledCount Items • 30 Days",
                                accentColor = Color(0xFFFFAB40),
                                testTag = "me_box_recycle_bin",
                                onClick = { subScreen = MeSubScreen.RECYCLE_BIN }
                            )
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Link,
                                title = if (isHindi) "नेटवर्क स्ट्रीम" else "Network Stream",
                                subtitle = if (isHindi) "4K/HD लाइव • 8 चैनल" else "4K/HD URL & 8 Channels",
                                accentColor = HybridGold,
                                testTag = "me_box_stream_url",
                                onClick = { subScreen = MeSubScreen.NETWORK_STREAM_STUDIO }
                            )
                        }
                    }

                    // ROW 7: Simple Mode Folder (ONE Clean Folder Box) | Status Saver
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompactGridBoxWithToggle(
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("me_simple_mode_folder_card"),
                                icon = Icons.Default.FolderSpecial,
                                title = if (isHindi) "सरल मोड" else "Simple Mode",
                                subtitle = if (simpleModeEnabled) simpleModeStyle else if (isHindi) "सादा और हल्का लुक" else "Clean & Fast UI",
                                accentColor = Color(0xFF38BDF8),
                                checked = simpleModeEnabled,
                                onCheckedChange = { enabled ->
                                    viewModel.setSimpleModeEnabled(enabled)
                                    Toast.makeText(
                                        context,
                                        if (enabled) {
                                            if (isHindi) "✨ सरल मोड चालू हो गया!" else "✨ Simple Mode Enabled!"
                                        } else {
                                            if (isHindi) "💎 हाइब्रिड कलरफुल मोड वापस चालू!" else "💎 Hybrid Pro Mode Restored!"
                                        },
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onClick = { subScreen = MeSubScreen.SIMPLE_MODE_FOLDER }
                            )
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.DownloadForOffline,
                                title = if (isHindi) "स्टेटस सेवर" else "Status Saver",
                                subtitle = if (isHindi) "रील्स और स्टेटस सेव" else "Save Status & Reels",
                                accentColor = Color(0xFF69F0AE),
                                testTag = "me_box_status_saver",
                                onClick = onOpenStatusSaver
                            )
                        }
                    }

                    // ROW 8: Playlists | Playback History
                    item(key = "me_row_playlists_and_history") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.PlaylistPlay,
                                title = if (isHindi) "प्लेलिस्ट" else "Playlists",
                                subtitle = if (isHindi) "ऑडियो प्लेलिस्ट प्रबंधित करें" else "Manage Audio Playlists",
                                accentColor = Color(0xFFBA68C8),
                                testTag = "me_box_playlists",
                                onClick = onOpenPlaylists
                            )
                            CompactGridBoxItem(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.History,
                                title = if (isHindi) "चलाने का इतिहास" else "Playback History",
                                subtitle = if (isHindi) "हालिया गाने और वीडियो" else "Recent Songs & Videos",
                                accentColor = Color(0xFF4DD0E1),
                                testTag = "me_box_history",
                                onClick = onOpenHistory
                            )
                        }
                    }

                    // =================================================================
                    // SINGLE HORIZONTAL ROW AT THE VERY BOTTOM:
                    // Rate Us | Report | Latest | Privacy Policy
                    // =================================================================
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CompactFooterActionBox(
                                icon = Icons.Default.StarRate,
                                label = if (isHindi) "रेट करें" else "Rate Us",
                                accentColor = Color(0xFFFFD54F),
                                modifier = Modifier.weight(1f),
                                onClick = { activeBottomModal = "rate_us" }
                            )
                            CompactFooterActionBox(
                                icon = Icons.Default.BugReport,
                                label = if (isHindi) "रिपोर्ट" else "Report",
                                accentColor = Color(0xFFFF8A65),
                                modifier = Modifier.weight(1f),
                                onClick = { activeBottomModal = "report" }
                            )
                            CompactFooterActionBox(
                                icon = Icons.Default.NewReleases,
                                label = if (isHindi) "नवीनतम" else "Latest",
                                accentColor = accent,
                                modifier = Modifier.weight(1f),
                                onClick = { activeBottomModal = "latest" }
                            )
                            CompactFooterActionBox(
                                icon = Icons.Default.Policy,
                                label = if (isHindi) "गोपनीयता" else "Privacy Policy",
                                accentColor = secondary,
                                modifier = Modifier.weight(1f),
                                onClick = { activeBottomModal = "privacy_policy" }
                            )
                        }
                    }
                }
                }
            }

            // =========================================================================
            // SUB-SCREEN: SIMPLE MODE FOLDER (Original Clean, Flat, Lightweight UI)
            // =========================================================================
            MeSubScreen.SIMPLE_MODE_FOLDER -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
                ) {
                    item {
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 22.dp,
                            tintColor = Color(0xFF38BDF8),
                            isActive = simpleModeEnabled,
                            glassAlpha = 0.25f
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isHindi) "✨ सरल मोड (सादा और सुपर-फास्ट लुक)" else "✨ Simple Mode (Clean & Ultra-Fast UI)",
                                            color = Color.White,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 18.sp
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = if (isHindi) {
                                                "इसे चालू करने पर पूरे ऐप का सारा रंग-बिरंगा नियॉन लुक, चमक-दमक और भारी एनिमेशन बंद हो जाता है — एकदम सादा, साफ-सुथरा और तेज़ चलने वाला इंटरफ़ेस मिल जाता है।"
                                            } else {
                                                "Switches off colorful neon gradients and heavy visual effects across the entire app for a clean, flat, distraction-free, ultra-fast Hybrid Player experience."
                                            },
                                            color = Color.White.copy(alpha = 0.8f),
                                            fontSize = 12.sp
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Switch(
                                        checked = simpleModeEnabled,
                                        onCheckedChange = { enabled ->
                                            viewModel.setSimpleModeEnabled(enabled)
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.Black,
                                            checkedTrackColor = Color(0xFF38BDF8)
                                        )
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            viewModel.setSimpleModeEnabled(true)
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "✅ सरल मोड चालू हो गया!" else "✅ Simple Mode Activated!",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (simpleModeEnabled) Color(0xFF38BDF8) else Color(0xFF1E293B)
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            text = if (isHindi) "सरल मोड चालू करें" else "Turn ON Simple Mode",
                                            color = if (simpleModeEnabled) Color.Black else Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            viewModel.setSimpleModeEnabled(false)
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "💎 हाइब्रिड प्रो कलरफुल मोड लागू!" else "💎 Hybrid Pro Colorful Mode Activated!",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (!simpleModeEnabled) HybridEmerald else Color(0xFF1E293B)
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            text = if (isHindi) "कलरफुल प्रो मोड" else "Hybrid Pro Mode",
                                            color = if (!simpleModeEnabled) Color.Black else Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = if (isHindi) "🎨 सरल मोड के 3 साफ स्टाइल:" else "🎨 Choose Clean Simple Style:",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp
                        )
                    }

                    val simpleStyles = listOf(
                        Triple(
                            "Classic Dark",
                            if (isHindi) "क्लासिक डार्क (Recommended)" else "Classic Dark (Recommended)",
                            if (isHindi) "सॉफ्ट डार्क स्लेट बैकग्राउंड • साफ कार्ड्स • ज़ीरो चमक-दमक" else "Clean dark slate background • Crisp flat cards • Zero neon"
                        ),
                        Triple(
                            "Soft Slate",
                            if (isHindi) "सॉफ्ट स्लेट ब्लू" else "Soft Slate Blue",
                            if (isHindi) "सादा ब्लू-ग्रे लेआउट • आंखों के लिए बेहद आरामदायक" else "Balanced muted slate-blue layout • Easy on the eyes"
                        ),
                        Triple(
                            "AMOLED Pitch Black",
                            if (isHindi) "AMOLED पिच ब्लैक" else "AMOLED Pitch Black",
                            if (isHindi) "100% गहरा काला बैकग्राउंड • सबसे तेज़ और सबसे हल्का" else "100% pitch black background • Fastest & ultra-lightweight"
                        )
                    )

                    items(simpleStyles.size, key = { idx -> simpleStyles[idx].first }) { idx ->
                        val (styleId, title, desc) = simpleStyles[idx]
                        val selected = simpleModeEnabled && simpleModeStyle == styleId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    when (styleId) {
                                        "AMOLED Pitch Black" -> Color(0xFF0A0D12)
                                        "Soft Slate" -> Color(0xFF131C2E)
                                        else -> Color(0xFF151922)
                                    }
                                )
                                .border(
                                    if (selected) 2.dp else 1.dp,
                                    if (selected) Color(0xFF38BDF8) else Color(0xFF2D3748),
                                    RoundedCornerShape(18.dp)
                                )
                                .clickable {
                                    viewModel.setSimpleModeStyle(styleId)
                                    Toast.makeText(
                                        context,
                                        if (isHindi) "✅ $title लागू हो गया!" else "✅ $title Applied!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = desc,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 12.sp
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Icon(
                                imageVector = if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (selected) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.45f),
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    // Advanced Simple Mode Controls
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (isHindi) "⚙️ एडवांस्ड सरल मोड सेटिंग्स:" else "⚙️ Advanced Simple Mode Controls:",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp
                        )
                    }

                    item {
                        StackedFolderBoxWithToggle(
                            icon = Icons.Default.Pets,
                            title = if (isHindi) "सरल मोड में 3D टेडी छुपाएं" else "Hide 3D Mascot in Simple Mode",
                            subtitle = if (isHindi) "क्लीन स्क्रीन के लिए फ़्लोटिंग मैस्कॉट बंद रखें" else "Hide floating mascot for distraction-free viewing",
                            accentColor = Color(0xFF38BDF8),
                            checked = simpleHideMascot,
                            onCheckedChange = { viewModel.setSimpleHideMascot(it) },
                            onClick = { viewModel.setSimpleHideMascot(!simpleHideMascot) }
                        )
                    }

                    item {
                        StackedFolderBoxWithToggle(
                            icon = Icons.Default.History,
                            title = if (isHindi) "ऊपरी हिस्ट्री पट्टी छुपाएं" else "Hide Top Watch History Strip",
                            subtitle = if (isHindi) "वीडियो सेक्शन के ऊपर की हिस्ट्री स्लाइडर बंद करें" else "Keep top of Video library cleaner & compact",
                            accentColor = Color(0xFF38BDF8),
                            checked = simpleHideHistory,
                            onCheckedChange = { viewModel.setSimpleHideHistory(it) },
                            onClick = { viewModel.setSimpleHideHistory(!simpleHideHistory) }
                        )
                    }

                    item {
                        StackedFolderBoxWithToggle(
                            icon = Icons.Default.Speed,
                            title = if (isHindi) "सुपर-फास्ट फ्लैट लिस्ट मोड" else "Ultra-Light Flat List Rows",
                            subtitle = if (isHindi) "मिड-रेंज फोन में 120fps स्मूथ स्क्रॉलिंग के लिए" else "Zero glow borders for instant 120fps scrolling",
                            accentColor = Color(0xFF38BDF8),
                            checked = simpleCompactRows,
                            onCheckedChange = { viewModel.setSimpleCompactRows(it) },
                            onClick = { viewModel.setSimpleCompactRows(!simpleCompactRows) }
                        )
                    }

                    // Simple Mode Custom Background Photo Card (Photo Picker - 100% Play Policy Compliant)
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFF151922))
                                .border(
                                    1.2.dp,
                                    if (customWallpaperUri != null) Color(0xFF38BDF8) else Color(0xFF2D3748),
                                    RoundedCornerShape(18.dp)
                                )
                                .clickable {
                                    meGalleryWallpaperLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                .padding(14.dp)
                                .testTag("simple_mode_bg_photo_btn"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFF1E293B))
                                        .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.55f), RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (customWallpaperUri != null) {
                                        AsyncImage(
                                            model = customWallpaperUri,
                                            contentDescription = "Selected Background Photo",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Wallpaper,
                                            contentDescription = "Choose Background Photo",
                                            tint = Color(0xFF38BDF8),
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isHindi) "🖼️ बैकग्राउंड फोटो लगाएं (Simple Mode)" else "🖼️ Custom Background Photo",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 14.sp
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = if (customWallpaperUri != null) {
                                            if (isHindi) "फोटो लगी हुई है • बदलने के लिए टैप करें" else "Photo active in Simple Mode • Tap to change"
                                        } else {
                                            if (isHindi) "सरल मोड में अपनी गैलरी से क्लीन फोटो बैकग्राउंड चुनें" else "Pick a clean photo from Gallery for Simple Mode"
                                        },
                                        color = Color(0xFF38BDF8),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            if (customWallpaperUri != null) {
                                TextButton(
                                    onClick = { viewModel.setCustomWallpaper(null) },
                                    modifier = Modifier.testTag("simple_mode_reset_bg_photo_btn")
                                ) {
                                    Text(
                                        text = if (isHindi) "हटाएं" else "Reset",
                                        color = Color(0xFFFF5252),
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 12.sp
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.6f)
                                )
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // SUB-SCREEN: 60 STUDIO THEMES + PERMANENT GALLERY PHOTO WALLPAPER
            // =========================================================================
            MeSubScreen.THEMES_GALLERY -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    LiquidGlassBox(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 18.dp,
                        tintColor = HybridEmerald,
                        isActive = customWallpaperUri != null,
                        onClick = {
                            meGalleryWallpaperLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isHindi) "📸 गैलरी से अपनी फोटो लगाएं (Permanent)" else "📸 Set Photo from Phone Gallery (Permanent)",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = if (customWallpaperUri != null) {
                                        if (isHindi) "आपकी फोटो सभी स्क्रीन पर लगी हुई है • बदलने के लिए टैप करें" else "Custom photo active across all screens • Tap to change"
                                    } else {
                                        if (isHindi) "मेन स्क्रीन और हर जगह अपनी फोटो लगाएं" else "Apply your own photo permanently across Video, Music & Me"
                                    },
                                    color = HybridEmerald,
                                    fontSize = 11.sp
                                )
                            }
                            if (customWallpaperUri != null) {
                                TextButton(
                                    onClick = {
                                        viewModel.setCustomWallpaper(null)
                                        viewModel.selectTheme("Hybrid Emerald")
                                    }
                                ) {
                                    Text(
                                        text = if (isHindi) "हटाएं" else "Reset",
                                        color = Color(0xFFFF5252),
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 145.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(StudioThemes, key = { it.name }) { theme ->
                            val isSelected = theme.name == currentThemeName
                            LiquidGlassBox(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 18.dp,
                                tintColor = theme.primary,
                                isActive = isSelected,
                                onClick = { viewModel.selectTheme(theme.name) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(theme.primary)
                                            .border(2.dp, theme.secondary, CircleShape)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = theme.name,
                                            color = Color.White,
                                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isSelected) "Active" else "Tap to apply",
                                            color = if (isSelected) theme.primary else Color.White.copy(alpha = 0.6f),
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // SUB-SCREEN: 3D VISUALIZER ON/OFF + 15 THEMES
            // =========================================================================
            MeSubScreen.VISUALIZER_3D_SETTINGS -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    StackedFolderBoxWithToggle(
                        icon = Icons.Default.AutoAwesome,
                        title = "3D Audio Visualizer Effect",
                        subtitle = if (visualizer3DEnabled) "Enabled in Audio Player" else "Disabled Permanently",
                        accentColor = accent,
                        checked = visualizer3DEnabled,
                        onCheckedChange = { viewModel.setVisualizer3DEnabled(it) },
                        onClick = { viewModel.toggleVisualizer3DEnabled() }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 145.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(Music3DThemeEngine.THEMES_3D, key = { it.id }) { spec ->
                            val isSelected = visualizer3DEnabled && spec.name == selected3DThemeName
                            LiquidGlassBox(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 18.dp,
                                tintColor = spec.primaryColor,
                                isActive = isSelected,
                                onClick = {
                                    viewModel.setVisualizer3DEnabled(true)
                                    viewModel.select3DMusicTheme(spec.name)
                                }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(spec.primaryColor)
                                            .border(2.dp, spec.secondaryColor, CircleShape)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = spec.name,
                                        color = Color.White,
                                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // SUB-SCREEN: 12 REAL PHOTOREALISTIC 3D PLUSH MASCOTS GALLERY
            // =========================================================================
            MeSubScreen.COMPANION_GALLERY -> {
                val breeds = CompanionBreed.entries
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (isHindi) "मैस्कॉट आकार:" else "Mascot Size:",
                            color = Color.White.copy(alpha = 0.85f),
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp
                        )
                        listOf(
                            124 to (if (isHindi) "छोटा (S)" else "S (124dp)"),
                            152 to (if (isHindi) "मध्यम (M)" else "M (152dp)"),
                            176 to (if (isHindi) "बड़ा (L)" else "L (176dp)"),
                            196 to (if (isHindi) "विशाल (XL)" else "XL (196dp)"),
                            210 to "XXL (210dp)"
                        ).forEach { (size, label) ->
                            val isSelectedSize = companionSizeDp == size
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelectedSize) Color(0xFFFF80AB) else Color.White.copy(alpha = 0.14f))
                                    .clickable { viewModel.setCompanionSize(size) }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = if (isSelectedSize) Color.Black else Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        com.example.helpers.MascotDanceMode.entries.forEach { mode ->
                            val isSelectedMode = companionDanceMode.equals(mode.id, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelectedMode) mode.accentColor else mode.accentColor.copy(alpha = 0.15f))
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelectedMode) Color.White else mode.accentColor.copy(alpha = 0.55f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { viewModel.selectCompanionDanceMode(mode.id) }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = if (isHindi) mode.labelHi else mode.labelEn,
                                    color = if (isSelectedMode) contrastContentColor(mode.accentColor) else Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                    }

                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 152.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 28.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(breeds.size, key = { index -> breeds[index].name }) { index ->
                            val breed = breeds[index]
                            val isSelected = breed.displayName == selectedCompanionName || breed.name == selectedCompanionName
                            LiquidGlassBox(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 20.dp,
                                tintColor = breed.headphoneAccent,
                                glassAlpha = if (isSelected) 0.32f else 0.16f,
                                isActive = isSelected,
                                onClick = { viewModel.selectCompanionBreed(breed.displayName) }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(156.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color(0xFF0E1628))
                                            .border(
                                                width = if (isSelected) 2.5.dp else 1.dp,
                                                color = if (isSelected) breed.headphoneAccent else Color.White.copy(alpha = 0.22f),
                                                shape = RoundedCornerShape(16.dp)
                                            )
                                    ) {
                                        FluffyMascot3DStudioPortrait(
                                            breed = breed,
                                            showStudioBackdrop = true,
                                            animateReels = isMusicPlaying,
                                            isMusicPlaying = isMusicPlaying,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = breed.displayName,
                                        color = Color.White,
                                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Bold,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "100% Real 3D Plush • ${breed.cassetteLabel}",
                                        color = breed.headphoneAccent,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(50))
                                            .background(
                                                if (isSelected) breed.headphoneAccent
                                                else Color.White.copy(alpha = 0.12f)
                                            )
                                            .padding(vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (isSelected) {
                                                if (isHindi) "सक्रिय और सेव है ✓" else "ACTIVE & SAVED ✓"
                                            } else {
                                                if (isHindi) "सेव और लागू करें" else "SAVE & APPLY"
                                            },
                                            color = if (isSelected) contrastContentColor(breed.headphoneAccent) else Color.White,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // SUB-SCREEN: REAL APP LANGUAGES (SYSTEM DEFAULT + HINDI + ENGLISH ONLY)
            // =========================================================================
            MeSubScreen.LANGUAGE_PICKER -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 18.dp,
                            tintColor = accent
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            ) {
                                Text(
                                    text = if (isHindi) "🌐 25+ असली काम करने वाली भाषाएं (Indian + Global)" else "🌐 25+ Real Working Languages (Indian & Global)",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (isHindi) {
                                        "शुरू में सिस्टम डिफ़ॉल्ट (Auto) रहता है। किसी भी भाषा पर टैप करते ही पूरी ऐप तुरंत उसी भाषा में बदल जाएगी।"
                                    } else {
                                        "Starts with System Default (Auto) on install. Tap any of the 25 languages below to switch the entire app UI immediately."
                                    },
                                    color = Color.White.copy(alpha = 0.75f),
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }

                    items(WorldLanguageEngine.SUPPORTED_LANGUAGE_SPECS, key = { it.code }) { spec ->
                        val lang = "${spec.countryFlag} ${spec.displayName}"
                        val isSelected = lang == selectedLanguage ||
                            (spec.code == "auto" && selectedLanguage.contains("System Default", ignoreCase = true)) ||
                            (spec.code != "auto" && selectedLanguage.contains(spec.displayName, ignoreCase = true))
                        val subtitleText = spec.regionName
                        StackedFolderBoxItem(
                            icon = Icons.Default.Language,
                            title = lang,
                            subtitle = if (isSelected) "✓ $subtitleText" else subtitleText,
                            accentColor = if (isSelected) accent else Color.White.copy(alpha = 0.55f),
                            testTag = "lang_item_${spec.code}",
                            onClick = {
                                viewModel.selectLanguage(lang)
                                Toast.makeText(
                                    context,
                                    WorldLanguageEngine.getLanguageActivatedToast(lang),
                                    Toast.LENGTH_SHORT
                                ).show()
                                subScreen = MeSubScreen.MAIN_LIST
                            }
                        )
                    }
                }
            }

            // =========================================================================
            // SUB-SCREEN: 30-DAY RECYCLE BIN
            // =========================================================================
            MeSubScreen.RECYCLE_BIN -> {
                val binScope = rememberCoroutineScope()
                var recycledItems by remember { mutableStateOf<List<com.example.data.model.RecycledMediaItem>>(emptyList()) }
                var isLoadingBin by remember { mutableStateOf(true) }
                var pendingSystemDeleteItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }

                val systemBinDeleteLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartIntentSenderForResult()
                ) { result ->
                    if (result.resultCode == Activity.RESULT_OK && pendingSystemDeleteItems.isNotEmpty()) {
                        val confirmed = pendingSystemDeleteItems
                        pendingSystemDeleteItems = emptyList()
                        binScope.launch {
                            withContext(Dispatchers.IO) {
                                PermanentDeleteHelper.markItemsPermanentlyDeleted(context, confirmed)
                            }
                            recycledItems = withContext(Dispatchers.IO) {
                                PermanentDeleteHelper.getRecycledItems(context)
                            }
                            viewModel.notifyExternalPermanentDeleteSuccess(confirmed)
                            Toast.makeText(
                                context,
                                if (isHindi) "${confirmed.size} फ़ाइल हमेशा के लिए हटाई गईं" else "Permanently deleted ${confirmed.size} file(s)",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } else {
                        pendingSystemDeleteItems = emptyList()
                    }
                }

                LaunchedEffect(Unit) {
                    isLoadingBin = true
                    recycledItems = withContext(Dispatchers.IO) {
                        PermanentDeleteHelper.getRecycledItems(context)
                    }
                    isLoadingBin = false
                }

                if (isLoadingBin) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = accent)
                    }
                } else if (recycledItems.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isHindi) "रीसायकल बिन खाली है" else "Recycle Bin is Empty",
                            color = Color.White.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Top Action Row: Restore All & Empty Bin Permanently
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    binScope.launch {
                                        val previousRecycled = recycledItems.map { it.mediaItem }
                                        withContext(Dispatchers.IO) {
                                            PermanentDeleteHelper.restoreAll(context)
                                        }
                                        recycledItems = emptyList()
                                        viewModel.notifyItemsRestoredFromRecycleBin(previousRecycled)
                                        Toast.makeText(
                                            context,
                                            if (isHindi) "सभी फ़ाइलें वापस आ गईं" else "Restored all items from Recycle Bin",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Default.RestoreFromTrash, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isHindi) "सब रीस्टोर" else "Restore All",
                                    color = accent,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp
                                )
                            }

                            Button(
                                onClick = {
                                    binScope.launch {
                                        val previousRecycled = recycledItems.map { it.mediaItem }
                                        val remaining = withContext(Dispatchers.IO) {
                                            PermanentDeleteHelper.emptyRecycleBinPermanently(context)
                                        }
                                        recycledItems = withContext(Dispatchers.IO) {
                                            PermanentDeleteHelper.getRecycledItems(context)
                                        }
                                        val remainingIds = remaining.map { it.id }.toSet()
                                        val deletedNow = previousRecycled.filter { it.id !in remainingIds }
                                        if (deletedNow.isNotEmpty()) {
                                            viewModel.notifyExternalPermanentDeleteSuccess(deletedNow)
                                        }
                                        if (remaining.isNotEmpty()) {
                                            val pendingIntent = PermanentDeleteHelper.createSystemPermanentDeleteRequest(context, remaining)
                                            if (pendingIntent != null) {
                                                pendingSystemDeleteItems = remaining
                                                runCatching {
                                                    systemBinDeleteLauncher.launch(
                                                        IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                                                    )
                                                }.onFailure { pendingSystemDeleteItems = emptyList() }
                                            }
                                        } else {
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "रीसायकल बिन पूरी तरह खाली हो गया" else "Recycle Bin emptied permanently",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFFF5252),
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isHindi) "बिन खाली करें" else "Empty Bin",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(recycledItems, key = { it.mediaItem.id }) { entry ->
                                LiquidGlassBox(
                                    modifier = Modifier.fillMaxWidth(),
                                    cornerRadius = 18.dp,
                                    tintColor = accent
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = entry.mediaItem.cleanTitle,
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${entry.mediaItem.formattedSize} • ${entry.daysRemaining} days left",
                                                color = Color.White.copy(alpha = 0.65f),
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                        Button(
                                            onClick = {
                                                binScope.launch {
                                                    withContext(Dispatchers.IO) {
                                                        PermanentDeleteHelper.restoreFromRecycleBin(context, entry.mediaItem.id)
                                                    }
                                                    recycledItems = withContext(Dispatchers.IO) {
                                                        PermanentDeleteHelper.getRecycledItems(context)
                                                    }
                                                    viewModel.notifyItemsRestoredFromRecycleBin(listOf(entry.mediaItem))
                                                    Toast.makeText(context, "Restored ${entry.mediaItem.cleanTitle}", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = accent,
                                                contentColor = contrastContentColor(accent)
                                            ),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Icon(Icons.Default.RestoreFromTrash, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Restore", fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                        IconButton(
                                            onClick = {
                                                binScope.launch {
                                                    val deleted = withContext(Dispatchers.IO) {
                                                        PermanentDeleteHelper.deletePermanently(context, entry.mediaItem)
                                                    }
                                                    if (deleted) {
                                                        recycledItems = withContext(Dispatchers.IO) {
                                                            PermanentDeleteHelper.getRecycledItems(context)
                                                        }
                                                        viewModel.notifyExternalPermanentDeleteSuccess(listOf(entry.mediaItem))
                                                        Toast.makeText(
                                                            context,
                                                            if (isHindi) "हमेशा के लिए हटाया गया" else "Deleted Permanently",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    } else {
                                                        val pendingIntent = PermanentDeleteHelper.createSystemPermanentDeleteRequest(
                                                            context,
                                                            listOf(entry.mediaItem)
                                                        )
                                                        if (pendingIntent != null) {
                                                            pendingSystemDeleteItems = listOf(entry.mediaItem)
                                                            runCatching {
                                                                systemBinDeleteLauncher.launch(
                                                                    IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                                                                )
                                                            }.onFailure { pendingSystemDeleteItems = emptyList() }
                                                        }
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteForever,
                                                contentDescription = "Delete Permanently",
                                                tint = Color(0xFFFF5252),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // SUB-SCREEN: NETWORK STREAM PRO STUDIO (DIRECT URL + 8 WORKING HD CHANNELS + HISTORY)
            // =========================================================================
            MeSubScreen.NETWORK_STREAM_STUDIO -> {
                var streamCategory by remember { mutableStateOf("All") }
                val filteredStreams = remember(streamCategory) {
                    when (streamCategory) {
                        "4K" -> VERIFIED_WORKING_HD_STREAMS.filter { it.badge.contains("4K", true) || it.badge.contains("HDR", true) }
                        "Cinema" -> VERIFIED_WORKING_HD_STREAMS.filter { it.badge.contains("HD", true) || it.badge.contains("FILM", true) }
                        "Action" -> VERIFIED_WORKING_HD_STREAMS.filter { it.badge.contains("SCI-FI", true) || it.badge.contains("RALLY", true) || it.badge.contains("FAST", true) }
                        else -> VERIFIED_WORKING_HD_STREAMS
                    }
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // 1. Sleek Stream URL Input + 1-Tap Paste + Video/Audio Toggle + Play Button
                    item {
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 22.dp,
                            tintColor = HybridGold,
                            glassAlpha = 0.16f,
                            isActive = true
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
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.LiveTv,
                                            contentDescription = null,
                                            tint = HybridGold,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = if (isHindi) "लाइव स्ट्रीम / URL प्लेयर" else "Live Stream Player",
                                            color = Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 15.sp
                                        )
                                    }
                                    Surface(
                                        color = HybridGold.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = "HLS • MP4 • MKV",
                                            color = HybridGold,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = streamUrlInput,
                                    onValueChange = { streamUrlInput = it },
                                    singleLine = true,
                                    placeholder = {
                                        Text(
                                            if (isHindi) "स्ट्रीम लिंक पेस्ट करें (https://...)" else "Paste stream URL (https://...)",
                                            color = Color.White.copy(alpha = 0.50f),
                                            fontSize = 13.sp
                                        )
                                    },
                                    trailingIcon = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (streamUrlInput.isNotEmpty()) {
                                                IconButton(onClick = { streamUrlInput = "" }) {
                                                    Icon(Icons.Default.Clear, contentDescription = "Clear", tint = Color.White.copy(alpha = 0.7f))
                                                }
                                            }
                                            IconButton(
                                                onClick = {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                                                    if (clipText.isNotEmpty()) {
                                                        streamUrlInput = clipText
                                                        Toast.makeText(
                                                            context,
                                                            if (isHindi) "लिंक पेस्ट हो गया!" else "URL pasted!",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    } else {
                                                        Toast.makeText(
                                                            context,
                                                            if (isHindi) "क्लिपबोर्ड खाली है" else "Clipboard is empty",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }
                                                }
                                            ) {
                                                Icon(Icons.Default.ContentPaste, contentDescription = "Paste URL", tint = accent)
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = HybridGold,
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        onClick = { streamPlayAsAudioOnly = !streamPlayAsAudioOnly },
                                        color = if (streamPlayAsAudioOnly) HybridCyan.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .border(
                                                1.dp,
                                                if (streamPlayAsAudioOnly) HybridCyan else Color.White.copy(alpha = 0.20f),
                                                RoundedCornerShape(14.dp)
                                            )
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = if (streamPlayAsAudioOnly) Icons.Default.Headphones else Icons.Default.Videocam,
                                                contentDescription = null,
                                                tint = if (streamPlayAsAudioOnly) HybridCyan else Color.White,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (streamPlayAsAudioOnly) {
                                                    if (isHindi) "ऑडियो" else "Audio"
                                                } else {
                                                    if (isHindi) "वीडियो" else "Video"
                                                },
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.5.sp
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = {
                                            launchNetworkStreamUrl(streamUrlInput, streamTitleInput)
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = accent,
                                            contentColor = contrastContentColor(accent)
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (isHindi) "स्ट्रीम चलाएं" else "Play Stream",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 13.5.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2. Clean Category Chips for Instant 1-Tap HD/4K Channels
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf("All", "4K", "Cinema", "Action").forEach { cat ->
                                val selected = streamCategory == cat
                                Surface(
                                    onClick = { streamCategory = cat },
                                    color = if (selected) accent else Color.White.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = cat,
                                            color = if (selected) contrastContentColor(accent) else Color.White.copy(alpha = 0.85f),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    items(filteredStreams, key = { it.url }) { channel ->
                        LiquidGlassBox(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 18.dp,
                            tintColor = channel.accentColor,
                            glassAlpha = 0.14f,
                            onClick = {
                                streamUrlInput = channel.url
                                streamTitleInput = channel.title
                                launchNetworkStreamUrl(channel.url, channel.title)
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(channel.accentColor.copy(alpha = 0.20f))
                                        .border(1.dp, channel.accentColor.copy(alpha = 0.7f), RoundedCornerShape(13.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayCircleFilled,
                                        contentDescription = channel.title,
                                        tint = channel.accentColor,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = channel.title,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = channel.subtitle,
                                        color = Color.White.copy(alpha = 0.65f),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    color = channel.accentColor.copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.border(1.dp, channel.accentColor.copy(alpha = 0.6f), RoundedCornerShape(50))
                                ) {
                                    Text(
                                        text = channel.badge,
                                        color = channel.accentColor,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 3. RECENT STREAM HISTORY
                    if (savedStreamHistory.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (isHindi) "हाल की स्ट्रीम्स" else "Recent Streams",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp
                                )
                                TextButton(
                                    onClick = {
                                        savedStreamHistory.clear()
                                        prefs.edit().remove("saved_network_stream_history_v2").apply()
                                    }
                                ) {
                                    Text(
                                        text = if (isHindi) "इतिहास साफ़ करें" else "Clear All",
                                        color = Color(0xFFFF5252),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.5.sp
                                    )
                                }
                            }
                        }

                        items(savedStreamHistory, key = { it }) { savedUrl ->
                            LiquidGlassBox(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 16.dp,
                                tintColor = accent,
                                onClick = {
                                    streamUrlInput = savedUrl
                                    launchNetworkStreamUrl(savedUrl)
                                }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.History,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = savedUrl,
                                        color = Color.White,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            savedStreamHistory.remove(savedUrl)
                                            prefs.edit()
                                                .putString("saved_network_stream_history_v2", savedStreamHistory.joinToString("\n"))
                                                .apply()
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Delete",
                                            tint = Color.White.copy(alpha = 0.6f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Footer Dialogs for Rate Us / Report / Latest / Privacy Policy
    if (activeBottomModal != null) {
        val modalType = activeBottomModal!!
        AlertDialog(
            onDismissRequest = { activeBottomModal = null },
            containerColor = Color(0xFF0E1525),
            titleContentColor = Color.White,
            textContentColor = Color.White.copy(alpha = 0.85f),
            title = {
                Text(
                    text = when (modalType) {
                        "rate_us" -> if (isHindi) "रेट करें" else "Rate Us"
                        "report" -> if (isHindi) "रिपोर्ट" else "Report"
                        "latest" -> if (isHindi) "नवीनतम वर्ज़न" else "Latest Version"
                        "engine_info" -> if (isHindi) "8K/4K अल्ट्रा हार्डवेयर इंजन" else "8K/4K Hardware Engine"
                        else -> if (isHindi) "गोपनीयता नीति" else "Privacy Policy"
                    },
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Text(
                    text = when (modalType) {
                        "rate_us" -> if (isHindi) {
                            "क्या आपको Hybrid Player पसंद आया? Play Store पर 5-स्टार रेटिंग दें और हमारा हौसला बढ़ाएं।"
                        } else {
                            "Enjoying Hybrid Player? Rate us 5 stars on Google Play to help keep the app fast and ad-free."
                        }
                        "report" -> if (isHindi) {
                            "क्या किसी वीडियो फॉर्मेट, सबटाइटल या ऑडियो में दिक्कत है? हमारी टीम को डायग्नोस्टिक रिपोर्ट भेजें।"
                        } else {
                            "Found an issue with a media format, subtitle, or audio track? Send a diagnostic report directly to our engineering team."
                        }
                        "latest" -> "Hybrid Player Latest Build\n• Real 3D Plush Studio Mascots & Beat Dance\n• Multi-Tech Hybrid Share with Live Camera Viewfinder & 254-IP Subnet Radar\n• Network Stream Pro Studio with 8 Built-In 4K/HD Channels\n• System Default + Native Hindi & Multi-Language Engine"
                        "engine_info" -> if (isHindi) {
                            "• हार्डवेयर SurfaceView + सॉफ्टवेयर फॉलबैक डिकोडर\n• लाइव 200% लाउडनेस बूस्ट + 5-बैंड इक्वलाइज़र\n• बैकग्राउंड वीडियो ऑडियो + MP3/M4A एक्सट्रैक्टर\n• इमर्सिव स्टिकी 4K/HD प्लेबैक (Android 6–17)"
                        } else {
                            "• Hardware SurfaceView + SW Frame Fallback Decoder\n• Live 200% Loudness Boost + 5-Band Equalizer\n• Background Video Audio Studio + MP3/M4A Extractor\n• Immersive Sticky Fullscreen Playback (Android 6–17)"
                        }
                        else -> "100% Local On-Device Privacy:\nAll your videos, songs, PDFs, and private vault files remain strictly on your device. No personal media is ever uploaded to external servers."
                    }
                )
            },
            dismissButton = if (modalType == "rate_us" || modalType == "report" || modalType == "engine_info") {
                {
                    TextButton(onClick = { activeBottomModal = null }) {
                        Text(if (isHindi) "बंद करें" else "Close", color = Color.White.copy(alpha = 0.7f))
                    }
                }
            } else null,
            confirmButton = {
                TextButton(
                    onClick = {
                        when (modalType) {
                            "rate_us" -> {
                                val pkg = context.packageName
                                val launched = runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }.isSuccess
                                if (!launched) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                }
                            }
                            "report" -> {
                                runCatching {
                                    val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
                                        data = Uri.parse("mailto:support@hybridplayer.app")
                                        putExtra(Intent.EXTRA_SUBJECT, "Hybrid Player Feedback / Issue Report")
                                    }
                                    context.startActivity(emailIntent)
                                }
                            }
                            "engine_info" -> {
                                subScreen = MeSubScreen.NETWORK_STREAM_STUDIO
                            }
                        }
                        activeBottomModal = null
                    }
                ) {
                    Text(
                        text = when (modalType) {
                            "rate_us" -> if (isHindi) "रेट करें ⭐" else "Rate Now ⭐"
                            "report" -> if (isHindi) "ईमेल भेजें" else "Send Report"
                            "engine_info" -> if (isHindi) "नेटवर्क स्ट्रीम खोलें" else "Open Stream Studio"
                            else -> "OK"
                        },
                        color = accent,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        )
    }
}

@Composable
private fun CompactGridBoxItem(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    LiquidGlassBox(
        modifier = modifier
            .height(74.dp)
            .mascotActionDropTarget(
                actionId = "me_grid_$testTag",
                title = title,
                onActivate = onClick
            )
            .testTag(testTag),
        cornerRadius = 18.dp,
        tintColor = accentColor,
        glassAlpha = 0.20f,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(accentColor.copy(alpha = 0.20f))
                    .border(1.dp, accentColor.copy(alpha = 0.50f), RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.70f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CompactGridBoxWithToggle(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit
) {
    LiquidGlassBox(
        modifier = modifier
            .height(74.dp)
            .mascotActionDropTarget(
                actionId = "me_toggle_${title.lowercase()}",
                title = title,
                onActivate = onClick
            ),
        cornerRadius = 18.dp,
        tintColor = accentColor,
        glassAlpha = if (checked) 0.28f else 0.18f,
        isActive = checked,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 9.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accentColor.copy(alpha = 0.20f))
                    .border(1.dp, accentColor.copy(alpha = 0.50f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(7.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = if (checked) accentColor else Color.White.copy(alpha = 0.68f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.scale(0.72f),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = contrastContentColor(accentColor),
                    checkedTrackColor = accentColor
                )
            )
        }
    }
}

@Composable
private fun StackedFolderBoxItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    LiquidGlassBox(
        modifier = Modifier
            .fillMaxWidth()
            .mascotActionDropTarget(
                actionId = "me_stack_$testTag",
                title = title,
                onActivate = onClick
            )
            .testTag(testTag),
        cornerRadius = 18.dp,
        tintColor = accentColor,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(accentColor.copy(alpha = 0.18f))
                    .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.55f)
            )
        }
    }
}

@Composable
private fun StackedFolderBoxWithToggle(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit
) {
    LiquidGlassBox(
        modifier = Modifier
            .fillMaxWidth()
            .mascotActionDropTarget(
                actionId = "me_stack_toggle_${title.lowercase()}",
                title = title,
                onActivate = onClick
            ),
        cornerRadius = 18.dp,
        tintColor = accentColor,
        isActive = checked,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(accentColor.copy(alpha = 0.18f))
                    .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = contrastContentColor(accentColor),
                    checkedTrackColor = accentColor
                )
            )
        }
    }
}

@Composable
private fun CompactFooterActionBox(
    icon: ImageVector,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    LiquidGlassBox(
        modifier = modifier.mascotActionDropTarget(
            actionId = "me_footer_${label.lowercase()}",
            title = label,
            onActivate = onClick
        ),
        cornerRadius = 14.dp,
        tintColor = accentColor,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accentColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SimpleMeSectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        color = com.example.ui.components.SimpleModeUiState.accentColor(),
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 18.dp, bottom = 6.dp)
    )
}

@Composable
private fun SimpleMeListRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    iconTint: Color,
    testTag: String? = null,
    showDivider: Boolean = true,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    val simpleMuted = com.example.ui.components.SimpleModeUiState.secondaryTextColor()
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                .clickable(onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = simpleMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailing != null) {
                Spacer(modifier = Modifier.width(8.dp))
                trailing()
            } else {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = simpleMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 42.dp),
                thickness = 0.6.dp,
                color = com.example.ui.components.SimpleModeUiState.dividerColor()
            )
        }
    }
}

private data class ShowcaseFeatureItem(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val tint: Color,
    val testTag: String,
    val onClick: () -> Unit
)

@Composable
private fun HybridPlayerFeatureShowcaseCard(
    isHindi: Boolean,
    simpleModeEnabled: Boolean,
    themesCount: Int,
    mascotsCount: Int,
    onOpenEngineInfo: () -> Unit,
    onOpenMp3Converter: () -> Unit,
    onOpenVisualizer: () -> Unit,
    onOpenMascots: () -> Unit,
    onOpenTurboShare: () -> Unit,
    onOpenSyncParty: () -> Unit,
    onOpenStatusSaver: () -> Unit,
    onOpenNetworkStream: () -> Unit,
    onOpenPrivacyVault: () -> Unit,
    onOpenCleanerHub: () -> Unit,
    onOpenThemes: () -> Unit,
    onOpenPdfReader: () -> Unit
) {
    val allFeatures = remember(isHindi, themesCount, mascotsCount) {
        listOf(
            // Page 1: Video & Audio Power
            ShowcaseFeatureItem(
                icon = Icons.Default.PlayCircleFilled,
                title = if (isHindi) "8K/4K वीडियो" else "8K/4K Video",
                subtitle = if (isHindi) "25+ प्रो टूल्स • PIP" else "25+ Pro Tools • PIP",
                tint = HybridEmerald,
                testTag = "showcase_8k_video",
                onClick = onOpenEngineInfo
            ),
            ShowcaseFeatureItem(
                icon = Icons.Default.Headphones,
                title = if (isHindi) "BG ऑडियो + MP3" else "BG Audio & MP3",
                subtitle = if (isHindi) "लॉक प्ले • कन्वर्टर" else "Lock Play • Convert",
                tint = HybridCyan,
                testTag = "showcase_bg_audio",
                onClick = onOpenMp3Converter
            ),
            ShowcaseFeatureItem(
                icon = Icons.Default.Equalizer,
                title = if (isHindi) "200% बूस्ट + EQ" else "200% Boost & EQ",
                subtitle = if (isHindi) "3D बेस • 15 विज़ुअल" else "3D Bass • 15 Visuals",
                tint = Color(0xFFFFD54F),
                testTag = "showcase_eq_boost",
                onClick = onOpenVisualizer
            ),
            ShowcaseFeatureItem(
                icon = Icons.Default.Pets,
                title = if (isHindi) "$mascotsCount 3D गुड्डा" else "$mascotsCount 3D Mascots",
                subtitle = if (isHindi) "लाइव बीट डांस स्टेज" else "Live Beat Stage",
                tint = Color(0xFFFF80AB),
                testTag = "showcase_mascots",
                onClick = onOpenMascots
            ),
            // Page 2: Share, Party & Reels
            ShowcaseFeatureItem(
                icon = Icons.Default.Share,
                title = if (isHindi) "हाइब्रिड शेयर" else "Hybrid Share",
                subtitle = if (isHindi) "ऑफ़लाइन QR व रडार" else "Offline QR & Radar",
                tint = Color(0xFF00E676),
                testTag = "showcase_hybrid_share",
                onClick = onOpenTurboShare
            ),
            ShowcaseFeatureItem(
                icon = Icons.Default.SpeakerGroup,
                title = if (isHindi) "सिंक म्यूज़िक पार्टी" else "Sync Music Party",
                subtitle = if (isHindi) "1 होस्ट + 5 फ़ोन" else "1 Host + 5 Phones",
                tint = Color(0xFF40C4FF),
                testTag = "showcase_sync_party",
                onClick = onOpenSyncParty
            ),
            ShowcaseFeatureItem(
                icon = Icons.Default.SlowMotionVideo,
                title = if (isHindi) "स्टेटस रील्स" else "Status Reels",
                subtitle = if (isHindi) "HD सेव • रीपोस्ट" else "Full HD • Save",
                tint = Color(0xFFFF6E40),
                testTag = "showcase_status_reels",
                onClick = onOpenStatusSaver
            ),
            ShowcaseFeatureItem(
                icon = Icons.Default.LiveTv,
                title = if (isHindi) "नेटवर्क स्ट्रीम" else "Network Stream",
                subtitle = if (isHindi) "4K URL • 8 चैनल" else "4K URL • 8 Channels",
                tint = HybridGold,
                testTag = "showcase_network_stream",
                onClick = onOpenNetworkStream
            ),
            // Page 3: Vault, Cleaner, Themes & Tools
            ShowcaseFeatureItem(
                icon = Icons.Default.Lock,
                title = if (isHindi) "प्राइवेट वॉल्ट" else "Private Vault",
                subtitle = if (isHindi) "PIN सुरक्षित मीडिया" else "PIN Locked Media",
                tint = Color(0xFFFFCA28),
                testTag = "showcase_vault",
                onClick = onOpenPrivacyVault
            ),
            ShowcaseFeatureItem(
                icon = Icons.Default.CleaningServices,
                title = if (isHindi) "क्लीनर व बिन" else "Cleaner & Bin",
                subtitle = if (isHindi) "30 दिन सेफ़ रिकवरी" else "30-Day Safe Bin",
                tint = Color(0xFF69F0AE),
                testTag = "showcase_cleaner",
                onClick = onOpenCleanerHub
            ),
            ShowcaseFeatureItem(
                icon = Icons.Default.ColorLens,
                title = if (isHindi) "$themesCount थीम्स" else "$themesCount Themes",
                subtitle = if (isHindi) "सिंपल मोड • लुक" else "Simple Mode • UI",
                tint = Color(0xFFB388FF),
                testTag = "showcase_themes",
                onClick = onOpenThemes
            ),
            ShowcaseFeatureItem(
                icon = Icons.Default.PictureAsPdf,
                title = if (isHindi) "PDF व प्रो टूल्स" else "PDF & Pro Tools",
                subtitle = if (isHindi) "शेक स्किप • 25 भाषा" else "Shake • 25 Langs",
                tint = Color(0xFFFF5252),
                testTag = "showcase_pdf_tools",
                onClick = onOpenPdfReader
            )
        )
    }

    val pages = remember(allFeatures) { allFeatures.chunked(4) }
    val pageLabels = remember(isHindi) {
        if (isHindi) {
            listOf("वीडियो और ऑडियो पावर", "शेयर, पार्टी और रील्स", "वॉल्ट, क्लीनर और टूल्स")
        } else {
            listOf("Video & Audio Power", "Share, Party & Reels", "Vault, Cleaner & Tools")
        }
    }

    var activePage by remember { mutableIntStateOf(0) }
    var showAllExpanded by remember { mutableStateOf(false) }

    // Smooth lightweight bit-by-bit auto showcase (pauses when expanded or in Simple Mode)
    LaunchedEffect(showAllExpanded, pages.size, simpleModeEnabled) {
        if (!showAllExpanded && !simpleModeEnabled && pages.size > 1) {
            while (true) {
                delay(3200L)
                activePage = (activePage + 1) % pages.size
            }
        }
    }

    LiquidGlassBox(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hybrid_feature_showcase_banner"),
        cornerRadius = 24.dp,
        tintColor = if (simpleModeEnabled) Color(0xFF38BDF8) else HybridEmerald,
        glassAlpha = 0.24f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            // Top Brand Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_app_custom_logo),
                    contentDescription = "Hybrid Player",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .border(
                            1.8.dp,
                            Brush.linearGradient(listOf(HybridEmerald, HybridCyan)),
                            RoundedCornerShape(15.dp)
                        )
                        .clickable { onOpenEngineInfo() }
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isHindi) "हाइब्रिड प्लेयर" else "Hybrid Player",
                            color = Color.White,
                            fontWeight = FontWeight.Black,
                            fontSize = 21.sp,
                            letterSpacing = 0.2.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .background(HybridEmerald.copy(alpha = 0.20f))
                                .border(1.dp, HybridEmerald.copy(alpha = 0.85f), RoundedCornerShape(50))
                                .clickable { showAllExpanded = !showAllExpanded }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                .testTag("showcase_toggle_all_btn"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = if (showAllExpanded) {
                                    if (isHindi) "स्लाइड" else "Auto"
                                } else {
                                    if (isHindi) "सभी 12" else "All 12"
                                },
                                color = HybridEmerald,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 10.5.sp
                            )
                            Icon(
                                imageVector = if (showAllExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (showAllExpanded) "Collapse features" else "Expand all features",
                                tint = HybridEmerald,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (isHindi) "ऑल-इन-वन प्रो मीडिया, शेयर व पार्टी स्टूडियो" else "All-in-One Pro Media, Share & Party Studio",
                        color = HybridCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (showAllExpanded) {
                // Full 12-Feature Grid (6 crisp rows x 2 columns)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    allFeatures.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { feature ->
                                ShowcaseMiniTile(
                                    feature = feature,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            } else {
                // Smooth "Thoda-Thoda Karke" Rotating 2x2 Spotlight Pages (shows 4 crisp functions at a time)
                AnimatedContent(
                    targetState = activePage.coerceIn(0, pages.lastIndex),
                    transitionSpec = {
                        (fadeIn(animationSpec = tween(360)) + slideInHorizontally(animationSpec = tween(360)) { it / 8 })
                            .togetherWith(fadeOut(animationSpec = tween(240)) + slideOutHorizontally(animationSpec = tween(240)) { -it / 8 })
                    },
                    label = "hybrid_showcase_pages"
                ) { pageIdx ->
                    val pageItems = pages[pageIdx]
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pageItems.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { feature ->
                                    ShowcaseMiniTile(
                                        feature = feature,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                // Category Indicator + Interactive Page Dots (Tap any dot to switch immediately)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${activePage + 1}/${pages.size} • ${pageLabels.getOrElse(activePage) { "" }}",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        pages.indices.forEach { idx ->
                            val isSelected = idx == activePage
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .height(7.dp)
                                    .width(if (isSelected) 22.dp else 7.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (isSelected) HybridEmerald else Color.White.copy(alpha = 0.28f)
                                    )
                                    .clickable { activePage = idx }
                                    .testTag("showcase_page_dot_$idx")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShowcaseMiniTile(
    feature: ShowcaseFeatureItem,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(feature.tint.copy(alpha = 0.12f))
            .border(1.dp, feature.tint.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
            .clickable(onClick = feature.onClick)
            .padding(horizontal = 9.dp, vertical = 8.dp)
            .testTag(feature.testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(feature.tint.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = feature.icon,
                contentDescription = feature.title,
                tint = feature.tint,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = feature.title,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = feature.subtitle,
                color = Color.White.copy(alpha = 0.72f),
                fontWeight = FontWeight.Medium,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

