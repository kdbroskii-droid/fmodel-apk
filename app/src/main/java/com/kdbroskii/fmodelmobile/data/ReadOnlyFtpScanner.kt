package com.kdbroskii.fmodelmobile.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import java.io.IOException
import java.util.ArrayDeque

data class FtpSettings(
    val host: String,
    val port: Int,
    val username: String,
    val password: String,
    val startPath: String
)

/**
 * Read-only FTP access: this class only connects, logs in, lists directories,
 * and asks the server for file sizes. It never uploads, deletes, renames,
 * changes permissions, or downloads file contents.
 */
class ReadOnlyFtpScanner {
    suspend fun scan(settings: FtpSettings, maxDepth: Int = 8, maxEntries: Int = 12_000): ScanSummary =
        withContext(Dispatchers.IO) {
            require(settings.host.isNotBlank()) { "Enter the PS4 IP address." }
            require(settings.port in 1..65535) { "FTP port must be between 1 and 65535." }
            val ftp = FTPClient()
            ftp.connectTimeout = 8_000
            ftp.defaultTimeout = 8_000
            ftp.dataTimeout = 12_000
            val found = mutableListOf<ScanItem>()
            val warnings = mutableListOf<String>()
            var visited = 0
            var checked = 0
            try {
                ftp.connect(settings.host.trim(), settings.port)
                if (!ftp.login(settings.username.ifBlank { "anonymous" }, settings.password)) {
                    throw IOException("FTP login failed: ${ftp.replyString}")
                }
                ftp.enterLocalPassiveMode()
                ftp.setFileType(FTP.BINARY_FILE_TYPE)
                val root = settings.startPath.ifBlank { "/" }
                val queue = ArrayDeque<Pair<String, Int>>()
                queue.add(root to 0)
                val seen = mutableSetOf<String>()

                while (queue.isNotEmpty() && checked < maxEntries) {
                    val (dir, depth) = queue.removeFirst()
                    if (!seen.add(dir)) continue
                    visited++
                    val entries = try { ftp.listFiles(dir) } catch (e: Exception) {
                        warnings += "Could not list $dir: ${e.message ?: "FTP error"}"
                        continue
                    }
                    for (entry in entries) {
                        if (checked >= maxEntries) break
                        val name = entry.name ?: continue
                        if (name == "." || name == "..") continue
                        checked++
                        val fullPath = dir.trimEnd('/') + "/" + name
                        if (entry.isDirectory) {
                            if (depth < maxDepth) queue.add(fullPath to depth + 1)
                            continue
                        }
                        val kind = when (name.substringAfterLast('.', "").lowercase()) {
                            "pak" -> ContainerKind.PAK
                            "utoc" -> ContainerKind.UTOC
                            "ucas" -> ContainerKind.UCAS
                            else -> null
                        } ?: continue
                        val appFolder = identifyAppFolder(fullPath, root)
                        found += ScanItem(appFolder, fullPath, name,
                            entry.size.takeIf { it >= 0 }, kind)
                    }
                }
                if (checked >= maxEntries) warnings += "Scan limit reached ($maxEntries entries). Narrow the start folder to scan more completely."
                if (queue.isNotEmpty()) warnings += "Some folders were not scanned because the depth limit ($maxDepth) was reached."
                ScanSummary(found.sortedBy { it.appFolder.lowercase() }, visited, checked, warnings)
            } finally {
                if (ftp.isConnected) {
                    try { ftp.logout() } catch (_: Exception) { }
                    try { ftp.disconnect() } catch (_: Exception) { }
                }
            }
        }

    private fun identifyAppFolder(filePath: String, root: String): String {
        val relative = filePath.removePrefix(root.trimEnd('/') + "/")
        return relative.substringBefore('/').ifBlank { "Unknown app folder" }
    }
}
