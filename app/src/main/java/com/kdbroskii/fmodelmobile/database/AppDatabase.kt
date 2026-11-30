package com.kdbroskii.fmodelmobile.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Plain SQLite database (no annotation processing) holding scanned games, containers and the
 * asset index written by the parsers. Nothing here is pre-filled: rows only exist once a real
 * scan or a real container index has produced them.
 */
class AppDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "fmodel_mobile.db", null, 1) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE scanned_games (" +
                "folderPath TEXT PRIMARY KEY NOT NULL, " +
                "folderName TEXT NOT NULL, " +
                "titleId TEXT, displayName TEXT, appVersion TEXT, " +
                "lastScannedAt INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE scanned_containers (" +
                "path TEXT PRIMARY KEY NOT NULL, " +
                "gameFolder TEXT NOT NULL, " +
                "name TEXT NOT NULL, " +
                "type TEXT NOT NULL, " +
                "sizeBytes INTEGER, " +
                "lastState TEXT NOT NULL, " +
                "lastMessage TEXT, " +
                "assetCount INTEGER NOT NULL DEFAULT 0, " +
                "sourceModifiedTimestamp INTEGER, " +
                "lastIndexedAt INTEGER)"
        )
        db.execSQL("CREATE INDEX idx_containers_game ON scanned_containers(gameFolder)")
        db.execSQL(
            "CREATE TABLE indexed_assets (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "internalPath TEXT NOT NULL, " +
                "assetName TEXT NOT NULL, " +
                "extension TEXT, " +
                "assetType TEXT, " +
                "originalSize INTEGER, " +
                "compressedSize INTEGER, " +
                "containerSource TEXT NOT NULL, " +
                "gameFolder TEXT NOT NULL, " +
                "parentDir TEXT NOT NULL, " +
                "searchTokens TEXT NOT NULL, " +
                "stage TEXT NOT NULL, " +
                "requiresEncryptionKey INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL("CREATE INDEX idx_assets_game_dir ON indexed_assets(gameFolder, parentDir)")
        db.execSQL("CREATE INDEX idx_assets_container ON indexed_assets(containerSource)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Pre-release schema: rebuild instead of migrating. Scans can simply be repeated.
        db.execSQL("DROP TABLE IF EXISTS indexed_assets")
        db.execSQL("DROP TABLE IF EXISTS scanned_containers")
        db.execSQL("DROP TABLE IF EXISTS scanned_games")
        onCreate(db)
    }

    /** Removes every saved scan and every indexed asset. */
    fun clearAll() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM indexed_assets")
            db.execSQL("DELETE FROM scanned_containers")
            db.execSQL("DELETE FROM scanned_games")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: AppDatabase(context).also { instance = it }
            }
    }
}
