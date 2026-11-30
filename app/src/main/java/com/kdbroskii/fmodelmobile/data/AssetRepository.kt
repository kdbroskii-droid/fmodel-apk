package com.kdbroskii.fmodelmobile.data

import com.kdbroskii.fmodelmobile.database.IndexedAssetDao
import com.kdbroskii.fmodelmobile.database.IndexedAssetEntity

/**
 * The single source of truth for "what assets has the parser actually indexed."
 *
 * Nothing in this class, or anywhere upstream of it, hardcodes an asset or
 * game name — rows only exist here once a real parser run
 * (parser/ParserDispatcher -> UnrealParser.indexContainer) writes them via
 * [recordIndexedAssets]. Search reads exclusively through this repository.
 */
class AssetRepository(private val indexedAssetDao: IndexedAssetDao) {

    suspend fun recordIndexedAssets(containerPath: String, assets: List<AssetMetadata>) {
        // Replace this container's rows wholesale so a re-index doesn't leave stale entries
        // behind if the archive's contents changed between scans.
        indexedAssetDao.deleteAssetsForContainer(containerPath)
        if (assets.isEmpty()) return
        indexedAssetDao.upsertAssets(assets.map { it.toEntity() })
    }

    suspend fun getAllIndexedAssets(): List<AssetMetadata> =
        indexedAssetDao.getAllAssets().map { it.toDomain() }

    suspend fun getAssetsForContainers(containerPaths: List<String>): List<AssetMetadata> =
        indexedAssetDao.getAssetsForContainers(containerPaths).map { it.toDomain() }

    suspend fun getAssetsForContainer(containerPath: String): List<AssetMetadata> =
        indexedAssetDao.getAssetsForContainer(containerPath).map { it.toDomain() }

    suspend fun indexedAssetCount(): Int = indexedAssetDao.countAssets()

    private fun AssetMetadata.toEntity() = IndexedAssetEntity(
        internalPath = internalPath,
        assetName = assetName,
        extension = extension,
        assetType = assetType,
        originalSize = originalSize,
        compressedSize = compressedSize,
        containerSource = containerSource,
        stage = stage.name,
        requiresEncryptionKey = requiresEncryptionKey
    )

    private fun IndexedAssetEntity.toDomain() = AssetMetadata(
        internalPath = internalPath,
        assetName = assetName,
        extension = extension,
        assetType = assetType,
        originalSize = originalSize,
        compressedSize = compressedSize,
        containerSource = containerSource,
        stage = runCatching { AssetProcessingStage.valueOf(stage) }.getOrDefault(AssetProcessingStage.DISCOVERED),
        requiresEncryptionKey = requiresEncryptionKey
    )
}
