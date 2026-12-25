package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FeaturedPlayList
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MediaItem
import com.example.data.model.PlaylistEntity
import com.example.helpers.MascotSongDropTargetRegistry
import com.example.helpers.mascotSongDropTarget
import com.example.ui.components.SimpleModeUiState
import com.example.ui.theme.contrastContentColor
import com.example.viewmodel.PlayerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsScreen(
    viewModel: PlayerViewModel,
    onPlayMusic: (MediaItem) -> Unit,
    onBackClick: () -> Unit,
    accentColor: Color
) {
    val context = LocalContext.current
    val playlists by viewModel.playlists.collectAsState()
    val musicItems by viewModel.musicItems.collectAsState()

    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    
    var selectedPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
    val activePlaylistId = selectedPlaylist?.id
    val playlistItemsFlow = remember(activePlaylistId, musicItems) {
        if (activePlaylistId != null) {
            viewModel.getPlaylistItemsFlow(activePlaylistId, musicItems)
        } else {
            kotlinx.coroutines.flow.flowOf(emptyList())
        }
    }
    val playlistItems by playlistItemsFlow.collectAsState(initial = emptyList())

    var showAddSongsDialog by remember { mutableStateOf(false) }
    var showDeletePlaylistConfirm by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val handler: (MediaItem) -> Unit = { dropped ->
            onPlayMusic(dropped)
        }
        MascotSongDropTargetRegistry.registerPlaySongHandler(handler)
        onDispose {
            MascotSongDropTargetRegistry.clearPlaySongHandler(handler)
        }
    }

    BackHandler {
        if (selectedPlaylist != null) {
            selectedPlaylist = null
        } else {
            onBackClick()
        }
    }

    val isSimpleMode = SimpleModeUiState.isEnabled
    val effectiveAccent = if (isSimpleMode) SimpleModeUiState.accentColor() else accentColor
    val effectiveBg = if (isSimpleMode) SimpleModeUiState.bgColor() else MaterialTheme.colorScheme.background
    val effectiveSurface = if (isSimpleMode) SimpleModeUiState.surfaceColor() else MaterialTheme.colorScheme.surface

    Scaffold(
        containerColor = effectiveBg,
        topBar = {
            TopAppBar(
                title = { 
                    Text(
                        text = selectedPlaylist?.name ?: "Hybrid Playlists",
                        color = Color.White
                    ) 
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (selectedPlaylist != null) {
                            selectedPlaylist = null
                        } else {
                            onBackClick()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                actions = {
                    if (selectedPlaylist != null) {
                        IconButton(onClick = { showAddSongsDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = "Add Track", tint = effectiveAccent)
                        }
                        IconButton(onClick = { showDeletePlaylistConfirm = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete Playlist", tint = Color.Gray)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = effectiveBg
                )
            )
        },
        floatingActionButton = {
            if (selectedPlaylist == null) {
                FloatingActionButton(
                    onClick = { showCreateDialog = true },
                    containerColor = effectiveAccent,
                    contentColor = contrastContentColor(effectiveAccent)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Playlist")
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(effectiveBg)
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            if (selectedPlaylist == null) {
                // Playlists List
                if (playlists.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.AutoMirrored.Filled.FeaturedPlayList, contentDescription = "No Playlists", tint = Color.Gray, modifier = Modifier.size(64.dp))
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("No Playlists Created Yet", color = Color.Gray, fontSize = 14.sp)
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(playlists, key = { it.id }) { playlist ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(effectiveSurface)
                                    .clickable { selectedPlaylist = playlist }
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = "Playlist", tint = effectiveAccent, modifier = Modifier.size(28.dp))
                                    Spacer(modifier = Modifier.width(16.dp))
                                    Text(
                                        text = playlist.name,
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Open", tint = Color.Gray)
                            }
                        }
                    }
                }
            } else {
                // Playlist Songs Detail View
                if (playlistItems.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.MusicNote, contentDescription = "No Songs", tint = Color.Gray, modifier = Modifier.size(64.dp))
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Playlist is empty", color = Color.Gray, fontSize = 14.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = { showAddSongsDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = effectiveAccent)
                            ) {
                                Text("Add Songs", color = contrastContentColor(effectiveAccent))
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(playlistItems, key = { it.id }) { song ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .mascotSongDropTarget(song)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(effectiveSurface)
                                    .clickable {
                                        viewModel.setActiveAudioQueue(playlistItems)
                                        onPlayMusic(song)
                                    }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.MusicNote, contentDescription = "Song", tint = effectiveAccent)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = song.title,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = song.artist,
                                            color = Color.Gray,
                                            fontSize = 11.sp,
                                            maxLines = 1
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { viewModel.removeFromPlaylist(selectedPlaylist!!.id, song.id) }
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove", tint = Color.Gray)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // --- Create Playlist Dialog ---
    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("New Playlist Name", color = Color.White) },
            text = {
                TextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("E.g., Retro Driving") },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = effectiveSurface,
                        unfocusedContainerColor = effectiveSurface,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            viewModel.addPlaylist(newPlaylistName)
                            newPlaylistName = ""
                            showCreateDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = effectiveAccent)
                ) {
                    Text("Create", color = contrastContentColor(effectiveAccent))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel", color = Color.White)
                }
            },
            containerColor = effectiveSurface
        )
    }

    // --- Delete Playlist Confirmation Dialog ---
    if (showDeletePlaylistConfirm && selectedPlaylist != null) {
        val targetPlaylist = selectedPlaylist!!
        AlertDialog(
            onDismissRequest = { showDeletePlaylistConfirm = false },
            containerColor = effectiveSurface,
            title = { Text("Delete Playlist?", color = Color.White) },
            text = {
                Text(
                    text = "Remove \"${targetPlaylist.name}\"? Your audio files will remain safe on your phone.",
                    color = Color.LightGray,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.removePlaylist(targetPlaylist.id)
                        selectedPlaylist = null
                        showDeletePlaylistConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeletePlaylistConfirm = false }) {
                    Text("Cancel", color = Color.White)
                }
            }
        )
    }

    // --- Add Songs to Playlist Dialog ---
    if (showAddSongsDialog && selectedPlaylist != null) {
        val nonPlaylistSongs = remember(musicItems, playlistItems) {
            val existingIds = playlistItems.mapTo(HashSet(playlistItems.size * 2)) { it.id }
            musicItems.filter { it.id !in existingIds }
        }

        AlertDialog(
            onDismissRequest = { showAddSongsDialog = false },
            title = { Text("Add Audio Tracks", color = Color.White) },
            text = {
                Box(modifier = Modifier.sizeIn(maxHeight = 300.dp)) {
                    if (nonPlaylistSongs.isEmpty()) {
                        Text("All available audio tracks are already in this playlist.", color = Color.Gray)
                    } else {
                        LazyColumn {
                            items(nonPlaylistSongs, key = { it.id }) { song ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.addToPlaylist(selectedPlaylist!!.id, song.id)
                                            Toast.makeText(context, "${song.title} Added", Toast.LENGTH_SHORT).show()
                                        }
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.AddCircle, contentDescription = "Add", tint = effectiveAccent)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(song.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                        Text(song.artist, color = Color.Gray, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showAddSongsDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = effectiveAccent)
                ) {
                    Text("Done", color = contrastContentColor(effectiveAccent))
                }
            },
            containerColor = effectiveSurface
        )
    }
}
