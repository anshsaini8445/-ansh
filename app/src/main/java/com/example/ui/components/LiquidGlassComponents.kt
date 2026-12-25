package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import kotlin.math.cos
import kotlin.math.sin

internal object AlbumArtBitmapCache {
    private val cache = object : LruCache<String, ImageBitmap>(120) {}
    private val noArtPaths = Collections.synchronizedSet(HashSet<String>())
    val extractionSemaphore = Semaphore(2)

    fun configureForDevice(context: android.content.Context) {
        try {
            val targetEntries = com.example.helpers.HybridPerformanceGuard.thumbnailCacheEntries(context)
            cache.resize(targetEntries.coerceAtLeast(32))
        } catch (_: Exception) {
        }
    }

    fun trimMemory(level: Int) {
        try {
            if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
                cache.evictAll()
                noArtPaths.clear()
            } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                val target = (cache.maxSize() / 2).coerceAtLeast(16)
                cache.trimToSize(target)
            }
        } catch (_: Exception) {
        }
    }

    fun get(key: String): ImageBitmap? = cache.get(key)
    fun isKnownEmpty(key: String): Boolean = noArtPaths.contains(key)
    fun markEmpty(key: String) {
        if (noArtPaths.size > 300) noArtPaths.clear()
        noArtPaths.add(key)
    }
    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

/**
 * Ultra-Light, Throttle-Guarded Album Art & Video Thumbnail Extractor:
 * - Caches ImageBitmap directly so scrolling never re-allocates ImageBitmap wrappers.
 * - Uses a 2-permit Semaphore + adaptive scroll-settle debounce + 2GB/3GB RAM RGB_565 decode sizing.
 */
@Composable
fun GuaranteedAlbumArt(
    mediaPath: String,
    title: String,
    isVideo: Boolean,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    accentColor: Color = Color(0xFF00E676)
) {
    val context = LocalContext.current
    var imageBitmap by remember(mediaPath) { mutableStateOf(AlbumArtBitmapCache.get(mediaPath)) }

    LaunchedEffect(mediaPath, isVideo) {
        if (imageBitmap == null && mediaPath.isNotBlank() && !AlbumArtBitmapCache.isKnownEmpty(mediaPath)) {
            val debounceMs = if (com.example.helpers.HybridPerformanceGuard.isLowRamDevice()) 110L else 75L
            delay(debounceMs) // Fast-scroll settle debounce: cancels immediately while flinging so scrolling stays locked & smooth
            val loaded = withContext(Dispatchers.IO) {
                AlbumArtBitmapCache.get(mediaPath)?.let { return@withContext it }
                if (AlbumArtBitmapCache.isKnownEmpty(mediaPath)) return@withContext null

                AlbumArtBitmapCache.extractionSemaphore.withPermit {
                    AlbumArtBitmapCache.get(mediaPath)?.let { return@withPermit it }
                    if (com.example.helpers.VaultCryptoStorageEngine.isVaultUri(mediaPath)) {
                        val targetPx = com.example.helpers.HybridPerformanceGuard.thumbnailDecodeSizePx(context)
                        val rawBmp = com.example.helpers.VaultCryptoStorageEngine.decodeVaultThumbnail(
                            context = context,
                            vaultUri = mediaPath,
                            targetPx = targetPx,
                            isVideo = isVideo
                        )
                        return@withPermit if (rawBmp != null) {
                            val scaled = Bitmap.createScaledBitmap(rawBmp, targetPx, targetPx, true)
                            if (scaled !== rawBmp) rawBmp.recycle()
                            val imgBmp = scaled.asImageBitmap()
                            AlbumArtBitmapCache.put(mediaPath, imgBmp)
                            imgBmp
                        } else {
                            AlbumArtBitmapCache.markEmpty(mediaPath)
                            null
                        }
                    }
                    val isContentUri = mediaPath.startsWith("content://")
                    if (!isContentUri) {
                        val file = File(mediaPath)
                        if (!file.exists()) {
                            AlbumArtBitmapCache.markEmpty(mediaPath)
                            return@withPermit null
                        }
                    }
                    val targetPx = com.example.helpers.HybridPerformanceGuard.thumbnailDecodeSizePx(context)
                    val sampleSize = com.example.helpers.HybridPerformanceGuard.thumbnailSampleSize(context)
                    val retriever = MediaMetadataRetriever()
                    try {
                        if (isContentUri) {
                            retriever.setDataSource(context, Uri.parse(mediaPath))
                        } else {
                            retriever.setDataSource(mediaPath)
                        }
                        val embedded = retriever.embeddedPicture
                        val rawBmp = if (embedded != null && embedded.isNotEmpty()) {
                            val opts = BitmapFactory.Options().apply {
                                inSampleSize = sampleSize
                                inPreferredConfig = Bitmap.Config.RGB_565
                            }
                            BitmapFactory.decodeByteArray(embedded, 0, embedded.size, opts)
                        } else if (isVideo) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                val frameDim = (targetPx * 2).coerceAtMost(256)
                                retriever.getScaledFrameAtTime(
                                    1_000_000L,
                                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                    frameDim,
                                    frameDim
                                ) ?: retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            } else {
                                retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            }
                        } else {
                            null
                        }
                        if (rawBmp != null) {
                            val scaled = Bitmap.createScaledBitmap(rawBmp, targetPx, targetPx, true)
                            if (scaled !== rawBmp) rawBmp.recycle()
                            val imgBmp = scaled.asImageBitmap()
                            AlbumArtBitmapCache.put(mediaPath, imgBmp)
                            imgBmp
                        } else {
                            AlbumArtBitmapCache.markEmpty(mediaPath)
                            null
                        }
                    } catch (_: Exception) {
                        AlbumArtBitmapCache.markEmpty(mediaPath)
                        null
                    } finally {
                        try {
                            retriever.release()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
            if (loaded != null) {
                imageBitmap = loaded
            }
        }
    }

    val simpleMode = SimpleModeUiState.isEnabled
    val shape = remember(cornerRadius, simpleMode) { RoundedCornerShape(if (simpleMode) cornerRadius.coerceAtMost(8.dp) else cornerRadius) }
    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (simpleMode) {
                    Modifier.background(SimpleModeUiState.elevatedSurfaceColor())
                } else {
                    Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFF0D1B1E),
                                    accentColor.copy(alpha = 0.24f),
                                    Color(0xFF09101D)
                                )
                            )
                        )
                        .border(1.dp, accentColor.copy(alpha = 0.42f), shape)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        val bmp = imageBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (simpleMode) {
            Icon(
                imageVector = if (isVideo) Icons.Default.Movie else Icons.Default.MusicNote,
                contentDescription = title,
                tint = SimpleModeUiState.secondaryTextColor(),
                modifier = Modifier.fillMaxSize(0.50f)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize(0.68f)
                    .clip(CircleShape)
                    .background(Color(0xFF0B111A))
                    .border(1.5.dp, accentColor.copy(alpha = 0.72f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isVideo) Icons.Default.Movie else Icons.Default.MusicNote,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.fillMaxSize(0.55f)
                )
            }
        }
    }
}

object SimpleModeUiState {
    var isEnabled by mutableStateOf(false)
    var stylePreset by mutableStateOf("Classic Dark")
    var hideHistory by mutableStateOf(false)
    var compactRows by mutableStateOf(true)

    fun bgColor(): Color = when (stylePreset) {
        "AMOLED Pitch Black", "AMOLED Pure Black" -> Color(0xFF000000)
        "Soft Slate" -> Color(0xFF0F172A)
        else -> Color(0xFF12151B)
    }

    fun surfaceColor(): Color = when (stylePreset) {
        "AMOLED Pitch Black", "AMOLED Pure Black" -> Color(0xFF0E1015)
        "Soft Slate" -> Color(0xFF172235)
        else -> Color(0xFF1A1F28)
    }

    fun elevatedSurfaceColor(): Color = when (stylePreset) {
        "AMOLED Pitch Black", "AMOLED Pure Black" -> Color(0xFF171A22)
        "Soft Slate" -> Color(0xFF1F2D45)
        else -> Color(0xFF232936)
    }

    fun navBarColor(): Color = when (stylePreset) {
        "AMOLED Pitch Black", "AMOLED Pure Black" -> Color(0xFF07080B)
        "Soft Slate" -> Color(0xFF111A2B)
        else -> Color(0xFF161A22)
    }

    fun dividerColor(): Color = Color(0x1CFFFFFF)

    fun accentColor(): Color = Color(0xFF38BDF8) // Clean Hybrid Slate Blue

    fun folderIconTint(): Color = Color(0xFF38BDF8)

    fun secondaryTextColor(): Color = Color(0xFF9AA4B2)
}

/**
 * Ultra-Smooth Hardware-Accelerated Liquid Glass Container.
 * Uses direct drawBehind rendering (zero child Canvas node allocation) and zero animation overhead
 * when static or in Simple Mode for silky 120fps scrolling on mid-range devices.
 */
@Composable
fun LiquidGlassBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    tintColor: Color = Color(0xFF00E676),
    primaryTint: Color = tintColor,
    secondaryTint: Color = Color(0xFF00E5FF),
    glassAlpha: Float = 0.22f,
    isActive: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val simpleMode = SimpleModeUiState.isEnabled
    val simplePreset = SimpleModeUiState.stylePreset

    val pressScale = if (onClick != null && !simpleMode) {
        val interactionSource = remember { MutableInteractionSource() }
        val isPressed by interactionSource.collectIsPressedAsState()
        val animated by animateFloatAsState(
            targetValue = if (isPressed) 0.965f else 1f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
            label = "liquid_glass_scale"
        )
        Pair(interactionSource, animated)
    } else {
        null
    }

    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val baseModifier = modifier
        .then(
            if (pressScale != null && pressScale.second != 1f) {
                Modifier.graphicsLayer {
                    scaleX = pressScale.second
                    scaleY = pressScale.second
                }
            } else {
                Modifier
            }
        )
        .clip(shape)
        .drawWithCache {
            val rPx = cornerRadius.toPx()
            val w = size.width
            val h = size.height
            val cr = CornerRadius(rPx, rPx)
            val strokeW = if (isActive) 1.5.dp.toPx() else 1.dp.toPx()

            if (simpleMode) {
                val simpleCorner = CornerRadius(rPx.coerceAtMost(12.dp.toPx()), rPx.coerceAtMost(12.dp.toPx()))
                val cardSurface = if (isActive) SimpleModeUiState.elevatedSurfaceColor() else SimpleModeUiState.surfaceColor()
                val borderCol = if (isActive) SimpleModeUiState.accentColor().copy(alpha = 0.72f) else SimpleModeUiState.dividerColor()
                val simpleStroke = Stroke(width = if (isActive) 1.2.dp.toPx() else 0.7.dp.toPx())
                onDrawBehind {
                    drawRoundRect(color = cardSurface, cornerRadius = simpleCorner)
                    drawRoundRect(color = borderCol, cornerRadius = simpleCorner, style = simpleStroke)
                }
            } else {
                val baseAlpha = glassAlpha.coerceIn(0.08f, 0.85f)
                val bgBrush = Brush.linearGradient(
                    colors = if (isActive) {
                        listOf(
                            primaryTint.copy(alpha = (baseAlpha + 0.15f).coerceAtMost(0.62f)),
                            Color(0xD910192B),
                            secondaryTint.copy(alpha = (baseAlpha + 0.08f).coerceAtMost(0.52f))
                        )
                    } else {
                        listOf(
                            primaryTint.copy(alpha = baseAlpha),
                            Color(0xD90E1524),
                            secondaryTint.copy(alpha = (baseAlpha * 0.62f).coerceAtLeast(0.08f))
                        )
                    },
                    start = Offset.Zero,
                    end = Offset(w, h)
                )
                val borderCol = if (isActive) primaryTint.copy(alpha = 0.82f) else primaryTint.copy(alpha = 0.36f)
                val borderStroke = Stroke(width = strokeW)
                onDrawBehind {
                    drawRoundRect(brush = bgBrush, cornerRadius = cr)
                    drawRoundRect(color = borderCol, cornerRadius = cr, style = borderStroke)
                }
            }
        }
        .then(
            if (onClick != null) {
                val clickRipple = ripple(bounded = true, color = primaryTint.copy(alpha = 0.24f))
                if (pressScale != null) {
                    Modifier.clickable(
                        interactionSource = pressScale.first,
                        indication = clickRipple,
                        onClick = onClick
                    )
                } else {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = clickRipple,
                        onClick = onClick
                    )
                }
            } else Modifier
        )

    Box(
        modifier = baseModifier,
        contentAlignment = contentAlignment,
        content = content
    )
}

/**
 * Circular 3D Liquid Glass Icon Orb with GPU-accelerated press scaling.
 */
@Composable
fun LiquidGlassIconOrb(
    icon: ImageVector,
    contentDescription: String? = null,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    tintColor: Color = Color(0xFF00E5FF),
    glowColor: Color = tintColor,
    secondaryColor: Color = Color(0xFF00E676),
    isActive: Boolean = false,
    iconTint: Color = Color.White,
    testTag: String? = null
) {
    val simpleMode = SimpleModeUiState.isEnabled
    val interactionSource = remember { MutableInteractionSource() }
    val scale = if (!simpleMode) {
        val isPressed by interactionSource.collectIsPressedAsState()
        val animated by animateFloatAsState(
            targetValue = if (isPressed) 0.91f else 1f,
            animationSpec = spring(dampingRatio = 0.70f, stiffness = Spring.StiffnessMediumLow),
            label = "orb_scale"
        )
        animated
    } else {
        1f
    }

    Box(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = glowColor.copy(alpha = 0.28f)),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .then(
                    if (scale != 1f) {
                        Modifier.graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                    } else Modifier
                )
                .clip(CircleShape)
                .drawWithCache {
                    val r = this.size.minDimension / 2f
                    val center = Offset(this.size.width / 2f, this.size.height / 2f)

                    if (simpleMode) {
                        val activeFill = SimpleModeUiState.accentColor().copy(alpha = 0.18f)
                        onDrawBehind {
                            if (isActive) {
                                drawCircle(color = activeFill, radius = r)
                            }
                        }
                    } else {
                        val bgBrush = Brush.radialGradient(
                            colors = if (isActive) {
                                listOf(
                                    glowColor.copy(alpha = 0.45f),
                                    secondaryColor.copy(alpha = 0.24f),
                                    Color(0xE60D1524)
                                )
                            } else {
                                listOf(
                                    glowColor.copy(alpha = 0.20f),
                                    Color(0xCC162238),
                                    Color(0xE60B111E)
                                )
                            },
                            center = Offset(center.x - r * 0.22f, center.y - r * 0.22f),
                            radius = (r * 1.2f).coerceAtLeast(1f)
                        )
                        val borderColor = if (isActive) glowColor.copy(alpha = 0.88f) else glowColor.copy(alpha = 0.48f)
                        val borderRadius = (r - 1.dp.toPx()).coerceAtLeast(0f)
                        val borderStroke = Stroke(width = if (isActive) 1.5.dp.toPx() else 1.1.dp.toPx())
                        onDrawBehind {
                            drawCircle(brush = bgBrush, radius = r)
                            drawCircle(color = borderColor, radius = borderRadius, style = borderStroke)
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isActive) (if (simpleMode) SimpleModeUiState.accentColor() else glowColor) else iconTint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Pure Visual Liquid Glass 5-Band Animated Equalizer Component:
 * Runs animation ONLY when `isPlaying == true` (0% CPU when paused!).
 */
@Composable
fun LiquidGlassEqualizerWidget(
    bands: List<Int> = listOf(60, 75, 55, 80, 65),
    isPlaying: Boolean = false,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    isActive: Boolean = true
) {
    if (SimpleModeUiState.isEnabled) {
        LiquidGlassIconOrb(
            icon = Icons.Default.Equalizer,
            contentDescription = "Equalizer",
            onClick = onClick,
            modifier = modifier,
            size = size,
            iconSize = 22.dp,
            isActive = isActive,
            iconTint = Color.White
        )
        return
    }

    val phase = if (isPlaying) {
        val infiniteTransition = rememberInfiniteTransition(label = "eq_liquid_bars")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 6.28318f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing)
            ),
            label = "eq_phase"
        )
        animated
    } else {
        0f
    }

    val barColors = remember {
        listOf(
            Color(0xFF00E5FF),
            Color(0xFF00E676),
            Color(0xFFFF2A85),
            Color(0xFFFFD700),
            Color(0xFFB388FF)
        )
    }

    Box(
        modifier = modifier.minimumInteractiveComponentSize().clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
    LiquidGlassBox(
        modifier = Modifier.size(width = size * 1.25f, height = size),
        cornerRadius = size / 2,
        primaryTint = Color(0xFF00E5FF),
        secondaryTint = Color(0xFFFF2A85),
        isActive = isActive,
        onClick = null
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            val barCount = 5
            val spacing = this.size.width / barCount
            val barWidth = (spacing * 0.52f).coerceAtLeast(3.dp.toPx())

            for (i in 0 until barCount) {
                val bandLevel = (bands.getOrNull(i) ?: 55).coerceIn(15, 100) / 100f
                val wave = if (isPlaying) (sin(phase + i * 1.15f) + 1f) / 2f else bandLevel
                val normalized = (0.28f + (bandLevel * 0.35f) + (wave * 0.37f)).coerceIn(0.28f, 1f)
                val barH = this.size.height * normalized
                val x = i * spacing + spacing / 2f
                val topY = this.size.height - barH
                val color = barColors[i % barColors.size]

                drawLine(
                    color = Color.White.copy(alpha = 0.14f),
                    start = Offset(x, 0f),
                    end = Offset(x, this.size.height),
                    strokeWidth = barWidth * 0.65f,
                    cap = StrokeCap.Round
                )

                drawLine(
                    color = color,
                    start = Offset(x, topY),
                    end = Offset(x, this.size.height),
                    strokeWidth = barWidth,
                    cap = StrokeCap.Round
                )

                drawCircle(
                    color = Color.White,
                    radius = barWidth * 0.55f,
                    center = Offset(x, topY)
                )
            }
        }
    }
    }
}

@Composable
fun ColorfulEqualizerOrb(
    onClick: () -> Unit,
    size: Dp = 44.dp
) {
    LiquidGlassEqualizerWidget(
        onClick = onClick,
        size = size,
        isPlaying = false,
        isActive = true
    )
}

@Composable
fun DoubleShakeVibrationOrb(
    isEnabled: Boolean,
    onClick: () -> Unit,
    size: Dp = 44.dp
) {
    LiquidGlassShakeOrbWidget(
        isEnabled = isEnabled,
        onClick = onClick,
        size = size
    )
}

@Composable
fun VisualPrecisionSeekBar(
    progressFraction: Float,
    onSeekFractionChanged: (Float) -> Unit,
    accentColor: Color,
    secondaryAccent: Color,
    modifier: Modifier = Modifier
) {
    Slider(
        value = progressFraction.coerceIn(0f, 1f),
        onValueChange = { onSeekFractionChanged(it.coerceIn(0f, 1f)) },
        colors = SliderDefaults.colors(
            thumbColor = accentColor,
            activeTrackColor = accentColor,
            inactiveTrackColor = secondaryAccent.copy(alpha = 0.24f)
        ),
        modifier = modifier
    )
}

/**
 * Pure Visual Liquid Glass Hardware Volume Booster Rotary Orb (Zero-CPU when boost is off).
 */
@Composable
fun LiquidGlassVolumeBoosterWidget(
    isBoostEnabled: Boolean = false,
    isBoostActive: Boolean = isBoostEnabled,
    volumePercent: Int = if (isBoostActive) 200 else 100,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    size: Dp = 42.dp
) {
    if (SimpleModeUiState.isEnabled) {
        LiquidGlassIconOrb(
            icon = Icons.AutoMirrored.Filled.VolumeUp,
            contentDescription = "Volume Boost",
            onClick = onClick,
            modifier = modifier,
            size = size,
            iconSize = 21.dp,
            isActive = isBoostActive || volumePercent > 100,
            iconTint = Color.White
        )
        return
    }

    val activeGlow = if (isBoostActive || volumePercent > 100) Color(0xFFFFD700) else Color(0xFF00E5FF)
    val secondaryGlow = if (isBoostActive || volumePercent > 100) Color(0xFFFF2A85) else Color(0xFF00E676)

    Box(
        modifier = modifier.minimumInteractiveComponentSize().clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
    LiquidGlassBox(
        modifier = Modifier.size(size),
        cornerRadius = size / 2,
        primaryTint = activeGlow,
        secondaryTint = secondaryGlow,
        isActive = isBoostActive || volumePercent > 100,
        onClick = null
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(5.dp)
        ) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val r = (minOf(w, h) / 2f)

            drawArc(
                color = Color.White.copy(alpha = 0.18f),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )

            val sweep = ((volumePercent.coerceIn(0, 200) / 200f) * 270f).coerceAtLeast(35f)
            drawArc(
                color = activeGlow,
                startAngle = 135f,
                sweepAngle = sweep,
                useCenter = false,
                style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round)
            )

            val conePath = Path().apply {
                moveTo(cx - r * 0.36f, cy - r * 0.14f)
                lineTo(cx - r * 0.16f, cy - r * 0.14f)
                lineTo(cx + r * 0.06f, cy - r * 0.34f)
                lineTo(cx + r * 0.06f, cy + r * 0.34f)
                lineTo(cx - r * 0.16f, cy + r * 0.14f)
                lineTo(cx - r * 0.36f, cy + r * 0.14f)
                close()
            }
            drawPath(
                path = conePath,
                color = if (isBoostActive || volumePercent > 100) Color(0xFFFFD700) else Color.White
            )

            drawArc(
                color = activeGlow,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(cx - r * 0.12f, cy - r * 0.24f),
                size = Size(r * 0.42f, r * 0.48f),
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
    }
}

/**
 * Pure Visual Liquid Glass Double-Shake Vibration Component (Zero-CPU static render).
 */
@Composable
fun LiquidGlassShakeOrbWidget(
    isEnabled: Boolean = true,
    enabled: Boolean = isEnabled,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    size: Dp = 40.dp
) {
    if (SimpleModeUiState.isEnabled) {
        LiquidGlassIconOrb(
            icon = Icons.Default.Vibration,
            contentDescription = "Shake to Skip",
            onClick = onClick,
            modifier = modifier,
            size = size,
            iconSize = 21.dp,
            isActive = enabled,
            iconTint = Color.White.copy(alpha = 0.78f)
        )
        return
    }

    val glow = if (enabled) Color(0xFF00E5FF) else Color(0xFF64748B)
    val secondary = if (enabled) Color(0xFF00E676) else Color(0xFF475569)

    Box(
        modifier = modifier.minimumInteractiveComponentSize().clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
    LiquidGlassBox(
        modifier = Modifier.size(size),
        cornerRadius = size / 2,
        primaryTint = glow,
        secondaryTint = secondary,
        isActive = enabled,
        onClick = null
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(7.dp)
        ) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f

            drawRoundRect(
                color = if (enabled) Color.White else Color.White.copy(alpha = 0.55f),
                topLeft = Offset(cx - w * 0.18f, cy - h * 0.28f),
                size = Size(w * 0.36f, h * 0.56f),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = 1.8.dp.toPx())
            )

            val waveColor = if (enabled) Color(0xFF00E5FF) else Color.White.copy(alpha = 0.3f)
            drawArc(
                color = waveColor,
                startAngle = 135f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(cx - w * 0.44f, cy - h * 0.28f),
                size = Size(w * 0.32f, h * 0.56f),
                style = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = waveColor,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(cx + w * 0.12f, cy - h * 0.28f),
                size = Size(w * 0.32f, h * 0.56f),
                style = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
    }
}

/**
 * Pure Visual Liquid Glass Speed Dial Gauge Widget.
 */
@Composable
fun LiquidGlassSpeedDialOrb(
    speed: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp
) {
    if (SimpleModeUiState.isEnabled) {
        LiquidGlassIconOrb(
            icon = Icons.Default.Speed,
            contentDescription = "Playback Speed",
            onClick = onClick,
            modifier = modifier,
            size = size,
            iconSize = 21.dp,
            isActive = speed != 1.0f,
            iconTint = Color.White
        )
        return
    }

    val isModified = speed != 1.0f
    val glow = if (isModified) Color(0xFF00E5FF) else Color(0xFFB388FF)

    Box(
        modifier = modifier.minimumInteractiveComponentSize().clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
    LiquidGlassBox(
        modifier = Modifier.size(size),
        cornerRadius = size / 2,
        primaryTint = glow,
        secondaryTint = Color(0xFF00E676),
        isActive = isModified,
        onClick = null
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp)
        ) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h * 0.58f
            val r = minOf(w, h) * 0.44f

            drawArc(
                color = glow,
                startAngle = 160f,
                sweepAngle = 220f,
                useCenter = false,
                topLeft = Offset(cx - r, cy - r),
                size = Size(r * 2f, r * 2f),
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
            )

            val normalized = ((speed - 0.5f) / 1.5f).coerceIn(0f, 1f)
            val angleRad = Math.toRadians((160f + normalized * 220f).toDouble())
            val needleEnd = Offset(
                x = cx + (cos(angleRad) * r * 0.78f).toFloat(),
                y = cy + (sin(angleRad) * r * 0.78f).toFloat()
            )
            drawLine(
                color = Color.White,
                start = Offset(cx, cy),
                end = needleEnd,
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = glow,
                radius = 2.8.dp.toPx(),
                center = Offset(cx, cy)
            )
        }
    }
    }
}
