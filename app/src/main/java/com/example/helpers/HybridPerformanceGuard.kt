package com.example.helpers

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Adaptive RAM, Battery & Device Compatibility Guard for Hybrid Player.
 *
 * Automatically classifies 2GB/3GB low-RAM phones, Android OS Power Saver state,
 * and user-toggled Ultra Battery Saver (Eco Engine) so video playback, background audio,
 * bitmap caches, sensors, and animations stay ultra-lightweight and jank-free across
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

    private val _ultraBatterySaverEnabled = MutableStateFlow(false)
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

        try {
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.contains(KEY_ULTRA_BATTERY_SAVER)) {
                _ultraBatterySaverEnabled.value = prefs.getBoolean(KEY_ULTRA_BATTERY_SAVER, false)
            } else {
                // Auto-enable Eco Engine out-of-the-box on 2GB / Android Go phones so they never lag or overheat
                val autoEco = isUltraLowRamDevice()
                _ultraBatterySaverEnabled.value = autoEco
            }
        } catch (_: Exception) {
        }
    }

    fun setUltraBatterySaverEnabled(context: Context, enabled: Boolean) {
        appContextRef = context.applicationContext
        _ultraBatterySaverEnabled.value = enabled
        try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ULTRA_BATTERY_SAVER, enabled)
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

    /** True when either our Ultra Battery Saver or Android System Power Saver is ON. */
    fun isEcoModeActive(context: Context? = appContextRef): Boolean {
        if (_ultraBatterySaverEnabled.value) return true
        val ctx = context ?: return false
        return try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isPowerSaveMode == true
        } catch (_: Exception) {
            false
        }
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
