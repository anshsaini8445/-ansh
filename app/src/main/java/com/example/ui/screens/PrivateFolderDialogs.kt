package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MediaItem
import com.example.helpers.IntruderLogEntry
import com.example.ui.components.SimpleModeUiState
import com.example.ui.theme.*

@Composable
internal fun PrivateFolderSettingsDialog(
    autoLockOnMinimize: Boolean,
    panicShakeLock: Boolean,
    hasRecoveryQuestion: Boolean,
    intruderCount: Int,
    accentColor: Color,
    isHindi: Boolean,
    onChangePin: () -> Unit,
    onSetupRecovery: () -> Unit,
    onToggleAutoLock: () -> Unit,
    onTogglePanicShake: () -> Unit,
    onOpenIntruderLogs: () -> Unit,
    onLockNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val isSimple = SimpleModeUiState.isEnabled
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else HybridCardBg,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.16f)),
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
                    text = if (isHindi) "प्राइवेसी सेटिंग्स" else "Privacy Folder Settings",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VaultSettingsActionRow(
                    icon = Icons.Default.Password,
                    title = if (isHindi) "पिन बदलें" else "Change PIN",
                    subtitle = if (isHindi) "नया 4-अंकों का लॉक पिन सेट करें" else "Update your 4-digit access PIN",
                    accentColor = accentColor,
                    testTag = "privacy_setting_change_pin",
                    onClick = onChangePin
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

                VaultSettingsSwitchRow(
                    icon = Icons.Default.PhonelinkLock,
                    title = if (isHindi) "ऐप बंद होते ही लॉक करें" else "Auto-Lock on Minimize",
                    subtitle = if (isHindi) "ऐप छोड़ते ही फ़ोल्डर लॉक हो जाएगा" else "Lock instantly when switching apps",
                    checked = autoLockOnMinimize,
                    accentColor = accentColor,
                    testTag = "privacy_setting_autolock",
                    onToggle = onToggleAutoLock
                )

                VaultSettingsSwitchRow(
                    icon = Icons.Default.Vibration,
                    title = if (isHindi) "शेक से तुरंत लॉक" else "Shake to Instant Lock",
                    subtitle = if (isHindi) "फ़ोन हिलाते ही प्राइवेसी फ़ोल्डर बंद" else "Shake device to hide & lock quickly",
                    checked = panicShakeLock,
                    accentColor = accentColor,
                    testTag = "privacy_setting_shake",
                    onToggle = onTogglePanicShake
                )

                if (intruderCount > 0) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(vertical = 2.dp))
                    VaultSettingsActionRow(
                        icon = Icons.Default.Warning,
                        title = if (isHindi) "गलत पिन अलर्ट ($intruderCount)" else "Wrong PIN Alerts ($intruderCount)",
                        subtitle = if (isHindi) "गलत अनलॉक प्रयास देखें" else "View failed unlock attempts",
                        accentColor = HybridCoralRed,
                        testTag = "privacy_setting_intruder_logs",
                        onClick = onOpenIntruderLogs
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onLockNow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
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
            TextButton(onClick = onDismiss) {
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
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.04f))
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
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 8.dp)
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
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f)
            )
        )
    }
}

@Composable
internal fun PrivateFolderChangePinDialog(
    accentColor: Color,
    isHindi: Boolean,
    onSubmit: (currentPin: String, newPin: String, onResult: (Boolean) -> Unit) -> Unit,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit
) {
    var currentPin by remember { mutableStateOf("") }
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
                        if (v.length <= 4 && v.all { it.isDigit() }) {
                            currentPin = v
                            errorMsg = null
                        }
                    },
                    label = { Text(if (isHindi) "मौजूदा पिन (4 अंक)" else "Current PIN (4 digits)") },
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
                        if (v.length <= 4 && v.all { it.isDigit() }) {
                            newPin = v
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
                    onValueChange = { v ->
                        if (v.length <= 4 && v.all { it.isDigit() }) {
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
                        currentPin.length != 4 -> errorMsg = if (isHindi) "मौजूदा 4-अंकों का पिन डालें" else "Enter your current 4-digit PIN"
                        newPin.length != 4 -> errorMsg = if (isHindi) "नया 4-अंकों का पिन डालें" else "Enter a new 4-digit PIN"
                        newPin == "0000" -> errorMsg = if (isHindi) "0000 मान्य नहीं है" else "0000 is reserved; choose another PIN"
                        newPin != confirmPin -> errorMsg = if (isHindi) "नया पिन मैच नहीं हुआ" else "New PINs do not match"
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
                )
            ) {
                Text(if (isHindi) "अपडेट करें" else "Update", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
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
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else HybridCardBg,
        shape = RoundedCornerShape(22.dp),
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
                    if (item.isVideo) "Video (${item.format.uppercase()} • ${item.resolution.uppercase()})"
                    else "Audio (${item.format.uppercase()})"
                )
                VaultPropertyLine(if (isHindi) "फ़ोल्डर" else "Source Folder", item.folderName)
                VaultPropertyLine(if (isHindi) "अवधि" else "Duration", item.formattedDuration)
                VaultPropertyLine(if (isHindi) "साइज" else "Size", item.formattedSize)
                VaultPropertyLine(if (isHindi) "लोकेशन" else "Path", item.path)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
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
        containerColor = if (isSimple) SimpleModeUiState.elevatedSurfaceColor() else HybridCardBg,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                text = if (isHindi) "गलत पिन प्रयास (${logs.size})" else "Wrong PIN Alerts (${logs.size})",
                color = HybridCoralRed,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 17.sp
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    items = logs,
                    key = { idx, entry -> "intruder_${idx}_${entry.timestamp}" }
                ) { _, entry ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(HybridCoralRed.copy(alpha = 0.12f))
                            .border(1.dp, HybridCoralRed.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    ) {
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
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isHindi) "बंद करें" else "Close", color = accentColor, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onClearLogs) {
                Text(if (isHindi) "साफ़ करें" else "Clear", color = HybridCoralRed, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}
