package com.venice.pkgmerger

import java.io.IOException
import java.util.Locale

/**
 * Builds the single canonical tree used by the Inspector for every reader backend.
 * Readers must provide relative, normalized paths; ambiguous indexes are rejected
 * rather than silently dropping or merging entries.
 */
internal data class TreeEntry(
    val path: String,
    val directory: Boolean,
    val size: Long,
    val rawPath: String = path,
    val sourceOffset: Long = 0L,
    val readable: Boolean = true
)

internal object InspectorTreeIndex {
    fun build(source: DumpForgeInfo, extension: String? = null): Pair<List<TreeEntry>, Map<String, List<TreeEntry>>> {
        val data = PkgViewerTreePort.adapt(source, extension)
        fun normalize(raw: String): String {
            if (raw.contains('\\')) throw IOException("Séparateur de chemin non pris en charge dans l'index : $raw")
            if (raw.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(raw)) {
                throw IOException("Chemin absolu interdit dans l'index : $raw")
            }
            if (raw.endsWith("/") || raw.contains("//")) {
                throw IOException("Séparateurs répétés ou finaux interdits dans l'index : $raw")
            }
            val value = raw
            if (value.isEmpty()) throw IOException("Chemin interne vide dans l'index.")
            val parts = value.split('/')
            if (parts.any { it.isEmpty() || it == "." || it == ".." || it.indexOf('\u0000') >= 0 }) {
                throw IOException("Chemin interne dangereux ou invalide : $raw")
            }
            return value
        }

        val files = data.files.map { file ->
            val path = normalize(file.path)
            if (file.size < -1L) throw IOException("Taille invalide pour $path.")
            if (file.readable && file.size < 0L) throw IOException("Taille inconnue marquée lisible pour $path.")
            if (file.sourceOffsetOverflow()) throw IOException("Plage source débordante pour $path.")
            TreeEntry(path, false, file.size, file.sourcePath ?: path, file.offset, file.readable)
        }

        val fileByPath = LinkedHashMap<String, TreeEntry>()
        files.forEach { entry ->
            if (fileByPath.put(entry.path, entry) != null) {
                throw IOException("Chemin de fichier dupliqué dans l'index : ${entry.path}")
            }
        }

        val directories = LinkedHashSet<String>()
        fun addDirectoryAndParents(path: String) {
            val parts = path.split('/')
            for (i in 1..parts.size) directories += parts.take(i).joinToString("/")
        }
        files.forEach { entry ->
            val parent = entry.path.substringBeforeLast('/', "")
            if (parent.isNotEmpty()) addDirectoryAndParents(parent)
        }
        val explicitDirectories = HashSet<String>()
        data.emptyDirs.forEach { raw ->
            val path = normalize(raw)
            if (!explicitDirectories.add(path)) {
                throw IOException("Dossier dupliqué dans l'index : $path")
            }
            addDirectoryAndParents(path)
        }

        val collision = fileByPath.keys.firstOrNull { it in directories }
        if (collision != null) throw IOException("Le même chemin désigne un fichier et un dossier : $collision")

        files.forEach { entry ->
            val parts = entry.path.split('/')
            for (i in 1 until parts.size) {
                val parent = parts.take(i).joinToString("/")
                if (parent in fileByPath) {
                    throw IOException("Le fichier $parent empêche la création du dossier parent de ${entry.path}")
                }
            }
        }

        val entries = directories.map { TreeEntry(it, true, 0L, it) } + files
        val sorted = entries.sortedWith(
            compareBy<TreeEntry>(
                { !it.directory },
                { it.path.substringAfterLast('/').lowercase(Locale.ROOT) },
                { it.path },
                { it.sourceOffset },
                { it.readable }
            )
        )
        val grouped = sorted.groupBy { it.path.substringBeforeLast('/', "") }
        return sorted to grouped
    }

    private fun DumpForgeFile.sourceOffsetOverflow(): Boolean =
        offset < 0L || (size >= 0L && offset > Long.MAX_VALUE - size)
}
