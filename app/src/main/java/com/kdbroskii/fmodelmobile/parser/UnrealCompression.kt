package com.kdbroskii.fmodelmobile.parser

import net.jpountz.lz4.LZ4Factory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater

/**
 * Small, bounded decompression layer shared by PAK and IoStore extraction.
 * Oodle is reported as unsupported because it requires the separately licensed Oodle SDK.
 */
object UnrealCompression {
    private const val MAX_BLOCK_BYTES = 256 * 1024 * 1024

    fun decompress(method: String?, input: ByteArray, expectedSize: Int): ByteArray {
        if (expectedSize < 0 || expectedSize > MAX_BLOCK_BYTES) {
            throw ExtractException("The decompressed block size is outside the safe limit.")
        }
        if (expectedSize == 0) return ByteArray(0)

        val codec = method?.trim()?.lowercase()?.replace("-", "") ?: "none"
        return when {
            codec.isEmpty() || codec == "none" -> {
                if (input.size != expectedSize) throw ExtractException("An uncompressed block has an unexpected size.")
                input
            }
            codec.startsWith("zlib") -> inflate(input, expectedSize)
            codec.startsWith("lz4") -> lz4(input, expectedSize)
            codec.startsWith("gzip") || codec == "gz" -> gzip(input, expectedSize)
            codec.startsWith("oodle") || codec.startsWith("kraken") ||
                codec.startsWith("mermaid") || codec.startsWith("selkie") -> {
                throw ExtractException("This asset uses Oodle compression. The required Oodle codec is not included in this Android build.")
            }
            else -> throw ExtractException("The compression method \"$method\" is not supported yet.")
        }
    }

    private fun inflate(input: ByteArray, expectedSize: Int): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(input)
            val output = ByteArray(expectedSize)
            var written = 0
            while (written < expectedSize && !inflater.finished()) {
                val count = inflater.inflate(output, written, expectedSize - written)
                if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                written += count
            }
            if (written != expectedSize) throw ExtractException("Zlib decoded $written of $expectedSize expected bytes.")
            return output
        } catch (e: java.util.zip.DataFormatException) {
            throw ExtractException("The Zlib block is damaged (${e.message}).")
        } finally {
            inflater.end()
        }
    }

    private fun lz4(input: ByteArray, expectedSize: Int): ByteArray {
        try {
            val output = ByteArray(expectedSize)
            val written = LZ4Factory.fastestJavaInstance()
                .safeDecompressor()
                .decompress(input, 0, input.size, output, 0, expectedSize)
            if (written != expectedSize) throw ExtractException("LZ4 decoded $written of $expectedSize expected bytes.")
            return output
        } catch (e: ExtractException) {
            throw e
        } catch (e: Exception) {
            throw ExtractException("The LZ4 block is damaged (${e.message ?: e.javaClass.simpleName}).")
        }
    }

    private fun gzip(input: ByteArray, expectedSize: Int): ByteArray {
        try {
            GZIPInputStream(ByteArrayInputStream(input)).use { stream ->
                val output = ByteArrayOutputStream(minOf(expectedSize, 1024 * 1024))
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (total + count > expectedSize) {
                        throw ExtractException("Gzip produced more data than the archive index declared.")
                    }
                    output.write(buffer, 0, count)
                    total += count
                }
                if (total != expectedSize) throw ExtractException("Gzip decoded $total of $expectedSize expected bytes.")
                return output.toByteArray()
            }
        } catch (e: ExtractException) {
            throw e
        } catch (e: Exception) {
            throw ExtractException("The Gzip block is damaged (${e.message ?: e.javaClass.simpleName}).")
        }
    }
}
