package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.helpers.FakeVaultHelper
import com.example.helpers.StealthCalculatorEngine
import com.example.ui.components.SimpleModeUiState
import com.example.ui.theme.*
import kotlin.math.hypot

@Composable
internal fun PrivateFolderPinPad(
    title: String,
    subtitle: String,
    stepBadge: String? = null,
    pinDigits: String,
    pinLength: Int = 4,
    errorMessage: String?,
    errorTrigger: Int,
    accentColor: Color,
    isLockedOut: Boolean = false,
    showForgotPin: Boolean = false,
    showBiometricButton: Boolean = false,
    isHindi: Boolean = false,
    onDigitPress: (String) -> Unit,
    onBackspace: () -> Unit,
    onClearPin: () -> Unit,
    onBiometricClick: () -> Unit = {},
    onForgotPinClick: () -> Unit = {},
    secondaryActionLabel: String? = null,
    onSecondaryActionClick: (() -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
    val shakeOffset = remember { Animatable(0f) }
    val isSimpleMode = SimpleModeUiState.isEnabled
    val effectiveAccent = if (isSimpleMode) SimpleModeUiState.accentColor() else accentColor
    val effectiveDotCount = pinLength.coerceIn(4, 6)

    LaunchedEffect(errorTrigger) {
        if (errorTrigger > 0) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            val offsets = listOf(-18f, 18f, -14f, 14f, -8f, 8f, 0f)
            offsets.forEach { target ->
                shakeOffset.animateTo(target, animationSpec = tween(durationMillis = 36))
            }
        }
    }

    val keypadRows = remember {
        listOf(
            listOf("1" to "", "2" to "ABC", "3" to "DEF"),
            listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
            listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
            listOf("CLR" to "", "0" to "+", "DEL" to "")
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (stepBadge != null) {
            Surface(
                color = if (isSimpleMode) SimpleModeUiState.surfaceColor() else VaultPlateSurface,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(
                    1.dp,
                    if (isSimpleMode) SimpleModeUiState.dividerColor() else effectiveAccent.copy(alpha = 0.45f)
                )
            ) {
                Text(
                    text = stepBadge,
                    color = effectiveAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        // Architectural Matte Security Shield Plate
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (isSimpleMode) SimpleModeUiState.surfaceColor() else VaultPlateSurface)
                .border(
                    width = 1.dp,
                    color = when {
                        isLockedOut -> HybridCoralRed.copy(alpha = 0.65f)
                        isSimpleMode -> SimpleModeUiState.dividerColor()
                        else -> VaultPlateBorder
                    },
                    shape = RoundedCornerShape(14.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isLockedOut) Icons.Default.Lock else Icons.Default.Shield,
                contentDescription = "Privacy Folder Lock",
                tint = if (isLockedOut) HybridCoralRed else effectiveAccent,
                modifier = Modifier.size(30.dp)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = title,
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = subtitle,
            color = HybridTextSecondary,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            lineHeight = 18.sp,
            modifier = Modifier.widthIn(max = 310.dp)
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Crisp Horizontal PIN Slot Plates with shake feedback
        Row(
            modifier = Modifier
                .offset(x = shakeOffset.value.dp)
                .testTag("privacy_pin_dots"),
            horizontalArrangement = Arrangement.spacedBy(if (effectiveDotCount >= 6) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(effectiveDotCount) { index ->
                val filled = index < pinDigits.length
                val scale by animateFloatAsState(
                    targetValue = if (filled) 1.05f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "pinDotScale_$index"
                )
                val slotBg = when {
                    isLockedOut -> HybridCoralRed.copy(alpha = 0.14f)
                    errorMessage != null && pinDigits.isEmpty() -> HybridCoralRed.copy(alpha = 0.12f)
                    filled -> effectiveAccent.copy(alpha = 0.16f)
                    isSimpleMode -> SimpleModeUiState.surfaceColor()
                    else -> VaultPlateSurface
                }
                val slotBorder = when {
                    isLockedOut -> HybridCoralRed
                    errorMessage != null && pinDigits.isEmpty() -> HybridCoralRed
                    filled -> effectiveAccent
                    isSimpleMode -> SimpleModeUiState.dividerColor()
                    else -> VaultPlateBorder
                }
                Box(
                    modifier = Modifier
                        .size(
                            width = if (effectiveDotCount >= 6) 36.dp else 44.dp,
                            height = if (effectiveDotCount >= 6) 44.dp else 48.dp
                        )
                        .scale(scale)
                        .clip(RoundedCornerShape(10.dp))
                        .background(slotBg)
                        .border(if (filled) 1.5.dp else 1.dp, slotBorder, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (filled) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(effectiveAccent)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .width(10.dp)
                                .height(2.dp)
                                .background(Color.White.copy(alpha = 0.22f))
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Box(
            modifier = Modifier.height(22.dp),
            contentAlignment = Alignment.Center
        ) {
            if (errorMessage != null) {
                Text(
                    text = errorMessage,
                    color = HybridCoralRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Flat Architectural Matte Numeric Key Plates
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            val plateSurface = if (isSimpleMode) SimpleModeUiState.surfaceColor() else VaultPlateSurface
            val plateBorder = if (isSimpleMode) SimpleModeUiState.dividerColor() else VaultPlateBorder
            keypadRows.forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    row.forEach { (key, letters) ->
                        when (key) {
                            "CLR" -> {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(60.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(plateSurface.copy(alpha = if (pinDigits.isNotEmpty()) 1f else 0.45f))
                                        .border(1.dp, plateBorder, RoundedCornerShape(12.dp))
                                        .clickable(enabled = !isLockedOut && pinDigits.isNotEmpty()) {
                                            onClearPin()
                                        }
                                        .testTag("privacy_pin_clear"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (isHindi) "साफ़" else "CLR",
                                        color = if (pinDigits.isNotEmpty()) HybridTextSecondary else HybridTextSecondary.copy(alpha = 0.35f),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.6.sp
                                    )
                                }
                            }
                            "DEL" -> {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(60.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(plateSurface)
                                        .border(1.dp, plateBorder, RoundedCornerShape(12.dp))
                                        .clickable(enabled = !isLockedOut && pinDigits.isNotEmpty()) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onBackspace()
                                        }
                                        .testTag("privacy_pin_backspace"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                                        contentDescription = "Delete digit",
                                        tint = if (pinDigits.isNotEmpty()) Color.White else HybridTextSecondary.copy(alpha = 0.40f),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            else -> {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(60.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            when {
                                                isLockedOut -> plateSurface.copy(alpha = 0.45f)
                                                else -> plateSurface
                                            }
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isLockedOut) plateBorder.copy(alpha = 0.45f) else plateBorder,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable(enabled = !isLockedOut) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onDigitPress(key)
                                        }
                                        .testTag("privacy_pin_key_$key"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = key,
                                            color = if (isLockedOut) HybridTextSecondary else Color.White,
                                            fontSize = 23.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            lineHeight = 25.sp
                                        )
                                        if (letters.isNotEmpty()) {
                                            Text(
                                                text = letters,
                                                color = HybridTextSecondary.copy(alpha = 0.72f),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = 1.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if ((showBiometricButton && !isLockedOut) || showForgotPin || (secondaryActionLabel != null && onSecondaryActionClick != null)) {
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showBiometricButton && !isLockedOut) {
                    FilledTonalButton(
                        onClick = onBiometricClick,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = effectiveAccent.copy(alpha = 0.16f),
                            contentColor = effectiveAccent
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("privacy_biometric_btn")
                    ) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isHindi) "फिंगरप्रिंट" else "Biometric",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
                if (showForgotPin) {
                    TextButton(
                        onClick = onForgotPinClick,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("privacy_forgot_pin_button")
                    ) {
                        Text(
                            text = if (isHindi) "पिन भूल गए?" else "Forgot PIN?",
                            color = effectiveAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            if (secondaryActionLabel != null && onSecondaryActionClick != null) {
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = onSecondaryActionClick,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("privacy_pin_secondary_action")
                ) {
                    Text(
                        text = secondaryActionLabel,
                        color = HybridTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
internal fun PrivateFolderPatternLockPad(
    title: String,
    subtitle: String,
    stepBadge: String? = null,
    errorMessage: String?,
    errorTrigger: Int,
    accentColor: Color,
    isLockedOut: Boolean = false,
    showForgotPin: Boolean = false,
    showBiometricButton: Boolean = false,
    isHindi: Boolean = false,
    onPatternComplete: (List<Int>) -> Unit,
    onBiometricClick: () -> Unit = {},
    onForgotPinClick: () -> Unit = {},
    secondaryActionLabel: String? = null,
    onSecondaryActionClick: (() -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
    val shakeOffset = remember { Animatable(0f) }
    val isSimpleMode = SimpleModeUiState.isEnabled
    val effectiveAccent = if (isSimpleMode) SimpleModeUiState.accentColor() else accentColor

    var selectedNodes by remember { mutableStateOf<List<Int>>(emptyList()) }
    var activePointer by remember { mutableStateOf<Offset?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(errorTrigger) {
        if (errorTrigger > 0) {
            selectedNodes = emptyList()
            activePointer = null
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            val offsets = listOf(-18f, 18f, -14f, 14f, -8f, 8f, 0f)
            offsets.forEach { target ->
                shakeOffset.animateTo(target, animationSpec = tween(durationMillis = 36))
            }
        }
    }

    fun nodeCenter(index: Int, size: IntSize): Offset {
        val col = index % 3
        val row = index / 3
        val cellW = size.width / 3f
        val cellH = size.height / 3f
        return Offset(col * cellW + cellW / 2f, row * cellH + cellH / 2f)
    }

    fun interpolateMidNode(last: Int, next: Int): Int? {
        val r1 = last / 3
        val c1 = last % 3
        val r2 = next / 3
        val c2 = next % 3
        val dr = r2 - r1
        val dc = c2 - c1
        if (dr % 2 == 0 && dc % 2 == 0 && (dr != 0 || dc != 0)) {
            val midR = r1 + dr / 2
            val midC = c1 + dc / 2
            return midR * 3 + midC
        }
        return null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (stepBadge != null) {
            Surface(
                color = if (isSimpleMode) SimpleModeUiState.surfaceColor() else VaultPlateSurface,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(
                    1.dp,
                    if (isSimpleMode) SimpleModeUiState.dividerColor() else effectiveAccent.copy(alpha = 0.45f)
                )
            ) {
                Text(
                    text = stepBadge,
                    color = effectiveAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (isSimpleMode) SimpleModeUiState.surfaceColor() else VaultPlateSurface)
                .border(
                    1.dp,
                    if (isLockedOut) HybridCoralRed.copy(alpha = 0.65f) else VaultPlateBorder,
                    RoundedCornerShape(14.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isLockedOut) Icons.Default.Lock else Icons.Default.GridOn,
                contentDescription = "Pattern Lock",
                tint = if (isLockedOut) HybridCoralRed else effectiveAccent,
                modifier = Modifier.size(28.dp)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = title,
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = subtitle,
            color = HybridTextSecondary,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 310.dp)
        )

        Spacer(modifier = Modifier.height(12.dp))

        Box(
            modifier = Modifier.height(22.dp),
            contentAlignment = Alignment.Center
        ) {
            if (errorMessage != null) {
                Text(
                    text = errorMessage,
                    color = HybridCoralRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .offset(x = shakeOffset.value.dp)
                .size(276.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (isSimpleMode) SimpleModeUiState.surfaceColor()
                    else VaultPlateSurface
                )
                .border(
                    1.dp,
                    if (isSimpleMode) SimpleModeUiState.dividerColor() else VaultPlateBorder,
                    RoundedCornerShape(14.dp)
                )
                .onSizeChanged { canvasSize = it }
                .pointerInput(isLockedOut) {
                    if (isLockedOut) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val hitRadius = (size.width / 3f) * 0.34f
                        val currentList = mutableListOf<Int>()

                        fun hitTest(pos: Offset) {
                            for (i in 0..8) {
                                if (i !in currentList) {
                                    val center = nodeCenter(i, size)
                                    val d = hypot(pos.x - center.x, pos.y - center.y)
                                    if (d <= hitRadius) {
                                        currentList.lastOrNull()?.let { prev ->
                                            val mid = interpolateMidNode(prev, i)
                                            if (mid != null && mid !in currentList) {
                                                currentList.add(mid)
                                            }
                                        }
                                        currentList.add(i)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        break
                                    }
                                }
                            }
                        }

                        hitTest(down.position)
                        selectedNodes = currentList.toList()
                        activePointer = down.position

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) {
                                break
                            }
                            change.consume()
                            activePointer = change.position
                            hitTest(change.position)
                            val updated = currentList.toList()
                            if (updated != selectedNodes) {
                                selectedNodes = updated
                            }
                        }
                        activePointer = null
                        val finalPattern = currentList.toList()
                        selectedNodes = emptyList()
                        if (finalPattern.isNotEmpty()) {
                            onPatternComplete(finalPattern)
                        }
                    }
                }
                .testTag("privacy_pattern_pad")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val activeColor = if (isLockedOut) HybridCoralRed else effectiveAccent
                if (selectedNodes.isNotEmpty() && canvasSize.width > 0) {
                    val path = Path()
                    val firstCenter = nodeCenter(selectedNodes.first(), canvasSize)
                    path.moveTo(firstCenter.x, firstCenter.y)
                    for (idx in 1 until selectedNodes.size) {
                        val c = nodeCenter(selectedNodes[idx], canvasSize)
                        path.lineTo(c.x, c.y)
                    }
                    activePointer?.let { pt ->
                        path.lineTo(pt.x, pt.y)
                    }
                    drawPath(
                        path = path,
                        color = activeColor.copy(alpha = 0.72f),
                        style = Stroke(
                            width = 7.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                for (i in 0..8) {
                    val center = nodeCenter(i, canvasSize)
                    val isHit = i in selectedNodes
                    if (isHit) {
                        drawCircle(
                            color = activeColor.copy(alpha = 0.22f),
                            radius = 22.dp.toPx(),
                            center = center
                        )
                        drawCircle(
                            color = activeColor,
                            radius = 9.dp.toPx(),
                            center = center
                        )
                    } else {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.14f),
                            radius = 16.dp.toPx(),
                            center = center,
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.45f),
                            radius = 5.dp.toPx(),
                            center = center
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showBiometricButton && !isLockedOut) {
                FilledTonalButton(
                    onClick = onBiometricClick,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = effectiveAccent.copy(alpha = 0.16f),
                        contentColor = effectiveAccent
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("privacy_pattern_biometric_btn")
                ) {
                    Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isHindi) "फिंगरप्रिंट" else "Biometric", fontWeight = FontWeight.Bold)
                }
            }
            if (showForgotPin) {
                TextButton(
                    onClick = onForgotPinClick,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("privacy_pattern_forgot_btn")
                ) {
                    Text(
                        text = if (isHindi) "पैटर्न भूल गए?" else "Forgot Pattern?",
                        color = effectiveAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (secondaryActionLabel != null && onSecondaryActionClick != null) {
            TextButton(
                onClick = onSecondaryActionClick,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("privacy_pattern_secondary_action")
            ) {
                Text(
                    text = secondaryActionLabel,
                    color = HybridTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
internal fun PrivateFolderStealthCalculatorPad(
    accentColor: Color,
    isLockedOut: Boolean = false,
    lockoutSeconds: Int = 0,
    showBiometricButton: Boolean = false,
    isHindi: Boolean = false,
    onVerifyStealthPin: (pinCandidate: String, onResult: (Boolean) -> Unit) -> Unit,
    onBiometricClick: () -> Unit = {},
    onForgotPinClick: () -> Unit = {}
) {
    val haptic = LocalHapticFeedback.current
    val isSimpleMode = SimpleModeUiState.isEnabled
    val effectiveAccent = if (isSimpleMode) SimpleModeUiState.accentColor() else accentColor
    val effectiveSurface = if (isSimpleMode) SimpleModeUiState.surfaceColor() else VaultPlateSurface
    val effectiveBg = if (isSimpleMode) SimpleModeUiState.bgColor() else VaultPlateCanvasBg
    val effectiveBorder = if (isSimpleMode) SimpleModeUiState.dividerColor() else VaultPlateBorder

    var expression by remember { mutableStateOf("") }
    var displayResult by remember { mutableStateOf("0") }
    var showRecoveryMenu by remember { mutableStateOf(false) }

    val livePreview = remember(expression) {
        val hasOperator = expression.any { it in setOf('+', '-', '×', '÷', '*', '/', '%') }
        if (hasOperator) {
            val eval = StealthCalculatorEngine.evaluateExpression(expression)
            if (eval == "Error") "" else eval
        } else ""
    }

    fun appendToken(token: String) {
        val operators = setOf("+", "-", "×", "÷", "%")
        if (token in operators) {
            if (expression.isEmpty()) {
                if (displayResult != "0" && displayResult != "Error") {
                    expression = displayResult + token
                }
                return
            }
            if (expression.last().toString() in operators) {
                expression = expression.dropLast(1) + token
                return
            }
        }
        if (expression.length < 32) {
            expression += token
        }
    }

    fun handleEquals() {
        if (expression.isBlank()) return
        val candidate = StealthCalculatorEngine.extractPinCandidate(expression)
        if (candidate != null && !isLockedOut) {
            onVerifyStealthPin(candidate) { unlocked ->
                if (!unlocked) {
                    // Preserve discreet calculator illusion when non-PIN number is entered
                    displayResult = candidate
                } else {
                    expression = ""
                    displayResult = "0"
                }
            }
        } else {
            val result = StealthCalculatorEngine.evaluateExpression(expression)
            displayResult = result
            expression = if (result == "Error") "" else result
        }
    }

    val rows = remember {
        listOf(
            listOf("C", "⌫", "%", "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "-"),
            listOf("1", "2", "3", "+"),
            listOf("0", ".", "=")
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(effectiveBg)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Subtle Calculator header plate with discreet unlock options icon
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Calculate,
                    contentDescription = null,
                    tint = HybridTextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isHindi) "कैलकुलेटर" else "Calculator",
                    color = HybridTextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box {
                IconButton(
                    onClick = { showRecoveryMenu = true },
                    modifier = Modifier.testTag("stealth_calc_options_btn")
                ) {
                    Icon(
                        imageVector = if (showBiometricButton) Icons.Default.Fingerprint else Icons.Default.Lock,
                        contentDescription = "Calculator Vault Options",
                        tint = HybridTextSecondary.copy(alpha = 0.65f),
                        modifier = Modifier.size(20.dp)
                    )
                }
                DropdownMenu(
                    expanded = showRecoveryMenu,
                    onDismissRequest = { showRecoveryMenu = false },
                    containerColor = effectiveSurface
                ) {
                    if (showBiometricButton && !isLockedOut) {
                        DropdownMenuItem(
                            text = { Text(if (isHindi) "फिंगरप्रिंट से खोलें" else "Unlock with Biometric", color = Color.White) },
                            leadingIcon = { Icon(Icons.Default.Fingerprint, contentDescription = null, tint = effectiveAccent) },
                            onClick = {
                                showRecoveryMenu = false
                                onBiometricClick()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(if (isHindi) "पिन भूल गए?" else "Forgot PIN / Reset", color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.Shield, contentDescription = null, tint = HybridGold) },
                        onClick = {
                            showRecoveryMenu = false
                            onForgotPinClick()
                        }
                    )
                }
            }
        }

        // Recessed Matte Display Plate (strictly preserves genuine calculator cover even during cooldown)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 8.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(effectiveSurface)
                .border(1.dp, effectiveBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.Bottom
        ) {
            Text(
                text = expression.ifBlank { displayResult },
                color = Color.White,
                fontSize = if ((expression.ifBlank { displayResult }).length > 10) 34.sp else 46.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("stealth_calc_display")
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = livePreview.ifBlank { " " },
                color = HybridTextSecondary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                textAlign = TextAlign.End
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (isHindi) "पिन डालकर '=' दबाएँ" else "Enter PIN then tap '=' to unlock",
                color = HybridTextSecondary.copy(alpha = 0.45f),
                fontSize = 11.sp
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Matte Calculator Key Plates
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            rows.forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    row.forEach { label ->
                        val isEquals = label == "="
                        val isOperator = label in setOf("÷", "×", "-", "+", "%")
                        val isClear = label == "C" || label == "⌫"
                        val weight = if (label == "0") 2f else 1f
                        val bg = when {
                            isEquals -> effectiveAccent
                            isOperator -> effectiveAccent.copy(alpha = 0.14f)
                            isClear -> VaultPlateSurfaceElevated
                            else -> effectiveSurface
                        }
                        val fg = when {
                            isEquals -> contrastContentColor(effectiveAccent)
                            isOperator -> effectiveAccent
                            isClear -> HybridGold
                            else -> Color.White
                        }
                        Box(
                            modifier = Modifier
                                .weight(weight)
                                .height(60.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(bg)
                                .border(
                                    1.dp,
                                    if (isEquals) effectiveAccent else effectiveBorder,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    when (label) {
                                        "C" -> {
                                            expression = ""
                                            displayResult = "0"
                                        }
                                        "⌫" -> {
                                            if (expression.isNotEmpty()) {
                                                expression = expression.dropLast(1)
                                            }
                                        }
                                        "=" -> handleEquals()
                                        else -> appendToken(label)
                                    }
                                }
                                .testTag("stealth_calc_key_$label"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = fg,
                                fontSize = if (isEquals) 26.sp else 22.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PrivateFolderRecoverySetupDialog(
    initialQuestion: String,
    accentColor: Color,
    isHindi: Boolean,
    onDismiss: () -> Unit,
    onSave: (question: String, answer: String) -> Unit
) {
    val presetQuestions = remember(isHindi) {
        if (isHindi) {
            listOf(
                "आपकी सबसे पसंदीदा फिल्म कौन सी है?",
                "आपके सबसे अच्छे दोस्त का नाम क्या है?",
                "आपका जन्म किस शहर में हुआ था?",
                "आपका पसंदीदा गाना कौन सा है?"
            )
        } else {
            listOf(
                "What is your favorite movie?",
                "What is your best friend's name?",
                "Which city were you born in?",
                "What is your favorite song?"
            )
        }
    }
    var selectedQuestion by remember {
        mutableStateOf(initialQuestion.ifBlank { presetQuestions.first() })
    }
    var answerText by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }
    val isSimple = SimpleModeUiState.isEnabled

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else VaultPlateSurface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                text = if (isHindi) "सुरक्षा प्रश्न सेट करें" else "Set Security Question",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isHindi) {
                        "अगर आप कभी पिन या पैटर्न भूल जाएँ, तो इस सवाल से प्राइवेसी वॉल्ट रीसेट कर सकते हैं।"
                    } else {
                        "If you ever forget your PIN or Pattern, you can reset your Privacy Vault using this question."
                    },
                    color = HybridTextSecondary,
                    fontSize = 12.sp
                )
                presetQuestions.forEach { q ->
                    val isSelected = selectedQuestion == q
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) accentColor.copy(alpha = 0.16f) else VaultPlateSurfaceElevated)
                            .border(
                                1.dp,
                                if (isSelected) accentColor else VaultPlateBorder,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { selectedQuestion = q }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = q,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                tint = accentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = answerText,
                    onValueChange = {
                        answerText = it
                        validationError = null
                    },
                    label = { Text(if (isHindi) "आपका उत्तर" else "Your Answer") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("privacy_recovery_answer_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accentColor,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedLabelColor = accentColor,
                        unfocusedLabelColor = HybridTextSecondary
                    )
                )
                if (validationError != null) {
                    Text(validationError!!, color = HybridCoralRed, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (answerText.trim().length < 2) {
                        validationError = if (isHindi) "कम से कम 2 अक्षर लिखें" else "Enter at least 2 characters"
                    } else {
                        onSave(selectedQuestion, answerText.trim())
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = contrastContentColor(accentColor)
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("privacy_recovery_save_btn")
            ) {
                Text(if (isHindi) "सेव करें" else "Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (isHindi) "बाद में" else "Later", color = HybridTextSecondary)
            }
        }
    )
}

@Composable
internal fun PrivateFolderForgotPinDialog(
    hasRecoveryQuestion: Boolean,
    recoveryQuestion: String,
    vaultLockType: com.example.helpers.VaultLockType = com.example.helpers.VaultLockType.PIN_4,
    accentColor: Color,
    isHindi: Boolean,
    onVerifyAnswer: (String) -> Boolean,
    onResetPin: (String) -> Unit,
    onSwitchToPatternSetup: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var step by remember { mutableIntStateOf(1) }
    var answerInput by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var resetToPattern by remember(vaultLockType) {
        mutableStateOf(vaultLockType == com.example.helpers.VaultLockType.PATTERN)
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val isSimple = SimpleModeUiState.isEnabled

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else VaultPlateSurface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                text = if (isHindi) "वॉल्ट लॉक रीसेट करें" else "Reset Privacy Access",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
        },
        text = {
            if (!hasRecoveryQuestion) {
                Text(
                    text = if (isHindi) {
                        "अभी तक कोई सुरक्षा प्रश्न सेट नहीं किया गया है। अनलॉक करने के बाद सेटिंग्स में जाकर सुरक्षा प्रश्न ज़रूर सेट करें।"
                    } else {
                        "No security question has been set yet. Once unlocked, open Privacy Vault Settings to add a security question for recovery."
                    },
                    color = HybridTextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            } else if (step == 1) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = recoveryQuestion,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    OutlinedTextField(
                        value = answerInput,
                        onValueChange = {
                            answerInput = it
                            errorMsg = null
                        },
                        label = { Text(if (isHindi) "सही उत्तर लिखें" else "Enter Answer") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accentColor,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedLabelColor = accentColor,
                            unfocusedLabelColor = HybridTextSecondary
                        )
                    )
                    if (errorMsg != null) {
                        Text(errorMsg!!, color = HybridCoralRed, fontSize = 12.sp)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilterChip(
                            selected = !resetToPattern,
                            onClick = { resetToPattern = false },
                            label = { Text(if (isHindi) "नया पिन" else "New PIN", fontWeight = FontWeight.Bold) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = resetToPattern,
                            onClick = { resetToPattern = true },
                            label = { Text(if (isHindi) "नया पैटर्न" else "New Pattern", fontWeight = FontWeight.Bold) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (resetToPattern) {
                        Text(
                            text = if (isHindi) {
                                "नीचे बटन दबाकर नया 4+ डॉट पैटर्न लॉक ड्रॉ करें।"
                            } else {
                                "Tap below to draw and save a new 4+ dot Pattern Lock."
                            },
                            color = HybridTextSecondary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    } else {
                        Text(
                            text = if (isHindi) "नया 4 या 6 अंकों का पिन डालें" else "Create a new 4 or 6-digit PIN",
                            color = HybridTextSecondary,
                            fontSize = 13.sp
                        )
                        OutlinedTextField(
                            value = newPin,
                            onValueChange = { value ->
                                if (value.length <= 6 && value.all { it.isDigit() }) {
                                    newPin = value
                                    errorMsg = null
                                }
                            },
                            label = { Text(if (isHindi) "नया पिन (4 या 6 अंक)" else "New PIN (4 or 6 digits)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = accentColor,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        OutlinedTextField(
                            value = confirmPin,
                            onValueChange = { value ->
                                if (value.length <= 6 && value.all { it.isDigit() }) {
                                    confirmPin = value
                                    errorMsg = null
                                }
                            },
                            label = { Text(if (isHindi) "पिन कन्फर्म करें" else "Confirm PIN") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = accentColor,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                    }
                    if (errorMsg != null) {
                        Text(errorMsg!!, color = HybridCoralRed, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            if (!hasRecoveryQuestion) {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (isHindi) "ठीक है" else "OK", color = accentColor, fontWeight = FontWeight.Bold)
                }
            } else if (step == 1) {
                Button(
                    onClick = {
                        if (onVerifyAnswer(answerInput)) {
                            step = 2
                            errorMsg = null
                        } else {
                            errorMsg = if (isHindi) "गलत उत्तर! दोबारा कोशिश करें।" else "Incorrect answer. Please try again."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = contrastContentColor(accentColor)
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(if (isHindi) "सत्यापित करें" else "Verify", fontWeight = FontWeight.Bold)
                }
            } else if (resetToPattern) {
                Button(
                    onClick = onSwitchToPatternSetup,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = contrastContentColor(accentColor)
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(if (isHindi) "नया पैटर्न सेट करें" else "Draw New Pattern", fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = {
                        when {
                            newPin.length != 4 && newPin.length != 6 -> errorMsg = if (isHindi) "4 या 6 अंकों का पिन डालें" else "Enter a 4 or 6-digit PIN"
                            newPin == FakeVaultHelper.DECOY_PIN || newPin == FakeVaultHelper.DECOY_PIN_6 ->
                                errorMsg = if (isHindi) "यह डेकॉय पिन आरक्षित है" else "$newPin is reserved for Decoy Vault"
                            newPin != confirmPin -> errorMsg = if (isHindi) "पिन मैच नहीं हुआ" else "PINs do not match"
                            else -> onResetPin(newPin)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = contrastContentColor(accentColor)
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(if (isHindi) "पिन बदलें" else "Reset PIN", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            if (hasRecoveryQuestion) {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (isHindi) "रद्द करें" else "Cancel", color = HybridTextSecondary)
                }
            }
        }
    )
}
