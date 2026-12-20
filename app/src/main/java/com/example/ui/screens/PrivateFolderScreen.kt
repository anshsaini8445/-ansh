package com.example.ui.screens

import android.app.Activity
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MediaItem
import com.example.ui.components.GuaranteedAlbumArt
import com.example.ui.components.SimpleModeUiState
import com.example.ui.components.VideoPlayerView
import com.example.ui.theme.*
import com.example.viewmodel.PlayerViewModel
import kotlinx.coroutines.launch

private enum class VaultCategoryTab {
    ALL, VIDEOS, AUDIO
}

private enum class VaultSortOrder {
    NEWEST, NAME_AZ, LARGEST, LONGEST
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PrivateFolderScreen(
    viewModel: PlayerViewModel,
    onPlayMusic: (MediaItem) -> Unit,
    onPlayVideo: (MediaItem) -> Unit,
    onBackClick: () -> Unit,
    accentColor: Color = HybridEmerald
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    val isPinSet by viewModel.vaultPinSet.collectAsState()
    val isUnlocked by viewModel.vaultUnlocked.collectAsState()
    val isDecoyVault by viewModel.isDecoyVault.collectAsState()
    val privateItems by viewModel.privateItems.collectAsState()
    val allPublicMedia by viewModel.allMediaItems.collectAsState()
    val lockoutSeconds by viewModel.vaultLockoutSeconds.collectAsState()
    val intruderLogs by viewModel.intruderLogs.collectAsState()
    val globalFlagSecure by viewModel.globalFlagSecure.collectAsState()
    val autoLockOnMinimize by viewModel.autoLockOnMinimize.collectAsState()
    val panicShakeLock by viewModel.panicShakeVaultLock.collectAsState()
    val recoveryQuestion by viewModel.vaultRecoveryQuestion.collectAsState()
    val selectedLanguage by viewModel.selectedLanguage.collectAsState()

    val isHindi = remember(selectedLanguage) {
        com.example.ui.i18n.WorldLanguageEngine.isHindiActive(selectedLanguage)
    }

    // PIN state
    var pinDigits by remember { mutableStateOf("") }
    var setupStep by remember { mutableIntStateOf(1) }
    var setupFirstPin by remember { mutableStateOf("") }
    var keypadErrorMessage by remember { mutableStateOf<String?>(null) }
    var errorShakeTrigger by remember { mutableIntStateOf(0) }

    // Vault browse & selection state
    var vaultCategoryTab by remember { mutableStateOf(VaultCategoryTab.ALL) }
    var selectedFolderFilter by remember { mutableStateOf<String?>(null) }
    var isGridView by remember { mutableStateOf(true) }
    var sortOrder by remember { mutableStateOf(VaultSortOrder.NEWEST) }
    var showSortMenu by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    val isSelectionMode = selectedIds.isNotEmpty()

    // Overlays & dialogs
    var showAddPicker by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var showRecoverySetupDialog by remember { mutableStateOf(false) }
    var showForgotPinDialog by remember { mutableStateOf(false) }
    var showIntruderDialog by remember { mutableStateOf(false) }
    var infoDialogItem by remember { mutableStateOf<MediaItem?>(null) }
    var dismissedRecoveryBanner by remember { mutableStateOf(false) }

    // Built-in Full Video Player & Audio Player inside Privacy Folder
    var activeVaultVideo by remember { mutableStateOf<MediaItem?>(null) }
    var activeVaultVideoInitialPosMs by remember { mutableLongStateOf(0L) }
    var showVaultFullAudioPlayer by remember { mutableStateOf(false) }

    // Keep screenshots/recents preview blocked while inside Privacy Folder
    DisposableEffect(globalFlagSecure) {
        val activity = context as? Activity
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            if (!viewModel.globalFlagSecure.value) {
                activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    LaunchedEffect(isUnlocked) {
        if (!isUnlocked) {
            pinDigits = ""
            selectedIds = emptySet()
            searchOpen = false
            searchQuery = ""
            showAddPicker = false
            activeVaultVideo = null
            activeVaultVideoInitialPosMs = 0L
            showVaultFullAudioPlayer = false
        }
    }

    // Play locked video natively inside secure Privacy Folder
    if (isUnlocked && activeVaultVideo != null) {
        val currentVideo = activeVaultVideo!!
        val vaultVideos = remember(privateItems, isDecoyVault) {
            if (isDecoyVault) emptyList() else privateItems.filter { it.isVideo }
        }
        DisposableEffect(Unit) {
            viewModel.setForegroundVideoActive(true)
            onDispose { viewModel.setForegroundVideoActive(false) }
        }
        BackHandler { activeVaultVideo = null }
        VideoPlayerView(
            videoPath = currentVideo.path,
            initialPositionMs = activeVaultVideoInitialPosMs,
            onProgressUpdate = { posMs -> viewModel.saveVideoProgress(currentVideo.id, posMs) },
            onBackClick = { activeVaultVideo = null },
            accentColor = accentColor,
            videoTitle = currentVideo.cleanTitle,
            allVideos = vaultVideos.ifEmpty { listOf(currentVideo) },
            onSelectVideo = { nextVid ->
                coroutineScope.launch {
                    activeVaultVideoInitialPosMs = viewModel.getVideoProgress(nextVid.id)
                    activeVaultVideo = nextVid
                }
            },
            onBackgroundAudioPlay = {
                viewModel.playVideoInBackground(currentVideo, 0L)
                activeVaultVideo = null
                showVaultFullAudioPlayer = true
            },
            onBackgroundAudioPlayWithPosition = { currentPosMs, currentSpeed ->
                viewModel.saveVideoProgress(currentVideo.id, currentPosMs)
                viewModel.playVideoInBackground(currentVideo, currentPosMs, currentSpeed)
                activeVaultVideo = null
                showVaultFullAudioPlayer = true
            }
        )
        return
    }

    // Play locked song natively inside secure Privacy Folder
    if (isUnlocked && showVaultFullAudioPlayer) {
        BackHandler { showVaultFullAudioPlayer = false }
        MusicPlayerScreen(
            viewModel = viewModel,
            onBackClick = { showVaultFullAudioPlayer = false },
            accentColor = accentColor,
            isPrivateVaultMode = true
        )
        return
    }

    // Full-screen media picker for hiding files
    if (isUnlocked && !isDecoyVault && showAddPicker) {
        PrivateFolderAddPickerScreen(
            publicMedia = allPublicMedia,
            accentColor = accentColor,
            isHindi = isHindi,
            onConfirmLock = { chosen ->
                viewModel.lockItemsInVault(chosen) { count ->
                    showAddPicker = false
                    val msg = if (isHindi) {
                        "$count फ़ाइलें प्राइवेसी फ़ोल्डर में छिपाई गईं"
                    } else {
                        "Moved $count ${if (count == 1) "file" else "files"} to Privacy Folder"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            },
            onClose = { showAddPicker = false }
        )
        return
    }

    // Back behavior: exit selection -> exit search -> lock & leave
    BackHandler {
        when {
            isSelectionMode -> selectedIds = emptySet()
            searchOpen -> {
                searchOpen = false
                searchQuery = ""
            }
            else -> {
                viewModel.lockVault()
                onBackClick()
            }
        }
    }

    val allVaultItems = remember(privateItems, isDecoyVault) {
        if (isDecoyVault) emptyList() else privateItems
    }
    val totalVaultBytes = remember(allVaultItems) {
        allVaultItems.sumOf { it.size.coerceAtLeast(0L) }
    }
    val vaultVideosCount = remember(allVaultItems) { allVaultItems.count { it.isVideo } }
    val vaultAudiosCount = remember(allVaultItems) { allVaultItems.count { !it.isVideo } }

    val availableFolders = remember(allVaultItems) {
        allVaultItems
            .map { it.folderName.ifBlank { "Internal Storage" } }
            .distinct()
            .sorted()
    }

    val visibleItems = remember(allVaultItems, vaultCategoryTab, selectedFolderFilter, searchQuery, sortOrder) {
        val byTab = when (vaultCategoryTab) {
            VaultCategoryTab.ALL -> allVaultItems
            VaultCategoryTab.VIDEOS -> allVaultItems.filter { it.isVideo }
            VaultCategoryTab.AUDIO -> allVaultItems.filter { !it.isVideo }
        }
        val byFolder = if (selectedFolderFilter == null) {
            byTab
        } else {
            byTab.filter { it.folderName.ifBlank { "Internal Storage" } == selectedFolderFilter }
        }
        val q = searchQuery.trim()
        val bySearch = if (q.isEmpty()) {
            byFolder
        } else {
            byFolder.filter {
                it.cleanTitle.contains(q, ignoreCase = true) ||
                    it.folderName.contains(q, ignoreCase = true) ||
                    it.artist.contains(q, ignoreCase = true)
            }
        }
        when (sortOrder) {
            VaultSortOrder.NEWEST -> bySearch.sortedByDescending { it.dateAdded }
            VaultSortOrder.NAME_AZ -> bySearch.sortedBy { it.cleanTitle.lowercase() }
            VaultSortOrder.LARGEST -> bySearch.sortedByDescending { it.size }
            VaultSortOrder.LONGEST -> bySearch.sortedByDescending { it.duration }
        }
    }

    fun playVaultItem(item: MediaItem) {
        if (item.isVideo) {
            viewModel.pauseMusicForVideoPlayback()
            coroutineScope.launch {
                activeVaultVideoInitialPosMs = viewModel.getVideoProgress(item.id)
                activeVaultVideo = item
            }
        } else {
            viewModel.playMusic(item)
            showVaultFullAudioPlayer = true
        }
    }

    fun toggleSelection(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    val isSimpleMode = SimpleModeUiState.isEnabled
    val effectiveAccent = if (isSimpleMode) SimpleModeUiState.accentColor() else accentColor
    val effectiveBg = if (isSimpleMode) SimpleModeUiState.bgColor() else HybridDarkBg
    val effectiveSurface = if (isSimpleMode) SimpleModeUiState.surfaceColor() else HybridSurfaceBg
    val effectiveCardBg = if (isSimpleMode) SimpleModeUiState.surfaceColor() else HybridCardBg
    val effectiveDivider = if (isSimpleMode) SimpleModeUiState.dividerColor() else HybridCardBorder

    Scaffold(
        containerColor = effectiveBg,
        topBar = {
            if (isUnlocked && isSelectionMode) {
                val allVisibleSelected = visibleItems.isNotEmpty() && visibleItems.all { it.id in selectedIds }
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = effectiveSurface),
                    navigationIcon = {
                        IconButton(
                            onClick = { selectedIds = emptySet() },
                            modifier = Modifier.testTag("privacy_selection_close")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel selection", tint = Color.White)
                        }
                    },
                    title = {
                        Text(
                            text = if (isHindi) "${selectedIds.size} चुने गए" else "${selectedIds.size} selected",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        )
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                selectedIds = if (allVisibleSelected) {
                                    emptySet()
                                } else {
                                    visibleItems.map { it.id }.toSet()
                                }
                            },
                            modifier = Modifier.testTag("privacy_selection_all")
                        ) {
                            Text(
                                text = if (allVisibleSelected) {
                                    if (isHindi) "हटाएँ" else "Deselect"
                                } else {
                                    if (isHindi) "सभी चुनें" else "Select All"
                                },
                                color = effectiveAccent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = effectiveBg),
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (searchOpen) {
                                    searchOpen = false
                                    searchQuery = ""
                                } else {
                                    viewModel.lockVault()
                                    onBackClick()
                                }
                            },
                            modifier = Modifier.testTag("privacy_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White
                            )
                        }
                    },
                    title = {
                        if (isUnlocked && searchOpen) {
                            TextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text(
                                        text = if (isHindi) "प्राइवेसी फ़ोल्डर में खोजें..." else "Search hidden files...",
                                        color = HybridTextSecondary,
                                        fontSize = 14.sp
                                    )
                                },
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    cursorColor = accentColor
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("privacy_search_input")
                            )
                        } else {
                            Column {
                                Text(
                                    text = if (isHindi) "प्राइवेसी फ़ोल्डर" else "Privacy Folder",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 19.sp
                                )
                                if (isUnlocked) {
                                    Text(
                                        text = if (isDecoyVault) {
                                            if (isHindi) "0 फ़ाइलें • सुरक्षित स्थान" else "0 files • Protected Space"
                                        } else {
                                            val countLabel = if (isHindi) "${allVaultItems.size} फ़ाइलें" else "${allVaultItems.size} ${if (allVaultItems.size == 1) "file" else "files"}"
                                            "$countLabel • ${formatPickerBytes(totalVaultBytes)}"
                                        },
                                        color = HybridTextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        if (isUnlocked && !isDecoyVault) {
                            if (searchOpen) {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear search", tint = Color.White)
                                    }
                                }
                            } else {
                                IconButton(
                                    onClick = { searchOpen = true },
                                    modifier = Modifier.testTag("privacy_search_button")
                                ) {
                                    Icon(Icons.Default.Search, contentDescription = "Search", tint = Color.White)
                                }
                                IconButton(
                                    onClick = { isGridView = !isGridView },
                                    modifier = Modifier.testTag("privacy_view_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (isGridView) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                                        contentDescription = if (isGridView) "List View" else "Grid View",
                                        tint = Color.White
                                    )
                                }
                                Box {
                                    IconButton(
                                        onClick = { showSortMenu = true },
                                        modifier = Modifier.testTag("privacy_sort_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort", tint = Color.White)
                                    }
                                    DropdownMenu(
                                        expanded = showSortMenu,
                                        onDismissRequest = { showSortMenu = false },
                                        containerColor = effectiveCardBg
                                    ) {
                                        VaultSortMenuItem(
                                            label = if (isHindi) "नवीनतम पहले" else "Newest First",
                                            selected = sortOrder == VaultSortOrder.NEWEST,
                                            accent = effectiveAccent
                                        ) {
                                            sortOrder = VaultSortOrder.NEWEST
                                            showSortMenu = false
                                        }
                                        VaultSortMenuItem(
                                            label = if (isHindi) "नाम (A - Z)" else "Name (A - Z)",
                                            selected = sortOrder == VaultSortOrder.NAME_AZ,
                                            accent = effectiveAccent
                                        ) {
                                            sortOrder = VaultSortOrder.NAME_AZ
                                            showSortMenu = false
                                        }
                                        VaultSortMenuItem(
                                            label = if (isHindi) "सबसे बड़ी फ़ाइल" else "Largest Size",
                                            selected = sortOrder == VaultSortOrder.LARGEST,
                                            accent = effectiveAccent
                                        ) {
                                            sortOrder = VaultSortOrder.LARGEST
                                            showSortMenu = false
                                        }
                                        VaultSortMenuItem(
                                            label = if (isHindi) "सबसे लंबी अवधि" else "Longest Duration",
                                            selected = sortOrder == VaultSortOrder.LONGEST,
                                            accent = effectiveAccent
                                        ) {
                                            sortOrder = VaultSortOrder.LONGEST
                                            showSortMenu = false
                                        }
                                    }
                                }
                                Box {
                                    IconButton(
                                        onClick = { showSettingsDialog = true },
                                        modifier = Modifier.testTag("privacy_settings_button")
                                    ) {
                                        Icon(Icons.Default.Settings, contentDescription = "Privacy Settings", tint = Color.White)
                                    }
                                    if (intruderLogs.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(top = 10.dp, end = 10.dp)
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(HybridCoralRed)
                                        )
                                    }
                                }
                            }
                        }
                        if (isUnlocked && !searchOpen) {
                            IconButton(
                                onClick = { viewModel.lockVault() },
                                modifier = Modifier.testTag("privacy_quick_lock")
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = "Lock Privacy Folder", tint = effectiveAccent)
                            }
                        }
                    }
                )
            }
        },
        floatingActionButton = {
            if (isUnlocked && !isDecoyVault && !isSelectionMode) {
                ExtendedFloatingActionButton(
                    onClick = { showAddPicker = true },
                    containerColor = effectiveAccent,
                    contentColor = contrastContentColor(effectiveAccent),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .navigationBarsPadding()
                        .testTag("privacy_add_files_fab"),
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = {
                        Text(
                            text = if (isHindi) "फ़ाइलें जोड़ें" else "Add Files",
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                )
            }
        },
        bottomBar = {
            if (isUnlocked && !isDecoyVault && isSelectionMode) {
                Surface(
                    color = effectiveSurface,
                    tonalElevation = if (isSimpleMode) 0.dp else 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    Column {
                        HorizontalDivider(color = effectiveDivider)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    val targets = allVaultItems.filter { it.id in selectedIds }
                                    viewModel.unlockItemsFromVault(targets) { count ->
                                        selectedIds = emptySet()
                                        val msg = if (isHindi) {
                                            "$count फ़ाइलें वापस गैलरी में अनलॉक हुईं"
                                        } else {
                                            "Restored $count ${if (count == 1) "file" else "files"} to public library"
                                        }
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("privacy_batch_unlock_btn"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = HybridGold,
                                    contentColor = Color.Black
                                )
                            ) {
                                Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isHindi) "अनलॉक करें (${selectedIds.size})" else "Unlock & Restore (${selectedIds.size})",
                                    fontWeight = FontWeight.ExtraBold
                                )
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
            if (!isPinSet) {
                PrivateFolderPinPad(
                    title = if (setupStep == 1) {
                        if (isHindi) "प्राइवेसी पिन बनाएँ" else "Set Privacy PIN"
                    } else {
                        if (isHindi) "पिन की पुष्टि करें" else "Confirm Your PIN"
                    },
                    subtitle = if (setupStep == 1) {
                        if (isHindi) "अपने निजी वीडियो और गानों को छिपाने के लिए 4 अंकों का पिन चुनें"
                        else "Create a 4-digit PIN to keep your personal videos and music private"
                    } else {
                        if (isHindi) "पुष्टि करने के लिए वही 4 अंकों का पिन फिर से डालें"
                        else "Re-enter the same 4-digit PIN to confirm"
                    },
                    stepBadge = if (setupStep == 1) {
                        if (isHindi) "चरण 1 / 2" else "Step 1 of 2"
                    } else {
                        if (isHindi) "चरण 2 / 2" else "Step 2 of 2"
                    },
                    pinDigits = pinDigits,
                    errorMessage = keypadErrorMessage,
                    errorTrigger = errorShakeTrigger,
                    accentColor = accentColor,
                    isHindi = isHindi,
                    onDigitPress = { digit ->
                        if (pinDigits.length < 4) {
                            pinDigits += digit
                            keypadErrorMessage = null
                            if (pinDigits.length == 4) {
                                if (pinDigits == "0000") {
                                    keypadErrorMessage = if (isHindi) "0000 मान्य नहीं है, कोई और पिन चुनें" else "0000 is reserved. Please choose another PIN."
                                    pinDigits = ""
                                    errorShakeTrigger++
                                } else if (setupStep == 1) {
                                    setupFirstPin = pinDigits
                                    pinDigits = ""
                                    setupStep = 2
                                } else if (pinDigits == setupFirstPin) {
                                    viewModel.setupVaultPin(pinDigits)
                                    Toast.makeText(
                                        context,
                                        if (isHindi) "प्राइवेसी फ़ोल्डर तैयार है!" else "Privacy Folder Ready!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    keypadErrorMessage = if (isHindi) "पिन मैच नहीं हुआ, फिर से डालें" else "PINs did not match. Try again."
                                    setupStep = 1
                                    pinDigits = ""
                                    errorShakeTrigger++
                                }
                            }
                        }
                    },
                    onBackspace = { if (pinDigits.isNotEmpty()) pinDigits = pinDigits.dropLast(1) },
                    onClearPin = { pinDigits = "" }
                )
            } else if (!isUnlocked) {
                val isLockedOut = lockoutSeconds > 0
                PrivateFolderPinPad(
                    title = if (isLockedOut) {
                        if (isHindi) "अस्थायी रूप से लॉक (${lockoutSeconds}s)" else "Temporarily Locked (${lockoutSeconds}s)"
                    } else {
                        if (isHindi) "प्राइवेसी पिन डालें" else "Enter Privacy PIN"
                    },
                    subtitle = if (isLockedOut) {
                        if (isHindi) "बहुत अधिक गलत प्रयास! कृपया ${lockoutSeconds} सेकंड प्रतीक्षा करें।"
                        else "Too many incorrect attempts. Please wait ${lockoutSeconds}s before trying again."
                    } else {
                        if (isHindi) "अपने छिपे हुए वीडियो और गाने देखने के लिए अनलॉक करें"
                        else "Unlock to access your hidden videos and music"
                    },
                    pinDigits = pinDigits,
                    errorMessage = if (isLockedOut) null else keypadErrorMessage,
                    errorTrigger = errorShakeTrigger,
                    accentColor = accentColor,
                    isLockedOut = isLockedOut,
                    showForgotPin = true,
                    isHindi = isHindi,
                    onDigitPress = { digit ->
                        if (isLockedOut) return@PrivateFolderPinPad
                        if (pinDigits.length < 4) {
                            pinDigits += digit
                            keypadErrorMessage = null
                            if (pinDigits.length == 4) {
                                val entered = pinDigits
                                viewModel.verifyVaultPin(entered) { matched ->
                                    if (!matched) {
                                        keypadErrorMessage = if (isHindi) "गलत पिन! कृपया दोबारा कोशिश करें" else "Incorrect PIN. Please try again."
                                        pinDigits = ""
                                        errorShakeTrigger++
                                    }
                                }
                            }
                        }
                    },
                    onBackspace = { if (!isLockedOut && pinDigits.isNotEmpty()) pinDigits = pinDigits.dropLast(1) },
                    onClearPin = { if (!isLockedOut) pinDigits = "" },
                    onForgotPinClick = { showForgotPinDialog = true }
                )
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Gentle one-time security question prompt if not yet configured
                    if (!isDecoyVault && recoveryQuestion.isBlank() && !dismissedRecoveryBanner) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(effectiveAccent.copy(alpha = 0.12f))
                                .border(1.dp, effectiveAccent.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                                .clickable { showRecoverySetupDialog = true }
                                .padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = effectiveAccent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = if (isHindi) "पिन रिकवरी के लिए सुरक्षा प्रश्न सेट करें" else "Add a security question so you never lose PIN access",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { dismissedRecoveryBanner = true }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss",
                                    tint = if (isSimpleMode) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // Category Filter Row: All | Videos | Music
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VaultCategoryChip(
                            modifier = Modifier.weight(1f),
                            label = if (isHindi) "सभी (${allVaultItems.size})" else "All (${allVaultItems.size})",
                            selected = vaultCategoryTab == VaultCategoryTab.ALL,
                            accent = effectiveAccent,
                            onClick = { vaultCategoryTab = VaultCategoryTab.ALL }
                        )
                        VaultCategoryChip(
                            modifier = Modifier.weight(1f),
                            label = if (isHindi) "वीडियो ($vaultVideosCount)" else "Videos ($vaultVideosCount)",
                            selected = vaultCategoryTab == VaultCategoryTab.VIDEOS,
                            accent = if (isSimpleMode) effectiveAccent else HybridCyan,
                            onClick = { vaultCategoryTab = VaultCategoryTab.VIDEOS }
                        )
                        VaultCategoryChip(
                            modifier = Modifier.weight(1f),
                            label = if (isHindi) "गाने ($vaultAudiosCount)" else "Music ($vaultAudiosCount)",
                            selected = vaultCategoryTab == VaultCategoryTab.AUDIO,
                            accent = if (isSimpleMode) effectiveAccent else HybridGold,
                            onClick = { vaultCategoryTab = VaultCategoryTab.AUDIO }
                        )
                    }

                    // Source Folder Chips when 2+ folders exist in Privacy Folder
                    if (availableFolders.size > 1) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                FilterChip(
                                    selected = selectedFolderFilter == null,
                                    onClick = { selectedFolderFilter = null },
                                    label = {
                                        Text(
                                            text = if (isHindi) "सभी फ़ोल्डर" else "All Folders",
                                            fontSize = 12.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = effectiveAccent.copy(alpha = 0.22f),
                                        selectedLabelColor = effectiveAccent,
                                        containerColor = Color.White.copy(alpha = 0.05f),
                                        labelColor = if (isSimpleMode) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selectedFolderFilter == null,
                                        borderColor = Color.White.copy(alpha = 0.12f),
                                        selectedBorderColor = effectiveAccent.copy(alpha = 0.6f)
                                    )
                                )
                            }
                            items(availableFolders) { folder ->
                                val isSelected = selectedFolderFilter == folder
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { selectedFolderFilter = if (isSelected) null else folder },
                                    label = { Text(folder, fontSize = 12.sp, maxLines = 1) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Folder,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = effectiveAccent.copy(alpha = 0.22f),
                                        selectedLabelColor = effectiveAccent,
                                        selectedLeadingIconColor = effectiveAccent,
                                        containerColor = Color.White.copy(alpha = 0.05f),
                                        labelColor = if (isSimpleMode) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary,
                                        iconColor = if (isSimpleMode) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = isSelected,
                                        borderColor = Color.White.copy(alpha = 0.12f),
                                        selectedBorderColor = effectiveAccent.copy(alpha = 0.6f)
                                    )
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }

                    // Vault content: Empty State / Grid View / List View
                    if (visibleItems.isEmpty()) {
                        VaultEmptyState(
                            isDecoy = isDecoyVault,
                            hasSearchQuery = searchQuery.isNotBlank(),
                            accentColor = effectiveAccent,
                            isHindi = isHindi,
                            onAddClick = { showAddPicker = true }
                        )
                    } else if (isGridView) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 158.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 96.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(visibleItems, key = { it.id }) { item ->
                                VaultGridMediaCard(
                                    item = item,
                                    isSelected = item.id in selectedIds,
                                    isSelectionMode = isSelectionMode,
                                    accentColor = effectiveAccent,
                                    isHindi = isHindi,
                                    onClick = {
                                        if (isSelectionMode) {
                                            toggleSelection(item.id)
                                        } else {
                                            playVaultItem(item)
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        toggleSelection(item.id)
                                    },
                                    onUnlock = {
                                        viewModel.toggleVaultLock(item)
                                        Toast.makeText(
                                            context,
                                            if (isHindi) "गैलरी में अनलॉक किया गया" else "Restored to public library",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    onShowInfo = { infoDialogItem = item }
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(visibleItems, key = { it.id }) { item ->
                                VaultListMediaCard(
                                    item = item,
                                    isSelected = item.id in selectedIds,
                                    isSelectionMode = isSelectionMode,
                                    accentColor = effectiveAccent,
                                    isHindi = isHindi,
                                    onClick = {
                                        if (isSelectionMode) {
                                            toggleSelection(item.id)
                                        } else {
                                            playVaultItem(item)
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        toggleSelection(item.id)
                                    },
                                    onUnlock = {
                                        viewModel.toggleVaultLock(item)
                                        Toast.makeText(
                                            context,
                                            if (isHindi) "गैलरी में अनलॉक किया गया" else "Restored to public library",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    onShowInfo = { infoDialogItem = item }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialogs
    if (showSettingsDialog) {
        PrivateFolderSettingsDialog(
            autoLockOnMinimize = autoLockOnMinimize,
            panicShakeLock = panicShakeLock,
            hasRecoveryQuestion = viewModel.hasVaultRecoveryQuestion(),
            intruderCount = intruderLogs.size,
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onChangePin = {
                showSettingsDialog = false
                showChangePinDialog = true
            },
            onSetupRecovery = {
                showSettingsDialog = false
                showRecoverySetupDialog = true
            },
            onToggleAutoLock = { viewModel.toggleAutoLockOnMinimize() },
            onTogglePanicShake = { viewModel.togglePanicShakeVaultLock() },
            onOpenIntruderLogs = {
                showSettingsDialog = false
                showIntruderDialog = true
            },
            onLockNow = {
                showSettingsDialog = false
                viewModel.lockVault()
            },
            onDismiss = { showSettingsDialog = false }
        )
    }

    if (showChangePinDialog) {
        PrivateFolderChangePinDialog(
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onSubmit = { current, next, callback -> viewModel.changeVaultPin(current, next, callback) },
            onSuccess = {
                showChangePinDialog = false
                Toast.makeText(
                    context,
                    if (isHindi) "पिन सफलतापूर्वक बदल गया!" else "Privacy PIN updated!",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showChangePinDialog = false }
        )
    }

    if (showRecoverySetupDialog) {
        PrivateFolderRecoverySetupDialog(
            initialQuestion = recoveryQuestion,
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onDismiss = { showRecoverySetupDialog = false },
            onSave = { q, a ->
                viewModel.saveVaultRecoveryQuestion(q, a)
                showRecoverySetupDialog = false
                Toast.makeText(
                    context,
                    if (isHindi) "सुरक्षा प्रश्न सेव हो गया!" else "Security question saved!",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    if (showForgotPinDialog) {
        PrivateFolderForgotPinDialog(
            hasRecoveryQuestion = viewModel.hasVaultRecoveryQuestion(),
            recoveryQuestion = recoveryQuestion,
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onVerifyAnswer = { ans -> viewModel.verifyVaultRecoveryAnswer(ans) },
            onResetPin = { newPin ->
                viewModel.resetVaultPinAfterRecovery(newPin)
                showForgotPinDialog = false
                pinDigits = ""
                keypadErrorMessage = null
                Toast.makeText(
                    context,
                    if (isHindi) "नया पिन सेट हो गया!" else "New PIN set & Privacy Folder unlocked!",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showForgotPinDialog = false }
        )
    }

    if (showIntruderDialog) {
        PrivateFolderIntruderLogsDialog(
            logs = intruderLogs,
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onClearLogs = {
                viewModel.clearIntruderLogs()
                showIntruderDialog = false
            },
            onDismiss = { showIntruderDialog = false }
        )
    }

    infoDialogItem?.let { item ->
        PrivateFolderFileInfoDialog(
            item = item,
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onDismiss = { infoDialogItem = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultGridMediaCard(
    item: MediaItem,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    accentColor: Color,
    isHindi: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onUnlock: () -> Unit,
    onShowInfo: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val simpleMode = SimpleModeUiState.isEnabled
    val cardAccent = if (simpleMode) SimpleModeUiState.accentColor() else accentColor
    val itemAccent = if (simpleMode) SimpleModeUiState.accentColor() else if (item.isVideo) HybridCyan else HybridEmerald

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (simpleMode) 12.dp else 16.dp))
            .background(
                when {
                    isSelected -> cardAccent.copy(alpha = 0.16f)
                    simpleMode -> SimpleModeUiState.surfaceColor()
                    else -> HybridCardBg
                }
            )
            .border(
                width = if (isSelected) 1.5.dp else if (simpleMode) 0.8.dp else 1.dp,
                color = when {
                    isSelected -> cardAccent
                    simpleMode -> SimpleModeUiState.dividerColor()
                    else -> HybridCardBorder
                },
                shape = RoundedCornerShape(if (simpleMode) 12.dp else 16.dp)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        // 16:10 thumbnail header with gradient scrim, badges, and selection checkbox
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
        ) {
            GuaranteedAlbumArt(
                mediaPath = item.path,
                title = item.cleanTitle,
                isVideo = item.isVideo,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 0.dp,
                accentColor = itemAccent
            )
            // Subtle bottom scrim for crisp badges
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                        )
                    )
            )
            // Top-left format/resolution badge
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (item.isVideo) item.resolution.uppercase() else item.format.uppercase(),
                    color = itemAccent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            // Top-right selection checkbox OR lock emblem
            if (isSelectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) cardAccent else Color.Black.copy(alpha = 0.55f))
                        .border(1.5.dp, if (isSelected) cardAccent else Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Selected",
                            tint = contrastContentColor(cardAccent),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = cardAccent,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
            // Bottom-left media type icon + Bottom-right duration pill
            Icon(
                imageVector = if (item.isVideo) Icons.Default.PlayCircleFilled else Icons.Default.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(7.dp)
                    .size(18.dp)
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = item.formattedDuration,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Title + size + 3-dot overflow menu
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.cleanTitle,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${item.formattedSize} • ${item.folderName}",
                    color = if (simpleMode) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!isSelectionMode) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true }
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More options",
                            tint = if (simpleMode) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    VaultItemOverflowMenu(
                        expanded = menuExpanded,
                        isHindi = isHindi,
                        accentColor = cardAccent,
                        onDismiss = { menuExpanded = false },
                        onPlay = {
                            menuExpanded = false
                            onClick()
                        },
                        onUnlock = {
                            menuExpanded = false
                            onUnlock()
                        },
                        onProperties = {
                            menuExpanded = false
                            onShowInfo()
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultListMediaCard(
    item: MediaItem,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    accentColor: Color,
    isHindi: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onUnlock: () -> Unit,
    onShowInfo: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val simpleMode = SimpleModeUiState.isEnabled
    val cardAccent = if (simpleMode) SimpleModeUiState.accentColor() else accentColor
    val itemAccent = if (simpleMode) SimpleModeUiState.accentColor() else if (item.isVideo) HybridCyan else HybridEmerald

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (simpleMode) 12.dp else 16.dp))
            .background(
                when {
                    isSelected -> cardAccent.copy(alpha = 0.16f)
                    simpleMode -> SimpleModeUiState.surfaceColor()
                    else -> HybridCardBg
                }
            )
            .border(
                width = if (isSelected) 1.5.dp else if (simpleMode) 0.8.dp else 1.dp,
                color = when {
                    isSelected -> cardAccent
                    simpleMode -> SimpleModeUiState.dividerColor()
                    else -> HybridCardBorder
                },
                shape = RoundedCornerShape(if (simpleMode) 12.dp else 16.dp)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = if (item.isVideo) 88.dp else 58.dp, height = 56.dp)
                .clip(RoundedCornerShape(12.dp))
        ) {
            GuaranteedAlbumArt(
                mediaPath = item.path,
                title = item.cleanTitle,
                isVideo = item.isVideo,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 12.dp,
                accentColor = itemAccent
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.74f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = item.formattedDuration,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.cleanTitle,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "${item.folderName} • ${item.formattedSize} • ${item.format.uppercase()}",
                color = HybridTextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isSelectionMode) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) cardAccent else Color.Transparent)
                    .border(1.5.dp, if (isSelected) cardAccent else Color.White.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = contrastContentColor(cardAccent),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        } else {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "Options",
                        tint = if (simpleMode) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary
                    )
                }
                VaultItemOverflowMenu(
                    expanded = menuExpanded,
                    isHindi = isHindi,
                    accentColor = cardAccent,
                    onDismiss = { menuExpanded = false },
                    onPlay = {
                        menuExpanded = false
                        onClick()
                    },
                    onUnlock = {
                        menuExpanded = false
                        onUnlock()
                    },
                    onProperties = {
                        menuExpanded = false
                        onShowInfo()
                    }
                )
            }
        }
    }
}

@Composable
private fun VaultItemOverflowMenu(
    expanded: Boolean,
    isHindi: Boolean,
    accentColor: Color,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onUnlock: () -> Unit,
    onProperties: () -> Unit
) {
    val isSimple = SimpleModeUiState.isEnabled
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else HybridCardBg
    ) {
        DropdownMenuItem(
            text = { Text(if (isHindi) "चलाएँ" else "Play Now", color = Color.White) },
            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = accentColor) },
            onClick = onPlay
        )
        DropdownMenuItem(
            text = { Text(if (isHindi) "अनलॉक करें (वापस लाएँ)" else "Unlock & Restore", color = HybridGold) },
            leadingIcon = { Icon(Icons.Default.LockOpen, contentDescription = null, tint = HybridGold) },
            onClick = onUnlock
        )
        DropdownMenuItem(
            text = { Text(if (isHindi) "फ़ाइल जानकारी" else "Properties", color = Color.White) },
            leadingIcon = {
                Icon(
                    Icons.Default.Info,
                    contentDescription = null,
                    tint = if (isSimple) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary
                )
            },
            onClick = onProperties
        )
    }
}

@Composable
private fun VaultSortMenuItem(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                color = if (selected) accent else Color.White,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
            )
        },
        trailingIcon = if (selected) {
            { Icon(Icons.Default.Check, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp)) }
        } else null,
        onClick = onClick
    )
}

@Composable
private fun VaultCategoryChip(
    modifier: Modifier = Modifier,
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, if (selected) accent else Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) accent else Color.White,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun VaultEmptyState(
    isDecoy: Boolean,
    hasSearchQuery: Boolean,
    accentColor: Color,
    isHindi: Boolean,
    onAddClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.12f))
                    .border(1.dp, accentColor.copy(alpha = 0.30f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (hasSearchQuery) Icons.Default.SearchOff else Icons.Default.FolderSpecial,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(40.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = when {
                    hasSearchQuery -> if (isHindi) "कोई फ़ाइल नहीं मिली" else "No matching files"
                    else -> if (isHindi) "प्राइवेसी फ़ोल्डर खाली है" else "Your Privacy Folder is Empty"
                },
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = when {
                    hasSearchQuery -> if (isHindi) "कृपया कोई दूसरा नाम खोजें" else "Try searching with a different keyword"
                    else -> if (isHindi) {
                        "अपने निजी वीडियो और गानों को पिन लॉक के पीछे सुरक्षित रखें।"
                    } else {
                        "Hide personal videos and music here behind your PIN. Play them anytime with the built-in player."
                    }
                },
                color = HybridTextSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
                modifier = Modifier.widthIn(max = 290.dp)
            )
            if (!isDecoy && !hasSearchQuery) {
                Spacer(modifier = Modifier.height(22.dp))
                Button(
                    onClick = onAddClick,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = contrastContentColor(accentColor)
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("privacy_empty_add_btn")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isHindi) "वीडियो और गाने जोड़ें" else "Add Videos & Music",
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}
