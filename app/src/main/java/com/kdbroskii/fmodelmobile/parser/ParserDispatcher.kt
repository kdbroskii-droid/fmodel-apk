package com.kdbroskii.fmodelmobile.parser

import com.kdbroskii.fmodelmobile.data.AssetRepository
import com.kdbroskii.fmodelmobile.data.ContainerLoadState
import com.kdbroskii.fmodelmobile.data.ContainerType
import com.kdbroskii.fmodelmobile.data.DetectedContainer

/**
 * Routes a [DetectedContainer] to the appropriate parser based on its type,
 * and persists any indexed assets through [assetRepository] so they become
 * immediately searchable. This is the function passed into
 * StaggeredAssetLoadScheduler's containerProcessor.
 *
 * [assetRepository] is optional so this class stays usable in contexts that
 * don't need persistence (e.g. tests); pass it in production so parser
 * output actually reaches the search index instead of being discarded.
 */
class ParserDispatcher(
    private val pakParser: PakParser = PakParser(),
    private val ioStoreParser: IoStoreParser = IoStoreParser(),
    private val assetRepository: AssetRepository? = null
) {
    suspend fun process(container: DetectedContainer): ContainerLoadState {
        val parser: UnrealParser? = when (container.type) {
            ContainerType.PAK -> pakParser
            ContainerType.UTOC, ContainerType.UCAS -> ioStoreParser
            ContainerType.UNKNOWN -> null
        }

        val result = parser?.indexContainer(container)
            ?: ParseResult.Error("Unrecognized container type for \"${container.name}\".")

        if (result is ParseResult.Indexed) {
            // Only a real Indexed result ever reaches the DB — NotImplemented/Error/
            // RequiresEncryptionKey results never fabricate asset rows.
            assetRepository?.recordIndexedAssets(container.path, result.assets)
        }

        return result.toContainerLoadState()
    }
}
