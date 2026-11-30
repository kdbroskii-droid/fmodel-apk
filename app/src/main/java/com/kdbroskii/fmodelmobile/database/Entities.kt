package com.kdbroskii.fmodelmobile.database

data class ScannedGameEntity(
    val folderPath: String,
    val folderName: String,
    val titleId: String?,
    val displayName: String?,
    val appVersion: String?,
    val lastScannedAt: Long
)

data class ScannedContainerEntity(
    val path: String,
    val gameFolder: String,
    val name: String,
    val type: String,
    val sizeBytes: Long?,
    val lastState: String,
    val lastMessage: String?,
    val assetCount: Int,
    val sourceModifiedTimestamp: Long?,
    val lastIndexedAt: Long?
)

/**
 * One indexed file inside a game's archives. Written only by the parsers.
 * [searchTokens] is the pre-split, lowercase word list used by fuzzy search.
 */
data class IndexedAssetEntity(
    val id: Long = 0,
    val internalPath: String,
    val assetName: String,
    val extension: String?,
    val assetType: String?,
    val originalSize: Long?,
    val compressedSize: Long?,
    val containerSource: String,
    val gameFolder: String,
    val parentDir: String,
    val searchTokens: String,
    val stage: String,
    val requiresEncryptionKey: Boolean = false
)
