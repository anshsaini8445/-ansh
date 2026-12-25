@file:kotlin.OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.example.viewmodel

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.Manifest
import android.content.pm.PackageManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.nio.ByteBuffer
import com.example.data.database.AppDatabase
import com.example.data.model.MediaItem
import com.example.data.model.PlaylistEntity
import com.example.data.model.RecycledMediaItem
import com.example.data.repository.MediaRepository
import com.example.data.scanner.DeepMediaScanner
import com.example.helpers.AudioService
import com.example.helpers.FakeVaultHelper
import com.example.helpers.HybridMediaEngineFactory
import com.example.helpers.HybridSyncMusicEngine
import com.example.helpers.IntruderLogEntry
import com.example.helpers.MascotCompanionStateMachine
import com.example.helpers.MascotPlaybackEvent
import com.example.helpers.MascotStateSnapshot
import com.example.helpers.MediaNotificationHelper
import com.example.helpers.Music3DThemeEngine
import com.example.helpers.NotificationStyleStudio
import com.example.helpers.PermanentDeleteHelper
import com.example.helpers.RemoteSyncTrackState
import com.example.helpers.SecurityDefenseEngine
import com.example.helpers.ShakeDetectionEvent
import com.example.helpers.ShakeDetectorEngine
import com.example.helpers.ShakeSkipAction
import com.example.helpers.SyncSpeakerChannel
import com.example.helpers.SyncPartyRole
import com.example.helpers.SyncedLyricLine
import com.example.helpers.SyncedLyricsEngine
import com.example.helpers.VaultAutoLockTimeout
import com.example.helpers.VaultCryptoStorageEngine
import com.example.helpers.VaultLockType
import com.example.helpers.VaultMediaKind
import com.example.helpers.VaultSecurityPrefs
import com.example.ui.persona.DemographicMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Process-scoped ViewModelStoreOwner for Hybrid Player's audio engine.
 * Keeps active music and background video-audio playback, MediaPlayer, audio effects,
 * sleep timer, DJ crossfade, and notification controls running seamlessly even when
 * the user swipes Hybrid Player out of Android Recent Apps.
 * Zero Activity or View references are ever stored here.
 */
object HybridProcessViewModelStore : androidx.lifecycle.ViewModelStoreOwner {
    override val viewModelStore: androidx.lifecycle.ViewModelStore = androidx.lifecycle.ViewModelStore()
}

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModel(application: Application) :
    AndroidViewModel(application),
    MediaNotificationHelper.ControlDelegate,
    SensorEventListener {

    private var lastNotificationSec: Long = -1L
    private val prefs = application.getSharedPreferences("HYBRID_PLAYER_PREFS", Context.MODE_PRIVATE)
    private val audioManager = application.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val sensorManager = application.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? = try {
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    } catch (_: Throwable) {
        null
    }
    private val linearAccelerometer: Sensor? = try {
        sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    } catch (_: Throwable) {
        null
    }
    private val gyroscope: Sensor? = try {
        sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    } catch (_: Throwable) {
        null
    }
    private val proximitySensor: Sensor? = try {
        sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    } catch (_: Throwable) {
        null
    }
    val hasAccelerometerHardware: Boolean
        get() = accelerometer != null || linearAccelerometer != null || gyroscope != null

    // --- Universal Demographic & Global Experience Mode (Kids, Seniors, Youth, Bharat, Global) ---
    private val _demographicMode = MutableStateFlow(
        try {
            DemographicMode.loadSavedMode(application)
        } catch (_: Throwable) {
            DemographicMode.entries.first()
        }
    )
    val demographicMode: StateFlow<DemographicMode> = _demographicMode.asStateFlow()

    fun selectDemographicMode(mode: DemographicMode) {
        _demographicMode.value = mode
        DemographicMode.saveMode(getApplication(), mode)
        selectTheme(mode.defaultThemeName)
        if (mode == DemographicMode.KIDS_MAGIC) {
            _companionEnabled.value = true
            _penguinsOnlyMode.value = true
            prefs.edit().putBoolean("companion_penguins_only_mode", true).apply()
        }
    }

    private val database = AppDatabase.getDatabase(application)
    private val repository = MediaRepository(
        application,
        database.mediaDao(),
        database.userMediaDao(),
        database.mediaFileDao()
    )

    // --- Media lists (Initialized non-blocking on Main Thread; populated off Main Thread on Dispatchers.IO for <400ms cold start) ---
    private val _rawVideoItems = MutableStateFlow<List<MediaItem>>(emptyList())
    private val _rawMusicItems = MutableStateFlow<List<MediaItem>>(emptyList())
    private val _rawAllMediaItems = MutableStateFlow<List<MediaItem>>(emptyList())
    private val _rawWhatsAppStatusVideos = MutableStateFlow<List<MediaItem>>(emptyList())

    private val _privateVaultIds = MutableStateFlow<Set<String>>(emptySet())
    private val pendingVaultLocks = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val optimisticDeletedIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val optimisticDeletedPaths = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private val _videoItems = MutableStateFlow<List<MediaItem>>(emptyList())
    val videoItems: StateFlow<List<MediaItem>> = _videoItems.asStateFlow()

    private val _musicItems = MutableStateFlow<List<MediaItem>>(emptyList())
    val musicItems: StateFlow<List<MediaItem>> = _musicItems.asStateFlow()

    private val _allMediaItems = MutableStateFlow<List<MediaItem>>(emptyList())
    val allMediaItems: StateFlow<List<MediaItem>> = _allMediaItems.asStateFlow()

    // --- Real WhatsApp & WhatsApp Business Status Videos + SAF Access State ---
    private val _whatsAppStatusVideos = MutableStateFlow<List<MediaItem>>(emptyList())
    val whatsAppStatusVideos: StateFlow<List<MediaItem>> = _whatsAppStatusVideos.asStateFlow()

    private fun recomputeFilteredMediaLists() {
        val privIds = _privateVaultIds.value
        val delIds = synchronized(optimisticDeletedIds) { optimisticDeletedIds.toSet() }
        val delPaths = synchronized(optimisticDeletedPaths) { optimisticDeletedPaths.toSet() }
        val ctx = getApplication<Application>()
        fun isVisiblePublic(item: MediaItem): Boolean {
            if (item.id in privIds) return false
            if (item.id in delIds) return false
            if (item.path.isNotBlank() && item.path in delPaths) return false
            if (PermanentDeleteHelper.isHiddenByTrash(ctx, item.id, item.path)) return false
            return true
        }
        val filteredVideos = _rawVideoItems.value.filter(::isVisiblePublic)
        val filteredMusic = _rawMusicItems.value.filter(::isVisiblePublic)
        val filteredStatuses = _rawWhatsAppStatusVideos.value.filter(::isVisiblePublic)
        _videoItems.value = filteredVideos
        _musicItems.value = filteredMusic
        _whatsAppStatusVideos.value = filteredStatuses
        _allMediaItems.value = (filteredVideos + filteredMusic).distinctBy { it.id }
        val activeQ = _activeAudioQueue.value
        if (activeQ.isNotEmpty()) {
            _activeAudioQueue.value = activeQ.filter(::isVisiblePublic)
        }
    }

    private val _hasWaSafAccess = MutableStateFlow(false)
    val hasWaSafAccess: StateFlow<Boolean> = _hasWaSafAccess.asStateFlow()

    private val _hasWaBizSafAccess = MutableStateFlow(false)
    val hasWaBizSafAccess: StateFlow<Boolean> = _hasWaBizSafAccess.asStateFlow()

    // --- Full-Screen Video Player Mascot Overlay Toggle (OFF by default) & Shake-to-Shuffle Spin Nonce ---
    private val _mascotInVideoPlayerEnabled = MutableStateFlow(false)
    val mascotInVideoPlayerEnabled: StateFlow<Boolean> = _mascotInVideoPlayerEnabled.asStateFlow()

    fun setMascotInVideoPlayerEnabled(enabled: Boolean) {
        _mascotInVideoPlayerEnabled.value = enabled
    }

    private val _mascotShakeSpinNonce = MutableStateFlow(0L)
    val mascotShakeSpinNonce: StateFlow<Long> = _mascotShakeSpinNonce.asStateFlow()

    private val _hasDownloadsSafAccess = MutableStateFlow(
        try {
            DeepMediaScanner.hasSafFolderPermission(application, DeepMediaScanner.SafFolderTarget.DOWNLOADS_PENDING)
        } catch (_: Throwable) {
            false
        }
    )
    val hasDownloadsSafAccess: StateFlow<Boolean> = _hasDownloadsSafAccess.asStateFlow()

    fun refreshSafAccessFlags() {
        val ctx = getApplication<Application>()
        _hasWaSafAccess.value = DeepMediaScanner.hasSafFolderPermission(ctx, DeepMediaScanner.SafFolderTarget.WHATSAPP_STATUS)
        _hasWaBizSafAccess.value = DeepMediaScanner.hasSafFolderPermission(ctx, DeepMediaScanner.SafFolderTarget.WHATSAPP_BUSINESS_STATUS)
        _hasDownloadsSafAccess.value = DeepMediaScanner.hasSafFolderPermission(ctx, DeepMediaScanner.SafFolderTarget.DOWNLOADS_PENDING)
    }

    fun onSafFolderGranted(target: DeepMediaScanner.SafFolderTarget, treeUri: Uri) {
        val ctx = getApplication<Application>()
        DeepMediaScanner.saveSafFolderTreeUri(ctx, target, treeUri)
        refreshSafAccessFlags()
        loadMedia(forceRefresh = true)
    }

    // --- Video Sort & View Mode ---
    private val _sortCriteria = MutableStateFlow("Date") // "Date", "Name", "Size", "Length"
    val sortCriteria: StateFlow<String> = _sortCriteria.asStateFlow()

    private val _sortNewToOld = MutableStateFlow(true)
    val sortNewToOld: StateFlow<Boolean> = _sortNewToOld.asStateFlow()

    private val _isVideoGridView = MutableStateFlow(false)
    val isVideoGridView: StateFlow<Boolean> = _isVideoGridView.asStateFlow()

    // --- Audio Library Sort Order ---
    // "NewToOld", "OldToNew", "AtoZ", "ZtoA", "ShortToLong", "LongToShort"
    private val _audioSortOrder = MutableStateFlow(
        prefs.getString("saved_audio_sort_order", "NewToOld") ?: "NewToOld"
    )
    val audioSortOrder: StateFlow<String> = _audioSortOrder.asStateFlow()

    fun setAudioSortOrder(order: String) {
        _audioSortOrder.value = order
        prefs.edit().putString("saved_audio_sort_order", order).apply()
    }

    // --- Playlists ---
    val playlists: StateFlow<List<PlaylistEntity>> = repository.getPlaylists()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- Favorites ---
    val favoriteItems: StateFlow<List<MediaItem>> = _allMediaItems.flatMapLatest { allList ->
        repository.getFavoritesFlow(allList).catch { emit(emptyList()) }
    }.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- History ---
    val historyItems: StateFlow<List<Pair<MediaItem, Long>>> = _allMediaItems.flatMapLatest { allList ->
        repository.getHistoryFlow(allList).catch { emit(emptyList()) }
    }.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _vaultManifestItems = MutableStateFlow<List<MediaItem>>(
        runCatching { VaultCryptoStorageEngine.getVaultMediaItems(application) }.getOrDefault(emptyList())
    )

    private val _vaultTrashItems = MutableStateFlow<List<RecycledMediaItem>>(
        runCatching { VaultCryptoStorageEngine.getVaultTrashItems(application) }.getOrDefault(emptyList())
    )
    val vaultTrashItems: StateFlow<List<RecycledMediaItem>> = _vaultTrashItems.asStateFlow()

    // --- Private Vault Items (AES-256 Encrypted Sandbox + Legacy DB fallback) ---
    val privateItems: StateFlow<List<MediaItem>> = combine(
        _vaultManifestItems,
        _rawAllMediaItems,
        _privateVaultIds
    ) { manifestList, rawAll, privIds ->
        val delIds = synchronized(optimisticDeletedIds) { optimisticDeletedIds.toSet() }
        val delPaths = synchronized(optimisticDeletedPaths) { optimisticDeletedPaths.toSet() }
        val manifestIds = manifestList.map { it.id }.toSet()
        val legacyItems = rawAll.filter { item ->
            item.id in privIds &&
                item.id !in manifestIds &&
                item.id !in delIds &&
                (item.path.isBlank() || item.path !in delPaths)
        }
        (manifestList + legacyItems).distinctBy { it.id }
    }.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- Audio Player Engine & Zero-Blink Background Audio (MediaPlayer + Media3 ExoPlayer for 4K/WEBM/MKV) ---
    private var mediaPlayer: MediaPlayer? = null
    private var bgExoPlayer: ExoPlayer? = null
    private var bgExoStereoProcessor: StereoChannelAudioProcessor? = null
    @Volatile
    private var isMediaPlayerPrepared: Boolean = false
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var hardwareEqualizer: Equalizer? = null
    private var hardwareBassBoost: BassBoost? = null
    private var audioVisualizer: Visualizer? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var lockoutTimerJob: Job? = null
    private var autoLockDelayJob: Job? = null
    private var mediaObserverDebounceJob: Job? = null
    private var lastAppliedEffectiveSpeed: Float = -1f
    private var lastAppliedEffectivePitch: Float = -1f
    private var lastSavedVideoProgressId: String = ""
    private var lastSavedVideoProgressWallMs: Long = 0L

    @OptIn(UnstableApi::class)
    private fun activeAudioSessionId(): Int? {
        val exoSession = bgExoPlayer?.audioSessionId
        if (exoSession != null && exoSession != C.AUDIO_SESSION_ID_UNSET && exoSession != 0) {
            return exoSession
        }
        return mediaPlayer?.audioSessionId
    }

    // --- System Audio Focus Management (Pauses on Calls / WhatsApp Voice Notes, Ducks on Prompts) ---
    @Volatile
    private var resumeOnAudioFocusGain: Boolean = false
    // Stored as Any? to avoid API 26 AudioFocusRequest class verification issues on Android 7.0/7.1 (API 24-25)
    private var audioFocusRequest: Any? = null
    @Volatile
    private var isNoisyReceiverRegistered: Boolean = false

    // Auto-pause cleanly if wired earphones or Bluetooth headphones unplug so music never blasts out of speakers
    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                if (_isPlaying.value || mediaPlayer?.isPlaying == true || bgExoPlayer?.isPlaying == true) {
                    resumeOnAudioFocusGain = false
                    pauseMusicInternal(abandonFocus = false)
                }
            }
        }
    }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnAudioFocusGain = false
                pauseMusicInternal(abandonFocus = false)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (_isPlaying.value || mediaPlayer?.isPlaying == true || bgExoPlayer?.isPlaying == true) {
                    resumeOnAudioFocusGain = true
                    pauseMusicInternal(abandonFocus = false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                applyChannelVolumeMultiplier(0.25f)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                applyChannelVolumeMultiplier(1.0f)
                if (resumeOnAudioFocusGain) {
                    resumeOnAudioFocusGain = false
                    resumeMusicInternal()
                }
            }
        }
    }

    private fun requestSystemAudioFocus(): Boolean {
        val am = audioManager ?: return true
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = (audioFocusRequest as? AudioFocusRequest)
                    ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        .setAcceptsDelayedFocusGain(false)
                        .setWillPauseWhenDucked(false)
                        .setOnAudioFocusChangeListener(audioFocusChangeListener, Handler(Looper.getMainLooper()))
                        .build().also { audioFocusRequest = it }
                am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    audioFocusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (_: Throwable) {
            true
        }
    }

    private fun abandonSystemAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                (audioFocusRequest as? AudioFocusRequest)?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusChangeListener)
            }
        } catch (_: Throwable) {
        }
    }

    private fun releaseAudioEffects() {
        try { audioVisualizer?.enabled = false } catch (_: Exception) {}
        try { audioVisualizer?.release() } catch (_: Exception) {}
        try { loudnessEnhancer?.release() } catch (_: Exception) {}
        try { hardwareEqualizer?.release() } catch (_: Exception) {}
        try { hardwareBassBoost?.release() } catch (_: Exception) {}
        audioVisualizer = null
        loudnessEnhancer = null
        hardwareEqualizer = null
        hardwareBassBoost = null
    }

    private val _nowPlaying = MutableStateFlow<MediaItem?>(null)
    val nowPlaying: StateFlow<MediaItem?> = _nowPlaying.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playbackPosition = MutableStateFlow(0L)
    val playbackPosition: StateFlow<Long> = _playbackPosition.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _playbackPitch = MutableStateFlow(1.0f)
    val playbackPitch: StateFlow<Float> = _playbackPitch.asStateFlow()

    private val _activePitchPreset = MutableStateFlow("Normal Studio")
    val activePitchPreset: StateFlow<String> = _activePitchPreset.asStateFlow()

    // --- Synced Lyrics State ---
    private val _syncedLyrics = MutableStateFlow<List<SyncedLyricLine>>(emptyList())
    val syncedLyrics: StateFlow<List<SyncedLyricLine>> = _syncedLyrics.asStateFlow()

    // --- Hardware 200% Volume Boost & Audio Player Vertical Volume HUD State ---
    private val _is200BoostEnabled = MutableStateFlow(false)
    val is200BoostEnabled: StateFlow<Boolean> = _is200BoostEnabled.asStateFlow()

    private val _audioVolumePercent = MutableStateFlow(readCurrentSystemVolumePercent())
    val audioVolumePercent: StateFlow<Int> = _audioVolumePercent.asStateFlow()

    // --- Double-Shake (2x Shake Next / Prev / Shuffle + Vibration) Engine ---
    private val _doubleShakeEnabled = MutableStateFlow(
        prefs.getBoolean("permanent_double_shake_enabled_v2", false)
    )
    val doubleShakeEnabled: StateFlow<Boolean> = _doubleShakeEnabled.asStateFlow()

    private val _shakeSensitivity = MutableStateFlow(
        ShakeDetectorEngine.normalizeSensitivity(prefs.getString("double_shake_sensitivity", "Normal"))
    )
    val shakeSensitivity: StateFlow<String> = _shakeSensitivity.asStateFlow()

    private val _shakeActionMode = MutableStateFlow(
        prefs.getString("double_shake_action_mode", ShakeSkipAction.NEXT.id) ?: ShakeSkipAction.NEXT.id
    )
    val shakeActionMode: StateFlow<String> = _shakeActionMode.asStateFlow()

    private val _isForegroundVideoActive = MutableStateFlow(false)
    val isForegroundVideoActive: StateFlow<Boolean> = _isForegroundVideoActive.asStateFlow()

    private val shakeDetectorEngine = ShakeDetectorEngine()

    // --- A-B Repeat ---
    private val _abPointAMs = MutableStateFlow<Long?>(null)
    val abPointAMs: StateFlow<Long?> = _abPointAMs.asStateFlow()

    private val _abPointBMs = MutableStateFlow<Long?>(null)
    val abPointBMs: StateFlow<Long?> = _abPointBMs.asStateFlow()

    // --- Sleep Timer (with Live Millisecond / Tenth-Second Countdown) ---
    private val _sleepTimerMinutes = MutableStateFlow(0)
    val sleepTimerMinutes: StateFlow<Int> = _sleepTimerMinutes.asStateFlow()

    private val _sleepTimerRemainingMs = MutableStateFlow(0L)
    val sleepTimerRemainingMs: StateFlow<Long> = _sleepTimerRemainingMs.asStateFlow()

    // --- 5-Second DJ Crossfade / Slow Fade-Out & Fade-In Engine ---
    private val _djCrossfadeEnabled = MutableStateFlow(
        prefs.getBoolean("music_dj_crossfade_5s", true)
    )
    val djCrossfadeEnabled: StateFlow<Boolean> = _djCrossfadeEnabled.asStateFlow()

    private val _isDjCrossfadingNow = MutableStateFlow(false)
    val isDjCrossfadingNow: StateFlow<Boolean> = _isDjCrossfadingNow.asStateFlow()

    fun toggleDjCrossfade() {
        val next = !_djCrossfadeEnabled.value
        _djCrossfadeEnabled.value = next
        prefs.edit().putBoolean("music_dj_crossfade_5s", next).apply()
        if (!next) {
            _isDjCrossfadingNow.value = false
            applyChannelVolumeMultiplier(1.0f)
            applySpeedAndPitch(tempSpeedMultiplier = 1.0f, forceApply = true)
        }
    }

    // --- Stereo Channel Balance ("Center Stereo", "Left Focus", "Right Focus", "3D Club Wide") ---
    private val _audioBalanceMode = MutableStateFlow(
        prefs.getString("music_audio_balance_mode", "Center Stereo") ?: "Center Stereo"
    )
    val audioBalanceMode: StateFlow<String> = _audioBalanceMode.asStateFlow()

    fun cycleAudioBalanceMode() {
        val modes = listOf("Center Stereo", "3D Club Wide", "Left Vocal Focus", "Right Instrument Focus")
        val idx = modes.indexOf(_audioBalanceMode.value)
        val next = modes[(idx + 1) % modes.size]
        setAudioBalanceMode(next)
    }

    fun setAudioBalanceMode(mode: String) {
        _audioBalanceMode.value = mode
        prefs.edit().putString("music_audio_balance_mode", mode).apply()
        applyChannelVolumeMultiplier(1.0f)
    }

    // --- True Non-Repeating Fisher-Yates Shuffle & Repeat Mode (Default: FALSE = Straight Line-by-Line Order) ---
    private val _isShuffleMode = MutableStateFlow(
        prefs.getBoolean("music_shuffle_mode_v3", false)
    )
    val isShuffleMode: StateFlow<Boolean> = _isShuffleMode.asStateFlow()

    // 0 = Order List, 1 = Repeat All, 2 = Repeat One
    private val _repeatMode = MutableStateFlow(
        prefs.getInt("music_repeat_mode", 1)
    )
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    private val unplayedShuffleIds = mutableListOf<String>()
    private val playedHistoryIds = ArrayDeque<String>()

    private val _activeAudioQueue = MutableStateFlow<List<MediaItem>>(emptyList())
    val activeAudioQueue: StateFlow<List<MediaItem>> = _activeAudioQueue.asStateFlow()

    fun setActiveAudioQueue(items: List<MediaItem>) {
        val ctx = getApplication<Application>()
        val privIds = _privateVaultIds.value
        val delIds = synchronized(optimisticDeletedIds) { optimisticDeletedIds.toSet() }
        val delPaths = synchronized(optimisticDeletedPaths) { optimisticDeletedPaths.toSet() }
        _activeAudioQueue.value = items.filter { item ->
            item.id !in privIds &&
                !isVaultTrackedItem(item) &&
                item.id !in delIds &&
                (item.path.isBlank() || item.path !in delPaths) &&
                !PermanentDeleteHelper.isHiddenByTrash(ctx, item.id, item.path)
        }.distinctBy { it.id }
    }

    // --- Permanent 3D Visualizer ON/OFF Switch ---
    private val _visualizer3DEnabled = MutableStateFlow(
        prefs.getBoolean("music_3d_visualizer_enabled", false)
    )
    val visualizer3DEnabled: StateFlow<Boolean> = _visualizer3DEnabled.asStateFlow()

    fun toggleVisualizer3DEnabled() {
        setVisualizer3DEnabled(!_visualizer3DEnabled.value)
    }

    fun setVisualizer3DEnabled(enabled: Boolean) {
        _visualizer3DEnabled.value = enabled
        prefs.edit().putBoolean("music_3d_visualizer_enabled", enabled).apply()
    }

    // --- EQ & Sound Enhancements ---
    private val _equalizerPreset = MutableStateFlow("Flat")
    val equalizerPreset: StateFlow<String> = _equalizerPreset.asStateFlow()

    private val _equalizerBands = MutableStateFlow(listOf(50, 50, 50, 50, 50))
    val equalizerBands: StateFlow<List<Int>> = _equalizerBands.asStateFlow()

    private val _bassBoostEnabled = MutableStateFlow(false)
    val bassBoostEnabled: StateFlow<Boolean> = _bassBoostEnabled.asStateFlow()

    // --- Simple Mode (Clean, Flat, Ultra-Fast Classic UI Mode) ---
    private fun normalizeSimplePreset(raw: String?): String = when (raw) {
        "AMOLED Pure Black", "AMOLED Pitch Black" -> "AMOLED Pitch Black"
        "Soft Slate", "Hybrid Slate Blue", "MX Slate Blue" -> "Soft Slate"
        else -> "Classic Dark"
    }

    private val _simpleModeEnabled = MutableStateFlow(
        prefs.getBoolean("saved_simple_mode_enabled_v1", false).also { enabled ->
            com.example.ui.components.SimpleModeUiState.isEnabled = enabled
        }
    )
    val simpleModeEnabled: StateFlow<Boolean> = _simpleModeEnabled.asStateFlow()

    private val _simpleModeStyle = MutableStateFlow(
        normalizeSimplePreset(prefs.getString("saved_simple_mode_style_v1", "Classic Dark")).also { preset ->
            com.example.ui.components.SimpleModeUiState.stylePreset = preset
        }
    )
    val simpleModeStyle: StateFlow<String> = _simpleModeStyle.asStateFlow()

    private val _simpleHideMascot = MutableStateFlow(
        prefs.getBoolean("saved_simple_hide_mascot_v2", false)
    )
    val simpleHideMascot: StateFlow<Boolean> = _simpleHideMascot.asStateFlow()

    private val _simpleHideHistory = MutableStateFlow(
        prefs.getBoolean("saved_simple_hide_history_v1", false).also { hide ->
            com.example.ui.components.SimpleModeUiState.hideHistory = hide
        }
    )
    val simpleHideHistory: StateFlow<Boolean> = _simpleHideHistory.asStateFlow()

    private val _simpleCompactRows = MutableStateFlow(
        prefs.getBoolean("saved_simple_compact_rows_v1", true).also { compact ->
            com.example.ui.components.SimpleModeUiState.compactRows = compact
        }
    )
    val simpleCompactRows: StateFlow<Boolean> = _simpleCompactRows.asStateFlow()

    fun setSimpleModeEnabled(enabled: Boolean) {
        _simpleModeEnabled.value = enabled
        com.example.ui.components.SimpleModeUiState.isEnabled = enabled
        prefs.edit().putBoolean("saved_simple_mode_enabled_v1", enabled).apply()
    }

    fun toggleSimpleMode() {
        setSimpleModeEnabled(!_simpleModeEnabled.value)
    }

    fun setSimpleModeStyle(stylePreset: String) {
        val normalized = normalizeSimplePreset(stylePreset)
        _simpleModeStyle.value = normalized
        com.example.ui.components.SimpleModeUiState.stylePreset = normalized
        prefs.edit().putString("saved_simple_mode_style_v1", normalized).apply()
        if (!_simpleModeEnabled.value) {
            setSimpleModeEnabled(true)
        }
    }

    fun setSimpleHideMascot(hide: Boolean) {
        _simpleHideMascot.value = hide
        prefs.edit().putBoolean("saved_simple_hide_mascot_v2", hide).apply()
    }

    fun setSimpleHideHistory(hide: Boolean) {
        _simpleHideHistory.value = hide
        com.example.ui.components.SimpleModeUiState.hideHistory = hide
        prefs.edit().putBoolean("saved_simple_hide_history_v1", hide).apply()
    }

    fun setSimpleCompactRows(compact: Boolean) {
        _simpleCompactRows.value = compact
        com.example.ui.components.SimpleModeUiState.compactRows = compact
        prefs.edit().putBoolean("saved_simple_compact_rows_v1", compact).apply()
    }

    // --- Theme, Scenic Picture Backdrop & 15+ 3D Animated Music Player Themes ---
    private val _activeTheme = MutableStateFlow(
        prefs.getString("saved_app_theme", "Hybrid Emerald") ?: "Hybrid Emerald"
    )
    val activeTheme: StateFlow<String> = _activeTheme.asStateFlow()

    private val _scenicBackdropPreset = MutableStateFlow(
        prefs.getString("saved_scenic_backdrop_preset", "Cyber Aurora Sky") ?: "Cyber Aurora Sky"
    )
    val scenicBackdropPreset: StateFlow<String> = _scenicBackdropPreset.asStateFlow()

    fun selectScenicBackdropPreset(presetName: String) {
        _scenicBackdropPreset.value = presetName
        prefs.edit().putString("saved_scenic_backdrop_preset", presetName).apply()
    }

    private val _active3DMusicTheme = MutableStateFlow(
        prefs.getString("saved_3d_music_theme", Music3DThemeEngine.THEMES_3D.first().name)
            ?: Music3DThemeEngine.THEMES_3D.first().name
    )
    val active3DMusicTheme: StateFlow<String> = _active3DMusicTheme.asStateFlow()

    private val _customWallpaperUri = MutableStateFlow<String?>(
        prefs.getString("saved_custom_wallpaper_path", null)
    )
    val customWallpaperUri: StateFlow<String?> = _customWallpaperUri.asStateFlow()

    private val _selectedLanguage = MutableStateFlow(
        (prefs.getString(
            "saved_app_language_v3",
            "🌐 System Default (Auto)"
        ) ?: "🌐 System Default (Auto)").also { savedLang ->
            com.example.ui.i18n.WorldLanguageEngine.activeLanguageState = savedLang
        }
    )
    val selectedLanguage: StateFlow<String> = _selectedLanguage.asStateFlow()

    private val _oneHandMode = MutableStateFlow(false)
    val oneHandMode: StateFlow<Boolean> = _oneHandMode.asStateFlow()

    // --- 3D Companion Mascot (3D Fluffy Cassette Puppies & Teddy Bears + Studio Lion/Bunny/Penguins) ---
    private val _companionEnabled = MutableStateFlow(
        prefs.getBoolean("saved_companion_enabled_v3", true)
    )
    val companionEnabled: StateFlow<Boolean> = _companionEnabled.asStateFlow()

    private val _companionBreed = MutableStateFlow(
        prefs.getString("saved_companion_breed_v3", "Golden Lion DJ 🦁") ?: "Golden Lion DJ 🦁"
    )
    val companionBreed: StateFlow<String> = _companionBreed.asStateFlow()

    private val _companionSizeDp = MutableStateFlow(
        prefs.getInt("saved_companion_size_dp_v4", 152)
    )
    val companionSizeDp: StateFlow<Int> = _companionSizeDp.asStateFlow()

    private val _penguinsOnlyMode = MutableStateFlow(
        prefs.getBoolean("companion_penguins_only_mode_v3", false)
    )
    val penguinsOnlyMode: StateFlow<Boolean> = _penguinsOnlyMode.asStateFlow()

    private val _companionDanceMode = MutableStateFlow(
        prefs.getString("saved_companion_dance_mode_v1", "AUTO_MIX") ?: "AUTO_MIX"
    )
    val companionDanceMode: StateFlow<String> = _companionDanceMode.asStateFlow()

    private val _companionAuraEffect = MutableStateFlow(
        prefs.getString("saved_companion_aura_effect_v1", "NEON_DJ") ?: "NEON_DJ"
    )
    val companionAuraEffect: StateFlow<String> = _companionAuraEffect.asStateFlow()

    private val _companionAutoWalk = MutableStateFlow(
        prefs.getBoolean("saved_companion_auto_walk_v1", true)
    )
    val companionAutoWalk: StateFlow<Boolean> = _companionAutoWalk.asStateFlow()

    private val _companionAnimSpeed = MutableStateFlow(
        prefs.getFloat("saved_companion_anim_speed_v1", 1.15f)
    )
    val companionAnimSpeed: StateFlow<Float> = _companionAnimSpeed.asStateFlow()

    // --- Engine Switches ---
    private val _hybrid8kDecoder = MutableStateFlow(true)
    val hybrid8kDecoder: StateFlow<Boolean> = _hybrid8kDecoder.asStateFlow()

    private val _hdrCcBadges = MutableStateFlow(true)
    val hdrCcBadges: StateFlow<Boolean> = _hdrCcBadges.asStateFlow()

    // --- Smart Search Recent History (100% Real User Searches, Zero Dummy Data) ---
    private val _recentSearches = MutableStateFlow<List<String>>(
        prefs.getString("real_recent_searches", "")
            ?.split("|")
            ?.filter { it.isNotBlank() }
            ?: emptyList()
    )
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    // --- 7-Layer Security Fortress & Dual-PIN Private Vault ---
    private val _vaultPinSet = MutableStateFlow(false)
    val vaultPinSet: StateFlow<Boolean> = _vaultPinSet.asStateFlow()

    private val _vaultUnlocked = MutableStateFlow(false)
    val vaultUnlocked: StateFlow<Boolean> = _vaultUnlocked.asStateFlow()

    private val _isDecoyVault = MutableStateFlow(false)
    val isDecoyVault: StateFlow<Boolean> = _isDecoyVault.asStateFlow()

    private val _globalFlagSecure = MutableStateFlow(
        prefs.getBoolean("security_global_flag_secure", false)
    )
    val globalFlagSecure: StateFlow<Boolean> = _globalFlagSecure.asStateFlow()

    private val _autoLockOnMinimize = MutableStateFlow(
        prefs.getBoolean("security_auto_lock_minimize", true)
    )
    val autoLockOnMinimize: StateFlow<Boolean> = _autoLockOnMinimize.asStateFlow()

    private val _panicShakeVaultLock = MutableStateFlow(
        prefs.getBoolean("security_panic_shake_lock", true)
    )
    val panicShakeVaultLock: StateFlow<Boolean> = _panicShakeVaultLock.asStateFlow()

    private val _intruderLogs = MutableStateFlow(
        SecurityDefenseEngine.getIntruderLogs(application)
    )
    val intruderLogs: StateFlow<List<IntruderLogEntry>> = _intruderLogs.asStateFlow()

    private val _vaultLockoutSeconds = MutableStateFlow(
        SecurityDefenseEngine.getLockoutRemainingSeconds(application)
    )
    val vaultLockoutSeconds: StateFlow<Int> = _vaultLockoutSeconds.asStateFlow()

    private val _vaultRecoveryQuestion = MutableStateFlow(
        prefs.getString("vault_recovery_question_v1", "") ?: ""
    )
    val vaultRecoveryQuestion: StateFlow<String> = _vaultRecoveryQuestion.asStateFlow()

    private val _vaultLockType = MutableStateFlow(VaultSecurityPrefs.getLockType(application))
    val vaultLockType: StateFlow<VaultLockType> = _vaultLockType.asStateFlow()

    private val _vaultBiometricEnabled = MutableStateFlow(VaultSecurityPrefs.isBiometricEnabled(application))
    val vaultBiometricEnabled: StateFlow<Boolean> = _vaultBiometricEnabled.asStateFlow()

    private val _vaultAutoLockTimeout = MutableStateFlow(VaultSecurityPrefs.getAutoLockTimeout(application))
    val vaultAutoLockTimeout: StateFlow<VaultAutoLockTimeout> = _vaultAutoLockTimeout.asStateFlow()

    private val _vaultStealthCalcEnabled = MutableStateFlow(VaultSecurityPrefs.isStealthCalculatorEnabled(application))
    val vaultStealthCalcEnabled: StateFlow<Boolean> = _vaultStealthCalcEnabled.asStateFlow()

    private val _vaultFlipToLockEnabled = MutableStateFlow(VaultSecurityPrefs.isFlipToLockEnabled(application))
    val vaultFlipToLockEnabled: StateFlow<Boolean> = _vaultFlipToLockEnabled.asStateFlow()

    private val _vaultIntruderSelfieEnabled = MutableStateFlow(VaultSecurityPrefs.isIntruderSelfieEnabled(application))
    val vaultIntruderSelfieEnabled: StateFlow<Boolean> = _vaultIntruderSelfieEnabled.asStateFlow()

    private val _vaultCustomFolders = MutableStateFlow(
        runCatching { VaultCryptoStorageEngine.getCustomVaultFolders(application) }
            .getOrDefault(listOf(VaultCryptoStorageEngine.DEFAULT_VAULT_FOLDER))
    )
    val vaultCustomFolders: StateFlow<List<String>> = _vaultCustomFolders.asStateFlow()

    private val _isVaultAudioSession = MutableStateFlow(false)
    val isVaultAudioSession: StateFlow<Boolean> = _isVaultAudioSession.asStateFlow()

    private val _vaultPendingDeleteIntent = MutableStateFlow<android.app.PendingIntent?>(null)
    val vaultPendingDeleteIntent: StateFlow<android.app.PendingIntent?> = _vaultPendingDeleteIntent.asStateFlow()

    private val _vaultIntruderCaptureNonce = MutableStateFlow(0L)
    val vaultIntruderCaptureNonce: StateFlow<Long> = _vaultIntruderCaptureNonce.asStateFlow()

    @Volatile
    private var backgroundedAtElapsedMs: Long = 0L
    @Volatile
    private var sawNotFaceDownBeforeFlip: Boolean = false
    @Volatile
    private var faceDownConsecutiveCount: Int = 0

    private fun isVaultTrackedItem(item: MediaItem?): Boolean {
        if (item == null) return false
        return VaultCryptoStorageEngine.isVaultUri(item.path) ||
            item.id in _privateVaultIds.value ||
            item.albumName.startsWith("vault:")
    }

    private fun refreshVaultManifestSnapshot() {
        val ctx = getApplication<Application>()
        _vaultManifestItems.value = VaultCryptoStorageEngine.getVaultMediaItems(ctx)
        _vaultTrashItems.value = VaultCryptoStorageEngine.getVaultTrashItems(ctx)
        _vaultCustomFolders.value = VaultCryptoStorageEngine.getCustomVaultFolders(ctx)
    }

    fun consumeVaultPendingDeleteIntent() {
        _vaultPendingDeleteIntent.value = null
    }

    // --- 13 Live Notification Widget Styles & Customizable A-to-Z Action Slots ---
    private val _notificationStyleId = MutableStateFlow(
        NotificationStyleStudio.getSavedStyle(application).id
    )
    val notificationStyleId: StateFlow<String> = _notificationStyleId.asStateFlow()

    private val _notificationLeftSlot = MutableStateFlow(
        NotificationStyleStudio.getSavedLeftSlot(application)
    )
    val notificationLeftSlot: StateFlow<com.example.helpers.NotificationSlotAction> =
        _notificationLeftSlot.asStateFlow()

    private val _notificationRightSlot = MutableStateFlow(
        NotificationStyleStudio.getSavedRightSlot(application)
    )
    val notificationRightSlot: StateFlow<com.example.helpers.NotificationSlotAction> =
        _notificationRightSlot.asStateFlow()

    private val _notificationCompact10sSeek = MutableStateFlow(
        NotificationStyleStudio.isCompact10sSeekEnabled(application)
    )
    val notificationCompact10sSeek: StateFlow<Boolean> =
        _notificationCompact10sSeek.asStateFlow()

    @Volatile
    private var activeGuestSyncToken: String = ""

    private fun pushLiveNotificationOrPreview() {
        val current = _nowPlaying.value
        if (current != null) {
            syncMediaNotification()
        } else {
            val resolved = NotificationStyleStudio.getSavedStyle(getApplication())
            val sampleTrack = _musicItems.value.firstOrNull()
            MediaNotificationHelper.setPersistentAudioDelegate(this)
            MediaNotificationHelper.setControlDelegate(this)
            MediaNotificationHelper.showOrUpdateNotification(
                context = getApplication(),
                title = sampleTrack?.cleanTitle ?: "Hybrid Player • ${resolved.titleEn}",
                subtitle = sampleTrack?.artist?.ifBlank { "Hybrid Audio Engine" } ?: "Tap Play to Start Music",
                mediaPath = sampleTrack?.path.orEmpty(),
                isVideo = false,
                isPlaying = false,
                positionMs = 45_000L,
                durationMs = sampleTrack?.duration?.takeIf { it > 0L } ?: 215_000L,
                playbackSpeed = _playbackSpeed.value,
                isShuffle = _isShuffleMode.value,
                repeatMode = _repeatMode.value,
                isFavorite = sampleTrack?.let { t -> favoriteItems.value.any { it.id == t.id } } == true,
                contentIntentActivity = com.example.MainActivity::class.java
            )
        }
    }

    fun selectNotificationStyle(styleId: String, pushLivePreview: Boolean = true) {
        val resolved = NotificationStyleStudio.saveStyle(getApplication(), styleId)
        _notificationStyleId.value = resolved.id
        if (!pushLivePreview) return
        pushLiveNotificationOrPreview()
    }

    fun setNotificationLeftSlot(
        action: com.example.helpers.NotificationSlotAction,
        pushLivePreview: Boolean = true
    ) {
        val saved = NotificationStyleStudio.saveLeftSlot(getApplication(), action)
        _notificationLeftSlot.value = saved
        if (pushLivePreview) pushLiveNotificationOrPreview()
    }

    fun setNotificationRightSlot(
        action: com.example.helpers.NotificationSlotAction,
        pushLivePreview: Boolean = true
    ) {
        val saved = NotificationStyleStudio.saveRightSlot(getApplication(), action)
        _notificationRightSlot.value = saved
        if (pushLivePreview) pushLiveNotificationOrPreview()
    }

    fun setNotificationCompact10sSeek(enabled: Boolean, pushLivePreview: Boolean = true) {
        NotificationStyleStudio.setCompact10sSeekEnabled(getApplication(), enabled)
        _notificationCompact10sSeek.value = enabled
        if (pushLivePreview) pushLiveNotificationOrPreview()
    }

    fun applyNotificationSlotPreset(
        left: com.example.helpers.NotificationSlotAction,
        right: com.example.helpers.NotificationSlotAction,
        compact10s: Boolean,
        pushLivePreview: Boolean = true
    ) {
        NotificationStyleStudio.saveLeftSlot(getApplication(), left)
        NotificationStyleStudio.saveRightSlot(getApplication(), right)
        NotificationStyleStudio.setCompact10sSeekEnabled(getApplication(), compact10s)
        _notificationLeftSlot.value = left
        _notificationRightSlot.value = right
        _notificationCompact10sSeek.value = compact10s
        if (pushLivePreview) pushLiveNotificationOrPreview()
    }

    private fun handleRemoteGuestSyncState(state: RemoteSyncTrackState) {
        viewModelScope.launch(Dispatchers.Main) {
            if (HybridSyncMusicEngine.role.value != SyncPartyRole.GUEST) return@launch
            if (state.streamUrlOrLocalPath.isBlank()) return@launch
            val sameTrack = activeGuestSyncToken == state.streamToken && _nowPlaying.value?.path == state.streamUrlOrLocalPath
            if (!sameTrack) {
                activeGuestSyncToken = state.streamToken
                HybridSyncMusicEngine.reportGuestMeasuredDriftMs(0L)
                val syncedItem = MediaItem(
                    id = "sync_${state.trackId}_${state.streamToken}",
                    title = state.title,
                    artist = "Sync Party • ${state.artist}",
                    duration = state.durationMs,
                    size = 0L,
                    path = state.streamUrlOrLocalPath,
                    isVideo = false,
                    folderName = "Sync Music Party",
                    format = "SYNC"
                )
                playMusic(
                    item = syncedItem,
                    recordHistory = false,
                    initialSeekMs = state.positionMs,
                    initialSpeed = state.speed
                )
                if (!state.isPlaying) {
                    delay(350L)
                    pauseMusicInternal(abandonFocus = false)
                }
            } else {
                // Mirror Play/Pause state and run smooth proportional PLL micro-sync
                if (state.isPlaying && !_isPlaying.value) {
                    resumeMusicInternal()
                } else if (!state.isPlaying && _isPlaying.value) {
                    pauseMusicInternal(abandonFocus = false)
                }
                val isGuestEngineReady = isMediaPlayerPrepared || (bgExoPlayer != null && bgExoPlayer?.playbackState == androidx.media3.common.Player.STATE_READY)
                val liveLocalPos = try {
                    mediaPlayer?.takeIf { isMediaPlayerPrepared }?.currentPosition?.toLong()
                        ?: bgExoPlayer?.currentPosition
                        ?: _playbackPosition.value
                } catch (_: Exception) {
                    _playbackPosition.value
                }
                val driftSigned = state.positionMs - liveLocalPos
                val absDrift = abs(driftSigned)
                HybridSyncMusicEngine.reportGuestMeasuredDriftMs(driftSigned)
                if (isGuestEngineReady) {
                    when {
                        state.forceHardSync || absDrift > 180L -> {
                            seekTo(state.positionMs)
                            applySpeedAndPitch(tempSpeedMultiplier = 1.0f, forceApply = true)
                        }
                        absDrift in 14L..180L && state.isPlaying -> {
                            val ratio = ((absDrift - 14f) / 166f).coerceIn(0f, 1f)
                            val delta = 0.008f + (ratio * 0.030f) // Smooth 0.8%..3.8% proportional PLL nudge
                            val nudge = if (driftSigned > 0L) 1.0f + delta else 1.0f - delta
                            applySpeedAndPitch(tempSpeedMultiplier = nudge)
                        }
                        absDrift < 12L -> {
                            applySpeedAndPitch(tempSpeedMultiplier = 1.0f)
                        }
                    }
                }
            }
        }
    }

    // Visualizer spectrum & live beat energy (0..1)
    private val _visualizerFrequencies = MutableStateFlow(List(16) { 0.1f })
    val visualizerFrequencies: StateFlow<List<Float>> = _visualizerFrequencies.asStateFlow()

    private val _beatEnergy = MutableStateFlow(0.45f)
    val beatEnergy: StateFlow<Float> = _beatEnergy.asStateFlow()

    // Explicit 3D companion mascot playback-reactive state machine
    private val mascotStateMachine = MascotCompanionStateMachine()
    val mascotState: StateFlow<MascotStateSnapshot> = mascotStateMachine.state

    fun dispatchMascotPlaybackEvent(event: MascotPlaybackEvent) {
        mascotStateMachine.dispatch(event)
    }

    fun reportPlaybackBuffering(isBuffering: Boolean, isPlayingAfter: Boolean = _isPlaying.value) {
        if (isBuffering) {
            mascotStateMachine.dispatch(MascotPlaybackEvent.BufferingStarted)
        } else {
            mascotStateMachine.dispatch(MascotPlaybackEvent.BufferingEnded(isPlaying = isPlayingAfter))
        }
    }

    fun reportPlaybackError(reason: String = "") {
        mascotStateMachine.dispatch(MascotPlaybackEvent.PlaybackError(reason))
    }

    private val mediaStoreObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            mediaObserverDebounceJob?.cancel()
            mediaObserverDebounceJob = viewModelScope.launch {
                delay(450L)
                loadMedia()
            }
        }
    }

    init {
        MediaNotificationHelper.setPersistentAudioDelegate(this)
        MediaNotificationHelper.setControlDelegate(this)
        HybridSyncMusicEngine.setGuestPlaybackListener(object : HybridSyncMusicEngine.GuestPlaybackListener {
            override fun onRemoteSyncState(state: RemoteSyncTrackState) {
                handleRemoteGuestSyncState(state)
            }

            override fun onDisconnectedFromHost(reason: String) {
                activeGuestSyncToken = ""
                viewModelScope.launch(Dispatchers.Main) {
                    applyChannelVolumeMultiplier(1.0f)
                }
            }

            override fun onSpeakerChannelChanged(channel: SyncSpeakerChannel) {
                viewModelScope.launch(Dispatchers.Main) {
                    applyChannelVolumeMultiplier(1.0f)
                }
            }

            override fun onManualOffsetAdjusted(deltaMs: Int) {
                viewModelScope.launch(Dispatchers.Main) {
                    if (HybridSyncMusicEngine.role.value != SyncPartyRole.GUEST) return@launch
                    val liveLocalPos = try {
                        mediaPlayer?.takeIf { isMediaPlayerPrepared }?.currentPosition?.toLong()
                            ?: bgExoPlayer?.currentPosition
                            ?: _playbackPosition.value
                    } catch (_: Exception) {
                        _playbackPosition.value
                    }
                    seekTo((liveLocalPos + deltaMs).coerceAtLeast(0L))
                }
            }
        })
        registerBecomingNoisyReceiver()
        checkVaultPinStatus()
        updateShakeSensorRegistration()
        viewModelScope.launch {
            combine(
                _isPlaying,
                _nowPlaying,
                _doubleShakeEnabled,
                _vaultUnlocked,
                _panicShakeVaultLock
            ) { _, _, _, _, _ -> Unit }
                .collect {
                    updateShakeSensorRegistration()
                }
        }
        viewModelScope.launch {
            _vaultFlipToLockEnabled.collect {
                updateShakeSensorRegistration()
            }
        }
        registerMediaStoreObserver()
        if (_vaultLockoutSeconds.value > 0) {
            startVaultLockoutCountdown()
        }
        // Keep Private Vault IDs synced reactively from Room + Encrypted Manifest while preserving in-flight optimistic locks
        viewModelScope.launch {
            repository.getPrivateIdsFlow()
                .catch { emit(emptySet()) }
                .collect { dbPrivateIds ->
                    val merged = dbPrivateIds.toMutableSet()
                    VaultCryptoStorageEngine.getManifestEntries(getApplication()).forEach { merged.add(it.id) }
                    pendingVaultLocks.forEach { (id, shouldLock) ->
                        if (shouldLock) merged.add(id) else merged.remove(id)
                    }
                    if (merged != _privateVaultIds.value) {
                        _privateVaultIds.value = merged
                        recomputeFilteredMediaLists()
                    }
                }
        }
        // Cold-start optimization: hydrate private IDs, encrypted vault manifest, instant snapshot cache, SAF flags off Main Thread
        viewModelScope.launch(Dispatchers.IO) {
            try {
                refreshVaultManifestSnapshot()
                val privSnap = repository.getPrivateIdsSnapshot().toMutableSet()
                VaultCryptoStorageEngine.getManifestEntries(getApplication()).forEach { privSnap.add(it.id) }
                pendingVaultLocks.forEach { (id, shouldLock) ->
                    if (shouldLock) privSnap.add(id) else privSnap.remove(id)
                }
                _privateVaultIds.value = privSnap
                val instantVideos = repository.getInstantMedia(isVideo = true).distinctBy { it.id }
                val instantMusic = repository.getInstantMedia(isVideo = false).distinctBy { it.id }
                if (instantVideos.isNotEmpty() && _rawVideoItems.value.isEmpty()) {
                    _rawVideoItems.value = instantVideos
                }
                if (instantMusic.isNotEmpty() && _rawMusicItems.value.isEmpty()) {
                    _rawMusicItems.value = instantMusic
                }
                if (_rawAllMediaItems.value.isEmpty() && (instantVideos.isNotEmpty() || instantMusic.isNotEmpty())) {
                    _rawAllMediaItems.value = (instantVideos + instantMusic).distinctBy { it.id }
                }
                withContext(Dispatchers.Main) {
                    recomputeFilteredMediaLists()
                    restoreLastPlayedMusicSessionIfIdle(_musicItems.value.ifEmpty { _allMediaItems.value })
                }
            } catch (_: Throwable) {
            }
            val savedWall = _customWallpaperUri.value
            if (savedWall != null && savedWall.startsWith("/") && !File(savedWall).exists()) {
                _customWallpaperUri.value = null
            }
            val firstTrack = _musicItems.value.firstOrNull()
            if (firstTrack != null) {
                val loaded = SyncedLyricsEngine.loadLyricsForTrack(getApplication(), firstTrack)
                _syncedLyrics.value = loaded
            }
            withContext(Dispatchers.Main) {
                loadMedia()
            }
        }
    }

    private fun registerBecomingNoisyReceiver() {
        if (isNoisyReceiverRegistered) return
        try {
            ContextCompat.registerReceiver(
                getApplication(),
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isNoisyReceiverRegistered = true
        } catch (_: Throwable) {
        }
    }

    private fun registerMediaStoreObserver() {
        try {
            val resolver = getApplication<Application>().contentResolver
            resolver.registerContentObserver(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                true,
                mediaStoreObserver
            )
            resolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                true,
                mediaStoreObserver
            )
        } catch (_: Throwable) {
        }
    }

    fun importPickedMedia(uris: List<Uri>, isVideo: Boolean) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            DeepMediaScanner.addPickedMediaUris(getApplication(), uris, isVideo)
            loadMedia()
            Toast.makeText(
                getApplication(),
                "Added ${uris.size} real ${if (isVideo) "video(s)" else "audio track(s)"} to library",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun readCurrentSystemVolumePercent(): Int {
        val am = audioManager ?: return 75
        return try {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(0)
            ((cur.toFloat() / max.toFloat()) * 100f).toInt().coerceIn(0, 100)
        } catch (_: Throwable) {
            75
        }
    }

    fun syncSystemAudioVolumeFromHardware(): Int {
        val sysPct = readCurrentSystemVolumePercent()
        if (!_is200BoostEnabled.value || sysPct < 100) {
            _audioVolumePercent.value = sysPct
        }
        return _audioVolumePercent.value
    }

    fun setAudioVolumeWithBoost(newPercent: Int) {
        val clamped = newPercent.coerceIn(0, 200)
        _audioVolumePercent.value = clamped
        try {
            val am = audioManager
            if (am != null) {
                val maxSys = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val targetSys = ((clamped.coerceAtMost(100) / 100f) * maxSys).toInt()
                am.setStreamVolume(AudioManager.STREAM_MUSIC, targetSys, 0)
            }
        } catch (_: Throwable) {
        }
        if (clamped > 100) {
            _is200BoostEnabled.value = true
            applyLoudnessBoostCustomGain((clamped - 100) * 18)
        } else {
            _is200BoostEnabled.value = false
            applyLoudnessBoostCustomGain(0)
        }
    }

    // --- Hardware Multi-IMU Shake Registration & Monotonic Timestamp Alignment ---
    private var isShakeSensorRegistered = false
    private var registeredSensorDelay: Int = -1
    @Volatile
    private var isAppInBackground = false
    @Volatile
    private var isPocketProximityNear = false
    @Volatile
    private var linearAccelSampleCount = 0
    @Volatile
    private var lastLinearAccelEventElapsedMs = 0L
    private var accelClockOffsetMs = Long.MIN_VALUE
    private var linearClockOffsetMs = Long.MIN_VALUE
    private var gyroClockOffsetMs = Long.MIN_VALUE

    private fun resetSensorClockAnchors() {
        isPocketProximityNear = false
        linearAccelSampleCount = 0
        lastLinearAccelEventElapsedMs = 0L
        accelClockOffsetMs = Long.MIN_VALUE
        linearClockOffsetMs = Long.MIN_VALUE
        gyroClockOffsetMs = Long.MIN_VALUE
    }

    private inline fun resolveMonotonicSensorMs(
        eventTimestampNs: Long,
        currentOffset: Long,
        saveOffset: (Long) -> Unit
    ): Long {
        val elapsedNow = SystemClock.elapsedRealtime()
        if (eventTimestampNs <= 0L) return elapsedNow
        val hwMs = eventTimestampNs / 1_000_000L
        val offset = if (currentOffset == Long.MIN_VALUE) {
            val anchored = elapsedNow - hwMs
            saveOffset(anchored)
            anchored
        } else {
            currentOffset
        }
        return offset + hwMs
    }

    val ultraBatterySaverEnabled: StateFlow<Boolean> =
        com.example.helpers.HybridPerformanceGuard.ultraBatterySaverEnabled

    fun setUltraBatterySaverEnabled(enabled: Boolean) {
        val app = getApplication<Application>()
        com.example.helpers.HybridPerformanceGuard.setUltraBatterySaverEnabled(app, enabled)
        com.example.ui.components.AlbumArtBitmapCache.configureForDevice(app)
        updateShakeSensorRegistration()
        syncVisualizerPowerState()
    }

    private fun syncVisualizerPowerState() {
        val shouldRunVisualizer = !isAppInBackground &&
            !_isForegroundVideoActive.value &&
            (_visualizer3DEnabled.value || _companionEnabled.value) &&
            _isPlaying.value
        try {
            if (!shouldRunVisualizer) {
                audioVisualizer?.enabled = false
            } else if (audioVisualizer != null) {
                audioVisualizer?.enabled = true
            } else {
                activeAudioSessionId()?.let { attachAudioVisualizer(it) }
            }
        } catch (_: Exception) {
        }
    }

    private fun updateShakeSensorRegistration() {
        val vaultShakeNeeded = _vaultUnlocked.value && _panicShakeVaultLock.value && !isAppInBackground
        val vaultFlipNeeded = _vaultUnlocked.value && _vaultFlipToLockEnabled.value && !isAppInBackground
        val vaultSensorsNeeded = vaultShakeNeeded || vaultFlipNeeded
        val musicShakeNeeded = _doubleShakeEnabled.value &&
            !_isForegroundVideoActive.value &&
            (!isAppInBackground || _isPlaying.value)
        val shouldListen = vaultSensorsNeeded || musicShakeNeeded
        // Keep responsive 50Hz GAME polling even when screen is off during active music playback
        val desiredDelay = if (!isAppInBackground || _isPlaying.value || vaultSensorsNeeded) {
            SensorManager.SENSOR_DELAY_GAME
        } else {
            SensorManager.SENSOR_DELAY_UI
        }
        try {
            if (shouldListen && hasAccelerometerHardware) {
                if (!isShakeSensorRegistered || registeredSensorDelay != desiredDelay) {
                    if (isShakeSensorRegistered) {
                        sensorManager?.unregisterListener(this)
                    }
                    shakeDetectorEngine.reset()
                    resetSensorClockAnchors()
                    linearAccelerometer?.let { sensorManager?.registerListener(this, it, desiredDelay, 0) }
                    accelerometer?.let { sensorManager?.registerListener(this, it, desiredDelay, 0) }
                    gyroscope?.let { sensorManager?.registerListener(this, it, desiredDelay, 0) }
                    proximitySensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, 0) }
                    isShakeSensorRegistered = true
                    registeredSensorDelay = desiredDelay
                }
            } else if (!shouldListen && isShakeSensorRegistered) {
                sensorManager?.unregisterListener(this)
                isShakeSensorRegistered = false
                registeredSensorDelay = -1
                shakeDetectorEngine.reset()
                resetSensorClockAnchors()
            }
        } catch (_: Exception) {
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val sensorType = event?.sensor?.type ?: return
        if (sensorType == Sensor.TYPE_PROXIMITY) {
            val maxNearThreshold = (proximitySensor?.maximumRange ?: 5.0f).coerceAtMost(3.5f)
            isPocketProximityNear = event.values.isNotEmpty() && event.values[0] < maxNearThreshold
            return
        }

        val vaultUnlockedNow = _vaultUnlocked.value
        val vaultPanicActive = vaultUnlockedNow && _panicShakeVaultLock.value
        val vaultFlipActive = vaultUnlockedNow && _vaultFlipToLockEnabled.value
        val musicShakeActive = _doubleShakeEnabled.value && !_isForegroundVideoActive.value && _nowPlaying.value != null
        if (!vaultPanicActive && !vaultFlipActive && !musicShakeActive) return

        // Face-Down Flip-to-Lock uses raw gravity Z axis from TYPE_ACCELEROMETER
        if (sensorType == Sensor.TYPE_ACCELEROMETER && vaultFlipActive && event.values.size >= 3) {
            val zAxis = event.values[2]
            if (zAxis > -3.5f) {
                sawNotFaceDownBeforeFlip = true
                faceDownConsecutiveCount = 0
            } else if (sawNotFaceDownBeforeFlip && zAxis < -8.2f) {
                faceDownConsecutiveCount++
                if (faceDownConsecutiveCount >= 6) {
                    faceDownConsecutiveCount = 0
                    sawNotFaceDownBeforeFlip = false
                    triggerDoubleShakeVibration(isSingleTick = false)
                    lockVault()
                    Toast.makeText(
                        getApplication(),
                        "📱 Flip-to-Lock: Privacy Vault Secured!",
                        Toast.LENGTH_SHORT
                    ).show()
                    return
                }
            }
        }

        if (!vaultPanicActive && !musicShakeActive) return

        val pocketProtected = isPocketProximityNear
        val outcome = when (sensorType) {
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (linearAccelSampleCount < 10) linearAccelSampleCount++
                lastLinearAccelEventElapsedMs = SystemClock.elapsedRealtime()
                val nowMs = resolveMonotonicSensorMs(event.timestamp, linearClockOffsetMs) { linearClockOffsetMs = it }
                shakeDetectorEngine.processLinearAccelSample(
                    lx = event.values[0],
                    ly = event.values[1],
                    lz = event.values[2],
                    timestampMs = nowMs,
                    sensitivity = _shakeSensitivity.value,
                    doubleShakeEnabled = musicShakeActive,
                    vaultPanicActive = vaultPanicActive,
                    isPocketProtected = pocketProtected
                )
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val hardwareLinearHealthy = linearAccelerometer != null &&
                    linearAccelSampleCount >= 3 &&
                    (SystemClock.elapsedRealtime() - lastLinearAccelEventElapsedMs) < 600L
                if (hardwareLinearHealthy) return
                val nowMs = resolveMonotonicSensorMs(event.timestamp, accelClockOffsetMs) { accelClockOffsetMs = it }
                shakeDetectorEngine.processSample(
                    rawX = event.values[0],
                    rawY = event.values[1],
                    rawZ = event.values[2],
                    timestampMs = nowMs,
                    sensitivity = _shakeSensitivity.value,
                    doubleShakeEnabled = musicShakeActive,
                    vaultPanicActive = vaultPanicActive,
                    isPocketProtected = pocketProtected
                )
            }
            Sensor.TYPE_GYROSCOPE -> {
                val nowMs = resolveMonotonicSensorMs(event.timestamp, gyroClockOffsetMs) { gyroClockOffsetMs = it }
                shakeDetectorEngine.processGyroSample(
                    gyroX = event.values[0],
                    gyroY = event.values[1],
                    gyroZ = event.values[2],
                    timestampMs = nowMs,
                    sensitivity = _shakeSensitivity.value,
                    doubleShakeEnabled = musicShakeActive,
                    vaultPanicActive = vaultPanicActive,
                    isPocketProtected = pocketProtected
                )
            }
            else -> return
        }

        handleShakeDetectionEvent(outcome)
    }

    private fun handleShakeDetectionEvent(outcome: ShakeDetectionEvent) {
        when (outcome) {
            ShakeDetectionEvent.PANIC_SHAKE_LOCK -> {
                triggerDoubleShakeVibration(isSingleTick = false)
                lockVault()
                Toast.makeText(
                    getApplication(),
                    "🛡️ Panic Shake Triggered: Privacy Vault Locked!",
                    Toast.LENGTH_SHORT
                ).show()
            }
            ShakeDetectionEvent.FIRST_SHAKE_ARMED -> {
                triggerDoubleShakeVibration(isSingleTick = true)
            }
            ShakeDetectionEvent.DOUBLE_SHAKE_TRIGGERED -> {
                executeDoubleShakeNextSong()
            }
            ShakeDetectionEvent.NONE -> Unit
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    fun executeDoubleShakeNextSong() {
        triggerDoubleShakeVibration(isSingleTick = false)
        _mascotShakeSpinNonce.value = _mascotShakeSpinNonce.value + 1L
        val pool = getActiveAudioPool()
        val action = ShakeSkipAction.fromId(_shakeActionMode.value)
        val actionLabel = when (action) {
            ShakeSkipAction.PREVIOUS -> {
                playPrevious()
                "Previous"
            }
            ShakeSkipAction.SHUFFLE -> {
                if (pool.size > 1) shufflePlayMusic() else playNext(fromAutoCompletion = false)
                "Shuffle"
            }
            ShakeSkipAction.NEXT -> {
                playNext(fromAutoCompletion = false)
                "Next"
            }
        }
        val shakesCount = shakeDetectorEngine.requiredShakesForSensitivity(_shakeSensitivity.value)
        val trackTitle = _nowPlaying.value?.cleanTitle ?: "Track"
        Toast.makeText(
            getApplication(),
            "${shakesCount}x Shake ($actionLabel) -> $trackTitle",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun triggerDoubleShakeVibration(isSingleTick: Boolean = false) {
        try {
            val app = getApplication<Application>()
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    if (isSingleTick) {
                        vibrator.vibrate(VibrationEffect.createOneShot(25L, 140))
                    } else {
                        vibrator.vibrate(
                            VibrationEffect.createWaveform(longArrayOf(0L, 65L, 55L, 95L), intArrayOf(0, 220, 0, 255), -1)
                        )
                    }
                } else {
                    @Suppress("DEPRECATION")
                    if (isSingleTick) {
                        vibrator.vibrate(25L)
                    } else {
                        vibrator.vibrate(longArrayOf(0L, 65L, 55L, 95L), -1)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    fun toggleDoubleShakeEnabled() {
        setDoubleShakeEnabled(!_doubleShakeEnabled.value)
    }

    fun setDoubleShakeEnabled(enabled: Boolean) {
        _doubleShakeEnabled.value = enabled
        prefs.edit().putBoolean("permanent_double_shake_enabled_v2", enabled).apply()
        updateShakeSensorRegistration()
        if (enabled) {
            triggerDoubleShakeVibration(isSingleTick = false)
            if (!hasAccelerometerHardware) {
                Toast.makeText(
                    getApplication(),
                    "Accelerometer sensor unavailable on this device",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun setShakeSensitivity(level: String) {
        val normalized = ShakeDetectorEngine.normalizeSensitivity(level)
        _shakeSensitivity.value = normalized
        prefs.edit().putString("double_shake_sensitivity", normalized).apply()
        shakeDetectorEngine.reset()
        triggerDoubleShakeVibration(isSingleTick = true)
    }

    fun setShakeActionMode(modeId: String) {
        val resolved = ShakeSkipAction.fromId(modeId).id
        _shakeActionMode.value = resolved
        prefs.edit().putString("double_shake_action_mode", resolved).apply()
        triggerDoubleShakeVibration(isSingleTick = true)
    }

    fun setForegroundVideoActive(active: Boolean) {
        _isForegroundVideoActive.value = active
        updateShakeSensorRegistration()
        syncVisualizerPowerState()
        if (!active) {
            MediaNotificationHelper.setControlDelegate(this)
            if (_nowPlaying.value != null) {
                syncMediaNotification()
            }
        }
    }

    @Volatile
    private var isMediaScanInFlight = false
    @Volatile
    private var lastMediaScanMs = 0L

    fun loadMedia(forceRefresh: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!forceRefresh && (isMediaScanInFlight || (now - lastMediaScanMs < 1800L && _videoItems.value.isNotEmpty()))) {
            return
        }
        isMediaScanInFlight = true
        lastMediaScanMs = now
        refreshSafAccessFlags()
        viewModelScope.launch {
            try {
                // Stage 1: Emit fast MediaStore results (<80ms) so videos/songs appear immediately after permission grant
                val privSnap = repository.getPrivateIdsSnapshot().toMutableSet()
                pendingVaultLocks.forEach { (id, shouldLock) ->
                    if (shouldLock) privSnap.add(id) else privSnap.remove(id)
                }
                _privateVaultIds.value = privSnap
                val fastVideos = DeepMediaScanner.scanFastMediaStoreFirst(getApplication(), isVideo = true).distinctBy { it.id }
                val fastMusic = DeepMediaScanner.scanFastMediaStoreFirst(getApplication(), isVideo = false).distinctBy { it.id }
                if (fastVideos.isNotEmpty() || _rawVideoItems.value.isEmpty()) {
                    _rawVideoItems.value = fastVideos
                }
                if (fastMusic.isNotEmpty() || _rawMusicItems.value.isEmpty()) {
                    _rawMusicItems.value = fastMusic
                }
                _rawAllMediaItems.value = (_rawVideoItems.value + _rawMusicItems.value).distinctBy { it.id }
                recomputeFilteredMediaLists()
                restoreLastPlayedMusicSessionIfIdle(_musicItems.value.ifEmpty { _allMediaItems.value })
            } catch (_: Throwable) {
            }

            try {
                // Stage 2: Full deep directory + WhatsApp/Business Status (SAF + Direct) + Pending Downloads scan
                val statusVideos = DeepMediaScanner.scanWhatsAppStatusesNow(getApplication()).distinctBy { it.id }
                _rawWhatsAppStatusVideos.value = statusVideos

                val scannedVideos = repository.getAvailableMedia(isVideo = true)
                val mergedVideos = (scannedVideos + statusVideos)
                    .distinctBy { it.path }
                    .distinctBy { it.id }
                    .sortedWith(
                        compareByDescending<MediaItem> { it.isPartialDownload }
                            .thenByDescending { it.dateAdded }
                    )
                val music = repository.getAvailableMedia(isVideo = false).distinctBy { it.id }
                val combined = (mergedVideos + music).distinctBy { it.id }
                _rawVideoItems.value = mergedVideos
                _rawMusicItems.value = music
                _rawAllMediaItems.value = combined
                recomputeFilteredMediaLists()
                restoreLastPlayedMusicSessionIfIdle(_musicItems.value.ifEmpty { _allMediaItems.value })
                if (_syncedLyrics.value.isEmpty()) {
                    val track = _nowPlaying.value ?: _musicItems.value.firstOrNull()
                    if (track != null) {
                        _syncedLyrics.value = SyncedLyricsEngine.loadLyricsForTrack(getApplication(), track)
                    }
                }
                repository.syncMediaLibrary(combined)
            } catch (_: Throwable) {
            } finally {
                isMediaScanInFlight = false
                lastMediaScanMs = System.currentTimeMillis()
            }
        }
    }

    private fun restoreLastPlayedMusicSessionIfIdle(pool: List<MediaItem>) {
        if (_nowPlaying.value != null || pool.isEmpty()) return
        val savedId = prefs.getString("last_played_music_id", null) ?: return
        val match = pool.firstOrNull { it.id == savedId } ?: return
        val savedPos = prefs.getLong("last_played_music_pos_ms", 0L).coerceAtLeast(0L)
        _nowPlaying.value = match
        if (savedPos > 0L && (match.duration <= 0L || savedPos < match.duration - 1500L)) {
            _playbackPosition.value = savedPos
        }
    }

    /**
     * Synchronously recovers the active track from memory or persisted notification snapshot
     * so notification actions (Play/Pause/Next/Prev/Shuffle/Repeat) and notification body taps
     * succeed on the very first tap even after swiping the app from Recent Apps.
     */
    private fun ensurePoolsHydratedFromInstantSnapshotIfEmpty() {
        var didHydrate = false
        if (_rawMusicItems.value.isEmpty()) {
            val snapMusic = runCatching {
                DeepMediaScanner.getInstantSnapshot(getApplication(), isVideo = false)
            }.getOrDefault(emptyList())
            if (snapMusic.isNotEmpty()) {
                _rawMusicItems.value = snapMusic
                didHydrate = true
            }
        }
        if (_rawVideoItems.value.isEmpty()) {
            val snapVideos = runCatching {
                DeepMediaScanner.getInstantSnapshot(getApplication(), isVideo = true)
            }.getOrDefault(emptyList())
            if (snapVideos.isNotEmpty()) {
                _rawVideoItems.value = snapVideos
                didHydrate = true
            }
        }
        if (didHydrate) {
            _rawAllMediaItems.value = (_rawVideoItems.value + _rawMusicItems.value).distinctBy { it.id }
            recomputeFilteredMediaLists()
        }
    }

    fun restoreSnapshotTrackSynchronouslyIfNeeded(
        preferredPath: String? = null,
        preferredIsBgVideo: Boolean? = null
    ): MediaItem? {
        ensurePoolsHydratedFromInstantSnapshotIfEmpty()
        val current = _nowPlaying.value
        if (current != null && (preferredPath.isNullOrBlank() || current.path == preferredPath)) {
            return current
        }

        val combinedPool = (getActiveAudioPool() + _allMediaItems.value).distinctBy { it.id }
        if (!preferredPath.isNullOrBlank()) {
            val byPath = combinedPool.firstOrNull { it.path == preferredPath }
            if (byPath != null) {
                _nowPlaying.value = byPath
                return byPath
            }
        }

        val snap = MediaNotificationHelper.loadSnapshot(getApplication())
        val savedId = prefs.getString("last_played_music_id", null)
        val poolMatch = combinedPool.firstOrNull { item ->
            (!snap?.mediaId.isNullOrBlank() && item.id == snap?.mediaId) ||
                (!snap?.mediaPath.isNullOrBlank() && item.path == snap?.mediaPath) ||
                (!savedId.isNullOrBlank() && item.id == savedId)
        } ?: combinedPool.firstOrNull()

        if (poolMatch != null && (preferredPath.isNullOrBlank() || poolMatch.path == preferredPath)) {
            _nowPlaying.value = poolMatch
            val snapPos = snap?.positionMs ?: prefs.getLong("last_played_music_pos_ms", 0L).coerceAtLeast(0L)
            if (_playbackPosition.value <= 0L && snapPos > 0L) {
                _playbackPosition.value = snapPos
            }
            return poolMatch
        }

        if (snap != null && (snap.mediaPath.isNotBlank() || snap.title.isNotBlank())) {
            val restored = MediaItem(
                id = snap.mediaId.ifBlank { snap.mediaPath.ifBlank { "restored_notif_track" } },
                title = snap.title.ifBlank { "Hybrid Audio" },
                artist = snap.subtitle,
                duration = snap.durationMs,
                size = 0L,
                path = snap.mediaPath,
                isVideo = preferredIsBgVideo ?: snap.isVideo
            )
            _nowPlaying.value = restored
            if (_playbackPosition.value <= 0L && snap.positionMs > 0L) {
                _playbackPosition.value = snap.positionMs
            }
            _playbackSpeed.value = snap.playbackSpeed.coerceIn(0.25f, 4.0f)
            _isShuffleMode.value = snap.isShuffle
            _repeatMode.value = snap.repeatMode.coerceIn(0, 2)
            loadMedia()
            return restored
        }

        if (!preferredPath.isNullOrBlank()) {
            val guessedTitle = File(preferredPath).nameWithoutExtension.ifBlank { "Hybrid Audio" }
            val fallbackItem = MediaItem(
                id = preferredPath,
                title = guessedTitle,
                artist = if (preferredIsBgVideo == true) "Video Audio" else "Hybrid Audio",
                duration = 0L,
                size = 0L,
                path = preferredPath,
                isVideo = preferredIsBgVideo ?: false
            )
            _nowPlaying.value = fallbackItem
            return fallbackItem
        }

        return current
    }

    fun ensureTrackLoadedFromNotificationIfNeeded(mediaPath: String, isBgVideo: Boolean): MediaItem? {
        return restoreSnapshotTrackSynchronouslyIfNeeded(
            preferredPath = mediaPath.takeIf { it.isNotBlank() },
            preferredIsBgVideo = isBgVideo
        )
    }

    fun saveCustomLyricsForCurrentTrack(rawLrc: String) {
        val current = _nowPlaying.value ?: _musicItems.value.firstOrNull() ?: return
        SyncedLyricsEngine.saveCustomLrcForTrack(getApplication(), current.id, rawLrc)
        _syncedLyrics.value = SyncedLyricsEngine.loadLyricsForTrack(getApplication(), current)
    }

    fun setSortOptions(criteria: String, newToOld: Boolean) {
        _sortCriteria.value = criteria
        _sortNewToOld.value = newToOld
    }

    fun toggleVideoViewMode() {
        _isVideoGridView.value = !_isVideoGridView.value
    }

    fun addRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        val updated = (_recentSearches.value.filterNot { it.equals(clean, ignoreCase = true) }).toMutableList()
        updated.add(0, clean)
        val top10 = updated.take(10)
        _recentSearches.value = top10
        prefs.edit().putString("real_recent_searches", top10.joinToString("|")).apply()
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        prefs.edit().remove("real_recent_searches").apply()
    }

    // --- Recycle Bin & Permanent Delete (0ms Instant UI Removal + Background File/MediaStore I/O) ---
    private fun removeItemsFromUiImmediately(items: List<MediaItem>) {
        if (items.isEmpty()) return
        PermanentDeleteHelper.hideItemsImmediatelyInMemory(items)
        val idsToRemove = items.map { it.id }.toSet()
        val pathsToRemove = items.mapNotNull { it.path.takeIf { p -> p.isNotBlank() } }.toSet()
        synchronized(optimisticDeletedIds) { optimisticDeletedIds.addAll(idsToRemove) }
        synchronized(optimisticDeletedPaths) { optimisticDeletedPaths.addAll(pathsToRemove) }
        recomputeFilteredMediaLists()
        val playing = _nowPlaying.value
        if (playing != null && (playing.id in idsToRemove || (playing.path.isNotBlank() && playing.path in pathsToRemove))) {
            onNotificationStop()
        }
    }

    fun notifyExternalPermanentDeleteSuccess(items: List<MediaItem>) {
        if (items.isEmpty()) return
        removeItemsFromUiImmediately(items)
    }

    fun notifyItemsRestoredFromRecycleBin(items: List<MediaItem> = emptyList()) {
        if (items.isNotEmpty()) {
            PermanentDeleteHelper.unhideItemsInMemory(items)
            val ids = items.map { it.id }.toSet()
            val paths = items.mapNotNull { it.path.takeIf { p -> p.isNotBlank() } }.toSet()
            synchronized(optimisticDeletedIds) { optimisticDeletedIds.removeAll(ids) }
            synchronized(optimisticDeletedPaths) { optimisticDeletedPaths.removeAll(paths) }
        } else {
            synchronized(optimisticDeletedIds) { optimisticDeletedIds.clear() }
            synchronized(optimisticDeletedPaths) { optimisticDeletedPaths.clear() }
        }
        recomputeFilteredMediaLists()
        loadMedia(forceRefresh = true)
    }

    fun moveToRecycleBin(item: MediaItem) {
        moveBatchToRecycleBin(listOf(item))
    }

    fun moveBatchToRecycleBin(items: List<MediaItem>) {
        if (items.isEmpty()) return
        removeItemsFromUiImmediately(items)
        viewModelScope.launch(Dispatchers.IO) {
            PermanentDeleteHelper.moveBatchToRecycleBin(getApplication(), items)
        }
    }

    fun deletePermanently(item: MediaItem) {
        deleteBatchPermanently(listOf(item))
    }

    fun deleteBatchPermanently(items: List<MediaItem>) {
        if (items.isEmpty()) return
        removeItemsFromUiImmediately(items)
        viewModelScope.launch(Dispatchers.IO) {
            val deletedCount = PermanentDeleteHelper.deleteBatchPermanently(getApplication(), items)
            if (deletedCount == 0) {
                PermanentDeleteHelper.markItemsPermanentlyDeleted(getApplication(), items)
            }
        }
    }

    private fun checkVaultPinStatus() {
        viewModelScope.launch {
            try {
                val pinHash = repository.getVaultPinHash()
                val hasPattern = VaultSecurityPrefs.hasPatternConfigured(getApplication())
                _vaultPinSet.value = (pinHash != null) || hasPattern
            } catch (_: Throwable) {
                _vaultPinSet.value = VaultSecurityPrefs.hasPatternConfigured(getApplication())
            }
        }
    }

    /**
     * Seamless Video -> Background Audio Handoff:
     * Continues playing the video's audio track in the foreground AudioService from the exact
     * millisecond `startPositionMs` and `speed` without restarting from 00:00.
     */
    fun playVideoInBackground(
        video: MediaItem,
        startPositionMs: Long,
        speed: Float = 1.0f,
        isVaultPrivate: Boolean = isVaultTrackedItem(video)
    ) {
        val safePos = startPositionMs.coerceAtLeast(0L)
        if (!isVaultPrivate) {
            saveVideoProgress(video.id, safePos)
        }
        _playbackSpeed.value = speed.coerceIn(0.25f, 4.0f)
        playMusic(
            item = video,
            recordHistory = !isVaultPrivate && !isVaultTrackedItem(video),
            initialSeekMs = safePos,
            initialSpeed = speed.coerceIn(0.25f, 4.0f),
            isVaultPrivate = isVaultPrivate || isVaultTrackedItem(video),
            queueItems = emptyList()
        )
    }

    private fun publishHostSyncIfAllowed(
        track: MediaItem?,
        isPlaying: Boolean,
        positionMs: Long,
        speed: Float
    ) {
        if (_isVaultAudioSession.value || isVaultTrackedItem(track)) return
        HybridSyncMusicEngine.publishHostPlaybackState(
            track = track,
            isPlaying = isPlaying,
            positionMs = positionMs,
            speed = speed
        )
    }

    // --- Music & Background Audio Player Operations ---
    fun playMusic(
        item: MediaItem,
        recordHistory: Boolean = true,
        initialSeekMs: Long = -1L,
        initialSpeed: Float? = null,
        emitMascotPlayEvent: Boolean = true,
        isVaultPrivate: Boolean = false,
        queueItems: List<MediaItem>? = null
    ) {
        val effectivePrivate = isVaultPrivate || isVaultTrackedItem(item)
        _isVaultAudioSession.value = effectivePrivate
        if (queueItems != null) {
            if (effectivePrivate) {
                _activeAudioQueue.value = emptyList()
            } else {
                setActiveAudioQueue(queueItems)
            }
        }
        if (emitMascotPlayEvent) {
            mascotStateMachine.dispatch(MascotPlaybackEvent.PlayStarted(if (effectivePrivate) "Private Track" else item.cleanTitle))
        }
        progressJob?.cancel()
        val previousItem = _nowPlaying.value
        if (recordHistory && !effectivePrivate && previousItem != null && previousItem.id != item.id && !isVaultTrackedItem(previousItem)) {
            if (playedHistoryIds.lastOrNull() != previousItem.id) {
                playedHistoryIds.addLast(previousItem.id)
                if (playedHistoryIds.size > 200) {
                    playedHistoryIds.removeFirst()
                }
            }
        }
        unplayedShuffleIds.remove(item.id)

        releaseAudioEffects()
        isMediaPlayerPrepared = false
        lastAppliedEffectiveSpeed = -1f
        lastAppliedEffectivePitch = -1f
        resumeOnAudioFocusGain = false
        _abPointAMs.value = null
        _abPointBMs.value = null
        if (initialSpeed != null) {
            _playbackSpeed.value = initialSpeed.coerceIn(0.25f, 4.0f)
        }
        _nowPlaying.value = item
        _isPlaying.value = true
        if (initialSeekMs >= 0L) {
            _playbackPosition.value = initialSeekMs
        } else {
            _playbackPosition.value = 0L
        }
        if (!effectivePrivate) {
            prefs.edit()
                .putString("last_played_music_id", item.id)
                .putLong("last_played_music_pos_ms", _playbackPosition.value)
                .apply()
        }
        viewModelScope.launch(Dispatchers.IO) {
            val loadedLyrics = if (effectivePrivate) emptyList() else SyncedLyricsEngine.loadLyricsForTrack(getApplication(), item)
            if (_nowPlaying.value?.id == item.id) {
                _syncedLyrics.value = loadedLyrics
            }
        }

        // Start foreground service ONLY when audio playback is explicitly requested;
        // populate notification & persistent snapshot BEFORE starting foreground service so 1st tap never races.
        val myGeneration = playbackSessionGeneration.incrementAndGet()
        MediaNotificationHelper.isSessionStoppedByUser = false
        MediaNotificationHelper.setPersistentAudioDelegate(this@PlayerViewModel)
        MediaNotificationHelper.setControlDelegate(this@PlayerViewModel)
        syncMediaNotification()
        AudioService.startServiceSafely(getApplication())

        // Use unified Media3 ExoPlayer engine (reuses active ExoPlayer cleanly across queue switches
        // so Queue taps, Background Video Audio, and Private Vault songs never hang or fail!)
        if (shouldUseMedia3BackgroundEngine(item)) {
            releaseLegacyMediaPlayerOnly()
            playWithBackgroundExoPlayer(item, initialSeekMs, myGeneration)
            return
        }

        playWithLegacyMediaPlayerFallback(item, initialSeekMs, myGeneration)
    }

    private fun playWithLegacyMediaPlayerFallback(
        item: MediaItem,
        initialSeekMs: Long,
        myGeneration: Int
    ) {
        releaseActiveAudioEngines()
        mediaPlayer = MediaPlayer().apply {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                }
                if (
                    item.path.startsWith("content://") ||
                    item.path.startsWith("http://") ||
                    item.path.startsWith("https://") ||
                    item.path.startsWith("android.resource://")
                ) {
                    setDataSource(getApplication(), Uri.parse(item.path))
                } else {
                    try {
                        setDataSource(item.path)
                    } catch (_: Exception) {
                        setDataSource(getApplication(), Uri.parse(item.path))
                    }
                }
                val isRemoteStream = item.path.startsWith("http://") || item.path.startsWith("https://")
                if (isRemoteStream) {
                    mascotStateMachine.dispatch(MascotPlaybackEvent.BufferingStarted)
                }
                setOnInfoListener { _, what, _ ->
                    when (what) {
                        MediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                            mascotStateMachine.dispatch(MascotPlaybackEvent.BufferingStarted)
                        }
                        MediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                            mascotStateMachine.dispatch(MascotPlaybackEvent.BufferingEnded(isPlaying = _isPlaying.value))
                        }
                    }
                    false
                }
                setOnErrorListener { _, what, extra ->
                    isMediaPlayerPrepared = false
                    _isPlaying.value = false
                    _isDjCrossfadingNow.value = false
                    progressJob?.cancel()
                    abandonSystemAudioFocus()
                    syncMediaNotification()
                    mascotStateMachine.dispatch(MascotPlaybackEvent.PlaybackError("MediaPlayer error $what/$extra"))
                    true
                }
                setOnPreparedListener { mp ->
                    if (mediaPlayer !== mp || playbackSessionGeneration.get() != myGeneration) {
                        runCatching { mp.stop() }
                        runCatching { mp.release() }
                        return@setOnPreparedListener
                    }
                    isMediaPlayerPrepared = true
                    requestSystemAudioFocus()
                    if (_djCrossfadeEnabled.value && initialSeekMs <= 0L) {
                        applyChannelVolumeMultiplier(0.24f)
                    } else {
                        applyChannelVolumeMultiplier(1.0f)
                    }
                    if (initialSeekMs > 0L) {
                        try {
                            mp.seekTo(initialSeekMs.toInt())
                            _playbackPosition.value = initialSeekMs
                        } catch (_: Exception) {
                        }
                    } else if (initialSeekMs == 0L) {
                        try {
                            mp.seekTo(0)
                            _playbackPosition.value = 0L
                        } catch (_: Exception) {
                        }
                    }
                    mp.start()
                    _nowPlaying.value = item
                    _isPlaying.value = true
                    if (mascotStateMachine.state.value.state == com.example.helpers.MascotCompanionState.BUFFERING) {
                        mascotStateMachine.dispatch(MascotPlaybackEvent.BufferingEnded(isPlaying = true))
                    }
                    _isDjCrossfadingNow.value = false
                    MediaNotificationHelper.setControlDelegate(this@PlayerViewModel)
                    AudioService.startServiceSafely(getApplication())
                    applySpeedAndPitch(forceApply = true)
                    applyLoudnessBoost()
                    applyHardwareEqualizerAndBass()
                    attachAudioVisualizer(mp.audioSessionId)
                    syncMediaNotification()
                    startProgressTracker()
                    if (item.id.startsWith("sync_") && HybridSyncMusicEngine.role.value == SyncPartyRole.GUEST) {
                        HybridSyncMusicEngine.requestInstantResync()
                    }
                    publishHostSyncIfAllowed(
                        track = item,
                        isPlaying = true,
                        positionMs = _playbackPosition.value,
                        speed = _playbackSpeed.value
                    )

                    if (initialSeekMs < 0L) {
                        viewModelScope.launch {
                            val progress = repository.getProgress(item.id)
                            if (mediaPlayer === mp && isMediaPlayerPrepared && progress > 0 && progress < item.duration - 6000) {
                                try {
                                    mp.seekTo(progress.toInt())
                                    _playbackPosition.value = progress
                                    syncMediaNotification()
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                }
                setOnCompletionListener {
                    _isPlaying.value = false
                    _isDjCrossfadingNow.value = false
                    _playbackPosition.value = 0L
                    progressJob?.cancel()
                    playNext(fromAutoCompletion = true)
                }
                prepareAsync()
            } catch (e: Exception) {
                android.util.Log.e("PlayerViewModel", "Playback prepare failed", e)
                isMediaPlayerPrepared = false
                _isPlaying.value = false
                _nowPlaying.value = item
                MediaNotificationHelper.setControlDelegate(this@PlayerViewModel)
                syncMediaNotification()
                mascotStateMachine.dispatch(MascotPlaybackEvent.PlaybackError(e.message ?: "Prepare failed"))
            }
        }
    }

    private fun shouldUseMedia3BackgroundEngine(item: MediaItem): Boolean {
        val path = item.path
        if (path.isBlank()) return false
        val lowerPath = path.substringBefore('?').lowercase(java.util.Locale.ROOT)
        val lowerFmt = item.format.lowercase(java.util.Locale.ROOT)
        // ExoPlayer does not ship a native MIDI extractor; hand MIDI/ringtone sequences to Android MediaPlayer
        val isMidiLike = lowerPath.endsWith(".mid") || lowerPath.endsWith(".midi") ||
            lowerPath.endsWith(".xmf") || lowerPath.endsWith(".mxmf") ||
            lowerPath.endsWith(".rtx") || lowerPath.endsWith(".ota") || lowerPath.endsWith(".imy") ||
            lowerFmt == "mid" || lowerFmt == "midi" || lowerFmt == "xmf" || lowerFmt == "mxmf"
        return !isMidiLike
    }

    private val playbackSessionGeneration = java.util.concurrent.atomic.AtomicInteger(0)
    private var activeBgExoTrack: MediaItem? = null
    private var activeBgExoInitialSeekMs: Long = -1L
    private var activeBgExoSessionGen: Int = 0
    private var activeBgExoDidApplyInitialResume: Boolean = false
    private var activeBgExoRetriedContentUri: Boolean = false
    private var activeBgExoTriedSwAudioCodec: Boolean = false
    private var activeBgExoTriedLegacyFallback: Boolean = false
    private var activeBgExoUsingSoftwareAudio: Boolean = false

    private fun releaseLegacyMediaPlayerOnly() {
        try {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    private fun releaseActiveAudioEngines() {
        releaseLegacyMediaPlayerOnly()
        try {
            bgExoPlayer?.let { exo ->
                exo.playWhenReady = false
                exo.pause()
                exo.stop()
                exo.clearMediaItems()
                exo.release()
            }
        } catch (_: Exception) {
        }
        bgExoPlayer = null
        bgExoStereoProcessor = null
        activeBgExoTrack = null
        activeBgExoUsingSoftwareAudio = false
    }

    @OptIn(UnstableApi::class)
    private class StereoChannelAudioProcessor : BaseAudioProcessor() {
        @Volatile var leftGain: Float = 1.0f
        @Volatile var rightGain: Float = 1.0f

        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            val ch = inputAudioFormat.channelCount
            val enc = inputAudioFormat.encoding
            val supportedEncoding = enc == C.ENCODING_PCM_16BIT ||
                enc == C.ENCODING_PCM_24BIT ||
                enc == C.ENCODING_PCM_32BIT ||
                enc == C.ENCODING_PCM_FLOAT
            if ((ch == 1 || ch == 2) && supportedEncoding) {
                return inputAudioFormat
            }
            return AudioProcessor.AudioFormat.NOT_SET
        }

        private fun readSample24Le(buf: ByteBuffer): Int {
            val b0 = buf.get().toInt() and 0xFF
            val b1 = buf.get().toInt() and 0xFF
            val b2 = buf.get().toInt() // keep sign in upper byte
            return (b2 shl 16) or (b1 shl 8) or b0
        }

        private fun writeSample24Le(buf: ByteBuffer, value: Int) {
            val clamped = value.coerceIn(-8_388_608, 8_388_607)
            buf.put((clamped and 0xFF).toByte())
            buf.put(((clamped ushr 8) and 0xFF).toByte())
            buf.put(((clamped ushr 16) and 0xFF).toByte())
        }

        private fun readInt32Le(buf: ByteBuffer): Int {
            val b0 = buf.get().toInt() and 0xFF
            val b1 = buf.get().toInt() and 0xFF
            val b2 = buf.get().toInt() and 0xFF
            val b3 = buf.get().toInt()
            return (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
        }

        private fun writeInt32Le(buf: ByteBuffer, value: Int) {
            buf.put((value and 0xFF).toByte())
            buf.put(((value ushr 8) and 0xFF).toByte())
            buf.put(((value ushr 16) and 0xFF).toByte())
            buf.put(((value ushr 24) and 0xFF).toByte())
        }

        private fun readInt16Le(buf: ByteBuffer): Int {
            val b0 = buf.get().toInt() and 0xFF
            val b1 = buf.get().toInt()
            return (b1 shl 8) or b0
        }

        private fun writeInt16Le(buf: ByteBuffer, value: Int) {
            val clamped = value.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            buf.put((clamped and 0xFF).toByte())
            buf.put(((clamped ushr 8) and 0xFF).toByte())
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            val remaining = inputBuffer.remaining()
            if (remaining <= 0) return
            val outBuffer = replaceOutputBuffer(remaining)
            val lGain = leftGain
            val rGain = rightGain
            if (lGain >= 0.99f && rGain >= 0.99f) {
                outBuffer.put(inputBuffer)
                outBuffer.flip()
                return
            }

            val ch = inputAudioFormat.channelCount
            val enc = inputAudioFormat.encoding
            val monoGain = ((lGain + rGain) * 0.5f).coerceIn(0f, 1.5f)

            when {
                ch == 2 && enc == C.ENCODING_PCM_16BIT -> {
                    while (inputBuffer.remaining() >= 4) {
                        val l = (readInt16Le(inputBuffer).toFloat() * lGain).toInt()
                        val r = (readInt16Le(inputBuffer).toFloat() * rGain).toInt()
                        writeInt16Le(outBuffer, l)
                        writeInt16Le(outBuffer, r)
                    }
                }
                ch == 1 && enc == C.ENCODING_PCM_16BIT -> {
                    while (inputBuffer.remaining() >= 2) {
                        val s = (readInt16Le(inputBuffer).toFloat() * monoGain).toInt()
                        writeInt16Le(outBuffer, s)
                    }
                }
                ch == 2 && enc == C.ENCODING_PCM_24BIT -> {
                    while (inputBuffer.remaining() >= 6) {
                        val l = (readSample24Le(inputBuffer).toDouble() * lGain).toLong()
                            .coerceIn(-8_388_608L, 8_388_607L).toInt()
                        val r = (readSample24Le(inputBuffer).toDouble() * rGain).toLong()
                            .coerceIn(-8_388_608L, 8_388_607L).toInt()
                        writeSample24Le(outBuffer, l)
                        writeSample24Le(outBuffer, r)
                    }
                }
                ch == 1 && enc == C.ENCODING_PCM_24BIT -> {
                    while (inputBuffer.remaining() >= 3) {
                        val s = (readSample24Le(inputBuffer).toDouble() * monoGain).toLong()
                            .coerceIn(-8_388_608L, 8_388_607L).toInt()
                        writeSample24Le(outBuffer, s)
                    }
                }
                ch == 2 && enc == C.ENCODING_PCM_32BIT -> {
                    while (inputBuffer.remaining() >= 8) {
                        val l = (readInt32Le(inputBuffer).toDouble() * lGain).toLong()
                            .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
                        val r = (readInt32Le(inputBuffer).toDouble() * rGain).toLong()
                            .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
                        writeInt32Le(outBuffer, l)
                        writeInt32Le(outBuffer, r)
                    }
                }
                ch == 1 && enc == C.ENCODING_PCM_32BIT -> {
                    while (inputBuffer.remaining() >= 4) {
                        val s = (readInt32Le(inputBuffer).toDouble() * monoGain).toLong()
                            .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
                        writeInt32Le(outBuffer, s)
                    }
                }
                ch == 2 && enc == C.ENCODING_PCM_FLOAT -> {
                    while (inputBuffer.remaining() >= 8) {
                        val lf = Float.fromBits(readInt32Le(inputBuffer)) * lGain
                        val rf = Float.fromBits(readInt32Le(inputBuffer)) * rGain
                        writeInt32Le(outBuffer, lf.toBits())
                        writeInt32Le(outBuffer, rf.toBits())
                    }
                }
                ch == 1 && enc == C.ENCODING_PCM_FLOAT -> {
                    while (inputBuffer.remaining() >= 4) {
                        val sf = Float.fromBits(readInt32Le(inputBuffer)) * monoGain
                        writeInt32Le(outBuffer, sf.toBits())
                    }
                }
            }
            if (inputBuffer.hasRemaining()) {
                outBuffer.put(inputBuffer)
            }
            outBuffer.flip()
        }
    }

    @OptIn(UnstableApi::class)
    private fun playWithBackgroundExoPlayer(
        item: MediaItem,
        initialSeekMs: Long,
        sessionGeneration: Int,
        preferSoftwareAudio: Boolean = false
    ) {
        try {
            val app = getApplication<Application>()
            activeBgExoTrack = item
            activeBgExoInitialSeekMs = initialSeekMs
            activeBgExoSessionGen = sessionGeneration
            activeBgExoDidApplyInitialResume = false
            if (!preferSoftwareAudio) {
                activeBgExoRetriedContentUri = false
                activeBgExoTriedSwAudioCodec = false
                activeBgExoTriedLegacyFallback = false
            }

            val sourceUri = when {
                VaultCryptoStorageEngine.isVaultUri(item.path) ||
                    item.path.startsWith("content://") ||
                    item.path.startsWith("http://") ||
                    item.path.startsWith("https://") ||
                    item.path.startsWith("android.resource://") ||
                    item.path.startsWith("file://") -> Uri.parse(item.path)
                item.path.startsWith("/") -> Uri.fromFile(File(item.path))
                else -> Uri.parse(item.path)
            }

            val existingExo = bgExoPlayer
            if (existingExo != null && activeBgExoUsingSoftwareAudio == preferSoftwareAudio) {
                existingExo.stop()
                existingExo.clearMediaItems()
                existingExo.setMediaItem(Media3MediaItem.fromUri(sourceUri))
                existingExo.prepare()
                existingExo.playWhenReady = true
                _nowPlaying.value = item
                _isPlaying.value = true
                _isDjCrossfadingNow.value = false
                applyChannelVolumeMultiplier(1.0f)
                applySpeedAndPitch(forceApply = true)
                applyLoudnessBoost()
                applyHardwareEqualizerAndBass()
                syncMediaNotification()
                startProgressTracker()
                return
            }

            if (existingExo != null) {
                try {
                    existingExo.playWhenReady = false
                    existingExo.stop()
                    existingExo.clearMediaItems()
                    existingExo.release()
                } catch (_: Exception) {
                }
                bgExoPlayer = null
                bgExoStereoProcessor = null
            }

            activeBgExoUsingSoftwareAudio = preferSoftwareAudio
            val stereoProc = StereoChannelAudioProcessor()
            bgExoStereoProcessor = stereoProc
            val httpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent("HybridPlayer/1.0")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(12_000)
                .setReadTimeoutMs(15_000)
            val dataSourceFactory = VaultCryptoStorageEngine.createDataSourceFactory(
                app,
                DefaultDataSource.Factory(app, httpFactory)
            )
            val extractorsFactory = HybridMediaEngineFactory.createUniversalExtractorsFactory()
            val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
            val renderersFactory = HybridMediaEngineFactory.createAudioRenderersFactory(
                context = app,
                stereoProcessor = stereoProc,
                preferSoftwareAudio = preferSoftwareAudio
            )
            val isRemoteStream = item.path.startsWith("http://", ignoreCase = true) ||
                item.path.startsWith("https://", ignoreCase = true)
            val targetBufferBytes = if (item.isVideo) {
                com.example.helpers.HybridPerformanceGuard.videoTargetBufferBytesForSource(
                    app,
                    isNetworkStream = isRemoteStream
                )
            } else {
                16 * 1024 * 1024
            }
            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    com.example.helpers.HybridPerformanceGuard.audioMinBufferMs(app),
                    com.example.helpers.HybridPerformanceGuard.audioMaxBufferMs(app),
                    1_000,
                    2_000
                )
                .setTargetBufferBytes(targetBufferBytes)
                .setBackBuffer(0, false)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
            val musicAudioAttributes = Media3AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()

            val exo = ExoPlayer.Builder(app, renderersFactory)
                .setMediaSourceFactory(mediaSourceFactory)
                .setLoadControl(loadControl)
                .setAudioAttributes(musicAudioAttributes, /* handleAudioFocus = */ true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build()

            // Disable video decoding track so 8K/4K/2K/WEBM background audio consumes minimal CPU/battery with zero glitches
            exo.trackSelectionParameters = exo.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .build()

            bgExoPlayer = exo
            exo.addListener(object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    if (bgExoPlayer !== exo) return
                    if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId != 0) {
                        applyLoudnessBoost()
                        applyHardwareEqualizerAndBass()
                        attachAudioVisualizer(audioSessionId)
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (bgExoPlayer !== exo || playbackSessionGeneration.get() != activeBgExoSessionGen) return
                    val currentTrack = activeBgExoTrack ?: return
                    when (playbackState) {
                        Player.STATE_BUFFERING -> {
                            mascotStateMachine.dispatch(MascotPlaybackEvent.BufferingStarted)
                        }
                        Player.STATE_READY -> {
                            isMediaPlayerPrepared = true
                            if (!activeBgExoDidApplyInitialResume) {
                                activeBgExoDidApplyInitialResume = true
                                val reqSeek = activeBgExoInitialSeekMs
                                if (reqSeek > 0L) {
                                    exo.seekTo(reqSeek)
                                    _playbackPosition.value = reqSeek
                                } else if (reqSeek == 0L) {
                                    exo.seekTo(0L)
                                    _playbackPosition.value = 0L
                                } else if (reqSeek < 0L && currentTrack.duration > 15_000L) {
                                    val genAtReady = activeBgExoSessionGen
                                    viewModelScope.launch {
                                        val progress = if (isVaultTrackedItem(currentTrack)) {
                                            VaultCryptoStorageEngine.getPrivateProgress(getApplication(), currentTrack.id)
                                        } else {
                                            repository.getProgress(currentTrack.id)
                                        }
                                        if (
                                            bgExoPlayer === exo &&
                                            playbackSessionGeneration.get() == genAtReady &&
                                            progress > 2000L &&
                                            progress < currentTrack.duration - 6000L
                                        ) {
                                            exo.seekTo(progress)
                                            _playbackPosition.value = progress
                                            syncMediaNotification()
                                        }
                                    }
                                }
                                applySpeedAndPitch(forceApply = true)
                                applyLoudnessBoost()
                                applyHardwareEqualizerAndBass()
                                activeAudioSessionId()?.let { attachAudioVisualizer(it) }
                                syncMediaNotification()
                                startProgressTracker()
                                if (currentTrack.id.startsWith("sync_") && HybridSyncMusicEngine.role.value == SyncPartyRole.GUEST) {
                                    HybridSyncMusicEngine.requestInstantResync()
                                }
                            }
                            if (mascotStateMachine.state.value.state == com.example.helpers.MascotCompanionState.BUFFERING) {
                                mascotStateMachine.dispatch(MascotPlaybackEvent.BufferingEnded(isPlaying = exo.isPlaying))
                            }
                        }
                        Player.STATE_ENDED -> {
                            _isPlaying.value = false
                            _isDjCrossfadingNow.value = false
                            _playbackPosition.value = 0L
                            progressJob?.cancel()
                            if (isVaultTrackedItem(currentTrack)) {
                                VaultCryptoStorageEngine.savePrivateProgress(getApplication(), currentTrack.id, 0L)
                            } else {
                                viewModelScope.launch { repository.saveProgress(currentTrack.id, 0L) }
                            }
                            playNext(fromAutoCompletion = true)
                        }
                    }
                }

                override fun onIsPlayingChanged(isPlayingNow: Boolean) {
                    if (bgExoPlayer !== exo || playbackSessionGeneration.get() != activeBgExoSessionGen) return
                    val currentTrack = activeBgExoTrack ?: return
                    _isPlaying.value = isPlayingNow
                    if (isPlayingNow) {
                        AudioService.startServiceSafely(getApplication())
                        startProgressTracker()
                    }
                    syncMediaNotification()
                    publishHostSyncIfAllowed(
                        track = currentTrack,
                        isPlaying = isPlayingNow,
                        positionMs = exo.currentPosition.coerceAtLeast(0L),
                        speed = _playbackSpeed.value
                    )
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (bgExoPlayer !== exo || playbackSessionGeneration.get() != activeBgExoSessionGen) return
                    val currentTrack = activeBgExoTrack
                    val genAtErr = activeBgExoSessionGen
                    if (
                        currentTrack != null &&
                        !activeBgExoRetriedContentUri &&
                        !currentTrack.path.startsWith("http", ignoreCase = true)
                    ) {
                        activeBgExoRetriedContentUri = true
                        viewModelScope.launch(Dispatchers.IO) {
                            val fallbackUri = PermanentDeleteHelper.resolveMediaStoreUri(getApplication(), currentTrack)
                            withContext(Dispatchers.Main) {
                                if (
                                    fallbackUri != null &&
                                    bgExoPlayer === exo &&
                                    playbackSessionGeneration.get() == genAtErr
                                ) {
                                    exo.setMediaItem(Media3MediaItem.fromUri(fallbackUri))
                                    exo.prepare()
                                    exo.playWhenReady = true
                                } else {
                                    retryAudioWithSoftwareOrLegacy(
                                        failedTrack = currentTrack,
                                        sessionGen = genAtErr,
                                        error = error
                                    )
                                }
                            }
                        }
                        return
                    }
                    retryAudioWithSoftwareOrLegacy(
                        failedTrack = currentTrack,
                        sessionGen = genAtErr,
                        error = error
                    )
                }
            })

            exo.setMediaItem(Media3MediaItem.fromUri(sourceUri))
            exo.playbackParameters = PlaybackParameters(
                _playbackSpeed.value.coerceIn(0.25f, 4.0f),
                _playbackPitch.value.coerceIn(0.5f, 2.0f)
            )
            exo.prepare()
            exo.playWhenReady = true
            _nowPlaying.value = item
            _isPlaying.value = true
            _isDjCrossfadingNow.value = false
            applyChannelVolumeMultiplier(1.0f)
            syncMediaNotification()
        } catch (e: Throwable) {
            isMediaPlayerPrepared = false
            _isPlaying.value = false
            mascotStateMachine.dispatch(MascotPlaybackEvent.PlaybackError(e.message ?: "Background ExoPlayer failed"))
        }
    }

    @OptIn(UnstableApi::class)
    private fun retryAudioWithSoftwareOrLegacy(
        failedTrack: MediaItem?,
        sessionGen: Int,
        error: PlaybackException
    ) {
        if (playbackSessionGeneration.get() != sessionGen) return
        if (failedTrack != null && !activeBgExoTriedSwAudioCodec && HybridMediaEngineFactory.isDecoderOrFormatError(error)) {
            activeBgExoTriedSwAudioCodec = true
            playWithBackgroundExoPlayer(
                item = failedTrack,
                initialSeekMs = activeBgExoInitialSeekMs,
                sessionGeneration = sessionGen,
                preferSoftwareAudio = true
            )
            return
        }
        if (failedTrack != null && !activeBgExoTriedLegacyFallback && !VaultCryptoStorageEngine.isVaultUri(failedTrack.path)) {
            activeBgExoTriedLegacyFallback = true
            playWithLegacyMediaPlayerFallback(
                item = failedTrack,
                initialSeekMs = activeBgExoInitialSeekMs,
                myGeneration = sessionGen
            )
            return
        }
        isMediaPlayerPrepared = false
        _isPlaying.value = false
        _isDjCrossfadingNow.value = false
        progressJob?.cancel()
        syncMediaNotification()
        mascotStateMachine.dispatch(
            MascotPlaybackEvent.PlaybackError(error.message ?: "Background audio playback error")
        )
    }

    private fun applyChannelVolumeMultiplier(fadeMultiplier: Float) {
        val clamped = fadeMultiplier.coerceIn(0.08f, 1.0f)
        val partyChannel = when (HybridSyncMusicEngine.role.value) {
            SyncPartyRole.HOST -> HybridSyncMusicEngine.hostSpeakerChannel.value
            SyncPartyRole.GUEST -> HybridSyncMusicEngine.guestSpeakerChannel.value
            SyncPartyRole.IDLE -> null
        }
        val (leftBase, rightBase) = when (partyChannel) {
            SyncSpeakerChannel.LEFT -> 1.0f to 0.04f
            SyncSpeakerChannel.RIGHT -> 0.04f to 1.0f
            SyncSpeakerChannel.SUB_BASS -> 1.0f to 1.0f
            SyncSpeakerChannel.STEREO -> 1.0f to 1.0f
            null -> when (_audioBalanceMode.value) {
                "Left Vocal Focus" -> 1.0f to 0.45f
                "Right Instrument Focus" -> 0.45f to 1.0f
                "3D Club Wide" -> 1.0f to 0.92f
                else -> 1.0f to 1.0f
            }
        }
        try {
            mediaPlayer?.setVolume(leftBase * clamped, rightBase * clamped)
            bgExoStereoProcessor?.leftGain = leftBase * clamped
            bgExoStereoProcessor?.rightGain = rightBase * clamped
            bgExoPlayer?.volume = (maxOf(leftBase, rightBase) * clamped).coerceIn(0.05f, 1.0f)
            hardwareBassBoost?.let { bb ->
                if (partyChannel == SyncSpeakerChannel.SUB_BASS) {
                    bb.enabled = true
                    bb.setStrength(850.toShort())
                } else if (!_bassBoostEnabled.value) {
                    bb.enabled = false
                }
            }
        } catch (_: Exception) {
        }
    }

    fun moveTrackInMusicQueue(fromIndex: Int, toIndex: Int) {
        val customActive = _activeAudioQueue.value
        val currentNow = _nowPlaying.value
        if (customActive.isNotEmpty() && (currentNow == null || customActive.any { it.id == currentNow.id })) {
            val mutableCustom = customActive.toMutableList()
            if (fromIndex in mutableCustom.indices && toIndex in mutableCustom.indices && fromIndex != toIndex) {
                val moved = mutableCustom.removeAt(fromIndex)
                mutableCustom.add(toIndex, moved)
                _activeAudioQueue.value = mutableCustom
            }
            return
        }
        val currentList = _musicItems.value.toMutableList()
        if (fromIndex in currentList.indices && toIndex in currentList.indices && fromIndex != toIndex) {
            val moved = currentList.removeAt(fromIndex)
            currentList.add(toIndex, moved)
            _musicItems.value = currentList
            _allMediaItems.value = (_videoItems.value + currentList).distinctBy { it.id }
            val rawList = _rawMusicItems.value.toMutableList()
            val rawFrom = rawList.indexOfFirst { it.id == moved.id }
            val neighborId = currentList.getOrNull(if (toIndex > 0) toIndex - 1 else 1)?.id
            val rawAnchor = if (neighborId != null) rawList.indexOfFirst { it.id == neighborId } else -1
            if (rawFrom >= 0 && rawAnchor >= 0) {
                val rawMoved = rawList.removeAt(rawFrom)
                val insertAt = if (toIndex == 0) rawAnchor else (rawAnchor + 1).coerceAtMost(rawList.size)
                rawList.add(insertAt, rawMoved)
                _rawMusicItems.value = rawList
            }
        }
    }

    private fun getActiveAudioPool(): List<MediaItem> {
        ensurePoolsHydratedFromInstantSnapshotIfEmpty()
        val current = _nowPlaying.value
        val privIds = _privateVaultIds.value
        if (_isVaultAudioSession.value || isVaultTrackedItem(current)) {
            val allPriv = privateItems.value.ifEmpty {
                _rawAllMediaItems.value.filter { it.id in privIds }
            }
            val playableVault = allPriv.filter {
                it.albumName != "vault:photo" && it.albumName != "vault:doc"
            }.let { list ->
                if (_isDecoyVault.value) list.filter { it.coverUrl == "decoy_visible" } else list
            }
            val matchingType = if (current != null) playableVault.filter { it.isVideo == current.isVideo } else playableVault
            if (matchingType.isNotEmpty()) return matchingType
            if (playableVault.isNotEmpty()) return playableVault
            return listOfNotNull(current)
        }
        val ctx = getApplication<Application>()
        val delIds = synchronized(optimisticDeletedIds) { optimisticDeletedIds.toSet() }
        val delPaths = synchronized(optimisticDeletedPaths) { optimisticDeletedPaths.toSet() }
        val customQueue = _activeAudioQueue.value.filter { item ->
            item.id !in privIds &&
                !isVaultTrackedItem(item) &&
                item.id !in delIds &&
                (item.path.isBlank() || item.path !in delPaths) &&
                !PermanentDeleteHelper.isHiddenByTrash(ctx, item.id, item.path)
        }
        if (customQueue.isNotEmpty() && (current == null || customQueue.any { it.id == current.id })) {
            return customQueue
        }
        val base = if (current?.isVideo == true) {
            _videoItems.value.ifEmpty { _musicItems.value }
        } else {
            _musicItems.value.ifEmpty { _videoItems.value }
        }
        if (base.isNotEmpty()) return base
        val fallbackAll = _allMediaItems.value
        if (fallbackAll.isNotEmpty()) return fallbackAll
        return listOfNotNull(current)
    }

    private fun refillShuffleDeck(pool: List<MediaItem>, excludeId: String?) {
        unplayedShuffleIds.clear()
        val ids = pool.map { it.id }.filter { it != excludeId }.shuffled()
        unplayedShuffleIds.addAll(ids)
    }

    fun shufflePlayMusic() {
        val list = getActiveAudioPool()
        if (list.isNotEmpty()) {
            _isShuffleMode.value = true
            prefs.edit().putBoolean("music_shuffle_mode_v3", true).apply()
            refillShuffleDeck(list, _nowPlaying.value?.id)
            val nextId = unplayedShuffleIds.removeFirstOrNull()
            val target = list.firstOrNull { it.id == nextId } ?: list.random()
            mascotStateMachine.dispatch(MascotPlaybackEvent.ShuffleToggled(true))
            playMusic(target, emitMascotPlayEvent = false)
        }
    }

    fun toggleShuffleMode(): Boolean {
        restoreSnapshotTrackSynchronouslyIfNeeded()
        val next = !_isShuffleMode.value
        _isShuffleMode.value = next
        prefs.edit().putBoolean("music_shuffle_mode_v3", next).apply()
        if (next) {
            refillShuffleDeck(getActiveAudioPool(), _nowPlaying.value?.id)
        } else {
            unplayedShuffleIds.clear()
        }
        mascotStateMachine.dispatch(MascotPlaybackEvent.ShuffleToggled(next))
        syncMediaNotification()
        return next
    }

    fun cycleRepeatMode(): Int {
        restoreSnapshotTrackSynchronouslyIfNeeded()
        val next = (_repeatMode.value + 1) % 3
        _repeatMode.value = next
        prefs.edit().putInt("music_repeat_mode", next).apply()
        mascotStateMachine.dispatch(MascotPlaybackEvent.RepeatCycled(next))
        syncMediaNotification()
        return next
    }

    private fun pauseMusicInternal(abandonFocus: Boolean = true) {
        val exo = bgExoPlayer
        if (exo != null) {
            try {
                if (exo.isPlaying || _isPlaying.value) {
                    val pausedPos = exo.currentPosition.coerceAtLeast(0L)
                    exo.pause()
                    _isPlaying.value = false
                    _playbackPosition.value = pausedPos
                    mascotStateMachine.dispatch(MascotPlaybackEvent.Paused)
                    progressJob?.cancel()
                    _nowPlaying.value?.let { currentItem ->
                        if (_isVaultAudioSession.value || isVaultTrackedItem(currentItem)) {
                            VaultCryptoStorageEngine.savePrivateProgress(getApplication(), currentItem.id, pausedPos)
                        } else {
                            prefs.edit()
                                .putString("last_played_music_id", currentItem.id)
                                .putLong("last_played_music_pos_ms", pausedPos)
                                .apply()
                            viewModelScope.launch {
                                repository.saveProgress(currentItem.id, pausedPos)
                            }
                        }
                    }
                    syncMediaNotification()
                    publishHostSyncIfAllowed(
                        track = _nowPlaying.value,
                        isPlaying = false,
                        positionMs = pausedPos,
                        speed = _playbackSpeed.value
                    )
                }
            } catch (_: Exception) {
                _isPlaying.value = false
            } finally {
                if (abandonFocus) {
                    abandonSystemAudioFocus()
                }
            }
            return
        }
        val mp = mediaPlayer ?: return
        if (!isMediaPlayerPrepared) return
        try {
            if (mp.isPlaying || _isPlaying.value) {
                val pausedPos = mp.currentPosition.toLong().coerceAtLeast(0L)
                if (mp.isPlaying) mp.pause()
                _isPlaying.value = false
                _playbackPosition.value = pausedPos
                mascotStateMachine.dispatch(MascotPlaybackEvent.Paused)
                progressJob?.cancel()
                if (abandonFocus) {
                    abandonSystemAudioFocus()
                }
                _nowPlaying.value?.let { currentItem ->
                    if (_isVaultAudioSession.value || isVaultTrackedItem(currentItem)) {
                        VaultCryptoStorageEngine.savePrivateProgress(getApplication(), currentItem.id, pausedPos)
                    } else {
                        prefs.edit()
                            .putString("last_played_music_id", currentItem.id)
                            .putLong("last_played_music_pos_ms", pausedPos)
                            .apply()
                        viewModelScope.launch {
                            repository.saveProgress(currentItem.id, pausedPos)
                        }
                    }
                }
                syncMediaNotification()
                publishHostSyncIfAllowed(
                    track = _nowPlaying.value,
                    isPlaying = false,
                    positionMs = pausedPos,
                    speed = _playbackSpeed.value
                )
            }
        } catch (_: Exception) {
            _isPlaying.value = false
        }
    }

    private fun resumeMusicInternal() {
        MediaNotificationHelper.isSessionStoppedByUser = false
        val currentTrack = restoreSnapshotTrackSynchronouslyIfNeeded()
            ?: getActiveAudioPool().firstOrNull()
            ?: _allMediaItems.value.firstOrNull()
        val exo = bgExoPlayer
        if (exo != null) {
            try {
                if (
                    currentTrack != null &&
                    (
                        exo.playbackState == Player.STATE_IDLE ||
                            exo.playbackState == Player.STATE_ENDED ||
                            exo.mediaItemCount == 0 ||
                            exo.playerError != null
                        )
                ) {
                    val resumePos = if (exo.playbackState == Player.STATE_ENDED) 0L else _playbackPosition.value.coerceAtLeast(0L)
                    playMusic(currentTrack, recordHistory = false, initialSeekMs = resumePos)
                    return
                }
                requestSystemAudioFocus()
                applyChannelVolumeMultiplier(1.0f)
                exo.play()
                _isPlaying.value = true
                mascotStateMachine.dispatch(MascotPlaybackEvent.Resumed)
                MediaNotificationHelper.setPersistentAudioDelegate(this)
                MediaNotificationHelper.setControlDelegate(this)
                AudioService.startServiceSafely(getApplication())
                applySpeedAndPitch(forceApply = true)
                startProgressTracker()
                syncMediaNotification()
                publishHostSyncIfAllowed(
                    track = _nowPlaying.value,
                    isPlaying = true,
                    positionMs = exo.currentPosition.coerceAtLeast(0L),
                    speed = _playbackSpeed.value
                )
            } catch (_: Exception) {
                if (currentTrack != null) {
                    playMusic(currentTrack, recordHistory = false, initialSeekMs = _playbackPosition.value.coerceAtLeast(0L))
                }
            }
            return
        }
        val mp = mediaPlayer
        if (mp != null) {
            if (!isMediaPlayerPrepared) {
                if (currentTrack != null) {
                    playMusic(currentTrack, recordHistory = false, initialSeekMs = _playbackPosition.value.coerceAtLeast(0L))
                }
                return
            }
            try {
                if (!mp.isPlaying) {
                    requestSystemAudioFocus()
                    applyChannelVolumeMultiplier(1.0f)
                    mp.start()
                }
                _isPlaying.value = true
                mascotStateMachine.dispatch(MascotPlaybackEvent.Resumed)
                MediaNotificationHelper.setPersistentAudioDelegate(this)
                MediaNotificationHelper.setControlDelegate(this)
                AudioService.startServiceSafely(getApplication())
                applySpeedAndPitch(forceApply = true)
                startProgressTracker()
                syncMediaNotification()
                publishHostSyncIfAllowed(
                    track = _nowPlaying.value,
                    isPlaying = true,
                    positionMs = _playbackPosition.value,
                    speed = _playbackSpeed.value
                )
            } catch (_: Exception) {
                if (currentTrack != null) {
                    playMusic(currentTrack, recordHistory = false, initialSeekMs = _playbackPosition.value.coerceAtLeast(0L))
                }
            }
        } else if (currentTrack != null) {
            val resumePos = _playbackPosition.value.takeIf { it > 0L } ?: -1L
            playMusic(currentTrack, recordHistory = false, initialSeekMs = resumePos)
        }
    }

    fun togglePlayPause() {
        val exoPlaying = try { bgExoPlayer?.isPlaying == true } catch (_: Exception) { false }
        val mpPlaying = isMediaPlayerPrepared && try { mediaPlayer?.isPlaying == true } catch (_: Exception) { false }
        val currentlyPlaying = _isPlaying.value || exoPlaying || mpPlaying
        resumeOnAudioFocusGain = false
        if (currentlyPlaying) {
            pauseMusicInternal(abandonFocus = true)
        } else {
            resumeMusicInternal()
        }
    }

    fun seekTo(positionMs: Long) {
        val exoDur = bgExoPlayer?.duration?.takeIf { it > 0L }
        val dur = _nowPlaying.value?.duration?.takeIf { it > 0L }
            ?: exoDur
            ?: (if (isMediaPlayerPrepared) mediaPlayer?.duration?.toLong()?.coerceAtLeast(1L) else null)
            ?: 180_000L
        val prevPos = _playbackPosition.value
        val clamped = positionMs.coerceIn(0L, dur)
        _playbackPosition.value = clamped
        mascotStateMachine.dispatch(MascotPlaybackEvent.SeekScrub(forward = clamped >= prevPos))
        val exo = bgExoPlayer
        if (exo != null) {
            try {
                exo.seekTo(clamped)
            } catch (_: Exception) {
            }
        } else if (isMediaPlayerPrepared) {
            mediaPlayer?.let { mp ->
                try {
                    mp.seekTo(clamped.toInt())
                } catch (_: Exception) {
                }
            }
        }
        syncMediaNotification()
        publishHostSyncIfAllowed(
            track = _nowPlaying.value,
            isPlaying = _isPlaying.value,
            positionMs = clamped,
            speed = _playbackSpeed.value
        )
        _nowPlaying.value?.let { currentItem ->
            if (_isVaultAudioSession.value || isVaultTrackedItem(currentItem)) {
                VaultCryptoStorageEngine.savePrivateProgress(getApplication(), currentItem.id, clamped)
            } else {
                viewModelScope.launch {
                    repository.saveProgress(currentItem.id, clamped)
                }
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clampedSpeed = speed.coerceIn(0.25f, 4.0f)
        _playbackSpeed.value = clampedSpeed
        mascotStateMachine.dispatch(MascotPlaybackEvent.SpeedChanged(clampedSpeed))
        applySpeedAndPitch(forceApply = true)
        if (_nowPlaying.value != null) {
            syncMediaNotification()
        }
        publishHostSyncIfAllowed(
            track = _nowPlaying.value,
            isPlaying = _isPlaying.value,
            positionMs = _playbackPosition.value,
            speed = _playbackSpeed.value
        )
    }

    fun applyPitchPreset(name: String, speed: Float, pitch: Float) {
        _activePitchPreset.value = name
        _playbackSpeed.value = speed
        _playbackPitch.value = pitch
        mascotStateMachine.dispatch(MascotPlaybackEvent.SpeedChanged(speed))
        applySpeedAndPitch(forceApply = true)
    }

    private fun applySpeedAndPitch(tempSpeedMultiplier: Float = 1.0f, forceApply: Boolean = false) {
        val effectiveSpeed = (_playbackSpeed.value * tempSpeedMultiplier).coerceIn(0.25f, 4.0f)
        val effectivePitch = _playbackPitch.value.coerceIn(0.5f, 2.0f)
        val exo = bgExoPlayer
        if (exo != null) {
            try {
                if (
                    !forceApply &&
                    abs(effectiveSpeed - lastAppliedEffectiveSpeed) < 0.004f &&
                    abs(effectivePitch - lastAppliedEffectivePitch) < 0.004f
                ) {
                    return
                }
                exo.playbackParameters = PlaybackParameters(effectiveSpeed, effectivePitch)
                lastAppliedEffectiveSpeed = effectiveSpeed
                lastAppliedEffectivePitch = effectivePitch
            } catch (_: Exception) {
            }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && isMediaPlayerPrepared) {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) {
                    try {
                        if (
                            !forceApply &&
                            abs(effectiveSpeed - lastAppliedEffectiveSpeed) < 0.004f &&
                            abs(effectivePitch - lastAppliedEffectivePitch) < 0.004f
                        ) {
                            return
                        }
                        val params = PlaybackParams().apply {
                            this.speed = effectiveSpeed
                            this.pitch = effectivePitch
                        }
                        mp.playbackParams = params
                        lastAppliedEffectiveSpeed = effectiveSpeed
                        lastAppliedEffectivePitch = effectivePitch
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    fun toggle200Boost() {
        set200Boost(!_is200BoostEnabled.value)
    }

    fun toggle200VolumeBoost() = toggle200Boost()

    fun set200Boost(enabled: Boolean) {
        _is200BoostEnabled.value = enabled
        _audioVolumePercent.value = if (enabled) 200 else readCurrentSystemVolumePercent()
        applyLoudnessBoost()
    }

    private fun applyLoudnessBoost() {
        applyLoudnessBoostCustomGain(if (_is200BoostEnabled.value) 1500 else 0)
    }

    private fun applyLoudnessBoostCustomGain(gainMb: Int) {
        val sessionId = activeAudioSessionId() ?: return
        try {
            if (loudnessEnhancer == null) {
                loudnessEnhancer = LoudnessEnhancer(sessionId)
            }
            loudnessEnhancer?.setTargetGain(gainMb)
            loudnessEnhancer?.enabled = gainMb > 0
        } catch (_: Exception) {
        }
    }

    fun toggleAbRepeatPoint() {
        val current = _playbackPosition.value
        when {
            _abPointAMs.value == null -> _abPointAMs.value = current
            _abPointBMs.value == null && current > (_abPointAMs.value ?: 0L) + 1000L -> _abPointBMs.value = current
            else -> {
                _abPointAMs.value = null
                _abPointBMs.value = null
            }
        }
    }

    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        _sleepTimerMinutes.value = minutes
        if (minutes <= 0) {
            _sleepTimerRemainingMs.value = 0L
            return
        }
        val totalDurationMs = minutes * 60_000L
        val targetEndEpochMs = System.currentTimeMillis() + totalDurationMs
        _sleepTimerRemainingMs.value = totalDurationMs
        sleepTimerJob = viewModelScope.launch {
            while (true) {
                val remMs = (targetEndEpochMs - System.currentTimeMillis()).coerceAtLeast(0L)
                _sleepTimerRemainingMs.value = remMs
                _sleepTimerMinutes.value = ((remMs + 59_999L) / 60_000L).toInt()
                if (remMs <= 0L) break
                delay(100L)
            }
            _sleepTimerRemainingMs.value = 0L
            _sleepTimerMinutes.value = 0
            if (_isPlaying.value) {
                togglePlayPause()
            }
        }
    }

    private fun stopPlaybackAtQueueEnd() {
        progressJob?.cancel()
        _isPlaying.value = false
        _isDjCrossfadingNow.value = false
        _playbackPosition.value = 0L
        try {
            bgExoPlayer?.let { exo ->
                exo.playWhenReady = false
                exo.pause()
                exo.seekTo(0L)
            }
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.pause()
                if (isMediaPlayerPrepared) mp.seekTo(0)
            }
        } catch (_: Exception) {
        }
        applyChannelVolumeMultiplier(1.0f)
        applySpeedAndPitch(tempSpeedMultiplier = 1.0f, forceApply = true)
        abandonSystemAudioFocus()
        mascotStateMachine.dispatch(MascotPlaybackEvent.Stopped)
        syncMediaNotification()
        publishHostSyncIfAllowed(
            track = _nowPlaying.value,
            isPlaying = false,
            positionMs = 0L,
            speed = _playbackSpeed.value
        )
    }

    fun playNext(fromAutoCompletion: Boolean = false) {
        MediaNotificationHelper.isSessionStoppedByUser = false
        val restoredFallback = if (_nowPlaying.value == null) restoreSnapshotTrackSynchronouslyIfNeeded() else null
        val currentList = getActiveAudioPool()
        if (currentList.isEmpty()) {
            if (restoredFallback != null && restoredFallback.path.isNotBlank()) {
                mascotStateMachine.dispatch(MascotPlaybackEvent.SkipNext)
                playMusic(restoredFallback, recordHistory = false, emitMascotPlayEvent = false)
            }
            return
        }
        val current = _nowPlaying.value ?: restoredFallback

        // Repeat One mode: replay current song cleanly from 00:00 when track finishes naturally
        if (fromAutoCompletion && _repeatMode.value == 2 && current != null) {
            mascotStateMachine.dispatch(MascotPlaybackEvent.RepeatCycled(2))
            playMusic(current, recordHistory = false, initialSeekMs = 0L, emitMascotPlayEvent = false)
            return
        }

        // True Fisher-Yates Non-Repeating Shuffle Queue
        if (_isShuffleMode.value && currentList.size > 1) {
            val validIds = currentList.map { it.id }.toSet()
            unplayedShuffleIds.retainAll(validIds)
            unplayedShuffleIds.remove(current?.id)

            if (unplayedShuffleIds.isEmpty()) {
                if (fromAutoCompletion && _repeatMode.value == 0) {
                    // Order mode finished all tracks in shuffle deck
                    stopPlaybackAtQueueEnd()
                    return
                }
                refillShuffleDeck(currentList, current?.id)
            }

            val nextId = unplayedShuffleIds.removeFirstOrNull()
            val nextTrack = currentList.firstOrNull { it.id == nextId }
                ?: currentList.firstOrNull { it.id != current?.id }
                ?: currentList.first()
            mascotStateMachine.dispatch(MascotPlaybackEvent.SkipNext)
            playMusic(nextTrack, recordHistory = true, emitMascotPlayEvent = false)
            return
        }

        val currentIndex = currentList.indexOfFirst { it.id == current?.id }
        if (currentIndex != -1 && currentIndex < currentList.size - 1) {
            mascotStateMachine.dispatch(MascotPlaybackEvent.SkipNext)
            playMusic(currentList[currentIndex + 1], recordHistory = true, emitMascotPlayEvent = false)
        } else {
            if (fromAutoCompletion && _repeatMode.value == 0) {
                // Stop at end of list when Repeat is Off (Order Mode)
                stopPlaybackAtQueueEnd()
            } else {
                mascotStateMachine.dispatch(MascotPlaybackEvent.SkipNext)
                playMusic(currentList.first(), recordHistory = true, emitMascotPlayEvent = false)
            }
        }
    }

    fun playPrevious() {
        MediaNotificationHelper.isSessionStoppedByUser = false
        val restoredFallback = if (_nowPlaying.value == null) restoreSnapshotTrackSynchronouslyIfNeeded() else null
        val currentList = getActiveAudioPool()
        val current = _nowPlaying.value ?: restoredFallback

        // Standard audio player rule: if played past 3.5 seconds, Previous restarts current track from 00:00
        val currentPosMs = try {
            bgExoPlayer?.currentPosition
                ?: mediaPlayer?.takeIf { isMediaPlayerPrepared }?.currentPosition?.toLong()
                ?: _playbackPosition.value
        } catch (_: Exception) {
            _playbackPosition.value
        }.coerceAtLeast(0L)
        if (current != null && currentPosMs > 3_500L) {
            mascotStateMachine.dispatch(MascotPlaybackEvent.SkipPrevious)
            if (bgExoPlayer == null && mediaPlayer == null) {
                playMusic(current, recordHistory = false, initialSeekMs = 0L, emitMascotPlayEvent = false)
            } else {
                seekTo(0L)
                if (!_isPlaying.value) {
                    resumeMusicInternal()
                }
            }
            return
        }

        if (currentList.isEmpty()) {
            if (restoredFallback != null && restoredFallback.path.isNotBlank()) {
                mascotStateMachine.dispatch(MascotPlaybackEvent.SkipPrevious)
                playMusic(restoredFallback, recordHistory = false, initialSeekMs = 0L, emitMascotPlayEvent = false)
            }
            return
        }

        while (playedHistoryIds.isNotEmpty()) {
            val prevId = playedHistoryIds.removeLast()
            val prevItem = currentList.firstOrNull { it.id == prevId }
            if (prevItem != null && prevItem.id != current?.id) {
                mascotStateMachine.dispatch(MascotPlaybackEvent.SkipPrevious)
                playMusic(prevItem, recordHistory = false, initialSeekMs = 0L, emitMascotPlayEvent = false)
                return
            }
        }

        val currentIndex = currentList.indexOfFirst { it.id == current?.id }
        mascotStateMachine.dispatch(MascotPlaybackEvent.SkipPrevious)
        if (currentIndex > 0) {
            playMusic(currentList[currentIndex - 1], recordHistory = false, initialSeekMs = 0L, emitMascotPlayEvent = false)
        } else if (_repeatMode.value == 0) {
            // In Repeat OFF / Order mode, Track #1 stays on Track #1 and restarts cleanly from 00:00
            playMusic(currentList.first(), recordHistory = false, initialSeekMs = 0L, emitMascotPlayEvent = false)
        } else {
            playMusic(currentList.last(), recordHistory = false, initialSeekMs = 0L, emitMascotPlayEvent = false)
        }
    }

    private fun startProgressTracker() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            var lastSavedDbMs = 0L
            var lastCustomNotifTickMs = 0L
            while (mediaPlayer?.isPlaying == true || bgExoPlayer?.isPlaying == true) {
                val exo = bgExoPlayer
                val currentPos = if (exo != null) {
                    exo.currentPosition.coerceAtLeast(0L)
                } else {
                    mediaPlayer?.currentPosition?.toLong() ?: 0L
                }
                val totalDur = _nowPlaying.value?.duration?.takeIf { it > 0L }
                    ?: (exo?.duration?.takeIf { it > 0L })
                    ?: (mediaPlayer?.duration?.toLong()?.coerceAtLeast(0L) ?: 0L)
                _playbackPosition.value = currentPos

                // 5-Second DJ Crossfade / Slow Fade-Out & Fade-In Engine
                if (_djCrossfadeEnabled.value && totalDur > 12_000L) {
                    val remainingMs = (totalDur - currentPos).coerceAtLeast(0L)
                    when {
                        remainingMs in 1L..5000L -> {
                            _isDjCrossfadingNow.value = true
                            val fadeFraction = (remainingMs.toFloat() / 5000f).coerceIn(0.18f, 1.0f)
                            applyChannelVolumeMultiplier(fadeFraction)
                            val slowDownFactor = 0.88f + (0.12f * fadeFraction)
                            applySpeedAndPitch(tempSpeedMultiplier = slowDownFactor)
                        }
                        currentPos in 0L..2200L -> {
                            _isDjCrossfadingNow.value = true
                            val fadeInFraction = (0.24f + (currentPos.toFloat() / 2200f) * 0.76f).coerceIn(0.24f, 1.0f)
                            applyChannelVolumeMultiplier(fadeInFraction)
                            applySpeedAndPitch(tempSpeedMultiplier = 1.0f)
                        }
                        else -> {
                            if (_isDjCrossfadingNow.value) {
                                _isDjCrossfadingNow.value = false
                                applyChannelVolumeMultiplier(1.0f)
                                applySpeedAndPitch(tempSpeedMultiplier = 1.0f)
                            }
                        }
                    }
                } else if (_isDjCrossfadingNow.value) {
                    _isDjCrossfadingNow.value = false
                    applyChannelVolumeMultiplier(1.0f)
                    applySpeedAndPitch(tempSpeedMultiplier = 1.0f, forceApply = true)
                }

                // Check A-B Repeat loop
                val pointA = _abPointAMs.value
                val pointB = _abPointBMs.value
                if (pointA != null && pointB != null && currentPos >= pointB) {
                    if (exo != null) {
                        exo.seekTo(pointA)
                    } else {
                        mediaPlayer?.seekTo(pointA.toInt())
                    }
                }

                val nowElapsed = android.os.SystemClock.elapsedRealtime()
                val ecoMode = com.example.helpers.HybridPerformanceGuard.isEcoModeActive(getApplication())
                val notifIntervalMs = if (isAppInBackground) 10_000L else 6_000L
                // Live Custom Notification Progress Bar Update (built-in battery-smart throttling)
                if (nowElapsed - lastCustomNotifTickMs >= notifIntervalMs) {
                    val activeStyle = NotificationStyleStudio.getSavedStyle(getApplication())
                    if (!activeStyle.isNativeSystemMediaStyle && !isForegroundVideoActive.value) {
                        lastCustomNotifTickMs = nowElapsed
                        syncMediaNotification()
                    }
                }

                // Throttle disk SharedPreferences & Room DB writes to every 8,000ms for lower flash I/O & battery use
                if (nowElapsed - lastSavedDbMs >= 8_000L) {
                    lastSavedDbMs = nowElapsed
                    _nowPlaying.value?.let {
                        if (_isVaultAudioSession.value || isVaultTrackedItem(it)) {
                            VaultCryptoStorageEngine.savePrivateProgress(getApplication(), it.id, currentPos)
                        } else {
                            prefs.edit()
                                .putString("last_played_music_id", it.id)
                                .putLong("last_played_music_pos_ms", currentPos)
                                .apply()
                            repository.saveProgress(it.id, currentPos)
                        }
                    }
                }

                // Run beat/FFT fallback in foreground when visual features are active (skipped in background or during video)
                val wantSyntheticVisuals = !isAppInBackground &&
                    !_isForegroundVideoActive.value &&
                    (_visualizer3DEnabled.value || _companionEnabled.value)
                if (audioVisualizer == null && wantSyntheticVisuals) {
                    val bassBandBoost = (_equalizerBands.value.firstOrNull() ?: 50) / 100f
                    val bassBoostAdd = if (_bassBoostEnabled.value) 0.18f else 0f
                    val beatPhase = ((currentPos % 520L) / 520f) * Math.PI.toFloat()
                    val smoothEnvelope = (0.30f + kotlin.math.sin(beatPhase) * 0.34f + bassBandBoost * 0.22f + bassBoostAdd).coerceIn(0.18f, 1.0f)
                    _beatEnergy.value = smoothEnvelope
                    if (_visualizer3DEnabled.value) {
                        _visualizerFrequencies.value = List(16) { index ->
                            val multiplier = when (_equalizerPreset.value) {
                                "Bass Booster" -> if (index < 6) 1.6f else 0.8f
                                "Treble Booster" -> if (index > 10) 1.7f else 0.7f
                                "Vocal Booster" -> if (index in 5..11) 1.5f else 0.8f
                                "3D Surround" -> if (index % 2 == 0) 1.4f else 1.0f
                                else -> 1.0f
                            }
                            val bandEnvelope = (smoothEnvelope * 0.72f + (0.12f..0.48f).random() * 0.55f)
                            (bandEnvelope * multiplier).coerceIn(0.1f, 1.0f)
                        }
                    }
                }

                val needFastTick = _djCrossfadeEnabled.value || (_abPointAMs.value != null && _abPointBMs.value != null)
                val tickMs = when {
                    needFastTick -> 250L
                    isAppInBackground -> 2_500L
                    ecoMode -> 580L
                    else -> 480L
                }
                delay(tickMs)
            }
            _beatEnergy.value = 0.25f
            _visualizerFrequencies.value = List(16) { 0.1f }
        }
    }

    private fun attachAudioVisualizer(sessionId: Int) {
        try {
            if (sessionId == 0) return
            if (isAppInBackground || _isForegroundVideoActive.value || (!_visualizer3DEnabled.value && !_companionEnabled.value)) {
                audioVisualizer?.enabled = false
                return
            }
            val hasRecordAudio = ContextCompat.checkSelfPermission(
                getApplication(),
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasRecordAudio) {
                audioVisualizer = null
                return
            }
            audioVisualizer?.enabled = false
            audioVisualizer?.release()
            val minCapture = Visualizer.getCaptureSizeRange().firstOrNull()?.coerceAtLeast(128) ?: 128
            val vis = Visualizer(sessionId).apply {
                captureSize = minCapture
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            visualizer: Visualizer?,
                            waveform: ByteArray?,
                            samplingRate: Int
                        ) = Unit

                        override fun onFftDataCapture(
                            visualizer: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (fft == null || fft.size < 8) return
                            val bins = fft.size / 2
                            val bands = 16
                            var bassSum = 0f
                            var bassCount = 0
                            val wantBands = _visualizer3DEnabled.value
                            val outBands = if (wantBands) MutableList(bands) { 0.1f } else null
                            for (b in 0 until bands) {
                                if (!wantBands && b >= 4) break
                                val startIdx = ((b.toFloat() / bands) * (bins - 1)).toInt().coerceIn(1, bins - 1)
                                val endIdx = (((b + 1).toFloat() / bands) * (bins - 1)).toInt().coerceIn(startIdx + 1, bins)
                                var magSum = 0f
                                var count = 0
                                for (k in startIdx until endIdx) {
                                    val re = fft[k * 2].toFloat()
                                    val im = fft[k * 2 + 1].toFloat()
                                    magSum += kotlin.math.hypot(re, im)
                                    count++
                                }
                                val avgMag = if (count > 0) magSum / count else 0f
                                val normalized = (avgMag / 64f).coerceIn(0.08f, 1.0f)
                                if (outBands != null) {
                                    outBands[b] = normalized
                                }
                                if (b < 4) {
                                    bassSum += normalized
                                    bassCount++
                                }
                            }
                            val liveBass = if (bassCount > 0) (bassSum / bassCount).coerceIn(0.15f, 1.0f) else 0.45f
                            _beatEnergy.value = liveBass
                            if (outBands != null) {
                                _visualizerFrequencies.value = outBands
                            }
                        }
                    },
                    (Visualizer.getMaxCaptureRate() / 5).coerceAtLeast(1000),
                    false,
                    true
                )
                enabled = true
            }
            audioVisualizer = vis
        } catch (_: Throwable) {
            audioVisualizer = null
        }
    }

    private fun syncMediaNotification(isFavoriteOverride: Boolean? = null) {
        val current = _nowPlaying.value ?: return
        val isPrivateMasked = _isVaultAudioSession.value || isVaultTrackedItem(current)
        val dur = current.duration.takeIf { it > 0L }
            ?: bgExoPlayer?.duration?.takeIf { it > 0L }
            ?: (mediaPlayer?.duration?.toLong()?.coerceAtLeast(0L) ?: 0L)
        val isFav = if (isPrivateMasked) false else (isFavoriteOverride ?: favoriteItems.value.any { it.id == current.id })
        MediaNotificationHelper.showOrUpdateNotification(
            context = getApplication(),
            title = current.cleanTitle,
            subtitle = current.artist.ifBlank { if (current.isVideo) "Video Audio" else "Hybrid Audio" },
            mediaPath = current.path,
            isVideo = current.isVideo,
            isPlaying = _isPlaying.value,
            positionMs = _playbackPosition.value,
            durationMs = dur,
            playbackSpeed = _playbackSpeed.value,
            isShuffle = _isShuffleMode.value,
            repeatMode = _repeatMode.value,
            isFavorite = isFav,
            contentIntentActivity = com.example.MainActivity::class.java,
            mediaId = current.id,
            privateMask = isPrivateMasked
        )
    }

    override fun onNotificationPlayPause() {
        togglePlayPause()
    }

    override fun onNotificationPlay() {
        resumeOnAudioFocusGain = false
        resumeMusicInternal()
    }

    override fun onNotificationPause() {
        resumeOnAudioFocusGain = false
        pauseMusicInternal(abandonFocus = true)
    }

    override fun onNotificationRewind10s() {
        seekTo((_playbackPosition.value - 10_000L).coerceAtLeast(0L))
    }

    override fun onNotificationFastForward10s() {
        val dur = _nowPlaying.value?.duration?.takeIf { it > 0L } ?: Long.MAX_VALUE
        seekTo((_playbackPosition.value + 10_000L).coerceAtMost(dur))
    }

    override fun onNotificationNext() {
        playNext(fromAutoCompletion = false)
    }

    override fun onNotificationPrevious() {
        playPrevious()
    }

    override fun onNotificationSeekTo(positionMs: Long) {
        seekTo(positionMs)
    }

    override fun onNotificationToggleShuffle() {
        toggleShuffleMode()
    }

    override fun onNotificationToggleRepeat() {
        cycleRepeatMode()
    }

    override fun onNotificationToggleFavorite() {
        val current = _nowPlaying.value ?: restoreSnapshotTrackSynchronouslyIfNeeded() ?: return
        if (_isVaultAudioSession.value || isVaultTrackedItem(current)) return
        val nextFav = !favoriteItems.value.any { it.id == current.id }
        toggleFavorite(current)
        syncMediaNotification(isFavoriteOverride = nextFav)
    }

    override fun onNotificationCycleSpeed() {
        val steps = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val cur = _playbackSpeed.value
        val nextIdx = steps.indexOfFirst { kotlin.math.abs(it - cur) < 0.08f }
            .let { if (it < 0) 1 else (it + 1) % steps.size }
        setPlaybackSpeed(steps[nextIdx])
    }

    override fun onNotificationStop() {
        playbackSessionGeneration.incrementAndGet()
        resumeOnAudioFocusGain = false
        isMediaPlayerPrepared = false
        progressJob?.cancel()
        releaseAudioEffects()
        abandonSystemAudioFocus()
        releaseActiveAudioEngines()
        _isPlaying.value = false
        _isVaultAudioSession.value = false
        _nowPlaying.value = null
        _playbackPosition.value = 0L
        MediaNotificationHelper.cancelNotification(getApplication())
        AudioService.stopServiceCompletely(getApplication())
    }

    fun dismissBackgroundVideoAudio() {
        onNotificationStop()
    }

    fun isActivelyPlayingAudio(): Boolean {
        return _isPlaying.value || (isMediaPlayerPrepared && try {
            mediaPlayer?.isPlaying == true || bgExoPlayer?.isPlaying == true
        } catch (_: Exception) {
            false
        })
    }

    private fun ClosedFloatingPointRange<Float>.random(): Float {
        return (start + Math.random() * (endInclusive - start)).toFloat()
    }

    // --- Equalizer Controls ---
    fun selectEqualizerPreset(preset: String) = setEqualizerPreset(preset)

    fun setEqualizerPreset(preset: String) {
        _equalizerPreset.value = preset
        _equalizerBands.value = when (preset) {
            "Flat" -> listOf(50, 50, 50, 50, 50)
            "Bass Booster" -> listOf(88, 76, 50, 45, 45)
            "Treble Booster" -> listOf(45, 45, 55, 80, 90)
            "Vocal Booster" -> listOf(40, 65, 85, 70, 45)
            "3D Surround" -> listOf(80, 50, 75, 50, 85)
            "Heavy Metal" -> listOf(85, 60, 40, 75, 88)
            else -> listOf(50, 50, 50, 50, 50)
        }
        applyHardwareEqualizerAndBass()
    }

    fun updateEqualizerBand(bandIndex: Int, value: Int) = updateBandLevel(bandIndex, value)

    fun updateBandLevel(bandIndex: Int, value: Int) {
        val current = _equalizerBands.value.toMutableList()
        if (bandIndex in current.indices) {
            current[bandIndex] = value.coerceIn(0, 100)
            _equalizerBands.value = current
            _equalizerPreset.value = "Custom"
            applyHardwareEqualizerAndBass()
        }
    }

    fun toggleBassBoost() {
        _bassBoostEnabled.value = !_bassBoostEnabled.value
        applyHardwareEqualizerAndBass()
    }

    private fun applyHardwareEqualizerAndBass() {
        val sessionId = activeAudioSessionId() ?: return
        try {
            if (hardwareEqualizer == null) {
                hardwareEqualizer = Equalizer(0, sessionId).apply { enabled = true }
            }
            hardwareEqualizer?.let { eq ->
                val range = eq.bandLevelRange
                val minLevel = range[0].toInt()
                val maxLevel = range[1].toInt()
                val numBands = eq.numberOfBands.toInt().coerceAtMost(_equalizerBands.value.size)
                for (i in 0 until numBands) {
                    val pct = _equalizerBands.value[i].coerceIn(0, 100) / 100f
                    val levelMb = (minLevel + (maxLevel - minLevel) * pct).toInt().toShort()
                    eq.setBandLevel(i.toShort(), levelMb)
                }
            }
        } catch (_: Exception) {
        }

        try {
            if (hardwareBassBoost == null) {
                hardwareBassBoost = BassBoost(0, sessionId)
            }
            hardwareBassBoost?.let { bb ->
                bb.enabled = _bassBoostEnabled.value
                if (bb.strengthSupported) {
                    bb.setStrength(if (_bassBoostEnabled.value) 800.toShort() else 0.toShort())
                }
            }
        } catch (_: Exception) {
        }
    }

    // --- 7-Layer Security Fortress & Dual-PIN / Pattern / Stealth / Encrypted Vault Operations ---
    fun setupVaultPin(pin: String) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val pinHash = SecurityDefenseEngine.hashCredentialPbkdf2(pin)
            repository.setVaultPin(pinHash)
            val resolvedType = if (pin.length == 6) VaultLockType.PIN_6 else VaultLockType.PIN_4
            VaultSecurityPrefs.setLockType(ctx, resolvedType)
            _vaultLockType.value = resolvedType
            SecurityDefenseEngine.resetFailedPinAttempts(ctx)
            _vaultLockoutSeconds.value = 0
            _vaultPinSet.value = true
            _isDecoyVault.value = false
            _vaultUnlocked.value = true
            sawNotFaceDownBeforeFlip = false
            faceDownConsecutiveCount = 0
            updateShakeSensorRegistration()
        }
    }

    fun setupVaultPattern(nodes: List<Int>) {
        if (nodes.size < 4) return
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            VaultSecurityPrefs.savePattern(ctx, nodes)
            VaultSecurityPrefs.setLockType(ctx, VaultLockType.PATTERN)
            _vaultLockType.value = VaultLockType.PATTERN
            SecurityDefenseEngine.resetFailedPinAttempts(ctx)
            _vaultLockoutSeconds.value = 0
            _vaultPinSet.value = true
            _isDecoyVault.value = false
            _vaultUnlocked.value = true
            sawNotFaceDownBeforeFlip = false
            faceDownConsecutiveCount = 0
            updateShakeSensorRegistration()
        }
    }

    private fun handleFailedVaultAttempt(maskedHint: String) {
        val ctx = getApplication<Application>()
        triggerDoubleShakeVibration(isSingleTick = false)
        SecurityDefenseEngine.recordFailedPinAttempt(ctx, maskedHint)
        _intruderLogs.value = SecurityDefenseEngine.getIntruderLogs(ctx)
        if (_vaultIntruderSelfieEnabled.value && com.example.helpers.IntruderSelfieHelper.hasCameraPermission(ctx)) {
            _vaultIntruderCaptureNonce.value = _vaultIntruderCaptureNonce.value + 1L
        }
        val remainingLockout = SecurityDefenseEngine.getLockoutRemainingSeconds(ctx)
        if (remainingLockout > 0) {
            _vaultLockoutSeconds.value = remainingLockout
            startVaultLockoutCountdown()
        }
    }

    fun attachIntruderSelfiePhoto(photoPath: String) {
        SecurityDefenseEngine.attachPhotoToLatestIntruderLog(getApplication(), photoPath)
        _intruderLogs.value = SecurityDefenseEngine.getIntruderLogs(getApplication())
    }

    fun verifyVaultPin(pin: String, onResult: (Boolean) -> Unit = {}) {
        val ctx = getApplication<Application>()
        val lockout = SecurityDefenseEngine.getLockoutRemainingSeconds(ctx)
        if (lockout > 0) {
            _vaultLockoutSeconds.value = lockout
            startVaultLockoutCountdown()
            onResult(false)
            return
        }
        if (VaultSecurityPrefs.isCustomOrDefaultDecoyPin(ctx, pin)) {
            SecurityDefenseEngine.resetFailedPinAttempts(ctx)
            _isDecoyVault.value = true
            _vaultUnlocked.value = true
            sawNotFaceDownBeforeFlip = false
            faceDownConsecutiveCount = 0
            updateShakeSensorRegistration()
            onResult(true)
            return
        }
        viewModelScope.launch {
            val storedHash = repository.getVaultPinHash()
            val matched = SecurityDefenseEngine.verifyCredential(
                raw = pin,
                storedHash = storedHash,
                legacySaltedSha256Input = pin,
                legacyPlainHashInput = pin
            )
            if (matched) {
                if (!SecurityDefenseEngine.isModernCredentialHash(storedHash)) {
                    runCatching { repository.setVaultPin(SecurityDefenseEngine.hashCredentialPbkdf2(pin)) }
                }
                SecurityDefenseEngine.resetFailedPinAttempts(ctx)
                _vaultLockoutSeconds.value = 0
                _isDecoyVault.value = false
                _vaultUnlocked.value = true
                sawNotFaceDownBeforeFlip = false
                faceDownConsecutiveCount = 0
                updateShakeSensorRegistration()
                onResult(true)
            } else {
                handleFailedVaultAttempt(pin)
                onResult(false)
            }
        }
    }

    fun verifyVaultPattern(nodes: List<Int>, onResult: (Boolean) -> Unit = {}) {
        val ctx = getApplication<Application>()
        val lockout = SecurityDefenseEngine.getLockoutRemainingSeconds(ctx)
        if (lockout > 0) {
            _vaultLockoutSeconds.value = lockout
            startVaultLockoutCountdown()
            onResult(false)
            return
        }
        if (VaultSecurityPrefs.verifyPattern(ctx, nodes)) {
            SecurityDefenseEngine.resetFailedPinAttempts(ctx)
            _vaultLockoutSeconds.value = 0
            _isDecoyVault.value = false
            _vaultUnlocked.value = true
            sawNotFaceDownBeforeFlip = false
            faceDownConsecutiveCount = 0
            updateShakeSensorRegistration()
            onResult(true)
        } else {
            handleFailedVaultAttempt("Pattern (${nodes.size} nodes)")
            onResult(false)
        }
    }

    fun unlockVaultViaBiometric() {
        val ctx = getApplication<Application>()
        SecurityDefenseEngine.resetFailedPinAttempts(ctx)
        _vaultLockoutSeconds.value = 0
        _isDecoyVault.value = false
        _vaultUnlocked.value = true
        sawNotFaceDownBeforeFlip = false
        faceDownConsecutiveCount = 0
        updateShakeSensorRegistration()
    }

    private fun startVaultLockoutCountdown() {
        lockoutTimerJob?.cancel()
        lockoutTimerJob = viewModelScope.launch {
            while (true) {
                val rem = SecurityDefenseEngine.getLockoutRemainingSeconds(getApplication())
                _vaultLockoutSeconds.value = rem
                if (rem <= 0) break
                delay(1000L)
            }
        }
    }

    fun clearIntruderLogs() {
        SecurityDefenseEngine.clearIntruderLogs(getApplication())
        _intruderLogs.value = emptyList()
    }

    fun toggleGlobalFlagSecure() {
        val next = !_globalFlagSecure.value
        _globalFlagSecure.value = next
        prefs.edit().putBoolean("security_global_flag_secure", next).apply()
    }

    fun toggleAutoLockOnMinimize() {
        val next = !_autoLockOnMinimize.value
        _autoLockOnMinimize.value = next
        prefs.edit().putBoolean("security_auto_lock_minimize", next).apply()
        val timeout = if (next) VaultAutoLockTimeout.IMMEDIATE else VaultAutoLockTimeout.NEVER
        _vaultAutoLockTimeout.value = timeout
        VaultSecurityPrefs.setAutoLockTimeout(getApplication(), timeout)
    }

    fun setVaultAutoLockTimeout(timeout: VaultAutoLockTimeout) {
        _vaultAutoLockTimeout.value = timeout
        VaultSecurityPrefs.setAutoLockTimeout(getApplication(), timeout)
        val enabled = timeout != VaultAutoLockTimeout.NEVER
        _autoLockOnMinimize.value = enabled
        prefs.edit().putBoolean("security_auto_lock_minimize", enabled).apply()
    }

    fun setVaultLockType(type: VaultLockType) {
        _vaultLockType.value = type
        VaultSecurityPrefs.setLockType(getApplication(), type)
    }

    fun toggleVaultBiometric() {
        val next = !_vaultBiometricEnabled.value
        _vaultBiometricEnabled.value = next
        VaultSecurityPrefs.setBiometricEnabled(getApplication(), next)
    }

    fun toggleVaultStealthCalculator() {
        val next = !_vaultStealthCalcEnabled.value
        _vaultStealthCalcEnabled.value = next
        VaultSecurityPrefs.setStealthCalculatorEnabled(getApplication(), next)
    }

    fun toggleVaultFlipToLock() {
        val next = !_vaultFlipToLockEnabled.value
        _vaultFlipToLockEnabled.value = next
        VaultSecurityPrefs.setFlipToLockEnabled(getApplication(), next)
        sawNotFaceDownBeforeFlip = false
        faceDownConsecutiveCount = 0
        updateShakeSensorRegistration()
    }

    fun setVaultIntruderSelfieEnabled(enabled: Boolean) {
        _vaultIntruderSelfieEnabled.value = enabled
        VaultSecurityPrefs.setIntruderSelfieEnabled(getApplication(), enabled)
    }

    fun setCustomDecoyPin(decoyPin: String): Boolean {
        val clean = decoyPin.trim()
        if (clean.length !in listOf(4, 6) || !clean.all { it.isDigit() }) return false
        VaultSecurityPrefs.setCustomDecoyPin(getApplication(), clean)
        return true
    }

    fun hasCustomDecoyPin(): Boolean = VaultSecurityPrefs.hasCustomDecoyPin(getApplication())

    fun hasVaultPatternConfigured(): Boolean = VaultSecurityPrefs.hasPatternConfigured(getApplication())

    fun togglePanicShakeVaultLock() {
        val next = !_panicShakeVaultLock.value
        _panicShakeVaultLock.value = next
        prefs.edit().putBoolean("security_panic_shake_lock", next).apply()
        updateShakeSensorRegistration()
    }

    fun onAppResumedToForeground() {
        isAppInBackground = false
        autoLockDelayJob?.cancel()
        if (_vaultUnlocked.value && backgroundedAtElapsedMs > 0L) {
            val timeout = _vaultAutoLockTimeout.value
            if (timeout != VaultAutoLockTimeout.NEVER) {
                val elapsed = SystemClock.elapsedRealtime() - backgroundedAtElapsedMs
                if (elapsed >= timeout.delayMs) {
                    lockVault()
                }
            }
        }
        backgroundedAtElapsedMs = 0L
        updateShakeSensorRegistration()
        syncVisualizerPowerState()
    }

    fun onAppMinimizedToBackground() {
        isAppInBackground = true
        try {
            audioVisualizer?.enabled = false
        } catch (_: Exception) {
        }
        updateShakeSensorRegistration()
        if (_vaultUnlocked.value) {
            val timeout = _vaultAutoLockTimeout.value
            when (timeout) {
                VaultAutoLockTimeout.IMMEDIATE -> lockVault()
                VaultAutoLockTimeout.NEVER -> Unit
                else -> {
                    backgroundedAtElapsedMs = SystemClock.elapsedRealtime()
                    autoLockDelayJob?.cancel()
                    autoLockDelayJob = viewModelScope.launch {
                        delay(timeout.delayMs)
                        if (isAppInBackground && _vaultUnlocked.value) {
                            lockVault()
                        }
                    }
                }
            }
        }
    }

    fun lockVault() {
        autoLockDelayJob?.cancel()
        _vaultUnlocked.value = false
        _isDecoyVault.value = false
        sawNotFaceDownBeforeFlip = false
        faceDownConsecutiveCount = 0
        val current = _nowPlaying.value
        if (current != null && (_isVaultAudioSession.value || isVaultTrackedItem(current))) {
            onNotificationStop()
        }
        updateShakeSensorRegistration()
    }

    fun toggleVaultLock(mediaItem: MediaItem) {
        val currentlyPrivate = isVaultTrackedItem(mediaItem)
        if (currentlyPrivate) {
            unlockItemsFromVault(listOf(mediaItem))
        } else {
            lockItemsInVault(listOf(mediaItem))
        }
    }

    fun lockItemsInVault(
        items: List<MediaItem>,
        targetVaultFolder: String = VaultCryptoStorageEngine.DEFAULT_VAULT_FOLDER,
        onDone: (Int) -> Unit = {}
    ) {
        if (items.isEmpty()) {
            onDone(0)
            return
        }
        val app = getApplication<Application>()
        val idsToLock = items.map { it.id }.distinct()
        idsToLock.forEach { pendingVaultLocks[it] = true }
        _privateVaultIds.value = _privateVaultIds.value + idsToLock
        recomputeFilteredMediaLists()
        val playing = _nowPlaying.value
        if (playing != null && playing.id in idsToLock && !_vaultUnlocked.value) {
            onNotificationStop()
        }

        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                VaultCryptoStorageEngine.lockPublicMediaItems(app, items, targetVaultFolder)
            }.getOrNull()
            runCatching {
                repository.encryptBatchToVault(idsToLock)
                idsToLock.forEach { pendingVaultLocks.remove(it) }
                refreshVaultManifestSnapshot()
                val synced = repository.getPrivateIdsSnapshot().toMutableSet()
                VaultCryptoStorageEngine.getManifestEntries(app).forEach { synced.add(it.id) }
                pendingVaultLocks.forEach { (id, lock) ->
                    if (lock) synced.add(id) else synced.remove(id)
                }
                _privateVaultIds.value = synced
            }
            val pendingOsItems = result?.itemsRequiringOsDeleteConfirmation.orEmpty()
            val pendingIntent = if (pendingOsItems.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                PermanentDeleteHelper.createSystemPermanentDeleteRequest(app, pendingOsItems)
            } else {
                null
            }
            withContext(Dispatchers.Main) {
                recomputeFilteredMediaLists()
                if (pendingIntent != null) {
                    _vaultPendingDeleteIntent.value = pendingIntent
                }
                onDone(result?.lockedEntries?.size ?: idsToLock.size)
            }
        }
    }

    fun importUrisToVault(
        uris: List<Uri>,
        mediaKind: VaultMediaKind,
        targetVaultFolder: String = VaultCryptoStorageEngine.DEFAULT_VAULT_FOLDER,
        onDone: (Int) -> Unit = {}
    ) {
        if (uris.isEmpty()) {
            onDone(0)
            return
        }
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val imported = runCatching {
                VaultCryptoStorageEngine.importPickedUrisToVault(app, uris, mediaKind, targetVaultFolder)
            }.getOrDefault(emptyList())
            refreshVaultManifestSnapshot()
            val synced = _privateVaultIds.value.toMutableSet()
            imported.forEach { synced.add(it.id) }
            _privateVaultIds.value = synced
            withContext(Dispatchers.Main) {
                recomputeFilteredMediaLists()
                onDone(imported.size)
            }
        }
    }

    fun unlockItemsFromVault(items: List<MediaItem>, onDone: (Int) -> Unit = {}) {
        if (items.isEmpty()) {
            onDone(0)
            return
        }
        val app = getApplication<Application>()
        val idsToUnlock = items.map { it.id }.distinct()
        idsToUnlock.forEach { pendingVaultLocks[it] = false }
        _privateVaultIds.value = _privateVaultIds.value - idsToUnlock.toSet()
        recomputeFilteredMediaLists()

        val playing = _nowPlaying.value
        if (playing != null && playing.id in idsToUnlock) {
            onNotificationStop()
        }

        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                VaultCryptoStorageEngine.unlockEntriesFromVault(app, idsToUnlock)
            }
            val stillInManifestIds = runCatching {
                VaultCryptoStorageEngine.getManifestEntries(app).map { it.id }.toSet()
            }.getOrDefault(emptySet())
            val actuallyUnlockedIds = idsToUnlock.filterNot { it in stillInManifestIds }
            runCatching {
                if (actuallyUnlockedIds.isNotEmpty()) {
                    repository.decryptBatchFromVault(actuallyUnlockedIds)
                }
                idsToUnlock.forEach { pendingVaultLocks.remove(it) }
                refreshVaultManifestSnapshot()
                val synced = repository.getPrivateIdsSnapshot().toMutableSet()
                VaultCryptoStorageEngine.getManifestEntries(app).forEach { synced.add(it.id) }
                pendingVaultLocks.forEach { (id, lock) ->
                    if (lock) synced.add(id) else synced.remove(id)
                }
                _privateVaultIds.value = synced
            }
            withContext(Dispatchers.Main) {
                recomputeFilteredMediaLists()
                loadMedia(forceRefresh = true)
                onDone(actuallyUnlockedIds.size)
            }
        }
    }

    fun moveVaultItemsToRecycleBin(items: List<MediaItem>, onDone: (Int) -> Unit = {}) {
        if (items.isEmpty()) {
            onDone(0)
            return
        }
        val app = getApplication<Application>()
        val ids = items.map { it.id }.distinct()
        val playing = _nowPlaying.value
        if (playing != null && playing.id in ids) {
            onNotificationStop()
        }
        viewModelScope.launch(Dispatchers.IO) {
            val manifestIds = VaultCryptoStorageEngine.getManifestEntries(app).map { it.id }.toSet()
            val encryptedTargets = ids.filter { it in manifestIds }
            val legacyTargets = items.filter { it.id !in manifestIds }
            var movedCount = 0
            if (encryptedTargets.isNotEmpty()) {
                movedCount += VaultCryptoStorageEngine.moveVaultEntriesToRecycleBin(app, encryptedTargets)
            }
            if (legacyTargets.isNotEmpty()) {
                runCatching { repository.decryptBatchFromVault(legacyTargets.map { it.id }) }
                PermanentDeleteHelper.moveBatchToRecycleBin(app, legacyTargets.map { it.copy(isPrivate = true) })
                movedCount += legacyTargets.size
            }
            refreshVaultManifestSnapshot()
            val synced = repository.getPrivateIdsSnapshot().toMutableSet()
            VaultCryptoStorageEngine.getManifestEntries(app).forEach { synced.add(it.id) }
            _privateVaultIds.value = synced
            withContext(Dispatchers.Main) {
                recomputeFilteredMediaLists()
                onDone(movedCount)
            }
        }
    }

    fun restoreVaultTrashItems(items: List<MediaItem>, onDone: (Int) -> Unit = {}) {
        if (items.isEmpty()) {
            onDone(0)
            return
        }
        val app = getApplication<Application>()
        val ids = items.map { it.id }.distinct()
        viewModelScope.launch(Dispatchers.IO) {
            val restored = VaultCryptoStorageEngine.restoreVaultTrashEntries(app, ids)
            refreshVaultManifestSnapshot()
            val synced = repository.getPrivateIdsSnapshot().toMutableSet()
            VaultCryptoStorageEngine.getManifestEntries(app).forEach { synced.add(it.id) }
            _privateVaultIds.value = synced
            withContext(Dispatchers.Main) {
                recomputeFilteredMediaLists()
                onDone(restored)
            }
        }
    }

    fun deleteVaultTrashItemsPermanently(items: List<MediaItem>, onDone: (Int) -> Unit = {}) {
        if (items.isEmpty()) {
            onDone(0)
            return
        }
        val app = getApplication<Application>()
        val ids = items.map { it.id }.distinct()
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = VaultCryptoStorageEngine.deleteVaultTrashEntriesPermanently(app, ids)
            refreshVaultManifestSnapshot()
            withContext(Dispatchers.Main) {
                onDone(deleted)
            }
        }
    }

    fun deleteVaultItemsPermanently(items: List<MediaItem>, onDone: (Int) -> Unit = {}) {
        if (items.isEmpty()) {
            onDone(0)
            return
        }
        val app = getApplication<Application>()
        val ids = items.map { it.id }.distinct()
        val playing = _nowPlaying.value
        if (playing != null && playing.id in ids) {
            onNotificationStop()
        }
        viewModelScope.launch(Dispatchers.IO) {
            val manifestIds = VaultCryptoStorageEngine.getManifestEntries(app).map { it.id }.toSet()
            val encryptedTargets = ids.filter { it in manifestIds }
            val legacyTargets = items.filter { it.id !in manifestIds }
            var deletedCount = 0
            if (encryptedTargets.isNotEmpty()) {
                deletedCount += VaultCryptoStorageEngine.deleteVaultEntriesPermanently(app, encryptedTargets)
            }
            if (legacyTargets.isNotEmpty()) {
                runCatching { repository.decryptBatchFromVault(legacyTargets.map { it.id }) }
                val del = PermanentDeleteHelper.deleteBatchPermanently(app, legacyTargets)
                if (del == 0) PermanentDeleteHelper.markItemsPermanentlyDeleted(app, legacyTargets)
                deletedCount += legacyTargets.size
            }
            refreshVaultManifestSnapshot()
            val synced = repository.getPrivateIdsSnapshot().toMutableSet()
            VaultCryptoStorageEngine.getManifestEntries(app).forEach { synced.add(it.id) }
            _privateVaultIds.value = synced
            withContext(Dispatchers.Main) {
                recomputeFilteredMediaLists()
                onDone(deletedCount)
            }
        }
    }

    fun createVaultFolder(name: String) {
        val updated = VaultCryptoStorageEngine.createVaultFolder(getApplication(), name)
        _vaultCustomFolders.value = updated
    }

    fun moveVaultItemsToFolder(items: List<MediaItem>, targetFolder: String, onDone: () -> Unit = {}) {
        if (items.isEmpty()) {
            onDone()
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            VaultCryptoStorageEngine.moveEntriesToFolder(
                getApplication(),
                items.map { it.id },
                targetFolder
            )
            refreshVaultManifestSnapshot()
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun setVaultItemsDecoyVisible(items: List<MediaItem>, showInDecoy: Boolean, onDone: () -> Unit = {}) {
        if (items.isEmpty()) {
            onDone()
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            VaultCryptoStorageEngine.setDecoyVisibleForEntries(
                getApplication(),
                items.map { it.id },
                showInDecoy
            )
            refreshVaultManifestSnapshot()
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun saveVaultRecoveryQuestion(question: String, answer: String) {
        val cleanQ = question.trim()
        val cleanA = answer.trim().lowercase()
        if (cleanQ.isBlank() || cleanA.isBlank()) return
        val hashedAnswer = SecurityDefenseEngine.hashCredentialPbkdf2("vault_qa_$cleanA")
        prefs.edit()
            .putString("vault_recovery_question_v1", cleanQ)
            .putString("vault_recovery_answer_hash_v1", hashedAnswer)
            .apply()
        _vaultRecoveryQuestion.value = cleanQ
    }

    fun hasVaultRecoveryQuestion(): Boolean {
        val q = prefs.getString("vault_recovery_question_v1", "") ?: ""
        val aHash = prefs.getString("vault_recovery_answer_hash_v1", "") ?: ""
        return q.isNotBlank() && aHash.isNotBlank()
    }

    fun verifyVaultRecoveryAnswer(answer: String): Boolean {
        val storedHash = prefs.getString("vault_recovery_answer_hash_v1", "") ?: ""
        if (storedHash.isBlank()) return false
        val cleanA = answer.trim().lowercase()
        val payload = "vault_qa_$cleanA"
        val matched = SecurityDefenseEngine.verifyCredential(
            raw = payload,
            storedHash = storedHash,
            legacySaltedSha256Input = payload,
            legacyPlainHashInput = null
        )
        if (matched && !SecurityDefenseEngine.isModernCredentialHash(storedHash)) {
            prefs.edit()
                .putString("vault_recovery_answer_hash_v1", SecurityDefenseEngine.hashCredentialPbkdf2(payload))
                .apply()
        }
        return matched
    }

    fun changeVaultPin(currentPin: String, newPin: String, onResult: (Boolean) -> Unit) {
        val ctx = getApplication<Application>()
        if (newPin.length !in listOf(4, 6) || !newPin.all { it.isDigit() } || VaultSecurityPrefs.isCustomOrDefaultDecoyPin(ctx, newPin)) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val storedHash = repository.getVaultPinHash()
            val matched = SecurityDefenseEngine.verifyCredential(
                raw = currentPin,
                storedHash = storedHash,
                legacySaltedSha256Input = currentPin,
                legacyPlainHashInput = currentPin
            )
            if (matched) {
                val nextHash = SecurityDefenseEngine.hashCredentialPbkdf2(newPin)
                repository.setVaultPin(nextHash)
                val resolvedType = if (newPin.length == 6) VaultLockType.PIN_6 else VaultLockType.PIN_4
                VaultSecurityPrefs.setLockType(ctx, resolvedType)
                _vaultLockType.value = resolvedType
                SecurityDefenseEngine.resetFailedPinAttempts(ctx)
                _vaultLockoutSeconds.value = 0
                onResult(true)
            } else {
                onResult(false)
            }
        }
    }

    fun resetVaultPinAfterRecovery(newPin: String) {
        val ctx = getApplication<Application>()
        if (newPin.length !in listOf(4, 6) || !newPin.all { it.isDigit() } || VaultSecurityPrefs.isCustomOrDefaultDecoyPin(ctx, newPin)) return
        viewModelScope.launch {
            val pinHash = SecurityDefenseEngine.hashCredentialPbkdf2(newPin)
            repository.setVaultPin(pinHash)
            val resolvedType = if (newPin.length == 6) VaultLockType.PIN_6 else VaultLockType.PIN_4
            VaultSecurityPrefs.setLockType(ctx, resolvedType)
            _vaultLockType.value = resolvedType
            SecurityDefenseEngine.resetFailedPinAttempts(ctx)
            _vaultLockoutSeconds.value = 0
            _vaultPinSet.value = true
            _isDecoyVault.value = false
            _vaultUnlocked.value = true
            sawNotFaceDownBeforeFlip = false
            faceDownConsecutiveCount = 0
            updateShakeSensorRegistration()
        }
    }

    // --- Playlists Management ---
    fun addPlaylist(name: String) {
        viewModelScope.launch {
            repository.createPlaylist(name)
        }
    }

    fun removePlaylist(id: Long) {
        viewModelScope.launch {
            repository.deletePlaylist(id)
        }
    }

    fun addToPlaylist(playlistId: Long, mediaId: String) {
        viewModelScope.launch {
            repository.addItemToPlaylist(playlistId, mediaId)
        }
    }

    fun removeFromPlaylist(playlistId: Long, mediaId: String) {
        viewModelScope.launch {
            repository.removeItemFromPlaylist(playlistId, mediaId)
        }
    }

    fun toggleFavorite(mediaItem: MediaItem) {
        viewModelScope.launch {
            val fav = favoriteItems.value.any { it.id == mediaItem.id }
            if (fav) {
                repository.removeFavorite(mediaItem.id)
            } else {
                repository.addFavorite(mediaItem.id, mediaItem.isVideo)
            }
            if (_nowPlaying.value?.id == mediaItem.id) {
                syncMediaNotification(isFavoriteOverride = !fav)
            }
        }
    }

    // --- Personalization, 15 3D Themes & Companion Controls ---
    fun selectTheme(themeName: String) {
        _activeTheme.value = themeName
        prefs.edit().putString("saved_app_theme", themeName).apply()
    }

    fun select3DMusicTheme(theme3DName: String) {
        _active3DMusicTheme.value = theme3DName
        prefs.edit().putString("saved_3d_music_theme", theme3DName).apply()
    }

    fun cycleNext3DMusicTheme() {
        val list = Music3DThemeEngine.THEMES_3D
        val idx = list.indexOfFirst { it.name == _active3DMusicTheme.value }
        val next = list[(idx + 1).coerceAtLeast(0) % list.size]
        select3DMusicTheme(next.name)
    }

    fun setCustomWallpaper(uriString: String?) {
        if (uriString.isNullOrBlank()) {
            val previous = _customWallpaperUri.value
            if (previous != null && previous.startsWith("/")) {
                viewModelScope.launch(Dispatchers.IO) {
                    try {
                        File(previous).delete()
                    } catch (_: Exception) {
                    }
                }
            }
            _customWallpaperUri.value = null
            prefs.edit().remove("saved_custom_wallpaper_path").apply()
            return
        }
        if (uriString.startsWith("content://")) {
            saveCustomGalleryWallpaperFromUri(Uri.parse(uriString))
        } else {
            _customWallpaperUri.value = uriString
            prefs.edit().putString("saved_custom_wallpaper_path", uriString).apply()
        }
    }

    fun saveCustomGalleryWallpaperFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val app = getApplication<Application>()
                // Clean up previous internal wallpaper files
                app.filesDir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("custom_wallpaper_permanent_")) {
                        try { f.delete() } catch (_: Exception) {}
                    }
                }
                val destFile = File(app.filesDir, "custom_wallpaper_permanent_${System.currentTimeMillis()}.jpg")
                app.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                if (destFile.exists() && destFile.length() > 0L) {
                    val savedPath = destFile.absolutePath
                    prefs.edit().putString("saved_custom_wallpaper_path", savedPath).apply()
                    _customWallpaperUri.value = savedPath
                } else {
                    val fallbackStr = uri.toString()
                    prefs.edit().putString("saved_custom_wallpaper_path", fallbackStr).apply()
                    _customWallpaperUri.value = fallbackStr
                }
            } catch (_: Exception) {
                val fallbackStr = uri.toString()
                prefs.edit().putString("saved_custom_wallpaper_path", fallbackStr).apply()
                _customWallpaperUri.value = fallbackStr
            }
        }
    }

    /**
     * Pauses background audio playback automatically when a video/movie/status starts playing,
     * while allowing music to keep playing when merely browsing the Video tab.
     */
    fun pauseMusicForVideoPlayback() {
        try {
            if (_isPlaying.value || mediaPlayer?.isPlaying == true || bgExoPlayer?.isPlaying == true) {
                mediaPlayer?.pause()
                bgExoPlayer?.pause()
                _isPlaying.value = false
                progressJob?.cancel()
                syncMediaNotification()
            }
        } catch (_: Exception) {
            _isPlaying.value = false
        }
    }

    fun selectLanguage(lang: String) {
        _selectedLanguage.value = lang
        com.example.ui.i18n.WorldLanguageEngine.activeLanguageState = lang
        prefs.edit()
            .putString("saved_app_language_v3", lang)
            .putString("saved_app_language", lang)
            .apply()
    }

    fun toggleOneHandMode() {
        _oneHandMode.value = !_oneHandMode.value
    }

    fun setCompanionEnabled(enabled: Boolean) {
        _companionEnabled.value = enabled
        prefs.edit().putBoolean("saved_companion_enabled_v3", enabled).apply()
    }

    fun setCompanionSize(sizeDp: Int) {
        val clamped = sizeDp.coerceIn(112, 210)
        _companionSizeDp.value = clamped
        prefs.edit()
            .putInt("saved_companion_size_dp_v4", clamped)
            .putInt("saved_companion_size_dp_v3", clamped)
            .putInt("saved_companion_size_dp_v2", clamped)
            .apply()
    }

    fun selectCompanionBreed(breedName: String) {
        _companionBreed.value = breedName
        _companionEnabled.value = true
        if (!breedName.contains("Penguin", ignoreCase = true)) {
            _penguinsOnlyMode.value = false
            prefs.edit().putBoolean("companion_penguins_only_mode_v3", false).apply()
        }
        prefs.edit()
            .putString("saved_companion_breed_v3", breedName)
            .putString("saved_companion_breed", breedName)
            .putBoolean("saved_companion_enabled_v3", true)
            .apply()
    }

    fun selectCompanionDanceMode(mode: String) {
        _companionDanceMode.value = mode
        _companionEnabled.value = true
        prefs.edit()
            .putString("saved_companion_dance_mode_v1", mode)
            .putBoolean("saved_companion_enabled_v3", true)
            .apply()
    }

    fun selectCompanionAuraEffect(effect: String) {
        _companionAuraEffect.value = effect
        _companionEnabled.value = true
        prefs.edit()
            .putString("saved_companion_aura_effect_v1", effect)
            .putBoolean("saved_companion_enabled_v3", true)
            .apply()
    }

    fun setCompanionAutoWalk(enabled: Boolean) {
        _companionAutoWalk.value = enabled
        prefs.edit().putBoolean("saved_companion_auto_walk_v1", enabled).apply()
    }

    fun setCompanionAnimSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.6f, 2.2f)
        _companionAnimSpeed.value = clamped
        prefs.edit().putFloat("saved_companion_anim_speed_v1", clamped).apply()
    }

    fun togglePenguinsOnlyMode() {
        val next = !_penguinsOnlyMode.value
        _penguinsOnlyMode.value = next
        _companionEnabled.value = true
        prefs.edit()
            .putBoolean("companion_penguins_only_mode_v3", next)
            .putBoolean("saved_companion_enabled_v3", true)
            .apply()
    }

    fun setPenguinsOnlyMode(enabled: Boolean) {
        _penguinsOnlyMode.value = enabled
        if (enabled) _companionEnabled.value = true
        prefs.edit().putBoolean("companion_penguins_only_mode_v3", enabled).apply()
    }

    fun toggleHybrid8kDecoder() {
        _hybrid8kDecoder.value = !_hybrid8kDecoder.value
    }

    fun toggleHdrCcBadges() {
        _hdrCcBadges.value = !_hdrCcBadges.value
    }

    fun saveVideoProgress(mediaId: String, positionMs: Long, forceFlush: Boolean = false) {
        val safePos = positionMs.coerceAtLeast(0L)
        val nowMs = SystemClock.elapsedRealtime()
        val isSameVideo = mediaId == lastSavedVideoProgressId
        if (!forceFlush && isSameVideo && safePos > 0L && (nowMs - lastSavedVideoProgressWallMs) < 5000L) {
            return
        }
        lastSavedVideoProgressId = mediaId
        lastSavedVideoProgressWallMs = nowMs

        val app = getApplication<Application>()
        if (mediaId in _privateVaultIds.value || VaultCryptoStorageEngine.isVaultMediaId(app, mediaId)) {
            VaultCryptoStorageEngine.savePrivateProgress(app, mediaId, safePos)
            return
        }

        if (safePos > 0L) {
            prefs.edit()
                .putString("last_watched_video_id", mediaId)
                .putLong("video_pos_$mediaId", safePos)
                .apply()
        } else {
            prefs.edit()
                .putString("last_watched_video_id", mediaId)
                .apply()
        }
        viewModelScope.launch {
            repository.saveProgress(mediaId, safePos)
        }
    }

    suspend fun getVideoProgress(mediaId: String): Long {
        val app = getApplication<Application>()
        if (mediaId in _privateVaultIds.value || VaultCryptoStorageEngine.isVaultMediaId(app, mediaId)) {
            return VaultCryptoStorageEngine.getPrivateProgress(app, mediaId)
        }
        val dbPos = repository.getProgress(mediaId)
        val fastPrefPos = prefs.getLong("video_pos_$mediaId", 0L)
        return maxOf(dbPos, fastPrefPos)
    }

    fun deleteHistoryItem(mediaId: String) {
        viewModelScope.launch {
            repository.deleteHistoryItem(mediaId)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearHistory()
        }
    }

    fun getPlaylistItemsFlow(playlistId: Long, allMediaList: List<MediaItem>): Flow<List<MediaItem>> {
        return repository.getPlaylistItemsFlow(playlistId, allMediaList)
    }

    override fun onCleared() {
        super.onCleared()
        progressJob?.cancel()
        sleepTimerJob?.cancel()
        lockoutTimerJob?.cancel()
        autoLockDelayJob?.cancel()
        mediaObserverDebounceJob?.cancel()
        abandonSystemAudioFocus()
        try {
            if (isNoisyReceiverRegistered) {
                getApplication<Application>().unregisterReceiver(becomingNoisyReceiver)
                isNoisyReceiverRegistered = false
            }
        } catch (_: Exception) {
        }
        try {
            getApplication<Application>().contentResolver.unregisterContentObserver(mediaStoreObserver)
        } catch (_: Exception) {
        }
        try {
            sensorManager?.unregisterListener(this)
        } catch (_: Exception) {
        }
        releaseAudioEffects()
        isMediaPlayerPrepared = false
        releaseActiveAudioEngines()
    }
}
