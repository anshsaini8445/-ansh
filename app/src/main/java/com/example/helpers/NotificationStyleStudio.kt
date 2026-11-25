package com.example.helpers

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.media.session.MediaSession
import android.os.Build
import android.util.LruCache
import android.widget.RemoteViews
import androidx.compose.ui.graphics.Color
import com.example.R
import kotlin.math.abs
import kotlin.math.sin

/**
 * Dedicated Notification Style Studio Engine for Hybrid Player.
 * Provides 11 distinct, live-applicable Notification Widget Styles with real custom RemoteViews
 * layouts, procedurally rendered HD skins, styled artwork frames, and full 5-button controls
 * (Shuffle Left, Prev, Play/Pause, Next, Repeat Right + Close).
 */
enum class HybridNotificationStyle(
    val id: String,
    val titleEn: String,
    val titleHi: String,
    val subtitleEn: String,
    val subtitleHi: String,
    val badgeTag: String,
    val category: String,
    val primaryColorHex: Long,
    val secondaryColorHex: Long,
    val bgStartHex: Long,
    val bgEndHex: Long,
    val isLightSurface: Boolean = false,
    val useVinylSpotlightLayout: Boolean = false,
    val isNativeSystemMediaStyle: Boolean = false
) {
    SYSTEM_PRO_MEDIA(
        id = "system_pro_media",
        titleEn = "System Pro Media",
        titleHi = "सिस्टम प्रो मीडिया",
        subtitleEn = "Native Android seekbar & lock-screen player",
        subtitleHi = "नेटिव सीकबार और लॉक-स्क्रीन कंट्रोल",
        badgeTag = "SYSTEM PRO",
        category = "Classic",
        primaryColorHex = 0xFF00E676,
        secondaryColorHex = 0xFF00E5FF,
        bgStartHex = 0xFF0B1E18,
        bgEndHex = 0xFF07121A,
        isNativeSystemMediaStyle = true
    ),
    NEON_PULSE_WAVE(
        id = "neon_pulse_wave",
        titleEn = "Neon Pulse Equalizer",
        titleHi = "नियॉन पल्स इक्वलाइज़र",
        subtitleEn = "Glowing 24-bar cyan & magenta live soundwave",
        subtitleHi = "चमकते 24-बार सियान और मैजेंटा साउंडवेव",
        badgeTag = "⚡ NEON WAVE",
        category = "Neon",
        primaryColorHex = 0xFF00E5FF,
        secondaryColorHex = 0xFFFF2E93,
        bgStartHex = 0xFF090D1F,
        bgEndHex = 0xFF1A092B
    ),
    VINYL_DISC_CLUB(
        id = "vinyl_disc_club",
        titleEn = "Vinyl Turntable Club",
        titleHi = "विनाइल टर्नटेबल क्लब",
        subtitleEn = "Oversized circular vinyl disc & emerald deck",
        subtitleHi = "बड़ा गोल विनाइल डिस्क और एमराल्ड डेक",
        badgeTag = "💿 VINYL CLUB",
        category = "DJ",
        primaryColorHex = 0xFF00E676,
        secondaryColorHex = 0xFFFFD54F,
        bgStartHex = 0xFF071510,
        bgEndHex = 0xFF0E241C,
        useVinylSpotlightLayout = true
    ),
    RETRO_CASSETTE_DECK(
        id = "retro_cassette_deck",
        titleEn = "Retro 90s Cassette",
        titleHi = "रेट्रो 90s कैसेट टेप",
        subtitleEn = "Classic analog tape shell & amber stripes",
        subtitleHi = "क्लासिक एनालॉग कैसेट और एम्बर स्ट्राइप",
        badgeTag = "📼 TAPE DECK",
        category = "Retro",
        primaryColorHex = 0xFFFFAB40,
        secondaryColorHex = 0xFFFF5252,
        bgStartHex = 0xFF211610,
        bgEndHex = 0xFF331D12
    ),
    AURORA_LIQUID_GLASS(
        id = "aurora_liquid_glass",
        titleEn = "Aurora Liquid Glass",
        titleHi = "ऑरोरा लिक्विड ग्लास",
        subtitleEn = "Northern lights frosted glass glow panel",
        subtitleHi = "फ्रॉस्टेड ग्लास और नॉर्दर्न लाइट्स ग्लो",
        badgeTag = "✨ LIQUID GLASS",
        category = "Glass",
        primaryColorHex = 0xFF40C4FF,
        secondaryColorHex = 0xFFB388FF,
        bgStartHex = 0xFF0B2239,
        bgEndHex = 0xFF251447
    ),
    AMOLED_STEALTH_BLACK(
        id = "amoled_stealth_black",
        titleEn = "Pure AMOLED Stealth",
        titleHi = "प्योर AMOLED ब्लैक",
        subtitleEn = "Pitch-black battery saver with crisp neon rim",
        subtitleHi = "गहरा काला बैटरी सेवर और पतली नियॉन लाइन",
        badgeTag = "🖤 AMOLED",
        category = "Minimal",
        primaryColorHex = 0xFF69F0AE,
        secondaryColorHex = 0xFF00E5FF,
        bgStartHex = 0xFF000000,
        bgEndHex = 0xFF05080B
    ),
    CYBER_HUD_MATRIX(
        id = "cyber_hud_matrix",
        titleEn = "Cyber HUD Matrix",
        titleHi = "साइबर HUD मैट्रिक्स",
        subtitleEn = "Sci-fi radar grid & electric lime telemetry",
        subtitleHi = "साई-फाई रडार ग्रिड और लाइम हुड लुक",
        badgeTag = "🛸 CYBER HUD",
        category = "Neon",
        primaryColorHex = 0xFF76FF03,
        secondaryColorHex = 0xFF00E5FF,
        bgStartHex = 0xFF051314,
        bgEndHex = 0xFF0B1F13
    ),
    ROYAL_GOLD_LUXURY(
        id = "royal_gold_luxury",
        titleEn = "Royal Gold Edition",
        titleHi = "रॉयल गोल्ड एडिशन",
        subtitleEn = "Champagne gold bevel on luxury velvet vinyl",
        subtitleHi = "लग्ज़री गोल्ड बॉर्डर और शाही विनाइल लुक",
        badgeTag = "👑 ROYAL GOLD",
        category = "Luxury",
        primaryColorHex = 0xFFFFD54F,
        secondaryColorHex = 0xFFFFA000,
        bgStartHex = 0xFF17120A,
        bgEndHex = 0xFF2B200D,
        useVinylSpotlightLayout = true
    ),
    SUNSET_LOFI_GRADIENT(
        id = "sunset_lofi_gradient",
        titleEn = "Sunset Lo-Fi Chill",
        titleHi = "सनसेट लो-फाई चिल",
        subtitleEn = "Warm coral-rose horizon glow for evening vibes",
        subtitleHi = "सुंदर कोरल और रोज़ सनसेट ग्रेडिएंट",
        badgeTag = "🌅 LO-FI SUNSET",
        category = "Glass",
        primaryColorHex = 0xFFFF8A65,
        secondaryColorHex = 0xFFFF4081,
        bgStartHex = 0xFF331129,
        bgEndHex = 0xFF5A1D2A
    ),
    CRYSTAL_LIGHT_AIR(
        id = "crystal_light_air",
        titleEn = "Crystal Light Air",
        titleHi = "क्रिस्टल लाइट एयर",
        subtitleEn = "Bright frosted pearlescent white daylight card",
        subtitleHi = "चमकदार सफ़ेद क्रिस्टल और नीला एक्सेंट",
        badgeTag = "💎 CRYSTAL AIR",
        category = "Minimal",
        primaryColorHex = 0xFF007AFF,
        secondaryColorHex = 0xFF00B8D4,
        bgStartHex = 0xFFF4F8FF,
        bgEndHex = 0xFFE2EEFF,
        isLightSurface = true
    ),
    DJ_SPECTRUM_PARTY(
        id = "dj_spectrum_party",
        titleEn = "DJ Rainbow Party",
        titleHi = "DJ रेनबो पार्टी डेक",
        subtitleEn = "Multi-color RGB party equalizer & vinyl deck",
        subtitleHi = "रंगीन RGB पार्टी इक्वलाइज़र और DJ डेक",
        badgeTag = "🎉 PARTY SYNC",
        category = "DJ",
        primaryColorHex = 0xFFFF4081,
        secondaryColorHex = 0xFF00E5FF,
        bgStartHex = 0xFF140A29,
        bgEndHex = 0xFF0A2430,
        useVinylSpotlightLayout = true
    );

    val primaryComposeColor: Color get() = Color(primaryColorHex)
    val secondaryComposeColor: Color get() = Color(secondaryColorHex)
    val bgStartComposeColor: Color get() = Color(bgStartHex)
    val bgEndComposeColor: Color get() = Color(bgEndHex)

    companion object {
        fun fromId(id: String?): HybridNotificationStyle {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SYSTEM_PRO_MEDIA
        }
    }
}

object NotificationStyleStudio {

    private const val PREF_FILE = "HYBRID_PLAYER_PREFS"
    private const val PREF_KEY_STYLE = "hybrid_notification_style_id_v1"

    private val bgBitmapCache = LruCache<String, Bitmap>(24)
    private val progressBitmapCache = LruCache<String, Bitmap>(24)
    private val framedArtworkCache = LruCache<String, Bitmap>(24)

    fun getSavedStyle(context: Context): HybridNotificationStyle {
        val prefs = context.applicationContext.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        val savedId = prefs.getString(PREF_KEY_STYLE, HybridNotificationStyle.SYSTEM_PRO_MEDIA.id)
        return HybridNotificationStyle.fromId(savedId)
    }

    fun saveStyle(context: Context, styleId: String): HybridNotificationStyle {
        val resolved = HybridNotificationStyle.fromId(styleId)
        context.applicationContext
            .getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY_STYLE, resolved.id)
            .apply()
        return resolved
    }

    /**
     * Applies the user's currently selected Notification Style to the Notification.Builder.
     * - Style #1 (`SYSTEM_PRO_MEDIA`): Preserves native Android MediaStyle with lock-screen scrubber.
     * - Styles #2..#11: Renders rich custom compact + expanded RemoteViews with bespoke Canvas art,
     *   distinct geometry (Standard Deck vs Vinyl Spotlight), and all 5 working media actions.
     */
    fun applySelectedStyleToBuilder(
        context: Context,
        builder: Notification.Builder,
        session: MediaSession,
        style: HybridNotificationStyle,
        title: String,
        subtitle: String,
        artwork: Bitmap,
        isVideo: Boolean,
        isPlaying: Boolean,
        positionMs: Long,
        durationMs: Long,
        isShuffle: Boolean,
        repeatMode: Int,
        shufflePending: PendingIntent,
        prevPending: PendingIntent,
        playPausePending: PendingIntent,
        nextPending: PendingIntent,
        repeatPending: PendingIntent,
        stopPending: PendingIntent
    ) {
        builder.setColor(style.primaryColorHex.toInt())

        if (style.isNativeSystemMediaStyle) {
            builder.setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(1, 2, 3)
            )
            return
        }

        val safeDuration = durationMs.coerceAtLeast(1L)
        val progressFraction = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
        val progressBucket = (progressFraction * 40f).toInt().coerceIn(0, 40)

        val compactBg = getOrCreateBackgroundSkin(style, expanded = false)
        val expandedBg = getOrCreateBackgroundSkin(style, expanded = true)
        val framedCompactArt = createFramedArtwork(artwork, style, isVinylSpotlight = false)
        val framedExpandedArt = createFramedArtwork(artwork, style, isVinylSpotlight = style.useVinylSpotlightLayout)
        val progressStrip = getOrCreateProgressStrip(style, progressBucket)

        val titleColor = if (style.isLightSurface) 0xFF0E1726.toInt() else 0xFFFFFFFF.toInt()
        val subtitleColor = if (style.isLightSurface) 0xFF475569.toInt() else 0xCCEEF6FF.toInt()
        val badgeColor = style.primaryColorHex.toInt()
        val normalIconTint = if (style.isLightSurface) 0xFF0F172A.toInt() else 0xFFFFFFFF.toInt()
        val activeAccentTint = style.primaryColorHex.toInt()
        val mutedIconTint = if (style.isLightSurface) 0x88334155.toInt() else 0x99FFFFFF.toInt()

        val playPauseIconRes = if (isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
        val shuffleIconRes = if (isShuffle) R.drawable.ic_notif_shuffle_on else R.drawable.ic_notif_shuffle
        val repeatIconRes = when (repeatMode) {
            2 -> R.drawable.ic_notif_repeat_one
            1 -> R.drawable.ic_notif_repeat
            else -> R.drawable.ic_notif_repeat_off
        }

        val timeText = "${formatMs(positionMs)} / ${formatMs(durationMs)}"
        val badgeLabel = buildString {
            append(style.badgeTag)
            append(" • ")
            append(if (isVideo) "BG AUDIO" else "HYBRID")
            append(" • ")
            append(timeText)
        }

        // --- 1. COMPACT CUSTOM REMOTE VIEW ---
        val compactView = RemoteViews(context.packageName, R.layout.notification_hybrid_compact).apply {
            setImageViewBitmap(R.id.notif_bg_image, compactBg)
            setImageViewBitmap(R.id.notif_artwork, framedCompactArt)
            setTextViewText(R.id.notif_title, title)
            setTextViewText(R.id.notif_subtitle, subtitle)
            setTextColor(R.id.notif_title, titleColor)
            setTextColor(R.id.notif_subtitle, subtitleColor)

            setImageViewResource(R.id.notif_btn_play_pause, playPauseIconRes)
            setInt(R.id.notif_btn_prev, "setColorFilter", normalIconTint)
            setInt(R.id.notif_btn_play_pause, "setColorFilter", activeAccentTint)
            setInt(R.id.notif_btn_next, "setColorFilter", normalIconTint)
            setInt(R.id.notif_btn_close, "setColorFilter", mutedIconTint)

            setOnClickPendingIntent(R.id.notif_btn_prev, prevPending)
            setOnClickPendingIntent(R.id.notif_btn_play_pause, playPausePending)
            setOnClickPendingIntent(R.id.notif_btn_next, nextPending)
            setOnClickPendingIntent(R.id.notif_btn_close, stopPending)
        }

        // --- 2. EXPANDED CUSTOM REMOTE VIEW (Standard Deck vs Vinyl Spotlight) ---
        val expandedLayoutRes = if (style.useVinylSpotlightLayout) {
            R.layout.notification_hybrid_vinyl_expanded
        } else {
            R.layout.notification_hybrid_expanded
        }

        val expandedView = RemoteViews(context.packageName, expandedLayoutRes).apply {
            setImageViewBitmap(R.id.notif_bg_image, expandedBg)
            setImageViewBitmap(R.id.notif_artwork, framedExpandedArt)
            setImageViewBitmap(R.id.notif_progress_art, progressStrip)
            setTextViewText(R.id.notif_badge, badgeLabel)
            setTextViewText(R.id.notif_title, title)
            setTextViewText(R.id.notif_subtitle, subtitle)

            setTextColor(R.id.notif_badge, badgeColor)
            setTextColor(R.id.notif_title, titleColor)
            setTextColor(R.id.notif_subtitle, subtitleColor)

            setImageViewResource(R.id.notif_btn_shuffle, shuffleIconRes)
            setImageViewResource(R.id.notif_btn_play_pause, playPauseIconRes)
            setImageViewResource(R.id.notif_btn_repeat, repeatIconRes)

            setInt(R.id.notif_btn_shuffle, "setColorFilter", if (isShuffle) activeAccentTint else mutedIconTint)
            setInt(R.id.notif_btn_prev, "setColorFilter", normalIconTint)
            setInt(R.id.notif_btn_play_pause, "setColorFilter", activeAccentTint)
            setInt(R.id.notif_btn_next, "setColorFilter", normalIconTint)
            setInt(R.id.notif_btn_repeat, "setColorFilter", if (repeatMode > 0) activeAccentTint else mutedIconTint)
            setInt(R.id.notif_btn_close, "setColorFilter", mutedIconTint)

            setOnClickPendingIntent(R.id.notif_btn_shuffle, shufflePending)
            setOnClickPendingIntent(R.id.notif_btn_prev, prevPending)
            setOnClickPendingIntent(R.id.notif_btn_play_pause, playPausePending)
            setOnClickPendingIntent(R.id.notif_btn_next, nextPending)
            setOnClickPendingIntent(R.id.notif_btn_repeat, repeatPending)
            setOnClickPendingIntent(R.id.notif_btn_close, stopPending)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            builder.setCustomContentView(compactView)
            builder.setCustomBigContentView(expandedView)
            builder.setCustomHeadsUpContentView(compactView)
            // Use DecoratedCustomViewStyle only when desired; leaving pure full-bleed custom view
            // makes every single skin look dramatically distinct in the Android shade!
        } else {
            @Suppress("DEPRECATION")
            builder.setContent(compactView)
        }
    }

    private fun getOrCreateBackgroundSkin(style: HybridNotificationStyle, expanded: Boolean): Bitmap {
        val key = "${style.id}_${if (expanded) "exp" else "cmp"}"
        bgBitmapCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }

        val w = 720
        val h = if (expanded) 280 else 136
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val wf = w.toFloat()
        val hf = h.toFloat()

        // Base gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, wf, hf,
                intArrayOf(style.bgStartHex.toInt(), style.bgEndHex.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
        }
        val radius = 26f
        c.drawRoundRect(RectF(0f, 0f, wf, hf), radius, radius, bgPaint)

        val primary = style.primaryColorHex.toInt()
        val secondary = style.secondaryColorHex.toInt()

        // Bespoke pattern per style
        when (style) {
            HybridNotificationStyle.NEON_PULSE_WAVE -> {
                val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                val barCount = 30
                val step = wf / barCount
                for (i in 0 until barCount) {
                    val wave = (0.28f + 0.65f * abs(sin(i * 0.42f + 0.7f))).toFloat()
                    val bh = hf * 0.42f * wave
                    barPaint.color = if (i % 2 == 0) applyAlpha(primary, 48) else applyAlpha(secondary, 44)
                    c.drawRoundRect(
                        RectF(i * step + 4f, hf - bh, (i + 1) * step - 4f, hf),
                        6f, 6f, barPaint
                    )
                }
                drawGlowBorder(c, wf, hf, radius, primary, secondary, 3.5f)
            }

            HybridNotificationStyle.VINYL_DISC_CLUB -> {
                val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = 2f
                    color = applyAlpha(primary, 36)
                }
                for (r in 1..6) {
                    c.drawCircle(wf * 0.88f, hf * 0.5f, 36f + r * 24f, groovePaint)
                }
                drawGlowBorder(c, wf, hf, radius, primary, secondary, 3f)
            }

            HybridNotificationStyle.RETRO_CASSETTE_DECK -> {
                // Classic orange/red diagonal cassette stripes
                val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG)
                stripePaint.color = applyAlpha(primary, 42)
                c.drawRect(0f, hf * 0.14f, wf, hf * 0.24f, stripePaint)
                stripePaint.color = applyAlpha(secondary, 36)
                c.drawRect(0f, hf * 0.26f, wf, hf * 0.32f, stripePaint)
                // Cassette screw dots in 4 corners
                val screwPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = applyAlpha(0xFFFFFFFF.toInt(), 70) }
                c.drawCircle(18f, 18f, 4f, screwPaint)
                c.drawCircle(wf - 18f, 18f, 4f, screwPaint)
                c.drawCircle(18f, hf - 18f, 4f, screwPaint)
                c.drawCircle(wf - 18f, hf - 18f, 4f, screwPaint)
                drawGlowBorder(c, wf, hf, radius, primary, secondary, 3f)
            }

            HybridNotificationStyle.AURORA_LIQUID_GLASS -> {
                val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                orbPaint.color = applyAlpha(primary, 52)
                c.drawCircle(wf * 0.22f, hf * 0.15f, hf * 0.72f, orbPaint)
                orbPaint.color = applyAlpha(secondary, 48)
                c.drawCircle(wf * 0.82f, hf * 0.88f, hf * 0.78f, orbPaint)
                // Top glass sheen
                val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, 0f, hf * 0.45f,
                        intArrayOf(0x30FFFFFF, 0x00FFFFFF),
                        null,
                        Shader.TileMode.CLAMP
                    )
                }
                c.drawRoundRect(RectF(2f, 2f, wf - 2f, hf * 0.45f), radius, radius, sheen)
                drawGlowBorder(c, wf, hf, radius, 0x88FFFFFF.toInt(), primary, 2.5f)
            }

            HybridNotificationStyle.AMOLED_STEALTH_BLACK -> {
                // Ultra-clean top emerald micro-accent bar
                val accentBar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, wf, 0f,
                        intArrayOf(0x00000000, primary, secondary, 0x00000000),
                        floatArrayOf(0f, 0.3f, 0.7f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                c.drawRect(0f, 0f, wf, 4f, accentBar)
                drawGlowBorder(c, wf, hf, radius, applyAlpha(primary, 130), applyAlpha(secondary, 110), 2f)
            }

            HybridNotificationStyle.CYBER_HUD_MATRIX -> {
                val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = applyAlpha(primary, 24)
                    strokeWidth = 1.5f
                }
                var x = 28f
                while (x < wf) {
                    c.drawLine(x, 0f, x, hf, gridPaint)
                    x += 36f
                }
                var y = 24f
                while (y < hf) {
                    c.drawLine(0f, y, wf, y, gridPaint)
                    y += 32f
                }
                // Corner HUD brackets
                val bracket = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = primary
                    strokeWidth = 4f
                    this.style = Paint.Style.STROKE
                }
                c.drawLine(10f, 28f, 10f, 10f, bracket)
                c.drawLine(10f, 10f, 34f, 10f, bracket)
                c.drawLine(wf - 10f, hf - 28f, wf - 10f, hf - 10f, bracket)
                c.drawLine(wf - 10f, hf - 10f, wf - 34f, hf - 10f, bracket)
            }

            HybridNotificationStyle.ROYAL_GOLD_LUXURY -> {
                val shimmer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, wf, hf,
                        intArrayOf(0x28FFD54F, 0x05FFD54F, 0x24FFA000),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                c.drawRoundRect(RectF(6f, 6f, wf - 6f, hf - 6f), radius - 4f, radius - 4f, shimmer)
                drawGlowBorder(c, wf, hf, radius, primary, secondary, 3.5f)
            }

            HybridNotificationStyle.SUNSET_LOFI_GRADIENT -> {
                val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        wf * 0.72f, 0f, wf * 0.72f, hf,
                        intArrayOf(applyAlpha(primary, 96), applyAlpha(secondary, 22)),
                        null,
                        Shader.TileMode.CLAMP
                    )
                }
                c.drawCircle(wf * 0.78f, hf * 0.35f, hf * 0.62f, sunPaint)
                drawGlowBorder(c, wf, hf, radius, primary, secondary, 2.5f)
            }

            HybridNotificationStyle.CRYSTAL_LIGHT_AIR -> {
                val gloss = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, wf, hf,
                        intArrayOf(0xAAFFFFFF.toInt(), 0x22007AFF),
                        null,
                        Shader.TileMode.CLAMP
                    )
                }
                c.drawRoundRect(RectF(0f, 0f, wf, hf), radius, radius, gloss)
                drawGlowBorder(c, wf, hf, radius, applyAlpha(primary, 130), applyAlpha(secondary, 110), 2.5f)
            }

            HybridNotificationStyle.DJ_SPECTRUM_PARTY -> {
                val rainbow = intArrayOf(
                    0xFF00E5FF.toInt(),
                    0xFF00E676.toInt(),
                    0xFFFFD54F.toInt(),
                    0xFFFF4081.toInt(),
                    0xFFB388FF.toInt()
                )
                val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                val barCount = 35
                val step = wf / barCount
                for (i in 0 until barCount) {
                    val col = rainbow[i % rainbow.size]
                    val bh = hf * (0.18f + 0.36f * abs(sin(i * 0.55f))).toFloat()
                    barPaint.color = applyAlpha(col, 62)
                    c.drawRoundRect(
                        RectF(i * step + 3f, hf - bh, (i + 1) * step - 3f, hf),
                        5f, 5f, barPaint
                    )
                }
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = 4f
                    shader = LinearGradient(0f, 0f, wf, 0f, rainbow, null, Shader.TileMode.CLAMP)
                }
                c.drawRoundRect(RectF(2f, 2f, wf - 2f, hf - 2f), radius, radius, borderPaint)
            }

            HybridNotificationStyle.SYSTEM_PRO_MEDIA -> {
                drawGlowBorder(c, wf, hf, radius, primary, secondary, 2.5f)
            }
        }

        bgBitmapCache.put(key, bmp)
        return bmp
    }

    private fun createFramedArtwork(
        source: Bitmap,
        style: HybridNotificationStyle,
        isVinylSpotlight: Boolean
    ): Bitmap {
        val size = if (isVinylSpotlight) 216 else 144
        val cacheKey = buildArtworkCacheKey(source, style, isVinylSpotlight, size)
        if (cacheKey != null) {
            framedArtworkCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }
        }
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val scaled = try {
            Bitmap.createScaledBitmap(source, size, size, true)
        } catch (_: Exception) {
            source
        }

        val primary = style.primaryColorHex.toInt()
        val secondary = style.secondaryColorHex.toInt()

        if (isVinylSpotlight) {
            // Draw outer black vinyl grooves + center circular album art + center spindle hole
            val center = size / 2f
            val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF0A0D12.toInt()
            }
            c.drawCircle(center, center, center - 3f, discPaint)

            val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                strokeWidth = 2f
            }
            listOf(0.92f, 0.84f, 0.76f, 0.68f).forEachIndexed { idx, r ->
                groovePaint.color = if (idx % 2 == 0) applyAlpha(primary, 95) else 0x28FFFFFF
                c.drawCircle(center, center, center * r, groovePaint)
            }

            // Inner circular album art
            val innerR = center * 0.60f
            val artPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            c.drawCircle(center, center, innerR, artPaint)

            // Luminous ring around art
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                strokeWidth = 4f
                shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), primary, secondary, Shader.TileMode.CLAMP)
            }
            c.drawCircle(center, center, innerR, ringPaint)

            // Center spindle hole
            val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF080A0E.toInt() }
            c.drawCircle(center, center, size * 0.08f, holePaint)
            val holeRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                strokeWidth = 2f
                color = primary
            }
            c.drawCircle(center, center, size * 0.08f, holeRim)
        } else {
            val radius = when (style) {
                HybridNotificationStyle.CYBER_HUD_MATRIX -> 8f
                HybridNotificationStyle.RETRO_CASSETTE_DECK -> 14f
                else -> 28f
            }
            val rect = RectF(4f, 4f, size - 4f, size - 4f)
            val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
            c.save()
            c.clipPath(path)
            c.drawBitmap(scaled, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            c.restore()

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                strokeWidth = 4f
                shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), primary, secondary, Shader.TileMode.CLAMP)
            }
            c.drawRoundRect(rect, radius, radius, borderPaint)
        }

        if (scaled !== source && !scaled.isRecycled) {
            scaled.recycle()
        }
        if (cacheKey != null && !out.isRecycled) {
            framedArtworkCache.put(cacheKey, out)
        }
        return out
    }

    private fun buildArtworkCacheKey(
        source: Bitmap,
        style: HybridNotificationStyle,
        isVinylSpotlight: Boolean,
        size: Int
    ): String? {
        return try {
            if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
            val maxX = (source.width - 1).coerceAtLeast(0)
            val maxY = (source.height - 1).coerceAtLeast(0)
            val midX = maxX / 2
            val midY = maxY / 2
            var sig = 17
            sig = 31 * sig + source.width
            sig = 31 * sig + source.height
            sig = 31 * sig + source.getPixel(0, 0)
            sig = 31 * sig + source.getPixel(maxX, 0)
            sig = 31 * sig + source.getPixel(0, maxY)
            sig = 31 * sig + source.getPixel(maxX, maxY)
            sig = 31 * sig + source.getPixel(midX, midY)
            "${style.id}_${if (isVinylSpotlight) "v" else "s"}_${size}_$sig"
        } catch (_: Throwable) {
            null
        }
    }

    private fun getOrCreateProgressStrip(style: HybridNotificationStyle, bucket: Int): Bitmap {
        val key = "${style.id}_p_$bucket"
        progressBitmapCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }

        val w = 480
        val h = 18
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val frac = (bucket / 40f).coerceIn(0.03f, 1f)
        val cy = h / 2f

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (style.isLightSurface) 0x330F172A else 0x33FFFFFF
        }
        c.drawRoundRect(RectF(0f, cy - 3.5f, w.toFloat(), cy + 3.5f), 4f, 4f, trackPaint)

        val fillW = (w * frac).coerceAtLeast(10f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, fillW, 0f,
                intArrayOf(style.primaryColorHex.toInt(), style.secondaryColorHex.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
        }
        c.drawRoundRect(RectF(0f, cy - 3.5f, fillW, cy + 3.5f), 4f, 4f, fillPaint)

        // Glowing thumb knob
        val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (style.isLightSurface) style.primaryColorHex.toInt() else 0xFFFFFFFF.toInt()
        }
        c.drawCircle(fillW.coerceIn(7f, w - 7f), cy, 6.5f, thumbPaint)

        progressBitmapCache.put(key, bmp)
        return bmp
    }

    private fun drawGlowBorder(
        canvas: Canvas,
        w: Float,
        h: Float,
        radius: Float,
        startColor: Int,
        endColor: Int,
        strokeWidth: Float
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            shader = LinearGradient(0f, 0f, w, h, startColor, endColor, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(
            RectF(strokeWidth / 2f, strokeWidth / 2f, w - strokeWidth / 2f, h - strokeWidth / 2f),
            radius,
            radius,
            p
        )
    }

    private fun applyAlpha(argb: Int, alpha: Int): Int {
        return (argb and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
    }

    private fun formatMs(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return "%02d:%02d".format(sec / 60L, sec % 60L)
    }
}
