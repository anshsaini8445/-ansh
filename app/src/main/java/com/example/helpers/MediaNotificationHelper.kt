package com.example.helpers

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.LruCache
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.lang.ref.WeakReference
import java.util.Collections

/**
 * Full-Featured MediaSession & Notification Panel Controller for Hybrid Player:
 * - Never auto-starts in the background on app launch; activates ONLY when a song is played
 *   or when the user starts Background Video Audio ("BG Audio").
 * - 5-Button Notification Panel Layout:
 *   1. Left ("Ulte Haath"): Shuffle (🔀)
 *   2. Previous (⏮)
 *   3. Play / Pause (▶ / ⏸)
 *   4. Next (⏭)
 *   5. Right ("Seedhe Haath"): Repeat (🔁 / 🔂 / Order)
 * - Swipe-to-Dismiss Lifecycle:
 *   - While playing (`isPlaying == true`): Foreground service + `setOngoing(true)` prevents accidental swipe cuts.
 *   - When paused (`isPlaying == false`): `stopForeground(STOP_FOREGROUND_DETACH)` + `setOngoing(false)`
 *     allows swiping the notification away to cleanly dismiss it and stop background playback completely.
 */
object MediaNotificationHelper {

    const val CHANNEL_ID = "hybrid_playback_channel_v3"
    const val NOTIFICATION_ID = 1001

    const val ACTION_MEDIA_SHUFFLE = "com.example.action.MEDIA_SHUFFLE"
    const val ACTION_MEDIA_PREV = "com.example.action.MEDIA_PREV"
    const val ACTION_MEDIA_REWIND_10S = "com.example.action.MEDIA_REWIND_10S"
    const val ACTION_MEDIA_PLAY_PAUSE = "com.example.action.MEDIA_PLAY_PAUSE"
    const val ACTION_MEDIA_PLAY = "com.example.action.MEDIA_PLAY"
    const val ACTION_MEDIA_PAUSE = "com.example.action.MEDIA_PAUSE"
    const val ACTION_MEDIA_FFWD_10S = "com.example.action.MEDIA_FFWD_10S"
    const val ACTION_MEDIA_NEXT = "com.example.action.MEDIA_NEXT"
    const val ACTION_MEDIA_REPEAT = "com.example.action.MEDIA_REPEAT"
    const val ACTION_MEDIA_FAVORITE = "com.example.action.MEDIA_FAVORITE"
    const val ACTION_MEDIA_SPEED = "com.example.action.MEDIA_SPEED"
    const val ACTION_MEDIA_STOP = "com.example.action.MEDIA_STOP"

    const val EXTRA_OPEN_FROM_NOTIFICATION = "com.example.extra.OPEN_FROM_NOTIFICATION"
    const val EXTRA_OPEN_IS_BG_VIDEO = "com.example.extra.OPEN_IS_BG_VIDEO"
    const val EXTRA_OPEN_MEDIA_PATH = "com.example.extra.OPEN_MEDIA_PATH"

    interface ControlDelegate {
        fun onNotificationPlayPause()
        fun onNotificationPlay() { onNotificationPlayPause() }
        fun onNotificationPause() { onNotificationPlayPause() }
        fun onNotificationRewind10s()
        fun onNotificationFastForward10s()
        fun onNotificationNext()
        fun onNotificationPrevious()
        fun onNotificationSeekTo(positionMs: Long)
        fun onNotificationStop()
        fun onNotificationToggleShuffle() {}
        fun onNotificationToggleRepeat() {}
        fun onNotificationToggleFavorite() {}
        fun onNotificationCycleSpeed() {}
    }

    @Volatile
    private var activeDelegate: ControlDelegate? = null
    @Volatile
    private var persistentAudioDelegate: ControlDelegate? = null
    private var mediaSession: MediaSession? = null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val artworkCache = LruCache<String, Bitmap>(32)
    private val fallbackArtworkCache = LruCache<String, Bitmap>(24)
    private val artworkScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightArtworkKeys: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    @Volatile
    private var lastNotification: Notification? = null
    @Volatile
    internal var lastIsPlaying: Boolean = false
    @Volatile
    internal var isSessionStoppedByUser: Boolean = false
    @Volatile
    private var lastShownKey: String = ""
    @Volatile
    private var lastPostedSignature: String = ""
    @Volatile
    private var lastPostedPositionMs: Long = -1L
    @Volatile
    private var lastPostedElapsedMs: Long = 0L

    private data class NotificationRenderParams(
        val title: String,
        val subtitle: String,
        val mediaPath: String,
        val isVideo: Boolean,
        val isPlaying: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val playbackSpeed: Float,
        val isShuffle: Boolean,
        val repeatMode: Int,
        val isFavorite: Boolean,
        val contentIntentActivity: Class<*>?,
        val mediaId: String,
        val privateMask: Boolean
    )

    @Volatile
    private var latestRenderParams: NotificationRenderParams? = null

    private const val SNAPSHOT_PREFS = "hybrid_media_notif_snapshot_v1"

    data class PersistedNotificationSnapshot(
        val mediaId: String,
        val title: String,
        val subtitle: String,
        val mediaPath: String,
        val isVideo: Boolean,
        val isPlaying: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val playbackSpeed: Float,
        val isShuffle: Boolean,
        val repeatMode: Int,
        val isFavorite: Boolean,
        val activeSession: Boolean
    )

    @Volatile
    private var cachedSnapshot: PersistedNotificationSnapshot? = null

    private fun resolveMainActivityClass(): Class<*>? = try {
        Class.forName("com.example.MainActivity")
    } catch (_: Throwable) {
        null
    }

    fun saveSnapshot(
        context: Context,
        mediaId: String = "",
        title: String,
        subtitle: String,
        mediaPath: String,
        isVideo: Boolean,
        isPlaying: Boolean,
        positionMs: Long,
        durationMs: Long,
        playbackSpeed: Float,
        isShuffle: Boolean,
        repeatMode: Int,
        isFavorite: Boolean,
        activeSession: Boolean = true
    ) {
        if (title.isBlank() && mediaPath.isBlank()) return
        val snap = PersistedNotificationSnapshot(
            mediaId = mediaId.ifBlank { mediaPath },
            title = title,
            subtitle = subtitle,
            mediaPath = mediaPath,
            isVideo = isVideo,
            isPlaying = isPlaying,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            playbackSpeed = playbackSpeed.coerceIn(0.25f, 4.0f),
            isShuffle = isShuffle,
            repeatMode = repeatMode.coerceIn(0, 2),
            isFavorite = isFavorite,
            activeSession = activeSession
        )
        cachedSnapshot = snap
        try {
            context.applicationContext
                .getSharedPreferences(SNAPSHOT_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString("media_id", snap.mediaId)
                .putString("title", snap.title)
                .putString("subtitle", snap.subtitle)
                .putString("media_path", snap.mediaPath)
                .putBoolean("is_video", snap.isVideo)
                .putBoolean("is_playing", snap.isPlaying)
                .putLong("position_ms", snap.positionMs)
                .putLong("duration_ms", snap.durationMs)
                .putFloat("playback_speed", snap.playbackSpeed)
                .putBoolean("is_shuffle", snap.isShuffle)
                .putInt("repeat_mode", snap.repeatMode)
                .putBoolean("is_favorite", snap.isFavorite)
                .putBoolean("active_session", snap.activeSession)
                .apply()
        } catch (_: Throwable) {
        }
    }

    fun loadSnapshot(context: Context): PersistedNotificationSnapshot? {
        cachedSnapshot?.let { return it }
        return try {
            val sp = context.applicationContext.getSharedPreferences(SNAPSHOT_PREFS, Context.MODE_PRIVATE)
            val title = sp.getString("title", "").orEmpty()
            val path = sp.getString("media_path", "").orEmpty()
            if (title.isBlank() && path.isBlank()) return null
            val snap = PersistedNotificationSnapshot(
                mediaId = sp.getString("media_id", path).orEmpty().ifBlank { path },
                title = title.ifBlank { "Hybrid Audio" },
                subtitle = sp.getString("subtitle", "Hybrid Player").orEmpty(),
                mediaPath = path,
                isVideo = sp.getBoolean("is_video", false),
                isPlaying = sp.getBoolean("is_playing", false),
                positionMs = sp.getLong("position_ms", 0L).coerceAtLeast(0L),
                durationMs = sp.getLong("duration_ms", 0L).coerceAtLeast(0L),
                playbackSpeed = sp.getFloat("playback_speed", 1.0f).coerceIn(0.25f, 4.0f),
                isShuffle = sp.getBoolean("is_shuffle", false),
                repeatMode = sp.getInt("repeat_mode", 1).coerceIn(0, 2),
                isFavorite = sp.getBoolean("is_favorite", false),
                activeSession = sp.getBoolean("active_session", false)
            )
            cachedSnapshot = snap
            snap
        } catch (_: Throwable) {
            null
        }
    }

    fun hasActiveSessionSnapshot(context: Context): Boolean {
        return loadSnapshot(context)?.activeSession == true
    }

    private fun markSnapshotInactive(context: Context) {
        cachedSnapshot = cachedSnapshot?.copy(isPlaying = false, activeSession = false)
        try {
            context.applicationContext
                .getSharedPreferences(SNAPSHOT_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("is_playing", false)
                .putBoolean("active_session", false)
                .apply()
        } catch (_: Throwable) {
        }
    }

    fun setPersistentAudioDelegate(delegate: ControlDelegate?) {
        persistentAudioDelegate = delegate
        if (delegate != null && activeDelegate == null) {
            activeDelegate = delegate
        }
    }

    fun setControlDelegate(delegate: ControlDelegate?) {
        activeDelegate = delegate ?: persistentAudioDelegate
    }

    fun getControlDelegate(): ControlDelegate? {
        return activeDelegate ?: persistentAudioDelegate
    }

    fun ensureControlDelegate(context: Context): ControlDelegate? {
        getControlDelegate()?.let { return it }
        return try {
            val app = context.applicationContext as? android.app.Application ?: return null
            val vm = androidx.lifecycle.ViewModelProvider(
                com.example.viewmodel.HybridProcessViewModelStore,
                androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.getInstance(app)
            )[com.example.viewmodel.PlayerViewModel::class.java]
            setPersistentAudioDelegate(vm)
            setControlDelegate(vm)
            vm
        } catch (_: Throwable) {
            null
        }
    }

    private fun runOnMainThread(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun dispatchAction(context: Context, action: String?) {
        if (action.isNullOrBlank()) return
        val appCtx = context.applicationContext
        runOnMainThread {
            val delegate = ensureControlDelegate(appCtx) ?: return@runOnMainThread
            when (action) {
                ACTION_MEDIA_PLAY,
                ACTION_MEDIA_PLAY_PAUSE,
                ACTION_MEDIA_NEXT,
                ACTION_MEDIA_PREV,
                ACTION_MEDIA_SHUFFLE,
                ACTION_MEDIA_REPEAT,
                ACTION_MEDIA_FAVORITE,
                ACTION_MEDIA_SPEED -> {
                    isSessionStoppedByUser = false
                }
            }
            when (action) {
                ACTION_MEDIA_SHUFFLE -> delegate.onNotificationToggleShuffle()
                ACTION_MEDIA_PLAY -> {
                    delegate.onNotificationPlay()
                    AudioService.startServiceSafely(appCtx)
                }
                ACTION_MEDIA_PAUSE -> delegate.onNotificationPause()
                ACTION_MEDIA_PLAY_PAUSE -> {
                    val wasPaused = !lastIsPlaying
                    delegate.onNotificationPlayPause()
                    if (lastIsPlaying || wasPaused) {
                        AudioService.startServiceSafely(appCtx)
                    }
                }
                ACTION_MEDIA_REWIND_10S -> delegate.onNotificationRewind10s()
                ACTION_MEDIA_FFWD_10S -> delegate.onNotificationFastForward10s()
                ACTION_MEDIA_NEXT -> {
                    delegate.onNotificationNext()
                    AudioService.startServiceSafely(appCtx)
                }
                ACTION_MEDIA_PREV -> {
                    delegate.onNotificationPrevious()
                    AudioService.startServiceSafely(appCtx)
                }
                ACTION_MEDIA_REPEAT -> delegate.onNotificationToggleRepeat()
                ACTION_MEDIA_FAVORITE -> delegate.onNotificationToggleFavorite()
                ACTION_MEDIA_SPEED -> delegate.onNotificationCycleSpeed()
                ACTION_MEDIA_STOP -> {
                    isSessionStoppedByUser = true
                    delegate.onNotificationStop()
                    cancelNotification(appCtx)
                    AudioService.stopServiceCompletely(appCtx)
                }
            }
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Hybrid Media Playback Controls",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Interactive Lock-Screen & Status-Bar Playback Controls"
                        setShowBadge(false)
                        enableVibration(false)
                        setSound(null, null)
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    }
                    nm.createNotificationChannel(channel)
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun getOrCreateMediaSession(context: Context): MediaSession {
        val existing = mediaSession
        if (existing != null) return existing

        val appCtx = context.applicationContext
        val session = MediaSession(appCtx, "HybridPlayerMediaSession").apply {
            isActive = true
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    dispatchAction(appCtx, ACTION_MEDIA_PLAY)
                }

                override fun onPause() {
                    dispatchAction(appCtx, ACTION_MEDIA_PAUSE)
                }

                override fun onSkipToNext() {
                    dispatchAction(appCtx, ACTION_MEDIA_NEXT)
                }

                override fun onSkipToPrevious() {
                    dispatchAction(appCtx, ACTION_MEDIA_PREV)
                }

                override fun onFastForward() {
                    dispatchAction(appCtx, ACTION_MEDIA_FFWD_10S)
                }

                override fun onRewind() {
                    dispatchAction(appCtx, ACTION_MEDIA_REWIND_10S)
                }

                override fun onSeekTo(pos: Long) {
                    runOnMainThread {
                        ensureControlDelegate(appCtx)?.onNotificationSeekTo(pos)
                    }
                }

                override fun onStop() {
                    dispatchAction(appCtx, ACTION_MEDIA_STOP)
                }

                override fun onCustomAction(action: String, extras: Bundle?) {
                    dispatchAction(appCtx, action)
                }

                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    val keyEvent: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (keyEvent?.action == KeyEvent.ACTION_DOWN) {
                        when (keyEvent.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                                dispatchAction(appCtx, ACTION_MEDIA_PLAY)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                dispatchAction(appCtx, ACTION_MEDIA_PAUSE)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                            KeyEvent.KEYCODE_HEADSETHOOK -> {
                                dispatchAction(appCtx, ACTION_MEDIA_PLAY_PAUSE)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                                dispatchAction(appCtx, ACTION_MEDIA_NEXT)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                                dispatchAction(appCtx, ACTION_MEDIA_PREV)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                dispatchAction(appCtx, ACTION_MEDIA_FFWD_10S)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                                dispatchAction(appCtx, ACTION_MEDIA_REWIND_10S)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_STOP -> {
                                dispatchAction(appCtx, ACTION_MEDIA_STOP)
                                return true
                            }
                        }
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }
            })
        }
        mediaSession = session
        return session
    }

    private fun getCachedOrFallbackArtworkAsync(
        context: Context,
        path: String,
        title: String,
        isVideo: Boolean
    ): Bitmap {
        val cacheKey = "$path|$title|$isVideo"
        val cached = artworkCache.get(cacheKey)
        if (cached != null && !cached.isRecycled) {
            return cached
        }

        val fallbackInitial = title.trim().firstOrNull()?.uppercaseChar()?.toString()
            ?: if (isVideo) "▶" else "♪"
        val fallbackKey = "$isVideo|$fallbackInitial"
        val fallback = fallbackArtworkCache.get(fallbackKey)?.takeIf { !it.isRecycled }
            ?: createFallbackGradientArtwork(title, isVideo).also {
                fallbackArtworkCache.put(fallbackKey, it)
            }

        if (path.isNotBlank() && !path.startsWith("http") && inFlightArtworkKeys.add(cacheKey)) {
            val appCtx = context.applicationContext
            artworkScope.launch {
                var extracted: Bitmap? = null
                val retriever = MediaMetadataRetriever()
                try {
                    if (path.startsWith("content://")) {
                        retriever.setDataSource(appCtx, android.net.Uri.parse(path))
                    } else if (File(path).exists()) {
                        retriever.setDataSource(path)
                    }
                    val embedded = retriever.embeddedPicture
                    if (embedded != null && embedded.isNotEmpty()) {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(embedded, 0, embedded.size, opts)
                        val maxDim = maxOf(opts.outWidth, opts.outHeight)
                        var sample = 1
                        while (maxDim / sample > 512) sample *= 2
                        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                        extracted = BitmapFactory.decodeByteArray(embedded, 0, embedded.size, decodeOpts)
                    }
                    if (extracted == null && isVideo) {
                        extracted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            retriever.getScaledFrameAtTime(
                                1_000_000L,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                256,
                                256
                            )
                        } else {
                            retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    try {
                        retriever.release()
                    } catch (_: Exception) {
                    }
                }

                if (extracted != null) {
                    val scaled = try {
                        if (extracted.width == 256 && extracted.height == 256) {
                            extracted
                        } else {
                            Bitmap.createScaledBitmap(extracted, 256, 256, true).also { newBmp ->
                                if (newBmp !== extracted && !extracted.isRecycled) {
                                    extracted.recycle()
                                }
                            }
                        }
                    } catch (_: Exception) {
                        if (!extracted.isRecycled) extracted.recycle()
                        null
                    }
                    if (scaled != null) {
                        artworkCache.put(cacheKey, scaled)
                        runOnMainThread {
                            val live = latestRenderParams
                            if (
                                live != null &&
                                !live.privateMask &&
                                !isSessionStoppedByUser &&
                                "${live.mediaPath}|${live.title}|${live.isVideo}" == cacheKey &&
                                lastShownKey == cacheKey
                            ) {
                                lastPostedSignature = ""
                                showOrUpdateNotification(
                                    context = appCtx,
                                    title = live.title,
                                    subtitle = live.subtitle,
                                    mediaPath = live.mediaPath,
                                    isVideo = live.isVideo,
                                    isPlaying = live.isPlaying,
                                    positionMs = live.positionMs,
                                    durationMs = live.durationMs,
                                    playbackSpeed = live.playbackSpeed,
                                    isShuffle = live.isShuffle,
                                    repeatMode = live.repeatMode,
                                    isFavorite = live.isFavorite,
                                    contentIntentActivity = live.contentIntentActivity,
                                    mediaId = live.mediaId,
                                    privateMask = false
                                )
                            }
                        }
                    }
                }
                inFlightArtworkKeys.remove(cacheKey)
            }
        }
        return fallback
    }

    private fun createFallbackGradientArtwork(title: String, isVideo: Boolean): Bitmap {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        if (isVideo) {
            // Sleek cinematic widescreen / film frame aesthetic
            paint.shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                intArrayOf(0xFF0A1026.toInt(), 0xFF14243B.toInt(), 0xFF003847.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)

            // Film reel accent circles
            val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x2200E5FF.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 4f
            }
            canvas.drawCircle(size / 2f, size / 2f, size * 0.42f, accentPaint)
            canvas.drawCircle(size / 2f, size / 2f, size * 0.36f, accentPaint)

            // Center glowing badge
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x3300E5FF.toInt()
                style = Paint.Style.FILL
            }
            canvas.drawCircle(size / 2f, size / 2f, size * 0.28f, badgePaint)

            // Video icon / Title Initial
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF00E5FF.toInt()
                textSize = 96f
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            val initial = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "▶"
            canvas.drawText(initial, size / 2f, size / 2f + 34f, textPaint)
        } else {
            // Hi-Fi Vinyl Disc Aesthetic
            paint.shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                intArrayOf(0xFF07120D.toInt(), 0xFF0A2417.toInt(), 0xFF05170E.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)

            // Vinyl Disc Grooves
            val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
            }
            val radii = floatArrayOf(0.44f, 0.40f, 0.36f, 0.32f, 0.28f)
            radii.forEachIndexed { i, r ->
                groovePaint.color = if (i % 2 == 0) 0x1AFFFFFF else 0x0DFFFFFF
                groovePaint.strokeWidth = 2f
                canvas.drawCircle(size / 2f, size / 2f, size * r, groovePaint)
            }

            // Center Vinyl Label Disc with Emerald Glow
            val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    size * 0.3f, size * 0.3f, size * 0.7f, size * 0.7f,
                    intArrayOf(0xFF00E676.toInt(), 0xFF00B0FF.toInt()),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(size / 2f, size / 2f, size * 0.22f, discPaint)

            // Center spindle hole
            val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF07120D.toInt()
            }
            canvas.drawCircle(size / 2f, size / 2f, size * 0.06f, holePaint)

            // Clean Title initial or Note
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFFFFF.toInt()
                textSize = 58f
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            val initial = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
            canvas.drawText(initial, size / 2f, size / 2f + 20f, textPaint)
        }

        return bmp
    }

    private fun buildActionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MediaNotificationReceiver::class.java).apply {
            this.action = action
            setPackage(context.packageName)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildMediaNotification(
        context: Context,
        title: String,
        subtitle: String,
        mediaPath: String = "",
        isVideo: Boolean = false,
        isPlaying: Boolean,
        positionMs: Long = 0L,
        durationMs: Long = 0L,
        playbackSpeed: Float = 1.0f,
        isShuffle: Boolean = false,
        repeatMode: Int = 1, // 0 = Order List, 1 = Repeat All, 2 = Repeat One
        isFavorite: Boolean = false,
        contentIntentActivity: Class<*>? = null,
        privateMask: Boolean = false
    ): Notification {
        ensureChannel(context)
        val session = getOrCreateMediaSession(context)
        if (!session.isActive) {
            session.isActive = true
        }
        val effectiveTitle = if (privateMask) "Private Media" else title
        val effectiveSubtitle = if (privateMask) "Protected Vault Session" else subtitle
        val effectiveMediaPath = if (privateMask) "" else mediaPath
        lastShownKey = "$effectiveMediaPath|$effectiveTitle|$isVideo"
        val artwork = getCachedOrFallbackArtworkAsync(
            context = context,
            path = effectiveMediaPath,
            title = effectiveTitle,
            isVideo = isVideo
        )

        val safeDuration = durationMs.coerceAtLeast(0L)
        val safePosition = if (safeDuration > 0L) positionMs.coerceIn(0L, safeDuration) else positionMs.coerceAtLeast(0L)

        val activeStyle = NotificationStyleStudio.getSavedStyle(context)
        val leftSlot = NotificationStyleStudio.getSavedLeftSlot(context)
        val rightSlot = NotificationStyleStudio.getSavedRightSlot(context)
        val compactUse10s = NotificationStyleStudio.isCompact10sSeekEnabled(context)

        val leftSpec = NotificationStyleStudio.resolveSlotSpec(
            slot = leftSlot,
            isShuffle = isShuffle,
            repeatMode = repeatMode,
            isFavorite = isFavorite,
            playbackSpeed = playbackSpeed
        )
        val rightSpec = NotificationStyleStudio.resolveSlotSpec(
            slot = rightSlot,
            isShuffle = isShuffle,
            repeatMode = repeatMode,
            isFavorite = isFavorite,
            playbackSpeed = playbackSpeed
        )

        // Update MediaSession metadata & seekbar state (respect privateMask to leak zero metadata)
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, effectiveTitle)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, effectiveSubtitle)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, "Hybrid Player")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, safeDuration)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artwork)
            .putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, artwork)
            .build()
        session.setMetadata(metadata)

        val stateActions =
            PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_REWIND or
                PlaybackState.ACTION_FAST_FORWARD or
                PlaybackState.ACTION_SEEK_TO or
                PlaybackState.ACTION_STOP

        val playbackStateBuilder = PlaybackState.Builder()
            .setActions(stateActions)
            .setState(
                if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                safePosition,
                if (isPlaying) playbackSpeed else 0f,
                SystemClock.elapsedRealtime()
            )
            // Dynamic Custom Actions for Android 11–17 system media player controls:
            // Slot 1 (Far Left) & Slot 2 (Far Right) match the user's live customized buttons!
            .addCustomAction(
                PlaybackState.CustomAction.Builder(
                    leftSpec.actionId,
                    leftSpec.label,
                    leftSpec.iconRes
                ).build()
            )
            .addCustomAction(
                PlaybackState.CustomAction.Builder(
                    rightSpec.actionId,
                    rightSpec.label,
                    rightSpec.iconRes
                ).build()
            )

        // Add complementary quick actions if not already in Left/Right slots
        val addedActions = hashSetOf(leftSpec.actionId, rightSpec.actionId)
        if (ACTION_MEDIA_REWIND_10S !in addedActions) {
            playbackStateBuilder.addCustomAction(
                PlaybackState.CustomAction.Builder(
                    ACTION_MEDIA_REWIND_10S,
                    "-10s",
                    R.drawable.ic_notif_rewind
                ).build()
            )
        }
        if (ACTION_MEDIA_FFWD_10S !in addedActions) {
            playbackStateBuilder.addCustomAction(
                PlaybackState.CustomAction.Builder(
                    ACTION_MEDIA_FFWD_10S,
                    "+10s",
                    R.drawable.ic_notif_ffwd
                ).build()
            )
        }

        session.setPlaybackState(playbackStateBuilder.build())

        val openAppIntent = contentIntentActivity?.let {
            val intent = Intent(context, it).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_FROM_NOTIFICATION, true)
                putExtra(EXTRA_OPEN_IS_BG_VIDEO, isVideo)
                putExtra(EXTRA_OPEN_MEDIA_PATH, effectiveMediaPath)
            }
            PendingIntent.getActivity(
                context,
                if (isVideo) 101 else 100,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val leftSlotPending = buildActionPendingIntent(context, leftSpec.actionId, 201)
        val prevPending = buildActionPendingIntent(context, ACTION_MEDIA_PREV, 202)
        val playPausePending = buildActionPendingIntent(
            context,
            if (isPlaying) ACTION_MEDIA_PAUSE else ACTION_MEDIA_PLAY,
            if (isPlaying) 210 else 209
        )
        val nextPending = buildActionPendingIntent(context, ACTION_MEDIA_NEXT, 204)
        val rightSlotPending = buildActionPendingIntent(context, rightSpec.actionId, 205)
        val stopPending = buildActionPendingIntent(context, ACTION_MEDIA_STOP, 206)
        val rewind10sPending = buildActionPendingIntent(context, ACTION_MEDIA_REWIND_10S, 207)
        val ffwd10sPending = buildActionPendingIntent(context, ACTION_MEDIA_FFWD_10S, 208)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }

        builder
            .setSmallIcon(R.drawable.ic_notif_play)
            .setLargeIcon(artwork)
            .setContentTitle(effectiveTitle)
            .setContentText(
                if (privateMask) effectiveSubtitle
                else "$effectiveSubtitle • ${leftSpec.label} • ${rightSpec.label}"
            )
            .setSubText(
                when {
                    privateMask -> "Protected Session"
                    isVideo -> "🎬 Video Background Audio"
                    else -> "🎵 Hybrid Audio • ${activeStyle.titleEn}"
                }
            )
            .setColor(activeStyle.primaryColorHex.toInt())
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    setColorized(true)
                }
            }
            .setOngoing(isPlaying)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(if (privateMask) Notification.VISIBILITY_PRIVATE else Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setDeleteIntent(stopPending)
            // 0 (Far Left): User-selected live Left Slot
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, leftSpec.iconRes),
                    leftSpec.label,
                    leftSlotPending
                ).build()
            )
            // 1: Previous Track (⏮)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_notif_prev),
                    "Previous",
                    prevPending
                ).build()
            )
            // 2 (Center): Play / Pause (▶ / ⏸)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(
                        context,
                        if (isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
                    ),
                    if (isPlaying) "Pause" else "Play",
                    playPausePending
                ).build()
            )
            // 3: Next Track (⏭)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_notif_next),
                    "Next",
                    nextPending
                ).build()
            )
            // 4 (Far Right): User-selected live Right Slot
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, rightSpec.iconRes),
                    rightSpec.label,
                    rightSlotPending
                ).build()
            )

        NotificationStyleStudio.applySelectedStyleToBuilder(
            context = context,
            builder = builder,
            session = session,
            style = activeStyle,
            title = effectiveTitle,
            subtitle = effectiveSubtitle,
            artwork = artwork,
            isVideo = isVideo,
            isPlaying = isPlaying,
            positionMs = safePosition,
            durationMs = safeDuration,
            playbackSpeed = playbackSpeed,
            isShuffle = isShuffle,
            repeatMode = repeatMode,
            isFavorite = isFavorite,
            leftSlot = leftSlot,
            rightSlot = rightSlot,
            compactUse10sSeek = compactUse10s,
            leftSlotPending = leftSlotPending,
            prevPending = prevPending,
            playPausePending = playPausePending,
            nextPending = nextPending,
            rightSlotPending = rightSlotPending,
            rewind10sPending = rewind10sPending,
            ffwd10sPending = ffwd10sPending,
            stopPending = stopPending,
            openAppPending = openAppIntent
        )

        if (privateMask) {
            builder.setVisibility(Notification.VISIBILITY_PRIVATE)
        }
        if (openAppIntent != null) {
            builder.setContentIntent(openAppIntent)
        }

        return builder.build()
    }

    fun showOrUpdateNotification(
        context: Context,
        title: String,
        subtitle: String,
        mediaPath: String = "",
        isVideo: Boolean = false,
        isPlaying: Boolean,
        positionMs: Long = 0L,
        durationMs: Long = 0L,
        playbackSpeed: Float = 1.0f,
        isShuffle: Boolean = false,
        repeatMode: Int = 1,
        isFavorite: Boolean = false,
        contentIntentActivity: Class<*>? = null,
        mediaId: String = "",
        privateMask: Boolean = false
    ) {
        val resolvedActivity = contentIntentActivity ?: resolveMainActivityClass()
        latestRenderParams = NotificationRenderParams(
            title = title,
            subtitle = subtitle,
            mediaPath = mediaPath,
            isVideo = isVideo,
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = durationMs,
            playbackSpeed = playbackSpeed,
            isShuffle = isShuffle,
            repeatMode = repeatMode,
            isFavorite = isFavorite,
            contentIntentActivity = resolvedActivity,
            mediaId = mediaId,
            privateMask = privateMask
        )
        if (privateMask) {
            markSnapshotInactive(context)
        } else {
            saveSnapshot(
                context = context,
                mediaId = mediaId,
                title = title,
                subtitle = subtitle,
                mediaPath = mediaPath,
                isVideo = isVideo,
                isPlaying = isPlaying,
                positionMs = positionMs,
                durationMs = durationMs,
                playbackSpeed = playbackSpeed,
                isShuffle = isShuffle,
                repeatMode = repeatMode,
                isFavorite = isFavorite,
                activeSession = true
            )
        }
        val activeStyleId = NotificationStyleStudio.getSavedStyle(context).id
        val leftSlotId = NotificationStyleStudio.getSavedLeftSlot(context).id
        val rightSlotId = NotificationStyleStudio.getSavedRightSlot(context).id
        val compact10s = NotificationStyleStudio.isCompact10sSeekEnabled(context)
        val effTitle = if (privateMask) "Private Media" else title
        val effSub = if (privateMask) "Protected Vault Session" else subtitle
        val effPath = if (privateMask) "" else mediaPath
        val cacheKey = "$effPath|$effTitle|$isVideo"
        val hasArt = artworkCache.get(cacheKey)?.let { !it.isRecycled } == true
        val durBucket = durationMs / 1000L
        val signature = "$mediaId|$effPath|$effTitle|$effSub|$isVideo|$isPlaying|$isShuffle|$repeatMode|$isFavorite|$playbackSpeed|$privateMask|$durBucket|$hasArt|$activeStyleId|$leftSlotId|$rightSlotId|$compact10s"
        val nowElapsed = SystemClock.elapsedRealtime()
        if (
            signature == lastPostedSignature &&
            lastNotification != null &&
            kotlin.math.abs(positionMs - lastPostedPositionMs) < 2_500L &&
            (nowElapsed - lastPostedElapsedMs) < 2_000L
        ) {
            return
        }

        val notification = buildMediaNotification(
            context = context,
            title = title,
            subtitle = subtitle,
            mediaPath = mediaPath,
            isVideo = isVideo,
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = durationMs,
            playbackSpeed = playbackSpeed,
            isShuffle = isShuffle,
            repeatMode = repeatMode,
            isFavorite = isFavorite,
            contentIntentActivity = resolvedActivity,
            privateMask = privateMask
        )
        lastPostedSignature = signature
        lastPostedPositionMs = positionMs
        lastPostedElapsedMs = nowElapsed
        lastNotification = notification
        lastIsPlaying = isPlaying
        if (isPlaying) {
            isSessionStoppedByUser = false
        }
        try {
            if (!AudioService.syncForegroundWithNotification(notification, isPlaying)) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.notify(NOTIFICATION_ID, notification)
            }
        } catch (_: Throwable) {
        }
    }

    fun buildBootstrapNotification(context: Context): Notification {
        lastNotification?.let { return it }
        val snap = loadSnapshot(context)
        if (snap != null) {
            val built = buildMediaNotification(
                context = context,
                title = snap.title,
                subtitle = snap.subtitle,
                mediaPath = snap.mediaPath,
                isVideo = snap.isVideo,
                isPlaying = lastIsPlaying || snap.isPlaying,
                positionMs = snap.positionMs,
                durationMs = snap.durationMs,
                playbackSpeed = snap.playbackSpeed,
                isShuffle = snap.isShuffle,
                repeatMode = snap.repeatMode,
                isFavorite = snap.isFavorite,
                contentIntentActivity = resolveMainActivityClass()
            )
            lastNotification = built
            return built
        }
        ensureChannel(context)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        return builder
            .setSmallIcon(R.drawable.ic_notif_play)
            .setContentTitle("Hybrid Player")
            .setContentText("Ready to play audio")
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .build()
    }

    fun getLiveNotificationOrBootstrap(context: Context): Notification {
        lastNotification?.let { return it }
        latestRenderParams?.let { p ->
            val built = buildMediaNotification(
                context = context,
                title = p.title,
                subtitle = p.subtitle,
                mediaPath = p.mediaPath,
                isVideo = p.isVideo,
                isPlaying = p.isPlaying,
                positionMs = p.positionMs,
                durationMs = p.durationMs,
                playbackSpeed = p.playbackSpeed,
                isShuffle = p.isShuffle,
                repeatMode = p.repeatMode,
                isFavorite = p.isFavorite,
                contentIntentActivity = p.contentIntentActivity,
                privateMask = p.privateMask
            )
            lastNotification = built
            return built
        }
        return buildBootstrapNotification(context)
    }

    fun cancelNotification(context: Context) {
        lastShownKey = ""
        lastPostedSignature = ""
        lastPostedPositionMs = -1L
        latestRenderParams = null
        lastNotification = null
        lastIsPlaying = false
        isSessionStoppedByUser = true
        markSnapshotInactive(context)
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID)
        } catch (_: Throwable) {
        }
        try {
            mediaSession?.isActive = false
            mediaSession?.release()
            mediaSession = null
        } catch (_: Throwable) {
        }
    }

    private fun formatTimeMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return "%02d:%02d".format(mins, secs)
    }
}

class MediaNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_MEDIA_BUTTON) {
            val keyEvent: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            }
            if (keyEvent?.action == KeyEvent.ACTION_DOWN) {
                when (keyEvent.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY -> {
                        MediaNotificationHelper.dispatchAction(context, MediaNotificationHelper.ACTION_MEDIA_PLAY)
                    }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        MediaNotificationHelper.dispatchAction(context, MediaNotificationHelper.ACTION_MEDIA_PAUSE)
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    KeyEvent.KEYCODE_HEADSETHOOK -> {
                        MediaNotificationHelper.dispatchAction(context, MediaNotificationHelper.ACTION_MEDIA_PLAY_PAUSE)
                    }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        MediaNotificationHelper.dispatchAction(context, MediaNotificationHelper.ACTION_MEDIA_NEXT)
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        MediaNotificationHelper.dispatchAction(context, MediaNotificationHelper.ACTION_MEDIA_PREV)
                    }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        MediaNotificationHelper.dispatchAction(context, MediaNotificationHelper.ACTION_MEDIA_FFWD_10S)
                    }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        MediaNotificationHelper.dispatchAction(context, MediaNotificationHelper.ACTION_MEDIA_REWIND_10S)
                    }
                    KeyEvent.KEYCODE_MEDIA_STOP -> {
                        MediaNotificationHelper.dispatchAction(context, MediaNotificationHelper.ACTION_MEDIA_STOP)
                    }
                }
            }
            return
        }
        MediaNotificationHelper.dispatchAction(context, action)
    }
}

/**
 * Smart Background Audio Service:
 * - Only runs when a song or background video audio is actively played.
 * - While playing (`isPlaying == true`), stays in foreground with `PARTIAL_WAKE_LOCK` so screen-off playback never drops.
 * - When paused (`isPlaying == false`), detaches from foreground (`STOP_FOREGROUND_DETACH`) so the user can swipe
 *   the paused notification away to close background playback completely.
 */
class AudioService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var noisyReceiverRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                // Explicitly PAUSE (never toggle) so unplugging headphones while paused never blasts audio
                MediaNotificationHelper.getControlDelegate()?.onNotificationPause()
            }
        }
    }

    companion object {
        @Volatile
        private var activeInstance: AudioService? = null

        fun startServiceSafely(context: Context) {
            try {
                val intent = Intent(context.applicationContext, AudioService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.applicationContext.startForegroundService(intent)
                } else {
                    context.applicationContext.startService(intent)
                }
            } catch (_: Throwable) {
            }
        }

        fun stopServiceCompletely(context: Context) {
            try {
                activeInstance?.stopForegroundCompletely()
                val intent = Intent(context.applicationContext, AudioService::class.java)
                context.applicationContext.stopService(intent)
            } catch (_: Throwable) {
            }
        }

        fun syncForegroundWithNotification(notification: Notification, isPlaying: Boolean): Boolean {
            val instance = activeInstance ?: return false
            try {
                if (isPlaying) {
                    instance.acquireWakeLockIfNeeded()
                    instance.promoteNotificationToForeground(notification)
                } else {
                    instance.releaseWakeLockIfHeld()
                    instance.demoteFromForegroundKeepNotification(notification)
                }
                return true
            } catch (_: Throwable) {
                return false
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        try {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            ContextCompat.registerReceiver(this, noisyReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            noisyReceiverRegistered = true
        } catch (_: Throwable) {
        }
    }

    internal fun acquireWakeLockIfNeeded() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "HybridPlayer::ZeroBlinkAudioWakeLock"
                ).apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(6 * 60 * 60 * 1000L)
            }
        } catch (_: Throwable) {
        }
    }

    internal fun releaseWakeLockIfHeld() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Throwable) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activeInstance = this
        val action = intent?.action
        // Immediately satisfy Android 8+/14+ startForegroundService() contract BEFORE any stop/early-return
        val bootNotification = MediaNotificationHelper.getLiveNotificationOrBootstrap(this)
        promoteNotificationToForeground(bootNotification)
        if (action == MediaNotificationHelper.ACTION_MEDIA_STOP) {
            MediaNotificationHelper.isSessionStoppedByUser = true
            MediaNotificationHelper.lastIsPlaying = false
            MediaNotificationHelper.dispatchAction(this, action)
            stopForegroundCompletely()
            stopSelf()
            return START_NOT_STICKY
        }
        val hasPersistedSession = MediaNotificationHelper.hasActiveSessionSnapshot(this)
        if (MediaNotificationHelper.isSessionStoppedByUser && action == null && !hasPersistedSession) {
            stopForegroundCompletely()
            stopSelf()
            return START_NOT_STICKY
        }
        if (action != null) {
            MediaNotificationHelper.dispatchAction(this, action)
        } else if (intent == null && hasPersistedSession) {
            // OS restarted AudioService after Recents swipe / low-memory kill: rehydrate notification & playback state
            val snap = MediaNotificationHelper.loadSnapshot(this)
            val delegate = MediaNotificationHelper.ensureControlDelegate(this)
            if (snap?.isPlaying == true) {
                MediaNotificationHelper.lastIsPlaying = true
                acquireWakeLockIfNeeded()
                delegate?.onNotificationPlay()
            } else {
                demoteFromForegroundKeepNotification(bootNotification)
            }
        }
        if (MediaNotificationHelper.lastIsPlaying) {
            acquireWakeLockIfNeeded()
        } else if (action == null && !MediaNotificationHelper.lastIsPlaying && hasPersistedSession) {
            demoteFromForegroundKeepNotification(bootNotification)
        }
        return if (!MediaNotificationHelper.isSessionStoppedByUser && (MediaNotificationHelper.lastIsPlaying || hasPersistedSession)) {
            START_STICKY
        } else {
            START_NOT_STICKY
        }
    }

    internal fun promoteNotificationToForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    MediaNotificationHelper.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(MediaNotificationHelper.NOTIFICATION_ID, notification)
            }
        } catch (_: Throwable) {
        }
    }

    internal fun demoteFromForegroundKeepNotification(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_DETACH)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(MediaNotificationHelper.NOTIFICATION_ID, notification)
        } catch (_: Throwable) {
        }
    }

    internal fun stopForegroundCompletely() {
        try {
            releaseWakeLockIfHeld()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val hasActiveSession = MediaNotificationHelper.hasActiveSessionSnapshot(this)
        if (MediaNotificationHelper.lastIsPlaying) {
            // Keep background song / video-audio playing seamlessly when Hybrid Player is swiped from Recent Apps
            acquireWakeLockIfNeeded()
            promoteNotificationToForeground(MediaNotificationHelper.getLiveNotificationOrBootstrap(this))
        } else if (!MediaNotificationHelper.isSessionStoppedByUser && hasActiveSession) {
            // Playback is currently paused with an active notification: keep the paused notification ready
            // so tapping Play from notification works on the very first click even after Recents swipe.
            releaseWakeLockIfHeld()
            demoteFromForegroundKeepNotification(MediaNotificationHelper.getLiveNotificationOrBootstrap(this))
        } else {
            // Playback was stopped/idle: clean up service and notification so nothing lingers in background
            MediaNotificationHelper.getControlDelegate()?.onNotificationStop()
            MediaNotificationHelper.cancelNotification(this)
            stopForegroundCompletely()
            stopSelf()
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        if (noisyReceiverRegistered) {
            try {
                unregisterReceiver(noisyReceiver)
            } catch (_: Exception) {
            }
            noisyReceiverRegistered = false
        }
        releaseWakeLockIfHeld()
        wakeLock = null
        super.onDestroy()
    }
}
