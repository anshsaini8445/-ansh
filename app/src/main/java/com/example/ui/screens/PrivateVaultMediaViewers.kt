package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MediaItem
import com.example.helpers.VaultCryptoStorageEngine
import com.example.ui.components.SimpleModeUiState
import com.example.ui.theme.HybridCoralRed
import com.example.ui.theme.HybridDarkBg
import com.example.ui.theme.HybridGold
import com.example.ui.theme.HybridSurfaceBg
import com.example.ui.theme.HybridTextSecondary
import com.example.ui.theme.contrastContentColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrivatePhotoViewerScreen(
    photos: List<MediaItem>,
    initialPhoto: MediaItem,
    accentColor: Color,
    isHindi: Boolean,
    isDecoyVault: Boolean = false,
    onUnlock: (MediaItem) -> Unit,
    onMoveToRecycleBin: (MediaItem) -> Unit,
    onDeletePermanently: (MediaItem) -> Unit,
    onShowInfo: (MediaItem) -> Unit,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val orderedPhotos = remember(photos, initialPhoto) {
        photos.ifEmpty { listOf(initialPhoto) }
    }
    var currentIndex by remember(initialPhoto.id, orderedPhotos) {
        mutableIntStateOf(orderedPhotos.indexOfFirst { it.id == initialPhoto.id }.coerceAtLeast(0))
    }
    val currentItem = orderedPhotos.getOrElse(currentIndex) { initialPhoto }

    var bitmap by remember(currentItem.id) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(currentItem.id) { mutableStateOf(true) }
    var loadError by remember(currentItem.id) { mutableStateOf(false) }

    var scale by remember(currentItem.id) { mutableFloatStateOf(1f) }
    var offset by remember(currentItem.id) { mutableStateOf(Offset.Zero) }
    var showChrome by remember { mutableStateOf(true) }

    val isSimple = SimpleModeUiState.isEnabled
    val effectiveBg = if (isSimple) SimpleModeUiState.bgColor() else HybridDarkBg
    val effectiveSurface = if (isSimple) SimpleModeUiState.surfaceColor() else HybridSurfaceBg

    LaunchedEffect(currentItem.id) {
        isLoading = true
        loadError = false
        bitmap = null
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val encFile = VaultCryptoStorageEngine.resolveEncryptedFileForUri(context, currentItem.path)
                val bytes = encFile?.let {
                    VaultCryptoStorageEngine.decryptFileToBytes(context, it, maxBytes = 42 * 1024 * 1024)
                }
                if (bytes != null) {
                    val opts = BitmapFactory.Options().apply {
                        inMutable = false
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                } else {
                    val rawFile = File(currentItem.path)
                    if (rawFile.exists()) BitmapFactory.decodeFile(rawFile.absolutePath) else null
                }
            }.getOrNull()
        }
        bitmap = decoded
        loadError = decoded == null
        isLoading = false
    }

    BackHandler { onBackClick() }

    Scaffold(
        containerColor = if (showChrome) effectiveBg else Color.Black,
        topBar = {
            if (showChrome) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = effectiveSurface.copy(alpha = 0.94f)),
                    navigationIcon = {
                        IconButton(
                            onClick = onBackClick,
                            modifier = Modifier.testTag("vault_photo_back_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = currentItem.cleanTitle,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${currentIndex + 1} / ${orderedPhotos.size} • ${currentItem.formattedSize}",
                                color = HybridTextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { onShowInfo(currentItem) },
                            modifier = Modifier.testTag("vault_photo_info_btn")
                        ) {
                            Icon(Icons.Default.Info, contentDescription = "Info", tint = Color.White)
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (showChrome) {
                Surface(
                    color = effectiveSurface.copy(alpha = 0.94f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (currentIndex > 0) currentIndex--
                            },
                            enabled = currentIndex > 0,
                            modifier = Modifier.testTag("vault_photo_prev_btn")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = "Previous Photo",
                                tint = if (currentIndex > 0) Color.White else HybridTextSecondary.copy(alpha = 0.35f)
                            )
                        }
                        if (!isDecoyVault) {
                            IconButton(
                                onClick = { onUnlock(currentItem) },
                                modifier = Modifier.testTag("vault_photo_unlock_btn")
                            ) {
                                Icon(Icons.Default.LockOpen, contentDescription = "Unlock & Restore", tint = HybridGold)
                            }
                            IconButton(
                                onClick = { onMoveToRecycleBin(currentItem) },
                                modifier = Modifier.testTag("vault_photo_recycle_btn")
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Move to Recycle Bin", tint = HybridGold)
                            }
                            IconButton(
                                onClick = { onDeletePermanently(currentItem) },
                                modifier = Modifier.testTag("vault_photo_delete_btn")
                            ) {
                                Icon(Icons.Default.DeleteForever, contentDescription = "Delete Permanently", tint = HybridCoralRed)
                            }
                        }
                        IconButton(
                            onClick = {
                                if (currentIndex < orderedPhotos.lastIndex) currentIndex++
                            },
                            enabled = currentIndex < orderedPhotos.lastIndex,
                            modifier = Modifier.testTag("vault_photo_next_btn")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Next Photo",
                                tint = if (currentIndex < orderedPhotos.lastIndex) Color.White else HybridTextSecondary.copy(alpha = 0.35f)
                            )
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
                .pointerInput(currentItem.id) {
                    detectTapGestures(
                        onTap = { showChrome = !showChrome },
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.6f
                            }
                        }
                    )
                }
                .pointerInput(currentItem.id) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 5f)
                        scale = nextScale
                        offset = if (nextScale > 1.05f) offset + pan else Offset.Zero
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoading -> CircularProgressIndicator(color = accentColor)
                loadError || bitmap == null -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Icon(Icons.Default.BrokenImage, contentDescription = null, tint = HybridCoralRed, modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = if (isHindi) "फोटो डिक्रिप्ट नहीं हो सकी" else "Unable to decrypt photo",
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                else -> {
                    val bmp = bitmap!!
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = currentItem.cleanTitle,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrivateDocumentViewerScreen(
    item: MediaItem,
    accentColor: Color,
    isHindi: Boolean,
    isDecoyVault: Boolean = false,
    onUnlock: (MediaItem) -> Unit,
    onMoveToRecycleBin: (MediaItem) -> Unit,
    onDeletePermanently: (MediaItem) -> Unit,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val isPdf = remember(item) {
        item.format.equals("pdf", ignoreCase = true) ||
            item.cleanTitle.endsWith(".pdf", ignoreCase = true)
    }

    var pageCount by remember(item.id) { mutableIntStateOf(0) }
    var currentPage by remember(item.id) { mutableIntStateOf(0) }
    var pageBitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    var textContent by remember(item.id) { mutableStateOf<String?>(null) }
    var isLoading by remember(item.id) { mutableStateOf(true) }
    var errorMsg by remember(item.id) { mutableStateOf<String?>(null) }

    var scale by remember(item.id, currentPage) { mutableFloatStateOf(1f) }
    var offset by remember(item.id, currentPage) { mutableStateOf(Offset.Zero) }

    val rendererHolder = remember { mutableStateOf<PdfRenderer?>(null) }
    val pfdHolder = remember { mutableStateOf<ParcelFileDescriptor?>(null) }

    val isSimple = SimpleModeUiState.isEnabled
    val effectiveBg = if (isSimple) SimpleModeUiState.bgColor() else HybridDarkBg
    val effectiveSurface = if (isSimple) SimpleModeUiState.surfaceColor() else HybridSurfaceBg

    DisposableEffect(item.id) {
        onDispose {
            runCatching { rendererHolder.value?.close() }
            runCatching { pfdHolder.value?.close() }
            rendererHolder.value = null
            pfdHolder.value = null
        }
    }

    LaunchedEffect(item.id) {
        isLoading = true
        errorMsg = null
        pageBitmap = null
        textContent = null
        withContext(Dispatchers.IO) {
            val encFile = VaultCryptoStorageEngine.resolveEncryptedFileForUri(context, item.path)
            if (isPdf) {
                val tmpFile = File(context.cacheDir, ".vault_pdf_view_${System.nanoTime()}.pdf")
                try {
                    val decryptedOk = if (encFile != null) {
                        FileOutputStream(tmpFile).use { fos ->
                            VaultCryptoStorageEngine.decryptFileToStream(context, encFile, fos)
                        }
                    } else {
                        val rawFile = File(item.path)
                        if (rawFile.exists()) {
                            rawFile.copyTo(tmpFile, overwrite = true)
                            true
                        } else false
                    }
                    if (!decryptedOk || !tmpFile.exists()) {
                        errorMsg = if (isHindi) "PDF डिक्रिप्ट नहीं हो सकी" else "Unable to decrypt PDF"
                    } else {
                        val pfd = ParcelFileDescriptor.open(tmpFile, ParcelFileDescriptor.MODE_READ_ONLY)
                        // Immediately unlink temporary plaintext file while FD keeps kernel handle alive cleanly
                        runCatching { tmpFile.delete() }
                        val renderer = PdfRenderer(pfd)
                        pfdHolder.value = pfd
                        rendererHolder.value = renderer
                        pageCount = renderer.pageCount
                        currentPage = 0
                    }
                } catch (t: Throwable) {
                    runCatching { tmpFile.delete() }
                    errorMsg = t.localizedMessage ?: "PDF error"
                }
            } else {
                try {
                    val bytes = encFile?.let {
                        VaultCryptoStorageEngine.decryptFileToBytes(context, it, maxBytes = 4 * 1024 * 1024)
                    } ?: run {
                        val rawFile = File(item.path)
                        if (rawFile.exists()) rawFile.readBytes() else null
                    }
                    if (bytes == null) {
                        errorMsg = if (isHindi) "दस्तावेज़ खाली या बड़ा है" else "Unable to preview document"
                    } else {
                        textContent = bytes.toString(Charsets.UTF_8)
                    }
                } catch (t: Throwable) {
                    errorMsg = t.localizedMessage ?: "Document error"
                }
            }
        }
        isLoading = false
    }

    LaunchedEffect(currentPage, pageCount, rendererHolder.value) {
        val renderer = rendererHolder.value ?: return@LaunchedEffect
        if (currentPage !in 0 until pageCount) return@LaunchedEffect
        val rendered = withContext(Dispatchers.IO) {
            runCatching {
                renderer.openPage(currentPage).use { page ->
                    val targetWidth = 1280
                    val targetHeight = ((page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()) * targetWidth)
                        .toInt()
                        .coerceIn(200, 2600)
                    val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }.getOrNull()
        }
        pageBitmap = rendered
    }

    BackHandler { onBackClick() }

    Scaffold(
        containerColor = effectiveBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = effectiveSurface),
                navigationIcon = {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.testTag("vault_doc_back_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                title = {
                    Column {
                        Text(
                            text = item.cleanTitle,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isPdf && pageCount > 0) {
                                if (isHindi) "पेज ${currentPage + 1} / $pageCount • सुरक्षित PDF" else "Page ${currentPage + 1} of $pageCount • Encrypted PDF"
                            } else {
                                "${item.format.uppercase()} • ${item.formattedSize}"
                            },
                            color = HybridTextSecondary,
                            fontSize = 11.sp
                        )
                    }
                },
                actions = {
                    if (!isDecoyVault) {
                        IconButton(
                            onClick = { onUnlock(item) },
                            modifier = Modifier.testTag("vault_doc_unlock_btn")
                        ) {
                            Icon(Icons.Default.LockOpen, contentDescription = "Restore Document", tint = HybridGold)
                        }
                        IconButton(
                            onClick = { onMoveToRecycleBin(item) },
                            modifier = Modifier.testTag("vault_doc_recycle_btn")
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Move to Recycle Bin", tint = HybridGold)
                        }
                        IconButton(
                            onClick = { onDeletePermanently(item) },
                            modifier = Modifier.testTag("vault_doc_delete_btn")
                        ) {
                            Icon(Icons.Default.DeleteForever, contentDescription = "Delete Permanently", tint = HybridCoralRed)
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (isPdf && pageCount > 1) {
                Surface(
                    color = effectiveSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { if (currentPage > 0) currentPage-- },
                            enabled = currentPage > 0,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("vault_doc_prev_page")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null)
                            Text(if (isHindi) "पिछला" else "Prev")
                        }
                        Text(
                            text = "${currentPage + 1} / $pageCount",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp
                        )
                        Button(
                            onClick = { if (currentPage < pageCount - 1) currentPage++ },
                            enabled = currentPage < pageCount - 1,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accentColor,
                                contentColor = contrastContentColor(accentColor)
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("vault_doc_next_page")
                        ) {
                            Text(if (isHindi) "अगला" else "Next")
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoading -> CircularProgressIndicator(color = accentColor)
                errorMsg != null -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Icon(Icons.Default.Description, contentDescription = null, tint = HybridCoralRed, modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(errorMsg!!, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                isPdf && pageBitmap != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(currentPage) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                    scale = nextScale
                                    offset = if (nextScale > 1.05f) offset + pan else Offset.Zero
                                }
                            }
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = pageBitmap!!.asImageBitmap(),
                            contentDescription = "PDF Page ${currentPage + 1}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                }
                        )
                    }
                }
                textContent != null -> {
                    Text(
                        text = textContent!!,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 20.sp,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                    )
                }
            }
        }
    }
}
