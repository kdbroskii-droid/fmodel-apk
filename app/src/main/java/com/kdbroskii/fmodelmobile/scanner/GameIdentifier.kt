package com.kdbroskii.fmodelmobile.scanner

import com.kdbroskii.fmodelmobile.data.GameIdentity
import com.kdbroskii.fmodelmobile.ftp.FtpConnectionManager
import com.kdbroskii.fmodelmobile.ftp.FtpFileBrowser
import com.kdbroskii.fmodelmobile.ftp.FtpListResult
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads the title id, name and version from a PS4 param.sfo file. */
object SfoParser {

    fun parse(bytes: ByteArray): Map<String, String>? {
        if (bytes.size < 20) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bb.getInt(0) != 0x46535000) return null // "\0PSF"
        val keyTable = bb.getInt(8)
        val dataTable = bb.getInt(12)
        val count = bb.getInt(16)
        if (count < 0 || count > 4096) return null
        val out = LinkedHashMap<String, String>()
        try {
            for (i in 0 until count) {
                val base = 20 + i * 16
                val keyOffset = bb.getShort(base).toInt() and 0xFFFF
                val format = bb.getShort(base + 2).toInt() and 0xFFFF
                val length = bb.getInt(base + 4)
                val dataOffset = bb.getInt(base + 12)
                val key = cString(bytes, keyTable + keyOffset, Int.MAX_VALUE)
                val start = dataTable + dataOffset
                val value = if (format == 0x0404) {
                    bb.getInt(start).toString()
                } else {
                    cString(bytes, start, length)
                }
                out[key] = value
            }
        } catch (e: RuntimeException) {
            return if (out.isEmpty()) null else out
        }
        return out
    }

    private fun cString(bytes: ByteArray, start: Int, maxLength: Int): String {
        if (start < 0 || start > bytes.size) throw IndexOutOfBoundsException()
        var end = start
        while (end < bytes.size && end - start < maxLength && bytes[end] != 0.toByte()) end++
        return String(bytes, start, end - start, Charsets.UTF_8)
    }
}

/**
 * Finds which folder is the root of an installed game by looking for sce_sys/param.sfo in the
 * folder that holds a container and in its parents, then reads the title from that file.
 */
class GameIdentifier(
    private val browser: FtpFileBrowser,
    private val ftp: FtpConnectionManager
) {
    private val rootCache = HashMap<String, Pair<String, GameIdentity>?>()
    private val identityCache = HashMap<String, GameIdentity?>()

    suspend fun findGameRoot(startDir: String, maxLevels: Int = 10): Pair<String, GameIdentity>? {
        if (rootCache.containsKey(startDir)) return rootCache[startDir]
        var dir = startDir
        var level = 0
        var result: Pair<String, GameIdentity>? = null
        while (level < maxLevels && dir.isNotEmpty() && dir != "/") {
            val identity = identityFor(dir)
            if (identity != null) {
                result = Pair(dir, identity)
                break
            }
            dir = dir.substringBeforeLast('/', "")
            level++
        }
        rootCache[startDir] = result
        return result
    }

    private suspend fun identityFor(dir: String): GameIdentity? {
        if (identityCache.containsKey(dir)) return identityCache[dir]
        val identity = loadIdentity(dir)
        identityCache[dir] = identity
        return identity
    }

    private suspend fun loadIdentity(dir: String): GameIdentity? {
        val listing = browser.listDirectory("$dir/sce_sys")
        if (listing !is FtpListResult.Success) return null
        val sfo = listing.entries.firstOrNull { !it.isDirectory && it.name.equals("param.sfo", ignoreCase = true) }
            ?: return null
        val size = sfo.sizeBytes ?: 0L
        val values = try {
            if (size in 1..1_000_000L) SfoParser.parse(ftp.readRange(sfo.fullPath, 0, size.toInt())) else null
        } catch (e: IOException) {
            null
        }
        return GameIdentity(
            titleId = values?.get("TITLE_ID"),
            displayName = values?.get("TITLE"),
            appVersion = values?.get("APP_VER"),
            installDirectory = dir
        )
    }
}
