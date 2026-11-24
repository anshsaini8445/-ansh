package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.helpers.HybridNotificationStyle
import com.example.ui.components.LiquidGlassBox
import com.example.ui.components.LiquidGlassIconOrb
import com.example.ui.i18n.WorldLanguageEngine
import com.example.ui.theme.HybridCyan
import com.example.ui.theme.HybridEmerald
import com.example.viewmodel.PlayerViewModel
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun NotificationStyleStudioScreen(
    viewModel: PlayerViewModel,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val selectedLanguage by viewModel.selectedLanguage.collectAsState()
    val isHindi = remember(selectedLanguage) { WorldLanguageEngine.isHindiActive(selectedLanguage) }
    val activeStyleId by viewModel.notificationStyleId.collectAsState()
    val nowPlaying by viewModel.nowPlaying.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val musicList by viewModel.musicItems.collectAsState()

    val activeStyle = remember(activeStyleId) { HybridNotificationStyle.fromId(activeStyleId) }
    val previewTitle = remember(nowPlaying, musicList) {
        nowPlaying?.cleanTitle
            ?: musicList.firstOrNull()?.cleanTitle
            ?: "Midnight Bass Studio"
    }
    val previewArtist = remember(nowPlaying, musicList) {
        nowPlaying?.artist?.ifBlank { "Hybrid Audio Engine" }
            ?: musicList.firstOrNull()?.artist?.ifBlank { "Hybrid Audio Engine" }
            ?: "Hybrid Player • Hi-Fi Audio"
    }

    var selectedCategory by remember { mutableStateOf("All") }
    val categories = remember {
        listOf("All", "Neon", "DJ", "Glass", "Minimal", "Retro", "Luxury", "Classic")
    }
    val filteredStyles = remember(selectedCategory) {
        if (selectedCategory == "All") {
            HybridNotificationStyle.entries
        } else {
            HybridNotificationStyle.entries.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        }
    }

    var hasNotifPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted
        if (granted) {
            viewModel.selectNotificationStyle(activeStyle.id, pushLivePreview = true)
            Toast.makeText(
                context,
                if (isHindi) "✅ नोटिफिकेशन चालू! ऊपर से पैनल खींचकर देखें" else "✅ Notifications enabled! Swipe down to view live widget",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    BackHandler(onBack = onBackClick)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF070E18), Color(0xFF0A1422), Color(0xFF060B12))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Studio Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidGlassIconOrb(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                size = 42.dp,
                iconSize = 20.dp,
                tintColor = activeStyle.primaryComposeColor,
                glowColor = activeStyle.primaryComposeColor,
                onClick = onBackClick
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isHindi) "नोटिफिकेशन विजेट्स (11)" else "Notification Widgets (11)",
                    color = Color.White,
                    fontWeight = FontWeight.Black,
                    fontSize = 19.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isHindi) "किसी भी स्टाइल पर टैप करें और तुरंत नोटिफिकेशन में लगाएं" else "Tap any widget to apply live in your notification bar",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(activeStyle.primaryComposeColor.copy(alpha = 0.18f))
                    .border(1.dp, activeStyle.primaryComposeColor, RoundedCornerShape(50))
                    .clickable {
                        if (!hasNotifPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.selectNotificationStyle(activeStyle.id, pushLivePreview = true)
                            Toast.makeText(
                                context,
                                if (isHindi) "🔔 लाइव नोटिफिकेशन अपडेट हो गया — ऊपर से स्लाइड करें!" else "🔔 Live notification updated — swipe down shade to see!",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("notif_studio_test_live_btn")
            ) {
                Text(
                    text = if (isHindi) "लाइव देखें" else "Live Test",
                    color = activeStyle.primaryComposeColor,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 11.sp
                )
            }
        }

        // Android 13+ Notification Permission Banner if not yet granted
        if (!hasNotifPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LiquidGlassBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                cornerRadius = 18.dp,
                tintColor = Color(0xFFFFAB40),
                glassAlpha = 0.22f,
                onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = Color(0xFFFFAB40),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isHindi) "नोटिफिकेशन अनुमति दें" else "Allow Notifications to Preview Live",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                        Text(
                            text = if (isHindi) "ताकि चुना गया विजेट ऊपर नोटिफिकेशन बार में तुरंत दिखे" else "So every widget you pick appears immediately in your status bar",
                            color = Color.White.copy(alpha = 0.74f),
                            fontSize = 11.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isHindi) "अनुमति दें" else "ALLOW",
                        color = Color(0xFFFFD54F),
                        fontWeight = FontWeight.Black,
                        fontSize = 11.5.sp
                    )
                }
            }
        }

        // Category Filter Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            categories.forEach { cat ->
                val isSelected = selectedCategory == cat
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isSelected) HybridEmerald else Color.White.copy(alpha = 0.08f))
                        .border(
                            width = 1.dp,
                            color = if (isSelected) Color.White.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(50)
                        )
                        .clickable { selectedCategory = cat }
                        .padding(horizontal = 13.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (cat == "All") "All (${HybridNotificationStyle.entries.size})" else cat,
                        color = if (isSelected) Color.Black else Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 11.5.sp
                    )
                }
            }
        }

        // Live Active Banner
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(HybridEmerald)
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = if (isHindi) "सक्रिय विजेट: ${activeStyle.titleHi}" else "Active Widget: ${activeStyle.titleEn}",
                    color = HybridCyan,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
            Text(
                text = "5-Button Pro Bar",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        // 11 Live Visual Notification Style Cards
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(filteredStyles, key = { _, item -> item.id }) { index, style ->
                val isApplied = style.id == activeStyle.id
                NotificationWidgetPreviewCard(
                    indexNumber = HybridNotificationStyle.entries.indexOf(style) + 1,
                    style = style,
                    isApplied = isApplied,
                    isHindi = isHindi,
                    trackTitle = previewTitle,
                    trackArtist = previewArtist,
                    isPlaying = isPlaying,
                    onApplyClick = {
                        if (!hasNotifPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            viewModel.selectNotificationStyle(style.id, pushLivePreview = false)
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.selectNotificationStyle(style.id, pushLivePreview = true)
                            Toast.makeText(
                                context,
                                if (isHindi) "✅ ${style.titleHi} लग गया! ऊपर से नोटिफिकेशन खींचकर देखें"
                                else "✅ ${style.titleEn} applied live in your Notification Bar!",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun NotificationWidgetPreviewCard(
    indexNumber: Int,
    style: HybridNotificationStyle,
    isApplied: Boolean,
    isHindi: Boolean,
    trackTitle: String,
    trackArtist: String,
    isPlaying: Boolean,
    onApplyClick: () -> Unit
) {
    val primary = style.primaryComposeColor
    val secondary = style.secondaryComposeColor
    val titleColor = if (style.isLightSurface) Color(0xFF0E1726) else Color.White
    val subtitleColor = if (style.isLightSurface) Color(0xFF475569) else Color.White.copy(alpha = 0.78f)
    val iconColor = if (style.isLightSurface) Color(0xFF0F172A) else Color.White

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF101926))
            .border(
                width = if (isApplied) 2.2.dp else 1.dp,
                brush = if (isApplied) {
                    Brush.linearGradient(listOf(primary, secondary))
                } else {
                    Brush.linearGradient(listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.06f)))
                },
                shape = RoundedCornerShape(22.dp)
            )
            .clickable(onClick = onApplyClick)
            .padding(12.dp)
            .testTag("notif_style_card_${style.id}")
    ) {
        // Card Title Row + Apply Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(primary.copy(alpha = 0.20f))
                        .border(1.dp, primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$indexNumber",
                        color = primary,
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp
                    )
                }
                Spacer(modifier = Modifier.width(9.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isHindi) style.titleHi else style.titleEn,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isHindi) style.subtitleHi else style.subtitleEn,
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isApplied) primary else primary.copy(alpha = 0.18f))
                    .border(1.dp, primary, RoundedCornerShape(50))
                    .clickable(onClick = onApplyClick)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("notif_style_apply_${style.id}")
            ) {
                Text(
                    text = if (isApplied) {
                        if (isHindi) "लगा हुआ ✓" else "APPLIED ✓"
                    } else {
                        if (isHindi) "अप्लाई करें" else "APPLY"
                    },
                    color = if (isApplied) Color.Black else primary,
                    fontWeight = FontWeight.Black,
                    fontSize = 11.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // REALISTIC LIVE NOTIFICATION WIDGET MOCKUP (Matches exact RemoteViews skin!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (style.useVinylSpotlightLayout) 132.dp else 124.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.linearGradient(
                        listOf(style.bgStartComposeColor, style.bgEndComposeColor)
                    )
                )
                .border(
                    width = 1.5.dp,
                    brush = Brush.linearGradient(listOf(primary.copy(alpha = 0.8f), secondary.copy(alpha = 0.7f))),
                    shape = RoundedCornerShape(18.dp)
                )
        ) {
            // Style-specific bespoke background art canvas
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                when (style) {
                    HybridNotificationStyle.NEON_PULSE_WAVE -> {
                        val bars = 26
                        val step = w / bars
                        for (i in 0 until bars) {
                            val bh = h * (0.16f + 0.30f * abs(sin(i * 0.45f + 0.6f))).toFloat()
                            drawRoundRect(
                                color = (if (i % 2 == 0) primary else secondary).copy(alpha = 0.22f),
                                topLeft = Offset(i * step + 2f, h - bh),
                                size = Size(step - 4f, bh),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                        }
                    }
                    HybridNotificationStyle.DJ_SPECTRUM_PARTY -> {
                        val rainbow = listOf(
                            Color(0xFF00E5FF), Color(0xFF00E676), Color(0xFFFFD54F),
                            Color(0xFFFF4081), Color(0xFFB388FF)
                        )
                        val bars = 28
                        val step = w / bars
                        for (i in 0 until bars) {
                            val bh = h * (0.14f + 0.28f * abs(sin(i * 0.52f))).toFloat()
                            drawRoundRect(
                                color = rainbow[i % rainbow.size].copy(alpha = 0.26f),
                                topLeft = Offset(i * step + 2f, h - bh),
                                size = Size(step - 4f, bh),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                        }
                    }
                    HybridNotificationStyle.RETRO_CASSETTE_DECK -> {
                        drawRect(primary.copy(alpha = 0.18f), Offset(0f, h * 0.12f), Size(w, h * 0.12f))
                        drawRect(secondary.copy(alpha = 0.15f), Offset(0f, h * 0.26f), Size(w, h * 0.06f))
                    }
                    HybridNotificationStyle.CYBER_HUD_MATRIX -> {
                        var x = 22f
                        while (x < w) {
                            drawLine(primary.copy(alpha = 0.12f), Offset(x, 0f), Offset(x, h), 1f)
                            x += 28f
                        }
                        var y = 20f
                        while (y < h) {
                            drawLine(primary.copy(alpha = 0.12f), Offset(0f, y), Offset(w, y), 1f)
                            y += 24f
                        }
                    }
                    HybridNotificationStyle.AURORA_LIQUID_GLASS -> {
                        drawCircle(primary.copy(alpha = 0.22f), h * 0.65f, Offset(w * 0.2f, h * 0.1f))
                        drawCircle(secondary.copy(alpha = 0.20f), h * 0.7f, Offset(w * 0.85f, h * 0.9f))
                    }
                    HybridNotificationStyle.SUNSET_LOFI_GRADIENT -> {
                        drawCircle(primary.copy(alpha = 0.28f), h * 0.55f, Offset(w * 0.82f, h * 0.35f))
                    }
                    HybridNotificationStyle.VINYL_DISC_CLUB, HybridNotificationStyle.ROYAL_GOLD_LUXURY -> {
                        for (r in 1..4) {
                            drawCircle(
                                color = primary.copy(alpha = 0.16f),
                                radius = 24f + r * 18f,
                                center = Offset(w * 0.90f, h * 0.5f),
                                style = Stroke(width = 1.5f)
                            )
                        }
                    }
                    else -> Unit
                }
            }

            if (style.useVinylSpotlightLayout) {
                // Vinyl Spotlight Geometry (matches notification_hybrid_vinyl_expanded.xml)
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Grooved Vinyl Disc Art
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0A0D12))
                            .border(2.dp, primary, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(primary, secondary))),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF0A0D12))
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${style.badgeTag} • 01:24 / 03:45",
                                color = primary,
                                fontWeight = FontWeight.Black,
                                fontSize = 9.5.sp,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = null,
                                tint = subtitleColor,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = trackTitle,
                            color = titleColor,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = trackArtist,
                            color = subtitleColor,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        // Styled progress strip
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(50))
                                .background(titleColor.copy(alpha = 0.2f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.45f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(50))
                                    .background(Brush.horizontalGradient(listOf(primary, secondary)))
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        PreviewFiveControlRow(
                            primary = primary,
                            iconColor = iconColor,
                            mutedColor = subtitleColor,
                            isPlaying = isPlaying
                        )
                    }
                }
            } else {
                // Standard / Neon / Cassette / Glass / AMOLED / Crystal Layout
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(
                                    RoundedCornerShape(
                                        if (style == HybridNotificationStyle.CYBER_HUD_MATRIX) 4.dp else 12.dp
                                    )
                                )
                                .background(Brush.linearGradient(listOf(primary, secondary)))
                                .border(
                                    1.5.dp,
                                    Color.White.copy(alpha = 0.45f),
                                    RoundedCornerShape(if (style == HybridNotificationStyle.CYBER_HUD_MATRIX) 4.dp else 12.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${style.badgeTag} • HYBRID",
                                color = primary,
                                fontWeight = FontWeight.Black,
                                fontSize = 9.5.sp,
                                maxLines = 1
                            )
                            Text(
                                text = trackTitle,
                                color = titleColor,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = trackArtist,
                                color = subtitleColor,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = null,
                            tint = subtitleColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Progress bar preview
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(titleColor.copy(alpha = 0.2f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .background(Brush.horizontalGradient(listOf(primary, secondary)))
                        )
                    }

                    // 5-button Pro Row: Shuffle | Prev | Play/Pause | Next | Repeat
                    PreviewFiveControlRow(
                        primary = primary,
                        iconColor = iconColor,
                        mutedColor = subtitleColor,
                        isPlaying = isPlaying
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewFiveControlRow(
    primary: Color,
    iconColor: Color,
    mutedColor: Color,
    isPlaying: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Shuffle, contentDescription = "Shuffle", tint = primary, modifier = Modifier.size(18.dp))
        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = iconColor, modifier = Modifier.size(22.dp))
        Icon(
            imageVector = if (isPlaying) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled,
            contentDescription = "Play/Pause",
            tint = primary,
            modifier = Modifier.size(26.dp)
        )
        Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = iconColor, modifier = Modifier.size(22.dp))
        Icon(Icons.Default.Repeat, contentDescription = "Repeat", tint = mutedColor, modifier = Modifier.size(18.dp))
    }
}
