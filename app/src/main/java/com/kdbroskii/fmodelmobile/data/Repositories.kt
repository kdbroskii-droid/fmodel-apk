package com.kdbroskii.fmodelmobile.data

import com.kdbroskii.fmodelmobile.database.ContainerDao
import com.kdbroskii.fmodelmobile.database.ScanDao
import com.kdbroskii.fmodelmobile.database.ScannedContainerEntity
import com.kdbroskii.fmodelmobile.database.ScannedGameEntity
import com.kdbroskii.fmodelmobile.scanner.GameScanner

/** Remembers how each container's last indexing run ended. */
class ContainerRepository(private val dao: ContainerDao) {

    suspend fun record(container: DetectedContainer, info: ContainerInfo) {
        dao.upsert(
            ScannedContainerEntity(
                path = container.path,
                gameFolder = container.gameFolder,
                name = container.name,
                type = container.type.name,
                sizeBytes = container.sizeBytes,
                lastState = info.state.name,
                lastMessage = info.message,
                assetCount = info.assetCount,
                sourceModifiedTimestamp = container.modifiedTimestamp,
                lastIndexedAt = System.currentTimeMillis()
            )
        )
    }
}

/** Runs scans and saves the results so games and containers can be revisited later. */
class GameRepository(
    private val scanner: GameScanner,
    private val scanDao: ScanDao,
    private val containerDao: ContainerDao
) {

    suspend fun getSavedGames(): List<DetectedGame> {
        val games = scanDao.allGames()
        val containersByGame = containerDao.all().groupBy { it.gameFolder }
        return games.map { g ->
            val hasIdentity = g.titleId != null || g.displayName != null || g.appVersion != null
            DetectedGame(
                folderName = g.folderName,
                folderPath = g.folderPath,
                identity = if (hasIdentity) GameIdentity(g.titleId, g.displayName, g.appVersion, g.folderPath) else null,
                containers = containersByGame[g.folderPath].orEmpty().map { it.toDomain() },
                scanStatus = ScanStatus.SCANNED
            )
        }
    }

    /**
     * Scans [rootPath], saves what was found, and returns the games. A container that is
     * unchanged since it was last fully indexed comes back as COMPLETE so it is not indexed again.
     */
    suspend fun scan(rootPath: String, onProgress: (GameScanner.ScanProgress) -> Unit): List<DetectedGame> {
        val found = scanner.scan(rootPath, onProgress = onProgress)
        val now = System.currentTimeMillis()
        val result = ArrayList<DetectedGame>(found.size)
        for (game in found) {
            scanDao.upsertGame(
                ScannedGameEntity(
                    folderPath = game.folderPath,
                    folderName = game.folderName,
                    titleId = game.identity?.titleId,
                    displayName = game.identity?.displayName,
                    appVersion = game.identity?.appVersion,
                    lastScannedAt = now
                )
            )
            val containers = ArrayList<DetectedContainer>(game.containers.size)
            for (c in game.containers) {
                val old = containerDao.get(c.path)
                val unchanged = old != null &&
                    old.lastState == ContainerLoadState.COMPLETE.name &&
                    old.sizeBytes == c.sizeBytes &&
                    old.sourceModifiedTimestamp == c.modifiedTimestamp
                val updated = if (unchanged && old != null) {
                    c.copy(state = ContainerLoadState.COMPLETE, assetCount = old.assetCount)
                } else {
                    c.copy(state = ContainerLoadState.WAITING, assetCount = 0)
                }
                containerDao.upsert(
                    ScannedContainerEntity(
                        path = updated.path,
                        gameFolder = updated.gameFolder,
                        name = updated.name,
                        type = updated.type.name,
                        sizeBytes = updated.sizeBytes,
                        lastState = updated.state.name,
                        lastMessage = if (unchanged && old != null) old.lastMessage else null,
                        assetCount = updated.assetCount,
                        sourceModifiedTimestamp = updated.modifiedTimestamp,
                        lastIndexedAt = if (unchanged && old != null) old.lastIndexedAt else null
                    )
                )
                containers.add(updated)
            }
            result.add(game.copy(containers = containers))
        }
        return result
    }

    private fun ScannedContainerEntity.toDomain() = DetectedContainer(
        path = path,
        name = name,
        type = runCatching { ContainerType.valueOf(type) }.getOrDefault(ContainerType.UNKNOWN),
        sizeBytes = sizeBytes,
        gameFolder = gameFolder,
        modifiedTimestamp = sourceModifiedTimestamp,
        state = runCatching { ContainerLoadState.valueOf(lastState) }.getOrDefault(ContainerLoadState.WAITING),
        assetCount = assetCount
    )
}
