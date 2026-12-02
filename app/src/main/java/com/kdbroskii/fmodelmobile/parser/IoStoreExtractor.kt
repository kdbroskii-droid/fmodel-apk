package com.kdbroskii.fmodelmobile.parser

import com.kdbroskii.fmodelmobile.data.ContainerType
import com.kdbroskii.fmodelmobile.data.DetectedContainer
import com.kdbroskii.fmodelmobile.ftp.FtpConnectionManager
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reconstructs one directory-indexed file from an IoStore pair (.utoc + .ucas).
 * Reads only the required compression blocks and streams the reconstructed file to the caller.
 * The PS4 is never modified.
 */
class IoStoreExtractor(
    private val ftp: FtpConnectionManager,
    private val keys: KeyProvider
) {
    private companion object {
        const val HEADER_SIZE = 144
        const val FLAG_ENCRYPTED = 2
        const val FLAG_SIGNED = 4
        const val MAX_BLOCK_TABLE_BYTES = 128L * 1024 * 1024
        const val MAX_BLOCKS = 10_000_000
    }

    private data class Block(
        val offset: Long,
        val compressedSize: Int,
        val uncompressedSize: Int,
        val methodIndex: Int
    )

    private data class Toc(
        val entryCount: Int,
        val blockSize: Int,
        val partitionCount: Int,
        val partitionSize: Long,
        val encrypted: Boolean,
        val key: ByteArray?,
        val methods: List<String>,
        val blocks: List<Block>,
        val offsetLengthsPosition: Long
    )

    suspend fun extract(container: DetectedContainer, chunkIndex: Int?, out: OutputStream): Long {
        if (container.type != ContainerType.UTOC) {
            throw ExtractException("IoStore extraction needs the matching .utoc file.")
        }
        if (!ftp.isConnected) throw ExtractException("Not connected to the PS4. Reconnect, then try again.")
        val index = chunkIndex
            ?: throw ExtractException("This file has no IoStore chunk reference. Re-index the container and try again.")
        val toc = readToc(container)
        if (index !in 0 until toc.entryCount) {
            throw ExtractException("The file points to an invalid IoStore chunk. Re-index the container.")
        }

        val offsetLength = ftp.readRange(container.path, toc.offsetLengthsPosition + index.toLong() * 10L, 10)
        if (offsetLength.size != 10) throw ExtractException("Could not read the IoStore chunk table.")
        val chunkOffset = readU40BigEndian(offsetLength, 0)
        val chunkLength = readU40BigEndian(offsetLength, 5)
        if (chunkLength == 0L) return 0L
        if (chunkOffset > Long.MAX_VALUE - chunkLength) {
            throw ExtractException("The IoStore chunk has an invalid offset or length.")
        }

        val firstBlock = chunkOffset / toc.blockSize
        val lastBlock = (chunkOffset + chunkLength - 1L) / toc.blockSize
        if (lastBlock >= toc.blocks.size.toLong()) {
            throw ExtractException("The IoStore chunk refers to compression blocks outside the table.")
        }

        var written = 0L
        for (blockIndex in firstBlock..lastBlock) {
            val block = toc.blocks[blockIndex.toInt()]
            val decoded = readAndDecodeBlock(container.path, toc, block)
            val blockStart = blockIndex * toc.blockSize.toLong()
            val from = maxOf(0L, chunkOffset - blockStart).toInt()
            val to = minOf(decoded.size.toLong(), chunkOffset + chunkLength - blockStart).toInt()
            if (from < 0 || to < from || to > decoded.size) {
                throw ExtractException("An IoStore block does not contain the expected chunk range.")
            }
            if (to > from) {
                out.write(decoded, from, to - from)
                written += (to - from).toLong()
            }
        }
        if (written != chunkLength) {
            throw ExtractException("Reconstructed $written of $chunkLength expected bytes. The container may be incomplete or use an unsupported layout.")
        }
        return written
    }

    private suspend fun readToc(container: DetectedContainer): Toc {
        val header = ftp.readRange(container.path, 0, HEADER_SIZE)
        if (header.size != HEADER_SIZE ||
            String(header, 0, 16, Charsets.ISO_8859_1) != "-==--==--==--==-"
        ) throw ExtractException("The .utoc header is invalid.")

        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val version = header[16].toInt() and 0xFF
        if (version !in 2..9) {
            throw ExtractException("IoStore extraction supports directory-indexed TOC versions 2 to 9. This file uses version $version.")
        }

        val headerSize = bb.getInt(20)
        val entryCount = bb.getInt(24)
        val blockCount = bb.getInt(28)
        val blockEntrySize = bb.getInt(32)
        val methodCount = bb.getInt(36)
        val methodNameLength = bb.getInt(40)
        val blockSize = bb.getInt(44)
        val directoryIndexSize = bb.getInt(48)
        val partitionCount = if (version >= 3) bb.getInt(52) else 1
        val flags = bb.getInt(80)
        val seedCount = if (version >= 4) bb.getInt(84) else 0
        val partitionSize = if (version >= 3) bb.getLong(88) else Long.MAX_VALUE
        val noHashCount = if (version >= 5) bb.getInt(96) else 0

        if (headerSize != HEADER_SIZE || entryCount < 0 || entryCount > 50_000_000 ||
            blockCount < 0 || blockCount > MAX_BLOCKS || blockEntrySize != 12 ||
            methodCount < 0 || methodCount > 32 || methodNameLength !in 1..128 ||
            blockSize <= 0 || directoryIndexSize < 0 || partitionCount <= 0 ||
            partitionSize <= 0 || seedCount < 0 || noHashCount < 0
        ) throw ExtractException("The .utoc header contains invalid counts or sizes.")

        val keyGuid = buildString {
            for (i in 64 until 80) append("%02x".format(header[i].toInt() and 0xFF))
        }
        val encrypted = (flags and FLAG_ENCRYPTED) != 0
        val key = if (encrypted) {
            keys.keyFor(keyGuid) ?: throw ExtractException("This IoStore container is encrypted. Add its AES key in Settings.")
        } else null

        val offsetLengthsPosition = headerSize.toLong() + entryCount.toLong() * 12L
        var blockTablePosition = offsetLengthsPosition + entryCount.toLong() * 10L
        if (version >= 4) blockTablePosition += seedCount.toLong() * 4L
        if (version >= 5) blockTablePosition += noHashCount.toLong() * 4L

        val blockTableBytes = blockCount.toLong() * 12L
        if (blockTableBytes > MAX_BLOCK_TABLE_BYTES) {
            throw ExtractException("The IoStore compression table is too large to load safely.")
        }
        val rawBlocks = ftp.readRange(container.path, blockTablePosition, blockTableBytes.toInt())
        if (rawBlocks.size != blockTableBytes.toInt()) throw ExtractException("The .utoc compression table is incomplete.")

        val blocks = ArrayList<Block>(blockCount)
        for (i in 0 until blockCount) {
            val p = i * 12
            val offset = readU40LittleEndian(rawBlocks, p)
            val compressed = readU24LittleEndian(rawBlocks, p + 5)
            val uncompressed = readU24LittleEndian(rawBlocks, p + 8)
            val method = rawBlocks[p + 11].toInt() and 0xFF
            if (compressed <= 0 || uncompressed <= 0 || uncompressed > blockSize || method > methodCount) {
                throw ExtractException("The .utoc compression table contains an invalid block.")
            }
            blocks.add(Block(offset, compressed, uncompressed, method))
        }

        var position = blockTablePosition + blockTableBytes
        val rawMethods = if (methodCount == 0) ByteArray(0) else ftp.readRange(
            container.path, position, methodCount * methodNameLength
        )
        if (rawMethods.size != methodCount * methodNameLength) {
            throw ExtractException("The .utoc compression-method table is incomplete.")
        }
        val methods = ArrayList<String>(methodCount)
        for (i in 0 until methodCount) {
            val start = i * methodNameLength
            var end = start
            while (end < start + methodNameLength && rawMethods[end] != 0.toByte()) end++
            methods.add(String(rawMethods, start, end - start, Charsets.US_ASCII).trim())
        }
        position += methodCount.toLong() * methodNameLength.toLong()

        if ((flags and FLAG_SIGNED) != 0) {
            val sizeBytes = ftp.readRange(container.path, position, 4)
            if (sizeBytes.size != 4) throw ExtractException("Could not read the .utoc signature header.")
            val hashSize = ByteBuffer.wrap(sizeBytes).order(ByteOrder.LITTLE_ENDIAN).int
            if (hashSize < 0 || hashSize > 1024) throw ExtractException("The .utoc signature table is invalid.")
            position += 4L + hashSize.toLong() * 2L + blockCount.toLong() * 20L
        }
        val totalSize = container.sizeBytes ?: Long.MAX_VALUE
        if (position > totalSize || directoryIndexSize.toLong() > totalSize - position) {
            throw ExtractException("The .utoc directory index points outside the container.")
        }

        return Toc(
            entryCount, blockSize, partitionCount, partitionSize,
            encrypted, key, methods, blocks, offsetLengthsPosition
        )
    }

    private suspend fun readAndDecodeBlock(containerPath: String, toc: Toc, block: Block): ByteArray {
        val partitionIndex = if (toc.partitionSize == Long.MAX_VALUE) 0L else block.offset / toc.partitionSize
        if (partitionIndex >= toc.partitionCount.toLong()) {
            throw ExtractException("An IoStore block refers to a missing .ucas partition.")
        }
        val offsetInPartition = if (toc.partitionSize == Long.MAX_VALUE) block.offset else block.offset % toc.partitionSize
        val base = containerPath.removeSuffix(".utoc")
        val dataPath = if (partitionIndex == 0L) "$base.ucas" else "${base}_s$partitionIndex.ucas"
        val readSize = if (toc.encrypted) ((block.compressedSize + 15) / 16) * 16 else block.compressedSize
        var bytes = ftp.readRange(dataPath, offsetInPartition, readSize)
        if (bytes.size != readSize) {
            throw ExtractException("Could not read a compression block from $dataPath. Check that the matching .ucas file exists.")
        }
        if (toc.encrypted) bytes = AesKeys.decryptEcb(bytes, toc.key!!).copyOf(block.compressedSize)

        val method = if (block.methodIndex == 0) "None" else {
            toc.methods.getOrNull(block.methodIndex - 1)?.takeIf { it.isNotBlank() }
                ?: throw ExtractException("The IoStore block uses an unknown compression method.")
        }
        return UnrealCompression.decompress(method, bytes, block.uncompressedSize)
    }

    private fun readU40BigEndian(bytes: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 5) value = (value shl 8) or (bytes[offset + i].toLong() and 0xFFL)
        return value
    }

    private fun readU40LittleEndian(bytes: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 4 downTo 0) value = (value shl 8) or (bytes[offset + i].toLong() and 0xFFL)
        return value
    }

    private fun readU24LittleEndian(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16)
}
