package com.kdbroskii.fmodelmobile.ftp

import com.kdbroskii.fmodelmobile.data.FtpEntry
import org.apache.commons.net.ftp.FTPFile
import java.io.IOException

sealed class FtpListResult {
    data class Success(val entries: List<FtpEntry>) : FtpListResult()
    data class Failure(val message: String) : FtpListResult()
}

/** Read-only directory listing over the shared FTP connection. */
class FtpFileBrowser(private val ftp: FtpConnectionManager) {

    /** Common starting points; the user can browse anywhere the FTP server allows. */
    val suggestedStartPaths: List<String> = listOf("/user/app", "/mnt/sandbox", "/user", "/")

    suspend fun listDirectory(path: String): FtpListResult {
        val normalized = normalizePath(path)
        return try {
            val files: Array<FTPFile?> = ftp.useClient { client ->
                val listed: Array<FTPFile?>? = client.listFiles(normalized)
                listed ?: arrayOfNulls<FTPFile>(0)
            }
            val entries = ArrayList<FtpEntry>(files.size)
            for (f in files) {
                if (f == null) continue
                val n: String? = f.name
                if (n.isNullOrEmpty() || n == "." || n == "..") continue
                entries.add(toEntry(f, n, normalized))
            }
            entries.sortWith(compareByDescending<FtpEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
            FtpListResult.Success(entries)
        } catch (e: IOException) {
            FtpListResult.Failure("Could not list \"$path\": ${e.message}")
        }
    }

    private fun normalizePath(path: String): String {
        if (path.isBlank()) return "/"
        return if (path.startsWith("/")) path else "/$path"
    }

    private fun toEntry(f: FTPFile, name: String, parent: String): FtpEntry {
        val full = if (parent.endsWith("/")) parent + name else "$parent/$name"
        val isDir = f.isDirectory
        val ext = if (isDir) null else name.substringAfterLast('.', "").ifBlank { null }
        return FtpEntry(
            name = name,
            fullPath = full,
            isDirectory = isDir,
            sizeBytes = if (f.isFile) f.size else null,
            extension = ext,
            modifiedTimestamp = f.timestamp?.timeInMillis,
            isSymbolicLink = f.isSymbolicLink
        )
    }
}
