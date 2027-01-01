package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.LinkedHashMap

/** Accès SAF strictement en lecture seule à un dossier Dump sélectionné. */
internal class SafTreeSourceAdapter(
    context: Context,
    treeUri: Uri,
    private val rootPath: String,
    subfolderPath: String? = null
) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val root = (DocumentFile.fromTreeUri(app, treeUri)
        ?: throw IOException("Dossier SAF inaccessible")).let { base ->
        if(subfolderPath.isNullOrBlank()) base
        else {
            var current=base
            for(part in subfolderPath.replace('\\','/').trim('/').split('/')) {
                if(part.isBlank() || part=="." || part=="..") throw IOException("Sous-dossier SAF invalide")
                current=current.findFile(part) ?: throw IOException("Dossier de dump introuvable : $part")
            }
            if(!current.isDirectory) throw IOException("La destination sélectionnée n'est pas un dossier")
            current
        }
    }
    private val descriptorLock = Any()
    private val readDescriptors = LinkedHashMap<String, ParcelFileDescriptor>(16, 0.75f, true)

    private fun readDescriptor(file: DocumentFile): ParcelFileDescriptor = synchronized(descriptorLock) {
        val key = file.uri.toString()
        readDescriptors[key]?.let { return@synchronized it }
        val opened = resolver.openFileDescriptor(file.uri, "r")
            ?: throw IOException("Ouverture SAF impossible")
        readDescriptors[key] = opened
        while (readDescriptors.size > 16) {
            val eldest = readDescriptors.entries.iterator().next()
            readDescriptors.remove(eldest.key)
            runCatching { eldest.value.close() }
        }
        opened
    }

    fun close() {
        synchronized(descriptorLock) {
            readDescriptors.values.forEach { runCatching { it.close() } }
            readDescriptors.clear()
        }
    }

    private fun resolve(path: String): DocumentFile? {
        val normalized = path.trimStart('/').trimEnd('/')
        if (normalized == rootPath) return root
        if (!normalized.startsWith("$rootPath/")) return null
        val relative = normalized.removePrefix("$rootPath/")
        if (relative.isBlank() || relative.split('/').any { it.isBlank() || it == "." || it == ".." }) return null
        var current = root
        for (part in relative.split('/')) current = current.findFile(part) ?: return null
        return current
    }

    private fun fileSize(file: DocumentFile): Long {
        if (!file.isFile) return 0L
        val providerSize = file.length().coerceAtLeast(0L)
        val descriptor = readDescriptor(file).fileDescriptor
        val descriptorSize = Os.fstat(descriptor).st_size.coerceAtLeast(0L)
        if (providerSize > 0L && descriptorSize > 0L && providerSize != descriptorSize) {
            throw IOException("Les métadonnées SAF et le descripteur indiquent deux tailles différentes pour $file.")
        }
        val size = maxOf(providerSize, descriptorSize)
        if (size == 0L) {
            val probe = ByteArray(1)
            if (preadWithRetry(descriptor, probe, 0, 1, 0L) > 0) {
                throw IOException("Le fournisseur SAF ne rapporte pas la taille du fichier $file ; inspection refusée.")
            }
        }
        return size
    }

    fun stat(path: String): String {
        val file = resolve(path) ?: return JSONObject().put("exists", false).toString()
        return JSONObject()
            .put("exists", true)
            .put("dir", file.isDirectory)
            .put("size", fileSize(file))
            .put("mtime", file.lastModified().takeIf { it > 0L } ?: JSONObject.NULL)
            .put("link", false)
            .toString()
    }

    fun list(path: String): String {
        val dir = resolve(path)?.takeIf { it.isDirectory }
            ?: throw IOException("Dossier Dump introuvable")
        val result = JSONArray()
        dir.listFiles().forEach { child ->
            val name = child.name ?: return@forEach
            if (name == "." || name == ".." || name.contains('/')) return@forEach
            // Les images racine peuvent être des pièces jointes sans rapport avec le dump.
            // En revanche, sce_sys contient les vraies ressources du jeu (icon0/pic0,
            // icônes de trophées, etc.) : elles doivent rester visibles et lisibles.
            val relativeDirectory=path.removePrefix(rootPath).trim('/').replace('\\','/')
            val isSceSysResource=relativeDirectory.equals("sce_sys",ignoreCase=true) ||
                relativeDirectory.startsWith("sce_sys/",ignoreCase=true)
            val isKnownArtwork=name.lowercase(java.util.Locale.ROOT) in
                setOf("icon0.png","pic0.png","pic1.png","cover.png")
            if (child.isFile &&
                name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) in IGNORED_NON_DUMP_EXTENSIONS &&
                !isSceSysResource && !isKnownArtwork) {
                return@forEach
            }
            result.put(JSONObject()
                .put("name", name)
                .put("dir", child.isDirectory)
                .put("size", fileSize(child))
                .put("mtime", child.lastModified().takeIf { it > 0L } ?: JSONObject.NULL)
                .put("link", false)
                .put("special", false)
                .put("bad_name", false))
        }
        return result.toString()
    }

    fun readAt(path: String, offset: Long, length: Int): ByteArray {
        if (offset < 0L || length < 0 || length > MAX_READ_BYTES ||
            offset > Long.MAX_VALUE - length.toLong()) throw IOException("Lecture SAF invalide")
        val file = resolve(path)?.takeIf { it.isFile } ?: throw IOException("Fichier Dump introuvable")
        return synchronized(descriptorLock) {
            val descriptor = readDescriptor(file).fileDescriptor
            val output = ByteArray(length)
            var done = 0
            while (done < length) {
                val count = preadWithRetry(descriptor, output, done, length - done, offset + done)
                if (count < 0) break
                done += count
            }
            if (done == output.size) output else output.copyOf(done)
        }
    }

    private fun preadWithRetry(
        descriptor: java.io.FileDescriptor,
        buffer: ByteArray,
        bufferOffset: Int,
        length: Int,
        fileOffset: Long
    ): Int {
        var zeroReads = 0
        while (true) {
            val count = Os.pread(descriptor, buffer, bufferOffset, length, fileOffset)
            if (count != 0) return count
            zeroReads++
            if (zeroReads >= 8) throw IOException("Le fournisseur SAF ne fournit aucune donnée après plusieurs tentatives")
            try { Thread.sleep(10L) } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Lecture SAF interrompue", interrupted)
            }
        }
    }

    fun mkdir(path: String): Unit = throw IOException("Source en lecture seule")
    fun create(path: String): Long = throw IOException("Source en lecture seule")
    fun writeAt(id: Long, offset: Long, bytes: ByteArray): Unit = throw IOException("Source en lecture seule")
    fun sync(id: Long): Unit = throw IOException("Source en lecture seule")
    fun close(id: Long): Unit = Unit
    fun reopen(id: Long): Unit = throw IOException("Source en lecture seule")
    fun renameNoReplace(from: String, to: String): Unit = throw IOException("Source en lecture seule")
    fun renameReplace(from: String, to: String): Unit = throw IOException("Source en lecture seule")
    fun remove(path: String): Unit = throw IOException("Source en lecture seule")
    fun freeSpace(path: String): Long = 0L

    private companion object {
        const val MAX_READ_BYTES = 4 * 1024 * 1024
        val IGNORED_NON_DUMP_EXTENSIONS = setOf(
            "apk", "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "avif"
        )
    }
}
