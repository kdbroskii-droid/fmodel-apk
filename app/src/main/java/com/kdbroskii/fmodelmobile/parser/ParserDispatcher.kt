package com.kdbroskii.fmodelmobile.parser

import com.kdbroskii.fmodelmobile.data.AppSettings
import com.kdbroskii.fmodelmobile.data.AssetMetadata
import com.kdbroskii.fmodelmobile.data.AssetRepository
import com.kdbroskii.fmodelmobile.data.ContainerInfo
import com.kdbroskii.fmodelmobile.data.ContainerLoadState
import com.kdbroskii.fmodelmobile.data.ContainerType
import com.kdbroskii.fmodelmobile.data.DetectedContainer
import com.kdbroskii.fmodelmobile.ftp.FtpByteSource
import com.kdbroskii.fmodelmobile.ftp.FtpConnectionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Indexes one container: picks the right parser, reads the archive over FTP, and streams the
 * resulting file list into the asset database in batches. This is what the scheduler runs.
 */
class ParserDispatcher(
    private val ftp: FtpConnectionManager,
    private val assets: AssetRepository,
    private val settings: AppSettings
) {

    suspend fun process(
        container: DetectedContainer,
        onStage: (ContainerLoadState, String?) -> Unit
    ): ContainerInfo {
        val size = container.sizeBytes
            ?: return ContainerInfo(ContainerLoadState.FAILED, "The file size is unknown, so it cannot be read safely.")
        if (container.type == ContainerType.UNKNOWN) {
            return ContainerInfo(ContainerLoadState.FAILED, "Unrecognized container type.")
        }
        if (!ftp.isConnected) {
            return ContainerInfo(ContainerLoadState.FAILED, "Not connected to the PS4. Reconnect, then retry.")
        }

        val keys: KeyProvider = StaticKeyProvider(AesKeys.parse(settings.aesKeyHex))
        val parser: UnrealParser = when (container.type) {
            ContainerType.PAK -> PakParser(keys)
            else -> IoStoreParser(keys)
        }

        assets.clearContainer(container.path)
        val sink = object : AssetSink {
            override suspend fun accept(batch: List<AssetMetadata>) {
                assets.insertBatch(container, batch)
            }
        }
        val request = ParseRequest(container, FtpByteSource(ftp, container.path, size), sink, onStage)

        val result = try {
            parser.indexContainer(request)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { assets.clearContainer(container.path) }
            throw e
        }

        return when (result) {
            is ParseResult.Indexed -> ContainerInfo(
                ContainerLoadState.COMPLETE,
                result.note ?: "${result.assetCount} files indexed",
                result.assetCount
            )
            is ParseResult.RequiresEncryptionKey -> {
                assets.clearContainer(container.path)
                ContainerInfo(ContainerLoadState.ENCRYPTED, result.message)
            }
            is ParseResult.Unsupported -> {
                assets.clearContainer(container.path)
                ContainerInfo(ContainerLoadState.FAILED, result.message)
            }
            is ParseResult.Error -> {
                assets.clearContainer(container.path)
                ContainerInfo(ContainerLoadState.FAILED, result.message)
            }
        }
    }
}
