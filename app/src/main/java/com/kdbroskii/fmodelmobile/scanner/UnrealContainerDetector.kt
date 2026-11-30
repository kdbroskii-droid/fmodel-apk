package com.kdbroskii.fmodelmobile.scanner

import com.kdbroskii.fmodelmobile.data.ContainerType
import com.kdbroskii.fmodelmobile.data.DetectedContainer
import com.kdbroskii.fmodelmobile.data.FtpEntry
import com.kdbroskii.fmodelmobile.data.extensionToContainerType

/** Recognises Unreal Engine container files by extension. Reads no file contents. */
object UnrealContainerDetector {

    private val recognizedExtensions = setOf("pak", "utoc", "ucas")

    fun isContainerFile(entry: FtpEntry): Boolean {
        if (entry.isDirectory) return false
        val ext = entry.extension?.lowercase() ?: return false
        return ext in recognizedExtensions
    }

    fun toDetectedContainer(entry: FtpEntry): DetectedContainer? {
        if (!isContainerFile(entry)) return null
        val type = extensionToContainerType(entry.extension)
        if (type == ContainerType.UNKNOWN) return null
        return DetectedContainer(
            path = entry.fullPath,
            name = entry.name,
            type = type,
            sizeBytes = entry.sizeBytes,
            modifiedTimestamp = entry.modifiedTimestamp
        )
    }
}
