package com.venice.pkgmerger

import java.io.IOException
import java.util.LinkedHashMap
import java.util.LinkedHashSet
import java.util.Locale

/**
 * Android port of PkgViewer's PS4 DumpLayout/Ps4Flatten mapping.
 * Logical paths are flattened for browsing; sourcePath keeps the real PKG path
 * so previews and extraction still read from the original Image0/Sc0 entry.
 * Upstream project: pearlxcore/PkgViewer, licensed GPL-3.0: https://github.com/pearlxcore/PkgViewer
 */
internal object PkgViewerTreePort {
    private data class Candidate(val file: DumpForgeFile, val priority: Int)

    fun adapt(data: DumpForgeInfo, extension: String? = null): DumpForgeInfo {
        val format = extension?.lowercase(Locale.ROOT)
        if (format == "ffpkg" || format == "exfat") {
            return adaptPs5GameRoot(data)
        }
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
            val collisionKey = path.lowercase(Locale.ROOT)
            val previous = mapped[collisionKey]
            if (previous == null) {
                mapped[collisionKey] = candidate
            } else {
                if (previous.priority == candidate.priority) {
                    throw IOException("Entrées PS4 dupliquées au même niveau : " + path)
                }
                val winner = if (candidate.priority < previous.priority) candidate else previous
                val loser = if (winner === candidate) previous else candidate
                mapped[collisionKey] = winner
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

    private fun adaptPs5GameRoot(data: DumpForgeInfo): DumpForgeInfo {
        val suffix = "sce_sys/param.json"
        val matches = data.files.filter { file ->
            file.path.equals(suffix, true) || file.path.endsWith("/" + suffix, true)
        }
        if (matches.isEmpty()) throw IOException("PkgViewer PS5 : aucun sce_sys/param.json trouvé dans l'image.")
        if (matches.size != 1) throw IOException("PkgViewer PS5 : plusieurs racines de jeu contiennent sce_sys/param.json.")
        val paramPath = matches.single().path
        val virtualRoot = if (paramPath.equals(suffix, true)) "" else paramPath.dropLast(suffix.length + 1)
        if (virtualRoot.isEmpty()) return data

        val prefix = virtualRoot + "/"
        val files = data.files.filter { it.path.startsWith(prefix, true) }.map { file ->
            val logical = file.path.substring(prefix.length)
            if (safeDumpInternalPath(logical) != logical) {
                throw IOException("PkgViewer PS5 : chemin invalide sous la racine du jeu : " + file.path)
            }
            file.copy(path = logical, sourcePath = file.sourcePath ?: file.path)
        }
        val emptyDirs = data.emptyDirs.mapNotNull { dir ->
            when {
                dir.equals(virtualRoot, true) -> null
                dir.startsWith(prefix, true) -> dir.substring(prefix.length)
                else -> null
            }
        }
        if (files.none { it.path.equals(suffix, true) }) {
            throw IOException("PkgViewer PS5 : sce_sys/param.json a disparu après résolution de la racine.")
        }
        return data.copy(files = files, emptyDirs = emptyDirs)
    }

    private fun isLayerPath(path: String): Boolean =
        path.equals("Image0", true) || path.startsWith("Image0/", true) ||
            path.equals("Sc0", true) || path.startsWith("Sc0/", true)
}
