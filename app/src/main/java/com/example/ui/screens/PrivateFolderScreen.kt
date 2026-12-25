package com.example.ui.screens

import android.app.Activity
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.MediaItem
import com.example.helpers.BiometricVaultHelper
import com.example.helpers.FakeVaultHelper
import com.example.helpers.IntruderSelfieHelper
import com.example.helpers.VaultCryptoStorageEngine
import com.example.helpers.VaultLockType
import com.example.helpers.VaultMediaKind
import com.example.ui.components.GuaranteedAlbumArt
import com.example.ui.components.SimpleModeUiState
import com.example.ui.components.VideoPlayerView
import com.example.ui.theme.*
import com.example.viewmodel.PlayerViewModel
import kotlinx.coroutines.launch

private enum class VaultCategoryTab {
    ALL, VIDEOS, AUDIO, PHOTOS, DOCS
}

private enum class VaultSortOrder {
    NEWEST, NAME_AZ, LARGEST, LONGEST
}

private fun isVaultPhotoItem(item: MediaItem): Boolean = item.albumName == "vault:photo"
private fun isVaultDocItem(item: MediaItem): Boolean = item.albumName == "vault:doc"
private fun isVaultAudioItem(item: MediaItem): Boolean = !item.isVideo && !isVaultPhotoItem(item) && !isVaultDocItem(item)

internal val VaultPlateCanvasBg = Color(0xFF0A0F18)
internal val VaultPlateSurface = Color(0xFF121A26)
internal val VaultPlateSurfaceElevated = Color(0xFF172130)
internal val VaultPlateBorder = Color(0xFF263449)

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
    val lifecycleOwner = LocalLifecycleOwner.current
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
    val recoveryQuestion by viewModel.vaultRecoveryQuestion.collectAsState()
    val selectedLanguage by viewModel.selectedLanguage.collectAsState()

    val vaultLockType by viewModel.vaultLockType.collectAsState()
    val vaultBiometricEnabled by viewModel.vaultBiometricEnabled.collectAsState()
    val vaultAutoLockTimeout by viewModel.vaultAutoLockTimeout.collectAsState()
    val vaultStealthCalcEnabled by viewModel.vaultStealthCalcEnabled.collectAsState()
    val panicShakeLock by viewModel.panicShakeVaultLock.collectAsState()
    val vaultFlipToLockEnabled by viewModel.vaultFlipToLockEnabled.collectAsState()
    val vaultIntruderSelfieEnabled by viewModel.vaultIntruderSelfieEnabled.collectAsState()
    val vaultCustomFolders by viewModel.vaultCustomFolders.collectAsState()
    val vaultTrashItems by viewModel.vaultTrashItems.collectAsState()
    val vaultPendingDeleteIntent by viewModel.vaultPendingDeleteIntent.collectAsState()
    val vaultIntruderCaptureNonce by viewModel.vaultIntruderCaptureNonce.collectAsState()

    val isHindi = remember(selectedLanguage) {
        com.example.ui.i18n.WorldLanguageEngine.isHindiActive(selectedLanguage)
    }

    val biometricAvailable = remember(context) { BiometricVaultHelper.isBiometricAvailable(context) }

    // PIN / Pattern Setup & Unlock state
    var setupLockMode by remember { mutableStateOf(VaultLockType.PIN_4) }
    var pinDigits by remember { mutableStateOf("") }
    var setupStep by remember { mutableIntStateOf(1) }
    var setupFirstPin by remember { mutableStateOf("") }
    var setupFirstPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    var keypadErrorMessage by remember { mutableStateOf<String?>(null) }
    var errorShakeTrigger by remember { mutableIntStateOf(0) }
    var biometricAutoTriggered by remember { mutableStateOf(false) }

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
    var pickerTargetFolder by remember { mutableStateOf(VaultCryptoStorageEngine.DEFAULT_VAULT_FOLDER) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var showPatternSetupDialog by remember { mutableStateOf(false) }
    var showCustomDecoyDialog by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var moveTargetItems by remember { mutableStateOf<List<MediaItem>?>(null) }
    var showRecoverySetupDialog by remember { mutableStateOf(false) }
    var showForgotPinDialog by remember { mutableStateOf(false) }
    var showIntruderDialog by remember { mutableStateOf(false) }
    var showVaultTrashDialog by remember { mutableStateOf(false) }
    var infoDialogItem by remember { mutableStateOf<MediaItem?>(null) }
    var dismissedRecoveryBanner by remember { mutableStateOf(false) }

    // Built-in Full Media Viewers inside Privacy Vault
    var activeVaultVideo by remember { mutableStateOf<MediaItem?>(null) }
    var activeVaultVideoInitialPosMs by remember { mutableLongStateOf(0L) }
    var activeVaultPhoto by remember { mutableStateOf<MediaItem?>(null) }
    var activeVaultDoc by remember { mutableStateOf<MediaItem?>(null) }
    var showVaultFullAudioPlayer by remember { mutableStateOf(false) }

    // Platform MediaStore consent launcher (Android 11+ original copy deletion confirmation)
    val deleteSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            Toast.makeText(
                context,
                if (isHindi) "वॉल्ट में एन्क्रिप्ट हो गया — पर सार्वजनिक कॉपी गैलरी में अभी मौजूद है"
                else "Encrypted in Vault — original public copy remains in Gallery",
                Toast.LENGTH_LONG
            ).show()
        }
        viewModel.consumeVaultPendingDeleteIntent()
    }
    LaunchedEffect(vaultPendingDeleteIntent) {
        val pending = vaultPendingDeleteIntent ?: return@LaunchedEffect
        runCatching {
            deleteSenderLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
        }.onFailure {
            viewModel.consumeVaultPendingDeleteIntent()
        }
    }

    // Zero-Permission Photo Picker & SAF Document Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(50)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importUrisToVault(
                uris = uris,
                mediaKind = VaultMediaKind.PHOTO,
                targetVaultFolder = pickerTargetFolder
            ) { count ->
                showAddPicker = false
                Toast.makeText(
                    context,
                    if (isHindi) "$count फ़ोटो एन्क्रिप्ट हो गईं" else "Encrypted $count photo(s) into $pickerTargetFolder",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
    val docPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importUrisToVault(
                uris = uris,
                mediaKind = VaultMediaKind.DOCUMENT,
                targetVaultFolder = pickerTargetFolder
            ) { count ->
                showAddPicker = false
                Toast.makeText(
                    context,
                    if (isHindi) "$count दस्तावेज़ एन्क्रिप्ट हो गए" else "Encrypted $count document(s) into $pickerTargetFolder",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // Runtime Camera permission launcher for Intruder Selfie toggle
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.setVaultIntruderSelfieEnabled(granted)
        Toast.makeText(
            context,
            if (granted) {
                if (isHindi) "इंट्रूडर सेल्फ़ी चालू हो गई" else "Intruder Selfie Camera enabled"
            } else {
                if (isHindi) "कैमरा अनुमति अस्वीकृत" else "Camera permission denied"
            },
            Toast.LENGTH_SHORT
        ).show()
    }

    // Silent front-camera intruder capture trigger
    LaunchedEffect(vaultIntruderCaptureNonce) {
        if (vaultIntruderCaptureNonce > 0L) {
            IntruderSelfieHelper.captureSilentFrontPhoto(context, lifecycleOwner) { photoPath ->
                if (!photoPath.isNullOrBlank()) {
                    viewModel.attachIntruderSelfiePhoto(photoPath)
                }
            }
        }
    }

    fun launchBiometricPrompt() {
        BiometricVaultHelper.authenticate(
            context = context,
            title = if (isHindi) "प्राइवेसी वॉल्ट अनलॉक करें" else "Unlock Privacy Vault",
            subtitle = if (isHindi) "फ़िंगरप्रिंट या फ़ेस से सत्यापन करें" else "Verify fingerprint or face to unlock",
            negativeLabel = if (isHindi) "पिन / पैटर्न उपयोग करें" else "Use PIN / Pattern",
            onSuccess = { viewModel.unlockVaultViaBiometric() },
            onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
        )
    }

    LaunchedEffect(isPinSet, isUnlocked, vaultStealthCalcEnabled, vaultBiometricEnabled, biometricAvailable, lockoutSeconds) {
        if (isPinSet && !isUnlocked && !vaultStealthCalcEnabled && vaultBiometricEnabled && biometricAvailable && lockoutSeconds == 0 && !biometricAutoTriggered) {
            biometricAutoTriggered = true
            launchBiometricPrompt()
        } else if (isUnlocked) {
            biometricAutoTriggered = false
        }
    }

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
            activeVaultPhoto = null
            activeVaultDoc = null
            showVaultFullAudioPlayer = false
        }
    }

    val allVaultItems = remember(privateItems, isDecoyVault) {
        if (isDecoyVault) privateItems.filter { it.coverUrl == "decoy_visible" } else privateItems
    }

    // Play locked video natively inside secure Privacy Folder
    if (isUnlocked && activeVaultVideo != null) {
        val currentVideo = activeVaultVideo!!
        val vaultVideos = remember(allVaultItems) { allVaultItems.filter { it.isVideo } }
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
                viewModel.playVideoInBackground(currentVideo, 0L, isVaultPrivate = true)
                activeVaultVideo = null
                showVaultFullAudioPlayer = true
            },
            onBackgroundAudioPlayWithPosition = { currentPosMs, currentSpeed ->
                viewModel.saveVideoProgress(currentVideo.id, currentPosMs)
                viewModel.playVideoInBackground(currentVideo, currentPosMs, currentSpeed, isVaultPrivate = true)
                activeVaultVideo = null
                showVaultFullAudioPlayer = true
            }
        )
        return
    }

    // View encrypted photo natively inside PrivatePhotoViewerScreen
    if (isUnlocked && activeVaultPhoto != null) {
        val currentPhoto = activeVaultPhoto!!
        val vaultPhotos = remember(allVaultItems) { allVaultItems.filter { isVaultPhotoItem(it) } }
        PrivatePhotoViewerScreen(
            photos = vaultPhotos,
            initialPhoto = currentPhoto,
            accentColor = accentColor,
            isHindi = isHindi,
            isDecoyVault = isDecoyVault,
            onUnlock = { target ->
                viewModel.unlockItemsFromVault(listOf(target)) {
                    activeVaultPhoto = null
                    Toast.makeText(context, if (isHindi) "फ़ोटो वापस गैलरी में लाई गई" else "Restored photo to library", Toast.LENGTH_SHORT).show()
                }
            },
            onMoveToRecycleBin = { target ->
                viewModel.moveVaultItemsToRecycleBin(listOf(target)) {
                    activeVaultPhoto = null
                    Toast.makeText(context, if (isHindi) "रीसायकल बिन में भेजा गया (30 दिन सुरक्षित)" else "Moved to Recycle Bin (30 Days Safe)", Toast.LENGTH_SHORT).show()
                }
            },
            onDeletePermanently = { target ->
                viewModel.deleteVaultItemsPermanently(listOf(target)) {
                    activeVaultPhoto = null
                    Toast.makeText(context, if (isHindi) "हमेशा के लिए हटाया गया" else "Deleted permanently from device", Toast.LENGTH_SHORT).show()
                }
            },
            onShowInfo = { infoDialogItem = it },
            onBackClick = { activeVaultPhoto = null }
        )
        return
    }

    // View encrypted PDF / text document natively inside PrivateDocumentViewerScreen
    if (isUnlocked && activeVaultDoc != null) {
        val currentDoc = activeVaultDoc!!
        PrivateDocumentViewerScreen(
            item = currentDoc,
            accentColor = accentColor,
            isHindi = isHindi,
            isDecoyVault = isDecoyVault,
            onUnlock = { target ->
                viewModel.unlockItemsFromVault(listOf(target)) {
                    activeVaultDoc = null
                    Toast.makeText(context, if (isHindi) "दस्तावेज़ बाहर निकाला गया" else "Exported document to Downloads", Toast.LENGTH_SHORT).show()
                }
            },
            onMoveToRecycleBin = { target ->
                viewModel.moveVaultItemsToRecycleBin(listOf(target)) {
                    activeVaultDoc = null
                    Toast.makeText(context, if (isHindi) "रीसायकल बिन में भेजा गया" else "Moved to Recycle Bin (30 Days Safe)", Toast.LENGTH_SHORT).show()
                }
            },
            onDeletePermanently = { target ->
                viewModel.deleteVaultItemsPermanently(listOf(target)) {
                    activeVaultDoc = null
                    Toast.makeText(context, if (isHindi) "हमेशा के लिए हटाया गया" else "Deleted permanently from device", Toast.LENGTH_SHORT).show()
                }
            },
            onBackClick = { activeVaultDoc = null }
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

    // Full-screen media picker for hiding files (Videos, Songs, Photos, PDFs/Docs)
    if (isUnlocked && !isDecoyVault && showAddPicker) {
        PrivateFolderAddPickerScreen(
            publicMedia = allPublicMedia,
            customFolders = vaultCustomFolders,
            selectedTargetFolder = pickerTargetFolder,
            onSelectTargetFolder = { pickerTargetFolder = it },
            onCreateFolder = { viewModel.createVaultFolder(it) },
            onImportPhotosClick = {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onImportDocsClick = {
                docPickerLauncher.launch(arrayOf("application/pdf", "text/plain", "text/*"))
            },
            accentColor = accentColor,
            isHindi = isHindi,
            onConfirmLock = { chosen ->
                viewModel.lockItemsInVault(chosen, targetVaultFolder = pickerTargetFolder) { count ->
                    showAddPicker = false
                    val msg = if (isHindi) {
                        "$count फ़ाइलें एन्क्रिप्ट होकर वॉल्ट में छिपीं"
                    } else {
                        "Encrypted $count ${if (count == 1) "file" else "files"} into $pickerTargetFolder"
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

    val totalVaultBytes = remember(allVaultItems) {
        allVaultItems.sumOf { it.size.coerceAtLeast(0L) }
    }
    val vaultVideosCount = remember(allVaultItems) { allVaultItems.count { it.isVideo } }
    val vaultAudiosCount = remember(allVaultItems) { allVaultItems.count { isVaultAudioItem(it) } }
    val vaultPhotosCount = remember(allVaultItems) { allVaultItems.count { isVaultPhotoItem(it) } }
    val vaultDocsCount = remember(allVaultItems) { allVaultItems.count { isVaultDocItem(it) } }

    val availableFolders = remember(allVaultItems, vaultCustomFolders, isDecoyVault) {
        val base = if (isDecoyVault) emptyList() else vaultCustomFolders
        (base + allVaultItems.map { it.folderName.ifBlank { VaultCryptoStorageEngine.DEFAULT_VAULT_FOLDER } })
            .distinct()
            .sorted()
    }

    val visibleItems = remember(allVaultItems, vaultCategoryTab, selectedFolderFilter, searchQuery, sortOrder) {
        val byTab = when (vaultCategoryTab) {
            VaultCategoryTab.ALL -> allVaultItems
            VaultCategoryTab.VIDEOS -> allVaultItems.filter { it.isVideo }
            VaultCategoryTab.AUDIO -> allVaultItems.filter { isVaultAudioItem(it) }
            VaultCategoryTab.PHOTOS -> allVaultItems.filter { isVaultPhotoItem(it) }
            VaultCategoryTab.DOCS -> allVaultItems.filter { isVaultDocItem(it) }
        }
        val byFolder = if (selectedFolderFilter == null) {
            byTab
        } else {
            byTab.filter { it.folderName.ifBlank { VaultCryptoStorageEngine.DEFAULT_VAULT_FOLDER } == selectedFolderFilter }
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

    fun openVaultItem(item: MediaItem) {
        when {
            isVaultPhotoItem(item) -> activeVaultPhoto = item
            isVaultDocItem(item) -> activeVaultDoc = item
            item.isVideo -> {
                viewModel.pauseMusicForVideoPlayback()
                coroutineScope.launch {
                    activeVaultVideoInitialPosMs = viewModel.getVideoProgress(item.id)
                    activeVaultVideo = item
                }
            }
            else -> {
                viewModel.playMusic(item, isVaultPrivate = true)
                showVaultFullAudioPlayer = true
            }
        }
    }

    fun toggleSelection(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    val isSimpleMode = SimpleModeUiState.isEnabled
    val effectiveAccent = if (isSimpleMode) SimpleModeUiState.accentColor() else accentColor
    val effectiveBg = if (isSimpleMode) SimpleModeUiState.bgColor() else VaultPlateCanvasBg
    val effectiveSurface = if (isSimpleMode) SimpleModeUiState.surfaceColor() else VaultPlateSurface
    val effectiveCardBg = if (isSimpleMode) SimpleModeUiState.surfaceColor() else VaultPlateSurface
    val effectiveDivider = if (isSimpleMode) SimpleModeUiState.dividerColor() else VaultPlateBorder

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
                                selectedIds = if (allVisibleSelected) emptySet() else visibleItems.map { it.id }.toSet()
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("privacy_selection_all")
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
                                        text = if (isHindi) "प्राइवेसी वॉल्ट में खोजें..." else "Search hidden files...",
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
                                    cursorColor = effectiveAccent
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("privacy_search_input")
                            )
                        } else {
                            Column {
                                Text(
                                    text = if (!isUnlocked && vaultStealthCalcEnabled) {
                                        if (isHindi) "कैलकुलेटर" else "Calculator"
                                    } else {
                                        if (isHindi) "प्राइवेसी वॉल्ट" else "Privacy Vault"
                                    },
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 19.sp
                                )
                                if (isUnlocked) {
                                    val countLabel = if (isHindi) "${allVaultItems.size} फ़ाइलें" else "${allVaultItems.size} ${if (allVaultItems.size == 1) "file" else "files"}"
                                    Text(
                                        text = if (isDecoyVault) {
                                            "$countLabel • ${if (isHindi) "सुरक्षित स्थान" else "Protected Space"}"
                                        } else {
                                            "$countLabel • ${formatPickerBytes(totalVaultBytes)} • AES-256"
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
                                        onClick = { showVaultTrashDialog = true },
                                        modifier = Modifier.testTag("privacy_trash_button")
                                    ) {
                                        Icon(Icons.Default.DeleteSweep, contentDescription = "Vault Recycle Bin", tint = Color.White)
                                    }
                                    if (vaultTrashItems.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(top = 10.dp, end = 10.dp)
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(HybridGold)
                                        )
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
                    shape = RoundedCornerShape(12.dp),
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
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    val targets = allVaultItems.filter { it.id in selectedIds }
                                    viewModel.unlockItemsFromVault(targets) { count ->
                                        selectedIds = emptySet()
                                        Toast.makeText(
                                            context,
                                            if (isHindi) "$count फ़ाइलें अनलॉक हुईं" else "Restored $count file(s)",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("privacy_batch_unlock_btn"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = HybridGold, contentColor = Color.Black)
                            ) {
                                Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isHindi) "अनलॉक" else "Unlock", fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = {
                                    moveTargetItems = allVaultItems.filter { it.id in selectedIds }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("privacy_batch_move_btn"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp)
                            ) {
                                Icon(Icons.Default.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isHindi) "फ़ोल्डर" else "Folder", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = {
                                    val targets = allVaultItems.filter { it.id in selectedIds }
                                    viewModel.moveVaultItemsToRecycleBin(targets) { count ->
                                        selectedIds = emptySet()
                                        Toast.makeText(
                                            context,
                                            if (isHindi) "$count बिन में भेजे गए" else "Moved $count to Recycle Bin",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("privacy_batch_recycle_btn"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp)
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = HybridGold, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isHindi) "बिन" else "Bin 30d", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    val targets = allVaultItems.filter { it.id in selectedIds }
                                    viewModel.deleteVaultItemsPermanently(targets) { count ->
                                        selectedIds = emptySet()
                                        Toast.makeText(
                                            context,
                                            if (isHindi) "$count स्थायी रूप से हटे" else "Deleted $count permanently",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("privacy_batch_delete_btn"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = HybridCoralRed, contentColor = Color.White)
                            ) {
                                Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isHindi) "हटाएँ" else "Delete", fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, maxLines = 1)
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
                if (setupLockMode == VaultLockType.PATTERN) {
                    PrivateFolderPatternLockPad(
                        title = if (setupStep == 1) {
                            if (isHindi) "प्राइवेसी पैटर्न बनाएँ" else "Set Privacy Pattern"
                        } else {
                            if (isHindi) "पैटर्न की पुष्टि करें" else "Confirm Your Pattern"
                        },
                        subtitle = if (setupStep == 1) {
                            if (isHindi) "कम से कम 4 बिंदुओं को जोड़ें" else "Connect at least 4 dots to protect your private files"
                        } else {
                            if (isHindi) "पुष्टि करने के लिए वही पैटर्न दोबारा बनाएँ" else "Draw the same pattern again to confirm"
                        },
                        stepBadge = if (setupStep == 1) {
                            if (isHindi) "चरण 1 / 2" else "Step 1 of 2"
                        } else {
                            if (isHindi) "चरण 2 / 2" else "Step 2 of 2"
                        },
                        errorMessage = keypadErrorMessage,
                        errorTrigger = errorShakeTrigger,
                        accentColor = accentColor,
                        isHindi = isHindi,
                        onPatternComplete = { nodes ->
                            if (nodes.size < 4) {
                                keypadErrorMessage = if (isHindi) "कम से कम 4 बिंदु जोड़ें" else "Connect at least 4 dots"
                                errorShakeTrigger++
                            } else if (setupStep == 1) {
                                setupFirstPattern = nodes
                                keypadErrorMessage = null
                                setupStep = 2
                            } else if (nodes == setupFirstPattern) {
                                viewModel.setupVaultPattern(nodes)
                                Toast.makeText(
                                    context,
                                    if (isHindi) "प्राइवेसी पैटर्न तैयार है!" else "Privacy Vault Ready!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                keypadErrorMessage = if (isHindi) "पैटर्न मैच नहीं हुआ" else "Patterns did not match. Try again."
                                setupStep = 1
                                setupFirstPattern = emptyList()
                                errorShakeTrigger++
                            }
                        },
                        secondaryActionLabel = if (isHindi) "4-अंक पिन का उपयोग करें" else "Switch to 4-Digit PIN Setup",
                        onSecondaryActionClick = {
                            setupLockMode = VaultLockType.PIN_4
                            setupStep = 1
                            pinDigits = ""
                            keypadErrorMessage = null
                        }
                    )
                } else {
                    val targetLen = if (setupLockMode == VaultLockType.PIN_6) 6 else 4
                    PrivateFolderPinPad(
                        title = if (setupStep == 1) {
                            if (isHindi) "प्राइवेसी पिन बनाएँ" else "Set Privacy PIN"
                        } else {
                            if (isHindi) "पिन की पुष्टि करें" else "Confirm Your PIN"
                        },
                        subtitle = if (setupStep == 1) {
                            if (isHindi) "अपने निजी वीडियो, फ़ोटो और PDF छिपाने के लिए $targetLen अंकों का पिन चुनें"
                            else "Create a $targetLen-digit PIN to encrypt your private videos, music, photos & PDFs"
                        } else {
                            if (isHindi) "पुष्टि करने के लिए वही $targetLen अंकों का पिन फिर से डालें"
                            else "Re-enter the same $targetLen-digit PIN to confirm"
                        },
                        stepBadge = if (setupStep == 1) {
                            if (isHindi) "चरण 1 / 2" else "Step 1 of 2"
                        } else {
                            if (isHindi) "चरण 2 / 2" else "Step 2 of 2"
                        },
                        pinDigits = pinDigits,
                        pinLength = targetLen,
                        errorMessage = keypadErrorMessage,
                        errorTrigger = errorShakeTrigger,
                        accentColor = accentColor,
                        isHindi = isHindi,
                        onDigitPress = { digit ->
                            if (pinDigits.length < targetLen) {
                                pinDigits += digit
                                keypadErrorMessage = null
                                if (pinDigits.length == targetLen) {
                                    if (pinDigits == FakeVaultHelper.DECOY_PIN || pinDigits == FakeVaultHelper.DECOY_PIN_6) {
                                        keypadErrorMessage = if (isHindi) "$pinDigits मान्य नहीं है, कोई और पिन चुनें" else "$pinDigits is reserved for Decoy Vault. Choose another PIN."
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
                                            if (isHindi) "प्राइवेसी वॉल्ट तैयार है!" else "Privacy Vault Ready!",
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
                        onClearPin = { pinDigits = "" },
                        secondaryActionLabel = when (setupLockMode) {
                            VaultLockType.PIN_4 -> if (isHindi) "6-अंक पिन या पैटर्न चुनें" else "Switch to 6-Digit PIN"
                            else -> if (isHindi) "पैटर्न लॉक का उपयोग करें" else "Switch to Pattern Lock"
                        },
                        onSecondaryActionClick = {
                            setupLockMode = if (setupLockMode == VaultLockType.PIN_4) VaultLockType.PIN_6 else VaultLockType.PATTERN
                            setupStep = 1
                            pinDigits = ""
                            setupFirstPin = ""
                            keypadErrorMessage = null
                        }
                    )
                }
            } else if (!isUnlocked) {
                val isLockedOut = lockoutSeconds > 0
                when {
                    vaultStealthCalcEnabled -> {
                        PrivateFolderStealthCalculatorPad(
                            accentColor = accentColor,
                            isLockedOut = isLockedOut,
                            lockoutSeconds = lockoutSeconds,
                            showBiometricButton = vaultBiometricEnabled && biometricAvailable,
                            isHindi = isHindi,
                            onVerifyStealthPin = { candidate, callback ->
                                viewModel.verifyVaultPin(candidate, callback)
                            },
                            onBiometricClick = { launchBiometricPrompt() },
                            onForgotPinClick = { showForgotPinDialog = true }
                        )
                    }
                    vaultLockType == VaultLockType.PATTERN -> {
                        PrivateFolderPatternLockPad(
                            title = if (isLockedOut) {
                                if (isHindi) "अस्थायी रूप से लॉक (${lockoutSeconds}s)" else "Temporarily Locked (${lockoutSeconds}s)"
                            } else {
                                if (isHindi) "प्राइवेसी पैटर्न बनाएँ" else "Draw Privacy Pattern"
                            },
                            subtitle = if (isLockedOut) {
                                if (isHindi) "बहुत अधिक गलत प्रयास! ${lockoutSeconds} सेकंड प्रतीक्षा करें।"
                                else "Too many incorrect attempts. Wait ${lockoutSeconds}s."
                            } else {
                                if (isHindi) "अपने छिपे हुए मीडिया को अनलॉक करने के लिए पैटर्न बनाएँ"
                                else "Draw your pattern to unlock your encrypted vault"
                            },
                            errorMessage = if (isLockedOut) null else keypadErrorMessage,
                            errorTrigger = errorShakeTrigger,
                            accentColor = accentColor,
                            isLockedOut = isLockedOut,
                            showForgotPin = true,
                            showBiometricButton = vaultBiometricEnabled && biometricAvailable,
                            isHindi = isHindi,
                            onPatternComplete = { nodes ->
                                if (isLockedOut) return@PrivateFolderPatternLockPad
                                viewModel.verifyVaultPattern(nodes) { matched ->
                                    if (!matched) {
                                        keypadErrorMessage = if (isHindi) "गलत पैटर्न! फिर से कोशिश करें" else "Incorrect pattern. Try again."
                                        errorShakeTrigger++
                                    }
                                }
                            },
                            onBiometricClick = { launchBiometricPrompt() },
                            onForgotPinClick = { showForgotPinDialog = true }
                        )
                    }
                    else -> {
                        val expectedLen = vaultLockType.expectedDigits.coerceIn(4, 6)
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
                                if (isHindi) "अपने छिपे हुए वीडियो, गाने, फ़ोटो और दस्तावेज़ देखने के लिए अनलॉक करें"
                                else "Unlock to access your encrypted videos, music, photos & docs"
                            },
                            pinDigits = pinDigits,
                            pinLength = expectedLen,
                            errorMessage = if (isLockedOut) null else keypadErrorMessage,
                            errorTrigger = errorShakeTrigger,
                            accentColor = accentColor,
                            isLockedOut = isLockedOut,
                            showForgotPin = true,
                            showBiometricButton = vaultBiometricEnabled && biometricAvailable,
                            isHindi = isHindi,
                            onDigitPress = { digit ->
                                if (isLockedOut) return@PrivateFolderPinPad
                                if (pinDigits.length < expectedLen) {
                                    pinDigits += digit
                                    keypadErrorMessage = null
                                    if (pinDigits.length == expectedLen) {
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
                            onBiometricClick = { launchBiometricPrompt() },
                            onForgotPinClick = { showForgotPinDialog = true }
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Architectural Matte Telemetry Plate
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(effectiveSurface)
                            .border(1.dp, effectiveDivider, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(effectiveAccent.copy(alpha = 0.14f))
                                .border(1.dp, effectiveAccent.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = effectiveAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isHindi) "AES-256-CTR एन्क्रिप्टेड प्लेट" else "AES-256-CTR SANDBOX",
                                color = effectiveAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.8.sp
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (isHindi) {
                                    "${allVaultItems.size} फ़ाइलें • ${formatPickerBytes(totalVaultBytes)} • ${availableFolders.size} फ़ोल्डर"
                                } else {
                                    "${allVaultItems.size} files • ${formatPickerBytes(totalVaultBytes)} • ${availableFolders.size} folders"
                                },
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            color = effectiveBg,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, effectiveDivider)
                        ) {
                            Text(
                                text = "LOCKED",
                                color = effectiveAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Gentle one-time security question notice plate if not yet configured
                    if (!isDecoyVault && recoveryQuestion.isBlank() && !dismissedRecoveryBanner) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(effectiveSurface)
                                .border(1.dp, effectiveAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .clickable { showRecoverySetupDialog = true }
                                .padding(start = 12.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = effectiveAccent,
                                modifier = Modifier.size(18.dp)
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

                    // Category Plate Strip: All | Videos | Music | Photos | Docs
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            VaultCategoryChip(
                                label = if (isHindi) "सभी (${allVaultItems.size})" else "All (${allVaultItems.size})",
                                selected = vaultCategoryTab == VaultCategoryTab.ALL,
                                accent = effectiveAccent,
                                testTag = "vault_tab_all",
                                onClick = { vaultCategoryTab = VaultCategoryTab.ALL }
                            )
                        }
                        item {
                            VaultCategoryChip(
                                label = if (isHindi) "वीडियो ($vaultVideosCount)" else "Videos ($vaultVideosCount)",
                                selected = vaultCategoryTab == VaultCategoryTab.VIDEOS,
                                accent = if (isSimpleMode) effectiveAccent else HybridCyan,
                                testTag = "vault_tab_videos",
                                onClick = { vaultCategoryTab = VaultCategoryTab.VIDEOS }
                            )
                        }
                        item {
                            VaultCategoryChip(
                                label = if (isHindi) "गाने ($vaultAudiosCount)" else "Music ($vaultAudiosCount)",
                                selected = vaultCategoryTab == VaultCategoryTab.AUDIO,
                                accent = if (isSimpleMode) effectiveAccent else HybridGold,
                                testTag = "vault_tab_audio",
                                onClick = { vaultCategoryTab = VaultCategoryTab.AUDIO }
                            )
                        }
                        item {
                            VaultCategoryChip(
                                label = if (isHindi) "फ़ोटो ($vaultPhotosCount)" else "Photos ($vaultPhotosCount)",
                                selected = vaultCategoryTab == VaultCategoryTab.PHOTOS,
                                accent = if (isSimpleMode) effectiveAccent else HybridEmerald,
                                testTag = "vault_tab_photos",
                                onClick = { vaultCategoryTab = VaultCategoryTab.PHOTOS }
                            )
                        }
                        item {
                            VaultCategoryChip(
                                label = if (isHindi) "दस्तावेज़ ($vaultDocsCount)" else "Docs ($vaultDocsCount)",
                                selected = vaultCategoryTab == VaultCategoryTab.DOCS,
                                accent = if (isSimpleMode) effectiveAccent else HybridGold,
                                testTag = "vault_tab_docs",
                                onClick = { vaultCategoryTab = VaultCategoryTab.DOCS }
                            )
                        }
                    }

                    // Vault Folder Plates + New Folder plate
                    if (!isDecoyVault) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                val selected = selectedFolderFilter == null
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) effectiveAccent.copy(alpha = 0.16f) else effectiveSurface)
                                        .border(
                                            1.dp,
                                            if (selected) effectiveAccent else effectiveDivider,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable { selectedFolderFilter = null }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (isHindi) "सभी फ़ोल्डर" else "All Folders",
                                        color = if (selected) effectiveAccent else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                                    )
                                }
                            }
                            items(availableFolders, key = { it }) { folder ->
                                val isSelected = selectedFolderFilter == folder
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSelected) effectiveAccent.copy(alpha = 0.16f) else effectiveSurface)
                                        .border(
                                            1.dp,
                                            if (isSelected) effectiveAccent else effectiveDivider,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable { selectedFolderFilter = if (isSelected) null else folder }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = if (isSelected) effectiveAccent else HybridTextSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = folder,
                                        color = if (isSelected) effectiveAccent else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                            item {
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(effectiveSurface)
                                        .border(1.dp, effectiveAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                        .clickable { showCreateFolderDialog = true }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("vault_new_folder_chip"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CreateNewFolder,
                                        contentDescription = "New Folder",
                                        tint = effectiveAccent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = if (isHindi) "+ नया फ़ोल्डर" else "+ Folder",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = effectiveAccent
                                    )
                                }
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
                                    isDecoyVault = isDecoyVault,
                                    accentColor = effectiveAccent,
                                    isHindi = isHindi,
                                    onClick = {
                                        if (isSelectionMode) {
                                            toggleSelection(item.id)
                                        } else {
                                            openVaultItem(item)
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        toggleSelection(item.id)
                                    },
                                    onMoveFolder = { moveTargetItems = listOf(item) },
                                    onToggleDecoySafe = {
                                        val next = item.coverUrl != "decoy_visible"
                                        viewModel.setVaultItemsDecoyVisible(listOf(item), next) {
                                            Toast.makeText(
                                                context,
                                                if (next) {
                                                    if (isHindi) "डेकॉय वॉल्ट में जोड़ा गया" else "Marked visible in Decoy Vault"
                                                } else {
                                                    if (isHindi) "डेकॉय वॉल्ट से हटाया गया" else "Removed from Decoy Vault"
                                                },
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    onUnlock = {
                                        viewModel.unlockItemsFromVault(listOf(item)) {
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "वापस गैलरी में अनलॉक किया गया" else "Restored to public library",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    onMoveToRecycleBin = {
                                        viewModel.moveVaultItemsToRecycleBin(listOf(item)) {
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "रीसायकल बिन में भेजा गया (30 दिन सुरक्षित)" else "Moved to Recycle Bin (30 Days Safe)",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    onDeletePermanently = {
                                        viewModel.deleteVaultItemsPermanently(listOf(item)) {
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "हमेशा के लिए हटाया गया" else "Deleted permanently from device",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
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
                                    isDecoyVault = isDecoyVault,
                                    accentColor = effectiveAccent,
                                    isHindi = isHindi,
                                    onClick = {
                                        if (isSelectionMode) {
                                            toggleSelection(item.id)
                                        } else {
                                            openVaultItem(item)
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        toggleSelection(item.id)
                                    },
                                    onMoveFolder = { moveTargetItems = listOf(item) },
                                    onToggleDecoySafe = {
                                        val next = item.coverUrl != "decoy_visible"
                                        viewModel.setVaultItemsDecoyVisible(listOf(item), next) {
                                            Toast.makeText(
                                                context,
                                                if (next) {
                                                    if (isHindi) "डेकॉय वॉल्ट में जोड़ा गया" else "Marked visible in Decoy Vault"
                                                } else {
                                                    if (isHindi) "डेकॉय वॉल्ट से हटाया गया" else "Removed from Decoy Vault"
                                                },
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    onUnlock = {
                                        viewModel.unlockItemsFromVault(listOf(item)) {
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "वापस गैलरी में अनलॉक किया गया" else "Restored to public library",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    onMoveToRecycleBin = {
                                        viewModel.moveVaultItemsToRecycleBin(listOf(item)) {
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "रीसायकल बिन में भेजा गया (30 दिन सुरक्षित)" else "Moved to Recycle Bin (30 Days Safe)",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    onDeletePermanently = {
                                        viewModel.deleteVaultItemsPermanently(listOf(item)) {
                                            Toast.makeText(
                                                context,
                                                if (isHindi) "हमेशा के लिए हटाया गया" else "Deleted permanently from device",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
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
            lockType = vaultLockType,
            hasPatternConfigured = viewModel.hasVaultPatternConfigured(),
            hasCustomDecoyPin = viewModel.hasCustomDecoyPin(),
            biometricAvailable = biometricAvailable,
            biometricEnabled = vaultBiometricEnabled,
            autoLockTimeout = vaultAutoLockTimeout,
            stealthCalcEnabled = vaultStealthCalcEnabled,
            panicShakeLock = panicShakeLock,
            flipToLockEnabled = vaultFlipToLockEnabled,
            intruderSelfieEnabled = vaultIntruderSelfieEnabled,
            hasRecoveryQuestion = viewModel.hasVaultRecoveryQuestion(),
            intruderCount = intruderLogs.size,
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onSelectLockType = { nextType ->
                if (nextType == VaultLockType.PATTERN && !viewModel.hasVaultPatternConfigured()) {
                    showSettingsDialog = false
                    showPatternSetupDialog = true
                } else {
                    viewModel.setVaultLockType(nextType)
                }
            },
            onChangePin = {
                showSettingsDialog = false
                showChangePinDialog = true
            },
            onSetupPattern = {
                showSettingsDialog = false
                showPatternSetupDialog = true
            },
            onSetupDecoyPin = {
                showSettingsDialog = false
                showCustomDecoyDialog = true
            },
            onSetupRecovery = {
                showSettingsDialog = false
                showRecoverySetupDialog = true
            },
            onToggleBiometric = { viewModel.toggleVaultBiometric() },
            onSelectAutoLockTimeout = { timeout -> viewModel.setVaultAutoLockTimeout(timeout) },
            onToggleStealthCalc = { viewModel.toggleVaultStealthCalculator() },
            onTogglePanicShake = { viewModel.togglePanicShakeVaultLock() },
            onToggleFlipToLock = { viewModel.toggleVaultFlipToLock() },
            onToggleIntruderSelfie = {
                if (vaultIntruderSelfieEnabled) {
                    viewModel.setVaultIntruderSelfieEnabled(false)
                } else if (IntruderSelfieHelper.hasCameraPermission(context)) {
                    viewModel.setVaultIntruderSelfieEnabled(true)
                } else {
                    cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
                }
            },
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

    if (showPatternSetupDialog) {
        VaultPatternSetupDialog(
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onSavePattern = { nodes ->
                viewModel.setupVaultPattern(nodes)
                showPatternSetupDialog = false
                Toast.makeText(
                    context,
                    if (isHindi) "नया पैटर्न सेव हो गया!" else "Pattern Lock updated!",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showPatternSetupDialog = false }
        )
    }

    if (showCustomDecoyDialog) {
        VaultCustomDecoyPinDialog(
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onSaveDecoyPin = { decoy -> viewModel.setCustomDecoyPin(decoy) },
            onSuccess = {
                showCustomDecoyDialog = false
                Toast.makeText(
                    context,
                    if (isHindi) "कस्टम डेकॉय पिन सेव हो गया!" else "Custom Decoy Vault PIN saved!",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showCustomDecoyDialog = false }
        )
    }

    if (showCreateFolderDialog) {
        VaultCreateFolderDialog(
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onCreate = { name ->
                viewModel.createVaultFolder(name)
                showCreateFolderDialog = false
                selectedFolderFilter = name
                Toast.makeText(
                    context,
                    if (isHindi) "फ़ोल्डर '$name' बन गया" else "Created folder '$name'",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showCreateFolderDialog = false }
        )
    }

    moveTargetItems?.let { targets ->
        VaultFolderPickerDialog(
            folders = availableFolders,
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onSelectFolder = { folder ->
                viewModel.moveVaultItemsToFolder(targets, folder) {
                    moveTargetItems = null
                    selectedIds = emptySet()
                    Toast.makeText(
                        context,
                        if (isHindi) "$folder में ले जाया गया" else "Moved to $folder",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onCreateNewFolderClick = {
                moveTargetItems = null
                showCreateFolderDialog = true
            },
            onDismiss = { moveTargetItems = null }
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
            vaultLockType = vaultLockType,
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
                    if (isHindi) "नया पिन सेट हो गया!" else "New PIN set & Privacy Vault unlocked!",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onSwitchToPatternSetup = {
                showForgotPinDialog = false
                pinDigits = ""
                keypadErrorMessage = null
                showPatternSetupDialog = true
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

    if (showVaultTrashDialog && isUnlocked && !isDecoyVault) {
        PrivateFolderVaultTrashDialog(
            trashItems = vaultTrashItems,
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onRestoreAll = {
                val all = vaultTrashItems.map { it.mediaItem }
                viewModel.restoreVaultTrashItems(all) { count ->
                    Toast.makeText(
                        context,
                        if (isHindi) "$count फ़ाइलें वॉल्ट में वापस आ गईं" else "Restored $count item(s) to Vault",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onRestoreItem = { item ->
                viewModel.restoreVaultTrashItems(listOf(item)) {
                    Toast.makeText(
                        context,
                        if (isHindi) "वॉल्ट में वापस लाया गया" else "Restored ${item.cleanTitle} to Vault",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onDeletePermanently = { item ->
                viewModel.deleteVaultTrashItemsPermanently(listOf(item)) {
                    Toast.makeText(
                        context,
                        if (isHindi) "हमेशा के लिए हटाया गया" else "Deleted permanently",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onEmptyAll = {
                val all = vaultTrashItems.map { it.mediaItem }
                viewModel.deleteVaultTrashItemsPermanently(all) { count ->
                    Toast.makeText(
                        context,
                        if (isHindi) "$count फ़ाइलें हमेशा के लिए हटाई गईं" else "Permanently shredded $count item(s)",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onDismiss = { showVaultTrashDialog = false }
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
    isDecoyVault: Boolean,
    accentColor: Color,
    isHindi: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoveFolder: () -> Unit,
    onToggleDecoySafe: () -> Unit,
    onUnlock: () -> Unit,
    onMoveToRecycleBin: () -> Unit,
    onDeletePermanently: () -> Unit,
    onShowInfo: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val simpleMode = SimpleModeUiState.isEnabled
    val cardAccent = if (simpleMode) SimpleModeUiState.accentColor() else accentColor
    val isPhoto = isVaultPhotoItem(item)
    val isDoc = isVaultDocItem(item)
    val isDecoySafe = item.coverUrl == "decoy_visible"
    val itemAccent = when {
        simpleMode -> SimpleModeUiState.accentColor()
        item.isVideo -> HybridCyan
        isDoc -> HybridGold
        else -> HybridEmerald
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    isSelected -> cardAccent.copy(alpha = 0.16f)
                    simpleMode -> SimpleModeUiState.surfaceColor()
                    else -> VaultPlateSurface
                }
            )
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = when {
                    isSelected -> cardAccent
                    simpleMode -> SimpleModeUiState.dividerColor()
                    else -> VaultPlateBorder
                },
                shape = RoundedCornerShape(12.dp)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
        ) {
            if (isDoc) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(itemAccent.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (item.format.equals("pdf", ignoreCase = true)) Icons.Default.PictureAsPdf else Icons.Default.Description,
                        contentDescription = null,
                        tint = itemAccent,
                        modifier = Modifier.size(38.dp)
                    )
                }
            } else {
                GuaranteedAlbumArt(
                    mediaPath = item.path,
                    title = item.cleanTitle,
                    isVideo = item.isVideo,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp,
                    accentColor = itemAccent
                )
            }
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
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(VaultPlateCanvasBg.copy(alpha = 0.85f))
                    .border(0.8.dp, itemAccent.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = when {
                        isPhoto -> "PHOTO"
                        isDoc -> item.format.uppercase()
                        item.isVideo -> item.resolution.uppercase()
                        else -> item.format.uppercase()
                    },
                    color = itemAccent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            if (isSelectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(24.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSelected) cardAccent else VaultPlateCanvasBg.copy(alpha = 0.75f))
                        .border(1.5.dp, if (isSelected) cardAccent else Color.White.copy(alpha = 0.7f), RoundedCornerShape(6.dp)),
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
                        .clip(RoundedCornerShape(6.dp))
                        .background(VaultPlateCanvasBg.copy(alpha = 0.82f))
                        .border(0.8.dp, VaultPlateBorder, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isDecoySafe && !isDecoyVault) Icons.Default.TheaterComedy else Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (isDecoySafe && !isDecoyVault) HybridGold else cardAccent,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
            Icon(
                imageVector = when {
                    isPhoto -> Icons.Default.Image
                    isDoc -> Icons.Default.Description
                    item.isVideo -> Icons.Default.PlayCircleFilled
                    else -> Icons.Default.MusicNote
                },
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(7.dp)
                    .size(18.dp)
            )
            if (!isPhoto && !isDoc) {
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
        }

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
            if (!isSelectionMode && !isDecoyVault) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("vault_item_menu_${item.id}")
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
                        isDecoySafe = isDecoySafe,
                        accentColor = cardAccent,
                        onDismiss = { menuExpanded = false },
                        onPlay = {
                            menuExpanded = false
                            onClick()
                        },
                        onMoveFolder = {
                            menuExpanded = false
                            onMoveFolder()
                        },
                        onToggleDecoySafe = {
                            menuExpanded = false
                            onToggleDecoySafe()
                        },
                        onUnlock = {
                            menuExpanded = false
                            onUnlock()
                        },
                        onMoveToRecycleBin = {
                            menuExpanded = false
                            onMoveToRecycleBin()
                        },
                        onDeletePermanently = {
                            menuExpanded = false
                            onDeletePermanently()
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
    isDecoyVault: Boolean,
    accentColor: Color,
    isHindi: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoveFolder: () -> Unit,
    onToggleDecoySafe: () -> Unit,
    onUnlock: () -> Unit,
    onMoveToRecycleBin: () -> Unit,
    onDeletePermanently: () -> Unit,
    onShowInfo: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val simpleMode = SimpleModeUiState.isEnabled
    val cardAccent = if (simpleMode) SimpleModeUiState.accentColor() else accentColor
    val isPhoto = isVaultPhotoItem(item)
    val isDoc = isVaultDocItem(item)
    val isDecoySafe = item.coverUrl == "decoy_visible"
    val itemAccent = when {
        simpleMode -> SimpleModeUiState.accentColor()
        item.isVideo -> HybridCyan
        isDoc -> HybridGold
        else -> HybridEmerald
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    isSelected -> cardAccent.copy(alpha = 0.16f)
                    simpleMode -> SimpleModeUiState.surfaceColor()
                    else -> VaultPlateSurface
                }
            )
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = when {
                    isSelected -> cardAccent
                    simpleMode -> SimpleModeUiState.dividerColor()
                    else -> VaultPlateBorder
                },
                shape = RoundedCornerShape(12.dp)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = if (item.isVideo) 88.dp else 58.dp, height = 56.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(0.8.dp, VaultPlateBorder, RoundedCornerShape(8.dp))
        ) {
            if (isDoc) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(itemAccent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (item.format.equals("pdf", ignoreCase = true)) Icons.Default.PictureAsPdf else Icons.Default.Description,
                        contentDescription = null,
                        tint = itemAccent,
                        modifier = Modifier.size(26.dp)
                    )
                }
            } else {
                GuaranteedAlbumArt(
                    mediaPath = item.path,
                    title = item.cleanTitle,
                    isVideo = item.isVideo,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 8.dp,
                    accentColor = itemAccent
                )
            }
            if (!isPhoto && !isDoc) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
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
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isSelected) cardAccent else Color.Transparent)
                    .border(1.5.dp, if (isSelected) cardAccent else Color.White.copy(alpha = 0.45f), RoundedCornerShape(6.dp)),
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
        } else if (!isDecoyVault) {
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("vault_item_menu_${item.id}")
                ) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "Options",
                        tint = if (simpleMode) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary
                    )
                }
                VaultItemOverflowMenu(
                    expanded = menuExpanded,
                    isHindi = isHindi,
                    isDecoySafe = isDecoySafe,
                    accentColor = cardAccent,
                    onDismiss = { menuExpanded = false },
                    onPlay = {
                        menuExpanded = false
                        onClick()
                    },
                    onMoveFolder = {
                        menuExpanded = false
                        onMoveFolder()
                    },
                    onToggleDecoySafe = {
                        menuExpanded = false
                        onToggleDecoySafe()
                    },
                    onUnlock = {
                        menuExpanded = false
                        onUnlock()
                    },
                    onMoveToRecycleBin = {
                        menuExpanded = false
                        onMoveToRecycleBin()
                    },
                    onDeletePermanently = {
                        menuExpanded = false
                        onDeletePermanently()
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
    isDecoySafe: Boolean,
    accentColor: Color,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onMoveFolder: () -> Unit,
    onToggleDecoySafe: () -> Unit,
    onUnlock: () -> Unit,
    onMoveToRecycleBin: () -> Unit,
    onDeletePermanently: () -> Unit,
    onProperties: () -> Unit
) {
    val isSimple = SimpleModeUiState.isEnabled
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else HybridCardBg
    ) {
        DropdownMenuItem(
            text = { Text(if (isHindi) "खोलें / चलाएँ" else "Open / Play", color = Color.White) },
            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = accentColor) },
            onClick = onPlay
        )
        DropdownMenuItem(
            text = { Text(if (isHindi) "फ़ोल्डर में ले जाएँ" else "Move to Folder", color = Color.White) },
            leadingIcon = { Icon(Icons.Default.DriveFileMove, contentDescription = null, tint = accentColor) },
            onClick = onMoveFolder
        )
        DropdownMenuItem(
            text = {
                Text(
                    text = if (isDecoySafe) {
                        if (isHindi) "डेकॉय वॉल्ट से हटाएँ" else "Hide from Decoy Vault"
                    } else {
                        if (isHindi) "डेकॉय वॉल्ट में दिखाएँ" else "Show in Decoy Vault"
                    },
                    color = Color.White
                )
            },
            leadingIcon = { Icon(Icons.Default.TheaterComedy, contentDescription = null, tint = HybridGold) },
            onClick = onToggleDecoySafe
        )
        DropdownMenuItem(
            text = { Text(if (isHindi) "अनलॉक करें (वापस लाएँ)" else "Unlock & Restore", color = HybridGold) },
            leadingIcon = { Icon(Icons.Default.LockOpen, contentDescription = null, tint = HybridGold) },
            onClick = onUnlock
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        DropdownMenuItem(
            text = {
                Text(
                    text = if (isHindi) "रीसायकल बिन (30 दिन सुरक्षित)" else "Move to Recycle Bin (30 Days Safe)",
                    color = HybridGold
                )
            },
            leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = HybridGold) },
            onClick = onMoveToRecycleBin
        )
        DropdownMenuItem(
            text = {
                Text(
                    text = if (isHindi) "फ़ोन से हमेशा के लिए हटाएँ" else "Permanent Delete from Phone",
                    color = HybridCoralRed
                )
            },
            leadingIcon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = HybridCoralRed) },
            onClick = onDeletePermanently
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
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
    label: String,
    selected: Boolean,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val isSimple = SimpleModeUiState.isEnabled
    val surfaceColor = if (isSimple) SimpleModeUiState.surfaceColor() else VaultPlateSurface
    val borderColor = if (isSimple) SimpleModeUiState.dividerColor() else VaultPlateBorder
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.18f) else surfaceColor)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) accent else borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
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
    val isSimple = SimpleModeUiState.isEnabled
    val plateSurface = if (isSimple) SimpleModeUiState.surfaceColor() else VaultPlateSurface
    val plateBorder = if (isSimple) SimpleModeUiState.dividerColor() else VaultPlateBorder
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(plateSurface)
                .border(1.dp, plateBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 24.dp, vertical = 28.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accentColor.copy(alpha = 0.12f))
                    .border(1.dp, accentColor.copy(alpha = 0.40f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (hasSearchQuery) Icons.Default.SearchOff else Icons.Default.Shield,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = when {
                    hasSearchQuery -> if (isHindi) "कोई फ़ाइल नहीं मिली" else "No matching files"
                    else -> if (isHindi) "प्राइवेसी वॉल्ट खाली है" else "Your Privacy Vault is Empty"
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
                        "अपने निजी वीडियो, गाने, फ़ोटो और PDF दस्तावेज़ AES-256 लॉक के पीछे सुरक्षित रखें।"
                    } else {
                        "Hide personal videos, music, photos & PDF docs inside your AES-256 encrypted vault."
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
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = contrastContentColor(accentColor)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("privacy_empty_add_btn")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isHindi) "वीडियो, फ़ोटो और PDF जोड़ें" else "Add Videos, Photos & Docs",
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}
