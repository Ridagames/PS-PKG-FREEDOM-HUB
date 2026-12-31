package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.os.Environment
import android.os.Build
import android.provider.DocumentsContract
import android.system.Os
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import android.os.StatFs

/**
 * Bridges Dump Forge's remote-file interface to the user-selected SAF folder.
 * Only small bounded buffers cross JNI; the converted image is never staged locally.
 */
internal class SafOutputAdapter(
    context: Context,
    treeUri: Uri,
    sourceUri: Uri,
    sourceIsDirectory: Boolean,
    addUris: Map<String, Uri> = emptyMap()
) {
    constructor(context: Context, treeUri: Uri, sourceUri: Uri, sourceIsDirectory: Boolean, addUri: Uri?) :
        this(context, treeUri, sourceUri, sourceIsDirectory, addUri?.let { mapOf("payload.bin" to it) } ?: emptyMap())

    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val rootUri = treeUri
    private val root = DocumentFile.fromTreeUri(app, treeUri)
        ?: throw IOException("Dossier SAF de destination inaccessible")
    private val sourceRoot = if (sourceIsDirectory) {
        DocumentFile.fromTreeUri(app, sourceUri)
    } else {
        DocumentFile.fromSingleUri(app, sourceUri)
    } ?: throw IOException("Source SAF inaccessible")
    private val additions = addUris.mapValues { (path, uri) ->
        DocumentFile.fromSingleUri(app, uri) ?: throw IOException("Fichier à ajouter inaccessible : $path")
    }
    private data class Handle(val uri: Uri, var pfd: ParcelFileDescriptor?)
    private val handles = ConcurrentHashMap<Long, Handle>()
    private val nextHandle = AtomicLong(1)
    private val sourceReadLock = Any()
    private val sourceReadHandles = LinkedHashMap<String, ParcelFileDescriptor>(16, 0.75f, true)

    init {
        // Validate random-access writes and same-folder rename before a long conversion begins.
        val probeName = ".pspkg-saf-probe-" + System.nanoTime() + ".tmp"
        val probe = root.createFile("application/octet-stream", probeName)
            ?: throw IOException("Le dossier SAF ne permet pas de créer un fichier de test")
        var probeUri = probe.uri
        try {
            val pfd = resolver.openFileDescriptor(probe.uri, "rw")
                ?: throw IOException("Le dossier SAF ne permet pas l'écriture aléatoire")
            pfd.use {
                val fd = it.fileDescriptor
                val probeBytes = byteArrayOf(0x5a)
                pwriteWithRetry(fd, probeBytes, 0, probeBytes.size, 0)
                Os.fsync(fd)
                val readBack = ByteArray(1)
                if (preadWithRetry(fd, readBack, 0, readBack.size, 0) != 1 || readBack[0] != probeBytes[0]) {
                    throw IOException("Le fournisseur SAF n'a pas conservé l'écriture aléatoire de test")
                }
            }
            val renamed = DocumentsContract.renameDocument(resolver, probe.uri, "$probeName.renamed")
                ?: throw IOException("Le fournisseur SAF ne permet pas le renommage requis")
            probeUri = renamed
            if (!DocumentsContract.deleteDocument(resolver, renamed))
                throw IOException("Nettoyage du test SAF impossible")
        } catch (error: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, probeUri) }
            runCatching { probe.delete() }
            throw IOException("Ce dossier Android ne prend pas en charge l'écriture directe requise : " + error.message, error)
        }
    }

    private fun isSourcePath(path: String): Boolean =
        path == "__source__" || path.startsWith("__source__/")

    private fun isAddPath(path: String): Boolean = path.startsWith("__add__/")

    private fun isInputPath(path: String): Boolean = isSourcePath(path) || isAddPath(path)

    private fun outputPath(path: String) {
        if (isInputPath(path)) throw IOException("Écriture interdite dans les fichiers d'entrée SAF")
        if (path.isBlank() || path.startsWith('/') || path.endsWith('/') ||
            path.split('/').any { part ->
                part.isBlank() || part == "." || part == ".." ||
                    part.contains('\\') || part.contains('\u0000')
            }) {
            throw IOException("Chemin de sortie SAF invalide")
        }
    }

    private fun document(path: String): DocumentFile {
        val sourcePath = isSourcePath(path)
        val addPath = isAddPath(path)
        val relative = when {
            path == "__source__" || path == "__add__" -> ""
            sourcePath -> path.removePrefix("__source__/")
            addPath -> path.removePrefix("__add__/")
            else -> path
        }
        var current = when {
            sourcePath -> sourceRoot
            addPath -> additions[path.removePrefix("__add__/")] ?: throw java.io.FileNotFoundException(path)
            else -> root
        }
        if (relative.isEmpty()) return current
        if ((sourcePath || addPath) && !current.isDirectory && !relative.contains('/')) return current
        if (!current.isDirectory) throw IOException("La source SAF n'est pas un dossier")
        for (part in relative.split('/')) {
            if (part.isEmpty() || part == "." || part == ".." || part.contains('/'))
                throw IOException("Chemin SAF invalide")
            current = current.findFile(part) ?: throw java.io.FileNotFoundException(path)
        }
        return current
    }

    private fun descriptorSize(pfd: ParcelFileDescriptor, fallback: Long): Long {
        val statSize = Os.fstat(pfd.fileDescriptor).st_size.coerceAtLeast(0L)
        if (statSize > 0L && fallback > 0L && statSize != fallback) {
            throw IOException("Les métadonnées SAF et le descripteur indiquent deux tailles différentes.")
        }
        return maxOf(statSize, fallback)
    }

    private fun documentSize(file: DocumentFile, path: String): Long {
        if (file.isDirectory) return 0L
        val providerSize = file.length().coerceAtLeast(0L)
        val reportedSize = if (isInputPath(path)) {
            synchronized(sourceReadLock) {
                val descriptor = cachedSourceDescriptor(path, file.uri)
                descriptorSize(descriptor, providerSize).also { size ->
                    if (size == 0L && readFromDescriptor(descriptor, 0L, 1).isNotEmpty()) {
                        throw IOException("Le fournisseur SAF ne rapporte pas la taille du fichier source ; lecture refusée pour éviter une conversion tronquée.")
                    }
                }
            }
        } else {
            val pfd = resolver.openFileDescriptor(file.uri, "r") ?: return providerSize
            pfd.use {
                descriptorSize(it, providerSize).also { size ->
                    if (size == 0L && readFromDescriptor(it, 0L, 1).isNotEmpty()) {
                        throw IOException("Le fournisseur SAF ne rapporte pas la taille du fichier ; opération refusée.")
                    }
                }
            }
        }
        return reportedSize
    }

    fun stat(path: String): String {
        val d = try { document(path) } catch (_: java.io.FileNotFoundException) {
            return JSONObject().put("exists", false).toString()
        }
        return JSONObject().put("exists", true).put("dir", d.isDirectory)
            .put("size", documentSize(d, path))
            .put("mtime", d.lastModified().takeIf { it > 0L } ?: JSONObject.NULL)
            .put("link", false).toString()
    }

    fun list(path: String): String {
        val d = document(path)
        if (!d.isDirectory) throw IOException("Ce chemin n'est pas un dossier")
        val result = JSONArray()
        for (child in d.listFiles()) {
            val name = child.name ?: continue
            val childPath = if (path.isEmpty()) name else "$path/$name"
            result.put(JSONObject().put("name", name).put("dir", child.isDirectory)
                .put("size", documentSize(child, childPath))
                .put("mtime", child.lastModified().takeIf { it > 0L } ?: JSONObject.NULL)
                .put("link", false).put("special", false).put("bad_name", false))
        }
        return result.toString()
    }

    private fun preadWithRetry(
        fd: java.io.FileDescriptor,
        buffer: ByteArray,
        bufferOffset: Int,
        length: Int,
        fileOffset: Long
    ): Int {
        var zeroReads = 0
        while (true) {
            val count = Os.pread(fd, buffer, bufferOffset, length, fileOffset)
            if (count != 0) return count
            zeroReads++
            if (zeroReads >= 8) throw IOException("Lecture SAF sans progression après plusieurs tentatives")
            try {
                Thread.sleep(10L)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Lecture SAF interrompue", interrupted)
            }
        }
    }

    private fun pwriteWithRetry(
        fd: java.io.FileDescriptor,
        buffer: ByteArray,
        bufferOffset: Int,
        length: Int,
        fileOffset: Long
    ): Int {
        var zeroWrites = 0
        while (true) {
            val count = Os.pwrite(fd, buffer, bufferOffset, length, fileOffset)
            if (count != 0) return count
            zeroWrites++
            if (zeroWrites >= 8) throw IOException("Écriture SAF sans progression après plusieurs tentatives")
            try {
                Thread.sleep(10L)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Écriture SAF interrompue", interrupted)
            }
        }
    }

    private fun readFromDescriptor(pfd: ParcelFileDescriptor, offset: Long, length: Int): ByteArray {
        val out = ByteArray(length)
        var done = 0
        var zeroReads = 0
        while (done < length) {
            val n = Os.pread(pfd.fileDescriptor, out, done, length - done, offset + done)
            if (n < 0) break
            if (n == 0) {
                zeroReads++
                if (zeroReads >= 8) break
                try { Thread.sleep(10L) } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Lecture SAF interrompue", interrupted)
                }
                continue
            }
            zeroReads = 0
            done += n
        }
        return if (done == out.size) out else out.copyOf(done)
    }

    private fun cachedSourceDescriptor(path: String, uri: Uri): ParcelFileDescriptor {
        sourceReadHandles[path]?.let { return it }
        val opened = resolver.openFileDescriptor(uri, "r") ?: throw IOException("Ouverture SAF de la source impossible")
        sourceReadHandles[path] = opened
        while (sourceReadHandles.size > 16) {
            val eldest = sourceReadHandles.entries.iterator().next()
            sourceReadHandles.remove(eldest.key)
            runCatching { eldest.value.close() }
        }
        return opened
    }

    fun readAt(path: String, offset: Long, length: Int): ByteArray {
        if (offset < 0 || length < 0 || offset > Long.MAX_VALUE - length.toLong()) {
            throw IOException("Lecture SAF invalide")
        }
        val d = document(path)
        if (isInputPath(path)) {
            return synchronized(sourceReadLock) {
                readFromDescriptor(cachedSourceDescriptor(path, d.uri), offset, length)
            }
        }
        val pfd = resolver.openFileDescriptor(d.uri, "r") ?: throw IOException("Ouverture SAF impossible")
        return pfd.use { readFromDescriptor(it, offset, length) }
    }

    fun closeSources() {
        synchronized(sourceReadLock) {
            sourceReadHandles.values.forEach { runCatching { it.close() } }
            sourceReadHandles.clear()
        }
        handles.values.forEach { handle ->
            runCatching { handle.pfd?.close() }
            handle.pfd = null
        }
        handles.clear()
    }

    fun mkdir(path: String) {
        outputPath(path)
        val parentPath = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val parent = document(parentPath)
        if (!parent.isDirectory || parent.findFile(name) != null) {
            throw IOException("Création du dossier impossible : $path")
        }
        val created = parent.createDirectory(name)
            ?: throw IOException("Création du dossier impossible : $path")
        val matches = try { parent.listFiles().filter { it.name == name } }
            catch (failure: Exception) {
                runCatching { created.delete() }
                throw failure
            }
        if (!created.isDirectory || matches.size != 1 || matches.singleOrNull()?.uri != created.uri) {
            runCatching { created.delete() }
            throw IOException("Le dossier créé n'est pas unique ou visible : $path")
        }
    }

    fun create(path: String): Long {
        outputPath(path)
        val parentPath = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val parent = document(parentPath)
        if (!parent.isDirectory || parent.findFile(name) != null) throw IOException("Fichier déjà présent : $path")
        val created = parent.createFile("application/octet-stream", name)
            ?: throw IOException("Création du fichier impossible : $path")
        val matches = try { parent.listFiles().filter { it.name == name } }
            catch (failure: Exception) {
                runCatching { created.delete() }
                throw failure
            }
        if (created.isDirectory || matches.size != 1 || matches.singleOrNull()?.uri != created.uri) {
            runCatching { created.delete() }
            throw IOException("Le fichier créé n'est pas unique ou visible : $path")
        }
        val pfd = try {
            resolver.openFileDescriptor(created.uri, "rw")
                ?: throw IOException("Ouverture du fichier de sortie impossible")
        } catch (error: Exception) {
            runCatching { created.delete() }
            throw error
        }
        val id = nextHandle.getAndIncrement()
        handles[id] = Handle(created.uri, pfd)
        return id
    }

    private fun handle(id: Long): Handle = handles[id] ?: throw IOException("Handle SAF inconnu")

    fun writeAt(id: Long, offset: Long, bytes: ByteArray) {
        if (offset < 0 || offset > Long.MAX_VALUE - bytes.size.toLong()) {
            throw IOException("Position d'écriture invalide")
        }
        val pfd = handle(id).pfd ?: throw IOException("Fichier SAF fermé")
        var done = 0
        while (done < bytes.size) {
            val n = pwriteWithRetry(pfd.fileDescriptor, bytes, done, bytes.size - done, offset + done)
            if (n <= 0) throw IOException("Écriture SAF interrompue")
            done += n
        }
    }

    fun sync(id: Long) {
        val pfd = handle(id).pfd ?: throw IOException("Fichier SAF fermé")
        Os.fsync(pfd.fileDescriptor)
    }

    fun close(id: Long) {
        val h = handle(id)
        h.pfd?.close()
        h.pfd = null
    }

    fun reopen(id: Long) {
        val h = handle(id)
        if (h.pfd == null) h.pfd = resolver.openFileDescriptor(h.uri, "rw")
            ?: throw IOException("Réouverture SAF impossible")
    }

    private fun rename(from: String, to: String, replace: Boolean) {
        if (from == to) return
        outputPath(from)
        outputPath(to)
        val fromParentPath = from.substringBeforeLast('/', "")
        val toParentPath = to.substringBeforeLast('/', "")
        if (fromParentPath != toParentPath) throw IOException("Renommage SAF hors dossier interdit")
        val parent = document(fromParentPath)
        val source = parent.findFile(from.substringAfterLast('/'))
            ?: throw java.io.FileNotFoundException(from)
        val targetName = to.substringAfterLast('/')
        val target = parent.findFile(targetName)
        if (target != null && (!replace || target.isDirectory)) {
            throw IOException("La destination existe déjà : $to")
        }
        val sourceUri = source.uri
        var backupUri: Uri? = null
        if (target != null) {
            // Preserve the previous destination until the new file has actually been renamed.
            var backupName = ".$targetName.pspkg-backup-${System.nanoTime()}"
            var suffix = 0
            while (parent.findFile(backupName) != null) {
                suffix++
                backupName = ".$targetName.pspkg-backup-${System.nanoTime()}-$suffix"
            }
            backupUri = DocumentsContract.renameDocument(resolver, target.uri, backupName)
                ?: throw IOException("Impossible de protéger la destination existante avant remplacement")
        }
        try {
            DocumentsContract.renameDocument(resolver, sourceUri, targetName)
                ?: throw IOException("Le fournisseur SAF refuse le renommage final")
        } catch (failure: Exception) {
            val backup = backupUri
            if (backup != null) {
                try {
                    DocumentsContract.renameDocument(resolver, backup, targetName)
                        ?: throw IOException("Le fournisseur SAF refuse la restauration de l'ancienne destination")
                } catch (restoreFailure: Exception) {
                    failure.addSuppressed(restoreFailure)
                    throw IOException("Échec du renommage final et restauration de l'ancienne destination impossible ; sauvegarde conservée.", failure)
                }
            }
            throw failure
        }
        handles.entries.removeIf { entry ->
            if (entry.value.uri == sourceUri && entry.value.pfd == null) true else false
        }
        backupUri?.let { backup ->
            val removed = runCatching { DocumentsContract.deleteDocument(resolver, backup) }.getOrDefault(false) ||
                runCatching { DocumentFile.fromSingleUri(app, backup)?.delete() == true }.getOrDefault(false)
            if (!removed) {
                // The replacement is already committed. Keep the uniquely named backup if
                // this provider refuses deletion; reporting failure here would make callers
                // delete the valid new output during their failure cleanup.
            }
        }
    }

    fun renameNoReplace(from: String, to: String) = rename(from, to, false)
    fun renameReplace(from: String, to: String) = rename(from, to, true)

    fun remove(path: String) {
        outputPath(path)
        val parentPath = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val parent = document(parentPath)
        val d = parent.findFile(name) ?: throw java.io.FileNotFoundException(path)
        val uri = d.uri
        if (!d.delete()) throw IOException("Suppression SAF impossible : $path")
        if (parent.findFile(name) != null) {
            throw IOException("Le fournisseur SAF a signalé la suppression, mais l'entrée existe toujours : $path")
        }
        handles.entries.removeIf { entry ->
            if (entry.value.uri == uri) {
                runCatching { entry.value.pfd?.close() }
                true
            } else false
        }
    }

    @Suppress("DEPRECATION")
    fun freeSpace(path: String): Long {
        // Only report capacity when the SAF tree maps to a known local storage volume.
        val docId = DocumentsContract.getTreeDocumentId(rootUri)
        val volumeId = docId.substringBefore(':')
        val storage = app.getSystemService(StorageManager::class.java)
        val volumeDir = if (volumeId.equals("primary", true)) {
            Environment.getExternalStorageDirectory()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            storage.storageVolumes.firstOrNull { it.uuid?.equals(volumeId, true) == true }?.directory
        } else {
            app.getExternalFilesDirs(null).filterNotNull()
                .firstOrNull { it.absolutePath.contains("/$volumeId/") }
                ?.let { filesDir ->
                    var volumeRoot: File? = filesDir
                    repeat(4) { volumeRoot = volumeRoot?.parentFile }
                    volumeRoot
                }
        } ?: throw IOException("Espace libre indisponible pour ce fournisseur SAF")
        return StatFs(volumeDir.absolutePath).availableBytes
    }

    fun cleanupOutput(name: String) {
        val item = root.findFile(name) ?: return
        fun deleteTree(d: DocumentFile) {
            if (d.isDirectory) d.listFiles().forEach { deleteTree(it) }
            if (!d.delete()) throw IOException("Suppression de sortie SAF impossible : ${d.name ?: name}")
        }
        deleteTree(item)
        if (root.findFile(name) != null) {
            throw IOException("La sortie partielle existe toujours après le nettoyage : $name")
        }
    }
}
