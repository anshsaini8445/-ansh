package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.model.MediaItem
import com.example.helpers.*
import com.example.ui.components.LiquidGlassBox
import com.example.ui.components.LiquidGlassIconOrb
import com.example.ui.components.VideoPlayerView
import com.example.ui.pdf.PdfReaderScreen
import com.example.ui.screens.*
import com.example.ui.share.ShareKaroTransferScreen
import com.example.ui.theme.*
import com.example.viewmodel.PlayerViewModel
import kotlinx.coroutines.launch

enum class ActiveScreen {
    MainTabs,
    MusicPlayer,
    VideoPlayer,
    Equalizer,
    PrivateFolder,
    CleanerHub,
    TurboShare,
    Mp3Converter,
    StatusSaver,
    Playlists,
    History,
    PdfReader,
    SyncMusicParty,
    NotificationStudio
}

enum class MainBottomTab(val label: String) {
    VIDEO("Video"),
    MUSIC("Music"),
    SEARCH("Search"),
    ME("Me")
}

class MainActivity : ComponentActivity() {

    private val viewModel: PlayerViewModel by lazy {
        androidx.lifecycle.ViewModelProvider(
            com.example.viewmodel.HybridProcessViewModelStore,
            androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.getInstance(application)
        )[PlayerViewModel::class.java]
    }
    private data class NotificationLaunchTarget(
        val nonce: Long,
        val isBgVideo: Boolean,
        val mediaPath: String
    )

    private var shouldAutoEnterPipOnLeave: Boolean = false
    private val pendingNotificationTarget = mutableStateOf<NotificationLaunchTarget?>(null)

    private val permissionsLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.loadMedia()
    }

    private fun handleNotificationLaunchIntent(launchIntent: android.content.Intent?) {
        if (launchIntent == null) return
        val fromNotification = launchIntent.getBooleanExtra(
            MediaNotificationHelper.EXTRA_OPEN_FROM_NOTIFICATION,
            false
        )
        if (!fromNotification) return
        val isBgVideo = launchIntent.getBooleanExtra(
            MediaNotificationHelper.EXTRA_OPEN_IS_BG_VIDEO,
            false
        )
        val mediaPath = launchIntent.getStringExtra(
            MediaNotificationHelper.EXTRA_OPEN_MEDIA_PATH
        ).orEmpty()
        // Clear flag so configuration changes never replay an old notification tap
        launchIntent.removeExtra(MediaNotificationHelper.EXTRA_OPEN_FROM_NOTIFICATION)
        pendingNotificationTarget.value = NotificationLaunchTarget(
            nonce = System.nanoTime(),
            isBgVideo = isBgVideo,
            mediaPath = mediaPath
        )
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationLaunchIntent(intent)
    }

    private fun isSystemAutoRotateEnabled(): Boolean {
        return try {
            android.provider.Settings.System.getInt(
                contentResolver,
                android.provider.Settings.System.ACCELEROMETER_ROTATION,
                0
            ) == 1
        } catch (_: Throwable) {
            false
        }
    }

    private fun syncOrientationWithSystemSetting(@Suppress("UNUSED_PARAMETER") isVideoPlayerActive: Boolean) {
        try {
            val targetOrientation = if (isSystemAutoRotateEnabled()) {
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            } else {
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            if (requestedOrientation != targetOrientation) {
                requestedOrientation = targetOrientation
            }
        } catch (_: Throwable) {
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            com.example.helpers.HybridPerformanceGuard.init(applicationContext)
            com.example.ui.components.AlbumArtBitmapCache.configureForDevice(applicationContext)
        } catch (_: Throwable) {
        }
        handleNotificationLaunchIntent(intent)
        syncOrientationWithSystemSetting(isVideoPlayerActive = false)
        try {
            enableEdgeToEdge(
                statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.BLACK)
            )
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.BLACK
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        } else {
                            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                }
            }
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        } catch (_: Throwable) {
        }
        try {
            MediaNotificationHelper.ensureChannel(this)
        } catch (_: Throwable) {
        }

        setContent {
            val activeTheme by viewModel.activeTheme.collectAsState()
            val simpleModeEnabled by viewModel.simpleModeEnabled.collectAsState()
            val simpleModeStyle by viewModel.simpleModeStyle.collectAsState()
            val simpleHideMascot by viewModel.simpleHideMascot.collectAsState()
            val selectedLanguage by viewModel.selectedLanguage.collectAsState()
            val isHindi = remember(selectedLanguage) {
                com.example.ui.i18n.WorldLanguageEngine.isHindiActive(selectedLanguage)
            }
            val scenicBackdropPreset by viewModel.scenicBackdropPreset.collectAsState()
            val customWallpaperUri by viewModel.customWallpaperUri.collectAsState()
            val companionEnabled by viewModel.companionEnabled.collectAsState()
            val companionBreed by viewModel.companionBreed.collectAsState()
            val companionSizeDp by viewModel.companionSizeDp.collectAsState()
            val penguinsOnlyMode by viewModel.penguinsOnlyMode.collectAsState()
            val companionDanceMode by viewModel.companionDanceMode.collectAsState()
            val companionAuraEffect by viewModel.companionAuraEffect.collectAsState()
            val companionAutoWalk by viewModel.companionAutoWalk.collectAsState()
            val companionAnimSpeed by viewModel.companionAnimSpeed.collectAsState()
            val mascotInVideoPlayerEnabled by viewModel.mascotInVideoPlayerEnabled.collectAsState()
            val mascotShakeSpinNonce by viewModel.mascotShakeSpinNonce.collectAsState()
            val isMusicPlaying by viewModel.isPlaying.collectAsState()
            val nowPlaying by viewModel.nowPlaying.collectAsState()
            val videos by viewModel.videoItems.collectAsState()
            val music by viewModel.musicItems.collectAsState()
            val allMedia by viewModel.allMediaItems.collectAsState()
            val history by viewModel.historyItems.collectAsState()
            val globalFlagSecure by viewModel.globalFlagSecure.collectAsState()

            LaunchedEffect(globalFlagSecure) {
                try {
                    if (globalFlagSecure) {
                        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                    }
                } catch (_: Exception) {
                }
            }

            MyApplicationTheme(themeName = activeTheme) {
                val accentColor = MaterialTheme.colorScheme.primary
                val coroutineScope = rememberCoroutineScope()

                val navigationStack = remember { mutableStateListOf(ActiveScreen.MainTabs) }
                val currentScreen = navigationStack.last()
                var selectedTab by remember { mutableStateOf(MainBottomTab.VIDEO) }
                var preselectedShareItem by remember { mutableStateOf<MediaItem?>(null) }

                var activeVideoItem by remember { mutableStateOf<MediaItem?>(null) }
                var activeVideoProgress by remember { mutableStateOf(0L) }
                var activeVideoSpeed by remember { mutableStateOf(1.0f) }
                var isFloatingMiniVideoActive by remember { mutableStateOf(false) }
                var isFullVideoActivelyPlaying by remember { mutableStateOf(false) }
                var isMiniVideoActivelyPlaying by remember { mutableStateOf(false) }
                var showBgVideoFullScreen by remember { mutableStateOf(false) }

                val isForegroundVideoScreen = currentScreen == ActiveScreen.VideoPlayer && activeVideoItem != null

                // Respect phone notification-panel Auto-Rotate toggle for general app screens,
                // while always allowing full sensor rotation inside the Video Player.
                LaunchedEffect(isForegroundVideoScreen) {
                    syncOrientationWithSystemSetting(isVideoPlayerActive = isForegroundVideoScreen)
                }

                DisposableEffect(isForegroundVideoScreen) {
                    val observer = object : android.database.ContentObserver(
                        android.os.Handler(android.os.Looper.getMainLooper())
                    ) {
                        override fun onChange(selfChange: Boolean) {
                            syncOrientationWithSystemSetting(isVideoPlayerActive = isForegroundVideoScreen)
                        }
                    }
                    try {
                        contentResolver.registerContentObserver(
                            android.provider.Settings.System.getUriFor(
                                android.provider.Settings.System.ACCELEROMETER_ROTATION
                            ),
                            false,
                            observer
                        )
                    } catch (_: Throwable) {
                    }
                    onDispose {
                        try {
                            contentResolver.unregisterContentObserver(observer)
                        } catch (_: Throwable) {
                        }
                    }
                }

                LaunchedEffect(currentScreen, isFloatingMiniVideoActive, activeVideoItem, isFullVideoActivelyPlaying, isMiniVideoActivelyPlaying) {
                    val videoActive = (currentScreen == ActiveScreen.VideoPlayer || isFloatingMiniVideoActive) && activeVideoItem != null
                    val activelyPlayingVideo = when {
                        isFloatingMiniVideoActive -> isMiniVideoActivelyPlaying
                        currentScreen == ActiveScreen.VideoPlayer -> isFullVideoActivelyPlaying
                        else -> false
                    }
                    viewModel.setForegroundVideoActive(videoActive)
                    shouldAutoEnterPipOnLeave = videoActive && activelyPlayingVideo
                    updateSystemPipParams(videoActive, activelyPlayingVideo)
                    if (videoActive) {
                        // Automatically pause background audio when any foreground/mini video starts playing
                        viewModel.pauseMusicForVideoPlayback()
                    }
                    try {
                        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                        controller.isAppearanceLightStatusBars = false
                        controller.isAppearanceLightNavigationBars = false
                        if (currentScreen != ActiveScreen.VideoPlayer) {
                            controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                        }
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                            window.isNavigationBarContrastEnforced = false
                        }
                        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                            @Suppress("DEPRECATION")
                            window.navigationBarColor = android.graphics.Color.BLACK
                        }
                    } catch (_: Exception) {
                    }
                }

                // If user starts a song in the Audio section while Floating Mini Video is open, auto-close Mini Video
                LaunchedEffect(isMusicPlaying) {
                    if (isMusicPlaying && isFloatingMiniVideoActive) {
                        isFloatingMiniVideoActive = false
                    }
                }

                // Direct Notification Tap Deep-Linker:
                // - Music playing -> Opens ActiveScreen.MusicPlayer directly (or Music tab if idle)
                // - Background Video Audio playing -> Opens exact Full Background Video Audio screen directly
                // - Foreground VideoPlayer already active -> Stays right on VideoPlayer
                val notifTarget = pendingNotificationTarget.value
                LaunchedEffect(notifTarget) {
                    if (notifTarget != null) {
                        pendingNotificationTarget.value = null
                        val activeTrack = viewModel.nowPlaying.value
                        val isForegroundVideoOpen =
                            navigationStack.lastOrNull() == ActiveScreen.VideoPlayer && activeVideoItem != null

                        when {
                            notifTarget.isBgVideo && isForegroundVideoOpen && activeTrack?.isVideo != true -> {
                                // Already watching this foreground video — stay right here without disruption
                            }
                            activeTrack?.isVideo == true || (notifTarget.isBgVideo && activeTrack != null) -> {
                                // Route straight to the exact Background Video Full Audio screen
                                isFloatingMiniVideoActive = false
                                isFullVideoActivelyPlaying = false
                                isMiniVideoActivelyPlaying = false
                                activeVideoItem = null
                                while (navigationStack.size > 1) {
                                    val popped = navigationStack.removeAt(navigationStack.lastIndex)
                                    if (popped == ActiveScreen.PrivateFolder) {
                                        viewModel.lockVault()
                                    }
                                }
                                selectedTab = MainBottomTab.VIDEO
                                showBgVideoFullScreen = true
                            }
                            else -> {
                                // Route straight to Music Player screen (or Music tab if no track loaded yet)
                                showBgVideoFullScreen = false
                                isFloatingMiniVideoActive = false
                                isFullVideoActivelyPlaying = false
                                isMiniVideoActivelyPlaying = false
                                activeVideoItem = null
                                while (navigationStack.size > 1) {
                                    val popped = navigationStack.removeAt(navigationStack.lastIndex)
                                    if (popped == ActiveScreen.PrivateFolder) {
                                        viewModel.lockVault()
                                    }
                                }
                                selectedTab = MainBottomTab.MUSIC
                                if (activeTrack != null) {
                                    navigationStack.add(ActiveScreen.MusicPlayer)
                                }
                            }
                        }
                    }
                }

                val watchedVideoIds = remember(history) {
                    history.map { it.first.id }.toSet()
                }

                // System Back Button Handler
                BackHandler(enabled = showBgVideoFullScreen || navigationStack.size > 1 || selectedTab != MainBottomTab.VIDEO) {
                    if (showBgVideoFullScreen) {
                        showBgVideoFullScreen = false
                    } else if (navigationStack.size > 1) {
                        val popped = navigationStack.last()
                        if (popped == ActiveScreen.PrivateFolder) {
                            viewModel.lockVault()
                        }
                        if (popped == ActiveScreen.TurboShare) {
                            preselectedShareItem = null
                        }
                        if (popped == ActiveScreen.VideoPlayer) {
                            activeVideoItem = null
                            isFloatingMiniVideoActive = false
                            isFullVideoActivelyPlaying = false
                            isMiniVideoActivelyPlaying = false
                            activeVideoSpeed = 1.0f
                        }
                        navigationStack.removeAt(navigationStack.lastIndex)
                    } else if (selectedTab != MainBottomTab.VIDEO) {
                        selectedTab = MainBottomTab.VIDEO
                    }
                }

                // Direct instant launch into main app without artificial splash delay or duplicate popups

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isPipMicroWindow = maxHeight < 215.dp || maxWidth < 230.dp
                    val isCompactSplitScreen = !isPipMicroWindow && maxHeight < 430.dp

                    if (currentScreen == ActiveScreen.VideoPlayer) {
                        // Zero GPU/OLED overdraw during movie playback: pure black canvas behind fullscreen video
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black)
                        )
                    } else if (simpleModeEnabled) {
                        // Simple Mode Clean Flat Backdrop + Optional Custom User Background Photo
                        val simpleBaseBg = com.example.ui.components.SimpleModeUiState.bgColor()
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(simpleBaseBg)
                        ) {
                            if (customWallpaperUri != null) {
                                AsyncImage(
                                    model = customWallpaperUri,
                                    contentDescription = "Simple Mode Background Photo",
                                    contentScale = ContentScale.Crop,
                                    alpha = 0.44f,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(simpleBaseBg.copy(alpha = 0.50f))
                                )
                            }
                        }
                    } else {
                        // 1. Default Scenic Picture Theme Backdrop (eliminates plain black background behind songs & videos)
                        GlobalScenicThemeBackdrop(
                            presetName = scenicBackdropPreset,
                            accentColor = accentColor,
                            modifier = Modifier.fillMaxSize()
                        )

                        // 2. Permanent Custom Phone Gallery Wallpaper Overlay across all screens (Video, Audio, Search, Me)
                        if (customWallpaperUri != null) {
                            AsyncImage(
                                model = customWallpaperUri,
                                contentDescription = "Custom Wallpaper",
                                contentScale = ContentScale.Crop,
                                alpha = 0.56f,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    AnimatedContent(
                        targetState = currentScreen,
                        transitionSpec = {
                            (fadeIn(animationSpec = tween(durationMillis = 140)) +
                                slideInVertically(animationSpec = tween(durationMillis = 140)) { it / 28 })
                                .togetherWith(fadeOut(animationSpec = tween(durationMillis = 100)))
                        },
                        contentKey = { it.name },
                        label = "hybrid_screen_router"
                    ) { screen ->
                        when (screen) {
                            ActiveScreen.MainTabs -> {
                                Scaffold(
                                    containerColor = Color.Transparent,
                                    contentWindowInsets = WindowInsets.safeDrawing,
                                    bottomBar = {
                                        if (!isPipMicroWindow) {
                                            val liveSyncRole by com.example.helpers.HybridSyncMusicEngine.role.collectAsState()
                                            val liveSyncGuests by com.example.helpers.HybridSyncMusicEngine.connectedGuests.collectAsState()
                                            val liveSyncRtt by com.example.helpers.HybridSyncMusicEngine.guestRttMs.collectAsState()
                                            val liveSyncReconnecting by com.example.helpers.HybridSyncMusicEngine.isReconnecting.collectAsState()
                                            val isHindiBar = remember(selectedLanguage) {
                                                com.example.ui.i18n.WorldLanguageEngine.isHindiActive(selectedLanguage)
                                            }
                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                // Persistent Live Sync Party Bar when active (Host or Guest) so users can return in 1 tap!
                                                if (liveSyncRole != com.example.helpers.SyncPartyRole.IDLE) {
                                                    val barAccent = when {
                                                        liveSyncReconnecting -> HybridGold
                                                        liveSyncRole == com.example.helpers.SyncPartyRole.HOST -> HybridEmerald
                                                        else -> HybridCyan
                                                    }
                                                    val barLabel = when {
                                                        liveSyncReconnecting -> if (isHindiBar) "सिंक पार्टी री-कनेक्ट हो रही है..." else "Sync Party Reconnecting..."
                                                        liveSyncRole == com.example.helpers.SyncPartyRole.HOST ->
                                                            if (isHindiBar) "लाइव होस्ट • ${liveSyncGuests.size}/5 फ़ोन जुड़े • खोलें"
                                                            else "PARTY HOST LIVE • ${liveSyncGuests.size}/5 Phones • Tap to Open"
                                                        else ->
                                                            if (isHindiBar) "लाइव सिंक • ${liveSyncRtt}ms • पार्टी खोलें"
                                                            else "SYNCED LIVE • ${liveSyncRtt}ms • Tap to Open Party"
                                                    }
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 12.dp, vertical = 4.dp)
                                                            .clip(RoundedCornerShape(14.dp))
                                                            .background(
                                                                if (simpleModeEnabled) com.example.ui.components.SimpleModeUiState.surfaceColor()
                                                                else Color(0xFF0A1926).copy(alpha = 0.94f)
                                                            )
                                                            .border(1.dp, barAccent.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                                                            .clickable { navigationStack.add(ActiveScreen.SyncMusicParty) }
                                                            .padding(horizontal = 12.dp, vertical = 7.dp)
                                                            .testTag("main_live_sync_banner"),
                                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        Row(
                                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            modifier = Modifier.weight(1f)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.SpeakerGroup,
                                                                contentDescription = null,
                                                                tint = barAccent,
                                                                modifier = Modifier.size(17.dp)
                                                            )
                                                            Text(
                                                                text = barLabel,
                                                                color = Color.White,
                                                                fontWeight = FontWeight.ExtraBold,
                                                                fontSize = 11.5.sp,
                                                                maxLines = 1,
                                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                                            )
                                                        }
                                                        Icon(
                                                            imageVector = Icons.Default.ChevronRight,
                                                            contentDescription = "Open Sync Party",
                                                            tint = barAccent,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            if (simpleModeEnabled) {
                                                // Classic PLAYit / MX Player Full-Width Flat Docked Bottom Navigation Bar
                                                val simpleAccent = com.example.ui.components.SimpleModeUiState.accentColor()
                                                val simpleMuted = com.example.ui.components.SimpleModeUiState.secondaryTextColor()
                                                val isHindiNav = remember(selectedLanguage) {
                                                    com.example.ui.i18n.WorldLanguageEngine.isHindiActive(selectedLanguage)
                                                }
                                                Surface(
                                                    color = com.example.ui.components.SimpleModeUiState.navBarColor(),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Column(modifier = Modifier.fillMaxWidth()) {
                                                        HorizontalDivider(
                                                            thickness = 0.7.dp,
                                                            color = com.example.ui.components.SimpleModeUiState.dividerColor()
                                                        )
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .navigationBarsPadding()
                                                                .height(if (isCompactSplitScreen) 50.dp else 60.dp)
                                                                .padding(horizontal = 4.dp),
                                                            horizontalArrangement = Arrangement.SpaceAround,
                                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                                        ) {
                                                            MainBottomTab.entries.forEach { tab ->
                                                                val selected = selectedTab == tab
                                                                val icon = when (tab) {
                                                                    MainBottomTab.VIDEO -> if (selected) Icons.Filled.VideoLibrary else Icons.Outlined.VideoLibrary
                                                                    MainBottomTab.MUSIC -> if (selected) Icons.Filled.MusicNote else Icons.Outlined.MusicNote
                                                                    MainBottomTab.SEARCH -> if (selected) Icons.Filled.Search else Icons.Outlined.Search
                                                                    MainBottomTab.ME -> if (selected) Icons.Filled.Person else Icons.Outlined.Person
                                                                }
                                                                val tabTitle = when (tab) {
                                                                    MainBottomTab.VIDEO -> if (isHindiNav) "वीडियो" else "Video"
                                                                    MainBottomTab.MUSIC -> if (isHindiNav) "म्यूज़िक" else "Music"
                                                                    MainBottomTab.SEARCH -> if (isHindiNav) "खोजें" else "Search"
                                                                    MainBottomTab.ME -> if (isHindiNav) "मी" else "Me"
                                                                }
                                                                Column(
                                                                    modifier = Modifier
                                                                        .weight(1f)
                                                                        .fillMaxHeight()
                                                                        .clickable { selectedTab = tab }
                                                                        .testTag("nav_tab_${tab.name.lowercase()}"),
                                                                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                                                    verticalArrangement = Arrangement.Center
                                                                ) {
                                                                    Icon(
                                                                        imageVector = icon,
                                                                        contentDescription = tab.label,
                                                                        tint = if (selected) simpleAccent else simpleMuted,
                                                                        modifier = Modifier.size(if (isCompactSplitScreen) 20.dp else 23.dp)
                                                                    )
                                                                    Spacer(modifier = Modifier.height(2.dp))
                                                                    Text(
                                                                        text = tabTitle,
                                                                        color = if (selected) simpleAccent else simpleMuted,
                                                                        fontSize = 11.sp,
                                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                                        maxLines = 1
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .navigationBarsPadding()
                                                        .padding(
                                                            horizontal = if (isCompactSplitScreen) 10.dp else 16.dp,
                                                            vertical = if (isCompactSplitScreen) 3.dp else 8.dp
                                                        )
                                                ) {
                                                    LiquidGlassBox(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        cornerRadius = if (isCompactSplitScreen) 22.dp else 28.dp,
                                                        tintColor = accentColor,
                                                        glassAlpha = 0.24f
                                                    ) {
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(
                                                                    horizontal = 10.dp,
                                                                    vertical = if (isCompactSplitScreen) 4.dp else 7.dp
                                                                ),
                                                            horizontalArrangement = Arrangement.SpaceEvenly,
                                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                                        ) {
                                                            MainBottomTab.entries.forEach { tab ->
                                                                val selected = selectedTab == tab
                                                                val tabTint = when (tab) {
                                                                    MainBottomTab.VIDEO -> Color(0xFF00E676)
                                                                    MainBottomTab.MUSIC -> Color(0xFF00E5FF)
                                                                    MainBottomTab.SEARCH -> Color(0xFFFFD54F)
                                                                    MainBottomTab.ME -> Color(0xFFFF4081)
                                                                }
                                                                val icon = when (tab) {
                                                                    MainBottomTab.VIDEO -> if (selected) Icons.Filled.VideoLibrary else Icons.Outlined.VideoLibrary
                                                                    MainBottomTab.MUSIC -> if (selected) Icons.Filled.GraphicEq else Icons.Outlined.MusicNote
                                                                    MainBottomTab.SEARCH -> if (selected) Icons.AutoMirrored.Filled.ManageSearch else Icons.Outlined.Search
                                                                    MainBottomTab.ME -> if (selected) Icons.Filled.AutoAwesomeMosaic else Icons.Outlined.DashboardCustomize
                                                                }
                                                                LiquidGlassBox(
                                                                    modifier = Modifier
                                                                        .weight(1f)
                                                                        .padding(horizontal = 5.dp)
                                                                        .testTag("nav_tab_${tab.name.lowercase()}"),
                                                                    cornerRadius = if (isCompactSplitScreen) 16.dp else 22.dp,
                                                                    tintColor = if (selected) tabTint else Color.White,
                                                                    glassAlpha = if (selected) 0.34f else 0.06f,
                                                                    isActive = false,
                                                                    onClick = { selectedTab = tab }
                                                                ) {
                                                                    Column(
                                                                        modifier = Modifier
                                                                            .fillMaxWidth()
                                                                            .padding(vertical = if (isCompactSplitScreen) 5.dp else 9.dp),
                                                                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                                                                    ) {
                                                                        Icon(
                                                                            imageVector = icon,
                                                                            contentDescription = tab.label,
                                                                            tint = if (selected) tabTint else Color.White.copy(alpha = 0.72f),
                                                                            modifier = Modifier.size(
                                                                                if (isCompactSplitScreen) {
                                                                                    if (selected) 20.dp else 18.dp
                                                                                } else {
                                                                                    if (selected) 25.dp else 22.dp
                                                                                }
                                                                            )
                                                                        )
                                                                        Spacer(modifier = Modifier.height(if (isCompactSplitScreen) 2.dp else 4.dp))
                                                                        Box(
                                                                            modifier = Modifier
                                                                                .width(if (selected) 22.dp else 6.dp)
                                                                                .height(3.dp)
                                                                                .clip(RoundedCornerShape(50))
                                                                                .background(
                                                                                    if (selected) tabTint else Color.White.copy(alpha = 0.22f)
                                                                                )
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
                                    }
                                ) { innerPadding ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(innerPadding)
                                    ) {
                                        when (selectedTab) {
                                            MainBottomTab.VIDEO -> {
                                                VideoSectionScreen(
                                                    viewModel = viewModel,
                                                    onPlayVideo = { video ->
                                                        viewModel.pauseMusicForVideoPlayback()
                                                        isFloatingMiniVideoActive = false
                                                        activeVideoItem = video
                                                        activeVideoProgress = 0L
                                                        coroutineScope.launch {
                                                            val savedPos = viewModel.getVideoProgress(video.id)
                                                            activeVideoProgress = savedPos
                                                            // Immediately record in History so this video is FIRST (index 0)
                                                            viewModel.saveVideoProgress(video.id, savedPos.coerceAtLeast(1000L))
                                                            navigationStack.add(ActiveScreen.VideoPlayer)
                                                        }
                                                    },
                                                    onOpenCleanerHub = {
                                                        navigationStack.add(ActiveScreen.CleanerHub)
                                                    },
                                                    onOpenTurboShare = {
                                                        preselectedShareItem = null
                                                        navigationStack.add(ActiveScreen.TurboShare)
                                                    },
                                                    onHybridShareItem = { item ->
                                                        preselectedShareItem = item
                                                        navigationStack.add(ActiveScreen.TurboShare)
                                                    },
                                                    onOpenPdfReader = {
                                                        navigationStack.add(ActiveScreen.PdfReader)
                                                    }
                                                )
                                            }
                                            MainBottomTab.MUSIC -> {
                                                AudioLibraryScreen(
                                                    viewModel = viewModel,
                                                    onOpenStudioPlayer = {
                                                        navigationStack.add(ActiveScreen.MusicPlayer)
                                                    },
                                                    onOpenEqualizer = {
                                                        navigationStack.add(ActiveScreen.Equalizer)
                                                    },
                                                    onOpenTurboShare = {
                                                        preselectedShareItem = null
                                                        navigationStack.add(ActiveScreen.TurboShare)
                                                    },
                                                    onOpenSyncMusicParty = {
                                                        navigationStack.add(ActiveScreen.SyncMusicParty)
                                                    },
                                                    onHybridShareItem = { item ->
                                                        preselectedShareItem = item
                                                        navigationStack.add(ActiveScreen.TurboShare)
                                                    }
                                                )
                                            }
                                            MainBottomTab.SEARCH -> {
                                                SmartSearchScreen(
                                                    viewModel = viewModel,
                                                    onPlayVideo = { video ->
                                                        viewModel.pauseMusicForVideoPlayback()
                                                        isFloatingMiniVideoActive = false
                                                        activeVideoItem = video
                                                        activeVideoSpeed = 1.0f
                                                        activeVideoProgress = 0L
                                                        coroutineScope.launch {
                                                            val savedPos = viewModel.getVideoProgress(video.id)
                                                            activeVideoProgress = savedPos
                                                            viewModel.saveVideoProgress(video.id, savedPos.coerceAtLeast(1000L))
                                                            navigationStack.add(ActiveScreen.VideoPlayer)
                                                        }
                                                    },
                                                    onPlayMusic = { track ->
                                                        isFloatingMiniVideoActive = false
                                                        viewModel.playMusic(track)
                                                        navigationStack.add(ActiveScreen.MusicPlayer)
                                                    },
                                                    onOpenHybridShare = { item ->
                                                        preselectedShareItem = item
                                                        navigationStack.add(ActiveScreen.TurboShare)
                                                    }
                                                )
                                            }
                                            MainBottomTab.ME -> {
                                                MeToolkitScreen(
                                                    viewModel = viewModel,
                                                    onOpenPrivacyVault = {
                                                        navigationStack.add(ActiveScreen.PrivateFolder)
                                                    },
                                                    onOpenTurboShare = {
                                                        preselectedShareItem = null
                                                        navigationStack.add(ActiveScreen.TurboShare)
                                                    },
                                                    onOpenSyncMusicParty = {
                                                        navigationStack.add(ActiveScreen.SyncMusicParty)
                                                    },
                                                    onOpenNotificationStudio = {
                                                        navigationStack.add(ActiveScreen.NotificationStudio)
                                                    },
                                                    onOpenMp3Converter = {
                                                        navigationStack.add(ActiveScreen.Mp3Converter)
                                                    },
                                                    onOpenStatusSaver = {
                                                        navigationStack.add(ActiveScreen.StatusSaver)
                                                    },
                                                    onOpenCleanerHub = {
                                                        navigationStack.add(ActiveScreen.CleanerHub)
                                                    },
                                                    onOpenPdfReader = {
                                                        navigationStack.add(ActiveScreen.PdfReader)
                                                    },
                                                    onPlayStreamVideo = { streamItem ->
                                                        viewModel.pauseMusicForVideoPlayback()
                                                        isFloatingMiniVideoActive = false
                                                        activeVideoItem = streamItem
                                                        activeVideoProgress = 0L
                                                        navigationStack.add(ActiveScreen.VideoPlayer)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            ActiveScreen.MusicPlayer -> {
                                MusicPlayerScreen(
                                    viewModel = viewModel,
                                    onBackClick = { navigationStack.removeAt(navigationStack.lastIndex) },
                                    onOpenEqualizer = { navigationStack.add(ActiveScreen.Equalizer) },
                                    onOpenTurboShare = { navigationStack.add(ActiveScreen.TurboShare) },
                                    onOpenSyncMusicParty = { navigationStack.add(ActiveScreen.SyncMusicParty) },
                                    accentColor = accentColor
                                )
                            }

                            ActiveScreen.VideoPlayer -> {
                                activeVideoItem?.let { video ->
                                    VideoPlayerView(
                                        videoPath = video.path,
                                        initialPositionMs = activeVideoProgress,
                                        initialSpeed = activeVideoSpeed,
                                        onProgressUpdate = { posMs ->
                                            if (kotlin.math.abs(posMs - activeVideoProgress) >= 2500L) {
                                                activeVideoProgress = posMs
                                            }
                                            viewModel.saveVideoProgress(video.id, posMs)
                                        },
                                        onBackClick = {
                                            activeVideoItem = null
                                            activeVideoSpeed = 1.0f
                                            isFloatingMiniVideoActive = false
                                            isFullVideoActivelyPlaying = false
                                            navigationStack.removeAt(navigationStack.lastIndex)
                                        },
                                        accentColor = accentColor,
                                        videoTitle = video.cleanTitle,
                                        allVideos = videos,
                                        onSelectVideo = { nextVid ->
                                            activeVideoItem = nextVid
                                            activeVideoProgress = 0L
                                        },
                                        onBackgroundAudioPlay = {
                                            viewModel.playVideoInBackground(video, activeVideoProgress, 1.0f)
                                            activeVideoItem = null
                                            isFloatingMiniVideoActive = false
                                            isFullVideoActivelyPlaying = false
                                            showBgVideoFullScreen = true
                                            navigationStack.removeAt(navigationStack.lastIndex)
                                        },
                                        onBackgroundAudioPlayWithPosition = { currentPosMs, currentSpeed ->
                                            activeVideoProgress = currentPosMs
                                            viewModel.playVideoInBackground(video, currentPosMs, currentSpeed)
                                            activeVideoItem = null
                                            isFloatingMiniVideoActive = false
                                            isFullVideoActivelyPlaying = false
                                            showBgVideoFullScreen = true
                                            navigationStack.removeAt(navigationStack.lastIndex)
                                        },
                                        onMinimizeToFloatingMiniPlayer = { currentPosMs ->
                                            activeVideoProgress = currentPosMs
                                            viewModel.saveVideoProgress(video.id, currentPosMs)
                                            isFullVideoActivelyPlaying = false
                                            isFloatingMiniVideoActive = true
                                            if (navigationStack.size > 1) {
                                                navigationStack.removeAt(navigationStack.lastIndex)
                                            }
                                        },
                                        onLockInVault = {
                                            viewModel.toggleVaultLock(video)
                                            activeVideoItem = null
                                            activeVideoSpeed = 1.0f
                                            isFloatingMiniVideoActive = false
                                            isFullVideoActivelyPlaying = false
                                            navigationStack.removeAt(navigationStack.lastIndex)
                                        },
                                        onPlayingStateChanged = { isPlayingNow ->
                                            isFullVideoActivelyPlaying = isPlayingNow
                                        },
                                        onBufferingStateChanged = { bufferingNow ->
                                            viewModel.reportPlaybackBuffering(bufferingNow, isFullVideoActivelyPlaying)
                                        },
                                        onSpeedChanged = { newSpeed ->
                                            activeVideoSpeed = newSpeed
                                        },
                                        onPlaybackError = { errorMsg ->
                                            viewModel.reportPlaybackError(errorMsg)
                                        },
                                        showMascotOverlay = mascotInVideoPlayerEnabled,
                                        onToggleMascotOverlay = { enabledNow ->
                                            viewModel.setMascotInVideoPlayerEnabled(enabledNow)
                                        }
                                    )
                                }
                            }

                            ActiveScreen.Equalizer -> {
                                EqualizerScreen(
                                    viewModel = viewModel,
                                    onBackClick = { navigationStack.removeAt(navigationStack.lastIndex) },
                                    accentColor = accentColor
                                )
                            }

                            ActiveScreen.PrivateFolder -> {
                                PrivateFolderScreen(
                                    viewModel = viewModel,
                                    onPlayMusic = { track ->
                                        viewModel.playMusic(track)
                                        navigationStack.add(ActiveScreen.MusicPlayer)
                                    },
                                    onPlayVideo = { video ->
                                        isFloatingMiniVideoActive = false
                                        activeVideoItem = video
                                        activeVideoProgress = 0L
                                        coroutineScope.launch {
                                            activeVideoProgress = viewModel.getVideoProgress(video.id)
                                            navigationStack.add(ActiveScreen.VideoPlayer)
                                        }
                                    },
                                    onBackClick = {
                                        viewModel.lockVault()
                                        navigationStack.removeAt(navigationStack.lastIndex)
                                    },
                                    accentColor = accentColor
                                )
                            }

                            ActiveScreen.CleanerHub -> {
                                CleanJunkHubScreen(
                                    allVideos = videos,
                                    watchedVideoIds = watchedVideoIds,
                                    onMoveToTrash = { item -> viewModel.moveToRecycleBin(item) },
                                    onPlayVideo = { video ->
                                        viewModel.pauseMusicForVideoPlayback()
                                        isFloatingMiniVideoActive = false
                                        activeVideoItem = video
                                        activeVideoSpeed = 1.0f
                                        activeVideoProgress = 0L
                                        coroutineScope.launch {
                                            activeVideoProgress = viewModel.getVideoProgress(video.id)
                                            navigationStack.add(ActiveScreen.VideoPlayer)
                                        }
                                    },
                                    onBackClick = { navigationStack.removeAt(navigationStack.lastIndex) }
                                )
                            }

                            ActiveScreen.TurboShare -> {
                                ShareKaroTransferScreen(
                                    allMedia = allMedia,
                                    initialPreselectedItem = preselectedShareItem,
                                    onBackClick = {
                                        preselectedShareItem = null
                                        navigationStack.removeAt(navigationStack.lastIndex)
                                    }
                                )
                            }

                            ActiveScreen.Mp3Converter -> {
                                Mp3ConverterScreen(
                                    videos = videos,
                                    onBackClick = { navigationStack.removeAt(navigationStack.lastIndex) },
                                    onPlayExtractedAudio = { extractedTrack ->
                                        viewModel.playMusic(extractedTrack)
                                        navigationStack.add(ActiveScreen.MusicPlayer)
                                    },
                                    onAudioExtracted = {
                                        viewModel.loadMedia()
                                    }
                                )
                            }

                            ActiveScreen.StatusSaver -> {
                                StatusSaverScreen(
                                    allVideos = videos,
                                    onPlayVideo = { video ->
                                        viewModel.pauseMusicForVideoPlayback()
                                        isFloatingMiniVideoActive = false
                                        activeVideoItem = video
                                        activeVideoSpeed = 1.0f
                                        activeVideoProgress = 0L
                                        coroutineScope.launch {
                                            activeVideoProgress = viewModel.getVideoProgress(video.id)
                                            navigationStack.add(ActiveScreen.VideoPlayer)
                                        }
                                    },
                                    onBackClick = { navigationStack.removeAt(navigationStack.lastIndex) }
                                )
                            }

                            ActiveScreen.Playlists -> {
                                PlaylistsScreen(
                                    viewModel = viewModel,
                                    onPlayMusic = { track ->
                                        viewModel.playMusic(track)
                                        navigationStack.add(ActiveScreen.MusicPlayer)
                                    },
                                    onBackClick = { navigationStack.removeAt(navigationStack.lastIndex) },
                                    accentColor = accentColor
                                )
                            }

                            ActiveScreen.History -> {
                                HistoryScreen(
                                    viewModel = viewModel,
                                    onPlayMusic = { track ->
                                        viewModel.playMusic(track)
                                        navigationStack.add(ActiveScreen.MusicPlayer)
                                    },
                                    onPlayVideo = { video ->
                                        isFloatingMiniVideoActive = false
                                        activeVideoItem = video
                                        activeVideoProgress = 0L
                                        coroutineScope.launch {
                                            activeVideoProgress = viewModel.getVideoProgress(video.id)
                                            navigationStack.add(ActiveScreen.VideoPlayer)
                                        }
                                    },
                                    onBackClick = { navigationStack.removeAt(navigationStack.lastIndex) },
                                    accentColor = accentColor
                                )
                            }

                            ActiveScreen.PdfReader -> {
                                PdfReaderScreen(
                                    onBackClick = { navigationStack.removeAt(navigationStack.lastIndex) }
                                )
                            }

                            ActiveScreen.SyncMusicParty -> {
                                com.example.ui.screens.SyncMusicPartyScreen(
                                    viewModel = viewModel,
                                    onBackClick = { navigationStack.removeAt(navigationStack.lastIndex) }
                                )
                            }

                            ActiveScreen.NotificationStudio -> {
                                com.example.ui.screens.NotificationStyleStudioScreen(
                                    viewModel = viewModel,
                                    onBackClick = { navigationStack.removeAt(navigationStack.lastIndex) }
                                )
                            }
                        }
                    }

                    // --- IN-APP DRAGGABLE & RESIZABLE FLOATING MINI VIDEO PLAYER ("Chhota Karke Chalayen") ---
                    if (isFloatingMiniVideoActive && currentScreen != ActiveScreen.VideoPlayer) {
                        activeVideoItem?.let { floatingVid ->
                            HybridFloatingMiniVideoWindow(
                                video = floatingVid,
                                initialPositionMs = activeVideoProgress,
                                playbackSpeed = activeVideoSpeed,
                                accentColor = accentColor,
                                onProgressUpdate = { posMs ->
                                    activeVideoProgress = posMs
                                    viewModel.saveVideoProgress(floatingVid.id, posMs)
                                },
                                onExpandToFullScreen = { latestPosMs ->
                                    activeVideoProgress = latestPosMs
                                    isFloatingMiniVideoActive = false
                                    isMiniVideoActivelyPlaying = false
                                    if (navigationStack.lastOrNull() != ActiveScreen.VideoPlayer) {
                                        navigationStack.add(ActiveScreen.VideoPlayer)
                                    }
                                },
                                onEnterSystemPip = { latestPosMs ->
                                    activeVideoProgress = latestPosMs
                                    isFloatingMiniVideoActive = false
                                    isMiniVideoActivelyPlaying = false
                                    if (navigationStack.lastOrNull() != ActiveScreen.VideoPlayer) {
                                        navigationStack.add(ActiveScreen.VideoPlayer)
                                    }
                                    enterSystemPipSafely()
                                },
                                onCloseMiniPlayer = { latestPosMs ->
                                    viewModel.saveVideoProgress(floatingVid.id, latestPosMs)
                                    isFloatingMiniVideoActive = false
                                    isMiniVideoActivelyPlaying = false
                                    activeVideoItem = null
                                },
                                onPlayingStateChanged = { isMiniPlayingNow ->
                                    isMiniVideoActivelyPlaying = isMiniPlayingNow
                                }
                            )
                        }
                    }

                    // --- FLOATING BACKGROUND VIDEO AUDIO DOCK + UPWARD QUEUE + 8-FEATURE MENU + FULL AUDIO SCREEN ---
                    val bgVideoPlayingItem = nowPlaying?.takeIf { it.isVideo }
                    var showBgVideoQueueSheet by remember { mutableStateOf(false) }
                    var showBgVideoMoreMenu by remember { mutableStateOf(false) }
                    var isConvertingBgVideoMp3 by remember { mutableStateOf(false) }

                    LaunchedEffect(bgVideoPlayingItem) {
                        if (bgVideoPlayingItem == null) {
                            showBgVideoQueueSheet = false
                            showBgVideoMoreMenu = false
                            showBgVideoFullScreen = false
                        }
                    }

                    if (bgVideoPlayingItem != null && currentScreen == ActiveScreen.MainTabs && !isFloatingMiniVideoActive && !isPipMicroWindow) {
                        val bgSpeed by viewModel.playbackSpeed.collectAsState()
                        val bgBoost200 by viewModel.is200BoostEnabled.collectAsState()
                        val bgShuffle by viewModel.isShuffleMode.collectAsState()
                        val bgRepeat by viewModel.repeatMode.collectAsState()
                        val bgSleepMin by viewModel.sleepTimerMinutes.collectAsState()

                        fun returnToVideoPlayerNow() {
                            val resumePos = viewModel.playbackPosition.value.coerceAtLeast(0L)
                            activeVideoSpeed = bgSpeed
                            showBgVideoFullScreen = false
                            showBgVideoQueueSheet = false
                            showBgVideoMoreMenu = false
                            viewModel.dismissBackgroundVideoAudio()
                            activeVideoItem = bgVideoPlayingItem
                            activeVideoProgress = resumePos
                            navigationStack.add(ActiveScreen.VideoPlayer)
                        }

                        fun convertPlayingVideoToMp3Now() {
                            if (isConvertingBgVideoMp3) return
                            isConvertingBgVideoMp3 = true
                            android.widget.Toast.makeText(
                                this@MainActivity,
                                if (isHindi) "🎵 MP3 में बदला जा रहा है: ${bgVideoPlayingItem.cleanTitle}..." else "🎵 Converting to MP3: ${bgVideoPlayingItem.cleanTitle}...",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                            coroutineScope.launch {
                                val res = Mp3ConverterHelper.extractAudioDetailed(
                                    context = this@MainActivity,
                                    video = bgVideoPlayingItem,
                                    formatPreset = "MP3 320kbps"
                                )
                                isConvertingBgVideoMp3 = false
                                if (res.success) {
                                    viewModel.loadMedia()
                                    android.widget.Toast.makeText(
                                        this@MainActivity,
                                        if (isHindi) "✅ ऑडियो तैयार हो गया: ${res.fileName} (Music सेक्शन में सेव)" else "✅ Audio Ready: ${res.fileName} (Saved to Music Library)",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                } else {
                                    android.widget.Toast.makeText(
                                        this@MainActivity,
                                        res.errorMessage ?: if (isHindi) "इस वीडियो का ऑडियो बदला नहीं जा सका" else "Could not extract audio from this video",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }

                        val liveBgPosMs by viewModel.playbackPosition.collectAsState()
                        val safeTotalDur = bgVideoPlayingItem.duration.coerceAtLeast(1L)
                        val liveBgFraction = (liveBgPosMs.toFloat() / safeTotalDur.toFloat()).coerceIn(0f, 1f)

                        // 1. Redesigned Sleek Cinema Background Audio Floating Dock on Main Screen
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 10.dp, vertical = 84.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            Color(0xF808111F),
                                            Color(0xF80E1F34),
                                            Color(0xF8091524)
                                        )
                                    )
                                )
                                .border(
                                    1.4.dp,
                                    Brush.horizontalGradient(
                                        listOf(HybridEmerald, HybridCyan, Color(0xFFE040FB))
                                    ),
                                    RoundedCornerShape(24.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Top Row: Real Video Thumbnail + Live Badge + Title & Time + Transport + Close
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(1.2.dp, HybridEmerald, RoundedCornerShape(14.dp))
                                        .clickable { showBgVideoFullScreen = true },
                                    contentAlignment = Alignment.Center
                                ) {
                                    com.example.ui.components.GuaranteedAlbumArt(
                                        mediaPath = bgVideoPlayingItem.path,
                                        title = bgVideoPlayingItem.cleanTitle,
                                        isVideo = true,
                                        cornerRadius = 14.dp,
                                        accentColor = HybridEmerald,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xE6050B14))
                                            .border(1.dp, HybridEmerald, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Headphones,
                                            contentDescription = "Open Cinema Audio Studio",
                                            tint = HybridEmerald,
                                            modifier = Modifier.size(11.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { showBgVideoFullScreen = true }
                                ) {
                                    Text(
                                        text = bgVideoPlayingItem.cleanTitle,
                                        color = Color.White,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(HybridEmerald.copy(alpha = 0.20f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = if (isMusicPlaying) "LIVE AUDIO" else "PAUSED",
                                                color = HybridEmerald,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 8.5.sp
                                            )
                                        }
                                        Text(
                                            text = "${formatBgTimeMs(liveBgPosMs)} / ${formatBgTimeMs(safeTotalDur)} • ${bgSpeed}x",
                                            color = HybridCyan,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.5.sp,
                                            maxLines = 1
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { viewModel.onNotificationRewind10s() },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Replay10,
                                        contentDescription = "-10s",
                                        tint = HybridCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.togglePlayPause() },
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.linearGradient(listOf(HybridEmerald, HybridCyan))
                                        )
                                ) {
                                    Icon(
                                        imageVector = if (isMusicPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = "Play/Pause",
                                        tint = Color.Black,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.playNext() },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SkipNext,
                                        contentDescription = "Next",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        showBgVideoQueueSheet = false
                                        showBgVideoMoreMenu = false
                                        showBgVideoFullScreen = false
                                        viewModel.dismissBackgroundVideoAudio()
                                    },
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(Color(0x33FF5252))
                                        .testTag("bg_video_audio_close_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Close Background Video Audio",
                                        tint = Color(0xFFFF8A80),
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }

                            // Glowing Live Progress Strip
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.12f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(liveBgFraction)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(HybridEmerald, HybridCyan, Color(0xFFE040FB))
                                            )
                                        )
                                )
                            }

                            // Bottom Action Strip: 1. Back to Video, 2. Full Studio, 3. To MP3, 4. Queue, 5. 8+ Menu
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // 1. Return to Video Screen
                                Row(
                                    modifier = Modifier
                                        .weight(1.25f)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(HybridEmerald, HybridCyan)
                                            )
                                        )
                                        .clickable { returnToVideoPlayerNow() }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.OndemandVideo,
                                        contentDescription = "Back to Video",
                                        tint = Color.Black,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isHindi) "🎬 वीडियो देखें" else "🎬 Watch Video",
                                        color = Color.Black,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 10.sp,
                                        maxLines = 1
                                    )
                                }

                                // 2. Open Full Studio
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.10f))
                                        .border(1.dp, HybridCyan.copy(alpha = 0.65f), RoundedCornerShape(50))
                                        .clickable { showBgVideoFullScreen = true }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.GraphicEq,
                                        contentDescription = "Studio",
                                        tint = HybridCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = if (isHindi) "स्टूडियो" else "Studio",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 10.sp,
                                        maxLines = 1
                                    )
                                }

                                // 3. Convert to MP3
                                Row(
                                    modifier = Modifier
                                        .weight(0.95f)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0x26E040FB))
                                        .border(1.dp, Color(0xFFE040FB).copy(alpha = 0.7f), RoundedCornerShape(50))
                                        .clickable { convertPlayingVideoToMp3Now() }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AudioFile,
                                        contentDescription = "Convert to MP3",
                                        tint = Color(0xFFE040FB),
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = if (isConvertingBgVideoMp3) "MP3..." else "MP3",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 10.sp,
                                        maxLines = 1
                                    )
                                }

                                // 4. Queue
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0x26FFD54F))
                                        .border(1.dp, Color(0xFFFFD54F).copy(alpha = 0.65f), RoundedCornerShape(50))
                                        .clickable { showBgVideoQueueSheet = true }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                        contentDescription = "Playing Queue",
                                        tint = Color(0xFFFFD54F),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }

                                // 5. 8+ Features Menu
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0x26FF4081))
                                        .border(1.dp, Color(0xFFFF80AB).copy(alpha = 0.65f), RoundedCornerShape(50))
                                        .clickable { showBgVideoMoreMenu = true }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "8 Features Menu",
                                        tint = Color(0xFFFF80AB),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }

                        // 2. Redesigned Full-Screen Cinema Background Audio Studio ("Background Video Audio Lounge")
                        if (showBgVideoFullScreen) {
                            val totalDur = bgVideoPlayingItem.duration.coerceAtLeast(1L)
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color(0xFF050B16),
                                                Color(0xFF0B192E),
                                                Color(0xFF101328),
                                                Color(0xFF04070E)
                                            )
                                        )
                                    )
                                    .clickable(enabled = true) {}
                                    .systemBarsPadding()
                                    .padding(horizontal = 18.dp, vertical = 10.dp)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    // Top Header Bar
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        IconButton(
                                            onClick = { showBgVideoFullScreen = false },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.10f))
                                                .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.KeyboardArrowDown,
                                                contentDescription = "Minimize",
                                                tint = Color.White
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Headphones,
                                                    contentDescription = null,
                                                    tint = HybridEmerald,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = if (isHindi) "सिनेमा बैकग्राउंड ऑडियो स्टूडियो" else "CINEMA BACKGROUND AUDIO STUDIO",
                                                    color = HybridEmerald,
                                                    fontWeight = FontWeight.Black,
                                                    fontSize = 12.5.sp
                                                )
                                            }
                                            Text(
                                                text = "${bgVideoPlayingItem.resolution} • ${bgVideoPlayingItem.format} • ${bgVideoPlayingItem.folderName}",
                                                color = Color.White.copy(alpha = 0.68f),
                                                fontSize = 10.5.sp,
                                                maxLines = 1
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            IconButton(
                                                onClick = { showBgVideoMoreMenu = true },
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0x26FF4081))
                                                    .border(1.dp, Color(0xFFFF80AB), CircleShape)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Tune,
                                                    contentDescription = "Audio Tools",
                                                    tint = Color(0xFFFF80AB),
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    showBgVideoFullScreen = false
                                                    viewModel.dismissBackgroundVideoAudio()
                                                },
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0x33FF5252))
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "Close",
                                                    tint = Color(0xFFFF8A80)
                                                )
                                            }
                                        }
                                    }

                                    // Center Glowing Cinema Vinyl Disc Card + Live Audio Spectrum Pill
                                    Box(
                                        modifier = Modifier
                                            .size(216.dp)
                                            .clip(CircleShape)
                                            .background(
                                                Brush.radialGradient(
                                                    listOf(
                                                        HybridEmerald.copy(alpha = 0.25f),
                                                        HybridCyan.copy(alpha = 0.12f),
                                                        Color.Transparent
                                                    )
                                                )
                                            )
                                            .padding(10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(34.dp))
                                                .border(
                                                    2.2.dp,
                                                    Brush.linearGradient(
                                                        listOf(HybridEmerald, HybridCyan, Color(0xFFE040FB))
                                                    ),
                                                    RoundedCornerShape(34.dp)
                                                )
                                        ) {
                                            com.example.ui.components.GuaranteedAlbumArt(
                                                mediaPath = bgVideoPlayingItem.path,
                                                title = bgVideoPlayingItem.cleanTitle,
                                                isVideo = true,
                                                cornerRadius = 34.dp,
                                                accentColor = HybridEmerald,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(
                                                        Brush.verticalGradient(
                                                            listOf(
                                                                Color.Transparent,
                                                                Color(0x99040A14)
                                                            )
                                                        )
                                                    )
                                            )
                                            // Floating Live Audio Pill inside Artwork
                                            Row(
                                                modifier = Modifier
                                                    .align(Alignment.BottomCenter)
                                                    .padding(bottom = 10.dp)
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color(0xD907111F))
                                                    .border(1.dp, HybridEmerald.copy(alpha = 0.8f), RoundedCornerShape(50))
                                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.GraphicEq,
                                                    contentDescription = null,
                                                    tint = HybridEmerald,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Text(
                                                    text = if (isMusicPlaying) {
                                                        if (isHindi) "बैकग्राउंड ऑडियो चालू है" else "BACKGROUND AUDIO ACTIVE"
                                                    } else {
                                                        if (isHindi) "पॉज़ है" else "AUDIO PAUSED"
                                                    },
                                                    color = Color.White,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 10.sp
                                                )
                                            }
                                        }
                                    }

                                    // Title + Primary Cinema Actions + Inline Speed & Boost Strip
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = bgVideoPlayingItem.cleanTitle,
                                            color = Color.White,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 17.5.sp,
                                            maxLines = 2,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )

                                        // Primary CTA Row: Return to Video | Extract MP3
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Button(
                                                onClick = { returnToVideoPlayerNow() },
                                                colors = ButtonDefaults.buttonColors(containerColor = HybridEmerald),
                                                shape = RoundedCornerShape(16.dp),
                                                modifier = Modifier
                                                    .weight(1.15f)
                                                    .height(46.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.OndemandVideo,
                                                    contentDescription = null,
                                                    tint = Color.Black,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = if (isHindi) "🎬 वीडियो पर वापस जाएं" else "🎬 Return to Video",
                                                    color = Color.Black,
                                                    fontWeight = FontWeight.Black,
                                                    fontSize = 12.sp,
                                                    maxLines = 1
                                                )
                                            }
                                            Button(
                                                onClick = { convertPlayingVideoToMp3Now() },
                                                colors = ButtonDefaults.buttonColors(containerColor = HybridCyan),
                                                shape = RoundedCornerShape(16.dp),
                                                modifier = Modifier
                                                    .weight(0.95f)
                                                    .height(46.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.AudioFile,
                                                    contentDescription = null,
                                                    tint = Color.Black,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Text(
                                                    text = if (isConvertingBgVideoMp3) "MP3..." else if (isHindi) "MP3 सेव करें" else "Save MP3",
                                                    color = Color.Black,
                                                    fontWeight = FontWeight.Black,
                                                    fontSize = 12.sp,
                                                    maxLines = 1
                                                )
                                            }
                                        }

                                        // Direct Inline Speed + 200% Boost + Sleep Timer Quick Pills
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                                                val selectedSpd = kotlin.math.abs(bgSpeed - spd) < 0.04f
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(
                                                            if (selectedSpd) HybridCyan
                                                            else Color.White.copy(alpha = 0.09f)
                                                        )
                                                        .border(
                                                            1.dp,
                                                            if (selectedSpd) Color.White else HybridCyan.copy(alpha = 0.45f),
                                                            RoundedCornerShape(12.dp)
                                                        )
                                                        .clickable { viewModel.setPlaybackSpeed(spd) }
                                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                                ) {
                                                    Text(
                                                        text = "${spd}x",
                                                        color = if (selectedSpd) Color.Black else Color.White,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 11.sp
                                                    )
                                                }
                                            }

                                            // 200% Volume Boost Pill
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(
                                                        if (bgBoost200) Color(0xFFFFD54F)
                                                        else Color.White.copy(alpha = 0.09f)
                                                    )
                                                    .border(
                                                        1.dp,
                                                        Color(0xFFFFD54F).copy(alpha = 0.7f),
                                                        RoundedCornerShape(12.dp)
                                                    )
                                                    .clickable { viewModel.toggle200VolumeBoost() }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                            ) {
                                                Text(
                                                    text = if (bgBoost200) "🔊 200% ON" else "🔊 200% Boost",
                                                    color = if (bgBoost200) Color.Black else Color(0xFFFFD54F),
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 11.sp
                                                )
                                            }

                                            // Equalizer Direct Pill
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(Color(0x26E040FB))
                                                    .border(1.dp, Color(0xFFE040FB), RoundedCornerShape(12.dp))
                                                    .clickable {
                                                        showBgVideoFullScreen = false
                                                        navigationStack.add(ActiveScreen.Equalizer)
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                            ) {
                                                Text(
                                                    text = "🎛️ Equalizer",
                                                    color = Color.White,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                    }

                                    // Seekbar + Transport Controls + Upward Playing Queue Button
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        BgVideoSeekProgressBar(
                                            viewModel = viewModel,
                                            totalDur = totalDur
                                        )

                                        // Transport Row: Shuffle | Prev | -10s | Play/Pause | +10s | Next | Queue
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceEvenly,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(onClick = { viewModel.toggleShuffleMode() }) {
                                                Icon(
                                                    imageVector = Icons.Default.Shuffle,
                                                    contentDescription = "Shuffle",
                                                    tint = if (bgShuffle) HybridEmerald else Color.White.copy(alpha = 0.6f)
                                                )
                                            }
                                            IconButton(onClick = { viewModel.playPrevious() }) {
                                                Icon(
                                                    imageVector = Icons.Default.SkipPrevious,
                                                    contentDescription = "Previous",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(30.dp)
                                                )
                                            }
                                            IconButton(onClick = { viewModel.onNotificationRewind10s() }) {
                                                Icon(
                                                    imageVector = Icons.Default.Replay10,
                                                    contentDescription = "-10s",
                                                    tint = HybridCyan,
                                                    modifier = Modifier.size(28.dp)
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(66.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        Brush.linearGradient(listOf(HybridEmerald, HybridCyan))
                                                    )
                                                    .clickable { viewModel.togglePlayPause() },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = if (isMusicPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                    contentDescription = "Play/Pause",
                                                    tint = Color.Black,
                                                    modifier = Modifier.size(34.dp)
                                                )
                                            }
                                            IconButton(onClick = { viewModel.onNotificationFastForward10s() }) {
                                                Icon(
                                                    imageVector = Icons.Default.Forward10,
                                                    contentDescription = "+10s",
                                                    tint = HybridCyan,
                                                    modifier = Modifier.size(28.dp)
                                                )
                                            }
                                            IconButton(onClick = { viewModel.playNext() }) {
                                                Icon(
                                                    imageVector = Icons.Default.SkipNext,
                                                    contentDescription = "Next",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(30.dp)
                                                )
                                            }
                                            IconButton(onClick = { showBgVideoQueueSheet = true }) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                                    contentDescription = "Playing Queue",
                                                    tint = Color(0xFFFFD54F),
                                                    modifier = Modifier.size(26.dp)
                                                )
                                            }
                                        }

                                        // Bottom Upward Queue Pull Bar
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(Color.White.copy(alpha = 0.08f))
                                                .border(1.dp, Color(0xFFFFD54F).copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                                .clickable { showBgVideoQueueSheet = true }
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                                    contentDescription = null,
                                                    tint = Color(0xFFFFD54F),
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = if (isHindi) "प्लेइंग क्यू खोलें (${videos.size} वीडियो)" else "Open Video Audio Queue (${videos.size} Videos)",
                                                    color = Color.White,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.5.sp
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.Default.KeyboardArrowUp,
                                                contentDescription = null,
                                                tint = Color(0xFFFFD54F)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 3. Upward-Sliding Playing Queue Sheet
                        if (showBgVideoQueueSheet) {
                            AlertDialog(
                                onDismissRequest = { showBgVideoQueueSheet = false },
                                containerColor = Color(0xFF0B1522),
                                title = {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = if (isHindi) "🎶 वीडियो ऑडियो प्लेइंग क्यू (${videos.size})" else "🎶 Video Audio Playing Queue (${videos.size})",
                                            color = Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 16.sp
                                        )
                                        IconButton(onClick = { viewModel.toggleShuffleMode() }) {
                                            Icon(
                                                imageVector = Icons.Default.Shuffle,
                                                contentDescription = "Shuffle Queue",
                                                tint = if (bgShuffle) HybridEmerald else Color.White
                                            )
                                        }
                                    }
                                },
                                text = {
                                    androidx.compose.foundation.lazy.LazyColumn(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 360.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(count = videos.size, key = { idx -> videos[idx].id }) { idx ->
                                            val vid = videos[idx]
                                            val isCurrent = vid.id == bgVideoPlayingItem.id
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(
                                                        if (isCurrent) HybridEmerald.copy(alpha = 0.22f)
                                                        else Color.White.copy(alpha = 0.06f)
                                                    )
                                                    .border(
                                                        1.dp,
                                                        if (isCurrent) HybridEmerald else Color.White.copy(alpha = 0.12f),
                                                        RoundedCornerShape(12.dp)
                                                    )
                                                    .clickable {
                                                        viewModel.playVideoInBackground(vid, 0L, bgSpeed)
                                                        showBgVideoQueueSheet = false
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                com.example.ui.components.GuaranteedAlbumArt(
                                                    mediaPath = vid.path,
                                                    title = vid.cleanTitle,
                                                    isVideo = true,
                                                    cornerRadius = 8.dp,
                                                    accentColor = HybridEmerald,
                                                    modifier = Modifier.size(42.dp)
                                                )
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = vid.cleanTitle,
                                                        color = if (isCurrent) HybridEmerald else Color.White,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 13.sp,
                                                        maxLines = 1,
                                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "${vid.resolution} • ${vid.formattedSize}",
                                                        color = Color.White.copy(alpha = 0.65f),
                                                        fontSize = 11.sp
                                                    )
                                                }
                                                if (isCurrent) {
                                                    Icon(
                                                        imageVector = Icons.Default.GraphicEq,
                                                        contentDescription = null,
                                                        tint = HybridEmerald
                                                    )
                                                }
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = { showBgVideoQueueSheet = false }) {
                                        Text(
                                            text = if (isHindi) "बंद करें" else "Close",
                                            color = HybridEmerald,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            )
                        }

                        // 4. 3-Dot Menu with 8 Colourful Working Features for Background Video Audio
                        if (showBgVideoMoreMenu) {
                            AlertDialog(
                                onDismissRequest = { showBgVideoMoreMenu = false },
                                containerColor = Color(0xFF0B1522),
                                title = {
                                    Text(
                                        text = if (isHindi) "⚡ हेडफोन ऑडियो 8 प्रो फीचर्स" else "⚡ Headphone Audio 8 Pro Features",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 16.sp
                                    )
                                },
                                text = {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        val actions = listOf(
                                            Triple(
                                                if (isHindi) "1. 🎬 वापस वीडियो स्क्रीन पर जाएं" else "1. 🎬 Return to Video Player",
                                                HybridEmerald
                                            ) {
                                                showBgVideoMoreMenu = false
                                                returnToVideoPlayerNow()
                                            },
                                            Triple(
                                                if (isHindi) "2. 🎵 वीडियो को MP3 ऑडियो में बदलें" else "2. 🎵 Convert Video to MP3 Audio",
                                                HybridCyan
                                            ) {
                                                showBgVideoMoreMenu = false
                                                convertPlayingVideoToMp3Now()
                                            },
                                            Triple(
                                                if (isHindi) "3. ⚡ प्लेबैक स्पीड बदलें (${String.format("%.2fx", bgSpeed)})" else "3. ⚡ Playback Speed (${String.format("%.2fx", bgSpeed)})",
                                                Color(0xFFFFD54F)
                                            ) {
                                                val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f, 4.0f)
                                                val nextIdx = (speeds.indexOfFirst { kotlin.math.abs(it - bgSpeed) < 0.05f } + 1) % speeds.size
                                                viewModel.setPlaybackSpeed(speeds[nextIdx])
                                            },
                                            Triple(
                                                if (isHindi) "4. 🔊 200% सुपर बूस्ट (${if (bgBoost200) "चालू" else "बंद"})" else "4. 🔊 200% Super Volume Boost (${if (bgBoost200) "ON" else "OFF"})",
                                                Color(0xFFFF80AB)
                                            ) {
                                                viewModel.toggle200VolumeBoost()
                                            },
                                            Triple(
                                                if (isHindi) "5. 🎚️ 3D इक्वलाइज़र स्टूडियो खोलें" else "5. 🎚️ Open 3D Equalizer Studio",
                                                Color(0xFFB388FF)
                                            ) {
                                                showBgVideoMoreMenu = false
                                                showBgVideoFullScreen = false
                                                navigationStack.add(ActiveScreen.Equalizer)
                                            },
                                            Triple(
                                                if (isHindi) "6. ⏱️ स्लीप टाइमर (${if (bgSleepMin > 0) "${bgSleepMin}m चालू" else "बंद"})" else "6. ⏱️ Sleep Timer (${if (bgSleepMin > 0) "${bgSleepMin}m ON" else "OFF"})",
                                                Color(0xFF40C4FF)
                                            ) {
                                                val nextMin = when (bgSleepMin) {
                                                    0 -> 15
                                                    15 -> 30
                                                    30 -> 60
                                                    else -> 0
                                                }
                                                viewModel.setSleepTimer(nextMin)
                                            },
                                            Triple(
                                                if (isHindi) "7. 🔁 रिपीट / शफल मोड (${if (bgRepeat == 2) "Repeat 1" else if (bgRepeat == 1) "Repeat All" else "Order"})" else "7. 🔁 Repeat / Loop Mode (${if (bgRepeat == 2) "Repeat 1" else if (bgRepeat == 1) "Repeat All" else "Order"})",
                                                Color(0xFF69F0AE)
                                            ) {
                                                viewModel.cycleRepeatMode()
                                            },
                                            Triple(
                                                if (isHindi) "8. 🚀 हाइब्रिड शेयर (Wi-Fi Direct)" else "8. 🚀 Hybrid Share File",
                                                Color(0xFFFFAB40)
                                            ) {
                                                showBgVideoMoreMenu = false
                                                showBgVideoFullScreen = false
                                                preselectedShareItem = bgVideoPlayingItem
                                                navigationStack.add(ActiveScreen.TurboShare)
                                            }
                                        )

                                        actions.forEach { (label, tint, action) ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(tint.copy(alpha = 0.14f))
                                                    .border(1.dp, tint.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                                    .clickable { action() }
                                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = label,
                                                    color = Color.White,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp
                                                )
                                                Icon(
                                                    imageVector = Icons.Default.ChevronRight,
                                                    contentDescription = null,
                                                    tint = tint,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = { showBgVideoMoreMenu = false }) {
                                        Text(
                                            text = if (isHindi) "बंद करें" else "Close",
                                            color = HybridEmerald,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            )
                        }
                    }

                    // Dedicated solid black dock strictly inside system navigation-bar insets
                    // so 3-button system navigation stays in its own clean dark zone on ALL non-video screens (API 24-36)
                    if (currentScreen != ActiveScreen.VideoPlayer && !isPipMicroWindow) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .windowInsetsBottomHeight(WindowInsets.navigationBars)
                                .background(Color.Black)
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .fillMaxHeight()
                                .windowInsetsStartWidth(WindowInsets.navigationBars)
                                .background(Color.Black)
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .windowInsetsEndWidth(WindowInsets.navigationBars)
                                .background(Color.Black)
                        )
                    }

                    // --- REALISTIC 3D ANIMATED COMPANION OVERLAY ---
                    // Respects `simpleHideMascot` in Simple Mode and stays raised above any bottom mini-player
                    val hideMascotInSimple = simpleModeEnabled && simpleHideMascot
                    val dynamicMascotClearance = when {
                        currentScreen == ActiveScreen.MusicPlayer -> 148.dp
                        currentScreen == ActiveScreen.VideoPlayer -> 116.dp
                        bgVideoPlayingItem != null && !isFloatingMiniVideoActive -> 228.dp
                        nowPlaying != null && !nowPlaying!!.isVideo && selectedTab == MainBottomTab.MUSIC -> 192.dp
                        else -> 112.dp
                    }
                    val isAnyAudioOrVideoPlaying = isMusicPlaying ||
                        (isFloatingMiniVideoActive && isMiniVideoActivelyPlaying) ||
                        (currentScreen == ActiveScreen.VideoPlayer && activeVideoItem != null && isFullVideoActivelyPlaying)
                    val activeCompanionMediaTitle = when {
                        currentScreen == ActiveScreen.VideoPlayer && activeVideoItem != null -> activeVideoItem?.cleanTitle ?: ""
                        isFloatingMiniVideoActive && activeVideoItem != null -> activeVideoItem?.cleanTitle ?: ""
                        else -> nowPlaying?.cleanTitle ?: ""
                    }
                    val liveBeatEnergy by viewModel.beatEnergy.collectAsState()
                    val mascotStateSnapshot by viewModel.mascotState.collectAsState()
                    LaunchedEffect(isAnyAudioOrVideoPlaying) {
                        viewModel.dispatchMascotPlaybackEvent(
                            com.example.helpers.MascotPlaybackEvent.SyncPlaybackFlag(isAnyAudioOrVideoPlaying)
                        )
                    }
                    val allowMascotOnScreen = currentScreen == ActiveScreen.MainTabs ||
                        currentScreen == ActiveScreen.MusicPlayer ||
                        (currentScreen == ActiveScreen.VideoPlayer && mascotInVideoPlayerEnabled)
                    if (allowMascotOnScreen && !isPipMicroWindow && !hideMascotInSimple) {
                        RealisticCompanionOverlay(
                            enabled = companionEnabled && !hideMascotInSimple,
                            breedName = companionBreed,
                            isMusicPlaying = isAnyAudioOrVideoPlaying,
                            nowPlayingTitle = activeCompanionMediaTitle,
                            penguinsOnlyMode = penguinsOnlyMode,
                            mascotSizeDp = companionSizeDp.dp,
                            bottomClearanceDp = dynamicMascotClearance,
                            danceModeId = companionDanceMode,
                            auraEffectId = companionAuraEffect,
                            autoWalkEnabled = companionAutoWalk,
                            animSpeedMultiplier = companionAnimSpeed,
                            beatEnergy = liveBeatEnergy,
                            tiltGravityEnabled = (currentScreen != ActiveScreen.VideoPlayer),
                            shakeSpinTriggerNonce = mascotShakeSpinNonce,
                            mascotStateSnapshot = mascotStateSnapshot,
                            onMascotStateEvent = { viewModel.dispatchMascotPlaybackEvent(it) },
                            onQuickPlayTrigger = {
                                if (currentScreen == ActiveScreen.VideoPlayer) {
                                    MediaNotificationHelper.getControlDelegate()?.onNotificationPlayPause()
                                } else if (nowPlaying != null) {
                                    viewModel.togglePlayPause()
                                } else {
                                    music.firstOrNull()?.let { viewModel.playMusic(it) }
                                }
                            },
                            onDoubleTapPauseMusic = {
                                if (currentScreen == ActiveScreen.VideoPlayer) {
                                    MediaNotificationHelper.getControlDelegate()?.onNotificationPlayPause()
                                } else if (nowPlaying != null) {
                                    viewModel.togglePlayPause()
                                } else {
                                    music.firstOrNull()?.let { viewModel.playMusic(it) }
                                }
                            },
                            onPlaySongFromMascotHover = { hoveredTrack ->
                                if (hoveredTrack.isVideo) {
                                    isFloatingMiniVideoActive = false
                                    activeVideoItem = hoveredTrack
                                    activeVideoProgress = 0L
                                    coroutineScope.launch {
                                        activeVideoProgress = viewModel.getVideoProgress(hoveredTrack.id)
                                        if (navigationStack.lastOrNull() != ActiveScreen.VideoPlayer) {
                                            navigationStack.add(ActiveScreen.VideoPlayer)
                                        }
                                    }
                                } else {
                                    viewModel.playMusic(hoveredTrack)
                                }
                            },
                            onNextTrack = {
                                if (nowPlaying != null) {
                                    viewModel.playNext()
                                } else {
                                    music.firstOrNull()?.let { viewModel.playMusic(it) }
                                }
                            },
                            onPrevTrack = {
                                if (nowPlaying != null) {
                                    viewModel.playPrevious()
                                } else {
                                    music.firstOrNull()?.let { viewModel.playMusic(it) }
                                }
                            },
                            onShufflePlay = {
                                viewModel.shufflePlayMusic()
                            },
                            onSelectBreed = { viewModel.selectCompanionBreed(it) },
                            onSelectSizeDp = { viewModel.setCompanionSize(it) },
                            onSelectDanceMode = { viewModel.selectCompanionDanceMode(it) },
                            onSelectAuraEffect = { viewModel.selectCompanionAuraEffect(it) },
                            onToggleAutoWalk = { viewModel.setCompanionAutoWalk(it) },
                            onChangeAnimSpeed = { viewModel.setCompanionAnimSpeed(it) },
                            isHindi = isHindi,
                            onHideForSession = {
                                viewModel.setCompanionEnabled(false)
                            }
                        )
                    }
                }
            }
        }
        try {
            window.decorView.post {
                if (!isFinishing && !isDestroyed) {
                    requestNecessaryMediaAndNotificationPermissions()
                }
            }
        } catch (_: Throwable) {
            requestNecessaryMediaAndNotificationPermissions()
        }
    }

    private fun supportsPictureInPicture(): Boolean {
        return try {
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
        } catch (_: Throwable) {
            false
        }
    }

    private fun updateSystemPipParams(isVideoActive: Boolean, isPlayingNow: Boolean = true) {
        if (!supportsPictureInPicture()) return
        // On Android 8-11 (API 26-30), setAutoEnterEnabled does not exist, so skip unnecessary launch calls when idle
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S && !isVideoActive) return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            try {
                val params = HybridPipHelper.buildPipParams(
                    context = this,
                    isPlaying = isPlayingNow,
                    autoEnterEnabled = isVideoActive && isPlayingNow
                )
                setPictureInPictureParams(params)
            } catch (_: Throwable) {
            }
        }
    }

    private fun enterSystemPipSafely(isPlayingNow: Boolean = true) {
        if (!supportsPictureInPicture()) return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            try {
                val params = HybridPipHelper.buildPipParams(
                    context = this,
                    isPlaying = isPlayingNow,
                    autoEnterEnabled = isPlayingNow
                )
                enterPictureInPictureMode(params)
            } catch (_: Throwable) {
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        try {
            if (shouldAutoEnterPipOnLeave) {
                enterSystemPipSafely()
            }
        } catch (_: Throwable) {
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        try {
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
            window.decorView.requestApplyInsets()
        } catch (_: Throwable) {
        }
    }

    override fun onStart() {
        super.onStart()
        try {
            viewModel.onAppResumedToForeground()
        } catch (_: Throwable) {
        }
    }

    override fun onStop() {
        super.onStop()
        try {
            if (!isChangingConfigurations) {
                viewModel.onAppMinimizedToBackground()
            }
        } catch (_: Throwable) {
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        try {
            com.example.ui.components.AlbumArtBitmapCache.trimMemory(level)
        } catch (_: Throwable) {
        }
    }

    private fun requestNecessaryMediaAndNotificationPermissions() {
        try {
            val perms = mutableListOf<String>()
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                perms.add(android.Manifest.permission.POST_NOTIFICATIONS)
                perms.add(android.Manifest.permission.READ_MEDIA_VIDEO)
                perms.add(android.Manifest.permission.READ_MEDIA_AUDIO)
            } else {
                perms.add(android.Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            val missing = perms.filter {
                androidx.core.content.ContextCompat.checkSelfPermission(
                    this,
                    it
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            if (missing.isNotEmpty()) {
                try {
                    permissionsLauncher.launch(missing.toTypedArray())
                } catch (_: Throwable) {
                }
            } else {
                viewModel.loadMedia()
            }
        } catch (_: Throwable) {
        }
    }
}

@Composable
private fun BoxScope.HybridFloatingMiniVideoWindow(
    video: MediaItem,
    initialPositionMs: Long,
    playbackSpeed: Float = 1.0f,
    accentColor: Color,
    onProgressUpdate: (Long) -> Unit,
    onExpandToFullScreen: (Long) -> Unit,
    onEnterSystemPip: (Long) -> Unit,
    onCloseMiniPlayer: (Long) -> Unit,
    onPlayingStateChanged: (Boolean) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }
    var miniSizeMode by remember { mutableStateOf(HybridPipHelper.getSavedSizeMode(context)) }
    var isMiniPlaying by remember { mutableStateOf(true) }
    LaunchedEffect(isMiniPlaying) {
        onPlayingStateChanged(isMiniPlaying)
    }
    var currentPosMs by remember(video.path) { mutableStateOf(initialPositionMs) }
    var miniVideoViewRef by remember { mutableStateOf<android.widget.VideoView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            try {
                miniVideoViewRef?.stopPlayback()
            } catch (_: Exception) {
            }
            onPlayingStateChanged(false)
        }
    }

    LaunchedEffect(miniVideoViewRef, isMiniPlaying) {
        var lastMiniSavedMs = 0L
        while (isMiniPlaying) {
            try {
                val vv = miniVideoViewRef
                if (vv != null && vv.isPlaying) {
                    val pos = vv.currentPosition.toLong()
                    if (pos > 0L) {
                        currentPosMs = pos
                        val nowElapsed = android.os.SystemClock.elapsedRealtime()
                        if (nowElapsed - lastMiniSavedMs >= 5_000L) {
                            lastMiniSavedMs = nowElapsed
                            onProgressUpdate(pos)
                        }
                    }
                }
            } catch (_: Exception) {
            }
            kotlinx.coroutines.delay(1500L)
        }
    }

    val (wDp, hDp) = HybridPipHelper.resolveFloatingWindowDp(miniSizeMode)
    val boxWidth = wDp.dp
    val boxHeight = hDp.dp
    val isCompactMini = miniSizeMode == HybridPipHelper.SIZE_SMALL
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    LaunchedEffect(configuration.orientation, configuration.screenWidthDp, configuration.screenHeightDp) {
        offsetX = 0f
        offsetY = 0f
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val padEndPx = with(density) { 14.dp.toPx() }
        val padBottomPx = with(density) { 94.dp.toPx() }
        val winWidthPx = with(density) { boxWidth.toPx() }
        val winHeightPx = with(density) { boxHeight.toPx() }
        val containerW = with(density) { maxWidth.toPx() }
        val containerH = with(density) { maxHeight.toPx() }
        val minOffsetX = -(containerW - winWidthPx - padEndPx - 8f).coerceAtLeast(0f)
        val maxOffsetX = (padEndPx - 4f).coerceAtLeast(0f)
        val minOffsetY = -(containerH - winHeightPx - padBottomPx - 16f).coerceAtLeast(0f)
        val maxOffsetY = (padBottomPx - 12f).coerceAtLeast(0f)

        Surface(
            modifier = Modifier
                .align(androidx.compose.ui.Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = 94.dp)
                .offset {
                    androidx.compose.ui.unit.IntOffset(
                        offsetX.coerceIn(minOffsetX, maxOffsetX).toInt(),
                        offsetY.coerceIn(minOffsetY, maxOffsetY).toInt()
                    )
                }
                .size(width = boxWidth, height = boxHeight)
                .pointerInput(boxWidth, boxHeight, maxWidth, maxHeight) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        offsetX = (offsetX + dragAmount.x).coerceIn(minOffsetX, maxOffsetX)
                        offsetY = (offsetY + dragAmount.y).coerceIn(minOffsetY, maxOffsetY)
                    }
                },
            shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
            color = Color.Black,
            border = androidx.compose.foundation.BorderStroke(1.5.dp, accentColor.copy(alpha = 0.85f)),
            shadowElevation = 20.dp
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        android.widget.VideoView(ctx).apply {
                            miniVideoViewRef = this
                            try {
                                if (video.path.startsWith("content://") ||
                                    video.path.startsWith("http://", ignoreCase = true) ||
                                    video.path.startsWith("https://", ignoreCase = true)
                                ) {
                                    setVideoURI(android.net.Uri.parse(video.path))
                                } else {
                                    setVideoPath(video.path)
                                }
                                setOnPreparedListener { mp ->
                                    try {
                                        mp.setVideoScalingMode(android.media.MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT)
                                        val vw = mp.videoWidth.coerceAtLeast(1)
                                        val vh = mp.videoHeight.coerceAtLeast(1)
                                        if (vw > 960 || vh > 960) {
                                            val ratio = minOf(960f / vw, 960f / vh)
                                            holder.setFixedSize(((vw * ratio).toInt() / 2) * 2, ((vh * ratio).toInt() / 2) * 2)
                                        }
                                    } catch (_: Exception) {
                                    }
                                    if (initialPositionMs > 0L) {
                                        try {
                                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                                mp.seekTo(initialPositionMs, android.media.MediaPlayer.SEEK_CLOSEST)
                                            } else {
                                                mp.seekTo(initialPositionMs.toInt())
                                            }
                                        } catch (_: Exception) {
                                        }
                                    }
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M && playbackSpeed != 1.0f) {
                                        try {
                                            mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed.coerceIn(0.25f, 8.0f))
                                        } catch (_: Exception) {
                                        }
                                    }
                                    mp.start()
                                    isMiniPlaying = true
                                }
                                setOnCompletionListener { isMiniPlaying = false }
                                setOnErrorListener { _, _, _ ->
                                    isMiniPlaying = false
                                    true
                                }
                            } catch (_: Exception) {
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Top Compact Bar: Title + Size (S/M/L) + System PiP + Expand + Close
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(androidx.compose.ui.Alignment.TopCenter)
                        .background(Color(0xC8090D16))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Text(
                        text = video.cleanTitle,
                        color = Color.White,
                        fontSize = if (isCompactMini) 9.sp else 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    val sizeTag = when (miniSizeMode) {
                        HybridPipHelper.SIZE_SMALL -> "S"
                        HybridPipHelper.SIZE_MEDIUM -> "M"
                        else -> "L"
                    }
                    Box(
                        modifier = Modifier
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                            .background(Color(0x28FFFFFF))
                            .border(0.8.dp, Color.White.copy(alpha = 0.28f), androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                            .clickable {
                                miniSizeMode = HybridPipHelper.saveSizeMode(
                                    context,
                                    HybridPipHelper.nextSizeMode(miniSizeMode)
                                )
                                android.widget.Toast.makeText(
                                    context,
                                    "PiP Size: $miniSizeMode",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        contentAlignment = androidx.compose.ui.Alignment.Center
                    ) {
                        Text(
                            text = sizeTag,
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    Spacer(modifier = Modifier.width(2.dp))

                    IconButton(
                        onClick = { onEnterSystemPip(currentPosMs) },
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PictureInPictureAlt,
                            contentDescription = "System PiP",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }

                    IconButton(
                        onClick = { onExpandToFullScreen(currentPosMs) },
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInFull,
                            contentDescription = "Full Screen",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }

                    IconButton(
                        onClick = { onCloseMiniPlayer(currentPosMs) },
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Mini Player",
                            tint = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                // Center Play/Pause & -10s/+10s Mini Controls (Sleek Smoked Glass)
                Row(
                    modifier = Modifier.align(androidx.compose.ui.Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactMini) 8.dp else 12.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    val seekCircle = if (isCompactMini) 28.dp else 34.dp
                    val playCircle = if (isCompactMini) 34.dp else 40.dp
                    IconButton(
                        onClick = {
                            miniVideoViewRef?.let { vv ->
                                val next = (vv.currentPosition - 10_000).coerceAtLeast(0)
                                vv.seekTo(next)
                                currentPosMs = next.toLong()
                            }
                        },
                        modifier = Modifier
                            .size(seekCircle)
                            .background(Color(0x9E070B14), androidx.compose.foundation.shape.CircleShape)
                            .border(0.8.dp, Color.White.copy(alpha = 0.25f), androidx.compose.foundation.shape.CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Replay10,
                            contentDescription = "-10s",
                            tint = Color.White,
                            modifier = Modifier.size(if (isCompactMini) 15.dp else 18.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            miniVideoViewRef?.let { vv ->
                                if (vv.isPlaying) {
                                    vv.pause()
                                    isMiniPlaying = false
                                } else {
                                    vv.start()
                                    isMiniPlaying = true
                                }
                            }
                        },
                        modifier = Modifier
                            .size(playCircle)
                            .background(Color(0xBA090E18), androidx.compose.foundation.shape.CircleShape)
                            .border(1.2.dp, Color.White.copy(alpha = 0.55f), androidx.compose.foundation.shape.CircleShape)
                    ) {
                        Icon(
                            imageVector = if (isMiniPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = Color.White,
                            modifier = Modifier.size(if (isCompactMini) 19.dp else 22.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            miniVideoViewRef?.let { vv ->
                                val dur = vv.duration.coerceAtLeast(1000)
                                val next = (vv.currentPosition + 10_000).coerceAtMost(dur)
                                vv.seekTo(next)
                                currentPosMs = next.toLong()
                            }
                        },
                        modifier = Modifier
                            .size(seekCircle)
                            .background(Color(0x9E070B14), androidx.compose.foundation.shape.CircleShape)
                            .border(0.8.dp, Color.White.copy(alpha = 0.25f), androidx.compose.foundation.shape.CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Forward10,
                            contentDescription = "+10s",
                            tint = Color.White,
                            modifier = Modifier.size(if (isCompactMini) 15.dp else 18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BgVideoSeekProgressBar(
    viewModel: PlayerViewModel,
    totalDur: Long
) {
    val bgPositionMs by viewModel.playbackPosition.collectAsState()
    Slider(
        value = (bgPositionMs.toFloat() / totalDur.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f),
        onValueChange = { frac ->
            viewModel.seekTo((frac * totalDur).toLong())
        },
        colors = SliderDefaults.colors(
            thumbColor = HybridEmerald,
            activeTrackColor = HybridEmerald,
            inactiveTrackColor = Color.White.copy(alpha = 0.2f)
        )
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val curSec = (bgPositionMs / 1000L).coerceAtLeast(0L)
        val totSec = (totalDur / 1000L).coerceAtLeast(0L)
        Text(
            text = formatBgTimeMs(bgPositionMs),
            color = HybridEmerald,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
        Text(
            text = formatBgTimeMs(totalDur),
            color = Color.White.copy(alpha = 0.7f),
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
    }
}

private fun formatBgTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0L) {
        String.format("%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format("%02d:%02d", mins, secs)
    }
}
