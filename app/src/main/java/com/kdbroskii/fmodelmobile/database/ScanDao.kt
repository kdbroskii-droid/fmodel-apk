package com.kdbroskii.fmodelmobile.database

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun Cursor.str(i: Int): String? = if (isNull(i)) null else getString(i)
private fun Cursor.lng(i: Int): Long? = if (isNull(i)) null else getLong(i)

/** Saved games (one row per detected game folder). */
class ScanDao(private val helper: AppDatabase) {

    suspend fun upsertGame(g: ScannedGameEntity) {
        withContext(Dispatchers.IO) {
            val v = ContentValues()
            v.put("folderPath", g.folderPath)
            v.put("folderName", g.folderName)
            v.put("titleId", g.titleId)
            v.put("displayName", g.displayName)
            v.put("appVersion", g.appVersion)
            v.put("lastScannedAt", g.lastScannedAt)
            helper.writableDatabase.insertWithOnConflict(
                "scanned_games", null, v, SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }

    suspend fun allGames(): List<ScannedGameEntity> = withContext(Dispatchers.IO) {
        val out = ArrayList<ScannedGameEntity>()
        helper.readableDatabase.rawQuery(
            "SELECT folderPath, folderName, titleId, displayName, appVersion, lastScannedAt " +
                "FROM scanned_games ORDER BY lastScannedAt DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ScannedGameEntity(
                        c.getString(0), c.getString(1), c.str(2), c.str(3), c.str(4), c.getLong(5)
                    )
                )
            }
        }
        out
    }
}

/** Saved containers and the last result of indexing each one. */
class ContainerDao(private val helper: AppDatabase) {

    private val columns = "path, gameFolder, name, type, sizeBytes, lastState, lastMessage, " +
        "assetCount, sourceModifiedTimestamp, lastIndexedAt"

    suspend fun upsert(e: ScannedContainerEntity) {
        withContext(Dispatchers.IO) {
            val v = ContentValues()
            v.put("path", e.path)
            v.put("gameFolder", e.gameFolder)
            v.put("name", e.name)
            v.put("type", e.type)
            v.put("sizeBytes", e.sizeBytes)
            v.put("lastState", e.lastState)
            v.put("lastMessage", e.lastMessage)
            v.put("assetCount", e.assetCount)
            v.put("sourceModifiedTimestamp", e.sourceModifiedTimestamp)
            v.put("lastIndexedAt", e.lastIndexedAt)
            helper.writableDatabase.insertWithOnConflict(
                "scanned_containers", null, v, SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }

    suspend fun get(path: String): ScannedContainerEntity? = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT $columns FROM scanned_containers WHERE path = ? LIMIT 1", arrayOf(path)
        ).use { c -> if (c.moveToFirst()) read(c) else null }
    }

    suspend fun all(): List<ScannedContainerEntity> = withContext(Dispatchers.IO) {
        val out = ArrayList<ScannedContainerEntity>()
        helper.readableDatabase.rawQuery("SELECT $columns FROM scanned_containers", null).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        out
    }

    private fun read(c: Cursor) = ScannedContainerEntity(
        path = c.getString(0),
        gameFolder = c.getString(1),
        name = c.getString(2),
        type = c.getString(3),
        sizeBytes = c.lng(4),
        lastState = c.getString(5),
        lastMessage = c.str(6),
        assetCount = c.getInt(7),
        sourceModifiedTimestamp = c.lng(8),
        lastIndexedAt = c.lng(9)
    )
}

/** The searchable asset index. Rows come exclusively from parser output. */
class IndexedAssetDao(private val helper: AppDatabase) {

    private val columns = "id, internalPath, assetName, extension, assetType, originalSize, " +
        "compressedSize, containerSource, gameFolder, parentDir, searchTokens, stage, requiresEncryptionKey"

    suspend fun insertAll(items: List<IndexedAssetEntity>) {
        if (items.isEmpty()) return
        withContext(Dispatchers.IO) {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                val st = db.compileStatement(
                    "INSERT INTO indexed_assets (internalPath, assetName, extension, assetType, " +
                        "originalSize, compressedSize, containerSource, gameFolder, parentDir, " +
                        "searchTokens, stage, requiresEncryptionKey) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)"
                )
                for (e in items) {
                    st.clearBindings()
                    st.bindString(1, e.internalPath)
                    st.bindString(2, e.assetName)
                    e.extension?.let { st.bindString(3, it) }
                    e.assetType?.let { st.bindString(4, it) }
                    e.originalSize?.let { st.bindLong(5, it) }
                    e.compressedSize?.let { st.bindLong(6, it) }
                    st.bindString(7, e.containerSource)
                    st.bindString(8, e.gameFolder)
                    st.bindString(9, e.parentDir)
                    st.bindString(10, e.searchTokens)
                    st.bindString(11, e.stage)
                    st.bindLong(12, if (e.requiresEncryptionKey) 1L else 0L)
                    st.executeInsert()
                }
                st.close()
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    suspend fun deleteForContainer(containerPath: String) {
        withContext(Dispatchers.IO) {
            helper.writableDatabase.delete("indexed_assets", "containerSource = ?", arrayOf(containerPath))
        }
    }

    /** Next page of every indexed asset, ordered by id (keyset paging keeps memory bounded). */
    suspend fun page(afterId: Long, limit: Int): List<IndexedAssetEntity> =
        query("SELECT $columns FROM indexed_assets WHERE id > $afterId ORDER BY id LIMIT $limit", null)

    suspend fun pageForGame(gameFolder: String, afterId: Long, limit: Int): List<IndexedAssetEntity> =
        query(
            "SELECT $columns FROM indexed_assets WHERE gameFolder = ? AND id > $afterId ORDER BY id LIMIT $limit",
            arrayOf(gameFolder)
        )

    suspend fun filesInDir(gameFolder: String, dir: String, limit: Int): List<IndexedAssetEntity> =
        query(
            "SELECT $columns FROM indexed_assets WHERE gameFolder = ? AND parentDir = ? " +
                "ORDER BY assetName COLLATE NOCASE LIMIT $limit",
            arrayOf(gameFolder, dir)
        )

    suspend fun distinctDirs(gameFolder: String): List<String> = withContext(Dispatchers.IO) {
        val out = ArrayList<String>()
        helper.readableDatabase.rawQuery(
            "SELECT DISTINCT parentDir FROM indexed_assets WHERE gameFolder = ?", arrayOf(gameFolder)
        ).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        out
    }

    suspend fun count(): Int = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM indexed_assets", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    suspend fun countForGame(gameFolder: String): Int = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM indexed_assets WHERE gameFolder = ?", arrayOf(gameFolder)
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    private suspend fun query(sql: String, args: Array<String>?): List<IndexedAssetEntity> =
        withContext(Dispatchers.IO) {
            val out = ArrayList<IndexedAssetEntity>()
            helper.readableDatabase.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        IndexedAssetEntity(
                            id = c.getLong(0),
                            internalPath = c.getString(1),
                            assetName = c.getString(2),
                            extension = c.str(3),
                            assetType = c.str(4),
                            originalSize = c.lng(5),
                            compressedSize = c.lng(6),
                            containerSource = c.getString(7),
                            gameFolder = c.getString(8),
                            parentDir = c.getString(9),
                            searchTokens = c.getString(10),
                            stage = c.getString(11),
                            requiresEncryptionKey = c.getInt(12) != 0
                        )
                    )
                }
            }
            out
        }
}
