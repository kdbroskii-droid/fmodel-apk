package com.kdbroskii.fmodelmobile.data

import com.kdbroskii.fmodelmobile.database.IndexedAssetDao
import com.kdbroskii.fmodelmobile.database.IndexedAssetEntity
import com.kdbroskii.fmodelmobile.search.AssetTokenizer

/**
 * The one place the rest of the app reads and writes indexed assets. Rows exist only because a
 * parser produced them from a real archive; nothing here knows any game's file names.
 */
class AssetRepository(private val dao: IndexedAssetDao) {

    suspend fun clearContainer(containerPath: String) = dao.deleteForContainer(containerPath)

    suspend fun insertBatch(container: DetectedContainer, batch: List<AssetMetadata>) {
        dao.insertAll(batch.map { it.toEntity(container) })
    }

    suspend fun page(afterId: Long, limit: Int): List<IndexedAssetEntity> = dao.page(afterId, limit)

    suspend fun pageForGame(gameFolder: String, afterId: Long, limit: Int): List<IndexedAssetEntity> =
        dao.pageForGame(gameFolder, afterId, limit)

    suspend fun filesInDir(gameFolder: String, dir: String, limit: Int): List<IndexedAssetEntity> =
        dao.filesInDir(gameFolder, dir, limit)

    suspend fun directoriesForGame(gameFolder: String): List<String> = dao.distinctDirs(gameFolder)

    suspend fun count(): Int = dao.count()

    suspend fun countForGame(gameFolder: String): Int = dao.countForGame(gameFolder)

    private fun AssetMetadata.toEntity(container: DetectedContainer) = IndexedAssetEntity(
        internalPath = internalPath,
        assetName = assetName,
        extension = extension,
        assetType = assetType,
        originalSize = originalSize,
        compressedSize = compressedSize,
        containerSource = containerSource,
        gameFolder = container.gameFolder,
        parentDir = internalPath.substringBeforeLast('/', ""),
        searchTokens = AssetTokenizer.tokenize(internalPath).joinToString(" "),
        stage = stage.name,
        requiresEncryptionKey = requiresEncryptionKey
    )
}
