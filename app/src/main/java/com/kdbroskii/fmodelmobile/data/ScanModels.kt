package com.kdbroskii.fmodelmobile.data

data class ScanItem(
    val appFolder: String,
    val path: String,
    val fileName: String,
    val sizeBytes: Long?,
    val kind: ContainerKind
)

enum class ContainerKind { PAK, UTOC, UCAS }

data class ScanSummary(
    val items: List<ScanItem>,
    val directoriesVisited: Int,
    val filesChecked: Int,
    val warnings: List<String>
) {
    val appCount: Int get() = items.map { it.appFolder }.distinct().size
}
