package com.example.helpers

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.util.Locale

enum class VaultLockType(val id: String, val labelEn: String, val labelHi: String, val expectedDigits: Int) {
    PIN_4("pin4", "4-Digit PIN", "4-अंक पिन", 4),
    PIN_6("pin6", "6-Digit PIN", "6-अंक पिन", 6),
    PATTERN("pattern", "Pattern Lock", "पैटर्न लॉक", 0);

    companion object {
        fun fromId(id: String?): VaultLockType =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: PIN_4
    }
}

enum class VaultAutoLockTimeout(val id: String, val labelEn: String, val labelHi: String, val delayMs: Long) {
    IMMEDIATE("immediate", "Immediate", "तुरंत", 0L),
    SEC_15("15s", "15 sec", "15 सेकंड", 15_000L),
    MIN_1("1m", "1 min", "1 मिनट", 60_000L),
    MIN_5("5m", "5 min", "5 मिनट", 300_000L),
    NEVER("never", "Manual Only", "मैनुअल", Long.MAX_VALUE);

    companion object {
        fun fromId(id: String?): VaultAutoLockTimeout =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: IMMEDIATE
    }
}

object VaultSecurityPrefs {
    private const val PREFS_NAME = "HYBRID_VAULT_SECURITY_V3"
    private const val KEY_LOCK_TYPE = "vault_lock_type"
    private const val KEY_PATTERN_HASH = "vault_pattern_hash"
    private const val KEY_BIOMETRIC_ENABLED = "vault_biometric_enabled"
    private const val KEY_AUTO_LOCK_TIMEOUT = "vault_auto_lock_timeout"
    private const val KEY_STEALTH_CALC = "vault_stealth_calculator_enabled"
    private const val KEY_FLIP_TO_LOCK = "vault_flip_to_lock_enabled"
    private const val KEY_INTRUDER_SELFIE = "vault_intruder_selfie_enabled"
    private const val KEY_CUSTOM_DECOY_HASH = "vault_custom_decoy_pin_hash"
    private const val KEY_CUSTOM_DECOY_LEN = "vault_custom_decoy_len"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLockType(context: Context): VaultLockType =
        VaultLockType.fromId(prefs(context).getString(KEY_LOCK_TYPE, VaultLockType.PIN_4.id))

    fun setLockType(context: Context, type: VaultLockType) {
        prefs(context).edit().putString(KEY_LOCK_TYPE, type.id).apply()
    }

    fun savePattern(context: Context, patternNodes: List<Int>) {
        val raw = patternNodes.joinToString("-")
        val hash = SecurityDefenseEngine.hashCredentialPbkdf2("PAT::$raw")
        prefs(context).edit().putString(KEY_PATTERN_HASH, hash).apply()
    }

    fun verifyPattern(context: Context, patternNodes: List<Int>): Boolean {
        val stored = prefs(context).getString(KEY_PATTERN_HASH, "").orEmpty()
        if (stored.isBlank()) return false
        val legacy = "PAT::${patternNodes.joinToString("-")}"
        val matched = SecurityDefenseEngine.verifyCredential(
            raw = legacy,
            storedHash = stored,
            legacySaltedSha256Input = legacy,
            legacyPlainHashInput = null
        )
        if (matched && !SecurityDefenseEngine.isModernCredentialHash(stored)) {
            savePattern(context, patternNodes)
        }
        return matched
    }

    fun hasPatternConfigured(context: Context): Boolean =
        !prefs(context).getString(KEY_PATTERN_HASH, "").isNullOrBlank()

    fun isBiometricEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BIOMETRIC_ENABLED, true)

    fun setBiometricEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun getAutoLockTimeout(context: Context): VaultAutoLockTimeout =
        VaultAutoLockTimeout.fromId(prefs(context).getString(KEY_AUTO_LOCK_TIMEOUT, VaultAutoLockTimeout.IMMEDIATE.id))

    fun setAutoLockTimeout(context: Context, timeout: VaultAutoLockTimeout) {
        prefs(context).edit().putString(KEY_AUTO_LOCK_TIMEOUT, timeout.id).apply()
    }

    fun isStealthCalculatorEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_STEALTH_CALC, false)

    fun setStealthCalculatorEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_STEALTH_CALC, enabled).apply()
    }

    fun isFlipToLockEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FLIP_TO_LOCK, false)

    fun setFlipToLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FLIP_TO_LOCK, enabled).apply()
    }

    fun isIntruderSelfieEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_INTRUDER_SELFIE, false)

    fun setIntruderSelfieEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_INTRUDER_SELFIE, enabled).apply()
    }

    fun setCustomDecoyPin(context: Context, decoyPin: String) {
        val hash = SecurityDefenseEngine.hashCredentialPbkdf2("DECOY::$decoyPin")
        prefs(context).edit()
            .putString(KEY_CUSTOM_DECOY_HASH, hash)
            .putInt(KEY_CUSTOM_DECOY_LEN, decoyPin.length)
            .apply()
    }

    fun hasCustomDecoyPin(context: Context): Boolean =
        !prefs(context).getString(KEY_CUSTOM_DECOY_HASH, "").isNullOrBlank()

    fun isCustomOrDefaultDecoyPin(context: Context, entered: String): Boolean {
        val customHash = prefs(context).getString(KEY_CUSTOM_DECOY_HASH, null)
        return if (!customHash.isNullOrBlank()) {
            val payload = "DECOY::$entered"
            val matched = SecurityDefenseEngine.verifyCredential(
                raw = payload,
                storedHash = customHash,
                legacySaltedSha256Input = payload,
                legacyPlainHashInput = null
            )
            if (matched && !SecurityDefenseEngine.isModernCredentialHash(customHash)) {
                setCustomDecoyPin(context, entered)
            }
            matched
        } else {
            entered == FakeVaultHelper.DECOY_PIN || entered == FakeVaultHelper.DECOY_PIN_6
        }
    }
}

/**
 * Pure Kotlin Arithmetic + Secret PIN Evaluator for Stealth Calculator Mode.
 * Normal math expressions evaluate accurately; entering a numeric credential + "=" extracts the PIN candidate.
 */
object StealthCalculatorEngine {

    fun extractPinCandidate(expression: String): String? {
        val trimmed = expression.trim()
        if (trimmed.isEmpty()) return null
        if (!trimmed.all { it.isDigit() }) return null
        return if (trimmed.length in 4..6) trimmed else null
    }

    fun evaluateExpression(rawExpr: String): String {
        val expr = rawExpr
            .replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-')
            .replace(" ", "")
        if (expr.isBlank()) return "0"
        return try {
            val result = parseAddSub(ExprCursor(expr))
            if (result.isNaN() || result.isInfinite()) {
                "Error"
            } else if (kotlin.math.abs(result - result.toLong()) < 1e-9) {
                result.toLong().toString()
            } else {
                String.format(Locale.US, "%.6f", result).trimEnd('0').trimEnd('.')
            }
        } catch (_: Throwable) {
            "Error"
        }
    }

    private class ExprCursor(val src: String) {
        var pos = 0
        fun peek(): Char? = src.getOrNull(pos)
        fun next(): Char? = src.getOrNull(pos++)
    }

    private fun parseAddSub(c: ExprCursor): Double {
        var left = parseMulDiv(c)
        while (true) {
            when (c.peek()) {
                '+' -> { c.next(); left += parseMulDiv(c) }
                '-' -> { c.next(); left -= parseMulDiv(c) }
                else -> return left
            }
        }
    }

    private fun parseMulDiv(c: ExprCursor): Double {
        var left = parseFactor(c)
        while (true) {
            when (c.peek()) {
                '*' -> { c.next(); left *= parseFactor(c) }
                '/' -> {
                    c.next()
                    val r = parseFactor(c)
                    left = if (r == 0.0) Double.NaN else left / r
                }
                '%' -> { c.next(); left /= 100.0 }
                else -> return left
            }
        }
    }

    private fun parseFactor(c: ExprCursor): Double {
        if (c.peek() == '-') {
            c.next()
            return -parseFactor(c)
        }
        val start = c.pos
        while (true) {
            val ch = c.peek() ?: break
            if (ch.isDigit() || ch == '.') c.next() else break
        }
        val numStr = c.src.substring(start, c.pos)
        if (numStr.isEmpty()) throw IllegalArgumentException("Invalid token")
        return numStr.toDouble()
    }
}

/**
 * Hardware Biometric Unlock Helper using Android Platform BiometricPrompt (API 28+).
 */
object BiometricVaultHelper {

    fun isBiometricAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bm = context.getSystemService(BiometricManager::class.java) ?: return false
                val res = bm.canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK
                )
                res == BiometricManager.BIOMETRIC_SUCCESS
            } else {
                val pm = context.packageManager
                pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) ||
                    pm.hasSystemFeature("android.hardware.biometrics.face")
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun authenticate(
        context: Context,
        title: String,
        subtitle: String,
        negativeLabel: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onError("Biometric requires Android 9+")
            return
        }
        try {
            val executor = ContextCompat.getMainExecutor(context)
            val promptBuilder = BiometricPrompt.Builder(context)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButton(negativeLabel, executor) { _, _ -> }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                promptBuilder.setConfirmationRequired(false)
            }
            val prompt = promptBuilder.build()
            val signal = CancellationSignal()
            prompt.authenticate(
                signal,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        super.onAuthenticationSucceeded(result)
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        super.onAuthenticationError(errorCode, errString)
                        if (errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED &&
                            errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                        ) {
                            onError(errString?.toString() ?: "Biometric unavailable")
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            onError(t.localizedMessage ?: "Biometric error")
        }
    }
}

/**
 * Silent CameraX Front-Camera Intruder Selfie Capture Helper.
 * Captures ONLY when `CAMERA` permission is already granted and Intruder Selfie is enabled.
 */
object IntruderSelfieHelper {

    fun hasCameraPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun captureSilentFrontPhoto(
        context: Context,
        lifecycleOwner: LifecycleOwner,
        onCaptured: (String?) -> Unit
    ) {
        if (!hasCameraPermission(context)) {
            onCaptured(null)
            return
        }
        try {
            val providerFuture = ProcessCameraProvider.getInstance(context)
            providerFuture.addListener(
                {
                    try {
                        val cameraProvider = providerFuture.get()
                        if (!cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                            onCaptured(null)
                            return@addListener
                        }
                        val imageCapture = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                            .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                            .build()
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_FRONT_CAMERA,
                            imageCapture
                        )
                        val outDir = VaultCryptoStorageEngine.getIntruderPhotosDir(context)
                        val ts = System.currentTimeMillis()
                        val tempPlainFile = File(outDir, "intruder_tmp_$ts.jpg")
                        val encryptedPhotoFile = File(outDir, "intruder_$ts.jpg.hvp")
                        val outputOptions = ImageCapture.OutputFileOptions.Builder(tempPlainFile).build()
                        imageCapture.takePicture(
                            outputOptions,
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                    runCatching { cameraProvider.unbindAll() }
                                    val finalPath = runCatching {
                                        if (tempPlainFile.exists() && tempPlainFile.length() > 0L) {
                                            tempPlainFile.inputStream().use { ins ->
                                                VaultCryptoStorageEngine.encryptStreamToFile(
                                                    context = context,
                                                    inputStream = ins,
                                                    destFile = encryptedPhotoFile,
                                                    knownSizeHint = tempPlainFile.length()
                                                )
                                            }
                                            tempPlainFile.delete()
                                            if (encryptedPhotoFile.exists()) encryptedPhotoFile.absolutePath else null
                                        } else null
                                    }.getOrElse {
                                        runCatching { tempPlainFile.delete() }
                                        null
                                    }
                                    onCaptured(finalPath)
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    runCatching { cameraProvider.unbindAll() }
                                    runCatching { tempPlainFile.delete() }
                                    onCaptured(null)
                                }
                            }
                        )
                    } catch (e: Throwable) {
                        Log.w("IntruderSelfie", "Silent capture skipped: ${e.message}")
                        onCaptured(null)
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
        } catch (_: Throwable) {
            onCaptured(null)
        }
    }
}
