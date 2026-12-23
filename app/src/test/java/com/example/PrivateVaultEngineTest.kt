package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.helpers.StealthCalculatorEngine
import com.example.helpers.VaultAutoLockTimeout
import com.example.helpers.VaultCryptoStorageEngine
import com.example.helpers.VaultLockType
import com.example.helpers.VaultSecurityPrefs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PrivateVaultEngineTest {

    @Test
    fun `AES-256-CTR vault encrypts, supports random seek range reads, and decrypts back identically`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val originalBytes = ByteArray(100_000) { idx -> ((idx * 31 + 7) % 251).toByte() }
        val encDir = VaultCryptoStorageEngine.getVaultDir(context)
        val encFile = File(encDir, "test_seek_payload.hvp")

        val writtenPlainSize = VaultCryptoStorageEngine.encryptStreamToFile(
            context = context,
            inputStream = ByteArrayInputStream(originalBytes),
            destFile = encFile,
            knownSizeHint = originalBytes.size.toLong()
        )
        assertEquals(originalBytes.size.toLong(), writtenPlainSize)
        assertTrue(encFile.exists())
        assertEquals(originalBytes.size.toLong(), VaultCryptoStorageEngine.getEncryptedPayloadSize(encFile))
        assertTrue(File(encDir, ".nomedia").exists())

        // Verify unaligned random offset seek read (offset not a multiple of 16)
        val seekOffset = 33_333
        val seekLen = 4096
        val slice = ByteArray(seekLen)
        val got = VaultCryptoStorageEngine.readDecryptedRange(
            context = context,
            encryptedFile = encFile,
            offset = seekOffset.toLong(),
            outBuffer = slice,
            outOffset = 0,
            length = seekLen
        )
        assertEquals(seekLen, got)
        assertArrayEquals(
            originalBytes.copyOfRange(seekOffset, seekOffset + seekLen),
            slice
        )

        // Verify full decryption stream roundtrip
        val restoredOut = ByteArrayOutputStream()
        assertTrue(VaultCryptoStorageEngine.decryptFileToStream(context, encFile, restoredOut))
        assertArrayEquals(originalBytes, restoredOut.toByteArray())
        encFile.delete()
    }

    @Test
    fun `private playback progress and vault folders isolate state from public library`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mediaId = "vault_test_item_901"

        VaultCryptoStorageEngine.savePrivateProgress(context, mediaId, 42_500L)
        assertEquals(42_500L, VaultCryptoStorageEngine.getPrivateProgress(context, mediaId))
        VaultCryptoStorageEngine.clearPrivateProgress(context, mediaId)
        assertEquals(0L, VaultCryptoStorageEngine.getPrivateProgress(context, mediaId))

        val folders = VaultCryptoStorageEngine.createVaultFolder(context, "Secret Docs")
        assertTrue("Default folder should remain", VaultCryptoStorageEngine.DEFAULT_VAULT_FOLDER in folders)
        assertTrue("New folder should persist", "Secret Docs" in folders)
    }

    @Test
    fun `stealth calculator evaluates math accurately and isolates 4-to-6 digit PIN candidates`() {
        assertEquals("110", StealthCalculatorEngine.evaluateExpression("25×4+10"))
        assertEquals("2.4", StealthCalculatorEngine.evaluateExpression("12÷5"))
        assertEquals("Error", StealthCalculatorEngine.evaluateExpression("9÷0"))
        assertEquals("15", StealthCalculatorEngine.evaluateExpression("20-5"))

        assertEquals("4829", StealthCalculatorEngine.extractPinCandidate("4829"))
        assertEquals("482913", StealthCalculatorEngine.extractPinCandidate("482913"))
        assertNull(StealthCalculatorEngine.extractPinCandidate("12+34"))
        assertNull(StealthCalculatorEngine.extractPinCandidate("123"))
        assertNull(StealthCalculatorEngine.extractPinCandidate("1234567"))
    }

    @Test
    fun `vault security prefs persist pattern hash, custom decoy pin, lock type, and auto-lock timeout`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val samplePattern = listOf(0, 1, 2, 4, 6)
        VaultSecurityPrefs.savePattern(context, samplePattern)
        assertTrue(VaultSecurityPrefs.hasPatternConfigured(context))
        assertTrue(VaultSecurityPrefs.verifyPattern(context, samplePattern))
        assertFalse(VaultSecurityPrefs.verifyPattern(context, listOf(0, 4, 8, 7)))

        VaultSecurityPrefs.setCustomDecoyPin(context, "592411")
        assertTrue(VaultSecurityPrefs.hasCustomDecoyPin(context))
        assertTrue(VaultSecurityPrefs.isCustomOrDefaultDecoyPin(context, "592411"))
        assertFalse(VaultSecurityPrefs.isCustomOrDefaultDecoyPin(context, "0000"))

        VaultSecurityPrefs.setLockType(context, VaultLockType.PATTERN)
        assertEquals(VaultLockType.PATTERN, VaultSecurityPrefs.getLockType(context))

        VaultSecurityPrefs.setAutoLockTimeout(context, VaultAutoLockTimeout.MIN_1)
        assertEquals(VaultAutoLockTimeout.MIN_1, VaultSecurityPrefs.getAutoLockTimeout(context))
        assertNotNull(VaultCryptoStorageEngine.getIntruderPhotosDir(context))
    }
}
