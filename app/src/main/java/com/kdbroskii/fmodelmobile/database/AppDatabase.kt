package com.kdbroskii.fmodelmobile.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ScannedGameEntity::class, ScannedContainerEntity::class, IndexedAssetEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun scanDao(): ScanDao
    abstract fun assetDao(): AssetDao
    abstract fun indexedAssetDao(): IndexedAssetDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "fmodel_mobile.db"
                )
                    // Stage 1/2 schema is still evolving pre-release; no real migration
                    // path exists yet. Revisit once the schema stabilizes for a real release.
                    .fallbackToDestructiveMigration()
                    .build().also { instance = it }
            }
    }
}
