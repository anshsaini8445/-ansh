package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.SimpleModeUiState
import com.example.ui.theme.*

@Composable
internal fun PrivateFolderPinPad(
    title: String,
    subtitle: String,
    stepBadge: String? = null,
    pinDigits: String,
    errorMessage: String?,
    errorTrigger: Int,
    accentColor: Color,
    isLockedOut: Boolean = false,
    showForgotPin: Boolean = false,
    isHindi: Boolean = false,
    onDigitPress: (String) -> Unit,
    onBackspace: () -> Unit,
    onClearPin: () -> Unit,
    onForgotPinClick: () -> Unit = {}
) {
    val haptic = LocalHapticFeedback.current
    val shakeOffset = remember { Animatable(0f) }
    val isSimpleMode = SimpleModeUiState.isEnabled
    val effectiveAccent = if (isSimpleMode) SimpleModeUiState.accentColor() else accentColor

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
                color = effectiveAccent.copy(alpha = 0.16f),
                shape = RoundedCornerShape(999.dp),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (isSimpleMode) SimpleModeUiState.dividerColor() else effectiveAccent.copy(alpha = 0.35f)
                )
            ) {
                Text(
                    text = stepBadge,
                    color = effectiveAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        // Clean shield badge icon
        Box(
            modifier = Modifier
                .size(78.dp)
                .clip(CircleShape)
                .background(
                    if (isSimpleMode) {
                        Brush.radialGradient(
                            colors = listOf(
                                SimpleModeUiState.surfaceColor(),
                                SimpleModeUiState.surfaceColor()
                            )
                        )
                    } else {
                        Brush.radialGradient(
                            colors = listOf(
                                (if (isLockedOut) HybridCoralRed else effectiveAccent).copy(alpha = 0.28f),
                                (if (isLockedOut) HybridCoralRed else effectiveAccent).copy(alpha = 0.05f)
                            )
                        )
                    }
                )
                .border(
                    width = if (isSimpleMode) 1.dp else 1.5.dp,
                    color = when {
                        isLockedOut -> HybridCoralRed.copy(alpha = 0.55f)
                        isSimpleMode -> SimpleModeUiState.dividerColor()
                        else -> effectiveAccent.copy(alpha = 0.45f)
                    },
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isLockedOut) Icons.Default.Lock else Icons.Default.Shield,
                contentDescription = "Privacy Folder Lock",
                tint = if (isLockedOut) HybridCoralRed else effectiveAccent,
                modifier = Modifier.size(36.dp)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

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

        Spacer(modifier = Modifier.height(26.dp))

        // Animated 4-dot PIN indicator with shake feedback
        Row(
            modifier = Modifier
                .offset(x = shakeOffset.value.dp)
                .testTag("privacy_pin_dots"),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(4) { index ->
                val filled = index < pinDigits.length
                val scale by animateFloatAsState(
                    targetValue = if (filled) 1.18f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "pinDotScale_$index"
                )
                val dotColor = when {
                    isLockedOut -> HybridCoralRed.copy(alpha = 0.45f)
                    errorMessage != null && pinDigits.isEmpty() -> HybridCoralRed.copy(alpha = 0.35f)
                    filled -> effectiveAccent
                    else -> Color.White.copy(alpha = 0.10f)
                }
                val borderColor = when {
                    isLockedOut -> HybridCoralRed
                    errorMessage != null && pinDigits.isEmpty() -> HybridCoralRed
                    filled -> effectiveAccent
                    else -> Color.White.copy(alpha = 0.30f)
                }
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .scale(scale)
                        .clip(CircleShape)
                        .background(dotColor)
                        .border(1.5.dp, borderColor, CircleShape)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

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

        Spacer(modifier = Modifier.height(14.dp))

        // Circular T9 numeric keypad
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            keypadRows.forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    row.forEach { (key, letters) ->
                        when (key) {
                            "CLR" -> {
                                Box(
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = !isLockedOut && pinDigits.isNotEmpty()) {
                                            onClearPin()
                                        }
                                        .testTag("privacy_pin_clear"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (pinDigits.isNotEmpty()) {
                                        Text(
                                            text = if (isHindi) "साफ़" else "Clear",
                                            color = HybridTextSecondary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            "DEL" -> {
                                Box(
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.05f))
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
                                        tint = if (pinDigits.isNotEmpty()) Color.White else HybridTextSecondary.copy(alpha = 0.45f),
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            else -> {
                                Box(
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isLockedOut -> Color.White.copy(alpha = 0.03f)
                                                isSimpleMode -> SimpleModeUiState.surfaceColor()
                                                else -> HybridCardBg.copy(alpha = 0.92f)
                                            }
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = when {
                                                isLockedOut -> Color.White.copy(alpha = 0.06f)
                                                isSimpleMode -> SimpleModeUiState.dividerColor()
                                                else -> Color.White.copy(alpha = 0.14f)
                                            },
                                            shape = CircleShape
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
                                            fontSize = 24.sp,
                                            fontWeight = FontWeight.Bold,
                                            lineHeight = 26.sp
                                        )
                                        if (letters.isNotEmpty()) {
                                            Text(
                                                text = letters,
                                                color = HybridTextSecondary.copy(alpha = 0.72f),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium,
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

        if (showForgotPin) {
            Spacer(modifier = Modifier.height(20.dp))
            TextButton(
                onClick = onForgotPinClick,
                modifier = Modifier.testTag("privacy_forgot_pin_button")
            ) {
                Text(
                    text = if (isHindi) "पिन भूल गए?" else "Forgot PIN?",
                    color = effectiveAccent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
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
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else HybridCardBg,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                text = if (isHindi) "सुरक्षा प्रश्न सेट करें" else "Set Security Question",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isHindi) {
                        "अगर आप कभी पिन भूल जाएँ, तो इस सवाल से प्राइवेसी फ़ोल्डर रीसेट कर सकते हैं।"
                    } else {
                        "If you ever forget your PIN, you can reset your Privacy Folder using this question."
                    },
                    color = HybridTextSecondary,
                    fontSize = 12.sp
                )
                presetQuestions.forEach { q ->
                    val isSelected = selectedQuestion == q
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) accentColor.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f))
                            .border(
                                1.dp,
                                if (isSelected) accentColor else Color.White.copy(alpha = 0.10f),
                                RoundedCornerShape(12.dp)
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
                modifier = Modifier.testTag("privacy_recovery_save_btn")
            ) {
                Text(if (isHindi) "सेव करें" else "Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isHindi) "बाद में" else "Later", color = HybridTextSecondary)
            }
        }
    )
}

@Composable
internal fun PrivateFolderForgotPinDialog(
    hasRecoveryQuestion: Boolean,
    recoveryQuestion: String,
    accentColor: Color,
    isHindi: Boolean,
    onVerifyAnswer: (String) -> Boolean,
    onResetPin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var step by remember { mutableIntStateOf(1) }
    var answerInput by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val isSimple = SimpleModeUiState.isEnabled

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else HybridCardBg,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                text = if (isHindi) "पिन रीसेट करें" else "Reset Privacy PIN",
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
                        "No security question has been set yet. Once unlocked, open Privacy Folder Settings to add a security question for easy PIN recovery."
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
                    Text(
                        text = if (isHindi) "नया 4-अंकों का पिन डालें" else "Create a new 4-digit PIN",
                        color = HybridTextSecondary,
                        fontSize = 13.sp
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { value ->
                            if (value.length <= 4 && value.all { it.isDigit() }) {
                                newPin = value
                                errorMsg = null
                            }
                        },
                        label = { Text(if (isHindi) "नया पिन (4 अंक)" else "New PIN (4 digits)") },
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
                            if (value.length <= 4 && value.all { it.isDigit() }) {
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
                    if (errorMsg != null) {
                        Text(errorMsg!!, color = HybridCoralRed, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            if (!hasRecoveryQuestion) {
                TextButton(onClick = onDismiss) {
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
                    )
                ) {
                    Text(if (isHindi) "सत्यापित करें" else "Verify", fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = {
                        when {
                            newPin.length != 4 -> errorMsg = if (isHindi) "4 अंकों का पिन डालें" else "Enter a 4-digit PIN"
                            newPin == "0000" -> errorMsg = if (isHindi) "0000 मान्य नहीं है" else "0000 is reserved; pick another PIN"
                            newPin != confirmPin -> errorMsg = if (isHindi) "पिन मैच नहीं हुआ" else "PINs do not match"
                            else -> onResetPin(newPin)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = contrastContentColor(accentColor)
                    )
                ) {
                    Text(if (isHindi) "पिन बदलें" else "Reset PIN", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            if (hasRecoveryQuestion) {
                TextButton(onClick = onDismiss) {
                    Text(if (isHindi) "रद्द करें" else "Cancel", color = HybridTextSecondary)
                }
            }
        }
    )
}
