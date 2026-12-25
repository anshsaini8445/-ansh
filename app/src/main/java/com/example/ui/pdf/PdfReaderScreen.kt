package com.example.ui.pdf

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.LiquidGlassBox
import com.example.ui.components.LiquidGlassIconOrb
import com.example.ui.components.SimpleModeUiState
import com.example.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DevicePdfItem(
    val id: String,
    val title: String,
    val path: String,
    val uri: Uri?,
    val sizeBytes: Long,
    val lastModifiedMs: Long
) {
    val formattedSize: String
        get() {
            val kb = sizeBytes / 1024.0
            val mb = kb / 1024.0
            return if (mb >= 1.0) String.format(Locale.US, "%.2f MB", mb)
            else String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        }

    val formattedDate: String
        get() = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date(lastModifiedMs))
}

enum class PdfEyeCareMode(val label: String) {
    DAY_PAPER("Day Paper"),
    NIGHT_DARK("Night Dark"),
    WARM_SEPIA("Warm Sepia"),
    HIGH_CONTRAST("High Contrast")
}

@Composable
fun PdfReaderScreen(
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isSimpleMode = SimpleModeUiState.isEnabled
    val pdfAccent = if (isSimpleMode) SimpleModeUiState.accentColor() else HybridCyan
    val pdfMuted = if (isSimpleMode) SimpleModeUiState.secondaryTextColor() else HybridTextSecondary

    var pdfFiles by remember { mutableStateOf<List<DevicePdfItem>>(emptyList()) }
    var isScanning by remember { mutableStateOf(true) }
    var activePdf by remember { mutableStateOf<DevicePdfItem?>(null) }
    var isFullScreenImmersed by remember { mutableStateOf(false) }
    var eyeCareMode by remember { mutableStateOf(PdfEyeCareMode.DAY_PAPER) }
    var zoomScale by remember { mutableStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var searchQuery by remember { mutableStateOf("") }

    BackHandler {
        if (activePdf != null) {
            if (isFullScreenImmersed) {
                isFullScreenImmersed = false
            } else {
                activePdf = null
                zoomScale = 1f
                panOffset = Offset.Zero
            }
        } else {
            onBackClick()
        }
    }

    val openPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            var resolvedName = uri.lastPathSegment?.substringAfterLast('/') ?: "Document.pdf"
            var resolvedSize = 0L
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(
                        android.provider.OpenableColumns.DISPLAY_NAME,
                        android.provider.OpenableColumns.SIZE
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (nameIdx >= 0) {
                            cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { resolvedName = it }
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            resolvedSize = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                        }
                    }
                }
            } catch (_: Exception) {
            }
            val picked = DevicePdfItem(
                id = uri.toString(),
                title = if (resolvedName.endsWith(".pdf", true)) resolvedName else "$resolvedName.pdf",
                path = uri.toString(),
                uri = uri,
                sizeBytes = resolvedSize,
                lastModifiedMs = System.currentTimeMillis()
            )
            if (pdfFiles.none { it.id == picked.id }) {
                pdfFiles = listOf(picked) + pdfFiles
            }
            activePdf = picked
        }
    }

    LaunchedEffect(Unit) {
        isScanning = true
        pdfFiles = withContext(Dispatchers.IO) {
            scanDevicePdfFiles(context)
        }
        isScanning = false
    }

    val filteredPdfs = remember(pdfFiles, searchQuery) {
        if (searchQuery.isBlank()) pdfFiles
        else pdfFiles.filter { it.title.contains(searchQuery.trim(), ignoreCase = true) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isSimpleMode) SimpleModeUiState.bgColor() else Color(0xFF060A12))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        if (activePdf == null) {
            // --- FULL-SCREEN PDF DOCUMENT LIBRARY ---
            Column(modifier = Modifier.fillMaxSize()) {
                // Compact 56.dp Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LiquidGlassIconOrb(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tintColor = Color.White,
                            size = 38.dp,
                            iconSize = 19.dp,
                            onClick = onBackClick
                        )
                        Column {
                            Text(
                                text = "Full-Screen PDF Studio",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "${pdfFiles.size} Real PDFs • 100% Full-Screen Engine",
                                color = pdfAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassIconOrb(
                            icon = Icons.Default.Refresh,
                            contentDescription = "Rescan Device PDFs",
                            tintColor = if (isSimpleMode) SimpleModeUiState.accentColor() else HybridEmerald,
                            size = 38.dp,
                            iconSize = 19.dp,
                            onClick = {
                                coroutineScope.launch {
                                    isScanning = true
                                    pdfFiles = withContext(Dispatchers.IO) { scanDevicePdfFiles(context) }
                                    isScanning = false
                                    Toast.makeText(context, "Scanned ${pdfFiles.size} PDF documents", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        LiquidGlassIconOrb(
                            icon = Icons.Default.FolderOpen,
                            contentDescription = "Open Any PDF File",
                            tintColor = if (isSimpleMode) SimpleModeUiState.accentColor() else HybridGold,
                            size = 38.dp,
                            iconSize = 19.dp,
                            isActive = true,
                            onClick = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                            modifier = Modifier.testTag("open_pdf_picker_button")
                        )
                    }
                }

                // Compact Search & Filter Bar with Bolkar Voice Search & Google TTS Dhwani
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Type or speak to search PDFs...", color = pdfMuted, fontSize = 12.5.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = pdfAccent) },
                    trailingIcon = {
                        com.example.helpers.VoiceAndTtsSearchBarActions(
                            currentQuery = searchQuery,
                            onQueryChange = { searchQuery = it },
                            matchingCount = filteredPdfs.size,
                            topMatchTitle = filteredPdfs.firstOrNull()?.title,
                            suggestedVoiceTerms = pdfFiles.take(6).map { it.title.substringBeforeLast('.') },
                            accentColor = pdfAccent
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = pdfAccent,
                        unfocusedBorderColor = if (isSimpleMode) SimpleModeUiState.dividerColor() else Color.White.copy(alpha = 0.24f),
                        focusedContainerColor = if (isSimpleMode) SimpleModeUiState.surfaceColor() else Color.Transparent,
                        unfocusedContainerColor = if (isSimpleMode) SimpleModeUiState.surfaceColor() else Color.Transparent
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )

                // Full-Screen LazyColumn of PDF Documents (weight(1f) guarantees 100% vertical fill!)
                if (isScanning && pdfFiles.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = pdfAccent)
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("Scanning PDFs...", color = pdfMuted, fontSize = 13.sp)
                        }
                    }
                } else if (filteredPdfs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) "No PDFs match \"$searchQuery\"" else "No PDFs found yet",
                            color = pdfMuted,
                            fontSize = 13.sp
                        )
                    }
                } else LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .testTag("pdf_document_list"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
                ) {
                    items(filteredPdfs, key = { it.id }) { pdf ->
                        LiquidGlassBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pdf_item_card"),
                            cornerRadius = 18.dp,
                            tintColor = Color(0xFFFF5252),
                            glassAlpha = 0.20f,
                            onClick = {
                                zoomScale = 1f
                                panOffset = Offset.Zero
                                isFullScreenImmersed = false
                                activePdf = pdf
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isSimpleMode) SimpleModeUiState.elevatedSurfaceColor() else Color(0x33FF5252))
                                        .border(
                                            1.dp,
                                            if (isSimpleMode) SimpleModeUiState.dividerColor() else Color(0xFFFF5252),
                                            RoundedCornerShape(12.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PictureAsPdf,
                                        contentDescription = "PDF",
                                        tint = if (isSimpleMode) Color(0xFFE57373) else Color(0xFFFF5252),
                                        modifier = Modifier.size(26.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pdf.title,
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = "${pdf.formattedSize} • ${pdf.formattedDate} • Full-Screen Ready",
                                        color = pdfMuted,
                                        fontSize = 12.sp
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background((if (isSimpleMode) SimpleModeUiState.accentColor() else HybridEmerald).copy(alpha = 0.16f))
                                        .border(
                                            1.dp,
                                            (if (isSimpleMode) SimpleModeUiState.accentColor() else HybridEmerald).copy(alpha = 0.65f),
                                            CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.OpenInFull,
                                        contentDescription = "Read Full Screen",
                                        tint = if (isSimpleMode) SimpleModeUiState.accentColor() else HybridEmerald,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // --- 100% FULL-SCREEN HARDWARE PDF READER ENGINE ---
            val currentDoc = activePdf!!
            FullScreenPdfRendererView(
                context = context,
                pdfItem = currentDoc,
                isFullScreenImmersed = isFullScreenImmersed,
                onToggleFullScreen = { isFullScreenImmersed = !isFullScreenImmersed },
                eyeCareMode = eyeCareMode,
                onCycleEyeCareMode = {
                    val modes = PdfEyeCareMode.entries
                    eyeCareMode = modes[(modes.indexOf(eyeCareMode) + 1) % modes.size]
                },
                zoomScale = zoomScale,
                panOffset = panOffset,
                onUpdateZoomPan = { newZoom, newPan ->
                    zoomScale = newZoom
                    panOffset = newPan
                },
                onCloseDoc = {
                    activePdf = null
                    zoomScale = 1f
                    panOffset = Offset.Zero
                }
            )
        }
    }
}

@Composable
private fun FullScreenPdfRendererView(
    context: Context,
    pdfItem: DevicePdfItem,
    isFullScreenImmersed: Boolean,
    onToggleFullScreen: () -> Unit,
    eyeCareMode: PdfEyeCareMode,
    onCycleEyeCareMode: () -> Unit,
    zoomScale: Float,
    panOffset: Offset,
    onUpdateZoomPan: (Float, Offset) -> Unit,
    onCloseDoc: () -> Unit
) {
    var pageCount by remember(pdfItem.id) { mutableStateOf(0) }
    var isOpeningDoc by remember(pdfItem.id) { mutableStateOf(true) }
    var pageSession by remember(pdfItem.id) { mutableStateOf<PdfPageSession?>(null) }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(pdfItem.id) {
        isOpeningDoc = true
        val session = withContext(Dispatchers.IO) {
            PdfPageSession.open(context, pdfItem)
        }
        pageSession = session
        pageCount = session?.pageCount ?: 0
        isOpeningDoc = false
    }

    DisposableEffect(pdfItem.id) {
        onDispose {
            pageSession?.close()
            pageSession = null
        }
    }

    val currentPageIndex by remember {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceAtLeast(1) }
    }

    val colorFilter = remember(eyeCareMode) {
        when (eyeCareMode) {
            PdfEyeCareMode.DAY_PAPER -> null
            PdfEyeCareMode.NIGHT_DARK -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                        0f, -1f, 0f, 0f, 255f,
                        0f, 0f, -1f, 0f, 255f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            PdfEyeCareMode.WARM_SEPIA -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        0.95f, 0.05f, 0f, 0f, 12f,
                        0f, 0.88f, 0.05f, 0f, 6f,
                        0f, 0f, 0.72f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            PdfEyeCareMode.HIGH_CONTRAST -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        1.4f, 0f, 0f, 0f, -30f,
                        0f, 1.4f, 0f, 0f, -30f,
                        0f, 0f, 1.4f, 0f, -30f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
    }

    val latestZoomScale by rememberUpdatedState(zoomScale)
    val latestPanOffset by rememberUpdatedState(panOffset)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                when {
                    eyeCareMode == PdfEyeCareMode.NIGHT_DARK -> Color(0xFF05070B)
                    SimpleModeUiState.isEnabled -> SimpleModeUiState.bgColor()
                    else -> Color(0xFF101622)
                }
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (latestZoomScale > 1.05f) {
                            onUpdateZoomPan(1f, Offset.Zero)
                        } else {
                            onUpdateZoomPan(2.2f, Offset.Zero)
                        }
                    },
                    onTap = {
                        onToggleFullScreen()
                    }
                )
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val newScale = (latestZoomScale * zoomChange).coerceIn(1f, 4f)
                            val maxPanX = (size.width * (newScale - 1f)) / 2f
                            val maxPanY = (size.height * (newScale - 1f)) / 2f
                            val newPan = if (newScale > 1.02f) {
                                Offset(
                                    x = (latestPanOffset.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                    y = (latestPanOffset.y + panChange.y).coerceIn(-maxPanY, maxPanY)
                                )
                            } else {
                                Offset.Zero
                            }
                            onUpdateZoomPan(newScale, newPan)
                            pressed.forEach { it.consume() }
                        } else if (pressed.size == 1 && latestZoomScale > 1.02f) {
                            val change = pressed.first()
                            val dx = change.position.x - change.previousPosition.x
                            val dy = change.position.y - change.previousPosition.y
                            if (kotlin.math.abs(dx) > 0.5f || kotlin.math.abs(dy) > 0.5f) {
                                val maxPanX = (size.width * (latestZoomScale - 1f)) / 2f
                                val maxPanY = (size.height * (latestZoomScale - 1f)) / 2f
                                onUpdateZoomPan(
                                    latestZoomScale,
                                    Offset(
                                        x = (latestPanOffset.x + dx).coerceIn(-maxPanX, maxPanX),
                                        y = (latestPanOffset.y + dy).coerceIn(-maxPanY, maxPanY)
                                    )
                                )
                                change.consume()
                            }
                        }
                    }
                }
            }
    ) {
        val viewerAccent = if (SimpleModeUiState.isEnabled) SimpleModeUiState.accentColor() else HybridCyan
        val viewerBarAccent = if (SimpleModeUiState.isEnabled) SimpleModeUiState.accentColor() else HybridEmerald
        if (isOpeningDoc) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = viewerAccent)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Opening Full-Screen HD PDF Engine...", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            // 100% FULL-SCREEN VERTICAL CONTINUOUS LAZY PAGE READER (All Pages, Zero OOM)
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = zoomScale,
                        scaleY = zoomScale,
                        translationX = panOffset.x,
                        translationY = panOffset.y
                    )
                    .testTag("pdf_fullscreen_pages_list"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(
                    top = if (isFullScreenImmersed) 4.dp else 64.dp,
                    bottom = if (isFullScreenImmersed) 4.dp else 82.dp
                )
            ) {
                items(pageCount, key = { it }) { index ->
                    var pageBmp by remember(pdfItem.id, index) {
                        mutableStateOf(pageSession?.getCachedBitmap(index))
                    }
                    LaunchedEffect(pdfItem.id, index, pageSession) {
                        if (pageBmp == null) {
                            pageBmp = pageSession?.renderPage(index)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 380.dp)
                            .padding(horizontal = if (isFullScreenImmersed) 0.dp else 6.dp)
                            .clip(RoundedCornerShape(if (isFullScreenImmersed) 0.dp else 8.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = pageBmp
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "PDF Page ${index + 1}",
                                contentScale = ContentScale.FillWidth,
                                colorFilter = colorFilter,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            CircularProgressIndicator(
                                color = viewerAccent,
                                modifier = Modifier
                                    .padding(vertical = 120.dp)
                                    .size(28.dp)
                            )
                        }
                        // Subtle Page Badge in Corner
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "Page ${index + 1} / $pageCount",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Top Floating Control Bar (Hides in 1-Tap Immersive Full-Screen Mode)
        AnimatedVisibility(
            visible = !isFullScreenImmersed,
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            LiquidGlassBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                cornerRadius = 20.dp,
                tintColor = viewerAccent,
                glassAlpha = 0.30f
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        LiquidGlassIconOrb(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Close PDF",
                            tintColor = Color.White,
                            size = 36.dp,
                            iconSize = 18.dp,
                            onClick = onCloseDoc
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = pdfItem.title,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${eyeCareMode.label} • ${(zoomScale * 100).toInt()}% Zoom • Tap page for 100% Full Screen",
                                color = viewerAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // Eye-Care Mode Cycle Button (Great for Kids & Seniors!)
                        LiquidGlassIconOrb(
                            icon = Icons.Default.Brightness6,
                            contentDescription = "Eye Care Mode",
                            tintColor = if (SimpleModeUiState.isEnabled) SimpleModeUiState.accentColor() else HybridGold,
                            size = 36.dp,
                            iconSize = 18.dp,
                            isActive = eyeCareMode != PdfEyeCareMode.DAY_PAPER,
                            onClick = onCycleEyeCareMode
                        )
                        // Zoom In / Reset Button
                        LiquidGlassIconOrb(
                            icon = if (zoomScale > 1.1f) Icons.Default.ZoomOutMap else Icons.Default.ZoomIn,
                            contentDescription = "Zoom Toggle",
                            tintColor = viewerBarAccent,
                            size = 36.dp,
                            iconSize = 18.dp,
                            onClick = {
                                if (zoomScale > 1.1f) {
                                    onUpdateZoomPan(1f, Offset.Zero)
                                } else {
                                    onUpdateZoomPan(2.0f, Offset.Zero)
                                }
                            }
                        )
                        // 100% Full-Screen Expand Toggle
                        LiquidGlassIconOrb(
                            icon = Icons.Default.Fullscreen,
                            contentDescription = "100% Full Screen",
                            tintColor = viewerAccent,
                            size = 36.dp,
                            iconSize = 19.dp,
                            isActive = true,
                            onClick = onToggleFullScreen,
                            modifier = Modifier.testTag("pdf_fullscreen_toggle_orb")
                        )
                    }
                }
            }
        }

        // Bottom Floating Page Scrubber (Hides in 1-Tap Immersive Full-Screen Mode)
        AnimatedVisibility(
            visible = !isFullScreenImmersed && pageCount > 0,
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            LiquidGlassBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                cornerRadius = 22.dp,
                tintColor = viewerBarAccent,
                glassAlpha = 0.28f
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "$currentPageIndex / $pageCount",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp
                    )
                    Slider(
                        value = currentPageIndex.toFloat(),
                        onValueChange = { pageVal ->
                            val targetIdx = (pageVal.toInt() - 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                            coroutineScope.launch {
                                listState.scrollToItem(targetIdx)
                            }
                        },
                        valueRange = 1f..pageCount.coerceAtLeast(1).toFloat(),
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = viewerBarAccent,
                            activeTrackColor = viewerBarAccent
                        )
                    )
                }
            }
        }
    }
}

private fun scanDevicePdfFiles(context: Context): List<DevicePdfItem> {
    val results = mutableListOf<DevicePdfItem>()
    val seenPaths = mutableSetOf<String>()

    // 1. Query MediaStore.Files for real PDF documents on device
    try {
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED
        )
        val selection = "${MediaStore.Files.FileColumns.MIME_TYPE} = ? OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("application/pdf", "%.pdf")
        context.contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
            val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
            val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
            val dateCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)

            val filesBaseUri = MediaStore.Files.getContentUri("external")
            while (cursor.moveToNext()) {
                if (idCol < 0) continue
                val rowId = cursor.getLong(idCol)
                val path = (if (dataCol >= 0) cursor.getString(dataCol) else null) ?: ""
                val contentUri = ContentUris.withAppendedId(filesBaseUri, rowId)
                val dedupKey = path.ifBlank { contentUri.toString() }
                val file = if (path.isNotBlank()) File(path) else null
                val mediaSize = if (sizeCol >= 0) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L
                val effectiveSize = if (file != null && file.exists()) mediaSize.coerceAtLeast(file.length()) else mediaSize
                val displayName = if (nameCol >= 0) cursor.getString(nameCol) else null
                val dateSec = if (dateCol >= 0) cursor.getLong(dateCol).coerceAtLeast(0L) else 0L
                if ((effectiveSize > 0L || file?.exists() == true) && seenPaths.add(dedupKey)) {
                    results.add(
                        DevicePdfItem(
                            id = rowId.toString(),
                            title = displayName ?: file?.name ?: "Document_$rowId.pdf",
                            path = path.ifBlank { contentUri.toString() },
                            uri = contentUri,
                            sizeBytes = effectiveSize.coerceAtLeast(1024L),
                            lastModifiedMs = dateSec * 1000L
                        )
                    )
                }
            }
        }
    } catch (_: Throwable) {
    }

    // 2. Also scan common Download & Documents folders directly
    try {
        val roots = listOfNotNull(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        )
        fun scanDir(dir: File, depth: Int) {
            if (depth > 3) return
            dir.listFiles()?.forEach { file ->
                if (file.isDirectory && !file.name.startsWith(".")) {
                    scanDir(file, depth + 1)
                } else if (file.isFile && file.name.endsWith(".pdf", ignoreCase = true) && seenPaths.add(file.absolutePath)) {
                    results.add(
                        DevicePdfItem(
                            id = file.absolutePath,
                            title = file.name,
                            path = file.absolutePath,
                            uri = Uri.fromFile(file),
                            sizeBytes = file.length(),
                            lastModifiedMs = file.lastModified()
                        )
                    )
                }
            }
        }
        roots.forEach { dir -> scanDir(dir, 0) }
    } catch (_: Exception) {
    }

    // 3. Ensure at least one real, hardware-generated multi-page PDF manual exists on disk so the user can test 100% Full-Screen PDF rendering immediately!
    val realGuidePdf = ensureRealHardwarePdfManualOnDisk(context)
    if (realGuidePdf != null && seenPaths.add(realGuidePdf.absolutePath)) {
        results.add(
            DevicePdfItem(
                id = realGuidePdf.absolutePath,
                title = "Hybrid Player 8K — Full-Screen User Manual.pdf",
                path = realGuidePdf.absolutePath,
                uri = Uri.fromFile(realGuidePdf),
                sizeBytes = realGuidePdf.length(),
                lastModifiedMs = realGuidePdf.lastModified()
            )
        )
    }

    return results
}

private fun ensureRealHardwarePdfManualOnDisk(context: Context): File? {
    return try {
        val file = File(context.filesDir, "Hybrid_Player_8K_FullScreen_Guide.pdf")
        if (file.exists() && file.length() > 1024L) return file

        val doc = PdfDocument()
        val pagesContent = listOf(
            Triple(
                "HYBRID PLAYER 8K — FULL-SCREEN EDITION",
                "Designed for Kids, Seniors, Youth, India & Global Users",
                listOf(
                    "1. 100% Full-Screen Video & PDF Engine:",
                    "   • Tap any PDF page to toggle edge-to-edge 100% Full-Screen mode.",
                    "   • Pinch with two fingers or double-tap to zoom up to 400%.",
                    "   • Cycle Day Paper, Night Dark, Warm Sepia & High Contrast.",
                    "",
                    "2. Universal Experience Modes (Top Bar Orb):",
                    "   • Youth Pro Studio: 8K 60FPS badges, neon glass controls.",
                    "   • Senior Easy-Touch: Extra-large fonts, 1-tap play buttons.",
                    "   • Kids Magic Mode: Playful colors, safe lock & mascot buddy.",
                    "   • Hybrid Super-App: Fast Hybrid Share P2P, Status Reels.",
                    "   • Global Minimal Cinema: Pure distraction-free theatre."
                )
            ),
            Triple(
                "BACKGROUND PLAYBACK & 2x SHAKE CONTROLS",
                "Real Hardware Sensors & Lock-Screen Media Session",
                listOf(
                    "1. Notification & Lock-Screen Controls:",
                    "   • Control Songs & Background Videos from Android lock screen.",
                    "   • Includes Shuffle, Previous, Play/Pause, Next & Repeat.",
                    "",
                    "2. Double-Shake (2x Wrist Shake) Track Skip:",
                    "   • Shake your phone twice to skip to the next audio track.",
                    "   • Toggle from the top bar orb or permanently in Me -> Settings.",
                    "",
                    "3. Hybrid Share Live QR & High-Speed Transfer:",
                    "   • Send videos & songs over local Wi-Fi Direct TCP sockets.",
                    "   • Live dynamic QR code pairing and real-time MB/s speedometer."
                )
            )
        )

        pagesContent.forEachIndexed { idx, (heading, subheading, lines) ->
            val pageInfo = PdfDocument.PageInfo.Builder(1080, 1520, idx + 1).create()
            val page = doc.startPage(pageInfo)
            val canvas: AndroidCanvas = page.canvas

            val bgPaint = Paint().apply { color = AndroidColor.WHITE }
            canvas.drawRect(0f, 0f, 1080f, 1520f, bgPaint)

            val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(10, 25, 47)
            }
            canvas.drawRect(0f, 0f, 1080f, 220f, headerPaint)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(0, 230, 118)
                textSize = 38f
                isFakeBoldText = true
            }
            canvas.drawText(heading, 60f, 110f, titlePaint)

            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.WHITE
                textSize = 26f
            }
            canvas.drawText(subheading, 60f, 165f, subPaint)

            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(20, 30, 45)
                textSize = 30f
            }
            var y = 320f
            lines.forEach { line ->
                canvas.drawText(line, 65f, y, bodyPaint)
                y += 64f
            }

            doc.finishPage(page)
        }

        FileOutputStream(file).use { out ->
            doc.writeTo(out)
        }
        doc.close()
        file
    } catch (_: Exception) {
        null
    }
}

private class PdfPageSession private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer
) {
    val pageCount: Int = renderer.pageCount
    private val mutex = Mutex()
    private val cacheKbCap = when {
        com.example.helpers.HybridPerformanceGuard.isUltraLowRamDevice() -> 16 * 1024
        com.example.helpers.HybridPerformanceGuard.isLowRamDevice() -> 28 * 1024
        else -> 48 * 1024
    }
    private val cache = object : LruCache<Int, Bitmap>(cacheKbCap) {
        override fun sizeOf(key: Int, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    @Volatile
    private var isClosed: Boolean = false

    fun getCachedBitmap(index: Int): Bitmap? = if (isClosed) null else cache.get(index)

    suspend fun renderPage(index: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (isClosed) return@withContext null
        cache.get(index)?.let { return@withContext it }
        mutex.withLock {
            if (isClosed) return@withLock null
            cache.get(index)?.let { return@withLock it }
            if (index !in 0 until pageCount) return@withLock null
            try {
                renderer.openPage(index).use { page ->
                    val targetWidth = 1080
                    val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1)
                    val targetHeight = (page.height * scale).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    cache.put(index, bmp)
                    bmp
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    fun close() {
        if (isClosed) return
        isClosed = true
        try { cache.evictAll() } catch (_: Exception) {}
        CoroutineScope(Dispatchers.IO).launch {
            mutex.withLock {
                try { renderer.close() } catch (_: Exception) {}
                try { pfd.close() } catch (_: Exception) {}
            }
        }
    }

    companion object {
        fun open(context: Context, item: DevicePdfItem): PdfPageSession? {
            return try {
                val pfd = when {
                    !item.path.startsWith("content://") && File(item.path).exists() ->
                        runCatching { ParcelFileDescriptor.open(File(item.path), ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull()
                            ?: item.uri?.let { context.contentResolver.openFileDescriptor(it, "r") }
                    item.uri != null -> context.contentResolver.openFileDescriptor(item.uri, "r")
                    else -> null
                } ?: return null
                val renderer = PdfRenderer(pfd)
                PdfPageSession(pfd, renderer)
            } catch (_: Exception) {
                null
            }
        }
    }
}
