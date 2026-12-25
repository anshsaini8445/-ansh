package com.example.ui.components

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.media.AudioManager
import android.media.PlaybackParams
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Rational
import android.widget.Toast
import android.widget.VideoView
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.example.data.model.MediaItem
import com.example.helpers.*
import com.example.ui.screens.GuaranteedVideoThumbnail
import com.example.ui.theme.*
import com.example.ui.video.VisualVideoControlsStrip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

private const val CONTROLS_AUTO_HIDE_DELAY_MS = 10_000L

private data class VideoSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

private fun parseSrtOrVttSubtitles(raw: String): List<VideoSubtitleCue> {
    val cleanRaw = raw.removePrefix("\uFEFF").replace("\r\n", "\n")
    val cues = mutableListOf<VideoSubtitleCue>()

    // 1. Check for .ASS / .SSA script format ("Dialogue: Layer,Start,End,Style,Name,MarginL,MarginR,MarginV,Effect,Text")
    if (cleanRaw.contains("Dialogue:", ignoreCase = true) || cleanRaw.contains("[Script Info]", ignoreCase = true)) {
        fun assTimeToMs(ts: String): Long? {
            val parts = ts.trim().split(':', '.')
            if (parts.size != 4) return null
            val h = parts[0].toLongOrNull() ?: return null
            val m = parts[1].toLongOrNull() ?: return null
            val s = parts[2].toLongOrNull() ?: return null
            val cs = parts[3].take(2).padEnd(2, '0').toLongOrNull() ?: 0L
            return ((h * 3600L + m * 60L + s) * 1000L) + (cs * 10L)
        }
        for (line in cleanRaw.lineSequence()) {
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            val payload = line.substringAfter(':', "").trim()
            val fields = payload.split(',', limit = 10)
            if (fields.size < 10) continue
            val startMs = assTimeToMs(fields[1]) ?: continue
            val endMs = assTimeToMs(fields[2]) ?: continue
            val text = fields[9]
                .replace(Regex("""\{[^}]*}"""), "")
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .replace("\\h", " ")
                .trim()
            if (text.isNotEmpty() && endMs >= startMs) {
                cues.add(VideoSubtitleCue(startMs, endMs, text))
            }
        }
        if (cues.isNotEmpty()) return cues.sortedBy { it.startMs }
    }

    // 2. Standard .SRT and .VTT parsing
    val timeRegex = Regex("""(?:(\d{1,2}):)?(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(?:(\d{1,2}):)?(\d{2}):(\d{2})[,.](\d{3})""")
    fun toMs(h: String?, m: String, s: String, ms: String): Long {
        val hh = h?.toLongOrNull() ?: 0L
        val mm = m.toLongOrNull() ?: 0L
        val ss = s.toLongOrNull() ?: 0L
        val milli = ms.toLongOrNull() ?: 0L
        return ((hh * 3600L + mm * 60L + ss) * 1000L) + milli
    }
    val blocks = cleanRaw.split(Regex("""\n\s*\n"""))
    for (block in blocks) {
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val timeLineIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
        if (timeLineIdx < 0) continue
        val match = timeRegex.find(lines[timeLineIdx]) ?: continue
        val startMs = toMs(match.groupValues[1].ifEmpty { null }, match.groupValues[2], match.groupValues[3], match.groupValues[4])
        val endMs = toMs(match.groupValues[5].ifEmpty { null }, match.groupValues[6], match.groupValues[7], match.groupValues[8])
        val textLines = lines.drop(timeLineIdx + 1)
            .joinToString("\n")
            .replace(Regex("""<[^>]+>"""), "")
            .trim()
        if (textLines.isNotEmpty() && endMs >= startMs) {
            cues.add(VideoSubtitleCue(startMs, endMs, textLines))
        }
    }
    return cues.sortedBy { it.startMs }
}

private fun buildVisualColorMatrix(filterName: String): android.graphics.ColorMatrix? {
    return when (filterName) {
        "Warm Cinema" -> android.graphics.ColorMatrix(
            floatArrayOf(
                1.10f, 0f, 0f, 0f, 10f,
                0f, 1.02f, 0f, 0f, 4f,
                0f, 0f, 0.86f, 0f, -6f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        "Cool Ice" -> android.graphics.ColorMatrix(
            floatArrayOf(
                0.90f, 0f, 0f, 0f, -6f,
                0f, 1.02f, 0f, 0f, 4f,
                0f, 0f, 1.14f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        "High Contrast" -> android.graphics.ColorMatrix().apply {
            val c = 1.24f
            val t = (-0.5f * c + 0.5f) * 255f
            set(
                floatArrayOf(
                    c, 0f, 0f, 0f, t,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        "Vivid Sunset" -> android.graphics.ColorMatrix().apply {
            setSaturation(1.38f)
            postConcat(
                android.graphics.ColorMatrix(
                    floatArrayOf(
                        1.06f, 0f, 0f, 0f, 8f,
                        0f, 0.99f, 0f, 0f, 2f,
                        0f, 0f, 0.92f, 0f, -4f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        "Night Soft" -> android.graphics.ColorMatrix(
            floatArrayOf(
                0.86f, 0f, 0f, 0f, -4f,
                0f, 0.84f, 0f, 0f, -6f,
                0f, 0f, 0.78f, 0f, -8f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        else -> null
    }
}

private fun saveSnapshotBitmapToGallery(
    context: Context,
    videoPath: String,
    posMs: Long,
    title: String,
    preCapturedFrame: android.graphics.Bitmap? = null
): Boolean {
    var ownedExtractedBmp: android.graphics.Bitmap? = null
    return try {
        val frameBmp: android.graphics.Bitmap = preCapturedFrame ?: run {
            val retriever = android.media.MediaMetadataRetriever()
            try {
                when {
                    VaultCryptoStorageEngine.isVaultUri(videoPath) -> {
                        val encFile = VaultCryptoStorageEngine.resolveEncryptedFileForUri(context, videoPath)
                            ?: return false
                        retriever.setDataSource(VaultMediaDataSource(context, encFile))
                    }
                    videoPath.startsWith("http://", true) || videoPath.startsWith("https://", true) ->
                        retriever.setDataSource(videoPath, HashMap())
                    videoPath.startsWith("content://") ->
                        retriever.setDataSource(context, Uri.parse(videoPath))
                    else -> {
                        try {
                            retriever.setDataSource(videoPath)
                        } catch (_: Exception) {
                            val f = File(videoPath)
                            java.io.FileInputStream(f).use { fis ->
                                retriever.setDataSource(fis.fd, 0L, f.length())
                            }
                        }
                    }
                }
                val fetched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getFrameAtTime(posMs.coerceAtLeast(0L) * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: retriever.getFrameAtTime(posMs.coerceAtLeast(0L) * 1000L)
                        ?: retriever.getFrameAtTime(0L)
                } else {
                    retriever.getFrameAtTime(posMs.coerceAtLeast(0L) * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: retriever.getFrameAtTime(0L)
                }
                ownedExtractedBmp = fetched
                fetched ?: return false
            } finally {
                try { retriever.release() } catch (_: Exception) {}
            }
        }
        val safeName = title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24).ifBlank { "HybridFrame" }
        val fileName = "${safeName}_${System.currentTimeMillis()}.jpg"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "${android.os.Environment.DIRECTORY_PICTURES}/HybridPlayer")
                put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            val wroteOk = try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    frameBmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 94, out)
                } ?: false
            } catch (_: Exception) {
                false
            }
            if (!wroteOk) {
                try { context.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
                return false
            }
            values.clear()
            values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            true
        } else {
            val picDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES)
            val appDir = File(picDir, "HybridPlayer").apply { if (!exists()) mkdirs() }
            val savedFile = File(appDir, fileName)
            FileOutputStream(savedFile).use { out ->
                frameBmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 94, out)
            }
            android.media.MediaScannerConnection.scanFile(
                context,
                arrayOf(savedFile.absolutePath),
                arrayOf("image/jpeg"),
                null
            )
            savedFile.exists() && savedFile.length() > 0L
        }
    } catch (_: Exception) {
        false
    } finally {
        try {
            if (ownedExtractedBmp != null && !ownedExtractedBmp!!.isRecycled) {
                ownedExtractedBmp?.recycle()
            }
        } catch (_: Exception) {}
    }
}

private class VideoSessionHandles {
    var exoPlayer: ExoPlayer? = null
    var mediaPlayer: android.media.MediaPlayer? = null
    var rawMediaPlayer: android.media.MediaPlayer? = null
    var hwSurfaceView: FullScreenStudioSurfaceView? = null
    var textureView: FullScreenStudioVideoView? = null
    var loudnessEnhancer: LoudnessEnhancer? = null

    fun releaseAll() {
        try {
            loudnessEnhancer?.release()
        } catch (_: Exception) {
        }
        loudnessEnhancer = null
        try {
            exoPlayer?.let { exo ->
                try {
                    hwSurfaceView?.let { exo.clearVideoSurfaceView(it) }
                    textureView?.let { exo.clearVideoTextureView(it) }
                } catch (_: Exception) {
                }
                exo.stop()
                exo.release()
            }
        } catch (_: Exception) {
        }
        exoPlayer = null
        try {
            rawMediaPlayer?.let { raw ->
                if (raw.isPlaying) raw.stop()
                raw.release()
            }
        } catch (_: Exception) {
        }
        rawMediaPlayer = null
        try {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        } catch (_: Exception) {
        }
        mediaPlayer = null
        hwSurfaceView = null
        textureView = null
    }
}

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerView(
    videoPath: String,
    initialPositionMs: Long = 0L,
    initialSpeed: Float = 1.0f,
    onProgressUpdate: (Long) -> Unit,
    onBackClick: () -> Unit,
    accentColor: Color = HybridEmerald,
    videoTitle: String = "",
    allVideos: List<MediaItem> = emptyList(),
    onSelectVideo: (MediaItem) -> Unit = {},
    onBackgroundAudioPlay: () -> Unit = {},
    onBackgroundAudioPlayWithPosition: ((Long, Float) -> Unit)? = null,
    onMinimizeToFloatingMiniPlayer: ((Long) -> Unit)? = null,
    onLockInVault: (() -> Unit)? = null,
    onPlayingStateChanged: (Boolean) -> Unit = {},
    onBufferingStateChanged: (Boolean) -> Unit = {},
    onPlaybackError: (String) -> Unit = {},
    showMascotOverlay: Boolean = false,
    onToggleMascotOverlay: (Boolean) -> Unit = {},
    onSpeedChanged: (Float) -> Unit = {}
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val coroutineScope = rememberCoroutineScope()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val prefs = remember { context.getSharedPreferences("HYBRID_PLAYER_PREFS", Context.MODE_PRIVATE) }
    val isSimpleMode = SimpleModeUiState.isEnabled

    var exoPlayerRef by remember { mutableStateOf<ExoPlayer?>(null) }
    var videoViewRef by remember { mutableStateOf<FullScreenStudioVideoView?>(null) }
    var hwSurfaceViewRef by remember { mutableStateOf<FullScreenStudioSurfaceView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    var rawFallbackMediaPlayerRef by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    var loudnessEnhancer by remember { mutableStateOf<LoudnessEnhancer?>(null) }

    fun releaseActiveEngineSync() {
        try {
            loudnessEnhancer?.release()
        } catch (_: Exception) {
        }
        loudnessEnhancer = null
        try {
            exoPlayerRef?.let { exo ->
                try {
                    hwSurfaceViewRef?.let { exo.clearVideoSurfaceView(it) }
                    videoViewRef?.let { exo.clearVideoTextureView(it) }
                } catch (_: Exception) {
                }
                exo.stop()
                exo.release()
            }
        } catch (_: Exception) {
        }
        exoPlayerRef = null
        try {
            rawFallbackMediaPlayerRef?.let { raw ->
                if (raw.isPlaying) raw.stop()
                raw.release()
            }
        } catch (_: Exception) {
        }
        rawFallbackMediaPlayerRef = null
        try {
            mediaPlayerRef?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        } catch (_: Exception) {
        }
        mediaPlayerRef = null
        hwSurfaceViewRef = null
        videoViewRef = null
    }

    var isPlaying by remember(videoPath) { mutableStateOf(true) }
    LaunchedEffect(isPlaying) {
        onPlayingStateChanged(isPlaying)
    }
    DisposableEffect(Unit) {
        onDispose { onPlayingStateChanged(false) }
    }
    var currentPosMs by remember(videoPath) { mutableStateOf(initialPositionMs) }
    var latestKnownPositionMs by remember(videoPath) { mutableStateOf(initialPositionMs) }
    var bufferedPosMs by remember(videoPath) { mutableStateOf(0L) }
    var isUserScrubbing by remember(videoPath) { mutableStateOf(false) }
    var seekLockUntilElapsedMs by remember(videoPath) { mutableStateOf(0L) }
    var pendingSeekTargetMs by remember(videoPath) { mutableStateOf(initialPositionMs) }
    var wasPlayingBeforeStop by remember(videoPath) { mutableStateOf(true) }
    var totalDurationMs by remember(videoPath) { mutableStateOf(1L) }
    var showControls by remember { mutableStateOf(true) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var lastInteractionTime by remember { mutableStateOf(System.currentTimeMillis()) }
    var playerRootTopPx by remember { mutableStateOf(0f) }
    var topHudBottomPx by remember { mutableStateOf(0f) }
    var bottomHudTopPx by remember { mutableStateOf(Float.MAX_VALUE) }

    // Gestures & Pro Engine State
    var brightnessPercent by remember {
        mutableStateOf(prefs.getInt("saved_brightness_pct", 75).coerceIn(2, 100))
    }
    var volumePercent by remember {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        mutableStateOf(((curVol * 100f) / maxVol).toInt().coerceIn(0, 100))
    } // 0% to 200% (Hardware LoudnessEnhancer above 100%)
    var zoomScale by remember(videoPath) { mutableStateOf(1.0f) } // Default 100% (0.5f to 6.0f)
    var upNextDismissedForVideo by remember(videoPath) { mutableStateOf(false) }
    var baseUserSpeed by remember(videoPath) { mutableStateOf(initialSpeed.coerceIn(0.25f, 8.0f)) }
    var playbackSpeed by remember(videoPath) { mutableStateOf(initialSpeed.coerceIn(0.25f, 8.0f)) }
    LaunchedEffect(playbackSpeed) {
        onSpeedChanged(playbackSpeed)
    }
    var hardwareAppliedSpeed by remember(videoPath) { mutableStateOf(initialSpeed.coerceIn(0.25f, 8.0f)) }
    var isLongPressSpeedActive by remember { mutableStateOf(false) }
    var gestureHudState by remember { mutableStateOf<GestureHudState?>(null) }
    var gestureOverlayText by remember { mutableStateOf<String?>(null) }
    var lastManualOrientationMs by remember { mutableStateOf(0L) }
    var manualOrientationMode by remember { mutableStateOf<Int?>(null) }

    // Extra Pro Tools State
    var visualFilter by remember { mutableStateOf("Original") }
    var selectedAudioTrackIndex by remember(videoPath) { mutableStateOf(-1) }
    var subtitlesEnabled by remember(videoPath) { mutableStateOf(false) }
    var subtitleSyncOffsetMs by remember(videoPath) { mutableStateOf(0L) }
    var loadedSubtitleCues by remember(videoPath) { mutableStateOf<List<VideoSubtitleCue>>(emptyList()) }
    var loadedSubtitleFileName by remember(videoPath) { mutableStateOf<String?>(null) }
    var embeddedTextCues by remember(videoPath) { mutableStateOf<List<String>>(emptyList()) }
    var selectedEmbeddedTextTrackIndex by remember(videoPath) { mutableStateOf(-1) }
    var realVideoCodecLabel by remember(videoPath) { mutableStateOf("Hardware H.264/HEVC") }
    var realAudioCodecLabel by remember(videoPath) { mutableStateOf("AAC Stereo") }
    val subtitlePickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch(Dispatchers.IO) {
                val parsed = try {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                        parseSrtOrVttSubtitles(reader.readText())
                    } ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
                withContext(Dispatchers.Main) {
                    if (parsed.isNotEmpty()) {
                        loadedSubtitleCues = parsed
                        loadedSubtitleFileName = uri.lastPathSegment?.substringAfterLast('/') ?: "Subtitle File"
                        subtitlesEnabled = true
                        Toast.makeText(context, "Loaded ${parsed.size} subtitle lines", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "No valid .SRT / .VTT / .ASS cues found", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
    var abPointA by remember(videoPath) { mutableStateOf<Long?>(null) }
    var abPointB by remember(videoPath) { mutableStateOf<Long?>(null) }

    var showThreeDotSheet by remember { mutableStateOf(false) }
    var showAudioTrackDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showFilterDialog by remember { mutableStateOf(false) }
    var showQueueDialog by remember { mutableStateOf(false) }
    var showMediaInfoDialog by remember { mutableStateOf(false) }

    // Sleep Timer ("10m..60m" or "End of Video") & Aspect Ratio / Orientation State
    var videoSleepTimerTotalMinutes by remember { mutableStateOf(0) }
    var videoSleepRemainingSeconds by remember { mutableStateOf(0) }
    var sleepAtEndOfVideo by remember(videoPath) { mutableStateOf(false) }
    var aspectRatioMode by remember { mutableStateOf("Original Fit") }
    var pipSizeMode by remember { mutableStateOf(HybridPipHelper.getSavedSizeMode(context)) }
    var videoSourceRect by remember { mutableStateOf<android.graphics.Rect?>(null) }
    val currentConfig = androidx.compose.ui.platform.LocalConfiguration.current
    val isCurrentlyLandscape = currentConfig.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val isCurrentlyInSystemPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
        (context as? Activity)?.isInPictureInPictureMode == true
    var orientationLabel by remember(isCurrentlyLandscape) {
        mutableStateOf(if (isCurrentlyLandscape) "Landscape" else "Portrait")
    }
    var nativeVideoWidth by remember(videoPath) { mutableStateOf(1920) }
    var nativeVideoHeight by remember(videoPath) { mutableStateOf(1080) }
    LaunchedEffect(isPlaying, pipSizeMode, videoSourceRect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                (context as? Activity)?.setPictureInPictureParams(
                    HybridPipHelper.buildPipParams(
                        context = context,
                        isPlaying = isPlaying,
                        sizeMode = pipSizeMode,
                        autoEnterEnabled = isPlaying,
                        sourceRectHint = videoSourceRect
                    )
                )
            } catch (_: Exception) {
            }
        }
    }
    fun enterCompactSystemPip() {
        try {
            val activity = context as? Activity
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                activity.enterPictureInPictureMode(
                    HybridPipHelper.buildPipParams(
                        context = context,
                        isPlaying = isPlaying,
                        sizeMode = pipSizeMode,
                        autoEnterEnabled = isPlaying,
                        sourceRectHint = videoSourceRect
                    )
                )
            }
        } catch (_: Exception) {
        }
    }
    var isSoftwareFallbackActive by remember(videoPath) { mutableStateOf(false) }
    var preferSoftwareExoCodec by remember(videoPath) { mutableStateOf(false) }
    var attemptedSoftwareExoFallback by remember(videoPath) { mutableStateOf(false) }
    var softwareFallbackBitmap by remember(videoPath) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var isGestureNavMode by remember {
        mutableStateOf(SystemNavBarModeHelper.isGestureNavigationEnabled(context, hostView))
    }
    var isPartialDownloadStream by remember(videoPath) {
        mutableStateOf(
            com.example.data.scanner.DeepMediaScanner.isFileNamePartialDownload(videoPath, null)
        )
    }
    var partialPlayableDurationMs by remember(videoPath) { mutableStateOf(0L) }
    var partialLiveBytes by remember(videoPath) { mutableStateOf(0L) }
    LaunchedEffect(videoPath) {
        if (!videoPath.startsWith("content://") &&
            !videoPath.startsWith("http", true) &&
            !VaultCryptoStorageEngine.isVaultUri(videoPath)
        ) {
            val (detectedPartial, liveLen) = withContext(Dispatchers.IO) {
                val f = File(videoPath)
                val isPart = com.example.data.scanner.DeepMediaScanner.isFileNamePartialDownload(videoPath, f)
                val bytes = runCatching { f.length() }.getOrDefault(0L)
                isPart to bytes
            }
            isPartialDownloadStream = detectedPartial
            partialLiveBytes = liveLen
        }
    }
    val isNetworkStream = remember(videoPath) {
        videoPath.startsWith("http://", ignoreCase = true) ||
            videoPath.startsWith("https://", ignoreCase = true) ||
            videoPath.startsWith("rtsp://", ignoreCase = true) ||
            videoPath.startsWith("rtmp://", ignoreCase = true)
    }
    var isStreamBuffering by remember(videoPath) { mutableStateOf(isNetworkStream) }
    var streamBufferPercent by remember(videoPath) { mutableStateOf(0) }
    var streamErrorMessage by remember(videoPath) { mutableStateOf<String?>(null) }
    var incompleteRecoveryMessage by remember(videoPath) { mutableStateOf<String?>(null) }
    var corruptSkipAttempts by remember(videoPath) { mutableIntStateOf(0) }
    var lastRecoveryOriginMs by remember(videoPath) { mutableStateOf(0L) }
    LaunchedEffect(isStreamBuffering) {
        onBufferingStateChanged(isStreamBuffering)
    }
    LaunchedEffect(streamErrorMessage) {
        val err = streamErrorMessage
        if (!err.isNullOrBlank()) {
            onPlaybackError(err)
        }
    }
    DisposableEffect(Unit) {
        onDispose { onBufferingStateChanged(false) }
    }
    var streamRetryNonce by remember(videoPath) { mutableIntStateOf(0) }
    val streamNetworkHeaders = remember {
        mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36",
            "Accept" to "*/*",
            "Connection" to "keep-alive"
        )
    }

    // Pro Feature Toggles (Auto-Play Next, Shuffle, Loop 1, Night Eye, Mirror Flip, Mute, Favorite, Speed Dialog)
    var isAutoPlayNextEnabled by remember {
        mutableStateOf(prefs.getBoolean("auto_play_next_video", true))
    }
    var isShuffleActive by remember { mutableStateOf(false) }
    var isLoopSingleActive by remember { mutableStateOf(false) }
    var isNightEyeActive by remember { mutableStateOf(false) }
    var isMirrorFlipped by remember { mutableStateOf(false) }
    val requiresTextureFxLayer = isMirrorFlipped || visualFilter != "Original"
    var attachedToTextureFx by remember(videoPath) { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var volumeBeforeMute by remember { mutableStateOf(100) }
    var isFavorite by remember(videoPath) {
        mutableStateOf(prefs.getBoolean("fav_video_${videoPath.hashCode()}", false))
    }
    var isHardwareDecoderActive by remember(videoPath) { mutableStateOf(true) }
    LaunchedEffect(isSoftwareFallbackActive, preferSoftwareExoCodec) {
        isHardwareDecoderActive = !isSoftwareFallbackActive && !preferSoftwareExoCodec
    }
    var showSpeedDialog by remember { mutableStateOf(false) }

    // Keep player volumePercent synchronized when user presses physical Volume +/- hardware keys
    DisposableEffect(context) {
        val volObserver = object : android.database.ContentObserver(
            android.os.Handler(android.os.Looper.getMainLooper())
        ) {
            override fun onChange(selfChange: Boolean) {
                try {
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val sysPct = ((curVol * 100f) / maxVol).toInt().coerceIn(0, 100)
                    if (!isMuted && (volumePercent <= 100 || sysPct < 100)) {
                        volumePercent = sysPct
                        if (sysPct < 100) {
                            try { loudnessEnhancer?.enabled = false } catch (_: Exception) {}
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
        try {
            context.contentResolver.registerContentObserver(
                android.provider.Settings.System.CONTENT_URI,
                true,
                volObserver
            )
        } catch (_: Exception) {
        }
        onDispose {
            try { context.contentResolver.unregisterContentObserver(volObserver) } catch (_: Exception) {}
        }
    }

    fun handleVideoCompletion() {
        if (sleepAtEndOfVideo) {
            sleepAtEndOfVideo = false
            videoSleepTimerTotalMinutes = 0
            videoSleepRemainingSeconds = 0
            try { exoPlayerRef?.pause() } catch (_: Exception) {}
            try { mediaPlayerRef?.pause() } catch (_: Exception) {}
            try { rawFallbackMediaPlayerRef?.pause() } catch (_: Exception) {}
            isPlaying = false
            Toast.makeText(context, "Sleep Timer: Video Ended — Playback Paused", Toast.LENGTH_LONG).show()
            return
        }
        if (isLoopSingleActive) {
            seekLockUntilElapsedMs = android.os.SystemClock.elapsedRealtime() + 1_000L
            pendingSeekTargetMs = 0L
            exoPlayerRef?.let { exo ->
                try {
                    exo.seekTo(0L)
                    exo.play()
                    currentPosMs = 0L
                    latestKnownPositionMs = 0L
                    isPlaying = true
                    return
                } catch (_: Exception) {
                }
            }
            try { mediaPlayerRef?.seekTo(0) } catch (_: Exception) {}
            try { rawFallbackMediaPlayerRef?.seekTo(0) } catch (_: Exception) {}
            currentPosMs = 0L
            latestKnownPositionMs = 0L
            try { mediaPlayerRef?.start() } catch (_: Exception) {}
            try { rawFallbackMediaPlayerRef?.start() } catch (_: Exception) {}
            isPlaying = true
        } else if (allVideos.isNotEmpty() && isAutoPlayNextEnabled) {
            val idx = allVideos.indexOfFirst { it.path == videoPath }
            val nextIdx = if (isShuffleActive) {
                val candidates = (0 until allVideos.size).filter { it != idx }
                if (candidates.isNotEmpty()) candidates.random() else 0
            } else {
                if (idx >= 0) (idx + 1) % allVideos.size else 0
            }
            onSelectVideo(allVideos[nextIdx])
        } else {
            isPlaying = false
        }
    }

    fun toggleFavorite() {
        val next = !isFavorite
        isFavorite = next
        prefs.edit().putBoolean("fav_video_${videoPath.hashCode()}", next).apply()
        gestureOverlayText = if (next) "❤️ Added to Favorites" else "💔 Removed from Favorites"
        Toast.makeText(context, gestureOverlayText, Toast.LENGTH_SHORT).show()
    }

    // Live 1-Second Countdown for Video Sleep Timer (supports fixed minutes OR End of Video)
    LaunchedEffect(videoSleepTimerTotalMinutes, isPlaying) {
        if (videoSleepTimerTotalMinutes > 0 && isPlaying) {
            while (videoSleepRemainingSeconds > 0 && isPlaying && videoSleepTimerTotalMinutes > 0) {
                delay(1000L)
                val nextSec = (videoSleepRemainingSeconds - 1).coerceAtLeast(0)
                videoSleepRemainingSeconds = nextSec
                if (nextSec <= 0) {
                    videoSleepTimerTotalMinutes = 0
                    try { exoPlayerRef?.pause() } catch (_: Exception) {}
                    try { mediaPlayerRef?.pause() } catch (_: Exception) {}
                    try { rawFallbackMediaPlayerRef?.pause() } catch (_: Exception) {}
                    isPlaying = false
                    Toast.makeText(context, "Sleep Timer Reached — Playback Paused", Toast.LENGTH_LONG).show()
                    break
                }
            }
        }
    }

    val displayTitle = remember(videoTitle, videoPath) {
        if (videoTitle.isNotBlank()) {
            videoTitle
        } else {
            videoPath.substringAfterLast('/').substringBefore('?').substringBeforeLast('.').ifEmpty { "Video Player" }
        }
    }

    fun applyBrightnessToWindow(newPct: Int) {
        val clamped = newPct.coerceIn(2, 100)
        brightnessPercent = clamped
        prefs.edit().putInt("saved_brightness_pct", clamped).apply()
        try {
            val activity = context as? Activity
            val lp = activity?.window?.attributes
            lp?.screenBrightness = clamped / 100f
            activity?.window?.attributes = lp
        } catch (_: Exception) {
        }
    }

    fun updateVolumeWithBoost(newVolPct: Int, triggerManualHaptic: Boolean = false) {
        val clamped = newVolPct.coerceIn(0, 200)
        if (triggerManualHaptic && (clamped == 0 || clamped == 100 || clamped == 200) && clamped != volumePercent) {
            VideoGestureHelper.triggerHapticPulse(context, hostView, HapticPulseType.BOUNDARY_LIMIT)
        }
        volumePercent = clamped
        if (clamped > 0 && isMuted) isMuted = false

        val maxSysVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val sysTarget = ((clamped.coerceAtMost(100) / 100f) * maxSysVol).toInt()
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, sysTarget, 0)
        } catch (_: Exception) {
        }

        try {
            val playerGain = if (clamped == 0) 0f else 1f
            exoPlayerRef?.volume = playerGain
            mediaPlayerRef?.setVolume(playerGain, playerGain)
            rawFallbackMediaPlayerRef?.setVolume(playerGain, playerGain)
        } catch (_: Exception) {
        }

        // Apply Hardware LoudnessEnhancer for 101% - 200%
        try {
            if (clamped > 100) {
                val gainMb = (clamped - 100) * 18 // Up to +1800 mB
                loudnessEnhancer?.setTargetGain(gainMb)
                loudnessEnhancer?.enabled = true
            } else {
                loudnessEnhancer?.enabled = false
            }
        } catch (_: Exception) {
        }
    }

    fun toggleMute() {
        val nextMuted = !isMuted
        isMuted = nextMuted
        val gain = if (nextMuted) 0f else 1f
        try { exoPlayerRef?.volume = gain } catch (_: Exception) {}
        try { mediaPlayerRef?.setVolume(gain, gain) } catch (_: Exception) {}
        try { rawFallbackMediaPlayerRef?.setVolume(gain, gain) } catch (_: Exception) {}
        try {
            if (nextMuted) {
                loudnessEnhancer?.enabled = false
            } else if (volumePercent > 100) {
                loudnessEnhancer?.setTargetGain((volumePercent - 100) * 18)
                loudnessEnhancer?.enabled = true
            }
        } catch (_: Exception) {
        }
        gestureOverlayText = if (nextMuted) "Muted" else "Sound ON ($volumePercent%)"
    }

    fun applyHardwarePlaybackSpeed(
        targetMp: android.media.MediaPlayer? = mediaPlayerRef,
        explicitSpeed: Float = playbackSpeed
    ) {
        val safeSpeed = explicitSpeed.coerceIn(0.25f, 8.0f)
        var maxAcceptedSpeed = safeSpeed

        exoPlayerRef?.let { exo ->
            try {
                exo.playbackParameters = androidx.media3.common.PlaybackParameters(safeSpeed, 1.0f)
                maxAcceptedSpeed = safeSpeed
            } catch (_: Exception) {
                try {
                    val clampedExo = safeSpeed.coerceIn(0.25f, 4.0f)
                    exo.setPlaybackSpeed(clampedExo)
                    maxAcceptedSpeed = clampedExo
                } catch (_: Exception) {
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && exoPlayerRef == null) {
            val activeMps = listOfNotNull(targetMp, mediaPlayerRef, rawFallbackMediaPlayerRef).distinct()
            for (mp in activeMps) {
                var appliedToMp = false
                val candidates = listOf(safeSpeed, 4.0f, 3.0f, 2.5f, 2.0f, 1.5f, 1.0f)
                    .filter { it <= safeSpeed + 0.01f }
                    .distinct()
                for (candidate in candidates) {
                    try {
                        val params = try {
                            mp.playbackParams.allowDefaults()
                        } catch (_: Exception) {
                            PlaybackParams().allowDefaults()
                        }
                        mp.playbackParams = params.setSpeed(candidate).setPitch(1.0f)
                        maxAcceptedSpeed = candidate
                        appliedToMp = true
                        break
                    } catch (_: Exception) {
                    }
                }
                if (!appliedToMp) {
                    maxAcceptedSpeed = 1.0f
                }
            }
        }
        hardwareAppliedSpeed = maxAcceptedSpeed
    }

    // Apply hardware PlaybackParams speed whenever playbackSpeed or active state changes
    LaunchedEffect(playbackSpeed, exoPlayerRef, mediaPlayerRef, rawFallbackMediaPlayerRef, isPlaying) {
        if (isPlaying) {
            applyHardwarePlaybackSpeed(mediaPlayerRef, playbackSpeed)
        }
    }

    // Fallback high-speed assist ONLY when non-ExoPlayer MediaPlayer hardware caps speed below target
    LaunchedEffect(playbackSpeed, hardwareAppliedSpeed, isPlaying, exoPlayerRef, mediaPlayerRef, rawFallbackMediaPlayerRef) {
        if (isPlaying && !isSoftwareFallbackActive && exoPlayerRef == null && playbackSpeed > hardwareAppliedSpeed + 0.25f) {
            while (isPlaying && exoPlayerRef == null && playbackSpeed > hardwareAppliedSpeed + 0.25f) {
                delay(280L)
                try {
                    val extraFactor = (playbackSpeed - hardwareAppliedSpeed).coerceIn(0.25f, 6.0f)
                    val boostDeltaMs = (280L * extraFactor).toLong()
                    val mp = mediaPlayerRef ?: rawFallbackMediaPlayerRef
                    if (mp != null && mp.isPlaying) {
                        val dur = mp.duration.toLong().takeIf { it > 0L } ?: totalDurationMs
                        val nextPos = (mp.currentPosition.toLong() + boostDeltaMs).coerceIn(0L, dur)
                        seekLockUntilElapsedMs = android.os.SystemClock.elapsedRealtime() + 320L
                        pendingSeekTargetMs = nextPos
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            mp.seekTo(nextPos, android.media.MediaPlayer.SEEK_CLOSEST)
                        } else {
                            mp.seekTo(nextPos.toInt())
                        }
                        currentPosMs = nextPos
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    // Orientation & Screen-Lock Controller:
    // 1. When Screen Lock is ON -> hard-locks current orientation (SCREEN_ORIENTATION_LOCKED) so screen never rotates accidentally.
    // 2. When user manually taps Rotate (Portrait/Landscape) -> holds that chosen orientation persistently.
    // 3. Otherwise -> follows system Auto-Rotate (FULL_SENSOR when ON, Portrait when system Auto-Rotate is OFF).
    val orientationLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(isScreenLocked, manualOrientationMode, orientationLifecycleOwner) {
        val activity = context as? Activity

        fun isSystemAutoRotateOn(): Boolean = try {
            android.provider.Settings.System.getInt(
                context.contentResolver,
                android.provider.Settings.System.ACCELEROMETER_ROTATION,
                0
            ) == 1
        } catch (_: Exception) {
            false
        }

        fun applyPlayerOrientation() {
            try {
                val target = when {
                    isScreenLocked -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED
                    manualOrientationMode != null -> manualOrientationMode!!
                    isSystemAutoRotateOn() -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                    else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
                if (activity?.requestedOrientation != target) {
                    activity?.requestedOrientation = target
                }
            } catch (_: Exception) {
            }
        }

        applyPlayerOrientation()

        var lastDetectedBucket = -1
        val orientationListener = object : android.view.OrientationEventListener(
            context,
            android.hardware.SensorManager.SENSOR_DELAY_NORMAL
        ) {
            override fun onOrientationChanged(degrees: Int) {
                if (isScreenLocked || degrees == ORIENTATION_UNKNOWN) {
                    return
                }
                // Only auto-rotate physically when NO manual lock is held AND system Auto-Rotate is ON
                if (manualOrientationMode != null || !isSystemAutoRotateOn()) {
                    return
                }
                val newBucket = when {
                    degrees >= 335 || degrees <= 25 -> 0
                    degrees in 65..115 -> 90
                    degrees in 155..205 -> 180
                    degrees in 245..295 -> 270
                    else -> -1
                }
                if (newBucket != -1 && newBucket != lastDetectedBucket) {
                    lastDetectedBucket = newBucket
                    applyPlayerOrientation()
                }
            }
        }

        fun updateOrientationSensor(shouldListen: Boolean) {
            try {
                if (shouldListen && !isScreenLocked && manualOrientationMode == null && isSystemAutoRotateOn() && orientationListener.canDetectOrientation()) {
                    orientationListener.enable()
                } else {
                    orientationListener.disable()
                }
            } catch (_: Exception) {
            }
        }

        updateOrientationSensor(shouldListen = !isScreenLocked)

        val lifecycleObserver = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START,
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    applyPlayerOrientation()
                    updateOrientationSensor(true)
                }
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> updateOrientationSensor(false)
                else -> {}
            }
        }
        orientationLifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            try {
                orientationLifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            } catch (_: Exception) {
            }
            try {
                orientationListener.disable()
            } catch (_: Exception) {
            }
        }
    }

    // Block accidental Back button exit when Screen Lock is enabled
    androidx.activity.compose.BackHandler(enabled = isScreenLocked) {
        showControls = true
        lastInteractionTime = System.currentTimeMillis()
        Toast.makeText(context, "🔒 Screen Locked — Tap the Lock icon to unlock", Toast.LENGTH_SHORT).show()
    }

    val isAnyOverlayDialogOpen = showThreeDotSheet ||
        showAudioTrackDialog ||
        showSubtitleDialog ||
        showFilterDialog ||
        showQueueDialog ||
        showMediaInfoDialog ||
        showSpeedDialog

    val latestShowControls by rememberUpdatedState(showControls)
    val latestIsScreenLocked by rememberUpdatedState(isScreenLocked)
    val latestAnyOverlayDialogOpen by rememberUpdatedState(isAnyOverlayDialogOpen)

    fun applyNavAndStatusBarPolicy(
        forceControlsShown: Boolean = latestShowControls,
        locked: Boolean = latestIsScreenLocked,
        overlayOpen: Boolean = latestAnyOverlayDialogOpen
    ) {
        try {
            val activity = context as? Activity
            val window = activity?.window ?: return
            val navMode = SystemNavBarModeHelper.detectSystemNavMode(context, hostView)
            val gestureNav = navMode == SystemNavMode.GESTURE
            isGestureNavMode = gestureNav
            val showSystemBars = SystemNavBarModeHelper.shouldShowSystemBarsInVideoPlayer(
                navMode = navMode,
                controlsVisible = forceControlsShown,
                isScreenLocked = locked,
                isAnyOverlayDialogOpen = overlayOpen
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        } else {
                            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

            if (showSystemBars) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = android.graphics.Color.BLACK
                }
                controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    @Suppress("DEPRECATION")
                    window.decorView.systemUiVisibility = (
                        android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        )
                }
            } else {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                }
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    @Suppress("DEPRECATION")
                    window.decorView.systemUiVisibility = (
                        android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            or android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            or android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                        )
                }
            }
        } catch (_: Exception) {
        }
    }

    // Observe live Android system navigation bar mode changes (Gesture <-> 3-Button) and window focus regain
    DisposableEffect(context, hostView) {
        val disposeNavObserver = SystemNavBarModeHelper.registerNavModeObserver(context) {
            applyNavAndStatusBarPolicy()
        }
        val activity = context as? Activity
        val decorView = activity?.window?.decorView
        val focusListener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) {
                applyNavAndStatusBarPolicy()
            }
        }
        runCatching {
            decorView?.viewTreeObserver?.addOnWindowFocusChangeListener(focusListener)
        }
        onDispose {
            disposeNavObserver()
            runCatching {
                decorView?.viewTreeObserver?.removeOnWindowFocusChangeListener(focusListener)
            }
        }
    }

    // Apply Navigation Bar Policy (Hide ALL system bars including 3-button nav whenever HUD hides or locked)
    DisposableEffect(isCurrentlyLandscape, isScreenLocked, isGestureNavMode) {
        applyNavAndStatusBarPolicy()
        onDispose { }
    }

    // Keep screen continuously awake across the ENTIRE VideoPlayerView session (prevents OEM Off-Screen Guard / Screen Timeout mid-video)
    DisposableEffect(Unit) {
        val activity = context as? Activity
        try {
            activity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } catch (_: Exception) {
        }
        onDispose {
            try {
                activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } catch (_: Exception) {
            }
        }
    }

    // Save original window brightness and restore system bars & brightness when exiting VideoPlayerView
    DisposableEffect(Unit) {
        val activity = context as? Activity
        val originalWindowBrightness = try {
            activity?.window?.attributes?.screenBrightness
                ?: android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } catch (_: Exception) {
            android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        onDispose {
            try {
                val window = activity?.window
                if (window != null) {
                    val lp = window.attributes
                    lp.screenBrightness = originalWindowBrightness
                    window.attributes = lp
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                        @Suppress("DEPRECATION")
                        window.navigationBarColor = android.graphics.Color.BLACK
                    }
                    val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                    controller.systemBarsBehavior =
                        androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                    controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                        @Suppress("DEPRECATION")
                        window.decorView.systemUiVisibility = (
                            android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            )
                    }
                    window.decorView.requestApplyInsets()
                    val sysAutoRotateEnabled = try {
                        android.provider.Settings.System.getInt(
                            context.contentResolver,
                            android.provider.Settings.System.ACCELEROMETER_ROTATION,
                            0
                        ) == 1
                    } catch (_: Exception) {
                        false
                    }
                    activity.requestedOrientation = if (sysAutoRotateEnabled) {
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                    } else {
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    LaunchedEffect(isAnyOverlayDialogOpen) {
        if (!isAnyOverlayDialogOpen) {
            lastInteractionTime = System.currentTimeMillis()
        }
    }

    // Re-enforce hidden system bars if OS/OEM temporarily re-surfaces the 3-button nav bar while HUD is hidden
    DisposableEffect(hostView) {
        var lastRehideMs = 0L
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(hostView) { v, insets ->
            val navVisible = insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
            if (navVisible && (!latestShowControls || latestIsScreenLocked) && !latestAnyOverlayDialogOpen) {
                val now = System.currentTimeMillis()
                if (now - lastRehideMs > 180L) {
                    lastRehideMs = now
                    v.post {
                        if (!latestShowControls || latestIsScreenLocked) {
                            applyNavAndStatusBarPolicy()
                        }
                    }
                }
            }
            androidx.core.view.ViewCompat.onApplyWindowInsets(v, insets)
        }
        onDispose {
            runCatching {
                androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(hostView, null)
            }
        }
    }

    // Auto-Hide Controls Timer: 2.2s minimal hide when screen locked, 10s when unlocked (pauses while tool dialogs are open)
    LaunchedEffect(showControls, lastInteractionTime, isPlaying, isScreenLocked, isAnyOverlayDialogOpen) {
        if (showControls && !isAnyOverlayDialogOpen) {
            val hideTimeoutMs = if (isScreenLocked) 2_200L else CONTROLS_AUTO_HIDE_DELAY_MS
            delay(hideTimeoutMs)
            if (System.currentTimeMillis() - lastInteractionTime >= hideTimeoutMs && !isAnyOverlayDialogOpen) {
                showControls = false
            }
        }
    }

    // Enforce synchronized HUD + system bar visibility (3-button & status bar hide cleanly with controls / lock)
    LaunchedEffect(showControls, isScreenLocked, isGestureNavMode, isAnyOverlayDialogOpen, isCurrentlyLandscape) {
        applyNavAndStatusBarPolicy(
            forceControlsShown = showControls,
            locked = isScreenLocked,
            overlayOpen = isAnyOverlayDialogOpen
        )
        if (!showControls || isScreenLocked || isGestureNavMode) {
            delay(60L)
            if (!latestShowControls || latestIsScreenLocked || isGestureNavMode) {
                applyNavAndStatusBarPolicy()
            }
            delay(180L)
            if (!latestShowControls || latestIsScreenLocked || isGestureNavMode) {
                applyNavAndStatusBarPolicy()
            }
            delay(320L)
            if (!latestShowControls || latestIsScreenLocked || isGestureNavMode) {
                applyNavAndStatusBarPolicy()
            }
        }
    }

    // Auto-clear transient gesture / zoom / step overlay pills cleanly
    LaunchedEffect(gestureOverlayText) {
        val currentText = gestureOverlayText ?: return@LaunchedEffect
        val clearMs = if (currentText.startsWith("Zoom", ignoreCase = true)) 3_500L else 1_800L
        delay(clearMs)
        if (gestureOverlayText == currentText) {
            gestureOverlayText = null
        }
    }

    // Unified helper functions that work seamlessly across ExoPlayer, MediaPlayer, and SW Frame Mode
    fun isVideoCurrentlyPlaying(): Boolean {
        if (isSoftwareFallbackActive) return isPlaying
        return try {
            exoPlayerRef?.isPlaying == true || mediaPlayerRef?.isPlaying == true || rawFallbackMediaPlayerRef?.isPlaying == true
        } catch (_: Exception) {
            false
        }
    }

    fun getCurrentVideoPositionMs(): Long {
        if (isSoftwareFallbackActive) return currentPosMs
        return try {
            exoPlayerRef?.let { exo ->
                return exo.currentPosition.coerceAtLeast(0L)
            }
            (mediaPlayerRef ?: rawFallbackMediaPlayerRef)?.currentPosition?.toLong()?.coerceAtLeast(0L) ?: currentPosMs
        } catch (_: Exception) {
            currentPosMs
        }
    }

    fun getEffectiveCurrentPositionMs(): Long {
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        return if (isUserScrubbing || nowElapsed < seekLockUntilElapsedMs) {
            currentPosMs
        } else {
            getCurrentVideoPositionMs()
        }
    }

    fun getTotalVideoDurationMs(): Long {
        if (isPartialDownloadStream && partialPlayableDurationMs >= 1000L) {
            return partialPlayableDurationMs
        }
        if (isSoftwareFallbackActive) return totalDurationMs.coerceAtLeast(1000L)
        return try {
            exoPlayerRef?.let { exo ->
                val exoDur = exo.duration
                if (exoDur > 0L) return exoDur.coerceAtLeast(1000L)
            }
            val mpDur = (mediaPlayerRef ?: rawFallbackMediaPlayerRef)?.duration?.toLong() ?: totalDurationMs
            mpDur.coerceAtLeast(1000L)
        } catch (_: Exception) {
            totalDurationMs.coerceAtLeast(1000L)
        }
    }

    fun seekVideoToMs(targetMs: Long) {
        val maxDur = getTotalVideoDurationMs()
        val safeMax = if (isPartialDownloadStream && maxDur > 1200L) maxDur - 250L else maxDur
        val clamped = targetMs.coerceIn(0L, safeMax.coerceAtLeast(0L))
        // Protect UI & rapid multi-taps from stale player.currentPosition overwrites while decoder settles
        seekLockUntilElapsedMs = android.os.SystemClock.elapsedRealtime() + 1_300L
        pendingSeekTargetMs = clamped
        currentPosMs = clamped
        if (clamped > 0L) {
            latestKnownPositionMs = clamped
        }
        if (isSoftwareFallbackActive) return
        val exo = exoPlayerRef
        if (exo != null) {
            try {
                exo.setSeekParameters(SeekParameters.EXACT)
                exo.seekTo(clamped)
            } catch (_: Exception) {
            }
        } else {
            val activeMp = mediaPlayerRef ?: rawFallbackMediaPlayerRef
            if (activeMp != null) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        // Never snap backward to previous keyframe when user seeks forward!
                        activeMp.seekTo(clamped, android.media.MediaPlayer.SEEK_CLOSEST)
                    } else {
                        activeMp.seekTo(clamped.toInt())
                    }
                } catch (_: Exception) {
                }
            }
        }
        // Re-assert active playback speed immediately after seeking so speed never drops back to 1.0x
        if (isPlaying && playbackSpeed != 1.0f) {
            applyHardwarePlaybackSpeed(mediaPlayerRef, playbackSpeed)
        }
    }

    fun pauseVideoPlayback() {
        val pos = getEffectiveCurrentPositionMs()
        if (pos > 0L) {
            latestKnownPositionMs = pos
            onProgressUpdate(pos)
        }
        if (!isSoftwareFallbackActive) {
            try { exoPlayerRef?.pause() } catch (_: Exception) {}
            try { if (mediaPlayerRef?.isPlaying == true) mediaPlayerRef?.pause() } catch (_: Exception) {}
            try { if (rawFallbackMediaPlayerRef?.isPlaying == true) rawFallbackMediaPlayerRef?.pause() } catch (_: Exception) {}
        }
        isPlaying = false
    }

    fun startVideoPlayback() {
        if (!isSoftwareFallbackActive) {
            try { exoPlayerRef?.play() } catch (_: Exception) {}
            try { if (mediaPlayerRef?.isPlaying == false) mediaPlayerRef?.start() } catch (_: Exception) {}
            try { if (rawFallbackMediaPlayerRef?.isPlaying == false) rawFallbackMediaPlayerRef?.start() } catch (_: Exception) {}
            applyHardwarePlaybackSpeed(mediaPlayerRef)
        }
        isPlaying = true
    }

    fun postComposeVideoNotification(playingState: Boolean = isPlaying, posMs: Long = currentPosMs) {
        val isVaultPrivate = VaultCryptoStorageEngine.isVaultUri(videoPath)
        MediaNotificationHelper.showOrUpdateNotification(
            context = context,
            title = displayTitle,
            subtitle = "Hybrid Video Player",
            mediaPath = videoPath,
            isVideo = true,
            isPlaying = playingState,
            positionMs = posMs.coerceAtLeast(0L),
            durationMs = totalDurationMs.coerceAtLeast(0L),
            playbackSpeed = playbackSpeed,
            isShuffle = isShuffleActive,
            repeatMode = if (isLoopSingleActive) 2 else 0,
            isFavorite = isFavorite,
            contentIntentActivity = com.example.MainActivity::class.java,
            privateMask = isVaultPrivate
        )
    }

    val latestAllVideos by rememberUpdatedState(allVideos)
    DisposableEffect(videoPath) {
        val delegate = object : MediaNotificationHelper.ControlDelegate {
            override fun onNotificationPlayPause() {
                if (isPlaying) onNotificationPause() else onNotificationPlay()
            }

            override fun onNotificationPlay() {
                startVideoPlayback()
                postComposeVideoNotification(isPlaying, currentPosMs)
            }

            override fun onNotificationPause() {
                pauseVideoPlayback()
                postComposeVideoNotification(isPlaying, currentPosMs)
            }

            override fun onNotificationRewind10s() {
                val target = (getEffectiveCurrentPositionMs() - 10_000L).coerceAtLeast(0L)
                seekVideoToMs(target)
                postComposeVideoNotification(isPlaying, currentPosMs)
            }

            override fun onNotificationFastForward10s() {
                val dur = getTotalVideoDurationMs()
                val target = (getEffectiveCurrentPositionMs() + 10_000L).coerceAtMost(dur)
                seekVideoToMs(target)
                postComposeVideoNotification(isPlaying, currentPosMs)
            }

            override fun onNotificationNext() {
                val queue = latestAllVideos
                if (queue.isNotEmpty()) {
                    val idx = queue.indexOfFirst { it.path == videoPath }
                    val nextIdx = if (idx >= 0) (idx + 1) % queue.size else 0
                    onSelectVideo(queue[nextIdx])
                }
            }

            override fun onNotificationPrevious() {
                val queue = latestAllVideos
                if (queue.isNotEmpty()) {
                    val idx = queue.indexOfFirst { it.path == videoPath }
                    val prevIdx = if (idx > 0) idx - 1 else queue.lastIndex
                    onSelectVideo(queue[prevIdx])
                }
            }

            override fun onNotificationSeekTo(positionMs: Long) {
                seekVideoToMs(positionMs)
                postComposeVideoNotification(isPlaying, currentPosMs)
            }

            override fun onNotificationToggleShuffle() {
                isShuffleActive = !isShuffleActive
                postComposeVideoNotification(isPlaying, currentPosMs)
            }

            override fun onNotificationToggleRepeat() {
                isLoopSingleActive = !isLoopSingleActive
                postComposeVideoNotification(isPlaying, currentPosMs)
            }

            override fun onNotificationToggleFavorite() {
                toggleFavorite()
                postComposeVideoNotification(isPlaying, currentPosMs)
            }

            override fun onNotificationCycleSpeed() {
                val steps = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f, 4.0f)
                val nextIdx = steps.indexOfFirst { kotlin.math.abs(it - playbackSpeed) < 0.08f }
                    .let { if (it < 0) 1 else (it + 1) % steps.size }
                baseUserSpeed = steps[nextIdx]
                playbackSpeed = steps[nextIdx]
                applyHardwarePlaybackSpeed(mediaPlayerRef, playbackSpeed)
                postComposeVideoNotification(isPlaying, currentPosMs)
            }

            override fun onNotificationStop() {
                pauseVideoPlayback()
                MediaNotificationHelper.cancelNotification(context)
            }
        }
        MediaNotificationHelper.setControlDelegate(delegate)
        postComposeVideoNotification(isPlaying, currentPosMs)
        onDispose {
            // If we are still the active delegate (not handed off to Background Audio), dismiss the orphan video notification!
            if (MediaNotificationHelper.getControlDelegate() === delegate) {
                MediaNotificationHelper.setControlDelegate(null)
                MediaNotificationHelper.cancelNotification(context)
            }
            if (currentPosMs > 0L) {
                onProgressUpdate(currentPosMs)
            }
        }
    }

    // Live Partial / Pending Download Byte & Playable Duration Watcher:
    LaunchedEffect(videoPath, isPartialDownloadStream) {
        if (com.example.helpers.VideoPlaybackRecoveryPolicy.shouldProbePartialPlayableDuration(
                isPartialDownloadStream = isPartialDownloadStream,
                isNetworkStream = isNetworkStream
            )
        ) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                var lastSeenBytes = -1L
                while (true) {
                    try {
                        val file = if (!videoPath.startsWith("content://")) File(videoPath) else null
                        val currentBytes = file?.length() ?: 0L
                        if (currentBytes > 0L) {
                            partialLiveBytes = currentBytes
                        }
                        if (currentBytes != lastSeenBytes) {
                            lastSeenBytes = currentBytes
                            val probedMs = probePlayableDurationFromFd(context, videoPath)
                            if (probedMs >= 1000L) {
                                val safeProbed = maxOf(probedMs, latestKnownPositionMs)
                                partialPlayableDurationMs = maxOf(partialPlayableDurationMs, safeProbed)
                                if (totalDurationMs <= 1000L || partialPlayableDurationMs > totalDurationMs) {
                                    totalDurationMs = partialPlayableDurationMs
                                }
                            } else if (partialPlayableDurationMs <= 0L) {
                                val fallbackMs = ((currentBytes / (180 * 1024f)) * 1000L).toLong().coerceAtLeast(1000L)
                                partialPlayableDurationMs = fallbackMs
                                if (totalDurationMs <= 1000L) totalDurationMs = fallbackMs
                            }
                        }
                    } catch (_: Exception) {
                    }
                    delay(2000L)
                }
            }
        }
    }

    // Universal Software Frame + Synced Audio Fallback for 8K/4K/2K codecs (e.g. 8K on 4K-capped Realme 6) & Partial Downloads
    LaunchedEffect(isSoftwareFallbackActive, videoPath) {
        if (isSoftwareFallbackActive) {
            var companionAudioExo: ExoPlayer? = null
            var companionAudioReady = false
            val swSourceUri = when {
                VaultCryptoStorageEngine.isVaultUri(videoPath) ||
                    isNetworkStream ||
                    videoPath.startsWith("http://", true) ||
                    videoPath.startsWith("https://", true) ||
                    videoPath.startsWith("content://") ||
                    videoPath.startsWith("android.resource://") -> Uri.parse(videoPath)
                else -> {
                    val f = File(videoPath)
                    if (f.exists()) Uri.fromFile(f) else Uri.parse(videoPath)
                }
            }
            try {
                val startAudioAtMs = currentPosMs.coerceAtLeast(0L)
                val audioOnlyRenderers = HybridMediaEngineFactory.createAudioRenderersFactory(
                    context = context,
                    stereoProcessor = null,
                    preferSoftwareAudio = true
                )
                val audioMediaFactory = DefaultMediaSourceFactory(
                    VaultCryptoStorageEngine.createDefaultDataSourceFactory(context),
                    HybridMediaEngineFactory.createUniversalExtractorsFactory()
                )
                val audioExo = ExoPlayer.Builder(context, audioOnlyRenderers)
                    .setMediaSourceFactory(audioMediaFactory)
                    .setAudioAttributes(
                        Media3AudioAttributes.Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                            .build(),
                        true
                    )
                    .setHandleAudioBecomingNoisy(true)
                    .setWakeMode(C.WAKE_MODE_LOCAL)
                    .build().apply {
                        trackSelectionParameters = trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                            .build()
                        addListener(object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                if (playbackState == Player.STATE_READY) {
                                    companionAudioReady = true
                                }
                            }
                        })
                        setMediaItem(Media3MediaItem.fromUri(swSourceUri))
                        if (startAudioAtMs > 0L) {
                            seekTo(startAudioAtMs)
                        }
                        volume = if (isMuted || volumePercent == 0) 0f else 1f
                        runCatching { setPlaybackSpeed(playbackSpeed.coerceIn(0.25f, 4.0f)) }
                        prepare()
                        playWhenReady = isPlaying
                    }
                companionAudioExo = audioExo
            } catch (_: Throwable) {
            }

            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val retriever = android.media.MediaMetadataRetriever()
                    var pfd: android.os.ParcelFileDescriptor? = null
                    try {
                        if (VaultCryptoStorageEngine.isVaultUri(videoPath)) {
                            val encFile = VaultCryptoStorageEngine.resolveEncryptedFileForUri(context, videoPath)
                            if (encFile != null) {
                                retriever.setDataSource(VaultMediaDataSource(context, encFile))
                            }
                        } else if (videoPath.startsWith("content://")) {
                            pfd = context.contentResolver.openFileDescriptor(Uri.parse(videoPath), "r")
                            if (pfd != null) {
                                retriever.setDataSource(pfd.fileDescriptor)
                            } else {
                                retriever.setDataSource(context, Uri.parse(videoPath))
                            }
                        } else if (isNetworkStream) {
                            retriever.setDataSource(videoPath, streamNetworkHeaders)
                        } else {
                            val rawFile = File(videoPath)
                            if (rawFile.exists()) {
                                pfd = android.os.ParcelFileDescriptor.open(rawFile, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                                retriever.setDataSource(pfd.fileDescriptor, 0L, rawFile.length().coerceAtLeast(1L))
                            } else {
                                retriever.setDataSource(videoPath)
                            }
                        }
                        val probedPlayable = if (partialPlayableDurationMs >= 1000L) {
                            partialPlayableDurationMs
                        } else {
                            probePlayableDurationFromFd(context, videoPath)
                        }
                        val durStr = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                        val metaDur = durStr?.toLongOrNull() ?: 0L
                        val dur = when {
                            isPartialDownloadStream && probedPlayable >= 1000L -> probedPlayable
                            probedPlayable in 1000L until (metaDur - 3000L) -> probedPlayable
                            metaDur >= 1000L -> metaDur
                            probedPlayable >= 1000L -> probedPlayable
                            else -> totalDurationMs.coerceAtLeast(2000L)
                        }
                        totalDurationMs = dur
                        val vw = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
                        val vh = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
                        nativeVideoWidth = vw
                        nativeVideoHeight = vh

                        // Adaptive preview scale: lighter on 8K streams so frame extraction runs fluidly on Helio G90T
                        val isEightK = HybridMediaEngineFactory.isEightKOrHigher(vw, vh)
                        val maxTargetW = if (isEightK) 640f else 854f
                        val maxTargetH = if (isEightK) 360f else 480f
                        val scaleRatio = minOf(maxTargetW / vw.coerceAtLeast(1), maxTargetH / vh.coerceAtLeast(1), 1f)
                        val targetW = (vw * scaleRatio).toInt().coerceAtLeast(320)
                        val targetH = (vh * scaleRatio).toInt().coerceAtLeast(180)

                        val startAtMs = currentPosMs.coerceIn(0L, dur)
                        val firstBmp = try {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                retriever.getScaledFrameAtTime(startAtMs * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetW, targetH)
                                    ?: retriever.getFrameAtTime(startAtMs * 1000L)
                            } else {
                                retriever.getFrameAtTime(startAtMs * 1000L)
                            }
                        } catch (_: Exception) {
                            null
                        }
                        if (firstBmp != null) {
                            softwareFallbackBitmap = firstBmp
                        }

                        var consecutiveNullFrames = 0
                        var lastTickMs = System.currentTimeMillis()
                        while (isSoftwareFallbackActive) {
                            val activeAudio = companionAudioExo
                            val playingNow = isPlaying
                            val scrubbingNow = isUserScrubbing
                            val speedNow = playbackSpeed.coerceIn(0.25f, 4.0f)
                            val desiredVol = if (isMuted || volumePercent == 0) 0f else 1f
                            var syncedAudioPosMs: Long? = null

                            if (activeAudio != null) {
                                withContext(Dispatchers.Main) {
                                    runCatching {
                                        activeAudio.volume = desiredVol
                                        if (kotlin.math.abs(activeAudio.playbackParameters.speed - speedNow) > 0.05f) {
                                            activeAudio.setPlaybackSpeed(speedNow)
                                        }
                                        val audioPos = activeAudio.currentPosition.coerceAtLeast(0L)
                                        if (playingNow && !scrubbingNow) {
                                            if (!activeAudio.isPlaying && activeAudio.playbackState == Player.STATE_READY) {
                                                activeAudio.play()
                                            }
                                            if (companionAudioReady && kotlin.math.abs(audioPos - currentPosMs) > 900L) {
                                                activeAudio.seekTo(currentPosMs)
                                            } else if (companionAudioReady) {
                                                syncedAudioPosMs = audioPos
                                            }
                                        } else {
                                            if (activeAudio.isPlaying) {
                                                activeAudio.pause()
                                            }
                                            if (scrubbingNow && companionAudioReady && kotlin.math.abs(audioPos - currentPosMs) > 400L) {
                                                activeAudio.seekTo(currentPosMs)
                                            }
                                        }
                                    }
                                }
                            }

                            if (playingNow && !scrubbingNow) {
                                val now = System.currentTimeMillis()
                                val rawDelta = (now - lastTickMs).coerceIn(16L, 250L)
                                val elapsed = (rawDelta * speedNow).toLong().coerceIn(8L, 2000L)
                                lastTickMs = now
                                val effectiveMax = if (partialPlayableDurationMs >= 1000L) partialPlayableDurationMs else totalDurationMs
                                val nextPos = syncedAudioPosMs ?: (currentPosMs + elapsed)
                                if (nextPos >= effectiveMax) {
                                    withContext(Dispatchers.Main) {
                                        handleVideoCompletion()
                                    }
                                    consecutiveNullFrames = 0
                                } else {
                                    currentPosMs = nextPos
                                    latestKnownPositionMs = nextPos
                                }
                                val frameBmp = try {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                        retriever.getScaledFrameAtTime(
                                            currentPosMs * 1000L,
                                            android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                            targetW,
                                            targetH
                                        ) ?: retriever.getFrameAtTime(currentPosMs * 1000L)
                                    } else {
                                        retriever.getFrameAtTime(
                                            currentPosMs * 1000L,
                                            android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                                        ) ?: retriever.getFrameAtTime(currentPosMs * 1000L)
                                    }
                                } catch (_: Exception) {
                                    null
                                }
                                if (frameBmp != null) {
                                    softwareFallbackBitmap = frameBmp
                                    consecutiveNullFrames = 0
                                } else {
                                    consecutiveNullFrames++
                                    if (isPartialDownloadStream && consecutiveNullFrames >= 8 && currentPosMs >= 1500L) {
                                        partialPlayableDurationMs = currentPosMs.coerceAtLeast(1000L)
                                        totalDurationMs = partialPlayableDurationMs
                                        withContext(Dispatchers.Main) {
                                            pauseVideoPlayback()
                                            incompleteRecoveryMessage =
                                                "Reached downloaded limit (${formatVideoTime(currentPosMs)}). Tap Skip +15s or Retry."
                                        }
                                        consecutiveNullFrames = 0
                                    }
                                }
                                delay(if (isEightK) 42L else 50L)
                            } else {
                                lastTickMs = System.currentTimeMillis()
                                delay(120L)
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        try {
                            retriever.release()
                        } catch (_: Exception) {
                        }
                        try {
                            pfd?.close()
                        } catch (_: Exception) {
                        }
                    }
                }
            } finally {
                withContext(Dispatchers.Main) {
                    runCatching {
                        companionAudioExo?.stop()
                        companionAudioExo?.release()
                    }
                }
            }
        }
    }

    // Multi-Window, Split-Screen, PiP & Close/Reopen Lifecycle Continuity
    DisposableEffect(lifecycleOwner, videoPath) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            val activity = context as? Activity
            val inMultiWindow = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                activity?.isInMultiWindowMode == true
            } else {
                false
            }
            val inPip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                activity?.isInPictureInPictureMode == true
            } else {
                false
            }

            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                    val pos = getEffectiveCurrentPositionMs()
                    if (pos > 0L) {
                        latestKnownPositionMs = pos
                        onProgressUpdate(pos)
                    }
                    // CRITICAL FOR MULTI-WINDOW & PIP: Keep playing when user taps the other split-screen app!
                    if (inMultiWindow || inPip) {
                        if (isPlaying && !isVideoCurrentlyPlaying()) {
                            startVideoPlayback()
                        }
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    val pos = getEffectiveCurrentPositionMs()
                    if (pos > 0L) {
                        latestKnownPositionMs = pos
                        onProgressUpdate(pos)
                    }
                    if (!inMultiWindow && !inPip) {
                        wasPlayingBeforeStop = isPlaying
                        pauseVideoPlayback()
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    runCatching {
                        activity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    applyNavAndStatusBarPolicy()
                    if (latestKnownPositionMs > 0L && getEffectiveCurrentPositionMs() < latestKnownPositionMs - 1500L) {
                        seekVideoToMs(latestKnownPositionMs)
                    }
                    if (wasPlayingBeforeStop && !isVideoCurrentlyPlaying()) {
                        startVideoPlayback()
                    }
                    applyHardwarePlaybackSpeed(mediaPlayerRef)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            val finalPos = getEffectiveCurrentPositionMs().takeIf { it > 0L } ?: latestKnownPositionMs
            if (finalPos > 0L) {
                onProgressUpdate(finalPos)
            }
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Immediate scrubber sync whenever user taps screen to reveal HUD controls
    LaunchedEffect(showControls) {
        if (showControls && !isUserScrubbing && android.os.SystemClock.elapsedRealtime() >= seekLockUntilElapsedMs) {
            try {
                val livePos = getCurrentVideoPositionMs()
                if (livePos >= 0L) {
                    currentPosMs = livePos
                    if (livePos > 0L) latestKnownPositionMs = livePos
                }
                val liveDur = getTotalVideoDurationMs()
                if (liveDur > 0L) totalDurationMs = liveDur
            } catch (_: Exception) {
            }
        }
    }

    // Ultra-Battery-Saver Progress & A-B Repeat Tracker:
    // - Guards against stale player.currentPosition overwrites during seek/scrub so seeking never snaps back!
    // - Throttles Room DB progress saves to once every 8 seconds (still saved immediately on pause/seek/stop/dispose).
    var lastNotifBucket by remember { mutableStateOf(-1L) }
    LaunchedEffect(exoPlayerRef, videoViewRef, mediaPlayerRef, isPlaying, partialPlayableDurationMs) {
        var lastSavedProgressElapsedMs = 0L
        while (true) {
            val ecoMode = com.example.helpers.HybridPerformanceGuard.isEcoModeActive(context)
            val needsLiveUi = showControls || subtitlesEnabled || isPartialDownloadStream || (abPointA != null && abPointB != null)
            try {
                if (isVideoCurrentlyPlaying()) {
                    val nowElapsed = android.os.SystemClock.elapsedRealtime()
                    val rawPos = getCurrentVideoPositionMs()
                    val targetLocked = pendingSeekTargetMs
                    if (!isUserScrubbing && nowElapsed < seekLockUntilElapsedMs && targetLocked >= 0L) {
                        // Unlock early once decoder catches up to the sought timestamp
                        if (kotlin.math.abs(rawPos - targetLocked) <= 1_100L) {
                            seekLockUntilElapsedMs = 0L
                            pendingSeekTargetMs = -1L
                        }
                    }

                    val canSyncPositionFromDecoder =
                        !isUserScrubbing && android.os.SystemClock.elapsedRealtime() >= seekLockUntilElapsedMs

                    if (canSyncPositionFromDecoder) {
                        pendingSeekTargetMs = -1L
                        if (rawPos > 0L) {
                            latestKnownPositionMs = rawPos
                        }
                        if (needsLiveUi) {
                            currentPosMs = rawPos
                            val dur = getTotalVideoDurationMs()
                            if (dur > 0L && dur != totalDurationMs) {
                                totalDurationMs = dur
                            }
                            bufferedPosMs = exoPlayerRef?.bufferedPosition?.coerceAtLeast(0L)
                                ?: if (streamBufferPercent > 0 && dur > 0L) (dur * streamBufferPercent / 100L) else 0L
                        } else if (totalDurationMs <= 0L) {
                            val dur = getTotalVideoDurationMs()
                            if (dur > 0L) totalDurationMs = dur
                        }
                    }

                    val effectivePos = getEffectiveCurrentPositionMs()

                    // If playback advanced smoothly 4s past a recovered chunk, reset error counter
                    if (corruptSkipAttempts > 0 && effectivePos >= lastRecoveryOriginMs + 4_000L) {
                        corruptSkipAttempts = 0
                        incompleteRecoveryMessage = null
                    }

                    // Throttle Room DB persistence to once every 8s
                    if (effectivePos > 0L && nowElapsed - lastSavedProgressElapsedMs >= 8_000L) {
                        lastSavedProgressElapsedMs = nowElapsed
                        onProgressUpdate(effectivePos)
                    }

                    // Hold cleanly at end of downloaded bytes for partial/pending downloads
                    if (isPartialDownloadStream && partialPlayableDurationMs >= 2000L && effectivePos >= partialPlayableDurationMs - 250L) {
                        pauseVideoPlayback()
                        incompleteRecoveryMessage =
                            "Reached downloaded limit (${formatVideoTime(effectivePos)}). Tap Skip +15s or Retry as more bytes download."
                    }

                    val notifBucket = effectivePos / 30_000L
                    if (notifBucket != lastNotifBucket) {
                        lastNotifBucket = notifBucket
                        postComposeVideoNotification(true, effectivePos)
                    }

                    val ptA = abPointA
                    val ptB = abPointB
                    if (ptA != null && ptB != null && canSyncPositionFromDecoder && effectivePos >= ptB) {
                        seekVideoToMs(ptA)
                    }
                }
            } catch (_: Exception) {
            }
            val sleepMs = when {
                !isPlaying -> 1_200L
                subtitlesEnabled -> 100L
                showControls || (abPointA != null && abPointB != null) -> 250L
                isPartialDownloadStream -> 450L
                ecoMode -> 1_400L
                else -> 1_100L
            }
            delay(sleepMs)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onGloballyPositioned { coords ->
                playerRootTopPx = coords.positionInRoot().y
            }
            // 2-Finger Pinch-to-Zoom (50% to 600%) — strictly consumes ONLY when 2+ fingers are pinching
            // so 1-finger press-and-hold speed slide and horizontal seek are never blocked!
            .pointerInput(isScreenLocked) {
                if (!isScreenLocked) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount >= 2) {
                                val zoom = event.calculateZoom()
                                if (zoom != 1f && !zoom.isNaN() && zoom > 0f) {
                                    val rawNext = (zoomScale * zoom).coerceIn(0.5f, 6.0f)
                                    val nextZoom = if (rawNext in 0.96f..1.04f) 1.0f else rawNext
                                    if ((nextZoom == 0.5f || nextZoom == 6.0f) && nextZoom != zoomScale) {
                                        VideoGestureHelper.triggerHapticPulse(context, hostView, HapticPulseType.BOUNDARY_LIMIT)
                                    }
                                    zoomScale = nextZoom
                                    gestureOverlayText = "Zoom ${(zoomScale * 100).toInt()}%"
                                    lastInteractionTime = System.currentTimeMillis()
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
            }
            // Custom Direction-Locked Gesture Helper (Brightness, Volume 200%, Seek, Dynamic Speed)
            .detectVideoPlayerGestures(
                context = context,
                hostView = hostView,
                isLocked = isScreenLocked,
                isTouchInBlockedHud = { _, touchY ->
                    showControls && !isScreenLocked && (
                        (topHudBottomPx > 0f && touchY <= topHudBottomPx + 8f) ||
                            (bottomHudTopPx < Float.MAX_VALUE && touchY >= bottomHudTopPx - 8f)
                        )
                },
                getBrightness = { brightnessPercent },
                getVolume = { volumePercent },
                getCurrentPositionMs = { getEffectiveCurrentPositionMs() },
                getDurationMs = { totalDurationMs },
                getPlaybackSpeed = { if (isLongPressSpeedActive) playbackSpeed else baseUserSpeed },
                getIsLongPressSpeedActive = { isLongPressSpeedActive },
                onSingleTap = {
                    showControls = !showControls
                    lastInteractionTime = System.currentTimeMillis()
                    gestureOverlayText = null
                    gestureHudState = null
                },
                onDoubleTapSeek = { deltaMs, targetMs ->
                    seekVideoToMs(targetMs)
                    gestureOverlayText = if (deltaMs > 0) "Forward +10s" else "Rewind -10s"
                    lastInteractionTime = System.currentTimeMillis()
                },
                onBrightnessChanged = { newPct, hud ->
                    applyBrightnessToWindow(newPct)
                    gestureHudState = hud
                    lastInteractionTime = System.currentTimeMillis()
                },
                onVolumeChanged = { newPct, hud ->
                    updateVolumeWithBoost(newPct, triggerManualHaptic = false)
                    gestureHudState = hud
                    lastInteractionTime = System.currentTimeMillis()
                },
                onHorizontalSeekStarted = {
                    isUserScrubbing = true
                },
                onHorizontalSeekChanged = { newPosMs, hud ->
                    isUserScrubbing = true
                    currentPosMs = newPosMs
                    gestureHudState = hud
                    lastInteractionTime = System.currentTimeMillis()
                },
                onHorizontalSeekCommitted = { finalPosMs ->
                    isUserScrubbing = false
                    seekVideoToMs(finalPosMs)
                    lastInteractionTime = System.currentTimeMillis()
                },
                onDynamicSpeedChanged = { newSpeed, isActive, hud ->
                    isLongPressSpeedActive = isActive
                    val effectiveSpeed = if (isActive) newSpeed.coerceIn(0.25f, 8.0f) else baseUserSpeed
                    playbackSpeed = effectiveSpeed
                    gestureHudState = hud
                    applyHardwarePlaybackSpeed(mediaPlayerRef, effectiveSpeed)
                },
                onGestureEnded = {
                    isUserScrubbing = false
                    gestureHudState = null
                    if (gestureOverlayText?.startsWith("Zoom", ignoreCase = true) != true) {
                        gestureOverlayText = null
                    }
                }
            )
    ) {
        // --- HARDWARE FULL-SCREEN VIDEO SURFACE (Supports standard & Pending/Partial .crdownload/.part movies via direct FileDescriptor) ---
        val configOrientation = currentConfig.orientation
        val configWidthDp = currentConfig.screenWidthDp
        val configHeightDp = currentConfig.screenHeightDp
        key(videoPath, streamRetryNonce, preferSoftwareExoCodec) {
            val sessionHandles = remember(videoPath, streamRetryNonce, preferSoftwareExoCodec) { VideoSessionHandles() }
            DisposableEffect(sessionHandles) {
                onDispose {
                    val relExo = sessionHandles.exoPlayer
                    val relMp = sessionHandles.mediaPlayer
                    val relRaw = sessionHandles.rawMediaPlayer
                    val relHw = sessionHandles.hwSurfaceView
                    val relTex = sessionHandles.textureView
                    val relEnh = sessionHandles.loudnessEnhancer
                    sessionHandles.releaseAll()
                    if (exoPlayerRef === relExo) exoPlayerRef = null
                    if (mediaPlayerRef === relMp) mediaPlayerRef = null
                    if (rawFallbackMediaPlayerRef === relRaw) rawFallbackMediaPlayerRef = null
                    if (hwSurfaceViewRef === relHw) hwSurfaceViewRef = null
                    if (videoViewRef === relTex) videoViewRef = null
                    if (loudnessEnhancer === relEnh) loudnessEnhancer = null
                }
            }
            AndroidView(
                factory = { ctx ->
                    // Release previous hardware decoder/session synchronously before allocating a new one
                    // so MediaCodec resources never exhaust or collide during Playing Queue track switches.
                    releaseActiveEngineSync()
                    object : android.widget.FrameLayout(ctx) {
                        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                            super.onSizeChanged(w, h, oldw, oldh)
                            if (w > 0 && h > 0 && (w != oldw || h != oldh)) {
                                for (i in 0 until childCount) {
                                    when (val ch = getChildAt(i)) {
                                        is FullScreenStudioSurfaceView -> ch.onParentBoundsChanged(w, h)
                                        is FullScreenStudioVideoView -> ch.onParentBoundsChanged(w, h)
                                    }
                                }
                                post {
                                    for (i in 0 until childCount) {
                                        when (val ch = getChildAt(i)) {
                                            is FullScreenStudioSurfaceView -> ch.onParentBoundsChanged(width, height)
                                            is FullScreenStudioVideoView -> ch.onParentBoundsChanged(width, height)
                                        }
                                    }
                                    requestLayout()
                                }
                            }
                        }
                    }.apply {
                        keepScreenOn = true
                        setBackgroundColor(android.graphics.Color.BLACK)
                        // Layer 1: Zero-copy Hardware Composer SurfaceView for ultra-smooth 8K/4K/2K/1080p/720p/480p playback
                        val hwSurface = FullScreenStudioSurfaceView(ctx).apply {
                            keepScreenOn = true
                            hwSurfaceViewRef = this
                            sessionHandles.hwSurfaceView = this
                            visibility = if (requiresTextureFxLayer) android.view.View.GONE else android.view.View.VISIBLE
                            layoutParams = android.widget.FrameLayout.LayoutParams(
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                                android.view.Gravity.CENTER
                            )
                        }
                        // Layer 2: TextureView effects layer (used only when Mirror Flip or RenderEffect Color Filter is active)
                        val customVideoView = FullScreenStudioVideoView(ctx).apply {
                            keepScreenOn = true
                            val targetTextureView = this
                            videoViewRef = this
                            sessionHandles.textureView = this
                            visibility = if (requiresTextureFxLayer) android.view.View.VISIBLE else android.view.View.GONE
                            layoutParams = android.widget.FrameLayout.LayoutParams(
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                                android.view.Gravity.CENTER
                            )

                            fun applySafeSurfaceBufferCap(vw: Int, vh: Int) {
                                if (requiresTextureFxLayer) {
                                    applyBufferCap(vw, vh)
                                }
                            }

                            fun configurePreparedPlayer(mp: android.media.MediaPlayer) {
                                isSoftwareFallbackActive = false
                                isStreamBuffering = false
                                streamErrorMessage = null
                                mediaPlayerRef = mp
                                sessionHandles.mediaPlayer = mp
                                try {
                                    mp.setVideoScalingMode(android.media.MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT)
                                } catch (_: Exception) {
                                }
                                mp.setOnBufferingUpdateListener { _, pct ->
                                    streamBufferPercent = pct.coerceIn(0, 100)
                                }
                                mp.setOnInfoListener { _, what, _ ->
                                    when (what) {
                                        android.media.MediaPlayer.MEDIA_INFO_BUFFERING_START -> isStreamBuffering = true
                                        android.media.MediaPlayer.MEDIA_INFO_BUFFERING_END,
                                        android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> isStreamBuffering = false
                                    }
                                    false
                                }
                                val vw = mp.videoWidth.takeIf { it > 0 } ?: 1920
                                val vh = mp.videoHeight.takeIf { it > 0 } ?: 1080
                                nativeVideoWidth = vw
                                nativeVideoHeight = vh
                                applySafeSurfaceBufferCap(vw, vh)
                                updateVideoGeometry(vw, vh, aspectRatioMode, zoomScale)
                                mp.setOnVideoSizeChangedListener { _, w, h ->
                                    if (w > 0 && h > 0) {
                                        nativeVideoWidth = w
                                        nativeVideoHeight = h
                                        applySafeSurfaceBufferCap(w, h)
                                        updateVideoGeometry(w, h, aspectRatioMode, zoomScale)
                                    }
                                }
                                mp.setOnCompletionListener {
                                    val pos = maxOf(currentPosMs, latestKnownPositionMs)
                                    val premature = com.example.helpers.VideoPlaybackRecoveryPolicy.isPrematureEnded(
                                        currentPosMs = pos,
                                        totalDurationMs = totalDurationMs,
                                        isPartialDownloadStream = isPartialDownloadStream
                                    )
                                    if (premature) {
                                        isPlaying = false
                                        incompleteRecoveryMessage =
                                            "Incomplete download paused at ${formatVideoTime(pos)} / ${formatVideoTime(totalDurationMs)}. Never jumped backward."
                                    } else {
                                        handleVideoCompletion()
                                    }
                                }
                                val reportedDur = mp.duration.toLong().coerceAtLeast(1000L)
                                totalDurationMs = if (isPartialDownloadStream && partialPlayableDurationMs >= 1000L) {
                                    partialPlayableDurationMs
                                } else {
                                    reportedDur
                                }
                                val resumeTarget = maxOf(initialPositionMs, latestKnownPositionMs)
                                if (resumeTarget > 0 && resumeTarget < totalDurationMs - 1500L) {
                                    try {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                            mp.seekTo(resumeTarget, android.media.MediaPlayer.SEEK_CLOSEST)
                                        } else {
                                            mp.seekTo(resumeTarget.toInt())
                                        }
                                        currentPosMs = resumeTarget
                                    } catch (_: Exception) {
                                    }
                                }
                                try {
                                    mp.start()
                                } catch (_: Exception) {
                                }
                                applyHardwarePlaybackSpeed(mp)
                                isPlaying = true
                                try {
                                    loudnessEnhancer?.release()
                                    loudnessEnhancer = LoudnessEnhancer(mp.audioSessionId)
                                    sessionHandles.loudnessEnhancer = loudnessEnhancer
                                    if (volumePercent > 100) {
                                        loudnessEnhancer?.setTargetGain((volumePercent - 100) * 18)
                                        loudnessEnhancer?.enabled = true
                                    }
                                } catch (_: Exception) {
                                }
                            }

                            fun attachAndPrepareRawPlayer(rawMp: android.media.MediaPlayer) {
                                try {
                                    rawFallbackMediaPlayerRef?.release()
                                } catch (_: Exception) {
                                }
                                rawFallbackMediaPlayerRef = rawMp
                                sessionHandles.rawMediaPlayer = rawMp
                                val prepareWithSurface: (android.view.Surface) -> Unit = { surface ->
                                    try {
                                        if (requiresTextureFxLayer) {
                                            applySafeSurfaceBufferCap(1920, 1080)
                                        }
                                        rawMp.setSurface(surface)
                                        rawMp.setScreenOnWhilePlaying(true)
                                        rawMp.setOnPreparedListener { mp ->
                                            configurePreparedPlayer(mp)
                                        }
                                        rawMp.setOnCompletionListener {
                                            val pos = maxOf(currentPosMs, latestKnownPositionMs)
                                            val premature = com.example.helpers.VideoPlaybackRecoveryPolicy.isPrematureEnded(
                                                currentPosMs = pos,
                                                totalDurationMs = totalDurationMs,
                                                isPartialDownloadStream = isPartialDownloadStream
                                            )
                                            if (premature) {
                                                isPlaying = false
                                                incompleteRecoveryMessage =
                                                    "Incomplete download paused at ${formatVideoTime(pos)} / ${formatVideoTime(totalDurationMs)}."
                                            } else {
                                                handleVideoCompletion()
                                            }
                                        }
                                        rawMp.setOnErrorListener { mp, _, _ ->
                                            isStreamBuffering = false
                                            if (isNetworkStream) {
                                                isPlaying = false
                                                streamErrorMessage = "Unable to connect to stream. Check your internet connection or stream URL."
                                                return@setOnErrorListener true
                                            }
                                            val lastGoodPos = maxOf(currentPosMs, latestKnownPositionMs)
                                            val forwardTarget = com.example.helpers.VideoPlaybackRecoveryPolicy.computeForwardSkipTargetMs(
                                                lastGoodPosMs = lastGoodPos,
                                                totalDurationMs = totalDurationMs,
                                                attemptIndex = corruptSkipAttempts
                                            )
                                            if (forwardTarget != null && lastGoodPos > 0L) {
                                                corruptSkipAttempts++
                                                lastRecoveryOriginMs = forwardTarget
                                                latestKnownPositionMs = forwardTarget
                                                currentPosMs = forwardTarget
                                                gestureOverlayText = "⚡ Skipping incomplete chunk → ${formatVideoTime(forwardTarget)}"
                                                try {
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                                        mp.seekTo(forwardTarget, android.media.MediaPlayer.SEEK_CLOSEST)
                                                    } else {
                                                        mp.seekTo(forwardTarget.toInt())
                                                    }
                                                    mp.start()
                                                    isPlaying = true
                                                    return@setOnErrorListener true
                                                } catch (_: Exception) {
                                                }
                                            }
                                            isPlaying = false
                                            incompleteRecoveryMessage =
                                                "Damaged or incomplete segment at ${formatVideoTime(lastGoodPos)}. Tap Skip +15s to jump ahead."
                                            true
                                        }
                                        rawMp.prepareAsync()
                                    } catch (_: Exception) {
                                        isStreamBuffering = false
                                        if (isNetworkStream) {
                                            isPlaying = false
                                            streamErrorMessage = "Stream failed to initialize. Tap Retry to reconnect."
                                        } else {
                                            isSoftwareFallbackActive = true
                                            isPlaying = true
                                        }
                                    }
                                }
                                if (!requiresTextureFxLayer) {
                                    hwSurface.whenSurfaceReady(prepareWithSurface)
                                } else {
                                    whenSurfaceReady(prepareWithSurface)
                                }
                            }

                            fun startDirectFileDescriptorFallback(): Boolean {
                                return try {
                                    try {
                                        exoPlayerRef?.let { exo ->
                                            exo.clearVideoSurfaceView(hwSurface)
                                            exo.clearVideoTextureView(this)
                                            exo.stop()
                                        }
                                        mediaPlayerRef?.stop()
                                        rawFallbackMediaPlayerRef?.stop()
                                        rawFallbackMediaPlayerRef?.release()
                                        rawFallbackMediaPlayerRef = null
                                    } catch (_: Exception) {
                                    }
                                    val rawMp = android.media.MediaPlayer()
                                    if (isNetworkStream) {
                                        rawMp.setDataSource(ctx, Uri.parse(videoPath), streamNetworkHeaders)
                                        attachAndPrepareRawPlayer(rawMp)
                                        return true
                                    }
                                    val pfd: android.os.ParcelFileDescriptor? = if (videoPath.startsWith("content://")) {
                                        ctx.contentResolver.openFileDescriptor(Uri.parse(videoPath), "r")
                                    } else {
                                        val f = File(videoPath)
                                        if (f.exists()) {
                                            android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                                        } else {
                                            null
                                        }
                                    }
                                    if (pfd != null) {
                                        try {
                                            val len = pfd.statSize
                                            if (len > 0L) {
                                                rawMp.setDataSource(pfd.fileDescriptor, 0L, len)
                                            } else {
                                                rawMp.setDataSource(pfd.fileDescriptor)
                                            }
                                        } finally {
                                            try { pfd.close() } catch (_: Exception) {}
                                        }
                                        attachAndPrepareRawPlayer(rawMp)
                                        true
                                    } else {
                                        try { rawMp.release() } catch (_: Exception) {}
                                        isSoftwareFallbackActive = true
                                        isPlaying = true
                                        false
                                    }
                                } catch (_: Exception) {
                                    if (!isNetworkStream) {
                                        isSoftwareFallbackActive = true
                                    }
                                    isPlaying = true
                                    false
                                }
                            }

                            // For Pending / Partially Downloaded files (.crdownload, .part, .1dm, etc.),
                            // open directly via raw FileDescriptor so Android never rejects the partial extension!
                            if (isPartialDownloadStream && !isNetworkStream) {
                                if (!startDirectFileDescriptorFallback()) {
                                    isSoftwareFallbackActive = true
                                    isPlaying = true
                                }
                            } else {
                                // Primary hardware/Adaptive Media3 ExoPlayer engine on TextureView
                                try {
                                    if (isNetworkStream) {
                                        isStreamBuffering = true
                                    }
                                    val httpFactory = DefaultHttpDataSource.Factory()
                                        .setUserAgent(streamNetworkHeaders["User-Agent"] ?: "HybridPlayer/1.0")
                                        .setDefaultRequestProperties(streamNetworkHeaders)
                                        .setAllowCrossProtocolRedirects(true)
                                        .setConnectTimeoutMs(12_000)
                                        .setReadTimeoutMs(15_000)
                                    val dataSourceFactory = VaultCryptoStorageEngine.createDataSourceFactory(
                                        ctx,
                                        DefaultDataSource.Factory(ctx, httpFactory)
                                    )
                                    val extractorsFactory = HybridMediaEngineFactory.createUniversalExtractorsFactory()
                                    val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                                    // Dual HW+SW ExoPlayer Engine (480p / 720p / 1080p / 2K / 4K / 8K UHD + All Codecs)
                                    val renderersFactory = HybridMediaEngineFactory.createVideoRenderersFactory(
                                        context = ctx,
                                        preferSoftwareVideo = preferSoftwareExoCodec
                                    )
                                    val trackSelector = DefaultTrackSelector(ctx).apply {
                                        setParameters(
                                            buildUponParameters()
                                                .setExceedVideoConstraintsIfNecessary(true)
                                                .setExceedRendererCapabilitiesIfNecessary(true)
                                                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                                                .setAllowVideoNonSeamlessAdaptiveness(true)
                                                .setTunnelingEnabled(false)
                                        )
                                    }
                                    val uhdTargetBytes = com.example.helpers.HybridPerformanceGuard
                                        .videoTargetBufferBytesForSource(ctx, isNetworkStream)
                                    val loadControl = DefaultLoadControl.Builder()
                                        .setBufferDurationsMs(
                                            com.example.helpers.HybridPerformanceGuard.videoMinBufferMs(ctx),
                                            com.example.helpers.HybridPerformanceGuard.videoMaxBufferMs(ctx),
                                            if (isNetworkStream) 1_000 else 500,
                                            if (isNetworkStream) 2_000 else 1_000
                                        )
                                        .setTargetBufferBytes(uhdTargetBytes)
                                        .setBackBuffer(if (isNetworkStream) 0 else 2_500, false)
                                        .setPrioritizeTimeOverSizeThresholds(!isNetworkStream)
                                        .build()
                                    val movieAudioAttributes = Media3AudioAttributes.Builder()
                                        .setUsage(C.USAGE_MEDIA)
                                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                                        .build()
                                    val exo = ExoPlayer.Builder(ctx, renderersFactory)
                                        .setMediaSourceFactory(mediaSourceFactory)
                                        .setTrackSelector(trackSelector)
                                        .setLoadControl(loadControl)
                                        .setAudioAttributes(movieAudioAttributes, true)
                                        .setHandleAudioBecomingNoisy(true)
                                        .setWakeMode(C.WAKE_MODE_LOCAL)
                                        .build()
                                    try {
                                        exo.setSeekParameters(SeekParameters.EXACT)
                                        exo.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                                        exo.videoChangeFrameRateStrategy =
                                            C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
                                    } catch (_: Throwable) {
                                    }
                                    releaseActiveEngineSync()
                                    hwSurfaceViewRef = hwSurface
                                    videoViewRef = targetTextureView
                                    sessionHandles.hwSurfaceView = hwSurface
                                    sessionHandles.textureView = targetTextureView
                                    exoPlayerRef = exo
                                    sessionHandles.exoPlayer = exo

                                    val sourceUri = when {
                                        isNetworkStream ||
                                            VaultCryptoStorageEngine.isVaultUri(videoPath) ||
                                            videoPath.startsWith("content://") ||
                                            videoPath.startsWith("android.resource://") -> Uri.parse(videoPath)
                                        else -> {
                                            val file = File(videoPath)
                                            if (file.exists()) Uri.fromFile(file) else Uri.parse(videoPath)
                                        }
                                    }

                                    var didApplyInitialResume = false
                                    exo.addListener(object : Player.Listener {
                                        override fun onCues(cueGroup: CueGroup) {
                                            embeddedTextCues = cueGroup.cues
                                                .mapNotNull { it.text?.toString()?.trim()?.takeIf { t -> t.isNotEmpty() } }
                                        }

                                        override fun onTracksChanged(tracks: Tracks) {
                                            try {
                                                var foundVideo: String? = null
                                                var foundAudio: String? = null
                                                for (g in tracks.groups) {
                                                    if (g.type == C.TRACK_TYPE_VIDEO && foundVideo == null) {
                                                        for (i in 0 until g.length) {
                                                            if (g.isTrackSelected(i) || i == 0) {
                                                                val fmt = g.getTrackFormat(i)
                                                                val codecName = when {
                                                                    fmt.sampleMimeType?.contains("hevc", true) == true -> "HEVC / H.265"
                                                                    fmt.sampleMimeType?.contains("avc", true) == true -> "AVC / H.264"
                                                                    fmt.sampleMimeType?.contains("av01", true) == true -> "AV1"
                                                                    fmt.sampleMimeType?.contains("vp9", true) == true -> "VP9"
                                                                    else -> fmt.sampleMimeType?.substringAfter("/")?.uppercase(Locale.US) ?: "Video"
                                                                }
                                                                val fpsStr = if (fmt.frameRate > 0f) " @ ${fmt.frameRate.toInt()}fps" else ""
                                                                foundVideo = "$codecName$fpsStr"
                                                            }
                                                        }
                                                    } else if (g.type == C.TRACK_TYPE_AUDIO && foundAudio == null) {
                                                        for (i in 0 until g.length) {
                                                            if (g.isTrackSelected(i) || i == 0) {
                                                                val fmt = g.getTrackFormat(i)
                                                                val aCodec = fmt.sampleMimeType?.substringAfter("/")?.uppercase(Locale.US) ?: "Audio"
                                                                val ch = if (fmt.channelCount > 0) " ${fmt.channelCount}ch" else ""
                                                                foundAudio = "$aCodec$ch"
                                                            }
                                                        }
                                                    }
                                                }
                                                if (foundVideo != null) realVideoCodecLabel = foundVideo
                                                if (foundAudio != null) realAudioCodecLabel = foundAudio
                                            } catch (_: Exception) {
                                            }
                                        }

                                        override fun onVideoSizeChanged(videoSize: VideoSize) {
                                            if (videoSize.width > 0 && videoSize.height > 0) {
                                                nativeVideoWidth = videoSize.width
                                                nativeVideoHeight = videoSize.height
                                                applySafeSurfaceBufferCap(videoSize.width, videoSize.height)
                                                updateVideoGeometry(videoSize.width, videoSize.height, aspectRatioMode, zoomScale)
                                            }
                                        }

                                        override fun onAudioSessionIdChanged(audioSessionId: Int) {
                                            if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId != 0) {
                                                try {
                                                    loudnessEnhancer?.release()
                                                    loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                                                        if (volumePercent > 100) {
                                                            setTargetGain((volumePercent - 100) * 18)
                                                            enabled = true
                                                        }
                                                    }
                                                    sessionHandles.loudnessEnhancer = loudnessEnhancer
                                                } catch (_: Exception) {
                                                }
                                            }
                                        }

                                        override fun onPlaybackStateChanged(playbackState: Int) {
                                            when (playbackState) {
                                                Player.STATE_BUFFERING -> {
                                                    if (isNetworkStream) {
                                                        isStreamBuffering = true
                                                        streamBufferPercent = exo.bufferedPercentage.coerceIn(0, 100)
                                                    }
                                                }
                                                Player.STATE_READY -> {
                                                    isSoftwareFallbackActive = false
                                                    isStreamBuffering = false
                                                    streamErrorMessage = null
                                                    val dur = exo.duration
                                                    if (dur > 0L) {
                                                        totalDurationMs = dur.coerceAtLeast(1000L)
                                                    }
                                                    if (!didApplyInitialResume) {
                                                        didApplyInitialResume = true
                                                        val resumeTarget = maxOf(initialPositionMs, latestKnownPositionMs)
                                                        if (resumeTarget > 0L && (dur <= 0L || resumeTarget < dur - 1500L)) {
                                                            seekLockUntilElapsedMs = android.os.SystemClock.elapsedRealtime() + 1_300L
                                                            pendingSeekTargetMs = resumeTarget
                                                            exo.seekTo(resumeTarget)
                                                            currentPosMs = resumeTarget
                                                        }
                                                    }
                                                    exo.setPlaybackSpeed(playbackSpeed.coerceIn(0.25f, 8.0f))
                                                    if (loudnessEnhancer == null && exo.audioSessionId != C.AUDIO_SESSION_ID_UNSET && exo.audioSessionId != 0) {
                                                        try {
                                                            loudnessEnhancer = LoudnessEnhancer(exo.audioSessionId).apply {
                                                                if (volumePercent > 100) {
                                                                    setTargetGain((volumePercent - 100) * 18)
                                                                    enabled = true
                                                                }
                                                            }
                                                            sessionHandles.loudnessEnhancer = loudnessEnhancer
                                                        } catch (_: Exception) {
                                                        }
                                                    }
                                                }
                                                Player.STATE_ENDED -> {
                                                    val pos = maxOf(
                                                        exo.currentPosition.coerceAtLeast(0L),
                                                        currentPosMs,
                                                        latestKnownPositionMs
                                                    )
                                                    val effectiveDur = maxOf(
                                                        exo.duration.takeIf { it > 0L } ?: 0L,
                                                        totalDurationMs
                                                    )
                                                    val premature = com.example.helpers.VideoPlaybackRecoveryPolicy.isPrematureEnded(
                                                        currentPosMs = pos,
                                                        totalDurationMs = effectiveDur,
                                                        isPartialDownloadStream = isPartialDownloadStream
                                                    )
                                                    if (premature && !isNetworkStream) {
                                                        val forwardTarget = com.example.helpers.VideoPlaybackRecoveryPolicy.computeForwardSkipTargetMs(
                                                            lastGoodPosMs = pos,
                                                            totalDurationMs = effectiveDur,
                                                            attemptIndex = corruptSkipAttempts
                                                        )
                                                        if (forwardTarget != null) {
                                                            corruptSkipAttempts++
                                                            lastRecoveryOriginMs = forwardTarget
                                                            latestKnownPositionMs = forwardTarget
                                                            currentPosMs = forwardTarget
                                                            gestureOverlayText = "⏩ Skipping incomplete gap → ${formatVideoTime(forwardTarget)}"
                                                            try {
                                                                exo.seekTo(forwardTarget)
                                                                exo.prepare()
                                                                exo.playWhenReady = true
                                                            } catch (_: Exception) {
                                                                isPlaying = false
                                                                incompleteRecoveryMessage =
                                                                    "Incomplete video paused at ${formatVideoTime(pos)} / ${formatVideoTime(effectiveDur)}."
                                                            }
                                                        } else {
                                                            isPlaying = false
                                                            incompleteRecoveryMessage =
                                                                "Incomplete video reached downloaded limit (${formatVideoTime(pos)} / ${formatVideoTime(effectiveDur)}). Tap Skip +15s or Retry."
                                                        }
                                                    } else {
                                                        handleVideoCompletion()
                                                    }
                                                }
                                            }
                                        }

                                        override fun onIsPlayingChanged(playingNow: Boolean) {
                                            if (!isSoftwareFallbackActive) {
                                                isPlaying = playingNow
                                            }
                                        }

                                        override fun onPlayerError(error: PlaybackException) {
                                            isStreamBuffering = false
                                            if (isNetworkStream) {
                                                isPlaying = false
                                                streamErrorMessage = error.localizedMessage ?: "Unable to connect to stream. Tap Retry to reconnect."
                                                return
                                            }
                                            val lastGoodPos = maxOf(
                                                exo.currentPosition.coerceAtLeast(0L),
                                                currentPosMs,
                                                latestKnownPositionMs
                                            )
                                            // Tier 2: Immediate Hot-Retry in ExoPlayer using Software MediaCodec (e.g., 8K on 4K-capped HW like Realme 6!)
                                            if (!preferSoftwareExoCodec &&
                                                !attemptedSoftwareExoFallback &&
                                                HybridMediaEngineFactory.isDecoderOrFormatError(error)
                                            ) {
                                                attemptedSoftwareExoFallback = true
                                                latestKnownPositionMs = lastGoodPos
                                                currentPosMs = lastGoodPos
                                                gestureOverlayText = "SW Codec Engine • Full Audio"
                                                try {
                                                    exo.clearVideoSurfaceView(hwSurface)
                                                    exo.clearVideoTextureView(targetTextureView)
                                                    exo.release()
                                                } catch (_: Exception) {
                                                }
                                                if (exoPlayerRef === exo) exoPlayerRef = null
                                                if (sessionHandles.exoPlayer === exo) sessionHandles.exoPlayer = null
                                                preferSoftwareExoCodec = true
                                                return
                                            }

                                            val effectiveDur = maxOf(
                                                exo.duration.takeIf { it > 0L } ?: 0L,
                                                totalDurationMs
                                            )
                                            val forwardTarget = com.example.helpers.VideoPlaybackRecoveryPolicy.computeForwardSkipTargetMs(
                                                lastGoodPosMs = lastGoodPos,
                                                totalDurationMs = effectiveDur,
                                                attemptIndex = corruptSkipAttempts
                                            )
                                            if (forwardTarget != null && lastGoodPos > 0L) {
                                                corruptSkipAttempts++
                                                lastRecoveryOriginMs = forwardTarget
                                                latestKnownPositionMs = forwardTarget
                                                currentPosMs = forwardTarget
                                                incompleteRecoveryMessage = null
                                                gestureOverlayText = "⏩ Skipped damaged chunk → ${formatVideoTime(forwardTarget)}"
                                                try {
                                                    exo.seekTo(forwardTarget)
                                                    exo.prepare()
                                                    exo.playWhenReady = true
                                                    return
                                                } catch (_: Exception) {
                                                }
                                            }

                                            latestKnownPositionMs = lastGoodPos
                                            currentPosMs = lastGoodPos
                                            try {
                                                exo.clearVideoSurfaceView(hwSurface)
                                                exo.clearVideoTextureView(targetTextureView)
                                                exo.release()
                                            } catch (_: Exception) {
                                            }
                                            if (exoPlayerRef === exo) {
                                                exoPlayerRef = null
                                            }
                                            if (sessionHandles.exoPlayer === exo) {
                                                sessionHandles.exoPlayer = null
                                            }
                                            if (startDirectFileDescriptorFallback()) {
                                                incompleteRecoveryMessage = null
                                                return
                                            }
                                            // Tier 4: Switch seamlessly to SW Frame + Synced Audio Mode so 8K / unsupported codecs always play!
                                            isSoftwareFallbackActive = true
                                            isPlaying = true
                                        }
                                    })

                                    try {
                                        if (requiresTextureFxLayer) {
                                            applySafeSurfaceBufferCap(nativeVideoWidth, nativeVideoHeight)
                                            exo.setVideoTextureView(this)
                                            attachedToTextureFx = true
                                        } else {
                                            exo.setVideoSurfaceView(hwSurface)
                                            attachedToTextureFx = false
                                        }
                                        exo.setMediaItem(Media3MediaItem.fromUri(sourceUri))
                                        exo.prepare()
                                        exo.playWhenReady = true
                                    } catch (_: Exception) {
                                        if (!startDirectFileDescriptorFallback() && !isNetworkStream) {
                                            isSoftwareFallbackActive = true
                                            isPlaying = true
                                        }
                                    }
                                } catch (_: Exception) {
                                    if (!startDirectFileDescriptorFallback() && !isNetworkStream) {
                                        isSoftwareFallbackActive = true
                                        isPlaying = true
                                    }
                                }
                            }
                        }
                        addView(hwSurface)
                        addView(customVideoView)
                    }
                },
                update = { frameLayout ->
                    val hwSurface = frameLayout.getChildAt(0) as? FullScreenStudioSurfaceView
                    val vv = frameLayout.getChildAt(1) as? FullScreenStudioVideoView
                    val displayRot = frameLayout.display?.rotation ?: 0
                    val orientationKey = configOrientation * 100000 + configWidthDp * 100 + configHeightDp + displayRot * 7
                    val effectiveAspectMode = if (isCurrentlyInSystemPip && pipSizeMode != HybridPipHelper.SIZE_LARGE) {
                        "Zoom Crop"
                    } else {
                        aspectRatioMode
                    }

                    // Hot-swap between zero-copy Hardware SurfaceView (8K/4K/2K/1080p/720p/480p) and TextureView FX layer
                    val wantFx = requiresTextureFxLayer
                    if (hwSurface != null && vv != null) {
                        val desiredSurfaceVis = if (wantFx) android.view.View.GONE else android.view.View.VISIBLE
                        val desiredTexVis = if (wantFx) android.view.View.VISIBLE else android.view.View.GONE
                        if (hwSurface.visibility != desiredSurfaceVis) hwSurface.visibility = desiredSurfaceVis
                        if (vv.visibility != desiredTexVis) vv.visibility = desiredTexVis

                        if (wantFx != attachedToTextureFx) {
                            attachedToTextureFx = wantFx
                            val activeExo = exoPlayerRef
                            if (activeExo != null) {
                                try {
                                    if (wantFx) {
                                        vv.applyBufferCap(nativeVideoWidth, nativeVideoHeight)
                                        activeExo.setVideoTextureView(vv)
                                    } else {
                                        activeExo.setVideoSurfaceView(hwSurface)
                                    }
                                } catch (_: Exception) {
                                }
                            } else {
                                val activeMp = mediaPlayerRef ?: rawFallbackMediaPlayerRef
                                if (activeMp != null) {
                                    if (wantFx) {
                                        vv.whenSurfaceReady { s -> runCatching { activeMp.setSurface(s) } }
                                    } else {
                                        hwSurface.whenSurfaceReady { s -> runCatching { activeMp.setSurface(s) } }
                                    }
                                }
                            }
                        }
                    }

                    hwSurface?.updateVideoGeometry(
                        w = nativeVideoWidth,
                        h = nativeVideoHeight,
                        mode = effectiveAspectMode,
                        scale = zoomScale,
                        orientationSignature = orientationKey
                    )
                    vv?.updateVideoGeometry(
                        w = nativeVideoWidth,
                        h = nativeVideoHeight,
                        mode = effectiveAspectMode,
                        scale = zoomScale,
                        orientationSignature = orientationKey
                    )
                    vv?.scaleX = if (isMirrorFlipped) -1f else 1f
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val matrix = buildVisualColorMatrix(visualFilter)
                        vv?.setRenderEffect(
                            if (matrix != null) {
                                android.graphics.RenderEffect.createColorFilterEffect(
                                    android.graphics.ColorMatrixColorFilter(matrix)
                                )
                            } else {
                                null
                            }
                        )
                    }
                    frameLayout.post {
                        hwSurface?.onParentBoundsChanged(frameLayout.width, frameLayout.height)
                        vv?.onParentBoundsChanged(frameLayout.width, frameLayout.height)
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.Center)
                    .onGloballyPositioned { coords ->
                        val b = coords.boundsInRoot()
                        if (b.width > 0f && b.height > 0f) {
                            videoSourceRect = android.graphics.Rect(
                                b.left.toInt(),
                                b.top.toInt(),
                                b.right.toInt(),
                                b.bottom.toInt()
                            )
                        }
                    }
            )
        }

        // Live Network Stream Buffering & Telemetry HUD
        if (isNetworkStream && isStreamBuffering && streamErrorMessage == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0x64060A12))
                    .border(1.2.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 22.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (streamBufferPercent > 0) "Buffering Stream ($streamBufferPercent%)" else "Connecting Stream...",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = displayTitle,
                        color = Color.White.copy(alpha = 0.82f),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Clean Network Stream Error & 1-Tap Retry Card (Never stuck on infinite spinner!)
        streamErrorMessage?.let { errMsg ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0x88060A12))
                    .border(1.2.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.WifiOff,
                        contentDescription = "Stream Error",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Stream Unavailable",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = errMsg,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = onBackClick,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f))
                        ) {
                            Text("Back", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = {
                                streamErrorMessage = null
                                isStreamBuffering = true
                                streamRetryNonce++
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0x42FFFFFF),
                                contentColor = Color.White
                            ),
                            border = BorderStroke(1.2.dp, Color.White)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }

        // Clean Inline Incomplete / Corrupted Movie Forward-Recovery Bar (NEVER kicks user back to list!)
        incompleteRecoveryMessage?.let { recMsg ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0x88060A12))
                    .border(1.2.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 18.dp, vertical = 16.dp)
                    .testTag("incomplete_video_recovery_card"),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.FastForward,
                        contentDescription = "Forward Recovery",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Incomplete / Damaged Section",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = recMsg,
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 11.5.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                val jumpTarget = (maxOf(currentPosMs, latestKnownPositionMs) + 15_000L)
                                    .coerceAtMost((totalDurationMs - 1000L).coerceAtLeast(15_000L))
                                incompleteRecoveryMessage = null
                                corruptSkipAttempts = 0
                                latestKnownPositionMs = jumpTarget
                                currentPosMs = jumpTarget
                                val exo = exoPlayerRef
                                if (exo != null) {
                                    try {
                                        exo.seekTo(jumpTarget)
                                        exo.prepare()
                                        exo.playWhenReady = true
                                        isPlaying = true
                                    } catch (_: Exception) {
                                        streamRetryNonce++
                                    }
                                } else {
                                    streamRetryNonce++
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0x42FFFFFF),
                                contentColor = Color.White
                            ),
                            border = BorderStroke(1.2.dp, Color.White),
                            modifier = Modifier.testTag("recovery_skip_forward_btn")
                        ) {
                            Text("Skip +15s ⏩", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                incompleteRecoveryMessage = null
                                corruptSkipAttempts = 0
                                val exo = exoPlayerRef
                                if (exo != null) {
                                    try {
                                        exo.seekTo(latestKnownPositionMs)
                                        exo.prepare()
                                        exo.playWhenReady = true
                                        isPlaying = true
                                    } catch (_: Exception) {
                                        streamRetryNonce++
                                    }
                                } else {
                                    streamRetryNonce++
                                }
                            },
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                            modifier = Modifier.testTag("recovery_retry_btn")
                        ) {
                            Text("Retry", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        if (allVideos.size > 1) {
                            OutlinedButton(
                                onClick = {
                                    incompleteRecoveryMessage = null
                                    val idx = allVideos.indexOfFirst { it.path == videoPath }
                                    val nextIdx = if (idx >= 0) (idx + 1) % allVideos.size else 0
                                    onSelectVideo(allVideos[nextIdx])
                                },
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                                modifier = Modifier.testTag("recovery_next_video_btn")
                            ) {
                                Text("Next ⏭", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // Software Adaptive 8K/4K/2K Frame Renderer Overlay (activates automatically if hardware decoder falls back)
        if (isSoftwareFallbackActive && softwareFallbackBitmap != null) {
            val bmp = softwareFallbackBitmap!!
            val swColorFilter = remember(visualFilter) {
                buildVisualColorMatrix(visualFilter)?.let {
                    androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                        androidx.compose.ui.graphics.ColorMatrix(it.array)
                    )
                }
            }
            androidx.compose.foundation.Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = displayTitle,
                colorFilter = swColorFilter,
                contentScale = when (aspectRatioMode) {
                    "Zoom Crop" -> androidx.compose.ui.layout.ContentScale.Crop
                    "Original Fit" -> androidx.compose.ui.layout.ContentScale.Fit
                    else -> androidx.compose.ui.layout.ContentScale.FillBounds
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = if (isMirrorFlipped) -zoomScale else zoomScale
                        scaleY = zoomScale
                    }
            )
        }

        // Legacy (< API 31) Hardware Color Tone Overlay fallback when RenderEffect is unavailable
        if (!isSoftwareFallbackActive && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val filterTint = remember(visualFilter) {
                when (visualFilter) {
                    "Warm Cinema" -> Color(0x1FFFB300)
                    "Cool Ice" -> Color(0x1C00E5FF)
                    "High Contrast" -> Color(0x12FFFFFF)
                    "Vivid Sunset" -> Color(0x1AFF5252)
                    "Night Soft" -> Color(0x2E050A14)
                    else -> Color.Transparent
                }
            }
            if (filterTint != Color.Transparent) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(filterTint)
                )
            }
        }

        // Night Eye Comfort Mode Scrim (2% Ultra-Dim for dark room watching, applies cleanly over HW & SW)
        if (isNightEyeActive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
            )
        }

        // Brightness Dimming Overlay (for ultra-low 2% night viewing)
        if (brightnessPercent < 35) {
            val dimAlpha = ((35 - brightnessPercent) / 50f).coerceIn(0f, 0.72f)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = dimAlpha))
            )
        }

        // Live Subtitle Overlay (.srt / .vtt / .ass + Embedded Container Text Tracks)
        if (subtitlesEnabled) {
            val adjustedPos = (currentPosMs + subtitleSyncOffsetMs).coerceAtLeast(0L)
            val externalLines = remember(loadedSubtitleCues, adjustedPos) {
                loadedSubtitleCues
                    .filter { adjustedPos in it.startMs..it.endMs }
                    .joinToString("\n") { it.text }
                    .takeIf { it.isNotEmpty() }
            }
            val embeddedLines = remember(embeddedTextCues) {
                embeddedTextCues.joinToString("\n").takeIf { it.isNotEmpty() }
            }
            val captionText = when {
                externalLines != null -> externalLines
                loadedSubtitleCues.isEmpty() && embeddedLines != null -> embeddedLines
                loadedSubtitleCues.isEmpty() && selectedEmbeddedTextTrackIndex < 0 ->
                    "No subtitle loaded — tap Subtitles to load .SRT / .VTT / .ASS"
                else -> null
            }
            if (captionText != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 20.dp)
                        .padding(bottom = if (showControls) 96.dp else 28.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xC8070B14))
                        .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = captionText,
                        color = Color.White,
                        fontSize = 14.5.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }

        // Clean Stacked Floating Top Pills (Hidden cleanly whenever 3-dot/overlay opens)
        if (!isAnyOverlayDialogOpen) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = if (showControls) 64.dp else 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Live Pending / Partially Downloaded Stream Badge
                if (isPartialDownloadStream) {
                    val mbStr = remember(partialLiveBytes) {
                        if (partialLiveBytes >= 1024 * 1024L) {
                            String.format(Locale.US, "%.1f MB", partialLiveBytes / (1024f * 1024f))
                        } else {
                            String.format(Locale.US, "%d KB", (partialLiveBytes / 1024L).coerceAtLeast(1L))
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x52060A12))
                            .border(1.1.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Pending Stream • $mbStr (${formatVideoTime(totalDurationMs)})",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                // Prominent Floating Top Live Speed Badge & Quick +/- Stepper Pill
                if ((isLongPressSpeedActive || playbackSpeed != 1.0f) && !isScreenLocked) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x52060A12))
                            .border(1.2.dp, Color.White.copy(alpha = 0.72f), RoundedCornerShape(50))
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    val next = ((Math.round((playbackSpeed - 0.25f) * 4f) / 4f)).coerceIn(0.25f, 8.0f)
                                    baseUserSpeed = next
                                    playbackSpeed = next
                                    applyHardwarePlaybackSpeed(mediaPlayerRef, next)
                                    lastInteractionTime = System.currentTimeMillis()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x28FFFFFF)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("−", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    showSpeedDialog = true
                                    lastInteractionTime = System.currentTimeMillis()
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.FastForward,
                                contentDescription = "Open Playback Speed Settings",
                                tint = Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = String.format(Locale.US, "%.2fx SPEED", playbackSpeed),
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    val next = ((Math.round((playbackSpeed + 0.25f) * 4f) / 4f)).coerceIn(0.25f, 8.0f)
                                    baseUserSpeed = next
                                    playbackSpeed = next
                                    applyHardwarePlaybackSpeed(mediaPlayerRef, next)
                                    lastInteractionTime = System.currentTimeMillis()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x34FFFFFF)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("+", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
        }

        // --- WHITE TRANSPARENT VERTICAL PILL HUD FOR BRIGHTNESS (Left Swipe) ---
        VerticalVolumeBrightnessPillHud(
            visible = !isAnyOverlayDialogOpen && gestureHudState?.mode == LockedGestureMode.VERTICAL_BRIGHTNESS,
            isVolume = false,
            percentValue = brightnessPercent,
            maxValue = 100,
            accentColor = Color.White,
            pureWhiteGlass = true,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 28.dp)
        )

        // --- WHITE TRANSPARENT VERTICAL PILL HUD FOR VOLUME 0-200% (Right Swipe) ---
        VerticalVolumeBrightnessPillHud(
            visible = !isAnyOverlayDialogOpen && gestureHudState?.mode == LockedGestureMode.VERTICAL_VOLUME,
            isVolume = true,
            percentValue = volumePercent,
            maxValue = 200,
            accentColor = Color.White,
            pureWhiteGlass = true,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 28.dp)
        )

        // Slim Top-Floating Dynamic Speed Capsule (0.25x - 8.0x, zero screen blocking)
        if (!isAnyOverlayDialogOpen && gestureHudState?.mode == LockedGestureMode.DYNAMIC_SPEED_SLIDE) {
            VideoGestureHudOverlay(
                hudState = gestureHudState,
                accentColor = Color.White,
                pureWhiteGlass = true,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 14.dp)
            )
        }

        // Center HUD Overlay for Horizontal Seek Scrubbing
        if (!isAnyOverlayDialogOpen && gestureHudState?.mode == LockedGestureMode.HORIZONTAL_SEEK) {
            VideoGestureHudOverlay(
                hudState = gestureHudState,
                accentColor = Color.White,
                pureWhiteGlass = true,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Transient Gesture / Zoom Pill Readout (Auto-clears smoothly after 1.8s–3.5s; Zoom pill taps reset to 100%)
        if (!isAnyOverlayDialogOpen && gestureHudState == null) {
            gestureOverlayText?.let { pillText ->
                val isZoomPill = pillText.startsWith("Zoom", ignoreCase = true)
                val pillDisplayText = if (isZoomPill && kotlin.math.abs(zoomScale - 1.0f) > 0.02f) {
                    "${(zoomScale * 100).toInt()}% • Reset 100%"
                } else {
                    pillText
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x52060A12))
                        .border(1.dp, Color.White.copy(alpha = 0.68f), RoundedCornerShape(18.dp))
                        .then(
                            if (isZoomPill && kotlin.math.abs(zoomScale - 1.0f) > 0.02f) {
                                Modifier.clickable {
                                    zoomScale = 1.0f
                                    gestureOverlayText = "Zoom 100%"
                                    lastInteractionTime = System.currentTimeMillis()
                                }
                            } else {
                                Modifier
                            }
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = pillDisplayText,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        // --- SUBTLE CORNER LOCK ICON ONLY (Appears briefly on tap while locked) ---
        AnimatedVisibility(
            visible = showControls && isScreenLocked && !isAnyOverlayDialogOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 14.dp, top = 12.dp)
        ) {
            CinemaHudCircleButton(
                icon = Icons.Default.Lock,
                contentDescription = "Unlock Screen",
                hitSize = 48.dp,
                visualSize = 38.dp,
                iconSize = 18.dp,
                accentColor = Color.White,
                modifier = Modifier.testTag("video_corner_unlock_pill"),
                onClick = {
                    isScreenLocked = false
                    lastInteractionTime = System.currentTimeMillis()
                }
            )
        }

        // --- END-OF-VIDEO "UP NEXT IN 5s" FLOATING CORNER CARD ---
        val nextUpCandidate = remember(allVideos, videoPath, isShuffleActive) {
            if (allVideos.size <= 1) null
            else {
                val idx = allVideos.indexOfFirst { it.path == videoPath }
                val nextIdx = if (idx >= 0) (idx + 1) % allVideos.size else 0
                allVideos.getOrNull(nextIdx)?.takeIf { it.path != videoPath }
            }
        }
        val remainingEndMs = (totalDurationMs - currentPosMs).coerceAtLeast(0L)
        val showUpNextBanner = nextUpCandidate != null &&
            isAutoPlayNextEnabled &&
            !isLoopSingleActive &&
            !upNextDismissedForVideo &&
            !isScreenLocked &&
            !isPartialDownloadStream &&
            totalDurationMs > 12_000L &&
            remainingEndMs in 1L..5_500L

        AnimatedVisibility(
            visible = showUpNextBanner && !isAnyOverlayDialogOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 14.dp, bottom = if (showControls) 114.dp else 22.dp)
        ) {
            val nextVid = nextUpCandidate ?: return@AnimatedVisibility
            val secsLeft = ((remainingEndMs + 999L) / 1000L).coerceIn(1L, 5L)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .widthIn(max = 290.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x5A060A12))
                    .border(1.dp, Color.White.copy(alpha = 0.62f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Up Next in ${secsLeft}s",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        text = nextVid.cleanTitle,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    onClick = { onSelectVideo(nextVid) },
                    color = Color(0x44FFFFFF),
                    border = BorderStroke(1.dp, Color.White),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = "Play Now",
                        color = Color.White,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                IconButton(
                    onClick = { upNextDismissedForVideo = true }
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Cancel Up Next",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        // --- MINIMAL IMMERSIVE CONTROLS (Hidden cleanly behind 3-dot/overlay menus; Adaptive for Split-Screen, Multi-Window & PiP) ---
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val activity = context as? Activity
            val inSystemPip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                activity?.isInPictureInPictureMode == true
            } else {
                false
            }
            val isPipOrMicroWindow = inSystemPip || maxHeight < 215.dp || maxWidth < 230.dp
            val isCompactSplitWindow = !isPipOrMicroWindow && (maxHeight < 410.dp || maxWidth < 360.dp)

            AnimatedVisibility(
                visible = showControls && !isScreenLocked && !isPipOrMicroWindow && !isAnyOverlayDialogOpen,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                DisposableEffect(Unit) {
                    onDispose {
                        topHudBottomPx = 0f
                        bottomHudTopPx = Float.MAX_VALUE
                    }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    // Subtle top & bottom gradient scrims so compact controls/timestamps stay crisp without darkening the scene
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(92.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0x70000000), Color.Transparent)
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color(0x88000000))
                                )
                            )
                    )

                    val isTightPortraitBar = !isCurrentlyLandscape && !isCompactSplitWindow
                    val topHitSize = 48.dp
                    val topVisualSize = when {
                        isCompactSplitWindow -> 26.dp
                        isTightPortraitBar -> 28.dp
                        else -> 34.dp
                    }
                    val topIconSize = when {
                        isCompactSplitWindow -> 14.dp
                        isTightPortraitBar -> 15.dp
                        else -> 18.dp
                    }
                    // Top-right 5 cluster icons: Headphones, Audio Track, Queue, Subtitles, 3-Dot
                    val topRightVisualSize = when {
                        isCompactSplitWindow -> 28.dp
                        isTightPortraitBar -> 30.dp
                        else -> 38.dp
                    }
                    val topRightIconSize = when {
                        isCompactSplitWindow -> 15.5.dp
                        isTightPortraitBar -> 16.5.dp
                        else -> 21.dp
                    }
                    // TOP BAR (Pointer-shielded, cutout-safe on both landscape orientations)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .onGloballyPositioned { coords ->
                                topHudBottomPx = (coords.boundsInRoot().bottom - playerRootTopPx).coerceAtLeast(0f)
                            }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    lastInteractionTime = System.currentTimeMillis()
                                    val slop = viewConfiguration.touchSlop
                                    var draggedPastSlop = false
                                    do {
                                        val event = awaitPointerEvent()
                                        event.changes.forEach { change ->
                                            if (!draggedPastSlop) {
                                                val dx = change.position.x - down.position.x
                                                val dy = change.position.y - down.position.y
                                                if (kotlin.math.hypot(dx.toDouble(), dy.toDouble()) > slop) {
                                                    draggedPastSlop = true
                                                }
                                            }
                                            if (draggedPastSlop && change.pressed && !change.isConsumed) {
                                                change.consume()
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }
                            .statusBarsPadding()
                            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                            .padding(
                                horizontal = if (isCompactSplitWindow) 6.dp else 10.dp,
                                vertical = if (isCompactSplitWindow) 4.dp else 6.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CinemaHudCircleButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            hitSize = topHitSize,
                            visualSize = topVisualSize,
                            iconSize = topIconSize,
                            onClick = {
                                val finalPos = getEffectiveCurrentPositionMs().takeIf { it > 0L } ?: latestKnownPositionMs
                                if (finalPos > 0L) onProgressUpdate(finalPos)
                                onBackClick()
                            }
                        )

                        Spacer(modifier = Modifier.width(if (isTightPortraitBar) 2.dp else 6.dp))

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 4.dp)
                        ) {
                            Text(
                                text = displayTitle,
                                color = Color.White,
                                fontSize = if (isCompactSplitWindow) 12.5.sp else if (isTightPortraitBar) 14.sp else 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val resBadge = remember(nativeVideoWidth, nativeVideoHeight) {
                                com.example.helpers.HybridPerformanceGuard.classifyResolutionBadge(nativeVideoWidth, nativeVideoHeight)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (resBadge.isNotBlank()) {
                                    Text(
                                        text = "$resBadge • ${nativeVideoWidth}×${nativeVideoHeight}",
                                        color = Color.White.copy(alpha = 0.88f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1
                                    )
                                }
                                if (isSoftwareFallbackActive) {
                                    Text(
                                        text = "SW Frame+Audio",
                                        color = Color.White.copy(alpha = 0.90f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1
                                    )
                                } else if (preferSoftwareExoCodec) {
                                    Text(
                                        text = "SW Codec",
                                        color = Color.White.copy(alpha = 0.90f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1
                                    )
                                }
                                if (playbackSpeed != 1.0f) {
                                    Text(
                                        text = "${playbackSpeed}x",
                                        color = Color.White.copy(alpha = 0.92f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1
                                    )
                                }
                                if (sleepAtEndOfVideo) {
                                    Text(
                                        text = "Sleep: End",
                                        color = Color.White.copy(alpha = 0.88f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                } else if (videoSleepRemainingSeconds > 0) {
                                    Text(
                                        text = "Sleep ${formatVideoTime(videoSleepRemainingSeconds * 1000L)}",
                                        color = Color.White.copy(alpha = 0.88f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isTightPortraitBar || isCompactSplitWindow) (-10).dp else 0.dp)
                        ) {
                            // Background Audio Quick Icon
                            CinemaHudCircleButton(
                                icon = Icons.Default.Headphones,
                                contentDescription = "Background Audio",
                                hitSize = topHitSize,
                                visualSize = topRightVisualSize,
                                iconSize = topRightIconSize,
                                borderWidth = 1.8.dp,
                                emphasized = true,
                                onClick = {
                                    val pos = getEffectiveCurrentPositionMs().takeIf { it > 0L } ?: latestKnownPositionMs
                                    onProgressUpdate(pos)
                                    Toast.makeText(
                                        context,
                                        "Background Video Audio Active • Continues with screen off!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    if (onBackgroundAudioPlayWithPosition != null) {
                                        onBackgroundAudioPlayWithPosition(pos, playbackSpeed)
                                    } else {
                                        onBackgroundAudioPlay()
                                    }
                                }
                            )

                            // Audio Track / Language Switcher Quick Icon
                            CinemaHudCircleButton(
                                icon = Icons.Default.Audiotrack,
                                contentDescription = "Audio Language",
                                hitSize = topHitSize,
                                visualSize = topRightVisualSize,
                                iconSize = topRightIconSize,
                                borderWidth = 1.8.dp,
                                emphasized = true,
                                modifier = Modifier.testTag("video_top_audio_lang_btn"),
                                onClick = { showAudioTrackDialog = true }
                            )

                            // Video Playing Queue Quick Icon
                            CinemaHudCircleButton(
                                icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                                contentDescription = "Playing Queue",
                                hitSize = topHitSize,
                                visualSize = topRightVisualSize,
                                iconSize = topRightIconSize,
                                borderWidth = 1.8.dp,
                                emphasized = true,
                                modifier = Modifier.testTag("video_top_queue_btn"),
                                onClick = { showQueueDialog = true }
                            )

                            // Subtitles / CC Quick Icon right beside 3-Dot
                            CinemaHudCircleButton(
                                icon = Icons.Default.Subtitles,
                                contentDescription = "Subtitles",
                                hitSize = topHitSize,
                                visualSize = topRightVisualSize,
                                iconSize = topRightIconSize,
                                borderWidth = 1.8.dp,
                                active = subtitlesEnabled,
                                emphasized = true,
                                modifier = Modifier.testTag("video_top_subtitle_btn"),
                                onClick = { showSubtitleDialog = true }
                            )

                            // 3-Dot Player Menu
                            CinemaHudCircleButton(
                                icon = Icons.Default.MoreVert,
                                contentDescription = "More Options",
                                hitSize = topHitSize,
                                visualSize = topRightVisualSize,
                                iconSize = topRightIconSize,
                                borderWidth = 1.8.dp,
                                emphasized = true,
                                modifier = Modifier.testTag("video_top_more_btn"),
                                onClick = { showThreeDotSheet = true }
                            )
                        }
                    }

                    // CENTER PLAY / PAUSE, -10s / +10s SEEK, PREV / NEXT (Lighter Translucent Cinema Glass)
                    val sideBtnSize = if (isCompactSplitWindow) 36.dp else 44.dp
                    val seekBtnSize = if (isCompactSplitWindow) 42.dp else 52.dp
                    val playBtnSize = if (isCompactSplitWindow) 56.dp else 70.dp
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(if (isCompactSplitWindow) 12.dp else 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 1. Previous Video
                        if (allVideos.size > 1) {
                            IconButton(
                                onClick = {
                                    lastInteractionTime = System.currentTimeMillis()
                                    val idx = allVideos.indexOfFirst { it.path == videoPath }
                                    val prevIdx = if (idx > 0) idx - 1 else allVideos.lastIndex
                                    onSelectVideo(allVideos[prevIdx])
                                }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(sideBtnSize)
                                        .clip(CircleShape)
                                        .background(Color(0x3E060A12))
                                        .border(1.dp, Color.White.copy(alpha = 0.34f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.SkipPrevious,
                                        contentDescription = "Previous Video",
                                        tint = Color.White,
                                        modifier = Modifier.size(if (isCompactSplitWindow) 20.dp else 24.dp)
                                    )
                                }
                            }
                        }

                        // 2. Rewind 10s
                        IconButton(
                            onClick = {
                                lastInteractionTime = System.currentTimeMillis()
                                val target = (getEffectiveCurrentPositionMs() - 10_000L).coerceAtLeast(0L)
                                seekVideoToMs(target)
                                gestureOverlayText = "-10s  →  ${formatVideoTime(target)}"
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(seekBtnSize)
                                    .clip(CircleShape)
                                    .background(Color(0x3E060A12))
                                    .border(1.dp, Color.White.copy(alpha = 0.38f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Replay10,
                                    contentDescription = "Rewind 10s",
                                    tint = Color.White,
                                    modifier = Modifier.size(if (isCompactSplitWindow) 22.dp else 28.dp)
                                )
                            }
                        }

                        // 3. Center Play / Pause (Light Translucent Frosted Cinema Glass — Keeps Scene Visible)
                        IconButton(
                            onClick = {
                                lastInteractionTime = System.currentTimeMillis()
                                if (isVideoCurrentlyPlaying()) {
                                    pauseVideoPlayback()
                                } else {
                                    startVideoPlayback()
                                }
                            },
                            modifier = Modifier.size(playBtnSize.coerceAtLeast(48.dp))
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(playBtnSize)
                                    .clip(CircleShape)
                                    .background(Color(0x4A060A12))
                                    .border(1.2.dp, Color.White.copy(alpha = 0.52f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "Play/Pause",
                                    tint = Color.White,
                                    modifier = Modifier.size(if (isCompactSplitWindow) 30.dp else 38.dp)
                                )
                            }
                        }

                        // 4. Forward 10s
                        IconButton(
                            onClick = {
                                lastInteractionTime = System.currentTimeMillis()
                                val target = (getEffectiveCurrentPositionMs() + 10_000L).coerceAtMost(getTotalVideoDurationMs())
                                seekVideoToMs(target)
                                gestureOverlayText = "+10s  →  ${formatVideoTime(target)}"
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(seekBtnSize)
                                    .clip(CircleShape)
                                    .background(Color(0x3E060A12))
                                    .border(1.dp, Color.White.copy(alpha = 0.38f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Forward10,
                                    contentDescription = "Forward 10s",
                                    tint = Color.White,
                                    modifier = Modifier.size(if (isCompactSplitWindow) 22.dp else 28.dp)
                                )
                            }
                        }

                        // 5. Next Video
                        if (allVideos.size > 1) {
                            IconButton(
                                onClick = {
                                    lastInteractionTime = System.currentTimeMillis()
                                    val idx = allVideos.indexOfFirst { it.path == videoPath }
                                    val nextIdx = if (isShuffleActive) {
                                        val candidates = (0 until allVideos.size).filter { it != idx }
                                        if (candidates.isNotEmpty()) candidates.random() else 0
                                    } else {
                                        if (idx >= 0) (idx + 1) % allVideos.size else 0
                                    }
                                    onSelectVideo(allVideos[nextIdx])
                                }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(sideBtnSize)
                                        .clip(CircleShape)
                                        .background(Color(0x3E060A12))
                                        .border(1.dp, Color.White.copy(alpha = 0.34f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.SkipNext,
                                        contentDescription = "Next Video",
                                        tint = Color.White,
                                        modifier = Modifier.size(if (isCompactSplitWindow) 20.dp else 24.dp)
                                    )
                                }
                            }
                        }
                    }

                    // BOTTOM CONTROLS & COMPACT SCROLL-ISOLATED ICON STRIP
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .onGloballyPositioned { coords ->
                                bottomHudTopPx = (coords.boundsInRoot().top - playerRootTopPx).coerceAtLeast(0f)
                            }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    lastInteractionTime = System.currentTimeMillis()
                                    val slop = viewConfiguration.touchSlop
                                    var draggedPastSlop = false
                                    do {
                                        val event = awaitPointerEvent()
                                        event.changes.forEach { change ->
                                            if (!draggedPastSlop) {
                                                val dx = change.position.x - down.position.x
                                                val dy = change.position.y - down.position.y
                                                if (kotlin.math.hypot(dx.toDouble(), dy.toDouble()) > slop) {
                                                    draggedPastSlop = true
                                                }
                                            }
                                            if (draggedPastSlop && change.pressed && !change.isConsumed) {
                                                change.consume()
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }
                            .navigationBarsPadding()
                            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                            .padding(
                                horizontal = if (isCompactSplitWindow) 4.dp else 6.dp,
                                vertical = if (isCompactSplitWindow) 2.dp else 8.dp
                            )
                    ) {
                    val aspectPresets = remember {
                        listOf("Original Fit", "Full Screen", "Zoom Crop", "Stretch 16:9", "Cinema 21:9", "Classic 4:3")
                    }

                    VisualVideoControlsStrip(
                        onLockClick = {
                            isScreenLocked = true
                            showControls = false
                            lastInteractionTime = System.currentTimeMillis()
                        },
                        volumeBoostPercent = volumePercent,
                        onCycleVolumeBoost = {
                            val nextVol = when {
                                volumePercent < 100 -> 100
                                volumePercent == 100 -> 150
                                volumePercent in 101..175 -> 200
                                else -> 100
                            }
                            updateVolumeWithBoost(nextVol, triggerManualHaptic = true)
                            gestureOverlayText = "Volume $nextVol%"
                        },
                        playbackSpeed = playbackSpeed,
                        onCyclePlaybackSpeed = {
                            showSpeedDialog = true
                            lastInteractionTime = System.currentTimeMillis()
                        },
                        aspectCycleIndex = aspectPresets.indexOf(aspectRatioMode).coerceAtLeast(0),
                        onCycleAspectRatio = {
                            val nextIdx = (aspectPresets.indexOf(aspectRatioMode) + 1) % aspectPresets.size
                            aspectRatioMode = aspectPresets[nextIdx]
                            zoomScale = 1.0f
                            gestureOverlayText = aspectRatioMode
                            lastInteractionTime = System.currentTimeMillis()
                        },
                        onRotateOrientation = {
                            val activity = context as? Activity
                            lastManualOrientationMs = System.currentTimeMillis()
                            val nextOrientation = if (isCurrentlyLandscape) {
                                orientationLabel = "Portrait Locked"
                                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                            } else {
                                orientationLabel = "Landscape Locked"
                                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            }
                            manualOrientationMode = nextOrientation
                            activity?.requestedOrientation = nextOrientation
                            gestureOverlayText = orientationLabel
                            lastInteractionTime = System.currentTimeMillis()
                        },
                        onEnterPipClick = {
                            enterCompactSystemPip()
                        },
                        onCaptureScreenshot = {
                            val snapPos = getEffectiveCurrentPositionMs()
                            val capturedBitmap = try {
                                if (isSoftwareFallbackActive) softwareFallbackBitmap
                                else if (requiresTextureFxLayer) videoViewRef?.bitmap
                                else null // Let MediaMetadataRetriever capture full native 8K/4K resolution cleanly off main thread!
                            } catch (_: Exception) {
                                null
                            }
                            coroutineScope.launch(Dispatchers.IO) {
                                val savedOk = saveSnapshotBitmapToGallery(
                                    context = context,
                                    videoPath = videoPath,
                                    posMs = snapPos,
                                    title = displayTitle,
                                    preCapturedFrame = capturedBitmap
                                )
                                withContext(Dispatchers.Main) {
                                    gestureOverlayText = if (savedOk) "Snapshot Saved" else "Snapshot Failed"
                                    Toast.makeText(
                                        context,
                                        if (savedOk) "Frame saved to Pictures/HybridPlayer" else "Unable to extract video frame",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        isBgAudioEnabled = false,
                        onToggleBgAudio = {
                            val pos = getEffectiveCurrentPositionMs().takeIf { it > 0L } ?: currentPosMs
                            onProgressUpdate(pos)
                            Toast.makeText(
                                context,
                                "Background Video Audio Active • Continues with screen off!",
                                Toast.LENGTH_SHORT
                            ).show()
                            if (onBackgroundAudioPlayWithPosition != null) {
                                onBackgroundAudioPlayWithPosition(pos, playbackSpeed)
                            } else {
                                onBackgroundAudioPlay()
                            }
                        },
                        abStartMs = abPointA,
                        abEndMs = abPointB,
                        onToggleAbRepeat = {
                            val effPos = getEffectiveCurrentPositionMs()
                            when {
                                abPointA == null -> {
                                    abPointA = effPos
                                    gestureOverlayText = "A → ${formatVideoTime(effPos)}"
                                }
                                abPointB == null && effPos > (abPointA ?: 0L) + 1000L -> {
                                    abPointB = effPos
                                    gestureOverlayText = "A ⇄ B Loop"
                                }
                                else -> {
                                    abPointA = null
                                    abPointB = null
                                    gestureOverlayText = "A-B Loop OFF"
                                }
                            }
                            lastInteractionTime = System.currentTimeMillis()
                        },
                        subtitlesEnabled = subtitlesEnabled,
                        onOpenSubtitles = { showSubtitleDialog = true },
                        onOpenAudioTrack = { showAudioTrackDialog = true },
                        visualFilterName = visualFilter,
                        onOpenVisualFilters = { showFilterDialog = true },
                        isNightEyeActive = isNightEyeActive,
                        onToggleNightEye = {
                            isNightEyeActive = !isNightEyeActive
                            gestureOverlayText = if (isNightEyeActive) "Night Eye 2% ON" else "Standard Eye"
                        },
                        isMirrorFlipped = isMirrorFlipped,
                        onToggleMirrorFlip = {
                            isMirrorFlipped = !isMirrorFlipped
                            gestureOverlayText = if (isMirrorFlipped) "Mirror Flip ON" else "Standard View"
                        },
                        isShuffleActive = isShuffleActive,
                        onToggleShuffle = {
                            isShuffleActive = !isShuffleActive
                            gestureOverlayText = if (isShuffleActive) "Shuffle ON" else "Order Play"
                        },
                        isLoopSingleActive = isLoopSingleActive,
                        onToggleLoopSingle = {
                            isLoopSingleActive = !isLoopSingleActive
                            gestureOverlayText = if (isLoopSingleActive) "Loop 1 ON" else "Loop All"
                        },
                        onOpenQueueSheet = { showQueueDialog = true },
                        onOpenProControlSheet = { showThreeDotSheet = true },
                        isProToolsOpen = showThreeDotSheet,
                        accentColor = if (isSimpleMode) SimpleModeUiState.accentColor() else Color.White
                    )

                    Spacer(modifier = Modifier.height(5.dp))

                    // Sleek Cinema SeekBar + Live Scrubbing Time & Scene Preview Bubble
                    var isSliderDragging by remember { mutableStateOf(false) }
                    var sliderDragMs by remember { mutableStateOf(0L) }
                    var seekPreviewBitmap by remember(videoPath) { mutableStateOf<android.graphics.Bitmap?>(null) }
                    val dragBucket = if (isSliderDragging) sliderDragMs / 450L else -1L
                    LaunchedEffect(isSliderDragging, dragBucket, videoPath) {
                        if (!isSliderDragging || dragBucket < 0L) {
                            seekPreviewBitmap = null
                            return@LaunchedEffect
                        }
                        delay(120L)
                        val targetMs = sliderDragMs
                        val bmp = withContext(Dispatchers.IO) {
                            val retriever = android.media.MediaMetadataRetriever()
                            var pfd: android.os.ParcelFileDescriptor? = null
                            try {
                                if (videoPath.startsWith("content://")) {
                                    pfd = context.contentResolver.openFileDescriptor(Uri.parse(videoPath), "r")
                                    if (pfd != null) retriever.setDataSource(pfd.fileDescriptor)
                                } else if (!videoPath.startsWith("http://", ignoreCase = true) && !videoPath.startsWith("https://", ignoreCase = true)) {
                                    retriever.setDataSource(videoPath)
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                    retriever.getScaledFrameAtTime(targetMs * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 176, 100)
                                } else {
                                    retriever.getFrameAtTime(targetMs * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                }
                            } catch (_: Throwable) {
                                null
                            } finally {
                                try { retriever.release() } catch (_: Throwable) {}
                                try { pfd?.close() } catch (_: Throwable) {}
                            }
                        }
                        if (isSliderDragging) {
                            seekPreviewBitmap = bmp
                        }
                    }

                    val displayedSliderMs = if (isSliderDragging) sliderDragMs else currentPosMs
                    val safeMaxMs = totalDurationMs.coerceAtLeast(1L)
                    val progressFraction = (displayedSliderMs.toFloat() / safeMaxMs.toFloat()).coerceIn(0f, 1f)
                    val bufferedFraction = (bufferedPosMs.toFloat() / safeMaxMs.toFloat()).coerceIn(0f, 1f)

                    AnimatedVisibility(
                        visible = isSliderDragging,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(bottom = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x56060A12))
                                .border(1.dp, Color.White.copy(alpha = 0.62f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            seekPreviewBitmap?.let { frameBmp ->
                                androidx.compose.foundation.Image(
                                    bitmap = frameBmp.asImageBitmap(),
                                    contentDescription = "Seek Preview",
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = 76.dp, height = 44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(0.8.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                )
                            }
                            Column {
                                Text(
                                    text = formatVideoTime(sliderDragMs),
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Text(
                                    text = "/ ${formatVideoTime(safeMaxMs)}",
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatVideoTime(displayedSliderMs),
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        CinemaSeekBar(
                            progressFraction = progressFraction,
                            bufferedFraction = bufferedFraction,
                            isDragging = isSliderDragging,
                            onSeekFractionChange = { frac ->
                                isSliderDragging = true
                                isUserScrubbing = true
                                sliderDragMs = (frac * safeMaxMs).toLong().coerceIn(0L, safeMaxMs)
                                currentPosMs = sliderDragMs
                                lastInteractionTime = System.currentTimeMillis()
                            },
                            onSeekCommit = {
                                isSliderDragging = false
                                isUserScrubbing = false
                                seekPreviewBitmap = null
                                seekVideoToMs(sliderDragMs)
                                lastInteractionTime = System.currentTimeMillis()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                        )
                        Text(
                            text = formatVideoTime(totalDurationMs),
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        }

        // --- 25 PRO TOOLS INLINE TRANSPARENT OVERLAY (Fixed Upper-Safe Anchor in Portrait + Lifted Right Drawer in Landscape) ---
        androidx.activity.compose.BackHandler(enabled = showThreeDotSheet) {
            showThreeDotSheet = false
        }
        val proToolsScrollState = androidx.compose.foundation.rememberScrollState()
        AnimatedVisibility(
            visible = showThreeDotSheet,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent)
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = { showThreeDotSheet = false }
                    )
            ) {
                val isCompactSheetHeight = maxHeight < 520.dp
                val portraitTopPad = if (isCompactSheetHeight) 6.dp else 12.dp
                val portraitBottomPad = if (isCompactSheetHeight) 10.dp else 18.dp
                val portraitMaxScrollHeight = (maxHeight - if (isCompactSheetHeight) 74.dp else 118.dp)
                    .coerceIn(220.dp, 540.dp)
                val landscapeTopPad = if (maxHeight < 420.dp) 4.dp else 8.dp
                val landscapeBottomPad = if (maxHeight < 420.dp) 12.dp else 18.dp

                val panelShape = if (isCurrentlyLandscape) {
                    RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp, topEnd = 0.dp, bottomEnd = 0.dp)
                } else {
                    RoundedCornerShape(18.dp)
                }
                Box(
                    modifier = Modifier
                        .animateEnterExit(
                            enter = if (isCurrentlyLandscape) {
                                slideInHorizontally(initialOffsetX = { it }) + fadeIn()
                            } else {
                                fadeIn() + scaleIn(initialScale = 0.94f)
                            },
                            exit = if (isCurrentlyLandscape) {
                                slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
                            } else {
                                fadeOut() + scaleOut(targetScale = 0.94f)
                            }
                        )
                        .then(
                            if (isCurrentlyLandscape) {
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .fillMaxHeight()
                                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                                    .statusBarsPadding()
                                    .navigationBarsPadding()
                                    .padding(top = landscapeTopPad, bottom = landscapeBottomPad)
                            } else {
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                                    .statusBarsPadding()
                                    .navigationBarsPadding()
                                    .padding(
                                        start = 14.dp,
                                        end = 14.dp,
                                        top = portraitTopPad,
                                        bottom = portraitBottomPad
                                    )
                            }
                        )
                ) {
                    Surface(
                        modifier = (if (isCurrentlyLandscape) {
                            Modifier
                                .widthIn(min = 276.dp, max = 335.dp)
                                .fillMaxHeight()
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .widthIn(max = 390.dp)
                        })
                            .testTag("video_pro_tools_sheet")
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            ),
                        shape = panelShape,
                        color = if (isSimpleMode) SimpleModeUiState.surfaceColor().copy(alpha = 0.96f) else Color(0x52060A12),
                        border = BorderStroke(
                            1.dp,
                            if (isSimpleMode) SimpleModeUiState.dividerColor() else Color.White.copy(alpha = 0.52f)
                        ),
                        shadowElevation = 0.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // Header
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(Color(0x26FFFFFF))
                                            .border(1.dp, Color.White.copy(alpha = 0.72f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Tune,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(7.dp))
                                    Text(
                                        text = "Player Studio Tools",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.5.sp
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (sleepAtEndOfVideo || videoSleepRemainingSeconds > 0) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color(0x28FFFFFF))
                                                .border(0.9.dp, Color.White.copy(alpha = 0.78f), RoundedCornerShape(50))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = if (sleepAtEndOfVideo) "End of Video" else formatVideoTime(videoSleepRemainingSeconds * 1000L),
                                                color = Color.White,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { showThreeDotSheet = false },
                                        modifier = Modifier.testTag("video_pro_tools_close_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Close Studio Tools",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (isCurrentlyLandscape) Modifier.weight(1f)
                                        else Modifier.heightIn(max = portraitMaxScrollHeight)
                                    )
                                    .verticalScroll(proToolsScrollState),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // 1. SLEEP TIMER (Compact Pure White Translucent Glass with full 48dp hit targets)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isSimpleMode) SimpleModeUiState.elevatedSurfaceColor() else Color(0x3405080F))
                                        .border(
                                            0.9.dp,
                                            if (isSimpleMode) SimpleModeUiState.dividerColor() else Color.White.copy(alpha = 0.34f),
                                            RoundedCornerShape(12.dp)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(bottom = 2.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(Color(0x24FFFFFF))
                                                .border(0.8.dp, Color.White.copy(alpha = 0.62f), CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Default.Bedtime,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = when {
                                                sleepAtEndOfVideo -> "Sleep Timer: End of Video"
                                                videoSleepRemainingSeconds > 0 -> "Sleep: ${formatVideoTime(videoSleepRemainingSeconds * 1000L)}"
                                                else -> "Sleep Timer (Auto-Pause)"
                                            },
                                            color = Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }

                                    val timerRow1 = listOf(0 to "Off", 10 to "10m", 15 to "15m", 30 to "30m")
                                    val timerRow2 = listOf(45 to "45m", 60 to "60m", -1 to "End of Video")

                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                                        timerRow1.forEach { (mins, label) ->
                                            val selected = (mins == 0 && !sleepAtEndOfVideo && videoSleepRemainingSeconds == 0) ||
                                                (mins > 0 && !sleepAtEndOfVideo && videoSleepTimerTotalMinutes == mins)
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        sleepAtEndOfVideo = false
                                                        videoSleepTimerTotalMinutes = mins
                                                        videoSleepRemainingSeconds = if (mins == 0) 0 else mins * 60
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(34.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(if (selected) Color(0x48FFFFFF) else Color(0x18FFFFFF))
                                                        .border(
                                                            if (selected) 1.2.dp else 0.8.dp,
                                                            if (selected) Color.White else Color.White.copy(alpha = 0.26f),
                                                            RoundedCornerShape(8.dp)
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = label,
                                                        color = Color.White,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 10.5.sp,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                                        timerRow2.forEach { (mins, label) ->
                                            val selected = (mins > 0 && !sleepAtEndOfVideo && videoSleepTimerTotalMinutes == mins) ||
                                                (mins == -1 && sleepAtEndOfVideo)
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        if (mins == -1) {
                                                            sleepAtEndOfVideo = true
                                                            videoSleepTimerTotalMinutes = -1
                                                            videoSleepRemainingSeconds = 0
                                                        } else {
                                                            sleepAtEndOfVideo = false
                                                            videoSleepTimerTotalMinutes = mins
                                                            videoSleepRemainingSeconds = mins * 60
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(34.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(if (selected) Color(0x48FFFFFF) else Color(0x18FFFFFF))
                                                        .border(
                                                            if (selected) 1.2.dp else 0.8.dp,
                                                            if (selected) Color.White else Color.White.copy(alpha = 0.26f),
                                                            RoundedCornerShape(8.dp)
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = label,
                                                        color = Color.White,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 10.5.sp,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // 2. PICTURE-IN-PICTURE (PiP) WINDOW SIZE CONTROL (Compact with 48dp hit targets)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0x3405080F))
                                        .border(0.9.dp, Color.White.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0x24FFFFFF))
                                                    .border(0.8.dp, Color.White.copy(alpha = 0.62f), CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Default.PictureInPictureAlt,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "PiP Window Size",
                                                color = Color.White,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    showThreeDotSheet = false
                                                    enterCompactSystemPip()
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(7.dp))
                                                    .background(Color(0x28FFFFFF))
                                                    .border(0.9.dp, Color.White.copy(alpha = 0.72f), RoundedCornerShape(7.dp))
                                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "Open PiP",
                                                    color = Color.White,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    val pipSizes = listOf(
                                        HybridPipHelper.SIZE_SMALL to "Small",
                                        HybridPipHelper.SIZE_MEDIUM to "Medium",
                                        HybridPipHelper.SIZE_LARGE to "Large"
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        pipSizes.forEach { (modeKey, modeLabel) ->
                                            val selected = pipSizeMode == modeKey
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        pipSizeMode = HybridPipHelper.saveSizeMode(context, modeKey)
                                                        gestureOverlayText = "PiP Size: $modeKey"
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(34.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(if (selected) Color(0x48FFFFFF) else Color(0x18FFFFFF))
                                                        .border(
                                                            if (selected) 1.2.dp else 0.8.dp,
                                                            if (selected) Color.White else Color.White.copy(alpha = 0.26f),
                                                            RoundedCornerShape(8.dp)
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = modeLabel,
                                                        color = Color.White,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 10.5.sp,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // 3. PRO ACTION BUTTONS (Translucent 2-Column Grid with live active feedback)
                                val proTools = listOf(
                                    Triple(Icons.Default.Speed, "Playback Speed", "${playbackSpeed}x Speed") to {
                                        showThreeDotSheet = false
                                        showSpeedDialog = true
                                    },
                                    Triple(Icons.Default.Audiotrack, "Audio Track", "Dual Audio / Stereo") to {
                                        showThreeDotSheet = false
                                        showAudioTrackDialog = true
                                    },
                                    Triple(Icons.Default.Subtitles, "Subtitles & CC", if (subtitlesEnabled) "CC Active" else "Off") to {
                                        showThreeDotSheet = false
                                        showSubtitleDialog = true
                                    },
                                    Triple(Icons.Default.AspectRatio, "Aspect Ratio", aspectRatioMode) to {
                                        val aspectPresets = listOf("Original Fit", "Full Screen", "Zoom Crop", "Stretch 16:9", "Cinema 21:9", "Classic 4:3")
                                        val nextIdx = (aspectPresets.indexOf(aspectRatioMode) + 1) % aspectPresets.size
                                        aspectRatioMode = aspectPresets[nextIdx]
                                        gestureOverlayText = aspectRatioMode
                                    },
                                    Triple(Icons.Default.ScreenRotation, "Screen Rotation", orientationLabel) to {
                                        val activity = context as? Activity
                                        lastManualOrientationMs = System.currentTimeMillis()
                                        val nextOrientation = if (isCurrentlyLandscape) {
                                            orientationLabel = "Portrait Locked"
                                            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                        } else {
                                            orientationLabel = "Landscape Locked"
                                            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        }
                                        manualOrientationMode = nextOrientation
                                        activity?.requestedOrientation = nextOrientation
                                        gestureOverlayText = orientationLabel
                                    },
                                    Triple(Icons.Default.Repeat, "A-B Looper", if (abPointA != null) "Loop Active" else "Loop Off") to {
                                        val effPos = getEffectiveCurrentPositionMs()
                                        when {
                                            abPointA == null -> {
                                                abPointA = effPos
                                                gestureOverlayText = "A → ${formatVideoTime(effPos)}"
                                            }
                                            abPointB == null && effPos > (abPointA ?: 0L) + 1000L -> {
                                                abPointB = effPos
                                                gestureOverlayText = "A ⇄ B Loop"
                                            }
                                            else -> {
                                                abPointA = null
                                                abPointB = null
                                                gestureOverlayText = "A-B Loop OFF"
                                            }
                                        }
                                    },
                                    Triple(Icons.Default.Palette, "Color Filters", visualFilter) to {
                                        showThreeDotSheet = false
                                        showFilterDialog = true
                                    },
                                    Triple(Icons.Default.GraphicEq, "200% Vol Boost", "${volumePercent}% Vol") to {
                                        val nextVol = when {
                                            volumePercent < 100 -> 100
                                            volumePercent == 100 -> 150
                                            volumePercent in 101..175 -> 200
                                            else -> 100
                                        }
                                        updateVolumeWithBoost(nextVol, triggerManualHaptic = true)
                                        gestureOverlayText = "Volume $nextVol%"
                                    },
                                    Triple(Icons.Default.Headphones, "BG Audio Mode", "Play Screen Off") to {
                                        showThreeDotSheet = false
                                        val pos = getEffectiveCurrentPositionMs().takeIf { it > 0L } ?: currentPosMs
                                        onProgressUpdate(pos)
                                        Toast.makeText(
                                            context,
                                            "Background Video Audio Active • Continues with screen off!",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        if (onBackgroundAudioPlayWithPosition != null) {
                                            onBackgroundAudioPlayWithPosition(pos, playbackSpeed)
                                        } else {
                                            onBackgroundAudioPlay()
                                        }
                                    },
                                    Triple(Icons.Default.PictureInPictureAlt, "Floating PiP", "$pipSizeMode Window") to {
                                        showThreeDotSheet = false
                                        enterCompactSystemPip()
                                    },
                                    Triple(Icons.AutoMirrored.Filled.PlaylistPlay, "Video Queue", "${allVideos.size} Videos") to {
                                        showThreeDotSheet = false
                                        showQueueDialog = true
                                    },
                                    Triple(Icons.Default.LockOpen, "Touch Lock", "Lock Touches") to {
                                        showThreeDotSheet = false
                                        isScreenLocked = true
                                        showControls = false
                                    },
                                    Triple(
                                        Icons.Default.Pets,
                                        "Mascot Overlay",
                                        if (showMascotOverlay) "Visible (ON)" else "Hidden (OFF)"
                                    ) to {
                                        val nextVal = !showMascotOverlay
                                        onToggleMascotOverlay(nextVal)
                                        gestureOverlayText = if (nextVal) "Mascot Overlay ON" else "Mascot Overlay OFF"
                                    },
                                    Triple(Icons.AutoMirrored.Filled.VolumeMute, "Mute / Unmute", if (isMuted) "Muted" else "Sound ON") to {
                                        toggleMute()
                                    },
                                    Triple(Icons.Default.Info, "Media Details", "Resolution & Codec") to {
                                        showThreeDotSheet = false
                                        showMediaInfoDialog = true
                                    },
                                    Triple(Icons.Default.Favorite, "Favorite", if (isFavorite) "Bookmarked" else "Add Favorite") to {
                                        toggleFavorite()
                                    },
                                    Triple(Icons.Default.Lock, "Private Vault", "Lock Video") to {
                                        showThreeDotSheet = false
                                        if (onLockInVault != null) {
                                            onLockInVault()
                                            Toast.makeText(context, "Video Moved to Private Vault", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "Open video from main library to lock in Vault", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    Triple(Icons.Default.Share, "Turbo Share", "Send Video") to {
                                        showThreeDotSheet = false
                                        try {
                                            val shareUri = when {
                                                videoPath.startsWith("content://", ignoreCase = true) ||
                                                    videoPath.startsWith("http://", ignoreCase = true) ||
                                                    videoPath.startsWith("https://", ignoreCase = true) -> Uri.parse(videoPath)
                                                else -> {
                                                    val file = File(videoPath)
                                                    androidx.core.content.FileProvider.getUriForFile(
                                                        context,
                                                        "${context.packageName}.fileprovider",
                                                        file
                                                    )
                                                }
                                            }
                                            val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                                type = "video/*"
                                                putExtra(android.content.Intent.EXTRA_STREAM, shareUri)
                                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(android.content.Intent.createChooser(shareIntent, "Share Video via"))
                                        } catch (_: Exception) {
                                            Toast.makeText(context, "Unable to share this video", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    Triple(Icons.Default.CameraAlt, "Snapshot Capture", "Save Frame") to {
                                        showThreeDotSheet = false
                                        val snapPos = getEffectiveCurrentPositionMs()
                                        val capturedBitmap = try {
                                            if (isSoftwareFallbackActive) softwareFallbackBitmap
                                            else if (requiresTextureFxLayer) videoViewRef?.bitmap
                                            else null
                                        } catch (_: Exception) {
                                            null
                                        }
                                        coroutineScope.launch(Dispatchers.IO) {
                                            val savedOk = saveSnapshotBitmapToGallery(
                                                context = context,
                                                videoPath = videoPath,
                                                posMs = snapPos,
                                                title = displayTitle,
                                                preCapturedFrame = capturedBitmap
                                            )
                                            withContext(Dispatchers.Main) {
                                                Toast.makeText(
                                                    context,
                                                    if (savedOk) "Frame saved to Pictures/HybridPlayer" else "Unable to extract video frame",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                        Unit
                                    },
                                    Triple(Icons.Default.Flip, "Mirror Flip 180°", if (isMirrorFlipped) "Flipped ON" else "Normal") to {
                                        isMirrorFlipped = !isMirrorFlipped
                                        gestureOverlayText = if (isMirrorFlipped) "Mirror Flip ON" else "Standard View"
                                    },
                                    Triple(Icons.Default.DarkMode, "Night Eye", if (isNightEyeActive) "2% Ultra-Dim ON" else "Standard") to {
                                        isNightEyeActive = !isNightEyeActive
                                        gestureOverlayText = if (isNightEyeActive) "Night Eye 2% ON" else "Standard Eye"
                                    },
                                    Triple(Icons.Default.AutoMode, "Auto-Play Next", if (isAutoPlayNextEnabled) "Auto ON" else "Auto OFF") to {
                                        isAutoPlayNextEnabled = !isAutoPlayNextEnabled
                                        prefs.edit().putBoolean("auto_play_next_video", isAutoPlayNextEnabled).apply()
                                        gestureOverlayText = if (isAutoPlayNextEnabled) "Auto-Play ON" else "Auto-Play OFF"
                                    },
                                    Triple(Icons.Default.RepeatOne, "Repeat 1 Video", if (isLoopSingleActive) "Looping 1" else "Loop All") to {
                                        isLoopSingleActive = !isLoopSingleActive
                                        gestureOverlayText = if (isLoopSingleActive) "Repeat 1 Video" else "Repeat All Videos"
                                    },
                                    Triple(Icons.Default.Shuffle, "Shuffle Queue", if (isShuffleActive) "Shuffle ON" else "Order Play") to {
                                        isShuffleActive = !isShuffleActive
                                        gestureOverlayText = if (isShuffleActive) "Shuffle ON" else "Order Play"
                                    },
                                    Triple(
                                        Icons.Default.Memory,
                                        "Decoder Engine",
                                        when {
                                            isSoftwareFallbackActive -> "SW Frame+Audio"
                                            preferSoftwareExoCodec -> "SW Codec (Full Audio)"
                                            else -> "HW+ Hybrid Codec"
                                        }
                                    ) to {
                                        val currentPosSnap = getEffectiveCurrentPositionMs()
                                        latestKnownPositionMs = currentPosSnap
                                        when {
                                            !preferSoftwareExoCodec && !isSoftwareFallbackActive -> {
                                                isSoftwareFallbackActive = false
                                                preferSoftwareExoCodec = true
                                                gestureOverlayText = "SW Codec (Full Audio)"
                                            }
                                            preferSoftwareExoCodec && !isSoftwareFallbackActive -> {
                                                try { exoPlayerRef?.pause() } catch (_: Exception) {}
                                                try { mediaPlayerRef?.pause() } catch (_: Exception) {}
                                                try { rawFallbackMediaPlayerRef?.pause() } catch (_: Exception) {}
                                                isSoftwareFallbackActive = true
                                                gestureOverlayText = "SW Frame+Audio"
                                            }
                                            else -> {
                                                isSoftwareFallbackActive = false
                                                preferSoftwareExoCodec = false
                                                attemptedSoftwareExoFallback = false
                                                seekVideoToMs(currentPosSnap)
                                                startVideoPlayback()
                                                gestureOverlayText = "HW+ Hybrid Codec"
                                            }
                                        }
                                        Unit
                                    }
                                )

                                val isToolActive: (String) -> Boolean = { title ->
                                    when (title) {
                                        "Playback Speed" -> playbackSpeed != 1.0f
                                        "Subtitles & CC" -> subtitlesEnabled
                                        "Aspect Ratio" -> aspectRatioMode != "Original Fit"
                                        "A-B Looper" -> abPointA != null
                                        "Color Filters" -> visualFilter != "Original"
                                        "200% Vol Boost" -> volumePercent > 100
                                        "Mascot Overlay" -> showMascotOverlay
                                        "Mute / Unmute" -> isMuted
                                        "Favorite" -> isFavorite
                                        "Mirror Flip 180°" -> isMirrorFlipped
                                        "Night Eye" -> isNightEyeActive
                                        "Auto-Play Next" -> isAutoPlayNextEnabled
                                        "Repeat 1 Video" -> isLoopSingleActive
                                        "Shuffle Queue" -> isShuffleActive
                                        "Decoder Engine" -> isSoftwareFallbackActive || preferSoftwareExoCodec
                                        else -> false
                                    }
                                }

                                for (i in proTools.indices step 2) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        val item1 = proTools[i]
                                        ProToolButton(
                                            icon = item1.first.first,
                                            title = item1.first.second,
                                            subtitle = item1.first.third,
                                            accentColor = Color.White,
                                            isActive = isToolActive(item1.first.second),
                                            onClick = item1.second,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (i + 1 < proTools.size) {
                                            val item2 = proTools[i + 1]
                                            ProToolButton(
                                                icon = item2.first.first,
                                                title = item2.first.second,
                                                subtitle = item2.first.third,
                                                accentColor = Color.White,
                                                isActive = isToolActive(item2.first.second),
                                                onClick = item2.second,
                                                modifier = Modifier.weight(1f)
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // --- VISUAL COLOR TONE FILTERS OVERLAY (Transparent White Glass) ---
    PlayerInlineGlassOverlay(
        visible = showFilterDialog,
        isCurrentlyLandscape = isCurrentlyLandscape,
        onDismiss = { showFilterDialog = false }
    ) {
        val filters = listOf(
            "Original" to Color(0xFFE2E8F0),
            "Warm Cinema" to Color(0xFFFFD180),
            "Cool Ice" to Color(0xFFBAE6FD),
            "High Contrast" to Color.White,
            "Vivid Sunset" to Color(0xFFFCA5A5),
            "Night Soft" to Color(0xFFC7D2FE)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Color Tone Filters", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            IconButton(onClick = { showFilterDialog = false }) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isCurrentlyLandscape) Modifier.weight(1f) else Modifier.heightIn(max = 360.dp))
                .verticalScroll(androidx.compose.foundation.rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            filters.forEach { (f, swatchColor) ->
                val selected = visualFilter == f
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) Color(0x3EFFFFFF) else Color(0x28060A12))
                        .border(
                            if (selected) 1.3.dp else 0.9.dp,
                            if (selected) Color.White else Color.White.copy(alpha = 0.24f),
                            RoundedCornerShape(12.dp)
                        )
                        .clickable {
                            visualFilter = f
                            showFilterDialog = false
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .border(0.8.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(f, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (selected) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.White)
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { showFilterDialog = false }) {
                Text("Close", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }

    // --- MULTI-TRACK AUDIO SELECTOR OVERLAY (Transparent White Glass) ---
    if (showAudioTrackDialog) {
        fun formatTrackLanguageName(rawCode: String?): String {
            val clean = rawCode?.trim()?.lowercase(Locale.US).orEmpty()
            if (clean.isBlank() || clean == "und" || clean == "unk") return "Default"
            return when (clean) {
                "en", "eng" -> "English"
                "hi", "hin" -> "Hindi"
                "es", "spa" -> "Spanish"
                "fr", "fra", "fre" -> "French"
                "de", "deu", "ger" -> "German"
                "ta", "tam" -> "Tamil"
                "te", "tel" -> "Telugu"
                "ml", "mal" -> "Malayalam"
                "kn", "kan" -> "Kannada"
                "bn", "ben" -> "Bengali"
                "mr", "mar" -> "Marathi"
                "pa", "pan" -> "Punjabi"
                "gu", "guj" -> "Gujarati"
                "ur", "urd" -> "Urdu"
                "ja", "jpn" -> "Japanese"
                "ko", "kor" -> "Korean"
                "zh", "zho", "chi" -> "Chinese"
                "ar", "ara" -> "Arabic"
                "ru", "rus" -> "Russian"
                else -> Locale.forLanguageTag(clean).displayLanguage.replaceFirstChar { it.uppercase() }.ifBlank { clean.uppercase(Locale.US) }
            }
        }
        val exoAudioTracks = remember(exoPlayerRef, showAudioTrackDialog) {
            val out = mutableListOf<Triple<Int, androidx.media3.common.Tracks.Group, Pair<Int, String>>>()
            try {
                val groups = exoPlayerRef?.currentTracks?.groups.orEmpty()
                var counter = 0
                for (group in groups) {
                    if (group.type == C.TRACK_TYPE_AUDIO) {
                        for (tIdx in 0 until group.length) {
                            val fmt = group.getTrackFormat(tIdx)
                            val lang = formatTrackLanguageName(fmt.language)
                            val ch = if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                            val lbl = listOfNotNull(
                                fmt.label?.takeIf { it.isNotBlank() } ?: "$lang Audio ${counter + 1}",
                                "($lang${if (ch.isNotEmpty()) ", $ch" else ""})"
                            ).joinToString(" ")
                            out.add(Triple(counter, group, tIdx to lbl))
                            counter++
                        }
                    }
                }
            } catch (_: Exception) {
            }
            out
        }
        val realAudioTracks = remember(mediaPlayerRef, showAudioTrackDialog) {
            try {
                var counter = 0
                mediaPlayerRef?.trackInfo?.mapIndexedNotNull { index, info ->
                    if (info.trackType == android.media.MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) {
                        counter++
                        val lang = formatTrackLanguageName(info.language)
                        index to "$lang Track $counter"
                    } else null
                } ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
        }
        PlayerInlineGlassOverlay(
            visible = true,
            isCurrentlyLandscape = isCurrentlyLandscape,
            onDismiss = { showAudioTrackDialog = false }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Audio Track Switcher", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                IconButton(onClick = { showAudioTrackDialog = false }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isCurrentlyLandscape) Modifier.weight(1f) else Modifier.heightIn(max = 360.dp))
                    .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    isSoftwareFallbackActive -> {
                        Text(
                            text = "Software Frame Mode is active (video frames only). Switch Decoder Engine to Hardware Codec in 3-Dot Pro Tools for multi-audio playback.",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 13.sp
                        )
                    }
                    exoPlayerRef != null -> {
                        if (exoAudioTracks.size <= 1) {
                            val label = exoAudioTracks.firstOrNull()?.third?.second ?: "Track 1: Default Audio"
                            Text(
                                text = "$label — This video contains a single embedded audio stream.",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 13.sp
                            )
                        } else {
                            exoAudioTracks.forEach { (displayIdx, group, trackAndLabel) ->
                                val (trackInGroupIdx, label) = trackAndLabel
                                val isSelectedTrack = group.isTrackSelected(trackInGroupIdx)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isSelectedTrack) Color(0x3EFFFFFF) else Color(0x28060A12))
                                        .border(
                                            if (isSelectedTrack) 1.3.dp else 0.9.dp,
                                            if (isSelectedTrack) Color.White else Color.White.copy(alpha = 0.24f),
                                            RoundedCornerShape(12.dp)
                                        )
                                        .clickable {
                                            try {
                                                exoPlayerRef?.let { exo ->
                                                    val updatedParams = exo.trackSelectionParameters
                                                        .buildUpon()
                                                        .setOverrideForType(
                                                            TrackSelectionOverride(group.mediaTrackGroup, trackInGroupIdx)
                                                        )
                                                        .build()
                                                    exo.trackSelectionParameters = updatedParams
                                                    selectedAudioTrackIndex = displayIdx
                                                    Toast.makeText(context, "Switched to $label", Toast.LENGTH_SHORT).show()
                                                }
                                            } catch (_: Exception) {
                                                Toast.makeText(context, "Audio track could not be switched on this stream", Toast.LENGTH_SHORT).show()
                                            }
                                            showAudioTrackDialog = false
                                        }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                    if (isSelectedTrack) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.White)
                                    }
                                }
                            }
                        }
                    }
                    realAudioTracks.size <= 1 -> {
                        val label = realAudioTracks.firstOrNull()?.second ?: "Track 1: Default Audio"
                        Text(
                            text = "$label — This video contains a single embedded audio stream.",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 13.sp
                        )
                    }
                    else -> {
                        realAudioTracks.forEach { (idx, label) ->
                            val isSelectedTrack = selectedAudioTrackIndex == idx || (selectedAudioTrackIndex == -1 && idx == realAudioTracks.first().first)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelectedTrack) Color(0x3EFFFFFF) else Color(0x28060A12))
                                    .border(
                                        if (isSelectedTrack) 1.3.dp else 0.9.dp,
                                        if (isSelectedTrack) Color.White else Color.White.copy(alpha = 0.24f),
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        try {
                                            mediaPlayerRef?.selectTrack(idx)
                                            selectedAudioTrackIndex = idx
                                            Toast.makeText(context, "Switched to $label", Toast.LENGTH_SHORT).show()
                                        } catch (_: Exception) {
                                            Toast.makeText(context, "Audio track could not be switched on this stream", Toast.LENGTH_SHORT).show()
                                        }
                                        showAudioTrackDialog = false
                                    }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                if (isSelectedTrack) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.White)
                                }
                            }
                        }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showAudioTrackDialog = false }) {
                    Text("Done", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    // --- REAL SUBTITLE (.SRT/.VTT/.ASS + EMBEDDED) PICKER & +/-100MS SYNC DELAY OVERLAY ---
    if (showSubtitleDialog) {
        val exoTextTracks = remember(exoPlayerRef, showSubtitleDialog) {
            val out = mutableListOf<Triple<Int, androidx.media3.common.Tracks.Group, Pair<Int, String>>>()
            try {
                val groups = exoPlayerRef?.currentTracks?.groups.orEmpty()
                var counter = 0
                for (group in groups) {
                    if (group.type == C.TRACK_TYPE_TEXT) {
                        for (tIdx in 0 until group.length) {
                            val fmt = group.getTrackFormat(tIdx)
                            val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }?.uppercase(Locale.US) ?: "Embedded"
                            val lbl = fmt.label?.takeIf { it.isNotBlank() } ?: "Embedded Subtitle ${counter + 1} ($lang)"
                            out.add(Triple(counter, group, tIdx to lbl))
                            counter++
                        }
                    }
                }
            } catch (_: Exception) {
            }
            out
        }
        PlayerInlineGlassOverlay(
            visible = true,
            isCurrentlyLandscape = isCurrentlyLandscape,
            onDismiss = { showSubtitleDialog = false }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Subtitles & Sync Delay", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                IconButton(onClick = { showSubtitleDialog = false }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isCurrentlyLandscape) Modifier.weight(1f) else Modifier.heightIn(max = 380.dp))
                    .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show Subtitles", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Switch(
                        checked = subtitlesEnabled,
                        onCheckedChange = { enabledNow ->
                            subtitlesEnabled = enabledNow
                            try {
                                exoPlayerRef?.let { exo ->
                                    exo.trackSelectionParameters = exo.trackSelectionParameters
                                        .buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !enabledNow)
                                        .build()
                                }
                            } catch (_: Exception) {
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color(0x66FFFFFF),
                            uncheckedThumbColor = Color.White.copy(alpha = 0.72f),
                            uncheckedTrackColor = Color(0x24FFFFFF)
                        )
                    )
                }

                if (exoTextTracks.isNotEmpty()) {
                    Text(
                        text = "Embedded Video Subtitles",
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    exoTextTracks.forEach { (displayIdx, group, trackAndLabel) ->
                        val (trackInGroupIdx, label) = trackAndLabel
                        val isSelected = group.isTrackSelected(trackInGroupIdx) && loadedSubtitleCues.isEmpty()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) Color(0x3EFFFFFF) else Color(0x28060A12))
                                .border(
                                    if (isSelected) 1.3.dp else 0.9.dp,
                                    if (isSelected) Color.White else Color.White.copy(alpha = 0.24f),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    try {
                                        exoPlayerRef?.let { exo ->
                                            exo.trackSelectionParameters = exo.trackSelectionParameters
                                                .buildUpon()
                                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                                .setOverrideForType(
                                                    TrackSelectionOverride(group.mediaTrackGroup, trackInGroupIdx)
                                                )
                                                .build()
                                        }
                                        loadedSubtitleCues = emptyList()
                                        loadedSubtitleFileName = null
                                        selectedEmbeddedTextTrackIndex = displayIdx
                                        subtitlesEnabled = true
                                    } catch (_: Exception) {
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            if (isSelected) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { subtitlePickerLauncher.launch(arrayOf("*/*")) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0x38FFFFFF)),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.72f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Subtitles, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (loadedSubtitleFileName != null) loadedSubtitleFileName!! else "Load .SRT / .VTT / .ASS",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (loadedSubtitleFileName != null) {
                        OutlinedButton(
                            onClick = {
                                loadedSubtitleCues = emptyList()
                                loadedSubtitleFileName = null
                                if (exoTextTracks.isEmpty()) subtitlesEnabled = false
                            },
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f))
                        ) {
                            Text("Clear", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Text(
                    text = "Subtitle Sync Delay: ${if (subtitleSyncOffsetMs >= 0) "+$subtitleSyncOffsetMs" else "$subtitleSyncOffsetMs"} ms",
                    color = Color.White.copy(alpha = 0.90f),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { subtitleSyncOffsetMs -= 100L },
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.42f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("-100ms", color = Color.White)
                    }
                    OutlinedButton(
                        onClick = { subtitleSyncOffsetMs = 0L },
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.65f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Reset", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { subtitleSyncOffsetMs += 100L },
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.42f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("+100ms", color = Color.White)
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showSubtitleDialog = false }) {
                    Text("Done", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    // --- ENLARGED PLAYBACK SPEED SELECTOR OVERLAY (0.25x – 8.0x, Pure White Glass) ---
    if (showSpeedDialog) {
        val speedOptions = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f, 4.0f, 6.0f, 8.0f)
        PlayerInlineGlassOverlay(
            visible = true,
            isCurrentlyLandscape = isCurrentlyLandscape,
            onDismiss = { showSpeedDialog = false }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Speed,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Video Speed Control", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x2EFFFFFF))
                            .border(1.1.dp, Color.White.copy(alpha = 0.78f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.2fx", playbackSpeed),
                            color = Color.White,
                            fontWeight = FontWeight.Black,
                            fontSize = 16.sp
                        )
                    }
                    IconButton(onClick = { showSpeedDialog = false }) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isCurrentlyLandscape) Modifier.weight(1f) else Modifier.heightIn(max = 400.dp))
                    .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LinearSpeedPrecisionHeader(
                    speed = playbackSpeed,
                    themeAccent = Color.White,
                    pureWhiteGlass = true
                )

                Text(
                    text = "Tip: Double-tap & hold or long-press video & slide Left/Right for instant 0.25x – 8.0x speed!",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            val next = (Math.round((playbackSpeed - 0.25f) * 20f) / 20f).coerceIn(0.25f, 8.0f)
                            baseUserSpeed = next
                            playbackSpeed = next
                            applyHardwarePlaybackSpeed(mediaPlayerRef, next)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0x28FFFFFF)),
                        border = BorderStroke(0.9.dp, Color.White.copy(alpha = 0.36f)),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Text("− 0.25x", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            baseUserSpeed = 1.0f
                            playbackSpeed = 1.0f
                            applyHardwarePlaybackSpeed(mediaPlayerRef, 1.0f)
                        },
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.height(44.dp)
                    ) {
                        Text("1.0x Normal", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, maxLines = 1)
                    }

                    Button(
                        onClick = {
                            val next = (Math.round((playbackSpeed + 0.25f) * 20f) / 20f).coerceIn(0.25f, 8.0f)
                            baseUserSpeed = next
                            playbackSpeed = next
                            applyHardwarePlaybackSpeed(mediaPlayerRef, next)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0x3EFFFFFF)),
                        border = BorderStroke(1.dp, Color.White),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Text("+ 0.25x", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, maxLines = 1)
                    }
                }

                Slider(
                    value = playbackSpeed.coerceIn(0.25f, 8.0f),
                    onValueChange = { newSp ->
                        val rounded = (Math.round(newSp * 20f) / 20f).coerceIn(0.25f, 8.0f)
                        baseUserSpeed = rounded
                        playbackSpeed = rounded
                        applyHardwarePlaybackSpeed(mediaPlayerRef, rounded)
                    },
                    valueRange = 0.25f..8.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color(0x38FFFFFF)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                for (row in speedOptions.chunked(4)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { sp ->
                            val isSelected = kotlin.math.abs(playbackSpeed - sp) < 0.04f
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) Color(0x48FFFFFF) else Color(0x18FFFFFF))
                                    .border(
                                        if (isSelected) 1.4.dp else 0.9.dp,
                                        if (isSelected) Color.White else Color.White.copy(alpha = 0.28f),
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        baseUserSpeed = sp
                                        playbackSpeed = sp
                                        applyHardwarePlaybackSpeed(mediaPlayerRef, sp)
                                        gestureOverlayText = "${sp}x Speed"
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${sp}x",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.5.sp
                                )
                            }
                        }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showSpeedDialog = false }) {
                    Text("Done", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                }
            }
        }
    }

    // --- REAL MEDIA METADATA & CODEC INSPECTOR OVERLAY ---
    if (showMediaInfoDialog) {
        val sizeMb = remember(videoPath) {
            try {
                when {
                    videoPath.startsWith("content://") -> {
                        var queriedSize = -1L
                        context.contentResolver.query(
                            Uri.parse(videoPath),
                            arrayOf(android.provider.OpenableColumns.SIZE),
                            null,
                            null,
                            null
                        )?.use { cursor ->
                            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                            if (idx >= 0 && cursor.moveToFirst()) {
                                queriedSize = cursor.getLong(idx)
                            }
                        }
                        if (queriedSize > 0L) {
                            String.format(Locale.US, "%.2f MB", queriedSize / (1024.0 * 1024.0))
                        } else {
                            "Content URI"
                        }
                    }
                    isNetworkStream -> "Live Stream"
                    else -> {
                        val f = File(videoPath)
                        if (f.exists()) String.format(Locale.US, "%.2f MB", f.length() / (1024.0 * 1024.0)) else "Unknown"
                    }
                }
            } catch (_: Exception) {
                "Unknown"
            }
        }
        PlayerInlineGlassOverlay(
            visible = true,
            isCurrentlyLandscape = isCurrentlyLandscape,
            onDismiss = { showMediaInfoDialog = false }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Hardware Codec & File Info", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                IconButton(onClick = { showMediaInfoDialog = false }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isCurrentlyLandscape) Modifier.weight(1f) else Modifier.heightIn(max = 360.dp))
                    .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text("Title: $displayTitle", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Text("Resolution: ${nativeVideoWidth} × ${nativeVideoHeight}", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                Text("Video Codec: $realVideoCodecLabel", color = Color.White, fontSize = 12.sp)
                Text("Audio Codec: $realAudioCodecLabel", color = Color.White, fontSize = 12.sp)
                Text("Duration: ${formatVideoTime(totalDurationMs)}", color = Color.White.copy(alpha = 0.90f), fontSize = 12.sp)
                Text("File Size: $sizeMb", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                Text("Aspect / Zoom: $aspectRatioMode (${(zoomScale * 100).toInt()}%)", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                Text("Volume / Brightness: $volumePercent% • $brightnessPercent%", color = Color.White.copy(alpha = 0.90f), fontSize = 12.sp)
                Text("Source: $videoPath", color = Color.White.copy(alpha = 0.68f), fontSize = 10.5.sp)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showMediaInfoDialog = false }) {
                    Text("Done", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    // --- VIDEO PLAYING QUEUE OVERLAY (Transparent White Glass + Clean Background) ---
    if (showQueueDialog && allVideos.isNotEmpty()) {
        val queueListState = rememberLazyListState()
        val currentQueueIdx = remember(allVideos, videoPath) {
            allVideos.indexOfFirst { it.path == videoPath }.coerceAtLeast(0)
        }
        LaunchedEffect(showQueueDialog, currentQueueIdx) {
            if (showQueueDialog && currentQueueIdx > 0) {
                try {
                    queueListState.scrollToItem((currentQueueIdx - 1).coerceAtLeast(0))
                } catch (_: Throwable) {
                }
            }
        }
        PlayerInlineGlassOverlay(
            visible = true,
            isCurrentlyLandscape = isCurrentlyLandscape,
            onDismiss = { showQueueDialog = false }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Playing Queue (${allVideos.size})",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.5.sp
                    )
                }
                IconButton(onClick = { showQueueDialog = false }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Queue",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            LazyColumn(
                state = queueListState,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isCurrentlyLandscape) Modifier.weight(1f) else Modifier.heightIn(max = 310.dp)),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                itemsIndexed(allVideos, key = { idx, item -> "${item.id}_$idx" }) { _, item ->
                    val isCurrent = item.path == videoPath
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (isCurrent) Color(0x3EFFFFFF) else Color(0x28060A12))
                            .border(
                                if (isCurrent) 1.2.dp else 0.8.dp,
                                if (isCurrent) Color.White else Color.White.copy(alpha = 0.24f),
                                RoundedCornerShape(9.dp)
                            )
                            .clickable {
                                showQueueDialog = false
                                if (item.path == videoPath) {
                                    seekVideoToMs(0L)
                                    startVideoPlayback()
                                } else {
                                    onSelectVideo(item)
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 40.dp, height = 26.dp)
                                .clip(RoundedCornerShape(5.dp))
                        ) {
                            GuaranteedVideoThumbnail(
                                video = item,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (isCurrent) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color(0x66000000)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Now Playing",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(7.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.cleanTitle,
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isCurrent) "Now Playing • ${item.folderName}" else item.folderName,
                                color = if (isCurrent) Color.White.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.65f),
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = item.formattedDuration,
                            color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.82f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showQueueDialog = false }) {
                    Text("Close", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        }
    }
}

/**
 * Custom Hardware-Accelerated [android.view.TextureView] that supports:
 * - Instant Mirror Flip (`scaleX = -1f`) across all Android OEMs (impossible on SurfaceView)
 * - Live Frame Snapshot capture (`bitmap`) even for HLS / HTTPS streams
 * - Android 12+ hardware `RenderEffect` ColorMatrix visual grading
 * - Exact [onMeasure] aspect ratios across Original Fit, Full Screen, Zoom Crop, 16:9, 21:9, and 4:3.
 */
private fun measureStudioVideoDimensions(
    parentWidth: Int,
    parentHeight: Int,
    videoW: Int,
    videoH: Int,
    aspectMode: String,
    pinchScale: Float
): Pair<Int, Int> {
    var measuredW = parentWidth
    var measuredH = parentHeight

    when (aspectMode) {
        "Full Screen" -> {
            measuredW = parentWidth
            measuredH = parentHeight
        }
        "Zoom Crop" -> {
            val videoRatio = videoW.toFloat() / videoH.toFloat().coerceAtLeast(1f)
            val screenRatio = parentWidth.toFloat() / parentHeight.toFloat().coerceAtLeast(1f)
            if (videoRatio > screenRatio) {
                measuredH = parentHeight
                measuredW = (parentHeight * videoRatio).toInt()
            } else {
                measuredW = parentWidth
                measuredH = (parentWidth / videoRatio).toInt()
            }
        }
        "Original Fit" -> {
            val videoRatio = videoW.toFloat() / videoH.toFloat().coerceAtLeast(1f)
            val screenRatio = parentWidth.toFloat() / parentHeight.toFloat().coerceAtLeast(1f)
            if (videoRatio > screenRatio) {
                measuredW = parentWidth
                measuredH = (parentWidth / videoRatio).toInt()
            } else {
                measuredH = parentHeight
                measuredW = (parentHeight * videoRatio).toInt()
            }
        }
        "Stretch 16:9" -> {
            val targetRatio = 16f / 9f
            val screenRatio = parentWidth.toFloat() / parentHeight.toFloat().coerceAtLeast(1f)
            if (screenRatio > targetRatio) {
                measuredH = parentHeight
                measuredW = (parentHeight * targetRatio).toInt()
            } else {
                measuredW = parentWidth
                measuredH = (parentWidth / targetRatio).toInt()
            }
        }
        "Cinema 21:9" -> {
            val targetRatio = 21f / 9f
            measuredW = parentWidth
            measuredH = (parentWidth / targetRatio).toInt().coerceAtMost(parentHeight)
        }
        "Classic 4:3" -> {
            val targetRatio = 4f / 3f
            val screenRatio = parentWidth.toFloat() / parentHeight.toFloat().coerceAtLeast(1f)
            if (screenRatio > targetRatio) {
                measuredH = parentHeight
                measuredW = (parentHeight * targetRatio).toInt()
            } else {
                measuredW = parentWidth
                measuredH = (parentWidth / targetRatio).toInt()
            }
        }
    }

    val finalW = (measuredW * pinchScale).toInt().coerceAtLeast(100)
    val finalH = (measuredH * pinchScale).toInt().coerceAtLeast(100)
    return finalW to finalH
}

/**
 * Zero-Copy Display-Overlay [android.view.SurfaceView] for 8K UHD, 4K60, 2K, 1080p, 720p, and 480p.
 * Bypasses GPU GL-texture blitting so high-bitrate HEVC/AV1/H.265/H.264 frames render directly via Hardware Composer.
 */
private class FullScreenStudioSurfaceView(context: Context) : android.view.SurfaceView(context),
    android.view.SurfaceHolder.Callback {
    private var videoW: Int = 1920
    private var videoH: Int = 1080
    private var aspectMode: String = "Original Fit"
    private var pinchScale: Float = 1.0f
    private var lastOrientationSignature: Int = 0
    private var containerBoundsW: Int = 0
    private var containerBoundsH: Int = 0
    private var isHolderReady: Boolean = false
    private val pendingCallbacks = mutableListOf<(android.view.Surface) -> Unit>()

    init {
        holder.addCallback(this)
    }

    fun whenSurfaceReady(block: (android.view.Surface) -> Unit) {
        val surface = holder?.surface
        if (isHolderReady && surface != null && surface.isValid) {
            block(surface)
        } else {
            pendingCallbacks.add(block)
        }
    }

    override fun surfaceCreated(holder: android.view.SurfaceHolder) {
        isHolderReady = true
        runCatching { holder.setSizeFromLayout() }
        val surface = holder.surface
        if (surface != null && surface.isValid) {
            val callbacks = pendingCallbacks.toList()
            pendingCallbacks.clear()
            callbacks.forEach { it(surface) }
        }
    }

    override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) {
        isHolderReady = true
    }

    override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
        isHolderReady = false
    }

    fun onParentBoundsChanged(parentW: Int, parentH: Int) {
        if (parentW <= 0 || parentH <= 0) return
        if (containerBoundsW != parentW || containerBoundsH != parentH) {
            containerBoundsW = parentW
            containerBoundsH = parentH
            requestLayout()
            invalidate()
        }
    }

    fun updateVideoGeometry(
        w: Int,
        h: Int,
        mode: String,
        scale: Float,
        orientationSignature: Int = lastOrientationSignature
    ) {
        val validW = if (w > 0) w else 1920
        val validH = if (h > 0) h else 1080
        val clampedScale = scale.coerceIn(0.5f, 6.0f)
        val orientationChanged = orientationSignature != lastOrientationSignature
        if (videoW != validW || videoH != validH || aspectMode != mode || pinchScale != clampedScale || orientationChanged) {
            videoW = validW
            videoH = validH
            aspectMode = mode
            pinchScale = clampedScale
            lastOrientationSignature = orientationSignature
            requestLayout()
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val specW = MeasureSpec.getSize(widthMeasureSpec)
        val specH = MeasureSpec.getSize(heightMeasureSpec)
        val parentWidth = (if (specW > 0) specW else containerBoundsW).coerceAtLeast(1)
        val parentHeight = (if (specH > 0) specH else containerBoundsH).coerceAtLeast(1)
        val (finalW, finalH) = measureStudioVideoDimensions(
            parentWidth = parentWidth,
            parentHeight = parentHeight,
            videoW = videoW,
            videoH = videoH,
            aspectMode = aspectMode,
            pinchScale = pinchScale
        )
        setMeasuredDimension(finalW, finalH)
    }
}

/**
 * Custom Hardware-Accelerated [android.view.TextureView] that supports:
 * - Instant Mirror Flip (`scaleX = -1f`) across all Android OEMs (impossible on SurfaceView)
 * - Live Frame Snapshot capture (`bitmap`) even for HLS / HTTPS streams
 * - Android 12+ hardware `RenderEffect` ColorMatrix visual grading
 * - Exact [onMeasure] aspect ratios across Original Fit, Full Screen, Zoom Crop, 16:9, 21:9, and 4:3.
 */
private class FullScreenStudioVideoView(context: Context) : android.view.TextureView(context),
    android.view.TextureView.SurfaceTextureListener {
    private var videoW: Int = 1920
    private var videoH: Int = 1080
    private var aspectMode: String = "Original Fit"
    private var pinchScale: Float = 1.0f
    private var lastOrientationSignature: Int = 0
    private var containerBoundsW: Int = 0
    private var containerBoundsH: Int = 0
    private var managedSurface: android.view.Surface? = null
    private val pendingSurfaceCallbacks = mutableListOf<(android.view.Surface) -> Unit>()

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun whenSurfaceReady(block: (android.view.Surface) -> Unit) {
        val existingSurface = managedSurface
        if (existingSurface != null && existingSurface.isValid) {
            block(existingSurface)
        } else {
            val st = surfaceTexture
            if (st != null) {
                val created = android.view.Surface(st)
                managedSurface = created
                block(created)
            } else {
                pendingSurfaceCallbacks.add(block)
            }
        }
    }

    fun applyBufferCap(vw: Int, vh: Int) {
        try {
            val st = surfaceTexture ?: return
            // Allow up to 4K (3840) on TextureView when GPU supports it instead of crunching down to 1920
            val maxDim = 3840
            if (vw > maxDim || vh > maxDim) {
                val ratio = minOf(maxDim.toFloat() / vw.coerceAtLeast(1), maxDim.toFloat() / vh.coerceAtLeast(1))
                val safeW = ((vw * ratio).toInt() / 2) * 2
                val safeH = ((vh * ratio).toInt() / 2) * 2
                if (safeW >= 320 && safeH >= 180) {
                    st.setDefaultBufferSize(safeW, safeH)
                }
            }
        } catch (_: Exception) {
        }
    }

    override fun onSurfaceTextureAvailable(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
        try {
            managedSurface?.release()
        } catch (_: Exception) {
        }
        val newSurface = android.view.Surface(surface)
        managedSurface = newSurface
        val callbacks = pendingSurfaceCallbacks.toList()
        pendingSurfaceCallbacks.clear()
        callbacks.forEach { it(newSurface) }
    }

    override fun onSurfaceTextureSizeChanged(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
    }

    override fun onSurfaceTextureDestroyed(surface: android.graphics.SurfaceTexture): Boolean {
        try {
            managedSurface?.release()
        } catch (_: Exception) {
        }
        managedSurface = null
        return true
    }

    override fun onSurfaceTextureUpdated(surface: android.graphics.SurfaceTexture) {
    }

    fun onParentBoundsChanged(parentW: Int, parentH: Int) {
        if (parentW <= 0 || parentH <= 0) return
        if (containerBoundsW != parentW || containerBoundsH != parentH) {
            containerBoundsW = parentW
            containerBoundsH = parentH
            requestLayout()
            invalidate()
        }
    }

    fun updateVideoGeometry(
        w: Int,
        h: Int,
        mode: String,
        scale: Float,
        orientationSignature: Int = lastOrientationSignature
    ) {
        val validW = if (w > 0) w else 1920
        val validH = if (h > 0) h else 1080
        val clampedScale = scale.coerceIn(0.5f, 6.0f)
        val orientationChanged = orientationSignature != lastOrientationSignature
        if (videoW != validW || videoH != validH || aspectMode != mode || pinchScale != clampedScale || orientationChanged) {
            videoW = validW
            videoH = validH
            aspectMode = mode
            pinchScale = clampedScale
            lastOrientationSignature = orientationSignature
            requestLayout()
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val specW = MeasureSpec.getSize(widthMeasureSpec)
        val specH = MeasureSpec.getSize(heightMeasureSpec)
        val parentWidth = (if (specW > 0) specW else containerBoundsW).coerceAtLeast(1)
        val parentHeight = (if (specH > 0) specH else containerBoundsH).coerceAtLeast(1)
        val (finalW, finalH) = measureStudioVideoDimensions(
            parentWidth = parentWidth,
            parentHeight = parentHeight,
            videoW = videoW,
            videoH = videoH,
            aspectMode = aspectMode,
            pinchScale = pinchScale
        )
        setMeasuredDimension(finalW, finalH)
    }
}

@Composable
private fun PlayerInlineGlassOverlay(
    visible: Boolean,
    isCurrentlyLandscape: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    androidx.activity.compose.BackHandler(enabled = visible) {
        onDismiss()
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.fillMaxSize()
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        ) {
            val isCompactOverlayHeight = maxHeight < 520.dp
            val portraitTopPad = if (isCompactOverlayHeight) 10.dp else 44.dp
            val portraitBottomPad = if (isCompactOverlayHeight) 28.dp else 84.dp
            val landscapeTopPad = if (maxHeight < 420.dp) 6.dp else 10.dp
            val landscapeBottomPad = if (maxHeight < 420.dp) 22.dp else 30.dp

            val panelShape = if (isCurrentlyLandscape) {
                RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp, topEnd = 0.dp, bottomEnd = 0.dp)
            } else {
                RoundedCornerShape(18.dp)
            }
            Box(
                modifier = Modifier
                    .animateEnterExit(
                        enter = if (isCurrentlyLandscape) {
                            slideInHorizontally(initialOffsetX = { it }) + fadeIn()
                        } else {
                            fadeIn() + scaleIn(initialScale = 0.94f)
                        },
                        exit = if (isCurrentlyLandscape) {
                            slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
                        } else {
                            fadeOut() + scaleOut(targetScale = 0.94f)
                        }
                    )
                    .then(
                        if (isCurrentlyLandscape) {
                            Modifier
                                .align(Alignment.TopEnd)
                                .fillMaxHeight()
                                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .padding(top = landscapeTopPad, bottom = landscapeBottomPad)
                        } else {
                            Modifier
                                .align(Alignment.TopCenter)
                                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = portraitTopPad,
                                    bottom = portraitBottomPad
                                )
                        }
                    )
            ) {
                Surface(
                    modifier = (if (isCurrentlyLandscape) {
                        Modifier
                            .widthIn(min = 280.dp, max = 345.dp)
                            .fillMaxHeight()
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .widthIn(max = 395.dp)
                    }).clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                    shape = panelShape,
                    color = if (SimpleModeUiState.isEnabled) SimpleModeUiState.surfaceColor().copy(alpha = 0.96f) else Color(0x52060A12),
                    border = BorderStroke(
                        1.dp,
                        if (SimpleModeUiState.isEnabled) SimpleModeUiState.dividerColor() else Color.White.copy(alpha = 0.52f)
                    ),
                    shadowElevation = 0.dp
                ) {
                    Column(
                        modifier = Modifier.padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        content = content
                    )
                }
            }
        }
    }
}

@Composable
private fun ProPillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isActive: Boolean = false,
    onClick: () -> Unit
) {
    LiquidGlassBox(
        cornerRadius = 20.dp,
        tintColor = Color.White,
        glassAlpha = if (isActive) 0.34f else 0.18f,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun CinemaHudCircleButton(
    icon: ImageVector,
    contentDescription: String,
    hitSize: androidx.compose.ui.unit.Dp,
    visualSize: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    accentColor: Color = Color.White,
    borderWidth: androidx.compose.ui.unit.Dp = 1.dp,
    emphasized: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .size(hitSize.coerceAtLeast(48.dp))
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val isSimpleHud = SimpleModeUiState.isEnabled
        val resolvedActiveAccent = if (isSimpleHud) SimpleModeUiState.accentColor() else accentColor
        Box(
            modifier = Modifier
                .size(visualSize)
                .clip(CircleShape)
                .background(
                    when {
                        active -> resolvedActiveAccent.copy(alpha = if (isSimpleHud) 0.24f else 0.34f)
                        isSimpleHud -> SimpleModeUiState.surfaceColor().copy(alpha = 0.92f)
                        emphasized -> Color(0x46060A12)
                        else -> Color(0x38060A12)
                    }
                )
                .border(
                    borderWidth,
                    when {
                        active -> if (isSimpleHud) resolvedActiveAccent else Color.White
                        isSimpleHud -> SimpleModeUiState.dividerColor()
                        emphasized -> Color.White.copy(alpha = 0.62f)
                        else -> Color.White.copy(alpha = 0.38f)
                    },
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun CinemaSeekBar(
    progressFraction: Float,
    bufferedFraction: Float,
    isDragging: Boolean,
    onSeekFractionChange: (Float) -> Unit,
    onSeekCommit: () -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val frac = (offset.x / w).coerceIn(0f, 1f)
                    onSeekFractionChange(frac)
                    onSeekCommit()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        onSeekFractionChange((offset.x / w).coerceIn(0f, 1f))
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        onSeekFractionChange((change.position.x / w).coerceIn(0f, 1f))
                    },
                    onDragEnd = { onSeekCommit() },
                    onDragCancel = { onSeekCommit() }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val barHeight = if (isDragging) 5.dp else 3.5.dp
        val thumbSize = if (isDragging) 18.dp else 13.dp
        val trackWidth = maxWidth - thumbSize

        // Background track
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .clip(RoundedCornerShape(50))
                .background(Color(0x45FFFFFF))
        )

        // Buffered track
        if (bufferedFraction > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(bufferedFraction.coerceIn(0f, 1f))
                    .height(barHeight)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x70FFFFFF))
            )
        }

        val isSimpleSeek = SimpleModeUiState.isEnabled
        val seekAccent = if (isSimpleSeek) SimpleModeUiState.accentColor() else Color.White

        // Active crisp progress line
        Box(
            modifier = Modifier
                .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                .height(barHeight)
                .clip(RoundedCornerShape(50))
                .background(seekAccent)
        )

        // Glowing circular thumb
        Box(
            modifier = Modifier
                .offset(x = (trackWidth * progressFraction.coerceIn(0f, 1f)).coerceAtLeast(0.dp))
                .size(thumbSize)
                .clip(CircleShape)
                .background(seekAccent)
                .border(1.5.dp, Color(0x66000000), CircleShape)
        )
    }
}

@Composable
private fun ProToolButton(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color = Color.White,
    isActive: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isSimpleTool = SimpleModeUiState.isEnabled
    val resolvedAccent = if (isSimpleTool) SimpleModeUiState.accentColor() else accentColor
    val cardBg = when {
        isActive && isSimpleTool -> resolvedAccent.copy(alpha = 0.16f)
        isActive -> accentColor.copy(alpha = 0.24f)
        isSimpleTool -> SimpleModeUiState.elevatedSurfaceColor()
        else -> Color(0x2A060A12)
    }
    val cardBorder = when {
        isActive && isSimpleTool -> resolvedAccent.copy(alpha = 0.72f)
        isActive -> accentColor.copy(alpha = 0.92f)
        isSimpleTool -> SimpleModeUiState.dividerColor()
        else -> accentColor.copy(alpha = 0.34f)
    }
    val iconTint = if (isSimpleTool) {
        if (isActive) resolvedAccent else SimpleModeUiState.secondaryTextColor()
    } else {
        accentColor
    }
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(cardBg)
            .border(
                if (isActive) 1.2.dp else 0.9.dp,
                cardBorder,
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(23.dp)
                .clip(CircleShape)
                .background(if (isActive) iconTint.copy(alpha = 0.28f) else iconTint.copy(alpha = 0.14f))
                .border(0.9.dp, if (isActive) iconTint else iconTint.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = iconTint,
                modifier = Modifier.size(13.dp)
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = if (isActive) Color.White else if (isSimpleTool) SimpleModeUiState.secondaryTextColor() else Color.White.copy(alpha = 0.78f),
                fontSize = 9.sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatVideoTime(ms: Long): String {
    val totalSecs = (ms / 1000).coerceAtLeast(0L)
    val hrs = totalSecs / 3600
    val mins = (totalSecs % 3600) / 60
    val secs = totalSecs % 60
    return if (hrs > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}

/**
 * Probes the actual downloaded playable duration (in ms) of a partial / incomplete video file
 * directly from its kernel FileDescriptor using MediaExtractor packet inspection.
 * Works even when only 1 second of a video has been downloaded or when container headers report the full movie length.
 */
private fun probePlayableDurationFromFd(context: Context, videoPath: String): Long {
    val extractor = android.media.MediaExtractor()
    var pfd: android.os.ParcelFileDescriptor? = null
    return try {
        var fileBytes = 0L
        if (videoPath.startsWith("content://")) {
            pfd = context.contentResolver.openFileDescriptor(Uri.parse(videoPath), "r")
            if (pfd != null) {
                extractor.setDataSource(pfd.fileDescriptor)
            } else {
                return 0L
            }
        } else {
            val file = File(videoPath)
            if (!file.exists() || file.length() < 512L) return 0L
            fileBytes = file.length()
            pfd = android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            extractor.setDataSource(pfd.fileDescriptor, 0L, fileBytes)
        }

        var selectedTrack = -1
        var headerDurationUs = 0L
        val trackCount = extractor.trackCount
        for (i in 0 until trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("video/", ignoreCase = true)) {
                selectedTrack = i
                if (format.containsKey(android.media.MediaFormat.KEY_DURATION)) {
                    headerDurationUs = format.getLong(android.media.MediaFormat.KEY_DURATION)
                }
                break
            } else if (selectedTrack < 0 && mime.startsWith("audio/", ignoreCase = true)) {
                selectedTrack = i
                if (format.containsKey(android.media.MediaFormat.KEY_DURATION)) {
                    headerDurationUs = format.getLong(android.media.MediaFormat.KEY_DURATION)
                }
            }
        }

        if (selectedTrack < 0) return 0L
        extractor.selectTrack(selectedTrack)

        // Step packets from current position or seek near the end of available sync frames
        var maxSampleUs = 0L
        if (headerDurationUs > 0L) {
            // Seek to header duration; for a truncated file, MediaExtractor clamps to the last available sync sample on disk
            extractor.seekTo(headerDurationUs, android.media.MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val syncTime = extractor.sampleTime
            if (syncTime > 0L) {
                maxSampleUs = syncTime
            } else {
                extractor.seekTo(0L, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }
        }

        var steps = 0
        while (steps < 2500) {
            val st = extractor.sampleTime
            if (st > maxSampleUs) {
                maxSampleUs = st
            }
            if (!extractor.advance()) break
            steps++
        }

        val probedMs = (maxSampleUs / 1000L)
        when {
            probedMs >= 1000L -> probedMs
            maxSampleUs > 0L -> 1000L // At least 1 second playable if valid packets exist
            headerDurationUs >= 1_000_000L -> (headerDurationUs / 1000L)
            fileBytes >= 1024L -> 1000L
            else -> 0L
        }
    } catch (_: Throwable) {
        0L
    } finally {
        try {
            extractor.release()
        } catch (_: Throwable) {
        }
        try {
            pfd?.close()
        } catch (_: Throwable) {
        }
    }
}



