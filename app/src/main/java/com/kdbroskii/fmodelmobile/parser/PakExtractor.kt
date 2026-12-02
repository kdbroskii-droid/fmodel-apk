package com.kdbroskii.fmodelmobile.parser

import com.kdbroskii.fmodelmobile.data.AssetMetadata
import com.kdbroskii.fmodelmobile.data.ContainerType
import com.kdbroskii.fmodelmobile.data.DetectedContainer
import com.kdbroskii.fmodelmobile.ftp.FtpByteSource
import com.kdbroskii.fmodelmobile.ftp.FtpConnectionManager
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/** Something the user can read: the file cannot be extracted, and the message says why. */
class ExtractException(message: String) : Exception(message)

/**
 * Copies one file's original bytes out of a .pak container on the PS4.
 *
 * It first re-reads the pak index to find the entry's record, then reads the in-file header
 * and the data itself over FTP. Supported: stored (uncompressed) entries and zlib entries,
 * with optional AES decryption when a key is configured. Other compression methods (Oodle,
 * LZ4, Gzip, ...) are reported as unsupported instead of writing wrong bytes.
 *
 * Nothing is written to the PS4. Every read is a byte range of the archive.
 */
class PakExtractor(
    private val ftp: FtpConnectionManager,
    private val keys: KeyProvider
) {
    private companion object {
        const val CHUNK = 8 * 1024 * 1024
        const val HEADER_READ_LIMIT = 1 * 1024 * 1024
    }

    /** Writes the file at [internalPath] inside [container] to [out] and returns the byte count. */
    suspend fun extract(container: DetectedContainer, internalPath: String, out: OutputStream): Long {
        if (container.type != ContainerType.PAK) {
            throw ExtractException("Saving files is only supported for .pak containers for now.")
        }
        val size = container.sizeBytes ?: throw ExtractException("The container's size is unknown.")
        if (!ftp.isConnected) throw ExtractException("Not connected to the PS4. Reconnect, then try again.")

        // 1. Find the entry in the index.
        val matches = ArrayList<AssetMetadata>()
        val sink = object : AssetSink {
            override suspend fun accept(batch: List<AssetMetadata>) {
                for (a in batch) if (a.internalPath == internalPath) matches.add(a)
            }
        }
        val indexResult = PakParser(keys).indexContainer(
            ParseRequest(container, FtpByteSource(ftp, container.path, size), sink)
        )
        when (indexResult) {
            is ParseResult.Indexed -> {}
            is ParseResult.RequiresEncryptionKey -> throw ExtractException(indexResult.message)
            is ParseResult.Unsupported -> throw ExtractException(indexResult.message)
            is ParseResult.Error -> throw ExtractException(indexResult.message)
        }
        val asset = matches.firstOrNull()
            ?: throw ExtractException("This file is no longer in the archive index. Re-scan the game and try again.")
        val entryOffset = asset.dataOffset
            ?: throw ExtractException("The position of this file in the archive is unknown.")

        // 2. Footer gives the pak version and, for encrypted paks, the key GUID.
        val tailLen = minOf(size, 512L).toInt()
        val footer = findPakFooter(ftp.readRange(container.path, size - tailLen, tailLen), size)
            ?: throw ExtractException("Could not read the pak footer.")

        // 3. In-file header (same layout as the index entry, plus any compression blocks).
        val headerLen = minOf(size - entryOffset, HEADER_READ_LIMIT.toLong()).toInt()
        val header = ftp.readRange(container.path, entryOffset, headerLen)
        val h = parseInFileHeader(header, footer.version, entryOffset)

        val key: ByteArray? = if (h.encrypted) {
            keys.keyFor(footer.keyGuid)
                ?: throw ExtractException("This file is encrypted. Enter the pak's AES key in Settings.")
        } else null
        val dataStart = entryOffset + h.dataOffsetInHeader

        // 4. Write the bytes.
        return if (asset.compression == null) {
            writeStored(container.path, dataStart, h.uncompressedSize, key, out)
        } else {
            if (asset.compression != "Zlib") {
                throw ExtractException("This file uses \"${asset.compression}\" compression, which is not supported yet.")
            }
            writeZlib(container.path, entryOffset, h, key, out)
        }
    }

    private suspend fun writeStored(path: String, start: Long, length: Long, key: ByteArray?, out: OutputStream): Long {
        var done = 0L
        while (done < length) {
            val n = minOf(CHUNK.toLong(), length - done).toInt()
            val bytes = readBytes(path, start + done, n, key)
            out.write(bytes)
            done += n
        }
        return done
    }

    private suspend fun writeZlib(path: String, entryOffset: Long, h: InFileHeader, key: ByteArray?, out: OutputStream): Long {
        if (h.blocks.isEmpty()) throw ExtractException("The compressed file has no block table, so it cannot be decoded.")
        if (h.blockSize <= 0) throw ExtractException("The compressed file has an invalid block size.")

        // Block offsets are relative to the entry in newer paks and absolute in older ones.
        val base = if (h.blocks[0].first < entryOffset) entryOffset else 0L

        var produced = 0L
        for ((start, end) in h.blocks) {
            val compressedLen = (end - start).toInt()
            if (compressedLen <= 0 || compressedLen > CHUNK) throw ExtractException("A compressed block has an invalid size.")
            val expected = minOf(h.blockSize.toLong(), h.uncompressedSize - produced).toInt()
            if (expected <= 0) break

            val input = readBytes(path, base + start, compressedLen, key)
            val output = inflate(input, expected)
            out.write(output)
            produced += output.size
        }
        if (produced != h.uncompressedSize) {
            throw ExtractException("Decoded $produced of ${h.uncompressedSize} bytes. The file may be damaged or use an unsupported variant.")
        }
        return produced
    }

    private fun inflate(input: ByteArray, expected: Int): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(input)
            val buf = ByteArray(expected)
            var produced = 0
            while (produced < expected && !inflater.finished()) {
                val n = inflater.inflate(buf, produced, expected - produced)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                produced += n
            }
            if (produced != expected) {
                throw ExtractException("A compressed block did not decode to the expected size ($produced of $expected bytes).")
            }
            return buf
        } catch (e: java.util.zip.DataFormatException) {
            throw ExtractException("A compressed block is damaged (${e.message}).")
        } finally {
            inflater.end()
        }
    }

    /** Reads [len] bytes at [pos]. When a key is given the data is AES-ECB encrypted and padded to 16 bytes. */
    private suspend fun readBytes(path: String, pos: Long, len: Int, key: ByteArray?): ByteArray {
        if (key == null) {
            val bytes = ftp.readRange(path, pos, len)
            if (bytes.size != len) throw ExtractException("The PS4 ended the file early.")
            return bytes
        }
        val padded = (len + 15) / 16 * 16
        val raw = ftp.readRange(path, pos, padded)
        if (raw.size != padded) throw ExtractException("The PS4 ended the file early.")
        return AesKeys.decryptEcb(raw, key).copyOf(len)
    }

    private class InFileHeader(
        val uncompressedSize: Long,
        val encrypted: Boolean,
        val blockSize: Int,
        val blocks: List<Pair<Long, Long>>,
        val dataOffsetInHeader: Long
    )

    private fun parseInFileHeader(header: ByteArray, version: Int, entryOffset: Long): InFileHeader {
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        try {
            if (header.size < 48) throw ExtractException("The file header could not be read.")
            val storedOffset = bb.getLong(0)
            if (storedOffset != entryOffset && storedOffset != 0L) {
                // Some paks store 0 here; anything else means the position is wrong.
                throw ExtractException("The file header does not match its index entry. The archive may be damaged.")
            }
            val uncompressed = bb.getLong(16)
            val compressionType = bb.getInt(24)
            var pos = 28
            if (version <= 1) pos += 8
            pos += 20 // SHA-1

            val blocks = ArrayList<Pair<Long, Long>>()
            if (version >= 3 && compressionType != 0) {
                val n = bb.getInt(pos)
                pos += 4
                if (n < 0 || n > 1_000_000) throw ExtractException("The compression block table is damaged.")
                for (i in 0 until n) {
                    blocks.add(Pair(bb.getLong(pos), bb.getLong(pos + 8)))
                    pos += 16
                }
            }
            var encrypted = false
            var blockSize = 0
            if (version >= 3) {
                val flags = header[pos].toInt() and 0xFF
                encrypted = (flags and 1) != 0
                pos += 1
                blockSize = bb.getInt(pos)
                pos += 4
            } else if (compressionType != 0) {
                throw ExtractException("Compressed entries in pak version $version are not supported yet.")
            }
            return InFileHeader(uncompressed, encrypted, blockSize, blocks, pos.toLong())
        } catch (e: IndexOutOfBoundsException) {
            throw ExtractException("The file header is larger than expected or damaged.")
        }
    }
}
