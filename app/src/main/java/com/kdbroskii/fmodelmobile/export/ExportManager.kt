package com.kdbroskii.fmodelmobile.export

import android.content.Context
import android.net.Uri
import com.kdbroskii.fmodelmobile.data.AssetRepository
import com.kdbroskii.fmodelmobile.data.DetectedGame
import com.kdbroskii.fmodelmobile.database.IndexedAssetEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.Writer

enum class ExportFormat(val extension: String, val mimeType: String) {
    JSON("json", "application/json"),
    CSV("csv", "text/csv"),
    TXT("txt", "text/plain")
}

sealed class ExportResult {
    data class Success(val assetCount: Long) : ExportResult()
    data class Failure(val message: String) : ExportResult()
}

/** Writes a game's indexed asset list one row at a time, so even huge games export without loading everything. */
interface MetadataWriter {
    fun begin(w: Writer, gameName: String, folder: String)
    fun asset(w: Writer, a: IndexedAssetEntity, index: Long)
    fun end(w: Writer)
}

private fun jsonString(value: String?): String {
    if (value == null) return "null"
    val sb = StringBuilder(value.length + 2)
    sb.append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(String.format("\\u%04x", ch.code)) else sb.append(ch)
        }
    }
    sb.append('"')
    return sb.toString()
}

object JsonExporter : MetadataWriter {
    override fun begin(w: Writer, gameName: String, folder: String) {
        w.write("{\n  \"game\": ${jsonString(gameName)},\n  \"folder\": ${jsonString(folder)},\n  \"assets\": [")
    }

    override fun asset(w: Writer, a: IndexedAssetEntity, index: Long) {
        if (index > 0) w.write(",")
        w.write(
            "\n    {\"name\": ${jsonString(a.assetName)}, \"path\": ${jsonString(a.internalPath)}, " +
                "\"extension\": ${jsonString(a.extension)}, \"type\": ${jsonString(a.assetType)}, " +
                "\"size\": ${a.originalSize ?: "null"}, \"compressedSize\": ${a.compressedSize ?: "null"}, " +
                "\"container\": ${jsonString(a.containerSource.substringAfterLast('/'))}, " +
                "\"status\": ${jsonString(a.stage.lowercase())}}"
        )
    }

    override fun end(w: Writer) {
        w.write("\n  ]\n}\n")
    }
}

object CsvExporter : MetadataWriter {
    private fun field(value: String?): String {
        val v = value ?: ""
        return "\"" + v.replace("\"", "\"\"") + "\""
    }

    override fun begin(w: Writer, gameName: String, folder: String) {
        w.write("name,path,extension,type,size,compressedSize,container,status\n")
    }

    override fun asset(w: Writer, a: IndexedAssetEntity, index: Long) {
        w.write(
            listOf(
                field(a.assetName), field(a.internalPath), field(a.extension), field(a.assetType),
                (a.originalSize?.toString() ?: ""), (a.compressedSize?.toString() ?: ""),
                field(a.containerSource.substringAfterLast('/')), field(a.stage.lowercase())
            ).joinToString(",")
        )
        w.write("\n")
    }

    override fun end(w: Writer) {}
}

object TextExporter : MetadataWriter {
    override fun begin(w: Writer, gameName: String, folder: String) {
        w.write("FModel Mobile asset index\nGame: $gameName\nFolder: $folder\n")
        w.write("Note: this lists files found in the archive indexes. Asset contents are not decoded.\n\n")
    }

    override fun asset(w: Writer, a: IndexedAssetEntity, index: Long) {
        w.write(a.internalPath)
        w.write("\n  type: ${a.assetType ?: "unknown"}  size: ${a.originalSize ?: "unknown"}  container: ${a.containerSource.substringAfterLast('/')}\n")
    }

    override fun end(w: Writer) {}
}

/** Exports go to a location the user picked through the system file picker (Storage Access Framework). */
class ExportManager(private val context: Context, private val assets: AssetRepository) {

    suspend fun exportGame(uri: Uri, format: ExportFormat, game: DetectedGame): ExportResult =
        withContext(Dispatchers.IO) {
            try {
                val output = context.contentResolver.openOutputStream(uri, "w")
                    ?: return@withContext ExportResult.Failure("Could not open the chosen location for writing.")
                val writer: MetadataWriter = when (format) {
                    ExportFormat.JSON -> JsonExporter
                    ExportFormat.CSV -> CsvExporter
                    ExportFormat.TXT -> TextExporter
                }
                var written = 0L
                output.bufferedWriter(Charsets.UTF_8).use { w ->
                    writer.begin(w, game.displayName, game.folderPath)
                    var after = 0L
                    while (true) {
                        val page = assets.pageForGame(game.folderPath, after, 2000)
                        if (page.isEmpty()) break
                        for (a in page) {
                            writer.asset(w, a, written)
                            written++
                        }
                        after = page[page.size - 1].id
                        currentCoroutineContext().ensureActive()
                    }
                    writer.end(w)
                }
                ExportResult.Success(written)
            } catch (e: IOException) {
                ExportResult.Failure("Export failed: ${e.message}")
            } catch (e: SecurityException) {
                ExportResult.Failure("Export failed: no permission to write to that location.")
            }
        }

    fun suggestedFileName(game: DetectedGame, format: ExportFormat): String {
        val safe = game.displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return "FModel-$safe-assets.${format.extension}"
    }
}
