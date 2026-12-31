package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Éditeur direct d'un dump PS4/PS5 sélectionné comme arbre SAF.
 * Il refuse les dossiers ordinaires et ne fabrique jamais de PKG ou de copie du dump.
 */
internal class SafDumpInPlaceEditor(
    context: Context,
    treeUri: Uri,
    private val onProgress: (doneBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> }
) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val root = DocumentFile.fromTreeUri(app, treeUri)
        ?: throw IOException("Arbre du dump inaccessible")

    enum class Platform { PS4, PS5, UNKNOWN }

    fun validateDump(): Platform {
        if (!root.isDirectory) throw IOException("La source sélectionnée n'est pas un dump")
        val sceSys = findUniqueChild(root, "sce_sys")
        if (sceSys?.isDirectory != true) {
            throw IOException("Dump refusé : dossier sce_sys/ manquant")
        }
        // eboot.bin est un fichier du dump, pas une métadonnée d'identification obligatoire.
        // Il peut donc être supprimé ou remplacé sans rendre les autres opérations impossibles.
        val ps5Param = findUniqueChild(sceSys, "param.json")
        val ps4Param = findUniqueChild(sceSys, "param.sfo")
        if (ps4Param?.isFile == true && runCatching { validateParamSfo(ps4Param.uri) }.isSuccess) {
            return Platform.PS4
        }
        if (ps5Param?.isFile == true && runCatching {
                val jsonBytes = readUriBounded(ps5Param.uri, 1024 * 1024)
                val json = org.json.JSONObject(String(jsonBytes, Charsets.UTF_8))
                if (json.length() == 0) throw IOException("param.json vide")
            }.isSuccess) {
            return Platform.PS5
        }
        // Les métadonnées d'identification peuvent avoir été supprimées volontairement.
        // La présence de sce_sys suffit à laisser l'utilisateur poursuivre l'édition du dump.
        return Platform.UNKNOWN
    }

    fun addFile(relativePath: String, replacementUri: Uri, mimeType: String? = null) {
        validateDump()
        val createdParents = ArrayList<DocumentFile>()
        try {
            val (parent, name) = parentAndName(relativePath, createParents = true, createdParents = createdParents)
            if (findUniqueChild(parent, name) != null) throw IOException("Un fichier existe déjà à cet emplacement")
            val type = mimeType?.takeIf { it.isNotBlank() } ?: mimeFromName(name)
            val created = parent.createFile(type, name)
                ?: throw IOException("Le fournisseur SAF refuse la création du fichier dans le dump")
            try {
                copyIntoExisting(created.uri, replacementUri)
                val visible=findUniqueChild(parent,name)
                if(visible==null || visible.uri!=created.uri || !visible.isFile) {
                    throw IOException("Le fichier ajouté n'est pas visible à son emplacement final dans le dump")
                }
            } catch (failure: Exception) {
                val deleted=runCatching { created.delete() }.getOrDefault(false)
                val remains=runCatching { findUniqueChild(parent,name)!=null }.getOrDefault(true)
                if(!deleted || remains) {
                    throw IOException(
                        "Ajout interrompu : l'entrée partielle '$name' n'a pas pu être supprimée et vérifiée. Vérifie le dump avant toute autre modification.",
                        failure
                    )
                }
                throw failure
            }
        } catch (failure: Exception) {
            createdParents.asReversed().forEach { directory ->
                try { if (directory.listFiles().isEmpty()) directory.delete() } catch (_: Exception) { }
            }
            throw failure
        }
    }

    fun createDirectory(relativePath: String) {
        validateDump()
        val createdParents = ArrayList<DocumentFile>()
        var createdTarget: DocumentFile? = null
        var targetParent: DocumentFile? = null
        var targetName: String? = null
        try {
            val (parent, name) = parentAndName(relativePath, createParents = true, createdParents = createdParents)
            targetParent = parent
            targetName = name
            if (findUniqueChild(parent, name) != null) throw IOException("Une entrée existe déjà à cet emplacement")
            val created = parent.createDirectory(name)
                ?: throw IOException("Le fournisseur SAF refuse la création du dossier dans le dump")
            createdTarget = created
            val visible = findUniqueChild(parent, name)
            if (visible == null || visible.uri != created.uri || !visible.isDirectory) {
                throw IOException("Le dossier créé n'est pas visible à son emplacement final dans le dump")
            }
        } catch (failure: Exception) {
            createdTarget?.let { target ->
                val removed = runCatching { target.delete() }.getOrDefault(false)
                val remains = runCatching {
                    val parent = targetParent
                    val name = targetName
                    parent != null && name != null && findUniqueChild(parent, name) != null
                }.getOrDefault(true)
                if (!removed || remains) {
                    failure.addSuppressed(IOException("Le dossier partiellement créé n'a pas pu être supprimé et vérifié."))
                }
            }
            createdParents.asReversed().forEach { directory ->
                try { if (directory.listFiles().isEmpty()) directory.delete() } catch (_: Exception) { }
            }
            throw failure
        }
    }

    fun replaceFile(relativePath: String, replacementUri: Uri) {
        validateDump()
        val (parent, name) = parentAndName(relativePath, createParents = false)
        val target = findUniqueChild(parent, name)
            ?: throw IOException("Le fichier à remplacer n'existe pas dans le dump")
        if (!target.isFile) throw IOException("La cible n'est pas un fichier")
        if (target.uri == replacementUri) throw IOException("Le fichier source et la cible sont identiques")

        // Les deux fichiers temporaires sont stockés dans l'espace privé de l'application.
        // Cela permet de remplacer des fichiers de toute taille sans les charger en RAM et
        // de restaurer l'original même si l'écriture SAF est interrompue.
        val replacementBackup = File.createTempFile("dump-replacement-", ".bin", app.cacheDir)
        var originalBackup: File? = null
        var preserveOriginalBackup = false
        try {
            val backup = File.createTempFile("dump-original-", ".bin", app.cacheDir)
            originalBackup = backup
            val replacementInfo = copyUriToFile(replacementUri, replacementBackup, "Lecture du remplacement")
            val originalInfo = copyUriToFile(target.uri, backup, "Sauvegarde du fichier original")
            try {
                copyFileToUri(replacementBackup, target.uri, replacementInfo, "Écriture du dump")
                verifyUriAgainstFile(target.uri, replacementBackup, replacementInfo, "Vérification du remplacement")
                val completed = if (replacementInfo.first > Long.MAX_VALUE / 2L) Long.MAX_VALUE else replacementInfo.first * 2L
                onProgress(completed, completed, "Remplacement vérifié")
            } catch (failure: Exception) {
                try {
                    copyFileToUri(backup, target.uri, originalInfo, "Restauration du fichier original")
                    verifyUriAgainstFile(target.uri, backup, originalInfo, "Vérification de la restauration")
                } catch (rollback: Exception) {
                    // A failed rollback makes the untouched backup the only remaining recovery copy.
                    // Move it out of cache when possible and never delete it in finally.
                    val retainedBackup = File(app.filesDir, "dump-recovery-${backup.name}")
                    if (backup.renameTo(retainedBackup)) originalBackup = retainedBackup
                    preserveOriginalBackup = true
                    val recoveryPath = originalBackup?.absolutePath ?: backup.absolutePath
                    throw IOException(
                        "Échec du remplacement et de la restauration : ${failure.message} ; ${rollback.message}. Sauvegarde originale conservée : $recoveryPath. Le dump doit être vérifié avant toute utilisation.",
                        failure
                    )
                }
                throw IOException("Remplacement annulé ; fichier original restauré et vérifié : ${failure.message}", failure)
            }
        } finally {
            replacementBackup.delete()
            if (!preserveOriginalBackup) originalBackup?.delete()
        }
    }

    fun deleteEntry(relativePath: String) {
        validateDump()
        val normalized = normalize(relativePath)
        val (parent, name) = parentAndName(normalized, createParents = false)
        val target = findUniqueChild(parent, name) ?: throw IOException("Entrée introuvable dans le dump")
        if (target.isDirectory && target.listFiles().isNotEmpty()) {
            throw IOException("Suppression d'un dossier non vide refusée : supprime d'abord son contenu explicitement")
        }
        if (!target.delete()) throw IOException("Le fournisseur SAF refuse la suppression directe")
        if (parent.listFiles().any { it.name?.equals(name,ignoreCase=true)==true }) {
            throw IOException("Le fournisseur SAF a signalé la suppression, mais l'entrée existe toujours. Vérifie le dump avant de continuer.")
        }
        if (target.isDirectory && target.listFiles().isNotEmpty()) {
            throw IOException("Le dossier n'est pas vide après la tentative de suppression. Vérifie le dump avant de continuer.")
        }
    }

    private fun validateParamSfo(uri: Uri) {
        val bytes = readUriBounded(uri, 1024 * 1024)
        val magic = byteArrayOf(0x00, 0x50, 0x53, 0x46)
        val sfoStart = when {
            bytes.size >= 20 && bytes.copyOfRange(0, 4).contentEquals(magic) -> 0
            bytes.size >= 0x800 + 20 && bytes.copyOfRange(0x800, 0x804).contentEquals(magic) -> 0x800
            else -> throw IOException("Dump PS4 refusé : signature PSF absente de param.sfo")
        }
        val sfoSize = bytes.size - sfoStart
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val keyTable = data.getInt(sfoStart + 8).toLong() and 0xffffffffL
        val dataTable = data.getInt(sfoStart + 12).toLong() and 0xffffffffL
        val count = data.getInt(sfoStart + 16).toLong() and 0xffffffffL
        val entriesEnd = try { Math.addExact(20L, Math.multiplyExact(count, 16L)) }
            catch (_: ArithmeticException) { throw IOException("Dump PS4 refusé : table param.sfo débordante") }
        if (count == 0L || count > 4096L || entriesEnd > keyTable ||
            keyTable >= dataTable || dataTable > sfoSize.toLong()) {
            throw IOException("Dump PS4 refusé : offsets ou nombre d'entrées param.sfo invalides")
        }
        val keyTableLength = dataTable - keyTable
        for (index in 0 until count.toInt()) {
            val entry = sfoStart + 20 + index * 16
            val keyOffset = data.getShort(entry).toInt() and 0xffff
            val valueLength = data.getInt(entry + 4).toLong() and 0xffffffffL
            val valueMaxLength = data.getInt(entry + 8).toLong() and 0xffffffffL
            val valueOffset = data.getInt(entry + 12).toLong() and 0xffffffffL
            val relativeValueStart = try { Math.addExact(dataTable, valueOffset) }
                catch (_: ArithmeticException) { throw IOException("Dump PS4 refusé : offset de valeur param.sfo débordant") }
            if (keyOffset.toLong() >= keyTableLength ||
                relativeValueStart > sfoSize.toLong() ||
                valueLength > valueMaxLength ||
                valueMaxLength > sfoSize.toLong() - relativeValueStart) {
                throw IOException("Dump PS4 refusé : entrée param.sfo hors limites")
            }
            val keyStart = sfoStart + keyTable.toInt() + keyOffset
            var terminator = keyStart
            val keyEnd = sfoStart + dataTable.toInt()
            while (terminator < keyEnd && bytes[terminator] != 0.toByte()) terminator++
            if (terminator == keyStart || terminator == keyEnd) {
                throw IOException("Dump PS4 refusé : clé param.sfo invalide")
            }
        }
    }

    private fun readChunk(input: java.io.InputStream, buffer: ByteArray): Int {
        var zeroReads = 0
        while (true) {
            val count = input.read(buffer)
            if (count != 0) return count
            zeroReads++
            if (zeroReads >= 8) throw IOException("Le fournisseur SAF ne fournit aucune donnée après plusieurs tentatives.")
            try {
                Thread.sleep(10L)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw interrupted
            }
        }
    }

    private fun readUriBounded(uri: Uri, maxBytes: Int): ByteArray {
        val input = resolver.openInputStream(uri) ?: throw IOException("Fichier inaccessible pour vérification")
        input.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = readChunk(stream, buffer)
                if (count < 0) break
                if (output.size() + count > maxBytes) throw IOException("Fichier supérieur à la limite de sécurité autorisée")
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }
    }

    private fun copyUriToFile(uri: Uri, destination: File, stage: String): Pair<Long, ByteArray> {
        val input = resolver.openInputStream(uri) ?: throw IOException("Fichier inaccessible : impossible de créer la sauvegarde")
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var length = 0L
        val rawOutput = destination.outputStream()
        try {
            val output = rawOutput.buffered(256 * 1024)
            input.use { source ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val count = readChunk(source, buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    length = Math.addExact(length, count.toLong())
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                    onProgress(length, 0L, stage)
                }
                output.flush()
                rawOutput.fd.sync()
            }
        } finally {
            rawOutput.close()
        }
        val reportedLength = DocumentFile.fromSingleUri(app, uri)?.length()?.takeIf { it > 0L }
        if (reportedLength != null && length != reportedLength) {
            throw IOException("Copie temporaire incomplète : $length octets lus sur $reportedLength annoncés.")
        }
        val expectedDigest = digest.digest()
        verifyLocalFile(destination, length, expectedDigest)
        return length to expectedDigest
    }

    private fun verifyLocalFile(file: File, expectedLength: Long, expectedDigest: ByteArray) {
        if (file.length() != expectedLength) throw IOException("Sauvegarde temporaire incomplète : taille différente")
        val actualDigest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(256 * 1024).use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = readChunk(input, buffer)
                if (count < 0) break
                if (count == 0) continue
                actualDigest.update(buffer, 0, count)
            }
        }
        if (!java.security.MessageDigest.isEqual(expectedDigest, actualDigest.digest())) {
            throw IOException("Vérification SHA-256 de la sauvegarde temporaire échouée")
        }
    }

    private fun copyFileToUri(file: File, target: Uri, expected: Pair<Long, ByteArray>, stage: String) {
        val output = resolver.openOutputStream(target, "wt")
            ?: throw IOException("Le fournisseur SAF refuse l'écriture directe dans cette entrée")
        var written = 0L
        file.inputStream().buffered(256 * 1024).use { input ->
            output.buffered(256 * 1024).use { destination ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val count = readChunk(input, buffer)
                    if (count < 0) break
                    destination.write(buffer, 0, count)
                    written = Math.addExact(written, count.toLong())
                    onProgress(written, expected.first, stage)
                }
                destination.flush()
            }
        }
        if (written != expected.first) throw IOException("Écriture incomplète : taille différente de la sauvegarde")
    }

    private fun verifyUriAgainstFile(uri: Uri, expectedFile: File, expected: Pair<Long, ByteArray>, stage: String) {
        val input = resolver.openInputStream(uri) ?: throw IOException("Impossible de relire le fichier du dump")
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var length = 0L
        input.use { stream ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = readChunk(stream, buffer)
                if (count < 0) break
                length = Math.addExact(length, count.toLong())
                digest.update(buffer, 0, count)
                onProgress(length, expected.first, stage)
            }
        }
        if (length != expected.first || !java.security.MessageDigest.isEqual(digest.digest(), expected.second)) {
            throw IOException("Vérification SHA-256 échouée après écriture")
        }
        // Vérifie également que le fichier temporaire de référence n'a pas changé.
        if (expectedFile.length() != expected.first) throw IOException("La sauvegarde temporaire a changé pendant l'opération")
    }

    private fun copyIntoExisting(target: Uri, input: Uri) {
        val source = resolver.openInputStream(input)
            ?: throw IOException("Fichier de remplacement inaccessible")
        val output = resolver.openOutputStream(target, "wt")
            ?: throw IOException("Le fournisseur SAF n'autorise pas l'écriture directe dans cette entrée")
        val expectedDigest = java.security.MessageDigest.getInstance("SHA-256")
        val expectedSize = DocumentFile.fromSingleUri(app, input)?.length()?.takeIf { it >= 0L } ?: -1L
        val progressTotal = if (expectedSize >= 0L) Math.multiplyExact(expectedSize, 2L) else 0L
        var expectedLength = 0L
        source.use { inputStream ->
            output.use { outputStream ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val count = readChunk(inputStream, buffer)
                    if (count < 0) break
                    expectedLength = Math.addExact(expectedLength, count.toLong())
                    expectedDigest.update(buffer, 0, count)
                    outputStream.write(buffer, 0, count)
                    onProgress(expectedLength.coerceAtMost(if (expectedSize >= 0L) expectedSize else expectedLength),
                        progressTotal, "Ajout du fichier dans le dump")
                }
                outputStream.flush()
            }
        }

        if (expectedSize > 0L && expectedLength != expectedSize) {
            throw IOException("Lecture du fichier source incomplète : $expectedLength octets lus sur $expectedSize annoncés.")
        }

        val verification = resolver.openInputStream(target)
            ?: throw IOException("Impossible de relire le fichier ajouté pour vérification")
        val actualDigest = java.security.MessageDigest.getInstance("SHA-256")
        var actualLength = 0L
        verification.use { stream ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = readChunk(stream, buffer)
                if (count < 0) break
                actualLength = Math.addExact(actualLength, count.toLong())
                actualDigest.update(buffer, 0, count)
                onProgress(expectedLength + actualLength, progressTotal, "Vérification du fichier ajouté")
            }
        }
        if (actualLength != expectedLength ||
            !java.security.MessageDigest.isEqual(expectedDigest.digest(), actualDigest.digest())) {
            throw IOException("Vérification SHA-256 du fichier ajouté échouée")
        }
        onProgress(progressTotal, progressTotal, "Ajout vérifié")
    }

    private fun parentAndName(path: String, createParents: Boolean, createdParents: MutableList<DocumentFile>? = null): Pair<DocumentFile, String> {
        val normalized = normalize(path)
        val parts = normalized.split('/')
        var current = root
        for (part in parts.dropLast(1)) {
            var next = findUniqueChild(current, part)
            if (next == null && createParents) {
                next = current.createDirectory(part)
                if (next != null) createdParents?.add(next)
            }
            if (next?.isDirectory != true) throw IOException("Dossier parent absent ou inaccessible : $part")
            current = next
        }
        return current to parts.last()
    }

    private fun findUniqueChild(parent: DocumentFile, name: String): DocumentFile? {
        val matches = parent.listFiles().filter { it.name?.equals(name,ignoreCase=true)==true }
        if (matches.size > 1) {
            throw IOException("Chemin ambigu dans le dump : plusieurs entrées portent le nom '$name'")
        }
        return matches.singleOrNull()
    }

    private fun normalize(path: String): String {
        val trimmed = path.trim().replace('\\', '/')
        if (trimmed.isBlank() || trimmed.startsWith('/') || trimmed.contains(':')) {
            throw IOException("Chemin interne au dump invalide")
        }
        val parts = trimmed.split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." }) {
            throw IOException("Chemin interne au dump invalide")
        }
        return parts.joinToString("/")
    }

    private fun mimeFromName(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "application/octet-stream"
    }

    private companion object {
    }
}
