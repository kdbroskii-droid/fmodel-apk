package com.kdbroskii.fmodelmobile.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Cached record of a scanned game folder, so re-opening doesn't require a fresh FTP walk. */
@Entity(tableName = "scanned_games")
data class ScannedGameEntity(
    @PrimaryKey val folderPath: String,
    val folderName: String,
    val titleId: String?,
    val displayName: String?,
    val lastScannedAt: Long
)

/** Cached record of a single detected container and its last known processing state. */
@Entity(tableName = "scanned_containers")
data class ScannedContainerEntity(
    @PrimaryKey val path: String,
    val parentFolderPath: String,
    val name: String,
    val type: String,
    val sizeBytes: Long?,
    val lastState: String,
    val lastIndexedAt: Long?,
    /** Used to detect if the remote file changed since we last indexed it, to avoid re-work. */
    val sourceModifiedTimestamp: Long?
)

/**
 * A single asset entry written by the parser once a container has been indexed.
 *
 * This table is populated exclusively by parser output (see parser/ and the
 * StaggeredAssetLoadScheduler pipeline) — nothing in the app writes a row here
 * from a hardcoded list. Search (search/AssetSearcher.kt) reads from this
 * table and will see new games/assets automatically as soon as the parser
 * indexes them, with no code changes required.
 */
@Entity(tableName = "indexed_assets", primaryKeys = ["internalPath", "containerSource"])
data class IndexedAssetEntity(
    val internalPath: String,
    val assetName: String,
    val extension: String?,
    val assetType: String?,
    val originalSize: Long?,
    val compressedSize: Long?,
    val containerSource: String,
    val stage: String,
    val requiresEncryptionKey: Boolean = false
)
