package com.example.ui.video

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.SimpleModeUiState

/**
 * Universal Video Resolution presets (used internally by decoder; no cluttered badge on HUD).
 */
enum class VideoResolutionPreset(
    val badge: String,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxBitrateMbps: Int,
    val accent: Color
) {
    AUTO("AUTO", Int.MAX_VALUE, Int.MAX_VALUE, 200, Color.White),
    UHD_8K("UHD", 7680, 4320, 160, Color.White),
    UHD_4K("4K", 3840, 2160, 85, Color.White),
    QHD_2K("2K", 2560, 1440, 45, Color.White),
    FHD_1080P("1080p", 1920, 1080, 25, Color.White),
    HD_720P("720p", 1280, 720, 12, Color.White),
    SD_480P("480p", 854, 480, 6, Color.White),
    SD_360P("360p", 640, 360, 3, Color.White),
    LD_240P("144p", 426, 240, 1, Color.White)
}

/**
 * Horizontal Smooth Scrollable Pro Control Strip.
 * Featuring 17 working action pills styled with crisp white icons and dark translucent glass.
 */
@Composable
fun VisualVideoControlsStrip(
    onLockClick: () -> Unit,
    volumeBoostPercent: Int,
    onCycleVolumeBoost: () -> Unit,
    playbackSpeed: Float,
    onCyclePlaybackSpeed: () -> Unit,
    aspectCycleIndex: Int,
    onCycleAspectRatio: () -> Unit,
    onRotateOrientation: () -> Unit = {},
    onEnterPipClick: () -> Unit,
    onCaptureScreenshot: () -> Unit = {},
    isBgAudioEnabled: Boolean = false,
    onToggleBgAudio: () -> Unit = {},
    abStartMs: Long? = null,
    abEndMs: Long? = null,
    onToggleAbRepeat: () -> Unit = {},
    subtitlesEnabled: Boolean = false,
    onOpenSubtitles: () -> Unit = {},
    onOpenAudioTrack: () -> Unit = {},
    visualFilterName: String = "Original",
    onOpenVisualFilters: () -> Unit = {},
    isNightEyeActive: Boolean = false,
    onToggleNightEye: () -> Unit = {},
    isMirrorFlipped: Boolean = false,
    onToggleMirrorFlip: () -> Unit = {},
    isShuffleActive: Boolean = false,
    onToggleShuffle: () -> Unit = {},
    isLoopSingleActive: Boolean = false,
    onToggleLoopSingle: () -> Unit = {},
    onOpenQueueSheet: () -> Unit = {},
    onOpenProControlSheet: () -> Unit = {},
    isProToolsOpen: Boolean = false,
    accentColor: Color = Color.White,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 1. Touch Lock Orb
        PureLiquidControlOrb(
            icon = Icons.Default.LockOpen,
            badgeText = "LOCK",
            active = false,
            accentColor = accentColor,
            onClick = onLockClick
        )

        // 2. Playback Speed Orb (0.25x - 8.0x)
        PureLiquidControlOrb(
            icon = Icons.Default.Speed,
            badgeText = "${playbackSpeed}x",
            active = playbackSpeed != 1.0f,
            accentColor = accentColor,
            onClick = onCyclePlaybackSpeed
        )

        // 3. Aspect Ratio & Screen Fit (System Default / Full / Crop / 16:9 / 21:9 / 4:3)
        val aspectSymbol = when (aspectCycleIndex) {
            0 -> "FIT"
            1 -> "FULL"
            2 -> "CROP"
            3 -> "16:9"
            4 -> "21:9"
            else -> "4:3"
        }
        PureLiquidControlOrb(
            icon = Icons.Default.AspectRatio,
            badgeText = aspectSymbol,
            active = aspectCycleIndex != 0,
            accentColor = accentColor,
            onClick = onCycleAspectRatio
        )

        // 4. Screen Rotate (Portrait / Sensor Landscape - both sides)
        PureLiquidControlOrb(
            icon = Icons.Default.ScreenRotation,
            badgeText = "ROTATE",
            active = false,
            accentColor = accentColor,
            onClick = onRotateOrientation
        )

        // 5. Floating PiP Mini Player
        PureLiquidControlOrb(
            icon = Icons.Default.PictureInPictureAlt,
            badgeText = "PiP",
            active = false,
            accentColor = accentColor,
            onClick = onEnterPipClick
        )

        // 6. Subtitles (.srt / .vtt / .ass)
        PureLiquidControlOrb(
            icon = Icons.Default.Subtitles,
            badgeText = if (subtitlesEnabled) "CC ON" else "CC",
            active = subtitlesEnabled,
            accentColor = accentColor,
            onClick = onOpenSubtitles
        )

        // 7. Audio Track / Dual Language
        PureLiquidControlOrb(
            icon = Icons.Default.Audiotrack,
            badgeText = "AUDIO",
            active = false,
            accentColor = accentColor,
            onClick = onOpenAudioTrack
        )

        // 8. Background Audio Mode
        PureLiquidControlOrb(
            icon = Icons.Default.Headphones,
            badgeText = "BG AUDIO",
            active = isBgAudioEnabled,
            accentColor = accentColor,
            onClick = onToggleBgAudio
        )

        // 9. Instant Frame Capture Camera
        PureLiquidControlOrb(
            icon = Icons.Default.CameraAlt,
            badgeText = "SHOT",
            active = false,
            accentColor = accentColor,
            onClick = onCaptureScreenshot
        )

        // 10. A-B Repeat Loop
        val abBadge = when {
            abStartMs != null && abEndMs != null -> "A⇄B"
            abStartMs != null -> "SET B"
            else -> "A-B"
        }
        PureLiquidControlOrb(
            icon = Icons.Default.Repeat,
            badgeText = abBadge,
            active = abStartMs != null,
            accentColor = accentColor,
            onClick = onToggleAbRepeat
        )

        // 11. Color Visual Filters
        PureLiquidControlOrb(
            icon = Icons.Default.Palette,
            badgeText = if (visualFilterName != "Original") visualFilterName.uppercase() else "FILTER",
            active = visualFilterName != "Original",
            accentColor = accentColor,
            onClick = onOpenVisualFilters
        )

        // 12. Night Eye Mode
        PureLiquidControlOrb(
            icon = Icons.Default.DarkMode,
            badgeText = if (isNightEyeActive) "NIGHT ON" else "NIGHT",
            active = isNightEyeActive,
            accentColor = accentColor,
            onClick = onToggleNightEye
        )

        // 13. Mirror Flip 180°
        PureLiquidControlOrb(
            icon = Icons.Default.Flip,
            badgeText = if (isMirrorFlipped) "MIRROR ON" else "MIRROR",
            active = isMirrorFlipped,
            accentColor = accentColor,
            onClick = onToggleMirrorFlip
        )

        // 14. Loop Single Video
        PureLiquidControlOrb(
            icon = Icons.Default.RepeatOne,
            badgeText = if (isLoopSingleActive) "LOOP 1" else "LOOP",
            active = isLoopSingleActive,
            accentColor = accentColor,
            onClick = onToggleLoopSingle
        )

        // 15. Shuffle Queue
        PureLiquidControlOrb(
            icon = Icons.Default.Shuffle,
            badgeText = "SHUFFLE",
            active = isShuffleActive,
            accentColor = accentColor,
            onClick = onToggleShuffle
        )

        // 16. Video Queue
        PureLiquidControlOrb(
            icon = Icons.AutoMirrored.Filled.PlaylistPlay,
            badgeText = "QUEUE",
            active = false,
            accentColor = accentColor,
            onClick = onOpenQueueSheet
        )

        // 17. Full Pro Suite (25 Tools)
        PureLiquidControlOrb(
            icon = Icons.Default.Tune,
            badgeText = "TOOLS",
            active = isProToolsOpen,
            accentColor = accentColor,
            onClick = onOpenProControlSheet
        )
        Spacer(modifier = Modifier.width(6.dp))
    }
}

/**
 * Smoked Obsidian Liquid Glass Control Pill with active theme accent highlight.
 */
@Composable
fun PureLiquidControlOrb(
    icon: ImageVector,
    badgeText: String?,
    active: Boolean,
    accentColor: Color = Color.White,
    onClick: () -> Unit
) {
    val isSimpleMode = SimpleModeUiState.isEnabled
    val resolvedAccent = if (isSimpleMode && accentColor == Color.White) SimpleModeUiState.accentColor() else accentColor
    val bgCol by animateColorAsState(
        targetValue = when {
            active -> resolvedAccent.copy(alpha = if (isSimpleMode) 0.22f else 0.34f)
            isSimpleMode -> SimpleModeUiState.surfaceColor().copy(alpha = 0.94f)
            else -> Color(0x4A060A12)
        },
        label = "orbBg"
    )
    val borderCol by animateColorAsState(
        targetValue = when {
            active -> resolvedAccent.copy(alpha = 0.95f)
            isSimpleMode -> SimpleModeUiState.dividerColor()
            else -> Color(0x54FFFFFF)
        },
        label = "orbBorder"
    )
    val contentCol by animateColorAsState(
        targetValue = if (isSimpleMode && active) resolvedAccent else Color.White,
        label = "orbTint"
    )

    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .height(36.dp)
                .clip(CircleShape)
                .background(bgCol)
                .border(1.1.dp, borderCol, CircleShape)
                .padding(horizontal = 9.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = badgeText,
                tint = contentCol,
                modifier = Modifier.size(16.dp)
            )
            if (badgeText != null) {
                Text(
                    text = badgeText,
                    color = if (active) Color.White else Color.White.copy(alpha = 0.98f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1
                )
            }
        }
    }
}


