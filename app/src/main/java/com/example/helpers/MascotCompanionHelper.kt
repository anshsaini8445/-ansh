package com.example.helpers

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import android.view.ViewGroup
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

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

    fun scanValidMascotVideos(context: Context): List<String> {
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

        return validAssets.sortedWith(
            compareByDescending<String> { it == DEFAULT_MASCOT_ASSET }
                .thenBy { it.lowercase(Locale.US) }
        )
    }

    fun isAssetValidMp4(context: Context, assetPath: String): Boolean {
        var afd: AssetFileDescriptor? = null
        return try {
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
    }

    fun resolveMascotAsset(context: Context, requestedAssetPath: String? = null): String {
        if (!requestedAssetPath.isNullOrBlank() && isAssetValidMp4(context, requestedAssetPath)) {
            return requestedAssetPath
        }
        val discovered = scanValidMascotVideos(context)
        return discovered.firstOrNull() ?: DEFAULT_MASCOT_ASSET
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
 * Transparent OpenGL ES 2.0 video view that decodes real 3D green-screen MP4 mascot videos
 * (`assets/mascots/Rabbit_dance.mp4`) through `MediaPlayer` + `SurfaceTexture` (`GL_TEXTURE_EXTERNAL_OES`)
 * and removes the `#00FF00` chroma key in real time with smooth edge anti-aliasing and green-spill suppression.
 */
class ChromaKeyVideoView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    private val useZOrderOnTop: Boolean = true
) : GLSurfaceView(context, attrs) {

    private val renderer: ChromaKeyRenderer
    private val mainHandler = Handler(Looper.getMainLooper())
    private var glInitialized = false

    init {
        renderer = ChromaKeyRenderer(
            appContext = context.applicationContext,
            requestFrame = { safeRequestRender() },
            mainHandler = mainHandler
        )
        try {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setEGLContextClientVersion(2)
            setEGLContextFactory(SafeEs2ContextFactory())
            setEGLConfigChooser(SafeTranslucentEglConfigChooser())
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
        }
    }

    private class SafeEs2ContextFactory : EGLContextFactory {
        override fun createContext(
            egl: EGL10,
            display: EGLDisplay,
            eglConfig: EGLConfig
        ): EGLContext {
            val attribs = intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 2, EGL10.EGL_NONE)
            return egl.eglCreateContext(display, eglConfig, EGL10.EGL_NO_CONTEXT, attribs)
        }

        override fun destroyContext(
            egl: EGL10,
            display: EGLDisplay,
            context: EGLContext
        ) {
            try {
                egl.eglDestroyContext(display, context)
            } catch (_: Throwable) {
            }
        }

        companion object {
            private const val EGL_CONTEXT_CLIENT_VERSION = 0x3098
        }
    }

    private class SafeTranslucentEglConfigChooser : EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            val preferred = intArrayOf(
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 0,
                EGL10.EGL_STENCIL_SIZE, 0,
                EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT,
                EGL10.EGL_NONE
            )
            chooseFirstMatching(egl, display, preferred)?.let { return it }

            val fallbackWithDepth = intArrayOf(
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 16,
                EGL10.EGL_STENCIL_SIZE, 0,
                EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                EGL10.EGL_NONE
            )
            chooseFirstMatching(egl, display, fallbackWithDepth)?.let { return it }

            val minimal = intArrayOf(
                EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                EGL10.EGL_NONE
            )
            return chooseFirstMatching(egl, display, minimal)
                ?: throw IllegalStateException("No compatible OpenGL ES 2.0 EGLConfig found")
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
            val configs = arrayOfNulls<EGLConfig>(numConfig[0])
            if (!egl.eglChooseConfig(display, spec, configs, configs.size, numConfig)) {
                return null
            }
            return configs.firstOrNull { it != null }
        }

        companion object {
            private const val EGL_OPENGL_ES2_BIT = 4
        }
    }

    fun setVideoAssetPath(assetPath: String) {
        renderer.setVideoAssetPath(assetPath)
        safeRequestRender()
    }

    fun setDancingState(shouldPlay: Boolean, playbackSpeed: Float = 1.0f) {
        renderer.setPlaybackControl(shouldPlay = shouldPlay, speed = playbackSpeed)
        safeRequestRender()
    }

    fun setVisualTransform(
        scaleX: Float,
        scaleY: Float,
        rotationDeg: Float,
        bounceOffsetNormY: Float
    ) {
        renderer.setVisualTransform(
            scaleX = scaleX,
            scaleY = scaleY,
            rotationDeg = rotationDeg,
            bounceOffsetNormY = bounceOffsetNormY
        )
        safeRequestRender()
    }

    fun onHostResume() {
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

    fun onHostPause() {
        try {
            renderer.onHostPause()
            if (glInitialized) {
                super.onPause()
            }
        } catch (t: Throwable) {
            Log.w(TAG_MASCOT_GL, "Error pausing ChromaKeyVideoView: ${t.message}")
        }
    }

    fun releaseResources() {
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
        private var hasRenderedFirstFrame: Boolean = false
        private var frameAvailable: Boolean = false

        private var programId: Int = 0
        private var oesTextureId: Int = 0
        private var aPositionLoc: Int = -1
        private var aTexCoordLoc: Int = -1
        private var uSTMatrixLoc: Int = -1
        private var uCropScaleLoc: Int = -1
        private var uTransformLoc: Int = -1
        private var uRotationLoc: Int = -1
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
            bounceOffsetNormY: Float
        ) {
            visualScaleX = scaleX.coerceIn(0.65f, 1.45f)
            visualScaleY = scaleY.coerceIn(0.65f, 1.45f)
            visualRotationRad = (rotationDeg * (PI / 180.0)).toFloat()
            visualBounceOffsetY = bounceOffsetNormY.coerceIn(-0.25f, 0.25f)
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
                // Bright green screen (#00FF00) chroma key tuning with soft anti-aliased edge + spill suppression
                GLES20.glUniform3f(uKeyColorLoc, 0.0f, 1.0f, 0.0f)
                GLES20.glUniform1f(uSimilarityLoc, 0.34f)
                GLES20.glUniform1f(uSmoothnessLoc, 0.14f)
                GLES20.glUniform1f(uSpillLoc, 0.92f)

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
            synchronized(stateLock) {
                surface = decoderSurface ?: return
                assetToLoad = activeAssetPath
                releaseMediaPlayerLocked()
            }

            if (!MascotAssetScanner.isAssetValidMp4(appContext, assetToLoad)) {
                Log.w(TAG_MASCOT_GL, "Mascot MP4 asset missing or <10KB: $assetToLoad")
                return
            }

            var afd: AssetFileDescriptor? = null
            try {
                afd = appContext.assets.openFd(assetToLoad)
                val mp = MediaPlayer()
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                mp.setSurface(surface)
                mp.isLooping = true
                mp.setVolume(0f, 0f)

                mp.setOnVideoSizeChangedListener { _, vw, vh ->
                    if (vw > 0 && vh > 0) {
                        videoWidth = vw
                        videoHeight = vh
                        recomputeCenterCrop()
                        requestFrame()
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
                        preparedMp.isLooping = true
                        if (!isHostPaused) {
                            if (desiredPlaying) {
                                pauseAfterFirstFrame = false
                                applyPlaybackSpeedLocked(preparedMp, desiredSpeed)
                                try {
                                    preparedMp.start()
                                } catch (e: Throwable) {
                                    Log.w(TAG_MASCOT_GL, "start() failed: ${e.message}")
                                }
                            } else {
                                // Decode and latch frame 0 cleanly so the standing mascot is never blank
                                pauseAfterFirstFrame = true
                                try {
                                    preparedMp.seekTo(0)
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

        private fun pauseOnCleanStandingFrame() {
            synchronized(stateLock) {
                val mp = mediaPlayer ?: return
                if (!isPrepared || desiredPlaying) return
                try {
                    if (mp.isPlaying) {
                        mp.pause()
                    }
                    mp.seekTo(0)
                } catch (_: Throwable) {
                }
            }
            requestFrame()
        }

        private fun applyPlaybackStateLocked(mp: MediaPlayer) {
            try {
                if (desiredPlaying) {
                    pauseAfterFirstFrame = false
                    applyPlaybackSpeedLocked(mp, desiredSpeed)
                    if (!mp.isPlaying) {
                        mp.start()
                    }
                } else {
                    if (mp.isPlaying) {
                        mp.pause()
                    }
                    try {
                        mp.seekTo(0)
                    } catch (_: Throwable) {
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
                releaseMediaPlayerLocked()
            }
        }

        fun releaseGlResources() {
            synchronized(stateLock) {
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
                varying vec2 vTexCoord;

                void main() {
                    // Apply GPU squash-and-stretch and pendulum dangle around bottom-center character pivot
                    vec2 scaled = vec2(aPosition.x * uTransform.x, aPosition.y * uTransform.y);
                    float c = uRotation.x;
                    float s = uRotation.y;
                    vec2 rotated = vec2(
                        scaled.x * c - scaled.y * s,
                        scaled.x * s + scaled.y * c
                    );
                    rotated.y += uTransform.z;
                    gl_Position = vec4(rotated, 0.0, 1.0);

                    // Center-crop UV mapping so 9:16 video fills the mascot container cleanly
                    vec2 centeredUv = (aTexCoord - vec2(0.5, 0.5)) * uCropScale + vec2(0.5, 0.5);
                    vTexCoord = (uSTMatrix * vec4(centeredUv, 0.0, 1.0)).xy;
                }
            """

            private const val FRAGMENT_SHADER_SRC = """
                #extension GL_OES_EGL_image_external : require
                precision mediump float;

                varying vec2 vTexCoord;
                uniform samplerExternalOES sTexture;
                uniform vec3 uKeyColor;
                uniform float uSimilarity;
                uniform float uSmoothness;
                uniform float uSpill;

                vec2 rgbToCbCr(vec3 c) {
                    float cb = -0.168736 * c.r - 0.331264 * c.g + 0.500000 * c.b;
                    float cr =  0.500000 * c.r - 0.418688 * c.g - 0.081312 * c.b;
                    return vec2(cb, cr);
                }

                void main() {
                    vec4 tex = texture2D(sTexture, vTexCoord);
                    vec3 rgb = tex.rgb;

                    // Compute chroma distance to bright green (#00FF00) in YCbCr chroma space
                    vec2 keyCbCr = rgbToCbCr(uKeyColor);
                    vec2 pixCbCr = rgbToCbCr(rgb);
                    float chromaDist = distance(pixCbCr, keyCbCr);

                    // Guard neutral white fur and dark headphones via green-channel excess
                    float maxRB = max(rgb.r, rgb.b);
                    float greenExcess = rgb.g - maxRB;

                    float maskChroma = smoothstep(uSimilarity, uSimilarity + uSmoothness, chromaDist);
                    float maskGreen = 1.0 - smoothstep(0.06, 0.24, greenExcess);
                    float alpha = clamp(max(maskChroma, maskGreen * 0.85), 0.0, 1.0);

                    if (greenExcess > 0.22 && chromaDist < uSimilarity + uSmoothness * 0.65) {
                        alpha = min(alpha, smoothstep(uSimilarity * 0.85, uSimilarity + uSmoothness, chromaDist));
                    }
                    if (alpha < 0.02) {
                        discard;
                    }

                    // Suppress green reflection spill along white fur edges and glossy headphones
                    float spillAmount = smoothstep(0.0, 0.28, greenExcess) * uSpill;
                    float neutralGreen = min(rgb.g, maxRB * 1.02 + 0.015);
                    vec3 cleanRgb = vec3(
                        rgb.r + spillAmount * 0.025,
                        mix(rgb.g, neutralGreen, spillAmount),
                        rgb.b + spillAmount * 0.025
                    );

                    // Premultiplied alpha for clean translucent compositing over the song list
                    gl_FragColor = vec4(clamp(cleanRgb, 0.0, 1.0) * alpha, alpha);
                }
            """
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
 * Global Registry for 3-Second Mascot Drag & Hold over any Song/Video Row (Compose LazyColumn
 * or Android RecyclerView) to Auto-Play + Edge Auto-Scrolling.
 */
object MascotSongDropTargetRegistry {
    const val HOLD_TO_PLAY_DURATION_MS = 3_000L

    private val songBoundsMap = ConcurrentHashMap<String, Pair<MediaItem, androidx.compose.ui.geometry.Rect>>()

    var hoveredTrackId by mutableStateOf<String?>(null)
    var hoveredTrackTitle by mutableStateOf("")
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

    fun clearAllSongRows() {
        songBoundsMap.clear()
        hoveredTrackId = null
        hoveredTrackTitle = ""
        holdProgress = 0f
    }

    /**
     * Optional RecyclerView bridge for XML Fragments (such as AudioFragment.kt):
     * enables automatic song hit-testing and gentle edge auto-scrolling directly on a RecyclerView.
     */
    fun attachRecyclerView(
        recyclerView: RecyclerView?,
        itemAtPosition: ((Int) -> MediaItem?)? = null,
        onPlayTrack: ((MediaItem) -> Unit)? = null
    ) {
        attachedRecyclerView = recyclerView
        recyclerItemResolver = itemAtPosition
        if (recyclerView != null) {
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
 * Zero-recomposition mutable physics and visual transform state for the OpenGL video mascot.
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
    var bounceCount by mutableIntStateOf(0)
    var isDragging by mutableStateOf(false)
    var isAirborne by mutableStateOf(false)
    var fxClockSec by mutableFloatStateOf(0f)
    var liftedPeakHeightPx by mutableFloatStateOf(0f)
}

/**
 * 60fps Choreographer-driven gravity, multi-bounce (5 to 7 bounces), squash-and-stretch,
 * wall reflection, lifted pendulum sway, and beat-bounce engine.
 * Automatically stops posting Choreographer frames when paused and calmly settled (0% idle CPU).
 */
class MascotGravityPhysicsEngine(
    private val state: MascotLiveMotionState,
    private val onTransformUpdated: (scaleX: Float, scaleY: Float, rotationDeg: Float, bounceOffsetNormY: Float) -> Unit
) {
    companion object {
        const val GRAVITY_PX_PER_SEC_SQ = 2400f
        const val BOUNCE_RESTITUTION = 0.75f
        const val MAX_BOUNCES = 7
        const val MIN_BOUNCE_UPWARD_SPEED_PX = 165f
        const val FLOOR_LANDING_SQUASH_X = 1.16f
        const val FLOOR_LANDING_SQUASH_Y = 0.86f
        const val LIFTED_STRETCH_X = 0.95f
        const val LIFTED_STRETCH_Y = 1.08f
    }

    var minBoundX: Float = 0f
    var maxBoundX: Float = 400f
    var topBoundY: Float = 24f
    var floorY: Float = 600f
    var isMusicPlaying: Boolean = false
    var beatEnergy: Float = 0.45f

    private var isRunning = false
    private var lastFrameNanos = 0L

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
            onTransformUpdated(state.scaleX, state.scaleY, state.rotationDeg, state.bounceOffsetNormY)

            if (keepRunning && isRunning) {
                scheduleNextFrame()
            } else {
                isRunning = false
                lastFrameNanos = 0L
            }
        }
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

    fun triggerCuteHop(upwardSpeedPx: Float = 860f) {
        state.bounceCount = 0
        state.velY = -abs(upwardSpeedPx)
        state.scaleX = 0.92f
        state.scaleY = 1.12f
        state.isAirborne = true
        start()
    }

    fun onDragStarted() {
        state.isDragging = true
        state.isAirborne = true
        state.bounceCount = 0
        state.velX = 0f
        state.velY = 0f
        state.liftedPeakHeightPx = max(0f, floorY - state.posY)
        start()
    }

    fun onDragMoved(newX: Float, newY: Float, dragVelX: Float, dragVelY: Float) {
        state.posX = newX.coerceIn(minBoundX, maxBoundX)
        state.posY = newY.coerceIn(topBoundY, floorY)
        state.velX = dragVelX.coerceIn(-2400f, 2400f)
        state.velY = dragVelY.coerceIn(-2400f, 2400f)
        val heightAboveFloor = max(0f, floorY - state.posY)
        if (heightAboveFloor > state.liftedPeakHeightPx) {
            state.liftedPeakHeightPx = heightAboveFloor
        }
        start()
    }

    fun onDragReleased() {
        state.isDragging = false
        state.bounceCount = 0
        // If released calmly in mid-air, let gravity take over immediately with crisp multi-bounce
        if (state.posY < floorY - 4f) {
            state.isAirborne = true
        }
        start()
    }

    internal fun stepPhysics(dt: Float): Boolean {
        val clampedDt = dt.coerceIn(0.001f, 0.045f)

        if (state.isDragging) {
            state.fxClockSec += clampedDt
            // Lively picked-up stretch + spring pendulum sway reacting to horizontal drag velocity
            val targetScaleX = LIFTED_STRETCH_X
            val targetScaleY = LIFTED_STRETCH_Y
            val lerpFactor = (clampedDt * 14f).coerceIn(0f, 1f)
            state.scaleX += (targetScaleX - state.scaleX) * lerpFactor
            state.scaleY += (targetScaleY - state.scaleY) * lerpFactor

            val velocityTilt = (-state.velX * 0.015f).coerceIn(-22f, 22f)
            val playfulSquirm = sin(state.fxClockSec * 15f) * 4.5f
            val targetAngle = (velocityTilt + playfulSquirm).coerceIn(-26f, 26f)
            val springForce = (targetAngle - state.rotationDeg) * 95f
            state.pendulumVelDeg = (state.pendulumVelDeg + springForce * clampedDt) * 0.84f
            state.rotationDeg = (state.rotationDeg + state.pendulumVelDeg * clampedDt).coerceIn(-28f, 28f)
            state.bounceOffsetNormY = sin(state.fxClockSec * 12f) * 0.014f
            // Gradually damp remembered drag velocity if finger holds stationary
            state.velX *= 0.86f
            state.velY *= 0.86f
            return true
        }

        // Recover squash-and-stretch and rotation cleanly back to neutral
        val recover = (clampedDt * 12f).coerceIn(0f, 1f)
        state.scaleX += (1f - state.scaleX) * recover
        state.scaleY += (1f - state.scaleY) * recover
        state.rotationDeg += (0f - state.rotationDeg) * recover
        state.pendulumVelDeg *= 0.82f

        val needsGravityStep = state.posY < floorY - 0.5f ||
            abs(state.velY) > 12f ||
            abs(state.velX) > 12f ||
            state.bounceCount > 0

        if (needsGravityStep) {
            state.fxClockSec += clampedDt
            state.isAirborne = true
            state.velY += GRAVITY_PX_PER_SEC_SQ * clampedDt
            state.velX *= 0.994f

            state.posX += state.velX * clampedDt
            state.posY += state.velY * clampedDt

            // Left edge bounce
            if (state.posX <= minBoundX) {
                state.posX = minBoundX
                val hitSpeed = abs(state.velX)
                if (hitSpeed > 45f) {
                    state.velX = hitSpeed * BOUNCE_RESTITUTION
                    state.scaleX = 0.88f
                    state.scaleY = 1.12f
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
                    state.scaleX = 0.88f
                    state.scaleY = 1.12f
                } else {
                    state.velX = 0f
                }
            }

            // Top screen edge bounce
            if (state.posY <= topBoundY) {
                state.posY = topBoundY
                val hitSpeed = abs(state.velY)
                if (hitSpeed > 45f) {
                    state.velY = hitSpeed * BOUNCE_RESTITUTION
                    state.scaleX = FLOOR_LANDING_SQUASH_X
                    state.scaleY = FLOOR_LANDING_SQUASH_Y
                } else {
                    state.velY = 0f
                }
            }

            // Bottom floor multi-bounce collision (5 to 7 realistic bounces with squash-and-stretch)
            if (state.posY >= floorY) {
                state.posY = floorY
                val rawImpactSpeed = abs(state.velY)
                if (rawImpactSpeed > 55f) {
                    state.scaleX = FLOOR_LANDING_SQUASH_X
                    state.scaleY = FLOOR_LANDING_SQUASH_Y

                    // Ensure a drop from mid-air always yields a crisp 5 to 7 bounce arc
                    val effectiveImpact = if (state.bounceCount == 0 && state.liftedPeakHeightPx >= 28f) {
                        max(rawImpactSpeed, 1040f)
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
                    state.velX *= 0.65f
                    state.liftedPeakHeightPx = 0f
                    state.isAirborne = false
                }
            }
            state.bounceOffsetNormY = 0f
            return true
        }

        // Grounded cleanly on floor
        state.posY = floorY
        state.velX = 0f
        state.velY = 0f
        state.bounceCount = 0
        state.isAirborne = false

        val squashStillSettling = abs(state.scaleX - 1f) > 0.004f ||
            abs(state.scaleY - 1f) > 0.004f ||
            abs(state.rotationDeg) > 0.25f

        if (isMusicPlaying) {
            state.fxClockSec += clampedDt
            // Subtle lively beat-synced vertical bounce while dancing to music
            val energy = beatEnergy.coerceIn(0.25f, 1.0f)
            val pulse = abs(sin(state.fxClockSec * 6.4f))
            state.bounceOffsetNormY = pulse * (0.024f + 0.020f * energy)
            return true
        }

        // Completely calm & still idle on the bottom floor with zero bouncing
        state.bounceOffsetNormY = 0f
        if (!squashStillSettling) {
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
    onVideoViewReady: (ChromaKeyVideoView) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasValidMp4 = remember(context, assetPath) {
        MascotAssetScanner.isAssetValidMp4(context, assetPath)
    }
    var videoViewRef by remember { mutableStateOf<ChromaKeyVideoView?>(null) }

    if (!hasValidMp4) {
        Box(modifier = modifier)
        return
    }

    DisposableEffect(lifecycleOwner, videoViewRef) {
        val view = videoViewRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view?.onHostResume()
                Lifecycle.Event.ON_PAUSE -> view?.onHostPause()
                Lifecycle.Event.ON_DESTROY -> view?.releaseResources()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            view?.releaseResources()
        }
    }

    AndroidView(
        factory = { ctx ->
            ChromaKeyVideoView(ctx, useZOrderOnTop = useZOrderOnTop).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setVideoAssetPath(assetPath)
                setDancingState(shouldPlay = shouldPlayVideo, playbackSpeed = playbackSpeed)
                videoViewRef = this
                onVideoViewReady(this)
            }
        },
        update = { view ->
            view.setVideoAssetPath(assetPath)
            view.setDancingState(shouldPlay = shouldPlayVideo, playbackSpeed = playbackSpeed)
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
 * Renders the real OpenGL ES 2.0 green-screen MP4 mascot with zero Canvas character drawing.
 */
@Composable
fun FluffyMascot3DStudioPortrait(
    breed: CompanionBreed,
    modifier: Modifier = Modifier,
    showStudioBackdrop: Boolean = false,
    animateReels: Boolean = true,
    isMusicPlaying: Boolean = false,
    customFurColor: Color? = null
) {
    val context = LocalContext.current
    var previewBitmap by remember(breed.drawableResId) {
        mutableStateOf(MascotTransparentBitmapCache.getCachedStudioCardSync(breed.drawableResId))
    }
    LaunchedEffect(breed.drawableResId) {
        if (previewBitmap == null) {
            previewBitmap = MascotTransparentBitmapCache.getOrLoadStudioCardBitmap(context, breed)
        }
    }

    Box(
        modifier = modifier.background(
            if (showStudioBackdrop) {
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0D1526),
                        Color(0xFF162442),
                        (customFurColor ?: breed.primaryFur).copy(alpha = 0.28f)
                    )
                )
            } else {
                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
            }
        ),
        contentAlignment = Alignment.Center
    ) {
        val bmp = previewBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = breed.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Interactive OpenGL ES 2.0 Chroma-Key Video Mascot Overlay ("Muso Music Player" experience):
 * 1. Real-time green-screen MP4 rendering (`assets/mascots/Rabbit_dance.mp4`) with zero Canvas character drawing.
 * 2. Music-synced continuous dancing + glowing floating notes (`♪ ♫`), and completely calm still standing frame when paused.
 * 3. Lively picked-up reaction: velocity-driven pendulum sway, vertical stretch (scaleY=1.08, scaleX=0.95),
 *    1.3x playful kicking/wiggle playback speed, floating sparkles, and dynamic floor shadow.
 * 4. 60fps Choreographer multi-bounce gravity physics (gravity=2400 px/s², restitution=0.75, 5-7 floor bounces,
 *    squash-and-stretch 1.16/0.86 landing impact, and 4-edge wall bounces).
 * 5. 3.0-second drag-and-hold over any song/video row with glowing neon-green progress ring (0%->100%),
 *    haptic feedback, auto-play, edge auto-scrolling, and gravity drop.
 * 6. Native GestureDetector double-tap directly on the mascot container to pause/resume playback with a cute hop.
 */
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
    onHideForSession: () -> Unit
) {
    if (!enabled) return

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current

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

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(mascotBoxWidthPx + 24f)
        val screenHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(mascotBoxHeightPx + 80f)
        val topBoundY = max(with(density) { 20.dp.toPx() }, statusBarTopPx + with(density) { 6.dp.toPx() })
        val floorY = (screenHeightPx - mascotBoxHeightPx - with(density) { bottomClearanceDp.toPx() })
            .coerceAtLeast(topBoundY + 40f)
        val minBoundX = 6f
        val maxBoundX = (screenWidthPx - mascotBoxWidthPx - 6f).coerceAtLeast(minBoundX + 12f)
        val defaultRightX = (screenWidthPx - mascotBoxWidthPx - with(density) { 10.dp.toPx() })
            .coerceIn(minBoundX, maxBoundX)

        var overlayRootOffset by remember { mutableStateOf(Offset.Zero) }
        var chromaVideoViewRef by remember { mutableStateOf<ChromaKeyVideoView?>(null) }

        val motion = remember {
            MascotLiveMotionState().apply {
                posX = defaultRightX
                posY = floorY
            }
        }

        val physicsEngine = remember {
            MascotGravityPhysicsEngine(
                state = motion,
                onTransformUpdated = { sx, sy, rotDeg, bounceY ->
                    chromaVideoViewRef?.setVisualTransform(
                        scaleX = sx,
                        scaleY = sy,
                        rotationDeg = rotDeg,
                        bounceOffsetNormY = bounceY
                    )
                }
            )
        }

        physicsEngine.minBoundX = minBoundX
        physicsEngine.maxBoundX = maxBoundX
        physicsEngine.topBoundY = topBoundY
        physicsEngine.floorY = floorY
        physicsEngine.isMusicPlaying = isMusicPlaying
        physicsEngine.beatEnergy = beatEnergy

        // Clamp position cleanly on layout/bottom clearance changes
        LaunchedEffect(minBoundX, maxBoundX, topBoundY, floorY) {
            motion.posX = motion.posX.coerceIn(minBoundX, maxBoundX)
            if (!motion.isDragging && !motion.isAirborne) {
                motion.posY = floorY
            } else {
                motion.posY = motion.posY.coerceIn(topBoundY, floorY)
            }
        }

        // Start or stop beat-bounce loop when music state changes
        LaunchedEffect(isMusicPlaying) {
            if (isMusicPlaying) {
                physicsEngine.start()
            } else if (!motion.isDragging && !motion.isAirborne) {
                motion.bounceOffsetNormY = 0f
                motion.scaleX = 1f
                motion.scaleY = 1f
                motion.rotationDeg = 0f
                chromaVideoViewRef?.setVisualTransform(1f, 1f, 0f, 0f)
            }
        }

        // Lifecycle cleanup for Choreographer physics and OpenGL video view
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        chromaVideoViewRef?.onHostResume()
                        if (isMusicPlaying || motion.isAirborne || motion.isDragging) {
                            physicsEngine.start()
                        }
                    }
                    Lifecycle.Event.ON_PAUSE -> {
                        physicsEngine.stop()
                        chromaVideoViewRef?.onHostPause()
                    }
                    Lifecycle.Event.ON_DESTROY -> {
                        physicsEngine.stop()
                        chromaVideoViewRef?.releaseResources()
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                physicsEngine.stop()
                MascotSongDropTargetRegistry.setDraggingActive(false)
            }
        }

        // Sync dragging flag with Song Drop Target Registry
        LaunchedEffect(motion.isDragging) {
            MascotSongDropTargetRegistry.setDraggingActive(motion.isDragging)
        }

        // =========================================================================
        // 3.0-SECOND (3000ms) DRAG & HOLD OVER ANY SONG/VIDEO ROW TO AUTO-PLAY
        // + GENTLE EDGE AUTO-SCROLLING + NEON-GREEN CIRCULAR PROGRESS RING
        // =========================================================================
        var hoveredSongElapsedMs by remember { mutableLongStateOf(0L) }
        val songHoldProgress = (hoveredSongElapsedMs / MascotSongDropTargetRegistry.HOLD_TO_PLAY_DURATION_MS.toFloat())
            .coerceIn(0f, 1f)

        val currentOnDoubleTap by rememberUpdatedState(onDoubleTapPauseMusic)
        val currentOnPlayHover by rememberUpdatedState(onPlaySongFromMascotHover)
        val currentOnMascotEvent by rememberUpdatedState(onMascotStateEvent)
        val currentIsMusicPlaying by rememberUpdatedState(isMusicPlaying)

        LaunchedEffect(motion.isDragging) {
            if (!motion.isDragging) {
                hoveredSongElapsedMs = 0L
                MascotSongDropTargetRegistry.hoveredTrackId = null
                MascotSongDropTargetRegistry.hoveredTrackTitle = ""
                MascotSongDropTargetRegistry.holdProgress = 0f
                return@LaunchedEffect
            }

            var lastCandidateId: String? = null
            val pollStepMs = 25L
            while (motion.isDragging) {
                delay(pollStepMs)
                val centerRootX = overlayRootOffset.x + motion.posX + mascotBoxWidthPx * 0.5f
                val centerRootY = overlayRootOffset.y + motion.posY + mascotBoxHeightPx * 0.52f

                // Auto-scroll song/video list gently when dragged near top or bottom edges
                if (centerRootY < screenHeightPx * 0.22f) {
                    MascotSongDropTargetRegistry.requestAutoScroll(-16f)
                } else if (centerRootY > screenHeightPx * 0.76f) {
                    MascotSongDropTargetRegistry.requestAutoScroll(16f)
                }

                val hitTrack = MascotSongDropTargetRegistry.findSongAt(centerRootX, centerRootY)
                val isHeldStationary = abs(motion.velX) < 420f && abs(motion.velY) < 420f

                if (hitTrack != null && isHeldStationary) {
                    if (hitTrack.id == lastCandidateId) {
                        hoveredSongElapsedMs += pollStepMs
                    } else {
                        lastCandidateId = hitTrack.id
                        hoveredSongElapsedMs = pollStepMs
                    }
                    val progress = (hoveredSongElapsedMs / MascotSongDropTargetRegistry.HOLD_TO_PLAY_DURATION_MS.toFloat())
                        .coerceIn(0f, 1f)
                    MascotSongDropTargetRegistry.hoveredTrackId = hitTrack.id
                    MascotSongDropTargetRegistry.hoveredTrackTitle = hitTrack.cleanTitle
                    MascotSongDropTargetRegistry.holdProgress = progress

                    if (hoveredSongElapsedMs >= MascotSongDropTargetRegistry.HOLD_TO_PLAY_DURATION_MS) {
                        triggerShortHapticPulse(context, haptic)
                        val playedViaRegistry = MascotSongDropTargetRegistry.triggerPlaySong(hitTrack)
                        if (!playedViaRegistry) {
                            currentOnPlayHover(hitTrack)
                        }
                        // Start the mascot dance video immediately and drop with gravity bounce
                        chromaVideoViewRef?.setDancingState(shouldPlay = true, playbackSpeed = 1.0f)
                        hoveredSongElapsedMs = 0L
                        MascotSongDropTargetRegistry.hoveredTrackId = null
                        MascotSongDropTargetRegistry.hoveredTrackTitle = ""
                        MascotSongDropTargetRegistry.holdProgress = 0f

                        physicsEngine.onDragReleased()
                        break
                    }
                } else {
                    lastCandidateId = null
                    hoveredSongElapsedMs = 0L
                    MascotSongDropTargetRegistry.hoveredTrackId = null
                    MascotSongDropTargetRegistry.hoveredTrackTitle = ""
                    MascotSongDropTargetRegistry.holdProgress = 0f
                }
            }
        }

        // Video plays continuously when music/video is playing, or at 1.3x playful wiggle speed when lifted!
        val shouldPlayMascotVideo = isMusicPlaying || motion.isDragging
        val targetVideoSpeed = when {
            motion.isDragging -> 1.3f
            isMusicPlaying -> animSpeedMultiplier.coerceIn(0.8f, 1.5f)
            else -> 1.0f
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) {
                        overlayRootOffset = coords.positionInRoot()
                    }
                }
        ) {
            // =========================================================================
            // 1. DYNAMIC FLOOR SHADOW (shrinks & fades when lifted high, sharpens on land)
            // =========================================================================
            val heightAboveFloor = max(0f, floorY - motion.posY)
            val maxShadowHeight = max(120f, floorY - topBoundY)
            val heightRatio = (heightAboveFloor / maxShadowHeight).coerceIn(0f, 1f)
            val shadowScale = (1f - heightRatio * 0.62f).coerceIn(0.32f, 1f)
            val shadowAlpha = (0.44f * (1f - heightRatio * 0.80f)).coerceIn(0.06f, 0.44f)
            val shadowWidthDp = mascotBoxWidthDp * 0.72f
            val shadowHeightDp = 16.dp
            val shadowX = motion.posX + (mascotBoxWidthPx - with(density) { shadowWidthDp.toPx() }) * 0.5f
            val shadowY = floorY + mascotBoxHeightPx - with(density) { 12.dp.toPx() }

            Canvas(
                modifier = Modifier
                    .offset { IntOffset(shadowX.roundToInt(), shadowY.roundToInt()) }
                    .size(width = shadowWidthDp, height = shadowHeightDp)
            ) {
                val ovalW = size.width * shadowScale
                val ovalH = size.height * shadowScale
                val left = (size.width - ovalW) * 0.5f
                val top = (size.height - ovalH) * 0.5f
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = shadowAlpha),
                            Color.Black.copy(alpha = shadowAlpha * 0.45f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = max(ovalW, ovalH) * 0.55f
                    ),
                    topLeft = Offset(left, top),
                    size = Size(ovalW, ovalH)
                )
            }

            // =========================================================================
            // 2. FLOATING EFFECTS CANVAS (Music Notes ♪ ♫ + Lifted Sparkles + 3s Neon-Green Ring)
            //    ZERO animal/character drawing — strictly external HUD & particle effects!
            // =========================================================================
            val fxPaddingDp = 24.dp
            val fxPaddingPx = with(density) { fxPaddingDp.toPx() }
            if (isMusicPlaying || motion.isDragging || songHoldProgress > 0.01f) {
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

                    // A. Glowing neon-green circular progress ring (0% -> 100%) during 3.0s hold over a song row
                    if (motion.isDragging && songHoldProgress > 0.01f) {
                        val ringStroke = 5.5.dp.toPx()
                        val ringDiameter = min(w, h) * 0.94f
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
                            brush = Brush.sweepGradient(
                                listOf(
                                    Color(0xFF00E676),
                                    Color(0xFF00FF88),
                                    Color(0xFF69F0AE),
                                    Color(0xFF00E676)
                                )
                            ),
                            startAngle = -90f,
                            sweepAngle = 360f * songHoldProgress,
                            useCenter = false,
                            topLeft = ringTopLeft,
                            size = Size(ringDiameter, ringDiameter),
                            style = Stroke(width = ringStroke, cap = StrokeCap.Round)
                        )
                    }

                    // B. Floating glowing musical notes (♪ ♫) rising near the headphones while music plays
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

                    // C. Cute tiny floating reaction sparkles & sweat drops when picked up in the air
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
            //    Attached with native GestureDetector (onDoubleTap) + raw-screen drag & fling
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
                            val glView = ChromaKeyVideoView(ctx, useZOrderOnTop = true).apply {
                                layoutParams = FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT
                                )
                                setVideoAssetPath(activeAssetPath)
                                setDancingState(shouldPlay = shouldPlayMascotVideo, playbackSpeed = targetVideoSpeed)
                            }
                            container.addView(glView)
                            chromaVideoViewRef = glView
                        } else {
                            chromaVideoViewRef = null
                        }

                        val gestureDetector = GestureDetector(
                            ctx,
                            object : GestureDetector.SimpleOnGestureListener() {
                                override fun onDown(e: MotionEvent): Boolean = true

                                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                                    currentOnMascotEvent(MascotPlaybackEvent.UserInteractionWake)
                                    physicsEngine.triggerCuteHop(upwardSpeedPx = 880f)
                                    return true
                                }

                                override fun onDoubleTap(e: MotionEvent): Boolean {
                                    triggerShortHapticPulse(ctx, haptic)
                                    val wasPlaying = currentIsMusicPlaying
                                    currentOnDoubleTap()
                                    physicsEngine.triggerCuteHop(upwardSpeedPx = 760f)
                                    Toast.makeText(
                                        ctx,
                                        if (wasPlaying) "Music paused" else "Music resumed",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    return true
                                }

                                override fun onLongPress(e: MotionEvent) {
                                    if (!motion.isDragging) {
                                        triggerShortHapticPulse(ctx, haptic)
                                        showMascotFeatureHub = !showMascotFeatureHub
                                    }
                                }
                            }
                        )

                        var downRawX = 0f
                        var downRawY = 0f
                        var startPosX = 0f
                        var startPosY = 0f
                        var movedBeyondSlop = false
                        var velocityTracker: VelocityTracker? = null
                        val touchSlopPx = 14f

                        container.setOnTouchListener { _: View, event: MotionEvent ->
                            gestureDetector.onTouchEvent(event)

                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    downRawX = event.rawX
                                    downRawY = event.rawY
                                    startPosX = motion.posX
                                    startPosY = motion.posY
                                    movedBeyondSlop = false
                                    velocityTracker?.recycle()
                                    velocityTracker = VelocityTracker.obtain()
                                    velocityTracker?.addMovement(event)
                                    true
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    velocityTracker?.addMovement(event)
                                    val dx = event.rawX - downRawX
                                    val dy = event.rawY - downRawY
                                    if (!movedBeyondSlop && hypot(dx, dy) > touchSlopPx) {
                                        movedBeyondSlop = true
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
                                    if (movedBeyondSlop) {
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
                                    true
                                }
                                else -> true
                            }
                        }

                        container
                    },
                    update = {
                        chromaVideoViewRef?.setVideoAssetPath(activeAssetPath)
                        chromaVideoViewRef?.setDancingState(
                            shouldPlay = shouldPlayMascotVideo,
                            playbackSpeed = targetVideoSpeed
                        )
                    },
                    modifier = Modifier.fillMaxSize()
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
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            lineHeight = 12.sp
                        )
                    }
                }
            }

            // =========================================================================
            // 4. LONG-PRESS LIVE MASCOT DOCK (Auto-discovered MP4 Switcher + Controls)
            // =========================================================================
            AnimatedVisibility(
                visible = showMascotFeatureHub,
                enter = fadeIn() + scaleIn(initialScale = 0.92f),
                exit = fadeOut() + scaleOut(targetScale = 0.92f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        start = 12.dp,
                        end = 12.dp,
                        top = 24.dp,
                        bottom = bottomClearanceDp.coerceAtLeast(108.dp)
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xF5101829), Color(0xF5090E1A))
                            )
                        )
                        .border(
                            width = 1.4.dp,
                            brush = Brush.horizontalGradient(
                                listOf(Color(0xFF00E676), Color(0xFF00E5FF), Color(0xFFE040FB))
                            ),
                            shape = RoundedCornerShape(22.dp)
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${MascotAssetScanner.displayNameForAsset(activeAssetPath)} (3D Video)",
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Double-tap Play/Pause • Drag & hold 3s on song to auto-play",
                                color = Color(0xFF00E676),
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f))
                                .clickable { showMascotFeatureHub = false }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "X",
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = 11.sp
                            )
                        }
                    }

                    // Auto-discovered MP4 mascot switcher row (scans assets/mascots/*.mp4)
                    val videoChoices = if (discoveredMp4s.isNotEmpty()) {
                        discoveredMp4s
                    } else {
                        listOf(MascotAssetScanner.DEFAULT_MASCOT_ASSET)
                    }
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

                    // Playback + Note Glow + Size + Hide controls
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        MascotDockChip("Prev", Color(0xFF00E5FF)) { onPrevTrack() }
                        MascotDockChip(
                            if (isMusicPlaying) "Pause" else "Play",
                            Color(0xFF00E676),
                            filled = isMusicPlaying
                        ) { onQuickPlayTrigger() }
                        MascotDockChip("Next", Color(0xFF00E5FF)) { onNextTrack() }
                        MascotDockChip("Shuffle", Color(0xFFFFD54F)) { onShufflePlay() }
                        MascotDockChip("Bounce", Color(0xFFE040FB)) {
                            physicsEngine.triggerCuteHop(upwardSpeedPx = 1350f)
                        }
                        listOf(116 to "S", 142 to "M", 168 to "L", 192 to "XL").forEach { (sz, lbl) ->
                            val isSelected = mascotSizeDp.value.roundToInt() == sz
                            MascotDockChip(
                                label = lbl,
                                color = if (isSelected) Color(0xFFFF4081) else Color(0xFF78909C),
                                filled = isSelected
                            ) {
                                onSelectSizeDp(sz)
                            }
                        }
                        MascotDockChip("Hide", Color(0xFFFF5252)) {
                            showMascotFeatureHub = false
                            onHideForSession()
                        }
                    }
                }
            }
        }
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
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = if (filled) Color.Black else Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 10.sp,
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
        val beamPath = Path().apply {
            moveTo(center.x - size * 0.14f, center.y + size * 0.42f)
            lineTo(center.x - size * 0.14f, center.y - size * 0.85f)
            lineTo(center.x + size * 0.96f, center.y - size * 1.08f)
            lineTo(center.x + size * 0.96f, center.y + size * 0.22f)
        }
        drawPath(
            path = beamPath,
            color = color,
            style = Stroke(width = size * 0.24f, cap = StrokeCap.Round)
        )
    } else {
        drawCircle(
            color = color,
            radius = size * 0.52f,
            center = Offset(center.x - size * 0.22f, center.y + size * 0.42f)
        )
        val singlePath = Path().apply {
            moveTo(center.x + size * 0.20f, center.y + size * 0.36f)
            lineTo(center.x + size * 0.20f, center.y - size * 0.95f)
            quadraticTo(
                center.x + size * 0.95f,
                center.y - size * 0.72f,
                center.x + size * 0.82f,
                center.y - size * 0.18f
            )
        }
        drawPath(
            path = singlePath,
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
    val dropPath = Path().apply {
        moveTo(center.x, center.y - radius * 1.35f)
        quadraticTo(center.x + radius, center.y, center.x, center.y + radius)
        quadraticTo(center.x - radius, center.y, center.x, center.y - radius * 1.35f)
        close()
    }
    drawPath(path = dropPath, color = color)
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
