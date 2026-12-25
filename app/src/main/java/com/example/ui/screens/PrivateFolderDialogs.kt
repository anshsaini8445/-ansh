package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.MediaItem
import com.example.data.model.RecycledMediaItem
import com.example.helpers.IntruderLogEntry
import com.example.helpers.VaultAutoLockTimeout
import com.example.helpers.VaultCryptoStorageEngine
import com.example.helpers.VaultLockType
import com.example.helpers.VaultSecurityPrefs
import com.example.ui.components.SimpleModeUiState
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun PrivateFolderSettingsDialog(
    lockType: VaultLockType,
    hasPatternConfigured: Boolean,
    hasCustomDecoyPin: Boolean,
    biometricAvailable: Boolean,
    biometricEnabled: Boolean,
    autoLockTimeout: VaultAutoLockTimeout,
    stealthCalcEnabled: Boolean,
    panicShakeLock: Boolean,
    flipToLockEnabled: Boolean,
    intruderSelfieEnabled: Boolean,
    hasRecoveryQuestion: Boolean,
    intruderCount: Int,
    accentColor: Color,
    isHindi: Boolean,
    onSelectLockType: (VaultLockType) -> Unit,
    onChangePin: () -> Unit,
    onSetupPattern: () -> Unit,
    onSetupDecoyPin: () -> Unit,
    onSetupRecovery: () -> Unit,
    onToggleBiometric: () -> Unit,
    onSelectAutoLockTimeout: (VaultAutoLockTimeout) -> Unit,
    onToggleStealthCalc: () -> Unit,
    onTogglePanicShake: () -> Unit,
    onToggleFlipToLock: () -> Unit,
    onToggleIntruderSelfie: () -> Unit,
    onOpenIntruderLogs: () -> Unit,
    onLockNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val isSimple = SimpleModeUiState.isEnabled
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else VaultPlateSurface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accentColor.copy(alpha = 0.14f))
                        .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = if (isHindi) "वॉल्ट सुरक्षा सेटिंग्स" else "Privacy Vault Settings",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (isHindi) "लॉक प्रकार चुनें" else "Lock Method",
                    color = HybridTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VaultLockType.entries.forEach { type ->
                        val selected = lockType == type
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) accentColor.copy(alpha = 0.18f) else VaultPlateSurfaceElevated)
                                .border(
                                    if (selected) 1.5.dp else 1.dp,
                                    if (selected) accentColor else VaultPlateBorder,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectLockType(type) }
                                .padding(horizontal = 6.dp, vertical = 10.dp)
                                .testTag("privacy_lock_type_${type.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isHindi) type.labelHi else type.labelEn,
                                color = if (selected) accentColor else Color.White,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                VaultSettingsActionRow(
                    icon = Icons.Default.Password,
                    title = if (isHindi) "पिन बदलें (4 या 6 अंक)" else "Change PIN (4 or 6 Digits)",
                    subtitle = if (isHindi) "नया एक्सेस पिन अपडेट करें" else "Update your numeric vault PIN",
                    accentColor = accentColor,
                    testTag = "privacy_setting_change_pin",
                    onClick = onChangePin
                )
                VaultSettingsActionRow(
                    icon = Icons.Default.GridOn,
                    title = if (isHindi) "पैटर्न लॉक सेटअप" else "Pattern Lock Setup",
                    subtitle = if (hasPatternConfigured) {
                        if (isHindi) "पैटर्न सेट है • बदलने के लिए टैप करें" else "Pattern active • Tap to redraw"
                    } else {
                        if (isHindi) "3x3 पैटर्न लॉक सेट करें" else "Draw a custom 3x3 unlock pattern"
                    },
                    accentColor = accentColor,
                    testTag = "privacy_setting_pattern",
                    onClick = onSetupPattern
                )
                VaultSettingsActionRow(
                    icon = Icons.Default.TheaterComedy,
                    title = if (isHindi) "कस्टम डेकॉय पिन" else "Custom Decoy Vault PIN",
                    subtitle = if (hasCustomDecoyPin) {
                        if (isHindi) "कस्टम डेकॉय पिन सक्रिय" else "Custom Decoy PIN active"
                    } else {
                        if (isHindi) "डिफ़ॉल्ट 0000 / 000000 • बदलने को टैप करें" else "Default 0000 / 000000 • Tap to customize"
                    },
                    accentColor = HybridGold,
                    testTag = "privacy_setting_decoy_pin",
                    onClick = onSetupDecoyPin
                )
                VaultSettingsActionRow(
                    icon = Icons.AutoMirrored.Filled.HelpOutline,
                    title = if (isHindi) "सुरक्षा प्रश्न" else "Security Question",
                    subtitle = if (hasRecoveryQuestion) {
                        if (isHindi) "सेट है • बदलने के लिए टैप करें" else "Configured • Tap to update"
                    } else {
                        if (isHindi) "पिन भूलने पर रीसेट के लिए सेट करें" else "Add question for PIN recovery"
                    },
                    accentColor = if (hasRecoveryQuestion) accentColor else HybridGold,
                    testTag = "privacy_setting_recovery",
                    onClick = onSetupRecovery
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(vertical = 2.dp))

                if (biometricAvailable) {
                    VaultSettingsSwitchRow(
                        icon = Icons.Default.Fingerprint,
                        title = if (isHindi) "बायोमेट्रिक अनलॉक" else "Biometric Unlock",
                        subtitle = if (isHindi) "फिंगरप्रिंट या फेस से तुरंत खोलें" else "Fingerprint / Face instant access",
                        checked = biometricEnabled,
                        accentColor = accentColor,
                        testTag = "privacy_setting_biometric",
                        onToggle = onToggleBiometric
                    )
                }

                Text(
                    text = if (isHindi) "ऑटो-लॉक टाइमर (ऐप बैकग्राउंड पर)" else "Auto-Lock Delay Timer",
                    color = HybridTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(VaultAutoLockTimeout.entries, key = { it.id }) { timeout ->
                        val selected = autoLockTimeout == timeout
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) accentColor.copy(alpha = 0.18f) else VaultPlateSurfaceElevated)
                                .border(
                                    if (selected) 1.5.dp else 1.dp,
                                    if (selected) accentColor else VaultPlateBorder,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectAutoLockTimeout(timeout) }
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                .testTag("privacy_autolock_${timeout.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isHindi) timeout.labelHi else timeout.labelEn,
                                color = if (selected) accentColor else Color.White,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                VaultSettingsSwitchRow(
                    icon = Icons.Default.Calculate,
                    title = if (isHindi) "स्टील्थ कैलकुलेटर मोड" else "Stealth Calculator Disguise",
                    subtitle = if (isHindi) "कैलकुलेटर में पिन + '=' से खोलें" else "Hide vault behind real calculator keypad",
                    checked = stealthCalcEnabled,
                    accentColor = accentColor,
                    testTag = "privacy_setting_stealth_calc",
                    onToggle = onToggleStealthCalc
                )

                VaultSettingsSwitchRow(
                    icon = Icons.Default.Vibration,
                    title = if (isHindi) "शेक से तुरंत लॉक" else "Shake to Instant Lock",
                    subtitle = if (isHindi) "फ़ोन हिलाते ही वॉल्ट लॉक" else "Shake device to hide & lock quickly",
                    checked = panicShakeLock,
                    accentColor = accentColor,
                    testTag = "privacy_setting_shake",
                    onToggle = onTogglePanicShake
                )

                VaultSettingsSwitchRow(
                    icon = Icons.Default.ScreenLockRotation,
                    title = if (isHindi) "फ़ोन उल्टा करने पर लॉक" else "Face-Down Flip to Lock",
                    subtitle = if (isHindi) "फ़ोन पलटते ही वॉल्ट लॉक होगा" else "Flip phone face-down to lock instantly",
                    checked = flipToLockEnabled,
                    accentColor = accentColor,
                    testTag = "privacy_setting_flip_lock",
                    onToggle = onToggleFlipToLock
                )

                VaultSettingsSwitchRow(
                    icon = Icons.Default.CameraFront,
                    title = if (isHindi) "इंट्रूडर सेल्फ़ी अलर्ट" else "Intruder Selfie Camera",
                    subtitle = if (isHindi) "गलत पिन पर चुपचाप फ्रंट फ़ोटो लें" else "Capture silent front photo on wrong attempts",
                    checked = intruderSelfieEnabled,
                    accentColor = HybridCoralRed,
                    testTag = "privacy_setting_intruder_selfie",
                    onToggle = onToggleIntruderSelfie
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(vertical = 2.dp))
                VaultSettingsActionRow(
                    icon = Icons.Default.Warning,
                    title = if (isHindi) "गलत पिन अलर्ट ($intruderCount)" else "Wrong PIN Alerts ($intruderCount)",
                    subtitle = if (isHindi) "गलत अनलॉक प्रयास और फ़ोटो देखें" else "View failed attempts & intruder selfies",
                    accentColor = if (intruderCount > 0) HybridCoralRed else HybridTextSecondary,
                    testTag = "privacy_setting_intruder_logs",
                    onClick = onOpenIntruderLogs
                )

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onLockNow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("privacy_setting_lock_now"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor.copy(alpha = 0.16f),
                        contentColor = accentColor
                    )
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isHindi) "अभी लॉक करें" else "Lock Privacy Folder Now",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (isHindi) "बंद करें" else "Done", color = accentColor, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun VaultSettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(VaultPlateSurfaceElevated)
            .border(1.dp, VaultPlateBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(subtitle, color = HybridTextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = HybridTextSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun VaultSettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    accentColor: Color,
    testTag: String,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(VaultPlateSurfaceElevated)
            .border(1.dp, if (checked) accentColor.copy(alpha = 0.45f) else VaultPlateBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(subtitle, color = HybridTextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = SwitchDefaults.colors(
                checkedThumbColor = contrastContentColor(accentColor),
                checkedTrackColor = accentColor,
                uncheckedThumbColor = HybridTextSecondary,
                uncheckedTrackColor = VaultPlateCanvasBg
            )
        )
    }
}

@Composable
internal fun VaultPatternSetupDialog(
    accentColor: Color,
    isHindi: Boolean,
    onSavePattern: (List<Int>) -> Unit,
    onDismiss: () -> Unit
) {
    var step by remember { mutableIntStateOf(1) }
    var firstPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var shakeTrigger by remember { mutableIntStateOf(0) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = if (SimpleModeUiState.isEnabled) SimpleModeUiState.bgColor() else HybridDarkBg,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                PrivateFolderPatternLockPad(
                    title = if (step == 1) {
                        if (isHindi) "नया पैटर्न बनाएँ" else "Draw New Pattern"
                    } else {
                        if (isHindi) "पैटर्न कन्फर्म करें" else "Confirm Pattern"
                    },
                    subtitle = if (step == 1) {
                        if (isHindi) "कम से कम 4 बिंदुओं को जोड़ें" else "Connect at least 4 dots"
                    } else {
                        if (isHindi) "पुष्टि करने के लिए वही पैटर्न दोबारा बनाएँ" else "Draw the same pattern again to confirm"
                    },
                    stepBadge = if (step == 1) {
                        if (isHindi) "चरण 1 / 2" else "Step 1 of 2"
                    } else {
                        if (isHindi) "चरण 2 / 2" else "Step 2 of 2"
                    },
                    errorMessage = errorMsg,
                    errorTrigger = shakeTrigger,
                    accentColor = accentColor,
                    isHindi = isHindi,
                    onPatternComplete = { nodes ->
                        if (nodes.size < 4) {
                            errorMsg = if (isHindi) "कम से कम 4 बिंदु जोड़ें" else "Connect at least 4 dots"
                            shakeTrigger++
                        } else if (step == 1) {
                            firstPattern = nodes
                            errorMsg = null
                            step = 2
                        } else if (nodes == firstPattern) {
                            onSavePattern(nodes)
                        } else {
                            errorMsg = if (isHindi) "पैटर्न मैच नहीं हुआ, फिर से बनाएँ" else "Patterns didn't match. Draw again."
                            step = 1
                            firstPattern = emptyList()
                            shakeTrigger++
                        }
                    },
                    secondaryActionLabel = if (isHindi) "रद्द करें" else "Cancel",
                    onSecondaryActionClick = onDismiss
                )
            }
        }
    }
}

@Composable
internal fun VaultCustomDecoyPinDialog(
    accentColor: Color,
    isHindi: Boolean,
    onSaveDecoyPin: (String) -> Boolean,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit
) {
    var decoyPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val isSimple = SimpleModeUiState.isEnabled

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else VaultPlateSurface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                text = if (isHindi) "कस्टम डेकॉय पिन सेट करें" else "Custom Decoy Vault PIN",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isHindi) {
                        "यह नकली वॉल्ट पिन (4 या 6 अंक) डालकर आप केवल 'डेकॉय में दिखाएँ' वाली सुरक्षित फ़ाइलें दिखा सकते हैं।"
                    } else {
                        "Entering this 4 or 6-digit PIN opens your safe Decoy Vault showing only items marked as Decoy-Safe."
                    },
                    color = HybridTextSecondary,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = decoyPin,
                    onValueChange = { v ->
                        if (v.length <= 6 && v.all { it.isDigit() }) {
                            decoyPin = v
                            errorMsg = null
                        }
                    },
                    label = { Text(if (isHindi) "डेकॉय पिन (4 या 6 अंक)" else "Decoy PIN (4 or 6 digits)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("privacy_decoy_pin_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accentColor,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { v ->
                        if (v.length <= 6 && v.all { it.isDigit() }) {
                            confirmPin = v
                            errorMsg = null
                        }
                    },
                    label = { Text(if (isHindi) "कन्फर्म डेकॉय पिन" else "Confirm Decoy PIN") },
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
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        decoyPin.length != 4 && decoyPin.length != 6 ->
                            errorMsg = if (isHindi) "4 या 6 अंकों का पिन डालें" else "Enter 4 or 6 digits"
                        decoyPin != confirmPin ->
                            errorMsg = if (isHindi) "पिन मैच नहीं हुआ" else "PINs do not match"
                        onSaveDecoyPin(decoyPin) -> onSuccess()
                        else -> errorMsg = if (isHindi) "सेव नहीं हो सका" else "Invalid Decoy PIN"
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = contrastContentColor(accentColor)
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("privacy_decoy_save_btn")
            ) {
                Text(if (isHindi) "सेव करें" else "Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (isHindi) "रद्द करें" else "Cancel", color = HybridTextSecondary)
            }
        }
    )
}

@Composable
internal fun VaultCreateFolderDialog(
    accentColor: Color,
    isHindi: Boolean,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var folderName by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val isSimple = SimpleModeUiState.isEnabled

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else VaultPlateSurface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                text = if (isHindi) "नया वॉल्ट फ़ोल्डर बनाएँ" else "Create Vault Folder",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = {
                        folderName = it
                        errorMsg = null
                    },
                    label = { Text(if (isHindi) "फ़ोल्डर का नाम" else "Folder Name") },
                    placeholder = { Text(if (isHindi) "जैसे: दस्तावेज़, यात्रा..." else "e.g., Personal, ID Docs, Memories") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_create_folder_input"),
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
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = folderName.trim()
                    if (trimmed.length < 2) {
                        errorMsg = if (isHindi) "कम से कम 2 अक्षर लिखें" else "Enter at least 2 characters"
                    } else {
                        onCreate(trimmed)
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = contrastContentColor(accentColor)
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("vault_create_folder_confirm")
            ) {
                Text(if (isHindi) "बनाएँ" else "Create", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (isHindi) "रद्द करें" else "Cancel", color = HybridTextSecondary)
            }
        }
    )
}

@Composable
internal fun VaultFolderPickerDialog(
    folders: List<String>,
    accentColor: Color,
    isHindi: Boolean,
    onSelectFolder: (String) -> Unit,
    onCreateNewFolderClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val isSimple = SimpleModeUiState.isEnabled
    val distinctFolders = remember(folders) {
        (listOf(VaultCryptoStorageEngine.DEFAULT_VAULT_FOLDER) + folders).distinct()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else VaultPlateSurface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                text = if (isHindi) "फ़ोल्डर चुनें" else "Move to Vault Folder",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 280.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(distinctFolders, key = { it }) { folder ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(VaultPlateSurfaceElevated)
                            .border(1.dp, VaultPlateBorder, RoundedCornerShape(10.dp))
                            .clickable { onSelectFolder(folder) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Folder, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(folder, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCreateNewFolderClick, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isHindi) "नया फ़ोल्डर" else "New Folder", color = accentColor, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (isHindi) "रद्द करें" else "Cancel", color = HybridTextSecondary)
            }
        }
    )
}

@Composable
internal fun PrivateFolderChangePinDialog(
    accentColor: Color,
    isHindi: Boolean,
    onSubmit: (currentPin: String, newPin: String, onResult: (Boolean) -> Unit) -> Unit,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val isSimple = SimpleModeUiState.isEnabled

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else VaultPlateSurface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                text = if (isHindi) "प्राइवेसी पिन बदलें" else "Change Privacy PIN",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = currentPin,
                    onValueChange = { v ->
                        if (v.length <= 6 && v.all { it.isDigit() }) {
                            currentPin = v
                            errorMsg = null
                        }
                    },
                    label = { Text(if (isHindi) "मौजूदा पिन (4 या 6 अंक)" else "Current PIN (4 or 6 digits)") },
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
                    value = newPin,
                    onValueChange = { v ->
                        if (v.length <= 6 && v.all { it.isDigit() }) {
                            newPin = v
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
                    onValueChange = { v ->
                        if (v.length <= 6 && v.all { it.isDigit() }) {
                            confirmPin = v
                            errorMsg = null
                        }
                    },
                    label = { Text(if (isHindi) "नया पिन कन्फर्म करें" else "Confirm New PIN") },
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
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        currentPin.length != 4 && currentPin.length != 6 ->
                            errorMsg = if (isHindi) "मौजूदा पिन (4 या 6 अंक) डालें" else "Enter your current 4 or 6-digit PIN"
                        newPin.length != 4 && newPin.length != 6 ->
                            errorMsg = if (isHindi) "नया पिन (4 या 6 अंक) डालें" else "Enter a new 4 or 6-digit PIN"
                        VaultSecurityPrefs.isCustomOrDefaultDecoyPin(context, newPin) ->
                            errorMsg = if (isHindi) "यह डेकॉय पिन आरक्षित है" else "$newPin is reserved for Decoy Vault"
                        newPin != confirmPin ->
                            errorMsg = if (isHindi) "नया पिन मैच नहीं हुआ" else "New PINs do not match"
                        else -> {
                            onSubmit(currentPin, newPin) { ok ->
                                if (ok) {
                                    onSuccess()
                                } else {
                                    errorMsg = if (isHindi) "मौजूदा पिन गलत है" else "Current PIN is incorrect"
                                }
                            }
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = contrastContentColor(accentColor)
                ),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(if (isHindi) "अपडेट करें" else "Update", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (isHindi) "रद्द करें" else "Cancel", color = HybridTextSecondary)
            }
        }
    )
}

@Composable
internal fun PrivateFolderFileInfoDialog(
    item: MediaItem,
    accentColor: Color,
    isHindi: Boolean,
    onDismiss: () -> Unit
) {
    val isSimple = SimpleModeUiState.isEnabled
    val isPhoto = item.albumName == "vault:photo"
    val isDoc = item.albumName == "vault:doc"
    val isEncryptedVault = item.path.startsWith(VaultCryptoStorageEngine.VAULT_URI_PREFIX)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else VaultPlateSurface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                text = if (isHindi) "फ़ाइल जानकारी" else "Properties",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VaultPropertyLine(if (isHindi) "नाम" else "File", item.cleanTitle)
                VaultPropertyLine(
                    if (isHindi) "प्रकार" else "Type",
                    when {
                        isPhoto -> "Photo (${item.format.uppercase()})"
                        isDoc -> "Document (${item.format.uppercase()})"
                        item.isVideo -> "Video (${item.format.uppercase()} • ${item.resolution.uppercase()})"
                        else -> "Audio (${item.format.uppercase()})"
                    }
                )
                VaultPropertyLine(if (isHindi) "वॉल्ट फ़ोल्डर" else "Vault Folder", item.folderName)
                if (!isPhoto && !isDoc) {
                    VaultPropertyLine(if (isHindi) "अवधि" else "Duration", item.formattedDuration)
                }
                VaultPropertyLine(if (isHindi) "साइज" else "Size", item.formattedSize)
                VaultPropertyLine(
                    if (isHindi) "सुरक्षा भंडारण" else "Storage Encryption",
                    if (isEncryptedVault) "AES-256-CTR Isolated Vault Sandbox" else item.path
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (isHindi) "ठीक है" else "Close", color = accentColor, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun VaultPropertyLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = HybridTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = Color.White, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun PrivateFolderIntruderLogsDialog(
    logs: List<IntruderLogEntry>,
    accentColor: Color,
    isHindi: Boolean,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit
) {
    val isSimple = SimpleModeUiState.isEnabled
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else VaultPlateSurface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                text = if (isHindi) "गलत पिन प्रयास (${logs.size})" else "Wrong PIN Alerts (${logs.size})",
                color = HybridCoralRed,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 17.sp
            )
        },
        text = {
            if (logs.isEmpty()) {
                Text(
                    text = if (isHindi) "कोई गलत अनलॉक प्रयास दर्ज नहीं हुआ।" else "No failed unlock attempts recorded.",
                    color = HybridTextSecondary,
                    fontSize = 13.sp
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = logs,
                        key = { idx, entry -> "intruder_${idx}_${entry.timestamp}" }
                    ) { _, entry ->
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        var selfieBitmap by remember(entry.photoPath) {
                            mutableStateOf<android.graphics.Bitmap?>(null)
                        }
                        LaunchedEffect(entry.photoPath) {
                            val p = entry.photoPath
                            selfieBitmap = if (!p.isNullOrBlank()) {
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                        val f = File(p)
                                        if (!f.exists()) return@runCatching null
                                        if (p.endsWith(".hvp", ignoreCase = true)) {
                                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                            VaultCryptoStorageEngine.openDecryptedInputStream(ctx, f).use { s ->
                                                BitmapFactory.decodeStream(s, null, bounds)
                                            }
                                            var sample = 1
                                            val longest = maxOf(bounds.outWidth, bounds.outHeight)
                                            while (longest / sample > 256) {
                                                sample *= 2
                                            }
                                            val opts = BitmapFactory.Options().apply {
                                                inMutable = false
                                                inSampleSize = sample
                                            }
                                            VaultCryptoStorageEngine.openDecryptedInputStream(ctx, f).use { s ->
                                                BitmapFactory.decodeStream(s, null, opts)
                                            }
                                        } else {
                                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                            BitmapFactory.decodeFile(f.absolutePath, bounds)
                                            var sample = 1
                                            val longest = maxOf(bounds.outWidth, bounds.outHeight)
                                            while (longest / sample > 256) {
                                                sample *= 2
                                            }
                                            val opts = BitmapFactory.Options().apply {
                                                inMutable = false
                                                inSampleSize = sample
                                            }
                                            BitmapFactory.decodeFile(f.absolutePath, opts)
                                        }
                                    }.getOrNull()
                                }
                            } else null
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(HybridCoralRed.copy(alpha = 0.12f))
                                .border(1.dp, HybridCoralRed.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val bmp = selfieBitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Intruder Selfie",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${entry.timestamp} • ${entry.pinMask}",
                                    color = HybridCoralRed,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Text(entry.detail, color = Color.White, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (isHindi) "बंद करें" else "Close", color = accentColor, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            if (logs.isNotEmpty()) {
                TextButton(onClick = onClearLogs, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (isHindi) "साफ़ करें" else "Clear", color = HybridCoralRed, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    )
}

@Composable
internal fun PrivateFolderVaultTrashDialog(
    trashItems: List<RecycledMediaItem>,
    accentColor: Color,
    isHindi: Boolean,
    onRestoreAll: () -> Unit,
    onRestoreItem: (MediaItem) -> Unit,
    onDeletePermanently: (MediaItem) -> Unit,
    onEmptyAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val isSimple = SimpleModeUiState.isEnabled
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else VaultPlateSurface,
        shape = RoundedCornerShape(14.dp),
        title = {
            Column {
                Text(
                    text = if (isHindi) "वॉल्ट रीसायकल बिन (${trashItems.size})" else "Vault Recycle Bin (${trashItems.size})",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
                Text(
                    text = if (isHindi) "पिन-लॉक्ड • AES-256 एन्क्रिप्टेड • 30 दिन सुरक्षित" else "PIN-Locked • AES-256 Encrypted • 30 Days Safe",
                    color = accentColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            if (trashItems.isEmpty()) {
                Text(
                    text = if (isHindi) "वॉल्ट रीसायकल बिन खाली है।" else "Your encrypted Vault Recycle Bin is empty.",
                    color = HybridTextSecondary,
                    fontSize = 13.sp
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 310.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(trashItems, key = { it.mediaItem.id }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSimple) SimpleModeUiState.surfaceColor() else VaultPlateSurfaceElevated)
                                .border(
                                    1.dp,
                                    if (isSimple) SimpleModeUiState.dividerColor() else VaultPlateBorder,
                                    RoundedCornerShape(12.dp)
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.mediaItem.cleanTitle,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${entry.mediaItem.formattedSize} • ${entry.daysRemaining}d left",
                                    color = HybridTextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            TextButton(
                                onClick = { onRestoreItem(entry.mediaItem) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = if (isHindi) "वापस लाएँ" else "Restore",
                                    color = accentColor,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                            IconButton(
                                onClick = { onDeletePermanently(entry.mediaItem) },
                                modifier = Modifier.testTag("vault_trash_delete_item_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteForever,
                                    contentDescription = "Delete Permanently",
                                    tint = HybridCoralRed,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (trashItems.isNotEmpty()) {
                    TextButton(onClick = onRestoreAll, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (isHindi) "सब रीस्टोर" else "Restore All", color = accentColor, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = onEmptyAll, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (isHindi) "खाली करें" else "Empty", color = HybridCoralRed, fontWeight = FontWeight.Bold)
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (isHindi) "बंद करें" else "Close", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    )
}
