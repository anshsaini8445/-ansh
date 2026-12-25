package com.example.data.repository

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.provider.MediaStore
import com.example.data.database.AppDatabase
import com.example.data.database.MediaDao
import com.example.data.database.MediaFileDao
import com.example.data.database.UserMediaDao
import com.example.data.model.MediaFile
import com.example.data.model.MediaItem
import com.example.data.model.UserMediaEntity
import com.example.data.scanner.DeepMediaScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

class MediaRepository(
    private val context: Context,
    private val mediaDao: MediaDao,
    val userMediaDao: UserMediaDao = AppDatabase.getDatabase(context).userMediaDao(),
    val mediaFileDao: MediaFileDao = AppDatabase.getDatabase(context).mediaFileDao()
) {
    // Instant (<1ms) cold-start snapshot from DeepMediaScanner (100% real device files only)
    fun getInstantMedia(isVideo: Boolean): List<MediaItem> {
        return DeepMediaScanner.getInstantSnapshot(context, isVideo)
    }

    // Full background scan combining MediaStore, Direct Folder Scanner, and User Picked URIs
    suspend fun getAvailableMedia(isVideo: Boolean): List<MediaItem> {
        return DeepMediaScanner.scanAndSyncMedia(context, isVideo)
    }

    // --- Favorites ---
    fun getFavoritesFlow(allMediaList: List<MediaItem>): Flow<List<MediaItem>> {
        return mediaDao.getFavorites().map { favEntities ->
            val favIds = favEntities.map { it.mediaId }.toSet()
            allMediaList.filter { it.id in favIds }
        }
    }

    suspend fun addFavorite(mediaId: String, isVideo: Boolean) {
        mediaDao.addFavorite(com.example.data.model.FavoriteEntity(mediaId, isVideo))
    }

    suspend fun removeFavorite(mediaId: String) {
        mediaDao.removeFavorite(mediaId)
    }

    suspend fun isFavorite(mediaId: String): Boolean {
        return try {
            mediaDao.isFavorite(mediaId)
        } catch (_: Throwable) {
            false
        }
    }

    // --- History & Resume Playback ---
    fun getHistoryFlow(allMediaList: List<MediaItem>): Flow<List<Pair<MediaItem, Long>>> {
        return mediaDao.getHistory().map { historyEntities ->
            val mediaById = allMediaList.associateBy { it.id }
            // Preserve exact lastPlayedAt DESC order from SQLite so newest watched video is always FIRST (index 0)
            historyEntities.mapNotNull { entity ->
                val item = mediaById[entity.mediaId] ?: return@mapNotNull null
                item to entity.lastPositionMs
            }
        }
    }

    suspend fun saveProgress(mediaId: String, positionMs: Long) {
        try {
            mediaDao.saveProgress(com.example.data.model.HistoryEntity(mediaId, positionMs))
        } catch (_: Throwable) {
        }
    }

    suspend fun getProgress(mediaId: String): Long {
        return try {
            mediaDao.getProgress(mediaId) ?: 0L
        } catch (_: Throwable) {
            0L
        }
    }

    suspend fun deleteHistoryItem(mediaId: String) {
        mediaDao.deleteHistoryItem(mediaId)
    }

    suspend fun clearHistory() {
        mediaDao.clearHistory()
    }

    // --- Private Vault (Safe Folder) & UserMedia / MediaFile Database Sync ---
    val publicUserMediaFlow: Flow<List<UserMediaEntity>> = userMediaDao.getPublicMedia()
    val privateUserMediaFlow: Flow<List<UserMediaEntity>> = userMediaDao.getPrivateMedia()
    val allMediaFilesFlow: Flow<List<MediaFile>> = mediaFileDao.getAllMediaFiles()
    val privateMediaFilesFlow: Flow<List<MediaFile>> = mediaFileDao.getPrivateMediaFiles()

    suspend fun syncMediaLibrary(items: List<MediaItem>) = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext
        try {
            val uniqueItems = items
                .filter { it.id.isNotBlank() && it.path.isNotBlank() }
                .distinctBy { it.path }
                .distinctBy { it.id }
            val privateIds = buildSet {
                runCatching { userMediaDao.getPrivateMediaList().forEach { add(it.id) } }
                runCatching { mediaDao.getPrivateItemIdsList().forEach { add(it) } }
            }
            val entities = ArrayList<UserMediaEntity>(uniqueItems.size)
            val mediaFiles = ArrayList<MediaFile>(uniqueItems.size)
            for (item in uniqueItems) {
                val isPriv = item.isPrivate || item.id in privateIds
                entities.add(UserMediaEntity.fromMediaItem(item, isPrivate = isPriv))
                mediaFiles.add(MediaFile.fromMediaItem(item, isPrivate = isPriv))
            }
            userMediaDao.insertAll(entities)
            mediaFileDao.insertAll(mediaFiles)
        } catch (_: Throwable) {
        }
    }

    fun getPrivateIdsFlow(): Flow<Set<String>> {
        return kotlinx.coroutines.flow.combine(
            mediaDao.getPrivateItems(),
            userMediaDao.getPrivateMedia(),
            mediaFileDao.getPrivateMediaFiles()
        ) { vaultEntities, userPriv, filePriv ->
            buildSet {
                vaultEntities.forEach { add(it.mediaId) }
                userPriv.forEach { add(it.id) }
                filePriv.forEach { add(it.id) }
            }
        }
    }

    suspend fun getPrivateIdsSnapshot(): Set<String> = withContext(Dispatchers.IO) {
        buildSet {
            runCatching { mediaDao.getPrivateItemIdsList().forEach { add(it) } }
            runCatching { userMediaDao.getPrivateMediaList().forEach { add(it.id) } }
            runCatching { mediaFileDao.getPrivateMediaIdsList().forEach { add(it) } }
        }
    }

    fun getPrivateMediaFlow(allMediaList: List<MediaItem>): Flow<List<MediaItem>> {
        return getPrivateIdsFlow().map { vaultIds ->
            allMediaList.filter { it.id in vaultIds }
        }
    }

    suspend fun encryptToVault(mediaId: String) {
        encryptBatchToVault(listOf(mediaId))
    }

    suspend fun encryptBatchToVault(mediaIds: List<String>) = withContext(Dispatchers.IO) {
        val clean = mediaIds.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return@withContext
        clean.chunked(400).forEach { chunk ->
            mediaDao.encryptBatchToVault(chunk.map { com.example.data.model.PrivateItemEntity(it) })
            userMediaDao.setPrivateStatusBatch(chunk, true)
            mediaFileDao.setPrivateStatusBatch(chunk, true)
        }
    }

    suspend fun decryptFromVault(mediaId: String) {
        decryptBatchFromVault(listOf(mediaId))
    }

    suspend fun decryptBatchFromVault(mediaIds: List<String>) = withContext(Dispatchers.IO) {
        val clean = mediaIds.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return@withContext
        clean.chunked(400).forEach { chunk ->
            mediaDao.decryptBatchFromVault(chunk)
            userMediaDao.setPrivateStatusBatch(chunk, false)
            mediaFileDao.setPrivateStatusBatch(chunk, false)
        }
    }

    suspend fun setMediaPrivateStatus(mediaId: String, isPrivate: Boolean) {
        if (isPrivate) {
            encryptToVault(mediaId)
        } else {
            decryptFromVault(mediaId)
        }
    }

    suspend fun toggleMediaPrivateStatus(mediaId: String) {
        val isPrivate = isPrivateItem(mediaId)
        setMediaPrivateStatus(mediaId, !isPrivate)
    }

    suspend fun isPrivateItem(mediaId: String): Boolean {
        return try {
            val mediaFilePrivate = mediaFileDao.getMediaFileById(mediaId)?.isPrivate ?: false
            mediaFilePrivate || userMediaDao.isItemInPrivateVault(mediaId) || mediaDao.isPrivateItem(mediaId)
        } catch (_: Throwable) {
            false
        }
    }

    // Secure PIN setup and verify
    suspend fun getVaultPinHash(): String? {
        return try {
            mediaDao.getVaultPinHash()
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun setVaultPin(pinHash: String) {
        try {
            mediaDao.setVaultPin(com.example.data.model.VaultPinEntity(pinHash = pinHash))
        } catch (_: Throwable) {
        }
    }

    // --- Custom Playlists ---
    fun getPlaylists(): Flow<List<com.example.data.model.PlaylistEntity>> {
        return mediaDao.getPlaylists()
    }

    suspend fun createPlaylist(name: String): Long {
        return mediaDao.createPlaylist(com.example.data.model.PlaylistEntity(name = name))
    }

    suspend fun deletePlaylist(playlistId: Long) {
        mediaDao.deletePlaylist(playlistId)
    }

    fun getPlaylistItemsFlow(playlistId: Long, allMediaList: List<MediaItem>): Flow<List<MediaItem>> {
        return mediaDao.getPlaylistItems(playlistId).map { playlistItemEntities ->
            val mediaIds = playlistItemEntities.map { it.mediaId }.toSet()
            allMediaList.filter { it.id in mediaIds }
        }
    }

    suspend fun addItemToPlaylist(playlistId: Long, mediaId: String) {
        mediaDao.addItemToPlaylist(com.example.data.model.PlaylistItemEntity(playlistId = playlistId, mediaId = mediaId))
    }

    suspend fun removeItemFromPlaylist(playlistId: Long, mediaId: String) {
        mediaDao.removeItemFromPlaylist(playlistId, mediaId)
    }
}
