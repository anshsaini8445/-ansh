package com.example.helpers

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.annotation.RequiresApi

/**
 * Shared Picture-in-Picture & Floating Mini Window sizing helper.
 * Default preset is "Small" so PiP stays compact over other apps without huge black bars.
 */
object HybridPipHelper {

    const val PREF_PIP_SIZE_MODE = "pip_size_preset"
    const val SIZE_SMALL = "Small"
    const val SIZE_MEDIUM = "Medium"
    const val SIZE_LARGE = "Large"

    fun normalizeSizeMode(raw: String?): String = when (raw) {
        SIZE_MEDIUM -> SIZE_MEDIUM
        SIZE_LARGE -> SIZE_LARGE
        else -> SIZE_SMALL
    }

    fun nextSizeMode(current: String): String = when (normalizeSizeMode(current)) {
        SIZE_SMALL -> SIZE_MEDIUM
        SIZE_MEDIUM -> SIZE_LARGE
        else -> SIZE_SMALL
    }

    fun getSavedSizeMode(context: Context): String {
        val prefs = context.getSharedPreferences("HYBRID_PLAYER_PREFS", Context.MODE_PRIVATE)
        return normalizeSizeMode(prefs.getString(PREF_PIP_SIZE_MODE, SIZE_SMALL))
    }

    fun saveSizeMode(context: Context, mode: String): String {
        val normalized = normalizeSizeMode(mode)
        context.getSharedPreferences("HYBRID_PLAYER_PREFS", Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_PIP_SIZE_MODE, normalized)
            .apply()
        return normalized
    }

    /**
     * Compact 4:3 ratio gives the smallest System PiP horizontal footprint;
     * Medium uses standard 16:9; Large uses wide 21:9 (clamped within Android's 2.39 max limit).
     */
    fun resolvePipAspectRational(sizeMode: String): Rational = when (normalizeSizeMode(sizeMode)) {
        SIZE_SMALL -> Rational(4, 3)
        SIZE_MEDIUM -> Rational(16, 9)
        else -> Rational(239, 100)
    }

    /**
     * Exact dp dimensions for the in-app draggable Floating Mini Video Window.
     */
    fun resolveFloatingWindowDp(sizeMode: String): Pair<Int, Int> = when (normalizeSizeMode(sizeMode)) {
        SIZE_SMALL -> 166 to 98
        SIZE_MEDIUM -> 216 to 126
        else -> 276 to 160
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun buildPipParams(
        context: Context,
        isPlaying: Boolean,
        sizeMode: String = getSavedSizeMode(context),
        autoEnterEnabled: Boolean = false,
        sourceRectHint: Rect? = null
    ): PictureInPictureParams {
        val actions = ArrayList<RemoteAction>(3).apply {
            add(
                createPipAction(
                    context = context,
                    action = MediaNotificationHelper.ACTION_MEDIA_REWIND_10S,
                    requestCode = 4101,
                    iconRes = android.R.drawable.ic_media_rew,
                    title = "Rewind 10s"
                )
            )
            add(
                createPipAction(
                    context = context,
                    action = MediaNotificationHelper.ACTION_MEDIA_PLAY_PAUSE,
                    requestCode = 4102,
                    iconRes = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    title = if (isPlaying) "Pause" else "Play"
                )
            )
            add(
                createPipAction(
                    context = context,
                    action = MediaNotificationHelper.ACTION_MEDIA_FFWD_10S,
                    requestCode = 4103,
                    iconRes = android.R.drawable.ic_media_ff,
                    title = "Forward 10s"
                )
            )
        }

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(resolvePipAspectRational(sizeMode))
            .setActions(actions)

        if (sourceRectHint != null && !sourceRectHint.isEmpty) {
            builder.setSourceRectHint(sourceRectHint)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnterEnabled)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun createPipAction(
        context: Context,
        action: String,
        requestCode: Int,
        iconRes: Int,
        title: String
    ): RemoteAction {
        val intent = Intent(context, MediaNotificationReceiver::class.java).apply {
            this.action = action
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return RemoteAction(Icon.createWithResource(context, iconRes), title, title, pi)
    }
}
