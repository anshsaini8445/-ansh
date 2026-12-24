package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MediaItem
import com.example.helpers.VaultCryptoStorageEngine
import com.example.ui.components.GuaranteedAlbumArt
import com.example.ui.components.SimpleModeUiState
import com.example.ui.theme.*
import java.util.Locale

private enum class PickerBrowseTab {
    FOLDERS, VIDEOS, SONGS
}

private data class PickerFolderGroup(
    val folderName: String,
    val items: List<MediaItem>,
    val totalBytes: Long
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrivateFolderAddPickerScreen(
    publicMedia: List<MediaItem>,
    customFolders: List<String>,
    selectedTargetFolder: String,
    onSelectTargetFolder: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onImportPhotosClick: () -> Unit,
    onImportDocsClick: () -> Unit,
    accentColor: Color,
    isHindi: Boolean,
    onConfirmLock: (List<MediaItem>) -> Unit,
    onClose: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var activeTab by remember { mutableStateOf(PickerBrowseTab.FOLDERS) }
    var openedFolderName by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }

    val isSimple = SimpleModeUiState.isEnabled
    val effectiveAccent = if (isSimple) SimpleModeUiState.accentColor() else accentColor
    val effectiveBg = if (isSimple) SimpleModeUiState.bgColor() else VaultPlateCanvasBg
    val effectiveSurface = if (isSimple) SimpleModeUiState.surfaceColor() else VaultPlateSurface
    val effectiveCardBg = if (isSimple) SimpleModeUiState.surfaceColor() else VaultPlateSurface
    val effectiveDivider = if (isSimple) SimpleModeUiState.dividerColor() else VaultPlateBorder

    BackHandler {
        when {
            searchOpen -> {
                searchOpen = false
                searchQuery = ""
            }
            openedFolderName != null -> openedFolderName = null
            else -> onClose()
        }
    }

    val filteredPublic = remember(publicMedia, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) publicMedia
        else publicMedia.filter {
            it.cleanTitle.contains(q, ignoreCase = true) ||
                it.folderName.contains(q, ignoreCase = true) ||
                it.artist.contains(q, ignoreCase = true)
        }
    }

    val videoItems = remember(filteredPublic) { filteredPublic.filter { it.isVideo } }
    val songItems = remember(filteredPublic) { filteredPublic.filter { !it.isVideo } }
    val folderGroups = remember(filteredPublic) {
        filteredPublic
            .groupBy { it.folderName.ifBlank { "Internal Storage" } }
            .map { (name, list) ->
                PickerFolderGroup(
                    folderName = name,
                    items = list.sortedByDescending { it.dateAdded },
                    totalBytes = list.sumOf { it.size.coerceAtLeast(0L) }
                )
            }
            .sortedByDescending { it.items.size }
    }

    val currentVisibleFiles: List<MediaItem> = remember(activeTab, openedFolderName, folderGroups, videoItems, songItems) {
        when {
            openedFolderName != null -> folderGroups.firstOrNull { it.folderName == openedFolderName }?.items.orEmpty()
            activeTab == PickerBrowseTab.VIDEOS -> videoItems
            activeTab == PickerBrowseTab.SONGS -> songItems
            else -> emptyList()
        }
    }

    val allVisibleSelected = remember(currentVisibleFiles, selectedIds) {
        currentVisibleFiles.isNotEmpty() && currentVisibleFiles.all { it.id in selectedIds }
    }

    val distinctFolders = remember(customFolders) {
        (listOf(VaultCryptoStorageEngine.DEFAULT_VAULT_FOLDER) + customFolders).distinct()
    }

    Scaffold(
        containerColor = effectiveBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = effectiveBg),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            when {
                                searchOpen -> {
                                    searchOpen = false
                                    searchQuery = ""
                                }
                                openedFolderName != null -> openedFolderName = null
                                else -> onClose()
                            }
                        },
                        modifier = Modifier.testTag("privacy_picker_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                },
                title = {
                    if (searchOpen) {
                        TextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    if (isHindi) "वीडियो, गाना या फ़ोल्डर खोजें..." else "Search videos, songs or folders...",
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
                                .testTag("privacy_picker_search_input")
                        )
                    } else {
                        Column {
                            Text(
                                text = openedFolderName
                                    ?: if (isHindi) "प्राइवेसी वॉल्ट में जोड़ें" else "Add to Privacy Vault",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 17.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (selectedIds.isEmpty()) {
                                    if (isHindi) "वीडियो, गाने, फ़ोटो या PDF चुनें" else "Videos, music, photos & PDF docs"
                                } else {
                                    if (isHindi) "${selectedIds.size} फ़ाइलें चुनी गईं" else "${selectedIds.size} selected"
                                },
                                color = if (selectedIds.isEmpty()) HybridTextSecondary else effectiveAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                },
                actions = {
                    if (!searchOpen) {
                        IconButton(
                            onClick = { searchOpen = true },
                            modifier = Modifier.testTag("privacy_picker_search_btn")
                        ) {
                            Icon(Icons.Default.Search, contentDescription = "Search media", tint = Color.White)
                        }
                    } else if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search", tint = Color.White)
                        }
                    }
                    if (currentVisibleFiles.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedIds = if (allVisibleSelected) {
                                    selectedIds - currentVisibleFiles.map { it.id }.toSet()
                                } else {
                                    selectedIds + currentVisibleFiles.map { it.id }
                                }
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("privacy_picker_select_all")
                        ) {
                            Text(
                                text = if (allVisibleSelected) {
                                    if (isHindi) "हटाएँ" else "Clear"
                                } else {
                                    if (isHindi) "सभी चुनें" else "Select All"
                                },
                                color = effectiveAccent,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                color = effectiveSurface,
                tonalElevation = if (isSimple) 0.dp else 6.dp,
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
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                val chosen = publicMedia.filter { it.id in selectedIds }
                                if (chosen.isNotEmpty()) {
                                    onConfirmLock(chosen)
                                }
                            },
                            enabled = selectedIds.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("privacy_picker_confirm_btn"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = effectiveAccent,
                                contentColor = contrastContentColor(effectiveAccent),
                                disabledContainerColor = Color.White.copy(alpha = 0.08f),
                                disabledContentColor = HybridTextSecondary
                            )
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (selectedIds.isEmpty()) {
                                    if (isHindi) "मीडिया फ़ाइलें चुनें" else "Select Videos / Songs to Lock"
                                } else {
                                    if (isHindi) "एन्क्रिप्ट कर वॉल्ट में छिपाएँ (${selectedIds.size})"
                                    else "Encrypt & Lock in $selectedTargetFolder (${selectedIds.size})"
                                },
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (openedFolderName == null) {
                // Target Vault Folder selector
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        Text(
                            text = if (isHindi) "फ़ोल्डर:" else "Target:",
                            color = HybridTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    items(distinctFolders, key = { it }) { folder ->
                        val selected = selectedTargetFolder == folder
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) effectiveAccent.copy(alpha = 0.18f) else effectiveCardBg)
                                .border(
                                    if (selected) 1.5.dp else 1.dp,
                                    if (selected) effectiveAccent else effectiveDivider,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectTargetFolder(folder) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = folder,
                                color = if (selected) effectiveAccent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                            )
                        }
                    }
                    item {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(effectiveCardBg)
                                .border(1.dp, effectiveAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .clickable { showCreateFolderDialog = true }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("privacy_picker_new_folder_btn"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CreateNewFolder, contentDescription = null, tint = effectiveAccent, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isHindi) "नया" else "New",
                                    color = effectiveAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Zero-permission Photo Picker & SAF PDF/Document Importer Plates
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val photoAccent = if (isSimple) effectiveAccent else HybridCyan
                    val docAccent = if (isSimple) effectiveAccent else HybridGold
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(effectiveCardBg)
                            .border(1.dp, photoAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .clickable(onClick = onImportPhotosClick)
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .testTag("privacy_picker_import_photos"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = photoAccent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isHindi) "फ़ोटो जोड़ें" else "Import Photos",
                            color = photoAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(effectiveCardBg)
                            .border(1.dp, docAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .clickable(onClick = onImportDocsClick)
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .testTag("privacy_picker_import_docs"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = docAccent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isHindi) "PDF / दस्तावेज़" else "Import PDF / Docs",
                            color = docAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PickerTabChip(
                        modifier = Modifier.weight(1f),
                        label = if (isHindi) "फ़ोल्डर (${folderGroups.size})" else "Folders (${folderGroups.size})",
                        selected = activeTab == PickerBrowseTab.FOLDERS,
                        accent = effectiveAccent,
                        onClick = { activeTab = PickerBrowseTab.FOLDERS }
                    )
                    PickerTabChip(
                        modifier = Modifier.weight(1f),
                        label = if (isHindi) "वीडियो (${videoItems.size})" else "Videos (${videoItems.size})",
                        selected = activeTab == PickerBrowseTab.VIDEOS,
                        accent = if (isSimple) effectiveAccent else HybridCyan,
                        onClick = { activeTab = PickerBrowseTab.VIDEOS }
                    )
                    PickerTabChip(
                        modifier = Modifier.weight(1f),
                        label = if (isHindi) "गाने (${songItems.size})" else "Songs (${songItems.size})",
                        selected = activeTab == PickerBrowseTab.SONGS,
                        accent = if (isSimple) effectiveAccent else HybridGold,
                        onClick = { activeTab = PickerBrowseTab.SONGS }
                    )
                }
            }

            if (openedFolderName == null && activeTab == PickerBrowseTab.FOLDERS) {
                if (folderGroups.isEmpty()) {
                    PickerEmptyState(
                        isHindi = isHindi,
                        text = if (isHindi) "छिपाने के लिए कोई वीडियो/ऑडियो नहीं मिला (ऊपर से फ़ोटो/PDF चुनें)" else "No public videos/audio found. Use Import Photos or PDF above."
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(folderGroups, key = { it.folderName }) { group ->
                            val selectedInFolder = group.items.count { it.id in selectedIds }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(effectiveCardBg)
                                    .border(
                                        1.dp,
                                        if (selectedInFolder > 0) effectiveAccent.copy(alpha = 0.65f) else effectiveDivider,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { openedFolderName = group.folderName }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(effectiveAccent.copy(alpha = 0.14f))
                                        .border(1.dp, effectiveAccent.copy(alpha = 0.30f), RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = effectiveAccent,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = group.folderName,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "${group.items.size} ${if (group.items.size == 1) "file" else "files"} • ${formatPickerBytes(group.totalBytes)}",
                                        color = HybridTextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                if (selectedInFolder > 0) {
                                    Surface(
                                        color = effectiveAccent.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(999.dp)
                                    ) {
                                        Text(
                                            text = "$selectedInFolder",
                                            color = effectiveAccent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Open folder",
                                    tint = HybridTextSecondary
                                )
                            }
                        }
                    }
                }
            } else {
                if (currentVisibleFiles.isEmpty()) {
                    PickerEmptyState(
                        isHindi = isHindi,
                        text = if (isHindi) "यहाँ कोई फ़ाइल नहीं मिली" else "No files found here"
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(currentVisibleFiles, key = { it.id }) { media ->
                            val isSelected = media.id in selectedIds
                            val mediaAccent = if (isSimple) effectiveAccent else if (media.isVideo) HybridCyan else HybridEmerald
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) effectiveAccent.copy(alpha = 0.14f) else effectiveCardBg)
                                    .border(
                                        if (isSelected) 1.5.dp else 1.dp,
                                        if (isSelected) effectiveAccent else effectiveDivider,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedIds = if (isSelected) selectedIds - media.id else selectedIds + media.id
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(
                                            width = if (media.isVideo) 72.dp else 52.dp,
                                            height = 50.dp
                                        )
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(0.8.dp, effectiveDivider, RoundedCornerShape(8.dp))
                                ) {
                                    GuaranteedAlbumArt(
                                        mediaPath = media.path,
                                        title = media.cleanTitle,
                                        isVideo = media.isVideo,
                                        modifier = Modifier.fillMaxSize(),
                                        cornerRadius = 8.dp,
                                        accentColor = mediaAccent
                                    )
                                    if (media.isVideo) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(3.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color.Black.copy(alpha = 0.72f))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = media.formattedDuration,
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = media.cleanTitle,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = "${media.folderName} • ${media.formattedSize} • ${media.format.uppercase()}",
                                        color = HybridTextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSelected) effectiveAccent else Color.Transparent)
                                        .border(
                                            width = 1.5.dp,
                                            color = if (isSelected) effectiveAccent else Color.White.copy(alpha = 0.4f),
                                            shape = RoundedCornerShape(6.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Selected",
                                            tint = contrastContentColor(effectiveAccent),
                                            modifier = Modifier.size(15.dp)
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

    if (showCreateFolderDialog) {
        VaultCreateFolderDialog(
            accentColor = effectiveAccent,
            isHindi = isHindi,
            onCreate = { newName ->
                onCreateFolder(newName)
                onSelectTargetFolder(newName)
                showCreateFolderDialog = false
            },
            onDismiss = { showCreateFolderDialog = false }
        )
    }
}

@Composable
private fun PickerTabChip(
    modifier: Modifier = Modifier,
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val isSimple = SimpleModeUiState.isEnabled
    val surface = if (isSimple) SimpleModeUiState.surfaceColor() else VaultPlateSurface
    val border = if (isSimple) SimpleModeUiState.dividerColor() else VaultPlateBorder
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.18f) else surface)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) accent else border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) accent else Color.White,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PickerEmptyState(isHindi: Boolean, text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Icon(
                imageVector = Icons.Default.FolderOpen,
                contentDescription = null,
                tint = HybridTextSecondary.copy(alpha = 0.7f),
                modifier = Modifier.size(56.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = text,
                color = HybridTextSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            if (isHindi) {
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

internal fun formatPickerBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.US, "%.2f GB", mb / 1024.0)
    } else if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        String.format(Locale.US, "%.0f KB", (bytes / 1024.0).coerceAtLeast(1.0))
    }
}
