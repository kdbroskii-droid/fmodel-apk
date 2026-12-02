package com.kdbroskii.fmodelmobile.data

/** One file or folder returned by an FTP directory listing (read-only view). */
data class FtpEntry(
    val name: String,
    val fullPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long?,
    val extension: String?,
    val modifiedTimestamp: Long? = null,
    val isSymbolicLink: Boolean = false
)

enum class ContainerType { PAK, UTOC, UCAS, UNKNOWN }

fun extensionToContainerType(extension: String?): ContainerType = when (extension?.lowercase()) {
    "pak" -> ContainerType.PAK
    "utoc" -> ContainerType.UTOC
    "ucas" -> ContainerType.UCAS
    else -> ContainerType.UNKNOWN
}

enum class ContainerLoadState {
    WAITING,
    QUEUED,
    PRIORITY_QUEUED,
    LOADING,
    INDEXING,
    PARSING,
    COMPLETE,
    FAILED,
    ENCRYPTED,
    CANCELLED
}

val ContainerLoadState.isTerminal: Boolean
    get() = this == ContainerLoadState.COMPLETE ||
        this == ContainerLoadState.FAILED ||
        this == ContainerLoadState.ENCRYPTED ||
        this == ContainerLoadState.CANCELLED

val ContainerLoadState.isRunning: Boolean
    get() = this == ContainerLoadState.LOADING ||
        this == ContainerLoadState.INDEXING ||
        this == ContainerLoadState.PARSING

val ContainerLoadState.isPending: Boolean
    get() = this == ContainerLoadState.QUEUED || this == ContainerLoadState.PRIORITY_QUEUED

/** An Unreal Engine container file (.pak / .utoc / .ucas) found on the PS4. */
data class DetectedContainer(
    val path: String,
    val name: String,
    val type: ContainerType,
    val sizeBytes: Long?,
    val gameFolder: String = "",
    val modifiedTimestamp: Long? = null,
    val state: ContainerLoadState = ContainerLoadState.WAITING,
    val assetCount: Int = 0
)

/** State of one container as shown in the UI: where it is, a short message, and how many files were indexed. */
data class ContainerInfo(
    val state: ContainerLoadState,
    val message: String? = null,
    val assetCount: Int = 0
)

data class GameIdentity(
    val titleId: String?,
    val displayName: String?,
    val appVersion: String?,
    val installDirectory: String
)

enum class ScanStatus { NOT_SCANNED, SCANNING, SCANNED, SCAN_FAILED }

data class DetectedGame(
    val folderName: String,
    val folderPath: String,
    val identity: GameIdentity?,
    val containers: List<DetectedContainer>,
    val scanStatus: ScanStatus
) {
    val displayName: String get() = identity?.displayName ?: folderName
    val totalBytes: Long get() = containers.sumOf { it.sizeBytes ?: 0L }
}

/**
 * How far an asset has actually been processed. The app never claims an asset was decoded
 * when only its name was read from an archive index.
 */
enum class AssetProcessingStage {
    DISCOVERED,
    INDEXED,
    METADATA_PARSED,
    DECODED,
    EXPORTED
}

data class AssetMetadata(
    val internalPath: String,
    val assetName: String,
    val extension: String?,
    val assetType: String?,
    val originalSize: Long?,
    val compressedSize: Long?,
    val containerSource: String,
    val stage: AssetProcessingStage,
    val requiresEncryptionKey: Boolean = false,
    /** Byte offset of this entry's record inside the .pak file (PAK only). Used to save the file. */
    val dataOffset: Long? = null,
    /** Compression method name from the pak footer, such as "Zlib", or null when stored uncompressed. */
    val compression: String? = null
)
