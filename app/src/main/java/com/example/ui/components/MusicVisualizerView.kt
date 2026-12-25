package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MediaItem
import java.util.Locale

@Composable
fun SoundWaveVisualizer(
    frequencies: List<Float>,
    accentColor: Color,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true
) {
    // Generate slight idle fluctuation ONLY while playing (0 CPU when paused)
    val idleFluctuation = if (isPlaying) {
        val infiniteTransition = rememberInfiniteTransition(label = "visualizer")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0.9f,
            targetValue = 1.1f,
            animationSpec = infiniteRepeatable(
                animation = tween(400, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "idle_wave"
        )
        animated
    } else {
        1.0f
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(100.dp)
            .padding(vertical = 8.dp)
    ) {
        val barCount = frequencies.size
        if (barCount <= 0) return@Canvas
        val padding = 8.dp.toPx()
        val totalPadding = padding * (barCount - 1)
        val barWidth = ((size.width - totalPadding) / barCount).coerceAtLeast(1f)
        val maxBarHeight = size.height

        for (i in 0 until barCount) {
            val freq = frequencies[i]
            val animatedHeight = if (isPlaying) {
                (freq * maxBarHeight * idleFluctuation).coerceIn(10.dp.toPx(), maxBarHeight)
            } else {
                12.dp.toPx() // Rest state
            }

            val x = i * (barWidth + padding)
            val y = (size.height - animatedHeight) / 2 // Center vertically

            val brush = Brush.verticalGradient(
                colors = listOf(
                    accentColor,
                    accentColor.copy(alpha = 0.5f)
                ),
                startY = y,
                endY = y + animatedHeight
            )

            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, y),
                size = Size(barWidth, animatedHeight),
                cornerRadius = CornerRadius(barWidth / 2, barWidth / 2)
            )
        }
    }
}

@Composable
fun InteractiveLyricsView(
    lyrics: List<com.example.data.model.LyricLine>,
    playbackPositionMs: Long,
    onLyricLineClick: (Long) -> Unit,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    if (lyrics.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.Lyrics,
                contentDescription = "No Synced Lyrics",
                tint = accentColor.copy(alpha = 0.72f),
                modifier = Modifier.size(44.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "No Synced Lyrics Found",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Add custom .LRC lines to sing along live",
                color = Color.White.copy(alpha = 0.56f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    val listState = rememberLazyListState()

    val currentLineIndex = remember(lyrics, playbackPositionMs) {
        val index = lyrics.indexOfLast { it.timestampMs <= playbackPositionMs }
        if (index == -1) 0 else index
    }

    LaunchedEffect(currentLineIndex, lyrics.size) {
        if (lyrics.isNotEmpty()) {
            val scrollTarget = (currentLineIndex - 2).coerceAtLeast(0)
            listState.animateScrollToItem(scrollTarget)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 32.dp)
    ) {
        itemsIndexed(lyrics, key = { idx, line -> "vis_lrc_${idx}_${line.timestampMs}" }) { idx, line ->
            val isActive = idx == currentLineIndex
            val isPast = idx < currentLineIndex

            val textColor by animateColorAsState(
                targetValue = when {
                    isActive -> Color.White
                    isPast -> Color.White.copy(alpha = 0.36f)
                    else -> Color.White.copy(alpha = 0.60f)
                },
                animationSpec = tween(260),
                label = "lyric_color"
            )
            val cardBgColor by animateColorAsState(
                targetValue = if (isActive) accentColor.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.03f),
                animationSpec = tween(260),
                label = "lyric_bg"
            )
            val lineScale by animateFloatAsState(
                targetValue = if (isActive) 1.04f else 1.0f,
                animationSpec = tween(240),
                label = "lyric_scale"
            )

            val totalSecs = (line.timestampMs / 1000L).coerceAtLeast(0L)
            val stamp = String.format(Locale.US, "%02d:%02d", totalSecs / 60L, totalSecs % 60L)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = lineScale
                        scaleY = lineScale
                    }
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(cardBgColor)
                    .then(
                        if (isActive) {
                            Modifier.border(1.2.dp, accentColor.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                        } else {
                            Modifier
                        }
                    )
                    .clickable { onLyricLineClick(line.timestampMs) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isActive) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(accentColor.copy(alpha = 0.28f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = stamp,
                            color = accentColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
                Text(
                    text = line.text,
                    color = textColor,
                    fontSize = if (isActive) 19.sp else 15.sp,
                    fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
                    lineHeight = if (isActive) 25.sp else 21.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
