package com.kdbroskii.fmodelmobile.parser

import com.kdbroskii.fmodelmobile.data.AssetMetadata
import com.kdbroskii.fmodelmobile.data.AssetProcessingStage
import com.kdbroskii.fmodelmobile.data.ContainerLoadState
import com.kdbroskii.fmodelmobile.data.DetectedContainer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** The archive is damaged, encrypted with a key we do not have, or uses a format we do not read. */
class ParseException(message: String) : Exception(message)

/** Random access to the bytes of one file, wherever it lives (FTP now, local storage later). */
interface ByteSource {
    val size: Long
    suspend fun read(offset: Long, length: Int): ByteArray
}

class MemoryByteSource(private val data: ByteArray) : ByteSource {
    override val size: Long get() = data.size.toLong()

    override suspend fun read(offset: Long, length: Int): ByteArray {
        if (offset < 0 || offset > data.size) throw IOException("Read outside of data")
        val end = minOf(data.size.toLong(), offset + length).toInt()
        return data.copyOfRange(offset.toInt(), end)
    }
}

class FileByteSource(private val file: File) : ByteSource {
    override val size: Long get() = file.length()

    override suspend fun read(offset: Long, length: Int): ByteArray {
        RandomAccessFile(file, "r").use { raf ->
            if (offset < 0 || offset > raf.length()) throw IOException("Read outside of file")
            raf.seek(offset)
            val n = minOf(length.toLong(), raf.length() - offset).toInt()
            val buffer = ByteArray(n)
            raf.readFully(buffer)
            return buffer
        }
    }
}

const val MAX_INDEX_BYTES: Long = 128L * 1024 * 1024
private const val READ_CHUNK = 16 * 1024 * 1024

/** Reads exactly [length] bytes in bounded chunks. Refuses ranges that would exhaust memory. */
suspend fun ByteSource.readFully(offset: Long, length: Long, maxBytes: Long = MAX_INDEX_BYTES): ByteArray {
    if (length < 0 || offset < 0 || offset + length > size) {
        throw ParseException("An index range points outside the file (the archive is corrupt or in an unsupported format).")
    }
    if (length > maxBytes) {
        throw ParseException("This archive's index is ${length / (1024 * 1024)} MB, too large to load safely on this device.")
    }
    val out = ByteArray(length.toInt())
    var done = 0
    while (done < out.size) {
        val n = minOf(READ_CHUNK, out.size - done)
        val part = read(offset + done, n)
        if (part.size != n) throw IOException("The file ended unexpectedly while reading.")
        System.arraycopy(part, 0, out, done, n)
        done += n
        currentCoroutineContext().ensureActive()
    }
    return out
}

/** Little-endian cursor over a byte array, matching Unreal's serialization. */
class LeReader(private val buf: ByteBuffer) {
    constructor(bytes: ByteArray) : this(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN))

    val remaining: Int get() = buf.remaining()

    fun u8(): Int = buf.get().toInt() and 0xFF
    fun i32(): Int = buf.getInt()
    fun u32(): Long = buf.getInt().toLong() and 0xFFFFFFFFL
    fun i64(): Long = buf.getLong()

    fun skip(n: Int) {
        if (n < 0 || n > buf.remaining()) throw ParseException("The archive index is corrupt (read past its end).")
        buf.position(buf.position() + n)
    }

    fun bytes(n: Int): ByteArray {
        if (n < 0 || n > buf.remaining()) throw ParseException("The archive index is corrupt (read past its end).")
        val out = ByteArray(n)
        buf.get(out)
        return out
    }

    /** Unreal FString: int32 length, then ANSI (positive) or UTF-16 (negative) characters including a NUL. */
    fun fstring(): String {
        val len = i32()
        if (len == 0) return ""
        if (len > 0) {
            if (len > MAX_STRING) throw ParseException("The archive index is corrupt (bad string length).")
            val b = bytes(len)
            return String(b, 0, len - 1, Charsets.UTF_8)
        }
        if (len < -MAX_STRING) throw ParseException("The archive index is corrupt (bad string length).")
        val chars = -len
        val b = bytes(chars * 2)
        return String(b, 0, (chars - 1) * 2, Charsets.UTF_16LE)
    }

    private companion object {
        const val MAX_STRING = 16384
    }
}

/** Supplies the AES key for an encrypted container, if the user has configured one. */
interface KeyProvider {
    fun keyFor(guid: String?): ByteArray?
}

object NoKeys : KeyProvider {
    override fun keyFor(guid: String?): ByteArray? = null
}

class StaticKeyProvider(private val key: ByteArray?) : KeyProvider {
    override fun keyFor(guid: String?): ByteArray? = key
}

object AesKeys {
    /** Accepts 64 hex characters (optionally prefixed with 0x) or a base64 encoded 32-byte key. */
    fun parse(text: String): ByteArray? {
        val s = text.trim().removePrefix("0x").removePrefix("0X")
        if (s.isEmpty()) return null
        if (s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return ByteArray(32) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }
        return try {
            val decoded = java.util.Base64.getDecoder().decode(s)
            if (decoded.size == 32) decoded else null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** Unreal encrypts indexes with AES-256 in ECB mode, 16-byte blocks. */
    fun decryptEcb(data: ByteArray, key: ByteArray): ByteArray {
        if (data.size % 16 != 0) throw ParseException("The encrypted index size is not a multiple of 16 bytes.")
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(data)
    }
}

sealed class ParseResult {
    data class Indexed(val assetCount: Int, val note: String? = null) : ParseResult()
    data class RequiresEncryptionKey(val message: String) : ParseResult()
    data class Unsupported(val message: String) : ParseResult()
    data class Error(val message: String) : ParseResult()
}

/** Receives indexed assets in bounded batches, so a huge archive never sits fully in memory. */
interface AssetSink {
    suspend fun accept(batch: List<AssetMetadata>)
}

class ParseRequest(
    val container: DetectedContainer,
    val source: ByteSource,
    val sink: AssetSink,
    val onStage: (ContainerLoadState, String?) -> Unit = { _, _ -> }
)

interface UnrealParser {
    suspend fun indexContainer(request: ParseRequest): ParseResult
}

internal class BatchEmitter(private val request: ParseRequest, private val batchSize: Int = 2000) {
    private var batch = ArrayList<AssetMetadata>(batchSize)
    var count: Int = 0
        private set

    suspend fun add(asset: AssetMetadata) {
        batch.add(asset)
        count++
        if (batch.size >= batchSize) flush()
    }

    suspend fun flush() {
        if (batch.isEmpty()) return
        val out = batch
        batch = ArrayList(batchSize)
        request.sink.accept(out)
        request.onStage(ContainerLoadState.PARSING, "$count files indexed")
        currentCoroutineContext().ensureActive()
    }
}

internal object PathUtil {
    /** "../../../Game/" -> "Game/", "../../../" -> "". */
    fun mountPrefix(mount: String): String {
        var s = mount.replace('\\', '/')
        while (s.startsWith("../")) s = s.substring(3)
        s = s.trimStart('/')
        if (s == "..") s = ""
        if (s.isNotEmpty() && !s.endsWith("/")) s += "/"
        return s
    }

    fun join(prefix: String, dir: String, name: String): String {
        val d = dir.trim('/')
        val sb = StringBuilder(prefix.length + d.length + name.length + 2)
        sb.append(prefix)
        if (d.isNotEmpty()) {
            sb.append(d)
            sb.append('/')
        }
        sb.append(name)
        return sb.toString()
    }
}

/**
 * File-type labels come from the file extension only. The index says nothing about the Unreal
 * class inside a .uasset, so none is claimed.
 */
internal object AssetTypes {
    fun fromExtension(ext: String?): String? = when (ext) {
        null -> null
        "uasset" -> "Package (.uasset)"
        "umap" -> "Map (.umap)"
        "uexp" -> "Package data (.uexp)"
        "ubulk" -> "Bulk data (.ubulk)"
        "uptnl" -> "Optional bulk data (.uptnl)"
        "locres" -> "Localization (.locres)"
        "locmeta" -> "Localization meta (.locmeta)"
        "ini" -> "Config (.ini)"
        "json" -> "JSON"
        "txt" -> "Text"
        "xml" -> "XML"
        "ushaderbytecode" -> "Shader cache"
        "upipelinecache" -> "Pipeline cache"
        "bnk" -> "Audio bank (.bnk)"
        "wem" -> "Audio (.wem)"
        "ogg", "wav", "mp3" -> "Audio (.$ext)"
        "png", "jpg", "jpeg", "tga", "dds", "bmp" -> "Image (.$ext)"
        "usmap" -> "Mappings (.usmap)"
        "uplugin", "uproject" -> "Project descriptor"
        else -> ".$ext"
    }
}

internal fun makeAsset(
    path: String,
    size: Long?,
    compressed: Long?,
    containerPath: String,
    encrypted: Boolean
): AssetMetadata {
    val name = path.substringAfterLast('/')
    val ext = name.substringAfterLast('.', "").lowercase().ifEmpty { null }
    val baseName = if (ext != null && name.length > ext.length + 1) name.substring(0, name.length - ext.length - 1) else name
    return AssetMetadata(
        internalPath = path,
        assetName = baseName,
        extension = ext,
        assetType = AssetTypes.fromExtension(ext),
        originalSize = size,
        compressedSize = compressed,
        containerSource = containerPath,
        stage = AssetProcessingStage.INDEXED,
        requiresEncryptionKey = encrypted
    )
}
