package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MediaItem
import com.example.helpers.HybridCleanerHubHelper
import com.example.helpers.PermanentDeleteHelper
import com.example.helpers.SecurityDefenseEngine
import com.example.helpers.VaultCryptoStorageEngine
import com.example.helpers.VaultSecurityPrefs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuditFixesVerificationTest {

    @Test
    fun `pbkdf2 credential hashing verifies cleanly, uses unique salts, and stays compatible with legacy hashes`() {
        val hashA = SecurityDefenseEngine.hashCredentialPbkdf2("741852")
        val hashB = SecurityDefenseEngine.hashCredentialPbkdf2("741852")

        assertTrue(SecurityDefenseEngine.isModernCredentialHash(hashA))
        assertTrue(SecurityDefenseEngine.isModernCredentialHash(hashB))
        assertNotEquals("Each credential hash must use a random salt", hashA, hashB)
        assertTrue(SecurityDefenseEngine.verifyCredential("741852", hashA))
        assertTrue(SecurityDefenseEngine.verifyCredential("741852", hashB))
        assertFalse(SecurityDefenseEngine.verifyCredential("741853", hashA))

        // Legacy salted SHA-256 hash verification
        val legacySha = SecurityDefenseEngine.hashPinSha256("2580")
        assertFalse(SecurityDefenseEngine.isModernCredentialHash(legacySha))
        assertTrue(SecurityDefenseEngine.verifyCredential("2580", legacySha))
        assertFalse(SecurityDefenseEngine.verifyCredential("0000", legacySha))

        // Legacy String.hashCode() verification
        val legacyPlain = "my answer".hashCode().toString()
        assertFalse(SecurityDefenseEngine.isModernCredentialHash(legacyPlain))
        assertTrue(SecurityDefenseEngine.verifyCredential("my answer", legacyPlain))
    }

    @Test
    fun `vault openDecryptedInputStream streams exact bytes and failed unlocks preserve manifest entry`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val payload = ByteArray(160_000) { idx -> ((idx * 17 + 3) % 253).toByte() }
        val vaultDir = VaultCryptoStorageEngine.getVaultDir(context)
        val encFile = File(vaultDir, "stream_verify_01.hvp")

        VaultCryptoStorageEngine.encryptStreamToFile(
            context = context,
            inputStream = ByteArrayInputStream(payload),
            destFile = encFile,
            knownSizeHint = payload.size.toLong()
        )
        assertTrue(encFile.exists())

        val streamedOut = VaultCryptoStorageEngine.openDecryptedInputStream(context, encFile).use { input ->
            input?.readBytes() ?: ByteArray(0)
        }
        assertArrayEquals(payload, streamedOut)

        // Lock real temp file via public API, simulate corrupt/unreadable .hvp so unlock fails -> manifest stays intact!
        val srcFile = File(context.cacheDir, "vault_lock_test_clip.mp4").apply {
            writeBytes(payload.copyOfRange(0, 4096))
        }
        val mediaItem = MediaItem(
            id = "lock_test_clip_99",
            title = "SecretClip",
            artist = "Test",
            path = srcFile.absolutePath,
            duration = 5000L,
            size = srcFile.length(),
            isVideo = true
        )
        val lockResult = VaultCryptoStorageEngine.lockPublicMediaItems(context, listOf(mediaItem))
        assertEquals(1, lockResult.lockedEntries.size)
        val lockedEntry = lockResult.lockedEntries.first()
        val lockedEncFile = File(vaultDir, lockedEntry.encryptedFileName)
        val validEncryptedBackup = lockedEncFile.readBytes()

        // Corrupt header so decryption/restore returns false -> unlockEntriesFromVault must keep manifest entry safe
        lockedEncFile.writeBytes(byteArrayOf(0x01, 0x02, 0x03))
        val failedUnlockCount = VaultCryptoStorageEngine.unlockEntriesFromVault(
            context = context,
            ids = listOf(lockedEntry.id)
        )
        assertEquals(0, failedUnlockCount)
        assertTrue(
            "Manifest entry must remain in vault when file unlock fails",
            VaultCryptoStorageEngine.getManifestEntries(context).any { it.id == lockedEntry.id }
        )

        // Restore valid encrypted bytes -> unlock succeeds cleanly and removes entry
        lockedEncFile.writeBytes(validEncryptedBackup)
        val successUnlockCount = VaultCryptoStorageEngine.unlockEntriesFromVault(
            context = context,
            ids = listOf(lockedEntry.id)
        )
        assertEquals(1, successUnlockCount)
        assertFalse(
            VaultCryptoStorageEngine.getManifestEntries(context).any { it.id == lockedEntry.id }
        )

        encFile.delete()
        srcFile.delete()
    }

    @Test
    fun `permanentDeleteHelper never wipes private recycled items during public recycle operations`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val privateItem = MediaItem(
            id = "priv_vid_101",
            title = "PrivateNote.mp4",
            artist = "Vault",
            path = "/vault/PrivateNote.mp4",
            duration = 12_000L,
            size = 4096L,
            isVideo = true,
            isPrivate = true
        )
        val publicItem = MediaItem(
            id = "pub_vid_202",
            title = "PublicClip.mp4",
            artist = "Camera",
            path = "/storage/PublicClip.mp4",
            duration = 10_000L,
            size = 2048L,
            isVideo = true,
            isPrivate = false
        )

        PermanentDeleteHelper.moveBatchToRecycleBin(context, listOf(privateItem, publicItem))

        val publicOnly = PermanentDeleteHelper.getRecycledItems(context, includePrivate = false)
        assertTrue(publicOnly.any { it.mediaItem.id == publicItem.id })
        assertFalse(publicOnly.any { it.mediaItem.id == privateItem.id })

        // Marking public item permanently deleted must preserve private recycled item
        PermanentDeleteHelper.markItemsPermanentlyDeleted(context, listOf(publicItem))
        val afterPublicDelete = PermanentDeleteHelper.getRecycledItems(context, includePrivate = true)
        assertTrue(afterPublicDelete.any { it.mediaItem.id == privateItem.id })

        // Clean up
        PermanentDeleteHelper.restoreFromRecycleBin(context, privateItem.id)
    }

    @Test
    fun `hybridCleanerHub preserves active vault temp viewers and recent cache files`() {
        val now = 10_000_000L
        val activePdfTemp = File("/tmp/.vault_pdf_view_1234.pdf")
        assertTrue(HybridCleanerHubHelper.shouldPreserveTempCacheFile(activePdfTemp, now))

        val recentFile = object : File("/tmp/glide_recent.bin") {
            override fun lastModified(): Long = now - 60_000L
        }
        assertTrue(HybridCleanerHubHelper.shouldPreserveTempCacheFile(recentFile, now))

        val staleCacheFile = object : File("/tmp/old_thumb_cache.jpg") {
            override fun lastModified(): Long = now - (15L * 60L * 1000L)
        }
        assertFalse(HybridCleanerHubHelper.shouldPreserveTempCacheFile(staleCacheFile, now))
    }

    @Test
    fun `app branding string and decoy pin security checks pass strictly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Hybrid Player", context.getString(R.string.app_name))

        VaultSecurityPrefs.setCustomDecoyPin(context, "8520")
        assertTrue(VaultSecurityPrefs.isCustomOrDefaultDecoyPin(context, "8520"))
        assertFalse(VaultSecurityPrefs.isCustomOrDefaultDecoyPin(context, "9999"))
    }
}
