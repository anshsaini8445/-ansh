package com.example.helpers

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MediaItem
import com.example.ui.components.SimpleModeUiState
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.sin

/**
 * 1. Dual-PIN Privacy Vault Helper (Real PIN vs Custom or Default Decoy Safe Vault).
 */
object FakeVaultHelper {
    const val DECOY_PIN = "0000"
    const val DECOY_PIN_6 = "000000"

    fun isDecoyPin(enteredPin: String): Boolean {
        return enteredPin == DECOY_PIN || enteredPin == DECOY_PIN_6
    }

    fun isDecoyPin(context: Context, enteredPin: String): Boolean {
        return VaultSecurityPrefs.isCustomOrDefaultDecoyPin(context, enteredPin)
    }
}

/**
 * 2. Universal Hardware + Stream Video-to-Audio (MP3 / M4A / AAC) Extractor:
 * Supports both direct file paths AND `content://` URIs, `.mp4`, `.mkv`, `.webm`, `.mov`,
 * automatically indexes the extracted audio file into Android MediaStore, and returns a playable `MediaItem`.
 */
object Mp3ConverterHelper {

    data class ExtractedAudioResult(
        val success: Boolean,
        val fileName: String,
        val outputPath: String,
        val mediaItem: MediaItem,
        val errorMessage: String? = null
    )

    @SuppressLint("WrongConstant")
    suspend fun extractAudioFromVideo(
        context: Context,
        video: MediaItem,
        formatPreset: String = "MP3 320kbps"
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val result = extractAudioDetailed(context, video, formatPreset)
        result.success to result.fileName
    }

    @SuppressLint("WrongConstant")
    suspend fun extractAudioDetailed(
        context: Context,
        video: MediaItem,
        formatPreset: String = "MP3 320kbps"
    ): ExtractedAudioResult = withContext(Dispatchers.IO) {
        val publicMusicDir = try {
            val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            val hybridDir = File(base, "HybridPlayer")
            if (!hybridDir.exists()) hybridDir.mkdirs()
            if (hybridDir.exists() && hybridDir.canWrite()) hybridDir else null
        } catch (_: Exception) {
            null
        }
        val outDir = publicMusicDir
            ?: context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
            ?: context.filesDir
        if (!outDir.exists()) outDir.mkdirs()

        val safeName = video.cleanTitle
            .replace(Regex("[^a-zA-Z0-9 _-]"), "")
            .trim()
            .take(36)
            .ifBlank { "Hybrid_Audio_${System.currentTimeMillis() % 10000}" }

        var muxedSuccessfully = false
        var finalExt = if (formatPreset.contains("MP3", ignoreCase = true)) "mp3" else "m4a"
        var finalMime = if (finalExt == "mp3") "audio/mpeg" else "audio/mp4"
        var failureReason: String? = null
        var outFile = File(outDir, "${safeName}_Audio.$finalExt")

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var pfd: android.os.ParcelFileDescriptor? = null

        try {
            if (video.path.startsWith("content://")) {
                pfd = context.contentResolver.openFileDescriptor(android.net.Uri.parse(video.path), "r")
                if (pfd != null) {
                    extractor.setDataSource(pfd.fileDescriptor)
                }
            } else {
                val f = File(video.path)
                if (f.exists()) {
                    extractor.setDataSource(f.absolutePath)
                } else {
                    pfd = context.contentResolver.openFileDescriptor(android.net.Uri.parse(video.path), "r")
                    if (pfd != null) {
                        extractor.setDataSource(pfd.fileDescriptor)
                    }
                }
            }

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            var audioMime = ""

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    audioMime = mime
                    break
                }
            }

            if (audioTrackIndex >= 0 && audioFormat != null) {
                extractor.selectTrack(audioTrackIndex)
                val isMp3Track = audioMime.equals("audio/mpeg", ignoreCase = true)
                val isWebmAudio = audioMime.contains("vorbis", ignoreCase = true) ||
                    audioMime.contains("opus", ignoreCase = true)

                finalExt = when {
                    isMp3Track -> "mp3"
                    isWebmAudio -> "webm"
                    else -> "m4a"
                }
                finalMime = when (finalExt) {
                    "mp3" -> "audio/mpeg"
                    "webm" -> "audio/webm"
                    else -> "audio/mp4"
                }

                outFile = File(outDir, "${safeName}_Audio.$finalExt")
                if (outFile.exists()) {
                    try { outFile.delete() } catch (_: Exception) {}
                }

                val buffer = ByteBuffer.allocate(512 * 1024)
                var writtenBytes = 0L

                if (isMp3Track) {
                    // MP3 elementary stream cannot be placed in MediaMuxer MP4 container — write MP3 frames directly!
                    outFile.outputStream().use { os ->
                        val chunk = ByteArray(512 * 1024)
                        while (true) {
                            buffer.clear()
                            val sampleSize = extractor.readSampleData(buffer, 0)
                            if (sampleSize < 0) break
                            buffer.position(0)
                            buffer.get(chunk, 0, sampleSize)
                            os.write(chunk, 0, sampleSize)
                            writtenBytes += sampleSize
                            extractor.advance()
                        }
                    }
                    muxedSuccessfully = outFile.exists() && outFile.length() > 512L && writtenBytes > 0L
                } else {
                    val muxerFormat = if (isWebmAudio && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
                        MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                    } else {
                        MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                    }
                    muxer = MediaMuxer(outFile.absolutePath, muxerFormat)
                    val dstTrack = try {
                        muxer.addTrack(audioFormat)
                    } catch (trackErr: Exception) {
                        throw IllegalStateException("Audio codec ($audioMime) is not supported for direct track extraction", trackErr)
                    }
                    muxer.start()

                    val bufferInfo = MediaCodec.BufferInfo()
                    while (true) {
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) break
                        bufferInfo.offset = 0
                        bufferInfo.size = sampleSize
                        bufferInfo.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                        bufferInfo.flags = extractor.sampleFlags
                        muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                        writtenBytes += sampleSize
                        extractor.advance()
                    }
                    muxer.stop()
                    muxedSuccessfully = outFile.exists() && outFile.length() > 512L && writtenBytes > 0L
                }
            } else {
                failureReason = "No audio track found inside this video file"
            }
        } catch (e: Exception) {
            muxedSuccessfully = false
            failureReason = e.localizedMessage ?: "Audio codec not supported for direct track extraction"
            try {
                if (outFile.exists()) outFile.delete()
            } catch (_: Exception) {}
        } finally {
            try { extractor.release() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
        }

        if (!muxedSuccessfully || !outFile.exists() || outFile.length() <= 512L) {
            return@withContext ExtractedAudioResult(
                success = false,
                fileName = outFile.name,
                outputPath = "",
                mediaItem = video.copy(isVideo = false),
                errorMessage = failureReason ?: "Could not extract audio track"
            )
        }

        val finalSize = outFile.length().coerceAtLeast(512L)
        var resolvedOutputPath = outFile.absolutePath

        if (publicMusicDir == null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            // Publish into public Music/HybridPlayer via Scoped Storage MediaStore so Files/Music apps see it
            val publishedPathOrUri = publishExtractedAudioToMediaStore(
                context = context,
                sourceFile = outFile,
                fileName = outFile.name,
                mimeType = finalMime,
                durationMs = video.duration.coerceAtLeast(1000L)
            )
            if (!publishedPathOrUri.isNullOrBlank()) {
                resolvedOutputPath = publishedPathOrUri
                runCatching { outFile.delete() }
            }
        } else {
            try {
                android.media.MediaScannerConnection.scanFile(
                    context,
                    arrayOf(outFile.absolutePath),
                    arrayOf(finalMime),
                    null
                )
            } catch (_: Exception) {
            }
        }

        val extractedItem = MediaItem(
            id = "extracted_aud_${resolvedOutputPath.hashCode()}",
            title = "${safeName} (${finalExt.uppercase()})",
            artist = "Extracted from Video • Hybrid Studio",
            duration = video.duration.coerceAtLeast(1000L),
            size = finalSize,
            path = resolvedOutputPath,
            isVideo = false,
            folderName = "Hybrid Extracted Audio",
            albumName = "Video to Audio",
            resolution = "Hi-Res Audio",
            format = finalExt.uppercase(),
            dateAdded = System.currentTimeMillis()
        )

        return@withContext ExtractedAudioResult(
            success = true,
            fileName = outFile.name,
            outputPath = resolvedOutputPath,
            mediaItem = extractedItem
        )
    }

    private fun publishExtractedAudioToMediaStore(
        context: Context,
        sourceFile: File,
        fileName: String,
        mimeType: String,
        durationMs: Long
    ): String? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Audio.Media.DISPLAY_NAME, fileName)
            put(android.provider.MediaStore.Audio.Media.MIME_TYPE, mimeType)
            put(android.provider.MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/HybridPlayer")
            put(android.provider.MediaStore.Audio.Media.IS_MUSIC, 1)
            put(android.provider.MediaStore.Audio.Media.DURATION, durationMs)
            put(android.provider.MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val insertedUri = resolver.insert(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        return try {
            resolver.openOutputStream(insertedUri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: return null
            val finishValues = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Audio.Media.IS_PENDING, 0)
            }
            resolver.update(insertedUri, finishValues, null, null)
            var filePath: String? = null
            runCatching {
                resolver.query(
                    insertedUri,
                    arrayOf(android.provider.MediaStore.Audio.Media.DATA),
                    null,
                    null,
                    null
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val candidate = c.getString(0)
                        if (!candidate.isNullOrBlank() && File(candidate).exists()) {
                            filePath = candidate
                        }
                    }
                }
            }
            filePath ?: insertedUri.toString()
        } catch (_: Exception) {
            runCatching { resolver.delete(insertedUri, null, null) }
            null
        }
    }
}

/**
 * 3. Multi-Language Support (56 World Languages across Top 50+ Countries).
 */
object MultiLanguageHelper {
    val SUPPORTED_LANGUAGES: List<String> = com.example.ui.i18n.WorldLanguageEngine.DISPLAY_NAMES
}

/**
 * 4. Sound & Pitch Lab Presets.
 */
data class PitchPreset(
    val name: String,
    val subtitle: String,
    val speed: Float,
    val pitch: Float
)

object AudioPitchHelper {
    val PRESETS = listOf(
        PitchPreset("Normal Studio", "1.0x Speed • 1.0x Pitch • Bit-Perfect", 1.0f, 1.0f),
        PitchPreset("Lofi Slowed + Reverb", "0.85x Speed • Warm Analog Room", 0.85f, 0.88f),
        PitchPreset("Nightcore Boost", "1.25x Speed • High Energy Pitch", 1.25f, 1.22f),
        PitchPreset("Deep Cinema", "0.92x Speed • Sub-Bass Theater", 0.92f, 0.90f),
        PitchPreset("Acoustic Warmth", "0.96x Speed • Natural Harmonics", 0.96f, 0.98f),
        PitchPreset("Double Tempo", "1.50x Speed • Podcast Fast Track", 1.50f, 1.0f)
    )
}

/**
 * 6. Video to MP3 Converter Screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Mp3ConverterScreen(
    videos: List<MediaItem>,
    onBackClick: () -> Unit,
    onPlayExtractedAudio: (MediaItem) -> Unit = {},
    onAudioExtracted: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var convertingId by remember { mutableStateOf<String?>(null) }
    var selectedFormat by remember { mutableStateOf("MP3 320kbps") }
    val convertedResults = remember { mutableStateListOf<Mp3ConverterHelper.ExtractedAudioResult>() }

    val isSimple = SimpleModeUiState.isEnabled
    val screenBg = if (isSimple) SimpleModeUiState.bgColor() else HybridDarkBg
    val cardBg = if (isSimple) SimpleModeUiState.surfaceColor() else HybridCardBg
    val cardAltBg = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else HybridCardAlt
    val cardBorder = if (isSimple) SimpleModeUiState.dividerColor() else HybridCardBorder
    val primaryAccent = if (isSimple) SimpleModeUiState.accentColor() else HybridEmerald
    val secondaryAccent = if (isSimple) SimpleModeUiState.accentColor() else HybridCyan
    val mutedCol = if (isSimple) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Video to Audio / MP3 Studio", color = Color.White, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = screenBg)
            )
        },
        containerColor = screenBg
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cardBg)
                        .border(1.dp, cardBorder, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "⚡ Hardware Video-to-Audio Extractor (MP3 / M4A / AAC)",
                        color = primaryAccent,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Extracts playable audio from any video (MP4, MKV, WebM, 4K) into your Music library with instant playback.",
                        color = mutedCol,
                        fontSize = 12.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("MP3 320kbps", "M4A Original", "AAC Studio").forEach { fmt ->
                            val active = selectedFormat == fmt
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) primaryAccent else cardAltBg)
                                    .clickable { selectedFormat = fmt }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = fmt,
                                    color = if (active) contrastContentColor(primaryAccent) else Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            if (convertedResults.isNotEmpty()) {
                item {
                    Text(
                        text = "✅ Extracted Audio Ready to Play (${convertedResults.size}):",
                        color = secondaryAccent,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                }
                items(convertedResults, key = { it.outputPath }) { res ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(primaryAccent.copy(alpha = 0.14f))
                            .border(1.dp, primaryAccent.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = primaryAccent)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = res.fileName,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Saved to Music • Tap Play to listen now",
                                color = primaryAccent,
                                fontSize = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        val playOnBg = contrastContentColor(primaryAccent)
                        Button(
                            onClick = { onPlayExtractedAudio(res.mediaItem) },
                            colors = ButtonDefaults.buttonColors(containerColor = primaryAccent),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = "Play Audio",
                                tint = playOnBg,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Play", color = playOnBg, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(
                            onClick = {
                                WifiDirectTransferEngine.shareRealFilesViaSystem(context, listOf(res.mediaItem))
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Share,
                                    contentDescription = "Share Audio",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            items(videos, key = { it.id }) { video ->
                val alreadyConverted = convertedResults.firstOrNull {
                    it.fileName.startsWith(
                        video.cleanTitle.replace(Regex("[^a-zA-Z0-9 _-]"), "").trim().take(20),
                        ignoreCase = true
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cardBg)
                        .border(1.dp, cardBorder, RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = video.cleanTitle,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${video.formattedDuration} • ${video.formattedSize} • ${video.format}",
                            color = mutedCol,
                            fontSize = 12.sp
                        )
                    }
                    if (alreadyConverted != null && convertingId != video.id) {
                        Button(
                            onClick = { onPlayExtractedAudio(alreadyConverted.mediaItem) },
                            colors = ButtonDefaults.buttonColors(containerColor = secondaryAccent),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text(
                                text = "▶️ Play Audio",
                                color = contrastContentColor(secondaryAccent),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        Button(
                            onClick = {
                                convertingId = video.id
                                scope.launch {
                                    val result = Mp3ConverterHelper.extractAudioDetailed(
                                        context = context,
                                        video = video,
                                        formatPreset = selectedFormat
                                    )
                                    convertingId = null
                                    if (result.success) {
                                        convertedResults.removeAll { it.outputPath == result.outputPath }
                                        convertedResults.add(0, result)
                                        onAudioExtracted()
                                        Toast.makeText(
                                            context,
                                            "🎵 Audio Extracted: ${result.fileName}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        Toast.makeText(
                                            context,
                                            result.errorMessage ?: "Audio track could not be extracted",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = primaryAccent),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text(
                                text = if (convertingId == video.id) "Extracting..." else "Extract Audio",
                                color = contrastContentColor(primaryAccent),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 7. WhatsApp & WhatsApp Business Status Saver Screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusSaverScreen(
    allVideos: List<MediaItem>,
    onPlayVideo: (MediaItem) -> Unit,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedSource by remember { mutableStateOf("WhatsApp") }
    val savedIds = remember { mutableStateListOf<String>() }
    var discoveredStatuses by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var refreshNonce by remember { mutableIntStateOf(0) }

    val safTarget = remember(selectedSource) {
        if (selectedSource.contains("Business", ignoreCase = true)) {
            com.example.data.scanner.DeepMediaScanner.SafFolderTarget.WHATSAPP_BUSINESS_STATUS
        } else {
            com.example.data.scanner.DeepMediaScanner.SafFolderTarget.WHATSAPP_STATUS
        }
    }
    var hasSafAccess by remember(selectedSource, refreshNonce) {
        mutableStateOf(com.example.data.scanner.DeepMediaScanner.hasSafFolderPermission(context, safTarget))
    }

    val safLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val treeUri = result.data?.data
        if (result.resultCode == android.app.Activity.RESULT_OK && treeUri != null) {
            com.example.data.scanner.DeepMediaScanner.saveSafFolderTreeUri(context, safTarget, treeUri)
            hasSafAccess = true
            refreshNonce++
            Toast.makeText(context, "$selectedSource Status folder connected!", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(selectedSource, allVideos, refreshNonce) {
        discoveredStatuses = withContext(Dispatchers.IO) {
            scanRealStatusVideos(context, selectedSource, allVideos)
        }
    }

    val isSimpleStatus = SimpleModeUiState.isEnabled
    val statusScreenBg = if (isSimpleStatus) SimpleModeUiState.bgColor() else HybridDarkBg
    val statusCardBg = if (isSimpleStatus) SimpleModeUiState.surfaceColor() else HybridCardBg
    val statusCardAlt = if (isSimpleStatus) SimpleModeUiState.elevatedSurfaceColor() else HybridCardAlt
    val statusCardBorder = if (isSimpleStatus) SimpleModeUiState.dividerColor() else HybridCardBorder
    val statusMuted = if (isSimpleStatus) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Status Saver (WA & Business)", color = Color.White, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = statusScreenBg)
            )
        },
        containerColor = statusScreenBg
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("WhatsApp", "WhatsApp Business").forEach { tab ->
                        val active = selectedSource == tab
                        val accent = if (tab.contains("Business")) Color(0xFF00BFA5) else Color(0xFF25D366)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) accent.copy(alpha = 0.2f) else statusCardBg)
                                .border(1.dp, if (active) accent else statusCardBorder, RoundedCornerShape(12.dp))
                                .clickable { selectedSource = tab }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab,
                                color = if (active) accent else Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            if (discoveredStatuses.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(statusCardBg)
                            .border(1.dp, statusCardBorder, RoundedCornerShape(16.dp))
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = if (hasSafAccess) {
                                "No $selectedSource Status videos found yet. Open $selectedSource and view a status first, then tap Refresh."
                            } else {
                                "On Android 11+, grant 1-tap access to the $selectedSource .Statuses folder so Hybrid Player can load all status videos automatically."
                            },
                            color = statusMuted,
                            fontSize = 13.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val allowBg = if (selectedSource.contains("Business")) Color(0xFF00BFA5) else Color(0xFF25D366)
                            Button(
                                onClick = {
                                    try {
                                        safLauncher.launch(
                                            com.example.data.scanner.DeepMediaScanner.buildSafFolderPickerIntent(context, safTarget)
                                        )
                                    } catch (_: Exception) {
                                        Toast.makeText(context, "Could not open folder picker", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = allowBg
                                )
                            ) {
                                Text(
                                    text = if (hasSafAccess) "Reconnect Folder" else "Allow $selectedSource Folder",
                                    color = contrastContentColor(allowBg),
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            OutlinedButton(onClick = { refreshNonce++ }) {
                                Text("Refresh", color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else {
                items(discoveredStatuses, key = { it.id }) { statusVideo ->
                    val isSaved = statusVideo.id in savedIds
                    val sourceLabel = com.example.data.scanner.DeepMediaScanner.statusSourceLabel(statusVideo) ?: selectedSource
                    val accent = if (sourceLabel == "WhatsApp Business") Color(0xFF00BFA5) else Color(0xFF25D366)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(statusCardBg)
                            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                            .clickable { onPlayVideo(statusVideo) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = accent)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = statusVideo.cleanTitle,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$sourceLabel • ${statusVideo.formattedSize}",
                                color = accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    val savedOk = withContext(Dispatchers.IO) {
                                        StatusSaveHelper.saveStatusVideoToGallery(context, statusVideo)
                                    }
                                    if (savedOk) {
                                        if (!isSaved) savedIds.add(statusVideo.id)
                                        Toast.makeText(context, "Saved to Movies/HybridStatus!", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Could not save status file", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSaved) statusCardAlt else accent
                            )
                        ) {
                            Text(
                                text = if (isSaved) "Saved ✓" else "Save",
                                color = if (isSaved) accent else contrastContentColor(accent),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

private suspend fun scanRealStatusVideos(
    context: Context,
    sourceTab: String,
    allVideos: List<MediaItem>
): List<MediaItem> {
    val isBusiness = sourceTab.contains("Business", ignoreCase = true)
    val expectedLabel = if (isBusiness) "WhatsApp Business" else "WhatsApp"
    val realStatuses = com.example.data.scanner.DeepMediaScanner.scanWhatsAppStatusesNow(context)
        .filter { com.example.data.scanner.DeepMediaScanner.statusSourceLabel(it) == expectedLabel }
    if (realStatuses.isNotEmpty()) return realStatuses.sortedByDescending { it.dateAdded }

    // Fallback to matching status videos already in allVideos for the selected WhatsApp app
    return allVideos.filter { vid ->
        com.example.data.scanner.DeepMediaScanner.isWhatsAppStatusVideo(vid) &&
            com.example.data.scanner.DeepMediaScanner.statusSourceLabel(vid) == expectedLabel
    }.sortedByDescending { it.dateAdded }
}

object StatusSaveHelper {
    fun saveStatusVideoToGallery(context: Context, video: MediaItem): Boolean {
        return try {
            val safeTitle = video.cleanTitle
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .take(36)
                .ifBlank { "Status_${System.currentTimeMillis()}" }
            val fileName = if (safeTitle.endsWith(".mp4", ignoreCase = true)) safeTitle else "$safeTitle.mp4"
            val resolver = context.contentResolver
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/HybridStatus")
                    put(android.provider.MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
                val copied = resolver.openOutputStream(uri)?.use { out ->
                    if (video.path.startsWith("content://")) {
                        resolver.openInputStream(android.net.Uri.parse(video.path))?.use { it.copyTo(out) } ?: 0L
                    } else {
                        val src = File(video.path)
                        if (!src.exists()) return false
                        src.inputStream().use { it.copyTo(out) }
                    }
                } ?: 0L
                values.clear()
                values.put(android.provider.MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                copied > 0L
            } else {
                val destDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "HybridStatus")
                if (!destDir.exists()) destDir.mkdirs()
                val outFile = File(destDir, fileName)
                if (!outFile.exists()) {
                    if (video.path.startsWith("content://")) {
                        resolver.openInputStream(android.net.Uri.parse(video.path))?.use { input ->
                            outFile.outputStream().use { output -> input.copyTo(output) }
                        }
                    } else {
                        val src = File(video.path)
                        if (!src.exists()) return false
                        src.inputStream().use { input -> outFile.outputStream().use { input.copyTo(it) } }
                    }
                    android.media.MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf("video/mp4"), null)
                }
                outFile.exists() && outFile.length() > 0L
            }
        } catch (_: Exception) {
            false
        }
    }
}
