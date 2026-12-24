package com.example.helpers

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

enum class SystemNavMode {
    GESTURE,
    THREE_OR_TWO_BUTTON,
    HARDWARE_KEYS_NONE
}

/**
 * Reliably detects whether the device is using Android Gesture Navigation or 3-Button / 2-Button
 * Navigation across AOSP, Realme UI / ColorOS, Xiaomi MIUI / HyperOS, Samsung OneUI, and Vivo.
 */
object SystemNavBarModeHelper {

    @JvmStatic
    fun classifyNavMode(
        secureNavMode: Int,
        miuiForceFsg: Int = 0,
        samsungGesture: Int = 0,
        hasTappableBottomInset: Boolean = false,
        hasGestureBottomInset: Boolean = false,
        hasNavBarBottomInset: Boolean = false
    ): SystemNavMode {
        return when {
            secureNavMode == 2 -> SystemNavMode.GESTURE
            secureNavMode == 0 || secureNavMode == 1 -> SystemNavMode.THREE_OR_TWO_BUTTON
            miuiForceFsg == 1 || samsungGesture == 1 -> SystemNavMode.GESTURE
            hasTappableBottomInset -> SystemNavMode.THREE_OR_TWO_BUTTON
            hasGestureBottomInset && hasNavBarBottomInset -> SystemNavMode.GESTURE
            !hasNavBarBottomInset -> SystemNavMode.HARDWARE_KEYS_NONE
            else -> SystemNavMode.THREE_OR_TWO_BUTTON
        }
    }

    @JvmStatic
    fun shouldShowSystemBarsInVideoPlayer(
        navMode: SystemNavMode,
        controlsVisible: Boolean,
        isScreenLocked: Boolean,
        isAnyOverlayDialogOpen: Boolean = false
    ): Boolean {
        if (isScreenLocked) return false
        if (navMode == SystemNavMode.GESTURE) return false
        return controlsVisible || isAnyOverlayDialogOpen
    }

    fun detectSystemNavMode(context: Context, anchorView: View? = null): SystemNavMode {
        val cr = context.contentResolver
        val secureNavMode = try {
            Settings.Secure.getInt(cr, "navigation_mode", -1)
        } catch (_: Throwable) {
            -1
        }
        val miuiForceFsg = try {
            Settings.Global.getInt(cr, "force_fsg_nav_bar", 0)
        } catch (_: Throwable) {
            0
        }
        val samsungGesture = try {
            Settings.Global.getInt(cr, "navigation_bar_gesture_while_hidden", 0)
        } catch (_: Throwable) {
            0
        }

        val insets = try {
            anchorView?.let { ViewCompat.getRootWindowInsets(it) }
        } catch (_: Throwable) {
            null
        }
        val navBottom = insets?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val tappableBottom = insets?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.tappableElement())?.bottom ?: 0
        val gestureBottom = insets?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.mandatorySystemGestures())?.bottom ?: 0

        return classifyNavMode(
            secureNavMode = secureNavMode,
            miuiForceFsg = miuiForceFsg,
            samsungGesture = samsungGesture,
            hasTappableBottomInset = tappableBottom > 0,
            hasGestureBottomInset = gestureBottom > 0,
            hasNavBarBottomInset = navBottom > 0
        )
    }

    fun isGestureNavigationEnabled(context: Context, anchorView: View? = null): Boolean {
        return detectSystemNavMode(context, anchorView) == SystemNavMode.GESTURE
    }

    fun registerNavModeObserver(context: Context, onChanged: () -> Unit): () -> Unit {
        val cr = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                onChanged()
            }
        }
        val uris = listOfNotNull(
            runCatching { Settings.Secure.getUriFor("navigation_mode") }.getOrNull(),
            runCatching { Settings.Global.getUriFor("force_fsg_nav_bar") }.getOrNull(),
            runCatching { Settings.Global.getUriFor("navigation_bar_gesture_while_hidden") }.getOrNull()
        )
        uris.forEach { uri ->
            runCatching { cr.registerContentObserver(uri, false, observer) }
        }
        return {
            runCatching { cr.unregisterContentObserver(observer) }
        }
    }
}
