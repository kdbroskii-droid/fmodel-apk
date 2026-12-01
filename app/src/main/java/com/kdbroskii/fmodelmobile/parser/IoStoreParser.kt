package com.kdbroskii.fmodelmobile.parser

import com.kdbroskii.fmodelmobile.data.ContainerLoadState
import com.kdbroskii.fmodelmobile.data.ContainerType
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val UTOC_HEADER_SIZE = 144
private const val UTOC_MAGIC = "-==--==--==--==-"
private const val FLAG_ENCRYPTED = 2
private const val FLAG_SIGNED = 4
private const val FLAG_INDEXED = 8
private const val NO_INDEX = -1

/**
 * Reads the file table of an IoStore container (.utoc, Unreal Engine 4.26+/5).
 *
 * The .utoc holds a directory index that maps file names to chunks. We read that index and each
 * chunk's length. The bulk data in the matching .ucas is not touched.
 */
class IoStoreParser(private val keys: KeyProvider = NoKeys) : UnrealParser {

    override suspend fun indexContainer(request: ParseRequest): ParseResult = try {
        doIndex(request)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ParseException) {
        ParseResult.Error(e.message ?: "The container could not be read.")
    } catch (e: IOException) {
        ParseResult.Error("Could not read from the PS4: ${e.message}")
    } catch (e: RuntimeException) {
        ParseResult.Error("The container index is malformed or uses an unsupported layout (${e.javaClass.simpleName}).")
    }

    private suspend fun doIndex(req: ParseRequest): ParseResult {
        if (req.container.type == ContainerType.UCAS) {
            return ParseResult.Indexed(0, "Data file. Its file list comes from the matching .utoc.")
        }
        val src = req.source
        val fileSize = src.size
        if (fileSize < UTOC_HEADER_SIZE) throw ParseException("The file is too small to be a .utoc container.")

        req.onStage(ContainerLoadState.LOADING, "Reading header")
        val head = src.read(0, UTOC_HEADER_SIZE)
        if (head.size < UTOC_HEADER_SIZE) throw IOException("Could not read the container header.")
        if (String(head, 0, 16, Charsets.ISO_8859_1) != UTOC_MAGIC) {
            throw ParseException("This is not an IoStore .utoc file.")
        }
        val bb = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        val version = head[16].toInt() and 0xFF
        val headerSize = bb.getInt(20)
        val entryCount = bb.getInt(24)
        val blockCount = bb.getInt(28)
        val blockEntrySize = bb.getInt(32)
        val nameCount = bb.getInt(36)
        val nameLength = bb.getInt(40)
        val directoryIndexSize = bb.getInt(48)
        val flags = head[80].toInt() and 0xFF
        val seedCount = bb.getInt(84)
        val noHashCount = bb.getInt(96)

        if (version > 9) {
            return ParseResult.Unsupported("IoStore .utoc version $version is newer than this app understands.")
        }
        if (headerSize < UTOC_HEADER_SIZE || headerSize > 4096 ||
            entryCount < 0 || entryCount > 50_000_000 ||
            blockCount < 0 || blockCount > 200_000_000 ||
            blockEntrySize != 12 || nameCount < 0 || nameLength < 0 ||
            directoryIndexSize < 0 || seedCount < 0 || noHashCount < 0
        ) {
            throw ParseException("The .utoc header is corrupt or uses an unsupported layout.")
        }
        if (version < 2 || (flags and FLAG_INDEXED) == 0 || directoryIndexSize == 0) {
            return ParseResult.Indexed(0, "No file-name index in this container (normal for global.utoc).")
        }

        // Layout after the header: chunk ids, chunk offset/lengths, perfect-hash tables,
        // compression blocks, compression method names, signatures, then the directory index.
        val offsetLengthsPos = headerSize.toLong() + entryCount * 12L
        var pos = offsetLengthsPos + entryCount * 10L
        if (version >= 4) pos += seedCount * 4L
        if (version >= 5) pos += noHashCount * 4L
        pos += blockCount * 12L
        pos += nameCount.toLong() * nameLength
        if ((flags and FLAG_SIGNED) != 0) {
            val hashSizeBytes = src.read(pos, 4)
            if (hashSizeBytes.size < 4) throw IOException("Could not read the container signature size.")
            val hashSize = ByteBuffer.wrap(hashSizeBytes).order(ByteOrder.LITTLE_ENDIAN).getInt()
            if (hashSize < 0 || hashSize > 1024) throw ParseException("The .utoc signature block is corrupt.")
            pos += 4L + hashSize * 2L + blockCount * 20L
        }
        val directoryPos = pos

        val encrypted = (flags and FLAG_ENCRYPTED) != 0
        var key: ByteArray? = null
        if (encrypted) {
            val guid = StringBuilder()
            for (i in 64 until 80) guid.append(String.format("%02x", head[i].toInt() and 0xFF))
            key = keys.keyFor(guid.toString())
                ?: return ParseResult.RequiresEncryptionKey("This container's index is encrypted. Enter its AES key in Settings.")
        }

        req.onStage(ContainerLoadState.INDEXING, "Reading file table")
        val offsetLengths = src.readFully(offsetLengthsPos, entryCount * 10L)
        var directory = src.readFully(directoryPos, directoryIndexSize.toLong())
        if (key != null) {
            directory = AesKeys.decryptEcb(directory, key)
            if (!probeDirectory(directory)) {
                return ParseResult.RequiresEncryptionKey("The configured AES key did not decrypt this container. Check the key in Settings.")
            }
        }

        req.onStage(ContainerLoadState.PARSING, "Reading file list")
        val emitter = BatchEmitter(req)
        walkDirectoryIndex(req, directory, offsetLengths, entryCount, encrypted, emitter)
        emitter.flush()
        return ParseResult.Indexed(emitter.count)
    }

    private fun probeDirectory(directory: ByteArray): Boolean = try {
        val r = LeReader(directory)
        r.fstring()
        val dirs = r.i32()
        dirs in 0..10_000_000
    } catch (e: ParseException) {
        false
    } catch (e: RuntimeException) {
        false
    }

    private suspend fun walkDirectoryIndex(
        req: ParseRequest,
        directory: ByteArray,
        offsetLengths: ByteArray,
        entryCount: Int,
        encrypted: Boolean,
        emitter: BatchEmitter
    ) {
        val r = LeReader(directory)
        val mountPrefix = PathUtil.mountPrefix(r.fstring())

        val dirCount = r.i32()
        if (dirCount < 0 || dirCount > 10_000_000) throw ParseException("The directory index is corrupt.")
        val dirName = IntArray(dirCount)
        val dirFirstChild = IntArray(dirCount)
        val dirNextSibling = IntArray(dirCount)
        val dirFirstFile = IntArray(dirCount)
        for (i in 0 until dirCount) {
            dirName[i] = r.i32()
            dirFirstChild[i] = r.i32()
            dirNextSibling[i] = r.i32()
            dirFirstFile[i] = r.i32()
        }

        val fileCount = r.i32()
        if (fileCount < 0 || fileCount > 50_000_000) throw ParseException("The directory index is corrupt.")
        val fileName = IntArray(fileCount)
        val fileNext = IntArray(fileCount)
        val fileUserData = IntArray(fileCount)
        for (i in 0 until fileCount) {
            fileName[i] = r.i32()
            fileNext[i] = r.i32()
            fileUserData[i] = r.i32()
        }

        val stringCount = r.i32()
        if (stringCount < 0 || stringCount > 100_000_000) throw ParseException("The directory index is corrupt.")
        val strings = Array(stringCount) { r.fstring() }

        if (dirCount == 0) return

        val stackIndex = ArrayList<Int>()
        val stackPrefix = ArrayList<String>()
        stackIndex.add(0)
        stackPrefix.add(mountPrefix)
        var visited = 0

        while (stackIndex.isNotEmpty()) {
            val d = stackIndex.removeAt(stackIndex.size - 1)
            val prefix = stackPrefix.removeAt(stackPrefix.size - 1)
            visited++
            if (visited > dirCount) throw ParseException("The directory index is corrupt (loop detected).")

            var f = dirFirstFile[d]
            var fileSteps = 0
            while (f != NO_INDEX) {
                fileSteps++
                if (f < 0 || f >= fileCount || fileSteps > fileCount) throw ParseException("The directory index is corrupt (bad file link).")
                val nameIndex = fileName[f]
                if (nameIndex < 0 || nameIndex >= stringCount) throw ParseException("The directory index is corrupt (bad name).")
                val userData = fileUserData[f]
                val length = if (userData in 0 until entryCount) chunkLength(offsetLengths, userData) else null
                emitter.add(makeAsset(prefix + strings[nameIndex], length, null, req.container.path, encrypted))
                f = fileNext[f]
            }

            var c = dirFirstChild[d]
            var childSteps = 0
            while (c != NO_INDEX) {
                childSteps++
                if (c < 0 || c >= dirCount || childSteps > dirCount) throw ParseException("The directory index is corrupt (bad folder link).")
                val nameIndex = dirName[c]
                if (nameIndex < 0 || nameIndex >= stringCount) throw ParseException("The directory index is corrupt (bad name).")
                stackIndex.add(c)
                stackPrefix.add(prefix + strings[nameIndex] + "/")
                c = dirNextSibling[c]
            }
        }
    }

    /** FIoOffsetAndLength: 5 bytes offset then 5 bytes length, both big-endian. */
    private fun chunkLength(offsetLengths: ByteArray, index: Int): Long {
        val base = index * 10 + 5
        var v = 0L
        for (k in 0 until 5) v = (v shl 8) or (offsetLengths[base + k].toLong() and 0xFF)
        return v
    }
}
