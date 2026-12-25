package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MediaItem
import com.example.helpers.MascotSongDropTargetRegistry
import com.example.helpers.mascotSongDropTarget
import com.example.ui.components.SimpleModeUiState
import com.example.viewmodel.PlayerViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: PlayerViewModel,
    onPlayMusic: (MediaItem) -> Unit,
    onPlayVideo: (MediaItem) -> Unit,
    onBackClick: () -> Unit,
    accentColor: Color
) {
    val historyItems by viewModel.historyItems.collectAsState()
    BackHandler(onBack = onBackClick)

    DisposableEffect(Unit) {
        val handler: (MediaItem) -> Unit = { dropped ->
            if (dropped.isVideo) onPlayVideo(dropped) else onPlayMusic(dropped)
        }
        MascotSongDropTargetRegistry.registerPlaySongHandler(handler)
        onDispose {
            MascotSongDropTargetRegistry.clearPlaySongHandler(handler)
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
                title = { Text("Playback History & Resume", color = Color.White) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                actions = {
                    if (historyItems.isNotEmpty()) {
                        IconButton(onClick = { viewModel.clearHistory() }) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "Clear All", tint = Color.Red)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = effectiveBg
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(effectiveBg)
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            if (historyItems.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.History, contentDescription = "No History", tint = Color.Gray, modifier = Modifier.size(64.dp))
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("No playback history found", color = Color.Gray, fontSize = 14.sp)
                    }
                }
            } else {
                Text(
                    text = "Resume Playback",
                    color = Color.Gray,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(historyItems, key = { (item, _) -> item.id }) { (item, savedPosMs) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .mascotSongDropTarget(item)
                                .clip(RoundedCornerShape(10.dp))
                                .background(effectiveSurface)
                                .clickable {
                                    if (item.isVideo) {
                                        onPlayVideo(item)
                                    } else {
                                        onPlayMusic(item)
                                    }
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Play state icon
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(effectiveAccent.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = effectiveAccent)
                            }

                            Spacer(modifier = Modifier.width(16.dp))

                            // Details
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                
                                // Progress bar resume info (guarded against 0 duration to prevent NaN crash)
                                val safeDurationMs = item.duration.coerceAtLeast(1L)
                                val progressPct = (savedPosMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    LinearProgressIndicator(
                                        progress = { progressPct },
                                        color = effectiveAccent,
                                        trackColor = Color.White.copy(alpha = 0.1f),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                    )
                                    
                                    val currentSecs = (savedPosMs / 1000L).coerceAtLeast(0L)
                                    val totalSecs = (item.duration / 1000L).coerceAtLeast(0L)
                                    val fmt = { s: Long ->
                                        val h = s / 3600L
                                        val m = (s % 3600L) / 60L
                                        val sec = s % 60L
                                        if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
                                        else String.format(Locale.US, "%d:%02d", m, sec)
                                    }
                                    Text(
                                        text = "${fmt(currentSecs)} / ${fmt(totalSecs)}",
                                        color = Color.Gray,
                                        fontSize = 10.sp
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
