package com.example.helpers

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.webkit.MimeTypeMap
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import com.example.data.model.MediaItem
import com.example.data.model.RecycledMediaItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.math.BigInteger
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class VaultMediaKind(val id: String) {
    VIDEO("video"),
    AUDIO("audio"),
    PHOTO("photo"),
    DOCUMENT("document");

    companion object {
        fun fromId(raw: String?): VaultMediaKind =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: VIDEO
    }
}

data class VaultManifestEntry(
    val id: String,
    val title: String,
    val artist: String = "Private Vault",
    val duration: Long = 0L,
    val size: Long = 0L,
    val originalPath: String,
    val originalFolderName: String = "Internal Storage",
    val vaultFolder: String = DEFAULT_VAULT_FOLDER,
    val encryptedFileName: String,
    val mediaKind: VaultMediaKind,
    val mimeType: String = "application/octet-stream",
    val resolution: String = "HD",
    val format: String = "FILE",
    val dateAdded: Long = System.currentTimeMillis(),
    val isDecoyVisible: Boolean = false
) {
    fun toMediaItem(): MediaItem {
        val kindTag = when (mediaKind) {
            VaultMediaKind.VIDEO -> "video"
            VaultMediaKind.AUDIO -> "audio"
            VaultMediaKind.PHOTO -> "photo"
            VaultMediaKind.DOCUMENT -> "doc"
        }
        return MediaItem(
            id = id,
            title = title,
            artist = if (artist.isBlank()) "Private Vault" else artist,
            duration = duration,
            size = size,
            path = "$VAULT_URI_PREFIX$id",
            isVideo = mediaKind == VaultMediaKind.VIDEO,
            folderName = vaultFolder.ifBlank { DEFAULT_VAULT_FOLDER },
            isPrivate = true,
            coverUrl = if (isDecoyVisible) "decoy_visible" else null,
            resolution = when (mediaKind) {
                VaultMediaKind.PHOTO -> "PHOTO"
                VaultMediaKind.DOCUMENT -> "DOC"
                else -> resolution
            },
            format = format,
            dateAdded = dateAdded,
            albumName = "vault:$kindTag"
        )
    }

    companion object {
        const val DEFAULT_VAULT_FOLDER = "Main Vault"
        const val VAULT_URI_PREFIX = "vault://"
    }
}

/**
 * Real AES-256-CTR Cryptographic Private Vault Engine:
 * - Stores encrypted payloads inside app-private `filesDir/.hybrid_vault/` protected with `.nomedia`.
 * - Uses seekable AES-256/CTR with a random per-file 16-byte IV so 4K/8K videos and MP3s stream and seek
 *   instantaneously via [VaultExoDataSource] and [VaultMediaDataSource] with zero plaintext files written to disk.
 * - Physically removes public device copies when hiding and restores them cleanly on unlock.
 */
object VaultCryptoStorageEngine {

    const val VAULT_URI_PREFIX = VaultManifestEntry.VAULT_URI_PREFIX
    const val DEFAULT_VAULT_FOLDER = VaultManifestEntry.DEFAULT_VAULT_FOLDER
    private const val VAULT_DIR_NAME = ".hybrid_vault"
    private const val INTRUDERS_DIR_NAME = ".vault_intruders"
    private const val MANIFEST_FILE_NAME = "vault_manifest_v2.json"
    private const val VAULT_TRASH_FILE_NAME = "vault_trash_v2.json"
    private const val VAULT_TRASH_TTL_MS = 30L * 24L * 60L * 60L * 1000L
    private const val CUSTOM_FOLDERS_FILE_NAME = "vault_folders_v2.json"
    private const val KEYSTORE_ALIAS = "HybridPlayerPrivateVaultMasterKeyV2"
    private const val PREFS_VAULT_META = "HYBRID_VAULT_PRIVATE_META_V2"
    private const val PREFS_FALLBACK_KEY = "wrapped_local_aes_key_hex"
    private const val PROGRESS_PREFIX = "vault_private_prog_"

    // Header: 8 bytes magic ("HYBVLT02") + 16 bytes IV + 8 bytes original payload length = 32 bytes
    private val MAGIC_HEADER = byteArrayOf(
        'H'.code.toByte(), 'Y'.code.toByte(), 'B'.code.toByte(), 'V'.code.toByte(),
        'L'.code.toByte(), 'T'.code.toByte(), '0'.code.toByte(), '2'.code.toByte()
    )
    const val HEADER_SIZE = 32

    private val lock = Any()
    private val secureRandom = SecureRandom()

    @Volatile
    private var cachedManifest: List<VaultManifestEntry>? = null

    fun isVaultUri(pathOrUri: String?): Boolean {
        return pathOrUri?.startsWith(VAULT_URI_PREFIX) == true
    }

    fun extractIdFromUri(pathOrUri: String): String {
        return pathOrUri.removePrefix(VAULT_URI_PREFIX).substringBefore('?').trim()
    }

    fun getVaultDir(context: Context): File {
        val dir = File(context.filesDir, VAULT_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val noMedia = File(dir, ".nomedia")
        if (!noMedia.exists()) {
            runCatching { noMedia.createNewFile() }
        }
        return dir
    }

    fun getIntruderPhotosDir(context: Context): File {
        val dir = File(getVaultDir(context), INTRUDERS_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        val noMedia = File(dir, ".nomedia")
        if (!noMedia.exists()) {
            runCatching { noMedia.createNewFile() }
        }
        return dir
    }

    private fun getOrCreateMasterKey(context: Context): SecretKey {
        // Attempt hardware/OS AndroidKeyStore first when available
        try {
            val ks = KeyStore.getInstance("AndroidKeyStore")
            ks.load(null)
            val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_CTR)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(false)
                .setKeySize(256)
                .build()
            kg.init(spec)
            return kg.generateKey()
        } catch (_: Throwable) {
            // Robolectric / devices without KeyStore provider fallback: deterministic per-install 256-bit key in private prefs
            val prefs = context.getSharedPreferences(PREFS_VAULT_META, Context.MODE_PRIVATE)
            val hex = prefs.getString(PREFS_FALLBACK_KEY, null)
            val raw = if (!hex.isNullOrBlank() && hex.length == 64) {
                hexToBytes(hex)
            } else {
                ByteArray(32).also {
                    secureRandom.nextBytes(it)
                    prefs.edit().putString(PREFS_FALLBACK_KEY, bytesToHex(it)).apply()
                }
            }
            return SecretKeySpec(raw, "AES")
        }
    }

    fun deriveMediaKind(item: MediaItem): VaultMediaKind {
        return when {
            item.albumName == "vault:photo" -> VaultMediaKind.PHOTO
            item.albumName == "vault:doc" -> VaultMediaKind.DOCUMENT
            item.isVideo -> VaultMediaKind.VIDEO
            else -> VaultMediaKind.AUDIO
        }
    }

    fun computeCounterIv(baseIv: ByteArray, blockOffset: Long): ByteArray {
        val baseInt = BigInteger(1, baseIv)
        val shifted = baseInt.add(BigInteger.valueOf(blockOffset))
        val raw = shifted.toByteArray()
        val out = ByteArray(16)
        if (raw.size >= 16) {
            System.arraycopy(raw, raw.size - 16, out, 0, 16)
        } else {
            System.arraycopy(raw, 0, out, 16 - raw.size, raw.size)
        }
        return out
    }

    /**
     * Encrypts [inputStream] into [destFile] using AES-CTR with a 32-byte header:
     * [MAGIC_HEADER (8B)] [baseIv (16B)] [payloadSize (8B)] + ciphertext.
     */
    fun encryptStreamToFile(
        context: Context,
        inputStream: InputStream,
        destFile: File,
        knownSizeHint: Long = -1L
    ): Long {
        val key = getOrCreateMasterKey(context)
        val iv = ByteArray(16).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(iv))
        }
        val tmpFile = File(destFile.parentFile, "${destFile.name}.tmp")
        var totalPlainBytes = 0L
        try {
            FileOutputStream(tmpFile).use { fos ->
                val header = ByteArray(HEADER_SIZE)
                System.arraycopy(MAGIC_HEADER, 0, header, 0, MAGIC_HEADER.size)
                System.arraycopy(iv, 0, header, 8, 16)
                val sizeForHeader = knownSizeHint.coerceAtLeast(0L)
                for (i in 0 until 8) {
                    header[24 + i] = ((sizeForHeader ushr (56 - i * 8)) and 0xFF).toByte()
                }
                fos.write(header)

                val inBuf = ByteArray(128 * 1024)
                while (true) {
                    val read = inputStream.read(inBuf)
                    if (read <= 0) break
                    val encChunk = cipher.update(inBuf, 0, read)
                    if (encChunk != null && encChunk.isNotEmpty()) {
                        fos.write(encChunk)
                    }
                    totalPlainBytes += read
                }
                val finalChunk = cipher.doFinal()
                if (finalChunk != null && finalChunk.isNotEmpty()) {
                    fos.write(finalChunk)
                }
                fos.fd.sync()
            }
            // Update actual payload size inside header
            if (totalPlainBytes != knownSizeHint) {
                RandomAccessFile(tmpFile, "rw").use { raf ->
                    raf.seek(24L)
                    for (i in 0 until 8) {
                        raf.write(((totalPlainBytes ushr (56 - i * 8)) and 0xFF).toInt())
                    }
                }
            }
            if (destFile.exists()) destFile.delete()
            if (!tmpFile.renameTo(destFile)) {
                tmpFile.copyTo(destFile, overwrite = true)
                tmpFile.delete()
            }
            return totalPlainBytes
        } catch (t: Throwable) {
            runCatching { tmpFile.delete() }
            throw t
        }
    }

    /**
     * Reads and decrypts a byte range [offset, offset + length) from an `.hvp` file in O(1) seek time.
     */
    fun readDecryptedRange(
        context: Context,
        encryptedFile: File,
        offset: Long,
        outBuffer: ByteArray,
        outOffset: Int,
        length: Int
    ): Int {
        if (!encryptedFile.exists() || length <= 0) return -1
        val key = getOrCreateMasterKey(context)
        RandomAccessFile(encryptedFile, "r").use { raf ->
            val fileLen = raf.length()
            if (fileLen < HEADER_SIZE) return -1
            val header = ByteArray(HEADER_SIZE)
            raf.readFully(header)
            for (i in MAGIC_HEADER.indices) {
                if (header[i] != MAGIC_HEADER[i]) return -1
            }
            val baseIv = ByteArray(16)
            System.arraycopy(header, 8, baseIv, 0, 16)
            val payloadSize = fileLen - HEADER_SIZE
            if (offset >= payloadSize) return -1

            val toRead = minOf(length.toLong(), payloadSize - offset).toInt()
            if (toRead <= 0) return -1

            val blockIndex = offset / 16L
            val inBlockSkip = (offset % 16L).toInt()
            val alignedDiskOffset = HEADER_SIZE + blockIndex * 16L
            raf.seek(alignedDiskOffset)

            val encNeeded = inBlockSkip + toRead
            val encBuf = ByteArray(encNeeded)
            var totalGot = 0
            while (totalGot < encNeeded) {
                val r = raf.read(encBuf, totalGot, encNeeded - totalGot)
                if (r < 0) break
                totalGot += r
            }
            if (totalGot <= inBlockSkip) return -1

            val offsetIv = computeCounterIv(baseIv, blockIndex)
            val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, IvParameterSpec(offsetIv))
            }
            val plain = cipher.doFinal(encBuf, 0, totalGot)
            val available = (plain.size - inBlockSkip).coerceAtMost(toRead)
            if (available <= 0) return -1
            System.arraycopy(plain, inBlockSkip, outBuffer, outOffset, available)
            return available
        }
    }

    fun getEncryptedPayloadSize(encryptedFile: File): Long {
        if (!encryptedFile.exists()) return 0L
        return (encryptedFile.length() - HEADER_SIZE).coerceAtLeast(0L)
    }

    fun decryptFileToBytes(context: Context, encryptedFile: File, maxBytes: Int = 32 * 1024 * 1024): ByteArray? {
        val payloadSize = getEncryptedPayloadSize(encryptedFile)
        if (payloadSize <= 0L || payloadSize > maxBytes) return null
        val out = ByteArray(payloadSize.toInt())
        var pos = 0
        while (pos < out.size) {
            val read = readDecryptedRange(context, encryptedFile, pos.toLong(), out, pos, out.size - pos)
            if (read <= 0) break
            pos += read
        }
        return if (pos > 0) out.copyOf(pos) else null
    }

    fun decryptFileToStream(context: Context, encryptedFile: File, outputStream: java.io.OutputStream): Boolean {
        if (!encryptedFile.exists() || encryptedFile.length() < HEADER_SIZE) return false
        val header = ByteArray(MAGIC_HEADER.size)
        val magicOk = runCatching {
            RandomAccessFile(encryptedFile, "r").use { raf ->
                raf.readFully(header)
                header.contentEquals(MAGIC_HEADER)
            }
        }.getOrDefault(false)
        if (!magicOk) return false
        val total = getEncryptedPayloadSize(encryptedFile)
        val chunk = ByteArray(128 * 1024)
        var offset = 0L
        while (offset < total) {
            val req = minOf(chunk.size.toLong(), total - offset).toInt()
            val got = readDecryptedRange(context, encryptedFile, offset, chunk, 0, req)
            if (got <= 0) break
            outputStream.write(chunk, 0, got)
            offset += got
        }
        outputStream.flush()
        return offset == total
    }

    /**
     * Memory-safe streaming InputStream over an encrypted `.hvp` vault payload so
     * BitmapFactory and decoders can inspect bounds and downsample directly without
     * allocating the full decrypted file into a ByteArray.
     */
    fun openDecryptedInputStream(context: Context, encryptedFile: File): InputStream {
        val appCtx = context.applicationContext
        val totalSize = getEncryptedPayloadSize(encryptedFile)
        return object : InputStream() {
            private var position = 0L
            private val chunkBuf = ByteArray(64 * 1024)
            private var bufPos = 0
            private var bufLimit = 0

            private fun fillBuffer(): Boolean {
                if (position >= totalSize) return false
                val req = minOf(chunkBuf.size.toLong(), totalSize - position).toInt()
                if (req <= 0) return false
                val read = readDecryptedRange(appCtx, encryptedFile, position, chunkBuf, 0, req)
                if (read <= 0) return false
                position += read
                bufPos = 0
                bufLimit = read
                return true
            }

            override fun read(): Int {
                if (bufPos >= bufLimit && !fillBuffer()) return -1
                return chunkBuf[bufPos++].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len <= 0) return 0
                if (bufPos >= bufLimit && !fillBuffer()) return -1
                val avail = bufLimit - bufPos
                val toCopy = minOf(len, avail)
                System.arraycopy(chunkBuf, bufPos, b, off, toCopy)
                bufPos += toCopy
                return toCopy
            }

            override fun skip(n: Long): Long {
                if (n <= 0L) return 0L
                val bufferedLeft = (bufLimit - bufPos).toLong()
                if (n <= bufferedLeft) {
                    bufPos += n.toInt()
                    return n
                }
                bufPos = 0
                bufLimit = 0
                val skippedFromFile = minOf(n - bufferedLeft, (totalSize - position).coerceAtLeast(0L))
                position += skippedFromFile
                return bufferedLeft + skippedFromFile
            }
        }
    }

    // ========================================================================
    // MANIFEST PERSISTENCE & ALBUM MANAGEMENT
    // ========================================================================

    fun getManifestEntries(context: Context): List<VaultManifestEntry> {
        cachedManifest?.let { return it }
        synchronized(lock) {
            cachedManifest?.let { return it }
            val file = File(getVaultDir(context), MANIFEST_FILE_NAME)
            val list = if (file.exists()) {
                parseManifestJson(runCatching { file.readText() }.getOrNull())
            } else {
                emptyList()
            }
            cachedManifest = list
            return list
        }
    }

    fun getVaultMediaItems(context: Context): List<MediaItem> {
        return getManifestEntries(context).map { it.toMediaItem() }
    }

    fun findEntryByIdOrUri(context: Context, idOrUri: String): VaultManifestEntry? {
        val cleanId = if (isVaultUri(idOrUri)) extractIdFromUri(idOrUri) else idOrUri
        return getManifestEntries(context).firstOrNull { it.id == cleanId }
    }

    fun resolveEncryptedFileForUri(context: Context, pathOrUri: String): File? {
        val entry = findEntryByIdOrUri(context, pathOrUri) ?: return null
        val file = File(getVaultDir(context), entry.encryptedFileName)
        return if (file.exists()) file else null
    }

    fun isVaultMediaId(context: Context, mediaId: String): Boolean {
        if (mediaId.startsWith("vp_") || mediaId.startsWith("vd_")) return true
        return getManifestEntries(context).any { it.id == mediaId }
    }

    private fun saveManifestEntries(context: Context, entries: List<VaultManifestEntry>) {
        synchronized(lock) {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(JSONObject().apply {
                    put("id", e.id)
                    put("title", e.title)
                    put("artist", e.artist)
                    put("duration", e.duration)
                    put("size", e.size)
                    put("originalPath", e.originalPath)
                    put("originalFolderName", e.originalFolderName)
                    put("vaultFolder", e.vaultFolder)
                    put("encryptedFileName", e.encryptedFileName)
                    put("mediaKind", e.mediaKind.id)
                    put("mimeType", e.mimeType)
                    put("resolution", e.resolution)
                    put("format", e.format)
                    put("dateAdded", e.dateAdded)
                    put("isDecoyVisible", e.isDecoyVisible)
                })
            }
            val file = File(getVaultDir(context), MANIFEST_FILE_NAME)
            file.writeText(arr.toString())
            cachedManifest = entries.toList()
        }
    }

    private fun entryToJson(e: VaultManifestEntry): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("title", e.title)
        put("artist", e.artist)
        put("duration", e.duration)
        put("size", e.size)
        put("originalPath", e.originalPath)
        put("originalFolderName", e.originalFolderName)
        put("vaultFolder", e.vaultFolder)
        put("encryptedFileName", e.encryptedFileName)
        put("mediaKind", e.mediaKind.id)
        put("mimeType", e.mimeType)
        put("resolution", e.resolution)
        put("format", e.format)
        put("dateAdded", e.dateAdded)
        put("isDecoyVisible", e.isDecoyVisible)
    }

    private data class VaultTrashRecord(
        val entry: VaultManifestEntry,
        val deletedAt: Long
    )

    private fun getTrashRecordsLocked(context: Context): List<VaultTrashRecord> {
        val trashFile = File(getVaultDir(context), VAULT_TRASH_FILE_NAME)
        if (!trashFile.exists()) return emptyList()
        val raw = runCatching { trashFile.readText() }.getOrNull() ?: return emptyList()
        val now = System.currentTimeMillis()
        val active = mutableListOf<VaultTrashRecord>()
        val expired = mutableListOf<VaultTrashRecord>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val deletedAt = obj.optLong("deletedAt", now)
                val entryJson = obj.optJSONObject("entry") ?: continue
                val parsed = parseManifestJson("[$entryJson]").firstOrNull() ?: continue
                val rec = VaultTrashRecord(entry = parsed, deletedAt = deletedAt)
                if (now - deletedAt <= VAULT_TRASH_TTL_MS) {
                    active.add(rec)
                } else {
                    expired.add(rec)
                }
            }
        }
        if (expired.isNotEmpty()) {
            val vaultDir = getVaultDir(context)
            expired.forEach { rec ->
                runCatching { File(vaultDir, rec.entry.encryptedFileName).delete() }
                runCatching { PermanentDeleteHelper.markItemsPermanentlyDeleted(context, listOf(rec.entry.toMediaItem())) }
            }
            saveTrashRecordsLocked(context, active)
        }
        return active
    }

    private fun saveTrashRecordsLocked(context: Context, records: List<VaultTrashRecord>) {
        val arr = JSONArray()
        records.forEach { rec ->
            arr.put(JSONObject().apply {
                put("deletedAt", rec.deletedAt)
                put("entry", entryToJson(rec.entry))
            })
        }
        File(getVaultDir(context), VAULT_TRASH_FILE_NAME).writeText(arr.toString())
    }

    private fun parseManifestJson(raw: String?): List<VaultManifestEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        val out = mutableListOf<VaultManifestEntry>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                out.add(
                    VaultManifestEntry(
                        id = obj.getString("id"),
                        title = obj.getString("title"),
                        artist = obj.optString("artist", "Private Vault"),
                        duration = obj.optLong("duration", 0L),
                        size = obj.optLong("size", 0L),
                        originalPath = obj.optString("originalPath", ""),
                        originalFolderName = obj.optString("originalFolderName", "Internal Storage"),
                        vaultFolder = obj.optString("vaultFolder", DEFAULT_VAULT_FOLDER),
                        encryptedFileName = obj.getString("encryptedFileName"),
                        mediaKind = VaultMediaKind.fromId(obj.optString("mediaKind", "video")),
                        mimeType = obj.optString("mimeType", "application/octet-stream"),
                        resolution = obj.optString("resolution", "HD"),
                        format = obj.optString("format", "FILE"),
                        dateAdded = obj.optLong("dateAdded", System.currentTimeMillis()),
                        isDecoyVisible = obj.optBoolean("isDecoyVisible", false)
                    )
                )
            }
        }
        return out
    }

    // Custom inner Vault folders (albums)
    fun getCustomVaultFolders(context: Context): List<String> {
        val file = File(getVaultDir(context), CUSTOM_FOLDERS_FILE_NAME)
        val set = linkedSetOf(DEFAULT_VAULT_FOLDER)
        if (file.exists()) {
            runCatching {
                val arr = JSONArray(file.readText())
                for (i in 0 until arr.length()) {
                    val name = arr.optString(i).trim()
                    if (name.isNotBlank()) set.add(name)
                }
            }
        }
        getManifestEntries(context).forEach { entry ->
            if (entry.vaultFolder.isNotBlank()) set.add(entry.vaultFolder)
        }
        return set.toList()
    }

    fun createVaultFolder(context: Context, folderName: String): List<String> {
        val clean = folderName.trim().take(32)
        if (clean.isBlank()) return getCustomVaultFolders(context)
        val current = getCustomVaultFolders(context).toMutableSet()
        current.add(clean)
        File(getVaultDir(context), CUSTOM_FOLDERS_FILE_NAME).writeText(JSONArray(current.toList()).toString())
        return current.toList()
    }

    fun moveEntriesToFolder(context: Context, ids: List<String>, targetFolder: String) {
        val cleanFolder = targetFolder.trim().ifBlank { DEFAULT_VAULT_FOLDER }
        createVaultFolder(context, cleanFolder)
        val idSet = ids.toSet()
        val updated = getManifestEntries(context).map { entry ->
            if (entry.id in idSet) entry.copy(vaultFolder = cleanFolder) else entry
        }
        saveManifestEntries(context, updated)
    }

    fun setDecoyVisibleForEntries(context: Context, ids: List<String>, showInDecoy: Boolean) {
        val idSet = ids.toSet()
        val updated = getManifestEntries(context).map { entry ->
            if (entry.id in idSet) entry.copy(isDecoyVisible = showInDecoy) else entry
        }
        saveManifestEntries(context, updated)
    }

    // ========================================================================
    // REAL LOCK (ENCRYPT + REMOVE ORIGINAL) & UNLOCK (DECRYPT + RESTORE)
    // ========================================================================

    data class VaultLockResult(
        val lockedEntries: List<VaultManifestEntry>,
        val itemsRequiringOsDeleteConfirmation: List<MediaItem>
    )

    /**
     * Copies [items] into the encrypted `.hybrid_vault/` sandbox and removes public copies.
     * Any MediaStore items that reject silent deletion on Android 11+ are returned in
     * [VaultLockResult.itemsRequiringOsDeleteConfirmation] so UI can fire [MediaStore.createDeleteRequest].
     */
    fun lockPublicMediaItems(
        context: Context,
        items: List<MediaItem>,
        targetVaultFolder: String = DEFAULT_VAULT_FOLDER
    ): VaultLockResult {
        if (items.isEmpty()) return VaultLockResult(emptyList(), emptyList())
        val existing = getManifestEntries(context).toMutableList()
        val existingIds = existing.map { it.id }.toMutableSet()
        val newlyLocked = mutableListOf<VaultManifestEntry>()
        val needOsDelete = mutableListOf<MediaItem>()
        val vaultDir = getVaultDir(context)
        val cleanFolder = targetVaultFolder.trim().ifBlank { DEFAULT_VAULT_FOLDER }

        for (item in items) {
            if (item.id in existingIds || isVaultUri(item.path)) continue
            val kind = deriveMediaKind(item)
            val safeFileId = item.id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val encFileName = "hv_${safeFileId}_${System.currentTimeMillis() % 100000}.hvp"
            val encFile = File(vaultDir, encFileName)

            val encryptedBytes = encryptMediaSource(context, item.path, encFile, item.size)
            if (encryptedBytes <= 0L && !encFile.exists()) {
                continue
            }
            val mimeType = guessMime(item.path, item.format, kind)
            val entry = VaultManifestEntry(
                id = item.id,
                title = item.title,
                artist = item.artist,
                duration = item.duration,
                size = encryptedBytes.takeIf { it > 0L } ?: item.size,
                originalPath = item.path,
                originalFolderName = item.folderName,
                vaultFolder = cleanFolder,
                encryptedFileName = encFileName,
                mediaKind = kind,
                mimeType = mimeType,
                resolution = item.resolution,
                format = item.format,
                dateAdded = System.currentTimeMillis(),
                isDecoyVisible = false
            )
            existing.add(0, entry)
            existingIds.add(entry.id)
            newlyLocked.add(entry)

            // Physically remove the public copy so Gallery / File Manager cannot see it
            val deletedPublic = tryDeletePublicOriginal(context, item)
            if (!deletedPublic && !item.path.startsWith("http")) {
                needOsDelete.add(item)
            }
        }

        if (newlyLocked.isNotEmpty()) {
            saveManifestEntries(context, existing)
            createVaultFolder(context, cleanFolder)
        }
        return VaultLockResult(newlyLocked, needOsDelete)
    }

    /**
     * Imports user-picked Photos (via Android Photo Picker) or Documents/PDFs (via SAF)
     * directly into AES-256-CTR Vault storage.
     */
    fun importPickedUrisToVault(
        context: Context,
        uris: List<Uri>,
        mediaKind: VaultMediaKind,
        targetVaultFolder: String = DEFAULT_VAULT_FOLDER
    ): List<VaultManifestEntry> {
        if (uris.isEmpty()) return emptyList()
        val vaultDir = getVaultDir(context)
        val existing = getManifestEntries(context).toMutableList()
        val imported = mutableListOf<VaultManifestEntry>()
        val cleanFolder = targetVaultFolder.trim().ifBlank { DEFAULT_VAULT_FOLDER }

        for (uri in uris) {
            val meta = queryUriMetadata(context, uri)
            val prefix = if (mediaKind == VaultMediaKind.PHOTO) "vp_" else "vd_"
            val id = "$prefix${System.currentTimeMillis()}_${Math.abs(uri.toString().hashCode())}"
            val encFileName = "hv_${id}.hvp"
            val encFile = File(vaultDir, encFileName)
            val copiedBytes = try {
                context.contentResolver.openInputStream(uri)?.use { ins ->
                    encryptStreamToFile(context, ins, encFile, meta.size)
                } ?: -1L
            } catch (_: Throwable) {
                -1L
            }
            if (copiedBytes <= 0L) {
                runCatching { encFile.delete() }
                continue
            }
            val ext = meta.displayName.substringAfterLast('.', "").uppercase().ifBlank {
                if (mediaKind == VaultMediaKind.PHOTO) "JPG" else "PDF"
            }
            val mime = context.contentResolver.getType(uri) ?: guessMime(meta.displayName, ext, mediaKind)
            val entry = VaultManifestEntry(
                id = id,
                title = meta.displayName.substringBeforeLast('.').ifBlank { meta.displayName },
                artist = if (mediaKind == VaultMediaKind.PHOTO) "Private Photo" else "Private Document",
                duration = 0L,
                size = copiedBytes,
                originalPath = uri.toString(),
                originalFolderName = if (mediaKind == VaultMediaKind.PHOTO) "Pictures" else "Documents",
                vaultFolder = cleanFolder,
                encryptedFileName = encFileName,
                mediaKind = mediaKind,
                mimeType = mime,
                resolution = if (mediaKind == VaultMediaKind.PHOTO) "PHOTO" else ext,
                format = ext,
                dateAdded = System.currentTimeMillis(),
                isDecoyVisible = false
            )
            existing.add(0, entry)
            imported.add(entry)
        }
        if (imported.isNotEmpty()) {
            saveManifestEntries(context, existing)
            createVaultFolder(context, cleanFolder)
        }
        return imported
    }

    /**
     * Decrypts [ids] back out to public storage (original path or MediaStore) and removes ONLY
     * successfully restored entries from the Vault manifest.
     */
    fun unlockEntriesFromVault(context: Context, ids: List<String>): Int {
        val idSet = ids.toSet()
        val entries = getManifestEntries(context)
        val targets = entries.filter { it.id in idSet }
        if (targets.isEmpty()) return 0

        val vaultDir = getVaultDir(context)
        val restoredIds = mutableSetOf<String>()
        for (entry in targets) {
            val encFile = File(vaultDir, entry.encryptedFileName)
            val restoredOk = if (encFile.exists()) {
                restoreEncryptedFileToPublic(context, encFile, entry)
            } else {
                true
            }
            if (restoredOk) {
                runCatching { encFile.delete() }
                clearPrivateProgress(context, entry.id)
                restoredIds.add(entry.id)
            }
        }
        if (restoredIds.isNotEmpty()) {
            saveManifestEntries(context, entries.filterNot { it.id in restoredIds })
            com.example.data.scanner.DeepMediaScanner.invalidateMemoryCache()
        }
        return restoredIds.size
    }

    /**
     * Moves Vault items into the PIN-protected 30-day Encrypted Vault Recycle Bin.
     * Keeps every `.hvp` payload AES-256 encrypted inside `filesDir/.hybrid_vault/`
     * so confidential files NEVER decrypt to plaintext or leak into unauthenticated Recycle Bin.
     */
    fun moveVaultEntriesToRecycleBin(context: Context, ids: List<String>): Int {
        val idSet = ids.toSet()
        synchronized(lock) {
            val entries = getManifestEntries(context)
            val targets = entries.filter { it.id in idSet }
            if (targets.isEmpty()) return 0

            val now = System.currentTimeMillis()
            val currentTrash = getTrashRecordsLocked(context).toMutableList()
            for (entry in targets) {
                if (currentTrash.none { it.entry.id == entry.id }) {
                    currentTrash.add(0, VaultTrashRecord(entry = entry, deletedAt = now))
                }
                clearPrivateProgress(context, entry.id)
            }
            saveTrashRecordsLocked(context, currentTrash)
            saveManifestEntries(context, entries.filterNot { it.id in idSet })
            return targets.size
        }
    }

    fun getVaultTrashItems(context: Context): List<RecycledMediaItem> {
        synchronized(lock) {
            return getTrashRecordsLocked(context).map { rec ->
                RecycledMediaItem(mediaItem = rec.entry.toMediaItem(), deletedAt = rec.deletedAt)
            }
        }
    }

    fun restoreVaultTrashEntries(context: Context, ids: List<String>): Int {
        val idSet = ids.toSet()
        if (idSet.isEmpty()) return 0
        synchronized(lock) {
            val trash = getTrashRecordsLocked(context)
            val toRestore = trash.filter { it.entry.id in idSet }
            if (toRestore.isEmpty()) return 0
            val currentManifest = getManifestEntries(context).toMutableList()
            toRestore.forEach { rec ->
                if (currentManifest.none { it.id == rec.entry.id }) {
                    currentManifest.add(0, rec.entry)
                }
            }
            saveManifestEntries(context, currentManifest)
            saveTrashRecordsLocked(context, trash.filterNot { it.entry.id in idSet })
            return toRestore.size
        }
    }

    fun deleteVaultTrashEntriesPermanently(context: Context, ids: List<String>): Int {
        val idSet = ids.toSet()
        if (idSet.isEmpty()) return 0
        synchronized(lock) {
            val trash = getTrashRecordsLocked(context)
            val targets = trash.filter { it.entry.id in idSet }
            if (targets.isEmpty()) return 0
            val vaultDir = getVaultDir(context)
            for (rec in targets) {
                val encFile = File(vaultDir, rec.entry.encryptedFileName)
                if (encFile.exists()) {
                    runCatching { encFile.delete() }
                }
                clearPrivateProgress(context, rec.entry.id)
                runCatching {
                    PermanentDeleteHelper.markItemsPermanentlyDeleted(context, listOf(rec.entry.toMediaItem()))
                }
            }
            saveTrashRecordsLocked(context, trash.filterNot { it.entry.id in idSet })
            return targets.size
        }
    }

    /**
     * Permanently shreds & deletes both encrypted `.hvp` vault payload and any leftover public copy.
     */
    fun deleteVaultEntriesPermanently(context: Context, ids: List<String>): Int {
        val idSet = ids.toSet()
        val entries = getManifestEntries(context)
        val targets = entries.filter { it.id in idSet }
        if (targets.isEmpty()) return 0

        val vaultDir = getVaultDir(context)
        for (entry in targets) {
            val encFile = File(vaultDir, entry.encryptedFileName)
            if (encFile.exists()) {
                runCatching { encFile.delete() }
            }
            clearPrivateProgress(context, entry.id)
            runCatching {
                PermanentDeleteHelper.markItemsPermanentlyDeleted(context, listOf(entry.toMediaItem()))
            }
        }
        saveManifestEntries(context, entries.filterNot { it.id in idSet })
        return targets.size
    }

    // ========================================================================
    // ZERO-TRACE PRIVATE PROGRESS & THUMBNAIL DECODING
    // ========================================================================

    fun savePrivateProgress(context: Context, mediaId: String, positionMs: Long) {
        context.getSharedPreferences(PREFS_VAULT_META, Context.MODE_PRIVATE)
            .edit()
            .putLong("$PROGRESS_PREFIX$mediaId", positionMs.coerceAtLeast(0L))
            .apply()
    }

    fun getPrivateProgress(context: Context, mediaId: String): Long {
        return context.getSharedPreferences(PREFS_VAULT_META, Context.MODE_PRIVATE)
            .getLong("$PROGRESS_PREFIX$mediaId", 0L)
    }

    fun clearPrivateProgress(context: Context, mediaId: String) {
        context.getSharedPreferences(PREFS_VAULT_META, Context.MODE_PRIVATE)
            .edit()
            .remove("$PROGRESS_PREFIX$mediaId")
            .apply()
    }

    fun decodeVaultThumbnail(
        context: Context,
        vaultUri: String,
        targetPx: Int,
        isVideo: Boolean
    ): Bitmap? {
        val entry = findEntryByIdOrUri(context, vaultUri) ?: return null
        val encFile = File(getVaultDir(context), entry.encryptedFileName)
        if (!encFile.exists()) return null

        if (entry.mediaKind == VaultMediaKind.PHOTO) {
            val bytes = decryptFileToBytes(context, encFile, maxBytes = 20 * 1024 * 1024) ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > targetPx * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }

        if (entry.mediaKind == VaultMediaKind.DOCUMENT) {
            return null
        }

        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(VaultMediaDataSource(context, encFile))
            val embedded = retriever.embeddedPicture
            if (embedded != null && embedded.isNotEmpty()) {
                val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                BitmapFactory.decodeByteArray(embedded, 0, embedded.size, opts)
            } else if (isVideo) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    val frameDim = (targetPx * 2).coerceAtMost(256)
                    retriever.getScaledFrameAtTime(
                        1_000_000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        frameDim,
                        frameDim
                    ) ?: retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } else {
                    retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
            } else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    // ========================================================================
    // MEDIA3 DATASOURCE FACTORY + STREAMING ADAPTERS
    // ========================================================================

    @OptIn(UnstableApi::class)
    fun createDataSourceFactory(
        context: Context,
        upstreamFactory: DataSource.Factory
    ): DataSource.Factory {
        return DataSource.Factory {
            VaultRoutingDataSource(
                context = context.applicationContext,
                fallback = upstreamFactory.createDataSource()
            )
        }
    }

    @OptIn(UnstableApi::class)
    fun createDefaultDataSourceFactory(context: Context): DataSource.Factory {
        val defaultUpstream = DefaultDataSource.Factory(context)
        return createDataSourceFactory(context, defaultUpstream)
    }

    // ========================================================================
    // INTERNAL HELPERS
    // ========================================================================

    private fun encryptMediaSource(
        context: Context,
        sourcePath: String,
        destFile: File,
        sizeHint: Long
    ): Long {
        return try {
            if (sourcePath.startsWith("content://")) {
                context.contentResolver.openInputStream(Uri.parse(sourcePath))?.use { ins ->
                    encryptStreamToFile(context, ins, destFile, sizeHint)
                } ?: -1L
            } else {
                val src = File(sourcePath)
                if (!src.exists()) return -1L
                FileInputStream(src).use { fis ->
                    encryptStreamToFile(context, fis, destFile, src.length())
                }
            }
        } catch (_: Throwable) {
            runCatching { destFile.delete() }
            -1L
        }
    }

    private fun tryDeletePublicOriginal(context: Context, item: MediaItem): Boolean {
        var deleted = false
        try {
            if (!item.path.startsWith("http") && !item.path.startsWith("content://")) {
                val file = File(item.path)
                if (!file.exists() || file.delete()) {
                    deleted = true
                }
            }
        } catch (_: Exception) {
        }
        try {
            val msUri = PermanentDeleteHelper.resolveMediaStoreUri(context, item)
            if (msUri != null) {
                val rows = context.contentResolver.delete(msUri, null, null)
                if (rows > 0) deleted = true
            }
        } catch (_: SecurityException) {
            return false
        } catch (_: Exception) {
        }
        return deleted
    }

    @SuppressLint("InlinedApi")
    private fun restoreEncryptedFileToPublic(
        context: Context,
        encFile: File,
        entry: VaultManifestEntry
    ): Boolean {
        val orig = entry.originalPath
        // 1. Try restoring directly to original filesystem path if writable
        if (orig.isNotBlank() && !orig.startsWith("content://") && !orig.startsWith("http")) {
            val dst = File(orig)
            val parent = dst.parentFile
            if (parent != null && (parent.exists() || parent.mkdirs())) {
                val ok = runCatching {
                    FileOutputStream(dst).use { fos -> decryptFileToStream(context, encFile, fos) }
                }.getOrDefault(false)
                if (ok && dst.exists()) {
                    android.media.MediaScannerConnection.scanFile(
                        context,
                        arrayOf(dst.absolutePath),
                        arrayOf(entry.mimeType),
                        null
                    )
                    return true
                }
            }
        }

        // 2. Scoped Storage MediaStore Insert fallback (Android 10–17)
        val ext = entry.format.lowercase().ifBlank {
            when (entry.mediaKind) {
                VaultMediaKind.VIDEO -> "mp4"
                VaultMediaKind.AUDIO -> "mp3"
                VaultMediaKind.PHOTO -> "jpg"
                VaultMediaKind.DOCUMENT -> "pdf"
            }
        }
        val cleanName = "${entry.title.replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(50)}.$ext"
        val collectionUri: Uri
        val relativeDir: String
        when (entry.mediaKind) {
            VaultMediaKind.VIDEO -> {
                collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                relativeDir = "${Environment.DIRECTORY_MOVIES}/HybridRestored"
            }
            VaultMediaKind.AUDIO -> {
                collectionUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                relativeDir = "${Environment.DIRECTORY_MUSIC}/HybridRestored"
            }
            VaultMediaKind.PHOTO -> {
                collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                relativeDir = "${Environment.DIRECTORY_PICTURES}/HybridRestored"
            }
            VaultMediaKind.DOCUMENT -> {
                collectionUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Files.getContentUri("external")
                }
                relativeDir = "${Environment.DIRECTORY_DOWNLOADS}/HybridRestored"
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
                put(MediaStore.MediaColumns.MIME_TYPE, entry.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val inserted = runCatching { context.contentResolver.insert(collectionUri, values) }.getOrNull()
            if (inserted != null) {
                val written = runCatching {
                    context.contentResolver.openOutputStream(inserted)?.use { os ->
                        decryptFileToStream(context, encFile, os)
                    } ?: false
                }.getOrDefault(false)
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                runCatching { context.contentResolver.update(inserted, doneValues, null, null) }
                if (written) return true
            }
        }

        // 3. Final fallback to app external folder
        val extFallbackDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val outFile = File(extFallbackDir, cleanName)
        return runCatching {
            FileOutputStream(outFile).use { fos -> decryptFileToStream(context, encFile, fos) }
        }.getOrDefault(false)
    }

    private data class UriMeta(val displayName: String, val size: Long)

    private fun queryUriMetadata(context: Context, uri: Uri): UriMeta {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "VaultFile_${System.currentTimeMillis()}"
        var size = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nIdx >= 0) c.getString(nIdx)?.let { name = it }
                    if (sIdx >= 0) size = c.getLong(sIdx).coerceAtLeast(0L)
                }
            }
        }
        return UriMeta(name, size)
    }

    private fun guessMime(path: String, format: String, kind: VaultMediaKind): String {
        val ext = path.substringAfterLast('.', format).lowercase()
        val detected = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        if (!detected.isNullOrBlank()) return detected
        return when (kind) {
            VaultMediaKind.VIDEO -> "video/*"
            VaultMediaKind.AUDIO -> "audio/*"
            VaultMediaKind.PHOTO -> "image/*"
            VaultMediaKind.DOCUMENT -> if (ext == "pdf") "application/pdf" else "application/octet-stream"
        }
    }

    private fun bytesToHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun hexToBytes(hex: String): ByteArray {
        val len = hex.length / 2
        val out = ByteArray(len)
        for (i in 0 until len) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}

/**
 * Seekable Media3 DataSource that handles both `vault://<id>` encrypted payloads (decrypting on-the-fly)
 * and standard `file://` / `content://` / `http://` URIs via [fallback].
 */
@OptIn(UnstableApi::class)
class VaultRoutingDataSource(
    private val context: Context,
    private val fallback: DataSource
) : BaseDataSource(/* isNetwork = */ false) {

    private var activeUri: Uri? = null
    private var vaultFile: File? = null
    private var bytesRemaining: Long = 0L
    private var readPosition: Long = 0L
    private var openedVault = false
    private var openedFallback = false

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        activeUri = uri
        if (uri.scheme.equals("vault", ignoreCase = true)) {
            val file = VaultCryptoStorageEngine.resolveEncryptedFileForUri(context, uri.toString())
                ?: throw EOFException("Encrypted vault file not found for $uri")
            val totalPayload = VaultCryptoStorageEngine.getEncryptedPayloadSize(file)
            if (dataSpec.position > totalPayload) {
                throw EOFException("Position ${dataSpec.position} beyond payload size $totalPayload")
            }
            transferInitializing(dataSpec)
            vaultFile = file
            readPosition = dataSpec.position
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                minOf(dataSpec.length, totalPayload - dataSpec.position)
            } else {
                totalPayload - dataSpec.position
            }
            openedVault = true
            transferStarted(dataSpec)
            return bytesRemaining
        } else {
            openedFallback = true
            return fallback.open(dataSpec)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (openedFallback) {
            return fallback.read(buffer, offset, length)
        }
        if (length == 0) return 0
        if (bytesRemaining <= 0L) return C.RESULT_END_OF_INPUT
        val file = vaultFile ?: return C.RESULT_END_OF_INPUT
        val req = minOf(length.toLong(), bytesRemaining).toInt()
        val got = VaultCryptoStorageEngine.readDecryptedRange(context, file, readPosition, buffer, offset, req)
        if (got <= 0) return C.RESULT_END_OF_INPUT
        readPosition += got
        bytesRemaining -= got
        bytesTransferred(got)
        return got
    }

    override fun getUri(): Uri? {
        return if (openedFallback) fallback.uri else activeUri
    }

    override fun getResponseHeaders(): MutableMap<String, MutableList<String>> {
        return if (openedFallback) fallback.responseHeaders else mutableMapOf()
    }

    override fun close() {
        activeUri = null
        if (openedFallback) {
            openedFallback = false
            fallback.close()
        }
        if (openedVault) {
            openedVault = false
            vaultFile = null
            transferEnded()
        }
    }
}

/**
 * Android API 23+ MediaDataSource so [MediaMetadataRetriever] and [android.media.MediaPlayer]
 * can decode encrypted `.hvp` vault media without writing any decrypted file to disk.
 */
class VaultMediaDataSource(
    private val context: Context,
    private val encryptedFile: File
) : MediaDataSource() {
    private val totalSize = VaultCryptoStorageEngine.getEncryptedPayloadSize(encryptedFile)

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= totalSize) return -1
        val req = minOf(size.toLong(), totalSize - position).toInt()
        if (req <= 0) return 0
        return VaultCryptoStorageEngine.readDecryptedRange(context, encryptedFile, position, buffer, offset, req)
    }

    override fun getSize(): Long = totalSize

    override fun close() {}
}
