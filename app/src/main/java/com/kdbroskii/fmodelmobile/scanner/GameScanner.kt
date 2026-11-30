package com.kdbroskii.fmodelmobile.scanner

import com.kdbroskii.fmodelmobile.data.DetectedContainer
import com.kdbroskii.fmodelmobile.data.DetectedGame
import com.kdbroskii.fmodelmobile.data.FtpEntry
import com.kdbroskii.fmodelmobile.data.GameIdentity
import com.kdbroskii.fmodelmobile.data.ScanStatus
import com.kdbroskii.fmodelmobile.ftp.FtpFileBrowser
import com.kdbroskii.fmodelmobile.ftp.FtpListResult
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Walks a folder on the PS4 (read-only listings), finds .pak / .utoc / .ucas files and groups
 * them into games. A game is the nearest parent folder containing sce_sys/param.sfo; if there is
 * none, the first folder under the scan root.
 */
class GameScanner(
    private val browser: FtpFileBrowser,
    private val identifier: GameIdentifier
) {

    sealed class ScanProgress {
        data class Scanning(val currentPath: String, val directories: Int, val containersFound: Int) : ScanProgress()
        data class Identifying(val message: String) : ScanProgress()
        data class Completed(val gameCount: Int, val containerCount: Int, val warnings: List<String>) : ScanProgress()
        data class Failed(val message: String) : ScanProgress()
        object Cancelled : ScanProgress()
    }

    suspend fun scan(
        rootPath: String,
        maxDepth: Int = 8,
        maxDirectories: Int = 20_000,
        onProgress: (ScanProgress) -> Unit = {}
    ): List<DetectedGame> {
        val root = rootPath.trim().trimEnd('/').ifEmpty { "/" }
        val found = ArrayList<FtpEntry>()
        val warnings = ArrayList<String>()
        val stackPaths = ArrayList<String>()
        val stackDepths = ArrayList<Int>()
        stackPaths.add(root)
        stackDepths.add(0)
        var directories = 0

        while (stackPaths.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val path = stackPaths.removeAt(stackPaths.size - 1)
            val depth = stackDepths.removeAt(stackDepths.size - 1)
            if (directories >= maxDirectories) {
                warnings.add("Stopped after $maxDirectories folders. Scan a narrower folder for complete results.")
                break
            }
            directories++
            onProgress(ScanProgress.Scanning(path, directories, found.size))

            val result = browser.listDirectory(path)
            if (result is FtpListResult.Failure) {
                if (path == root) {
                    onProgress(ScanProgress.Failed(result.message))
                    return emptyList()
                }
                warnings.add(result.message)
                continue
            }
            if (result is FtpListResult.Success) {
                for (entry in result.entries) {
                    if (entry.isDirectory && !entry.isSymbolicLink) {
                        if (depth < maxDepth && entry.name != "sce_sys") {
                            stackPaths.add(entry.fullPath)
                            stackDepths.add(depth + 1)
                        }
                    } else if (UnrealContainerDetector.isContainerFile(entry)) {
                        found.add(entry)
                    }
                }
            }
        }
        if (stackPaths.isNotEmpty() && directories < maxDirectories) {
            warnings.add("Some folders were skipped.")
        }

        onProgress(ScanProgress.Identifying("Identifying games..."))
        val groups = LinkedHashMap<String, ArrayList<FtpEntry>>()
        val identities = HashMap<String, GameIdentity>()
        for (entry in found) {
            currentCoroutineContext().ensureActive()
            val parent = entry.fullPath.substringBeforeLast('/', "").ifEmpty { "/" }
            val hit = identifier.findGameRoot(parent)
            val key = hit?.first ?: fallbackGroup(root, parent)
            if (hit != null) identities[key] = hit.second
            groups.getOrPut(key) { ArrayList() }.add(entry)
        }

        val games = ArrayList<DetectedGame>(groups.size)
        var containerCount = 0
        for ((folder, entries) in groups) {
            val containers = ArrayList<DetectedContainer>(entries.size)
            for (e in entries) {
                val c = UnrealContainerDetector.toDetectedContainer(e) ?: continue
                containers.add(c.copy(gameFolder = folder))
            }
            containerCount += containers.size
            games.add(
                DetectedGame(
                    folderName = folder.substringAfterLast('/').ifEmpty { folder },
                    folderPath = folder,
                    identity = identities[folder],
                    containers = containers,
                    scanStatus = ScanStatus.SCANNED
                )
            )
        }
        onProgress(ScanProgress.Completed(games.size, containerCount, warnings))
        return games
    }

    private fun fallbackGroup(root: String, parent: String): String {
        if (parent == root) return root
        val base = root.trimEnd('/')
        val relative = parent.removePrefix(base).trimStart('/')
        val first = relative.substringBefore('/')
        return if (first.isEmpty()) root else "$base/$first"
    }
}
