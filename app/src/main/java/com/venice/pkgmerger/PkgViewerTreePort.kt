package com.venice.pkgmerger

import java.io.IOException
import java.util.LinkedHashMap
import java.util.LinkedHashSet

/**
 * Android port of PkgViewer's PS4 DumpLayout/Ps4Flatten mapping.
 * Logical paths are flattened for browsing; sourcePath keeps the real PKG path
 * so previews and extraction still read from the original Image0/Sc0 entry.
 */
internal object PkgViewerTreePort {
    private data class Candidate(val file: DumpForgeFile, val priority: Int)

    fun adapt(data: DumpForgeInfo): DumpForgeInfo {
        if (!data.platform.equals("PS4", ignoreCase = true)) return data
        if (data.files.none { isLayerPath(it.path) } && data.emptyDirs.none { isLayerPath(it) }) return data

        val mapped = LinkedHashMap<String, Candidate>()
        val findings = data.findings.toMutableList()
        val emptyDirs = LinkedHashSet<String>()

        fun logicalPath(raw: String): Pair<String, Int> = when {
            raw.equals("Image0", true) -> "" to 0
            raw.startsWith("Image0/", true) -> raw.substring(7) to 0
            raw.equals("Sc0", true) -> "sce_sys" to 2
            raw.startsWith("Sc0/", true) -> {
                val rest = raw.substring(4)
                val isSceSys = rest.equals("sce_sys", true) || rest.startsWith("sce_sys/", true)
                (if (isSceSys) rest else "sce_sys/" + rest) to (if (isSceSys) 1 else 2)
            }
            else -> raw to 3
        }

        data.files.forEach { source ->
            val mappedPath = logicalPath(source.path)
            val path = mappedPath.first
            if (path.isEmpty()) throw IOException("Entrée Image0 racine inattendue dans la liste des fichiers.")
            if (safeDumpInternalPath(path) != path) throw IOException("Chemin PS4 aplati invalide : " + source.path)
            val candidate = Candidate(source.copy(path = path, sourcePath = source.sourcePath ?: source.path), mappedPath.second)
            val previous = mapped[path]
            if (previous == null) {
                mapped[path] = candidate
            } else {
                if (previous.priority == candidate.priority) {
                    throw IOException("Entrées PS4 dupliquées au même niveau : " + path)
                }
                val winner = if (candidate.priority < previous.priority) candidate else previous
                val loser = if (winner === candidate) previous else candidate
                mapped[path] = winner
                findings += "PkgViewer PS4 : collision sur " + path + " ; source retenue " +
                    (winner.file.sourcePath ?: winner.file.path) + " ; doublon " +
                    (loser.file.sourcePath ?: loser.file.path) + " masqué."
            }
        }

        data.emptyDirs.forEach { source ->
            val path = logicalPath(source).first
            if (path.isNotEmpty()) {
                if (safeDumpInternalPath(path) != path) throw IOException("Dossier PS4 aplati invalide : " + source)
                emptyDirs += path
            }
        }

        return data.copy(
            files = mapped.values.map { it.file },
            emptyDirs = emptyDirs.toList(),
            findings = findings.distinct()
        )
    }

    private fun isLayerPath(path: String): Boolean =
        path.equals("Image0", true) || path.startsWith("Image0/", true) ||
            path.equals("Sc0", true) || path.startsWith("Sc0/", true)
}
