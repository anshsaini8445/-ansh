package com.example.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.*

@Database(
    entities = [
        MediaFile::class,
        UserMediaEntity::class,
        FavoriteEntity::class,
        HistoryEntity::class,
        PrivateItemEntity::class,
        VaultPinEntity::class,
        PlaylistEntity::class,
        PlaylistItemEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao
    abstract fun userMediaDao(): UserMediaDao
    abstract fun mediaFileDao(): MediaFileDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private const val DB_NAME = "hybrid_player_database"
        private const val LEGACY_DB_NAME = "max_player_database"

        private fun migrateLegacyDbFileIfNeeded(appContext: Context) {
            try {
                val targetDb = appContext.getDatabasePath(DB_NAME)
                val legacyDb = appContext.getDatabasePath(LEGACY_DB_NAME)
                if (!targetDb.exists() && legacyDb.exists()) {
                    targetDb.parentFile?.mkdirs()
                    legacyDb.copyTo(targetDb, overwrite = false)
                    listOf("-wal", "-shm", "-journal").forEach { suffix ->
                        val legacySide = java.io.File(legacyDb.absolutePath + suffix)
                        if (legacySide.exists()) {
                            legacySide.copyTo(java.io.File(targetDb.absolutePath + suffix), overwrite = false)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appCtx = context.applicationContext
                    migrateLegacyDbFileIfNeeded(appCtx)
                    Room.databaseBuilder(
                        appCtx,
                        AppDatabase::class.java,
                        DB_NAME
                    )
                        .fallbackToDestructiveMigration(dropAllTables = true)
                        .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                        .build()
                        .also { INSTANCE = it }
                }
            }
        }
    }
}
