package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import com.example.ui.components.GuaranteedAlbumArt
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

    Scaffold(
        containerColor = HybridDarkBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = HybridDarkBg),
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
                                cursorColor = accentColor
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("privacy_picker_search_input")
                        )
                    } else {
                        Column {
                            Text(
                                text = openedFolderName
                                    ?: if (isHindi) "प्राइवेसी फ़ोल्डर में जोड़ें" else "Add to Privacy Folder",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 17.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (selectedIds.isEmpty()) {
                                    if (isHindi) "छिपाने के लिए फ़ाइलें चुनें" else "Select videos or songs to hide"
                                } else {
                                    if (isHindi) "${selectedIds.size} फ़ाइलें चुनी गईं" else "${selectedIds.size} selected"
                                },
                                color = if (selectedIds.isEmpty()) HybridTextSecondary else accentColor,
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
                            modifier = Modifier.testTag("privacy_picker_select_all")
                        ) {
                            Text(
                                text = if (allVisibleSelected) {
                                    if (isHindi) "हटाएँ" else "Clear"
                                } else {
                                    if (isHindi) "सभी चुनें" else "Select All"
                                },
                                color = accentColor,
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
                color = HybridSurfaceBg,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Column {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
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
                                .height(50.dp)
                                .testTag("privacy_picker_confirm_btn"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accentColor,
                                contentColor = Color.Black,
                                disabledContainerColor = Color.White.copy(alpha = 0.08f),
                                disabledContentColor = HybridTextSecondary
                            )
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (selectedIds.isEmpty()) {
                                    if (isHindi) "फ़ाइलें चुनें" else "Select Files to Hide"
                                } else {
                                    if (isHindi) "प्राइवेसी फ़ोल्डर में छिपाएँ (${selectedIds.size})"
                                    else "Hide in Privacy Folder (${selectedIds.size})"
                                },
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PickerTabChip(
                        modifier = Modifier.weight(1f),
                        label = if (isHindi) "फ़ोल्डर (${folderGroups.size})" else "Folders (${folderGroups.size})",
                        selected = activeTab == PickerBrowseTab.FOLDERS,
                        accent = accentColor,
                        onClick = { activeTab = PickerBrowseTab.FOLDERS }
                    )
                    PickerTabChip(
                        modifier = Modifier.weight(1f),
                        label = if (isHindi) "वीडियो (${videoItems.size})" else "Videos (${videoItems.size})",
                        selected = activeTab == PickerBrowseTab.VIDEOS,
                        accent = HybridCyan,
                        onClick = { activeTab = PickerBrowseTab.VIDEOS }
                    )
                    PickerTabChip(
                        modifier = Modifier.weight(1f),
                        label = if (isHindi) "गाने (${songItems.size})" else "Songs (${songItems.size})",
                        selected = activeTab == PickerBrowseTab.SONGS,
                        accent = HybridGold,
                        onClick = { activeTab = PickerBrowseTab.SONGS }
                    )
                }
            }

            if (openedFolderName == null && activeTab == PickerBrowseTab.FOLDERS) {
                if (folderGroups.isEmpty()) {
                    PickerEmptyState(
                        isHindi = isHindi,
                        text = if (isHindi) "छिपाने के लिए कोई मीडिया नहीं मिला" else "No public media available to hide"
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
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(HybridCardBg)
                                    .border(
                                        1.dp,
                                        if (selectedInFolder > 0) accentColor.copy(alpha = 0.55f) else HybridCardBorder,
                                        RoundedCornerShape(16.dp)
                                    )
                                    .clickable { openedFolderName = group.folderName }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(accentColor.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = accentColor,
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
                                        color = accentColor.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(999.dp)
                                    ) {
                                        Text(
                                            text = "$selectedInFolder",
                                            color = accentColor,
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
                            val mediaAccent = if (media.isVideo) HybridCyan else HybridEmerald
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(if (isSelected) accentColor.copy(alpha = 0.14f) else HybridCardBg)
                                    .border(
                                        1.dp,
                                        if (isSelected) accentColor else HybridCardBorder,
                                        RoundedCornerShape(15.dp)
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
                                        .clip(RoundedCornerShape(11.dp))
                                ) {
                                    GuaranteedAlbumArt(
                                        mediaPath = media.path,
                                        title = media.cleanTitle,
                                        isVideo = media.isVideo,
                                        modifier = Modifier.fillMaxSize(),
                                        cornerRadius = 11.dp,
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
                                        .clip(CircleShape)
                                        .background(if (isSelected) accentColor else Color.Transparent)
                                        .border(
                                            width = 1.5.dp,
                                            color = if (isSelected) accentColor else Color.White.copy(alpha = 0.35f),
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Selected",
                                            tint = Color.Black,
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
}

@Composable
private fun PickerTabChip(
    modifier: Modifier = Modifier,
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.05f))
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
