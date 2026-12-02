package com.kdbroskii.fmodelmobile.parser

import com.kdbroskii.fmodelmobile.data.AssetMetadata
import com.kdbroskii.fmodelmobile.data.ContainerLoadState
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal const val PAK_MAGIC: Int = 0x5A6F12E1
private const val MAX_ENTRIES = 20_000_000

internal class PakFooter(
    val version: Int,
    val indexOffset: Long,
    val indexSize: Long,
    val encryptedIndex: Boolean,
    val keyGuid: String?,
    val frozen: Boolean,
    val compressionNames: List<String>
)

internal class PakEntry(
    val offset: Long,
    val size: Long,
    val uncompressedSize: Long,
    val compressionIndex: Int,
    val encrypted: Boolean,
    val deleted: Boolean
)

/**
 * Finds the pak footer in the last bytes of the file. The footer grows with each pak version
 * (v7 adds a key GUID, v8 adds compression-method names, v9 a frozen flag), so instead of
 * guessing a size we locate the magic number and read the fields around it.
 */
internal fun findPakFooter(tail: ByteArray, fileSize: Long): PakFooter? {
    if (tail.size < 44) return null
    val bb = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
    var m = tail.size - 44
    while (m >= 0) {
        if (bb.getInt(m) == PAK_MAGIC) {
            val version = bb.getInt(m + 4)
            val indexOffset = bb.getLong(m + 8)
            val indexSize = bb.getLong(m + 16)
            if (version in 1..12 && indexOffset >= 0 && indexSize > 0 && indexOffset + indexSize <= fileSize) {
                val encrypted = version >= 4 && m >= 1 && tail[m - 1].toInt() != 0
                val guid = if (version >= 7 && m >= 17) {
                    val sb = StringBuilder()
                    for (i in (m - 17) until (m - 1)) sb.append(String.format("%02x", tail[i].toInt() and 0xFF))
                    sb.toString()
                } else null
                var after = m + 44
                var frozen = false
                if (version == 9 && after < tail.size) {
                    frozen = tail[after].toInt() != 0
                    after += 1
                }
                val names = ArrayList<String>()
                if (version >= 8) {
                    var p = after
                    while (p + 32 <= tail.size) {
                        var e = p
                        while (e < p + 32 && tail[e] != 0.toByte()) e++
                        names.add(String(tail, p, e - p, Charsets.US_ASCII))
                        p += 32
                    }
                }
                return PakFooter(version, indexOffset, indexSize, encrypted, guid, frozen, names)
            }
        }
        m--
    }
    return null
}

/** Name of the compression method an entry uses, or null when it is stored uncompressed. */
internal fun compressionNameFor(footer: PakFooter, index: Int): String? {
    if (index == 0) return null
    return footer.compressionNames.getOrNull(index - 1)
        ?: if (index == 1) "Zlib" else "Unknown($index)"
}

/** Reads the file table of Unreal Engine .pak archives (versions 1 to 11). Index only: no file contents are decoded. */
class PakParser(private val keys: KeyProvider = NoKeys) : UnrealParser {

    override suspend fun indexContainer(request: ParseRequest): ParseResult = try {
        doIndex(request)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ParseException) {
        ParseResult.Error(e.message ?: "The archive could not be read.")
    } catch (e: IOException) {
        ParseResult.Error("Could not read from the PS4: ${e.message}")
    } catch (e: RuntimeException) {
        ParseResult.Error("The archive index is malformed or uses an unsupported layout (${e.javaClass.simpleName}).")
    }

    private suspend fun doIndex(req: ParseRequest): ParseResult {
        val src = req.source
        val fileSize = src.size
        if (fileSize < 44) throw ParseException("The file is too small to be a .pak archive.")

        req.onStage(ContainerLoadState.LOADING, "Reading footer")
        val tailLen = minOf(fileSize, 512L).toInt()
        val tail = src.read(fileSize - tailLen, tailLen)
        if (tail.size != tailLen) throw IOException("Could not read the end of the file.")
        val footer = findPakFooter(tail, fileSize)
            ?: throw ParseException("No valid .pak footer found. This is not a pak file, or it uses an unsupported version.")

        if (footer.version > 11) {
            return ParseResult.Unsupported("Pak version ${footer.version} is newer than this app understands (up to 11).")
        }
        if (footer.frozen) {
            return ParseResult.Unsupported("Frozen (memory-image) pak indexes are not supported.")
        }

        var key: ByteArray? = null
        if (footer.encryptedIndex) {
            key = keys.keyFor(footer.keyGuid)
                ?: return ParseResult.RequiresEncryptionKey("The index of this pak is encrypted. Enter its AES key in Settings.")
        }

        req.onStage(ContainerLoadState.INDEXING, "Reading index (${footer.indexSize / 1024} KB)")
        var index = src.readFully(footer.indexOffset, footer.indexSize)
        if (key != null) {
            index = AesKeys.decryptEcb(index, key)
            if (!probeIndex(index)) {
                return ParseResult.RequiresEncryptionKey("The configured AES key did not decrypt this pak. Check the key in Settings.")
            }
        } else if (!probeIndex(index)) {
            throw ParseException("The pak index looks corrupt.")
        }

        req.onStage(ContainerLoadState.PARSING, "Reading file list")
        val emitter = BatchEmitter(req)
        if (footer.version >= 10) {
            indexWithDirectory(req, footer, index, key, emitter)
        } else {
            indexLegacy(req, footer, index, emitter)
        }
        emitter.flush()
        return ParseResult.Indexed(emitter.count)
    }

    private fun probeIndex(index: ByteArray): Boolean = try {
        val r = LeReader(index)
        r.fstring()
        val n = r.i32()
        n in 0..MAX_ENTRIES
    } catch (e: ParseException) {
        false
    } catch (e: RuntimeException) {
        false
    }

    private fun assetFor(req: ParseRequest, footer: PakFooter, path: String, entry: PakEntry): AssetMetadata =
        makeAsset(
            path,
            entry.uncompressedSize,
            if (entry.compressionIndex != 0) entry.size else null,
            req.container.path,
            entry.encrypted
        ).copy(
            dataOffset = entry.offset,
            compression = compressionNameFor(footer, entry.compressionIndex)
        )

    /** Versions 1-9: the index is a flat list of (file name, entry). */
    private suspend fun indexLegacy(req: ParseRequest, footer: PakFooter, index: ByteArray, emitter: BatchEmitter) {
        val r = LeReader(index)
        val prefix = PathUtil.mountPrefix(r.fstring())
        val count = r.i32()
        if (count < 0 || count > MAX_ENTRIES) throw ParseException("The pak index is corrupt (bad entry count).")
        for (i in 0 until count) {
            val name = r.fstring()
            val entry = readLegacyEntry(r, footer.version)
            if (entry.deleted) continue
            emitter.add(assetFor(req, footer, PathUtil.join(prefix, "", name), entry))
        }
    }

    /** Versions 10-11: a compact entry table plus a "full directory index" that carries the file names. */
    private suspend fun indexWithDirectory(
        req: ParseRequest,
        footer: PakFooter,
        primary: ByteArray,
        key: ByteArray?,
        emitter: BatchEmitter
    ) {
        val r = LeReader(primary)
        val prefix = PathUtil.mountPrefix(r.fstring())
        val numEntries = r.i32()
        if (numEntries < 0 || numEntries > MAX_ENTRIES) throw ParseException("The pak index is corrupt (bad entry count).")
        r.skip(8) // path hash seed
        val hasPathHash = r.i32() != 0
        if (hasPathHash) r.skip(8 + 8 + 20)
        val hasFullDirectory = r.i32() != 0
        var directoryOffset = 0L
        var directorySize = 0L
        if (hasFullDirectory) {
            directoryOffset = r.i64()
            directorySize = r.i64()
            r.skip(20)
        }
        val encodedSize = r.i32()
        if (encodedSize < 0 || encodedSize > r.remaining) throw ParseException("The pak index is corrupt (bad entry table).")
        val encoded = r.bytes(encodedSize)
        val filesNum = r.i32()
        if (filesNum < 0 || filesNum > MAX_ENTRIES) throw ParseException("The pak index is corrupt (bad file table).")
        val files = ArrayList<PakEntry>()
        for (i in 0 until filesNum) files.add(readLegacyEntry(r, footer.version))

        if (!hasFullDirectory) {
            throw ParseException("This pak has only a hashed path index, so its file names cannot be listed.")
        }

        var directory = req.source.readFully(directoryOffset, directorySize)
        if (key != null) directory = AesKeys.decryptEcb(directory, key)
        val d = LeReader(directory)
        val dirCount = d.i32()
        if (dirCount < 0 || dirCount > 5_000_000) throw ParseException("The pak directory index is corrupt.")
        for (di in 0 until dirCount) {
            val dirName = d.fstring()
            val fileCount = d.i32()
            if (fileCount < 0 || fileCount > MAX_ENTRIES) throw ParseException("The pak directory index is corrupt.")
            for (fi in 0 until fileCount) {
                val fileName = d.fstring()
                val location = d.i32()
                val entry: PakEntry? = if (location >= 0) decodeEncodedEntry(encoded, location) else files.getOrNull(-(location + 1))
                if (entry == null || entry.deleted) continue
                emitter.add(assetFor(req, footer, PathUtil.join(prefix, dirName, fileName), entry))
            }
        }
    }

    /** Full (unpacked) FPakEntry record as stored in pre-v10 indexes. */
    private fun readLegacyEntry(r: LeReader, version: Int): PakEntry {
        val offset = r.i64()
        val size = r.i64()
        val uncompressed = r.i64()
        val compression = r.i32()
        if (version <= 1) r.skip(8) // timestamp
        r.skip(20) // SHA-1
        var encrypted = false
        var deleted = false
        if (version >= 3) {
            if (compression != 0) {
                val blocks = r.i32()
                if (blocks < 0 || blocks > 1_000_000) throw ParseException("The pak index is corrupt (bad compression block table).")
                r.skip(blocks * 16)
            }
            val flags = r.u8()
            encrypted = (flags and 1) != 0
            deleted = (flags and 2) != 0
            r.skip(4) // compression block size
        }
        return PakEntry(offset, size, uncompressed, compression, encrypted, deleted)
    }

    /** Bit-packed FPakEntry used by v10+ (see FPakFile::DecodePakEntry in Unreal Engine). */
    private fun decodeEncodedEntry(encoded: ByteArray, offset: Int): PakEntry {
        if (offset < 0 || offset + 4 > encoded.size) throw ParseException("The pak index is corrupt (bad entry offset).")
        val bb = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(offset)
        val value = bb.getInt().toLong() and 0xFFFFFFFFL
        val compression = ((value shr 23) and 0x3F).toInt()
        val encrypted = (value and (1L shl 22)) != 0L
        if ((value and 0x3F) == 0x3FL) bb.getInt() // explicit compression block size
        val offset32 = (value and (1L shl 31)) != 0L
        val uncompressed32 = (value and (1L shl 30)) != 0L
        val size32 = (value and (1L shl 29)) != 0L
        val entryOffset = if (offset32) bb.getInt().toLong() and 0xFFFFFFFFL else bb.getLong()
        val uncompressed = if (uncompressed32) bb.getInt().toLong() and 0xFFFFFFFFL else bb.getLong()
        val size = if (compression != 0) {
            if (size32) bb.getInt().toLong() and 0xFFFFFFFFL else bb.getLong()
        } else {
            uncompressed
        }
        return PakEntry(entryOffset, size, uncompressed, compression, encrypted, false)
    }
}
