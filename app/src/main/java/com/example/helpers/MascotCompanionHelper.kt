package com.example.helpers

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.AttributeSet
import android.util.Log
import android.util.LruCache
import android.view.Choreographer
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.Surface
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.example.ui.theme.contrastContentColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.data.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.egl.EGLSurface
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val TAG_MASCOT_GL = "MascotChromaGL"

/**
 * Discovers valid green-screen 3D mascot MP4 files inside `assets/mascots/`.
 * Always prioritizes `mascots/Rabbit_dance.mp4` (exact case-sensitive filename) and ignores
 * 0-byte or tiny corrupt files smaller than 10 KB so additional characters dropped in later
 * are picked up automatically.
 */
object MascotAssetScanner {
    const val MASCOTS_ASSET_DIR = "mascots"
    const val DEFAULT_MASCOT_ASSET = "mascots/Rabbit_dance.mp4"
    const val MIN_VALID_MP4_BYTES = 10_240L

    private val assetValidityCache = ConcurrentHashMap<String, Boolean>()
    @Volatile
    private var cachedValidMascotList: List<String>? = null

    fun scanValidMascotVideos(context: Context): List<String> {
        cachedValidMascotList?.let { return it }
        val validAssets = mutableListOf<String>()
        try {
            val entries = context.assets.list(MASCOTS_ASSET_DIR).orEmpty()
            for (fileName in entries) {
                if (!fileName.endsWith(".mp4", ignoreCase = true)) continue
                val assetPath = "$MASCOTS_ASSET_DIR/$fileName"
                if (isAssetValidMp4(context, assetPath)) {
                    validAssets.add(assetPath)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG_MASCOT_GL, "Unable to scan assets/$MASCOTS_ASSET_DIR: ${t.message}")
        }

        if (validAssets.none { it == DEFAULT_MASCOT_ASSET } && isAssetValidMp4(context, DEFAULT_MASCOT_ASSET)) {
            validAssets.add(0, DEFAULT_MASCOT_ASSET)
        }

        val sorted = validAssets.sortedWith(
            compareByDescending<String> { it == DEFAULT_MASCOT_ASSET }
                .thenBy { it.lowercase(Locale.US) }
        )
        cachedValidMascotList = sorted
        return sorted
    }

    fun isAssetValidMp4(context: Context, assetPath: String): Boolean {
        assetValidityCache[assetPath]?.let { return it }
        var afd: AssetFileDescriptor? = null
        val isValid = try {
            afd = context.assets.openFd(assetPath)
            afd.length >= MIN_VALID_MP4_BYTES
        } catch (_: Throwable) {
            false
        } finally {
            try {
                afd?.close()
            } catch (_: Throwable) {
            }
        }
        assetValidityCache[assetPath] = isValid
        return isValid
    }

    private val greenScreenStartMsCache = ConcurrentHashMap<String, Long>()

    fun resolveMascotAsset(context: Context, requestedAssetPath: String? = null): String {
        if (!requestedAssetPath.isNullOrBlank() && isAssetValidMp4(context, requestedAssetPath)) {
            return requestedAssetPath
        }
        val discovered = scanValidMascotVideos(context)
        return discovered.firstOrNull() ?: DEFAULT_MASCOT_ASSET
    }

    /**
     * Probes the first few seconds of an MP4 mascot asset and returns the first timestamp (ms)
     * whose frame corners are bright green-screen (`#00FF00`).
     * Prevents paused/standing frames from landing on a white-background intro frame (frame 0).
     */
    fun findFirstGreenScreenTimeMs(context: Context, assetPath: String): Long {
        greenScreenStartMsCache[assetPath]?.let { return it }
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
            !isAssetValidMp4(context, assetPath)
        ) {
            return 0L
        }
        val retriever = MediaMetadataRetriever()
        var afd: AssetFileDescriptor? = null
        val detectedMs = try {
            afd = context.assets.openFd(assetPath)
            retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(500L) ?: 10_000L
            val probeTimesMs = longArrayOf(0L, 160L, 350L, 600L, 900L, 1250L, 1650L, 2100L, 2700L, 3400L, 4200L)
            var foundMs = 0L
            for (tMs in probeTimesMs) {
                if (tMs >= durationMs - 200L) break
                val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        tMs * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        72,
                        128
                    )
                } else {
                    retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                }
                if (bmp != null) {
                    val isGreen = isFrameBorderGreenScreen(bmp)
                    bmp.recycle()
                    if (isGreen) {
                        // Add tiny settle margin past white->green fade-in when intro wasn't green at t=0
                        foundMs = if (tMs == 0L) 0L else min(durationMs - 300L, tMs + 180L).coerceAtLeast(tMs)
                        break
                    }
                }
            }
            foundMs
        } catch (t: Throwable) {
            Log.w(TAG_MASCOT_GL, "Green-screen intro probe skipped for $assetPath: ${t.message}")
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
            try {
                afd?.close()
            } catch (_: Throwable) {
            }
        }
        greenScreenStartMsCache[assetPath] = detectedMs
        return detectedMs
    }

    private fun isFrameBorderGreenScreen(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        if (w < 8 || h < 8) return false
        val sampleCoords = arrayOf(
            (w * 0.08f).toInt() to (h * 0.08f).toInt(),
            (w * 0.92f).toInt() to (h * 0.08f).toInt(),
            (w * 0.08f).toInt() to (h * 0.50f).toInt(),
            (w * 0.92f).toInt() to (h * 0.50f).toInt(),
            (w * 0.08f).toInt() to (h * 0.92f).toInt(),
            (w * 0.92f).toInt() to (h * 0.92f).toInt()
        )
        var greenHits = 0
        for ((sx, sy) in sampleCoords) {
            val px = bmp.getPixel(sx.coerceIn(0, w - 1), sy.coerceIn(0, h - 1))
            val r = ((px ushr 16) and 0xFF) / 255f
            val g = ((px ushr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            if (g - max(r, b) > 0.14f && g > 0.35f) {
                greenHits++
            }
        }
        return greenHits >= 4
    }

    fun displayNameForAsset(assetPath: String): String {
        val raw = assetPath.substringAfterLast('/').substringBeforeLast('.')
        if (raw.isBlank()) return "Rabbit Dance"
        return raw.replace('_', ' ')
            .replace('-', ' ')
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                part.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
                }
            }
    }
}

/**
 * Detects Android Emulator EGL drivers (`goldfish` / `ranchu` / `cuttlefish` / `EGL_emulation`)
 * where `SurfaceTexture.updateTexImage()` inside a `GLSurfaceView` triggers
 * `E/EGL_emulation: eglQueryContext 32c0 EGL_BAD_ATTRIBUTE`.
 * On real physical devices, full hardware OpenGL ES 2.0 [ChromaKeyVideoView] is always used.
 */
internal object MascotEglCompatibility {
    fun isEmulatorOrSoftwareEgl(): Boolean {
        val fp = Build.FINGERPRINT.lowercase(Locale.US)
        val model = Build.MODEL.lowercase(Locale.US)
        val hardware = Build.HARDWARE.lowercase(Locale.US)
        val product = Build.PRODUCT.lowercase(Locale.US)
        val brand = Build.BRAND.lowercase(Locale.US)
        val device = Build.DEVICE.lowercase(Locale.US)
        val manufacturer = Build.MANUFACTURER.lowercase(Locale.US)
        return fp == "robolectric" ||
            fp.startsWith("generic") ||
            fp.startsWith("unknown") ||
            fp.contains("emulator") ||
            fp.contains("sdk_gphone") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            hardware.contains("vsoc") ||
            hardware.contains("cutf") ||
            model.contains("google_sdk") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            model.contains("cuttlefish") ||
            product.contains("sdk_gphone") ||
            product.contains("google_sdk") ||
            product.contains("emulator") ||
            product.contains("simulator") ||
            product.contains("vsoc") ||
            product.contains("cf_") ||
            manufacturer.contains("genymotion") ||
            (brand.startsWith("generic") && device.startsWith("generic"))
    }

    @Volatile
    var hardwareGlRuntimeFailed: Boolean = false

    @Volatile
    private var cachedHardwareGlProbed: Boolean? = null

    /**
     * Pre-flight EGL10 check to verify the device GPU actually supports an exact 8-8-8-8
     * translucent OpenGL ES 2.0 window surface (prevents GLThread crashes on Mali/Exynos/OEM drivers).
     */
    fun shouldUseHardwareGl(): Boolean {
        if (hardwareGlRuntimeFailed || isEmulatorOrSoftwareEgl()) return false
        cachedHardwareGlProbed?.let { return it }
        val ok = probeTranslucentEs2Support()
        cachedHardwareGlProbed = ok
        return ok
    }

    private fun probeTranslucentEs2Support(): Boolean {
        var egl: EGL10? = null
        var display: EGLDisplay? = null
        var context: EGLContext? = null
        var initialized = false
        return try {
            egl = EGLContext.getEGL() as? EGL10 ?: return false
            display = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY)
            if (display == null || display == EGL10.EGL_NO_DISPLAY) return false
            val version = IntArray(2)
            if (!egl.eglInitialize(display, version)) return false
            initialized = true
            val config = pickExactRgba8888Es2Config(egl, display) ?: return false
            val ctxAttribs = intArrayOf(0x3098, 2, EGL10.EGL_NONE)
            context = egl.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, ctxAttribs)
            context != null && context != EGL10.EGL_NO_CONTEXT
        } catch (t: Throwable) {
            Log.w(TAG_MASCOT_GL, "Pre-flight EGL ES2 probe failed, using software chroma view: ${t.message}")
            false
        } finally {
            try {
                if (egl != null && display != null && context != null && context != EGL10.EGL_NO_CONTEXT) {
                    egl.eglDestroyContext(display, context)
                }
            } catch (_: Throwable) {
            }
            try {
                if (initialized && egl != null && display != null && display != EGL10.EGL_NO_DISPLAY) {
                    egl.eglTerminate(display)
                }
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Selects an EXACT 8-8-8-8 RGBA OpenGL ES 2.0 EGLConfig.
     * Critical for Samsung Exynos/Mali (Android 11+) where eglChooseConfig treats 8 as >=8 and
     * returns 10-bit RGB10_A2 or FP16 configs first, which fail eglCreateWindowSurface with EGL_BAD_MATCH.
     */
    internal fun pickExactRgba8888Es2Config(egl: EGL10, display: EGLDisplay): EGLConfig? {
        val spec = intArrayOf(
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 8,
            EGL10.EGL_RENDERABLE_TYPE, 4, // EGL_OPENGL_ES2_BIT
            EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT,
            EGL10.EGL_NONE
        )
        val numConfig = IntArray(1)
        if (!egl.eglChooseConfig(display, spec, null, 0, numConfig) || numConfig[0] <= 0) {
            return null
        }
        val count = numConfig[0].coerceAtMost(64)
        val configs = arrayOfNulls<EGLConfig>(count)
        if (!egl.eglChooseConfig(display, spec, configs, count, numConfig)) {
            return null
        }
        val value = IntArray(1)
        fun attr(cfg: EGLConfig, attribute: Int): Int {
            return if (egl.eglGetConfigAttrib(display, cfg, attribute, value)) value[0] else -1
        }

        var bestExactNoDepth: EGLConfig? = null
        var bestExactAnyDepth: EGLConfig? = null
        var fallbackAlpha: EGLConfig? = null

        for (cfg in configs) {
            if (cfg == null) continue
            val r = attr(cfg, EGL10.EGL_RED_SIZE)
            val g = attr(cfg, EGL10.EGL_GREEN_SIZE)
            val b = attr(cfg, EGL10.EGL_BLUE_SIZE)
            val a = attr(cfg, EGL10.EGL_ALPHA_SIZE)
            val d = attr(cfg, EGL10.EGL_DEPTH_SIZE)
            val s = attr(cfg, EGL10.EGL_STENCIL_SIZE)
            val caveat = attr(cfg, EGL10.EGL_CONFIG_CAVEAT)
            val isFast = caveat != EGL10.EGL_SLOW_CONFIG
            if (r == 8 && g == 8 && b == 8 && a == 8) {
                if (isFast && d == 0 && s == 0) {
                    return cfg
                }
                if (bestExactNoDepth == null && d == 0 && s == 0) {
                    bestExactNoDepth = cfg
                }
                if (bestExactAnyDepth == null && isFast) {
                    bestExactAnyDepth = cfg
                }
            }
            if (fallbackAlpha == null && a >= 8 && r <= 8 && g <= 8 && b <= 8) {
                fallbackAlpha = cfg
            }
        }
        return bestExactNoDepth ?: bestExactAnyDepth ?: fallbackAlpha
    }
}

/**
 * Unified contract implemented by both hardware OpenGL ES 2.0 [ChromaKeyVideoView] (physical devices)
 * and zero-EGL [SoftwareChromaKeyVideoView] (Android Emulator & fallback compatibility path).
 */
interface MascotChromaVideoSurface {
    fun setVideoAssetPath(assetPath: String)
    fun setDancingState(shouldPlay: Boolean, playbackSpeed: Float = 1.0f)
    fun setVisualTransform(
        scaleX: Float,
        scaleY: Float,
        rotationDeg: Float,
        bounceOffsetNormY: Float,
        pivotNormY: Float = -0.86f,
        flipScaleX: Float = 1.0f,
        moonlightTint: Float = 0.0f
    )
    fun onHostResume()
    fun onHostPause()
    fun releaseResources()
}

internal fun createCompatibleMascotVideoView(
    context: Context,
    useZOrderOnTop: Boolean,
    onHardwareGlFailure: () -> Unit = {}
): Pair<View, MascotChromaVideoSurface> {
    if (!MascotEglCompatibility.shouldUseHardwareGl()) {
        val swView = SoftwareChromaKeyVideoView(context)
        return swView to swView
    }
    return try {
        val glView = ChromaKeyVideoView(
            context = context,
            useZOrderOnTop = useZOrderOnTop,
            onGlFatalError = onHardwareGlFailure
        )
        if (glView.isGlReady()) {
            glView to glView
        } else {
            MascotEglCompatibility.hardwareGlRuntimeFailed = true
            val swView = SoftwareChromaKeyVideoView(context)
            swView to swView
        }
    } catch (t: Throwable) {
        Log.w(TAG_MASCOT_GL, "ChromaKeyVideoView creation failed, using software fallback: ${t.message}")
        MascotEglCompatibility.hardwareGlRuntimeFailed = true
        val swView = SoftwareChromaKeyVideoView(context)
        swView to swView
    }
}

/**
 * Transparent OpenGL ES 2.0 video view that decodes real 3D green-screen MP4 mascot videos
 * (`assets/mascots/Rabbit_dance.mp4`) through `MediaPlayer` + `SurfaceTexture` (`GL_TEXTURE_EXTERNAL_OES`)
 * and removes the `#00FF00` chroma key in real time with smooth edge anti-aliasing and green-spill suppression.
 */
class ChromaKeyVideoView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    private val useZOrderOnTop: Boolean = true,
    private val onGlFatalError: () -> Unit = {}
) : GLSurfaceView(context, attrs), MascotChromaVideoSurface {

    private val renderer: ChromaKeyRenderer
    private val mainHandler = Handler(Looper.getMainLooper())
    private var glInitialized = false
    @Volatile
    private var reportedFatalError = false

    fun isGlReady(): Boolean = glInitialized && !reportedFatalError

    private fun triggerFatalGlFallback(reason: String) {
        if (reportedFatalError) return
        reportedFatalError = true
        glInitialized = false
        MascotEglCompatibility.hardwareGlRuntimeFailed = true
        Log.w(TAG_MASCOT_GL, "Hardware GL fallback triggered ($reason); switching to software mascot")
        mainHandler.post {
            try {
                onGlFatalError()
            } catch (_: Throwable) {
            }
        }
    }

    init {
        renderer = ChromaKeyRenderer(
            appContext = context.applicationContext,
            requestFrame = { safeRequestRender() },
            mainHandler = mainHandler
        )
        try {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setEGLContextClientVersion(2)
            setEGLConfigChooser(SafeTranslucentEglConfigChooser { triggerFatalGlFallback(it) })
            setEGLContextFactory(SafeEs2ContextFactory { triggerFatalGlFallback(it) })
            setEGLWindowSurfaceFactory(SafeWindowSurfaceFactory { triggerFatalGlFallback(it) })
            holder.setFormat(PixelFormat.TRANSLUCENT)
            if (useZOrderOnTop) {
                setZOrderOnTop(true)
            } else {
                setZOrderMediaOverlay(true)
            }
            preserveEGLContextOnPause = false
            setRenderer(renderer)
            renderMode = RENDERMODE_WHEN_DIRTY
            glInitialized = true
        } catch (t: Throwable) {
            Log.w(TAG_MASCOT_GL, "GLSurfaceView init fallback (headless/unsupported EGL): ${t.message}")
            glInitialized = false
            triggerFatalGlFallback("init: ${t.message}")
        }
    }

    private class SafeEs2ContextFactory(
        private val onFailure: (String) -> Unit
    ) : EGLContextFactory {
        override fun createContext(
            egl: EGL10,
            display: EGLDisplay,
            eglConfig: EGLConfig
        ): EGLContext {
            val attribs = intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 2, EGL10.EGL_NONE)
            val ctx = try {
                egl.eglCreateContext(display, eglConfig, EGL10.EGL_NO_CONTEXT, attribs)
            } catch (t: Throwable) {
                onFailure("eglCreateContext threw ${t.message}")
                EGL10.EGL_NO_CONTEXT
            }
            if (ctx == null || ctx == EGL10.EGL_NO_CONTEXT) {
                onFailure("eglCreateContext returned EGL_NO_CONTEXT (err=${egl.eglGetError()})")
            }
            return ctx ?: EGL10.EGL_NO_CONTEXT
        }

        override fun destroyContext(
            egl: EGL10,
            display: EGLDisplay,
            context: EGLContext
        ) {
            try {
                if (context != EGL10.EGL_NO_CONTEXT) {
                    egl.eglDestroyContext(display, context)
                }
            } catch (_: Throwable) {
            }
        }

        companion object {
            private const val EGL_CONTEXT_CLIENT_VERSION = 0x3098
        }
    }

    private class SafeWindowSurfaceFactory(
        private val onFailure: (String) -> Unit
    ) : EGLWindowSurfaceFactory {
        override fun createWindowSurface(
            egl: EGL10,
            display: EGLDisplay,
            config: EGLConfig,
            nativeWindow: Any
        ): EGLSurface? {
            return try {
                val surface = egl.eglCreateWindowSurface(display, config, nativeWindow, null)
                if (surface == null || surface == EGL10.EGL_NO_SURFACE) {
                    onFailure("eglCreateWindowSurface failed (err=${egl.eglGetError()})")
                    null
                } else {
                    surface
                }
            } catch (t: Throwable) {
                onFailure("eglCreateWindowSurface threw ${t.message}")
                null
            }
        }

        override fun destroySurface(
            egl: EGL10,
            display: EGLDisplay,
            surface: EGLSurface
        ) {
            try {
                if (surface != EGL10.EGL_NO_SURFACE) {
                    egl.eglDestroySurface(display, surface)
                }
            } catch (_: Throwable) {
            }
        }
    }

    private class SafeTranslucentEglConfigChooser(
        private val onFailure: (String) -> Unit
    ) : EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            MascotEglCompatibility.pickExactRgba8888Es2Config(egl, display)?.let { return it }

            val minimal = intArrayOf(
                EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT,
                EGL10.EGL_NONE
            )
            chooseFirstMatching(egl, display, minimal)?.let { return it }

            onFailure("No compatible OpenGL ES 2.0 EGLConfig")
            throw IllegalStateException("No compatible OpenGL ES 2.0 EGLConfig found")
        }

        private fun chooseFirstMatching(
            egl: EGL10,
            display: EGLDisplay,
            spec: IntArray
        ): EGLConfig? {
            val numConfig = IntArray(1)
            if (!egl.eglChooseConfig(display, spec, null, 0, numConfig) || numConfig[0] <= 0) {
                return null
            }
            val configs = arrayOfNulls<EGLConfig>(numConfig[0].coerceAtMost(32))
            if (!egl.eglChooseConfig(display, spec, configs, configs.size, numConfig)) {
                return null
            }
            return configs.firstOrNull { it != null }
        }

        companion object {
            private const val EGL_OPENGL_ES2_BIT = 4
        }
    }

    override fun setVideoAssetPath(assetPath: String) {
        renderer.setVideoAssetPath(assetPath)
        safeRequestRender()
    }

    override fun setDancingState(shouldPlay: Boolean, playbackSpeed: Float) {
        renderer.setPlaybackControl(shouldPlay = shouldPlay, speed = playbackSpeed)
        safeRequestRender()
    }

    private var lastTransformScaleX: Float = Float.NaN
    private var lastTransformScaleY: Float = Float.NaN
    private var lastTransformRotDeg: Float = Float.NaN
    private var lastTransformBounceY: Float = Float.NaN
    private var lastTransformPivotY: Float = Float.NaN
    private var lastTransformFlipX: Float = Float.NaN
    private var lastTransformMoonTint: Float = Float.NaN

    override fun setVisualTransform(
        scaleX: Float,
        scaleY: Float,
        rotationDeg: Float,
        bounceOffsetNormY: Float,
        pivotNormY: Float,
        flipScaleX: Float,
        moonlightTint: Float
    ) {
        if (
            abs(scaleX - lastTransformScaleX) < 0.0005f &&
            abs(scaleY - lastTransformScaleY) < 0.0005f &&
            abs(rotationDeg - lastTransformRotDeg) < 0.02f &&
            abs(bounceOffsetNormY - lastTransformBounceY) < 0.0005f &&
            abs(pivotNormY - lastTransformPivotY) < 0.0005f &&
            abs(flipScaleX - lastTransformFlipX) < 0.0005f &&
            abs(moonlightTint - lastTransformMoonTint) < 0.002f
        ) {
            return
        }
        lastTransformScaleX = scaleX
        lastTransformScaleY = scaleY
        lastTransformRotDeg = rotationDeg
        lastTransformBounceY = bounceOffsetNormY
        lastTransformPivotY = pivotNormY
        lastTransformFlipX = flipScaleX
        lastTransformMoonTint = moonlightTint
        renderer.setVisualTransform(
            scaleX = scaleX,
            scaleY = scaleY,
            rotationDeg = rotationDeg,
            bounceOffsetNormY = bounceOffsetNormY,
            pivotNormY = pivotNormY,
            flipScaleX = flipScaleX,
            moonlightTint = moonlightTint
        )
        safeRequestRender()
    }

    override fun onHostResume() {
        try {
            if (glInitialized) {
                super.onResume()
            }
            renderer.onHostResume()
            safeRequestRender()
        } catch (t: Throwable) {
            Log.w(TAG_MASCOT_GL, "Error resuming ChromaKeyVideoView: ${t.message}")
        }
    }

    override fun onHostPause() {
        try {
            renderer.onHostPause()
            if (glInitialized) {
                super.onPause()
            }
        } catch (t: Throwable) {
            Log.w(TAG_MASCOT_GL, "Error pausing ChromaKeyVideoView: ${t.message}")
        }
    }

    override fun releaseResources() {
        try {
            if (glInitialized) {
                queueEvent {
                    renderer.releaseGlResources()
                }
            }
        } catch (_: Throwable) {
        }
        renderer.releaseMediaPlayer()
    }

    override fun onDetachedFromWindow() {
        releaseResources()
        super.onDetachedFromWindow()
    }

    private fun safeRequestRender() {
        if (!glInitialized) return
        try {
            requestRender()
        } catch (_: Throwable) {
        }
    }

    private class ChromaKeyRenderer(
        private val appContext: Context,
        private val requestFrame: () -> Unit,
        private val mainHandler: Handler
    ) : Renderer {

        private val stateLock = Any()

        private var activeAssetPath: String = MascotAssetScanner.resolveMascotAsset(
            appContext,
            MascotAssetScanner.DEFAULT_MASCOT_ASSET
        )
        private var desiredPlaying: Boolean = false
        private var desiredSpeed: Float = 1.0f
        private var isHostPaused: Boolean = false

        private var mediaPlayer: MediaPlayer? = null
        private var surfaceTexture: SurfaceTexture? = null
        private var decoderSurface: Surface? = null
        private var isPrepared: Boolean = false
        private var pauseAfterFirstFrame: Boolean = false
        private var awaitingStandingSeek: Boolean = false
        private var standingGreenFrameMs: Long = 0L
        private var hasRenderedFirstFrame: Boolean = false
        private var frameAvailable: Boolean = false
        private var prepareGeneration: Int = 0

        private var programId: Int = 0
        private var oesTextureId: Int = 0
        private var aPositionLoc: Int = -1
        private var aTexCoordLoc: Int = -1
        private var uSTMatrixLoc: Int = -1
        private var uCropScaleLoc: Int = -1
        private var uTransformLoc: Int = -1
        private var uRotationLoc: Int = -1
        private var uPivotAndFlipLoc: Int = -1
        private var uMoonlightLoc: Int = -1
        private var uKeyColorLoc: Int = -1
        private var uSimilarityLoc: Int = -1
        private var uSmoothnessLoc: Int = -1
        private var uSpillLoc: Int = -1

        private var surfaceWidth: Int = 1
        private var surfaceHeight: Int = 1
        private var videoWidth: Int = 1080
        private var videoHeight: Int = 1920

        @Volatile
        private var cropScaleX: Float = 1.0f
        @Volatile
        private var cropScaleY: Float = 0.86f
        @Volatile
        private var visualScaleX: Float = 1.0f
        @Volatile
        private var visualScaleY: Float = 1.0f
        @Volatile
        private var visualRotationRad: Float = 0f
        @Volatile
        private var visualBounceOffsetY: Float = 0f
        @Volatile
        private var visualPivotNormY: Float = -0.86f
        @Volatile
        private var visualFlipScaleX: Float = 1.0f
        @Volatile
        private var visualMoonlightTint: Float = 0.0f

        private val stMatrix = FloatArray(16)

        private val quadVertices: FloatBuffer = ByteBuffer
            .allocateDirect(QUAD_COORDS.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(QUAD_COORDS)
                position(0)
            }

        private val quadTexCoords: FloatBuffer = ByteBuffer
            .allocateDirect(TEX_COORDS.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(TEX_COORDS)
                position(0)
            }

        fun setVideoAssetPath(assetPath: String) {
            val resolved = MascotAssetScanner.resolveMascotAsset(appContext, assetPath)
            var shouldReload = false
            synchronized(stateLock) {
                if (resolved != activeAssetPath) {
                    activeAssetPath = resolved
                    shouldReload = surfaceTexture != null
                }
            }
            if (shouldReload) {
                prepareMediaPlayerAsync()
            }
        }

        fun setPlaybackControl(shouldPlay: Boolean, speed: Float) {
            val clampedSpeed = speed.coerceIn(0.5f, 2.0f)
            synchronized(stateLock) {
                desiredPlaying = shouldPlay
                desiredSpeed = clampedSpeed
                val mp = mediaPlayer
                if (mp != null && isPrepared && !isHostPaused) {
                    applyPlaybackStateLocked(mp)
                }
            }
        }

        fun setVisualTransform(
            scaleX: Float,
            scaleY: Float,
            rotationDeg: Float,
            bounceOffsetNormY: Float,
            pivotNormY: Float = -0.86f,
            flipScaleX: Float = 1.0f,
            moonlightTint: Float = 0.0f
        ) {
            visualScaleX = scaleX.coerceIn(0.65f, 1.45f)
            visualScaleY = scaleY.coerceIn(0.65f, 1.45f)
            visualRotationRad = (rotationDeg * (PI / 180.0)).toFloat()
            visualBounceOffsetY = bounceOffsetNormY.coerceIn(-0.25f, 0.25f)
            visualPivotNormY = pivotNormY.coerceIn(-0.90f, 0.72f)
            visualFlipScaleX = flipScaleX.coerceIn(-1.0f, 1.0f).let {
                if (abs(it) < 0.08f) if (it >= 0f) 0.08f else -0.08f else it
            }
            visualMoonlightTint = moonlightTint.coerceIn(0.0f, 1.0f)
        }

        fun onHostResume() {
            synchronized(stateLock) {
                isHostPaused = false
                val mp = mediaPlayer
                if (mp != null && isPrepared) {
                    applyPlaybackStateLocked(mp)
                } else if (surfaceTexture != null && mp == null) {
                    mainHandler.post { prepareMediaPlayerAsync() }
                }
            }
        }

        fun onHostPause() {
            synchronized(stateLock) {
                isHostPaused = true
                try {
                    val mp = mediaPlayer
                    if (mp != null && isPrepared && mp.isPlaying) {
                        mp.pause()
                    }
                } catch (_: Throwable) {
                }
            }
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            try {
                GLES20.glClearColor(0f, 0f, 0f, 0f)
                GLES20.glDisable(GLES20.GL_DEPTH_TEST)
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)

                programId = buildProgram(VERTEX_SHADER_SRC, FRAGMENT_SHADER_SRC)
                if (programId == 0) {
                    Log.e(TAG_MASCOT_GL, "Failed to link OpenGL ES 2.0 chroma key program")
                    return
                }

                aPositionLoc = GLES20.glGetAttribLocation(programId, "aPosition")
                aTexCoordLoc = GLES20.glGetAttribLocation(programId, "aTexCoord")
                uSTMatrixLoc = GLES20.glGetUniformLocation(programId, "uSTMatrix")
                uCropScaleLoc = GLES20.glGetUniformLocation(programId, "uCropScale")
                uTransformLoc = GLES20.glGetUniformLocation(programId, "uTransform")
                uRotationLoc = GLES20.glGetUniformLocation(programId, "uRotation")
                uPivotAndFlipLoc = GLES20.glGetUniformLocation(programId, "uPivotAndFlip")
                uMoonlightLoc = GLES20.glGetUniformLocation(programId, "uMoonlightTint")
                uKeyColorLoc = GLES20.glGetUniformLocation(programId, "uKeyColor")
                uSimilarityLoc = GLES20.glGetUniformLocation(programId, "uSimilarity")
                uSmoothnessLoc = GLES20.glGetUniformLocation(programId, "uSmoothness")
                uSpillLoc = GLES20.glGetUniformLocation(programId, "uSpill")

                val textures = IntArray(1)
                GLES20.glGenTextures(1, textures, 0)
                oesTextureId = textures[0]
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
                GLES20.glTexParameteri(
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MIN_FILTER,
                    GLES20.GL_LINEAR
                )
                GLES20.glTexParameteri(
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MAG_FILTER,
                    GLES20.GL_LINEAR
                )
                GLES20.glTexParameteri(
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_S,
                    GLES20.GL_CLAMP_TO_EDGE
                )
                GLES20.glTexParameteri(
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_T,
                    GLES20.GL_CLAMP_TO_EDGE
                )

                val st = SurfaceTexture(oesTextureId)
                st.setOnFrameAvailableListener {
                    synchronized(stateLock) {
                        frameAvailable = true
                    }
                    requestFrame()
                }
                val surface = Surface(st)

                synchronized(stateLock) {
                    releaseSurfaceLocked()
                    surfaceTexture = st
                    decoderSurface = surface
                    hasRenderedFirstFrame = false
                    frameAvailable = false
                }

                prepareMediaPlayerAsync()
            } catch (t: Throwable) {
                Log.e(TAG_MASCOT_GL, "onSurfaceCreated failed: ${t.message}", t)
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            try {
                surfaceWidth = max(1, width)
                surfaceHeight = max(1, height)
                GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
                recomputeCenterCrop()
                requestFrame()
            } catch (t: Throwable) {
                Log.w(TAG_MASCOT_GL, "onSurfaceChanged error: ${t.message}")
            }
        }

        override fun onDrawFrame(gl: GL10?) {
            try {
                GLES20.glClearColor(0f, 0f, 0f, 0f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

                if (programId == 0 || oesTextureId == 0) return

                var shouldPauseStandingFrame = false
                var readyToDraw = false

                synchronized(stateLock) {
                    val st = surfaceTexture
                    if (st != null && frameAvailable) {
                        try {
                            st.updateTexImage()
                            st.getTransformMatrix(stMatrix)
                            frameAvailable = false
                            hasRenderedFirstFrame = true
                            if (pauseAfterFirstFrame && !desiredPlaying) {
                                pauseAfterFirstFrame = false
                                shouldPauseStandingFrame = true
                            }
                        } catch (t: Throwable) {
                            Log.w(TAG_MASCOT_GL, "updateTexImage skipped: ${t.message}")
                        }
                    }
                    readyToDraw = hasRenderedFirstFrame
                }

                if (shouldPauseStandingFrame) {
                    mainHandler.post { pauseOnCleanStandingFrame() }
                }

                if (!readyToDraw) return

                GLES20.glUseProgram(programId)

                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)

                GLES20.glUniformMatrix4fv(uSTMatrixLoc, 1, false, stMatrix, 0)
                GLES20.glUniform2f(uCropScaleLoc, cropScaleX, cropScaleY)
                GLES20.glUniform3f(uTransformLoc, visualScaleX, visualScaleY, visualBounceOffsetY)
                GLES20.glUniform2f(uRotationLoc, cos(visualRotationRad), sin(visualRotationRad))
                GLES20.glUniform2f(uPivotAndFlipLoc, visualPivotNormY, visualFlipScaleX)
                GLES20.glUniform1f(uMoonlightLoc, visualMoonlightTint)
                // Bright green screen (#00FF00) chroma key tuning with soft anti-aliased edge + spill suppression
                GLES20.glUniform3f(uKeyColorLoc, 0.0f, 1.0f, 0.0f)
                GLES20.glUniform1f(uSimilarityLoc, 0.34f)
                GLES20.glUniform1f(uSmoothnessLoc, 0.14f)
                GLES20.glUniform1f(uSpillLoc, 0.94f)

                quadVertices.position(0)
                GLES20.glEnableVertexAttribArray(aPositionLoc)
                GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, quadVertices)

                quadTexCoords.position(0)
                GLES20.glEnableVertexAttribArray(aTexCoordLoc)
                GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, quadTexCoords)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                GLES20.glDisableVertexAttribArray(aPositionLoc)
                GLES20.glDisableVertexAttribArray(aTexCoordLoc)
            } catch (t: Throwable) {
                Log.w(TAG_MASCOT_GL, "onDrawFrame error: ${t.message}")
            }
        }

        private fun prepareMediaPlayerAsync() {
            val surface: Surface
            val assetToLoad: String
            val myGen: Int
            synchronized(stateLock) {
                surface = decoderSurface ?: return
                assetToLoad = activeAssetPath
                prepareGeneration++
                myGen = prepareGeneration
                releaseMediaPlayerLocked()
            }

            if (!MascotAssetScanner.isAssetValidMp4(appContext, assetToLoad)) {
                Log.w(TAG_MASCOT_GL, "Mascot MP4 asset missing or <10KB: $assetToLoad")
                return
            }

            // Run MediaMetadataRetriever intro probing + MediaPlayer setup off GLThread so Samsung/Exynos EGL never stalls
            Thread({
                val greenStartMs = try {
                    MascotAssetScanner.findFirstGreenScreenTimeMs(appContext, assetToLoad)
                } catch (_: Throwable) {
                    0L
                }
                synchronized(stateLock) {
                    if (myGen != prepareGeneration || decoderSurface !== surface) return@Thread
                    standingGreenFrameMs = greenStartMs
                }
                startMediaPlayerOnSurface(surface, assetToLoad, greenStartMs, myGen)
            }, "mascot-mp-prep").apply {
                isDaemon = true
                start()
            }
        }

        private fun startMediaPlayerOnSurface(
            surface: Surface,
            assetToLoad: String,
            greenStartMs: Long,
            myGen: Int
        ) {
            var afd: AssetFileDescriptor? = null
            try {
                afd = appContext.assets.openFd(assetToLoad)
                val mp = MediaPlayer()
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                synchronized(stateLock) {
                    if (myGen != prepareGeneration || decoderSurface !== surface) {
                        try { mp.release() } catch (_: Throwable) {}
                        return
                    }
                }
                mp.setSurface(surface)
                // If video has a white-background intro before greenStartMs, loop manually to greenStartMs
                mp.isLooping = (greenStartMs <= 0L)
                mp.setVolume(0f, 0f)

                mp.setOnVideoSizeChangedListener { _, vw, vh ->
                    if (vw > 0 && vh > 0) {
                        videoWidth = vw
                        videoHeight = vh
                        recomputeCenterCrop()
                        requestFrame()
                    }
                }

                mp.setOnSeekCompleteListener { seekedMp ->
                    synchronized(stateLock) {
                        if (seekedMp !== mediaPlayer || !isPrepared || isHostPaused) return@synchronized
                        if (awaitingStandingSeek) {
                            awaitingStandingSeek = false
                            try {
                                if (desiredPlaying) {
                                    pauseAfterFirstFrame = false
                                    applyPlaybackSpeedLocked(seekedMp, desiredSpeed)
                                    if (!seekedMp.isPlaying) {
                                        seekedMp.start()
                                    }
                                } else {
                                    // Latch 1 crisp green-screen frame and then pause cleanly on it
                                    pauseAfterFirstFrame = true
                                    if (!seekedMp.isPlaying) {
                                        seekedMp.start()
                                    }
                                }
                            } catch (e: Throwable) {
                                Log.w(TAG_MASCOT_GL, "onSeekComplete start failed: ${e.message}")
                            }
                        }
                    }
                    requestFrame()
                }

                mp.setOnCompletionListener { completedMp ->
                    synchronized(stateLock) {
                        if (completedMp !== mediaPlayer || !isPrepared || isHostPaused || !desiredPlaying) {
                            return@synchronized
                        }
                        try {
                            awaitingStandingSeek = true
                            seekToGreenStandingFrameLocked(completedMp)
                        } catch (e: Throwable) {
                            Log.w(TAG_MASCOT_GL, "loop restart failed: ${e.message}")
                        }
                    }
                }

                mp.setOnPreparedListener { preparedMp ->
                    synchronized(stateLock) {
                        if (preparedMp !== mediaPlayer) return@synchronized
                        isPrepared = true
                        if (preparedMp.videoWidth > 0 && preparedMp.videoHeight > 0) {
                            videoWidth = preparedMp.videoWidth
                            videoHeight = preparedMp.videoHeight
                            recomputeCenterCrop()
                        }
                        preparedMp.setVolume(0f, 0f)
                        preparedMp.isLooping = (standingGreenFrameMs <= 0L)
                        if (!isHostPaused) {
                            if (standingGreenFrameMs > 0L) {
                                awaitingStandingSeek = true
                                pauseAfterFirstFrame = !desiredPlaying
                                seekToGreenStandingFrameLocked(preparedMp)
                            } else if (desiredPlaying) {
                                pauseAfterFirstFrame = false
                                applyPlaybackSpeedLocked(preparedMp, desiredSpeed)
                                try {
                                    preparedMp.start()
                                } catch (e: Throwable) {
                                    Log.w(TAG_MASCOT_GL, "start() failed: ${e.message}")
                                }
                            } else {
                                // Video is green-screen from 0ms: latch frame 0 cleanly
                                pauseAfterFirstFrame = true
                                try {
                                    preparedMp.start()
                                } catch (e: Throwable) {
                                    Log.w(TAG_MASCOT_GL, "first-frame latch failed: ${e.message}")
                                }
                            }
                        }
                    }
                    requestFrame()
                }

                mp.setOnErrorListener { _, what, extra ->
                    Log.w(TAG_MASCOT_GL, "MediaPlayer error ($what, $extra) on $assetToLoad")
                    synchronized(stateLock) {
                        isPrepared = false
                        awaitingStandingSeek = false
                    }
                    true
                }

                synchronized(stateLock) {
                    mediaPlayer = mp
                }
                mp.prepareAsync()
            } catch (t: Throwable) {
                Log.e(TAG_MASCOT_GL, "Failed preparing MediaPlayer for $assetToLoad: ${t.message}", t)
                synchronized(stateLock) {
                    releaseMediaPlayerLocked()
                }
            } finally {
                try {
                    afd?.close()
                } catch (_: Throwable) {
                }
            }
        }

        private fun seekToGreenStandingFrameLocked(mp: MediaPlayer) {
            val targetMs = standingGreenFrameMs.coerceAtLeast(0L)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    mp.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST)
                } else {
                    mp.seekTo(targetMs.toInt())
                }
            } catch (_: Throwable) {
            }
        }

        private fun pauseOnCleanStandingFrame() {
            synchronized(stateLock) {
                val mp = mediaPlayer ?: return
                if (!isPrepared || desiredPlaying) return
                try {
                    // Stay cleanly paused on the latched green-screen frame (NEVER jump back to white frame 0)
                    if (mp.isPlaying) {
                        mp.pause()
                    }
                } catch (_: Throwable) {
                }
            }
            requestFrame()
        }

        private fun applyPlaybackStateLocked(mp: MediaPlayer) {
            try {
                if (desiredPlaying) {
                    pauseAfterFirstFrame = false
                    awaitingStandingSeek = false
                    applyPlaybackSpeedLocked(mp, desiredSpeed)
                    if (standingGreenFrameMs > 0L && mp.currentPosition < standingGreenFrameMs) {
                        awaitingStandingSeek = true
                        seekToGreenStandingFrameLocked(mp)
                    } else if (!mp.isPlaying) {
                        mp.start()
                    }
                } else {
                    if (mp.isPlaying) {
                        mp.pause()
                    }
                    // Keep the rabbit calmly posed on a verified green-screen frame (never seek to white 0ms)
                    if (standingGreenFrameMs > 0L) {
                        awaitingStandingSeek = true
                        pauseAfterFirstFrame = true
                        seekToGreenStandingFrameLocked(mp)
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG_MASCOT_GL, "applyPlaybackStateLocked error: ${t.message}")
            }
        }

        private fun applyPlaybackSpeedLocked(mp: MediaPlayer, speed: Float) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    val params = mp.playbackParams ?: PlaybackParams()
                    if (abs(params.speed - speed) > 0.02f) {
                        params.speed = speed
                        mp.playbackParams = params
                    }
                } catch (t: Throwable) {
                    Log.w(TAG_MASCOT_GL, "Unable to update playback speed ($speed): ${t.message}")
                }
            }
        }

        private fun recomputeCenterCrop() {
            val viewAspect = surfaceWidth.toFloat() / max(1, surfaceHeight).toFloat()
            val videoAspect = videoWidth.toFloat() / max(1, videoHeight).toFloat()
            if (videoAspect > viewAspect) {
                cropScaleX = (viewAspect / videoAspect).coerceIn(0.45f, 1.0f)
                cropScaleY = 1.0f
            } else {
                cropScaleX = 1.0f
                // Center-crop 9:16 video smoothly without slicing the rabbit's ears or feet
                cropScaleY = (videoAspect / viewAspect).coerceIn(0.68f, 1.0f)
            }
        }

        fun releaseMediaPlayer() {
            synchronized(stateLock) {
                prepareGeneration++
                releaseMediaPlayerLocked()
            }
        }

        fun releaseGlResources() {
            synchronized(stateLock) {
                prepareGeneration++
                releaseMediaPlayerLocked()
                releaseSurfaceLocked()
                if (oesTextureId != 0) {
                    try {
                        GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
                    } catch (_: Throwable) {
                    }
                    oesTextureId = 0
                }
                if (programId != 0) {
                    try {
                        GLES20.glDeleteProgram(programId)
                    } catch (_: Throwable) {
                    }
                    programId = 0
                }
            }
        }

        private fun releaseMediaPlayerLocked() {
            val mp = mediaPlayer
            mediaPlayer = null
            isPrepared = false
            pauseAfterFirstFrame = false
            awaitingStandingSeek = false
            if (mp != null) {
                try {
                    if (mp.isPlaying) {
                        mp.stop()
                    }
                } catch (_: Throwable) {
                }
                try {
                    mp.setSurface(null)
                } catch (_: Throwable) {
                }
                try {
                    mp.reset()
                } catch (_: Throwable) {
                }
                try {
                    mp.release()
                } catch (_: Throwable) {
                }
            }
        }

        private fun releaseSurfaceLocked() {
            try {
                surfaceTexture?.setOnFrameAvailableListener(null)
            } catch (_: Throwable) {
            }
            try {
                decoderSurface?.release()
            } catch (_: Throwable) {
            }
            decoderSurface = null
            try {
                surfaceTexture?.release()
            } catch (_: Throwable) {
            }
            surfaceTexture = null
        }

        private fun compileShader(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            if (shader == 0) return 0
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val compiled = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
            if (compiled[0] == 0) {
                Log.e(TAG_MASCOT_GL, "Shader compile error: ${GLES20.glGetShaderInfoLog(shader)}")
                GLES20.glDeleteShader(shader)
                return 0
            }
            return shader
        }

        private fun buildProgram(vertexSource: String, fragmentSource: String): Int {
            val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
            if (vs == 0) return 0
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
            if (fs == 0) {
                GLES20.glDeleteShader(vs)
                return 0
            }
            val program = GLES20.glCreateProgram()
            if (program == 0) {
                GLES20.glDeleteShader(vs)
                GLES20.glDeleteShader(fs)
                return 0
            }
            GLES20.glAttachShader(program, vs)
            GLES20.glAttachShader(program, fs)
            GLES20.glLinkProgram(program)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            if (linkStatus[0] == 0) {
                Log.e(TAG_MASCOT_GL, "Program link error: ${GLES20.glGetProgramInfoLog(program)}")
                GLES20.glDeleteProgram(program)
                return 0
            }
            return program
        }

        companion object {
            // Slight safe quad margin (0.86) allows GPU squash-and-stretch (1.16x) and pendulum sway (+-24 deg)
            // without ever clipping against the GLSurfaceView bounds.
            private val QUAD_COORDS = floatArrayOf(
                -0.86f, -0.86f,
                 0.86f, -0.86f,
                -0.86f,  0.86f,
                 0.86f,  0.86f
            )

            private val TEX_COORDS = floatArrayOf(
                0.0f, 0.0f,
                1.0f, 0.0f,
                0.0f, 1.0f,
                1.0f, 1.0f
            )

            private const val VERTEX_SHADER_SRC = """
                attribute vec2 aPosition;
                attribute vec2 aTexCoord;
                uniform mat4 uSTMatrix;
                uniform vec2 uCropScale;
                uniform vec3 uTransform;
                uniform vec2 uRotation;
                uniform vec2 uPivotAndFlip;
                varying vec2 vTexCoord;
                varying vec2 vRawUv;
                varying vec2 vCornerTL;
                varying vec2 vCornerTR;
                varying vec2 vCornerBL;
                varying vec2 vCornerBR;

                vec2 mapUv(vec2 uv) {
                    vec2 centered = (uv - vec2(0.5, 0.5)) * uCropScale + vec2(0.5, 0.5);
                    return (uSTMatrix * vec4(centered, 0.0, 1.0)).xy;
                }

                void main() {
                    // Apply GPU squash-and-stretch, horizontal peek flip, and pendulum rotation around dynamic pivot
                    // (feet pivot = -0.86 when grounded; top-head pivot = +0.58 when lifted off the floor)
                    float pivotY = uPivotAndFlip.x;
                    float flipX = uPivotAndFlip.y;
                    vec2 localPos = vec2(aPosition.x * flipX, aPosition.y - pivotY);
                    vec2 scaled = vec2(localPos.x * uTransform.x, localPos.y * uTransform.y);
                    float c = uRotation.x;
                    float s = uRotation.y;
                    vec2 rotated = vec2(
                        scaled.x * c - scaled.y * s,
                        scaled.x * s + scaled.y * c
                    );
                    rotated.y += pivotY + uTransform.z;
                    gl_Position = vec4(rotated, 0.0, 1.0);

                    // Center-crop UV mapping so 9:16 video fills the mascot container cleanly
                    vec2 centeredUv = (aTexCoord - vec2(0.5, 0.5)) * uCropScale + vec2(0.5, 0.5);
                    vRawUv = centeredUv;
                    vTexCoord = (uSTMatrix * vec4(centeredUv, 0.0, 1.0)).xy;

                    // Pre-compute 4 interior corner UV samples for automatic green/white background detection
                    vCornerTL = mapUv(vec2(0.07, 0.07));
                    vCornerTR = mapUv(vec2(0.93, 0.07));
                    vCornerBL = mapUv(vec2(0.07, 0.93));
                    vCornerBR = mapUv(vec2(0.93, 0.93));
                }
            """

            private const val FRAGMENT_SHADER_SRC = """
                #extension GL_OES_EGL_image_external : require
                precision mediump float;

                varying vec2 vTexCoord;
                varying vec2 vRawUv;
                varying vec2 vCornerTL;
                varying vec2 vCornerTR;
                varying vec2 vCornerBL;
                varying vec2 vCornerBR;
                uniform samplerExternalOES sTexture;
                uniform vec3 uKeyColor;
                uniform float uSimilarity;
                uniform float uSmoothness;
                uniform float uSpill;
                uniform float uMoonlightTint;

                vec2 rgbToCbCr(vec3 c) {
                    float cb = -0.168736 * c.r - 0.331264 * c.g + 0.500000 * c.b;
                    float cr =  0.500000 * c.r - 0.418688 * c.g - 0.081312 * c.b;
                    return vec2(cb, cr);
                }

                void main() {
                    // Eliminate vertical black codec border lines along UV edges
                    if (vTexCoord.x < 0.035 || vTexCoord.x > 0.965 ||
                        vTexCoord.y < 0.02 || vTexCoord.y > 0.98 ||
                        vRawUv.x < 0.035 || vRawUv.x > 0.965 ||
                        vRawUv.y < 0.02 || vRawUv.y > 0.98) {
                        discard;
                    }

                    vec4 tex = texture2D(sTexture, vTexCoord);
                    vec3 rgb = tex.rgb;

                    // Inspect the 4 frame corners to detect whether this frame has a green screen
                    // or a solid white studio backdrop (e.g. frame 0 intro before green screen starts)
                    vec3 cTL = texture2D(sTexture, vCornerTL).rgb;
                    vec3 cTR = texture2D(sTexture, vCornerTR).rgb;
                    vec3 cBL = texture2D(sTexture, vCornerBL).rgb;
                    vec3 cBR = texture2D(sTexture, vCornerBR).rgb;
                    vec3 avgCorner = (cTL + cTR + cBL + cBR) * 0.25;
                    float cornerMin = min(avgCorner.r, min(avgCorner.g, avgCorner.b));
                    float cornerMax = max(avgCorner.r, max(avgCorner.g, avgCorner.b));
                    float cornerSat = cornerMax - cornerMin;
                    float cornerGreen = avgCorner.g - max(avgCorner.r, avgCorner.b);
                    bool isWhiteStudioFrame = (cornerMin > 0.84 && cornerSat < 0.10 && cornerGreen < 0.08);

                    float maxRB = max(rgb.r, rgb.b);
                    float greenExcess = rgb.g - maxRB;
                    float alpha = 1.0;

                    if (isWhiteStudioFrame) {
                        // Auto-remove pure white studio background while protecting warm shaded rabbit fur & eyes
                        float pixMin = min(rgb.r, min(rgb.g, rgb.b));
                        float pixMax = max(rgb.r, max(rgb.g, rgb.b));
                        float pixSat = pixMax - pixMin;
                        float distToWhite = length(rgb - avgCorner);

                        // Elliptical core guard protects bright white eye catchlights inside the mascot body
                        vec2 coreVec = (vRawUv - vec2(0.50, 0.52)) / vec2(0.24, 0.34);
                        float coreGuard = 1.0 - smoothstep(0.60, 0.96, length(coreVec));

                        float whiteThreshold = mix(0.115, 0.028, coreGuard);
                        float minLumaCutoff = mix(0.905, 0.975, coreGuard);
                        float satCutoff = mix(0.068, 0.024, coreGuard);

                        float isBgDist = 1.0 - smoothstep(whiteThreshold * 0.45, whiteThreshold, distToWhite);
                        float isBgBright = smoothstep(minLumaCutoff - 0.03, minLumaCutoff + 0.015, pixMin);
                        float isBgNeutral = 1.0 - smoothstep(satCutoff * 0.65, satCutoff * 1.25, pixSat);
                        float whiteBgMask = isBgDist * isBgBright * isBgNeutral;
                        alpha = clamp(1.0 - whiteBgMask, 0.0, 1.0);
                    } else {
                        // Standard #00FF00 green-screen chroma key in YCbCr chroma space
                        vec2 keyCbCr = rgbToCbCr(uKeyColor);
                        vec2 pixCbCr = rgbToCbCr(rgb);
                        float chromaDist = distance(pixCbCr, keyCbCr);

                        float maskChroma = smoothstep(uSimilarity, uSimilarity + uSmoothness, chromaDist);
                        float maskGreen = 1.0 - smoothstep(0.055, 0.23, greenExcess);
                        alpha = clamp(max(maskChroma, maskGreen * 0.86), 0.0, 1.0);

                        if (greenExcess > 0.20 && chromaDist < uSimilarity + uSmoothness * 0.70) {
                            alpha = min(alpha, smoothstep(uSimilarity * 0.85, uSimilarity + uSmoothness, chromaDist));
                        }
                    }

                    // Soft feather on the inner 0.015 margin next to clipped border so edges stay razor-clean
                    float borderFadeX = smoothstep(0.035, 0.050, vTexCoord.x) * smoothstep(0.035, 0.050, 1.0 - vTexCoord.x);
                    float borderFadeY = smoothstep(0.020, 0.035, vTexCoord.y) * smoothstep(0.020, 0.035, 1.0 - vTexCoord.y);
                    alpha *= borderFadeX * borderFadeY;

                    if (alpha < 0.02) {
                        discard;
                    }

                    // Automatic green-spill desaturation on fur edges for zero green halo
                    float spillAmount = isWhiteStudioFrame ? 0.0 : (smoothstep(0.0, 0.26, greenExcess) * uSpill);
                    float luma = dot(rgb, vec3(0.299, 0.587, 0.114));
                    float neutralGreen = min(rgb.g, maxRB * 1.01 + 0.012);
                    vec3 cleanRgb = vec3(
                        rgb.r + spillAmount * 0.028,
                        mix(rgb.g, neutralGreen, spillAmount),
                        rgb.b + spillAmount * 0.028
                    );
                    // Subtle edge desaturation when alpha is partial to keep white fur pristine
                    float edgeFactor = (1.0 - alpha) * 0.45;
                    cleanRgb = mix(cleanRgb, vec3(luma), edgeFactor * spillAmount);

                    // Optional cool-blue moonlight wash during Sleepy Mode
                    if (uMoonlightTint > 0.01) {
                        vec3 moonWash = vec3(cleanRgb.r * 0.78, cleanRgb.g * 0.86, min(1.0, cleanRgb.b * 1.12 + 0.06));
                        cleanRgb = mix(cleanRgb, moonWash, clamp(uMoonlightTint, 0.0, 0.65));
                    }

                    // Premultiplied alpha for crisp translucent compositing over the UI
                    gl_FragColor = vec4(clamp(cleanRgb, 0.0, 1.0) * alpha, alpha);
                }
            """
        }
    }
}

/**
 * Zero-EGL real-time MP4 Chroma-Key Video View used automatically on Android Emulators
 * (`goldfish` / `ranchu` / `cuttlefish` / `EGL_emulation`) so `SurfaceTexture.updateTexImage()`
 * never triggers `EGL_BAD_ATTRIBUTE (0x32c0)`.
 *
 * Decodes ONLY the real `assets/mascots/Rabbit_dance.mp4` frames via `MediaExtractor` +
 * `MediaCodec` (`surface = null`, pure YUV420 Image buffers) + `MediaMetadataRetriever` frame-0 latch,
 * applying the exact same UV edge border clipping, `#00FF00` YCbCr chroma-key removal, fur-edge
 * green-spill desaturation, moonlight sleep wash, and 60fps procedural transforms.
 */
internal class SoftwareChromaKeyVideoView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs), MascotChromaVideoSurface {

    private val appContext = context.applicationContext
    private val stateLock = Object()
    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dstRect = RectF()
    private val srcRect = Rect()

    private var activeAssetPath: String = MascotAssetScanner.resolveMascotAsset(
        appContext,
        MascotAssetScanner.DEFAULT_MASCOT_ASSET
    )
    @Volatile
    private var desiredPlaying: Boolean = false
    @Volatile
    private var desiredSpeed: Float = 1.0f
    @Volatile
    private var isHostPaused: Boolean = false
    @Volatile
    private var isReleased: Boolean = false
    @Volatile
    private var assetVersion: Int = 1

    @Volatile
    private var visualScaleX: Float = 1.0f
    @Volatile
    private var visualScaleY: Float = 1.0f
    @Volatile
    private var visualRotationDeg: Float = 0f
    @Volatile
    private var visualBounceOffsetY: Float = 0f
    @Volatile
    private var visualPivotNormY: Float = -0.86f
    @Volatile
    private var visualFlipScaleX: Float = 1.0f
    @Volatile
    private var visualMoonlightTint: Float = 0.0f
    private var appliedMoonlightTint: Float = -1f

    @Volatile
    private var currentFrameBitmap: Bitmap? = null
    @Volatile
    private var standingFrameBitmap: Bitmap? = null

    private var workerThread: Thread? = null

    init {
        setWillNotDraw(false)
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        if (!Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            startWorkerIfNeeded()
        }
    }

    override fun setVideoAssetPath(assetPath: String) {
        val resolved = MascotAssetScanner.resolveMascotAsset(appContext, assetPath)
        synchronized(stateLock) {
            if (resolved != activeAssetPath) {
                activeAssetPath = resolved
                assetVersion++
                standingFrameBitmap = null
                stateLock.notifyAll()
            }
        }
    }

    override fun setDancingState(shouldPlay: Boolean, playbackSpeed: Float) {
        val clampedSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
        synchronized(stateLock) {
            val changed = (desiredPlaying != shouldPlay) || (abs(desiredSpeed - clampedSpeed) > 0.02f)
            desiredPlaying = shouldPlay
            desiredSpeed = clampedSpeed
            if (!shouldPlay) {
                standingFrameBitmap?.let { currentFrameBitmap = it }
                postInvalidate()
            }
            if (changed) {
                stateLock.notifyAll()
            }
        }
    }

    override fun setVisualTransform(
        scaleX: Float,
        scaleY: Float,
        rotationDeg: Float,
        bounceOffsetNormY: Float,
        pivotNormY: Float,
        flipScaleX: Float,
        moonlightTint: Float
    ) {
        val nextSx = scaleX.coerceIn(0.65f, 1.45f)
        val nextSy = scaleY.coerceIn(0.65f, 1.45f)
        val nextBounce = bounceOffsetNormY.coerceIn(-0.25f, 0.25f)
        val nextPivot = pivotNormY.coerceIn(-0.90f, 0.72f)
        val nextFlip = flipScaleX.coerceIn(-1.0f, 1.0f).let {
            if (abs(it) < 0.08f) if (it >= 0f) 0.08f else -0.08f else it
        }
        val nextMoon = moonlightTint.coerceIn(0.0f, 1.0f)
        if (
            abs(nextSx - visualScaleX) < 0.0005f &&
            abs(nextSy - visualScaleY) < 0.0005f &&
            abs(rotationDeg - visualRotationDeg) < 0.02f &&
            abs(nextBounce - visualBounceOffsetY) < 0.0005f &&
            abs(nextPivot - visualPivotNormY) < 0.0005f &&
            abs(nextFlip - visualFlipScaleX) < 0.0005f &&
            abs(nextMoon - visualMoonlightTint) < 0.002f
        ) {
            return
        }
        visualScaleX = nextSx
        visualScaleY = nextSy
        visualRotationDeg = rotationDeg
        visualBounceOffsetY = nextBounce
        visualPivotNormY = nextPivot
        visualFlipScaleX = nextFlip
        visualMoonlightTint = nextMoon
        postInvalidate()
    }

    override fun onHostResume() {
        synchronized(stateLock) {
            isHostPaused = false
            stateLock.notifyAll()
        }
        if (!isReleased && !Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            startWorkerIfNeeded()
        }
        postInvalidate()
    }

    override fun onHostPause() {
        synchronized(stateLock) {
            isHostPaused = true
            stateLock.notifyAll()
        }
    }

    override fun releaseResources() {
        synchronized(stateLock) {
            isReleased = true
            desiredPlaying = false
            stateLock.notifyAll()
        }
        try {
            workerThread?.interrupt()
        } catch (_: Throwable) {
        }
        workerThread = null
        currentFrameBitmap = null
        standingFrameBitmap = null
    }

    override fun onDetachedFromWindow() {
        releaseResources()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: AndroidCanvas) {
        super.onDraw(canvas)
        val bmp = currentFrameBitmap ?: standingFrameBitmap ?: return
        if (bmp.isRecycled || width <= 0 || height <= 0) return

        val tint = visualMoonlightTint
        if (abs(tint - appliedMoonlightTint) > 0.015f) {
            appliedMoonlightTint = tint
            drawPaint.colorFilter = if (tint > 0.01f) {
                val blend = tint.coerceIn(0f, 0.65f)
                val rScale = 1f - 0.22f * blend
                val gScale = 1f - 0.14f * blend
                val bScale = 1f + 0.12f * blend
                val bOffset = 15f * blend
                ColorMatrixColorFilter(
                    ColorMatrix(
                        floatArrayOf(
                            rScale, 0f, 0f, 0f, 0f,
                            0f, gScale, 0f, 0f, 0f,
                            0f, 0f, bScale, 0f, bOffset,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            } else {
                null
            }
        }

        val w = width.toFloat()
        val h = height.toFloat()
        // Match OpenGL quad margin (0.86) and dynamic pivot mapping (-0.86 -> feet, +0.58 -> top head)
        val drawMargin = 0.07f
        val left = w * drawMargin
        val top = h * drawMargin
        val right = w * (1f - drawMargin)
        val bottom = h * (1f - drawMargin)
        dstRect.set(left, top, right, bottom)

        // Center-crop source frame cleanly inside destination rectangle
        val dstW = dstRect.width()
        val dstH = dstRect.height()
        val viewAspect = dstW / max(1f, dstH)
        val bmpAspect = bmp.width.toFloat() / max(1f, bmp.height.toFloat())
        if (bmpAspect > viewAspect) {
            val cropW = (bmp.height * viewAspect).roundToInt().coerceIn(1, bmp.width)
            val cropLeft = (bmp.width - cropW) / 2
            srcRect.set(cropLeft, 0, cropLeft + cropW, bmp.height)
        } else {
            val cropH = (bmp.width / viewAspect).roundToInt().coerceIn(1, bmp.height)
            val cropTop = (bmp.height - cropH) / 2
            srcRect.set(0, cropTop, bmp.width, cropTop + cropH)
        }

        val pivotX = w * 0.5f
        val pivotY = h * (0.5f - visualPivotNormY * 0.5f)
        val bounceShiftY = -visualBounceOffsetY * (h * 0.5f)

        canvas.save()
        canvas.translate(0f, bounceShiftY)
        canvas.translate(pivotX, pivotY)
        canvas.rotate(visualRotationDeg)
        canvas.scale(visualScaleX * visualFlipScaleX, visualScaleY)
        canvas.translate(-pivotX, -pivotY)
        canvas.drawBitmap(bmp, srcRect, dstRect, drawPaint)
        canvas.restore()
    }

    private fun startWorkerIfNeeded() {
        synchronized(stateLock) {
            if (isReleased || workerThread?.isAlive == true) return
            val thread = Thread({ runDecoderLoop() }, "mascot-sw-chroma").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }
            workerThread = thread
            thread.start()
        }
    }

    private fun runDecoderLoop() {
        var loadedVersion = -1
        while (!isReleased && !Thread.currentThread().isInterrupted) {
            val assetNow: String
            val versionNow: Int
            synchronized(stateLock) {
                assetNow = activeAssetPath
                versionNow = assetVersion
            }

            // 1. Ensure crisp frame-0 standing bitmap is loaded for the active MP4 asset
            if (loadedVersion != versionNow || standingFrameBitmap == null) {
                val frame0 = decodeStandingFrameZero(assetNow)
                if (frame0 != null) {
                    standingFrameBitmap = frame0
                    if (!desiredPlaying || currentFrameBitmap == null) {
                        currentFrameBitmap = frame0
                        postInvalidate()
                    }
                }
                loadedVersion = versionNow
            }

            // 2. Sleep with 0% CPU while paused or host backgrounded
            val shouldRunPlayback: Boolean
            synchronized(stateLock) {
                if (!isReleased && (!desiredPlaying || isHostPaused)) {
                    standingFrameBitmap?.let { currentFrameBitmap = it }
                    postInvalidate()
                    try {
                        stateLock.wait(500L)
                    } catch (_: InterruptedException) {
                        return
                    }
                }
                shouldRunPlayback = !isReleased && desiredPlaying && !isHostPaused && assetVersion == loadedVersion
            }

            if (shouldRunPlayback) {
                streamChromaKeyFrames(assetNow, loadedVersion)
            }
        }
    }

    private fun decodeStandingFrameZero(assetPath: String): Bitmap? {
        if (!MascotAssetScanner.isAssetValidMp4(appContext, assetPath)) return null
        val greenStartMs = MascotAssetScanner.findFirstGreenScreenTimeMs(appContext, assetPath)
        val targetUs = greenStartMs * 1000L
        val retriever = MediaMetadataRetriever()
        var afd: AssetFileDescriptor? = null
        return try {
            afd = appContext.assets.openFd(assetPath)
            retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            val rawFrame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    targetUs,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    216,
                    384
                )
            } else {
                retriever.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST)?.let { src ->
                    val scaled = Bitmap.createScaledBitmap(src, 180, 320, true)
                    if (scaled !== src) src.recycle()
                    scaled
                }
            } ?: return null

            val w = rawFrame.width
            val h = rawFrame.height
            val pixels = IntArray(w * h)
            rawFrame.getPixels(pixels, 0, w, 0, 0, w, h)
            rawFrame.recycle()
            chromaKeyRgbBufferInPlace(pixels, w, h)
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, w, 0, 0, w, h)
            }
        } catch (t: Throwable) {
            Log.w(TAG_MASCOT_GL, "Software standing-frame decode skipped for $assetPath: ${t.message}")
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
            try {
                afd?.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun streamChromaKeyFrames(assetPath: String, expectedVersion: Int) {
        if (!MascotAssetScanner.isAssetValidMp4(appContext, assetPath)) {
            sleepQuietly(150L)
            return
        }

        var afd: AssetFileDescriptor? = null
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        var bufA: Bitmap? = null
        var bufB: Bitmap? = null
        var useBufA = true
        var pixelScratch: IntArray? = null
        var decodedAnyYuvFrame = false

        try {
            afd = appContext.assets.openFd(assetPath)
            extractor = MediaExtractor()
            extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)

            var videoTrackIndex = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    videoTrackIndex = i
                    videoFormat = fmt
                    break
                }
            }
            if (videoTrackIndex < 0 || videoFormat == null) return
            extractor.selectTrack(videoTrackIndex)

            val mime = videoFormat.getString(MediaFormat.KEY_MIME) ?: return
            videoFormat.setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )

            codec = MediaCodec.createDecoderByType(mime)
            // surface = null ensures zero SurfaceTexture / zero EGLImage / zero EGL_emulation calls
            codec.configure(videoFormat, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputEos = false
            var basePtsUs = -1L
            var baseWallMs = 0L

            while (!isReleased && desiredPlaying && !isHostPaused && assetVersion == expectedVersion) {
                if (!inputEos) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputEos = true
                            } else {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    sampleSize,
                                    extractor.sampleTime,
                                    0
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 12_000L)
                if (outIdx >= 0) {
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val outputImage = try {
                        codec.getOutputImage(outIdx)
                    } catch (_: Throwable) {
                        null
                    }

                    if (outputImage != null) {
                        decodedAnyYuvFrame = true
                        val srcW = outputImage.width
                        val srcH = outputImage.height
                        if (srcW > 0 && srcH > 0) {
                            val scale = min(1f, min(180f / srcW, 320f / srcH))
                            val dstW = max(2, (srcW * scale).roundToInt())
                            val dstH = max(2, (srcH * scale).roundToInt())

                            val scratch = if (pixelScratch == null || pixelScratch.size != dstW * dstH) {
                                IntArray(dstW * dstH).also { pixelScratch = it }
                            } else {
                                pixelScratch
                            }

                            convertYuvImageToChromaKeyPixels(outputImage, scratch, dstW, dstH)

                            val targetBmp = if (useBufA) {
                                if (bufA == null || bufA.width != dstW || bufA.height != dstH) {
                                    bufA = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
                                }
                                bufA
                            } else {
                                if (bufB == null || bufB.width != dstW || bufB.height != dstH) {
                                    bufB = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
                                }
                                bufB
                            }
                            useBufA = !useBufA

                            targetBmp.setPixels(scratch, 0, dstW, 0, 0, dstW, dstH)
                            currentFrameBitmap = targetBmp
                            postInvalidate()

                            // Pace video smoothly by presentation timestamp and music speed (battery-friendly ~22fps cap)
                            val ptsUs = bufferInfo.presentationTimeUs
                            val nowMs = SystemClock.uptimeMillis()
                            if (basePtsUs < 0L || ptsUs < basePtsUs) {
                                basePtsUs = ptsUs
                                baseWallMs = nowMs
                                sleepQuietly(42L)
                            } else {
                                val expectedElapsedMs = ((ptsUs - basePtsUs) / 1000.0 / desiredSpeed.coerceIn(0.5f, 2.0f)).toLong()
                                val waitMs = (baseWallMs + expectedElapsedMs) - nowMs
                                if (waitMs in 2L..95L) {
                                    sleepQuietly(waitMs.coerceAtLeast(42L))
                                } else {
                                    sleepQuietly(45L)
                                    basePtsUs = ptsUs
                                    baseWallMs = SystemClock.uptimeMillis()
                                }
                            }
                        }
                        try {
                            outputImage.close()
                        } catch (_: Throwable) {
                        }
                    }

                    codec.releaseOutputBuffer(outIdx, false)

                    if (isEos) {
                        // Seamless loop from frame 0
                        extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        codec.flush()
                        inputEos = false
                        basePtsUs = -1L
                        if (!decodedAnyYuvFrame) {
                            break
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG_MASCOT_GL, "Software MediaCodec stream fallback: ${t.message}")
        } finally {
            try {
                codec?.stop()
            } catch (_: Throwable) {
            }
            try {
                codec?.release()
            } catch (_: Throwable) {
            }
            try {
                extractor?.release()
            } catch (_: Throwable) {
            }
            try {
                afd?.close()
            } catch (_: Throwable) {
            }
        }

        // Fallback if a device codec does not expose YUV output images: step cleanly with MediaMetadataRetriever
        if (!decodedAnyYuvFrame && !isReleased && desiredPlaying && !isHostPaused && assetVersion == expectedVersion) {
            streamWithRetrieverFallback(assetPath, expectedVersion)
        }
    }

    private fun streamWithRetrieverFallback(assetPath: String, expectedVersion: Int) {
        val retriever = MediaMetadataRetriever()
        var afd: AssetFileDescriptor? = null
        try {
            afd = appContext.assets.openFd(assetPath)
            retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(1_000L) ?: 10_000L
            var timeMs = 0L
            var reusablePixels: IntArray? = null
            var reusableOutBmp: Bitmap? = null
            val targetW = if (HybridPerformanceGuard.isLowRamDevice()) 144 else 180
            val targetH = if (HybridPerformanceGuard.isLowRamDevice()) 256 else 320
            while (!isReleased && desiredPlaying && !isHostPaused && assetVersion == expectedVersion) {
                val ecoOrLowRam = HybridPerformanceGuard.isEcoModeActive(appContext) || HybridPerformanceGuard.isLowRamDevice()
                val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        timeMs * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        targetW,
                        targetH
                    )
                } else {
                    retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
                if (frame != null) {
                    val w = frame.width
                    val h = frame.height
                    val neededSize = w * h
                    val pixels = if (reusablePixels != null && reusablePixels.size == neededSize) {
                        reusablePixels
                    } else {
                        IntArray(neededSize).also { reusablePixels = it }
                    }
                    frame.getPixels(pixels, 0, w, 0, 0, w, h)
                    frame.recycle()
                    chromaKeyRgbBufferInPlace(pixels, w, h)
                    val outBmp = if (reusableOutBmp != null && !reusableOutBmp.isRecycled && reusableOutBmp.width == w && reusableOutBmp.height == h) {
                        reusableOutBmp
                    } else {
                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { reusableOutBmp = it }
                    }
                    outBmp.setPixels(pixels, 0, w, 0, 0, w, h)
                    currentFrameBitmap = outBmp
                    postInvalidate()
                }
                val frameSleepMs = if (ecoOrLowRam) 115L else 75L
                val stepMs = (frameSleepMs * desiredSpeed.coerceIn(0.5f, 2.0f)).toLong().coerceIn(50L, 180L)
                timeMs = (timeMs + stepMs) % durationMs
                sleepQuietly(frameSleepMs)
            }
        } catch (_: Throwable) {
            sleepQuietly(180L)
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
            try {
                afd?.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    companion object {
        private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        private fun chromaKeyRgbPixel(r: Float, g: Float, b: Float, u: Float, v: Float): Int {
            // Eliminate vertical black codec border lines along UV edges
            if (u < 0.035f || u > 0.965f || v < 0.02f || v > 0.98f) {
                return 0
            }

            // Compute chroma distance to bright green (#00FF00) in YCbCr chroma space
            val cb = -0.168736f * r - 0.331264f * g + 0.500000f * b
            val cr = 0.500000f * r - 0.418688f * g - 0.081312f * b
            val dCb = cb + 0.331264f
            val dCr = cr + 0.418688f
            val chromaDist = sqrt(dCb * dCb + dCr * dCr)

            val maxRB = max(r, b)
            val greenExcess = g - maxRB

            val maskChroma = smoothstep(0.34f, 0.48f, chromaDist)
            val maskGreen = 1f - smoothstep(0.055f, 0.23f, greenExcess)
            var alpha = max(maskChroma, maskGreen * 0.86f).coerceIn(0f, 1f)

            if (greenExcess > 0.20f && chromaDist < 0.438f) {
                alpha = min(alpha, smoothstep(0.289f, 0.48f, chromaDist))
            }

            val borderFadeX = smoothstep(0.035f, 0.050f, u) * smoothstep(0.035f, 0.050f, 1f - u)
            val borderFadeY = smoothstep(0.020f, 0.035f, v) * smoothstep(0.020f, 0.035f, 1f - v)
            alpha *= borderFadeX * borderFadeY

            if (alpha < 0.02f) {
                return 0
            }

            // Automatic green-spill desaturation on fur edges for zero green halo
            val spillAmount = smoothstep(0f, 0.26f, greenExcess) * 0.94f
            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            val neutralGreen = min(g, maxRB * 1.01f + 0.012f)
            var cleanR = r + spillAmount * 0.028f
            var cleanG = g + (neutralGreen - g) * spillAmount
            var cleanB = b + spillAmount * 0.028f

            val edgeMix = (1f - alpha) * 0.45f * spillAmount
            cleanR += (luma - cleanR) * edgeMix
            cleanG += (luma - cleanG) * edgeMix
            cleanB += (luma - cleanB) * edgeMix

            val outA = (alpha * 255f).toInt().coerceIn(0, 255)
            val outR = (cleanR.coerceIn(0f, 1f) * 255f).toInt()
            val outG = (cleanG.coerceIn(0f, 1f) * 255f).toInt()
            val outB = (cleanB.coerceIn(0f, 1f) * 255f).toInt()
            return (outA shl 24) or (outR shl 16) or (outG shl 8) or outB
        }

        internal fun chromaKeyRgbBufferInPlace(pixels: IntArray, width: Int, height: Int) {
            val invW = 1f / max(1, width - 1)
            val invH = 1f / max(1, height - 1)
            val hasWhiteCorners = detectWhiteStudioCorners(pixels, width, height)
            var idx = 0
            for (y in 0 until height) {
                val v = y * invH
                if (v < 0.02f || v > 0.98f) {
                    for (x in 0 until width) {
                        pixels[idx++] = 0
                    }
                    continue
                }
                for (x in 0 until width) {
                    val u = x * invW
                    val px = pixels[idx]
                    if (u < 0.035f || u > 0.965f) {
                        pixels[idx++] = 0
                    } else if (hasWhiteCorners) {
                        // Preserve RGB pixels cleanly first; border-connected flood fill removes studio white below
                        pixels[idx++] = (0xFF shl 24) or (px and 0x00FFFFFF)
                    } else {
                        val r = ((px ushr 16) and 0xFF) / 255f
                        val g = ((px ushr 8) and 0xFF) / 255f
                        val b = (px and 0xFF) / 255f
                        pixels[idx++] = chromaKeyRgbPixel(r, g, b, u, v)
                    }
                }
            }
            if (hasWhiteCorners) {
                removeConnectedWhiteBackgroundInPlace(pixels, width, height)
            }
        }

        private fun detectWhiteStudioCorners(pixels: IntArray, width: Int, height: Int): Boolean {
            if (width < 12 || height < 12) return false
            val pts = arrayOf(
                (width * 0.07f).toInt() to (height * 0.07f).toInt(),
                (width * 0.93f).toInt() to (height * 0.07f).toInt(),
                (width * 0.07f).toInt() to (height * 0.93f).toInt(),
                (width * 0.93f).toInt() to (height * 0.93f).toInt()
            )
            var whiteCount = 0
            for ((cx, cy) in pts) {
                val px = pixels[cy.coerceIn(0, height - 1) * width + cx.coerceIn(0, width - 1)]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val minC = min(r, min(g, b))
                val maxC = max(r, max(g, b))
                if (minC >= 216 && (maxC - minC) <= 24) {
                    whiteCount++
                }
            }
            return whiteCount >= 3
        }

        /**
         * Fast 4-connected BFS flood-fill starting from the cropped frame borders that removes 100%
         * of exterior solid white studio background pixels while leaving interior rabbit fur and
         * white eye highlights completely intact.
         */
        private fun removeConnectedWhiteBackgroundInPlace(pixels: IntArray, width: Int, height: Int) {
            val total = width * height
            val visited = BooleanArray(total)
            val queue = IntArray(total)
            var head = 0
            var tail = 0

            val minX = (width * 0.036f).toInt().coerceIn(0, width - 1)
            val maxX = (width * 0.964f).toInt().coerceIn(0, width - 1)
            val minY = (height * 0.022f).toInt().coerceIn(0, height - 1)
            val maxY = (height * 0.978f).toInt().coerceIn(0, height - 1)

            fun isStudioWhite(px: Int): Boolean {
                if ((px ushr 24) == 0) return true
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val minC = min(r, min(g, b))
                val maxC = max(r, max(g, b))
                return minC >= 224 && (maxC - minC) <= 22
            }

            fun enqueueIfWhite(x: Int, y: Int) {
                if (x < minX || x > maxX || y < minY || y > maxY) return
                val i = y * width + x
                if (visited[i]) return
                if (isStudioWhite(pixels[i])) {
                    visited[i] = true
                    queue[tail++] = i
                }
            }

            for (x in minX..maxX) {
                enqueueIfWhite(x, minY)
                enqueueIfWhite(x, maxY)
            }
            for (y in minY..maxY) {
                enqueueIfWhite(minX, y)
                enqueueIfWhite(maxX, y)
            }

            while (head < tail) {
                val cur = queue[head++]
                pixels[cur] = 0
                val cx = cur % width
                val cy = cur / width
                if (cx > minX) enqueueIfWhite(cx - 1, cy)
                if (cx < maxX) enqueueIfWhite(cx + 1, cy)
                if (cy > minY) enqueueIfWhite(cx, cy - 1)
                if (cy < maxY) enqueueIfWhite(cx, cy + 1)
            }

            // Soft 1-pixel anti-alias feather on boundary pixels touching cleared background
            for (y in (minY + 1) until maxY) {
                val rowOff = y * width
                for (x in (minX + 1) until maxX) {
                    val i = rowOff + x
                    val px = pixels[i]
                    if ((px ushr 24) == 0) continue
                    val touchesTransparent =
                        (pixels[i - 1] ushr 24) == 0 ||
                        (pixels[i + 1] ushr 24) == 0 ||
                        (pixels[i - width] ushr 24) == 0 ||
                        (pixels[i + width] ushr 24) == 0
                    if (touchesTransparent) {
                        val r = (px ushr 16) and 0xFF
                        val g = (px ushr 8) and 0xFF
                        val b = px and 0xFF
                        val minC = min(r, min(g, b))
                        if (minC >= 205) {
                            pixels[i] = (0x88 shl 24) or (px and 0x00FFFFFF)
                        }
                    }
                }
            }
        }

        private fun convertYuvImageToChromaKeyPixels(
            image: Image,
            outPixels: IntArray,
            dstW: Int,
            dstH: Int
        ) {
            val planes = image.planes
            if (planes.size < 3) return
            val srcW = image.width
            val srcH = image.height

            val yBuf = planes[0].buffer
            val uBuf = planes[1].buffer
            val vBuf = planes[2].buffer

            val yRowStride = planes[0].rowStride
            val yPixStride = planes[0].pixelStride
            val uRowStride = planes[1].rowStride
            val uPixStride = planes[1].pixelStride
            val vRowStride = planes[2].rowStride
            val vPixStride = planes[2].pixelStride

            val yLimit = yBuf.limit()
            val uLimit = uBuf.limit()
            val vLimit = vBuf.limit()

            val invDstW = 1f / max(1, dstW - 1)
            val invDstH = 1f / max(1, dstH - 1)

            var outIdx = 0
            for (dy in 0 until dstH) {
                val vNorm = dy * invDstH
                if (vNorm < 0.02f || vNorm > 0.98f) {
                    for (dx in 0 until dstW) {
                        outPixels[outIdx++] = 0
                    }
                    continue
                }
                val sy = ((dy * srcH) / dstH).coerceIn(0, srcH - 1)
                val uvY = sy ushr 1
                val yRowOff = sy * yRowStride
                val uRowOff = uvY * uRowStride
                val vRowOff = uvY * vRowStride

                for (dx in 0 until dstW) {
                    val uNorm = dx * invDstW
                    if (uNorm < 0.035f || uNorm > 0.965f) {
                        outPixels[outIdx++] = 0
                        continue
                    }
                    val sx = ((dx * srcW) / dstW).coerceIn(0, srcW - 1)
                    val uvX = sx ushr 1

                    val yPos = yRowOff + sx * yPixStride
                    val uPos = uRowOff + uvX * uPixStride
                    val vPos = vRowOff + uvX * vPixStride
                    if (yPos >= yLimit || uPos >= uLimit || vPos >= vLimit) {
                        outPixels[outIdx++] = 0
                        continue
                    }

                    val yVal = (yBuf.get(yPos).toInt() and 0xFF)
                    val uVal = (uBuf.get(uPos).toInt() and 0xFF) - 128
                    val vVal = (vBuf.get(vPos).toInt() and 0xFF) - 128

                    // Standard BT.601 YUV -> RGB
                    val yAdj = max(0, yVal - 16) * 1.164f
                    val r = ((yAdj + 1.596f * vVal) / 255f).coerceIn(0f, 1f)
                    val g = ((yAdj - 0.392f * uVal - 0.813f * vVal) / 255f).coerceIn(0f, 1f)
                    val b = ((yAdj + 2.017f * uVal) / 255f).coerceIn(0f, 1f)

                    outPixels[outIdx++] = chromaKeyRgbPixel(r, g, b, uNorm, vNorm)
                }
            }
        }
    }
}

/**
 * Companion breed metadata kept for settings, preferences, and studio gallery compatibility.
 */
enum class CompanionBreed(
    val displayName: String,
    @param:DrawableRes val drawableResId: Int,
    val primaryFur: Color,
    val highlightFur: Color,
    val shadowFur: Color,
    val earColor: Color,
    val muzzlePatch: Color,
    val headphoneAccent: Color,
    val isPenguin: Boolean = false,
    val wearsCrown: Boolean = false,
    val wearsHeadphonesAlways: Boolean = true,
    val isFluffyCassetteMascot: Boolean = false,
    val isTeddyBear: Boolean = false,
    val isLion: Boolean = false,
    val isBunny: Boolean = false,
    val isPolarBear: Boolean = false,
    val isStudioHeadphonesMascot: Boolean = true,
    val cassetteLabel: String = "STUDIO 3D",
    val hatBadgeText: String = "3D DJ",
    val isWhiteFurSubject: Boolean = false
) {
    GOLDEN_LION_DJ(
        displayName = "Golden Lion DJ",
        drawableResId = R.drawable.img_mascot_golden_lion,
        primaryFur = Color(0xFFF9C66B),
        highlightFur = Color(0xFFFFF4D4),
        shadowFur = Color(0xFFD69438),
        earColor = Color(0xFFEA9E34),
        muzzlePatch = Color(0xFFFFF9E8),
        headphoneAccent = Color(0xFF26E7A6),
        isLion = true,
        isStudioHeadphonesMascot = true,
        cassetteLabel = "LION 3D DJ",
        hatBadgeText = "LION"
    ),
    SNOW_BEAR_DJ(
        displayName = "Polar White Teddy",
        drawableResId = R.drawable.img_mascot_white_bear,
        primaryFur = Color(0xFFEFF2F6),
        highlightFur = Color(0xFFFFFFFF),
        shadowFur = Color(0xFFBDC7D5),
        earColor = Color(0xFFE2E7ED),
        muzzlePatch = Color(0xFFFBFDFF),
        headphoneAccent = Color(0xFF00E5FF),
        isPolarBear = true,
        isTeddyBear = true,
        isStudioHeadphonesMascot = true,
        cassetteLabel = "WHITE BEAR 3D",
        hatBadgeText = "POLAR",
        isWhiteFurSubject = true
    ),
    YELLOW_CHICK_DJ(
        displayName = "Fluffy Chick DJ",
        drawableResId = R.drawable.img_mascot_yellow_chick,
        primaryFur = Color(0xFFFFE066),
        highlightFur = Color(0xFFFFF9DB),
        shadowFur = Color(0xFFF59F00),
        earColor = Color(0xFFFF922B),
        muzzlePatch = Color(0xFFFFF3BF),
        headphoneAccent = Color(0xFFFFD43B),
        isStudioHeadphonesMascot = true,
        cassetteLabel = "CHICK 3D DJ",
        hatBadgeText = "CHICK"
    ),
    WHITE_BUNNY_DJ(
        displayName = "Studio Bunny DJ",
        drawableResId = R.drawable.img_mascot_studio_bunny,
        primaryFur = Color(0xFFF7F8FA),
        highlightFur = Color(0xFFFFFFFF),
        shadowFur = Color(0xFFD3D8E2),
        earColor = Color(0xFFFFB2C9),
        muzzlePatch = Color(0xFFFFFFFF),
        headphoneAccent = Color(0xFFFF4081),
        isBunny = true,
        isStudioHeadphonesMascot = true,
        cassetteLabel = "BUNNY 3D DJ",
        hatBadgeText = "BUNNY",
        isWhiteFurSubject = true
    ),
    HONEY_BEAT_TEDDY(
        displayName = "Honey Brown Teddy",
        drawableResId = R.drawable.img_mascot_honey_teddy,
        primaryFur = Color(0xFFF6B24B),
        highlightFur = Color(0xFFFFECB3),
        shadowFur = Color(0xFFC67C1B),
        earColor = Color(0xFFD98A26),
        muzzlePatch = Color(0xFFFFF8E1),
        headphoneAccent = Color(0xFFFFB300),
        isFluffyCassetteMascot = true,
        isTeddyBear = true,
        cassetteLabel = "HONEY TEDDY 3D",
        hatBadgeText = "TEDDY"
    ),
    STRAWBERRY_VIBE_TEDDY(
        displayName = "Berry Pink Teddy",
        drawableResId = R.drawable.img_mascot_pink_teddy,
        primaryFur = Color(0xFFFF7597),
        highlightFur = Color(0xFFFFE4EC),
        shadowFur = Color(0xFFC93B63),
        earColor = Color(0xFFE5537D),
        muzzlePatch = Color(0xFFFFF0F5),
        headphoneAccent = Color(0xFFFF80AB),
        isFluffyCassetteMascot = true,
        isTeddyBear = true,
        cassetteLabel = "PINK TEDDY 3D",
        hatBadgeText = "VIBE"
    ),
    SKY_DJ_PUPPY(
        displayName = "Golden Puppy DJ",
        drawableResId = R.drawable.img_mascot_sky_puppy,
        primaryFur = Color(0xFFF4A259),
        highlightFur = Color(0xFFFFE0B2),
        shadowFur = Color(0xFFC8762E),
        earColor = Color(0xFF8D4E1F),
        muzzlePatch = Color(0xFFFFF8E7),
        headphoneAccent = Color(0xFF40C4FF),
        isFluffyCassetteMascot = true,
        isTeddyBear = false,
        cassetteLabel = "PUPPY 3D DJ",
        hatBadgeText = "PUPPY"
    ),
    BABY_PANDA_DJ(
        displayName = "Baby Panda DJ",
        drawableResId = R.drawable.img_mascot_panda_dj,
        primaryFur = Color(0xFFECEFF1),
        highlightFur = Color(0xFFFFFFFF),
        shadowFur = Color(0xFF263238),
        earColor = Color(0xFF212121),
        muzzlePatch = Color(0xFFFFFFFF),
        headphoneAccent = Color(0xFF69F0AE),
        isFluffyCassetteMascot = true,
        isTeddyBear = true,
        cassetteLabel = "PANDA 3D DJ",
        hatBadgeText = "PANDA",
        isWhiteFurSubject = true
    ),
    MINT_GROOVE_TEDDY(
        displayName = "Mint Groove Teddy",
        drawableResId = R.drawable.img_mascot_mint_teddy,
        primaryFur = Color(0xFF4DB6AC),
        highlightFur = Color(0xFFE0F2F1),
        shadowFur = Color(0xFF00796B),
        earColor = Color(0xFF26A69A),
        muzzlePatch = Color(0xFFF1F8E9),
        headphoneAccent = Color(0xFF64FFDA),
        isFluffyCassetteMascot = true,
        isTeddyBear = true,
        cassetteLabel = "MINT TEDDY 3D",
        hatBadgeText = "GROOVE"
    ),
    ROYAL_KING_PENGUIN(
        displayName = "Royal Penguin DJ",
        drawableResId = R.drawable.img_mascot_royal_penguin,
        primaryFur = Color(0xFF4A148C),
        highlightFur = Color(0xFFBA68C8),
        shadowFur = Color(0xFF1F063D),
        earColor = Color(0xFFFFD700),
        muzzlePatch = Color(0xFFFFF9E6),
        headphoneAccent = Color(0xFFFFD700),
        isPenguin = true,
        wearsCrown = true,
        cassetteLabel = "ROYAL PENGUIN",
        hatBadgeText = "KING"
    ),
    LAVENDER_MIXTAPE_TEDDY(
        displayName = "Mix-Tape Teddy",
        drawableResId = R.drawable.img_mascot_lavender_teddy,
        primaryFur = Color(0xFFB39DDB),
        highlightFur = Color(0xFFEDE7F6),
        shadowFur = Color(0xFF673AB7),
        earColor = Color(0xFF9575CD),
        muzzlePatch = Color(0xFFF3E5F5),
        headphoneAccent = Color(0xFFB388FF),
        isFluffyCassetteMascot = true,
        isTeddyBear = true,
        cassetteLabel = "MIX TAPE 3D",
        hatBadgeText = "PLAY"
    ),
    LAVENDER_PUPPY_TAPE(
        displayName = "Puppy-Tape DJ",
        drawableResId = R.drawable.img_mascot_lavender_puppy,
        primaryFur = Color(0xFFCE93D8),
        highlightFur = Color(0xFFF3E5F5),
        shadowFur = Color(0xFF8E24AA),
        earColor = Color(0xFFAB47BC),
        muzzlePatch = Color(0xFF8D6E63),
        headphoneAccent = Color(0xFFEA80FC),
        isFluffyCassetteMascot = true,
        isTeddyBear = false,
        cassetteLabel = "PUPPY TAPE 3D",
        hatBadgeText = "PLAY"
    ),
    CYBER_NEON_LION(
        displayName = "Cyber Neon Lion",
        drawableResId = R.drawable.img_mascot_golden_lion,
        primaryFur = Color(0xFF00E5FF),
        highlightFur = Color(0xFFE0F7FA),
        shadowFur = Color(0xFF00838F),
        earColor = Color(0xFF00E676),
        muzzlePatch = Color(0xFFFFFFFF),
        headphoneAccent = Color(0xFF00E5FF),
        isLion = true,
        wearsCrown = true,
        isStudioHeadphonesMascot = true,
        cassetteLabel = "CYBER LION",
        hatBadgeText = "CYBER"
    ),
    DISCO_PARTY_BUNNY(
        displayName = "Disco Party Bunny",
        drawableResId = R.drawable.img_mascot_studio_bunny,
        primaryFur = Color(0xFFFF80AB),
        highlightFur = Color(0xFFFFF0F5),
        shadowFur = Color(0xFFC51162),
        earColor = Color(0xFF00E5FF),
        muzzlePatch = Color(0xFFFFFFFF),
        headphoneAccent = Color(0xFFE040FB),
        isBunny = true,
        isStudioHeadphonesMascot = true,
        cassetteLabel = "DISCO BUNNY",
        hatBadgeText = "DISCO",
        isWhiteFurSubject = true
    ),
    BHANGRA_KING_PANDA(
        displayName = "Bhangra King Panda",
        drawableResId = R.drawable.img_mascot_panda_dj,
        primaryFur = Color(0xFFFFD54F),
        highlightFur = Color(0xFFFFF8E1),
        shadowFur = Color(0xFFFF6F00),
        earColor = Color(0xFF212121),
        muzzlePatch = Color(0xFFFFFFFF),
        headphoneAccent = Color(0xFFFF9100),
        isFluffyCassetteMascot = true,
        isTeddyBear = true,
        wearsCrown = true,
        cassetteLabel = "BHANGRA KING",
        hatBadgeText = "BEAT",
        isWhiteFurSubject = true
    ),
    HIPHOP_GOLD_PUPPY(
        displayName = "Hip-Hop Rapper Puppy",
        drawableResId = R.drawable.img_mascot_sky_puppy,
        primaryFur = Color(0xFFFFD700),
        highlightFur = Color(0xFFFFF9C4),
        shadowFur = Color(0xFFF57F17),
        earColor = Color(0xFF6D4C41),
        muzzlePatch = Color(0xFFFFFDE7),
        headphoneAccent = Color(0xFF00E676),
        isFluffyCassetteMascot = true,
        wearsCrown = true,
        cassetteLabel = "RAP PUPPY",
        hatBadgeText = "RAP"
    ),
    ROCKSTAR_CHICK_DJ(
        displayName = "Rockstar Chick DJ",
        drawableResId = R.drawable.img_mascot_yellow_chick,
        primaryFur = Color(0xFFFFAB40),
        highlightFur = Color(0xFFFFE0B2),
        shadowFur = Color(0xFFE65100),
        earColor = Color(0xFFFF1744),
        muzzlePatch = Color(0xFFFFF3E0),
        headphoneAccent = Color(0xFFFF1744),
        isStudioHeadphonesMascot = true,
        cassetteLabel = "ROCK CHICK",
        hatBadgeText = "ROCK"
    ),
    ROYAL_GOLD_TEDDY(
        displayName = "Royal Crown Teddy",
        drawableResId = R.drawable.img_mascot_honey_teddy,
        primaryFur = Color(0xFFFFB300),
        highlightFur = Color(0xFFFFECB3),
        shadowFur = Color(0xFFBF360C),
        earColor = Color(0xFFFF6F00),
        muzzlePatch = Color(0xFFFFF8E1),
        headphoneAccent = Color(0xFFFFD700),
        isFluffyCassetteMascot = true,
        isTeddyBear = true,
        wearsCrown = true,
        cassetteLabel = "ROYAL TEDDY",
        hatBadgeText = "KING"
    ),
    COSMIC_ASTRO_PENGUIN(
        displayName = "Cosmic Astro Penguin",
        drawableResId = R.drawable.img_mascot_royal_penguin,
        primaryFur = Color(0xFF00B0FF),
        highlightFur = Color(0xFF80D8FF),
        shadowFur = Color(0xFF01579B),
        earColor = Color(0xFF00E676),
        muzzlePatch = Color(0xFFE1F5FE),
        headphoneAccent = Color(0xFF00E5FF),
        isPenguin = true,
        wearsCrown = true,
        cassetteLabel = "ASTRO PENGUIN",
        hatBadgeText = "ASTRO"
    ),
    VELVET_BOOMBOX_BEAR(
        displayName = "Velvet Boombox Bear",
        drawableResId = R.drawable.img_mascot_white_bear,
        primaryFur = Color(0xFFB388FF),
        highlightFur = Color(0xFFEDE7F6),
        shadowFur = Color(0xFF4A148C),
        earColor = Color(0xFF7C4DFF),
        muzzlePatch = Color(0xFFFFFFFF),
        headphoneAccent = Color(0xFF69F0AE),
        isPolarBear = true,
        isTeddyBear = true,
        isStudioHeadphonesMascot = true,
        cassetteLabel = "BOOMBOX BEAR",
        hatBadgeText = "BASS",
        isWhiteFurSubject = true
    ),
    SIBERIAN_HUSKY_DJ(
        displayName = "Siberian Husky DJ",
        drawableResId = R.drawable.img_mascot_sky_puppy,
        primaryFur = Color(0xFF607D8B),
        highlightFur = Color(0xFFECEFF1),
        shadowFur = Color(0xFF263238),
        earColor = Color(0xFF37474F),
        muzzlePatch = Color(0xFFFFFFFF),
        headphoneAccent = Color(0xFF00E5FF),
        isFluffyCassetteMascot = true,
        isTeddyBear = false,
        cassetteLabel = "HUSKY 3D DJ",
        hatBadgeText = "HUSKY",
        isWhiteFurSubject = true
    );

    companion object {
        val FEATURED_4_HEROES: List<CompanionBreed>
            get() = listOf(
                WHITE_BUNNY_DJ,
                SKY_DJ_PUPPY,
                HONEY_BEAT_TEDDY,
                BABY_PANDA_DJ
            )

        val FEATURED_STUDIO_ANIMALS: List<CompanionBreed>
            get() = listOf(
                WHITE_BUNNY_DJ,
                GOLDEN_LION_DJ,
                SNOW_BEAR_DJ,
                YELLOW_CHICK_DJ,
                CYBER_NEON_LION,
                DISCO_PARTY_BUNNY,
                ROCKSTAR_CHICK_DJ,
                VELVET_BOOMBOX_BEAR,
                SIBERIAN_HUSKY_DJ
            )

        val FLUFFY_CASSETTE_MASCOTS: List<CompanionBreed>
            get() = listOf(
                HONEY_BEAT_TEDDY,
                STRAWBERRY_VIBE_TEDDY,
                SKY_DJ_PUPPY,
                SIBERIAN_HUSKY_DJ,
                BABY_PANDA_DJ,
                MINT_GROOVE_TEDDY,
                ROYAL_KING_PENGUIN,
                LAVENDER_MIXTAPE_TEDDY,
                LAVENDER_PUPPY_TAPE,
                BHANGRA_KING_PANDA,
                HIPHOP_GOLD_PUPPY,
                ROYAL_GOLD_TEDDY,
                COSMIC_ASTRO_PENGUIN
            )

        val PENGUIN_BREEDS: List<CompanionBreed>
            get() = listOf(ROYAL_KING_PENGUIN, COSMIC_ASTRO_PENGUIN)
    }
}

enum class MascotFurColorPreset(
    val id: String,
    val label: String,
    val furColor: Color?
) {
    ORIGINAL("ORIGINAL", "Original", null),
    GOLDEN_HONEY("GOLDEN_HONEY", "Golden", Color(0xFFF4A259)),
    COCOA_TEDDY("COCOA_TEDDY", "Cocoa", Color(0xFFC67C3B)),
    HUSKY_SILVER("HUSKY_SILVER", "Silver", Color(0xFF78909C)),
    SNOW_WHITE("SNOW_WHITE", "Arctic White", Color(0xFFECEFF1)),
    BERRY_PINK("BERRY_PINK", "Berry Pink", Color(0xFFFF7597)),
    CYBER_CYAN("CYBER_CYAN", "Cyber Cyan", Color(0xFF26C6DA)),
    ROYAL_LAVENDER("ROYAL_LAVENDER", "Lavender", Color(0xFFB39DDB));

    companion object {
        fun fromId(id: String): MascotFurColorPreset =
            entries.find { it.id.equals(id, ignoreCase = true) } ?: ORIGINAL
    }
}

enum class MascotDanceMode(
    val id: String,
    val labelEn: String,
    val labelHi: String,
    val shortBadge: String,
    val accentColor: Color
) {
    AUTO_MIX("AUTO_MIX", "Auto Mix", "Auto Mix", "Auto", Color(0xFF00E5FF)),
    DJ_BOUNCE("DJ_BOUNCE", "DJ Bass Bounce", "DJ Bounce", "DJ", Color(0xFF00E676)),
    BHANGRA_GROOVE("BHANGRA_GROOVE", "Groove Beat", "Groove", "Beat", Color(0xFFFFAB40)),
    SPIN_3D("SPIN_3D", "3D Energy", "3D Spin", "3D", Color(0xFFE040FB)),
    ZERO_G_FLOAT("ZERO_G_FLOAT", "Smooth Float", "Float", "Float", Color(0xFF40C4FF)),
    HEART_DISCO("HEART_DISCO", "Party Vibe", "Party", "Party", Color(0xFFFF4081)),
    PATROL_WALK("PATROL_WALK", "Stage Bounce", "Stage", "Stage", Color(0xFF69F0AE)),
    TRAMPOLINE_ACROBAT("TRAMPOLINE_ACROBAT", "High Jump", "High Jump", "Jump", Color(0xFFFFD54F));

    companion object {
        fun fromId(id: String): MascotDanceMode =
            entries.find { it.id.equals(id, ignoreCase = true) } ?: AUTO_MIX
    }
}

enum class MascotAuraEffect(
    val id: String,
    val labelEn: String,
    val labelHi: String,
    val primaryColor: Color,
    val secondaryColor: Color
) {
    NEON_DJ("NEON_DJ", "Neon Notes", "Neon Notes", Color(0xFF00E5FF), Color(0xFF00E676)),
    HEART_SHOWER("HEART_SHOWER", "Pink Sparkle", "Pink Sparkle", Color(0xFFFF4081), Color(0xFFFF80AB)),
    STAR_GALAXY("STAR_GALAXY", "Gold Notes", "Gold Notes", Color(0xFFFFD54F), Color(0xFFFFAB40)),
    FIRE_BEAT("FIRE_BEAT", "Sunset Glow", "Sunset Glow", Color(0xFFFF6D00), Color(0xFFFFD600)),
    RAINBOW_HALO("RAINBOW_HALO", "Prism Notes", "Prism Notes", Color(0xFFE040FB), Color(0xFF00E5FF)),
    LIGHTNING_BASS("LIGHTNING_BASS", "Mint Pulse", "Mint Pulse", Color(0xFF00E676), Color(0xFF18FFFF));

    companion object {
        fun fromId(id: String): MascotAuraEffect =
            entries.find { it.id.equals(id, ignoreCase = true) } ?: NEON_DJ
    }
}

/**
 * Lightweight bitmap cache retained for studio thumbnail lookup compatibility.
 */
internal object MascotTransparentBitmapCache {
    private val studioCardCache = LruCache<Int, ImageBitmap>(14)

    fun getCachedStudioCardSync(resId: Int): ImageBitmap? = studioCardCache.get(resId)

    suspend fun getOrLoadStudioCardBitmap(
        context: Context,
        breed: CompanionBreed
    ): ImageBitmap? = withContext(Dispatchers.IO) {
        studioCardCache.get(breed.drawableResId)?.let { return@withContext it }
        try {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = 4
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val decoded = BitmapFactory.decodeResource(context.resources, breed.drawableResId, opts)
                ?: return@withContext null
            val imgBmp = decoded.asImageBitmap()
            studioCardCache.put(breed.drawableResId, imgBmp)
            imgBmp
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * Action target descriptor for dragging and holding the mascot over Me-tab folder or settings cards.
 */
data class MascotActionDropTarget(
    val id: String,
    val title: String,
    val onActivate: () -> Unit
)

/**
 * Global Registry for 3-Second Mascot Drag & Hold over any Song/Video Row (Compose LazyColumn
 * or Android RecyclerView) to Auto-Play, plus Me-tab settings/folder card drop targets
 * and Edge Auto-Scrolling.
 */
object MascotSongDropTargetRegistry {
    const val HOLD_TO_PLAY_DURATION_MS = 3_000L
    const val HOLD_TO_OPEN_ACTION_MS = 1_800L

    private val songBoundsMap = ConcurrentHashMap<String, Pair<MediaItem, androidx.compose.ui.geometry.Rect>>()
    private val actionBoundsMap = ConcurrentHashMap<String, Pair<MascotActionDropTarget, androidx.compose.ui.geometry.Rect>>()
    private val sharedRecycledViewPool = RecyclerView.RecycledViewPool()

    var hoveredTrackId by mutableStateOf<String?>(null)
    var hoveredTrackTitle by mutableStateOf("")
    var hoveredActionId by mutableStateOf<String?>(null)
    var hoveredActionTitle by mutableStateOf("")
    var holdProgress by mutableFloatStateOf(0f)

    @Volatile
    var isMascotDragging: Boolean = false
    var isMascotDraggingState by mutableStateOf(false)

    @Volatile
    private var autoScrollHandler: ((Float) -> Unit)? = null

    @Volatile
    private var playSongHandler: ((MediaItem) -> Unit)? = null

    @Volatile
    private var attachedRecyclerView: RecyclerView? = null

    @Volatile
    private var recyclerItemResolver: ((Int) -> MediaItem?)? = null

    fun setDraggingActive(active: Boolean) {
        isMascotDragging = active
        isMascotDraggingState = active
        if (!active) {
            hoveredTrackId = null
            hoveredTrackTitle = ""
            hoveredActionId = null
            hoveredActionTitle = ""
            holdProgress = 0f
        }
    }

    fun registerSongRow(track: MediaItem, boundsInRoot: androidx.compose.ui.geometry.Rect) {
        if (!isMascotDragging) return
        if (boundsInRoot.width > 10f && boundsInRoot.height > 10f) {
            songBoundsMap[track.id] = track to boundsInRoot
        }
    }

    fun unregisterSongRow(trackId: String) {
        songBoundsMap.remove(trackId)
        if (hoveredTrackId == trackId) {
            hoveredTrackId = null
            hoveredTrackTitle = ""
            holdProgress = 0f
        }
    }

    fun registerActionTarget(target: MascotActionDropTarget, boundsInRoot: androidx.compose.ui.geometry.Rect) {
        if (!isMascotDragging) return
        if (boundsInRoot.width > 10f && boundsInRoot.height > 10f) {
            actionBoundsMap[target.id] = target to boundsInRoot
        }
    }

    fun unregisterActionTarget(actionId: String) {
        actionBoundsMap.remove(actionId)
        if (hoveredActionId == actionId) {
            hoveredActionId = null
            hoveredActionTitle = ""
            holdProgress = 0f
        }
    }

    fun clearAllSongRows() {
        songBoundsMap.clear()
        actionBoundsMap.clear()
        hoveredTrackId = null
        hoveredTrackTitle = ""
        hoveredActionId = null
        hoveredActionTitle = ""
        holdProgress = 0f
    }

    /**
     * Optional RecyclerView bridge for XML Fragments (such as AudioFragment.kt):
     * enables automatic song hit-testing, gentle edge auto-scrolling, fixed-size optimization,
     * and a shared RecycledViewPool for silky 60/120fps scrolling.
     */
    fun attachRecyclerView(
        recyclerView: RecyclerView?,
        itemAtPosition: ((Int) -> MediaItem?)? = null,
        onPlayTrack: ((MediaItem) -> Unit)? = null
    ) {
        attachedRecyclerView = recyclerView
        recyclerItemResolver = itemAtPosition
        if (recyclerView != null) {
            try {
                recyclerView.setHasFixedSize(true)
                recyclerView.setRecycledViewPool(sharedRecycledViewPool)
                recyclerView.setItemViewCacheSize(24)
            } catch (_: Throwable) {
            }
            registerAutoScrollHandler { deltaY ->
                try {
                    recyclerView.scrollBy(0, deltaY.roundToInt())
                } catch (_: Throwable) {
                }
            }
            if (onPlayTrack != null) {
                registerPlaySongHandler(onPlayTrack)
            }
        } else {
            registerAutoScrollHandler(null)
        }
    }

    fun findSongAt(rootX: Float, rootY: Float): MediaItem? {
        for ((_, pair) in songBoundsMap) {
            val (item, rect) = pair
            if (rootX >= rect.left && rootX <= rect.right && rootY >= rect.top && rootY <= rect.bottom) {
                return item
            }
        }
        val rv = attachedRecyclerView
        val resolver = recyclerItemResolver
        if (rv != null && resolver != null && rv.isAttachedToWindow) {
            try {
                val loc = IntArray(2)
                rv.getLocationOnScreen(loc)
                val localX = rootX - loc[0]
                val localY = rootY - loc[1]
                val child = rv.findChildViewUnder(localX, localY)
                if (child != null) {
                    val pos = rv.getChildAdapterPosition(child)
                    if (pos != RecyclerView.NO_POSITION) {
                        return resolver(pos)
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    fun findActionAt(rootX: Float, rootY: Float): MascotActionDropTarget? {
        for ((_, pair) in actionBoundsMap) {
            val (target, rect) = pair
            if (rootX >= rect.left && rootX <= rect.right && rootY >= rect.top && rootY <= rect.bottom) {
                return target
            }
        }
        return null
    }

    fun registerAutoScrollHandler(handler: ((Float) -> Unit)?) {
        autoScrollHandler = handler
    }

    fun requestAutoScroll(deltaY: Float) {
        val handler = autoScrollHandler
        if (handler != null) {
            handler(deltaY)
            return
        }
        val rv = attachedRecyclerView
        if (rv != null && rv.isAttachedToWindow) {
            try {
                rv.scrollBy(0, deltaY.roundToInt())
            } catch (_: Throwable) {
            }
        }
    }

    fun registerPlaySongHandler(handler: ((MediaItem) -> Unit)?) {
        playSongHandler = handler
    }

    fun clearPlaySongHandler(handler: (MediaItem) -> Unit) {
        if (playSongHandler === handler) {
            playSongHandler = null
        }
    }

    fun triggerPlaySong(item: MediaItem): Boolean {
        val handler = playSongHandler
        return if (handler != null) {
            handler(item)
            true
        } else {
            false
        }
    }
}

fun Modifier.mascotSongDropTarget(item: MediaItem): Modifier = composed {
    val dragActive = MascotSongDropTargetRegistry.isMascotDraggingState
    if (!dragActive) return@composed this
    DisposableEffect(item.id) {
        onDispose {
            MascotSongDropTargetRegistry.unregisterSongRow(item.id)
        }
    }
    this.onGloballyPositioned { coords ->
        if (MascotSongDropTargetRegistry.isMascotDragging && coords.isAttached) {
            MascotSongDropTargetRegistry.registerSongRow(item, coords.boundsInRoot())
        }
    }
}

/**
 * Registers a Me-tab folder or settings card as a Mascot Drag & Hold drop target.
 * Highlights smoothly with a neon border when hovered by the mascot and activates automatically
 * once the hold completes.
 */
fun Modifier.mascotActionDropTarget(
    actionId: String,
    title: String,
    onActivate: () -> Unit
): Modifier = composed {
    val dragActive = MascotSongDropTargetRegistry.isMascotDraggingState
    val isHovered = dragActive && MascotSongDropTargetRegistry.hoveredActionId == actionId
    val currentOnActivate by rememberUpdatedState(onActivate)
    if (!dragActive) return@composed this
    DisposableEffect(actionId) {
        onDispose {
            MascotSongDropTargetRegistry.unregisterActionTarget(actionId)
        }
    }
    this
        .onGloballyPositioned { coords ->
            if (MascotSongDropTargetRegistry.isMascotDragging && coords.isAttached) {
                MascotSongDropTargetRegistry.registerActionTarget(
                    MascotActionDropTarget(actionId, title) { currentOnActivate() },
                    coords.boundsInRoot()
                )
            }
        }
        .then(
            if (isHovered) {
                Modifier.border(2.dp, Color(0xFF00FF88), RoundedCornerShape(18.dp))
            } else {
                Modifier
            }
        )
}

/**
 * Timed Media Hold Gesture Modifier for song & video rows:
 * - Quick tap (<800ms): regular click / open
 * - 2-second hold: quick selection / play action
 * - 3.8-second hold: opens action menu
 */
fun Modifier.timedMediaTouchHold(
    onClick: () -> Unit,
    onHold2sPlay: () -> Unit,
    onHold4sMenu: () -> Unit,
    hasLeadingCheckbox: Boolean = false
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val holdScope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnHold2s by rememberUpdatedState(onHold2sPlay)
    val currentOnHold4s by rememberUpdatedState(onHold4sMenu)

    pointerInput(hasLeadingCheckbox) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Main)
            if (down.isConsumed) return@awaitEachGesture
            val rightEdgeExclusionPx = 64.dp.toPx()
            if (size.width > 140 && down.position.x >= size.width - rightEdgeExclusionPx) {
                return@awaitEachGesture
            }
            if (hasLeadingCheckbox && down.position.x <= 56.dp.toPx()) {
                return@awaitEachGesture
            }

            val startTime = System.currentTimeMillis()
            var actionTaken = false
            var childConsumed = false

            val job2s = holdScope.launch {
                delay(2000L)
                if (!childConsumed) {
                    actionTaken = true
                    try {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    } catch (_: Throwable) {
                    }
                    currentOnHold2s()
                }
            }
            val job4s = holdScope.launch {
                delay(3800L)
                if (!childConsumed) {
                    actionTaken = true
                    try {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    } catch (_: Throwable) {
                    }
                    currentOnHold4s()
                }
            }

            var finished = false
            while (!finished) {
                val event = awaitPointerEvent(pass = PointerEventPass.Final)
                if (event.changes.any { it.isConsumed }) {
                    childConsumed = true
                    job2s.cancel()
                    job4s.cancel()
                    finished = true
                    break
                }
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed) {
                    finished = true
                    job2s.cancel()
                    job4s.cancel()
                    val pressDuration = System.currentTimeMillis() - startTime
                    if (!actionTaken && !childConsumed && pressDuration < 800L) {
                        currentOnClick()
                    }
                } else {
                    val dx = abs(change.position.x - down.position.x)
                    val dy = abs(change.position.y - down.position.y)
                    if (dx > 36f || dy > 36f) {
                        job2s.cancel()
                        job4s.cancel()
                        finished = true
                    }
                }
            }
        }
    }
}

/**
 * Expanding glowing shockwave/dust ring spawned beneath the mascot's feet on every floor bounce.
 */
data class MascotShockwaveRing(
    val centerX: Float,
    val centerY: Float,
    val ageSec: Float,
    val durationSec: Float = 0.42f,
    val color: Color = Color(0xFF00E5FF)
)

/**
 * Fading neon sparkle dot trailing along the mascot's airborne fling path.
 */
data class MascotTrailSparkle(
    val x: Float,
    val y: Float,
    val ageSec: Float,
    val durationSec: Float = 0.34f,
    val color: Color = Color(0xFF00E5FF)
)

/**
 * Lightweight rising comic glyph particle (`Z`, `z`, `!`, `✨`, `♥`, `💖`, `⚡`).
 */
data class MascotFloatingGlyph(
    val glyph: String,
    val offsetXFrac: Float,
    val startYFrac: Float,
    val driftX: Float,
    val riseSpeed: Float,
    val ageSec: Float,
    val durationSec: Float,
    val color: Color,
    val scale: Float = 1f
)

/**
 * Zero-recomposition mutable physics and procedural Pure-Code Magic state for the OpenGL video mascot.
 */
@Stable
class MascotLiveMotionState {
    var posX by mutableFloatStateOf(0f)
    var posY by mutableFloatStateOf(0f)
    var velX by mutableFloatStateOf(0f)
    var velY by mutableFloatStateOf(0f)
    var scaleX by mutableFloatStateOf(1f)
    var scaleY by mutableFloatStateOf(1f)
    var rotationDeg by mutableFloatStateOf(0f)
    var pendulumVelDeg by mutableFloatStateOf(0f)
    var bounceOffsetNormY by mutableFloatStateOf(0f)
    var pivotNormY by mutableFloatStateOf(MascotGravityPhysicsEngine.GROUND_PIVOT_NORM_Y)
    var flipScaleX by mutableFloatStateOf(1.0f)
    var moonlightTint by mutableFloatStateOf(0.0f)
    var bounceCount by mutableIntStateOf(0)
    var isDragging by mutableStateOf(false)
    var isAirborne by mutableStateOf(false)
    var isSleeping by mutableStateOf(false)
    var isEdgePeeking by mutableStateOf(false)
    var edgePeekSide by mutableIntStateOf(0) // -1 = left edge, +1 = right edge, 0 = none
    var isPettingLoveMode by mutableStateOf(false)
    var pettingTimerSec by mutableFloatStateOf(0f)
    var isFestivalMode by mutableStateOf(false)
    var festivalBurstTimerSec by mutableFloatStateOf(0f)
    var isFlowerShowerMode by mutableStateOf(false)
    var flowerShowerTimerSec by mutableFloatStateOf(0f)
    var isNamasteMode by mutableStateOf(false)
    var namasteTimerSec by mutableFloatStateOf(0f)
    var isTurboBoostMode by mutableStateOf(false)
    var turboBoostTimerSec by mutableFloatStateOf(0f)
    var isDiscoSpotlightMode by mutableStateOf(false)
    var idleSilenceSec by mutableFloatStateOf(0f)
    var reactionBadgeText by mutableStateOf("")
    var reactionBadgeAlpha by mutableFloatStateOf(0f)
    var shakeSpinRemainingDeg by mutableFloatStateOf(0f)
    var fxClockSec by mutableFloatStateOf(0f)
    var liftedPeakHeightPx by mutableFloatStateOf(0f)

    val shockwaves = mutableStateListOf<MascotShockwaveRing>()
    val flingTrail = mutableStateListOf<MascotTrailSparkle>()
    val floatingGlyphs = mutableStateListOf<MascotFloatingGlyph>()
}

/**
 * 60fps Procedural Code-Magic Physics & VFX Engine:
 * - Organic feet-anchored breathing, 5–8s spontaneous idle quirks (head tilt, tiny hop, horizontal peek),
 *   10s Sleepy Mode (slower breathing, moonlight tint, rising Zzz), and Startled Wake-Up (! + jump).
 * - Finger-lift code magic: top pivot (`height * 0.16f`), damped harmonic spring-pendulum (`±28°`),
 *   elastic vertical stretch (`scaleY = 1.12f, scaleX = 0.90f`), and comic air-shake reactions.
 * - Multi-bounce gravity (`gravity = 2400 px/s²`, `restitution = 0.75`, 5–7 floor bounces),
 *   juicy landing squash (`scaleX = 1.22f, scaleY = 0.80f`), fling sparkle trails, and floor shockwave rings.
 * - Real accelerometer tilt gravity (`tiltAccelX`, `tiltAccelY`), Edge Peek tucking, Petting Love wiggle,
 *   and Shake-to-Shuffle 360° celebratory spin.
 */
class MascotGravityPhysicsEngine(
    private val state: MascotLiveMotionState,
    private val onTransformUpdated: (
        scaleX: Float,
        scaleY: Float,
        rotationDeg: Float,
        bounceOffsetNormY: Float,
        pivotNormY: Float,
        flipScaleX: Float,
        moonlightTint: Float
    ) -> Unit,
    private val onAirShakeHaptic: () -> Unit = {}
) {
    companion object {
        const val GRAVITY_PX_PER_SEC_SQ = 2400f
        const val BOUNCE_RESTITUTION = 0.75f
        const val MAX_BOUNCES = 7
        const val MIN_BOUNCE_UPWARD_SPEED_PX = 165f
        const val FLOOR_LANDING_SQUASH_X = 1.22f
        const val FLOOR_LANDING_SQUASH_Y = 0.80f
        const val LIFTED_STRETCH_X = 0.90f
        const val LIFTED_STRETCH_Y = 1.12f
        const val GROUND_PIVOT_NORM_Y = -0.86f
        const val LIFTED_TOP_PIVOT_NORM_Y = 0.58f
        const val SLEEP_IDLE_THRESHOLD_SEC = 10.0f
    }

    var minBoundX: Float = 0f
    var maxBoundX: Float = 400f
    var topBoundY: Float = 24f
    var floorY: Float = 600f
    var mascotWidthPx: Float = 140f
    var mascotHeightPx: Float = 190f
    var isMusicPlaying: Boolean = false
    var beatEnergy: Float = 0.45f
    var autoWalkEnabled: Boolean = false
    var tiltGravityEnabled: Boolean = true
    var tiltAccelX: Float = 0f
    var tiltAccelY: Float = 0f
    private var autoWalkDirSign: Float = -1f

    private var isRunning = false
    private var lastFrameNanos = 0L

    private var nextQuirkCountdownSec = 5.6f
    private var activeQuirkKind = 0 // 0=none, 1=curious tilt, 2=peek flip
    private var activeQuirkTimerSec = 0f
    private var activeQuirkTiltTargetDeg = 0f
    private var targetFlipScaleX = 1.0f
    private var sleepZzzCooldownSec = 0f
    private var trailSpawnCooldownSec = 0f
    private var lastAirShakeHapticMs = 0L
    private var reactionBadgeHoldSec = 0f

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isRunning) return
            val dt = if (lastFrameNanos == 0L) {
                1f / 60f
            } else {
                ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.004f, 0.040f)
            }
            lastFrameNanos = frameTimeNanos

            val keepRunning = stepPhysics(dt)
            dispatchTransform()

            if (keepRunning && isRunning) {
                scheduleNextFrame()
            } else {
                isRunning = false
                lastFrameNanos = 0L
            }
        }
    }

    private fun dispatchTransform() {
        onTransformUpdated(
            state.scaleX,
            state.scaleY,
            state.rotationDeg,
            state.bounceOffsetNormY,
            state.pivotNormY,
            state.flipScaleX,
            state.moonlightTint
        )
    }

    fun start() {
        if (isRunning) return
        isRunning = true
        lastFrameNanos = 0L
        scheduleNextFrame()
    }

    fun stop() {
        isRunning = false
        lastFrameNanos = 0L
        try {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
        } catch (_: Throwable) {
        }
    }

    fun isChoreographerActive(): Boolean = isRunning

    fun resetIdleTimerAndWake(startled: Boolean = false): Boolean {
        val wasSleeping = state.isSleeping
        state.idleSilenceSec = 0f
        state.isSleeping = false
        activeQuirkKind = 0
        activeQuirkTimerSec = 0f
        targetFlipScaleX = 1.0f
        if (wasSleeping && startled) {
            state.bounceCount = 0
            state.velY = -980f
            state.scaleX = 0.88f
            state.scaleY = 1.15f
            state.pivotNormY = GROUND_PIVOT_NORM_Y
            state.isAirborne = true
            showReactionBadge("!", holdSec = 1.15f)
            spawnBurstGlyphs(listOf("!", "✨"), Color(0xFF00FF88))
            start()
            return true
        }
        return false
    }

    fun triggerCuteHop(upwardSpeedPx: Float = 860f, spawnPokeBurst: Boolean = false) {
        if (state.isEdgePeeking) {
            jumpOutFromEdgePeek()
            return
        }
        if (resetIdleTimerAndWake(startled = true)) return
        state.bounceCount = 0
        state.velY = -abs(upwardSpeedPx)
        state.scaleX = 0.90f
        state.scaleY = 1.14f
        state.pivotNormY = GROUND_PIVOT_NORM_Y
        state.isAirborne = true
        if (spawnPokeBurst) {
            spawnBurstGlyphs(listOf("✨", "♥", "✨"), Color(0xFFFF80AB))
        }
        start()
    }

    fun jumpOutFromEdgePeek() {
        val side = state.edgePeekSide
        state.isEdgePeeking = false
        state.edgePeekSide = 0
        state.idleSilenceSec = 0f
        state.isSleeping = false
        state.bounceCount = 0
        state.velX = if (side < 0) 680f else -680f
        state.velY = -840f
        state.scaleX = 0.90f
        state.scaleY = 1.14f
        state.isAirborne = true
        showReactionBadge("✨", holdSec = 0.85f)
        spawnBurstGlyphs(listOf("✨", "♥"), Color(0xFF00E5FF))
        start()
    }

    fun triggerPettingLoveMode() {
        resetIdleTimerAndWake(startled = false)
        state.isPettingLoveMode = true
        state.pettingTimerSec = 1.25f
        showReactionBadge("💖", holdSec = 1.2f)
        spawnBurstGlyphs(listOf("💖", "✨", "♥"), Color(0xFFFF4081))
        start()
    }

    fun triggerShakeShuffleSpin() {
        resetIdleTimerAndWake(startled = false)
        if (state.isEdgePeeking) {
            state.isEdgePeeking = false
            state.edgePeekSide = 0
            state.posX = state.posX.coerceIn(minBoundX, maxBoundX)
        }
        state.shakeSpinRemainingDeg = 360f
        state.bounceCount = 0
        state.velY = -780f
        state.isAirborne = true
        showReactionBadge("⚡", holdSec = 1.25f)
        spawnBurstGlyphs(listOf("✨", "♪", "⚡"), Color(0xFF00E5FF))
        start()
    }

    fun triggerFestivalCelebration(toggleFestival: Boolean = true) {
        resetIdleTimerAndWake(startled = false)
        if (state.isEdgePeeking) {
            state.isEdgePeeking = false
            state.edgePeekSide = 0
            state.posX = state.posX.coerceIn(minBoundX, maxBoundX)
        }
        if (toggleFestival) {
            state.isFestivalMode = !state.isFestivalMode
        } else {
            state.isFestivalMode = true
        }
        state.festivalBurstTimerSec = if (state.isFestivalMode) 4.0f else 0f
        state.bounceCount = 0
        state.velY = -1050f
        state.scaleX = 0.88f
        state.scaleY = 1.18f
        state.isAirborne = true
        showReactionBadge(if (state.isFestivalMode) "🎉🪔" else "✨", holdSec = 1.6f)
        spawnBurstGlyphs(listOf("🎉", "🪔", "🎊", "✨", "🔥"), Color(0xFFFFD54F))
        spawnBounceShockwave(980f)
        start()
    }

    fun triggerBackflip360() {
        resetIdleTimerAndWake(startled = false)
        if (state.isEdgePeeking) {
            state.isEdgePeeking = false
            state.edgePeekSide = 0
            state.posX = state.posX.coerceIn(minBoundX, maxBoundX)
        }
        state.shakeSpinRemainingDeg = 360f
        state.bounceCount = 0
        state.velY = -1180f
        state.scaleX = 0.86f
        state.scaleY = 1.20f
        state.isAirborne = true
        showReactionBadge("🤸✨", holdSec = 1.3f)
        spawnBurstGlyphs(listOf("🤸", "⚡", "✨", "🔥"), Color(0xFF00E676))
        spawnBounceShockwave(1100f)
        start()
    }

    fun triggerTreatFeed() {
        resetIdleTimerAndWake(startled = false)
        state.isPettingLoveMode = true
        state.pettingTimerSec = 1.6f
        state.bounceCount = MAX_BOUNCES - 2
        state.velY = -620f
        state.isAirborne = true
        showReactionBadge("🥕😋", holdSec = 1.5f)
        spawnBurstGlyphs(listOf("🥕", "💖", "✨", "♥"), Color(0xFFFF9100))
        start()
    }

    fun triggerDjDropBurst() {
        resetIdleTimerAndWake(startled = false)
        state.festivalBurstTimerSec = max(state.festivalBurstTimerSec, 2.6f)
        state.bounceCount = 0
        state.velY = -1280f
        state.scaleX = 1.24f
        state.scaleY = 0.78f
        state.isAirborne = true
        showReactionBadge("📢🔥", holdSec = 1.4f)
        spawnBurstGlyphs(listOf("📢", "🎵", "🔥", "⚡"), Color(0xFFE040FB))
        spawnBounceShockwave(1250f)
        start()
    }

    fun triggerFlowerPetalShower(toggleMode: Boolean = true) {
        resetIdleTimerAndWake(startled = false)
        if (state.isEdgePeeking) {
            state.isEdgePeeking = false
            state.edgePeekSide = 0
            state.posX = state.posX.coerceIn(minBoundX, maxBoundX)
        }
        if (toggleMode) {
            state.isFlowerShowerMode = !state.isFlowerShowerMode
        } else {
            state.isFlowerShowerMode = true
        }
        state.flowerShowerTimerSec = if (state.isFlowerShowerMode) 6.5f else 0f
        state.bounceCount = 0
        state.velY = -880f
        state.scaleX = 0.90f
        state.scaleY = 1.15f
        state.isAirborne = true
        showReactionBadge(if (state.isFlowerShowerMode) "🌸🌺✨" else "🌸", holdSec = 1.6f)
        spawnBurstGlyphs(listOf("🌸", "🌺", "🌼", "🌷", "✨"), Color(0xFFFF80AB))
        spawnBounceShockwave(860f)
        start()
    }

    fun triggerNamasteGreeting() {
        resetIdleTimerAndWake(startled = false)
        if (state.isEdgePeeking) {
            state.isEdgePeeking = false
            state.edgePeekSide = 0
            state.posX = state.posX.coerceIn(minBoundX, maxBoundX)
        }
        state.isNamasteMode = true
        state.namasteTimerSec = 2.4f
        state.flowerShowerTimerSec = max(state.flowerShowerTimerSec, 2.8f)
        state.bounceCount = MAX_BOUNCES - 2
        state.velY = -540f
        state.scaleX = 1.12f
        state.scaleY = 0.86f
        state.isAirborne = true
        showReactionBadge("🙏 नमस्ते ✨", holdSec = 1.9f)
        spawnBurstGlyphs(listOf("🙏", "🌸", "✨", "🌺", "💖"), Color(0xFFFFD54F))
        spawnBounceShockwave(720f)
        start()
    }

    fun triggerTurboRocketBoost() {
        resetIdleTimerAndWake(startled = false)
        if (state.isEdgePeeking) {
            state.isEdgePeeking = false
            state.edgePeekSide = 0
            state.posX = state.posX.coerceIn(minBoundX, maxBoundX)
        }
        state.isTurboBoostMode = true
        state.turboBoostTimerSec = 2.2f
        state.shakeSpinRemainingDeg = 360f
        state.bounceCount = 0
        state.velY = -1480f
        state.velX = (if (state.posX > (minBoundX + maxBoundX) * 0.5f) -460f else 460f)
        state.scaleX = 0.82f
        state.scaleY = 1.26f
        state.isAirborne = true
        showReactionBadge("🚀⚡ TURBO!", holdSec = 1.5f)
        spawnBurstGlyphs(listOf("🚀", "⚡", "🔥", "✨"), Color(0xFF00E5FF))
        spawnBounceShockwave(1400f)
        start()
    }

    fun toggleDiscoSpotlight() {
        resetIdleTimerAndWake(startled = false)
        state.isDiscoSpotlightMode = !state.isDiscoSpotlightMode
        state.bounceCount = 0
        state.velY = -840f
        state.isAirborne = true
        showReactionBadge(if (state.isDiscoSpotlightMode) "🪩✨ DISCO" else "✨", holdSec = 1.4f)
        spawnBurstGlyphs(listOf("🪩", "✨", "🎵", "⚡"), Color(0xFFE040FB))
        start()
    }

    fun onDragStarted() {
        val woke = resetIdleTimerAndWake(startled = false)
        state.isEdgePeeking = false
        state.edgePeekSide = 0
        state.isPettingLoveMode = false
        state.isDragging = true
        state.isAirborne = true
        state.bounceCount = 0
        state.velX = 0f
        state.velY = 0f
        state.pivotNormY = LIFTED_TOP_PIVOT_NORM_Y
        state.liftedPeakHeightPx = max(0f, floorY - state.posY)
        showReactionBadge(if (woke) "!" else "😮", holdSec = 1.4f)
        start()
    }

    fun onDragMoved(newX: Float, newY: Float, dragVelX: Float, dragVelY: Float) {
        val peekMargin = mascotWidthPx * 0.45f
        state.posX = newX.coerceIn(minBoundX - peekMargin, maxBoundX + peekMargin)
        state.posY = newY.coerceIn(topBoundY, floorY)
        state.velX = dragVelX.coerceIn(-2400f, 2400f)
        state.velY = dragVelY.coerceIn(-2400f, 2400f)
        val heightAboveFloor = max(0f, floorY - state.posY)
        if (heightAboveFloor > state.liftedPeakHeightPx) {
            state.liftedPeakHeightPx = heightAboveFloor
        }
        val dragSpeed = hypot(state.velX, state.velY)
        if (dragSpeed > 1150f) {
            showReactionBadge("?!", holdSec = 0.75f)
            val nowMs = SystemClock.uptimeMillis()
            if (nowMs - lastAirShakeHapticMs > 260L) {
                lastAirShakeHapticMs = nowMs
                onAirShakeHaptic()
            }
        }
        start()
    }

    fun onDragReleased() {
        state.isDragging = false
        state.bounceCount = 0
        state.pivotNormY = GROUND_PIVOT_NORM_Y

        // Edge Peek Mode: releasing right against left or right screen edge tucks mascot halfway off-screen
        val nearLeftEdge = state.posX <= minBoundX + 18f && state.velX <= 220f
        val nearRightEdge = state.posX >= maxBoundX - 18f && state.velX >= -220f
        if (nearLeftEdge || nearRightEdge) {
            state.isEdgePeeking = true
            state.edgePeekSide = if (nearLeftEdge) -1 else 1
            val halfPeekOffset = mascotWidthPx * 0.44f
            state.posX = if (nearLeftEdge) (minBoundX - halfPeekOffset) else (maxBoundX + halfPeekOffset)
            state.velX = 0f
            state.velY = 0f
            state.isAirborne = false
            state.rotationDeg = if (nearLeftEdge) 12f else -12f
            showReactionBadge("👀", holdSec = 0.9f)
            dispatchTransform()
            return
        }

        state.posX = state.posX.coerceIn(minBoundX, maxBoundX)
        if (state.posY < floorY - 4f) {
            state.isAirborne = true
        }
        start()
    }

    fun showReactionBadge(text: String, holdSec: Float = 1.0f) {
        state.reactionBadgeText = text
        state.reactionBadgeAlpha = 1.0f
        reactionBadgeHoldSec = holdSec
    }

    private fun spawnBurstGlyphs(glyphs: List<String>, color: Color) {
        for (i in glyphs.indices) {
            if (state.floatingGlyphs.size >= 14) {
                state.floatingGlyphs.removeAt(0)
            }
            val spread = (i - (glyphs.size - 1) * 0.5f) * 0.24f
            state.floatingGlyphs.add(
                MascotFloatingGlyph(
                    glyph = glyphs[i],
                    offsetXFrac = (0.5f + spread).coerceIn(0.18f, 0.82f),
                    startYFrac = 0.26f - i * 0.03f,
                    driftX = spread * 24f,
                    riseSpeed = 0.34f + (i % 2) * 0.08f,
                    ageSec = 0f,
                    durationSec = 1.15f,
                    color = color,
                    scale = 1.0f
                )
            )
        }
    }

    private fun spawnBounceShockwave(impactSpeed: Float) {
        if (state.shockwaves.size >= 6) {
            state.shockwaves.removeAt(0)
        }
        val ringColor = if (impactSpeed > 750f) Color(0xFF00FF88) else Color(0xFF00E5FF)
        state.shockwaves.add(
            MascotShockwaveRing(
                centerX = state.posX + mascotWidthPx * 0.5f,
                centerY = floorY + mascotHeightPx - 10f,
                ageSec = 0f,
                durationSec = 0.44f,
                color = ringColor
            )
        )
    }

    private fun updateParticlesAndBadges(dt: Float) {
        if (state.festivalBurstTimerSec > 0f) {
            state.festivalBurstTimerSec = max(0f, state.festivalBurstTimerSec - dt)
        }
        if (state.flowerShowerTimerSec > 0f) {
            state.flowerShowerTimerSec = max(0f, state.flowerShowerTimerSec - dt)
        }
        if (state.namasteTimerSec > 0f) {
            state.namasteTimerSec = max(0f, state.namasteTimerSec - dt)
            if (state.namasteTimerSec <= 0f) {
                state.isNamasteMode = false
            }
        }
        if (state.turboBoostTimerSec > 0f) {
            state.turboBoostTimerSec = max(0f, state.turboBoostTimerSec - dt)
            if (state.turboBoostTimerSec <= 0f) {
                state.isTurboBoostMode = false
            }
        }
        if (reactionBadgeHoldSec > 0f) {
            reactionBadgeHoldSec = max(0f, reactionBadgeHoldSec - dt)
            state.reactionBadgeAlpha = 1f
        } else if (state.reactionBadgeAlpha > 0f) {
            state.reactionBadgeAlpha = max(0f, state.reactionBadgeAlpha - dt * 2.4f)
            if (state.reactionBadgeAlpha <= 0.01f) {
                state.reactionBadgeText = ""
            }
        }

        // Advance shockwave rings
        var idx = state.shockwaves.size - 1
        while (idx >= 0) {
            val ring = state.shockwaves[idx]
            val nextAge = ring.ageSec + dt
            if (nextAge >= ring.durationSec) {
                state.shockwaves.removeAt(idx)
            } else {
                state.shockwaves[idx] = ring.copy(ageSec = nextAge)
            }
            idx--
        }

        // Advance fling trail dots
        idx = state.flingTrail.size - 1
        while (idx >= 0) {
            val dot = state.flingTrail[idx]
            val nextAge = dot.ageSec + dt
            if (nextAge >= dot.durationSec) {
                state.flingTrail.removeAt(idx)
            } else {
                state.flingTrail[idx] = dot.copy(ageSec = nextAge)
            }
            idx--
        }

        // Advance floating comic glyphs
        idx = state.floatingGlyphs.size - 1
        while (idx >= 0) {
            val g = state.floatingGlyphs[idx]
            val nextAge = g.ageSec + dt
            if (nextAge >= g.durationSec) {
                state.floatingGlyphs.removeAt(idx)
            } else {
                state.floatingGlyphs[idx] = g.copy(ageSec = nextAge)
            }
            idx--
        }
    }

    /**
     * Gentle idle-mode procedural tick driven by a lightweight coroutine when grounded & silent
     * (organic breathing, 5–8s spontaneous quirks, and 10s Sleepy Mode with moonlight + rising Zzz).
     */
    internal fun stepCalmIdleProcedural(dt: Float) {
        val clampedDt = dt.coerceIn(0.005f, 0.05f)
        state.fxClockSec += clampedDt
        updateParticlesAndBadges(clampedDt)

        if (state.isDragging || state.isAirborne || isMusicPlaying || state.isPettingLoveMode) {
            return
        }

        // Smoothly interpolate flipX & moonlight tint
        val flipLerp = (clampedDt * 7.5f).coerceIn(0f, 1f)
        state.flipScaleX += (targetFlipScaleX - state.flipScaleX) * flipLerp

        if (state.isEdgePeeking) {
            val targetRot = if (state.edgePeekSide < 0) 12f else -12f
            val breath = sin(state.fxClockSec * 2.2f)
            state.scaleY = 1.0f + (breath * 0.5f + 0.5f) * 0.025f
            state.scaleX = 1.0f - (breath * 0.5f + 0.5f) * 0.012f
            state.rotationDeg = targetRot + sin(state.fxClockSec * 1.8f) * 2.0f
            state.pivotNormY = GROUND_PIVOT_NORM_Y
            state.moonlightTint = max(0f, state.moonlightTint - clampedDt * 2.0f)
            dispatchTransform()
            return
        }

        state.idleSilenceSec += clampedDt
        if (state.idleSilenceSec >= SLEEP_IDLE_THRESHOLD_SEC) {
            state.isSleeping = true
        }

        state.pivotNormY = GROUND_PIVOT_NORM_Y
        state.bounceOffsetNormY = 0f

        if (state.isSleeping) {
            // Sleepy Mode: slower breathing, cool-blue moonlight tint, rising Zzz particles
            val slowBreath = (sin(state.fxClockSec * 1.45f) * 0.5f + 0.5f)
            state.scaleY = 1.00f + slowBreath * 0.032f
            state.scaleX = 1.00f - slowBreath * 0.015f
            state.rotationDeg += (-4.5f - state.rotationDeg) * (clampedDt * 3.5f).coerceIn(0f, 1f)
            state.moonlightTint = min(0.85f, state.moonlightTint + clampedDt * 0.85f)
            targetFlipScaleX = 1.0f

            sleepZzzCooldownSec -= clampedDt
            if (sleepZzzCooldownSec <= 0f) {
                sleepZzzCooldownSec = 1.15f
                val zGlyph = when ((state.fxClockSec.toInt()) % 3) {
                    0 -> "Z"
                    1 -> "z"
                    else -> "z"
                }
                if (state.floatingGlyphs.size >= 10) {
                    state.floatingGlyphs.removeAt(0)
                }
                state.floatingGlyphs.add(
                    MascotFloatingGlyph(
                        glyph = zGlyph,
                        offsetXFrac = 0.64f + (Random.nextFloat() - 0.5f) * 0.14f,
                        startYFrac = 0.24f,
                        driftX = 14f,
                        riseSpeed = 0.22f,
                        ageSec = 0f,
                        durationSec = 1.9f,
                        color = Color(0xFF90CAF9),
                        scale = if (zGlyph == "Z") 1.15f else 0.86f
                    )
                )
            }
        } else {
            // Awake Idle: Organic feet-anchored breathing (scaleY 1.00->1.035, scaleX 1.00->0.985)
            val breathWave = (sin(state.fxClockSec * 2.55f) * 0.5f + 0.5f)
            state.scaleY = 1.00f + breathWave * 0.035f
            state.scaleX = 1.00f - breathWave * 0.015f
            state.moonlightTint = max(0f, state.moonlightTint - clampedDt * 2.5f)

            // Spontaneous Idle Quirks every 5–8 seconds
            if (activeQuirkTimerSec > 0f) {
                activeQuirkTimerSec -= clampedDt
                when (activeQuirkKind) {
                    1 -> {
                        state.rotationDeg += (activeQuirkTiltTargetDeg - state.rotationDeg) * (clampedDt * 6f).coerceIn(0f, 1f)
                    }
                    2 -> {
                        targetFlipScaleX = -1.0f
                    }
                }
                if (activeQuirkTimerSec <= 0f) {
                    activeQuirkKind = 0
                    targetFlipScaleX = 1.0f
                }
            } else {
                state.rotationDeg += (0f - state.rotationDeg) * (clampedDt * 6f).coerceIn(0f, 1f)
                nextQuirkCountdownSec -= clampedDt
                if (nextQuirkCountdownSec <= 0f) {
                    nextQuirkCountdownSec = 5.0f + Random.nextFloat() * 3.0f
                    when (Random.nextInt(3)) {
                        0 -> {
                            // Curious head/body tilt (+-6 deg)
                            activeQuirkKind = 1
                            activeQuirkTimerSec = 1.45f
                            activeQuirkTiltTargetDeg = if (Random.nextBoolean()) 6f else -6f
                        }
                        1 -> {
                            // Smooth horizontal left/right peek flip
                            activeQuirkKind = 2
                            activeQuirkTimerSec = 1.55f
                            targetFlipScaleX = -1.0f
                        }
                        else -> {
                            // Playful tiny grounded hop
                            state.bounceCount = MAX_BOUNCES - 1
                            state.velY = -360f
                            state.isAirborne = true
                            start()
                            return
                        }
                    }
                }
            }
        }

        // If phone is turned upside-down (or upright while mascot is still at top), start gravity engine immediately
        if (tiltGravityEnabled && (tiltAccelY < -2.0f || (tiltAccelY >= -1.5f && state.posY < floorY - 2f))) {
            start()
            return
        }

        // Apply real accelerometer tilt gravity even from grounded idle when phone is noticeably tilted
        if (tiltGravityEnabled && abs(tiltAccelX) > 1.8f) {
            state.velX += tiltAccelX * 95f * clampedDt
            state.posX += state.velX * clampedDt
            state.rotationDeg = (-tiltAccelX * 2.4f).coerceIn(-16f, 16f)
            if (state.posX <= minBoundX) {
                state.posX = minBoundX
                if (abs(state.velX) > 120f) {
                    state.velX = abs(state.velX) * 0.62f
                    state.scaleX = 0.88f
                    state.scaleY = 1.12f
                } else {
                    state.velX = 0f
                }
            } else if (state.posX >= maxBoundX) {
                state.posX = maxBoundX
                if (abs(state.velX) > 120f) {
                    state.velX = -abs(state.velX) * 0.62f
                    state.scaleX = 0.88f
                    state.scaleY = 1.12f
                } else {
                    state.velX = 0f
                }
            }
            state.velX *= 0.90f
        }

        dispatchTransform()
    }

    internal fun stepPhysics(dt: Float): Boolean {
        val clampedDt = dt.coerceIn(0.001f, 0.045f)
        state.fxClockSec += clampedDt
        updateParticlesAndBadges(clampedDt)
        state.moonlightTint = max(0f, state.moonlightTint - clampedDt * 3.0f)

        val flipLerp = (clampedDt * 9f).coerceIn(0f, 1f)
        state.flipScaleX += (targetFlipScaleX - state.flipScaleX) * flipLerp

        // 1. Picked-up / Finger-Lift Code Magic (top pivot, harmonic spring-pendulum, elastic stretch)
        if (state.isDragging) {
            state.pivotNormY += (LIFTED_TOP_PIVOT_NORM_Y - state.pivotNormY) * (clampedDt * 16f).coerceIn(0f, 1f)
            val upwardPullBoost = ((-state.velY) / 1800f).coerceIn(0f, 0.08f)
            val targetScaleX = (LIFTED_STRETCH_X - upwardPullBoost * 0.45f).coerceIn(0.84f, 0.96f)
            val targetScaleY = (LIFTED_STRETCH_Y + upwardPullBoost).coerceIn(1.06f, 1.22f)
            val lerpFactor = (clampedDt * 15f).coerceIn(0f, 1f)
            state.scaleX += (targetScaleX - state.scaleX) * lerpFactor
            state.scaleY += (targetScaleY - state.scaleY) * lerpFactor

            val velocityTilt = (-state.velX * 0.018f).coerceIn(-25f, 25f)
            val playfulSquirm = sin(state.fxClockSec * 15f) * 4.2f
            val targetAngle = (velocityTilt + playfulSquirm).coerceIn(-28f, 28f)
            val springForce = (targetAngle - state.rotationDeg) * 105f
            state.pendulumVelDeg = (state.pendulumVelDeg + springForce * clampedDt) * 0.84f
            state.rotationDeg = (state.rotationDeg + state.pendulumVelDeg * clampedDt).coerceIn(-28f, 28f)
            state.bounceOffsetNormY = sin(state.fxClockSec * 12f) * 0.014f
            state.velX *= 0.86f
            state.velY *= 0.86f
            return true
        }

        // 2. Smoothly restore feet pivot and squash/stretch recovery
        val recover = (clampedDt * 11f).coerceIn(0f, 1f)
        state.pivotNormY += (GROUND_PIVOT_NORM_Y - state.pivotNormY) * recover
        state.scaleX += (1f - state.scaleX) * recover
        state.scaleY += (1f - state.scaleY) * recover

        // Handle Shake-to-Shuffle 360-degree celebratory spin
        if (state.shakeSpinRemainingDeg > 0.5f) {
            val spinStep = min(state.shakeSpinRemainingDeg, 960f * clampedDt)
            state.shakeSpinRemainingDeg -= spinStep
            state.rotationDeg = (state.rotationDeg + spinStep) % 360f
            if (state.shakeSpinRemainingDeg <= 0.5f) {
                state.shakeSpinRemainingDeg = 0f
                state.rotationDeg = 0f
            }
        } else if (state.isNamasteMode) {
            // Respectful Namaste bow + warm golden sway
            val bowPulse = sin(state.fxClockSec * 7.5f)
            state.rotationDeg = bowPulse * 5.5f
            state.scaleX = 1.05f - abs(bowPulse) * 0.02f
            state.scaleY = 0.93f + abs(bowPulse) * 0.04f
        } else if (state.isPettingLoveMode) {
            // Happy Love Mode joyful wiggle
            state.pettingTimerSec -= clampedDt
            state.rotationDeg = sin(state.fxClockSec * 24f) * 9.5f
            state.scaleX = 1.04f + sin(state.fxClockSec * 16f) * 0.04f
            state.scaleY = 0.97f - sin(state.fxClockSec * 16f) * 0.04f
            if (state.pettingTimerSec <= 0f) {
                state.isPettingLoveMode = false
            }
        } else {
            state.rotationDeg += (0f - state.rotationDeg) * recover
        }
        state.pendulumVelDeg *= 0.82f

        // Gentle stage patrol walk across the bottom edge when Auto-Walk is ON and music is playing
        if (autoWalkEnabled && isMusicPlaying && !state.isAirborne && !state.isEdgePeeking && abs(tiltAccelX) < 1.8f) {
            val walkSpeedPx = 42f * (0.85f + beatEnergy.coerceIn(0.2f, 1.0f) * 0.45f)
            state.posX += autoWalkDirSign * walkSpeedPx * clampedDt
            if (state.posX <= minBoundX + 10f) {
                state.posX = minBoundX + 10f
                autoWalkDirSign = 1f
                targetFlipScaleX = -1f
            } else if (state.posX >= maxBoundX - 10f) {
                state.posX = maxBoundX - 10f
                autoWalkDirSign = -1f
                targetFlipScaleX = 1f
            }
        }

        val isUpsideDownGravity = tiltGravityEnabled && tiltAccelY < -2.0f
        val hasTiltPush = tiltGravityEnabled && (abs(tiltAccelX) > 1.6f || isUpsideDownGravity)
        val needsGravityStep = (!isUpsideDownGravity && state.posY < floorY - 0.5f) ||
            (isUpsideDownGravity && state.posY > topBoundY + 0.5f) ||
            abs(state.velY) > 12f ||
            abs(state.velX) > 12f ||
            state.bounceCount > 0 ||
            hasTiltPush

        if (needsGravityStep && !state.isEdgePeeking) {
            state.isAirborne = (state.posY < floorY - 1f && state.posY > topBoundY + 1f) || abs(state.velY) > 18f
            val gravityAccelX = if (tiltGravityEnabled) tiltAccelX * 195f else 0f
            val gravityAccelY = if (isUpsideDownGravity) {
                // Phone turned upside-down: pull mascot smoothly UPWARD to the top of the screen
                (tiltAccelY * 265f).coerceIn(-3200f, -680f)
            } else {
                val downwardBoost = if (tiltGravityEnabled && tiltAccelY > 0f) {
                    (tiltAccelY - 6.5f).coerceAtLeast(0f) * 145f
                } else {
                    0f
                }
                (GRAVITY_PX_PER_SEC_SQ + downwardBoost).coerceIn(700f, 3600f)
            }

            state.velX = (state.velX + gravityAccelX * clampedDt) * 0.992f
            state.velY += gravityAccelY * clampedDt

            state.posX += state.velX * clampedDt
            state.posY += state.velY * clampedDt

            // Spawn soft fading neon sparkle trail dots along airborne fling path
            val speedMag = hypot(state.velX, state.velY)
            if (state.isAirborne && speedMag > 380f) {
                trailSpawnCooldownSec -= clampedDt
                if (trailSpawnCooldownSec <= 0f) {
                    trailSpawnCooldownSec = 0.045f
                    if (state.flingTrail.size >= 5) {
                        state.flingTrail.removeAt(0)
                    }
                    state.flingTrail.add(
                        MascotTrailSparkle(
                            x = state.posX + mascotWidthPx * 0.5f,
                            y = state.posY + mascotHeightPx * 0.55f,
                            ageSec = 0f,
                            durationSec = 0.32f,
                            color = if (state.flingTrail.size % 2 == 0) Color(0xFF00E5FF) else Color(0xFFE040FB)
                        )
                    )
                }
            }

            // Tilt lean when sliding on floor or top ceiling
            if (!state.isAirborne && tiltGravityEnabled && abs(state.velX) > 35f && state.shakeSpinRemainingDeg <= 0f) {
                state.rotationDeg = (state.velX * 0.015f).coerceIn(-16f, 16f)
            }

            // Left edge bounce
            if (state.posX <= minBoundX) {
                state.posX = minBoundX
                val hitSpeed = abs(state.velX)
                if (hitSpeed > 45f) {
                    state.velX = hitSpeed * BOUNCE_RESTITUTION
                    state.scaleX = 0.86f
                    state.scaleY = 1.14f
                } else {
                    state.velX = 0f
                }
            }

            // Right edge bounce
            if (state.posX >= maxBoundX) {
                state.posX = maxBoundX
                val hitSpeed = abs(state.velX)
                if (hitSpeed > 45f) {
                    state.velX = -hitSpeed * BOUNCE_RESTITUTION
                    state.scaleX = 0.86f
                    state.scaleY = 1.14f
                } else {
                    state.velX = 0f
                }
            }

            // Top screen edge bounce / upside-down ceiling landing
            if (state.posY <= topBoundY) {
                state.posY = topBoundY
                val hitSpeed = abs(state.velY)
                if (isUpsideDownGravity) {
                    if (hitSpeed > 135f) {
                        state.velY = hitSpeed * 0.42f
                        state.scaleX = FLOOR_LANDING_SQUASH_X
                        state.scaleY = FLOOR_LANDING_SQUASH_Y
                    } else {
                        state.velY = 0f
                        state.velX *= 0.82f
                        state.bounceCount = 0
                        state.isAirborne = false
                    }
                } else if (hitSpeed > 45f) {
                    state.velY = hitSpeed * BOUNCE_RESTITUTION
                    state.scaleX = FLOOR_LANDING_SQUASH_X
                    state.scaleY = FLOOR_LANDING_SQUASH_Y
                } else {
                    state.velY = 0f
                }
            }

            // Bottom floor multi-bounce collision (5 to 7 bounces + juicy squash 1.22/0.80 + shockwave ring)
            if (state.posY >= floorY) {
                state.posY = floorY
                val rawImpactSpeed = abs(state.velY)
                if (rawImpactSpeed > 55f) {
                    state.scaleX = FLOOR_LANDING_SQUASH_X
                    state.scaleY = FLOOR_LANDING_SQUASH_Y
                    spawnBounceShockwave(rawImpactSpeed)

                    val effectiveImpact = if (state.bounceCount == 0 && state.liftedPeakHeightPx >= 28f) {
                        max(rawImpactSpeed, 1060f)
                    } else {
                        rawImpactSpeed
                    }
                    val nextUpSpeed = effectiveImpact * BOUNCE_RESTITUTION
                    if (state.bounceCount < MAX_BOUNCES && nextUpSpeed >= MIN_BOUNCE_UPWARD_SPEED_PX) {
                        state.bounceCount++
                        state.velY = -nextUpSpeed
                        state.velX *= 0.84f
                    } else {
                        state.bounceCount = 0
                        state.velY = 0f
                        state.velX *= 0.65f
                        state.liftedPeakHeightPx = 0f
                        state.isAirborne = false
                    }
                } else {
                    state.bounceCount = 0
                    state.velY = 0f
                    state.velX *= 0.72f
                    state.liftedPeakHeightPx = 0f
                    state.isAirborne = false
                }
            }
            state.bounceOffsetNormY = if (isMusicPlaying && !state.isAirborne) {
                val energy = beatEnergy.coerceIn(0.25f, 1.0f)
                abs(sin(state.fxClockSec * 6.4f)) * (0.024f + 0.020f * energy)
            } else {
                0f
            }
            return true
        }

        // Grounded cleanly on floor (or top ceiling if phone is held upside-down)
        state.posY = if (isUpsideDownGravity) topBoundY else floorY
        state.velX = 0f
        state.velY = 0f
        state.bounceCount = 0
        state.isAirborne = false

        val effectsStillActive = state.shockwaves.isNotEmpty() ||
            state.flingTrail.isNotEmpty() ||
            state.floatingGlyphs.isNotEmpty() ||
            state.reactionBadgeAlpha > 0.01f ||
            state.shakeSpinRemainingDeg > 0f ||
            state.isPettingLoveMode ||
            state.isNamasteMode ||
            state.isTurboBoostMode ||
            state.festivalBurstTimerSec > 0f ||
            state.flowerShowerTimerSec > 0f

        val squashStillSettling = abs(state.scaleX - 1f) > 0.004f ||
            abs(state.scaleY - 1f) > 0.004f ||
            abs(state.rotationDeg) > 0.25f

        if (isMusicPlaying) {
            state.idleSilenceSec = 0f
            state.isSleeping = false
            val energy = beatEnergy.coerceIn(0.25f, 1.0f)
            val pulse = abs(sin(state.fxClockSec * 6.4f))
            state.bounceOffsetNormY = pulse * (0.024f + 0.020f * energy)
            return true
        }

        state.bounceOffsetNormY = 0f
        if (!squashStillSettling && !effectsStillActive) {
            state.scaleX = 1f
            state.scaleY = 1f
            state.rotationDeg = 0f
            return false
        }
        return true
    }

    private fun scheduleNextFrame() {
        try {
            Choreographer.getInstance().postFrameCallback(frameCallback)
        } catch (_: Throwable) {
            isRunning = false
        }
    }
}

/**
 * Composable wrapper hosting [ChromaKeyVideoView] with proper Android Lifecycle cleanup
 * (`ON_RESUME`, `ON_PAUSE`, `ON_DESTROY`). Renders ONLY the real MP4 video (zero Canvas drawing).
 */
@Composable
fun ChromaKeyMascotVideoBox(
    assetPath: String = MascotAssetScanner.DEFAULT_MASCOT_ASSET,
    shouldPlayVideo: Boolean,
    playbackSpeed: Float = 1.0f,
    useZOrderOnTop: Boolean = true,
    onVideoViewReady: (MascotChromaVideoSurface) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasValidMp4 = remember(context, assetPath) {
        MascotAssetScanner.isAssetValidMp4(context, assetPath)
    }
    var videoSurfaceRef by remember { mutableStateOf<MascotChromaVideoSurface?>(null) }

    if (!hasValidMp4) {
        Box(modifier = modifier)
        return
    }

    DisposableEffect(lifecycleOwner, videoSurfaceRef) {
        val surface = videoSurfaceRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> surface?.onHostResume()
                Lifecycle.Event.ON_PAUSE -> surface?.onHostPause()
                Lifecycle.Event.ON_DESTROY -> surface?.releaseResources()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            surface?.releaseResources()
        }
    }

    AndroidView(
        factory = { ctx ->
            val host = FrameLayout(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            fun mountSoftwareFallback() {
                try {
                    host.removeAllViews()
                    val swView = SoftwareChromaKeyVideoView(ctx)
                    swView.layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                    swView.setVideoAssetPath(assetPath)
                    swView.setDancingState(shouldPlay = shouldPlayVideo, playbackSpeed = playbackSpeed)
                    host.addView(swView)
                    videoSurfaceRef = swView
                    onVideoViewReady(swView)
                } catch (_: Throwable) {
                    videoSurfaceRef = null
                }
            }
            try {
                val (view, surface) = createCompatibleMascotVideoView(
                    context = ctx,
                    useZOrderOnTop = useZOrderOnTop,
                    onHardwareGlFailure = { mountSoftwareFallback() }
                )
                view.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                surface.setVideoAssetPath(assetPath)
                surface.setDancingState(shouldPlay = shouldPlayVideo, playbackSpeed = playbackSpeed)
                host.addView(view)
                videoSurfaceRef = surface
                onVideoViewReady(surface)
            } catch (_: Throwable) {
                mountSoftwareFallback()
            }
            host
        },
        update = {
            videoSurfaceRef?.setVideoAssetPath(assetPath)
            videoSurfaceRef?.setDancingState(shouldPlay = shouldPlayVideo, playbackSpeed = playbackSpeed)
        },
        modifier = modifier
    )
}

/**
 * Public compatibility entry point — delegates strictly to [ChromaKeyMascotVideoBox] (zero Canvas character drawing).
 */
@Composable
fun DeformingJumping3DPlushMascot(
    breed: CompanionBreed,
    isMusicPlaying: Boolean = false,
    danceMode: MascotDanceMode = MascotDanceMode.AUTO_MIX,
    auraColor: Color = breed.headphoneAccent,
    auraEffect: MascotAuraEffect = MascotAuraEffect.NEON_DJ,
    customFurColor: Color? = null,
    drawInternalFloorShadow: Boolean = false,
    isLiftedInAir: Boolean = false,
    beatEnergy: Float = 0.45f,
    assetPath: String = MascotAssetScanner.DEFAULT_MASCOT_ASSET,
    modifier: Modifier = Modifier
) {
    ChromaKeyMascotVideoBox(
        assetPath = assetPath,
        shouldPlayVideo = isMusicPlaying || isLiftedInAir,
        playbackSpeed = if (isLiftedInAir) 1.3f else 1.0f,
        useZOrderOnTop = false,
        modifier = modifier
    )
}

/**
 * Portrait preview Composable for the Me Section & Music Player Stage.
 * Uses ultra-fast cached static studio portraits inside scrollable grids so scrolling
 * 20 mascots never spawns 20 simultaneous MediaCodec/OpenGL threads or hangs the phone!
 */
@Composable
fun FluffyMascot3DStudioPortrait(
    breed: CompanionBreed,
    modifier: Modifier = Modifier,
    showStudioBackdrop: Boolean = false,
    animateReels: Boolean = false,
    isMusicPlaying: Boolean = false,
    useLiveVideoDecoder: Boolean = false,
    customFurColor: Color? = null
) {
    val context = LocalContext.current
    val accent = customFurColor ?: breed.headphoneAccent
    Box(
        modifier = modifier.background(
            if (showStudioBackdrop) {
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0D1526),
                        Color(0xFF162442),
                        accent.copy(alpha = 0.28f)
                    )
                )
            } else {
                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
            }
        ),
        contentAlignment = Alignment.Center
    ) {
        if (useLiveVideoDecoder) {
            ChromaKeyMascotVideoBox(
                assetPath = MascotAssetScanner.DEFAULT_MASCOT_ASSET,
                shouldPlayVideo = isMusicPlaying || animateReels,
                playbackSpeed = 1.0f,
                useZOrderOnTop = false,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            var cachedBmp by remember(breed.drawableResId) {
                mutableStateOf(MascotTransparentBitmapCache.getCachedStudioCardSync(breed.drawableResId))
            }
            LaunchedEffect(context, breed) {
                if (cachedBmp == null) {
                    cachedBmp = MascotTransparentBitmapCache.getOrLoadStudioCardBitmap(context, breed)
                }
            }
            val bmp = cachedBmp
            if (bmp != null) {
                androidx.compose.foundation.Image(
                    bitmap = bmp,
                    contentDescription = breed.displayName,
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp)
                )
            }
        }
    }
}

/**
 * Next-Gen OpenGL ES 2.0 Chroma-Key Video Mascot Overlay ("Hybrid Player Studio" + Pure-Code Magic):
 * 1. Real-time green-screen MP4 rendering (`assets/mascots/Rabbit_dance.mp4`) with zero Canvas character drawing
 *    and UV edge border clipping that eliminates codec black vertical lines.
 * 2. Pure-Code Magic Engine: feet-anchored organic breathing, spontaneous 5–8s quirks (curious tilt, tiny hop,
 *    horizontal peek flip), 10s Sleepy Mode (cool-blue moonlight tint + rising Zzz), and Startled Wake-Up (! + jump + haptic).
 * 3. Lifted / Finger-Lift Code Magic: top-head pivot (`height * 0.16f`), damped spring-pendulum (`±28°`),
 *    elastic stretch (`scaleY = 1.12f, scaleX = 0.90f`), cyan-violet levitation aura, comic reactions (`😮` / `?!`),
 *    air-shake micro-haptics, fling sparkle trail, and 5–7 floor bounces (`gravity = 2400 px/s²`, `restitution = 0.75`)
 *    with juicy landing squash (`1.22 / 0.80`) and expanding glowing shockwave dust rings.
 * 4. Real Accelerometer Tilt Gravity (`SensorManager` `TYPE_ACCELEROMETER`, orientation-aware, wall-bouncing,
 *    paused cleanly on `ON_PAUSE` and disabled in Full-Screen Video Player).
 * 5. Edge Peek Mode, Single-Tap Poke (`✨ ♥`), Double-Tap Play/Pause, Petting Love Mode (`💖 ✨`),
 *    Shake-to-Shuffle 360° spin, 3.0s song/video auto-play drop, and Me-tab card drop targets.
 */
private val MASCOT_FESTIVAL_COLORS = listOf(
    Color(0xFFFFD54F),
    Color(0xFFFF4081),
    Color(0xFF00E5FF),
    Color(0xFF00E676),
    Color(0xFFE040FB),
    Color(0xFFFF9100)
)

private val MASCOT_PETAL_COLORS = listOf(
    Color(0xFFFF80AB),
    Color(0xFFFFD54F),
    Color(0xFFFF4081),
    Color(0xFFFFAB40),
    Color(0xFFF8BBD0)
)

private val MASCOT_RING_SWEEP_BRUSH = Brush.sweepGradient(
    listOf(
        Color(0xFF00E676),
        Color(0xFF00FF88),
        Color(0xFF69F0AE),
        Color(0xFF00E676)
    )
)

private val MASCOT_SPOTLIGHT_BRUSH_1 = Brush.verticalGradient(
    listOf(
        Color(0xFF00E5FF).copy(alpha = 0.34f),
        Color(0xFFE040FB).copy(alpha = 0.12f),
        Color.Transparent
    )
)

private val MASCOT_SPOTLIGHT_BRUSH_2 = Brush.verticalGradient(
    listOf(
        Color(0xFFFF4081).copy(alpha = 0.32f),
        Color(0xFFFFD54F).copy(alpha = 0.12f),
        Color.Transparent
    )
)

@Composable
fun RealisticCompanionOverlay(
    enabled: Boolean,
    breedName: String,
    isMusicPlaying: Boolean,
    nowPlayingTitle: String = "",
    penguinsOnlyMode: Boolean = false,
    mascotSizeDp: Dp = 118.dp,
    bottomClearanceDp: Dp = 184.dp,
    danceModeId: String = "AUTO_MIX",
    auraEffectId: String = "NEON_DJ",
    autoWalkEnabled: Boolean = true,
    animSpeedMultiplier: Float = 1.0f,
    beatEnergy: Float = 0.45f,
    beatEnergyFlow: StateFlow<Float>? = null,
    tiltGravityEnabled: Boolean = true,
    shakeSpinTriggerNonce: Long = 0L,
    mascotStateSnapshot: MascotStateSnapshot = MascotStateSnapshot(
        state = if (isMusicPlaying) MascotCompanionState.PLAYING_GROOVE else MascotCompanionState.IDLE_BREATHING,
        isPlaybackActive = isMusicPlaying
    ),
    onMascotStateEvent: (MascotPlaybackEvent) -> Unit = {},
    onQuickPlayTrigger: () -> Unit,
    onDoubleTapPauseMusic: () -> Unit = onQuickPlayTrigger,
    onPlaySongFromMascotHover: (MediaItem) -> Unit = {},
    onNextTrack: () -> Unit = {},
    onPrevTrack: () -> Unit = {},
    onShufflePlay: () -> Unit = {},
    onSelectBreed: (String) -> Unit = {},
    onSelectSizeDp: (Int) -> Unit = {},
    onSelectDanceMode: (String) -> Unit = {},
    onSelectAuraEffect: (String) -> Unit = {},
    onToggleAutoWalk: (Boolean) -> Unit = {},
    onChangeAnimSpeed: (Float) -> Unit = {},
    isHindi: Boolean = false,
    onHideForSession: () -> Unit
) {
    if (!enabled) return

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val isRobolectricTest = remember {
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    }

    val discoveredMp4s = remember(context) { MascotAssetScanner.scanValidMascotVideos(context) }
    val prefs = remember(context) {
        context.getSharedPreferences("hybrid_mascot_custom_prefs", Context.MODE_PRIVATE)
    }
    var activeAssetPath by remember(discoveredMp4s) {
        val saved = prefs.getString("selected_mp4_asset_path", MascotAssetScanner.DEFAULT_MASCOT_ASSET)
        mutableStateOf(MascotAssetScanner.resolveMascotAsset(context, saved))
    }

    val auraEffect = remember(auraEffectId) { MascotAuraEffect.fromId(auraEffectId) }
    var showMascotFeatureHub by remember { mutableStateOf(false) }
    var isHostResumed by remember { mutableStateOf(true) }

    BackHandler(enabled = showMascotFeatureHub) {
        showMascotFeatureHub = false
    }

    // Portrait 9:16-friendly dimensions so the full 3D rabbit fills the container cleanly without empty margins
    val effectiveBaseDp = mascotSizeDp.coerceIn(104.dp, 210.dp)
    val mascotBoxWidthDp = effectiveBaseDp * 0.88f
    val mascotBoxHeightDp = effectiveBaseDp * 1.24f
    val mascotBoxWidthPx = with(density) { mascotBoxWidthDp.toPx() }
    val mascotBoxHeightPx = with(density) { mascotBoxHeightDp.toPx() }
    val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
    val isImeOpen = WindowInsets.ime.getBottom(density) > 0
    if (isImeOpen && !showMascotFeatureHub) return

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(mascotBoxWidthPx + 24f)
        val screenHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(mascotBoxHeightPx + 80f)
        val topBoundY = max(with(density) { 28.dp.toPx() }, statusBarTopPx + with(density) { 22.dp.toPx() })
        val floorY = (screenHeightPx - mascotBoxHeightPx - with(density) { bottomClearanceDp.toPx() })
            .coerceAtLeast(topBoundY + 40f)
        val minBoundX = 6f
        val maxBoundX = (screenWidthPx - mascotBoxWidthPx - 6f).coerceAtLeast(minBoundX + 12f)
        // Rest 54dp inward from the right edge so bottom-row 3-dot MoreVert buttons stay 100% unobstructed
        val defaultRightX = (screenWidthPx - mascotBoxWidthPx - with(density) { 54.dp.toPx() })
            .coerceIn(minBoundX, maxBoundX)

        val overlayRootOffsetHolder = remember { arrayOf(Offset.Zero) }
        var chromaVideoViewRef by remember { mutableStateOf<MascotChromaVideoSurface?>(null) }

        val motion = remember {
            MascotLiveMotionState().apply {
                posX = defaultRightX
                posY = floorY
            }
        }
        val liveBeatEnergyState = remember { mutableFloatStateOf(beatEnergy) }

        val physicsEngine = remember {
            MascotGravityPhysicsEngine(
                state = motion,
                onTransformUpdated = { sx, sy, rotDeg, bounceY, pivotY, flipX, moonTint ->
                    chromaVideoViewRef?.setVisualTransform(
                        scaleX = sx,
                        scaleY = sy,
                        rotationDeg = rotDeg,
                        bounceOffsetNormY = bounceY,
                        pivotNormY = pivotY,
                        flipScaleX = flipX,
                        moonlightTint = moonTint
                    )
                },
                onAirShakeHaptic = {
                    triggerMicroTickHaptic(context)
                }
            )
        }

        physicsEngine.minBoundX = minBoundX
        physicsEngine.maxBoundX = maxBoundX
        physicsEngine.topBoundY = topBoundY
        physicsEngine.floorY = floorY
        physicsEngine.mascotWidthPx = mascotBoxWidthPx
        physicsEngine.mascotHeightPx = mascotBoxHeightPx
        physicsEngine.isMusicPlaying = isMusicPlaying
        physicsEngine.autoWalkEnabled = autoWalkEnabled
        physicsEngine.tiltGravityEnabled = tiltGravityEnabled

        if (beatEnergyFlow != null) {
            LaunchedEffect(beatEnergyFlow) {
                beatEnergyFlow.collect { energy ->
                    liveBeatEnergyState.floatValue = energy
                    physicsEngine.beatEnergy = energy
                }
            }
        } else {
            SideEffect {
                liveBeatEnergyState.floatValue = beatEnergy
                physicsEngine.beatEnergy = beatEnergy
            }
        }

        // Clamp position cleanly on layout/bottom clearance changes
        LaunchedEffect(minBoundX, maxBoundX, topBoundY, floorY) {
            if (!motion.isEdgePeeking) {
                motion.posX = motion.posX.coerceIn(minBoundX, maxBoundX)
            }
            if (!motion.isDragging && !motion.isAirborne && physicsEngine.tiltAccelY >= -2.0f) {
                motion.posY = floorY
            } else {
                motion.posY = motion.posY.coerceIn(topBoundY, floorY)
            }
        }

        // Start beat-bounce loop when music starts; wake immediately from Sleepy Mode
        LaunchedEffect(isMusicPlaying) {
            if (isMusicPlaying) {
                physicsEngine.resetIdleTimerAndWake(startled = false)
                physicsEngine.start()
            } else if (!motion.isDragging && !motion.isAirborne) {
                motion.bounceOffsetNormY = 0f
                motion.idleSilenceSec = 0f
                motion.isSleeping = false
            }
        }

        // Trigger excited 360-degree spin whenever Shake-to-Shuffle fires
        LaunchedEffect(shakeSpinTriggerNonce) {
            if (shakeSpinTriggerNonce > 0L) {
                triggerShortHapticPulse(context, haptic)
                physicsEngine.triggerShakeShuffleSpin()
            }
        }

        // =========================================================================
        // PURE-CODE MAGIC PROCEDURAL IDLE & SLEEP ENGINE (Battery-Optimized ~18fps when Music is OFF)
        // Automatically pauses when app is backgrounded or when Choreographer runs.
        // =========================================================================
        LaunchedEffect(isHostResumed, isMusicPlaying, isRobolectricTest) {
            if (isRobolectricTest || !isHostResumed || isMusicPlaying) return@LaunchedEffect
            var prevNanos = System.nanoTime()
            while (isHostResumed && !isMusicPlaying) {
                val sleepDelayMs = when {
                    motion.isSleeping && motion.floatingGlyphs.isEmpty() -> 110L
                    motion.isFestivalMode ||
                        motion.festivalBurstTimerSec > 0f ||
                        motion.isFlowerShowerMode ||
                        motion.flowerShowerTimerSec > 0f ||
                        motion.isDiscoSpotlightMode -> 40L
                    else -> 58L
                }
                delay(sleepDelayMs)
                val nowNanos = System.nanoTime()
                val dt = ((nowNanos - prevNanos) / 1_000_000_000f).coerceIn(0.008f, 0.12f)
                prevNanos = nowNanos
                if (!physicsEngine.isChoreographerActive() && !motion.isDragging && !motion.isAirborne) {
                    physicsEngine.stepCalmIdleProcedural(dt)
                }
            }
        }

        // =========================================================================
        // REAL ACCELEROMETER TILT GRAVITY (Active in Audio, Video List, Search, Me;
        // OFF in Full-Screen Video Player and automatically released on ON_PAUSE)
        // Supports full upside-down phone gravity (mascot travels to top of screen!)
        // =========================================================================
        DisposableEffect(context, tiltGravityEnabled, isHostResumed, isRobolectricTest) {
            if (!tiltGravityEnabled || !isHostResumed || isRobolectricTest) {
                physicsEngine.tiltAccelX = 0f
                physicsEngine.tiltAccelY = 0f
                return@DisposableEffect onDispose {}
            }
            val sensorManager = try {
                context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            } catch (_: Throwable) {
                null
            }
            val accelSensor = try {
                sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            } catch (_: Throwable) {
                null
            }
            if (sensorManager == null || accelSensor == null) {
                return@DisposableEffect onDispose {}
            }

            var filteredGx = 0f
            var filteredGy = 9.81f
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
                    val rawX = event.values[0]
                    val rawY = event.values[1]
                    val rotation = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            context.display?.rotation ?: Surface.ROTATION_0
                        } else {
                            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                            @Suppress("DEPRECATION")
                            wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
                        }
                    } catch (_: Throwable) {
                        Surface.ROTATION_0
                    }
                    // Map physical gravity vector into current screen X/Y coordinates:
                    // Positive screenGy = downward toward bottom of screen (floorY)
                    // Negative screenGy = upward toward top of screen (topBoundY) when phone is turned upside-down!
                    val screenGx: Float
                    val screenGy: Float
                    when (rotation) {
                        Surface.ROTATION_90 -> {
                            screenGx = rawY
                            screenGy = rawX
                        }
                        Surface.ROTATION_180 -> {
                            screenGx = rawX
                            screenGy = -rawY
                        }
                        Surface.ROTATION_270 -> {
                            screenGx = -rawY
                            screenGy = -rawX
                        }
                        else -> {
                            screenGx = -rawX
                            screenGy = rawY
                        }
                    }
                    // Low-pass smooth to prevent sensor jitter
                    val alpha = 0.78f
                    filteredGx = alpha * filteredGx + (1f - alpha) * screenGx
                    filteredGy = alpha * filteredGy + (1f - alpha) * screenGy

                    val deadZone = 1.65f
                    val activeX = if (abs(filteredGx) > deadZone) filteredGx else 0f
                    val activeY = if (abs(filteredGy) > 1.9f) filteredGy else 0f
                    physicsEngine.tiltAccelX = activeX.coerceIn(-9.5f, 9.5f)
                    physicsEngine.tiltAccelY = activeY.coerceIn(-9.5f, 9.5f)

                    val needsGravityWake = abs(activeX) > 2.2f ||
                        activeY < -2.2f ||
                        (activeY >= -1.5f && motion.posY < floorY - 2f)
                    if (!motion.isDragging && !motion.isEdgePeeking && needsGravityWake) {
                        physicsEngine.resetIdleTimerAndWake(startled = false)
                        physicsEngine.start()
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }

            try {
                // Use battery-friendly SENSOR_DELAY_NORMAL (~5Hz) instead of 50Hz SENSOR_DELAY_GAME
                sensorManager.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_NORMAL)
            } catch (t: Throwable) {
                Log.w(TAG_MASCOT_GL, "Accelerometer register skipped: ${t.message}")
            }

            onDispose {
                physicsEngine.tiltAccelX = 0f
                physicsEngine.tiltAccelY = 0f
                try {
                    sensorManager.unregisterListener(listener)
                } catch (_: Throwable) {
                }
            }
        }

        // Lifecycle cleanup for Choreographer physics, sensors, and OpenGL video view
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        isHostResumed = true
                        chromaVideoViewRef?.onHostResume()
                        if (isMusicPlaying || motion.isAirborne || motion.isDragging) {
                            physicsEngine.start()
                        }
                    }
                    Lifecycle.Event.ON_PAUSE -> {
                        isHostResumed = false
                        physicsEngine.stop()
                        chromaVideoViewRef?.onHostPause()
                    }
                    Lifecycle.Event.ON_DESTROY -> {
                        isHostResumed = false
                        physicsEngine.stop()
                        chromaVideoViewRef?.releaseResources()
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                isHostResumed = false
                lifecycleOwner.lifecycle.removeObserver(observer)
                physicsEngine.stop()
                MascotSongDropTargetRegistry.setDraggingActive(false)
            }
        }

        // Sync dragging flag with Song & Me-Tab Action Drop Target Registry (without recomposing parent)
        val holdProgressState = remember { mutableFloatStateOf(0f) }

        val currentOnDoubleTap by rememberUpdatedState(onDoubleTapPauseMusic)
        val currentOnPlayHover by rememberUpdatedState(onPlaySongFromMascotHover)
        val currentOnMascotEvent by rememberUpdatedState(onMascotStateEvent)
        val currentIsMusicPlaying by rememberUpdatedState(isMusicPlaying)

        LaunchedEffect(physicsEngine) {
            snapshotFlow { motion.isDragging }.collectLatest { dragging ->
                MascotSongDropTargetRegistry.setDraggingActive(dragging)
                if (!dragging) {
                    holdProgressState.floatValue = 0f
                    MascotSongDropTargetRegistry.hoveredTrackId = null
                    MascotSongDropTargetRegistry.hoveredTrackTitle = ""
                    MascotSongDropTargetRegistry.hoveredActionId = null
                    MascotSongDropTargetRegistry.hoveredActionTitle = ""
                    MascotSongDropTargetRegistry.holdProgress = 0f
                    return@collectLatest
                }

                var hoveredElapsedMs = 0L
                var activeHoldThresholdMs = MascotSongDropTargetRegistry.HOLD_TO_PLAY_DURATION_MS
                var lastCandidateKey: String? = null
                val pollStepMs = 25L
                while (motion.isDragging) {
                    delay(pollStepMs)
                    val rootOff = overlayRootOffsetHolder[0]
                    val centerRootX = rootOff.x + motion.posX + mascotBoxWidthPx * 0.5f
                    val centerRootY = rootOff.y + motion.posY + mascotBoxHeightPx * 0.52f

                    // Auto-scroll song/video/Me list gently when dragged near top or bottom edges
                    if (centerRootY < screenHeightPx * 0.22f) {
                        MascotSongDropTargetRegistry.requestAutoScroll(-16f)
                    } else if (centerRootY > screenHeightPx * 0.76f) {
                        MascotSongDropTargetRegistry.requestAutoScroll(16f)
                    }

                    val isHeldStationary = abs(motion.velX) < 420f && abs(motion.velY) < 420f
                    val hitTrack = MascotSongDropTargetRegistry.findSongAt(centerRootX, centerRootY)
                    val hitAction = if (hitTrack == null) {
                        MascotSongDropTargetRegistry.findActionAt(centerRootX, centerRootY)
                    } else {
                        null
                    }

                    if (hitTrack != null && isHeldStationary) {
                        activeHoldThresholdMs = MascotSongDropTargetRegistry.HOLD_TO_PLAY_DURATION_MS
                        val key = "song:${hitTrack.id}"
                        if (key == lastCandidateKey) {
                            hoveredElapsedMs += pollStepMs
                        } else {
                            lastCandidateKey = key
                            hoveredElapsedMs = pollStepMs
                        }
                        val progress = (hoveredElapsedMs / activeHoldThresholdMs.toFloat()).coerceIn(0f, 1f)
                        holdProgressState.floatValue = progress
                        MascotSongDropTargetRegistry.hoveredTrackId = hitTrack.id
                        MascotSongDropTargetRegistry.hoveredTrackTitle = hitTrack.cleanTitle
                        MascotSongDropTargetRegistry.hoveredActionId = null
                        MascotSongDropTargetRegistry.hoveredActionTitle = ""
                        MascotSongDropTargetRegistry.holdProgress = progress

                        if (hoveredElapsedMs >= activeHoldThresholdMs) {
                            triggerShortHapticPulse(context, haptic)
                            val playedViaRegistry = MascotSongDropTargetRegistry.triggerPlaySong(hitTrack)
                            if (!playedViaRegistry) {
                                currentOnPlayHover(hitTrack)
                            }
                            chromaVideoViewRef?.setDancingState(shouldPlay = true, playbackSpeed = 1.0f)
                            hoveredElapsedMs = 0L
                            holdProgressState.floatValue = 0f
                            MascotSongDropTargetRegistry.hoveredTrackId = null
                            MascotSongDropTargetRegistry.hoveredTrackTitle = ""
                            MascotSongDropTargetRegistry.holdProgress = 0f

                            physicsEngine.onDragReleased()
                            break
                        }
                    } else if (hitAction != null && isHeldStationary) {
                        activeHoldThresholdMs = MascotSongDropTargetRegistry.HOLD_TO_OPEN_ACTION_MS
                        val key = "action:${hitAction.id}"
                        if (key == lastCandidateKey) {
                            hoveredElapsedMs += pollStepMs
                        } else {
                            lastCandidateKey = key
                            hoveredElapsedMs = pollStepMs
                        }
                        val progress = (hoveredElapsedMs / activeHoldThresholdMs.toFloat()).coerceIn(0f, 1f)
                        holdProgressState.floatValue = progress
                        MascotSongDropTargetRegistry.hoveredActionId = hitAction.id
                        MascotSongDropTargetRegistry.hoveredActionTitle = hitAction.title
                        MascotSongDropTargetRegistry.hoveredTrackId = null
                        MascotSongDropTargetRegistry.hoveredTrackTitle = ""
                        MascotSongDropTargetRegistry.holdProgress = progress

                        if (hoveredElapsedMs >= activeHoldThresholdMs) {
                            triggerShortHapticPulse(context, haptic)
                            try {
                                hitAction.onActivate()
                            } catch (_: Throwable) {
                            }
                            hoveredElapsedMs = 0L
                            holdProgressState.floatValue = 0f
                            MascotSongDropTargetRegistry.hoveredActionId = null
                            MascotSongDropTargetRegistry.hoveredActionTitle = ""
                            MascotSongDropTargetRegistry.holdProgress = 0f
                            physicsEngine.showReactionBadge("✨", holdSec = 0.85f)
                            physicsEngine.onDragReleased()
                            break
                        }
                    } else {
                        lastCandidateKey = null
                        hoveredElapsedMs = 0L
                        holdProgressState.floatValue = 0f
                        MascotSongDropTargetRegistry.hoveredTrackId = null
                        MascotSongDropTargetRegistry.hoveredTrackTitle = ""
                        MascotSongDropTargetRegistry.hoveredActionId = null
                        MascotSongDropTargetRegistry.hoveredActionTitle = ""
                        MascotSongDropTargetRegistry.holdProgress = 0f
                    }
                }
            }
        }

        // Video loops seamlessly while audio/bg-video-audio plays; paused cleanly on frame 0 when silent
        val shouldPlayMascotVideo = isMusicPlaying
        val targetVideoSpeed = if (isMusicPlaying) animSpeedMultiplier.coerceIn(0.8f, 1.5f) else 1.0f

        LaunchedEffect(chromaVideoViewRef, activeAssetPath) {
            chromaVideoViewRef?.setVideoAssetPath(activeAssetPath)
        }
        LaunchedEffect(chromaVideoViewRef, shouldPlayMascotVideo, targetVideoSpeed) {
            chromaVideoViewRef?.setDancingState(
                shouldPlay = shouldPlayMascotVideo,
                playbackSpeed = targetVideoSpeed
            )
        }

        val showShockwaveOrTrail by remember {
            derivedStateOf { motion.shockwaves.isNotEmpty() || motion.flingTrail.isNotEmpty() }
        }
        val showEffectsCanvas by remember(isMusicPlaying) {
            derivedStateOf {
                isMusicPlaying ||
                    motion.isDragging ||
                    motion.isSleeping ||
                    motion.isPettingLoveMode ||
                    motion.isNamasteMode ||
                    motion.isTurboBoostMode ||
                    motion.isDiscoSpotlightMode ||
                    motion.isFestivalMode ||
                    motion.festivalBurstTimerSec > 0f ||
                    motion.isFlowerShowerMode ||
                    motion.flowerShowerTimerSec > 0f ||
                    holdProgressState.floatValue > 0.01f
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) {
                        val pos = coords.positionInRoot()
                        if (pos != overlayRootOffsetHolder[0]) {
                            overlayRootOffsetHolder[0] = pos
                        }
                    }
                }
        ) {
            // =========================================================================
            // 0. SCREEN-SPACE BOUNCE SHOCKWAVE RINGS + FLING SPARKLE TRAIL
            // =========================================================================
            if (showShockwaveOrTrail) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Expanding glowing shockwave / dust ring under feet on every floor bounce
                    for (ring in motion.shockwaves) {
                        val p = (ring.ageSec / ring.durationSec).coerceIn(0f, 1f)
                        val alpha = (1f - p) * 0.78f
                        val rx = (22f + p * 68f).dp.toPx() * 0.45f
                        val ry = (7f + p * 16f).dp.toPx() * 0.45f
                        drawOval(
                            color = ring.color.copy(alpha = alpha),
                            topLeft = Offset(ring.centerX - rx, ring.centerY - ry),
                            size = Size(rx * 2f, ry * 2f),
                            style = Stroke(width = (3.2f * (1f - p * 0.65f)).dp.toPx())
                        )
                    }
                    // Soft fading neon sparkle trail dots along airborne fling trajectory
                    for (dot in motion.flingTrail) {
                        val p = (dot.ageSec / dot.durationSec).coerceIn(0f, 1f)
                        val alpha = (1f - p) * 0.72f
                        val rad = (7.5f * (1f - p * 0.55f)).dp.toPx()
                        drawCircle(
                            color = dot.color.copy(alpha = alpha * 0.35f),
                            radius = rad * 1.9f,
                            center = Offset(dot.x, dot.y)
                        )
                        drawCircle(
                            color = dot.color.copy(alpha = alpha),
                            radius = rad,
                            center = Offset(dot.x, dot.y)
                        )
                    }
                }
            }

            // =========================================================================
            // 1. DYNAMIC FLOOR SHADOW (GPU-only graphicsLayer + cached radial Brush, zero recomposition)
            // =========================================================================
            val shadowWidthDp = mascotBoxWidthDp * 0.74f
            val shadowHeightDp = 16.dp
            val shadowWidthPx = with(density) { shadowWidthDp.toPx() }
            val shadowY = (floorY + mascotBoxHeightPx - with(density) { 12.dp.toPx() }).roundToInt()
            val maxShadowHeight = max(120f, floorY - topBoundY)

            Box(
                modifier = Modifier
                    .offset {
                        val sx = motion.posX + (mascotBoxWidthPx - shadowWidthPx) * 0.5f
                        IntOffset(sx.roundToInt(), shadowY)
                    }
                    .size(width = shadowWidthDp, height = shadowHeightDp)
                    .graphicsLayer {
                        val heightAboveFloor = max(0f, floorY - motion.posY)
                        val heightRatio = (heightAboveFloor / maxShadowHeight).coerceIn(0f, 1f)
                        val sc = (1f - heightRatio * 0.64f).coerceIn(0.28f, 1f)
                        scaleX = sc
                        scaleY = sc
                        alpha = (1f - heightRatio * 0.82f).coerceIn(0.10f, 1f)
                    }
                    .drawWithCache {
                        val radius = max(size.width, size.height) * 0.55f
                        val brush = Brush.radialGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.46f),
                                Color.Black.copy(alpha = 0.21f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.5f),
                            radius = radius.coerceAtLeast(1f)
                        )
                        onDrawBehind {
                            drawOval(brush = brush)
                        }
                    }
            )

            // =========================================================================
            // 2. FLOATING EFFECTS CANVAS (Reads animation states only inside DrawScope)
            // =========================================================================
            val fxPaddingDp = 28.dp
            val fxPaddingPx = with(density) { fxPaddingDp.toPx() }
            val beamPath1 = remember { Path() }
            val beamPath2 = remember { Path() }

            if (showEffectsCanvas) {
                Canvas(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (motion.posX - fxPaddingPx).roundToInt(),
                                (motion.posY - fxPaddingPx).roundToInt()
                            )
                        }
                        .size(
                            width = mascotBoxWidthDp + fxPaddingDp * 2,
                            height = mascotBoxHeightDp + fxPaddingDp * 2
                        )
                ) {
                    val w = size.width
                    val h = size.height
                    val t = motion.fxClockSec
                    val center = Offset(w * 0.5f, h * 0.52f)
                    val festivalActive = motion.isFestivalMode || motion.festivalBurstTimerSec > 0f
                    val flowerActive = motion.isFlowerShowerMode || motion.flowerShowerTimerSec > 0f
                    val holdProgress = holdProgressState.floatValue
                    val beatEnergy = liveBeatEnergyState.floatValue

                    // A-Disco. Rotating Dual Neon Laser Spotlight Beams behind Mascot (reused Path objects)
                    if (motion.isDiscoSpotlightMode) {
                        val beamSweep = sin(t * 2.8f) * 18f
                        val beamOriginX = w * 0.5f
                        val beamOriginY = h * 0.06f
                        beamPath1.reset()
                        beamPath1.moveTo(beamOriginX, beamOriginY)
                        beamPath1.lineTo(w * (0.16f + beamSweep * 0.008f), h * 0.92f)
                        beamPath1.lineTo(w * (0.44f + beamSweep * 0.008f), h * 0.92f)
                        beamPath1.close()

                        beamPath2.reset()
                        beamPath2.moveTo(beamOriginX, beamOriginY)
                        beamPath2.lineTo(w * (0.56f - beamSweep * 0.008f), h * 0.92f)
                        beamPath2.lineTo(w * (0.84f - beamSweep * 0.008f), h * 0.92f)
                        beamPath2.close()

                        drawPath(path = beamPath1, brush = MASCOT_SPOTLIGHT_BRUSH_1)
                        drawPath(path = beamPath2, brush = MASCOT_SPOTLIGHT_BRUSH_2)
                    }

                    // A0. Soft glowing cyan-violet levitation aura behind mascot while lifted
                    if (motion.isDragging) {
                        val pulse = 0.88f + sin(t * 9f) * 0.12f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF00E5FF).copy(alpha = 0.28f * pulse),
                                    Color(0xFFB388FF).copy(alpha = 0.18f * pulse),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = min(w, h) * 0.46f
                            ),
                            radius = min(w, h) * 0.46f,
                            center = center
                        )
                    } else if (festivalActive) {
                        // Vibrant Festival golden-magenta-cyan celebration halo
                        val festPulse = 0.86f + sin(t * 7.2f) * 0.14f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFFFFD54F).copy(alpha = 0.34f * festPulse),
                                    Color(0xFFE040FB).copy(alpha = 0.20f * festPulse),
                                    Color(0xFF00E5FF).copy(alpha = 0.10f * festPulse),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = min(w, h) * 0.48f
                            ),
                            radius = min(w, h) * 0.48f,
                            center = center
                        )
                    } else if (motion.isSleeping) {
                        // Cool-blue moonlight halo during Sleepy Mode
                        val moonPulse = 0.85f + sin(t * 1.6f) * 0.15f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF64B5F6).copy(alpha = 0.24f * moonPulse),
                                    Color(0xFF1E88E5).copy(alpha = 0.10f * moonPulse),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = min(w, h) * 0.44f
                            ),
                            radius = min(w, h) * 0.44f,
                            center = center
                        )
                    } else if (motion.isPettingLoveMode) {
                        // Warm neon pink happy love glow while being petted
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFFFF4081).copy(alpha = 0.26f),
                                    Color(0xFFFF80AB).copy(alpha = 0.12f),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = min(w, h) * 0.44f
                            ),
                            radius = min(w, h) * 0.44f,
                            center = center
                        )
                    } else if (isMusicPlaying) {
                        // Subtle cyan beat-energy glow pulse while dancing to music
                        val beatPulse = (0.18f + beatEnergy.coerceIn(0.2f, 1.0f) * 0.16f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF00E5FF).copy(alpha = beatPulse),
                                    auraEffect.secondaryColor.copy(alpha = beatPulse * 0.45f),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = min(w, h) * 0.45f
                            ),
                            radius = min(w, h) * 0.45f,
                            center = center
                        )
                    }

                    // A1. Festival Mode Confetti & Golden Sparkle Fireworks around Mascot
                    if (festivalActive) {
                        for (i in 0..7) {
                            val phase = ((t * 0.78f + i * 0.125f) % 1f)
                            val alpha = sin(phase * PI.toFloat()).coerceIn(0f, 1f) * 0.95f
                            val angle = (i * 0.785f) + t * 1.35f
                            val orbitR = min(w, h) * (0.24f + phase * 0.24f)
                            val cx = w * 0.5f + cos(angle) * orbitR
                            val cy = h * 0.46f + sin(angle) * orbitR * 0.85f - phase * 14f
                            val cColor = MASCOT_FESTIVAL_COLORS[i % MASCOT_FESTIVAL_COLORS.size].copy(alpha = alpha)
                            if (i % 2 == 0) {
                                drawSparkleStar(
                                    center = Offset(cx, cy),
                                    radius = 5.5.dp.toPx(),
                                    color = cColor
                                )
                            } else {
                                drawCircle(
                                    color = cColor,
                                    radius = 3.5.dp.toPx(),
                                    center = Offset(cx, cy)
                                )
                            }
                        }
                    }

                    // A2. Flower Petal Shower (Phoolon Ki Baarish) — lightweight zero-lag floating petals
                    if (flowerActive || motion.isNamasteMode) {
                        for (i in 0..8) {
                            val fallProgress = ((t * 0.52f + i * 0.11f) % 1f)
                            val petalAlpha = sin(fallProgress * PI.toFloat()).coerceIn(0f, 1f) * 0.94f
                            val swayX = sin(t * 2.4f + i * 1.1f) * (w * 0.12f)
                            val baseLaneX = w * (0.16f + (i % 5) * 0.17f)
                            val px = (baseLaneX + swayX).coerceIn(w * 0.08f, w * 0.92f)
                            val py = h * (0.10f + fallProgress * 0.78f)
                            val pColor = MASCOT_PETAL_COLORS[i % MASCOT_PETAL_COLORS.size].copy(alpha = petalAlpha)
                            val pRadius = (3.8f + (i % 3) * 1.1f).dp.toPx()
                            drawOval(
                                color = pColor,
                                topLeft = Offset(px - pRadius, py - pRadius * 0.65f),
                                size = Size(pRadius * 2f, pRadius * 1.3f)
                            )
                            drawOval(
                                color = pColor.copy(alpha = petalAlpha * 0.85f),
                                topLeft = Offset(px - pRadius * 0.65f, py - pRadius),
                                size = Size(pRadius * 1.3f, pRadius * 2f)
                            )
                            drawCircle(
                                color = Color(0xFFFFF59D).copy(alpha = petalAlpha),
                                radius = pRadius * 0.34f,
                                center = Offset(px, py)
                            )
                        }
                    }

                    // A. Glowing neon-green circular progress ring (0% -> 100%) during drag & hold
                    if (motion.isDragging && holdProgress > 0.01f) {
                        val ringStroke = 5.5.dp.toPx()
                        val ringDiameter = min(w, h) * 0.90f
                        val ringTopLeft = Offset((w - ringDiameter) * 0.5f, (h - ringDiameter) * 0.50f)
                        drawArc(
                            color = Color(0xFF00FF88).copy(alpha = 0.22f),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = ringTopLeft,
                            size = Size(ringDiameter, ringDiameter),
                            style = Stroke(width = ringStroke * 1.45f, cap = StrokeCap.Round)
                        )
                        drawArc(
                            brush = MASCOT_RING_SWEEP_BRUSH,
                            startAngle = -90f,
                            sweepAngle = 360f * holdProgress,
                            useCenter = false,
                            topLeft = ringTopLeft,
                            size = Size(ringDiameter, ringDiameter),
                            style = Stroke(width = ringStroke, cap = StrokeCap.Round)
                        )
                    }

                    // B. Floating glowing musical notes (♪ ♫) rising near headphones while music plays
                    if (isMusicPlaying) {
                        for (i in 0..3) {
                            val phase = ((t * 0.62f + i * 0.25f) % 1f)
                            val alpha = sin(phase * PI.toFloat()).coerceIn(0f, 1f) * 0.92f
                            val sideSign = if (i % 2 == 0) -1f else 1f
                            val noteX = w * 0.5f + sideSign * (w * 0.27f + sin(phase * 5.2f + i) * 10f)
                            val noteY = h * 0.30f - phase * (h * 0.26f)
                            val noteColor = if (i % 2 == 0) auraEffect.primaryColor else auraEffect.secondaryColor
                            val noteSize = (6.5f + (i % 2) * 2.5f).dp.toPx()
                            drawCircle(
                                color = noteColor.copy(alpha = alpha * 0.28f),
                                radius = noteSize * 1.45f,
                                center = Offset(noteX, noteY)
                            )
                            drawFloatingMusicNote(
                                center = Offset(noteX, noteY),
                                size = noteSize,
                                color = noteColor.copy(alpha = alpha),
                                isDoubleNote = (i % 2 == 1)
                            )
                        }
                    }

                    // C. Animated sweat-drops & startled sparks when picked up in the air
                    if (motion.isDragging) {
                        for (i in 0..4) {
                            val phase = ((t * 1.25f + i * 0.20f) % 1f)
                            val alpha = sin(phase * PI.toFloat()).coerceIn(0f, 1f)
                            val angle = -PI.toFloat() * 0.85f + i * (PI.toFloat() * 0.17f)
                            val radius = min(w, h) * (0.34f + phase * 0.14f)
                            val px = w * 0.5f + cos(angle) * radius
                            val py = h * 0.34f + sin(angle) * radius * 0.72f
                            if (i % 2 == 0) {
                                drawSparkleStar(
                                    center = Offset(px, py),
                                    radius = 5.5.dp.toPx(),
                                    color = Color(0xFFFFF176).copy(alpha = alpha)
                                )
                            } else {
                                drawReactionDrop(
                                    center = Offset(px, py),
                                    radius = 4.2.dp.toPx(),
                                    color = Color(0xFF40C4FF).copy(alpha = alpha)
                                )
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // 3. REAL-TIME OPENGL ES 2.0 CHROMA-KEY MP4 MASCOT CONTAINER
            //    GestureDetector (Single Tap Poke / Wake-Up / Double-Tap Play-Pause) +
            //    Petting Rub Detector + Raw-Screen Drag, Edge Peek & Gravity Fling
            // =========================================================================
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            motion.posX.roundToInt(),
                            motion.posY.roundToInt()
                        )
                    }
                    .size(width = mascotBoxWidthDp, height = mascotBoxHeightDp)
                    .testTag("mascot_chroma_video_container"),
                contentAlignment = Alignment.Center
            ) {
                val hasValidActiveMp4 = remember(context, activeAssetPath) {
                    MascotAssetScanner.isAssetValidMp4(context, activeAssetPath)
                }

                AndroidView(
                    factory = { ctx ->
                        val container = FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            isClickable = true
                            isFocusable = true
                        }

                        if (MascotAssetScanner.isAssetValidMp4(ctx, activeAssetPath)) {
                            fun mountSoftwareFallback() {
                                try {
                                    container.removeAllViews()
                                    val swView = SoftwareChromaKeyVideoView(ctx)
                                    swView.layoutParams = FrameLayout.LayoutParams(
                                        FrameLayout.LayoutParams.MATCH_PARENT,
                                        FrameLayout.LayoutParams.MATCH_PARENT
                                    )
                                    swView.setVideoAssetPath(activeAssetPath)
                                    swView.setDancingState(
                                        shouldPlay = shouldPlayMascotVideo,
                                        playbackSpeed = targetVideoSpeed
                                    )
                                    container.addView(swView)
                                    chromaVideoViewRef = swView
                                } catch (_: Throwable) {
                                    chromaVideoViewRef = null
                                }
                            }

                            try {
                                val (videoView, videoSurface) = createCompatibleMascotVideoView(
                                    context = ctx,
                                    useZOrderOnTop = true,
                                    onHardwareGlFailure = { mountSoftwareFallback() }
                                )
                                videoView.layoutParams = FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT
                                )
                                videoSurface.setVideoAssetPath(activeAssetPath)
                                videoSurface.setDancingState(
                                    shouldPlay = shouldPlayMascotVideo,
                                    playbackSpeed = targetVideoSpeed
                                )
                                container.addView(videoView)
                                chromaVideoViewRef = videoSurface
                            } catch (_: Throwable) {
                                mountSoftwareFallback()
                            }
                        } else {
                            chromaVideoViewRef = null
                        }

                        var downRawX = 0f
                        var downRawY = 0f
                        var lastRawX = 0f
                        var lastRawY = 0f
                        var startPosX = 0f
                        var startPosY = 0f
                        var movedBeyondSlop = false
                        var rubDirectionSign = 0
                        var rubReversalCount = 0
                        var lastRubHapticMs = 0L
                        var velocityTracker: VelocityTracker? = null
                        val touchSlopPx = max(32f, ViewConfiguration.get(ctx).scaledTouchSlop * 1.35f)
                        val longPressHandler = Handler(Looper.getMainLooper())
                        var longPressTriggered = false
                        val openSettingsRunnable = Runnable {
                            if (!longPressTriggered) {
                                val distNow = hypot(lastRawX - downRawX, lastRawY - downRawY)
                                if (distNow <= touchSlopPx * 1.5f) {
                                    longPressTriggered = true
                                    movedBeyondSlop = false
                                    motion.isDragging = false
                                    motion.velX = 0f
                                    motion.velY = 0f
                                    motion.posX = startPosX
                                    motion.posY = startPosY
                                    triggerShortHapticPulse(ctx, haptic)
                                    showMascotFeatureHub = !showMascotFeatureHub
                                }
                            }
                        }

                        val gestureDetector = GestureDetector(
                            ctx,
                            object : GestureDetector.SimpleOnGestureListener() {
                                override fun onDown(e: MotionEvent): Boolean = true

                                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                                    if (longPressTriggered) return true
                                    currentOnMascotEvent(MascotPlaybackEvent.UserInteractionWake)
                                    if (motion.isSleeping) {
                                        triggerShortHapticPulse(ctx, haptic)
                                        physicsEngine.resetIdleTimerAndWake(startled = true)
                                    } else if (motion.isEdgePeeking) {
                                        triggerMicroTickHaptic(ctx)
                                        physicsEngine.jumpOutFromEdgePeek()
                                    } else {
                                        triggerMicroTickHaptic(ctx)
                                        physicsEngine.triggerCuteHop(upwardSpeedPx = 880f, spawnPokeBurst = true)
                                    }
                                    return true
                                }

                                override fun onDoubleTap(e: MotionEvent): Boolean {
                                    if (longPressTriggered) return true
                                    triggerShortHapticPulse(ctx, haptic)
                                    val wasPlaying = currentIsMusicPlaying
                                    currentOnDoubleTap()
                                    physicsEngine.triggerCuteHop(upwardSpeedPx = 780f, spawnPokeBurst = false)
                                    Toast.makeText(
                                        ctx,
                                        if (wasPlaying) "Music paused" else "Music resumed",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    return true
                                }

                                override fun onLongPress(e: MotionEvent) {
                                    openSettingsRunnable.run()
                                }
                            }
                        )

                        container.setOnTouchListener { _: View, event: MotionEvent ->
                            gestureDetector.onTouchEvent(event)

                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    downRawX = event.rawX
                                    downRawY = event.rawY
                                    lastRawX = event.rawX
                                    lastRawY = event.rawY
                                    startPosX = motion.posX
                                    startPosY = motion.posY
                                    movedBeyondSlop = false
                                    longPressTriggered = false
                                    rubDirectionSign = 0
                                    rubReversalCount = 0
                                    longPressHandler.removeCallbacks(openSettingsRunnable)
                                    longPressHandler.postDelayed(openSettingsRunnable, 420L)
                                    velocityTracker?.recycle()
                                    velocityTracker = VelocityTracker.obtain()
                                    velocityTracker?.addMovement(event)
                                    true
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    if (longPressTriggered) return@setOnTouchListener true
                                    velocityTracker?.addMovement(event)
                                    val dx = event.rawX - downRawX
                                    val dy = event.rawY - downRawY
                                    val stepX = event.rawX - lastRawX
                                    lastRawX = event.rawX
                                    lastRawY = event.rawY

                                    val distFromDown = hypot(dx, dy)
                                    if (distFromDown > touchSlopPx * 1.5f) {
                                        longPressHandler.removeCallbacks(openSettingsRunnable)
                                    }

                                    // Detect gentle back-and-forth petting rub inside mascot bounds without dragging away
                                    if (!movedBeyondSlop && abs(dy) < 42f && distFromDown < 68f && abs(stepX) > 4.5f) {
                                        val sign = if (stepX > 0f) 1 else -1
                                        if (rubDirectionSign != 0 && sign != rubDirectionSign) {
                                            rubReversalCount++
                                            if (rubReversalCount >= 3) {
                                                longPressHandler.removeCallbacks(openSettingsRunnable)
                                                val nowMs = SystemClock.uptimeMillis()
                                                if (nowMs - lastRubHapticMs > 280L) {
                                                    lastRubHapticMs = nowMs
                                                    triggerMicroTickHaptic(ctx)
                                                    physicsEngine.triggerPettingLoveMode()
                                                }
                                            }
                                        }
                                        rubDirectionSign = sign
                                    }

                                    // Enter full finger-lift drag once moved beyond drag threshold (and not purely petting)
                                    val dragThreshold = if (rubReversalCount >= 2) 78f else touchSlopPx
                                    if (!movedBeyondSlop && distFromDown > dragThreshold) {
                                        movedBeyondSlop = true
                                        longPressHandler.removeCallbacks(openSettingsRunnable)
                                        currentOnMascotEvent(MascotPlaybackEvent.UserInteractionWake)
                                        physicsEngine.onDragStarted()
                                    }
                                    if (movedBeyondSlop) {
                                        velocityTracker?.computeCurrentVelocity(1000, 2600f)
                                        val vx = velocityTracker?.xVelocity ?: 0f
                                        val vy = velocityTracker?.yVelocity ?: 0f
                                        physicsEngine.onDragMoved(
                                            newX = startPosX + dx,
                                            newY = startPosY + dy,
                                            dragVelX = vx,
                                            dragVelY = vy
                                        )
                                    }
                                    true
                                }
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                    longPressHandler.removeCallbacks(openSettingsRunnable)
                                    if (movedBeyondSlop && !longPressTriggered) {
                                        velocityTracker?.computeCurrentVelocity(1000, 2600f)
                                        val releaseVx = (velocityTracker?.xVelocity ?: 0f).coerceIn(-2200f, 2200f)
                                        val releaseVy = (velocityTracker?.yVelocity ?: 0f).coerceIn(-2200f, 2200f)
                                        motion.velX = releaseVx
                                        motion.velY = releaseVy
                                        physicsEngine.onDragReleased()
                                    }
                                    velocityTracker?.recycle()
                                    velocityTracker = null
                                    movedBeyondSlop = false
                                    rubReversalCount = 0
                                    rubDirectionSign = 0
                                    true
                                }
                                else -> true
                            }
                        }

                        container
                    },
                    update = {},
                    modifier = Modifier.fillMaxSize()
                )

                // Popping Comic Reaction Badge & Floating Glyphs (isolated recomposition scope)
                MascotReactionBadgeAndGlyphsOverlay(
                    motion = motion,
                    mascotBoxWidthDp = mascotBoxWidthDp,
                    mascotBoxHeightDp = mascotBoxHeightDp
                )

                if (!hasValidActiveMp4) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xCC0D1526))
                            .border(1.dp, Color(0xFF00E676).copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Add Rabbit_dance.mp4\n(>10 KB) to assets",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            lineHeight = 12.sp
                        )
                    }
                }
            }

            // =========================================================================
            // 4. LONG-PRESS LIVE MASCOT QUICK SETTINGS STUDIO
            //    Tap outside to dismiss • Clean organized Actions, Music, & Settings
            // =========================================================================
            if (showMascotFeatureHub) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            showMascotFeatureHub = false
                        }
                )
            }
            AnimatedVisibility(
                visible = showMascotFeatureHub,
                enter = fadeIn() + scaleIn(initialScale = 0.94f),
                exit = fadeOut() + scaleOut(targetScale = 0.94f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(
                        start = 14.dp,
                        end = 14.dp,
                        top = 24.dp,
                        bottom = (bottomClearanceDp * 0.45f).coerceIn(16.dp, 88.dp)
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .heightIn(max = 430.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFA111A2E), Color(0xFA090E1A))
                            )
                        )
                        .border(
                            width = 1.4.dp,
                            brush = Brush.horizontalGradient(
                                listOf(auraEffect.primaryColor, Color(0xFF00E5FF), auraEffect.secondaryColor)
                            ),
                            shape = RoundedCornerShape(24.dp)
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { /* absorb card taps */ }
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp)
                        .testTag("mascot_long_press_settings_panel"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isHindi) {
                                    "✨ ${MascotAssetScanner.displayNameForAsset(activeAssetPath)} सेटिंग्स"
                                } else {
                                    "✨ ${MascotAssetScanner.displayNameForAsset(activeAssetPath)} Studio"
                                },
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isHindi) {
                                    "डबल-टैप: Play/Pause • हाथ फेरने पर प्यार 💖"
                                } else {
                                    "Double-tap: Play/Pause • Rub gently to pet 💖"
                                },
                                color = Color(0xFF69F0AE),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { showMascotFeatureHub = false }
                                .testTag("mascot_hub_close_btn"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "✕",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }

                    // Section 1: Fun Mascot Effects (Organized 2-row 4-column Grid)
                    Text(
                        text = if (isHindi) "मैस्कॉट मज़ेदार एक्शन" else "Fun Mascot Tricks",
                        color = Color.White.copy(alpha = 0.72f),
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            MascotDockTile(
                                label = if (isHindi) "🙏 नमस्ते" else "🙏 Namaste",
                                color = Color(0xFFFFD54F),
                                filled = motion.isNamasteMode,
                                modifier = Modifier.weight(1f)
                            ) {
                                triggerShortHapticPulse(context, haptic)
                                physicsEngine.triggerNamasteGreeting()
                            }
                            MascotDockTile(
                                label = if (isHindi) "🌸 फूल वर्षा" else "🌸 Flowers",
                                color = Color(0xFFFF80AB),
                                filled = motion.isFlowerShowerMode,
                                modifier = Modifier.weight(1f)
                            ) {
                                triggerShortHapticPulse(context, haptic)
                                physicsEngine.triggerFlowerPetalShower(toggleMode = true)
                            }
                            MascotDockTile(
                                label = if (isHindi) "🎉 फेस्टिवल" else "🎉 Festival",
                                color = Color(0xFFFFAB40),
                                filled = motion.isFestivalMode,
                                modifier = Modifier.weight(1f)
                            ) {
                                triggerShortHapticPulse(context, haptic)
                                physicsEngine.triggerFestivalCelebration(toggleFestival = true)
                            }
                            MascotDockTile(
                                label = if (isHindi) "🪩 लेज़र" else "🪩 Disco",
                                color = Color(0xFFE040FB),
                                filled = motion.isDiscoSpotlightMode,
                                modifier = Modifier.weight(1f)
                            ) {
                                triggerMicroTickHaptic(context)
                                physicsEngine.toggleDiscoSpotlight()
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            MascotDockTile(
                                label = if (isHindi) "🚀 टर्बो" else "🚀 Turbo",
                                color = Color(0xFF00E5FF),
                                filled = motion.isTurboBoostMode,
                                modifier = Modifier.weight(1f)
                            ) {
                                triggerShortHapticPulse(context, haptic)
                                physicsEngine.triggerTurboRocketBoost()
                            }
                            MascotDockTile(
                                label = if (isHindi) "🤸 360°" else "🤸 360° Flip",
                                color = Color(0xFF00E676),
                                modifier = Modifier.weight(1f)
                            ) {
                                triggerShortHapticPulse(context, haptic)
                                physicsEngine.triggerBackflip360()
                            }
                            MascotDockTile(
                                label = if (isHindi) "🥕 ट्रीट" else "🥕 Treat",
                                color = Color(0xFFFF9100),
                                modifier = Modifier.weight(1f)
                            ) {
                                triggerMicroTickHaptic(context)
                                physicsEngine.triggerTreatFeed()
                            }
                            MascotDockTile(
                                label = if (isHindi) "💖 प्यार" else "💖 Love",
                                color = Color(0xFFFF4081),
                                filled = motion.isPettingLoveMode,
                                modifier = Modifier.weight(1f)
                            ) {
                                triggerMicroTickHaptic(context)
                                physicsEngine.triggerPettingLoveMode()
                            }
                        }
                    }

                    // Section 2: Quick Music Playback Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        MascotDockTile(
                            label = "⏮ Prev",
                            color = Color(0xFF00E5FF),
                            modifier = Modifier.weight(1f)
                        ) { onPrevTrack() }
                        MascotDockTile(
                            label = if (isMusicPlaying) "⏸ Pause" else "▶ Play",
                            color = Color(0xFF00E676),
                            filled = isMusicPlaying,
                            modifier = Modifier.weight(1.15f)
                        ) { onQuickPlayTrigger() }
                        MascotDockTile(
                            label = "⏭ Next",
                            color = Color(0xFF00E5FF),
                            modifier = Modifier.weight(1f)
                        ) { onNextTrack() }
                        MascotDockTile(
                            label = "🔀 Mix",
                            color = Color(0xFFFFD54F),
                            modifier = Modifier.weight(1f)
                        ) { onShufflePlay() }
                    }

                    // Section 3: Mascot Size & Dance Speed
                    Text(
                        text = if (isHindi) "आकार और डांस स्पीड" else "Size & Dance Speed",
                        color = Color.White.copy(alpha = 0.72f),
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(116 to "S", 142 to "M", 168 to "L", 192 to "XL").forEach { (sz, lbl) ->
                            val isSelected = mascotSizeDp.value.roundToInt() == sz
                            MascotDockTile(
                                label = lbl,
                                color = if (isSelected) Color(0xFFFF4081) else Color(0xFF64748B),
                                filled = isSelected,
                                modifier = Modifier.weight(1f)
                            ) {
                                onSelectSizeDp(sz)
                            }
                        }
                        listOf(0.8f to "0.8x", 1.0f to "1.0x", 1.3f to "1.3x").forEach { (spd, lbl) ->
                            val isSelected = abs(animSpeedMultiplier - spd) < 0.08f
                            MascotDockTile(
                                label = lbl,
                                color = if (isSelected) Color(0xFF00E5FF) else Color(0xFF64748B),
                                filled = isSelected,
                                modifier = Modifier.weight(1f)
                            ) {
                                onChangeAnimSpeed(spd)
                            }
                        }
                    }

                    // Section 4: Walk, Note Aura Color & Hide Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        MascotDockTile(
                            label = if (isHindi) {
                                if (autoWalkEnabled) "🚶 वॉक ON" else "🚶 वॉक OFF"
                            } else {
                                if (autoWalkEnabled) "🚶 Walk ON" else "🚶 Walk OFF"
                            },
                            color = Color(0xFF69F0AE),
                            filled = autoWalkEnabled,
                            modifier = Modifier.weight(1.1f)
                        ) {
                            onToggleAutoWalk(!autoWalkEnabled)
                        }
                        MascotDockTile(
                            label = "🌈 ${auraEffect.labelEn}",
                            color = auraEffect.primaryColor,
                            modifier = Modifier.weight(1.25f)
                        ) {
                            val allAuras = MascotAuraEffect.entries
                            val nextIdx = (allAuras.indexOf(auraEffect) + 1) % allAuras.size
                            onSelectAuraEffect(allAuras[nextIdx].id)
                            physicsEngine.triggerCuteHop(upwardSpeedPx = 760f, spawnPokeBurst = true)
                        }
                        MascotDockTile(
                            label = if (isHindi) "👁 छुपाएं" else "👁 Hide",
                            color = Color(0xFFFF5252),
                            modifier = Modifier.weight(0.95f)
                        ) {
                            showMascotFeatureHub = false
                            onHideForSession()
                        }
                    }

                    // Section 5: Auto-discovered MP4 character switcher (only if multiple assets exist)
                    val videoChoices = if (discoveredMp4s.isNotEmpty()) {
                        discoveredMp4s
                    } else {
                        listOf(MascotAssetScanner.DEFAULT_MASCOT_ASSET)
                    }
                    if (videoChoices.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            videoChoices.forEach { asset ->
                                val selected = asset == activeAssetPath
                                MascotDockChip(
                                    label = MascotAssetScanner.displayNameForAsset(asset),
                                    color = Color(0xFF00E676),
                                    filled = selected
                                ) {
                                    activeAssetPath = asset
                                    prefs.edit().putString("selected_mp4_asset_path", asset).apply()
                                    chromaVideoViewRef?.setVideoAssetPath(asset)
                                    physicsEngine.triggerCuteHop(upwardSpeedPx = 820f)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun triggerMicroTickHaptic(context: Context) {
    try {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator != null && vibrator.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(18L, 110))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(18L)
            }
        }
    } catch (_: Throwable) {
    }
}

@Composable
private fun MascotDockTile(
    label: String,
    color: Color,
    filled: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(if (filled) color else color.copy(alpha = 0.15f))
            .border(1.dp, color.copy(alpha = if (filled) 0.95f else 0.60f), RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (filled) contrastContentColor(color) else Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 10.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MascotDockChip(
    label: String,
    color: Color,
    filled: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (filled) color else color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.75f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (filled) contrastContentColor(color) else Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 10.5.sp,
            maxLines = 1
        )
    }
}

private fun triggerShortHapticPulse(
    context: Context,
    composeHaptic: androidx.compose.ui.hapticfeedback.HapticFeedback
) {
    try {
        composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
    } catch (_: Throwable) {
    }
    try {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator != null && vibrator.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(45L)
            }
        }
    } catch (_: Throwable) {
    }
}

private val SHARED_DRAW_PATH = Path()

private fun DrawScope.drawFloatingMusicNote(
    center: Offset,
    size: Float,
    color: Color,
    isDoubleNote: Boolean
) {
    if (isDoubleNote) {
        drawCircle(
            color = color,
            radius = size * 0.48f,
            center = Offset(center.x - size * 0.55f, center.y + size * 0.45f)
        )
        drawCircle(
            color = color,
            radius = size * 0.48f,
            center = Offset(center.x + size * 0.55f, center.y + size * 0.25f)
        )
        SHARED_DRAW_PATH.reset()
        SHARED_DRAW_PATH.moveTo(center.x - size * 0.14f, center.y + size * 0.42f)
        SHARED_DRAW_PATH.lineTo(center.x - size * 0.14f, center.y - size * 0.85f)
        SHARED_DRAW_PATH.lineTo(center.x + size * 0.96f, center.y - size * 1.08f)
        SHARED_DRAW_PATH.lineTo(center.x + size * 0.96f, center.y + size * 0.22f)
        drawPath(
            path = SHARED_DRAW_PATH,
            color = color,
            style = Stroke(width = size * 0.24f, cap = StrokeCap.Round)
        )
    } else {
        drawCircle(
            color = color,
            radius = size * 0.52f,
            center = Offset(center.x - size * 0.22f, center.y + size * 0.42f)
        )
        SHARED_DRAW_PATH.reset()
        SHARED_DRAW_PATH.moveTo(center.x + size * 0.20f, center.y + size * 0.36f)
        SHARED_DRAW_PATH.lineTo(center.x + size * 0.20f, center.y - size * 0.95f)
        SHARED_DRAW_PATH.quadraticTo(
            center.x + size * 0.95f,
            center.y - size * 0.72f,
            center.x + size * 0.82f,
            center.y - size * 0.18f
        )
        drawPath(
            path = SHARED_DRAW_PATH,
            color = color,
            style = Stroke(width = size * 0.24f, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawReactionDrop(
    center: Offset,
    radius: Float,
    color: Color
) {
    SHARED_DRAW_PATH.reset()
    SHARED_DRAW_PATH.moveTo(center.x, center.y - radius * 1.35f)
    SHARED_DRAW_PATH.quadraticTo(center.x + radius, center.y, center.x, center.y + radius)
    SHARED_DRAW_PATH.quadraticTo(center.x - radius, center.y, center.x, center.y - radius * 1.35f)
    SHARED_DRAW_PATH.close()
    drawPath(path = SHARED_DRAW_PATH, color = color)
}

@Composable
private fun MascotReactionBadgeAndGlyphsOverlay(
    motion: MascotLiveMotionState,
    mascotBoxWidthDp: Dp,
    mascotBoxHeightDp: Dp
) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (motion.reactionBadgeAlpha > 0.02f && motion.reactionBadgeText.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-14).dp)
                    .graphicsLayer { alpha = motion.reactionBadgeAlpha }
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xE60D1628))
                    .border(
                        width = 1.2.dp,
                        color = Color(0xFF00E5FF),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = motion.reactionBadgeText,
                    color = Color.White,
                    fontWeight = FontWeight.Black,
                    fontSize = 13.sp
                )
            }
        }

        for (glyph in motion.floatingGlyphs) {
            val p = (glyph.ageSec / glyph.durationSec).coerceIn(0f, 1f)
            val gAlpha = sin(p * PI.toFloat()).coerceIn(0f, 1f)
            val gx = ((glyph.offsetXFrac - 0.5f) * mascotBoxWidthDp.value + glyph.driftX * p).dp
            val gy = ((glyph.startYFrac - 0.5f - p * glyph.riseSpeed) * mascotBoxHeightDp.value).dp
            Text(
                text = glyph.glyph,
                color = glyph.color.copy(alpha = gAlpha),
                fontWeight = FontWeight.Black,
                fontSize = (14f * glyph.scale).sp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(x = gx, y = gy)
            )
        }
    }
}

internal fun DrawScope.drawSparkleStar(
    center: Offset,
    radius: Float,
    color: Color
) {
    drawLine(
        color = color,
        start = Offset(center.x - radius, center.y),
        end = Offset(center.x + radius, center.y),
        strokeWidth = radius * 0.28f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color,
        start = Offset(center.x, center.y - radius),
        end = Offset(center.x, center.y + radius),
        strokeWidth = radius * 0.28f,
        cap = StrokeCap.Round
    )
    val diag = radius * 0.62f
    drawLine(
        color = color.copy(alpha = color.alpha * 0.75f),
        start = Offset(center.x - diag, center.y - diag),
        end = Offset(center.x + diag, center.y + diag),
        strokeWidth = radius * 0.20f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color.copy(alpha = color.alpha * 0.75f),
        start = Offset(center.x + diag, center.y - diag),
        end = Offset(center.x - diag, center.y + diag),
        strokeWidth = radius * 0.20f,
        cap = StrokeCap.Round
    )
}
