package app.fmodel.mobile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import java.io.IOException

data class ContainerFinding(val name: String, val path: String, val sizeBytes: Long, val extension: String)
data class ScanSummary(val findings: List<ContainerFinding>, val directoriesVisited: Int, val filesChecked: Int)

/** Read-only scanner: connects and lists metadata; never writes to the FTP server. */
class FtpContainerScanner {
    suspend fun scan(host: String, port: Int, username: String, password: String,
                     startPath: String, maxDepth: Int = 8, maxEntries: Int = 20_000): ScanSummary =
        withContext(Dispatchers.IO) {
            require(host.isNotBlank()) { "Enter the PS4 IP address." }
            require(port in 1..65535) { "Enter a valid FTP port." }
            require(startPath.startsWith("/")) { "Start path must begin with /." }

            val ftp = FTPClient().apply {
                connectTimeout = 8_000
                defaultTimeout = 8_000
                dataTimeout = 8_000
            }
            val matches = mutableListOf<ContainerFinding>()
            val pending = ArrayDeque<Pair<String, Int>>()
            val visited = HashSet<String>()
            pending.add(startPath to 0)
            var directoriesVisited = 0
            var filesChecked = 0

            try {
                ftp.connect(host, port)
                if (!ftp.login(username.ifBlank { "anonymous" }, password))
                    throw IOException("FTP login rejected. Check the connection settings.")
                ftp.enterLocalPassiveMode()
                ftp.setFileType(FTP.BINARY_FILE_TYPE)

                while (pending.isNotEmpty() && filesChecked < maxEntries) {
                    val (directory, depth) = pending.removeFirst()
                    if (!visited.add(directory)) continue
                    val entries = ftp.listFiles(directory)
                    directoriesVisited++

                    for (entry in entries) {
                        if (filesChecked >= maxEntries) break
                        val name = entry.name ?: continue
                        if (name == "." || name == ".." || name.isBlank()) continue
                        val fullPath = directory.trimEnd('/') + "/" + name
                        if (entry.isDirectory) {
                            if (depth < maxDepth) pending.add(fullPath to depth + 1)
                        } else if (entry.isFile) {
                            filesChecked++
                            val ext = name.substringAfterLast('.', "").lowercase()
                            if (ext in CONTAINER_EXTENSIONS) {
                                matches += ContainerFinding(name, fullPath, entry.size, ext)
                            }
                        }
                    }
                }
                ScanSummary(matches.sortedBy { it.path.lowercase() }, directoriesVisited, filesChecked)
            } finally {
                if (ftp.isConnected) {
                    try { ftp.logout() } catch (_: Exception) { }
                    try { ftp.disconnect() } catch (_: Exception) { }
                }
            }
        }

    companion object {
        private val CONTAINER_EXTENSIONS = setOf("pak", "utoc", "ucas")
    }
}
