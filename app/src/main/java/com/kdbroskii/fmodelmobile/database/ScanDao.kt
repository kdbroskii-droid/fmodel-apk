package com.kdbroskii.fmodelmobile.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ScanDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGame(game: ScannedGameEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGames(games: List<ScannedGameEntity>)

    @Query("SELECT * FROM scanned_games ORDER BY lastScannedAt DESC")
    suspend fun getAllGames(): List<ScannedGameEntity>

    @Query("SELECT * FROM scanned_games WHERE folderPath = :path LIMIT 1")
    suspend fun getGame(path: String): ScannedGameEntity?

    @Query("DELETE FROM scanned_games WHERE folderPath = :path")
    suspend fun deleteGame(path: String)
}

@Dao
interface AssetDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContainer(container: ScannedContainerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContainers(containers: List<ScannedContainerEntity>)

    @Query("SELECT * FROM scanned_containers WHERE parentFolderPath = :folderPath")
    suspend fun getContainersForFolder(folderPath: String): List<ScannedContainerEntity>

    @Query("SELECT * FROM scanned_containers WHERE path = :path LIMIT 1")
    suspend fun getContainer(path: String): ScannedContainerEntity?

    /** Used by the scheduler/cache layer to skip re-indexing unchanged containers. */
    @Query(
        "SELECT * FROM scanned_containers WHERE path = :path AND sourceModifiedTimestamp = :modifiedTimestamp LIMIT 1"
    )
    suspend fun getUnchangedContainer(path: String, modifiedTimestamp: Long?): ScannedContainerEntity?
}

/**
 * DAO for parser-written asset rows. Every row here comes from actual index
 * output (see ParserDispatcher / UnrealParser) — never from a fixed list.
 */
@Dao
interface IndexedAssetDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAsset(asset: IndexedAssetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssets(assets: List<IndexedAssetEntity>)

    @Query("SELECT * FROM indexed_assets WHERE containerSource = :containerPath")
    suspend fun getAssetsForContainer(containerPath: String): List<IndexedAssetEntity>

    @Query("SELECT * FROM indexed_assets WHERE containerSource IN (:containerPaths)")
    suspend fun getAssetsForContainers(containerPaths: List<String>): List<IndexedAssetEntity>

    /** Every indexed asset across every game/container — the full search corpus. */
    @Query("SELECT * FROM indexed_assets")
    suspend fun getAllAssets(): List<IndexedAssetEntity>

    @Query("DELETE FROM indexed_assets WHERE containerSource = :containerPath")
    suspend fun deleteAssetsForContainer(containerPath: String)

    @Query("SELECT COUNT(*) FROM indexed_assets")
    suspend fun countAssets(): Int
}
