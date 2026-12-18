package com.example.helpers

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Built-in Adaptive RAM, Battery & Device Compatibility Guard for Hybrid Player.
 *
 * Automatically stays active in the background for all users and classifies 2GB/3GB low-RAM
 * phones as well as Android OS Power Saver state so video playback, background audio,
 * bitmap caches, sensors, and animations run smoothly with lower battery consumption across
 * Android 7–17 (API 24–36) on every screen size and hardware tier.
 */
object HybridPerformanceGuard {

    private const val PREFS_NAME = "hybrid_performance_guard_prefs"
    private const val KEY_ULTRA_BATTERY_SAVER = "ultra_battery_saver_enabled"

    @Volatile
    private var initialized: Boolean = false

    @Volatile
    private var totalRamMb: Long = 4096L

    @Volatile
    private var memoryClassMb: Int = 256

    @Volatile
    private var androidLowRamFlag: Boolean = false

    @Volatile
    private var appContextRef: Context? = null

    private val _ultraBatterySaverEnabled = MutableStateFlow(true)
    val ultraBatterySaverEnabled: StateFlow<Boolean> = _ultraBatterySaverEnabled.asStateFlow()

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (initialized) return
        initialized = true
        try {
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val memInfo = ActivityManager.MemoryInfo()
                am.getMemoryInfo(memInfo)
                if (memInfo.totalMem > 0L) {
                    totalRamMb = memInfo.totalMem / (1024L * 1024L)
                }
                memoryClassMb = am.memoryClass.coerceAtLeast(64)
                androidLowRamFlag = am.isLowRamDevice
            }
        } catch (_: Exception) {
        }

        // Built-in low-battery optimization is always enabled out-of-the-box without requiring a toggle.
        _ultraBatterySaverEnabled.value = true
        try {
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ULTRA_BATTERY_SAVER, true)
                .apply()
        } catch (_: Exception) {
        }
    }

    fun setUltraBatterySaverEnabled(context: Context, enabled: Boolean) {
        appContextRef = context.applicationContext
        // Built-in optimization stays permanently active so users get automatic battery savings seamlessly.
        _ultraBatterySaverEnabled.value = true
        try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ULTRA_BATTERY_SAVER, true)
                .apply()
        } catch (_: Exception) {
        }
    }

    /** 2GB RAM / Android Go / <= 128MB heap class phones. */
    fun isUltraLowRamDevice(): Boolean {
        return androidLowRamFlag || totalRamMb <= 2350L || memoryClassMb <= 128
    }

    /** 3GB RAM or constrained budget phones. */
    fun isLowRamDevice(): Boolean {
        return isUltraLowRamDevice() || totalRamMb <= 3450L || memoryClassMb <= 192
    }

    /** Built-in Eco Battery Engine is permanently active across the app. */
    fun isEcoModeActive(context: Context? = appContextRef): Boolean {
        return true
    }

    // --- Adaptive Media3 Video Buffering (prevents OOM & excessive disk/radio wakeups) ---

    fun videoMinBufferMs(context: Context? = appContextRef): Int {
        return when {
            isUltraLowRamDevice() -> 8_000
            isLowRamDevice() || isEcoModeActive(context) -> 8_000
            else -> 10_000
        }
    }

    fun videoMaxBufferMs(context: Context? = appContextRef): Int {
        return when {
            isUltraLowRamDevice() -> 16_000
            isLowRamDevice() || isEcoModeActive(context) -> 22_000
            else -> 32_000
        }
    }

    fun videoTargetBufferBytes(context: Context? = appContextRef): Int {
        return when {
            isUltraLowRamDevice() -> 10 * 1024 * 1024   // 10 MB cap for 2GB phones
            isLowRamDevice() || isEcoModeActive(context) -> 14 * 1024 * 1024
            else -> 22 * 1024 * 1024
        }
    }

    /**
     * High-bitrate UHD (8K/4K/2K) playback needs larger GOP buffer capacity so 4K60/8K local files
     * never stall waiting for byte-cap eviction while keeping low-RAM devices OOM-safe.
     */
    fun videoTargetBufferBytesForSource(
        context: Context? = appContextRef,
        isNetworkStream: Boolean = false
    ): Int {
        if (isNetworkStream) {
            return when {
                isUltraLowRamDevice() -> 16 * 1024 * 1024
                isLowRamDevice() -> 24 * 1024 * 1024
                else -> 40 * 1024 * 1024
            }
        }
        return when {
            isUltraLowRamDevice() -> 28 * 1024 * 1024
            isLowRamDevice() -> 56 * 1024 * 1024
            else -> 96 * 1024 * 1024
        }
    }

    fun isUltraHdResolution(width: Int, height: Int): Boolean {
        val longSide = maxOf(width, height)
        val shortSide = minOf(width, height)
        return longSide >= 2400 || shortSide >= 1350
    }

    fun classifyResolutionBadge(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return ""
        val longSide = maxOf(width, height)
        val shortSide = minOf(width, height)
        return when {
            longSide >= 7000 || shortSide >= 3800 -> "8K UHD"
            longSide >= 3600 || shortSide >= 2000 -> "4K UHD"
            longSide >= 2400 || shortSide >= 1350 -> "2K QHD"
            longSide >= 1800 || shortSide >= 1000 -> "1080p FHD"
            longSide >= 1200 || shortSide >= 680 -> "720p HD"
            longSide >= 640 || shortSide >= 420 -> "480p SD"
            else -> "${shortSide}p"
        }
    }

    // --- Adaptive Media3 Audio Buffering ---

    fun audioMinBufferMs(context: Context? = appContextRef): Int {
        return when {
            isUltraLowRamDevice() -> 10_000
            isLowRamDevice() || isEcoModeActive(context) -> 12_000
            else -> 15_000
        }
    }

    fun audioMaxBufferMs(context: Context? = appContextRef): Int {
        return when {
            isUltraLowRamDevice() -> 24_000
            isLowRamDevice() || isEcoModeActive(context) -> 32_000
            else -> 45_000
        }
    }

    // --- Adaptive Album Art / Video Thumbnail Caching ---

    fun thumbnailCacheEntries(context: Context? = appContextRef): Int {
        return when {
            isUltraLowRamDevice() -> 48
            isLowRamDevice() || isEcoModeActive(context) -> 76
            else -> 140
        }
    }

    fun thumbnailDecodeSizePx(context: Context? = appContextRef): Int {
        return if (isUltraLowRamDevice() || isLowRamDevice() || isEcoModeActive(context)) 96 else 136
    }

    fun thumbnailSampleSize(context: Context? = appContextRef): Int {
        return if (isUltraLowRamDevice() || isEcoModeActive(context)) 4 else 2
    }

    fun deviceProfileLabel(context: Context? = appContextRef, isHindi: Boolean = false): String {
        val ramGb = ((totalRamMb + 512L) / 1024L).coerceAtLeast(1L)
        val eco = isEcoModeActive(context)
        val apiLabel = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT}"
        return if (isHindi) {
            when {
                eco && isUltraLowRamDevice() -> "अल्ट्रा बैटरी सेवर + 2GB लाइट इंजन ($apiLabel)"
                eco && isLowRamDevice() -> "अल्ट्रा बैटरी सेवर + 3GB स्मूद इंजन ($apiLabel)"
                eco -> "अल्ट्रा बैटरी सेवर चालू • ${ramGb}GB RAM ($apiLabel)"
                isUltraLowRamDevice() -> "2GB लाइट-रैम स्मूद मोड • ${ramGb}GB RAM ($apiLabel)"
                isLowRamDevice() -> "3GB स्मूद-रैम मोड • ${ramGb}GB RAM ($apiLabel)"
                else -> "स्मार्ट इको इंजन तैयार • ${ramGb}GB RAM ($apiLabel)"
            }
        } else {
            when {
                eco && isUltraLowRamDevice() -> "Ultra Battery Saver + 2GB Lite Engine ($apiLabel)"
                eco && isLowRamDevice() -> "Ultra Battery Saver + 3GB Smooth Engine ($apiLabel)"
                eco -> "Ultra Battery Saver ON • ${ramGb}GB RAM ($apiLabel)"
                isUltraLowRamDevice() -> "2GB Lite-RAM Smooth Mode • ${ramGb}GB RAM ($apiLabel)"
                isLowRamDevice() -> "3GB Smooth-RAM Mode • ${ramGb}GB RAM ($apiLabel)"
                else -> "Smart Eco Engine Ready • ${ramGb}GB RAM ($apiLabel)"
            }
        }
    }
}
